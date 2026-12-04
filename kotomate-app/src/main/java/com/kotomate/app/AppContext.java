package com.kotomate.app;

import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.AppConfig;
import com.kotomate.core.config.ModuleConfig;
import com.kotomate.core.config.ProductConfig;
import com.kotomate.core.fsm.FSM;
import com.kotomate.core.logging.Log;
import com.kotomate.core.snapshot.SnapshotPublisher;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.input.RobotInputProvider;
import com.kotomate.modules.AutomationModule;
import com.kotomate.modules.MageFarmModule;
import com.kotomate.modules.PotionModule;
import com.kotomate.vision.AnchorMatcher;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.CaptureSource;
import com.kotomate.vision.RegionCaptureSource;
import com.kotomate.vision.TemplateLoader;
import com.kotomate.vision.VisionEngine;
import com.kotomate.vision.VisionEngine.Region;
import com.kotomate.vision.VisionEngine.TemplateDef;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Uygulama bağlamı — tüm modüllerin ve worker'ların ortak sahip olduğu durum.
 * AppContext:
 *   - regionCaptureSource ile oyun penceresi bölgesi yakalar
 *   - TemplateLoader ile resource/templates/*.png referans yükler
 *   - ModuleConfig ile modules.conf'tan modül tanımları okur
 */
public class AppContext {
    private final FSM fsm;
    private final ActionQueue actionQueue;
    private final SnapshotPublisher snapshotPublisher;
    private final InputProvider inputProvider;
    private final List<AutomationModule> modules;
    private final AppConfig appConfig;
    private final ProductConfig productConfig;
    private final CaptureSource captureSource;
    private final VisionEngine visionEngine;
    private final List<CapturedFrame> referenceFrames;
    private volatile boolean running;

    private MainWorker mainWorker;
    private ActionWorker actionWorker;

    public AppContext() {
        this(new RobotInputProvider());
    }

    public AppContext(InputProvider inputProvider) {
        if (inputProvider == null) throw new IllegalArgumentException("inputProvider must not be null");
        this.fsm = new FSM();
        try {
            AppConfig cfg = AppConfig.load();
            this.actionQueue = new ActionQueue(cfg.actionQueueMaxSize());
            this.snapshotPublisher = new SnapshotPublisher();
            this.inputProvider = inputProvider;
            this.appConfig = cfg;
            this.productConfig = ProductConfig.load();
        } catch (java.io.IOException e) {
            throw new IllegalStateException("config yüklenemedi", e);
        }

        // Region capture — oyun penceresi 960x540 civarı varsayılır
        this.captureSource = new RegionCaptureSource(200, 100, 960, 540);

        // Template referansları yükle — resources/templates/*.png
        this.referenceFrames = loadTemplates();

        // VisionEngine yapılandır — template referansları + boş anchor
        this.visionEngine = new VisionEngine(List.of(), List.of());
        setupVisionEngine();

        // Modül yapılandırması — modules.conf'tan yükle veya varsayılanlar
        modules = loadModules(inputProvider);
    }

    /** Template referanslarını resources/templates/ altından yükle — hem IDE hem fat JAR için çalışır. */
    private List<CapturedFrame> loadTemplates() {
        try {
            // Classloader'dan templates/ klasöründeki PNG dosyalarını bul
            String searchPath = "templates/";
            java.util.Enumeration<java.net.URL> resources = Thread.currentThread()
                    .getContextClassLoader().getResources(searchPath);

            List<String> filenames = new ArrayList<>();
            while (resources.hasMoreElements()) {
                java.net.URL url = resources.nextElement();
                String protocol = url.getProtocol();

                if ("file".equals(protocol)) {
                    // IDE çalışma zamanı — dosya sistemi
                    String path = url.getPath();
                    java.nio.file.Path dir = java.nio.file.Paths.get(java.net.URI.create(path));
                    if (java.nio.file.Files.exists(dir)) {
                        filenames.addAll(java.nio.file.Files.list(dir)
                                .filter(p -> p.toString().toLowerCase().endsWith(".png"))
                                .map(p -> p.toString())
                                .toList());
                    }
                } else if ("jar".equals(protocol)) {
                    // Fat JAR içinde — jar URL parse et
                    String jarPath = url.toString();
                    int innerStart = jarPath.indexOf("!/") + 2;
                    String jarFile = jarPath.substring(0, innerStart - 1);

                    try (java.util.jar.JarFile jar = new java.util.jar.JarFile(jarFile)) {
                        java.util.Enumeration<java.util.jar.JarEntry> entries = jar.entries();
                        while (entries.hasMoreElements()) {
                            java.util.jar.JarEntry entry = entries.nextElement();
                            String name = entry.getName();
                            if (name.startsWith(searchPath)
                                    && name.endsWith(".png")
                                    && !entry.isDirectory()) {
                                filenames.add(name);
                            }
                        }
                    }
                }
            }

            if (filenames.isEmpty()) {
                Log.info("AppContext", "templates/ klasörü boş veya bulunamadı — referans frame'ler yok");
                return List.of();
            }

            Log.info("AppContext", filenames.size() + " template dosyası bulundu: " + filenames);
            TemplateLoader.LoadedTemplates loaded = TemplateLoader.loadAll(filenames, false);
            return TemplateLoader.toFrames(loaded);
        } catch (Exception e) {
            Log.error("AppContext", "template yükleme hatası: " + e.getMessage(), e);
            return List.of();
        }
    }

    /** VisionEngine'i referanslar ve moduleConfig'tan yapılandır. */
    private void setupVisionEngine() {
        // Template tanımı ekle — her referans frame için TemplateDef oluştur
        for (int i = 0; i < referenceFrames.size(); i++) {
            CapturedFrame ref = referenceFrames.get(i);
            String name = ref.width() < 500 ? "farm_ready" : "ref_" + i;
            visionEngine.addTemplate(new TemplateDef(name, ref.width(), ref.height()));
        }
    }

    /** ModuleConfig'tan modüller oluştur. */
    private List<AutomationModule> loadModules(InputProvider inputProvider) {
        List<AutomationModule> mods = new ArrayList<>();
        try {
            ModuleConfig.ModulesConfig config = ModuleConfig.load();
            for (ModuleConfig.ModuleDef def : config.modules()) {
                mods.add(buildModule(inputProvider, def));
            }
        } catch (IOException e) {
            Log.error("AppContext", "modules.conf okunamadı: " + e.getMessage());
        }

        // modules.conf boşsa varsayılan modülleri yükle
        if (mods.isEmpty()) {
            Log.info("AppContext", "modules.conf boş — varsayılan modüller yükleniyor");
            mods.add(new PotionModule(inputProvider, 0.3, KeyCode.Q, 2000));
            mods.add(new MageFarmModule(inputProvider, "farm_ready", KeyCode.ENTER, 5000));
        }
        return mods;
    }

    /** Tek bir module tanımından AutomationModule oluştur. */
    private AutomationModule buildModule(InputProvider inputProvider, ModuleConfig.ModuleDef def) {
        return switch (def.type()) {
            case "potion" -> {
                // Parametreler: barX barY barW barH key debounceMs priority
                int barX = def.params().length > 0 ? Integer.parseInt(def.params()[0]) : 10;
                int barY = def.params().length > 1 ? Integer.parseInt(def.params()[1]) : 15;
                String keyName = def.params().length > 2 ? def.params()[2] : "Q";
                long debounce = def.params().length > 3 ? Integer.parseInt(def.params()[3]) : 2000;
                int priority = def.params().length > 4 ? Integer.parseInt(def.params()[4]) : 20;
                KeyCode key = KeyCode.valueOf(keyName.toUpperCase());
                yield new PotionModule(inputProvider, 0.3, key, debounce, priority);
            }
            case "farm" -> {
                // Parametreler: templateName key debounceMs priority
                String name = def.params().length > 0 ? def.params()[0] : "farm_ready";
                String keyName = def.params().length > 1 ? def.params()[1] : "ENTER";
                long debounce = def.params().length > 2 ? Integer.parseInt(def.params()[2]) : 5000;
                int priority = def.params().length > 3 ? Integer.parseInt(def.params()[3]) : 10;
                yield new MageFarmModule(inputProvider, name, KeyCode.valueOf(keyName.toUpperCase()), debounce, priority);
            }
            default -> null;
        };
    }

    public FSM fsm() {
        return fsm;
    }

    public ActionQueue actionQueue() {
        return actionQueue;
    }

    public SnapshotPublisher snapshotPublisher() {
        return snapshotPublisher;
    }

    public InputProvider inputProvider() {
        return inputProvider;
    }

    public List<AutomationModule> modules() {
        return modules;
    }

    public AppConfig appConfig() {
        return appConfig;
    }

    public ProductConfig productConfig() {
        return productConfig;
    }

    public CaptureSource captureSource() {
        return captureSource;
    }

    public VisionEngine visionEngine() {
        return visionEngine;
    }

    /** Referans frame'leri döndür — test ve calibration için. */
    public List<CapturedFrame> referenceFrames() {
        return referenceFrames;
    }

    /** MainWorker başlat — MainWorker gerçek yakalama-analiz-döngüsünü yürütür. */
    public MainWorker start() {
        if (mainWorker == null) {
            Region barRegion = referenceFrames.isEmpty() ? null : new Region(10, 15, 100, 8);
            mainWorker = new MainWorker(
                    captureSource, visionEngine, referenceFrames, barRegion,
                    referenceFrames.isEmpty() ? null : referenceFrames.get(0).width() < 500 ? "farm_ready" : null,
                    fsm, actionQueue, snapshotPublisher, modules, appConfig.pollIntervalMs());
        }
        mainWorker.start();
        if (actionWorker == null) {
            actionWorker = new ActionWorker(fsm, actionQueue);
        }
        actionWorker.start();
        setRunning(true);
        return mainWorker;
    }

    /** MainWorker ve ActionWorker durdur. */
    public void stop() {
        setRunning(false);
        if (mainWorker != null) mainWorker.stop();
        if (actionWorker != null) actionWorker.stop();
    }

    public boolean isRunning() {
        return running;
    }

    public void setRunning(boolean running) {
        this.running = running;
    }
}
