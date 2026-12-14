package com.alandalus.ashraf;

import android.content.Context;
import android.content.Intent;
import android.os.Environment;
import android.os.ParcelFileDescriptor;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.session.MediaControllerCompat;
import android.support.v4.media.session.PlaybackStateCompat;

import com.alandalus.ashraf.player.AudioPlayerService;
import com.getcapacitor.Bridge;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Real playback, real link: the audio has to start and move on. Then the case
 * the user hit - a downloaded copy that is really an error page saved as .mp3 -
 * has to fall back to the network and still play.
 */
@RunWith(AndroidJUnit4.class)
public class NetworkPlaybackTest {

    /** a real whole-surah file on the app's cdn, checked with curl (206 audio/mpeg) */
    private static final String REAL = "https://cdn.mp3quran.net/audio/ahmad-ajmi/r1/112.mp3";

    private Context ctx() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

    private String js(Bridge bridge, String code) throws Exception {
        final String[] out = new String[1];
        final CountDownLatch latch = new CountDownLatch(1);
        bridge.getActivity().runOnUiThread(() -> bridge.getWebView().evaluateJavascript(
                "(function(){" + code + "})()",
                value -> {
                    out[0] = value;
                    latch.countDown();
                }));
        latch.await(60, TimeUnit.SECONDS);
        String v = out[0] == null ? "" : out[0];
        if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) v = v.substring(1, v.length() - 1);
        return v.replace("\\\"", "\"");
    }

    private void shoot(String name) throws Exception {
        ParcelFileDescriptor pfd = InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .executeShellCommand("screencap -p /sdcard/Download/" + name + ".png");
        if (pfd != null) pfd.close();
        Thread.sleep(1000);
    }

    private void onMain(Runnable r) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(r);
    }

    private MediaControllerCompat controller() throws Exception {
        final CountDownLatch connected = new CountDownLatch(1);
        final MediaBrowserCompat[] holder = new MediaBrowserCompat[1];
        onMain(() -> {
            MediaBrowserCompat b = new MediaBrowserCompat(ctx(),
                    new android.content.ComponentName("com.alandalus.ashraf", "com.alandalus.ashraf.player.AudioPlayerService"),
                    new MediaBrowserCompat.ConnectionCallback() {
                        @Override
                        public void onConnected() {
                            connected.countDown();
                        }

                        @Override
                        public void onConnectionFailed() {
                            connected.countDown();
                        }
                    }, null);
            holder[0] = b;
            b.connect();
        });
        assertTrue("media browser never connected", connected.await(30, TimeUnit.SECONDS));
        final MediaControllerCompat[] c = new MediaControllerCompat[1];
        onMain(() -> c[0] = new MediaControllerCompat(ctx(), holder[0].getSessionToken()));
        return c[0];
    }

    private Bridge ready() throws Exception {
        ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class);
        final Bridge[] holder = new Bridge[1];
        sc.onActivity(a -> holder[0] = a.getBridge());
        Bridge bridge = holder[0];
        if (bridge == null) fail("no bridge");
        for (int i = 0; i < 40; i++) {
            Thread.sleep(1500);
            if ("yes".equals(js(bridge, "return (typeof playQueue==='function')?'yes':'no';"))) break;
        }
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .executeShellCommand("cmd statusbar collapse");
        Thread.sleep(800);
        return bridge;
    }

    private void stop() {
        try {
            ctx().startService(new Intent(ctx(), AudioPlayerService.class).setAction("STOP"));
        } catch (Throwable ignored) {
        }
    }

    @Test(timeout = 300000)
    public void playsARealNetworkLink() throws Exception {
        Bridge bridge = ready();
        MediaControllerCompat ctrl = controller();
        js(bridge, "var m=dlLoad();delete m['" + REAL + "'];dlSave();return 'ok';");
        js(bridge, "playQueue([{url:'" + REAL + "',title:'سورة الإخلاص',sub:'أحمد بن علي العجمي'}],0,{section:'downloads'});return 'ok';");

        boolean playing = false;
        for (int i = 0; i < 30; i++) {
            Thread.sleep(1000);
            if (AudioPlayerService.playingNow()) {
                playing = true;
                break;
            }
        }
        shoot("net-playing");
        String detail = "playing=" + AudioPlayerService.playingNow()
                + " pos=" + AudioPlayerService.posMs() + " dur=" + AudioPlayerService.durationMs()
                + " err=" + AudioPlayerService.lastError
                + " src=" + AudioPlayerService.currentSrcSafe();
        assertTrue("a real surah link never started playing: " + detail, playing);
        int p1 = AudioPlayerService.posMs();
        Thread.sleep(4000);
        int p2 = AudioPlayerService.posMs();
        PlaybackStateCompat st = ctrl.getPlaybackState();
        int state = st == null ? PlaybackStateCompat.STATE_NONE : st.getState();
        stop();
        assertTrue("the audio did not move on: " + detail, p2 > p1);
        assertTrue("the session did not say PLAYING for a real link", state == PlaybackStateCompat.STATE_PLAYING);
    }

    @Test(timeout = 300000)
    public void aBrokenDownloadFallsBackToTheNetwork() throws Exception {
        Bridge bridge = ready();
        // the user's case: a saved .mp3 that is really an error page
        String hash = js(bridge, "return urlHash('" + REAL + "');");
        File dir = new File(ctx().getExternalFilesDir(Environment.DIRECTORY_MUSIC), "ashraf");
        if (!dir.exists()) dir.mkdirs();
        File stub = new File(dir, hash + ".mp3");
        FileOutputStream out = new FileOutputStream(stub);
        out.write("<html><body>error</body></html>".getBytes(StandardCharsets.UTF_8));
        for (int i = 0; i < 40000; i++) out.write(' ');  // big enough to pass a size-only check
        out.close();
        assertTrue("stub was not written", stub.length() > 2000);
        js(bridge, "var m=dlLoad();m['" + REAL + "']='" + stub.getAbsolutePath() + "';dlSave();dlDiskInvalidate();return 'ok';");

        js(bridge, "playQueue([{url:'" + REAL + "',title:'سورة الإخلاص',sub:'أحمد بن علي العجمي'}],0,{section:'downloads'});return 'ok';");
        boolean playing = false;
        for (int i = 0; i < 40; i++) {
            Thread.sleep(1000);
            if (AudioPlayerService.playingNow()) {
                playing = true;
                break;
            }
        }
        shoot("net-fallback");
        String detail = "playing=" + AudioPlayerService.playingNow()
                + " pos=" + AudioPlayerService.posMs() + " err=" + AudioPlayerService.lastError
                + " bad=" + AudioPlayerService.lastBadUrl
                + " src=" + AudioPlayerService.currentSrcSafe();
        stop();
        assertTrue("a broken download did not fall back to the network and play: " + detail, playing);
        assertTrue("the app was not told which download is broken: " + detail,
                REAL.equals(AudioPlayerService.lastBadUrl));

        js(bridge, "var m=dlLoad();delete m['" + REAL + "'];dlSave();return 'ok';");
        stub.delete();
    }
}
