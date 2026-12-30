#!/usr/bin/env python3
"""Set existing properties in a build.prop: python3 set_props.py <build.prop> key=value...

Every key must already be in the file exactly once; nothing else changes.
"""
import sys

path, pairs = sys.argv[1], sys.argv[2:]
new = dict(p.split("=", 1) for p in pairs)
lines = open(path, encoding="utf-8").read().splitlines()
for k in new:
    n = sum(l.split("=", 1)[0] == k for l in lines)
    if n != 1:
        raise SystemExit(f"{path}: {k} found {n} times")
out = [f"{l.split('=', 1)[0]}={new[l.split('=', 1)[0]]}" if l.split("=", 1)[0] in new else l for l in lines]
open(path, "w", encoding="utf-8").write("\n".join(out) + "\n")
