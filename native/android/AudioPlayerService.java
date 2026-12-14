package com.alandalus.ashraf.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.support.v4.media.MediaBrowserCompat;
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
    private static final String CHANNEL_ID = "ashraf_playback";
    private static final int NOTIF_ID = 4711;

    private MediaPlayer mp;

    /* Playlist hooks: the web layer owns the queue, the service asks it to advance. */
    public static Runnable onEnded = null;
    public static Runnable onNext = null;
    public static Runnable onPrev = null;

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

    /* The web layer hears about a broken download so it can delete and fetch it again. */
    public static Runnable onLocalBad = null;
    public static Runnable onError = null;
    public static String lastBadUrl = "";
    public static String lastError = "";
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
        session.setCallback(new MediaSessionCompat.Callback() {
            @Override
            public void onPlay() {
                if (mp == null && autoQueue != null && !autoQueue.isEmpty()) {
                    playTrack(autoQueue.get(autoIndex));
                    return;
                }
                resume();
            }

            @Override
            public void onPause() {
                pause();
            }

            @Override
            public void onStop() {
                stopPlayback();
            }

            @Override
            public void onSkipToNext() {
                next();
            }

            @Override
            public void onSkipToPrevious() {
                previous();
            }

            @Override
            public void onSeekTo(long pos) {
                seekTo((int) pos);
            }

            @Override
            public void onPlayFromMediaId(String mediaId, Bundle extras) {
                playFromAuto(mediaId);
            }
        });
        session.setActive(true);
        setSessionToken(session.getSessionToken());
        sessionReady = true;
        updateSession();
    }

    /* ---------- car browse tree ---------- */

    @Nullable
    @Override
    public BrowserRoot onGetRoot(@NonNull String clientPackageName, int clientUid,
                                 @Nullable Bundle rootHints) {
        return new BrowserRoot(AshrafCatalog.ROOT, null);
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
        try {
            if (onNext != null) onNext.run();
        } catch (Throwable ignored) {
        }
    }

    private void previous() {
        if (autoQueue != null && !autoQueue.isEmpty()) {
            autoIndex = (autoIndex - 1 + autoQueue.size()) % autoQueue.size();
            playTrack(autoQueue.get(autoIndex));
            return;
        }
        try {
            if (onPrev != null) onPrev.run();
        } catch (Throwable ignored) {
        }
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
                // must promote to foreground within a few seconds of startForegroundService
                startForegroundSafe();
                play(intent.getStringExtra("url"));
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
                            CHANNEL_ID, "تشغيل القرآن", NotificationManager.IMPORTANCE_LOW);
                    ch.setDescription("تحكم في التشغيل من الإشعار");
                    ch.setShowBadge(false);
                    ch.setSound(null, null);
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

    private Notification buildNotification(boolean playing) {
        return buildNotification(playing, false);
    }

    private Notification buildNotification(boolean playing, boolean buffering) {
        PendingIntent open = null;
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            open = PendingIntent.getActivity(this, 0, launch, flags);
        } catch (Throwable t) {
            Log.w(TAG, "open intent failed: " + t);
        }
        int small = android.R.drawable.ic_media_play;
        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(small)
                .setContentTitle(title.isEmpty() ? "Ashraf" : title)
                .setContentText(buffering ? "جاري التحميل للاستماع…" : sub)
                .setOnlyAlertOnce(true)
                .setOngoing(playing)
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
        if (open != null) b.setContentIntent(open);
        Bitmap art = artBitmap();
        if (art != null) b.setLargeIcon(art);
        b.setSubText(DEDICATION);
        try {
            if (session != null) {
                b.setStyle(new androidx.media.app.NotificationCompat.MediaStyle()
                        .setMediaSession(session.getSessionToken())
                        .setShowActionsInCompactView(1, 2));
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
                    .setOnlyAlertOnce(true);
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

    private void updateSession() {
        try {
            if (session == null) return;
            long[] pd = positionAndDuration();
            Uri art = AshrafCatalog.artUri(artKey);
            MediaMetadataCompat.Builder md = new MediaMetadataCompat.Builder()
                    .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                    /* الاسم اللي العربية بتعرضه تحت عنوان السورة: القارئ + سطر الصدقة */
                    .putString(MediaMetadataCompat.METADATA_KEY_ARTIST,
                            sub == null || sub.isEmpty() ? DEDICATION : sub + " · " + DEDICATION)
                    .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, DEDICATION)
                    .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, title)
                    .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, sub)
                    .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_DESCRIPTION, DEDICATION)
                    .putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI, art.toString())
                    .putString(MediaMetadataCompat.METADATA_KEY_ART_URI, art.toString())
                    .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI, art.toString());
            if (pd[1] > 0) {
                md.putLong(MediaMetadataCompat.METADATA_KEY_DURATION, pd[1]);
            }
            session.setMetadata(md.build());

            long actions = PlaybackStateCompat.ACTION_PLAY
                    | PlaybackStateCompat.ACTION_PAUSE
                    | PlaybackStateCompat.ACTION_PLAY_PAUSE
                    | PlaybackStateCompat.ACTION_STOP
                    | PlaybackStateCompat.ACTION_SKIP_TO_NEXT
                    | PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
                    | PlaybackStateCompat.ACTION_SEEK_TO
                    | PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID;
            int state;
            if (mp == null) {
                state = PlaybackStateCompat.STATE_NONE;
            } else if (isPlaying()) {
                state = PlaybackStateCompat.STATE_PLAYING;
            } else if (preparing) {
                state = PlaybackStateCompat.STATE_BUFFERING;
            } else {
                state = PlaybackStateCompat.STATE_PAUSED;
            }
            session.setPlaybackState(new PlaybackStateCompat.Builder()
                    .setActions(actions)
                    .setState(state, pd[0], isPlaying() ? 1f : 0f)
                    .build());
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
            if (mp != null && mp.isPlaying()) lastPosMs = mp.getCurrentPosition();
        } catch (Throwable ignored) {
        }
        try {
            if (mp != null) {
                mp.reset();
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
                        | PlaybackStateCompat.ACTION_STOP;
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

    public static int posMs() {
        try {
            if (INSTANCE != null && INSTANCE.mp != null) return INSTANCE.mp.getCurrentPosition();
        } catch (Throwable ignored) {
        }
        return -1;
    }

    public static int seekTo(int ms) {
        try {
            if (INSTANCE != null && INSTANCE.mp != null) {
                INSTANCE.mp.seekTo(Math.max(0, ms));
                INSTANCE.updateSession();
                return INSTANCE.mp.getCurrentPosition();
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    public static String currentSrcSafe() {
        try {
            if (INSTANCE != null && INSTANCE.currentSrc != null) return INSTANCE.currentSrc;
        } catch (Throwable ignored) {
        }
        return "";
    }

    public static int durationMs() {
        try {
            if (INSTANCE != null && INSTANCE.mp != null) return INSTANCE.mp.getDuration();
        } catch (Throwable ignored) {
        }
        return 0;
    }

    public static boolean playingNow() {
        try {
            if (INSTANCE != null && INSTANCE.mp != null) return INSTANCE.mp.isPlaying();
        } catch (Throwable ignored) {
        }
        return false;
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
                return n < 0 || n > 20000;
            }
            String path = url.startsWith("file:") ? android.net.Uri.parse(url).getPath() : url;
            if (path == null) return false;
            java.io.File f = new java.io.File(path);
            return f.exists() && f.length() > 20000
                    && AshrafCatalog.looksLikeAudio(f);
        } catch (Throwable t) {
            Log.w(TAG, "local check failed: " + t);
            return false;
        }
    }

    /** The downloaded file is missing, empty or unplayable: tell the app and stream instead. */
    private void localBroken(String url) {
        Log.w(TAG, "downloaded copy unusable: " + url);
        String bad = fallbackUrl;
        releasePlayer();
        lastBadUrl = bad == null ? "" : bad;
        try {
            if (onLocalBad != null) onLocalBad.run();
        } catch (Throwable ignored) {
        }
        if (bad != null && !bad.isEmpty() && !bad.equals(url)) {
            play(bad);
            return;
        }
        updateSession();
        updateNotification();
    }

    private void play(String url) {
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
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            if (url.startsWith("content:")) {
                mp.setDataSource(getApplicationContext(), android.net.Uri.parse(url));
            } else if (url.startsWith("file:")) {
                mp.setDataSource(android.net.Uri.parse(url).getPath());
            } else if (url.startsWith("/")) {
                mp.setDataSource(url);
            } else {
                mp.setDataSource(url);
            }
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mediaPlayer) {
                    preparing = false;
                    main.removeCallbacks(prepareTimeout);
                    try {
                        mediaPlayer.start();
                    } catch (Throwable t) {
                        Log.w(TAG, "start failed: " + t);
                    }
                    retries = 0;
                    if (pendingSeekMs > 0) {
                        try {
                            mediaPlayer.seekTo(pendingSeekMs);
                        } catch (Throwable ignored) {
                        }
                        pendingSeekMs = -1;
                    }
                    setBuffering(false);
                    updateSession();
                    updateNotification();
                }
            });
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mediaPlayer) {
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
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mediaPlayer, int what, int extra) {
                    Log.w(TAG, "player error " + what + "/" + extra);
                    preparing = false;
                    main.removeCallbacks(prepareTimeout);
                    if (isLocal(currentSrc)) {
                        localBroken(currentSrc);
                        return true;
                    }
                    // a call, a dropped connection: come back to the same spot
                    if (currentSrc != null && retries < 2) {
                        retries++;
                        pendingSeekMs = lastPosMs;
                        final String again = currentSrc;
                        Log.w(TAG, "retrying " + again + " at " + pendingSeekMs + "ms");
                        main.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                play(again);
                            }
                        }, 3000);
                        return true;
                    }
                    /* خلصت المحاولات: نوقف المشغّل تمامًا، والحالة تبان فاشلة.
                       مهم: return true عشان الـMediaPlayer ميعملش onCompletion
                       ويعيد التشغيل في حلقة لا نهائية. */
                    lastError = "player error " + what + "/" + extra;
                    deadUrl = currentSrc == null ? "" : currentSrc;
                    deadAt = System.currentTimeMillis();
                    releasePlayer();
                    updateSession();
                    updateNotification();
                    try {
                        if (onError != null) onError.run();
                    } catch (Throwable ignored) {
                    }
                    return true;
                }
            });
            requestFocus();
            setBuffering(true);
            preparing = true;
            main.removeCallbacks(prepareTimeout);
            main.postDelayed(prepareTimeout, 20000);
            startTicker();
            updateSession();
            mp.prepareAsync();
        } catch (Throwable t) {
            Log.w(TAG, "play failed: " + t);
        }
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
            if (mp != null && !mp.isPlaying()) mp.start();
        } catch (Throwable t) {
            Log.w(TAG, "resume failed: " + t);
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
