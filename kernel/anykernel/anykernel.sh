### AnyKernel3 Ramdisk Mod Script
## Aether Kernel 27.0 - Rio de Janeiro, for Samsung Galaxy S20 FE SM-G780G only
## One zip for every supported ROM family: kernels/<family>/ holds each
## kernel (xz); the one matching the installed ROM is flashed. app/ holds
## Aether Kernel Manager, installed after the kernel (package.sh).

## Output: the "panel" design, plain ASCII (TWRP's console has no colours and
## may lack box-drawing glyphs), 37 columns wide. kernel.string is empty and
## do.devicecheck is 0 so AnyKernel3 prints nothing of its own above the panel;
## the board check is done below, next to the stricter model check.

### AnyKernel setup
# global properties
properties() { '
kernel.string=
do.devicecheck=0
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
# Upper case: the pinned AnyKernel3 (package.sh) reads BLOCK, IS_SLOT_DEVICE...;
# the old lower-case names leave BLOCK empty ("Unable to determine partition").
BLOCK=boot;
IS_SLOT_DEVICE=0;
RAMDISK_COMPRESSION=auto;
PATCH_VBMETA_FLAG=auto;
NO_MAGISK_CHECK=1;
NO_BLOCK_DISPLAY=1;

# import functions/variables and setup patching - see for reference (DO NOT REMOVE)
. tools/ak3-core.sh;

## Panel helpers. ui_print stops at an empty argument, so rows are padded.
aether_open=0;
aether_border() { ui_print " +----------------------------------+"; }
aether_row() { ui_print "$(printf ' | %-33.33s|' "$1")"; }
aether_kv() { aether_row "$(printf '%-8s %s' "$1" "$2")"; aether_open=1; }
aether_progress() { echo "set_progress $1" >> /proc/self/fd/$OUTFD; }
aether_fail() {
  [ "$aether_open" = 1 ] && aether_border;
  ui_print " ";
  aether_border;
  aether_row "FAILED";
  echo "$1" | fold -s -w 33 | while IFS= read -r l; do aether_row "$l"; done;
  aether_row "Nothing was changed.";
  aether_border;
  exit 1;
}

ui_print " ";
aether_border;
aether_row " aetherKernel 27.0";
aether_row " Rio de Janeiro         SM-G780G";
aether_border;
aether_progress 0.05;

aether_have="$(ls kernels 2>/dev/null | tr '\n' ' ')";
[ -n "$aether_have" ] || aether_fail "This zip contains no kernel.";

## 1. The board and the exact model
## (SM-G781B/SM-G7810/SM-G781N share "r8q" but are not supported here).
aether_board="$(getprop ro.product.device)";
[ -z "$aether_board" ] && aether_board="$(getprop ro.build.product)";
case "$aether_board" in
  r8q|r8qxx|r8qxxx) ;;
  *) aether_fail "Unsupported device '$aether_board'. aetherKernel is for the Galaxy S20 FE (r8q).";;
esac;
aether_model="$(getprop ro.boot.em.model)";
[ -z "$aether_model" ] && aether_model="$(file_getprop /system_root/system/build.prop ro.product.system.model)";
[ -z "$aether_model" ] && aether_model="$(getprop ro.product.model)";
case "$aether_model" in
  SM-G780G) ;;
  *) aether_fail "Unsupported model '$aether_model'. aetherKernel 27.0 is for SM-G780G only.";;
esac;
aether_bl="$(getprop ro.boot.bootloader)";
case "$aether_bl" in
  G780G*) ;;
  *) aether_fail "Bootloader '$aether_bl' is not an SM-G780G firmware.";;
esac;
aether_kv Device "$aether_model ($aether_board)";

## 2. The installed ROM must be the family this kernel was built for.
## Read the ROM's own system build.prop (AnyKernel3 mounts it read-only).
aether_prop=;
for f in /system_root/system/build.prop /system/system/build.prop /system/build.prop; do
  [ -f "$f" ] && { aether_prop="$f"; break; };
done;
[ -n "$aether_prop" ] || aether_fail "Could not read the installed ROM's build.prop. Mount System in TWRP and try again.";
aether_sdk="$(file_getprop "$aether_prop" ro.build.version.sdk)";
aether_release="$(file_getprop "$aether_prop" ro.build.version.release)";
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
# One UI is stored as e.g. 50100 -> 5.1, 50101 -> 5.1.1.
aether_oneui_v=;
case "$aether_oneui" in
  *[!0-9]*|'') ;;
  *) aether_oneui_v="$((aether_oneui / 10000)).$((aether_oneui / 100 % 100))";
     [ $((aether_oneui % 100)) != 0 ] && aether_oneui_v="$aether_oneui_v.$((aether_oneui % 100))";;
esac;
if [ -n "$aether_unica" ]; then aether_romname="UN1CA $aether_unica";
elif [ -n "$aether_los" ]; then aether_romname="LineageOS ${aether_los%%-*}";
elif [ -n "$aether_oneui_v" ]; then aether_romname="One UI $aether_oneui_v";
elif [ -n "$aether_pda" ]; then aether_romname="One UI";
else aether_romname="SDK ${aether_sdk:-?}"; fi;
aether_kv ROM "$aether_romname";
[ -n "$aether_release" ] && aether_kv Android "$aether_release";
[ "$aether_rom" != unknown ] || aether_fail "This ROM is not supported (see docs/ROMS.md).";
[ -f "kernels/$aether_rom/Image.xz" ] \
  || aether_fail "ROM family '$aether_rom' detected, but this zip only has: $aether_have. Use the full zip.";
case "$aether_rom" in
  stock) aether_kv Kernel "4.19.113  (stock)"; aether_kv "GPU OC" "not available";;
  *) aether_kv Kernel "4.19.325-cip136-st20"; aether_kv "GPU OC" "720 MHz, off by default";;
esac;
aether_border;
aether_open=0;
case "$aether_rom" in
  stock)
    case "$aether_bl" in
      G780GXX?7*|G780GXX?8*|G780GXX?9*|G780GXX?A*|G780GXX?B*) ;;
      *) ui_print "  Note: this kernel is from firmware" "  G780GXXS7EWH8 (Android 13). Update" "  your firmware if anything misbehaves.";;
    esac;;
esac;
aether_progress 0.2;

## 3. Unpack this family's kernel (and DTB/DTBO) where AnyKernel3 expects them.
for f in Image dtb dtbo.img; do
  rm -f "$AKHOME/$f";
  [ -f "kernels/$aether_rom/$f.xz" ] || continue;
  unxz -c "kernels/$aether_rom/$f.xz" > "$AKHOME/$f" && [ -s "$AKHOME/$f" ] \
    || aether_fail "Could not unpack $f.";
done;
rm -rf "$AKHOME/kernels";
aether_progress 0.3;

## 4. Back up what will be replaced. No backup, no flash.
aether_dir=/sdcard/AetherKernel/backup;
[ -d /sdcard ] || aether_dir=/data/media/0/AetherKernel/backup;
aether_stamp="$(date +%Y%m%d-%H%M%S)";
mkdir -p "$aether_dir" || aether_fail "Could not create $aether_dir.";
aether_saved=;
for p in boot $( [ -f "$AKHOME/dtbo.img" ] && echo dtbo ); do
  aether_blk=;
  for d in /dev/block/by-name /dev/block/bootdevice/by-name; do
    [ -e "$d/$p" ] && { aether_blk="$d/$p"; break; };
  done;
  [ -n "$aether_blk" ] || aether_fail "$p partition not found.";
  dd if="$aether_blk" of="$aether_dir/$p-$aether_stamp.img" bs=1048576 2>/dev/null \
    && [ -s "$aether_dir/$p-$aether_stamp.img" ] \
    || aether_fail "Could not back up $p to $aether_dir.";
  aether_saved="${aether_saved:+$aether_saved, }$p";
done;
ui_print " ";
aether_border;
aether_row " OK  Backup   $aether_saved";
aether_progress 0.45;

## 5. Install. stock: only the kernel changes; the ramdisk (Magisk) and
## Samsung's DTB/DTBO stay. un1ca/los23/los24: the kernel, the DTB inside
## the boot image and the dtbo partition are replaced with the ones built
## from the same source; the ramdisk (and Magisk) stay.
split_boot;
# The un1ca/los kernels need their own DTB. AnyKernel3 only swaps a DTB the
# boot image already carries, so stop (before writing) if it has none.
if [ -f "$AKHOME/dtb" ] && [ ! -f "$SPLITIMG/dtb" ]; then
  aether_open=1;
  aether_fail "This boot image has no DTB section, so the matching DTB cannot be installed.";
fi;
flash_boot;
if [ -f "$AKHOME/dtb" ]; then aether_row " OK  Kernel   Image + DTB"; else aether_row " OK  Kernel   Image"; fi;
aether_progress 0.75;
if [ -f "$AKHOME/dtbo.img" ]; then
  flash_generic dtbo;
  aether_row " OK  dtbo";
fi;
aether_progress 0.85;

## 6. Aether Kernel Manager. Recovery cannot run the package installer, so:
## with Magisk (or any root that uses /data/adb/modules) the app is added as
## a module that places it in /system/app at boot; it is always copied to
## /sdcard/AetherKernel/ as well, to install by hand.
aether_note=;
if [ -f "$AKHOME/app/AetherKernelManager.apk" ]; then
  aether_apk="$AKHOME/app/AetherKernelManager.apk";
  aether_sd="$(dirname "$aether_dir")";
  cp -f "$aether_apk" "$aether_sd/AetherKernelManager.apk" 2>/dev/null;
  if [ -d /data/adb/modules ]; then
    aether_mod=/data/adb/modules/aether_manager;
    rm -rf "$aether_mod";
    mkdir -p "$aether_mod/system/app/AetherKernelManager";
    cp -f "$aether_apk" "$aether_mod/system/app/AetherKernelManager/AetherKernelManager.apk";
    printf '%s\n' "id=aether_manager" "name=Aether Kernel Manager" "version=27.0" "versionCode=2700" \
      "author=aetherKernel" "description=Installs Aether Kernel Manager (added by the aetherKernel zip)." \
      > "$aether_mod/module.prop";
    chown -R 0:0 "$aether_mod";
    find "$aether_mod" -type d -exec chmod 0755 {} +;
    find "$aether_mod" -type f -exec chmod 0644 {} +;
    chcon -R u:object_r:system_file:s0 "$aether_mod/system" 2>/dev/null;
    aether_row " OK  App      Magisk module";
  else
    aether_row " --  App      install by hand";
    aether_note=1;
  fi;
fi;
aether_border;
aether_progress 1;
ui_print "  Backups  $aether_dir";
if [ -n "$aether_note" ]; then
  ui_print "  No Magisk: install the app from" "  $aether_sd/AetherKernelManager.apk";
fi;
# The last command's status is the script's: AnyKernel3 aborts on non-zero.
true;
## end boot install
