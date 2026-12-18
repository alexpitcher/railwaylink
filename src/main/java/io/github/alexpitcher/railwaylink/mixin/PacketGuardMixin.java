package io.github.alexpitcher.railwaylink.mixin;

import io.github.alexpitcher.railwaylink.mtr.NativeEditHooks;
import org.mtr.mapping.holder.MinecraftServer;
import org.mtr.mapping.holder.ServerPlayerEntity;
import org.mtr.mod.packet.PacketRequestResponseBase;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The server-side door for MTR's native editing: update_data (dashboard saves), delete_data and the depot generate / clear /
 * instant-deploy operations all arrive as subclasses of {@code PacketRequestResponseBase} and enter through the public final
 * {@code runServer(MinecraftServer, ServerPlayerEntity)}. The hook may only cancel the call (nothing is partly applied);
 * it never alters MTR data itself. Internal server-originated sends use a different method, so they are not affected.
 */
@Mixin(value = PacketRequestResponseBase.class, remap = false)
public abstract class PacketGuardMixin {
    @Shadow @Final private String content;

    @Inject(method = "runServer", at = @At("HEAD"), cancellable = true, remap = false)
    private void railwaylink$guard(MinecraftServer server, ServerPlayerEntity player, CallbackInfo ci) {
        if (NativeEditHooks.veto(content, player)) ci.cancel();
    }
}
