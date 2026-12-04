package com.kotomate.vision;

import java.util.List;

/** Reads text lines out of a cropped chat-region frame (OCR). */
@FunctionalInterface
public interface ChatTextReader {
    List<String> readLines(CapturedFrame chatCrop);
}
