package com.kotomate.test;

import com.kotomate.core.config.CombatLogConfig;
import com.kotomate.core.config.ProfileConfig.Rect;
import com.kotomate.modules.combatlog.CombatEvent;
import com.kotomate.modules.combatlog.CombatEvent.AttackStart;
import com.kotomate.modules.combatlog.CombatEvent.AttackStop;
import com.kotomate.modules.combatlog.CombatEvent.Damage;
import com.kotomate.modules.combatlog.CombatEvent.ResourceUsed;
import com.kotomate.modules.combatlog.CombatEvent.SkillFailed;
import com.kotomate.modules.combatlog.CombatEvent.SkillUsed;
import com.kotomate.modules.combatlog.CombatLogParser;
import com.kotomate.modules.combatlog.CombatLogReader;
import com.kotomate.modules.combatlog.ComboStats;
import com.kotomate.modules.combatlog.LogLineTracker;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.LogTextImage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class CombatLogTest {
    private static CombatEvent p(String line) {
        Optional<CombatEvent> e = CombatLogParser.parse(line, 7);
        assertTrue(e.isPresent(), "not parsed: " + line);
        return e.get();
    }

    // ---- parser -------------------------------------------------------------------------------

    @Test
    void skillLinesWithOcrNoise() {
        assertEquals(new SkillUsed("Sever", 7), p("Using Sever"));
        assertEquals(new SkillUsed("Multiple Shock", 7), p("Using [Multiple Shock]"));
        assertEquals(new SkillUsed("Multiple Shock", 7), p("  Usinq  Multiple   Shock. "));
        assertEquals(new SkillUsed("Hash", 7), p("Us1ng (Hash)"));
        assertEquals(new SkillUsed("Blinding Strafe", 7), p("Using: Blinding Strafe"));
        assertEquals(new SkillUsed("Spike", 7), p("USING SPIKE".replace("SPIKE", "Spike")));
    }

    @Test
    void damageLinesWithOcrNoise() {
        assertEquals(new Damage("Zombie", 1204, 7), p("Zombie received 1204 damage."));
        assertEquals(new Damage("Zombie", 1204, 7), p("Zombie recieved 1,204 damage"));
        assertEquals(new Damage("Bulture", 1500, 7), p("[Bulture] receivcd 15OO darnage"));
        assertEquals(new Damage("Dark Stone", 711, 7), p("Dark Stone rece1ved 7l1 damage"));
        assertEquals(new Damage("Zombie", 45, 7), p("Zombie received 45 damage"));
        assertEquals(new Damage("Ape", 980, 7), p("Ape  received  98O  dmg"));
        assertEquals(new Damage("", 333, 7), p("333 damage"));
        // Damage the character took is not an attack.
        assertTrue(CombatLogParser.parse("You received 230 damage", 0).isEmpty());
        assertTrue(CombatLogParser.parse("Y0u recieved 230 damage", 0).isEmpty());
        // No number: nothing.
        assertTrue(CombatLogParser.parse("Zombie received damage", 0).isEmpty());
    }

    @Test
    void costAttackAndFailLines() {
        assertEquals(new ResourceUsed(35, "MP", 7), p("35 MP used"));
        assertEquals(new ResourceUsed(12, "SP", 7), p("12 SP Used"));
        assertEquals(new ResourceUsed(120, "MP", 7), p("l2O MP used."));
        assertEquals(new ResourceUsed(40, "SP", 7), p("SP 40 used"));
        assertEquals(new AttackStart("Zombie", 7), p("Beginning attack on Zombie"));
        assertEquals(new AttackStart("Dark Stone", 7), p("Beginninq attack on [Dark Stone]."));
        assertEquals(new AttackStop(7), p("Stop Attack"));
        assertEquals(new AttackStop(7), p("St0p attack."));
        assertEquals(new SkillFailed(7), p("Skill failed"));
        assertEquals(new SkillFailed(7), p("Skill fai1ed."));
        assertEquals(new SkillFailed(7), p("Skill Faled"));
        assertTrue(CombatLogParser.parse("", 0).isEmpty());
        assertTrue(CombatLogParser.parse("Welcome to the server", 0).isEmpty());
        assertTrue(CombatLogParser.parse(null, 0).isEmpty());
    }

    // ---- line tracker -------------------------------------------------------------------------

    @Test
    void onlyLinesBelowTheAlreadySeenOnesAreNew() {
        LogLineTracker t = new LogLineTracker();
        assertEquals(List.of("a 1", "b 2", "c 3"), t.newLines(List.of("a 1", "b 2", "c 3")));
        assertEquals(List.of(), t.newLines(List.of("a 1", "b 2", "c 3")));
        // Scrolled by two: two new lines; small OCR differences in old lines do not matter.
        assertEquals(List.of("d 4", "e 5"), t.newLines(List.of("c. 3", "d 4", "e 5")));
        // Same text, other number: a new line.
        assertEquals(List.of("e 6"), t.newLines(List.of("d 4", "e 5", "e 6")));
        // One old line misread once (3 lines of overlap): still only the new line.
        assertEquals(List.of("Zombie received 900 damage"), t.newLines(List.of("d 4", "x 9", "e 6",
                "Zombie received 900 damage")));
        // Scrolled past the whole box: everything is new.
        assertEquals(List.of("p 1", "q 2"), t.newLines(List.of("p 1", "q 2")));
        t.reset();
        assertEquals(List.of("p 1"), t.newLines(List.of("p 1", "", "  ")));
    }

    @Test
    void sprintFailuresWithOcrTyposAreNotComboFailures() {
        for (String line : List.of("Sprint failed", "Spnnt failed", "bad Spnint failed", ".* Spnint failed",
                "7 Sprint failed")) {
            assertEquals(new SkillFailed(7, SkillFailed.NOT_ATTACK), p(line), line);
        }
        assertEquals(new SkillFailed(7), p("Multiple Shock failed"));
    }

    @Test
    void theSameLinesReadWithOtherOcrNoiseAreNotNewAgain() {
        // Seen live: one box of "Sprint failed" lines, read twice with other misreadings, counted twice.
        LogLineTracker t = new LogLineTracker();
        List<String> first = List.of("Using Cleave", "‘ Sprint failed", "Spnnt failed", "Sprint failed",
                "> Spnnt failed");
        assertEquals(first, t.newLines(first));
        assertEquals(List.of("Zombie received 900 damage"), t.newLines(List.of("Using Cleave", "Spnnt failed",
                "NY Spnnt failed", "bad Spnint failed", "Sprint failed", "Zombie received 900 damage")));
        // A really different line is still new.
        assertEquals(List.of("Using Sever"), t.newLines(List.of("Sprint failed", "Zombie received 900 damage",
                "Using Sever")));
    }

    // ---- stats --------------------------------------------------------------------------------

    private static void combo(ComboStats s, long at, String skill, int dmg, int rDmg) {
        s.add(new SkillUsed(skill, at));
        s.add(new ResourceUsed(30, "MP", at + 1));
        s.add(new Damage("Zombie", dmg, at + 80));
        if (rDmg > 0) s.add(new Damage("Zombie", rDmg, at + 150));
    }

    @Test
    void skillHitsRHitsRatesAndSekme() {
        ComboStats s = new ComboStats(ComboStats.Settings.DEFAULT);
        long t = 1_000;
        for (int i = 0; i < 6; i++, t += 1_000) combo(s, t, i % 2 == 0 ? "Sever" : "Hash", 1_000 + i * 100, 300);
        // A skill hit of 45 while the usual one is ~1250: sekme (below 15% and below the 100 floor).
        combo(s, t, "Sever", 45, 300);
        t += 1_000;
        // 160: above the 100 floor but below 15% of the median: sekme too.
        combo(s, t, "Hash", 160, 0);
        t += 1_000;
        s.add(new SkillUsed("Sever", t));
        s.add(new SkillFailed(t + 50));
        s.add(new Damage("Zombie", 310, t + 100)); // after a failed skill: an R hit
        ComboStats.Snapshot st = s.snapshot(t + 1_000);
        assertEquals(9, st.skillUses());
        assertEquals(8, st.skillHits());
        assertEquals(2, st.sekme());
        assertEquals(1, st.failed());
        assertEquals(3.0 / 9, st.sekmeRate(), 1e-9);
        assertEquals(8, st.rHits());
        assertEquals((7 * 300 + 310) / 8.0, st.avgRDamage(), 1e-9);
        assertEquals(1_250, st.medianSkillDamage(), 1e-9);
        assertEquals(9_000, st.spanMs());
        assertEquals(1.0, st.skillsPerSec(), 1e-9);
        assertEquals(5.0 / 9, st.perSkillPerSec().get("Sever"), 1e-9);
        assertEquals(st.skillUses(), st.sessionSkillUses());
        assertTrue(st.summary().contains("sekme 2"));
    }

    @Test
    void noSekmeBeforeTheUsualHitIsKnownAndTheWindowRolls() {
        ComboStats s = new ComboStats(new ComboStats.Settings(5_000, 15, 100, 600, 5));
        combo(s, 0, "Sever", 40, 0); // the very first hits: nothing to compare with
        combo(s, 500, "Sever", 1_000, 0);
        assertEquals(0, s.snapshot(600).sekme());
        // A damage line long after the skill line is an R hit, not the skill's.
        s.add(new SkillUsed("Hash", 1_000));
        s.add(new Damage("Zombie", 30, 1_700));
        assertEquals(1, s.snapshot(1_800).rHits());
        // 10 s later the window (5 s) is empty; the session keeps its totals.
        ComboStats.Snapshot later = s.snapshot(11_000);
        assertEquals(0, later.skillUses());
        assertEquals(3, later.sessionSkillUses());
        assertEquals(1_070, later.sessionDamage());
        s.reset();
        assertEquals(0, s.snapshot(12_000).sessionSkillUses());
    }

    // ---- reader, image, config ----------------------------------------------------------------

    @Test
    void readerOcrsTheBoxBlackOnWhiteAndCountsOnlyNewLines() {
        List<List<String>> reads = new ArrayList<>(List.of(
                List.of("Using Sever", "Zombie received 1200 damage"),
                List.of("Using Sever", "Zombie received 1200 damage"),
                List.of("Zombie received 1200 damage", "Using Hash", "Zombie received 40 damage")));
        List<CapturedFrame> seen = new ArrayList<>();
        CombatLogReader r = new CombatLogReader(img -> {
            seen.add(img);
            return reads.removeFirst();
        }, null);
        CapturedFrame box = solid(4, 2, 200, 180, 40); // yellow text colour
        assertEquals(2, r.read(box, 1_000).size());
        assertEquals(0, r.read(box, 1_200).size());
        List<CombatEvent> e = r.read(box, 1_400);
        assertEquals(List.of(new SkillUsed("Hash", 1_400), new Damage("Zombie", 40, 1_401)), e);
        assertEquals(2, r.stats().snapshot(1_500).skillUses());
        assertEquals(0, seen.getFirst().red(0, 0)); // bright text became black
    }

    @Test
    void theLastLinesAreKeptWithWhatTheyWereReadAs() {
        List<List<String>> reads = new ArrayList<>();
        for (int i = 0; i < 10; i++) reads.add(List.of("Zombie received " + (1000 + i) + " damage"));
        reads.add(List.of("Using Sever", "garbled ~~ line"));
        CombatLogReader r = new CombatLogReader(img -> reads.removeFirst(), null);
        CapturedFrame box = solid(2, 2, 0, 0, 0);
        for (int i = 0; i < 11; i++) r.read(box, i * 200L);
        List<CombatLogReader.Line> recent = r.recentLines();
        assertEquals(CombatLogReader.RECENT, recent.size());
        assertEquals(new CombatLogReader.Line("garbled ~~ line", "?"), recent.getLast());
        assertEquals("skill: Sever", recent.get(recent.size() - 2).meaning());
        assertEquals("hasar 1009 → Zombie", recent.get(recent.size() - 3).meaning());
        r.reset();
        assertTrue(r.recentLines().isEmpty());
        assertEquals("120 MP", CombatLogReader.meaning(new ResourceUsed(120, "MP", 0)));
        assertEquals("skill başarısız", CombatLogReader.meaning(new SkillFailed(0)));
    }

    @Test
    void logTextImageMakesBrightTextBlackAndTheBoxWhite() {
        CapturedFrame dark = solid(2, 2, 30, 40, 50);
        CapturedFrame red = solid(2, 2, 220, 30, 30);
        assertEquals(255, LogTextImage.forOcr(dark).green(1, 1));
        assertEquals(0, LogTextImage.forOcr(red).blue(1, 1));
        assertNull(LogTextImage.forOcr(null));
    }

    @Test
    void combatLogSettingsSurviveSaveAndLoadAndAreClamped(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("combatlog.properties");
        CombatLogConfig d = CombatLogConfig.load(file);
        assertEquals(CombatLogConfig.defaults(), d);
        assertFalse(d.ready());
        CombatLogConfig c = new CombatLogConfig(true, new Rect(1200, 400, 300, 180), 250, 20, 150, 45);
        c.save(file);
        assertEquals(c, CombatLogConfig.load(file));
        assertTrue(c.ready());
        CombatLogConfig bad = new CombatLogConfig(true, new Rect(0, 0, 3, 3), 1, 500, -1, 1);
        assertNull(bad.area());
        assertEquals(CombatLogConfig.MIN_INTERVAL_MS, bad.intervalMs());
        assertEquals(90, bad.sekmePercent());
        assertEquals(0, bad.sekmeFloor());
        assertEquals(5, bad.windowS());
        assertEquals(c.withEnabled(false).withArea(null), new CombatLogConfig(false, null, 250, 20, 150, 45));
    }

    private static CapturedFrame solid(int w, int h, int r, int g, int b) {
        byte[] px = new byte[w * h * 3];
        for (int i = 0; i < w * h; i++) {
            px[i * 3] = (byte) r;
            px[i * 3 + 1] = (byte) g;
            px[i * 3 + 2] = (byte) b;
        }
        return new CapturedFrame(w, h, 0, px);
    }
}
