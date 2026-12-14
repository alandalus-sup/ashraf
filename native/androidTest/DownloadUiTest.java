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

/**
 * Drives the real web layer: starts a download through the app's own downloadFile(),
 * then checks the file is registered locally and shows up in the app's Downloads view.
 */
@RunWith(AndroidJUnit4.class)
public class DownloadUiTest {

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
        if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) {
            v = v.substring(1, v.length() - 1);
        }
        return v;
    }

    @Test(timeout = 300000)
    public void downloadedFileShowsUpInTheDownloadsView() throws Exception {
        ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class);
        final Bridge[] holder = new Bridge[1];
        sc.onActivity(a -> holder[0] = a.getBridge());
        Bridge bridge = holder[0];
        if (bridge == null) fail("no bridge");

        // wait for the web app to finish booting
        Thread.sleep(10000);

        String started = js(bridge,
                "if(typeof downloadFile!=='function')return 'no-downloadFile';" +
                "window.__dlState='running';" +
                "downloadFile('" + URL + "').then(function(n){window.__dlState='ok '+n;})" +
                ".catch(function(e){window.__dlState='err '+((e&&e.message)||e);});" +
                "return 'started';");
        assertTrue("start: " + started, "started".equals(started));

        String state = "";
        String stored = "";
        for (int i = 0; i < 100; i++) {
            state = js(bridge, "return window.__dlState||'';");
            if (state.startsWith("ok")) break;
            if (state.startsWith("err")) fail("download error: " + state);
            Thread.sleep(3000);
        }
        assertTrue("download did not finish: " + state, state.startsWith("ok"));

        stored = js(bridge, "try{var m=JSON.parse(localStorage.getItem('ashraf.dlmap')||'{}');return m['" + URL + "']||'';}catch(e){return '';}");
        assertTrue("not registered locally: '" + stored + "'", stored.length() > 5);

        js(bridge, "var t=document.querySelector('.tab[data-view=\"downloads\"]');if(t)t.click();return 'ok';");
        Thread.sleep(4000);
        String rows = js(bridge, "return String(document.querySelectorAll('#dlList li').length);");
        int n = 0;
        try {
            n = Integer.parseInt(rows.trim());
        } catch (Exception ignored) {
        }
        assertTrue("downloads list empty (rows='" + rows + "')", n > 0);
    }
}
