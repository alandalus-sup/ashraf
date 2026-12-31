#!/usr/bin/env python3
"""Installs the Android Auto media pieces into the generated Android project.

Run from app/ (the same working directory as the other setup steps), after the
native background audio module has been copied in.
"""
import os
import shutil
import sys
import xml.etree.ElementTree as ET

PKG = 'com.alandalus.ashraf'
ART_AUTHORITY = 'com.alandalus.ashraf.art'
ANDROID = 'http://schemas.android.com/apk/res/android'


def a(name):
    return '{%s}%s' % (ANDROID, name)


def install_sources():
    base = 'android/app/src/main/java/' + PKG.replace('.', '/')
    player = os.path.join(base, 'player')
    os.makedirs(player, exist_ok=True)
    # Classic MediaBrowserService media app ONLY -- this IS the proper
    # Android Auto media architecture (host-drawn browse + full-screen
    # playback while driving). Do NOT re-add Car App Library templates:
    # Google's testing guidance says the Android Auto "Unknown sources"
    # developer toggle covers media/messaging/parked apps but does NOT
    # apply to Car App Library apps, which on a real car require install
    # from a trusted source (Google Play). This APK is sideloaded, so the
    # template path made the host treat it as parked-only: "not available
    # while driving / unlock the phone to open / Ashraf is opened", then
    # disconnect. No code change can bypass that distribution gate; the
    # classic media path + Unknown sources ON is the supported route.
    for f in ('AshrafCatalog.java', 'AshrafArtProvider.java', 'AdhanAlarm.java'):
        shutil.copy(os.path.join('..', 'native', 'android', f), os.path.join(player, f))
    return player


def write_automotive_desc():
    res = 'android/app/src/main/res/xml'
    os.makedirs(res, exist_ok=True)
    with open(os.path.join(res, 'automotive_app_desc.xml'), 'w') as fh:
        fh.write('<?xml version="1.0" encoding="utf-8"?>\n'
                 '<automotiveApp>\n'
                 '    <uses name="media" />\n'
                 '</automotiveApp>\n')


def patch_manifest():
    mp = 'android/app/src/main/AndroidManifest.xml'
    ET.register_namespace('android', ANDROID)
    tree = ET.parse(mp)
    root = tree.getroot()
    app = root.find('application')
    if app is None:
        raise SystemExit('AndroidManifest.xml has no <application>')

    # media browser service the car binds to
    for svc in list(app.findall('service')):
        if svc.get(a('name')) == PKG + '.player.AudioPlayerService':
            app.remove(svc)
    svc = ET.SubElement(app, 'service')
    svc.set(a('name'), PKG + '.player.AudioPlayerService')
    svc.set(a('exported'), 'true')
    svc.set(a('enabled'), 'true')
    svc.set(a('label'), 'Ashraf')
    # No android:icon on the service: that attribute overrides the car
    # launcher icon, and ic_stat_ashraf is a monochrome notification
    # crescent. Leaving it off makes Android Auto use the application
    # launcher icon (Mohammed's photo), per Google's media manifest
    # guide. The monochrome icon is declared below as the attribution /
    # small icon, which is what it is for.
    svc.set(a('foregroundServiceType'), 'mediaPlayback')
    flt = ET.SubElement(svc, 'intent-filter')
    act = ET.SubElement(flt, 'action')
    act.set(a('name'), 'android.media.browse.MediaBrowserService')
    cat = ET.SubElement(flt, 'category')
    cat.set(a('name'), 'android.intent.category.DEFAULT')

    # artwork for the car screen
    for prov in list(app.findall('provider')):
        if prov.get(a('name')) == PKG + '.player.AshrafArtProvider':
            app.remove(prov)
    prov = ET.SubElement(app, 'provider')
    prov.set(a('name'), PKG + '.player.AshrafArtProvider')
    prov.set(a('authorities'), ART_AUTHORITY)
    prov.set(a('exported'), 'true')
    prov.set(a('grantUriPermissions'), 'true')

    # No CarAppService / template category: see install_sources note.
    # Strip any leftovers from older builds so the host picks classic media.
    for svc in list(app.findall('service')):
        if svc.get(a('name')) == PKG + '.player.AshrafCarAppService':
            app.remove(svc)
    for md in list(app.findall('meta-data')):
        if md.get(a('name')) == 'androidx.car.app.minCarApiLevel':
            app.remove(md)
    for perm in list(root.findall('uses-permission')):
        if perm.get(a('name')) == 'androidx.car.app.MEDIA_TEMPLATES':
            root.remove(perm)
    for feat in list(root.findall('uses-feature')):
        if feat.get(a('name')) == 'android.software.car.templates_host.media':
            root.remove(feat)
    # The car-app library AAR (added by the workflow) merges its own
    # components into the manifest even though we declare no CarAppService.
    # Remove them at merge time so the host only sees a classic media app.
    TOOLS = 'http://schemas.android.com/tools'
    ET.register_namespace('tools', TOOLS)
    for tag in ('service', 'activity', 'provider', 'receiver'):
        for el in list(app.findall(tag)):
            if (el.get(a('name')) or '').startswith('androidx.car.app.'):
                app.remove(el)
    # NOTE: androidx.car.app.connection.provider is NOT an application
    # provider -- in the app AAR it only appears inside <queries>. Adding a
    # <provider tools:node="remove"> marker for it (with no authorities)
    # fails lintVitalRelease, so assembleRelease broke while assembleDebug
    # passed. The <queries> entry is harmless; leave it.
    for tag, name in (
            ('service', 'androidx.car.app.CarAppMetadataHolderService'),
            ('activity', 'androidx.car.app.CarAppPermissionActivity'),
            ('receiver', 'androidx.car.app.notification.CarAppNotificationBroadcastReceiver')):
        el = ET.SubElement(app, tag)
        el.set(a('name'), name)
        el.set('{%s}node' % TOOLS, 'remove')
        # lintVitalRelease still inspects remove markers as if they were
        # real components: CarAppMetadataHolderService has no public
        # default constructor, so it failed Instantiatable (release only).
        # The marker only deletes the merged library component; suppress.
        el.set('{%s}ignore' % TOOLS, 'Instantiatable')

    # Voice / car search entry point on the main activity: Android Auto
    # media apps declare MEDIA_PLAY_FROM_SEARCH so the host routes
    # "play ..." to the media session instead of launching the phone UI.
    for act_el in app.findall('activity'):
        if act_el.get(a('name')) in (PKG + '.MainActivity', '.MainActivity'):
            has = False
            for flt in act_el.findall('intent-filter'):
                for act in flt.findall('action'):
                    if act.get(a('name')) == 'android.media.action.MEDIA_PLAY_FROM_SEARCH':
                        has = True
            if not has:
                flt = ET.SubElement(act_el, 'intent-filter')
                act = ET.SubElement(flt, 'action')
                act.set(a('name'), 'android.media.action.MEDIA_PLAY_FROM_SEARCH')
                cat = ET.SubElement(flt, 'category')
                cat.set(a('name'), 'android.intent.category.DEFAULT')

    # tell Android Auto this app has a media browse tree
    for md in list(app.findall('meta-data')):
        if md.get(a('name')) == 'com.google.android.gms.car.application':
            app.remove(md)
    md = ET.SubElement(app, 'meta-data')
    md.set(a('name'), 'com.google.android.gms.car.application')
    md.set(a('resource'), '@xml/automotive_app_desc')
    # Attribution icon: REQUIRED for classic media apps too. Google's
    # "Configure manifest files" media guide says the launcher icon and
    # the attribution icon are both required, and specifies exactly this
    # meta-data name (the androidx.car.app prefix is just a name; it does
    # not pull in or declare the Car App Library). Build 170 declared it
    # while the car-app AAR was still bundled, and build 172 removed the
    # AAR but also removed this -- so "attribution icon + no template
    # library" has never actually been tested on Mohammed's car.
    for md_name in ('androidx.car.app.TintableAttributionIcon',
                    'com.google.android.gms.car.notification.SmallIcon'):
        for old_md in list(app.findall('meta-data')):
            if old_md.get(a('name')) == md_name:
                app.remove(old_md)
        imd = ET.SubElement(app, 'meta-data')
        imd.set(a('name'), md_name)
        imd.set(a('resource'), '@drawable/ic_stat_ashraf')

    # Live radio: RadioJar https entry points redirect to a plain-http
    # tokenised stream host (*.radiojar.com). Android blocks cleartext by
    # default, which killed Cairo/Makkah radio inside the app (ExoPlayer
    # cleartext error, player stuck at 0:00). Allow cleartext ONLY for
    # radiojar.com subdomains; everything else stays https-only.
    xml_dir = 'android/app/src/main/res/xml'
    os.makedirs(xml_dir, exist_ok=True)
    with open(os.path.join(xml_dir, 'network_security_config.xml'), 'w') as fh:
        fh.write('<?xml version="1.0" encoding="utf-8"?>\n'
                 '<network-security-config>\n'
                 '  <base-config cleartextTrafficPermitted="false" />\n'
                 '  <domain-config cleartextTrafficPermitted="true">\n'
                 '    <domain includeSubdomains="true">radiojar.com</domain>\n'
                 '  </domain-config>\n'
                 '</network-security-config>\n')
    app.set(a('networkSecurityConfig'), '@xml/network_security_config')
    # NOTE: android:appCategory needs API 26 while minSdk is lower, and the
    # manifest merger fails the release build on it; the MEDIA category on
    # the car service above is what car hosts actually read.
    print('network security config installed (radiojar cleartext only)')

    # ---- reliable adhan (exact alarm-clock + foreground service) ----
    # USE_EXACT_ALARM is auto-granted on Android 13+ for alarm-style apps;
    # SCHEDULE_EXACT_ALARM alone is denied by default there, which made the
    # adhan inexact and deferred by Doze until the app was opened.
    for perm_name in ('android.permission.USE_EXACT_ALARM',
                      'android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS',
                      'android.permission.SCHEDULE_EXACT_ALARM',
                      'android.permission.RECEIVE_BOOT_COMPLETED',
                      'android.permission.POST_NOTIFICATIONS',
                      'android.permission.FOREGROUND_SERVICE',
                      'android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK',
                      'android.permission.FOREGROUND_SERVICE_DATA_SYNC',
                      'android.permission.WAKE_LOCK',
                      'android.permission.ACCESS_NETWORK_STATE',
                      'android.permission.USE_FULL_SCREEN_INTENT'):
        if not any(x.get(a('name')) == perm_name for x in root.findall('uses-permission')):
            pm = ET.Element('uses-permission')
            pm.set(a('name'), perm_name)
            root.insert(0, pm)

    def drop(tag, name):
        for el in list(app.findall(tag)):
            if el.get(a('name')) == name:
                app.remove(el)

    drop('receiver', PKG + '.player.AdhanAlarm$Receiver')
    rc = ET.SubElement(app, 'receiver')
    rc.set(a('name'), PKG + '.player.AdhanAlarm$Receiver')
    rc.set(a('exported'), 'false')

    drop('receiver', PKG + '.player.AdhanAlarm$BootReceiver')
    bt = ET.SubElement(app, 'receiver')
    bt.set(a('name'), PKG + '.player.AdhanAlarm$BootReceiver')
    bt.set(a('exported'), 'true')
    flt = ET.SubElement(bt, 'intent-filter')
    for act_name in ('android.intent.action.BOOT_COMPLETED',
                     'android.intent.action.TIME_SET',
                     'android.intent.action.TIMEZONE_CHANGED',
                     'android.intent.action.MY_PACKAGE_REPLACED'):
        act = ET.SubElement(flt, 'action')
        act.set(a('name'), act_name)

    drop('receiver', PKG + '.player.AdhanAlarm$DhikrReceiver')
    dr = ET.SubElement(app, 'receiver')
    dr.set(a('name'), PKG + '.player.AdhanAlarm$DhikrReceiver')
    dr.set(a('exported'), 'false')

    drop('receiver', PKG + '.player.AdhanAlarm$StopReceiver')
    sr = ET.SubElement(app, 'receiver')
    sr.set(a('name'), PKG + '.player.AdhanAlarm$StopReceiver')
    sr.set(a('exported'), 'false')

    drop('service', PKG + '.player.AdhanAlarm$AdhanService')
    svc = ET.SubElement(app, 'service')
    svc.set(a('name'), PKG + '.player.AdhanAlarm$AdhanService')
    svc.set(a('exported'), 'false')
    svc.set(a('foregroundServiceType'), 'mediaPlayback')
    print('adhan alarm module installed')

    # background downloads: dataSync foreground service (inner class of
    # DownloaderPlugin) so downloads keep going after leaving the app;
    # the queue is persisted natively, notification shows progress.
    drop('service', PKG + '.player.DownloaderPlugin$DownloadService')
    dl = ET.SubElement(app, 'service')
    dl.set(a('name'), PKG + '.player.DownloaderPlugin$DownloadService')
    dl.set(a('exported'), 'false')
    dl.set(a('foregroundServiceType'), 'dataSync')
    print('background download service installed')

    tree.write(mp, encoding='utf-8', xml_declaration=True)
    return mp


def _write_png(path, size, pixel):
    """Minimal RGBA PNG writer (stdlib only): pixel(x, y) -> (r, g, b, a)."""
    import struct
    import zlib

    raw = bytearray()
    for y in range(size):
        raw.append(0)
        for x in range(size):
            raw.extend(pixel(x, y))

    def chunk(kind, data):
        body = kind + data
        return (struct.pack('>I', len(data)) + body
                + struct.pack('>I', zlib.crc32(body) & 0xffffffff))

    png = (b'\x89PNG\r\n\x1a\n'
           + chunk(b'IHDR', struct.pack('>IIBBBBB', size, size, 8, 6, 0, 0, 0))
           + chunk(b'IDAT', zlib.compress(bytes(raw), 9))
           + chunk(b'IEND', b''))
    with open(path, 'wb') as fh:
        fh.write(png)


def install_notification_icons():
    """Mohammed's photo on notifications, without touching the workflow.

    The local-notifications plugin looks largeIcon/smallIcon up as drawable
    resources and falls back to android.R.drawable.ic_dialog_info (the
    generic "i") when they are missing. This step runs inside CI after the
    Android project is generated, so it can install:
      res/drawable/portrait.jpg      - his photo, the large icon
      res/drawable/ic_stat_ashraf.png - monochrome crescent status icon
      res/raw/keep.xml               - stops resource shrinking removing
                                       drawables only referenced by name
    """
    drawable = 'android/app/src/main/res/drawable'
    os.makedirs(drawable, exist_ok=True)
    src = os.path.join('..', 'assets', 'portrait.jpg')
    dst = os.path.join(drawable, 'portrait.jpg')
    shutil.copy(src, dst)
    print('notification photo installed at ' + dst)

    size = 96
    cx = cy = size / 2.0

    def pixel(x, y):
        # crescent: big disc minus an offset disc, plus a small star dot
        d1 = (x - cx) ** 2 + (y - cy) ** 2
        d2 = (x - (cx + 13)) ** 2 + (y - (cy - 9)) ** 2
        star = (x - (cx + 24)) ** 2 + (y - (cy - 22)) ** 2
        if star <= 36 or (d1 <= 38 ** 2 and d2 > 31 ** 2):
            return (255, 255, 255, 255)
        return (255, 255, 255, 0)

    icon = os.path.join(drawable, 'ic_stat_ashraf.png')
    _write_png(icon, size, pixel)
    print('notification status icon installed at ' + icon)

    raw = 'android/app/src/main/res/raw'
    os.makedirs(raw, exist_ok=True)
    # bundled adhan recording: notification-channel sound + offline fallback.
    # The channel asked for sound 'adan' but no res/raw/adan existed, so the
    # closed-app adhan notification was silent.
    adan_src = os.path.join('..', 'assets', 'adhan-notify.mp3')
    if os.path.exists(adan_src):
        shutil.copy(adan_src, os.path.join(raw, 'adan.mp3'))
        print('adhan sound installed at ' + os.path.join(raw, 'adan.mp3'))
    with open(os.path.join(raw, 'keep.xml'), 'w') as fh:
        fh.write('<?xml version="1.0" encoding="utf-8"?>\n'
                 '<resources xmlns:tools="http://schemas.android.com/tools"\n'
                 '    tools:keep="@drawable/portrait,@drawable/ic_stat_ashraf,@raw/adan" />\n')


def strip_car_app_library():
    """Remove every trace of Car App Library from the generated project.

    The workflow adds the androidx.car.app dependency (template apps).
    Bundled in a sideloaded APK it poisons Android Auto validation: the
    host classifies the package as a template app, denies it on a real
    car (trusted-source gate), and the media card then launches the
    phone activity instead of the host-drawn media browse/playback
    screens. This app is a classic media app and needs none of it:
    no AshrafCar* screen is copied into the build.

    Append a configurations exclude to app/build.gradle: it applies at
    dependency-resolution time even if a later workflow step adds the
    dependency line after this script has run, and it cannot break a
    version-catalog alias the way deleting dependency lines could.
    Also delete any generated AshrafCar*.java / car-app-referencing
    source in our own package so compilation never needs the library.
    """
    removed = []
    player_dir = os.path.join('android/app/src/main/java',
                              PKG.replace('.', '/'), 'player')
    if os.path.isdir(player_dir):
        for fn in os.listdir(player_dir):
            path = os.path.join(player_dir, fn)
            if fn.endswith('.java') and (
                    fn.startswith('AshrafCar')
                    or 'androidx.car.app' in open(path, encoding='utf-8',
                                                  errors='ignore').read()):
                os.remove(path)
                removed.append(path)
    app_gradle = 'android/app/build.gradle'
    if os.path.exists(app_gradle):
        text = open(app_gradle, encoding='utf-8', errors='ignore').read()
        marker = 'ashraf: exclude Car App Library'
        if marker not in text:
            with open(app_gradle, 'a', encoding='utf-8') as fh:
                fh.write('\n// %s (classic media app; template library\n'
                         '// makes Android Auto deny this sideloaded APK)\n'
                         'configurations.configureEach {\n'
                         "    exclude group: 'androidx.car.app'\n"
                         '}\n' % marker)
            removed.append(app_gradle + ' (+exclude)')
    print('car app library stripped: %s' % (removed or 'nothing present'))


def main():
    if not os.path.isdir('android'):
        raise SystemExit('run this from the app/ directory')
    strip_car_app_library()
    player = install_sources()
    install_notification_icons()
    write_automotive_desc()
    mp = patch_manifest()
    print('auto module installed at ' + player)
    print('manifest patched: ' + mp)
    print(open(mp).read())


if __name__ == '__main__':
    main()
