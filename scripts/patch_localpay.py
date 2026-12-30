#!/usr/bin/env python3
"""patch_localpay.py — route Google Play purchases to the local free purchase
bridge on devices without Google services (e.g. Huawei).

The client's GooglePlayPayService.startPay checks ChannelManager.isHasGoogleService
and shows "Please download Google Store first" when Google Play is missing. This
patch replaces that method body with a call to LocalPay.start(Activity, productId)
in the injected localapi classes6.dex, which credits the product on the embedded
server and refreshes the wallet.
"""
import os
import re
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
APKTOOL_DIR = Path(os.environ.get("MENOME_APKTOOL_DIR",
                                  str(REPO / "build" / "apktool_out")))

CLASS_REL = Path("com/sandboxol/googlepay/billing/GooglePlayPayService.smali")
METHOD_RE = re.compile(
    r"(\.method public startPay\(Landroid/app/Activity;Ljava/lang/String;"
    r"Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;\)V\s*\n)"
    r".*?(\n\.end method)",
    re.S,
)
REPLACEMENT = (
    "    .registers 6\n"
    "\n"
    "    invoke-static {p1, p2}, Lcom/localapi/LocalPay;"
    "->start(Landroid/app/Activity;Ljava/lang/String;)V\n"
    "\n"
    "    return-void"
)


def main() -> int:
    if not APKTOOL_DIR.is_dir():
        sys.exit(f"error: {APKTOOL_DIR} not found — run apktool d first")
    hits = list(APKTOOL_DIR.rglob(str(CLASS_REL)))
    if not hits:
        sys.exit("error: GooglePlayPayService.smali not found under apktool_out")
    path = hits[0]
    text = path.read_text(encoding="utf-8", errors="ignore")
    if "Lcom/localapi/LocalPay;->start" in text:
        print(f"localpay patch already present in {path}")
        return 0
    m = METHOD_RE.search(text)
    if not m:
        sys.exit(f"error: startPay(5-arg) method not found in {path}")
    patched = text[:m.start(2)] + "\n" + REPLACEMENT + text[m.end(1):]
    # Simpler: rebuild the matched region
    patched = text[:m.start()] + m.group(1) + REPLACEMENT + "\n.end method" + text[m.end():]
    path.write_text(patched, encoding="utf-8")
    print(f"localpay patch applied to {path.relative_to(APKTOOL_DIR)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
