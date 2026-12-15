package tw.cinema;

import tw.cinema.service.BookingService;
import tw.cinema.service.DemoSchedule;
import tw.cinema.service.ShowtimeService;
import tw.cinema.storage.SqliteCinemaStore;
import tw.cinema.storage.StorageException;
import tw.cinema.ui.CinemaWindow;
import tw.cinema.web.CinemaWebServer;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;

public final class CinemaApplication {
    private CinemaApplication() {
    }

    public static void main(String[] args) {
        boolean web = args.length == 1 && "--web".equals(args[0]);
        Path file = Path.of(System.getProperty("cinema.db", "data/cinema.db")).toAbsolutePath();
        var clock = Clock.systemUTC();
        try {
            Files.createDirectories(file.getParent());
            var store = new SqliteCinemaStore(file);
            DemoSchedule.initialize(store, clock);
            var showtimes = new ShowtimeService(store, clock);
            var booking = new BookingService(store, clock);
            if (web) {
                var server = CinemaWebServer.start(Integer.getInteger("cinema.port", 8080), showtimes, booking, clock);
                System.out.println("網頁版已啟動 " + server.url());
                return;
            }
            SwingUtilities.invokeLater(() -> CinemaWindow.show(showtimes, booking, clock));
        } catch (IOException | StorageException failure) {
            if (web) {
                throw new IllegalStateException("網頁版啟動失敗", failure);
            }
            SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(null,
                    "無法開啟資料庫\n" + file + "\n" + failure.getMessage(), "啟動失敗",
                    JOptionPane.ERROR_MESSAGE));
        }
    }
}
