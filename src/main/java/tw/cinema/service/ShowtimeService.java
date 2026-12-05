package tw.cinema.service;

import tw.cinema.domain.Catalog;
import tw.cinema.domain.CinemaRuleException;
import tw.cinema.domain.CinemaTime;
import tw.cinema.domain.Showtime;
import tw.cinema.storage.CinemaStore;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class ShowtimeService {
    private final CinemaStore store;
    private final Clock clock;

    public ShowtimeService(CinemaStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    public Showtime schedule(String movieId, String roomId, LocalDateTime startTime) {
        var candidate = screening(UUID.randomUUID(), movieId, roomId, startTime);
        return store.write(session -> {
            verifySchedule(session, candidate);
            session.addShowtime(candidate);
            return candidate;
        });
    }

    public Showtime reschedule(UUID id, String movieId, String roomId, LocalDateTime startTime) {
        var candidate = screening(id, movieId, roomId, startTime);
        return store.write(session -> {
            requireEditable(session, id);
            verifySchedule(session, candidate);
            session.updateShowtime(candidate);
            return candidate;
        });
    }

    public void remove(UUID id) {
        store.write(session -> {
            requireEditable(session, id);
            session.deleteShowtime(id);
            return null;
        });
    }

    private static Showtime screening(UUID id, String movieId, String roomId, LocalDateTime startTime) {
        var movie = Catalog.movie(movieId);
        var room = Catalog.room(roomId);
        if (startTime.getSecond() != 0 || startTime.getNano() != 0) {
            throw new CinemaRuleException("開演時間請設定到分鐘。");
        }
        var start = CinemaTime.instant(startTime);
        return new Showtime(id, movie.id(), room.id(), start, start.plus(movie.minutes(), ChronoUnit.MINUTES));
    }

    private void verifySchedule(CinemaStore.Reader session, Showtime show) {
        if (!show.isOpen(clock.instant())) {
            throw new CinemaRuleException("新場次的開演時間必須晚於目前時間。");
        }
        boolean conflict = session.roomShowtimes(show.roomId()).stream()
                .filter(existing -> !existing.id().equals(show.id()))
                .anyMatch(show::overlaps);
        if (conflict) {
            throw new CinemaRuleException("這個影廳在該放映時段已有其他場次。");
        }
    }

    private void requireEditable(CinemaStore.Reader session, UUID id) {
        if (!find(session, id).isOpen(clock.instant())) {
            throw new CinemaRuleException("已開演的場次不可調整。");
        }
        if (session.hasOrders(id)) {
            throw new CinemaRuleException("此場次已有訂單紀錄，不可調整。");
        }
    }

    public List<Showtime.Availability> search(LocalDate day, Optional<String> movieId, boolean onlyOpen) {
        var from = CinemaTime.instant(day.atStartOfDay());
        var until = CinemaTime.instant(day.plusDays(1).atStartOfDay());
        return store.read(session -> {
            var now = clock.instant();
            return session.showtimes(from, until).stream()
                    .filter(show -> movieId.isEmpty() || movieId.get().equals(show.movieId()))
                    .map(show -> new Showtime.Availability(show, session.soldSeats(show.id()), show.isOpen(now)))
                    .filter(availability -> !onlyOpen || (availability.open() && availability.remaining() > 0))
                    .toList();
        });
    }

    public List<String> recommend(Showtime.Availability availability, int count) {
        return SeatRecommendation.find(availability, count);
    }

    public Showtime.Availability availability(UUID id) {
        return store.read(session -> {
            var show = find(session, id);
            return new Showtime.Availability(show, session.soldSeats(id), show.isOpen(clock.instant()));
        });
    }

    static Showtime find(CinemaStore.Reader session, UUID id) {
        return session.showtime(id).orElseThrow(() -> new CinemaRuleException("查無此場次。"));
    }
}
