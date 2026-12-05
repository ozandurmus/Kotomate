# Kotomate

Kotomate, **kişisel kullanım** için geliştirilen bir masaüstü oyun otomasyon aracıdır. Private server yöneticileri ve oyuncuların günlük görevleri (farm, potion otomasyonu, görev repeat) için tasarlanmıştır.

**USKO ile hiçbir resmi bağı yoktur.** Bu proje bağımsız bir geliştirici tarafından, kişisel interest ile geliştirilmekte ve kullanılmaktadır.

## Neden Kotomate?

Çoğu oyun otomasyon aracı **memory reading** (bellek okuma) veya **DLL inject** yaklaşımı kullanır — bu da XingCode 3 gibi anti-cheat sistemleri tarafından kolayca tespit edilir.

Kotomate **"non-invasive"** (sızdırmaz) bir strateji izler:

- **Görerek hareket eder**: Ekranı yakalar, görüntü analizine tabi tutar, karar verir. Oyunun içini okumaz.
- **Native input kullanır**: Tuş basışlarını ve mouse hareketlerini işletim sistemi seviyesinde gönderir. Gerçek bir klavye/fare gibi görünür.
- **DLL inject yok, bellek okuma yok**: Oyun procesine müdahale etmez. Sadece "dışarıdan" bakar ve tepki verir.

Bu yaklaşımla Kotomate, XingCode 3 gibi koruma sistemlerini **ypass edebilir**.

## Mimari

```
Capture → Vision → FSM (Decision) → Action → UI
```

1. **Capture** — Ekran çerçevelerini yakalar (ayarlanabilir aralık, varsayılan 100ms)
2. **Vision** — Şablon eşleme (OpenCV), HSV renk analizi, bar okuma, anchor tespiti
3. **FSM** — Durum makinesi (IDLE, MONITORING, ACTING, PAUSED) akışı yönetir
4. **Action** — Öncelikli kuyruk + tekrar önleme, tek tüketici (sanal iş parçacığı)
5. **UI** — JavaFX canlı durum paneli

## Modüller

| Modül | Açıklama |
|---|---|
| **kotomate-core** | FSM, Snapshot, Event, ActionQueue, Yapılandırma, Günlük (0 bağımlılık) |
| **kotomate-vision** | TemplateMatcher (OpenCV), AnchorMatcher, BarReader, HsvAnalyzer, Debouncer |
| **kotomate-input** | KeyCode enum, InputProvider arayüzü, RobotInputProvider, NativeHookProvider |
| **kotomate-modules** | AutomationModule arayüzü, PotionModule (bar izleme), MageFarmModule (görev otomasyonu) |
| **kotomate-app** | JavaFX UI (Main, AppContext, MainWindow), Sanal iş parçacığı çalışanları |
| **kotomate-test** | FrameReplayer, MockCaptureSource, FSM unit testleri |

## Gereksinimler

- **Java 21** (Temurin, Amazon Corretto veya Oracle JDK)
- **Maven 3.9+**

## Kurulum ve Derleme

```bash
# Tüm modülleri derle
mvn clean compile

# Testlerle derle
mvn clean test

# Paketle (fat JAR oluşturur)
mvn clean package
```

## Çalıştırma

Adım adım kurulum, kalibrasyon ve test planı için: **[docs/USER_GUIDE.md](docs/USER_GUIDE.md)**.

```bash
# Derle (testlerle) ve fat JAR üret
mvn clean package

# macOS: başlatıcı (JAR yoksa önce derler)
./run_kotomate.command

# Herhangi bir OS: doğrudan JAR
java -jar kotomate-app/target/kotomate-app-0.1.0-SNAPSHOT.jar
```

- **macOS uygulaması (.app):** `jpackage --type app-image --name Kotomate --app-version 1.0.0 --input <jar klasörü> --main-jar kotomate-app-0.1.0-SNAPSHOT.jar --main-class com.kotomate.app.Launcher --dest dist`
- **Windows taşınabilir EXE:** GitHub Actions `Windows Portable EXE` iş akışı `Kotomate-Windows-x64.zip` üretir (Java gömülü, kurulum gerekmez). Elle tetiklemek için: `gh workflow run release-windows.yml --ref <dal>`.
- JavaFX sürümü **21 LTS**'tir; JavaFX 22+ sürümleri Java 22+ çalışma zamanı ister ve Java 21 ile açılmaz.

## Yapılandırma

### `config.properties` (kök dizin)

```properties
# Çerçeve yakalama aralığı (milisaniye)
poll.interval.ms=100

# Eylem kuyruğu maksimum boyutu
action.queue.max.size=50
```

### `product.properties` (kök dizin)

```properties
# Uygulama adı (pencere başlığına yansır)
product.name=Kotomate

# Alt başlık
product.tagline=Personal game automation system

# Logo dosyası (isteğe bağlı)
product.logo=logo.png

# Versiyon
product.version=0.1.0-SNAPSHOT
```

## Mimari Detaylar

### Durum Makinesi (FSM)

```
IDLE ───(Run)──→ MONITORING ───(ActionQueued)──→ ACTING ───(ActionCompleted)──→ MONITORING
                                │
                                ├──Pause──→ PAUSED ───(Resume)──→ MONITORING
                                │
                                └──(Frame/Anchor/Template/Bar)──→ MONITORING (IDLE'dan)
```

Durumlar: `IDLE`, `MONITORING`, `ACTING`, `PAUSED`.

### Eylem Kuyruğu

- **Öncelik sıralı** (daha yüksek sayı = öncelikli)
- **Tekrar önleme** (aynı ID'de eylem varsa eski silinir)
- **Tek tüketici** (sanal iş parçacığı), maksimum boyut limitli

### Görsel İşleme (OpenCV / bytedeco)

Kotomate, **bytedeco OpenCV** (C++ OpenCV'nin Java wrapper'ı) kullanarak:

- **Template Matching**: Şablon görseli ile ekranı eşleştirir
- **HSV Analiz**: Renk uzayında bar/çubuk doluluk oranı okur
- **Anchor Deteksi**: Belirli alanlardaki renk yoğunluğunu analiz eder

### Native Input (jnativehook)

Tuş basışlarını ve mouse hareketlerini **işletim sistemi seviyesinde** gönderir:

```java
// NativeHookProvider ile gerçek input gibi gönder
NativeHookProvider input = new NativeHookProvider();
input.tap(KeyCode.Q);  // Q tuşuna bas ve bırak
```

## Testler

```bash
# FSM unit testleri (14 test)
mvn test -pl kotomate-test
```

14 birim test, FSM durum geçişlerini kapsar.

## Kopyası

Bu proje kişisel amaçlarla geliştirilmektedir. USKO ile resmi bir bağı yoktur.

---

*Built with Java 21 + Maven + JavaFX + OpenCV (bytedeco) + jnativehook*
