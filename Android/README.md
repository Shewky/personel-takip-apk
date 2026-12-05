# Personel Takip Android

Telefon ve tablet aynı APK’yı kullanır. Android 8.0 ve üzeri hedeflenmiştir. Windows’taki Personel API ile varsayılan bağlantı adresi `https://192.168.1.254:8443` olur.

## GitHub’da test APK’sı

ZIP içindeki Android klasörünü ve .github/workflows/personel-android.yml dosyasını GitHub deposunun köküne ekleyin.

Yerelde JDK 17, Android SDK 35 ve Gradle 8.11.1 ile çalıştırılabilir.

    gradle -p Android :app:assembleDebug

## Telefon ve tablet kurulumu

1. Windows HTA içinde **Ayarlar → Cihaz Bağla** düğmesine basın ve doğru ağ adresini seçin. Telefon veya tablet aynı yerel ağdayken Android uygulamasında **Kurulum QR Kodunu Okut** düğmesine basın. Uygulama API adresini kaydeder ve Windows PC üzerinden aldığı HTTPS sertifikasını QR kodundaki SHA-256 parmak izi ile doğrular. Aynı sertifikayla adres değişirse önceden kayıtlı tablet anahtarı korunur. Sertifika değişirse cihazın tablet anahtarını tekrar girin.
2. Yönetici, kurulum ilk kez yapıldıysa `admin / admin` ile giriş yapar ve geçici parolayı değiştirir. **Personel Oluştur** ekranından personel hesabı açar. Personel de ilk girişte parolasını değiştirir.
3. Yönetici **Tablet Eşleştir** ekranından cihaz anahtarı alır. Tablet ayarına anahtarı girip **Açılışta tablet okutucuya geç** seçeneğini açın.
4. Personel telefonundan giriş, çıkış veya mola işlemini seçer. Ekrandaki kod süre doldukça yenilenir. Tablet ön kamerayla, HTA ise USB okuyucuyla aynı kod biçimini okuyabilir. QR kodu bir kez kullanılabilir.
5. **Çalışma ve İzin** ekranında tarih seçerek günlük, haftalık ve aylık süreler, mesai, molalar ve izinler görüntülenir. Yönetici bir personel seçerek izin kaydı açabilir, onaylayabilir veya iptal edebilir.

## GitHub Releases

**Actions → Build & Release Personel Takip APK → Run workflow** seçin. Android klasörüne yapılan commit de iş akışını başlatır. Yeni APK için Gradle sürümünü artırın. Bu paketin sürümü 0.1.3, sürüm kodu 1004. Sonraki sürüm için Android/app/build.gradle dosyasında her iki değeri artırın (örneğin 0.1.4 ve 1005).

İlk çalıştırmada Actions, Android/personel-ci-test-signing.p12 dosyasını varsayılan dala kaydeder. Sonraki derlemelerde aynı test imzası kullanılır. Açık depodaki anahtar yalnızca test içindir. Üretim dağıtımı için özel bir anahtar kullanın.

Release, PersonelTakip.apk ve personel-android.json dosyalarını içerir. Kurulu APK farklı imzalıysa ilk geçişte uygulamanın yeniden kurulması gerekir.

## Web paneli ve Android 0.1.3

GitHub Actions üzerinden Android APK ve yeni Personel API paketini derleyin. Mesai durumuna göre değişen Android ana ekranı için önce API paketini güncelleyin.

1. Derlenen PersonelApi-win-x64 paketini açın ve aynı adlı klasörü Personel_Kurulum.hta dosyasının yanına koyun.
2. Güncel HTA içinde Ayarlar → API ve Web Panelini Güncelle düğmesini kullanın. Bu adım PersonelApi hizmetini kısa süreyle yeniden başlatır.
3. Ayarlar → Cihaz Bağla bölümündeki /panel adresini iPhone veya iPad üzerinde Safari ile açın. Cihaz ana bilgisayar ile aynı işletme ağında olmalıdır.

Safari, API adresiyle eşleşen ve cihazın güvendiği bir HTTPS sertifikası ister. Kurulu özel sertifikanız iOS üzerinde uygun bir güven profiliyle yüklenmiş olmalı ve tam güven açık olmalıdır. Kurumun geçerli HTTPS sertifikası ve sunucu adı varsa bu adres de kullanılabilir. Kamera okutması sırasında Safari kamera izni ister. Windows üzerindeki ana bilgisayarın genel sertifika dosyası C:\Program Files\PersonelTakip\PersonelApi.cer konumundadır. Özel anahtarı personele dağıtmayın.

Panelde personel girişi, parola değiştirme, mesai/mola QR işlemleri, kamera veya barkod okuyucuyla QR okutma, çalışma ve izin kayıtları ile yönetim ekranları bulunur. Kamera okutucusu için yönetimden alınan cihaz eşleştirme anahtarı gerekir.
