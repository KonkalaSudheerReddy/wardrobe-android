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
import java.util.UUID;
import java.util.regex.Pattern;

/** Grants the selected camera temporary access to one pre-created file in the capture cache. */
public final class CaptureProvider extends ContentProvider {
    private static final Pattern PATH = Pattern.compile("/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.jpg");
    private static final String[] COLUMNS = {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};

    private static String authority(Context context) {
        return context.getPackageName() + ".capture";
    }

    private static File directory(Context context) {
        return new File(context.getCacheDir(), "camera");
    }

    static Uri prepare(Context context) throws IOException {
        File directory = directory(context);
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
            throw new IOException("Cannot prepare the camera folder");
        }
        File[] abandoned = directory.listFiles();
        long cutoff = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000;
        if (abandoned != null) for (File file : abandoned) {
            if (PATH.matcher("/" + file.getName()).matches() && file.lastModified() < cutoff) file.delete();
        }
        String name = UUID.randomUUID() + ".jpg";
        if (!new File(directory, name).createNewFile()) throw new IOException("Cannot create camera file");
        return new Uri.Builder().scheme("content").authority(authority(context)).appendPath(name).build();
    }

    private static File resolve(Context context, Uri uri) {
        String path = uri.getEncodedPath();
        if (!"content".equals(uri.getScheme()) || !authority(context).equals(uri.getAuthority())
                || uri.getQuery() != null || uri.getFragment() != null || path == null || !PATH.matcher(path).matches()) {
            throw new IllegalArgumentException("Invalid capture URI");
        }
        return new File(directory(context), path.substring(1));
    }

    static void discard(Context context, Uri uri) {
        resolve(context, uri).delete();
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) {
        resolve(getContext(), uri);
        return "image/jpeg";
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = resolve(getContext(), uri);
        if (!file.isFile()) throw new FileNotFoundException("Capture has expired");
        int flags;
        switch (mode) {
            case "r": flags = ParcelFileDescriptor.MODE_READ_ONLY; break;
            case "w": case "wt": flags = ParcelFileDescriptor.MODE_WRITE_ONLY | ParcelFileDescriptor.MODE_TRUNCATE; break;
            case "rw": flags = ParcelFileDescriptor.MODE_READ_WRITE; break;
            case "rwt": flags = ParcelFileDescriptor.MODE_READ_WRITE | ParcelFileDescriptor.MODE_TRUNCATE; break;
            default: throw new IllegalArgumentException("Unsupported capture mode");
        }
        return ParcelFileDescriptor.open(file, flags);
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        File file = resolve(getContext(), uri);
        String[] columns = projection == null ? COLUMNS : projection;
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        if (file.isFile()) {
            MatrixCursor.RowBuilder row = cursor.newRow();
            for (String column : columns) {
                if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add(file.getName());
                else if (OpenableColumns.SIZE.equals(column)) row.add(file.length());
                else row.add(null);
            }
        }
        return cursor;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }
}
