package com.alandalus.ashraf.player;

import android.content.Intent;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.ScreenManager;
import androidx.car.app.Session;
import androidx.car.app.media.MediaPlaybackManager;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;

import android.support.v4.media.session.MediaSessionCompat;

/**
 * One car session. Its only real job is to hand the car the app's media session
 * token, so the host can draw the playback template from the real player state.
 *
 * Tapping the dashboard media card must enlarge to the full-screen playback
 * template. The host asks for that with an intent whose action is
 * ACTION_SHOW_MEDIA_PLAYBACK / ACTION_MEDIA_SHOW_PLAYBACK_VIEW, delivered to
 * onCreateScreen for a fresh session or to onNewIntent when a session already
 * exists. Both paths are handled here; without onNewIntent the tap did
 * nothing and the small dashboard card never grew.
 */
public class AshrafCarSession extends Session {

    public AshrafCarSession() {
        try {
            getLifecycle().addObserver(new LifecycleEventObserver() {
                @Override
                public void onStateChanged(LifecycleOwner source, Lifecycle.Event event) {
                    if (event == Lifecycle.Event.ON_CREATE || event == Lifecycle.Event.ON_START) {
                        registerToken();
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /** safe to call repeatedly: the host keeps the last token it was given */
    void registerToken() {
        try {
            MediaSessionCompat.Token token = AudioPlayerService.sessionTokenSafe();
            if (token == null) return;
            MediaPlaybackManager mgr = (MediaPlaybackManager)
                    getCarContext().getCarService(CarContext.MEDIA_PLAYBACK_SERVICE);
            if (mgr != null) mgr.registerMediaPlaybackToken(token);
        } catch (Throwable ignored) {
        }
    }

    /** true when the host is asking to see the playback screen */
    private static boolean wantsPlayback(Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (action == null) return false;
        return action.contains("SHOW_MEDIA_PLAYBACK")
                || action.contains("SHOW_PLAYBACK")
                || action.contains("MEDIA_SHOW_PLAYBACK")
                || action.contains("MEDIA_TEMPLATE");
    }

    @Override
    public Screen onCreateScreen(Intent intent) {
        registerToken();
        /* Dashboard card tap, or opening the app while something is playing:
           go straight to the full-screen playback template. */
        if (wantsPlayback(intent) || AudioPlayerService.hasActivePlaybackSafe()) {
            return new AshrafCarPlaybackScreen(getCarContext());
        }
        /* Default entry with nothing playing is the full-screen browse list,
           not the playback template: with nothing playing that template is a
           dead end ("open the app on your phone"). */
        return new AshrafCarBrowseScreen(getCarContext(), AshrafCatalog.ROOT, "Ashraf");
    }

    @Override
    public void onNewIntent(Intent intent) {
        registerToken();
        if (!wantsPlayback(intent) && !AudioPlayerService.hasActivePlaybackSafe()) return;
        try {
            ScreenManager sm = getCarContext().getCarService(ScreenManager.class);
            if (sm == null) return;
            Screen top = sm.getTop();
            if (top instanceof AshrafCarPlaybackScreen) {
                top.invalidate();
                return;
            }
            sm.push(new AshrafCarPlaybackScreen(getCarContext()));
        } catch (Throwable ignored) {
        }
    }
}
