// Adapted from BorderLink client.AnimationClock at 0ade85ad.
package io.github.alexpitcher.railwaylink.client;

/**
 * Client-only clock for block entity animations: counts client ticks and stands still while the game is paused.
 *
 * <p>Deliberately not {@code Level.getGameTime()}. An old world's game time is in the billions, and a {@code float} holding it
 * only changes every few hundred ticks: flags stood still and gate leaves jumped from closed to open (#59). The server also
 * overwrites the client's copy every second, so below 20 TPS it steps backwards.
 */
public final class AnimationClock {

    private static long ticks;

    private AnimationClock() {}

    /** One client tick has passed. */
    public static void tick(boolean paused) {
        if (!paused) ticks++;
    }

    /** Now, in ticks including the partial tick. Only meaningful compared with other readings of this clock. */
    public static float now(float partialTick) {
        return ticks + partialTick;
    }
}
