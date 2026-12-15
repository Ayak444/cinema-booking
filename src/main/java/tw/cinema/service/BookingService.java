package tw.cinema.service;

import tw.cinema.domain.Catalog;
import tw.cinema.domain.CinemaRuleException;
import tw.cinema.domain.Order;
import tw.cinema.domain.OrderFilter;
import tw.cinema.domain.DailySales;
import tw.cinema.domain.Quote;
import tw.cinema.domain.Showtime;
import tw.cinema.domain.Ticket;
import tw.cinema.storage.CinemaStore;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class BookingService {
    public static final int MAX_SEATS = 6;
    private final CinemaStore store;
    private final Clock clock;

    public BookingService(CinemaStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    public Quote quote(UUID showtimeId, List<Ticket.Selection> selections) {
        var choices = copySelections(selections);
        return store.read(session -> validateAndPrice(session, ShowtimeService.find(session, showtimeId), choices,
                clock.instant()));
    }

    public Quote quote(Showtime expected, List<Ticket.Selection> selections) {
        var choices = copySelections(selections);
        return store.read(session -> validateAndPrice(session, requireCurrent(session, expected), choices,
                clock.instant()));
    }

    public Map<Ticket.Type, Integer> seatPrices(Showtime showtime) {
        return Pricing.seatPrices(showtime);
    }

    public Order book(UUID showtimeId, List<Ticket.Selection> selections) {
        return store.write(session -> createOrder(session, ShowtimeService.find(session, showtimeId),
                copySelections(selections)));
    }

    public Order book(Showtime expected, List<Ticket.Selection> selections) {
        return store.write(session -> createOrder(session, requireCurrent(session, expected),
                copySelections(selections)));
    }

    private Order createOrder(CinemaStore.Writer session, Showtime show, List<Ticket.Selection> choices) {
        var now = clock.instant();
        var quote = validateAndPrice(session, show, choices, now);
        var order = new Order(UUID.randomUUID(), show, now, Order.Status.CONFIRMED, quote);
        session.addOrder(order);
        return order;
    }

    private static Showtime requireCurrent(CinemaStore.Reader session, Showtime expected) {
        var latest = ShowtimeService.find(session, expected.id());
        if (!latest.equals(expected)) {
            throw new CinemaRuleException("場次已調整，請更新座位後重新確認。");
        }
        return latest;
    }

    public Order order(UUID id) {
        return store.read(session -> findOrder(session, id));
    }

    public List<Order> orders(Optional<Order.Status> status) {
        return orders(new OrderFilter(status, Optional.empty(), Optional.empty()));
    }

    public List<Order> orders(OrderFilter filter) {
        return store.read(session -> session.orders(filter));
    }

    public DailySales dailySales(LocalDate day) {
        return DailySales.forDay(day, orders(new OrderFilter(Optional.empty(), Optional.of(day), Optional.of(day))));
    }

    public Order cancel(UUID id) {
        return store.write(session -> {
            var order = findOrder(session, id);
            if (order.status() != Order.Status.CONFIRMED) {
                throw new CinemaRuleException("這筆訂單已取消。");
            }
            if (!canCancel(order)) {
                throw new CinemaRuleException("距離開演不足 30 分鐘，無法取消。");
            }
            session.cancelOrder(id);
            return new Order(id, order.showtime(), order.createdAt(), Order.Status.CANCELLED, order.quote());
        });
    }

    public boolean canCancel(Order order) {
        return order.status() == Order.Status.CONFIRMED
                && !clock.instant().isAfter(order.showtime().cancellationDeadline());
    }

    private static List<Ticket.Selection> copySelections(List<Ticket.Selection> selections) {
        return selections == null ? List.of() : new ArrayList<>(selections);
    }

    private static Order findOrder(CinemaStore.Reader session, UUID id) {
        return session.order(id).orElseThrow(() -> new CinemaRuleException("查無此訂單。"));
    }

    private static Quote validateAndPrice(CinemaStore.Reader session, Showtime show, List<Ticket.Selection> choices,
                                          Instant now) {
        if (!show.isOpen(now)) {
            throw new CinemaRuleException("場次已開演，無法訂票。");
        }
        if (choices.isEmpty() || choices.size() > MAX_SEATS) {
            throw new CinemaRuleException("每筆訂單限選 1 至 6 個座位。");
        }

        Set<String> validSeats = new HashSet<>(Catalog.room(show.roomId()).seats());
        Set<String> soldSeats = session.soldSeats(show.id());
        Set<String> selected = new HashSet<>();
        for (var choice : choices) {
            if (choice == null || choice.type() == null) {
                throw new CinemaRuleException("每個選取的座位都需要指定票種。");
            }
            if (!validSeats.contains(choice.seat())) {
                throw new CinemaRuleException("座位不在這間影廳內。");
            }
            if (!selected.add(choice.seat())) {
                throw new CinemaRuleException("同一筆訂單不可重複選座。");
            }
            if (soldSeats.contains(choice.seat())) {
                throw new CinemaRuleException("座位 " + choice.seat() + " 已售出，請重新選位。");
            }
        }
        return Pricing.quote(show, choices);
    }
}
