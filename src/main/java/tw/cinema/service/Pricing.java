package tw.cinema.service;

import tw.cinema.domain.CinemaTime;
import tw.cinema.domain.Quote;
import tw.cinema.domain.Showtime;
import tw.cinema.domain.Ticket;

import java.time.LocalTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

final class Pricing {
    private static final LocalTime EARLY_CUTOFF = LocalTime.NOON;
    private static final int EARLY_DISCOUNT = 30;

    private Pricing() {
    }

    static Quote quote(Showtime showtime, List<Ticket.Selection> choices) {
        var prices = seatPrices(showtime);
        return new Quote(choices.stream().map(choice -> new Ticket(choice.seat(), choice.type(),
                choice.type().basePrice(), choice.type().basePrice() - prices.get(choice.type()))).toList());
    }

    static Map<Ticket.Type, Integer> seatPrices(Showtime showtime) {
        boolean early = CinemaTime.local(showtime.start()).toLocalTime().isBefore(EARLY_CUTOFF);
        var prices = new EnumMap<Ticket.Type, Integer>(Ticket.Type.class);
        for (var type : Ticket.Type.values()) {
            int discount = early && type == Ticket.Type.ADULT ? EARLY_DISCOUNT : 0;
            prices.put(type, type.basePrice() - discount);
        }
        return prices;
    }
}
