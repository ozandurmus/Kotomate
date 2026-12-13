package com.kotomate.vision;

/**
 * One word found by OCR, with its box in the coordinates of the image that was read and the line it belongs to
 * ({@code line} is the same for words that tesseract put on one text line).
 */
public record OcrWord(String text, int x, int y, int width, int height, String line) {

    public int centerX() {
        return x + width / 2;
    }

    public int centerY() {
        return y + height / 2;
    }
}
