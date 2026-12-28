package tr.interfon.personeltakip;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

final class ApiClient {
    private final LocalSettings settings;
    ApiClient(LocalSettings settings) { this.settings = settings; }

    JSONObject object(String method, String path, JSONObject body, String bearer) throws Exception {
        String raw = request(method, path, body, bearer);
        return raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
    }

    JSONArray array(String path, String bearer) throws Exception {
        return new JSONArray(request("GET", path, null, bearer));
    }

    private String request(String method, String path, JSONObject body, String bearer) throws Exception {
        HttpsURLConnection c = (HttpsURLConnection) new URL(settings.endpoint() + path).openConnection();
        try {
            c.setConnectTimeout(8000);
            c.setReadTimeout(path.equals("/v1/admin/import")?180000:12000);
            c.setInstanceFollowRedirects(false);
            c.setRequestMethod(method);
            c.setRequestProperty("Accept", "application/json");
            if (bearer != null && !bearer.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + bearer);
            trust(c, settings.certificate());
            String linked = settings.linkedDevice();
            if (!linked.isEmpty()) c.setRequestProperty("X-Personel-Device", linked);
            if (body != null) {
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream output = c.getOutputStream()) { output.write(bytes); }
            }
            int status = c.getResponseCode();
            if (status == 204) return "";
            if (status < 200 || status >= 300) {
                String raw = read(c.getErrorStream(), 262144);
                String message = "API isteği tamamlanamadı (HTTP " + status + ").";
                if (!raw.isEmpty()) {
                    try { message = new JSONObject(raw).optString("error", message); }
                    catch (org.json.JSONException ignored) {}
                }
                throw new Failure(status, message);
            }
            return read(c.getInputStream(), 4 * 1024 * 1024);
        } finally { c.disconnect(); }
    }

    byte[] download(String path, String bearer) throws Exception {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(settings.endpoint() + path).openConnection();
        try {
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(25000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Authorization", "Bearer " + bearer);
            String linked = settings.linkedDevice();
            if (!linked.isEmpty()) connection.setRequestProperty("X-Personel-Device", linked);
            trust(connection, settings.certificate());
            int status = connection.getResponseCode();
            if (status != 200) throw new Failure(status, "Excel raporu indirilemedi (HTTP " + status + ").");
            return readBytes(connection.getInputStream(), 16 * 1024 * 1024);
        } finally { connection.disconnect(); }
    }

    static String link(Enrollment device, X509Certificate certificate, String model, String previous) throws Exception {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(device.endpoint + "/v1/devices/link").openConnection();
        try {
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(10000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            trust(connection, certificate);
            if (!previous.isEmpty()) connection.setRequestProperty("X-Personel-Device", previous);
            byte[] bytes = json("ticket", device.ticket, "platform", "android", "model", model)
                .toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream stream = connection.getOutputStream()) { stream.write(bytes); }
            int code = connection.getResponseCode();
            if (code != 200) {
                String result = read(connection.getErrorStream(), 16384);
                throw new Failure(code, result.isEmpty() ? "Cihaz bağlanamadı." :
                    new JSONObject(result).optString("error", "Cihaz bağlanamadı."));
            }
            return new JSONObject(read(connection.getInputStream(), 16384)).getString("deviceSecret");
        } finally { connection.disconnect(); }
    }

    private static void trust(HttpsURLConnection connection, X509Certificate cert) throws Exception {
        if (cert == null) return;
        cert.checkValidity();
        KeyStore trusted = KeyStore.getInstance(KeyStore.getDefaultType());
        trusted.load(null);
        trusted.setCertificateEntry("personel-api", cert);
        TrustManagerFactory tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tm.init(trusted);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, tm.getTrustManagers(), null);
        connection.setSSLSocketFactory(context.getSocketFactory());
    }

    static String read(InputStream input, int limit) throws Exception {
        return new String(readBytes(input, limit), StandardCharsets.UTF_8);
    }

    private static byte[] readBytes(InputStream input, int limit) throws Exception {
        if (input == null) return new byte[0];
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] bytes = new byte[8192];
            int length;
            while ((length = in.read(bytes)) != -1) {
                if (out.size() + length > limit) throw new java.io.IOException("Yanıt boyutu sınırı aşıldı.");
                out.write(bytes, 0, length);
            }
            return out.toByteArray();
        }
    }

    static JSONObject json(Object... fields) throws org.json.JSONException {
        JSONObject result = new JSONObject();
        for (int i = 0; i < fields.length; i += 2) result.put((String) fields[i], fields[i + 1]);
        return result;
    }

    static final class Failure extends Exception {
        final int status;
        Failure(int status, String message) { super(message); this.status = status; }
    }
}
