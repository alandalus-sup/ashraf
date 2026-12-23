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
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            r.setTitle(call.getString("title", "تحميل"));
            r.setDescription("Ashraf");
            r.setAllowedOverMetered(true);
            r.setAllowedOverRoaming(true);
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

    @PluginMethod
    public void status(PluginCall call) {
        try {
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
            Long id = call.getLong("id");
            if (id != null) dm().remove(id);
            call.resolve();
        } catch (Throwable t) {
            call.reject("مش قادر أوقف التنزيل: " + t.getMessage());
        }
    }
}
