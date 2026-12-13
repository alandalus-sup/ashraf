package com.alandalus.ashraf.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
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

    private Notification buildNotification(boolean playing) {
        PendingIntent open = null;
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            open = PendingIntent.getActivity(this, 0, launch, flags);
        } catch (Throwable t) {
            Log.w(TAG, "open intent failed: " + t);
        }
        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title.isEmpty() ? "Ashraf" : title)
                .setContentText(sub)
                .setOnlyAlertOnce(true)
                .setOngoing(playing)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .addAction(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                        playing ? "إيقاف مؤقت" : "تشغيل",
                        serviceIntent(playing ? "PAUSE" : "RESUME", 1))
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إيقاف",
                        serviceIntent("STOP", 2));
        if (open != null) b.setContentIntent(open);
        try {
            if (session != null && Build.VERSION.SDK_INT >= 21) {
                b.setStyle(new androidx.media.app.NotificationCompat.MediaStyle()
                        .setMediaSession(android.support.v4.media.session.MediaSessionCompat.Token.fromToken(session.getSessionToken()))
                        .setShowActionsInCompactView(0, 1));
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
        } catch (Throwable t) {
            Log.w(TAG, "startForeground failed: " + t);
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
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, sub)
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, "Ashraf");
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

    private void play(String url) {
        try {
            if (url == null || url.isEmpty()) return;
            releasePlayer();
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            mp.setDataSource(url);
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mediaPlayer) {
                    try {
                        mediaPlayer.start();
                    } catch (Throwable t) {
                        Log.w(TAG, "start failed: " + t);
                    }
                    updateSession();
                    updateNotification();
                }
            });
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mediaPlayer) {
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
