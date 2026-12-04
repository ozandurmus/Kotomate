package com.kotomate.core.config;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

public final class ProductConfig {
    private static final String RESOURCE = "product.properties";

    private final String name;
    private final String tagline;
    private final String logo;
    private final String version;

    public ProductConfig(String name, String tagline, String logo, String version) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("product name must not be blank");
        this.name = name;
        this.tagline = tagline == null ? "" : tagline;
        this.logo = logo == null ? "" : logo;
        this.version = version == null ? "" : version;
    }

    public static ProductConfig load() throws IOException {
        return load(Thread.currentThread().getContextClassLoader());
    }

    public static ProductConfig load(ClassLoader classLoader) throws IOException {
        Properties properties = new Properties();
        try (InputStream in = classLoader.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IOException("product.properties not found on classpath");
            }
            properties.load(in);
        }
        String name = properties.getProperty("product.name");
        String tagline = properties.getProperty("product.tagline", "");
        String logo = properties.getProperty("product.logo", "");
        String version = properties.getProperty("product.version", "");
        return new ProductConfig(name, tagline, logo, version);
    }

    public String name() {
        return name;
    }

    public String tagline() {
        return tagline;
    }

    public String logo() {
        return logo;
    }

    public String version() {
        return version;
    }
}
