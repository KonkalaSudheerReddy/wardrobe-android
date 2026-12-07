package app.personalwardrobe;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

final class ReleaseUpdates {
    enum State { NEWER, CURRENT, NO_APK, NO_PUBLIC_RELEASE, UNAVAILABLE }

    record Result(State state, String version, String notes, String apk, String detail) {}

    private static final String IDENTIFIER = "[0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*";
    private static final String NUMBER = "(0|[1-9][0-9]*)";
    private static final Pattern SEMVER = Pattern.compile("[vV]?" + NUMBER + "\\." + NUMBER + "\\." + NUMBER
        + "(?:-(" + IDENTIFIER + "))?(?:\\+" + IDENTIFIER + ")?");
    private static final Pattern REPOSITORY = Pattern.compile("[0-9A-Za-z][0-9A-Za-z_-]{0,99}/[0-9A-Za-z._-]{1,100}");

    private ReleaseUpdates() {}

    /** Numeric versions and prerelease identifiers follow SemVer precedence. Build metadata is ignored. */
    static final class Version implements Comparable<Version> {
        final BigInteger[] numbers;
        final String[] pre;
        private Version(Matcher m) {
            numbers = new BigInteger[]{new BigInteger(m.group(1)), new BigInteger(m.group(2)), new BigInteger(m.group(3))};
            pre = m.group(4) == null ? new String[0] : m.group(4).split("\\.");
        }
        static Version parse(String value) {
            if (value == null || value.length() > 255) return null;
            Matcher m = SEMVER.matcher(value);
            if (!m.matches()) return null;
            Version version = new Version(m);
            for (String id : version.pre) if (id.matches("0[0-9]+")) return null;
            return version;
        }
        @Override public int compareTo(Version other) {
            for (int i=0; i<numbers.length; i++) {
                int diff = numbers[i].compareTo(other.numbers[i]);
                if (diff != 0) return diff;
            }
            if (pre.length == 0 || other.pre.length == 0)
                return Boolean.compare(pre.length == 0, other.pre.length == 0);
            for (int i=0; i<Math.min(pre.length, other.pre.length); i++) {
                String a = pre[i], b = other.pre[i];
                boolean numericA = a.matches("[0-9]+"), numericB = b.matches("[0-9]+");
                if (numericA != numericB) return numericA ? -1 : 1;
                int diff = numericA ? new BigInteger(a).compareTo(new BigInteger(b)) : a.compareTo(b);
                if (diff != 0) return diff;
            }
            return Integer.compare(pre.length, other.pre.length);
        }
    }

    static String repository(String input) {
        if (input == null) return "";
        String s = input.trim();
        if (s.startsWith("https://github.com/")) s = s.substring("https://github.com/".length());
        if (s.endsWith("/")) s = s.substring(0,s.length()-1);
        if (s.endsWith(".git")) s = s.substring(0,s.length()-4);
        if (!REPOSITORY.matcher(s).matches() || s.endsWith("/.") || s.endsWith("/..")) return "";
        return s;
    }

    static String releasesPage(String repo) { return "https://github.com/" + repo + "/releases"; }

    static Result check(String repo, String installed) throws IOException, JSONException {
        if (repo.isEmpty() || !repo.equals(repository(repo))) throw new IllegalArgumentException("Invalid repository");
        URL url = new URL("https://api.github.com/repos/" + repo + "/releases/latest");
        HttpsURLConnection conn = (HttpsURLConnection)url.openConnection();
        try {
            conn.setConnectTimeout(8000); conn.setReadTimeout(12000);
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "Wardrobe-Android");
            conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            int status = conn.getResponseCode();
            if (status != 200) return httpError(status);
            try (InputStream input = conn.getInputStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192]; int count;
                while ((count = input.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted()) throw new IOException("Check cancelled");
                    if (bytes.size() + count > 2*1024*1024) throw new IOException("Release response too large");
                    bytes.write(buffer,0,count);
                }
                return parse(repo, installed, new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8)));
            }
        } finally { conn.disconnect(); }
    }

    static Result httpError(int status) {
        if (status == 404) return simple(State.NO_PUBLIC_RELEASE, "GitHub has no public stable release available here yet. Open the releases page to see published builds.");
        if (status == 403 || status == 429) return simple(State.UNAVAILABLE, "GitHub limited this request. Try again later or open the releases page.");
        return simple(State.UNAVAILABLE, "GitHub returned HTTP " + status + ". Open the releases page or try again later.");
    }

    static Result parse(String repo, String installed, JSONObject data) throws JSONException {
        String tag = data.getString("tag_name");
        Version release = Version.parse(tag), local = Version.parse(installed);
        if (data.getBoolean("draft") || data.getBoolean("prerelease") || release == null || release.pre.length != 0)
            return simple(State.UNAVAILABLE, "The latest release does not have a stable semantic version.");
        if (local == null) return simple(State.UNAVAILABLE, "Wardrobe could not compare the installed version.");
        String notes = data.isNull("body") ? "" : data.optString("body").trim();
        if (notes.length() > 8000) notes = notes.substring(0,8000) + "…";
        if (release.compareTo(local) <= 0)
            return new Result(State.CURRENT, tag, notes, "", "You’re up to date.");
        JSONArray assets = data.optJSONArray("assets");
        if (assets != null) for (int i=0; i<assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null || !"Wardrobe.apk".equals(asset.optString("name")) ||
                    !"uploaded".equals(asset.optString("state")) || asset.optLong("size", 0) <= 0) continue;
            String address = asset.optString("browser_download_url");
            if (validAssetUrl(address, repo, tag)) return new Result(State.NEWER, tag, notes, address, "Update available");
        }
        return new Result(State.NO_APK, tag, notes, "", "This release has no downloadable Wardrobe.apk.");
    }

    private static boolean validAssetUrl(String address, String repo, String tag) {
        try {
            URI u = new URI(address);
            if (!"https".equalsIgnoreCase(u.getScheme()) || !"github.com".equalsIgnoreCase(u.getHost())
                    || u.getPort() != -1 || u.getUserInfo() != null || u.getQuery() != null || u.getFragment() != null) return false;
            String[] parts = repo.split("/");
            String[] path = u.getPath().split("/", -1);
            return path.length == 7 && path[0].isEmpty() && path[1].equalsIgnoreCase(parts[0]) && path[2].equalsIgnoreCase(parts[1])
                && "releases".equals(path[3]) && "download".equals(path[4]) && tag.equals(path[5]) && "Wardrobe.apk".equals(path[6]);
        } catch (URISyntaxException | IndexOutOfBoundsException e) { return false; }
    }

    static Result simple(State state, String detail) { return new Result(state, "", "", "", detail); }
}
