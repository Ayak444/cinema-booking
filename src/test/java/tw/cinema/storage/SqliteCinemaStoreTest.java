package tw.cinema.storage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.cinema.domain.CinemaRuleException;
import tw.cinema.domain.CinemaTime;
import tw.cinema.domain.Order;
import tw.cinema.domain.Quote;
import tw.cinema.domain.Showtime;
import tw.cinema.domain.Ticket;
import tw.cinema.service.BookingService;
import tw.cinema.service.DemoSchedule;
import tw.cinema.service.ShowtimeService;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class SqliteCinemaStoreTest {
    @TempDir
    Path directory;
    private final LocalDateTime start = LocalDateTime.parse("2026-12-08T11:59");
    private final Clock clock = Clock.fixed(CinemaTime.instant(start.minusHours(2)), CinemaTime.ZONE);
    private Path file;
    private SqliteCinemaStore store;
    private ShowtimeService showtimes;
    private BookingService booking;
    private Showtime show;

    @BeforeEach
    void setup() {
        file = directory.resolve("電影院 #1.db");
        store = new SqliteCinemaStore(file);
        showtimes = new ShowtimeService(store, clock);
        booking = new BookingService(store, clock);
        show = showtimes.schedule("M1", "H1", start);
    }

    @Test
    void reloadRetainsOrderedReceiptAvailabilityAndCancellation() {
        var order = booking.book(show.id(), List.of(adult("A10"), new Ticket.Selection("A2", Ticket.Type.STUDENT)));
        var reopened = new SqliteCinemaStore(file);
        var newBooking = new BookingService(reopened, clock);
        var newShowtimes = new ShowtimeService(reopened, clock);
        assertEquals(order, newBooking.order(order.id()));
        assertEquals(520, newBooking.order(order.id()).quote().total());
        assertEquals(Set.of("A10", "A2"), newShowtimes.availability(show.id()).sold());
        assertEquals(List.of(show), newShowtimes.search(start.toLocalDate(), Optional.empty(), false).stream()
                .map(Showtime.Availability::showtime).toList());

        newBooking.cancel(order.id());
        var reopenedAgain = new SqliteCinemaStore(file);
        assertEquals(Order.Status.CANCELLED, new BookingService(reopenedAgain, clock).order(order.id()).status());
        assertTrue(new ShowtimeService(reopenedAgain, clock).availability(show.id()).sold().isEmpty());
    }

    @Test
    void cancellationDoesNotDeleteTicketHistoryOrReleaseAnotherOrder() {
        var first = booking.book(show.id(), List.of(adult("A3")));
        var second = booking.book(show.id(), List.of(adult("A2")));
        booking.cancel(first.id());
        assertEquals(first.quote(), booking.order(first.id()).quote());
        assertEquals(List.of(second), booking.orders(Optional.of(Order.Status.CONFIRMED)));
        assertEquals(first.id(), booking.orders(Optional.of(Order.Status.CANCELLED)).get(0).id());
        assertEquals(Set.of("A2"), showtimes.availability(show.id()).sold());
        booking.book(show.id(), List.of(adult("A3")));
    }

    @Test
    void databaseConstraintRollsBackPartialReservation() {
        booking.book(show.id(), List.of(adult("A1")));
        var invalid = new Order(UUID.randomUUID(), show, clock.instant(), Order.Status.CONFIRMED,
                new Quote(List.of(new Ticket("A2", Ticket.Type.ADULT, 300, 0),
                        new Ticket("A1", Ticket.Type.ADULT, 300, 0))));
        assertThrows(StorageException.class, () -> store.write(session -> {
            session.addOrder(invalid);
            return null;
        }));
        assertEquals(1, booking.orders(Optional.empty()).size());
        assertEquals(Set.of("A1"), showtimes.availability(show.id()).sold());
        assertThrows(CinemaRuleException.class, () -> booking.order(invalid.id()));
    }

    @Test
    void competingDatabaseConnectionsCanSellSeatOnlyOnce() throws Exception {
        var one = booking;
        var two = new BookingService(new SqliteCinemaStore(file), clock);
        var ready = new CountDownLatch(2);
        var startTogether = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> reserve(one, ready, startTogether));
            var second = executor.submit(() -> reserve(two, ready, startTogether));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            startTogether.countDown();
            assertNotEquals(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
        assertEquals(1, booking.orders(Optional.empty()).size());
        assertEquals(Set.of("A1"), showtimes.availability(show.id()).sold());
    }

    @Test
    void newestOrderSortsFirstEvenWithinTheSameSecond() {
        var older = booking.book(show.id(), List.of(adult("A1")));
        var fractionLater = new BookingService(store,
                Clock.fixed(clock.instant().plusNanos(200_000_000), CinemaTime.ZONE));
        var newer = fractionLater.book(show.id(), List.of(adult("A2")));
        assertEquals(List.of(newer, older), booking.orders(Optional.empty()));
    }

    @Test
    void changesAndWithdrawalsPersistAcrossStoreInstances() {
        var updated = showtimes.reschedule(show.id(), "M2", "H2", start.plusHours(2));
        var reopened = new ShowtimeService(new SqliteCinemaStore(file), clock);
        assertEquals(updated, reopened.availability(show.id()).showtime());
        reopened.remove(show.id());
        assertThrows(CinemaRuleException.class, () -> showtimes.availability(show.id()));
    }

    @Test
    void cancelledOrderHistoryPreventsWithdrawingShowtime() {
        var order = booking.book(show.id(), List.of(adult("A1")));
        booking.cancel(order.id());
        var reopened = new ShowtimeService(new SqliteCinemaStore(file), clock);
        assertThrows(CinemaRuleException.class, () -> reopened.remove(show.id()));
    }

    @Test
    void rejectsDatabasePathWithMissingParent() {
        assertThrows(StorageException.class, () -> new SqliteCinemaStore(directory.resolve("missing/invalid.db")));
    }

    private boolean reserve(BookingService client, CountDownLatch ready, CountDownLatch startTogether)
            throws InterruptedException {
        ready.countDown();
        assertTrue(startTogether.await(5, TimeUnit.SECONDS));
        try {
            client.book(show.id(), List.of(adult("A1")));
            return true;
        } catch (CinemaRuleException sold) {
            assertTrue(sold.getMessage().contains("已售出"));
            return false;
        }
    }

    private static Ticket.Selection adult(String seat) {
        return new Ticket.Selection(seat, Ticket.Type.ADULT);
    }

    @Test
    void winterImportPreservesSoldShowsAndDoesNotRestoreWithdrawalsOnRestart() {
        var date = start.toLocalDate().withDayOfMonth(25);
        var winter = Clock.fixed(CinemaTime.instant(date.atStartOfDay()), CinemaTime.ZONE);
        var custom = showtimes.schedule("M8", "H1", date.atTime(10, 35));
        var order = booking.book(custom.id(), List.of(adult("A1")));
        DemoSchedule.initialize(store, winter);
        assertEquals(9, showtimes.search(date, Optional.empty(), false).size());
        assertTrue(showtimes.search(date, Optional.of("M1"), false).isEmpty());
        assertEquals(order, booking.order(order.id()));
        assertEquals(Set.of("A1"), showtimes.availability(custom.id()).sold());
        var removed = showtimes.search(date, Optional.of("M7"), true).get(0).showtime();
        showtimes.remove(removed.id());
        var reopened = new SqliteCinemaStore(file);
        DemoSchedule.initialize(reopened, winter);
        assertEquals(8, new ShowtimeService(reopened, winter).search(date, Optional.empty(), false).size());
        assertTrue(reopened.read(session -> session.showtime(removed.id())).isEmpty());
        assertEquals(order, new BookingService(reopened, winter).order(order.id()));
    }
}
