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
import subprocess
import sys
from pathlib import Path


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
            new_text = new_text.replace("BlockMan Go", "Menome")
            new_text = new_text.replace("Blockman GO", "Menome")
            if new_text != text:
                strings_path.write_text(new_text, encoding="utf-8")
                print("rebranded appName in " + str(strings_path))
        except Exception as e:
            print("WARN: strings patch failed for " + str(strings_path) + ": " + str(e))

    # Loading screen hardcoded client version.
    for smali_path in root.rglob("o.smali"):
        if "p017p" not in str(smali_path):
            continue
        try:
            text = smali_path.read_text(encoding="utf-8", errors="ignore")
            new_text = text.replace('"1.24.4"', '"' + ver + '"')
            if new_text != text:
                smali_path.write_text(new_text, encoding="utf-8")
                print("patched loading version in " + str(smali_path))
        except Exception as e:
            print("WARN: smali version patch failed: " + str(e))

    # Any remaining "BlockMan Go" text in layouts.
    for xml_path in root.rglob("*.xml"):
        try:
            text = xml_path.read_text(encoding="utf-8", errors="ignore")
            new_text = text.replace("BlockMan Go", "Menome")
            if new_text != text:
                xml_path.write_text(new_text, encoding="utf-8")
        except Exception:
            pass
    return 0


if __name__ == "__main__":
    sys.exit(main())
