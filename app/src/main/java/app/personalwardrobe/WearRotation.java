package app.personalwardrobe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** One occasion's rotation, computed from wear history without changing the wardrobe. */
final class WearRotation {
    private static final int MAX_OTHERS = 8;
    private final Map<String, String> savedIds = new HashMap<>();
    private final Map<String, String> savedNames = new HashMap<>();
    private final Map<String, String> occasionById = new HashMap<>();
    private final Map<String, String> occasionByKey = new HashMap<>();
    private final Map<String, String> historicalCompositions = new HashMap<>();
    private final Set<String> presentCompositions = new HashSet<>();
    private final Set<String> pool = new HashSet<>();
    private final Map<String, Integer> last = new HashMap<>();
    private final Map<String, Integer> since = new HashMap<>();
    private final Map<String, Closet.Fit> latestFits = new LinkedHashMap<>();
    private final Map<String, Closet.Fit> representatives = new HashMap<>();
    private final boolean savedPool;

    static WearRotation forOccasion(Closet closet, String occasion, Collection<Closet.Fit> fallbackPool) {
        return new WearRotation(closet, occasionKey(occasion), fallbackPool);
    }

    private WearRotation(Closet closet, String bucket, Collection<Closet.Fit> fallbackPool) {
        for (Closet.Fit f : closet.fits) {
            String key = rawKey(f.id(), f.pieces(), f.name());
            String tag = occasionKey(f.occasion());
            if (!f.id().isEmpty()) {
                savedIds.put(f.id(), key);
                occasionById.put(f.id(), tag);
            }
            if (!f.pieces().isEmpty()) presentCompositions.add(key);
            unique(savedNames, normalize(f.name()), key);
            if (!tag.isEmpty()) unique(occasionByKey, key, tag);
            representatives.putIfAbsent(key, f);
            if (tag.equals(bucket)) pool.add(key);
        }
        savedPool = !pool.isEmpty();
        // A saved ID remains a reliable reference if the user later renames or edits the outfit.
        // Reconnect only unambiguous old compositions that no longer represent a current saved fit.
        for (Closet.Wear w : closet.history) {
            if (!closet.isOutfitWear(w.id())) continue;
            String saved = savedIds.get(w.fitId());
            if (saved == null) continue;
            unique(savedNames, normalize(w.name()), saved);
            if (w.pieces().isEmpty()) continue;
            String old = rawKey("", w.pieces(), w.name());
            if (!presentCompositions.contains(old)) unique(historicalCompositions, old, saved);
        }
        if (!savedPool && fallbackPool != null) {
            for (Closet.Fit fit : fallbackPool) {
                String key = key(fit);
                pool.add(key); representatives.putIfAbsent(key, fit);
            }
        }

        List<Closet.Wear> relevant = new ArrayList<>();
        for (Closet.Wear w : closet.history) {
            if (!closet.isOutfitWear(w.id())) continue;
            String tag = occasionKey(w.occasion());
            if (tag.isEmpty()) {
                tag = occasionById.getOrDefault(w.fitId(), "");
                if (tag.isEmpty()) tag = occasionByKey.getOrDefault(key(w.fitId(), w.pieces(), w.name()), "");
            }
            if (bucket.equals(tag)) relevant.add(w);
        }
        // Stable sort keeps insertion order for multiple logged wears on one calendar day.
        relevant.sort(Comparator.comparing(Closet.Wear::date));
        Map<String, Integer> recency = new LinkedHashMap<>();
        for (int i = 0; i < relevant.size(); i++) {
            Closet.Wear w = relevant.get(i);
            String key = key(w.fitId(), w.pieces(), w.name());
            last.put(key, i);
            recency.remove(key); recency.put(key, i);
            latestFits.put(key, new Closet.Fit(w.fitId(), w.name(), w.occasion(), "", w.pieces()));
        }
        int newer = recency.size();
        for (String key : recency.keySet()) since.put(key, --newer);
    }

    boolean hasSavedPool() { return savedPool; }

    boolean inPool(Closet.Fit fit) { return pool.contains(key(fit)); }

    boolean eligible(Closet.Fit fit) { return remaining(fit) == 0; }

    int remaining(Closet.Fit fit) { return remaining(key(fit)); }

    private int remaining(String key) {
        Integer distinct = since.get(key);
        if (distinct == null) return 0;
        int otherChoices = pool.size() - (pool.contains(key) ? 1 : 0);
        return Math.max(0, Math.min(MAX_OTHERS, otherChoices) - distinct);
    }

    /** Ascending gives never-worn first, then the least recently worn outfit for the occasion. */
    int order(Closet.Fit fit) { return last.getOrDefault(key(fit), -1); }

    List<Closet.Fit> heldLooks() {
        Map<String, Closet.Fit> held = new LinkedHashMap<>();
        for (Map.Entry<String, Closet.Fit> e : latestFits.entrySet()) {
            if (remaining(e.getKey()) == 0) continue;
            Closet.Fit current = representatives.get(e.getKey());
            if (current != null) held.put(rawKey(current.id(), current.pieces(), current.name()), current);
            Closet.Fit past = e.getValue();
            held.putIfAbsent(rawKey(past.id(), past.pieces(), past.name()), past);
        }
        return new ArrayList<>(held.values());
    }

    private String key(Closet.Fit fit) { return key(fit.id(), fit.pieces(), fit.name()); }

    private String key(String id, List<String> pieces, String name) {
        String saved = savedIds.get(id);
        if (saved != null) return saved;
        String raw = rawKey(id, pieces, name);
        if (!pieces.isEmpty()) {
            String linked = historicalCompositions.get(raw);
            return linked == null || linked.isEmpty() ? raw : linked;
        }
        if (id.isEmpty()) {
            String named = savedNames.get(normalize(name));
            if (named != null && !named.isEmpty()) return named;
        }
        return raw;
    }

    private static String rawKey(String id, List<String> pieces, String name) {
        // Length-prefix arbitrary IDs so a comma or another delimiter cannot collide with a set of IDs.
        if (!pieces.isEmpty()) {
            StringBuilder out = new StringBuilder("pieces/");
            for (String piece : new TreeSet<>(pieces)) out.append(piece.length()).append('/').append(piece);
            return out.toString();
        }
        return id.isEmpty() ? "name/" + normalize(name) : "id/" + id;
    }

    private static void unique(Map<String,String> index, String label, String value) {
        if (label.isEmpty()) return;
        String previous = index.putIfAbsent(label, value);
        if (previous != null && !previous.equals(value)) index.put(label, "");
    }

    private static String normalize(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    static String occasionKey(String occasion) {
        String normalized = normalize(occasion);
        if (normalized.isEmpty()) return "";
        Set<String> words = new HashSet<>(Arrays.asList(normalized.split(" ")));
        if (contains(words, "gym", "workout", "training", "running", "fitness") || (" " + normalized + " ").contains(" work out ")) return "gym";
        if (contains(words, "bedtime", "nightwear", "sleep", "sleepover", "sleepwear")) return "bedtime";
        if (words.contains("wedding")) return "wedding";
        if (words.contains("date")) return "date";
        if (contains(words, "office", "work", "business", "meeting")) return "work";
        if (words.contains("picnic")) return "picnic";
        if (words.contains("weekend")) return "weekend";
        return normalized;
    }

    private static boolean contains(Set<String> words, String... choices) {
        for (String value : choices) if (words.contains(value)) return true;
        return false;
    }
}