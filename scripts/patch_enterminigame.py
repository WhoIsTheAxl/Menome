#!/usr/bin/env python3
"""patch_enterminigame.py — drop the stale gameType override in EnterMiniGameTask.

The retail client is obfuscated, so the original EnterMiniGameTask class is
located by its surrounding package (com/sandboxol/gameblocky/web) and by the
mini-game dispatch call site. Wherever a method in that package assigns a
Dispatch.gameType field from a value that was loaded from the task's own
gameType field (p0), that assignment is removed so the server-provided type
survives. Idempotent and non-fatal when nothing matches.
"""
import os
import re
import sys
from pathlib import Path

NEEDLES = ("newMiniGameDispatcher", "MiniGameDispatch", "GameDispatch",
           "onEnterMiniGame")


def value_regs_from_p0(method_text: str) -> set:
    regs = set()
    for m in re.finditer(r"iget-object\s+(v\d+),\s*p0,\s*\S+->\S+:Ljava/lang/String;",
                         method_text):
        regs.add(m.group(1))
    return regs


def patch_file(path: Path, text: str) -> int:
    method_re = re.compile(r"(\.method.*?\.end method)", re.S)
    new_text = text
    removed_total = 0
    for mm in method_re.finditer(text):
        method = mm.group(1)
        # Only touch methods that participate in the mini-game dispatch flow.
        if not any(n in method for n in NEEDLES) and "Dispatch" not in method:
            continue
        regs = value_regs_from_p0(method)
        if not regs:
            continue
        lines = method.splitlines(keepends=True)
        out_lines = []
        removed = 0
        for line in lines:
            m = re.search(r"iput-object\s+(v\d+),\s*(v\d+),\s*\S+->\S+:Ljava/lang/String;",
                          line)
            if m and m.group(1) in regs:
                # Only remove assignments into a Dispatch.gameType field.
                if "Dispatch;->gameType" not in line and "Dispatch;->type" not in line:
                    out_lines.append(line)
                    continue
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
    candidates = []
    for smali in root.rglob("*.smali"):
        try:
            text = smali.read_text(encoding="utf-8", errors="ignore")
        except OSError:
            continue
        if ("gameblocky/web" in str(smali)
                or "greendao/entity/Dispatch" in str(smali)
                or any(n in text for n in NEEDLES)):
            candidates.append((smali, text))
    print("patch_enterminigame: scanning %d candidate file(s)" % len(candidates))
    hits = 0
    for smali, text in candidates:
        n = patch_file(smali, text)
        hits += n
        if n:
            print("patch_enterminigame: %s -> removed %d override(s)"
                  % (smali.relative_to(root), n))
    print("patch_enterminigame: total %d override(s) removed" % hits)
    return 0


if __name__ == "__main__":
    sys.exit(main())
