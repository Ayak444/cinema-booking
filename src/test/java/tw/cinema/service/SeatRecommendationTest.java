package tw.cinema.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tw.cinema.domain.Catalog;
import tw.cinema.domain.CinemaRuleException;
import tw.cinema.domain.Showtime;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SeatRecommendationTest {
    private final Showtime show = new Showtime(UUID.randomUUID(), "M1", "H1", Instant.EPOCH,
            Instant.EPOCH.plusSeconds(6600));

    @Test
    void centersGroupWithinSameRow() {
        var available = new Showtime.Availability(show, Set.of(), true);
        assertEquals(List.of("C5", "C6"), SeatRecommendation.find(available, 2));
        assertEquals(List.of("C3", "C4", "C5", "C6", "C7", "C8"), SeatRecommendation.find(available, 6));
        assertEquals(List.of("C5"), SeatRecommendation.find(available, 1));
    }

    @Test
    void avoidsSoldSeatsAndBreaksTiesTowardEarlierSeat() {
        var available = new Showtime.Availability(show, Set.of("C5", "C6"), true);
        assertEquals(List.of("C3", "C4"), SeatRecommendation.find(available, 2));
    }

    @Test
    void rowEndAndStartCannotBeJoinedAsNeighbors() {
        var sold = new HashSet<>(Catalog.room("H1").seats());
        sold.removeAll(List.of("A10", "B1"));
        var availability = new Showtime.Availability(show, sold, true);
        assertThrows(CinemaRuleException.class, () -> SeatRecommendation.find(availability, 2));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 7})
    void rejectsUnsupportedPartySizes(int count) {
        var availability = new Showtime.Availability(show, Set.of(), true);
        assertThrows(CinemaRuleException.class, () -> SeatRecommendation.find(availability, count));
    }

    @Test
    void closedShowtimeCannotRecommendSeats() {
        var availability = new Showtime.Availability(show, Set.of(), false);
        assertThrows(CinemaRuleException.class, () -> SeatRecommendation.find(availability, 2));
    }
}
