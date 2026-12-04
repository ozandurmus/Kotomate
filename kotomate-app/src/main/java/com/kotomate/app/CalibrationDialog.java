package com.kotomate.app;

import com.kotomate.core.logging.Log;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.CaptureSource;
import com.kotomate.vision.RegionCaptureSource;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * CalibrationDialog: ekrandan bölge seçip PNG olarak kaydetme.
 * MainWindow'ın üzerine canvas katmanı ekler, mouse drag ile bölge seçer.
 */
public final class CalibrationDialog {

    private final Pane overlay;
    private final Canvas canvas;
    private final GraphicsContext gc;

    private int startX, startY;
    private int endX, endY;
    private boolean dragging;

    private final CaptureSource captureSource;
    private final List<CapturedFrame> referenceFrames;
    private final Consumer<String> onCalibrated;
    private final int captureOffsetX, captureOffsetY;

    /** Kalibrasyon sonuçları — seçilen bölge bilgisi. */
    public record CalibrationResult(String name, int x, int y, int width, int height) {
    }

    public CalibrationDialog(Pane parent, CaptureSource captureSource,
                             List<CapturedFrame> referenceFrames,
                             Consumer<String> onCalibrated) {
        this.captureSource = captureSource;
        this.referenceFrames = referenceFrames;
        this.onCalibrated = onCalibrated;

        int width = (captureSource instanceof RegionCaptureSource rcs) ? rcs.width() : 960;
        int height = (captureSource instanceof RegionCaptureSource rcs) ? rcs.height() : 540;
        this.captureOffsetX = (captureSource instanceof RegionCaptureSource rcs) ? rcs.x() : 200;
        this.captureOffsetY = (captureSource instanceof RegionCaptureSource rcs) ? rcs.y() : 100;

        // Canvas — pane boyutlarına eşit
        canvas = new Canvas(700, 500);
        gc = canvas.getGraphicsContext2D();
        overlay = new Pane(canvas);
        overlay.setStyle("-fx-background-color: rgba(0, 0, 0, 0.3);");
        overlay.setVisible(false);

        // Mouse event handlers
        canvas.setOnMousePressed(e -> {
            startX = (int) e.getX();
            startY = (int) e.getY();
            dragging = true;
            gc.strokeRect(startX, startY, 0, 0);
        });

        canvas.setOnMouseDragged(e -> {
            if (!dragging) return;
            drawSelection((int) e.getX(), (int) e.getY());
        });

        canvas.setOnMouseReleased(e -> {
            if (!dragging) return;
            dragging = false;
            endX = (int) e.getX();
            endY = (int) e.getY();
            drawFinalSelection();
        });

        canvas.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2 && startX > 0) {
                confirmCapture();
            }
        });

        overlay.getChildren().add(canvas);
    }

    /** Overlay'i göster — kalibrasyon modu aktif. */
    public void show() {
        overlay.setVisible(true);
        clearCanvas();
        Log.info("CalibrationDialog", "Kalibrasyon modu aktif — canvas üzerine tıklayıp sürükleyin");
    }

    /** Overlay'i gizle — kalibrasyon modu son. */
    public void hide() {
        overlay.setVisible(false);
        clearCanvas();
    }

    /** Overlay pane'yi döndür — MainWindow'a eklenir. */
    public Pane getOverlay() {
        return overlay;
    }

    /** Seçim alanını çiz — anlık güncelleme. */
    private void drawSelection(int mouseX, int mouseY) {
        drawSelectionRect(startX, startY, mouseX, mouseY, true);
    }

    /** Son seçim alanını çiz — kalıcı yeşil çizgi. */
    private void drawFinalSelection() {
        drawSelectionRect(startX, startY, endX, endY, false);
    }

    /** Seçim dikdörtgenini çiz. */
    private void drawSelectionRect(int x1, int y1, int x2, int y2, boolean temporary) {
        int rx = Math.min(x1, x2);
        int ry = Math.min(y1, y2);
        int rw = Math.abs(x2 - x1);
        int rh = Math.abs(y2 - y1);

        gc.setStroke(temporary ? Color.LIGHTBLUE : Color.LIMEGREEN);
        gc.setLineWidth(2);
        gc.strokeRect(rx, ry, rw, rh);

        // Etiket
        gc.setFont(javafx.scene.text.Font.font(11));
        gc.setFill(Color.WHITE);
        String label = "Region: " + rw + "x" + rh + " @ (" + rx + "," + ry + ")";
        gc.fillText(label, rx + 5, ry - 5);
    }

    /** Canvas'ı temizle. */
    private void clearCanvas() {
        gc.clearRect(0, 0, canvas.getWidth(), canvas.getHeight());
        startX = startY = endX = endY = 0;
    }

    /** Seçilen bölgeyi doğrula ve yakala. */
    private void confirmCapture() {
        int x1 = Math.min(startX, endX);
        int y1 = Math.min(startY, endY);
        int x2 = Math.max(startX, endX);
        int y2 = Math.max(startY, endY);

        int w = x2 - x1;
        int h = y2 - y1;
        if (w < 8 || h < 8) {
            Log.warn("CalibrationDialog", "Bölge çok küçük: " + w + "x" + h);
            return;
        }

        // Canvas koordinatını CaptureSource koordinatına çevir
        canvasToCapture(x1, y1, w, h);
        clearCanvas();
    }

    /** Canvas koordinatını CaptureSource bölge koordinatına dönüştür. */
    private void canvasToCapture(int ux, int uy, int uw, int uh) {
        int cw = 700, ch = 500;
        double scaleX = (double) (captureSource instanceof RegionCaptureSource rcs ? rcs.width() : 960) / cw;
        double scaleY = (captureSource instanceof RegionCaptureSource rcs ? rcs.height() : 540) / (double) ch;

        int cx = captureOffsetX + (int) (ux * scaleX);
        int cy = captureOffsetY + (int) (uy * scaleY);
        int cw2 = (int) (uw * scaleX);
        int ch2 = (int) (uh * scaleY);

        // Yakala
        CapturedFrame frame = captureSource.capture();
        if (frame == null) {
            Log.error("CalibrationDialog", "Ekran yakalama başarısız");
            return;
        }

        // Alt bölgeyi çıkar
        CapturedFrame cropped = cropRegion(frame, cx, cy, Math.min(cw2, frame.width() - cx), Math.min(ch2, frame.height() - cy));
        if (cropped == null) {
            Log.error("CalibrationDialog", "Bölge crop edilemedi: (" + cx + "," + cy + ") " + cw2 + "x" + ch2);
            return;
        }

        Log.info("CalibrationDialog", "Template yakalandı: " + cw2 + "x" + ch2 + " @ (" + cx + "," + cy + ")");

        // İsim sor — kullanıcıdan al
        askForName(cropped, cx, cy, cw2, ch2);
    }

    /** Seçilen bölgeyi CapturedFrame'den crop et. */
    private CapturedFrame cropRegion(CapturedFrame frame, int x, int y, int w, int h) {
        // Bounds kontrolü
        int maxW = Math.min(w, frame.width() - x);
        int maxH = Math.min(h, frame.height() - y);
        if (maxW <= 0 || maxH <= 0) return null;

        byte[] cropped = new byte[maxW * maxH * 3];
        for (int row = 0; row < maxH; row++) {
            System.arraycopy(frame.pixels(), (y + row) * frame.width() * 3 + x * 3,
                    cropped, row * maxW * 3, maxW * 3);
        }
        return new CapturedFrame(maxW, maxH, System.currentTimeMillis(), cropped);
    }

    /** Kalibrasyon için isim sor — basit TextField + Onay dialogu. */
    private void askForName(CapturedFrame frame, int x, int y, int w, int h) {
        // JavaFX'te basit Alert ile isim alma
        javafx.scene.control.Alert alert = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.INFORMATION);
        alert.setTitle("Kalibrasyon");
        alert.setHeaderText("Template kaydedildi: " + w + "x" + h + " @ (" + x + "," + y + ")");
        alert.setContentText("İsim girin (ör: farm_ready, mana_bar, enemy_marker):");

        javafx.scene.control.TextInputDialog input = new javafx.scene.control.TextInputDialog("new_template");
        input.setTitle("Template Adı");
        input.setHeaderText(null);
        input.setContentText("Template adı:");

        Optional<String> result = input.showAndWait();
        String name = result.filter(s -> !s.isBlank() && !s.contains(" ")).map(String::trim).orElse("new_template");

        saveFrame(frame, name);
    }

    /** CapturedFrame'i PNG olarak resources/templates/ altına kaydet. */
    private void saveFrame(CapturedFrame frame, String name) {
        try {
            FrameSaver.save(frame, name);
            referenceFrames.add(frame);
            Log.info("CalibrationDialog", "Template kaydedildi: " + name + " (" + frame.width() + "x" + frame.height() + ")");

            // Callback — MainWindow'a bildirim
            if (onCalibrated != null) {
                onCalibrated.accept(name);
            }
        } catch (IOException e) {
            Log.error("CalibrationDialog", "Kaydetme hatası: " + e.getMessage(), e);
        }
    }
}
