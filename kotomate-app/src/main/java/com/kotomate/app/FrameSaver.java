package com.kotomate.app;

import com.kotomate.core.logging.Log;
import com.kotomate.vision.CapturedFrame;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * FrameSaver: CapturedFrame'ı PNG dosyasına kaydeder.
 * resources/templates/ dizinine kaydeder — hem IDE hem build sonrası çalışır.
 */
public final class FrameSaver {

    private static final String TEMPLATES_DIR = "src/main/resources/templates";
    private static final String BUILD_TEMPLATES_DIR = "target/classes/templates";

    private FrameSaver() {
    }

    /**
     * CapturedFrame'i PNG olarak kaydet.
     * @param frame Yakalanan referans frame
     * @param name Dosya adı (.png otomatik eklenir)
     */
    public static void save(CapturedFrame frame, String name) throws IOException {
        if (frame == null) throw new IllegalArgumentException("frame null olamaz");
        if (name == null || name.isBlank()) throw new IllegalArgumentException("name boş olamaz");

        String filename = name.toLowerCase().replaceAll("[^a-z0-9_]", "_") + ".png";
        Path path = findTemplatesDir().resolve(filename);

        // CapturedFrame (RGB byte[]) → BufferedImage
        BufferedImage img = toBufferedImage(frame);

        // PNG olarak kaydet
        ImageIO.write(img, "png", path.toFile());

        Log.info("FrameSaver", "Template kaydedildi: " + path);
    }

    /** Save + references'e ekle. */
    public static void saveAndReference(CapturedFrame frame, String name) throws IOException {
        save(frame, name);
    }

    /** Templates dizinini bul — hem IDE hem build sonrası. */
    static Path findTemplatesDir() throws IOException {
        Path buildDir = Paths.get(BUILD_TEMPLATES_DIR);
        if (Files.exists(buildDir)) {
            return buildDir;
        }
        Path ideDir = Paths.get(TEMPLATES_DIR);
        if (Files.exists(ideDir)) {
            return ideDir;
        }
        // Dizini oluştur
        Path defaultDir = Paths.get(TEMPLATES_DIR);
        Files.createDirectories(defaultDir);
        return defaultDir;
    }

    /** CapturedFrame (RGB byte[]) → BufferedImage (RGB). */
    static BufferedImage toBufferedImage(CapturedFrame frame) {
        BufferedImage img = new BufferedImage(frame.width(), frame.height(), BufferedImage.TYPE_3BYTE_BGR);
        byte[] pixels = frame.pixels();

        for (int row = 0; row < frame.height(); row++) {
            for (int col = 0; col < frame.width(); col++) {
                int idx = (row * frame.width() + col) * 3;
                int r = pixels[idx] & 0xFF;
                int g = pixels[idx + 1] & 0xFF;
                int b = pixels[idx + 2] & 0xFF;
                img.setRGB(col, row, (r << 16) | (g << 8) | b);
            }
        }
        return img;
    }

    /** PNG dosyasından CapturedFrame oluştur. */
    public static CapturedFrame load(File file) throws IOException {
        if (!file.exists()) throw new IOException("Dosya yok: " + file);

        BufferedImage img = ImageIO.read(file);
        if (img == null) throw new IOException("PNG okunamadı: " + file);

        int w = img.getWidth();
        int h = img.getHeight();
        byte[] pixels = new byte[w * h * 3];

        for (int row = 0; row < h; row++) {
            for (int col = 0; col < w; col++) {
                int rgb = img.getRGB(col, row);
                pixels[(row * w + col) * 3] = (byte) ((rgb >> 16) & 0xFF);
                pixels[(row * w + col) * 3 + 1] = (byte) ((rgb >> 8) & 0xFF);
                pixels[(row * w + col) * 3 + 2] = (byte) (rgb & 0xFF);
            }
        }
        return new CapturedFrame(w, h, System.currentTimeMillis(), pixels);
    }

    /** PNG dosyasından CapturedFrame oluştur (path ile). */
    public static CapturedFrame load(String filename) throws IOException {
        return load(Paths.get(filename).toFile());
    }

    /** templates/ klasöründeki tüm PNG dosyalarını CapturedFrame listesi olarak yükle. */
    public static java.util.List<CapturedFrame> loadAllTemplates() throws IOException {
        Path dir = findTemplatesDir();
        if (!Files.exists(dir)) return java.util.List.of();

        return Files.list(dir)
                .filter(p -> p.toString().toLowerCase().endsWith(".png"))
                .map(p -> { try { return load(p.toFile()); } catch (IOException e) { return null; } })
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toList());
    }

    /** Mevcut template isimlerini listele. */
    public static java.util.List<String> listTemplates() throws IOException {
        Path dir = findTemplatesDir();
        if (!Files.exists(dir)) return java.util.List.of();

        return Files.list(dir)
                .filter(p -> p.toString().toLowerCase().endsWith(".png"))
                .map(p -> p.getFileName().toString().replace(".png", ""))
                .sorted()
                .collect(java.util.stream.Collectors.toList());
    }
}
