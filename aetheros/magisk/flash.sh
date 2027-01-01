#!/sbin/sh
# aetherOS: second half of install.sh, run by Magisk's busybox in standalone
# mode: Magisk's updater-script steps without addon.d (see install.sh).

OUTFD=        # found by setup_flashable (the recovery's status pipe)
COMMONDIR=$INSTALLER/assets
[ -f $COMMONDIR/util_functions.sh ] || { echo "! Unable to extract Magisk"; exit 1; }
. $COMMONDIR/util_functions.sh

setup_flashable
print_title "Magisk $MAGISK_VER for aetherOS"

is_mounted /data || mount /data || is_mounted /cache || mount /cache
# aetherOS SystemUI (a Magisk module, see aetheros/systemui): the previous build's
# goes first, before anything here can stop, so it never runs on another system.
rm -rf /data/adb/modules/aetheros-systemui /data/adb/modules_update/aetheros-systemui 2>/dev/null
mount_partitions
check_data
get_flags
find_boot_image
[ -z $BOOTIMAGE ] && abort "! Unable to detect target image"
ui_print "- Target image: $BOOTIMAGE"

api_level_arch_detect
[ "$ABI" = "arm64-v8a" ] || abort "! Not an arm64 device: $ABI"
ui_print "- Device platform: $ABI"

BINDIR=$INSTALLER/lib/$ABI
cd $BINDIR
for file in lib*.so; do mv "$file" "${file:3:${#file}-6}"; done
cd /
cp -af $INSTALLER/lib/$ABI32/libmagisk.so $BINDIR/magisk32 2>/dev/null

ui_print "- Constructing environment"
rm -rf $MAGISKBIN 2>/dev/null
mkdir -p $MAGISKBIN 2>/dev/null
cp -af $BINDIR/. $COMMONDIR/. $BBBIN $MAGISKBIN
rm -f $MAGISKBIN/bootctl $MAGISKBIN/main.jar \
  $MAGISKBIN/module_installer.sh $MAGISKBIN/uninstaller.sh
chmod -R 755 $MAGISKBIN

install_magisk

# The Magisk app: installed at the first boot by a service.d script (see
# magisk-app.sh), as Magisk accepts only an app in /data/app.
if [ "$MAGISKBIN" = "/data/adb/magisk" ] && [ -f "$D/magisk-app.sh" ]; then
  mkdir -p /data/adb/aetheros /data/adb/service.d
  cp -f "$D/magisk.zip" /data/adb/aetheros/Magisk.apk
  cp -f "$D/magisk-app.sh" /data/adb/service.d/aetheros-magisk-app.sh
  chmod 644 /data/adb/aetheros/Magisk.apk
  chmod 755 /data/adb/service.d/aetheros-magisk-app.sh
  ui_print "- The Magisk app installs itself at the first boot"
else
  ui_print "- /data is not available here: install the Magisk app by hand"
fi

# aetherOS SystemUI, as a Magisk module: LineageOS' SystemUI with aetherOS' code
# changes. The Magisk app's module switch turns it off; it also turns itself off
# after a SystemUI crash loop (module/service.sh).
if [ "$MAGISKBIN" = "/data/adb/magisk" ] && [ -f "$D/aetheros-systemui.zip" ]; then
  M=/data/adb/modules/aetheros-systemui
  mkdir -p $M
  if $BBBIN unzip -o "$D/aetheros-systemui.zip" -d $M >&2; then
    set_perm_recursive $M 0 0 0755 0644
    chmod 755 $M/post-fs-data.sh $M/service.sh
    ui_print "- aetherOS SystemUI installed (Magisk module)"
  else
    rm -rf $M
    ui_print "- aetherOS SystemUI could not be installed: LineageOS' stays"
  fi
fi

recovery_cleanup
rm -rf $TMPDIR
ui_print "- Done"
exit 0
