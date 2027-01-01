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
#   system   /system/build.prop                  ro.build.date(.utc) = aetherOS build time (Updater)
#                                                ro.system.build.fingerprint + ".aetheros.<build>" (package cache)
#            /system/etc/security/otacerts.zip   + aetherOS release certificate (OTA verification)
#   product  /etc/build.prop                     ro.lineage.version, ro.lineage.display.version
#            /overlay/AetherOS*Overlay.apk       names in every language, Updater feed, wallpaper,
#                                                glass shade (more see-through panel over the blur)
#            /media/bootanimation{,-dark}.zip    "aether" boot animation
#            /app/AetherKernelManager/           the kernel manager app, as a system app
#            /app/AetherSettings/                aetherSettings (fonts, charge limit, private DNS,
#                                                hidden apps), on the Settings home page
#   boot     kernel + DTB of aetherKernel 27.0 (los24 build, same kernel source commit as
#            the LineageOS build; ramdisk and command line untouched)
#   dtbo     replaced only if aetherKernel's differs from LineageOS'
#   recovery LineageOS' recovery.img (shipped in their zip, never flashed by it),
#            whose otacerts.zip also holds the aetherOS certificate; the zip flashes it,
#            so the Updater's installs verify
#   updater-script: a short aetherOS banner; all checks of LineageOS stay; at the
#     end, Magisk is installed (aetheros/magisk; a failure leaves aetherOS without root)
#   metadata(.pb): post-timestamp = build time
# The zip is signed with the aetherOS release key (keys/releasekey.*) and checked
# with a port of Android's RecoverySystem.verifyPackage(). Keep the keys: an
# installed aetherOS only accepts updates signed with the same release key.
#
# Needs Linux with: python3 brotli debugfs e2fsck (e2fsprogs) lz4 cpio zip unzip xz openssl
# java git curl, and the Android SDK (build-tools 37, platforms/android-37*) in
# $ANDROID_HOME or app/AetherKernelManager/local.properties.
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
A=$ROOT/aetheros
VERSION=27
CODENAME="Río de Janeiro"
CODENAME_ASCII="RioDeJaneiro"
DEVICE=r8q
REPO=vHydraLabs/aetherKernel
KERNEL_ZIP=$ROOT/dist/Aether-Kernel-27.0-RioDeJaneiro-SM-G780G.zip
APK=$ROOT/dist/AetherKernelManager-27.0.apk
SETTINGS_APK=$ROOT/dist/AetherSettings-27.0.apk
OUT=$ROOT/out/aetheros
WORK=${AETHEROS_WORK:-$ROOT/out/aetheros-work}
KEYS=${AETHEROS_KEYS:-$A/keys}           # git-ignored; created on first run
FONT=${AETHEROS_FONT:-/usr/share/fonts/opentype/inter/InterDisplay-Light.otf}
WALLPAPER_SRC=$A/wallpaper/copacabana.jpg
# Lawnchair (GPL-3.0, https://github.com/LawnchairLauncher/lawnchair), preinstalled
# as a normal app, signed by its developers so their updates install over it.
LAWNCHAIR_URL=https://github.com/LawnchairLauncher/lawnchair/releases/download/v15.0.0-beta3.0/Lawnchair.15.0.0.Beta.3.0.apk
LAWNCHAIR_SHA256=d4200d0985169fd79ba1bd225d653f2a2fe7b50aa07cb0d05ca64c7623f86059
LAWNCHAIR_CERT_SHA256=747c3645b357258b2e23e851e53c96747fe0add007e5ba2cd97e8c85572e4dc5
# Magisk (root), installed by the zip in recovery (aetheros/magisk). The official
# APK of the latest stable release, unmodified; signed by its author's key.
MAGISK_VER=31.1
MAGISK_URL=https://github.com/topjohnwu/Magisk/releases/download/v$MAGISK_VER/Magisk-v$MAGISK_VER.apk
MAGISK_SHA256=89cefac0a318afa39fb3880c45c87b036c05bc1ebf02a7a715b7f8d7c26ac6e7
MAGISK_CERT_SHA256=b4cb83b4dad99f997dbe872f013aa16c14eec41d167021f371f7e1330f273ee6
# LineageOS' platform certificate (framework-res.apk). Every APK of system,
# system_ext and product signed with it is re-signed with aetherOS' platform key
# (aetheros/tools/resign_platform.py), so aetherOS can ship its own builds of
# platform apps. A new certificate in a LineageOS build stops the build.
LINEAGE_PLATFORM_SHA256=59988fff31e2f85fbaddc5b37704be97d1c5b7db72a4fb2ed5f07b58ccf20ccf
# LineageOS' own mirrors of AOSP's tools (pinned).
MKBOOTIMG_REPO=https://github.com/LineageOS/android_system_tools_mkbootimg.git
MKBOOTIMG_REV=808ecd09666ffe0ff5800f02af693abce56eb395
AVB_REPO=https://github.com/LineageOS/android_external_avb.git
AVB_REV=50e708c56ad5c766b53a6401d18fb33d14cacdd4
LABEL="u:object_r:system_file:s0"
MTIME=20090101000000                      # 2009-01-01 (debugfs date format), as every file in LineageOS' images
BUILD_TS=${AETHEROS_BUILD_TIME:-$(date +%s)}
BUILD_DATE=$(LC_ALL=C date -u -d "@$BUILD_TS" '+%a %b %-d %H:%M:%S UTC %Y')
BUILD_ID=$(date -u -d "@$BUILD_TS" +%Y%m%d-%H%M)

die() { echo "aetheros: $*" >&2; exit 1; }
step() { echo; echo "== $*"; }

LOS_ZIP= DATE=
while [ $# -gt 0 ]; do
  case $1 in
    --zip) LOS_ZIP=$2; shift 2 ;;
    --date) DATE=$2; shift 2 ;;
    --kernel-zip) KERNEL_ZIP=$2; shift 2 ;;
    --apk) APK=$2; shift 2 ;;
    --settings-apk) SETTINGS_APK=$2; shift 2 ;;
    -h|--help) sed -n '2,29p' "$0"; exit 0 ;;
    *) die "unknown option $1 (see --help)" ;;
  esac
done
[ -n "$LOS_ZIP$DATE" ] || die "give --date YYYYMMDD or --zip <lineage zip>"

for t in python3 brotli debugfs e2fsck fsck.erofs lz4 cpio zip unzip xz openssl java git curl; do
  command -v $t >/dev/null || die "$t is missing"
done
python3 -c "import fontTools, PIL" 2>/dev/null || die "python3 needs fonttools and pillow (pip install fonttools pillow)"
SDK=${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' "$ROOT/app/AetherKernelManager/local.properties" 2>/dev/null)}
BT=$SDK/build-tools/37.0.0
JAR=$(ls -d "$SDK"/platforms/android-37*/android.jar 2>/dev/null | tail -1)
[ -x "$BT/aapt2" ] && [ -f "$JAR" ] || die "Android SDK build-tools 37.0.0 and platform 37 are needed (ANDROID_HOME)"
for f in "$KERNEL_ZIP" "$APK" "$SETTINGS_APK" "$FONT" "$WALLPAPER_SRC"; do [ -f "$f" ] || die "missing $f"; done

[ -n "$WORK" ] && [ "$WORK" != / ] || die "bad work directory"
rm -rf "$WORK"; mkdir -p "$WORK" "$OUT"
W=$WORK

step "LineageOS zip"
if [ -n "$DATE" ]; then
  api="https://download.lineageos.org/api/v2/devices/$DEVICE/builds"
  curl -fsS -A "aetheros-build" "$api" -o "$W/builds.json"
  read -r name url sha < <(python3 -I "$A/tools/lineage_build.py" "$W/builds.json" "$DATE")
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
  META-INF/com/android/metadata META-INF/com/android/metadata.pb boot.img dtbo.img recovery.img \
  product.new.dat.br product.transfer.list system.new.dat.br system.transfer.list \
  system_ext.new.dat.br system_ext.transfer.list vendor.new.dat.br vendor.transfer.list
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
  rm "$W/z/$1.new.dat" "$W/z/$1.new.dat.br"
}

step "Overlay targets and the ROM's own overlays, from this build"
# Targets: the APKs whose resources aetherOS overlays. ROM overlays: every static
# overlay of the build, so ours cover every configuration they use and none of
# them outranks ours (gen_overlays.py checks both).
mkdir -p "$W/apks" "$W/rom-overlays"/{vendor,product,system_ext}
img system
img system_ext
img product
img vendor
dumpf() {  # image path name
  debugfs -R "dump $2 $W/apks/$3" "$W/$1.img" 2>/dev/null
  [ -s "$W/apks/$3" ] || die "could not read $1:$2"
}
dumpf system /system/framework/org.lineageos.platform-res.apk platform-res.apk
dumpf system /system/framework/framework-res.apk framework-res.apk
"$BT/apksigner" verify --print-certs-pem "$W/apks/framework-res.apk" 2>/dev/null \
  | sed -n '/BEGIN CERT/,/END CERT/p' > "$W/lineage-platform.x509.pem"
[ "$(openssl x509 -in "$W/lineage-platform.x509.pem" -outform DER | sha256sum | cut -d' ' -f1)" = "$LINEAGE_PLATFORM_SHA256" ] \
  || die "framework-res.apk is not signed with LineageOS' known platform certificate"
dumpf system /system/app/AdvancedDisplay/AdvancedDisplay.apk AdvancedDisplay.apk
for a in LineageSetupWizard Updater LineageParts Settings LineageSettingsProvider Launcher3QuickStep SystemUI; do
  dumpf system_ext /priv-app/$a/$a.apk $a.apk
done
dumpf system /system/priv-app/DocumentsUI/DocumentsUI.apk DocumentsUI.apk
for a in Dialer Contacts; do dumpf product /priv-app/$a/$a.apk $a.apk; done
for a in Twelve messaging Aperture Glimpse DeskClock Etar ExactCalculator Jelly Recorder; do
  dumpf product /app/$a/$a.apk $a.apk
done
debugfs -R "rdump /overlay $W/rom-overlays/product" "$W/product.img" 2>/dev/null
debugfs -R "rdump /overlay $W/rom-overlays/system_ext" "$W/system_ext.img" 2>/dev/null
mkdir -p "$W/vendor-fs"
fsck.erofs --extract="$W/vendor-fs" "$W/vendor.img" >/dev/null
cp -r "$W/vendor-fs/overlay/." "$W/rom-overlays/vendor/"
# vendor (EROFS) is not changed: its APKs with LineageOS' platform certificate keep
# it. None may share a UID with the re-signed apps (Android stops at boot on a shared
# user whose members' signatures differ); vendor_mac_permissions.xml keeps giving
# them seinfo platform by LineageOS' certificate.
while read -r v; do
  [ "$("$BT/apksigner" verify --print-certs "$v" 2>/dev/null | grep -m1 'certificate SHA-256' | awk '{print $NF}')" = \
    "$LINEAGE_PLATFORM_SHA256" ] || continue
  "$BT/aapt2" dump xmltree --file AndroidManifest.xml "$v" | grep -q "sharedUserId" \
    && die "vendor: ${v#"$W/vendor-fs"} has LineageOS' platform certificate and a shared UID"
  echo "vendor: ${v#"$W/vendor-fs"} keeps LineageOS' platform certificate"
done < <(find "$W/vendor-fs" -name "*.apk")
# The Updater compares ro.build.date.utc. system and product set it (product is
# loaded last and wins; both are changed below); system_ext and vendor must not.
debugfs -R "cat /etc/build.prop" "$W/system_ext.img" 2>/dev/null | grep -q "^ro.build.date.utc=" &&
  die "system_ext sets ro.build.date.utc: change it there too"
grep -qs "^ro.build.date.utc=" "$W/vendor-fs/build.prop" "$W/vendor-fs/default.prop" &&
  die "vendor sets ro.build.date.utc: change it there too"
rm -rf "$W/vendor-fs" "$W/vendor.img"
n=$(find "$W/rom-overlays" -name "*.apk" | wc -l)
[ "$n" -gt 40 ] || die "only $n ROM overlays found"
echo "$(ls "$W/apks" | wc -l) target APKs, $n ROM overlays"

step "Lawnchair"
mkdir -p "$W/dl"
[ -f "$W/dl/Lawnchair.apk" ] && echo "$LAWNCHAIR_SHA256  $W/dl/Lawnchair.apk" | sha256sum -c --quiet 2>/dev/null ||
  curl -fsSL -o "$W/dl/Lawnchair.apk" "$LAWNCHAIR_URL" || die "Lawnchair download failed"
echo "$LAWNCHAIR_SHA256  $W/dl/Lawnchair.apk" | sha256sum -c --quiet || die "Lawnchair APK checksum differs"
certs=$("$BT/apksigner" verify --print-certs "$W/dl/Lawnchair.apk" 2>/dev/null) || die "Lawnchair APK signature does not verify"
grep -q "SHA-256 digest: $LAWNCHAIR_CERT_SHA256" <<< "$certs" || die "Lawnchair APK is not signed by Lawnchair's certificate"
# Native libraries are loaded from the APK (extractNativeLibs=false, stored, aligned):
# a preinstalled app gets no extracted lib/ folder.
lawnchair_manifest=$("$BT/aapt2" dump xmltree --file AndroidManifest.xml "$W/dl/Lawnchair.apk")
grep -q "extractNativeLibs(0x010104ea)=false" <<< "$lawnchair_manifest" && "$BT/zipalign" -c -p 4 "$W/dl/Lawnchair.apk" \
  || die "Lawnchair APK needs extracted native libraries"

step "Magisk $MAGISK_VER"
[ -f "$W/dl/Magisk.apk" ] && echo "$MAGISK_SHA256  $W/dl/Magisk.apk" | sha256sum -c --quiet 2>/dev/null ||
  curl -fsSL -o "$W/dl/Magisk.apk" "$MAGISK_URL" || die "Magisk download failed"
echo "$MAGISK_SHA256  $W/dl/Magisk.apk" | sha256sum -c --quiet || die "Magisk APK checksum differs"
certs=$("$BT/apksigner" verify --print-certs "$W/dl/Magisk.apk" 2>/dev/null) || die "Magisk APK signature does not verify"
grep -q "SHA-256 digest: $MAGISK_CERT_SHA256" <<< "$certs" || die "Magisk APK is not signed by Magisk's certificate"
# What aetheros/magisk/*.sh use from the APK, as Magisk's own installer does.
magisk_files=$(unzip -Z1 "$W/dl/Magisk.apk")
for f in lib/arm64-v8a/libbusybox.so lib/arm64-v8a/libmagiskboot.so lib/arm64-v8a/libmagiskinit.so \
         lib/arm64-v8a/libmagisk.so lib/arm64-v8a/libinit-ld.so assets/util_functions.sh assets/boot_patch.sh; do
  grep -qx "$f" <<< "$magisk_files" || die "Magisk APK has no $f"
done
[ "$(unzip -p "$W/dl/Magisk.apk" assets/util_functions.sh | grep -m1 "^MAGISK_VER=")" = "MAGISK_VER='$MAGISK_VER'" ] \
  || die "Magisk APK is not version $MAGISK_VER"
for fn in setup_flashable mount_partitions check_data get_flags find_boot_image api_level_arch_detect \
          install_magisk recovery_cleanup flash_image run_migrations; do
  unzip -p "$W/dl/Magisk.apk" assets/util_functions.sh | grep -q "^$fn() {" || die "Magisk's util_functions.sh has no $fn"
done
# flash.sh runs boot_patch.sh itself (as install_magisk does) to add aetherOS'
# setup to the ramdisk before the flash: it needs the ramdisk it leaves behind.
bp=$(unzip -p "$W/dl/Magisk.apk" assets/boot_patch.sh)
for want in '^ *RAMDISK=ramdisk.cpio$' '"mkdir 0750 overlay.d/sbin"' '^./magiskboot repack "\$BOOTIMAGE"'; do
  grep -qE -- "$want" <<< "$bp" || die "Magisk's boot_patch.sh has no $want"
done
! grep -q "magiskboot cleanup" <<< "$bp" || die "Magisk's boot_patch.sh cleans up: flash.sh needs its ramdisk"
rm -rf "$W/z/aetheros/magisk" && mkdir -p "$W/z/aetheros/magisk"
cp "$W/dl/Magisk.apk" "$W/z/aetheros/magisk/magisk.zip"
unzip -p "$W/dl/Magisk.apk" lib/arm64-v8a/libbusybox.so > "$W/z/aetheros/magisk/busybox"
cp "$A/magisk/install.sh" "$A/magisk/flash.sh" "$A/magisk/magisk-app.sh" \
   "$A/magisk/aetheros-setup.rc" "$A/magisk/aetheros-setup.sh" "$W/z/aetheros/magisk/"
MAGISK_ENTRIES=$(cd "$W/z" && for f in aetheros/magisk/*; do echo "+$f"; done)

step "Keys"
newkey() {  # name subject
  [ -f "$KEYS/$1.pk8" ] && return
  mkdir -p "$KEYS"
  openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:4096 -out "$KEYS/key.pem" 2>/dev/null
  openssl pkcs8 -topk8 -inform PEM -outform DER -nocrypt -in "$KEYS/key.pem" -out "$KEYS/$1.pk8"
  openssl req -new -x509 -key "$KEYS/key.pem" -out "$KEYS/$1.x509.pem" -days 10000 -subj "$2"
  rm "$KEYS/key.pem"
  echo "new key $KEYS/$1 (keep it: later builds must use the same one)"
}
newkey aetheros "/O=aetherOS/CN=aetherOS overlays"
newkey releasekey "/O=aetherOS/CN=aetherOS release"
newkey platform "/O=aetherOS/CN=aetherOS platform"
# Platform re-signing: <part> queues a put for every APK of the partition signed
# with LineageOS' platform certificate, re-signed with aetherOS' platform key.
resign() {  # part
  python3 -I "$A/tools/resign_platform.py" --image "$W/$1.img" --part "$1" \
    --old-cert "$W/lineage-platform.x509.pem" --key "$KEYS/platform.pk8" --cert "$KEYS/platform.x509.pem" \
    --build-tools "$BT" --out "$W/resigned" > "$W/$1.resigned" || die "re-signing $1 failed"
  while IFS=$'\t' read -r remote local; do put "$1" "$local" "$remote"; done < "$W/$1.resigned"
}

step "Assets"
mkdir -p "$W/assets"
python3 "$A/wallpaper/gen_wallpaper.py" "$WALLPAPER_SRC" "$W/assets/wallpaper.jpg"
python3 "$A/bootanimation/gen_bootanimation.py" "$FONT" "$W/assets" >/dev/null
python3 "$A/overlays/gen_overlays.py" --apks "$W/apks" --rom-overlays "$W/rom-overlays" \
  --wallpaper "$W/assets/wallpaper.jpg" --font "$FONT" \
  --out "$W/overlays" --key "$KEYS/aetheros.pk8" --cert "$KEYS/aetheros.x509.pem" \
  --build-tools "$BT" --android-jar "$JAR"
# Launcher: iOS-like open/close springs, icons 12 % bigger (see the module's docstring).
python3 "$A/overlays/launcher_motion.py" --launcher-apk "$W/apks/Launcher3QuickStep.apk" \
  --rom-overlays "$W/rom-overlays" --out "$W/overlays" \
  --key "$KEYS/aetheros.pk8" --cert "$KEYS/aetheros.x509.pem" --build-tools "$BT" --android-jar "$JAR"
n=$(ls "$W"/overlays/*.apk | wc -l)
[ "$n" -eq 25 ] || die "expected 25 overlays, got $n"

# Partition editing: open (strip the AVB footer), queue debugfs commands, close
# (write, e2fsck, read back, hashtree footer with LineageOS' salt, transfer list,
# round trip, brotli).
open_part() {  # part
  local img=$W/$1.img salt
  [ "$(stat -c %s "$img")" = "$(awk -v p="$1" '$1=="resize" && $2==p {print $3}' "$W/z/dynamic_partitions_op_list")" ] \
    || die "$1 size differs from the op list"
  salt=$(avbtool info_image --image "$img" | awk -v p="$1" '$0 ~ "Partition Name: *"p"$" {f=1} f && /Salt:/{print $2; exit}')
  [ -n "$salt" ] || die "$1 has no hashtree footer"
  echo "$salt" > "$W/$1.salt"
  stat -c %s "$img" > "$W/$1.size"
  avbtool erase_footer --image "$img"
  : > "$W/$1.cmd"; : > "$W/$1.checks"
}
put() {  # part local remote [SELinux label, default $LABEL]
  local label=${4:-$LABEL} lf=$W/label
  if [ "$label" != "$LABEL" ]; then lf=$W/label.${label//[^a-z_]/_}; printf '%s\0' "$label" > "$lf"; fi
  printf 'rm %s\nwrite %s %s\n' "$3" "$2" "$3" >> "$W/$1.cmd"
  printf 'sif %s mode 0100644\nsif %s uid 0\nsif %s gid 0\nsif %s mtime %s\nea_set -f %s %s security.selinux\n' \
    "$3" "$3" "$3" "$3" "$MTIME" "$lf" "$3" >> "$W/$1.cmd"
  echo "$3 $2 $label" >> "$W/$1.checks"
}
mkd() {  # part remote
  printf 'mkdir %s\nsif %s mode 040755\nsif %s uid 0\nsif %s gid 0\nsif %s mtime %s\nea_set -f %s %s security.selinux\n' \
    "$2" "$2" "$2" "$2" "$2" "$MTIME" "$W/label" "$2" >> "$W/$1.cmd"
}
close_part() {  # part
  local img=$W/$1.img
  debugfs -w -f "$W/$1.cmd" "$img" > "$W/$1.debugfs.log" 2>&1
  e2fsck -fn "$img" > "$W/$1.e2fsck.log" 2>&1 || { cat "$W/$1.e2fsck.log"; die "e2fsck found errors in $1"; }
  ! grep -q "Fix? no" "$W/$1.e2fsck.log" || { cat "$W/$1.e2fsck.log"; die "e2fsck reports problems in $1"; }
  echo "$1: $(tail -1 "$W/$1.e2fsck.log")"
  while read -r remote local label; do
    debugfs -R "dump $remote $W/check" "$img" 2>/dev/null
    cmp -s "$W/check" "$local" || die "$1:$remote does not read back as written"
    debugfs -R "ea_get $remote security.selinux" "$img" 2>/dev/null | grep -qF "\"$label\\000\"" \
      || die "$1:$remote does not have the SELinux label $label"
  done < "$W/$1.checks"
  rm -f "$W/check"
  avbtool add_hashtree_footer --image "$img" --partition_size "$(cat "$W/$1.size")" --partition_name "$1" \
    --hash_algorithm sha256 --salt "$(cat "$W/$1.salt")" --algorithm NONE --do_not_generate_fec
  [ "$(stat -c %s "$img")" = "$(cat "$W/$1.size")" ] || die "$1 image size changed"
  python3 -I "$A/tools/img2sdat.py" "$img" "$W/z" "$1"
  python3 -I "$A/tools/sdat2img.py" "$W/z/$1.transfer.list" "$W/z/$1.new.dat" "$W/check.img" >/dev/null
  cmp -s "$img" "$W/check.img" || die "$1 transfer list does not rebuild the image"
  rm "$W/check.img" "$img"
  brotli -q 6 -f -o "$W/z/$1.new.dat.br" "$W/z/$1.new.dat"
  rm "$W/z/$1.new.dat"
}
printf '%s\0' "$LABEL" > "$W/label"

step "system: build time, OTA certificate"
open_part system
debugfs -R "cat /system/build.prop" "$W/system.img" > "$W/system-build.prop"
# ro.system.build.fingerprint (LineageOS' own; apps and Play see ro.build.fingerprint,
# Samsung's, unchanged) gets the aetherOS build: Android keys its parsed-package cache
# on the partitions' fingerprints (PackagePartitions.getFingerprint), and with
# LineageOS' value every aetherOS build looked like the last one, so a changed
# AndroidManifest (new activities of Aether Kernel Manager) was not read again.
sysfp=$(sed -n 's/^ro.system.build.fingerprint=//p' "$W/system-build.prop")
[[ "$sysfp" =~ ^([^:]+:[^/]+/[^/]+/)([^:]+)(:.+)$ ]] || die "unexpected ro.system.build.fingerprint: $sysfp"
sysfp_new="${BASH_REMATCH[1]}${BASH_REMATCH[2]%%.aetheros.*}.aetheros.$BUILD_ID${BASH_REMATCH[3]}"
python3 -I "$A/tools/set_props.py" "$W/system-build.prop" \
  "ro.build.date.utc=$BUILD_TS" "ro.build.date=$BUILD_DATE" "ro.system.build.fingerprint=$sysfp_new"
grep -E "^ro.build.date|^ro.system.build.fingerprint" "$W/system-build.prop"
# otacerts.zip: aetherOS' release certificate, plus LineageOS' (so their official
# zips still verify if imported by hand).
debugfs -R "dump /system/etc/security/otacerts.zip $W/otacerts-lineage.zip" "$W/system.img"
python3 -I "$A/tools/otacerts.py" "$W/otacerts-lineage.zip" "$KEYS/releasekey.x509.pem" "$W/otacerts.zip"
put system "$W/system-build.prop" /system/build.prop
put system "$W/otacerts.zip" /system/etc/security/otacerts.zip
# Platform key: the framework and every platform app of system, and SELinux's
# seinfo "platform" for aetherOS' certificate too (LineageOS' stays, for the APEX
# and vendor apps that keep it).
rm -rf "$W/resigned"
resign system
debugfs -R "cat /system/etc/selinux/plat_mac_permissions.xml" "$W/system.img" > "$W/plat_mac_permissions-lineage.xml" 2>/dev/null
# For the Lawnchair step: the framework its launch code is checked against.
rm -f "$W/framework.jar"
debugfs -R "dump /system/framework/framework.jar $W/framework.jar" "$W/system.img" 2>/dev/null
[ -s "$W/framework.jar" ] || die "framework.jar not found in system"
python3 -I "$A/tools/mac_permissions.py" "$W/plat_mac_permissions-lineage.xml" "$W/lineage-platform.x509.pem" \
  "$KEYS/platform.x509.pem" "$W/plat_mac_permissions.xml" || die "plat_mac_permissions.xml"
put system "$W/plat_mac_permissions.xml" /system/etc/selinux/plat_mac_permissions.xml "u:object_r:mac_perms_file:s0"
close_part system

step "system_ext: platform key"
open_part system_ext
resign system_ext
close_part system_ext

step "aetherOS SystemUI (code changes, Magisk module)"
# LineageOS' SystemUI with aetherOS' smali patches (aetheros/systemui/patches.py),
# signed with the platform key, shipped as a Magisk module that the zip installs
# (flash.sh): the Magisk app can turn it off, and it turns itself off on a crash
# loop or on another system. smali/baksmali: Google's, pinned with their
# dependencies (aetheros/systemui/smali.deps).
mkdir -p "$W/dl/smali"
while read -r g a v sum; do
  case "$g" in ''|'#'*) continue;; esac
  f="$W/dl/smali/$a-$v.jar"
  [ -s "$f" ] && echo "$sum  $f" | sha256sum -c --quiet 2>/dev/null && continue
  rel="${g//.//}/$a/$v/$a-$v.jar"
  case "$g" in
    com.android.tools.*) curl -fsSL --retry 4 --retry-delay 5 -o "$f" "https://dl.google.com/android/maven2/$rel" ;;
    # Maven Central, or its Google Cloud mirror or the Gradle plugin portal's copy
    # when Central refuses (429); the SHA-256 check below is the same for all three
    *) curl -fsSL --retry 2 --retry-delay 5 -o "$f" "https://repo1.maven.org/maven2/$rel" ||
       curl -fsSL --retry 3 --retry-delay 5 -o "$f" "https://maven-central.storage-download.googleapis.com/maven2/$rel" ||
       curl -fsSL --retry 4 --retry-delay 5 -o "$f" "https://plugins.gradle.org/m2/$rel" ;;
  esac || die "download of $a $v failed"
  echo "$sum  $f" | sha256sum -c --quiet || die "$a-$v.jar differs from the pinned one"
done < "$A/systemui/smali.deps"
python3 -I "$A/systemui/build_systemui.py" --apk "$W/apks/SystemUI.apk" --smali-tools "$W/dl/smali" \
  --key "$KEYS/platform.pk8" --cert "$KEYS/platform.x509.pem" --build-tools "$BT" --android-jar "$JAR" \
  --out "$W/SystemUI-aetheros.apk" || die "aetherOS SystemUI build failed"
rm -rf "$W/sysui-module" && mkdir -p "$W/sysui-module/system/system_ext/priv-app/SystemUI"
cp "$W/SystemUI-aetheros.apk" "$W/sysui-module/system/system_ext/priv-app/SystemUI/SystemUI.apk"
touch "$W/sysui-module/system/system_ext/priv-app/SystemUI/.replace"   # no stale oat/ next to it
cp "$A/systemui/module/post-fs-data.sh" "$A/systemui/module/service.sh" "$W/sysui-module/"
cat > "$W/sysui-module/module.prop" <<EOP
id=aetheros-systemui
name=aetherOS SystemUI
version=$BUILD_ID
versionCode=$BUILD_TS
author=aetherOS
description=SystemUI with aetherOS' changes (ColorOS-style brightness slider, bold lock screen clock in the font chosen in aetherSettings, long press on the lock screen opens aetherOS' editor). Turn it off here to go back to LineageOS' SystemUI.
aetherosFingerprint=$sysfp_new
EOP
(cd "$W/sysui-module" && rm -f "$W/z/aetheros/magisk/aetheros-systemui.zip" && zip -qr -X "$W/z/aetheros/magisk/aetheros-systemui.zip" .)
echo "aetherOS SystemUI module: $(stat -c %s "$W/z/aetheros/magisk/aetheros-systemui.zip") bytes"

step "aetherOS Lawnchair motion (Magisk module)"
# Lawnchair's own icon launch animation (the app grows out of its icon, the home
# screen blurs behind it): one privileged permission and the per-app hidden API
# exemption, in a Magisk module that turns itself off on a crash loop or failed
# boots (aetheros/lawnchair). First: every framework method and field Lawnchair's
# launch code names must exist on this ROM (check_linkage.py, against the ROM's
# own framework.jar).
rm -rf "$W/lc-check" && mkdir -p "$W/lc-check"
SMALI_CP=$(ls "$W"/dl/smali/*.jar | tr '\n' ':')
for j in framework Lawnchair; do
  src=$W/framework.jar; [ $j = Lawnchair ] && src=$W/dl/Lawnchair.apk
  mkdir -p "$W/lc-check/$j" && (cd "$W/lc-check/$j" && unzip -q -o "$src" 'classes*.dex') || die "no dex in $src"
  for d in "$W/lc-check/$j"/classes*.dex; do
    java -cp "$SMALI_CP" com.android.tools.smali.baksmali.Main d -o "${d%.dex}" "$d" || die "baksmali $d"
  done
done
python3 -I "$A/lawnchair/check_linkage.py" --app "$W"/lc-check/Lawnchair/classes*/ \
  --framework "$W"/lc-check/framework/classes*/ \
  --only com/android/launcher3/QuickstepTransitionManager com/android/launcher3/LauncherAnimationRunner \
         com/android/launcher3/uioverrides/QuickstepLauncher app/lawnchair/LawnchairLauncher \
         com/android/systemui/animation app/lawnchair/compatlib/fifteen \
         com/android/launcher3/util/ActivityOptionsWrapper com/android/quickstep/RemoteAnimationTargets \
         com/android/launcher3/statehandlers/DepthController com/android/quickstep/util/BaseDepthController \
         com/android/quickstep/util/AnimUtils com/android/quickstep/util/MultiValueUpdateListener \
         com/android/quickstep/util/RectFSpringAnim com/android/quickstep/util/SurfaceTransaction \
         com/android/quickstep/util/TaskRestartedDuringLaunchListener \
         com/android/quickstep/util/ScalingWorkspaceRevealAnim com/android/quickstep/util/StaggeredWorkspaceAnim \
         com/android/quickstep/util/WorkspaceRevealAnim \
  || die "Lawnchair's launch code calls framework methods this ROM lacks: not enabling its animation"
python3 -I "$A/lawnchair/build_module.py" --lawnchair-apk "$W/dl/Lawnchair.apk" \
  --framework-res "$W/apks/framework-res.apk" --out "$W/lc-module" \
  --key "$KEYS/aetheros.pk8" --cert "$KEYS/aetheros.x509.pem" --build-tools "$BT" --android-jar "$JAR" \
  || die "Lawnchair module build failed"
cat > "$W/lc-module/module.prop" <<EOP
id=aetheros-lawnchair
name=aetherOS Lawnchair motion
version=$BUILD_ID
versionCode=$BUILD_TS
author=aetherOS
description=Lawnchair's own app launch animation: the app grows out of its icon while the home screen blurs. Turn it off here to go back to Android's plain animation.
aetherosFingerprint=$sysfp_new
EOP
(cd "$W/lc-module" && rm -f "$W/z/aetheros/magisk/aetheros-lawnchair.zip" && zip -qr -X "$W/z/aetheros/magisk/aetheros-lawnchair.zip" .)
rm -rf "$W/lc-check"
echo "aetherOS Lawnchair module: $(stat -c %s "$W/z/aetheros/magisk/aetheros-lawnchair.zip") bytes"

step "aetherOS liquid glass (Magisk module)"
# System-wide glass where a module can reach it: the framework's dialog and menu
# backgrounds, which every app drawing Android's own dialogs uses
# (aetheros/glass/build_module.py). The liquid glass shader of SystemUI and the
# apps is compiled with Skia first, if skia-python is installed.
if python3 -c "import skia" 2>/dev/null; then
  python3 -I "$A/systemui/check_agsl.py" || die "liquid glass shader does not compile"
else
  echo "warning: skia-python not installed: the liquid glass shader was not compiled here" >&2
fi
python3 -I "$A/glass/build_module.py" --framework-res "$W/apks/framework-res.apk" --out "$W/lg-module" \
  --key "$KEYS/aetheros.pk8" --cert "$KEYS/aetheros.x509.pem" --build-tools "$BT" --android-jar "$JAR" \
  || die "liquid glass module build failed"
cat > "$W/lg-module/module.prop" <<EOP
id=aetheros-liquidglass
name=aetherOS liquid glass
version=$BUILD_ID
versionCode=$BUILD_TS
author=aetherOS
description=Android's own dialogs and menus in glass (translucent, with a light rim), in every app that uses them. Turn it off here to go back to the plain ones.
aetherosFingerprint=$sysfp_new
EOP
(cd "$W/lg-module" && rm -f "$W/z/aetheros/magisk/aetheros-liquidglass.zip" && zip -qr -X "$W/z/aetheros/magisk/aetheros-liquidglass.zip" .)
echo "aetherOS liquid glass module: $(stat -c %s "$W/z/aetheros/magisk/aetheros-liquidglass.zip") bytes"
# Magisk's module installer in each module zip (META-INF, as Magisk's module
# template has it), so the Magisk app can also install them by hand.
mkdir -p "$W/modmeta/META-INF/com/google/android"
unzip -p "$W/dl/Magisk.apk" assets/module_installer.sh > "$W/modmeta/META-INF/com/google/android/update-binary"
echo "#MAGISK" > "$W/modmeta/META-INF/com/google/android/updater-script"
grep -q "install_module" "$W/modmeta/META-INF/com/google/android/update-binary" || die "Magisk's module_installer.sh has no install_module"
for m in aetheros-systemui aetheros-lawnchair aetheros-liquidglass; do
  (cd "$W/modmeta" && zip -qr -X "$W/z/aetheros/magisk/$m.zip" META-INF)
  unzip -l "$W/z/aetheros/magisk/$m.zip" | grep -q "META-INF/com/google/android/update-binary" || die "$m.zip has no installer"
done
MAGISK_ENTRIES=$(cd "$W/z" && for f in aetheros/magisk/*; do echo "+$f"; done)

step "product"
open_part product
debugfs -R "cat /etc/build.prop" "$W/product.img" > "$W/build.prop"
lineage=$(sed -n 's/^ro.lineage.version=//p' "$W/build.prop")
[ -n "$lineage" ] || die "ro.lineage.version is not in product/etc/build.prop"
# About phone shows ro.lineage.version under "aetherOS version". The LineageOS base
# is in docs and release notes, not on the phone. ro.lineage.build.version stays:
# the Updater compares it. Settings' legal entry opens ro.lineagelegal.url.
# Blur behind the shade, recents and dialogs (Android's cross-window blur, off in
# LineageOS for r8q); "expensive" turns it off in battery saver. product's build.prop
# loads last, so these win over any vendor value. aetherSettings can turn it off.
python3 -I "$A/tools/set_props.py" "$W/build.prop" \
  "ro.lineage.version=$VERSION $CODENAME ($BUILD_ID)" \
  "ro.lineage.display.version=aetherOS-$VERSION-$CODENAME_ASCII-$BUILD_ID-$DEVICE" \
  "ro.lineagelegal.url=https://github.com/$REPO/blob/ccr-91b90d30-rh3imx/docs/AETHEROS.md#legal-and-privacy" \
  "+ro.init.shutdown_animation=true" \
  "+ro.surface_flinger.supports_background_blur=1" "+ro.sf.blurs_are_expensive=1" \
  "ro.build.date.utc=$BUILD_TS" "ro.build.date=$BUILD_DATE"
echo "based on LineageOS $lineage"
grep -E "^ro.lineage|^ro.init.shutdown|^ro.build.date" "$W/build.prop"
put product "$W/build.prop" /etc/build.prop
put product "$W/assets/bootanimation.zip" /media/bootanimation.zip
put product "$W/assets/bootanimation.zip" /media/bootanimation-dark.zip
# Played by init at power off / reboot when ro.init.shutdown_animation is true.
put product "$W/assets/shutdownanimation.zip" /media/shutdownanimation.zip
for o in "$W"/overlays/*.apk; do put product "$o" "/overlay/$(basename "$o")"; done
# System font: Inter. LineageOS' Google Sans Flex families and sans-serif, all in
# Inter (aetheros/fonts/gen_fonts.py). Android reads this file at every boot.
debugfs -R "cat /etc/fonts_customization.xml" "$W/product.img" > "$W/fonts_customization-lineage.xml" 2>/dev/null
debugfs -R "ls /fonts" "$W/product.img" 2>/dev/null | grep -q GoogleSansFlex || die "product has no /fonts"
python3 -I "$A/fonts/gen_fonts.py" "$W/fonts_customization-lineage.xml" "$W/fonts_customization.xml"
put product "$W/fonts_customization.xml" /etc/fonts_customization.xml
for f in InterVariable.ttf InterVariable-Italic.ttf Fraunces.ttf Fraunces-Italic.ttf \
         Newsreader.ttf Newsreader-Italic.ttf Manrope.ttf Doto.ttf Outfit.ttf SpaceGrotesk.ttf; do put product "$A/fonts/$f" "/fonts/$f"; done
# The lock screen/AOD clock's own file (Inter until a clock font is chosen in
# aetherSettings: aetherOS' SystemUI module loads the chosen file itself, and a boot
# script bind-mounts it over this one for when the module is off).
put product "$A/fonts/InterVariable.ttf" /fonts/AetherClock.ttf
mkd product /app/Lawnchair
put product "$W/dl/Lawnchair.apk" /app/Lawnchair/Lawnchair.apk
# Lawnchair as the default home app on a new install (or after Format Data):
# The default home app: LineageOS' own launcher (Trebuchet, Launcher3QuickStep),
# which also runs recents and the gesture animations; Lawnchair stays installed
# as a choice. PackageManager reads etc/preferred-apps of every system partition
# for a new user, and at system ready passes the preferred home activity to
# RoleManager (PreferredActivityHelper.updateDefaultHomeNotLocked). Both
# launchers have the same HOME priority, so without this there is no default.
# A phone that already has a home app keeps it, except one still on Lawnchair
# from the builds that made it the default: aetheros-setup.sh moves that one
# back once.
st=$(debugfs -R "stat /etc/preferred-apps" "$W/product.img" 2>&1 || true)
if grep -q "File not found" <<< "$st"; then mkd product /etc/preferred-apps; fi
[ "$("$BT/aapt2" dump packagename "$W/apks/Launcher3QuickStep.apk")" = com.android.launcher3 ] \
  || die "Launcher3QuickStep is not com.android.launcher3"
"$BT/aapt2" dump xmltree --file AndroidManifest.xml "$W/apks/Launcher3QuickStep.apk" \
  | grep -q '"com.android.launcher3.uioverrides.QuickstepLauncher"' \
  || die "Trebuchet's home activity is not com.android.launcher3.uioverrides.QuickstepLauncher"
cat > "$W/preferred-home.xml" <<'XML'
<?xml version="1.0" encoding="utf-8"?>
<!-- aetherOS: LineageOS' own launcher is the default home app. -->
<preferred-activities>
    <item name="com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher" match="100000" always="true" set="1">
        <set name="com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher" />
        <filter>
            <action name="android.intent.action.MAIN" />
            <cat name="android.intent.category.HOME" />
            <cat name="android.intent.category.DEFAULT" />
        </filter>
    </item>
</preferred-activities>
XML
put product "$W/preferred-home.xml" /etc/preferred-apps/aetheros-home.xml
# Two system apps: the kernel manager, and aetherSettings (no launcher icon; its
# entry on the Settings home page, which Settings shows only for system apps).
for a in "$APK:dev.aether.kernelmanager" "$SETTINGS_APK:dev.aether.settings"; do
  pkg=$("$BT/aapt2" dump packagename "${a%%:*}")
  [ "$pkg" = "${a#*:}" ] || die "${a%%:*} is $pkg, not ${a#*:}"
done
mkd product /app/AetherKernelManager
put product "$APK" /app/AetherKernelManager/AetherKernelManager.apk
mkd product /app/AetherSettings
put product "$SETTINGS_APK" /app/AetherSettings/AetherSettings.apk
# aetherOS setup (aetheros/magisk/aetheros-setup.sh, run from the boot image at
# every boot with Magisk) installs these when the zip could not in recovery.
mkd product /etc/aetheros
mkd product /etc/aetheros/modules
echo "$BUILD_ID" > "$W/setup-build"
put product "$W/setup-build" /etc/aetheros/build
put product "$W/dl/Magisk.apk" /etc/aetheros/Magisk.apk
for m in aetheros-systemui aetheros-lawnchair aetheros-liquidglass; do
  put product "$W/z/aetheros/magisk/$m.zip" "/etc/aetheros/modules/$m.zip"
done
resign product
close_part product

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
# mkbootimg imports a module from its own folder, so no -I (pinned LineageOS code).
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

step "Recovery: LineageOS' own, with the aetherOS look, that also accepts the aetherOS release key"
# LineageOS' recovery only installs zips signed with LineageOS' keys without asking,
# so an update the Updater hands it fails. Its ramdisk's
# /system/etc/security/otacerts.zip gets the aetherOS certificate as well, and its
# logo and busy animation are aetherOS' (images only: its menu and texts are its own).
R=$W/recovery
mkdir -p "$R"
avbtool info_image --image "$W/z/recovery.img" > "$R/avb.txt"
rsize=$(awk '/^Image size:/{print $3; exit}' "$R/avb.txt")
rsalt=$(awk '/Salt:/{print $2; exit}' "$R/avb.txt")
mapfile -t rprops < <(sed -n "s/^ *Prop: \(.*\) -> '\(.*\)'$/\1:\2/p" "$R/avb.txt")
python3 -I "$W/mkbootimg/unpack_bootimg.py" --boot_img "$W/z/recovery.img" --out "$R/u" --format=mkbootimg -0 > "$R/args"
mapfile -d '' rargs < "$R/args"
lz4 -dc "$R/u/ramdisk" > "$R/ramdisk.cpio"
cpio -i --quiet --to-stdout system/etc/security/otacerts.zip < "$R/ramdisk.cpio" > "$R/otacerts-lineage.zip"
python3 -I "$A/tools/otacerts.py" "$R/otacerts-lineage.zip" "$KEYS/releasekey.x509.pem" "$R/otacerts.zip"
python3 -I "$A/tools/cpio_replace.py" "$R/ramdisk.cpio" system/etc/security/otacerts.zip "$R/otacerts.zip" "$R/ramdisk-aether.cpio"
# aetherOS look: the recovery's logo, fastbootd and busy animation (aetheros/recovery).
rm -rf "$R/res" "$R/art" && mkdir -p "$R/res" && (cd "$R/res" && cpio -i --quiet -d "res/images/*" < "$R/ramdisk.cpio")
python3 "$A/recovery/recovery_art.py" "$FONT" "$R/res/res/images" "$R/art" > "$R/art.list"
[ "$(wc -l < "$R/art.list")" -ge 13 ] || die "recovery art: too few images"
while read -r f; do
  python3 -I "$A/tools/cpio_replace.py" "$R/ramdisk-aether.cpio" "res/images/$f" "$R/art/$f" "$R/ramdisk-next.cpio"
  mv -f "$R/ramdisk-next.cpio" "$R/ramdisk-aether.cpio"
done < "$R/art.list"
lz4 -l -12 --favor-decSpeed -q -f "$R/ramdisk-aether.cpio" "$R/u/ramdisk"
(cd "$R" && python3 -E -s "$W/mkbootimg/mkbootimg.py" "${rargs[@]}" --output "$R/recovery.img")
avbtool add_hash_footer --image "$R/recovery.img" --partition_size "$rsize" --partition_name recovery \
  --algorithm NONE --salt "$rsalt" $(printf -- '--prop %s ' "${rprops[@]}")
# Read it back: same kernel, DTB, recovery DTBO and header; the ramdisk is ours.
python3 -I "$W/mkbootimg/unpack_bootimg.py" --boot_img "$R/recovery.img" --out "$R/v" --format=mkbootimg -0 > "$R/args2"
python3 -I "$W/mkbootimg/unpack_bootimg.py" --boot_img "$W/z/recovery.img" --out "$R/o" --format=mkbootimg -0 > /dev/null
for f in kernel dtb recovery_dtbo; do cmp -s "$R/v/$f" "$R/o/$f" || die "recovery.img: $f changed"; done
cmp -s <(lz4 -dc "$R/v/ramdisk") "$R/ramdisk-aether.cpio" || die "recovery.img: ramdisk does not read back"
[ "$(sed 's#/v/#/u/#g' "$R/args2" | tr '\0' '\n')" = "$(tr '\0' '\n' < "$R/args")" ] || die "recovery.img header changed"
[ "$(stat -c %s "$R/recovery.img")" = "$rsize" ] || die "recovery.img is not $rsize bytes"
cpio -i --quiet --to-stdout system/etc/security/otacerts.zip < <(lz4 -dc "$R/v/ramdisk") | cmp -s - "$R/otacerts.zip" \
  || die "recovery.img: otacerts.zip does not read back"
cpio -i --quiet --to-stdout res/images/logo_image.png < <(lz4 -dc "$R/v/ramdisk") | cmp -s - "$R/art/logo_image.png" \
  || die "recovery.img: logo_image.png does not read back"
# Same certificates as /system's: the zip this build makes verifies in both.
cmp -s <(unzip -p "$R/otacerts.zip" aetheros/releasekey.x509.pem) "$KEYS/releasekey.x509.pem" \
  || die "recovery otacerts: no aetherOS certificate"
cp "$R/recovery.img" "$W/z/recovery.img"
python3 -I "$A/tools/add_recovery.py" "$W/z/META-INF/com/google/android/updater-script"

step "Installer banner, metadata"
python3 -I "$A/tools/banner.py" "$W/z/META-INF/com/google/android/updater-script" "$VERSION" "$LOS_VER" "$LOS_DATE"
python3 -I "$A/tools/add_magisk.py" "$W/z/META-INF/com/google/android/updater-script" "$MAGISK_VER"
python3 -I "$A/tools/ota_metadata.py" set-timestamp "$W/z/META-INF/com/android/metadata" \
  "$W/z/META-INF/com/android/metadata.pb" "$BUILD_TS"

step "Zip"
NAME=aetherOS-$VERSION-$CODENAME_ASCII-$BUILD_ID-$DEVICE
Z=$OUT/$NAME.zip
changed="META-INF/com/android/metadata META-INF/com/android/metadata.pb
  META-INF/com/google/android/updater-script boot.img recovery.img
  system.new.dat.br system.transfer.list system_ext.new.dat.br system_ext.transfer.list
  product.new.dat.br product.transfer.list"
[ $DTBO_CHANGED = 1 ] && changed="$changed dtbo.img"
changed="$changed $MAGISK_ENTRIES"
python3 -I "$A/tools/assemble_zip.py" "$LOS_ZIP" "$W/z" "$W/unsigned.zip" $changed
python3 -I "$A/tools/sign_ota.py" "$W/unsigned.zip" "$KEYS/releasekey.pk8" "$KEYS/releasekey.x509.pem" "$Z"
rm "$W/unsigned.zip"
unzip -tq "$Z"
for f in $MAGISK_ENTRIES; do
  cmp -s <(unzip -p "$Z" "${f#+}") "$W/z/${f#+}" || die "$Z: ${f#+} does not read back"
done
# The check an installed aetherOS runs before installing (RecoverySystem.verifyPackage),
# against the otacerts.zip this build puts in /system.
java -Xmx3g --add-exports java.base/sun.security.pkcs=ALL-UNNAMED "$A/tools/VerifyPackage.java" \
  "$Z" "$W/otacerts.zip" > "$W/verify.log" 2>&1 || true
grep -q ": verified$" "$W/verify.log" || { cat "$W/verify.log"; die "the zip does not verify"; }
echo "$Z: verifies against the build's otacerts.zip"

# Feed entry for aetheros/ota/$DEVICE.json, in the format of LineageOS' API (what
# the Updater reads); aetheros/release.sh publishes it with the zip.
python3 -I "$A/tools/feed_entry.py" "$Z" "$BUILD_TS" "$LOS_VER" "$REPO" "aetheros-$VERSION-$BUILD_ID" \
  > "$OUT/$NAME.json"
(cd "$OUT" && sha256sum "$NAME.zip" > "$NAME.zip.sha256")
echo
echo "$Z"
cat "$Z.sha256"
