#!/usr/bin/env python3
"""Insert the LocalServer bootstrap hook into the app's Application subclass.

Ported from Volkr-Learn's patch_bootstrap.py. Volkr's build had one fixed class
(com/disabngo/blockynexus/App.smali); the retail 1.24.4 APK does not use that
class, so this version discovers the target instead: any smali file whose
.super is BaseApplication is a candidate, and the hook is inserted right after
the super onCreate() call, before any activity can fire a network request.

    invoke-super {p0}, ...BaseApplication;->onCreate()V
    invoke-static {p0}, Lcom/localapi/LocalServer;->startIfNeeded(...)V

Idempotent. Exits non-zero only when no candidate exists at all.
The BaseApplication.onCreate anchor is the same one Volkr's script used; it was
verified there against the 1.24.4 class tree, not re-verified here.
"""
import os
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
APKTOOL_DIR = Path(os.environ.get("MENOME_APKTOOL_DIR",
                                  str(REPO / "build" / "apktool_out")))

HOOK = ("    invoke-static {p0}, Lcom/localapi/LocalServer;"
        "->startIfNeeded(Landroid/content/Context;)V\n")
SUPER_CLASS = ".super Lcom/sandboxol/common/base/app/BaseApplication;"
SUPER_CALL = ("invoke-super {p0}, Lcom/sandboxol/common/base/app/"
              "BaseApplication;->onCreate()V")


def candidates(root: Path):
    """Every smali file that subclasses BaseApplication."""
    out = []
    for smali in root.rglob("*.smali"):
        try:
            text = smali.read_text(encoding="utf-8", errors="ignore")
        except OSError:
            continue
        if SUPER_CLASS in text:
            out.append(smali)
    return out


def patch(path: Path) -> bool:
    text = path.read_text(encoding="utf-8", errors="ignore")
    if "LocalServer;->startIfNeeded" in text:
        print(f"hook already present in {path}")
        return False
    if SUPER_CALL not in text:
        print(f"skip: {path} subclasses BaseApplication but has no onCreate super call")
        return False
    patched = text.replace(SUPER_CALL + "\n", SUPER_CALL + "\n\n" + HOOK, 1)
    # apktool keeps the .line directive after the super call; the hook must sit
    # between it and the next invoke-direct — placing it right after super is safe.
    path.write_text(patched, encoding="utf-8")
    print(f"hook inserted into {path}")
    return True


def main() -> int:
    target = Path(sys.argv[1]) if len(sys.argv) > 1 else None
    if target is not None:
        if not target.is_file():
            sys.exit(f"error: {target} not found")
        patch(target)
        return 0
    if not APKTOOL_DIR.is_dir():
        sys.exit(f"error: {APKTOOL_DIR} not found — run apktool d first")
    found = candidates(APKTOOL_DIR)
    if not found:
        sys.exit(f"error: no BaseApplication subclass under {APKTOOL_DIR}")
    hits = sum(1 for c in found if patch(c))
    print(f"{hits} of {len(found)} candidate(s) patched")
    return 0


if __name__ == "__main__":
    sys.exit(main())
