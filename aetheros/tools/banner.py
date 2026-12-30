#!/usr/bin/env python3
"""python3 banner.py <updater-script> <aetherOS version> <LineageOS version> <LineageOS date>

Adds a few ui_print lines before LineageOS' "Target:" line. Every assert and
step of LineageOS' script stays.
"""
import sys

path, ver, los, date = sys.argv[1:]
s = open(path).read()
anchor = 'ui_print("Target: '
if s.count(anchor) != 1:
    raise SystemExit("no Target line in updater-script")
banner = (f'ui_print(" ");\nui_print("aetherOS {ver}  Rio de Janeiro");\n'
          f'ui_print("based on LineageOS {los} ({date})");\nui_print("kernel: aetherKernel 27.0");\n'
          'ui_print(" ");\n')
open(path, "w").write(s.replace(anchor, banner + anchor))
