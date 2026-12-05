package tr.interfon.personeltakip;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import androidx.core.content.FileProvider;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;

final class Updates {
    static final int INSTALL_PERMISSION = 122;
    private final Activity activity;
    private final LocalSettings settings;
    private File pendingInstall;

    Updates(Activity activity, LocalSettings settings) {
        this.activity = activity;
        this.settings = settings;
    }

    static final class Release {
        final int code;
        final String version;
        final String url;
        final String sha;
        Release(int code, String version, String url, String sha) {
            this.code = code; this.version = version; this.url = url; this.sha = sha;
        }
    }

    Release find() throws Exception {
        String repo = settings.repository();
        if (repo.isEmpty() || !repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))
            throw new IOException("Ayarlar bölümünde GitHub deposunu kullanıcı/depo biçiminde kaydedin.");

        JSONArray releases = new JSONArray(get("https://api.github.com/repos/" + repo + "/releases?per_page=30", 3 * 1024 * 1024));
        JSONObject newest = newestAndroidRelease(releases);
        if (newest == null)
            throw new IOException("GitHub Releases bölümünde yayımlanmış Android sürümü bulunamadı. Otomatik güncelleme için imzalı bir sürüm yayımlayın.");

        String tag = newest.getString("tag_name");
        int publishedCode = codeFromTag(tag);
        String base = "https://github.com/" + repo + "/releases/download/" + tag + "/";
        String manifest = "", apk = "";
        JSONArray assets = newest.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.getJSONObject(i);
                String name = asset.optString("name");
                String url = asset.optString("browser_download_url");
                if (!url.equalsIgnoreCase(base + name)) continue;
                if (name.equals("personel-android.json")) manifest = url;
                if (name.equals("PersonelTakip.apk")) apk = url;
            }
        }
        if (manifest.isEmpty() || apk.isEmpty())
            throw new IOException("GitHub sürümünde APK veya güncelleme bilgisi eksik (" + tag + ").");

        JSONObject version = new JSONObject(get(manifest, 16384));
        int code = version.getInt("versionCode");
        String sha = version.getString("sha256").toLowerCase(Locale.ROOT);
        String name = version.getString("versionName");
        if (code != publishedCode || !sha.matches("[a-f0-9]{64}") || !name.equals(tag.substring(9)))
            throw new IOException("GitHub sürümü ile güncelleme dosyası eşleşmiyor (" + tag + ").");
        if (code <= installedCode()) return null;
        return new Release(code, name, apk, sha);
    }

    static JSONObject newestAndroidRelease(JSONArray releases) throws org.json.JSONException {
        JSONObject newest = null;
        int highest = 0;
        for (int i = 0; i < releases.length(); i++) {
            JSONObject release = releases.getJSONObject(i);
            if (release.optBoolean("draft") || release.optBoolean("prerelease")) continue;
            int code = codeFromTag(release.optString("tag_name"));
            if (code > highest) {
                newest = release;
                highest = code;
            }
        }
        return newest;
    }

    private static int codeFromTag(String tag) {
        if (!tag.matches("android-v(0|[1-9][0-9]{0,2})\\.(0|[1-9][0-9]{0,2})\\.(0|[1-9][0-9]{0,2})"))
            return 0;
        String[] parts = tag.substring(9).split("\\.");
        return Integer.parseInt(parts[0]) * 1000000 + Integer.parseInt(parts[1]) * 1000 + Integer.parseInt(parts[2]) + 1;
    }


    File download(Release release) throws Exception {
        File folder = new File(activity.getCacheDir(), "updates");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Güncelleme klasörü açılamadı.");
        File target = new File(folder, "personel-" + release.code + ".apk");
        File partial = File.createTempFile("pending-", ".apk", folder);
        HttpsURLConnection c = open(release.url);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(partial)) {
                byte[] buffer = new byte[16384];
                long total = 0;
                int n;
                while ((n = in.read(buffer)) != -1) {
                    total += n;
                    if (total > 100L * 1024 * 1024) throw new IOException("APK dosyası çok büyük.");
                    digest.update(buffer, 0, n);
                    out.write(buffer, 0, n);
                }
            }
            if (!hex(digest.digest()).equals(release.sha)) throw new IOException("APK özeti eşleşmedi.");
            validateApk(partial, release.code);
            if (target.exists() && !target.delete()) throw new IOException("Önceki güncelleme dosyası açılamadı.");
            if (!partial.renameTo(target)) throw new IOException("Güncelleme dosyası kaydedilemedi.");
            return target;
        } finally {
            c.disconnect();
            if (partial.exists()) partial.delete();
        }
    }

    void offerInstall(File file) {
        pendingInstall = file;
        if (!activity.getPackageManager().canRequestPackageInstalls()) {
            Intent allow = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + activity.getPackageName()));
            try { activity.startActivityForResult(allow, INSTALL_PERMISSION); }
            catch (android.content.ActivityNotFoundException e) { openPackageInstaller(file); }
        } else resumeInstall();
    }

    void installManaged(File file) throws Exception {
        PackageInstaller installer = activity.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams parameters = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        parameters.setAppPackageName(activity.getPackageName());
        parameters.setSize(file.length());
        if (Build.VERSION.SDK_INT >= 31) parameters.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = installer.createSession(parameters);
        boolean committed = false;
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (InputStream in = new java.io.FileInputStream(file);
                 java.io.OutputStream out = session.openWrite("base.apk", 0, file.length())) {
                byte[] buffer = new byte[16384];
                int count;
                while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
                session.fsync(out);
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
            PendingIntent result = PendingIntent.getBroadcast(activity, id,
                new Intent(activity, UpdateResult.class), flags);
            session.commit(result.getIntentSender());
            committed = true;
        } finally {
            if (!committed) installer.abandonSession(id);
        }
    }

    void resumeInstall() {
        if (pendingInstall == null || !activity.getPackageManager().canRequestPackageInstalls()) return;
        File file = pendingInstall;
        pendingInstall = null;
        openPackageInstaller(file);
    }

    private void openPackageInstaller(File file) {
        Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".updates", file);
        Intent install = new Intent(Intent.ACTION_VIEW);
        install.setDataAndType(uri, "application/vnd.android.package-archive");
        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { activity.startActivity(install); }
        catch (android.content.ActivityNotFoundException e) {
            new android.app.AlertDialog.Builder(activity).setMessage("Android paket yükleyicisi açılamadı.").setPositiveButton("Kapat", null).show();
        }
    }

    @SuppressWarnings("deprecation")
    private long installedCode() throws Exception {
        PackageInfo info = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    @SuppressWarnings("deprecation")
    private void validateApk(File file, int code) throws Exception {
        PackageManager manager = activity.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo archive = manager.getPackageArchiveInfo(file.getAbsolutePath(), flags);
        if (archive == null || !activity.getPackageName().equals(archive.packageName))
            throw new IOException("Dosya bu uygulamaya ait değil.");
        long packageCode = Build.VERSION.SDK_INT >= 28 ? archive.getLongVersionCode() : archive.versionCode;
        if (packageCode != code || packageCode <= installedCode()) throw new IOException("APK sürüm numarası geçersiz.");
        PackageInfo installed = manager.getPackageInfo(activity.getPackageName(), flags);
        Signature[] expected = Build.VERSION.SDK_INT >= 28 ?
            (installed.signingInfo == null ? null : installed.signingInfo.getApkContentsSigners()) : installed.signatures;
        Signature[] actual = Build.VERSION.SDK_INT >= 28 ?
            (archive.signingInfo == null ? null : archive.signingInfo.getApkContentsSigners()) : archive.signatures;
        if (expected == null || actual == null || expected.length != 1 || !Arrays.equals(expected, actual))
            throw new IOException("Güncelleme aynı imzayla derlenmemiş. Mevcut uygulama korunuyor.");
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder();
        for (byte b : bytes) result.append(Character.forDigit((b & 255) >>> 4, 16)).append(Character.forDigit(b & 15, 16));
        return result.toString();
    }

    private static String get(String address, int limit) throws Exception {
        HttpsURLConnection c = open(address);
        try { return ApiClient.read(c.getInputStream(), limit); }
        finally { c.disconnect(); }
    }

    private static HttpsURLConnection open(String address) throws Exception {
        URL url = new URL(address);
        for (int i = 0; i < 6; i++) {
            String host = url.getHost().toLowerCase(Locale.ROOT);
            if (!url.getProtocol().equals("https") || url.getUserInfo() != null ||
                !(host.equals("api.github.com") || host.equals("github.com") ||
                    host.equals("objects.githubusercontent.com") || host.equals("release-assets.githubusercontent.com") ||
                    host.equals("github-releases.githubusercontent.com")))
                throw new IOException("GitHub güncelleme adresi geçersiz.");
            HttpsURLConnection c = (HttpsURLConnection)url.openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(15000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "PersonelTakip-Android");
            int status;
            try { status = c.getResponseCode(); }
            catch (Exception error) { c.disconnect(); throw error; }
            if (status >= 200 && status < 300) return c;
            String redirect = c.getHeaderField("Location");
            c.disconnect();
            if (status < 300 || status >= 400 || redirect == null)
                throw new IOException("GitHub güncelleme yanıtı HTTP " + status);
            url = new URL(url, redirect);
        }
        throw new IOException("GitHub yönlendirme sınırı aşıldı.");
    }
}
