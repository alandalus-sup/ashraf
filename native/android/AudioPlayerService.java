package com.alandalus.ashraf.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Foreground service that owns audio playback natively, so audio keeps playing
 * after the app is backgrounded or the task is removed.
 * Every call is wrapped: a failure must never kill the app.
 */
public class AudioPlayerService extends Service {

    private static final String TAG = "AshrafAudio";
    private static final String CHANNEL_ID = "ashraf_playback";
    private static final int NOTIF_ID = 4711;

    private MediaPlayer mp;

    /* Playlist hooks: the web layer owns the queue, the service asks it to advance. */
    public static Runnable onEnded = null;
    public static Runnable onNext = null;
    public static Runnable onPrev = null;
    private MediaSession session;
    private String title = "";
    private String sub = "";

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        INSTANCE = this;
        try {
            createChannel();
            session = new MediaSession(this, "AshrafAudio");
            session.setCallback(new MediaSession.Callback() {
                @Override
                public void onPlay() {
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
                    try {
                        if (onNext != null) onNext.run();
                    } catch (Throwable ignored) {
                    }
                }

                @Override
                public void onSkipToPrevious() {
                    try {
                        if (onPrev != null) onPrev.run();
                    } catch (Throwable ignored) {
                    }
                }
            });
            session.setActive(true);
        } catch (Throwable t) {
            Log.w(TAG, "onCreate failed: " + t);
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
                if (onNext != null) onNext.run();
            } else if ("PREV".equals(action)) {
                if (onPrev != null) onPrev.run();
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

    private static final String DEDICATION = "صدقة جارية على روح المرحوم محمد أشرف خليل";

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
        Bitmap art = artworkBitmap();
        if (art != null) b.setLargeIcon(art);
        b.setSubText(DEDICATION);
        try {
            if (session != null && Build.VERSION.SDK_INT >= 21) {
                b.setStyle(new androidx.media.app.NotificationCompat.MediaStyle()
                        .setMediaSession(android.support.v4.media.session.MediaSessionCompat.Token.fromToken(session.getSessionToken()))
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

    private void updateSession() {
        try {
            if (session == null) return;
            MediaMetadata.Builder md = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, DEDICATION)
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, "Ashraf")
                    .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, DEDICATION);
            Uri art = artworkUri();
            if (art != null) {
                md.putString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, art.toString());
                md.putString(MediaMetadata.METADATA_KEY_ART_URI, art.toString());
                md.putString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI, art.toString());
            }
            session.setMetadata(md.build());
            long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP;
            PlaybackState.Builder st = new PlaybackState.Builder()
                    .setActions(actions)
                    .setState(isPlaying() ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                            0, 1f);
            session.setPlaybackState(st.build());
        } catch (Throwable t) {
            Log.w(TAG, "updateSession failed: " + t);
        }
    }

    private void releasePlayer() {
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
            if (session == null) return;
            PlaybackState.Builder st = new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                            | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP)
                    .setState(on ? PlaybackState.STATE_BUFFERING : PlaybackState.STATE_PAUSED, 0, 1f);
            session.setPlaybackState(st.build());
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
                return INSTANCE.mp.getCurrentPosition();
            }
        } catch (Throwable ignored) {
        }
        return -1;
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

    private void play(String url) {
        try {
            if (url == null || url.isEmpty()) return;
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
            } else {
                mp.setDataSource(url);
            }
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mediaPlayer) {
                    try {
                        mediaPlayer.start();
                    } catch (Throwable t) {
                        Log.w(TAG, "start failed: " + t);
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
                    updateSession();
                    updateNotification();
                    return false;
                }
            });
            setBuffering(true);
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
    public void onDestroy() {
        if (INSTANCE == this) INSTANCE = null;
        try {
            releasePlayer();
            if (session != null) {
                session.setActive(false);
                session.release();
            }
        } catch (Throwable t) {
            Log.w(TAG, "onDestroy failed: " + t);
        }
        super.onDestroy();
    }
}
