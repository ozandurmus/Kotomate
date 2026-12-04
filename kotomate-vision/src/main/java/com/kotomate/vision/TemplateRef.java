package com.kotomate.vision;

/** Immutable named reference image used for template matching. */
public record TemplateRef(String name, CapturedFrame frame) {

    public TemplateRef {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("name must not be blank");
        if (frame == null) throw new IllegalArgumentException("frame must not be null");
    }
}
