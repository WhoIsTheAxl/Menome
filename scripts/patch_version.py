#!/usr/bin/env python3
"""Stamp the build version into the APK and update its manifest version.

Version is taken from MENOME_VERSION (for example "0.0.1" or "v0.0.1").
If unset, the newest "build-v0.0.*" git tag is used, else "0.0.0-dev".

Writes:
  <apktool_out>/assets/localapi/version.txt  — read by com.localapi.Version
  <apktool_out>/apktool.yml                  — versionName / versionCode
"""
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent


def detect_version() -> str:
    ver = os.environ.get("MENOME_VERSION", "").strip()
    if ver:
        return ver.lstrip("vV")
    try:
        out = subprocess.check_output(
            ["git", "tag", "-l", "build-v0.0.*"],
            cwd=Path(__file__).resolve().parent.parent, text=True)
        nums = []
        for t in out.split():
            m = re.fullmatch(r"build-v0\.0\.(\d+)", t.strip())
            if m:
                nums.append(int(m.group(1)))
        if nums:
            return "0.0.%d" % (max(nums) + 1)
    except Exception:
        pass
    return "0.0.0-dev"


def main() -> int:
    root = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("build/apktool_out")
    ver = detect_version()
    print("build version: v%s" % ver)

    asset = root / "assets" / "localapi" / "version.txt"
    asset.parent.mkdir(parents=True, exist_ok=True)
    asset.write_text(ver + "\n", encoding="utf-8")

    yml = root / "apktool.yml"
    if yml.exists():
        text = yml.read_text(encoding="utf-8", errors="ignore")
        new_text = re.sub(r"(?m)^(\s*versionName:\s*).*$", r"\g<1>" + ver, text, count=1)
        m = re.fullmatch(r"0\.0\.(\d+)", ver)
        if m:
            code = str(4003 + int(m.group(1)))
            new_text = re.sub(r"(?m)^(\s*versionCode:\s*).*$", r"\g<1>" + code, new_text, count=1)
        if new_text != text:
            yml.write_text(new_text, encoding="utf-8")
            print("apktool.yml version updated")

    # Rebrand the app name on the loading/about screens.
    for strings_path in root.rglob("strings.xml"):
        try:
            text = strings_path.read_text(encoding="utf-8", errors="ignore")
            new_text = re.sub(
                r'(<string name="appName">).*?(</string>)',
                r'\g<1>Menome\g<2>', text)
            for old in ("BlockMan Go", "Blockman GO", "BlockMan GO", "Blockman Go"):
                new_text = new_text.replace(old, "Menome")
            if new_text != text:
                strings_path.write_text(new_text, encoding="utf-8")
                print("rebranded appName in " + str(strings_path))
        except Exception as e:
            print("WARN: strings patch failed for " + str(strings_path) + ": " + str(e))

    # Loading screen hardcoded client version (const-string, not only o.smali).
    patched_version = 0
    const_re = re.compile(
        r'(const-string(?:/jumbo)?\s+[vp]\d+,\s*")(1\.24\.4)(")')
    for smali_path in root.rglob("*.smali"):
        try:
            text = smali_path.read_text(encoding="utf-8", errors="ignore")
            if '"1.24.4"' not in text:
                continue
            new_text, n = const_re.subn(
                lambda m: m.group(1) + ver + m.group(3), text)
            if n:
                smali_path.write_text(new_text, encoding="utf-8")
                patched_version += n
                print("patched %d loading version string(s) in %s" % (n, smali_path))
        except Exception as e:
            print("WARN: smali version patch failed: " + str(e))
    if patched_version == 0:
        print("WARN: no hardcoded 1.24.4 const-string found in smali")

    # Blockman Go logo is baked into images, not only strings. Replace the
    # loading-screen images with the Menome branding assets.
    branding = REPO / "assets" / "branding"
    logo = branding / "ic_bmg_logo.webp"
    loading = branding / "gameloading.png"
    image_targets = []
    if logo.is_file():
        for p in root.rglob("ic_bmg_logo.*"):
            image_targets.append((p, logo))
    if loading.is_file():
        for p in root.rglob("gameloading.png"):
            image_targets.append((p, loading))
    if branding.is_dir():
        for p in list(root.rglob("ic_bmg_logo.*")):
            if p.suffix.lower() == ".webp":
                image_targets.append((p, logo))
    done = set()
    for dst, src in image_targets:
        try:
            if not src.is_file() or dst in done:
                continue
            shutil.copyfile(src, dst)
            done.add(dst)
            print("replaced loading image %s" % dst.relative_to(root))
        except Exception as e:
            print("WARN: branding image patch failed for %s: %s" % (dst, e))

    # The animated start banner still draws the old logo. Hide the SVGA
    # banner so the loading screen shows the Menome logo and background only.
    svga_re = re.compile(
        r'<com\.opensource\.svgaplayer\.SVGAImageView\b[^>]*>')
    for xml_path in root.rglob("fragment_refresh_data.xml"):
        try:
            text = xml_path.read_text(encoding="utf-8", errors="ignore")
            def hide_banner(m):
                tag = m.group(0)
                if ("iv_banner" not in tag and "7F0902AD" not in tag
                        and "7f0902ad" not in tag):
                    return tag
                if "android:visibility" in tag:
                    return re.sub(r'android:visibility="[^"]*"',
                                  'android:visibility="gone"', tag, count=1)
                if tag.endswith("/>"):
                    return tag[:-2].rstrip() + ' android:visibility="gone" />'
                return tag[:-1].rstrip() + ' android:visibility="gone" >'
            new_text = svga_re.sub(hide_banner, text)
            if new_text != text:
                xml_path.write_text(new_text, encoding="utf-8")
                print("hid branded start banner in " + str(xml_path))
        except Exception as e:
            print("WARN: start banner patch failed: " + str(e))

    # Any remaining "Blockman Go" text in layouts and XML.
    for xml_path in root.rglob("*.xml"):
        try:
            text = xml_path.read_text(encoding="utf-8", errors="ignore")
            new_text = text
            for old in ("BlockMan Go", "Blockman GO", "BlockMan GO", "Blockman Go"):
                new_text = new_text.replace(old, "Menome")
            if new_text != text:
                xml_path.write_text(new_text, encoding="utf-8")
        except Exception:
            pass
    return 0


if __name__ == "__main__":
    sys.exit(main())
