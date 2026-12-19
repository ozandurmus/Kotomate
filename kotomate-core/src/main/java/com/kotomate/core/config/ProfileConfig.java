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

    /**
     * Mage TP settings. When {@code partyRegion} is set, a member is found by reading the names in that part of the
     * screen at TP time, so the party order does not matter; otherwise its saved slot point is clicked.
     * {@code cooldownMs} is the per-member lock after a TP; {@code castMs} is how long to wait for the cast to finish.
     */
    public record TpConfig(boolean enabled, String tpBarKey, String tpSlotKey, boolean returnToMainBar,
                           long cooldownMs, List<String> triggerWords, Rect chatRegion,
                           List<PartyMember> members, Rect partyRegion, long castMs) {
        public static final long DEFAULT_CAST_MS = 2000;
        public static final long DEFAULT_LOCK_MS = 15_000;

        public TpConfig {
            triggerWords = triggerWords == null ? List.of() : List.copyOf(triggerWords);
            members = members == null ? List.of() : List.copyOf(members);
            castMs = Math.max(0, castMs);
        }

        public TpConfig(boolean enabled, String tpBarKey, String tpSlotKey, boolean returnToMainBar,
                        long cooldownMs, List<String> triggerWords, Rect chatRegion, List<PartyMember> members) {
            this(enabled, tpBarKey, tpSlotKey, returnToMainBar, cooldownMs, triggerWords, chatRegion, members, null,
                    DEFAULT_CAST_MS);
        }

        public TpConfig(boolean enabled, String tpBarKey, String tpSlotKey, boolean returnToMainBar,
                        long cooldownMs, List<String> triggerWords, Rect chatRegion, List<PartyMember> members,
                        Rect partyRegion) {
            this(enabled, tpBarKey, tpSlotKey, returnToMainBar, cooldownMs, triggerWords, chatRegion, members,
                    partyRegion, DEFAULT_CAST_MS);
        }

        public TpConfig withCastMs(long v) {
            return new TpConfig(enabled, tpBarKey, tpSlotKey, returnToMainBar, cooldownMs, triggerWords, chatRegion,
                    members, partyRegion, v);
        }

        /** True when the member can be teleported: found by name, or a slot point was picked. */
        public boolean canReach(PartyMember m) {
            return m != null && (partyRegion != null || (m.slotX() > 0 && m.slotY() > 0));
        }

        public TpConfig withEnabled(boolean v) {
            return new TpConfig(v, tpBarKey, tpSlotKey, returnToMainBar, cooldownMs, triggerWords, chatRegion,
                    members, partyRegion, castMs);
        }

        public TpConfig withSlot(String bar, String slot) {
            return new TpConfig(enabled, bar, slot, returnToMainBar, cooldownMs, triggerWords, chatRegion,
                    members, partyRegion, castMs);
        }

        public TpConfig withReturnToMainBar(boolean v) {
            return new TpConfig(enabled, tpBarKey, tpSlotKey, v, cooldownMs, triggerWords, chatRegion, members,
                    partyRegion, castMs);
        }

        public TpConfig withCooldownMs(long v) {
            return new TpConfig(enabled, tpBarKey, tpSlotKey, returnToMainBar, v, triggerWords, chatRegion,
                    members, partyRegion, castMs);
        }

        public TpConfig withTriggerWords(List<String> v) {
            return new TpConfig(enabled, tpBarKey, tpSlotKey, returnToMainBar, cooldownMs, v, chatRegion,
                    members, partyRegion, castMs);
        }

        public TpConfig withChatRegion(Rect v) {
            return new TpConfig(enabled, tpBarKey, tpSlotKey, returnToMainBar, cooldownMs, triggerWords, v,
                    members, partyRegion, castMs);
        }

        public TpConfig withMembers(List<PartyMember> v) {
            return new TpConfig(enabled, tpBarKey, tpSlotKey, returnToMainBar, cooldownMs, triggerWords,
                    chatRegion, v, partyRegion, castMs);
        }

        public TpConfig withPartyRegion(Rect v) {
            return new TpConfig(enabled, tpBarKey, tpSlotKey, returnToMainBar, cooldownMs, triggerWords,
                    chatRegion, members, v, castMs);
        }
    }

    /**
     * The weapons held: one two-handed weapon (off: only {@code weaponSlot} is watched) or a weapon in each hand
     * (on). In the game a right-click on a bag item equips it to the LEFT hand (or both hands for a two-handed
     * weapon); a right-hand weapon must be dragged onto the right-hand slot. With two weapons {@code weaponSlot} /
     * {@code swapItems} are the left hand's (right-click), {@code rightSlot} / {@code rightItems} the right hand's
     * (drag).
     */
    public record DualWield(boolean on, Point2D rightSlot, List<Point2D> rightItems) {
        public static final DualWield OFF = new DualWield(false, null, List.of());

        public DualWield {
            rightItems = rightItems == null ? List.of() : List.copyOf(rightItems);
        }

        public DualWield withOn(boolean v) {
            return new DualWield(v, rightSlot, rightItems);
        }

        public DualWield withRightSlot(Point2D v) {
            return new DualWield(on, v, rightItems);
        }

        public DualWield withRightItems(List<Point2D> v) {
            return new DualWield(on, rightSlot, v);
        }

        /** The right hand is watched: two weapons and its slot picked. */
        public boolean rightWatched() {
            return on && rightSlot != null;
        }
    }

    /** Broken-weapon watch: red-tint probe around the equipped weapon(s), hammer repair and backup item swap. */
    public record RepairConfig(boolean enabled, Point2D weaponSlot, int probeSize, double brokenThreshold,
                               boolean useHammer, String hammerBarKey, String hammerSlotKey,
                               boolean returnToMainBar, boolean swapEnabled, List<Point2D> swapItems,
                               boolean toggleInventory, long cooldownMs, Point2D inventoryButton,
                               DualWield dual, RepairExtras extras) {
        /** Without the Genie / durability options (older callers). */
        public RepairConfig(boolean enabled, Point2D weaponSlot, int probeSize, double brokenThreshold,
                            boolean useHammer, String hammerBarKey, String hammerSlotKey, boolean returnToMainBar,
                            boolean swapEnabled, List<Point2D> swapItems, boolean toggleInventory, long cooldownMs,
                            Point2D inventoryButton, DualWield dual) {
            this(enabled, weaponSlot, probeSize, brokenThreshold, useHammer, hammerBarKey, hammerSlotKey,
                    returnToMainBar, swapEnabled, swapItems, toggleInventory, cooldownMs, inventoryButton, dual,
                    RepairExtras.DEFAULT);
        }

        /** One two-handed weapon (older profiles and callers). */
        public RepairConfig(boolean enabled, Point2D weaponSlot, int probeSize, double brokenThreshold,
                            boolean useHammer, String hammerBarKey, String hammerSlotKey, boolean returnToMainBar,
                            boolean swapEnabled, List<Point2D> swapItems, boolean toggleInventory, long cooldownMs,
                            Point2D inventoryButton) {
            this(enabled, weaponSlot, probeSize, brokenThreshold, useHammer, hammerBarKey, hammerSlotKey,
                    returnToMainBar, swapEnabled, swapItems, toggleInventory, cooldownMs, inventoryButton,
                    DualWield.OFF);
        }

        /** Without an inventory button (older profiles): the inventory is toggled with I. */
        public RepairConfig(boolean enabled, Point2D weaponSlot, int probeSize, double brokenThreshold,
                            boolean useHammer, String hammerBarKey, String hammerSlotKey, boolean returnToMainBar,
                            boolean swapEnabled, List<Point2D> swapItems, boolean toggleInventory, long cooldownMs) {
            this(enabled, weaponSlot, probeSize, brokenThreshold, useHammer, hammerBarKey, hammerSlotKey,
                    returnToMainBar, swapEnabled, swapItems, toggleInventory, cooldownMs, null);
        }

        public RepairConfig {
            swapItems = swapItems == null ? List.of() : List.copyOf(swapItems);
            if (dual == null) dual = DualWield.OFF;
            if (extras == null) extras = RepairExtras.DEFAULT;
            probeSize = Math.max(4, probeSize);
        }

        public RepairConfig withEnabled(boolean v) {
            return new RepairConfig(v, weaponSlot, probeSize, brokenThreshold, useHammer, hammerBarKey,
                    hammerSlotKey, returnToMainBar, swapEnabled, swapItems, toggleInventory, cooldownMs, inventoryButton, dual, extras);
        }

        public RepairConfig withWeaponSlot(Point2D v) {
            return new RepairConfig(enabled, v, probeSize, brokenThreshold, useHammer, hammerBarKey,
                    hammerSlotKey, returnToMainBar, swapEnabled, swapItems, toggleInventory, cooldownMs, inventoryButton, dual, extras);
        }

        public RepairConfig withProbeSize(int v) {
            return new RepairConfig(enabled, weaponSlot, v, brokenThreshold, useHammer, hammerBarKey,
                    hammerSlotKey, returnToMainBar, swapEnabled, swapItems, toggleInventory, cooldownMs, inventoryButton, dual, extras);
        }

        public RepairConfig withBrokenThreshold(double v) {
            return new RepairConfig(enabled, weaponSlot, probeSize, v, useHammer, hammerBarKey,
                    hammerSlotKey, returnToMainBar, swapEnabled, swapItems, toggleInventory, cooldownMs, inventoryButton, dual, extras);
        }

        public RepairConfig withUseHammer(boolean v) {
            return new RepairConfig(enabled, weaponSlot, probeSize, brokenThreshold, v, hammerBarKey,
                    hammerSlotKey, returnToMainBar, swapEnabled, swapItems, toggleInventory, cooldownMs, inventoryButton, dual, extras);
        }

        public RepairConfig withHammerSlot(String bar, String slot) {
            return new RepairConfig(enabled, weaponSlot, probeSize, brokenThreshold, useHammer, bar,
                    slot, returnToMainBar, swapEnabled, swapItems, toggleInventory, cooldownMs, inventoryButton, dual, extras);
        }

        public RepairConfig withReturnToMainBar(boolean v) {
            return new RepairConfig(enabled, weaponSlot, probeSize, brokenThreshold, useHammer, hammerBarKey,
                    hammerSlotKey, v, swapEnabled, swapItems, toggleInventory, cooldownMs, inventoryButton, dual, extras);
        }

        public RepairConfig withSwapEnabled(boolean v) {
            return new RepairConfig(enabled, weaponSlot, probeSize, brokenThreshold, useHammer, hammerBarKey,
                    hammerSlotKey, returnToMainBar, v, swapItems, toggleInventory, cooldownMs, inventoryButton, dual, extras);
        }

        public RepairConfig withSwapItems(List<Point2D> v) {
            return new RepairConfig(enabled, weaponSlot, probeSize, brokenThreshold, useHammer, hammerBarKey,
                    hammerSlotKey, returnToMainBar, swapEnabled, v, toggleInventory, cooldownMs, inventoryButton, dual, extras);
        }

        public RepairConfig withToggleInventory(boolean v) {
            return new RepairConfig(enabled, weaponSlot, probeSize, brokenThreshold, useHammer, hammerBarKey,
                    hammerSlotKey, returnToMainBar, swapEnabled, swapItems, v, cooldownMs, inventoryButton, dual, extras);
        }

        public RepairConfig withCooldownMs(long v) {
            return new RepairConfig(enabled, weaponSlot, probeSize, brokenThreshold, useHammer, hammerBarKey,
                    hammerSlotKey, returnToMainBar, swapEnabled, swapItems, toggleInventory, v, inventoryButton, dual, extras);
        }

        public RepairConfig withInventoryButton(Point2D v) {
            return new RepairConfig(enabled, weaponSlot, probeSize, brokenThreshold, useHammer, hammerBarKey,
                    hammerSlotKey, returnToMainBar, swapEnabled, swapItems, toggleInventory, cooldownMs, v, dual, extras);
        }

        public RepairConfig withDual(DualWield v) {
            return new RepairConfig(enabled, weaponSlot, probeSize, brokenThreshold, useHammer, hammerBarKey,
                    hammerSlotKey, returnToMainBar, swapEnabled, swapItems, toggleInventory, cooldownMs,
                    inventoryButton, v, extras);
        }

        public RepairConfig withExtras(RepairExtras v) {
            return new RepairConfig(enabled, weaponSlot, probeSize, brokenThreshold, useHammer, hammerBarKey,
                    hammerSlotKey, returnToMainBar, swapEnabled, swapItems, toggleInventory, cooldownMs,
                    inventoryButton, dual, v);
        }

        /** "Durability (tooltip)" tracking is on and can run: one two-handed weapon and a tooltip area. */
        public boolean durabilityReady() {
            return extras.durabilityMode() && !dual.on() && extras.tooltipArea() != null && weaponSlot != null;
        }
    }

    /**
     * Two additions to the broken-weapon watch.
     *
     * <p>Genie hammer ({@code genieOnNoWeapon}): with the icon-colour watch, once no healthy weapon is left (the worn
     * one broken, every backup broken), the Knight Genie window is opened ({@code genieButton}), its "Other" tab
     * chosen ({@code genieOtherTab}), "With the genie hammer ... repair weapons" ticked ({@code genieCheckbox}, only
     * when not ticked yet) and the window closed ({@code genieClose}).
     *
     * <p>Durability tracking ({@code durabilityMode}, two-handed weapon only): the user keeps the Genie hammer on; the
     * mouse rests on the worn weapon and its tooltip's "Durability : 1645 / 11000" is read in {@code tooltipArea}.
     * Below {@code durabilityMin} the next backup whose own durability is at least that is equipped; with none left
     * nothing is done (the Genie repairs).
     */
    public record RepairExtras(boolean genieOnNoWeapon, Point2D genieButton, Point2D genieOtherTab,
                               Point2D genieCheckbox, Point2D genieClose, boolean durabilityMode, int durabilityMin,
                               Rect tooltipArea) {
        public static final RepairExtras DEFAULT = new RepairExtras(false, null, null, null, null, false, 400, null);

        public RepairExtras {
            durabilityMin = Math.max(1, durabilityMin);
        }

        /** Every Genie point picked. */
        public boolean genieReady() {
            return genieButton != null && genieOtherTab != null && genieCheckbox != null && genieClose != null;
        }

        public RepairExtras withGenieOnNoWeapon(boolean v) {
            return new RepairExtras(v, genieButton, genieOtherTab, genieCheckbox, genieClose, durabilityMode,
                    durabilityMin, tooltipArea);
        }

        /** {@code kind}: button, other, checkbox or close. */
        public RepairExtras withGeniePoint(String kind, Point2D p) {
            return new RepairExtras(genieOnNoWeapon, "button".equals(kind) ? p : genieButton,
                    "other".equals(kind) ? p : genieOtherTab, "checkbox".equals(kind) ? p : genieCheckbox,
                    "close".equals(kind) ? p : genieClose, durabilityMode, durabilityMin, tooltipArea);
        }

        public RepairExtras withDurabilityMode(boolean v) {
            return new RepairExtras(genieOnNoWeapon, genieButton, genieOtherTab, genieCheckbox, genieClose, v,
                    durabilityMin, tooltipArea);
        }

        public RepairExtras withDurabilityMin(int v) {
            return new RepairExtras(genieOnNoWeapon, genieButton, genieOtherTab, genieCheckbox, genieClose,
                    durabilityMode, v, tooltipArea);
        }

        public RepairExtras withTooltipArea(Rect v) {
            return new RepairExtras(genieOnNoWeapon, genieButton, genieOtherTab, genieCheckbox, genieClose,
                    durabilityMode, durabilityMin, v);
        }
    }

    /**
     * VIP storage dump: a 7x4 inventory grid (s1..s28) calibrated from slot 1 and slot 28, the ticked slots that are
     * watched and deposited (unticked ones, e.g. pots, are never touched) and a learned empty-slot sample: the bag
     * counts as full once every ticked slot looks non-empty.
     */
    public record VipConfig(boolean enabled, Point2D slot1, Point2D slotLast, Point2D vipButton, Point2D vipSlot1,
                            double emptySimilarity, List<Integer> transferSlots, boolean doubleClickButton,
                            boolean enterAfterEach, boolean closeWithEsc, long stepDelayMs) {
        public static final int COLS = 7;
        public static final int ROWS = 4;
        public static final int SLOTS = COLS * ROWS;

        public VipConfig {
            transferSlots = transferSlots == null ? List.of()
                    : transferSlots.stream().filter(n -> n != null && n >= 1 && n <= SLOTS).distinct().sorted()
                    .toList();
        }

        /** True once slot 1 and slot 28 are picked, so every slot centre can be computed. */
        public boolean gridCalibrated() {
            return slot1 != null && slotLast != null && slotLast.x() > slot1.x() && slotLast.y() > slot1.y();
        }

        public double spacingX() {
            return gridCalibrated() ? (slotLast.x() - slot1.x()) / (double) (COLS - 1) : 0;
        }

        public double spacingY() {
            return gridCalibrated() ? (slotLast.y() - slot1.y()) / (double) (ROWS - 1) : 0;
        }

        /** Side of the square sampled around a slot centre (60 % of the smaller spacing). */
        public int probeSize() {
            return Math.max(6, (int) Math.round(Math.min(spacingX(), spacingY()) * 0.6));
        }

        /**
         * Centre of slot {@code n} (1..28, row-major). With {@code vipOpen} the grid is shifted by the offset
         * measured from {@link #vipSlot1} (the inventory moves when the VIP window opens); null if uncalibrated.
         */
        public Point2D slotCenter(int n, boolean vipOpen) {
            if (!gridCalibrated() || n < 1 || n > SLOTS) return null;
            int col = (n - 1) % COLS;
            int row = (n - 1) / COLS;
            int dx = vipOpen && vipSlot1 != null ? vipSlot1.x() - slot1.x() : 0;
            int dy = vipOpen && vipSlot1 != null ? vipSlot1.y() - slot1.y() : 0;
            return new Point2D((int) Math.round(slot1.x() + col * spacingX()) + dx,
                    (int) Math.round(slot1.y() + row * spacingY()) + dy);
        }

        /** True when slot {@code n} is ticked: watched for "full" and deposited. */
        public boolean isTransfer(int n) {
            return transferSlots.contains(n);
        }

        public VipConfig withEnabled(boolean v) {
            return new VipConfig(v, slot1, slotLast, vipButton, vipSlot1, emptySimilarity, transferSlots, doubleClickButton, enterAfterEach, closeWithEsc, stepDelayMs);
        }

        public VipConfig withSlot1(Point2D v) {
            return new VipConfig(enabled, v, slotLast, vipButton, vipSlot1, emptySimilarity, transferSlots, doubleClickButton, enterAfterEach, closeWithEsc, stepDelayMs);
        }

        public VipConfig withSlotLast(Point2D v) {
            return new VipConfig(enabled, slot1, v, vipButton, vipSlot1, emptySimilarity, transferSlots, doubleClickButton, enterAfterEach, closeWithEsc, stepDelayMs);
        }

        public VipConfig withVipButton(Point2D v) {
            return new VipConfig(enabled, slot1, slotLast, v, vipSlot1, emptySimilarity, transferSlots, doubleClickButton, enterAfterEach, closeWithEsc, stepDelayMs);
        }

        public VipConfig withVipSlot1(Point2D v) {
            return new VipConfig(enabled, slot1, slotLast, vipButton, v, emptySimilarity, transferSlots, doubleClickButton, enterAfterEach, closeWithEsc, stepDelayMs);
        }

        public VipConfig withEmptySimilarity(double v) {
            return new VipConfig(enabled, slot1, slotLast, vipButton, vipSlot1, v, transferSlots, doubleClickButton, enterAfterEach, closeWithEsc, stepDelayMs);
        }

        public VipConfig withTransferSlots(List<Integer> v) {
            return new VipConfig(enabled, slot1, slotLast, vipButton, vipSlot1, emptySimilarity, v, doubleClickButton, enterAfterEach, closeWithEsc, stepDelayMs);
        }

        public VipConfig withDoubleClickButton(boolean v) {
            return new VipConfig(enabled, slot1, slotLast, vipButton, vipSlot1, emptySimilarity, transferSlots, v, enterAfterEach, closeWithEsc, stepDelayMs);
        }

        public VipConfig withEnterAfterEach(boolean v) {
            return new VipConfig(enabled, slot1, slotLast, vipButton, vipSlot1, emptySimilarity, transferSlots, doubleClickButton, v, closeWithEsc, stepDelayMs);
        }

        public VipConfig withCloseWithEsc(boolean v) {
            return new VipConfig(enabled, slot1, slotLast, vipButton, vipSlot1, emptySimilarity, transferSlots, doubleClickButton, enterAfterEach, v, stepDelayMs);
        }

        public VipConfig withStepDelayMs(long v) {
            return new VipConfig(enabled, slot1, slotLast, vipButton, vipSlot1, emptySimilarity, transferSlots, doubleClickButton, enterAfterEach, closeWithEsc, v);
        }
    }

    /**
     * Live-session safety tools: dry run (log inputs instead of sending them), black-box recording, death /
     * disconnect / frozen-screen detection and phone notifications (Telegram bot and / or Discord webhook).
     */
    public record SafetyConfig(boolean dryRun, boolean blackBox, boolean deathByHp, Point2D deathAnchor,
                               Point2D disconnectAnchor, boolean freezeCheck, int freezeSeconds, boolean alerts,
                               String telegramToken, String telegramChatId, String discordWebhook) {
        public SafetyConfig {
            freezeSeconds = Math.max(5, freezeSeconds);
            telegramToken = telegramToken == null ? "" : telegramToken.strip();
            telegramChatId = telegramChatId == null ? "" : telegramChatId.strip();
            discordWebhook = discordWebhook == null ? "" : discordWebhook.strip();
        }

        public boolean telegramReady() {
            return !telegramToken.isEmpty() && !telegramChatId.isEmpty();
        }

        public boolean discordReady() {
            return !discordWebhook.isEmpty();
        }

        public SafetyConfig withDryRun(boolean v) {
            return new SafetyConfig(v, blackBox, deathByHp, deathAnchor, disconnectAnchor, freezeCheck, freezeSeconds,
                    alerts, telegramToken, telegramChatId, discordWebhook);
        }

        public SafetyConfig withBlackBox(boolean v) {
            return new SafetyConfig(dryRun, v, deathByHp, deathAnchor, disconnectAnchor, freezeCheck, freezeSeconds,
                    alerts, telegramToken, telegramChatId, discordWebhook);
        }

        public SafetyConfig withDeathByHp(boolean v) {
            return new SafetyConfig(dryRun, blackBox, v, deathAnchor, disconnectAnchor, freezeCheck, freezeSeconds,
                    alerts, telegramToken, telegramChatId, discordWebhook);
        }

        public SafetyConfig withDeathAnchor(Point2D v) {
            return new SafetyConfig(dryRun, blackBox, deathByHp, v, disconnectAnchor, freezeCheck, freezeSeconds,
                    alerts, telegramToken, telegramChatId, discordWebhook);
        }

        public SafetyConfig withDisconnectAnchor(Point2D v) {
            return new SafetyConfig(dryRun, blackBox, deathByHp, deathAnchor, v, freezeCheck, freezeSeconds,
                    alerts, telegramToken, telegramChatId, discordWebhook);
        }

        public SafetyConfig withFreezeCheck(boolean on, int seconds) {
            return new SafetyConfig(dryRun, blackBox, deathByHp, deathAnchor, disconnectAnchor, on, seconds,
                    alerts, telegramToken, telegramChatId, discordWebhook);
        }

        public SafetyConfig withAlerts(boolean v) {
            return new SafetyConfig(dryRun, blackBox, deathByHp, deathAnchor, disconnectAnchor, freezeCheck,
                    freezeSeconds, v, telegramToken, telegramChatId, discordWebhook);
        }

        public SafetyConfig withTelegram(String token, String chatId) {
            return new SafetyConfig(dryRun, blackBox, deathByHp, deathAnchor, disconnectAnchor, freezeCheck,
                    freezeSeconds, alerts, token, chatId, discordWebhook);
        }

        public SafetyConfig withDiscordWebhook(String v) {
            return new SafetyConfig(dryRun, blackBox, deathByHp, deathAnchor, disconnectAnchor, freezeCheck,
                    freezeSeconds, alerts, telegramToken, telegramChatId, v);
        }
    }

    /** What to do when the potions run out. */
    public enum PotOutAction { WARN, TOWN, STOP_ATTACK }

    /**
     * Potion supply: a third "Minör" potion (HP threshold, only while MP is at least {@code minorMinMp}), the
     * out-of-potions check (bar stays low although pots are pressed) with its action, automatic town at an HP
     * level, and how town is done (a skill-bar slot such as a town scroll, then an optional click e.g. on the
     * town button). With {@code minorWithFarm} the melee farm (Asas, Warrior) switches the minor potion on and off
     * together with "Farm Aktif".
     */
    public record SupplyConfig(PotConfig minor, double minorMinMp, boolean potOutCheck, PotOutAction potOutAction,
                               boolean autoTown, double autoTownHp, String townBarKey, String townSlotKey,
                               Point2D townClick, boolean minorWithFarm) {
        public SupplyConfig {
            if (minor == null) minor = new PotConfig(false, "F1", "DIGIT_8", 0.80, 600, true);
            if (potOutAction == null) potOutAction = PotOutAction.WARN;
            if (townBarKey == null || townBarKey.isBlank()) townBarKey = "F1";
            if (townSlotKey == null) townSlotKey = "";
        }

        public SupplyConfig(PotConfig minor, double minorMinMp, boolean potOutCheck, PotOutAction potOutAction,
                            boolean autoTown, double autoTownHp, String townBarKey, String townSlotKey,
                            Point2D townClick) {
            this(minor, minorMinMp, potOutCheck, potOutAction, autoTown, autoTownHp, townBarKey, townSlotKey,
                    townClick, false);
        }

        public SupplyConfig withMinorWithFarm(boolean v) {
            return new SupplyConfig(minor, minorMinMp, potOutCheck, potOutAction, autoTown, autoTownHp, townBarKey,
                    townSlotKey, townClick, v);
        }

        public boolean townReady() {
            return !townSlotKey.isBlank() || townClick != null;
        }

        public SupplyConfig withMinor(PotConfig v, double minMp) {
            return new SupplyConfig(v, minMp, potOutCheck, potOutAction, autoTown, autoTownHp, townBarKey,
                    townSlotKey, townClick, minorWithFarm);
        }

        public SupplyConfig withPotOut(boolean on, PotOutAction action) {
            return new SupplyConfig(minor, minorMinMp, on, action, autoTown, autoTownHp, townBarKey, townSlotKey,
                    townClick, minorWithFarm);
        }

        public SupplyConfig withAutoTown(boolean on, double hp) {
            return new SupplyConfig(minor, minorMinMp, potOutCheck, potOutAction, on, hp, townBarKey, townSlotKey,
                    townClick, minorWithFarm);
        }

        public SupplyConfig withTownKeys(String bar, String slot) {
            return new SupplyConfig(minor, minorMinMp, potOutCheck, potOutAction, autoTown, autoTownHp, bar, slot,
                    townClick, minorWithFarm);
        }

        public SupplyConfig withTownClick(Point2D v) {
            return new SupplyConfig(minor, minorMinMp, potOutCheck, potOutAction, autoTown, autoTownHp, townBarKey,
                    townSlotKey, v, minorWithFarm);
        }
    }

    /**
     * Recovery-weapon swap: when {@code bar} ("hp" or "mp") drops below {@code low} the recovery weapon is equipped,
     * when it rises above {@code high} the main weapon goes back on. The other weapon always sits in
     * {@code swapSlot} (inventory); it is equipped by a right-click there or, with {@code drag}, by dragging it onto
     * {@code equippedSlot}. Learned samples of both weapons at {@code equippedSlot} confirm what is worn.
     */
    public record WeaponSwapConfig(boolean enabled, String bar, double low, double high, Point2D equippedSlot,
                                   Point2D swapSlot, boolean drag) {
        public WeaponSwapConfig {
            bar = "hp".equals(bar) ? "hp" : "mp";
            low = Math.max(0, Math.min(1, low));
            high = Math.max(low, Math.min(1, high));
        }

        public boolean ready() {
            return swapSlot != null && (!drag || equippedSlot != null);
        }

        public WeaponSwapConfig withEnabled(boolean v) {
            return new WeaponSwapConfig(v, bar, low, high, equippedSlot, swapSlot, drag);
        }

        public WeaponSwapConfig withRule(String b, double lo, double hi) {
            return new WeaponSwapConfig(enabled, b, lo, hi, equippedSlot, swapSlot, drag);
        }

        public WeaponSwapConfig withEquippedSlot(Point2D v) {
            return new WeaponSwapConfig(enabled, bar, low, high, v, swapSlot, drag);
        }

        public WeaponSwapConfig withSwapSlot(Point2D v) {
            return new WeaponSwapConfig(enabled, bar, low, high, equippedSlot, v, drag);
        }

        public WeaponSwapConfig withDrag(boolean v) {
            return new WeaponSwapConfig(enabled, bar, low, high, equippedSlot, swapSlot, v);
        }
    }

    /**
     * Session limits and extras: stop after {@code maxMinutes} (0 = off) or at {@code stopAt} ("HH:mm", blank =
     * off), a stats summary to the phone every {@code summaryMinutes} (0 = off), a screenshot with each alert,
     * Telegram commands, a no-target watchdog ({@code noTargetSeconds}, 0 = off) and random jitter (px) around
     * the nova points.
     */
    public record SessionConfig(int maxMinutes, String stopAt, int summaryMinutes, boolean alertPhotos,
                                boolean telegramCommands, int noTargetSeconds, int novaJitterPx) {
        public SessionConfig {
            maxMinutes = Math.max(0, maxMinutes);
            stopAt = stopAt == null ? "" : stopAt.strip();
            summaryMinutes = Math.max(0, summaryMinutes);
            noTargetSeconds = Math.max(0, noTargetSeconds);
            novaJitterPx = Math.max(0, Math.min(60, novaJitterPx));
        }

        /** The stop time as minutes after midnight, or -1 when unset / malformed. */
        public int stopAtMinutes() {
            String[] hm = stopAt.split(":");
            if (hm.length != 2) return -1;
            try {
                int h = Integer.parseInt(hm[0].trim());
                int m = Integer.parseInt(hm[1].trim());
                return h >= 0 && h < 24 && m >= 0 && m < 60 ? h * 60 + m : -1;
            } catch (NumberFormatException e) {
                return -1;
            }
        }

        public SessionConfig withLimits(int minutes, String at) {
            return new SessionConfig(minutes, at, summaryMinutes, alertPhotos, telegramCommands, noTargetSeconds,
                    novaJitterPx);
        }

        public SessionConfig withSummaryMinutes(int v) {
            return new SessionConfig(maxMinutes, stopAt, v, alertPhotos, telegramCommands, noTargetSeconds,
                    novaJitterPx);
        }

        public SessionConfig withAlertPhotos(boolean v) {
            return new SessionConfig(maxMinutes, stopAt, summaryMinutes, v, telegramCommands, noTargetSeconds,
                    novaJitterPx);
        }

        public SessionConfig withTelegramCommands(boolean v) {
            return new SessionConfig(maxMinutes, stopAt, summaryMinutes, alertPhotos, v, noTargetSeconds,
                    novaJitterPx);
        }

        public SessionConfig withNoTargetSeconds(int v) {
            return new SessionConfig(maxMinutes, stopAt, summaryMinutes, alertPhotos, telegramCommands, v,
                    novaJitterPx);
        }

        public SessionConfig withNovaJitterPx(int v) {
            return new SessionConfig(maxMinutes, stopAt, summaryMinutes, alertPhotos, telegramCommands,
                    noTargetSeconds, v);
        }
    }

    public record Profile(String mainSkillBar, BarSpec hpBar, BarSpec mpBar, PotConfig hpPot, PotConfig mpPot,
                          boolean critGuardEnabled, double critThreshold, String critAction, FarmConfig farm,
                          TpConfig tp, RepairConfig repair, VipConfig vip, Point2D inventoryAnchor,
                          SafetyConfig safety, SupplyConfig supply, WeaponSwapConfig weaponSwap,
                          SessionConfig session, RouteConfig route, AsasConfig asas,
                          WarriorConfig warrior, BuffConfig asasBuffs, ArcherConfig archer) {
        public Profile {
            if (asasBuffs == null) asasBuffs = defaultAsasBuffs();
            if (archer == null) archer = defaultArcherConfig();
            if (asas == null) asas = defaultAsasConfig();
            if (warrior == null) warrior = defaultWarriorConfig();
            if (tp == null) tp = defaultTpConfig();
            if (repair == null) repair = defaultRepairConfig();
            if (vip == null) vip = defaultVipConfig();
            if (safety == null) safety = defaultSafetyConfig();
            if (supply == null) supply = defaultSupplyConfig();
            if (weaponSwap == null) weaponSwap = defaultWeaponSwapConfig();
            if (session == null) session = defaultSessionConfig();
            if (route == null) route = defaultRouteConfig();
        }

        /** Without an archer section (older callers): the archer combo stays off. */
        public Profile(String mainSkillBar, BarSpec hpBar, BarSpec mpBar, PotConfig hpPot, PotConfig mpPot,
                       boolean critGuardEnabled, double critThreshold, String critAction, FarmConfig farm,
                       TpConfig tp, RepairConfig repair, VipConfig vip, Point2D inventoryAnchor,
                       SafetyConfig safety, SupplyConfig supply, WeaponSwapConfig weaponSwap,
                       SessionConfig session, RouteConfig route, AsasConfig asas, WarriorConfig warrior,
                       BuffConfig asasBuffs) {
            this(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction, farm, tp,
                    repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, route, asas, warrior, asasBuffs,
                    null);
        }

        /** Without a warrior section (older callers): the warrior combo stays off. */
        public Profile(String mainSkillBar, BarSpec hpBar, BarSpec mpBar, PotConfig hpPot, PotConfig mpPot,
                       boolean critGuardEnabled, double critThreshold, String critAction, FarmConfig farm,
                       TpConfig tp, RepairConfig repair, VipConfig vip, Point2D inventoryAnchor,
                       SafetyConfig safety, SupplyConfig supply, WeaponSwapConfig weaponSwap,
                       SessionConfig session, RouteConfig route, AsasConfig asas) {
            this(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction, farm, tp,
                    repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, route, asas, null, null);
        }

        /** Without assassin buffs (older callers): the default, all off. */
        public Profile(String mainSkillBar, BarSpec hpBar, BarSpec mpBar, PotConfig hpPot, PotConfig mpPot,
                       boolean critGuardEnabled, double critThreshold, String critAction, FarmConfig farm,
                       TpConfig tp, RepairConfig repair, VipConfig vip, Point2D inventoryAnchor,
                       SafetyConfig safety, SupplyConfig supply, WeaponSwapConfig weaponSwap,
                       SessionConfig session, RouteConfig route, AsasConfig asas, WarriorConfig warrior) {
            this(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction, farm, tp,
                    repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, route, asas, warrior, null);
        }

        /** Without an assassin section (older callers): the mage farm stays the active class. */
        public Profile(String mainSkillBar, BarSpec hpBar, BarSpec mpBar, PotConfig hpPot, PotConfig mpPot,
                       boolean critGuardEnabled, double critThreshold, String critAction, FarmConfig farm,
                       TpConfig tp, RepairConfig repair, VipConfig vip, Point2D inventoryAnchor,
                       SafetyConfig safety, SupplyConfig supply, WeaponSwapConfig weaponSwap,
                       SessionConfig session, RouteConfig route) {
            this(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction, farm, tp,
                    repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, route, null);
        }

        /** Without a route section (older callers): the repair route stays off. */
        public Profile(String mainSkillBar, BarSpec hpBar, BarSpec mpBar, PotConfig hpPot, PotConfig mpPot,
                       boolean critGuardEnabled, double critThreshold, String critAction, FarmConfig farm,
                       TpConfig tp, RepairConfig repair, VipConfig vip, Point2D inventoryAnchor,
                       SafetyConfig safety, SupplyConfig supply, WeaponSwapConfig weaponSwap,
                       SessionConfig session) {
            this(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction, farm, tp,
                    repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, null);
        }

        public Profile(String mainSkillBar, BarSpec hpBar, BarSpec mpBar, PotConfig hpPot, PotConfig mpPot,
                       boolean critGuardEnabled, double critThreshold, String critAction, FarmConfig farm,
                       TpConfig tp, RepairConfig repair, VipConfig vip, Point2D inventoryAnchor,
                       SafetyConfig safety, SupplyConfig supply, WeaponSwapConfig weaponSwap) {
            this(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction, farm, tp,
                    repair, vip, inventoryAnchor, safety, supply, weaponSwap, null);
        }

        public Profile(String mainSkillBar, BarSpec hpBar, BarSpec mpBar, PotConfig hpPot, PotConfig mpPot,
                       boolean critGuardEnabled, double critThreshold, String critAction, FarmConfig farm,
                       TpConfig tp, RepairConfig repair, VipConfig vip, Point2D inventoryAnchor,
                       SafetyConfig safety, SupplyConfig supply) {
            this(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction, farm, tp,
                    repair, vip, inventoryAnchor, safety, supply, null, null);
        }

        public Profile(String mainSkillBar, BarSpec hpBar, BarSpec mpBar, PotConfig hpPot, PotConfig mpPot,
                       boolean critGuardEnabled, double critThreshold, String critAction, FarmConfig farm,
                       TpConfig tp, RepairConfig repair, VipConfig vip, Point2D inventoryAnchor,
                       SafetyConfig safety) {
            this(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction, farm, tp,
                    repair, vip, inventoryAnchor, safety, null, null, null);
        }

        public Profile(String mainSkillBar, BarSpec hpBar, BarSpec mpBar, PotConfig hpPot, PotConfig mpPot,
                       boolean critGuardEnabled, double critThreshold, String critAction, FarmConfig farm,
                       TpConfig tp, RepairConfig repair, VipConfig vip, Point2D inventoryAnchor) {
            this(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction, farm, tp,
                    repair, vip, inventoryAnchor, null, null, null, null);
        }

        public Profile(String mainSkillBar, BarSpec hpBar, BarSpec mpBar, PotConfig hpPot, PotConfig mpPot,
                       boolean critGuardEnabled, double critThreshold, String critAction, FarmConfig farm,
                       TpConfig tp, RepairConfig repair, VipConfig vip) {
            this(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction, farm, tp,
                    repair, vip, null, null);
        }

        public Profile(String mainSkillBar, BarSpec hpBar, BarSpec mpBar, PotConfig hpPot, PotConfig mpPot,
                       boolean critGuardEnabled, double critThreshold, String critAction, FarmConfig farm,
                       TpConfig tp) {
            this(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction, farm, tp,
                    null, null);
        }

        public Profile(String mainSkillBar, BarSpec hpBar, BarSpec mpBar, PotConfig hpPot, PotConfig mpPot,
                       boolean critGuardEnabled, double critThreshold, String critAction, FarmConfig farm) {
            this(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction, farm,
                    defaultTpConfig());
        }

        public Profile withMainSkillBar(String v) {
            return new Profile(v, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction, farm, tp, repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, route, asas, warrior, asasBuffs, archer);
        }

        public Profile withHpBar(BarSpec v) {
            return new Profile(mainSkillBar, v, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, tp, repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, route, asas, warrior, asasBuffs, archer);
        }

        public Profile withMpBar(BarSpec v) {
            return new Profile(mainSkillBar, hpBar, v, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, tp, repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, route, asas, warrior, asasBuffs, archer);
        }

        public Profile withHpPot(PotConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, v, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, tp, repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, route, asas, warrior, asasBuffs, archer);
        }

        public Profile withMpPot(PotConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, v, critGuardEnabled, critThreshold, critAction,
                    farm, tp, repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, route, asas, warrior, asasBuffs, archer);
        }

        public Profile withCritGuardEnabled(boolean v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, v, critThreshold, critAction, farm, tp, repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, route, asas, warrior, asasBuffs, archer);
        }

        public Profile withCritThreshold(double v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, v, critAction, farm, tp, repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, route, asas, warrior, asasBuffs, archer);
        }

        public Profile withFarm(FarmConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    v, tp, repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, route, asas, warrior, asasBuffs, archer);
        }

        public Profile withTp(TpConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, v, repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, route, asas, warrior, asasBuffs, archer);
        }

        public Profile withRepair(RepairConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, tp, v, vip, inventoryAnchor, safety, supply, weaponSwap, session, route, asas, warrior, asasBuffs, archer);
        }

        public Profile withVip(VipConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, tp, repair, v, inventoryAnchor, safety, supply, weaponSwap, session, route, asas, warrior, asasBuffs, archer);
        }

        /** Point on the inventory window whose learned sample proves the inventory is open (null: unset). */
        public Profile withInventoryAnchor(Point2D v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, tp, repair, vip, v, safety, supply, weaponSwap, session, route, asas, warrior, asasBuffs, archer);
        }

        public Profile withSafety(SafetyConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, tp, repair, vip, inventoryAnchor, v, supply, weaponSwap, session, route, asas, warrior, asasBuffs, archer);
        }

        public Profile withSupply(SupplyConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, tp, repair, vip, inventoryAnchor, safety, v, weaponSwap, session, route, asas, warrior, asasBuffs, archer);
        }

        public Profile withWeaponSwap(WeaponSwapConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, tp, repair, vip, inventoryAnchor, safety, supply, v, session, route, asas, warrior, asasBuffs, archer);
        }

        public Profile withSession(SessionConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, tp, repair, vip, inventoryAnchor, safety, supply, weaponSwap, v, route, asas, warrior, asasBuffs,
                    archer);
        }

        public Profile withAsas(AsasConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, tp, repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, route, v, warrior, asasBuffs, archer);
        }

        public Profile withAsasBuffs(BuffConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, tp, repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, route, asas, warrior, v, archer);
        }

        public Profile withWarrior(WarriorConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, tp, repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, route, asas, v, asasBuffs, archer);
        }

        public Profile withArcher(ArcherConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, tp, repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, route, asas, warrior,
                    asasBuffs, v);
        }

        public Profile withRoute(RouteConfig v) {
            return new Profile(mainSkillBar, hpBar, mpBar, hpPot, mpPot, critGuardEnabled, critThreshold, critAction,
                    farm, tp, repair, vip, inventoryAnchor, safety, supply, weaponSwap, session, v, asas, warrior, asasBuffs, archer);
        }
    }

    /**
     * Repair route (town, walk a recorded route to the repair NPC, repair, chat line). Off by default. Screen points
     * are relative to the game window's top-left corner (so moving the window does not break them); the defaults
     * were measured on a 1600x900 game window at the screen's top-left corner.
     *
     * @param routeName       recorded route to walk from the town arrival point (see {@code RouteStore})
     * @param coordRegion     where the player's "Zone X, Y" text is drawn, relative to the game window's client
     *                        area (null: {@link #DEFAULT_COORD_REGION})
     * @param npcClick        the repair NPC once the route's last waypoint is reached; only used when its name
     *                        label is not found on screen (null: the label must be found)
     * @param repairMenu      the "I want to make repairs." option in the NPC dialog
     * @param repairItems     equipped item slots clicked one by one in the repair window (there is no "repair
     *                        all"); empty: the repair section's weapon slot
     * @param closeButton     the repair (inventory) window's close X (null: Escape)
     * @param chatLine        chat line sent at the end ("" sends nothing)
     * @param townWaitMs      wait after the town key for the zone to load
     * @param stepTimeoutMs   longest time any single step may take before the route aborts
     * @param arriveRadius    distance (game units) at which a waypoint counts as reached
     */
    public record RouteConfig(boolean enabled, String routeName, Rect coordRegion, Point2D npcClick,
                              Point2D repairMenu, List<Point2D> repairItems, Point2D closeButton, String chatLine,
                              long townWaitMs, long stepTimeoutMs, int arriveRadius) {
        public static final String DEFAULT_ROUTE = "sundries";
        /**
         * Coordinate text under the HP/MP bars, relative to the game's client area, zone name included (the reader
         * takes the last two numbers, so a longer zone name does not matter). Measured at 1600x900 client size.
         */
        public static final Rect DEFAULT_COORD_REGION = new Rect(50, 68, 140, 26);
        /** "I want to make repairs." in the Sundries dialog (window-relative). */
        public static final Point2D DEFAULT_REPAIR_MENU = new Point2D(1255, 322);
        /** Equipped weapon slot in the repair-mode inventory (window-relative). */
        public static final Point2D DEFAULT_WEAPON_ITEM = new Point2D(1443, 310);
        /** Inventory window close X (window-relative). */
        public static final Point2D DEFAULT_CLOSE = new Point2D(1565, 137);

        /** The configured coordinate region, or the default. */
        public Rect coordRegionOrDefault() {
            return coordRegion != null ? coordRegion : DEFAULT_COORD_REGION;
        }

        public RouteConfig {
            if (routeName == null || routeName.isBlank()) routeName = DEFAULT_ROUTE;
            if (chatLine == null) chatLine = "";
            repairItems = repairItems == null ? List.of() : List.copyOf(repairItems);
            townWaitMs = Math.max(0, townWaitMs);
            stepTimeoutMs = Math.max(1_000, stepTimeoutMs);
            arriveRadius = Math.max(1, arriveRadius);
        }

        public RouteConfig withEnabled(boolean v) {
            return new RouteConfig(v, routeName, coordRegion, npcClick, repairMenu, repairItems, closeButton, chatLine,
                    townWaitMs, stepTimeoutMs, arriveRadius);
        }

        public RouteConfig withRouteName(String v) {
            return new RouteConfig(enabled, v, coordRegion, npcClick, repairMenu, repairItems, closeButton, chatLine,
                    townWaitMs, stepTimeoutMs, arriveRadius);
        }

        public RouteConfig withCoordRegion(Rect v) {
            return new RouteConfig(enabled, routeName, v, npcClick, repairMenu, repairItems, closeButton, chatLine,
                    townWaitMs, stepTimeoutMs, arriveRadius);
        }

        public RouteConfig withClicks(Point2D npc, Point2D menu, List<Point2D> items, Point2D close) {
            return new RouteConfig(enabled, routeName, coordRegion, npc, menu, items, close, chatLine, townWaitMs,
                    stepTimeoutMs, arriveRadius);
        }

        public RouteConfig withChatLine(String v) {
            return new RouteConfig(enabled, routeName, coordRegion, npcClick, repairMenu, repairItems, closeButton, v,
                    townWaitMs, stepTimeoutMs, arriveRadius);
        }
    }

    /**
     * Assassin farm: every turn presses Z (optional), R, the first skill in list order whose own cooldown is over,
     * then R again (optional; R cancels the skill animation). With no skill ready the turn is Z/R only. Shares
     * "Farm Aktif" and the target nameplates with the mage farm; {@code active} picks assassin over mage.
     *
     * @param skills       priority order; each skill's {@code cooldownMs} is its in-game cooldown
     * @param keyGapMs     wait between the keys of one turn (Z, R, skill, R)
     * @param skillWaitMs  wait after a skill turn before the next turn (too short: "skill failed")
     * @param searchZMs    gap between Z presses while no wanted mob is selected (every Z turns the character to
     *                     the mob it picks, so a short gap keeps it spinning after moving mobs)
     * @param defendWhenHit while HP is dropping, attack whatever attacks the character even if its name is not in
     *                      the list (a mob that hits you stays until it dies)
     * @param defendMs      how long after the last HP drop the defence goes on before the name check returns
     * @param center        farm spot in game coordinates ("Merkez belirle"), null: no leash
     * @param leashRadius   when no fight is going on and the character is farther than this (game units) from
     *                      {@code center}, it walks back to it
     * @param readCooldown  read whether a skill is ready from its icon on the visible skill bar instead of trusting
     *                      the timer alone (a press the game swallowed is pressed again)
     * @param barSlot1      screen centre of slot 1 of the visible skill bar, null until picked
     * @param slotStep      offset from slot 1's centre to slot 2's (the bar may be horizontal or vertical), null
     *                      until picked
     * @param readBar       the bar (F1..) whose icons are read; skills on other bars use the timer
     * @param readyThreshold similarity to the learned "ready" icon from which a skill counts as ready
     * @param barKeyOnChange press the bar key (F1..) only when the skill is on another bar than the last one pressed
     * @param mrx           assassin "MRX" rhythm: Z (when {@code zBeforeSkill}), R, skill {@code mrxGapMs} apart,
     *                      then nothing (or R every {@code rRepeatMs} with {@code rSpam}) until {@code attackMs}
     *                      after the skill press; {@code keyGapMs} / {@code skillWaitMs} are not used
     * @param attackMs      MRX "Atak hızı": from one skill press to the start of the next turn
     * @param rRepeatMs     MRX "R aralığı": wait between the R presses of "Arada R spam"
     * @param rSpam         MRX "Arada R spam": R repeated while waiting for the next turn
     * @param mrxGapMs      MRX "Tuş arası": small wait between Z, R and the skill (they never go at the same instant)
     */
    public record AsasConfig(boolean active, List<SkillSlot> skills, boolean zBeforeSkill, boolean rAfterSkill,
                             long keyGapMs, long skillWaitMs, long searchZMs, boolean defendWhenHit, long defendMs,
                             Point2D center, int leashRadius, boolean readCooldown, Point2D barSlot1, Point2D slotStep,
                             String readBar, double readyThreshold, boolean barKeyOnChange, boolean mrx,
                             long attackMs, long rRepeatMs, boolean rSpam, long mrxGapMs) {
        public static final long DEFAULT_ATTACK_MS = 680;
        public static final long DEFAULT_R_REPEAT_MS = 10;
        public static final long DEFAULT_MRX_GAP_MS = 30;
        public static final long DEFAULT_SEARCH_Z_MS = 1_500;
        public static final long DEFAULT_DEFEND_MS = 4_000;
        public static final int DEFAULT_LEASH_RADIUS = 15;
        public static final double DEFAULT_READY_THRESHOLD = 0.90;
        /** Slot keys in bar order: slot i (0-based) is {@code SLOT_KEYS.get(i)}. */
        public static final List<String> SLOT_KEYS = List.of("DIGIT_1", "DIGIT_2", "DIGIT_3", "DIGIT_4", "DIGIT_5",
                "DIGIT_6", "DIGIT_7", "DIGIT_8", "DIGIT_9", "DIGIT_0");

        public AsasConfig {
            skills = skills == null ? List.of() : List.copyOf(skills);
            keyGapMs = Math.max(0, keyGapMs);
            skillWaitMs = Math.max(0, skillWaitMs);
            searchZMs = Math.max(200, searchZMs);
            defendMs = Math.max(500, defendMs);
            leashRadius = Math.max(3, leashRadius);
            if (slotStep != null && slotStep.x() == 0 && slotStep.y() == 0) slotStep = null;
            readBar = readBar == null || readBar.isBlank() ? "F1" : readBar.strip();
            if (!(readyThreshold > 0 && readyThreshold <= 1)) readyThreshold = DEFAULT_READY_THRESHOLD;
            attackMs = Math.max(100, attackMs);
            rRepeatMs = Math.max(1, rRepeatMs);
            mrxGapMs = Math.max(0, mrxGapMs);
        }

        public AsasConfig(boolean active, List<SkillSlot> skills, boolean zBeforeSkill, boolean rAfterSkill,
                          long keyGapMs, long skillWaitMs, long searchZMs, boolean defendWhenHit, long defendMs,
                          Point2D center, int leashRadius, boolean readCooldown, Point2D barSlot1, Point2D slotStep,
                          String readBar, double readyThreshold, boolean barKeyOnChange) {
            this(active, skills, zBeforeSkill, rAfterSkill, keyGapMs, skillWaitMs, searchZMs, defendWhenHit, defendMs,
                    center, leashRadius, readCooldown, barSlot1, slotStep, readBar, readyThreshold, barKeyOnChange,
                    false, DEFAULT_ATTACK_MS, DEFAULT_R_REPEAT_MS, false, DEFAULT_MRX_GAP_MS);
        }

        public AsasConfig withMrx(boolean on, long attack, long rRepeat, boolean spam, long gap) {
            return new AsasConfig(active, skills, zBeforeSkill, rAfterSkill, keyGapMs, skillWaitMs, searchZMs,
                    defendWhenHit, defendMs, center, leashRadius, readCooldown, barSlot1, slotStep, readBar,
                    readyThreshold, barKeyOnChange, on, attack, rRepeat, spam, gap);
        }

        public AsasConfig(boolean active, List<SkillSlot> skills, boolean zBeforeSkill, boolean rAfterSkill,
                          long keyGapMs, long skillWaitMs, long searchZMs, boolean defendWhenHit, long defendMs,
                          Point2D center, int leashRadius) {
            this(active, skills, zBeforeSkill, rAfterSkill, keyGapMs, skillWaitMs, searchZMs, defendWhenHit, defendMs,
                    center, leashRadius, false, null, null, "F1", DEFAULT_READY_THRESHOLD, true);
        }

        public AsasConfig(boolean active, List<SkillSlot> skills, boolean zBeforeSkill, boolean rAfterSkill,
                          long keyGapMs, long skillWaitMs, long searchZMs, boolean defendWhenHit, long defendMs) {
            this(active, skills, zBeforeSkill, rAfterSkill, keyGapMs, skillWaitMs, searchZMs, defendWhenHit, defendMs,
                    null, DEFAULT_LEASH_RADIUS);
        }

        public AsasConfig(boolean active, List<SkillSlot> skills, boolean zBeforeSkill, boolean rAfterSkill,
                          long keyGapMs, long skillWaitMs, long searchZMs) {
            this(active, skills, zBeforeSkill, rAfterSkill, keyGapMs, skillWaitMs, searchZMs, true,
                    DEFAULT_DEFEND_MS);
        }

        public AsasConfig(boolean active, List<SkillSlot> skills, boolean zBeforeSkill, boolean rAfterSkill,
                          long keyGapMs, long skillWaitMs) {
            this(active, skills, zBeforeSkill, rAfterSkill, keyGapMs, skillWaitMs, DEFAULT_SEARCH_Z_MS);
        }

        public AsasConfig withActive(boolean v) {
            return new AsasConfig(v, skills, zBeforeSkill, rAfterSkill, keyGapMs, skillWaitMs, searchZMs,
                    defendWhenHit, defendMs, center, leashRadius, readCooldown, barSlot1, slotStep, readBar,
                    readyThreshold, barKeyOnChange, mrx, attackMs, rRepeatMs, rSpam, mrxGapMs);
        }

        public AsasConfig withSkills(List<SkillSlot> v) {
            return new AsasConfig(active, v, zBeforeSkill, rAfterSkill, keyGapMs, skillWaitMs, searchZMs,
                    defendWhenHit, defendMs, center, leashRadius, readCooldown, barSlot1, slotStep, readBar,
                    readyThreshold, barKeyOnChange, mrx, attackMs, rRepeatMs, rSpam, mrxGapMs);
        }

        public AsasConfig withCenter(Point2D v) {
            return new AsasConfig(active, skills, zBeforeSkill, rAfterSkill, keyGapMs, skillWaitMs, searchZMs,
                    defendWhenHit, defendMs, v, leashRadius, readCooldown, barSlot1, slotStep, readBar,
                    readyThreshold, barKeyOnChange, mrx, attackMs, rRepeatMs, rSpam, mrxGapMs);
        }

        public AsasConfig withBarSlot1(Point2D v) {
            return new AsasConfig(active, skills, zBeforeSkill, rAfterSkill, keyGapMs, skillWaitMs, searchZMs,
                    defendWhenHit, defendMs, center, leashRadius, readCooldown, v, slotStep, readBar,
                    readyThreshold, barKeyOnChange, mrx, attackMs, rRepeatMs, rSpam, mrxGapMs);
        }

        public AsasConfig withSlotStep(Point2D v) {
            return new AsasConfig(active, skills, zBeforeSkill, rAfterSkill, keyGapMs, skillWaitMs, searchZMs,
                    defendWhenHit, defendMs, center, leashRadius, readCooldown, barSlot1, v, readBar,
                    readyThreshold, barKeyOnChange, mrx, attackMs, rRepeatMs, rSpam, mrxGapMs);
        }

        public AsasConfig withSkillWaitMs(long v) {
            return new AsasConfig(active, skills, zBeforeSkill, rAfterSkill, keyGapMs, v, searchZMs,
                    defendWhenHit, defendMs, center, leashRadius, readCooldown, barSlot1, slotStep, readBar,
                    readyThreshold, barKeyOnChange, mrx, attackMs, rRepeatMs, rSpam, mrxGapMs);
        }

        /** Slot 1 and the slot spacing are picked. */
        public boolean barCalibrated() {
            return barSlot1 != null && slotStep != null;
        }

        /** Screen centre of the slot pressed with {@code slotKey} on the visible bar, or null. */
        public Point2D slotCenter(String slotKey) {
            if (!barCalibrated()) return null;
            int i = SLOT_KEYS.indexOf(slotKey);
            if (i < 0) return null;
            return new Point2D(barSlot1.x() + i * slotStep.x(), barSlot1.y() + i * slotStep.y());
        }

        /** Side of the square compared with the learned icon (inside the icon, away from its frame). */
        public int probeSize() {
            if (slotStep == null) return 8;
            int pitch = (int) Math.round(Math.hypot(slotStep.x(), slotStep.y()));
            return Math.max(8, pitch * 6 / 10);
        }
    }

    /**
     * Starting point, off. Priority order of the common "hazir combo" (kohlasmacro asas guide). Cooldowns are the
     * game's own ReCastTime values (tenths of a second) from the 1.298 MAGIC table in the open source OpenKO
     * database: Bloody Beast, Cut, Shock, Jab, Stab 5.2 s; Thrust, Pierce 10.2 s; Spike 11.2 s. Stab2 and Stroke are
     * not in that table, so they get Stab's 5.2 s. The name carries the level the skill is learned at, so skills the
     * character does not have yet can be switched off. F1 1..8 (F1 9 and F2 0 are the default pots), the last two
     * on F2. 0.3 s between keys, 0.5 s after a skill (a skill pressed sooner after R fails).
     */
    public static AsasConfig defaultAsasConfig() {
        return new AsasConfig(false, List.of(
                new SkillSlot("Bloody Beast (70)", "F1", "DIGIT_1", 5_200, true),
                new SkillSlot("Spike (55)", "F1", "DIGIT_2", 11_200, true),
                new SkillSlot("Thrust (35)", "F1", "DIGIT_3", 10_200, true),
                new SkillSlot("Cut (40)", "F1", "DIGIT_4", 5_200, true),
                new SkillSlot("Pierce (15)", "F1", "DIGIT_5", 10_200, true),
                new SkillSlot("Shock (20)", "F1", "DIGIT_6", 5_200, true),
                new SkillSlot("Jab (0)", "F1", "DIGIT_7", 5_200, true),
                new SkillSlot("Stab (5)", "F1", "DIGIT_8", 5_200, true),
                new SkillSlot("Stab2 (7)", "F2", "DIGIT_1", 5_200, true),
                new SkillSlot("Stroke (1)", "F2", "DIGIT_2", 5_200, true)),
                true, true, 300, 500).withMrx(true, AsasConfig.DEFAULT_ATTACK_MS, AsasConfig.DEFAULT_R_REPEAT_MS,
                false, AsasConfig.DEFAULT_MRX_GAP_MS);
    }

    /**
     * Warrior farm / combo. Runs on the same engine as the assassin ({@code combo} holds the shared settings:
     * skill priority list, Z, timing, target search, defence, farm centre, skill bar icon reading, bar key only on
     * change), but a warrior turn is "skill, then R" (the "2rr" / "3rr" serial combos: a normal hit right after a
     * skill cancels its animation) instead of the assassin's "R, skill, R".
     *
     * @param combo     shared engine settings; {@code combo.skillWaitMs()} is the time between skills (at least
     *                  {@link #MIN_SKILL_WAIT_MS}) and {@code combo.active()} picks the warrior class
     * @param rCount    R presses after each skill (0..{@link #MAX_R})
     * @param rGapMs    wait before each of those R presses
     * @param rSpamIdle with no skill ready, keep hitting R
     * @param buffs     buffs re-cast on a timer; each one's {@code cooldownMs} is its re-cast interval (it is pressed
     *                  {@link #BUFF_LEAD_MS} before that interval is over)
     * @param spamMode  "Tek skill spam" (ADSE style): one attack skill and R are pressed over and over at their own
     *                  rates instead of the cooldown priority list
     * @param attackBar  bar (F1..) of the spammed attack skill
     * @param attackSlot slot key of the spammed attack skill
     * @param spamSkillMs time between two presses of the attack skill (at least 1)
     * @param spamRMs    time between two R presses (at least 1)
     * @param spamZMs    time between two Z presses while spamming (Z only with {@code combo.zBeforeSkill()})
     * @param yereVur    "Yere Vur" sequence: these slots (enabled ones, in order) are pressed one after the other
     *                   on the hotkey, the card button or every {@code yereVurEveryS}, then the attack goes on
     * @param yereVurGapMs wait after each key of the sequence
     * @param yereVurKey global hotkey that starts the sequence ("Alt+8"; empty: none)
     * @param yereVurEveryS start the sequence on its own this often while attacking (0: never)
     * @param detect    buff detection: a buff whose icon was learned is pressed when its icon is missing from the
     *                  buff area (instead of on its timer); groups as in {@link BuffDetect}
     * @param toggleKey global hotkey that switches "Farm Aktif" (e.g. "X1" = mouse side button; empty: none)
     * @param cancel    "Animasyon iptal (3R)" mode (when on it wins over {@code spamMode}): the attack skill, R
     *                  right after it to cancel the animation, then wait until the skill is ready again
     * @param order     "Sıralı kombo (1-2-3)" mode (when on it wins over every other mode): the skills in list
     *                  order, each when its cooldown is over, with the {@code cancel} R timing after each one
     */
    public record WarriorConfig(AsasConfig combo, int rCount, long rGapMs, boolean rSpamIdle, List<SkillSlot> buffs,
                                boolean spamMode, String attackBar, String attackSlot, long spamSkillMs,
                                long spamRMs, long spamZMs, List<SkillSlot> yereVur, long yereVurGapMs,
                                String yereVurKey, int yereVurEveryS, BuffDetect detect, String toggleKey,
                                AnimCancel cancel, OrderCombo order) {
        public static final int MAX_R = 3;
        public static final long MIN_SKILL_WAIT_MS = 250;
        public static final long BUFF_LEAD_MS = 500;
        public static final String DEFAULT_YERE_VUR_KEY = "Alt+8";

        public WarriorConfig {
            if (combo == null) combo = defaultWarriorCombo();
            if (combo.skillWaitMs() < MIN_SKILL_WAIT_MS) combo = combo.withSkillWaitMs(MIN_SKILL_WAIT_MS);
            rCount = Math.max(0, Math.min(MAX_R, rCount));
            rGapMs = Math.max(0, rGapMs);
            buffs = buffs == null ? List.of() : List.copyOf(buffs);
            attackBar = attackBar == null || attackBar.isBlank() ? "F1" : attackBar.strip();
            attackSlot = attackSlot == null || attackSlot.isBlank() ? "DIGIT_3" : attackSlot.strip();
            spamSkillMs = Math.max(1, spamSkillMs);
            spamRMs = Math.max(1, spamRMs);
            spamZMs = Math.max(100, spamZMs);
            yereVur = yereVur == null ? List.of() : List.copyOf(yereVur);
            yereVurGapMs = Math.max(0, yereVurGapMs);
            yereVurKey = yereVurKey == null ? "" : yereVurKey.strip();
            yereVurEveryS = Math.max(0, yereVurEveryS);
            if (detect == null) detect = new BuffDetect(null, BuffDetect.DEFAULT_THRESHOLD, List.of());
            detect = detect.alignedTo(buffs.size());
            toggleKey = toggleKey == null ? "" : toggleKey.strip();
            if (cancel == null) cancel = AnimCancel.DEFAULT;
            if (order == null) order = OrderCombo.OFF;
        }

        public WarriorConfig(AsasConfig combo, int rCount, long rGapMs, boolean rSpamIdle, List<SkillSlot> buffs,
                             boolean spamMode, String attackBar, String attackSlot, long spamSkillMs, long spamRMs,
                             long spamZMs, List<SkillSlot> yereVur, long yereVurGapMs, String yereVurKey,
                             int yereVurEveryS, BuffDetect detect, String toggleKey, AnimCancel cancel) {
            this(combo, rCount, rGapMs, rSpamIdle, buffs, spamMode, attackBar, attackSlot, spamSkillMs, spamRMs,
                    spamZMs, yereVur, yereVurGapMs, yereVurKey, yereVurEveryS, detect, toggleKey, cancel, null);
        }

        public WarriorConfig withOrder(OrderCombo v) {
            return new WarriorConfig(combo, rCount, rGapMs, rSpamIdle, buffs, spamMode, attackBar, attackSlot,
                    spamSkillMs, spamRMs, spamZMs, yereVur, yereVurGapMs, yereVurKey, yereVurEveryS, detect,
                    toggleKey, cancel, v);
        }

        public WarriorConfig(AsasConfig combo, int rCount, long rGapMs, boolean rSpamIdle, List<SkillSlot> buffs,
                             boolean spamMode, String attackBar, String attackSlot, long spamSkillMs, long spamRMs,
                             long spamZMs, List<SkillSlot> yereVur, long yereVurGapMs, String yereVurKey,
                             int yereVurEveryS, BuffDetect detect, String toggleKey) {
            this(combo, rCount, rGapMs, rSpamIdle, buffs, spamMode, attackBar, attackSlot, spamSkillMs, spamRMs,
                    spamZMs, yereVur, yereVurGapMs, yereVurKey, yereVurEveryS, detect, toggleKey, null);
        }

        public WarriorConfig withCancel(AnimCancel v) {
            return new WarriorConfig(combo, rCount, rGapMs, rSpamIdle, buffs, spamMode, attackBar, attackSlot,
                    spamSkillMs, spamRMs, spamZMs, yereVur, yereVurGapMs, yereVurKey, yereVurEveryS, detect,
                    toggleKey, v, order);
        }

        public WarriorConfig(AsasConfig combo, int rCount, long rGapMs, boolean rSpamIdle, List<SkillSlot> buffs,
                             boolean spamMode, String attackBar, String attackSlot, long spamSkillMs, long spamRMs,
                             long spamZMs, List<SkillSlot> yereVur, long yereVurGapMs, String yereVurKey,
                             int yereVurEveryS) {
            this(combo, rCount, rGapMs, rSpamIdle, buffs, spamMode, attackBar, attackSlot, spamSkillMs, spamRMs,
                    spamZMs, yereVur, yereVurGapMs, yereVurKey, yereVurEveryS, null, "");
        }

        /** Cooldown priority list mode (the spam settings keep their defaults). */
        public WarriorConfig(AsasConfig combo, int rCount, long rGapMs, boolean rSpamIdle, List<SkillSlot> buffs) {
            this(combo, rCount, rGapMs, rSpamIdle, buffs, false, "F1", "DIGIT_3", 10, 30, 1_500,
                    defaultYereVur(), 300, DEFAULT_YERE_VUR_KEY, 0);
        }

        public WarriorConfig withSpam(boolean mode, String bar, String slot, long skillMs, long rMs, long zMs) {
            return new WarriorConfig(combo, rCount, rGapMs, rSpamIdle, buffs, mode, bar, slot, skillMs, rMs, zMs,
                    yereVur, yereVurGapMs, yereVurKey, yereVurEveryS, detect, toggleKey, cancel, order);
        }

        public WarriorConfig withYereVur(List<SkillSlot> seq, long gapMs, String key, int everyS) {
            return new WarriorConfig(combo, rCount, rGapMs, rSpamIdle, buffs, spamMode, attackBar, attackSlot,
                    spamSkillMs, spamRMs, spamZMs, seq, gapMs, key, everyS, detect, toggleKey, cancel, order);
        }

        public boolean active() {
            return combo.active();
        }

        public WarriorConfig withDetect(BuffDetect v) {
            return new WarriorConfig(combo, rCount, rGapMs, rSpamIdle, buffs, spamMode, attackBar, attackSlot,
                    spamSkillMs, spamRMs, spamZMs, yereVur, yereVurGapMs, yereVurKey, yereVurEveryS, v, toggleKey,
                    cancel, order);
        }

        public WarriorConfig withToggleKey(String v) {
            return new WarriorConfig(combo, rCount, rGapMs, rSpamIdle, buffs, spamMode, attackBar, attackSlot,
                    spamSkillMs, spamRMs, spamZMs, yereVur, yereVurGapMs, yereVurKey, yereVurEveryS, detect, v,
                    cancel, order);
        }

        /** The buff list and its detection as one value (same type as the assassin's). */
        public BuffConfig buffConfig() {
            return new BuffConfig(buffs, detect);
        }

        public WarriorConfig withBuffConfig(BuffConfig v) {
            return withBuffs(v.buffs()).withDetect(v.detect());
        }

        /** Buffs and their groups together (a buff and its group are removed / added as one). */
        public WarriorConfig withBuffs(List<SkillSlot> v, List<String> groups) {
            return withBuffs(v).withDetect(new BuffDetect(detect.area(), detect.threshold(), groups));
        }

        public WarriorConfig withCombo(AsasConfig v) {
            return new WarriorConfig(v, rCount, rGapMs, rSpamIdle, buffs, spamMode, attackBar, attackSlot,
                    spamSkillMs, spamRMs, spamZMs, yereVur, yereVurGapMs, yereVurKey, yereVurEveryS, detect,
                    toggleKey, cancel, order);
        }

        public WarriorConfig withActive(boolean v) {
            return withCombo(combo.withActive(v));
        }

        public WarriorConfig withBuffs(List<SkillSlot> v) {
            return new WarriorConfig(combo, rCount, rGapMs, rSpamIdle, v, spamMode, attackBar, attackSlot,
                    spamSkillMs, spamRMs, spamZMs, yereVur, yereVurGapMs, yereVurKey, yereVurEveryS, detect,
                    toggleKey, cancel, order);
        }
    }

    /**
     * Warrior "Animasyon iptal (3R)" (LordFanius video): press the attack skill, wait {@code skillToRMs}, press R
     * {@code rCount} times {@code rGapMs} apart (the R hit cancels the skill animation), then wait until the skill
     * is ready again: by its icon when the skill bar icons are read, else {@code cycleMs} after the skill press.
     * Measured from a combat log: one skill+R cycle is about 850 ms, the R hit lands 0-100 ms after the skill.
     *
     * @param rWhileWaiting keep hitting R while waiting for the skill
     */
    public record AnimCancel(boolean on, long skillToRMs, int rCount, long rGapMs, long cycleMs,
                             boolean rWhileWaiting) {
        public static final long MAX_SKILL_TO_R_MS = 500;
        public static final long MIN_CYCLE_MS = 200;
        public static final AnimCancel DEFAULT = new AnimCancel(false, 60, 1, 40, 850, false);

        public AnimCancel {
            skillToRMs = Math.max(0, Math.min(MAX_SKILL_TO_R_MS, skillToRMs));
            rCount = Math.max(1, Math.min(WarriorConfig.MAX_R, rCount));
            rGapMs = Math.max(0, rGapMs);
            cycleMs = Math.max(MIN_CYCLE_MS, cycleMs);
        }
    }

    /**
     * Warrior "Sıralı kombo (1-2-3)": the enabled {@code skills} are pressed in list order, wrapping to the first.
     * Each one is pressed when its cooldown is over (its icon when the skill bar is read, else its own
     * {@code cooldownMs} after its last press), then R as set in {@link AnimCancel} (delay, count, gap). While the
     * next skill is not ready R is pressed every {@code rMs} ({@code rWhileWaiting}); with {@code skipNotReady} the
     * next ready skill in order is pressed instead of waiting.
     */
    public record OrderCombo(boolean on, List<SkillSlot> skills, boolean skipNotReady, boolean rWhileWaiting,
                             long rMs) {
        public static final long DEFAULT_CD_MS = 3_100;
        public static final OrderCombo DEFAULT = new OrderCombo(true, defaultOrderSkills(), false, true, 150);
        /** Older constructors / saved profiles of a user who picked another mode. */
        public static final OrderCombo OFF = new OrderCombo(false, defaultOrderSkills(), false, true, 150);

        public OrderCombo {
            skills = skills == null ? List.of() : List.copyOf(skills);
            rMs = Math.max(20, rMs);
        }

        public OrderCombo withOn(boolean v) {
            return new OrderCombo(v, skills, skipNotReady, rWhileWaiting, rMs);
        }
    }

    static List<SkillSlot> defaultOrderSkills() {
        return List.of(
                new SkillSlot("1. skill", "F1", "DIGIT_1", OrderCombo.DEFAULT_CD_MS, true),
                new SkillSlot("2. skill", "F1", "DIGIT_2", OrderCombo.DEFAULT_CD_MS, true),
                new SkillSlot("3. skill", "F1", "DIGIT_3", OrderCombo.DEFAULT_CD_MS, true));
    }

    /**
     * Buff detection (as in ADSE Macro): the buff icons shown on screen are looked for in {@code area}; a buff whose
     * icon was learned ("İkonu Öğren") is pressed when its icon is not found there (similarity below
     * {@code threshold}), not on its timer. Buffs sharing a non-empty group name (Frenzy / Outrage) are one
     * effect: none is pressed while one of them is showing, and only the first missing one is pressed.
     *
     * @param groups group name of each buff, by index ("" = none)
     */
    public record BuffDetect(Rect area, double threshold, List<String> groups) {
        public static final double DEFAULT_THRESHOLD = 0.80;

        public BuffDetect {
            if (area != null && (area.width() < 4 || area.height() < 4)) area = null;
            if (!(threshold > 0 && threshold <= 1)) threshold = DEFAULT_THRESHOLD;
            groups = groups == null ? List.of() : groups.stream().map(g -> g == null ? "" : g.strip()).toList();
        }

        /** Same settings with exactly {@code n} groups (missing ones empty). */
        public BuffDetect alignedTo(int n) {
            if (groups.size() == n) return this;
            List<String> g = new ArrayList<>(groups.subList(0, Math.min(n, groups.size())));
            while (g.size() < n) g.add("");
            return new BuffDetect(area, threshold, g);
        }

        public BuffDetect withArea(Rect v) {
            return new BuffDetect(v, threshold, groups);
        }

        public String group(int i) {
            return i < groups.size() ? groups.get(i) : "";
        }
    }

    /**
     * One class' buffs with their detection (Asas; the Warrior keeps the same two parts in its own config, see
     * {@link WarriorConfig#buffConfig()}). Each buff's {@code cooldownMs} is its re-cast interval, used when its icon
     * is not read.
     */
    public record BuffConfig(List<SkillSlot> buffs, BuffDetect detect) {
        public BuffConfig {
            buffs = buffs == null ? List.of() : List.copyOf(buffs);
            if (detect == null) detect = new BuffDetect(null, BuffDetect.DEFAULT_THRESHOLD, List.of());
            detect = detect.alignedTo(buffs.size());
        }

        public BuffConfig withDetect(BuffDetect v) {
            return new BuffConfig(buffs, v);
        }
    }

    /** Assassin buffs, all off: Wolf and Light Feet; with no icon learned they are re-cast on these intervals. */
    public static BuffConfig defaultAsasBuffs() {
        return new BuffConfig(List.of(
                new SkillSlot("Wolf", "F3", "DIGIT_1", 120_000, false),
                new SkillSlot("Light Feet", "F3", "DIGIT_2", 10_200, false)),
                new BuffDetect(null, BuffDetect.DEFAULT_THRESHOLD, List.of()));
    }

    /**
     * Warrior starting point, off. Priority: the 3.1 s skills from the highest level down, then Howling Sword
     * (0.8 s), then the 0.5 s fillers; Leg Cutting (5.1 s, a slow) is listed but off. Cooldowns are the game's
     * ReCastTime values from the 1.298 MAGIC table in the open source OpenKO database (Hell Blade, Sword Aura and
     * Blooding are not in it). One R 150 ms after each skill, 450 ms between skills (250 ms at least: faster gives
     * "skill failed"), R keeps hitting while no skill is ready. F1 1..8 and F2 1..6 (F1 9 / F2 0 are the default
     * pots). Buffs are listed off on F3: their durations are not published, so the re-cast intervals are guesses
     * (Berserker lasts 20 s); Frenzy and Outrage share group "1". The default mode is "Tek skill spam" with the
     * values shown in the ADSE Macro warrior guide: F1 slot 3 every 1 ms and R every 10 ms; "Yere Vur" presses F2 0,
     * 9, 8, 7 (HP Booster F2 7 / Return to Life F2 8 listed off) 580 ms apart on Alt+8. The mode it starts in is
     * "Sıralı kombo (1-2-3)": F1 1, 2, 3 in turn, each when its cooldown is over (3.1 s without icon reading).
     */
    public static WarriorConfig defaultWarriorConfig() {
        return new WarriorConfig(defaultWarriorCombo(), 1, 150, true, defaultWarriorBuffs(), true, "F1", "DIGIT_3",
                1, 10, 1_500, defaultYereVur(), 580, WarriorConfig.DEFAULT_YERE_VUR_KEY, 0,
                new BuffDetect(null, BuffDetect.DEFAULT_THRESHOLD, List.of("", "", "", "", "1", "1")), "",
                AnimCancel.DEFAULT, OrderCombo.DEFAULT);
    }

    static List<SkillSlot> defaultYereVur() {
        return List.of(
                new SkillSlot("F2 0", "F2", "DIGIT_0", 0, true),
                new SkillSlot("F2 9", "F2", "DIGIT_9", 0, true),
                new SkillSlot("F2 8", "F2", "DIGIT_8", 0, true),
                new SkillSlot("F2 7", "F2", "DIGIT_7", 0, true),
                new SkillSlot("HP Booster", "F2", "DIGIT_7", 0, false),
                new SkillSlot("Return to Life", "F2", "DIGIT_8", 0, false));
    }

    static AsasConfig defaultWarriorCombo() {
        return new AsasConfig(false, defaultWarriorSkills(), true, true, 200, 450, AsasConfig.DEFAULT_SEARCH_Z_MS,
                true, AsasConfig.DEFAULT_DEFEND_MS, null, AsasConfig.DEFAULT_LEASH_RADIUS, false, null, null, "F1",
                AsasConfig.DEFAULT_READY_THRESHOLD, true);
    }

    static List<SkillSlot> defaultWarriorSkills() {
        return List.of(
                new SkillSlot("Mangling (50)", "F1", "DIGIT_1", 3_100, true),
                new SkillSlot("Multiple Shock (40)", "F1", "DIGIT_2", 3_100, true),
                new SkillSlot("Sever (30)", "F1", "DIGIT_3", 3_100, true),
                new SkillSlot("Shear (10)", "F1", "DIGIT_4", 3_100, true),
                new SkillSlot("Hash (0)", "F1", "DIGIT_5", 3_100, true),
                new SkillSlot("Howling Sword (70)", "F1", "DIGIT_6", 800, true),
                new SkillSlot("Sword Dancing (60)", "F1", "DIGIT_7", 500, true),
                new SkillSlot("Thrust (55)", "F1", "DIGIT_8", 500, true),
                new SkillSlot("Cleave (45)", "F2", "DIGIT_1", 500, true),
                new SkillSlot("Prick (35)", "F2", "DIGIT_2", 500, true),
                new SkillSlot("Carving (25)", "F2", "DIGIT_3", 500, true),
                new SkillSlot("Pierce (15)", "F2", "DIGIT_4", 500, true),
                new SkillSlot("Hoodwink (5)", "F2", "DIGIT_5", 500, true),
                new SkillSlot("Leg Cutting (20)", "F2", "DIGIT_6", 5_100, false));
    }

    static List<SkillSlot> defaultWarriorBuffs() {
        return List.of(
                new SkillSlot("Berserker", "F3", "DIGIT_1", 20_000, false),
                new SkillSlot("Gain", "F3", "DIGIT_2", 60_000, false),
                new SkillSlot("Defense", "F3", "DIGIT_3", 60_000, false),
                new SkillSlot("Sprint", "F3", "DIGIT_4", 15_000, false),
                new SkillSlot("Frenzy", "F3", "DIGIT_5", 60_000, false),
                new SkillSlot("Outrage", "F3", "DIGIT_6", 60_000, false));
    }

    /**
     * Archer ("Okçu") farm / combo on the shared melee engine. A turn is (Z,) the first ready skill (bar key only on
     * change), {@code combo.mrxGapMs()} ("Tuş arası") apart; with {@code cancel} on, {@code wsDelayMs} after the
     * skill press W is held {@code holdMs}, then {@code wsGapMs} later S is held the same {@code holdMs}, so the
     * character steps forward and back, ends in place and the cast animation is cut while the arrow still flies.
     * The next turn starts {@code combo.attackMs()} ("Atak hızı") after the skill press.
     *
     * @param combo shared engine settings (skill list, Z, Tuş arası, Atak hızı, icon reading, target search,
     *              defence, farm centre); {@code combo.active()} picks the archer class
     * @param buffs the archer's buffs and their detection (same type as the assassin's)
     */
    public record ArcherConfig(AsasConfig combo, BuffConfig buffs, boolean cancel, long wsDelayMs, long holdMs,
                               long wsGapMs) {
        public static final long DEFAULT_GAP_MS = 30;
        public static final long DEFAULT_WS_DELAY_MS = 60;
        public static final long DEFAULT_HOLD_MS = 40;
        public static final long DEFAULT_WS_GAP_MS = 20;
        public static final long DEFAULT_ATTACK_MS = 700;

        public ArcherConfig {
            if (combo == null) combo = defaultArcherCombo();
            if (buffs == null) buffs = defaultArcherBuffs();
            wsDelayMs = Math.max(0, wsDelayMs);
            holdMs = Math.max(1, holdMs);
            wsGapMs = Math.max(0, wsGapMs);
        }

        public boolean active() {
            return combo.active();
        }

        public ArcherConfig withCombo(AsasConfig v) {
            return new ArcherConfig(v, buffs, cancel, wsDelayMs, holdMs, wsGapMs);
        }

        public ArcherConfig withBuffs(BuffConfig v) {
            return new ArcherConfig(combo, v, cancel, wsDelayMs, holdMs, wsGapMs);
        }

        public ArcherConfig withActive(boolean v) {
            return withCombo(combo.withActive(v));
        }
    }

    /** Archer starting point, off: Z on, Tuş arası 30, W+S cancel on (60 / 40 / 20 ms), Atak hızı 700. */
    public static ArcherConfig defaultArcherConfig() {
        return new ArcherConfig(defaultArcherCombo(), defaultArcherBuffs(), true,
                ArcherConfig.DEFAULT_WS_DELAY_MS, ArcherConfig.DEFAULT_HOLD_MS, ArcherConfig.DEFAULT_WS_GAP_MS);
    }

    static AsasConfig defaultArcherCombo() {
        return new AsasConfig(false, defaultArcherSkills(), true, false, 200, 500, AsasConfig.DEFAULT_SEARCH_Z_MS,
                true, AsasConfig.DEFAULT_DEFEND_MS, null, AsasConfig.DEFAULT_LEASH_RADIUS, false, null, null, "F1",
                AsasConfig.DEFAULT_READY_THRESHOLD, true).withMrx(false, ArcherConfig.DEFAULT_ATTACK_MS,
                AsasConfig.DEFAULT_R_REPEAT_MS, false, ArcherConfig.DEFAULT_GAP_MS);
    }

    /**
     * Placeholder list: a long-cooldown skill first (off), then the main arrow skill on F1 1 with no cooldown of its
     * own, so it goes every turn and "Atak hızı" sets the rhythm. Rename / re-slot them on the card.
     */
    static List<SkillSlot> defaultArcherSkills() {
        return List.of(
                new SkillSlot("Uzun CD ok skili", "F1", "DIGIT_2", 10_000, false),
                new SkillSlot("Ana ok skili", "F1", "DIGIT_1", 0, true));
    }

    /** Archer buffs, all off (re-cast intervals are guesses until an icon is learned). */
    static BuffConfig defaultArcherBuffs() {
        return new BuffConfig(List.of(
                new SkillSlot("Swift", "F3", "DIGIT_1", 300_000, false),
                new SkillSlot("Light Feet", "F3", "DIGIT_2", 10_200, false)),
                new BuffDetect(null, BuffDetect.DEFAULT_THRESHOLD, List.of()));
    }

    private ProfileConfig() {
    }

    public static TpConfig defaultTpConfig() {
        return new TpConfig(false, "F1", "DIGIT_8", true, TpConfig.DEFAULT_LOCK_MS, List.of("tp", "tptp", "4444"),
                null, List.of());
    }

    public static RepairConfig defaultRepairConfig() {
        return new RepairConfig(false, null, 20, 0.70, true, "F2", "DIGIT_7", true, false, List.of(), true, 8000);
    }

    public static VipConfig defaultVipConfig() {
        return new VipConfig(false, null, null, null, null, 0.90, List.of(), true, false, true, 450);
    }

    public static RouteConfig defaultRouteConfig() {
        return new RouteConfig(false, RouteConfig.DEFAULT_ROUTE, null, null, RouteConfig.DEFAULT_REPAIR_MENU,
                List.of(RouteConfig.DEFAULT_WEAPON_ITEM), RouteConfig.DEFAULT_CLOSE, "tptp", 6_000, 60_000, 2);
    }

    public static SessionConfig defaultSessionConfig() {
        return new SessionConfig(0, "", 0, true, false, 0, 0);
    }

    public static WeaponSwapConfig defaultWeaponSwapConfig() {
        return new WeaponSwapConfig(false, "mp", 0.30, 0.90, null, null, false);
    }

    public static SupplyConfig defaultSupplyConfig() {
        return new SupplyConfig(null, 0.05, true, PotOutAction.WARN, false, 0.30, "F1", "", null);
    }

    public static SafetyConfig defaultSafetyConfig() {
        return new SafetyConfig(false, true, true, null, null, true, 30, false, "", "", "");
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
        Rect party = null;
        if (p.containsKey("tp.party.width")) {
            party = new Rect(getInt(p, "tp.party.x", 0), getInt(p, "tp.party.y", 0),
                    getInt(p, "tp.party.width", 1), getInt(p, "tp.party.height", 1));
        }
        TpConfig tp = new TpConfig(getBool(p, "tp.enabled", dt.enabled()),
                p.getProperty("tp.barKey", dt.tpBarKey()), p.getProperty("tp.slotKey", dt.tpSlotKey()),
                getBool(p, "tp.returnToMainBar", dt.returnToMainBar()), getLong(p, "tp.cooldownMs", dt.cooldownMs()),
                words, chat, members, party, getLong(p, "tp.castMs", dt.castMs()));
        return new Profile(
                p.getProperty("mainSkillBar", d.mainSkillBar()),
                readBar(p, "hpBar", d.hpBar()), readBar(p, "mpBar", d.mpBar()),
                readPot(p, "hpPot", d.hpPot()), readPot(p, "mpPot", d.mpPot()),
                getBool(p, "crit.enabled", d.critGuardEnabled()), getDouble(p, "crit.threshold", d.critThreshold()),
                p.getProperty("crit.action", d.critAction()), farm, tp, readRepair(p, d.repair()), readVip(p, d.vip()),
                readPoint(p, "inventory.anchor"), readSafety(p, d.safety()),
                readSupply(p, d.supply()), readWeaponSwap(p, d.weaponSwap()),
                readSession(p, d.session()), readRoute(p, d.route()), readAsas(p, d.asas()),
                readWarrior(p, d.warrior()), readBuffs(p, "asas.", d.asasBuffs()), readArcher(p, d.archer()));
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
        writePoint(p, "inventory.anchor", profile.inventoryAnchor());
        writeSafety(p, profile.safety());
        writeSupply(p, profile.supply());
        writeWeaponSwap(p, profile.weaponSwap());
        writeSession(p, profile.session());
        writeRoute(p, profile.route());
        writeAsas(p, profile.asas());
        writeWarrior(p, profile.warrior());
        writeBuffs(p, "asas.", profile.asasBuffs());
        writeArcher(p, profile.archer());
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
        p.setProperty("tp.castMs", Long.toString(t.castMs()));
        p.setProperty("tp.triggerWords", String.join(",", t.triggerWords()));
        if (t.chatRegion() != null) {
            Rect r = t.chatRegion();
            p.setProperty("tp.chat.x", Integer.toString(r.x()));
            p.setProperty("tp.chat.y", Integer.toString(r.y()));
            p.setProperty("tp.chat.width", Integer.toString(r.width()));
            p.setProperty("tp.chat.height", Integer.toString(r.height()));
        }
        if (t.partyRegion() != null) {
            Rect r = t.partyRegion();
            p.setProperty("tp.party.x", Integer.toString(r.x()));
            p.setProperty("tp.party.y", Integer.toString(r.y()));
            p.setProperty("tp.party.width", Integer.toString(r.width()));
            p.setProperty("tp.party.height", Integer.toString(r.height()));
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
        writeRepair(p, profile.repair());
        writeVip(p, profile.vip());
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        // Write a temp file and move it into place, so a crash mid-save never leaves a half-written profile; the
        // previous version is kept as .bak.
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        try (OutputStream out = Files.newOutputStream(tmp)) {
            p.store(out, "Kotomate profile");
        }
        if (Files.exists(path)) {
            Files.copy(path, path.resolveSibling(path.getFileName() + ".bak"),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        try {
            Files.move(tmp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(tmp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void writeRepair(Properties p, RepairConfig r) {
        p.setProperty("repair.enabled", Boolean.toString(r.enabled()));
        writePoint(p, "repair.weapon", r.weaponSlot());
        p.setProperty("repair.probeSize", Integer.toString(r.probeSize()));
        p.setProperty("repair.brokenThreshold", fmt(r.brokenThreshold()));
        p.setProperty("repair.useHammer", Boolean.toString(r.useHammer()));
        p.setProperty("repair.hammerBarKey", r.hammerBarKey());
        p.setProperty("repair.hammerSlotKey", r.hammerSlotKey());
        p.setProperty("repair.returnToMainBar", Boolean.toString(r.returnToMainBar()));
        p.setProperty("repair.swapEnabled", Boolean.toString(r.swapEnabled()));
        writePoints(p, "repair.swap", r.swapItems());
        p.setProperty("repair.toggleInventory", Boolean.toString(r.toggleInventory()));
        p.setProperty("repair.cooldownMs", Long.toString(r.cooldownMs()));
        writePoint(p, "repair.inventoryButton", r.inventoryButton());
        p.setProperty("repair.dualWield", Boolean.toString(r.dual().on()));
        writePoint(p, "repair.rightWeapon", r.dual().rightSlot());
        writePoints(p, "repair.rightSwap", r.dual().rightItems());
        RepairExtras x = r.extras();
        p.setProperty("repair.genie.enabled", Boolean.toString(x.genieOnNoWeapon()));
        writePoint(p, "repair.genie.button", x.genieButton());
        writePoint(p, "repair.genie.other", x.genieOtherTab());
        writePoint(p, "repair.genie.checkbox", x.genieCheckbox());
        writePoint(p, "repair.genie.close", x.genieClose());
        p.setProperty("repair.durability.enabled", Boolean.toString(x.durabilityMode()));
        p.setProperty("repair.durability.min", Integer.toString(x.durabilityMin()));
        writeRect(p, "repair.durability.tooltip", x.tooltipArea());
    }

    private static RepairConfig readRepair(Properties p, RepairConfig d) {
        return new RepairConfig(getBool(p, "repair.enabled", d.enabled()), readPoint(p, "repair.weapon"),
                getInt(p, "repair.probeSize", d.probeSize()),
                getDouble(p, "repair.brokenThreshold", d.brokenThreshold()),
                getBool(p, "repair.useHammer", d.useHammer()),
                p.getProperty("repair.hammerBarKey", d.hammerBarKey()),
                p.getProperty("repair.hammerSlotKey", d.hammerSlotKey()),
                getBool(p, "repair.returnToMainBar", d.returnToMainBar()),
                getBool(p, "repair.swapEnabled", d.swapEnabled()), readPoints(p, "repair.swap"),
                getBool(p, "repair.toggleInventory", d.toggleInventory()),
                getLong(p, "repair.cooldownMs", d.cooldownMs()), readPoint(p, "repair.inventoryButton"),
                new DualWield(getBool(p, "repair.dualWield", false), readPoint(p, "repair.rightWeapon"),
                        readPoints(p, "repair.rightSwap")),
                new RepairExtras(getBool(p, "repair.genie.enabled", false), readPoint(p, "repair.genie.button"),
                        readPoint(p, "repair.genie.other"), readPoint(p, "repair.genie.checkbox"),
                        readPoint(p, "repair.genie.close"), getBool(p, "repair.durability.enabled", false),
                        getInt(p, "repair.durability.min", RepairExtras.DEFAULT.durabilityMin()),
                        readRect(p, "repair.durability.tooltip")));
    }

    private static void writeVip(Properties p, VipConfig v) {
        p.setProperty("vip.enabled", Boolean.toString(v.enabled()));
        writePoint(p, "vip.slot1", v.slot1());
        writePoint(p, "vip.slotLast", v.slotLast());
        writePoint(p, "vip.button", v.vipButton());
        writePoint(p, "vip.vipSlot1", v.vipSlot1());
        p.setProperty("vip.emptySimilarity", fmt(v.emptySimilarity()));
        p.setProperty("vip.transferSlots", String.join(",",
                v.transferSlots().stream().map(String::valueOf).toList()));
        p.setProperty("vip.doubleClick", Boolean.toString(v.doubleClickButton()));
        p.setProperty("vip.enterAfterEach", Boolean.toString(v.enterAfterEach()));
        p.setProperty("vip.closeWithEsc", Boolean.toString(v.closeWithEsc()));
        p.setProperty("vip.stepDelayMs", Long.toString(v.stepDelayMs()));
    }

    /**
     * Reads the VIP settings. Profiles from before the slot ticks only had {@code vip.protected} (slots never
     * deposited): every other slot becomes a ticked transfer slot. Old {@code vip.checkSlot}, {@code vip.timerMode}
     * and {@code vip.intervalMs} keys are ignored.
     */
    private static VipConfig readVip(Properties p, VipConfig d) {
        List<Integer> transfer;
        if (p.getProperty("vip.transferSlots") != null) {
            transfer = slotList(p.getProperty("vip.transferSlots"));
        } else if (p.getProperty("vip.protected") != null) {
            List<Integer> prot = slotList(p.getProperty("vip.protected"));
            transfer = new ArrayList<>();
            for (int n = 1; n <= VipConfig.SLOTS; n++) if (!prot.contains(n)) transfer.add(n);
        } else {
            transfer = d.transferSlots();
        }
        return new VipConfig(getBool(p, "vip.enabled", d.enabled()), readPoint(p, "vip.slot1"),
                readPoint(p, "vip.slotLast"), readPoint(p, "vip.button"), readPoint(p, "vip.vipSlot1"),
                getDouble(p, "vip.emptySimilarity", d.emptySimilarity()), transfer,
                getBool(p, "vip.doubleClick", d.doubleClickButton()),
                getBool(p, "vip.enterAfterEach", d.enterAfterEach()),
                getBool(p, "vip.closeWithEsc", d.closeWithEsc()), getLong(p, "vip.stepDelayMs", d.stepDelayMs()));
    }

    private static List<Integer> slotList(String csv) {
        List<Integer> out = new ArrayList<>();
        for (String s : csv.split(",")) {
            try {
                if (!s.isBlank()) out.add(Integer.parseInt(s.trim()));
            } catch (NumberFormatException ignored) {
                // skip malformed entry
            }
        }
        return out;
    }

    private static void writeSession(Properties p, SessionConfig s) {
        p.setProperty("session.maxMinutes", Integer.toString(s.maxMinutes()));
        p.setProperty("session.stopAt", s.stopAt());
        p.setProperty("session.summaryMinutes", Integer.toString(s.summaryMinutes()));
        p.setProperty("session.alertPhotos", Boolean.toString(s.alertPhotos()));
        p.setProperty("session.telegramCommands", Boolean.toString(s.telegramCommands()));
        p.setProperty("session.noTargetSeconds", Integer.toString(s.noTargetSeconds()));
        p.setProperty("session.novaJitterPx", Integer.toString(s.novaJitterPx()));
    }

    private static void writeAsas(Properties p, AsasConfig a) {
        writeCombo(p, "asas.", a);
    }

    private static void writeCombo(Properties p, String x, AsasConfig a) {
        p.setProperty(x + "active", Boolean.toString(a.active()));
        p.setProperty(x + "zBeforeSkill", Boolean.toString(a.zBeforeSkill()));
        p.setProperty(x + "rAfterSkill", Boolean.toString(a.rAfterSkill()));
        p.setProperty(x + "keyGapMs", Long.toString(a.keyGapMs()));
        p.setProperty(x + "skillWaitMs", Long.toString(a.skillWaitMs()));
        p.setProperty(x + "searchZMs", Long.toString(a.searchZMs()));
        p.setProperty(x + "defendWhenHit", Boolean.toString(a.defendWhenHit()));
        p.setProperty(x + "defendMs", Long.toString(a.defendMs()));
        writePoint(p, x + "center", a.center());
        p.setProperty(x + "leashRadius", Integer.toString(a.leashRadius()));
        p.setProperty(x + "readCooldown", Boolean.toString(a.readCooldown()));
        writePointOrNone(p, x + "barSlot1", a.barSlot1());
        writePointOrNone(p, x + "slotStep", a.slotStep());
        p.setProperty(x + "readBar", a.readBar());
        p.setProperty(x + "readyThreshold", Double.toString(a.readyThreshold()));
        p.setProperty(x + "barKeyOnChange", Boolean.toString(a.barKeyOnChange()));
        p.setProperty(x + "mrx", Boolean.toString(a.mrx()));
        p.setProperty(x + "attackMs", Long.toString(a.attackMs()));
        p.setProperty(x + "rRepeatMs", Long.toString(a.rRepeatMs()));
        p.setProperty(x + "rSpam", Boolean.toString(a.rSpam()));
        p.setProperty(x + "mrxGapMs", Long.toString(a.mrxGapMs()));
        p.setProperty(x + "skills.count", Integer.toString(a.skills().size()));
        for (int i = 0; i < a.skills().size(); i++) {
            SkillSlot s = a.skills().get(i);
            String k = x + "skill." + i + ".";
            p.setProperty(k + "name", s.name());
            p.setProperty(k + "bar", s.barKey());
            p.setProperty(k + "slot", s.slotKey());
            p.setProperty(k + "cooldownMs", Long.toString(s.cooldownMs()));
            p.setProperty(k + "enabled", Boolean.toString(s.enabled()));
        }
    }

    private static AsasConfig readAsas(Properties p, AsasConfig d) {
        return readCombo(p, "asas.", d);
    }

    private static AsasConfig readCombo(Properties p, String x, AsasConfig d) {
        int count = getInt(p, x + "skills.count", -1);
        List<SkillSlot> skills = new ArrayList<>();
        if (count < 0) {
            skills.addAll(d.skills());
        } else {
            for (int i = 0; i < count; i++) {
                String k = x + "skill." + i + ".";
                skills.add(new SkillSlot(p.getProperty(k + "name", "skill" + i), p.getProperty(k + "bar", "F1"),
                        p.getProperty(k + "slot", "DIGIT_1"), getLong(p, k + "cooldownMs", 5000),
                        getBool(p, k + "enabled", true)));
            }
        }
        return new AsasConfig(getBool(p, x + "active", d.active()), skills,
                getBool(p, x + "zBeforeSkill", d.zBeforeSkill()), getBool(p, x + "rAfterSkill", d.rAfterSkill()),
                getLong(p, x + "keyGapMs", d.keyGapMs()), getLong(p, x + "skillWaitMs", d.skillWaitMs()),
                getLong(p, x + "searchZMs", d.searchZMs()), getBool(p, x + "defendWhenHit", d.defendWhenHit()),
                getLong(p, x + "defendMs", d.defendMs()), readPoint(p, x + "center"),
                getInt(p, x + "leashRadius", d.leashRadius()), getBool(p, x + "readCooldown", d.readCooldown()),
                readPointOr(p, x + "barSlot1", d.barSlot1()), readPointOr(p, x + "slotStep", d.slotStep()),
                p.getProperty(x + "readBar", d.readBar()),
                getDouble(p, x + "readyThreshold", d.readyThreshold()),
                getBool(p, x + "barKeyOnChange", d.barKeyOnChange()), getBool(p, x + "mrx", d.mrx()),
                getLong(p, x + "attackMs", d.attackMs()), getLong(p, x + "rRepeatMs", d.rRepeatMs()),
                getBool(p, x + "rSpam", d.rSpam()), getLong(p, x + "mrxGapMs", d.mrxGapMs()));
    }

    private static void writeWarrior(Properties p, WarriorConfig w) {
        writeCombo(p, "warrior.", w.combo());
        p.setProperty("warrior.rCount", Integer.toString(w.rCount()));
        p.setProperty("warrior.rGapMs", Long.toString(w.rGapMs()));
        p.setProperty("warrior.rSpamIdle", Boolean.toString(w.rSpamIdle()));
        writeBuffs(p, "warrior.", w.buffConfig());
        p.setProperty("warrior.spamMode", Boolean.toString(w.spamMode()));
        p.setProperty("warrior.attackBar", w.attackBar());
        p.setProperty("warrior.attackSlot", w.attackSlot());
        p.setProperty("warrior.spamSkillMs", Long.toString(w.spamSkillMs()));
        p.setProperty("warrior.spamRMs", Long.toString(w.spamRMs()));
        p.setProperty("warrior.spamZMs", Long.toString(w.spamZMs()));
        p.setProperty("warrior.yereVurGapMs", Long.toString(w.yereVurGapMs()));
        p.setProperty("warrior.yereVurKey", w.yereVurKey());
        p.setProperty("warrior.yereVurEveryS", Integer.toString(w.yereVurEveryS()));
        p.setProperty("warrior.toggleKey", w.toggleKey());
        AnimCancel c = w.cancel();
        p.setProperty("warrior.cancel.on", Boolean.toString(c.on()));
        p.setProperty("warrior.cancel.skillToRMs", Long.toString(c.skillToRMs()));
        p.setProperty("warrior.cancel.rCount", Integer.toString(c.rCount()));
        p.setProperty("warrior.cancel.rGapMs", Long.toString(c.rGapMs()));
        p.setProperty("warrior.cancel.cycleMs", Long.toString(c.cycleMs()));
        p.setProperty("warrior.cancel.rWhileWaiting", Boolean.toString(c.rWhileWaiting()));
        OrderCombo o = w.order();
        p.setProperty("warrior.order.on", Boolean.toString(o.on()));
        p.setProperty("warrior.order.skipNotReady", Boolean.toString(o.skipNotReady()));
        p.setProperty("warrior.order.rWhileWaiting", Boolean.toString(o.rWhileWaiting()));
        p.setProperty("warrior.order.rMs", Long.toString(o.rMs()));
        p.setProperty("warrior.order.count", Integer.toString(o.skills().size()));
        for (int i = 0; i < o.skills().size(); i++) {
            SkillSlot s = o.skills().get(i);
            String k = "warrior.order." + i + ".";
            p.setProperty(k + "name", s.name());
            p.setProperty(k + "bar", s.barKey());
            p.setProperty(k + "slot", s.slotKey());
            p.setProperty(k + "cooldownMs", Long.toString(s.cooldownMs()));
            p.setProperty(k + "enabled", Boolean.toString(s.enabled()));
        }
        p.setProperty("warrior.yereVur.count", Integer.toString(w.yereVur().size()));
        for (int i = 0; i < w.yereVur().size(); i++) {
            SkillSlot s = w.yereVur().get(i);
            String k = "warrior.yereVur." + i + ".";
            p.setProperty(k + "name", s.name());
            p.setProperty(k + "bar", s.barKey());
            p.setProperty(k + "slot", s.slotKey());
            p.setProperty(k + "enabled", Boolean.toString(s.enabled()));
        }
    }

    /** A class' buffs under {@code x}: x.buffs.count, x.buff.N.*, x.buffArea, x.buffThreshold. */
    private static void writeBuffs(Properties p, String x, BuffConfig b) {
        p.setProperty(x + "buffs.count", Integer.toString(b.buffs().size()));
        for (int i = 0; i < b.buffs().size(); i++) {
            SkillSlot s = b.buffs().get(i);
            String k = x + "buff." + i + ".";
            p.setProperty(k + "name", s.name());
            p.setProperty(k + "bar", s.barKey());
            p.setProperty(k + "slot", s.slotKey());
            p.setProperty(k + "intervalMs", Long.toString(s.cooldownMs()));
            p.setProperty(k + "enabled", Boolean.toString(s.enabled()));
            p.setProperty(k + "group", b.detect().group(i));
        }
        writeRect(p, x + "buffArea", b.detect().area());
        p.setProperty(x + "buffThreshold", Double.toString(b.detect().threshold()));
    }

    private static BuffConfig readBuffs(Properties p, String x, BuffConfig d) {
        int count = getInt(p, x + "buffs.count", -1);
        List<SkillSlot> buffs = new ArrayList<>();
        List<String> groups = new ArrayList<>();
        if (count < 0) {
            buffs.addAll(d.buffs());
            groups.addAll(d.detect().groups());
        } else {
            for (int i = 0; i < count; i++) {
                String k = x + "buff." + i + ".";
                buffs.add(new SkillSlot(p.getProperty(k + "name", "buff" + i), p.getProperty(k + "bar", "F1"),
                        p.getProperty(k + "slot", "DIGIT_1"), getLong(p, k + "intervalMs", 20_000),
                        getBool(p, k + "enabled", false)));
                groups.add(p.getProperty(k + "group", ""));
            }
        }
        return new BuffConfig(buffs, new BuffDetect(readRect(p, x + "buffArea"),
                getDouble(p, x + "buffThreshold", d.detect().threshold()), groups));
    }

    private static WarriorConfig readWarrior(Properties p, WarriorConfig d) {
        BuffConfig bc = readBuffs(p, "warrior.", d.buffConfig());
        List<SkillSlot> buffs = bc.buffs();
        int n = getInt(p, "warrior.yereVur.count", -1);
        List<SkillSlot> seq = new ArrayList<>();
        if (n < 0) {
            seq.addAll(d.yereVur());
        } else {
            for (int i = 0; i < n; i++) {
                String k = "warrior.yereVur." + i + ".";
                seq.add(new SkillSlot(p.getProperty(k + "name", "tuş" + i), p.getProperty(k + "bar", "F2"),
                        p.getProperty(k + "slot", "DIGIT_0"), 0, getBool(p, k + "enabled", true)));
            }
        }
        return new WarriorConfig(readCombo(p, "warrior.", d.combo()), getInt(p, "warrior.rCount", d.rCount()),
                getLong(p, "warrior.rGapMs", d.rGapMs()), getBool(p, "warrior.rSpamIdle", d.rSpamIdle()), buffs,
                getBool(p, "warrior.spamMode", d.spamMode()), p.getProperty("warrior.attackBar", d.attackBar()),
                p.getProperty("warrior.attackSlot", d.attackSlot()),
                getLong(p, "warrior.spamSkillMs", d.spamSkillMs()), getLong(p, "warrior.spamRMs", d.spamRMs()),
                getLong(p, "warrior.spamZMs", d.spamZMs()), seq, getLong(p, "warrior.yereVurGapMs", d.yereVurGapMs()),
                p.getProperty("warrior.yereVurKey", d.yereVurKey()),
                getInt(p, "warrior.yereVurEveryS", d.yereVurEveryS()),
                bc.detect(),
                p.getProperty("warrior.toggleKey", d.toggleKey()),
                new AnimCancel(getBool(p, "warrior.cancel.on", d.cancel().on()),
                        getLong(p, "warrior.cancel.skillToRMs", d.cancel().skillToRMs()),
                        getInt(p, "warrior.cancel.rCount", d.cancel().rCount()),
                        getLong(p, "warrior.cancel.rGapMs", d.cancel().rGapMs()),
                        getLong(p, "warrior.cancel.cycleMs", d.cancel().cycleMs()),
                        getBool(p, "warrior.cancel.rWhileWaiting", d.cancel().rWhileWaiting())),
                readOrder(p, d.order()));
    }

    /**
     * The "Sıralı kombo" settings. A profile saved before the mode existed starts in it (the spam and the priority
     * list modes sent one skill over and over), unless "Animasyon iptal (3R)" was picked.
     */
    private static OrderCombo readOrder(Properties p, OrderCombo d) {
        boolean on = p.getProperty("warrior.order.on") != null ? getBool(p, "warrior.order.on", d.on())
                : d.on() && !getBool(p, "warrior.cancel.on", false);
        int n = getInt(p, "warrior.order.count", -1);
        List<SkillSlot> skills = new ArrayList<>();
        if (n < 0) {
            skills.addAll(d.skills());
        } else {
            for (int i = 0; i < n; i++) {
                String k = "warrior.order." + i + ".";
                skills.add(new SkillSlot(p.getProperty(k + "name", (i + 1) + ". skill"), p.getProperty(k + "bar", "F1"),
                        p.getProperty(k + "slot", "DIGIT_1"), getLong(p, k + "cooldownMs", OrderCombo.DEFAULT_CD_MS),
                        getBool(p, k + "enabled", true)));
            }
        }
        return new OrderCombo(on, skills, getBool(p, "warrior.order.skipNotReady", d.skipNotReady()),
                getBool(p, "warrior.order.rWhileWaiting", d.rWhileWaiting()), getLong(p, "warrior.order.rMs", d.rMs()));
    }

    private static void writeArcher(Properties p, ArcherConfig a) {
        writeCombo(p, "archer.", a.combo());
        writeBuffs(p, "archer.", a.buffs());
        p.setProperty("archer.cancel", Boolean.toString(a.cancel()));
        p.setProperty("archer.wsDelayMs", Long.toString(a.wsDelayMs()));
        p.setProperty("archer.holdMs", Long.toString(a.holdMs()));
        p.setProperty("archer.wsGapMs", Long.toString(a.wsGapMs()));
    }

    private static ArcherConfig readArcher(Properties p, ArcherConfig d) {
        return new ArcherConfig(readCombo(p, "archer.", d.combo()), readBuffs(p, "archer.", d.buffs()),
                getBool(p, "archer.cancel", d.cancel()), getLong(p, "archer.wsDelayMs", d.wsDelayMs()),
                getLong(p, "archer.holdMs", d.holdMs()), getLong(p, "archer.wsGapMs", d.wsGapMs()));
    }

    private static void writeRoute(Properties p, RouteConfig r) {
        p.setProperty("route.enabled", Boolean.toString(r.enabled()));
        p.setProperty("route.name", r.routeName());
        writeRect(p, "route.coord", r.coordRegion());
        writePoint(p, "route.npc", r.npcClick());
        writePointOrNone(p, "route.repairMenu", r.repairMenu());
        writePoints(p, "route.repairItems", r.repairItems());
        writePointOrNone(p, "route.close", r.closeButton());
        p.setProperty("route.chatLine", r.chatLine());
        p.setProperty("route.townWaitMs", Long.toString(r.townWaitMs()));
        p.setProperty("route.stepTimeoutMs", Long.toString(r.stepTimeoutMs()));
        p.setProperty("route.arriveRadius", Integer.toString(r.arriveRadius()));
    }

    private static RouteConfig readRoute(Properties p, RouteConfig d) {
        return new RouteConfig(getBool(p, "route.enabled", d.enabled()), p.getProperty("route.name", d.routeName()),
                readRect(p, "route.coord"), readPoint(p, "route.npc"),
                readPointOr(p, "route.repairMenu", d.repairMenu()),
                p.containsKey("route.repairItems.count") ? readPoints(p, "route.repairItems") : d.repairItems(),
                readPointOr(p, "route.close", d.closeButton()),
                p.getProperty("route.chatLine", d.chatLine()), getLong(p, "route.townWaitMs", d.townWaitMs()),
                getLong(p, "route.stepTimeoutMs", d.stepTimeoutMs()),
                getInt(p, "route.arriveRadius", d.arriveRadius()));
    }

    private static void writeRect(Properties p, String k, Rect r) {
        if (r == null) return;
        p.setProperty(k + ".x", Integer.toString(r.x()));
        p.setProperty(k + ".y", Integer.toString(r.y()));
        p.setProperty(k + ".width", Integer.toString(r.width()));
        p.setProperty(k + ".height", Integer.toString(r.height()));
    }

    private static Rect readRect(Properties p, String k) {
        if (!p.containsKey(k + ".width")) return null;
        return new Rect(getInt(p, k + ".x", 0), getInt(p, k + ".y", 0), getInt(p, k + ".width", 1),
                getInt(p, k + ".height", 1));
    }

    private static SessionConfig readSession(Properties p, SessionConfig d) {
        return new SessionConfig(getInt(p, "session.maxMinutes", d.maxMinutes()),
                p.getProperty("session.stopAt", d.stopAt()), getInt(p, "session.summaryMinutes", d.summaryMinutes()),
                getBool(p, "session.alertPhotos", d.alertPhotos()),
                getBool(p, "session.telegramCommands", d.telegramCommands()),
                getInt(p, "session.noTargetSeconds", d.noTargetSeconds()),
                getInt(p, "session.novaJitterPx", d.novaJitterPx()));
    }

    private static void writeWeaponSwap(Properties p, WeaponSwapConfig w) {
        p.setProperty("swap.enabled", Boolean.toString(w.enabled()));
        p.setProperty("swap.bar", w.bar());
        p.setProperty("swap.low", fmt(w.low()));
        p.setProperty("swap.high", fmt(w.high()));
        writePoint(p, "swap.equipped", w.equippedSlot());
        writePoint(p, "swap.slot", w.swapSlot());
        p.setProperty("swap.drag", Boolean.toString(w.drag()));
    }

    private static WeaponSwapConfig readWeaponSwap(Properties p, WeaponSwapConfig d) {
        return new WeaponSwapConfig(getBool(p, "swap.enabled", d.enabled()), p.getProperty("swap.bar", d.bar()),
                getDouble(p, "swap.low", d.low()), getDouble(p, "swap.high", d.high()),
                readPoint(p, "swap.equipped"), readPoint(p, "swap.slot"), getBool(p, "swap.drag", d.drag()));
    }

    private static void writeSupply(Properties p, SupplyConfig s) {
        writePot(p, "supply.minor", s.minor());
        p.setProperty("supply.minorMinMp", fmt(s.minorMinMp()));
        p.setProperty("supply.potOut", Boolean.toString(s.potOutCheck()));
        p.setProperty("supply.potOutAction", s.potOutAction().name());
        p.setProperty("supply.autoTown", Boolean.toString(s.autoTown()));
        p.setProperty("supply.autoTownHp", fmt(s.autoTownHp()));
        p.setProperty("supply.town.bar", s.townBarKey());
        p.setProperty("supply.town.slot", s.townSlotKey());
        writePoint(p, "supply.town.click", s.townClick());
        p.setProperty("supply.minorWithFarm", Boolean.toString(s.minorWithFarm()));
    }

    private static SupplyConfig readSupply(Properties p, SupplyConfig d) {
        PotOutAction action;
        try {
            action = PotOutAction.valueOf(p.getProperty("supply.potOutAction", d.potOutAction().name()));
        } catch (IllegalArgumentException e) {
            action = d.potOutAction();
        }
        return new SupplyConfig(readPot(p, "supply.minor", d.minor()), getDouble(p, "supply.minorMinMp",
                d.minorMinMp()), getBool(p, "supply.potOut", d.potOutCheck()), action,
                getBool(p, "supply.autoTown", d.autoTown()), getDouble(p, "supply.autoTownHp", d.autoTownHp()),
                p.getProperty("supply.town.bar", d.townBarKey()), p.getProperty("supply.town.slot", d.townSlotKey()),
                readPoint(p, "supply.town.click"), getBool(p, "supply.minorWithFarm", d.minorWithFarm()));
    }

    private static void writeSafety(Properties p, SafetyConfig s) {
        p.setProperty("safety.dryRun", Boolean.toString(s.dryRun()));
        p.setProperty("safety.blackBox", Boolean.toString(s.blackBox()));
        p.setProperty("safety.deathByHp", Boolean.toString(s.deathByHp()));
        writePoint(p, "safety.deathAnchor", s.deathAnchor());
        writePoint(p, "safety.disconnectAnchor", s.disconnectAnchor());
        p.setProperty("safety.freezeCheck", Boolean.toString(s.freezeCheck()));
        p.setProperty("safety.freezeSeconds", Integer.toString(s.freezeSeconds()));
        p.setProperty("safety.alerts", Boolean.toString(s.alerts()));
        p.setProperty("safety.telegram.token", s.telegramToken());
        p.setProperty("safety.telegram.chatId", s.telegramChatId());
        p.setProperty("safety.discord.webhook", s.discordWebhook());
    }

    private static SafetyConfig readSafety(Properties p, SafetyConfig d) {
        return new SafetyConfig(getBool(p, "safety.dryRun", d.dryRun()), getBool(p, "safety.blackBox", d.blackBox()),
                getBool(p, "safety.deathByHp", d.deathByHp()), readPoint(p, "safety.deathAnchor"),
                readPoint(p, "safety.disconnectAnchor"), getBool(p, "safety.freezeCheck", d.freezeCheck()),
                getInt(p, "safety.freezeSeconds", d.freezeSeconds()), getBool(p, "safety.alerts", d.alerts()),
                p.getProperty("safety.telegram.token", d.telegramToken()),
                p.getProperty("safety.telegram.chatId", d.telegramChatId()),
                p.getProperty("safety.discord.webhook", d.discordWebhook()));
    }

    private static void writePoint(Properties p, String k, Point2D pt) {
        if (pt == null) return;
        p.setProperty(k + ".x", Integer.toString(pt.x()));
        p.setProperty(k + ".y", Integer.toString(pt.y()));
    }

    private static Point2D readPoint(Properties p, String k) {
        if (!p.containsKey(k + ".x") || !p.containsKey(k + ".y")) return null;
        return new Point2D(getInt(p, k + ".x", 0), getInt(p, k + ".y", 0));
    }

    /** A point whose default is not null: a cleared point is saved as {@code <k>.none=true}. */
    private static void writePointOrNone(Properties p, String k, Point2D pt) {
        if (pt == null) p.setProperty(k + ".none", "true");
        else writePoint(p, k, pt);
    }

    private static Point2D readPointOr(Properties p, String k, Point2D d) {
        if (getBool(p, k + ".none", false)) return null;
        Point2D v = readPoint(p, k);
        return v != null ? v : d;
    }

    private static void writePoints(Properties p, String k, List<Point2D> pts) {
        p.setProperty(k + ".count", Integer.toString(pts.size()));
        for (int i = 0; i < pts.size(); i++) writePoint(p, k + "." + i, pts.get(i));
    }

    private static List<Point2D> readPoints(Properties p, String k) {
        List<Point2D> out = new ArrayList<>();
        int n = getInt(p, k + ".count", 0);
        for (int i = 0; i < n; i++) {
            Point2D pt = readPoint(p, k + "." + i);
            if (pt != null) out.add(pt);
        }
        return out;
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
