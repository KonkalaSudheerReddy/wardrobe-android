package app.personalwardrobe;

import java.time.LocalDate;
import java.util.*;

public class StylistOfficeRotationCheck {
    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    private static Closet.Piece piece(String id, String group) {
        return new Closet.Piece(id, id, group, "Navy", "Smart casual", "", true);
    }

    private static Closet.Wear wear(Closet c, Closet.Fit f, String occasion) {
        Closet.Wear w = new Closet.Wear(UUID.randomUUID().toString(), LocalDate.now().toString(),
            f.name(), f.id(), new ArrayList<>(f.pieces()), occasion);
        c.logWear(w, f);
        return w;
    }

    public static void main(String[] args) {
        Closet office = new Closet();
        office.putPiece(piece("other-shirt", "Shirts")); office.putPiece(piece("other-pants", "Pants"));
        for (int i=0; i<10; i++) {
            office.fits.add(new Closet.Fit("office-" + i, "Look " + i, i%2==0 ? "Office" : "Work",
                "photos/look-" + i + ".jpg", Collections.emptyList()));
        }
        Set<String> seen = new LinkedHashSet<>();
        Closet.Wear last = null;
        for (int n=0; n<10; n++) {
            List<Closet.Fit> suggestions = Stylist.suggest(office, "office meeting");
            check(suggestions.size() <= 5, "Visible cap");
            Closet.Fit first = suggestions.get(0);
            check(!first.id().isEmpty() && seen.add(first.id()), "A never-worn saved look should lead round " + n);
            if (n < 5) for (Closet.Fit candidate : suggestions)
                check(!candidate.id().isEmpty(), "Generated look displaced a due saved look");
            last = wear(office, first, "work");
            if (n < 8) check(!Stylist.rotation(office, "Office").eligible(office.fits.get(0)), "Repeat before eight distinct alternatives");
        }
        check(Stylist.suggest(office, "office").get(0).id().equals(seen.iterator().next()), "Least recent same-day wear must lead");
        office.removeWear(last);
        check(Stylist.suggest(office, "work").get(0).id().equals(last.fitId()), "Undo should restore never-worn precedence");

        Closet blocked = new Closet();
        blocked.putPiece(piece("shirt", "Shirts")); blocked.putPiece(piece("pants", "Pants"));
        Closet.Fit first = new Closet.Fit("first", "First", "Office", "", Arrays.asList("shirt","pants"));
        blocked.fits.add(first);
        for (int i=0; i<9; i++) {
            String id = "dirty-" + i;
            blocked.putPiece(piece(id,"Pants"));
            blocked.fits.add(new Closet.Fit("saved-" + i, id, "Work", "", Arrays.asList("shirt",id)));
            blocked.setReady(id,false);
        }
        wear(blocked, first, "office");
        blocked.setReady("shirt",true); blocked.setReady("pants",true);
        Stylist.Suggestions result = Stylist.suggestions(blocked,"work");
        check(result.looks().isEmpty() && result.nextInRotation()==8 && result.hasLaundry(), "Assembled twin cannot bypass cooldown");
        check(blocked.canWear(first), "Manual wardrobe access must remain based on readiness");
        check(!Stylist.suggest(blocked,"Date night").isEmpty(), "Office rotation must not exclude a date look");
        System.out.println("Ten-look office rounds, same-day order, undo, saved priority, equivalent generated looks and laundry/cooldown messages passed.");
    }
}

