package com.alandalus.ashraf;

import android.app.DownloadManager;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/** Proves the exact download path the app uses can fetch the whole file on a real Android runtime. */
@RunWith(AndroidJUnit4.class)
public class DownloadVerifyTest {

    private static final String URL = "https://archive.org/download/al-seerah-nabawiyyah-badr-almashari/04.mp3";
    private static final long EXPECTED = 86748356L;

    @Test(timeout = 300000)
    public void downloadManagerGetsTheWholeFile() throws Exception {
        Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        DownloadManager dm = (DownloadManager) ctx.getSystemService(Context.DOWNLOAD_SERVICE);
        File dir = new File(ctx.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "verify");
        if (!dir.exists()) dir.mkdirs();
        File out = new File(dir, "04.mp3");
        if (out.exists()) out.delete();

        DownloadManager.Request r = new DownloadManager.Request(Uri.parse(URL));
        r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        r.setDestinationInExternalFilesDir(ctx, Environment.DIRECTORY_MUSIC, "verify/04.mp3");
        long id = dm.enqueue(r);

        long deadline = System.currentTimeMillis() + 10 * 60 * 1000L;
        boolean ok = false;
        long lastBytes = 0;
        while (System.currentTimeMillis() < deadline) {
            Cursor c = dm.query(new DownloadManager.Query().setFilterById(id));
            if (c != null && c.moveToFirst()) {
                int st = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                long soFar = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                int reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON));
                c.close();
                lastBytes = soFar;
                if (st == DownloadManager.STATUS_SUCCESSFUL) { ok = true; break; }
                if (st == DownloadManager.STATUS_FAILED) {
                    fail("download failed reason=" + reason + " bytes=" + soFar);
                }
            }
            Thread.sleep(2000);
        }
        if (!ok) fail("timed out, last bytes=" + lastBytes);
        assertEquals("file size on disk", EXPECTED, out.length());
    }
}
