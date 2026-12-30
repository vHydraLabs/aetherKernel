#!/usr/bin/env python3
"""python3 feed_entry.py <zip> <build time> <LineageOS version> <owner/repo> <release tag>

Prints one build in the format of download.lineageos.org/api/v2 (what
LineageOS' Updater reads). The Updater offers it only if datetime is newer than
the phone's ro.build.date.utc, type matches ro.lineage.releasetype ("nightly"),
and os_sdk_level is not older than the phone's.
"""
import hashlib
import json
import os
import sys
import zipfile

z, ts, version, repo, tag = sys.argv[1:]
# Metadata as it is in the final zip (its ota-property-files match that zip).
meta = zipfile.ZipFile(z).read("META-INF/com/android/metadata").decode()
m = dict(l.split("=", 1) for l in meta.splitlines() if "=" in l)
if int(m["post-timestamp"]) != int(ts):
    raise SystemExit("post-timestamp in the zip differs from the build time")
h = hashlib.sha256()
with open(z, "rb") as f:
    while chunk := f.read(1 << 20):
        h.update(chunk)
name = os.path.basename(z)
print(json.dumps({
    "datetime": int(ts), "type": "nightly", "version": version,
    "files": [{
        "filename": name, "datetime": int(ts),
        "os_patch_level": m["post-security-patch-level"], "os_sdk_level": int(m["post-sdk-level"]),
        "ota_property_files": m.get("ota-property-files", ""),
        "sha256": h.hexdigest(), "size": os.path.getsize(z), "type": "nightly",
        "url": f"https://github.com/{repo}/releases/download/{tag}/{name}",
    }],
}, indent=2))
