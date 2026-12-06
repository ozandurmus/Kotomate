package com.kotomate.test;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.PartyMember;
import com.kotomate.core.config.ProfileConfig.Rect;
import com.kotomate.core.config.ProfileConfig.TpConfig;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.modules.MageTpModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class MageTpTest {

    private static final class Rec implements InputProvider {
        final List<String> log = new ArrayList<>();

        @Override
        public void pressKey(KeyCode key) {
            log.add("press:" + key);
        }

        @Override
        public void releaseKey(KeyCode key) {
            log.add("release:" + key);
        }

        @Override
        public void leftClick(int x, int y) {
            log.add("click:" + x + "," + y);
        }
    }

    private static final List<String> WORDS = List.of("tp", "tptp", "4444");
    private static final List<PartyMember> MEMBERS = List.of(
            new PartyMember("Ozan", 100, 200, true),
            new PartyMember("Ali", 100, 220, true),
            new PartyMember("Veli", 100, 240, false));

    private static TpConfig cfg(boolean enabled, long cooldown, List<PartyMember> members) {
        return new TpConfig(enabled, "F2", "DIGIT_8", true, cooldown, WORDS, null, members);
    }

    private static List<Action> drain(ActionQueue q) {
        List<Action> out = new ArrayList<>();
        Action a;
        while ((a = q.poll()) != null) out.add(a);
        return out;
    }

    @Test
    void fuzzyNickMatchesWithPartyPrefix() {
        Optional<PartyMember> m = MageTpModule.matchChatTrigger(List.of("[Party] 0zan : tptp"), WORDS, MEMBERS);
        assertEquals("Ozan", m.orElseThrow().nick());
    }

    @Test
    void exactNickMatchesWithoutSpace() {
        Optional<PartyMember> m = MageTpModule.matchChatTrigger(List.of("Ali: 4444"), WORDS, MEMBERS);
        assertEquals("Ali", m.orElseThrow().nick());
    }

    @Test
    void unrelatedChatAndDisabledMembersIgnored() {
        assertTrue(MageTpModule.matchChatTrigger(List.of("selam nasilsin"), WORDS, MEMBERS).isEmpty());
        assertTrue(MageTpModule.matchChatTrigger(List.of("Ali: selam"), WORDS, MEMBERS).isEmpty());
        assertTrue(MageTpModule.matchChatTrigger(List.of("Veli: tp"), WORDS, MEMBERS).isEmpty());
        assertTrue(MageTpModule.matchChatTrigger(List.of("Ali: tpx"), WORDS, MEMBERS).isEmpty());
    }

    @Test
    void evaluateChatEnqueuesSequenceAndHonoursCooldown() {
        Rec rec = new Rec();
        TpConfig c = cfg(true, 3000, MEMBERS);
        MageTpModule mod = new MageTpModule(rec, () -> c, () -> KeyCode.F1);
        ActionQueue q = new ActionQueue(10);

        mod.evaluateChat(List.of("Ali: tp"), 0, q);
        mod.evaluateChat(List.of("Ali: tp"), 1000, q);
        assertEquals(1, q.size());
        drain(q).get(0).action().run();
        assertEquals(List.of("click:100,220", "press:F2", "release:F2", "press:DIGIT_8", "release:DIGIT_8",
                "press:F1", "release:F1"), rec.log);

        mod.evaluateChat(List.of("Ali: tp"), 3000, q);
        assertEquals(0, q.size(), "the same chat line is handled only once");
        mod.evaluateChat(List.of("Ali: tp", "Ali: tp tp"), 3000, q);
        assertEquals(1, q.size(), "a new line after the cooldown triggers again");
    }

    @Test
    void evaluateChatDisabledOrUnplacedDoesNothing() {
        Rec rec = new Rec();
        ActionQueue q = new ActionQueue(10);
        new MageTpModule(rec, () -> cfg(false, 0, MEMBERS), () -> KeyCode.F1).evaluateChat(List.of("Ali: tp"), 0, q);
        List<PartyMember> unplaced = List.of(new PartyMember("Ali", 0, 0, true));
        new MageTpModule(rec, () -> cfg(true, 0, unplaced), () -> KeyCode.F1).evaluateChat(List.of("Ali: tp"), 0, q);
        assertEquals(0, q.size());
    }

    @Test
    void pullPartyEnqueuesEnabledMembersInOrder() {
        Rec rec = new Rec();
        List<PartyMember> members = List.of(new PartyMember("A", 10, 10, true), new PartyMember("B", 10, 20, false),
                new PartyMember("C", 10, 30, true));
        MageTpModule mod = new MageTpModule(rec, () -> cfg(false, 0, members), () -> KeyCode.F1);
        ActionQueue q = new ActionQueue(10);
        assertEquals(2, mod.pullParty(q));
        List<Action> actions = drain(q);
        assertEquals(List.of("tp-pull-0-A", "tp-pull-1-C"), actions.stream().map(Action::id).toList());
        assertTrue(actions.stream().allMatch(a -> a.priority() == 24));
    }

    @Test
    void profileRoundTripPreservesTpConfig(@TempDir Path dir) throws Exception {
        TpConfig tp = new TpConfig(true, "F3", "DIGIT_5", false, 1234, List.of("tp", "xx"),
                new Rect(1, 2, 300, 100), List.of(new PartyMember("Ozan", 5, 6, true),
                new PartyMember("Ali", 7, 8, false)));
        ProfileConfig.Profile d = ProfileConfig.defaultProfile();
        ProfileConfig.Profile p = new ProfileConfig.Profile(d.mainSkillBar(), d.hpBar(), d.mpBar(), d.hpPot(),
                d.mpPot(), d.critGuardEnabled(), d.critThreshold(), d.critAction(), d.farm(), tp);
        Path file = dir.resolve("profile.properties");
        ProfileConfig.save(p, file);
        assertEquals(tp, ProfileConfig.load(file).tp());

        TpConfig withParty = tp.withPartyRegion(new Rect(1400, 170, 180, 340));
        ProfileConfig.save(p.withTp(withParty), file);
        assertEquals(withParty, ProfileConfig.load(file).tp());
    }

    // ---- name-based TP (party list OCR) ----

    private static TpConfig byName(List<PartyMember> members) {
        return new TpConfig(true, "F2", "DIGIT_8", false, 0, WORDS, null, members, new Rect(1400, 170, 180, 340));
    }

    @Test
    void partyRegionClicksWhereTheNameIsFoundNow() {
        Rec rec = new Rec();
        // Ali was added by name only (no slot point); the locator reports where the name is right now.
        TpConfig c = byName(List.of(new PartyMember("Ali", 0, 0, true)));
        MageTpModule mod = new MageTpModule(rec, () -> c, () -> KeyCode.F2);
        mod.setNameLocator(nick -> "Ali".equals(nick)
                ? Optional.of(new ProfileConfig.Point2D(1450, 300)) : Optional.empty());
        ActionQueue q = new ActionQueue(10);
        mod.evaluateChat(List.of("Ali: tp"), 0, q);
        drain(q).getFirst().action().run();
        assertEquals("click:1450,300", rec.log.getFirst());
    }

    @Test
    void partyRegionSkipsTpWhenNameIsNotOnScreen() {
        Rec rec = new Rec();
        // A stale slot point exists, but with a party region it must not be used: it may be someone else now.
        TpConfig c = byName(List.of(new PartyMember("Ali", 100, 220, true)));
        MageTpModule mod = new MageTpModule(rec, () -> c, () -> KeyCode.F2);
        ActionQueue q = new ActionQueue(10);
        assertEquals(1, mod.pullParty(q));
        drain(q).getFirst().action().run();
        assertTrue(rec.log.isEmpty(), "no click and no keys when the name is not found");
    }
}
