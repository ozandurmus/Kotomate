package com.kotomate.app;

import com.kotomate.core.logging.Log;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.CaptureSource;
import javafx.application.Platform;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.TextInputDialog;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * CalibrationDialog: ekrandan bölge seçip PNG olarak kaydetme.
 * MainWindow'ın üzerine canvas katmanı ekler, mouse drag ile bölge seçer.
 * Onay: Kaydet butonu / Enter. İptal: İptal butonu / Escape.
 */
public final class CalibrationDialog {

    private static final int CANVAS_WIDTH = 700;
    private static final int CANVAS_HEIGHT = 500;
    private static final int MIN_SIZE = 8;

    private final Pane overlay;
    private final Canvas canvas;
    private final GraphicsContext gc;

    private int startX, startY;
    private int endX, endY;
    private boolean dragging;
    private boolean hasSelection;

    private final CaptureSource captureSource;
    private final List<CapturedFrame> referenceFrames;
    private final Consumer<String> onCalibrated;

    private volatile CapturedFrame previewFrame;
    private WritableImage previewImage;

    /** Kalibrasyon sonuçları — seçilen bölge bilgisi. */
    public record CalibrationResult(String name, int x, int y, int width, int height) {
    }

    public CalibrationDialog(Pane parent, CaptureSource captureSource,
                             List<CapturedFrame> referenceFrames,
                             Consumer<String> onCalibrated) {
        this.captureSource = captureSource;
        this.referenceFrames = referenceFrames;
        this.onCalibrated = onCalibrated;

        canvas = new Canvas(CANVAS_WIDTH, CANVAS_HEIGHT);
        canvas.setFocusTraversable(true);
        gc = canvas.getGraphicsContext2D();

        Button saveButton = new Button("Kaydet");
        saveButton.setOnAction(e -> confirmCapture());
        Button cancelButton = new Button("İptal");
        cancelButton.setOnAction(e -> hide());
        HBox buttons = new HBox(8, saveButton, cancelButton);
        buttons.setLayoutX(10);
        buttons.setLayoutY(CANVAS_HEIGHT - 40);

        overlay = new Pane();
        overlay.setStyle("-fx-background-color: rgba(0, 0, 0, 0.3);");
        overlay.setVisible(false);
        overlay.getChildren().add(canvas);
        overlay.getChildren().add(buttons);
        parent.getChildren().add(overlay);

        canvas.setOnMousePressed(e -> {
            canvas.requestFocus();
            startX = clampX((int) e.getX());
            startY = clampY((int) e.getY());
            endX = startX;
            endY = startY;
            dragging = true;
            hasSelection = false;
            redraw(true);
        });

        canvas.setOnMouseDragged(e -> {
            if (!dragging) return;
            endX = clampX((int) e.getX());
            endY = clampY((int) e.getY());
            redraw(true);
        });

        canvas.setOnMouseReleased(e -> {
            if (!dragging) return;
            dragging = false;
            endX = clampX((int) e.getX());
            endY = clampY((int) e.getY());
            hasSelection = true;
            redraw(false);
        });

        canvas.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                confirmCapture();
            } else if (e.getCode() == KeyCode.ESCAPE) {
                hide();
            }
        });
    }

    private static int clampX(int v) {
        return Math.max(0, Math.min(CANVAS_WIDTH, v));
    }

    private static int clampY(int v) {
        return Math.max(0, Math.min(CANVAS_HEIGHT, v));
    }

    /** Overlay'i göster — kalibrasyon modu aktif. Ekran önizlemesi sanal thread'de yakalanır. */
    public void show() {
        // Overlay kendini yakalamasın diye yakalama süresince gizli kalır.
        overlay.setVisible(false);
        resetSelection();
        Thread.ofVirtual().start(() -> {
            try {
                // Gizlenen overlay'in ekrandan kalkması için kısa bekleme.
                Thread.sleep(150);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            }
            CapturedFrame frame = captureSource.capture();
            if (frame == null) {
                Log.error("CalibrationDialog", "Ekran yakalama başarısız");
                return;
            }
            Platform.runLater(() -> {
                previewFrame = frame;
                previewImage = toImage(frame);
                resetSelection();
                redraw(false);
                overlay.setVisible(true);
                canvas.requestFocus();
                Log.info("CalibrationDialog", "Kalibrasyon modu aktif — sürükleyip Enter/Kaydet ile onaylayın");
            });
        });
    }

    /** Overlay'i gizle — kalibrasyon modu son. */
    public void hide() {
        overlay.setVisible(false);
        resetSelection();
    }

    /** Overlay pane'yi döndür. */
    public Pane getOverlay() {
        return overlay;
    }

    private static WritableImage toImage(CapturedFrame frame) {
        WritableImage img = new WritableImage(frame.width(), frame.height());
        byte[] px = frame.pixels();
        var writer = img.getPixelWriter();
        for (int row = 0; row < frame.height(); row++) {
            for (int col = 0; col < frame.width(); col++) {
                int i = (row * frame.width() + col) * 3;
                int argb = 0xFF000000 | ((px[i] & 0xFF) << 16) | ((px[i + 1] & 0xFF) << 8) | (px[i + 2] & 0xFF);
                writer.setArgb(col, row, argb);
            }
        }
        return img;
    }

    /** Arka plan önizlemesini ve mevcut seçimi yeniden çiz. */
    private void redraw(boolean temporary) {
        gc.clearRect(0, 0, canvas.getWidth(), canvas.getHeight());
        if (previewImage != null) {
            gc.drawImage(previewImage, 0, 0, canvas.getWidth(), canvas.getHeight());
        }
        if (!dragging && !hasSelection) return;

        int rx = Math.min(startX, endX);
        int ry = Math.min(startY, endY);
        int rw = Math.abs(endX - startX);
        int rh = Math.abs(endY - startY);

        gc.setStroke(temporary ? Color.LIGHTBLUE : Color.LIMEGREEN);
        gc.setLineWidth(2);
        gc.strokeRect(rx, ry, rw, rh);

        gc.setFont(javafx.scene.text.Font.font(11));
        gc.setFill(Color.WHITE);
        gc.fillText("Region: " + rw + "x" + rh + " @ (" + rx + "," + ry + ")", rx + 5, Math.max(12, ry - 5));
    }

    private void resetSelection() {
        startX = startY = endX = endY = 0;
        dragging = false;
        hasSelection = false;
        if (previewImage != null) {
            redraw(false);
        } else {
            gc.clearRect(0, 0, canvas.getWidth(), canvas.getHeight());
        }
    }

    /** Seçilen bölgeyi doğrula, önizleme frame'inden crop et ve kaydet. */
    private void confirmCapture() {
        CapturedFrame frame = previewFrame;
        if (frame == null || !hasSelection) {
            Log.warn("CalibrationDialog", "Önce bir bölge seçin");
            return;
        }
        int x = Math.min(startX, endX);
        int y = Math.min(startY, endY);
        int w = Math.abs(endX - startX);
        int h = Math.abs(endY - startY);
        if (w < MIN_SIZE || h < MIN_SIZE) {
            Log.warn("CalibrationDialog", "Bölge çok küçük: " + w + "x" + h);
            return;
        }

        // Canvas -> frame-local koordinat (capture offset EKLENMEZ).
        double sx = frame.width() / canvas.getWidth();
        double sy = frame.height() / canvas.getHeight();
        int fx = (int) (x * sx);
        int fy = (int) (y * sy);
        int fw = (int) (w * sx);
        int fh = (int) (h * sy);

        CapturedFrame cropped = cropRegion(frame, fx, fy, fw, fh);
        if (cropped == null) {
            Log.error("CalibrationDialog", "Bölge crop edilemedi: (" + fx + "," + fy + ") " + fw + "x" + fh);
            return;
        }
        Log.info("CalibrationDialog", "Template yakalandı: " + cropped.width() + "x" + cropped.height()
                + " @ (" + fx + "," + fy + ")");

        String name = askForName();
        hide();
        saveFrame(cropped, name);
    }

    /** Seçilen bölgeyi CapturedFrame'den crop et. */
    private CapturedFrame cropRegion(CapturedFrame frame, int x, int y, int w, int h) {
        if (x < 0 || y < 0) return null;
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

    /** Template adını sor (FX thread). */
    private String askForName() {
        TextInputDialog input = new TextInputDialog("new_template");
        input.setTitle("Template Adı");
        input.setHeaderText(null);
        input.setContentText("Template adı (ör: farm_ready, mana_bar):");

        Optional<String> result = input.showAndWait();
        return result.map(String::trim).filter(s -> !s.isBlank() && !s.contains(" ")).orElse("new_template");
    }

    /** PNG'yi sanal thread'de kaydet, referansa ekle, FX thread'de bildir. */
    private void saveFrame(CapturedFrame frame, String name) {
        Thread.ofVirtual().start(() -> {
            try {
                FrameSaver.save(frame, name);
            } catch (IOException e) {
                Log.error("CalibrationDialog", "Kaydetme hatası: " + e.getMessage(), e);
                return;
            }
            try {
                referenceFrames.add(frame);
            } catch (UnsupportedOperationException e) {
                Log.warn("CalibrationDialog", "referenceFrames değiştirilemez, bellek listesine eklenmedi");
            }
            Log.info("CalibrationDialog", "Template kaydedildi: " + name + " (" + frame.width() + "x" + frame.height() + ")");
            if (onCalibrated != null) {
                Platform.runLater(() -> onCalibrated.accept(name));
            }
        });
    }
}
