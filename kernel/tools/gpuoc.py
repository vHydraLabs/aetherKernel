"""Add Aether's opt-in GPU OC level to kona-v2-gpu.dtsi (SM8250 v2/v2.1).
usage: gpuoc.py <kernel tree>"""
import re, sys
OC_HZ = 720000000
p = sys.argv[1] + '/arch/arm64/boot/dts/vendor/qcom/kona-v2-gpu.dtsi'
s = open(p).read()
assert 'aether,oc-pwrlevels' not in s, 'already applied'

# 1. OPP: voltage corner for the new frequency (TURBO, one step above stock NOM_L1).
anchor = '\t\topp-670000000 {'
assert s.count(anchor) == 1
s = s.replace(anchor, (
    '\t\t/* Aether 27.0: opt-in overclock step, one corner above stock max */\n'
    '\t\topp-%d {\n\t\t\topp-hz = /bits/ 64 <%d>;\n'
    '\t\t\topp-microvolt = <RPMH_REGULATOR_LEVEL_TURBO>;\n\t\t};\n\n' % (OC_HZ, OC_HZ)) + anchor)

# 2. Bins whose stock top level is 670 MHz get a new level 0.
def patch_bin(m):
    node = m.group(0)
    if '<670000000>' not in node.split('qcom,gpu-pwrlevel@1')[0]:
        return node
    node = re.sub(r'qcom,initial-pwrlevel = <(\d+)>',
                  lambda x: 'qcom,initial-pwrlevel = <%d>' % (int(x[1]) + 1), node)
    node = re.sub(r'qcom,throttle-pwrlevel = <(\d+)>',
                  lambda x: 'qcom,throttle-pwrlevel = <%d>' % (int(x[1]) + 1), node)
    node = re.sub(r'qcom,gpu-pwrlevel@(\d+) \{', lambda x: 'qcom,gpu-pwrlevel@%d {' % (int(x[1]) + 1), node)
    node = re.sub(r'reg = <(\d+)>;', lambda x: 'reg = <%d>;' % (int(x[1]) + 1), node)
    lv1 = re.search(r'\t\t\tqcom,gpu-pwrlevel@1 \{.*?\n\t\t\t\};\n', node, re.S).group(0)
    new = (lv1.replace('qcom,gpu-pwrlevel@1 {', 'qcom,gpu-pwrlevel@0 {')
              .replace('reg = <1>;', 'reg = <0>;')
              .replace('<670000000>', '<%d>' % OC_HZ))
    node = node.replace(lv1, new + '\n' + lv1, 1)
    node = re.sub(r'(qcom,throttle-pwrlevel = <\d+>;\n)',
                  r'\1\t\t\t/* Aether: level 0 is the overclock; kgsl starts capped at level 1 */\n'
                  r'\t\t\taether,oc-pwrlevels = <1>;\n', node, count=1)
    return node

s, n = re.subn(r'\t\tqcom,gpu-pwrlevels-\d+ \{.*?\n\t\t\};\n', patch_bin, s, flags=re.S)
assert s.count('aether,oc-pwrlevels') == 3, s.count('aether,oc-pwrlevels')
open(p, 'w').write(s)
print('patched', n, 'bins, 3 with OC')
