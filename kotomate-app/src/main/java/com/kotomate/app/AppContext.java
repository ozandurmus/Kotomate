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
import com.kotomate.input.DryRunInputProvider;
import com.kotomate.input.HotkeyListener;
import com.kotomate.input.HumanizedInputProvider;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.input.NativeHotkeyListener;
import com.kotomate.input.RobotInputProvider;
import com.kotomate.modules.AutomationModule;
import com.kotomate.modules.InventoryGate;
import com.kotomate.modules.AsasComboModule;
import com.kotomate.modules.MeleeComboModule;
import com.kotomate.modules.WarriorComboModule;
import com.kotomate.modules.ArcherComboModule;
import com.kotomate.modules.MageFarmComboModule;
import com.kotomate.modules.MageTpModule;
import com.kotomate.modules.PartyNameMatcher;
import com.kotomate.vision.InkMatcher;
import com.kotomate.vision.NameGlyphs;
import com.kotomate.vision.PartySelection;
import com.kotomate.vision.OcrWord;
import com.kotomate.modules.PotionModule;
import com.kotomate.modules.RepairSwapModule;
import com.kotomate.modules.VipStorageModule;
import com.kotomate.modules.LootModule;
import com.kotomate.vision.LootVision;
import com.kotomate.core.config.LootConfig;
import com.kotomate.modules.WeaponSwapModule;
import com.kotomate.vision.AnchorMatcher;
import com.kotomate.vision.BarColorLearner;
import com.kotomate.vision.BarReader;
import com.kotomate.vision.TesseractCliChatReader;
import com.kotomate.vision.ScreenCaptureSource;
import com.kotomate.vision.SlotProbe;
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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.ArrayDeque;
import java.util.Deque;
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
    /** The real input's timing layer (null in tests that pass their own provider): mouse click settle / hold. */
    private HumanizedInputProvider humanizedInput;
    private volatile com.kotomate.core.config.InputConfig inputConfig =
            com.kotomate.core.config.InputConfig.load();
    private final DryRunInputProvider dryRunInput;
    private final Deque<String> dryRunLines = new ArrayDeque<>();
    static final int DRY_RUN_LINES = 14;
    private final BlackBoxRecorder blackBox;
    private final SessionLog sessionLog = new SessionLog();
    /** Per-step times of the main loop; MainWorker logs a summary line every 30 s. */
    private final com.kotomate.core.logging.StepTimer loopTimer = new com.kotomate.core.logging.StepTimer();
    private volatile String lastSeenLine = "";
    private final GameWatch gameWatch = new GameWatch();
    private final Notifier notifier;
    private final SessionStats stats = new SessionStats();
    private final NoTargetWatch noTargetWatch = new NoTargetWatch();
    private final TelegramRemote telegramRemote;
    private volatile CapturedFrame lastFrame;
    private volatile boolean sessionEnded;
    private volatile long sessionStopAtMs = -1;
    private volatile String sessionStopAtFor = "";
    private volatile long lastSummaryMs;
    private volatile CapturedFrame deathSample;
    private volatile CapturedFrame disconnectSample;
    static final String DEATH_TEMPLATE = "death_anchor";
    static final String DISCONNECT_TEMPLATE = "dc_anchor";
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
    private volatile PotionModule minorPotModule;
    private final SupplyWatch supplyWatch = new SupplyWatch();
    /** Set by the out-of-potions "stop attack" action: farm stays off until the next start / resume. */
    private volatile boolean attackHeld;
    private volatile MageFarmComboModule farmModule;
    private volatile AsasComboModule asasModule;
    private volatile WarriorComboModule warriorModule;
    private volatile ArcherComboModule archerModule;
    private volatile MageTpModule tpModule;
    private volatile RepairSwapModule repairModule;
    private volatile VipStorageModule vipModule;
    private volatile LootModule lootModule;
    private volatile LootConfig lootConfig = LootConfig.load();
    /** Learned chest pictures (loot_chest_1 ...): the chest looks different from every side. */
    private final List<CapturedFrame> lootChestSamples = new CopyOnWriteArrayList<>();
    /** Learned empty loot-window slot, cut on its frame (loot_slot). */
    private volatile CapturedFrame lootSlotSample;
    static final String LOOT_SLOT_TEMPLATE = "loot_slot";
    static final String LOOT_CHEST_TEMPLATE = "loot_chest_";
    /** At most this many chest pictures are kept. */
    public static final int LOOT_MAX_CHESTS = 24;
    /** Learning mode keeps at most this many saved screens in loot-learn/. */
    static final int LOOT_MAX_RECORDS = 80;
    private volatile WeaponSwapModule weaponSwapModule;
    private volatile CapturedFrame weaponMainSample;
    private volatile CapturedFrame weaponRecoverySample;
    /** The Genie window's close button as picked: tells the module the window really opened. */
    static final String GENIE_CLOSE_TEMPLATE = "genie_close";
    private volatile CapturedFrame genieCloseSample;
    static final String WEAPON_MAIN_TEMPLATE = "weapon_main";
    static final String WEAPON_RECOVERY_TEMPLATE = "weapon_recovery";
    private volatile CapturedFrame vipEmptySample;
    /** Learned "ready" icon of each Asas skill bar slot, by slot key (asas_slot_DIGIT_1 ...). */
    private final Map<String, CapturedFrame> asasSlotSamples = new java.util.concurrent.ConcurrentHashMap<>();
    /** Learned "ready" icon of each Warrior skill bar slot, by slot key (warrior_slot_DIGIT_1 ...). */
    private final Map<String, CapturedFrame> warriorSlotSamples = new java.util.concurrent.ConcurrentHashMap<>();
    /** Learned icon of each Warrior buff as shown in the buff area, by buff name (warrior_buff_NAME). */
    private final Map<String, CapturedFrame> warriorBuffSamples = new java.util.concurrent.ConcurrentHashMap<>();
    /** Learned icon of each Asas buff as shown in the buff area, by buff name (asas_buff_NAME). */
    private final Map<String, CapturedFrame> asasBuffSamples = new java.util.concurrent.ConcurrentHashMap<>();
    /** Learned "ready" icon of each Archer skill bar slot, by "page.slot" (archer_slot_F1_DIGIT_1 ...). */
    private final Map<String, CapturedFrame> archerSlotSamples = new java.util.concurrent.ConcurrentHashMap<>();
    /** Learned icon of each Archer buff as shown in the buff area, by buff name (archer_buff_NAME). */
    private final Map<String, CapturedFrame> archerBuffSamples = new java.util.concurrent.ConcurrentHashMap<>();
    /** Side of the square cut from the middle of a buff icon when it is learned. */
    static final int BUFF_ICON_SIZE = 16;
    static final String VIP_EMPTY_TEMPLATE = "vip_empty";
    private volatile CapturedFrame inventoryAnchorSample;
    static final String INVENTORY_ANCHOR_TEMPLATE = "inv_anchor";
    /** Side of the square learned at the inventory anchor point. */
    static final int INVENTORY_ANCHOR_SIZE = 24;
    /** Similarity at or above which the anchor counts as visible (inventory open). */
    public static final double INVENTORY_ANCHOR_MATCH = 0.88;
    private final TesseractCliChatReader chatReader = new TesseractCliChatReader();
    private final BarReader barReader = new BarReader();
    private final AtomicBoolean chatBusy = new AtomicBoolean();
    // ---- Combat log ("Savaş logu"): Info box OCR for the Asas / Warrior combo measurement ----
    private volatile com.kotomate.core.config.CombatLogConfig combatLogConfig =
            com.kotomate.core.config.CombatLogConfig.load();
    private final com.kotomate.modules.combatlog.CombatLogReader combatLog =
            new com.kotomate.modules.combatlog.CombatLogReader(chatReader::readLinesScaled,
                    new com.kotomate.modules.combatlog.ComboStats(combatSettings(combatLogConfig)));
    private final AtomicBoolean combatLogBusy = new AtomicBoolean();
    private volatile long lastCombatLogMs = Long.MIN_VALUE;
    private volatile long lastChatOcrMs = Long.MIN_VALUE;
    private final Set<AutomationModule> disabledModules = new CopyOnWriteArraySet<>();
    private volatile boolean running;
    private volatile String pauseReason;

    private MainWorker mainWorker;
    private ActionWorker actionWorker;

    public AppContext() {
        // Real input goes out only while the game window is in front (Windows, via JNA).
        this(new HumanizedInputProvider(new com.kotomate.input.ForegroundGuardInputProvider(new RobotInputProvider(),
                com.kotomate.input.WindowControl::gameInFront, msg -> Log.warn("Girdi", msg))));
        gameInFront = com.kotomate.input.WindowControl::gameInFront;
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
            this.humanizedInput = inputProvider instanceof HumanizedInputProvider h ? h : null;
            applyInputConfig(inputConfig);
            this.dryRunInput = new DryRunInputProvider(inputProvider, this::onDryRunInput);
            this.dryRunInput.setTrace(s -> sessionLog.line("GİRDİ", s));
            this.inputProvider = dryRunInput;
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
        this.dryRunInput.setDryRun(loaded.safety().dryRun());
        this.blackBox = new BlackBoxRecorder(() -> profile.safety().blackBox());
        this.blackBox.install();
        combatLog.setLineSink(this::writeCombatLine);
        this.notifier = new Notifier(() -> profile.safety());
        this.barSpecs = List.of(loaded.hpBar(), loaded.mpBar());
        loadMobRefs(loaded);
        loadVipEmptySample();
        lootSlotSample = loadSample(LOOT_SLOT_TEMPLATE);
        for (int i = 1; i <= LOOT_MAX_CHESTS; i++) {
            CapturedFrame c = loadSample(LOOT_CHEST_TEMPLATE + i);
            if (c != null) lootChestSamples.add(c);
        }
        inventoryAnchorSample = loadSample(INVENTORY_ANCHOR_TEMPLATE);
        deathSample = loadSample(DEATH_TEMPLATE);
        disconnectSample = loadSample(DISCONNECT_TEMPLATE);
        weaponMainSample = loadSample(WEAPON_MAIN_TEMPLATE);
        weaponRecoverySample = loadSample(WEAPON_RECOVERY_TEMPLATE);
        genieCloseSample = loadSample(GENIE_CLOSE_TEMPLATE);
        for (String k : ProfileConfig.AsasConfig.SLOT_KEYS) {
            for (String page : BAR_PAGES) {
                CapturedFrame s = loadSample(asasSlotTemplate(page, k));
                if (s != null) asasSlotSamples.put(page + "." + k, s);
                CapturedFrame ar = loadSample(archerSlotTemplate(page, k));
                if (ar != null) archerSlotSamples.put(page + "." + k, ar);
            }
            // Icons learned before pages existed belong to the page that was read then.
            String readPage = loaded.asas().readBar();
            if (!asasSlotSamples.containsKey(readPage + "." + k)) {
                CapturedFrame old = loadSample("asas_slot_" + k);
                if (old != null) asasSlotSamples.put(readPage + "." + k, old);
            }
            CapturedFrame w = loadSample(warriorSlotTemplate(k));
            if (w != null) warriorSlotSamples.put(k, w);
        }
        for (ProfileConfig.SkillSlot b : loaded.warrior().buffs()) {
            CapturedFrame icon = loadSample(buffTemplate(Melee.WARRIOR, b.name()));
            if (icon != null) warriorBuffSamples.put(b.name(), icon);
        }
        for (ProfileConfig.SkillSlot b : loaded.asasBuffs().buffs()) {
            CapturedFrame icon = loadSample(buffTemplate(Melee.ASAS, b.name()));
            if (icon != null) asasBuffSamples.put(b.name(), icon);
        }
        for (ProfileConfig.SkillSlot b : loaded.archer().buffs().buffs()) {
            CapturedFrame icon = loadSample(buffTemplate(Melee.ARCHER, b.name()));
            if (icon != null) archerBuffSamples.put(b.name(), icon);
        }
        rebuildModules(true);

        // Başlat / Durdur (F10) ve acil durdurma (F12): tuşları hotkeys.properties'ten, Araçlar'dan değişir.
        this.hotkeyListener = hotkeyListener;
        syncStartStopKeys();
        Hotkey kill = killHotkey();
        if (kill != null) registerHotkey(kill, this::toggleKill);
        featureHotkeys().forEach((f, hk) -> registerHotkey(hk, () -> toggleFeature(f)));
        syncYereVurHotkey();
        syncToggleHotkey();
        this.snapshotPublisher.subscribe(this::onSnapshot);
        this.telegramRemote = new TelegramRemote(() -> profile.safety(), () -> profile.session().telegramCommands(),
                notifier, this::onRemoteCommand);
        this.telegramRemote.start();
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
                    // "icon_" files are pictures for the panel only, never matched on screen.
                    if (tf.name().startsWith("icon_")) continue;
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

    public ProfileConfig.Profile profile() {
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
        updated = linkMinor(old, updated);
        this.profile = updated;
        persist(updated);
        this.barSpecs = List.of(updated.hpBar(), updated.mpBar());
        dryRunInput.setDryRun(updated.safety().dryRun());
        boolean potsChanged = !old.hpPot().equals(updated.hpPot()) || !old.mpPot().equals(updated.mpPot())
                || !old.mainSkillBar().equals(updated.mainSkillBar())
                || !old.supply().minor().equals(updated.supply().minor())
                || old.supply().minorMinMp() != updated.supply().minorMinMp();
        if (potsChanged) rebuildModules(false);
        if (!old.warrior().yereVurKey().equals(updated.warrior().yereVurKey())) syncYereVurHotkey();
        if (!old.warrior().toggleKey().equals(updated.warrior().toggleKey())) syncToggleHotkey();
        notifyProfile(updated);
    }

    /**
     * "Minör ile birlikte başlat/durdur": while a melee class (Asas, Warrior, Archer) is picked and the option is on, switching
     * "Farm Aktif" on or off switches the minor potion the same way.
     */
    public static ProfileConfig.Profile linkMinor(ProfileConfig.Profile old, ProfileConfig.Profile updated) {
        ProfileConfig.SupplyConfig s = updated.supply();
        boolean melee = updated.asas().active() || updated.warrior().active() || updated.archer().active();
        boolean farmOn = updated.farm().enabled();
        if (!s.minorWithFarm() || !melee || old.farm().enabled() == farmOn || s.minor().enabled() == farmOn) {
            return updated;
        }
        Log.info("AppContext", "Minör farm ile birlikte " + (farmOn ? "açıldı" : "kapandı"));
        return updated.withSupply(s.withMinor(s.minor().withEnabled(farmOn), s.minorMinMp()));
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
        updateProfile("hp".equals(barName) ? p.withHpBar(spec) : p.withMpBar(spec));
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
        updateProfile(p.withFarm(f.withTargetRegion(new Rect(x0, y0, x1 - x0, y1 - y0)).withMobs(mobs)));
    }

    public synchronized void removeMob(String templateName) {
        ProfileConfig.Profile p = profile;
        FarmConfig f = p.farm();
        List<MobTarget> mobs = new ArrayList<>(f.mobs());
        mobs.removeIf(m -> m.templateName().equals(templateName));
        mobRefs.removeIf(r -> r.name().equals(templateName));
        updateProfile(p.withFarm(f.withMobs(mobs)));
    }

    public synchronized void onNovaPointPicked(ProfileConfig.Point2D pt) {
        if (pt == null) return;
        ProfileConfig.Profile p = profile;
        FarmConfig f = p.farm();
        List<ProfileConfig.Point2D> pts = new ArrayList<>(f.novaPoints());
        pts.add(pt);
        updateProfile(p.withFarm(f.withNovaPoints(pts)));
    }

    public synchronized void removeNovaPoint(int index) {
        ProfileConfig.Profile p = profile;
        FarmConfig f = p.farm();
        if (index < 0 || index >= f.novaPoints().size()) return;
        List<ProfileConfig.Point2D> pts = new ArrayList<>(f.novaPoints());
        pts.remove(index);
        updateProfile(p.withFarm(f.withNovaPoints(pts)));
    }

    // ---- Rpr & Değiştir / VIP Kasa --------------------------------------------------------------

    public RepairSwapModule repairModule() {
        return repairModule;
    }

    public VipStorageModule vipModule() {
        return vipModule;
    }

    public synchronized void onRepairWeaponPicked(ProfileConfig.Point2D pt) {
        if (pt == null) return;
        updateProfile(profile.withRepair(profile.repair().withWeaponSlot(pt)));
    }

    /** The game's inventory button (bottom-left bar): clicked instead of pressing I. Null clears it. */
    public synchronized void onInventoryButtonPicked(ProfileConfig.Point2D pt) {
        updateProfile(profile.withRepair(profile.repair().withInventoryButton(pt)));
    }

    public synchronized void onSwapItemPicked(ProfileConfig.Point2D pt) {
        if (pt == null) return;
        List<ProfileConfig.Point2D> items = new ArrayList<>(profile.repair().swapItems());
        items.add(pt);
        updateProfile(profile.withRepair(profile.repair().withSwapItems(items)));
    }

    private void updateExtras(java.util.function.UnaryOperator<ProfileConfig.RepairExtras> f) {
        updateProfile(profile.withRepair(profile.repair().withExtras(f.apply(profile.repair().extras()))));
    }

    /** "Sağlam silah kalmayınca Genie hammer'ı aç" on / off. */
    public synchronized void setGenieOnNoWeapon(boolean on) {
        updateExtras(x -> x.withGenieOnNoWeapon(on));
    }

    /**
     * One Genie point ({@code kind}: button, other, checkbox, close). The close button's picture is learned too
     * (pick it with the window open): the module checks it before clicking inside the window.
     */
    public synchronized void onGeniePointPicked(String kind, ProfileConfig.Point2D screen, ProfileConfig.Point2D local,
                                                CapturedFrame frame) {
        if (screen == null) return;
        if ("close".equals(kind) && frame != null && local != null) {
            CapturedFrame sample = SlotProbe.cropCentered(frame, local.x(), local.y(), 16, 16);
            if (sample != null) {
                genieCloseSample = sample;
                try {
                    FrameSaver.save(sample, GENIE_CLOSE_TEMPLATE);
                } catch (IOException e) {
                    Log.error("AppContext", "Genie kapat resmi kaydedilemedi: " + e.getMessage(), e);
                }
            }
        }
        updateExtras(x -> x.withGeniePoint(kind, screen));
    }

    /** "Takip yöntemi": durability (tooltip) instead of the icon colour. */
    public synchronized void setDurabilityMode(boolean on) {
        updateExtras(x -> x.withDurabilityMode(on));
    }

    public synchronized void setDurabilityMin(int v) {
        updateExtras(x -> x.withDurabilityMin(v));
    }

    /** The worn weapon's last durability read ("1645 / 11000"), or "" before any. */
    public String lastDurabilityText() {
        var d = repairModule == null ? null : repairModule.lastDurability();
        return d == null ? "" : d.current() + " / " + d.max();
    }

    /** "İki elde iki silah" on / off. */
    public synchronized void setDualWield(boolean on) {
        updateProfile(profile.withRepair(profile.repair().withDual(profile.repair().dual().withOn(on))));
    }

    public synchronized void onRightWeaponPicked(ProfileConfig.Point2D pt) {
        if (pt == null) return;
        updateProfile(profile.withRepair(profile.repair().withDual(profile.repair().dual().withRightSlot(pt))));
    }

    public synchronized void onRightSwapItemPicked(ProfileConfig.Point2D pt) {
        if (pt == null) return;
        List<ProfileConfig.Point2D> items = new ArrayList<>(profile.repair().dual().rightItems());
        items.add(pt);
        updateProfile(profile.withRepair(profile.repair().withDual(profile.repair().dual().withRightItems(items))));
    }

    public synchronized void removeRightSwapItem(int index) {
        List<ProfileConfig.Point2D> items = new ArrayList<>(profile.repair().dual().rightItems());
        if (index < 0 || index >= items.size()) return;
        items.remove(index);
        updateProfile(profile.withRepair(profile.repair().withDual(profile.repair().dual().withRightItems(items))));
    }

    public synchronized void removeSwapItem(int index) {
        List<ProfileConfig.Point2D> items = new ArrayList<>(profile.repair().swapItems());
        if (index < 0 || index >= items.size()) return;
        items.remove(index);
        updateProfile(profile.withRepair(profile.repair().withSwapItems(items)));
    }

    /** Manual item change: equips every listed item now (only while running, so the action worker executes it). */
    public boolean equipSwapItemsNow() {
        return running && repairModule.equipAll(actionQueue);
    }

    /** Stores one VIP calibration point: slot1, slotLast, button or vipSlot1. */
    public WeaponSwapModule weaponSwapModule() {
        return weaponSwapModule;
    }

    /**
     * Learns what the main ({@code recovery} false) or recovery weapon looks like where it is worn; the picked
     * point also becomes the worn-weapon slot. Pick while that weapon is equipped and the inventory is open.
     */
    public synchronized boolean onWeaponSamplePicked(boolean recovery, ProfileConfig.Point2D screenPt,
                                                     ProfileConfig.Point2D framePt, CapturedFrame frame) {
        if (screenPt == null || framePt == null || frame == null) return false;
        CapturedFrame sample = SlotProbe.cropCentered(frame, framePt.x(), framePt.y(), INVENTORY_ANCHOR_SIZE,
                INVENTORY_ANCHOR_SIZE);
        if (sample == null) return false;
        try {
            FrameSaver.save(sample, recovery ? WEAPON_RECOVERY_TEMPLATE : WEAPON_MAIN_TEMPLATE);
        } catch (IOException e) {
            Log.error("AppContext", "silah örneği kaydedilemedi: " + e.getMessage(), e);
        }
        if (recovery) weaponRecoverySample = sample;
        else weaponMainSample = sample;
        updateProfile(profile.withWeaponSwap(profile.weaponSwap().withEquippedSlot(screenPt)));
        return true;
    }

    public CapturedFrame weaponSample(boolean recovery) {
        return recovery ? weaponRecoverySample : weaponMainSample;
    }

    public synchronized void onWeaponSwapSlotPicked(ProfileConfig.Point2D pt) {
        updateProfile(profile.withWeaponSwap(profile.weaponSwap().withSwapSlot(pt)));
    }

    public synchronized void onTownClickPicked(ProfileConfig.Point2D pt) {
        updateProfile(profile.withSupply(profile.supply().withTownClick(pt)));
    }

    public synchronized void onVipPointPicked(String kind, ProfileConfig.Point2D pt) {
        if (pt == null) return;
        ProfileConfig.VipConfig v = profile.vip();
        ProfileConfig.VipConfig updated = switch (kind) {
            case "slot1" -> v.withSlot1(pt);
            case "slotLast" -> v.withSlotLast(pt);
            case "button" -> v.withVipButton(pt);
            case "vipSlot1" -> v.withVipSlot1(pt);
            default -> throw new IllegalArgumentException("unknown VIP point: " + kind);
        };
        updateProfile(profile.withVip(updated));
    }

    /**
     * Learns the empty-slot sample from a picked point on a captured frame (point in frame coordinates);
     * the sample is the grid's probe square, saved as {@value #VIP_EMPTY_TEMPLATE}.png.
     */
    public synchronized boolean onVipEmptySlotPicked(ProfileConfig.Point2D framePt, CapturedFrame frame) {
        ProfileConfig.VipConfig v = profile.vip();
        if (framePt == null || frame == null || !v.gridCalibrated()) return false;
        int size = v.probeSize();
        CapturedFrame sample = SlotProbe.cropCentered(frame, framePt.x(), framePt.y(), size, size);
        if (sample == null) return false;
        try {
            FrameSaver.save(sample, VIP_EMPTY_TEMPLATE);
        } catch (IOException e) {
            Log.error("AppContext", "boş slot örneği kaydedilemedi: " + e.getMessage(), e);
        }
        vipEmptySample = sample;
        notifyProfile(profile);
        return true;
    }

    public CapturedFrame vipEmptySample() {
        return vipEmptySample;
    }

    /** Manual dump (only while running). */
    public boolean dumpVipNow() {
        return running && vipModule.dumpNow(actionQueue);
    }

    private static CapturedFrame loadSample(String name) {
        try {
            Path png = FrameSaver.pathFor(name);
            if (Files.exists(png)) return FrameSaver.load(png);
        } catch (IOException | RuntimeException e) {
            Log.warn("AppContext", name + " yüklenemedi: " + e.getMessage());
        }
        return null;
    }

    // ---- Auto loot ----------------------------------------------------------------------------

    public LootConfig lootConfig() {
        return lootConfig;
    }

    /** Saves the loot settings and refreshes the pages and the control panel. */
    public synchronized void setLootConfig(LootConfig cfg) {
        if (cfg == null) return;
        lootConfig = cfg;
        try {
            cfg.save();
        } catch (IOException e) {
            Log.error("AppContext", "loot ayarları kaydedilemedi: " + e.getMessage(), e);
        }
        notifyProfile(profile);
    }

    public LootModule lootModule() {
        return lootModule;
    }

    public int lootChestCount() {
        return lootChestSamples.size();
    }

    public List<CapturedFrame> lootChestSamples() {
        return List.copyOf(lootChestSamples);
    }

    public CapturedFrame lootSlotSample() {
        return lootSlotSample;
    }

    /** Adds a chest picture from a box drawn around a chest on the ground. Returns a short Turkish result. */
    public synchronized String onLootChestPicked(CalibrationDialog.CapturedSelection sel) {
        if (sel == null || sel.crop() == null) return "Seçim iptal";
        if (sel.width() < 10 || sel.height() < 10) return "Kutu çok küçük; sandığın tamamını seç";
        if (lootChestSamples.size() >= LOOT_MAX_CHESTS) return "En fazla " + LOOT_MAX_CHESTS + " sandık örneği olur; önce temizle";
        // Only the chest itself: a box with much ground, the character or UI in it matches the ground, not the chest.
        CapturedFrame crop = sel.crop();
        int[] t = LootVision.trimChest(crop);
        if (t != null) crop = LootVision.crop(crop, t[0], t[1], t[2], t[3]);
        addLootChest(crop);
        return "Sandık örneği eklendi (" + lootChestSamples.size() + ", " + crop.width() + "×" + crop.height()
                + " px" + (t == null ? ", kırpılamadı: sandığa sıkı çiz" : ", sadece sandık kırpıldı") + ")";
    }

    private synchronized boolean addLootChest(CapturedFrame crop) {
        if (crop == null || lootChestSamples.size() >= LOOT_MAX_CHESTS) return false;
        lootChestSamples.add(crop);
        try {
            FrameSaver.save(crop, LOOT_CHEST_TEMPLATE + lootChestSamples.size());
        } catch (IOException e) {
            Log.error("AppContext", "sandık örneği kaydedilemedi: " + e.getMessage(), e);
        }
        notifyProfile(profile);
        return true;
    }

    /** Folder of the screens saved after kills in learning mode (~/.kotomate/loot-learn). */
    public static Path lootLearnDir() throws IOException {
        Path dir = FrameSaver.findTemplatesDir().getParent().resolve("loot-learn");
        Files.createDirectories(dir);
        return dir;
    }

    private void recordLootScreen(String name) {
        try {
            Path dir = lootLearnDir();
            try (var files = Files.list(dir)) {
                if (files.count() >= LOOT_MAX_RECORDS) return;
            }
            ChestSeen seen = scanChestSeen(true);
            if (seen == null || seen.area() == null) return;
            javax.imageio.ImageIO.write(FrameSaver.toBufferedImage(seen.area()), "png",
                    dir.resolve(FrameSaver.safeName(name) + ".png").toFile());
        } catch (IOException | RuntimeException e) {
            Log.warn("AppContext", "loot ekranı kaydedilemedi: " + e.getMessage());
        }
    }

    /** Forgets every chest picture. */
    public synchronized void clearLootChests() {
        for (int i = 1; i <= LOOT_MAX_CHESTS; i++) {
            try {
                Files.deleteIfExists(FrameSaver.pathFor(LOOT_CHEST_TEMPLATE + i));
            } catch (IOException e) {
                Log.warn("AppContext", "sandık örneği silinemedi: " + e.getMessage());
            }
        }
        lootChestSamples.clear();
        notifyProfile(profile);
    }

    /**
     * Learns the loot-window slot from a click in the middle of an EMPTY slot of an open loot window: the black
     * inside is followed to the slot frame and the whole slot (frame included) is saved as {@value #LOOT_SLOT_TEMPLATE}.
     */
    public synchronized String onLootSlotPicked(ProfileConfig.Point2D framePt, CapturedFrame frame) {
        if (framePt == null || frame == null) return "Seçim iptal";
        int[] r = LootVision.slotFromCenter(frame, framePt.x(), framePt.y());
        if (r == null) return "Burası boş bir loot kutusu gibi görünmüyor; boş (siyah) bir kutunun ortasına tıkla";
        CapturedFrame sample = com.kotomate.vision.SlotProbe.cropCentered(frame, r[0] + r[2] / 2, r[1] + r[3] / 2,
                r[2] - r[2] % 2, r[3] - r[3] % 2);
        if (sample == null) return "Kutu kesilemedi";
        try {
            FrameSaver.save(sample, LOOT_SLOT_TEMPLATE);
        } catch (IOException e) {
            Log.error("AppContext", "loot kutusu kaydedilemedi: " + e.getMessage(), e);
        }
        lootSlotSample = sample;
        notifyProfile(profile);
        return "Loot kutusu kaydedildi (" + sample.width() + "×" + sample.height() + " px)";
    }

    /** Saves a box drawn on the screen as the chest search area (relative to the game's client area). */
    public synchronized String onLootAreaPicked(CalibrationDialog.CapturedSelection sel) {
        if (sel == null) return "Seçim iptal";
        int[] client = gameClient();
        if (client == null) return "Oyun penceresi bulunamadı; alan kaydedilmedi";
        setLootConfig(lootConfig.withSearchArea(new Rect(sel.screenX() - client[0], sel.screenY() - client[1],
                sel.width(), sel.height())));
        return "Arama alanı kaydedildi";
    }

    /** A background chest search result older than this is not used (the camera may have moved). */
    static final long LOOT_SCAN_FRESH_MS = 1_500;

    private record TimedCandidate(LootModule.Candidate candidate, long atMs) {
    }

    private final AtomicBoolean lootScanBusy = new AtomicBoolean();
    private volatile TimedCandidate lootScanResult;

    private LootModule.Eyes lootEyes() {
        return new LootModule.Eyes() {
            @Override
            public boolean ready() {
                return lootSlotSample != null && !lootChestSamples.isEmpty();
            }

            /**
             * The chest search (a few hundred ms with large chest pictures) runs on its own thread, so the main
             * loop, and with it the combo, never waits for it: each call starts a search when none is running and
             * returns the newest finished result once, if it is at most {@link #LOOT_SCAN_FRESH_MS} old.
             */
            @Override
            public LootModule.Candidate bestChest() {
                long now = System.currentTimeMillis();
                if (lootScanBusy.compareAndSet(false, true)) {
                    Thread.ofVirtual().start(() -> {
                        try {
                            ChestSeen seen = scanChestSeen(false);
                            LootVision.Chest c = seen == null ? null : seen.chest();
                            lootScanResult = c == null ? null : new TimedCandidate(new LootModule.Candidate(
                                    new ProfileConfig.Point2D(c.x(), c.y()), c.score(), seen.crop()),
                                    System.currentTimeMillis());
                        } catch (RuntimeException e) {
                            Log.warn("Oto Loot", "sandık arama hatası: " + e.getMessage());
                        } finally {
                            lootScanBusy.set(false);
                        }
                    });
                }
                TimedCandidate r = lootScanResult;
                if (r == null || now - r.atMs() > LOOT_SCAN_FRESH_MS) return null;
                lootScanResult = null; // used once
                return r.candidate();
            }

            @Override
            public Boolean targetAlive() {
                VisionEngine.Region r = targetRegion();
                CapturedFrame f = lastFrame;
                if (r == null || f == null) return null;
                return com.kotomate.vision.NameplateInk.barPixels(f, r.x(), r.y(), r.width(), r.height())
                        >= com.kotomate.vision.NameplateInk.MIN_BAR_PIXELS;
            }

            @Override
            public void learn(LootModule.Candidate c) {
                if (c.picture() != null) addLootChest(c.picture());
            }

            @Override
            public void record(String name) {
                recordLootScreen(name);
            }

            @Override
            public List<LootModule.SlotView> slots(ProfileConfig.Point2D near) {
                List<LootModule.SlotView> out = new ArrayList<>();
                for (LootVision.Slot s : scanLootWindow(near)) {
                    out.add(new LootModule.SlotView(new ProfileConfig.Point2D(s.centerX(), s.centerY()), s.empty()));
                }
                return out;
            }
        };
    }

    /** Best chest match in the search area, in SCREEN coordinates (score may be under the threshold); null: none. */
    LootVision.Chest scanChest() {
        ChestSeen s = scanChestSeen(false);
        return s == null ? null : s.chest();
    }

    /** A chest search: the match (screen coordinates), the screen cut where it matched, and the searched area. */
    private record ChestSeen(LootVision.Chest chest, CapturedFrame crop, CapturedFrame area) {
    }

    /** {@code areaOnly}: just capture the search area (no samples needed). */
    private ChestSeen scanChestSeen(boolean areaOnly) {
        int[] client = gameClient();
        if (client == null || (!areaOnly && lootChestSamples.isEmpty())) return null;
        Rect a = lootConfig.areaIn(client[2], client[3]);
        int x = client[0] + Math.max(0, a.x());
        int y = client[1] + Math.max(0, a.y());
        int w = Math.min(a.width(), client[2] - Math.max(0, a.x()));
        int h = Math.min(a.height(), client[3] - Math.max(0, a.y()));
        if (w <= 0 || h <= 0) return null;
        CapturedFrame frame = captureSource.captureRegion(x, y, w, h);
        if (frame == null || areaOnly) return new ChestSeen(null, null, frame);
        LootVision.Chest c = LootVision.bestChest(frame, lootChestSamples);
        if (c == null) return new ChestSeen(null, null, frame);
        CapturedFrame crop = com.kotomate.vision.SlotProbe.cropCentered(frame, c.x(), c.y(),
                c.width() - c.width() % 2, c.height() - c.height() % 2);
        return new ChestSeen(new LootVision.Chest(c.x() + x, c.y() + y, c.score(), c.width(), c.height()), crop,
                frame);
    }

    /** Loot-window slots near a screen point, in SCREEN coordinates, top to bottom; empty: no window. */
    List<LootVision.Slot> scanLootWindow(ProfileConfig.Point2D near) {
        CapturedFrame slot = lootSlotSample;
        int[] client = gameClient();
        if (slot == null || client == null || near == null) return List.of();
        int x0 = Math.max(client[0], near.x() - 360);
        int y0 = Math.max(client[1], near.y() - 400);
        int x1 = Math.min(client[0] + client[2], near.x() + 360);
        int y1 = Math.min(client[1] + client[3], near.y() + 400);
        if (x1 - x0 < slot.width() || y1 - y0 < slot.height()) return List.of();
        CapturedFrame frame = captureSource.captureRegion(x0, y0, x1 - x0, y1 - y0);
        List<LootVision.Slot> out = new ArrayList<>();
        for (LootVision.Slot s : LootVision.findSlots(frame, slot, lootConfig.slotThreshold(), near.x() - x0,
                near.y() - y0)) {
            out.add(new LootVision.Slot(s.x() + x0, s.y() + y0, s.width(), s.height(), s.score(), s.empty()));
        }
        return out;
    }

    /** One look at the screen for the "Test Et" button: chest score and loot window slots. */
    public String testLoot() {
        if (gameClient() == null) return "Oyun penceresi bulunamadı";
        StringBuilder sb = new StringBuilder();
        LootVision.Chest c = scanChest();
        if (lootChestSamples.isEmpty()) sb.append("Sandık örneği yok");
        else if (c == null) sb.append("Sandık aranamadı");
        else sb.append(String.format("Sandık: %%%d benzerlik (%d, %d)%s", Math.round(c.score() * 100), c.x(), c.y(),
                c.score() >= lootConfig.chestThreshold() ? " → BULUNDU" : " → eşiğin altında"));
        if (lootSlotSample == null) {
            sb.append(" · Loot kutusu seçilmedi");
        } else {
            int[] client = gameClient();
            ProfileConfig.Point2D near = c != null ? new ProfileConfig.Point2D(c.x(), c.y())
                    : new ProfileConfig.Point2D(client[0] + client[2] / 2, client[1] + client[3] / 2);
            List<LootVision.Slot> slots = scanLootWindow(near);
            if (slots.isEmpty()) sb.append(" · Loot penceresi görünmüyor");
            else sb.append(" · Loot penceresi: ").append(slots.size()).append(" kutu, ")
                    .append(slots.stream().filter(s -> !s.empty()).count()).append(" dolu");
        }
        return sb.toString();
    }

    // ---- Inventory anchor ---------------------------------------------------------------------

    /**
     * Learns the inventory anchor: a {@value #INVENTORY_ANCHOR_SIZE}px square of the open inventory window around
     * the picked point (frame coordinates), saved as {@value #INVENTORY_ANCHOR_TEMPLATE}.png. Pick something that
     * only exists while the inventory is open and does not change (window title, a frame corner).
     */
    public synchronized boolean onInventoryAnchorPicked(ProfileConfig.Point2D screenPt, ProfileConfig.Point2D framePt,
                                                        CapturedFrame frame) {
        if (screenPt == null || framePt == null || frame == null) return false;
        CapturedFrame sample = SlotProbe.cropCentered(frame, framePt.x(), framePt.y(), INVENTORY_ANCHOR_SIZE,
                INVENTORY_ANCHOR_SIZE);
        if (sample == null) return false;
        try {
            FrameSaver.save(sample, INVENTORY_ANCHOR_TEMPLATE);
        } catch (IOException e) {
            Log.error("AppContext", "envanter referansı kaydedilemedi: " + e.getMessage(), e);
        }
        inventoryAnchorSample = sample;
        updateProfile(profile.withInventoryAnchor(screenPt));
        return true;
    }

    /**
     * Learns the inventory anchor from an area (screen = frame coordinates) of the open inventory window, e.g. the
     * close button and the frame around it: a bigger fixed area tells open from closed more surely than one icon.
     * Returns a line for the UI.
     */
    public synchronized String onInventoryAnchorArea(int x, int y, int width, int height) {
        int w = width & ~1;
        int h = height & ~1;
        if (w < 8 || h < 8) return "Alan çok küçük";
        CapturedFrame frame = captureSource.capture();
        if (frame == null) return "Ekran alınamadı, tekrar deneyin";
        int cx = x + w / 2;
        int cy = y + h / 2;
        CapturedFrame sample = SlotProbe.cropCentered(frame, cx, cy, w, h);
        if (sample == null) return "Alan ekran dışında, tekrar deneyin";
        try {
            FrameSaver.save(sample, INVENTORY_ANCHOR_TEMPLATE);
        } catch (IOException e) {
            Log.error("AppContext", "envanter referansı kaydedilemedi: " + e.getMessage(), e);
        }
        inventoryAnchorSample = sample;
        updateProfile(profile.withInventoryAnchor(new ProfileConfig.Point2D(cx, cy)));
        Log.info("AppContext", "Envanter referansı alan olarak seçildi: " + w + "x" + h + " (" + cx + ", " + cy + ")");
        return "Envanter referansı: " + w + "x" + h;
    }

    public CapturedFrame inventoryAnchorSample() {
        return inventoryAnchorSample;
    }

    /** True when an inventory anchor point and sample exist. */
    public boolean inventoryAnchorReady() {
        return profile.inventoryAnchor() != null && inventoryAnchorSample != null;
    }

    /** Anchor similarity on {@code frame} (0 without an anchor). */
    double inventoryAnchorSimilarity(CapturedFrame frame) {
        ProfileConfig.Point2D a = profile.inventoryAnchor();
        CapturedFrame sample = inventoryAnchorSample;
        if (a == null || sample == null || frame == null) return 0.0;
        return SlotProbe.similarity(frame, a.x(), a.y(), sample);
    }

    boolean inventoryOpen(CapturedFrame frame) {
        return inventoryAnchorSimilarity(frame) >= INVENTORY_ANCHOR_MATCH;
    }

    private InventoryGate inventoryGate() {
        // Only while the game is in front: a toggle the foreground guard holds back must not count as a failure.
        return new InventoryGate(captureSource::capture, this::inventoryOpen,
                () -> inventoryAnchorReady() && !Boolean.FALSE.equals(gameInFront()),
                this::onInventoryFailed, () -> profile.repair().inventoryButton());
    }

    private volatile java.util.function.Supplier<Boolean> gameInFront = () -> null;

    /** TRUE / FALSE when the game window can be found, else null. */
    private Boolean gameInFront() {
        try {
            return gameInFront.get();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Live inventory check for the UI: anchor crop, similarity, and whether an anchor exists. */
    public ProbePreview previewInventory() {
        ProfileConfig.Point2D a = profile.inventoryAnchor();
        if (a == null || inventoryAnchorSample == null) return new ProbePreview(null, 0, false);
        CapturedFrame frame = captureSource.capture();
        if (frame == null) return new ProbePreview(null, 0, false);
        int w = inventoryAnchorSample.width();
        int h = inventoryAnchorSample.height();
        return new ProbePreview(crop(frame, new Rect(a.x() - w / 2, a.y() - h / 2, w, h)),
                inventoryAnchorSimilarity(frame), true);
    }

    private void loadVipEmptySample() {
        try {
            Path png = FrameSaver.pathFor(VIP_EMPTY_TEMPLATE);
            if (Files.exists(png)) vipEmptySample = FrameSaver.load(png);
        } catch (IOException | RuntimeException e) {
            Log.warn("AppContext", "boş slot örneği yüklenemedi: " + e.getMessage());
        }
    }

    /** Per-frame probe values for the repair and VIP modules (only for enabled, calibrated modules). */
    Map<String, Double> probes(CapturedFrame frame) {
        Map<String, Double> out = new HashMap<>();
        long t0 = System.nanoTime();
        boolean anchor = inventoryAnchorReady();
        boolean invOpen = !anchor || inventoryOpen(frame);
        loopTimer.since("prob.envanter", t0);
        t0 = System.nanoTime();
        if (anchor) out.put(RepairSwapModule.INVENTORY_PROBE, invOpen ? 1.0 : 0.0);
        ProfileConfig.RepairConfig r = profile.repair();
        // The weapon icon and the inventory slots are only visible while the inventory is open.
        if (r.enabled() && r.weaponSlot() != null && invOpen) {
            out.put(RepairSwapModule.PROBE, SlotProbe.redRatio(frame, r.weaponSlot().x(), r.weaponSlot().y(),
                    r.probeSize()));
        }
        if (r.enabled() && r.dual().rightWatched() && invOpen) {
            out.put(RepairSwapModule.RIGHT_PROBE, SlotProbe.redRatio(frame, r.dual().rightSlot().x(),
                    r.dual().rightSlot().y(), r.probeSize()));
        }
        ProfileConfig.VipConfig v = profile.vip();
        CapturedFrame empty = vipEmptySample;
        if (v.enabled() && empty != null && v.gridCalibrated() && !v.transferSlots().isEmpty() && invOpen) {
            out.put(VipStorageModule.PROBE,
                    VipStorageModule.fullCount(v, frame, empty, false) / (double) v.transferSlots().size());
        }
        loopTimer.since("prob.tamir+vip", t0);
        t0 = System.nanoTime();
        ProfileConfig.AsasConfig a = meleeCombo();
        Map<String, CapturedFrame> samples = slotSamples();
        if (a.active() && a.readCooldown() && a.barCalibrated()) {
            List<ProfileConfig.SkillSlot> read = new ArrayList<>(a.skills());
            ProfileConfig.WarriorConfig w = profile.warrior();
            // "Animasyon iptal" waits for its attack skill's icon, which need not be in the priority list.
            if (warriorSelected() && w.cancel().on()) {
                read.add(new ProfileConfig.SkillSlot("Atak", w.attackBar(), w.attackSlot(), 0, true));
            }
            // "Sıralı kombo" waits for each of its own skills' icons.
            if (warriorSelected() && w.order().on()) read.addAll(w.order().skills());
            boolean pages = !warriorSelected(); // Asas, Archer: icons per bar page, the module reads the page showing
            for (ProfileConfig.SkillSlot s : read) {
                if (!s.enabled() || (!pages && !s.barKey().equals(a.readBar()))) continue;
                CapturedFrame sample = samples.get(pages ? s.barKey() + "." + s.slotKey() : s.slotKey());
                ProfileConfig.Point2D c = a.slotCenter(s.slotKey());
                if (sample == null || c == null) continue;
                out.put(pages ? MeleeComboModule.pageProbe(s) : MeleeComboModule.SLOT_PROBE + s.slotKey(),
                        SlotProbe.similarity(frame, c.x(), c.y(), sample));
            }
        }
        loopTimer.since("prob.skill", t0);
        out.putAll(loopTimer.time("prob.buff", () -> buffProbes(frame)));
        out.putAll(combatLogProbes(frame.timestampMs()));
        return out;
    }

    // ---- Combat log ("Savaş logu") ----------------------------------------------------------------

    /** Snapshot probe prefix of the combat log numbers: combat.dps, combat.sekmeRate ... */
    public static final String COMBAT_PROBE = "combat.";

    public com.kotomate.core.config.InputConfig inputConfig() {
        return inputConfig;
    }

    /** Saves the click timing (input.properties); the next click uses it. */
    public synchronized void setInputConfig(com.kotomate.core.config.InputConfig cfg) {
        if (cfg == null) return;
        inputConfig = cfg;
        applyInputConfig(cfg);
        try {
            cfg.save();
        } catch (java.io.IOException e) {
            Log.warn("Girdi", "Tıklama ayarı kaydedilemedi: " + e.getMessage());
        }
    }

    private void applyInputConfig(com.kotomate.core.config.InputConfig cfg) {
        if (humanizedInput != null) {
            // Only the real app: tests that pass their own input keep the fixed defaults.
            humanizedInput.setMouseTiming(new com.kotomate.input.MouseTiming(cfg.clickSettleMs(), cfg.clickHoldMs()));
            com.kotomate.modules.GameClick.setTiming(cfg.clickSettleMs(), cfg.clickHoldMs());
        }
    }

    public com.kotomate.core.config.CombatLogConfig combatLogConfig() {
        return combatLogConfig;
    }

    /** Saves the combat log settings (combatlog.properties); the measurement window follows at once. */
    public synchronized void setCombatLogConfig(com.kotomate.core.config.CombatLogConfig cfg) {
        if (cfg == null) return;
        combatLogConfig = cfg;
        combatLog.stats().setSettings(combatSettings(cfg));
        try {
            cfg.save();
        } catch (java.io.IOException e) {
            Log.warn("Savaş logu", "Ayar kaydedilemedi: " + e.getMessage());
        }
    }

    /** "Log Alanı Seç": the dragged frame's screen box becomes the Info box area (frame = screen coordinates). */
    public String setCombatLogArea(int x, int y, int width, int height) {
        if (width < 8 || height < 8) return "Alan çok küçük";
        setCombatLogConfig(combatLogConfig.withArea(new Rect(x, y, width, height)));
        combatLog.reset();
        return "Log alanı: " + x + ", " + y + " " + width + "x" + height;
    }

    /** "Sıfırla": the numbers and the remembered lines start over. */
    public void resetCombatStats() {
        combatLog.reset();
    }

    /** The last lines read from the Info box with what they were understood as (to check the OCR). */
    public List<com.kotomate.modules.combatlog.CombatLogReader.Line> combatRecentLines() {
        return combatLog.recentLines();
    }

    /** True while the Info box is being read (option on, area set, Asas / Warrior farm on). */
    public boolean combatLogRunning() {
        return running && combatLogActive();
    }

    /** The live combo numbers measured from the Info box (empty until something was read). */
    public com.kotomate.modules.combatlog.ComboStats.Snapshot combatStats() {
        return combatLog.stats().snapshot(System.currentTimeMillis());
    }

    private static com.kotomate.modules.combatlog.ComboStats.Settings combatSettings(
            com.kotomate.core.config.CombatLogConfig c) {
        var d = com.kotomate.modules.combatlog.ComboStats.Settings.DEFAULT;
        return new com.kotomate.modules.combatlog.ComboStats.Settings(c.windowS() * 1_000L, c.sekmePercent(),
                c.sekmeFloor(), d.attributeMs(), d.minSamples());
    }

    /** Reading runs while an Asas or Warrior farm is on and the Info box area is set. */
    private boolean combatLogActive() {
        Melee m = meleeSelected();
        return combatLogConfig.ready() && profile.farm().enabled() && (m == Melee.ASAS || m == Melee.WARRIOR)
                && meleeCombo().active();
    }

    /** The numbers as snapshot probes (combat.dps, combat.skillsPerSec, combat.sekmeRate ...) while reading. */
    private Map<String, Double> combatLogProbes(long now) {
        if (!combatLogActive()) return Map.of();
        var st = combatLog.stats().snapshot(now);
        if (st.spanMs() <= 0) return Map.of();
        Map<String, Double> m = new HashMap<>();
        m.put(COMBAT_PROBE + "skillsPerSec", st.skillsPerSec());
        m.put(COMBAT_PROBE + "dps", st.dps());
        m.put(COMBAT_PROBE + "avgSkillDamage", st.avgSkillDamage());
        m.put(COMBAT_PROBE + "avgRDamage", st.avgRDamage());
        m.put(COMBAT_PROBE + "sekmeRate", st.sekmeRate());
        m.put(COMBAT_PROBE + "sekme", (double) (st.sekme() + st.failed()));
        return m;
    }

    // ---- Oto-ayar: trial-and-measure search of the combo timings ---------------------------------

    /** Each trial starts measuring this long after its values were set (the old rhythm has to end first). */
    static final long TUNE_WARMUP_MS = 3_000;
    /** A trial with fewer skill uses than this measured nothing (no mob around): it is run again. */
    static final int TUNE_MIN_USES = 10;

    /** What the "Oto-ayar" panel shows. */
    public record TuneStatus(boolean active, boolean done, String phase, long trialLeftMs, String currentValues,
                             String bestValues, List<com.kotomate.modules.combatlog.ComboTuner.Trial> trials,
                             String message, List<com.kotomate.modules.combatlog.ComboTuner.Knob> knobs) {
    }

    private com.kotomate.modules.combatlog.ComboTuner tuner;
    private Melee tuneClass;
    private List<com.kotomate.modules.combatlog.ComboTuner.Knob> tuneKnobs = List.of();
    private com.kotomate.modules.combatlog.ComboStats.Snapshot trialStartSnap;
    private long trialStartMs = -1;
    private long tuneTrialMs = 25_000;
    private long lastTuneTickMs;
    private String tuneMessage = "";

    /**
     * Starts the search for the farm that is set up (Asas or Warrior, combat log on and its area set). Each trial
     * runs {@code trialS} seconds of farming; {@code sekmeLimitPercent} is the highest acceptable sekme + failed
     * rate. The values are tried live (saved in the profile); {@link #stopTune} puts the starting ones back,
     * {@link #applyTune} keeps the best.
     */
    public synchronized String startTune(double sekmeLimitPercent, int trialS) {
        Melee m = meleeSelected();
        if (m != Melee.ASAS && m != Melee.WARRIOR) return "Oto-ayar sadece Asas ve Warrior farmında çalışır";
        if (!combatLogConfig.ready()) return "Önce Kombo Ölçümü'nü aç ve log alanını seç";
        if (tuner != null && !tuner.done()) return "Oto-ayar zaten çalışıyor";
        List<com.kotomate.modules.combatlog.ComboTuner.Knob> knobs = ComboTuneTarget.knobs(profile, m);
        if (knobs.isEmpty()) return "Bu modda ayarlanacak süre yok (Tek skill spam)";
        tuneKnobs = knobs;
        tuneClass = m;
        tuner = new com.kotomate.modules.combatlog.ComboTuner(knobs, ComboTuneTarget.values(profile, m),
                Math.max(0, sekmeLimitPercent) / 100.0, TUNE_MIN_USES);
        tuneTrialMs = Math.max(10, trialS) * 1_000L;
        trialStartMs = -1;
        trialStartSnap = null;
        tuneMessage = "Başladı: farm çalışırken her deneme " + tuneTrialMs / 1000 + " sn sürer";
        Log.info("Oto-ayar", tuneMessage + " (" + ComboTuneTarget.describe(knobs, tuner.current()) + ")");
        return tuneMessage;
    }

    /** "Durdur": the search ends and the values it started from are put back. */
    public synchronized String stopTune() {
        if (tuner == null) return "Oto-ayar çalışmıyor";
        updateProfile(ComboTuneTarget.apply(profile, tuneClass, tuner.original()));
        tuner = null;
        tuneMessage = "Durduruldu, eski değerler geri yüklendi";
        Log.info("Oto-ayar", tuneMessage);
        return tuneMessage;
    }

    /** "Uygula": the best trial's values are kept (saved); the search ends. */
    public synchronized String applyTune() {
        if (tuner == null) return "Oto-ayar çalışmıyor";
        var best = tuner.best();
        if (best == null) return "Sekme sınırının altında kalan deneme yok; \"Durdur\" ile eski değerlere dön";
        updateProfile(ComboTuneTarget.apply(profile, tuneClass, best.values()));
        String d = ComboTuneTarget.describe(tuneKnobs, best.values());
        tuner = null;
        tuneMessage = "Uygulandı: " + d;
        Log.info("Oto-ayar", tuneMessage);
        return tuneMessage;
    }

    public synchronized TuneStatus tuneStatus() {
        if (tuner == null) return new TuneStatus(false, false, "", 0, "", "", List.of(), tuneMessage, List.of());
        var best = tuner.best();
        long left = trialStartMs < 0 || tuner.done() ? 0
                : Math.max(0, tuneTrialMs - (lastTuneTickMs - trialStartMs));
        return new TuneStatus(!tuner.done(), tuner.done(), tuner.phase(), left,
                ComboTuneTarget.describe(tuneKnobs, tuner.current()),
                best == null ? "" : ComboTuneTarget.describe(tuneKnobs, best.values()), tuner.trials(),
                tuneMessage, tuneKnobs);
    }

    /** Runs on every frame: times the trials while the farm runs, pauses (and restarts the trial) when it does not. */
    private synchronized void tuneTick(long now) {
        lastTuneTickMs = now;
        if (tuner == null || tuner.done()) return;
        if (!combatLogRunning() || meleeSelected() != tuneClass) {
            trialStartMs = -1;
            return;
        }
        if (trialStartMs < 0) {
            trialStartMs = now + TUNE_WARMUP_MS;
            trialStartSnap = null;
            return;
        }
        if (now < trialStartMs) return;
        var stats = combatLog.stats().snapshot(now);
        if (trialStartSnap == null) {
            trialStartSnap = stats;
            trialStartMs = now;
            return;
        }
        if (stats.sessionSkillUses() < trialStartSnap.sessionSkillUses()) { // "Sıfırla" during the trial
            trialStartMs = -1;
            return;
        }
        if (now - trialStartMs < tuneTrialMs) return;
        var m = com.kotomate.modules.combatlog.ComboTuner.Measure.between(trialStartSnap, stats, now - trialStartMs);
        boolean counted = tuner.finishTrial(m);
        if (!counted) {
            tuneMessage = "Deneme az skill ya da çok düşük hasar ölçtü (mob yok / loot / koşu?), tekrar deneniyor";
        } else {
            var t = tuner.trials().getLast();
            tuneMessage = String.format(java.util.Locale.ROOT, "Deneme %d: %.0f hasar/sn, sekme %%%.0f%s", t.no(),
                    t.dps(), t.sekmeRate() * 100, t.ok() ? "" : " (sınır üstü)")
                    + (t.no() == 1 ? String.format(java.util.Locale.ROOT, " — başlangıç; sekme sınırı %%%.0f",
                    tuner.limit() * 100) : "");
            Log.info("Oto-ayar", tuneMessage + " — " + ComboTuneTarget.describe(tuneKnobs, t.values()));
        }
        if (tuner.done()) {
            var best = tuner.best();
            updateProfile(ComboTuneTarget.apply(profile, tuneClass, best != null ? best.values() : tuner.original()));
            tuneMessage = best == null ? "Bitti: sınırın altında deneme yok, eski değerlerle devam"
                    : "Bitti. En iyi: " + ComboTuneTarget.describe(tuneKnobs, best.values())
                    + " — kaydetmek için Uygula, eskiye dönmek için Durdur";
            Log.info("Oto-ayar", tuneMessage);
            return;
        }
        updateProfile(ComboTuneTarget.apply(profile, tuneClass, tuner.current()));
        trialStartMs = now + TUNE_WARMUP_MS;
        trialStartSnap = null;
    }

    /**
     * Every new Info box line goes to ~/.kotomate/logs/combatlog-YYYYMMDD.txt with its time and what it was read as,
     * so the real log text can be checked afterwards (OCR quality, line formats, the combo rhythm).
     */
    private void writeCombatLine(long atMs, com.kotomate.modules.combatlog.CombatLogReader.Line l) {
        try {
            java.nio.file.Path dir = ProfileConfig.defaultPath().resolveSibling("logs");
            Files.createDirectories(dir);
            java.time.LocalDateTime t = java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(atMs),
                    java.time.ZoneId.systemDefault());
            String file = "combatlog-" + t.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE) + ".txt";
            String row = t.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss.SSS")) + "  " + l.text()
                    + "  =>  " + l.meaning() + System.lineSeparator();
            Files.writeString(dir.resolve(file), row, java.nio.charset.StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException e) {
            if (!combatFileWarned) {
                combatFileWarned = true;
                Log.warn("Savaş logu", "satır dosyası yazılamadı: " + e.getMessage());
            }
        }
    }

    private volatile boolean combatFileWarned;

    /** Every {@code intervalMs} the Info box is OCR'd on a virtual thread (one read at a time). */
    private void onFrameForCombatLog(CapturedFrame frame) {
        if (!combatLogActive()) return;
        com.kotomate.core.config.CombatLogConfig c = combatLogConfig;
        long now = frame.timestampMs();
        if (lastCombatLogMs != Long.MIN_VALUE && now - lastCombatLogMs < c.intervalMs()) return;
        CapturedFrame crop = crop(frame, c.area());
        if (crop == null || !combatLogBusy.compareAndSet(false, true)) return;
        lastCombatLogMs = now;
        Thread.ofVirtual().start(() -> {
            try {
                combatLog.read(crop, now);
            } catch (RuntimeException e) {
                Log.warn("Savaş logu", "okuma hatası: " + e.getMessage());
            } finally {
                combatLogBusy.set(false);
            }
        });
    }

    // ---- Buff detection (Asas, Warrior and Archer) ----------------------------------------------

    /** The melee classes on the shared combo engine. */
    public enum Melee {
        ASAS, WARRIOR, ARCHER
    }

    static String buffTemplate(Melee c, String buffName) {
        String prefix = switch (c) {
            case WARRIOR -> "warrior_buff_";
            case ARCHER -> "archer_buff_";
            case ASAS -> "asas_buff_";
        };
        return prefix + buffName.replaceAll("[^A-Za-z0-9]", "_");
    }

    private ProfileConfig.BuffConfig buffConfig(Melee c) {
        return switch (c) {
            case WARRIOR -> profile.warrior().buffConfig();
            case ARCHER -> profile.archer().buffs();
            case ASAS -> profile.asasBuffs();
        };
    }

    private Map<String, CapturedFrame> buffSamples(Melee c) {
        return switch (c) {
            case WARRIOR -> warriorBuffSamples;
            case ARCHER -> archerBuffSamples;
            case ASAS -> asasBuffSamples;
        };
    }

    /** The melee class picked on the Farm page, or null (Mage). */
    public Melee meleeSelected() {
        if (profile.asas().active()) return Melee.ASAS;
        if (profile.warrior().active()) return Melee.WARRIOR;
        if (profile.archer().active()) return Melee.ARCHER;
        return null;
    }

    /**
     * Similarity of each enabled, learned buff icon of the running melee class (Asas, Warrior, Archer) to its best place
     * in that class' buff area (one probe per buff index).
     */
    private Map<String, Double> buffProbes(CapturedFrame frame) {
        Map<String, Double> out = new HashMap<>();
        Melee cls = meleeSelected();
        if (cls == null) return out;
        ProfileConfig.BuffConfig bc = buffConfig(cls);
        Map<String, CapturedFrame> samples = buffSamples(cls);
        Rect area = bc.detect().area();
        if (area == null || samples.isEmpty()) return out;
        CapturedFrame shot = crop(frame, area);
        if (shot == null) return out;
        String prefix = switch (cls) {
            case WARRIOR -> com.kotomate.modules.ComboStyle.WARRIOR_BUFF_PROBE;
            case ARCHER -> com.kotomate.modules.ComboStyle.ARCHER_BUFF_PROBE;
            case ASAS -> com.kotomate.modules.ComboStyle.ASAS_BUFF_PROBE;
        };
        for (int i = 0; i < bc.buffs().size(); i++) {
            ProfileConfig.SkillSlot b = bc.buffs().get(i);
            CapturedFrame sample = samples.get(b.name());
            if (!b.enabled() || sample == null) continue;
            out.put(prefix + i, buffScore(shot, sample));
        }
        return out;
    }

    private static double buffScore(CapturedFrame area, CapturedFrame sample) {
        try {
            var m = new com.kotomate.vision.TemplateMatcher(0.0).match(area, sample, "buff");
            double c = m == null ? 0.0 : m.confidence();
            return Double.isNaN(c) ? 0.0 : Math.max(0.0, c);
        } catch (RuntimeException e) {
            return 0.0;
        }
    }

    /** Buff area of the class from two picked corners (screen coordinates). */
    public synchronized String setBuffArea(Melee cls, ProfileConfig.Point2D a, ProfileConfig.Point2D b) {
        if (a == null || b == null) return "Seçim iptal";
        Rect r = new Rect(Math.min(a.x(), b.x()), Math.min(a.y(), b.y()), Math.abs(a.x() - b.x()),
                Math.abs(a.y() - b.y()));
        if (r.width() < BUFF_ICON_SIZE || r.height() < BUFF_ICON_SIZE) return "Alan çok küçük, tekrar seç";
        ProfileConfig.BuffConfig bc = buffConfig(cls);
        ProfileConfig.BuffConfig n = bc.withDetect(bc.detect().withArea(r));
        updateProfile(switch (cls) {
            case WARRIOR -> profile.withWarrior(profile.warrior().withBuffConfig(n));
            case ARCHER -> profile.withArcher(profile.archer().withBuffs(n));
            case ASAS -> profile.withAsasBuffs(n);
        });
        return "Buff alanı: " + r.x() + ", " + r.y() + " " + r.width() + "x" + r.height();
    }

    /** Learns buff {@code name}'s icon from the middle of the icon at {@code pt} (buff active). Not on FX thread. */
    public String learnBuff(Melee cls, String name, ProfileConfig.Point2D pt) {
        if (pt == null) return "Seçim iptal";
        return learnBuff(cls, name, captureSource.capture(), pt);
    }

    /**
     * Learns buff {@code name}'s icon from {@code frame} (the picture the point was picked on), centred on
     * {@code pt} in that frame's coordinates. A fresh capture taken after the picker closes may still show the
     * picker's zoomed view (that saved a piece of the MP bar instead of Sprint).
     */
    public String learnBuff(Melee cls, String name, CapturedFrame frame, ProfileConfig.Point2D pt) {
        if (pt == null) return "Seçim iptal";
        if (frame == null) return "Ekran yakalanamadı";
        CapturedFrame icon = SlotProbe.cropCentered(frame, pt.x(), pt.y(), BUFF_ICON_SIZE, BUFF_ICON_SIZE);
        if (icon == null) return "İkon ekranın dışında";
        try {
            FrameSaver.save(icon, buffTemplate(cls, name));
        } catch (IOException e) {
            Log.error("AppContext", "buff ikonu kaydedilemedi: " + e.getMessage(), e);
        }
        buffSamples(cls).put(name, icon);
        Log.info("AppContext", "Buff ikonu öğrenildi: " + name);
        notifyProfile(profile);
        return name + " ikonu öğrenildi";
    }

    /** True when buff {@code name}'s icon was learned for the class. */
    public boolean buffLearned(Melee cls, String name) {
        return buffSamples(cls).containsKey(name);
    }

    /** One reading of every learned buff of the class (name -> similarity in its buff area). Not on FX thread. */
    public Map<String, Double> checkBuffs(Melee cls) {
        Map<String, Double> out = new java.util.LinkedHashMap<>();
        ProfileConfig.BuffConfig bc = buffConfig(cls);
        Rect area = bc.detect().area();
        if (area == null) return out;
        CapturedFrame frame = captureSource.capture();
        CapturedFrame shot = frame == null ? null : crop(frame, area);
        if (shot == null) return out;
        for (ProfileConfig.SkillSlot b : bc.buffs()) {
            CapturedFrame sample = buffSamples(cls).get(b.name());
            if (sample != null) out.put(b.name(), buffScore(shot, sample));
        }
        return out;
    }

    // ---- Asas skill bar icons -------------------------------------------------------------------

    /** Skill bar pages whose icons can be learned (F1 .. F8). */
    static final List<String> BAR_PAGES = List.of("F1", "F2", "F3", "F4", "F5", "F6", "F7", "F8");

    /** Asas icons are learned per bar page: asas_slot_F1_DIGIT_1 ... */
    static String asasSlotTemplate(String page, String slotKey) {
        return "asas_slot_" + page + "_" + slotKey;
    }

    /** Archer icons are learned per bar page too: archer_slot_F1_DIGIT_1 ... */
    static String archerSlotTemplate(String page, String slotKey) {
        return "archer_slot_" + page + "_" + slotKey;
    }

    /** Key of a learned slot icon: the slot for Warrior, "page.slot" for Asas / Archer (the page learned / read). */
    private String sampleKey(String slotKey) {
        return warriorSelected() ? slotKey : meleeCombo().readBar() + "." + slotKey;
    }

    /** Asas: the pages that have learned icons and how many, e.g. "F1: 10, F2: 2"; "" when none. */
    public String learnedPages() {
        if (warriorSelected()) return "";
        StringBuilder sb = new StringBuilder();
        Map<String, CapturedFrame> samples = slotSamples();
        for (String page : BAR_PAGES) {
            long n = samples.keySet().stream().filter(k -> k.startsWith(page + ".")).count();
            if (n > 0) sb.append(sb.isEmpty() ? "" : ", ").append(page).append(": ").append(n);
        }
        return sb.toString();
    }

    /**
     * Template name of the learned skill bar picture for a skill of {@code cls} on {@code barKey} / {@code slotKey},
     * or null when that bar is not the one whose icons are learned (Warrior learns only its "read" bar).
     */
    public String skillIconName(Melee cls, String barKey, String slotKey) {
        if (cls == null || barKey == null || slotKey == null) return null;
        return switch (cls) {
            case WARRIOR -> barKey.equals(profile.warrior().combo().readBar()) ? warriorSlotTemplate(slotKey) : null;
            case ARCHER -> archerSlotTemplate(barKey, slotKey);
            case ASAS -> asasSlotTemplate(barKey, slotKey);
        };
    }

    /** Template name of the learned buff icon of {@code cls}. */
    public static String buffIconName(Melee cls, String buffName) {
        return buffTemplate(cls, buffName);
    }

    static String warriorSlotTemplate(String slotKey) {
        return "warrior_slot_" + slotKey;
    }

    /** The Warrior class is picked on the Farm page (the skill bar tools then work on its settings). */
    public boolean warriorSelected() {
        return profile.warrior().active() && !profile.asas().active();
    }

    /** The Archer class is picked on the Farm page (the skill bar tools then work on its settings). */
    public boolean archerSelected() {
        return meleeSelected() == Melee.ARCHER;
    }

    /** Shared melee settings of the picked class: Warrior's or Archer's when picked, else Asas'. */
    private ProfileConfig.AsasConfig meleeCombo() {
        return warriorSelected() ? profile.warrior().combo() : archerSelected() ? profile.archer().combo()
                : profile.asas();
    }

    private ProfileConfig.Profile withMeleeCombo(ProfileConfig.AsasConfig c) {
        return warriorSelected() ? profile.withWarrior(profile.warrior().withCombo(c))
                : archerSelected() ? profile.withArcher(profile.archer().withCombo(c)) : profile.withAsas(c);
    }

    private Map<String, CapturedFrame> slotSamples() {
        return warriorSelected() ? warriorSlotSamples : archerSelected() ? archerSlotSamples : asasSlotSamples;
    }

    private String slotTemplate(String slotKey) {
        if (warriorSelected()) return warriorSlotTemplate(slotKey);
        String page = meleeCombo().readBar();
        return archerSelected() ? archerSlotTemplate(page, slotKey) : asasSlotTemplate(page, slotKey);
    }

    /**
     * Skill bar calibration from the drag-on frame: the frame covers all slots of the picked class' bar, so slot 1
     * and the slot pitch follow from its rectangle. Learns the ready icons right away (all skills must be ready).
     * Never call on the FX thread.
     */
    public String onSkillBarFramePlaced(int x, int y, int width, int height, boolean vertical) {
        int n = ProfileConfig.AsasConfig.SLOT_KEYS.size();
        int pitch = (vertical ? height : width) / n;
        if (pitch < 8) return "Çerçeve çok küçük";
        ProfileConfig.Point2D first = vertical ? new ProfileConfig.Point2D(x + width / 2, y + pitch / 2)
                : new ProfileConfig.Point2D(x + pitch / 2, y + height / 2);
        ProfileConfig.Point2D second = vertical ? new ProfileConfig.Point2D(first.x(), first.y() + pitch)
                : new ProfileConfig.Point2D(first.x() + pitch, first.y());
        onAsasSlotPicked(1, first);
        onAsasSlotPicked(2, second);
        int learned = learnAsasSlots();
        return learned <= 0 ? "Bar kaydedildi ama ikonlar okunamadı"
                : "Bar kaydedildi, " + learned + " skill ikonu okundu (slot aralığı " + pitch + " px)";
    }

    /** The saved skill bar of the picked class as a frame {x, y, width, height, vertical 0/1}, or null. */
    public int[] skillBarFrame() {
        ProfileConfig.AsasConfig a = meleeCombo();
        if (!a.barCalibrated()) return null;
        int n = ProfileConfig.AsasConfig.SLOT_KEYS.size();
        boolean vertical = a.slotStep().x() == 0;
        int pitch = Math.abs(vertical ? a.slotStep().y() : a.slotStep().x());
        return vertical ? new int[]{a.barSlot1().x() - pitch / 2, a.barSlot1().y() - pitch / 2, pitch, pitch * n, 1}
                : new int[]{a.barSlot1().x() - pitch / 2, a.barSlot1().y() - pitch / 2, pitch * n, pitch, 0};
    }

    /** HP / MP bar calibration from the drag-on frame (screen rectangle). Never call on the FX thread. */
    public String onBarFramePlaced(String barName, int x, int y, int width, int height) {
        CapturedFrame crop = captureSource.captureRegion(x, y, width, height);
        if (crop == null) return "Ekran yakalanamadı";
        try {
            onBarCalibrated(barName, new CalibrationDialog.CapturedSelection(barName, x, y, crop.width(),
                    crop.height(), crop));
        } catch (RuntimeException e) {
            return "Bar okunamadı: " + e.getMessage();
        }
        return barName.toUpperCase(java.util.Locale.ROOT) + " barı kaydedildi";
    }

    /** Skill bar calibration: {@code which} 1 sets slot 1's centre, 2 sets the spacing from slot 1 to slot 2. */
    public synchronized String onAsasSlotPicked(int which, ProfileConfig.Point2D pt) {
        if (pt == null) return "Seçim iptal";
        ProfileConfig.AsasConfig a = meleeCombo();
        if (which == 1) {
            updateProfile(withMeleeCombo(a.withBarSlot1(pt)));
            return "1. slot kaydedildi (" + pt.x() + ", " + pt.y() + ")";
        }
        if (a.barSlot1() == null) return "Önce 1. slotu seç";
        int dx = pt.x() - a.barSlot1().x();
        int dy = pt.y() - a.barSlot1().y();
        if (Math.hypot(dx, dy) < 8) return "2. slot 1. slota çok yakın; 2. slotun ortasını seç";
        // The bar is either a row or a column: keep the main direction only, so a slightly off click does not
        // drift the later slots sideways.
        ProfileConfig.Point2D step = Math.abs(dx) >= Math.abs(dy) ? new ProfileConfig.Point2D(dx, 0)
                : new ProfileConfig.Point2D(0, dy);
        updateProfile(withMeleeCombo(a.withSlotStep(step)));
        return "Slot aralığı " + (step.x() != 0 ? step.x() + " px yatay" : step.y() + " px dikey");
    }

    /**
     * Learns the "ready" icon of every slot of the visible bar from one capture (all skills must be ready then).
     * Returns how many slots were learned; -1 when the bar is not calibrated, -2 when no frame could be captured.
     * Never call on the FX thread.
     */
    public int learnAsasSlots() {
        ProfileConfig.AsasConfig a = meleeCombo();
        if (!a.barCalibrated()) return -1;
        CapturedFrame frame = captureSource.capture();
        if (frame == null) return -2;
        int size = a.probeSize();
        int n = 0;
        for (String k : ProfileConfig.AsasConfig.SLOT_KEYS) {
            ProfileConfig.Point2D c = a.slotCenter(k);
            CapturedFrame sample = SlotProbe.cropCentered(frame, c.x(), c.y(), size, size);
            if (sample == null) continue;
            try {
                FrameSaver.save(sample, slotTemplate(k));
                // The whole slot, only for showing the skill's own picture next to its name in the panel.
                int pitch = (int) Math.round(Math.hypot(a.slotStep().x(), a.slotStep().y()));
                int full = Math.max(size, pitch - 4);
                CapturedFrame picture = SlotProbe.cropCentered(frame, c.x(), c.y(), full, full);
                if (picture != null) FrameSaver.save(picture, "icon_" + slotTemplate(k));
            } catch (IOException e) {
                Log.error("AppContext", "skill ikonu kaydedilemedi: " + e.getMessage(), e);
            }
            slotSamples().put(sampleKey(k), sample);
            n++;
        }
        Log.info("AppContext", n + (warriorSelected() ? " Warrior" : (archerSelected() ? " Archer " : " Asas ")
                + a.readBar()) + " skill ikonu öğrenildi");
        notifyProfile(profile);
        return n;
    }

    /** Live similarity of each learned slot to its ready icon (slot key -> 0..1). Never call on the FX thread. */
    public Map<String, Double> previewAsasSlots() {
        Map<String, Double> out = new java.util.LinkedHashMap<>();
        ProfileConfig.AsasConfig a = meleeCombo();
        Map<String, CapturedFrame> samples = slotSamples();
        if (!a.barCalibrated() || samples.isEmpty()) return out;
        CapturedFrame frame = captureSource.capture();
        if (frame == null) return out;
        for (String k : ProfileConfig.AsasConfig.SLOT_KEYS) {
            CapturedFrame sample = samples.get(sampleKey(k));
            ProfileConfig.Point2D c = a.slotCenter(k);
            if (sample != null && c != null) out.put(k, SlotProbe.similarity(frame, c.x(), c.y(), sample));
        }
        return out;
    }

    /** Number of slot icons learned so far. */
    public int asasSlotsLearned() {
        if (warriorSelected()) return slotSamples().size();
        String page = meleeCombo().readBar() + ".";
        return (int) slotSamples().keySet().stream().filter(k -> k.startsWith(page)).count();
    }

    /** One live probe reading for the UI: the sampled square, its value and whether setup is complete. */
    public record ProbePreview(CapturedFrame crop, double value, boolean calibrated) {
    }

    /** Red ratio around the weapon slot plus a wider crop for display. Never call on the FX thread. */
    public ProbePreview previewRepair() {
        ProfileConfig.RepairConfig r = profile.repair();
        if (r.weaponSlot() == null) return new ProbePreview(null, 0, false);
        CapturedFrame frame = captureSource.capture();
        if (frame == null) return new ProbePreview(null, 0, false);
        int x = r.weaponSlot().x();
        int y = r.weaponSlot().y();
        int s = r.probeSize();
        return new ProbePreview(crop(frame, new Rect(x - s / 2, y - s / 2, s, s)),
                SlotProbe.redRatio(frame, x, y, s), true);
    }

    /**
     * Number of ticked slots that look full (inventory layout) as the value, plus a crop of the whole grid. Never
     * call on the FX thread.
     */
    public ProbePreview previewVip() {
        ProfileConfig.VipConfig v = profile.vip();
        if (!v.gridCalibrated()) return new ProbePreview(null, 0, false);
        CapturedFrame frame = captureSource.capture();
        if (frame == null) return new ProbePreview(null, 0, false);
        int hx = (int) Math.round(v.spacingX() / 2);
        int hy = (int) Math.round(v.spacingY() / 2);
        Rect area = new Rect(v.slot1().x() - hx, v.slot1().y() - hy, v.slotLast().x() - v.slot1().x() + 2 * hx,
                v.slotLast().y() - v.slot1().y() + 2 * hy);
        CapturedFrame empty = vipEmptySample;
        int full = VipStorageModule.fullCount(v, frame, empty, false);
        return new ProbePreview(crop(frame, area), full, empty != null);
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
        updateProfile(profile.withTp(t.withChatRegion(new Rect(sel.screenX(), sel.screenY(), sel.width(),
                sel.height()))));
    }

    public synchronized void onPartyRegionCalibrated(CalibrationDialog.CapturedSelection sel) {
        if (sel == null) return;
        ProfileConfig.TpConfig t = profile.tp();
        updateProfile(profile.withTp(t.withPartyRegion(new Rect(sel.screenX(), sel.screenY(), sel.width(),
                sel.height()))));
    }

    /** Adds (or replaces) a member found by name only; needs the party region to be set. */
    public synchronized void addPartyMemberByName(String nick) {
        if (nick == null || nick.isBlank()) return;
        ProfileConfig.TpConfig t = profile.tp();
        List<ProfileConfig.PartyMember> members = new ArrayList<>(t.members());
        members.removeIf(m -> m.nick().equalsIgnoreCase(nick.strip()));
        members.add(new ProfileConfig.PartyMember(nick.strip(), 0, 0, true));
        updateProfile(profile.withTp(t.withMembers(members)));
    }

    // Party list OCR, shared by the TP lookups of one burst (e.g. "pull party" reads the list once).
    private static final long PARTY_OCR_TTL_MS = 1500;
    private final Object partyOcrLock = new Object();
    private List<OcrWord> partyWords = List.of();
    private long partyWordsMs = Long.MIN_VALUE;
    private Rect partyWordsRegion;

    private List<OcrWord> partyWords(Rect r, boolean fresh) {
        synchronized (partyOcrLock) {
            long now = System.currentTimeMillis();
            if (!fresh && r.equals(partyWordsRegion) && now - partyWordsMs < PARTY_OCR_TTL_MS) return partyWords;
            CapturedFrame crop = captureSource.captureRegion(r.x(), r.y(), r.width(), r.height());
            partyWords = crop == null ? List.of() : chatReader.readWords(crop);
            partyWordsMs = now;
            partyWordsRegion = r;
            return partyWords;
        }
    }

    /** Lowest letter/outline agreement accepted as the member's name. */
    static final double NAME_MATCH = 0.85;
    /** The member must beat every other member's name at the same spot by this much. */
    static final double NAME_MARGIN = 0.05;

    /** Template name of a member's name sample: party_&lt;nick&gt;. */
    static String partyNameTemplate(String nick) {
        return "party_" + FrameSaver.safeName(nick);
    }

    private final Map<String, CapturedFrame> partyNameSamples = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * The saved image of a member's name (picked from the party list), or null. Loaded lazily from disk. A sample
     * taller than a name (the whole party entry with its bars, as early versions allowed) is not trusted: it can match
     * the wrong member, so the member must be picked again.
     */
    CapturedFrame partyNameSample(String nick) {
        String key = partyNameTemplate(nick);
        CapturedFrame cached = partyNameSamples.get(key);
        if (cached == null) {
            cached = loadSample(key);
            if (cached != null) partyNameSamples.put(key, cached);
        }
        if (cached != null && cached.height() > CalibrationDialog.MAX_NAME_HEIGHT) {
            Log.warn("AppContext", nick + " için kayıtlı örnek bütün kutuyu içeriyor; ismi yeniden seçin");
            return null;
        }
        return cached;
    }

    // ---- TP and the inventory: the open inventory can cover the party list -----------------------

    private final List<AutomationModule> heldForTp = new ArrayList<>();
    private volatile boolean reopenInventoryAfterTp;

    /**
     * Before a TP (on the action worker): hold repair / item swap so they do not open the inventory during the TP,
     * and close the inventory if it is open, so the party list underneath can be read and clicked.
     */
    private void beforeTp() {
        synchronized (heldForTp) {
            for (AutomationModule m : new AutomationModule[]{repairModule, weaponSwapModule}) {
                if (m != null && !disabledModules.contains(m)) {
                    disabledModules.add(m);
                    heldForTp.add(m);
                }
            }
        }
        reopenInventoryAfterTp = false;
        if (!inventoryAnchorReady()) return;
        CapturedFrame f = captureSource.capture();
        if (f != null && inventoryOpen(f)) {
            inventoryGate().toggle(inputProvider);
            nap(InventoryGate.OPEN_WAIT_MS);
            reopenInventoryAfterTp = true;
            Log.info("AppContext", "TP için envanter kapatıldı, Rpr/Değiştir bekletiliyor");
        }
    }

    /** Current mouse position on screen, or null when it cannot be read (headless, no pointer). */
    private static ProfileConfig.Point2D mousePosition() {
        try {
            java.awt.PointerInfo info = java.awt.MouseInfo.getPointerInfo();
            if (info == null) return null;
            java.awt.Point pt = info.getLocation();
            return new ProfileConfig.Point2D(pt.x, pt.y);
        } catch (RuntimeException | Error e) {
            return null;
        }
    }

    /** Centre of the primary screen (the character in a full-screen game): a neutral spot for the mouse. */
    private static ProfileConfig.Point2D screenCentre() {
        try {
            java.awt.Dimension d = java.awt.Toolkit.getDefaultToolkit().getScreenSize();
            return new ProfileConfig.Point2D(d.width / 2, d.height / 2);
        } catch (RuntimeException | Error e) {
            return null;
        }
    }

    private static void nap(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** After a TP (also a skipped one): reopen the inventory if we closed it, and resume repair / item swap. */
    private void afterTp() {
        try {
            if (reopenInventoryAfterTp) {
                reopenInventoryAfterTp = false;
                inventoryGate().toggle(inputProvider);
                nap(InventoryGate.OPEN_WAIT_MS);
                Log.info("AppContext", "TP bitti, envanter yeniden açıldı");
            }
        } finally {
            synchronized (heldForTp) {
                for (AutomationModule m : heldForTp) disabledModules.remove(m);
                heldForTp.clear();
            }
        }
    }

    /** A name found in the party list: its image, where it is on screen, and a guess of the nick. */
    public record DetectedName(CapturedFrame crop, int screenX, int screenY, int width, int height, String guess) {
    }

    /**
     * Finds every name in the party list region, so members can be added without drawing boxes. The nick is only a
     * guess (OCR, snapped to an already saved nick when close); the user confirms it. Never call on the FX thread.
     */
    public List<DetectedName> detectPartyNames() {
        Rect r = profile.tp().partyRegion();
        if (r == null) return List.of();
        CapturedFrame area = captureSource.captureRegion(r.x(), r.y(), r.width(), r.height());
        if (area == null) return List.of();
        List<DetectedName> out = new ArrayList<>();
        for (NameGlyphs.Line l : NameGlyphs.findLines(area)) {
            CapturedFrame c = crop(area, new Rect(l.x(), l.y(), l.width(), l.height()));
            if (c == null || NameGlyphs.fromSelection(c) == null) continue;
            out.add(new DetectedName(c, r.x() + l.x(), r.y() + l.y(), l.width(), l.height(), guessNick(c)));
        }
        return out;
    }

    private String guessNick(CapturedFrame c) {
        String raw = String.join("", chatReader.readLinesScaled(c)).replaceAll("[^\\p{L}\\p{N}]", "");
        String best = null;
        double bestScore = 0.6;
        for (ProfileConfig.PartyMember m : profile.tp().members()) {
            double s = com.kotomate.modules.PartyNameMatcher.find(
                    List.of(new OcrWord(raw, 0, 0, 1, 1, "1")), m.nick()).map(PartyNameMatcher.Hit::score).orElse(0.0);
            if (s > bestScore) {
                bestScore = s;
                best = m.nick();
            }
        }
        return best != null ? best : raw;
    }

    /** Adds members from detected names with the nicks the user confirmed (blank nicks are skipped). */
    public void addDetectedNames(List<DetectedName> names, List<String> nicks) {
        for (int i = 0; i < names.size() && i < nicks.size(); i++) {
            String nick = nicks.get(i) == null ? "" : nicks.get(i).strip();
            if (nick.isEmpty()) continue;
            DetectedName d = names.get(i);
            onPartyNamePicked(nick, new CalibrationDialog.CapturedSelection(nick, d.screenX(), d.screenY(), d.width(),
                    d.height(), d.crop()));
        }
    }

    /** True when the member has a usable (name-only) sample. */
    public boolean hasPartyNameSample(String nick) {
        return partyNameSample(nick) != null;
    }

    /**
     * Adds a member from a selection drawn around its name in the party list: the name image is saved (it is what
     * the member is found by later, whatever the party order) and the selection centre is kept as the slot point for
     * when no party region is set.
     */
    public synchronized void onPartyNamePicked(String nick, CalibrationDialog.CapturedSelection sel) {
        if (nick == null || nick.isBlank() || sel == null) return;
        String key = partyNameTemplate(nick.strip());
        try {
            FrameSaver.save(sel.crop(), key);
        } catch (IOException e) {
            Log.error("AppContext", "isim örneği kaydedilemedi: " + e.getMessage(), e);
        }
        partyNameSamples.put(key, sel.crop());
        onPartyMemberAdded(nick.strip(), new ProfileConfig.Point2D(sel.screenX() + sel.width() / 2,
                sel.screenY() + sel.height() / 2));
    }

    /**
     * Screen point of {@code nick} in the party list, or empty when it is not there. The saved name image is matched
     * first (exact for the game font, any text colour); OCR is the fallback for members added by nick only.
     */
    Optional<ProfileConfig.Point2D> locatePartyMember(String nick) {
        Rect r = profile.tp().partyRegion();
        if (r == null) return Optional.empty();
        CapturedFrame sample = partyNameSample(nick);
        if (sample != null) {
            CapturedFrame area = captureSource.captureRegion(r.x(), r.y(), r.width(), r.height());
            if (area == null) return Optional.empty();
            NameGlyphs glyphs = NameGlyphs.fromSelection(sample);
            if (glyphs == null) {
                var m = InkMatcher.find(area, sample, InkMatcher.DEFAULT_THRESHOLD);
                if (m == null) return Optional.empty();
                return Optional.of(new ProfileConfig.Point2D(r.x() + m.x() + m.width() / 2,
                        r.y() + m.y() + m.height() / 2));
            }
            NameGlyphs.Hit hit = glyphs.find(area, NAME_MATCH);
            if (hit == null) {
                Log.info("AppContext", nick + " parti listesinde bulunamadı (isim eşleşmesi zayıf)");
                return Optional.empty();
            }
            // Members share prefixes (CRMx…): the spot must look more like this member than like any other.
            for (ProfileConfig.PartyMember other : profile.tp().members()) {
                if (other.nick().equalsIgnoreCase(nick)) continue;
                CapturedFrame os = partyNameSample(other.nick());
                NameGlyphs og = os == null ? null : NameGlyphs.fromSelection(os);
                if (og == null) continue;
                double s = og.bestNear(area, hit.centerX(), hit.centerY());
                if (s >= hit.score() - NAME_MARGIN) {
                    Log.info("AppContext", nick + " bulunduğu yer " + other.nick() + " ile de eşleşiyor, TP atlandı");
                    return Optional.empty();
                }
            }
            return Optional.of(new ProfileConfig.Point2D(r.x() + hit.centerX(), r.y() + hit.centerY()));
        }
        Optional<PartyNameMatcher.Hit> hit = PartyNameMatcher.find(partyWords(r, false), nick);
        if (hit.isEmpty()) hit = PartyNameMatcher.find(partyWords(r, true), nick); // the cached read may be stale
        return hit.map(h -> new ProfileConfig.Point2D(r.x() + h.centerX(), r.y() + h.centerY()));
    }

    /**
     * True when the party list shows its selection frame (the bright lime border the game draws around the selected
     * member) around {@code clicked}. In dry run nothing was clicked, so the check is skipped and logged.
     */
    boolean partySelectionAt(ProfileConfig.Point2D clicked) {
        if (profile.safety().dryRun()) {
            Log.info("AppContext", "Kuru çalıştırma: parti seçimi doğrulaması atlandı");
            return true;
        }
        Rect r = profile.tp().partyRegion();
        if (r == null || clicked == null) return false;
        CapturedFrame area = captureSource.captureRegion(r.x(), r.y(), r.width(), r.height());
        if (area == null) return false;
        int lx = clicked.x() - r.x(), ly = clicked.y() - r.y();
        return PartySelection.framesPoint(area, lx, ly);
    }

    /**
     * Reads the party list now, for the UI check: the text lines as OCR sees them, and for each saved member whether
     * its name is found. Never call on the FX thread.
     */
    public PartyPreview previewParty() {
        ProfileConfig.TpConfig t = profile.tp();
        Rect r = t.partyRegion();
        if (r == null) return new PartyPreview(List.of(), List.of(), chatReader.isAvailable());
        List<OcrWord> words = partyWords(r, true);
        Map<String, StringBuilder> lines = new java.util.LinkedHashMap<>();
        for (OcrWord w : words) {
            StringBuilder sb = lines.computeIfAbsent(w.line(), k -> new StringBuilder());
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(w.text());
        }
        List<String> found = new ArrayList<>();
        for (ProfileConfig.PartyMember m : t.members()) {
            if (locatePartyMember(m.nick()).isPresent()) found.add(m.nick());
        }
        return new PartyPreview(lines.values().stream().map(StringBuilder::toString).toList(), found,
                chatReader.isAvailable());
    }

    /** What the party-list OCR read, which saved nicks it found, and whether tesseract is installed. */
    public record PartyPreview(List<String> lines, List<String> foundNicks, boolean ocrAvailable) {
    }

    public synchronized void onPartyMemberAdded(String nick, ProfileConfig.Point2D pt) {
        if (nick == null || nick.isBlank() || pt == null) return;
        ProfileConfig.TpConfig t = profile.tp();
        List<ProfileConfig.PartyMember> members = new ArrayList<>(t.members());
        members.removeIf(m -> m.nick().equalsIgnoreCase(nick.strip()));
        members.add(new ProfileConfig.PartyMember(nick.strip(), pt.x(), pt.y(), true));
        updateProfile(profile.withTp(t.withMembers(members)));
    }

    public synchronized void removePartyMember(int index) {
        ProfileConfig.TpConfig t = profile.tp();
        if (index < 0 || index >= t.members().size()) return;
        List<ProfileConfig.PartyMember> members = new ArrayList<>(t.members());
        members.remove(index);
        updateProfile(profile.withTp(t.withMembers(members)));
    }

    /** Per-frame hook while monitoring / acting: chat OCR, black-box buffer and the death / disconnect watch. */
    private void onFrame(CapturedFrame frame) {
        lastFrame = frame;
        loopTimer.time("kare.chat", () -> onFrameForChat(frame));
        loopTimer.time("kare.savaşlogu", () -> onFrameForCombatLog(frame));
        loopTimer.time("kare.oto-ayar", () -> tuneTick(frame.timestampMs()));
        loopTimer.time("kare.kara-kutu", () -> blackBox.offerFrame(frame));
        loopTimer.time("kare.bekçi", () -> watch(frame));
        loopTimer.time("kare.oturum", () -> sessionCheck(System.currentTimeMillis()));
    }

    // ---- Session: stats, limits, summaries, screenshots, remote commands, no-target watchdog -----------

    public SessionStats stats() {
        return stats;
    }

    /** Sends an alert, with a screenshot when "alert photos" is on. */
    private void alert(String kind, String text) {
        notifier.alert(kind, text, profile.session().alertPhotos() ? this::screenJpeg : null);
    }

    /** The latest captured frame at half size as JPEG; null before the first frame. */
    byte[] screenJpeg() {
        CapturedFrame f = lastFrame;
        if (f == null) return null;
        try {
            var out = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(FrameSaver.toBufferedImage(BlackBoxRecorder.halfSize(f)), "jpg", out);
            return out.toByteArray();
        } catch (IOException | RuntimeException e) {
            Log.warn("AppContext", "ekran görüntüsü alınamadı: " + e.getClass().getSimpleName());
            return null;
        }
    }

    /** Session limit / stop time and the periodic summary; runs on every captured frame. */
    void sessionCheck(long now) {
        if (!stats.running()) return;
        ProfileConfig.SessionConfig s = profile.session();
        if (!sessionStopAtFor.equals(s.stopAt())) {
            sessionStopAtFor = s.stopAt();
            sessionStopAtMs = SessionStats.stopAtMs(s.stopAtMinutes(), now, java.time.ZoneId.systemDefault());
        }
        if (!sessionEnded) {
            String reason = null;
            if (s.maxMinutes() > 0 && stats.elapsedMs() >= s.maxMinutes() * 60_000L) {
                reason = "Oturum süresi doldu (" + s.maxMinutes() + " dk)";
            } else if (sessionStopAtMs > 0 && now >= sessionStopAtMs) {
                reason = "Durma saati geldi (" + s.stopAt() + ")";
            }
            if (reason != null) {
                sessionEnded = true;
                endSession(reason);
                return;
            }
        }
        if (s.summaryMinutes() > 0 && now - lastSummaryMs >= s.summaryMinutes() * 60_000L) {
            lastSummaryMs = now;
            alert("SUMMARY", "Özet: " + stats.summary());
        }
    }

    private void endSession(String reason) {
        Log.warn("AppContext", reason);
        alert("SESSION_END", reason + ". " + stats.summary());
        if (profile.supply().townReady() && fsm.current() != com.kotomate.core.fsm.FSMState.PAUSED) {
            town(reason);
        } else {
            pause(reason);
        }
    }

    /** Sends the session summary now (button in the UI). */
    public void sendSummaryNow() {
        notifier.alert("SUMMARY_NOW", "Özet: " + stats.summary(),
                profile.session().alertPhotos() ? this::screenJpeg : null);
    }

    /** Telegram command → action and reply. */
    TelegramRemote.Reply onRemoteCommand(String command) {
        return switch (command) {
            case "durum" -> new TelegramRemote.Reply(statusLine(), screenJpeg());
            case "duraklat" -> {
                emergencyStop();
                yield new TelegramRemote.Reply("Duraklatıldı (telefondan).", null);
            }
            case "devam" -> {
                if (!running) yield new TelegramRemote.Reply("Bot çalışmıyor; önce bilgisayardan Başlat.", null);
                resume();
                yield new TelegramRemote.Reply("Devam ediyor.", null);
            }
            case "ekran" -> {
                byte[] jpg = screenJpeg();
                yield new TelegramRemote.Reply(jpg == null ? "Henüz ekran görüntüsü yok." : "Ekran", jpg);
            }
            default -> new TelegramRemote.Reply("Komutlar: /durum /duraklat /devam /ekran", null);
        };
    }

    /** "Çalışıyor · 1 sa 5 dk · HP pot 40 ..." or the pause reason. */
    public String statusLine() {
        String state;
        if (!running) state = "Durdu";
        else if (fsm.current() == com.kotomate.core.fsm.FSMState.PAUSED) {
            state = "Duraklatıldı" + (pauseReason != null ? " (" + pauseReason + ")" : "");
        } else if (gameBehind()) {
            state = GAME_BEHIND;
        } else state = attackHeld ? "Çalışıyor, saldırı durduruldu" : "Çalışıyor";
        return state + (stats.running() ? " · " + stats.summary() : "");
    }

    /** No-target watchdog: farm with "attack only recognised mobs" that sees no mob for N seconds pauses. */
    private void onSnapshot(com.kotomate.core.snapshot.Snapshot snap) {
        traceSeen(snap);
        ProfileConfig.Profile p = profile;
        FarmConfig farm = p.farm();
        List<MobTarget> mobs = farm.mobs().stream().filter(MobTarget::enabled).toList();
        boolean active = running && farm.enabled() && farm.requireTargetMatch() && !mobs.isEmpty() && !attackHeld
                && snap.state() != com.kotomate.core.fsm.FSMState.PAUSED
                && snap.state() != com.kotomate.core.fsm.FSMState.IDLE;
        String seen = snap.lastTemplate();
        boolean matched = seen != null && mobs.stream().anyMatch(m -> seen.equals(m.templateName()));
        if (noTargetWatch.feed(snap.timestampMs(), active, matched, p.session().noTargetSeconds())) {
            String reason = p.session().noTargetSeconds() + " sn boyunca hedef mob görülmedi";
            pause(reason);
            alarmSound();
            alert("NO_TARGET", reason + ". Bot duraklatıldı.");
        }
    }

    /** Session log: what the bot reads off the screen, written only when it changes (bars in 5% steps). */
    private void traceSeen(com.kotomate.core.snapshot.Snapshot snap) {
        if (!sessionLog.isOpen()) return;
        String line = seenLine(snap);
        if (line.equals(lastSeenLine)) return;
        lastSeenLine = line;
        sessionLog.line("GÖRDÜ", line);
    }

    static String seenLine(com.kotomate.core.snapshot.Snapshot snap) {
        StringBuilder b = new StringBuilder();
        new java.util.TreeMap<>(snap.bars()).forEach((name, v) ->
                b.append(name.toUpperCase(java.util.Locale.ROOT)).append(" %")
                        .append(Math.round(v * 20) * 5).append("  "));
        b.append("hedef ").append(snap.lastTemplate() != null ? snap.lastTemplate() : "-");
        return b.toString();
    }

    public SessionLog sessionLog() {
        return sessionLog;
    }

    // ---- Named profiles (copies of the whole profile; templates stay shared) ----------------------

    static final java.util.regex.Pattern PROFILE_NAME = java.util.regex.Pattern.compile("[\\p{L}\\p{N} _.-]{1,32}");

    Path profilesDir() {
        Path base = ProfileConfig.defaultPath().toAbsolutePath().getParent();
        return (base != null ? base : Path.of(".")).resolve("profiles");
    }

    public List<String> profileNames() {
        Path dir = profilesDir();
        if (!Files.isDirectory(dir)) return List.of();
        try (var files = Files.list(dir)) {
            return files.map(f -> f.getFileName().toString()).filter(n -> n.endsWith(".properties"))
                    .map(n -> n.substring(0, n.length() - ".properties".length())).sorted().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private Path profileFile(String name) {
        String n = name == null ? "" : name.strip();
        if (!PROFILE_NAME.matcher(n).matches() || n.startsWith(".")) {
            throw new IllegalArgumentException("Geçersiz profil adı (harf, rakam, boşluk, _ . -; en çok 32)");
        }
        return profilesDir().resolve(n + ".properties");
    }

    /** Saves the current profile under {@code name} (overwrites). */
    public void saveNamedProfile(String name) throws IOException {
        Path f = profileFile(name);
        Files.createDirectories(f.getParent());
        ProfileConfig.save(profile, f);
    }

    /** Replaces the active profile with the saved one (and saves it as the active profile). */
    public synchronized void loadNamedProfile(String name) throws IOException {
        Path f = profileFile(name);
        if (!Files.exists(f)) throw new IOException("Profil yok: " + name);
        ProfileConfig.Profile p = ProfileConfig.load(f);
        updateProfile(p);
        loadMobRefs(p);
        rebuildModules(false);
    }

    public void deleteNamedProfile(String name) throws IOException {
        Files.deleteIfExists(profileFile(name));
    }

    // ---- Safety: dry run, black box, death / disconnect watch, alerts --------------------------

    private void onDryRunInput(String text) {
        Log.info("KuruCalistirma", text);
        String line = java.time.LocalTime.now().withNano(0) + "  " + text;
        synchronized (dryRunLines) {
            dryRunLines.addLast(line);
            while (dryRunLines.size() > DRY_RUN_LINES) dryRunLines.removeFirst();
        }
    }

    /** Latest inputs swallowed by dry run (oldest first). */
    public List<String> dryRunLines() {
        synchronized (dryRunLines) {
            return List.copyOf(dryRunLines);
        }
    }

    public long dryRunCount() {
        return dryRunInput.suppressedCount();
    }

    public BlackBoxRecorder blackBox() {
        return blackBox;
    }

    public Notifier notifier() {
        return notifier;
    }

    public GameWatch gameWatch() {
        return gameWatch;
    }

    private static final BarSpec DEFAULT_HP_BAR = ProfileConfig.defaultProfile().hpBar();
    private static final BarSpec DEFAULT_MP_BAR = ProfileConfig.defaultProfile().mpBar();

    private boolean hpCalibrated() {
        return !sameRegion(profile.hpBar(), DEFAULT_HP_BAR);
    }

    GameWatch.Reading watchReading(CapturedFrame frame, long nowMs) {
        ProfileConfig.SafetyConfig s = profile.safety();
        OptionalDouble hp = hpCalibrated() ? OptionalDouble.of(barReader.read(frame, profile.hpBar()))
                : OptionalDouble.empty();
        return new GameWatch.Reading(nowMs, hp, sampleSimilarity(frame, s.deathAnchor(), deathSample),
                sampleSimilarity(frame, s.disconnectAnchor(), disconnectSample), GameWatch.signature(frame));
    }

    private static double sampleSimilarity(CapturedFrame frame, ProfileConfig.Point2D at, CapturedFrame sample) {
        if (at == null || sample == null || frame == null) return 0.0;
        return SlotProbe.similarity(frame, at.x(), at.y(), sample);
    }

    private void watch(CapturedFrame frame) {
        long now = System.currentTimeMillis();
        GameWatch.Reading r = watchReading(frame, now);
        GameWatch.Alarm alarm = gameWatch.feed(r, profile.safety());
        if (alarm != null) {
            onAlarm(alarm);
            return;
        }
        // HP empty: death or disconnect is GameWatch's call (3 s); auto town / pot-out must not pre-empt that alarm.
        if (r.hp().isPresent() && r.hp().getAsDouble() <= GameWatch.HP_EMPTY) return;
        ProfileConfig.Profile p = profile;
        OptionalDouble mp = sameRegion(p.mpBar(), DEFAULT_MP_BAR) ? OptionalDouble.empty()
                : OptionalDouble.of(barReader.read(frame, p.mpBar()));
        SupplyWatch.Event e = supplyWatch.feed(now, r.hp(), mp, p.hpPot(), p.mpPot(), p.supply());
        if (e != null) onSupplyEvent(e);
    }

    void onSupplyEvent(SupplyWatch.Event e) {
        ProfileConfig.SupplyConfig s = profile.supply();
        if (e == SupplyWatch.Event.LOW_HP_TOWN) {
            town(e.text());
            return;
        }
        switch (s.potOutAction()) {
            case TOWN -> town(e.text());
            case STOP_ATTACK -> holdAttack(e.text());
            default -> {
                Log.warn("AppContext", e.text());
                alarmSound();
                alert(e.name(), e.text() + ".");
            }
        }
    }

    /** Stops farming (potions keep going) until the next start / resume. */
    private void holdAttack(String reason) {
        attackHeld = true;
        actionQueue.retainIf(a -> !a.id().startsWith("farm-"));
        if (actionWorker != null) actionWorker.abortCurrentUnless(id -> !id.startsWith("farm-"));
        pauseReason = "Saldırı durduruldu: " + reason;
        Log.warn("AppContext", "Saldırı durduruldu: " + reason);
        alarmSound();
        alert("ATTACK_HELD", reason + ". Saldırı durduruldu, potlar çalışmaya devam ediyor.");
        blackBox.dump("saldiri durduruldu");
    }

    /**
     * Town: drop everything but potions, then one high-priority action presses the town slot (and the optional
     * click) and pauses the bot. Without a town setup it just pauses.
     */
    void town(String reason) {
        ProfileConfig.SupplyConfig s = profile.supply();
        alarmSound();
        alert("TOWN", reason + (s.townReady() ? ". Town atılıyor, bot duraklatılacak."
                : ". Bot duraklatıldı."));
        if (!s.townReady()) {
            pause(reason + " (town ayarı yok)");
            return;
        }
        actionQueue.retainIf(a -> a.id().startsWith("potion-"));
        if (actionWorker != null) actionWorker.abortCurrentUnless(id -> id.startsWith("potion-"));
        KeyCode bar = key(s.townBarKey(), KeyCode.F1);
        KeyCode slot = s.townSlotKey().isBlank() ? null : key(s.townSlotKey(), null);
        ProfileConfig.Point2D click = s.townClick();
        Log.warn("AppContext", "Town: " + reason);
        actionQueue.offer(new com.kotomate.core.action.Action("town", 50, () -> {
            // F12 / stop in between: no further key or click, and the user's pause reason stays.
            com.kotomate.core.action.ActionSteps.abortIfInterrupted();
            inputProvider.tap(bar);
            com.kotomate.core.action.ActionSteps.abortIfInterrupted();
            if (slot != null) inputProvider.tap(slot);
            if (click != null) {
                try {
                    Thread.sleep(400);
                } catch (InterruptedException ex) {
                    return;
                }
                inputProvider.leftClick(click.x(), click.y());
            }
            if (!Thread.currentThread().isInterrupted()) {
                Thread.ofVirtual().start(() -> pause("town atıldı: " + reason));
            }
        }));
    }

    void onAlarm(GameWatch.Alarm alarm) {
        stats.count("Alarm");
        pause(alarm.text());
        alarmSound();
        alert(alarm.name(), alarm.text() + ". Bot duraklatıldı.");
    }

    private volatile long lastInventoryAlertMs = Long.MIN_VALUE;

    private void onInventoryFailed() {
        Log.warn("AppContext", "Envanter açılamadı (" + (profile.repair().inventoryButton() != null
                ? "envanter butonuna tıklandı, sonra I basıldı" : "I basıldı") + ", referans görünmedi)");
        if (profile.safety().dryRun()) return; // I was never really pressed
        // Rpr retries every few seconds: one black box and one alert a minute are enough.
        long now = System.currentTimeMillis();
        if (lastInventoryAlertMs != Long.MIN_VALUE && now - lastInventoryAlertMs < 60_000) return;
        lastInventoryAlertMs = now;
        blackBox.dump("envanter acilamadi");
        alert("INVENTORY", "Envanter açılamadı / algılanmadı; Rpr birkaç saniyede bir tekrar dener. Sürerse "
                + "envanter butonunu ve envanter referansını yeniden seçin.");
    }

    /**
     * Learns a death- or disconnect-window sample ({@code kind} "death" or "disconnect") around the picked point,
     * like the inventory anchor. Pick a fixed part of that window (its title or a button).
     */
    public synchronized boolean onAlarmAnchorPicked(String kind, ProfileConfig.Point2D screenPt,
                                                    ProfileConfig.Point2D framePt, CapturedFrame frame) {
        boolean death = "death".equals(kind);
        if (!death && !"disconnect".equals(kind)) throw new IllegalArgumentException("unknown alarm anchor: " + kind);
        if (screenPt == null || framePt == null || frame == null) return false;
        CapturedFrame sample = SlotProbe.cropCentered(frame, framePt.x(), framePt.y(), INVENTORY_ANCHOR_SIZE,
                INVENTORY_ANCHOR_SIZE);
        if (sample == null) return false;
        try {
            FrameSaver.save(sample, death ? DEATH_TEMPLATE : DISCONNECT_TEMPLATE);
        } catch (IOException e) {
            Log.error("AppContext", "pencere örneği kaydedilemedi: " + e.getMessage(), e);
        }
        ProfileConfig.SafetyConfig s = profile.safety();
        if (death) {
            deathSample = sample;
            updateProfile(profile.withSafety(s.withDeathAnchor(screenPt)));
        } else {
            disconnectSample = sample;
            updateProfile(profile.withSafety(s.withDisconnectAnchor(screenPt)));
        }
        return true;
    }

    public synchronized void clearAlarmAnchor(String kind) {
        ProfileConfig.SafetyConfig s = profile.safety();
        if ("death".equals(kind)) {
            deathSample = null;
            updateProfile(profile.withSafety(s.withDeathAnchor(null)));
        } else {
            disconnectSample = null;
            updateProfile(profile.withSafety(s.withDisconnectAnchor(null)));
        }
    }

    public CapturedFrame alarmSample(String kind) {
        return "death".equals(kind) ? deathSample : disconnectSample;
    }

    /** Live readings for the safety page: HP, both window similarities and seconds without change. */
    public record WatchPreview(OptionalDouble hp, double death, double disconnect, long stillSeconds,
                               GameWatch.Alarm raised) {
    }

    public WatchPreview previewWatch() {
        CapturedFrame frame = captureSource.capture();
        long now = System.currentTimeMillis();
        if (frame == null) return new WatchPreview(OptionalDouble.empty(), 0, 0, 0, gameWatch.raised());
        GameWatch.Reading r = watchReading(frame, now);
        return new WatchPreview(r.hp(), r.deathSimilarity(), r.disconnectSimilarity(),
                running ? gameWatch.stillSeconds(now) : 0, gameWatch.raised());
    }

    /** ~500ms aralıkla chat bölgesini OCR'la (ayrı sanal iş parçacığında) ve TP tetikleyicisini değerlendir. */
    /** The first chat read of a run is logged once, so the log shows the TP watch is alive. */
    private volatile boolean chatSeenLogged;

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
                List<String> lines = chatReader.readLinesScaled(crop);
                if (!chatSeenLogged && !lines.isEmpty()) {
                    chatSeenLogged = true;
                    Log.info("Mage TP", "Chat okunuyor (" + lines.size() + " satır), TP istekleri izleniyor");
                }
                tpModule.evaluateChat(lines, now, actionQueue);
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

    /** Name text of the selected target in the target region of the latest frame; null without region or frame. */
    private java.util.BitSet targetPlate() {
        VisionEngine.Region r = targetRegion();
        CapturedFrame f = lastFrame;
        if (r == null || f == null) return null;
        return com.kotomate.vision.NameplateInk.targetMask(f, r.x(), r.y(), r.width(), r.height());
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

    /** Minör: an HP potion-like skill used only while MP is at least the configured minimum. */
    private PotionModule buildMinor(ProfileConfig.SupplyConfig s, KeyCode mainBar) {
        PotConfig c = s.minor();
        double minMp = s.minorMinMp();
        return new PotionModule(inputProvider, "hp", c.threshold(), key(c.barKey(), mainBar),
                key(c.slotKey(), KeyCode.DIGIT_8), mainBar, c.returnToMainBar(), Math.max(1, c.cooldownMs()), 19,
                "minor", snap -> snap.bar("mp").orElse(1.0) >= minMp);
    }

    /** Pot modüllerini profilden yeniden kur; farm modülü canlı supplier ile bir kez kurulur. */
    private void rebuildModules(boolean includeFarm) {
        KeyCode mainBar = key(profile.mainSkillBar(), KeyCode.F1);
        hpPotModule = buildPot("hp", profile.hpPot(), mainBar);
        mpPotModule = buildPot("mp", profile.mpPot(), mainBar);
        minorPotModule = buildMinor(profile.supply(), mainBar);
        if (includeFarm) {
            farmModule = new MageFarmComboModule(inputProvider, () -> profile.farm(),
                    () -> key(profile.mainSkillBar(), KeyCode.F1));
            farmModule.setNovaJitter(() -> profile.session().novaJitterPx());
            asasModule = new AsasComboModule(inputProvider, () -> profile.farm(), () -> profile.asas(),
                    () -> profile.asasBuffs());
            asasModule.setTargetPlate(this::targetPlate);
            asasModule.setHome(this::readPlayerCoord, newClickWalker());
            asasModule.setActiveBar(dryRunInput::lastBarKey);
            warriorModule = new WarriorComboModule(inputProvider, () -> profile.farm(), () -> profile.warrior());
            warriorModule.setTargetPlate(this::targetPlate);
            warriorModule.setHome(this::readPlayerCoord, newClickWalker());
            warriorModule.setActiveBar(dryRunInput::lastBarKey);
            archerModule = new ArcherComboModule(inputProvider, () -> profile.farm(), () -> profile.archer());
            archerModule.setTargetPlate(this::targetPlate);
            archerModule.setHome(this::readPlayerCoord, newClickWalker());
            archerModule.setActiveBar(dryRunInput::lastBarKey);
            tpModule = new MageTpModule(inputProvider, () -> profile.tp(),
                    () -> key(profile.mainSkillBar(), KeyCode.F1));
            tpModule.setNameLocator(this::locatePartyMember);
            tpModule.setSelectionCheck(this::partySelectionAt);
            tpModule.setAroundTp(this::beforeTp, this::afterTp);
            repairModule = new RepairSwapModule(inputProvider, () -> profile.repair(),
                    () -> key(profile.mainSkillBar(), KeyCode.F1), null, inventoryGate());
            repairModule.setMouseReturn(AppContext::mousePosition, AppContext::screenCentre);
            repairModule.setInventoryAnchor(() -> profile.inventoryAnchor());
            repairModule.setGenieWindowSample(() -> genieCloseSample);
            repairModule.setTooltipOcr(chatReader::readLinesScaled);
            // Every weapon broken / worn out: Rpr turns itself off and lets go until the user turns it on again.
            repairModule.setOnOutOfWeapons(() -> updateProfile(profile.withRepair(profile.repair().withEnabled(false))));
            vipModule = new VipStorageModule(inputProvider, () -> profile.vip(), captureSource::capture,
                    () -> vipEmptySample, null, inventoryGate());
            weaponSwapModule = new WeaponSwapModule(inputProvider, () -> profile.weaponSwap(),
                    () -> weaponMainSample, () -> weaponRecoverySample, null, inventoryGate());
            repairRouteModule = newRepairRouteModule();
            lootModule = new LootModule(inputProvider, () -> lootConfig, lootEyes(), null);
            modules.addAll(List.of(hpPotModule, mpPotModule, minorPotModule, farmModule, asasModule, warriorModule, tpModule,
                    repairModule, archerModule,
                    vipModule, weaponSwapModule, repairRouteModule));
            modules.add(lootModule);
        } else {
            modules.set(0, hpPotModule);
            modules.set(1, mpPotModule);
            modules.set(2, minorPotModule);
        }
    }

    /** Features the control panel and the Alt+digit hotkeys switch on and off one by one. */
    public enum Feature {
        POT("Pot"), MINOR("Minör"), FARM("Farm"), TP("TP"), RPR("Rpr"), VIP("VIP"), SILAH("Silah"), LOOT("Loot");

        private final String label;

        Feature(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** A feature hotkey: a key, optionally with Alt, or a mouse side button ({@code mouse} 4 = X1, 5 = X2). */
    public record Hotkey(boolean alt, KeyCode key, int mouse) {
        public Hotkey(boolean alt, KeyCode key) {
            this(alt, key, 0);
        }

        @Override
        public String toString() {
            if (mouse > 0) return mouse == 4 ? "X1" : "X2";
            String k = key.name().startsWith("DIGIT_") ? key.name().substring(6) : key.name();
            return alt ? "Alt+" + k : k;
        }

        /** "ALT+DIGIT_1", "Alt+1", "F5", "X1" / "Mouse X2" (side buttons) → hotkey; null when it cannot be read. */
        static Hotkey parse(String s) {
            if (s == null || s.isBlank()) return null;
            String t = s.strip().toUpperCase(java.util.Locale.ROOT).replace(" ", "");
            if (t.equals("X1") || t.equals("MOUSEX1") || t.equals("MOUSE4")) return new Hotkey(false, null, 4);
            if (t.equals("X2") || t.equals("MOUSEX2") || t.equals("MOUSE5")) return new Hotkey(false, null, 5);
            boolean alt = t.startsWith("ALT+");
            if (alt) t = t.substring(4);
            if (t.length() == 1 && Character.isDigit(t.charAt(0))) t = "DIGIT_" + t;
            try {
                return new Hotkey(alt, KeyCode.valueOf(t));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    private static final Map<Feature, String> DEFAULT_HOTKEYS = Map.of(
            Feature.POT, "Alt+1", Feature.FARM, "Alt+2", Feature.TP, "Alt+3", Feature.RPR, "Alt+4",
            Feature.VIP, "Alt+5", Feature.SILAH, "Alt+6", Feature.MINOR, "Alt+7", Feature.LOOT, "Alt+9");

    private Map<Feature, Hotkey> featureHotkeys;
    private Hotkey killKey;
    /** Default keys of "Başlat / Durdur" and the emergency stop ("Duraklat"). */
    static final String DEFAULT_START_KEY = "F10";
    static final String DEFAULT_STOP_KEY = "F12";
    /** hotkeys.properties names of the two keys. */
    static final String START_KEY_NAME = "BASLAT";
    static final String STOP_KEY_NAME = "ACIL";
    private volatile Hotkey startKey;
    private volatile Hotkey stopKey;
    private volatile Runnable startAction = () -> { };
    /** Keys registered for start / stop so far: a changed key stays registered but does nothing. */
    private final java.util.Set<Hotkey> startStopKeys = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Default key of the kill switch (stop everything / bring it back). */
    static final String DEFAULT_KILL_KEY = "F11";

    /**
     * Feature toggle hotkeys: Alt+1 … Alt+7 by default; each can be changed (or switched off with an empty value) in
     * %USERPROFILE%\.kotomate\hotkeys.properties, e.g. {@code TP=Alt+9}.
     */
    public synchronized Map<Feature, Hotkey> featureHotkeys() {
        if (featureHotkeys != null) return featureHotkeys;
        java.util.Properties p = new java.util.Properties();
        Path file = hotkeysFile();
        try {
            if (Files.exists(file)) {
                try (var in = Files.newBufferedReader(file)) {
                    p.load(in);
                }
            }
        } catch (IOException | RuntimeException e) {
            Log.warn("AppContext", "hotkeys.properties okunamadı: " + e.getMessage());
        }
        Map<Feature, Hotkey> out = new java.util.EnumMap<>(Feature.class);
        for (Feature f : Feature.values()) {
            String raw = p.getProperty(f.name(), DEFAULT_HOTKEYS.get(f));
            Hotkey hk = Hotkey.parse(raw);
            if (hk != null) out.put(f, hk);
            else if (raw != null && !raw.isBlank()) Log.warn("AppContext", "Kısayol anlaşılamadı: " + f + "=" + raw);
        }
        String killRaw = p.getProperty("DURDUR", DEFAULT_KILL_KEY);
        killKey = Hotkey.parse(killRaw);
        if (killKey == null && killRaw != null && !killRaw.isBlank()) {
            Log.warn("AppContext", "Kısayol anlaşılamadı: DURDUR=" + killRaw);
        }
        startKey = Hotkey.parse(p.getProperty(START_KEY_NAME, DEFAULT_START_KEY));
        if (startKey == null) startKey = Hotkey.parse(DEFAULT_START_KEY);
        stopKey = Hotkey.parse(p.getProperty(STOP_KEY_NAME, DEFAULT_STOP_KEY));
        if (stopKey == null) stopKey = Hotkey.parse(DEFAULT_STOP_KEY);
        featureHotkeys = java.util.Collections.unmodifiableMap(out);
        return featureHotkeys;
    }

    static Path hotkeysFile() {
        String override = System.getProperty("kotomate.hotkeys.path");
        return override != null ? Path.of(override)
                : Path.of(System.getProperty("user.home"), ".kotomate", "hotkeys.properties");
    }

    /** "Başlat / Durdur" key (F10 by default). */
    public synchronized Hotkey startHotkey() {
        featureHotkeys();
        return startKey;
    }

    /** Emergency stop / "Duraklat" key (F12 by default). */
    public synchronized Hotkey stopHotkey() {
        featureHotkeys();
        return stopKey;
    }

    /** What the start key does (the window's start / stop button). */
    public void setStartAction(Runnable r) {
        this.startAction = r != null ? r : () -> { };
    }

    /** Registers the current start / stop keys; a key acts only while it is still one of them. */
    private void syncStartStopKeys() {
        for (Hotkey hk : java.util.Arrays.asList(startHotkey(), stopHotkey())) {
            if (hk == null || !startStopKeys.add(hk)) continue;
            registerHotkey(hk, () -> {
                if (hk.equals(stopKey)) emergencyStop();
                else if (hk.equals(startKey)) startAction.run();
            });
        }
    }

    /**
     * Changes the start ({@code start} true) or the emergency stop key, e.g. "F9", "Alt+0", "X1"; saved in
     * hotkeys.properties. Returns a line for the UI.
     */
    public synchronized String setStartStopKey(boolean start, String raw) {
        Hotkey hk = Hotkey.parse(raw);
        if (hk == null) return "Tuş anlaşılmadı: " + raw + " (örn. F9, Alt+0, X1)";
        if (hk.equals(start ? stopHotkey() : startHotkey())) return "Başlat ve Duraklat aynı tuş olamaz";
        Path file = hotkeysFile();
        java.util.Properties p = new java.util.Properties();
        try {
            if (Files.exists(file)) {
                try (var in = Files.newBufferedReader(file)) {
                    p.load(in);
                }
            }
            p.setProperty(start ? START_KEY_NAME : STOP_KEY_NAME, hk.toString());
            Files.createDirectories(file.getParent());
            try (var out = Files.newBufferedWriter(file)) {
                p.store(out, "Kotomate kisayollari");
            }
        } catch (IOException | RuntimeException e) {
            return "Kaydedilemedi: " + e.getMessage();
        }
        if (start) startKey = hk;
        else stopKey = hk;
        syncStartStopKeys();
        boolean clash = featureHotkeys().containsValue(hk) || hk.equals(killHotkey());
        Log.info("AppContext", (start ? "Başlat / Durdur" : "Duraklat") + " tuşu: " + hk);
        return (start ? "Başlat / Durdur" : "Duraklat") + " tuşu: " + hk
                + (clash ? " (dikkat: başka bir kısayolla aynı)" : "");
    }

    /**
     * Kill switch key: F11 by default, {@code DURDUR=...} in hotkeys.properties (empty: none). Null when switched off.
     */
    public synchronized Hotkey killHotkey() {
        featureHotkeys();
        return killKey;
    }

    /** The kill switch key as shown in the UI ("F11"), or "" when there is none. */
    public String killKeyText() {
        Hotkey k = killHotkey();
        return k == null ? "" : k.toString();
    }

    /**
     * Kill switch: while running, stops every input at once (the same full pause as F12: the queue is emptied and
     * held keys released); pressed again, everything goes on with exactly the features that were on, since pausing
     * never switches a feature off. Handy while typing in chat.
     */
    public void toggleKill() {
        if (fsm.current() == com.kotomate.core.fsm.FSMState.PAUSED) {
            Log.info("AppContext", "Devam (" + killKeyText() + ")");
            resume();
        } else if (fsm.current() != com.kotomate.core.fsm.FSMState.IDLE) {
            pause("durduruldu (" + killKeyText() + ")");
        }
    }

    public boolean featureOn(Feature f) {
        ProfileConfig.Profile p = profile;
        return switch (f) {
            case POT -> p.hpPot().enabled() || p.mpPot().enabled();
            case MINOR -> p.supply().minor().enabled();
            case FARM -> p.farm().enabled();
            case TP -> p.tp().enabled();
            case RPR -> p.repair().enabled();
            case VIP -> p.vip().enabled();
            case SILAH -> p.weaponSwap().enabled();
            case LOOT -> lootConfig.enabled();
        };
    }

    /** Switches one feature; saved in the profile like the checkbox on its page, applied immediately. */
    public synchronized void setFeature(Feature f, boolean on) {
        if (f == Feature.LOOT) {
            setLootConfig(lootConfig.withEnabled(on));
            Log.info("AppContext", "Özellik " + f.label() + (on ? " açıldı" : " kapatıldı"));
            return;
        }
        ProfileConfig.Profile p = profile;
        ProfileConfig.Profile n = switch (f) {
            case POT -> p.withHpPot(p.hpPot().withEnabled(on)).withMpPot(p.mpPot().withEnabled(on));
            case MINOR -> p.withSupply(p.supply().withMinor(p.supply().minor().withEnabled(on),
                    p.supply().minorMinMp()));
            case FARM -> p.withFarm(p.farm().withEnabled(on));
            case TP -> p.withTp(p.tp().withEnabled(on));
            case RPR -> p.withRepair(p.repair().withEnabled(on));
            case VIP -> p.withVip(p.vip().withEnabled(on));
            case SILAH -> p.withWeaponSwap(p.weaponSwap().withEnabled(on));
            case LOOT -> p;
        };
        updateProfile(n);
        Log.info("AppContext", "Özellik " + f.label() + (on ? " açıldı" : " kapatıldı"));
    }

    public void toggleFeature(Feature f) {
        setFeature(f, !featureOn(f));
    }

    private volatile String lastAction = "";

    /** The last action started or finished, as the session log writes it ("başladı tp-…"). */
    public String lastAction() {
        return lastAction;
    }

    private boolean profileEnabled(AutomationModule m) {
        // While the repair trip runs only the potions and the trip itself act.
        if (repairRouteActive() && (m == farmModule || m == asasModule || m == warriorModule || m == archerModule
                || m == tpModule
                || m == repairModule || m == vipModule || m == lootModule
                || m == weaponSwapModule)) {
            return false;
        }
        if (m == repairRouteModule) return true;
        if (m == hpPotModule) return profile.hpPot().enabled();
        if (m == mpPotModule) return profile.mpPot().enabled();
        if (m == minorPotModule) return profile.supply().minor().enabled();
        if ((m == farmModule || m == asasModule || m == warriorModule || m == archerModule) && attackHeld) {
            return false;
        }
        // Farm is either mage or assassin: the Farm page's class choice picks which engine presses keys.
        if (m == farmModule) {
            return profile.farm().enabled() && meleeSelected() == null;
        }
        if (m == asasModule) return profile.farm().enabled() && profile.asas().active();
        if (m == warriorModule) return profile.farm().enabled() && warriorSelected();
        if (m == archerModule) return profile.farm().enabled() && archerSelected();
        if (m == tpModule) return profile.tp().enabled();
        if (m == repairModule) return profile.repair().enabled();
        if (m == vipModule) return profile.vip().enabled();
        if (m == lootModule) return lootConfig.enabled();
        if (m == weaponSwapModule) return profile.weaponSwap().enabled();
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

    /** Digit templates (0.png .. 9.png) for the player coordinate text; property kotomate.coordDigits.dir overrides. */
    public static Path coordDigitsDir() {
        String o = System.getProperty("kotomate.coordDigits.dir");
        return o != null && !o.isBlank() ? Path.of(o)
                : Path.of(System.getProperty("user.home"), ".kotomate", "coord-digits");
    }

    private volatile com.kotomate.vision.CoordReader coordReader;
    private volatile long coordReaderTriedMs = -1;

    /** The coordinate reader, loaded from {@link #coordDigitsDir()} (retried at most every 5 s while missing). */
    private com.kotomate.vision.CoordReader coordReader() {
        com.kotomate.vision.CoordReader r = coordReader;
        if (r != null) return r;
        long now = System.currentTimeMillis();
        if (coordReaderTriedMs >= 0 && now - coordReaderTriedMs < 5_000) return null;
        coordReaderTriedMs = now;
        try {
            installBundledDigits(coordDigitsDir());
            r = com.kotomate.vision.DigitTemplateCoordReader.fromFolder(coordDigitsDir());
            coordReader = r;
            return r;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * Copies the digit pictures shipped with the app into {@code dir} when it has none yet (a fresh PC or a virtual
     * machine), so the coordinate reader works without cutting templates first. Existing files are never replaced.
     */
    static void installBundledDigits(Path dir) {
        try {
            for (int i = 0; i <= 9; i++) {
                Path f = dir.resolve(i + ".png");
                if (java.nio.file.Files.exists(f)) continue;
                try (var in = AppContext.class.getResourceAsStream("/coord-digits/" + i + ".png")) {
                    if (in == null) return;
                    java.nio.file.Files.createDirectories(dir);
                    java.nio.file.Files.copy(in, f);
                }
            }
        } catch (IOException | RuntimeException e) {
            Log.warn("Koordinat", "rakam şablonları kopyalanamadı: " + e.getMessage());
        }
    }

    /** One line for the live label: "Koordinat: 817, 575" or why it cannot be read. Never call on the FX thread. */
    public String coordStatus() {
        var c = readPlayerCoord();
        if (c.isPresent()) return "Koordinat: " + c.get().x() + ", " + c.get().y();
        String why = coordProblem();
        return why != null ? "Koordinat: " + why : "Koordinat okunamadı, tekrar deneniyor";
    }

    /** Why the coordinate cannot be read right now, or null when it reads fine. Turkish, for the UI. */
    public String coordProblem() {
        int[] client = gameClient();
        if (client == null) return "Oyun penceresi bulunamadı (başlıkta \"" + com.kotomate.input.WindowControl.GAME_TITLE
                + "\" geçen pencere yok)";
        if (coordReader() == null) return "Rakam şablonları yüklenemedi (" + coordDigitsDir() + ")";
        if (readPlayerCoord().isPresent()) return null;
        return "Koordinat yazısı okunamadı: \"Koordinat Alanı Seç\" ile sadece sayıların olduğu yeri seç";
    }

    /**
     * Saves a box drawn around the coordinate text (screen coordinates) as the coordinate region, relative to the
     * game window, then tries one read. Returns a short Turkish result for the UI.
     */
    public synchronized String onCoordRegionPicked(CalibrationDialog.CapturedSelection sel) {
        if (sel == null) return "Seçim iptal";
        int[] client = gameClient();
        if (client == null) return "Oyun penceresi bulunamadı; alan kaydedilmedi";
        Rect r = new Rect(sel.screenX() - client[0], sel.screenY() - client[1], sel.width(), sel.height());
        updateProfile(profile.withRoute(profile.route().withCoordRegion(r)));
        var c = readPlayerCoord();
        String msg = c.isPresent() ? "Koordinat alanı kaydedildi, okunan: " + c.get().x() + ", " + c.get().y()
                : "Koordinat alanı kaydedildi ama okunamadı; sadece sayıları kapsayacak şekilde tekrar seç";
        Log.info("Koordinat", msg + " (alan " + r + ")");
        return msg;
    }

    /** Screen rectangle {x, y, w, h} of the game's client area, or null when the game window is not found. */
    public int[] gameClient() {
        return com.kotomate.input.WindowControl.gameClientRect();
    }

    /**
     * The player's position read from the coordinate text, or empty when the game window, the digit templates or
     * a readable text is missing. The region is relative to the game's client area, so moving the game window does
     * not break it.
     */
    public Optional<com.kotomate.core.nav.Coord> readPlayerCoord() {
        int[] client = gameClient();
        if (client == null) return Optional.empty();
        ProfileConfig.Rect r = profile().route().coordRegionOrDefault();
        if (r.width() <= 0 || r.height() <= 0) return Optional.empty();
        com.kotomate.vision.CoordReader reader = coordReader();
        if (reader == null) return Optional.empty();
        try {
            return reader.read(captureSource.captureRegion(client[0] + r.x(), client[1] + r.y(), r.width(),
                    r.height()));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private volatile com.kotomate.modules.RepairRouteModule repairRouteModule;

    /** The repair trip of this session (null before the modules are built). */
    public com.kotomate.modules.RepairRouteModule repairRoute() {
        return repairRouteModule;
    }

    /** True while a repair trip is between start and DONE / ABORT / stop. */
    public boolean repairRouteActive() {
        var m = repairRouteModule;
        if (m == null) return false;
        var st = m.step();
        return st != com.kotomate.modules.RepairRouteModule.Step.IDLE
                && st != com.kotomate.modules.RepairRouteModule.Step.DONE
                && st != com.kotomate.modules.RepairRouteModule.Step.ABORT;
    }

    /**
     * Starts a repair trip; returns null when it started, else why not. The bot must be running (BAŞLAT), since the
     * trip is driven by the capture loop; the route section is switched on in the profile. Dry Run is respected:
     * every key and click goes through the same input as the other modules.
     */
    public synchronized String startRepairRoute() {
        if (!running) return "Önce BAŞLAT ile botu çalıştır";
        var m = repairRouteModule;
        if (m == null) return "Tamir rotası hazır değil";
        if (repairRouteActive()) return "Tamir rotası zaten çalışıyor";
        if (!profile.supply().townReady()) return "Town tuşu ayarlı değil (Erzak bölümü)";
        if (!profile.route().enabled()) updateProfile(profile.withRoute(profile.route().withEnabled(true)));
        return m.start(System.currentTimeMillis()) ? null : "Tamir rotası başlatılamadı";
    }

    /** Stops a running repair trip and drops its queued inputs. */
    public synchronized void stopRepairRoute() {
        var m = repairRouteModule;
        if (m == null) return;
        m.stop();
        actionQueue.retainIf(a -> !isRouteAction(a.id()));
        if (actionWorker != null) actionWorker.abortCurrentUnless(id -> !isRouteAction(id));
    }

    static boolean isRouteAction(String id) {
        return "repair-route".equals(id) || "walk-click".equals(id);
    }

    /** Route templates (NPC label, dialog option, repair window); property kotomate.routeTemplates.dir overrides. */
    public static Path routeTemplatesDir() {
        String o = System.getProperty("kotomate.routeTemplates.dir");
        return o != null && !o.isBlank() ? Path.of(o)
                : Path.of(System.getProperty("user.home"), ".kotomate", "templates", "route");
    }

    /** Screen rectangle {x, y, w, h} of the whole game window, or null when it is not found. */
    public int[] gameWindow() {
        return com.kotomate.input.WindowControl.gameWindowRect();
    }

    /** Finds the repair route's templates inside the game window. */
    public com.kotomate.modules.ScreenProbe routeProbe() {
        return new RouteTemplateProbe(routeTemplatesDir(), captureSource, this::gameWindow);
    }

    /** Screen pixels per game unit for click-to-move (a click 20 px away is about one unit of walking). */
    static final double WALK_PIXELS_PER_UNIT = 20;

    /**
     * Click-to-move walker for the game window: the character stands at the client area's centre, a little below
     * the middle; clicks stay off the HP/MP bars (top left), the skill bar and chat (bottom) and the window edges.
     * Clicks are queued actions, so Dry Run only logs them.
     */
    public com.kotomate.modules.ClickWalker newClickWalker() {
        return new com.kotomate.modules.ClickWalker(inputProvider,
                () -> {
                    int[] c = gameClient();
                    return c == null ? null : new ProfileConfig.Point2D(c[0] + c[2] / 2, c[1] + (int) (c[3] * 0.55));
                },
                p -> {
                    int[] c = gameClient();
                    return c != null && p.x() >= c[0] + 260 && p.x() <= c[0] + c[2] - 40
                            && p.y() >= c[1] + 140 && p.y() <= c[1] + c[3] - 260;
                },
                click -> actionQueue.offer(new com.kotomate.core.action.Action("walk-click", 16, click)),
                System::currentTimeMillis, WALK_PIXELS_PER_UNIT);
    }

    /** The repair trip, wired to this context (not started; {@link com.kotomate.modules.RepairRouteModule#start}). */
    public com.kotomate.modules.RepairRouteModule newRepairRouteModule() {
        com.kotomate.core.nav.RouteStore store = com.kotomate.core.nav.RouteStore.openDefault();
        return new com.kotomate.modules.RepairRouteModule(inputProvider, () -> profile().route(),
                () -> profile().supply(), () -> profile().repair(), this::readPlayerCoord,
                name -> {
                    try {
                        return store.loadVariants(name);
                    } catch (IOException | RuntimeException e) {
                        return List.of();
                    }
                },
                newClickWalker(), null,
                () -> {
                    int[] w = gameWindow();
                    return w == null ? null : new int[]{w[0], w[1]};
                },
                routeProbe());
    }

    public VisionEngine visionEngine() {
        return visionEngine;
    }

    /** Referans frame'leri döndür — test ve calibration için. */
    public List<CapturedFrame> referenceFrames() {
        return referenceFrames;
    }

    /** MainWorker başlat — MainWorker gerçek yakalama-analiz-döngüsünü yürütür. */
    public synchronized MainWorker start() {
        if (mainWorker == null) {
            mainWorker = MainWorker.builder(captureSource, visionEngine, fsm, actionQueue, snapshotPublisher)
                    .liveBars(() -> barSpecs)
                    .liveMobRefs(this::activeMobRefs)
                    .liveRegion(this::targetRegion)
                    .liveProfile(() -> profile)
                    .onCritGuard(this::critPause)
                    .critExempt(m -> m == hpPotModule || m == mpPotModule || m == minorPotModule)
                    .onCritHold(this::critHold)
                    .modules(modules)
                    .pollIntervalMs(appConfig.pollIntervalMs())
                    .moduleEnabled(this::isModuleEnabled)
                    .onFrameCaptured(this::onFrame)
                    .liveProbes(this::probes)
                    .timer(loopTimer)
                    .build();
        }
        fsm.transition(new Event.RunRequested());
        pauseReason = null;
        attackHeld = false;
        gameWatch.reset();
        supplyWatch.reset();
        weaponSwapModule.reset();
        tpModule.resetChat(); // chat already on screen at start is old: no TP for stale requests
        chatSeenLogged = false;
        combatLog.reset();
        noTargetWatch.reset();
        sessionEnded = false;
        sessionStopAtFor = "";
        sessionStopAtMs = -1;
        lastSummaryMs = System.currentTimeMillis();
        stats.start();
        blackBox.clearFrames();
        sessionLog.open();
        logTpSetup();
        lastSeenLine = "";
        sessionLog.line("OTURUM", "başladı" + (dryRunInput.dryRun() ? " (kuru çalıştırma)" : ""));
        mainWorker.start();
        if (actionWorker == null) {
            actionWorker = new ActionWorker(fsm, actionQueue);
            actionWorker.setOnActionDone(stats::action);
            actionWorker.setTrace(s -> {
                sessionLog.line("EYLEM", s);
                lastAction = java.time.LocalTime.now().withNano(0) + "  " + s;
            });
        }
        actionWorker.start();
        setRunning(true);
        return mainWorker;
    }

    /** MainWorker ve ActionWorker durdur; kuyruğu boşalt, basılı tuşları bırak, FSM'i IDLE'a al. */
    public synchronized void stop() {
        setRunning(false);
        if (repairRouteModule != null) repairRouteModule.stop();
        if (stats.running()) Log.info("AppContext", "Oturum özeti: " + stats.summary());
        stats.stop();
        if (mainWorker != null) mainWorker.stop();
        if (actionWorker != null) actionWorker.stop();
        if (sessionLog.isOpen()) {
            sessionLog.line("OTURUM", "durdu");
            sessionLog.close();
        }
        actionQueue.clear();
        inputProvider.releaseAll();
        fsm.reset();
    }

    /** HP critical: drop everything but potions and stop the running non-potion action; potions keep going. */
    private void critHold() {
        int dropped = actionQueue.retainIf(a -> a.id().startsWith("potion-"));
        // Never cut a running potion: it is what keeps the character alive right now.
        if (actionWorker != null) actionWorker.abortCurrentUnless(id -> id.startsWith("potion-"));
        Log.warn("AppContext", "Kritik can: yalnızca pot (" + dropped + " eylem iptal)");
        blackBox.dump("kritik can");
    }

    private void critPause() {
        pause("kritik can eşiği uzun sürdü");
        alarmSound();
        alert("CRIT", "Can 10 saniyeden uzun kritik kaldı. Bot duraklatıldı.");
    }

    /** Acil durdurma (F12 / Duraklat düğmesi): FSM'i duraklat, kuyruğu boşalt, basılı tuşları bırak. */
    public void emergencyStop() {
        pause("acil durdurma (F12)");
    }

    private void pause(String reason) {
        fsm.transition(new Event.PauseRequested());
        actionQueue.clear();
        if (actionWorker != null) actionWorker.abortCurrent();
        inputProvider.releaseAll();
        Log.warn("AppContext", "Duraklatıldı: " + reason);
        pauseReason = reason;
        blackBox.dump(reason);
    }

    /** Why the bot paused itself last (null after resume / start), or the game-behind hold. */
    public String pauseReason() {
        if (pauseReason == null && running && gameBehind()) return GAME_BEHIND;
        return pauseReason;
    }

    static final String GAME_BEHIND = "Oyun arka planda, duraklatıldı";
    private static final long FRONT_CHECK_MS = 300;
    private volatile long frontCheckedAt = Long.MIN_VALUE;
    private volatile boolean behind;

    /**
     * True while another window is in front of the game. Every macro holds still then (no Z, no skill, no walking)
     * and carries on by itself when the game is in front again. Unknown (no game window found) counts as in front.
     */
    boolean gameBehind() {
        long now = System.currentTimeMillis();
        if (frontCheckedAt == Long.MIN_VALUE || now - frontCheckedAt >= FRONT_CHECK_MS) {
            frontCheckedAt = now;
            boolean b = Boolean.FALSE.equals(gameInFront());
            if (b != behind) {
                behind = b;
                if (b) Log.warn("Ön plan", GAME_BEHIND);
                else Log.info("Ön plan", "Oyun önde, devam ediliyor");
            }
        }
        return behind;
    }

    /** Warrior "Yere Vur" hotkeys registered so far (a changed key leaves the old one registered but inert). */
    private final java.util.Set<Hotkey> yereVurKeys = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Registers the Warrior "Yere Vur" hotkey from the profile; it acts only while it is still the profile's key. */
    private void syncYereVurHotkey() {
        Hotkey hk = Hotkey.parse(profile.warrior().yereVurKey());
        if (hk == null) {
            if (!profile.warrior().yereVurKey().isBlank()) {
                Log.warn("AppContext", "Yere Vur kısayolu anlaşılamadı: " + profile.warrior().yereVurKey());
            }
            return;
        }
        if (!yereVurKeys.add(hk)) return;
        registerHotkey(hk, () -> {
            if (hk.equals(Hotkey.parse(profile.warrior().yereVurKey()))) requestYereVur();
        });
    }

    /** Warrior card start / stop hotkeys registered so far (a changed key stays registered but inert). */
    private final java.util.Set<Hotkey> toggleKeys = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Registers the Warrior card's "Farm Aktif" hotkey (e.g. X1); it acts only while it is the profile's key. */
    private void syncToggleHotkey() {
        Hotkey hk = Hotkey.parse(profile.warrior().toggleKey());
        if (hk == null) {
            if (!profile.warrior().toggleKey().isBlank()) {
                Log.warn("AppContext", "Başlat/Durdur kısayolu anlaşılamadı: " + profile.warrior().toggleKey());
            }
            return;
        }
        if (!toggleKeys.add(hk)) return;
        registerHotkey(hk, () -> {
            if (hk.equals(Hotkey.parse(profile.warrior().toggleKey()))) toggleFeature(Feature.FARM);
        });
    }

    private void registerHotkey(Hotkey hk, Runnable callback) {
        if (hk.mouse() > 0) hotkeyListener.registerMouse(hk.mouse(), callback);
        else if (hk.alt()) hotkeyListener.registerAlt(hk.key(), callback);
        else hotkeyListener.register(hk.key(), callback);
    }

    /**
     * Warrior "Yere Vur": the next warrior turn presses the sequence, then the attack goes on. Only while the
     * warrior farm runs. Returns false when it is not running.
     */
    public boolean requestYereVur() {
        WarriorComboModule w = warriorModule;
        if (w == null || !profile.farm().enabled() || !warriorSelected()) return false;
        w.requestSequence();
        return true;
    }

    /** Extra global hotkey (e.g. F10 start / stop from the window); callbacks run on the hook thread. */
    public void registerHotkey(KeyCode key, Runnable callback) {
        hotkeyListener.register(key, callback);
    }

    /** Three short beeps for alarms the user must notice (death, disconnect, out of potions). */
    static void alarmSound() {
        Thread.ofVirtual().name("Alarm").start(() -> {
            try {
                for (int i = 0; i < 3; i++) {
                    java.awt.Toolkit.getDefaultToolkit().beep();
                    Thread.sleep(350);
                }
            } catch (InterruptedException | RuntimeException | Error ignored) {
                // headless / no sound device
            }
        });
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
        ProfileConfig.RepairConfig r = p.repair();
        if (r.enabled() && r.weaponSlot() == null) {
            issues.add("Rpr & Değiştir açık ama silah slotu seçilmedi.");
        }
        if (r.enabled() && !r.useHammer() && (!r.swapEnabled() || r.swapItems().isEmpty())) {
            issues.add("Rpr & Değiştir açık ama ne tamir (hammer) ne de yedek item var.");
        }
        ProfileConfig.VipConfig v = p.vip();
        if (v.enabled() && !VipStorageModule.ready(v)) {
            issues.add("VIP Kasa açık ama 1. slot, 28. slot, VIP butonu ya da aktarılacak slotlar seçilmedi.");
        }
        if (v.enabled() && vipEmptySample == null) {
            issues.add("VIP Kasa açık ama boş slot örneği alınmadı (dolu algılama ve aktarma teyidi için gerekli).");
        }
        if (lootConfig.enabled() && lootSlotSample == null) {
            issues.add("Oto Loot açık ama loot penceresinin boş kutusu seçilmedi (Farm → Oto Loot).");
        }
        if (lootConfig.enabled() && lootChestSamples.isEmpty()) {
            issues.add("Oto Loot açık ama sandık örneği alınmadı (Farm → Oto Loot).");
        }
        ProfileConfig.WeaponSwapConfig ws = p.weaponSwap();
        if (ws.enabled() && !ws.ready()) {
            issues.add("Recovery silahı açık ama yedek silah slotu seçilmedi (sürükle modunda takılı slot da gerekir).");
        }
        if ((r.enabled() || v.enabled() || ws.enabled()) && !inventoryAnchorReady()) {
            issues.add("Rpr & Değiştir / VIP Kasa için envanter referansı seçilmedi (Envanter Kontrolü kartı).");
        }
        ProfileConfig.SupplyConfig sup = p.supply();
        boolean needsTown = sup.autoTown()
                || (sup.potOutCheck() && sup.potOutAction() == ProfileConfig.PotOutAction.TOWN);
        if (needsTown && !sup.townReady()) {
            issues.add("Otomatik town açık ama town slotu ya da town noktası seçilmedi (Autopot → Town).");
        }
        if (t.enabled() && !chatReader.isAvailable()) {
            issues.add("Mage TP açık ama 'tesseract' bulunamadı (Windows: Tesseract-OCR kurun; macOS: brew install"
                    + " tesseract).");
        }
        if (t.enabled() && t.members().stream().anyMatch(m -> m.enabled() && !t.canReach(m))) {
            issues.add("Mage TP: isimle eklenen üyeler için parti listesi bölgesi seçilmedi.");
        }
        return issues;
    }

    /** At start: says in the log whether the chat TP can pull anyone at all, and why not. */
    private void logTpSetup() {
        ProfileConfig.TpConfig t = profile.tp();
        if (t == null || !t.enabled()) return;
        long members = t.members().stream().filter(ProfileConfig.PartyMember::enabled).count();
        if (t.chatRegion() == null) Log.warn("Mage TP", "Chat bölgesi seçilmedi: TP istekleri okunamaz");
        else if (members == 0) Log.warn("Mage TP", "TP üye listesi boş: chat'te TP yazan kimse çekilmez");
        else Log.info("Mage TP", "Açık: " + members + " üye, tetik " + String.join("/", t.triggerWords()));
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
        if (profile.safety().dryRun()) {
            warnings.add("Kuru çalıştırma açık: oyuna tuş / tık gönderilmez, yalnızca Güvenlik sayfasına yazılır.");
        }
        ProfileConfig.VipConfig v = profile.vip();
        if (v.enabled() && v.enterAfterEach()) {
            warnings.add("VIP Kasa her slottan sonra Enter basacak: onay penceresi yoksa chat açılabilir.");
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
        ProfileConfig.Profile p = profile;
        ProfileConfig.Profile d = ProfileConfig.defaultProfile();
        BarSpec hp = p.hpBar(), mp = p.mpBar();
        // Grab only the box around both bars: a full-screen grab ~3x/s was most of the idle CPU.
        int ux = Math.max(0, Math.min(hp.x(), mp.x()));
        int uy = Math.max(0, Math.min(hp.y(), mp.y()));
        int ux1 = Math.max(hp.x() + hp.width(), mp.x() + mp.width());
        int uy1 = Math.max(hp.y() + hp.height(), mp.y() + mp.height());
        // Null when the bars lie outside the screen: each preview then shows "no reading", as before.
        CapturedFrame frame = captureSource.captureRegion(ux, uy, ux1 - ux, uy1 - uy);
        List<BarPreview> out = new ArrayList<>(2);
        for (BarSpec spec : List.of(hp, mp)) {
            BarSpec def = "hp".equals(spec.name()) ? d.hpBar() : d.mpBar();
            BarSpec local = new BarSpec(spec.name(), spec.x() - ux, spec.y() - uy, spec.width(), spec.height(),
                    spec.hueMin(), spec.hueMax(), spec.satMin(), spec.valMin());
            CapturedFrame c = frame == null ? null
                    : crop(frame, new Rect(local.x(), local.y(), local.width(), local.height()));
            double ratio = c == null ? 0.0 : barReader.read(frame, local);
            out.add(new BarPreview(spec.name(), ratio, c, !sameRegion(spec, def)));
        }
        return out;
    }

    private static boolean sameRegion(BarSpec a, BarSpec b) {
        return a.x() == b.x() && a.y() == b.y() && a.width() == b.width() && a.height() == b.height();
    }

    /** Duraklatılmış FSM'i devam ettir. */
    public void resume() {
        pauseReason = null;
        attackHeld = false;
        gameWatch.reset();
        supplyWatch.resetPots(); // auto town re-arms only once HP was back above its level
        noTargetWatch.reset();
        fsm.transition(new Event.ResumeRequested());
    }

    /** Uygulama kapanışı: worker'ları durdur ve global kısayol dinleyicisini kapat. */
    public void shutdown() {
        stop();
        telegramRemote.stop();
        hotkeyListener.close();
        blackBox.uninstall();
        sessionLog.close();
    }

    /** Modülü canlı olarak etkinleştir / devre dışı bırak. */
    public void setModuleEnabled(AutomationModule module, boolean enabled) {
        if (module == null) return;
        if (enabled) disabledModules.remove(module);
        else disabledModules.add(module);
    }

    public boolean isModuleEnabled(AutomationModule module) {
        return !disabledModules.contains(module) && profileEnabled(module) && !gameBehind();
    }

    public boolean isRunning() {
        return running;
    }

    public void setRunning(boolean running) {
        this.running = running;
    }
}
