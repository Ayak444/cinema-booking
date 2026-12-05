package tw.cinema.ui;

import tw.cinema.domain.Catalog;
import tw.cinema.domain.CinemaTime;
import tw.cinema.domain.Order;
import tw.cinema.domain.OrderFilter;
import tw.cinema.service.BookingService;

import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

final class OrdersPanel {
    final JPanel panel = Ui.page();
    final JComboBox<Object> filter = new JComboBox<>();
    final JTextField id = new JTextField(30);
    final JButton find = new JButton("查詢編號");
    final JButton list = new JButton("查詢清單");
    final JTextField from = new JTextField(10);
    final JTextField through = new JTextField(10);
    final JButton cancel = new JButton("取消整筆訂單");
    final javax.swing.JTable table = Ui.table("訂單編號", "電影", "場次", "狀態", "金額");
    final JTextArea details = new JTextArea(10, 20);
    final JLabel status = new JLabel(" ");
    private final BookingService service;
    final SalesSummaryPanel summary;
    private List<Order> results = List.of();
    private Order active;

    OrdersPanel(BookingService service, LocalDate today, Predicate<Order> confirmCancel) {
        this.service = service;
        summary = new SalesSummaryPanel(service, today);
        filter.addItem("全部狀態");
        for (var state : Order.Status.values()) {
            filter.addItem(state);
        }
        var header = new JPanel();
        header.setOpaque(false);
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        header.add(Ui.heading("訂單管理"));
        var controls = Ui.bar();
        controls.add(new JLabel("訂單編號"));
        controls.add(id);
        controls.add(find);
        header.add(controls);

        var criteria = Ui.bar();
        criteria.add(new JLabel("放映日期"));
        criteria.add(from);
        criteria.add(new JLabel("至"));
        criteria.add(through);
        criteria.add(filter);
        criteria.add(list);
        header.add(criteria);

        var footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        var actions = Ui.bar();
        actions.add(cancel);
        actions.add(status);
        details.setEditable(false);
        footer.add(summary.panel, BorderLayout.NORTH);
        footer.add(Ui.scroll(details), BorderLayout.CENTER);
        footer.add(actions, BorderLayout.SOUTH);
        panel.add(header, BorderLayout.NORTH);
        panel.add(Ui.scroll(table), BorderLayout.CENTER);
        panel.add(footer, BorderLayout.SOUTH);

        find.addActionListener(event -> findById());
        id.addActionListener(event -> findById());
        list.addActionListener(event -> refresh());
        filter.addActionListener(event -> refresh());
        from.addActionListener(event -> refresh());
        through.addActionListener(event -> refresh());
        cancel.addActionListener(event -> Ui.action(status, () -> cancelSelected(confirmCancel)));
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting() && table.getSelectedRow() >= 0) {
                select(results.get(table.getSelectedRow()));
            }
        });
        table.getColumnModel().getColumn(0).setPreferredWidth(260);
        refresh();
    }

    void showBooked(Order order) {
        Ui.action(status, () -> {
            from.setText("");
            through.setText("");
            filter.setSelectedIndex(0);
            try {
                loadList();
                Ui.message(status, "訂票成功。");
            } finally {
                select(order);
            }
        });
    }

    private void cancelSelected(Predicate<Order> confirmCancel) {
        if (confirmCancel.test(active)) {
            var cancelled = service.cancel(active.id());
            try {
                loadList();
                Ui.message(status, "訂單已取消，座位已釋出。");
            } finally {
                select(cancelled);
            }
        }
    }

    private void findById() {
        Ui.action(status, () -> {
            table.clearSelection();
            clearDetails();
            select(service.order(Ui.orderId(id.getText())));
        });
    }

    void refresh() {
        Ui.action(status, this::loadList);
    }

    private void loadList() {
        summary.invalidate();
        clearDetails();
        Ui.rows(table).setRowCount(0);
        results = List.of();
        results = service.orders(orderFilter());
        for (var order : results) {
            Ui.rows(table).addRow(new Object[]{order.id(), Catalog.movie(order.showtime().movieId()).title(),
                    CinemaTime.display(order.showtime().start()), order.status(), Ui.money(order.quote().total())});
        }
        Ui.message(status, results.size() + " 筆訂單");
    }

    private OrderFilter orderFilter() {
        var selected = filter.getSelectedItem();
        var state = selected instanceof Order.Status value ? Optional.of(value) : Optional.<Order.Status>empty();
        return new OrderFilter(state, parseOptionalDate(from), parseOptionalDate(through));
    }

    private static Optional<LocalDate> parseOptionalDate(JTextField field) {
        return field.getText().isBlank() ? Optional.empty() : Optional.of(Ui.date(field.getText()));
    }

    private void select(Order order) {
        active = order;
        id.setText(order.id().toString());
        details.setText(Ui.receipt(order));
        details.setCaretPosition(0);
        cancel.setEnabled(service.canCancel(order));
    }

    private void clearDetails() {
        active = null;
        details.setText("");
        cancel.setEnabled(false);
    }
}
