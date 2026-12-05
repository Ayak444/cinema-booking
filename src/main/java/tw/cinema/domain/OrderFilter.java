package tw.cinema.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

public record OrderFilter(Optional<Order.Status> status, Optional<LocalDate> from, Optional<LocalDate> through) {
    public OrderFilter {
        if (from.isPresent() && through.isPresent() && through.get().isBefore(from.get())) {
            throw new CinemaRuleException("放映日期迄日必須等於或晚於起日。");
        }
    }

    public Optional<Instant> startsOnOrAfter() {
        return from.map(day -> CinemaTime.instant(day.atStartOfDay()));
    }

    public Optional<Instant> startsBefore() {
        return through.map(day -> CinemaTime.instant(day.plusDays(1).atStartOfDay()));
    }
}
