package tr.interfon.personeltakip;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Camera;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.journeyapps.barcodescanner.ScanIntentResult;
import com.journeyapps.barcodescanner.ScanOptions;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.SSLException;

public final class MainActivity extends Activity {
    private static final int SCAN_QR = 121;
    private static final int SCAN_ENROLLMENT = 123;
    private static final int SCAN_TABLET_KEY = 124;
    private static final String TABLET_KEY_PREFIX = "PTDEV1:";
    private static final int BG = Color.rgb(242,246,244);
    private static final int INK = Color.rgb(22,47,41);
    private static final int GREEN = Color.rgb(20,104,93);
    private static final int MUTED = Color.rgb(69,93,85);
    private static final int RED = Color.rgb(160,49,43);
    private static final ZoneId TURKEY = ZoneId.of("Europe/Istanbul");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(TURKEY);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm").withZone(TURKEY);
    private final Runnable workRefresh = this::refreshWork;
    private int workRequestPage = -1;
    private TextView welcome;
    private TextView workSummary;
    private LinearLayout actions;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService jobs = Executors.newFixedThreadPool(2);
    private LinearLayout page;
    private TextView status;
    private LocalSettings settings;
    private ApiClient api;
    private Updates updates;
    private int viewId;
    private String screen = "";
    private boolean busy;
    private boolean visible;
    private String token = "";
    private boolean admin;
    private boolean mustChange;
    private String qrOperation;
    private TextView qrCounter;
    private ImageView qrImage;
    private long qrExpiry;
    private final Runnable countdown = this::qrTick;
    private boolean checkedUpdate;
    private boolean updateChecking;
    private AlertDialog updatePrompt;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        settings = new LocalSettings(this);
        api = new ApiClient(settings);
        updates = new Updates(this, settings);
        if (settings.tabletMode()) tablet(); else login();
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        if ("qr".equals(screen)) qrTick();
        refreshWork();
        if (!checkedUpdate) {
            checkedUpdate = true;
            checkUpdates(false);
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (Intent.ACTION_MAIN.equals(intent.getAction())) checkUpdates(false);
    }

    @Override protected void onPause() {
        visible = false;
        handler.removeCallbacks(workRefresh);
        handler.removeCallbacks(countdown);
        super.onPause();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        jobs.shutdownNow();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (screen.equals("login") || screen.equals("tablet")) { super.onBackPressed(); return; }
        if (screen.equals("settings") && settings.tabletMode()) { tablet(); return; }
        if (screen.equals("home") || screen.equals("password")) { logout(); return; }
        startScreen();
    }

    private void startScreen() {
        if (settings.tabletMode() && token.isEmpty()) tablet();
        else if (token.isEmpty()) login();
        else if (mustChange) password();
        else home();
    }

    private void screen(String key, String title, Runnable back, boolean showSettings) {
        handler.removeCallbacks(workRefresh);
        screen = key;
        viewId++;
        handler.removeCallbacks(countdown);
        if (!"qr".equals(key)) {
            qrOperation = null;
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars() |
                    WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(14), dp(6), dp(14), dp(8));
        if (back != null) header.addView(small("‹", "Geri", back), new LinearLayout.LayoutParams(dp(44), dp(46)));
        TextView heading = text(title, 24, INK, true);
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        if (showSettings) header.addView(small("⚙", "Ayarlar", this::configuration), new LinearLayout.LayoutParams(dp(48), dp(46)));
        root.addView(header);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(18), dp(8), dp(18), dp(24));
        page = body;
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        status = text("", 15, MUTED, false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setPadding(dp(18), dp(9), dp(18), dp(11));
        status.setVisibility(View.GONE);
        root.addView(status);
        setContentView(root);
        root.requestApplyInsets();
    }

    private Button small(String label, String description, Runnable click) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(21);
        b.setTextColor(GREEN);
        b.setContentDescription(description);
        b.setPadding(0, 0, 0, 0);
        b.setBackground(rounded(0xFFE0EEE9, 12));
        b.setOnClickListener(v -> click.run());
        return b;
    }

    private void note(String label) { add(text(label, 15, MUTED, false), 0, 10); }
    private void heading(String label) { add(text(label, 19, INK, true), 12, 8); }
    private void message(String label, boolean error) {
        status.setVisibility(label.isEmpty() ? View.GONE : View.VISIBLE);
        status.setTextColor(error ? RED : GREEN);
        status.setText(label);
    }

    private TextView text(String label, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private int dp(int value) { return Math.round(getResources().getDisplayMetrics().density * value); }

    private void add(View view, int top, int bottom) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.setMargins(0, dp(top), 0, dp(bottom));
        page.addView(view, layout);
    }

    private void button(String label, boolean primary, Runnable callback) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextSize(16);
        b.setMinHeight(dp(48));
        b.setTextColor(primary ? Color.WHITE : GREEN);
        b.setBackground(rounded(primary ? GREEN : 0xFFE0EEE9, 10));
        b.setOnClickListener(v -> callback.run());
        add(b, 2, 6);
    }

    private EditText field(String label, String initial, int type) {
        TextView caption = text(label, 14, INK, true);
        add(caption, 8, 3);
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(initial);
        input.setTextColor(INK);
        input.setTextSize(16);
        input.setInputType(type);
        input.setPadding(dp(13), dp(9), dp(13), dp(9));
        input.setBackground(rounded(Color.WHITE, 9));
        input.setMinHeight(dp(47));
        caption.setLabelFor(input.getId() == View.NO_ID ? assignId(input) : input.getId());
        if (type == PASS) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
            android.widget.ImageButton toggle = new android.widget.ImageButton(this);
            toggle.setImageResource(R.drawable.ic_eye);
            toggle.setColorFilter(GREEN);
            toggle.setBackground(rounded(0xFFE0EEE9, 9));
            toggle.setContentDescription("Parolayı göster");
            toggle.setOnClickListener(view -> {
                boolean show = input.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod;
                int cursor = input.getSelectionStart();
                input.setTransformationMethod(show ? null : android.text.method.PasswordTransformationMethod.getInstance());
                if (cursor >= 0) input.setSelection(Math.min(cursor, input.length()));
                toggle.setImageResource(show ? R.drawable.ic_eye_off : R.drawable.ic_eye);
                toggle.setContentDescription(show ? "Parolayı gizle" : "Parolayı göster");
            });
            LinearLayout.LayoutParams toggleLayout = new LinearLayout.LayoutParams(dp(48), dp(47));
            toggleLayout.leftMargin = dp(6);
            row.addView(toggle, toggleLayout);
            add(row, 0, 7);
        } else {
            add(input, 0, 7);
        }
        return input;
    }

    private static int assignId(View view) { int id = View.generateViewId(); view.setId(id); return id; }
    private static String value(EditText f) { return f.getText().toString(); }
    private static final int TEXT = InputType.TYPE_CLASS_TEXT;
    private static final int PASS = TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
    private static final int NUM = InputType.TYPE_CLASS_NUMBER;

    @FunctionalInterface private interface Work<T> { T run() throws Exception; }
    @FunctionalInterface private interface Done<T> { void accept(T value) throws Exception; }

    private <T> void task(String label, Work<T> work, Done<T> done, boolean userSession) {
        if (busy) { message("Önceki işlem tamamlanıyor.", false); return; }
        busy = true;
        message(label, false);
        final int requestView = viewId;
        jobs.execute(() -> {
            try {
                T result = work.run();
                handler.post(() -> {
                    busy = false;
                    if (isFinishing() || requestView != viewId) return;
                    try { message("", false); done.accept(result); }
                    catch (Exception error) { message(errorText(error), true); }
                });
            } catch (Exception error) {
                handler.post(() -> {
                    busy = false;
                    if (isFinishing() || requestView != viewId) return;
                    if (userSession && error instanceof ApiClient.Failure && ((ApiClient.Failure) error).status == 401) {
                        token = ""; mustChange = false; admin = false; login();
                    }
                    message(errorText(error), true);
                });
            }
        });
    }

    private String errorText(Exception error) {
        if (error instanceof SSLException || error instanceof java.security.cert.CertificateException)
            return "HTTPS doğrulanamadı. HTA içinde Ayarlar → Cihaz Bağla menüsünden güncel kurulum QR kodunu okutun.";
        if (error instanceof java.net.SocketTimeoutException || error instanceof java.net.ConnectException ||
            error instanceof java.net.UnknownHostException)
            return "API’ye ulaşılamadı. Tablet veya telefonun işletme ağına bağlı olduğunu kontrol edin.";
        return error.getMessage() == null ? "İşlem tamamlanamadı." : error.getMessage();
    }

    private void login() {
        screen("login", "Personel Takip", null, true);
        if (!settings.hasCertificate()) {
            note("İlk kurulum için işletme ana bilgisayarını kullanarak “Cihaz Bağla” seçeneğiyle aşağıdaki buton yardımıyla QR kodu okutunuz.");
            button("Kurulum QR Kodunu Okut", true, this::openEnrollment);
        }
        heading("Hesabınıza giriş yapın");
        EditText user = field("Kullanıcı adı", "", TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        EditText pass = field("Parola", "", PASS);
        button("Giriş Yap", true, () -> {
            String username = value(user).trim(), password = value(pass);
            task("Giriş yapılıyor…", () -> api.object("POST", "/v1/login",
                ApiClient.json("username", username, "password", password), ""), response -> {
                token = response.getString("token");
                admin = response.getString("role").equals("ADMIN");
                mustChange = response.optBoolean("passwordChangeRequired");
                pass.setText("");
                if (mustChange) password(); else home();
            }, false);
        });
        button("Tablet Okutucu", false, this::tablet);
    }

    private void logout() {
        if (!token.isEmpty()) {
            String old = token;
            jobs.execute(() -> { try { api.object("POST", "/v1/logout", null, old); } catch (Exception ignored) {} });
        }
        token = ""; admin = false; mustChange = false;
        startScreen();
    }

    private void password() {
        screen("password", "Parola Değiştir", this::startAfterPasswordBack, false);
        if (mustChange) note("Geçici parolanızı değiştirip yeniden giriş yapın.");
        EditText old = field("Mevcut parola", "", PASS);
        EditText fresh = field("Yeni parola", "", PASS);
        EditText confirm = field("Yeni parola tekrar", "", PASS);
        button("Parolayı Kaydet", true, () -> {
            String current = value(old), next = value(fresh), repeated = value(confirm), bearer = token;
            if (next.trim().isEmpty()) { message("Yeni parola boş olamaz.", true); return; }
            if (!next.equals(repeated)) { message("Yeni parolalar eşleşmiyor.", true); return; }
            task("Parola değiştiriliyor…", () -> api.object("POST", "/v1/password",
                ApiClient.json("currentPassword", current, "newPassword", next, "confirmPassword", repeated), bearer), ignored -> {
                token = ""; admin = false; mustChange = false; login();
                message("Parola değişti. Yeni parolanızla giriş yapın.", false);
            }, true);
        });
    }

    private void startAfterPasswordBack() { if (mustChange) logout(); else home(); }

    private void home() {
        screen("home", admin ? "Yönetim" : "Personel Takip", null, true);
        if (admin) {
            button("Personel Listesi ve Raporlar", true, this::employees);
            button("Personel Oluştur", false, this::createEmployee);
            button("Tablet Eşleştir", false, this::newTablet);
        } else {
            welcome = text("Mesai durumu yükleniyor…", 22, INK, true);
            add(welcome, 2, 10);
            workSummary = text("", 16, INK, false);
            add(workSummary, 0, 12);
            actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.VERTICAL);
            add(actions, 0, 8);
            button("Çalışma ve İzin Kayıtlarım", false, () -> report(null, LocalDate.now(TURKEY)));
            refreshWork();
        }
        button("Parolamı Değiştir", false, this::password);
        button("Oturumu Kapat", false, this::logout);
    }


    private void refreshWork() {
        handler.removeCallbacks(workRefresh);
        if (!visible || admin || token.isEmpty() || (!screen.equals("home") && !screen.equals("qr"))) return;
        int page = viewId;
        if (workRequestPage == page) return;
        workRequestPage = page;
        String bearer = token;
        jobs.execute(() -> {
            try {
                JSONObject work = api.object("GET", "/v1/work-status", null, bearer);
                handler.post(() -> {
                    if (workRequestPage == page) workRequestPage = -1;
                    if (!visible || page != viewId || isFinishing()) return;
                    if (screen.equals("qr") && !operations(work).contains(qrOperation)) {
                        home();
                        return;
                    }
                    if (screen.equals("home")) showWork(work);
                    handler.postDelayed(workRefresh, 8000);
                });
            } catch (Exception error) {
                handler.post(() -> {
                    if (workRequestPage == page) workRequestPage = -1;
                    if (!visible || page != viewId || isFinishing()) return;
                    if (error instanceof ApiClient.Failure && ((ApiClient.Failure) error).status == 401) {
                        token = ""; admin = false; mustChange = false; login();
                        message("Oturum sona erdi. Yeniden giriş yapın.", true);
                        return;
                    }
                    if (screen.equals("home")) {
                        actions.removeAllViews();
                        welcome.setText("Mesai durumu alınamadı");
                        workSummary.setText(errorText(error));
                    }
                    handler.postDelayed(workRefresh, 8000);
                });
            }
        });
    }

    private static java.util.List<String> operations(JSONObject work) {
        JSONArray raw = work.optJSONArray("allowedOperations");
        java.util.List<String> list = new java.util.ArrayList<>();
        if (raw != null) for (int i = 0; i < raw.length(); i++) list.add(raw.optString(i));
        return list;
    }

    private void showWork(JSONObject work) {
        welcome.setText("Hoş geldin " + work.optString("fullName"));
        String state = work.optString("state");
        if (work.isNull("startUtc")) {
            workSummary.setText("Bugün henüz mesaiye başlamadın.");
        } else {
            Instant started = Instant.parse(work.optString("startUtc"));
            boolean today = started.atZone(TURKEY).toLocalDate().equals(LocalDate.now(TURKEY));
            String start = today ? "Bugün saat " + CLOCK.format(started) + "’da mesaiye başladın." :
                WHEN.format(started) + " tarihinde mesaiye başladın.";
            String end = state.equals("OUT") ? "\nÇıkış yaptığın saat " + when(work, "endUtc") :
                state.equals("BREAK") ? "\nMolan " + when(work, "breakStartUtc") + " saatinde başladı." : "";
            workSummary.setText(start + end + "\n" + work.optLong("breakSeconds") / 60 + " dakika mola kullandın." +
                "\nToplam mesai " + hours(work.optLong("grossSeconds")) + " · Net çalışma " + hours(work.optLong("netSeconds")));
        }
        actions.removeAllViews();
        LinearLayout previous = this.page;
        this.page = actions;
        try {
            for (String operation : operations(work)) {
                String label;
                switch (operation) {
                    case "GIRIS": label = "Giriş Yap"; break;
                    case "CIKIS": label = "Çıkış Yap"; break;
                    case "MOLA_BASLAT": label = "Mola Başlat"; break;
                    case "MOLA_BITIR": label = "Molayı Bitir"; break;
                    default: continue;
                }
                button(label, !operation.equals("MOLA_BASLAT"), () -> qr(operation));
            }
        } finally { this.page = previous; }
    }

    private void tablet() {
        screen("tablet", "Tablet Okutucu", () -> { if (token.isEmpty()) login(); else home(); }, true);
        heading("Personel QR kodu");
        note("Personel telefonundaki giriş, çıkış veya mola kodunu ön kameraya gösterin.");
        if (!settings.hasCertificate()) button("Kurulum QR Kodunu Okut", false, this::openEnrollment);
        button("GİRİŞ-ÇIKIŞ OKUT", true, () -> {
            try {
                if (settings.tabletKey().isEmpty()) { message("Ayarlardan tablet anahtarını girin.", true); return; }
                openFrontQr(SCAN_QR, "Personel QR kodunu okutun");
            } catch (Exception error) { message(errorText(error), true); }
        });
    }

    private void openEnrollment() {
        if (busy) { message("Önceki işlem tamamlanıyor.", false); return; }
        try {
            int camera = -1;
            Camera.CameraInfo info = new Camera.CameraInfo();
            for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
                Camera.getCameraInfo(i, info);
                if (camera < 0) camera = i;
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) { camera = i; break; }
            }
            if (camera < 0) { message("Kurulum QR kodunu okumak için kamera bulunamadı.", true); return; }
            ScanOptions options = new ScanOptions();
            options.setDesiredBarcodeFormats(ScanOptions.QR_CODE);
            options.setPrompt("HTA içindeki Cihaz Bağla QR kodunu okutun");
            options.setCameraId(camera);
            options.setBeepEnabled(false);
            options.setCaptureActivity(TabletCaptureActivity.class);
            startActivityForResult(options.createScanIntent(this), SCAN_ENROLLMENT);
        } catch (Exception error) { message(errorText(error), true); }
    }

    private void enrollFromQr(String raw) {
        final Enrollment enrollment;
        try { enrollment = Enrollment.parse(raw); }
        catch (IllegalArgumentException error) { message(error.getMessage(), true); return; }
        boolean returnToTablet = screen.equals("tablet") || settings.tabletMode();
        task("API sertifikası doğrulanıyor…", () -> {
            try { return settings.enroll(enrollment.endpoint, enrollment.fetchCertificate()); }
            catch (SSLException error) {
                throw new java.io.IOException("HTTPS doğrulanamadı. HTA içindeki güncel kurulum QR kodunu okutun.", error);
            }
        }, removedKey -> {
            token = ""; mustChange = false; admin = false;
            if (returnToTablet) tablet(); else login();
            message(removedKey ? "API doğrulandı. Tablet eşleştirme anahtarını Ayarlar bölümüne girin." :
                "API doğrulandı ve bağlantı kaydedildi.", false);
        }, false);
    }

    private void openFrontQr(int request, String prompt) {
        if (busy) { message("Önceki işlem tamamlanıyor.", false); return; }
        try {
            int cameraId = frontCameraId();
            if (cameraId < 0) { message("Tablette ön kamera bulunamadı.", true); return; }
            ScanOptions options = new ScanOptions();
            options.setDesiredBarcodeFormats(ScanOptions.QR_CODE);
            options.setPrompt(prompt);
            options.setCameraId(cameraId);
            options.setBeepEnabled(false);
            options.setCaptureActivity(TabletCaptureActivity.class);
            startActivityForResult(options.createScanIntent(this), request);
        } catch (Exception error) { message(errorText(error), true); }
    }

    private void saveTabletKeyFromQr(String raw) {
        if (!settings.hasCertificate()) {
            message("Önce ana bilgisayardaki Kurulum QR Kodunu okutun.", true);
            return;
        }
        if (!raw.startsWith(TABLET_KEY_PREFIX) || !isTabletKey(raw.substring(TABLET_KEY_PREFIX.length()))) {
            message("Yöneticinin oluşturduğu tablet anahtarı QR kodunu okutun.", true);
            return;
        }
        try {
            settings.tabletKey(raw.substring(TABLET_KEY_PREFIX.length()));
            View manualKey = page.findViewWithTag("manualTabletKey");
            if (manualKey instanceof EditText) ((EditText) manualKey).setText("");
            message("Tablet anahtarı kaydedildi.", false);
        } catch (Exception error) { message(errorText(error), true); }
    }

    private static boolean isTabletKey(String key) {
        return key.matches("[A-Za-z0-9_-]{43}");
    }

    private static int frontCameraId() {
        Camera.CameraInfo info = new Camera.CameraInfo();
        for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
            Camera.getCameraInfo(i, info);
            if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) return i;
        }
        return -1;
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == SCAN_ENROLLMENT && result == RESULT_OK && data != null) {
            ScanIntentResult scan = ScanIntentResult.parseActivityResult(result, data);
            if (scan != null && scan.getContents() != null) enrollFromQr(scan.getContents());
        } else if (request == SCAN_TABLET_KEY && result == RESULT_OK && data != null) {
            ScanIntentResult scan = ScanIntentResult.parseActivityResult(result, data);
            if (scan != null && scan.getContents() != null) saveTabletKeyFromQr(scan.getContents());
        } else if (request == SCAN_QR && result == RESULT_OK) {
            ScanIntentResult scan = ScanIntentResult.parseActivityResult(result, data);
            if (scan != null && scan.getContents() != null) {
                if (!screen.equals("tablet")) tablet();
                String code = scan.getContents();
                task("QR doğrulanıyor…", () -> api.object("POST", "/v1/scan",
                    ApiClient.json("qr", code), settings.tabletKey()), response ->
                    message(operationLabel(response.optString("operation")) + " kaydedildi · " +
                        response.optString("employee"), false), false);
            }
        } else if (request == Updates.INSTALL_PERMISSION) {
            updates.resumeInstall();
        }
    }

    private static String operationLabel(String type) {
        switch (type) {
            case "GIRIS": return "Giriş";
            case "CIKIS": return "Çıkış";
            case "MOLA_BASLAT": return "Mola başlangıcı";
            case "MOLA_BITIR": return "Mola bitişi";
            default: return "İşlem";
        }
    }

    private void qr(String operation) {
        screen("qr", operationLabel(operation), this::home, false);
        qrOperation = operation;
        qrExpiry = 0;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        note("Bu kodu işletmedeki tablet veya PC okuyucusuna gösterin.");
        qrImage = new ImageView(this);
        qrImage.setContentDescription("Personel işlem QR kodu");
        qrImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrImage.setBackgroundColor(Color.WHITE);
        LinearLayout.LayoutParams box = new LinearLayout.LayoutParams(dp(252), dp(252));
        box.gravity = Gravity.CENTER_HORIZONTAL;
        box.bottomMargin = dp(10);
        page.addView(qrImage, box);
        qrCounter = text("", 17, INK, true);
        qrCounter.setGravity(Gravity.CENTER);
        add(qrCounter, 0, 12);
        button("Yeni QR Oluştur", false, this::loadQr);
        loadQr();
        refreshWork();
    }

    private void loadQr() {
        if (!screen.equals("qr") || qrOperation == null) return;
        if (busy) {
            handler.removeCallbacks(countdown);
            handler.postDelayed(countdown, 1000);
            return;
        }
        handler.removeCallbacks(countdown);
        qrImage.setImageDrawable(null);
        qrCounter.setText("Yeni kod bekleniyor");
        qrExpiry = 0;
        String operation = qrOperation, bearer = token;
        long requested = SystemClock.elapsedRealtime();
        task("QR kodu oluşturuluyor…", () -> {
            JSONObject response = api.object("POST", "/v1/qr", ApiClient.json("operation", operation), bearer);
            String code = response.getString("qr");
            long ttl = Math.max(1, Math.min(60, response.optInt("validForSeconds", 60)));
            return new QrImage(qrBitmap(code), requested + ttl * 1000);
        }, image -> {
            qrExpiry = image.expires;
            qrImage.setImageBitmap(image.bitmap);
            qrTick();
        }, true);
    }

    private static Bitmap qrBitmap(String code) throws com.google.zxing.WriterException {
        BitMatrix matrix = new QRCodeWriter().encode(code, BarcodeFormat.QR_CODE, 500, 500);
        int[] pixels = new int[matrix.getWidth() * matrix.getHeight()];
        for (int y = 0; y < matrix.getHeight(); y++) {
            for (int x = 0; x < matrix.getWidth(); x++)
                pixels[y * matrix.getWidth() + x] = matrix.get(x, y) ? Color.BLACK : Color.WHITE;
        }
        Bitmap image = Bitmap.createBitmap(pixels, matrix.getWidth(), matrix.getHeight(), Bitmap.Config.ARGB_8888);
        return image;
    }

    private void qrTick() {
        handler.removeCallbacks(countdown);
        if (!visible || !screen.equals("qr")) return;
        long remaining = qrExpiry - SystemClock.elapsedRealtime();
        if (remaining <= 0) { loadQr(); return; }
        qrCounter.setText((remaining + 999) / 1000 + " saniye kaldı");
        handler.postDelayed(countdown, Math.min(1000, remaining));
    }

    private static final class QrImage {
        final Bitmap bitmap;
        final long expires;
        QrImage(Bitmap bitmap, long expires) { this.bitmap = bitmap; this.expires = expires; }
    }

    private void configuration() {
        screen("settings", "Ayarlar", this::startScreen, false);
        note("Kurulu uygulama sürümü " + BuildConfig.VERSION_NAME);
        heading("API bağlantısı");
        note(settings.hasCertificate() ? "Sertifika kayıtlı. Bağlantıyı yenilemek için HTA kurulum QR kodunu okutun." :
            "İlk kurulum için HTA içinde Ayarlar → Cihaz Bağla menüsünü açıp QR kodunu okutun.");
        button("Kurulum QR Kodunu Okut", false, this::openEnrollment);
        EditText endpoint = field("Yerel API adresi", settings.endpoint(), TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText repo = field("Güncelleme için GitHub deposu", settings.repository(), TEXT);
        CheckBox tabletMode = new CheckBox(this);
        tabletMode.setText("Açılışta tablet okutucuya geç");
        tabletMode.setChecked(settings.tabletMode());
        add(tabletMode, 6, 8);
        button("Tablet Anahtarı QR Kodunu Okut", false, () -> {
            if (!settings.hasCertificate()) {
                message("Önce ana bilgisayardaki Kurulum QR Kodunu okutun.", true);
                return;
            }
            openFrontQr(SCAN_TABLET_KEY, "Tablet anahtarı QR kodunu ön kameraya gösterin");
        });
        EditText key = field("Yeni tablet anahtarı", "", PASS);
        key.setTag("manualTabletKey");
        note("Mevcut tablet anahtarını korumak için kutuyu boş bırakın.");
        button("Ayarları Kaydet", true, () -> {
            try {
                String previous = settings.endpoint();
                String device = value(key).trim();
                if (!device.isEmpty() && !isTabletKey(device))
                    throw new IllegalArgumentException("Tablet anahtarı geçersiz.");
                settings.save(value(endpoint), value(repo), tabletMode.isChecked());
                if (!previous.equals(settings.endpoint())) {
                    token = ""; admin = false; mustChange = false;
                    if (device.isEmpty()) settings.tabletKey("");
                }
                if (!device.isEmpty()) settings.tabletKey(device);
                startScreen();
                message("Ayarlar kaydedildi.", false);
            } catch (Exception error) { message(errorText(error), true); }
        });
        button("Güncellemeyi Kontrol Et", false, () -> checkUpdates(true));
    }

    private void checkUpdates(boolean manual) {
        if (updateChecking || (updatePrompt != null && updatePrompt.isShowing())) return;
        if (settings.repository().isEmpty()) {
            if (manual) message("Ayarları kaydedip GitHub depo adını girin.", true);
            return;
        }
        updateChecking = true;
        jobs.execute(() -> {
            try {
                Updates.Release release = updates.find();
                handler.post(() -> {
                    updateChecking = false;
                    if (!visible || isFinishing()) return;
                    if (release != null) {
                        updatePrompt = new AlertDialog.Builder(this).setTitle("Yeni güncelleme bulundu")
                            .setMessage("Sürüm " + release.version)
                            .setNegativeButton("Daha Sonra", null)
                            .setPositiveButton("İndir ve Güncelle", (dialog, which) ->
                                task("APK indiriliyor…", () -> updates.download(release),
                                    file -> updates.offerInstall(file), false))
                            .show();
                    } else if (manual) message("Kurulu sürüm " + BuildConfig.VERSION_NAME + ". Daha yeni yayımlanmış sürüm yok.", false);
                });
            } catch (Exception error) {
                handler.post(() -> { updateChecking = false; if (manual && visible) message(errorText(error), true); });
            }
        });
    }


    private void employees() {
        screen("employees", "Personel Listesi", this::home, false);
        String bearer = token;
        task("Personel listesi yükleniyor…", () -> api.array("/v1/admin/employees", bearer), rows -> {
            if (rows.length() == 0) note("Henüz personel kaydı yok.");
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                int id = row.getInt("id");
                String name = row.optString("fullName");
                button(name + " · " + row.optString("employeeNumber"), false,
                    () -> report(id, LocalDate.now(TURKEY)));
            }
        }, true);
    }

    private void createEmployee() {
        screen("newEmployee", "Personel Oluştur", this::home, false);
        EditText number = field("Personel numarası", "", TEXT);
        EditText name = field("Ad soyad", "", TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        EditText date = field("İşe giriş tarihi (YYYY-MM-DD)", LocalDate.now(TURKEY).toString(), TEXT);
        EditText username = field("Kullanıcı adı", "", TEXT);
        EditText temporary = field("Geçici parola", "", PASS);
        button("Personeli Kaydet", true, () -> {
            try {
                JSONObject body = ApiClient.json("employeeNumber", value(number).trim(), "fullName", value(name).trim(),
                    "hireDate", LocalDate.parse(value(date).trim()).toString(), "username", value(username).trim(),
                    "temporaryPassword", value(temporary));
                String bearer = token;
                task("Personel kaydediliyor…", () -> api.object("POST", "/v1/admin/employees", body, bearer), response -> {
                    employees();
                    message("Personel hesabı oluşturuldu.", false);
                }, true);
            } catch (Exception error) { message(formError(error), true); }
        });
    }

    private void newTablet() {
        screen("newTablet", "Tablet Eşleştir", this::home, false);
        EditText name = field("Tablet adı", "", TEXT);
        button("Eşleştirme Anahtarı Oluştur", true, () -> {
            String deviceName = value(name).trim(), bearer = token;
            task("Tablet kaydediliyor…", () -> api.object("POST", "/v1/admin/devices",
                ApiClient.json("name", deviceName), bearer), response -> {
                showTabletKey(response.getString("key"));
            }, true);
        });
    }

    private void showTabletKey(String key) throws com.google.zxing.WriterException {
        if (!isTabletKey(key)) throw new IllegalArgumentException("API geçerli bir tablet anahtarı döndürmedi.");
        ImageView qr = new ImageView(this);
        qr.setImageBitmap(qrBitmap(TABLET_KEY_PREFIX + key));
        qr.setContentDescription("Tablet anahtarı QR kodu");
        qr.setAdjustViewBounds(true);
        qr.setMaxHeight(dp(280));
        qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Tablet anahtarı")
            .setMessage("Tablette Ayarlar → Tablet Anahtarı QR Kodunu Okut düğmesine basın ve kodu ön kameraya gösterin.")
            .setView(qr)
            .setPositiveButton("Anahtarı Kopyala", (window, which) -> {
                ClipboardManager clip = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                ClipData item = ClipData.newPlainText("Personel tablet anahtarı", key);
                if (Build.VERSION.SDK_INT >= 33) {
                    android.os.PersistableBundle extras = new android.os.PersistableBundle();
                    extras.putBoolean(ClipDescriptionCompat.SENSITIVE, true);
                    item.getDescription().setExtras(extras);
                }
                clip.setPrimaryClip(item);
            }).setNegativeButton("Kapat", null).create();
        if (dialog.getWindow() != null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }

    private static final class ClipDescriptionCompat {
        static final String SENSITIVE = "android.content.extra.IS_SENSITIVE";
    }

    private void report(Integer employee, LocalDate date) {
        Runnable back = employee == null ? this::home : this::employees;
        screen("report", "Çalışma ve İzin", back, false);
        button("Tarih Seç · " + date, false, () ->
            new DatePickerDialog(this, (picker, year, month, day) -> report(employee, LocalDate.of(year, month + 1, day)),
                date.getYear(), date.getMonthValue() - 1, date.getDayOfMonth()).show());
        String path = "/v1/report?date=" + date + (employee == null ? "" : "&employeeId=" + employee);
        String bearer = token;
        task("Rapor yükleniyor…", () -> api.object("GET", path, null, bearer), report -> {
            heading(report.optString("fullName"));
            JSONArray periods = report.getJSONArray("periods");
            for (int i = 0; i < periods.length(); i++) {
                JSONObject period = periods.getJSONObject(i);
                String label = period.optString("kind").equals("day") ? "Günlük" :
                    (period.optString("kind").equals("week") ? "Haftalık" : "Aylık");
                card(label + " · Net " + hours(period.optLong("netSeconds")),
                    period.optString("start") + " – " + period.optString("end") +
                    "\nBrüt " + hours(period.optLong("grossSeconds")) + " · Mola " + hours(period.optLong("breakSeconds")) +
                    (period.optInt("openShifts") > 0 ? " · " + period.optInt("openShifts") + " açık mesai" : ""));
            }
            heading("Giriş, Çıkış ve Mola");
            JSONArray shifts = report.getJSONArray("shifts");
            if (shifts.length() == 0) note("Seçilen dönemlerde mesai kaydı yok.");
            for (int i = 0; i < shifts.length(); i++) {
                JSONObject shift = shifts.getJSONObject(i);
                JSONArray breaks = shift.getJSONArray("breaks");
                StringBuilder detail = new StringBuilder("Giriş: ").append(when(shift, "startUtc"))
                    .append("\nÇıkış: ").append(shift.isNull("endUtc") ? "Henüz çıkış yapılmadı" : when(shift, "endUtc"));
                long pauses = 0;
                for (int j = 0; j < breaks.length(); j++) {
                    JSONObject b = breaks.getJSONObject(j);
                    long used = elapsedSeconds(b, "startUtc", "endUtc");
                    pauses += used;
                    detail.append("\n\n").append(j + 1).append(". mola · ").append(hours(used))
                        .append("\nBaşlangıç: ").append(when(b, "startUtc"))
                        .append("\nBitiş: ").append(b.isNull("endUtc") ? "Devam ediyor" : when(b, "endUtc"));
                }
                long gross = elapsedSeconds(shift, "startUtc", "endUtc");
                if (breaks.length() == 0) detail.append("\nMola kaydı yok");
                detail.append("\n\nToplam mola: ").append(hours(pauses))
                    .append("\nBrüt mesai: ").append(hours(gross))
                    .append("\nNet çalışma: ").append(hours(Math.max(0, gross - pauses)));
                card(shift.isNull("endUtc") ? "Devam eden mesai" : "Tamamlanan mesai", detail.toString());
            }

            heading("İzinler");
            note("Yıllık izin bakiyesi " + report.optString("annualLeaveBalance", "0") + " gün");
            if (employee != null && admin) {
                button("İzin Kaydı Oluştur", false, () -> createLeave(employee, date));
                button("Yıllık İzin Hakkı Ekle", false, () -> grantLeave(employee, date));
            }
            JSONArray leave = report.getJSONArray("leave");
            if (leave.length() == 0) note("Seçilen dönemlerde izin kaydı yok.");
            for (int i = 0; i < leave.length(); i++) {
                JSONObject day = leave.getJSONObject(i);
                String state = day.optString("status");
                String label = state.equals("ONAYLI") ? "Onaylı" : state.equals("IPTAL") ? "İptal" : "Onay bekliyor";
                card((day.optString("type").equals("YILLIK") ? "Yıllık izin" : "Günlük izin") + " · " + label,
                    day.optString("startDate") + " – " + day.optString("endDate") + " · " + day.optString("days") + " gün" +
                    (day.optBoolean("deductsAnnual") ? "\nYıllık izin bakiyesinden düşülür." : ""));
                if (employee != null && admin) {
                    long id = day.getLong("id");
                    if (state.equals("BEKLIYOR")) button("İzni Onayla", false, () -> updateLeave(employee, date, id, false));
                    if (!state.equals("IPTAL")) button("İzni İptal Et", false, () ->
                        new AlertDialog.Builder(this).setTitle("İzin iptal edilsin mi?")
                            .setNegativeButton("Vazgeç", null)
                            .setPositiveButton("İptal Et", (d, w) -> updateLeave(employee, date, id, true)).show());
                }
            }
        }, true);
    }

    private void card(String title, String details) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(13), dp(11), dp(13), dp(11));
        container.setBackground(rounded(Color.WHITE, 10));
        container.addView(text(title, 16, INK, true));
        if (!details.isEmpty()) {
            TextView second = text(details, 14, MUTED, false);
            second.setPadding(0, dp(4), 0, 0);
            container.addView(second);
        }
        add(container, 2, 8);
    }

    private static String when(JSONObject item, String key) {
        if (item.isNull(key)) return "Açık";
        String datetime = item.optString(key);
        try { return WHEN.format(Instant.parse(datetime)); }
        catch (Exception ignored) { return datetime; }
    }

    private static long elapsedSeconds(JSONObject row, String from, String to) {
        try {
            Instant start = Instant.parse(row.getString(from));
            Instant end = row.isNull(to) ? Instant.now() : Instant.parse(row.getString(to));
            return Math.max(0, java.time.Duration.between(start, end).getSeconds());
        } catch (Exception ignored) { return 0; }
    }

    private static String hours(long seconds) {
        long minutes = seconds / 60;
        return minutes / 60 + " sa " + minutes % 60 + " dk";
    }

    private void createLeave(int employee, LocalDate date) {
        screen("newLeave", "İzin Kaydı", () -> report(employee, date), false);
        EditText first = field("Başlangıç (YYYY-MM-DD)", date.toString(), TEXT);
        EditText last = field("Bitiş (YYYY-MM-DD)", date.toString(), TEXT);
        EditText days = field("İzin günü", "1", NUM | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        EditText description = field("Açıklama", "", TEXT);
        CheckBox annual = new CheckBox(this);
        annual.setText("İzin türü yıllık izin");
        add(annual, 2, 4);
        CheckBox deduct = new CheckBox(this);
        deduct.setText("Yıllık izin bakiyesinden düş");
        add(deduct, 2, 7);
        button("Onaya Gönder", true, () -> {
            try {
                JSONObject body = ApiClient.json("employeeId", employee, "type", annual.isChecked() ? "YILLIK" : "GUNLUK",
                    "startDate", LocalDate.parse(value(first).trim()).toString(), "endDate", LocalDate.parse(value(last).trim()).toString(),
                    "days", decimal(days), "deductAnnual", deduct.isChecked(), "note", value(description).trim());
                String bearer = token;
                task("İzin kaydediliyor…", () -> api.object("POST", "/v1/admin/leave", body, bearer),
                    ignored -> report(employee, date), true);
            } catch (Exception error) { message(formError(error), true); }
        });
    }

    private void grantLeave(int employee, LocalDate date) {
        screen("grantLeave", "Yıllık İzin Hakkı", () -> report(employee, date), false);
        EditText days = field("Eklenecek gün", "", NUM | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        EditText description = field("Açıklama", "", TEXT);
        button("İzin Hakkını Kaydet", true, () -> {
            try {
                JSONObject body = ApiClient.json("employeeId", employee, "type", "HAK",
                    "days", decimal(days), "note", value(description).trim());
                String bearer = token;
                task("İzin hakkı kaydediliyor…", () -> api.object("POST", "/v1/admin/annual-leave", body, bearer),
                    ignored -> report(employee, date), true);
            } catch (Exception error) { message(formError(error), true); }
        });
    }

    private void updateLeave(int employee, LocalDate date, long id, boolean cancel) {
        String path = "/v1/admin/leave/" + id + (cancel ? "/cancel" : "/approve"), bearer = token;
        task("İzin kaydı güncelleniyor…", () -> api.object("POST", path, null, bearer),
            ignored -> report(employee, date), true);
    }

    private static double decimal(EditText input) {
        double parsed = Double.parseDouble(value(input).trim().replace(',', '.'));
        if (!Double.isFinite(parsed)) throw new NumberFormatException();
        return parsed;
    }

    private String formError(Exception error) {
        if (error instanceof java.time.format.DateTimeParseException) return "Tarihi YYYY-MM-DD biçiminde girin.";
        if (error instanceof NumberFormatException) return "Geçerli bir gün miktarı girin.";
        return errorText(error);
    }
}
