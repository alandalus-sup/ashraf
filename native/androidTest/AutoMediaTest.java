package com.alandalus.ashraf;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.XmlResourceParser;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.alandalus.ashraf.player.AshrafCatalog;
import com.alandalus.ashraf.player.AudioPlayerService;
import androidx.test.platform.app.InstrumentationRegistry;

import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.MediaDescriptionCompat;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaControllerCompat;
import android.support.v4.media.session.PlaybackStateCompat;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.xmlpull.v1.XmlPullParser;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Proves the pieces Android Auto actually uses: the car declaration in the
 * manifest, the browse tree (reciters -> surahs), the artwork the car fetches
 * over the content provider, and playback controlled through the media session.
 */
@RunWith(AndroidJUnit4.class)
public class AutoMediaTest {

    private static final String PKG = "com.alandalus.ashraf";
    private static final String SERVICE = PKG + ".player.AudioPlayerService";
    private static final String DEDICATION = "صدقة جارية على روح المرحوم محمد أشرف خليل";
    private static final String RECITER = "alafasy";
    private static final String RECITER_NAME = "مشاري راشد العفاسي";

    private Context ctx() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

    /** MediaBrowserCompat builds a Handler, so it has to be touched on the main thread. */
    private void onMain(Runnable r) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(r);
    }

    /* ---------- manifest: what makes Android Auto list the app ---------- */

    @Test(timeout = 300000)
    public void manifestDeclaresACarMediaApp() throws Exception {
        Context ctx = ctx();
        PackageManager pm = ctx.getPackageManager();

        ApplicationInfo ai = pm.getApplicationInfo(PKG, PackageManager.GET_META_DATA);
        Bundle meta = ai.metaData;
        assertNotNull("no <application> meta-data at all", meta);
        int desc = meta.getInt("com.google.android.gms.car.application", 0);
        assertTrue("missing com.google.android.gms.car.application meta-data", desc != 0);

        boolean declaresMedia = false;
        XmlResourceParser xp = ctx.getResources().getXml(desc);
        int ev;
        while ((ev = xp.next()) != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && "uses".equals(xp.getName())
                    && "media".equals(xp.getAttributeValue(null, "name"))) {
                declaresMedia = true;
            }
        }
        xp.close();
        assertTrue("automotive_app_desc does not declare <uses name=\"media\">", declaresMedia);

        ServiceInfo si = pm.getServiceInfo(new ComponentName(PKG, SERVICE), 0);
        assertTrue("media browser service is not exported", si.exported);

        List<ResolveInfo> resolved = pm.queryIntentServices(
                new Intent("android.media.browse.MediaBrowserService"), 0);
        boolean listed = false;
        for (ResolveInfo ri : resolved) {
            if (ri.serviceInfo != null && SERVICE.equals(ri.serviceInfo.name)) listed = true;
        }
        assertTrue("service does not answer android.media.browse.MediaBrowserService", listed);
    }

    /* ---------- browse tree ---------- */

    private MediaBrowserCompat connect() throws Exception {
        final CountDownLatch connected = new CountDownLatch(1);
        final String[] error = new String[1];
        final MediaBrowserCompat[] holder = new MediaBrowserCompat[1];
        onMain(() -> {
            MediaBrowserCompat browser = new MediaBrowserCompat(ctx(),
                    new ComponentName(PKG, SERVICE),
                    new MediaBrowserCompat.ConnectionCallback() {
                        @Override
                        public void onConnected() {
                            connected.countDown();
                        }

                        @Override
                        public void onConnectionFailed() {
                            error[0] = "onConnectionFailed";
                            connected.countDown();
                        }

                        @Override
                        public void onConnectionSuspended() {
                            error[0] = "onConnectionSuspended";
                        }
                    }, null);
            holder[0] = browser;
            browser.connect();
        });
        assertTrue("media browser never connected: " + error[0],
                connected.await(30, TimeUnit.SECONDS));
        assertNotNull("no session token after connecting", holder[0].getSessionToken());
        return holder[0];
    }

    private List<MediaBrowserCompat.MediaItem> children(MediaBrowserCompat browser, String id)
            throws Exception {
        final CountDownLatch done = new CountDownLatch(1);
        final List<MediaBrowserCompat.MediaItem> out = new ArrayList<>();
        onMain(() -> browser.subscribe(id, new MediaBrowserCompat.SubscriptionCallback() {
            @Override
            public void onChildrenLoaded(String parentId, List<MediaBrowserCompat.MediaItem> items) {
                if (items != null) out.addAll(items);
                done.countDown();
            }

            @Override
            public void onError(String parentId) {
                done.countDown();
            }
        }));
        assertTrue("browse of " + id + " never answered", done.await(30, TimeUnit.SECONDS));
        return out;
    }

    @Test(timeout = 300000)
    public void carBrowsesRecitersAndSurahsWithArtwork() throws Exception {
        MediaBrowserCompat browser = connect();
        try {
            assertEquals("root", browser.getRoot());

            List<MediaBrowserCompat.MediaItem> top = children(browser, browser.getRoot());
            boolean hasReciters = false;
            for (MediaBrowserCompat.MediaItem it : top) {
                if ("reciters".equals(it.getMediaId())) hasReciters = true;
            }
            assertTrue("root has no reciters folder: " + top.size() + " items", hasReciters);

            List<MediaBrowserCompat.MediaItem> reciters = children(browser, "reciters");
            assertTrue("expected the full reciter list, got " + reciters.size(),
                    reciters.size() >= 30);
            MediaBrowserCompat.MediaItem chosen = null;
            for (MediaBrowserCompat.MediaItem it : reciters) {
                if (("reciters|" + RECITER).equals(it.getMediaId())) chosen = it;
            }
            assertNotNull("reciter " + RECITER + " missing from the car list", chosen);
            assertEquals(RECITER_NAME, String.valueOf(chosen.getDescription().getTitle()));

            List<MediaBrowserCompat.MediaItem> surahs = children(browser, "reciters|" + RECITER);
            android.util.Log.i("CARBROWSE", "root=" + browser.getRoot()
                    + " top=" + top.size() + " reciters=" + reciters.size()
                    + " surahs=" + surahs.size()
                    + " firstId=" + surahs.get(0).getMediaId());
            assertEquals("every surah of the reciter must be listed", 114, surahs.size());
            MediaBrowserCompat.MediaItem first = surahs.get(0);
            assertEquals("s|" + RECITER + "|1", first.getMediaId());
            assertEquals("سورة الفاتحة", String.valueOf(first.getDescription().getTitle()));
            assertEquals(RECITER_NAME, String.valueOf(first.getDescription().getSubtitle()));
            assertTrue("surah item is not playable",
                    (first.getFlags() & MediaBrowserCompat.MediaItem.FLAG_PLAYABLE) != 0);

            Uri icon = first.getDescription().getIconUri();
            assertNotNull("surah has no artwork uri", icon);
            ContentResolver cr = ctx().getContentResolver();
            InputStream in = cr.openInputStream(icon);
            assertNotNull("artwork provider returned nothing for " + icon, in);
            Bitmap bmp = BitmapFactory.decodeStream(in);
            in.close();
            assertNotNull("artwork is not a decodable image", bmp);
            assertTrue("artwork is too small: " + bmp.getWidth() + "x" + bmp.getHeight(),
                    bmp.getWidth() >= 64 && bmp.getHeight() >= 64);
        } finally {
            onMain(() -> browser.disconnect());
        }
    }

    /* ---------- playback driven from the car ---------- */

    @Test(timeout = 300000)
    public void carPlaysAndControlsTheSession() throws Exception {
        MediaBrowserCompat browser = connect();
        final MediaControllerCompat[] holder = new MediaControllerCompat[1];
        onMain(() -> holder[0] = new MediaControllerCompat(ctx(), browser.getSessionToken()));
        MediaControllerCompat ctrl = holder[0];
        try {
            onMain(() -> ctrl.getTransportControls().playFromMediaId("s|" + RECITER + "|1", null));

            String title = "";
            for (int i = 0; i < 30; i++) {
                Thread.sleep(1000);
                MediaMetadataCompat md = ctrl.getMetadata();
                title = md == null ? "" : String.valueOf(md.getString(MediaMetadataCompat.METADATA_KEY_TITLE));
                if (title.contains("الفاتحة")) break;
            }
            assertTrue("car play did not publish the surah title, got: " + title,
                    title.contains("الفاتحة"));

            MediaMetadataCompat md = ctrl.getMetadata();
            String artist = String.valueOf(md.getString(MediaMetadataCompat.METADATA_KEY_ARTIST));
            assertTrue("the car card must carry the reciter name: " + artist, artist.contains(RECITER_NAME));
            assertTrue("the car card must carry the dedication line: " + artist, artist.contains(DEDICATION));
            assertEquals(DEDICATION,
                    String.valueOf(md.getString(MediaMetadataCompat.METADATA_KEY_ALBUM)));
            String art = String.valueOf(md.getString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI));
            assertTrue("session carries no artwork uri: " + art, art.startsWith("content://"));

            int state = PlaybackStateCompat.STATE_NONE;
            for (int i = 0; i < 30; i++) {
                Thread.sleep(1000);
                PlaybackStateCompat st = ctrl.getPlaybackState();
                state = st == null ? PlaybackStateCompat.STATE_NONE : st.getState();
                if (state == PlaybackStateCompat.STATE_PLAYING) break;
            }
            assertEquals("playback never reached PLAYING", PlaybackStateCompat.STATE_PLAYING, state);

            onMain(() -> ctrl.getTransportControls().pause());
            state = PlaybackStateCompat.STATE_NONE;
            for (int i = 0; i < 20; i++) {
                Thread.sleep(500);
                PlaybackStateCompat st = ctrl.getPlaybackState();
                state = st == null ? PlaybackStateCompat.STATE_NONE : st.getState();
                if (state == PlaybackStateCompat.STATE_PAUSED) break;
            }
            assertEquals("car pause did not reach the player", PlaybackStateCompat.STATE_PAUSED, state);

            onMain(() -> ctrl.getTransportControls().play());
            for (int i = 0; i < 20; i++) {
                Thread.sleep(500);
                PlaybackStateCompat st = ctrl.getPlaybackState();
                state = st == null ? PlaybackStateCompat.STATE_NONE : st.getState();
                if (state == PlaybackStateCompat.STATE_PLAYING) break;
            }
            assertEquals("car play did not resume", PlaybackStateCompat.STATE_PLAYING, state);

            onMain(() -> ctrl.getTransportControls().skipToNext());
            String nextTitle = "";
            for (int i = 0; i < 20; i++) {
                Thread.sleep(500);
                MediaMetadataCompat nm = ctrl.getMetadata();
                nextTitle = nm == null ? "" : String.valueOf(nm.getString(MediaMetadataCompat.METADATA_KEY_TITLE));
                if (nextTitle.contains("البقرة")) break;
            }
            assertTrue("next did not move to the following surah, got: " + nextTitle,
                    nextTitle.contains("البقرة"));
        } finally {
            try {
                onMain(() -> ctrl.getTransportControls().stop());
            } catch (Throwable ignored) {
            }
            onMain(() -> browser.disconnect());
        }
    }

    /* ---------- the car plays the copy that is on the device ---------- */

    @Test(timeout = 300000)
    public void carPlaysTheDownloadedCopy() throws Exception {
        String netUrl = "https://cdn.mp3quran.net/audio/mishary-alafasy/r1/001.mp3";
        File f = new File(ctx().getCacheDir(), "car-local.mp3");
        InputStream in = ctx().getAssets().open("public/assets/adhan-notify.mp3");
        FileOutputStream out = new FileOutputStream(f);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        out.close();
        assertTrue("could not place the local copy", f.length() > 1000);

        ctx().getSharedPreferences("ashraf_local", Context.MODE_PRIVATE)
                .edit().putString("map", "{\"" + netUrl + "\":\"" + f.getAbsolutePath() + "\"}").commit();

        String local = AshrafCatalog.localFor(ctx(), netUrl);
        assertTrue("the app does not see the downloaded copy: " + local,
                local != null && local.startsWith("file://"));
        AshrafCatalog.Reciter r = AshrafCatalog.reciter(ctx(), RECITER);
        assertNotNull("reciter missing", r);
        String chosen = AshrafCatalog.playUrl(ctx(), r, 1);
        assertEquals("the car was handed the network url instead of the downloaded file", local, chosen);

        MediaBrowserCompat browser = connect();
        final MediaControllerCompat[] holder = new MediaControllerCompat[1];
        onMain(() -> holder[0] = new MediaControllerCompat(ctx(), browser.getSessionToken()));
        MediaControllerCompat ctrl = holder[0];
        try {
            onMain(() -> ctrl.getTransportControls().playFromMediaId("s|" + RECITER + "|1", null));
            int state = PlaybackStateCompat.STATE_NONE;
            for (int i = 0; i < 30; i++) {
                Thread.sleep(1000);
                PlaybackStateCompat st = ctrl.getPlaybackState();
                state = st == null ? PlaybackStateCompat.STATE_NONE : st.getState();
                if (state == PlaybackStateCompat.STATE_PLAYING) break;
            }
            assertEquals("the downloaded copy never reached PLAYING from the car", PlaybackStateCompat.STATE_PLAYING, state);
        } finally {
            try {
                onMain(() -> ctrl.getTransportControls().stop());
            } catch (Throwable ignored) {
            }
            onMain(() -> browser.disconnect());
            ctx().getSharedPreferences("ashraf_local", Context.MODE_PRIVATE).edit().remove("map").commit();
            f.delete();
        }
    }

    /**
     * The car has to keep playing with no phone UI at all: no activity open and
     * nothing bound to the service once the car has asked for a surah.
     */
    @Test(timeout = 300000)
    public void playsWithNoPhoneUiAtAll() throws Exception {
        String netUrl = "https://cdn.mp3quran.net/audio/mishary-alafasy/r1/002.mp3";
        File f = new File(ctx().getCacheDir(), "car-standalone.mp3");
        InputStream in = ctx().getAssets().open("public/assets/adhan-notify.mp3");
        FileOutputStream out = new FileOutputStream(f);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        out.close();
        ctx().getSharedPreferences("ashraf_local", Context.MODE_PRIVATE)
                .edit().putString("map", "{\"" + netUrl + "\":\"" + f.getAbsolutePath() + "\"}").commit();

        MediaBrowserCompat browser = connect();
        final MediaControllerCompat[] holder = new MediaControllerCompat[1];
        onMain(() -> holder[0] = new MediaControllerCompat(ctx(), browser.getSessionToken()));
        MediaControllerCompat ctrl = holder[0];
        try {
            onMain(() -> ctrl.getTransportControls().playFromMediaId("s|" + RECITER + "|2", null));
            boolean playing = false;
            for (int i = 0; i < 30; i++) {
                Thread.sleep(1000);
                if (AudioPlayerService.playingNow()) {
                    playing = true;
                    break;
                }
            }
            assertTrue("the car could not start the downloaded surah", playing);

            onMain(() -> browser.disconnect());
            Thread.sleep(2000);
            int before = AudioPlayerService.posMs();
            Thread.sleep(15000);
            int after = AudioPlayerService.posMs();
            boolean still = AudioPlayerService.playingNow();
            try {
                ctx().startService(new android.content.Intent(ctx(), AudioPlayerService.class).setAction("STOP"));
            } catch (Throwable ignored) {
            }
            assertTrue("playback stopped once nothing was bound to the service", still);
            assertTrue("the audio did not move on (before=" + before + " after=" + after + ")", after > before);
        } finally {
            try {
                onMain(() -> ctrl.getTransportControls().stop());
            } catch (Throwable ignored) {
            }
            try {
                onMain(() -> browser.disconnect());
            } catch (Throwable ignored) {
            }
            ctx().getSharedPreferences("ashraf_local", Context.MODE_PRIVATE).edit().remove("map").commit();
            f.delete();
        }
    }

    /**
     * The templated media module has to be declared in the installed app, not
     * only in the source: a CarAppService with the MEDIA category, the
     * MEDIA_TEMPLATES permission and a minimum car API level of 8.
     */
    @Test
    public void templatedMediaIsDeclared() throws Exception {
        Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        android.content.pm.PackageManager pm = ctx.getPackageManager();

        Intent svc = new Intent("androidx.car.app.CarAppService");
        svc.setPackage(ctx.getPackageName());
        java.util.List<android.content.pm.ResolveInfo> found = pm.queryIntentServices(svc, 0);
        boolean named = false;
        if (found != null) {
            for (android.content.pm.ResolveInfo ri : found) {
                if (ri.serviceInfo != null && ri.serviceInfo.name != null
                        && ri.serviceInfo.name.endsWith("AshrafCarAppService")) named = true;
            }
        }
        assertTrue("no templated CarAppService is installed", named);

        Intent withCat = new Intent("androidx.car.app.CarAppService");
        withCat.addCategory("androidx.car.app.category.MEDIA");
        withCat.setPackage(ctx.getPackageName());
        java.util.List<android.content.pm.ResolveInfo> media = pm.queryIntentServices(withCat, 0);
        assertTrue("the car service does not declare the MEDIA category",
                media != null && !media.isEmpty());

        android.content.pm.PackageInfo pi = pm.getPackageInfo(ctx.getPackageName(),
                android.content.pm.PackageManager.GET_PERMISSIONS);
        boolean asksForTemplates = false;
        if (pi.requestedPermissions != null) {
            for (String perm : pi.requestedPermissions) {
                if ("androidx.car.app.MEDIA_TEMPLATES".equals(perm)) asksForTemplates = true;
            }
        }
        assertTrue("the app does not ask for MEDIA_TEMPLATES", asksForTemplates);

        android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(ctx.getPackageName(),
                android.content.pm.PackageManager.GET_META_DATA);
        int lvl = ai.metaData == null ? 0 : ai.metaData.getInt("androidx.car.app.minCarApiLevel", 0);
        assertTrue("minCarApiLevel is " + lvl + ", the playback template needs 8", lvl >= 8);

        android.util.Log.i("CAR", "templated media declared: service, MEDIA category, "
                + "MEDIA_TEMPLATES request, minCarApiLevel " + lvl);
    }

    private byte[] readAsset(Context ctx, String path) throws Exception {
        java.io.InputStream in = ctx.getAssets().open(path);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] b = new byte[4096];
        int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
        in.close();
        return out.toByteArray();
    }
}
