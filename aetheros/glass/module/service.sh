#!/system/bin/sh
# aetherOS liquid glass (Magisk module): guard, part 2. The boot completed: the
# boot counter of post-fs-data.sh goes back to 0.
MODDIR=${0%/*}
until [ "$(getprop sys.boot_completed)" = 1 ]; do sleep 2; done
echo 0 > "$MODDIR/boots"
