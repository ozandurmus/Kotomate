package com.kotomate.vision;

import com.kotomate.core.logging.Log;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * OCR via the external {@code tesseract} CLI. When the binary is missing or fails, returns an empty list
 * (logging the problem only once) so no native dependency is required.
 */
public final class TesseractCliChatReader implements ChatTextReader {
    private static final long TIMEOUT_MS = 2000;

    private static final List<String> FALLBACK_LOCATIONS = List.of(
            "/opt/homebrew/bin/tesseract",
            "/usr/local/bin/tesseract",
            "/usr/bin/tesseract",
            "C:\\Program Files\\Tesseract-OCR\\tesseract.exe",
            "C:\\Program Files (x86)\\Tesseract-OCR\\tesseract.exe");

    private final AtomicBoolean warned = new AtomicBoolean();
    private final String binary = resolveBinary();

    /**
     * Resolves the tesseract executable: {@code -Dkotomate.tesseract}, then PATH, then common install
     * locations (a Finder-launched macOS app does not inherit the Homebrew PATH). Returns {@code null}
     * when no executable is found.
     */
    public static String resolveBinary() {
        String override = System.getProperty("kotomate.tesseract");
        if (override != null && !override.isBlank()) return override;
        String exe = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win")
                ? "tesseract.exe" : "tesseract";
        String found = findOnPath(System.getenv("PATH"), java.io.File.pathSeparator, exe);
        if (found != null) return found;
        for (String loc : FALLBACK_LOCATIONS) {
            if (executable(loc, null)) return loc;
        }
        return null;
    }

    /**
     * First directory of {@code path} holding an executable {@code exe}. Entries may be quoted
     * ({@code "C:\Program Files\App"} is common on Windows) and malformed ones are skipped, so a strange PATH
     * never stops the app from starting.
     */
    static String findOnPath(String path, String separator, String exe) {
        if (path == null) return null;
        for (String raw : path.split(java.util.regex.Pattern.quote(separator))) {
            String dir = raw.strip();
            if (dir.length() >= 2 && dir.startsWith("\"") && dir.endsWith("\"")) {
                dir = dir.substring(1, dir.length() - 1).strip();
            }
            dir = dir.replace("\"", "");
            if (dir.isEmpty()) continue;
            if (executable(dir, exe)) return Path.of(dir, exe).toString();
        }
        return null;
    }

    private static boolean executable(String first, String more) {
        try {
            return Files.isExecutable(more == null ? Path.of(first) : Path.of(first, more));
        } catch (RuntimeException e) {
            return false; // InvalidPathException and the like: not a usable entry
        }
    }

    /** True when a tesseract executable was found at construction time. */
    public boolean isAvailable() {
        return binary != null;
    }

    @Override
    public List<String> readLines(CapturedFrame chatCrop) {
        if (chatCrop == null) return List.of();
        if (binary == null) {
            warnOnce("tesseract bulunamadi (PATH veya -Dkotomate.tesseract)");
            return List.of();
        }
        Path tmp = null;
        try {
            BufferedImage img = new BufferedImage(chatCrop.width(), chatCrop.height(), BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < chatCrop.height(); y++) {
                for (int x = 0; x < chatCrop.width(); x++) {
                    img.setRGB(x, y, (chatCrop.red(x, y) << 16) | (chatCrop.green(x, y) << 8) | chatCrop.blue(x, y));
                }
            }
            tmp = Files.createTempFile("kotomate-chat-", ".png");
            ImageIO.write(img, "png", tmp.toFile());
            Process proc = new ProcessBuilder(binary, tmp.toString(), "stdout", "--psm", "6")
                    .redirectErrorStream(false)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            byte[] out;
            try (InputStream in = proc.getInputStream()) {
                out = in.readAllBytes();
            }
            if (!proc.waitFor(TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                proc.destroyForcibly();
                warnOnce("tesseract zaman asimi");
                return List.of();
            }
            if (proc.exitValue() != 0) {
                warnOnce("tesseract cikis kodu " + proc.exitValue());
                return List.of();
            }
            List<String> lines = new ArrayList<>();
            for (String line : new String(out, StandardCharsets.UTF_8).split("\\R")) {
                if (!line.isBlank()) lines.add(line.strip());
            }
            return List.copyOf(lines);
        } catch (IOException | RuntimeException e) {
            warnOnce("tesseract kullanilamiyor: " + e.getMessage());
            return List.of();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return List.of();
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // best effort
                }
            }
        }
    }

    private void warnOnce(String message) {
        if (warned.compareAndSet(false, true)) Log.warn(TesseractCliChatReader.class, message);
    }
}
