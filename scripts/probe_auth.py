#!/usr/bin/env python3
"""Try alternative 3.36.1 auth endpoints for a usable Access-Token.

Does not use /user/api/v5/account/auth-token. Tries guest/tourist/temporary
login flows and prints status + response body for each variant.

Needs: pip install pycryptodome
"""

import sys

from probe_live import DEVICE_ID, UID, base_headers, md5_hex, signed_call, send, wire_token


def raw_call(method, path, query, headers, body=None):
    return send(method, path, query, headers, body)


def try_call(label, method, path, query="", body=None, filtered=True, jwt=None):
    st, txt = signed_call(method, path, query=query, body=body, jwt=jwt, filtered=filtered)
    print("\n=== %s ===" % label)
    print("%s %s%s  [%s]" % (method, path, ("?" + query) if query else "",
                              "filtered" if filtered else "md5+device"))
    if body is not None:
        print("body:", body)
    print(st, txt[:500])
    return st, txt


def main():
    which = sys.argv[1] if len(sys.argv) > 1 else "all"

    if which in ("all", "visitor"):
        body = {"imei": DEVICE_ID}
        try_call("visitor filtered", "POST", "/user/api/v1/visitor", body=body, filtered=True)
        try_call("visitor md5+device", "POST", "/user/api/v1/visitor", body=body, filtered=False)

    if which in ("all", "tourist"):
        path = "/user/api/v3/account/tourist/login"
        variants = [
            ("tourist?appType=android empty body", "appType=android", {}),
            ("tourist?appType=android touristId body", "appType=android", {"touristId": DEVICE_ID}),
            ("tourist?appType=android&touristId body {}",
             "appType=android&touristId=" + DEVICE_ID, {}),
            ("tourist?appType=android no body", "appType=android", None),
        ]
        for label, q, b in variants:
            try_call(label, "POST", path, query=q, body=b, filtered=True)
        try_call("tourist md5+device", "POST", path, query="appType=android",
                 body={"touristId": DEVICE_ID}, filtered=False)

    if which in ("all", "temporary"):
        for path in ("/user/api/v1/temporary/login", "/user/api/v2/temporary/login"):
            for b in ({"deviceId": DEVICE_ID}, {"imei": DEVICE_ID}, {}):
                try_call("temporary %s" % path, "POST", path, body=b, filtered=True)

    if which in ("all", "renew"):
        try_call("app renew GET", "GET", "/user/api/v2/app/renew",
                 query="userId=" + UID, filtered=True)
        try_call("app renew POST", "POST", "/user/api/v1/app/renew",
                 body={"userId": int(UID)}, filtered=True)

    if which in ("all", "other"):
        try_call("v3 login", "POST", "/user/api/v3/login", body={}, filtered=True)
        try_call("v4 account login", "POST", "/user/api/v4/account/login", body={}, filtered=True)
        try_call("v2 login", "POST", "/user/api/v2/login", body={"imei": DEVICE_ID}, filtered=True)
        try_call("tp login", "POST", "/user/api/v1/account/tp/login", body={}, filtered=True)


if __name__ == "__main__":
    main()
