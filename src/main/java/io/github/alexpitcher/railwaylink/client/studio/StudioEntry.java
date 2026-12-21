package io.github.alexpitcher.railwaylink.client.studio;

import io.github.alexpitcher.railwaylink.RailwayLink;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import org.mtr.core.data.Siding;
import org.mtr.mod.screen.SavedRailScreenBase;
import org.mtr.mod.screen.SidingScreen;

/** Adds a "Studio" button to MTR's siding screen. MTR's own editor stays exactly as it was. */
@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID, value = Dist.CLIENT)
public final class StudioEntry {
    private StudioEntry() {}

    @SubscribeEvent
    public static void sidingScreen(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        if (!(screen instanceof SidingScreen) || !ModList.get().isLoaded("ponder")) return;
        Siding siding = sidingOf(screen);
        if (siding == null) return;
        // Top edge: MTR's siding number field starts 20 pixels down.
        Button studio = Button.builder(Component.literal("Studio"), b -> {
                    var cars = siding.getVehicleCars().stream().map(car -> car.getVehicleId()).toList();
                    Minecraft.getInstance().setScreen(new StudioScreen(screen, siding.getTransportMode(), cars));
                })
                .bounds(screen.width - 68, 0, 64, 18)
                .build();
        event.addListener(studio);
    }

    /** MTR keeps the siding it edits in a protected field of its base screen; the field name is the same in MTR's own jar. */
    private static Siding sidingOf(Screen screen) {
        try {
            var field = SavedRailScreenBase.class.getDeclaredField("savedRailBase");
            field.setAccessible(true);
            return field.get(screen) instanceof Siding siding ? siding : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }
}
