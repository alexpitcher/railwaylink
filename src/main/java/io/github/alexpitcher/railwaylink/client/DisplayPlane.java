package io.github.alexpitcher.railwaylink.client;

// Adapted from BorderLink render.DisplayPlane at 0ade85ad (flat-colour drawing on a display plane, flags dropped).

import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.alexpitcher.railwaylink.RailwayLink;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix4f;

/** Flat-colour drawing on an equipment display plane (units are font pixels). */
final class DisplayPlane {
    private DisplayPlane() {}

    /** The bundled signage typeface (assets/railwaylink/font/signage.json, Barlow SemiBold, SIL OFL; see docs/third-party). */
    static final ResourceLocation SIGNAGE = new ResourceLocation(RailwayLink.MOD_ID, "signage");
    static final ResourceLocation PIXEL = new ResourceLocation(RailwayLink.MOD_ID, "textures/screen/pixel.png");

    static Component signage(String text) { return Component.literal(text).withStyle(Style.EMPTY.withFont(SIGNAGE)); }

    static FormattedCharSequence seq(String text) { return signage(text).getVisualOrderText(); }

    /** The longest prefix of {@code text} that is at most {@code width} font units wide in the signage typeface. */
    static FormattedCharSequence fit(Font font, String text, int width) {
        return net.minecraft.locale.Language.getInstance().getVisualOrder(font.substrByWidth(signage(text), Math.max(1, width)));
    }

    static void rect(VertexConsumer vc, Matrix4f m, float x0, float y0, float x1, float y1, float z, int argb, int light) {
        int a = argb >>> 24, r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        vc.vertex(m, x0, y0, z).color(r, g, b, a).uv(0, 0).uv2(light).endVertex();
        vc.vertex(m, x0, y1, z).color(r, g, b, a).uv(0, 1).uv2(light).endVertex();
        vc.vertex(m, x1, y1, z).color(r, g, b, a).uv(1, 1).uv2(light).endVertex();
        vc.vertex(m, x1, y0, z).color(r, g, b, a).uv(1, 0).uv2(light).endVertex();
    }
}
