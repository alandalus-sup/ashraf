package com.alandalus.ashraf.player;

import android.content.Intent;
import android.os.Build;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Thin JS bridge to AudioPlayerService. Never throws into the web layer:
 * every call resolves or rejects with a message.
 */
@CapacitorPlugin(name = "AudioPlayer")
public class AudioPlayerPlugin extends Plugin {

    @PluginMethod
    public void start(PluginCall call) {
        try {
            String url = call.getString("url");
            if (url == null || url.isEmpty()) {
                call.reject("اللينك فاضي");
                return;
            }
            if (!(url.startsWith("http://") || url.startsWith("https://"))) {
                call.reject("اللينك لازم يبدأ بـhttp");
                return;
            }
            Intent i = new Intent(getContext(), AudioPlayerService.class);
            i.setAction("PLAY");
            i.putExtra("url", url);
            i.putExtra("title", call.getString("title", ""));
            i.putExtra("sub", call.getString("sub", ""));
            if (Build.VERSION.SDK_INT >= 26) {
                getContext().startForegroundService(i);
            } else {
                getContext().startService(i);
            }
            call.resolve();
        } catch (Throwable t) {
            call.reject("مش قادر أشغّل الخدمة: " + t.getMessage());
        }
    }

    @PluginMethod
    public void position(PluginCall call) {
        try {
            JSObject o = new JSObject();
            o.put("ms", AudioPlayerService.posMs());
            o.put("playing", AudioPlayerService.playingNow());
            call.resolve(o);
        } catch (Throwable t) {
            call.reject("position failed: " + t.getMessage());
        }
    }

    @PluginMethod
    public void pause(PluginCall call) {
        send("PAUSE");
        call.resolve();
    }

    @PluginMethod
    public void resume(PluginCall call) {
        send("RESUME");
        call.resolve();
    }

    @PluginMethod
    public void stop(PluginCall call) {
        send("STOP");
        call.resolve();
    }

    private void send(String action) {
        try {
            Intent i = new Intent(getContext(), AudioPlayerService.class);
            i.setAction(action);
            getContext().startService(i);
        } catch (Throwable ignored) {
        }
    }
}
