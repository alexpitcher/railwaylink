package io.github.alexpitcher.railwaylink;

import com.mojang.logging.LogUtils;
import io.github.alexpitcher.railwaylink.core.cancel.CancellationStore;
import io.github.alexpitcher.railwaylink.core.cancel.HoldStore;
import io.github.alexpitcher.railwaylink.mtr.Events;
import io.github.alexpitcher.railwaylink.mtr.Holds;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import io.github.alexpitcher.railwaylink.core.operator.OperatorStore;
import io.github.alexpitcher.railwaylink.mtr.Cancellations;
import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

/** Owns the operator registry for the running server: loads it on start, saves when changed and on stop. */
@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID)
public final class ServerState {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int SAVE_CHECK_TICKS = 100;

    private static volatile OperatorRegistry registry = new OperatorRegistry();
    private static Path file;
    private static Path cancelFile;
    private static Path holdFile;
    private static Path pinFile;

    private ServerState() {}

    /** The registry for the running server. Only meaningful between server start and stop. */
    public static OperatorRegistry operators() { return registry; }

    static Path dirFor(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("railwaylink");
    }

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent e) {
        io.github.alexpitcher.railwaylink.mtr.RuntimeState.reset();
        file = dirFor(e.getServer()).resolve("operators.json");
        cancelFile = dirFor(e.getServer()).resolve("cancellations.json");
        registry = OperatorStore.load(file);
        var pending = CancellationStore.load(cancelFile);
        Cancellations.book().restorePending(pending);
        holdFile = dirFor(e.getServer()).resolve("holds.json");
        var holds = HoldStore.load(holdFile);
        Holds.book().restore(holds);
        if (!holds.isEmpty()) LOGGER.info("RailwayLink: restored {} hold(s)", holds.size());
        pinFile = dirFor(e.getServer()).resolve("pins.json");
        io.github.alexpitcher.railwaylink.mtr.IntentPins.pins().restore(io.github.alexpitcher.railwaylink.core.cancel.PinStore.load(pinFile));
        LOGGER.info("RailwayLink: loaded {} operator(s) and {} pending cancellation(s) from {}", registry.all().size(), pending.size(), dirFor(e.getServer()));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || (file == null && cancelFile == null && holdFile == null)) return;
        Events.deliver();
        if (e.getServer().getTickCount() % 1200 == 0) io.github.alexpitcher.railwaylink.mtr.AgreementNotices.tick(System.currentTimeMillis());
        if (e.getServer().getTickCount() % 20 == 0) io.github.alexpitcher.railwaylink.mtr.ScheduledRunner.tick(System.currentTimeMillis());
        if (e.getServer().getTickCount() % 20 == 5) for (String dim : io.github.alexpitcher.railwaylink.mtr.MtrNetwork.dimensions()) io.github.alexpitcher.railwaylink.mtr.MtrNetwork.runOnSimulator(dim, io.github.alexpitcher.railwaylink.mtr.IntentPins::sweep);
        io.github.alexpitcher.railwaylink.mtr.NativeEditHooks.tick(e.getServer().getTickCount());
        if (e.getServer().getTickCount() % SAVE_CHECK_TICKS == 0) saveIfDirty();
    }

    @SubscribeEvent
    public static void onStopping(ServerStoppingEvent e) {
        saveIfDirty();
        file = null;
        cancelFile = null;
        holdFile = null;
        pinFile = null;
        registry = new OperatorRegistry();
        io.github.alexpitcher.railwaylink.mtr.RuntimeState.reset();
        io.github.alexpitcher.railwaylink.mtr.MtrNetwork.reset(); // MTR's simulators of this world are gone; the next world's register themselves as they tick
    }

    /** Writes anything unsaved now, on the calling (server) thread. */
    public static void saveNow() { saveIfDirty(); }

    private static void saveIfDirty() {
        if (file != null && registry.takeDirty()) {
            try {
                OperatorStore.save(file, registry);
            } catch (IOException ex) {
                LOGGER.error("RailwayLink: could not save operators to {}; will retry", file, ex);
                registry.markDirty();
            }
        }
        if (cancelFile != null && Cancellations.book().takeDirty()) {
            try {
                CancellationStore.save(cancelFile, Cancellations.book());
            } catch (IOException ex) {
                LOGGER.error("RailwayLink: could not save cancellations to {}; will retry", cancelFile, ex);
                Cancellations.book().markDirty();
            }
        }
        if (pinFile != null && io.github.alexpitcher.railwaylink.mtr.IntentPins.pins().takeDirty()) {
            try {
                io.github.alexpitcher.railwaylink.core.cancel.PinStore.save(pinFile, io.github.alexpitcher.railwaylink.mtr.IntentPins.pins());
            } catch (IOException ex) {
                LOGGER.error("RailwayLink: could not save pins to {}; will retry", pinFile, ex);
                io.github.alexpitcher.railwaylink.mtr.IntentPins.pins().markDirty();
            }
        }
        if (holdFile != null && Holds.book().takeDirty()) {
            try {
                HoldStore.save(holdFile, Holds.book());
            } catch (IOException ex) {
                LOGGER.error("RailwayLink: could not save holds to {}; will retry", holdFile, ex);
                Holds.book().markDirty();
            }
        }
    }
}
