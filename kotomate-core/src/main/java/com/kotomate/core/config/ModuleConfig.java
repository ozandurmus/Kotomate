package com.kotomate.core.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * modules.conf okuyucu — satır tabanlı key=value formatı.
 * Format:
 *   bar NAME X Y W H [key=value ...]
 *   module TYPE NAME [key=value ...]
 */
public final class ModuleConfig {

    private static final int DEFAULT_PRIORITY = 10;

    /** Bar okuma bölgesi tanımı. */
    public record BarDef(String name, int x, int y, int width, int height, Map<String, String> params) {
        public BarDef {
            if (name == null || name.isBlank()) throw new IllegalArgumentException("name boş olamaz");
            params = params != null ? Map.copyOf(params) : Map.of();
        }
    }

    /** Tek bir modül tanımı. */
    public record ModuleDef(String type, String name, int priority, Map<String, String> params) {
        public ModuleDef {
            if (type == null || type.isBlank()) throw new IllegalArgumentException("type boş olamaz");
            params = params != null ? Map.copyOf(params) : Map.of();
        }
    }

    /** Tüm bar ve modül tanımları. */
    public record ModulesConfig(List<BarDef> bars, List<ModuleDef> modules) {
        public ModulesConfig {
            bars = bars != null ? List.copyOf(bars) : List.of();
            modules = modules != null ? List.copyOf(modules) : List.of();
        }

        public ModulesConfig(List<ModuleDef> modules) {
            this(List.of(), modules);
        }
    }

    private static final String RESOURCE = "modules.conf";

    private ModuleConfig() {}

    /** modules.conf dosyasını classpath'ten oku; yoksa boş config döner. */
    public static ModulesConfig load() throws IOException {
        try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                return new ModulesConfig(List.of(), List.of());
            }
            return parse(in);
        }
    }

    public static ModulesConfig parse(InputStream in) throws IOException {
        return parseText(new String(in.readAllBytes(), StandardCharsets.UTF_8));
    }

    public static ModulesConfig parseText(String text) {
        List<BarDef> bars = new ArrayList<>();
        List<ModuleDef> modules = new ArrayList<>();
        if (text == null) return new ModulesConfig(bars, modules);

        for (String raw : text.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] parts = line.split("\\s+");

            try {
                if (parts[0].equals("bar") && parts.length >= 6) {
                    bars.add(new BarDef(parts[1],
                            Integer.parseInt(parts[2]), Integer.parseInt(parts[3]),
                            Integer.parseInt(parts[4]), Integer.parseInt(parts[5]),
                            keyValues(parts, 6)));
                } else if (parts[0].equals("module") && parts.length >= 2) {
                    String type = parts[1];
                    String name = parts.length > 2 && !parts[2].contains("=") ? parts[2] : type + "_module";
                    Map<String, String> params = keyValues(parts, parts.length > 2 && !parts[2].contains("=") ? 3 : 2);
                    int priority = DEFAULT_PRIORITY;
                    String p = params.get("priority");
                    if (p != null) priority = Integer.parseInt(p);
                    modules.add(new ModuleDef(type, name, priority, params));
                }
            } catch (IllegalArgumentException e) {
                System.err.println("[ModuleConfig] Geçersiz satır atlandı: " + line + " — " + e.getMessage());
            }
        }
        return new ModulesConfig(bars, modules);
    }

    private static Map<String, String> keyValues(String[] parts, int from) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = from; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            if (eq > 0) map.put(parts[i].substring(0, eq), parts[i].substring(eq + 1));
        }
        return map;
    }
}
