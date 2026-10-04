package factoryos.persistence;

import factoryos.application.port.StoreException;
/** 独立发布步骤；迁移凭据与HTTP运行凭据不是同一组环境变量。 */
public final class MigrationTool {
    private MigrationTool() {
    }

    public static void main(String[] arguments) {
        if (arguments.length != 0) {
            throw new StoreException("migration tool accepts no arguments; configure migration environment");
        }
        DatabaseSettings settings = new DatabaseSettings(
                System.getenv("FACTORYOS_MIGRATION_JDBC_URL"),
                System.getenv("FACTORYOS_MIGRATION_JDBC_USER"),
                System.getenv("FACTORYOS_MIGRATION_JDBC_PASSWORD"));
        SchemaBootstrap.prepare(settings, SchemaBootstrap.Mode.AUTO_LOCAL);
        SchemaBootstrap.prepare(settings, SchemaBootstrap.Mode.REQUIRE_CURRENT);
        System.out.println("SCHEMA CURRENT");
    }
}
