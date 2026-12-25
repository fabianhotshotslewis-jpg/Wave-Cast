package com.fabianlewis.wavecast;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Checks GitHub for a newer WAVECAST and installs it through Android's installer. */
public class Updater {
    static final String REPO = "fabianhotshotslewis-jpg/Wave-Cast";
    static final String APK = "Wavecast-Android.apk";

    public static void check(Activity a, boolean manual) {
        new Thread(() -> {
            int latest = 0;
            try {
                JSONObject d = new JSONObject(get("https://api.github.com/repos/" + REPO + "/releases/latest"));
                String digits = d.optString("tag_name", "").replaceAll("\\D", "");
                latest = digits.isEmpty() ? 0 : Integer.parseInt(digits);
            } catch (Exception e) {
                try { latest = new JSONObject(get("https://github.com/" + REPO + "/releases/latest/download/version.json")).optInt("build"); } catch (Exception ignored) { }
            }
            final int n = latest;
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                if (n > BuildConfig.VERSION_CODE) {
                    new AlertDialog.Builder(a).setTitle("Update ready")
                            .setMessage("WAVECAST build " + n + " is ready (you have " + BuildConfig.VERSION_CODE + "). Install it now?")
                            .setPositiveButton("Install", (x, y) -> install(a, "https://github.com/" + REPO + "/releases/download/build-" + n + "/" + APK))
                            .setNegativeButton("Later", null).show();
                } else if (manual) {
                    Toast.makeText(a, n == 0 ? "Couldn't reach GitHub right now. Try again later." : "You have the latest WAVECAST (build " + BuildConfig.VERSION_CODE + ").", Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    static void install(Activity a, String url) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !a.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(a, "Allow WAVECAST to install updates, then press Install again.", Toast.LENGTH_LONG).show();
            a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName())));
            return;
        }
        Toast.makeText(a, "Downloading the update…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                File dir = new File(a.getCacheDir(), "updates");
                dir.mkdirs();
                File apk = new File(dir, "wavecast-update.apk");
                download(url, apk);
                installApk(a, apk);
            } catch (Exception e) {
                a.runOnUiThread(() -> Toast.makeText(a, "Update failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private static void installApk(Context ctx, File apk) throws Exception {
        PackageInstaller pi = ctx.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(ctx.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(params);
        try (PackageInstaller.Session session = pi.openSession(id)) {
            try (OutputStream o = session.openWrite("wavecast", 0, apk.length()); FileInputStream in = new FileInputStream(apk)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                session.fsync(o);
            }
            Intent cb = new Intent(ctx, InstallResultReceiver.class);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            session.commit(PendingIntent.getBroadcast(ctx, id, cb, flags).getIntentSender());
        }
    }

    static String get(String u) throws Exception {
        HttpURLConnection c = open(u);
        StringBuilder sb = new StringBuilder();
        try (InputStreamReader r = new InputStreamReader(c.getInputStream(), "UTF-8")) { char[] b = new char[8192]; int n; while ((n = r.read(b)) > 0) sb.append(b, 0, n); }
        return sb.toString();
    }

    private static HttpURLConnection open(String link) throws Exception {
        String cur = link;
        for (int hop = 0; hop < 6; hop++) {   // GitHub sends downloads through redirects
            HttpURLConnection c = (HttpURLConnection) new URL(cur).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(20000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", "WAVECAST-Updater");
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) { cur = new URL(new URL(cur), c.getHeaderField("Location")).toString(); c.disconnect(); continue; }
            if (code != 200) throw new Exception("Server replied " + code);
            return c;
        }
        throw new Exception("Too many redirects");
    }

    private static void download(String link, File out) throws Exception {
        HttpURLConnection c = open(link);
        try (InputStream in = c.getInputStream(); FileOutputStream fo = new FileOutputStream(out)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
        } finally { c.disconnect(); }
    }
}
