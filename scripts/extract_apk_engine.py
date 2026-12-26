#!/usr/bin/env python3
"""Extract engine resource trees and native libraries from a Blockman GO APK.

Accepts a local APK or an HTTP(S) URL. For metadata/list or libs-only requests
on a URL, it reads the ZIP index and selected entries with HTTP Range requests,
so it does not download the whole APK. For full resource extraction from a URL
it downloads the APK once, then extracts locally.

Layout of the extracted files:
  <out>/<engineVersion>/resources/...   contents of assets/resources[vN]/
  <out>/<engineVersion>/lib/<abi>/...   libBlockMan*.so for that generation
  <out>/<engineVersion>/meta/...        engineVersion.json, res.version, game.ini
  <out>/<engineVersion>/manifest.json   source and extracted file list

Examples:
  python3 scripts/extract_apk_engine.py --apk URL --list
  python3 scripts/extract_apk_engine.py --apk URL --engine 10082 --parts metadata,libs
  python3 scripts/extract_apk_engine.py --apk local.apk --engine 10068,20042 --out assets_out/engines
"""

import argparse
import hashlib
import io
import json
import os
import struct
import sys
import urllib.request
import zipfile
import zlib

TREE_BY_GEN = {"1": "assets/resources", "2": "assets/resourcesv2", "3": "assets/resourcesv3", "4": "assets/resourcesv4"}
LIB_BY_GEN = {"1": "libBlockMan.so", "2": "libBlockManv2.so", "3": "libBlockManv3.so", "4": "libBlockManv4.so"}
META_NAMES = ("engineVersion.json", "res.version", "game.ini", "version.json", "game_res_version.json")
PARTS = ("metadata", "resources", "libs")


class RangeFile(io.RawIOBase):
    def __init__(self, url):
        self.url = url
        req = urllib.request.Request(url, method="HEAD", headers={"User-Agent": "okhttp/4.12.0"})
        with urllib.request.urlopen(req, timeout=40) as r:
            self.size = int(r.headers.get("Content-Length") or r.headers.get("Content-Range").split("/")[-1])
        self.pos = 0

    def seekable(self):
        return True

    def readable(self):
        return True

    def tell(self):
        return self.pos

    def seek(self, offset, whence=0):
        if whence == 0:
            self.pos = offset
        elif whence == 1:
            self.pos += offset
        elif whence == 2:
            self.pos = self.size + offset
        return self.pos

    def read(self, n=-1):
        if n is None or n < 0:
            n = self.size - self.pos
        if n <= 0 or self.pos >= self.size:
            return b""
        end = min(self.size - 1, self.pos + n - 1)
        req = urllib.request.Request(
            self.url,
            headers={"Range": "bytes=%d-%d" % (self.pos, end), "User-Agent": "okhttp/4.12.0"},
        )
        with urllib.request.urlopen(req, timeout=120) as r:
            data = r.read()
        self.pos += len(data)
        return data


class RemoteZip:
    """Read a ZIP's central directory and selected entries over HTTP Range."""

    def __init__(self, url):
        self.rf = RangeFile(url)
        self.size = self.rf.size
        self.entries = self._load_cd()

    def _load_cd(self):
        tail_len = min(self.size, 1024 * 1024)
        self.rf.seek(self.size - tail_len)
        tail = self.rf.read(tail_len)
        idx = tail.rfind(b"PK\x05\x06")
        if idx < 0:
            raise ValueError("ZIP end-of-central-directory not found")
        _sig, _d, _cd, _nd, n_total, cd_size, cd_off, _cl = struct.unpack("<IHHHHIIH", tail[idx:idx + 22])
        if cd_off == 0xFFFFFFFF or cd_size == 0xFFFFFFFF or n_total == 0xFFFF:
            loc = tail.rfind(b"PK\x06\x07")
            if loc < 0:
                raise ValueError("ZIP64 locator not found")
            _s, _d, zoff, _t = struct.unpack("<IIQI", tail[loc:loc + 20])
            self.rf.seek(zoff)
            z = self.rf.read(56)
            n_total, cd_size, cd_off = struct.unpack("<QQQ", z[32:56])
        self.rf.seek(cd_off)
        cd = self.rf.read(cd_size)
        entries = {}
        p = 0
        while p + 46 <= len(cd):
            if cd[p:p + 4] != b"PK\x01\x02":
                break
            (_sig, _vm, _vn, flag, method, _mt, _md, _crc, csize, usize, nlen, elen, clen,
             _dstart, _iattr, _eattr, lho) = struct.unpack("<IHHHHHHIIIHHHHHII", cd[p:p + 46])
            name = cd[p + 46:p + 46 + nlen].decode("utf-8", "replace")
            entries[name] = {
                "method": method, "csize": csize, "usize": usize, "lho": lho, "flag": flag,
            }
            p += 46 + nlen + elen + clen
        return entries

    def read_entry(self, name, limit=128 * 1024 * 1024):
        e = self.entries[name]
        if e["csize"] > limit:
            raise ValueError("%s is too large for a Range read (%d bytes)" % (name, e["csize"]))
        self.rf.seek(e["lho"])
        hdr = self.rf.read(30)
        if hdr[:4] != b"PK\x03\x04":
            raise ValueError("bad local header for %s" % name)
        nlen, elen = struct.unpack("<HH", hdr[26:30])
        self.rf.seek(e["lho"] + 30 + nlen + elen)
        raw = self.rf.read(e["csize"])
        if e["method"] == 0:
            return raw
        if e["method"] == 8:
            return zlib.decompressobj(-15).decompress(raw)
        raise ValueError("unsupported ZIP method %s for %s" % (e["method"], name))


class LocalZip:
    def __init__(self, path):
        self.zf = zipfile.ZipFile(path)
        self.entries = {
            i.filename: {"method": i.compress_type, "csize": i.compress_size, "usize": i.file_size}
            for i in self.zf.infolist()
        }

    def read_entry(self, name, limit=1024 * 1024 * 1024):
        return self.zf.read(name)


def download_apk(url, dest_dir):
    os.makedirs(dest_dir, exist_ok=True)
    name = os.path.basename(url.split("?")[0]) or "source.apk"
    if not name.lower().endswith((".apk", ".zip")):
        name += ".apk"
    dest = os.path.join(dest_dir, name)
    if os.path.isfile(dest) and os.path.getsize(dest) > 0:
        print("using existing APK: %s" % dest, flush=True)
        return dest
    tmp = dest + ".part"
    req = urllib.request.Request(url, headers={"User-Agent": "okhttp/4.12.0"})
    with urllib.request.urlopen(req, timeout=120) as r, open(tmp, "wb") as f:
        total = 0
        while True:
            chunk = r.read(1024 * 1024)
            if not chunk:
                break
            f.write(chunk)
            total += len(chunk)
            if total % (16 * 1024 * 1024) < 1024 * 1024:
                print("  downloaded %.1f MiB" % (total / 1024.0 / 1024.0), flush=True)
    os.replace(tmp, dest)
    print("downloaded APK: %s (%d bytes)" % (dest, os.path.getsize(dest)), flush=True)
    return dest


def read_json_text(blob):
    try:
        return json.loads(blob.decode("utf-8-sig"))
    except Exception:
        return None


def find_engines(zip_obj):
    found = {}
    for name in zip_obj.entries:
        if name.endswith("/Media/engineVersion.json"):
            tree = name[:-len("/Media/engineVersion.json")]
            if tree not in TREE_BY_GEN.values():
                continue
            try:
                obj = read_json_text(zip_obj.read_entry(name, 1024 * 1024))
            except Exception:
                continue
            if not isinstance(obj, dict) or "engineVersion" not in obj:
                continue
            ev = str(obj["engineVersion"])
            gen = ev[0] if ev and ev[0] in TREE_BY_GEN else None
            if not gen or TREE_BY_GEN[gen] != tree:
                continue
            res_ver = None
            rv_name = tree + "/res.version"
            if rv_name in zip_obj.entries:
                try:
                    rv = read_json_text(zip_obj.read_entry(rv_name, 1024 * 1024))
                    if isinstance(rv, dict):
                        res_ver = rv.get("version")
                except Exception:
                    pass
            found[ev] = {"engineVersion": int(ev), "generation": "v" + gen, "tree": tree, "res_version": res_ver}
    return found


def has_resources(zip_obj, tree):
    prefix = tree + "/"
    return any(n.startswith(prefix) and not n.endswith("/") for n in zip_obj.entries)


def select_generation(engine, engines, requested_generation):
    if requested_generation and requested_generation != "all":
        return (requested_generation.lstrip("v") == str(engine)[0])
    return True


def extract_apk(zip_obj, source, engines, out_dir, parts, want_engines, gen_filter, abi_filter):
    summary = []
    for ev, info in sorted(engines.items(), key=lambda kv: int(kv[0])):
        if want_engines and ev not in want_engines:
            continue
        if not select_generation(ev, engines, gen_filter):
            continue
        gen = str(ev)[0]
        tree = info["tree"]
        target = os.path.join(out_dir, ev)
        os.makedirs(target, exist_ok=True)
        files = []
        print("== engine %s (%s, %s)" % (ev, info["generation"], tree), flush=True)

        def save(rel, blob):
            path = os.path.join(target, rel)
            os.makedirs(os.path.dirname(path), exist_ok=True)
            with open(path, "wb") as f:
                f.write(blob)
            files.append({"path": rel, "size": len(blob)})

        if "metadata" in parts:
            for base in (tree, tree + "/Media"):
                for mn in META_NAMES:
                    name = base + "/" + mn
                    if name in zip_obj.entries:
                        rel = os.path.join("meta", name[len(tree) + 1:].replace("/", "_"))
                        save(rel, zip_obj.read_entry(name, 1024 * 1024))
            save("meta/engine.json", json.dumps(info, indent=1).encode("utf-8"))

        if "resources" in parts:
            prefix = tree + "/"
            for name in sorted(zip_obj.entries):
                if not name.startswith(prefix) or name.endswith("/"):
                    continue
                save(os.path.join("resources", name[len(prefix):]), zip_obj.read_entry(name))
            print("  resources: %d files" % sum(1 for f in files if f["path"].startswith("resources")), flush=True)

        if "libs" in parts:
            lib_name = LIB_BY_GEN[gen]
            for name in sorted(zip_obj.entries):
                if not name.startswith("lib/") or name.endswith("/"):
                    continue
                parts_name = name.split("/")
                if len(parts_name) < 3 or parts_name[-1] != lib_name:
                    continue
                abi = parts_name[1]
                if abi_filter and abi not in abi_filter:
                    continue
                save(os.path.join("lib", abi, lib_name), zip_obj.read_entry(name))
                print("  lib: %s" % name, flush=True)

        manifest = {
            "source": source,
            "engine": info,
            "parts": list(parts),
            "files": files,
            "total_uncompressed_bytes": sum(f["size"] for f in files),
        }
        with open(os.path.join(target, "manifest.json"), "w", encoding="utf-8") as f:
            json.dump(manifest, f, indent=1, sort_keys=True)
        summary.append({"engine": ev, "files": len(files), "bytes": manifest["total_uncompressed_bytes"]})
        print("  saved %d files, %.1f MiB -> %s" % (
            len(files), manifest["total_uncompressed_bytes"] / 1024.0 / 1024.0, target), flush=True)
    return summary


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--apk", required=True, help="local APK path or http(s) URL")
    ap.add_argument("--out", default=os.path.join("assets_out", "engines"), help="output directory")
    ap.add_argument("--engine", default=None, help="comma list of engine versions to extract (default all found)")
    ap.add_argument("--generation", default="all", help="v1, v2, v3, v4, or all (default all)")
    ap.add_argument("--parts", default="all", help="comma list: metadata,resources,libs (default all)")
    ap.add_argument("--abi", default=None, help="comma list of ABIs for libs (default all)")
    ap.add_argument("--list", action="store_true", help="list engine versions found in the APK and exit")
    ap.add_argument("--metadata-only", action="store_true", help="same as --parts metadata")
    ap.add_argument("--apk-cache", default=os.path.join("scratchpad", "apk_cache"), help="where remote APKs are saved before full extraction")
    args = ap.parse_args()

    parts = [p.strip().lower() for p in args.parts.split(",") if p.strip()]
    if args.metadata_only:
        parts = ["metadata"]
    if parts == ["all"]:
        parts = list(PARTS)
    bad = [p for p in parts if p not in PARTS]
    if bad:
        ap.error("unknown part(s): %s" % ", ".join(bad))
    if args.generation not in ("all", "v1", "v2", "v3", "v4"):
        ap.error("--generation must be all, v1, v2, v3, or v4")
    want_engines = set()
    if args.engine:
        want_engines = {v.strip() for v in args.engine.split(",") if v.strip()}
    abi_filter = {a.strip() for a in args.abi.split(",")} if args.abi else None

    is_url = args.apk.lower().startswith(("http://", "https://"))
    use_remote = is_url and (args.list or "resources" not in parts)
    try:
        if use_remote:
            zip_obj = RemoteZip(args.apk)
            source = args.apk
        else:
            path = download_apk(args.apk, args.apk_cache) if is_url else args.apk
            zip_obj = LocalZip(path)
            source = args.apk
        engines = find_engines(zip_obj)
        print("engines found: %s" % ", ".join(
            "%s (%s)" % (v, engines[v]["generation"]) for v in sorted(engines, key=int)), flush=True)
        if args.list:
            for ev in sorted(engines, key=int):
                info = dict(engines[ev])
                info["has_resources"] = has_resources(zip_obj, info["tree"])
                print(json.dumps(info, sort_keys=True))
            return 0
        result = extract_apk(zip_obj, source, engines, args.out, parts, want_engines, args.generation, abi_filter)
        if not result:
            print("no matching engine found", file=sys.stderr)
            return 1
        return 0
    except Exception as e:
        print("error: %s" % e, file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
