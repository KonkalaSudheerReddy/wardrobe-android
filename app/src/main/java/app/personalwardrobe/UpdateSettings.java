package app.personalwardrobe;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DialogFragment;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.util.concurrent.*;

import org.json.JSONException;

public final class UpdateSettings extends DialogFragment {
    private static final String TAG = "wardrobe-update-settings";
    private static final ExecutorService NETWORK = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private String repo = "", version = "";
    private long versionCode;
    private LinearLayout content;
    private ReleaseUpdates.Result result;
    private Future<?> request;
    private boolean checking;
    private int generation;

    static void show(Activity host) {
        if (host.getFragmentManager().findFragmentByTag(TAG) == null)
            new UpdateSettings().show(host.getFragmentManager(), TAG);
    }

    @Override public Dialog onCreateDialog(Bundle saved) {
        Activity host = getActivity();
        int id = getResources().getIdentifier("update_repository", "string", host.getPackageName());
        if (id != 0) repo = ReleaseUpdates.repository(getString(id));
        try {
            PackageInfo info = host.getPackageManager().getPackageInfo(host.getPackageName(), 0);
            version = info.versionName == null ? "" : info.versionName;
            versionCode = info.getLongVersionCode();
        } catch (PackageManager.NameNotFoundException ignored) {}
        boolean resumeCheck = saved != null && saved.getBoolean("checking") && !repo.isEmpty();
        if (saved != null && saved.containsKey("detail") && repo.equals(saved.getString("repo"))
                && version.equals(saved.getString("installed"))) {
            result = new ReleaseUpdates.Result(ReleaseUpdates.State.valueOf(saved.getString("state")),
                saved.getString("version", ""), saved.getString("notes", ""), saved.getString("apk", ""), saved.getString("detail", ""));
        }
        ScrollView scroll = new ScrollView(host);
        content = new LinearLayout(host); content.setOrientation(LinearLayout.VERTICAL);
        int h = dp(22); content.setPadding(h, dp(6), h, dp(8)); scroll.addView(content);
        render();
        if (resumeCheck) check();
        return new AlertDialog.Builder(host).setTitle("Settings").setView(scroll)
            .setPositiveButton("Close", null).create();
    }

    @Override public void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("repo", repo); state.putString("installed", version); state.putBoolean("checking", checking);
        if (result == null) return;
        state.putString("state",result.state().name()); state.putString("version",result.version());
        state.putString("notes",result.notes()); state.putString("apk",result.apk()); state.putString("detail",result.detail());
    }

    @Override public void onDestroyView() {
        generation++;
        if (request != null) request.cancel(true);
        request = null; content = null; checking = false;
        super.onDestroyView();
    }

    private void check() {
        if (checking || repo.isEmpty() || version.isEmpty()) return;
        int token = ++generation;
        String source = repo, installed = version;
        checking = true; result = null; render();
        request = NETWORK.submit(() -> {
            ReleaseUpdates.Result found;
            try { found = ReleaseUpdates.check(source, installed); }
            catch (IOException ex) {
                found = ReleaseUpdates.simple(ReleaseUpdates.State.UNAVAILABLE, "Could not reach GitHub. Check your internet connection and try again.");
            } catch (JSONException | RuntimeException ex) {
                found = ReleaseUpdates.simple(ReleaseUpdates.State.UNAVAILABLE, "Could not read the GitHub release. Open the releases page or try again later.");
            }
            final ReleaseUpdates.Result latest = found;
            MAIN.post(() -> {
                if (content == null || token != generation || !isAdded()) return;
                checking = false; request = null; result = latest; render();
                content.announceForAccessibility(latest.detail());
            });
        });
    }

    private void render() {
        if (content == null) return;
        content.removeAllViews();
        text("Updates", 24, true);
        text(version.isEmpty() ? "Installed version unavailable" : "Installed version " + version + " (build " + versionCode + ")", 15, false);
        if (repo.isEmpty()) { text("The update repository is unavailable in this build.", 15, false); return; }
        text("GitHub · " + repo, 14, false);
        Button refresh = button(checking ? "Checking GitHub…" : "Check for updates", this::check);
        refresh.setEnabled(!checking && !version.isEmpty());
        if (result != null) {
            text(result.detail(), 16, true);
            if (!result.version().isEmpty()) text("Latest stable release " + result.version(), 15, false);
            if (!result.notes().isEmpty()) {
                text("Release notes", 15, true);
                TextView notes = text(result.notes(), 15, false); notes.setTextIsSelectable(true);
            }
            if (result.state() == ReleaseUpdates.State.NEWER) {
                button("Download update", () -> openBrowser(result.apk()));
                text("Open the downloaded Wardrobe.apk and confirm Update on your phone.", 14, false);
            }
        }
        button("Open GitHub releases", () -> openBrowser(ReleaseUpdates.releasesPage(repo)));
    }

    private TextView text(String label, int size, boolean heading) {
        TextView view = new TextView(getActivity()); view.setText(label); view.setTextSize(size);
        view.setTextColor(0xff392f27); view.setPadding(0,dp(6),0,dp(5));
        if (heading) {
            view.setTypeface(size > 18 ? Typeface.SERIF : Typeface.DEFAULT, Typeface.BOLD);
            view.setAccessibilityHeading(true);
        }
        content.addView(view); return view;
    }

    private Button button(String label, Runnable onClick) {
        Button b = new Button(getActivity()); b.setText(label); b.setAllCaps(false); b.setMinHeight(dp(48));
        b.setOnClickListener(v -> onClick.run()); content.addView(b); return b;
    }

    private int dp(int size) { return Math.round(getResources().getDisplayMetrics().density * size); }

    private void openBrowser(String link) {
        Activity host = getActivity();
        if (host == null) return;
        Intent target = new Intent(Intent.ACTION_VIEW, Uri.parse(link)).addCategory(Intent.CATEGORY_BROWSABLE);
        // Resolve a generic HTTPS handler first so GitHub's native app does not claim the APK download.
        Intent probe = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.invalid/")).addCategory(Intent.CATEGORY_BROWSABLE);
        ResolveInfo defaultBrowser = host.getPackageManager().resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY);
        if (defaultBrowser != null && defaultBrowser.activityInfo != null && !"android".equals(defaultBrowser.activityInfo.packageName))
            target.setPackage(defaultBrowser.activityInfo.packageName);
        try { startActivity(target); }
        catch (ActivityNotFoundException first) {
            try { startActivity(Intent.createChooser(target.setPackage(null), "Open in a browser")); }
            catch (ActivityNotFoundException e) { android.widget.Toast.makeText(host, "No browser is available to open GitHub.", android.widget.Toast.LENGTH_LONG).show(); }
        }
    }
}
