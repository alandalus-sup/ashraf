package com.alandalus.ashraf.player;

import android.content.Context;
import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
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

    private SensorManager sensorManager;
    private SensorEventListener faceDownListener;

    /** Face-down detection for the adhan: gravity z stays below -8.5 for ~700ms. */
    @PluginMethod
    public void watchFaceDown(PluginCall call) {
        try {
            if (faceDownListener != null) {
                call.resolve();
                return;
            }
            sensorManager = (SensorManager) getContext().getSystemService(Context.SENSOR_SERVICE);
            if (sensorManager == null) {
                call.reject("مفيش حساسات على الجهاز");
                return;
            }
            Sensor sensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY);
            if (sensor == null) sensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (sensor == null) {
                call.reject("مفيش حساس حركة");
                return;
            }
            final long[] since = {0};
            faceDownListener = new SensorEventListener() {
                @Override
                public void onSensorChanged(SensorEvent event) {
                    try {
                        float z = event.values[2];
                        long now = System.currentTimeMillis();
                        if (z < -8.5f) {
                            if (since[0] == 0) since[0] = now;
                            else if (now - since[0] > 700) {
                                since[0] = 0;
                                notifyListeners("faceDown", new JSObject());
                            }
                        } else {
                            since[0] = 0;
                        }
                    } catch (Throwable ignored) {
                    }
                }

                @Override
                public void onAccuracyChanged(Sensor sensor, int accuracy) {
                }
            };
            sensorManager.registerListener(faceDownListener, sensor, SensorManager.SENSOR_DELAY_NORMAL);
            call.resolve();
        } catch (Throwable t) {
            call.reject("مش قادر أشغّل حساس الحركة: " + t.getMessage());
        }
    }

    @PluginMethod
    public void stopFaceDown(PluginCall call) {
        try {
            if (sensorManager != null && faceDownListener != null) {
                sensorManager.unregisterListener(faceDownListener);
            }
            faceDownListener = null;
            call.resolve();
        } catch (Throwable t) {
            call.reject("stopFaceDown failed: " + t.getMessage());
        }
    }

    private void wirePlaylistHooks() {
        try {
            AudioPlayerService.onEnded = new Runnable() {
                @Override
                public void run() {
                    notifyListeners("ended", new JSObject());
                }
            };
            AudioPlayerService.onAdvanced = new Runnable() {
                @Override
                public void run() {
                    notifyListeners("advanced", new JSObject());
                }
            };
            AudioPlayerService.onNext = new Runnable() {
                @Override
                public void run() {
                    notifyListeners("next", new JSObject());
                }
            };
            AudioPlayerService.onLocalBad = new Runnable() {
                @Override
                public void run() {
                    JSObject o = new JSObject();
                    o.put("url", AudioPlayerService.lastBadUrl == null ? "" : AudioPlayerService.lastBadUrl);
                    notifyListeners("localBad", o);
                }
            };
            AudioPlayerService.onError = new Runnable() {
                @Override
                public void run() {
                    JSObject o = new JSObject();
                    o.put("message", AudioPlayerService.lastError == null ? "" : AudioPlayerService.lastError);
                    notifyListeners("error", o);
                }
            };
            AudioPlayerService.onPrev = new Runnable() {
                @Override
                public void run() {
                    notifyListeners("prev", new JSObject());
                }
            };
        } catch (Throwable ignored) {
        }
    }

    @PluginMethod
    public void start(PluginCall call) {
        try {
            wirePlaylistHooks();
            String url = call.getString("url");
            if (url == null || url.isEmpty()) {
                call.reject("اللينك فاضي");
                return;
            }
            boolean http = url.startsWith("http://") || url.startsWith("https://");
            boolean local = url.startsWith("file://") || url.startsWith("content://") || url.startsWith("/");
            if (!http && !local) {
                call.reject("اللينك لازم يبدأ بـhttp");
                return;
            }
            if (!http && !url.startsWith("file://") && !url.startsWith("content://")) {
                url = "file://" + url;
            }
            String fallback = call.getString("fallback", "");
            Intent i = new Intent(getContext(), AudioPlayerService.class);
            i.setAction("PLAY");
            i.putExtra("url", url);
            i.putExtra("title", call.getString("title", ""));
            i.putExtra("sub", call.getString("sub", ""));
            i.putExtra("fallback", http ? "" : fallback);
            i.putExtra("nextUrl", call.getString("nextUrl", ""));
            i.putExtra("nextTitle", call.getString("nextTitle", ""));
            i.putExtra("nextSub", call.getString("nextSub", ""));
            i.putExtra("nextFallback", call.getString("nextFallback", ""));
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

    /** Hand the service the following track so it preloads it gaplessly. */
    @PluginMethod
    public void setNext(PluginCall call) {
        try {
            Intent i = new Intent(getContext(), AudioPlayerService.class);
            i.setAction("SET_NEXT");
            i.putExtra("nextUrl", call.getString("nextUrl", ""));
            i.putExtra("nextTitle", call.getString("nextTitle", ""));
            i.putExtra("nextSub", call.getString("nextSub", ""));
            i.putExtra("nextFallback", call.getString("nextFallback", ""));
            getContext().startService(i);
            call.resolve();
        } catch (Throwable t) {
            call.reject("setNext failed: " + t.getMessage());
        }
    }

    @PluginMethod
    public void diag(PluginCall call) {
        try {
            JSObject o = new JSObject();
            o.put("hasPlayer", AudioPlayerService.posMs() >= 0);
            o.put("playing", AudioPlayerService.playingNow());
            o.put("posMs", AudioPlayerService.posMs());
            o.put("durMs", AudioPlayerService.durationMs());
            o.put("error", AudioPlayerService.lastError == null ? "" : AudioPlayerService.lastError);
            o.put("src", AudioPlayerService.currentSrcSafe());
            call.resolve(o);
        } catch (Throwable t) {
            call.reject("diag failed: " + t.getMessage());
        }
    }

    @PluginMethod
    public void position(PluginCall call) {
        try {
            JSObject o = new JSObject();
            o.put("ms", AudioPlayerService.posMs());
            o.put("dur", AudioPlayerService.durationMs());
            o.put("playing", AudioPlayerService.playingNow());
            call.resolve(o);
        } catch (Throwable t) {
            call.reject("position failed: " + t.getMessage());
        }
    }

    @PluginMethod
    public void seek(PluginCall call) {
        try {
            Integer ms = call.getInt("ms");
            int at = AudioPlayerService.seekTo(ms == null ? 0 : ms);
            JSObject ret = new JSObject();
            ret.put("ms", at < 0 ? 0 : at);
            ret.put("duration", AudioPlayerService.durationMs());
            call.resolve(ret);
        } catch (Throwable t) {
            call.reject("seek failed: " + t.getMessage());
        }
    }

    @PluginMethod
    public void duration(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("duration", AudioPlayerService.durationMs());
        call.resolve(ret);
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


    /** Reliable adhan: exact alarm-clock schedule + chosen muezzin, app closed. */
    @PluginMethod
    public void syncAdhan(PluginCall call) {
        try {
            boolean enabled = Boolean.TRUE.equals(call.getBoolean("enabled", false));
            String url = call.getString("url", "");
            String name = call.getString("name", "");
            com.getcapacitor.JSArray items = call.getArray("items");
            String json = items == null ? "[]" : items.toString();
            int n = AdhanAlarm.sync(getContext(), enabled, url, name, json);
            JSObject ret = new JSObject();
            ret.put("scheduled", n);
            ret.put("exact", AdhanAlarm.canExact(getContext()));
            ret.put("battery", AdhanAlarm.batteryUnrestricted(getContext()));
            call.resolve(ret);
        } catch (Throwable t) {
            call.reject("syncAdhan failed: " + t.getMessage());
        }
    }

    /** Big in-app stop for the automatic adhan + its live state. */
    @PluginMethod
    public void stopAdhan(PluginCall call) {
        AdhanAlarm.stopNow(getContext());
        call.resolve();
    }

    @PluginMethod
    public void adhanState(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("playing", AdhanAlarm.playing);
        ret.put("label", AdhanAlarm.playingLabel);
        ret.put("name", AdhanAlarm.playingName);
        call.resolve(ret);
    }

    @PluginMethod
    public void syncDhikr(PluginCall call) {
        try {
            boolean enabled = Boolean.TRUE.equals(call.getBoolean("enabled", true));
            com.getcapacitor.JSArray phrases = call.getArray("phrases");
            Integer from = call.getInt("from", 7);
            Integer to = call.getInt("to", 23);
            int n = AdhanAlarm.syncDhikr(getContext(), enabled,
                    phrases == null ? "[]" : phrases.toString(),
                    from == null ? 7 : from, to == null ? 23 : to);
            JSObject ret = new JSObject();
            ret.put("scheduled", n);
            call.resolve(ret);
        } catch (Throwable t) {
            call.reject("syncDhikr failed: " + t.getMessage());
        }
    }

    @PluginMethod
    public void adhanStatus(PluginCall call) {
        JSObject ret = new JSObject();
        try {
            ret.put("exact", AdhanAlarm.canExact(getContext()));
            ret.put("battery", AdhanAlarm.batteryUnrestricted(getContext()));
            android.app.NotificationManager nm = (android.app.NotificationManager)
                    getContext().getSystemService(Context.NOTIFICATION_SERVICE);
            ret.put("notifications", nm != null && nm.areNotificationsEnabled());
        } catch (Throwable ignored) {}
        call.resolve(ret);
    }

    @PluginMethod
    public void openAdhanSettings(PluginCall call) {
        try {
            String kind = call.getString("kind", "exact");
            android.content.Intent it;
            if ("battery".equals(kind) && android.os.Build.VERSION.SDK_INT >= 23) {
                it = new android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                it.setData(android.net.Uri.parse("package:" + getContext().getPackageName()));
            } else if (android.os.Build.VERSION.SDK_INT >= 31) {
                it = new android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
                it.setData(android.net.Uri.parse("package:" + getContext().getPackageName()));
            } else {
                it = new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                it.setData(android.net.Uri.parse("package:" + getContext().getPackageName()));
            }
            it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(it);
            call.resolve();
        } catch (Throwable t) {
            try {
                android.content.Intent it = new android.content.Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                it.setData(android.net.Uri.parse("package:" + getContext().getPackageName()));
                it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(it);
                call.resolve();
            } catch (Throwable t2) {
                call.reject("open settings failed");
            }
        }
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
