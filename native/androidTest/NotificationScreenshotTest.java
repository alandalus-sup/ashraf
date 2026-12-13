package com.alandalus.ashraf;

import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Environment;
import android.os.ParcelFileDescriptor;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;

import static org.junit.Assert.assertTrue;

/** Starts the media service and captures the notification shade, so the notification can be inspected. */
@RunWith(AndroidJUnit4.class)
public class NotificationScreenshotTest {

    private static final String URL = "https://cdn.mp3quran.net/audio/islam-sobhi/r1/001.mp3";

    @Test
    public void captureNotificationShade() throws Exception {
        android.content.Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();

        Intent i = new Intent();
        i.setClassName(ctx, "com.alandalus.ashraf.player.AudioPlayerService");
        i.setAction("PLAY");
        i.putExtra("url", URL);
        i.putExtra("title", "سورة الفاتحة — إسلام صبحي");
        i.putExtra("sub", "صدقة جارية");
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            ctx.startForegroundService(i);
        } else {
            ctx.startService(i);
        }
        Thread.sleep(8000);

        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .executeShellCommand("cmd statusbar expand-notifications");
        Thread.sleep(3000);

        Bitmap bmp = InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
        assertTrue("screenshot null", bmp != null);
        File out = new File(ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "notification.png");
        File parent = out.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        FileOutputStream fos = new FileOutputStream(out);
        bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
        fos.close();
        assertTrue("file missing: " + out.getAbsolutePath(), out.exists() && out.length() > 1000);
    }
}
