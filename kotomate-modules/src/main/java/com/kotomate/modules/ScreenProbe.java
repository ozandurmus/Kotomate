package com.kotomate.modules;

import com.kotomate.core.config.ProfileConfig.Point2D;

import java.util.Optional;

/**
 * Looks for a named picture (a template the user cut from a screenshot) on the screen right now. Used by the repair
 * route to find the NPC's name label and to wait for its dialog and the repair window; a step whose template does
 * not exist falls back to a calibrated point and a fixed wait.
 */
public interface ScreenProbe {
    /** The NPC's floating name label ("[Sundries] Ardin"). */
    String NPC_LABEL = "route-npc-label";
    /** The "I want to make repairs." option of the NPC dialog. */
    String REPAIR_OPTION = "route-repair-option";
    /** Something only the repair (inventory) window shows, e.g. its title. */
    String REPAIR_WINDOW = "route-repair-window";

    /** Whether a template with this name exists at all. */
    boolean has(String name);

    /** Screen centre of the template when it is visible now; empty when it is not (or does not exist). */
    Optional<Point2D> find(String name);

    /** No templates: every step uses its calibrated point and fixed wait. */
    ScreenProbe NONE = new ScreenProbe() {
        @Override
        public boolean has(String name) {
            return false;
        }

        @Override
        public Optional<Point2D> find(String name) {
            return Optional.empty();
        }
    };
}
