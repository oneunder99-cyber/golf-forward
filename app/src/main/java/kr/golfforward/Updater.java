package kr.golfforward;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * 자동 업데이트: GitHub 의 최신 릴리스(build-번호)를 확인해서
 * 지금 버전보다 새것이면 APK 를 내려받아 설치한다.
 */
final class Updater {

    private static volatile boolean busy = false;

    private Updater() {}

    static void check(final Context ctx, final boolean manual) {
        final Context c = ctx.getApplicationContext();
        if (busy) return;
        busy = true;
        new Thread(() -> {
            try {
                run(c, manual);
            } catch (Exception e) {
                if (manual) Prefs.log(c, "업데이트 확인 실패: " + e.getClass().getSimpleName());
            } finally {
                busy = false;
            }
        }, "gf-updater").start();
    }

    private static void run(Context c, boolean manual) throws Exception {
        String repo = BuildConfig.UPDATE_REPO;
        if (repo == null || repo.isEmpty()) {
            if (manual) Prefs.log(c, "업데이트 주소가 없는 버전이에요 (GitHub 에서 만든 APK 만 자동 업데이트)");
            return;
        }

        JSONObject rel = new JSONObject(httpGet("https://api.github.com/repos/" + repo + "/releases/latest"));
        int latest = parseBuild(rel.optString("tag_name"));
        if (latest <= BuildConfig.VERSION_CODE) {
            if (manual) Prefs.log(c, "이미 최신 버전이에요 (1.0." + BuildConfig.VERSION_CODE + ")");
            return;
        }
        if (!c.getPackageManager().canRequestPackageInstalls()) {
            Prefs.log(c, "새 버전 1.0." + latest + " 있음 → '앱 설치 허용' 권한을 켜야 자동 설치돼요");
            return;
        }

        String apkUrl = null;
        JSONArray assets = rel.optJSONArray("assets");
        for (int i = 0; assets != null && i < assets.length(); i++) {
            JSONObject a = assets.optJSONObject(i);
            if (a != null && a.optString("name").endsWith(".apk")) {
                apkUrl = a.optString("browser_download_url");
                break;
            }
        }
        if (apkUrl == null) return;

        Prefs.log(c, "새 버전 1.0." + latest + " 내려받는 중");
        File apk = new File(c.getCacheDir(), "update.apk");
        download(apkUrl, apk);
        install(c, apk);
    }

    private static int parseBuild(String tag) {
        try {
            return Integer.parseInt(tag.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return -1;
        }
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(15_000);
        con.setReadTimeout(60_000);
        con.setInstanceFollowRedirects(true);
        con.setRequestProperty("User-Agent", "golf-forward-app");
        con.setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream");
        return con;
    }

    private static String httpGet(String url) throws Exception {
        HttpURLConnection con = open(url);
        try (InputStream in = con.getInputStream()) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            con.disconnect();
        }
    }

    private static void download(String url, File out) throws Exception {
        HttpURLConnection con = open(url);
        try (InputStream in = con.getInputStream(); OutputStream os = new FileOutputStream(out)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        } finally {
            con.disconnect();
        }
    }

    private static void install(Context c, File apk) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        int id = pi.createSession(params);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(apk);
                 OutputStream out = s.openWrite("app.apk", 0, apk.length())) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                s.fsync(out);
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags |= PendingIntent.FLAG_MUTABLE;
            PendingIntent result = PendingIntent.getBroadcast(c, id,
                    new Intent(c, InstallResultReceiver.class), flags);
            s.commit(result.getIntentSender());
        }
    }
}
