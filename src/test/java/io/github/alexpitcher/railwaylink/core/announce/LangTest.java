package io.github.alexpitcher.railwaylink.core.announce;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.board.Board.Arrival;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;

class LangTest {
    @Test void everyLanguageSaysTheSameFactsAndNamesTheStation() {
        for (Lang l : Lang.values()) {
            for (String s : List.of(l.held("Alpha"), l.released("Alpha", ""), l.cancelled("Alpha"), l.blocked("Alpha"))) assertTrue(s.contains("Alpha"), l + ": " + s);
            assertTrue(l.arriving("Red", "Beta", "2").contains("Beta") && l.arriving("Red", "Beta", "2").contains("2") && l.arriving("Red", "Beta", "2").contains("Red"), l.toString());
            assertFalse(l.arriving("", "", "").contains("null"), "missing parts are left out, never printed: " + l);
            assertTrue(l.minutesLate(3).contains("3"), l.toString());
            assertFalse(l.underAMinute().isBlank());
            assertFalse(l.terminatesHere().isBlank());
        }
    }

    @Test void aPlatformChangeNamesTheStationBothPlatformsAndLeavesOutAMissingRoute() {
        for (Lang l : Lang.values()) {
            String s = l.platformChanged("Red", "Alpha", "1", "2");
            assertTrue(s.contains("Alpha") && s.contains("Red") && s.contains("1") && s.contains("2"), l + ": " + s);
            assertFalse(l.platformChanged("", "Alpha", "1", "2").contains("null"), l.toString());
        }
        assertEquals("Platform change: the Red service now calls at platform 2 at Alpha, instead of platform 1.", Lang.EN.platformChanged("Red", "Alpha", "1", "2"));
    }

    @Test void englishIsExactlyTheWordingStationsAlwaysHad() {
        assertEquals("Attention please. A service calling at Alpha has been cancelled. We apologise for the inconvenience.", Lang.EN.cancelled("Alpha"));
        assertEquals(", about 1 minute late", Lang.EN.minutesLate(1));
        assertEquals("The Red service to Beta is arriving at platform 2.", Lang.EN.arriving("Red", "Beta", "2"));
    }

    @Test void anUnsetOrUnknownLanguageIsEnglishAndNextCyclesThroughAll() {
        assertEquals(Lang.EN, Lang.of(null));
        assertEquals(Lang.EN, Lang.of("klingon"));
        assertEquals(Lang.FR, Lang.of("FR"));
        Lang l = Lang.EN; var seen = new HashSet<Lang>();
        for (int i = 0; i < Lang.values().length; i++) { seen.add(l); l = l.next(); }
        assertEquals(Lang.values().length, seen.size());
        assertEquals(Lang.EN, l);
    }

    @Test void aCountrysLanguageListPicksTheFirstOneSupportedAndNeverGuesses() {
        assertEquals(Lang.RU, Lang.firstSupported(List.of("ru")));
        assertEquals(Lang.FR, Lang.firstSupported(List.of("xx", "fr", "de")), "the country's own order, skipping unsupported");
        assertNull(Lang.firstSupported(List.of("ja")), "no supported language: the caller falls back to English, not a guess");
        assertNull(Lang.firstSupported(List.of()));
        assertNull(Lang.firstSupported(null));
        assertEquals(Lang.EN, Lang.firstSupported(List.of("EN")), "codes compare ignoring case");
    }

    @Test void arrivalCallsAreWordedInTheStationsLanguage() {
        var a = new Arrival("", "Red", "Beta", "2", 20, true, false, 10, 1, 1, 1);
        assertEquals(List.of("Der Zug Red nach Beta fährt ein auf Gleis 2."), ArrivalAnnouncements.due(List.of(a), new HashSet<>(), Lang.DE));
        var t = new Arrival("", "Red", "Beta", "2", 20, true, true, 10, 2, 1, 1);
        assertEquals(List.of("Le train Red arrive voie 2. Ce train termine son parcours ici."), ArrivalAnnouncements.due(List.of(t), new HashSet<>(), Lang.FR));
    }
}
