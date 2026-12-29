#!/usr/bin/env python3
"""patch_enterminigame.py — drop the stale gameType override in EnterMiniGameTask.

EnterMiniGameTask (com.sandboxol.web) overwrites the server-provided
Dispatch.gameType with the client's stale UserInfo.gameType after the
mini-game dispatch returns. On the local world the server's type is the
g-prefixed engine id (g1048 etc.); the stale client value is a numeric/old
id, so the engine loads the wrong game (e.g. Skyblock Mining runs another
game). Removing the override keeps the server's type.

Idempotent: runs again as a no-op when the override is already gone.
Non-fatal when the class is absent.
"""
import os
import sys
from pathlib import Path

TARGET_CLASS = "EnterMiniGameTask.smali"
OVERRIDE_FIELD = "Lcom/sandboxol/web/Dispatch;->gameType:Ljava/lang/String;"


def patch_file(path: Path) -> int:
    text = path.read_text(encoding="utf-8", errors="ignore")
    lines = text.splitlines(keepends=True)
    out = []
    removed = 0
    for line in lines:
        if "iput-object" in line and OVERRIDE_FIELD in line:
            removed += 1
            continue
        out.append(line)
    if removed:
        path.write_text("".join(out), encoding="utf-8")
    return removed


def main() -> int:
    root = Path(sys.argv[1] if len(sys.argv) > 1 else "build/apktool_out")
    if not root.is_dir():
        print("patch_enterminigame: smali root %s not found - skip" % root)
        return 0
    hits = 0
    files = 0
    for smali in root.rglob(TARGET_CLASS):
        files += 1
        n = patch_file(smali)
        hits += n
        print("patch_enterminigame: %s -> removed %d override(s)" % (smali.relative_to(root), n))
    if files == 0:
        print("patch_enterminigame: no EnterMiniGameTask.smali found under %s (nothing to do)" % root)
    else:
        print("patch_enterminigame: %d file(s) scanned, %d override(s) removed" % (files, hits))
    return 0


if __name__ == "__main__":
    sys.exit(main())
