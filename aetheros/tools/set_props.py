#!/usr/bin/env python3
"""Set properties in a build.prop: python3 set_props.py <build.prop> key=value... [+key=value...]

key=value: the key must already be in the file exactly once; its value changes.
+key=value: the key must not be in the file yet; the line is added at the end.
Nothing else changes.
"""
import sys

path, pairs = sys.argv[1], sys.argv[2:]
lines = open(path, encoding="utf-8").read().splitlines()
keys = [l.split("=", 1)[0] for l in lines]
new, add = {}, []
for p in pairs:
    k, v = p.lstrip("+").split("=", 1)
    n = keys.count(k)
    if p.startswith("+"):
        if n:
            raise SystemExit(f"{path}: {k} is already set")
        add.append(f"{k}={v}")
    else:
        if n != 1:
            raise SystemExit(f"{path}: {k} found {n} times")
        new[k] = v
out = [f"{k}={new[k]}" if k in new else l for k, l in zip(keys, lines)] + add
open(path, "w", encoding="utf-8").write("\n".join(out) + "\n")
