# Personel Takip Android

Telefon ve tablet aynı APK’yı kullanır. Android 8.0 ve üzeri hedeflenmiştir. Windows’taki Personel API ile varsayılan bağlantı adresi `https://192.168.1.254:8443` olur.

## GitHub’da test APK’sı

ZIP’in içindeki `Android` klasörünü ve `.github/workflows/personel-android.yml` dosyasını mevcut deponun köküne ekleyin. Önceki Personel API kaynakları ve iş akışı aynı depoda bulunabilir. **Actions → Personel Android → Run workflow** çalıştırıldığında test APK’sı **PersonelTakip-test** çıktısına eklenir. Android dosyalarını veya Android iş akışı dosyasını GitHub üzerinden commit edince test derlemesi otomatik başlar. Elle başlatmak için iş akışı dosyasını deponun varsayılan dalında tutun.

Yerelde JDK 17, Android SDK 35 ve Gradle 8.11.1 ile çalıştırılabilir.

    gradle -p Android :app:assembleDebug

## Telefon ve tablet kurulumu

1. Windows HTA içinde **Ayarlar → Cihaz Bağla** düğmesine basın ve doğru ağ adresini seçin. Telefon veya tablet aynı yerel ağdayken Android uygulamasında **Kurulum QR Kodunu Okut** düğmesine basın. Uygulama API adresini kaydeder ve Windows PC üzerinden aldığı HTTPS sertifikasını QR kodundaki SHA-256 parmak izi ile doğrular. Aynı sertifikayla adres değişirse önceden kayıtlı tablet anahtarı korunur. Sertifika değişirse cihazın tablet anahtarını tekrar girin. İsterseniz Android ayarlarında .cer dosyasını elle seçmeye devam edebilirsiniz.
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


İlk kez imza anahtarı oluşturacaksanız JDK içindeki keytool ile oluşturabilirsiniz. İşlem parola isteyecek.

    keytool -genkeypair -v -keystore personel-release.p12 -storetype PKCS12 -alias personel -keyalg RSA -keysize 2048 -validity 10000

Windows PowerShell üzerinden dosyanın Base64 karşılığını panoya kopyalamak için aşağıdaki komutu çalıştırın. Panodaki değeri yalnızca ANDROID_KEYSTORE_BASE64 deposu sırrına yapıştırın.

    [Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path .\personel-release.p12).Path)) | Set-Clipboard

Alias alanına personel yazın. PKCS12 için aynı parola kullanıldıysa ANDROID_KEYSTORE_PASSWORD ve ANDROID_KEY_PASSWORD alanlarına aynı parolayı girin.

İlk imzalı sürüm için **Actions → Personel Android → Run workflow** bölümündeki **release_version** alanına örneğin **0.1.0** girin. Sonraki imzalı sürümlere **0.1.1**, **0.1.2** gibi artan numaralar verin. İş akışı seçili commit için Android etiketini oluşturur ve APK ile sürüm bilgisini **Releases** bölümünde yayımlar. Önceden oluşturduğunuz `android-v0.1.0` gibi bir etiketi göndererek de imzalı derleme başlatabilirsiniz. `release_version` alanı boş bırakılırsa **Artifacts** bölümüne test APK çıkar. Uygulama otomatik güncellemeleri **Releases** üzerinden kontrol eder.

Telefonunuza ilk kurulumda ve sonraki güncellemelerde aynı kalıcı anahtarla imzalanmış APK’yı yükleyin. GitHub çalıştırıcısının test anahtarı farklıysa Android onu imzalı sürümle yerinde güncelleyemez. İmzayı değiştirmek için eski test APK kaldırılırsa API adresi ve tablet anahtarı gibi uygulama ayarları yeniden girilir. SQL Server üzerindeki kayıtlar korunur.

Uygulama açılışta yeni sürüm kontrolü yapar. İndirmeden sonra paket adı, sürüm, imza ve APK özeti kontrol edilir. Android kurulumu kullanıcı onayıyla tamamlar. HTTPS sertifikası ve API ayarları paket güncellemelerinde uygulama verisinde kalır.
