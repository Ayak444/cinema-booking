package tw.cinema.service;

import tw.cinema.domain.CinemaTime;
import tw.cinema.domain.Quote;
import tw.cinema.domain.Showtime;
import tw.cinema.domain.Ticket;

import java.time.LocalTime;
import java.util.List;

final class Pricing {
    private static final LocalTime EARLY_CUTOFF = LocalTime.NOON;
    private static final int EARLY_DISCOUNT = 30;

    private Pricing() {
    }

    static Quote quote(Showtime showtime, List<Ticket.Selection> choices) {
        boolean early = CinemaTime.local(showtime.start()).toLocalTime().isBefore(EARLY_CUTOFF);
        return new Quote(choices.stream().map(choice -> {
            int discount = early && choice.type() == Ticket.Type.ADULT ? EARLY_DISCOUNT : 0;
            return new Ticket(choice.seat(), choice.type(), choice.type().basePrice(), discount);
        }).toList());
    }
}
