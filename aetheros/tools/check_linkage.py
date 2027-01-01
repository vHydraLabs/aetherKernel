#!/usr/bin/env python3
"""Checks that an app's calls into the Android framework resolve on this ROM.

Reads smali (baksmali output) of the app and of the ROM's framework.jar. Every
method and field the app's code names, in a class the framework defines, must
exist there with the same signature: in the class, a superclass or an
interface. The framework is searched first, as at run time (the boot class
path loads before the app's own classes).

  check_linkage.py --app DIR... --framework DIR... [--only PREFIX...] [--report FILE]

--only limits the app classes whose code is checked (smali class prefixes such
as com/android/launcher3/QuickstepTransitionManager). Exit status 1 when a
reference in those classes does not resolve.
"""
import argparse
import os
import re
import sys

REF_M = re.compile(r'invoke-[a-z/-]+ \{[^}]*\}, (L[^;]+;|\[[^,]+)->([^(\s]+)(\([^)]*\)\S+)')
REF_F = re.compile(r'[is](?:get|put)(?:-[a-z]+)? [^,]+, (?:[^,]+, )?(L[^;]+;)->([^:\s]+):(\S+)')


class Cls:
    __slots__ = ("name", "sup", "ifaces", "methods", "fields", "path")

    def __init__(self, name, path):
        self.name, self.path = name, path
        self.sup, self.ifaces, self.methods, self.fields = None, [], set(), set()


def parse(path):
    c = None
    with open(path, encoding="utf-8", errors="replace") as f:
        for line in f:
            if line.startswith(".class "):
                c = Cls(line.split()[-1], path)
            elif c is None:
                continue
            elif line.startswith(".super "):
                c.sup = line.split()[-1]
            elif line.startswith(".implements "):
                c.ifaces.append(line.split()[-1])
            elif line.startswith(".method "):
                c.methods.add(line.split()[-1])
            elif line.startswith(".field "):
                sig = line.split(" = ")[0].split()[-1]
                c.fields.add(sig.split(":")[0])
    return c


def load(dirs):
    out = {}
    for d in dirs:
        for root, _, files in os.walk(d):
            for fn in files:
                if fn.endswith(".smali"):
                    c = parse(os.path.join(root, fn))
                    if c and c.name not in out:
                        out[c.name] = c
    return out


# java.lang.Object is in core-oj (the ART module), not framework.jar: its members.
OBJECT = {"equals(Ljava/lang/Object;)Z", "hashCode()I", "toString()Ljava/lang/String;",
          "getClass()Ljava/lang/Class;", "notify()V", "notifyAll()V", "wait()V", "wait(J)V",
          "wait(JI)V", "clone()Ljava/lang/Object;", "finalize()V"}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--app", nargs="+", required=True)
    ap.add_argument("--framework", nargs="+", required=True)
    ap.add_argument("--only", nargs="*", default=[])
    ap.add_argument("--report")
    a = ap.parse_args()
    fw, app = load(a.framework), load(a.app)
    print(f"framework: {len(fw)} classes; app: {len(app)} classes")

    def cls(name):
        return fw.get(name) or app.get(name)

    def has(name, member, kind, seen=None):
        """True: found; False: not there; None: the chain leaves the known classes (java.*, other jars)."""
        seen = seen if seen is not None else set()
        if name in seen:
            return False
        seen.add(name)
        if name == "Ljava/lang/Object;":
            return kind == "m" and member in OBJECT
        c = cls(name)
        if c is None:
            return None
        if member in (c.methods if kind == "m" else c.fields):
            return True
        unknown = False
        for p in ([c.sup] if c.sup else []) + c.ifaces:
            r = has(p, member, kind, seen)
            if r:
                return True
            if r is None:
                unknown = True
        return None if unknown else False

    checked = 0
    missing = []
    for name, c in sorted(app.items()):
        inner = name[1:-1]
        if a.only and not any(inner.startswith(p) for p in a.only):
            continue
        with open(c.path, encoding="utf-8", errors="replace") as f:
            for n, line in enumerate(f, 1):
                for m in REF_M.finditer(line):
                    owner, meth, desc = m.groups()
                    if owner.startswith("[") or owner not in fw:
                        continue     # the app's own class, or outside framework.jar
                    checked += 1
                    if has(owner, meth + desc, "m") is False:
                        missing.append(f"{inner}:{n}  {owner}->{meth}{desc}")
                for m in REF_F.finditer(line):
                    owner, fld, _ = m.groups()
                    if owner not in fw:
                        continue
                    checked += 1
                    if has(owner, fld, "f") is False:
                        missing.append(f"{inner}:{n}  {owner}->{fld} (field)")
    print(f"references into framework.jar checked: {checked}; unresolved: {len(missing)}")
    for m in missing[:200]:
        print("  " + m)
    if a.report:
        with open(a.report, "w") as f:
            f.write("\n".join(missing) + "\n")
    return 1 if missing else 0


if __name__ == "__main__":
    sys.exit(main())
