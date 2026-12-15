package com.kotomate.input;

import com.sun.jna.Native;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinUser;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Windows window control through JNA: which window is in front, bringing the game to the front, and making a
 * Kotomate window that never takes the keyboard focus. On other systems, or if JNA cannot load, every query answers
 * "unknown" and every command does nothing, so callers keep their old behaviour.
 */
public final class WindowControl {

    /** Part of the game window's title; override with -Dkotomate.gameTitle. */
    public static final String GAME_TITLE = System.getProperty("kotomate.gameTitle", "Knight OnLine");

    private static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    private static final int WS_EX_NOACTIVATE = 0x08000000;
    private static final int WS_EX_TOOLWINDOW = 0x00000080;
    private static final int WS_EX_APPWINDOW = 0x00040000;

    private static volatile Boolean available;

    private WindowControl() {
    }

    /** True on Windows when JNA's user32 binding loaded. */
    public static boolean available() {
        Boolean a = available;
        if (a != null) return a;
        boolean ok = false;
        if (WINDOWS) {
            try {
                User32.INSTANCE.GetForegroundWindow();
                ok = true;
            } catch (Throwable t) {
                ok = false;
            }
        }
        available = ok;
        return ok;
    }

    /** Title of the window in front, or null when unknown. */
    public static String foregroundTitle() {
        if (!available()) return null;
        HWND fg = User32.INSTANCE.GetForegroundWindow();
        return fg == null ? null : title(fg);
    }

    /** First visible top-level window whose title contains {@code part} (case-insensitive), or null. */
    static HWND find(String part) {
        if (!available() || part == null || part.isBlank()) return null;
        String needle = part.toLowerCase(Locale.ROOT);
        AtomicReference<HWND> found = new AtomicReference<>();
        User32.INSTANCE.EnumWindows((hwnd, data) -> {
            if (!User32.INSTANCE.IsWindowVisible(hwnd)) return true;
            String t = title(hwnd);
            if (t != null && t.toLowerCase(Locale.ROOT).contains(needle)) {
                found.set(hwnd);
                return false;
            }
            return true;
        }, null);
        return found.get();
    }

    /**
     * Screen rectangle {x, y, width, height} of the game window's client area (the picture without title bar and
     * borders), or null when unknown. The client origin is derived from the window and client sizes, assuming equal
     * side borders and the title bar on top, which holds for a normal windowed game.
     */
    public static int[] gameClientRect() {
        if (!available()) return null;
        HWND game = find(GAME_TITLE);
        if (game == null) return null;
        com.sun.jna.platform.win32.WinDef.RECT win = new com.sun.jna.platform.win32.WinDef.RECT();
        com.sun.jna.platform.win32.WinDef.RECT client = new com.sun.jna.platform.win32.WinDef.RECT();
        if (!User32.INSTANCE.GetWindowRect(game, win) || !User32.INSTANCE.GetClientRect(game, client)) return null;
        return clientOnScreen(win.left, win.top, win.right, win.bottom, client.right - client.left,
                client.bottom - client.top);
    }

    /** Screen rectangle {x, y, width, height} of the whole game window (title bar included), or null. */
    public static int[] gameWindowRect() {
        if (!available()) return null;
        HWND game = find(GAME_TITLE);
        if (game == null) return null;
        com.sun.jna.platform.win32.WinDef.RECT win = new com.sun.jna.platform.win32.WinDef.RECT();
        if (!User32.INSTANCE.GetWindowRect(game, win)) return null;
        return new int[]{win.left, win.top, win.right - win.left, win.bottom - win.top};
    }

    /** Client area on screen from the window rectangle and the client size. */
    public static int[] clientOnScreen(int left, int top, int right, int bottom, int clientW, int clientH) {
        if (clientW <= 0 || clientH <= 0) return null;
        int side = Math.max(0, (right - left - clientW) / 2);
        int x = left + side;
        int y = bottom - side - clientH;
        return new int[]{x, Math.max(top, y), clientW, clientH};
    }

    /** Whether the game window exists at all. */
    public static boolean gameWindowExists() {
        return find(GAME_TITLE) != null;
    }

    /**
     * Front-window state of the game: TRUE in front, FALSE behind another window, null when unknown (not Windows,
     * JNA missing, or no window with the game title).
     */
    public static Boolean gameInFront() {
        if (!available()) return null;
        HWND game = find(GAME_TITLE);
        if (game == null) return null;
        HWND fg = User32.INSTANCE.GetForegroundWindow();
        return fg != null && fg.equals(game);
    }

    /** Brings the game window to the front; true when it is in front afterwards. */
    public static boolean activateGame() {
        if (!available()) return false;
        HWND game = find(GAME_TITLE);
        if (game == null) return false;
        WinUser.WINDOWPLACEMENT wp = new WinUser.WINDOWPLACEMENT();
        if (User32.INSTANCE.GetWindowPlacement(game, wp).booleanValue() && wp.showCmd == WinUser.SW_SHOWMINIMIZED) {
            User32.INSTANCE.ShowWindow(game, WinUser.SW_RESTORE);
        }
        User32.INSTANCE.SetForegroundWindow(game);
        HWND fg = User32.INSTANCE.GetForegroundWindow();
        return fg != null && fg.equals(game);
    }

    /**
     * Makes the window with exactly this title a "no activate" tool window: clicking it does not take the focus from
     * the game, and it has no taskbar button. Returns false when the window was not found or JNA is unavailable.
     */
    public static boolean makeNoActivate(String exactTitle) {
        if (!available() || exactTitle == null) return false;
        HWND hwnd = User32.INSTANCE.FindWindow(null, exactTitle);
        if (hwnd == null) return false;
        int ex = User32.INSTANCE.GetWindowLong(hwnd, WinUser.GWL_EXSTYLE);
        ex = (ex | WS_EX_NOACTIVATE | WS_EX_TOOLWINDOW) & ~WS_EX_APPWINDOW;
        User32.INSTANCE.SetWindowLong(hwnd, WinUser.GWL_EXSTYLE, ex);
        return true;
    }

    /**
     * Switches "no activate" on a normal window with exactly this title, keeping its taskbar button: while on,
     * clicking the window does not take the keyboard from the game. False when the window was not found.
     */
    public static boolean setNoActivate(String exactTitle, boolean on) {
        if (!available() || exactTitle == null) return false;
        HWND hwnd = User32.INSTANCE.FindWindow(null, exactTitle);
        if (hwnd == null) return false;
        int ex = User32.INSTANCE.GetWindowLong(hwnd, WinUser.GWL_EXSTYLE);
        ex = on ? ex | WS_EX_NOACTIVATE : ex & ~WS_EX_NOACTIVATE;
        User32.INSTANCE.SetWindowLong(hwnd, WinUser.GWL_EXSTYLE, ex);
        return true;
    }

    /** Brings the window with exactly this title to the front and gives it the keyboard. */
    public static boolean activate(String exactTitle) {
        if (!available() || exactTitle == null) return false;
        HWND hwnd = User32.INSTANCE.FindWindow(null, exactTitle);
        if (hwnd == null) return false;
        return User32.INSTANCE.SetForegroundWindow(hwnd);
    }

    private static String title(HWND hwnd) {
        char[] buf = new char[512];
        int n = User32.INSTANCE.GetWindowText(hwnd, buf, buf.length);
        return n <= 0 ? null : Native.toString(buf);
    }
}
