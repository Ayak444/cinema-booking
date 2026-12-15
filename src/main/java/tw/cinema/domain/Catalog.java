package tw.cinema.domain;

import java.util.ArrayList;
import java.util.List;

public final class Catalog {
    public record Movie(String id, String title, int minutes) {
        @Override
        public String toString() {
            return title + " · " + minutes + " 分鐘";
        }
    }

    public record Room(String id, String name, int rows, int columns) {
        public List<String> seats() {
            var seats = new ArrayList<String>(rows * columns);
            for (int row = 0; row < rows; row++) {
                for (int column = 1; column <= columns; column++) {
                    seats.add(Character.toString('A' + row) + column);
                }
            }
            return List.copyOf(seats);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    public static final List<Movie> MOVIES = List.of(
            new Movie("M1", "海岸以北", 110),
            new Movie("M2", "時間之外", 125),
            new Movie("M3", "夏日回信", 95),
            new Movie("M4", "霧林深處", 108),
            new Movie("M5", "雪國慢車", 116),
            new Movie("M6", "夜雨未央", 102),
            new Movie("M7", "星光彼岸", 119),
            new Movie("M8", "第七頁", 98),
            new Movie("M9", "潮汐之間", 112));
    public static final List<Room> ROOMS = List.of(
            new Room("H1", "一號廳", 5, 10),
            new Room("H2", "二號廳", 4, 8));

    private Catalog() {
    }

    public static Movie movie(String id) {
        return MOVIES.stream().filter(movie -> movie.id().equals(id)).findFirst()
                .orElseThrow(() -> new CinemaRuleException("查無這部電影。"));
    }

    public static Room room(String id) {
        return ROOMS.stream().filter(room -> room.id().equals(id)).findFirst()
                .orElseThrow(() -> new CinemaRuleException("查無這間影廳。"));
    }
}
