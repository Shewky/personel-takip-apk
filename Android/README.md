# Personel Takip Android

Telefon ve tablet aynı APK’yı kullanır. Android 8.0 ve üzeri hedeflenmiştir. Windows’taki Personel API ile varsayılan bağlantı adresi `https://192.168.1.254:8443` olur.

## GitHub’da test APK’sı

ZIP içindeki Android klasörünü ve .github/workflows/personel-android.yml dosyasını GitHub deposunun köküne ekleyin.

Yerelde JDK 17, Android SDK 35 ve Gradle 8.11.1 ile çalıştırılabilir.

    gradle -p Android :app:assembleDebug

## Cihaz açıldığında otomatik başlatma

Ayarlar’da tablet okutucu modunu seçin. **Cihaz açıldığında otomatik başlat** seçeneğini tablet anahtarını okutmadan önce işaretleyin. Kayıtlı tablette yönetici girişi yaparak seçeneği açıp **Ayarları Kaydet** düğmesine basın. Yeni tablet anahtarı alanını boş bırakın.

Normal tablette Android bir kez ana ekran seçimi ister. **Personel Takip** seçildiğinde yeniden başlatma sonrası ve Ana ekran tuşuyla okuyucu açılır. Seçim iptal edilirse kayıt korunur. Ayarları yeniden kaydederek seçimi tekrarlayabilirsiniz. İşletme tarafından yönetilen cihaz sahibi kurulumunda bu seçim otomatik yapılır. Android ekran kilidi kullanılıyorsa yeniden başlatma sonrasında kilidi açmak gerekebilir.

Kapatmak için aynı işareti kaldırıp kaydedin. Android sorarsa önceki ana ekran uygulamanızı seçin. Tablet modundan çıkmak da otomatik açılışı kapatır.

## Fiziki okuyucuyla kurulum

Kurulum ve tablet anahtarı düğmelerinin yanındaki **Fiziki okuyucu ile okut** seçeneği klavye modunda çalışan QR okuyucuları destekler. Açılan alana kodu okutun. Enter veya sayısal klavyedeki Enter otomatik onaylar. Okuyucu Enter göndermiyorsa **Onayla** düğmesini kullanın. Günlük personel okutma için tablet anahtarını okutmadan önce **Fiziki okuyucusu var** kutusunu işaretleyin.

## Telefon ve tablet kurulumu

1. Windows HTA içinde **Ayarlar → Cihaz Bağla** düğmesine basın ve doğru ağ adresini seçin. Telefon veya tablet aynı yerel ağdayken Android uygulamasında **Kurulum QR Kodunu Okut** düğmesine basın. Uygulama API adresini kaydeder ve Windows PC üzerinden aldığı HTTPS sertifikasını QR kodundaki SHA-256 parmak izi ile doğrular. Aynı sertifikayla adres değişirse önceden kayıtlı tablet anahtarı korunur. Sertifika değişirse cihazın tablet anahtarını tekrar girin.
2. Yönetici, kurulum ilk kez yapıldıysa `admin / admin` ile giriş yapar ve geçici parolayı değiştirir. **Personel Oluştur** ekranından personel hesabı açar. Personel de ilk girişte parolasını değiştirir.
3. Yönetici **Tablet Eşleştir** ekranından cihaz anahtarını ve QR kodunu alır. Tablette **Ayarlar** simgesini açıp yönetici hesabıyla doğrulanır. **Tablet Anahtarı QR Kodunu Okut** düğmesine basar ve anahtar QR kodunu ön kamerayla okutur. Tablet okutucu modu otomatik açılır ve varsayılan olarak dikey çalışır. Yatay görünüm için **Tablet ekranını yatay kullan** seçeneğini işaretleyin. Klavye gibi çalışan USB veya Bluetooth okuyucu kullanacaksanız, anahtarı okutmadan önce **Fiziki okuyucusu var** seçeneğini işaretleyin. Kayıtlı tablette bu seçeneği Ayarlar menüsünden değiştirip kaydedebilirsiniz.
4. Personel telefonundan giriş, çıkış veya mola işlemini seçer. Ekrandaki kod süre doldukça yenilenir. Tablet, seçilen ayara göre ön kamerayla veya fiziki okuyucuyla kodu alıp otomatik olarak sunucuya gönderir. HTA da aynı kodu USB okuyucudan alabilir. QR kodu bir kez kullanılabilir.
5. **Çalışma ve İzin** ekranında tarih seçerek günlük, haftalık ve aylık süreler, mesai, molalar ve izinler görüntülenir. Yönetici bir personel seçerek izin kaydı açabilir, onaylayabilir veya iptal edebilir.

## GitHub Releases

**Actions → Build & Release Personel Takip APK → Run workflow** seçin. Android klasörüne yapılan commit de iş akışını başlatır. Yeni APK için Gradle sürümünü artırın. Bu paketin sürümü 0.1.15, sürüm kodu 1016. Sonraki sürüm için Android/app/build.gradle dosyasında her iki değeri artırın (örneğin 0.1.16 ve 1017).

İlk çalıştırmada Actions, Android/personel-ci-test-signing.p12 dosyasını varsayılan dala kaydeder. Sonraki derlemelerde aynı test imzası kullanılır. Açık depodaki anahtar yalnızca test içindir. Üretim dağıtımı için özel bir anahtar kullanın.

Release, PersonelTakip.apk ve personel-android.json dosyalarını içerir. Kurulu APK farklı imzalıysa ilk geçişte uygulamanın yeniden kurulması gerekir.

## Web paneli ve Android 0.1.3

GitHub Actions üzerinden Android APK ve yeni Personel API paketini derleyin. Mesai durumuna göre değişen Android ana ekranı için önce API paketini güncelleyin.

1. Derlenen PersonelApi-win-x64 paketini açın ve aynı adlı klasörü Personel_Kurulum.hta dosyasının yanına koyun.
2. Güncel HTA içinde Ayarlar → API ve Web Panelini Güncelle düğmesini kullanın. Bu adım PersonelApi hizmetini kısa süreyle yeniden başlatır.
3. Ayarlar → Cihaz Bağla bölümündeki /panel adresini iPhone veya iPad üzerinde Safari ile açın. Cihaz ana bilgisayar ile aynı işletme ağında olmalıdır.

Safari, API adresiyle eşleşen ve cihazın güvendiği bir HTTPS sertifikası ister. Kurulu özel sertifikanız iOS üzerinde uygun bir güven profiliyle yüklenmiş olmalı ve tam güven açık olmalıdır. Kurumun geçerli HTTPS sertifikası ve sunucu adı varsa bu adres de kullanılabilir. Kamera okutması sırasında Safari kamera izni ister. Windows üzerindeki ana bilgisayarın genel sertifika dosyası C:\Program Files\PersonelTakip\PersonelApi.cer konumundadır. Özel anahtarı personele dağıtmayın.

Panelde personel girişi, parola değiştirme, mesai/mola QR işlemleri, kamera veya barkod okuyucuyla QR okutma, çalışma ve izin kayıtları ile yönetim ekranları bulunur. Kamera okutucusu için yönetimden alınan cihaz eşleştirme anahtarı gerekir.

## İşletme tableti ve Android 0.1.5

- Tablet anahtarını okutan Android cihaz doğrudan okuyucu moduna geçer. Sağ üst ayarlar simgesi için API üzerinden yönetici doğrulaması gerekir. Yönetici ayarlardaki tablet modunu kapatıp kaydederek normal ekrana dönebilir.
- Tam ekran kiosk kilidi için işletmeye ayrılmış tableti bir kez Android Cihaz Sahibi (Device Owner) olarak hazırlayın. Tablet başka bir kuruluş tarafından yönetiliyorsa önce mevcut yönetim durumunu kontrol edin. Android’in birincil kullanıcısında hesap veya mevcut cihaz sahibi varsa komut reddedilebilir. Cihazı sıfırlamak veri siler ve bu paket otomatik sıfırlama yapmaz.
- Google Android SDK Platform Tools ve bir USB bağlantısıyla yalnızca bu tableti bağlayın. USB hata ayıklamayı açın, bilgisayar için yetki verin ve APK’yı yükleyin. Ardından tablet seri numarasını doğrulayıp komutu çalıştırın.

~~~sh
adb devices -l
adb -s TABLET_SERI_NUMARASI shell dpm set-device-owner tr.interfon.personeltakip/.TabletPolicy
~~~

- Başarıdan sonra uygulamayı tablette açın ve gerekirse cihaz anahtarıyla eşleştirin. Uygulama kiosk kilidini etkinleştirir. Otomatik başlatma açıksa ana ekran olarak da kaydedilir. Bir defa yeniden başlatıp okutucunun otomatik açıldığını, Ana ekran ve Son kullanılanlar tuşlarının okutucudan çıkarmadığını kontrol edin. Ekran kilidi olan cihazlarda Android ilk açılışta kilit açılmasını isteyebilir. Pil tamamen bittiyse cihazın yeniden güç alıp Android’i başlatması gerekir.
- Yönetilen işletme tabletinde dağıtım için yalnızca işletmenin kontrol ettiği özel APK imza anahtarını kullanın. Açık test anahtarıyla imzalanmış mevcut kurulumla farklı bir imza arasında yerinde APK güncellemesi yapılamaz.
- Yeni Android sürümü görüldüğünde devam etmek için güncellenmesi gerekir. Son görülen zorunlu sürüm çevrimdışı da geçerlidir. İnternete erişilmeyen ve henüz zorunlu güncelleme görülmeyen bir açılışta son eşitlenen kayıtlar görüntülenebilir. Yönetilen tablet kurulumunu Android paket yükleyicisi arka planda tamamlar.
- Personelin son mesai özeti ve son alınan kendi raporu cihazda şifreli saklanır. Çevrimdışı görünümün tarihi ekranda belirtilir. Uygulama yeniden açılışta oturum ekranına dönmüşse **Son Kayıtlarımı Çevrimdışı Aç** seçeneği telefonun ekran kilidini kullanır. Bu seçenek için personele ait kayıtların önce eşitlenmiş olması gerekir. **Oturumu Kapat** bu kopyayı siler.

Android 0.1.6 sürümünde yeni yönetici hesabı, okutma yetkileri ve gün içi mesai sırası için güncel API paketini önce yükleyin.

Android 0.1.7 izin talepleri ve performans raporları için güncel API paketini kullanır. Güncelleme deposu GitHub Actions derlemesi sırasında uygulama paketine eklenir.

Android 0.1.10 ile yönetici hesabı oluştururken verilen mesai yetkisi, ilgili yöneticinin kendi giriş, çıkış ve mola QR kodlarını açar. İşletme tabletinde QR okutma tablet anahtarıyla çalışmaya devam eder.

Android 0.1.11 için güncel HTA ile API ve Web Panelini Güncelle işlemini uygulayın. Bu işlem görev ve mesaj tabloları için şemayı 2. sürüme yükseltir.

Android 0.1.12 için önce güncel HTA üzerinden API ve Web Panelini Güncelle işlemini çalıştırın. SQL şeması 3. sürüme yükselir. Ardından Bağlı Cihazlar → Yeni Ekle içinden Android veya web tarayıcılarını bağlayın. Günlük, haftalık ve aylık Excel raporları Performans Raporları bölümünden indirilebilir.

Android 0.1.13 ile bağlı cihaz ilk başarılı girişte kullanıcıya atanır. Başka kullanıcı için HTA kaydıyla yeniden bağlantı gerekir. Çalışma raporları XLS biçiminde indirilir. API güncellemesini güncel HTA ile uygulayın.
