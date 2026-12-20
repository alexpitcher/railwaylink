package io.github.alexpitcher.railwaylink.mtr;

/**
 * Everything RailwayLink keeps in static fields because MTR's hooks have nowhere else to look it up. One JVM can host several servers in
 * turn (a singleplayer client opening a second world, a GameTest run), so all of it is wiped when a server starts and when it stops;
 * only what the new server loads from its own world is then put back.
 */
public final class RuntimeState {
    private RuntimeState() {}

    public static void reset() {
        BorderAdvisories.reset();
        PlatformChanges.reset();
        BorderEnforcement.reset();
        Cancellations.book().reset();
        Holds.book().reset();
        IntentPins.reset();
        Events.log().clear();
        AgreementNotices.reset();
        NativeEditHooks.reset();
        MapFeed.clear();
        StationAnnouncer.reset();
    }
}
