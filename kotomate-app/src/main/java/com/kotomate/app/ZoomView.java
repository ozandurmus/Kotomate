package com.kotomate.app;

/**
 * Zoom state of a picker canvas that shows a captured frame. Maps canvas pixels to frame pixels
 * and back. Pure math with no JavaFX types, so it can be tested headless.
 *
 * <p>At zoom 1 the whole frame fills the canvas. At zoom z the canvas shows a window of
 * frame size / z whose top-left corner is ({@link #originX()}, {@link #originY()}); the window is
 * always kept inside the frame.
 */
public final class ZoomView {

    /** Zoom applied when the user clicks once on the full-screen view. */
    public static final double CLICK_ZOOM = 6.0;
    public static final double MAX_ZOOM = 16.0;
    /** Zoom factor of one mouse-wheel step. */
    public static final double WHEEL_STEP = 1.25;

    private final double frameW;
    private final double frameH;
    private final double fit;

    private double zoom = 1.0;
    private double ox;
    private double oy;

    /**
     * @param frameW frame width in pixels
     * @param frameH frame height in pixels
     * @param canvasW canvas width; the canvas is assumed to have the frame's aspect ratio
     */
    public ZoomView(double frameW, double frameH, double canvasW) {
        if (frameW <= 0 || frameH <= 0 || canvasW <= 0) {
            throw new IllegalArgumentException("sizes must be positive");
        }
        this.frameW = frameW;
        this.frameH = frameH;
        this.fit = canvasW / frameW;
    }

    public double zoom() {
        return zoom;
    }

    public boolean isZoomed() {
        return zoom > 1.0001;
    }

    /** Canvas pixels per frame pixel. */
    public double scale() {
        return fit * zoom;
    }

    public double originX() {
        return ox;
    }

    public double originY() {
        return oy;
    }

    /** Width of the visible frame window, in frame pixels. */
    public double viewWidth() {
        return frameW / zoom;
    }

    /** Height of the visible frame window, in frame pixels. */
    public double viewHeight() {
        return frameH / zoom;
    }

    public double toFrameX(double canvasX) {
        return ox + canvasX / scale();
    }

    public double toFrameY(double canvasY) {
        return oy + canvasY / scale();
    }

    public double toCanvasX(double frameX) {
        return (frameX - ox) * scale();
    }

    public double toCanvasY(double frameY) {
        return (frameY - oy) * scale();
    }

    /** Frame x under a canvas x, rounded to the nearest pixel edge and kept inside the frame. */
    public int snapFrameX(double canvasX) {
        return (int) Math.round(clamp(toFrameX(canvasX), 0, frameW));
    }

    /** Frame y under a canvas y, rounded to the nearest pixel edge and kept inside the frame. */
    public int snapFrameY(double canvasY) {
        return (int) Math.round(clamp(toFrameY(canvasY), 0, frameH));
    }

    /** Zoom so that the given frame point sits in the middle of the canvas (as far as the edges allow). */
    public void centerOn(double frameX, double frameY, double newZoom) {
        zoom = clamp(newZoom, 1.0, MAX_ZOOM);
        ox = frameX - viewWidth() / 2;
        oy = frameY - viewHeight() / 2;
        clampOrigin();
    }

    /** Change the zoom while the frame point under the canvas point stays where it is (mouse wheel). */
    public void zoomAt(double canvasX, double canvasY, double newZoom) {
        double fx = toFrameX(canvasX);
        double fy = toFrameY(canvasY);
        zoom = clamp(newZoom, 1.0, MAX_ZOOM);
        ox = fx - canvasX / scale();
        oy = fy - canvasY / scale();
        clampOrigin();
    }

    /** Back to the full-frame view. */
    public void reset() {
        zoom = 1.0;
        ox = 0;
        oy = 0;
    }

    private void clampOrigin() {
        ox = clamp(ox, 0, frameW - viewWidth());
        oy = clamp(oy, 0, frameH - viewHeight());
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
