package io.github.alexpitcher.railwaylink;

import com.mojang.logging.LogUtils;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import io.github.alexpitcher.railwaylink.core.operator.OperatorStore;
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

    private ServerState() {}

    /** The registry for the running server. Only meaningful between server start and stop. */
    public static OperatorRegistry operators() { return registry; }

    static Path fileFor(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("railwaylink").resolve("operators.json");
    }

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent e) {
        file = fileFor(e.getServer());
        registry = OperatorStore.load(file);
        LOGGER.info("RailwayLink: loaded {} operator(s) from {}", registry.all().size(), file);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || file == null) return;
        if (e.getServer().getTickCount() % SAVE_CHECK_TICKS == 0) saveIfDirty();
    }

    @SubscribeEvent
    public static void onStopping(ServerStoppingEvent e) {
        saveIfDirty();
        file = null;
    }

    private static void saveIfDirty() {
        if (file == null || !registry.takeDirty()) return;
        try {
            OperatorStore.save(file, registry);
        } catch (IOException ex) {
            LOGGER.error("RailwayLink: could not save operators to {}; will retry", file, ex);
            registry.markDirty();
        }
    }
}
