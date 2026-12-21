package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.Content;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.block.StationBoardBlockEntity;
import io.github.alexpitcher.railwaylink.block.WorkstationBlockEntity;
import io.github.alexpitcher.railwaylink.client.BindScreen;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * DEV ONLY (gametest source set, never shipped). With {@code -Drailwaylink.walk=true} it plays the bind use cases in a real client:
 * right-clicks really go through the client's use-item path to the server, and the screen's buttons are clicked through the GUI's own
 * mouse handling. It writes {@code run/walkthrough/results.txt} and screenshots, then exits. Not OS-level mouse input.
 */
@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID, value = Dist.CLIENT)
public final class BindWalkthrough {
    private static final boolean ON = Boolean.getBoolean("railwaylink.walk") || "1".equals(System.getenv("RAILWAYLINK_WALK"));
    private record Job(int delay, BooleanSupplier run, String name, boolean poll) {}
    private static final ArrayDeque<Job> JOBS = new ArrayDeque<>();
    private static final List<String> RESULTS = new ArrayList<>();
    private static boolean queued, worldRequested;
    private static int tick, waited, steps;
    private static volatile TwoOperatorFixture fixture;
    private static volatile BlockPos ws, board;
    private static volatile String failure;
    private static volatile boolean ready;
    /** Written on the server thread each tick; the client reads these, never the block entities directly. */
    private static volatile String wsOperator = "?", boardStation = "?", boardOffered = "?";
    private static volatile boolean boardBoundSeen;
    private static final List<Runnable> DUE = new ArrayList<>();
    private static final List<Integer> DUE_AT = new ArrayList<>();
    private static int serverTick;

    private BindWalkthrough() {}

    private static Minecraft mc() { return Minecraft.getInstance(); }
    private static ServerLevel level() { return sp().serverLevel(); }
    private static ServerPlayer sp() { return mc().getSingleplayerServer().getPlayerList().getPlayers().get(0); }
    private static void server(Runnable r) { mc().getSingleplayerServer().execute(r); }

    private static void step(String name, int delay, BooleanSupplier body) { JOBS.add(new Job(delay, body, name, false)); }
    private static void act(String name, Runnable body) { step(name, 4, () -> { try { body.run(); } catch (RuntimeException ex) { check(name + " threw " + ex, false); } return true; }); }
    private static void waitFor(String name, int maxTicks, BooleanSupplier ok) { JOBS.add(new Job(maxTicks, ok, name, true)); }
    private static void check(String what, boolean ok) { RESULTS.add((ok ? "PASS  " : "FAIL  ") + what); if (!ok && failure == null) failure = what; }
    private static void shot(String name) {
        step("shot " + name, 10, () -> { Screenshot.grab(new File("."), name + ".png", mc().getMainRenderTarget(), c -> {}); return true; });
    }

    private static void clickWidget(String contains) {
        var sc = mc().screen;
        if (sc == null) { check("click '" + contains + "': no screen open", false); return; }
        for (var child : sc.children()) {
            if (child instanceof AbstractWidget w && w.getMessage().getString().contains(contains)) {
                w.mouseClicked(w.getX() + 2, w.getY() + 2, 0);
                return;
            }
        }
        check("click '" + contains + "': no such button on the screen", false);
    }

    private static boolean enabled(String contains) {
        var sc = mc().screen;
        if (sc == null) return false;
        for (var child : sc.children()) if (child instanceof AbstractWidget w && w.getMessage().getString().contains(contains)) return w.active;
        return false;
    }

    private static void rightClick(BlockPos pos) {
        var hit = new BlockHitResult(new Vec3(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5), Direction.UP, pos, false);
        mc().gameMode.useItemOn(mc().player, InteractionHand.MAIN_HAND, hit);
    }

    private static void script() {
        step("world", 60, () -> true);
        waitFor("fixture", 3000, () -> fixture != null);
        act("operator and admin", () -> server(() -> {
            var player = sp();
            var reg = ServerState.operators();
            reg.create("walk", "walkrail", "Walk Rail", 0);
            reg.setMember("walk", "walkrail", player.getUUID(), Role.ADMIN, 0);
        }));
        act("place workstation near the player", () -> server(() -> {
            var player = sp();
            var at = player.blockPosition().relative(Direction.EAST, 2);
            ws = new BlockPos(at.getX(), level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ()), at.getZ());
            level().setBlockAndUpdate(ws, Content.RAILWAY_WORKSTATION.get().defaultBlockState());
        }));
        waitFor("workstation placed", 200, () -> ws != null);
        act("walk up to the workstation", () -> server(() -> sp().teleportTo(ws.getX() - 1.5, ws.getY(), ws.getZ() + 0.5)));
        waitFor("player near workstation", 200, () -> mc().player != null && mc().player.distanceToSqr(ws.getX(), ws.getY(), ws.getZ()) < 16);
        act("right-click the unbound workstation", () -> rightClick(ws));
        waitFor("setup screen opens", 200, () -> mc().screen instanceof BindScreen);
        shot("01-workstation-first-bind");
        act("choose Walk Rail", () -> clickWidget("Walk Rail"));
        act("Done enabled", () -> check("Done is enabled once an operator is chosen", enabled("Done")));
        act("click Done", () -> clickWidget("Done"));
        waitFor("server binds the workstation", 200, () -> "walkrail".equals(wsOperator));
        act("server state after Done", () -> check("server binds the workstation to Walk Rail after Done (saw: " + wsOperator + ")", "walkrail".equals(wsOperator)));
        act("sneak with an empty hand", () -> { mc().player.connection.send(new ServerboundPlayerCommandPacket(mc().player, ServerboundPlayerCommandPacket.Action.PRESS_SHIFT_KEY)); });
        act("right-click the bound workstation while sneaking", () -> rightClick(ws));
        waitFor("reconfigure screen opens", 200, () -> mc().screen instanceof BindScreen);
        shot("02-workstation-reconfigure");
        act("Unbind", () -> clickWidget("Unbind"));
        waitFor("server unbinds", 200, () -> "".equals(wsOperator));
        act("server state after Unbind", () -> check("Unbind clears the workstation (saw: \"" + wsOperator + "\")", "".equals(wsOperator)));
        act("release sneak", () -> mc().player.connection.send(new ServerboundPlayerCommandPacket(mc().player, ServerboundPlayerCommandPacket.Action.RELEASE_SHIFT_KEY)));
        act("right-click the unbound workstation again", () -> rightClick(ws));
        waitFor("setup screen again", 200, () -> mc().screen instanceof BindScreen);
        act("cancel", () -> clickWidget("Cancel"));
        act("state after Cancel", () -> check("Cancel closes the screen without binding", mc().screen == null && "".equals(wsOperator)));
        act("finish workstation", () -> { });

        // board: far from every station first, then next to one
        act("place board far away", () -> server(() -> {
            var player = sp();
            var far = player.blockPosition().relative(Direction.NORTH, 200);
            board = new BlockPos(far.getX(), level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, far.getX(), far.getZ()), far.getZ());
            level().setBlockAndUpdate(board, Content.STATION_BOARD.get().defaultBlockState());
            player.teleportTo(board.getX() - 1.5, board.getY(), board.getZ() + 0.5);
        }));
        waitFor("far board placed", 300, () -> board != null && mc().player != null && mc().player.distanceToSqr(board.getX(), board.getY(), board.getZ()) < 16);
        act("right-click the far board", () -> rightClick(board));
        waitFor("board screen opens", 200, () -> mc().screen instanceof BindScreen);
        shot("03-board-far-from-station");
        act("check far board refuses", () -> check("Done is disabled with no station in reach", !enabled("Done")));
        act("cancel far board", () -> clickWidget("Cancel"));

        act("move the board next to a station", () -> server(() -> {
            var st = fixture.sim.stations.stream().filter(s -> s.getName().equals(fixture.stationA)).findFirst().orElse(null);
            if (st == null) { failure = "no station named " + fixture.stationA; return; }
            int x = (int) st.getMinX() - 2, z = (int) st.getMinZ() - 2;
            var at = new BlockPos(x, level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
            level().removeBlock(board, false);
            board = at;
            level().setBlockAndUpdate(board, Content.STATION_BOARD.get().defaultBlockState());
            sp().teleportTo(board.getX() - 1.5, board.getY(), board.getZ() + 0.5);
        }));
        waitFor("board moved", 300, () -> board != null && mc().player != null && mc().player.distanceToSqr(board.getX(), board.getY(), board.getZ()) < 16);
        act("right-click the near board", () -> rightClick(board));
        waitFor("near board screen opens", 200, () -> mc().screen instanceof BindScreen);
        shot("04-board-next-to-station");
        act("Done enabled next to a station", () -> check("Done is enabled when a station is in reach", enabled("Done")));
        act("click Done on the board", () -> clickWidget("Done"));
        waitFor("board bound", 200, () -> boardBoundSeen);
        act("check board station", () -> check("the board binds to the station it stands in (saw: \"" + boardStation + "\", offered: \"" + boardOffered + "\")", fixture.stationA.equals(boardStation)));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (!ON || e.phase != TickEvent.Phase.END) return;
        tick++;
        if (mc().level == null) {
            if (!worldRequested && mc().getOverlay() == null && (mc().screen instanceof TitleScreen || mc().screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen) && tick > 60) {
                worldRequested = true;
                mc().createWorldOpenFlows().createFreshLevel("rl_walk",
                        new LevelSettings("rl_walk", GameType.CREATIVE, false, Difficulty.PEACEFUL, false, new GameRules(), WorldDataConfiguration.DEFAULT),
                        new WorldOptions(1L, false, false),
                        reg -> reg.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions());
            }
            return;
        }
        if (mc().player == null || mc().getSingleplayerServer() == null) return;
        if (!queued) {
            queued = true;
            server(() -> { TwoOperatorFixture.readyWithStationsOnly = true; TwoOperatorFixture.build(serverStage(), f -> fixture = f); });
            script();
        }
        Job j = JOBS.peek();
        if (j == null || finished) { finish(); return; }
        if (j.poll()) {
            if (j.run().getAsBoolean()) { RESULTS.add("ok    " + j.name()); JOBS.poll(); waited = 0; }
            else if (++waited > j.delay()) { check("timed out: " + j.name() + " (wsOperator=" + wsOperator + ", boardStation=" + boardStation + ", boardOffered=" + boardOffered + ")", false); JOBS.poll(); waited = 0; }
        } else {
            if (++waited >= j.delay()) { j.run().getAsBoolean(); JOBS.poll(); waited = 0; }
        }
        if (failure != null && JOBS.isEmpty()) finish();
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (!ON || e.phase != TickEvent.Phase.END) return;
        serverTick++;
        if (mc().getSingleplayerServer() == null || mc().getSingleplayerServer().getPlayerList().getPlayers().isEmpty()) return;
        try {
            var lvl = level();
            if (ws != null) { var be = lvl.getBlockEntity(ws); wsOperator = be instanceof WorkstationBlockEntity w ? (w.operator() == null ? "" : w.operator()) : "no-entity"; }
            if (board != null) {
                var be = lvl.getBlockEntity(board);
                boardBoundSeen = be instanceof StationBoardBlockEntity b && b.bound();
                boardStation = be instanceof StationBoardBlockEntity b2 && b2.bound() ? b2.stationName() : "";
                boardOffered = io.github.alexpitcher.railwaylink.bind.BindService.stationFor(sp(), board).map(x -> x.name()).orElse("");
            }
        } catch (RuntimeException ex) { wsOperator = "error " + ex; }
        List<Runnable> run = new ArrayList<>();
        synchronized (DUE) {
            for (int i = DUE.size() - 1; i >= 0; i--) if (DUE_AT.get(i) <= serverTick) { run.add(DUE.remove(i)); DUE_AT.remove(i); }
        }
        run.forEach(Runnable::run);
    }

    private static boolean finished;
    private static void finish() {
        if (finished) return;
        finished = true;
        try {
            Files.createDirectories(new File("walkthrough").toPath());
            Files.writeString(new File("walkthrough/results.txt").toPath(), String.join("\n", RESULTS) + "\n" + (failure == null ? "ALL PASS" : "STOPPED: " + failure) + "\n");
        } catch (Exception ex) { ex.printStackTrace(); }
        mc().stop();
    }

    private static Stage serverStage() {
        return new Stage() {
            public net.minecraft.server.level.ServerLevel level() { return BindWalkthrough.level(); }
            public void after(int ticks, Runnable r) { synchronized (DUE) { DUE.add(r); DUE_AT.add(serverTick + ticks); } }
            public void fail(String message) { failure = message; }
        };
    }
}
