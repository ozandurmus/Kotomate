package com.kotomate.app;

import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.AppConfig;
import com.kotomate.core.config.BarSpec;
import com.kotomate.core.config.ModuleConfig;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.FarmConfig;
import com.kotomate.core.config.ProfileConfig.MobTarget;
import com.kotomate.core.config.ProfileConfig.PotConfig;
import com.kotomate.core.config.ProfileConfig.Rect;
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
import com.kotomate.modules.MageFarmComboModule;
import com.kotomate.modules.MageTpModule;
import com.kotomate.modules.PotionModule;
import com.kotomate.vision.AnchorMatcher;
import com.kotomate.vision.BarColorLearner;
import com.kotomate.vision.BarReader;
import com.kotomate.vision.TesseractCliChatReader;
import com.kotomate.vision.ScreenCaptureSource;
import com.kotomate.vision.TemplateRef;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.CaptureSource;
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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Uygulama bağlamı — tüm modüllerin ve worker'ların ortak sahip olduğu durum.
 * AppContext:
 *   - ScreenCaptureSource ile tam ekran yakalar (kalibrasyon koordinatları 1:1)
 *   - TemplateLoader ile resource/templates/*.png referans yükler
 *   - ProfileConfig ile pot / farm / bar profilini yükler ve canlı günceller
 */
public class AppContext {
    private final FSM fsm;
    private final ActionQueue actionQueue;
    private final SnapshotPublisher snapshotPublisher;
    private final InputProvider inputProvider;
    private final HotkeyListener hotkeyListener;
    private final List<AutomationModule> modules = new CopyOnWriteArrayList<>();
    private final AppConfig appConfig;
    private final ProductConfig productConfig;
    private final CaptureSource captureSource;
    private final VisionEngine visionEngine;
    private final List<CapturedFrame> referenceFrames;
    private final List<String> templateNames = new ArrayList<>();
    private volatile List<BarSpec> barSpecs = List.of();
    private final List<TemplateRef> mobRefs = new CopyOnWriteArrayList<>();
    private final List<Consumer<ProfileConfig.Profile>> profileListeners = new CopyOnWriteArrayList<>();
    private volatile ProfileConfig.Profile profile;
    private volatile PotionModule hpPotModule;
    private volatile PotionModule mpPotModule;
    private volatile MageFarmComboModule farmModule;
    private volatile MageTpModule tpModule;
    private final TesseractCliChatReader chatReader = new TesseractCliChatReader();
    private final BarReader barReader = new BarReader();
    private final AtomicBoolean chatBusy = new AtomicBoolean();
    private volatile long lastChatOcrMs = Long.MIN_VALUE;
    private final Set<AutomationModule> disabledModules = new CopyOnWriteArraySet<>();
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
        this(inputProvider, hotkeyListener, new ScreenCaptureSource());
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

        // Profil (bar / pot / farm) — canlı modüller profilden kurulur
        ProfileConfig.Profile loaded;
        try {
            loaded = ProfileConfig.load();
        } catch (IOException e) {
            Log.error("AppContext", "profil okunamadı, varsayılan kullanılıyor: " + e.getMessage());
            loaded = ProfileConfig.defaultProfile();
        }
        this.profile = loaded;
        this.barSpecs = List.of(loaded.hpBar(), loaded.mpBar());
        loadMobRefs(loaded);
        rebuildModules(true);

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

    // ---- Profil & kalibrasyon -------------------------------------------------------------

    public synchronized ProfileConfig.Profile profile() {
        return profile;
    }

    public List<BarSpec> barSpecs() {
        return barSpecs;
    }

    public List<TemplateRef> mobRefs() {
        return mobRefs;
    }

    public void addProfileListener(Consumer<ProfileConfig.Profile> listener) {
        if (listener != null) profileListeners.add(listener);
    }

    /** Profili kaydet ve bar / pot / farm durumunu canlı güncelle. */
    public synchronized void updateProfile(ProfileConfig.Profile updated) {
        if (updated == null) throw new IllegalArgumentException("profile must not be null");
        ProfileConfig.Profile old = this.profile;
        this.profile = updated;
        persist(updated);
        this.barSpecs = List.of(updated.hpBar(), updated.mpBar());
        boolean potsChanged = !old.hpPot().equals(updated.hpPot()) || !old.mpPot().equals(updated.mpPot())
                || !old.mainSkillBar().equals(updated.mainSkillBar());
        if (potsChanged) rebuildModules(false);
        notifyProfile(updated);
    }

    /** HP/MP bar bölgesini seçimden öğren, PNG kaydet, profili güncelle. */
    public synchronized void onBarCalibrated(String barName, CalibrationDialog.CapturedSelection sel) {
        if (!"hp".equals(barName) && !"mp".equals(barName)) {
            throw new IllegalArgumentException("barName must be hp or mp: " + barName);
        }
        BarSpec spec = BarColorLearner.learn(barName, sel.screenX(), sel.screenY(), sel.crop());
        try {
            FrameSaver.save(sel.crop(), "bar_" + barName);
        } catch (IOException e) {
            Log.error("AppContext", "bar PNG kaydedilemedi: " + e.getMessage(), e);
        }
        ProfileConfig.Profile p = profile;
        updateProfile(new ProfileConfig.Profile(p.mainSkillBar(),
                "hp".equals(barName) ? spec : p.hpBar(), "mp".equals(barName) ? spec : p.mpBar(),
                p.hpPot(), p.mpPot(), p.critGuardEnabled(), p.critThreshold(), p.critAction(), p.farm(), p.tp()));
    }

    /** Canavar isim plakası seçimini kaydet, hedef bölgeyi (±40px) genişlet. */
    public synchronized void onMobCalibrated(CalibrationDialog.CapturedSelection sel) {
        String templateName = "mob_" + FrameSaver.safeName(sel.name());
        try {
            FrameSaver.save(sel.crop(), templateName);
        } catch (IOException e) {
            Log.error("AppContext", "mob PNG kaydedilemedi: " + e.getMessage(), e);
        }
        ProfileConfig.Profile p = profile;
        FarmConfig f = p.farm();
        List<MobTarget> mobs = new ArrayList<>(f.mobs());
        mobs.removeIf(m -> m.templateName().equals(templateName));
        mobs.add(new MobTarget(sel.name(), templateName, true));
        int pad = 40;
        int x0 = Math.max(0, sel.screenX() - pad);
        int y0 = Math.max(0, sel.screenY() - pad);
        int x1 = sel.screenX() + sel.width() + pad;
        int y1 = sel.screenY() + sel.height() + pad;
        Rect old = f.targetRegion();
        if (old != null) {
            x0 = Math.min(x0, old.x());
            y0 = Math.min(y0, old.y());
            x1 = Math.max(x1, old.x() + old.width());
            y1 = Math.max(y1, old.y() + old.height());
        }
        mobRefs.removeIf(r -> r.name().equals(templateName));
        mobRefs.add(new TemplateRef(templateName, sel.crop()));
        FarmConfig nf = new FarmConfig(f.enabled(), f.zEnabled(), f.zSpeedMs(), f.skillSpeedMs(),
                f.requireTargetMatch(), new Rect(x0, y0, x1 - x0, y1 - y0), f.skills(), mobs,
                f.novaPoints(), f.novaSwCancel());
        updateProfile(withFarm(p, nf));
    }

    public synchronized void removeMob(String templateName) {
        ProfileConfig.Profile p = profile;
        FarmConfig f = p.farm();
        List<MobTarget> mobs = new ArrayList<>(f.mobs());
        mobs.removeIf(m -> m.templateName().equals(templateName));
        mobRefs.removeIf(r -> r.name().equals(templateName));
        updateProfile(withFarm(p, new FarmConfig(f.enabled(), f.zEnabled(), f.zSpeedMs(), f.skillSpeedMs(),
                f.requireTargetMatch(), f.targetRegion(), f.skills(), mobs, f.novaPoints(), f.novaSwCancel())));
    }

    public synchronized void onNovaPointPicked(ProfileConfig.Point2D pt) {
        if (pt == null) return;
        ProfileConfig.Profile p = profile;
        FarmConfig f = p.farm();
        List<ProfileConfig.Point2D> pts = new ArrayList<>(f.novaPoints());
        pts.add(pt);
        updateProfile(withFarm(p, withNova(f, pts)));
    }

    public synchronized void removeNovaPoint(int index) {
        ProfileConfig.Profile p = profile;
        FarmConfig f = p.farm();
        if (index < 0 || index >= f.novaPoints().size()) return;
        List<ProfileConfig.Point2D> pts = new ArrayList<>(f.novaPoints());
        pts.remove(index);
        updateProfile(withFarm(p, withNova(f, pts)));
    }

    private static FarmConfig withNova(FarmConfig f, List<ProfileConfig.Point2D> pts) {
        return new FarmConfig(f.enabled(), f.zEnabled(), f.zSpeedMs(), f.skillSpeedMs(),
                f.requireTargetMatch(), f.targetRegion(), f.skills(), f.mobs(), pts, f.novaSwCancel());
    }

    private static ProfileConfig.Profile withFarm(ProfileConfig.Profile p, FarmConfig farm) {
        return new ProfileConfig.Profile(p.mainSkillBar(), p.hpBar(), p.mpBar(), p.hpPot(), p.mpPot(),
                p.critGuardEnabled(), p.critThreshold(), p.critAction(), farm, p.tp());
    }

    // ---- Mage TP ------------------------------------------------------------------------------

    public MageTpModule tpModule() {
        return tpModule;
    }

    /** Parti üyelerini sırayla çek (PT Çek). */
    public int pullParty() {
        return tpModule.pullParty(actionQueue);
    }

    public synchronized void onChatRegionCalibrated(CalibrationDialog.CapturedSelection sel) {
        if (sel == null) return;
        ProfileConfig.TpConfig t = profile.tp();
        updateProfile(withTp(profile, new ProfileConfig.TpConfig(t.enabled(), t.tpBarKey(), t.tpSlotKey(),
                t.returnToMainBar(), t.cooldownMs(), t.triggerWords(),
                new Rect(sel.screenX(), sel.screenY(), sel.width(), sel.height()), t.members())));
    }

    public synchronized void onPartyMemberAdded(String nick, ProfileConfig.Point2D pt) {
        if (nick == null || nick.isBlank() || pt == null) return;
        ProfileConfig.TpConfig t = profile.tp();
        List<ProfileConfig.PartyMember> members = new ArrayList<>(t.members());
        members.removeIf(m -> m.nick().equalsIgnoreCase(nick.strip()));
        members.add(new ProfileConfig.PartyMember(nick.strip(), pt.x(), pt.y(), true));
        updateProfile(withTp(profile, withMembers(t, members)));
    }

    public synchronized void removePartyMember(int index) {
        ProfileConfig.TpConfig t = profile.tp();
        if (index < 0 || index >= t.members().size()) return;
        List<ProfileConfig.PartyMember> members = new ArrayList<>(t.members());
        members.remove(index);
        updateProfile(withTp(profile, withMembers(t, members)));
    }

    private static ProfileConfig.TpConfig withMembers(ProfileConfig.TpConfig t,
                                                      List<ProfileConfig.PartyMember> members) {
        return new ProfileConfig.TpConfig(t.enabled(), t.tpBarKey(), t.tpSlotKey(), t.returnToMainBar(),
                t.cooldownMs(), t.triggerWords(), t.chatRegion(), members);
    }

    private static ProfileConfig.Profile withTp(ProfileConfig.Profile p, ProfileConfig.TpConfig tp) {
        return new ProfileConfig.Profile(p.mainSkillBar(), p.hpBar(), p.mpBar(), p.hpPot(), p.mpPot(),
                p.critGuardEnabled(), p.critThreshold(), p.critAction(), p.farm(), tp);
    }

    /** ~500ms aralıkla chat bölgesini OCR'la (ayrı sanal iş parçacığında) ve TP tetikleyicisini değerlendir. */
    private void onFrameForChat(CapturedFrame frame) {
        ProfileConfig.TpConfig t = profile.tp();
        if (t == null || !t.enabled() || t.chatRegion() == null) return;
        long now = frame.timestampMs();
        if (lastChatOcrMs != Long.MIN_VALUE && now - lastChatOcrMs < 500) return;
        CapturedFrame crop = crop(frame, t.chatRegion());
        if (crop == null || !chatBusy.compareAndSet(false, true)) return;
        lastChatOcrMs = now;
        Thread.ofVirtual().start(() -> {
            try {
                tpModule.evaluateChat(chatReader.readLines(crop), now, actionQueue);
            } catch (RuntimeException e) {
                Log.warn("AppContext", "chat OCR hata: " + e.getMessage());
            } finally {
                chatBusy.set(false);
            }
        });
    }

    static CapturedFrame crop(CapturedFrame f, Rect r) {
        int x0 = Math.max(0, r.x());
        int y0 = Math.max(0, r.y());
        int x1 = Math.min(f.width(), r.x() + r.width());
        int y1 = Math.min(f.height(), r.y() + r.height());
        int w = x1 - x0;
        int h = y1 - y0;
        if (w <= 0 || h <= 0) return null;
        byte[] out = new byte[w * h * 3];
        for (int y = 0; y < h; y++) {
            System.arraycopy(f.pixels(), f.pixelOffset(x0, y0 + y), out, y * w * 3, w * 3);
        }
        return new CapturedFrame(w, h, f.timestampMs(), out);
    }

    private void persist(ProfileConfig.Profile p) {
        try {
            ProfileConfig.save(p);
        } catch (IOException e) {
            Log.error("AppContext", "profil kaydedilemedi: " + e.getMessage(), e);
        }
    }

    private void notifyProfile(ProfileConfig.Profile p) {
        for (Consumer<ProfileConfig.Profile> l : profileListeners) {
            try {
                l.accept(p);
            } catch (RuntimeException e) {
                Log.warn("AppContext", "profil dinleyicisi hata: " + e.getMessage());
            }
        }
    }

    private void loadMobRefs(ProfileConfig.Profile p) {
        for (MobTarget m : p.farm().mobs()) {
            try {
                Path png = FrameSaver.pathFor(m.templateName());
                if (Files.exists(png)) mobRefs.add(new TemplateRef(m.templateName(), FrameSaver.load(png)));
            } catch (IOException | RuntimeException e) {
                Log.warn("AppContext", "mob template yüklenemedi (" + m.templateName() + "): " + e.getMessage());
            }
        }
    }

    /** Etkin mob template'leri (profilde aktif olanlar). */
    private List<TemplateRef> activeMobRefs() {
        java.util.Set<String> on = new java.util.HashSet<>();
        for (MobTarget m : profile.farm().mobs()) if (m.enabled()) on.add(m.templateName());
        return mobRefs.stream().filter(r -> on.contains(r.name())).toList();
    }

    private VisionEngine.Region targetRegion() {
        Rect r = profile.farm().targetRegion();
        return r == null || r.width() <= 0 || r.height() <= 0 ? null
                : new VisionEngine.Region(r.x(), r.y(), r.width(), r.height());
    }

    private static KeyCode key(String name, KeyCode fallback) {
        try {
            return KeyCode.valueOf(name);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private PotionModule buildPot(String bar, PotConfig c, KeyCode mainBar) {
        return new PotionModule(inputProvider, bar, c.threshold(), key(c.barKey(), mainBar),
                key(c.slotKey(), KeyCode.DIGIT_1), mainBar, c.returnToMainBar(), c.cooldownMs(), 20);
    }

    /** Pot modüllerini profilden yeniden kur; farm modülü canlı supplier ile bir kez kurulur. */
    private void rebuildModules(boolean includeFarm) {
        KeyCode mainBar = key(profile.mainSkillBar(), KeyCode.F1);
        hpPotModule = buildPot("hp", profile.hpPot(), mainBar);
        mpPotModule = buildPot("mp", profile.mpPot(), mainBar);
        if (includeFarm) {
            farmModule = new MageFarmComboModule(inputProvider, () -> profile.farm(),
                    () -> key(profile.mainSkillBar(), KeyCode.F1));
            tpModule = new MageTpModule(inputProvider, () -> profile.tp(),
                    () -> key(profile.mainSkillBar(), KeyCode.F1));
            modules.addAll(List.of(hpPotModule, mpPotModule, farmModule, tpModule));
        } else {
            modules.set(0, hpPotModule);
            modules.set(1, mpPotModule);
        }
    }

    private boolean profileEnabled(AutomationModule m) {
        if (m == hpPotModule) return profile.hpPot().enabled();
        if (m == mpPotModule) return profile.mpPot().enabled();
        if (m == farmModule) return profile.farm().enabled();
        if (m == tpModule) return profile.tp().enabled();
        return true;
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
                    captureSource, visionEngine, () -> barSpecs, this::activeMobRefs, this::targetRegion,
                    () -> profile, () -> pause("kritik can eşiği"),
                    fsm, actionQueue, snapshotPublisher, modules, appConfig.pollIntervalMs(),
                    this::isModuleEnabled, this::onFrameForChat);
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

    /** MainWorker ve ActionWorker durdur; kuyruğu boşalt, basılı tuşları bırak, FSM'i IDLE'a al. */
    public void stop() {
        setRunning(false);
        if (mainWorker != null) mainWorker.stop();
        if (actionWorker != null) actionWorker.stop();
        actionQueue.clear();
        inputProvider.releaseAll();
        fsm.reset();
    }

    /** Acil durdurma (F12 / Duraklat düğmesi): FSM'i duraklat, kuyruğu boşalt, basılı tuşları bırak. */
    public void emergencyStop() {
        pause("acil durdurma (F12)");
    }

    private void pause(String reason) {
        fsm.transition(new Event.PauseRequested());
        actionQueue.clear();
        inputProvider.releaseAll();
        Log.warn("AppContext", "Duraklatıldı: " + reason);
    }

    /**
     * Blocking problems that make starting unsafe (e.g. an enabled HP pot reading an uncalibrated bar
     * region would press keys into whatever window has focus). Empty list means it is safe to start.
     */
    public List<String> preflightIssues() {
        ProfileConfig.Profile p = profile;
        ProfileConfig.Profile d = ProfileConfig.defaultProfile();
        List<String> issues = new ArrayList<>();
        boolean hpUsed = p.hpPot().enabled() || p.critGuardEnabled();
        if (hpUsed && sameRegion(p.hpBar(), d.hpBar())) {
            issues.add("HP barı kalibre edilmedi (Autopot → Ekrandan HP Barı Seç) ya da HP Pot ve Kritik Can kapatılmalı.");
        }
        if (p.mpPot().enabled() && sameRegion(p.mpBar(), d.mpBar())) {
            issues.add("MP barı kalibre edilmedi (Autopot → Ekrandan MP Barı Seç) ya da MP Pot kapatılmalı.");
        }
        FarmConfig f = p.farm();
        if (f.enabled() && f.requireTargetMatch() && f.mobs().stream().noneMatch(MobTarget::enabled)) {
            issues.add("Farm 'Sadece Seçili Canavarlara Saldır' açık ama aktif canavar seçilmedi.");
        }
        if (f.enabled() && f.skills().stream().noneMatch(ProfileConfig.SkillSlot::enabled) && !f.zEnabled()) {
            issues.add("Farm açık ama ne Z ne de aktif bir skill var.");
        }
        ProfileConfig.TpConfig t = p.tp();
        if (t.enabled() && t.chatRegion() == null) {
            issues.add("Mage TP açık ama chat bölgesi seçilmedi.");
        }
        if (t.enabled() && !chatReader.isAvailable()) {
            issues.add("Mage TP açık ama 'tesseract' bulunamadı (macOS: brew install tesseract).");
        }
        return issues;
    }

    /** Non-blocking hints shown before start. */
    public List<String> preflightWarnings() {
        FarmConfig f = profile.farm();
        List<String> warnings = new ArrayList<>();
        boolean areaSkill = f.skills().stream().anyMatch(s -> s.enabled() && s.areaSkill());
        if (f.enabled() && areaSkill && f.novaPoints().isEmpty()) {
            warnings.add("Alan skill'i var ama Nova noktası seçilmedi: skill basılır, tıklama yapılmaz.");
        }
        if (f.enabled() && !f.requireTargetMatch()) {
            warnings.add("Farm hedef doğrulaması olmadan çalışacak (her hedefe saldırır).");
        }
        return warnings;
    }

    /** One live reading of a bar region: measured fill ratio plus the cropped pixels for display. */
    public record BarPreview(String name, double ratio, CapturedFrame crop, boolean calibrated) {
    }

    /**
     * Captures the screen once and measures the HP and MP bar regions with the same reader the bot uses,
     * so the UI can show what is really being read. Safe to call while stopped; never call on the FX thread.
     */
    public List<BarPreview> previewBars() {
        CapturedFrame frame = captureSource.capture();
        if (frame == null) return List.of();
        ProfileConfig.Profile p = profile;
        ProfileConfig.Profile d = ProfileConfig.defaultProfile();
        List<BarPreview> out = new ArrayList<>(2);
        for (BarSpec spec : List.of(p.hpBar(), p.mpBar())) {
            BarSpec def = "hp".equals(spec.name()) ? d.hpBar() : d.mpBar();
            CapturedFrame c = crop(frame, new Rect(spec.x(), spec.y(), spec.width(), spec.height()));
            double ratio = c == null ? 0.0 : barReader.read(frame, spec);
            out.add(new BarPreview(spec.name(), ratio, c, !sameRegion(spec, def)));
        }
        return out;
    }

    private static boolean sameRegion(BarSpec a, BarSpec b) {
        return a.x() == b.x() && a.y() == b.y() && a.width() == b.width() && a.height() == b.height();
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
        return !disabledModules.contains(module) && profileEnabled(module);
    }

    public boolean isRunning() {
        return running;
    }

    public void setRunning(boolean running) {
        this.running = running;
    }
}
