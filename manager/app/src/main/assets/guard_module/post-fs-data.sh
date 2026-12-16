#!/system/bin/sh
MODDIR=/data/adb/modules/youxiyc_guard
chmod 755 "$MODDIR/system/bin/"* "$MODDIR/guardctl" 2>/dev/null
[ -f "$MODDIR/guard.conf" ] || cp "$MODDIR/guard.conf.default" "$MODDIR/guard.conf" 2>/dev/null || true
