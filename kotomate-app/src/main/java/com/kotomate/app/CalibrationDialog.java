package com.kotomate.app;

import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.logging.Log;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.CaptureSource;
import javafx.application.Platform;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextInputDialog;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import com.kotomate.vision.RegionCaptureSource;

import java.io.IOException;
import java.util.ArrayList;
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
    /** Smallest height for a picked region: the thin HP/MP bars over the character are only ~6-7 px tall. */
    private static final int MIN_PICK_HEIGHT = 3;
    /** A party name sample must be the name only: a taller box includes bars that change every hit. */
    public static final int MAX_NAME_HEIGHT = 22;
    /** Canvas pixels the mouse must move before a press becomes a drag (otherwise it is a click). */
    private static final double DRAG_THRESHOLD_PX = 5;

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

    /** Ekrandan seçilen bölge: ad, ekran koordinatı, boyut ve kırpılmış görüntü. */
    public record CapturedSelection(String name, int screenX, int screenY, int width, int height,
                                    CapturedFrame crop) {
    }

    /** Yalnızca showForBar / showForMob akışları için (overlay kullanılmaz). */
    public CalibrationDialog(CaptureSource captureSource) {
        this(new Pane(), captureSource, new ArrayList<>(), null);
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

    // ---- Wave 4b: tam ekran önizleme penceresi ile tek tıkla bölge seçimi ------------------------

    /** HP/MP bar bölgesi seç ("hp" veya "mp") — isim sorulmaz. */
    public void showForBar(String barName, Consumer<CapturedSelection> onPicked) {
        openPicker(barName, onPicked);
    }

    /** Canavar isim plakası seç; seçimden sonra canavar adı sorulur. */
    public void showForMob(Consumer<CapturedSelection> onPicked) {
        openPicker(null, onPicked);
    }

    /** A picked point in screen coordinates, the same point in frame coordinates, and the captured frame. */
    public record PointPick(ProfileConfig.Point2D screen, ProfileConfig.Point2D local, CapturedFrame frame) {
    }

    /** Ekran önizlemesinde tek tıkla bir nokta (x, y) seç; RegionCaptureSource ofseti eklenir. */
    public void showForPoint(String title, Consumer<ProfileConfig.Point2D> onPicked) {
        showForPointPick(title, pick -> {
            if (onPicked != null) onPicked.accept(pick.screen());
        });
    }

    /** Like {@link #showForPoint} but also returns the frame the point was picked on (e.g. to learn a sample). */
    public void showForPointPick(String title, Consumer<PointPick> onPicked) {
        captureThen(frame -> buildPointStage(frame, title, onPicked).show());
    }

    private Stage buildPointStage(CapturedFrame frame, String title, Consumer<PointPick> onPicked) {
        double stageW = 1000, stageH = 640;
        try {
            var vb = Screen.getPrimary().getVisualBounds();
            stageW = Math.max(640, vb.getWidth() * 0.8);
            stageH = Math.max(480, vb.getHeight() * 0.8);
        } catch (RuntimeException ignored) {
            // headless — varsayılan 1000x640
        }
        double scale = Math.min((stageW - 20) / frame.width(), (stageH - 80) / frame.height());
        Canvas cv = new Canvas(frame.width() * scale, frame.height() * scale);
        GraphicsContext g = cv.getGraphicsContext2D();
        WritableImage img = toImage(frame);
        ZoomView zv = new ZoomView(frame.width(), frame.height(), cv.getWidth());
        int[] pos = new int[2]; // frame px
        boolean[] has = new boolean[1];
        Label readout = new Label();
        Stage stage = new Stage();
        stage.setTitle(title);

        Runnable redraw = () -> {
            drawFrame(g, cv, img, zv);
            if (!has[0]) {
                readout.setText(zv.isZoomed()
                        ? "Noktayı tıklayarak seçin" + zoomHint(zv)
                        : "Seçmek istediğiniz yere tıklayın, orası büyütülür" + zoomHint(zv));
                return;
            }
            double cx = zv.toCanvasX(pos[0] + 0.5);
            double cy = zv.toCanvasY(pos[1] + 0.5);
            g.setStroke(Color.RED);
            g.setLineWidth(2);
            g.strokeLine(cx - 10, cy, cx + 10, cy);
            g.strokeLine(cx, cy - 10, cx, cy + 10);
            readout.setText("(" + pos[0] + ", " + pos[1] + ")" + zoomHint(zv));
        };
        redraw.run();

        Runnable confirm = () -> {
            if (!has[0]) return;
            int fx = pos[0];
            int fy = pos[1];
            int sx = captureSource instanceof RegionCaptureSource rcs ? rcs.x() + fx : fx;
            int sy = captureSource instanceof RegionCaptureSource rcs ? rcs.y() + fy : fy;
            stage.close();
            if (onPicked != null) {
                onPicked.accept(new PointPick(new ProfileConfig.Point2D(sx, sy), new ProfileConfig.Point2D(fx, fy),
                        frame));
            }
        };
        cv.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.SECONDARY) {
                zv.reset();
                redraw.run();
                return;
            }
            if (e.getButton() != MouseButton.PRIMARY) return;
            if (!zv.isZoomed()) {
                // First click on the full screen only zooms in; the pick happens on the zoomed view.
                zv.centerOn(zv.toFrameX(e.getX()), zv.toFrameY(e.getY()), ZoomView.CLICK_ZOOM);
                redraw.run();
                return;
            }
            pos[0] = (int) Math.min(frame.width() - 1, Math.max(0, Math.floor(zv.toFrameX(e.getX()))));
            pos[1] = (int) Math.min(frame.height() - 1, Math.max(0, Math.floor(zv.toFrameY(e.getY()))));
            has[0] = true;
            redraw.run();
            confirm.run();
        });
        installWheelZoom(cv, zv, redraw);

        Button full = fullViewButton(zv, redraw);
        Button save = new Button("Kaydet");
        save.setDefaultButton(true);
        save.setOnAction(e -> confirm.run());
        Button cancel = new Button("İptal");
        cancel.setCancelButton(true);
        cancel.setOnAction(e -> stage.close());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox bottom = new HBox(10, readout, spacer, full, save, cancel);
        bottom.setAlignment(Pos.CENTER_LEFT);
        bottom.setPadding(new Insets(8, 10, 8, 10));

        BorderPane rootPane = new BorderPane();
        rootPane.setCenter(new StackPane(cv));
        rootPane.setBottom(bottom);
        Scene scene = new Scene(rootPane, stageW, stageH);
        scene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) confirm.run();
            else if (e.getCode() == KeyCode.ESCAPE) stage.close();
        });
        stage.setScene(scene);
        return stage;
    }

    /** Draw the visible part of the frame; pixels stay sharp when zoomed in. */
    private static void drawFrame(GraphicsContext g, Canvas cv, WritableImage img, ZoomView zv) {
        g.clearRect(0, 0, cv.getWidth(), cv.getHeight());
        g.setImageSmoothing(!zv.isZoomed());
        g.drawImage(img, zv.originX(), zv.originY(), zv.viewWidth(), zv.viewHeight(),
                0, 0, cv.getWidth(), cv.getHeight());
    }

    private static String zoomHint(ZoomView zv) {
        return zv.isZoomed()
                ? "   ·   ×" + Math.round(zv.zoom()) + "  (tekerlek: yakınlaştır/uzaklaştır, sağ tık: tam ekran)"
                : "";
    }

    private static void installWheelZoom(Canvas cv, ZoomView zv, Runnable redraw) {
        cv.setOnScroll(e -> {
            if (e.getDeltaY() == 0) return;
            double factor = e.getDeltaY() > 0 ? ZoomView.WHEEL_STEP : 1 / ZoomView.WHEEL_STEP;
            zv.zoomAt(e.getX(), e.getY(), zv.zoom() * factor);
            redraw.run();
            e.consume();
        });
    }

    private static Button fullViewButton(ZoomView zv, Runnable redraw) {
        Button full = new Button("Tam Ekran");
        full.setOnAction(e -> {
            zv.reset();
            redraw.run();
        });
        return full;
    }

    private void openPicker(String fixedName, Consumer<CapturedSelection> onPicked) {
        captureThen(captured -> buildPickerStage(captured, fixedName, onPicked).show());
    }

    private void captureThen(Consumer<CapturedFrame> onFrame) {
        // Açık tüm pencereleri yakalama süresince şeffaflaştır (kendimizi yakalamayalım).
        List<Window> hidden = new ArrayList<>();
        List<Double> opacities = new ArrayList<>();
        Runnable hide = () -> {
            for (Window w : new ArrayList<>(Window.getWindows())) {
                if (!w.isShowing()) continue;
                hidden.add(w);
                opacities.add(w.getOpacity());
                w.setOpacity(0);
            }
        };
        Runnable restore = () -> {
            for (int i = 0; i < hidden.size(); i++) hidden.get(i).setOpacity(opacities.get(i));
        };
        if (Platform.isFxApplicationThread()) hide.run();
        else Platform.runLater(hide);

        Thread.ofVirtual().start(() -> {
            CapturedFrame frame = null;
            try {
                Thread.sleep(350);
                frame = captureSource.capture();
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
            CapturedFrame captured = frame;
            Platform.runLater(() -> {
                restore.run();
                if (captured == null) {
                    Log.error("CalibrationDialog", "Ekran yakalama başarısız");
                    return;
                }
                onFrame.accept(captured);
            });
        });
    }

    private Stage buildPickerStage(CapturedFrame frame, String fixedName, Consumer<CapturedSelection> onPicked) {
        double stageW = 1000, stageH = 640;
        try {
            var vb = Screen.getPrimary().getVisualBounds();
            stageW = Math.max(640, vb.getWidth() * 0.8);
            stageH = Math.max(480, vb.getHeight() * 0.8);
        } catch (RuntimeException ignored) {
            // headless — varsayılan 1000x640
        }
        double canvasMaxW = stageW - 20, canvasMaxH = stageH - 80;
        double scale = Math.min(canvasMaxW / frame.width(), canvasMaxH / frame.height());
        Canvas cv = new Canvas(frame.width() * scale, frame.height() * scale);
        GraphicsContext g = cv.getGraphicsContext2D();
        WritableImage img = toImage(frame);
        ZoomView zv = new ZoomView(frame.width(), frame.height(), cv.getWidth());
        int[] sel = new int[4]; // x0,y0,x1,y1 (frame px, pixel edges)
        boolean[] has = new boolean[1];
        double[] press = new double[2]; // canvas px where the button went down
        boolean[] pending = new boolean[1]; // pressed, not yet dragged
        boolean[] selecting = new boolean[1];

        Label readout = new Label();
        Runnable redraw = () -> {
            drawFrame(g, cv, img, zv);
            if (!has[0]) {
                readout.setText(zv.isZoomed()
                        ? "Sürükleyerek bölgeyi seçin" + zoomHint(zv)
                        : "Seçmek istediğiniz yere tıklayın, orası büyütülür (büyük alanı doğrudan sürükleyin)"
                                + zoomHint(zv));
                return;
            }
            int rx = Math.min(sel[0], sel[2]), ry = Math.min(sel[1], sel[3]);
            int rw = Math.abs(sel[2] - sel[0]), rh = Math.abs(sel[3] - sel[1]);
            g.setStroke(Color.LIMEGREEN);
            g.setLineWidth(2);
            g.strokeRect(zv.toCanvasX(rx), zv.toCanvasY(ry), rw * zv.scale(), rh * zv.scale());
            readout.setText(rw + "×" + rh + " @ (" + rx + "," + ry + ")" + zoomHint(zv));
        };
        redraw.run();

        Stage stage = new Stage();
        stage.setTitle(fixedName == null ? "Canavar İsmi Seç"
                : "koordinat".equals(fixedName) ? "Koordinat Yazısını Seç (sadece sayıları çevreleyin, örn. 637, 105)"
                : "chat".equals(fixedName) ? "Chat Bölgesi Seç"
                : "party".equals(fixedName) ? "Parti Listesi Bölgesi Seç (tüm isimleri kapsayın)"
                : "isim".equals(fixedName) ? "Parti Listesinde İsmi Seç (sadece yazıyı çevreleyin)"
                : fixedName.toUpperCase(java.util.Locale.ROOT) + " Barı Seç");
        Runnable confirm = () -> {
            if (!has[0]) return;
            int fx = Math.min(sel[0], sel[2]);
            int fy = Math.min(sel[1], sel[3]);
            int fw = Math.abs(sel[2] - sel[0]);
            int fh = Math.abs(sel[3] - sel[1]);
            if ("isim".equals(fixedName) && fh > MAX_NAME_HEIGHT) {
                readout.setText("Sadece ismin yazısını seçin (barları ve ikonu dışarıda bırakın): " + fw + "×" + fh);
                return;
            }
            if (fw < MIN_SIZE || fh < MIN_PICK_HEIGHT) {
                readout.setText("Bölge çok küçük: " + fw + "×" + fh);
                return;
            }
            CapturedFrame crop = cropRegion(frame, fx, fy, fw, fh);
            if (crop == null) {
                readout.setText("Bölge geçersiz");
                return;
            }
            String name = fixedName;
            if (name == null) {
                TextInputDialog input = new TextInputDialog("Apostle");
                input.setTitle("Canavar Adı");
                input.setHeaderText(null);
                input.setContentText("Canavar adı (ör: Apostle):");
                input.initOwner(stage);
                Optional<String> r = input.showAndWait().map(String::trim).filter(x -> !x.isBlank());
                if (r.isEmpty()) return;
                name = r.get();
            }
            int sx = captureSource instanceof RegionCaptureSource rcs ? rcs.x() + fx : fx;
            int sy = captureSource instanceof RegionCaptureSource rcs ? rcs.y() + fy : fy;
            stage.close();
            if (onPicked != null) onPicked.accept(new CapturedSelection(name, sx, sy, crop.width(), crop.height(), crop));
        };

        cv.setOnMousePressed(e -> {
            if (e.getButton() == MouseButton.SECONDARY) {
                zv.reset();
                pending[0] = selecting[0] = false;
                redraw.run();
                return;
            }
            if (e.getButton() != MouseButton.PRIMARY) return;
            press[0] = e.getX();
            press[1] = e.getY();
            pending[0] = true;
            selecting[0] = false;
        });
        cv.setOnMouseDragged(e -> {
            if (pending[0] && Math.hypot(e.getX() - press[0], e.getY() - press[1]) >= DRAG_THRESHOLD_PX) {
                // A real drag starts a new selection from where the button went down.
                pending[0] = false;
                selecting[0] = true;
                sel[0] = zv.snapFrameX(press[0]);
                sel[1] = zv.snapFrameY(press[1]);
                has[0] = true;
            }
            if (!selecting[0]) return;
            sel[2] = zv.snapFrameX(e.getX());
            sel[3] = zv.snapFrameY(e.getY());
            redraw.run();
        });
        cv.setOnMouseReleased(e -> {
            if (e.getButton() != MouseButton.PRIMARY) return;
            if (pending[0] && !zv.isZoomed()) {
                // A plain click on the full screen zooms in around that spot.
                zv.centerOn(zv.toFrameX(press[0]), zv.toFrameY(press[1]), ZoomView.CLICK_ZOOM);
                redraw.run();
            }
            pending[0] = false;
            selecting[0] = false;
        });
        installWheelZoom(cv, zv, redraw);

        Button full = fullViewButton(zv, redraw);
        Button save = new Button("Kaydet");
        save.setDefaultButton(true);
        save.setOnAction(e -> confirm.run());
        Button cancel = new Button("İptal");
        cancel.setCancelButton(true);
        cancel.setOnAction(e -> stage.close());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox bottom = new HBox(10, readout, spacer, full, save, cancel);
        bottom.setAlignment(Pos.CENTER_LEFT);
        bottom.setPadding(new Insets(8, 10, 8, 10));

        BorderPane rootPane = new BorderPane();
        rootPane.setCenter(new StackPane(cv));
        rootPane.setBottom(bottom);
        Scene scene = new Scene(rootPane, stageW, stageH);
        scene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) confirm.run();
            else if (e.getCode() == KeyCode.ESCAPE) stage.close();
        });
        stage.setScene(scene);
        return stage;
    }
}
