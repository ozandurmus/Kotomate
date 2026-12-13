package com.kotomate.modules;

import com.kotomate.core.nav.Coord;

/**
 * Moves the character. How (clicking the ground, holding a key and turning) depends on the game and is not
 * implemented yet; the repair route only talks to this interface. Called from the capture loop, so an
 * implementation must return quickly (queue its input, do not block for the whole walk).
 */
public interface Walker {

    /** Keep walking from {@code current} towards {@code target}; called every tick while walking. */
    void walkTo(Coord current, Coord target);

    /** Stop moving (route finished or aborted). */
    void stop();
}
