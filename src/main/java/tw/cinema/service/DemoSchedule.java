package tw.cinema.service;

import tw.cinema.domain.CinemaTime;
import tw.cinema.storage.CinemaStore;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class DemoSchedule {
    private static final LocalDate OPENING = LocalDate.of(2026, 12, 15);
    private static final LocalDate LAST_DAY = LocalDate.of(2026, 12, 31);
    private static final List<String> WINTER_MOVIES = List.of("M4", "M5", "M6", "M7", "M8", "M9");

    private DemoSchedule() {
    }

    public static void initialize(CinemaStore store, Clock clock) {
        var now = clock.instant();
        var today = CinemaTime.local(now).toLocalDate();
        store.write(session -> {
            if (today.isBefore(OPENING) || today.isAfter(LAST_DAY)) {
                addDemoDay(session, today.plusDays(1), now);
            } else if (session.beginScheduleImport("winter-2026")) {
                // A single import preserves later withdrawals and rescheduling by staff.
                for (var day = today; !day.isAfter(LAST_DAY); day = day.plusDays(1)) {
                    addRegularShows(session, day, now);
                    addWinterShows(session, day, now);
                }
            }
            return null;
        });
    }

    private static void addDemoDay(CinemaStore.Writer session, LocalDate day, Instant now) {
        if (session.showtimes(CinemaTime.instant(day.atStartOfDay()),
                CinemaTime.instant(day.plusDays(1).atStartOfDay())).isEmpty()) {
            addRegularShows(session, day, now);
        }
    }

    private static void addRegularShows(CinemaStore.Writer session, LocalDate day, Instant now) {
        add(session, "M1", "H1", day, 10, 30, now);
        add(session, "M2", "H1", day, 14, 0, now);
        add(session, "M3", "H2", day, 19, 0, now);
    }

    private static void addWinterShows(CinemaStore.Writer session, LocalDate day, Instant now) {
        int offset = day.getDayOfMonth() - OPENING.getDayOfMonth();
        add(session, winterMovie(offset), "H2", day, 11, 0, now);
        add(session, winterMovie(offset + 1), "H2", day, 13, 30, now);
        add(session, winterMovie(offset + 2), "H2", day, 16, 5, now);
        add(session, winterMovie(offset + 3), "H1", day, 16, 35, now);
        add(session, winterMovie(offset + 4), "H1", day, 19, 0, now);
        add(session, winterMovie(offset + 5), "H1", day, 21, 20, now);
    }

    private static String winterMovie(int index) {
        return WINTER_MOVIES.get(index % WINTER_MOVIES.size());
    }

    private static void add(CinemaStore.Writer session, String movie, String room,
                            LocalDate day, int hour, int minute, Instant now) {
        var show = ShowtimeService.screening(UUID.randomUUID(), movie, room, day.atTime(hour, minute));
        if (show.isOpen(now) && session.roomShowtimes(room).stream().noneMatch(show::overlaps)) {
            session.addShowtime(show);
        }
    }
}
