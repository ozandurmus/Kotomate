package com.kotomate.modules;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.action.ActionSteps;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.RepairConfig;
import com.kotomate.core.config.ProfileConfig.RouteConfig;
import com.kotomate.core.config.ProfileConfig.SupplyConfig;
import com.kotomate.core.logging.Log;
import com.kotomate.core.nav.Coord;
import com.kotomate.core.nav.GridMap;
import com.kotomate.core.nav.Route;
import com.kotomate.core.nav.RouteFollower;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

/**
 * Repair trip as a state machine: TOWN (town key / click from the supply settings) -> WAIT_ARRIVE (zone load) ->
 * WALK_ROUTE (follow a recorded route with {@link RouteFollower}, which joins at the nearest point and works around
 * obstacles) -> CLICK_NPC (click the repair NPC, then the "repair" dialog option if calibrated) -> REPAIR ("repair
 * all", then close) -> CHAT_TPTP (send the chat line) -> DONE. Any missing calibration, a stuck walk, an unreadable
 * coordinate or a step that takes longer than {@code stepTimeoutMs} ends in ABORT with a reason; nothing is retried
 * blindly.
 *
 * <p>It never starts on its own: {@link #start(long)} begins a trip (only with the route section enabled), so the
 * module is inert until the UI wires it. Inputs (keys, clicks, chat) run as queued actions; walking goes through
 * {@link Walker} every tick.
 */
public final class RepairRouteModule implements AutomationModule {
    public enum Step { IDLE, TOWN, WAIT_ARRIVE, WALK_ROUTE, CLICK_NPC, REPAIR, CHAT_TPTP, DONE, ABORT }

    static final int PRIORITY = 16;
    static final String ACTION_ID = "repair-route";
    /** Wait after clicking the NPC (dialog opens) and after choosing the dialog option. */
    static final long DIALOG_WAIT_MS = 800;
    /** Wait after "repair all" before the window is closed. */
    static final long REPAIR_WAIT_MS = 600;
    /** Upper bound for the whole walk, whatever the route length. */
    static final long WALK_MAX_MS = 300_000;
    /** Grid cell size (game units) for obstacle marking and A* detours. */
    static final int CELL = 2;

    private final InputProvider input;
    private final Supplier<RouteConfig> config;
    private final Supplier<SupplyConfig> supply;
    private final Supplier<RepairConfig> repair;
    private final Supplier<Optional<Coord>> coords;
    private final Function<String, List<Route>> routes;
    private final Walker walker;
    private final LongConsumer pause;

    private volatile Step step = Step.IDLE;
    private volatile String reason = "";
    private long stepStartMs;
    private RouteFollower follower;
    private AtomicBoolean pendingDone;
    private Step afterPending;

    /**
     * @param coords player position from the coordinate reader (empty when unreadable)
     * @param routes all recordings of a destination by name (e.g. {@code RouteStore::loadVariants}); empty if none
     */
    public RepairRouteModule(InputProvider input, Supplier<RouteConfig> config, Supplier<SupplyConfig> supply,
                             Supplier<RepairConfig> repair, Supplier<Optional<Coord>> coords,
                             Function<String, List<Route>> routes, Walker walker, LongConsumer pause) {
        if (input == null || config == null || supply == null || coords == null || routes == null
                || walker == null) {
            throw new IllegalArgumentException("input, config, supply, coords, routes and walker are required");
        }
        this.input = input;
        this.config = config;
        this.supply = supply;
        this.repair = repair != null ? repair : () -> null;
        this.coords = coords;
        this.routes = routes;
        this.walker = walker;
        this.pause = pause != null ? pause : RepairSwapModule::sleep;
    }

    @Override
    public String name() {
        return "RepairRouteModule";
    }

    public Step step() {
        return step;
    }

    /** Why the last trip aborted ("" otherwise). */
    public String abortReason() {
        return reason;
    }

    /** The follower of the current / last walk (null before one started). */
    public RouteFollower follower() {
        return follower;
    }

    /** Starts a trip; false (nothing happens) when the route is off, a trip is running or town is not set up. */
    public synchronized boolean start(long nowMs) {
        RouteConfig cfg = config.get();
        if (cfg == null || !cfg.enabled()) return false;
        if (step != Step.IDLE && step != Step.DONE && step != Step.ABORT) return false;
        SupplyConfig s = supply.get();
        if (s == null || !s.townReady()) return false;
        reason = "";
        follower = null;
        pendingDone = null;
        enter(Step.TOWN, nowMs);
        return true;
    }

    /** Stops a running trip (the walker is told to stop); queued route actions are left to the caller's F12. */
    public synchronized void stop() {
        if (step == Step.WALK_ROUTE) walker.stop();
        step = Step.IDLE;
        pendingDone = null;
    }

    /** True when the existing broken-weapon probe says the weapon needs a repair (for a future auto start). */
    public static boolean weaponNeedsRepair(Snapshot snapshot, RepairConfig cfg) {
        if (snapshot == null || cfg == null) return false;
        var red = snapshot.bar(RepairSwapModule.PROBE);
        return red.isPresent() && red.getAsDouble() >= cfg.brokenThreshold();
    }

    @Override
    public synchronized void evaluate(Snapshot snapshot, ActionQueue queue) {
        if (snapshot == null) throw new IllegalArgumentException("snapshot must not be null");
        if (queue == null) throw new IllegalArgumentException("queue must not be null");
        Step now = step;
        if (now == Step.IDLE || now == Step.DONE || now == Step.ABORT) return;
        long t = snapshot.timestampMs();
        RouteConfig cfg = config.get();
        if (cfg == null || !cfg.enabled()) {
            abort("rota kapatıldı", t);
            return;
        }
        if (pendingDone != null) {
            if (pendingDone.get()) {
                pendingDone = null;
                enter(afterPending, t);
            } else if (t - stepStartMs > cfg.stepTimeoutMs()) {
                pendingDone = null;
                abort("adım zaman aşımı: " + now, t);
            }
            return;
        }
        switch (now) {
            case TOWN -> town(queue, t);
            case WAIT_ARRIVE -> waitArrive(cfg, t);
            case WALK_ROUTE -> walk(t);
            case CLICK_NPC -> clickNpc(cfg, queue, t);
            case REPAIR -> repairAll(cfg, queue, t);
            case CHAT_TPTP -> chat(cfg, snapshot, queue, t);
            default -> {
            }
        }
    }

    private void enter(Step s, long nowMs) {
        step = s;
        stepStartMs = nowMs;
        if (s == Step.DONE) Log.info("RepairRouteModule", "Tamir rotası bitti");
    }

    private void abort(String why, long nowMs) {
        if (step == Step.WALK_ROUTE) walker.stop();
        reason = why;
        Log.warn("RepairRouteModule", "Tamir rotası durdu: " + why);
        enter(Step.ABORT, nowMs);
    }

    /** Queues one input sequence; the machine moves to {@code next} once it has run. */
    private void run(ActionQueue queue, Step next, long nowMs, java.util.function.Consumer<ActionSteps> body) {
        AtomicBoolean done = new AtomicBoolean();
        Action a = new Action(ACTION_ID, PRIORITY, () -> {
            ActionSteps steps = new ActionSteps(pause, queue, PRIORITY);
            steps.checkpoint();
            body.accept(steps);
            done.set(true);
        });
        if (!queue.offer(a)) {
            abort("eylem kuyruğu dolu", nowMs);
            return;
        }
        pendingDone = done;
        afterPending = next;
        stepStartMs = nowMs;
    }

    private void town(ActionQueue queue, long t) {
        SupplyConfig s = supply.get();
        if (s == null || !s.townReady()) {
            abort("town ayarı yok", t);
            return;
        }
        KeyCode bar = RepairSwapModule.key(s.townBarKey(), KeyCode.F1);
        KeyCode slot = s.townSlotKey().isBlank() ? null : RepairSwapModule.key(s.townSlotKey(), null);
        Point2D click = s.townClick();
        run(queue, Step.WAIT_ARRIVE, t, steps -> {
            input.tap(bar);
            if (slot != null) input.tap(slot);
            if (click != null) {
                steps.pause(400);
                GameClick.left(input, click.x(), click.y(), pause);
            }
        });
    }

    private void waitArrive(RouteConfig cfg, long t) {
        if (t - stepStartMs < cfg.townWaitMs()) return;
        List<Route> variants = routes.apply(cfg.routeName());
        if (variants == null || variants.isEmpty() || variants.stream().allMatch(Route::isEmpty)) {
            abort("kayıtlı rota yok: " + cfg.routeName(), t);
            return;
        }
        RouteFollower.Settings fs = RouteFollower.Settings.DEFAULT.withArriveRadius(cfg.arriveRadius());
        follower = new RouteFollower(variants, GridMap.fromRoutes(variants, CELL), fs);
        enter(Step.WALK_ROUTE, t);
    }

    private void walk(long t) {
        if (t - stepStartMs > WALK_MAX_MS) {
            abort("yürüyüş çok uzun sürdü", t);
            return;
        }
        Coord cur = coords.get().orElse(null);
        switch (follower.update(cur, t)) {
            case RouteFollower.Command.MoveTo m -> walker.walkTo(cur, m.target());
            case RouteFollower.Command.Arrived a -> {
                walker.stop();
                enter(Step.CLICK_NPC, t);
            }
            case RouteFollower.Command.Failed f -> abort(f.reason(), t);
            case RouteFollower.Command.Wait w -> {
            }
        }
    }

    private void clickNpc(RouteConfig cfg, ActionQueue queue, long t) {
        Point2D npc = cfg.npcClick();
        if (npc == null) {
            abort("NPC noktası ayarlı değil", t);
            return;
        }
        Point2D menu = cfg.repairMenu();
        run(queue, Step.REPAIR, t, steps -> {
            GameClick.left(input, npc.x(), npc.y(), pause);
            steps.pause(DIALOG_WAIT_MS);
            if (menu != null) {
                GameClick.left(input, menu.x(), menu.y(), pause);
                steps.pause(DIALOG_WAIT_MS);
            }
        });
    }

    private void repairAll(RouteConfig cfg, ActionQueue queue, long t) {
        Point2D all = cfg.repairAll();
        if (all == null) {
            abort("tamir butonu ayarlı değil", t);
            return;
        }
        Point2D close = cfg.closeButton();
        run(queue, Step.CHAT_TPTP, t, steps -> {
            GameClick.left(input, all.x(), all.y(), pause);
            steps.pause(REPAIR_WAIT_MS);
            if (close != null) GameClick.left(input, close.x(), close.y(), pause);
            else input.tap(KeyCode.ESCAPE);
        });
    }

    private void chat(RouteConfig cfg, Snapshot snapshot, ActionQueue queue, long t) {
        if (weaponNeedsRepair(snapshot, repair.get())) {
            abort("silah tamirden sonra hâlâ kırmızı", t);
            return;
        }
        String line = cfg.chatLine().strip();
        if (line.isEmpty()) {
            enter(Step.DONE, t);
            return;
        }
        if (!line.chars().allMatch(c -> KeyCode.forChar((char) c).isPresent())) {
            abort("sohbet satırı yazılamıyor (yalnız harf, rakam, boşluk): " + line, t);
            return;
        }
        run(queue, Step.DONE, t, steps -> input.sendChatLine(line));
    }
}
