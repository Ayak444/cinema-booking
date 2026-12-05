package tw.cinema.ui;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.cinema.domain.Catalog;
import tw.cinema.domain.CinemaRuleException;
import tw.cinema.domain.CinemaTime;
import tw.cinema.domain.Order;
import tw.cinema.domain.Showtime;
import tw.cinema.domain.Ticket;
import tw.cinema.service.BookingService;
import tw.cinema.service.ShowtimeService;
import tw.cinema.storage.SqliteCinemaStore;

import javax.swing.SwingUtilities;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class CinemaPanelsTest {
    @TempDir
    Path directory;
    private final LocalDateTime start = LocalDateTime.parse("2026-12-08T11:59");
    private final Clock clock = Clock.fixed(CinemaTime.instant(start.minusHours(2)), CinemaTime.ZONE);
    private SqliteCinemaStore store;
    private ShowtimeService showtimes;
    private BookingService booking;
    private Showtime show;

    @BeforeEach
    void setup() {
        store = new SqliteCinemaStore(directory.resolve("test.db"));
        showtimes = new ShowtimeService(store, clock);
        booking = new BookingService(store, clock);
        show = showtimes.schedule("M1", "H1", start);
    }

    @Test
    void browseFilterOpenSeatsAndSchedule() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var picked = new AtomicReference<Showtime.Availability>();
            var screen = new ShowtimesPanel(showtimes, start.toLocalDate(), picked::set, ignored -> false);
            assertEquals(1, screen.table.getRowCount());
            assertEquals("售票中", screen.table.getValueAt(0, 4));
            screen.choose.doClick(0);
            assertTrue(screen.status.getText().contains("請先"));
            screen.table.setRowSelectionInterval(0, 0);
            screen.choose.doClick(0);
            assertEquals(show, picked.get().showtime());
            screen.movieFilter.setSelectedItem(Catalog.MOVIES.get(1));
            screen.search.doClick(0);
            assertEquals(0, screen.table.getRowCount());
            screen.date.setText("2026-02-30");
            screen.date.postActionEvent();
            assertTrue(screen.status.getText().contains("有效的日期"));
            screen.start.setText("2026-12-08 25:00");
            screen.schedule.doClick(0);
            assertTrue(screen.status.getText().contains("有效的日期與時間"));
            screen.start.setText("2026-12-08 12:00");
            screen.schedule.doClick(0);
            assertTrue(screen.status.getText().contains("已有其他場次"));
            screen.room.setSelectedIndex(1);
            screen.schedule.doClick(0);
            assertEquals(2, screen.table.getRowCount());
            assertTrue(screen.status.getText().contains("已新增"));
        });
    }

    @Test
    void soldOutShowDisappearsFromBookableFilter() throws Exception {
        var room = Catalog.room(show.roomId());
        var seats = room.seats();
        for (int index = 0; index < seats.size(); index += BookingService.MAX_SEATS) {
            var batch = seats.subList(index, Math.min(index + BookingService.MAX_SEATS, seats.size()));
            booking.book(show.id(), batch.stream().map(CinemaPanelsTest::adult).toList());
        }
        SwingUtilities.invokeAndWait(() -> {
            var screen = new ShowtimesPanel(showtimes, start.toLocalDate(), ignored -> fail(), ignored -> false);
            assertEquals("已售完", screen.table.getValueAt(0, 4));
            screen.onlyOpen.setSelected(true);
            screen.search.doClick(0);
            assertEquals(0, screen.table.getRowCount());
        });
    }

    @Test
    void soldOutShowDisablesPricePreview() throws Exception {
        var allSeats = java.util.Set.copyOf(Catalog.room(show.roomId()).seats());
        SwingUtilities.invokeAndWait(() -> {
            var checkout = new BookingPanel(booking, showtimes, ignored -> fail());
            checkout.open(new Showtime.Availability(show, allSeats, true));
            assertFalse(checkout.quote.isEnabled());
        });
    }

    @Test
    void startedShowRendersClosedSeats() throws Exception {
        var closed = new ShowtimeService(store, Clock.fixed(show.start(), CinemaTime.ZONE));
        SwingUtilities.invokeAndWait(() -> {
            var list = new ShowtimesPanel(closed, start.toLocalDate(), ignored -> fail(), ignored -> false);
            assertEquals("已開演", list.table.getValueAt(0, 4));
            var checkout = new BookingPanel(booking, closed, ignored -> fail());
            checkout.open(closed.availability(show.id()));
            assertFalse(checkout.quote.isEnabled());
            assertFalse(checkout.seatButtons.get("A1").isEnabled());
        });
    }

    @Test
    void quoteAndBookMixedTicketsUpdatesSeatMapAndReceipt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var booked = new AtomicReference<Order>();
            var checkout = new BookingPanel(booking, showtimes, booked::set);
            assertFalse(checkout.confirm.isEnabled());
            checkout.open(showtimes.availability(show.id()));
            checkout.quote.doClick(0);
            assertTrue(checkout.status.getText().contains("1 至 6"));
            checkout.seatButtons.get("A1").doClick(0);
            checkout.seatButtons.get("A2").doClick(0);
            checkout.quote.doClick(0);
            assertTrue(checkout.confirm.isEnabled());
            checkout.selected.get("A2").setSelectedItem(Ticket.Type.STUDENT);
            assertFalse(checkout.confirm.isEnabled());
            checkout.quote.doClick(0);
            assertTrue(checkout.priceDetails.getText().contains("NT$ 520"));
            checkout.confirm.doClick(0);
            assertEquals(520, booked.get().quote().total());
            assertFalse(checkout.seatButtons.get("A1").isEnabled());
            assertFalse(checkout.seatButtons.get("A2").isEnabled());
            assertTrue(checkout.seatButtons.get("A3").isEnabled());
        });
    }

    @Test
    void selectionLimitRejectsSeventhToggleAndAllowsDeselect() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var checkout = new BookingPanel(booking, showtimes, ignored -> fail());
            checkout.open(showtimes.availability(show.id()));
            for (int number = 1; number <= 7; number++) {
                checkout.seatButtons.get("A" + number).doClick(0);
            }
            assertEquals(6, checkout.selected.size());
            assertFalse(checkout.seatButtons.get("A7").isSelected());
            checkout.seatButtons.get("A2").doClick(0);
            checkout.seatButtons.get("A7").doClick(0);
            assertTrue(checkout.selected.containsKey("A7"));
            assertFalse(checkout.selected.containsKey("A2"));
        });
    }

    @Test
    void staleBookingRejectsConflictAndRefreshShowsCurrentSeats() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var checkout = new BookingPanel(booking, showtimes, ignored -> fail());
            checkout.open(showtimes.availability(show.id()));
            checkout.seatButtons.get("A1").doClick(0);
            checkout.quote.doClick(0);
            booking.book(show.id(), List.of(adult("A1")));
            checkout.confirm.doClick(0);
            assertTrue(checkout.status.getText().contains("已售出"));
            assertFalse(checkout.confirm.isEnabled());
            checkout.refresh.doClick(0);
            assertFalse(checkout.seatButtons.get("A1").isEnabled());
        });
    }

    @Test
    void unsuccessfulRequoteClearsOldPriceAndDisablesConfirmation() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var checkout = new BookingPanel(booking, showtimes, ignored -> fail());
            checkout.open(showtimes.availability(show.id()));
            checkout.seatButtons.get("A1").doClick(0);
            checkout.quote.doClick(0);
            booking.book(show.id(), List.of(adult("A1")));
            checkout.quote.doClick(0);
            assertTrue(checkout.status.getText().contains("已售出"));
            assertFalse(checkout.confirm.isEnabled());
            assertTrue(checkout.priceDetails.getText().isEmpty());
        });
    }

    @Test
    void searchesAndCancelsOrderWithConfirmationAndStatusFilter() throws Exception {
        var order = booking.book(show.id(), List.of(adult("A1")));
        SwingUtilities.invokeAndWait(() -> {
            var approve = new AtomicBoolean();
            var orders = new OrdersPanel(booking, start.toLocalDate(), ignored -> approve.get());
            orders.showBooked(order);
            assertTrue(orders.status.getText().contains("訂票成功"));
            orders.cancel.doClick(0);
            assertEquals(Order.Status.CONFIRMED, booking.order(order.id()).status());
            orders.id.setText("1-1-1-1-1");
            orders.find.doClick(0);
            assertTrue(orders.status.getText().contains("完整的訂單編號"));
            orders.id.setText("not a UUID");
            orders.find.doClick(0);
            assertFalse(orders.cancel.isEnabled());
            orders.id.setText(UUID.randomUUID().toString());
            orders.find.doClick(0);
            assertTrue(orders.status.getText().contains("查無"));
            orders.id.setText(order.id().toString().toUpperCase(java.util.Locale.ROOT));
            orders.id.postActionEvent();
            assertTrue(orders.details.getText().contains("NT$ 270"));
            orders.table.setRowSelectionInterval(0, 0);
            approve.set(true);
            orders.cancel.doClick(0);
            assertTrue(orders.details.getText().contains("已取消"));
            orders.filter.setSelectedItem(Order.Status.CONFIRMED);
            assertEquals(0, orders.table.getRowCount());
            orders.filter.setSelectedItem(Order.Status.CANCELLED);
            assertEquals(1, orders.table.getRowCount());
            orders.list.doClick(0);
            assertEquals(1, orders.table.getRowCount());
        });
    }

    @Test
    void selectingRowUpdatesOrderNumberField() throws Exception {
        var order = booking.book(show.id(), List.of(adult("A1")));
        SwingUtilities.invokeAndWait(() -> {
            var orders = new OrdersPanel(booking, start.toLocalDate(), ignored -> fail());
            orders.table.setRowSelectionInterval(0, 0);
            assertEquals(order.id().toString(), orders.id.getText());
        });
    }

    @Test
    void directLookupShowsMovieRoomAndStartInReceipt() throws Exception {
        var order = booking.book(show.id(), List.of(adult("A1")));
        SwingUtilities.invokeAndWait(() -> {
            var orders = new OrdersPanel(booking, start.toLocalDate(), ignored -> fail());
            orders.id.setText(order.id().toString());
            orders.find.doClick(0);
            assertTrue(orders.details.getText().contains("海岸以北"));
            assertTrue(orders.details.getText().contains("一號廳"));
            assertTrue(orders.details.getText().contains("2026-12-08 11:59"));
        });
    }

    @Test
    void lookupPastCancellationDeadlineDisablesCancelButton() throws Exception {
        var order = booking.book(show.id(), List.of(adult("A1")));
        var late = new BookingService(store, Clock.fixed(show.cancellationDeadline().plusNanos(1), CinemaTime.ZONE));
        SwingUtilities.invokeAndWait(() -> {
            var orders = new OrdersPanel(late, start.toLocalDate(), ignored -> fail());
            orders.id.setText(order.id().toString());
            orders.find.doClick(0);
            assertTrue(orders.details.getText().contains("已確認"));
            assertFalse(orders.cancel.isEnabled());
        });
    }

    @Test
    void committedBookingStillShowsReceiptIfNextAvailabilityReadFails() throws Exception {
        var disrupted = new tw.cinema.storage.CinemaStore() {
            private boolean committed;

            @Override
            public <T> T read(java.util.function.Function<Reader, T> work) {
                if (committed) {
                    throw new tw.cinema.storage.StorageException(new java.sql.SQLException("測試讀取錯誤"));
                }
                return store.read(work);
            }

            @Override
            public <T> T write(java.util.function.Function<Writer, T> work) {
                T result = store.write(work);
                committed = true;
                return result;
            }
        };
        var fragileShowtimes = new ShowtimeService(disrupted, clock);
        var fragileBooking = new BookingService(disrupted, clock);
        SwingUtilities.invokeAndWait(() -> {
            var booked = new AtomicReference<Order>();
            var checkout = new BookingPanel(fragileBooking, fragileShowtimes, booked::set);
            checkout.open(fragileShowtimes.availability(show.id()));
            checkout.seatButtons.get("A1").doClick(0);
            checkout.quote.doClick(0);
            checkout.confirm.doClick(0);
            assertNotNull(booked.get());
            assertEquals(booked.get(), booking.order(booked.get().id()));
        });
    }

    @Test
    void dateTextRejectsExtendedAndUnsignedYear() {
        assertThrows(CinemaRuleException.class, () -> Ui.date("+10000-12-08"));
        assertThrows(CinemaRuleException.class, () -> Ui.dateTime("+10000-12-08 11:59"));
    }

    @Test
    void reschedulesAndWithdrawsSelectedScreening() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var approve = new AtomicBoolean();
            var screen = new ShowtimesPanel(showtimes, start.toLocalDate(), ignored -> fail(), ignored -> approve.get());
            screen.change.doClick(0);
            assertTrue(screen.status.getText().contains("選擇"));
            screen.table.setRowSelectionInterval(0, 0);
            assertEquals(CinemaTime.display(show.start()), screen.start.getText());
            screen.start.setText("2026-12-08 14:00");
            screen.change.doClick(0);
            assertTrue(screen.status.getText().contains("已更新"));
            screen.table.setRowSelectionInterval(0, 0);
            screen.remove.doClick(0);
            assertEquals(1, screen.table.getRowCount());
            approve.set(true);
            screen.remove.doClick(0);
            assertEquals(0, screen.table.getRowCount());
        });
    }

    @Test
    void selectingRecommendedSeatsReplacesExistingSelectionAndClearsPrice() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var checkout = new BookingPanel(booking, showtimes, ignored -> fail());
            checkout.open(showtimes.availability(show.id()));
            checkout.seatButtons.get("A1").doClick(0);
            checkout.quote.doClick(0);
            assertTrue(checkout.confirm.isEnabled());
            checkout.partySize.setValue(2);
            checkout.recommend.doClick(0);
            assertEquals(List.of("C5", "C6"), List.copyOf(checkout.selected.keySet()));
            assertFalse(checkout.confirm.isEnabled());
        });
    }

    @Test
    void calculatesDailySalesAndRejectsInvalidDate() throws Exception {
        booking.book(show.id(), List.of(adult("A1")));
        SwingUtilities.invokeAndWait(() -> {
            var orders = new OrdersPanel(booking, start.toLocalDate(), ignored -> false);
            orders.summary.calculate.doClick(0);
            assertTrue(orders.summary.status.getText().contains("NT$ 270"));
            orders.summary.date.setText("2026-02-31");
            orders.summary.date.postActionEvent();
            assertTrue(orders.summary.status.getText().contains("有效的日期"));
        });
    }

    @Test
    void combinedOrderStatusAndScreeningDateFiltersIncludeMidnight() throws Exception {
        booking.book(show.id(), List.of(adult("A1")));
        var cancelled = booking.book(show.id(), List.of(adult("A2")));
        booking.cancel(cancelled.id());
        var next = showtimes.schedule("M2", "H2", start.toLocalDate().plusDays(1).atStartOfDay());
        booking.book(next.id(), List.of(adult("A1")));
        SwingUtilities.invokeAndWait(() -> {
            var orders = new OrdersPanel(booking, start.toLocalDate(), ignored -> false);
            orders.through.setText(start.toLocalDate().toString());
            orders.list.doClick(0);
            assertEquals(2, orders.table.getRowCount());
            orders.filter.setSelectedItem(Order.Status.CONFIRMED);
            assertEquals(1, orders.table.getRowCount());
            orders.from.setText(next.start().atZone(CinemaTime.ZONE).toLocalDate().toString());
            orders.from.postActionEvent();
            assertTrue(orders.status.getText().contains("迄日"));
            orders.through.setText("");
            orders.through.postActionEvent();
            assertEquals(1, orders.table.getRowCount());
            assertEquals("時間之外", orders.table.getValueAt(0, 1));
        });
    }

    @Test
    void mainContentNavigatesBetweenScheduleCheckoutAndOrders() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var windowClock = Clock.offset(clock, java.time.Duration.ofDays(-1));
            var content = CinemaWindow.content(showtimes, booking, windowClock, order -> false, showtime -> false);
            var tabs = (javax.swing.JTabbedPane) ((java.awt.BorderLayout) content.getLayout())
                    .getLayoutComponent(java.awt.BorderLayout.CENTER);
            assertEquals(3, tabs.getTabCount());
            tabs.setSelectedIndex(1);
            assertEquals("選位與結帳", tabs.getTitleAt(tabs.getSelectedIndex()));
            tabs.setSelectedIndex(2);
            assertEquals("訂單", tabs.getTitleAt(tabs.getSelectedIndex()));
            tabs.setSelectedIndex(0);
            assertEquals("場次", tabs.getTitleAt(tabs.getSelectedIndex()));
        });
    }

    private static Ticket.Selection adult(String seat) {
        return new Ticket.Selection(seat, Ticket.Type.ADULT);
    }
}
