package com.alandalus.ashraf.player;

import android.content.Intent;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.Session;
import androidx.car.app.media.MediaPlaybackManager;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;

import android.support.v4.media.session.MediaSessionCompat;

/**
 * One car session. Its only real job is to hand the car the app's media session
 * token, so the host can draw the playback template from the real player state.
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

    @Override
    public Screen onCreateScreen(Intent intent) {
        registerToken();
        String action = intent == null ? null : intent.getAction();
        if (action != null && action.contains("SHOW_MEDIA_PLAYBACK")) {
            return new AshrafCarPlaybackScreen(getCarContext());
        }
        /* Default entry is the full-screen browse list, not the playback
           template: with nothing playing that template is a dead end
           ("open the app on your phone"). */
        return new AshrafCarBrowseScreen(getCarContext(), AshrafCatalog.ROOT, "Ashraf");
    }
}
