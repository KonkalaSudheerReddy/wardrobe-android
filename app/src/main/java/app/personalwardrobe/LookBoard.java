package app.personalwardrobe;

import android.app.Dialog;
import android.content.Context;
import android.graphics.*;
import android.util.LruCache;
import android.view.*;
import android.widget.*;

import java.util.*;
import java.util.concurrent.*;

/** A single photo composition shared by outfit cards and the full-screen viewer. */
final class LookBoard {
    private static final int PAPER = 0xfff3ebdf, TILE = 0xfffffcf5, INK = 0xff352d25, MUTED = 0xff75685b;
    private static final int PAGE_SIZE = 12;
    private static final Set<String> CORE = new HashSet<>(Arrays.asList(
        "Shirts", "T-shirts", "Pants", "Shorts", "Night pants", "Other tops", "Other bottoms",
        "Jackets", "Hoodies", "Layers", "One-pieces", "Shoes"));
    private static final ThreadPoolExecutor WORK = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS,
        new LinkedBlockingQueue<>());
    private static final LruCache<Key, Bitmap> CACHE = new LruCache<Key, Bitmap>(8192) {
        @Override protected int sizeOf(Key key, Bitmap value) { return Math.max(1, value.getByteCount() / 1024); }
    };
    record Item(String title, String category, String photo, boolean core) {}
    record Key(List<Item> items, int edge) {}
    record Panel(Item item, RectF bounds) {}

    private LookBoard() {}

    private static List<Item> items(Closet closet, Closet.Fit fit) {
        ArrayList<Item> all = new ArrayList<>(), accessories = new ArrayList<>();
        if (!fit.photo().isEmpty()) all.add(new Item(fit.name(), "Complete look", fit.photo(), true));
        for (String id : fit.pieces()) {
            Closet.Piece p = closet.piece(id);
            if (p == null) continue;
            Item item = new Item(p.name(), p.category(), p.photo(), CORE.contains(p.category()));
            (item.core() ? all : accessories).add(item);
        }
        all.addAll(accessories);
        return Collections.unmodifiableList(all);
    }

    private static String names(List<Item> items) {
        ArrayList<String> labels = new ArrayList<>();
        for (Item item : items) labels.add(item.title() + " (" + item.category() + ")");
        return String.join(" · ", labels);
    }

    static void attach(WardrobeActivity host, LinearLayout parent, Closet.Fit fit) {
        attach(host, parent, fit, true);
    }

    static void attach(WardrobeActivity host, LinearLayout parent, Closet.Fit fit, boolean interactive) {
        List<Item> all = items(host.closet, fit);
        if (all.isEmpty()) return;
        PhotoView board = new PhotoView(host, false);
        board.setMinimumHeight(host.dp(182));
        board.setAdjustViewBounds(true);
        board.setMaxHeight(host.dp(430));
        board.setScaleType(ImageView.ScaleType.FIT_CENTER);
        board.setFocusable(interactive); board.setBackgroundColor(PAPER);
        board.setContentDescription((interactive ? "Enlarge " : "") + fit.name() + ". " + names(all));
        if (!interactive) {
            ColorMatrix monochrome = new ColorMatrix(); monochrome.setSaturation(0);
            board.setColorFilter(new ColorMatrixColorFilter(monochrome));
            board.setEnabled(false); parent.addView(board, -1, -2); board.show(new Key(all, 640));
            return;
        }
        board.setOnClickListener(v -> enlarge(host, fit.name(), all));
        FrameLayout frame = new FrameLayout(host);
        frame.addView(board, -1, -2);
        TextView hint = new TextView(host); hint.setText("Enlarge"); hint.setTextSize(12);
        hint.setTextColor(0xffffffff); hint.setBackgroundColor(0xe6372f26);
        hint.setPadding(host.dp(8), host.dp(4), host.dp(8), host.dp(4));
        hint.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams badge = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.TOP);
        badge.setMargins(host.dp(6), host.dp(6), host.dp(6), 0);
        frame.addView(hint, badge); parent.addView(frame, -1, -2);
        board.show(new Key(all, 640));
    }

    /** Fixed document coordinates make thumbnails and zoomed views share the same arrangement. */
    static List<Panel> layout(List<Item> items) {
        ArrayList<Panel> panels = new ArrayList<>();
        float y = 10;
        int core = 0;
        while (core < items.size() && items.get(core).core()) core++;
        y = band(panels, items.subList(0, core), false, y);
        band(panels, items.subList(core, items.size()), true, y);
        return panels;
    }

    private static float band(List<Panel> panels, List<Item> items, boolean accessories, float y) {
        int n = items.size();
        if (n == 0) return y;
        int base = accessories ? 4 : 2;
        int cols = Math.min(n, Math.max(base, (int) Math.ceil(Math.sqrt(n * .70))));
        // Keep accessory cells smaller even when only a belt or a watch is present.
        int cellColumns = accessories ? Math.max(3, cols) : cols;
        float gutter = Math.min(8, 200f / cellColumns);
        float w = (980f - (cellColumns - 1) * gutter) / cellColumns;
        float h = Math.min(accessories ? 264 : 570, w * (accessories ? .90f : 1.04f));
        for (int i = 0; i < n; i += cols) {
            int count = Math.min(cols, n - i);
            float x = (1000f - count * w - (count - 1) * gutter) / 2;
            for (int j = 0; j < count; j++) {
                panels.add(new Panel(items.get(i+j), new RectF(x, y, x+w, y+h)));
                x += w + gutter;
            }
            y += h + gutter;
        }
        return y;
    }

    private static Bitmap compose(Context context, Key key) {
        List<Item> items = key.items();
        if (items.size() == 1 && "Complete look".equals(items.get(0).category())) {
            Bitmap single = Photos.preview(context, items.get(0).photo(), key.edge());
            if (single != null) return single;
        }
        List<Panel> panels = layout(items);
        if (panels.isEmpty()) return null;
        float h = panels.get(panels.size()-1).bounds().bottom + 10;
        float scale = key.edge() / Math.max(1000f, h);
        Bitmap result = Bitmap.createBitmap(Math.max(1, Math.round(1000*scale)),
            Math.max(1, Math.round(h*scale)), Bitmap.Config.RGB_565);
        Canvas canvas = new Canvas(result);
        canvas.drawColor(PAPER); canvas.scale(scale, scale);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        for (Panel panel : panels) {
            if (Thread.currentThread().isInterrupted()) { result.recycle(); return null; }
            RectF box = panel.bounds();
            Item item = panel.item();
            paint.setColor(TILE); canvas.drawRoundRect(box, 7, 7, paint);
            float inset = Math.min(8, box.width() / 20);
            float textSize = Math.min(26, box.width() / 10);
            RectF available = new RectF(box.left+inset, box.top+inset, box.right-inset,
                box.bottom - textSize*1.6f - inset);
            int resolution = Math.max(20, Math.round(Math.max(available.width(), available.height()) * scale));
            Bitmap image = Photos.preview(context, item.photo(), resolution);
            if (image != null) {
                float factor = Math.min(available.width()/image.getWidth(), available.height()/image.getHeight());
                float dx = factor*image.getWidth()/2, dy = factor*image.getHeight()/2;
                RectF dest = new RectF(available.centerX()-dx, available.centerY()-dy,
                    available.centerX()+dx, available.centerY()+dy);
                paint.setColor(android.graphics.Color.WHITE);
                canvas.drawBitmap(image, null, dest, paint); image.recycle();
            } else {
                paint.setColor(0xffece4d7); canvas.drawRoundRect(available, 4, 4, paint);
                paint.setColor(MUTED); paint.setTextSize(textSize * .82f);
                paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
                label(canvas, paint, item.category(), available, available.centerY());
            }
            paint.setColor(INK); paint.setTextSize(textSize); paint.setTypeface(Typeface.SERIF);
            label(canvas, paint, item.title(), available, box.bottom - inset - textSize*.15f);
        }
        return result;
    }

    private static void label(Canvas canvas, Paint paint, String title, RectF area, float baseline) {
        float width = area.width();
        String shown = title;
        if (paint.measureText(title) > width) {
            int n = paint.breakText(title, true, Math.max(0,width - paint.measureText("…")), null);
            if (n > 0 && Character.isHighSurrogate(title.charAt(n-1))) n--;
            shown = title.substring(0,n) + "…";
        }
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(shown, area.centerX(), baseline, paint);
    }

    private static final class PhotoView extends ImageView {
        private final boolean zoomable;
        private final ScaleGestureDetector pinch;
        private Key key;
        private Future<?> job;
        private float zoom = 1, offsetX, offsetY, lastX, lastY;

        PhotoView(Context c, boolean zoomable) {
            super(c); this.zoomable = zoomable;
            pinch = !zoomable ? null : new ScaleGestureDetector(c,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override public boolean onScale(ScaleGestureDetector d) {
                        zoomBy(d.getScaleFactor()); return true;
                    }
                });
        }

        void show(Key value) {
            cancel(); key = value;
            zoom = 1; offsetX = offsetY = 0;
            setImageDrawable(null);
            if (isAttachedToWindow()) load();
        }

        private void cancel() {
            if (job != null) { job.cancel(true); WORK.remove((Runnable)job); job = null; }
        }

        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); load(); }
        @Override protected void onDetachedFromWindow() { cancel(); super.onDetachedFromWindow(); }

        private void load() {
            Key wanted = key;
            if (wanted == null) return;
            Bitmap cached = CACHE.get(wanted);
            if (cached != null) { setImageBitmap(cached); return; }
            Context context = getContext().getApplicationContext();
            job = WORK.submit(() -> {
                Bitmap existing = CACHE.get(wanted);
                Bitmap bitmap = existing != null ? existing : compose(context, wanted);
                if (bitmap == null) return;
                if (existing == null) CACHE.put(wanted, bitmap);
                post(() -> { if (isAttachedToWindow() && wanted.equals(key)) setImageBitmap(bitmap); });
            });
        }

        void zoomBy(float factor) {
            zoom = Math.max(1, Math.min(6, zoom * factor)); constrain(); invalidate();
        }

        private void constrain() {
            float maxX = getWidth() * (zoom - 1)/2, maxY = getHeight() * (zoom - 1)/2;
            offsetX = Math.max(-maxX, Math.min(maxX, offsetX));
            offsetY = Math.max(-maxY, Math.min(maxY, offsetY));
        }

        @Override protected void onDraw(Canvas canvas) {
            if (!zoomable) { super.onDraw(canvas); return; }
            int state = canvas.save(); canvas.translate(offsetX, offsetY);
            canvas.scale(zoom, zoom, getWidth()/2f, getHeight()/2f);
            super.onDraw(canvas); canvas.restoreToCount(state);
        }

        @Override public boolean onTouchEvent(android.view.MotionEvent event) {
            if (!zoomable) return super.onTouchEvent(event);
            pinch.onTouchEvent(event);
            float x = event.getX(), y = event.getY();
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE && !pinch.isInProgress()) {
                offsetX += x-lastX; offsetY += y-lastY; constrain(); invalidate();
            }
            lastX = x; lastY = y;
            return true;
        }
    }

    private static void enlarge(WardrobeActivity host, String name, List<Item> all) {
        Dialog dialog = new Dialog(host);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout page = new LinearLayout(host); page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(host.dp(12),host.dp(12),host.dp(12),host.dp(12)); page.setBackgroundColor(PAPER);
        TextView title = new TextView(host); title.setText(name); title.setTextSize(23);
        title.setTypeface(Typeface.SERIF); title.setTextColor(INK); page.addView(title);
        PhotoView picture = new PhotoView(host, true);
        picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
        page.addView(picture, new LinearLayout.LayoutParams(-1,0,1));
        ScrollView captionScroll = new ScrollView(host);
        TextView caption = new TextView(host); caption.setTextColor(INK); caption.setTextSize(15);
        captionScroll.addView(caption); page.addView(captionScroll,-1,host.dp(66));
        LinearLayout controls = new LinearLayout(host); page.addView(controls);
        int[] active = {0}; int pages = (all.size()+PAGE_SIZE-1)/PAGE_SIZE;
        Button turn = new Button(host);
        Runnable display = () -> {
            int index = active[0];
            List<Item> view = index == 0 ? all : all.subList((index-1)*PAGE_SIZE, Math.min(index*PAGE_SIZE,all.size()));
            picture.show(new Key(view, 1440));
            String text = names(view); picture.setContentDescription(name + ". " + text);
            caption.setText(text); captionScroll.scrollTo(0,0);
            title.setText(index == 0 ? name : name + " · Detail " + index + "/" + pages);
            turn.setText(index == pages ? "Overview" : "Details " + (index+1) + "/" + pages);
        };
        if (pages > 1) {
            turn.setAllCaps(false);
            turn.setOnClickListener(v -> { active[0] = (active[0]+1) % (pages+1); display.run(); });
            controls.addView(turn, new LinearLayout.LayoutParams(0,-2,1));
        }
        for (String label : new String[]{"−", "+", "Close"}) {
            Button button = new Button(host); button.setText(label); button.setAllCaps(false);
            button.setMinWidth(0); button.setMinimumWidth(0);
            button.setContentDescription(label.equals("−") ? "Zoom out" : label.equals("+") ? "Zoom in" : "Close enlarged look");
            button.setOnClickListener(v -> { if ("Close".equals(label)) dialog.dismiss(); else picture.zoomBy("+".equals(label) ? 1.5f : 1/1.5f); });
            controls.addView(button,new LinearLayout.LayoutParams(0,-2,1));
        }
        dialog.setContentView(page); display.run(); dialog.show();
        Window window = dialog.getWindow(); if(window != null) window.setLayout(-1,-1);
    }
}
