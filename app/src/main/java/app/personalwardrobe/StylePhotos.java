package app.personalwardrobe;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Generates the exact images used by the attachment preview, Android share sheet and export. */
final class StylePhotos {
    record Picture(String label, String description, String relativePath) {}
    private static final Pattern SOURCE = Pattern.compile("photos/[A-Za-z0-9][A-Za-z0-9_-]{0,160}\\.jpg");
    private static final int WIDTH = 1280, PER_PAGE = 6;
    private static final long MAX_CACHE_BYTES = 96L * 1024 * 1024;

    private StylePhotos() {}

    /** Call on a worker thread. The caller supplies only user-selected, currently ready entries. */
    static List<Uri> write(Context c, List<Picture> pictures) throws IOException {
        ArrayList<Uri> files = new ArrayList<>();
        Set<String> labels = new HashSet<>();
        List<Picture> selected = new ArrayList<>(pictures);
        for (Picture p : selected) {
            if (p == null || p.label() == null || p.label().trim().isEmpty() || !labels.add(p.label()))
                throw new IOException("Each selected photo needs a distinct wardrobe label.");
        }
        boolean complete = false;
        try {
            int pages = (selected.size() + PER_PAGE - 1) / PER_PAGE;
            for (int i = 0; i < pages; i++) {
                checkCancelled();
                List<Picture> page = selected.subList(i*PER_PAGE, Math.min((i+1)*PER_PAGE, selected.size()));
                Bitmap sheet = drawPage(c, page, i+1, pages);
                try { files.add(store(c, sheet, "Wardrobe-sheet-" + (i+1))); }
                finally { sheet.recycle(); }
            }
            complete = true;
            return Collections.unmodifiableList(files);
        } finally {
            if (!complete) discard(c, files);
        }
    }

    /** Full-body portraits are a separate, explicitly selected attachment. */
    static Uri portrait(Context c, String relativePath) throws IOException {
        checkCancelled();
        Bitmap image = decode(c, relativePath, 1600);
        if (image == null) return null;
        try { return store(c, image, "Full-body-photo"); }
        finally { image.recycle(); }
    }

    static void discard(Context c, List<Uri> unused) {
        for (Uri uri : unused) StylePhotoProvider.remove(c, uri);
    }

    private static void checkCancelled() throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Photo preparation cancelled");
    }

    private static Bitmap decode(Context c, String source, int size) {
        if (source == null || !SOURCE.matcher(source).matches()) return null;
        try { return Photos.preview(c, source, size); }
        catch (RuntimeException unreadable) { return null; }
    }

    private static Bitmap drawPage(Context c, List<Picture> entries, int page, int pages) throws IOException {
        int cols = Math.min(2, entries.size()), rows = (entries.size()+cols-1)/cols;
        int padding = 22, gap = 14, head = 70;
        int cellWidth = (WIDTH - padding*2 - (cols-1)*gap) / cols;
        int cellHeight = rows == 1 ? 660 : rows == 2 ? 600 : 488;
        int height = head + rows*cellHeight + (rows-1)*gap + padding;
        Bitmap sheet = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888);
        boolean complete = false;
        try {
            Canvas canvas = new Canvas(sheet);
            canvas.drawColor(0xfff3eee4);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            paint.setColor(0xff352c24); paint.setTextSize(34);
            paint.setTypeface(Typeface.create(Typeface.SERIF, Typeface.NORMAL));
            canvas.drawText("Wardrobe photos", padding, 46, paint);
            paint.setTypeface(Typeface.DEFAULT); paint.setTextSize(24); paint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText("Sheet " + page + " of " + pages, WIDTH - padding, 45, paint);
            paint.setTextAlign(Paint.Align.LEFT);
            for (int i = 0; i < entries.size(); i++) {
                checkCancelled();
                Picture p = entries.get(i);
                int x = padding + (i%cols)*(cellWidth+gap), y = head + (i/cols)*(cellHeight+gap);
                paint.setColor(Color.WHITE);
                canvas.drawRoundRect(x, y, x+cellWidth, y+cellHeight, 12, 12, paint);
                RectF zone = new RectF(x+12,y+10,x+cellWidth-12,y+cellHeight-105);
                Bitmap photo = decode(c, p.relativePath(), (int)Math.ceil(Math.max(zone.width(), zone.height())));
                if (photo == null) throw new IOException("Could not read photo " + p.label() + ". Deselect it or replace its image.");
                try {
                    float factor = Math.min(zone.width()/photo.getWidth(), zone.height()/photo.getHeight());
                    float halfW = photo.getWidth()*factor/2, halfH = photo.getHeight()*factor/2;
                    canvas.drawBitmap(photo, null, new RectF(zone.centerX()-halfW, zone.centerY()-halfH,
                        zone.centerX()+halfW, zone.centerY()+halfH), paint);
                } finally { photo.recycle(); }
                paint.setTextSize(30); paint.setColor(0xff372d24);
                paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
                float measured = paint.measureText(p.label());
                if (measured > cellWidth-30) paint.setTextSize(30*(cellWidth-30)/measured);
                canvas.drawText(p.label(), x+15, y+cellHeight-70, paint);
                TextPaint body = new TextPaint(Paint.ANTI_ALIAS_FLAG); body.setTextSize(24); body.setColor(0xff50483e);
                String text = p.description() == null ? "" : p.description();
                StaticLayout copy = StaticLayout.Builder.obtain(text, 0, text.length(), body, cellWidth-30)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).setMaxLines(2)
                    .setEllipsize(TextUtils.TruncateAt.END).build();
                int state = canvas.save(); canvas.translate(x+15, y+cellHeight-59);
                copy.draw(canvas); canvas.restoreToCount(state);
            }
            complete = true;
            return sheet;
        } finally {
            if (!complete) sheet.recycle();
        }
    }

    private static Uri store(Context c, Bitmap image, String prefix) throws IOException {
        synchronized (StylePhotoProvider.class) {
            File dir = StylePhotoProvider.directory(c);
            if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) throw new IOException("Photo cache is unavailable");
            long used = StylePhotoProvider.prune(c);
            String name = prefix + "-" + UUID.randomUUID() + ".jpg";
            File temporary = new File(dir, name + ".part"), ready = new File(dir, name);
            try {
                try (FileOutputStream out = new FileOutputStream(temporary)) {
                    if (!image.compress(Bitmap.CompressFormat.JPEG, 89, out)) throw new IOException("Could not encode styling photo");
                }
                if (used + temporary.length() > MAX_CACHE_BYTES)
                    throw new IOException("Temporary photo storage is full. Clear Wardrobe’s cache or try again later.");
                if (!temporary.renameTo(ready)) throw new IOException("Could not save styling photo");
                return StylePhotoProvider.uri(c, name);
            } finally { temporary.delete(); }
        }
    }
}
