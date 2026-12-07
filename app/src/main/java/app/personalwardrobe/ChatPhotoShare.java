package app.personalwardrobe;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DialogFragment;
import android.app.Fragment;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.text.InputFilter;
import android.view.Gravity;

import android.widget.*;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ChatPhotoShare extends DialogFragment {
    private static final String TAG = "styling-request";
    private static final int CAP = 24, PICK_FOLDER = 6107;
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final LinkedHashSet<String> selected = new LinkedHashSet<>();
    private final List<Uri> files = new ArrayList<>();
    private final List<Bitmap> thumbs = new ArrayList<>();
    private List<ChatStylist.Choice> entries = Collections.emptyList();
    private String request, occasion, originalPortrait, edited = "", message = "";
    private boolean portrait, textOnly, prepared, filesInUse;
    private int token;
    private Bundle export;
    private LinearLayout body;
    private EditText prompt;
    private ScrollView scroll;

    public ChatPhotoShare() {}

    static void show(Activity a, String occasion) {
        close(a);
        Bundle args = new Bundle();
        args.putString("occasion", occasion == null ? "" : occasion.trim());
        ChatPhotoShare next = new ChatPhotoShare(); next.setArguments(args);
        a.getFragmentManager().beginTransaction().add(next, TAG).commitAllowingStateLoss();
    }

    static void close(Activity a) {
        Fragment open = a.getFragmentManager().findFragmentByTag(TAG);
        if (open instanceof ChatPhotoShare) ((ChatPhotoShare) open).dismissAllowingStateLoss();
    }

    private WardrobeActivity host() { return (WardrobeActivity) getActivity(); }

    @Override public Dialog onCreateDialog(Bundle state) {
        occasion = getArguments().getString("occasion", "");
        request = state == null ? UUID.randomUUID().toString() : state.getString("request");
        if (state == null) {
            // Start with a spread of garment types even if the user added a whole category at once.
            Map<String, Deque<String>> bins = new LinkedHashMap<>();
            for (ChatStylist.Choice c : catalog()) {
                bins.computeIfAbsent(c.category(), k -> new ArrayDeque<>()).add(c.key());
            }
            boolean found = true;
            while (selected.size() < CAP && found) {
                found = false;
                for (Deque<String> bin : bins.values()) {
                    if (!bin.isEmpty()) { selected.add(bin.remove()); found = true; }
                    if (selected.size() == CAP) break;
                }
            }
            textOnly = selected.isEmpty();
        } else {
            selected.addAll(state.getStringArrayList("selected"));
            textOnly = state.getBoolean("textOnly"); portrait = state.getBoolean("portrait");
            edited = state.getString("edited", ""); export = state.getBundle("export");
        }
        scroll = new ScrollView(host());
        body = new LinearLayout(host()); body.setOrientation(LinearLayout.VERTICAL);
        int pad = host().dp(16); body.setPadding(pad,pad/2,pad,pad);
        body.setFocusableInTouchMode(true); scroll.addView(body);
        prepare();
        return new AlertDialog.Builder(host()).setTitle("Style with ChatGPT")
            .setView(scroll).setNegativeButton("Close", null).create();
    }

    @Override public void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("request", request); out.putStringArrayList("selected", new ArrayList<>(selected));
        out.putBoolean("textOnly", textOnly); out.putBoolean("portrait", portrait);
        out.putString("edited", prompt == null ? edited : prompt.getText().toString());
        out.putBundle("export", export);
    }

    @Override public void onDestroyView() {
        token++;
        releaseUnused();
        body = null; prompt = null; scroll = null;
        super.onDestroyView();
    }

    private List<ChatStylist.Choice> catalog() {
        List<ChatStylist.Choice> photos = new ArrayList<>();
        for (ChatStylist.Choice c : ChatStylist.choices(host().closet, occasion)) {
            if (!c.photo().isEmpty()) photos.add(c);
        }
        return photos;
    }

    private List<ChatStylist.Choice> current() {
        if (textOnly) return ChatStylist.choices(host().closet, occasion);
        List<ChatStylist.Choice> chosen = new ArrayList<>();
        for (ChatStylist.Choice c : catalog()) if (selected.contains(c.key())) chosen.add(c);
        return chosen;
    }

    private void releaseUnused() {
        if (!filesInUse && !files.isEmpty()) {
            Context app = host().getApplicationContext();
            List<Uri> unused = new ArrayList<>(files);
            WORK.execute(() -> StylePhotos.discard(app, unused));
        }
        filesInUse = false;
        files.clear(); thumbs.clear();
    }

    private void prepare() {
        releaseUnused();
        int generation = ++token;
        prepared = false; prompt = null; message = "";
        entries = current(); originalPortrait = host().closet.portrait;
        if (originalPortrait.isEmpty() || textOnly) portrait = false;
        if (textOnly) { prepared = true; render(); return; }
        if (entries.isEmpty()) { message = "Choose at least one ready garment or complete-outfit photo."; render(); return; }
        body.removeAllViews();
        line("Preparing a private preview on this phone…");
        List<StylePhotos.Picture> photos = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            ChatStylist.Choice c = entries.get(i);
            photos.add(new StylePhotos.Picture(ChatStylist.label(c, i), c.name() + " · " + c.category(), c.photo()));
        }
        Context app = host().getApplicationContext();
        String fullBody = portrait ? originalPortrait : "";
        WORK.execute(() -> {
            List<Uri> output = new ArrayList<>(); List<Bitmap> images = new ArrayList<>();
            try {
                output.addAll(StylePhotos.write(app, photos));
                if (output.isEmpty()) throw new IOException("No photo sheets were created.");
                if (!fullBody.isEmpty()) {
                    Uri reference = StylePhotos.portrait(app, fullBody);
                    if (reference == null) throw new IOException("Full-body photo could not be read. Deselect it or update your portrait.");
                    output.add(reference);
                }
                for (Uri uri : output) images.add(preview(app, uri));
                MAIN.post(() -> {
                    if (!isAdded() || token != generation) {
                        WORK.execute(() -> StylePhotos.discard(app, output));
                        return;
                    }
                    files.addAll(output); thumbs.addAll(images); prepared = true; render();
                });
            } catch (IOException | RuntimeException e) {
                StylePhotos.discard(app, output);
                MAIN.post(() -> {
                    if (!isAdded() || token != generation) return;
                    message = "Could not prepare the photos. " + (e.getMessage() == null ? "Choose your photos and try again." : e.getMessage());
                    render();
                });
            }
        });
    }

    private static Bitmap preview(Context app, Uri uri) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream in = app.getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, options); }
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 1000) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        try (InputStream in = app.getContentResolver().openInputStream(uri)) {
            Bitmap bitmap = BitmapFactory.decodeStream(in, null, options);
            if (bitmap == null) throw new IOException("One preview could not be read.");
            return bitmap;
        }
    }

    private void render() {
        body.removeAllViews(); prompt = null;
        int available = catalog().size();
        line(occasion.isEmpty() ? "Occasion · Today" : "Occasion · " + occasion);
        if (textOnly) {
            line(available == 0 ? "Add a photo to a ready wardrobe item to get visual styling advice. You can send wardrobe details now."
                : "This request contains wardrobe details only.");
        } else {
            line(entries.size() + " of " + available + " ready wardrobe photos selected. Review what ChatGPT will see.");
        }
        if (!message.isEmpty()) line(message);
        if (available > 0 || !textOnly) button("Choose wardrobe photos", this::choose);
        if (!textOnly) {
            if (!host().closet.portrait.isEmpty()) {
                CheckBox include = new CheckBox(host()); include.setText("Include my full-body photo");
                include.setChecked(portrait); body.addView(include);
                include.setOnCheckedChangeListener((v,on) -> { portrait=on; edited=""; prepare(); });
            }
            for (int i=0; i<thumbs.size(); i++) {
                boolean reference = portrait && i == thumbs.size()-1;
                String label = reference ? "Full-body reference" : "Wardrobe sheet " + (i+1);
                line(label);
                ImageView image = new ImageView(host()); image.setImageBitmap(thumbs.get(i));
                image.setScaleType(ImageView.ScaleType.FIT_CENTER); image.setAdjustViewBounds(true);
                image.setMaxHeight(host().dp(370)); image.setContentDescription(label);
                body.addView(image,-1,-2);
            }
            button("Use text only", () -> { textOnly=true; edited=""; prepare(); });
        }
        if (prepared && entries.isEmpty()) line("Add a ready garment or a complete outfit to request a suggestion.");
        if (prepared && !entries.isEmpty()) {
            line("Styling request");
            prompt = new EditText(host());
            prompt.setSingleLine(false); prompt.setMaxLines(6); prompt.setMinLines(2); prompt.setGravity(Gravity.TOP);
            prompt.setContentDescription("Styling request"); prompt.setTextSize(14);
            prompt.setFilters(new InputFilter[]{new InputFilter.LengthFilter(ChatStylist.MAX_PROMPT)});
            prompt.setText(edited.isEmpty() ? ChatStylist.prompt(host().closet, entries, occasion, request, !textOnly, portrait) : edited);
            body.addView(prompt);
            if (!textOnly) line("The request is also copied when you open ChatGPT. Paste it into the chat if only the photos appear.");
            button(textOnly ? "Open request in ChatGPT" : "Share these photos with ChatGPT", this::send);
            button("Copy request", () -> { if (approved()) host().toast("Styling request copied"); });
            if (!textOnly) button("Save photos and request for manual attachment", this::pickFolder);
            button(textOnly ? "Open ChatGPT to paste request" : "Open ChatGPT to attach saved photos", this::openManually);
        }
        body.requestFocus();
        scroll.post(() -> scroll.scrollTo(0,0));
    }

    private void choose() {
        List<ChatStylist.Choice> items = catalog();
        if (items.isEmpty()) { host().toast("Add a photo to a ready item in your closet."); return; }
        Set<String> next = new LinkedHashSet<>();
        String[] names = new String[items.size()]; boolean[] checked = new boolean[items.size()];
        for (int i=0;i<items.size();i++) {
            ChatStylist.Choice c=items.get(i); names[i]=c.name()+" · "+c.category();
            checked[i]=selected.contains(c.key());
            if (checked[i]) next.add(c.key());
        }
        AlertDialog picker = new AlertDialog.Builder(host()).setTitle("Choose up to " + CAP + " photos")
            .setMultiChoiceItems(names, checked, (d,index,on) -> {
                String key=items.get(index).key();
                if (!on) next.remove(key);
                else if (next.size() < CAP) next.add(key);
                else {
                    ((AlertDialog)d).getListView().setItemChecked(index,false);
                    host().toast("Deselect another photo first. Each request can include " + CAP + ".");
                }
            }).setNegativeButton("Cancel",null).setPositiveButton("Preview",null).create();
        picker.setOnShowListener(d -> picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (next.isEmpty()) { host().toast("Choose at least one wardrobe photo."); return; }
            selected.clear(); selected.addAll(next); textOnly=false; edited=""; picker.dismiss(); prepare();
        }));
        picker.show();
    }

    private boolean approved() {
        if (!entries.equals(current()) || (portrait && !originalPortrait.equals(host().closet.portrait))) {
            edited = ""; prepare(); host().toast("Your wardrobe changed. Review the updated request."); return false;
        }
        String value = prompt.getText().toString().trim();
        if (value.isEmpty()) { prompt.setError("Enter a styling request"); return false; }
        edited = value;
        ChatSuggestions.remember(host(), request, occasion);
        ChatStylist.copy(host(), value);
        return true;
    }

    private void send() {
        if (!approved()) return;
        try {
            startActivity(ChatStylist.shareIntent(edited, files));
            filesInUse = !files.isEmpty();
        } catch (ActivityNotFoundException | SecurityException unsupported) {
            if (textOnly) openManually();
            else {
                new AlertDialog.Builder(host()).setTitle("Attach these photos in ChatGPT")
                    .setMessage("The installed app could not open this photo request. Save the sheets to a folder, open ChatGPT, then attach those files and paste the copied request.")
                    .setNegativeButton("Back",null).setPositiveButton("Save files", (d,w) -> pickFolder()).show();
            }
        }
    }

    private void openManually() {
        if (!approved()) return;
        Intent launcher = host().getPackageManager().getLaunchIntentForPackage(ChatStylist.PACKAGE);
        if (launcher == null) launcher = new Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com/"));
        try {
            startActivity(launcher);
            host().toast(textOnly ? "Paste the copied request in ChatGPT." : "Attach the saved JPEG files, then paste the copied request.");
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            host().toast("Request copied. Open ChatGPT and paste it when available.");
        }
    }

    private void pickFolder() {
        if (!approved()) return;
        export = new Bundle();
        ArrayList<String> uris = new ArrayList<>();
        for (Uri uri : files) uris.add(uri.toString());
        export.putStringArrayList("uris", uris); export.putString("prompt", edited); export.putBoolean("portrait", portrait);
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_FOLDER);
            filesInUse = true;
        } catch (ActivityNotFoundException | SecurityException e) {
            export = null; host().toast("Enable the system file picker to save the photo sheets.");
        }
    }

    @Override public void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code,result,data);
        if (code != PICK_FOLDER || export == null) return;
        Bundle task=export; export=null;
        if (result != Activity.RESULT_OK || data == null || data.getData() == null) return;
        Uri tree=data.getData();
        Context app=host().getApplicationContext();
        String directory="Wardrobe-" + UUID.randomUUID().toString().substring(0,8);
        if (prompt != null) edited=prompt.getText().toString();
        message="Saving photo files and styling request…"; render();
        WORK.execute(() -> {
            String status;
            try {
                exportTo(app.getContentResolver(),tree,directory,task);
                status="Saved the JPEG files and request in " + directory + ". Attach the JPEGs in ChatGPT and paste the request.";
            } catch (IOException | RuntimeException failure) {
                status="Could not save the full set in " + directory + ". Choose a writable folder and try again.";
            }
            String finalStatus=status;
            MAIN.post(() -> {
                Toast.makeText(app, finalStatus, Toast.LENGTH_LONG).show();
                if (isAdded() && body != null) { message=finalStatus; if (prompt != null) edited=prompt.getText().toString(); render(); }
            });
        });
    }

    private static void exportTo(ContentResolver resolver, Uri tree, String directory, Bundle task) throws IOException {
        Uri parent=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
        Uri folder=DocumentsContract.createDocument(resolver,parent,DocumentsContract.Document.MIME_TYPE_DIR,directory);
        if (folder == null) throw new IOException("Cannot create folder");
        boolean complete=false;
        try {
            ChatStylist.writeExport(task.getStringArrayList("uris"), task.getBoolean("portrait"), task.getString("prompt",""),
                value -> resolver.openInputStream(Uri.parse(value)),
                (name, mime) -> create(resolver, folder, mime, name));
            complete=true;
        } finally {
            if (!complete) {
                try { DocumentsContract.deleteDocument(resolver,folder); }
                catch (IOException | RuntimeException ignored) { /* The picker may have lost access. */ }
            }
        }
    }

    private static OutputStream create(ContentResolver r, Uri folder, String mime, String name) throws IOException {
        Uri output=DocumentsContract.createDocument(r,folder,mime,name);
        if (output == null) throw new IOException("Cannot create " + name);
        OutputStream stream=r.openOutputStream(output);
        if (stream == null) throw new IOException("Cannot write " + name);
        return stream;
    }

    private void line(String text) {
        TextView view=new TextView(host()); view.setText(text); view.setTextSize(15);
        view.setPadding(0,host().dp(7),0,host().dp(4)); body.addView(view);
    }

    private void button(String text, Runnable action) {
        Button b=new Button(host()); b.setText(text); b.setAllCaps(false); b.setOnClickListener(v -> action.run()); body.addView(b);
    }
}
