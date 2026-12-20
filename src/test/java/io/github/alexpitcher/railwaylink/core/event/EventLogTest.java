package io.github.alexpitcher.railwaylink.core.event;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class EventLogTest {
    private static ServiceEvent ev(int i) {
        return ServiceEvent.of(ServiceEvent.Type.DEPARTURE_HELD, ServiceEvent.Status.CONFIRMED, "minecraft/overworld", "depot:ab", 7, i, "sncf", null, "d" + i);
    }

    @Test void sequencesAreOrderedAndStamped() {
        var log = new EventLog();
        var a = log.publish(ev(1), 100);
        var b = log.publish(ev(2), 200);
        assertEquals(1, a.sequence());
        assertEquals(2, b.sequence());
        assertEquals(200, b.timeMillis());
        assertEquals(2, log.lastSequence());
        assertEquals(java.util.List.of(a, b), log.recent(10));
        assertEquals(java.util.List.of(b), log.recent(1));
    }

    @Test void drainDeliversEachEventOnceInOrder() {
        var log = new EventLog();
        log.publish(ev(1), 1);
        log.publish(ev(2), 2);
        assertEquals(2, log.drain().size());
        assertTrue(log.drain().isEmpty());
        log.publish(ev(3), 3);
        assertEquals(3, log.drain().get(0).sequence());
        assertEquals(3, log.recent(10).size(), "draining does not erase history");
    }

    @Test void journalIsBounded() {
        var log = new EventLog();
        for (int i = 0; i < EventLog.CAPACITY + 50; i++) log.publish(ev(i), i);
        assertEquals(EventLog.CAPACITY, log.recent(10_000).size());
        assertEquals(EventLog.CAPACITY + 50, log.recent(1).get(0).sequence());
        assertEquals(EventLog.CAPACITY, log.drain().size());
    }

    @Test void jsonIsAVersionedStableShape() {
        var json = JsonParser.parseString(new EventLog().publish(ev(5), 42).toJson()).getAsJsonObject();
        assertEquals(1, json.get("schema").getAsInt());
        assertEquals("DEPARTURE_HELD", json.get("type").getAsString());
        assertEquals("CONFIRMED", json.get("status").getAsString());
        assertEquals("depot:ab", json.get("subject").getAsString());
        assertEquals(7, json.get("sidingId").getAsLong());
        assertEquals(5, json.get("departureIndex").getAsInt());
        assertEquals("sncf", json.get("operator").getAsString());
        assertFalse(json.has("actor"), "absent values are omitted");
    }

    @Test void aMeasuredDelayIsCarriedInJsonAndAbsentWhenUnknown() {
        var late = ServiceEvent.late(ServiceEvent.Type.DEPARTURE_RELEASED, ServiceEvent.Status.CONFIRMED, "d", "depot:1", 7, 2, null, null, "vehicle started late", 125_000);
        var json = JsonParser.parseString(new EventLog().publish(late, 1).toJson()).getAsJsonObject();
        assertEquals(125_000, json.get("delayMillis").getAsLong());
        assertEquals(1, json.get("schema").getAsInt(), "an additive field does not change the schema");
        assertFalse(JsonParser.parseString(new EventLog().publish(ev(1), 1).toJson()).getAsJsonObject().has("delayMillis"), "no delay is invented for events that have none");
    }

    @Test void negativeSidingIdsAreKeptInJson() {
        var e = ServiceEvent.of(ServiceEvent.Type.DEPARTURE_HELD, ServiceEvent.Status.CONFIRMED, "d", "depot:1", -1234567890123L, 3, null, null, null);
        assertTrue(e.toJson().contains("\"sidingId\":-1234567890123"), e.toJson());
        assertFalse(ServiceEvent.of(ServiceEvent.Type.DEPOT_CLEARED, ServiceEvent.Status.CONFIRMED, "d", "depot:1", -1, -1, null, null, null).toJson().contains("sidingId"));
    }
}
