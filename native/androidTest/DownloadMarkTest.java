package com.alandalus.ashraf;

import android.os.Environment;
import android.os.ParcelFileDescriptor;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.getcapacitor.Bridge;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.RandomAccessFile;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * A downloaded surah has to show a check mark in its row, and that mark has to
 * come from the file on the device: it survives an app restart, and it drops
 * back to the download arrow when the file is truncated or missing.
 */
@RunWith(AndroidJUnit4.class)
public class DownloadMarkTest {

    private static final int SURAH = 112;
    private String firstReciter = null;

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
        Thread.sleep(1200);
    }

    private String state(Bridge bridge) throws Exception {
        return js(bridge, "return dlMarkState(" + SURAH + ");");
    }

    /** polls the row until its check mark matches what we expect */
    private String waitFor(Bridge bridge, boolean wantDone, int tries) throws Exception {
        String st = "";
        for (int i = 0; i < tries; i++) {
            st = state(bridge);
            boolean done = st.contains("\"done\":true");
            if (done == wantDone) return st;
            Thread.sleep(2000);
        }
        return st;
    }

    /** what the app's own file scan sees for this url - printed when a case fails */
    private String scanInfo(Bridge bridge, String url) throws Exception {
        try {
            js(bridge, "window.__d='';dlScanFor('" + url + "',function(s){window.__d=s;});return 'ok';");
            for (int i = 0; i < 6; i++) {
                Thread.sleep(700);
                String d = js(bridge, "return window.__d||'';");
                if (d.length() > 2) return d;
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private void refresh(Bridge bridge) throws Exception {
        js(bridge, "dlDiskInvalidate();markSurahs();" +
                "var li=document.getElementById('sr-" + SURAH + "');if(li)li.scrollIntoView({block:'center'});return 'ok';");
    }

    private Bridge ready(ActivityScenario<MainActivity> sc) throws Exception {
        final Bridge[] holder = new Bridge[1];
        sc.onActivity(a -> holder[0] = a.getBridge());
        Bridge bridge = holder[0];
        if (bridge == null) fail("no bridge");
        if (firstReciter == null) {
            try {
                firstReciter = js(bridge, "(curReciter&&curReciter.id)?curReciter.id:store.get('reciter','');");
            } catch (Exception e) {
                firstReciter = "";
            }
        }
        for (int i = 0; i < 40; i++) {
            Thread.sleep(1500);
            if ("yes".equals(js(bridge, "return (typeof dlMarkState==='function' && typeof reciters!=='undefined' && reciters.length)?'yes':'no';"))) break;
        }
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .executeShellCommand("cmd statusbar collapse");
        Thread.sleep(1200);
        String r = js(bridge,
                "showView('quran');" +
                "var r=reciters.find(function(x){return x.id==='abdulrahman-musaad';});" +
                "if(!r)return 'no-reciter';" +
                "curReciter=r;store.set('reciter',r.id);" +
                "var nm=document.querySelector('#reciterName');if(nm)nm.textContent=r.name;" +
                "renderSurahs('');" +
                "var li=document.getElementById('sr-" + SURAH + "');if(li)li.scrollIntoView({block:'center'});" +
                "return 'ok';");
        assertTrue("reciter page did not open: " + r, "ok".equals(r));
        return bridge;
    }

    private File audioFile(Bridge bridge) throws Exception {
        String hash = js(bridge, "return urlHash(reciterSurahURL(" + SURAH + "));");
        assertTrue("could not work out the file name for surah " + SURAH, hash.length() > 2);
        File dir = new File(InstrumentationRegistry.getInstrumentation().getTargetContext()
                .getExternalFilesDir(Environment.DIRECTORY_MUSIC), "ashraf");
        return new File(dir, hash + ".mp3");
    }

    @Test(timeout = 300000)
    public void downloadedSurahShowsCheckFromTheFileItself() throws Exception {
        ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class);
        Bridge bridge = ready(sc);
        File file = audioFile(bridge);

        // start clean: no file, no record -> the row must show the download arrow
        file.delete();
        js(bridge, "var u=reciterSurahURL(" + SURAH + ");deleteAudio(u);dlDiskInvalidate();return 'ok';");
        Thread.sleep(1500);
        refresh(bridge);
        String before = waitFor(bridge, false, 8);
        assertTrue("a row with no file on disk must not show a check mark: " + before, !before.contains("\"done\":true"));
        assertTrue("the check badge showed without a file: " + before, !before.contains("\"badge\":true"));
        shoot("dlmark-before");

        // a real download through the app's own button
        String clicked = js(bridge,
                "var li=document.getElementById('sr-" + SURAH + "');var b=li&&li.querySelector('.act.dl');" +
                "if(!b)return 'no-button';b.click();return 'clicked';");
        assertTrue("no download button in the row: " + clicked, "clicked".equals(clicked));

        String after = waitFor(bridge, true, 90);
        assertTrue("the surah was downloaded but the row never showed a check mark: " + after, after.contains("\"done\":true"));
        assertTrue("the check mark appeared but no file is on the device: " + file.getAbsolutePath() + " size=" + file.length(), file.length() > 20000);
        assertTrue("the check badge next to the surah name is still hidden: " + after, after.contains("\"badge\":true"));
        assertTrue("the button still announces a download: " + after, after.contains("متحمّل"));
        shoot("dlmark-after");

        String recorded = js(bridge, "try{return dlLoad()[reciterSurahURL(" + SURAH + ")]||'';}catch(e){return '';}");
        assertTrue("no path recorded for the downloaded file", recorded.length() > 5);

        // close the app and open it again: the check mark has to come back from the file
        sc.close();
        Thread.sleep(2500);
        ActivityScenario<MainActivity> sc2 = ActivityScenario.launch(MainActivity.class);
        Bridge bridge2 = ready(sc2);
        refresh(bridge2);
        String rel = waitFor(bridge2, true, 20);
        assertTrue("the check mark was lost after restarting the app: " + rel, rel.contains("\"done\":true"));
        shoot("dlmark-relaunch");

        // a truncated file is not a downloaded surah: cut the very file the app recorded
        File real = file;
        String realPath = js(bridge2, "try{return dlLoad()[reciterSurahURL(" + SURAH + ")]||'';}catch(e){return '';}");
        if (realPath.startsWith("file://")) realPath = realPath.substring(7);
        if (realPath.startsWith("/")) real = new File(realPath);
        RandomAccessFile raf = new RandomAccessFile(real, "rw");
        raf.setLength(120);
        raf.close();
        // the same name can exist in both audio folders: cut every copy, otherwise the
        // check mark is right to stay (a healthy copy really is on the device)
        android.content.Context tc = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File extCopy = new File(new File(tc.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "ashraf"), real.getName());
        File intCopy = new File(new File(tc.getFilesDir(), "ashraf-audio"), real.getName());
        for (File copy : new File[]{extCopy, intCopy}) {
            if (copy.exists()) {
                RandomAccessFile raf2 = new RandomAccessFile(copy, "rw");
                raf2.setLength(120);
                raf2.close();
            }
        }
        assertTrue("could not truncate the file for the corrupt case: " + real.getAbsolutePath(),
                real.length() < 20000);
        refresh(bridge2);
        String corrupt = waitFor(bridge2, false, 10);
        assertTrue("a truncated file still showed a check mark: " + corrupt + " file=" + real.getAbsolutePath()
                + " size=" + real.length()
                + " scan=" + scanInfo(bridge2, js(bridge2, "return reciterSurahURL(" + SURAH + ")||'';")),
                !corrupt.contains("\"done\":true"));
        assertTrue("the broken file stayed in the download record: " + corrupt, !corrupt.contains("\"mapped\":true"));
        shoot("dlmark-corrupt");

        // a missing file is not a downloaded surah either
        assertTrue("could not delete the file for the missing case", file.delete() || !file.exists());
        refresh(bridge2);
        String gone = waitFor(bridge2, false, 8);
        assertTrue("a deleted file still showed a check mark: " + gone, !gone.contains("\"done\":true"));

        // leave the app on the reciter it started with, so other tests see the same app
        js(bridge2, "var p=reciters.find(function(x){return x.id==='" + (firstReciter == null ? "" : firstReciter) + "';});" +
                "if(p){curReciter=p;store.set('reciter',p.id);renderSurahs('');}return 'ok';");
        Thread.sleep(1000);
        sc2.close();
    }
}
