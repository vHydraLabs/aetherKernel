#!/usr/bin/env python3
"""python3 add_recovery.py <updater-script>

Has the installer flash recovery.img (the aetherOS recovery: LineageOS' own, that
also accepts the aetherOS release key) right after dtbo. LineageOS ships
recovery.img in the zip but never flashes it.
"""
import sys

p = sys.argv[1]
s = open(p).read()
anchor = 'package_extract_file("dtbo.img", "/dev/block/by-name/dtbo");\n'
step = ('ui_print("Installing aetherOS recovery...");\n'
        'package_extract_file("recovery.img", "/dev/block/bootdevice/by-name/recovery");\n')
if s.count(anchor) != 1:
    sys.exit(f"{p}: dtbo step found {s.count(anchor)} times")
if "recovery.img" in s:
    sys.exit(f"{p}: already flashes recovery.img")
s = s.replace(anchor, anchor + step)
open(p, "w").write(s)
print(f"{p}: recovery.img flashed after dtbo")
