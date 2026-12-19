package io.github.alexpitcher.railwaylink;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/** RailwayLink's own creative tab, as BorderLink has. */
public final class RailwayTabs {
    public static final DeferredRegister<CreativeModeTab> REGISTER = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, RailwayLink.MOD_ID);

    public static final RegistryObject<CreativeModeTab> MAIN = REGISTER.register("main", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.railwaylink.main"))
            .icon(() -> Content.RAILWAY_ADMIN_ITEM.get().getDefaultInstance())
            .displayItems((params, out) -> {
                out.accept(Content.RAILWAY_ADMIN_ITEM.get());
                out.accept(Content.RAILWAY_WORKSTATION_ITEM.get());
                out.accept(Content.STATION_BOARD_ITEM.get());
                out.accept(Content.CONSOLE_ITEM.get());
            }).build());

    private RailwayTabs() {}
}
