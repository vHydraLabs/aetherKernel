#!/usr/bin/env python3
"""python3 lineage_build.py <builds.json from LineageOS' API> <YYYYMMDD>

Prints "filename url sha256" of that day's signed zip, or exits non-zero.
"""
import json
import sys

for b in json.load(open(sys.argv[1])):
    for f in b["files"]:
        if f["filename"].endswith("-signed.zip") and f"-{sys.argv[2]}-" in f["filename"]:
            print(f["filename"], f["url"], f["sha256"])
            sys.exit()
sys.exit(f"no LineageOS build dated {sys.argv[2]} for this device")
