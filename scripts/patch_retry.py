#!/usr/bin/env python3
"""Raise the client's RakNet connect retry window in libBlockMan.so.

The native client retries a failed game-server connection only while
`currentTime - StartRetryConnectTime < MaxRetryConnectTime`, with
MaxRetryConnectTime = 10000 ms (about 21 s of retries from the first
failure). The Box64-emulated GameServer can take about 45 s to listen,
so the client gives up before the server is ready.

Two AArch64 instructions in ClientNetworkCore::handleConnectEvent set
that value to 10000 (0x2710):
  0xf581dc  mov w2,  #0x2710   (putIntPrefs on connect success)
  0xf58898  mov w21, #0x2710   (fallback when the pref is 0)
Both are patched to 65535 ms (0xffff), the largest value that fits in
one MOVZ instruction. This file is specific to libBlockMan.so from
base-apk-1.24.4.apk; the patch checks the exact old instruction words.
"""
import struct
import sys

REL = "build/apktool_out/lib/arm64-v8a/libBlockMan.so"
# file offset (== virtual address in this .so) -> (rd, old_word)
PATCHES = {
    0xF581DC: (2, 0x5284E202),
    0xF58898: (21, 0x5284E215),
}
NEW_IMM = 0xFFFF  # 65535 ms


def main():
    data = bytearray(open(REL, "rb").read())
    changed = 0
    for off, (rd, old_word) in PATCHES.items():
        new_word = 0x52800000 | (NEW_IMM << 5) | rd
        cur = struct.unpack_from("<I", data, off)[0]
        if cur == new_word:
            print("retry patch already present at 0x%x" % off)
            continue
        if cur != old_word:
            print("FATAL: unexpected instruction at 0x%x: 0x%08x" % (off, cur))
            return 1
        struct.pack_into("<I", data, off, new_word)
        print("retry patch: 0x%x 0x%08x -> 0x%08x" % (off, cur, new_word))
        changed += 1
    if changed:
        open(REL, "wb").write(data)
    print("retry retry window: %d ms (changed=%d)" % (NEW_IMM, changed))
    return 0


if __name__ == "__main__":
    sys.exit(main())
