package io.github.alexpitcher.railwaylink;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(RailwayLink.MOD_ID)
public final class RailwayLink {
    public static final String MOD_ID = "railwaylink";

    public RailwayLink() {
        com.mojang.logging.LogUtils.getLogger().info("RailwayLink {}", BuildInfo.describe());
        var bus = FMLJavaModLoadingContext.get().getModEventBus();
        Content.register(bus);
        RailwayTabs.REGISTER.register(bus);
        io.github.alexpitcher.railwaylink.network.DashboardNet.register();
        net.minecraftforge.fml.ModLoadingContext.get().registerConfig(net.minecraftforge.fml.config.ModConfig.Type.SERVER, io.github.alexpitcher.railwaylink.mtr.NoticeDelivery.SPEC);
    }
}
