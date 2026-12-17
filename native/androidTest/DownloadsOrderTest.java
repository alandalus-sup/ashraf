package com.alandalus.ashraf;

import android.content.Context;
import android.os.Environment;
import android.os.ParcelFileDescriptor;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.getcapacitor.Bridge;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The download lists have to read in their natural order - surahs in mushaf
 * order, not the order they were downloaded and not alphabetically - and the
 * queue built from that list has to keep the same order when it moves on.
 */
@RunWith(AndroidJUnit4.class)
public class DownloadsOrderTest {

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
        Thread.sleep(1200);
    }

    private File makeFile(String hash) throws Exception {
        File dir = new File(ctx().getExternalFilesDir(Environment.DIRECTORY_MUSIC), "ashraf");
        if (!dir.exists()) dir.mkdirs();
        File f = new File(dir, hash + ".mp3");
        FileOutputStream out = new FileOutputStream(f);
        byte[] b = new byte[30000];
        b[0] = 'I'; b[1] = 'D'; b[2] = '3'; b[3] = 4;
        out.write(b);
        out.close();
        return f;
    }

    @Test(timeout = 300000)
    public void downloadsReadInMushafOrderAndTheQueueFollows() throws Exception {
        ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class);
        final Bridge[] holder = new Bridge[1];
        sc.onActivity(a -> holder[0] = a.getBridge());
        Bridge bridge = holder[0];
        if (bridge == null) fail("no bridge");
        String ready = "no";
        for (int i = 0; i < 40; i++) {
            Thread.sleep(1500);
            ready = js(bridge, "return (typeof renderDownloads==='function' && typeof urlHash==='function')?'yes':'no';");
            if ("yes".equals(ready)) break;
        }
        assertTrue("web layer never became ready: " + ready, "yes".equals(ready));
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .executeShellCommand("cmd statusbar collapse");
        Thread.sleep(1000);

        // the same reciter, downloaded out of order
        String base = "https://cdn.mp3quran.net/audio/ahmad-ajmi/r1/";
        String[] surahs = {"112", "002", "018"};
        StringBuilder seed = new StringBuilder("var m=dlLoad();");
        for (String s : surahs) {
            String url = base + s + ".mp3";
            String hash = js(bridge, "return urlHash('" + url + "');");
            File f = makeFile(hash);
            assertTrue("could not write the file", f.length() > 20000);
            seed.append("m['").append(url).append("']='").append(f.getAbsolutePath()).append("';");
        }
        // a bukhari book and a seerah episode, also out of order
        String bk = "https://archive.org/download/Bukhari/002-book.mp3";
        String sr = "https://archive.org/download/alsiyrat_alnabawiat_liabn_hisham/005-ep.mp3";
        for (String u : new String[]{bk, sr}) {
            String hash = js(bridge, "return urlHash('" + u + "');");
            File f = makeFile(hash);
            seed.append("m['").append(u).append("']='").append(f.getAbsolutePath()).append("';");
        }
        seed.append("dlSave();dlDiskInvalidate();return 'ok';");
        js(bridge, seed.toString());

        js(bridge, "showView('downloads');return 'ok';");
        String order = "";
        for (int i = 0; i < 12; i++) {
            Thread.sleep(1200);
            js(bridge, "renderDownloads();return 'ok';");
            order = js(bridge, "return Array.prototype.map.call(document.querySelectorAll('#dlList li[data-url]')," +
                    "function(li){return li.dataset.url;}).join('|');");
            if (order.contains("112.mp3") && order.contains("002.mp3")) break;
        }
        shoot("dl-order");

        int i2 = order.indexOf("002.mp3");
        int i18 = order.indexOf("018.mp3");
        int i112 = order.indexOf("112.mp3");
        assertTrue("the surahs are not in mushaf order: " + order, i2 >= 0 && i18 > i2 && i112 > i18);

        // the queue built from that list keeps the same order when it moves on
        String moved = js(bridge,
                "var rows=[].slice.call(document.querySelectorAll('#dlList li[data-url]'));" +
                "if(rows.length<2)return 'few-rows';" +
                "rows[0].click();" +
                "var first=(P.items[P.i]||{}).url||'';" +
                "next(true);" +
                "var second=(P.items[P.i]||{}).url||'';" +
                "return JSON.stringify({first:first,second:second,i:P.i});");
        assertTrue("the queue did not move to the next item: " + moved, moved.contains("\"i\":1"));
        assertTrue("the queue is not following the list order: " + moved,
                moved.contains("002.mp3") || moved.contains("018.mp3"));

        js(bridge, "var m=dlLoad();delete m['" + base + "112.mp3'];delete m['" + base + "002.mp3'];" +
                "delete m['" + base + "018.mp3'];delete m['" + bk + "'];delete m['" + sr + "'];dlSave();" +
                "try{var s=document.querySelector('#player');if(s&&!s.hidden){document.querySelector('#pClose').click();}}catch(e){}return 'ok';");
        sc.close();
    }
}
