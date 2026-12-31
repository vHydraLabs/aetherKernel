#!/system/bin/sh
# aetherOS: installs the Magisk app once the phone has booted. Magisk accepts
# only an app installed in /data/app (native/src/core/package.rs,
# find_apk_path), so the aetherOS zip leaves the official APK in
# /data/adb/aetheros and this script (a Magisk service.d script) in
# /data/adb/service.d. It removes itself once the app is there.
APK=/data/adb/aetheros/Magisk.apk
until [ "$(getprop sys.boot_completed)" = 1 ]; do sleep 2; done
sleep 5
if pm path com.topjohnwu.magisk >/dev/null 2>&1 || { [ -f $APK ] && pm install -r $APK; }; then
  rm -f $APK "$0"
fi
