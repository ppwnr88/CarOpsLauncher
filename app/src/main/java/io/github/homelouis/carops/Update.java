package io.github.homelouis.carops;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;

/** A newer release on GitHub, already downloaded and checked. */
final class Update {
    static final String RESULT = "io.github.ppwnr88.carops.xpander.INSTALL_RESULT";
    private static final String REPO = "ppwnr88/CarOpsLauncher", APK = "carops-launcher.apk";
    private static final int MAX = 200_000_000; // Versions before 2026.12.29 stop at 50 MB, see release.ps1.

    final String version, notes;
    private final File apk;

    private Update(String version, String notes, File apk) { this.version = version; this.notes = notes; this.apk = apk; }

    static String current(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException e) { throw new IllegalStateException(e); }
    }

    /**
     * Blocking: call it off the main thread. Null when there is nothing newer than this version, or than the one already found.
     * Uses only plain web addresses: GitHub's API allows 60 calls an hour for everyone behind one internet connection.
     */
    static Update find(Context c, Update have) throws Exception {
        String site = "https://github.com/" + REPO + "/releases/", tag = latest(site);
        String known = have == null ? current(c) : have.version;
        // Tags are v + version name, which has a fixed width, so text order is time order.
        if (tag.substring(1).compareTo(known) <= 0) return null;
        File f = new File(c.getCacheDir(), "update-" + tag + ".apk");
        try (OutputStream out = new FileOutputStream(f)) { get(site + "download/" + tag + "/" + APK, out, MAX); }
        if (!ours(c, f)) throw new IOException("Release is not a newer build signed with our key");
        File[] old = c.getCacheDir().listFiles((dir, name) -> name.startsWith("update") && name.endsWith(".apk"));
        if (old != null) for (File o : old) if (!o.equals(f) && (have == null || !o.equals(have.apk))) o.delete();
        String notes = "";
        try {
            ByteArrayOutputStream text = new ByteArrayOutputStream();
            get("https://raw.githubusercontent.com/" + REPO + "/" + tag + "/release-notes.md", text, 1_000_000);
            notes = notes(text.toString("UTF-8"));
        } catch (IOException e) { Log.w("CarOps", "release notes", e); } // The update matters more than its notes.
        return new Update(tag.substring(1), notes, f);
    }

    /** The newest tag: the "latest" page answers with the address of that release. */
    private static String latest(String site) throws IOException {
        HttpURLConnection h = open(site + "latest");
        h.setInstanceFollowRedirects(false);
        try {
            String to = h.getHeaderField("Location"), page = site + "tag/";
            if (to == null || !to.startsWith(page) || !to.substring(page.length()).matches("v\\d{4}\\.\\d\\d\\.\\d\\d\\.\\d{4}")) throw new IOException("No release at " + to + ", answer " + h.getResponseCode());
            return to.substring(page.length());
        } finally { h.disconnect(); }
    }

    /** Releases hold a "## ไทย" and a "## English" part. Takes the one in the system language, or everything if there is none. */
    static String notes(String body) {
        String text = body.replace("\r", "");
        int from = text.indexOf(Lang.t("## ไทย\n", "## English\n"));
        if (from >= 0) {
            from = text.indexOf('\n', from) + 1;
            int to = text.indexOf("\n## ", from);
            text = to < 0 ? text.substring(from) : text.substring(from, to);
        }
        text = text.replaceAll("(?m)^[-*] ", "•  ").trim();
        return text.length() > 900 ? text.substring(0, 900) + "…" : text;
    }

    /** Android checks the signature again; doing it here avoids demanding an update that cannot be installed. */
    @SuppressWarnings("deprecation") // Android 11 returns no signingInfo for a file.
    private static boolean ours(Context c, File f) throws PackageManager.NameNotFoundException {
        PackageManager pm = c.getPackageManager();
        PackageInfo now = pm.getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNATURES);
        PackageInfo next = pm.getPackageArchiveInfo(f.getPath(), PackageManager.GET_SIGNATURES);
        return next != null && next.packageName.equals(now.packageName) && next.getLongVersionCode() > now.getLongVersionCode()
                && next.signatures != null && next.signatures.length == 1 && next.signatures[0].equals(now.signatures[0]);
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setRequestProperty("User-Agent", "CarOpsLauncher");
        h.setConnectTimeout(10_000);
        h.setReadTimeout(20_000);
        return h;
    }

    private static void get(String url, OutputStream out, int max) throws IOException {
        HttpURLConnection h = open(url);
        try (InputStream in = h.getInputStream()) {
            byte[] b = new byte[16384];
            int total = 0;
            for (int n; (n = in.read(b)) > 0; ) {
                if ((total += n) > max) throw new IOException("Too large");
                out.write(b, 0, n);
            }
        } finally { h.disconnect(); }
    }

    /** Blocking. The outcome arrives as a RESULT broadcast; Android 11 first asks the owner to confirm. */
    void install(Context c) throws IOException {
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = installer.createSession(p);
        try (PackageInstaller.Session s = installer.openSession(id)) {
            try (OutputStream out = s.openWrite("app", 0, apk.length())) {
                Files.copy(apk.toPath(), out);
                s.fsync(out);
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0); // The system adds the result.
            s.commit(PendingIntent.getBroadcast(c, 0, new Intent(RESULT).setPackage(c.getPackageName()), flags).getIntentSender());
        }
    }
}
