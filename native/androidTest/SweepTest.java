package com.alandalus.ashraf;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.getcapacitor.Bridge;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Walks every screen and panel, and reports anything that is blank, inactive or throws in the console. */
@RunWith(AndroidJUnit4.class)
public class SweepTest {

    private static final String[] VIEWS = {
            "home", "library", "quran", "bukhari", "seerah", "adhan", "ruqyah", "radio",
            "qibla", "adhkar", "downloads", "lessons", "more"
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

    /** Runs code that assigns window.__r asynchronously, then reads it back. */
    private String async(Bridge bridge, String code) throws Exception {
        js(bridge, "window.__r=null;" + code);
        for (int i = 0; i < 25; i++) {
            Thread.sleep(350);
            String r = js(bridge, "return window.__r;");
            if (r != null && !r.isEmpty() && !"null".equals(r) && !"undefined".equals(r)) return r;
        }
        return "timeout";
    }

    private void log(String line) {
        android.util.Log.i("SWEEP", line);
    }

    @Test(timeout = 300000)
    public void everyScreenRenders() throws Exception {
        ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class);
        final Bridge[] holder = new Bridge[1];
        sc.onActivity(a -> holder[0] = a.getBridge());
        Bridge bridge = holder[0];
        if (bridge == null) fail("no bridge");

        String ready = "no";
        for (int i = 0; i < 40; i++) {
            Thread.sleep(1500);
            ready = js(bridge, "return (typeof showView==='function' && typeof renderAudioLibrary==='function')?'yes':'no';");
            if ("yes".equals(ready)) break;
        }
        assertTrue("web layer never became ready: " + ready, "yes".equals(ready));

        js(bridge, "window.__errs=[];" +
                "window.addEventListener('error',function(e){try{window.__errs.push('ERR '+e.message);}catch(x){}});" +
                "window.addEventListener('unhandledrejection',function(e){try{window.__errs.push('REJ '+(e.reason&&e.reason.message||e.reason));}catch(x){}});" +
                "var _ce=console.error;console.error=function(){try{window.__errs.push('CE '+Array.prototype.join.call(arguments,' '));}catch(x){};return _ce.apply(console,arguments);};" +
                "return 'ok';");

        List<String> problems = new ArrayList<>();
        for (String v : VIEWS) {
            String r = async(bridge,
                    "showView('" + v + "');" +
                    "setTimeout(function(){" +
                    "var el=document.querySelector('#v-" + v + "');" +
                    "var kids=el?el.querySelectorAll('li,.card,.adh-card,.row-title,.lsn-card,.pg-item,canvas,.mushaf').length:0;" +
                    "window.__r=JSON.stringify({active:!!el&&el.classList.contains('active'),h:el?el.offsetHeight:0,kids:kids,txt:el?el.innerText.trim().length:0});" +
                    "},800);");
            log("VIEW " + v + " => " + r);
            boolean ok = r.contains("\"active\":true") && r.contains("\"h\":0") == false && (r.contains("\"kids\":0") == false || !r.contains("\"txt\":0"));
            if (!ok) problems.add(v + " => " + r);
        }

        // segment panels
        String[][] segs = {{"qSeg", "list"}, {"qSeg", "mushaf"}, {"qSeg", "hifz"}, {"srSeg", "badr"}, {"srSeg", "hisham"}};
        for (String[] sg : segs) {
            String r = async(bridge,
                    "showView('" + (sg[0].equals("qSeg") ? "quran" : "seerah") + "');" +
                    "var b=document.querySelector('#" + sg[0] + " .seg-btn[data-p=\"" + sg[1] + "\"],#" + sg[0] + " .seg-btn[data-s=\"" + sg[1] + "\"]');" +
                    "if(!b){window.__r='no-button';return;}" +
                    "b.click();" +
                    "setTimeout(function(){" +
                    "var p=document.querySelector('#v-'+(\"" + sg[0] + "\".indexOf('qSeg')===0?'quran':'seerah')+' .qpanel.active');" +
                    "window.__r=JSON.stringify({id:p?p.id:'none',h:p?p.offsetHeight:0,kids:p?p.querySelectorAll('li,.adh-card,.mushaf').length:0});" +
                    "},800);");
            log("SEG " + sg[0] + "/" + sg[1] + " => " + r);
            if (!r.contains("\"h\":0")) continue;
            problems.add("segment " + sg[0] + "/" + sg[1] + " empty => " + r);
        }

        String errs = js(bridge, "return JSON.stringify(window.__errs||[]);");
        log("CONSOLE => " + errs);

        for (String p : problems) log("PROBLEM " + p);
        assertTrue("screens with problems: " + problems + " | console: " + errs,
                problems.isEmpty() && ("[]".equals(errs) || errs.isEmpty()));
    }
}
