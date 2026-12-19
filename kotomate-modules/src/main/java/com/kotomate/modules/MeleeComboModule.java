package com.kotomate.modules;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.action.ActionSteps;
import com.kotomate.core.config.ProfileConfig.AsasConfig;
import com.kotomate.core.config.ProfileConfig.FarmConfig;
import com.kotomate.core.config.ProfileConfig.MobTarget;
import com.kotomate.core.config.ProfileConfig.SkillSlot;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;

import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.logging.Log;
import com.kotomate.core.nav.Coord;

import java.util.BitSet;
import java.util.Optional;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Melee farm engine shared by the assassin ({@link AsasComboModule}), the warrior ({@link WarriorComboModule}) and
 * the archer ({@link ArcherComboModule}).
 * How a turn hits (R before the skill, how many R after it, R while nothing is ready, timed buffs) comes from a
 * {@link ComboStyle}; without one the assassin's turn is used. Assassin farm: every turn is one action: Z (optional), R, the first skill in priority order whose own cooldown is
 * over, R again (optional), then the skill wait. Skills used up wait for their cooldown while the next ready one is
 * pressed, so over time the turn always picks a skill that is ready. With no skill ready the turn is Z/R only. The
 * waits run inside the action, so the rhythm does not depend on the poll; a potion queued meanwhile still runs
 * during a wait. With "only selected mobs" on, Z is never part of an attack turn: Z is pressed on its own while no
 * wanted nameplate is seen, and the attack starts only once a frame taken after that Z shows a wanted mob, so a
 * wrong mob picked by Z is never hit. Exception (defence): when HP drops, an unlisted mob is attacking the
 * character; it is selected with Z and fought until its nameplate disappears or changes (see {@link #defend}).
 */
public class MeleeComboModule implements AutomationModule {
    /** A turn that never reported back (queue cleared, worker stopped) frees the module after this long. */
    static final long STUCK_MS = 8_000;
    /** After a Z, frames older than this may still show the previous target's nameplate. */
    static final long TARGET_SETTLE_MS = 400;
    /** An HP drop of at least this much (of the bar) counts as a hit; smaller changes are bar-reading noise. */
    static final double HIT_DROP = 0.02;
    /** Nameplates sharing less than this of their text pixels belong to different targets. */
    static final double SAME_PLATE = 0.5;
    /** Fewer text pixels than this: no target selected. */
    static final int MIN_PLATE_PIXELS = 15;
    /** A locked defence with no HP lost for this long ends even if the nameplate still looks the same. */
    static final long DEFENCE_MAX_IDLE_MS = 15_000;
    /** How often the position is read while nothing is wrong (it is read every tick while walking back). */
    static final long COORD_CHECK_MS = 500;
    /** Close enough to the farm centre to stop walking (game units). */
    static final int HOME_ARRIVE = 2;
    /** A walk back that takes longer than this is given up (stuck behind something). */
    static final long RETURN_TIMEOUT_MS = 60_000;
    /** Probe name prefix of a skill icon's similarity to its learned "ready" picture: asas.slot.DIGIT_1 ... */
    public static final String SLOT_PROBE = "asas.slot.";
    /** A pressed skill whose icon is still bright this long after the key went out was not taken: press again. */
    static final long RECHECK_MS = 700;
    /** A dark icon (cooling down) beyond its cooldown plus this is not trusted any more: the timer decides. */
    static final long READ_GRACE_MS = 2_000;
    /** One spam turn covers this much of the schedule, so potions and the next decision come in between. */
    static final long SPAM_TURN_MS = 300;
    /** At most this many skill / R presses in one spam turn (very short gaps). */
    static final int SPAM_MAX_KEYS = 60;
    /**
     * "Animasyon iptal": the attack icon is trusted as "ready again" only this long after its press (before that it
     * may simply not have darkened yet).
     */
    static final long CANCEL_ICON_MIN_MS = 250;
    /** "Animasyon iptal": an icon still dark this many cycle times after the press is not trusted any more. */
    static final int CANCEL_ICON_MAX_CYCLES = 3;
    /**
     * "Sıralı kombo": a pressed skill whose icon is still bright this long after the press was not taken by the
     * game; it is pressed once more.
     */
    static final long ORDER_RECHECK_MS = 300;
    /**
     * "Sıralı kombo": a skill's icon is trusted only after it was seen to darken after its presses: a read between
     * {@link #ICON_WATCH_FROM_MS} and {@link #ICON_WATCH_TO_MS} after a press under the ready threshold minus
     * {@link #ICON_DARK_DROP}, in at least half of the last {@link #ICON_TRUST_PRESSES}+ presses. Until then (and
     * when it never darkens: the learned picture matches the cooling icon too) the skill goes by its CD timer and
     * is never pressed twice.
     */
    static final long ICON_WATCH_FROM_MS = 300;
    static final long ICON_WATCH_TO_MS = 1_500;
    static final double ICON_DARK_DROP = 0.10;
    static final int ICON_TRUST_PRESSES = 3;
    /** "Sıralı kombo": Z at most this often (a target is kept between skills), and this short a pause after it. */
    static final long ORDER_Z_MIN_MS = 1_000;
    static final long ORDER_Z_GAP_MS = 80;
    /** A buff pressed because its icon was missing is not pressed again (nor its group) for this long. */
    static final long BUFF_RETRY_MS = 1_000;
    /**
     * A buff counts as gone only when its icon has been missing for this long without a break: buff icons blink (the
     * reading drops for a frame or two while the buff is still on), and pressing then only gives "Sprint failed".
     */
    static final long BUFF_GONE_MS = 1_000;
    /** Safety cap on the R presses of one MRX turn. */
    static final int MRX_MAX_R = 400;
    /** Without "Arada R spam" the MRX wait is slept in steps this long, so a lost target ends it quickly. */
    static final long MRX_WAIT_STEP_MS = 50;

    private final InputProvider input;
    private final Supplier<FarmConfig> farmSupplier;
    private final Supplier<AsasConfig> asasSupplier;
    private final int priority;
    private final String name;
    private final String tag;
    private final Supplier<ComboStyle> styleSupplier;
    private final Map<String, Long> buffLastAt = new HashMap<>();
    private final Map<String, Long> groupLastAt = new HashMap<>();
    /** When each detected buff's icon was first missing in the current unbroken run of missing readings. */
    private final Map<String, Long> buffMissingSince = new HashMap<>();
    /** Set by the hotkey / button: the next turn is the style's key sequence ("Yere Vur"). */
    private volatile boolean sequenceRequested;
    private Long sequenceAt;
    private Long spamZAt;
    private Long cancelAt;
    /** "Sıralı kombo": position of the next skill in the enabled list. */
    private int orderIdx;
    /** "Sıralı kombo": last pressed skill still to be checked for a dropped press, and when it was pressed. */
    private SkillSlot orderPressed;
    private long orderPressedAt;
    private boolean orderRetried;
    /** "Sıralı kombo" icon check per skill: {watched presses, presses after which the icon darkened}. */
    private final Map<String, int[]> iconWatch = new HashMap<>();
    /** Skills whose last press is being watched, and whether the icon has darkened since it. */
    private final Map<String, Boolean> iconDarkSincePress = new HashMap<>();
    private final java.util.Set<String> iconWarned = new java.util.HashSet<>();
    private final LongConsumer pause;
    private final Map<String, Long> skillLastAt = new HashMap<>();
    private final Map<String, Long> darkSince = new HashMap<>();
    /** Bar key (F1..) this module pressed last; null: unknown, press it on the next skill. */
    private volatile String lastBar;
    private volatile Supplier<String> activeBar;
    /** Bar page (F1..) last pressed by this module: the page whose icons are read; null: unknown. */
    private volatile String pageShown;
    /** False while "only selected mobs" is on and the frame shows no wanted nameplate (MRX R stops at once). */
    private volatile boolean targetOk = true;
    private volatile LongSupplier clock = System::currentTimeMillis;
    private volatile boolean busy;
    private long busySince;
    private Long lastSearchZ;
    private double hpRef = Double.NaN;
    private boolean dropSeen;
    private Long lastHitAt;
    private volatile Supplier<BitSet> plate;
    private boolean inDefence;
    private BitSet lock;
    private Long defenceZAt;
    private volatile Supplier<Optional<Coord>> coords;
    private volatile Walker walker;
    private boolean returning;
    private long returnStart;
    private Long lastCoordCheck;

    /**
     * @param name   module name (logs, status)
     * @param tag    action id prefix ("asas" gives asas-r, asas-z, asas-SKILL ...)
     * @param style  how a turn hits; null, or a supplier returning null: the assassin turn
     */
    public MeleeComboModule(String name, String tag, InputProvider input, Supplier<FarmConfig> farmSupplier,
                            Supplier<AsasConfig> asasSupplier, Supplier<ComboStyle> style, int priority,
                            LongConsumer pause) {
        if (input == null) throw new IllegalArgumentException("input must not be null");
        if (farmSupplier == null) throw new IllegalArgumentException("farmSupplier must not be null");
        if (asasSupplier == null) throw new IllegalArgumentException("asasSupplier must not be null");
        this.input = input;
        this.farmSupplier = farmSupplier;
        this.asasSupplier = asasSupplier;
        this.priority = priority;
        this.name = name;
        this.tag = tag;
        this.styleSupplier = style;
        this.pause = pause != null ? pause : RepairSwapModule::sleep;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public void evaluate(Snapshot snapshot, ActionQueue queue) {
        if (snapshot == null) throw new IllegalArgumentException("snapshot must not be null");
        if (queue == null) throw new IllegalArgumentException("queue must not be null");
        FarmConfig farm = farmSupplier.get();
        AsasConfig asas = asasSupplier.get();
        if (farm == null || asas == null || !farm.enabled() || !asas.active()) return;
        long now = snapshot.timestampMs();
        trackHits(snapshot, now);
        List<MobTarget> mobs = farm.mobs().stream().filter(MobTarget::enabled).toList();
        boolean gated = farm.requireTargetMatch() && !mobs.isEmpty();
        String seen = snapshot.lastTemplate();
        boolean matched = seen != null && mobs.stream().anyMatch(m -> seen.equals(m.templateName()));
        targetOk = !gated || matched;
        if (busy) {
            if (now - busySince < STUCK_MS) return;
            busy = false;
        }
        if (sequenceRequested) {
            sequenceRequested = false;
            if (sequenceTurn(asas, style(asas), now, queue)) return;
        }

        if (!gated) {
            endDefence();
            attackTurn(asas, snapshot, now, queue, asas.zBeforeSkill(), false);
            return;
        }
        if (matched) {
            endDefence();
            // The match may still be the previous target's nameplate: wait for a frame taken after the Z.
            if (lastSearchZ != null && now - lastSearchZ < TARGET_SETTLE_MS) return;
            // With the name check on, Z inside a turn would switch to an unchecked mob and R would hit it.
            attackTurn(asas, snapshot, now, queue, false, true);
            return;
        }
        boolean hitRecently = lastHitAt != null && now - lastHitAt < asas.defendMs();
        if (asas.defendWhenHit() && (inDefence || hitRecently) && defend(asas, snapshot, now, queue, hitRecently)) return;
        endDefence();
        if (leash(asas, now)) return;
        if (lastSearchZ != null && now - lastSearchZ < asas.searchZMs()) return;
        if (offer(tag + "-z", queue, steps -> input.tap(KeyCode.Z), now)) lastSearchZ = now;
    }

    /**
     * An unlisted mob is hitting the character. Z once (the nearest mob is the attacker), remember its nameplate,
     * then attack without Z for as long as the same nameplate is shown. The defence ends at once when the nameplate
     * goes away (the mob died) or changes. Without a nameplate reader it lasts until no HP was lost for
     * {@code defendMs}; with one, {@code defendMs} only ends a defence whose nameplate could not be read.
     */
    private boolean defend(AsasConfig asas, Snapshot snapshot, long now, ActionQueue queue, boolean hitRecently) {
        inDefence = true;
        Supplier<BitSet> plates = plate;
        BitSet cur = plates == null ? null : plates.get();
        if (cur == null) { // no nameplate reader (or no target region set): time based
            if (!hitRecently) {
                endDefence();
                return false;
            }
            attackTurn(asas, snapshot, now, queue, true, false);
            return true;
        }
        if (lock == null) {
            if (defenceZAt == null || now - defenceZAt >= Math.max(1_000, asas.searchZMs())) {
                if (!hitRecently) {
                    endDefence();
                    return false;
                }
                if (offer(tag + "-defend-z", queue, steps -> input.tap(KeyCode.Z), now)) defenceZAt = now;
                return true;
            }
            if (now - defenceZAt < TARGET_SETTLE_MS) return true;
            if (cur.cardinality() < MIN_PLATE_PIXELS) return true; // nothing selected yet: Z again later
            lock = cur;
        } else {
            if (cur.cardinality() < MIN_PLATE_PIXELS || similarity(lock, cur) < SAME_PLATE) {
                // The attacker died or another mob got selected: back to looking for the listed mobs right away.
                endDefence();
                lastHitAt = null;
                return false;
            }
            if (!hitRecently && (lastHitAt == null || now - lastHitAt >= DEFENCE_MAX_IDLE_MS)) {
                endDefence();
                lastHitAt = null;
                return false;
            }
        }
        attackTurn(asas, snapshot, now, queue, false, false);
        return true;
    }

    /**
     * Keeps the character near the farm centre: with no fight going on, a character farther than the leash radius
     * from the centre walks back (click-to-move) until it is within {@link #HOME_ARRIVE}. Returns true while walking,
     * so no Z is pressed on the way (a listed mob or an attacker met on the way is still fought first).
     */
    private boolean leash(AsasConfig asas, long now) {
        Point2D c = asas.center();
        Supplier<Optional<Coord>> read = coords;
        Walker w = walker;
        if (c == null || read == null || w == null) {
            returning = false;
            return false;
        }
        if (!returning && lastCoordCheck != null && now - lastCoordCheck < COORD_CHECK_MS) return false;
        lastCoordCheck = now;
        Optional<Coord> cur = read.get();
        if (cur.isEmpty()) return returning;
        Coord home = new Coord(c.x(), c.y());
        double d = cur.get().distance(home);
        if (!returning && d > asas.leashRadius()) {
            returning = true;
            returnStart = now;
            Log.info(name, "Merkezden uzaklaşıldı (" + Math.round(d) + "), geri dönülüyor");
        }
        if (!returning) return false;
        if (d <= HOME_ARRIVE || now - returnStart > RETURN_TIMEOUT_MS) {
            if (d > HOME_ARRIVE) Log.warn(name, "Merkeze dönülemedi, farma devam");
            w.stop();
            returning = false;
            return false;
        }
        w.walkTo(cur.get(), home);
        return true;
    }

    /** Where the character is (coordinate text) and how it walks; both needed for the farm centre leash. */
    public void setHome(Supplier<Optional<Coord>> coords, Walker walker) {
        this.coords = coords;
        this.walker = walker;
    }

    /** True while walking back to the farm centre. */
    public boolean returning() {
        return returning;
    }

    private void endDefence() {
        inDefence = false;
        lock = null;
        defenceZAt = null;
    }

    /** Share of the text pixels the two nameplates have in common (intersection over union). */
    static double similarity(BitSet a, BitSet b) {
        BitSet and = (BitSet) a.clone();
        and.and(b);
        BitSet or = (BitSet) a.clone();
        or.or(b);
        int union = or.cardinality();
        return union == 0 ? 1.0 : (double) and.cardinality() / union;
    }

    /**
     * Where the current target's nameplate text is: one bit per pixel of the target region that looks like name
     * text (empty when no target is selected), or null when it cannot be read (no target region set). Set by the
     * app; without it the defence is time based.
     */
    public void setTargetPlate(Supplier<BitSet> plate) {
        this.plate = plate;
    }

    /**
     * One attack turn: a buff that is due, else (Z,) (R,) the first ready skill, R x n, skill wait; with no skill
     * ready (Z,) R (or nothing when the style does not hit while idle).
     */
    private void attackTurn(AsasConfig asas, Snapshot snapshot, long now, ActionQueue queue, boolean z,
                            boolean gate) {
        ComboStyle st = style(asas);
        if (st.sequenceEveryMs() > 0) {
            if (sequenceAt == null) sequenceAt = now; // the period counts from the first attack
            else if (now - sequenceAt >= st.sequenceEveryMs() && sequenceTurn(asas, st, now, queue)) return;
        }
        if (buffTurn(asas, st, snapshot, now, queue)) return;
        if (st.archer() != null) {
            archerTurn(asas, st, st.archer(), snapshot, now, queue, z, gate);
            return;
        }
        if (st.ordered() != null) {
            orderedTurn(asas, st.ordered(), snapshot, now, queue, z);
            return;
        }
        if (st.cancel() != null) {
            cancelTurn(asas, st.cancel(), snapshot, now, queue, z);
            return;
        }
        if (st.spam() != null) {
            spamTurn(asas, st.spam(), now, queue, z);
            return;
        }
        if (st.mrx() != null) {
            mrxTurn(asas, st, st.mrx(), snapshot, now, queue, z, gate);
            return;
        }
        SkillSlot skill = nextReady(asas, st, snapshot, now);
        long gap = asas.keyGapMs();
        if (skill == null) {
            if (!st.rWhenIdle()) return;
            offer(tag + "-r", queue, steps -> {
                if (z) {
                    input.tap(KeyCode.Z);
                    steps.pause(gap);
                }
                input.tap(KeyCode.R);
                steps.pause(gap);
            }, now);
            return;
        }
        boolean rBefore = st.rBeforeSkill();
        int rAfter = st.rAfterSkill();
        long rGap = st.rGapMs();
        long wait = asas.skillWaitMs();
        KeyCode slot = KeyCode.valueOf(skill.slotKey());
        boolean barOnChange = asas.barKeyOnChange();
        boolean queued = offer(tag + "-" + skill.name(), queue, steps -> {
            if (z) {
                input.tap(KeyCode.Z);
                steps.pause(gap);
            }
            if (rBefore) {
                input.tap(KeyCode.R);
                steps.pause(gap);
            }
            selectBar(skill, barOnChange);
            ActionSteps.abortIfInterrupted();
            input.tap(slot);
            for (int i = 0; i < rAfter; i++) {
                steps.pause(rGap);
                input.tap(KeyCode.R);
            }
            steps.pause(wait);
        }, now);
        // The cooldown starts only when the turn was really queued, so a full queue does not eat the skill; it is
        // counted from when the skill key goes out (after Z and R), so the skill is never pressed a little early.
        if (queued) skillLastAt.put(id(skill), now + (z ? gap : 0) + (rBefore ? gap : 0));
    }

    /**
     * MRX rhythm: (Z,) R, then the first ready skill's page key (only on change) and skill key, {@code gapMs} apart
     * so they never go at the same instant; then the wait until {@code attackMs} after the skill press, the only
     * delay that matters (too short and the next skill is skipped). With "Arada R spam" R is pressed every
     * {@code rMs} meanwhile. With no skill ready: (Z,) R and the same wait. With {@code gate} (name check on) the
     * wait and the R presses end as soon as a frame no longer shows a wanted nameplate.
     */
    private void mrxTurn(AsasConfig asas, ComboStyle st, ComboStyle.Mrx m, Snapshot snapshot, long now,
                         ActionQueue queue, boolean z, boolean gate) {
        SkillSlot skill = nextReady(asas, st, snapshot, now);
        long g = m.gapMs();
        boolean barOnChange = asas.barKeyOnChange();
        LongSupplier clk = clock;
        boolean queued = offer(tag + (skill == null ? "-r" : "-" + skill.name()), queue, steps -> {
            if (z) {
                input.tap(KeyCode.Z);
                steps.pause(g);
            }
            input.tap(KeyCode.R);
            if (skill != null) {
                steps.pause(g);
                selectBar(skill, barOnChange);
                ActionSteps.abortIfInterrupted();
                input.tap(KeyCode.valueOf(skill.slotKey()));
            }
            long from = clk.getAsLong();
            for (int i = 0; i < MRX_MAX_R; i++) {
                long left = m.attackMs() - (clk.getAsLong() - from);
                if (left <= 0 || (gate && !targetOk)) break;
                if (m.rSpam()) {
                    steps.pause(Math.min(m.rMs(), left));
                    if (clk.getAsLong() - from >= m.attackMs() || (gate && !targetOk)) break;
                    input.tap(KeyCode.R);
                } else {
                    steps.pause(Math.min(MRX_WAIT_STEP_MS, left));
                }
            }
        }, now);
        if (queued && skill != null) skillLastAt.put(id(skill), now + (z ? g : 0) + g);
    }

    /**
     * Archer turn: (Z,) the first ready skill's page key (only on change) and skill key, {@code gapMs} apart; with
     * the cancel on, {@code wsDelayMs} after the skill press W is held {@code holdMs}, then {@code wsGapMs} later S
     * is held the same time, so the character ends where it stood and the cast animation is cut. Then the wait until
     * {@code attackMs} after the skill press (ended early with {@code gate} when the wanted nameplate is gone). With
     * no skill ready nothing is pressed.
     */
    private void archerTurn(AsasConfig asas, ComboStyle st, ComboStyle.Archer a, Snapshot snapshot, long now,
                            ActionQueue queue, boolean z, boolean gate) {
        SkillSlot skill = nextReady(asas, st, snapshot, now);
        if (skill == null) return;
        long g = a.gapMs();
        boolean barOnChange = asas.barKeyOnChange();
        LongSupplier clk = clock;
        KeyCode slot = KeyCode.valueOf(skill.slotKey());
        boolean queued = offer(tag + "-" + skill.name(), queue, steps -> {
            if (z) {
                input.tap(KeyCode.Z);
                steps.pause(g);
            }
            selectBar(skill, barOnChange);
            ActionSteps.abortIfInterrupted();
            input.tap(slot);
            long from = clk.getAsLong();
            if (a.cancel()) {
                steps.pause(a.wsDelayMs());
                hold(KeyCode.W, a.holdMs(), steps);
                steps.pause(a.wsGapMs());
                hold(KeyCode.S, a.holdMs(), steps);
            }
            for (int i = 0; i < MRX_MAX_R; i++) {
                long left = a.attackMs() - (clk.getAsLong() - from);
                if (left <= 0 || (gate && !targetOk)) break;
                steps.pause(Math.min(MRX_WAIT_STEP_MS, left));
            }
        }, now);
        if (queued) skillLastAt.put(id(skill), now + (z ? g : 0));
    }

    /** Holds {@code key} down for {@code ms}; released even when the turn is aborted meanwhile (F11 / F12). */
    private void hold(KeyCode key, long ms, ActionSteps steps) {
        input.pressKey(key);
        try {
            steps.pause(ms);
        } finally {
            input.releaseKey(key);
        }
    }

    /** Time source of the MRX interval (tests use a clock moved by the pauses). */
    public void setClock(LongSupplier clock) {
        this.clock = clock != null ? clock : System::currentTimeMillis;
    }

    /**
     * "Tek skill spam": over {@link #SPAM_TURN_MS} the attack skill goes every {@code skillMs} and R every
     * {@code rMs} (skill first when both fall on the same moment), Z first when on and due. The bar is checked
     * before every skill press, since a potion run during a wait may have switched it.
     */
    private void spamTurn(AsasConfig asas, ComboStyle.Spam sp, long now, ActionQueue queue, boolean z) {
        boolean zNow = z && (spamZAt == null || now - spamZAt >= sp.zMs());
        List<long[]> keys = new java.util.ArrayList<>(); // {time, 0 = skill / 1 = R}
        for (long t = 0; t < SPAM_TURN_MS; t += sp.skillMs()) keys.add(new long[]{t, 0});
        for (long t = sp.rMs(); t < SPAM_TURN_MS; t += sp.rMs()) keys.add(new long[]{t, 1});
        keys.sort((a, b) -> a[0] != b[0] ? Long.compare(a[0], b[0]) : Long.compare(a[1], b[1]));
        List<long[]> plan = keys.subList(0, Math.min(SPAM_MAX_KEYS, keys.size()));
        long tail = plan.size() < keys.size() ? keys.get(plan.size())[0] : SPAM_TURN_MS;
        SkillSlot attack = sp.attack();
        KeyCode slot = KeyCode.valueOf(attack.slotKey());
        boolean barOnChange = asas.barKeyOnChange();
        long gap = asas.keyGapMs();
        boolean queued = offer(tag + "-spam", queue, steps -> {
            if (zNow) {
                input.tap(KeyCode.Z);
                steps.pause(gap);
            }
            selectBar(attack, barOnChange);
            for (int i = 0; i < plan.size(); i++) {
                long[] k = plan.get(i);
                if (k[1] == 0) {
                    if (i > 0) selectBar(attack, true);
                    ActionSteps.abortIfInterrupted();
                    input.tap(slot);
                } else {
                    input.tap(KeyCode.R);
                }
                long next = i + 1 < plan.size() ? plan.get(i + 1)[0] : tail;
                steps.pause(next - k[0]);
            }
        }, now);
        if (queued && zNow) spamZAt = now;
    }

    /**
     * "Animasyon iptal": when the attack skill is ready again, one turn presses (Z,) the skill, waits
     * {@code skillToRMs}, then presses R {@code rCount} times {@code rGapMs} apart. Ready again: its icon is bright
     * (skill bar icons read, attack slot on the read bar), at least {@link #CANCEL_ICON_MIN_MS} after the press and
     * at most {@link #CANCEL_ICON_MAX_CYCLES} cycle times; otherwise {@code cycleMs} after the press. Meanwhile R
     * alone when {@code rWhileWaiting}.
     */
    private void cancelTurn(AsasConfig asas, ComboStyle.Cancel c, Snapshot snapshot, long now, ActionQueue queue,
                            boolean z) {
        SkillSlot attack = c.attack();
        if (cancelAt != null && !cancelReady(asas, c, snapshot, now - cancelAt)) {
            if (c.rWhileWaiting()) {
                long rGap = Math.max(20, c.rGapMs());
                offer(tag + "-r", queue, steps -> {
                    input.tap(KeyCode.R);
                    steps.pause(rGap);
                }, now);
            }
            return;
        }
        boolean zNow = z && (spamZAt == null || now - spamZAt >= c.zMs());
        long gap = asas.keyGapMs();
        KeyCode slot = KeyCode.valueOf(attack.slotKey());
        boolean barOnChange = asas.barKeyOnChange();
        boolean queued = offer(tag + "-cancel", queue, steps -> {
            if (zNow) {
                input.tap(KeyCode.Z);
                steps.pause(gap);
            }
            selectBar(attack, barOnChange);
            ActionSteps.abortIfInterrupted();
            input.tap(slot);
            steps.pause(c.skillToRMs());
            for (int i = 0; i < c.rCount(); i++) {
                if (i > 0) steps.pause(c.rGapMs());
                input.tap(KeyCode.R);
            }
        }, now);
        if (queued) {
            cancelAt = now + (zNow ? gap : 0);
            if (zNow) spamZAt = now;
        }
    }

    /**
     * "Sıralı kombo": the next skill of the enabled list is pressed when ready (see {@link #orderReady}), then the
     * list moves on to the one after it (wrapping). Not ready: R alone every {@code rMs} when {@code rWhileWaiting},
     * or with {@code skipNotReady} the next ready skill in order. A skill whose icon is still bright
     * {@link #ORDER_RECHECK_MS} after its press is pressed once more (the game dropped the key).
     */
    private void orderedTurn(AsasConfig asas, ComboStyle.Ordered o, Snapshot snapshot, long now, ActionQueue queue,
                             boolean z) {
        List<SkillSlot> list = o.skills().stream().filter(SkillSlot::enabled).toList();
        if (list.isEmpty()) return;
        watchIcons(asas, list, snapshot, now);
        if (orderPressed != null && now - orderPressedAt >= ORDER_RECHECK_MS) {
            SkillSlot p = orderPressed;
            orderPressed = null;
            java.util.OptionalDouble icon = icon(asas, p, snapshot);
            if (!orderRetried && iconTrusted(p) && icon.isPresent() && icon.getAsDouble() >= asas.readyThreshold()) {
                Log.info(name, p.name() + " basılmadı (ikon parlak), tekrar basılıyor");
                if (pressOrdered(asas, o, p, now, queue, z)) orderRetried = true;
                return;
            }
        }
        if (orderIdx >= list.size()) orderIdx = 0;
        int pick = -1;
        for (int k = 0; k < list.size(); k++) {
            int j = (orderIdx + k) % list.size();
            if (orderReady(asas, list.get(j), snapshot, now)) {
                pick = j;
                break;
            }
            if (!o.skipNotReady()) break;
        }
        if (pick < 0) {
            if (o.rWhileWaiting()) {
                long rMs = o.rMs();
                offer(tag + "-r", queue, steps -> {
                    input.tap(KeyCode.R);
                    steps.pause(rMs);
                }, now);
            }
            return;
        }
        if (pressOrdered(asas, o, list.get(pick), now, queue, z)) {
            orderIdx = (pick + 1) % list.size();
            orderRetried = false;
        }
    }

    /** (Z,) the skill (bar key when needed), {@code skillToRMs}, R x {@code rCount}; notes the press time. */
    private boolean pressOrdered(AsasConfig asas, ComboStyle.Ordered o, SkillSlot s, long now, ActionQueue queue,
                                 boolean z) {
        boolean zNow = z && (spamZAt == null || now - spamZAt >= Math.max(o.zMs(), ORDER_Z_MIN_MS));
        long gap = Math.min(asas.keyGapMs(), ORDER_Z_GAP_MS);
        KeyCode slot = KeyCode.valueOf(s.slotKey());
        boolean barOnChange = asas.barKeyOnChange();
        boolean queued = offer(tag + "-" + s.name(), queue, steps -> {
            if (zNow) {
                input.tap(KeyCode.Z);
                steps.pause(gap);
            }
            selectBar(s, barOnChange);
            ActionSteps.abortIfInterrupted();
            input.tap(slot);
            if (o.rCount() > 0) steps.pause(o.skillToRMs());
            for (int i = 0; i < o.rCount(); i++) {
                if (i > 0) steps.pause(o.rGapMs());
                input.tap(KeyCode.R);
            }
        }, now);
        if (queued) {
            long at = now + (zNow ? gap : 0);
            skillLastAt.put(id(s), at);
            if (readable(asas, s)) {
                Boolean dark = iconDarkSincePress.put(id(s), false);
                if (dark != null) {
                    int[] c = iconWatch.computeIfAbsent(id(s), k -> new int[2]);
                    c[0]++;
                    if (dark) c[1]++;
                    if (c[0] > 20) {
                        c[0] /= 2;
                        c[1] /= 2;
                    }
                    if (c[0] >= ICON_TRUST_PRESSES && !iconTrusted(s) && iconWarned.add(id(s))) {
                        Log.warn(name, s.name() + ": ikon basıştan sonra kararmıyor (ikon ayrımı zayıf) — CD "
                                + "süresiyle basılıyor; skill ikonlarını yeniden öğret");
                    }
                }
            }
            orderPressed = s;
            orderPressedAt = at;
            if (zNow) spamZAt = now;
        }
        return queued;
    }

    /** Notes, for each skill watched since its press, whether its icon has darkened (see {@link #ICON_WATCH_FROM_MS}). */
    private void watchIcons(AsasConfig asas, List<SkillSlot> list, Snapshot snapshot, long now) {
        for (SkillSlot s : list) {
            String id = id(s);
            Long last = skillLastAt.get(id);
            if (last == null || !iconDarkSincePress.containsKey(id)) continue;
            long since = now - last;
            if (since < ICON_WATCH_FROM_MS || since > ICON_WATCH_TO_MS) continue;
            java.util.OptionalDouble icon = icon(asas, s, snapshot);
            if (icon.isPresent() && icon.getAsDouble() < asas.readyThreshold() - ICON_DARK_DROP) {
                iconDarkSincePress.put(id, true);
            }
        }
    }

    /** The icon of {@code s} has been seen to darken after most of its recent presses. */
    private boolean iconTrusted(SkillSlot s) {
        int[] c = iconWatch.get(id(s));
        return c != null && c[0] >= ICON_TRUST_PRESSES && c[1] * 2 >= c[0];
    }

    /**
     * Ready by its icon when it is on the read bar and the icon is trusted (see {@link #readReady},
     * {@link #ICON_WATCH_FROM_MS}), else by its own cooldown timer.
     */
    private boolean orderReady(AsasConfig asas, SkillSlot s, Snapshot snapshot, long now) {
        boolean timer = timerReady(s, now);
        java.util.OptionalDouble icon = iconTrusted(s) ? icon(asas, s, snapshot) : java.util.OptionalDouble.empty();
        if (icon.isEmpty()) {
            darkSince.remove(id(s));
            return timer;
        }
        return readReady(s, icon.getAsDouble() >= asas.readyThreshold(), timer, now);
    }

    private static java.util.OptionalDouble icon(AsasConfig asas, SkillSlot s, Snapshot snapshot) {
        return readable(asas, s) && snapshot != null ? snapshot.bar(SLOT_PROBE + s.slotKey())
                : java.util.OptionalDouble.empty();
    }

    private boolean cancelReady(AsasConfig asas, ComboStyle.Cancel c, Snapshot snapshot, long since) {
        java.util.OptionalDouble icon = readable(asas, c.attack())
                ? snapshot.bar(SLOT_PROBE + c.attack().slotKey()) : java.util.OptionalDouble.empty();
        if (icon.isEmpty()) return since >= c.cycleMs();
        if (since >= c.cycleMs() * CANCEL_ICON_MAX_CYCLES) return true;
        return since >= CANCEL_ICON_MIN_MS && icon.getAsDouble() >= asas.readyThreshold();
    }

    /**
     * The style's key sequence ("Yere Vur"): every enabled entry in order, each followed by the sequence gap. The
     * next attack turn selects its own bar again. Returns true when the sequence was queued.
     */
    private boolean sequenceTurn(AsasConfig asas, ComboStyle st, long now, ActionQueue queue) {
        List<SkillSlot> seq = st.sequence().stream().filter(SkillSlot::enabled).toList();
        if (seq.isEmpty()) return false;
        long gap = st.sequenceGapMs();
        boolean queued = offer(tag + "-yere-vur", queue, steps -> {
            for (SkillSlot e : seq) {
                selectBar(e, true);
                ActionSteps.abortIfInterrupted();
                input.tap(KeyCode.valueOf(e.slotKey()));
                steps.pause(gap);
            }
        }, now);
        if (queued) {
            sequenceAt = now;
            Log.info(name, "Yere Vur dizisi (" + seq.size() + " tuş)");
        }
        return queued;
    }

    /** Runs the style's key sequence ("Yere Vur") on the next turn (hotkey / button; any thread). */
    public void requestSequence() {
        sequenceRequested = true;
    }

    /**
     * Select the skill's bar unless it is the one showing (option off: every turn, a pot may have left another bar
     * active).
     */
    private void selectBar(SkillSlot skill, boolean barOnChange) {
        String barKey = skill.barKey();
        if (!barOnChange || !barKey.equals(shownBar())) {
            input.tap(KeyCode.valueOf(barKey));
            lastBar = barKey;
            pageShown = barKey;
        }
    }

    /**
     * Presses one buff that is due, as a turn of its own; returns true when one was due (queued or not), so the turn
     * ends there. A buff whose icon is read (style's buff probe) is due when its icon has been missing from the buff
     * area for {@link #BUFF_GONE_MS} without a break, at most every {@link #BUFF_RETRY_MS}; while one buff of its group is showing (or one of the group was just
     * pressed) none of the group is pressed. Other buffs are due when their re-cast interval (their
     * {@code cooldownMs}) is over, less the style's lead time.
     */
    private boolean buffTurn(AsasConfig asas, ComboStyle st, Snapshot snapshot, long now, ActionQueue queue) {
        List<SkillSlot> buffs = st.buffs();
        java.util.Set<String> shownGroups = new java.util.HashSet<>();
        double[] icon = new double[buffs.size()];
        for (int i = 0; i < buffs.size(); i++) {
            java.util.OptionalDouble v = st.buffProbe() == null || !buffs.get(i).enabled()
                    ? java.util.OptionalDouble.empty() : snapshot.bar(st.buffProbe() + i);
            icon[i] = v.isPresent() ? v.getAsDouble() : Double.NaN;
            String key = id(buffs.get(i));
            if (Double.isNaN(icon[i]) || icon[i] >= st.buffThreshold()) buffMissingSince.remove(key);
            else buffMissingSince.putIfAbsent(key, now);
            String g = st.buffGroup(i);
            if (!g.isEmpty() && v.isPresent() && icon[i] >= st.buffThreshold()) shownGroups.add(g);
        }
        for (int i = 0; i < buffs.size(); i++) {
            SkillSlot b = buffs.get(i);
            if (!b.enabled()) continue;
            Long last = buffLastAt.get(id(b));
            String group = st.buffGroup(i);
            if (!Double.isNaN(icon[i])) {
                if (icon[i] >= st.buffThreshold()) continue; // showing
                Long since = buffMissingSince.get(id(b));
                if (since != null && now - since < BUFF_GONE_MS) continue; // may only be blinking
                if (last != null && now - last < BUFF_RETRY_MS) continue;
                if (!group.isEmpty()) {
                    if (shownGroups.contains(group)) continue;
                    Long g = groupLastAt.get(group);
                    if (g != null && now - g < BUFF_RETRY_MS) continue;
                }
            } else if (last != null && now - last < Math.max(0, b.cooldownMs() - st.buffLeadMs())) {
                continue;
            }
            KeyCode slot = KeyCode.valueOf(b.slotKey());
            boolean barOnChange = asas.barKeyOnChange();
            long wait = asas.skillWaitMs();
            if (offer(tag + "-buff-" + b.name(), queue, steps -> {
                selectBar(b, barOnChange);
                ActionSteps.abortIfInterrupted();
                input.tap(slot);
                steps.pause(wait);
            }, now)) {
                buffLastAt.put(id(b), now);
                if (!group.isEmpty()) groupLastAt.put(group, now);
            }
            return true;
        }
        return false;
    }

    private ComboStyle style(AsasConfig asas) {
        Supplier<ComboStyle> s = styleSupplier;
        ComboStyle st = s == null ? null : s.get();
        return st != null ? st : ComboStyle.assassin(asas);
    }

    /**
     * Notes an HP drop (a mob hitting the character); a rise (potion, regeneration) moves the reference up. A drop
     * counts only when two readings in a row show it, and an empty reading (bar not found, e.g. right after start or
     * behind a window) is ignored, so one bad frame does not start a fight.
     */
    private void trackHits(Snapshot snapshot, long now) {
        java.util.OptionalDouble hp = snapshot.bar("hp");
        if (hp.isEmpty()) return;
        double v = hp.getAsDouble();
        if (v <= 0.01) return;
        if (Double.isNaN(hpRef) || v > hpRef) {
            hpRef = v;
            dropSeen = false;
        } else if (hpRef - v >= HIT_DROP) {
            if (dropSeen) {
                lastHitAt = now;
                hpRef = v;
                dropSeen = false;
            } else {
                dropSeen = true;
            }
        } else {
            dropSeen = false;
        }
    }

    /** True while fighting back against an unlisted attacker. */
    public boolean defending() {
        return inDefence;
    }

    /**
     * First enabled skill in list order that is ready, or null. A skill on the read bar (icons learned, option on)
     * is ready when its icon is bright: also right after a press the game did not take (icon still bright after
     * {@link #RECHECK_MS}), and not while it is dark even if the timer says so, unless it stays dark past its
     * cooldown plus {@link #READ_GRACE_MS} (another bar is probably showing). Other skills use the timer.
     */
    SkillSlot nextReady(AsasConfig asas, ComboStyle st, Snapshot snapshot, long now) {
        SkillSlot pick = null;
        boolean anyRead = false;
        boolean anyReadReady = false;
        boolean anyTimerReady = false;
        for (SkillSlot s : asas.skills()) {
            if (!s.enabled()) continue;
            boolean timer = timerReady(s, now);
            boolean ready = timer;
            java.util.OptionalDouble icon;
            if (st.perPageIcons()) {
                icon = readableOnPage(asas, s) ? snapshot.bar(pageProbe(s)) : java.util.OptionalDouble.empty();
            } else {
                icon = readable(asas, s) ? snapshot.bar(SLOT_PROBE + s.slotKey()) : java.util.OptionalDouble.empty();
            }
            if (icon.isPresent()) {
                ready = readReady(s, icon.getAsDouble() >= asas.readyThreshold(), timer, now);
                anyRead = true;
                anyReadReady |= ready;
                anyTimerReady |= timer;
            } else {
                darkSince.remove(id(s));
            }
            if (ready && pick == null) pick = s;
        }
        // Every read icon is dark though some timers are over: the read bar is probably not the one showing, so
        // the next skill turn presses its bar key again.
        if (anyRead && !anyReadReady && anyTimerReady) lastBar = null;
        return pick;
    }

    private boolean timerReady(SkillSlot s, long now) {
        Long last = skillLastAt.get(id(s));
        return last == null || now - last >= s.cooldownMs();
    }

    private boolean readReady(SkillSlot s, boolean bright, boolean timer, long now) {
        String id = id(s);
        Long last = skillLastAt.get(id);
        if (last != null && now - last < RECHECK_MS) return false; // the icon may not have darkened yet
        if (bright) {
            darkSince.remove(id);
            return true;
        }
        long since = darkSince.computeIfAbsent(id, k -> now);
        return now - since >= s.cooldownMs() + READ_GRACE_MS && timer;
    }

    /** Probe of a skill's icon learned for its own page: asas.slot.F1.DIGIT_3 ... */
    public static String pageProbe(SkillSlot s) {
        return SLOT_PROBE + s.barKey() + "." + s.slotKey();
    }

    /** Per-page reading: only the page showing now is on screen; skills on other pages use their timers. */
    private boolean readableOnPage(AsasConfig asas, SkillSlot s) {
        return asas.readCooldown() && asas.barCalibrated() && s.barKey().equals(visiblePage());
    }

    /** The page showing: the last bar key pressed by anything when known, else by this module; null: unknown. */
    private String visiblePage() {
        Supplier<String> a = activeBar;
        String v = a == null ? null : a.get();
        return v != null ? v : pageShown;
    }

    private static boolean readable(AsasConfig asas, SkillSlot s) {
        return asas.readCooldown() && asas.barCalibrated() && s.barKey().equals(asas.readBar());
    }

    /** The bar showing in the game: what the app saw pressed last (any module), else what this module pressed. */
    private String shownBar() {
        Supplier<String> a = activeBar;
        if (a != null) {
            String v = a.get();
            if (lastBar == null) return null; // forced re-press
            return v;
        }
        return lastBar;
    }

    /**
     * Tells the module which bar key (F1..) was pressed last by anything (a potion also switches the bar), so
     * "press the bar key only on change" stays right while other modules use other bars.
     */
    public void setActiveBar(Supplier<String> activeBar) {
        this.activeBar = activeBar;
    }

    private interface Turn {
        void run(ActionSteps steps);
    }

    private boolean offer(String id, ActionQueue queue, Turn turn, long now) {
        busy = true;
        busySince = now;
        ActionSteps steps = new ActionSteps(pause, queue, priority);
        boolean queued = queue.offer(new Action(id, priority, () -> {
            try {
                turn.run(steps);
            } finally {
                busy = false;
            }
        }));
        if (!queued) busy = false;
        return queued;
    }

    private static String id(SkillSlot s) {
        return s.name() + "|" + s.barKey() + "|" + s.slotKey();
    }
}
