### AnyKernel3 Ramdisk Mod Script
## Aether Kernel 27.0 - Rio de Janeiro, for Samsung Galaxy S20 FE SM-G780G only

### AnyKernel setup
# global properties
properties() { '
kernel.string=Aether Kernel 27.0 - Rio de Janeiro (SM-G780G)
do.devicecheck=1
do.modules=0
do.systemless=0
do.cleanup=1
do.cleanuponabort=1
device.name1=r8q
device.name2=r8qxx
device.name3=r8qxxx
device.name4=
device.name5=
supported.versions=
supported.patchlevels=
supported.vendorpatchlevels=
'; } # end properties

### AnyKernel install
## boot shell variables
block=boot;
is_slot_device=0;
ramdisk_compression=auto;
patch_vbmeta_flag=auto;
no_magisk_check=1;

# import functions/variables and setup patching - see for reference (DO NOT REMOVE)
. tools/ak3-core.sh;

## Aether safety checks: the exact model, not only the r8q board name
## (SM-G781B/SM-G7810/SM-G781N share "r8q" but are not supported here).
aether_model="$(getprop ro.boot.em.model)";
[ -z "$aether_model" ] && aether_model="$(file_getprop /system_root/system/build.prop ro.product.system.model)";
[ -z "$aether_model" ] && aether_model="$(getprop ro.product.model)";
case "$aether_model" in
  SM-G780G) ui_print " " "Model: $aether_model";;
  *) abort "Unsupported model '$aether_model'. Aether 27.0 is for SM-G780G only. Nothing was changed.";;
esac;

aether_bl="$(getprop ro.boot.bootloader)";
case "$aether_bl" in
  G780G*) ui_print "Bootloader: $aether_bl";;
  *) abort "Bootloader '$aether_bl' is not an SM-G780G firmware. Nothing was changed.";;
esac;
case "$aether_bl" in
  G780GXX?7*|G780GXX?8*|G780GXX?9*|G780GXX?A*|G780GXX?B*) ;;
  *) ui_print "WARNING: kernel source is from G780GXXS7EWH8 (One UI 5.1 / Android 13)." \
              "Your firmware is older; update to the latest Android 13 firmware first if anything misbehaves.";;
esac;

## Back up the current boot image before touching it. No backup, no flash.
aether_dir=/sdcard/AetherKernel/backup;
[ -d /sdcard ] || aether_dir=/data/media/0/AetherKernel/backup;
aether_bak="$aether_dir/boot-$(date +%Y%m%d-%H%M%S).img";
mkdir -p "$aether_dir" && dd if="$block" of="$aether_bak" bs=1048576 2>/dev/null && [ -s "$aether_bak" ] \
  || abort "Could not back up the boot partition to $aether_dir. Nothing was changed.";
ui_print "Backup: $aether_bak";

# boot install: replaces only the kernel; ramdisk (Magisk), DTB and DTBO stay stock
split_boot;
flash_boot;
## end boot install
