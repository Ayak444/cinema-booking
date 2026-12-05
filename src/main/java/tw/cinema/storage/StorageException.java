package tw.cinema.storage;

import java.sql.SQLException;

public final class StorageException extends RuntimeException {
    public StorageException(SQLException cause) {
        super("無法存取電影院資料庫。請確認資料庫可讀寫後重試。", cause);
    }
}
