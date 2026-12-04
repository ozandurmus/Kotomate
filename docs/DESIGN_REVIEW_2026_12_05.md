# Kotomate Mimari İnceleme — 2026-12-05 (`main` @ `8aa9c6a`)

Hiçbir dosya oluşturmadım ve değiştirmedim; inceleme tamamen salt-okunur yapıldı.

**Özet:** Uygulama şu haliyle büyük olasılıkla açılmıyor. `modules.conf` okunurken `KeyCode.valueOf` patlıyor ve bu hata yakalanmıyor. Açılsa bile hiçbir aksiyon tetiklenmiyor: `Debouncer` taşma hatası ve Türkçe locale hatası buna yol açıyor. Bu hataların hiçbiri `CURRENT_STATE.md` içinde yok.

## 1. Mevcut Kod Tabanı Bulguları (Kritik Hatalar & Riskler)

### 🔴 P0 — Uygulamayı çalışmaz hale getirenler (CURRENT_STATE'te yok)

| # | Dosya:Satır | Bulgu |
|---|---|---|
| 1 | `kotomate-core/.../config/ModuleConfig.java:64-66` | `module TYPE NAME params…` biçiminde `parts[2]` NAME olarak tüketiliyor. Ama `modules.conf` satırlarında NAME alanı yok (`module potion 10 15 100 8 Q …`). Sonuç: `"10"` isim oluyor ve tüm parametreler bir sola kayıyor. |
| 2 | `kotomate-app/.../AppContext.java:183-186, 192-195` | Kayma yüzünden `KeyCode.valueOf("8")` ve `KeyCode.valueOf("5000")` → `IllegalArgumentException`. `catch` (`:163`) yalnızca `IOException` yakalıyor, bu yüzden **`AppContext` constructor'ı ve dolayısıyla `Main.start` çöküyor**. Ayrıca `default -> null` (`:197`) listeye `null` ekliyor ve `MainWindow:56` noktasında NPE oluşuyor. |
| 3 | `kotomate-vision/.../Debouncer.java:21-22` | `getOrDefault(key, Long.MIN_VALUE)` ile `nowMs - Long.MIN_VALUE` taşıyor ve negatif çıkıyor. İlk tetikleme `false` dönüyor ve hiçbir zaman kayıt yazılmıyor. **`Debouncer` hiçbir zaman `true` döndürmüyor**; `PotionModule` ve `MageFarmModule` asla aksiyon kuyruğa eklemiyor. |
| 4 | `kotomate-core/.../snapshot/SnapshotBuilder.java:46, 79` | `String.format("%.2f")` varsayılan locale'i kullanıyor. `tr_TR` ortamında `"0,30"` üretiyor, `parseDouble` NFE atıyor ve değer **her zaman 1.0** oluyor. Potion modülü Türkçe macOS'ta hiç tetiklenmez. Değer `double` olarak saklanmalı. |
| 5 | `AppContext.java:103` | `Paths.get(URI.create(url.getPath()))`: şemasız URI → `IllegalArgumentException` → yakalanıyor → `List.of()`. **IDE modunda template'ler hiç yüklenmiyor.** |
| 6 | `AppContext.java:107` + `:137` | Mutlak dosya sistemi yolları `getResourceAsStream` metoduna veriliyor (`prependPrefix=false`). Yol bulunamıyor ve template atlanıyor. |
| 7 | `AppContext.java:113-116` | `new JarFile("jar:file:/…jar")`: `jar:file:` öneki atılmamış → `FileNotFoundException`. **Fat JAR modunda da template yüklenmiyor.** |
| 8 | `AppContext.java:80` + `:151` → `VisionEngine.java:128` | `new VisionEngine(List.of(), List.of())` ardından `addTemplate` çağrılıyor → `UnsupportedOperationException`. #5-7 düzeltildiği anda constructor çöker. `VisionEngine():38` için de aynı durum geçerli. |
| 9 | `AppContext.java:150`, `:248` | Genişliği 500'den küçük her template `"farm_ready"` adını alıyor; `mana_bar` ve `enemy_marker` da farm tetikliyor. Farm template adı bir genişlik kuralından türetiliyor. |
| 10 | `AppContext.java:245` | `barRegion` yalnızca template varsa set ediliyor ve `(10,15,100,8)` değerinde sabit. `modules.conf` içindeki `barX/barY/barW/barH` parse edilip çöpe atılıyor (`:181-182`). Eşik `0.3` sabit (`:187`). |
| 11 | `CalibrationDialog.java:231` | `referenceFrames` değişmez bir liste (`TemplateLoader.toFrames → .toList()` / `List.of()`). `add` çağrısı → `UnsupportedOperationException`, FX thread'inde yakalanmıyor. |

### 🟠 Yarış koşulları ve FX thread ihlalleri

- `Main.java:53`: `subscribe(window::updateStatus)` çağrısı, `MainWorker` virtual thread'inden `statusLabel.setText` metodunu çağırıyor (`MainWindow.java:81-86`). Bu, AGENTS §4.3 ihlali (CURRENT_STATE #4 doğrulandı).
- `CalibrationDialog.java:174`: `captureSource.capture()` (Robot) FX thread'inde bloklayıcı çalışıyor. Ayrıca overlay görünürken alınan ekran görüntüsü overlay'in kendisini de içerebilir.
- `referenceFrames` iki thread arasında paylaşılıyor: `MainWorker:101` iterasyon yapıyor, `CalibrationDialog:231` ekleme yapıyor. Liste değiştirilebilir hale getirildiğinde `ConcurrentModificationException` riski doğar; `CopyOnWriteArrayList` gerekiyor.
- `VisionEngine.java:35, 54`: `analyze` metodu paylaşılan, volatile olmayan `barRegion` alanını değiştiriyor (gereksiz bir yan etki).
- `MainWorker.java:40`, `:41` ve `ActionWorker.java:21`: `frameIndex` ve `thread` alanları volatile değil, ama FX thread'inden okunuyor (`Main.java:33`).
- `MainWorker.stop()` ve `ActionWorker.stop()` metotlarındaki `join(3000)` FX thread'inde toplam 6 saniyeye kadar UI donmasına yol açabilir.
- `FSM.java:21`: `ActionQueued` olayı her durumdan `ACTING` durumuna geçiyor, `PAUSED` dahil. Ardından `ActionCompleted` → `MONITORING` geliyor. **Pause, kuyrukta bekleyen bir aksiyon tarafından eziliyor.** Bu, acil durdurma (emergency stop) tasarımını doğrudan bozar.
- `MainWorker.java:131`: Modüller FSM durumundan bağımsız değerlendiriliyor; `PAUSED` veya `IDLE` durumunda kapı (gating) yok. `RunRequested` ve `FrameCaptured` olayları hiç gönderilmiyor, bu yüzden Snapshot durumu hep `IDLE` kalıyor.
- Stop/start döngüsünde `ActionQueue` temizlenmiyor; eski aksiyonlar yeniden başlatmada ateşleniyor.

### 🟠 Native bellek ve kaynak sızıntıları

- `TemplateMatcher.java:46-50`: `DoublePointer` ×2, `Point` ×2 ve `Mat mask` try-with-resources dışında (CURRENT_STATE #2 doğrulandı). Ek olarak `:40` her template için tam karenin `BytePointer` kopyasını alıyor: N template, kare başına N × 1,5 MB native kopya demek.
- `FrameSaver.java:117, 129` ve `AppContext.java:105`: `Files.list(...)` stream'leri kapatılmıyor (dosya tanıtıcı sızıntısı).

### 🟠 Bozuk bağlantılar (wiring)

- `CalibrationDialog.java:57+88`: Aynı child iki kez ekleniyor → `IllegalArgumentException` (CURRENT_STATE #1 doğrulandı).
- `CalibrationDialog.java:42`: `parent` parametresi kullanılmıyor. `Main.java:43-50` içinde `getOverlay()` hiç sahneye eklenmiyor, yani **overlay hiçbir zaman görünmez**.
- `CalibrationDialog.java:168-181`: `cx = captureOffsetX + …` ekran koordinatı, ama kırpma bölgeye göreli karede yapılıyor. **Ofset iki kez uygulanıyor**, sonuç yanlış kırpma.
- `CalibrationDialog.java:83`: Çift tıklamanın ikinci basışı `startX/endX` değerlerini sıfırlıyor ve alan 0×0 oluyor. Pratikte onay hiçbir zaman çalışmıyor. Canvas'a arka plan görüntüsü de çizilmiyor; kullanıcı boş bir yüzeyde seçim yapıyor.
- `CalibrationDialog.java:231`: Kaydedilen kare `VisionEngine.templates` listesine eklenmiyor. İndeks eşleşmesi bozuluyor ve adı `"ref_i"` oluyor (`VisionEngine.java:97-98`).
- `VisionEngine.java:83`: `checkAnchors`, `expectedMeanValue` ve `tolerance` değerlerini yok sayıyor; sınır içindeki her anchor "hit" sayılıyor.
- `FrameSaver.java:20-21, 53-65`: Kayıt yolu CWD'ye göreli. Fat JAR'dan çalışırken rastgele bir dizinde `src/main/resources/templates` oluşturuyor. Ayrıca `:35` satırındaki `toLowerCase()` locale'e bağlı (Türkçe `I→ı`).
- `run_kotomate.command:39`: `--module-path ~/.m2/repository/org/openjfx` bir dizin ağacı, modül yolu olarak çalışmaz. Shaded JAR içinde `Main extends Application` → "JavaFX runtime components are missing" riski. Kullanıcıya özel mutlak yol da gömülü.

### 🟡 Ölü kod ve diğer riskler

- `MainWorker.java:111-120`: `anchorNames` hesaplanıyor ama hiçbir yerde kullanılmıyor (Snapshot'a gitmiyor).
- `ModuleConfig.java:74-76`: `modules()` kendini sonsuz özyinelemeyle çağırıyor → `StackOverflowError`. `:68` satırında öncelik sabit `10`. `ModuleDef.params` bir `String[]` (record eşitliği kimlik bazlı çalışıyor).
- `VisionEngine.VisionHit` (`:28`), `VisionEngine.analyze(frame, refs)` (`:65`), `FrameSaver.saveAndReference` (`:48`) ve `CalibrationDialog:211-214` (Alert) ölü kod. `:105` satırındaki Javadoc yanlış.
- `InputProvider.java:8-11`: `tap` metodunda press ile release arasında 0 ms var; oyunlar (DirectInput) bu basışları kaçırabilir.
- `NativeHookProvider` hiç kullanılmıyor (`Main.java:22`'de Robot sabit). `postNativeEvent` ile gönderme macOS'ta güvenilir değil.
- `HsvAnalyzer.java:44`: Hue aritmetik ortalaması kırmızıda (0/360 sarması) yanlış sonuç veriyor; dairesel ortalama gerekiyor.
- `ScreenCaptureSource` ve `RegionCaptureSource` %100 kopya kod. Piksel başına `getRGB` yavaş. macOS Retina'da Robot mantıksal çözünürlük döndürüyor; kalibrasyon ölçeği belirsiz kalıyor.
- `TM_CCOEFF_NORMED` tek renkli küçük template'lerde (8×8 / 16×16, `farm_ready` "yeşil piksel") dejenere sonuç verir; yanlış pozitif riski var.
- `ARCHITECTURE.md` `PriorityBlockingQueue` diyor, ama gerçekte `PriorityQueue` + monitor kullanılıyor. `Debouncer` vision modülünde ama vision ile ilgisi yok.
- CURRENT_STATE #7: `.gitignore` zaten girdiyi içeriyor; yapılması gereken yalnızca `git rm --cached kotomate-app/dependency-reduced-pom.xml`.

## 2. Wave 1 & Wave 2 Sabit Arayüz Sözleşmeleri (Frozen Contracts)

### (a) `VisionResult` ve `MainWorker` tek geçiş

```java
package com.kotomate.vision;

public record VisionResult(long frameTimestampMs,
                           Map<String, Double> bars,                     // Wave 1: tek anahtar "hp"
                           List<TemplateMatcher.Match> templateMatches,
                           List<AnchorMatcher.AnchorStats> anchorHits) {
    public VisionResult {
        bars = Map.copyOf(bars);
        templateMatches = List.copyOf(templateMatches);
        anchorHits = List.copyOf(anchorHits);
    }
    public OptionalDouble bar(String name);
    public Optional<TemplateMatcher.Match> bestMatch(String templateName); // max confidence
}

// VisionEngine — dönüş tipi değişir, imza korunur (yalnızca MainWorker etkilenir)
public VisionResult analyze(CapturedFrame frame, Region barRegion, List<CapturedFrame> referenceFrames);
// Yan etkisiz: this.barRegion'a yazmaz; anchors -> AnchorMatcher.matches(frame) ile filtrelenir.

// TemplateMatcher — kare başına tek src Mat
public Match match(CapturedFrame frame, CapturedFrame reference, String templateName); // korunur
Match match(Mat src, CapturedFrame reference, String templateName);                    // package-private
// DoublePointer/Point/Mat mask -> try-with-resources
```

`MainWorker.run()` döngüsü:

```java
VisionResult vr = visionEngine.analyze(frame, barRegion, referenceFrames);   // TEK geçiş
String found = farmTemplateName == null ? null
        : vr.bestMatch(farmTemplateName).map(TemplateMatcher.Match::templateName).orElse(null);
SnapshotBuilder b = SnapshotBuilder.frame(frameIndex, frame.width(), frame.height())
        .barFillRatio(vr.bar("hp").orElse(1.0)).templateHit(found)
        .state(fsm.current()).queuedActions(actionQueue.size());
for (var a : vr.anchorHits()) b = b.addAnchorHit(a.name());
```

Şu satırlar silinir: `MainWorker.java:98-120` (`visionEngine.match` ve `checkAnchors` ikinci çağrıları).

### (b) `CalibrationDialog` / `FrameSaver` / `MainWindow` FX-thread sözleşmesi

```java
// MainWindow — thread-agnostik, kendi içinde marshal eder (Main.java:53 değişmez)
public void updateStatus(Snapshot s);      // AtomicReference<Snapshot> ile birleştirme + tek Platform.runLater
public void onCalibrated(String name);     // Platform.isFxApplicationThread() ? apply : runLater
public StackPane getRoot();                // StackPane(VBox content) — overlay üstte katmanlanır

// CalibrationDialog — YALNIZCA FX thread; public metotlar assert Platform.isFxApplicationThread()
public CalibrationDialog(Pane parent, CaptureSource src, List<CapturedFrame> refs, Consumer<String> onCalibrated);
//   ctor: overlay = new Pane(); overlay.getChildren().add(canvas) TEK KEZ; parent.getChildren().add(overlay)
public void show();   // overlay gizli iken capture -> virtual thread; sonuç runLater ile canvas arka planı (WritableImage)
public void hide();
public record CalibrationResult(String name, int x, int y, int width, int height) {} // KARE-YEREL koordinatlar
//   map: fx = (int)(canvasX * frame.width() / canvas.getWidth()) — captureOffset EKLENMEZ
//   onay: çift tıklama yerine "Enter" tuşu veya "Kaydet" butonu

// FrameSaver — FX'e dokunmaz, FX thread'inde ÇAĞRILMAZ (virtual thread)
public static Path save(CapturedFrame frame, String name) throws IOException;  // Locale.ROOT, kaydedilen yolu döner
static Path templatesDir();   // -Dkotomate.templates.dir, varsayılan ~/.kotomate/templates (PO kararı)
public static List<String> listTemplates() throws IOException;                 // try (Stream<Path> s = Files.list(..))
```

Paylaşılan liste sözleşmesi: `AppContext.referenceFrames` bir `CopyOnWriteArrayList<CapturedFrame>` olmalı. Kalibrasyonla eklenen kare için `visionEngine.addTemplate(new TemplateDef(name, w, h))` de çağrılmalı; aksi halde indeks eşleşmesi bozuk kalır.

### (c) Wave 2 — `BarReader` HSV + çoklu bar `Snapshot`

```java
package com.kotomate.core.config;   // core: sıfır bağımlılık, vision tüketir
public record BarSpec(String name, int x, int y, int width, int height,
                      double hueMin, double hueMax,   // derece [0,360); hueMin > hueMax => sarma (HP: 340..20)
                      double satMin, double valMin) {
    public boolean contains(double h, double s, double v);
}

package com.kotomate.vision;
public double read(CapturedFrame frame, BarSpec spec);
//   Sütun bazlı: sütun dolu sayılır ⇔ piksellerin >=%50'si aralıkta; oran = soldan bitişik dolu sütun / width
@Deprecated public double read(CapturedFrame f, int x, int y, int w, int h);   // eski saturation>=0.15 davranışı
public VisionResult analyze(CapturedFrame frame, List<BarSpec> bars, List<CapturedFrame> refs);

package com.kotomate.core.snapshot;
public record Snapshot(long timestampMs, int frameIndex, int width, int height, FSMState state,
                       Map<String, Double> bars, String lastAnchor, String lastTemplate, int queuedActions) {
    // compact: bars = Map.copyOf(bars); her değer [0,1]
    public OptionalDouble bar(String name);
    public double barFillRatio() { return bar("hp").orElse(1.0); }   // geriye uyumluluk (MainWindow / testler)
}
SnapshotBuilder bar(String name, double ratio);   // double saklar, String.format YOK
Event.BarRead(String barName, double fillRatio);
PotionModule(InputProvider in, String barName, double lowThreshold, KeyCode key, long debounceMs, int priority);
// action id: "potion-" + barName + "-" + key
```

Önerilen `modules.conf` dilbilgisi (`key=value`):

```text
bar hp 10 15 100 8 hue=340..20 sat=0.35 val=0.25
module potion hp_pot bar=hp threshold=0.3 key=Q debounce=2000 priority=20
```

### (d) Wave 2 — `InputProvider` zamanlama ve hotkey

```java
package com.kotomate.input;
public record KeyTiming(Duration holdMin, Duration holdMax) {          // validate: 0 < min <= max
    public static final KeyTiming DEFAULT = new KeyTiming(Duration.ofMillis(40), Duration.ofMillis(90));
    public long sampleHoldMs(RandomGenerator rng);
}
@FunctionalInterface public interface Sleeper { void sleep(long ms) throws InterruptedException; }

public interface InputProvider {                    // tap(KeyCode) imzası DEĞİŞMEZ (modules dokunulmaz)
    void pressKey(KeyCode key);
    void releaseKey(KeyCode key);
    default void tap(KeyCode key) { pressKey(key); releaseKey(key); }
    default void releaseAll() {}                    // acil durdurmada basılı tuşları bırak
}
public final class HumanizedInputProvider implements InputProvider {    // decorator
    public HumanizedInputProvider(InputProvider delegate, KeyTiming t, RandomGenerator rng, Sleeper sleeper);
    // tap: press -> sleep(sample) -> finally release; InterruptedException -> interrupt flag geri set
}
public interface HotkeyListener extends AutoCloseable {
    void register(KeyCode key, Runnable callback);   // callback JNativeHook dispatch thread'inde; bloklamaz
    @Override void close();
}
public final class NativeHotkeyListener implements HotkeyListener, NativeKeyListener { }
```

- JNativeHook **yalnızca dinlemek** için kullanılmalı; tuş gönderme Robot ile yapılmalı.
- Acil durdurma: `fsm.transition(new Event.PauseRequested())`, ardından `actionQueue` temizliği ve `input.releaseAll()`.
- Bunun için core tarafında `ActionQueue.clear()` gerekiyor ve `FSM.java:21` düzeltilmeli: `PAUSED` durumunda `ActionQueued` olayı `PAUSED` olarak kalmalı.
- `MainWorker` ve `ActionWorker` tarafında `state != MONITORING && state != ACTING` ise modül değerlendirmesi ve aksiyon çalıştırması atlanmalı.

## 3. Paralel Geliştirme & Kuyruk Değerlendirmesi (project/QUEUE.md)

**Wave 1 dosya kümeleri kâğıt üzerinde ayrık, ama mantıksal olarak bağlı:**

1. **`p0-calibration-ui-fix` tek başına bitirilemez:**
   - FX fix'i `MainWindow` içinde self-guard ile yapılırsa `Main.java` gerekmez.
   - Ancak overlay'in sahneye eklenmesi için ya `Main.java:56` ya da `MainWindow`'un `StackPane` olması gerekiyor.
   - `referenceFrames` değişmezliği (#11) `AppContext` / `TemplateLoader` içinde düzeltilmeli; bu dosyalar lane'e ait değil.
   - `.gitignore` zaten doğru; gereken `git rm --cached` işlemi dosya listesinde yok.
2. **`p0-unit-tests-baseline` bilinen hataları test edecek:**
   - `Debouncer` (#3) ve `PotionModule` (#3, #4) testleri ya kırmızı kalır ya da hatalı davranışı "doğru" diye kilitler.
   - `ModuleConfig.parse` private; `modules()` özyinelemeli.
   - `BarReader` testleri Wave 2'de API değişince yeniden yazılacak.
3. **`p0-vision-stability` ↔ `p0-calibration-ui-fix`:** İkisi de `referenceFrames` / `TemplateDef` indeks sözleşmesine bağlı (`MainWorker` okuyor, `CalibrationDialog` yazıyor). §2(b)'deki paylaşılan liste sözleşmesi dispatch öncesi dondurulmalı.

**Wave 2 gerçekten çakışıyor:**

- `p1-multi-bar-hsv`, `kotomate-core/**` ve `kotomate-test/**` sahibi. `p1-input-timing-hotkey` ise `Event` / `FSM` / `ActionQueue.clear()` için core'a, testleri için `kotomate-test`'e ihtiyaç duyuyor. **Çakışma var.**
- `Snapshot` değişikliği `MainWorker` ve `MainWindow` dosyalarını derleme hatasına sokar; ikisi de multi-bar lane'inde değil. (§2(c)'deki geriye uyumlu `barFillRatio()` erişimcisi bu riski azaltır.)
- Hotkey'in `MainWorker` / `ActionWorker` gating'i için bu dosyalar input lane'ine ait değil.

**Wave 3:** `p2-ui-controls` ile `p1-input` aynı `AppContext.java` dosyasına dokunuyor; dalgalar sıralı kaldıkça sorun yok. `p2-cross-platform-ci` tamamen ayrık ve diğer tüm lane'lerin doğrulamasını güçlendiriyor.

**Önerilen yeni sıralama:**

| Dalga | Lane | Dosyalar |
|---|---|---|
| **W1** | `p0-runtime-wiring` (YENİ) | `ModuleConfig.java`, `AppContext.java`, `TemplateLoader.java`, `Debouncer.java`, `SnapshotBuilder.java`, `FSM.java` — hatalar #1-#11 + FSM:21 |
| W1 | `p0-vision-stability` | Mevcut liste + `AnchorMatcher.java` |
| W1 | `p0-calibration-ui-fix` | Mevcut liste; `AppContext` dokunuşu runtime-wiring'e bırakılır, sonra rebase |
| W1 | `p2-cross-platform-ci` (öne alındı) | `pom.xml`, `.github/workflows/ci.yml` |
| W1.5 | `p0-unit-tests-baseline` | runtime-wiring merge edildikten sonra; yalnızca `ActionQueue`, `FSM`, `Debouncer`, `ModuleConfig`, `HsvAnalyzer` |
| W2a | `p1-multi-bar-hsv` | core/snapshot + config, vision, modules, **`MainWorker.java`**, ilgili testler |
| W2b | `p1-input-timing-hotkey` | **W2a'dan sonra seri**: `kotomate-input/**`, `AppContext`, `Main`, `ActionWorker`, `ActionQueue.clear()`, input testleri |
| W3 | `p2-ui-controls-and-roi` | Değişiklik yok |

## 4. Öncelikli Karar Noktaları (PO Onayı Gerekenler)

- **Yeni `p0-runtime-wiring` lane'i:** Wave 1'e eklensin mi, test lane'i bunun arkasına mı alınsın? (Önerim: evet.)
- **`VisionResult.bars`:** Wave 1'de bugünden `Map<String, Double>` olarak mı dondurulsun, yoksa `double` olup Wave 2'de mi kırılsın? (Önerim: Map.)
- **`Snapshot` geriye uyumluluğu:** `barFillRatio()` erişimcisi korunsun mu? (Önerim: evet, en az bir dalga boyunca.)
- **`modules.conf` dilbilgisi:** `key=value` formatına geçmek kırıcı bir değişiklik. Mevcut konumsal format terk edilsin mi?
- **Template saklama dizini:** `~/.kotomate/templates` mi, yoksa `src/main/resources` / CWD mi? (Fat JAR için ilki zorunlu.)
- **Template–isim bağlama:** İndeks eşleşmesi (`TemplateDef[i]` ↔ `refs[i]`) yerine dosya adından isimlenen `record TemplateRef(String name, CapturedFrame frame)` kullanılsın mı? (Wave 1 mi, Wave 2 mi?)
- **FSM pause semantiği:** `PAUSED` durumunda `ActionQueued` reddedilsin mi? Modüller yalnızca `MONITORING`/`ACTING` durumunda mı değerlendirilsin? Başlatmada `RunRequested` gönderilsin mi?
- **Acil durdurma:** Hangi tuş (örn. `F12` oyunla çakışabilir)? Davranış Pause mu, tam Stop + kuyruk temizliği mi? macOS Accessibility / Input Monitoring izin akışı nasıl olacak?
- **Humanization:** Mevcut `tap()` davranışı korunup decorator mı eklensin (önerim), yoksa varsayılan `tap()` mı değişsin? Varsayılan süre aralığı 40–90 ms olsun mu?
- **Tuş gönderme:** Yalnızca Robot mu kullanılsın, `NativeHookProvider` sadece dinleyiciye mi indirgensin?
- **CI ve hedef platform:** CI lane'i Wave 1'e çekilsin mi? Windows `x86_64` birincil hedef mi?
- **Kalibrasyon UX:** Çift tıklama yerine Enter/buton ile onay ve dondurulmuş ekran görüntüsü üzerinde seçim kabul edilsin mi?
