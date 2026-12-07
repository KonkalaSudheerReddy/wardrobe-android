package app.personalwardrobe;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

final class ChatStylist {
    static final String PACKAGE = "com.openai.chatgpt";
    static final int MAX_PROMPT = 30000;

    record Choice(String id, boolean outfit, String name, String category, String details, String photo) {
        String key() { return (outfit ? "outfit/" : "piece/") + id; }
    }

    static void show(Activity activity, Closet closet, String occasion) {
        ChatPhotoShare.show(activity, occasion);
    }

    static List<Choice> choices(Closet closet, String occasion) {
        boolean nightwear = Stylist.isNightwearOccasion(occasion);
        List<Choice> result = new ArrayList<>();
        for (Closet.Piece p : closet.pieces) {
            if (!Stylist.available(p, nightwear)) continue;
            String details = p.color() + " | " + p.style() + " | " + last(closet.lastPiece(p.id()));
            result.add(new Choice(p.id(), false, p.name(), p.category(), details, p.photo()));
        }
        WearRotation rotation = Stylist.rotation(closet, occasion);
        for (Closet.Fit f : savedOrder(closet, rotation)) {
            if (!Stylist.available(closet, f, nightwear) || !rotation.eligible(f)) continue;
            String details = shortText(f.occasion(), 150) + " | " + last(closet.lastFit(f.id(), f.pieces()));
            result.add(new Choice(f.id(), true, f.name(), rotation.inPool(f) ? "Saved look for this occasion" : "Saved look", details, f.photo()));
        }
        return result;
    }

    private static List<Closet.Fit> savedOrder(Closet closet, WearRotation rotation) {
        List<Closet.Fit> ordered = new ArrayList<>(closet.fits);
        ordered.sort(Comparator.<Closet.Fit, Boolean>comparing(f -> !rotation.inPool(f))
            .thenComparingInt(rotation::order));
        return ordered;
    }

    private static String last(LocalDate last) {
        return last == null ? "no wear logged" : "last worn " + last;
    }

    static String shortText(String value, int limit) {
        String text = value.trim().replace('\n', ' ').replace('\r', ' ');
        return text.length() > limit ? text.substring(0, limit) + "…" : text;
    }

    static String label(Choice c, int position) {
        return (c.outfit() ? "F" : "P") + (position + 1);
    }

    static String prompt(Closet closet, String occasion) {
        return prompt(closet, choices(closet, occasion), occasion, UUID.randomUUID().toString(), false, false);
    }

    static String prompt(List<Choice> choices, String occasion, String request, boolean images, boolean portrait) {
        return prompt(null, choices, occasion, request, images, portrait);
    }

    static String prompt(Closet closet, List<Choice> choices, String occasion, String request, boolean images, boolean portrait) {
        StringBuilder text = new StringBuilder("Help me choose a men's outfit for ")
            .append(shortText(occasion.trim().isEmpty() ? "today" : occasion, 300)).append(".\n")
            .append("Use only the ready wardrobe entries listed below. Give up to three looks in preference order, your first choice first. Pick shoes and accessories if listed; consider pieces I have not worn recently. ");
        if (images) {
            text.append("Inspect the attached, labeled wardrobe photos to coordinate the clothes. Describe visible colors, patterns and textures in each note and explain why they suit the occasion. Only describe details that are visible; garment photos alone cannot establish fit. ");
            if (portrait) text.append("The separate full-body photo is optional styling context. It is not a wardrobe item. ");
        }
        if (closet != null) appendRotation(text, closet, choices, occasion);
        text.append("\nReturn one JSON object. For each look use either a list of exact item IDs in pieces, or one exact saved-look ID in outfit. Copy the full IDs after ID=, not the short photo labels. Notes should be useful when getting dressed.\n")
            .append("{\"request\":\"").append(request)
            .append("\",\"looks\":[{\"name\":\"Look name\",\"pieces\":[\"ID1\",\"ID2\"],\"note\":\"Why it works\"},{\"outfit\":\"SAVED_LOOK_ID\",\"note\":\"Why it works\"}]}\n\nReady pieces and saved looks\n");
        for (int i = 0; i < choices.size(); i++) {
            Choice c = choices.get(i);
            String row = (images ? label(c, i) + " | " : "") + "ID=" + c.id() + " | " +
                shortText(c.name(), 160) + " | " + c.category() + " | " + c.details() + "\n";
            if (text.length() + row.length() > MAX_PROMPT - 100) {
                text.append("(Request includes a selection of my wardrobe.)");
                break;
            }
            text.append(row);
        }
        return text.toString();
    }

    private static void appendRotation(StringBuilder text, Closet closet, List<Choice> choices, String occasion) {
        WearRotation rotation = Stylist.rotation(closet, occasion);
        Set<String> pieces = new HashSet<>();
        Set<String> outfits = new HashSet<>();
        for (Choice c : choices) (c.outfit() ? outfits : pieces).add(c.id());
        for (Closet.Fit f : rotation.heldLooks()) {
            if (f.pieces().isEmpty() || !pieces.containsAll(f.pieces())) continue;
            String ids = String.join(", ", f.pieces());
            if (text.length() + ids.length() < MAX_PROMPT / 3)
                text.append("\nSkip this recently worn combination of item IDs: ").append(ids).append('.');
        }
        int count = 0;
        for (Closet.Fit f : savedOrder(closet, rotation)) {
            if (!rotation.inPool(f) || !rotation.eligible(f) || !closet.canWear(f)) continue;
            String entry;
            if (outfits.contains(f.id())) entry = "outfit " + f.id();
            else if (!f.pieces().isEmpty() && pieces.containsAll(f.pieces())) entry = "pieces " + String.join(", ", f.pieces());
            else continue;
            if (text.length() + entry.length() > MAX_PROMPT / 2) break;
            if (count++ == 0) text.append("\nPrefer these occasion outfits in rotation order, starting with the first:");
            text.append("\n").append(entry);
            if (count == 3) break;
        }
    }

    static Intent shareIntent(String prompt, List<Uri> files) {
        boolean multiple = files.size() > 1;
        Intent i = new Intent(multiple ? Intent.ACTION_SEND_MULTIPLE : Intent.ACTION_SEND)
            .setPackage(PACKAGE).setType(files.isEmpty() ? "text/plain" : "image/jpeg")
            .putExtra(Intent.EXTRA_TEXT, prompt);
        if (files.isEmpty()) return i;
        if (multiple) i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, new ArrayList<>(files));
        else i.putExtra(Intent.EXTRA_STREAM, files.get(0));
        ClipData clip = ClipData.newRawUri("Wardrobe photo", files.get(0));
        for (int j = 1; j < files.size(); j++) clip.addItem(new ClipData.Item(files.get(j)));
        i.setClipData(clip);
        return i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    static void copy(Context context, String text) {
        ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("Wardrobe styling request", text));
    }

    interface OpenPhoto { InputStream open(String uri) throws IOException; }
    interface CreateFile { OutputStream open(String name, String mime) throws IOException; }

    static void writeExport(List<String> photos, boolean portrait, String request, OpenPhoto reader, CreateFile writer) throws IOException {
        byte[] buffer = new byte[16384];
        for (int i = 0; i < photos.size(); i++) {
            String name = portrait && i == photos.size()-1 ? "portrait.jpg" : "wardrobe-sheet-"+(i+1)+".jpg";
            try (InputStream in = reader.open(photos.get(i)); OutputStream out = writer.open(name, "image/jpeg")) {
                if (in == null) throw new IOException("Cannot read sheet");
                int read;
                while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            }
        }
        try (OutputStream out = writer.open("styling-request.txt", "text/plain")) {
            out.write(request.getBytes(StandardCharsets.UTF_8));
        }
    }

    private ChatStylist() {}
}
