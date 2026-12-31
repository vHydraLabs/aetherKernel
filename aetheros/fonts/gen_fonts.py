#!/usr/bin/env python3
"""aetherOS system font: Inter everywhere, through /product/etc/fonts_customization.xml.

    python3 gen_fonts.py <LineageOS fonts_customization.xml> <out.xml>

Android reads /product/etc/fonts_customization.xml at boot (FontListParser):
a "new-named-family" there replaces the system family of the same name
("The OEM customization overrides system named family"). LineageOS uses the
file to define Google Sans Flex families (google-sans, google-sans-text, the
variable-* type scale, the clock fonts...), which SystemUI, Settings and the
other platform apps use; apps that ask for the default font get "sans-serif"
(Roboto, from /system/etc/fonts.xml).

This keeps every family and alias of LineageOS' file, with the same names,
weights, styles and fallbacks, and points each font at Inter (variable font,
SIL Open Font License, files in this folder): wght keeps its value, opsz is
clamped to Inter's range (14-32), axes Inter does not have are dropped, and
italic fonts use InterVariable-Italic.ttf. It adds a "sans-serif" family in
Inter (100-900, normal and italic), so apps' default text is Inter too.
Roboto stays in the fallback chain for characters Inter lacks.

The output is checked: names unique, only Inter files, every weight 100-900.
"""
import sys
import xml.etree.ElementTree as ET

REGULAR, ITALIC = "InterVariable.ttf", "InterVariable-Italic.ttf"
# The clock families (google-sans-clock, google-sans-flex-clock: the lock screen
# and AOD clock) get their own file, a copy of Inter, so the clock font can be
# chosen apart from the system font: aetherSettings bind-mounts Fraunces,
# Newsreader or Doto over CLOCK, and Fraunces, Newsreader or Manrope over
# REGULAR/ITALIC, at boot, before zygote.
CLOCK = "AetherClock.ttf"
OPSZ = (14.0, 32.0)


def font_el(weight, style, wght=None, opsz=None):
    """weight None: a font with no weight or style (the clock families, whose
    weight SystemUI animates at run time): none is set here either."""
    f = ET.Element("font", {} if weight is None else {"weight": str(weight), "style": style})
    f.text = CLOCK if weight is None else ITALIC if style == "italic" else REGULAR
    if weight is not None or wght is not None:
        ET.SubElement(f, "axis", {"tag": "wght", "stylevalue": str(wght if wght is not None else weight)})
    if opsz is not None:
        ET.SubElement(f, "axis", {"tag": "opsz", "stylevalue": f"{min(max(opsz, OPSZ[0]), OPSZ[1]):g}"})
    return f


def convert(src):
    root = ET.parse(src).getroot()
    if root.tag != "fonts-modification":
        sys.exit(f"{src}: not a fonts-modification file")
    out = ET.Element("fonts-modification", dict(root.attrib))
    names = set()
    for el in root:
        if el.tag == "alias":
            out.append(el)
            continue
        if el.tag != "family":
            sys.exit(f"{src}: unexpected <{el.tag}>: this LineageOS build needs a look")
        if el.get("customizationType") != "new-named-family" or not el.get("name"):
            sys.exit(f"{src}: family {el.attrib} is not a new-named-family")
        fam = ET.SubElement(out, "family", dict(el.attrib))
        names.add(el.get("name"))
        fonts = el.findall("font")
        if not fonts or len(fonts) != len(list(el)):
            sys.exit(f"{src}: family {el.get('name')} has no fonts or other children")
        for f in fonts:
            axes = {a.get("tag"): float(a.get("stylevalue")) for a in f.findall("axis")}
            style = f.get("style", "normal")
            if style == "normal" and axes.get("slnt", 0) != 0:
                style = "italic"
            fam.append(font_el(int(f.get("weight")) if f.get("weight") else None, style,
                               round(axes["wght"]) if "wght" in axes else None, axes.get("opsz")))
    if "sans-serif" in names:
        sys.exit(f"{src}: already defines sans-serif")
    ss = ET.SubElement(out, "family", {"customizationType": "new-named-family", "name": "sans-serif"})
    for style in ("normal", "italic"):
        for w in range(100, 1000, 100):
            ss.append(font_el(w, style))
    return out


def check(tree):
    seen = set()
    for fam in tree.findall("family"):
        n = fam.get("name")
        if n in seen:
            sys.exit(f"family {n} defined twice")
        seen.add(n)
        for f in fam.findall("font"):
            if f.text not in (REGULAR, ITALIC, CLOCK) or not 100 <= int(f.get("weight", "400")) <= 1000:
                sys.exit(f"family {n}: bad font {f.attrib} {f.text}")
    clocks = {f.get("name") for f in tree.findall("family") if any(x.text == CLOCK for x in f.findall("font"))}
    if clocks != {"google-sans-clock", "google-sans-flex-clock"}:
        sys.exit(f"clock file used by {sorted(clocks)}, expected the two clock families")
    return len(seen)


def main():
    src, dst = sys.argv[1:3]
    out = convert(src)
    n = check(out)
    ET.indent(out, "    ")
    with open(dst, "w", encoding="utf-8") as fh:
        fh.write('<?xml version="1.0" encoding="utf-8"?>\n'
                 "<!-- aetherOS: LineageOS' font families in Inter (SIL OFL), plus sans-serif.\n"
                 "     Generated by aetheros/fonts/gen_fonts.py. -->\n")
        fh.write(ET.tostring(out, encoding="unicode"))
        fh.write("\n")
    check(ET.parse(dst).getroot())          # the written file parses back the same way
    print(f"{dst}: {n} families in Inter")


if __name__ == "__main__":
    main()
