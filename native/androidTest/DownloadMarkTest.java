package com.alandalus.ashraf;

import android.os.ParcelFileDescriptor;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.getcapacitor.Bridge;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * A downloaded surah has to show a check mark in its row, and that mark has to
 * come from the file on the device: it survives an app restart, and it drops
 * back to the download arrow when the file is missing or truncated.
 */
@RunWith(AndroidJUnit4.class)
public class DownloadMarkTest {

    private static final int SURAH = 112;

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

    private void shell(String cmd) {
        try {
            ParcelFileDescriptor p = InstrumentationRegistry.getInstrumentation().getUiAutomation()
                    .executeShellCommand(cmd);
            if (p != null) p.close();
        } catch (Throwable ignored) {
        }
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

    private Bridge ready(ActivityScenario<MainActivity> sc) throws Exception {
        final Bridge[] holder = new Bridge[1];
        sc.onActivity(a -> holder[0] = a.getBridge());
        Bridge bridge = holder[0];
        if (bridge == null) fail("no bridge");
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

    @Test
    public void downloadedSurahShowsCheckFromTheFileItself() throws Exception {
        ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class);
        Bridge bridge = ready(sc);

        // start clean: no file, no record -> the row must show the download arrow
        js(bridge, "var u=reciterSurahURL(" + SURAH + ");window.__u=u;" +
                "deleteAudio(u).then(function(){dlDiskInvalidate();return markSurahs();});return 'ok';");
        Thread.sleep(3000);
        String before = waitFor(bridge, false, 8);
        assertTrue("a row with no file on disk must not show ✓: " + before, !before.contains("\"done\":true"));
        assertTrue("the ✓ badge showed without a file: " + before, !before.contains("\"badge\":true"));
        js(bridge, "var li=document.getElementById('sr-" + SURAH + "');if(li)li.scrollIntoView({block:'center'});return 'ok';");
        Thread.sleep(900);
        shoot("dlmark-before");

        // a real download through the app's own button
        String clicked = js(bridge,
                "var li=document.getElementById('sr-" + SURAH + "');var b=li&&li.querySelector('.act.dl');" +
                "if(!b)return 'no-button';b.click();return 'clicked';");
        assertTrue("no download button in the row: " + clicked, "clicked".equals(clicked));

        String after = waitFor(bridge, true, 90);
        assertTrue("the surah was downloaded but the row never showed ✓: " + after, after.contains("\"done\":true"));
        assertTrue("✓ appeared but the file is not registered: " + after, after.contains("\"mapped\":true"));
        assertTrue("the ✓ badge next to the name is still hidden: " + after, after.contains("\"badge\":true"));
        assertTrue("the button still says download: " + after, after.contains("متحمّل"));
        js(bridge, "var li=document.getElementById('sr-" + SURAH + "');if(li)li.scrollIntoView({block:'center'});return 'ok';");
        Thread.sleep(900);
        shoot("dlmark-after");

        String filePath = js(bridge, "try{return dlLoad()[reciterSurahURL(" + SURAH + ")]||'';}catch(e){return '';}");
        assertTrue("no path recorded for the downloaded file", filePath.length() > 5);

        // close the app and open it again: ✓ has to come back from the file itself
        sc.close();
        Thread.sleep(2500);
        ActivityScenario<MainActivity> sc2 = ActivityScenario.launch(MainActivity.class);
        Bridge bridge2 = ready(sc2);
        String rel = waitFor(bridge2, true, 20);
        assertTrue("✓ was lost after restarting the app: " + rel, rel.contains("\"done\":true"));
        js(bridge2, "var li=document.getElementById('sr-" + SURAH + "');if(li)li.scrollIntoView({block:'center'});return 'ok';");
        Thread.sleep(900);
        shoot("dlmark-relaunch");

        // a truncated file is not a downloaded surah
        shell("truncate -s 120 '" + filePath + "'");
        Thread.sleep(1500);
        js(bridge2, "dlDiskInvalidate();markSurahs();return 'ok';");
        String corrupt = waitFor(bridge2, false, 10);
        assertTrue("a truncated file still showed ✓: " + corrupt, !corrupt.contains("\"done\":true"));
        assertTrue("the broken file stayed in the download record: " + corrupt, !corrupt.contains("\"mapped\":true"));
        js(bridge2, "var li=document.getElementById('sr-" + SURAH + "');if(li)li.scrollIntoView({block:'center'});return 'ok';");
        Thread.sleep(900);
        shoot("dlmark-corrupt");

        // a missing file is not a downloaded surah either
        shell("rm -f '" + filePath + "'");
        Thread.sleep(1200);
        js(bridge2, "dlDiskInvalidate();markSurahs();return 'ok';");
        String gone = waitFor(bridge2, false, 8);
        assertTrue("a deleted file still showed ✓: " + gone, !gone.contains("\"done\":true"));
        sc2.close();
    }
}
