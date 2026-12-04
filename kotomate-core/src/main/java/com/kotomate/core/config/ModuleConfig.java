package com.kotomate.core.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * modules.conf JSON benzeri metin dosyası okuyucu.
 * resources/ klasöründen modül yapılandırmasını yükler.
 */
public final class ModuleConfig {

    /** Tek bir modül tanımı. */
    public record ModuleDef(
            String type,
            String name,
            int priority,
            String[] params) {
        public ModuleDef {
            if (type == null || type.isBlank()) throw new IllegalArgumentException("type boş olamaz");
        }
    }

    /** Tüm modül tanımları. */
    public record ModulesConfig(List<ModuleDef> modules) {
        public ModulesConfig {
            modules = modules != null ? modules : List.of();
        }
    }

    private static final String RESOURCE = "modules.conf";

    /**
     * modules.conf dosyasını oku — basit satır-tabanlı format.
     * Format:
     *   # Yorum satırı (atılşır)
     *   module TYPE NAME [params...]
     */
    public static ModulesConfig load() throws IOException {
        try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                return new ModulesConfig(List.of());
            }
            return parse(in);
        }
    }

    private static ModulesConfig parse(InputStream in) throws IOException {
        byte[] data = in.readAllBytes();
        String text = new String(data, StandardCharsets.UTF_8);
        List<ModuleDef> modules = new ArrayList<>();

        for (String line : text.split("\\n")) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;

            String[] parts = line.split("\\s+");
            if (parts.length < 2 || !parts[0].equals("module")) continue;

            String type = parts[1];
            String name = parts.length > 2 ? parts[2] : type + "_module";
            String[] params = new String[Math.max(0, parts.length - 3)];
            System.arraycopy(parts, 3, params, 0, params.length);

            modules.add(new ModuleDef(type, name, 10, params));
        }

        return new ModulesConfig(modules);
    }

    public List<ModuleDef> modules() {
        return modules();
    }
}
