package app.personalwardrobe;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.UUID;

final class Photos {
    private static final int MAX_EDGE = 1600;

    private Photos() {}

    static String importImage(Context context, Uri uri) throws IOException {
        ImageDecoder.Source source = ImageDecoder.createSource(context.getContentResolver(), uri);
        Bitmap image = ImageDecoder.decodeBitmap(source, (decoder, info, ignored) -> {
            int width = info.getSize().getWidth();
            int height = info.getSize().getHeight();
            double scale = Math.min(1.0, (double) MAX_EDGE / Math.max(width, height));
            decoder.setTargetSize(Math.max(1, (int) Math.round(width * scale)),
                Math.max(1, (int) Math.round(height * scale)));
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
        try {
            return writeImage(context, image);
        } finally {
            image.recycle();
        }
    }

    static String rotate(Context context, String relative) throws IOException {
        Bitmap original = BitmapFactory.decodeFile(new File(context.getFilesDir(), relative).getAbsolutePath());
        if (original == null) throw new IOException("Cannot read this photo");
        try {
            android.graphics.Matrix rotation = new android.graphics.Matrix();
            rotation.postRotate(90f);
            Bitmap rotated = Bitmap.createBitmap(original, 0, 0, original.getWidth(), original.getHeight(), rotation, true);
            try {
                return writeImage(context, rotated);
            } finally {
                if (rotated != original) rotated.recycle();
            }
        } finally {
            original.recycle();
        }
    }

    private static String writeImage(Context context, Bitmap image) throws IOException {
        String relative = "photos/" + UUID.randomUUID() + ".jpg";
        File target = new File(context.getFilesDir(), relative);
        boolean complete = false;
        try {
            File directory = target.getParentFile();
            if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
                throw new IOException("Cannot create the photo folder");
            }
            try (FileOutputStream output = new FileOutputStream(target)) {
                if (!image.compress(Bitmap.CompressFormat.JPEG, 88, output)) {
                    throw new IOException("Cannot store this image");
                }
            }
            complete = true;
            return relative;
        } finally {
            if (!complete) target.delete();
        }
    }

    static Bitmap preview(Context context, String relative, int maxEdge) {
        if (relative == null || relative.isEmpty()) return null;
        String path = new File(context.getFilesDir(), relative).getAbsolutePath();
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, options);
        if (options.outWidth <= 0 || options.outHeight <= 0) return null;
        int dimension = Math.max(options.outWidth, options.outHeight);
        options.inSampleSize = 1;
        while (dimension / (options.inSampleSize * 2) >= Math.max(1, maxEdge)) {
            options.inSampleSize *= 2;
        }
        options.inJustDecodeBounds = false;
        return BitmapFactory.decodeFile(path, options);
    }
}
