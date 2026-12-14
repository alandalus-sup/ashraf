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
                if ("reciter".equals(first) && uri.getPathSegments().size() >= 2) {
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
            File f = new File(dir, path.replace('/', '_'));
            if (!f.exists() || f.length() == 0) {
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
