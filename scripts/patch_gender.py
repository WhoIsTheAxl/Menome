#!/usr/bin/env python3
"""patch_gender.py — allow gender (sex) modification in UpdateUserInfoViewModel.

The retail client's onClickSex() is a hard-coded toast ("Oops! Cannot modify
gender at the moment"). This patch replaces it with a toggle that flips the
account sex, updates the displayed field, persists via changeInfo, and refreshes
the profile progress. Idempotent.
"""
import os
import re
import sys
from pathlib import Path

TARGET_REL = "com/sandboxol/blockymods/view/fragment/updateuserinfo/UpdateUserInfoViewModel.smali"
MARKER = "showShortNegativeTipToast"

NEW_METHOD = '''.method private onClickSex()V
    .locals 6

    invoke-static {}, Lcom/sandboxol/center/entity/AccountCenter;->newInstance()Lcom/sandboxol/center/entity/AccountCenter;
    move-result-object v0

    iget-object v0, v0, Lcom/sandboxol/center/entity/AccountCenter;->sex:Landroidx/databinding/ObservableField;

    invoke-virtual {v0}, Landroidx/databinding/ObservableField;->get()Ljava/lang/Object;
    move-result-object v0

    check-cast v0, Ljava/lang/Integer;

    invoke-virtual {v0}, Ljava/lang/Integer;->intValue()I
    move-result v0

    const/4 v1, 0x1

    if-ne v0, v1, :cond_new2

    const/4 v2, 0x2

    goto :cond_set

    :cond_new2
    const/4 v2, 0x1

    :cond_set
    invoke-static {}, Lcom/sandboxol/center/entity/AccountCenter;->newInstance()Lcom/sandboxol/center/entity/AccountCenter;
    move-result-object v3

    invoke-virtual {v3, v2}, Lcom/sandboxol/center/entity/AccountCenter;->setSex(I)V

    iget-object v3, p0, Lcom/sandboxol/blockymods/view/fragment/updateuserinfo/UpdateUserInfoViewModel;->c:Lcom/sandboxol/greendao/entity/User;

    invoke-virtual {v3, v2}, Lcom/sandboxol/greendao/entity/User;->setSex(I)V

    const/4 v3, 0x1

    if-ne v2, v3, :cond_str2

    const v3, 0x7f110040

    goto :cond_strset

    :cond_str2
    const v3, 0x7f11003a

    :cond_strset
    iget-object v4, p0, Lcom/sandboxol/blockymods/view/fragment/updateuserinfo/UpdateUserInfoViewModel;->a:Landroid/content/Context;

    invoke-virtual {v4, v3}, Landroid/content/Context;->getString(I)Ljava/lang/String;
    move-result-object v4

    iget-object v5, p0, Lcom/sandboxol/blockymods/view/fragment/updateuserinfo/UpdateUserInfoViewModel;->d:Landroidx/databinding/ObservableField;

    invoke-virtual {v5, v4}, Landroidx/databinding/ObservableField;->set(Ljava/lang/Object;)V

    invoke-virtual {p0}, Lcom/sandboxol/blockymods/view/fragment/updateuserinfo/UpdateUserInfoViewModel;->f()V

    invoke-direct {p0}, Lcom/sandboxol/blockymods/view/fragment/updateuserinfo/UpdateUserInfoViewModel;->l()V

    return-void
.end method
'''


def main() -> int:
    root = Path(sys.argv[1] if len(sys.argv) > 1 else "build/apktool_out")
    if not root.is_dir():
        print("patch_gender: smali root %s not found - skip" % root)
        return 0
    target = None
    for smali in root.rglob("UpdateUserInfoViewModel.smali"):
        target = smali
        break
    if target is None:
        print("patch_gender: UpdateUserInfoViewModel.smali not found - skip")
        return 0
    text = target.read_text(encoding="utf-8", errors="ignore")
    if MARKER not in text:
        print("patch_gender: already patched or marker absent - skip")
        return 0
    # replace the method block
    method_re = re.compile(r"\.method private onClickSex\(\)V.*?\.end method", re.S)
    new_text, n = method_re.subn(NEW_METHOD.strip(), text, count=1)
    if n == 0:
        print("patch_gender: method not found - skip")
        return 0
    target.write_text(new_text, encoding="utf-8")
    print("patch_gender: patched %s" % target.relative_to(root))
    return 0


if __name__ == "__main__":
    sys.exit(main())
PYEOF