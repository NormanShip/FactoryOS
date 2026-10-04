package factoryos.persistence;

import factoryos.FactoryException;
import factoryos.history.CommandKind;
import factoryos.history.HistoryEntry;
import factoryos.history.HistoryPage;
import factoryos.history.HistoryQuery;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;

/** 单次短连接的历史页；四个slot之外立即拒绝，不排无界队列或取得业务写锁。 */
public final class JdbcHistoryQuery implements AutoCloseable {
    private final DatabaseSettings settings;
    private final Semaphore slots = new Semaphore(4);
    private volatile boolean closed;

    public JdbcHistoryQuery(DatabaseSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
        try {
            Flyway.configure().dataSource(settings.url(), settings.user(), settings.password())
                    .locations("classpath:db/migration").load().migrate();
        } catch (FlywayException migrationFailure) {
            throw new StoreException("database migration failed", migrationFailure);
        }
    }

    // region bounded-history-page
    public HistoryPage page(HistoryQuery query) {
        if (query == null) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT, "history query is required");
        }
        if (closed) {
            throw new StoreException("history query is closed");
        }
        if (!slots.tryAcquire()) {
            throw new StoreException("history query capacity is four concurrent readers");
        }
        try {
            if (closed) {
                throw new StoreException("history query is closed");
            }
            try (Connection connection = DriverManager.getConnection(
                    settings.url(), settings.user(), settings.password())) {
                connection.setReadOnly(true);
                List<HistoryEntry> entries = new ArrayList<>(query.limit() + 1);
                try (PreparedStatement statement = connection.prepareStatement(
                        "SELECT sequence_number, command_kind, command_text FROM command_journal "
                                + "WHERE command_kind = ? AND sequence_number > ? "
                                + "ORDER BY sequence_number LIMIT ?")) {
                    statement.setQueryTimeout(5);
                    statement.setString(1, query.kind().name());
                    statement.setLong(2, query.after());
                    statement.setInt(3, query.limit() + 1);
                    try (ResultSet rows = statement.executeQuery()) {
                        while (rows.next()) {
                            if (entries.size() == query.limit() + 1) {
                                throw new StoreException("history result exceeded its SQL page bound");
                            }
                            entries.add(new HistoryEntry(Long.toString(rows.getLong(1)),
                                    CommandKind.valueOf(rows.getString(2)), rows.getString(3)));
                        }
                    }
                }
                boolean hasNext = entries.size() > query.limit();
                if (hasNext) {
                    entries.removeLast();
                }
                String next = hasNext ? entries.getLast().sequence() : null;
                return new HistoryPage(entries, next);
            } catch (SQLException | IllegalArgumentException failure) {
                throw new StoreException("cannot read database history page", failure);
            }
        } finally {
            slots.release();
        }
    }
    // endregion bounded-history-page

    /** 已进入的读取自行完成并释放连接；关闭后不能开始新读取。 */
    @Override
    public void close() {
        closed = true;
    }
}
