package app.personalwardrobe;

import java.time.LocalDate;
import java.util.Arrays;

import java.util.List;

public final class StylistLaundryCheck {
    private static void require(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
    private static Closet.Piece piece(String id, String category) {
        return new Closet.Piece(id, "My " + id, category, "Navy", "Casual", "", true);
    }
    private static boolean includes(List<Closet.Fit> fits, String id) {
        for (Closet.Fit fit : fits) if (fit.pieces().contains(id)) return true;
        return false;
    }
    public static void main(String[] args) throws Exception {
        for (String top : Arrays.asList("Shirts", "T-shirts", "Other tops")) {
            for (String bottom : Arrays.asList("Pants", "Shorts", "Night pants", "Other bottoms")) {
                Closet c = new Closet();
                c.pieces.add(piece("top", top));
                c.pieces.add(piece("bottom", bottom));
                String occasion = bottom.equals("Night pants") ? "Bedtime" : "An afternoon out";
                require(includes(Stylist.suggest(c, occasion), "bottom"), "Cannot assemble " + top + " with " + bottom);
            }
        }

        Closet c = new Closet();
        c.pieces.add(piece("shirt-id", "Shirts"));
        c.pieces.add(piece("pants-id", "Pants"));
        c.pieces.add(piece("shorts-id", "Shorts"));
        c.pieces.add(piece("sleep-id", "Night pants"));
        for (String event : Arrays.asList("formal dinner", "date night", "work meeting")) {
            List<Closet.Fit> suggestions = Stylist.suggest(c, event);
            require(suggestions.get(0).pieces().contains("pants-id"), "Expected pants for " + event);
            require(!includes(suggestions, "sleep-id"), "Night pants at " + event);
        }
        for (String event : Arrays.asList("casual lunch", "going to the gym")) {
            require(Stylist.suggest(c, event).get(0).pieces().contains("shorts-id"), "Expected shorts for " + event);
        }
        require(Stylist.suggest(c, "getting ready for bed").get(0).pieces().contains("sleep-id"), "Night pants at bedtime");
        Closet.Fit sleep = new Closet.Fit("night-fit", "Nightwear", "Bedtime", "", Arrays.asList("shirt-id","sleep-id"));
        c.fits.add(sleep);
        String datePrompt = ChatStylist.prompt(c, "date night");
        require(!datePrompt.contains("sleep-id") && !datePrompt.contains("night-fit"), "Nightwear in date prompt");
        require(datePrompt.contains("Shirts | Navy") && datePrompt.contains("Pants | Navy"), "Lost color/category labels");
        require(!includes(Stylist.suggest(c, "date night"), "sleep-id"), "Saved nightwear at dinner");
        require(ChatStylist.prompt(c, "sleepover").contains("night-fit"), "Saved bedtime look not offered");

        Closet fresh = new Closet();
        fresh.pieces.add(piece("tee", "T-shirts"));
        fresh.pieces.add(piece("pants", "Pants"));
        Closet.Fit active = new Closet.Fit("gym-fit", "Training clothes", "Gym", "", Arrays.asList("tee","pants"));
        fresh.fits.add(active);
        require(ChatStylist.prompt(fresh, "Gym").contains("gym-fit"), "Fit must start ready");
        int moved = fresh.logWear(new Closet.Wear("wear-1", LocalDate.now().toString(),
            active.name(), active.id(), active.pieces(), "Gym"));
        require(moved == 2 && !fresh.piece("tee").ready() && !fresh.piece("pants").ready(), "Wear should move linked clothes to laundry");
        require(Stylist.suggest(fresh, "Gym").isEmpty(), "In-laundry suggestion");
        String unwashed = ChatStylist.prompt(fresh, "Gym");
        require(!unwashed.contains("gym-fit") && !unwashed.contains("My tee") && !unwashed.contains("My pants"), "Laundry in GPT prompt");
        fresh.setReady("tee", true);
        require(!fresh.canWear(active) && !ChatStylist.prompt(fresh, "Gym").contains("gym-fit"), "Partly washed outfit suggested");
        fresh.setReady("pants", true);
        require(fresh.canWear(active) && includes(Stylist.suggest(fresh, "Gym"), "tee"), "Washed outfit missing");
        require(ChatStylist.prompt(fresh, "Gym").contains("gym-fit"), "Washed look missing in GPT prompt");
        Closet restored = Closet.read(fresh.json().toString());
        require(restored.canWear(restored.fit("gym-fit")) && restored.lastPiece("tee").equals(LocalDate.now()), "Persistence lost wash state or wear date");
        Closet mixed = new Closet();
        List<String> ids = new java.util.ArrayList<>();
        for (String category : Closet.CATEGORIES) {
            mixed.pieces.add(piece(category, category));
            ids.add(category);
        }
        Closet.Wear today = new Closet.Wear("all", LocalDate.now().toString(), "All types", "", ids, "");
        require(mixed.logWear(today) == 4, "Only four designated wash categories move automatically");
        require(mixed.logWear(today) == 0 && mixed.history.size() == 1, "Duplicate log should be idempotent");
        for (String category : Closet.CATEGORIES) {
            boolean wash = Arrays.asList("Shirts", "T-shirts", "Pants", "Night pants").contains(category);
            require(mixed.piece(category).ready() != wash, "Unexpected hamper state for " + category);
        }
        mixed.removeWear(today);
        for (Closet.Piece item : mixed.pieces) require(item.ready(), "Undo must restore " + item.category());
        Closet.Wear backdate = new Closet.Wear("before-wash", LocalDate.now().minusDays(2).toString(),
            active.name(), active.id(), active.pieces(), "Gym");
        restored.logWear(backdate);
        require(restored.canWear(restored.fit("gym-fit")), "A wear before a recorded wash must not re-dirty the look");
        System.out.println("Garment categories, occasion ranking, auto-laundry, partial/full washing and GPT prompt filtering passed.");
    }
}