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
# the emulator screen is small, so every gesture is computed from its real size
SCREEN=$(adb shell wm size 2>/dev/null | tr -d '\r' | awk -F': ' '{print $2}' | tail -1)
SW=${SCREEN%x*}; SH=${SCREEN#*x}
case "$SW" in ''|*[!0-9]*) SW=320;; esac
case "$SH" in ''|*[!0-9]*) SH=640;; esac
say "screen ${SW}x${SH}"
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

# Android Auto settings: open it directly, then scroll down to the Version row
adb shell am start -n "$AA/.companion.settings.DefaultSettingsActivity" >/dev/null 2>&1
sleep 6
dump settings-open
say "settings screen: $(texts settings-open)"
shot 04-settings-open

found=1
for i in $(seq 1 8); do
  if texts settings-open | grep -qiE 'version|إصدار'; then found=0; break; fi
  adb shell input swipe $((SW/2)) $((SH*85/100)) $((SW/2)) $((SH*25/100)) 500
  sleep 2
  dump settings-open
  say "scroll $i: $(texts settings-open | tail -c 220)"
done
shot 05-settings-bottom
if [ "$found" != "0" ]; then
  say "no Version row on the settings list; trying the About row"
  tap '^About$' 'about' || true
  sleep 3
  dump about
  say "about screen: $(texts about)"
  shot 05b-about
  if texts about | grep -qiE 'version|إصدار'; then found=0; fi
fi
if [ "$found" != "0" ]; then
  say "never found the Version row; giving up on developer mode"
  exit 0
fi

# developer mode: tap Version ten times, accept the dialog
for i in $(seq 1 12); do
  tap '^Version$|^الإصدار$' "version-$i" || break
done
shot 06-after-version-taps
tap '^(OK|Allow development settings\?|موافق|سماح)$' 'devmode-ok' || true
shot 07-devmode-accepted

# developer settings: unknown sources on, then start the head unit server
tap '^(More options|More)$' 'menu-dev' || true
shot 08-menu-dev
tap '^(Developer settings|إعدادات المطور)$' 'devsettings' || true
shot 09-developer-settings
tap '^(Unknown sources|مصادر غير معروفة)$' 'unknown-sources' || true
shot 10-unknown-sources
adb shell input keyevent KEYCODE_BACK
sleep 2
tap '^(More options|More)$' 'menu-server' || true
shot 11-menu-server
tap '^(Start head unit server|تشغيل خادم الوحدة الرئيسية)$' 'start-server' || true
sleep 5
shot 12-server-started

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
