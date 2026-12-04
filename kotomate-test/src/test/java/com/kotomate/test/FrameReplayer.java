package com.kotomate.test;

import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.CaptureSource;

import java.util.List;

public final class FrameReplayer implements CaptureSource {
    private final List<FrameData> frames;
    private int index;

    public record FrameData(int width, int height, byte[] pixels) {
        public FrameData {
            if (width <= 0 || height <= 0) throw new IllegalArgumentException("dimensions must be > 0");
            if (pixels == null || pixels.length != width * height * 3) throw new IllegalArgumentException("pixels must match dimensions");
        }
    }

    public FrameReplayer(List<FrameData> frames) {
        if (frames == null) throw new IllegalArgumentException("frames must not be null");
        this.frames = frames;
    }

    @Override
    public CapturedFrame capture() {
        if (index >= frames.size()) return null;
        FrameData fd = frames.get(index++);
        return new CapturedFrame(fd.width(), fd.height(), System.currentTimeMillis(), fd.pixels().clone());
    }

    public void reset() {
        index = 0;
    }

    public int frameCount() {
        return frames.size();
    }
}
