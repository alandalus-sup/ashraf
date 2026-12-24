package com.alandalus.ashraf.player;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.media.MediaPlaybackManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.Header;
import androidx.car.app.model.OnClickListener;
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
        /* Browse button: when this screen is the root (dashboard card tap),
           BACK would leave the app, so give a way into the lists too. */
        Action browse = new Action.Builder()
                .setTitle("تصفح")
                .setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick() {
                        getScreenManager().push(new AshrafCarBrowseScreen(
                                getCarContext(), AshrafCatalog.ROOT, "Ashraf"));
                    }
                })
                .build();
        Header header = new Header.Builder()
                .setTitle(AshrafCatalog.DEDICATION)
                .setStartHeaderAction(Action.BACK)
                .addEndHeaderAction(browse)
                .build();
        return new MediaPlaybackTemplate.Builder()
                .setHeader(header)
                .build();
    }
}
