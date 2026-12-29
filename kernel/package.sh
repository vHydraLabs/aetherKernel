#!/usr/bin/env bash
# Aether Kernel 27.0 - Rio de Janeiro: assemble the flashable zip.
#
#   ./package.sh TARGET...
#
# Packs the kernels that build.sh staged in $WORK/kernels/<target>/ into
# one AnyKernel3 zip. At install time the zip reads the installed ROM and
# flashes the matching kernel (see anykernel/anykernel.sh, docs/ROMS.md);
# it also installs Aether Kernel Manager when dist/ holds the APK.
#
# All four targets give dist/Aether-Kernel-27.0-RioDeJaneiro-SM-G780G.zip;
# a subset gives ...-SM-G780G-<targets>.zip with only those kernels.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK="${WORK:-$HERE/work}"
DIST="$HERE/../dist"
AK3_URL="https://github.com/osm0sis/AnyKernel3"
AK3_COMMIT="41f04bdb4ee30a44e429c2c1131d5e8bb32b15f1"
APK="${APK:-$DIST/AetherKernelManager-27.0.apk}"
export SOURCE_DATE_EPOCH="${SOURCE_DATE_EPOCH:-1798502400}"   # 2026-12-29, as build.sh

log() { printf '\033[1;36m==>\033[0m [package] %s\n' "$*"; }
die() { printf '\033[1;31merror:\033[0m [package] %s\n' "$*" >&2; exit 1; }

[ "$#" -gt 0 ] || die "usage: $0 TARGET..."
for t in "$@"; do
  case "$t" in stock|un1ca|los23|los24) ;; *) die "unknown target: $t" ;; esac
  [ -s "$WORK/kernels/$t/Image.xz" ] || die "target $t was not built (run build.sh $t)"
done
for tool in git zip xz sha256sum; do command -v "$tool" >/dev/null || die "missing tool: $tool"; done

if [ "$#" -eq 4 ]; then NAME="Aether-Kernel-27.0-RioDeJaneiro-SM-G780G"
else NAME="Aether-Kernel-27.0-RioDeJaneiro-SM-G780G-$(IFS=-; echo "$*")"; fi

AK3="$WORK/AnyKernel3"
[ -d "$AK3/.git" ] || git clone -q "$AK3_URL" "$AK3"
git -C "$AK3" cat-file -e "$AK3_COMMIT^{commit}" 2>/dev/null || git -C "$AK3" fetch -q origin
STAGE="$WORK/ak3-stage"; rm -rf "$STAGE"; mkdir -p "$STAGE"
git -C "$AK3" archive "$AK3_COMMIT" | tar -x -C "$STAGE"
rm -rf "$STAGE"/{.git*,README.md,modules,patch,ramdisk}
cp "$HERE/anykernel/anykernel.sh" "$STAGE/anykernel.sh"
# Drop AnyKernel3's on-screen banner; its copyright stays in the scripts and LICENSE.
b="$STAGE/META-INF/com/google/android/update-binary"
grep -q '^ui_print " " "AnyKernel3 by osm0sis @ xda-developers" " ";$' "$b" || die "AnyKernel3 banner line not found in $b"
sed -i '/^ui_print " " "AnyKernel3 by osm0sis @ xda-developers" " ";$/d' "$b"
# ...and its "Installing..." line, which would sit between the panel's rows.
grep -q '^ui_print "Installing...";$' "$b" || die "AnyKernel3 'Installing...' line not found in $b"
sed -i '/^ui_print "Installing...";$/d' "$b"

mkdir -p "$STAGE/kernels"
for t in "$@"; do
  cp -r "$WORK/kernels/$t" "$STAGE/kernels/$t"
  rm -f "$STAGE/kernels/$t/config"
done

if [ -s "$APK" ]; then
  mkdir -p "$STAGE/app"
  cp "$APK" "$STAGE/app/AetherKernelManager.apk"
  log "Including $(basename "$APK")"
else
  log "No APK at $APK: the zip will install the kernel only (build the app first, see ../build.sh)"
fi

mkdir -p "$DIST"
ZIP="$DIST/$NAME.zip"; rm -f "$ZIP"
# The kernels are already xz-compressed: store them; deflate the rest.
(cd "$STAGE" && find . -exec touch -h -d "@$SOURCE_DATE_EPOCH" {} + \
   && find . -type f ! -name '*.xz' | LC_ALL=C sort | zip -q -X -9 "$ZIP" -@ \
   && find . -type f -name '*.xz' | LC_ALL=C sort | zip -q -X -0 "$ZIP" -@)
for t in "$@"; do cp "$WORK/kernels/$t/config" "$DIST/Aether-Kernel-27.0-$t.config"; done

RZIP="$DIST/Aether-Kernel-Restore-SM-G780G.zip"; rm -f "$RZIP"
(cd "$HERE/restore" && find . -exec touch -h -d "@$SOURCE_DATE_EPOCH" {} + \
   && find . -type f | LC_ALL=C sort | zip -q -X -9 "$RZIP" -@)

(cd "$DIST" && rm -f SHA256SUMS \
   && sha256sum -- Aether-Kernel-*.zip Aether-Kernel-*.config AetherKernelManager-*.apk 2>/dev/null > SHA256SUMS)
size=$(stat -c %s "$ZIP")
[ "$size" -lt 100000000 ] || die "$ZIP is $size bytes; GitHub refuses files over 100 MB"
log "Flashable zip ($(( size / 1048576 )) MB, kernels: $*): $ZIP"
