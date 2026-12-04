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

    private final AtomicBoolean warned = new AtomicBoolean();

    @Override
    public List<String> readLines(CapturedFrame chatCrop) {
        if (chatCrop == null) return List.of();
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
            Process proc = new ProcessBuilder("tesseract", tmp.toString(), "stdout", "--psm", "6")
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
