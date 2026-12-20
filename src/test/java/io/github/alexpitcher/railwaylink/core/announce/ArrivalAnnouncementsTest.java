package io.github.alexpitcher.railwaylink.core.announce;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.board.Board.Arrival;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;

class ArrivalAnnouncementsTest {
    static Arrival call(String route, String dest, String platform, long arrivesIn, boolean terminating, long routeId, long platformId, long index) {
        return new Arrival("", route, dest, platform, arrivesIn + 15, true, terminating, arrivesIn, routeId, platformId, index);
    }

    @Test void aCallIsAnnouncedOnceWhenItIsAboutToArrive() {
        var seen = new HashSet<String>();
        var far = call("Alpha to Beta", "Beta Terminal", "1", 90, false, 1, 10, 3);
        assertEquals(List.of(), ArrivalAnnouncements.due(List.of(far), seen), "not yet");
        var near = call("Alpha to Beta", "Beta Terminal", "1", 12, false, 1, 10, 3);
        assertEquals(List.of("The Alpha to Beta service to Beta Terminal is arriving at platform 1."), ArrivalAnnouncements.due(List.of(near), seen));
        assertEquals(List.of(), ArrivalAnnouncements.due(List.of(call("Alpha to Beta", "Beta Terminal", "1", 5, false, 1, 10, 3)), seen), "the same call is not repeated");
    }

    @Test void aCallThatHasLeftThePredictionsCanBeAnnouncedAgainNextCycle() {
        var seen = new HashSet<String>();
        var a = call("R", "D", "2", 10, false, 1, 10, 3);
        assertEquals(1, ArrivalAnnouncements.due(List.of(a), seen).size());
        assertEquals(0, ArrivalAnnouncements.due(List.of(), seen).size());
        assertTrue(seen.isEmpty(), "keys of calls MTR no longer predicts are dropped");
        assertEquals(1, ArrivalAnnouncements.due(List.of(a), seen).size(), "the next cycle's call is a new announcement");
    }

    @Test void callsAlreadyPastAreNeverAnnouncedAndTerminatingOnesSaySo() {
        var seen = new HashSet<String>();
        assertEquals(List.of(), ArrivalAnnouncements.due(List.of(call("R", "D", "1", -5, false, 1, 1, 1)), seen));
        var out = ArrivalAnnouncements.due(List.of(call("R", "D", "1", 8, true, 2, 2, 2)), seen);
        assertEquals(List.of("The R service is arriving at platform 1. This train terminates here."), out);
    }

    @Test void missingPartsAreLeftOutNotInvented() {
        var out = ArrivalAnnouncements.due(List.of(call("", "", "", 4, false, 9, 9, 9)), new HashSet<>());
        assertEquals(List.of("The service is arriving."), out);
    }

    @Test void severalDueCallsComeSoonestFirst() {
        var out = ArrivalAnnouncements.due(List.of(call("B", "Y", "2", 18, false, 2, 2, 2), call("A", "X", "1", 6, false, 1, 1, 1)), new HashSet<>());
        assertEquals(2, out.size());
        assertTrue(out.get(0).contains("A service to X"), out.toString());
    }
}
