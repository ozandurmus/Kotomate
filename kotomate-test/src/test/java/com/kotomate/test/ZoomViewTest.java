package com.kotomate.test;

import com.kotomate.app.ZoomView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZoomViewTest {

    private static final double EPS = 1e-9;

    /** 1920x1080 frame shown on a 960 px wide canvas: half scale at zoom 1. */
    private static ZoomView view() {
        return new ZoomView(1920, 1080, 960);
    }

    @Test
    void fullViewMapsCanvasToFrameByFitScale() {
        ZoomView zv = view();
        assertFalse(zv.isZoomed());
        assertEquals(0.5, zv.scale(), EPS);
        assertEquals(200, zv.toFrameX(100), EPS);
        assertEquals(100, zv.toCanvasY(200), EPS);
    }

    @Test
    void clickZoomCentersOnPointAndRoundTrips() {
        ZoomView zv = view();
        zv.centerOn(960, 540, ZoomView.CLICK_ZOOM);
        assertTrue(zv.isZoomed());
        assertEquals(1920 / ZoomView.CLICK_ZOOM, zv.viewWidth(), EPS);
        // The clicked point is in the middle of the canvas.
        assertEquals(480, zv.toCanvasX(960), EPS);
        assertEquals(270, zv.toCanvasY(540), EPS);
        assertEquals(123.4, zv.toFrameX(zv.toCanvasX(123.4)), EPS);
    }

    @Test
    void zoomNearCornerStaysInsideFrame() {
        ZoomView zv = view();
        // HP bar sits near the top-left corner.
        zv.centerOn(40, 60, ZoomView.CLICK_ZOOM);
        assertEquals(0, zv.originX(), EPS);
        assertEquals(0, zv.originY(), EPS);
        zv.centerOn(1919, 1079, ZoomView.CLICK_ZOOM);
        assertEquals(1920 - zv.viewWidth(), zv.originX(), EPS);
        assertEquals(1080 - zv.viewHeight(), zv.originY(), EPS);
    }

    @Test
    void wheelZoomKeepsPointUnderCursor() {
        ZoomView zv = view();
        zv.centerOn(800, 400, 4);
        double fx = zv.toFrameX(300);
        double fy = zv.toFrameY(200);
        zv.zoomAt(300, 200, zv.zoom() * ZoomView.WHEEL_STEP);
        assertEquals(fx, zv.toFrameX(300), EPS);
        assertEquals(fy, zv.toFrameY(200), EPS);
    }

    @Test
    void zoomIsClampedAndResetReturnsToFullView() {
        ZoomView zv = view();
        zv.zoomAt(10, 10, 1000);
        assertEquals(ZoomView.MAX_ZOOM, zv.zoom(), EPS);
        zv.zoomAt(10, 10, 0.1);
        assertEquals(1.0, zv.zoom(), EPS);
        zv.centerOn(500, 500, 6);
        zv.reset();
        assertFalse(zv.isZoomed());
        assertEquals(0, zv.originX(), EPS);
    }

    @Test
    void snapRoundsToPixelEdgesWithinFrame() {
        ZoomView zv = view();
        zv.centerOn(100, 100, 8); // 4 canvas px per frame px
        int x = zv.snapFrameX(zv.toCanvasX(57.4));
        assertEquals(57, x);
        assertEquals(58, zv.snapFrameX(zv.toCanvasX(57.6)));
        assertEquals(0, zv.snapFrameX(-50));
        assertEquals(1080, view().snapFrameY(10_000));
    }
}
