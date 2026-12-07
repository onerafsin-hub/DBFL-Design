# DBDFL Design

Samsung Galaxy Tab S10 FE (10.9", 2304×1440, 90 Hz) ve S Pen odaklı, **%100 çevrimdışı**, reklamsız, aboneliksiz ve hesap gerektirmeyen profesyonel dijital çizim ve tasarım uygulaması.

## Öne Çıkan Özellikler

- **Düşük Gecikmeli S Pen Motoru:** `GLFrontBufferedRenderer` + `MotionEventPredictor`, `getHistorical*` örnekleme, basınç (`AXIS_PRESSURE`), eğim (`AXIS_TILT`), yön (`AXIS_ORIENTATION`), hover boyut önizleme imleci, avuç içi reddi ve yan tuş (`BUTTON_STYLUS_PRIMARY`) geçici aracı.
- **Kişiselleştirilebilir Kontrol:** Sürüklenebilir basınç eğrisi editörü, basınç kalibrasyonu, 2/3/4 parmak dokunma kısayolları, Procreate tarzı yüzen boyut/opaklık kaydırıcıları, S Pen uzun basma radyal menü, sağ/sol el modu ve odak modu (`Tab`).
- **Fırça ve Çizim Araçları:** 11 yerleşik fırça + Fırça Stüdyosu (`.dbrush` içe/dışa aktarma), Sabitleyici, StreamLine, İp Modu, QuickShape (çizgi/daire/elips/dikdörtgen/çokgen), Silgi, Smudge, Bulanıklaştırma, Tolerans + Boşluk Kapatmalı Doldurma Kovası, 4 Gradyan, Büyüteçli Damlalık, 6 Seçim aracı, Mesh Warp Dönüştürme, Liquify, Perspektif (1-2-3 nokta), İzometrik ızgara, Simetri/Kaleydoskop ve yüzen Referans Penceresi.
- **Katman ve Renk Stüdyosu:** 26 karıştırma modu, klasörler, alfa kilidi, kırpma maskesi, katman maskesi, referans katmanı, metin/ayarlama/dolgu katmanları; HSV renk çarkı, RGB/HSB/HEX/CMYK, 4 renk uyumu, görselden palet çıkarma ve `.gpl` / `.ase` / `.aco` desteği.
- **Dosya Formatları ve Güvenlik:** `.dbdfl` proje paketi (ZIP + manifest + katman PNG'leri), otomatik kayıt, son 10 sürüm geçmişi, çökme kurtarma, 30 günlük Çöp Kutusu, PNG/JPG/WEBP/PDF dışa aktarma, tek ZIP tam yedekleme ve isteğe bağlı **AES-256-GCM + PBKDF2-HMAC-SHA256** (210.000 iterasyon) + `BiometricPrompt` proje şifreleme.
- **Çoklu Dil ve Tema:** Türkçe (varsayılan) ve İngilizce dil desteği; Açık, Koyu, AMOLED Siyah, Sistem teması ve Material You dinamik renk.

## Teknoloji Yığını

- **Dil & UI:** Kotlin, Jetpack Compose, Material Design 3
- **Mimari:** MVVM, Kotlin Coroutines & Flow, Navigation Compose
- **Veri & Depolama:** Room Database, Preferences DataStore, SAF / MediaStore / Photo Picker
- **Grafik & Giriş:** OpenGL ES 2.0 (`androidx.graphics:graphics-core`), `androidx.input:input-motionprediction`
- **Güvenlik:** AES-256-GCM, PBKDF2-HMAC-SHA256, Android Keystore, `androidx.biometric`

## Kurulum ve Derleme

1. Depoyu klonlayın:
   ```bash
   git clone <repo-url>
   cd <repo-folder>
   ```
2. Debug imzalama anahtarını hazırlayın (`.gitignore` içinde tutulduğu için klon sonrası bir kez oluşturulmalıdır):
   ```bash
   if [ -f debug.keystore.base64 ]; then
     base64 -d debug.keystore.base64 > debug.keystore
   else
     keytool -genkey -v -keystore debug.keystore -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
   fi
   ```
3. Birim testlerini çalıştırın ve debug APK derleyin:
   ```bash
   ./gradlew testDebugUnitTest assembleDebug
   ```

4. **Release APK ve GitHub Releases:**
   - GitHub'a `v1.0.0` gibi bir sürüm etiketi (`git tag v1.0.0 && git push origin v1.0.0`) gönderdiğinizde, GitHub Releases üzerinden yeni sürüm yayınladığınızda veya **Actions → Release APK → Run workflow** çalıştırdığınızda otomatik olarak **Release APK** (`DBDFL-Design-<tag>.apk`) derlenip GitHub Release dosyalarına eklenir.
   - Kalıcı kendi imzanızla Release APK üretmek için GitHub repo **Settings → Secrets and variables → Actions** altına isteğe bağlı olarak şu 3 gizli anahtarı ekleyebilirsiniz (eklenmezse CI geçici bir `upload` anahtarıyla imzalar):
     - `RELEASE_KEYSTORE_BASE64` (alias adı `upload` olan `.jks` dosyasının base64 çıktısı)
     - `STORE_PASSWORD`
     - `KEY_PASSWORD`

## S Pen Hava Hareketleri / Klavye Kısayolları

| Kısayol | İşlev |
| --- | --- |
| `Ctrl+Z` / `Ctrl+Y` | Geri Al / Yinele |
| `B` / `E` / `I` / `V` | Fırça / Silgi / Damlalık / Seçim |
| `Space` (basılı tut) | Geçici El Aracı (Kaydırma) |
| `[` / `]` | Fırça Boyutunu Küçült / Büyüt |
| `Ctrl+S` | Projeyi Kaydet |
| `Tab` | Odak Modunu Aç / Kapat |
| `Ctrl+0` | Tuvali Ekrana Sığdır |
