package com.alandalus.ashraf.player;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.InputStream;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Serves the bundled reciter photos (and the dedication portrait) to the car.
 * Only the app's own static artwork lives here, nothing private.
 */
public class AshrafArtProvider extends ContentProvider {

    public static final String AUTHORITY = AshrafCatalog.AUTHORITY;

    @Override
    public boolean onCreate() {
        return true;
    }

    private String assetFor(Uri uri) {
        try {
            if (uri != null && uri.getPathSegments().size() >= 1) {
                String first = uri.getPathSegments().get(0);
                if (("reciter".equals(first) || "car".equals(first))
                        && uri.getPathSegments().size() >= 2) {
                    return AshrafCatalog.artAssetFor(uri.getPathSegments().get(1));
                }
            }
        } catch (Throwable ignored) {
        }
        return "public/assets/portrait.jpg";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        String path = assetFor(uri);
        // A packaged asset is a slice of the APK, so hand out a real file instead:
        // one copy into the cache, then serve that.
        try {
            File dir = new File(getContext().getCacheDir(), "art");
            if (!dir.exists()) dir.mkdirs();
            boolean wide = uri != null && uri.getPathSegments().size() >= 1
                    && "car".equals(uri.getPathSegments().get(0));
            File f = new File(dir, (wide ? "car_" : "") + path.replace('/', '_'));
            if (wide && (!f.exists() || f.length() == 0)) {
                /* Full-bleed 1280x720 JPEG: photo center-cropped to fill,
                   darkened at the bottom for host title/controls. */
                InputStream in = getContext().getAssets().open(path);
                Bitmap src = BitmapFactory.decodeStream(in);
                in.close();
                if (src == null) throw new FileNotFoundException(path + ": decode");
                int W = 1280, H = 720;
                Bitmap outBmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
                Canvas cv = new Canvas(outBmp);
                cv.drawColor(Color.rgb(6, 42, 38));
                float scale = Math.max((float) W / src.getWidth(), (float) H / src.getHeight());
                float dw = src.getWidth() * scale, dh = src.getHeight() * scale;
                RectF dst = new RectF((W - dw) / 2f, (H - dh) / 2f, (W + dw) / 2f, (H + dh) / 2f);
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                cv.drawBitmap(src, null, dst, paint);
                Paint shade = new Paint();
                shade.setShader(new LinearGradient(0, H * 0.35f, 0, H,
                        Color.TRANSPARENT, Color.argb(215, 0, 0, 0), Shader.TileMode.CLAMP));
                cv.drawRect(new Rect(0, 0, W, H), shade);
                FileOutputStream out = new FileOutputStream(f);
                outBmp.compress(Bitmap.CompressFormat.JPEG, 85, out);
                out.close();
            } else if (!f.exists() || f.length() == 0) {
                InputStream in = getContext().getAssets().open(path);
                FileOutputStream out = new FileOutputStream(f);
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                in.close();
                out.close();
            }
            if (f.length() == 0) throw new FileNotFoundException(path + ": empty");
            return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (FileNotFoundException e) {
            throw e;
        } catch (Throwable t) {
            throw new FileNotFoundException(path + ": " + t);
        }
    }

    @Override
    public String getType(Uri uri) {
        return "image/jpeg";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
