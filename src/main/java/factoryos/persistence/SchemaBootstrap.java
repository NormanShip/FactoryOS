package factoryos.persistence;

import factoryos.application.port.StoreException;
import java.util.Objects;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.flywaydb.core.api.MigrationState;

/** 教学自动迁移与治理只读核验明确分开；运行账号不能偷偷补齐schema。 */
public final class SchemaBootstrap {
    public enum Mode {
        AUTO_LOCAL, REQUIRE_CURRENT
    }

    private SchemaBootstrap() {
    }

    public static void prepare(DatabaseSettings settings, Mode mode) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(mode, "mode");
        try {
            Flyway flyway = Flyway.configure()
                    .dataSource(settings.url(), settings.user(), settings.password())
                    .locations("classpath:db/migration")
                    .createSchemas(false).cleanDisabled(true).validateMigrationNaming(true)
                    .ignoreMigrationPatterns(new String[0]).load();
            if (mode == Mode.AUTO_LOCAL) {
                flyway.migrate();
                return;
            }
            if (!flyway.validateWithResult().validationSuccessful) {
                throw new StoreException("database schema validation failed; run the explicit migration tool");
            }
            MigrationInfoService history = flyway.info();
            if (history.current() == null || history.pending().length != 0) {
                throw new StoreException("database schema must already contain every current migration");
            }
            for (MigrationInfo migration : history.all()) {
                if (migration.getState() != MigrationState.SUCCESS) {
                    throw new StoreException("database schema contains an unsupported migration state");
                }
            }
        } catch (FlywayException failure) {
            throw new StoreException("database schema preparation failed", failure);
        }
    }
}
