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

/** The downloads screen must label Arabic names and separate the old ayah-by-ayah files. */
@RunWith(AndroidJUnit4.class)
public class DownloadsGroupingTest {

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

    private String async(Bridge bridge, String code) throws Exception {
        js(bridge, "window.__r=null;" + code);
        for (int i = 0; i < 30; i++) {
            Thread.sleep(350);
            String r = js(bridge, "return window.__r;");
            if (r != null && !r.isEmpty() && !"null".equals(r) && !"undefined".equals(r)) return r;
        }
        return "timeout";
    }

    @Test(timeout = 300000)
    public void oldFilesAreGroupedAndNewOnesUseArabicNames() throws Exception {
        ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class);
        final Bridge[] holder = new Bridge[1];
        sc.onActivity(a -> holder[0] = a.getBridge());
        Bridge bridge = holder[0];
        if (bridge == null) fail("no bridge");

        String ready = "no";
        for (int i = 0; i < 40; i++) {
            Thread.sleep(1500);
            ready = js(bridge, "return (typeof audioKeys==='function' && typeof playQueue==='function')?'yes':'no';");
            if ("yes".equals(ready)) break;
        }
        assertTrue("web layer never became ready: " + ready, "yes".equals(ready));

        // two fake entries: one old ayah file, one full-surah file
        String seed = js(bridge,
                "var m=dlLoad();" +
                "m['https://everyayah.com/data/ahmed_ibn_ali_al_ajamy_128kbps/002001.mp3']='/storage/emulated/0/Download/002001.mp3';" +
                "m['https://cdn.mp3quran.net/audio/mishary-alafasy/r1/002.mp3']='/storage/emulated/0/Download/002.mp3';" +
                "dlSave();return 'seeded';");
        assertTrue("seed: " + seed, "seeded".equals(seed));

        String purged = async(bridge,
                "purgeLegacyDownloads().then(function(n){window.__r=JSON.stringify({purged:n});});");
        android.util.Log.i("SWEEP", "purged=" + purged);
        assertTrue("legacy files were not purged: " + purged, purged.contains("\"purged\":1"));

        String res = async(bridge,
                "showView('downloads');" +
                "var tab=document.querySelector('.tab[data-view=\\\"downloads\\\"]');if(tab)tab.click();" +
                "setTimeout(function(){" +
                "var legacy=document.querySelector('#dlList .dlg.legacy');" +
                "var purge=document.querySelector('#dlList button[data-purge]');" +
                "var heads=Array.prototype.map.call(document.querySelectorAll('#dlList .dlg-head h3'),function(h){return h.textContent;});" +
                "var titles=Array.prototype.map.call(document.querySelectorAll('#dlList li[data-url] .row-title'),function(t){return t.textContent;});" +
                "var dels=document.querySelectorAll('#dlList button[data-del]').length;" +
                "window.__r=JSON.stringify({legacy:!!legacy,purge:!!purge,heads:heads,titles:titles,dels:dels});" +
                "},1500);");
        assertTrue("no result: " + res, res != null && res.startsWith("{"));
        assertTrue("old files still shown after purge: " + res, res.contains("\"legacy\":false"));
        assertTrue("a purge button should not be needed: " + res, res.contains("\"purge\":false"));
        assertTrue("reciter not in Arabic: " + res, res.contains("مشاري"));
        assertTrue("quran group missing: " + res, res.contains("القرآن — مشاري"));
        assertTrue("surah title not in Arabic: " + res, res.contains("سورة البقرة"));
        assertTrue("no delete button on the row: " + res, res.contains("\"dels\":0") == false);

        js(bridge, "var m=dlLoad();delete m['https://everyayah.com/data/ahmed_ibn_ali_al_ajamy_128kbps/002001.mp3'];delete m['https://cdn.mp3quran.net/audio/mishary-alafasy/r1/002.mp3'];dlSave();return 'clean';");
    }
}
