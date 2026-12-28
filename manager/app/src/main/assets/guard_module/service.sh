#!/system/bin/sh
MODDIR=/data/adb/modules/youxiyc_guard
CONF="$MODDIR/guard.conf"
chmod 755 "$MODDIR/system/bin/"* "$MODDIR/guardctl" 2>/dev/null
[ -f "$CONF" ] || cp "$MODDIR/guard.conf.default" "$CONF" 2>/dev/null || true
if [ -f "$CONF" ]; then
  . "$CONF"
  if [ "${anti:-1}" = "1" ] && [ "${kernel_guard:-1}" = "1" ]; then
    K=/data/adb/ksu/bin/ksud
    [ -x "$K" ] || K=/data/adb/ksud
    [ -x "$K" ] && { "$K" feature set block_guard 1 >/dev/null 2>&1; "$K" feature save >/dev/null 2>&1; }
  fi
fi
