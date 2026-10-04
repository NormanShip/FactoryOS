package db.migration;

import factoryos.history.CommandKind;
import java.io.IOException;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** 用同一Java分类器回填旧事实的空白写法；本已发布迁移的类和包不得再改。 */
public final class V3__command_kind extends BaseJavaMigration {
    @Override
    public Integer getChecksum() {
        // BaseJavaMigration默认null不检测误改；实际自身字节码CRC32随源码重建而变化。
        CRC32 checksum = new CRC32();
        try (InputStream bytes = V3__command_kind.class.getResourceAsStream("V3__command_kind.class")) {
            if (bytes == null) {
                throw new FlywayException("V3 migration bytecode is unavailable");
            }
            byte[] block = new byte[4096];
            int count;
            while ((count = bytes.read(block)) != -1) {
                checksum.update(block, 0, count);
            }
            return (int) checksum.getValue();
        } catch (IOException failure) {
            throw new FlywayException("cannot checksum V3 migration bytecode", failure);
        }
    }

    // region backfill-command-kind
    @Override
    public void migrate(Context context) throws SQLException {
        Connection connection = context.getConnection();
        execute(connection, "ALTER TABLE command_journal ADD COLUMN command_kind "
                + "VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NULL");
        long after = 0;
        while (true) {
            List<Classification> page = classifications(connection, after);
            if (page.isEmpty()) {
                break;
            }
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE command_journal SET command_kind = ? WHERE sequence_number = ?")) {
                update.setQueryTimeout(5);
                for (Classification row : page) {
                    update.setString(1, row.kind().name());
                    update.setLong(2, row.sequence());
                    if (update.executeUpdate() != 1) {
                        throw new SQLException("V3 backfill must update exactly one existing fact");
                    }
                }
            }
            after = page.getLast().sequence();
        }
        execute(connection, "ALTER TABLE command_journal MODIFY COLUMN command_kind "
                + "VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL");
        // 实测没有证明复合索引耗时收益；本阶段只使用已有序号主键。
    }
    // endregion backfill-command-kind

    private static List<Classification> classifications(Connection connection, long after) throws SQLException {
        List<Classification> page = new ArrayList<>(500);
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT sequence_number, command_text FROM command_journal "
                        + "WHERE sequence_number > ? ORDER BY sequence_number LIMIT 500")) {
            query.setLong(1, after);
            query.setQueryTimeout(5);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    try {
                        page.add(new Classification(rows.getLong(1), CommandKind.fromCommand(rows.getString(2))));
                    } catch (IllegalArgumentException invalidFact) {
                        throw new SQLException("V3 found an unclassifiable journal mutation", invalidFact);
                    }
                }
            }
        }
        return page;
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(30);
            statement.executeUpdate(sql);
        }
    }

    private record Classification(long sequence, CommandKind kind) { }
}
