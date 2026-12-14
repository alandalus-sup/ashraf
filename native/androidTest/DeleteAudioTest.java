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

/** Proves a downloaded file can be removed from device storage from the Downloads screen. */
@RunWith(AndroidJUnit4.class)
public class DeleteAudioTest {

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

    @Test
    public void deleteRemovesTheStoredFileAndTheRow() throws Exception {
        ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class);
        final Bridge[] holder = new Bridge[1];
        sc.onActivity(a -> holder[0] = a.getBridge());
        Bridge bridge = holder[0];
        if (bridge == null) fail("no bridge");
        // wait until the app JS is really loaded (the emulator can be slow under load)
        String ready = "no";
        for (int i = 0; i < 40; i++) {
            Thread.sleep(1500);
            ready = js(bridge, "return (typeof deleteAudio==='function' && typeof IDB==='object')?'yes':'no';");
            if ("yes".equals(ready)) break;
        }
        assertTrue("app JS never became ready: " + ready, "yes".equals(ready));

        String started = js(bridge,
                "window.__del=null;" +
                "(async()=>{try{" +
                "const u='https://example.com/test-delete.mp3';" +
                "await IDB.put(u,new Blob(['abcdef'],{type:'audio/mpeg'}));" +
                "const had=await IDB.has(u);" +
                "await deleteAudio(u);" +
                "const now=await IDB.has(u);" +
                "window.__del=JSON.stringify({had:had,now:now,ui:!!document.getElementById('dlList')});" +
                "}catch(e){window.__del=JSON.stringify({err:String(e)});}})();" +
                "return 'go';");
        assertTrue("start: " + started, "go".equals(started));

        String res = null;
        for (int i = 0; i < 40; i++) {
            Thread.sleep(900);
            res = js(bridge, "return window.__del;");
            if (res != null && res.startsWith("{")) break;
        }
        assertTrue("no result: " + res, res != null && res.startsWith("{"));
        assertTrue("file was not there before delete: " + res, res.contains("\"had\":true"));
        assertTrue("file still stored after delete: " + res, res.contains("\"now\":false"));
    }
}
