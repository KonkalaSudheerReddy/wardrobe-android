package app.personalwardrobe;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.*;

public final class WardrobeActivity extends Activity {
    private static final int PAPER = 0xfff6f0e8, CARD = 0xfffffbf5, INK = 0xff312a24,
        MUTED = 0xff655b54, ACCENT = 0xff95432d, LIGHT = 0xfff8ede2, LINE = 0xffdacfc3;
    private static final String[] TABS = {"Dress", "Closet", "Laundry", "History"};
    private static final int PER_PAGE = 18;
    private static final String ALL = "All categories", OTHER = "Other pieces";
    private static final List<String> MAIN_CATEGORIES = Arrays.asList("Shirts", "T-shirts", "Pants", "Shorts", "Night pants");
    Closet closet;
    private Editors editors;
    private SharedPreferences prefs;
    private String savedCollection, pendingSuggestion;
    private LinearLayout body;
    private EditText prompt;
    private int tab, page, selectedLook, pickIndex;
    private boolean showingPick;
    private long pickSeed;
    private List<Closet.Fit> pickOptions;
    private static final String[] PICK_TYPES = {"Shirt", "T-shirt", "Shorts", "Night pants", "Pants", "Jacket", "Hoodie"};
    private final ArrayList<String> picks = new ArrayList<>();
    private ArrayList<String> openPicks;
    private boolean showFits, washing = true, byOutfit = true, asked;
    private String category = "All categories", occasion = "", occasionInput = "";
    private final DateTimeFormatter dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM);
    private final android.util.LruCache<String, Bitmap> thumbs = new android.util.LruCache<String, Bitmap>(4096) {
        @Override protected int sizeOf(String key, Bitmap bmp) { return Math.max(1, bmp.getByteCount() / 1024); }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("wardrobe", MODE_PRIVATE);
        byOutfit = prefs.getBoolean("laundry.byOutfit", true);
        try { load(); }
        catch (Exception ex) {
            new AlertDialog.Builder(this).setTitle("Wardrobe could not open")
                .setMessage("Your saved collection could not be read. Close the app and try again.")
                .setCancelable(false).setPositiveButton("Close", (d,w) -> finish()).show();
            return;
        }
        if (saved != null) {
            pendingSuggestion = saved.getString("pendingSuggestion");
            showingPick = saved.getBoolean("showingPick"); pickIndex = saved.getInt("pickIndex"); pickSeed = saved.getLong("pickSeed");
            ArrayList<String> restoredPicks = saved.getStringArrayList("picks");
            if (restoredPicks != null) picks.addAll(restoredPicks);
            openPicks = saved.getStringArrayList("openPicks");
            tab = saved.getInt("tab"); page = saved.getInt("page"); asked = saved.getBoolean("asked");
            occasion = saved.getString("occasion", ""); category = saved.getString("category", "All categories");
            occasionInput = saved.getString("occasionInput", occasion); selectedLook = saved.getInt("selectedLook");
            washing = saved.getBoolean("washing", true); showFits = saved.getBoolean("fits");
        }
        editors = new Editors(this);
        render();
        editors.restoreState(saved);
        if (openPicks != null && tab == 0 && !editors.hasDraft()) chooseThings();
        if (saved == null) acceptShareIntent(getIntent());
        else {
            clearShareIntent();
            showPendingSuggestion();
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (closet != null) acceptShareIntent(intent);
    }

    private void clearShareIntent() {
        if (getIntent() != null && Intent.ACTION_SEND.equals(getIntent().getAction())) {
            setIntent(new Intent(this, WardrobeActivity.class).setAction(Intent.ACTION_MAIN));
        }
    }

    private void acceptShareIntent(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return;
        clearShareIntent();
        if (!"text/plain".equalsIgnoreCase(intent.getType())
                || (intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
        CharSequence text;
        try {
            text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        } catch (RuntimeException malformed) {
            toast("Wardrobe could not read the shared text.");
            return;
        }
        if (text == null || text.length() == 0) { toast("Share a text reply from ChatGPT."); return; }
        if (text.length() > 65536) { toast("Share just the outfit suggestions from the reply."); return; }
        pendingSuggestion = text.toString();
        if (editors.hasDraft()) toast("Finish editing to review the shared suggestions.");
        else showPendingSuggestion();
    }

    void showPendingSuggestion() {
        if (pendingSuggestion == null || editors.hasDraft() || isFinishing() || isDestroyed() || isChangingConfigurations()) return;
        String text = pendingSuggestion;
        pendingSuggestion = null;
        navigate(0);
        ChatSuggestions.receive(this, closet, text);
    }

    private void load() throws Exception {
        savedCollection = prefs.getString("collection", null);
        closet = savedCollection == null ? new Closet() : Closet.read(savedCollection);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (prompt != null && tab == 0) occasionInput = prompt.getText().toString();
        state.putString("occasionInput", occasionInput); state.putInt("selectedLook", selectedLook);
        state.putInt("tab", tab); state.putInt("page", page); state.putBoolean("asked", asked);
        state.putString("occasion", occasion); state.putString("category", category);
        state.putBoolean("washing", washing); state.putBoolean("fits", showFits);
        state.putString("pendingSuggestion", pendingSuggestion);
        state.putBoolean("showingPick", showingPick); state.putInt("pickIndex", pickIndex); state.putLong("pickSeed", pickSeed);
        state.putStringArrayList("picks", new ArrayList<>(picks));
        if (openPicks != null) state.putStringArrayList("openPicks", new ArrayList<>(openPicks));
        if (editors != null) editors.saveState(state);
    }

    @Override protected void onActivityResult(int request, int result, Intent intent) {
        super.onActivityResult(request, result, intent);
        if (editors != null) editors.result(request, result, intent);
    }

    boolean changed() {
        pickOptions = null;
        try {
            String updated = closet.json().toString();
            if (!prefs.edit().putString("collection", updated).commit()) throw new Exception();
            savedCollection = updated;
        } catch (Exception ex) {
            try { closet = savedCollection == null ? new Closet() : Closet.read(savedCollection); } catch (Exception ignored) { finish(); }
            toast("Could not save. Check available phone storage.");
            render();
            return false;
        }
        render();
        return true;
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
    int dp(int n) { return Math.round(getResources().getDisplayMetrics().density * n); }

    private void navigate(int index) {
        if (prompt != null) occasionInput = prompt.getText().toString();
        tab = index; page = 0;
        render();
    }

    private void render() {
        prompt = null;
        LinearLayout root = column();
        root.setBackgroundColor(PAPER);
        root.setFocusableInTouchMode(true);
        setContentView(root);
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((v,insets) -> {
                android.graphics.Insets safe = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                    | android.view.WindowInsets.Type.displayCutout() | android.view.WindowInsets.Type.ime());
                v.setPadding(safe.left,safe.top,safe.right,safe.bottom);
                return insets;
            });
        }
        getWindow().setStatusBarColor(INK); getWindow().setNavigationBarColor(PAPER);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        LinearLayout header = row(); pad(header, 18, 7); header.setBackgroundColor(INK);
        android.text.SpannableString wordmark = new android.text.SpannableString("Wardrobe.");
        wordmark.setSpan(new android.text.style.ForegroundColorSpan(0xffe8a17f), 8, 9, 0);
        TextView brand = text("", 28, LIGHT);
        brand.setText(wordmark); brand.setTypeface(Typeface.SERIF, Typeface.ITALIC);
        header.addView(brand, weight());
        Button profile = action("My photo", () -> editors.portrait(), false);
        profile.setTextColor(LIGHT); profile.setTextSize(13);
        profile.setBackground(shape(0xff44392f,0xff675443,22));
        header.addView(profile);
        header.addView(new Space(this), dp(4), 1);
        Button settings = action("Settings", () -> UpdateSettings.show(this), false);
        settings.setTextColor(LIGHT); settings.setTextSize(13);
        settings.setBackground(shape(0xff44392f,0xff675443,22));
        header.addView(settings); root.addView(header);
        LinearLayout nav = row(); nav.setBackgroundColor(CARD);
        for (int i = 0; i < TABS.length; i++) {
            final int target = i;
            LinearLayout cell = column();
            TextView link = text(TABS[i], 14, tab == i ? ACCENT : MUTED);
            link.setGravity(Gravity.CENTER); link.setMinHeight(dp(48));
            if (i == tab) { link.setTypeface(Typeface.DEFAULT, Typeface.BOLD); link.setSelected(true); }
            link.setFocusable(true); link.setOnClickListener(v -> navigate(target));
            cell.addView(link, -1, -2);
            View underline = new View(this); underline.setBackgroundColor(tab == i ? ACCENT : LINE);
            cell.addView(underline, -1, dp(2)); nav.addView(cell, weight());
        }
        root.addView(nav);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        body = column(); pad(body, 16, 16); scroll.addView(body);
        switch (tab) {
            case 0: dress(); break;
            case 1: wardrobe(); break;
            case 2: laundry(); break;
            default: history(); break;
        }
    }

    private void dress() {
        heading("What’s the occasion?");
        LinearLayout searchBar = row(); searchBar.setBackground(shape(CARD, LINE, 10)); pad(searchBar, 4, 4);
        prompt = new EditText(this); prompt.setSingleLine(); prompt.setText(occasionInput);
        prompt.setTextColor(INK); prompt.setHintTextColor(MUTED); prompt.setTextSize(16);
        prompt.setHint("e.g. A dinner date"); prompt.setBackgroundColor(CARD); pad(prompt, 8, 4);
        prompt.setMinHeight(dp(48));
        prompt.setFilters(new InputFilter[]{new InputFilter.LengthFilter(180)});
        searchBar.addView(prompt, weight());
        LinearLayout actionsBar = searchBar;
        if (getResources().getConfiguration().screenWidthDp < 390 || getResources().getConfiguration().fontScale > 1.25f) {
            body.addView(searchBar); gap(body, 5);
            actionsBar = row();
        }
        Button styleButton = action("Style me", this::search, true);
        Button pickButton = action("Pick things", this::chooseThings, false);
        if (actionsBar == searchBar) {
            actionsBar.addView(styleButton); actionsBar.addView(new Space(this), dp(4), 1); actionsBar.addView(pickButton);
        } else {
            actionsBar.addView(styleButton, weight()); actionsBar.addView(new Space(this), dp(6), 1); actionsBar.addView(pickButton, weight());
        }
        body.addView(actionsBar); gap(body, 8);
        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout quick = row();
        for (String value : new String[]{"Date night", "Work", "Gym", "Weekend", "Sunny picnic", "Cool evening", "Bedtime"}) {
            boolean selected = asked && value.equalsIgnoreCase(occasion);
            Button chip = action(value, () -> { prompt.setText(value); search(); }, false);
            chip.setTextSize(13); chip.setSelected(selected);
            chip.setBackground(shape(selected ? 0xffecddce : PAPER, selected ? 0xffc9a992 : LINE, 20));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2,-2);
            size.setMarginEnd(dp(5)); quick.addView(chip,size);
        }
        chipScroll.addView(quick); body.addView(chipScroll);
        gap(body, 10);
        body.addView(action("Suggestions from ChatGPT", () -> {
            occasionInput = prompt.getText().toString().trim();
            ChatSuggestions.show(this, closet, occasionInput);
        }, false));
        prompt.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
        prompt.setOnEditorActionListener((v,a,event) -> { search(); return true; });
        if (showingPick) {
            showPickedOutfit();
        } else if (closet.pieces.isEmpty() && closet.fits.isEmpty()) {
            section("Start your wardrobe");
            note(body, "Add a top and bottoms to build your first outfit, or save a photo of a complete look.");
            gap(body, 8);
            LinearLayout actions = row();
            addAction(actions, "Add a piece", () -> editors.piece(null), false);
            addAction(actions, "Add a look", () -> editors.fit(null), false); body.addView(actions);
        } else if (asked) {
            Stylist.Suggestions suggestions = Stylist.suggestions(closet, occasion);
            List<Closet.Fit> looks = suggestions.looks();
            selectedLook = Math.max(0, Math.min(selectedLook, looks.size() - 1));
            gap(body, 14);
            LinearLayout selector = row();
            TextView title = text("Your options", 24, INK); title.setTypeface(Typeface.SERIF);
            selector.addView(title, weight());
            if (looks.size() > 1) {
                Button next = action("Next look " + (selectedLook + 1) + "/" + looks.size(), () -> {
                    occasionInput = prompt.getText().toString();
                    selectedLook = (selectedLook + 1) % looks.size();
                    render();
                }, false);
                next.setContentDescription("Show next look. Currently " + (selectedLook + 1) + " of " + looks.size());
                next.setTextColor(ACCENT); next.setBackgroundColor(PAPER);
                selector.addView(next);
            }
            body.addView(selector);
            if (looks.isEmpty()) {
                note(body, suggestions.emptyMessage());
                gap(body, 6);
                body.addView(action("Open closet", () -> navigate(1), false));
            } else fitCard(looks.get(selectedLook), true);
        }
    }

    private void chooseThings() {
        if (openPicks == null) openPicks = new ArrayList<>(picks);
        ArrayList<String> draft = openPicks;
        boolean[] checked = new boolean[PICK_TYPES.length];
        for (int i = 0; i < checked.length; i++) checked[i] = draft.contains(PICK_TYPES[i]);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Pick things")
            .setMultiChoiceItems(PICK_TYPES, checked, (d,i,on) -> {
                if (on && !draft.contains(PICK_TYPES[i])) draft.add(PICK_TYPES[i]);
                if (!on) draft.remove(PICK_TYPES[i]);
            }).setNegativeButton("Cancel", null).setPositiveButton("Build outfit", null).create();
        dialog.setOnDismissListener(d -> { if (openPicks == draft) openPicks = null; });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (draft.isEmpty()) { toast("Pick at least one clothing type."); return; }
            picks.clear(); picks.addAll(draft);
            occasionInput = prompt.getText().toString().trim();
            occasion = occasionInput.isEmpty() ? (picks.contains("Night pants") ? "Bedtime" : "Everyday") : occasionInput;
            showingPick = true; asked = true; pickIndex = 0; pickSeed = new Random().nextLong(); pickOptions = null;
            dialog.dismiss(); render();
        });
    }

    private void showPickedOutfit() {
        if (pickOptions == null) pickOptions = PickThings.options(closet, occasion, picks, pickSeed);
        List<Closet.Fit> options = pickOptions;
        section("Your picked outfit");
        note(body, occasion + " · " + String.join(", ", picks));
        if (options.isEmpty()) {
            note(body, "No ready outfit fits these picks and this occasion. Try other types, check Laundry, or log a different look for this occasion before repeating.");
            body.addView(action("Change picks", this::chooseThings, false));
            return;
        }
        pickIndex = Math.max(0, Math.min(pickIndex, options.size()-1));
        fitCard(options.get(pickIndex), true);
        gap(body, 6);
        LinearLayout controls = row();
        if (options.size() > 1) {
            addAction(controls, "Shuffle outfit", () -> {
                occasionInput = prompt.getText().toString();
                pickIndex = (pickIndex+1) % options.size(); render();
            }, false);
        }
        addAction(controls, "Change picks", this::chooseThings, false);
        body.addView(controls);
    }

    private void search() {
        String query = prompt.getText().toString().trim();
        if (query.isEmpty()) { prompt.setError("Enter an occasion"); prompt.requestFocus(); return; }
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(prompt.getWindowToken(), 0);
        occasionInput = occasion = query; asked = true; showingPick = false; selectedLook = 0; render();
    }

    private void wardrobe() {
        heading("My closet");
        LinearLayout choice = row();
        addAction(choice, "Pieces · " + closet.pieces.size(), () -> { showFits = false; page = 0; render(); }, !showFits);
        addAction(choice, "Looks · " + closet.fits.size(), () -> { showFits = true; page = 0; render(); }, showFits);
        body.addView(choice); gap(body, 12);
        if (showFits) {
            body.addView(action("Add a complete look", () -> editors.fit(null), false));
            if (closet.fits.isEmpty()) { gap(body, 14); note(body, "Save a full outfit photo or link pieces you wear together."); }
            List<Closet.Fit> recent = new ArrayList<>(closet.fits); Collections.reverse(recent);
            for (Closet.Fit f : slice(recent)) fitCard(f, false);
            pager(recent.size());
        } else {
            LinearLayout tools = row();
            addAction(tools, "Add a piece", () -> editors.newPiece(category), false);
            addAction(tools, category, this::pickCategory, false); body.addView(tools);
            if (category.equals(ALL)) categoryBoxes();
            List<Closet.Piece> list = new ArrayList<>();
            for (Closet.Piece p : closet.pieces) if (inCategory(p, category)) list.add(p);
            section(category.equals(ALL) ? "All pieces" : category);
            Collections.reverse(list);
            if (list.isEmpty()) { gap(body, 14); note(body, "Add a garment or accessory to this collection."); }
            for (Closet.Piece p : slice(list)) {
                LinearLayout card = card();
                if (!p.photo().isEmpty()) imageRow(card, Collections.singletonList(p.photo()), 112);
                title(card, p.name()); note(card, p.category() + " · " + p.color() + " · " + p.style() + (p.id().startsWith("sample-casual-") ? " · Sample piece" : ""));
                note(card, recency(closet.lastPiece(p.id())) + (p.ready() ? "" : " · In laundry"));
                gap(card, 7); LinearLayout actions = row();
                addAction(actions, "Log wear", () -> logWear(new Closet.Fit("", p.name(), "", "", Collections.singletonList(p.id())), "", false), false);
                addAction(actions, "Edit", () -> editors.piece(p), false); card.addView(actions);
            }
            pager(list.size());
        }
    }

    private boolean inCategory(Closet.Piece p, String filter) {
        if (ALL.equals(filter)) return true;
        return OTHER.equals(filter) ? !MAIN_CATEGORIES.contains(p.category()) : filter.equals(p.category());
    }

    private void categoryBoxes() {
        List<String> groups = new ArrayList<>(MAIN_CATEGORIES);
        groups.add(OTHER);
        int columns = getResources().getConfiguration().screenWidthDp >= 550 ? 3 : 2;
        LinearLayout line = null;
        for (int i = 0; i < groups.size(); i++) {
            if (i % columns == 0) {
                gap(body, 9);
                line = row(); body.addView(line);
            }
            String group = groups.get(i), cover = "";
            int count = 0;
            for (Closet.Piece piece : closet.pieces) if (inCategory(piece, group)) {
                count++;
                if (!piece.photo().isEmpty()) cover = piece.photo();
            }
            LinearLayout tile = column();
            tile.setBackground(shape(CARD, LINE, 10)); tile.setClipToOutline(true);
            Bitmap bitmap = thumbnail(cover);
            if (bitmap == null) {
                TextView empty = text(count == 0 ? "No pieces yet" : "No photo", 13, MUTED);
                empty.setGravity(Gravity.CENTER); empty.setBackgroundColor(LIGHT);
                tile.addView(empty, -1, dp(84));
            } else {
                ImageView image = new ImageView(this); image.setImageBitmap(bitmap);
                image.setScaleType(ImageView.ScaleType.CENTER_CROP); tile.addView(image, -1, dp(84));
            }
            TextView name = text(group + " · " + count, 16, INK); name.setTypeface(Typeface.SERIF);
            pad(name, 9, 7); tile.addView(name);
            tile.setFocusable(true); tile.setContentDescription("Browse " + group + ", " + count + " pieces");
            tile.setOnClickListener(v -> { category = group; page = 0; render(); });
            LinearLayout.LayoutParams size = weight();
            if (i % columns != columns - 1) size.setMarginEnd(dp(7));
            line.addView(tile, size);
        }
    }

    private void pickCategory() {
        List<String> options = new ArrayList<>(); options.add(ALL); options.add(OTHER); options.addAll(Arrays.asList(Closet.CATEGORIES));
        new AlertDialog.Builder(this).setTitle("Category").setItems(options.toArray(new String[0]),
            (d,i) -> { category = options.get(i); page = 0; render(); }).show();
    }

    private void fitCard(Closet.Fit f, boolean suggestion) {
        LinearLayout card = card();
        LinearLayout content = card;
        if (suggestion) {
            pad(card, 0, 0); card.setClipToOutline(true);
            content = column(); pad(content, 14, 12);
        }
        boolean unavailable = !suggestion && !closet.canWear(f);
        LookBoard.attach(this, card, f, !unavailable);
        if (suggestion) {
            card.addView(content);
            TextView label = text(f.id().isEmpty() ? "FROM YOUR CLOSET" : "SAVED OUTFIT", 11, ACCENT);
            label.setTypeface(Typeface.DEFAULT, Typeface.BOLD); label.setLetterSpacing(.12f);
            content.addView(label); gap(content, 4);
        }
        title(content, f.name());
        if (!f.pieces().isEmpty()) note(content, closet.names(f.pieces()));
        if (!f.id().isEmpty() && !f.occasion().trim().isEmpty()) note(content, "Saved for " + f.occasion() + ".");
        if (suggestion && f.id().isEmpty()) note(content, styleReason(f));
        note(content, recency(closet.lastFit(f.id(), f.pieces())));
        if (unavailable) {
            ArrayList<String> waiting = new ArrayList<>();
            for (String id : f.pieces()) {
                Closet.Piece p = closet.piece(id);
                if (p != null && !p.ready()) waiting.add(p.name());
            }
            note(content, waiting.isEmpty() ? "A linked piece is unavailable."
                : "Waiting for laundry · " + String.join(", ", waiting));
            card.setBackground(shape(0xffe6e4e1, 0xffc4c1bc, 14));
            card.setAlpha(.78f); card.setEnabled(false);
            return;
        }
        gap(content, 7); LinearLayout actions = row();
        actions.addView(action("Log a wear", () -> logWear(f, suggestion ? occasion : f.occasion()), true), weight());
        actions.addView(new Space(this), dp(6), 1);
        actions.addView(action(f.id().isEmpty() ? "Save look" : "Edit look", () -> saveLook(f), false), weight());
        content.addView(actions);
        if (!suggestion) {
            gap(content, 6);
            LinearLayout management = row();
            management.addView(action("Duplicate look", () -> editors.duplicateFit(f), false), weight());
            management.addView(new Space(this), dp(6), 1);
            management.addView(action("Delete look", () -> deleteLook(f), false), weight());
            content.addView(management);
        }
    }

    void lookBoard(LinearLayout parent, Closet.Fit fit) {
        LookBoard.attach(this, parent, fit);
    }

    private String styleReason(Closet.Fit fit) {
        Map<String, String> firstOfStyle = new LinkedHashMap<>();
        Closet.Piece belt = null, shoes = null;
        String stylePair = "";
        for (String id : fit.pieces()) {
            Closet.Piece piece = closet.piece(id);
            if (piece == null) continue;
            if ("Belts".equals(piece.category())) belt = piece;
            if ("Shoes".equals(piece.category())) shoes = piece;
            String first = firstOfStyle.putIfAbsent(piece.style(), piece.name());
            if (first != null && stylePair.isEmpty())
                stylePair = first + " and " + piece.name() + " share your “" + piece.style() + "” tag.";
        }
        if (belt != null && shoes != null && belt.color().equals(shoes.color()) && !"Unspecified".equals(belt.color()))
            return "The " + belt.color().toLowerCase(Locale.getDefault()) + " belt matches the colour of your shoes.";
        return stylePair.isEmpty() ? "These pieces are marked ready to wear for " + occasion + "." : stylePair;
    }

    void saveLook(Closet.Fit fit) {
        editors.fit(fit);
    }

    private void deleteLook(Closet.Fit fit) {
        new AlertDialog.Builder(this).setTitle("Delete “" + fit.name() + "”?")
            .setMessage("This removes the saved look. Your garments and recorded wears stay in your wardrobe.")
            .setNegativeButton("Keep look", null)
            .setPositiveButton("Delete look", (dialog, which) -> {
                closet.fits.remove(fit);
                if (changed()) editors.deleteUnreferenced(fit.photo());
            }).show();
    }

    void logWear(Closet.Fit fit, String event) {
        logWear(fit, event, true);
    }

    private void logWear(Closet.Fit fit, String event, boolean wholeOutfit) {
        LocalDate now = LocalDate.now();
        DatePickerDialog picker = new DatePickerDialog(this, (v,y,m,d) -> {
            String date = LocalDate.of(y,m+1,d).toString();
            String key = Closet.combination(fit.pieces());
            for (Closet.Wear w : closet.history) {
                boolean same = key.isEmpty() ? w.fitId().equals(fit.id()) : key.equals(Closet.combination(w.pieces()));
                if (w.date().equals(date) && same && w.occasion().equalsIgnoreCase(event)
                        && closet.isOutfitWear(w.id()) == wholeOutfit) {
                    toast("That wear is already in your history."); return;
                }
            }
            Closet.Wear wear = new Closet.Wear(UUID.randomUUID().toString(), date, fit.name(),
                fit.id(), new ArrayList<>(fit.pieces()), event);
            int queued = wholeOutfit ? closet.logWear(wear, fit) : closet.logWear(wear);
            if (changed()) {
                if (fit.pieces().isEmpty()) toast("Wear logged. Link individual garments to track laundry for this look.");
                else if (queued == 0) toast("Wear logged. No new pieces added to laundry.");
                else toast("Wear logged. " + queued + (queued == 1 ? " piece" : " pieces") + " added to laundry.");
            }
        }, now.getYear(), now.getMonthValue()-1, now.getDayOfMonth());
        picker.setTitle("When did you wear it?");
        picker.getDatePicker().setMaxDate(System.currentTimeMillis()); picker.show();
    }

    private void laundry() {
        heading("Laundry");
        LinearLayout modes = row();
        addAction(modes, "By outfit", () -> laundryMode(true), byOutfit);
        addAction(modes, "By item", () -> laundryMode(false), !byOutfit);
        body.addView(modes); gap(body, 12);
        if (byOutfit) outfitLaundry(); else itemLaundry();
    }

    private void laundryMode(boolean outfits) {
        byOutfit = outfits; page = 0;
        prefs.edit().putBoolean("laundry.byOutfit", outfits).apply();
        render();
    }

    private void outfitLaundry() {
        List<Closet.LaundryLoad> loads = closet.laundryLoads();
        Set<String> grouped = new HashSet<>();
        for (Closet.LaundryLoad load : loads) grouped.addAll(load.pending());
        int separate = 0;
        for (Closet.Piece p : closet.pieces) {
            if (p.washable() && !p.ready() && !grouped.contains(p.id())) separate++;
        }
        if (loads.isEmpty()) note(body, "No worn outfits are waiting for laundry.");
        if (separate > 0) {
            note(body, separate + (separate == 1 ? " item is" : " items are") + " waiting separately.");
            body.addView(action("View individual laundry", () -> { washing = true; laundryMode(false); }, false));
        }
        for (Closet.LaundryLoad load : slice(loads)) {
            LinearLayout card = card();
            note(card, "Worn " + LocalDate.parse(load.date()).format(dates));
            title(card, load.fit().name());
            lookBoard(card, load.fit());
            note(card, closet.names(load.fit().pieces()));
            int count = load.pending().size();
            note(card, count + (count == 1 ? " piece to wash · " : " pieces to wash · ") + closet.names(load.pending()));
            gap(card, 8);
            card.addView(action("Mark outfit ready", () -> {
                if (closet.markLoadReady(load.wearId()) && changed())
                    toast(count + (count == 1 ? " piece marked washed." : " pieces marked washed."));
            }, true));
        }
        pager(loads.size());
    }

    private void itemLaundry() {
        LinearLayout choice = row();
        addAction(choice, "In laundry", () -> { washing = true; page = 0; render(); }, washing);
        addAction(choice, "Ready to wear", () -> { washing = false; page = 0; render(); }, !washing);
        body.addView(choice); gap(body, 12);
        List<CheckBox> checks = new ArrayList<>();
        List<Closet.Piece> items = new ArrayList<>();
        for (String group : Closet.WASH_CATEGORIES) {
            for (Closet.Piece p : closet.pieces) {
                if (p.washable() && group.equals(p.category()) && p.ready() != washing) items.add(p);
            }
        }
        if (items.isEmpty()) {
            note(body, washing ? "The hamper is empty. Logged wears add shirts, T-shirts, pants and night pants here."
                : "No shirts, T-shirts, pants or night pants are ready to wear.");
            return;
        }
        note(body, washing ? "Select the pieces you’ve washed." : "Select pieces to send to laundry.");
        String group = "";
        for (Closet.Piece p : slice(items)) {
            if (!group.equals(p.category())) {
                group = p.category(); section(group);
            }
            LinearLayout item = row();
            Bitmap bitmap = thumbnail(p.photo());
            if (bitmap != null) {
                ImageView photo = new ImageView(this); photo.setImageBitmap(bitmap);
                photo.setScaleType(ImageView.ScaleType.CENTER_CROP); item.addView(photo, dp(56), dp(56));
            }
            CheckBox cb = new CheckBox(this); cb.setTag(p.id()); cb.setMinHeight(dp(56)); cb.setTextColor(INK);
            cb.setText(p.name() + " · " + p.color()); item.addView(cb, weight());
            item.setOnClickListener(v -> cb.toggle());
            checks.add(cb); body.addView(item); gap(body, 4);
        }
        body.addView(action(washing ? "Mark washed & ready" : "Send to laundry", () -> {
            boolean any = false;
            for (CheckBox cb : checks) if (cb.isChecked()) {
                closet.setReady((String) cb.getTag(), washing);
                any = true;
            }
            if (any) changed(); else toast("Select at least one item.");
        }, true)); pager(items.size());
    }

    private void history() {
        heading("Wear history");
        List<Closet.Wear> list = new ArrayList<>(closet.history); Collections.reverse(list);
        list.sort(Comparator.comparing(Closet.Wear::date).reversed());
        if (list.isEmpty()) note(body, "When you log a wear, the outfit, its pieces and the date appear here.");
        for (Closet.Wear w : slice(list)) {
            LinearLayout card = card();
            note(card, LocalDate.parse(w.date()).format(dates) + (w.occasion().isEmpty() ? "" : " · " + w.occasion()));
            Closet.Fit saved = closet.fit(w.fitId());
            boolean samePieces = saved != null && Closet.combination(saved.pieces()).equals(Closet.combination(w.pieces()));
            if (!w.pieces().isEmpty() || samePieces) {
                lookBoard(card, new Closet.Fit(w.fitId(), w.name(), w.occasion(),
                    samePieces ? saved.photo() : "", w.pieces()));
            }
            title(card, w.name());
            if (!w.pieces().isEmpty()) note(card, closet.names(w.pieces()));
            gap(card, 7); card.addView(action("Remove entry", () ->
                new AlertDialog.Builder(this).setTitle("Remove this wear?").setMessage(w.name() + " · " + w.date())
                    .setNegativeButton("Keep", null).setPositiveButton("Remove", (d,i) -> { closet.removeWear(w); changed(); }).show(), false));
        }
        pager(list.size());
    }

    private String recency(LocalDate last) {
        if (last == null) return "No wear logged yet";
        long days = Closet.age(last, LocalDate.now());
        return (days == 0 ? "Worn today" : days == 1 ? "Worn yesterday" : "Worn " + days + " days ago") + " · " + last.format(dates);
    }

    private <T> List<T> slice(List<T> all) {
        page = Math.max(0, Math.min(page, (all.size()-1) / PER_PAGE));
        return all.subList(page*PER_PAGE, Math.min(all.size(), (page+1)*PER_PAGE));
    }

    private void pager(int size) {
        if (size <= PER_PAGE) return;
        gap(body, 10); LinearLayout actions = row();
        if (page > 0) addAction(actions, "Previous", () -> { page--; render(); }, false);
        if ((page+1)*PER_PAGE < size) addAction(actions, "Next", () -> { page++; render(); }, false);
        body.addView(actions);
    }

    Bitmap thumbnail(String path) {
        if (path == null || path.isEmpty()) return null;
        Bitmap bitmap = thumbs.get(path);
        if (bitmap == null) {
            bitmap = Photos.preview(this, path, 256);
            if (bitmap != null) thumbs.put(path, bitmap);
        }
        return bitmap;
    }

    void imageRow(LinearLayout parent, List<String> photos, int height) {
        LinearLayout strip = row();
        for (String file : photos) {
            Bitmap bitmap = thumbnail(file);
            if (bitmap == null) continue;
            ImageView image = new ImageView(this); image.setImageBitmap(bitmap); image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setContentDescription("Wardrobe photo"); image.setBackground(shape(PAPER, LINE, 7)); image.setClipToOutline(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,dp(height),1);
            lp.setMarginEnd(dp(3)); strip.addView(image,lp);
        }
        if (strip.getChildCount()>0) { parent.addView(strip); gap(parent, 8); }
    }

    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0,-2,1); }
    private void pad(View v,int x,int y) { v.setPadding(dp(x),dp(y),dp(x),dp(y)); }
    private GradientDrawable shape(int color,int border,int radius) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); d.setStroke(dp(1),border); return d;
    }
    private TextView text(String s,int size,int color) {
        TextView v = new TextView(this); v.setText(s); v.setTextColor(color); v.setTextSize(size); return v;
    }
    private void gap(LinearLayout l,int h) { l.addView(new Space(this),1,dp(h)); }
    private void heading(String s) { TextView t = text(s,34,INK); t.setTypeface(Typeface.SERIF); body.addView(t); gap(body,14); }
    private void section(String s) { gap(body,18); title(body,s); gap(body,6); }
    private void title(LinearLayout l,String s) { TextView t = text(s,22,INK); t.setTypeface(Typeface.SERIF); l.addView(t); }
    private void note(LinearLayout l,String s) { TextView t = text(s,15,MUTED); t.setPadding(0,dp(3),0,0); l.addView(t); }
    private LinearLayout card() {
        gap(body,10); LinearLayout l = column(); l.setBackground(shape(CARD, LINE, 14)); pad(l,14,13); body.addView(l); return l;
    }
    private Button action(String s,Runnable task,boolean filled) {
        Button b = new Button(this); b.setText(s); b.setAllCaps(false); b.setTextSize(14); b.setMinWidth(0);
        b.setMinimumWidth(0); b.setMinHeight(dp(44)); b.setMinimumHeight(dp(44));
        b.setTextColor(filled ? CARD : INK); b.setStateListAnimator(null);
        int fill = filled ? ACCENT : PAPER; b.setBackground(new android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(0x22654e41),shape(fill,filled ? fill : LINE,10),null));
        pad(b,11,4); b.setOnClickListener(v -> task.run()); return b;
    }
    private void addAction(LinearLayout row,String label,Runnable task,boolean primary) {
        Button b = action(label,task,primary); LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2,-2);
        lp.setMarginEnd(dp(5)); row.addView(b,lp);
    }
}
