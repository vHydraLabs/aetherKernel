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
# aetherOS' Magisk modules (SystemUI, see aetheros/systemui; Lawnchair motion, see
# aetheros/lawnchair; liquid glass, see aetheros/glass): the previous build's go first, before anything here can
# stop, so they never run on another system.
for m in aetheros-systemui aetheros-lawnchair aetheros-liquidglass; do
  rm -rf /data/adb/modules/$m /data/adb/modules_update/$m 2>/dev/null
done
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

# aetherOS' Magisk modules: SystemUI with aetherOS' code changes, and Lawnchair's
# icon launch animation. The Magisk app's module switch turns each off; each also
# turns itself off after a crash loop or failed boots (its module/service.sh).
install_module() {  # id, name, what stays without it
  local M=/data/adb/modules/$1
  [ "$MAGISKBIN" = "/data/adb/magisk" ] && [ -f "$D/$1.zip" ] || return 0
  mkdir -p $M
  if $BBBIN unzip -o "$D/$1.zip" -d $M >&2; then
    set_perm_recursive $M 0 0 0755 0644
    chmod 755 $M/post-fs-data.sh $M/service.sh
    ui_print "- $2 installed (Magisk module)"
  else
    rm -rf $M
    ui_print "- $2 could not be installed: $3"
  fi
}
install_module aetheros-systemui "aetherOS SystemUI" "LineageOS' SystemUI stays"
install_module aetheros-lawnchair "aetherOS Lawnchair motion" "Lawnchair stays as it is"
install_module aetheros-liquidglass "aetherOS liquid glass" "dialogs and menus stay as they are"

recovery_cleanup
rm -rf $TMPDIR
ui_print "- Done"
exit 0
