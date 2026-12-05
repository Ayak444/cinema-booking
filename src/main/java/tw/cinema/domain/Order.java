package tw.cinema.domain;

import java.time.Instant;
import java.util.UUID;

public record Order(UUID id, Showtime showtime, Instant createdAt, Status status, Quote quote) {
    public enum Status {
        CONFIRMED("已確認"),
        CANCELLED("已取消");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }
}
