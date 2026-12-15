package tw.cinema.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tw.cinema.domain.CinemaRuleException;
import tw.cinema.domain.CinemaTime;
import tw.cinema.domain.Ticket;
import java.util.List;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ShowtimeServiceTest {
    private final LocalDate day = LocalDate.of(2026, 12, 8);
    private final MemoryStore store = new MemoryStore();
    private final Clock clock = Clock.fixed(CinemaTime.instant(day.atTime(8, 0)), CinemaTime.ZONE);
    private final ShowtimeService service = new ShowtimeService(store, clock);

    @BeforeEach
    void existingScreening() {
        service.schedule("M1", "H1", day.atTime(10, 0));
    }

    @ParameterizedTest
    @CsvSource({"09:59", "10:00", "10:01", "11:49"})
    void refusesEveryOverlappingStartInSameRoom(String time) {
        var start = LocalDateTime.parse(day + "T" + time);
        assertThrows(CinemaRuleException.class, () -> service.schedule("M2", "H1", start));
        assertEquals(1, service.search(day, Optional.empty(), false).size());
    }

    @Test
    void allowsBackToBackShowtimes() {
        service.schedule("M2", "H1", day.atTime(11, 50));
        assertEquals(2, service.search(day, Optional.empty(), true).size());
    }

    @Test
    void allowsDifferentRoomToStartSimultaneously() {
        service.schedule("M2", "H2", day.atTime(10, 0));
        assertEquals(2, service.search(day, Optional.empty(), true).size());
    }

    @Test
    void allowsEarlierShowtimeThatEndsAtExistingStart() {
        var show = service.schedule("M3", "H1", day.atTime(8, 25));
        assertEquals(CinemaTime.instant(day.atTime(10, 0)), show.end());
    }

    @ParameterizedTest
    @CsvSource({"M99,H1", "M1,H9"})
    void rejectsUnknownCatalogEntries(String movie, String room) {
        assertThrows(CinemaRuleException.class, () -> service.schedule(movie, room, day.atTime(15, 0)));
    }

    @ParameterizedTest
    @CsvSource({"07:59", "08:00", "08:01:01", "08:01:00.001"})
    void rejectsInvalidStartTime(String time) {
        assertThrows(CinemaRuleException.class,
                () -> service.schedule("M2", "H1", LocalDateTime.parse(day + "T" + time)));
    }

    @Test
    void includesLocalMidnightOnlyOnItsOwnDate() {
        var midnight = service.schedule("M2", "H2", day.plusDays(1).atStartOfDay());
        assertEquals(1, service.search(day, Optional.empty(), false).size());
        assertEquals(midnight, service.search(day.plusDays(1), Optional.empty(), false).get(0).showtime());
    }

    @Test
    void detectsOverlapAcrossMidnight() {
        service.schedule("M2", "H2", day.atTime(23, 45));
        assertThrows(CinemaRuleException.class,
                () -> service.schedule("M1", "H2", day.plusDays(1).atTime(0, 15)));
    }

    @Test
    void filtersByExactMovie() {
        service.schedule("M2", "H2", day.atTime(9, 30));
        assertEquals("M2", service.search(day, Optional.of("M2"), false).get(0).showtime().movieId());
        assertTrue(service.search(day, Optional.of("M3"), false).isEmpty());
    }

    @Test
    void startedShowIsClosedAndCanBeFilteredOut() {
        var atOpening = Clock.fixed(CinemaTime.instant(day.atTime(10, 0)), CinemaTime.ZONE);
        var later = new ShowtimeService(store, atOpening);
        assertFalse(later.search(day, Optional.empty(), false).get(0).open());
        assertTrue(later.search(day, Optional.empty(), true).isEmpty());
    }

    @Test
    void availabilityRejectsUnknownShowtime() {
        assertThrows(CinemaRuleException.class, () -> service.availability(UUID.randomUUID()));
    }

    @Test
    void editKeepsIdentityAndUpdatesRunningTimeAndDate() {
        var old = service.search(day, Optional.empty(), false).get(0).showtime();
        var tomorrow = day.plusDays(1);
        var edited = service.reschedule(old.id(), "M2", "H2", tomorrow.atTime(10, 0));
        assertEquals(old.id(), edited.id());
        assertEquals(CinemaTime.instant(tomorrow.atTime(12, 5)), edited.end());
        assertTrue(service.search(day, Optional.empty(), false).isEmpty());
        assertEquals(edited, service.search(tomorrow, Optional.empty(), false).get(0).showtime());
    }

    @Test
    void rescheduleIgnoresItsOwnCurrentTimeslot() {
        var old = service.search(day, Optional.empty(), false).get(0).showtime();
        assertEquals(old, service.reschedule(old.id(), old.movieId(), old.roomId(), day.atTime(10, 0)));
    }

    @Test
    void rescheduleConflictLeavesBothShowtimesUntouched() {
        var old = service.search(day, Optional.empty(), false).get(0).showtime();
        var neighbor = service.schedule("M2", "H1", day.atTime(11, 50));
        assertThrows(CinemaRuleException.class, () -> service.reschedule(old.id(), "M1", "H1", day.atTime(10, 1)));
        assertEquals(old, service.availability(old.id()).showtime());
        assertEquals(neighbor, service.availability(neighbor.id()).showtime());
    }

    @Test
    void withdrawalFreesSlotForNewSchedule() {
        var original = service.search(day, Optional.empty(), false).get(0).showtime();
        service.remove(original.id());
        assertThrows(CinemaRuleException.class, () -> service.availability(original.id()));
        assertNotEquals(original.id(), service.schedule("M1", "H1", day.atTime(10, 0)).id());
    }

    @Test
    void bookedAndCancelledOrdersBothProtectOriginalShowtime() {
        var old = service.search(day, Optional.empty(), false).get(0).showtime();
        var booking = new BookingService(store, clock);
        var order = booking.book(old.id(), List.of(new Ticket.Selection("A1", Ticket.Type.ADULT)));
        assertThrows(CinemaRuleException.class, () -> service.remove(old.id()));
        booking.cancel(order.id());
        assertThrows(CinemaRuleException.class, () -> service.reschedule(old.id(), "M1", "H2", day.atTime(15, 0)));
        assertEquals(old, booking.order(order.id()).showtime());
    }

    @Test
    void startedShowtimeCannotBeWithdrawn() {
        var old = service.search(day, Optional.empty(), false).get(0).showtime();
        var later = new ShowtimeService(store, Clock.fixed(old.start(), CinemaTime.ZONE));
        assertThrows(CinemaRuleException.class, () -> later.remove(old.id()));
    }

    @Test
    void demoScheduleSeedsThreeSessionsAndCanBeRepeated() {
        DemoSchedule.initialize(store, clock);
        DemoSchedule.initialize(store, clock);
        assertEquals(3, service.search(day.plusDays(1), Optional.empty(), true).size());
    }

    @Test
    void midnightIsBasedOnCinemaTimeWhenSeeding() {
        service.schedule("M2", "H1", day.atTime(23, 45));
        DemoSchedule.initialize(store, clock);
        assertEquals(3, service.search(day.plusDays(1), Optional.empty(), true).size());
    }

    @Test
    void winterProgramRunsEveryDayThroughDecember31WithoutRoomConflicts() {
        var first = LocalDate.of(2026, 12, 15);
        var winter = Clock.fixed(CinemaTime.instant(first.atStartOfDay()), CinemaTime.ZONE);
        DemoSchedule.initialize(store, winter);
        for (int i = 0; i < 17; i++) {
            var date = first.plusDays(i);
            var shows = service.search(date, Optional.empty(), true);
            assertEquals(9, shows.size(), date.toString());
            assertEquals(9, shows.stream().map(s -> s.showtime().movieId()).distinct().count());
            for (var current : shows) {
                var show = current.showtime();
                assertEquals(1, shows.stream().filter(s -> show.overlaps(s.showtime())).count());
                assertEquals(date, CinemaTime.local(show.end()).toLocalDate());
            }
        }
        assertTrue(service.search(first.plusDays(17), Optional.empty(), false).isEmpty());
        var firstSlot = service.search(first, Optional.of("M4"), true).get(0).showtime();
        var nextSlot = service.search(first.plusDays(1), Optional.of("M4"), true).get(0).showtime();
        assertNotEquals(CinemaTime.local(firstSlot.start()).toLocalTime(),
                CinemaTime.local(nextSlot.start()).toLocalTime());
    }

    @Test
    void newYearsEveSkipsStartedShowsAndDoesNotSeedJanuary() {
        var last = LocalDate.of(2026, 12, 31);
        var evening = Clock.fixed(CinemaTime.instant(last.atTime(19, 0)), CinemaTime.ZONE);
        DemoSchedule.initialize(store, evening);
        var shows = service.search(last, Optional.empty(), false);
        assertEquals(1, shows.size());
        assertEquals(last.atTime(21, 20), CinemaTime.local(shows.get(0).showtime().start()));
        assertTrue(service.search(last.plusDays(1), Optional.empty(), false).isEmpty());
    }

    @Test
    void outsideWinterProgramKeepsRegularDemoAndRespectsExistingSchedules() {
        var january = LocalDate.of(2027, 1, 1);
        var nextYear = Clock.fixed(CinemaTime.instant(january.atStartOfDay()), CinemaTime.ZONE);
        DemoSchedule.initialize(store, nextYear);
        assertEquals(3, service.search(january.plusDays(1), Optional.empty(), true).size());
        assertTrue(service.search(january.plusDays(2), Optional.empty(), true).isEmpty());
    }
}
