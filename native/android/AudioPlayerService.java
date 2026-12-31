package com.alandalus.ashraf.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.MediaDescriptionCompat;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.FileProvider;
import androidx.media.MediaBrowserServiceCompat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.List;

/**
 * Foreground service that owns audio playback natively, so audio keeps playing
 * after the app is backgrounded or the task is removed.
 *
 * It is also the app's Android Auto media browser: the car binds here, browses
 * the reciters and surahs from the app's own data files, and drives playback
 * through the same session the notification uses.
 *
 * Every call is wrapped: a failure must never kill the app.
 */
public class AudioPlayerService extends MediaBrowserServiceCompat {

    private static final String TAG = "AshrafAudio";
    private static final String CHANNEL_ID = "ashraf_playback_v2";
    private static final int NOTIF_ID = 4711;

    private androidx.media3.exoplayer.ExoPlayer mp;

    /* Playlist hooks: the web layer owns the queue, the service asks it to advance. */
    public static Runnable onEnded = null;
    public static Runnable onNext = null;
    public static Runnable onPrev = null;
    /* gapless: fired when ExoPlayer auto-advanced into the preloaded next item */
    public static Runnable onAdvanced = null;

    private MediaSessionCompat session;
    private android.media.AudioManager audioManager;
    private boolean resumeOnFocusGain = false;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private int pendingSeekMs = -1;
    private int retries = 0;
    private android.content.BroadcastReceiver noisyReceiver;
    private boolean sessionReady = false;
    private String title = "";
    private String sub = "";
    private String artKey = null;

    /* Network address to fall back to when a downloaded copy is broken. */
    private String fallbackUrl = null;
    private String currentSrc = null;
    /* Next track handed over by the web layer (or the car queue) so ExoPlayer
       can preload it and cross into it in the same second, with no gap. */
    private String nextUrl = null;
    private String nextTitle = "";
    private String nextSub = "";
    private String nextFallback = null;

    /* The web layer hears about a broken download so it can delete and fetch it again. */
    public static Runnable onLocalBad = null;
    public static Runnable onError = null;
    public static volatile String lastBadUrl = "";
    public static volatile String lastError = "";
    private boolean preparing = false;
    private String deadUrl = "";
    private long deadAt = 0;
    private int tickCount = 0;

    /* Set when the car is playing, so next/previous move through its queue. */
    private List<AshrafCatalog.Track> autoQueue = null;
    private int autoIndex = 0;

    private final android.media.AudioManager.OnAudioFocusChangeListener focusListener =
            new android.media.AudioManager.OnAudioFocusChangeListener() {
                @Override
                public void onAudioFocusChange(int change) {
                    Log.w(TAG, "focus change " + change);
                    try {
                        if (change == android.media.AudioManager.AUDIOFOCUS_LOSS) {
                            resumeOnFocusGain = false;
                            pause();
                        } else if (change == android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                            resumeOnFocusGain = isPlaying();
                            pause();
                        } else if (change == android.media.AudioManager.AUDIOFOCUS_GAIN) {
                            if (resumeOnFocusGain) {
                                resumeOnFocusGain = false;
                                resume();
                            }
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "focus change failed: " + t);
                    }
                }
            };

    private boolean requestFocus() {
        try {
            if (audioManager == null) {
                audioManager = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            }
            if (audioManager == null) return true;
            int r = audioManager.requestAudioFocus(focusListener,
                    android.media.AudioManager.STREAM_MUSIC,
                    android.media.AudioManager.AUDIOFOCUS_GAIN);
            return r == android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        } catch (Throwable t) {
            Log.w(TAG, "requestFocus failed: " + t);
            return true;
        }
    }

    private void registerNoisy() {
        try {
            if (noisyReceiver != null) return;
            noisyReceiver = new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(android.content.Context context, Intent intent) {
                    /* في العربية الطريق الصوتي بيتغير كتير؛ لو لسه فيه جهاز متوصل
                       (بلوتوث/يو إس بي/سماعة) نكمّل، بلاش نوقف عند أول إشعار */
                    if (stillRouted()) return;
                    pause();
                }
            };
            registerReceiver(noisyReceiver,
                    new android.content.IntentFilter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        } catch (Throwable t) {
            Log.w(TAG, "noisy receiver failed: " + t);
        }
    }

    /** true when a headset, bluetooth or car audio route is still connected. */
    private boolean stillRouted() {
        try {
            if (audioManager == null) {
                audioManager = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            }
            if (audioManager == null) return false;
            for (android.media.AudioDeviceInfo d :
                    audioManager.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = d.getType();
                if (t == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                        || t == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        || t == android.media.AudioDeviceInfo.TYPE_USB_DEVICE
                        || t == android.media.AudioDeviceInfo.TYPE_USB_HEADSET
                        || t == android.media.AudioDeviceInfo.TYPE_HEARING_AID
                        || t == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET
                        || t == android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER
                        || t == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        INSTANCE = this;
        try {
            createChannel();
            ensureSession();
            registerNoisy();
        } catch (Throwable t) {
            Log.w(TAG, "onCreate failed: " + t);
        }
    }

    private void ensureSession() {
        if (sessionReady && session != null) return;
        session = new MediaSessionCompat(this, "AshrafAudio");
        session.setFlags(MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS
                | MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS);
        /* Host callbacks arrive on a binder thread; ExoPlayer only allows
           its creation (main) thread. Calling pause/next directly there
           threw and prev/next "often didn't work". Hop to main first. */
        session.setCallback(new MediaSessionCompat.Callback() {
            private void onMain(Runnable r) { main.post(r); }
            @Override public void onPlay() { onMain(new Runnable(){public void run(){
                session.setActive(true);
                if (mp == null && autoQueue != null && !autoQueue.isEmpty()) {
                    playTrack(autoQueue.get(autoIndex)); return;
                }
                resume();
            }}); }
            @Override public void onPause() { onMain(new Runnable(){public void run(){ pause(); }}); }
            @Override public void onStop() { onMain(new Runnable(){public void run(){ pauseKeepAlive(); }}); }
            @Override public void onSkipToNext() { onMain(new Runnable(){public void run(){ next(); }}); }
            @Override public void onSkipToPrevious() { onMain(new Runnable(){public void run(){ previous(); }}); }
            @Override public void onSeekTo(final long pos) { onMain(new Runnable(){public void run(){ seekTo((int) pos); }}); }
            @Override public void onSkipToQueueItem(final long id) { onMain(new Runnable(){public void run(){
                if (autoQueue != null && id >= 0 && id < autoQueue.size()) {
                    autoIndex = (int) id; playTrack(autoQueue.get(autoIndex));
                } else if (id == 1) { next(); }
            }}); }
            @Override public void onPlayFromMediaId(final String mediaId, Bundle extras) {
                onMain(new Runnable(){public void run(){ playFromAuto(mediaId); }});
            }
            @Override public void onPrepare() { onMain(new Runnable(){public void run(){
                session.setActive(true); updateSession();
            }}); }
            @Override public void onPrepareFromMediaId(final String mediaId, Bundle extras) {
                onMain(new Runnable(){public void run(){ playFromAuto(mediaId); }});
            }
            @Override public void onPlayFromSearch(final String query, Bundle extras) {
                onMain(new Runnable(){public void run(){
                    session.setActive(true);
                    if (autoQueue != null && !autoQueue.isEmpty()) playTrack(autoQueue.get(autoIndex));
                    else updateSession();
                }});
            }
            @Override public boolean onMediaButtonEvent(Intent intent) {
                try {
                    android.view.KeyEvent ke = intent == null ? null
                        : (android.view.KeyEvent) intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                    if (ke != null && ke.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                        int c = ke.getKeyCode();
                        if (c == android.view.KeyEvent.KEYCODE_MEDIA_NEXT) { onSkipToNext(); return true; }
                        if (c == android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS) { onSkipToPrevious(); return true; }
                        if (c == android.view.KeyEvent.KEYCODE_MEDIA_PLAY) { onPlay(); return true; }
                        if (c == android.view.KeyEvent.KEYCODE_MEDIA_PAUSE) { onPause(); return true; }
                        if (c == android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                            onMain(new Runnable(){public void run(){ if (isPlaying()) pause(); else resume(); }});
                            return true;
                        }
                    }
                } catch (Throwable ignored) {}
                return super.onMediaButtonEvent(intent);
            }
        });
        session.setActive(true);
        /* Deliberately NO setSessionActivity: that phone-activity intent is
           what the car host fired on card tap, showing "unlock the mobile
           to open" and opening the app on the phone instead of enlarging
           on the car screen. Classic media hosts draw browse/playback
           full-screen themselves without it. */
        setSessionToken(session.getSessionToken());
        sessionReady = true;
        updateSession();
    }

    /* ---------- car browse tree ---------- */

    @Nullable
    @Override
    public BrowserRoot onGetRoot(@NonNull String clientPackageName, int clientUid,
                                 @Nullable Bundle rootHints) {
        Bundle extras = new Bundle();
        extras.putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 1);
        extras.putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1);
        extras.putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true);
        extras.putBoolean("android.media.browse.SEARCH_SUPPORTED", true);
        return new BrowserRoot(AshrafCatalog.ROOT, extras);
    }

    @Override
    public void onLoadChildren(@NonNull String parentId,
                               @NonNull Result<List<MediaBrowserCompat.MediaItem>> result) {
        result.detach();
        final String parent = parentId;
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<MediaBrowserCompat.MediaItem> items;
                try {
                    items = AshrafCatalog.children(AudioPlayerService.this, parent);
                } catch (Throwable t) {
                    Log.w(TAG, "browse " + parent + " failed: " + t);
                    items = new java.util.ArrayList<>();
                }
                /* Never hand the car an empty root: an empty browse tree
                   makes the host drop back to the phone activity. */
                if ((items == null || items.isEmpty())
                        && AshrafCatalog.ROOT.equals(parent)) {
                    items = new java.util.ArrayList<>();
                    MediaDescriptionCompat d = new MediaDescriptionCompat.Builder()
                            .setMediaId(AshrafCatalog.ROOT)
                            .setTitle("القرآن الكريم")
                            .setSubtitle(CAR_DEDICATION)
                            .build();
                    items.add(new MediaBrowserCompat.MediaItem(d,
                            MediaBrowserCompat.MediaItem.FLAG_BROWSABLE));
                }
                result.sendResult(items);
            }
        }, "ashraf-browse").start();
    }

    private void playFromAuto(String mediaId) {
        try {
            List<AshrafCatalog.Track> queue = AshrafCatalog.queueFrom(this, mediaId);
            if (queue.isEmpty()) {
                Log.w(TAG, "nothing to play for " + mediaId);
                return;
            }
            autoQueue = queue;
            autoIndex = 0;
            ensureSession();
            ensureStarted();
            playTrack(queue.get(0));
        } catch (Throwable t) {
            Log.w(TAG, "playFromAuto failed: " + t);
        }
    }

    private void playTrack(AshrafCatalog.Track track) {
        if (track == null) return;
        title = track.title == null ? "" : track.title;
        sub = track.sub == null ? "" : track.sub;
        artKey = track.artKey;
        nextUrl = null;
        if (autoQueue != null && autoQueue.size() > 1) {
            AshrafCatalog.Track nx = autoQueue.get((autoIndex + 1) % autoQueue.size());
            nextUrl = nx.url;
            nextTitle = nx.title == null ? "" : nx.title;
            nextSub = nx.sub == null ? "" : nx.sub;
            nextFallback = null;
        }
        try {
            startForegroundSafe();
        } catch (Throwable ignored) {
        }
        play(track.url);
    }

    private void next() {
        if (autoQueue != null && !autoQueue.isEmpty()) {
            autoIndex = (autoIndex + 1) % autoQueue.size();
            playTrack(autoQueue.get(autoIndex));
            return;
        }
        /* Web layer alive: it owns the queue. Dead (app closed in car):
           play the preloaded next track natively instead of nothing. */
        boolean webAlive = false;
        try { webAlive = onNext != null; if (webAlive) onNext.run(); } catch (Throwable ignored) {}
        if (webAlive) return;
        if (nextUrl != null && !nextUrl.isEmpty()) {
            title = nextTitle == null ? "" : nextTitle;
            sub = nextSub == null ? "" : nextSub;
            fallbackUrl = nextFallback;
            String u = nextUrl; nextUrl = null; nextTitle = ""; nextSub = "";
            play(u); updateSession(); updateNotification();
        }
    }

    private void previous() {
        try {
            if (mp != null && mp.getCurrentPosition() > 3000) {
                mp.seekTo(0); updateSession(); return;
            }
        } catch (Throwable ignored) {}
        if (autoQueue != null && !autoQueue.isEmpty()) {
            autoIndex = (autoIndex - 1 + autoQueue.size()) % autoQueue.size();
            playTrack(autoQueue.get(autoIndex));
            return;
        }
        boolean webAlive = false;
        try { webAlive = onPrev != null; if (webAlive) onPrev.run(); } catch (Throwable ignored) {}
        if (!webAlive) { try { if (mp != null) mp.seekTo(0); } catch (Throwable ignored) {} updateSession(); }
    }

    /** Keep the service started, not only bound, so unplugging the car does not kill playback. */
    private void ensureStarted() {
        try {
            Intent i = new Intent(this, AudioPlayerService.class);
            i.setAction("KEEPALIVE");
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(i);
            } else {
                startService(i);
            }
        } catch (Throwable t) {
            Log.w(TAG, "ensureStarted failed: " + t);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            if (intent == null) {
                return START_STICKY;
            }
            String action = intent.getAction();
            if ("PLAY".equals(action)) {
                String t = intent.getStringExtra("title");
                String s = intent.getStringExtra("sub");
                title = t == null ? "" : t;
                sub = s == null ? "" : s;
                artKey = null;
                autoQueue = null;
                String fb = intent.getStringExtra("fallback");
                fallbackUrl = fb == null || fb.isEmpty() ? null : fb;
                String nu = intent.getStringExtra("nextUrl");
                nextUrl = nu == null || nu.isEmpty() ? null : nu;
                nextTitle = intent.getStringExtra("nextTitle");
                if (nextTitle == null) nextTitle = "";
                nextSub = intent.getStringExtra("nextSub");
                if (nextSub == null) nextSub = "";
                String nfb = intent.getStringExtra("nextFallback");
                nextFallback = nfb == null || nfb.isEmpty() ? null : nfb;
                // must promote to foreground within a few seconds of startForegroundService
                startForegroundSafe();
                play(intent.getStringExtra("url"));
            } else if ("PLAY_AUTO".equals(action)) {
                startForegroundSafe();
                playFromAuto(intent.getStringExtra("mediaId"));
            } else if ("SET_NEXT".equals(action)) {
                String nu = intent.getStringExtra("nextUrl");
                nextUrl = nu == null || nu.isEmpty() ? null : nu;
                nextTitle = intent.getStringExtra("nextTitle");
                if (nextTitle == null) nextTitle = "";
                nextSub = intent.getStringExtra("nextSub");
                if (nextSub == null) nextSub = "";
                String nfb = intent.getStringExtra("nextFallback");
                nextFallback = nfb == null || nfb.isEmpty() ? null : nfb;
                queueNextIntoPlayer();
            } else if ("PAUSE".equals(action)) {
                startForegroundSafe();
                pause();
            } else if ("RESUME".equals(action)) {
                startForegroundSafe();
                resume();
            } else if ("NEXT".equals(action)) {
                next();
            } else if ("PREV".equals(action)) {
                previous();
            } else if ("STOP".equals(action)) {
                stopPlayback();
            } else {
                startForegroundSafe();
            }
        } catch (Throwable t) {
            Log.w(TAG, "onStartCommand failed: " + t);
        }
        return START_STICKY;
    }

    private void createChannel() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                if (nm == null) return;
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    NotificationChannel ch = new NotificationChannel(
                            CHANNEL_ID, "تشغيل القرآن", NotificationManager.IMPORTANCE_DEFAULT);
                    ch.setDescription("تحكم في التشغيل من الإشعار");
                    ch.setShowBadge(false);
                    ch.setSound(null, null);
                    ch.enableVibration(false);
                    nm.createNotificationChannel(ch);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "createChannel failed: " + t);
        }
    }

    private boolean isPlaying() {
        try {
            return mp != null && mp.isPlaying();
        } catch (Throwable t) {
            return false;
        }
    }

    private PendingIntent serviceIntent(String action, int req) {
        Intent i = new Intent(this, AudioPlayerService.class);
        i.setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getService(this, req, i, flags);
    }

    private static final String DEDICATION = AshrafCatalog.DEDICATION;
    /* العبارة اللي طلبها محمد أشرف تحت اسم السورة على شاشة العربية طول التشغيل */
    private static final String CAR_DEDICATION = "صدقة جارية على أرواح المسلمين والمسلمات";

    private File artworkFile() {
        try {
            File f = new File(getCacheDir(), "dedication.jpg");
            if (!f.exists() || f.length() == 0) {
                InputStream in = getAssets().open("public/assets/portrait.jpg");
                FileOutputStream out = new FileOutputStream(f);
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                in.close();
                out.close();
            }
            return f;
        } catch (Throwable t) {
            Log.w(TAG, "artwork file failed: " + t);
            return null;
        }
    }

    private Uri artworkUri() {
        try {
            File f = artworkFile();
            if (f == null) return null;
            return FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
        } catch (Throwable t) {
            Log.w(TAG, "artwork uri failed: " + t);
            return null;
        }
    }

    private Bitmap artworkBitmap() {
        try {
            File f = artworkFile();
            if (f == null) return null;
            return BitmapFactory.decodeFile(f.getAbsolutePath());
        } catch (Throwable t) {
            return null;
        }
    }

    /** The photo of whoever is reciting now, falling back to the dedication portrait. */
    private Bitmap artBitmap() {
        try {
            InputStream in = getAssets().open(AshrafCatalog.artAssetFor(artKey));
            Bitmap b = BitmapFactory.decodeStream(in);
            in.close();
            if (b != null) return b;
        } catch (Throwable t) {
            Log.w(TAG, "art bitmap failed: " + t);
        }
        return artworkBitmap();
    }

    private Bitmap carArtCache = null;
    private String carArtCacheKey = null;

    /**
     * Full-bleed 16:9 artwork for the car screen. The host only fills the
     * display when the metadata carries a large bitmap; a small portrait
     * URI alone renders as a little card in the middle (Mohammed's report:
     * «عدم مليء شاشة السيارة»). Compose a 1920x1080 canvas: the photo
     * center-cropped to fill every pixel, darkened toward the bottom so
     * the host's title and controls stay readable over it.
     */
    private Bitmap carArtBitmap() {
        try {
            String key = artKey == null ? "" : artKey;
            if (carArtCache != null && key.equals(carArtCacheKey)) return carArtCache;
            Bitmap src = artBitmap();
            if (src == null) return null;
            int W = 800, H = 450; /* 800x450 RGB_565 = 720KB, under the ~1MB binder limit (ARGB_8888 was 1.44MB and disconnected the host); 320x180 was too small and the host rendered a little card instead of filling the playback screen. Full-bleed 1280x720 also served by URI via AshrafArtProvider. */
            Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.RGB_565);
            Canvas cv = new Canvas(out);
            cv.drawColor(Color.rgb(6, 42, 38));
            float scale = Math.max((float) W / src.getWidth(), (float) H / src.getHeight());
            float dw = src.getWidth() * scale, dh = src.getHeight() * scale;
            RectF dst = new RectF((W - dw) / 2f, (H - dh) / 2f, (W + dw) / 2f, (H + dh) / 2f);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            cv.drawBitmap(src, null, dst, p);
            Paint shade = new Paint();
            shade.setShader(new android.graphics.LinearGradient(0, H * 0.35f, 0, H,
                    Color.TRANSPARENT, Color.argb(215, 0, 0, 0),
                    android.graphics.Shader.TileMode.CLAMP));
            cv.drawRect(new Rect(0, 0, W, H), shade);
            carArtCache = out;
            carArtCacheKey = key;
            return out;
        } catch (Throwable t) {
            Log.w(TAG, "car art failed: " + t);
            return null;
        }
    }

    private Notification buildNotification(boolean playing) {
        return buildNotification(playing, false);
    }

    private Notification buildNotification(boolean playing, boolean buffering) {
        /* Deliberately NO content intent launching the phone activity.
           On the car, tapping the media card fired exactly that intent:
           "not available while driving", then "unlock the mobile to
           open", then "Ashraf is opened" on the phone -- never the
           full-screen car media screen Mohammed asked for. A classic
           Android Auto media app is opened by the host itself (browse +
           playback drawn by the car); the notification only needs its
           transport actions and MediaStyle session. */
        int small = getResources().getIdentifier("ic_stat_ashraf", "drawable", getPackageName());
        if (small == 0) small = android.R.drawable.ic_media_play;
        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(small)
                .setContentTitle(title.isEmpty() ? "Ashraf" : displayTitle(title, sub))
                .setContentText(buffering ? "جاري التحميل للاستماع…" : CAR_DEDICATION)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setAutoCancel(false)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setShowWhen(false)
                .setDeleteIntent(serviceIntent("STOP", 5))
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .addAction(android.R.drawable.ic_media_previous, "السابق",
                        serviceIntent("PREV", 3))
                .addAction(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                        playing ? "إيقاف مؤقت" : "تشغيل",
                        serviceIntent(playing ? "PAUSE" : "RESUME", 1))
                .addAction(android.R.drawable.ic_media_next, "التالي",
                        serviceIntent("NEXT", 4))
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إيقاف",
                        serviceIntent("STOP", 2));
        Bitmap art = artBitmap();
        if (art != null) {
            try {
                if (art.getWidth() > 256 || art.getHeight() > 256) {
                    float sc = Math.min(256f / art.getWidth(), 256f / art.getHeight());
                    art = Bitmap.createScaledBitmap(art,
                            Math.max(1, (int) (art.getWidth() * sc)),
                            Math.max(1, (int) (art.getHeight() * sc)), true);
                }
            } catch (Throwable ignored) {
            }
            b.setLargeIcon(art);
        }
        b.setSubText(sub == null || sub.isEmpty() ? CAR_DEDICATION : sub);
        try {
            if (session != null) {
                b.setStyle(new androidx.media.app.NotificationCompat.MediaStyle()
                        .setMediaSession(session.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 3));
            }
        } catch (Throwable t) {
            Log.w(TAG, "MediaStyle failed: " + t);
        }
        return b.build();
    }

    private void startForegroundSafe() {
        try {
            Notification n = buildNotification(isPlaying());
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIF_ID, n);
            }
            return;
        } catch (Throwable t) {
            Log.w(TAG, "startForeground failed: " + t);
        }
        try {
            NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_media_play)
                    .setContentTitle(title.isEmpty() ? "Ashraf" : title)
                    .setContentText(DEDICATION)
                    .setOnlyAlertOnce(true)
                    .setOngoing(true)
                    .setAutoCancel(false)
                    .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                    .setDeleteIntent(serviceIntent("STOP", 5))
                    .addAction(isPlaying() ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                            isPlaying() ? "إيقاف مؤقت" : "تشغيل",
                            serviceIntent(isPlaying() ? "PAUSE" : "RESUME", 1))
                    .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إيقاف",
                            serviceIntent("STOP", 2));
            Notification n = b.build();
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Throwable t2) {
            Log.e(TAG, "startForeground fallback failed: " + t2);
        }
    }

    private void updateNotification() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, buildNotification(isPlaying()));
        } catch (Throwable t) {
            Log.w(TAG, "updateNotification failed: " + t);
        }
    }

    private long[] positionAndDuration() {
        long pos = 0;
        long dur = 0;
        try {
            if (mp != null) {
                pos = mp.getCurrentPosition();
                dur = mp.getDuration();
                if (dur < 0) dur = 0;
            }
        } catch (Throwable ignored) {
        }
        return new long[]{pos, dur};
    }

    /** keeps the media session and the notification in step with the real player */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            try {
                updateSession();
                if ((++tickCount % 5) == 0) updateNotification();
            } catch (Throwable ignored) {
            }
            if (mp != null) main.postDelayed(this, 1000);
        }
    };

    private void startTicker() {
        try {
            main.removeCallbacks(tick);
            main.postDelayed(tick, 500);
        } catch (Throwable ignored) {
        }
    }

    /** prepareAsync can hang forever on a dead link: give up and say so */
    private final Runnable prepareTimeout = new Runnable() {
        @Override
        public void run() {
            if (!preparing) return;
            preparing = false;
            Log.w(TAG, "prepare timed out for " + currentSrc);
            if (isLocal(currentSrc)) {
                localBroken(currentSrc);
                return;
            }
            if (currentSrc != null && retries < 2) {
                retries++;
                pendingSeekMs = lastPosMs;
                final String again = currentSrc;
                Log.w(TAG, "retrying stream after prepare timeout: " + again);
                main.postDelayed(new Runnable() {
                    @Override public void run() { play(again); }
                }, 2000);
                return;
            }
            lastError = "prepare timed out";
            releasePlayer();
            updateSession();
            updateNotification();
            try {
                if (onError != null) onError.run();
            } catch (Throwable ignored) {
            }
        }
    };

    /** «سورة هود — اسم القارئ»: reciter inside the title so even the small
     *  dashboard card (title + one line) shows who is reciting. */
    private String displayTitle(String t, String s) {
        String tt = t == null ? "" : t.trim();
        String ss = s == null ? "" : s.trim();
        if (ss.isEmpty() || tt.contains(ss)) return tt;
        return tt.isEmpty() ? ss : tt + " — " + ss;
    }

    /** Publish the queue so the car host knows prev/next items exist and
     *  shows skip-to-previous/next instead of +-10s seek buttons. */
    private void publishQueue() {
        try {
            java.util.List<MediaSessionCompat.QueueItem> q = new java.util.ArrayList<>();
            if (autoQueue != null && !autoQueue.isEmpty()) {
                int from = Math.max(0, autoIndex - 2);
                int to = Math.min(autoQueue.size(), autoIndex + 8);
                for (int i = from; i < to; i++) {
                    AshrafCatalog.Track tr = autoQueue.get(i);
                    MediaDescriptionCompat d = new MediaDescriptionCompat.Builder()
                            .setMediaId(tr.mediaId)
                            .setTitle(displayTitle(tr.title, tr.sub))
                            .setSubtitle(CAR_DEDICATION)
                            .setDescription(tr.sub == null ? CAR_DEDICATION
                                    : tr.sub + " · " + CAR_DEDICATION)
                            .setIconUri(AshrafCatalog.artUri(tr.artKey))
                                                        .build();
                    q.add(new MediaSessionCompat.QueueItem(d, i));
                }
                session.setQueue(q);
                session.setQueueTitle(CAR_DEDICATION);
                // active id is the queue-item id, which is the autoQueue index
                // (PlaybackState carries it via setActiveQueueItemId below)
            } else if (title != null && !title.isEmpty()) {
                // web-started playback: current + preloaded next, prev/next
                // still advertised and routed to the web layer callbacks
                MediaDescriptionCompat d = new MediaDescriptionCompat.Builder()
                        .setMediaId("current")
                        .setTitle(displayTitle(title, sub))
                        .setSubtitle(CAR_DEDICATION)
                        .setIconUri(AshrafCatalog.artUri(artKey))
                                                .build();
                q.add(new MediaSessionCompat.QueueItem(d, 0));
                if (nextTitle != null && !nextTitle.isEmpty()) {
                    MediaDescriptionCompat nd = new MediaDescriptionCompat.Builder()
                            .setMediaId("next")
                            .setTitle(displayTitle(nextTitle, nextSub))
                            .setSubtitle(CAR_DEDICATION)
                            .setIconUri(AshrafCatalog.artUri(artKey))
                                                    .build();
                    q.add(new MediaSessionCompat.QueueItem(nd, 1));
                }
                session.setQueue(q);
                session.setQueueTitle(CAR_DEDICATION);
            }
        } catch (Throwable t) {
            Log.w(TAG, "publishQueue failed: " + t);
        }
    }

    private String lastMetadataKey = null;

    private void updateSession() {
        try {
            if (session == null) return;
            long[] pd = positionAndDuration();
            /* The 1s ticker must only republish playback STATE. Republishing
               metadata (with bitmap) + queue every second flooded binder
               transactions to the car host and disconnected it. */
            String metaKey = title + "|" + sub + "|" + artKey + "|" + pd[1]
                    + "|" + (autoQueue == null ? 0 : autoQueue.size()) + "|" + autoIndex
                    + "|" + nextTitle;
            boolean metaChanged = !metaKey.equals(lastMetadataKey);
            if (metaChanged) lastMetadataKey = metaKey;
            Uri art = AshrafCatalog.carArtUri(artKey);
            String shownTitle = displayTitle(title, sub); if (shownTitle == null || shownTitle.isEmpty()) shownTitle = "Ashraf";
            MediaMetadataCompat.Builder md = new MediaMetadataCompat.Builder()
                    /* العنوان فيه اسم القارئ، والسطر اللي تحته العبارة كاملة */
                    .putString(MediaMetadataCompat.METADATA_KEY_TITLE, shownTitle)
                    .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, CAR_DEDICATION)
                    .putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ARTIST, CAR_DEDICATION)
                    /* album/description carry the dedication alone: prefixing
                       the reciter made the line longer and the car cut it */
                    .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, CAR_DEDICATION)
                    .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, shownTitle)
                    .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, CAR_DEDICATION)
                    .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_DESCRIPTION,
                            CAR_DEDICATION)
                    .putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI, art.toString())
                    .putString(MediaMetadataCompat.METADATA_KEY_ART_URI, art.toString())
                    .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI, art.toString());
            /* large full-bleed bitmap so the car screen fills, not a small card */
            Bitmap carArt = carArtBitmap();
            if (carArt != null) {
                md.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, carArt);
            }
            if (pd[1] > 0) {
                md.putLong(MediaMetadataCompat.METADATA_KEY_DURATION, pd[1]);
            }
            if (metaChanged) session.setMetadata(md.build());

            long actions = PlaybackStateCompat.ACTION_PLAY
                    | PlaybackStateCompat.ACTION_PAUSE
                    | PlaybackStateCompat.ACTION_PLAY_PAUSE
                    | PlaybackStateCompat.ACTION_STOP
                    | PlaybackStateCompat.ACTION_SKIP_TO_NEXT
                    | PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
                    | PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID
                    | PlaybackStateCompat.ACTION_PREPARE
                    | PlaybackStateCompat.ACTION_PREPARE_FROM_MEDIA_ID
                    | PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH
                    | PlaybackStateCompat.ACTION_SKIP_TO_QUEUE_ITEM
                    | PlaybackStateCompat.ACTION_SEEK_TO;
            int state;
            String errMsg = null;
            if (mp == null) {
                if (lastError != null && !lastError.isEmpty() && currentSrc != null
                        && currentSrc.equals(deadUrl)) {
                    state = PlaybackStateCompat.STATE_ERROR;
                    errMsg = lastError;
                } else {
                    state = PlaybackStateCompat.STATE_PAUSED; /* never NONE: host treats NONE as no active media and keeps a small non-enlarging card */
                }
            } else if (isPlaying()) {
                state = PlaybackStateCompat.STATE_PLAYING;
            } else if (preparing) {
                state = PlaybackStateCompat.STATE_BUFFERING;
            } else {
                state = PlaybackStateCompat.STATE_PAUSED;
            }
            if (metaChanged) publishQueue();
            PlaybackStateCompat.Builder pb = new PlaybackStateCompat.Builder()
                    .setActions(actions)
                    .setActiveQueueItemId(autoQueue != null && !autoQueue.isEmpty() ? autoIndex : 0)
                    .setState(state, pd[0], isPlaying() ? 1f : 0f);
            if (errMsg != null) pb.setErrorMessage(errMsg);
            session.setPlaybackState(pb.build());
        } catch (Throwable t) {
            Log.w(TAG, "updateSession failed: " + t);
        }
    }

    private int lastPosMs = 0;

    private void releasePlayer() {
        try {
            main.removeCallbacks(tick);
            main.removeCallbacks(prepareTimeout);
        } catch (Throwable ignored) {
        }
        preparing = false;
        try {
            if (mp != null && mp.isPlaying()) lastPosMs = (int) mp.getCurrentPosition();
        } catch (Throwable ignored) {
        }
        try {
            if (mp != null) {
                try {
                    mp.stop();
                } catch (Throwable ignored) {
                }
                mp.release();
            }
        } catch (Throwable t) {
            Log.w(TAG, "release failed: " + t);
        }
        mp = null;
    }

    private void setBuffering(boolean on) {
        try {
            if (session != null) {
                long actions = PlaybackStateCompat.ACTION_PLAY
                        | PlaybackStateCompat.ACTION_PAUSE
                        | PlaybackStateCompat.ACTION_PLAY_PAUSE
                        | PlaybackStateCompat.ACTION_STOP
                        | PlaybackStateCompat.ACTION_SKIP_TO_NEXT
                        | PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
                            | PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID
                    | PlaybackStateCompat.ACTION_PREPARE
                    | PlaybackStateCompat.ACTION_PREPARE_FROM_MEDIA_ID
                    | PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH
                    | PlaybackStateCompat.ACTION_SKIP_TO_QUEUE_ITEM
                    | PlaybackStateCompat.ACTION_SEEK_TO;
                session.setPlaybackState(new PlaybackStateCompat.Builder()
                        .setActions(actions)
                        .setState(on ? PlaybackStateCompat.STATE_BUFFERING
                                : PlaybackStateCompat.STATE_PAUSED, 0, 1f)
                        .build());
            }
        } catch (Throwable t) {
            Log.w(TAG, "setBuffering failed: " + t);
        }
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, buildNotification(false, on));
        } catch (Throwable t) {
            Log.w(TAG, "buffer notify failed: " + t);
        }
    }

    private static AudioPlayerService INSTANCE;

    /**
     * ExoPlayer refuses to be read from any thread but the one that built it, so
     * every accessor the web layer and the tests use hops onto the main thread.
     */
    private interface Probe {
        long read();
    }

    private static long onMain(Probe p, long fallback) {
        final long[] out = new long[]{fallback};
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            try {
                out[0] = p.read();
            } catch (Throwable ignored) {
            }
            return out[0];
        }
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        boolean posted = new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                try {
                    out[0] = p.read();
                } catch (Throwable ignored) {
                }
                latch.countDown();
            }
        });
        if (posted) {
            try {
                latch.await(3, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        }
        return out[0];
    }

    /** A one-line picture of the player, for a test that has to explain a failure. */
    public static String diagSafe() {
        final AudioPlayerService s = INSTANCE;
        if (s == null) return "no-service";
        final String[] out = new String[]{"?"};
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            try {
                out[0] = s.diagLine();
            } catch (Throwable t) {
                out[0] = "diag-err " + t;
            }
            return out[0];
        }
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        boolean posted = new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                try {
                    out[0] = s.diagLine();
                } catch (Throwable t) {
                    out[0] = "diag-err " + t;
                }
                latch.countDown();
            }
        });
        if (posted) {
            try {
                latch.await(3, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        }
        return out[0];
    }

    private String diagLine() {
        String st = "mp=null";
        try {
            if (mp != null) {
                int code = mp.getPlaybackState();
                String name;
                if (code == androidx.media3.common.Player.STATE_IDLE) name = "IDLE";
                else if (code == androidx.media3.common.Player.STATE_BUFFERING) name = "BUFFERING";
                else if (code == androidx.media3.common.Player.STATE_READY) name = "READY";
                else if (code == androidx.media3.common.Player.STATE_ENDED) name = "ENDED";
                else name = "state" + code;
                st = name + " whenReady=" + mp.getPlayWhenReady()
                        + " playing=" + mp.isPlaying()
                        + " pos=" + mp.getCurrentPosition()
                        + " dur=" + mp.getDuration();
            }
        } catch (Throwable t) {
            st = "mp-err " + t;
        }
        boolean musicActive = false;
        try {
            musicActive = audioManager != null && audioManager.isMusicActive();
        } catch (Throwable ignored) {
        }
        return st + " preparing=" + preparing + " retries=" + retries
                + " resumeOnFocus=" + resumeOnFocusGain + " musicActive=" + musicActive
                + " src=" + currentSrc + " err=" + lastError + " dead=" + deadUrl
                + " fallback=" + fallbackUrl + " lastBad=" + lastBadUrl;
    }

    public static int posMs() {
        final AudioPlayerService s = INSTANCE;
        if (s == null) return -1;
        return (int) onMain(new Probe() {
            @Override
            public long read() {
                return s.mp == null ? -1 : s.mp.getCurrentPosition();
            }
        }, -1);
    }

    public static int seekTo(final int ms) {
        final AudioPlayerService s = INSTANCE;
        if (s == null) return -1;
        return (int) onMain(new Probe() {
            @Override
            public long read() {
                if (s.mp == null) return -1;
                s.mp.seekTo((long) Math.max(0, ms));
                s.updateSession();
                return s.mp.getCurrentPosition();
            }
        }, -1);
    }

    /** the car host draws its playback screen from this token */
    public static android.support.v4.media.session.MediaSessionCompat.Token sessionTokenSafe() {
        try {
            if (INSTANCE != null && INSTANCE.session != null) return INSTANCE.session.getSessionToken();
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** true while a track is loaded (playing, paused or buffering): the car
     *  session uses this to open straight on the full-screen playback
     *  template when the dashboard card is tapped. */
    public static boolean hasActivePlaybackSafe() {
        try {
            AudioPlayerService s = INSTANCE;
            return s != null && s.mp != null
                    && s.title != null && !s.title.isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static String currentSrcSafe() {
        try {
            AudioPlayerService s = INSTANCE;
            if (s != null && s.currentSrc != null) return s.currentSrc;
        } catch (Throwable ignored) {
        }
        return "";
    }

    public static int durationMs() {
        final AudioPlayerService s = INSTANCE;
        if (s == null) return 0;
        return (int) onMain(new Probe() {
            @Override
            public long read() {
                return s.mp == null ? 0 : s.mp.getDuration();
            }
        }, 0);
    }

    public static boolean playingNow() {
        final AudioPlayerService s = INSTANCE;
        if (s == null) return false;
        return onMain(new Probe() {
            @Override
            public long read() {
                return s.mp != null && s.mp.isPlaying() ? 1 : 0;
            }
        }, 0) == 1;
    }

    private static boolean isLocal(String url) {
        return url != null && (url.startsWith("file:") || url.startsWith("content:") || url.startsWith("/"));
    }

    /** A downloaded copy is only worth playing when it is really there and not a stub. */
    private boolean localUsable(String url) {
        try {
            if (url.startsWith("content:")) {
                android.os.ParcelFileDescriptor p =
                        getContentResolver().openFileDescriptor(android.net.Uri.parse(url), "r");
                if (p == null) return false;
                long n = p.getStatSize();
                p.close();
                return n < 0 || n >= 1024;
            }
            String path = url.startsWith("file:") ? android.net.Uri.parse(url).getPath() : url;
            if (path == null) return false;
            java.io.File f = new java.io.File(path);
            // Existence+size only: header gate rejected valid downloads
            // and forced network streaming, which fails offline.
            return f.exists() && f.length() >= 1024;
        } catch (Throwable t) {
            Log.w(TAG, "local check failed: " + t);
            return false;
        }
    }

    private boolean hasNetwork() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                    getSystemService(android.content.Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            android.net.Network n = cm.getActiveNetwork();
            if (n == null) return false;
            android.net.NetworkCapabilities caps = cm.getNetworkCapabilities(n);
            return caps != null && caps.hasCapability(
                    android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable t) {
            return true;
        }
    }

    /** Downloaded copy unusable: tell the app; stream only when online. */
    private void localBroken(String url) {
        Log.w(TAG, "downloaded copy unusable: " + url);
        String bad = fallbackUrl;
        releasePlayer();
        lastBadUrl = bad == null ? "" : bad;
        try {
            if (onLocalBad != null) onLocalBad.run();
        } catch (Throwable ignored) {
        }
        if (bad != null && !bad.isEmpty() && !bad.equals(url) && hasNetwork()) {
            play(bad);
            return;
        }
        updateSession();
        updateNotification();
    }

    private void play(final String url) {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    play(url);
                }
            });
            return;
        }
        try {
            if (url == null || url.isEmpty()) return;
            currentSrc = url;
            if (url.equals(deadUrl) && System.currentTimeMillis() - deadAt < 60000) {
                Log.w(TAG, "refusing to retry a link that just failed: " + url);
                releasePlayer();
                updateSession();
                updateNotification();
                return;
            }
            if (isLocal(url) && !localUsable(url)) {
                localBroken(url);
                return;
            }
            releasePlayer();
            androidx.media3.datasource.DefaultHttpDataSource.Factory httpFactory =
                    new androidx.media3.datasource.DefaultHttpDataSource.Factory()
                            .setUserAgent("Ashraf/1.0 (Android; ExoPlayer)")
                            .setConnectTimeoutMs(15000)
                            .setReadTimeoutMs(30000)
                            .setAllowCrossProtocolRedirects(true);
            androidx.media3.datasource.DefaultDataSource.Factory dataFactory =
                    new androidx.media3.datasource.DefaultDataSource.Factory(this, httpFactory);
            androidx.media3.exoplayer.LoadControl loadControl =
                    new androidx.media3.exoplayer.DefaultLoadControl.Builder()
                            .setBufferDurationsMs(15000, 120000, 1000, 3000)
                            .build();
            /* ملفات قديمة بتردد ٨٠٠٠: لو الفكّاك الأساسي رفضها جرّب البديل */
            androidx.media3.exoplayer.DefaultRenderersFactory renderers =
                    new androidx.media3.exoplayer.DefaultRenderersFactory(this)
                            .setEnableDecoderFallback(true);
            mp = new androidx.media3.exoplayer.ExoPlayer.Builder(this, renderers)
                    .setMediaSourceFactory(new androidx.media3.exoplayer.source.DefaultMediaSourceFactory(dataFactory))
                    .setLoadControl(loadControl)
                    .build();
            mp.setAudioAttributes(new androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                    .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(), false);
            mp.addListener(new androidx.media3.common.Player.Listener() {
                @Override
                public void onPlaybackStateChanged(int state) {
                    if (state == androidx.media3.common.Player.STATE_READY) {
                        preparing = false;
                        main.removeCallbacks(prepareTimeout);
                        retries = 0;
                        if (pendingSeekMs > 0) {
                            try {
                                mp.seekTo(pendingSeekMs);
                            } catch (Throwable ignored) {
                            }
                            pendingSeekMs = -1;
                        }
                        setBuffering(false);
                        updateSession();
                        updateNotification();
                    } else if (state == androidx.media3.common.Player.STATE_BUFFERING) {
                        setBuffering(true);
                    } else if (state == androidx.media3.common.Player.STATE_ENDED) {
                        onFinished();
                    }
                }

                @Override
                public void onMediaItemTransition(
                        androidx.media3.common.MediaItem mediaItem, int reason) {
                    if (reason != androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                        return;
                    }
                    /* ExoPlayer already crossed into the preloaded next track. */
                    title = nextTitle == null ? "" : nextTitle;
                    sub = nextSub == null ? "" : nextSub;
                    currentSrc = nextUrl;
                    fallbackUrl = nextFallback;
                    nextUrl = null;
                    retries = 0;
                    preparing = false;
                    try {
                        if (mp != null && mp.getMediaItemCount() > 1) mp.removeMediaItem(0);
                    } catch (Throwable ignored) {
                    }
                    if (autoQueue != null && !autoQueue.isEmpty()) {
                        autoIndex = (autoIndex + 1) % autoQueue.size();
                        if (autoQueue.size() > 1) {
                            AshrafCatalog.Track nx =
                                    autoQueue.get((autoIndex + 1) % autoQueue.size());
                            nextUrl = nx.url;
                            nextTitle = nx.title == null ? "" : nx.title;
                            nextSub = nx.sub == null ? "" : nx.sub;
                            nextFallback = null;
                            queueNextIntoPlayer();
                        }
                    } else {
                        try {
                            if (onAdvanced != null) onAdvanced.run();
                        } catch (Throwable ignored) {
                        }
                    }
                    updateSession();
                    updateNotification();
                }

                @Override
                public void onPlayerError(androidx.media3.common.PlaybackException error) {
                    Log.w(TAG, "player error " + error.getErrorCodeName() + ": " + error.getMessage());
                    preparing = false;
                    main.removeCallbacks(prepareTimeout);
                    if (isLocal(currentSrc)) {
                        localBroken(currentSrc);
                        return;
                    }
                    if (currentSrc != null && retries < 2) {
                        retries++;
                        pendingSeekMs = lastPosMs;
                        final String again = currentSrc;
                        main.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                play(again);
                            }
                        }, 3000);
                        return;
                    }
                    lastError = error.getErrorCodeName();
                    deadUrl = currentSrc == null ? "" : currentSrc;
                    deadAt = System.currentTimeMillis();
                    releasePlayer();
                    updateSession();
                    updateNotification();
                    try {
                        if (onError != null) onError.run();
                    } catch (Throwable ignored) {
                    }
                }
            });
            android.net.Uri src = url.startsWith("/")
                    ? android.net.Uri.fromFile(new java.io.File(url))
                    : android.net.Uri.parse(url);
            if (nextUrl != null && !nextUrl.isEmpty() && !nextUrl.equals(url)) {
                /* Gapless: hand ExoPlayer the next track now so it preloads it
                   and crosses over in the same second the current one ends —
                   no ended->JS->new player round trip, no 1s gap. */
                android.net.Uri nsrc = nextUrl.startsWith("/")
                        ? android.net.Uri.fromFile(new java.io.File(nextUrl))
                        : android.net.Uri.parse(nextUrl);
                java.util.List<androidx.media3.common.MediaItem> items =
                        new java.util.ArrayList<>();
                items.add(androidx.media3.common.MediaItem.fromUri(src));
                items.add(androidx.media3.common.MediaItem.fromUri(nsrc));
                mp.setMediaItems(items);
            } else {
                mp.setMediaItem(androidx.media3.common.MediaItem.fromUri(src));
            }
            requestFocus();
            setBuffering(true);
            preparing = true;
            main.removeCallbacks(prepareTimeout);
            main.postDelayed(prepareTimeout, isLocal(url) ? 20000 : 90000); /* ملفات أرشيف كبيرة بطيئة البدء: مهلة أطول للبث */
            startTicker();
            updateSession();
            mp.prepare();
            mp.play();
        } catch (Throwable t) {
            Log.w(TAG, "play failed: " + t);
            lastError = String.valueOf(t);
            deadUrl = url == null ? "" : url;
            deadAt = System.currentTimeMillis();
            releasePlayer();
            updateSession();
            try {
                if (onError != null) onError.run();
            } catch (Throwable ignored) {
            }
        }
    }

    /** Append/replace the preloaded next item in the running player. */
    private void queueNextIntoPlayer() {
        try {
            if (mp == null || nextUrl == null || nextUrl.isEmpty()) return;
            android.net.Uri nsrc = nextUrl.startsWith("/")
                    ? android.net.Uri.fromFile(new java.io.File(nextUrl))
                    : android.net.Uri.parse(nextUrl);
            androidx.media3.common.MediaItem item =
                    androidx.media3.common.MediaItem.fromUri(nsrc);
            if (mp.getMediaItemCount() > 1) {
                mp.replaceMediaItem(1, item);
            } else {
                mp.addMediaItem(item);
            }
        } catch (Throwable t) {
            Log.w(TAG, "queueNext failed: " + t);
        }
    }

    /** end of track: the car queue moves on, otherwise the app decides */
    private void onFinished() {
        try {
            if (autoQueue != null && !autoQueue.isEmpty()) {
                next();
                return;
            }
            if (onEnded != null) {
                onEnded.run();
                return;
            }
        } catch (Throwable ignored) {
        }
        updateSession();
        updateNotification();
    }

    private void pause() {
        try {
            if (mp != null && mp.isPlaying()) mp.pause();
        } catch (Throwable t) {
            Log.w(TAG, "pause failed: " + t);
        }
        updateSession();
        updateNotification();
    }

    private void resume() {
        try {
            if (session != null) session.setActive(true);
            if (mp != null && !mp.isPlaying()) mp.play();
            else if (mp == null && autoQueue != null && !autoQueue.isEmpty()) {
                playTrack(autoQueue.get(Math.min(autoIndex, autoQueue.size() - 1)));
                return;
            } else if (mp == null && currentSrc != null && !currentSrc.isEmpty()) {
                play(currentSrc);
                return;
            }
        } catch (Throwable t) {
            Log.w(TAG, "resume failed: " + t);
        }
        updateSession();
        updateNotification();
    }

    /** Car host sent STOP (card dismissed / source switched): pause but keep
        the session active and the service foreground. Full stopPlayback()
        here setActive(false)+stopSelf(), which disconnected Android Auto
        ("Ashraf is opened" then gone) and left nothing to reopen. */
    private void pauseKeepAlive() {
        try {
            if (mp != null && mp.isPlaying()) mp.pause();
            if (session != null) session.setActive(true);
            startForegroundSafe();
        } catch (Throwable t) {
            Log.w(TAG, "pauseKeepAlive failed: " + t);
        }
        updateSession();
        updateNotification();
    }

    private void stopPlayback() {
        try {
            releasePlayer();
            autoQueue = null;
            if (session != null) session.setActive(false);
        } catch (Throwable t) {
            Log.w(TAG, "stop failed: " + t);
        }
        try {
            stopForeground(true);
        } catch (Throwable t) {
            Log.w(TAG, "stopForeground failed: " + t);
        }
        stopSelf();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        try {
            if (mp != null && mp.isPlaying()) {
                startForegroundSafe();
                updateNotification();
                return;
            }
            if (mp != null) {
                /* Paused but a car host may still be bound to the browse
                   service: killing the service here disconnected the car
                   after the phone was unlocked/opened. Stay foreground. */
                startForegroundSafe();
                updateSession();
                updateNotification();
                return;
            }
        } catch (Throwable t) {
            Log.w(TAG, "onTaskRemoved failed: " + t);
        }
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        if (INSTANCE == this) INSTANCE = null;
        try {
            if (noisyReceiver != null) {
                unregisterReceiver(noisyReceiver);
                noisyReceiver = null;
            }
        } catch (Throwable t) {
            Log.w(TAG, "unregister noisy failed: " + t);
        }
        try {
            if (audioManager != null) audioManager.abandonAudioFocus(focusListener);
        } catch (Throwable ignored) {
        }
        try {
            releasePlayer();
            if (session != null) {
                session.setActive(false);
                session.release();
            }
            session = null;
            sessionReady = false;
        } catch (Throwable t) {
            Log.w(TAG, "onDestroy failed: " + t);
        }
        super.onDestroy();
    }
}
