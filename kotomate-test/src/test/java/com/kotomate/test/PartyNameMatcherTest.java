package com.kotomate.test;

import com.kotomate.modules.PartyNameMatcher;
import com.kotomate.modules.PartyNameMatcher.Hit;
import com.kotomate.vision.OcrWord;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PartyNameMatcherTest {

    /** Party list as OCR might read it: one name per row, 52 px apart, with typical OCR slips. */
    private static final List<OcrWord> PARTY = List.of(
            new OcrWord("CRMxMELKOR", 10, 5, 80, 10, "1.1.1"),
            new OcrWord("JulianDraxIar", 10, 57, 90, 10, "1.1.2"),     // l read as I
            new OcrWord("CRMxDoIoreS", 10, 109, 85, 10, "1.1.3"),      // l read as I
            new OcrWord("CRMxMordrax", 10, 161, 85, 10, "1.1.4"),
            new OcrWord("Lv", 10, 213, 12, 10, "1.1.5"),
            new OcrWord("66", 24, 213, 12, 10, "1.1.5"),
            new OcrWord("CRMxGiIgalad", 40, 213, 90, 10, "1.1.5"));

    @Test
    void findsEachMemberInItsCurrentRow() {
        assertEquals(10, PartyNameMatcher.find(PARTY, "CRMxMELKOR").orElseThrow().centerY());
        assertEquals(62, PartyNameMatcher.find(PARTY, "JulianDraxlar").orElseThrow().centerY());
        assertEquals(114, PartyNameMatcher.find(PARTY, "CRMxDoloreS").orElseThrow().centerY());
        assertEquals(166, PartyNameMatcher.find(PARTY, "crmxmordrax").orElseThrow().centerY());
    }

    @Test
    void prefersTheNameWordOverItsWholeLine() {
        Hit h = PartyNameMatcher.find(PARTY, "CRMxGilgalad").orElseThrow();
        assertEquals(40, h.x(), "click lands on the name, not on the 'Lv 66' prefix");
        assertEquals(218, h.centerY());
    }

    @Test
    void absentOrUnrelatedNameIsNotFound() {
        assertTrue(PartyNameMatcher.find(PARTY, "CRMxKirzard").isEmpty());
        assertTrue(PartyNameMatcher.find(List.of(), "CRMxMELKOR").isEmpty());
    }

    @Test
    void reorderedPartyStillFindsTheRightRow() {
        List<OcrWord> moved = List.of(
                new OcrWord("CRMxMordrax", 10, 5, 85, 10, "1.1.1"),
                new OcrWord("CRMxMELKOR", 10, 57, 80, 10, "1.1.2"));
        assertEquals(62, PartyNameMatcher.find(moved, "CRMxMELKOR").orElseThrow().centerY());
    }
}
