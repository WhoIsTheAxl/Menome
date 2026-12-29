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


import re


def value_regs_from_p0(method_text: str) -> set:
    """Registers loaded via `iget-object vX, p0, ...:Ljava/lang/String;`."""
    regs = set()
    for m in re.finditer(r"iget-object\s+(v\d+),\s*p0,\s*\S+->\S+:Ljava/lang/String;", method_text):
        regs.add(m.group(1))
    return regs


def patch_obfuscated(path: Path, text: str) -> int:
    """Remove iput-object lines whose value came from p0's gameType field."""
    # Process method by method so register sets stay local.
    method_re = re.compile(r"(\.method.*?\.end method)", re.S)
    removed_total = 0
    new_text = text
    for mm in method_re.finditer(text):
        method = mm.group(1)
        if "GameDispatch" not in method:
            continue
        regs = value_regs_from_p0(method)
        if not regs:
            continue
        lines = method.splitlines(keepends=True)
        out_lines = []
        removed = 0
        for line in lines:
            m = re.search(r"iput-object\s+(v\d+),\s*(v\d+),\s*\S+->\S+:Ljava/lang/String;", line)
            if m and m.group(1) in regs:
                removed += 1
                continue
            out_lines.append(line)
        if removed:
            new_method = "".join(out_lines)
            new_text = new_text.replace(method, new_method, 1)
            removed_total += removed
    if removed_total:
        path.write_text(new_text, encoding="utf-8")
    return removed_total


def main() -> int:
    root = Path(sys.argv[1] if len(sys.argv) > 1 else "build/apktool_out")
    if not root.is_dir():
        print("patch_enterminigame: smali root %s not found - skip" % root)
        return 0
    # The retail APK is obfuscated, so the class is not named EnterMiniGameTask.
    # Locate it by its distinctive log tag instead.
    # Try several anchors; retail APK is obfuscated and may have dropped logs.
    needles = ("Web:Enter.GameDispatch", "Enter.GameDispatch", "GameDispatch",
               "miniGameDispatcher", "/v1/dispatch", "onEnterMiniGame")
    candidates = []
    for smali in root.rglob("*.smali"):
        try:
            text = smali.read_text(encoding="utf-8", errors="ignore")
        except OSError:
            continue
        if any(n in text for n in needles):
            candidates.append((smali, text))
    print("patch_enterminigame: found %d candidate file(s) containing GameDispatch log" % len(candidates))
    hits = 0
    print("patch_enterminigame: candidate paths:")
    for smali, text in candidates:
        print("  " + str(smali.relative_to(root)))
    for smali, text in candidates:
        # Show a snippet for the first few candidates only.
        if candidates.index((smali, text)) < 5:
            idx = -1
            for n in needles:
                idx = text.find(n)
                if idx >= 0:
                    break
            if idx >= 0:
                start = max(0, idx - 300)
                end = min(len(text), idx + 300)
                print("SNIPPET_START " + str(smali.relative_to(root)))
                print(text[start:end])
                print("SNIPPET_END")
        n = patch_obfuscated(smali, text)
        hits += n
        print("patch_enterminigame: %s -> removed %d override(s)" % (smali.relative_to(root), n))
    if not candidates:
        print("patch_enterminigame: no candidate found (nothing to do)")
    print("patch_enterminigame: total %d override(s) removed" % hits)
    return 0


if __name__ == "__main__":
    sys.exit(main())
