package com.kotomate.app;

import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.AppConfig;
import com.kotomate.core.config.BarSpec;
import com.kotomate.core.config.ModuleConfig;
import com.kotomate.core.config.ProductConfig;
import com.kotomate.core.event.Event;
import com.kotomate.core.fsm.FSM;
import com.kotomate.core.logging.Log;
import com.kotomate.core.snapshot.SnapshotPublisher;
import com.kotomate.input.HotkeyListener;
import com.kotomate.input.HumanizedInputProvider;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.input.NativeHotkeyListener;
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
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CopyOnWriteArraySet;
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
    private final HotkeyListener hotkeyListener;
    private final List<AutomationModule> modules;
    private final AppConfig appConfig;
    private final ProductConfig productConfig;
    private final CaptureSource captureSource;
    private final VisionEngine visionEngine;
    private final List<CapturedFrame> referenceFrames;
    private final List<String> templateNames = new ArrayList<>();
    private final List<BarSpec> barSpecs = new ArrayList<>();
    private final Set<AutomationModule> disabledModules = new CopyOnWriteArraySet<>();
    private String farmTemplateName;
    private volatile boolean running;

    private MainWorker mainWorker;
    private ActionWorker actionWorker;

    public AppContext() {
        this(new HumanizedInputProvider(new RobotInputProvider()));
    }

    public AppContext(InputProvider inputProvider) {
        this(inputProvider, new NativeHotkeyListener());
    }

    public AppContext(InputProvider inputProvider, HotkeyListener hotkeyListener) {
        this(inputProvider, hotkeyListener, new RegionCaptureSource(200, 100, 960, 540));
    }

    public AppContext(InputProvider inputProvider, HotkeyListener hotkeyListener, CaptureSource captureSource) {
        if (captureSource == null) throw new IllegalArgumentException("captureSource must not be null");
        if (hotkeyListener == null) throw new IllegalArgumentException("hotkeyListener must not be null");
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

        // Capture source — varsayılan: oyun penceresi 960x540 civarı bölge
        this.captureSource = captureSource;

        // Template referansları yükle — resources/templates/*.png
        this.referenceFrames = loadTemplates();

        // VisionEngine yapılandır — template referansları + boş anchor
        this.visionEngine = new VisionEngine(new ArrayList<>(), new ArrayList<>());
        setupVisionEngine();

        // Modül yapılandırması — modules.conf'tan yükle veya varsayılanlar
        modules = loadModules(inputProvider);

        // Acil durdurma: F12 (yalnızca dinleme)
        this.hotkeyListener = hotkeyListener;
        this.hotkeyListener.register(KeyCode.F12, this::emergencyStop);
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
            for (ModuleConfig.BarDef bar : config.bars()) {
                try {
                    barSpecs.add(toBarSpec(bar));
                } catch (IllegalArgumentException e) {
                    Log.error("AppContext", "bar atlandı (" + bar.name() + "): " + e.getMessage());
                }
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

        if (barSpecs.isEmpty()) {
            barSpecs.add(new BarSpec("hp", 10, 15, 100, 8, 0.0, 360.0, 0.35, 0.25));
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

    /** BarDef -> BarSpec: hue=min..max (default 0..360), sat (default 0.35), val (default 0.25). */
    static BarSpec toBarSpec(ModuleConfig.BarDef bar) {
        Map<String, String> p = bar.params();
        double hueMin = 0.0, hueMax = 360.0;
        String hue = p.get("hue");
        if (hue != null) {
            String[] range = hue.split("\\.\\.");
            if (range.length != 2) throw new IllegalArgumentException("hue must be min..max: " + hue);
            hueMin = Double.parseDouble(range[0].trim());
            hueMax = Double.parseDouble(range[1].trim());
        }
        double sat = Double.parseDouble(p.getOrDefault("sat", "0.35"));
        double val = Double.parseDouble(p.getOrDefault("val", "0.25"));
        return new BarSpec(bar.name(), bar.x(), bar.y(), bar.width(), bar.height(), hueMin, hueMax, sat, val);
    }

    /** Tek bir module tanımından AutomationModule oluştur; bilinmeyen tip için null. */
    private AutomationModule buildModule(InputProvider inputProvider, ModuleConfig.ModuleDef def) {
        Map<String, String> p = def.params();
        switch (def.type()) {
            case "potion": {
                double threshold = Double.parseDouble(p.getOrDefault("threshold", "0.3"));
                KeyCode key = KeyCode.valueOf(p.getOrDefault("key", "Q").toUpperCase());
                long debounce = Long.parseLong(p.getOrDefault("debounce", "2000"));
                String barName = p.getOrDefault("bar", "hp");
                return new PotionModule(inputProvider, barName, threshold, key, debounce, def.priority());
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
            mainWorker = new MainWorker(
                    captureSource, visionEngine, referenceFrames, List.copyOf(barSpecs),
                    referenceFrames.isEmpty() ? null : farmTemplateName,
                    fsm, actionQueue, snapshotPublisher, modules, appConfig.pollIntervalMs(),
                    this::isModuleEnabled);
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

    /** Acil durdurma: FSM'i duraklat, kuyruğu boşalt, basılı tuşları bırak. */
    public void emergencyStop() {
        fsm.transition(new Event.PauseRequested());
        actionQueue.clear();
        inputProvider.releaseAll();
        Log.warn("AppContext", "Acil durdurma (F12) tetiklendi");
    }

    /** Duraklatılmış FSM'i devam ettir. */
    public void resume() {
        fsm.transition(new Event.ResumeRequested());
    }

    /** Uygulama kapanışı: worker'ları durdur ve global kısayol dinleyicisini kapat. */
    public void shutdown() {
        stop();
        hotkeyListener.close();
    }

    /** Modülü canlı olarak etkinleştir / devre dışı bırak. */
    public void setModuleEnabled(AutomationModule module, boolean enabled) {
        if (module == null) return;
        if (enabled) disabledModules.remove(module);
        else disabledModules.add(module);
    }

    public boolean isModuleEnabled(AutomationModule module) {
        return !disabledModules.contains(module);
    }

    public boolean isRunning() {
        return running;
    }

    public void setRunning(boolean running) {
        this.running = running;
    }
}
