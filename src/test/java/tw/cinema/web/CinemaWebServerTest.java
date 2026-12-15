package tw.cinema.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tw.cinema.service.BookingService;
import tw.cinema.service.DemoSchedule;
import tw.cinema.service.ShowtimeService;
import tw.cinema.storage.SqliteCinemaStore;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CinemaWebServerTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-11T00:00:00Z"), ZoneOffset.UTC);
    private static final String DAY = "2026-12-12";
    private static final String SHOWS = "/api/showtimes";
    private static final String ORDERS = "/api/orders";
    private static final String BOOK = "/api/bookings";
    private static final HttpClient CLIENT = HttpClient.newHttpClient();

    @TempDir Path directory;
    private CinemaWebServer server;

    @BeforeEach
    void start() throws IOException {
        var store = new SqliteCinemaStore(directory.resolve("web.db"));
        DemoSchedule.initialize(store, CLOCK);
        server = CinemaWebServer.start(0, new ShowtimeService(store, CLOCK), new BookingService(store, CLOCK), CLOCK);
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.close();
        }
    }

    @Test
    void browserResourcesAndCatalogAreServedFromTheApplication() throws Exception {
        var home = send("GET", "/", null);
        assertEquals(200, home.statusCode());
        assertTrue(home.body().contains("映間影城"));
        assertTrue(home.headers().firstValue("Content-Security-Policy").orElseThrow().contains("frame-ancestors"));
        assertEquals(200, send("GET", "/app.js", null).statusCode());
        assertEquals(200, send("GET", "/images/portal.webp", null).statusCode());
        var catalog = object("GET", "/api/catalog", null, 200);
        assertEquals("2026-12-11", catalog.get("today").getAsString());
        assertEquals(9, catalog.getAsJsonArray("movies").size());
        assertEquals(2, catalog.getAsJsonArray("rooms").size());
        assertEquals(6, catalog.get("maxSeats").getAsInt());
    }

    @Test
    void morningBookingPersistsMixedTicketPricesThenCancellationReleasesAllSeats() throws Exception {
        var show = firstShow();
        String path = showPath(show);
        var map = object("GET", path, null, 200);
        assertEquals(50, map.getAsJsonArray("seats").size());
        assertEquals(270, map.getAsJsonObject("prices").get("ADULT").getAsInt());
        assertEquals(250, map.getAsJsonObject("prices").get("STUDENT").getAsInt());
        var recommended = array("GET", path + "/recommendation?count=2", null, 200);
        var payload = requestFor(show, recommended.get(0).getAsString(), recommended.get(1).getAsString());
        var order = object("POST", BOOK, payload, 201);
        var quote = order.getAsJsonObject("quote");
        assertEquals(550, quote.get("subtotal").getAsInt());
        assertEquals(30, quote.get("discount").getAsInt());
        assertEquals(520, quote.get("total").getAsInt());
        assertTrue(order.get("canCancel").getAsBoolean());

        String orderPath = ORDERS + "/" + order.get("id").getAsString();
        assertEquals(order, object("GET", orderPath, null, 200));
        var filters = ORDERS + "?from=" + DAY + "&through=" + DAY + "&status=";
        assertEquals(1, array("GET", filters + "CONFIRMED", null, 200).size());
        assertEquals(0, array("GET", filters + "CANCELLED", null, 200).size());
        assertEquals(2, object("GET", path, null, 200).getAsJsonArray("sold").size());
        var salesPath = "/api/sales?date=" + DAY;
        assertEquals(520, object("GET", salesPath, null, 200).get("revenue").getAsInt());

        var cancelled = object("POST", orderPath + "/cancel", "{}", 200);
        assertEquals("CANCELLED", cancelled.get("status").getAsString());
        assertFalse(cancelled.get("canCancel").getAsBoolean());
        assertEquals(quote, cancelled.getAsJsonObject("quote"));
        assertEquals(1, array("GET", filters + "CANCELLED", null, 200).size());
        assertEquals(0, object("GET", path, null, 200).getAsJsonArray("sold").size());
        assertEquals(0, object("GET", salesPath, null, 200).get("revenue").getAsInt());
        assertEquals(422, send("POST", orderPath + "/cancel", "{}").statusCode());
        assertEquals(201, send("POST", BOOK, payload).statusCode());
    }

    @Test
    void staleScheduleIsRejectedWhenAShowIsMovedAfterSeatSelection() throws Exception {
        var created = object("POST", SHOWS, schedule("2026-12-13T15:00"), 201);
        String path = showPath(created);
        var snapshot = object("GET", path, null, 200).getAsJsonObject("showtime");
        assertEquals(200, send("PUT", path, schedule("2026-12-13T16:00")).statusCode());

        var outdated = object("POST", BOOK, requestFor(snapshot, "A1", "A2"), 422);
        assertTrue(outdated.get("message").getAsString().contains("場次已調整"));
        assertTrue(object("GET", path, null, 200).getAsJsonArray("sold").isEmpty());
        assertTrue(array("GET", ORDERS, null, 200).isEmpty());

        assertEquals(204, send("DELETE", path, "{}").statusCode());
        assertEquals(422, send("GET", path, null).statusCode());
    }

    @Test
    void parallelBookingRequestsDoNotLeaveSeatsFromTheRejectedOrder() throws Exception {
        var show = firstShow();
        var first = CLIENT.sendAsync(request("POST", BOOK, requestFor(show, "A1", "A2"), Map.of()),
                HttpResponse.BodyHandlers.ofString());
        var second = CLIENT.sendAsync(request("POST", BOOK, requestFor(show, "A1", "A3"), Map.of()),
                HttpResponse.BodyHandlers.ofString());
        CompletableFuture.allOf(first, second).join();
        var codes = List.of(first.join().statusCode(), second.join().statusCode()).stream().sorted().toList();
        assertEquals(List.of(201, 422), codes);
        assertEquals(2, object("GET", showPath(show), null, 200).getAsJsonArray("sold").size());
        assertEquals(1, array("GET", ORDERS, null, 200).size());
        assertEquals(422, send("DELETE", showPath(show), "{}").statusCode());
    }

    @Test
    void onlyFutureAndNonOverlappingShowtimesCanBeScheduled() throws Exception {
        assertEquals(422, send("POST", SHOWS, schedule(DAY + "T11:00")).statusCode());
        assertEquals(422, send("POST", SHOWS, schedule("2026-12-10T15:00")).statusCode());
        assertEquals(201, send("POST", SHOWS, schedule(DAY + "T16:05")).statusCode());
        assertEquals(2, array("GET", SHOWS + "?date=" + DAY + "&movie=M1", null, 200).size());
        assertEquals(4, array("GET", SHOWS + "?date=" + DAY + "&movie=", null, 200).size());
    }

    @Test
    void rejectsCrossOriginTransactionsAndAcceptsLoopbackOrigins() throws Exception {
        var body = schedule("2026-12-13T08:00");
        var hostRejected = CLIENT.send(request("POST", SHOWS, body, Map.of("Origin", "https://other.invalid")),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(403, hostRejected.statusCode());
        var accepted = CLIENT.send(request("POST", SHOWS, body, Map.of("Origin", server.url())),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(201, accepted.statusCode());
        URI localAlias = URI.create(server.url().replace("127.0.0.1", "localhost") + "/api/catalog");
        assertEquals(200, CLIENT.send(HttpRequest.newBuilder(localAlias).GET().build(),
                HttpResponse.BodyHandlers.discarding()).statusCode());
    }

    @Test
    void enforcesRequestBodyTypeAndSizeBeforeCreatingShowtime() throws Exception {
        var plain = HttpRequest.newBuilder(URI.create(server.url() + SHOWS))
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString(schedule("2026-12-13T08:00"))).build();
        assertEquals(415, CLIENT.send(plain, HttpResponse.BodyHandlers.discarding()).statusCode());
        assertEquals(415, send("POST", SHOWS, null).statusCode());
        assertEquals(413, send("POST", SHOWS, " ".repeat(16_385)).statusCode());
        assertEquals(0, array("GET", SHOWS + "?date=2026-12-13", null, 200).size());
    }

    @Test
    void validatesSeatRequestsAgainstTheCurrentRoomAndSeatLimit() throws Exception {
        var show = firstShow();
        assertEquals(422, send("POST", BOOK, requestFor(show, "X1", "A2")).statusCode());
        assertEquals(422, send("POST", BOOK, requestFor(show, "A1", "A1")).statusCode());
        var payload = JsonParser.parseString(requestFor(show, "A1", "A2")).getAsJsonObject();
        payload.add("tickets", new JsonArray());
        assertEquals(422, send("POST", BOOK, payload.toString()).statusCode());

        var tickets = payload.getAsJsonArray("tickets");
        for (int i = 1; i <= 7; i++) {
            var ticket = new JsonObject();
            ticket.addProperty("seat", "A" + i);
            ticket.addProperty("type", "ADULT");
            tickets.add(ticket);
        }
        assertEquals(422, send("POST", BOOK, payload.toString()).statusCode());
        assertTrue(object("GET", showPath(show), null, 200).getAsJsonArray("sold").isEmpty());
        assertEquals(422, send("GET", showPath(show) + "/recommendation?count=7", null).statusCode());
        assertEquals(400, send("GET", showPath(show) + "/recommendation", null).statusCode());
        assertEquals(405, send("POST", showPath(show), "{}").statusCode());
    }

    @ParameterizedTest
    @CsvSource({
            "GET, /not-found, , 404",
            "POST, /, {}, 405",
            "GET, /api/unknown, , 404",
            "GET, /api/orders/abc, , 400",
            "GET, /api/orders/00000000-0000-0000-0000-000000000001, , 422",
            "PUT, /api/orders/00000000-0000-0000-0000-000000000001, {}, 405",
            "GET, /api/orders/00000000-0000-0000-0000-000000000001/cancel, , 405",
            "POST, /api/catalog, {}, 405",
            "POST, /api/sales, {}, 405",
            "GET, /api/bookings, , 405",
            "GET, /api/showtimes, , 400",
            "GET, /api/showtimes?date=2026-02-30, , 400",
            "GET, /api/showtimes?date=2026-12-12&missing, , 200",
            "GET, /api/orders?from=&through=&status=, , 200",
            "GET, /api/orders?from=2026-12-13&through=2026-12-12, , 422",
            "GET, /api/orders?status=WRONG, , 400",
            "POST, /api/bookings, {}, 400",
            "POST, /api/bookings, null, 400",
            "POST, /api/bookings, '{', 400",
            "POST, /api/showtimes, {}, 400",
            "PATCH, /api/showtimes, {}, 405",
            "PUT, /api/orders, {}, 405"
    })
    void malformedRequestsReturnReadableHttpErrors(String method, String path, String body, int status)
            throws Exception {
        var response = send(method, path, body);
        assertEquals(status, response.statusCode());
        if (status >= 400) {
            assertTrue(JsonParser.parseString(response.body()).getAsJsonObject().has("message"));
        }
        if (status == 405) {
            assertTrue(response.headers().firstValue("Allow").isPresent());
        }
    }

    private JsonObject firstShow() throws Exception {
        return array("GET", SHOWS + "?date=" + DAY, null, 200).get(0).getAsJsonObject();
    }

    private static String showPath(JsonObject show) {
        return SHOWS + "/" + show.get("id").getAsString();
    }

    private static String schedule(String start) {
        return """
                {"movieId":"M1","roomId":"H1","start":"%s"}
                """.formatted(start);
    }

    private static String requestFor(JsonObject show, String adult, String student) {
        return """
                {"showtime":%s,"tickets":[{"seat":"%s","type":"ADULT"},{"seat":"%s","type":"STUDENT"}]}
                """.formatted(show, adult, student);
    }

    private JsonObject object(String method, String path, String body, int status) throws Exception {
        var response = send(method, path, body);
        assertEquals(status, response.statusCode(), response.body());
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    private JsonArray array(String method, String path, String body, int status) throws Exception {
        var response = send(method, path, body);
        assertEquals(status, response.statusCode(), response.body());
        return JsonParser.parseString(response.body()).getAsJsonArray();
    }

    private HttpResponse<String> send(String method, String path, String body) throws Exception {
        return CLIENT.send(request(method, path, body, Map.of()), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest request(String method, String path, String body, Map<String, String> headers) {
        var builder = HttpRequest.newBuilder(URI.create(server.url() + path));
        headers.forEach(builder::header);
        if (body == null) {
            return builder.method(method, HttpRequest.BodyPublishers.noBody()).build();
        }
        return builder.header("Content-Type", "application/json; charset=utf-8")
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build();
    }

    @Test
    void winterPostersLoadAndFinalDayCanBeBooked() throws Exception {
        for (String file : List.of("fog", "train", "rain", "stars", "books", "tide")) {
            var image = send("GET", "/images/" + file + ".webp", null);
            assertEquals(200, image.statusCode());
            assertEquals("image/webp", image.headers().firstValue("Content-Type").orElseThrow());
            assertTrue(image.body().startsWith("RIFF"));
        }
        var store = new SqliteCinemaStore(directory.resolve("web.db"));
        DemoSchedule.initialize(store, Clock.fixed(Instant.parse("2026-12-30T16:00:00Z"), ZoneOffset.UTC));
        assertEquals(9, array("GET", SHOWS + "?date=2026-12-31", null, 200).size());
        var filtered = array("GET", SHOWS + "?date=2026-12-31&movie=M9", null, 200);
        assertEquals(1, filtered.size());
        var show = filtered.get(0).getAsJsonObject();
        assertEquals("M9", show.get("movieId").getAsString());
        var order = object("POST", BOOK, requestFor(show, "A1", "A2"), 201);
        assertEquals("潮汐之間", order.get("movie").getAsString());
        assertEquals(2, object("GET", showPath(show), null, 200).getAsJsonArray("sold").size());
    }
}
