package io.github.alexpitcher.railwaylink.core.border;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.announce.Lang;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BorderAdvisoryTest {
    static BorderAdvisory a(String cp, BorderAdvisory.Kind k) { return new BorderAdvisory(cp + ":" + k.name(), k, cp, "minecraft:overworld", 0, 0, "Freedonia", "Sylvania"); }
    static Map<String, BorderAdvisory> map(BorderAdvisory... as) { var m = new LinkedHashMap<String, BorderAdvisory>(); for (var x : as) m.put(x.id(), x); return m; }

    @Test void aNewAdvisoryStartsAndAnEndedOneReopens() {
        var closed = a("cp1", BorderAdvisory.Kind.CLOSED);
        var d = BorderAdvisory.diff(map(), List.of(closed));
        assertEquals(List.of(closed), d.started());
        assertTrue(d.reopened().isEmpty());
        assertTrue(BorderAdvisory.diff(map(closed), List.of(closed)).started().isEmpty(), "unchanged: nothing to say again");
        var d2 = BorderAdvisory.diff(map(closed), List.of());
        assertEquals(List.of(closed), d2.reopened());
    }

    @Test void closedBecomingMaintenanceIsNotAReopening() {
        var closed = a("cp1", BorderAdvisory.Kind.CLOSED);
        var works = a("cp1", BorderAdvisory.Kind.MAINTENANCE);
        var d = BorderAdvisory.diff(map(closed), List.of(works));
        assertEquals(List.of(works), d.started());
        assertTrue(d.reopened().isEmpty(), "the crossing did not reopen");
    }

    @Test void wordingNamesBothCountriesInEveryLanguageAndBoardLinesFit() {
        for (Lang l : Lang.values()) for (var k : BorderAdvisory.Kind.values()) {
            var adv = a("cp1", k);
            String t = adv.announcement(l);
            assertTrue(t.contains("Freedonia") && t.contains("Sylvania"), l + ": " + t);
            assertTrue(adv.reopenedAnnouncement(l).contains("Sylvania"), l.toString());
        }
        assertTrue(a("c", BorderAdvisory.Kind.CLOSED).boardNotice().length() <= io.github.alexpitcher.railwaylink.core.board.Board.MAX_TEXT);
        assertTrue(a("c", BorderAdvisory.Kind.MAINTENANCE).boardNotice().length() <= io.github.alexpitcher.railwaylink.core.board.Board.MAX_TEXT);
    }
}
