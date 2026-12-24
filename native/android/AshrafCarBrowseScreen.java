package com.alandalus.ashraf.player;

import android.content.Intent;
import android.os.Build;
import android.support.v4.media.MediaBrowserCompat;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.Header;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;

import java.util.List;

/**
 * Full-screen browse inside the car: sections, reciters, surahs, tawashih and
 * radio, straight from AshrafCatalog. Before this screen existed the car
 * session only had the playback template, so with nothing playing the host
 * showed "open the app on your phone" and tapping it did nothing.
 * Tapping a playable row starts AudioPlayerService with the whole section as
 * its queue (next/previous and gapless auto-advance live in the service),
 * then shows the playback template with prev/play-pause/next.
 */
public class AshrafCarBrowseScreen extends Screen {

    private final String parentId;
    private final String title;

    public AshrafCarBrowseScreen(CarContext carContext, String parentId, String title) {
        super(carContext);
        this.parentId = parentId == null ? AshrafCatalog.ROOT : parentId;
        this.title = title == null || title.isEmpty() ? "Ashraf" : title;
        ensureService();
    }

    /** The playback template needs a live media session token. */
    private void ensureService() {
        try {
            Intent i = new Intent(getCarContext(), AudioPlayerService.class);
            i.setAction("KEEPALIVE");
            if (Build.VERSION.SDK_INT >= 26) {
                getCarContext().startForegroundService(i);
            } else {
                getCarContext().startService(i);
            }
        } catch (Throwable ignored) {
        }
    }

    private void play(String mediaId) {
        try {
            Intent i = new Intent(getCarContext(), AudioPlayerService.class);
            i.setAction("PLAY_AUTO");
            i.putExtra("mediaId", mediaId);
            if (Build.VERSION.SDK_INT >= 26) {
                getCarContext().startForegroundService(i);
            } else {
                getCarContext().startService(i);
            }
        } catch (Throwable ignored) {
        }
        try {
            getScreenManager().push(new AshrafCarPlaybackScreen(getCarContext()));
        } catch (Throwable ignored) {
        }
    }

    @Override
    public Template onGetTemplate() {
        ItemList.Builder list = new ItemList.Builder();
        List<MediaBrowserCompat.MediaItem> items;
        try {
            items = AshrafCatalog.childrenCar(getCarContext(), parentId);
        } catch (Throwable t) {
            items = new java.util.ArrayList<>();
        }
        if (items.isEmpty()) {
            list.addItem(new Row.Builder()
                    .setTitle("مفيش حاجة هنا دلوقتي")
                    .addText(AshrafCatalog.DEDICATION)
                    .build());
        }
        for (final MediaBrowserCompat.MediaItem item : items) {
            final String id = item.getMediaId();
            CharSequence t = item.getDescription().getTitle();
            CharSequence sub = item.getDescription().getSubtitle();
            Row.Builder row = new Row.Builder()
                    .setTitle(t == null ? "" : t.toString());
            if (sub != null && sub.length() > 0) row.addText(sub.toString());
            if (item.isBrowsable()) {
                row.setBrowsable(true);
                row.setOnClickListener(new androidx.car.app.model.OnClickListener() {
                    @Override
                    public void onClick() {
                        CharSequence tt = item.getDescription().getTitle();
                        getScreenManager().push(new AshrafCarBrowseScreen(
                                getCarContext(), id, tt == null ? "" : tt.toString()));
                    }
                });
            } else if (item.isPlayable()) {
                row.setOnClickListener(new androidx.car.app.model.OnClickListener() {
                    @Override
                    public void onClick() {
                        play(id);
                    }
                });
            }
            list.addItem(row.build());
        }
        boolean root = AshrafCatalog.ROOT.equals(parentId);
        Header.Builder header = new Header.Builder()
                .setTitle(root ? AshrafCatalog.DEDICATION : title)
                .setStartHeaderAction(root ? Action.APP_ICON : Action.BACK);
        /* live playback button: jumps to the full-screen playback template.
           A plain custom action, not Action.MEDIA_PLAYBACK: that standard
           action is row/FAB-only on newer car hosts and carries a
           permission lint that can fail the release build. */
        if (AudioPlayerService.hasActivePlaybackSafe()) {
            try {
                header.addEndHeaderAction(new Action.Builder()
                        .setTitle("التشغيل")
                        .setOnClickListener(new androidx.car.app.model.OnClickListener() {
                            @Override
                            public void onClick() {
                                getScreenManager().push(
                                        new AshrafCarPlaybackScreen(getCarContext()));
                            }
                        })
                        .build());
            } catch (Throwable ignored) {
            }
        }
        return new ListTemplate.Builder()
                .setSingleList(list.build())
                .setHeader(header.build())
                .build();
    }
}
