package io.github.alexpitcher.railwaylink.client;

import io.github.alexpitcher.railwaylink.RailwayLink;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Feeds {@link AnimationClock} one tick per client tick (it stands still while the game is paused). */
@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID, value = Dist.CLIENT)
public final class AnimationClockTicker {
    private AnimationClockTicker() {}

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) AnimationClock.tick(Minecraft.getInstance().isPaused());
    }
}
