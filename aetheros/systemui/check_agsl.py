#!/usr/bin/env python3
"""Compile aetherOS' liquid glass shader (AGSL) with Skia, the engine that runs it
on Android, and check that SystemUI's copy (Glass.java) and the apps' copy
(Glass.kt) are the same shader.

  check_agsl.py            (needs skia-python: pip install skia-python)

Exit 1 on a compile error or if the two differ; 2 if Skia is missing.
"""
import os
import re
import sys

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")
JAVA = os.path.join(ROOT, "aetheros/systemui/java/com/android/systemui/aetheros/Glass.java")
KT = os.path.join(ROOT, "app/AetherKernelManager/common/src/main/java/dev/aether/kernelmanager/ui/ios/Glass.kt")


def from_java(path):
    m = re.search(r"SHADER =\s*(.*?);\n", open(path).read(), re.S)
    return "".join(re.findall(r'"((?:[^"\\]|\\.)*)"', m.group(1))).encode().decode("unicode_escape")


def from_kotlin(path):
    return re.search(r'LIQUID_SHADER = """\n(.*?)"""', open(path).read(), re.S).group(1)


def norm(code):
    return [ln.strip() for ln in code.splitlines() if ln.strip()]


def main():
    try:
        import skia
    except ImportError:
        print("check_agsl: skia-python is not installed", file=sys.stderr)
        sys.exit(2)
    java, kt = from_java(JAVA), from_kotlin(KT)
    if norm(java) != norm(kt):
        sys.exit("check_agsl: Glass.java and Glass.kt hold different shaders")
    for name, code in (("Glass.java", java), ("Glass.kt", kt)):
        try:
            skia.RuntimeEffect.MakeForShader(code)
        except Exception as e:  # skia raises with the compiler's message
            sys.exit(f"check_agsl: {name}: {e}")
    print(f"check_agsl: the liquid glass shader compiles ({len(norm(java))} lines, same in both)")


if __name__ == "__main__":
    main()
