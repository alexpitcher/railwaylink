package io.github.alexpitcher.railwaylink;

import net.minecraft.world.item.CreativeModeTabs;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(RailwayLink.MOD_ID)
public final class RailwayLink {
    public static final String MOD_ID = "railwaylink";

    public RailwayLink() {
        var bus = FMLJavaModLoadingContext.get().getModEventBus();
        Content.register(bus);
        io.github.alexpitcher.railwaylink.network.DashboardNet.register();
        net.minecraftforge.fml.ModLoadingContext.get().registerConfig(net.minecraftforge.fml.config.ModConfig.Type.SERVER, io.github.alexpitcher.railwaylink.mtr.NoticeDelivery.SPEC);
        bus.addListener((BuildCreativeModeTabContentsEvent e) -> {
            if (e.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) { e.accept(Content.RAILWAY_ADMIN_ITEM); e.accept(Content.RAILWAY_WORKSTATION_ITEM); e.accept(Content.STATION_BOARD_ITEM); }
        });
    }
}
