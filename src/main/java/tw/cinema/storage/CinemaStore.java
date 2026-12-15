package tw.cinema.storage;

import tw.cinema.domain.Order;
import tw.cinema.domain.OrderFilter;
import tw.cinema.domain.Showtime;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

public interface CinemaStore {
    <T> T read(Function<Reader, T> action);

    <T> T write(Function<Writer, T> action);

    interface Reader {
        List<Showtime> showtimes(Instant from, Instant until);

        Optional<Showtime> showtime(UUID id);

        List<Showtime> roomShowtimes(String roomId);

        boolean hasOrders(UUID showtimeId);

        Set<String> soldSeats(UUID showtimeId);

        Optional<Order> order(UUID id);

        List<Order> orders(OrderFilter filter);
    }

    interface Writer extends Reader {
        /** Claim a schedule once, in the same transaction as its screenings. */
        boolean beginScheduleImport(String name);

        void addShowtime(Showtime showtime);

        void updateShowtime(Showtime showtime);

        void deleteShowtime(UUID id);

        void addOrder(Order order);

        void cancelOrder(UUID id);
    }
}
