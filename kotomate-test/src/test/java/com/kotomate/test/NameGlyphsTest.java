package com.kotomate.test;

import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.NameGlyphs;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Names drawn like the game does (bright letters, dark outline) over changing see-through backgrounds. */
class NameGlyphsTest {

    private static final String[] PARTY = {"CRMxMELKOR", "CRMxOlorin", "CRMxGilgalad", "CRMxDoloreS", "CRMxMordrax"};

    /** A party list: one name every 52 px, over a background picked by {@code seed}. */
    private static BufferedImage list(String[] names, long seed, Color text) {
        BufferedImage img = new BufferedImage(180, 52 * names.length, BufferedImage.TYPE_INT_RGB);
        Random rnd = new Random(seed);
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int v = 60 + rnd.nextInt(140); // busy, mid-bright world behind the list
                img.setRGB(x, y, new Color(v, Math.min(255, v + rnd.nextInt(40)), v / 2).getRGB());
            }
        }
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
        for (int i = 0; i < names.length; i++) {
            int bx = 30, by = 52 * i + 40;
            g.setColor(Color.BLACK); // outline
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) g.drawString(names[i], bx + dx, by + dy);
            g.setColor(text);
            g.drawString(names[i], bx, by);
        }
        g.dispose();
        return img;
    }

    private static CapturedFrame frame(BufferedImage img, int x, int y, int w, int h) {
        byte[] px = new byte[w * h * 3];
        for (int yy = 0; yy < h; yy++) {
            for (int xx = 0; xx < w; xx++) {
                int c = img.getRGB(x + xx, y + yy), o = (yy * w + xx) * 3;
                px[o] = (byte) (c >> 16);
                px[o + 1] = (byte) (c >> 8);
                px[o + 2] = (byte) c;
            }
        }
        return new CapturedFrame(w, h, 0, px);
    }

    @Test
    void findsNameOverAnotherBackgroundAfterReorderAndColourChange() {
        BufferedImage before = list(PARTY, 1, Color.WHITE);
        // Olorin's name only, picked from the list as it was then (second row).
        NameGlyphs olorin = NameGlyphs.fromSelection(frame(before, 26, 52 + 27, 80, 17));
        assertNotNull(olorin);

        // Later: other order, other background, name now yellow.
        String[] now = {"CRMxMordrax", "CRMxGilgalad", "CRMxMELKOR", "CRMxDoloreS", "CRMxOlorin"};
        BufferedImage after = list(now, 99, new Color(255, 230, 40));
        CapturedFrame area = frame(after, 0, 0, after.getWidth(), after.getHeight());
        NameGlyphs.Hit hit = olorin.find(area, 0.85);
        assertNotNull(hit);
        assertEquals(4, hit.centerY() / 52, "found in its new row");
        assertTrue(hit.score() - hit.runnerUp() > 0.05, "clearly better than any other row");
    }

    @Test
    void absentNameIsNotFound() {
        BufferedImage before = list(PARTY, 1, Color.WHITE);
        NameGlyphs gilgalad = NameGlyphs.fromSelection(frame(before, 26, 104 + 27, 90, 17));
        assertNotNull(gilgalad);
        String[] now = {"CRMxMordrax", "CRMxMELKOR", "CRMxOlorin"};
        BufferedImage after = list(now, 7, Color.WHITE);
        assertEquals(null, gilgalad.find(frame(after, 0, 0, after.getWidth(), after.getHeight()), 0.85));
    }
}
