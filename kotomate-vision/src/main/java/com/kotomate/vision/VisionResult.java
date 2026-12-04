package com.kotomate.vision;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

/** Immutable result of a single-pass vision analysis of one frame. */
public record VisionResult(
        long frameTimestampMs,
        Map<String, Double> bars,
        List<TemplateMatcher.Match> templateMatches,
        List<AnchorMatcher.AnchorStats> anchorHits) {

    public VisionResult {
        bars = bars == null ? Map.of() : Map.copyOf(bars);
        templateMatches = templateMatches == null ? List.of() : List.copyOf(templateMatches);
        anchorHits = anchorHits == null ? List.of() : List.copyOf(anchorHits);
    }

    public OptionalDouble bar(String name) {
        Double v = bars.get(name);
        return v == null ? OptionalDouble.empty() : OptionalDouble.of(v);
    }

    public Optional<TemplateMatcher.Match> bestMatch(String templateName) {
        return templateMatches.stream()
                .filter(m -> m.templateName().equals(templateName))
                .max(Comparator.comparingDouble(TemplateMatcher.Match::confidence));
    }
}
