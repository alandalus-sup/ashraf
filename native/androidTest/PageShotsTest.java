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

/** Captures every screen of the app so each one can be looked at after the redesign. */
@RunWith(AndroidJUnit4.class)
public class PageShotsTest {

    private static final String[] VIEWS = {
            "home", "library", "quran", "bukhari", "seerah", "adhan", "ruqyah", "radio",
            "qibla", "adhkar", "downloads", "lessons", "more", "playlist"
    };

    private String js(Bridge bridge, String code) throws Exception {
        final String[] out = new String[1];
        final CountDownLatch latch = new CountDownLatch(1);
        bridge.getActivity().runOnUiThread(() -> bridge.getWebView().evaluateJavascript(
                "(function(){" + code + "})()",
                value -> {
                    out[0] = value;
                    latch.countDown();
                }));
        latch.await(40, TimeUnit.SECONDS);
        String v = out[0] == null ? "" : out[0];
        if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) v = v.substring(1, v.length() - 1);
        return v.replace("\\\"", "\"").replace("\\n", " ");
    }

    private void shoot(String name) throws Exception {
        ParcelFileDescriptor pfd = InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .executeShellCommand("screencap -p /sdcard/Download/" + name + ".png");
        if (pfd != null) pfd.close();
        Thread.sleep(900);
    }

    @Test(timeout = 300000)
    public void capturesEveryScreen() throws Exception {
        ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class);
        final Bridge[] holder = new Bridge[1];
        sc.onActivity(a -> holder[0] = a.getBridge());
        Bridge bridge = holder[0];
        if (bridge == null) fail("no bridge");

        String ready = "no";
        for (int i = 0; i < 40; i++) {
            Thread.sleep(1500);
            ready = js(bridge, "return (typeof showView==='function' && typeof renderSurahs==='function')?'yes':'no';");
            if ("yes".equals(ready)) break;
        }
        assertTrue("web layer never became ready: " + ready, "yes".equals(ready));
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .executeShellCommand("cmd statusbar collapse");
        Thread.sleep(1500);

        String ram = js(bridge, "showView('home');var t=document.querySelector('#ramTimer');return t?(t.textContent||''):'';");
        assertTrue("the Ramadan countdown is missing on the home screen: " + ram, ram.trim().length() > 3);
        assertTrue("the Ramadan countdown shows no numbers: " + ram,
                ram.matches(".*[0-9٠-٩].*"));

        for (String v : VIEWS) {
            String shown = js(bridge, "try{showView('" + v + "');window.scrollTo(0,0);return document.querySelector('.view.active')?document.querySelector('.view.active').id:'none';}catch(e){return 'ERR '+e.message;}");
            Thread.sleep(1200);
            shoot("pg-" + v);
            android.util.Log.i("PAGES", v + " -> " + shown);
        }

        // the two panels inside the quran screen, then the hifz screen from its own card
        String[] panels = {"list", "mushaf"};
        for (String p : panels) {
            js(bridge, "showView('quran');var b=document.querySelector('#qSeg [data-p=\"" + p + "\"]');if(b)b.click();window.scrollTo(0,0);return 'ok';");
            Thread.sleep(1500);
            shoot("pg-quran-" + p);
        }
        js(bridge, "showView('quran');var b=document.querySelector('#qSeg [data-p=\"list\"]');if(b)b.click();return 'ok';");
        // no memorisation screen any more: the tabs are القراء and المصحف only
        String tabs = js(bridge, "return String(document.querySelectorAll('#qSeg .seg-btn').length);");
        assertTrue("the quran tab strip still has extra tabs: " + tabs, "2".equals(tabs.trim()));
    }
}
