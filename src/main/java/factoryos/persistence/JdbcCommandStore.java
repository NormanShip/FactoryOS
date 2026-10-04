package factoryos.persistence;

import factoryos.history.CommandKind;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;

/** E03数据库仍是单写者：会话锁保护整次CLI运行，不能宣称并发业务已解决。 */
public final class JdbcCommandStore implements CommandStore {
    private final Connection connection;

    public JdbcCommandStore(DatabaseSettings settings) {
        try {
            Flyway.configure().dataSource(settings.url(), settings.user(), settings.password())
                    .locations("classpath:db/migration").load().migrate();
        } catch (FlywayException failure) {
            throw new StoreException("database migration failed", failure);
        }
        connection = acquire(settings);
    }

    private static Connection acquire(DatabaseSettings settings) {
        Connection opened = null;
        try {
            opened = DriverManager.getConnection(settings.url(), settings.user(), settings.password());
            try (PreparedStatement lock = opened.prepareStatement("SELECT GET_LOCK(CONCAT('factoryos:', SHA1(DATABASE())), 2)")) {
                lock.setQueryTimeout(5);
                try (ResultSet result = lock.executeQuery()) {
                    if (!result.next() || result.getInt(1) != 1) {
                        throw new StoreException("another database writer owns the factory");
                    }
                }
            }
            return opened;
        } catch (SQLException | StoreException failure) {
            if (opened != null) {
                try {
                    opened.close();
                } catch (SQLException closeFailure) {
                    failure.addSuppressed(closeFailure);
                }
            }
            throw new StoreException("cannot acquire database factory", failure);
        }
    }

    @Override
    public List<String> load() {
        List<String> commands = new ArrayList<>();
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT command_text FROM command_journal ORDER BY sequence_number")) {
            query.setQueryTimeout(5);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    String command = rows.getString(1);
                    validateCommand(command);
                    commands.add(command);
                }
            }
            return List.copyOf(commands);
        } catch (SQLException failure) {
            throw new StoreException("cannot read command journal", failure);
        }
    }

    @Override
    public void append(String command) {
        validateCommand(command);
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO command_journal(command_text, command_kind) VALUES (?, ?)")) {
            insert.setString(1, command);
            insert.setString(2, CommandKind.fromCommand(command).name());
            insert.setQueryTimeout(5);
            if (insert.executeUpdate() != 1) {
                throw new StoreException("journal append affected unexpected rows");
            }
        } catch (SQLException failure) {
            throw new StoreException("cannot confirm command journal append; reopen and inspect before retry", failure);
        }
    }

    private static void validateCommand(String command) {
        if (command == null || command.isBlank() || command.length() > 512
                || command.contains("\n") || command.contains("\r")) {
            throw new StoreException("invalid journal command");
        }
    }

    @Override
    public void close() {
        try {
            connection.close(); // MySQL会话关闭同时释放GET_LOCK。
        } catch (SQLException failure) {
            throw new StoreException("cannot close database factory", failure);
        }
    }
}
