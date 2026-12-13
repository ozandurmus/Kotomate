package com.kotomate.app.map;

import com.kotomate.app.AppContext;
import com.kotomate.core.logging.Log;
import com.kotomate.core.nav.Coord;
import com.kotomate.core.nav.Route;
import com.kotomate.core.nav.RouteRecorder;
import com.kotomate.core.nav.RouteStore;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.Image;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Live zone map: the zone's background image (the user's own capture of the in-game map, if present), calibrated to
 * game coordinates with two reference points, and on top the named places (NPC blue, monsters red, bosses purple),
 * the recorded routes and the player's live position read from the coordinate text. The position is read on a
 * virtual thread a few times a second while the window is open; all drawing happens on the FX thread.
 */
public final class MapWindow {
    static final long POLL_MS = 300;
    static final double PLAIN_CANVAS = 900;
    static final int PLAIN_SIZE = 1024;
    /** Recording: a new waypoint every 3 units; readings faster than 10 units/s are misreads (walk is ~4.3). */
    static final double RECORD_MIN_STEP = 3;
    static final double RECORD_MAX_SPEED = 10;

    private final AppContext ctx;
    private final ZoneMaps maps = ZoneMaps.openDefault();
    private final Stage stage = new Stage();
    private final Canvas canvas = new Canvas(PLAIN_CANVAS, PLAIN_CANVAS);
    private final ComboBox<String> zone = new ComboBox<>();
    private final Label status = new Label();
    private final CheckBox showMobs = new CheckBox("Moblar");
    private final CheckBox showLabels = new CheckBox("İsimler");
    private final List<Coord> trail = new ArrayList<>();
    private Image background;
    private MapCalibration calib;
    private boolean calibrated;
    private List<MapPoint> points = List.of();
    private List<Route> routes = List.of();
    private Coord player;
    private MapCalibration.Ref pendingRef;
    private volatile boolean polling;
    private final ToggleButton record = new ToggleButton("Rota kaydet");
    /** Non-null while recording; fed from the poll thread (RouteRecorder is synchronized). */
    private volatile RouteRecorder recorder;
    private String recordBase;

    public MapWindow(AppContext ctx) {
        this.ctx = ctx;
        stage.setTitle("Kotomate · Harita");
        showMobs.setSelected(true);
        showLabels.setSelected(true);
        showMobs.setOnAction(e -> draw());
        showLabels.setOnAction(e -> draw());
        zone.setOnAction(e -> loadZone(zone.getValue()));
        Button reload = new Button("Yenile");
        reload.setOnAction(e -> {
            refreshZones();
            loadZone(zone.getValue());
        });
        Button calibrate = new Button("Kalibre et (2 nokta)");
        calibrate.setOnAction(e -> {
            pendingRef = null;
            calibrating = true;
            status.setText("Kalibrasyon: haritada koordinatını bildiğin 1. noktaya tıkla");
        });
        record.setOnAction(e -> {
            if (record.isSelected()) startRecording();
            else stopRecording();
        });
        Button savePoint = new Button("Noktayı kaydet");
        savePoint.setOnAction(e -> savePoint());
        canvas.setOnMouseClicked(e -> onClick(e.getX(), e.getY()));
        canvas.setOnMouseMoved(e -> {
            if (calib != null && !calibrating) {
                status.setText("İmleç: " + calib.toGame(e.getX(), e.getY()).format()
                        + (calibrated ? "" : " (kalibre değil, tahmini)"));
            }
        });
        HBox top = new HBox(8, new Label("Bölge"), zone, reload, calibrate, record, savePoint, showMobs,
                showLabels);
        top.setAlignment(Pos.CENTER_LEFT);
        top.setPadding(new Insets(8));
        BorderPane root = new BorderPane(new ScrollPane(canvas));
        root.setTop(top);
        status.setPadding(new Insets(6, 8, 6, 8));
        root.setBottom(status);
        stage.setScene(new Scene(root, 960, 1000));
        stage.setOnHidden(e -> {
            polling = false;
            if (record.isSelected()) {
                record.setSelected(false);
                stopRecording();
            }
        });
        refreshZones();
    }

    private boolean calibrating;

    public void show() {
        stage.show();
        stage.toFront();
        if (!polling) {
            polling = true;
            Thread.ofVirtual().name("map-poll").start(this::poll);
        }
    }

    private void poll() {
        while (polling) {
            Optional<Coord> c = ctx.readPlayerCoord();
            RouteRecorder rec = recorder;
            if (rec != null) rec.offer(c.orElse(null), System.currentTimeMillis());
            Platform.runLater(() -> {
                Coord now = c.orElse(null);
                if (now != null && (trail.isEmpty() || !trail.getLast().equals(now))) {
                    trail.add(now);
                    if (trail.size() > 2_000) trail.removeFirst();
                }
                if (now != null || player != null) {
                    player = now;
                    draw();
                }
            });
            try {
                Thread.sleep(POLL_MS);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void refreshZones() {
        try {
            List<String> z = maps.zones();
            String keep = zone.getValue();
            zone.getItems().setAll(z);
            if (keep != null && z.contains(keep)) zone.setValue(keep);
            else if (!z.isEmpty()) zone.setValue(z.getFirst());
            if (z.isEmpty()) status.setText("Harita dosyası yok: " + maps.dir());
        } catch (Exception e) {
            status.setText("Harita klasörü okunamadı: " + e.getMessage());
        }
    }

    private void loadZone(String z) {
        if (z == null) return;
        background = null;
        calib = null;
        calibrated = false;
        points = List.of();
        StringBuilder msg = new StringBuilder();
        try {
            try (InputStream in = maps.open(ZoneMaps.backgroundName(z))) {
                if (in != null) background = new Image(in);
                else msg.append("arka plan yok (").append(maps.background(z)).append(") · ");
            }
            calib = maps.loadCalibration(z);
            calibrated = calib != null;
            int[] skipped = {0};
            points = maps.loadPoints(z, skipped);
            if (!points.isEmpty()) {
                msg.append(points.size()).append(" nokta (").append(maps.source(ZoneMaps.pointsName(z))).append(")");
                if (skipped[0] > 0) msg.append(" (").append(skipped[0]).append(" satır okunamadı)");
                msg.append(" · ");
            }
            routes = RouteStore.openDefault().loadAll();
            msg.append(routes.size()).append(" rota");
        } catch (Exception e) {
            msg.append("yükleme hatası: ").append(e.getMessage());
            Log.warn("MapWindow", "Harita yüklenemedi: " + e.getMessage());
        }
        double w = background != null ? background.getWidth() : PLAIN_CANVAS;
        double h = background != null ? background.getHeight() : PLAIN_CANVAS;
        canvas.setWidth(w);
        canvas.setHeight(h);
        if (calib == null) calib = MapCalibration.plain(PLAIN_SIZE, Math.min(w, h));
        if (!calibrated) msg.append(" · kalibre değil (tahmini yerleşim)");
        status.setText(msg.toString());
        draw();
    }

    private void startRecording() {
        TextInputDialog d = new TextInputDialog(recordBase != null ? recordBase
                : com.kotomate.core.config.ProfileConfig.RouteConfig.DEFAULT_ROUTE);
        d.setTitle("Rota kaydet");
        d.setHeaderText("Rota adı (harf, rakam, - ve _). Aynı ada tekrar kaydedersen ad_2, ad_3 olarak eklenir.");
        Optional<String> in = d.showAndWait();
        if (in.isEmpty() || !Route.isValidName(in.get().trim())) {
            record.setSelected(false);
            status.setText(in.isEmpty() ? "Kayıt iptal" : "Geçersiz rota adı: " + in.get());
            return;
        }
        recordBase = in.get().trim();
        recorder = new RouteRecorder(RECORD_MIN_STEP, RECORD_MAX_SPEED);
        record.setText("Kaydı bitir");
        status.setText("Rota kaydediliyor: " + recordBase + " · yürü, bitince \"Kaydı bitir\"");
        show();
    }

    private void stopRecording() {
        RouteRecorder rec = recorder;
        recorder = null;
        record.setText("Rota kaydet");
        if (rec == null) return;
        rec.finish();
        if (rec.points().size() < 2) {
            status.setText("Rota kaydedilmedi: yeterli koordinat okunamadı (" + rec.points().size() + " nokta)");
            return;
        }
        try {
            RouteStore store = RouteStore.openDefault();
            String name = store.nextVariantName(recordBase);
            store.save(rec.toRoute(name, zone.getValue()));
            routes = store.loadAll();
            status.setText("Rota kaydedildi: " + name + " · " + rec.points().size() + " nokta"
                    + (rec.dropped() > 0 ? " · " + rec.dropped() + " hatalı okuma atlandı" : ""));
            draw();
        } catch (Exception e) {
            status.setText("Rota kaydedilemedi: " + e.getMessage());
            Log.warn("MapWindow", "Rota kaydedilemedi: " + e.getMessage());
        }
    }

    private void savePoint() {
        Coord at = player;
        if (at == null) {
            status.setText("Koordinat okunamıyor; oyun açık ve koordinat görünür olmalı");
            return;
        }
        if (zone.getValue() == null) {
            status.setText("Önce bölge seç");
            return;
        }
        TextInputDialog d = new TextInputDialog();
        d.setTitle("Noktayı kaydet");
        d.setHeaderText("Bu noktanın adı (" + at.format() + "), ör. Ardin tamir");
        Optional<String> name = d.showAndWait();
        if (name.isEmpty() || name.get().isBlank()) return;
        ChoiceDialog<MapPoint.Type> t = new ChoiceDialog<>(MapPoint.Type.NPC, MapPoint.Type.values());
        t.setTitle("Noktayı kaydet");
        t.setHeaderText("Tür");
        Optional<MapPoint.Type> type = t.showAndWait();
        if (type.isEmpty()) return;
        try {
            maps.appendPoint(zone.getValue(), type.get(), name.get().trim(), "oyunda kaydedildi", at);
            loadZone(zone.getValue());
            status.setText("Nokta kaydedildi: " + name.get().trim() + " " + at.format());
        } catch (Exception e) {
            status.setText("Nokta kaydedilemedi: " + e.getMessage());
        }
    }

    private void onClick(double x, double y) {
        if (!calibrating) return;
        TextInputDialog d = new TextInputDialog(player != null ? player.format() : "");
        d.setTitle("Kalibrasyon");
        d.setHeaderText("Tıkladığın yerin oyun koordinatı (x, y)");
        Optional<String> in = d.showAndWait();
        if (in.isEmpty()) {
            calibrating = false;
            status.setText("Kalibrasyon iptal");
            return;
        }
        Coord g;
        try {
            g = Coord.parse(in.get());
        } catch (IllegalArgumentException e) {
            status.setText("Geçersiz koordinat: " + in.get());
            return;
        }
        MapCalibration.Ref ref = new MapCalibration.Ref(x, y, g);
        if (pendingRef == null) {
            pendingRef = ref;
            status.setText("Kalibrasyon: şimdi 2. noktaya tıkla (x ve y farklı olsun)");
            return;
        }
        try {
            MapCalibration c = new MapCalibration(pendingRef, ref);
            c.save(maps.calibration(zone.getValue()));
            calib = c;
            calibrated = true;
            status.setText("Kalibrasyon kaydedildi");
        } catch (Exception e) {
            status.setText("Kalibrasyon olmadı: " + e.getMessage());
        }
        pendingRef = null;
        calibrating = false;
        draw();
    }

    private void draw() {
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.setFill(Color.web("#1d2125"));
        g.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());
        if (background != null) g.drawImage(background, 0, 0);
        if (calib == null) return;
        // Recorded routes.
        g.setStroke(Color.web("#4caf50"));
        g.setLineWidth(2);
        for (Route r : routes) {
            var wp = r.waypoints();
            for (int i = 1; i < wp.size(); i++) {
                double[] a = calib.toPixel(wp.get(i - 1)), b = calib.toPixel(wp.get(i));
                g.strokeLine(a[0], a[1], b[0], b[1]);
            }
        }
        // Named places.
        for (MapPoint p : points) {
            if (p.type() == MapPoint.Type.MOB && !showMobs.isSelected()) continue;
            Color c = switch (p.type()) {
                case NPC -> Color.web("#2f7bff");
                case MOB -> Color.web("#e53935");
                case BOSS -> Color.web("#9c27b0");
                case OTHER -> Color.GRAY;
            };
            double[] xy = calib.toPixel(p.at());
            double r = p.type() == MapPoint.Type.BOSS ? 6 : 4;
            g.setFill(c);
            g.fillOval(xy[0] - r, xy[1] - r, 2 * r, 2 * r);
            if (showLabels.isSelected() && p.type() != MapPoint.Type.MOB) {
                g.setFill(Color.WHITE);
                g.fillText(p.name(), xy[0] + 7, xy[1] + 4);
            }
        }
        // Where the player has been and is now.
        g.setFill(Color.web("#ffeb3b", 0.6));
        for (Coord c : trail) {
            double[] xy = calib.toPixel(c);
            g.fillRect(xy[0] - 1, xy[1] - 1, 2, 2);
        }
        if (player != null) {
            double[] xy = calib.toPixel(player);
            g.setFill(Color.web("#ffeb3b"));
            g.fillOval(xy[0] - 6, xy[1] - 6, 12, 12);
            g.setStroke(Color.BLACK);
            g.setLineWidth(1.5);
            g.strokeOval(xy[0] - 6, xy[1] - 6, 12, 12);
            g.setFill(Color.WHITE);
            g.fillText(player.format(), xy[0] + 9, xy[1] - 8);
        }
    }
}
