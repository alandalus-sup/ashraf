#!/usr/bin/env bash
set -euo pipefail
mkdir -p app/www
rsync -a --exclude '.git' --exclude 'app' --exclude '.github' --exclude 'README.md' --exclude 'native' ./ app/www/
cd app
npm install --no-audit --no-fund
npx cap add android
python3 - <<'PY'
import os, glob, shutil
pkg = 'com.alandalus.ashraf'
base = 'android/app/src/main/java/' + pkg.replace('.', '/')
dst = base + '/player'
os.makedirs(dst, exist_ok=True)
for f in ('AudioPlayerService.java', 'AudioPlayerPlugin.java', 'DownloaderPlugin.java'):
    shutil.copy(os.path.join('..', 'native', 'android', f), os.path.join(dst, f))
java = os.path.join(base, 'MainActivity.java')
kt = os.path.join(base, 'MainActivity.kt')
if os.path.exists(java):
    shutil.copy(os.path.join('..', 'native', 'android', 'MainActivity.java'), java)
elif os.path.exists(kt):
    shutil.copy(os.path.join('..', 'native', 'android', 'MainActivity.kt'), kt)
mp = 'android/app/src/main/AndroidManifest.xml'
m = open(mp).read()
wanted = ['ACCESS_FINE_LOCATION','ACCESS_COARSE_LOCATION','INTERNET','VIBRATE','WAKE_LOCK',
          'FOREGROUND_SERVICE','FOREGROUND_SERVICE_MEDIA_PLAYBACK','POST_NOTIFICATIONS']
add = ''.join('    <uses-permission android:name="android.permission.%s" />\n' % n for n in wanted if n not in m)
if add:
    m = m.replace('<application', add + '    <application', 1)
    open(mp, 'w').write(m)
if 'AudioPlayerService' not in m:
    svc = '    <service android:name="' + pkg + '.player.AudioPlayerService" android:exported="false" android:foregroundServiceType="mediaPlayback" />\n    </application>'
    m = m.replace('</application>', svc, 1)
    open(mp, 'w').write(m)
tdir = 'android/app/src/androidTest/java/' + pkg.replace('.', '/')
os.makedirs(tdir, exist_ok=True)
for tf in ('DownloadVerifyTest.java', 'PluginBridgeTest.java', 'DownloadUiTest.java', 'NotificationScreenshotTest.java', 'AdhanResumeTest.java', 'SweepTest.java', 'DownloadsGroupingTest.java', 'DownloadProgressTest.java', 'AutoMediaTest.java', 'LocalFilePlaybackTest.java', 'ReciterPageScreenshotTest.java', 'PageShotsTest.java', 'BackgroundAudioTest.java', 'DownloadMarkTest.java', 'DownloadedPlayTest.java', 'DownloadsOrderTest.java', 'AdhanSectionTest.java', 'PlaybackStateTruthTest.java', 'NetworkPlaybackTest.java'):
    shutil.copy(os.path.join('..', 'native', 'androidTest', tf), os.path.join(tdir, tf))
for junk in glob.glob('android/app/src/androidTest/java/**/ExampleInstrumentedTest.java', recursive=True):
    os.remove(junk)
    print('removed template test ' + junk)
bg = 'android/app/build.gradle'
g = open(bg).read()
if 'androidx.media:media' not in g:
    g += '\ndependencies {\n    implementation "androidx.car.app:app:1.7.0"\n    implementation "androidx.car.app:app-projected:1.7.0"\n    implementation "androidx.media3:media3-exoplayer:1.4.1"\n    implementation "androidx.media:media:1.7.0"\n    androidTestImplementation "androidx.test.ext:junit:1.1.5"\n    androidTestImplementation "androidx.test:runner:1.5.2"\n    androidTestImplementation "androidx.test:rules:1.5.0"\n    androidTestImplementation "androidx.test:core:1.5.0"\n}\n'
else:
    g += '\ndependencies {\n    implementation "androidx.car.app:app:1.7.0"\n    implementation "androidx.car.app:app-projected:1.7.0"\n    implementation "androidx.media3:media3-exoplayer:1.4.1"\n    androidTestImplementation "androidx.test.ext:junit:1.1.5"\n    androidTestImplementation "androidx.test:runner:1.5.2"\n    androidTestImplementation "androidx.test:rules:1.5.0"\n    androidTestImplementation "androidx.test:core:1.5.0"\n}\n'
if 'AndroidJUnitRunner' not in g:
    g = g.replace('defaultConfig {', 'defaultConfig {\n        testInstrumentationRunner "androidx.test.runner.AndroidJUnitRunner"', 1)
open(bg, 'w').write(g)
print('verify setup done')
PY
python3 ../native/auto-setup.py
