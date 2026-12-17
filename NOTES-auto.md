# Android Auto work - state (14 Dec 2026 14:35 +03)

Branch `auto`, commit 25223d4 pushed to alandalus-sup/ashraf (not merged to main).
CI run: 49276991675 (workflow_dispatch on ref auto). Check with:
  TOK=$(cat /tmp/ghtok.txt); curl -s -H "Authorization: token $TOK" https://api.github.com/repos/alandalus-sup/ashraf/actions/runs/49276991675/jobs | jq -r '.jobs[]|"\(.name)=\(.status)/\(.conclusion)"'
Logs: curl -sL -H "Authorization: token $TOK" https://api.github.com/repos/alandalus-sup/ashraf/actions/runs/49276991675/logs -o /tmp/logs.zip

Token: /tmp/ghtok.txt (classic PAT "ashraf-auto", repo+workflow, created 14:34 +03, default 30-day expiry).
MUST delete at the end (Settings > Developer settings > Tokens) and verify 401.

New files:
 native/android/AshrafCatalog.java      browse tree from public/data/{reciters,surahs,radio}.json
 native/android/AshrafArtProvider.java  content://com.alandalus.ashraf.art/reciter/<id> + /portrait
 native/android/AudioPlayerService.java rewritten: MediaBrowserServiceCompat + MediaSessionCompat, auto queue for next/prev, artwork URIs, position/duration in PlaybackState
 native/auto-setup.py                   copies files, writes res/xml/automotive_app_desc.xml, patches manifest (exported service + browse intent filter + provider + car meta-data)
 native/androidTest/AutoMediaTest.java  3 tests: car declarations, browse tree + artwork decode, play/pause/next through MediaController
 .github/workflows/android.yml          step "Android Auto media module" in build job
 native/verify-download-setup.sh        calls auto-setup.py + copies AutoMediaTest.java

Open: DHU visual test needs the real Android Auto app (emulator image has an unupdatable stub) and
accepting Android Auto's on-screen terms; alternative is testing on Mohamed's own phone/car.

## 1.9.2-auto (17 Dec 2026)
- Downloads lists read in their natural order: surahs in mushaf order inside each reciter,
  Bukhari by book number, Seerah by episode number (js/home.js: dlNum(), GROUP_ORDER, reciterRank()).
- Adhan section rebuilt in the app's card-and-rows design: muezzin card, picker (#adhanPick,
  #adhanRows), choice saved in store as adhanIdx and shared with the settings sheet (#adhanSel).
- Downloads playlist keeps playing in list order to the end (next(true) walks the rendered list).
- Tests: native/androidTest/DownloadsOrderTest.java, native/androidTest/AdhanSectionTest.java.
