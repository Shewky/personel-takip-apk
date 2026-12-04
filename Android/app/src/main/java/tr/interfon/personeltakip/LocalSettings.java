package tr.interfon.personeltakip;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.security.KeyStore;
import java.security.MessageDigest;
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

    LocalSettings(Context context) {
        prefs = context.getSharedPreferences("personel", Context.MODE_PRIVATE);
    }

    String endpoint() { return prefs.getString("api", DEFAULT_API); }
    String repository() { return prefs.getString("repo", BuildConfig.UPDATE_REPOSITORY); }
    boolean tabletMode() { return prefs.getBoolean("tablet", false); }

    void save(String endpoint, String repo, boolean tabletMode) throws Exception {
        URI uri = new URI(endpoint.trim());
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null ||
            (uri.getPath() != null && !uri.getPath().isEmpty() && !uri.getPath().equals("/")) ||
            uri.getQuery() != null || uri.getFragment() != null || uri.getPort() == 0 || uri.getPort() > 65535) {
            throw new IllegalArgumentException("HTTPS adresi girin. Örnek " + DEFAULT_API);
        }
        repo = repo.trim();
        if (!repo.isEmpty() && !repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))
            throw new IllegalArgumentException("GitHub deposunu kullanıcı/depo biçiminde girin.");
        prefs.edit().putString("api", uri.getScheme() + "://" + uri.getRawAuthority())
            .putString("repo", repo).putBoolean("tablet", tabletMode).apply();
    }

    X509Certificate certificate() throws Exception {
        String value = prefs.getString("certificate", "");
        return value.isEmpty() ? null : parse(Base64.decode(value, Base64.NO_WRAP));
    }

    void certificate(byte[] bytes) throws Exception {
        X509Certificate cert = parse(bytes);
        cert.checkValidity();
        prefs.edit().putString("certificate", Base64.encodeToString(cert.getEncoded(), Base64.NO_WRAP)).apply();
    }

    boolean enroll(String endpoint, X509Certificate certificate) throws Exception {
        certificate.checkValidity();
        String nextCert = Base64.encodeToString(certificate.getEncoded(), Base64.NO_WRAP);
        String previousCert = prefs.getString("certificate", "");
        boolean removeDevice = prefs.contains("device") && !nextCert.equals(previousCert);
        SharedPreferences.Editor editor = prefs.edit().putString("api", endpoint).putString("certificate", nextCert);
        if (removeDevice) editor.remove("device");
        if (!editor.commit()) throw new IllegalStateException("API bağlantı ayarları kaydedilemedi.");
        return removeDevice;
    }

    String fingerprint() throws Exception {
        X509Certificate cert = certificate();
        if (cert == null) return "Sertifika seçilmedi";
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) {
            if (hex.length() > 0) hex.append(':');
            hex.append(Character.forDigit((b & 255) >>> 4, 16)).append(Character.forDigit(b & 15, 16));
        }
        return hex.toString();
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
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, secret());
        byte[] encrypted = cipher.doFinal(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        byte[] iv = cipher.getIV();
        byte[] encoded = Arrays.copyOf(iv, iv.length + encrypted.length);
        System.arraycopy(encrypted, 0, encoded, iv.length, encrypted.length);
        prefs.edit().putString("device", Base64.encodeToString(encoded, Base64.NO_WRAP)).apply();
    }

    String tabletKey() throws Exception {
        String saved = prefs.getString("device", "");
        if (saved.isEmpty()) return "";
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
