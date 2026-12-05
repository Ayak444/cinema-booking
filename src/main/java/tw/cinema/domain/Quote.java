package tw.cinema.domain;

import java.util.List;

public record Quote(List<Ticket> tickets) {
    public Quote {
        tickets = List.copyOf(tickets);
    }

    public int subtotal() {
        return tickets.stream().mapToInt(Ticket::basePrice).sum();
    }

    public int discount() {
        return tickets.stream().mapToInt(Ticket::discount).sum();
    }

    public int total() {
        return subtotal() - discount();
    }
}
