package app.personalwardrobe;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class Stylist {
    private static final class Candidate {
        final Closet.Fit fit;
        final double score;
        final Set<String> base;

        Candidate(Closet.Fit fit, double score, List<String> base) {
            this.fit = fit;
            this.score = score;
            this.base = new HashSet<>(base);
        }

        String key() {
            return fit.pieces().isEmpty() ? "photo/" + fit.id() : Closet.combination(fit.pieces());
        }
    }

    private final Closet closet;
    private final String occasion;
    private final String query;
    private final int style;
    private final boolean nightwear, sunny, cool, includeLaundry;
    private final LocalDate today = LocalDate.now();
    private final Map<String, List<Closet.Piece>> groups = new HashMap<>();
    private final Map<String, Double> scores = new HashMap<>();

    record Suggestions(List<Closet.Fit> looks, int nextInRotation, boolean hasLaundry) {
        String emptyMessage() {
            if (nextInRotation > 0) {
                String count = nextInRotation == 1 ? "one more distinct outfit" : nextInRotation + " more distinct outfits";
                return "The ready looks for this occasion are still in rotation. Log " + count
                    + " for this occasion before the next repeat." + (hasLaundry ? " Washing pieces may make another look available." : "");
            }
            return hasLaundry ? "Some pieces are in Laundry. Mark them washed or add another ready outfit."
                : "Add a ready top and bottoms, a one-piece, or a complete look for this occasion.";
        }
    }

    private record Pool(List<Candidate> assembled, List<Candidate> saved) {
        List<Closet.Fit> fits() {
            List<Closet.Fit> fits = new ArrayList<>(assembled.size() + saved.size());
            for (Candidate c : assembled) fits.add(c.fit);
            for (Candidate c : saved) fits.add(c.fit);
            return fits;
        }
    }

    static List<Closet.Fit> suggest(Closet closet, String occasion) {
        return suggestions(closet, occasion).looks();
    }

    static Suggestions suggestions(Closet closet, String occasion) {
        Stylist stylist = new Stylist(closet, occasion, false);
        Pool ready = stylist.pool();
        boolean dirty = closet.pieces.stream().anyMatch(p -> !p.ready());
        WearRotation rotation = rotation(closet, occasion, dirty ? null : ready);
        return stylist.choices(ready, rotation, dirty);
    }

    static WearRotation rotation(Closet closet, String occasion) {
        return rotation(closet, occasion, null);
    }

    private static WearRotation rotation(Closet closet, String occasion, Pool complete) {
        WearRotation saved = WearRotation.forOccasion(closet, occasion, Collections.emptyList());
        if (saved.hasSavedPool()) return saved;
        // Laundry changes today's choices, not the size of this occasion's rotation.
        Pool pool = complete == null ? new Stylist(closet, occasion, true).pool() : complete;
        return WearRotation.forOccasion(closet, occasion, pool.fits());
    }

    private Stylist(Closet closet, String occasion, boolean includeLaundry) {
        this.includeLaundry = includeLaundry;
        this.closet = closet;
        this.occasion = occasion.trim();
        this.query = words(occasion);
        this.style = dressCode(query);
        this.nightwear = isNightwearOccasion(occasion);
        this.sunny = has(query, "sun", "sunny", "summer", "beach", "picnic", "sunglasses");
        this.cool = has(query, "cool", "chilly", "cold", "winter", "hoodie", "sweatshirt");
        for (Closet.Piece p : closet.pieces) {
            if ((!includeLaundry && !p.ready()) || (!nightwear && "Night pants".equals(p.category()))) continue;
            scores.put(p.id(), pieceScore(p));
            groups.computeIfAbsent(OutfitSlots.slot(p), ignored -> new ArrayList<>()).add(p);
        }
        for (List<Closet.Piece> choices : groups.values()) {
            choices.sort(Comparator.comparingDouble((Closet.Piece p) -> scores.get(p.id())).reversed());
        }
    }

    private static String words(String text) {
        return " " + text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim() + " ";
    }

    private static boolean has(String value, String... phrases) {
        for (String phrase : phrases) if (value.contains(" " + phrase + " ")) return true;
        return false;
    }

    static boolean isNightwearOccasion(String occasion) {
        return has(words(occasion), "sleep", "sleeping", "bed", "bedtime", "sleepwear", "nightwear",
            "sleepover", "pajamas", "pyjamas", "pajama party", "pyjama party");
    }

    static boolean available(Closet.Piece piece, boolean nightwear) {
        return piece != null && piece.ready() && (nightwear || !piece.category().equals("Night pants"));
    }

    static boolean available(Closet closet, Closet.Fit outfit, boolean nightwear) {
        if (!closet.canWear(outfit)) return false;
        boolean sleepLook = isNightwearOccasion(outfit.occasion() + " " + outfit.name());
        for (String id : outfit.pieces()) {
            Closet.Piece p = closet.piece(id);
            if (!available(p, nightwear)) return false;
            if ("Night pants".equals(p.category())) sleepLook = true;
        }
        return !nightwear || sleepLook;
    }

    private static int dressCode(String words) {
        if (has(words, "gym", "training", "run", "running", "workout", "sport", "sports", "hike", "hiking", "football")) return 3;
        if (has(words, "wedding", "formal", "gala", "interview", "funeral", "black tie", "ceremony", "tuxedo")) return 2;
        if (has(words, "date", "dinner", "office", "work", "meeting", "business", "smart", "cocktails", "restaurant")) return 1;
        return 0;
    }

    private double pieceScore(Closet.Piece p) {
        int itemStyle = Arrays.asList(Closet.STYLES).indexOf(p.style());
        double match;
        if (itemStyle == style) match = 6;
        else if (style == 3 || itemStyle == 3) match = -3;
        else match = 5 - 3 * Math.abs(itemStyle - style);
        double age = Math.min(45, Closet.age(closet.lastPiece(p.id()), today)) / 18.0;
        double explicit = has(query, p.color().toLowerCase(Locale.ROOT)) ? 4 : 0;
        double cut = 0;
        if (nightwear && p.category().equals("Night pants")) cut = 14;
        else if (p.category().equals("Shorts")) {
            if (style == 1 || style == 2) cut = -5;
            else if (style == 3 || has(query, "casual", "beach", "picnic", "weekend")) cut = 4;
        } else if (p.category().equals("Pants") && (style == 1 || style == 2)) cut = 3;
        String name = words(p.name());
        if ((nightwear || style == 3) && "T-shirts".equals(p.category())) cut += 8;
        if (sunny && "Eyewear".equals(p.category()) && has(name, "sunglasses", "shades", "sun glasses")) cut += 12;
        if (cool && style == 0 && ("Hoodies".equals(p.category()) ||
                ("Layers".equals(OutfitSlots.slot(p)) && has(name, "hoodie", "hooded", "sweatshirt")))) cut += 8;
        if ("Shoes".equals(p.category())) {
            if (isOpenFootwear(p) && style == 0 && (sunny || has(query, "weekend", "casual"))) cut += 4;
            else if (style == 3 && has(name, "trainers", "sneakers", "running", "athletic", "training")) cut += 8;
        }
        return match + age + explicit + cut;
    }

    private static boolean isOpenFootwear(Closet.Piece p) {
        return has(words(p.name()), "chappal", "chappals", "sandals", "sandal", "flip flops", "flip flop",
            "slides", "sliders", "slippers", "slipper");
    }

    private List<Closet.Piece> footwear() {
        if (nightwear) return Collections.singletonList(null);
        List<Closet.Piece> all = groups.getOrDefault("Shoes", Collections.emptyList());
        List<Closet.Piece> options = new ArrayList<>(all);
        if (style > 0) {
            options.removeIf(Stylist::isOpenFootwear);
            if (options.isEmpty() && style != 3) options.addAll(all);
        }
        return options.isEmpty() ? Collections.singletonList(null) : options.subList(0, Math.min(8, options.size()));
    }

    private List<Closet.Piece> best(String category) {
        List<Closet.Piece> all = groups.getOrDefault(category, Collections.emptyList());
        return all.subList(0, Math.min(all.size(), 8));
    }

    private List<Closet.Piece> ofType(String group, String category) {
        List<Closet.Piece> matches = new ArrayList<>();
        for (Closet.Piece p : groups.getOrDefault(group, Collections.emptyList())) {
            if (p.category().equals(category)) matches.add(p);
            if (matches.size() == 8) break;
        }
        return matches;
    }

    private static boolean neutral(String color) {
        return Arrays.asList("Unspecified", "Black", "White", "Grey", "Navy", "Cream", "Brown", "Tan").contains(color);
    }

    private static double harmony(Closet.Piece first, Closet.Piece second) {
        if (first.color().equals("Patterned") && second.color().equals("Patterned")) return -2;
        if (first.category().equals("Belts") && second.category().equals("Shoes") && first.color().equals(second.color()) && !first.color().equals("Unspecified")) return 3;
        if (neutral(first.color()) || neutral(second.color())) return 1.5;
        return first.color().equals(second.color()) ? 0.5 : 0;
    }

    private Closet.Piece accessory(String category, Closet.Piece anchor) {
        Closet.Piece winner = null;
        double highest = Double.NEGATIVE_INFINITY;
        for (Closet.Piece p : best(category)) {
            double score = scores.get(p.id()) + harmony(p, anchor);
            if (score > highest) {
                highest = score;
                winner = p;
            }
        }
        return winner;
    }

    private Candidate assemble(Closet.Piece top, Closet.Piece bottom, Closet.Piece shoes) {
        List<String> base = new ArrayList<>();
        base.add(top.id());
        double score = scores.get(top.id());
        if (bottom != null) {
            base.add(bottom.id());
            score = (score + scores.get(bottom.id())) / 2 + harmony(top, bottom);
        }
        List<String> ids = new ArrayList<>(base);
        Closet.Piece anchor = bottom == null ? top : bottom;
        if (shoes != null) {
            ids.add(shoes.id());
            score += (scores.get(shoes.id()) + harmony(shoes, anchor)) / 3;
        }
        String name = bottom == null ? top.name() : top.name() + " + " + bottom.name();
        if (nightwear) return new Candidate(new Closet.Fit("", name, occasion, "", ids), score, base);
        if (cool || has(query, "outdoors", "jacket", "layer", "rain") || style == 2) {
            addIfSuitable(ids, "Layers", top);
        }
        String[][] requests = {
            {"Belts", "belt"}, {"Watches", "watch"}, {"Caps & hats", "cap", "hat"},
            {"Eyewear", "glasses", "sunglasses"}, {"Jewelry", "ring", "necklace", "bracelet", "jewelry"},
            {"Bags", "bag", "backpack"}, {"Ties", "tie"}, {"Pocket squares", "pocket square"},
            {"Scarves", "scarf"}, {"Socks", "socks"}, {"Cufflinks", "cufflinks"},
            {"Other accessories", "accessories"}
        };
        for (String[] rule : requests) {
            if (has(query, Arrays.copyOfRange(rule, 1, rule.length))) addIfSuitable(ids, rule[0], anchor);
        }
        if (style == 2) addIfSuitable(ids, "Ties", top);
        if (style == 1 || style == 2) {
            addIfSuitable(ids, "Watches", top);
            if (bottom != null) addIfSuitable(ids, "Belts", shoes == null ? anchor : shoes);
        }
        if (sunny) addIfSuitable(ids, "Eyewear", top);
        return new Candidate(new Closet.Fit("", name, occasion, "", ids), score, base);
    }

    private void addIfSuitable(List<String> ids, String category, Closet.Piece anchor) {
        Closet.Piece p = accessory(category, anchor);
        if (p != null && scores.get(p.id()) >= 0 && !ids.contains(p.id())) ids.add(p.id());
    }

    private Pool pool() {
        List<Candidate> assembled = new ArrayList<>();
        List<Closet.Piece> footwear = footwear();
        List<Closet.Piece> tops = best("Tops"), bottoms = best("Bottoms");
        if (nightwear) {
            List<Closet.Piece> tees = ofType("Tops", "T-shirts");
            if (!tees.isEmpty()) tops = tees;
            bottoms = ofType("Bottoms", "Night pants");
            if (bottoms.isEmpty()) bottoms = ofType("Bottoms", "Shorts");
        }
        for (Closet.Piece shoes : footwear) {
            for (Closet.Piece one : best("One-pieces")) {
                if (!nightwear || isNightwearOccasion(one.name())) assembled.add(assemble(one, null, shoes));
            }
            for (Closet.Piece top : tops) {
                for (Closet.Piece bottom : bottoms) assembled.add(assemble(top, bottom, shoes));
            }
        }

        List<Candidate> saved = new ArrayList<>();
        for (Closet.Fit fit : closet.fits) {
            if (!includeLaundry && !available(closet, fit, nightwear)) continue;
            boolean valid = true, sleepLook = isNightwearOccasion(fit.occasion() + " " + fit.name());
            for (String id : fit.pieces()) {
                if (!scores.containsKey(id)) { valid = false; break; }
                if ("Night pants".equals(closet.piece(id).category())) sleepLook = true;
            }
            if (!valid || (nightwear && !sleepLook)) continue;
            String tags = words(fit.occasion());
            boolean openShoes = false, layer = false, eyewear = false, tailored = false;
            for (String id : fit.pieces()) {
                Closet.Piece p = closet.piece(id);
                if ("Shoes".equals(p.category()) && isOpenFootwear(p)) openShoes = true;
                layer |= "Layers".equals(OutfitSlots.slot(p)); eyewear |= "Eyewear".equals(p.category());
                tailored |= "Formal".equals(p.style()) || "Smart casual".equals(p.style());
            }
            if (style == 3 && !assembled.isEmpty() && tailored && dressCode(tags) != 3) continue;
            if (openShoes && (style == 3 || (style > 0 && footwear.get(0) != null && !isOpenFootwear(footwear.get(0))))) continue;
            if (!assembled.isEmpty() && !nightwear && (tags.trim().isEmpty() || !query.contains(tags))) {
                if (cool && !layer && !best("Layers").isEmpty()) continue;
                if (sunny && !eyewear && !best("Eyewear").isEmpty()) continue;
            }
            double score = 0;
            if (!fit.pieces().isEmpty()) {
                for (String id : fit.pieces()) score += scores.get(id);
                score /= fit.pieces().size();
            }
            if (!tags.trim().isEmpty() && query.contains(tags)) score += 12;
            else if (!tags.trim().isEmpty() && dressCode(tags) == style) score += 4;
            score += Math.min(45, Closet.age(closet.lastFit(fit.id(), fit.pieces()), today)) / 24.0;
            saved.add(new Candidate(fit, score, fit.pieces()));
        }
        return new Pool(assembled, saved);
    }

    private Suggestions choices(Pool ready, WearRotation rotation, boolean dirty) {
        List<Candidate> matched = new ArrayList<>(), otherSaved = new ArrayList<>(), assembled = new ArrayList<>();
        int nextDue = Integer.MAX_VALUE;
        for (Candidate c : ready.saved()) {
            int remaining = rotation.remaining(c.fit);
            if (remaining > 0) { nextDue = Math.min(nextDue, remaining); continue; }
            if (rotation.hasSavedPool() && rotation.inPool(c.fit)) matched.add(c);
            else otherSaved.add(c);
        }
        for (Candidate c : ready.assembled()) {
            int remaining = rotation.remaining(c.fit);
            if (remaining > 0) nextDue = Math.min(nextDue, remaining);
            else assembled.add(c);
        }
        Comparator<Candidate> byWear = Comparator.comparingInt((Candidate c) -> rotation.order(c.fit))
            .thenComparing(Comparator.comparingDouble((Candidate c) -> c.score).reversed());
        matched.sort(byWear);
        otherSaved.sort(byWear);
        final int limit = 5;
        List<Closet.Fit> result = new ArrayList<>(limit);
        Set<String> used = new HashSet<>();
        // Scan the whole sorted saved collection before spending any display slots on alternatives.
        for (Candidate c : matched) {
            if (used.add(c.key())) result.add(c.fit);
            if (result.size() == limit) return new Suggestions(result, 0, dirty);
        }
        List<Candidate> saved = new ArrayList<>();
        for (Candidate c : otherSaved) {
            if (used.add(c.key())) saved.add(c);
            if (saved.size() >= (assembled.isEmpty() ? limit : 2)) break;
        }
        List<Candidate> mixes = new ArrayList<>();
        while (mixes.size() < 3) {
            int oldest = Integer.MAX_VALUE;
            double highest = Double.NEGATIVE_INFINITY;
            Candidate next = null;
            for (Candidate option : assembled) {
                if (used.contains(option.key())) continue;
                int order = rotation.order(option.fit);
                double rank = option.score;
                for (Candidate earlier : mixes) {
                    for (String id : option.base) if (earlier.base.contains(id)) rank -= 2.5;
                }
                if (order < oldest || (order == oldest && rank > highest)) {
                    oldest = order; highest = rank; next = option;
                }
            }
            if (next == null) break;
            used.add(next.key()); mixes.add(next);
        }
        List<Candidate> alternatives = new ArrayList<>();
        if (!mixes.isEmpty() && (saved.isEmpty() || byWear.compare(mixes.get(0), saved.get(0)) < 0))
            alternatives.add(mixes.remove(0));
        if (!saved.isEmpty()) alternatives.add(saved.remove(0));
        alternatives.addAll(mixes); alternatives.addAll(saved);
        for (Candidate c : alternatives) {
            if (result.size() == limit) break;
            result.add(c.fit);
        }
        return new Suggestions(result, nextDue == Integer.MAX_VALUE ? 0 : nextDue, dirty);
    }
}

