#!/usr/bin/env python3
"""Set android:debuggable="true" on the <application> element.

Idempotent. Enables attaching a debugger / non-root Frida to the app.
"""
import os, re, sys
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
APKTOOL_DIR = Path(os.environ.get("MENOME_APKTOOL_DIR", str(REPO / "build" / "apktool_out")))

def main():
    manifest = APKTOOL_DIR / "AndroidManifest.xml"
    if not manifest.is_file():
        print(f"error: {manifest} not found", file=sys.stderr)
        sys.exit(1)
    text = manifest.read_text(encoding="utf-8")
    if 'android:debuggable="true"' in text:
        print("debuggable already true")
        return
    text = re.sub(r'\s*android:debuggable="[^"]*"', "", text)
    text = re.sub(r"(<application\b[^>]*?)(>)", r'\1 android:debuggable="true"\2', text, count=1)
    manifest.write_text(text, encoding="utf-8")
    print("set android:debuggable=true")

if __name__ == "__main__":
    sys.exit(main())
