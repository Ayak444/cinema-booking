package tw.cinema.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record Showtime(UUID id, String movieId, String roomId, Instant start, Instant end) {
    public boolean isOpen(Instant now) {
        return now.isBefore(start);
    }

    public boolean overlaps(Showtime other) {
        return roomId.equals(other.roomId) && start.isBefore(other.end) && other.start.isBefore(end);
    }

    public Instant cancellationDeadline() {
        return start.minus(Duration.ofMinutes(30));
    }

    public record Availability(Showtime showtime, Set<String> sold, boolean open) {
        public Availability {
            sold = Set.copyOf(sold);
        }

        public int remaining() {
            return Catalog.room(showtime.roomId()).seats().size() - sold.size();
        }
    }
}
