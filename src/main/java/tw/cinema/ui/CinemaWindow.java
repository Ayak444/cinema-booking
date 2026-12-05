package tw.cinema.ui;

import tw.cinema.domain.CinemaTime;
import tw.cinema.domain.Order;
import tw.cinema.domain.Showtime;
import tw.cinema.service.BookingService;
import tw.cinema.service.ShowtimeService;

import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.time.Clock;
import java.util.function.Predicate;

public final class CinemaWindow {
    private CinemaWindow() {
    }

    public static void show(ShowtimeService showtimes, BookingService booking, Clock clock) {
        var window = new JFrame("電影院訂票與訂單管理");
        window.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        window.setContentPane(content(showtimes, booking, clock,
                order -> confirm(window, "取消後會釋出這筆訂單的所有座位。確定取消？", "確認取消訂單"),
                show -> confirm(window, "確定撤下 " + CinemaTime.display(show.start()) + " 的場次？", "確認撤下場次")));
        window.setMinimumSize(new Dimension(900, 680));
        window.setSize(1040, 740);
        window.setLocationRelativeTo(null);
        window.setVisible(true);
    }

    private static boolean confirm(JFrame window, String text, String title) {
        return JOptionPane.showConfirmDialog(window, text, title, JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION;
    }

    static JPanel content(ShowtimeService showtimes, BookingService booking, Clock clock,
                          Predicate<Order> confirmCancellation, Predicate<Showtime> confirmRemoval) {
        var tabs = new JTabbedPane();
        var today = CinemaTime.today(clock);
        var orders = new OrdersPanel(booking, today, confirmCancellation);
        var checkout = new BookingPanel(booking, showtimes, order -> {
            tabs.setSelectedComponent(orders.panel);
            orders.showBooked(order);
        });
        var schedule = new ShowtimesPanel(showtimes, today.plusDays(1), show -> {
            checkout.open(show);
            tabs.setSelectedComponent(checkout.panel);
        }, confirmRemoval);
        tabs.addTab("場次", schedule.panel);
        tabs.addTab("選位與結帳", checkout.panel);
        tabs.addTab("訂單", orders.panel);
        tabs.addChangeListener(event -> {
            if (tabs.getSelectedComponent() == schedule.panel) {
                schedule.refresh();
            } else if (tabs.getSelectedComponent() == orders.panel) {
                orders.refresh();
            }
        });

        var banner = new JPanel(new BorderLayout());
        banner.setBackground(Ui.INK);
        banner.setBorder(BorderFactory.createEmptyBorder(18, 22, 18, 22));
        var heading = new JLabel("電影院訂票與訂單管理");
        heading.setForeground(Color.WHITE);
        heading.setFont(heading.getFont().deriveFont(Font.BOLD, 23f));
        banner.add(heading, BorderLayout.WEST);
        var content = new JPanel(new BorderLayout());
        content.add(banner, BorderLayout.NORTH);
        content.add(tabs, BorderLayout.CENTER);
        return content;
    }
}
