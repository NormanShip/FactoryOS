import db.migration.V3__command_kind;
import factoryos.persistence.DatabaseSettings;
import factoryos.persistence.SchemaBootstrap;
import java.security.MessageDigest;
import java.sql.DriverManager;
import java.util.HexFormat;
import java.util.zip.CRC32;

/** 实际已发布class与实际数据库记录比较；不是关闭validate或自动repair。 */
public final class MigrationPinProbe {
    public static void main(String[] arguments) throws Exception {
        if (arguments.length != 0) {
            throw new IllegalArgumentException("no arguments expected");
        }
        byte[] bytes;
        try (var input = V3__command_kind.class.getResourceAsStream("V3__command_kind.class")) {
            if (input == null) {
                throw new IllegalStateException("compiled V3 is required");
            }
            bytes = input.readAllBytes();
        }
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        CRC32 checksum = new CRC32();
        checksum.update(bytes);
        if (!sha.equals("5e32c7e7afdaba2c2e7975bd587eb859f1d72184257f3b60c600aaf2af388dee")
                || (int) checksum.getValue() != 1597029548) {
            throw new IllegalStateException("published V3 bytecode changed");
        }
        DatabaseSettings settings = DatabaseSettings.fromEnvironment();
        if (!settings.url().matches("jdbc:mysql://(?:127\\.0\\.0\\.1|localhost):[0-9]{1,5}/"
                + "(?:factoryos_teaching_test|factoryos_restore_test)(?:\\?[^\\r\\n]*)?")) {
            throw new IllegalArgumentException("only exact owned teaching test or restored schema is allowed");
        }
        SchemaBootstrap.prepare(settings, SchemaBootstrap.Mode.REQUIRE_CURRENT);
        try (var connection = DriverManager.getConnection(settings.url(), settings.user(), settings.password());
                var query = connection.prepareStatement("SELECT checksum, success FROM flyway_schema_history WHERE version = '3'")) {
            query.setQueryTimeout(5);
            try (var row = query.executeQuery()) {
                if (!row.next() || row.getInt(1) != 1597029548 || !row.getBoolean(2) || row.next()) {
                    throw new IllegalStateException("actual database V3 checksum is not the published migration");
                }
            }
        }
        System.out.println("PASS published V3 class SHA-256 " + sha
                + "; CRC32 1597029548 equals actual database; all current migrations validated without DDL");
    }
}
