package tr.interfon.personeltakip;

import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import java.io.IOException;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;

final class ServerRoute {
    static boolean local(String host) {
        if (!host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) return false;
        String[] octets = host.split("\\.");
        int first = Integer.parseInt(octets[0]), second = Integer.parseInt(octets[1]);
        return first == 10 || (first == 192 && second == 168) ||
            (first == 172 && second >= 16 && second <= 31);
    }

    private static boolean lan(NetworkCapabilities caps) {
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
    }

    static Network choose(ConnectivityManager cm, String host) {
        if (cm == null || !local(host)) return null;
        try {
            Network active = cm.getActiveNetwork();
            if (active != null) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(active);
                if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                        || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return null;
                if (lan(caps)) return active;
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return null;
            }
            for (Network candidate : cm.getAllNetworks()) {
                if (lan(cm.getNetworkCapabilities(candidate))) return candidate;
            }
        } catch (RuntimeException ignored) { /* Keep normal platform routing. */ }
        return null;
    }

    static HttpsURLConnection open(URL url, Network network) throws IOException {
        return (HttpsURLConnection)(network == null ? url.openConnection() : network.openConnection(url));
    }

    static String failure(Exception error, String stage, String endpoint) {
        String reason;
        if (error instanceof java.net.SocketTimeoutException)
            reason = "Zaman aşımı. Sunucudan zamanında yanıt alınamadı.";
        else if (error instanceof java.net.UnknownHostException)
            reason = "Sunucu adresi çözümlenemedi.";
        else if (error instanceof java.net.NoRouteToHostException)
            reason = "Bu ağdan sunucuya erişim yolu bulunamadı.";
        else if (error instanceof java.net.ConnectException)
            reason = "Bağlantı kurulamadı. IP adresini, ağı ve API hizmetini kontrol edin.";
        else if (error instanceof javax.net.ssl.SSLException || error instanceof java.security.cert.CertificateException)
            reason = "HTTPS doğrulanamadı. Cihaz saatini ve güncel kurulum QR kodunu kontrol edin.";
        else if (error instanceof java.net.SocketException)
            reason = "Ağ bağlantısı kesildi.";
        else return null;
        return stage + " · " + endpoint + "\n" + reason;
    }
}
