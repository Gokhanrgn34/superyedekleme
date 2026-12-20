# Süper Yedekleme

Bu uygulama Gökhan Ergün tarafından yapılmıştır.

Android yedekleme uygulaması: uygulamalar, mesajlar, kişiler, arama kayıtları, takvim ve fotoğrafları
yedekler / geri yükler, Google Drive'a yükler ve seçilen saatlerde otomatik çalışır.

**APK indirme:** https://github.com/Gokhanrgn34/superyedekleme/releases/latest/download/SuperYedekleme.apk

Her `main` dalına gönderimde GitHub Actions APK'yı derler ve bu bağlantıyı günceller.

## Google Drive kurulumu (bir kere yapılır)

Google, uygulamaların kullanıcı hesabıyla Drive'a yazabilmesi için bir "OAuth istemcisi" kaydı ister.
Bu kayıt ücretsizdir ve yalnızca sahibi (sen) tarafından yapılabilir:

1. https://console.cloud.google.com adresine Google hesabınla gir, yeni proje oluştur (ör. SuperYedekleme).
2. **API'ler ve Hizmetler > Kitaplık** > "Google Drive API" > **Etkinleştir**.
3. **API'ler ve Hizmetler > OAuth izin ekranı**: Kullanıcı türü **Harici**, uygulama adı Süper Yedekleme, e-posta olarak kendi adresin. 
   Kapsamlar adımında `.../auth/drive.file` kapsamını ekle. Sonra **Uygulamayı yayınla** (Publish app) ile "Üretimde" durumuna al
   (drive.file hassas olmayan bir kapsamdır, doğrulama gerekmez; "Test" durumunda kalırsa giriş 7 günde bir düşer).
4. **API'ler ve Hizmetler > Kimlik bilgileri > Kimlik bilgileri oluştur > OAuth istemci kimliği**: Uygulama türü **Android**
   - Paket adı: `com.gokhan.superyedekleme`
   - SHA-1 parmak izi: `B4:40:C7:EE:FF:74:CF:9A:18:7D:0D:31:EC:B7:1B:FC:B9:8A:78:5A`
5. Uygulamada **Ayarlar > Google hesabı ve Drive klasörü > Google hesabı seç** ile giriş yap.

Kod içine anahtar yazmak gerekmez; Android istemcisi paket adı + imza ile eşleşir.
