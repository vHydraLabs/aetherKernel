#!/usr/bin/env bash
# aetherOS 27 "Río de Janeiro": rebrands an official LineageOS 24 build for the
# Galaxy S20 FE (SM-G780G, r8q) and puts aetherKernel in it. Nothing is built
# from source: the official, signed LineageOS zip is unpacked, changed and
# packed again in the same format, with the same installer.
#
#   aetheros/build.sh --date 20261226          # download that nightly from LineageOS
#   aetheros/build.sh --zip lineage-24.0-…-r8q-signed.zip
#
# What changes (everything else is LineageOS' own image, byte for byte):
#   product  /etc/build.prop                     ro.lineage.version, ro.lineage.display.version
#            /overlay/AetherOS*Overlay.apk       names in every language, Updater feed, wallpaper
#            /media/bootanimation{,-dark}.zip    "aether" boot animation
#            /app/AetherKernelManager/           the kernel manager app, as a system app
#   boot     kernel + DTB of aetherKernel 27.0 (los24 build, same kernel source commit as
#            the LineageOS build; ramdisk and command line untouched)
#   dtbo     replaced only if aetherKernel's differs from LineageOS'
#   updater-script: a short aetherOS banner; all checks of LineageOS stay
#
# Needs Linux with: python3 brotli debugfs e2fsck (e2fsprogs) zip unzip xz openssl
# java git curl, and the Android SDK (build-tools 37, platforms/android-37*) in
# $ANDROID_HOME or app/AetherKernelManager/local.properties.
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
A=$ROOT/aetheros
VERSION=27
CODENAME="Río de Janeiro"
CODENAME_ASCII="RioDeJaneiro"
DEVICE=r8q
KERNEL_ZIP=$ROOT/dist/Aether-Kernel-27.0-RioDeJaneiro-SM-G780G.zip
APK=$ROOT/dist/AetherKernelManager-27.0.apk
OUT=$ROOT/out/aetheros
WORK=${AETHEROS_WORK:-$ROOT/out/aetheros-work}
KEYS=${AETHEROS_KEYS:-$A/keys}           # git-ignored; created on first run
FONT=${AETHEROS_FONT:-/usr/share/fonts/opentype/inter/InterDisplay-Light.otf}
WALLPAPER_SRC=$A/wallpaper/copacabana.jpg
# LineageOS' own mirrors of AOSP's tools (pinned).
MKBOOTIMG_REPO=https://github.com/LineageOS/android_system_tools_mkbootimg.git
MKBOOTIMG_REV=808ecd09666ffe0ff5800f02af693abce56eb395
AVB_REPO=https://github.com/LineageOS/android_external_avb.git
AVB_REV=50e708c56ad5c766b53a6401d18fb33d14cacdd4
LABEL="u:object_r:system_file:s0"
MTIME=20090101000000                      # 2009-01-01 (debugfs date format), as every file in LineageOS' images

die() { echo "aetheros: $*" >&2; exit 1; }
step() { echo; echo "== $*"; }

LOS_ZIP= DATE=
while [ $# -gt 0 ]; do
  case $1 in
    --zip) LOS_ZIP=$2; shift 2 ;;
    --date) DATE=$2; shift 2 ;;
    --kernel-zip) KERNEL_ZIP=$2; shift 2 ;;
    --apk) APK=$2; shift 2 ;;
    -h|--help) sed -n '2,25p' "$0"; exit 0 ;;
    *) die "unknown option $1 (see --help)" ;;
  esac
done
[ -n "$LOS_ZIP$DATE" ] || die "give --date YYYYMMDD or --zip <lineage zip>"

for t in python3 brotli debugfs e2fsck zip unzip xz openssl java git curl; do
  command -v $t >/dev/null || die "$t is missing"
done
SDK=${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' "$ROOT/app/AetherKernelManager/local.properties" 2>/dev/null)}
BT=$SDK/build-tools/37.0.0
JAR=$(ls -d "$SDK"/platforms/android-37*/android.jar 2>/dev/null | tail -1)
[ -x "$BT/aapt2" ] && [ -f "$JAR" ] || die "Android SDK build-tools 37.0.0 and platform 37 are needed (ANDROID_HOME)"
for f in "$KERNEL_ZIP" "$APK" "$FONT" "$WALLPAPER_SRC"; do [ -f "$f" ] || die "missing $f"; done

rm -rf "$WORK"; mkdir -p "$WORK" "$OUT"
W=$WORK

step "LineageOS zip"
if [ -n "$DATE" ]; then
  api="https://download.lineageos.org/api/v2/devices/$DEVICE/builds"
  curl -fsS -A "aetheros-build" "$api" -o "$W/builds.json"
  read -r name url sha < <(python3 -I - "$W/builds.json" "$DATE" <<'EOF'
import json, sys
for b in json.load(open(sys.argv[1])):
    for f in b["files"]:
        if f["filename"].endswith("-signed.zip") and f"-{sys.argv[2]}-" in f["filename"]:
            print(f["filename"], f["url"], f["sha256"]); sys.exit()
sys.exit(f"no LineageOS build dated {sys.argv[2]} for this device")
EOF
)
  mkdir -p "$ROOT/out/lineage"
  LOS_ZIP=$ROOT/out/lineage/$name
  [ -f "$LOS_ZIP" ] || curl -fL -A "aetheros-build" -o "$LOS_ZIP" "$url"
  echo "$sha  $LOS_ZIP" | sha256sum -c - || die "checksum mismatch: delete $LOS_ZIP and retry"
fi
[ -f "$LOS_ZIP" ] || die "no such file: $LOS_ZIP"
base=$(basename "$LOS_ZIP" .zip)               # lineage-24.0-20261226-nightly-r8q-signed
LOS_VER=$(echo "$base" | cut -d- -f2)           # 24.0
LOS_DATE=$(echo "$base" | cut -d- -f3)          # 20261226
[ "${LOS_VER%%.*}" = 24 ] || die "this is LineageOS $LOS_VER; aetherOS $VERSION is built on LineageOS 24"
echo "$base"
mkdir -p "$W/z"
unzip -q -o "$LOS_ZIP" -d "$W/z" META-INF/com/google/android/updater-script dynamic_partitions_op_list \
  boot.img dtbo.img product.new.dat.br product.transfer.list \
  system.new.dat.br system.transfer.list system_ext.new.dat.br system_ext.transfer.list
grep -q "\"$DEVICE\"" "$W/z/META-INF/com/google/android/updater-script" || die "not a $DEVICE build"

step "Tools: mkbootimg, avbtool (LineageOS mirrors, pinned)"
fetch() {  # repo rev dir
  git init -q "$3" && git -C "$3" fetch -q --depth 1 "$1" "$2" && git -C "$3" checkout -q FETCH_HEAD
}
fetch $MKBOOTIMG_REPO $MKBOOTIMG_REV "$W/mkbootimg"
fetch $AVB_REPO $AVB_REV "$W/avb"
avbtool() { python3 -I "$W/avb/avbtool.py" "$@"; }
img() {   # <part>: <part>.new.dat.br -> <part>.img
  brotli -d -f -o "$W/z/$1.new.dat" "$W/z/$1.new.dat.br"
  python3 -I "$A/tools/sdat2img.py" "$W/z/$1.transfer.list" "$W/z/$1.new.dat" "$W/$1.img"
  rm "$W/z/$1.new.dat"
}

step "Overlay targets from this build"
mkdir -p "$W/apks"
img system
debugfs -R "dump /system/framework/org.lineageos.platform-res.apk $W/apks/platform-res.apk" "$W/system.img"
rm "$W/system.img" "$W/z/system.new.dat.br"
img system_ext
for a in LineageSetupWizard Updater LineageParts; do
  debugfs -R "dump /priv-app/$a/$a.apk $W/apks/$a.apk" "$W/system_ext.img"
done
rm "$W/system_ext.img" "$W/z/system_ext.new.dat.br"
for f in platform-res LineageSetupWizard Updater LineageParts; do
  [ -s "$W/apks/$f.apk" ] || die "could not read $f.apk from the images"
done

step "Signing key for the overlays"
if [ ! -f "$KEYS/aetheros.pk8" ]; then
  mkdir -p "$KEYS"
  openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:4096 -out "$KEYS/key.pem" 2>/dev/null
  openssl pkcs8 -topk8 -inform PEM -outform DER -nocrypt -in "$KEYS/key.pem" -out "$KEYS/aetheros.pk8"
  openssl req -new -x509 -key "$KEYS/key.pem" -out "$KEYS/aetheros.x509.pem" -days 10000 \
    -subj "/O=aetherOS/CN=aetherOS overlays"
  rm "$KEYS/key.pem"
  echo "new key in $KEYS (keep it: later builds should use the same one)"
fi

step "Assets"
mkdir -p "$W/assets"
python3 "$A/wallpaper/gen_wallpaper.py" "$WALLPAPER_SRC" "$W/assets/wallpaper.jpg"
python3 "$A/bootanimation/gen_bootanimation.py" "$FONT" "$W/assets" >/dev/null
python3 "$A/overlays/gen_overlays.py" --apks "$W/apks" --wallpaper "$W/assets/wallpaper.jpg" \
  --out "$W/overlays" --key "$KEYS/aetheros.pk8" --cert "$KEYS/aetheros.x509.pem" \
  --build-tools "$BT" --android-jar "$JAR"

step "product"
img product
rm "$W/z/product.new.dat.br"
P=$W/product.img
PSIZE=$(stat -c %s "$P")
grep -q "^resize product $PSIZE\$" "$W/z/dynamic_partitions_op_list" || die "product size differs from the op list"
psalt=$(avbtool info_image --image "$P" | awk '/Partition Name: *product/{f=1} f && /Salt:/{print $2; exit}')
[ -n "$psalt" ] || die "product has no hashtree footer"
avbtool erase_footer --image "$P"               # back to the bare ext4 image

debugfs -R "cat /etc/build.prop" "$P" > "$W/build.prop"
grep -q "^ro.lineage.version=" "$W/build.prop" || die "ro.lineage.version is not in product/etc/build.prop"
python3 -I - "$W/build.prop" "$VERSION" "$CODENAME" "$CODENAME_ASCII" "$LOS_VER" "$LOS_DATE" <<'EOF'
import sys
path, ver, name, ascii_name, los_ver, los_date = sys.argv[1:]
lines = open(path, encoding="utf-8").read().splitlines()
lineage = next(l.split("=", 1)[1] for l in lines if l.startswith("ro.lineage.version="))
dev = lineage.rsplit("-", 1)[1]
new = {
    # About phone shows this under "aetherOS version"; the LineageOS build stays visible.
    "ro.lineage.version": f"{ver} {name} (LineageOS {lineage})",
    "ro.lineage.display.version": f"aetherOS-{ver}-{ascii_name}-{los_date}-{dev}",
}
out = [f"{l.split('=', 1)[0]}={new[l.split('=', 1)[0]]}" if l.split("=", 1)[0] in new else l for l in lines]
assert sum(l.split("=", 1)[0] in new for l in lines) == len(new), "props not found"
# ro.lineage.build.version stays: the Updater compares it.
open(path, "w", encoding="utf-8").write("\n".join(out) + "\n")
EOF
grep "^ro.lineage" "$W/build.prop"

printf '%s\0' "$LABEL" > "$W/label"
{
  put() {  # local remote
    echo "rm $2"
    echo "write $1 $2"
    echo "sif $2 mode 0100644"; echo "sif $2 uid 0"; echo "sif $2 gid 0"; echo "sif $2 mtime $MTIME"
    echo "ea_set -f $W/label $2 security.selinux"
  }
  mkd() {
    echo "mkdir $1"
    echo "sif $1 mode 040755"; echo "sif $1 uid 0"; echo "sif $1 gid 0"; echo "sif $1 mtime $MTIME"
    echo "ea_set -f $W/label $1 security.selinux"
  }
  put "$W/build.prop" /etc/build.prop
  put "$W/assets/bootanimation.zip" /media/bootanimation.zip
  put "$W/assets/bootanimation.zip" /media/bootanimation-dark.zip
  for o in "$W"/overlays/*.apk; do put "$o" "/overlay/$(basename "$o")"; done
  mkd /app/AetherKernelManager
  put "$APK" /app/AetherKernelManager/AetherKernelManager.apk
} > "$W/debugfs.cmd"
# "rm" of a file that is not there yet only prints a warning.
debugfs -w -f "$W/debugfs.cmd" "$P" > "$W/debugfs.log" 2>&1
e2fsck -fn "$P" > "$W/e2fsck.log" 2>&1 || { cat "$W/e2fsck.log"; die "e2fsck found errors in product"; }
grep -q "Fix? no" "$W/e2fsck.log" && { cat "$W/e2fsck.log"; die "e2fsck reports problems in product"; }
tail -1 "$W/e2fsck.log"

check() {  # remote local
  debugfs -R "dump $1 $W/check" "$P" 2>/dev/null
  cmp -s "$W/check" "$2" || die "$1 does not read back as written"
  debugfs -R "ea_get $1 security.selinux" "$P" 2>/dev/null | grep -q "$LABEL" || die "$1 has no SELinux label"
}
check /etc/build.prop "$W/build.prop"
check /media/bootanimation.zip "$W/assets/bootanimation.zip"
check /media/bootanimation-dark.zip "$W/assets/bootanimation.zip"
for o in "$W"/overlays/*.apk; do check "/overlay/$(basename "$o")" "$o"; done
check /app/AetherKernelManager/AetherKernelManager.apk "$APK"
rm -f "$W/check"

avbtool add_hashtree_footer --image "$P" --partition_size "$PSIZE" --partition_name product \
  --hash_algorithm sha256 --salt "$psalt" --algorithm NONE --do_not_generate_fec
[ "$(stat -c %s "$P")" = "$PSIZE" ] || die "product image size changed"
python3 -I "$A/tools/img2sdat.py" "$P" "$W/z" product
python3 -I "$A/tools/sdat2img.py" "$W/z/product.transfer.list" "$W/z/product.new.dat" "$W/check.img" >/dev/null
cmp -s "$P" "$W/check.img" || die "product transfer list does not rebuild the image"
rm "$W/check.img" "$P"
brotli -q 6 -f -o "$W/z/product.new.dat.br" "$W/z/product.new.dat"
rm "$W/z/product.new.dat"

step "boot: aetherKernel"
mkdir -p "$W/kernel"
unzip -q -o "$KERNEL_ZIP" 'kernels/los24/*' -d "$W/kernel"
xz -dc "$W/kernel/kernels/los24/Image.xz" > "$W/kernel/Image"
xz -dc "$W/kernel/kernels/los24/dtb.xz" > "$W/kernel/dtb"
xz -dc "$W/kernel/kernels/los24/dtbo.img.xz" > "$W/kernel/dtbo.img"
grep -aq "Linux version [^ ]*-Aether-" "$W/kernel/Image" || die "not an aetherKernel Image"
B=$W/boot
mkdir -p "$B"
avbtool info_image --image "$W/z/boot.img" > "$B/avb.txt"
bsize=$(awk '/^Image size:/{print $3; exit}' "$B/avb.txt")
bsalt=$(awk '/Salt:/{print $2; exit}' "$B/avb.txt")
mapfile -t bprops < <(sed -n "s/^ *Prop: \(.*\) -> '\(.*\)'$/\1:\2/p" "$B/avb.txt")
python3 -I "$W/mkbootimg/unpack_bootimg.py" --boot_img "$W/z/boot.img" --out "$B/u" --format=mkbootimg -0 > "$B/args"
mapfile -d '' bargs < "$B/args"
cp "$W/kernel/Image" "$B/u/kernel"
cp "$W/kernel/dtb" "$B/u/dtb"
(cd "$B" && python3 -E -s "$W/mkbootimg/mkbootimg.py" "${bargs[@]}" --output "$B/boot.img")
avbtool add_hash_footer --image "$B/boot.img" --partition_size "$bsize" --partition_name boot \
  --algorithm NONE --salt "$bsalt" $(printf -- '--prop %s ' "${bprops[@]}")
# Read it back: our kernel and DTB, LineageOS' ramdisk and command line.
python3 -I "$W/mkbootimg/unpack_bootimg.py" --boot_img "$B/boot.img" --out "$B/v" --format=mkbootimg -0 > "$B/args2"
cmp -s "$B/v/kernel" "$W/kernel/Image" && cmp -s "$B/v/dtb" "$W/kernel/dtb" \
  && cmp -s "$B/v/ramdisk" "$B/u/ramdisk" || die "boot.img does not read back"
[ "$(sed 's#/v/#/u/#g' "$B/args2" | tr '\0' '\n')" = "$(tr '\0' '\n' < "$B/args")" ] || die "boot.img header changed"
cp "$B/boot.img" "$W/z/boot.img"

DTBO_CHANGED=0
dlen=$(stat -c %s "$W/kernel/dtbo.img")
if ! cmp -s "$W/kernel/dtbo.img" <(head -c "$dlen" "$W/z/dtbo.img"); then
  DTBO_CHANGED=1
  avbtool info_image --image "$W/z/dtbo.img" > "$B/dtbo-avb.txt"
  cp "$W/kernel/dtbo.img" "$B/dtbo.img"
  avbtool add_hash_footer --image "$B/dtbo.img" --partition_name dtbo --algorithm NONE \
    --partition_size "$(awk '/^Image size:/{print $3; exit}' "$B/dtbo-avb.txt")" \
    --salt "$(awk '/Salt:/{print $2; exit}' "$B/dtbo-avb.txt")"
  cp "$B/dtbo.img" "$W/z/dtbo.img"
  echo "dtbo: aetherKernel's"
else
  echo "dtbo: aetherKernel's is identical to LineageOS', kept"
fi

step "Installer"
US=$W/z/META-INF/com/google/android/updater-script
python3 -I - "$US" "$VERSION" "$CODENAME_ASCII" "$LOS_VER" "$LOS_DATE" <<'EOF'
import sys
path, ver, name, los, date = sys.argv[1:]
s = open(path).read()
anchor = 'ui_print("Target: '
assert s.count(anchor) == 1
banner = (f'ui_print(" ");\nui_print("aetherOS {ver}  Rio de Janeiro");\n'
          f'ui_print("based on LineageOS {los} ({date})");\nui_print("kernel: aetherKernel 27.0");\n'
          f'ui_print(" ");\n')
open(path, "w").write(s.replace(anchor, banner + anchor))
EOF

step "Zip"
NAME=aetherOS-$VERSION-$CODENAME_ASCII-$LOS_DATE-$DEVICE
Z=$OUT/$NAME.zip
cp "$LOS_ZIP" "$Z"
changed="boot.img product.new.dat.br product.transfer.list META-INF/com/google/android/updater-script"
[ $DTBO_CHANGED = 1 ] && changed="$changed dtbo.img"
zip -q -d "$Z" $changed
# Same storage as LineageOS: .br data stored, everything else deflated.
(cd "$W/z" && zip -q -0 "$Z" product.new.dat.br \
   && zip -q "$Z" boot.img product.transfer.list META-INF/com/google/android/updater-script \
      $([ $DTBO_CHANGED = 1 ] && echo dtbo.img))
zip -q -z "$Z" < /dev/null                        # LineageOS' signature no longer applies
unzip -tq "$Z"
(cd "$OUT" && sha256sum "$NAME.zip" > "$NAME.zip.sha256")
echo
echo "$Z"
cat "$Z.sha256"
