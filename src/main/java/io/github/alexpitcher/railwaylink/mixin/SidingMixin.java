package io.github.alexpitcher.railwaylink.mixin;

import io.github.alexpitcher.railwaylink.mtr.SidingHooks;
import org.mtr.core.data.Siding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.Coerce;

/**
 * Two narrow hooks into MTR 4.0.5's {@code Siding}, both on private but ordinary (non-synthetic) methods:
 * <ul>
 *   <li>{@code matchDeparture()}: MTR's own scheduler answer "departure index i is due" (or -1). The hook only ever turns
 *       an index into -1, so the parked vehicle simply stays parked; it never moves, creates or deletes a vehicle.</li>
 *   <li>the three call sites of {@code iterateArrivals(...)} ({@code getArrivals}, the OBA arrivals method and
 *       {@code getDeparturesAtEndOfRoute}), which is where every arrival/departure prediction is produced from the
 *       departure list; the hook filters cancelled departure indices out so boards, PIDS and the web map stop showing them.</li>
 * </ul>
 * {@code remap = false}: MTR is a production jar with Mojang-independent names. If a different MTR build changes either
 * method, this mixin fails at class load, which the GameTest suite detects (it is pinned to MTR 4.0.5).
 */
@Mixin(value = Siding.class, remap = false)
public abstract class SidingMixin {

    @Inject(method = "matchDeparture", at = @At("RETURN"), cancellable = true, remap = false)
    private void railwaylink$suppressCancelled(CallbackInfoReturnable<Integer> cir) {
        int suppressed = SidingHooks.filterDue((Siding) (Object) this, cir.getReturnValue());
        if (suppressed != cir.getReturnValue()) cir.setReturnValue(suppressed);
    }

    @Redirect(method = {"getArrivals", "getOBAArrivalsAndDeparturesElementsWithTripsUsed", "getDeparturesAtEndOfRoute"},
            at = @At(value = "INVOKE", target = "Lorg/mtr/core/data/Siding;iterateArrivals(JJJJLorg/mtr/core/data/Siding$ArrivalConsumer;)V"),
            remap = false)
    private void railwaylink$iterateArrivals(Siding self, long a, long b, long c, long d, @Coerce Object consumer) {
        SidingHooks.iterateArrivals(self, a, b, c, d, consumer);
    }
}
