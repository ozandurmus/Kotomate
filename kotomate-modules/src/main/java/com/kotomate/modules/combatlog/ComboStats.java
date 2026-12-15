package com.kotomate.modules.combatlog;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Combo measurement from combat log events: a rolling window (live numbers) and totals since {@link #reset}.
 *
 * <p>Attribution: the first damage line at most {@code attributeMs} after a "Using X" line is that skill's hit;
 * any other damage line is a plain hit (R). A skill hit is a "sekme" (the skill did not land, only a weak hit
 * went out) when it is below {@code sekmePercent}% of the median skill hit in the window, or below
 * {@code sekmeFloor}; both only once the median rests on at least {@code minSamples} hits. A "Skill failed" line
 * counts as a sekme too. Thread safe.
 */
public final class ComboStats {
    /**
     * @param windowMs     rolling window of the live numbers
     * @param sekmePercent a skill hit below this share (%) of the median skill hit is a sekme
     * @param sekmeFloor   a skill hit below this damage is a sekme (once a median exists)
     * @param attributeMs  a damage line this soon after a skill line is the skill's hit
     * @param minSamples   skill hits needed before the median is trusted
     */
    public record Settings(long windowMs, double sekmePercent, int sekmeFloor, long attributeMs, int minSamples) {
        public static final Settings DEFAULT = new Settings(30_000, 15, 100, 600, 5);

        public Settings {
            windowMs = Math.max(1_000, windowMs);
            sekmePercent = Math.max(0, sekmePercent);
            sekmeFloor = Math.max(0, sekmeFloor);
            attributeMs = Math.max(0, attributeMs);
            minSamples = Math.max(1, minSamples);
        }
    }

    /**
     * Live numbers over the window ({@code spanMs}: the part of the window that has data) and the session totals.
     *
     * @param perSkillPerSec skill uses per second by skill name ("Using X" lines; skill hits when there are none)
     * @param sekmeRate      (sekme + failed) / skill uses, 0..1
     */
    public record Snapshot(long spanMs, double skillsPerSec, Map<String, Double> perSkillPerSec, double dps,
                           double avgSkillDamage, double medianSkillDamage, double avgRDamage, int skillUses,
                           int skillHits, int rHits, int sekme, int failed, double sekmeRate, long sessionSkillUses,
                           long sessionSkillHits, long sessionSekme, long sessionFailed, long sessionDamage,
                           double sessionSekmeRate) {
        /** One line for the app log. */
        public String summary() {
            return String.format(java.util.Locale.ROOT,
                    "son %ds: %.2f skill/sn, %.0f dmg/sn, skill ort %.0f (medyan %.0f), R ort %.0f (%d), "
                            + "sekme %d + başarısız %d = %%%.0f | oturum: %d skill, sekme %%%.0f, toplam dmg %d",
                    spanMs / 1000, skillsPerSec, dps, avgSkillDamage, medianSkillDamage, avgRDamage, rHits, sekme,
                    failed, sekmeRate * 100, sessionSkillUses, sessionSekmeRate * 100, sessionDamage);
        }
    }

    private enum Kind { USE, SKILL_HIT, R_HIT, FAILED }

    private record Item(long at, Kind kind, String skill, int amount, boolean sekme) {
    }

    private volatile Settings settings;
    private final Deque<Item> items = new ArrayDeque<>();
    private String lastSkill;
    private long lastSkillAt;
    private boolean lastSkillHit = true;
    private Long firstAt;
    private long sessionUses;
    private long sessionHits;
    private long sessionSekme;
    private long sessionFailed;
    private long sessionDamage;

    public ComboStats(Settings settings) {
        this.settings = settings != null ? settings : Settings.DEFAULT;
    }

    public void setSettings(Settings s) {
        if (s != null) settings = s;
    }

    public Settings settings() {
        return settings;
    }

    public synchronized void reset() {
        items.clear();
        lastSkill = null;
        lastSkillHit = true;
        firstAt = null;
        sessionUses = sessionHits = sessionSekme = sessionFailed = sessionDamage = 0;
    }

    public synchronized void add(CombatEvent e) {
        if (e == null) return;
        long at = e.atMs();
        if (firstAt == null) firstAt = at;
        prune(at);
        switch (e) {
            case CombatEvent.SkillUsed u when !CombatLogParser.attackSkill(u.skill()) ->
                    lastSkillHit = true; // a potion / Sprint / quest item: the next damage is not a skill's
            case CombatEvent.SkillUsed u -> {
                lastSkill = u.skill();
                lastSkillAt = at;
                lastSkillHit = false;
                items.add(new Item(at, Kind.USE, u.skill(), 0, false));
                sessionUses++;
            }
            case CombatEvent.Damage d -> {
                sessionDamage += d.amount();
                if (!lastSkillHit && lastSkill != null && at - lastSkillAt <= settings.attributeMs()) {
                    lastSkillHit = true;
                    boolean sekme = isSekme(d.amount());
                    items.add(new Item(at, Kind.SKILL_HIT, lastSkill, d.amount(), sekme));
                    sessionHits++;
                    if (sekme) sessionSekme++;
                } else {
                    items.add(new Item(at, Kind.R_HIT, null, d.amount(), false));
                }
            }
            case CombatEvent.SkillFailed f when !f.comboFailure() -> lastSkillHit = true;
            case CombatEvent.SkillFailed f -> {
                lastSkillHit = true; // a damage line after it is not the skill's
                items.add(new Item(at, Kind.FAILED, lastSkill, 0, true));
                sessionFailed++;
            }
            case CombatEvent.ResourceUsed r -> {
                // the cost line comes with the skill line; nothing to count
            }
            case CombatEvent.AttackStart s -> {
            }
            case CombatEvent.AttackStop s -> lastSkillHit = true;
        }
    }

    /** A skill hit of {@code amount} is a sekme against the current median (see the class comment). */
    private boolean isSekme(int amount) {
        List<Integer> hits = new ArrayList<>();
        for (Item i : items) if (i.kind == Kind.SKILL_HIT && !i.sekme) hits.add(i.amount);
        if (hits.size() < settings.minSamples()) return false;
        double median = median(hits);
        return amount < median * settings.sekmePercent() / 100.0 || amount < settings.sekmeFloor();
    }

    private void prune(long now) {
        long from = now - settings.windowMs();
        while (!items.isEmpty() && items.peekFirst().at < from) items.pollFirst();
    }

    public synchronized Snapshot snapshot(long now) {
        prune(now);
        long span = firstAt == null ? 0 : Math.min(settings.windowMs(), Math.max(0, now - firstAt));
        double secs = Math.max(1.0, span / 1000.0);
        int uses = 0, hits = 0, rHits = 0, sekme = 0, failed = 0;
        long skillDmg = 0, rDmg = 0;
        List<Integer> clean = new ArrayList<>();
        Map<String, Integer> useBySkill = new LinkedHashMap<>();
        Map<String, Integer> hitBySkill = new LinkedHashMap<>();
        for (Item i : items) {
            switch (i.kind) {
                case USE -> {
                    uses++;
                    useBySkill.merge(i.skill, 1, Integer::sum);
                }
                case SKILL_HIT -> {
                    hits++;
                    skillDmg += i.amount;
                    hitBySkill.merge(i.skill, 1, Integer::sum);
                    if (i.sekme) sekme++;
                    else clean.add(i.amount);
                }
                case R_HIT -> {
                    rHits++;
                    rDmg += i.amount;
                }
                case FAILED -> failed++;
            }
        }
        Map<String, Integer> per = useBySkill.isEmpty() ? hitBySkill : useBySkill;
        Map<String, Double> perSec = new LinkedHashMap<>();
        per.forEach((k, v) -> perSec.put(k, v / secs));
        int attempts = uses > 0 ? uses : hits + failed;
        long sAttempts = sessionUses > 0 ? sessionUses : sessionHits + sessionFailed;
        return new Snapshot(span, attempts / secs, Collections.unmodifiableMap(perSec), (skillDmg + rDmg) / secs,
                hits == 0 ? 0 : (double) skillDmg / hits, clean.isEmpty() ? 0 : median(clean),
                rHits == 0 ? 0 : (double) rDmg / rHits, uses, hits, rHits, sekme, failed,
                attempts == 0 ? 0 : Math.min(1.0, (double) (sekme + failed) / attempts), sessionUses, sessionHits,
                sessionSekme, sessionFailed, sessionDamage,
                sAttempts == 0 ? 0 : Math.min(1.0, (double) (sessionSekme + sessionFailed) / sAttempts));
    }

    static double median(List<Integer> v) {
        List<Integer> s = new ArrayList<>(v);
        Collections.sort(s);
        int n = s.size();
        return n % 2 == 1 ? s.get(n / 2) : (s.get(n / 2 - 1) + s.get(n / 2)) / 2.0;
    }
}
