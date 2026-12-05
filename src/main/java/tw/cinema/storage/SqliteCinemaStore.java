package tw.cinema.storage;

import org.sqlite.SQLiteConfig;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.function.Function;

public final class SqliteCinemaStore implements CinemaStore {
    private final String url;

    public SqliteCinemaStore(Path file) {
        url = "jdbc:sqlite:" + file.toAbsolutePath().toUri().toASCIIString();
        transaction(SQLiteConfig.TransactionMode.IMMEDIATE, session -> {
            session.initializeSchema();
            return null;
        });
    }

    @Override
    public <T> T read(Function<Reader, T> action) {
        return transaction(SQLiteConfig.TransactionMode.DEFERRED, action::apply);
    }

    @Override
    public <T> T write(Function<Writer, T> action) {
        return transaction(SQLiteConfig.TransactionMode.IMMEDIATE, action::apply);
    }

    private <T> T transaction(SQLiteConfig.TransactionMode mode, Function<SqliteSession, T> action) {
        var config = new SQLiteConfig();
        config.enforceForeignKeys(true);
        config.setBusyTimeout(5000);
        config.setTransactionMode(mode);
        try (Connection connection = DriverManager.getConnection(url, config.toProperties())) {
            connection.setAutoCommit(false);
            try {
                T result = action.apply(new SqliteSession(connection));
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException failure) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
                throw failure;
            }
        } catch (SQLException failure) {
            throw new StorageException(failure);
        }
    }
}
