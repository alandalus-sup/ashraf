package com.alandalus.ashraf;

import android.content.ComponentName;
import android.content.Context;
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
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * What the media session says has to be what the player is really doing. The car
 * reads the session, so an optimistic PLAYING with a silent player is exactly
 * the "card shows pause and nothing comes out" bug.
 */
@RunWith(AndroidJUnit4.class)
public class PlaybackStateTruthTest {

    private static final String LOCAL_URL = "https://127.0.0.1:9/ashraf-truth/local.mp3";
    private static final String DEAD_URL = "https://127.0.0.1:9/ashraf-truth/dead.mp3";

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
                    new ComponentName("com.alandalus.ashraf", "com.alandalus.ashraf.player.AudioPlayerService"),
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

    private int sessionState(MediaControllerCompat c) {
        PlaybackStateCompat st = c.getPlaybackState();
        return st == null ? PlaybackStateCompat.STATE_NONE : st.getState();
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

    @Test(timeout = 300000)
    public void sessionSaysPlayingOnlyWhenItReallyPlays() throws Exception {
        Bridge bridge = ready();

        // a real audio file where a finished download would be
        String hash = js(bridge, "return urlHash('" + LOCAL_URL + "');");
        File dir = new File(ctx().getExternalFilesDir(Environment.DIRECTORY_MUSIC), "ashraf");
        if (!dir.exists()) dir.mkdirs();
        File file = new File(dir, hash + ".mp3");
        InputStream in = ctx().getAssets().open("public/assets/adhan-notify.mp3");
        FileOutputStream out = new FileOutputStream(file);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        out.close();
        js(bridge, "var m=dlLoad();m['" + LOCAL_URL + "']='" + file.getAbsolutePath() + "';dlSave();dlDiskInvalidate();return 'ok';");

        MediaControllerCompat ctrl = controller();

        // 1) a downloaded file: the player really plays and the session says so
        js(bridge, "playQueue([{url:'" + LOCAL_URL + "',title:'سورة الإخلاص',sub:'اختبار'}],0,{section:'downloads'});return 'ok';");
        boolean playing = false;
        for (int i = 0; i < 25; i++) {
            Thread.sleep(1000);
            if (AudioPlayerService.playingNow()) {
                playing = true;
                break;
            }
        }
        assertTrue("the local file did not play", playing);
        int p1 = AudioPlayerService.posMs();
        Thread.sleep(3000);
        int p2 = AudioPlayerService.posMs();
        shoot("truth-playing");
        assertEquals("the session did not say PLAYING while the audio really played",
                PlaybackStateCompat.STATE_PLAYING, sessionState(ctrl));
        assertTrue("the position did not move (" + p1 + " -> " + p2 + ")", p2 > p1);

        long durMeta = 0;
        try {
            durMeta = ctrl.getMetadata() == null ? 0
                    : ctrl.getMetadata().getLong(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_DURATION);
        } catch (Throwable ignored) {
        }
        assertTrue("the session carries no duration, so the car cannot draw a progress bar: " + durMeta,
                durMeta > 0);

        String ui = js(bridge,
                "return JSON.stringify({cur:(document.querySelector('#pCur')||{}).textContent||''," +
                "dur:(document.querySelector('#pDur')||{}).textContent||''," +
                "rem:(document.querySelector('#pRem')||{}).textContent||''," +
                "seek:(document.querySelector('#pSeek')||{}).value||''});");
        android.util.Log.i("PLAYERTIME", ui);
        assertTrue("the player shows no elapsed time: " + ui, !ui.contains("\"cur\":\"٠:٠٠\""));
        assertTrue("the player shows no total duration: " + ui, !ui.contains("\"dur\":\"٠:٠٠\""));
        assertTrue("the player shows no remaining time: " + ui, !ui.contains("\"rem\":\"—\""));
        assertTrue("the progress bar did not move: " + ui, !ui.contains("\"seek\":\"0\""));
        shoot("truth-times");

        // 2) a link with nothing behind it and no local copy: the session must not keep saying PLAYING
        js(bridge, "playQueue([{url:'" + DEAD_URL + "',title:'ملف مش موجود',sub:'اختبار'}],0,{section:'downloads'});return 'ok';");
        int state = PlaybackStateCompat.STATE_PLAYING;
        String detail = "";
        for (int i = 0; i < 40; i++) {
            Thread.sleep(1000);
            state = sessionState(ctrl);
            detail = "state=" + state + " playing=" + AudioPlayerService.playingNow()
                    + " error=" + AudioPlayerService.lastError;
            if (state != PlaybackStateCompat.STATE_PLAYING) break;
        }
        shoot("truth-failed");
        assertTrue("the session kept claiming playback for a file that cannot play: " + detail,
                state != PlaybackStateCompat.STATE_PLAYING);
        // the player retries a couple of times before it gives up, so wait for the report
        for (int i = 0; i < 40 && (AudioPlayerService.lastError == null
                || AudioPlayerService.lastError.isEmpty()); i++) {
            Thread.sleep(1000);
            detail = "state=" + sessionState(ctrl) + " playing=" + AudioPlayerService.playingNow()
                    + " error=" + AudioPlayerService.lastError;
        }
        assertTrue("the player did not report the failure: " + detail,
                AudioPlayerService.lastError != null && !AudioPlayerService.lastError.isEmpty());

        js(bridge, "try{audio.pause();}catch(e){};var m=dlLoad();delete m['" + LOCAL_URL + "'];dlSave();return 'ok';");
        try {
            ctx().startService(new android.content.Intent(ctx(), AudioPlayerService.class).setAction("STOP"));
        } catch (Throwable ignored) {
        }
        file.delete();
    }
}
