package tw.cinema.service;

import tw.cinema.domain.Order;
import tw.cinema.domain.OrderFilter;
import tw.cinema.domain.Showtime;
import tw.cinema.storage.CinemaStore;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

final class MemoryStore implements CinemaStore, CinemaStore.Writer {
    private final Set<String> imports = new HashSet<>();

    @Override
    public boolean beginScheduleImport(String name) {
        return imports.add(name);
    }

    private final Map<UUID, Showtime> showtimes = new LinkedHashMap<>();
    private final Map<UUID, Order> orders = new LinkedHashMap<>();

    @Override
    public <T> T read(Function<Reader, T> action) {
        return action.apply(this);
    }

    @Override
    public <T> T write(Function<Writer, T> action) {
        return action.apply(this);
    }

    @Override
    public List<Showtime> showtimes(Instant from, Instant until) {
        return showtimes.values().stream()
                .filter(show -> !show.start().isBefore(from) && show.start().isBefore(until))
                .sorted(Comparator.comparing(Showtime::start)).toList();
    }

    @Override
    public Optional<Showtime> showtime(UUID id) {
        return Optional.ofNullable(showtimes.get(id));
    }

    @Override
    public List<Showtime> roomShowtimes(String roomId) {
        return showtimes.values().stream().filter(show -> show.roomId().equals(roomId)).toList();
    }

    @Override
    public boolean hasOrders(UUID id) {
        return orders.values().stream().anyMatch(order -> order.showtime().id().equals(id));
    }

    @Override
    public Set<String> soldSeats(UUID showtimeId) {
        return orders.values().stream()
                .filter(order -> order.status() == Order.Status.CONFIRMED && order.showtime().id().equals(showtimeId))
                .flatMap(order -> order.quote().tickets().stream()).map(t -> t.seat()).collect(Collectors.toSet());
    }

    @Override
    public Optional<Order> order(UUID id) {
        return Optional.ofNullable(orders.get(id));
    }

    @Override
    public List<Order> orders(OrderFilter filter) {
        return orders.values().stream()
                .filter(order -> filter.status().isEmpty() || filter.status().get() == order.status())
                .filter(order -> filter.startsOnOrAfter().isEmpty()
                        || !order.showtime().start().isBefore(filter.startsOnOrAfter().get()))
                .filter(order -> filter.startsBefore().isEmpty()
                        || order.showtime().start().isBefore(filter.startsBefore().get()))
                .toList();
    }

    @Override
    public void addShowtime(Showtime showtime) {
        showtimes.put(showtime.id(), showtime);
    }

    @Override
    public void updateShowtime(Showtime show) {
        showtimes.put(show.id(), show);
    }

    @Override
    public void deleteShowtime(UUID id) {
        showtimes.remove(id);
    }

    @Override
    public void addOrder(Order order) {
        orders.put(order.id(), order);
    }

    @Override
    public void cancelOrder(UUID id) {
        var order = orders.get(id);
        orders.put(id, new Order(id, order.showtime(), order.createdAt(), Order.Status.CANCELLED, order.quote()));
    }
}
