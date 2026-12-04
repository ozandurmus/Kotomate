package com.kotomate.app;

import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.AppConfig;
import com.kotomate.core.config.ModuleConfig;
import com.kotomate.core.config.ProductConfig;
import com.kotomate.core.event.Event;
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
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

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
    private final List<String> templateNames = new ArrayList<>();
    private Region barRegion;
    private String farmTemplateName;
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
        this.visionEngine = new VisionEngine(new ArrayList<>(), new ArrayList<>());
        setupVisionEngine();

        // Modül yapılandırması — modules.conf'tan yükle veya varsayılanlar
        modules = loadModules(inputProvider);
    }

    /** Template referanslarını classpath (IDE / fat JAR) ve harici dizinden yükle. */
    private List<CapturedFrame> loadTemplates() {
        List<CapturedFrame> frames = new CopyOnWriteArrayList<>();
        // İsme göre tekilleştir — harici dizin classpath'i ezer
        Map<String, TemplateLoader.TemplateFile> byName = new LinkedHashMap<>();
        String searchPath = "templates/";
        try {
            Enumeration<URL> resources = Thread.currentThread()
                    .getContextClassLoader().getResources(searchPath);
            while (resources.hasMoreElements()) {
                URL url = resources.nextElement();
                try {
                    if ("file".equals(url.getProtocol())) {
                        Path dir = Paths.get(url.toURI());
                        if (Files.isDirectory(dir)) {
                            for (TemplateLoader.TemplateFile tf : TemplateLoader.loadFromDirectory(dir).templates()) {
                                byName.put(tf.name(), tf);
                            }
                        }
                    } else if ("jar".equals(url.getProtocol())) {
                        JarURLConnection conn = (JarURLConnection) url.openConnection();
                        conn.setUseCaches(false);
                        List<String> entryNames = new ArrayList<>();
                        try (JarFile jar = conn.getJarFile()) {
                            Enumeration<JarEntry> entries = jar.entries();
                            while (entries.hasMoreElements()) {
                                JarEntry entry = entries.nextElement();
                                String name = entry.getName();
                                if (!entry.isDirectory() && name.startsWith(searchPath)
                                        && name.toLowerCase().endsWith(".png")) {
                                    entryNames.add(name);
                                }
                            }
                        }
                        for (TemplateLoader.TemplateFile tf : TemplateLoader.loadAll(entryNames, false).templates()) {
                            byName.put(tf.name(), tf);
                        }
                    }
                } catch (Exception e) {
                    Log.error("AppContext", "template kaynağı okunamadı: " + url + " — " + e.getMessage(), e);
                }
            }

            Path external = Paths.get(System.getProperty("kotomate.templates.dir",
                    System.getProperty("user.home") + "/.kotomate/templates"));
            if (Files.isDirectory(external)) {
                for (TemplateLoader.TemplateFile tf : TemplateLoader.loadFromDirectory(external).templates()) {
                    byName.put(tf.name(), tf);
                }
            }
        } catch (Exception e) {
            Log.error("AppContext", "template yükleme hatası: " + e.getMessage(), e);
        }

        if (byName.isEmpty()) {
            Log.info("AppContext", "templates/ klasörü boş veya bulunamadı — referans frame'ler yok");
        } else {
            Log.info("AppContext", byName.size() + " template yüklendi: " + byName.keySet());
        }
        for (TemplateLoader.TemplateFile tf : byName.values()) {
            frames.add(new CapturedFrame(tf.width(), tf.height(), System.currentTimeMillis(), tf.pixels()));
            templateNames.add(tf.name());
        }
        return frames;
    }

    /** VisionEngine'i referanslar ve moduleConfig'tan yapılandır. */
    private void setupVisionEngine() {
        // Gerçek template adıyla TemplateDef kaydet
        for (int i = 0; i < referenceFrames.size(); i++) {
            CapturedFrame ref = referenceFrames.get(i);
            visionEngine.addTemplate(new TemplateDef(templateNames.get(i), ref.width(), ref.height()));
        }
    }

    /** ModuleConfig'tan modüller oluştur. */
    private List<AutomationModule> loadModules(InputProvider inputProvider) {
        List<AutomationModule> mods = new ArrayList<>();
        try {
            ModuleConfig.ModulesConfig config = ModuleConfig.load();
            if (!config.bars().isEmpty()) {
                ModuleConfig.BarDef bar = config.bars().get(0);
                this.barRegion = new Region(bar.x(), bar.y(), bar.width(), bar.height());
            }
            for (ModuleConfig.ModuleDef def : config.modules()) {
                try {
                    AutomationModule m = buildModule(inputProvider, def);
                    if (m != null) mods.add(m);
                } catch (IllegalArgumentException e) {
                    Log.error("AppContext", "modül atlandı (" + def.name() + "): " + e.getMessage());
                }
            }
        } catch (IOException e) {
            Log.error("AppContext", "modules.conf okunamadı: " + e.getMessage());
        }

        // modules.conf boşsa varsayılan modülleri yükle
        if (mods.isEmpty()) {
            Log.info("AppContext", "modules.conf boş — varsayılan modüller yükleniyor");
            mods.add(new PotionModule(inputProvider, 0.3, KeyCode.Q, 2000));
            mods.add(new MageFarmModule(inputProvider, "farm_ready", KeyCode.ENTER, 5000));
            this.farmTemplateName = "farm_ready";
        }
        return mods;
    }

    /** Tek bir module tanımından AutomationModule oluştur; bilinmeyen tip için null. */
    private AutomationModule buildModule(InputProvider inputProvider, ModuleConfig.ModuleDef def) {
        Map<String, String> p = def.params();
        switch (def.type()) {
            case "potion": {
                double threshold = Double.parseDouble(p.getOrDefault("threshold", "0.3"));
                KeyCode key = KeyCode.valueOf(p.getOrDefault("key", "Q").toUpperCase());
                long debounce = Long.parseLong(p.getOrDefault("debounce", "2000"));
                return new PotionModule(inputProvider, threshold, key, debounce, def.priority());
            }
            case "farm":
            case "magefarm": {
                String template = p.getOrDefault("template", "farm_ready");
                KeyCode key = KeyCode.valueOf(p.getOrDefault("key", "ENTER").toUpperCase());
                long debounce = Long.parseLong(p.getOrDefault("debounce", "5000"));
                if (farmTemplateName == null) farmTemplateName = template;
                return new MageFarmModule(inputProvider, template, key, debounce, def.priority());
            }
            default:
                Log.info("AppContext", "bilinmeyen modül tipi atlandı: " + def.type());
                return null;
        }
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
            Region region = barRegion != null ? barRegion : new Region(10, 15, 100, 8);
            mainWorker = new MainWorker(
                    captureSource, visionEngine, referenceFrames, region,
                    referenceFrames.isEmpty() ? null : farmTemplateName,
                    fsm, actionQueue, snapshotPublisher, modules, appConfig.pollIntervalMs());
        }
        fsm.transition(new Event.RunRequested());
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
