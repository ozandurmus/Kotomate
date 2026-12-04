package com.kotomate.vision;

import static org.bytedeco.opencv.global.opencv_core.CV_8UC3;

import com.kotomate.core.config.BarSpec;
import org.bytedeco.javacpp.BytePointer;
import org.bytedeco.opencv.opencv_core.Mat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
        this.anchors = new ArrayList<>(anchors != null ? anchors : List.of());
        this.templates = new ArrayList<>(templates != null ? templates : List.of());
        this.templateMatcher = new TemplateMatcher(0.8);
        this.barReader = new BarReader();
    }

    /**
     * Bölge bilgisiyle analiz — tek geçişte bar, template ve anchor sonuçlarını döner.
     * Motorun durumunu değiştirmez.
     */
    public VisionResult analyze(CapturedFrame frame, Region barRegion, List<CapturedFrame> referenceFrames) {
        List<TemplateRef> refs = new ArrayList<>();
        if (referenceFrames != null) {
            for (int i = 0; i < referenceFrames.size(); i++) {
                CapturedFrame ref = referenceFrames.get(i);
                if (ref == null) continue;
                TemplateDef def = i < templates.size() ? templates.get(i) : null;
                refs.add(new TemplateRef(def != null ? def.name() : "ref_" + i, ref));
            }
        }
        return analyzeRefs(frame, barRegion, refs);
    }

    /** Multi-bar variant: measures every {@link BarSpec} into {@code VisionResult.bars()}. */
    public VisionResult analyzeBars(CapturedFrame frame, List<BarSpec> bars, List<CapturedFrame> referenceFrames) {
        return analyzeRefs(frame, bars, toRefs(referenceFrames));
    }

    /** Multi-bar named-reference variant. */
    public VisionResult analyzeRefs(CapturedFrame frame, List<BarSpec> bars, List<TemplateRef> refs) {
        if (frame == null) throw new IllegalArgumentException("frame null olamaz");
        Map<String, Double> result = new LinkedHashMap<>();
        if (bars != null) {
            for (BarSpec spec : bars) {
                result.put(spec.name(), barReader.read(frame, spec));
            }
        }
        return new VisionResult(frame.timestampMs(), result, matchRefs(frame, refs), checkAnchors(frame));
    }

    private List<TemplateRef> toRefs(List<CapturedFrame> referenceFrames) {
        List<TemplateRef> refs = new ArrayList<>();
        if (referenceFrames != null) {
            for (int i = 0; i < referenceFrames.size(); i++) {
                CapturedFrame ref = referenceFrames.get(i);
                if (ref == null) continue;
                TemplateDef def = i < templates.size() ? templates.get(i) : null;
                refs.add(new TemplateRef(def != null ? def.name() : "ref_" + i, ref));
            }
        }
        return refs;
    }

    /** Named-reference variant of {@link #analyze(CapturedFrame, Region, List)}. */
    public VisionResult analyzeRefs(CapturedFrame frame, Region barRegion, List<TemplateRef> refs) {
        if (frame == null) throw new IllegalArgumentException("frame null olamaz");
        Map<String, Double> bars = new LinkedHashMap<>();
        if (barRegion != null) {
            bars.put("hp", barReader.read(frame, barRegion.x(), barRegion.y(), barRegion.width(), barRegion.height()));
        }
        return new VisionResult(frame.timestampMs(), bars, matchRefs(frame, refs), checkAnchors(frame));
    }

    /**
     * Basit analiz — referans frame'leri kullanır, bar bölge info'sundan çıkar.
     */
    public VisionResult analyze(CapturedFrame frame, List<CapturedFrame> referenceFrames) {
        return analyze(frame, (Region) null, referenceFrames);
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
            if (a.matches(frame)) {
                hit.add(a.stats(frame));
            }
        }
        return hit;
    }

    /**
     * Şablon eşleme — tüm referansları tarar, eşleşenleri döner.
     */
    public List<TemplateMatcher.Match> matchTemplates(CapturedFrame frame, List<CapturedFrame> referenceFrames) {
        List<TemplateRef> refs = new ArrayList<>();
        if (referenceFrames != null) {
            for (int i = 0; i < referenceFrames.size(); i++) {
                CapturedFrame ref = referenceFrames.get(i);
                if (ref == null) continue;
                TemplateDef def = i < templates.size() ? templates.get(i) : null;
                refs.add(new TemplateRef(def != null ? def.name() : "ref_" + i, ref));
            }
        }
        return matchRefs(frame, refs);
    }

    private List<TemplateMatcher.Match> matchRefs(CapturedFrame frame, List<TemplateRef> refs) {
        List<TemplateMatcher.Match> matches = new ArrayList<>();
        if (refs == null || refs.isEmpty()) return matches;
        try (BytePointer framePtr = new BytePointer(frame.pixels());
             Mat src = new Mat(frame.height(), frame.width(), CV_8UC3, framePtr)) {
            for (TemplateRef ref : refs) {
                TemplateMatcher.Match m = templateMatcher.match(src, frame.width(), frame.height(), ref.frame(), ref.name());
                if (m != null) matches.add(m);
            }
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
