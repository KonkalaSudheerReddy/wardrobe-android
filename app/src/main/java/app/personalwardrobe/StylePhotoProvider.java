package app.personalwardrobe;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.regex.Pattern;

/** Read-only grants reach immutable generated JPEGs, never the wardrobe's source photos. */
public final class StylePhotoProvider extends ContentProvider {
    static final long TTL = 24L * 60 * 60 * 1000;
    private static final String UUID_PART = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private static final Pattern NAME = Pattern.compile("(?:Wardrobe-sheet-[1-9][0-9]*|Full-body-photo)-" + UUID_PART + "\\.jpg");
    private static final String[] FIELDS = {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};

    static File directory(Context c) { return new File(c.getCacheDir(), "styling-photos"); }

    static Uri uri(Context c, String filename) {
        if (!NAME.matcher(filename).matches()) throw new IllegalArgumentException("Invalid photo filename");
        return new Uri.Builder().scheme("content").authority(c.getPackageName() + ".stylingphotos").appendPath(filename).build();
    }

    private static File resolve(Context c, Uri uri) {
        String encoded = uri.getEncodedPath();
        if (!"content".equals(uri.getScheme()) || !(c.getPackageName() + ".stylingphotos").equals(uri.getAuthority())
                || uri.getFragment() != null || uri.getQuery() != null || encoded == null || !encoded.startsWith("/")
                || !NAME.matcher(encoded.substring(1)).matches()) throw new IllegalArgumentException("Invalid photo link");
        return new File(directory(c), encoded.substring(1));
    }

    static void remove(Context c, Uri uri) { resolve(c, uri).delete(); }

    static synchronized long prune(Context c) {
        File[] files = directory(c).listFiles();
        long bytes = 0, cutoff = System.currentTimeMillis() - TTL;
        if (files != null) for (File f : files) {
            if (f.lastModified() < cutoff && f.delete()) continue;
            bytes += f.length();
        }
        return bytes;
    }

    private File readable(Uri uri) throws FileNotFoundException {
        File f = resolve(getContext(), uri);
        if (f.isFile() && f.lastModified() >= System.currentTimeMillis() - TTL) return f;
        f.delete();
        throw new FileNotFoundException("This temporary styling photo has expired");
    }

    @Override public boolean onCreate() {
        Context context = getContext().getApplicationContext();
        new Thread(() -> prune(context), "style-photo-cleanup").start();
        return true;
    }

    @Override public String getType(Uri uri) { resolve(getContext(), uri); return "image/jpeg"; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Styling photos are read-only");
        return ParcelFileDescriptor.open(readable(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection, String where, String[] args, String order) {
        String[] fields = projection == null ? FIELDS : projection;
        MatrixCursor result = new MatrixCursor(fields, 1);
        try {
            File file = readable(uri);
            MatrixCursor.RowBuilder row = result.newRow();
            for (String field : fields) {
                if (OpenableColumns.DISPLAY_NAME.equals(field)) row.add(file.getName());
                else if (OpenableColumns.SIZE.equals(field)) row.add(file.length());
                else row.add(null);
            }
        } catch (FileNotFoundException expired) { /* Empty cursor for a link that has expired. */ }
        return result;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }
}
