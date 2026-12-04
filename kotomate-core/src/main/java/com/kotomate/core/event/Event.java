package com.kotomate.core.event;

public sealed interface Event permits Event.FrameCaptured, Event.AnchorHit, Event.TemplateHit,
        Event.BarRead, Event.ActionQueued, Event.ActionCompleted, Event.RunRequested,
        Event.PauseRequested, Event.ResumeRequested {

    record FrameCaptured(int frameIndex, int width, int height, long timestampMs) implements Event {
        public FrameCaptured {
            if (frameIndex < 0) throw new IllegalArgumentException("frameIndex must be >= 0");
            if (width <= 0 || height <= 0) throw new IllegalArgumentException("frame dimensions must be > 0");
        }
    }

    record AnchorHit(String anchorName, int x, int y, int width, int height) implements Event {
        public AnchorHit {
            if (anchorName == null || anchorName.isBlank()) throw new IllegalArgumentException("anchorName must not be blank");
        }
    }

    record TemplateHit(String templateName, int x, int y, int width, int height, double confidence) implements Event {
        public TemplateHit {
            if (templateName == null || templateName.isBlank()) throw new IllegalArgumentException("templateName must not be blank");
            if (confidence < 0.0 || confidence > 1.0) throw new IllegalArgumentException("confidence must be in [0,1]");
        }
    }

    record BarRead(String barName, double fillRatio) implements Event {
        public BarRead {
            if (barName == null || barName.isBlank()) throw new IllegalArgumentException("barName must not be blank");
            if (fillRatio < 0.0 || fillRatio > 1.0) throw new IllegalArgumentException("fillRatio must be in [0,1]");
        }

        public BarRead(double fillRatio) {
            this("hp", fillRatio);
        }
    }

    record ActionQueued(String actionId) implements Event {
        public ActionQueued {
            if (actionId == null || actionId.isBlank()) throw new IllegalArgumentException("actionId must not be blank");
        }
    }

    record ActionCompleted(String actionId) implements Event {
        public ActionCompleted {
            if (actionId == null || actionId.isBlank()) throw new IllegalArgumentException("actionId must not be blank");
        }
    }

    record RunRequested() implements Event {
    }

    record PauseRequested() implements Event {
    }

    record ResumeRequested() implements Event {
    }
}
