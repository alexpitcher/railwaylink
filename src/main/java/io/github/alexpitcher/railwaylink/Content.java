package io.github.alexpitcher.railwaylink;

import io.github.alexpitcher.railwaylink.block.RailwayAdminBlock;
import io.github.alexpitcher.railwaylink.block.RailwayAdminBlockEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** Blocks, items and block entities. */
public final class Content {
    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, RailwayLink.MOD_ID);
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, RailwayLink.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, RailwayLink.MOD_ID);

    public static final RegistryObject<Block> RAILWAY_ADMIN = BLOCKS.register("railway_admin", () -> new RailwayAdminBlock(
            BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.0f, 6.0f).requiresCorrectToolForDrops()
                    .sound(SoundType.METAL).noOcclusion()));
    public static final RegistryObject<Item> RAILWAY_ADMIN_ITEM = ITEMS.register("railway_admin",
            () -> new BlockItem(RAILWAY_ADMIN.get(), new Item.Properties()));
    public static final RegistryObject<BlockEntityType<RailwayAdminBlockEntity>> RAILWAY_ADMIN_ENTITY = BLOCK_ENTITIES.register("railway_admin",
            () -> BlockEntityType.Builder.of(RailwayAdminBlockEntity::new, RAILWAY_ADMIN.get()).build(null));

    public static final RegistryObject<Block> RAILWAY_WORKSTATION = BLOCKS.register("railway_workstation", () -> new io.github.alexpitcher.railwaylink.block.WorkstationBlock(
            BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.0f, 6.0f).requiresCorrectToolForDrops().sound(SoundType.METAL).noOcclusion()));
    public static final RegistryObject<Item> RAILWAY_WORKSTATION_ITEM = ITEMS.register("railway_workstation", () -> new BlockItem(RAILWAY_WORKSTATION.get(), new Item.Properties()));
    public static final RegistryObject<BlockEntityType<io.github.alexpitcher.railwaylink.block.WorkstationBlockEntity>> WORKSTATION_ENTITY = BLOCK_ENTITIES.register("railway_workstation",
            () -> BlockEntityType.Builder.of(io.github.alexpitcher.railwaylink.block.WorkstationBlockEntity::new, RAILWAY_WORKSTATION.get()).build(null));

    public static final RegistryObject<Block> STATION_BOARD = BLOCKS.register("station_board", () -> new io.github.alexpitcher.railwaylink.block.StationBoardBlock(
            BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLACK).strength(2.0f, 4.0f).sound(SoundType.METAL).noOcclusion()));
    public static final RegistryObject<Item> STATION_BOARD_ITEM = ITEMS.register("station_board", () -> new BlockItem(STATION_BOARD.get(), new Item.Properties()));
    public static final RegistryObject<BlockEntityType<io.github.alexpitcher.railwaylink.block.StationBoardBlockEntity>> STATION_BOARD_ENTITY = BLOCK_ENTITIES.register("station_board",
            () -> BlockEntityType.Builder.of(io.github.alexpitcher.railwaylink.block.StationBoardBlockEntity::new, STATION_BOARD.get()).build(null));

    public static final RegistryObject<Block> CONSOLE = BLOCKS.register("railway_console", () -> new io.github.alexpitcher.railwaylink.block.ConsoleBlock(
            BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.0f, 6.0f).requiresCorrectToolForDrops().sound(SoundType.METAL).noOcclusion()
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final RegistryObject<Item> CONSOLE_ITEM = ITEMS.register("railway_console", () -> new BlockItem(CONSOLE.get(), new Item.Properties()));
    public static final RegistryObject<BlockEntityType<io.github.alexpitcher.railwaylink.block.ConsoleDesk>> CONSOLE_ENTITY = BLOCK_ENTITIES.register("railway_console",
            () -> BlockEntityType.Builder.of(io.github.alexpitcher.railwaylink.block.ConsoleDesk::new, CONSOLE.get()).build(null));
    private static final DeferredRegister<net.minecraft.world.entity.EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, RailwayLink.MOD_ID);
    /** The invisible, transient seat a console occupant rides; never saved or spawned by the world. */
    public static final RegistryObject<net.minecraft.world.entity.EntityType<io.github.alexpitcher.railwaylink.console.ConsoleSeat>> SEAT = ENTITIES.register("console_seat",
            () -> net.minecraft.world.entity.EntityType.Builder.of(io.github.alexpitcher.railwaylink.console.ConsoleSeat::new, net.minecraft.world.entity.MobCategory.MISC)
                    .sized(.1F, .1F).noSave().noSummon().build(RailwayLink.MOD_ID + ":console_seat"));

    private Content() {}

    static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        ENTITIES.register(bus);
    }
}
