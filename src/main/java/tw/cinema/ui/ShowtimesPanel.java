package tw.cinema.ui;

import tw.cinema.domain.Catalog;
import tw.cinema.domain.CinemaRuleException;
import tw.cinema.domain.CinemaTime;
import tw.cinema.domain.Showtime;
import tw.cinema.service.ShowtimeService;

import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;

final class ShowtimesPanel {
    private static final String ALL_MOVIES = "全部電影";
    final JPanel panel = Ui.page();
    final JTextField date;
    final JComboBox<Object> movieFilter = new JComboBox<>();
    final JCheckBox onlyOpen = new JCheckBox("僅顯示可訂場次");
    final javax.swing.JTable table = Ui.table("開演", "電影", "影廳", "剩餘座位", "狀態");
    final JLabel status = new JLabel(" ");
    final JButton search = new JButton("查詢");
    final JButton choose = new JButton("查看座位");
    final JButton schedule = new JButton("新增");
    final JButton change = new JButton("改期");
    final JButton remove = new JButton("撤下");
    final JTextField start;
    final JComboBox<Catalog.Movie> movie = new JComboBox<>(Catalog.MOVIES.toArray(Catalog.Movie[]::new));
    final JComboBox<Catalog.Room> room = new JComboBox<>(Catalog.ROOMS.toArray(Catalog.Room[]::new));
    private final ShowtimeService service;
    private List<Showtime.Availability> results = List.of();

    ShowtimesPanel(ShowtimeService service, LocalDate initialDate, Consumer<Showtime.Availability> openBooking,
                   Predicate<Showtime> confirmRemoval) {
        this.service = service;
        date = new JTextField(initialDate.toString(), 10);
        start = new JTextField(initialDate + " 17:00", 16);
        movieFilter.addItem(ALL_MOVIES);
        Catalog.MOVIES.forEach(movieFilter::addItem);

        var filter = Ui.bar();
        filter.add(new JLabel("日期"));
        filter.add(date);
        filter.add(movieFilter);
        filter.add(onlyOpen);
        filter.add(search);
        filter.add(choose);

        var form = Ui.bar();
        form.add(movie);
        form.add(room);
        form.add(new JLabel("開演時間"));
        form.add(start);
        form.add(schedule);
        form.add(change);
        form.add(remove);

        var header = new JPanel();
        header.setOpaque(false);
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        header.add(Ui.heading("場次查詢"));
        header.add(filter);

        var footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        footer.add(Ui.heading("場次排程"), BorderLayout.NORTH);
        footer.add(form, BorderLayout.CENTER);
        footer.add(status, BorderLayout.SOUTH);
        panel.add(header, BorderLayout.NORTH);
        panel.add(Ui.scroll(table), BorderLayout.CENTER);
        panel.add(footer, BorderLayout.SOUTH);

        search.addActionListener(event -> refresh());
        date.addActionListener(event -> refresh());
        choose.addActionListener(event -> Ui.action(status,
                () -> openBooking.accept(service.availability(selectedShow().id()))));
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting() && table.getSelectedRow() >= 0) {
                loadForm(selectedShow());
            }
        });
        schedule.addActionListener(event -> Ui.action(status, this::addShowtime));
        change.addActionListener(event -> Ui.action(status, this::changeShowtime));
        remove.addActionListener(event -> Ui.action(status, () -> removeShowtime(confirmRemoval)));
        refresh();
    }

    void refresh() {
        Ui.action(status, this::loadResults);
    }

    private void loadResults() {
        Ui.rows(table).setRowCount(0);
        results = List.of();
        var filter = movieFilter.getSelectedItem();
        var movieId = filter instanceof Catalog.Movie selected ? Optional.of(selected.id()) : Optional.<String>empty();
        results = service.search(Ui.date(date.getText()), movieId, onlyOpen.isSelected());
        for (var result : results) {
            var show = result.showtime();
            String state = "售票中";
            if (!result.open()) {
                state = "已開演";
            } else if (result.remaining() == 0) {
                state = "已售完";
            }
            Ui.rows(table).addRow(new Object[]{CinemaTime.display(show.start()), Catalog.movie(show.movieId()).title(),
                    Catalog.room(show.roomId()).name(), result.remaining(), state});
        }
        Ui.message(status, results.isEmpty() ? "沒有符合條件的場次。" : "共 " + results.size() + " 個場次");
    }

    private Showtime selectedShow() {
        int row = table.getSelectedRow();
        if (row < 0) {
            throw new CinemaRuleException("請先選擇一個場次。");
        }
        return results.get(row).showtime();
    }

    private void loadForm(Showtime show) {
        movie.setSelectedItem(Catalog.movie(show.movieId()));
        room.setSelectedItem(Catalog.room(show.roomId()));
        start.setText(CinemaTime.display(show.start()));
    }

    private void addShowtime() {
        var show = service.schedule(selectedMovie().id(), selectedRoom().id(), Ui.dateTime(start.getText()));
        showUpdatedDate(show);
        Ui.message(status, "已新增場次。");
    }

    private void changeShowtime() {
        var show = service.reschedule(selectedShow().id(), selectedMovie().id(), selectedRoom().id(),
                Ui.dateTime(start.getText()));
        showUpdatedDate(show);
        Ui.message(status, "場次已更新。");
    }

    private void removeShowtime(Predicate<Showtime> confirmRemoval) {
        var show = selectedShow();
        if (confirmRemoval.test(show)) {
            service.remove(show.id());
            loadResults();
            Ui.message(status, "已撤下場次。");
        }
    }

    private Catalog.Movie selectedMovie() {
        return movie.getItemAt(movie.getSelectedIndex());
    }

    private Catalog.Room selectedRoom() {
        return room.getItemAt(room.getSelectedIndex());
    }

    private void showUpdatedDate(Showtime show) {
        date.setText(CinemaTime.local(show.start()).toLocalDate().toString());
        movieFilter.setSelectedIndex(0);
        loadResults();
    }
}
