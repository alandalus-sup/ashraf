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

/** Opens the reciter page and captures it, so the design can actually be looked at. */
@RunWith(AndroidJUnit4.class)
public class ReciterPageScreenshotTest {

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
        Thread.sleep(1500);
    }

    @Test(timeout = 300000)
    public void capturesTheReciterPage() throws Exception {
        ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class);
        final Bridge[] holder = new Bridge[1];
        sc.onActivity(a -> holder[0] = a.getBridge());
        Bridge bridge = holder[0];
        if (bridge == null) fail("no bridge");

        String ready = "no";
        for (int i = 0; i < 40; i++) {
            Thread.sleep(1500);
            ready = js(bridge, "return (typeof renderSurahs==='function' && typeof reciters!=='undefined' && reciters.length)?'yes':'no';");
            if ("yes".equals(ready)) break;
        }
        assertTrue("web layer never became ready: " + ready, "yes".equals(ready));
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .executeShellCommand("cmd statusbar collapse");
        Thread.sleep(1500);

        String hero = js(bridge,
                "showView('quran');" +
                "var r=reciters.find(function(x){return x.id==='maher';})||reciters[0];" +
                "curReciter=r;store.set('reciter',r.id);renderSurahs('');" +
                "window.scrollTo(0,0);" +
                "var h=document.querySelector('.rec-hero');" +
                "return JSON.stringify({hero:!!h," +
                "name:(document.querySelector('#reciterName')||{}).textContent||''," +
                "rows:document.querySelectorAll('#surahList li').length," +
                "bio:(((document.querySelector('#recBio')||{}).textContent)||'').length," +
                "acts:document.querySelectorAll('#surahList li .act').length," +
                "rewaya:(document.querySelector('#recRewaya')||{}).textContent||''});");
        assertTrue("reciter hero missing: " + hero, hero.contains("\"hero\":true"));
        assertTrue("no surah rows: " + hero, !hero.contains("\"rows\":0"));
        assertTrue("bio is empty: " + hero, !hero.contains("\"bio\":0"));
        assertTrue("surah rows lost their action buttons: " + hero, !hero.contains("\"acts\":0"));
        Thread.sleep(1500);
        shoot("reciter-top");

        js(bridge, "var b=document.querySelector('#recMore');if(b)b.click();window.scrollTo(0,430);return 'ok';");
        Thread.sleep(1500);
        shoot("reciter-rows");

        // a download in progress: the percentage has to sit inside the surah circle
        String prog = js(bridge,
                "var li=document.querySelector('#surahList li[data-n=\"18\"]')||document.querySelector('#surahList li');" +
                "if(!li)return 'no-row';" +
                "var b=li.querySelector('.act.dl');" +
                "paintDlProgress(b,42);" +
                "var num=li.querySelector('.num');" +
                "window.scrollTo(0,430);" +
                "return JSON.stringify({num:num?num.textContent:'',prog:!!(num&&num.classList.contains('prog'))});");
        assertTrue("download percentage did not land in the surah circle: " + prog,
                prog.contains("\"prog\":true"));
        Thread.sleep(1200);
        shoot("reciter-download");

        // the reciter picker: grouped, with a count per reciter, and searchable
        String sheet = js(bridge,
                "var chip=document.querySelector('#reciterChip');if(chip)chip.click();" +
                "var sh=document.querySelector('#sheet');if(sh)sh.hidden=false;" +
                "if(sh){sh.style.animation='none';var pn=sh.querySelector('.sheet-panel');if(pn)pn.style.animation='none';}" +
                "renderReciters('');window.scrollTo(0,0);" +
                "return JSON.stringify({heads:document.querySelectorAll('#reciterList .rg-head').length," +
                "rows:document.querySelectorAll('#reciterList li[data-id]').length," +
                "disp:sh?getComputedStyle(sh).display:'none'," +
                "rect:sh?JSON.stringify(sh.getBoundingClientRect()):'none'," +
                "top:sh&&sh.contains(document.elementFromPoint(160,400))?'sheet':'other'," +
                "sub:((document.querySelector('#reciterList li[data-id] .row-sub')||{}).textContent)||''});");
        assertTrue("the reciter picker is not grouped: " + sheet, sheet.contains("\"heads\":2"));
        assertTrue("the reciter picker lost its rows: " + sheet, !sheet.contains("\"rows\":0"));
        assertTrue("the reciter rows do not say how many surahs: " + sheet, sheet.contains("سورة"));
        assertTrue("the reciter sheet is not on screen: " + sheet, sheet.contains("\"disp\":\"flex\""));
        Thread.sleep(1500);
        shoot("reciter-sheet-overlay");
        // the overlay is captured more reliably when it takes part in the page layout
        js(bridge,
                "var sh=document.querySelector('#sheet');if(!sh)return 'no-sheet';" +
                "sh.style.position='static';sh.style.inset='auto';sh.style.background='var(--bg)';" +
                "sh.style.zIndex='1';sh.style.display='block';sh.style.height='520px';" +
                "var pn=sh.querySelector('.sheet-panel');if(pn){pn.style.animation='none';pn.style.maxHeight='none';}" +
                "window.scrollTo(0,0);return 'ok';");
        Thread.sleep(2500);
        shoot("reciter-sheet");

        String found = js(bridge, "renderReciters('رفعت');return String(document.querySelectorAll('#reciterList li[data-id]').length);");
        assertTrue("searching the picker did not find محمد رفعت: " + found, !"0".equals(found.trim()));
        Thread.sleep(900);
        shoot("reciter-sheet-search");
        js(bridge, "renderReciters('');var sh=document.querySelector('#sheet');if(sh)sh.hidden=true;return 'ok';");
    }
}
