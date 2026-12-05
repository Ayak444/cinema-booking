package tw.cinema.service;

import tw.cinema.domain.Catalog;
import tw.cinema.domain.CinemaRuleException;
import tw.cinema.domain.Showtime;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

final class SeatRecommendation {
    private SeatRecommendation() {
    }

    static List<String> find(Showtime.Availability availability, int count) {
        if (count < 1 || count > BookingService.MAX_SEATS) {
            throw new CinemaRuleException("請選擇 1 至 6 席。");
        }
        if (!availability.open()) {
            throw new CinemaRuleException("此場次已開演。");
        }
        var room = Catalog.room(availability.showtime().roomId());
        var seats = room.seats();
        return groups(room, seats, availability.sold(), count).stream()
                .min(Comparator.comparingInt(Group::score))
                .map(Group::seats)
                .orElseThrow(() -> new CinemaRuleException("找不到符合人數的連座，請手動選位。"));
    }

    private static List<Group> groups(Catalog.Room room, List<String> seats, Set<String> sold, int count) {
        var groups = new ArrayList<Group>();
        for (int row = 0; row < room.rows(); row++) {
            for (int column = 0; column <= room.columns() - count; column++) {
                int first = row * room.columns() + column;
                var group = seats.subList(first, first + count);
                if (group.stream().noneMatch(sold::contains)) {
                    int rowDistance = Math.abs(2 * row - (room.rows() - 1));
                    int columnDistance = Math.abs(2 * column + count - room.columns());
                    groups.add(new Group(List.copyOf(group), rowDistance * room.columns() + columnDistance));
                }
            }
        }
        return groups;
    }

    private record Group(List<String> seats, int score) {
    }
}
