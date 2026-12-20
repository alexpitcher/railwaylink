package io.github.alexpitcher.railwaylink.core.notice;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NoticeBatcherTest {
    final UUID me = UUID.randomUUID(), you = UUID.randomUUID();

    static ServiceEvent withdrawn(int index, String operator) {
        return ServiceEvent.of(ServiceEvent.Type.DEPARTURE_HOLD_WITHDRAWN, ServiceEvent.Status.CONFIRMED, "d", "depot:1", 5, index, operator, null, "");
    }

    /** The whole path a server takes: recipients -> batcher, one event at a time. */
    static List<String> deliver(NoticeBatcher b, OperatorRegistry reg, UUID player, long tick, ServiceEvent e, boolean pub) {
        var items = Notices.recipientItems(reg, e, "Alpha Depot", List.of(player), pub);
        var item = items.get(player);
        List<String> out = new ArrayList<>();
        if (item != null) { String l = b.offer(tick, player, item.group(), e.departureIndex(), item.text(), item.more()); if (l != null) out.add(l); }
        return out;
    }

    @Test void twentyFourWithdrawnHoldsInFiveSecondsBecomeTwoLines() {
        var reg = new OperatorRegistry(); reg.create("c", "gb", "Great Western", 0); reg.setMember("c", "gb", me, Role.DISPATCHER, 0);
        var b = new NoticeBatcher(60);
        List<String> chat = new ArrayList<>();
        for (int i = 0; i < 24; i++) chat.addAll(deliver(b, reg, me, i * 4L, withdrawn(i, "gb"), false));   // 24 events across ~4 s
        assertEquals(1, chat.size(), "only the first goes out as it happens");
        assertEquals("[Great Western] Alpha Depot departure #0 hold withdrawn; it runs on time", chat.get(0));
        b.expire(59);
        assertEquals(0, b.expire(59).size(), "the window has not closed yet");
        var summary = b.expire(60);
        assertEquals(1, summary.size());
        assertEquals(me, summary.get(0).player());
        assertEquals("[Great Western] Alpha Depot: 23 more departures hold withdrawn (running on time)", summary.get(0).text());
        assertEquals(0, b.openWindows());
    }

    @Test void aSingleAlertIsSentUnchangedAndLeavesNoSummary() {
        var reg = new OperatorRegistry(); reg.create("c", "gb", "Great Western", 0); reg.setMember("c", "gb", me, Role.DISPATCHER, 0);
        var b = new NoticeBatcher(60);
        assertEquals(List.of("[Great Western] Alpha Depot departure #3 hold withdrawn; it runs on time"), deliver(b, reg, me, 0, withdrawn(3, "gb"), false));
        assertTrue(b.expire(1000).isEmpty());
    }

    @Test void theSameDepartureAnnouncedTwiceIsCountedOnce() {
        var reg = new OperatorRegistry(); reg.create("c", "gb", "Great Western", 0); reg.setMember("c", "gb", me, Role.DISPATCHER, 0);
        var b = new NoticeBatcher(60);
        deliver(b, reg, me, 0, withdrawn(1, "gb"), false);
        for (int i = 0; i < 10; i++) assertTrue(deliver(b, reg, me, 1 + i, withdrawn(1, "gb"), false).isEmpty());   // a repeated refresh re-reports #1
        assertTrue(b.expire(60).isEmpty(), "nothing new happened, so no summary");
    }

    @Test void differentKindsAndDifferentPeopleAreNotFoldedTogether() {
        var reg = new OperatorRegistry(); reg.create("c", "gb", "Great Western", 0); reg.create("c", "fr", "SNCF", 0);
        reg.setMember("c", "gb", me, Role.DISPATCHER, 0); reg.setMember("c", "fr", you, Role.DISPATCHER, 0);
        var b = new NoticeBatcher(60);
        assertEquals(1, deliver(b, reg, me, 0, withdrawn(1, "gb"), false).size());
        assertEquals(1, deliver(b, reg, you, 0, withdrawn(1, "fr"), false).size(), "another company's staff get their own first line");
        var cancelled = ServiceEvent.of(ServiceEvent.Type.DEPARTURE_CANCELLED, ServiceEvent.Status.CONFIRMED, "d", "depot:1", 5, 2, "gb", null, "");
        assertEquals(1, deliver(b, reg, me, 1, cancelled, false).size(), "a cancellation is a different alert from a withdrawn hold");
        assertEquals(0, deliver(b, reg, me, 2, withdrawn(9, "gb"), false).size());
    }

    @Test void aNewWindowOpensAfterTheOldOneClosesSoALaterAlertIsNotSwallowed() {
        var reg = new OperatorRegistry(); reg.create("c", "gb", "Great Western", 0); reg.setMember("c", "gb", me, Role.DISPATCHER, 0);
        var b = new NoticeBatcher(60);
        deliver(b, reg, me, 0, withdrawn(1, "gb"), false);
        b.expire(60);
        assertEquals(1, deliver(b, reg, me, 61, withdrawn(2, "gb"), false).size());
    }

    @Test void passengersGetTheSameTreatmentInPlainWording() {
        var reg = new OperatorRegistry(); reg.create("c", "gb", "Great Western", 0);
        var b = new NoticeBatcher(60);
        var cancelled = (java.util.function.IntFunction<ServiceEvent>) i -> ServiceEvent.of(ServiceEvent.Type.DEPARTURE_CANCELLED, ServiceEvent.Status.CONFIRMED, "d", "depot:1", 5, i, "gb", null, "");
        assertEquals(List.of("A Alpha Depot service has been cancelled"), deliver(b, reg, me, 0, cancelled.apply(1), true));
        for (int i = 2; i <= 6; i++) assertTrue(deliver(b, reg, me, i, cancelled.apply(i), true).isEmpty());
        assertEquals("5 more Alpha Depot services cancelled", b.expire(60).get(0).text());
    }

    @Test void oneMoreIsNotPluralised() {
        var reg = new OperatorRegistry(); reg.create("c", "gb", "Great Western", 0); reg.setMember("c", "gb", me, Role.DISPATCHER, 0);
        var b = new NoticeBatcher(60);
        deliver(b, reg, me, 0, withdrawn(1, "gb"), false); deliver(b, reg, me, 1, withdrawn(2, "gb"), false);
        assertEquals("[Great Western] Alpha Depot: 1 more departure hold withdrawn (running on time)", b.expire(60).get(0).text());
    }

    @Test void unconfirmedRequestsStillProduceNothing() {
        var reg = new OperatorRegistry(); reg.create("c", "gb", "Great Western", 0); reg.setMember("c", "gb", me, Role.DISPATCHER, 0);
        var requested = ServiceEvent.of(ServiceEvent.Type.DEPARTURE_HOLD_WITHDRAWN, ServiceEvent.Status.REQUESTED, "d", "depot:1", 5, 1, "gb", null, "");
        assertTrue(Notices.recipientItems(reg, requested, "Alpha Depot", List.of(me), true).isEmpty());
    }
}
