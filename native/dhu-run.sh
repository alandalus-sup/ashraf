#!/usr/bin/env bash
# Best-effort Desktop Head Unit run on the CI emulator.
#
# The google_apis image ships the full Android Auto app (AndroidAutoFullPrebuilt),
# so projection is possible. This script walks Android Auto's own screens to turn on
# developer mode and the head unit server, then runs the DHU headless and screenshots
# the car screen. It never fails the build: everything it learns goes into $OUT.
set -uo pipefail

APK="${1:-}"
OUT="${2:-/tmp/dhu}"
mkdir -p "$OUT"

say() { echo "[dhu] $*"; }
shot() { adb exec-out screencap -p > "$OUT/shot-$1.png" 2>/dev/null && say "screenshot $1"; }
dump() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb pull /sdcard/ui.xml "$OUT/ui-$1.xml" >/dev/null 2>&1
}
texts() {
  python3 - "$OUT/ui-$1.xml" <<'PY2'
import re, sys
try:
    t = open(sys.argv[1], encoding='utf-8', errors='replace').read()
except Exception as e:
    print('no dump'); raise SystemExit
vals = [x for x in re.findall(r'(?:text|content-desc)="([^"]+)"', t) if x.strip()]
print(' | '.join(dict.fromkeys(vals))[:400])
PY2
}
tap() {
  local pat="$1" tag="$2" xy
  dump "before-$tag"
  xy=$(python3 native/tap-text.py "$OUT/ui-before-$tag.xml" "$pat" 2>/dev/null) || {
    say "no node for /$pat/ (screen: $(texts "before-$tag"))"; return 1;
  }
  say "tap /$pat/ at $xy"
  adb shell input tap $xy
  sleep 3
}

AA=com.google.android.projection.gearhead

adb shell pm list packages | grep -qi "$AA" || {
  say "NO_GEARHEAD: this system image has no Android Auto package"
  adb shell pm list packages | sort > "$OUT/packages.txt"
  exit 0
}
adb shell dumpsys package "$AA" | grep -E 'versionName|codePath' | head -4 | tee "$OUT/aa-version.txt"

if [ -n "$APK" ] && [ -f "$APK" ]; then
  adb install -r "$APK" && say "app installed"
fi

adb shell settings put global development_settings_enabled 1 || true
adb shell locksettings set-disabled true || true
adb shell svc power stayon true || true
adb shell input keyevent KEYCODE_WAKEUP || true
adb shell wm dismiss-keyguard || true
adb shell cmd notification allow_listener \
  "$AA/com.google.android.gearhead.notifications.SharedNotificationListenerManager\$ListenerService" \
  >/dev/null 2>&1 && say "notification listener granted"

launch_aa() {
  adb shell monkey -p "$AA" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  sleep 10
}

launch_aa
dump launch
shot 01-launch
say "first screen: $(texts launch)"

# Android Auto's first-run screen asks the driver to accept its Terms of Service.
# Tapping it accepts Google's terms, so it only happens when the user has agreed.
if [ "${DHU_ACCEPT_TERMS:-0}" = "1" ]; then
  tap '^(GET STARTED|Get started|البدء|ابدأ)$' 'terms' || true
  sleep 5
  shot 02-after-terms
  launch_aa
  dump after-terms
  shot 03-relaunched
  say "after terms screen: $(texts after-terms)"
else
  say "skipping Android Auto's terms screen: DHU_ACCEPT_TERMS is not set"
  exit 0
fi

# reach the settings screen: try the settings activities first, then the drawer
reached=1
for act in "$AA/.companion.settings.DefaultSettingsActivity" \
           "$AA/.settings.SettingsActivity" \
           "$AA/.companion.settings.SettingsActivity"; do
  tag="act$(echo "$act" | md5sum | cut -c1-6)"
  adb shell am start -n "$act" >/dev/null 2>&1
  sleep 6
  dump "$tag"
  say "$act -> $(texts "$tag")"
  if texts "$tag" | grep -qiE 'version|إصدار|about'; then
    reached=0
    break
  fi
done
if [ "$reached" != "0" ]; then
  tap '^(More options|Open navigation drawer|Show navigation drawer|Menu)$' 'menu' || true
  shot 04-menu
  tap '^(Settings|الإعدادات)$' 'settings' || true
  shot 05-settings
fi

# developer mode: tap Version ten times, accept the dialog
for i in $(seq 1 12); do
  tap '^Version$|^الإصدار$' "version-$i" || break
done
shot 06-after-version-taps
tap '^(OK|Allow development settings\?|موافق|سماح)$' 'devmode-ok' || true
shot 07-devmode-accepted

# developer settings: unknown sources on, then start the head unit server
tap '^(Developer settings|إعدادات المطور)$' 'devsettings' || true
shot 08-developer-settings
tap '^(Unknown sources|مصادر غير معروفة)$' 'unknown-sources' || true
shot 09-unknown-sources
adb shell input keyevent KEYCODE_BACK
sleep 2
tap '^(Start head unit server|تشغيل خادم الوحدة الرئيسية)$' 'start-server' || true
sleep 5
shot 10-server-started

LISTEN=$(adb shell netstat -ltn 2>/dev/null | grep -c ':5277' || true)
say "port 5277 listeners: ${LISTEN:-0}"
adb shell netstat -ltn 2>/dev/null | head -20 > "$OUT/netstat.txt"

if [ "${LISTEN:-0}" = "0" ]; then
  say "head unit server is not listening; DHU cannot connect"
  exit 0
fi

adb emu redir add tcp:5277:5277 >/dev/null 2>&1 || adb forward tcp:5277 tcp:5277 || true
SDK_AUTO="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}/extras/google/auto"
ls "$SDK_AUTO" > "$OUT/dhu-files.txt" 2>&1
chmod +x "$SDK_AUTO/desktop-head-unit" 2>/dev/null || true
CONFIG="$SDK_AUTO/config/default_720p.ini"
[ -f "$CONFIG" ] || CONFIG=$(ls "$SDK_AUTO"/config/*.ini 2>/dev/null | head -1)

(
  cd "$SDK_AUTO" || exit 1
  {
    echo "sleep 25"
    echo "focus video"
    echo "sleep 5"
    echo "screenshot $OUT/dhu-01-launcher.png"
    echo "sleep 3"
    echo "screenshot $OUT/dhu-02.png"
    echo "quit"
  } | timeout 200 xvfb-run -a ./desktop-head-unit --headless -c "$CONFIG"
) > "$OUT/dhu-console.log" 2>&1
say "dhu exit: $?"
tail -30 "$OUT/dhu-console.log"
ls -l "$OUT" | head -40
exit 0
