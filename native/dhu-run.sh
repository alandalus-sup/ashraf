#!/usr/bin/env bash
# Best-effort Desktop Head Unit run on the CI emulator.
#
# Android Auto only projects with the real Android Auto app. The google_apis
# system image ships a stub signed with a different key, so this script probes
# for the app, tries to turn on developer mode and the head unit server, and
# screenshots whatever it can reach. It never fails the build: everything it
# learns goes into the artifact folder.
set -uo pipefail

APK="${1:-}"
OUT="${2:-/tmp/dhu}"
mkdir -p "$OUT"

say() { echo "[dhu] $*"; }
shot() {
  adb exec-out screencap -p > "$OUT/shot-$1.png" 2>/dev/null && say "screenshot $1"
}
dump() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb pull /sdcard/ui.xml "$OUT/ui-$1.xml" >/dev/null 2>&1
}
tap() {
  local pat="$1" xy
  dump "before-$2" || true
  xy=$(python3 native/tap-text.py "$OUT/ui-before-$2.xml" "$pat" 2>/dev/null) || {
    say "no node for /$pat/"; return 1;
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

# launch Android Auto itself and work through its own screens
launch_aa() {
  adb shell monkey -p "$AA" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  sleep 10
  dump launch
  shot 01-aa-launch
}
launch_aa
say "first screen: $(python3 - <<'PY2'
import re
try:
    t=open('/tmp/dhu/ui-launch.xml',encoding='utf-8',errors='replace').read()
    print(' | '.join([x for x in re.findall(r'text="([^"]+)"',t) if x.strip()][:8]))
except Exception as e:
    print('no dump', e)
PY2
)"

# Android Auto's first-run screen asks the driver to accept its Terms of Service.
# Tapping it accepts Google's terms on the user's behalf, so it only happens when
# the user has agreed (DHU_ACCEPT_TERMS=1).
if [ "${DHU_ACCEPT_TERMS:-0}" = "1" ]; then
  tap '^(GET STARTED|Get started|البدء|ابدأ)$' 'terms' || true
  sleep 4
  shot 01b-after-terms
else
  say "skipping Android Auto's terms screen: DHU_ACCEPT_TERMS is not set"
fi
tap '^(Continue|Accept|Got it|متابعة|موافق)$' 'onboarding' || true
tap '^(Settings|الإعدادات)$' 'settings' || true
tap '^(Open navigation drawer|Show navigation drawer|Navigate up)$' 'drawer' || true
tap '^(Settings|الإعدادات)$' 'settings-2' || true
shot 02-settings

# developer mode: tap Version ten times, accept the dialog
for i in $(seq 1 12); do
  tap '^Version$|^الإصدار$' "version-$i" || break
done
shot 03-after-version-taps
tap '^(OK|Allow development settings\?|موافق|سماح)$' 'devmode-ok' || true
shot 04-devmode-accepted

# developer settings: unknown sources on, then start the head unit server
tap '^(Developer settings|إعدادات المطور)$' 'devsettings' || true
shot 05-developer-settings
tap '^(Unknown sources|مصادر غير معروفة)$' 'unknown-sources' || true
shot 06-unknown-sources
adb shell input keyevent KEYCODE_BACK
sleep 2
tap '^(Start head unit server|تشغيل خادم الوحدة الرئيسية)$' 'start-server' || true
sleep 5
shot 07-server-started

# tunnel the console port and run the DHU headless against it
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
    echo "sleep 2"
    echo "screenshot $OUT/dhu-02.png"
    echo "quit"
  } | timeout 180 xvfb-run -a ./desktop-head-unit --headless -c "$CONFIG"
) > "$OUT/dhu-console.log" 2>&1
say "dhu exit: $?"
tail -40 "$OUT/dhu-console.log"
ls -l "$OUT" | head -30
exit 0
