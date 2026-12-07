package app.personalwardrobe;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.provider.MediaStore;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.CheckBox;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class Editors {
    private static final int PICK_PHOTO = 4917, TAKE_PHOTO = 4918;
    private static final int CAMERA_GRANTS = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private static final String STATE = "wardrobe.editor";
    private static final String PIECE = "piece", FIT = "fit", PORTRAIT = "portrait";
    private static final ExecutorService IMAGES = Executors.newSingleThreadExecutor();

    private final WardrobeActivity a;
    private Bundle draft;
    private AlertDialog dialog;
    private LinearLayout form, linkedPreview;
    private EditText name, occasion;
    private Spinner category, color, style;
    private Button camera, selectPhoto, rotatePhoto, removePhoto, selectPieces;
    private ImageView preview;

    Editors(WardrobeActivity activity) {
        a = activity;
    }

    void piece(Closet.Piece existing) {
        start(PIECE, existing == null ? "" : existing.id(), existing == null ? "" : existing.photo());
        if (existing != null) {
            draft.putString("name", existing.name());
            draft.putString("category", existing.category());
            draft.putString("color", existing.color());
            draft.putString("style", existing.style());
        }
        draw();
    }

    void newPiece(String filter) {
        start(PIECE, "", "");
        if (Arrays.asList(Closet.CATEGORIES).contains(filter)) draft.putString("category", filter);
        else if ("Other pieces".equals(filter)) draft.putString("category", "Other tops");
        draw();
    }

    void fit(Closet.Fit existing) {
        start(FIT, existing == null ? "" : existing.id(), existing == null ? "" : existing.photo());
        if (existing != null) {
            draft.putString("name", existing.name());
            draft.putString("occasion", existing.occasion());
            draft.putStringArrayList("pieces", new ArrayList<>(existing.pieces()));
        }
        draw();
    }

    void duplicateFit(Closet.Fit original) {
        fit(new Closet.Fit("", "Copy of " + original.name(), original.occasion(),
            original.photo(), new ArrayList<>(original.pieces())));
        draft.putStringArrayList("sourcePieces", new ArrayList<>(original.pieces()));
    }

    boolean hasDraft() { return draft != null; }

    void portrait() {
        start(PORTRAIT, "", a.closet.portrait);
        draw();
    }

    private void start(String mode, String id, String photo) {
        draft = new Bundle();
        draft.putString("mode", mode);
        draft.putString("id", id);
        draft.putString("originalPhoto", photo);
        draft.putString("photo", photo);
        draft.putStringArrayList("pieces", new ArrayList<>());
    }

    void saveState(Bundle state) {
        if (draft == null) return;
        readFields();
        state.putBundle(STATE, new Bundle(draft));
    }

    void restoreState(Bundle state) {
        if (state == null) return;
        Bundle saved = state.getBundle(STATE);
        if (saved == null) return;
        draft = saved;
        draw();
        String incoming = draft.getString("incoming", "");
        if (!incoming.isEmpty()) importPhoto(Uri.parse(incoming));
        else if (draft.getBoolean("rotating")) rotatePhoto();
        else if (draft.containsKey("picking")) choosePieces();
    }

    private void draw() {
        String mode = draft.getString("mode");
        boolean create = draft.getString("id", "").isEmpty();
        String title = PORTRAIT.equals(mode) ? "Full-body photo"
            : PIECE.equals(mode) ? (create ? "Add a piece" : "Edit piece")
            : (create ? "Save a look" : "Edit look");

        form = new LinearLayout(a);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(a.dp(24), a.dp(6), a.dp(24), a.dp(14));
        form.setFocusableInTouchMode(true);
        ScrollView scroll = new ScrollView(a);
        scroll.addView(form);

        preview = new ImageView(a);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setContentDescription("Selected photo");
        preview.setBackgroundColor(Color.rgb(244, 237, 226));
        form.addView(preview, -1, a.dp(160));

        LinearLayout actions = new LinearLayout(a);
        form.addView(actions);
        camera = action("Take photo", this::takePhoto);
        selectPhoto = action("Choose from gallery", this::pickPhoto);
        actions.addView(camera, new LinearLayout.LayoutParams(0, -2, 1));
        actions.addView(selectPhoto, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout adjustments = new LinearLayout(a);
        form.addView(adjustments);
        rotatePhoto = action("Rotate 90°", this::rotatePhoto);
        adjustments.addView(rotatePhoto);
        removePhoto = action("Remove", () -> replacePhoto(""));
        adjustments.addView(removePhoto);
        updatePreview();

        if (!PORTRAIT.equals(mode)) {
            label(PIECE.equals(mode) ? "Piece name" : "Look name");
            name = input(draft.getString("name", ""), PIECE.equals(mode) ? "e.g. Linen shirt" : "e.g. Friday dinner");
        }
        if (PIECE.equals(mode)) {
            category = choice("Category", Closet.CATEGORIES, draft.getString("category", ""));
            color = choice("Colour", Closet.COLORS, draft.getString("color", ""));
            style = choice("Style", Closet.STYLES, draft.getString("style", ""));
        }
        if (FIT.equals(mode)) {
            label("Occasion");
            occasion = input(draft.getString("occasion", ""), "e.g. Dinner date");
            label("Pieces in this look");
            linkedPreview = new LinearLayout(a); linkedPreview.setOrientation(LinearLayout.VERTICAL);
            form.addView(linkedPreview);
            selectPieces = action("", this::choosePieces);
            form.addView(selectPieces);
            updatePieces();
            if (a.closet.pieces.isEmpty()) {
                label("Save a photo now. Add individual pieces to this look later.");
            }
        }
        dialog = new AlertDialog.Builder(a).setTitle(title).setView(scroll)
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dialog.setOnDismissListener(ignored -> clear());
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> commit());
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
    }

    private Button action(String text, Runnable task) {
        Button b = new Button(a, null, android.R.attr.borderlessButtonStyle);
        b.setAllCaps(false);
        b.setTextColor(Color.rgb(133, 60, 40));
        b.setText(text);
        b.setOnClickListener(v -> task.run());
        return b;
    }

    private void label(String text) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(14);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setPadding(0, a.dp(12), 0, a.dp(2));
        form.addView(t);
    }

    private EditText input(String value, String hint) {
        EditText e = new EditText(a);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(160)});
        e.setText(value);
        e.setHint(hint);
        form.addView(e);
        return e;
    }

    private Spinner choice(String title, String[] values, String selected) {
        label(title);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(a, android.R.layout.simple_spinner_item, values);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        Spinner spinner = new Spinner(a);
        spinner.setAdapter(adapter);
        spinner.setMinimumHeight(a.dp(48));
        spinner.setSelection(Math.max(0, Arrays.asList(values).indexOf(selected)));
        form.addView(spinner);
        return spinner;
    }

    private void choosePieces() {
        Bundle current = draft;
        ArrayList<String> from = current.getStringArrayList("picking");
        if (from == null) from = current.getStringArrayList("pieces");
        ArrayList<String> staged = new ArrayList<>(from);
        current.putStringArrayList("picking", new ArrayList<>(staged));
        LinearLayout layout = new LinearLayout(a);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(a.dp(12), a.dp(4), a.dp(12), 0);

        SlotRows adapter = new SlotRows(current, staged);
        ArrayList<String> filters = new ArrayList<>();
        filters.add("All slots"); filters.addAll(adapter.groups.keySet());
        Spinner filter = new Spinner(a);
        ArrayAdapter<String> labels = new ArrayAdapter<>(a, android.R.layout.simple_spinner_item, filters);
        labels.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        filter.setContentDescription("Show outfit slot");
        filter.setAdapter(labels); filter.setMinimumHeight(a.dp(48)); layout.addView(filter);

        ListView list = new ListView(a);
        list.setItemsCanFocus(true); list.setDivider(null);
        list.setAdapter(adapter);
        layout.addView(list, -1, (int)(a.getResources().getDisplayMetrics().heightPixels * .50));
        list.addOnLayoutChangeListener((v, left, top, right, bottom, ol, ot, or, ob) -> {
            int columns = Math.max(1, Math.min(5, (right-left) / a.dp(125)));
            if (columns != adapter.columns) {
                adapter.columns = columns;
                list.post(adapter::rebuild);
            }
        });
        int initial = Math.max(0, filters.indexOf(current.getString("pickerGroup", "")));
        filter.setSelection(initial); adapter.filter = filters.get(initial); adapter.rebuild();
        filter.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onNothingSelected(AdapterView<?> parent) {}
            @Override public void onItemSelected(AdapterView<?> parent, View v, int index, long id) {
                String slot = filters.get(index);
                if (slot.equals(adapter.filter)) return;
                current.putString("pickerGroup", slot);
                adapter.filter = slot; adapter.rebuild(); list.setSelection(0);
            }
        });
        AlertDialog picker = new AlertDialog.Builder(a).setTitle("Choose pieces").setView(layout)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Done", (dlg, which) -> {
                draft.putStringArrayList("pieces", new ArrayList<>(staged));
                updatePieces();
            }).create();
        picker.setOnDismissListener(d -> {
            if (!a.isChangingConfigurations()) {
                current.remove("picking"); current.remove("pickerGroup");
            }
        });
        picker.show();
    }

    private record SlotRow(String slot, List<Closet.Piece> pieces) {
        boolean header() { return pieces.isEmpty(); }
    }

    private final class SlotRows extends BaseAdapter {
        private final Bundle current;
        private final ArrayList<String> staged;
        private final LinkedHashSet<String> selected;
        final Map<String, List<Closet.Piece>> groups = new LinkedHashMap<>();
        private final List<SlotRow> rows = new ArrayList<>();
        int columns = 2;
        String filter = "All slots";

        SlotRows(Bundle current, ArrayList<String> staged) {
            this.current = current; this.staged = staged;
            this.selected = new LinkedHashSet<>(staged);
            // Match the category order in the closet, regardless of when the pictures were added.
            for (String category : Closet.CATEGORIES) {
                for (Closet.Piece p : a.closet.pieces) {
                    if (category.equals(p.category()))
                        groups.computeIfAbsent(OutfitSlots.slot(p), k -> new ArrayList<>()).add(p);
                }
            }
            for (Closet.Piece p : a.closet.pieces) {
                if (!Arrays.asList(Closet.CATEGORIES).contains(p.category()))
                    groups.computeIfAbsent(OutfitSlots.slot(p), k -> new ArrayList<>()).add(p);
            }
        }

        void rebuild() {
            rows.clear();
            for (Map.Entry<String,List<Closet.Piece>> group : groups.entrySet()) {
                String key = group.getKey();
                if (!filter.equals("All slots") && !filter.equals(key)) continue;
                rows.add(new SlotRow(key, java.util.Collections.emptyList()));
                List<Closet.Piece> pieces = group.getValue();
                for (int first = 0; first < pieces.size(); first += columns) {
                    rows.add(new SlotRow(key, pieces.subList(first, Math.min(first+columns, pieces.size()))));
                }
            }
            notifyDataSetChanged();
        }

        @Override public int getCount() { return rows.size(); }
        @Override public SlotRow getItem(int position) { return rows.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int position) { return getItem(position).header() ? 0 : 1; }

        private void toggle(Closet.Piece p) {
            if (current != draft || OutfitSlots.blocked(a.closet, selected, p)) return;
            if (selected.remove(p.id())) staged.removeAll(java.util.Collections.singleton(p.id()));
            else { selected.add(p.id()); staged.add(p.id()); }
            current.putStringArrayList("picking", new ArrayList<>(staged));
            notifyDataSetChanged();
        }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            SlotRow row = getItem(position);
            if (row.header()) {
                TextView heading = recycled == null ? new TextView(a) : (TextView)recycled;
                int picked = 0;
                List<Closet.Piece> members = groups.get(row.slot());
                for (Closet.Piece p : members) if (selected.contains(p.id())) picked++;
                boolean unavailable = picked == 0 && OutfitSlots.blocked(a.closet, selected, members.get(0));
                String status = picked > 0 ? " · " + picked + " selected" : unavailable ? " · unavailable" : "";
                heading.setText(row.slot() + status);
                heading.setTextColor(picked > 0 || unavailable ? 0xff756a5e : 0xff312a24);
                heading.setTypeface(Typeface.SERIF, Typeface.BOLD); heading.setTextSize(19);
                heading.setPadding(a.dp(4), a.dp(14), a.dp(4), a.dp(6));
                heading.setAccessibilityHeading(true);
                return heading;
            }
            LinearLayout line = recycled == null ? new LinearLayout(a) : (LinearLayout)recycled;
            line.setPadding(0, 0, 0, a.dp(6));
            if (line.getChildCount() != columns) {
                line.removeAllViews();
                for (int i = 0; i < columns; i++) {
                    LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -2, 1);
                    if (i+1 < columns) size.setMarginEnd(a.dp(6));
                    line.addView(new PieceTile(), size);
                }
            }
            for (int i = 0; i < columns; i++) {
                PieceTile tile = (PieceTile)line.getChildAt(i);
                if (i >= row.pieces().size()) { tile.setVisibility(View.INVISIBLE); continue; }
                Closet.Piece piece = row.pieces().get(i);
                boolean on = selected.contains(piece.id()), blocked = OutfitSlots.blocked(a.closet, selected, piece);
                tile.setVisibility(View.VISIBLE);
                tile.bind(piece, on, blocked);
                tile.setOnClickListener(blocked ? null : v -> toggle(piece));
                tile.setClickable(!blocked); tile.setFocusable(!blocked);
            }
            return line;
        }
    }

    private final class PieceTile extends LinearLayout {
        final ImageView image;
        final TextView missing, details;
        final CheckBox check;

        PieceTile() {
            super(a);
            setOrientation(VERTICAL);
            setPadding(a.dp(5), a.dp(5), a.dp(5), a.dp(5));
            setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            setScreenReaderFocusable(true);
            FrameLayout cover = new FrameLayout(a);
            cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            cover.setBackgroundColor(0xffeee5d8);
            addView(cover, -1, a.dp(96));
            image = new ImageView(a);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.addView(image, -1, -1);
            missing = new TextView(a); missing.setText("No photo"); missing.setGravity(Gravity.CENTER);
            cover.addView(missing, -1, -1);
            check = new CheckBox(a); check.setClickable(false); check.setFocusable(false);
            check.setTextSize(14); check.setTextColor(0xff312a24);
            check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(check);
            details = new TextView(a); details.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            details.setTextSize(12); details.setTextColor(0xff655b54);
            addView(details);
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName(CheckBox.class.getName());
            info.setCheckable(true); info.setChecked(check.isChecked());
            if (!isEnabled()) info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
        }

        void bind(Closet.Piece p, boolean on, boolean blocked) {
            setEnabled(!blocked); setAlpha(blocked ? .45f : 1f);
            Bitmap bitmap = a.thumbnail(p.photo());
            image.setImageBitmap(bitmap); missing.setVisibility(bitmap == null ? View.VISIBLE : View.GONE);
            check.setChecked(on); check.setText(p.name());
            details.setText(p.color() + " · " + p.category());
            setBackgroundColor(on ? 0xffefddcc : 0xfffffaf3);
            String state = on ? ", selected. Tap to remove." : blocked ? ", unavailable. Clear the competing selection first." : ", unselected.";
            setContentDescription(p.name() + ", " + p.color() + ", " + p.category() + state);
        }
    }

    private void updatePieces() {
        ArrayList<String> selected = draft.getStringArrayList("pieces");
        linkedPreview.removeAllViews();
        ArrayList<String> photos = new ArrayList<>();
        for (String id : selected) {
            Closet.Piece piece = a.closet.piece(id);
            if (piece != null && !piece.photo().isEmpty()) photos.add(piece.photo());
            if (photos.size() == 4) break;
        }
        if (!photos.isEmpty()) a.imageRow(linkedPreview, photos, 72);
        selectPieces.setText(selected.isEmpty() ? "Choose pieces" : "Choose pieces · " + a.closet.names(selected));
        selectPieces.setEnabled(!a.closet.pieces.isEmpty());
    }

    private void readFields() {
        if (name != null) draft.putString("name", name.getText().toString().trim());
        if (occasion != null) draft.putString("occasion", occasion.getText().toString().trim());
        if (category != null) {
            draft.putString("category", (String) category.getSelectedItem());
            draft.putString("color", (String) color.getSelectedItem());
            draft.putString("style", (String) style.getSelectedItem());
        }
    }

    private void pickPhoto() {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            try {
                a.startActivityForResult(new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*"), PICK_PHOTO);
                return;
            } catch (ActivityNotFoundException ignored) {
                // The document picker can still provide images.
            }
        }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("image/*");
        try {
            a.startActivityForResult(i, PICK_PHOTO);
        } catch (ActivityNotFoundException e) {
            a.toast("Install or enable a photo or file picker to choose an image.");
        }
    }

    private void takePhoto() {
        discardCapture();
        try {
            Uri destination = CaptureProvider.prepare(a);
            draft.putString("capture", destination.toString());
            Intent capture = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            capture.putExtra(MediaStore.EXTRA_OUTPUT, destination);
            capture.setClipData(ClipData.newRawUri("Wardrobe photo", destination));
            capture.addFlags(CAMERA_GRANTS);
            a.startActivityForResult(capture, TAKE_PHOTO);
        } catch (ActivityNotFoundException | SecurityException ex) {
            discardCapture();
            a.toast("The camera is unavailable. Choose a photo from your gallery.");
        } catch (IOException ex) {
            discardCapture();
            a.toast("Could not prepare the camera. Check available phone storage.");
        }
    }

    private void discardCapture() {
        String target = draft.getString("capture", "");
        if (target.isEmpty()) return;
        Uri uri = Uri.parse(target);
        a.revokeUriPermission(uri, CAMERA_GRANTS);
        CaptureProvider.discard(a, uri);
        draft.remove("capture");
    }

    void result(int request, int result, Intent data) {
        if (request == TAKE_PHOTO && draft != null) {
            String target = draft.getString("capture", "");
            if (!target.isEmpty()) {
                Uri uri = Uri.parse(target);
                a.revokeUriPermission(uri, CAMERA_GRANTS);
                if (result == Activity.RESULT_OK) importPhoto(uri);
                else discardCapture();
            }
            return;
        }
        if (request != PICK_PHOTO || result != Activity.RESULT_OK || data == null || draft == null) return;
        Uri uri = data.getData();
        if (uri == null || !"content".equals(uri.getScheme())) {
            a.toast("Choose an image from the photo picker.");
            return;
        }
        importPhoto(uri);
    }

    private void importPhoto(Uri uri) {
        draft.putString("incoming", uri.toString());
        processPhoto(uri, "");
    }

    private void rotatePhoto() {
        String source = draft.getString("photo", "");
        if (source.isEmpty()) return;
        draft.putBoolean("rotating", true);
        processPhoto(null, source);
    }

    private void processPhoto(Uri uri, String source) {
        Bundle current = draft;
        setLoading(true);
        IMAGES.execute(() -> {
            String path = null;
            try {
                path = uri == null ? Photos.rotate(a.getApplicationContext(), source)
                    : Photos.importImage(a.getApplicationContext(), uri);
            } catch (IOException | RuntimeException ignored) {
                // Let the user retry with another image.
            }
            final String imported = path;
            a.runOnUiThread(() -> {
                if (a.isDestroyed() || a.isFinishing() || draft != current) {
                    if (imported != null) new File(a.getFilesDir(), imported).delete();
                    return;
                }
                draft.remove("incoming");
                draft.remove("rotating");
                setLoading(false);
                if (imported == null) a.toast("Could not read this photo. Try a different image.");
                else replacePhoto(imported);
            });
        });
    }

    private void setLoading(boolean loading) {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(!loading);
        camera.setEnabled(!loading);
        selectPhoto.setEnabled(!loading);
        selectPhoto.setText(loading ? "Preparing photo…" : "Choose from gallery");
        rotatePhoto.setEnabled(!loading);
        removePhoto.setEnabled(!loading);
    }

    private void replacePhoto(String path) {
        discardUnsavedPhoto();
        draft.putString("photo", path);
        updatePreview();
    }

    private void updatePreview() {
        Bitmap bitmap = Photos.preview(a, draft.getString("photo", ""), a.dp(250));
        preview.setImageBitmap(bitmap);
        preview.setVisibility(bitmap == null ? View.GONE : View.VISIBLE);
        boolean hasPhoto = !draft.getString("photo", "").isEmpty();
        camera.setText(hasPhoto ? "Retake photo" : "Take photo");
        removePhoto.setVisibility(hasPhoto ? View.VISIBLE : View.GONE);
        rotatePhoto.setVisibility(bitmap != null ? View.VISIBLE : View.GONE);
    }

    private void commit() {
        readFields();
        String mode = draft.getString("mode");
        String photo = draft.getString("photo", "");
        String id = draft.getString("id", "");
        String text = draft.getString("name", "");
        if (!PORTRAIT.equals(mode) && text.isEmpty()) {
            name.setError("Enter a name");
            name.requestFocus();
            return;
        }
        if (PIECE.equals(mode)) {
            Closet.Piece old = a.closet.piece(id);
            Closet.Piece value = new Closet.Piece(id.isEmpty() ? UUID.randomUUID().toString() : id,
                text, draft.getString("category"), draft.getString("color"), draft.getString("style"),
                photo, old == null || old.ready());
            a.closet.putPiece(value);
        } else if (FIT.equals(mode)) {
            ArrayList<String> ids = new ArrayList<>(draft.getStringArrayList("pieces"));
            if (ids.isEmpty() && photo.isEmpty()) {
                a.toast("Choose a look photo or at least one piece.");
                return;
            }
            Closet.Fit old = a.closet.fit(id);
            List<String> baseline = old != null ? old.pieces() : draft.getStringArrayList("sourcePieces");
            String conflict = OutfitSlots.firstConflict(a.closet, ids,
                baseline == null ? java.util.Collections.emptyList() : baseline);
            if (!conflict.isEmpty()) {
                a.toast("Open Choose pieces and remove a competing selection for " + conflict + ".");
                return;
            }
            Closet.Fit value = new Closet.Fit(id.isEmpty() ? UUID.randomUUID().toString() : id,
                text, draft.getString("occasion", ""), photo, ids);
            if (old == null) a.closet.fits.add(value);
            else a.closet.fits.set(a.closet.fits.indexOf(old), value);
        } else {
            a.closet.portrait = photo;
        }
        if (!a.changed()) return;
        String previous = draft.getString("originalPhoto", "");
        draft.putString("originalPhoto", photo);
        if (!previous.equals(photo)) deleteUnreferenced(previous);
        dialog.dismiss();
    }

    private void discardUnsavedPhoto() {
        String photo = draft.getString("photo", "");
        if (!photo.isEmpty() && !photo.equals(draft.getString("originalPhoto"))) {
            deleteUnreferenced(photo);
        }
    }

    void deleteUnreferenced(String photo) {
        if (photo.isEmpty() || a.closet.portrait.equals(photo)) return;
        for (Closet.Piece piece : a.closet.pieces) if (piece.photo().equals(photo)) return;
        for (Closet.Fit look : a.closet.fits) if (look.photo().equals(photo)) return;
        for (Closet.LaundryLoad load : a.closet.laundryLoads()) if (load.fit().photo().equals(photo)) return;
        new File(a.getFilesDir(), photo).delete();
    }

    private void clear() {
        if (draft != null && !a.isChangingConfigurations() && !a.isDestroyed()) {
            discardUnsavedPhoto();
            discardCapture();
        }
        draft = null;
        name = occasion = null;
        category = color = style = null;
        form = linkedPreview = null;
        preview = null;
        camera = selectPhoto = rotatePhoto = removePhoto = selectPieces = null;
        dialog = null;
        a.showPendingSuggestion();
    }
}
