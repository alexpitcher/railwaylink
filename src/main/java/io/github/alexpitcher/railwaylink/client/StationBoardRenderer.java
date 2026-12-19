package io.github.alexpitcher.railwaylink.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.alexpitcher.railwaylink.block.StationBoardBlockEntity;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;

/** Draws the board's lines on both faces of its panel. Client-only; not exercised by the automated tests. */
public final class StationBoardRenderer implements BlockEntityRenderer<StationBoardBlockEntity> {
    private final Font font;

    public StationBoardRenderer(BlockEntityRendererProvider.Context context) { font = context.getFont(); }

    @Override
    public int getViewDistance() { return 32; }

    @Override
    public void render(StationBoardBlockEntity board, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (board.stationId() < 0) return;
        Direction facing = board.getBlockState().getValue(HorizontalDirectionalBlock.FACING);
        for (int side = 0; side < 2; side++) {
            pose.pushPose();
            pose.translate(0.5, 0.5, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot() + (side == 1 ? 180 : 0)));
            pose.translate(0, 0, -0.1255); // just proud of the panel's north face
            float s = 0.0095f;
            pose.scale(s, -s, s);
            int y = -60;
            font.drawInBatch(board.stationName().isEmpty() ? "Station" : board.stationName(), -58, y, 0xFFD34D, false, pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0, 0xF000F0);
            y += 12;
            if (board.lines().isEmpty()) font.drawInBatch("No services", -58, y, 0xAAAAAA, false, pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0, 0xF000F0);
            for (String line : board.lines()) {
                font.drawInBatch(line, -58, y, 0xFFFFFF, false, pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0, 0xF000F0);
                y += 10;
            }
            pose.popPose();
        }
    }
}
