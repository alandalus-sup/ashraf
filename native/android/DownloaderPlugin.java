package com.alandalus.ashraf.player;

import android.app.DownloadManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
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
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

import org.json.JSONArray;
import org.json.JSONObject;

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
            /* Every app-specific place a download may have landed across
               versions (DownloadManager external Music, Capacitor DATA
               internal, background service, plugin downloadFile nesting a
               folder per file). Missing a folder here used to make the web
               layer drop the index entry and the download "stop working",
               so scan all of them, recursively. */
            java.util.List<File> roots = new java.util.ArrayList<>();
            Context c = getContext();
            File extMusic = c.getExternalFilesDir(Environment.DIRECTORY_MUSIC);
            if (extMusic != null) roots.add(new File(extMusic, "ashraf"));
            roots.add(new File(c.getFilesDir(), "ashraf-audio"));
            roots.add(new File(c.getFilesDir(), "ashraf"));
            File extRoot = c.getExternalFilesDir(null);
            if (extRoot != null) {
                roots.add(new File(extRoot, "ashraf-audio"));
                roots.add(new File(extRoot, "ashraf"));
            }
            File extDl = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (extDl != null) roots.add(new File(extDl, "ashraf"));
            File extDocs = c.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
            if (extDocs != null) roots.add(new File(extDocs, "ashraf-audio"));
            JSArray arr = new JSArray();
            JSArray dirs = new JSArray();
            java.util.Set<String> seenDirs = new java.util.HashSet<>();
            for (File dir : roots) {
                if (dir == null || !seenDirs.add(dir.getAbsolutePath())) continue;
                dirs.put(dir.getAbsolutePath());
                scanInto(dir, 0, arr);
            }
            JSObject res = new JSObject();
            res.put("files", arr);
            res.put("dirs", dirs);
            call.resolve(res);
        } catch (Throwable t) {
            call.reject("مش قادر أقرأ الملفات: " + t.getMessage());
        }
    }

    private void scanInto(File dir, int depth, JSArray arr) {
        if (dir == null || depth > 3) return;
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f == null) continue;
            if (f.isDirectory()) { scanInto(f, depth + 1, arr); continue; }
            if (!f.isFile() || f.getName().endsWith(".part")) continue;
            JSObject o = new JSObject();
            o.put("name", f.getName());
            o.put("size", f.length());
            o.put("path", f.getAbsolutePath());
            o.put("audio", AshrafCatalog.looksLikeAudio(f));
            arr.put(o);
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

    /* ---------- background downloads (foreground service) ----------
     * Before: the JS layer polled DownloadManager and cancelled it after
     * 20s without byte movement, then fell back to an in-WebView fetch --
     * both die when Mohammed leaves the app, so downloads stopped.
     * Now the queue lives natively: a dataSync foreground service with a
     * progress notification downloads sequentially with resume, the queue
     * is persisted, and leaving/killing the UI does not stop it. */
    static final String BG_PREFS = "ashraf_bgdl";
    static final String BG_QUEUE = "queue";
    static final String BG_DONE = "done";
    static final String BG_FAILED = "failed";
    static volatile String bgActive = "";
    static volatile long bgBytes = 0, bgTotal = 0;
    static volatile boolean bgStop = false;

    static JSONArray bgArr(Context c, String k) {
        try { return new JSONArray(c.getSharedPreferences(BG_PREFS, Context.MODE_PRIVATE).getString(k, "[]")); }
        catch (Throwable t) { return new JSONArray(); }
    }
    static void bgPut(Context c, String k, JSONArray a) {
        c.getSharedPreferences(BG_PREFS, Context.MODE_PRIVATE).edit().putString(k, a.toString()).apply();
    }

    @PluginMethod
    public void enqueueBg(PluginCall call) {
        try {
            JSArray items = call.getArray("items");
            if (items == null || items.length() == 0) { call.reject("items مطلوبة"); return; }
            Context c = getContext();
            JSONArray q = bgArr(c, BG_QUEUE);
            java.util.Set<String> have = new java.util.HashSet<>();
            for (int i = 0; i < q.length(); i++) have.add(q.optJSONObject(i).optString("name"));
            int added = 0;
            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.getJSONObject(i);
                String url = it.optString("url"), name = it.optString("name");
                if (!url.startsWith("http") || name.isEmpty() || have.contains(name)) continue;
                JSONObject o = new JSONObject();
                o.put("url", url); o.put("name", name);
                o.put("title", it.optString("title", "تحميل"));
                q.put(o); have.add(name); added++;
            }
            bgPut(c, BG_QUEUE, q);
            bgStop = false;
            Intent svc = new Intent(c, DownloadService.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(svc); else c.startService(svc);
            JSObject o = new JSObject(); o.put("added", added); o.put("queued", q.length());
            call.resolve(o);
        } catch (Throwable t) { call.reject("مش قادر أبدأ التحميل في الخلفية: " + t.getMessage()); }
    }

    @PluginMethod
    public void bgStatus(PluginCall call) {
        try {
            Context c = getContext();
            JSObject o = new JSObject();
            o.put("queued", bgArr(c, BG_QUEUE).length());
            o.put("active", bgActive); o.put("bytes", bgBytes); o.put("total", bgTotal);
            JSArray done = new JSArray();
            JSONArray d = bgArr(c, BG_DONE);
            for (int i = 0; i < d.length(); i++) {
                JSONObject x = d.optJSONObject(i); if (x == null) continue;
                JSObject y = new JSObject(); y.put("url", x.optString("url")); y.put("path", x.optString("path"));
                done.put(y);
            }
            o.put("done", done);
            JSArray failed = new JSArray();
            JSONArray f = bgArr(c, BG_FAILED);
            for (int i = 0; i < f.length(); i++) failed.put(f.optString(i));
            o.put("failed", failed);
            call.resolve(o);
        } catch (Throwable t) { call.reject(t.getMessage()); }
    }

    @PluginMethod
    public void cancelBg(PluginCall call) {
        try {
            bgStop = true;
            bgPut(getContext(), BG_QUEUE, new JSONArray());
            getContext().stopService(new Intent(getContext(), DownloadService.class));
            call.resolve();
        } catch (Throwable t) { call.reject(t.getMessage()); }
    }

    public static class DownloadService extends Service {
        private Thread worker;
        @Override public IBinder onBind(Intent i) { return null; }

        @Override public int onStartCommand(Intent intent, int flags, int startId) {
            if (intent != null && "stop".equals(intent.getAction())) {
                bgStop = true; bgPut(this, BG_QUEUE, new JSONArray());
                stopForeground(true); stopSelf(); return START_NOT_STICKY;
            }
            startForeground(92051, notif("بيجهّز التحميل…", 0, 0, 0));
            if (worker == null || !worker.isAlive()) {
                worker = new Thread(this::runQueue, "ashraf-bgdl");
                worker.start();
            }
            return START_STICKY;
        }

        private Notification notif(String text, long bytes, long total, int remaining) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26 && nm != null && nm.getNotificationChannel("ashraf_dl") == null) {
                NotificationChannel ch = new NotificationChannel("ashraf_dl", "التحميلات", NotificationManager.IMPORTANCE_LOW);
                nm.createNotificationChannel(ch);
            }
            Intent stop = new Intent(this, DownloadService.class).setAction("stop");
            PendingIntent pi = PendingIntent.getService(this, 92052, stop,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, "ashraf_dl") : new Notification.Builder(this);
            b.setContentTitle("Ashraf — بيحمّل في الخلفية")
             .setContentText(text + (total > 0 ? "  " + Math.min(100, bytes * 100 / total) + "%" : "")
                     + (remaining > 1 ? "  (باقي " + remaining + ")" : ""))
             .setSmallIcon(android.R.drawable.stat_sys_download)
             .setOngoing(true).setOnlyAlertOnce(true)
             .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إيقاف", pi);
            if (total > 0) b.setProgress(100, (int) Math.min(100, bytes * 100 / total), false);
            else b.setProgress(0, 0, true);
            return b.build();
        }

        private void runQueue() {
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    try { startForeground(92051, notif("بيحمّل…", 0, 0, bgArr(this, BG_QUEUE).length()),
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC); } catch (Throwable ignored) { }
                }
                while (!bgStop) {
                    JSONArray q = bgArr(this, BG_QUEUE);
                    if (q.length() == 0) break;
                    JSONObject it = q.optJSONObject(0);
                    if (it == null) { removeHead(); continue; }
                    String url = it.optString("url"), name = it.optString("name"), title = it.optString("title", "تحميل");
                    bgActive = name;
                    File dir = new File(getExternalFilesDir(Environment.DIRECTORY_MUSIC), "ashraf");
                    if (!dir.exists()) dir.mkdirs();
                    File out = new File(dir, name + ".mp3");
                    boolean ok = out.exists() && out.length() >= 1024 && AshrafCatalog.looksLikeAudio(out);
                    for (int attempt = 0; !ok && attempt < 4 && !bgStop; attempt++) {
                        try { ok = downloadOne(url, out, title, q.length()); }
                        catch (Throwable t) { try { Thread.sleep(3000L * (attempt + 1)); } catch (Throwable ignored) { } }
                    }
                    removeHead();
                    if (ok) recordDone(url, out); else recordFailed(url);
                    bgBytes = 0; bgTotal = 0;
                }
            } finally {
                bgActive = "";
                stopForeground(true); stopSelf();
            }
        }

        private void removeHead() {
            JSONArray q = bgArr(this, BG_QUEUE);
            JSONArray n = new JSONArray();
            for (int i = 1; i < q.length(); i++) n.put(q.optJSONObject(i));
            bgPut(this, BG_QUEUE, n);
        }

        private void recordDone(String url, File out) {
            JSONArray d = bgArr(this, BG_DONE);
            boolean seen = false;
            for (int i = 0; i < d.length(); i++) if (url.equals(d.optJSONObject(i).optString("url"))) seen = true;
            if (!seen) {
                try { JSONObject o = new JSONObject(); o.put("url", url); o.put("path", out.getAbsolutePath()); d.put(o); }
                catch (Throwable ignored) { }
                bgPut(this, BG_DONE, d);
            }
            // merge into the local index the car/player read
            try {
                SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
                JSONObject map = new JSONObject(sp.getString(KEY_MAP, "{}"));
                map.put(url, out.getAbsolutePath());
                sp.edit().putString(KEY_MAP, map.toString()).apply();
            } catch (Throwable ignored) { }
        }

        private void recordFailed(String url) {
            JSONArray f = bgArr(this, BG_FAILED);
            for (int i = 0; i < f.length(); i++) if (url.equals(f.optString(i))) return;
            f.put(url); bgPut(this, BG_FAILED, f);
        }

        private boolean downloadOne(String url, File out, String title, int remaining) throws Exception {
            File part = new File(out.getParent(), out.getName() + ".part");
            String cur = url;
            for (int hop = 0; hop < 8; hop++) {
                HttpURLConnection cn = (HttpURLConnection) new URL(cur).openConnection();
                cn.setConnectTimeout(30000); cn.setReadTimeout(60000);
                cn.setInstanceFollowRedirects(false);
                cn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Ashraf");
                cn.setRequestProperty("Accept", "audio/*,*/*");
                long have = part.exists() ? part.length() : 0;
                if (have > 0) cn.setRequestProperty("Range", "bytes=" + have + "-");
                int code = cn.getResponseCode();
                if (code >= 300 && code < 400) {
                    String loc = cn.getHeaderField("Location");
                    cn.disconnect();
                    if (loc == null) return false;
                    cur = new URL(new URL(cur), loc).toString();
                    continue;
                }
                if (code == 416 && have >= 1024) { // already complete
                    cn.disconnect();
                    if (out.exists()) out.delete();
                    return part.renameTo(out);
                }
                if (code != 200 && code != 206) { cn.disconnect(); throw new java.io.IOException("HTTP " + code); }
                boolean append = code == 206 && have > 0;
                long total = cn.getContentLengthLong();
                bgTotal = total > 0 ? (append ? have + total : total) : 0;
                bgBytes = append ? have : 0;
                NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                long lastNotif = 0;
                try (InputStream in = cn.getInputStream();
                     FileOutputStream fos = new FileOutputStream(part, append)) {
                    byte[] buf = new byte[65536]; int n;
                    while ((n = in.read(buf)) > 0) {
                        if (bgStop) return false;
                        fos.write(buf, 0, n); bgBytes += n;
                        long now = System.currentTimeMillis();
                        if (nm != null && now - lastNotif > 1000) {
                            lastNotif = now;
                            int pct = bgTotal > 0 ? (int) (bgBytes * 100 / bgTotal) : 0;
                            nm.notify(92051, notif(title + " — " + pct + "%", bgBytes, bgTotal, remaining));
                        }
                    }
                } finally { cn.disconnect(); }
                if (part.length() < 1024) return false;
                if (bgTotal > 0 && part.length() < bgTotal) throw new java.io.IOException("ناقص");
                if (out.exists()) out.delete();
                return part.renameTo(out);
            }
            return false;
        }
    }
}
