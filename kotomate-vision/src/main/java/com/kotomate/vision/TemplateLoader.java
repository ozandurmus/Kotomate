package com.kotomate.vision;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import java.util.ArrayList;
import java.util.List;

/**
 * PNG görsellerden referans frame yükleyici.
 * resources/templates/ klasöründen .png dosyaları okur.
 */
public final class TemplateLoader {

    private static final String TEMPLATE_DIR = "templates/";

    /** Yüklü referans çerçeve (isim + genişlik + yükseklik + pikseller). */
    public record TemplateFile(String name, String filename, int width, int height, byte[] pixels) {
        public TemplateFile {
            if (name == null || name.isBlank()) throw new IllegalArgumentException("name boş olamaz");
            if (filename == null || filename.isBlank()) throw new IllegalArgumentException("filename boş olamaz");
        }
    }

    /** Yüklü referansları bir arada tutan yapı. */
    public record LoadedTemplates(List<TemplateFile> templates) {
        public LoadedTemplates {
            templates = templates != null ? templates : List.of();
        }
    }

    /**
     * Belirtilen filename ile referans frame yükle.
     * resources/templates/ altından yüklenir.
     */
    public static CapturedFrame load(String filename) throws IOException {
        String path = TEMPLATE_DIR + filename;
        try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("template dosyası bulunamadı: " + path);
            }
            TemplateFile tf = loadFromStream(in, filename);
            return new CapturedFrame(tf.width(), tf.height(), System.currentTimeMillis(), tf.pixels());
        }
    }

    /**
     * Belirtilen filenames ile referans frame'leri yükle.
     * Filenames sınıfında zaten templates/ ön eki varsa eklenmez.
     */
    public static LoadedTemplates loadAll(List<String> filenames) throws IOException {
        return loadAll(filenames, true);
    }

    /**
     * Belirtilen filenames ile referans frame'leri yükle.
     * @param filenames PNG dosya isimleri veya yolları
     * @param prependPrefix templates/ ön eki ekle (false: zaten tam yol)
     */
    public static LoadedTemplates loadAll(List<String> filenames, boolean prependPrefix) throws IOException {
        List<TemplateFile> templates = new ArrayList<>();
        for (String filename : filenames) {
            try {
                String path = prependPrefix ? TEMPLATE_DIR + filename : filename;
                try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(path)) {
                    if (in == null) {
                        System.err.println("[TemplateLoader] Dosya bulunamadı: " + path + " — atlandı");
                        continue;
                    }
                    TemplateFile tf = loadFromStream(in, filename);
                    templates.add(tf);
                }
            } catch (IOException e) {
                System.err.println("[TemplateLoader] Hata: " + filename + " — " + e.getMessage());
            }
        }
        return new LoadedTemplates(templates);
    }

    /** Dosya sisteminden tek bir PNG yükle. */
    public static TemplateFile loadFromPath(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return loadFromStream(in, file.getFileName().toString());
        }
    }

    /** Dizindeki tüm .png dosyalarını yükle (bozuk dosyalar atlanır). */
    public static LoadedTemplates loadFromDirectory(Path dir) throws IOException {
        List<Path> files;
        try (Stream<Path> s = Files.list(dir)) {
            files = s.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".png"))
                    .sorted().toList();
        }
        List<TemplateFile> templates = new ArrayList<>();
        for (Path p : files) {
            try {
                templates.add(loadFromPath(p));
            } catch (IOException e) {
                System.err.println("[TemplateLoader] Hata: " + p + " — " + e.getMessage());
            }
        }
        return new LoadedTemplates(templates);
    }

    private static TemplateFile loadFromStream(InputStream in, String filename) throws IOException {
        BufferedImage img = javax.imageio.ImageIO.read(in);
        if (img == null) {
            throw new IOException("PNG okunamadı: " + filename);
        }
        int w = img.getWidth();
        int h = img.getHeight();
        String name = stripExtension(filename);

        byte[] pixels = new byte[w * h * 3];
        int idx = 0;
        for (int row = 0; row < h; row++) {
            for (int col = 0; col < w; col++) {
                int rgb = img.getRGB(col, row);
                pixels[idx++] = (byte) ((rgb >> 16) & 0xFF);
                pixels[idx++] = (byte) ((rgb >> 8) & 0xFF);
                pixels[idx++] = (byte) (rgb & 0xFF);
            }
        }
        return new TemplateFile(name, filename, w, h, pixels);
    }

    private static String stripExtension(String filename) {
        String base = filename.substring(filename.lastIndexOf('/') + 1);
        base = base.substring(base.lastIndexOf('\\') + 1);
        int dot = base.lastIndexOf('.');
        return dot > 0 ? base.substring(0, dot) : base;
    }

    /** LoadedTemplates'dan CapturedFrame listesi üretir. */
    public static List<CapturedFrame> toFrames(LoadedTemplates loaded) {
        return loaded.templates().stream()
                .map(tf -> new CapturedFrame(tf.width(), tf.height(), System.currentTimeMillis(), tf.pixels()))
                .toList();
    }
}
