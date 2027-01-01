#!/system/bin/sh
# aetherOS setup (see aetheros-setup.rc), once per aetherOS build:
#   post-fs-data    installs this build's Magisk modules (SystemUI, liquid
#                   glass) from /product/etc/aetheros/modules,
#                   unless the zip already did in recovery. After Format Data
#                   /data/adb does not exist yet, and an encrypted /data cannot
#                   be read, so in recovery it often cannot.
#   boot-completed  installs the Magisk app (/product/etc/aetheros/Magisk.apk)
#                   if it is not installed (an app removed by hand stays so
#                   until the next build). Once ever: Lawnchair, preinstalled
#                   and the default home app up to 20270101-1905, is gone
#                   from aetherOS: a phone still on it as home goes back to
#                   LineageOS' launcher, and the Lawnchair left in /data
#                   (its own updates) is uninstalled.
# A module turned off or removed in the Magisk app stays so until the next build.
# Log: /data/adb/aetheros/setup.log
SRC=/product/etc/aetheros
A=/data/adb/aetheros
build=$(cat $SRC/build 2>/dev/null)
[ -n "$build" ] || exit 0
log() { echo "$(date '+%F %T') $build: $*" >> $A/setup.log; }

case "$1" in
post-fs-data)
  if [ ! -d /data/adb ]; then
    mkdir -p /data/adb && chmod 700 /data/adb && chcon u:object_r:adb_data_file:s0 /data/adb
  fi
  mkdir -p $A /data/adb/modules
  # Lawnchair's launch animation module (up to 20270101-1905): Lawnchair is gone.
  [ -d /data/adb/modules/aetheros-lawnchair ] && rm -rf /data/adb/modules/aetheros-lawnchair \
    /data/adb/modules_update/aetheros-lawnchair && log "aetheros-lawnchair: removed (Lawnchair is no longer in aetherOS)"
  [ "$(cat $A/setup.build 2>/dev/null)" = "$build" ] && exit 0
  for z in $SRC/modules/*.zip; do
    [ -f "$z" ] || continue
    id=$(basename "$z" .zip)
    M=/data/adb/modules/$id
    if [ "$(sed -n 's/^version=//p' $M/module.prop 2>/dev/null)" = "$build" ]; then
      log "$id: already installed"
      continue
    fi
    rm -rf $M /data/adb/modules_update/$id
    if mkdir -p $M && unzip -o -q "$z" -d $M && rm -rf $M/META-INF && [ -f $M/module.prop ]; then
      chown -R 0:0 $M
      find $M -type d -exec chmod 755 {} +
      find $M -type f -exec chmod 644 {} +
      chmod 755 $M/*.sh
      chcon -R u:object_r:system_file:s0 $M
      log "$id: installed"
    else
      rm -rf $M
      log "$id: could not be installed"
    fi
  done
  echo "$build" > $A/setup.build
  ;;
boot-completed)
  sleep 5
  if [ ! -f $A/lawnchair.removed ]; then
    home=$(cmd role get-role-holders --user 0 android.app.role.HOME 2>/dev/null)
    if [ "$home" = app.lawnchair ] && pm path com.android.launcher3 >/dev/null 2>&1; then
      if cmd role add-role-holder --user 0 android.app.role.HOME com.android.launcher3 >/dev/null 2>&1; then
        log "home: Lawnchair -> LineageOS' launcher"
      else
        log "home: could not switch to LineageOS' launcher"
      fi
    fi
    if pm path app.lawnchair >/dev/null 2>&1; then
      if pm uninstall app.lawnchair >/dev/null 2>&1; then log "Lawnchair: uninstalled"
      else log "Lawnchair: could not be uninstalled"; fi
    fi
    touch $A/lawnchair.removed
  fi
  [ "$(cat $A/app.build 2>/dev/null)" = "$build" ] && exit 0
  if ! pm path com.topjohnwu.magisk >/dev/null 2>&1; then
    if pm install -r $SRC/Magisk.apk >/dev/null 2>&1; then log "Magisk app: installed"
    else log "Magisk app: could not be installed"; fi
  fi
  echo "$build" > $A/app.build
  ;;
esac
exit 0
