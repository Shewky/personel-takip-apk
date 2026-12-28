package tr.interfon.personeltakip;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Collection;
import java.util.List;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.X509TrustManager;

import org.json.JSONObject;

final class Enrollment {
    final String endpoint;
    final String ticket;
    private final String host;
    private final byte[] fingerprint;

    private Enrollment(String endpoint, String host, byte[] fingerprint, String ticket) {
        this.endpoint = endpoint;
        this.ticket = ticket;
        this.host = host;
        this.fingerprint = fingerprint;
    }

    static Enrollment parse(String raw) {
        if (raw == null || raw.length() > 240) throw invalidCode();
        String[] parts = raw.trim().split("\\|", -1);
        if (parts.length != 4 || !parts[0].equals("PTSET2") || !parts[2].matches("[a-fA-F0-9]{64}") ||
            !parts[3].matches("[A-Za-z0-9_-]{43}"))
            throw invalidCode();

        final URI uri;
        try { uri = new URI(parts[1]); }
        catch (java.net.URISyntaxException e) { throw invalidCode(); }
        String host = uri.getHost();
        if (!"https".equals(uri.getScheme()) || !isIpv4(host) || uri.getPort() != 8443 ||
            uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null ||
            (uri.getRawPath() != null && !uri.getRawPath().isEmpty()))
            throw invalidCode();

        byte[] digest = new byte[32];
        for (int i = 0; i < digest.length; i++) {
            int at = i * 2;
            digest[i] = (byte) Integer.parseInt(parts[2].substring(at, at + 2), 16);
        }
        return new Enrollment("https://" + host + ":8443", host, digest, parts[3]);
    }

    private static IllegalArgumentException invalidCode() {
        return new IllegalArgumentException("Kurulum QR kodu geçersiz. HTA içindeki Cihaz Bağla kodunu okutun.");
    }

    private static boolean isIpv4(String host) {
        if (host == null || !host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) return false;
        for (String part : host.split("\\.")) {
            int value = Integer.parseInt(part);
            if (value > 255 || !part.equals(Integer.toString(value))) return false;
        }
        return true;
    }

    X509Certificate fetchCertificate(android.net.Network network) throws Exception {
        X509TrustManager trust = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                throw new CertificateException("İstemci sertifikası beklenmiyor.");
            }

            @Override public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                if (chain == null || chain.length == 0) throw new CertificateException("API sertifikası alınamadı.");
                verify(chain[0]);
            }

            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(null, new X509TrustManager[] { trust }, null);

        HttpsURLConnection c = ServerRoute.open(new URI(endpoint + "/health").toURL(), network);
        try {
            c.setSSLSocketFactory(tls.getSocketFactory());
            c.setConnectTimeout(8000);
            c.setReadTimeout(25000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Accept", "application/json");
            int response = c.getResponseCode();
            if (response != 200) throw new IOException("Personel API hazır değil (HTTP " + response + ").");
            java.security.cert.Certificate[] chain = c.getServerCertificates();
            if (chain.length == 0 || !(chain[0] instanceof X509Certificate))
                throw new CertificateException("API sertifikası alınamadı.");
            X509Certificate cert = (X509Certificate) chain[0];
            verify(cert);
            String body = ApiClient.read(c.getInputStream(), 4096);
            if (!"ready".equals(new JSONObject(body).optString("status")))
                throw new IOException("Personel API hazır yanıtı vermedi.");
            return cert;
        } finally { c.disconnect(); }
    }

    boolean matchesCertificate(X509Certificate cert) {
        if (cert == null) return false;
        try {
            return MessageDigest.isEqual(fingerprint, MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()));
        } catch (Exception ignored) { return false; }
    }

    private void verify(X509Certificate cert) throws CertificateException {
        cert.checkValidity();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
            if (!MessageDigest.isEqual(fingerprint, digest))
                throw new CertificateException("API sertifikası okutulan QR ile eşleşmiyor.");
            Collection<List<?>> names = cert.getSubjectAlternativeNames();
            if (names != null) {
                for (List<?> name : names) {
                    if (name.size() < 2 || !Integer.valueOf(7).equals(name.get(0))) continue;
                    Object raw = name.get(1);
                    String ip = raw instanceof byte[] ? InetAddress.getByAddress((byte[]) raw).getHostAddress() : String.valueOf(raw);
                    if (host.equals(ip)) return;
                }
            }
            throw new CertificateException("API IP adresi sertifikada kayıtlı değil.");
        } catch (CertificateException e) { throw e; }
        catch (Exception e) { throw new CertificateException("API sertifikası doğrulanamadı.", e); }
    }
}
