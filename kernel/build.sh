#!/usr/bin/env bash
# Aether Kernel 27.0 - Rio de Janeiro: reproducible build for SM-G780G.
#
#   ./build.sh            fetch source, patch, configure, build, package
#   ./build.sh --stock    baseline: Samsung defconfig + only the required
#                         CFP toolchain change and the source/build fixes
#                         (patches 0002+), no Aether feature or config
#
# Environment overrides: WORK (default ./work), JOBS (default nproc).
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK="${WORK:-$HERE/work}"
JOBS="${JOBS:-$(nproc)}"
MODE=aether
[ "${1:-}" = "--stock" ] && MODE=stock

# ---- Pinned inputs -------------------------------------------------------
# Samsung SM-G780G kernel source, firmware G780GXXS7EWH8 (Android 13,
# One UI 5.1). GitHub mirror of Samsung's opensource tarball; see
# docs/KERNEL.md for how to check it against opensource.samsung.com.
SRC_URL="https://github.com/SavedByLight/android_kernel_samsung_r8q"
SRC_BRANCH="G780GXXS7EWH8"
SRC_COMMIT="a7a0c1b7173d709d98f9f12d60e58e0387fc5877"
DEFCONFIG="vendor/r8q_eur_open_defconfig"   # Samsung's r8q (SM8250) config
AK3_URL="https://github.com/osm0sis/AnyKernel3"
AK3_COMMIT="41f04bdb4ee30a44e429c2c1131d5e8bb32b15f1"
CLANG="${CLANG:-clang-14}"
CLANG_EXPECT="14.0"                          # Ubuntu 24.04 clang-14
CROSS="aarch64-linux-gnu-"                   # GNU binutils 2.42

SRC="$WORK/src"; OUT="$WORK/out-$MODE"; DIST="$HERE/../dist"

log() { printf '\033[1;36m==>\033[0m %s\n' "$*"; }
die() { printf '\033[1;31merror:\033[0m %s\n' "$*" >&2; exit 1; }

# ---- 1. Toolchain ----------------------------------------------------------
for t in "$CLANG" "${CROSS}as" "${CROSS}ld" make bc bison flex dtc python3 zip git; do
  command -v "$t" >/dev/null || die "missing tool: $t (see docs/BUILDING.md)"
done
"$CLANG" --version | head -1 | grep -q "version $CLANG_EXPECT" \
  || die "$CLANG is not clang $CLANG_EXPECT; use the Dockerfile for a reproducible toolchain"

# ---- 2. Source -------------------------------------------------------------
mkdir -p "$WORK"
if [ ! -d "$SRC/.git" ]; then
  log "Fetching Samsung SM-G780G source ($SRC_BRANCH)"
  git clone --depth 1 -b "$SRC_BRANCH" "$SRC_URL" "$SRC"
fi
cd "$SRC"
git cat-file -e "$SRC_COMMIT^{commit}" 2>/dev/null || git fetch --depth 1 origin "$SRC_COMMIT"
log "Resetting source to $SRC_COMMIT"
git -c advice.detachedHead=false checkout -q -f "$SRC_COMMIT"
git clean -qfdx
# The tarball ships Samsung's private toolchain and an unrelated Exynos
# build_kernel.sh; neither is used. Make sure the private compiler can
# never be picked up implicitly.
[ "$(git rev-parse HEAD)" = "$SRC_COMMIT" ] || die "source is not at the pinned commit"

# 0001 is the Aether feature; 0002+ repair the source and fix the build with
# the public toolchain, so the stock baseline needs them too.
log "Applying patches ($MODE)"
for p in "$HERE"/patches/*.patch; do
  [ "$MODE" = stock ] && case "$(basename "$p")" in 0001-*) continue ;; esac
  git -c user.name=aether -c user.email=aether@localhost am -q --keep-cr "$p" \
    || { git am --abort; die "patch failed: $p"; }
done

# The mirror stores every file as 0644 (execute bits were lost when the
# tarball was re-uploaded). Kbuild runs many helpers directly, so restore
# +x on files that start with a shebang, outside Samsung's toolchain dir.
git config core.fileMode false
git ls-files -z -- . ':!toolchain' | python3 -c '
import os, stat, sys
for p in sys.stdin.buffer.read().split(b"\0"):
    if p and os.path.isfile(p) and not os.path.islink(p):
        with open(p, "rb") as f:
            if f.read(2) == b"#!":
                os.chmod(p, os.stat(p).st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)
'

# ---- 3. Reproducible build identity ------------------------------------------
export SOURCE_DATE_EPOCH="${SOURCE_DATE_EPOCH:-$(git -C "$HERE" log -1 --format=%ct -- . 2>/dev/null || git log -1 --format=%ct)}"
export KBUILD_BUILD_TIMESTAMP="$(date -u -d "@$SOURCE_DATE_EPOCH" '+%a %b %e %H:%M:%S UTC %Y')"
export KBUILD_BUILD_USER=aether
export KBUILD_BUILD_HOST=rio-de-janeiro
export KBUILD_BUILD_VERSION=1
export ARCH=arm64 SUBARCH=arm64
# Samsung's Makefile passes --prefix=<dir of ${CROSS}elfedit> to clang. With
# distro binutils that dir is /usr/bin, where clang then finds the host x86
# "as" first. Give it a directory that holds only the aarch64 tools.
XBIN="$WORK/cross-bin"; rm -rf "$XBIN"; mkdir -p "$XBIN"
for t in "$(dirname "$(command -v "${CROSS}as")")/${CROSS}"*; do ln -s "$t" "$XBIN/"; done
for t in as ld; do ln -s "$(command -v "${CROSS}$t")" "$XBIN/$t"; done
MK=(make LOCALVERSION= -C "$SRC" O="$OUT" -j"$JOBS" ARCH=arm64
    CC="$CLANG" CLANG_TRIPLE=aarch64-linux-gnu- CROSS_COMPILE="$XBIN/$CROSS"
    # Samsung's build sets this; techpack/audio selects the device audio config
    # from it and silently falls back to the S20 (x1q) config when it is empty.
    PROJECT_NAME=r8q
    DTC_EXT="$(command -v dtc)"
    # clang >= 13 added -Wunused-but-set-variable; Qualcomm's audio and Wi-Fi
    # code builds with -Werror and trips it. Diagnostic only, no codegen change.
    KCFLAGS="-Wno-unused-but-set-variable -Wno-unused-but-set-parameter")

# ---- 4. Configuration ------------------------------------------------------
log "Configuring ($MODE) from $DEFCONFIG"
rm -rf "$OUT"; mkdir -p "$OUT"
"${MK[@]}" "$DEFCONFIG" >/dev/null
if [ "$MODE" = aether ]; then
  FRAG="$HERE/config/aether.config"
else
  FRAG="$WORK/stock-toolchain.config"
  grep -A0 -E '^# CONFIG_CFP(_JOPP|_ROPP)? is not set' "$HERE/config/aether.config" > "$FRAG"
fi
"$SRC/scripts/kconfig/merge_config.sh" -m -O "$OUT" "$OUT/.config" "$FRAG" >/dev/null
"${MK[@]}" olddefconfig >/dev/null

# Every line of the fragment must have landed exactly; a silent Kconfig
# dependency drop is a build failure, not a warning.
bad=0
while IFS= read -r line; do
  case "$line" in
    CONFIG_*=*) grep -qxF "$line" "$OUT/.config" || { echo "  not applied: $line"; bad=1; } ;;
    "# CONFIG_"*" is not set") sym="${line#\# }"; sym="${sym%% *}"
      grep -qE "^$sym=" "$OUT/.config" && { echo "  still enabled: $sym"; bad=1; } ;;
  esac
done < "$FRAG"
[ "$bad" = 0 ] || die "configuration fragment was not applied cleanly"
grep -qx 'CONFIG_ARCH_KONA=y' "$OUT/.config" || die "not a kona (SM8250) configuration"
if grep -qE '^CONFIG_(ARCH_EXYNOS|SOC_EXYNOS)[0-9]*=y' "$OUT/.config"; then
  die "Exynos configuration detected; SM-G780G is Snapdragon"
fi
for keep in CONFIG_THERMAL=y CONFIG_CPU_THERMAL=y CONFIG_QTI_THERMAL_LIMITS_DCVS=y \
            CONFIG_THERMAL_TSENS=y CONFIG_SECURITY_SELINUX=y CONFIG_UH_RKP=y; do
  grep -qx "$keep" "$OUT/.config" || die "safety option lost: $keep"
done

# ---- 5. Build --------------------------------------------------------------
log "Building Image with $("$CLANG" --version | head -1)"
if ! "${MK[@]}" Image > "$OUT/build.log" 2>&1; then
  grep -nE 'error' "$OUT/build.log" | head -20 >&2 || true
  die "kernel build failed, see $OUT/build.log"
fi
IMG="$OUT/arch/arm64/boot/Image"
[ -s "$IMG" ] || die "no Image produced"
# The audio driver must have been built with the r8q (S20 FE) config.
AUDIO_CMD="$(find "$OUT/techpack/audio" -name '.*.o.cmd' -print -quit)"
[ -n "$AUDIO_CMD" ] && grep -q 'techpack/audio/config/kona_r8.h' "$AUDIO_CMD" \
  || die "techpack/audio was not built with the r8q audio config (kona_r8.h)"
# The objects must come from the pinned public clang, never Samsung's
# bundled compiler (the Makefile selects that one when CONFIG_CFP is set).
grep -q "^cmd_init/main.o := $CLANG " "$OUT/init/.main.o.cmd" \
  || die "init/main.o was not compiled with $CLANG"
REL="$(cat "$OUT/include/config/kernel.release")"
# An unset LOCALVERSION makes setlocalversion append "+" on untagged trees;
# MK passes it empty so the release is exactly the configured one.
[ "$MODE" = stock ] || [ "$REL" = "4.19.113-Aether-27.0" ] || die "unexpected kernel release: $REL"
log "Built $REL"

# ---- 6. Package --------------------------------------------------------------
mkdir -p "$DIST"
if [ "$MODE" = aether ]; then
  AK3="$WORK/AnyKernel3"
  [ -d "$AK3/.git" ] || git clone -q "$AK3_URL" "$AK3"
  git -C "$AK3" -c advice.detachedHead=false checkout -q -f "$AK3_COMMIT"
  git -C "$AK3" clean -qfdx
  STAGE="$WORK/ak3-stage"; rm -rf "$STAGE"; mkdir -p "$STAGE"
  git -C "$AK3" archive "$AK3_COMMIT" | tar -x -C "$STAGE"
  rm -rf "$STAGE"/{.git*,README.md,modules,patch,ramdisk}
  cp "$HERE/anykernel/anykernel.sh" "$STAGE/anykernel.sh"
  cp "$IMG" "$STAGE/Image"
  cp "$OUT/.config" "$DIST/aether-27.0-r8q.config"
  ZIP="$DIST/Aether-Kernel-27.0-RioDeJaneiro-SM-G780G.zip"
  rm -f "$ZIP"
  (cd "$STAGE" && find . -exec touch -h -d "@$SOURCE_DATE_EPOCH" {} + \
     && find . -type f | LC_ALL=C sort | zip -q -X -9 "$ZIP" -@)
  RZIP="$DIST/Aether-Kernel-Restore-SM-G780G.zip"; rm -f "$RZIP"
  (cd "$HERE/restore" && find . -type f | LC_ALL=C sort | zip -q -X -9 "$RZIP" -@)
  cp "$IMG" "$DIST/Image"
  (cd "$DIST" && sha256sum Image "$(basename "$ZIP")" "$(basename "$RZIP")" aether-27.0-r8q.config > SHA256SUMS)
  log "Flashable zip: $ZIP"
else
  cp "$IMG" "$DIST/Image-stock-baseline"
  log "Baseline image: $DIST/Image-stock-baseline"
fi
