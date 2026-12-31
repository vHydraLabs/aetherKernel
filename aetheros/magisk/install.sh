#!/sbin/sh
# aetherOS: installs Magisk (root) at the end of the aetherOS zip.
#
# Run by the zip's updater-script, in recovery, with Magisk's own busybox:
#     busybox sh install.sh <dir>
# <dir> holds magisk.zip (the official Magisk APK, unmodified) and busybox (its
# lib/arm64-v8a/libbusybox.so). The steps are those of Magisk's own installer
# (META-INF/com/google/android/update-binary and updater-script in the APK),
# using its util_functions.sh and boot_patch.sh, except one: Magisk's addon.d
# script is not written to /system. /system keeps aetherOS' dm-verity hash
# tree untouched; the aetherOS zip installs Magisk again on every update.
# Magisk patches and flashes boot only once the patch has worked; on any
# failure it exits non-zero and leaves boot as the zip flashed it.

D=$1
[ -f "$D/magisk.zip" ] && [ -f "$D/busybox" ] || { echo "aetherOS Magisk: missing files in $D"; exit 1; }

umask 022
TMPDIR=/dev/tmp
rm -rf $TMPDIR
mkdir -p $TMPDIR
export BBBIN=$TMPDIR/busybox
cp -f "$D/busybox" $BBBIN && chmod 755 $BBBIN || exit 1
export INSTALLER=$TMPDIR/install
$BBBIN mkdir -p $INSTALLER
$BBBIN unzip -o "$D/magisk.zip" "assets/*" "lib/*" -x "lib/*/libbusybox.so" -d $INSTALLER >&2 || exit 1
export ASH_STANDALONE=1
export D
exec $BBBIN sh "$D/flash.sh"
