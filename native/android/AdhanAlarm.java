package com.alandalus.ashraf.player;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.KeyEvent;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Reliable adhan: exact alarm-clock alarms (bypass Doze/battery deferral)
 * -> foreground service playing Mohammed's chosen muezzin, even when the
 * app is closed. Schedule + muezzin URL persist in SharedPreferences, so
 * boot / time-change / app-update reschedule without opening the app.
 * Falls back to the bundled adhan recording if the stream cannot load.
 */
public final class AdhanAlarm {
    static final String TAG = "AdhanAlarm";
    static final String PREFS = "adhan_alarm";
    static final int MAX = 60;
    static final int REQ_BASE = 91000;

    private AdhanAlarm() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** itemsJson: [{"at":epochMs,"label":"الفجر"}...] already filtered per-prayer. */
    public static int sync(Context c, boolean enabled, String url, String name, String itemsJson) {
        SharedPreferences p = prefs(c);
        p.edit().putBoolean("enabled", enabled)
                .putString("url", url == null ? "" : url)
                .putString("name", name == null ? "" : name)
                .putString("items", itemsJson == null ? "[]" : itemsJson)
                .apply();
        return reschedule(c);
    }

    public static int reschedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return 0;
        for (int i = 0; i < MAX; i++) {
            try { am.cancel(pending(c, i, "")); } catch (Throwable ignored) {}
        }
        SharedPreferences p = prefs(c);
        if (!p.getBoolean("enabled", false)) return 0;
        int n = 0;
        try {
            JSONArray arr = new JSONArray(p.getString("items", "[]"));
            long now = System.currentTimeMillis();
            for (int i = 0; i < arr.length() && n < MAX; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                long at = o.optLong("at", 0);
                if (at <= now + 5000) continue;
                String label = o.optString("label", "");
                PendingIntent pi = pending(c, n, label);
                try {
                    // Alarm-clock type: strongest guarantee, wakes from Doze,
                    // and grants the foreground-service start exemption.
                    Intent show = new Intent(c, Receiver.class);
                    PendingIntent showPi = PendingIntent.getBroadcast(c, REQ_BASE + 500 + n, show,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                    am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, showPi), pi);
                } catch (Throwable t) {
                    try {
                        if (Build.VERSION.SDK_INT >= 23) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                        else am.setExact(AlarmManager.RTC_WAKEUP, at, pi);
                    } catch (Throwable t2) {
                        try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); }
                        catch (Throwable ignored) {}
                    }
                }
                n++;
            }
        } catch (Throwable t) {
            Log.w(TAG, "reschedule failed", t);
        }
        Log.i(TAG, "scheduled " + n + " adhan alarms");
        return n;
    }

    private static PendingIntent pending(Context c, int i, String label) {
        Intent it = new Intent(c, Receiver.class);
        it.setAction("com.alandalus.ashraf.ADHAN_FIRE");
        it.setData(Uri.parse("adhan://" + i));
        it.putExtra("label", label);
        return PendingIntent.getBroadcast(c, REQ_BASE + i, it,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    public static boolean canExact(Context c) {
        if (Build.VERSION.SDK_INT < 31) return true;
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        return am != null && am.canScheduleExactAlarms();
    }

    public static boolean batteryUnrestricted(Context c) {
        if (Build.VERSION.SDK_INT < 23) return true;
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(c.getPackageName());
    }

    /** Live state so the app can show a big stop screen when opened. */
    public static volatile boolean playing;
    public static volatile String playingLabel = "";
    public static volatile String playingName = "";

    public static void stopNow(Context c) {
        try {
            Intent svc = new Intent(c, AdhanService.class);
            svc.setAction("STOP");
            c.startService(svc);
        } catch (Throwable t) {
            // service may already be gone; also clear its notification
            try {
                NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) nm.cancel(92001);
            } catch (Throwable ignored) {}
            playing = false;
        }
    }

    /** Notification STOP / swipe-away lands here (broadcast always allowed). */
    public static class StopReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent it) { stopNow(c); }
    }

    public static class Receiver extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent it) {
            try {
                Intent svc = new Intent(c, AdhanService.class);
                svc.putExtra("label", it == null ? "" : it.getStringExtra("label"));
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(svc);
                else c.startService(svc);
            } catch (Throwable t) {
                Log.w(TAG, "start adhan service failed", t);
            }
            // keep the chain alive for the following days
            reschedule(c);
        }
    }

    public static class BootReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent it) {
            reschedule(c);
            rescheduleDhikr(c);
        }
    }

    /* ---------- adhkar every 5 minutes, 7am-11pm ---------- */
    static final int DHIKR_BASE = 93000;
    static final int DHIKR_MAX = 420;

    public static int syncDhikr(Context c, boolean enabled, String phrasesJson, int fromH, int toH) {
        prefs(c).edit().putBoolean("dhikrEnabled", enabled)
                .putString("dhikrPhrases", phrasesJson == null ? "[]" : phrasesJson)
                .putInt("dhikrFrom", fromH).putInt("dhikrTo", toH).apply();
        return rescheduleDhikr(c);
    }

    public static int rescheduleDhikr(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return 0;
        for (int i = 0; i < DHIKR_MAX; i++) {
            try { am.cancel(dhikrPending(c, i, "")); } catch (Throwable ignored) {}
        }
        SharedPreferences p = prefs(c);
        if (!p.getBoolean("dhikrEnabled", true)) return 0;
        java.util.List<String> phrases = new java.util.ArrayList<>();
        try {
            JSONArray a = new JSONArray(p.getString("dhikrPhrases", "[]"));
            for (int i = 0; i < a.length(); i++) phrases.add(a.optString(i));
        } catch (Throwable ignored) {}
        if (phrases.isEmpty()) {
            phrases.add("\u0635\u0644\u0650\u0651 \u0639\u0644\u0649 \u0645\u062d\u0645\u062f");
            phrases.add("\u0627\u0633\u062a\u063a\u0641\u0631 \u0627\u0644\u0644\u0647");
            phrases.add("\u0627\u0644\u0644\u0647 \u0623\u0643\u0628\u0631");
        }
        int fromH = p.getInt("dhikrFrom", 7), toH = p.getInt("dhikrTo", 23);
        if (fromH < 0 || fromH >= 24) fromH = 7;
        if (toH <= fromH || toH > 24) toH = 23;
        long now = System.currentTimeMillis();
        int n = 0;
        java.util.Calendar cal = java.util.Calendar.getInstance();
        for (int day = 0; day < 2 && n < DHIKR_MAX; day++) {
            for (int mins = fromH * 60; mins < toH * 60 && n < DHIKR_MAX; mins += 5) {
                cal.setTimeInMillis(now);
                cal.add(java.util.Calendar.DAY_OF_YEAR, day);
                cal.set(java.util.Calendar.HOUR_OF_DAY, mins / 60);
                cal.set(java.util.Calendar.MINUTE, mins % 60);
                cal.set(java.util.Calendar.SECOND, 0);
                cal.set(java.util.Calendar.MILLISECOND, 0);
                long at = cal.getTimeInMillis();
                if (at <= now + 5000) continue;
                PendingIntent pi = dhikrPending(c, n, phrases.get(n % phrases.size()));
                try {
                    if (Build.VERSION.SDK_INT >= 23) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                    else am.setExact(AlarmManager.RTC_WAKEUP, at, pi);
                } catch (Throwable t) {
                    try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); }
                    catch (Throwable ignored) {}
                }
                n++;
            }
        }
        Log.i(TAG, "scheduled " + n + " dhikr alarms");
        return n;
    }

    private static PendingIntent dhikrPending(Context c, int i, String phrase) {
        Intent it = new Intent(c, DhikrReceiver.class);
        it.setAction("com.alandalus.ashraf.DHIKR_FIRE");
        it.setData(Uri.parse("dhikr://" + i));
        it.putExtra("phrase", phrase);
        return PendingIntent.getBroadcast(c, DHIKR_BASE + i, it,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    public static class DhikrReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent it) {
            try {
                String phrase = it == null ? "" : it.getStringExtra("phrase");
                String ch = "adhkar_native";
                NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm == null) return;
                if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(ch) == null) {
                    NotificationChannel chan = new NotificationChannel(ch,
                            "\u0645\u0646\u0628\u0647 \u0627\u0644\u0623\u0630\u0643\u0627\u0631",
                            NotificationManager.IMPORTANCE_HIGH);
                    chan.enableVibration(true);
                    nm.createNotificationChannel(chan);
                }
                Intent open = c.getPackageManager().getLaunchIntentForPackage(c.getPackageName());
                PendingIntent openPi = open == null ? null : PendingIntent.getActivity(c, 94001, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                int icon = c.getResources().getIdentifier("ic_stat_ashraf", "drawable", c.getPackageName());
                if (icon == 0) icon = android.R.drawable.ic_lock_idle_alarm;
                Notification.Builder b = Build.VERSION.SDK_INT >= 26
                        ? new Notification.Builder(c, ch) : new Notification.Builder(c);
                b.setSmallIcon(icon)
                 .setContentTitle(phrase == null || phrase.isEmpty() ? "\u0635\u0644\u0650\u0651 \u0639\u0644\u0649 \u0645\u062d\u0645\u062f" : phrase)
                 .setContentText("\u0645\u0646\u0628\u0647 \u0627\u0644\u0623\u0630\u0643\u0627\u0631")
                 .setCategory(Notification.CATEGORY_REMINDER)
                 .setVisibility(Notification.VISIBILITY_PUBLIC)
                 .setAutoCancel(true)
                 .setDefaults(Notification.DEFAULT_VIBRATE);
                if (openPi != null) b.setContentIntent(openPi);
                try {
                    int big = c.getResources().getIdentifier("portrait", "drawable", c.getPackageName());
                    if (big != 0) {
                        android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeResource(c.getResources(), big);
                        if (bmp != null) b.setLargeIcon(bmp);
                    }
                } catch (Throwable ignored) {}
                nm.notify(94002, b.build());
            } catch (Throwable t) {
                Log.w(TAG, "dhikr notify failed", t);
            }
        }
    }

    public static class AdhanService extends Service {
        private MediaPlayer player;
        private PowerManager.WakeLock wake;
        private boolean fellBack;
        private MediaSession session;
        private SensorManager sensors;
        private SensorEventListener flipListener;
        private boolean wasFaceUp;
        private long faceDownSince;

        @Override public IBinder onBind(Intent i) { return null; }

        @Override public int onStartCommand(Intent it, int flags, int startId) {
            if (it != null && "STOP".equals(it.getAction())) { stopSelf(); return START_NOT_STICKY; }
            String label = it == null ? "" : it.getStringExtra("label");
            SharedPreferences p = prefs(this);
            String url = p.getString("url", "");
            String name = p.getString("name", "");
            playing = true;
            playingLabel = label == null ? "" : label;
            playingName = name == null ? "" : name;
            startMediaSession(label, name);
            startForeground(92001, buildNotification(label, name));
            try {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                if (pm != null) {
                    wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ashraf:adhan");
                    wake.acquire(10 * 60 * 1000L);
                }
            } catch (Throwable ignored) {}
            watchFlipToSilence();
            play(url);
            return START_NOT_STICKY;
        }

        /** Lockscreen / headset / car controls + a clear "now playing" source. */
        private void startMediaSession(String label, String name) {
            try {
                if (session != null) { session.release(); session = null; }
                session = new MediaSession(this, "ashraf-adhan");
                session.setCallback(new MediaSession.Callback() {
                    @Override public void onStop() { stopSelf(); }
                    @Override public void onPause() { stopSelf(); }
                    @Override public boolean onMediaButtonEvent(Intent intent) {
                        try {
                            KeyEvent ke = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                            if (ke != null && ke.getAction() == KeyEvent.ACTION_DOWN
                                    && (ke.getKeyCode() == KeyEvent.KEYCODE_MEDIA_STOP
                                        || ke.getKeyCode() == KeyEvent.KEYCODE_MEDIA_PAUSE
                                        || ke.getKeyCode() == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                                        || ke.getKeyCode() == KeyEvent.KEYCODE_HEADSETHOOK)) {
                                stopSelf();
                                return true;
                            }
                        } catch (Throwable ignored) {}
                        return super.onMediaButtonEvent(intent);
                    }
                });
                MediaMetadata.Builder md = new MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_TITLE,
                                "حان وقت صلاة " + (label == null ? "" : label))
                        .putString(MediaMetadata.METADATA_KEY_ARTIST,
                                name == null || name.isEmpty() ? "الأذان" : "بصوت " + name)
                        .putString(MediaMetadata.METADATA_KEY_ALBUM,
                                "صدقة جارية على أرواح المسلمين والمسلمات");
                try {
                    int big = getResources().getIdentifier("portrait", "drawable", getPackageName());
                    if (big != 0) {
                        android.graphics.Bitmap bmp = android.graphics.BitmapFactory
                                .decodeResource(getResources(), big);
                        if (bmp != null) md.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, bmp);
                    }
                } catch (Throwable ignored) {}
                session.setMetadata(md.build());
                session.setPlaybackState(new PlaybackState.Builder()
                        .setState(PlaybackState.STATE_PLAYING, 0, 1f)
                        .setActions(PlaybackState.ACTION_STOP | PlaybackState.ACTION_PAUSE)
                        .build());
                session.setActive(true);
            } catch (Throwable t) {
                Log.w(TAG, "media session failed", t);
            }
        }

        /** Flip the phone face-down to silence the adhan (his old habit). */
        private void watchFlipToSilence() {
            try {
                sensors = (SensorManager) getSystemService(SENSOR_SERVICE);
                if (sensors == null) return;
                Sensor sensor = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY);
                if (sensor == null) sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                if (sensor == null) return;
                wasFaceUp = false;
                faceDownSince = 0;
                flipListener = new SensorEventListener() {
                    @Override public void onSensorChanged(SensorEvent e) {
                        if (e.values.length < 3) return;
                        float z = e.values[2];
                        if (z > -2f) { wasFaceUp = true; faceDownSince = 0; return; }
                        // require a real flip: was face-up first, then face-down held
                        if (wasFaceUp && z < -7f) {
                            long now = System.currentTimeMillis();
                            if (faceDownSince == 0) faceDownSince = now;
                            else if (now - faceDownSince >= 700) stopSelf();
                        }
                    }
                    @Override public void onAccuracyChanged(Sensor s, int a) {}
                };
                sensors.registerListener(flipListener, sensor, SensorManager.SENSOR_DELAY_NORMAL);
            } catch (Throwable t) {
                Log.w(TAG, "flip watch failed", t);
            }
        }

        private void play(String url) {
            releasePlayer();
            try {
                player = new MediaPlayer();
                player.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
                player.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
                player.setOnPreparedListener(mp -> { try { mp.start(); } catch (Throwable t) { fallback(); } });
                player.setOnCompletionListener(mp -> stopSelf());
                player.setOnErrorListener((mp, what, extra) -> { fallback(); return true; });
                if (url != null && url.startsWith("http")) {
                    player.setDataSource(url);
                    player.prepareAsync();
                } else {
                    fallback();
                }
            } catch (Throwable t) {
                fallback();
            }
        }

        private void fallback() {
            if (fellBack) { stopSelf(); return; }
            fellBack = true;
            releasePlayer();
            try {
                int res = getResources().getIdentifier("adan", "raw", getPackageName());
                if (res == 0) { stopSelf(); return; }
                player = MediaPlayer.create(this, res);
                if (player == null) { stopSelf(); return; }
                player.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
                player.setOnCompletionListener(mp -> stopSelf());
                player.setOnErrorListener((mp, w, e) -> { stopSelf(); return true; });
                player.start();
            } catch (Throwable t) {
                stopSelf();
            }
        }

        private Notification buildNotification(String label, String name) {
            // New channel id: an old channel's importance can never be raised
            // by the app once created, so a fresh HIGH channel guarantees a
            // heads-up, visible notification (not silent/hidden).
            String ch = "adhan_native2";
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(ch) == null) {
                NotificationChannel chan = new NotificationChannel(ch, "الأذان",
                        NotificationManager.IMPORTANCE_HIGH);
                chan.setDescription("صوت الأذان وقت الصلاة");
                chan.setSound(null, null);
                chan.enableVibration(true);
                chan.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
                nm.createNotificationChannel(chan);
            }
            Intent open = getPackageManager().getLaunchIntentForPackage(getPackageName());
            PendingIntent openPi = null;
            if (open != null) {
                open.putExtra("adhan", true);
                open.putExtra("adhanLabel", label == null ? "" : label);
                open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                openPi = PendingIntent.getActivity(this, 92002, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            }
            Intent stop = new Intent(this, StopReceiver.class);
            stop.setAction("com.alandalus.ashraf.ADHAN_STOP");
            PendingIntent stopPi = PendingIntent.getBroadcast(this, 92003, stop,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            int icon = getResources().getIdentifier("ic_stat_ashraf", "drawable", getPackageName());
            if (icon == 0) icon = android.R.drawable.ic_lock_idle_alarm;
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, ch) : new Notification.Builder(this);
            String title = "حان وقت صلاة " + (label == null || label.isEmpty() ? "" : label);
            b.setSmallIcon(icon)
             .setContentTitle(title)
             .setContentText((name == null || name.isEmpty() ? "الأذان شغال" : "بصوت " + name)
                     + " — دوس إيقاف أو اقلب الموبايل")
             .setSubText("أشرف · الأذان")
             .setTicker(title)
             .setCategory(Notification.CATEGORY_ALARM)
             .setVisibility(Notification.VISIBILITY_PUBLIC)
             .setPriority(Notification.PRIORITY_MAX)
             .setOngoing(true)
             .setOnlyAlertOnce(false)
             .setShowWhen(true)
             .setWhen(System.currentTimeMillis())
             .setColor(0xFF0B6B4F)
             .setDeleteIntent(stopPi)
             .addAction(android.R.drawable.ic_media_pause, "إيقاف الأذان", stopPi);
            if (openPi != null) {
                b.setContentIntent(openPi);
                // Wakes the screen like an alarm clock where the system allows
                // it (Android 14+ may require the user grant; heads-up still shows).
                b.setFullScreenIntent(openPi, true);
                b.addAction(android.R.drawable.ic_menu_view, "فتح البرنامج", openPi);
            }
            try {
                int big = getResources().getIdentifier("portrait", "drawable", getPackageName());
                if (big != 0) {
                    android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeResource(getResources(), big);
                    if (bmp != null) {
                        b.setLargeIcon(bmp);
                        b.setStyle(new Notification.BigPictureStyle()
                                .bigPicture(bmp)
                                .setBigContentTitle(title)
                                .setSummaryText("دوس «إيقاف الأذان» أو اقلب الموبايل على وشه"));
                    }
                }
            } catch (Throwable ignored) {}
            try {
                if (session != null) {
                    b.setStyle(new Notification.MediaStyle()
                            .setMediaSession(session.getSessionToken())
                            .setShowActionsInCompactView(0));
                }
            } catch (Throwable ignored) {}
            return b.build();
        }

        private void releasePlayer() {
            try { if (player != null) { player.release(); } } catch (Throwable ignored) {}
            player = null;
        }

        @Override public void onDestroy() {
            playing = false;
            releasePlayer();
            try {
                if (sensors != null && flipListener != null) sensors.unregisterListener(flipListener);
            } catch (Throwable ignored) {}
            try {
                if (session != null) { session.setActive(false); session.release(); }
            } catch (Throwable ignored) {}
            try { if (wake != null && wake.isHeld()) wake.release(); } catch (Throwable ignored) {}
            super.onDestroy();
        }
    }
}
