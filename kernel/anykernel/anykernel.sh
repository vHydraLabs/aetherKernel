### AnyKernel3 Ramdisk Mod Script
## Aether Kernel 27.0 - Rio de Janeiro, for Samsung Galaxy S20 FE SM-G780G only
## Build target: @TARGET@ (build.sh replaces this marker)

### AnyKernel setup
# global properties
properties() { '
kernel.string=Aether Kernel 27.0 - Rio de Janeiro (SM-G780G, @TARGET@)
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

aether_target="@TARGET@";

## 1. The exact model, not only the r8q board name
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

## 2. The installed ROM must be the family this kernel was built for.
## Read the ROM's own system build.prop (AnyKernel3 mounts it read-only).
aether_prop=;
for f in /system_root/system/build.prop /system/system/build.prop /system/build.prop; do
  [ -f "$f" ] && { aether_prop="$f"; break; };
done;
[ -n "$aether_prop" ] || abort "Could not read the installed ROM's build.prop, so the ROM cannot be identified. Nothing was changed.";
aether_sdk="$(file_getprop "$aether_prop" ro.build.version.sdk)";
aether_oneui="$(file_getprop "$aether_prop" ro.build.version.oneui)";
aether_pda="$(file_getprop "$aether_prop" ro.build.PDA)";
aether_unica="$(file_getprop "$aether_prop" ro.unica.version)";
aether_los="$(file_getprop "$aether_prop" ro.lineage.version)";
aether_rom="unknown";
if [ -n "$aether_unica" ]; then
  [ "$aether_sdk" = 36 ] && aether_rom=un1ca;
elif [ -n "$aether_oneui" ] || [ -n "$aether_pda" ]; then
  [ "$aether_sdk" = 33 ] && aether_rom=stock;
else
  [ "$aether_sdk" = 36 ] && aether_rom=los23;
  [ "$aether_sdk" = 37 ] && aether_rom=los24;
fi;
ui_print "ROM: SDK ${aether_sdk:-?}${aether_oneui:+, One UI $aether_oneui}${aether_pda:+, $aether_pda}${aether_unica:+, UN1CA $aether_unica}${aether_los:+, LineageOS $aether_los}";
case "$aether_rom" in
  "$aether_target") ui_print "ROM family: $aether_rom (matches this zip)";;
  unknown) abort "This ROM is not one Aether 27.0 supports (see docs/ROMS.md). Nothing was changed.";;
  *) abort "This ROM needs the Aether '$aether_rom' zip, not '$aether_target'. Nothing was changed.";;
esac;
case "$aether_target" in
  stock)
    case "$aether_bl" in
      G780GXX?7*|G780GXX?8*|G780GXX?9*|G780GXX?A*|G780GXX?B*) ;;
      *) ui_print "WARNING: kernel source is from G780GXXS7EWH8 (One UI 5.1 / Android 13)." \
                  "Your firmware is older; update to the latest Android 13 firmware first if anything misbehaves.";;
    esac;;
esac;

## 3. Back up what will be replaced. No backup, no flash.
aether_dir=/sdcard/AetherKernel/backup;
[ -d /sdcard ] || aether_dir=/data/media/0/AetherKernel/backup;
aether_stamp="$(date +%Y%m%d-%H%M%S)";
mkdir -p "$aether_dir" || abort "Could not create $aether_dir. Nothing was changed.";
for p in boot $( [ -f "$AKHOME/dtbo.img" ] && echo dtbo ); do
  aether_blk=;
  for d in /dev/block/by-name /dev/block/bootdevice/by-name; do
    [ -e "$d/$p" ] && { aether_blk="$d/$p"; break; };
  done;
  [ -n "$aether_blk" ] || abort "$p partition not found. Nothing was changed.";
  dd if="$aether_blk" of="$aether_dir/$p-$aether_stamp.img" bs=1048576 2>/dev/null \
    && [ -s "$aether_dir/$p-$aether_stamp.img" ] \
    || abort "Could not back up $p to $aether_dir. Nothing was changed.";
  ui_print "Backup: $aether_dir/$p-$aether_stamp.img";
done;

## 4. Install. stock: only the kernel changes; the ramdisk (Magisk) and
## Samsung's DTB/DTBO stay. un1ca/los23/los24: the kernel, the DTB inside
## the boot image and the dtbo partition are replaced with the ones built
## from the same source; the ramdisk (and Magisk) stay.
split_boot;
flash_boot;
if [ -f "$AKHOME/dtbo.img" ]; then flash_generic dtbo; fi;
## end boot install
