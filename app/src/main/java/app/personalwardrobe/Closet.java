package app.personalwardrobe;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeSet;

final class Closet {
    static final String[] CATEGORIES = {
        "Shirts", "T-shirts", "Pants", "Shorts", "Night pants", "Other tops", "Other bottoms",
        "Shoes", "Jackets", "Hoodies", "Layers", "One-pieces", "Belts", "Watches",
        "Caps & hats", "Eyewear", "Jewelry", "Bags", "Ties", "Pocket squares",
        "Scarves", "Socks", "Cufflinks", "Other accessories"
    };
    static final List<String> WASH_CATEGORIES = Collections.unmodifiableList(
        Arrays.asList("Shirts", "T-shirts", "Pants", "Night pants"));
    static final String[] STYLES = {"Casual", "Smart casual", "Formal", "Sport"};
    static final String[] COLORS = {
        "Unspecified", "Black", "White", "Grey", "Navy", "Blue", "Cream", "Brown",
        "Tan", "Olive", "Green", "Burgundy", "Red", "Pink", "Purple", "Orange",
        "Yellow", "Patterned"
    };

    record Piece(String id, String name, String category, String color, String style, String photo, boolean ready) {
        boolean washable() {
            return WASH_CATEGORIES.contains(category);
        }

        Piece withReady(boolean value) {
            return new Piece(id, name, category, color, style, photo, value);
        }
    }

    record Fit(String id, String name, String occasion, String photo, List<String> pieces) {}
    record Wear(String id, String date, String name, String fitId, List<String> pieces, String occasion) {
        Wear { pieces = Collections.unmodifiableList(new ArrayList<>(pieces)); }
    }
    record LaundryLoad(String wearId, String date, Fit fit, List<String> pending) {}

    // History already supplies the outfit identity, original composition, name, occasion and date.
    private record OutfitWear(String photo, Set<String> outstanding) {}
    private final Map<String, OutfitWear> outfitWears = new HashMap<>();

    final List<Piece> pieces = new ArrayList<>();
    final List<Fit> fits = new ArrayList<>();
    final List<Wear> history = new ArrayList<>();
    private final Map<String, LocalDate> lastWashed = new HashMap<>();
    // Manual hamper entries have no wear IDs. Undoing a wear leaves those entries alone.
    private final Map<String, Set<String>> pendingWears = new HashMap<>();
    String portrait = "";

    static Closet read(String data) throws JSONException {
        Closet closet = new Closet();
        JSONObject root = new JSONObject(data);
        closet.portrait = root.optString("portrait");
        JSONArray pieces = root.getJSONArray("pieces");
        for (int i = 0; i < pieces.length(); i++) {
            JSONObject p = pieces.getJSONObject(i);
            String name = p.getString("name");
            String category = migrateCategory(name, p.getString("category"));
            Piece piece = new Piece(p.getString("id"), name, category, p.getString("color"), p.getString("style"),
                p.optString("photo"), !WASH_CATEGORIES.contains(category) || p.optBoolean("ready", true));
            closet.pieces.add(piece);
            if (piece.washable() && p.has("lastWashed")) {
                closet.lastWashed.put(piece.id, LocalDate.parse(p.getString("lastWashed")));
            }
            if (!piece.ready && p.has("pendingWears")) {
                closet.pendingWears.put(piece.id, new HashSet<>(ids(p.getJSONArray("pendingWears"))));
            }
        }
        JSONArray fits = root.getJSONArray("fits");
        for (int i = 0; i < fits.length(); i++) {
            JSONObject f = fits.getJSONObject(i);
            closet.fits.add(new Fit(f.getString("id"), f.getString("name"), f.optString("occasion"),
                f.optString("photo"), ids(f.getJSONArray("pieces"))));
        }
        JSONArray history = root.getJSONArray("history");
        for (int i = 0; i < history.length(); i++) {
            JSONObject w = history.getJSONObject(i);
            Wear wear = new Wear(w.getString("id"), w.getString("date"), w.getString("name"),
                w.optString("fitId"), ids(w.getJSONArray("pieces")), w.optString("occasion"));
            closet.history.add(wear);
            JSONObject detail = w.optJSONObject("outfitWear");
            if (detail != null) {
                closet.outfitWears.put(wear.id, new OutfitWear(detail.optString("photo"),
                    new LinkedHashSet<>(ids(detail.getJSONArray("pending")))));
            } else if (root.optInt("version", 1) < 3 && (!wear.fitId.isEmpty() || wear.pieces.size() > 1)) {
                // Only existing hamper provenance can establish an outstanding old wear.
                Set<String> pending = new LinkedHashSet<>();
                for (String id : wear.pieces) {
                    Set<String> reasons = closet.pendingWears.get(id);
                    if (reasons != null && reasons.contains(wear.id)) pending.add(id);
                }
                Fit saved = closet.fit(wear.fitId);
                String cover = saved != null && combination(saved.pieces).equals(combination(wear.pieces)) ? saved.photo : "";
                closet.outfitWears.put(wear.id, new OutfitWear(cover, pending));
            }
        }
        return closet;
    }

    JSONObject json() throws JSONException {
        JSONArray garments = new JSONArray();
        for (Piece p : pieces) {
            JSONObject row = new JSONObject().put("id", p.id).put("name", p.name).put("category", p.category)
                .put("color", p.color).put("style", p.style).put("photo", p.photo).put("ready", p.ready);
            if (lastWashed.containsKey(p.id)) row.put("lastWashed", lastWashed.get(p.id).toString());
            if (pendingWears.containsKey(p.id)) row.put("pendingWears", new JSONArray(pendingWears.get(p.id)));
            garments.put(row);
        }
        JSONArray outfits = new JSONArray();
        for (Fit f : fits) {
            outfits.put(new JSONObject().put("id", f.id).put("name", f.name).put("occasion", f.occasion)
                .put("photo", f.photo).put("pieces", new JSONArray(f.pieces)));
        }
        JSONArray wears = new JSONArray();
        for (Wear w : history) {
            JSONObject row = new JSONObject().put("id", w.id).put("date", w.date).put("name", w.name)
                .put("fitId", w.fitId).put("pieces", new JSONArray(w.pieces)).put("occasion", w.occasion);
            OutfitWear detail = outfitWears.get(w.id);
            if (detail != null) row.put("outfitWear", new JSONObject().put("photo", detail.photo)
                .put("pending", new JSONArray(detail.outstanding)));
            wears.put(row);
        }
        return new JSONObject().put("version", 3).put("portrait", portrait).put("pieces", garments)
            .put("fits", outfits).put("history", wears);
    }

    private static List<String> ids(JSONArray json) throws JSONException {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < json.length(); i++) ids.add(json.getString(i));
        return Collections.unmodifiableList(ids);
    }

    Piece piece(String id) {
        for (Piece p : pieces) if (p.id.equals(id)) return p;
        return null;
    }

    private static String migrateCategory(String name, String category) {
        if (!"Tops".equals(category) && !"Bottoms".equals(category)) return category;
        String label = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ");
        if ("Tops".equals(category)) {
            if (label.matches(".*\\b(t ?shirts?|tees?|polos?)\\b.*")) return "T-shirts";
            if (label.matches(".*\\b(shirts?|oxfords?|button (ups?|downs?))\\b.*")) return "Shirts";
            return "Other tops";
        }
        if (label.matches(".*\\bshorts?\\b.*")) return "Shorts";
        if (label.matches(".*\\b(p[ay]jamas?|pjs?|night|sleep|lounge)\\b.*")) return "Night pants";
        if (label.matches(".*\\b(pants?|trousers?|jeans?|chinos?|slacks?|khakis?|joggers?)\\b.*")) return "Pants";
        return "Other bottoms";
    }

    void putPiece(Piece value) {
        if (!value.washable()) {
            pendingWears.remove(value.id);
            lastWashed.remove(value.id);
            value = value.withReady(true);
        }
        Piece old = piece(value.id);
        if (value.ready && old != null && !old.ready) {
            pendingWears.remove(value.id);
            for (OutfitWear wear : outfitWears.values()) wear.outstanding.remove(value.id);
        }
        if (old == null) pieces.add(value);
        else pieces.set(pieces.indexOf(old), value);
    }

    void setReady(String id, boolean ready) {
        Piece p = piece(id);
        if (p == null || !p.washable() || p.ready == ready) return;
        if (ready) lastWashed.put(id, LocalDate.now());
        pendingWears.remove(id);
        putPiece(p.withReady(ready));
    }

    int logWear(Wear wear) { return logWear(wear, null); }

    int logWear(Wear wear, Fit wholeFit) {
        for (Wear w : history) if (w.id.equals(wear.id)) return 0;
        LocalDate date = LocalDate.parse(wear.date);
        LocalDate today = LocalDate.now();
        if (date.isAfter(today)) throw new IllegalArgumentException("Wear date is in the future");
        history.add(wear);
        OutfitWear group = null;
        if (wholeFit != null) {
            group = new OutfitWear(wholeFit.photo, new LinkedHashSet<>());
            outfitWears.put(wear.id, group);
        }
        int moved = 0;
        for (String id : wear.pieces) {
            Piece p = piece(id);
            if (p == null || !p.washable()) continue;
            LocalDate wash = lastWashed.get(id);
            if (wash != null && !date.isAfter(wash) && !date.equals(today)) continue;
            if (p.ready) {
                pendingWears.put(id, new HashSet<>());
                putPiece(p.withReady(false));
                moved++;
            }
            Set<String> pending = pendingWears.get(id);
            if (pending != null) pending.add(wear.id);
            if (group != null) group.outstanding.add(id);
        }
        return moved;
    }

    boolean isOutfitWear(String wearId) { return outfitWears.containsKey(wearId); }

    List<LaundryLoad> laundryLoads() {
        List<LaundryLoad> loads = new ArrayList<>();
        for (int i = history.size() - 1; i >= 0; i--) {
            Wear wear = history.get(i);
            OutfitWear detail = outfitWears.get(wear.id);
            if (detail == null || detail.outstanding.isEmpty()) continue;
            List<String> pending = pendingMembers(detail);
            if (pending.isEmpty()) continue;
            Fit original = new Fit(wear.fitId, wear.name, wear.occasion, detail.photo, wear.pieces);
            loads.add(new LaundryLoad(wear.id, wear.date, original, Collections.unmodifiableList(pending)));
        }
        loads.sort((first, second) -> second.date.compareTo(first.date));
        return Collections.unmodifiableList(loads);
    }

    private List<String> pendingMembers(OutfitWear detail) {
        List<String> pending = new ArrayList<>();
        for (String id : detail.outstanding) {
            Piece current = piece(id);
            if (current != null && current.washable() && !current.ready) pending.add(id);
        }
        return pending;
    }

    boolean markLoadReady(String wearId) {
        OutfitWear detail = outfitWears.get(wearId);
        if (detail == null) return false;
        // Work from the still-outstanding wash cycle, never the historical list of all outfit pieces.
        List<String> pending = pendingMembers(detail);
        for (String id : pending) setReady(id, true);
        return !pending.isEmpty();
    }

    void removeWear(Wear wear) {
        if (!history.remove(wear)) return;
        outfitWears.remove(wear.id);
        for (String id : wear.pieces) {
            Set<String> pending = pendingWears.get(id);
            if (pending == null || !pending.remove(wear.id) || !pending.isEmpty()) continue;
            pendingWears.remove(id);
            Piece p = piece(id);
            if (p != null) putPiece(p.withReady(true));
        }
    }

    Fit fit(String id) {
        for (Fit f : fits) if (f.id.equals(id)) return f;
        return null;
    }

    boolean canWear(Fit fit) {
        for (String id : fit.pieces) {
            Piece p = piece(id);
            if (p == null || !p.ready) return false;
        }
        return true;
    }

    static String combination(List<String> pieces) {
        return String.join(",", new TreeSet<>(pieces));
    }

    LocalDate lastPiece(String id) {
        LocalDate last = null;
        for (Wear w : history) {
            if (w.pieces.contains(id)) last = newer(last, LocalDate.parse(w.date));
        }
        return last;
    }

    LocalDate lastFit(String fitId, List<String> pieceIds) {
        LocalDate last = null;
        String key = combination(pieceIds);
        for (Wear w : history) {
            boolean sameFit = (!fitId.isEmpty() && fitId.equals(w.fitId))
                    || (!key.isEmpty() && key.equals(combination(w.pieces)));
            if (sameFit) last = newer(last, LocalDate.parse(w.date));
        }
        return last;
    }

    private static LocalDate newer(LocalDate previous, LocalDate candidate) {
        return previous == null || candidate.isAfter(previous) ? candidate : previous;
    }

    String names(List<String> ids) {
        List<String> names = new ArrayList<>();
        for (String id : ids) {
            Piece p = piece(id);
            if (p != null) names.add(p.name);
        }
        return String.join(" · ", names);
    }

    static long age(LocalDate last, LocalDate today) {
        return last == null ? 365 : Math.max(0, ChronoUnit.DAYS.between(last, today));
    }
}
