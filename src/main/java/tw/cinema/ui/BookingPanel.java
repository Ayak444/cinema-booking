package tw.cinema.ui;

import tw.cinema.domain.Catalog;
import tw.cinema.domain.CinemaTime;
import tw.cinema.domain.Order;
import tw.cinema.domain.Showtime;
import tw.cinema.domain.Ticket;
import tw.cinema.service.BookingService;
import tw.cinema.service.ShowtimeService;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.JTextArea;
import javax.swing.JToggleButton;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

final class BookingPanel {
    final JPanel panel = Ui.page();
    final JLabel title = Ui.heading("請從場次查詢選擇場次");
    final JLabel status = new JLabel(" ");
    final JButton quote = new JButton("試算票價");
    final JButton confirm = new JButton("確認訂票");
    final JButton refresh = new JButton("更新座位");
    final JButton recommend = new JButton("推薦連座");
    final JSpinner partySize = new JSpinner(new SpinnerNumberModel(2, 1, BookingService.MAX_SEATS, 1));
    final JPanel grid = new JPanel();
    final JTextArea priceDetails = new JTextArea();
    final Map<String, JToggleButton> seatButtons = new LinkedHashMap<>();
    final Map<String, JComboBox<Ticket.Type>> selected = new LinkedHashMap<>();
    private final JPanel ticketTypes = new JPanel();
    private final BookingService booking;
    private Showtime.Availability availability;

    BookingPanel(BookingService booking, ShowtimeService showtimes, Consumer<Order> completed) {
        this.booking = booking;
        var seats = new JPanel(new BorderLayout(8, 12));
        seats.setOpaque(false);
        var screen = new JLabel("銀幕", JLabel.CENTER);
        screen.setOpaque(true);
        screen.setBackground(Ui.INK);
        screen.setForeground(Color.WHITE);
        screen.setBorder(BorderFactory.createEmptyBorder(8, 0, 8, 0));
        grid.setOpaque(false);
        seats.add(screen, BorderLayout.NORTH);
        seats.add(grid, BorderLayout.CENTER);
        seats.add(new JLabel("灰色為不可選座位 · 每筆最多 6 席"), BorderLayout.SOUTH);

        ticketTypes.setLayout(new BoxLayout(ticketTypes, BoxLayout.Y_AXIS));
        ticketTypes.setOpaque(false);
        var side = new JPanel(new BorderLayout(8, 8));
        side.setOpaque(false);
        side.setPreferredSize(new Dimension(255, 0));
        side.add(Ui.heading("所選座位與票種"), BorderLayout.NORTH);
        side.add(Ui.scroll(ticketTypes), BorderLayout.CENTER);
        priceDetails.setEditable(false);
        priceDetails.setRows(11);
        priceDetails.setFocusable(false);
        side.add(Ui.scroll(priceDetails), BorderLayout.SOUTH);

        var controls = Ui.bar();
        controls.add(refresh);
        controls.add(partySize);
        controls.add(recommend);
        controls.add(quote);
        controls.add(confirm);
        controls.add(status);
        panel.add(title, BorderLayout.NORTH);
        panel.add(seats, BorderLayout.CENTER);
        panel.add(side, BorderLayout.EAST);
        panel.add(controls, BorderLayout.SOUTH);

        invalidateQuote();
        quote.setEnabled(false);
        refresh.setEnabled(false);
        recommend.setEnabled(false);
        refresh.addActionListener(event -> Ui.action(status,
                () -> open(showtimes.availability(availability.showtime().id()))));
        recommend.addActionListener(event -> Ui.action(status, () -> recommend(showtimes)));
        quote.addActionListener(event -> Ui.action(status, this::calculate));
        confirm.addActionListener(event -> Ui.action(status, () -> confirmOrder(completed)));
    }

    void open(Showtime.Availability value) {
        availability = value;
        selected.clear();
        ticketTypes.removeAll();
        seatButtons.clear();
        grid.removeAll();
        var show = value.showtime();
        var room = Catalog.room(show.roomId());
        title.setText(Catalog.movie(show.movieId()).title() + "  ·  " + room.name() + "  ·  "
                + CinemaTime.display(show.start()));
        grid.setLayout(new GridLayout(room.rows(), room.columns(), 4, 5));
        for (String seat : room.seats()) {
            var button = new JToggleButton(seat);
            button.setMargin(new java.awt.Insets(4, 4, 4, 4));
            button.setEnabled(value.open() && !value.sold().contains(seat));
            button.addActionListener(event -> toggle(seat, button));
            seatButtons.put(seat, button);
            grid.add(button);
        }
        grid.revalidate();
        grid.repaint();
        ticketTypes.revalidate();
        ticketTypes.repaint();
        invalidateQuote();
        refresh.setEnabled(true);
        quote.setEnabled(value.open() && value.remaining() > 0);
        recommend.setEnabled(quote.isEnabled());
        Ui.message(status, value.open() ? "剩餘 " + value.remaining() + " 席" : "此場次已開演。");
    }

    private void recommend(ShowtimeService showtimes) {
        var latest = showtimes.availability(availability.showtime().id());
        var seats = showtimes.recommend(latest, (Integer) partySize.getValue());
        open(latest);
        for (var seat : seats) {
            seatButtons.get(seat).doClick(0);
        }
        Ui.message(status, "已選取推薦連座，可變更票種或手動調整。");
    }

    private void toggle(String seat, JToggleButton button) {
        if (button.isSelected()) {
            if (selected.size() >= BookingService.MAX_SEATS) {
                button.setSelected(false);
                Ui.message(status, "每筆最多選 6 席。");
                return;
            }
            var type = new JComboBox<>(Ticket.Type.values());
            type.addActionListener(event -> invalidateQuote());
            selected.put(seat, type);
        } else {
            selected.remove(seat);
        }
        ticketTypes.removeAll();
        selected.forEach((label, type) -> {
            var row = Ui.bar();
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height + 30));
            row.add(new JLabel(label));
            row.add(type);
            ticketTypes.add(row);
        });
        ticketTypes.revalidate();
        ticketTypes.repaint();
        invalidateQuote();
        Ui.message(status, "已選 " + selected.size() + " 席");
    }

    private List<Ticket.Selection> selections() {
        return selected.entrySet().stream()
                .map(entry -> new Ticket.Selection(entry.getKey(), entry.getValue().getItemAt(
                        entry.getValue().getSelectedIndex())))
                .toList();
    }

    private void calculate() {
        invalidateQuote();
        var result = booking.quote(availability.showtime(), selections());
        priceDetails.setText(Ui.prices(result));
        priceDetails.setCaretPosition(0);
        confirm.setEnabled(true);
    }

    private void confirmOrder(Consumer<Order> completed) {
        Order order;
        try {
            order = booking.book(availability.showtime(), selections());
        } finally {
            invalidateQuote();
        }
        var sold = new HashSet<>(availability.sold());
        order.quote().tickets().forEach(ticket -> sold.add(ticket.seat()));
        open(new Showtime.Availability(order.showtime(), sold, availability.open()));
        completed.accept(order);
    }

    private void invalidateQuote() {
        confirm.setEnabled(false);
        priceDetails.setText("");
    }
}
