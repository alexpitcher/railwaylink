package io.github.alexpitcher.railwaylink.client;

import io.github.alexpitcher.railwaylink.Content;
import io.github.alexpitcher.railwaylink.RailwayLink;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientSetup {
    private ClientSetup() {}

    @SubscribeEvent
    public static void renderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(Content.RAILWAY_ADMIN_ENTITY.get(), AdminMapRenderer::new);
        event.registerBlockEntityRenderer(Content.STATION_BOARD_ENTITY.get(), StationBoardRenderer::new);
    }
}
