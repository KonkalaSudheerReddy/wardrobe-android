package app.personalwardrobe;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** Validates untrusted, user-shared stylist replies against the current wardrobe. */
final class ChatLooks {
    static final int MAX_REPLY = 65536;

    record Look(Closet.Fit fit, String note) {
        String key() {
            return fit.pieces().isEmpty() ? "outfit:" + fit.id() : "pieces:" + Closet.combination(fit.pieces());
        }
        JSONObject json() throws JSONException {
            JSONObject result = new JSONObject().put("name", fit.name()).put("note", note);
            if (fit.id().isEmpty()) result.put("pieces", new JSONArray(fit.pieces()));
            else result.put("outfit", fit.id());
            return result;
        }
    }

    record Review(String request, List<Look> looks, int skipped) {}

    static Review parse(String reply, Closet closet, String occasion) throws JSONException {
        return parse(reply, closet, occasion, id -> null);
    }

    static Review parse(String reply, Closet closet, String occasion, Function<String, String> requestOccasion) throws JSONException {
        if (reply == null || reply.length() > MAX_REPLY) throw new JSONException("Reply too long");
        int start = reply.indexOf('{');
        int end = reply.lastIndexOf('}');
        if (start < 0 || end < start) throw new JSONException("Missing JSON object");
        String json = reply.substring(start, end + 1);
        // Bound nested structures before the platform JSON parser recurses.
        checkDepth(json);
        JSONObject document = new JSONObject(json);
        JSONArray rows = document.getJSONArray("looks");
        if (rows.length() == 0 || rows.length() > 24) throw new JSONException("Expected 1 to 24 looks");
        String request = string(document, "request", 80);
        String recorded = request.isEmpty() ? null : requestOccasion.apply(request);
        if (recorded != null) occasion = recorded;
        WearRotation rotation = Stylist.rotation(closet, occasion);
        Set<String> seen = new HashSet<>();
        List<Look> valid = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            Look look = resolve(rows.optJSONObject(i), closet, occasion, rotation);
            if (look != null && seen.add(look.key())) valid.add(look);
        }
        return new Review(request, valid, rows.length() - valid.size());
    }

    static Look resolve(JSONObject row, Closet closet, String occasion) {
        return resolve(row, closet, occasion, Stylist.rotation(closet, occasion));
    }

    static Look resolve(JSONObject row, Closet closet, String occasion, WearRotation rotation) {
        if (row == null || row.has("pieces") == row.has("outfit")) return null;
        String note = string(row, "note", 320);
        if (row.has("outfit")) {
            Closet.Fit saved = closet.fit(string(row, "outfit", 100));
            return saved != null && closet.canWear(saved) && rotation.eligible(saved) ? new Look(saved, note) : null;
        }
        JSONArray pieces = row.optJSONArray("pieces");
        String name = string(row, "name", 100);
        if (pieces == null || pieces.length() == 0 || pieces.length() > 50 || name.isEmpty()) return null;
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < pieces.length(); i++) {
            Object value = pieces.opt(i);
            if (!(value instanceof String)) return null;
            String id = (String) value;
            Closet.Piece p = closet.piece(id);
            if (p == null || !p.ready() || ids.contains(id)) return null;
            ids.add(id);
        }
        Closet.Fit fit = new Closet.Fit("", name, occasion, "", ids);
        return rotation.eligible(fit) ? new Look(fit, note) : null;
    }

    private static String string(JSONObject row, String key, int max) {
        Object value = row.opt(key);
        if (!(value instanceof String)) return "";
        String text = ((String) value).trim();
        return text.length() > max ? text.substring(0, max) : text;
    }

    private static void checkDepth(String json) throws JSONException {
        int depth = 0;
        char quote = 0;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (quote != 0) {
                if (c == '\\') i++;
                else if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') quote = c;
            else if (c == '{' || c == '[') {
                if (++depth > 12) throw new JSONException("Too many nested objects");
            } else if (c == '}' || c == ']') {
                if (--depth < 0) throw new JSONException("Unbalanced brackets");
            } else if (c == '/' || c == '#' || c == ';') {
                // Android's lenient parser accepts comments and alternate separators.
                throw new JSONException("Expected standard JSON");
            }
        }
        if (depth != 0 || quote != 0) throw new JSONException("Unbalanced brackets");
    }

    private ChatLooks() {}
}
