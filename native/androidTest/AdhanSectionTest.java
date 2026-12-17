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
 * The adhan section has to let the listener pick a muezzin, remember the pick,
 * and look like the rest of the app: a card with the chosen voice and rows with
 * the same four round buttons.
 */
@RunWith(AndroidJUnit4.class)
public class AdhanSectionTest {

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

    @Test(timeout = 300000)
    public void theMuezzinCanBeChosen() throws Exception {
        ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class);
        final Bridge[] holder = new Bridge[1];
        sc.onActivity(a -> holder[0] = a.getBridge());
        Bridge bridge = holder[0];
        if (bridge == null) fail("no bridge");
        String ready = "no";
        for (int i = 0; i < 40; i++) {
            Thread.sleep(1500);
            ready = js(bridge, "return (typeof renderAdhan==='function' && typeof adhan!=='undefined' && adhan.length)?'yes':'no';");
            if ("yes".equals(ready)) break;
        }
        assertTrue("the adhan section never became ready: " + ready, "yes".equals(ready));
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .executeShellCommand("cmd statusbar collapse");
        Thread.sleep(1000);

        String state = js(bridge,
                "showView('adhan');renderAdhan();window.scrollTo(0,0);" +
                "var sel=document.querySelector('#adhanPick');" +
                "var rows=document.querySelectorAll('#adhanRows li[data-ai]');" +
                "var acts=document.querySelectorAll('#adhanRows li[data-ai] .act');" +
                "return JSON.stringify({options:sel?sel.options.length:0,rows:rows.length,acts:acts.length," +
                "hero:!!document.querySelector('#adhanHero'),name:(document.querySelector('#adhanName')||{}).textContent||''});");
        assertTrue("the muezzin picker is missing: " + state, state.contains("\"options\":16"));
        assertTrue("the adhan rows are missing: " + state, state.contains("\"rows\":16"));
        assertTrue("the adhan rows do not carry four action buttons: " + state, state.contains("\"acts\":64"));
        assertTrue("the adhan card is missing: " + state, state.contains("\"hero\":true"));
        Thread.sleep(1200);
        shoot("adhan");

        String picked = js(bridge,
                "var sel=document.querySelector('#adhanPick');sel.value='3';" +
                "sel.dispatchEvent(new Event('change',{bubbles:true}));" +
                "return JSON.stringify({idx:store.get('adhanIdx',0)," +
                "name:(document.querySelector('#adhanName')||{}).textContent||''," +
                "inSettings:(document.querySelector('#adhanSel')||{}).value||''});");
        assertTrue("the chosen muezzin was not remembered: " + picked, picked.contains("\"idx\":3"));
        assertTrue("the settings picker did not follow the section: " + picked, picked.contains("\"inSettings\":\"3\""));
        Thread.sleep(1000);
        shoot("adhan-picked");

        js(bridge, "store.set('adhanIdx',0);renderAdhan();return 'ok';");
        sc.close();
    }
}
