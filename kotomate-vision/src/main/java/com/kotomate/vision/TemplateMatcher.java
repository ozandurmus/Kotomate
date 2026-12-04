package com.kotomate.vision;

import static org.bytedeco.opencv.global.opencv_core.CV_8UC3;
import static org.bytedeco.opencv.global.opencv_core.minMaxLoc;
import static org.bytedeco.opencv.global.opencv_imgproc.TM_CCOEFF_NORMED;
import static org.bytedeco.opencv.global.opencv_imgproc.matchTemplate;

import org.bytedeco.javacpp.BytePointer;
import org.bytedeco.javacpp.DoublePointer;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_core.Point;

public final class TemplateMatcher {

    private static final double DEFAULT_THRESHOLD = 0.8;

    public record Match(String templateName, int x, int y, int width, int height, double confidence) {
    }

    static {
        org.bytedeco.javacpp.Loader.load(org.bytedeco.opencv.global.opencv_core.class);
    }

    private final double threshold;

    public TemplateMatcher(double threshold) {
        if (threshold < 0.0 || threshold > 1.0) throw new IllegalArgumentException("threshold must be in [0,1]");
        this.threshold = threshold;
    }

    public TemplateMatcher() {
        this(DEFAULT_THRESHOLD);
    }

    public Match match(CapturedFrame frame, CapturedFrame reference, String templateName) {
        if (frame == null) throw new IllegalArgumentException("frame must not be null");
        if (reference == null) return null;
        if (templateName == null || templateName.isBlank()) throw new IllegalArgumentException("templateName must not be blank");
        if (reference.width() > frame.width() || reference.height() > frame.height()) return null;
        try (BytePointer framePtr = new BytePointer(frame.pixels());
             Mat src = new Mat(frame.height(), frame.width(), CV_8UC3, framePtr)) {
            return match(src, frame.width(), frame.height(), reference, templateName);
        }
    }

    /** Matches against an already-allocated source Mat so callers can reuse it across templates. */
    Match match(Mat src, int frameWidth, int frameHeight, CapturedFrame reference, String templateName) {
        if (src == null) throw new IllegalArgumentException("src must not be null");
        if (reference == null) return null;
        if (templateName == null || templateName.isBlank()) throw new IllegalArgumentException("templateName must not be blank");
        if (reference.width() > frameWidth || reference.height() > frameHeight) return null;
        try (BytePointer refPtr = new BytePointer(reference.pixels());
             Mat templ = new Mat(reference.height(), reference.width(), CV_8UC3, refPtr);
             Mat result = new Mat();
             DoublePointer minVal = new DoublePointer(1);
             DoublePointer maxVal = new DoublePointer(1);
             Point minLoc = new Point();
             Point maxLoc = new Point();
             Mat mask = new Mat()) {
            matchTemplate(src, templ, result, TM_CCOEFF_NORMED);
            minMaxLoc(result, minVal, maxVal, minLoc, maxLoc, mask);
            double confidence = maxVal.get(0);
            if (confidence < threshold) return null;
            return new Match(templateName, maxLoc.x(), maxLoc.y(), templ.cols(), templ.rows(), confidence);
        }
    }
}
