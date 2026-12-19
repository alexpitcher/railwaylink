package io.github.alexpitcher.railwaylink.core.board;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.board.Board.Arrival;
import java.util.List;
import org.junit.jupiter.api.Test;

class BoardTest {
    static Arrival a(String num, String dest, String plat, long s, boolean rt, boolean term) { return new Arrival(num, "Route " + num, dest, plat, s, rt, term); }

    @Test void soonestFirstWithDueAndMinutesAndScheduledMarker() {
        var lines = Board.lines(List.of(a("7", "Harbour", "2", 400, true, false), a("3", "Central", "1", 10, true, false), a("9", "Airport", "1", 95, false, false)));
        assertEquals(List.of("3 Central P1 Due", "9 Airport P1 ~2 min", "7 Harbour P2 7 min"), lines);
    }

    @Test void pastCallsDroppedLimitAndTerminating() {
        var many = new java.util.ArrayList<Arrival>();
        for (int i = 0; i < 10; i++) many.add(a("" + i, "D", "1", 60L * (i + 1), true, false));
        many.add(a("X", "Gone", "1", -300, true, false));
        assertEquals(Board.LINES, Board.lines(many).size());
        assertTrue(Board.lines(many).stream().noneMatch(l -> l.contains("Gone")));
        assertEquals(List.of("4 terminates P1 1 min"), Board.lines(List.of(a("4", "Far", "1", 60, true, true))));
    }

    @Test void longNamesAreClippedAndRouteNameUsedWithoutNumber() {
        var l = Board.lines(List.of(new Arrival("", "Overnight", "A Very Long Destination Name", "12A", 5, true, false))).get(0);
        assertEquals("Overni A Very Long  P12A Due", l);
        assertEquals(List.of("a", "b"), Board.decode(Board.encode(List.of("a", "b"))));
        assertTrue(Board.decode("").isEmpty());
    }

    @Test void aDisruptionNoticeComesFirstAndStillFitsTheBoard() {
        var many = new java.util.ArrayList<Arrival>();
        for (int i = 0; i < 10; i++) many.add(a("" + i, "D", "1", 60L * (i + 1), true, false));
        var lines = Board.lines(many, "! Trains held");
        assertEquals("! Trains held", lines.get(0));
        assertEquals(Board.LINES, lines.size());
        assertEquals(Board.lines(many).subList(0, Board.LINES - 1), lines.subList(1, Board.LINES), "the real predictions are not altered, only one fewer fits");
        assertEquals(List.of("! Trains held"), Board.lines(List.of(), "! Trains held"), "even with no predictions at all the board is not blank");
        assertEquals(Board.lines(many), Board.lines(many, null));
    }
}
