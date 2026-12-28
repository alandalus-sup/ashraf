package com.alandalus.ashraf.player;

import android.app.DownloadManager;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.File;

/**
 * Downloads through Android's DownloadManager: follows redirects, retries and
 * resumes on flaky connections, and keeps going while the app is in the
 * background. Files land in the app-specific external Music folder, so no
 * storage permission is needed.
 */
@CapacitorPlugin(name = "Downloader")
public class DownloaderPlugin extends Plugin {

    private DownloadManager dm() {
        return (DownloadManager) getContext().getSystemService(Context.DOWNLOAD_SERVICE);
    }

    private File target(String name) {
        File dir = new File(getContext().getExternalFilesDir(Environment.DIRECTORY_MUSIC), "ashraf");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, name + ".mp3");
    }

    @PluginMethod
    public void enqueue(PluginCall call) {
        try {
            String url = call.getString("url");
            if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) {
                call.reject("رابط غير صالح");
                return;
            }
            String name = call.getString("name", "");
            if (name == null || name.isEmpty()) name = "a" + System.currentTimeMillis();
            File out = target(name);
            if (out.exists()) out.delete();
            // Clear earlier stuck/queued downloads for this same file
            // (e.g. paused at 0%): they block/rename the new one.
            try {
                Cursor c = dm().query(new DownloadManager.Query());
                if (c != null) {
                    int iId = c.getColumnIndex(DownloadManager.COLUMN_ID);
                    int iFile = c.getColumnIndex(DownloadManager.COLUMN_LOCAL_FILENAME);
                    int iStatus = c.getColumnIndex(DownloadManager.COLUMN_STATUS);
                    while (c.moveToNext()) {
                        String f = iFile >= 0 ? c.getString(iFile) : null;
                        int st = iStatus >= 0 ? c.getInt(iStatus) : 0;
                        if (f != null && f.endsWith("/" + name + ".mp3")
                                && st != DownloadManager.STATUS_SUCCESSFUL && iId >= 0) {
                            dm().remove(c.getLong(iId));
                        }
                    }
                    c.close();
                }
            } catch (Throwable ignored) { }
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            r.setTitle(call.getString("title", "تحميل"));
            r.setDescription("Ashraf");
            r.setAllowedOverMetered(true);
            r.setAllowedOverRoaming(true);
            r.addRequestHeader("User-Agent", "Mozilla/5.0 (Linux; Android) Ashraf");
            r.addRequestHeader("Accept", "audio/*,*/*");
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);
            r.setDestinationInExternalFilesDir(getContext(), Environment.DIRECTORY_MUSIC, "ashraf/" + name + ".mp3");
            long id = dm().enqueue(r);
            JSObject o = new JSObject();
            o.put("id", id);
            o.put("path", out.getAbsolutePath());
            call.resolve(o);
        } catch (Throwable t) {
            call.reject("مش قادر أبدأ التنزيل: " + t.getMessage());
        }
    }

    private Long parseId(PluginCall call) {
        Long id = call.getLong("id");
        if (id == null) {
            // JS numbers cross the Capacitor bridge as Double/Integer,
            // so getLong() can be null even though an id was sent.
            Object raw = call.getData() == null ? null : call.getData().opt("id");
            if (raw instanceof Number) id = ((Number) raw).longValue();
            else if (raw instanceof String) {
                try { id = Long.parseLong((String) raw); } catch (Throwable ignored) { }
            }
        }
        return id;
    }

    @PluginMethod
    public void status(PluginCall call) {
        try {
            Long id = parseId(call);
            if (id == null) {
                call.reject("id مطلوب");
                return;
            }
            DownloadManager.Query q = new DownloadManager.Query().setFilterById(id);
            Cursor c = dm().query(q);
            JSObject o = new JSObject();
            if (c != null && c.moveToFirst()) {
                int st = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                long soFar = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                long total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                int reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON));
                o.put("status", st);
                o.put("bytes", soFar);
                o.put("total", total);
                o.put("reason", reason);
                o.put("done", st == DownloadManager.STATUS_SUCCESSFUL);
                o.put("failed", st == DownloadManager.STATUS_FAILED);
                c.close();
            } else {
                o.put("missing", true);
            }
            call.resolve(o);
        } catch (Throwable t) {
            call.reject("مش قادر أقرأ حالة التنزيل: " + t.getMessage());
        }
    }


    /** Shared with the car (AshrafCatalog): url -> file on the device. */
    public static final String PREFS = "ashraf_local";
    public static final String KEY_MAP = "map";

    @PluginMethod
    public void sync(PluginCall call) {
        try {
            String map = call.getString("map", "");
            if (map == null) map = "";
            getContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_MAP, map).apply();
            JSObject o = new JSObject();
            o.put("ok", true);
            call.resolve(o);
        } catch (Throwable t) {
            call.reject("مش قادر أحدّث فهرس الملفات: " + t.getMessage());
        }
    }

    /**
     * Lists what is actually on the device in the app's audio folder, with real
     * byte sizes. The web layer uses it so a downloaded surah shows ✓ because
     * the file is there, not because of a remembered flag.
     */
    @PluginMethod
    public void scan(PluginCall call) {
        try {
            File ext = new File(getContext().getExternalFilesDir(Environment.DIRECTORY_MUSIC), "ashraf");
            File internal = new File(getContext().getFilesDir(), "ashraf-audio");
            JSArray arr = new JSArray();
            JSArray dirs = new JSArray();
            for (File dir : new File[]{ext, internal}) {
                dirs.put(dir.getAbsolutePath());
                File[] fs = dir.listFiles();
                if (fs == null) continue;
                for (File f : fs) {
                    if (f == null || !f.isFile()) continue;
                    JSObject o = new JSObject();
                    o.put("name", f.getName());
                    o.put("size", f.length());
                    o.put("path", f.getAbsolutePath());
                    o.put("audio", AshrafCatalog.looksLikeAudio(f));
                    arr.put(o);
                }
            }
            JSObject res = new JSObject();
            res.put("files", arr);
            res.put("dirs", dirs);
            call.resolve(res);
        } catch (Throwable t) {
            call.reject("مش قادر أقرأ الملفات: " + t.getMessage());
        }
    }
    @PluginMethod
    public void cancel(PluginCall call) {
        try {
            // getLong() alone was null for JS numbers, so a stuck download
            // was never actually removed and kept blocking its file.
            Long id = parseId(call);
            if (id != null) dm().remove(id);
            call.resolve();
        } catch (Throwable t) {
            call.reject("مش قادر أوقف التنزيل: " + t.getMessage());
        }
    }
}
