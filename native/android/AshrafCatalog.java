package com.alandalus.ashraf.player;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.MediaDescriptionCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds the Android Auto browse tree from the same data files the web layer uses,
 * so the car shows exactly the reciters, surahs and radio stations the app has.
 */
public final class AshrafCatalog {

    private static final String TAG = "AshrafAuto";

    public static final String ROOT = "root";
    public static final String RECITERS = "reciters";
    public static final String RADIO = "radio";
    public static final String AQAIDIYA = "aqaidiya";
    public static final String TAWASHIH = "tawashih";
    public static final String TAWASHIH_PREFIX = "t|";
    public static final String IBTIHALAT = "ibtihalat";
    public static final String IBTIHALAT_PREFIX = "ib|";
    public static final String RAMSONGS = "ramsongs";
    public static final String RAMSONGS_PREFIX = "rs|";
    public static final String CHUNK_PREFIX = "c|";
    public static final String RECITER_PREFIX = "reciters|";
    public static final String SURAH_PREFIX = "s|";
    public static final String RADIO_PREFIX = "r|";
    public static final String AUTHORITY = "com.alandalus.ashraf.art";
    public static final String DEDICATION = "صدقة جارية على أرواح المسلمين والمسلمات";

    private static final String RECITERS_JSON = "public/data/reciters.json";
    private static final String SURAHS_JSON = "public/data/surahs.json";
    private static final String RADIO_JSON = "public/data/radio.json";
    private static final String TAWASHIH_JSON = "public/data/tawashih.json";
    private static final String IBTIHALAT_JSON = "public/data/ibtihalat.json";
    private static final String RAMSONGS_JSON = "public/data/ramadan-songs.json";

    public static final class Reciter {
        public final String id;
        public final String name;
        public final String style;
        public final String rewaya;
        public final String base;
        public final List<Integer> surahs = new ArrayList<>();

        Reciter(String id, String name, String style, String rewaya, String base) {
            this.id = id;
            this.name = name;
            this.style = style;
            this.rewaya = rewaya;
            this.base = base;
        }
    }

    public static final class Station {
        public final String name;
        public final String sub;
        public final String url;

        Station(String name, String sub, String url) {
            this.name = name;
            this.sub = sub;
            this.url = url;
        }
    }

    /** One thing the car can play: a surah of a reciter, or a live radio stream. */
    public static final class Track {
        public final String mediaId;
        public final String url;
        public final String title;
        public final String sub;
        public final String artKey;

        Track(String mediaId, String url, String title, String sub, String artKey) {
            this.mediaId = mediaId;
            this.url = url;
            this.title = title;
            this.sub = sub;
            this.artKey = artKey;
        }
    }

    private static List<Reciter> reciters;
    private static List<Station> stations;
    private static List<Track> tawashih;
    private static List<Track> ibtihalat;
    private static List<Track> ramSongs;
    private static List<String> surahNames;

    private AshrafCatalog() {
    }

    /* ---------- data files ---------- */

    private static String readAsset(Context ctx, String path) throws Exception {
        InputStream in = ctx.getAssets().open(path);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return new String(out.toByteArray(), "UTF-8");
    }

    public static synchronized List<Reciter> reciters(Context ctx) {
        if (reciters != null) return reciters;
        List<Reciter> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(readAsset(ctx, RECITERS_JSON));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("id", "");
                String base = o.optString("base", "");
                if (id.isEmpty() || base.isEmpty()) continue;
                Reciter r = new Reciter(id, o.optString("name", id), o.optString("style", ""),
                        o.optString("rewaya", ""), base);
                JSONArray s = o.optJSONArray("surahs");
                if (s != null) {
                    for (int k = 0; k < s.length(); k++) {
                        int n = s.optInt(k, 0);
                        if (n >= 1 && n <= 114) r.surahs.add(n);
                    }
                }
                if (!r.surahs.isEmpty()) out.add(r);
            }
        } catch (Throwable t) {
            Log.w(TAG, "reciters.json failed: " + t);
        }
        reciters = out;
        return reciters;
    }

    public static synchronized List<String> surahNames(Context ctx) {
        if (surahNames != null) return surahNames;
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(readAsset(ctx, SURAHS_JSON));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                out.add(o == null ? "" : o.optString("name", ""));
            }
        } catch (Throwable t) {
            Log.w(TAG, "surahs.json failed: " + t);
        }
        surahNames = out;
        return surahNames;
    }

    public static synchronized List<Station> stations(Context ctx) {
        if (stations != null) return stations;
        List<Station> out = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(readAsset(ctx, RADIO_JSON));
            JSONArray arr = root.optJSONArray("items");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String url = o.optString("url", "");
                    if (!url.startsWith("http")) continue;
                    out.add(new Station(o.optString("name", ""), o.optString("sub", ""), url));
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "radio.json failed: " + t);
        }
        stations = out;
        return out;
    }

    /** التواشيح: same data/tawashih.json the web layer lists. */
    public static synchronized List<Track> tawashih(Context ctx) {
        if (tawashih != null) return tawashih;
        List<Track> out = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(readAsset(ctx, TAWASHIH_JSON));
            JSONArray arr = root.optJSONArray("items");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String url = o.optString("url", "");
                    if (!url.startsWith("http")) continue;
                    out.add(new Track(TAWASHIH_PREFIX + i, url,
                            o.optString("t", ""), o.optString("sub", ""), null));
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "tawashih.json failed: " + t);
        }
        tawashih = out;
        return tawashih;
    }

    /** الابتهالات: same data/ibtihalat.json the web layer lists. */
    public static synchronized List<Track> ibtihalat(Context ctx) {
        if (ibtihalat != null) return ibtihalat;
        List<Track> out = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(readAsset(ctx, IBTIHALAT_JSON));
            JSONArray arr = root.optJSONArray("items");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String url = o.optString("url", "");
                    if (!url.startsWith("http")) continue;
                    out.add(new Track(IBTIHALAT_PREFIX + i, url,
                            o.optString("t", ""), o.optString("sub", ""), null));
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "ibtihalat.json failed: " + t);
        }
        ibtihalat = out;
        return ibtihalat;
    }

    /** أغاني رمضان: male voices only, same data/ramadan-songs.json. */
    public static synchronized List<Track> ramSongs(Context ctx) {
        if (ramSongs != null) return ramSongs;
        List<Track> out = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(readAsset(ctx, RAMSONGS_JSON));
            JSONArray arr = root.optJSONArray("items");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String url = o.optString("url", "");
                    if (!url.startsWith("http")) continue;
                    out.add(new Track(RAMSONGS_PREFIX + i, url,
                            o.optString("t", ""), o.optString("sub", ""), null));
                }
            }
        } catch (Throwable t) { Log.w(TAG, "ramadan-songs.json failed: " + t); }
        ramSongs = out;
        return ramSongs;
    }

    /* ---------- art ---------- */

    /** The bundled photo for a reciter, or the dedication portrait when there is none. */
    public static String artAssetFor(String reciterId) {
        String file = null;
        if ("alafasy".equals(reciterId)) file = "mishary.jpg";
        else if ("maher".equals(reciterId)) file = "maher.jpg";
        else if ("jibreel".equals(reciterId)) file = "jebril.jpg";
        else if ("qatami".equals(reciterId)) file = "qatami.jpg";
        else if ("abbad".equals(reciterId)) file = "fares.jpg";
        if (file == null) return "public/assets/portrait.jpg";
        return "public/assets/reciters/" + file;
    }

    /** Wide 16:9 artwork URI the car host can fetch full-bleed. */
    public static Uri carArtUri(String reciterId) {
        if (reciterId == null || reciterId.isEmpty()) {
            return Uri.parse("content://" + AUTHORITY + "/car/portrait");
        }
        return Uri.parse("content://" + AUTHORITY + "/car/" + Uri.encode(reciterId));
    }

    public static Uri artUri(String reciterId) {
        if (reciterId == null || reciterId.isEmpty()) {
            return Uri.parse("content://" + AUTHORITY + "/portrait");
        }
        return Uri.parse("content://" + AUTHORITY + "/reciter/" + Uri.encode(reciterId));
    }

    /* ---------- browse tree ---------- */

    private static MediaBrowserCompat.MediaItem folder(String id, String title, String sub, Uri icon) {
        MediaDescriptionCompat.Builder d = new MediaDescriptionCompat.Builder()
                .setMediaId(id)
                .setTitle(title)
                .setSubtitle(sub);
        if (icon != null) d.setIconUri(icon);
        return new MediaBrowserCompat.MediaItem(d.build(), MediaBrowserCompat.MediaItem.FLAG_BROWSABLE);
    }

    private static MediaBrowserCompat.MediaItem playable(String id, String title, String sub, Uri icon) {
        MediaDescriptionCompat.Builder d = new MediaDescriptionCompat.Builder()
                .setMediaId(id)
                .setTitle(title)
                .setSubtitle(sub)
                .setDescription(DEDICATION);
        if (icon != null) d.setIconUri(icon);
        return new MediaBrowserCompat.MediaItem(d.build(), MediaBrowserCompat.MediaItem.FLAG_PLAYABLE);
    }

    public static String surahTitle(Context ctx, int n) {
        List<String> names = surahNames(ctx);
        String name = (n >= 1 && n <= names.size()) ? names.get(n - 1) : "";
        if (name == null || name.isEmpty()) return "سورة " + n;
        return "سورة " + name;
    }

    public static String surahUrl(Reciter r, int n) {
        return r.base + String.format(java.util.Locale.US, "%03d", n) + ".mp3";
    }

    /** A file only counts as audio when its first bytes really are an audio container. */
    public static boolean looksLikeAudio(java.io.File f) {
        java.io.RandomAccessFile r = null;
        try {
            if (f == null || !f.isFile() || f.length() < 1024) return false;
            r = new java.io.RandomAccessFile(f, "r");
            byte[] b = new byte[12];
            int n = r.read(b);
            if (n < 3) return false;
            int b0 = b[0] & 0xff, b1 = b[1] & 0xff;
            if (b0 == 'I' && b1 == 'D' && (b[2] & 0xff) == '3') return true;      // ID3 tag
            if (b0 == 0xFF && (b1 & 0xE0) == 0xE0) return true;                    // mpeg/ADTS frame
            // mp4/m4a: 4-byte box size first, then "ftyp" at offset 4
            if (n >= 8 && b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p') return true;
            if (b0 == 'O' && b1 == 'g' && (b[2] & 0xff) == 'g') return true;       // ogg
            if (b0 == 'R' && b1 == 'I' && (b[2] & 0xff) == 'F') return true;       // wav
            if (b0 == 'f' && b1 == 'L' && (b[2] & 0xff) == 'a') return true;       // flac
            return false;
        } catch (Throwable t) {
            return false;
        } finally {
            try {
                if (r != null) r.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** The downloaded copy of a url, when the file is really on the device. */
    public static String localFor(Context ctx, String url) {
        try {
            if (ctx == null || url == null || url.isEmpty()) return null;
            String json = ctx.getSharedPreferences("ashraf_local", Context.MODE_PRIVATE)
                    .getString("map", "");
            if (json == null || json.isEmpty()) return null;
            org.json.JSONObject o = new org.json.JSONObject(json);
            String p = o.optString(url, "");
            if (p == null || p.isEmpty()) return null;
            String path = p.startsWith("file:") ? android.net.Uri.parse(p).getPath() : p;
            if (path == null || path.isEmpty()) return null;
            java.io.File f = new java.io.File(path);
            if (!f.exists() || f.length() < 1024) return null; // short ayahs can be <20KB
            // Let the player judge the format: a strict header gate rejected
            // valid downloads and forced streaming (fails offline).
            return "file://" + f.getAbsolutePath();
        } catch (Throwable t) {
            Log.w(TAG, "localFor failed: " + t);
            return null;
        }
    }

    /** Prefer the downloaded file so the car keeps working without a connection. */
    public static String playUrl(Context ctx, Reciter r, int n) {
        String net = surahUrl(r, n);
        String local = localFor(ctx, net);
        return local != null ? local : net;
    }

    public static Reciter reciter(Context ctx, String id) {
        for (Reciter r : reciters(ctx)) if (r.id.equals(id)) return r;
        return null;
    }

    public static List<MediaBrowserCompat.MediaItem> children(Context ctx, String parentId) {
        List<MediaBrowserCompat.MediaItem> out = new ArrayList<>();
        if (parentId == null) parentId = ROOT;
        if (ROOT.equals(parentId)) {
            out.add(folder(RECITERS, "القرآن الكريم", "اختار القارئ والسورة",
                    artUri(null)));
            if (!tawashih(ctx).isEmpty() || !ibtihalat(ctx).isEmpty()) {
                out.add(folder(AQAIDIYA, "دروس عقائدية",
                        "التواشيح والابتهالات والفقه والعقيدة", artUri(null)));
            }
            List<Track> rs = ramSongs(ctx);
            if (!rs.isEmpty()) {
                out.add(folder(RAMSONGS, "أغاني رمضان", "رمضان كريم · " + rs.size() + " أغنية", artUri(null)));
            }
            List<Station> st = stations(ctx);
            if (!st.isEmpty()) {
                out.add(folder(RADIO, "الإذاعة", "بث مباشر · " + st.size() + " إذاعة", null));
            }
            return out;
        }
        if (RECITERS.equals(parentId)) {
            for (Reciter r : reciters(ctx)) {
                String sub = r.rewaya == null || r.rewaya.isEmpty() ? r.style : r.rewaya;
                out.add(folder(RECITER_PREFIX + r.id, r.name, sub, artUri(r.id)));
            }
            return out;
        }
        if (parentId.startsWith(RECITER_PREFIX)) {
            Reciter r = reciter(ctx, parentId.substring(RECITER_PREFIX.length()));
            if (r == null) return out;
            Uri art = artUri(r.id);
            for (Integer n : r.surahs) {
                out.add(playable(SURAH_PREFIX + r.id + "|" + n, surahTitle(ctx, n), r.name, art));
            }
            return out;
        }
        if (AQAIDIYA.equals(parentId)) {
            List<Track> tw = tawashih(ctx);
            if (!tw.isEmpty()) {
                out.add(folder(TAWASHIH, "التواشيح", "ابتهالات · " + tw.size() + " توشيح",
                        artUri(null)));
            }
            List<Track> ib = ibtihalat(ctx);
            if (!ib.isEmpty()) {
                out.add(folder(IBTIHALAT, "الابتهالات", "مناجاة · " + ib.size() + " ابتهال",
                        artUri(null)));
            }
            return out;
        }
        if (TAWASHIH.equals(parentId)) {
            for (Track t : tawashih(ctx)) {
                out.add(playable(t.mediaId, t.title, t.sub, artUri(null)));
            }
            return out;
        }
        if (IBTIHALAT.equals(parentId)) {
            for (Track t : ibtihalat(ctx)) {
                out.add(playable(t.mediaId, t.title, t.sub, artUri(null)));
            }
            return out;
        }
        if (RAMSONGS.equals(parentId)) {
            for (Track t : ramSongs(ctx)) out.add(playable(t.mediaId, t.title, t.sub, artUri(null)));
            return out;
        }
        if (RADIO.equals(parentId)) {
            List<Station> st = stations(ctx);
            for (int i = 0; i < st.size(); i++) {
                Station s = st.get(i);
                out.add(playable(RADIO_PREFIX + i, s.name, s.sub, artUri(null)));
            }
            return out;
        }
        return out;
    }

    /**
     * Browse tree for the templated car screens. Same as children(), except a
     * reciter's surahs are split into groups of 30: templated lists have a
     * host row limit well under 114, and an over-limit template is exactly
     * what made the car fall back to "open the app on your phone".
     */
    public static List<MediaBrowserCompat.MediaItem> childrenCar(Context ctx, String parentId) {
        if (parentId != null && parentId.startsWith(RECITER_PREFIX)) {
            Reciter r = reciter(ctx, parentId.substring(RECITER_PREFIX.length()));
            List<MediaBrowserCompat.MediaItem> out = new ArrayList<>();
            if (r == null) return out;
            if (r.surahs.size() <= 30) return children(ctx, parentId);
            for (int start = 0; start < r.surahs.size(); start += 30) {
                int end = Math.min(start + 30, r.surahs.size());
                String title = surahTitle(ctx, r.surahs.get(start))
                        + " — " + surahTitle(ctx, r.surahs.get(end - 1));
                out.add(folder(CHUNK_PREFIX + r.id + "|" + start, title, r.name, artUri(r.id)));
            }
            return out;
        }
        if (parentId != null && parentId.startsWith(CHUNK_PREFIX)) {
            String rest = parentId.substring(CHUNK_PREFIX.length());
            int cut = rest.lastIndexOf('|');
            List<MediaBrowserCompat.MediaItem> out = new ArrayList<>();
            if (cut <= 0) return out;
            Reciter r = reciter(ctx, rest.substring(0, cut));
            if (r == null) return out;
            int start = Integer.parseInt(rest.substring(cut + 1));
            int end = Math.min(start + 30, r.surahs.size());
            Uri art = artUri(r.id);
            for (int i = start; i < end; i++) {
                int n = r.surahs.get(i);
                out.add(playable(SURAH_PREFIX + r.id + "|" + n, surahTitle(ctx, n), r.name, art));
            }
            return out;
        }
        return children(ctx, parentId);
    }

    /** The track behind a media id the car asked for, or null when the id is unknown. */
    public static Track track(Context ctx, String mediaId) {
        if (mediaId == null) return null;
        try {
            if (mediaId.startsWith(SURAH_PREFIX)) {
                String rest = mediaId.substring(SURAH_PREFIX.length());
                int cut = rest.lastIndexOf('|');
                if (cut <= 0) return null;
                Reciter r = reciter(ctx, rest.substring(0, cut));
                if (r == null) return null;
                int n = Integer.parseInt(rest.substring(cut + 1));
                if (!r.surahs.contains(n)) return null;
                return new Track(mediaId, playUrl(ctx, r, n), surahTitle(ctx, n), r.name, r.id);
            }
            if (mediaId.startsWith(TAWASHIH_PREFIX)) {
                int i = Integer.parseInt(mediaId.substring(TAWASHIH_PREFIX.length()));
                List<Track> tw = tawashih(ctx);
                if (i < 0 || i >= tw.size()) return null;
                return tw.get(i);
            }
            if (mediaId.startsWith(IBTIHALAT_PREFIX)) {
                int i = Integer.parseInt(mediaId.substring(IBTIHALAT_PREFIX.length()));
                List<Track> ib = ibtihalat(ctx);
                if (i < 0 || i >= ib.size()) return null;
                return ib.get(i);
            }
            if (mediaId.startsWith(RAMSONGS_PREFIX)) {
                int i = Integer.parseInt(mediaId.substring(RAMSONGS_PREFIX.length()));
                List<Track> rs = ramSongs(ctx);
                if (i < 0 || i >= rs.size()) return null;
                return rs.get(i);
            }
            if (mediaId.startsWith(RADIO_PREFIX)) {
                int i = Integer.parseInt(mediaId.substring(RADIO_PREFIX.length()));
                List<Station> st = stations(ctx);
                if (i < 0 || i >= st.size()) return null;
                Station s = st.get(i);
                return new Track(mediaId, s.url, s.name, s.sub, null);
            }
        } catch (Throwable t) {
            Log.w(TAG, "track(" + mediaId + ") failed: " + t);
        }
        return null;
    }

    /** Every playable track of a reciter starting at one surah and wrapping round. */
    public static List<Track> queueFrom(Context ctx, String mediaId) {
        List<Track> out = new ArrayList<>();
        Track first = track(ctx, mediaId);
        if (first == null) return out;
        if (mediaId.startsWith(RADIO_PREFIX)) {
            out.add(first);
            return out;
        }
        if (mediaId.startsWith(TAWASHIH_PREFIX)) {
            List<Track> tw = tawashih(ctx);
            int start = Integer.parseInt(mediaId.substring(TAWASHIH_PREFIX.length()));
            for (int k = 0; k < tw.size(); k++) out.add(tw.get((start + k) % tw.size()));
            return out;
        }
        if (mediaId.startsWith(IBTIHALAT_PREFIX)) {
            List<Track> ib = ibtihalat(ctx);
            int start = Integer.parseInt(mediaId.substring(IBTIHALAT_PREFIX.length()));
            for (int k = 0; k < ib.size(); k++) out.add(ib.get((start + k) % ib.size()));
            return out;
        }
        if (mediaId.startsWith(RAMSONGS_PREFIX)) {
            List<Track> rs = ramSongs(ctx);
            int start = Integer.parseInt(mediaId.substring(RAMSONGS_PREFIX.length()));
            for (int k = 0; k < rs.size(); k++) out.add(rs.get((start + k) % rs.size()));
            return out;
        }
        String rest = mediaId.substring(SURAH_PREFIX.length());
        int cut = rest.lastIndexOf('|');
        if (cut <= 0) return out;
        Reciter r = reciter(ctx, rest.substring(0, cut));
        if (r == null) return out;
        int start = 0;
        int n = Integer.parseInt(rest.substring(cut + 1));
        for (int i = 0; i < r.surahs.size(); i++) {
            if (r.surahs.get(i) == n) {
                start = i;
                break;
            }
        }
        for (int k = 0; k < r.surahs.size(); k++) {
            int surah = r.surahs.get((start + k) % r.surahs.size());
            String id = SURAH_PREFIX + r.id + "|" + surah;
            out.add(new Track(id, playUrl(ctx, r, surah), surahTitle(ctx, surah), r.name, r.id));
        }
        return out;
    }
}
