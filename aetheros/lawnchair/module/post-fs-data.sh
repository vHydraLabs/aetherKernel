#!/system/bin/sh
# aetherOS Lawnchair motion (Magisk module): guard, part 1 (post-fs-data, before
# PackageManager reads the apps). The module turns itself off (Magisk's
# "disable" flag, as its switch in the Magisk app does) when:
#   - the system is not the one it was built for (another aetherOS build), or
#   - three boots in a row did not complete (see service.sh). A Lawnchair update
#     that asks for a new privileged permission would stop the boot (Android
#     enforces the privileged permission list); this undoes it.
MODDIR=${0%/*}
LOG=/data/adb/aetheros/lawnchair-guard.log
mkdir -p /data/adb/aetheros
want=$(sed -n 's/^aetherosFingerprint=//p' "$MODDIR/module.prop")
if [ "$(getprop ro.system.build.fingerprint)" != "$want" ]; then
  touch "$MODDIR/disable"
  echo "$(date) built for another system ($want): turned off" >> $LOG
  exit 0
fi
n=$(cat "$MODDIR/boots" 2>/dev/null)
n=${n:-0}
if [ "$n" -ge 3 ]; then
  touch "$MODDIR/disable"
  echo 0 > "$MODDIR/boots"
  echo "$(date) $n boots did not complete: turned off" >> $LOG
  exit 0
fi
echo $((n + 1)) > "$MODDIR/boots"
