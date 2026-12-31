#!/usr/bin/env python3
"""python3 add_magisk.py <updater-script> <Magisk version>

Adds the Magisk step at the end of LineageOS' updater-script, after boot and
dtbo are flashed (before the final set_progress). It runs
aetheros/magisk/install.sh with Magisk's busybox; if it fails, the zip says
so and carries on: aetherOS stays installed, without root.
"""
import sys

path, ver = sys.argv[1:]
s = open(path).read()
anchor = "set_progress(1.000000);"
if s.count(anchor) != 1 or s.rfind(anchor) < s.find('package_extract_file("boot.img"'):
    raise SystemExit("updater-script: expected one final set_progress after the boot flash")
if "aether-magisk" in s:
    raise SystemExit("updater-script: Magisk step already there")
step = (
    'ui_print(" ");\n'
    f'ui_print("Installing Magisk {ver} (root)...");\n'
    'package_extract_dir("aetheros/magisk", "/tmp/aether-magisk");\n'
    'set_metadata_recursive("/tmp/aether-magisk", "uid", 0, "gid", 0, "dmode", 0755, "fmode", 0755);\n'
    'run_program("/tmp/aether-magisk/busybox", "sh", "/tmp/aether-magisk/install.sh", "/tmp/aether-magisk") == "0" ||\n'
    '  ui_print("Magisk was not installed (see the recovery log): aetherOS is installed, without root.");\n'
)
open(path, "w").write(s.replace(anchor, step + anchor))
