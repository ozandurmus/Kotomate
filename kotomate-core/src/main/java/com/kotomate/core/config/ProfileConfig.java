package com.kotomate.core.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/** Persistent user profile (bars, potions, crit guard, farm engine) stored as a plain properties file. */
public final class ProfileConfig {

    public record PotConfig(boolean enabled, String barKey, String slotKey, double threshold,
                            long cooldownMs, boolean returnToMainBar) {
        public PotConfig withEnabled(boolean v) {
            return new PotConfig(v, barKey, slotKey, threshold, cooldownMs, returnToMainBar);
        }

        public PotConfig withSlot(String bar, String slot) {
            return new PotConfig(enabled, bar, slot, threshold, cooldownMs, returnToMainBar);
        }

        public PotConfig withThreshold(double v) {
            return new PotConfig(enabled, barKey, slotKey, v, cooldownMs, returnToMainBar);
        }

        public PotConfig withCooldownMs(long v) {
            return new PotConfig(enabled, barKey, slotKey, threshold, v, returnToMainBar);
        }

        public PotConfig withReturnToMainBar(boolean v) {
            return new PotConfig(enabled, barKey, slotKey, threshold, cooldownMs, v);
        }
    }

    public record Point2D(int x, int y) {
    }

    public record SkillSlot(String name, String barKey, String slotKey, long cooldownMs, boolean enabled,
                            boolean areaSkill) {
        public SkillSlot(String name, String barKey, String slotKey, long cooldownMs, boolean enabled) {
            this(name, barKey, slotKey, cooldownMs, enabled, false);
        }
    }

    public record MobTarget(String name, String templateName, boolean enabled) {
    }

    public record Rect(int x, int y, int width, int height) {
    }

    public record FarmConfig(boolean enabled, boolean zEnabled, long zSpeedMs, long skillSpeedMs,
                             boolean requireTargetMatch, Rect targetRegion,
                             List<SkillSlot> skills, List<MobTarget> mobs,
                             List<Point2D> novaPoints, boolean novaSwCancel) {
        public FarmConfig {
            skills = skills == null ? List.of() : List.copyOf(skills);
            mobs = mobs == null ? List.of() : List.copyOf(mobs);
            novaPoints = novaPoints == null ? List.of() : List.copyOf(novaPoints);
        }

        public FarmConfig(boolean enabled, boolean zEnabled, long zSpeedMs, long skillSpeedMs,
                          boolean requireTargetMatch, Rect targetRegion,
                          List<SkillSlot> skills, List<MobTarget> mobs) {
            this(enabled, zEnabled, zSpeedMs, skillSpeedMs, requireTargetMatch, targetRegion, skills, mobs,
                    List.of(), false);
        }

        public FarmConfig withEnabled(boolean v) {
            return new FarmConfig(v, zEnabled, zSpeedMs, skillSpeedMs, requireTargetMatch, targetRegion,
                    skills, mobs, novaPoints, novaSwCancel);
        }

        public FarmConfig withZEnabled(boolean v) {
            return new FarmConfig(enabled, v, zSpeedMs, skillSpeedMs, requireTargetMatch, targetRegion,
                    skills, mobs, novaPoints, novaSwCancel);
        }

        public FarmConfig withZSpeedMs(long v) {
            return new FarmConfig(enabled, zEnabled, v, skillSpeedMs, requireTargetMatch, targetRegion,
                    skills, mobs, novaPoints, novaSwCancel);
        }

        public FarmConfig withSkillSpeedMs(long v) {
            return new FarmConfig(enabled, zEnabled, zSpeedMs, v, requireTargetMatch, targetRegion,
                    skills, mobs, novaPoints, novaSwCancel);
        }

        public FarmConfig withRequireTargetMatch(boolean v) {
            return new FarmConfig(enabled, zEnabled, zSpeedMs, skillSpeedMs, v, targetRegion,
                    skills, mobs, novaPoints, novaSwCancel);
        }

        public FarmConfig withTargetRegion(Rect v) {
            return new FarmConfig(enabled, zEnabled, zSpeedMs, skillSpeedMs, requireTargetMatch, v,
                    skills, mobs, novaPoints, novaSwCancel);
        }

        public FarmConfig withSkills(List<SkillSlot> v) {
            return new FarmConfig(enabled, zEnabled, zSpeedMs, skillSpeedMs, requireTargetMatch, targetRegion,
                    v, mobs, novaPoints, novaSwCancel);
        }

        public FarmConfig withMobs(List<MobTarget> v) {
            return new FarmConfig(enabled, zEnabled, zSpeedMs, skillSpeedMs, requireTargetMatch, targetRegion,
                    skills, v, novaPoints, novaSwCancel);
        }

        public FarmConfig withNovaPoints(List<Point2D> v) {
            return new FarmConfig(enabled, zEnabled, zSpeedMs, skillSpeedMs, requireTargetMatch, targetRegion,
                    skills, mobs, v, novaSwCancel);
        }

        public FarmConfig withNovaSwCancel(boolean v) {
            return new FarmConfig(enabled, zEnabled, zSpeedMs, skillSpeedMs, requireTargetMatch, targetRegion,
                    skills, mobs, novaPoints, v);
        }
    }

    public record PartyMember(String nick, int slotX, int slotY, boolean enabled) {
    }

    public record TpConfig(boolean enabled, String tpBarKey, String tpSlotKey, boolean returnToMainBar,
                           long cooldownMs, List<String> triggerWords, Rect chatRegion,
                           List<PartyMember> members) {
        public TpConfig {
            triggerWords = triggerWords == null ? List.of() : List.copyOf(triggerWords);
            members = members == null ? List.of() : List.copyOf(members);
        }

        public TpConfig withEnabled(boolean v) {
            return new TpConfig(v, tpBarKey, tpSlotKey, returnToMainBar, cooldownMs, triggerWords, chatRegion,
                    members);
        }

        public TpConfig withSlot(String bar, String slot) {
            return new TpConfig(enabled, bar, slot, returnToMainBar, cooldownMs, triggerWords, chatRegion,
                    members);
        }

        public TpConfig withReturnToMainBar(boolean v) {
            return new TpConfig(enabled, tpBarKey, tpSlotKey, v, cooldownMs, triggerWords, chatRegion, members);
        }

        public TpConfig withCooldownMs(long v) {
            return new TpConfig(enabled, tpBarKey, tpSlotKey, returnToMainBar, v, triggerWords, chatRegion,
                    members);
        }

        public TpConfig withTriggerWords(List<String> v) {
            return new TpConfig(enabled, tpBarKey, tpSlotKey, returnToMainBar, cooldownMs, v, chatRegion,
                    members);
        }

        public TpConfig withChatRegion(Rect v) {
            return new TpConfig(enabled, tpBarKey, tpSlotKey, returnToMainBar, cooldownMs, triggerWords, v,
                    members);
        }

        public TpConfig withMembers(List<PartyMember> v) {
            return new TpConfig(enabled, tpBarKey, tpSlotKey, returnToMainBar, cooldownMs, triggerWords,
                    chatRegion, v);
        }
    }

    public record Profile(String mainSkillBar, BarSpec hpBar, BarSpec mpBar, PotConfig hpPot, PotConfig mpPot,
                          boolean critGuardEnabled, double critThreshold, String critAction, FarmConfig farm,
                          TpConfig tp) {
        public Profile(String mainSkillBar, BarSpec hpBar, BarSpec mpBar, PotConfig hpPot, PotConfig mpPot,
                       boolean critGuardEnabled, double critThreshold, String critAction, FarmConfig farm) {
            this(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction, farm,
                    defaultTpConfig());
        }

        public Profile withMainSkillBar(String v) {
            return new Profile(v, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction, farm, tp);
        }

        public Profile withHpBar(BarSpec v) {
            return new Profile(mainSkillBar, v, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, tp);
        }

        public Profile withMpBar(BarSpec v) {
            return new Profile(mainSkillBar, hpBar, v, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, tp);
        }

        public Profile withHpPot(PotConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, v, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, tp);
        }

        public Profile withMpPot(PotConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, v, critGuardEnabled, critThreshold, critAction,
                    farm, tp);
        }

        public Profile withCritGuardEnabled(boolean v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, v, critThreshold, critAction, farm, tp);
        }

        public Profile withCritThreshold(double v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, v, critAction, farm, tp);
        }

        public Profile withFarm(FarmConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    v, tp);
        }

        public Profile withTp(TpConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, v);
        }
    }

    private ProfileConfig() {
    }

    public static TpConfig defaultTpConfig() {
        return new TpConfig(false, "F1", "DIGIT_8", true, 3000, List.of("tp", "tptp", "4444"), null, List.of());
    }

    public static Profile defaultProfile() {
        return new Profile(
                "F1",
                new BarSpec("hp", 10, 15, 100, 8, 340.0, 20.0, 0.35, 0.25),
                new BarSpec("mp", 10, 28, 100, 8, 200.0, 250.0, 0.35, 0.25),
                new PotConfig(true, "F1", "DIGIT_9", 0.65, 1500, true),
                new PotConfig(true, "F2", "DIGIT_0", 0.45, 1500, true),
                true, 0.25, "pause",
                new FarmConfig(false, true, 300, 950, false, null,
                        List.of(new SkillSlot("Super Nova", "F1", "DIGIT_3", 15000, true, true),
                                new SkillSlot("Meteor", "F1", "DIGIT_4", 20000, true, true),
                                new SkillSlot("18 Tekli", "F1", "DIGIT_1", 1100, true),
                                new SkillSlot("56 Staff", "F1", "DIGIT_2", 1200, true)),
                        List.of()));
    }

    public static Path defaultPath() {
        String override = System.getProperty("kotomate.profile.path");
        if (override != null && !override.isBlank()) return Path.of(override);
        return Path.of(System.getProperty("user.home"), ".kotomate", "profile.properties");
    }

    public static Profile load() throws IOException {
        return load(defaultPath());
    }

    public static Profile load(Path path) throws IOException {
        if (!Files.exists(path)) return defaultProfile();
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(path)) {
            p.load(in);
        }
        Profile d = defaultProfile();
        FarmConfig df = d.farm();
        Rect region = null;
        if (p.containsKey("farm.region.width")) {
            region = new Rect(getInt(p, "farm.region.x", 0), getInt(p, "farm.region.y", 0),
                    getInt(p, "farm.region.width", 1), getInt(p, "farm.region.height", 1));
        }
        List<SkillSlot> skills = new ArrayList<>();
        int skillCount = getInt(p, "farm.skills.count", -1);
        if (skillCount < 0) {
            skills.addAll(df.skills());
        } else {
            for (int i = 0; i < skillCount; i++) {
                String k = "farm.skill." + i + ".";
                skills.add(new SkillSlot(p.getProperty(k + "name", "skill" + i), p.getProperty(k + "bar", "F1"),
                        p.getProperty(k + "slot", "DIGIT_1"), getLong(p, k + "cooldownMs", 1000),
                        getBool(p, k + "enabled", true), getBool(p, k + "areaSkill", false)));
            }
        }
        List<Point2D> novaPoints = new ArrayList<>();
        int novaCount = getInt(p, "farm.nova.count", 0);
        for (int i = 0; i < novaCount; i++) {
            String k = "farm.nova." + i + ".";
            novaPoints.add(new Point2D(getInt(p, k + "x", 0), getInt(p, k + "y", 0)));
        }
        List<MobTarget> mobs = new ArrayList<>();
        int mobCount = getInt(p, "farm.mobs.count", 0);
        for (int i = 0; i < mobCount; i++) {
            String k = "farm.mob." + i + ".";
            mobs.add(new MobTarget(p.getProperty(k + "name", "mob" + i), p.getProperty(k + "template", ""),
                    getBool(p, k + "enabled", true)));
        }
        FarmConfig farm = new FarmConfig(
                getBool(p, "farm.enabled", df.enabled()), getBool(p, "farm.zEnabled", df.zEnabled()),
                getLong(p, "farm.zSpeedMs", df.zSpeedMs()), getLong(p, "farm.skillSpeedMs", df.skillSpeedMs()),
                getBool(p, "farm.requireTargetMatch", df.requireTargetMatch()), region, skills, mobs,
                novaPoints, getBool(p, "farm.novaSwCancel", df.novaSwCancel()));
        TpConfig dt = d.tp();
        Rect chat = null;
        if (p.containsKey("tp.chat.width")) {
            chat = new Rect(getInt(p, "tp.chat.x", 0), getInt(p, "tp.chat.y", 0),
                    getInt(p, "tp.chat.width", 1), getInt(p, "tp.chat.height", 1));
        }
        List<String> words = new ArrayList<>();
        if (p.containsKey("tp.triggerWords")) {
            for (String w : p.getProperty("tp.triggerWords").split(",")) {
                if (!w.isBlank()) words.add(w.trim());
            }
        } else {
            words.addAll(dt.triggerWords());
        }
        List<PartyMember> members = new ArrayList<>();
        int memberCount = getInt(p, "tp.members.count", 0);
        for (int i = 0; i < memberCount; i++) {
            String k = "tp.member." + i + ".";
            members.add(new PartyMember(p.getProperty(k + "nick", ""), getInt(p, k + "x", 0),
                    getInt(p, k + "y", 0), getBool(p, k + "enabled", true)));
        }
        TpConfig tp = new TpConfig(getBool(p, "tp.enabled", dt.enabled()),
                p.getProperty("tp.barKey", dt.tpBarKey()), p.getProperty("tp.slotKey", dt.tpSlotKey()),
                getBool(p, "tp.returnToMainBar", dt.returnToMainBar()), getLong(p, "tp.cooldownMs", dt.cooldownMs()),
                words, chat, members);
        return new Profile(
                p.getProperty("mainSkillBar", d.mainSkillBar()),
                readBar(p, "hpBar", d.hpBar()), readBar(p, "mpBar", d.mpBar()),
                readPot(p, "hpPot", d.hpPot()), readPot(p, "mpPot", d.mpPot()),
                getBool(p, "crit.enabled", d.critGuardEnabled()), getDouble(p, "crit.threshold", d.critThreshold()),
                p.getProperty("crit.action", d.critAction()), farm, tp);
    }

    public static void save(Profile profile) throws IOException {
        save(profile, defaultPath());
    }

    public static void save(Profile profile, Path path) throws IOException {
        Properties p = new Properties();
        p.setProperty("mainSkillBar", profile.mainSkillBar());
        writeBar(p, "hpBar", profile.hpBar());
        writeBar(p, "mpBar", profile.mpBar());
        writePot(p, "hpPot", profile.hpPot());
        writePot(p, "mpPot", profile.mpPot());
        p.setProperty("crit.enabled", Boolean.toString(profile.critGuardEnabled()));
        p.setProperty("crit.threshold", fmt(profile.critThreshold()));
        p.setProperty("crit.action", profile.critAction());
        FarmConfig f = profile.farm();
        p.setProperty("farm.enabled", Boolean.toString(f.enabled()));
        p.setProperty("farm.zEnabled", Boolean.toString(f.zEnabled()));
        p.setProperty("farm.zSpeedMs", Long.toString(f.zSpeedMs()));
        p.setProperty("farm.skillSpeedMs", Long.toString(f.skillSpeedMs()));
        p.setProperty("farm.requireTargetMatch", Boolean.toString(f.requireTargetMatch()));
        if (f.targetRegion() != null) {
            Rect r = f.targetRegion();
            p.setProperty("farm.region.x", Integer.toString(r.x()));
            p.setProperty("farm.region.y", Integer.toString(r.y()));
            p.setProperty("farm.region.width", Integer.toString(r.width()));
            p.setProperty("farm.region.height", Integer.toString(r.height()));
        }
        p.setProperty("farm.skills.count", Integer.toString(f.skills().size()));
        for (int i = 0; i < f.skills().size(); i++) {
            SkillSlot s = f.skills().get(i);
            String k = "farm.skill." + i + ".";
            p.setProperty(k + "name", s.name());
            p.setProperty(k + "bar", s.barKey());
            p.setProperty(k + "slot", s.slotKey());
            p.setProperty(k + "cooldownMs", Long.toString(s.cooldownMs()));
            p.setProperty(k + "enabled", Boolean.toString(s.enabled()));
            p.setProperty(k + "areaSkill", Boolean.toString(s.areaSkill()));
        }
        p.setProperty("farm.novaSwCancel", Boolean.toString(f.novaSwCancel()));
        p.setProperty("farm.nova.count", Integer.toString(f.novaPoints().size()));
        for (int i = 0; i < f.novaPoints().size(); i++) {
            Point2D pt = f.novaPoints().get(i);
            p.setProperty("farm.nova." + i + ".x", Integer.toString(pt.x()));
            p.setProperty("farm.nova." + i + ".y", Integer.toString(pt.y()));
        }
        p.setProperty("farm.mobs.count", Integer.toString(f.mobs().size()));
        for (int i = 0; i < f.mobs().size(); i++) {
            MobTarget m = f.mobs().get(i);
            String k = "farm.mob." + i + ".";
            p.setProperty(k + "name", m.name());
            p.setProperty(k + "template", m.templateName());
            p.setProperty(k + "enabled", Boolean.toString(m.enabled()));
        }
        TpConfig t = profile.tp() == null ? defaultTpConfig() : profile.tp();
        p.setProperty("tp.enabled", Boolean.toString(t.enabled()));
        p.setProperty("tp.barKey", t.tpBarKey());
        p.setProperty("tp.slotKey", t.tpSlotKey());
        p.setProperty("tp.returnToMainBar", Boolean.toString(t.returnToMainBar()));
        p.setProperty("tp.cooldownMs", Long.toString(t.cooldownMs()));
        p.setProperty("tp.triggerWords", String.join(",", t.triggerWords()));
        if (t.chatRegion() != null) {
            Rect r = t.chatRegion();
            p.setProperty("tp.chat.x", Integer.toString(r.x()));
            p.setProperty("tp.chat.y", Integer.toString(r.y()));
            p.setProperty("tp.chat.width", Integer.toString(r.width()));
            p.setProperty("tp.chat.height", Integer.toString(r.height()));
        }
        p.setProperty("tp.members.count", Integer.toString(t.members().size()));
        for (int i = 0; i < t.members().size(); i++) {
            PartyMember m = t.members().get(i);
            String k = "tp.member." + i + ".";
            p.setProperty(k + "nick", m.nick());
            p.setProperty(k + "x", Integer.toString(m.slotX()));
            p.setProperty(k + "y", Integer.toString(m.slotY()));
            p.setProperty(k + "enabled", Boolean.toString(m.enabled()));
        }
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        try (OutputStream out = Files.newOutputStream(path)) {
            p.store(out, "Kotomate profile");
        }
    }

    private static void writeBar(Properties p, String k, BarSpec b) {
        p.setProperty(k + ".name", b.name());
        p.setProperty(k + ".x", Integer.toString(b.x()));
        p.setProperty(k + ".y", Integer.toString(b.y()));
        p.setProperty(k + ".width", Integer.toString(b.width()));
        p.setProperty(k + ".height", Integer.toString(b.height()));
        p.setProperty(k + ".hueMin", fmt(b.hueMin()));
        p.setProperty(k + ".hueMax", fmt(b.hueMax()));
        p.setProperty(k + ".satMin", fmt(b.satMin()));
        p.setProperty(k + ".valMin", fmt(b.valMin()));
    }

    private static BarSpec readBar(Properties p, String k, BarSpec d) {
        return new BarSpec(p.getProperty(k + ".name", d.name()),
                getInt(p, k + ".x", d.x()), getInt(p, k + ".y", d.y()),
                getInt(p, k + ".width", d.width()), getInt(p, k + ".height", d.height()),
                getDouble(p, k + ".hueMin", d.hueMin()), getDouble(p, k + ".hueMax", d.hueMax()),
                getDouble(p, k + ".satMin", d.satMin()), getDouble(p, k + ".valMin", d.valMin()));
    }

    private static void writePot(Properties p, String k, PotConfig c) {
        p.setProperty(k + ".enabled", Boolean.toString(c.enabled()));
        p.setProperty(k + ".barKey", c.barKey());
        p.setProperty(k + ".slotKey", c.slotKey());
        p.setProperty(k + ".threshold", fmt(c.threshold()));
        p.setProperty(k + ".cooldownMs", Long.toString(c.cooldownMs()));
        p.setProperty(k + ".returnToMainBar", Boolean.toString(c.returnToMainBar()));
    }

    private static PotConfig readPot(Properties p, String k, PotConfig d) {
        return new PotConfig(getBool(p, k + ".enabled", d.enabled()), p.getProperty(k + ".barKey", d.barKey()),
                p.getProperty(k + ".slotKey", d.slotKey()), getDouble(p, k + ".threshold", d.threshold()),
                getLong(p, k + ".cooldownMs", d.cooldownMs()),
                getBool(p, k + ".returnToMainBar", d.returnToMainBar()));
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%s", Double.toString(v));
    }

    private static int getInt(Properties p, String k, int d) {
        String v = p.getProperty(k);
        if (v == null) return d;
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return d;
        }
    }

    private static long getLong(Properties p, String k, long d) {
        String v = p.getProperty(k);
        if (v == null) return d;
        try {
            return Long.parseLong(v.trim());
        } catch (NumberFormatException e) {
            return d;
        }
    }

    private static double getDouble(Properties p, String k, double d) {
        String v = p.getProperty(k);
        if (v == null) return d;
        try {
            return Double.parseDouble(v.trim());
        } catch (NumberFormatException e) {
            return d;
        }
    }

    private static boolean getBool(Properties p, String k, boolean d) {
        String v = p.getProperty(k);
        return v == null ? d : Boolean.parseBoolean(v.trim());
    }
}
