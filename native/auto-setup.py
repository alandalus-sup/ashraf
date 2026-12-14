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
    for f in ('AshrafCatalog.java', 'AshrafArtProvider.java', 'AshrafCarAppService.java',
              'AshrafCarSession.java', 'AshrafCarPlaybackScreen.java'):
        shutil.copy(os.path.join('..', 'native', 'android', f), os.path.join(player, f))
    return player


def write_automotive_desc():
    res = 'android/app/src/main/res/xml'
    os.makedirs(res, exist_ok=True)
    with open(os.path.join(res, 'automotive_app_desc.xml'), 'w') as fh:
        fh.write('<?xml version="1.0" encoding="utf-8"?>\n'
                 '<automotiveApp>\n'
                 '    <uses name="media" />\n'
                 '    <uses name="template" />\n'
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
    svc.set(a('foregroundServiceType'), 'mediaPlayback')
    flt = ET.SubElement(svc, 'intent-filter')
    act = ET.SubElement(flt, 'action')
    act.set(a('name'), 'android.media.browse.MediaBrowserService')

    # artwork for the car screen
    for prov in list(app.findall('provider')):
        if prov.get(a('name')) == PKG + '.player.AshrafArtProvider':
            app.remove(prov)
    prov = ET.SubElement(app, 'provider')
    prov.set(a('name'), PKG + '.player.AshrafArtProvider')
    prov.set(a('authorities'), ART_AUTHORITY)
    prov.set(a('exported'), 'true')
    prov.set(a('grantUriPermissions'), 'true')

    # templated media: the app's own screens inside the car
    for svc in list(app.findall('service')):
        if svc.get(a('name')) == PKG + '.player.AshrafCarAppService':
            app.remove(svc)
    car = ET.SubElement(app, 'service')
    car.set(a('name'), PKG + '.player.AshrafCarAppService')
    car.set(a('exported'), 'true')
    flt = ET.SubElement(car, 'intent-filter')
    act = ET.SubElement(flt, 'action')
    act.set(a('name'), 'androidx.car.app.CarAppService')
    cat = ET.SubElement(flt, 'category')
    cat.set(a('name'), 'androidx.car.app.category.MEDIA')

    for md in list(app.findall('meta-data')):
        if md.get(a('name')) == 'androidx.car.app.minCarApiLevel':
            app.remove(md)
    lvl = ET.SubElement(app, 'meta-data')
    lvl.set(a('name'), 'androidx.car.app.minCarApiLevel')
    lvl.set(a('value'), '8')

    for perm in list(root.findall('uses-permission')):
        if perm.get(a('name')) == 'androidx.car.app.MEDIA_TEMPLATES':
            root.remove(perm)
    pm = ET.Element('uses-permission')
    pm.set(a('name'), 'androidx.car.app.MEDIA_TEMPLATES')
    root.insert(0, pm)

    for feat in list(root.findall('uses-feature')):
        if feat.get(a('name')) == 'android.software.car.templates_host.media':
            root.remove(feat)
    ft = ET.SubElement(root, 'uses-feature')
    ft.set(a('name'), 'android.software.car.templates_host.media')
    ft.set(a('required'), 'false')

    # tell Android Auto this app has a media browse tree
    for md in list(app.findall('meta-data')):
        if md.get(a('name')) == 'com.google.android.gms.car.application':
            app.remove(md)
    md = ET.SubElement(app, 'meta-data')
    md.set(a('name'), 'com.google.android.gms.car.application')
    md.set(a('resource'), '@xml/automotive_app_desc')

    tree.write(mp, encoding='utf-8', xml_declaration=True)
    return mp


def main():
    if not os.path.isdir('android'):
        raise SystemExit('run this from the app/ directory')
    player = install_sources()
    write_automotive_desc()
    mp = patch_manifest()
    print('auto module installed at ' + player)
    print('manifest patched: ' + mp)
    print(open(mp).read())


if __name__ == '__main__':
    main()
