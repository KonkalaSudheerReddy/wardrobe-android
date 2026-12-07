package app.personalwardrobe;

import java.util.*;

/** Builds complete looks satisfying the user's selected garment types. */
final class PickThings {
    private static final int SAMPLE = 384;
    private static final int RESULT_LIMIT = 128;
    private static final List<String> TOP_TYPES = Arrays.asList("Shirt", "T-shirt");
    private static final List<String> BOTTOM_TYPES = Arrays.asList("Pants", "Shorts", "Night pants");
    private static final List<String> LAYER_TYPES = Arrays.asList("Jacket", "Hoodie");
    private static final Set<String> NEUTRALS = new HashSet<>(Arrays.asList(
        "Black","White","Grey","Navy","Cream","Brown","Tan","Unspecified"));

    static List<Closet.Fit> options(Closet closet, String occasion, Collection<String> picks) {
        return options(closet, occasion, picks, new Random().nextLong());
    }

    static List<Closet.Fit> options(Closet closet, String occasion, Collection<String> picks, long seed) {
        if (picks == null || picks.isEmpty()) return Collections.emptyList();
        String event = occasion == null ? "" : occasion.trim();
        if (event.isEmpty()) event = picks.contains("Night pants") ? "Bedtime" : "Everyday";
        WearRotation rotation = WearRotation.forOccasion(closet, event, Collections.emptyList());
        if (!rotation.hasSavedPool()) {
            // Requested layers can change the feasible combinations. Laundry and random shuffles
            // must not shrink the rotation. Use a separate, stable population for this selection.
            List<Closet.Fit> feasible = new PickThings(closet, event, picks, 0L, true, null).build();
            rotation = WearRotation.forOccasion(closet, event, feasible);
        }
        return new PickThings(closet, event, picks, seed, false, rotation).build();
    }

    private record Ranked(Closet.Fit fit, double quality, double rank) {}
    private final String occasion, bucket;
    private final Set<String> topTypes, bottomTypes, layerTypes;
    private final boolean sleep, includeLaundry;
    private final Random random;
    private final Closet closet;
    private final WearRotation rotation;
    private final List<Closet.Piece> tops=new ArrayList<>(), bottoms=new ArrayList<>(), layers=new ArrayList<>();
    private final List<Closet.Piece> shoes=new ArrayList<>(), onePieces=new ArrayList<>(), watches=new ArrayList<>(), eyewear=new ArrayList<>();
    private final Map<String,Ranked> options=new LinkedHashMap<>();

    private PickThings(Closet closet, String occasion, Collection<String> picks, long seed,
                       boolean includeLaundry, WearRotation rotation) {
        this.closet=closet; this.occasion=occasion; this.bucket=WearRotation.occasionKey(occasion);
        this.includeLaundry=includeLaundry; this.random=new Random(seed);
        topTypes=selected(picks,TOP_TYPES); bottomTypes=selected(picks,BOTTOM_TYPES); layerTypes=selected(picks,LAYER_TYPES);
        this.sleep=Stylist.isNightwearOccasion(occasion)
            || (bottomTypes.size()==1 && bottomTypes.contains("Night pants"));
        this.rotation=rotation;
    }

    private static Set<String> selected(Collection<String> picks, List<String> allowed) {
        Set<String> result=new HashSet<>(picks); result.retainAll(allowed); return result;
    }

    private static boolean matches(Set<String> selected, String kind) {
        return selected.isEmpty() || selected.contains(kind);
    }

    private static String kind(Closet.Piece p) {
        switch (p.category()) {
            case "Shirts": return "Shirt";
            case "T-shirts": return "T-shirt";
            case "Jackets": return "Jacket";
            case "Hoodies": return "Hoodie";
            case "Layers":
                String name=" "+p.name().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+"," ")+" ";
                if (name.contains(" hoodie ") || name.contains(" hoody ") || name.contains(" hooded sweatshirt ")) return "Hoodie";
                if (name.contains(" jacket ") || name.contains(" blazer ") || name.contains(" coat ") || name.contains(" bomber ")) return "Jacket";
                return "Layers";
            default: return p.category();
        }
    }

    private List<Closet.Fit> build() {
        if (topTypes.isEmpty() && bottomTypes.isEmpty() && layerTypes.isEmpty()) return Collections.emptyList();
        for (Closet.Piece p : closet.pieces) {
            if (!includeLaundry && !p.ready()) continue;
            if (!sleep && p.category().equals("Night pants")) continue;
            String type=kind(p);
            switch (OutfitSlots.slot(p)) {
                case "Tops": if (matches(topTypes,type)) tops.add(p); break;
                case "Bottoms":
                    if (matches(bottomTypes,type) && (!sleep || type.equals("Night pants"))) bottoms.add(p);
                    break;
                case "Layers": if (layerTypes.contains(type)) layers.add(p); break;
                case "Shoes": if (!sleep) shoes.add(p); break;
                case "One-pieces":
                    if (topTypes.isEmpty() && bottomTypes.isEmpty() && (!sleep || Stylist.isNightwearOccasion(p.name()))) onePieces.add(p);
                    break;
                case "Watches": if (!sleep) watches.add(p); break;
                case "Eyewear": if (!sleep) eyewear.add(p); break;
                default: break;
            }
        }
        if (!layerTypes.isEmpty() && layers.isEmpty()) return Collections.emptyList();
        if (layerTypes.isEmpty()) layers.add(null);
        if (shoes.isEmpty()) shoes.add(null);
        // Add compatible saved outfits as exact candidates. Keep their cover/name when a mix duplicates one.
        for (Closet.Fit fit : closet.fits) addSaved(fit);
        combinations(tops,bottoms);
        combinations(onePieces,Collections.singletonList(null));
        if (options.isEmpty()) return Collections.emptyList();
        List<Ranked> sorted=new ArrayList<>(options.values());
        double best=Double.NEGATIVE_INFINITY;
        for(Ranked r:sorted) best=Math.max(best,r.quality());
        sorted.sort(Comparator.comparingDouble(Ranked::rank).reversed());
        List<Closet.Fit> output=new ArrayList<>();
        for(Ranked r:sorted){
            if (r.quality() >= best-4.0) output.add(r.fit());
            if (output.size()==RESULT_LIMIT) break;
        }
        return output;
    }

    private void addSaved(Closet.Fit fit) {
        if (fit.pieces().isEmpty() || (!includeLaundry && !closet.canWear(fit))) return;
        List<Closet.Piece> pieces=new ArrayList<>();
        Set<String> used=new HashSet<>();
        boolean top=false, bottom=false, one=false, layer=layerTypes.isEmpty(), suitableShoes=false;
        for (String id:fit.pieces()) {
            Closet.Piece p=closet.piece(id);
            if (p == null || (!sleep && p.category().equals("Night pants"))) return;
            String slot=OutfitSlots.slot(p), type=kind(p);
            if (!used.add(slot)) return;
            switch(slot) {
                case "Tops": if (!matches(topTypes,type)) return; top=true; break;
                case "Bottoms": if (!matches(bottomTypes,type) || (sleep && !type.equals("Night pants"))) return; bottom=true; break;
                case "Layers": if (!matches(layerTypes,type)) return; layer=true; break;
                case "One-pieces":
                    if (!topTypes.isEmpty() || !bottomTypes.isEmpty()) return;
                    if (sleep && !Stylist.isNightwearOccasion(fit.occasion()+" "+fit.name()+" "+p.name())) return;
                    one=true; break;
                case "Shoes": if (sleep) return; suitableShoes=true; break;
                default: break;
            }
            pieces.add(p);
        }
        if ((!one && !(top&&bottom)) || (one && (top||bottom)) || !layer) return;
        if (!sleep && shoes.get(0)!=null && !suitableShoes) return;
        add(fit,pieces);
    }

    private void combinations(List<Closet.Piece> upper,List<Closet.Piece> lower) {
        if(upper.isEmpty() || lower.isEmpty()) return;
        // Cap candidate generation even when each slot contains hundreds of items.
        double size=(double)upper.size()*lower.size()*layers.size()*shoes.size();
        if(size <= SAMPLE) {
            for(Closet.Piece top:upper) for(Closet.Piece bottom:lower)
                for(Closet.Piece layer:layers) for(Closet.Piece shoe:shoes) assemble(top,bottom,layer,shoe);
        } else {
            for(int i=0;i<SAMPLE;i++) assemble(any(upper),any(lower),any(layers),any(shoes));
        }
    }

    private Closet.Piece any(List<Closet.Piece> pieces) { return pieces.get(random.nextInt(pieces.size())); }

    private void assemble(Closet.Piece top, Closet.Piece bottom, Closet.Piece layer, Closet.Piece shoe) {
        List<Closet.Piece> pieces=new ArrayList<>();
        pieces.add(top); if(bottom!=null) pieces.add(bottom);
        if(layer!=null) pieces.add(layer); if(shoe!=null) pieces.add(shoe);
        if (!watches.isEmpty() && (bucket.equals("work") || bucket.equals("date"))) pieces.add(any(watches));
        if (!eyewear.isEmpty() && (bucket.equals("picnic") || occasion.toLowerCase(Locale.ROOT).contains("sunny"))) pieces.add(any(eyewear));
        List<String> ids=new ArrayList<>(); for (Closet.Piece p:pieces) ids.add(p.id());
        String name=top.name()+(bottom==null ? "" : " + "+bottom.name());
        add(new Closet.Fit("",name,occasion,"",ids),pieces);
    }

    private void add(Closet.Fit fit, List<Closet.Piece> pieces) {
        String key=Closet.combination(fit.pieces());
        if(options.containsKey(key) || (rotation != null && !rotation.eligible(fit))) return;
        double quality=0;
        int patterns=0;
        Set<String> accents=new HashSet<>();
        for(Closet.Piece p:pieces) {
            if (p.color().equals("Patterned")) patterns++;
            else if (!NEUTRALS.contains(p.color())) accents.add(p.color());
            quality+=styleScore(p);
        }
        quality=quality/pieces.size() - Math.max(0,patterns-1)*2.0 - Math.max(0,accents.size()-2)*1.3;
        // A weighted random permutation keeps suitable alternatives varied and repeatable with a seed.
        double noise=-Math.log(-Math.log(Math.max(1e-9,random.nextDouble())));
        options.put(key,new Ranked(fit,quality,quality+noise*1.3));
    }

    private double styleScore(Closet.Piece p) {
        if (sleep) return p.category().equals("Night pants") || p.category().equals("T-shirts") ? 2 : 0;
        if (bucket.equals("gym")) {
            double score=p.style().equals("Sport") ? 3 : p.style().equals("Formal") ? -3 : 0;
            if (p.category().equals("Shorts") || p.category().equals("T-shirts")) score+=2;
            return score;
        }
        if (bucket.equals("work") || bucket.equals("date") || bucket.equals("wedding")) {
            double score=p.style().equals("Formal") || p.style().equals("Smart casual") ? 2 : 0;
            if (p.category().equals("Pants") || p.category().equals("Shirts")) score+=2;
            if (p.category().equals("Shorts") || p.style().equals("Sport")) score-=3;
            return score;
        }
        return p.style().equals("Casual") || p.style().equals("Smart casual") ? 2 : 0;
    }
}