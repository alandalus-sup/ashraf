package com.alandalus.ashraf;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.getcapacitor.Bridge;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Proves the adhan pauses what was playing and resumes it from the same spot afterwards. */
@RunWith(AndroidJUnit4.class)
public class AdhanResumeTest {

    private static final String URL = "https://cdn.mp3quran.net/audio/islam-sobhi/r1/001.mp3";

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
        return v.replace("\\\"", "\"");
    }

    @Test(timeout = 300000)
    public void adhanPausesAndResumesTheSameTrack() throws Exception {
        ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class);
        final Bridge[] holder = new Bridge[1];
        sc.onActivity(a -> holder[0] = a.getBridge());
        Bridge bridge = holder[0];
        if (bridge == null) fail("no bridge");
        Thread.sleep(10000);

        // force the web player so positions are readable from JS
        js(bridge, "try{window.NAudio.granted=false;window.NAudio.active=false;}catch(e){} return 'ok';");

        String start = js(bridge,
                "if(typeof playQueue!=='function')return 'no-playQueue';" +
                "playQueue([{url:'" + URL + "',title:'اختبار',sub:'اختبار'}],0,{section:'quran',repeat:0,pause:0});" +
                "return 'started';");
        assertTrue("start: " + start, "started".equals(start));
        Thread.sleep(6000);

        js(bridge, "try{audio.currentTime=12;}catch(e){} return 'seek';");
        Thread.sleep(2000);

        String before = js(bridge, "return JSON.stringify({sec:P.section,pos:audio.currentTime,playing:!audio.paused});");
        assertTrue("before: " + before, before.contains("\"sec\":\"quran\""));

        js(bridge, "try{playAdhan(0);}catch(e){} return 'adhan';");
        Thread.sleep(5000);
        String during = js(bridge, "return JSON.stringify({sec:P.section,pos:audio.currentTime});");
        assertTrue("adhan did not take over: " + during, during.contains("\"sec\":\"adhan\""));

        js(bridge, "try{faceDownStopAdhan();}catch(e){} return 'resume';");
        Thread.sleep(4000);
        String after = js(bridge, "return JSON.stringify({sec:P.section,pos:audio.currentTime,playing:!audio.paused});");
        assertTrue("did not resume the previous track: " + after, after.contains("\"sec\":\"quran\""));

        double pos = -1;
        try {
            int i = after.indexOf("\"pos\":");
            int j = after.indexOf(',', i);
            if (j < 0) j = after.indexOf('}', i);
            pos = Double.parseDouble(after.substring(i + 6, j).trim());
        } catch (Exception ignored) {
        }
        assertTrue("resumed at the wrong position: " + after, pos >= 10.0);
    }
}
