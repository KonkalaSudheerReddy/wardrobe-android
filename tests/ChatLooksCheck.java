package app.personalwardrobe;

import java.util.Arrays;
import java.util.Collections;
import org.json.JSONException;

public final class ChatLooksCheck {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    private static void rejects(Closet closet, String input) {
        try {
            ChatLooks.parse(input, closet, "Date");
            throw new AssertionError("Expected malformed input to be rejected");
        } catch (JSONException expected) { }
    }
    public static void main(String[] args) throws Exception {
        Closet closet = new Closet();
        closet.pieces.add(new Closet.Piece("a", "Oxford", "Shirts", "Blue", "Formal", "", true));
        closet.pieces.add(new Closet.Piece("b", "Chinos", "Pants", "Tan", "Casual", "", true));
        closet.pieces.add(new Closet.Piece("c", "Laundry", "Shirts", "Navy", "Casual", "", false));
        closet.fits.add(new Closet.Fit("f", "Complete fit", "Work", "outfit.jpg", Collections.emptyList()));
        closet.fits.add(new Closet.Fit("dirty", "Not ready", "Work", "", Arrays.asList("a","c")));

        String reply = "{\"request\":\"trip\",\"looks\":["
            + "{\"name\":\"Dinner\",\"pieces\":[\"a\",\"b\"],\"note\":\"Good {contrast}.\"},"
            + "{\"outfit\":\"f\"},{\"name\":\"Repeat\",\"pieces\":[\"b\",\"a\"]},"
            + "{\"name\":\"Typo\",\"pieces\":[\"a\",\"x\"]},{\"outfit\":\"dirty\"},"
            + "{\"name\":\"Unwashed\",\"pieces\":[\"c\"]},{\"outfit\":\"x\"},"
            + "{\"name\":\"Repeated piece\",\"pieces\":[\"a\",\"a\"]},"
            + "{\"name\":\"Bare\",\"pieces\":[]},{\"outfit\":\"f\",\"pieces\":[\"a\"]},null]}";
        ChatLooks.Review review = ChatLooks.parse("Here are the options.\n```json\n" + reply + "\n```", closet, "Date");
        check(review.request().equals("trip"), "request correlation");
        check(review.looks().size() == 2 && review.skipped() == 9, "skip invalid and duplicate looks atomically");
        ChatLooks.Look first = review.looks().get(0);
        check(first.fit().occasion().equals("Date") && first.fit().pieces().equals(Arrays.asList("a","b")), "generated look");
        check(first.note().equals("Good {contrast}."), "braces in quoted data");
        check(first.json().getJSONArray("pieces").length() == 2, "stored representation");
        check(review.looks().get(1).fit().id().equals("f"), "complete outfit reference");
        closet.pieces.set(0, closet.pieces.get(0).withReady(false));
        closet.fits.remove(closet.fit("f"));
        check(ChatLooks.parse(reply, closet, "Date").looks().isEmpty(), "laundry invalidates a whole look");
        check(ChatLooks.resolve(first.json(), closet, "Date") == null, "accepted looks rechecked on display");
        closet.pieces.clear();
        check(ChatLooks.resolve(first.json(), closet, "Date") == null, "deleted items hidden");

        Closet office = new Closet();
        office.pieces.add(new Closet.Piece("shirt", "Oxford", "Shirts", "Blue", "Formal", "", true));
        office.pieces.add(new Closet.Piece("pants", "Chinos", "Pants", "Tan", "Casual", "", true));
        Closet.Fit firstOffice = new Closet.Fit("office1", "Monday", "Office", "", Arrays.asList("shirt", "pants"));
        office.fits.add(firstOffice);
        for (int i = 2; i <= 10; i++)
            office.fits.add(new Closet.Fit("office" + i, "Office " + i, "Office", "outfit.jpg", Collections.emptyList()));
        office.logWear(new Closet.Wear("wear1", "2020-12-01", firstOffice.name(), firstOffice.id(),
            firstOffice.pieces(), "Work"), firstOffice);
        for (String id : firstOffice.pieces()) office.putPiece(office.piece(id).withReady(true));
        String repeated = "{\"request\":\"original\",\"looks\":[{\"outfit\":\"office1\"},"
            + "{\"name\":\"Renamed\",\"pieces\":[\"pants\",\"shirt\"]},{\"outfit\":\"office2\"}]}";
        ChatLooks.Review mapped = ChatLooks.parse(repeated, office, "Date", id -> "Office");
        check(mapped.looks().size() == 1 && mapped.looks().get(0).fit().id().equals("office2"),
            "Original request occasion enforces rotation for saved IDs and reconstructed garments");
        check(ChatLooks.parse(repeated, office, "Date").looks().size() == 2, "Separate date rotation");
        java.util.List<ChatStylist.Choice> choices = ChatStylist.choices(office, "Office");
        check(choices.stream().noneMatch(c -> c.id().equals("office1")), "Held outfit hidden from outgoing request");
        check(ChatStylist.prompt(office, choices, "Work", "original", true, false).contains("shirt, pants"),
            "Share request excludes held combination of explicitly chosen pieces");
        check(!ChatStylist.prompt(office, choices.subList(0,1), "Work", "original", true, false).contains("pants"),
            "Share request keeps unselected garment IDs private");

        rejects(closet, "https://chatgpt.com/share/example");
        rejects(closet, "{\"looks\":[]}");
        rejects(closet, "{\"looks\":[[[[[[[[[[[[[[[[[[[[[[[[]]]]]]]]]]]]]]]]]]]]]]]]}");
        char[] large = new char[ChatLooks.MAX_REPLY + 1];
        rejects(closet, new String(large));
        System.out.println("ChatGPT reply validation, wardrobe changes, deduplication, and saved look checks passed.");
    }
}
