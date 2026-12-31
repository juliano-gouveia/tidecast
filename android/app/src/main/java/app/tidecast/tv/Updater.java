package app.tidecast.tv;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.*;
import java.io.*;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import org.json.*;

/**
 * Offers new releases from GitHub. Android always asks before installing, and only accepts
 * an update signed with the same key as the installed app.
 */
final class Updater {
    private static final String LATEST = "https://api.github.com/repos/juliano-gouveia/tidecast/releases/latest";
    private static boolean busy, due;
    private static Activity front; // the screen that may show the offer; never the player
    private static Release found;

    private static final class Release { String version, url, sha256, notes; long size; }

    static String version(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException e) { return "0"; }
    }

    static boolean newer(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int m = part(x, i), n = part(y, i);
            if (m != n) return m > n;
        }
        return false;
    }
    private static int part(String[] p, int i) {
        try { return i < p.length ? Integer.parseInt(p[i].replaceAll("\\D.*", "")) : 0; } catch (NumberFormatException e) { return 0; }
    }

    private static int visible = -1; // screens on show; -1 before watching starts

    /** Looks for an update every time Tidecast comes on screen, however that happened. */
    static void watch(Application app) {
        if (visible >= 0) return;
        visible = 0;
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityStarted(Activity a) { if (visible++ == 0) due = true; }
            @Override public void onActivityStopped(Activity a) { visible = Math.max(0, visible - 1); }
            @Override public void onActivityCreated(Activity a, android.os.Bundle b) { }
            @Override public void onActivityResumed(Activity a) { }
            @Override public void onActivityPaused(Activity a) { }
            @Override public void onActivitySaveInstanceState(Activity a, android.os.Bundle b) { }
            @Override public void onActivityDestroyed(Activity a) { }
        });
    }
    static void resumed(Activity a) {
        front = a;
        if (found != null) { Release r = found; found = null; due = false; offer(a, r); }
        else if (due) { due = false; if (App.prefs(a).getBoolean("updateOnOpen", true)) check(a, false); }
    }
    static void paused(Activity a) { if (front == a) front = null; }

    static void check(Activity a, boolean manual) {
        if (busy) return;
        busy = true;
        Context app = a.getApplicationContext();
        if (manual) say(a, "Checking for updates…");
        App.run(Updater::latest, (r, error) -> {
            busy = false;
            if (error != null) { if (manual) say(app, "Could not check for updates. " + error); return; }
            if (r == null || !newer(r.version, version(app))) { if (manual) say(app, "Tidecast is up to date."); return; }
            Activity on = manual && !a.isDestroyed() && !a.isFinishing() ? a : front;
            if (on != null) offer(on, r); else found = r;
        });
    }

    private static void offer(Activity a, Release r) {
            AlertDialog d = new AlertDialog.Builder(a).setTitle("Tidecast " + r.version + " is available")
                    .setMessage(r.notes.isEmpty() ? "You have version " + version(a) + "." : r.notes)
                    .setPositiveButton("Update", (x, w) -> download(a, r)).setNegativeButton("Later", null).show();
            Button b = d.getButton(AlertDialog.BUTTON_POSITIVE);
            b.setFocusableInTouchMode(true);
            b.requestFocus();
    }

    private static Release latest() throws IOException, JSONException {
        HttpURLConnection c;
        try { c = Provider.connect(LATEST); }
        catch (Provider.Problem e) { throw new Provider.Problem("The update server did not answer."); }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = c.getInputStream()) { copy(in, out, null); }
        JSONObject o = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
        JSONArray files = o.getJSONArray("assets");
        for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.getJSONObject(i);
            String url = f.optString("browser_download_url");
            if (!f.optString("name").endsWith(".apk") || !url.startsWith("https://github.com/")) continue;
            Release r = new Release();
            r.version = o.getString("tag_name").replaceFirst("^v", "");
            r.url = url;
            r.size = f.optLong("size");
            String digest = f.isNull("digest") ? "" : f.optString("digest");
            r.sha256 = digest.startsWith("sha256:") ? digest.substring(7) : "";
            String notes = o.isNull("body") ? "" : o.optString("body").replace("\r", "").trim();
            r.notes = notes.length() > 500 ? notes.substring(0, 500) + "…" : notes;
            return r;
        }
        return null;
    }

    private static void download(Activity a, Release r) {
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(a).setTitle("Allow Tidecast to update itself")
                    .setMessage("Turn on Tidecast under \"Install unknown apps\", then come back here.\n\nOn Fire TV this is in Settings, My Fire TV, Developer options.")
                    .setPositiveButton("Open settings", (d, w) -> {
                        found = r; // offer it again on return
                        try { a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName()))); }
                        catch (ActivityNotFoundException | SecurityException e) { a.startActivity(new Intent(Settings.ACTION_SETTINGS)); }
                    }).setNegativeButton("Not now", null).show();
            return;
        }
        busy = true;
        AlertDialog wait = new AlertDialog.Builder(a).setMessage("Downloading Tidecast " + r.version + "…").setCancelable(false).show();
        Context app = a.getApplicationContext();
        App.run(() -> { install(app, r); return true; }, (ok, error) -> {
            busy = false;
            if (!a.isDestroyed()) wait.dismiss();
            if (error != null) say(app, "The update failed. " + error);
        });
    }

    private static void install(Context c, Release r) throws Exception {
        File apk = new File(c.getCacheDir(), "update.apk");
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Provider.open(r.url); OutputStream out = new FileOutputStream(apk)) { copy(in, out, sha); }
            StringBuilder hex = new StringBuilder();
            for (byte b : sha.digest()) hex.append(String.format(Locale.ROOT, "%02x", b));
            if (apk.length() != r.size || (!r.sha256.isEmpty() && !r.sha256.equalsIgnoreCase(hex.toString())))
                throw new Provider.Problem("The download was incomplete or damaged.");
            PackageInstaller installer = c.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(c.getPackageName());
            int id = installer.createSession(params);
            try (PackageInstaller.Session s = installer.openSession(id)) {
                try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("tidecast", 0, apk.length())) { copy(in, out, null); s.fsync(out); }
                int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                s.commit(PendingIntent.getActivity(c, 1, new Intent(c, UpdateActivity.class), flags).getIntentSender());
            }
        } finally { apk.delete(); }
    }

    private static void copy(InputStream in, OutputStream out, MessageDigest sha) throws IOException {
        byte[] b = new byte[65536];
        for (int n; (n = in.read(b)) > 0; ) { out.write(b, 0, n); if (sha != null) sha.update(b, 0, n); }
    }
    static void say(Context c, String s) { Toast.makeText(c, s, Toast.LENGTH_LONG).show(); }
}
