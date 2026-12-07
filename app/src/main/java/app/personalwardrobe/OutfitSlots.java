package app.personalwardrobe;

import java.util.Collection;

/** Physical clothing slots occupied by pieces while assembling one outfit. */
final class OutfitSlots {
    private OutfitSlots() {}

    static String slot(Closet.Piece piece) {
        switch (piece.category()) {
            case "Shirts": case "T-shirts": case "Other tops": return "Tops";
            case "Pants": case "Shorts": case "Night pants": case "Other bottoms": return "Bottoms";
            case "Jackets": case "Hoodies": return "Layers";
            default: return piece.category();
        }
    }

    static boolean blocked(Closet closet, Collection<String> selected, Closet.Piece candidate) {
        if (selected.contains(candidate.id())) return false;
        String target = slot(candidate);
        for (String id : selected) {
            Closet.Piece item = closet.piece(id);
            if (item != null && conflicts(slot(item), target)) return true;
        }
        return false;
    }

    static String firstConflict(Closet closet, java.util.List<String> selection, Collection<String> baseline) {
        for (int i = 0; i < selection.size(); i++) {
            Closet.Piece current = closet.piece(selection.get(i));
            if (current == null) continue;
            for (int j = 0; j < i; j++) {
                Closet.Piece earlier = closet.piece(selection.get(j));
                if (earlier == null || (baseline.contains(current.id()) && baseline.contains(earlier.id()))) continue;
                if (conflicts(slot(current), slot(earlier))) return slot(current);
            }
        }
        return "";
    }

    private static boolean conflicts(String first, String second) {
        if (first.equals(second)) return true;
        if ("One-pieces".equals(first)) return "Tops".equals(second) || "Bottoms".equals(second);
        return "One-pieces".equals(second) && ("Tops".equals(first) || "Bottoms".equals(first));
    }
}
