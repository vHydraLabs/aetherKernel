#!/usr/bin/env bash
# Aether Kernel 27.0 - Rio de Janeiro: reproducible builds for SM-G780G.
#
#   ./build.sh [TARGET] [--baseline]
#
# TARGET is the ROM family the kernel is built for (see docs/ROMS.md):
#   stock   Samsung One UI 5.1 / Android 13 firmware and ROMs built on it
#           (Samsung source G780GXXS7EWH8, Linux 4.19.113)          [default]
#   un1ca   UN1CA 3.x One UI 8 / Android 16 and ROMs that ship its kernel
#           (UN1CA kernel_samsung_sm8250, Linux 4.19.325-cip136)
#   los23   LineageOS 23.x (Android 16) and AOSP ROMs on its r8q trees
#   los24   LineageOS 24.x (Android 17) and AOSP ROMs on its r8q trees
#           (LineageOS android_kernel_samsung_sm8250, Linux 4.19.325-cip136)
#   all     every target above, one after another
#
# --baseline builds the target's upstream kernel with only the build fixes
# (no Aether identity patch, no Aether config), for comparison.
#
# Environment overrides: WORK (default ./work), JOBS (default nproc).
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK="${WORK:-$HERE/work}"
JOBS="${JOBS:-$(nproc)}"
TARGET=stock; MODE=aether
for a in "$@"; do
  case "$a" in
    stock|un1ca|los23|los24|all) TARGET="$a" ;;
    --baseline|--stock) MODE=baseline ;;   # --stock: old name of --baseline
    *) echo "usage: $0 [stock|un1ca|los23|los24|all] [--baseline]" >&2; exit 2 ;;
  esac
done
if [ "$TARGET" = all ]; then
  for t in stock un1ca los23 los24; do
    bash "$HERE/build.sh" "$t" $([ "$MODE" = baseline ] && echo --baseline) \
      || { echo "build.sh: target $t failed" >&2; exit 1; }
  done
  exit 0
fi

log() { printf '\033[1;36m==>\033[0m [%s] %s\n' "$TARGET" "$*"; }
die() { printf '\033[1;31merror:\033[0m [%s] %s\n' "$TARGET" "$*" >&2; exit 1; }

# ---- Pinned inputs -------------------------------------------------------
AK3_URL="https://github.com/osm0sis/AnyKernel3"
AK3_COMMIT="41f04bdb4ee30a44e429c2c1131d5e8bb32b15f1"
CIP_DEFCONFIGS="vendor/kona-perf_defconfig vendor/samsung/kona-sec-common.config vendor/samsung/r8q.config"
# Options that must still be enabled after configuration, for every target.
SAFETY="CONFIG_THERMAL=y CONFIG_CPU_THERMAL=y CONFIG_QTI_THERMAL_LIMITS_DCVS=y
        CONFIG_THERMAL_TSENS=y CONFIG_SECURITY_SELINUX=y CONFIG_ARCH_KONA=y CONFIG_SEC_R8Q_PROJECT=y"
case "$TARGET" in
  stock)
    # Samsung SM-G780G source, firmware G780GXXS7EWH8 (Android 13, One UI
    # 5.1). GitHub mirror of Samsung's tarball; see docs/KERNEL.md.
    SRC_URL="https://github.com/SavedByLight/android_kernel_samsung_r8q"
    SRC_BRANCH="G780GXXS7EWH8"
    SRC_COMMIT="a7a0c1b7173d709d98f9f12d60e58e0387fc5877"
    DEFCONFIGS="vendor/r8q_eur_open_defconfig"
    TOOLCHAIN=gnu; BASE="samsung-stock"
    RELEASE="4.19.113-Aether-27.0"
    SAFETY="$SAFETY CONFIG_UH_RKP=y"     # Samsung RKP exists only in this tree
    SHIP_DT=0                            # Samsung's DTB/DTBO on the phone match
    ;;
  un1ca)
    SRC_URL="https://github.com/UN1CA/kernel_samsung_sm8250"
    SRC_BRANCH="sixteen"
    SRC_COMMIT="86f2504e4af5c878d327a225682ad988d78016e4"   # tag 20261007-164834
    DEFCONFIGS="$CIP_DEFCONFIGS"
    TOOLCHAIN=llvm; BASE="un1ca"
    RELEASE="4.19.325-cip136-st20-Aether-27.0"
    SHIP_DT=1
    ;;
  los23|los24)
    SRC_URL="https://github.com/LineageOS/android_kernel_samsung_sm8250"
    if [ "$TARGET" = los23 ]; then
      SRC_BRANCH="lineage-23.2"; SRC_COMMIT="50cffe6c51d966229ba80656e70210ce8c396655"
    else
      SRC_BRANCH="lineage-24.0"; SRC_COMMIT="9ac73d6d2540da4708564b26e6e8a800136523e4"
    fi
    DEFCONFIGS="$CIP_DEFCONFIGS"
    TOOLCHAIN=llvm; BASE="${SRC_BRANCH}"
    RELEASE="4.19.325-cip136-st20-Aether-27.0"
    SHIP_DT=1
    ;;
esac
if [ "$TOOLCHAIN" = gnu ]; then
  CLANG="clang-14"; CLANG_EXPECT="14.0"   # Ubuntu 24.04 clang-14 + GNU binutils 2.42
  CROSS="aarch64-linux-gnu-"
  PATCHES="$HERE/patches/stock"; FRAG_SRC="$HERE/config/stock.config"
else
  # UN1CA and LineageOS build with AOSP clang r547379 (a clang 20
  # snapshot) and LLVM=1; Ubuntu's LLVM 20 is the closest public match.
  LLVM_BIN="/usr/lib/llvm-20/bin"; CLANG="$LLVM_BIN/clang"; CLANG_EXPECT="20.1"
  PATCHES="$HERE/patches/cip"; FRAG_SRC="$HERE/config/cip.config"
fi

SRC="$WORK/src-$TARGET"; OUT="$WORK/out-$TARGET-$MODE"; DIST="$HERE/../dist"
NAME="Aether-Kernel-27.0-RioDeJaneiro-SM-G780G-$TARGET"

# ---- 1. Toolchain ----------------------------------------------------------
tools=("$CLANG" make bc bison flex python3 zip git)
[ "$TOOLCHAIN" = gnu ] && tools+=("${CROSS}as" "${CROSS}ld" dtc)
[ "$TOOLCHAIN" = llvm ] && tools+=("$LLVM_BIN/ld.lld" "$LLVM_BIN/llvm-ar" "$LLVM_BIN/llvm-objcopy")
for t in "${tools[@]}"; do
  command -v "$t" >/dev/null || die "missing tool: $t (see docs/BUILDING.md)"
done
"$CLANG" --version | head -1 | grep -q "version $CLANG_EXPECT" \
  || die "$CLANG is not clang $CLANG_EXPECT; use the Dockerfile for a reproducible toolchain"

# ---- 2. Source -------------------------------------------------------------
mkdir -p "$WORK"
if [ ! -d "$SRC/.git" ]; then
  log "Fetching $SRC_URL ($SRC_BRANCH)"
  git clone --depth 1 -b "$SRC_BRANCH" "$SRC_URL" "$SRC"
fi
cd "$SRC"
git cat-file -e "$SRC_COMMIT^{commit}" 2>/dev/null || git fetch --depth 1 origin "$SRC_COMMIT"
log "Resetting source to $SRC_COMMIT"
git -c advice.detachedHead=false checkout -q -f "$SRC_COMMIT"
git clean -qfdx
[ "$(git rev-parse HEAD)" = "$SRC_COMMIT" ] || die "source is not at the pinned commit"

# 0001 is the Aether feature; the stock tree's 0002+ repair Samsung's
# source and fix the build with the public toolchain, so its baseline
# needs them too.
log "Applying patches ($MODE)"
for p in "$PATCHES"/*.patch; do
  [ "$MODE" = baseline ] && case "$(basename "$p")" in 0001-*) continue ;; esac
  git -c user.name=aether -c user.email=aether@localhost am -q --keep-cr "$p" \
    || { git am --abort; die "patch failed: $p"; }
done

# Samsung's mirror (stock) stores every file as 0644. Kbuild runs many
# helpers directly, so restore +x on files that start with a shebang,
# outside Samsung's toolchain dir. Harmless on the other trees.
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
# Fixed release date of 27.0 (2026-12-29 00:00 UTC), so the banner does not
# depend on when or from which commit the build runs.
export SOURCE_DATE_EPOCH="${SOURCE_DATE_EPOCH:-1798502400}"
export KBUILD_BUILD_TIMESTAMP="$(date -u -d "@$SOURCE_DATE_EPOCH" '+%a %b %e %H:%M:%S UTC %Y')"
export KBUILD_BUILD_USER=aether
export KBUILD_BUILD_HOST=rio-de-janeiro
export KBUILD_BUILD_VERSION=1
export ARCH=arm64 SUBARCH=arm64
# An unset LOCALVERSION makes setlocalversion append "+" or "-g<hash>" on
# untagged trees; pass it empty so the release is exactly the configured one.
MK=(make LOCALVERSION= -C "$SRC" O="$OUT" -j"$JOBS" ARCH=arm64)
if [ "$TOOLCHAIN" = gnu ]; then
  # Samsung's Makefile passes --prefix=<dir of ${CROSS}elfedit> to clang. With
  # distro binutils that dir is /usr/bin, where clang then finds the host x86
  # "as" first. Give it a directory that holds only the aarch64 tools.
  XBIN="$WORK/cross-bin"; rm -rf "$XBIN"; mkdir -p "$XBIN"
  for t in "$(dirname "$(command -v "${CROSS}as")")/${CROSS}"*; do ln -s "$t" "$XBIN/"; done
  for t in as ld; do ln -s "$(command -v "${CROSS}$t")" "$XBIN/$t"; done
  MK+=(CC="$CLANG" CLANG_TRIPLE=aarch64-linux-gnu- CROSS_COMPILE="$XBIN/$CROSS"
       # Samsung's build sets this; techpack/audio selects the device audio config
       # from it and silently falls back to the S20 (x1q) config when it is empty.
       PROJECT_NAME=r8q
       DTC_EXT="$(command -v dtc)"
       # clang >= 13 added -Wunused-but-set-variable; Qualcomm's audio and Wi-Fi
       # code builds with -Werror and trips it. Diagnostic only, no codegen change.
       KCFLAGS="-Wno-unused-but-set-variable -Wno-unused-but-set-parameter")
else
  export PATH="$LLVM_BIN:$PATH"
  MK+=(LLVM=1)
fi

# ---- 4. Configuration ------------------------------------------------------
log "Configuring ($MODE) from $DEFCONFIGS"
rm -rf "$OUT"; mkdir -p "$OUT"
# shellcheck disable=SC2086
"${MK[@]}" $DEFCONFIGS >/dev/null
FRAG="$OUT/aether-fragment.config"
if [ "$MODE" = aether ]; then
  { cat "$FRAG_SRC"; echo "CONFIG_AETHER_BASE=\"$BASE\""; } > "$FRAG"
elif [ "$TOOLCHAIN" = gnu ]; then
  grep -E '^# CONFIG_CFP(_JOPP|_ROPP)? is not set' "$FRAG_SRC" > "$FRAG"
else
  : > "$FRAG"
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
if grep -qE '^CONFIG_(ARCH_EXYNOS|SOC_EXYNOS)[0-9]*=y' "$OUT/.config"; then
  die "Exynos configuration detected; SM-G780G is Snapdragon"
fi
for keep in $SAFETY; do
  grep -qx "$keep" "$OUT/.config" || die "safety option lost: $keep"
done
# No module may depend on the release string that Aether changes: either
# none are configured, or (stock) Samsung's UH_LKM_BLOCK refuses to load any.
grep -q '=m$' "$OUT/.config" && ! grep -qx 'CONFIG_UH_LKM_BLOCK=y' "$OUT/.config" \
  && die "configuration builds loadable modules"

# ---- 5. Build --------------------------------------------------------------
targets=(Image); [ "$SHIP_DT" = 1 ] && targets+=(dtbs)
log "Building ${targets[*]} with $("$CLANG" --version | head -1)"
if ! "${MK[@]}" "${targets[@]}" > "$OUT/build.log" 2>&1; then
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
# bundled compiler (the stock Makefile selects that one when CONFIG_CFP is set).
grep -qE "^cmd_init/main.o := ($CLANG|clang) " "$OUT/init/.main.o.cmd" \
  || die "init/main.o was not compiled with $CLANG"
REL="$(cat "$OUT/include/config/kernel.release")"
[ "$MODE" = baseline ] || [ "$REL" = "$RELEASE" ] || die "unexpected kernel release: $REL"
log "Built $REL"

if [ "$SHIP_DT" = 1 ]; then
  # Same layout as UN1CA's and LineageOS's own builds: every kona DTB
  # concatenated into the boot image, the overlays packed into dtbo.img.
  DTS="$OUT/arch/arm64/boot/dts/vendor/qcom"
  ls "$DTS"/*.dtb >/dev/null 2>&1 || die "no DTBs built"
  cat "$DTS"/*.dtb > "$OUT/dtb"
  if grep -q '^KBUILD_DTBO_IMG' "$SRC/arch/arm64/Makefile"; then
    # UN1CA's tree has the dtbo.img rule (scripts/mkdtboimg.py, page size 4096).
    "${MK[@]}" dtbo.img >> "$OUT/build.log" 2>&1 \
      || die "dtbo.img build failed, see $OUT/build.log"
  else
    # LineageOS packs the overlays in its Android build instead; do the same
    # with AOSP's mkdtboimg.py (kernel/tools, Apache-2.0) and the same options.
    mapfile -t DTBOS < <(find "$OUT/arch/arm64/boot/dts" -name '*.dtbo' | LC_ALL=C sort)
    [ "${#DTBOS[@]}" -gt 0 ] || die "no DT overlays built"
    python3 -I "$HERE/tools/mkdtboimg.py" create "$OUT/arch/arm64/boot/dtbo.img" \
      --page_size=4096 "${DTBOS[@]}" >> "$OUT/build.log" 2>&1 \
      || die "dtbo.img packing failed, see $OUT/build.log"
  fi
  [ -s "$OUT/arch/arm64/boot/dtbo.img" ] || die "no dtbo.img produced"
fi

# ---- 6. Package --------------------------------------------------------------
mkdir -p "$DIST"
if [ "$MODE" = baseline ]; then
  cp "$IMG" "$DIST/Image-$TARGET-baseline"
  log "Baseline image: $DIST/Image-$TARGET-baseline"
  exit 0
fi
AK3="$WORK/AnyKernel3"
[ -d "$AK3/.git" ] || git clone -q "$AK3_URL" "$AK3"
git -C "$AK3" -c advice.detachedHead=false checkout -q -f "$AK3_COMMIT"
git -C "$AK3" clean -qfdx
STAGE="$WORK/ak3-stage-$TARGET"; rm -rf "$STAGE"; mkdir -p "$STAGE"
git -C "$AK3" archive "$AK3_COMMIT" | tar -x -C "$STAGE"
rm -rf "$STAGE"/{.git*,README.md,modules,patch,ramdisk}
sed "s/@TARGET@/$TARGET/g" "$HERE/anykernel/anykernel.sh" > "$STAGE/anykernel.sh"
cp "$IMG" "$STAGE/Image"
if [ "$SHIP_DT" = 1 ]; then
  cp "$OUT/dtb" "$STAGE/dtb"
  cp "$OUT/arch/arm64/boot/dtbo.img" "$STAGE/dtbo.img"
fi
cp "$OUT/.config" "$DIST/$NAME.config"
ZIP="$DIST/$NAME.zip"; rm -f "$ZIP"
(cd "$STAGE" && find . -exec touch -h -d "@$SOURCE_DATE_EPOCH" {} + \
   && find . -type f | LC_ALL=C sort | zip -q -X -9 "$ZIP" -@)
RZIP="$DIST/Aether-Kernel-Restore-SM-G780G.zip"; rm -f "$RZIP"
(cd "$HERE/restore" && find . -exec touch -h -d "@$SOURCE_DATE_EPOCH" {} + \
   && find . -type f | LC_ALL=C sort | zip -q -X -9 "$RZIP" -@)
(cd "$DIST" && rm -f SHA256SUMS && sha256sum -- Aether-Kernel-*.zip Aether-Kernel-*.config > SHA256SUMS)
log "Flashable zip: $ZIP"
