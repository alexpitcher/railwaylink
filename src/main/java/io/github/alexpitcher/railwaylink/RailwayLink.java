package io.github.alexpitcher.railwaylink;

import com.mojang.logging.LogUtils;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(RailwayLink.MOD_ID)
public final class RailwayLink {
    public static final String MOD_ID = "railwaylink";

    public RailwayLink() {
        var info = BuildInfo.current();
        LogUtils.getLogger().info("{}", info.describe());
        net.minecraftforge.fml.CrashReportCallables.registerCrashCallable("RailwayLink build", info::describe);
        var bus = FMLJavaModLoadingContext.get().getModEventBus();
        Content.register(bus);
        RailwayTabs.REGISTER.register(bus);
        io.github.alexpitcher.railwaylink.network.DashboardNet.register();
        net.minecraftforge.fml.ModLoadingContext.get().registerConfig(net.minecraftforge.fml.config.ModConfig.Type.SERVER, io.github.alexpitcher.railwaylink.mtr.NoticeDelivery.SPEC);
    }
}
