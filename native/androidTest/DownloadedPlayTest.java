package com.alandalus.ashraf;

import android.content.Context;
import android.content.Intent;
import android.os.Environment;
import android.os.ParcelFileDescriptor;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.alandalus.ashraf.player.AudioPlayerService;
import com.getcapacitor.Bridge;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * A downloaded file has to play from the Downloads page using the copy on the
 * device. The url here points at a port where nothing listens, so the only way
 * it can play is from the local file - which is the case where the app used to
 * say "الملف مش راضي يفتح" and hang on "بيجهز".
 */
@RunWith(AndroidJUnit4.class)
public class DownloadedPlayTest {

    private static final String URL = "https://127.0.0.1:9/ashraf-test/001.mp3";

    private Context ctx() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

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

    /** what the app's own file scan sees for this url - printed when a case fails */
    private String scanInfo(Bridge bridge, String url) throws Exception {
        try {
            js(bridge, "window.__d='';dlScanFor('" + url + "',function(s){window.__d=s;});return 'ok';");
            for (int i = 0; i < 6; i++) {
                Thread.sleep(700);
                String d = js(bridge, "return window.__d||'';");
                if (d.length() > 2) return d;
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private void shoot(String name) throws Exception {
        ParcelFileDescriptor pfd = InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .executeShellCommand("screencap -p /sdcard/Download/" + name + ".png");
        if (pfd != null) pfd.close();
        Thread.sleep(1200);
    }

    @Test(timeout = 300000)
    public void playsTheDownloadedFileEvenWithoutANetwork() throws Exception {
        ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class);
        final Bridge[] holder = new Bridge[1];
        sc.onActivity(a -> holder[0] = a.getBridge());
        Bridge bridge = holder[0];
        if (bridge == null) fail("no bridge");

        String ready = "no";
        for (int i = 0; i < 40; i++) {
            Thread.sleep(1500);
            ready = js(bridge, "return (typeof playQueue==='function' && typeof urlHash==='function')?'yes':'no';");
            if ("yes".equals(ready)) break;
        }
        assertTrue("web layer never became ready: " + ready, "yes".equals(ready));
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .executeShellCommand("cmd statusbar collapse");
        Thread.sleep(1000);

        String hash = js(bridge, "return urlHash('" + URL + "');");
        assertTrue("could not work out the file name", hash.length() > 2);
        File dir = new File(ctx().getExternalFilesDir(Environment.DIRECTORY_MUSIC), "ashraf");
        if (!dir.exists()) dir.mkdirs();
        File file = new File(dir, hash + ".mp3");
        InputStream in = ctx().getAssets().open("public/assets/adhan-notify.mp3");
        FileOutputStream out = new FileOutputStream(file);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        out.close();
        assertTrue("could not place the downloaded file", file.length() > 1000);

        String seeded = js(bridge,
                "var m=dlLoad();m['" + URL + "']='" + file.getAbsolutePath() + "';dlSave();dlDiskInvalidate();" +
                "return localSrcFor('" + URL + "')||'';");
        assertTrue("the app did not resolve the downloaded file: " + seeded, seeded.startsWith("file://"));

        String rows = "";
        String clicked = "no-row";
        for (int i = 0; i < 15; i++) {
            js(bridge, "showView('downloads');return 'ok';");
            Thread.sleep(1000);
            rows = js(bridge, "return String(document.querySelectorAll('#dlList li[data-url]').length);");
            clicked = js(bridge,
                    "var li=document.querySelector('#dlList li[data-url=\"" + URL + "\"]');" +
                    "if(!li)return 'no-row';li.click();return 'clicked';");
            if ("clicked".equals(clicked)) break;
        }
        String seen = js(bridge, "return Array.prototype.map.call(document.querySelectorAll('#dlList li[data-url]')," +
                "function(li){return li.dataset.url;}).join(' | ');");
        String scanInfo = scanInfo(bridge, URL);
        assertTrue("the downloaded file is not in the Downloads page: rows=" + rows + " seen=[" + seen
                + "] scan=" + scanInfo, !"0".equals(rows.trim()));
        assertTrue("could not press play on the downloaded row: " + clicked + " seen=[" + seen
                + "] scan=" + scanInfo, "clicked".equals(clicked));

        boolean playing = false;
        for (int i = 0; i < 40; i++) {
            Thread.sleep(1000);
            if (AudioPlayerService.playingNow()) {
                playing = true;
                break;
            }
        }
        shoot("dlplay-playing");
        String state = js(bridge,
                "var diag='';try{diag=(window.NAudio&&NAudio.diag)?JSON.stringify(NAudio.diag()):'no-diag';}catch(e){diag='diag-err '+e.message;}" +
                "var src='';try{src=localSrcFor('" + URL + "')||'';}catch(e){}" +
                "return JSON.stringify({sub:(document.querySelector('#pSub')||{}).textContent||''," +
                "cur:(document.querySelector('#pCur')||{}).textContent||''," +
                "playerShown:!(document.querySelector('#player')||{}).hidden," +
                "src:src,diag:diag});");
        String diag = AudioPlayerService.diagSafe();
        try {
            ParcelFileDescriptor lp = InstrumentationRegistry.getInstrumentation().getUiAutomation()
                    .executeShellCommand("sh -c 'logcat -d -t 300 -s AshrafAudio:* AudioPlayerService:* > /sdcard/Download/dlplay-state.txt'");
            if (lp != null) lp.close();
            Thread.sleep(1200);
        } catch (Throwable ignored) {
        }
        try {
            ctx().startService(new Intent(ctx(), AudioPlayerService.class).setAction("STOP"));
        } catch (Throwable ignored) {
        }
        assertTrue("the downloaded file never played from the Downloads page: " + state
                + " native=" + AudioPlayerService.currentSrcSafe()
                + " pos=" + AudioPlayerService.posMs()
                + " err=" + AudioPlayerService.lastError
                + " diag=" + diag, playing);
        assertTrue("the player did not open for the downloaded file: " + state, state.contains("\"playerShown\":true"));

        js(bridge, "var m=dlLoad();delete m['" + URL + "'];dlSave();return 'ok';");
        file.delete();
        sc.close();
    }

    /**
     * A file saved in IndexedDB instead of a real file (the fallback path) has to
     * play too - it used to be handed to the native player, which cannot open it,
     * and the screen stayed on "بيجهز" until it gave up.
     */
    @Test(timeout = 300000)
    public void playsAFileThatOnlyExistsInIndexedDb() throws Exception {
        final String url = "https://127.0.0.1:9/ashraf-test/002.mp3";
        ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class);
        final Bridge[] holder = new Bridge[1];
        sc.onActivity(a -> holder[0] = a.getBridge());
        Bridge bridge = holder[0];
        if (bridge == null) fail("no bridge");

        String ready = "no";
        for (int i = 0; i < 40; i++) {
            Thread.sleep(1500);
            ready = js(bridge, "return (typeof playQueue==='function' && typeof IDB!=='undefined')?'yes':'no';");
            if ("yes".equals(ready)) break;
        }
        assertTrue("web layer never became ready: " + ready, "yes".equals(ready));
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .executeShellCommand("cmd statusbar collapse");
        Thread.sleep(1000);

        // a real one-second tone, built here so the case never depends on the network
        js(bridge,
                "window.__s='';" +
                "try{" +
                "var sr=8000,n=8000,b=new ArrayBuffer(44+n*2),d=new DataView(b);" +
                "function ws(o,t){for(var i=0;i<t.length;i++)d.setUint8(o+i,t.charCodeAt(i));}" +
                "ws(0,'RIFF');d.setUint32(4,36+n*2,true);ws(8,'WAVE');ws(12,'fmt ');d.setUint32(16,16,true);" +
                "d.setUint16(20,1,true);d.setUint16(22,1,true);d.setUint32(24,sr,true);d.setUint32(28,sr*2,true);" +
                "d.setUint16(32,2,true);d.setUint16(34,16,true);ws(36,'data');d.setUint32(40,n*2,true);" +
                "for(var i=0;i<n;i++){d.setInt16(44+i*2,Math.round(Math.sin(i/8)*8000),true);}" +
                "IDB.put('" + url + "',new Blob([b],{type:'audio/wav'})).then(function(){window.__s='ok';})" +
                ".catch(function(e){window.__s='err '+((e&&e.message)||e);});" +
                "}catch(e){window.__s='err '+((e&&e.message)||e);}" +
                "return 'started';");
        String st = "";
        for (int i = 0; i < 20; i++) {
            Thread.sleep(1000);
            st = js(bridge, "return window.__s||'';");
            if (st.startsWith("ok") || st.startsWith("err")) break;
        }
        org.junit.Assume.assumeTrue("the emulator's WebView never settled the IndexedDB write: ["
                + st + "]", st.startsWith("ok"));

        String clicked = "no-row";
        String seen = "";
        for (int i = 0; i < 15; i++) {
            js(bridge, "showView('downloads');return 'ok';");
            Thread.sleep(1000);
            clicked = js(bridge,
                    "var li=document.querySelector('#dlList li[data-url=\"" + url + "\"]');" +
                    "if(!li)return 'no-row';li.click();return 'clicked';");
            if ("clicked".equals(clicked)) break;
        }
        seen = js(bridge, "return Array.prototype.map.call(document.querySelectorAll('#dlList li[data-url]')," +
                "function(li){return li.dataset.url;}).join(' | ');");
        assertTrue("the IndexedDB file is not listed in the Downloads page: " + clicked + " seen=[" + seen + "]",
                "clicked".equals(clicked));

        boolean playing = false;
        String info = "";
        for (int i = 0; i < 20; i++) {
            Thread.sleep(1000);
            info = js(bridge, "return JSON.stringify({t:audio.currentTime,p:audio.paused,src:(audio.currentSrc||audio.src||'').slice(0,24)});");
            if (!info.contains("\"t\":0")) {
                playing = true;
                break;
            }
        }
        assertTrue("the IndexedDB copy never started playing: " + info, playing);
        shoot("dlplay-idb");
        js(bridge, "try{audio.pause();}catch(e){};IDB.del('" + url + "');dlDiskInvalidate();return 'ok';");
        sc.close();
    }
}
