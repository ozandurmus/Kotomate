package com.kotomate.app;

import com.kotomate.core.config.ProfileConfig.PotConfig;
import com.kotomate.core.config.ProfileConfig.SupplyConfig;

import java.util.OptionalDouble;

/**
 * Watches the potion supply while the bot runs. A bar that stays under its pot threshold for
 * {@link #window(PotConfig)} without ever rising by {@link #RISE} means the pots are not working any more (out of
 * potions, or the slot is empty). Separately, HP at or below the auto-town level for {@link #LOW_FRAMES} readings
 * asks for town. A pot-out event is reported once until {@link #reset()}; auto town re-arms once HP is back above
 * its level.
 */
public final class SupplyWatch {
    /** A rise of at least this much (0..1) inside the window proves the pots still work. */
    static final double RISE = 0.03;
    static final long MIN_WINDOW_MS = 8_000;
    static final int POTS_IN_WINDOW = 4;
    static final int LOW_FRAMES = 2;

    public enum Event {
        HP_POT_OUT("HP potu bitti (pota basıldı ama can artmıyor)"),
        MP_POT_OUT("MP potu bitti (pota basıldı ama mana artmıyor)"),
        LOW_HP_TOWN("Can otomatik town eşiğinin altına düştü");

        private final String text;

        Event(String text) {
            this.text = text;
        }

        public String text() {
            return text;
        }
    }

    private final Track hp = new Track();
    private final Track mp = new Track();
    private int lowHpFrames;
    private boolean townRaised;

    public synchronized void reset() {
        resetPots();
        townRaised = false;
    }

    /** After a resume: pot-out tracking starts over; auto town stays latched until HP rose above its level. */
    public synchronized void resetPots() {
        hp.reset();
        mp.reset();
        lowHpFrames = 0;
    }

    /** How long a bar may stay low without rising before the pots count as gone. */
    static long window(PotConfig pot) {
        return Math.max(MIN_WINDOW_MS, POTS_IN_WINDOW * pot.cooldownMs());
    }

    /** Returns a new event, or null. */
    public synchronized Event feed(long nowMs, OptionalDouble hpRatio, OptionalDouble mpRatio, PotConfig hpPot,
                                   PotConfig mpPot, SupplyConfig cfg) {
        if (cfg == null) return null;
        if (cfg.autoTown() && hpRatio.isPresent()) {
            boolean low = hpRatio.getAsDouble() <= cfg.autoTownHp();
            lowHpFrames = low ? lowHpFrames + 1 : 0;
            if (!low) townRaised = false; // HP recovered: the next drop may ask for town again
            if (!townRaised && lowHpFrames >= LOW_FRAMES) {
                townRaised = true;
                return Event.LOW_HP_TOWN;
            }
        }
        if (!cfg.potOutCheck()) return null;
        if (hpPot.enabled() && hp.feed(nowMs, hpRatio, hpPot)) return Event.HP_POT_OUT;
        if (mpPot.enabled() && mp.feed(nowMs, mpRatio, mpPot)) return Event.MP_POT_OUT;
        return null;
    }

    private static final class Track {
        long lowSinceMs = -1;
        double base;
        boolean raised;

        void reset() {
            lowSinceMs = -1;
            raised = false;
        }

        boolean feed(long now, OptionalDouble ratio, PotConfig pot) {
            if (ratio.isEmpty()) return false;
            double r = ratio.getAsDouble();
            if (r >= pot.threshold()) {
                lowSinceMs = -1;
                raised = false;
                return false;
            }
            if (lowSinceMs < 0 || r >= base + RISE) {
                // first low reading, or the pots just worked: start a new window from here
                lowSinceMs = now;
                base = r;
                return false;
            }
            base = Math.min(base, r);
            if (!raised && now - lowSinceMs >= window(pot)) {
                raised = true;
                return true;
            }
            return false;
        }
    }
}
