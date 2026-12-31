# FocusGuard — AGENTS.md

> Bu dosya `focusguard` projesi için Antigravity tarafından otomatik keşfedilen kalıcı bağlam ve çalışma kuralları dosyasıdır (`FOCUSGUARD_CONTEXT.md` dosyasının yerini alır). **Hiçbir şifre, keystore veya secret içermez.**

---

## 1. Oturum Başlangıcı ve Otomatik Güncelleme Kuralı (ZORUNLU)

### Her yeni sohbet / oturum başladığında:
1. Repo tek-dal (single-branch) olarak yalnızca `main` refspec'i ile klonlanabilir. Çalışmaya başlamadan önce **ilk iş** `dev` dalını çekip geçiş yap:
   ```bash
   git fetch origin dev:refs/remotes/origin/dev && git checkout -B dev origin/dev
   ```
   *(Genel refspec ayarlıysa `git fetch origin && git checkout -B dev origin/dev` de çalışır.)*
2. `/home/antigravity/upload/AGENTS.md` dosyası mevcutsa repo içindeki `AGENTS.md` ile karşılaştır; daha güncel olanı esas al.
3. `main` dalına doğrudan geliştirme veya push **yapma** (`.github/workflows/release.yml`, `main` push'larında otomatik GitHub Release oluşturur).

### Her kodlama, hata düzeltme veya sürüm oturumunun sonunda:
1. Bu `AGENTS.md` dosyasını otomatik olarak güncelle:
   * En güncel sürüm (`versionCode` / `versionName`) ve commit hash'i,
   * Yapılan mimari / kural / UI değişiklikleri,
   * Yeni `SharedPreferences` anahtarları veya tanılama alanları,
   * Yeni eklenen APK dosyası ve SHA-256 özeti (varsa),
   * Açık konular ve cihaz testi bekleyen maddeler.
2. Güncellenmiş `AGENTS.md` dosyasını `dev` dalına commit + push et.
3. Proje içindeyse `/home/antigravity/aysfshn/focusguard/AGENTS.md` dosyasını `attach_project_resource` (`type="user/file"`, `display_name="AGENTS.md"`) ile proje kaynağı olarak yeniden ekle ki sonraki sohbetler `main` dalında başlasa bile en güncel `AGENTS.md` dosyasını doğrudan görsün.

---

## 2. Repolar, Dallar ve Katkı Kuralları
* **Kendi forku (`origin`):** `https://github.com/aysfshn/focusguard` (public, varsayılan dal `main`)
* **Orijinal repo (`upstream`):** `https://github.com/TahaTvln01/focusguard`
* **Aktif geliştirme dalı:** **`dev`**
  * **`main`:** `c66a6f2` (upstream `v1.4.5`, henüz `dev` ile birleştirilmedi).
  * **`dev`:** `v1.4.7` (`versionCode 13`) — *(commit hash commit sonrası güncellenir)*.
* **Katkı kuralları (`CONTRIBUTING.md`):**
  * Yeni Android izni, harici kütüphane, internet erişimi veya veri toplama **eklenmez**.
  * Tüm UI tespit kuralları ve view ID/etiket sabitleri yalnızca `app/src/main/java/app/focusguard/Rules.java` içinde tutulur.
  * Geliştirmeler `dev` dalında yapılır (`main` yalnızca release içindir).

---

## 3. Hedef Cihaz ve HyperOS 3 / Android Notları
* **Cihaz:** Xiaomi 17T · **Yazılım:** HyperOS 3 · **Dil/Bölge:** Türkçe / Türkiye
* **Türkçe Yerel Ayar Uyarısı:** `İ`, `I`, `ı` harfleri için varsayılan `toLowerCase()` yerine `Rules.normTr()` kullan.
* **APK Kurulum Engeli (Çözüldü):**
  * Google Play Protect'in **Gelişmiş Dolandırıcılık Koruması**, `BIND_ACCESSIBILITY_SERVICE` içeren sideloaded APK'ları uyarı sormadan *"Uygulama yüklenmedi."* diyerek reddedebiliyor.
  * **Çözüm:** Kurulum sırasında **Play Store → Profil → Play Protect → ⚙️ → "Uygulamaları Play Protect ile tara"** geçici olarak kapatılıp APK kurulur, hemen ardından Play Protect tekrar açılır (veya PC'den `adb install`).
* **HyperOS 3 Erişilebilirlik İzinleri:**
  1. Önce **Erişilebilirlik → İndirilen uygulamalar → FocusGuard** içinden açmayı deneyip *"Kısıtlanmış ayar"* uyarısını tetikle.
  2. **FocusGuard → Uygulama bilgisi** (en altta veya sağ üst `⋮`) → **Kısıtlanmış ayarlara izin ver**.
  3. Erişilebilirlik ekranına dönüp **FocusGuard kullan** anahtarını aç (10 sn uyarıyı onayla).
  4. Arka planda kapanmaması için: **Otomatik başlatma: Açık**, **Pil tasarrufu: Kısıtlama yok**, **Son uygulamalar'da kilit (🔒)**.

---

## 4. Derleme ve İmzalama Kuralları (KRİTİK)
* **Paket / SDK:** `applicationId 'app.focusguard'`, `minSdk 29`, `compileSdk 35`, `targetSdk 35`, Java 11 uyumluluk, AGP `8.10.1`.
* **Gradle sürümü:** Proje **Gradle `8.14.3`** gerektirir. VM imajında sistem Gradle `8.8` kurulu olabilir; yerelde doğrulama için Gradle `8.14.3` veya `/opt/android-sdk/platforms/android-35/android.jar` ile `javac --release 11` derleme kontrolü yapılır (`local.properties` gitignore'dadır).
* **İmza şeması:** `app/build.gradle` içinde `enableV1Signing true`, `enableV2Signing true`, `enableV3Signing true` açık tutulmalıdır.
* **Kalıcı Release İmza Sertifikası:**
  * DN: `CN=FocusGuard, OU=aysfshn, O=aysfshn, L=Istanbul, ST=Istanbul, C=TR`
  * Algoritma: `SHA256withRSA` (2048-bit RSA, geçerlilik `2025-12-30` – `2053-05-17`)
  * Sertifika SHA-256: `43e6577a5033dac72ef3c8f6b904bc1f83f337e4ff7cec7dcdaf73efe01f8a43`
* **YENİ KEYSTORE ÜRETME!**
  * Bu anahtar `aysfshn/focusguard` reposunun **GitHub Actions Secrets** bölümüne (`KEYSTORE_B64`, `KEYSTORE_PASS`) kayıtlıdır.
  * Farklı anahtarla imzalanan APK telefonda kurulu FocusGuard'ın üzerine güncellenemez.
  * İmzalı APK üretmek için `dev` dalına pushlayıp `.github/workflows/release.yml` çalıştırılır ve `focusguard-apk` artifact'ı indirilir (`gh run download`). Ardından `apksigner verify --print-certs` ile SHA-256 doğrulanır.
  * Forkta GitHub Actions workflow'ları ilk kez çalıştırılmadan önce `https://github.com/aysfshn/focusguard/actions` sayfasından *"I understand my workflows, go ahead and enable them"* ile etkinleştirilmelidir.

---

## 5. Kod Tabanı Haritası ve `SharedPreferences` Anahtarları

### Dosyalar
* `app/src/main/java/app/focusguard/Rules.java` — Tüm UI tespit kuralları (Instagram & YouTube sekme, pager, `pageKey`, `isFullScreen`, `normTr`, Shorts raf `⋮` butonu `findShortsShelfAction`, menüdeki "Daha az Shorts göster" `findFewerShortsItem`).
* `app/src/main/java/app/focusguard/GuardService.java` — Erişilebilirlik servisi; ön plan ekran süresi takibi (15 sn periyodik flush), HyperOS pencere yedeği (`getWindows()`), mola / hedef / serbest mod, Reels/Shorts sekme yönlendirme, pager kaydırma engelleme, YouTube içinden açılan Short engelleme ve YouTube Ana Sayfa Shorts rafını otomatik gizleme durum makinesi.
* `app/src/main/java/app/focusguard/MainActivity.java` — Tek ayar ekranı, canlı servis durumu (`GuardService.running` + `liveDelta`), yardım pencereleri (`?`), anti-cheat onay penceresi ve kopyalanabilir Tanılama raporu.
* `app/src/main/java/app/focusguard/Overlay.java` — `TYPE_ACCESSIBILITY_OVERLAY` yuvarlak sayaç, mola/bilgi kartları ve isteğe bağlı gizlenen sayaç bildirimi.
* `app/src/main/java/app/focusguard/Store.java` — `SharedPreferences` dosya adları (`p` ayarlar, `s` çalışma durumu), varsayılanlar (`def()`), süre/bütçe yardımcıları.
* `app/src/main/java/app/focusguard/GateActivity.java` — Günlük hedef aşıldığında açılan onay kapısı ekranı.
* `app/src/main/java/app/focusguard/Ui.java` — Koyu tema yardımcı bileşenleri.
* `app/src/main/java/app/focusguard/Ring.java` — Günlük hedef halkası görünümü.
* `app/src/main/res/xml/a11y.xml` — Erişilebilirlik servisi yapılandırması (`flagReportViewIds|flagRetrieveInteractiveWindows`, `typeViewSelected`, dinamik `setServiceInfo()` kullanılmaz).

### Ayar Anahtarları (`Store.SETTINGS = "p"`)
* Genel: `notify_hidden` (varsayılan: `false`)
* Uygulama anahtarları (`ig`, `yt`): `<pfx>`, `<pfx>_break` (`false`), `<pfx>_goal` (`false`), `<pfx>_period_min`, `<pfx>_break_sec`, `<pfx>_goal_h`, `<pfx>_goal_m`, `<pfx>_free_sec`, `<pfx>_free_daily_min`
* Instagram akış: `ig_reels` (`true`), `ig_swipe` (`true`)
* YouTube akış:
  * `yt_shorts` (`true`) — Shorts sekmesini kapat
  * `yt_home_shorts` (`true`) — Ana ekranda Shorts rafını otomatik gizle (`⋮` → "Daha az Shorts göster")
  * `yt_inapp_shorts` (`true`) — YouTube içinden Short açmayı anında engelle (dışarıdan paylaşılan linklerde 1 Short izni korunur)
  * `yt_swipe` (`true`) — Short'ta sonrakine kaydırmayı engelle

---

## 6. Sürüm Geçmişi

### `v1.4.5` — Commit `c66a6f2` (`main` / upstream)
* Dışarıdan paylaşılan Shorts/Reels linkleri için düzeltmeler.

### `v1.4.6` — Commit `3d116ed` (`dev`, 31 Aralık 2026)
* HyperOS 3 ön plan takibi düzeltmesi (`getWindows()` yedeği, `400ms` `reenter`, `FLUSH_MS = 15000`, `fail() -> disableSelf()` ve `watchAll()` kaldırıldı).
* YouTube Shorts sekme/kaydırma tespit iyileştirmeleri (`sawNormal` + `tabTapped` + `LINK_WINDOW_MS`, `onScroll`, `CollectionItemInfo.rowIndex` / meta ID / `@handle` `pageKey`).
* `MainActivity` canlı durum göstergesi ve tek tıkla kopyalanabilir Tanılama penceresi eklendi.
* Proje kaynaklarındaki APK: `focusguard-aysfshn-v1.4.6.apk` (`versionCode 12`, SHA-256: `53450fe082abbdb9d87e27813341a46653f50bc41538c91332c428c7aff71d98`).

### `v1.4.7` — Commit `HEAD` (`dev`, 31 Aralık 2026)
* `app/build.gradle`: `versionCode 13`, `versionName '1.4.7'`.
* `Rules.java`:
  * Türkçe uyumlu küçük harf normalleştirici `normTr()`, tam ekran oynatıcı boyut kontrolü `isFullScreen()`.
  * YouTube Ana Sayfa Shorts rafı başlığını (filtre çipi satırını dışlayarak) ve sağ üst `⋮` / direkt gizle butonunu bulan `findShortsShelfAction()` eklendi.
  * Açılan alt menüde (ayrı pencere dahil) *"Daha az Shorts göster"* / *"Show fewer Shorts"* / *"30 gün boyunca gizle"* seçeneğini bulan (geri al / onay toast'larını dışlayan) `findFewerShortsItem()` eklendi.
* `GuardService.java`:
  * `yt_home_shorts`: YouTube Ana Sayfa açıldığında ve kaydırma durduktan sonra Shorts rafında `⋮` → *"Daha az Shorts göster"* akışını otomatik uygular (oturum başına en fazla 3 raf, bulunamazsa döngüye girmemek için oturumda durur ve açık menüyü kapatır).
  * `yt_inapp_shorts`: YouTube içinden tıklanan her Short oynatıcıyı anında geri kapatır; yalnızca dışarıdan (ör. WhatsApp) paylaşılan linklerde 1 Short izni korunur (`TYPE_VIEW_CLICKED` ile ayrım, `TYPE_VIEW_SELECTED` yanlış pozitifini önler).
  * Tanılama ekranına `YouTube raf: <durum>` satırı eklendi.
* `MainActivity.java`:
  * YouTube kartına `Ana ekranda Shorts rafını gizle` (`yt_home_shorts`) ve `YouTube içinden Short açmayı engelle` (`yt_inapp_shorts`) anahtarları ve yardım metinleri eklendi.
* `AGENTS.md`: Kalıcı proje bağlamı ve her oturum sonunda kendini güncelleme kuralı oluşturuldu.

---

## 7. Açık Konular / Sonraki Adımlar
1. GitHub Actions workflow'larının `aysfshn/focusguard` forkunda etkin olduğunu doğrulamak (`https://github.com/aysfshn/focusguard/actions`) ve `v1.4.7` imzalı APK'yı indirmek (SHA-256 sertifika doğrulaması ile).
2. Xiaomi 17T (HyperOS 3, Türkçe YouTube) üzerinde `v1.4.7` testi:
   * Ana ekranda Shorts rafının `⋮` → *"Daha az Shorts göster"* ile otomatik gizlenip gizlenmediği (çalışmazsa **Genel → Tanılama → Kopyala** çıktısındaki `YouTube raf:` satırını incele).
   * YouTube içinden tıklanan ilk Short'un anında kapanması ve WhatsApp linkinden gelen 1 Short'un çalışmaya devam etmesi.
3. Doğrulama sonrası istenirse `dev` → `main` birleştirmesi ve GitHub Release akışını test etmek.
