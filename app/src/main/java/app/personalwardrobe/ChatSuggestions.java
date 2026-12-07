package app.personalwardrobe;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DialogFragment;
import android.app.Fragment;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.content.DialogInterface;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;




import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

import java.util.Locale;
import java.util.Set;

/** A saved fragment restores a reply preview or unfinished paste after rotation. */
public final class ChatSuggestions extends DialogFragment {
    private static final String TAG = "chatgpt-suggestions";
    private static final String LIST = "list", PASTE = "paste", REVIEW = "review";
    private static final String PREFS = "chatgpt_suggestions";
    private String mode, occasion, reply, warning;
    private LinearLayout body;
    private EditText pasted, contextField;

    public ChatSuggestions() {}

    static void show(WardrobeActivity a, Closet closet, String occasion) {
        open(a, occasion, null);
    }

    static void receive(WardrobeActivity a, Closet closet, String text) {
        ChatPhotoShare.close(a);
        open(a, "", text == null ? "" : text);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static void remember(Activity a, String request, String occasion) {
        String label = cleanOccasion(occasion);
        if (label.isEmpty()) label = "Today";
        prefs(a).edit().putString("request." + request, label).putString("latest", label).apply();
    }

    private static String cleanOccasion(String value) {
        String label = value == null ? "" : value.trim().replaceAll("\\s+", " ");
        return label.length() <= 200 ? label : label.substring(0, 200);
    }

    private static String group(String label) {
        return "looks." + cleanOccasion(label).toLowerCase(Locale.ROOT);
    }

    private static void open(WardrobeActivity a, String occasion, String reply) {
        if (a.isFinishing() || a.isDestroyed()) return;
        Fragment old = a.getFragmentManager().findFragmentByTag(TAG);
        if (old instanceof DialogFragment) ((DialogFragment) old).dismissAllowingStateLoss();
        ChatSuggestions next = new ChatSuggestions();
        Bundle data = new Bundle();
        String label = cleanOccasion(occasion);
        data.putString("occasion", label.isEmpty() ? prefs(a).getString("latest", "Today") : label);
        if (reply == null && prefs(a).contains("pendingReply")) {
            reply = prefs(a).getString("pendingReply", "");
            data.putString("occasion", prefs(a).getString("pendingOccasion", data.getString("occasion")));
        }
        boolean tooLong = reply != null && reply.length() > ChatLooks.MAX_REPLY;
        if (reply != null && !tooLong) {
            prefs(a).edit().putString("pendingReply", reply)
                .putString("pendingOccasion", data.getString("occasion")).apply();
        }
        data.putString("mode", reply == null ? LIST : tooLong ? PASTE : REVIEW);
        data.putString("reply", reply == null || tooLong ? "" : reply);
        data.putString("warning", tooLong ? "This reply is too long. Paste just the outfit JSON." : "");
        next.setArguments(data);
        a.getFragmentManager().beginTransaction().add(next, TAG).commitAllowingStateLoss();
    }

    @Override public Dialog onCreateDialog(Bundle state) {
        Bundle source = state == null ? getArguments() : state;
        mode = source.getString("mode", LIST);
        occasion = source.getString("occasion", "Today");
        reply = source.getString("reply", "");
        warning = source.getString("warning", "");
        ScrollView scroll = new ScrollView(host());
        body = new LinearLayout(host());
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = host().dp(20);
        body.setPadding(pad, pad / 2, pad, pad);
        body.setFocusableInTouchMode(true);
        scroll.addView(body);
        render();
        return new AlertDialog.Builder(host()).setTitle("Suggestions from ChatGPT")
            .setView(scroll).setNegativeButton("Close", (d, w) -> clearPending()).create();
    }

    @Override public void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("mode", mode);
        out.putString("occasion", contextField == null ? occasion : contextField.getText().toString());
        out.putString("reply", pasted == null ? reply : pasted.getText().toString());
        out.putString("warning", warning);
    }

    @Override public void onCancel(DialogInterface dialog) {
        clearPending();
        super.onCancel(dialog);
    }

    private void clearPending() {
        prefs(host()).edit().remove("pendingReply").remove("pendingOccasion").apply();
    }

    private WardrobeActivity host() { return (WardrobeActivity) getActivity(); }

    private void render() {
        pasted = null;
        contextField = null;
        body.removeAllViews();
        if (REVIEW.equals(mode)) {
            try {
                review(ChatLooks.parse(reply, host().closet, occasion,
                    id -> prefs(host()).getString("request." + id, null)));
                return;
            } catch (JSONException malformed) {
                mode = PASTE;
                warning = "Copy the JSON text from ChatGPT’s answer, then paste it below. A shared chat link contains no outfit details.";
            }
        }
        if (PASTE.equals(mode)) paste(); else list();
    }

    private void list() {
        line("Occasion", false);
        contextField = field(occasion, false, 200);
        button("Show suggestions for this occasion", () -> {
            if (!readOccasion()) return;
            render();
        });
        button("Ask ChatGPT", () -> {
            if (!readOccasion()) return;
            render();
            ChatStylist.show(host(), host().closet, occasion);
        });
        button("Paste a ChatGPT reply", () -> {
            if (!readOccasion()) return;
            mode = PASTE; reply = ""; warning = ""; render();
        });
        line(occasion, true);
        WearRotation rotation = Stylist.rotation(host().closet, occasion);
        List<ChatLooks.Look> visible = new ArrayList<>();
        try {
            JSONArray rows = readGroup(occasion);
            for (int i = 0; i < rows.length(); i++) {
                ChatLooks.Look look = ChatLooks.resolve(rows.optJSONObject(i), host().closet, occasion, rotation);
                if (look != null) visible.add(look);
            }
            visible.sort(Comparator.comparingInt(look -> rotation.order(look.fit())));
            for (ChatLooks.Look look : visible) {
                describe(look);
                if (look.fit().id().isEmpty()) button("Save outfit", () -> {
                    Closet.Fit live = currentFit(look);
                    if (live == null) { render(); return; }
                    dismiss(); host().saveLook(live);
                });
                button("Log wear", () -> {
                    Closet.Fit live = currentFit(look);
                    if (live == null) { render(); return; }
                    dismiss(); host().logWear(live, occasion);
                });
            }
            if (visible.isEmpty()) line(rows.length() == 0
                ? "Accepted ChatGPT suggestions for this occasion will appear here."
                : "These looks are waiting for clean pieces or their next turn. You can ask ChatGPT for another combination.", false);
        } catch (JSONException error) {
            line("The saved suggestions could not be read.", false);
        }
        body.requestFocus();
    }

    private boolean readOccasion() {
        String label = cleanOccasion(contextField.getText().toString());
        if (label.isEmpty()) { contextField.setError("Enter an occasion"); return false; }
        occasion = label;
        return true;
    }

    private void paste() {
        line(warning.isEmpty() ? "Paste the reply text or its JSON code block." : warning, false);
        pasted = field(reply, true, ChatLooks.MAX_REPLY);
        pasted.setHint("ChatGPT reply");
        pasted.setMinLines(3);
        pasted.setMaxLines(7);
        button("Review looks", () -> {
            reply = pasted.getText().toString();
            prefs(host()).edit().putString("pendingReply", reply).putString("pendingOccasion", occasion).apply();
            mode = REVIEW; warning = ""; render();
        });
        button("Back to suggestions", this::back);
    }

    private void review(ChatLooks.Review result) {
        String requested = result.request().isEmpty() ? null :
            prefs(host()).getString("request." + result.request(), null);
        if (requested != null) {
            occasion = requested;
            line("For " + occasion, true);
        } else {
            line("Choose the occasion for this reply", true);
            contextField = field(occasion, false, 200);
            button("Check looks for this occasion", () -> { if (readOccasion()) render(); });
        }
        for (ChatLooks.Look look : result.looks()) describe(look);
        if (result.skipped() > 0) {
            line("Skipped " + result.skipped() + (result.skipped() == 1 ? " entry" : " entries")
                + ". Some items are unavailable, duplicated or invalid, or a look was worn too recently.", false);
        }
        if (result.looks().isEmpty()) {
            line("No looks are ready for this occasion’s rotation. You can ask ChatGPT for another combination.", false);
        } else {
            button("Accept " + result.looks().size() + (result.looks().size() == 1 ? " look" : " looks"), () -> {
                String reviewed = occasion;
                if (contextField != null && !readOccasion()) return;
                if (!occasion.equals(reviewed)) { render(); return; }
                accept();
            });
        }
        button("Edit reply", () -> { mode = PASTE; warning = ""; render(); });
        button("Back to suggestions", this::back);
        body.requestFocus();
    }

    private void accept() {
        try {
            ChatLooks.Review fresh = ChatLooks.parse(reply, host().closet, occasion);
            JSONArray rows = readGroup(occasion);
            WearRotation rotation = Stylist.rotation(host().closet, occasion);
            Set<String> keys = new HashSet<>();
            for (int i = 0; i < rows.length(); i++) {
                ChatLooks.Look look = ChatLooks.resolve(rows.optJSONObject(i), host().closet, occasion, rotation);
                if (look != null) keys.add(look.key());
            }
            int added = 0;
            for (ChatLooks.Look look : fresh.looks()) {
                if (keys.add(look.key())) { rows.put(look.json()); added++; }
            }
            boolean saved = prefs(host()).edit().putString(group(occasion), rows.toString())
                .putString("latest", occasion).commit();
            if (!saved) { host().toast("Could not save these looks. Please try again."); return; }
            host().toast(added > 0 ? "Suggestions saved for " + occasion : "No new ready looks to add");
            back();
        } catch (JSONException error) {
            host().toast("Could not read these suggestions. Review the reply and try again.");
        }
    }

    private JSONArray readGroup(String label) throws JSONException {
        return new JSONArray(prefs(host()).getString(group(label), "[]"));
    }

    private void back() { clearPending(); mode = LIST; warning = ""; reply = ""; render(); }

    private Closet.Fit currentFit(ChatLooks.Look look) {
        Closet.Fit fit = look.fit().id().isEmpty() ? look.fit() : host().closet.fit(look.fit().id());
        return fit != null && host().closet.canWear(fit) && Stylist.rotation(host().closet, occasion).eligible(fit) ? fit : null;
    }

    private void describe(ChatLooks.Look look) {
        Closet.Fit fit = look.fit();
        line(fit.name(), true);
        host().lookBoard(body, fit);
        String pieces = host().closet.names(fit.pieces());
        line(pieces.isEmpty() ? "Saved complete outfit" : pieces, false);
        if (!look.note().isEmpty()) line(look.note(), false);
    }

    private void line(String value, boolean heading) {
        TextView text = new TextView(host());
        text.setText(value);
        text.setTextSize(heading ? 19 : 15);
        text.setPadding(0, host().dp(heading ? 12 : 5), 0, host().dp(4));
        if (heading) text.setTypeface(Typeface.SERIF, Typeface.BOLD);
        body.addView(text);
    }

    private EditText field(String value, boolean multi, int max) {
        EditText field = new EditText(host());
        field.setSingleLine(!multi);
        field.setInputType(InputType.TYPE_CLASS_TEXT | (multi ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        field.setFilters(new InputFilter[]{ new InputFilter.LengthFilter(max) });
        field.setText(value);
        field.setContentDescription(multi ? "ChatGPT reply" : "Occasion");
        body.addView(field);
        return field;
    }

    private void button(String name, Runnable action) {
        Button button = new Button(host());
        button.setText(name);
        button.setAllCaps(false);
        button.setOnClickListener(v -> action.run());
        body.addView(button);
    }
}
