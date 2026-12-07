package app.personalwardrobe;

import org.json.JSONArray;
import org.json.JSONObject;

public final class ReleaseUpdatesCheck {
    private static final String REPO = "KonkalaSudheerReddy/wardrobe-android";
    private static final String TAG = "v0.11.0";
    private static final String BASE = "https://github.com/" + REPO + "/releases/download/";
    private static final String APK = BASE + TAG + "/Wardrobe.apk";
    private static int checks;

    private static void check(boolean success, String description) {
        if (!success) throw new AssertionError(description);
        checks++;
    }

    private static void compare(String a, String b, int expected) {
        int diff = ReleaseUpdates.Version.parse(a).compareTo(ReleaseUpdates.Version.parse(b));
        check(Integer.signum(diff) == expected, a + " vs " + b);
    }

    private static JSONObject asset(String url) throws Exception {
        return new JSONObject().put("name", "Wardrobe.apk").put("state", "uploaded")
            .put("size", 260000).put("browser_download_url", url);
    }

    private static JSONObject release(String tag, JSONObject asset) throws Exception {
        JSONArray assets = new JSONArray();
        if (asset != null) assets.put(asset);
        return new JSONObject().put("tag_name", tag).put("draft", false).put("prerelease", false)
            .put("body", "Wardrobe update notes").put("assets", assets);
    }

    private static ReleaseUpdates.Result parse(JSONObject obj) throws Exception {
        return ReleaseUpdates.parse(REPO, "0.10.0", obj);
    }

    private static void noApk(JSONObject a) throws Exception {
        ReleaseUpdates.Result result = parse(release(TAG, a));
        check(result.state() == ReleaseUpdates.State.NO_APK && result.apk().isEmpty(), "APK must be omitted for " + a);
    }

    public static void main(String[] args) throws Exception {
        compare("v0.11.0","0.9.9",1);
        compare("0.11.0+one","V0.11.0+two",0);
        compare("1.0.0-rc.11","1.0.0-rc.2",1);
        compare("1.0.0-rc.2","1.0.0", -1);
        compare("1.0.0","1.0.0-rc.2",1);
        compare("1.0.0-alpha.1","1.0.0-alpha.beta", -1);
        compare("1.0.0-alpha","1.0.0-alpha.1", -1);
        compare("999999999999999999999.0.0","2.0.0",1);
        for (String invalid : new String[]{"", "v1", "1.02.3","01.2.3","1.2.3-rc.00","1.2.3-", "1.2.3+","1.2.3+one..two"})
            check(ReleaseUpdates.Version.parse(invalid) == null, invalid);
        check(ReleaseUpdates.repository(REPO).equals(REPO), "Canonical repo");
        for (String invalid : new String[]{"other.example/owner/repo", "https://evil.invalid/owner/repo","org/..","org/path?token=x"})
            check(ReleaseUpdates.repository(invalid).isEmpty(), invalid);
        check(ReleaseUpdates.releasesPage(REPO).equals("https://github.com/" + REPO + "/releases"), "Release page");
        JSONObject good = release(TAG, asset(APK));
        ReleaseUpdates.Result newer = parse(good);
        check(newer.state() == ReleaseUpdates.State.NEWER && newer.apk().equals(APK)
            && newer.version().equals(TAG) && newer.notes().equals("Wardrobe update notes"), "New stable release");
        check(ReleaseUpdates.parse(REPO, "0.11.0", good).state() == ReleaseUpdates.State.CURRENT, "Same version");
        check(ReleaseUpdates.parse(REPO, "0.12.0", good).state() == ReleaseUpdates.State.CURRENT, "Older release");
        check(ReleaseUpdates.parse(REPO, "0.11.0-rc.1", good).state() == ReleaseUpdates.State.NEWER, "Final after local RC");
        check(ReleaseUpdates.parse(REPO, "unknown", good).state() == ReleaseUpdates.State.UNAVAILABLE, "Unusable local version");
        for (String flag : new String[]{"draft", "prerelease"})
            check(parse(release(TAG, asset(APK)).put(flag,true)).state() == ReleaseUpdates.State.UNAVAILABLE, flag);
        check(parse(release("0.12.0-alpha", asset(APK))).state() == ReleaseUpdates.State.UNAVAILABLE, "Prerelease tag");
        check(parse(release("unstable", asset(APK))).state() == ReleaseUpdates.State.UNAVAILABLE, "Non-version tag");
        check(parse(release("0.11.0+ci.12", asset(BASE + "0.11.0%2Bci.12/Wardrobe.apk"))).state() == ReleaseUpdates.State.NEWER, "Encoded build tag");
        noApk(null);
        noApk(asset(APK).put("size", 0));
        noApk(asset(APK).put("state", "new"));
        noApk(asset(APK).put("name", "wardrobe.apk"));
        for (String bad : new String[]{APK.replace("https:", "http:"),APK.replace("github.com","github.com.evil.invalid"),
            APK.replace("github.com","other@github.com"),APK.replace("github.com","github.com:443"),
            APK.replace(REPO, "another/repo"),APK.replace(TAG,"v0.10.0"),APK.replace("Wardrobe.apk","other.apk"),
            APK + "?redirect=evil",APK + "#fragment",APK + "/extra",""})
            noApk(asset(bad));
        check(parse(release(TAG,null).put("assets", new JSONArray().put(asset("bad")).put(asset(APK)))).apk().equals(APK), "Valid asset after a rejected one");
        check(ReleaseUpdates.httpError(404).state() == ReleaseUpdates.State.NO_PUBLIC_RELEASE, "No release");
        for (int code : new int[]{301,403,429,500}) {
            ReleaseUpdates.Result error = ReleaseUpdates.httpError(code);
            check(error.state() == ReleaseUpdates.State.UNAVAILABLE && error.apk().isEmpty(), "HTTP " + code);
        }
        System.out.println("ReleaseUpdatesCheck passed " + checks + " checks");
    }
}
