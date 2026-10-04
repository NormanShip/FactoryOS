package factoryos.operations;

import com.fasterxml.jackson.databind.ObjectMapper;
import factoryos.persistence.DatabaseSettings;
import factoryos.application.port.StoreException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 隔离教学库的规范化快照；字段、主键、序列与全部行都进入每表摘要。 */
public final class DatabaseSnapshotCli {
    private static final List<String> TABLES = List.of("command_journal", "flyway_schema_history",
            "production_completion_receipt", "production_outbox", "request_audit", "request_result");
    private static final int MAXIMUM_ROWS = 200_000;
    private static final ObjectMapper JSON = new ObjectMapper();

    private DatabaseSnapshotCli() {
    }

    // region snapshot-main
    public static void main(String[] arguments) throws IOException {
        if (arguments.length != 1) {
            throw new StoreException("snapshot requires one new output file inside the current workspace");
        }
        Path output = ownedOutput(arguments[0]);
        DatabaseSettings settings = DatabaseSettings.fromEnvironment();
        String schema = allowedSchema(settings.url());
        DatabaseSnapshot snapshot = read(settings, schema);
        Files.write(output, JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(snapshot),
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        System.out.println("SNAPSHOT_OK schema=" + schema + " tables=" + snapshot.tables().size());
    }

    public static DatabaseSnapshot read(DatabaseSettings settings, String schema) {
        if (settings == null || !allowedSchema(settings.url()).equals(schema)) {
            throw new StoreException("snapshot settings must identify the exact owned test or restore schema");
        }
        try (Connection connection = DriverManager.getConnection(settings.url(), settings.user(), settings.password())) {
            connection.setReadOnly(true);
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET SESSION time_zone = '+00:00'");
            }
            connection.setAutoCommit(false);
            requireKnownTables(connection, schema);
            List<TableSnapshot> tables = new ArrayList<>();
            int remainingRows = MAXIMUM_ROWS;
            for (String table : TABLES) {
                TableSnapshot snapshot = readTable(connection, schema, table, remainingRows);
                tables.add(snapshot);
                remainingRows -= snapshot.rowCount();
            }
            String version = connection.getMetaData().getDatabaseProductVersion();
            connection.commit();
            return new DatabaseSnapshot(schema, version, List.copyOf(tables));
        } catch (SQLException exception) {
            throw new StoreException("cannot read the canonical database snapshot", exception);
        }
    }
    // endregion snapshot-main

    private static TableSnapshot readTable(Connection connection, String schema, String table, int remainingRows)
            throws SQLException {
        List<ColumnSnapshot> columns = readColumns(connection, schema, table);
        List<String> primaryKey = primaryKey(connection.getMetaData(), schema, table);
        String autoIncrement = null;
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT AUTO_INCREMENT FROM information_schema.TABLES WHERE TABLE_SCHEMA=? AND TABLE_NAME=?")) {
            statement.setString(1, schema);
            statement.setString(2, table);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) { throw new StoreException("snapshot table metadata is missing: " + table); }
                autoIncrement = result.getString(1);
            }
        }
        List<List<String>> rows = new ArrayList<>();
        String ordering = String.join(",", primaryKey.stream().map(DatabaseSnapshotCli::quoted).toList());
        try (Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(10);
            try (ResultSet result = statement.executeQuery("SELECT * FROM " + quoted(table) + " ORDER BY " + ordering)) {
                ResultSetMetaData metadata = result.getMetaData();
                if (metadata.getColumnCount() != columns.size()) {
                    throw new StoreException("snapshot observed changing table columns: " + table);
                }
                for (int column = 1; column <= columns.size(); column++) {
                    if (!metadata.getColumnName(column).equals(columns.get(column - 1).name())) {
                        throw new StoreException("snapshot observed changing column order: " + table);
                    }
                }
                while (result.next()) {
                    if (rows.size() >= remainingRows) {
                        throw new StoreException("snapshot exceeds the explicit 200000-row teaching limit");
                    }
                    List<String> row = new ArrayList<>();
                    for (int column = 1; column <= columns.size(); column++) {
                        int type = metadata.getColumnType(column);
                        if (type == Types.BINARY || type == Types.VARBINARY || type == Types.LONGVARBINARY
                                || type == Types.BLOB) {
                            byte[] value = result.getBytes(column);
                            row.add(value == null ? null : Base64.getEncoder().encodeToString(value));
                        } else {
                            // 字符串保留 BIGINT、DECIMAL、微秒时间精度；SQL NULL 保持 JSON null。
                            row.add(result.getString(column));
                        }
                    }
                    rows.add(Collections.unmodifiableList(row));
                }
            }
        }
        TableContent content = new TableContent(columns, primaryKey, autoIncrement, List.copyOf(rows));
        return new TableSnapshot(table, columns, primaryKey, autoIncrement, content.rows(), rows.size(), sha256(content));
    }

    private static List<ColumnSnapshot> readColumns(Connection connection, String schema, String table)
            throws SQLException {
        List<ColumnSnapshot> columns = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COLUMN_NAME,COLUMN_TYPE,IS_NULLABLE,COLUMN_DEFAULT,EXTRA,CHARACTER_SET_NAME,COLLATION_NAME "
                        + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=? AND TABLE_NAME=? ORDER BY ORDINAL_POSITION")) {
            statement.setString(1, schema);
            statement.setString(2, table);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    columns.add(new ColumnSnapshot(result.getString(1), result.getString(2),
                            result.getString(3), result.getString(4), result.getString(5),
                            result.getString(6), result.getString(7)));
                }
            }
        }
        if (columns.isEmpty()) { throw new StoreException("snapshot has no visible columns: " + table); }
        return List.copyOf(columns);
    }

    private static List<String> primaryKey(DatabaseMetaData metadata, String schema, String table) throws SQLException {
        Map<Short, String> columns = new TreeMap<>();
        try (ResultSet result = metadata.getPrimaryKeys(schema, null, table)) {
            while (result.next()) { columns.put(result.getShort("KEY_SEQ"), result.getString("COLUMN_NAME")); }
        }
        if (columns.isEmpty()) { throw new StoreException("canonical snapshot requires a primary key: " + table); }
        return List.copyOf(columns.values());
    }

    private static void requireKnownTables(Connection connection, String schema) throws SQLException {
        List<String> visible = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT TABLE_NAME,TABLE_TYPE FROM information_schema.TABLES WHERE TABLE_SCHEMA=? ORDER BY TABLE_NAME")) {
            statement.setString(1, schema);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    if (!result.getString(2).equals("BASE TABLE")) {
                        throw new StoreException("snapshot refuses views and unknown table types");
                    }
                    visible.add(result.getString(1));
                }
            }
        }
        if (!visible.equals(TABLES)) { throw new StoreException("snapshot requires exactly the six current FactoryOS tables"); }
    }

    private static String sha256(TableContent content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(JSON.writeValueAsBytes(content)));
        } catch (NoSuchAlgorithmException | IOException exception) {
            throw new StoreException("cannot encode the canonical table digest", exception);
        }
    }

    private static String allowedSchema(String url) {
        for (String schema : List.of("factoryos_teaching_test", "factoryos_restore_test")) {
            if (url.matches("jdbc:mysql://(?:127\\.0\\.0\\.1|localhost):[0-9]{1,5}/" + schema + "\\?.*")) {
                return schema;
            }
        }
        throw new StoreException("snapshot is limited to factoryos_teaching_test or factoryos_restore_test");
    }

    private static String quoted(String identifier) {
        if (identifier == null || !identifier.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new StoreException("snapshot received an unsafe database identifier");
        }
        return "`" + identifier + "`";
    }

    private static Path ownedOutput(String input) throws IOException {
        Path workspace = Path.of("").toRealPath();
        Path output = Path.of(input).toAbsolutePath().normalize();
        if (!output.startsWith(workspace) || output.equals(workspace) || Files.exists(output)) {
            throw new StoreException("snapshot output must be a new file inside the current workspace");
        }
        Path parent = output.getParent();
        if (!Files.isDirectory(parent) || !parent.toRealPath().startsWith(workspace)) {
            throw new StoreException("snapshot output directory must already exist inside the current workspace");
        }
        return output;
    }

    public record ColumnSnapshot(String name, String sqlType, String nullable, String defaultValue,
                                 String extra, String characterSet, String collation) {
    }

    private record TableContent(List<ColumnSnapshot> columns, List<String> primaryKey,
                                String autoIncrement, List<List<String>> rows) {
    }

    public record TableSnapshot(String name, List<ColumnSnapshot> columns, List<String> primaryKey,
                                String autoIncrement, List<List<String>> rows, int rowCount, String sha256) {
    }

    public record DatabaseSnapshot(String schema, String serverVersion, List<TableSnapshot> tables) {
    }
}
