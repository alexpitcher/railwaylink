package io.github.alexpitcher.railwaylink.client;

import static io.github.alexpitcher.railwaylink.core.map.MapData.RADIUS;
import static io.github.alexpitcher.railwaylink.core.map.MapData.SIZE;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.block.RailwayAdminBlockEntity;
import io.github.alexpitcher.railwaylink.core.map.MapPainter;
import java.awt.image.BufferedImage;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/**
 * Draws a live, north-up map on the console's deck: the terrain around the block as the client sees it, with the railway
 * overlay the server sent (depots in their operator's colour, route lines, stations) and a marker for the console itself.
 * The deck is square and centred on the block, so the same quad is right for every facing. Client-only; not exercised by
 * the automated tests (see the PR for what was checked by hand).
 */
@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID, value = Dist.CLIENT)
public final class AdminMapRenderer implements BlockEntityRenderer<RailwayAdminBlockEntity> {
    private static final Map<RailwayAdminBlockEntity, Screen> SCREENS = new IdentityHashMap<>();
    private static final int BASE = 0x13222c;
    private static long tick;
    private static Level world;

    public AdminMapRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public int getViewDistance() { return 24; }

    @SubscribeEvent
    public static void cleanup(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        tick++;
        Minecraft mc = Minecraft.getInstance();
        if (world != mc.level) world = mc.level;
        SCREENS.entrySet().removeIf(entry -> {
            var table = entry.getKey();
            Screen screen = entry.getValue();
            if (table.getLevel() == world && !table.isRemoved() && tick - screen.seen < 100) return false;
            mc.getTextureManager().release(screen.id);
            return true;
        });
    }

    @Override
    public void render(RailwayAdminBlockEntity table, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        Level level = table.getLevel();
        if (level == null || level != world) return;
        Screen screen = SCREENS.computeIfAbsent(table, Screen::new);
        screen.seen = tick;
        if (screen.data != table.map() || tick >= screen.next) {
            screen.refresh((ClientLevel) level, table.getBlockPos(), table.map());
            screen.next = tick + 40 + (table.getBlockPos().hashCode() & 7);
        }
        VertexConsumer buffer = buffers.getBuffer(RenderType.text(screen.id));
        Matrix4f m = pose.last().pose();
        float lo = 3.375f, hi = 12.625f;
        vertex(buffer, m, lo, lo, 0, 0);
        vertex(buffer, m, lo, hi, 0, 1);
        vertex(buffer, m, hi, hi, 1, 1);
        vertex(buffer, m, hi, lo, 1, 0);
    }

    private static void vertex(VertexConsumer buffer, Matrix4f matrix, float x, float z, float u, float v) {
        buffer.vertex(matrix, x / 16, 9.65f / 16, z / 16).color(255, 255, 255, 255).uv(u, v).uv2(LightTexture.FULL_BRIGHT).endVertex();
    }

    private static final class Screen {
        final DynamicTexture texture = new DynamicTexture(new NativeImage(SIZE, SIZE, true));
        final ResourceLocation id = Minecraft.getInstance().getTextureManager().register("railwaylink_admin_map", texture);
        final BufferedImage pixels = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
        final int[] heights = new int[SIZE * SIZE];
        long seen, next;
        int[] data;

        Screen(RailwayAdminBlockEntity table) {}

        void refresh(ClientLevel level, BlockPos at, int[] overlayData) {
            data = overlayData;
            int x0 = at.getX() - RADIUS, z0 = at.getZ() - RADIUS;
            var cursor = new BlockPos.MutableBlockPos();
            for (int row = 0; row < SIZE; row++) {
                int z = z0 + row * 2 + 1;
                for (int col = 0; col < SIZE; col++) {
                    int x = x0 + col * 2 + 1;
                    var chunk = level.getChunkSource().getChunk(x >> 4, z >> 4, ChunkStatus.FULL, false);
                    int rgb = BASE, h = Integer.MIN_VALUE;
                    if (chunk != null) {
                        h = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
                        cursor.set(x, Math.max(level.getMinBuildHeight(), h - 1), z);
                        var colour = chunk.getBlockState(cursor).getMapColor(level, cursor);
                        if (colour != MapColor.NONE) rgb = colour.col;
                    }
                    heights[row * SIZE + col] = h;
                    pixels.setRGB(col, row, rgb);
                }
            }
            // Relief: shade each pixel by the slope towards the north, as vanilla maps do.
            for (int row = 1; row < SIZE; row++) for (int col = 0; col < SIZE; col++) {
                int h = heights[row * SIZE + col], hn = heights[(row - 1) * SIZE + col];
                if (h == Integer.MIN_VALUE || hn == Integer.MIN_VALUE || h == hn) continue;
                double f = h > hn ? 1.12 : 0.84;
                int rgb = pixels.getRGB(col, row);
                int r = Math.min(255, (int) (((rgb >> 16) & 255) * f)), g = Math.min(255, (int) (((rgb >> 8) & 255) * f)), b = Math.min(255, (int) ((rgb & 255) * f));
                pixels.setRGB(col, row, r << 16 | g << 8 | b);
            }
            MapPainter.paint(pixels, at.getX(), at.getZ(), overlayData);
            NativeImage image = texture.getPixels();
            if (image == null) return;
            boolean changed = false;
            for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) {
                int rgb = pixels.getRGB(x, y);
                int abgr = 0xff000000 | (rgb & 255) << 16 | (rgb & 0xff00) | (rgb >> 16 & 255);
                if (image.getPixelRGBA(x, y) == abgr) continue;
                image.setPixelRGBA(x, y, abgr);
                changed = true;
            }
            if (changed) texture.upload();
        }
    }
}
