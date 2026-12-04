package com.kotomate.app;

/** Non-Application entrypoint so shaded Fat JARs and jpackage images start JavaFX cleanly. */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] args) {
        Main.main(args);
    }
}
