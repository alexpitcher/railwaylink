package io.github.alexpitcher.railwaylink.client.studio;

import io.github.alexpitcher.railwaylink.RailwayLink;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import org.mtr.core.data.Siding;
import org.mtr.mod.screen.SavedRailScreenBase;
import org.mtr.mod.screen.SidingScreen;

/**
 * Makes MTR's "Selected Vehicle: Edit" button on the siding screen open the Studio. MTR's own picker stays reachable from
 * the Studio's "List" button. Without Ponder the screen is left exactly as it was.
 */
@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID, value = Dist.CLIENT)
public final class StudioEntry {
    private StudioEntry() {}

    @SubscribeEvent
    public static void sidingScreen(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        if (!(screen instanceof SidingScreen) || !ModList.get().isLoaded("ponder")) return;
        if (!(field(SavedRailScreenBase.class, "savedRailBase", screen) instanceof Siding siding)
                || !(field(SidingScreen.class, "buttonSelectTrain", screen) instanceof net.minecraft.client.gui.components.Button edit)
                || !event.getListenersList().contains(edit)) return;
        event.removeListener(edit);
        event.addListener(Button.builder(edit.getMessage(), b -> Minecraft.getInstance().setScreen(new StudioScreen(screen, siding, edit::onPress)))
                .bounds(edit.getX(), edit.getY(), edit.getWidth(), edit.getHeight())
                .build());
    }

    /** MTR keeps these in private fields of its screens; the field names are the same in MTR's own jar. */
    private static Object field(Class<?> owner, String name, Object target) {
        try {
            var field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }
}
