package com.kotomate.test;

import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.LootVision;
import com.kotomate.vision.SlotProbe;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Real screenshots from the game: a chest on sand, and a chest on stone with its 4-slot loot window open. */
class LootVisionTest {

    static CapturedFrame load(String name) throws IOException {
        try (InputStream in = LootVisionTest.class.getResourceAsStream("/loot/" + name)) {
            assertNotNull(in, name);
            BufferedImage img = ImageIO.read(in);
            byte[] px = new byte[img.getWidth() * img.getHeight() * 3];
            int i = 0;
            for (int y = 0; y < img.getHeight(); y++) {
                for (int x = 0; x < img.getWidth(); x++) {
                    int rgb = img.getRGB(x, y);
                    px[i++] = (byte) (rgb >> 16);
                    px[i++] = (byte) (rgb >> 8);
                    px[i++] = (byte) rgb;
                }
            }
            return new CapturedFrame(img.getWidth(), img.getHeight(), 1, px);
        }
    }

    static CapturedFrame crop(CapturedFrame f, int x, int y, int w, int h) {
        return SlotProbe.cropCentered(f, x + w / 2, y + h / 2, w - w % 2, h - h % 2);
    }

    @Test
    void slotIsCalibratedFromItsCentre() throws IOException {
        CapturedFrame win = load("window-open.png");
        int[] r = LootVision.slotFromCenter(win, 374, 270);
        assertNotNull(r);
        assertArrayEquals(new int[]{347, 244, 55, 55}, r);
        assertNull(LootVision.slotFromCenter(win, 100, 100), "ground is not a slot");
    }

    @Test
    void windowSlotsAreFoundAndOnlyTheFirstIsFull() throws IOException {
        CapturedFrame win = load("window-open.png");
        int[] r = LootVision.slotFromCenter(win, 374, 270);
        CapturedFrame slot = SlotProbe.cropCentered(win, r[0] + r[2] / 2, r[1] + r[3] / 2, r[2], r[3]);
        assertEquals(55, slot.width());
        List<LootVision.Slot> slots = LootVision.findSlots(win, slot, 0.80, 330, 335);
        assertEquals(4, slots.size(), slots.toString());
        assertFalse(slots.get(0).empty(), "first slot holds an item");
        for (int i = 1; i < 4; i++) assertTrue(slots.get(i).empty(), "slot " + (i + 1) + " is empty");
        assertEquals(193, slots.get(0).y(), 2);
        assertEquals(51, slots.get(1).y() - slots.get(0).y(), 1);
    }

    @Test
    void noWindowWhenItIsClosed() throws IOException {
        CapturedFrame win = load("window-open.png");
        int[] r = LootVision.slotFromCenter(win, 374, 270);
        CapturedFrame slot = SlotProbe.cropCentered(win, r[0] + r[2] / 2, r[1] + r[3] / 2, r[2], r[3]);
        CapturedFrame sand = load("chest-sand.png");
        assertTrue(LootVision.findSlots(sand, slot, 0.80, 135, 295).isEmpty());
    }

    @Test
    void eachChestSampleFindsItsChestAndTheOtherAngleIsNoFalseHit() throws IOException {
        CapturedFrame win = load("window-open.png");
        CapturedFrame sand = load("chest-sand.png");
        CapturedFrame stoneChest = crop(win, 309, 312, 40, 46);
        CapturedFrame sandChest = crop(sand, 112, 266, 46, 56);
        // The sand chest is seen from the front, the stone one from the side: one picture does not cover both.
        LootVision.Chest c = LootVision.findChest(sand, List.of(stoneChest, sandChest), 0.75);
        assertNotNull(c);
        assertEquals(135, c.x(), 6);
        assertEquals(294, c.y(), 6);
        LootVision.Chest wrong = LootVision.bestChest(sand, List.of(stoneChest));
        assertTrue(wrong.score() < 0.75, "side view must not match the front view on sand: " + wrong);
        LootVision.Chest onStone = LootVision.findChest(win, List.of(sandChest, stoneChest), 0.75);
        assertNotNull(onStone);
        assertEquals(329, onStone.x(), 6);
    }

    @Test
    void aLooseBoxIsTrimmedToTheChest() throws IOException {
        CapturedFrame sand = load("chest-sand.png");
        CapturedFrame loose = crop(sand, 80, 240, 120, 110);
        int[] t = LootVision.trimChest(loose);
        assertNotNull(t);
        int cx = 80 + t[0] + t[2] / 2;
        int cy = 240 + t[1] + t[3] / 2;
        assertEquals(135, cx, 10);
        assertEquals(294, cy, 12);
        assertTrue(t[2] < 80 && t[3] < 90, "tight: " + t[2] + "x" + t[3]);
        // The trimmed picture still finds the chest.
        CapturedFrame chest = LootVision.crop(loose, t[0], t[1], t[2], t[3]);
        LootVision.Chest c = LootVision.findChest(sand, List.of(chest), 0.75);
        assertNotNull(c);
        assertEquals(135, c.x(), 8);
    }

    @Test
    void groundWithoutAChestIsNotTakenForOne() throws IOException {
        CapturedFrame win = load("window-open.png");
        CapturedFrame sand = load("chest-sand.png");
        List<CapturedFrame> samples = List.of(crop(win, 309, 312, 40, 46), crop(sand, 112, 266, 46, 56));
        LootVision.Chest c = LootVision.findChest(LootVision.crop(sand, 0, 340, 783, 312), samples, 0.75);
        assertNull(c, "bare sand: " + c);
        assertTrue(LootVision.greyShare(sand, 400, 500, 50, 50) < LootVision.MIN_GREY, "sand is not grey");
    }
}
