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
        String out = run(toImage(chatCrop, 1), List.of("--psm", "6"));
        if (out == null) return List.of();
        List<String> lines = new ArrayList<>();
        for (String line : out.split("\\R")) {
            if (!line.isBlank()) lines.add(line.strip());
        }
        return List.copyOf(lines);
    }

    /** Upscale factor for word reading: small game fonts are read far better at 3x. */
    static final int WORD_SCALE = 3;

    /**
     * Words with their boxes, in {@code crop} coordinates. The crop is upscaled {@link #WORD_SCALE}x for tesseract
     * and the boxes are scaled back. Empty when tesseract is missing or fails.
     */
    public List<OcrWord> readWords(CapturedFrame crop) {
        if (crop == null) return List.of();
        String out = run(toImage(crop, WORD_SCALE), List.of("--psm", "6", "tsv"));
        return out == null ? List.of() : parseTsv(out, WORD_SCALE);
    }

    /**
     * Text lines read at {@link #WORD_SCALE}x (the game's chat font is far more readable upscaled), top to bottom,
     * words joined by a space. Empty when tesseract is missing or fails.
     */
    public List<String> readLinesScaled(CapturedFrame crop) {
        java.util.Map<String, StringBuilder> lines = new java.util.LinkedHashMap<>();
        for (OcrWord w : readWords(crop)) {
            StringBuilder sb = lines.computeIfAbsent(w.line(), k -> new StringBuilder());
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(w.text());
        }
        return lines.values().stream().map(StringBuilder::toString).toList();
    }

    /** Parses tesseract TSV output (level 5 rows are words); boxes are divided by {@code scale}. */
    static List<OcrWord> parseTsv(String tsv, int scale) {
        List<OcrWord> words = new ArrayList<>();
        for (String row : tsv.split("\\R")) {
            String[] c = row.split("\t", -1);
            if (c.length < 12 || !"5".equals(c[0])) continue;
            String text = c[11].strip();
            if (text.isEmpty()) continue;
            try {
                int left = Integer.parseInt(c[6]), top = Integer.parseInt(c[7]);
                int w = Integer.parseInt(c[8]), h = Integer.parseInt(c[9]);
                String line = c[2] + "." + c[3] + "." + c[4];
                words.add(new OcrWord(text, left / scale, top / scale, Math.max(1, w / scale),
                        Math.max(1, h / scale), line));
            } catch (NumberFormatException ignored) {
                // header or malformed row
            }
        }
        return List.copyOf(words);
    }

    private static BufferedImage toImage(CapturedFrame crop, int scale) {
        BufferedImage img = new BufferedImage(crop.width(), crop.height(), BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < crop.height(); y++) {
            for (int x = 0; x < crop.width(); x++) {
                img.setRGB(x, y, (crop.red(x, y) << 16) | (crop.green(x, y) << 8) | crop.blue(x, y));
            }
        }
        if (scale <= 1) return img;
        BufferedImage big = new BufferedImage(crop.width() * scale, crop.height() * scale, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = big.createGraphics();
        try {
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                    java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(img, 0, 0, big.getWidth(), big.getHeight(), null);
        } finally {
            g.dispose();
        }
        return big;
    }

    /** Runs tesseract on {@code img} with extra args; stdout as text, or null on any failure. */
    private String run(BufferedImage img, List<String> args) {
        if (binary == null) {
            warnOnce("tesseract bulunamadi (PATH veya -Dkotomate.tesseract)");
            return null;
        }
        Path tmp = null;
        try {
            tmp = Files.createTempFile("kotomate-ocr-", ".png");
            ImageIO.write(img, "png", tmp.toFile());
            List<String> cmd = new ArrayList<>(List.of(binary, tmp.toString(), "stdout"));
            cmd.addAll(args);
            Process proc = new ProcessBuilder(cmd)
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
                return null;
            }
            if (proc.exitValue() != 0) {
                warnOnce("tesseract cikis kodu " + proc.exitValue());
                return null;
            }
            return new String(out, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            warnOnce("tesseract kullanilamiyor: " + e.getMessage());
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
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
