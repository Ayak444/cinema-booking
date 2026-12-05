package tw.cinema.ui;

import tw.cinema.domain.DailySales;
import tw.cinema.service.BookingService;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.time.LocalDate;

final class SalesSummaryPanel {
    final JPanel panel = new JPanel(new BorderLayout());
    final JTextField date = new JTextField(10);
    final JLabel status = new JLabel(" ");
    final JButton calculate = new JButton("查詢場次日報");

    SalesSummaryPanel(BookingService booking, LocalDate today) {
        panel.setOpaque(false);
        date.setText(today.toString());
        var controls = Ui.bar();
        controls.add(new JLabel("放映日期"));
        controls.add(date);
        controls.add(calculate);
        panel.add(controls, BorderLayout.WEST);
        panel.add(status, BorderLayout.CENTER);
        calculate.addActionListener(event -> Ui.action(status, () -> refresh(booking)));
        date.addActionListener(event -> calculate.doClick(0));
    }

    private void refresh(BookingService booking) {
        var report = booking.dailySales(Ui.date(date.getText()));
        Ui.message(status, describe(report));
    }

    private static String describe(DailySales report) {
        return "已確認 " + report.confirmedOrders() + " 筆 · 已取消 " + report.cancelledOrders()
                + " 筆 · 售出 " + report.confirmedTickets() + " 席 · 應收 NT$ " + report.revenue();
    }

    void invalidate() {
        Ui.message(status, " ");
    }
}
