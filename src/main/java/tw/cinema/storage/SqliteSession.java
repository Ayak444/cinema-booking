package tw.cinema.storage;

import tw.cinema.domain.Order;
import tw.cinema.domain.OrderFilter;
import tw.cinema.domain.Quote;
import tw.cinema.domain.Showtime;
import tw.cinema.domain.Ticket;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

final class SqliteSession implements CinemaStore.Writer {
    private static final String ORDER_DETAILS = """
            SELECT o.id AS order_id, o.created_at, o.status, s.id, s.movie_id, s.room_id, s.starts_at, s.ends_at
            FROM orders o JOIN showtimes s ON o.showtime_id = s.id
            """;
    private static final Comparator<Order> NEWEST_FIRST = Comparator.comparing(Order::createdAt).reversed()
            .thenComparing(Order::id);
    private final Connection connection;

    SqliteSession(Connection connection) {
        this.connection = connection;
    }

    void initializeSchema() {
        update("""
                CREATE TABLE IF NOT EXISTS showtimes (
                    id TEXT PRIMARY KEY,
                    movie_id TEXT NOT NULL,
                    room_id TEXT NOT NULL,
                    starts_at INTEGER NOT NULL,
                    ends_at INTEGER NOT NULL CHECK (ends_at > starts_at)
                )
                """);
        update("CREATE TABLE IF NOT EXISTS schedule_imports (name TEXT PRIMARY KEY)");
        update("CREATE INDEX IF NOT EXISTS showtime_start ON showtimes(starts_at, id)");
        update("CREATE INDEX IF NOT EXISTS showtime_room ON showtimes(room_id)");
        update("""
                CREATE TABLE IF NOT EXISTS orders (
                    id TEXT PRIMARY KEY,
                    showtime_id TEXT NOT NULL REFERENCES showtimes(id),
                    created_at TEXT NOT NULL,
                    status TEXT NOT NULL CHECK (status IN ('CONFIRMED', 'CANCELLED')),
                    UNIQUE (id, showtime_id)
                )
                """);
        update("""
                CREATE TABLE IF NOT EXISTS tickets (
                    order_id TEXT NOT NULL REFERENCES orders(id),
                    position INTEGER NOT NULL,
                    seat TEXT NOT NULL,
                    type TEXT NOT NULL,
                    base_price INTEGER NOT NULL CHECK (base_price >= 0),
                    discount INTEGER NOT NULL CHECK (discount BETWEEN 0 AND base_price),
                    PRIMARY KEY (order_id, seat),
                    UNIQUE (order_id, position)
                )
                """);
        update("""
                CREATE TABLE IF NOT EXISTS sold_seats (
                    showtime_id TEXT NOT NULL,
                    seat TEXT NOT NULL,
                    order_id TEXT NOT NULL,
                    PRIMARY KEY (showtime_id, seat),
                    FOREIGN KEY (order_id, showtime_id) REFERENCES orders(id, showtime_id),
                    FOREIGN KEY (order_id, seat) REFERENCES tickets(order_id, seat)
                )
                """);
        update("CREATE INDEX IF NOT EXISTS sold_seats_order ON sold_seats(order_id)");
    }

    @Override
    public List<Showtime> showtimes(Instant from, Instant until) {
        return query("""
                SELECT * FROM showtimes WHERE starts_at >= ? AND starts_at < ? ORDER BY starts_at, id
                """, SqliteSession::mapShowtime, from.getEpochSecond(), until.getEpochSecond());
    }

    @Override
    public Optional<Showtime> showtime(UUID id) {
        return query("SELECT * FROM showtimes WHERE id = ?", SqliteSession::mapShowtime, id.toString())
                .stream().findFirst();
    }

    @Override
    public List<Showtime> roomShowtimes(String roomId) {
        return query("SELECT * FROM showtimes WHERE room_id = ?", SqliteSession::mapShowtime, roomId);
    }

    @Override
    public boolean hasOrders(UUID showtimeId) {
        return !query("SELECT 1 FROM orders WHERE showtime_id = ? LIMIT 1", row -> row.getInt(1),
                showtimeId.toString()).isEmpty();
    }

    @Override
    public Set<String> soldSeats(UUID showtimeId) {
        return new HashSet<>(query("SELECT seat FROM sold_seats WHERE showtime_id = ?",
                row -> row.getString("seat"), showtimeId.toString()));
    }

    @Override
    public Optional<Order> order(UUID id) {
        return query(ORDER_DETAILS + " WHERE o.id = ?", this::mapOrder, id.toString()).stream().findFirst();
    }

    @Override
    public List<Order> orders(OrderFilter filter) {
        var conditions = new ArrayList<String>();
        var bindings = new ArrayList<>();
        filter.status().ifPresent(status -> {
            conditions.add("o.status = ?");
            bindings.add(status.name());
        });
        filter.startsOnOrAfter().ifPresent(from -> {
            conditions.add("s.starts_at >= ?");
            bindings.add(from.getEpochSecond());
        });
        filter.startsBefore().ifPresent(until -> {
            conditions.add("s.starts_at < ?");
            bindings.add(until.getEpochSecond());
        });
        String criteria = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
        List<Order> orders = query(ORDER_DETAILS + criteria, this::mapOrder, bindings.toArray());
        orders.sort(NEWEST_FIRST);
        return orders;
    }

    @Override
    public void addShowtime(Showtime show) {
        update("INSERT INTO showtimes(id, movie_id, room_id, starts_at, ends_at) VALUES (?, ?, ?, ?, ?)",
                show.id().toString(), show.movieId(), show.roomId(),
                show.start().getEpochSecond(), show.end().getEpochSecond());
    }

    @Override
    public void updateShowtime(Showtime show) {
        update("UPDATE showtimes SET movie_id = ?, room_id = ?, starts_at = ?, ends_at = ? WHERE id = ?",
                show.movieId(), show.roomId(), show.start().getEpochSecond(), show.end().getEpochSecond(),
                show.id().toString());
    }

    @Override
    public void deleteShowtime(UUID id) {
        update("DELETE FROM showtimes WHERE id = ?", id.toString());
    }

    @Override
    public void addOrder(Order order) {
        String id = order.id().toString();
        String showtimeId = order.showtime().id().toString();
        update("INSERT INTO orders(id, showtime_id, created_at, status) VALUES (?, ?, ?, ?)",
                id, showtimeId, order.createdAt().toString(), order.status().name());
        int position = 0;
        for (var ticket : order.quote().tickets()) {
            update("""
                    INSERT INTO tickets(order_id, position, seat, type, base_price, discount)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, id, position++, ticket.seat(), ticket.type().name(), ticket.basePrice(), ticket.discount());
            update("INSERT INTO sold_seats(showtime_id, seat, order_id) VALUES (?, ?, ?)",
                    showtimeId, ticket.seat(), id);
        }
    }

    @Override
    public void cancelOrder(UUID id) {
        update("UPDATE orders SET status = 'CANCELLED' WHERE id = ?", id.toString());
        update("DELETE FROM sold_seats WHERE order_id = ?", id.toString());
    }

    private static Showtime mapShowtime(ResultSet row) throws SQLException {
        return new Showtime(UUID.fromString(row.getString("id")), row.getString("movie_id"), row.getString("room_id"),
                Instant.ofEpochSecond(row.getLong("starts_at")), Instant.ofEpochSecond(row.getLong("ends_at")));
    }

    private Order mapOrder(ResultSet row) throws SQLException {
        String id = row.getString("order_id");
        var tickets = query("SELECT * FROM tickets WHERE order_id = ? ORDER BY position",
                ticket -> new Ticket(ticket.getString("seat"), Ticket.Type.valueOf(ticket.getString("type")),
                        ticket.getInt("base_price"), ticket.getInt("discount")), id);
        return new Order(UUID.fromString(id), mapShowtime(row), Instant.parse(row.getString("created_at")),
                Order.Status.valueOf(row.getString("status")), new Quote(tickets));
    }

    @Override
    public boolean beginScheduleImport(String name) {
        return update("INSERT OR IGNORE INTO schedule_imports(name) VALUES (?)", name) == 1;
    }

    private int update(String sql, Object... values) {
        try (var statement = prepare(sql, values)) {
            return statement.executeUpdate();
        } catch (SQLException failure) {
            throw new StorageException(failure);
        }
    }

    private <T> List<T> query(String sql, RowMapper<T> mapper, Object... values) {
        try (var statement = prepare(sql, values); var rows = statement.executeQuery()) {
            var result = new ArrayList<T>();
            while (rows.next()) {
                result.add(mapper.map(rows));
            }
            return result;
        } catch (SQLException failure) {
            throw new StorageException(failure);
        }
    }

    private PreparedStatement prepare(String sql, Object... values) throws SQLException {
        var statement = connection.prepareStatement(sql);
        try {
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            return statement;
        } catch (SQLException failure) {
            try {
                statement.close();
            } catch (SQLException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    @FunctionalInterface
    private interface RowMapper<T> {
        T map(ResultSet row) throws SQLException;
    }
}
