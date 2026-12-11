package com.kotomate.vision;

import com.kotomate.core.nav.Coord;

import java.util.Optional;

/** Reads the player's position from a crop of the game's coordinate text ("Karus 637, 105"). */
public interface CoordReader {

    /** The coordinate shown in {@code crop}, or empty when it cannot be read with confidence. */
    Optional<Coord> read(CapturedFrame crop);
}
