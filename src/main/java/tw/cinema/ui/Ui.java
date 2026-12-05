package tw.cinema.ui;

import tw.cinema.domain.Catalog;
import tw.cinema.domain.CinemaRuleException;
import tw.cinema.domain.CinemaTime;
import tw.cinema.domain.Order;
import tw.cinema.domain.Quote;
import tw.cinema.storage.StorageException;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.UUID;

final class Ui {
    static final Color INK = new Color(25, 39, 60);
    static final Color PAPER = new Color(248, 249, 253);
    static final Color ACCENT = new Color(35, 93, 152);
    private static final Color ERROR = new Color(155, 42, 48);

    private Ui() {
    }

    static JPanel page() {
        var panel = new JPanel(new BorderLayout(16, 12));
        panel.setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));
        panel.setBackground(PAPER);
        return panel;
    }

    static JPanel bar() {
        var panel = new JPanel(new FlowLayout(FlowLayout.LEADING, 10, 6));
        panel.setOpaque(false);
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        return panel;
    }

    static JLabel heading(String title) {
        var label = new JLabel(title);
        label.setForeground(INK);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        label.setFont(label.getFont().deriveFont(Font.BOLD, 19f));
        return label;
    }

    static JScrollPane scroll(Component content) {
        var scroll = new JScrollPane(content);
        if (content instanceof JTable table) {
            scroll.setColumnHeaderView(table.getTableHeader());
        }
        scroll.setBorder(BorderFactory.createLineBorder(new Color(210, 219, 232)));
        return scroll;
    }

    static JTable table(String... columns) {
        var model = new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        var table = new JTable(model);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(32);
        table.setFillsViewportHeight(true);
        return table;
    }

    static DefaultTableModel rows(JTable table) {
        return (DefaultTableModel) table.getModel();
    }

    static LocalDate date(String value) {
        try {
            return LocalDate.parse(value.strip(), CinemaTime.DATE);
        } catch (DateTimeParseException failure) {
            throw new CinemaRuleException("請輸入有效的日期，格式為 YYYY-MM-DD。");
        }
    }

    static LocalDateTime dateTime(String value) {
        try {
            return LocalDateTime.parse(value.strip(), CinemaTime.DATE_TIME);
        } catch (DateTimeParseException failure) {
            throw new CinemaRuleException("請輸入有效的日期與時間，格式為 YYYY-MM-DD HH:mm。");
        }
    }

    static UUID orderId(String value) {
        String id = value.strip();
        try {
            UUID parsed = UUID.fromString(id);
            if (parsed.toString().equalsIgnoreCase(id)) {
                return parsed;
            }
        } catch (IllegalArgumentException invalidId) {
            throw new CinemaRuleException("請輸入完整的訂單編號。");
        }
        throw new CinemaRuleException("請輸入完整的訂單編號。");
    }

    static void action(JLabel status, Runnable work) {
        try {
            message(status, " ");
            work.run();
        } catch (CinemaRuleException | StorageException failure) {
            status.setForeground(ERROR);
            status.setText(failure.getMessage());
        }
    }

    static void message(JLabel status, String text) {
        status.setForeground(ACCENT);
        status.setText(text);
    }

    static String money(int amount) {
        return "NT$ " + amount;
    }

    static String prices(Quote quote) {
        var text = new StringBuilder();
        for (var ticket : quote.tickets()) {
            text.append(ticket.seat()).append("  ").append(ticket.type())
                    .append("  ").append(money(ticket.price())).append('\n');
        }
        return text.append("\n小計  ").append(money(quote.subtotal()))
                .append("\n折扣  ").append(money(quote.discount()))
                .append("\n合計  ").append(money(quote.total())).toString();
    }

    static String receipt(Order order) {
        var show = order.showtime();
        return "訂單編號  " + order.id() + "\n"
                + "場次  " + Catalog.movie(show.movieId()).title() + " · "
                + Catalog.room(show.roomId()).name() + " · " + CinemaTime.display(show.start()) + "\n"
                + "狀態  " + order.status() + "\n"
                + "建立時間  " + CinemaTime.display(order.createdAt()) + "\n"
                + "取消期限  " + CinemaTime.display(order.showtime().cancellationDeadline()) + "\n\n"
                + prices(order.quote());
    }
}
