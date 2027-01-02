#!/usr/bin/env python3
"""Inject the MT Data Files Provider (DocumentsProvider) into AndroidManifest.xml.

Adds a <provider> and a wake-up <activity> so MT Manager (and other SAF clients)
can browse the app's private data dir without root.
"""
import os, sys
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
APKTOOL_DIR = Path(os.environ.get("MENOME_APKTOOL_DIR", str(REPO / "build" / "apktool_out")))

PROVIDER = '''        <provider
            android:name="bin.mt.file.content.MTDataFilesProvider"
            android:authorities="com.sandboxol.blockymods.MTDataFilesProvider"
            android:exported="true"
            android:grantUriPermissions="true"
            android:permission="android.permission.MANAGE_DOCUMENTS">
            <intent-filter>
                <action android:name="android.content.action.DOCUMENTS_PROVIDER" />
            </intent-filter>
        </provider>
        <activity
            android:name="bin.mt.file.content.MTDataFilesWakeUpActivity"
            android:taskAffinity="com.sandboxol.blockymods.MTDataFilesWakeUp"
            android:excludeFromRecents="true"
            android:exported="true"
            android:noHistory="true" />
'''

def main():
    manifest = APKTOOL_DIR / "AndroidManifest.xml"
    if not manifest.is_file():
        print(f"error: {manifest} not found", file=sys.stderr)
        sys.exit(1)
    text = manifest.read_text(encoding="utf-8")
    if "MTDataFilesProvider" in text:
        print("provider already present")
        return
    # insert before </application>
    marker = "</application>"
    if marker not in text:
        print("error: </application> not found", file=sys.stderr)
        sys.exit(1)
    text = text.replace(marker, PROVIDER + "    " + marker, 1)
    manifest.write_text(text, encoding="utf-8")
    print("injected MTDataFilesProvider")

if __name__ == "__main__":
    sys.exit(main())
