package com.alandalus.ashraf.player;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.media.MediaPlaybackManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.Header;
import androidx.car.app.model.Template;
import androidx.car.app.media.model.MediaPlaybackTemplate;

import android.support.v4.media.session.MediaSessionCompat;

/**
 * The car's now-playing screen. The host fills in the artwork, the title and the
 * transport controls from the app's MediaSession; the header is ours, and it
 * carries the dedication line so it stays on screen the whole time.
 */
public class AshrafCarPlaybackScreen extends Screen {

    public AshrafCarPlaybackScreen(CarContext carContext) {
        super(carContext);
        registerToken();
    }

    /** the host needs the token before it can draw the playback template */
    private void registerToken() {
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
    public Template onGetTemplate() {
        registerToken();
        Header header = new Header.Builder()
                .setTitle(AshrafCatalog.DEDICATION)
                .setStartHeaderAction(Action.BACK)
                .build();
        return new MediaPlaybackTemplate.Builder()
                .setHeader(header)
                .build();
    }
}
