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
        bus.addListener((BuildCreativeModeTabContentsEvent e) -> {
            if (e.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) e.accept(Content.RAILWAY_ADMIN_ITEM);
        });
    }
}
