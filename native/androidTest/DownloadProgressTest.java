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

/** The row must show a live percentage while downloading, then the check mark. */
@RunWith(AndroidJUnit4.class)
public class DownloadProgressTest {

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

    @Test(timeout = 300000)
    public void rowShowsPercentThenCheckMark() throws Exception {
        ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class);
        final Bridge[] holder = new Bridge[1];
        sc.onActivity(a -> holder[0] = a.getBridge());
        Bridge bridge = holder[0];
        if (bridge == null) fail("no bridge");

        String ready = "no";
        for (int i = 0; i < 40; i++) {
            Thread.sleep(1500);
            ready = js(bridge, "return (typeof paintDlProgress==='function' && typeof dlBtnFor==='function')?'yes':'no';");
            if ("yes".equals(ready)) break;
        }
        assertTrue("web layer never became ready: " + ready, "yes".equals(ready));

        String wiring = js(bridge,
                "showView('quran');" +
                "var b=document.querySelector('#surahList li .act.dl');" +
                "if(!b)return 'no-button';" +
                "return JSON.stringify({url:b.dataset.url||'',found:!!dlBtnFor(b.dataset.url||'')});");
        assertTrue("surah row has no real download url: " + wiring,
                wiring.contains("http") && wiring.contains(".mp3") && wiring.contains("\"found\":true"));

        String step = js(bridge,
                "var b=document.querySelector('#surahList li .act.dl');" +
                "var num=document.querySelector('#surahList li .num');" +
                "var numLabel=num?num.textContent:'';" +
                "paintDlProgress(b,42);" +
                "var mid={txt:b.textContent.trim(),pct:b.dataset.pct||'',busy:b.classList.contains('busy'),num:num?num.textContent:'',numProg:!!(num&&num.classList.contains('prog'))};" +
                "paintDlProgress(b,100);" +
                "var end={pct:b.dataset.pct||''};" +
                "paintDlBtn(b,true);" +
                "var done={aria:b.getAttribute('aria-label')||'',done:b.classList.contains('done'),txt:b.textContent.trim(),num:num?num.textContent:'',numProg:!!(num&&num.classList.contains('prog')),numLabel:numLabel};" +
                "return JSON.stringify({mid:mid,end:end,done:done,restored:done.num===numLabel});");
        assertTrue("no percentage in the row: " + step, step.contains("42%"));
        assertTrue("the surah circle does not show the download percentage: " + step,
                step.contains("\"numProg\":true"));
        assertTrue("percentage did not reach the cap: " + step, step.contains("\"pct\":\"99\""));
        assertTrue("check mark missing after finishing: " + step,
                step.contains("متحمّل على الجهاز") && step.contains("\"done\":true"));
        assertTrue("the circle did not go back to the surah number after the download: " + step,
                step.contains("\"numProg\":false") && step.contains("\"restored\":true"));
    }
}
