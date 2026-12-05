package tw.cinema.domain;

import java.time.LocalDate;
import java.util.List;

public record DailySales(LocalDate date, int confirmedOrders, int cancelledOrders, int confirmedTickets,
                         long listPrice, long discount, long revenue) {
    public static DailySales forDay(LocalDate date, List<Order> orders) {
        int confirmed = 0;
        int cancelled = 0;
        int tickets = 0;
        long subtotal = 0;
        long discounts = 0;
        for (var order : orders) {
            if (order.status() == Order.Status.CANCELLED) {
                cancelled++;
            } else {
                confirmed++;
                tickets += order.quote().tickets().size();
                subtotal += order.quote().subtotal();
                discounts += order.quote().discount();
            }
        }
        return new DailySales(date, confirmed, cancelled, tickets, subtotal, discounts, subtotal - discounts);
    }
}
