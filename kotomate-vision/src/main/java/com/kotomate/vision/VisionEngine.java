package com.kotomate.vision;

import java.util.ArrayList;
import java.util.List;

/**
 * VisionEngine: tüm görüntü analiz araçlarını tek arayüzde toplar.
 * MainWorker tarafından her yakalama döngüsünde çağrılır.
 */
public final class VisionEngine {

    /** Bar veya şablon için bölge tanımı. */
    public record Region(int x, int y, int width, int height) {
        public Region {
            if (width <= 0 || height <= 0) throw new IllegalArgumentException("boyutlar pozitif olmalı");
        }
    }

    /** Şablon referansı (isim + genişlik + yükseklik). */
    public record TemplateDef(String name, int width, int height) {
        public TemplateDef {
            if (name == null || name.isBlank()) throw new IllegalArgumentException("name boş olamaz");
            if (width <= 0 || height <= 0) throw new IllegalArgumentException("boyutlar pozitif olmalı");
        }
    }

    /** Kotomate tarafından üretilen tek bir "vuruş" eventi. */
    public record VisionHit(String name, int x, int y, int width, int height, double confidence) {
    }

    private final TemplateMatcher templateMatcher;
    private final BarReader barReader;
    private final List<AnchorMatcher> anchors;
    private final List<TemplateDef> templates;
    private Region barRegion;

    public VisionEngine() {
        this(new ArrayList<>(), List.of());
    }

    public VisionEngine(List<AnchorMatcher> anchors, List<TemplateDef> templates) {
        this.anchors = anchors;
        this.templates = templates;
        this.templateMatcher = new TemplateMatcher(0.8);
        this.barReader = new BarReader();
    }

    /**
     * Bölge bilgisiyle analiz — bar okuma bölgesi de belirlenir.
     */
    public double analyze(CapturedFrame frame, Region barRegion, List<CapturedFrame> referenceFrames) {
        if (frame == null) throw new IllegalArgumentException("frame null olamaz");

        this.barRegion = barRegion;
        double barRatio = barRegion != null ? barReader.read(frame, barRegion.x(), barRegion.y(), barRegion.width(), barRegion.height()) : 1.0;
        checkAnchors(frame);
        matchTemplates(frame, referenceFrames);

        return barRatio;
    }

    /**
     * Basit analiz — referans frame'leri kullanır, bar bölge info'sundan çıkar.
     */
    public double analyze(CapturedFrame frame, List<CapturedFrame> referenceFrames) {
        return analyze(frame, null, referenceFrames);
    }

    /**
     * Bar okuma — belirgin bölgeyi tarar, doluluk oranını döner.
     */
    public double readBar(CapturedFrame frame, int x, int y, int width, int height) {
        return barReader.read(frame, x, y, width, height);
    }

    /**
     * Tüm anchor'ları tarar — eşleşenleri döner.
     */
    public List<AnchorMatcher.AnchorStats> checkAnchors(CapturedFrame frame) {
        List<AnchorMatcher.AnchorStats> hit = new ArrayList<>();
        for (AnchorMatcher a : anchors) {
            AnchorMatcher.AnchorStats stats = a.stats(frame);
            if (stats.pixelCount() > 0) {
                hit.add(stats);
            }
        }
        return hit;
    }

    /**
     * Şablon eşleme — tüm referansları tarar, eşleşenleri döner.
     */
    public List<TemplateMatcher.Match> matchTemplates(CapturedFrame frame, List<CapturedFrame> referenceFrames) {
        List<TemplateMatcher.Match> matches = new ArrayList<>();
        if (referenceFrames == null || referenceFrames.isEmpty()) return matches;
        for (int i = 0; i < referenceFrames.size(); i++) {
            TemplateDef def = i < templates.size() ? templates.get(i) : null;
            String name = def != null ? def.name() : "ref_" + i;
            TemplateMatcher.Match m = templateMatcher.match(frame, referenceFrames.get(i), name);
            if (m != null) matches.add(m);
        }
        return matches;
    }

    /** Barı oku — belirlenmiş bölge için doluluk oranı. */
    public TemplateMatcher.Match match(CapturedFrame frame, CapturedFrame ref, String name) {
        return templateMatcher.match(frame, ref, name);
    }

    public int anchorCount() {
        return anchors.size();
    }

    public int templateCount() {
        return templates.size();
    }

    /**
     * VisionEngine'a anchor ekle.
     */
    public void addAnchor(AnchorMatcher anchor) {
        anchors.add(anchor);
    }

    /**
     * VisionEngine'a şablon tanımı ekle.
     */
    public void addTemplate(TemplateDef def) {
        templates.add(def);
    }

    /**
     * Bar okuma bölgesi belirle.
     */
    public void setBarRegion(Region region) {
        this.barRegion = region;
    }

    /** Bar bölgesini al. */
    public Region barRegion() {
        return barRegion;
    }
}
