package com.kotomate.modules;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.action.ActionSteps;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.RepairConfig;
import com.kotomate.core.logging.Log;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.LogTextImage;
import com.kotomate.vision.SlotProbe;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

/**
 * Watches the red-tint ratio around the equipped weapon (snapshot value {@link #PROBE}, published only while the
 * inventory is open); with a weapon in each hand also the right hand ({@link #RIGHT_PROBE}), each hand with its own
 * backups: a left-hand / two-handed backup is equipped by a right-click, a right-hand one is dragged onto the
 * right-hand slot (a right-click would put it in the left hand). When it reaches the broken threshold it presses the repair hammer once; if the weapon is
 * still broken after the cooldown it equips the next backup item that is not broken itself (right-click in the
 * inventory). With an inventory anchor and "open inventory if needed" on (the default), the inventory is kept
 * open while the module is on: when it is found closed (two readings in a row) it is opened again, retried every
 * {@link #OPEN_RETRY_MS} ({@link #OPEN_SLOW_RETRY_MS} after {@link #SLOW_AFTER_FAILS} failed tries), the weapon slot
 * is checked and the inventory is left open. It never toggles while the last reading shows the inventory open.
 * One backup per attempt: a slow right-click ({@link GameClick}), the mouse leaves the slots, then the weapon slot
 * is read again after {@link #VERIFY_WAIT_MS}; a still broken weapon tries the next backup on the next cycle.
 * Swaps and repairs are at least {@link #MIN_ACTION_GAP_MS} apart.
 * After a right-click on an item the mouse leaves the inventory slots, so the cursor does not cover the icons the
 * probes read. Each cycle is one queued action with abortable, potion-yielding steps.
 */
public final class RepairSwapModule implements AutomationModule {
    /** Snapshot value name carrying the red ratio (0..1) measured around the weapon slot. */
    public static final String PROBE = "repair.red";
    /** Same for the right-hand weapon when two weapons are held ("İki elde iki silah"). */
    public static final String RIGHT_PROBE = "repair.redRight";
    /** Snapshot value name: 1 when the inventory anchor matches, 0 when not (absent without an anchor). */
    public static final String INVENTORY_PROBE = "inv.open";
    static final int PRIORITY = 18;
    /** How often a closed inventory is opened again while the module is on. */
    static final long OPEN_RETRY_MS = 2_000;
    /** Retry gap after {@link #SLOW_AFTER_FAILS} failed opens in a row. */
    static final long OPEN_SLOW_RETRY_MS = 5_000;
    static final int SLOW_AFTER_FAILS = 5;
    /**
     * The inventory must read closed this long without a break before it is opened: a tooltip over the anchor (the
     * mouse resting on an item) must not make the bot toggle an inventory that is in fact open.
     */
    static final long CLOSED_CONFIRM_MS = 3_000;
    /** Margin (px) around the inventory points (anchor, weapon, backups) where the mouse counts as "on the inventory". */
    static final int INVENTORY_AREA_MARGIN_PX = 120;
    /** Wait after equipping a backup before the weapon slot is read again. */
    static final long VERIFY_WAIT_MS = 900;
    /** Shortest gap between two repairs / swaps, whatever the configured cooldown. */
    static final long MIN_ACTION_GAP_MS = 1_500;
    /** Distance (px) from a probed slot within which the mouse is considered to cover it. */
    static final int COVER_PX = 24;
    static final long EQUIP_STEP_MS = 350;
    /** Genie window: wait after opening it and after choosing a tab / ticking. */
    static final long GENIE_OPEN_MS = 900;
    static final long GENIE_STEP_MS = 450;
    /** Share of tick-blue pixels in the 16x16 box around the checkbox from which it counts as ticked. */
    static final double GENIE_TICK_RATIO = 0.06;
    /** The learned close-button picture must match at least this much, else the window is taken as not open. */
    static final double GENIE_WINDOW_MATCH = 0.88;
    /** Durability tracking: how often the worn weapon's tooltip is read, and the wait for a tooltip to show. */
    static final long DURABILITY_CHECK_MS = 2_500;
    static final long TOOLTIP_WAIT_MS = 450;
    /** Text pixels of the tooltip: brightest channel from this up (its red durability line is dim). */
    static final int TOOLTIP_TEXT_THRESHOLD = 80;
    /** Box read around the hovered point for its tooltip: this far left / up of it, and this far past it. */
    static final int TOOLTIP_LEFT = 520;
    static final int TOOLTIP_UP = 560;
    static final int TOOLTIP_MARGIN = 80;
    /** After every backup was found below the minimum, the backups are not looked at again for this long. */
    static final long NO_BACKUP_RETRY_MS = 60_000;

    private final InputProvider input;
    private final Supplier<RepairConfig> config;
    private final Supplier<KeyCode> mainBar;
    private final LongConsumer pause;
    private final InventoryGate gate;
    private final AtomicInteger swapIndex = new AtomicInteger();
    private final AtomicInteger rightSwapIndex = new AtomicInteger();
    /** The Genie hammer was switched on for the current "no healthy weapon" spell. */
    private volatile boolean genieDone;
    private volatile Supplier<CapturedFrame> genieWindowSample = () -> null;
    private volatile java.util.function.Function<CapturedFrame, List<String>> tooltipOcr = f -> List.of();
    private volatile DurabilityText.Durability lastDurability;
    private volatile Long lastDurabilityCheckMs;
    private volatile Long noBackupSinceMs;
    /** Called once every weapon (worn and backups) was found broken: the app turns Rpr off. */
    private volatile Runnable onOutOfWeapons = () -> { };
    private final AtomicInteger repairs = new AtomicInteger();
    private final AtomicInteger swaps = new AtomicInteger();
    private volatile Long lastActionMs;
    private volatile Long lastClosedCheckMs;
    /** Since when the inventory has read closed without a break (null: it read open, or the mouse is over it). */
    private volatile Long closedSinceMs;
    /** Repair-paper presses in the current broken spell (reset when the weapon reads healthy). */
    private volatile int hammerTries;
    /** The paper is pressed this often in a row (still broken after it: out of paper) before Rpr gives up. */
    static final int HAMMER_TRIES = 2;
    /** Failed opens in a row; reset once the inventory is seen open. */
    private final AtomicInteger failedOpens = new AtomicInteger();
    private volatile Supplier<Point2D> pointer = () -> null;
    private volatile Supplier<Point2D> park = () -> null;

    public RepairSwapModule(InputProvider input, Supplier<RepairConfig> config, Supplier<KeyCode> mainBar,
                            LongConsumer pause) {
        this(input, config, mainBar, pause, InventoryGate.UNKNOWN);
    }

    public RepairSwapModule(InputProvider input, Supplier<RepairConfig> config, Supplier<KeyCode> mainBar,
                            LongConsumer pause, InventoryGate gate) {
        if (input == null) throw new IllegalArgumentException("input must not be null");
        if (config == null) throw new IllegalArgumentException("config must not be null");
        this.input = input;
        this.config = config;
        this.mainBar = mainBar != null ? mainBar : () -> null;
        this.pause = pause != null ? pause : RepairSwapModule::sleep;
        this.gate = gate != null ? gate : InventoryGate.UNKNOWN;
    }

    /**
     * Where the mouse goes after the module right-clicks an item: back to {@code pointer} (the position before the
     * click) unless that covers the weapon slot or a backup item, else to {@code park} (a neutral spot). Either may
     * return null; with neither the mouse is moved just off the clicked item.
     */
    public void setMouseReturn(Supplier<Point2D> pointer, Supplier<Point2D> park) {
        this.pointer = pointer != null ? pointer : () -> null;
        this.park = park != null ? park : () -> null;
    }

    @Override
    public String name() {
        return "RepairSwapModule";
    }

    @Override
    public void evaluate(Snapshot snapshot, ActionQueue queue) {
        if (snapshot == null) throw new IllegalArgumentException("snapshot must not be null");
        if (queue == null) throw new IllegalArgumentException("queue must not be null");
        RepairConfig cfg = config.get();
        if (cfg == null || !cfg.enabled() || (cfg.weaponSlot() == null && !cfg.dual().rightWatched())) {
            failedOpens.set(0);
            return;
        }
        long now = snapshot.timestampMs();
        if (cfg.durabilityReady()) {
            if (lastDurabilityCheckMs != null && now - lastDurabilityCheckMs < Math.max(DURABILITY_CHECK_MS,
                    gap(cfg))) return;
            if (queue.offer(durabilityCycle(cfg, queue, now))) lastDurabilityCheckMs = now;
            return;
        }
        var red = worst(snapshot, cfg);
        if (red.isPresent() || snapshot.bar(INVENTORY_PROBE).orElse(0) >= 1.0) {
            failedOpens.set(0);
            closedSinceMs = null;
        }
        if (red.isPresent()) {
            if (red.getAsDouble() < cfg.brokenThreshold()) {
                hammerTries = 0;
                return;
            }
            if (lastActionMs != null && now - lastActionMs < gap(cfg)) return;
            if (queue.offer(cycle(cfg, queue, red.getAsDouble(), now))) lastActionMs = now;
            return;
        }
        // No reading: the inventory is closed. Keep it open while the module is on: open it, check, leave it open.
        if (!gate.known() || !cfg.toggleInventory()) return;
        // A tooltip under the mouse can hide the anchor: while the mouse is on the inventory, "closed" means nothing.
        Point2D mouse = pointer.get();
        if (mouse != null && onInventory(cfg, mouse)) {
            closedSinceMs = null;
            return;
        }
        Long since = closedSinceMs;
        if (since == null) {
            closedSinceMs = now;
            return;
        }
        if (now - since < CLOSED_CONFIRM_MS) return;
        long retry = failedOpens.get() >= SLOW_AFTER_FAILS ? OPEN_SLOW_RETRY_MS : OPEN_RETRY_MS;
        if (lastClosedCheckMs != null && now - lastClosedCheckMs < retry) return;
        if (queue.offer(cycle(cfg, queue, null, now))) lastClosedCheckMs = now;
    }

    /** The higher red reading of the watched hand(s); empty while the inventory is closed. */
    private static java.util.OptionalDouble worst(Snapshot snapshot, RepairConfig cfg) {
        var left = snapshot.bar(PROBE);
        var right = cfg.dual().rightWatched() ? snapshot.bar(RIGHT_PROBE) : java.util.OptionalDouble.empty();
        if (left.isEmpty()) return right;
        if (right.isEmpty()) return left;
        return java.util.OptionalDouble.of(Math.max(left.getAsDouble(), right.getAsDouble()));
    }

    /**
     * One weapon slot that is watched: the two-handed weapon (or the left hand), equipped by a right-click on a
     * backup, or the right hand, equipped by dragging a backup onto its slot.
     */
    record Hand(String label, Point2D slot, List<Point2D> items, boolean drag, AtomicInteger next) {
    }

    List<Hand> hands(RepairConfig cfg) {
        List<Hand> out = new java.util.ArrayList<>();
        boolean dual = cfg.dual().on();
        if (cfg.weaponSlot() != null) {
            out.add(new Hand(dual ? "Sol el" : "Silah", cfg.weaponSlot(), cfg.swapItems(), false, swapIndex));
        }
        if (cfg.dual().rightWatched()) {
            out.add(new Hand("Sağ el", cfg.dual().rightSlot(), cfg.dual().rightItems(), true, rightSwapIndex));
        }
        return out;
    }

    /**
     * One check: opens the inventory if needed (and leaves it open), measures the weapon slot and, if it is broken,
     * presses the hammer or equips a backup. A check started from a closed inventory ({@code observed} null) only
     * acts when the cooldown since the last repair / swap has passed.
     */
    private Action cycle(RepairConfig cfg, ActionQueue queue, Double observed, long now) {
        return new Action("repair-cycle", PRIORITY, () -> {
            ActionSteps steps = new ActionSteps(pause, queue, PRIORITY);
            // The frame that queued this cycle already showed the inventory open: never toggle on top of it.
            InventoryGate.Opened opened = observed != null ? InventoryGate.Opened.ALREADY : openIfAllowed(cfg, steps);
            if (opened == InventoryGate.Opened.FAILED) {
                int n = failedOpens.incrementAndGet();
                Log.warn("RepairSwapModule", "Envanter açılamadı (" + n + ". deneme), "
                        + (n >= SLOW_AFTER_FAILS ? OPEN_SLOW_RETRY_MS : OPEN_RETRY_MS) / 1000 + " sn sonra tekrar");
                return;
            }
            if (opened == InventoryGate.Opened.BY_US) {
                failedOpens.set(0);
                Log.info("RepairSwapModule", "Envanter açıldı");
            }
            CapturedFrame frame = gate.grab().get();
            List<Hand> broken = new java.util.ArrayList<>();
            double worstRed = 0;
            for (Hand h : hands(cfg)) {
                Double m = frame != null ? SlotProbe.redRatio(frame, h.slot().x(), h.slot().y(), cfg.probeSize())
                        : observed;
                if (m != null && m >= cfg.brokenThreshold()) {
                    broken.add(h);
                    worstRed = Math.max(worstRed, m);
                }
            }
            if (broken.isEmpty()) {
                hammerTries = 0;
                genieDone = false;
                return;
            }
            if (observed == null) {
                Long last = lastActionMs;
                if (last != null && now - last < gap(cfg)) return;
                lastActionMs = now;
            }
            boolean swapping = cfg.swapEnabled() && (hammerTries > 0 || !cfg.useHammer());
            boolean swapped = false;
            for (Hand h : broken) {
                Point2D backup = swapping && !h.items().isEmpty() ? healthyBackup(h, cfg, frame) : null;
                if (backup == null) continue;
                if (Boolean.FALSE.equals(gate.openNow())) {
                    // Never click into the game world: the inventory must still be open right before the click.
                    Log.info("RepairSwapModule", "Envanter tıklamadan hemen önce kapalı göründü; tıklama atlandı");
                    return;
                }
                Point2D before = pointer.get();
                Log.info("RepairSwapModule", String.format(java.util.Locale.ROOT,
                        "%s kırık (kırmızı %%%d), yedek item (%d, %d) %s", h.label(), Math.round(worstRed * 100),
                        backup.x(), backup.y(), h.drag() ? "sağ el slotuna sürükleniyor" : "sağ tık"));
                equip(h, backup);
                moveOffSlots(cfg, before, backup);
                swaps.incrementAndGet();
                swapped = true;
                steps.pause(VERIFY_WAIT_MS);
                CapturedFrame after = gate.grab().get();
                if (after != null) {
                    double red2 = SlotProbe.redRatio(after, h.slot().x(), h.slot().y(), cfg.probeSize());
                    Log.info("RepairSwapModule", String.format(java.util.Locale.ROOT,
                            "%s değişim sonrası kırmızı %%%d: %s", h.label(), Math.round(red2 * 100),
                            red2 < cfg.brokenThreshold() ? "silah sağlam" : "hâlâ kırık, sonraki döngüde diğer yedek"));
                }
            }
            // No healthy weapon left: the repair paper was tried (or is off) and no backup could be worn.
            boolean outOfWeapons = !swapped && (hammerTries >= HAMMER_TRIES || !cfg.useHammer());
            if (outOfWeapons) {
                var x = cfg.extras();
                if (x.genieOnNoWeapon() && x.genieReady() && !genieDone) openGenieHammer(x, steps);
                giveUp("Sağlam silah kalmadı (takılı ve yedekler kırık)");
                return;
            }
            if (!swapped && cfg.useHammer()) {
                // The hammer repairs everything worn: once for both hands.
                pressHammer(cfg);
                repairs.incrementAndGet();
                hammerTries++;
            }
        });
    }

    /** Every weapon was looked at and none is usable: Rpr lets go until the user turns it on again. */
    private void giveUp(String why) {
        Log.warn("RepairSwapModule", why + ": Rpr kapatılıyor, sen tekrar açana kadar silahlara dokunulmaz");
        hammerTries = 0;
        genieDone = false;
        noBackupSinceMs = null;
        onOutOfWeapons.run();
    }

    /** What to do once every weapon was found broken (the app turns Rpr off). */
    public void setOnOutOfWeapons(Runnable r) {
        this.onOutOfWeapons = r != null ? r : () -> { };
    }

    /**
     * Knight Genie → Other → ticks "With the genie hammer ... repair weapons" (only when not ticked: a click on a
     * ticked box would untick it) → closes the window. Nothing is clicked inside the window when it does not look
     * open (its close button, learned when it was picked, is not where it was).
     */
    private void openGenieHammer(ProfileConfig.RepairExtras x, ActionSteps steps) {
        Log.info("RepairSwapModule", "Sağlam silah kalmadı: Genie hammer açılıyor");
        GameClick.left(input, x.genieButton().x(), x.genieButton().y(), pause);
        steps.pause(GENIE_OPEN_MS);
        CapturedFrame shown = gate.grab().get();
        CapturedFrame sample = genieWindowSample.get();
        if (shown != null && sample != null && SlotProbe.similarity(shown, x.genieClose().x(), x.genieClose().y(),
                sample) < GENIE_WINDOW_MATCH) {
            Log.warn("RepairSwapModule", "Genie penceresi açılmamış görünüyor; içine tıklanmadı");
            genieDone = true; // not again in this spell: the next broken spell tries anew
            return;
        }
        GameClick.left(input, x.genieOtherTab().x(), x.genieOtherTab().y(), pause);
        steps.pause(GENIE_STEP_MS);
        CapturedFrame other = gate.grab().get();
        Boolean ticked = other == null ? null : ticked(other, x.genieCheckbox());
        if (Boolean.TRUE.equals(ticked)) {
            Log.info("RepairSwapModule", "Genie hammer zaten açık");
        } else if (ticked == null) {
            Log.warn("RepairSwapModule", "Genie kutucuğu okunamadı; dokunulmadı");
        } else {
            GameClick.left(input, x.genieCheckbox().x(), x.genieCheckbox().y(), pause);
            steps.pause(GENIE_STEP_MS);
            CapturedFrame after = gate.grab().get();
            Log.info("RepairSwapModule", after != null && ticked(after, x.genieCheckbox())
                    ? "Genie hammer açıldı" : "Genie hammer kutucuğu tıklandı (doğrulanamadı)");
        }
        GameClick.left(input, x.genieClose().x(), x.genieClose().y(), pause);
        steps.pause(GENIE_STEP_MS);
        genieDone = true;
    }

    /** True when the checkbox at {@code p} shows the blue tick (16x16 box around it). */
    public static boolean ticked(CapturedFrame f, Point2D p) {
        int n = 0;
        int blue = 0;
        for (int y = p.y() - 8; y < p.y() + 8; y++) {
            for (int x = p.x() - 8; x < p.x() + 8; x++) {
                if (x < 0 || y < 0 || x >= f.width() || y >= f.height()) continue;
                n++;
                int r = f.red(x, y), g = f.green(x, y), b = f.blue(x, y);
                if (b >= 140 && g >= 110 && b > r + 40) blue++;
            }
        }
        return n > 0 && (double) blue / n >= GENIE_TICK_RATIO;
    }

    /**
     * Durability tracking (two-handed weapon): reads the worn weapon's tooltip; below the minimum (read twice) it
     * hovers the backups in turn and wears the first one at or above the minimum. With none left it waits
     * {@link #NO_BACKUP_RETRY_MS} (the Genie repairs meanwhile). The mouse is left on the worn weapon.
     */
    private Action durabilityCycle(RepairConfig cfg, ActionQueue queue, long now) {
        return new Action("repair-durability", PRIORITY, () -> {
            ActionSteps steps = new ActionSteps(pause, queue, PRIORITY);
            var x = cfg.extras();
            Point2D slot = cfg.weaponSlot();
            // A readable tooltip proves the inventory is open. The tooltip covers the inventory's anchor, so the
            // anchor is only looked at with the mouse off the inventory, when no tooltip could be read.
            DurabilityText.Durability d = readTooltip(cfg, slot, steps);
            if (d == null) {
                Point2D off = park.get();
                if (off != null && !onInventory(cfg, off)) input.moveMouse(off.x(), off.y());
                steps.pause(TOOLTIP_WAIT_MS);
                if (openIfAllowed(cfg, steps) == InventoryGate.Opened.FAILED) return;
                d = readTooltip(cfg, slot, steps);
                if (d == null) return;
            }
            lastDurability = d;
            if (d.current() >= x.durabilityMin()) {
                noBackupSinceMs = null;
                return;
            }
            DurabilityText.Durability again = readTooltip(cfg, slot, steps);
            if (again == null || again.current() >= x.durabilityMin()) return; // one misread
            Long since = noBackupSinceMs;
            if (since != null && now - since < NO_BACKUP_RETRY_MS) return;
            List<Point2D> items = cfg.swapItems();
            boolean allRead = true;
            for (int i = 0; i < items.size(); i++) {
                Point2D item = items.get(Math.floorMod(swapIndex.getAndIncrement(), items.size()));
                DurabilityText.Durability b = readTooltip(cfg, item, steps);
                if (b == null) allRead = false;
                // The backup's own tooltip was just read: the inventory is open (its anchor is under the tooltip).
                if (b == null || b.current() < x.durabilityMin()) continue;
                Log.info("RepairSwapModule", String.format(java.util.Locale.ROOT,
                        "Durability %d < %d: yedek (%d, %d) durability %d, sağ tık", again.current(),
                        x.durabilityMin(), item.x(), item.y(), b.current()));
                GameClick.right(input, item.x(), item.y(), pause);
                swaps.incrementAndGet();
                steps.pause(VERIFY_WAIT_MS);
                DurabilityText.Durability now2 = readTooltip(cfg, slot, steps);
                if (now2 != null) {
                    lastDurability = now2;
                    Log.info("RepairSwapModule", "Takılı silah durability " + now2.current() + " / " + now2.max());
                }
                noBackupSinceMs = null;
                return;
            }
            input.moveMouse(slot.x(), slot.y());
            if (allRead) {
                giveUp("Takılı silah ve tüm yedekler durability " + x.durabilityMin() + " altında");
                return;
            }
            // A backup's tooltip could not be read: not every weapon is known to be worn out, look again later.
            noBackupSinceMs = now;
            Log.info("RepairSwapModule", "Durability " + x.durabilityMin()
                    + " üstünde yedek bulunamadı (bazı yedekler okunamadı); 1 dk sonra tekrar bakılacak");
        });
    }

    /** Rests the mouse on {@code p}, waits for its tooltip and reads the durability line; null when unreadable. */
    private DurabilityText.Durability readTooltip(RepairConfig cfg, Point2D p, ActionSteps steps) {
        input.moveMouse(p.x(), p.y());
        steps.pause(TOOLTIP_WAIT_MS);
        CapturedFrame frame = gate.grab().get();
        if (frame == null) return null;
        // The tooltip follows the mouse: its lower right corner sits at the hovered point, pushed down by the top
        // of the screen. Read a box reaching up and left of the point.
        int x0 = Math.max(0, p.x() - TOOLTIP_LEFT);
        int y0 = Math.max(0, p.y() - TOOLTIP_UP);
        int x1 = Math.min(frame.width(), p.x() + TOOLTIP_MARGIN);
        int y1 = Math.min(frame.height(), p.y() + TOOLTIP_MARGIN);
        int w = (x1 - x0) & ~1;
        int h = (y1 - y0) & ~1;
        if (w < 40 || h < 40) return null;
        CapturedFrame crop = SlotProbe.cropCentered(frame, x0 + w / 2, y0 + h / 2, w, h);
        if (crop == null) return null;
        return DurabilityText.parse(tooltipOcr.apply(LogTextImage.forOcr(crop, TOOLTIP_TEXT_THRESHOLD)));
    }

    /** The picture of the Genie window's close button, learned when it was picked (null: not checked). */
    public void setGenieWindowSample(Supplier<CapturedFrame> sample) {
        this.genieWindowSample = sample != null ? sample : () -> null;
    }

    /** Text lines of a black-on-white image (tesseract), for the item tooltip. */
    public void setTooltipOcr(java.util.function.Function<CapturedFrame, List<String>> ocr) {
        this.tooltipOcr = ocr != null ? ocr : f -> List.of();
    }

    /** The worn weapon's last durability read (durability tracking), or null. */
    public DurabilityText.Durability lastDurability() {
        return lastDurability;
    }

    /** Right-click equips to the left hand (or both for a two-handed weapon); the right hand needs a drag. */
    private void equip(Hand h, Point2D backup) {
        if (h.drag()) GameClick.drag(input, backup.x(), backup.y(), h.slot().x(), h.slot().y(), pause);
        else GameClick.right(input, backup.x(), backup.y(), pause);
    }

    /** True when {@code p} lies in the box around the anchor, weapon slot and backups (plus a margin). */
    boolean onInventory(RepairConfig cfg, Point2D p) {
        Point2D anchor = inventoryAnchor.get();
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
        List<Point2D> pts = new java.util.ArrayList<>(cfg.swapItems());
        pts.add(cfg.weaponSlot());
        if (cfg.dual().on()) {
            pts.add(cfg.dual().rightSlot());
            pts.addAll(cfg.dual().rightItems());
        }
        if (anchor != null) pts.add(anchor);
        for (Point2D q : pts) {
            if (q == null) continue;
            minX = Math.min(minX, q.x());
            minY = Math.min(minY, q.y());
            maxX = Math.max(maxX, q.x());
            maxY = Math.max(maxY, q.y());
        }
        if (minX == Integer.MAX_VALUE) return false;
        int m = INVENTORY_AREA_MARGIN_PX;
        return p.x() >= minX - m && p.x() <= maxX + m && p.y() >= minY - m && p.y() <= maxY + m;
    }

    private volatile Supplier<Point2D> inventoryAnchor = () -> null;

    /** The inventory anchor point (screen), used to tell when the mouse is on the inventory window. */
    public void setInventoryAnchor(Supplier<Point2D> anchor) {
        this.inventoryAnchor = anchor != null ? anchor : () -> null;
    }

    static long gap(RepairConfig cfg) {
        return Math.max(cfg.cooldownMs(), MIN_ACTION_GAP_MS);
    }

    /** Failed opens in a row (0 once the inventory is seen open). */
    public int failedOpens() {
        return failedOpens.get();
    }

    /**
     * Moves the mouse off the inventory slots after a right-click on {@code clicked}: back to {@code before} if that
     * does not cover a probed slot, else to the park point, else just below-right of the clicked slot.
     */
    void moveOffSlots(RepairConfig cfg, Point2D before, Point2D clicked) {
        Point2D target = before != null && !coversSlot(cfg, before) ? before : park.get();
        if (target == null || coversSlot(cfg, target)) {
            target = new Point2D(clicked.x() + 4 * COVER_PX, clicked.y() + 4 * COVER_PX);
        }
        input.moveMouse(target.x(), target.y());
    }

    static boolean coversSlot(RepairConfig cfg, Point2D p) {
        if (near(p, cfg.weaponSlot())) return true;
        for (Point2D s : cfg.swapItems()) if (near(p, s)) return true;
        if (cfg.dual().on()) {
            if (near(p, cfg.dual().rightSlot())) return true;
            for (Point2D s : cfg.dual().rightItems()) if (near(p, s)) return true;
        }
        return false;
    }

    private static boolean near(Point2D p, Point2D slot) {
        return slot != null && Math.abs(p.x() - slot.x()) <= COVER_PX && Math.abs(p.y() - slot.y()) <= COVER_PX;
    }

    /**
     * Next backup (round robin) that does not look broken on {@code frame}; without a frame the next one in
     * order. Null when every backup is broken.
     */
    Point2D healthyBackup(RepairConfig cfg, CapturedFrame frame) {
        return healthyBackup(new Hand("Silah", cfg.weaponSlot(), cfg.swapItems(), false, swapIndex), cfg, frame);
    }

    private Point2D healthyBackup(Hand h, RepairConfig cfg, CapturedFrame frame) {
        List<Point2D> items = h.items();
        for (int i = 0; i < items.size(); i++) {
            Point2D p = items.get(Math.floorMod(h.next().getAndIncrement(), items.size()));
            if (frame == null || SlotProbe.redRatio(frame, p.x(), p.y(), cfg.probeSize()) < cfg.brokenThreshold()) {
                return p;
            }
        }
        return null;
    }

    /** Manual "item change": equips every listed item in order as one action. Returns false if nothing to do. */
    public boolean equipAll(ActionQueue queue) {
        RepairConfig cfg = config.get();
        List<Point2D> right = cfg == null || !cfg.dual().rightWatched() ? List.of() : cfg.dual().rightItems();
        if (cfg == null || (cfg.swapItems().isEmpty() && right.isEmpty())) return false;
        List<Point2D> items = cfg.swapItems();
        return queue.offer(new Action("repair-equip-all", PRIORITY, () -> {
            ActionSteps steps = new ActionSteps(pause, queue, PRIORITY);
            InventoryGate.Opened opened = openIfAllowed(cfg, steps);
            if (opened == InventoryGate.Opened.FAILED) return;
            try {
                Point2D before = pointer.get();
                if (Boolean.FALSE.equals(gate.openNow())) {
                    Log.info("RepairSwapModule", "Envanter kapalı göründü; item değiştirme atlandı");
                    return;
                }
                Point2D lastItem = null;
                for (Point2D p : items) {
                    GameClick.right(input, p.x(), p.y(), pause);
                    steps.pause(EQUIP_STEP_MS);
                    lastItem = p;
                }
                Point2D slot = cfg.dual().rightSlot();
                for (Point2D p : right) {
                    GameClick.drag(input, p.x(), p.y(), slot.x(), slot.y(), pause);
                    steps.pause(EQUIP_STEP_MS);
                    lastItem = p;
                }
                moveOffSlots(cfg, before, lastItem);
                swaps.addAndGet(items.size() + right.size());
            } finally {
                // While Rpr is on the inventory stays open; a manual change with Rpr off restores it.
                if (opened == InventoryGate.Opened.BY_US && !cfg.enabled()) closeInventory(steps);
            }
        }));
    }

    private InventoryGate.Opened openIfAllowed(RepairConfig cfg, ActionSteps steps) {
        if (cfg.toggleInventory()) return gate.ensureOpen(input, steps, pause, pointer.get());
        Boolean open = gate.openNow();
        return open == null || open ? InventoryGate.Opened.ALREADY : InventoryGate.Opened.FAILED;
    }

    private void closeInventory(ActionSteps steps) {
        gate.toggle(input, pause);
        steps.pause(150);
    }

    public int repairCount() {
        return repairs.get();
    }

    public int swapCount() {
        return swaps.get();
    }

    /** Always selects the hammer's bar first: the active bar may have been changed by another module. */
    private void pressHammer(RepairConfig cfg) {
        KeyCode bar = key(cfg.hammerBarKey(), KeyCode.F1);
        KeyCode slot = key(cfg.hammerSlotKey(), KeyCode.DIGIT_7);
        KeyCode main = mainBar.get();
        input.tap(bar);
        input.tap(slot);
        if (main != null && !bar.equals(main) && cfg.returnToMainBar()) input.tap(main);
    }

    static KeyCode key(String name, KeyCode fallback) {
        try {
            return KeyCode.valueOf(name);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
