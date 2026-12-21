package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.client.BindClient;
import io.github.alexpitcher.railwaylink.network.BindNet;
import java.io.File;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * DEV ONLY (gametest source set, never shipped). With {@code -Drailwaylink.bindshot=true} it opens the bind screen for a workstation and
 * for a station board on the real client and saves each to {@code run/screenshots}, then exits. Run under xvfb:
 * {@code xvfb-run -a ./gradlew runClient -Drailwaylink.bindshot=true}.
 */
@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID, value = Dist.CLIENT)
public final class BindScreenShowcase {
    private static final boolean ON = Boolean.getBoolean("railwaylink.bindshot");
    private static int tick, step;

    private BindScreenShowcase() {}

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent e) {
        if (!ON || e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        tick++;
        if (tick < 60) return;
        if (tick % 60 == 0) {
            switch (step++) {
                case 0 -> BindClient.open(new BindNet.Offer(new BlockPos(0, 64, 0), BindNet.Kind.WORKSTATION, false, "", "", "",
                        List.of(new BindNet.Choice("northline", "Northline Rail"), new BindNet.Choice("harbour", "Harbour Transit"), new BindNet.Choice("ridge", "Ridge Metro"))));
                case 1 -> shot(mc, "bind-workstation-first.png");
                case 2 -> BindClient.open(new BindNet.Offer(new BlockPos(0, 64, 0), BindNet.Kind.BOARD, false, "", "unassigned", "Central Exchange", List.of()));
                case 3 -> shot(mc, "bind-board-first.png");
                case 4 -> BindClient.open(new BindNet.Offer(new BlockPos(0, 64, 0), BindNet.Kind.WORKSTATION, true, "northline", "", "",
                        List.of(new BindNet.Choice("northline", "Northline Rail"), new BindNet.Choice("harbour", "Harbour Transit"))));
                case 5 -> shot(mc, "bind-workstation-reconfigure.png");
                default -> mc.stop();
            }
        }
    }

    private static void shot(Minecraft mc, String name) {
        Screenshot.grab(new File("."), name, mc.getMainRenderTarget(), c -> System.out.println("bind showcase saved " + name + ": " + c.getString()));
    }
}
