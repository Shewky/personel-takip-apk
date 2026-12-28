package tr.interfon.personeltakip;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class LocalSettings {
    static final String DEFAULT_API = "https://192.168.1.254:8443";
    private static final String KEY_ALIAS = "personel-tablet-key";
    private final SharedPreferences prefs;
    final android.net.ConnectivityManager networks;

    LocalSettings(Context context) {
        networks = context.getSystemService(android.net.ConnectivityManager.class);
        prefs = context.getSharedPreferences("personel", Context.MODE_PRIVATE);
    }

    String endpoint() { return prefs.getString("api", DEFAULT_API); }
    boolean tabletMode() { return prefs.getBoolean("tablet", false); }
    boolean physicalReader() { return prefs.getBoolean("physicalReader", false); }
    boolean tabletLandscape() { return prefs.getBoolean("tabletLandscape", false); }
    boolean autoStart(boolean managed) { return prefs.getBoolean("tabletAutoStart", managed); }
    boolean hasTabletKey() { return prefs.contains("device"); }
    boolean shouldStartAtHome(boolean managed) {
        return tabletMode() && hasTabletKey() && autoStart(managed);
    }
    void enableTablet(boolean physicalReader, boolean landscape, boolean autoStart) {
        prefs.edit().putBoolean("tablet", true).putBoolean("physicalReader", physicalReader)
            .putBoolean("tabletLandscape", landscape).putBoolean("tabletAutoStart", autoStart).apply();
    }

    org.json.JSONObject offlineRecords() throws Exception {
        String saved = prefs.getString("offlineRecords", "");
        return saved.isEmpty() ? new org.json.JSONObject() : new org.json.JSONObject(decrypt(saved));
    }

    void offlineRecords(org.json.JSONObject records) throws Exception {
        prefs.edit().putString("offlineRecords", encrypt(records.toString())).apply();
    }

    void clearOfflineRecords() { prefs.edit().remove("offlineRecords").apply(); }

    Updates.Release requiredUpdate() {
        try {
            org.json.JSONObject saved = new org.json.JSONObject(prefs.getString("requiredUpdate", ""));
            String url = saved.getString("url");
            String releaseBase = "https://github.com/" + BuildConfig.UPDATE_REPOSITORY + "/releases/download/";
            if (!url.regionMatches(true, 0, releaseBase, 0, releaseBase.length())) return null;
            int code = saved.getInt("code");
            return code > BuildConfig.VERSION_CODE ? new Updates.Release(code, saved.getString("version"),
                url, saved.getString("sha")) : null;
        } catch (org.json.JSONException invalid) { return null; }
    }

    void requiredUpdate(Updates.Release release) throws org.json.JSONException {
        org.json.JSONObject saved = new org.json.JSONObject().put("code", release.code)
            .put("version", release.version).put("url", release.url).put("sha", release.sha);
        prefs.edit().putString("requiredUpdate", saved.toString()).commit();
    }

    void save(String endpoint, boolean tabletMode, boolean physicalReader, boolean landscape, boolean autoStart) throws Exception {
        URI uri = new URI(endpoint.trim());
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null ||
            (uri.getPath() != null && !uri.getPath().isEmpty() && !uri.getPath().equals("/")) ||
            uri.getQuery() != null || uri.getFragment() != null || uri.getPort() == 0 || uri.getPort() > 65535) {
            throw new IllegalArgumentException("HTTPS adresi girin. Örnek " + DEFAULT_API);
        }
        String next = uri.getScheme() + "://" + uri.getRawAuthority();
        SharedPreferences.Editor editor = prefs.edit().putString("api", next).remove("repo").putBoolean("tablet", tabletMode)
            .putBoolean("physicalReader", physicalReader).putBoolean("tabletLandscape", landscape)
            .putBoolean("tabletAutoStart", tabletMode && autoStart);
        if (!next.equals(endpoint())) editor.remove("linkedDevice");
        editor.apply();
    }

    boolean hasLinkedDevice() { return prefs.contains("linkedDevice"); }

    String linkedDevice() throws Exception {
        String value = prefs.getString("linkedDevice", "");
        return value.isEmpty() ? "" : decrypt(value);
    }

    boolean hasCertificate() { return !prefs.getString("certificate", "").isEmpty(); }

    X509Certificate certificate() throws Exception {
        String value = prefs.getString("certificate", "");
        return value.isEmpty() ? null : parse(Base64.decode(value, Base64.NO_WRAP));
    }

    boolean enroll(String endpoint, X509Certificate certificate, String linkedDevice) throws Exception {
        certificate.checkValidity();
        String nextCert = Base64.encodeToString(certificate.getEncoded(), Base64.NO_WRAP);
        String previousCert = prefs.getString("certificate", "");
        boolean removeDevice = prefs.contains("device") && !nextCert.equals(previousCert);
        SharedPreferences.Editor editor = prefs.edit().putString("api", endpoint).putString("certificate", nextCert)
            .putString("linkedDevice", encrypt(linkedDevice));
        if (removeDevice) editor.remove("device");
        if (!editor.commit()) throw new IllegalStateException("API bağlantı ayarları kaydedilemedi.");
        return removeDevice;
    }

    private static X509Certificate parse(byte[] bytes) throws Exception {
        return (X509Certificate) CertificateFactory.getInstance("X.509")
            .generateCertificate(new ByteArrayInputStream(bytes));
    }

    void tabletKey(String value) throws Exception {
        value = value.trim();
        if (value.isEmpty()) {
            prefs.edit().remove("device").apply();
            return;
        }
        if (!value.matches("[A-Za-z0-9_-]{43}")) throw new IllegalArgumentException("Tablet anahtarı geçersiz.");
        prefs.edit().putString("device", encrypt(value)).apply();
    }

    private String encrypt(String value) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, secret());
        byte[] encrypted = cipher.doFinal(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        byte[] iv = cipher.getIV();
        byte[] encoded = Arrays.copyOf(iv, iv.length + encrypted.length);
        System.arraycopy(encrypted, 0, encoded, iv.length, encrypted.length);
        return Base64.encodeToString(encoded, Base64.NO_WRAP);
    }

    String tabletKey() throws Exception {
        String saved = prefs.getString("device", "");
        return saved.isEmpty() ? "" : decrypt(saved);
    }

    private String decrypt(String saved) throws Exception {
        byte[] bytes = Base64.decode(saved, Base64.NO_WRAP);
        if (bytes.length <= 12) throw new IllegalStateException("Tablet anahtarını yeniden eşleştirin.");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, secret(), new GCMParameterSpec(128, bytes, 0, 12));
        return new String(cipher.doFinal(bytes, 12, bytes.length - 12), java.nio.charset.StandardCharsets.UTF_8);
    }

    private SecretKey secret() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(KEY_ALIAS)) return (SecretKey) store.getKey(KEY_ALIAS, null);
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }
}
