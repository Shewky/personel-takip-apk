# Personel Takip Android

Telefon ve tablet aynı APK’yı kullanır. Android 8.0 ve üzeri hedeflenmiştir. Windows’taki Personel API ile varsayılan bağlantı adresi `https://192.168.1.254:8443` olur.

## GitHub’da test APK’sı

ZIP’in içindeki `Android` klasörünü ve `.github/workflows/personel-android.yml` dosyasını mevcut deponun köküne ekleyin. Önceki Personel API kaynakları ve iş akışı aynı depoda bulunabilir. **Actions → Personel Android → Run workflow** çalıştırıldığında test APK’sı **PersonelTakip-test** çıktısına eklenir.

Yerelde JDK 17, Android SDK 35 ve Gradle 8.11.1 ile çalıştırılabilir.

    gradle -p Android :app:assembleDebug

## Telefon ve tablet kurulumu

1. HTA’nın API kurulumunda oluşan `C:\Program Files\PersonelTakip\PersonelApi.cer` dosyasını her cihaza kopyalayın. Uygulamanın sağ üstündeki **Ayarlar → API Sertifikası Seç** düğmesiyle bu dosyayı seçin. API adresi farklıysa sertifikada bulunan IP veya sunucu adıyla değiştirip ayarları kaydedin.
2. Yönetici, kurulum ilk kez yapıldıysa `admin / admin` ile giriş yapar ve geçici parolayı değiştirir. **Personel Oluştur** ekranından personel hesabı açar. Personel de ilk girişte parolasını değiştirir.
3. Yönetici **Tablet Eşleştir** ekranından cihaz anahtarı alır. Tablet ayarına anahtarı girip **Açılışta tablet okutucuya geç** seçeneğini açın.
4. Personel telefonundan giriş, çıkış veya mola işlemini seçer. Ekrandaki kod süre doldukça yenilenir. Tablet ön kamerayla, HTA ise USB okuyucuyla aynı kod biçimini okuyabilir. QR kodu bir kez kullanılabilir.
5. **Çalışma ve İzin** ekranında tarih seçerek günlük, haftalık ve aylık süreler, mesai, molalar ve izinler görüntülenir. Yönetici bir personel seçerek izin kaydı açabilir, onaylayabilir veya iptal edebilir.

## APK güncellemesi

Otomatik güncelleme kontrolü, uygulamanın GitHub deposunda herkese açık Android Releases üzerinden çalışır. İlk kurulumda da güncellemelerde de aynı imzalı APK zincirini kullanın. Test paketinin imzası imzalı sürümden farklı olabilir.

GitHub’da **Settings → Secrets and variables → Actions** altında aşağıdaki değerleri tanımlayın.

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

Aynı anahtarı saklayın ve tüm sürümlerde koruyun. Örneğin `android-v0.1.0` etiketi imzalı APK ve güncelleme bilgisini yayımlar. Bir sonraki sürüm için `android-v0.1.1` kullanılabilir. Uygulama açılışta yeni sürüm kontrolü yapar. İndirmeden sonra paket adı, sürüm, imza ve APK özeti kontrol edilir. Android kurulumu kullanıcı onayıyla tamamlar. HTTPS sertifikası ve API ayarları paket güncellemelerinde uygulama verisinde kalır.
