#!/system/bin/sh
# aetherOS Lawnchair motion (Magisk module): guard, part 2. Once the boot
# completes, the boot counter of post-fs-data.sh goes back to 0. Then Lawnchair's
# crashes are counted (Android's own crash records, dropbox data_app_crash):
#   - three within three minutes of boot (a crash loop): the module turns itself
#     off and the phone restarts without it;
#   - three later on: the module turns itself off from the next restart, and a
#     notification says so.
MODDIR=${0%/*}
LOG=/data/adb/aetheros/lawnchair-guard.log
until [ "$(getprop sys.boot_completed)" = 1 ]; do sleep 2; done
echo 0 > "$MODDIR/boots"
crashes() { dumpsys dropbox data_app_crash 2>/dev/null | grep -c "Process: app.lawnchair"; }
base=$(crashes)
t=0
while :; do
  if [ $t -lt 180 ]; then sleep 15; t=$((t + 15)); else sleep 120; fi
  [ -f "$MODDIR/disable" ] && exit 0      # turned off in the Magisk app
  n=$(( $(crashes) - base ))
  [ $n -ge 3 ] || continue
  touch "$MODDIR/disable"
  if [ $t -le 180 ]; then
    echo "$(date) Lawnchair crashed $n times after boot: turned off, restarting" >> $LOG
    sleep 1
    reboot
  fi
  echo "$(date) Lawnchair crashed $n times: turned off from the next restart" >> $LOG
  cmd notification post -S bigtext -t "aetherOS" aetheros-lawnchair \
    "Lawnchair se cerró varias veces. Su animación de apertura se apagó: reiniciá el teléfono." >/dev/null 2>&1
  exit 0
done
