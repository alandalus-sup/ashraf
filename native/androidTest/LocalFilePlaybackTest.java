package com.alandalus.ashraf;

import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.alandalus.ashraf.player.AudioPlayerService;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * A downloaded surah must play from the file on the device, and a download that
 * came out empty or was moved must not leave the player hanging: it has to fall
 * back to the network url and tell the app so it can fetch the file again.
 */
@RunWith(AndroidJUnit4.class)
public class LocalFilePlaybackTest {

    private static final String NET = "https://cdn.mp3quran.net/audio/islam-sobhi/r1/001.mp3";

    private Context ctx() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

    private File copyAsset(String name) throws Exception {
        InputStream in = ctx().getAssets().open("public/assets/adhan-notify.mp3");
        File f = new File(ctx().getCacheDir(), name);
        FileOutputStream out = new FileOutputStream(f);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        out.close();
        return f;
    }

    private void start(String url, String fallback) {
        Intent i = new Intent(ctx(), AudioPlayerService.class);
        i.setAction("PLAY");
        i.putExtra("url", url);
        i.putExtra("title", "سورة الفاتحة");
        i.putExtra("sub", "اختبار");
        i.putExtra("fallback", fallback == null ? "" : fallback);
        if (Build.VERSION.SDK_INT >= 26) {
            ctx().startForegroundService(i);
        } else {
            ctx().startService(i);
        }
    }

    private void stop() {
        try {
            ctx().startService(new Intent(ctx(), AudioPlayerService.class).setAction("STOP"));
        } catch (Throwable ignored) {
        }
    }

    @Test(timeout = 300000)
    public void playsADownloadedFile() throws Exception {
        File f = copyAsset("local-ok.mp3");
        assertTrue("asset copy is empty", f.length() > 1000);
        start("file://" + f.getAbsolutePath(), "");
        boolean playing = false;
        for (int i = 0; i < 25; i++) {
            Thread.sleep(800);
            if (AudioPlayerService.playingNow()) {
                playing = true;
                break;
            }
        }
        stop();
        assertTrue("the downloaded file never played through the native player", playing);
    }

    @Test(timeout = 300000)
    public void emptyCopyFallsBackToTheNetwork() throws Exception {
        File f = new File(ctx().getCacheDir(), "local-broken.mp3");
        if (f.exists()) f.delete();
        new FileOutputStream(f).close();
        AudioPlayerService.lastBadUrl = "";
        start("file://" + f.getAbsolutePath(), NET);
        boolean playing = false;
        for (int i = 0; i < 30; i++) {
            Thread.sleep(1000);
            if (AudioPlayerService.playingNow()) {
                playing = true;
                break;
            }
        }
        stop();
        assertEquals("the app was not told which download is broken", NET, AudioPlayerService.lastBadUrl);
        assertTrue("an empty downloaded file did not fall back to the network", playing);
    }
}
