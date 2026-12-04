package com.kotomate.core.config;

/** Screen region plus HSV filter describing one resource bar (HP, MP, ...). */
public record BarSpec(String name, int x, int y, int width, int height,
                      double hueMin, double hueMax, double satMin, double valMin) {

    public BarSpec {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("name must not be blank");
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("width and height must be > 0");
        if (hueMin < 0.0 || hueMin > 360.0) throw new IllegalArgumentException("hueMin must be in [0,360]");
        if (hueMax < 0.0 || hueMax > 360.0) throw new IllegalArgumentException("hueMax must be in [0,360]");
        if (satMin < 0.0 || satMin > 1.0) throw new IllegalArgumentException("satMin must be in [0,1]");
        if (valMin < 0.0 || valMin > 1.0) throw new IllegalArgumentException("valMin must be in [0,1]");
    }

    /** True when the HSV triple (hue in degrees, s and v in [0,1]) belongs to this bar's fill colour. */
    public boolean contains(double h, double s, double v) {
        if (s < satMin || v < valMin) return false;
        if (hueMin <= hueMax) return h >= hueMin && h <= hueMax;
        return h >= hueMin || h <= hueMax;
    }
}
