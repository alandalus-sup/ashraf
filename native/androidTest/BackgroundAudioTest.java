package com.alandalus.ashraf;

import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.service.notification.StatusBarNotification;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.alandalus.ashraf.player.AudioPlayerService;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertTrue;

/**
 * Audio has to keep playing when the app leaves the screen: the player lives in a
 * foreground service with a media session, and the notification stays up so the
 * lock screen and the car can still control it.
 */
@RunWith(AndroidJUnit4.class)
public class BackgroundAudioTest {

    private static final String URL = "https://cdn.mp3quran.net/audio/islam-sobhi/r1/001.mp3";

    private Context ctx() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

    private void start() {
        Intent i = new Intent(ctx(), AudioPlayerService.class);
        i.setAction("PLAY");
        i.putExtra("url", URL);
        i.putExtra("title", "سورة الفاتحة");
        i.putExtra("sub", "إسلام صبحي");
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
    public void keepsPlayingAfterLeavingTheApp() throws Exception {
        start();
        boolean playing = false;
        for (int i = 0; i < 30; i++) {
            Thread.sleep(1000);
            if (AudioPlayerService.playingNow()) {
                playing = true;
                break;
            }
        }
        assertTrue("playback never started", playing);

        // leave the app the way a person does: press home, then wait
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .executeShellCommand("input keyevent KEYCODE_HOME");
        Thread.sleep(7000);

        assertTrue("playback stopped when the app left the screen",
                AudioPlayerService.playingNow());

        NotificationManager nm =
                (NotificationManager) ctx().getSystemService(Context.NOTIFICATION_SERVICE);
        boolean found = false;
        for (StatusBarNotification sbn : nm.getActiveNotifications()) {
            if (sbn.getId() == 4711) found = true;
        }
        assertTrue("the media notification disappeared when the app went to the background", found);

        stop();
        Thread.sleep(1000);
        assertTrue("stop did not stop the player", !AudioPlayerService.playingNow());
    }
}
