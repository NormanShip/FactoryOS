package factoryos.persistence.events;

import factoryos.events.OutboxEvent;
import factoryos.events.ReceiptResult;
import factoryos.events.CompletionSink;
import factoryos.domain.FactoryException;
import factoryos.domain.ProductionCompleted;
import factoryos.persistence.DatabaseSettings;
import factoryos.application.port.StoreException;
import factoryos.persistence.SchemaBootstrap;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;

/** 真实本地收件台账；一行完整事实同时是可查询副作用和稳定去重凭据。 */
public final class JdbcCompletionConsumer implements CompletionSink {
    private final DatabaseSettings settings;

    public JdbcCompletionConsumer(DatabaseSettings settings) {
        this(settings, SchemaBootstrap.Mode.AUTO_LOCAL);
    }

    public JdbcCompletionConsumer(DatabaseSettings settings, SchemaBootstrap.Mode mode) {
        this.settings = Objects.requireNonNull(settings, "settings");
        SchemaBootstrap.prepare(settings, mode);
    }

    // region completion-consume
    /** 独立连接提交收件；同ID同事实重投返回原收件，ID碰撞到不同事实明确拒绝。 */
    @Override
    public ReceiptResult accept(OutboxEvent event) {
        if (event == null) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT, "event must not be null");
        }
        try (Connection connection = DriverManager.getConnection(
                settings.url(), settings.user(), settings.password())) {
            connection.setAutoCommit(true);
            try (PreparedStatement insert = query(connection,
                    "INSERT INTO production_completion_receipt"
                            + "(event_id, production_id, product_code, product_pieces) VALUES (?, ?, ?, ?)")) {
                insert.setLong(1, event.eventId());
                insert.setString(2, event.production().productionId());
                insert.setString(3, event.production().productCode());
                insert.setInt(4, event.production().productPieces());
                if (insert.executeUpdate() != 1) {
                    throw new SQLException("receipt insert affected unexpected rows");
                }
                return ReceiptResult.RECORDED;
            } catch (SQLException insertionFailure) {
                // 只把主键重复解释为重投；不使用会隐藏截断/约束错误的INSERT IGNORE。
                if (insertionFailure.getErrorCode() != 1062
                        || !"23000".equals(insertionFailure.getSQLState())) {
                    throw insertionFailure;
                }
                ProductionCompleted received = existingReceipt(connection, event.eventId());
                if (!event.production().equals(received)) {
                    throw new StoreException("event ID already belongs to another production fact",
                            insertionFailure);
                }
                return ReceiptResult.ALREADY_RECORDED;
            }
        } catch (SQLException failure) {
            throw new StoreException("cannot confirm completion receipt; replay the same event", failure);
        }
    }
    // endregion completion-consume

    private static ProductionCompleted existingReceipt(Connection connection, long eventId)
            throws SQLException {
        try (PreparedStatement query = query(connection,
                "SELECT production_id, product_code, product_pieces "
                        + "FROM production_completion_receipt WHERE event_id = ?")) {
            query.setLong(1, eventId);
            try (ResultSet row = query.executeQuery()) {
                if (!row.next()) {
                    throw new SQLException("duplicate receipt has no existing fact");
                }
                try {
                    return new ProductionCompleted(row.getString(1), row.getString(2), row.getInt(3));
                } catch (FactoryException corruption) {
                    throw new StoreException("stored completion receipt is invalid", corruption);
                }
            }
        }
    }

    private static PreparedStatement query(Connection connection, String sql) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        try {
            statement.setQueryTimeout(5);
            return statement;
        } catch (SQLException configurationFailure) {
            try {
                statement.close();
            } catch (SQLException closeFailure) {
                configurationFailure.addSuppressed(closeFailure);
            }
            throw configurationFailure;
        }
    }
}
