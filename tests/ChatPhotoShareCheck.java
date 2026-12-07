package app.personalwardrobe;

import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class ChatPhotoShareCheck {
    private static void check(boolean value, String reason) { if (!value) throw new AssertionError(reason); }

    public static void main(String[] args) throws Exception {
        String text = "A styling request";
        Uri page = Uri.parse("content://app.personalwardrobe.stylephotos/one.jpg");
        Uri portrait = Uri.parse("content://app.personalwardrobe.stylephotos/two.jpg");
        for (List<Uri> photos : Arrays.asList(Collections.<Uri>emptyList(), Collections.singletonList(page),
                Arrays.asList(page, portrait))) {
            Intent i = ChatStylist.shareIntent(text, photos);
            check(ChatStylist.PACKAGE.equals(i.getPackage()), "Wrong target package");
            check(text.equals(i.getStringExtra(Intent.EXTRA_TEXT)), "Lost caption");
            check((photos.size() > 1 ? Intent.ACTION_SEND_MULTIPLE : Intent.ACTION_SEND).equals(i.getAction()), "Wrong action");
            if (photos.isEmpty()) {
                check(i.getClipData() == null && i.getType().equals("text/plain"), "Text contains media");
                continue;
            }
            check(i.getType().equals("image/jpeg"), "Wrong media type");
            check(i.getFlags() == Intent.FLAG_GRANT_READ_URI_PERMISSION, "Expected temporary read-only grants");
            ClipData clip = i.getClipData();
            check(clip.getItemCount() == photos.size(), "Missing ClipData item");
            for (int j=0; j<photos.size(); j++) check(photos.get(j).equals(clip.getItemAt(j).getUri()), "Incorrect ClipData URI");
            if (photos.size() == 1) check(page.equals(i.getParcelableExtra(Intent.EXTRA_STREAM)), "Missing JPEG");
            else check(photos.equals(i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)), "Wrong multi-file stream");
        }

        Closet closet = new Closet();
        closet.pieces.add(new Closet.Piece("shirt-id", "Check shirt", "Shirts", "Blue", "Casual", "photos/a.jpg", true));
        closet.pieces.add(new Closet.Piece("watch-id", "Watch", "Watches", "Black", "Casual", "photos/b.jpg", true));
        closet.pieces.add(new Closet.Piece("laundry-id", "Laundry", "Pants", "Black", "Casual", "photos/c.jpg", false));
        closet.pieces.add(new Closet.Piece("sleep-id", "Night pants", "Night pants", "Black", "Casual", "photos/d.jpg", true));
        List<ChatStylist.Choice> eligible = ChatStylist.choices(closet, "Date night");
        check(eligible.size() == 2, "Ineligible categories or laundry included");
        String req = ChatStylist.prompt(eligible.subList(0,1), "Date night", "test-request", true, false);
        check(req.contains("P1 | ID=shirt-id"), "Sheet label does not identify stable item");
        check(req.contains("Check shirt | Shirts | Blue"), "Missing visible item metadata");
        check(!req.contains("watch-id") && !req.contains("laundry-id") && !req.contains("sleep-id"), "Unselected items included");
        check(!req.contains("full-body photo") && !req.contains("photos/"), "Unexpected private detail");
        check(ChatStylist.prompt(eligible, "Date night", "test-request", true, true).contains("full-body photo"),
            "Missing optional portrait guidance");
        java.util.Map<String, java.io.ByteArrayOutputStream> output = new java.util.HashMap<>();
        String caption = "Styling request · Date";
        for (boolean fullBody : new boolean[] {false, true}) {
            output.clear();
            ChatStylist.writeExport(Arrays.asList("one", "two"), fullBody, caption,
                source -> new java.io.ByteArrayInputStream(source.getBytes("UTF-8")),
                (name, mime) -> {
                    check(name.endsWith(".jpg") == mime.equals("image/jpeg"), "Wrong exported MIME");
                    java.io.ByteArrayOutputStream stream = new java.io.ByteArrayOutputStream();
                    output.put(name, stream); return stream;
                });
            check(output.size() == 3 && output.get("wardrobe-sheet-1.jpg").toString("UTF-8").equals("one"), "Missing first photo");
            String name = fullBody ? "portrait.jpg" : "wardrobe-sheet-2.jpg";
            check(output.get(name).toString("UTF-8").equals("two"), "Wrong second image data");
            check(output.get("styling-request.txt").toString("UTF-8").equals(caption), "Changed manual request");
        }
        System.out.println("Verified text and image share metadata, grants, selected IDs and exact manual export contents.");
    }
}