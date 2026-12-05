package tw.cinema.service;

import tw.cinema.domain.Catalog;
import tw.cinema.domain.CinemaTime;
import tw.cinema.domain.Showtime;
import tw.cinema.storage.CinemaStore;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

public final class DemoSchedule {
    private DemoSchedule() {
    }

    public static void initialize(CinemaStore store, Clock clock) {
        var tomorrow = CinemaTime.today(clock).plusDays(1);
        store.write(session -> {
            if (!session.showtimes(CinemaTime.instant(tomorrow.atStartOfDay()),
                    CinemaTime.instant(tomorrow.plusDays(1).atStartOfDay())).isEmpty()) {
                return null;
            }
            add(session, "M1", "H1", tomorrow.atTime(LocalTime.of(10, 30)));
            add(session, "M2", "H1", tomorrow.atTime(LocalTime.of(14, 0)));
            add(session, "M3", "H2", tomorrow.atTime(LocalTime.of(19, 0)));
            return null;
        });
    }

    private static void add(CinemaStore.Writer session, String movie, String room, LocalDateTime time) {
        int duration = Catalog.movie(movie).minutes();
        var start = CinemaTime.instant(time);
        var show = new Showtime(UUID.randomUUID(), movie, room, start, start.plus(duration, ChronoUnit.MINUTES));
        if (session.roomShowtimes(room).stream().noneMatch(show::overlaps)) {
            session.addShowtime(show);
        }
    }
}
