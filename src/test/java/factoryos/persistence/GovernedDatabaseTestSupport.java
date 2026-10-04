package factoryos.persistence;

import factoryos.application.port.StoreException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** 只有明确的合成测试schema能被这些清理/故障实验修改。 */
final class GovernedDatabaseTestSupport {
    private GovernedDatabaseTestSupport() {
    }

    static DatabaseSettings maintenanceSettings() {
        return settings(System.getenv("FACTORYOS_TEST_JDBC_URL"),
                System.getenv("FACTORYOS_JDBC_USER"), System.getenv("FACTORYOS_JDBC_PASSWORD"));
    }

    static DatabaseSettings runtimeSettings() {
        return settings(System.getenv("FACTORYOS_RUNTIME_JDBC_URL"),
                System.getenv("FACTORYOS_RUNTIME_JDBC_USER"),
                System.getenv("FACTORYOS_RUNTIME_JDBC_PASSWORD"));
    }

    static DatabaseSettings migrationSettings() {
        return settings(System.getenv("FACTORYOS_MIGRATION_JDBC_URL"),
                System.getenv("FACTORYOS_MIGRATION_JDBC_USER"),
                System.getenv("FACTORYOS_MIGRATION_JDBC_PASSWORD"));
    }

    private static DatabaseSettings settings(String url, String user, String password) {
        if (url == null || !url.matches("jdbc:mysql://(?:127\\.0\\.0\\.1|localhost):[0-9]{1,5}"
                + "/factoryos_teaching_test(?:\\?[^\\r\\n]*)?")) {
            throw new StoreException("governance integration tests require exact factoryos_teaching_test");
        }
        return new DatabaseSettings(url, user, password);
    }

    static Connection open(DatabaseSettings settings) throws SQLException {
        return DriverManager.getConnection(settings.url(), settings.user(), settings.password());
    }

    static void sql(DatabaseSettings settings, String sql) throws SQLException {
        try (Connection connection = open(settings);
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(5);
            statement.execute();
        }
    }

    static String scalar(DatabaseSettings settings, String sql) throws SQLException {
        try (Connection connection = open(settings);
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(5);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    throw new AssertionError("expected one scalar database result");
                }
                return result.getString(1);
            }
        }
    }

    static int count(DatabaseSettings settings, String sql) throws SQLException {
        return Integer.parseInt(scalar(settings, sql));
    }

    static void clear(DatabaseSettings settings) throws SQLException {
        sql(settings, "DROP TRIGGER IF EXISTS e10_refuse_audit");
        for (String table : new String[] {"request_audit", "production_completion_receipt",
                "production_outbox", "request_result", "command_journal"}) {
            sql(settings, "DELETE FROM " + table);
        }
    }
}
