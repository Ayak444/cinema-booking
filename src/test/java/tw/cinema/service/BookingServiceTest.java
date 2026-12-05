package tw.cinema.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import tw.cinema.domain.CinemaRuleException;
import tw.cinema.domain.CinemaTime;
import tw.cinema.domain.Order;
import tw.cinema.domain.Showtime;
import tw.cinema.domain.Ticket;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class BookingServiceTest {
    private final LocalDateTime start = LocalDateTime.parse("2026-12-08T11:59");
    private final MemoryStore store = new MemoryStore();
    private final Clock clock = Clock.fixed(CinemaTime.instant(start.minusHours(2)), CinemaTime.ZONE);
    private final ShowtimeService showtimes = new ShowtimeService(store, clock);
    private final BookingService booking = new BookingService(store, clock);
    private Showtime show;

    @BeforeEach
    void createShow() {
        show = showtimes.schedule("M1", "H1", start);
    }

    @ParameterizedTest
    @CsvSource({"11:59,ADULT,300,30,270", "12:00,ADULT,300,0,300", "12:01,ADULT,300,0,300",
            "11:59,STUDENT,250,0,250", "12:00,STUDENT,250,0,250", "00:00,ADULT,300,30,270"})
    void appliesPriceDecisionTable(String time, Ticket.Type type, int base, int discount, int price) {
        var other = showtimes.schedule("M2", "H2", LocalDateTime.parse(start.toLocalDate().plusDays(1) + "T" + time));
        var quote = booking.quote(other.id(), List.of(new Ticket.Selection("A1", type)));
        assertEquals(base, quote.subtotal());
        assertEquals(discount, quote.discount());
        assertEquals(price, quote.total());
        assertEquals(price, quote.tickets().get(0).price());
    }

    @Test
    void computesMixedTicketTotalAndQuoteDoesNotSellSeats() {
        var selections = List.of(adult("A1"), new Ticket.Selection("A2", Ticket.Type.STUDENT));
        var quote = booking.quote(show.id(), selections);
        assertEquals(550, quote.subtotal());
        assertEquals(30, quote.discount());
        assertEquals(520, quote.total());
        assertTrue(showtimes.availability(show.id()).sold().isEmpty());
        assertTrue(booking.orders(Optional.empty()).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 5, 6})
    void acceptsValidSeatCount(int size) {
        var selections = IntStream.rangeClosed(1, size).mapToObj(index -> adult("A" + index)).toList();
        var order = booking.book(show.id(), selections);
        assertEquals(size, order.quote().tickets().size());
        assertEquals(50 - size, showtimes.availability(show.id()).remaining());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 7})
    void rejectsInvalidSeatCount(int size) {
        var selections = IntStream.rangeClosed(1, size).mapToObj(index -> adult("A" + index)).toList();
        assertThrows(CinemaRuleException.class, () -> booking.book(show.id(), selections));
        assertEquals(50, showtimes.availability(show.id()).remaining());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " A1", "a1", "A0", "A11", "F1", "A01"})
    void refusesInvalidSeatIds(String seat) {
        assertThrows(CinemaRuleException.class, () -> booking.quote(show.id(), List.of(adult(seat))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"A1", "A10", "E1", "E10"})
    void recognizesRoomBoundarySeats(String seat) {
        assertEquals(seat, booking.quote(show.id(), List.of(adult(seat))).tickets().get(0).seat());
    }

    @Test
    void refusesSeatThatOnlyExistsInLargerRoom() {
        var small = showtimes.schedule("M2", "H2", start);
        assertThrows(CinemaRuleException.class, () -> booking.book(small.id(), List.of(adult("E1"))));
    }

    @Test
    void rejectsDuplicateSeatEvenWithDifferentTicketTypes() {
        assertThrows(CinemaRuleException.class, () -> booking.book(show.id(),
                List.of(adult("A1"), new Ticket.Selection("A1", Ticket.Type.STUDENT))));
        assertTrue(booking.orders(Optional.empty()).isEmpty());
    }

    @Test
    void rejectsMissingTicketType() {
        assertThrows(CinemaRuleException.class,
                () -> booking.book(show.id(), List.of(new Ticket.Selection("A1", null))));
    }

    @Test
    void absentSeatListReturnsBusinessValidation() {
        assertThrows(CinemaRuleException.class, () -> booking.book(show.id(), null));
    }

    @Test
    void rejectsMissingSelection() {
        assertThrows(CinemaRuleException.class,
                () -> booking.book(show.id(), Collections.singletonList(null)));
    }

    @Test
    void rejectsBookingForUnknownShowtime() {
        assertThrows(CinemaRuleException.class, () -> booking.book(UUID.randomUUID(), List.of(adult("A1"))));
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 1})
    void closesSalesAtExactStartAndAfter(long seconds) {
        var later = new BookingService(store, Clock.fixed(show.start().plusSeconds(seconds), CinemaTime.ZONE));
        assertThrows(CinemaRuleException.class, () -> later.book(show.id(), List.of(adult("A1"))));
    }

    @Test
    void allowsBookingOneNanosecondBeforeStart() {
        var later = new BookingService(store, Clock.fixed(show.start().minusNanos(1), CinemaTime.ZONE));
        assertEquals(Order.Status.CONFIRMED, later.book(show.id(), List.of(adult("A1"))).status());
    }

    @Test
    void staleQuoteCannotLeavePartialOrderOrPartialReservation() {
        var stale = List.of(adult("A2"), adult("A1"));
        booking.quote(show.id(), stale);
        booking.book(show.id(), List.of(adult("A1")));
        assertThrows(CinemaRuleException.class, () -> booking.book(show.id(), stale));
        assertEquals(Set.of("A1"), showtimes.availability(show.id()).sold());
        assertEquals(1, booking.orders(Optional.empty()).size());
        assertEquals("A2", booking.book(show.id(), List.of(adult("A2"))).quote().tickets().get(0).seat());
    }

    @Test
    void seatsAreIndependentPerShowtime() {
        var other = showtimes.schedule("M1", "H1", start.plusHours(3));
        booking.book(show.id(), List.of(adult("A1")));
        assertTrue(showtimes.availability(other.id()).sold().isEmpty());
        assertEquals(Order.Status.CONFIRMED, booking.book(other.id(), List.of(adult("A1"))).status());
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0})
    void cancelAtOrBeforeDeadlineReleasesAllSeatsAndRetainsReceipt(long nanos) {
        var order = booking.book(show.id(), List.of(adult("A1"), adult("A2")));
        var atDeadline = new BookingService(store,
                Clock.fixed(show.cancellationDeadline().plusNanos(nanos), CinemaTime.ZONE));
        assertEquals(Order.Status.CANCELLED, atDeadline.cancel(order.id()).status());
        assertEquals(order.quote(), booking.order(order.id()).quote());
        assertEquals(1, booking.orders(Optional.of(Order.Status.CANCELLED)).size());
        assertTrue(booking.orders(Optional.of(Order.Status.CONFIRMED)).isEmpty());
        assertTrue(showtimes.availability(show.id()).sold().isEmpty());
        assertEquals(Order.Status.CONFIRMED, booking.book(show.id(), List.of(adult("A1"))).status());
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 1800000000000L})
    void cancellationAfterDeadlinePreservesOrderAndSeats(long nanos) {
        var order = booking.book(show.id(), List.of(adult("A1")));
        var after = new BookingService(store, Clock.fixed(show.cancellationDeadline().plusNanos(nanos), CinemaTime.ZONE));
        assertThrows(CinemaRuleException.class, () -> after.cancel(order.id()));
        assertEquals(Order.Status.CONFIRMED, booking.order(order.id()).status());
        assertEquals(Set.of("A1"), showtimes.availability(show.id()).sold());
    }

    @Test
    void rejectsSecondCancellationWithoutAffectingResoldSeat() {
        var order = booking.book(show.id(), List.of(adult("A1")));
        booking.cancel(order.id());
        booking.book(show.id(), List.of(adult("A1")));
        assertThrows(CinemaRuleException.class, () -> booking.cancel(order.id()));
        assertEquals(Set.of("A1"), showtimes.availability(show.id()).sold());
    }

    @Test
    void cancellationDoesNotReleaseAnotherShowtime() {
        var other = showtimes.schedule("M1", "H1", start.plusHours(2));
        var first = booking.book(show.id(), List.of(adult("A1")));
        booking.book(other.id(), List.of(adult("A1")));
        booking.cancel(first.id());
        assertEquals(Set.of("A1"), showtimes.availability(other.id()).sold());
    }

    @Test
    void reportsUnknownOrderWhenSearchingOrCancelling() {
        UUID id = UUID.randomUUID();
        assertThrows(CinemaRuleException.class, () -> booking.order(id));
        assertThrows(CinemaRuleException.class, () -> booking.cancel(id));
    }

    @Test
    void updatedShowtimeRejectsQuoteAndConfirmationFromOldSelection() {
        var choices = List.of(adult("A1"));
        assertEquals(270, booking.quote(show, choices).total());
        var updated = showtimes.reschedule(show.id(), "M1", "H1", start.plusHours(2));
        assertThrows(CinemaRuleException.class, () -> booking.book(show, choices));
        assertThrows(CinemaRuleException.class, () -> booking.quote(show, choices));
        assertEquals(300, booking.book(updated, choices).quote().total());
    }

    @Test
    void dailySalesUsesScreeningDateAndExcludesCancelledAmounts() {
        booking.book(show.id(), List.of(adult("A1"), new Ticket.Selection("A2", Ticket.Type.STUDENT)));
        var cancelled = booking.book(show.id(), List.of(adult("A3")));
        booking.cancel(cancelled.id());
        var tomorrow = start.plusDays(1);
        var next = showtimes.schedule("M1", "H1", tomorrow);
        booking.book(next.id(), List.of(adult("A1")));

        var daily = booking.dailySales(start.toLocalDate());
        assertEquals(1, daily.confirmedOrders());
        assertEquals(1, daily.cancelledOrders());
        assertEquals(2, daily.confirmedTickets());
        assertEquals(550, daily.listPrice());
        assertEquals(30, daily.discount());
        assertEquals(520, daily.revenue());
        assertEquals(270, booking.dailySales(tomorrow.toLocalDate()).revenue());
        assertEquals(0, booking.dailySales(start.minusDays(1).toLocalDate()).revenue());
    }

    private static Ticket.Selection adult(String seat) {
        return new Ticket.Selection(seat, Ticket.Type.ADULT);
    }
}
