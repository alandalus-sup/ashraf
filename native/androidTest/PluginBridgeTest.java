package com.alandalus.ashraf;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.getcapacitor.Bridge;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/** Proves the custom plugins are reachable from the web layer inside the real app. */
@RunWith(AndroidJUnit4.class)
public class PluginBridgeTest {

    @Test(timeout = 300000)
    public void downloaderAndPlayerAreExposedToTheWebView() throws Exception {
        ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class);
        final String[] result = new String[1];
        final CountDownLatch latch = new CountDownLatch(1);
        sc.onActivity(act -> {
            Bridge bridge = act.getBridge();
            assertNotNull("bridge", bridge);
            new Thread(() -> {
                try {
                    Thread.sleep(6000);
                } catch (InterruptedException ignored) {
                }
                act.runOnUiThread(() -> bridge.getWebView().evaluateJavascript(
                        "(function(){try{var P=window.Capacitor&&window.Capacitor.Plugins;return JSON.stringify({d:!!(P&&P.Downloader&&P.Downloader.enqueue),a:!!(P&&P.AudioPlayer&&P.AudioPlayer.start),native:!!(window.Capacitor&&window.Capacitor.isNativePlatform&&window.Capacitor.isNativePlatform())});}catch(e){return 'ERR '+e}})()",
                        value -> {
                            result[0] = value;
                            latch.countDown();
                        }));
            }).start();
        });
        latch.await(40, TimeUnit.SECONDS);
        String v = result[0] == null ? "" : result[0];
        // evaluateJavascript returns a JSON-encoded string: "{\"d\":true,...}"
        assertEquals("plugin bridge: " + v, true, v.contains("\\\"d\\\":true") || v.contains("\"d\":true"));
        assertEquals("audio bridge: " + v, true, v.contains("\\\"a\\\":true") || v.contains("\"a\":true"));
    }
}
