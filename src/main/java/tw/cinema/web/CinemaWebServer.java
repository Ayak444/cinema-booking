package tw.cinema.web;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.Strictness;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import tw.cinema.domain.Catalog;
import tw.cinema.domain.CinemaRuleException;
import tw.cinema.domain.CinemaTime;
import tw.cinema.domain.Order;
import tw.cinema.domain.OrderFilter;
import tw.cinema.domain.Quote;
import tw.cinema.domain.Showtime;
import tw.cinema.domain.Ticket;
import tw.cinema.service.BookingService;
import tw.cinema.service.ShowtimeService;
import tw.cinema.storage.StorageException;

import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class CinemaWebServer implements AutoCloseable {
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT)
            .enableComplexMapKeySerialization().create();
    private static final int MAX_REQUEST_BYTES = 16_384;
    private static final System.Logger LOG = System.getLogger(CinemaWebServer.class.getName());
    private static final Map<String, String> ASSETS = Map.ofEntries(
            Map.entry("/", "text/html; charset=UTF-8"),
            Map.entry("/app.js", "text/javascript; charset=UTF-8"),
            Map.entry("/style.css", "text/css; charset=UTF-8"),
            Map.entry("/images/ticket.svg", "image/svg+xml"),
            Map.entry("/images/portal.webp", "image/webp"),
            Map.entry("/images/coast.webp", "image/webp"),
            Map.entry("/images/time.webp", "image/webp"),
            Map.entry("/images/summer.webp", "image/webp"),
            Map.entry("/images/fog.webp", "image/webp"),
            Map.entry("/images/train.webp", "image/webp"),
            Map.entry("/images/rain.webp", "image/webp"),
            Map.entry("/images/stars.webp", "image/webp"),
            Map.entry("/images/books.webp", "image/webp"),
            Map.entry("/images/tide.webp", "image/webp"));

    private final HttpServer server;
    private final ExecutorService workers = Executors.newFixedThreadPool(4);
    private final ShowtimeService showtimes;
    private final BookingService booking;
    private final Clock clock;

    private CinemaWebServer(int port, ShowtimeService showtimes, BookingService booking, Clock clock)
            throws IOException {
        this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        this.showtimes = showtimes;
        this.booking = booking;
        this.clock = clock;
        server.setExecutor(workers);
        server.createContext("/", this::handle);
    }

    public static CinemaWebServer start(int port, ShowtimeService showtimes, BookingService booking, Clock clock)
            throws IOException {
        var web = new CinemaWebServer(port, showtimes, booking, clock);
        web.server.start();
        return web;
    }

    public String url() {
        return "http://" + localAuthority();
    }

    @Override
    public void close() {
        server.stop(0);
        workers.shutdownNow();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            exchange.getResponseHeaders().set("Content-Security-Policy",
                    "default-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'");
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            try {
                requireLocalHost(exchange);
                String path = exchange.getRequestURI().getPath();
                if (path.startsWith("/api/")) {
                    exchange.getResponseHeaders().set("Cache-Control", "no-store");
                    api(exchange, path);
                } else {
                    asset(exchange, path);
                }
            } catch (RequestError failure) {
                json(exchange, failure.status, new Message(failure.getMessage()));
            } catch (CinemaRuleException failure) {
                json(exchange, 422, new Message(failure.getMessage()));
            } catch (IllegalArgumentException | DateTimeParseException | JsonParseException failure) {
                json(exchange, 400, new Message("輸入格式不正確，請確認後再試。"));
            } catch (StorageException failure) {
                LOG.log(System.Logger.Level.ERROR, "Database request failed", failure);
                json(exchange, 500, new Message("暫時無法讀取或儲存資料，請稍後再試。"));
            }
        }
    }

    private void requireLocalHost(HttpExchange exchange) {
        String host = exchange.getRequestHeaders().getFirst("Host");
        int port = server.getAddress().getPort();
        if (!localAuthority().equals(host) && !("localhost:" + port).equalsIgnoreCase(host)) {
            throw new RequestError(403, "請從本機網址開啟影城網站。");
        }
        String origin = exchange.getRequestHeaders().getFirst("Origin");
        if (origin != null && !origin.equals("http://" + host)) {
            throw new RequestError(403, "無法受理其他網站的操作。");
        }
    }

    private String localAuthority() {
        var bound = server.getAddress();
        var address = bound.getAddress();
        String host = address.getHostAddress();
        if (address instanceof Inet6Address) {
            host = "[" + host + "]";
        }
        return host + ":" + bound.getPort();
    }

    private static void asset(HttpExchange exchange, String path) throws IOException {
        requireMethod(exchange, "GET");
        String type = ASSETS.get(path);
        if (type == null) {
            throw new RequestError(404, "找不到這個頁面。");
        }
        String file = path.equals("/") ? "/index.html" : path;
        try (var input = CinemaWebServer.class.getResourceAsStream("/web" + file)) {
            if (input == null) {
                throw new RequestError(404, "找不到這個檔案。");
            }
            send(exchange, 200, type, input.readAllBytes());
        }
    }

    private void api(HttpExchange exchange, String path) throws IOException {
        switch (path) {
            case "/api/catalog" -> {
                requireMethod(exchange, "GET");
                json(exchange, 200, new CatalogView(CinemaTime.today(clock).toString(), Catalog.MOVIES,
                        Catalog.ROOMS, BookingService.MAX_SEATS));
            }
            case "/api/showtimes" -> showtimeList(exchange);
            case "/api/bookings" -> book(exchange);
            case "/api/orders" -> orderList(exchange);
            case "/api/sales" -> {
                requireMethod(exchange, "GET");
                var sales = booking.dailySales(day(query(exchange).get("date")));
                json(exchange, 200, new SalesView(sales.confirmedOrders(), sales.cancelledOrders(),
                        sales.confirmedTickets(), sales.listPrice(), sales.discount(), sales.revenue()));
            }
            default -> item(exchange, path);
        }
    }

    private void showtimeList(HttpExchange exchange) throws IOException {
        if ("POST".equals(exchange.getRequestMethod())) {
            var input = body(exchange, ScheduleRequest.class);
            var show = showtimes.schedule(input.movieId(), input.roomId(), scheduleTime(input.start()));
            json(exchange, 201, new Identifier(show.id()));
            return;
        }
        requireMethod(exchange, "GET");
        var query = query(exchange);
        var movie = Optional.ofNullable(query.get("movie")).filter(value -> !value.isBlank());
        var date = day(query.get("date"));
        var result = showtimes.search(date, movie, false).stream().map(CinemaWebServer::showView).toList();
        json(exchange, 200, result);
    }

    private void item(HttpExchange exchange, String path) throws IOException {
        var parts = path.split("/", -1);
        if (parts.length == 4 && parts[2].equals("showtimes")) {
            showtimeItem(exchange, uuid(parts[3]));
            return;
        }
        if (parts.length == 5 && parts[2].equals("showtimes") && parts[4].equals("recommendation")) {
            requireMethod(exchange, "GET");
            var availability = showtimes.availability(uuid(parts[3]));
            var count = Integer.parseInt(query(exchange).get("count"));
            json(exchange, 200, showtimes.recommend(availability, count));
            return;
        }
        if (parts.length == 4 && parts[2].equals("orders")) {
            requireMethod(exchange, "GET");
            json(exchange, 200, orderView(booking.order(uuid(parts[3]))));
            return;
        }
        if (parts.length == 5 && parts[2].equals("orders") && parts[4].equals("cancel")) {
            requireMethod(exchange, "POST");
            body(exchange, EmptyRequest.class);
            json(exchange, 200, orderView(booking.cancel(uuid(parts[3]))));
            return;
        }
        throw new RequestError(404, "找不到這個功能。");
    }

    private void showtimeItem(HttpExchange exchange, UUID id) throws IOException {
        switch (exchange.getRequestMethod()) {
            case "GET" -> {
                var availability = showtimes.availability(id);
                var seats = Catalog.room(availability.showtime().roomId()).seats();
                json(exchange, 200, new SeatView(showView(availability), seats, availability.sold(),
                        booking.seatPrices(availability.showtime())));
            }
            case "PUT" -> {
                var input = body(exchange, ScheduleRequest.class);
                var show = showtimes.reschedule(id, input.movieId(), input.roomId(), scheduleTime(input.start()));
                json(exchange, 200, new Identifier(show.id()));
            }
            case "DELETE" -> {
                body(exchange, EmptyRequest.class);
                showtimes.remove(id);
                exchange.sendResponseHeaders(204, -1);
            }
            default -> throw methodError(exchange, "GET, PUT, DELETE");
        }
    }

    private void book(HttpExchange exchange) throws IOException {
        requireMethod(exchange, "POST");
        var input = body(exchange, BookingRequest.class);
        var snapshot = input.showtime();
        if (snapshot == null) {
            throw new RequestError(400, "請先選擇場次。");
        }
        var expected = new Showtime(uuid(snapshot.id()), snapshot.movieId(), snapshot.roomId(),
                CinemaTime.instant(scheduleTime(snapshot.start())), CinemaTime.instant(scheduleTime(snapshot.end())));
        json(exchange, 201, orderView(booking.book(expected, input.tickets())));
    }

    private void orderList(HttpExchange exchange) throws IOException {
        requireMethod(exchange, "GET");
        var query = query(exchange);
        var status = Optional.ofNullable(query.get("status")).filter(value -> !value.isBlank())
                .map(Order.Status::valueOf);
        var from = Optional.ofNullable(query.get("from")).filter(value -> !value.isBlank()).map(CinemaWebServer::day);
        var through = Optional.ofNullable(query.get("through")).filter(value -> !value.isBlank())
                .map(CinemaWebServer::day);
        var orders = booking.orders(new OrderFilter(status, from, through));
        json(exchange, 200, orders.stream().map(this::orderView).toList());
    }

    private OrderView orderView(Order order) {
        var show = order.showtime();
        return new OrderView(order.id(), order.status().name(), Catalog.movie(show.movieId()).title(),
                Catalog.room(show.roomId()).name(), CinemaTime.display(show.start()),
                CinemaTime.display(order.createdAt()), CinemaTime.display(show.cancellationDeadline()),
                booking.canCancel(order), quoteView(order.quote()));
    }

    private static QuoteView quoteView(Quote quote) {
        var tickets = quote.tickets().stream()
                .map(ticket -> new TicketView(ticket.seat(), ticket.type().toString(), ticket.price())).toList();
        return new QuoteView(tickets, quote.subtotal(), quote.discount(), quote.total());
    }

    private static ShowView showView(Showtime.Availability availability) {
        var show = availability.showtime();
        return new ShowView(show.id(), show.movieId(), show.roomId(),
                CinemaTime.local(show.start()).toString(), CinemaTime.local(show.end()).toString(),
                availability.open(), availability.remaining());
    }

    private static Map<String, String> query(HttpExchange exchange) {
        String query = exchange.getRequestURI().getRawQuery();
        var result = new HashMap<String, String>();
        if (query != null) {
            for (var entry : query.split("&")) {
                var pair = entry.split("=", 2);
                if (pair.length == 2) {
                    result.put(URLDecoder.decode(pair[0], StandardCharsets.UTF_8),
                            URLDecoder.decode(pair[1], StandardCharsets.UTF_8));
                }
            }
        }
        return result;
    }

    private static LocalDate day(String value) {
        if (value == null) {
            throw new RequestError(400, "請選擇日期。");
        }
        return LocalDate.parse(value, CinemaTime.DATE);
    }

    private static LocalDateTime scheduleTime(String value) {
        if (value == null) {
            throw new RequestError(400, "請選擇開演時間。");
        }
        return LocalDateTime.parse(value.replace('T', ' '), CinemaTime.DATE_TIME);
    }

    private static UUID uuid(String value) {
        if (value == null || value.length() != 36) {
            throw new RequestError(400, "編號格式不正確。");
        }
        return UUID.fromString(value);
    }

    private static void requireMethod(HttpExchange exchange, String method) {
        if (!method.equals(exchange.getRequestMethod())) {
            throw methodError(exchange, method);
        }
    }

    private static RequestError methodError(HttpExchange exchange, String methods) {
        exchange.getResponseHeaders().set("Allow", methods);
        return new RequestError(405, "不支援這種操作。");
    }

    private static <T> T body(HttpExchange exchange, Class<T> type) throws IOException {
        var header = exchange.getRequestHeaders().getFirst("Content-Type");
        if (header == null || !header.split(";", 2)[0].strip().equalsIgnoreCase("application/json")) {
            throw new RequestError(415, "請送出 JSON 資料。");
        }
        var bytes = exchange.getRequestBody().readNBytes(MAX_REQUEST_BYTES + 1);
        if (bytes.length > MAX_REQUEST_BYTES) {
            throw new RequestError(413, "送出的資料過多。");
        }
        var input = JSON.fromJson(new String(bytes, StandardCharsets.UTF_8), type);
        if (input == null) {
            throw new RequestError(400, "請提供操作資料。");
        }
        return input;
    }

    private static void json(HttpExchange exchange, int status, Object value) throws IOException {
        send(exchange, status, "application/json; charset=UTF-8", JSON.toJson(value).getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange exchange, int status, String type, byte[] bytes) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private record CatalogView(String today, List<Catalog.Movie> movies, List<Catalog.Room> rooms, int maxSeats) {}
    private record ShowView(UUID id, String movieId, String roomId, String start, String end, boolean open,
                            int remaining) {}
    private record SeatView(ShowView showtime, List<String> seats, Set<String> sold,
                            Map<Ticket.Type, Integer> prices) {}
    private record OrderView(UUID id, String status, String movie, String room, String startsAt, String createdAt,
                             String deadline, boolean canCancel, QuoteView quote) {}
    private record QuoteView(List<TicketView> tickets, int subtotal, int discount, int total) {}
    private record TicketView(String seat, String type, int price) {}
    private record SalesView(int confirmedOrders, int cancelledOrders, int confirmedTickets, long listPrice,
                             long discount, long revenue) {}
    private record Identifier(UUID id) {}
    private record Message(String message) {}
    private record ScheduleRequest(String movieId, String roomId, String start) {}
    private record ShowtimeSnapshot(String id, String movieId, String roomId, String start, String end) {}
    private record BookingRequest(ShowtimeSnapshot showtime, List<Ticket.Selection> tickets) {}
    private record EmptyRequest() {}

    private static final class RequestError extends RuntimeException {
        private final int status;

        private RequestError(int status, String message) {
            super(message);
            this.status = status;
        }
    }
}
