#!/system/bin/sh
# aetherOS SystemUI (Magisk module): guard, part 2. After boot, SystemUI is
# watched for two minutes. If it restarts three times or more (a crash loop),
# the module turns itself off and the phone restarts with LineageOS' SystemUI.
# Otherwise the boot counter of post-fs-data.sh goes back to 0.
MODDIR=${0%/*}
LOG=/data/adb/aetheros/systemui-guard.log
until [ "$(getprop sys.boot_completed)" = 1 ]; do sleep 2; done
last=""
restarts=0
i=0
while [ $i -lt 60 ]; do
  p=$(pidof com.android.systemui)
  if [ -n "$p" ]; then
    [ -n "$last" ] && [ "$p" != "$last" ] && restarts=$((restarts + 1))
    last=$p
  fi
  # Act at once on a crash loop, before Android's own rescue steps (RescueParty).
  [ $restarts -ge 3 ] && break
  sleep 2
  i=$((i + 1))
done
if [ $restarts -ge 3 ] || [ -z "$last" ]; then
  touch "$MODDIR/disable"
  echo 0 > "$MODDIR/boots"
  echo "$(date) SystemUI restarted $restarts times (pid: ${last:-none}): turned off, restarting" >> $LOG
  sleep 1
  reboot
fi
echo 0 > "$MODDIR/boots"
