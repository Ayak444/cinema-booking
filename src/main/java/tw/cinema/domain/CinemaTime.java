package tw.cinema.domain;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.time.format.ResolverStyle;

public final class CinemaTime {
    public static final ZoneId ZONE = ZoneId.of("Asia/Taipei");
    public static final DateTimeFormatter DATE = new DateTimeFormatterBuilder()
            .appendValue(ChronoField.YEAR, 4).appendPattern("-MM-dd").toFormatter()
            .withResolverStyle(ResolverStyle.STRICT);
    public static final DateTimeFormatter DATE_TIME =
            new DateTimeFormatterBuilder().append(DATE).appendPattern(" HH:mm").toFormatter()
                    .withResolverStyle(ResolverStyle.STRICT);

    private CinemaTime() {
    }

    public static LocalDate today(Clock clock) {
        return local(clock.instant()).toLocalDate();
    }

    public static Instant instant(LocalDateTime time) {
        return time.atZone(ZONE).toInstant();
    }

    public static LocalDateTime local(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZONE);
    }

    public static String display(Instant instant) {
        return DATE_TIME.format(local(instant));
    }
}
