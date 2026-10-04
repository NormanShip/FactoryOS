package factoryos.persistence.events;

import factoryos.events.DispatchResult;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** 手动运行一批真实本地投递；不创建后台线程，不把本地调用宣称为消息代理。 */
public final class OutboxDispatcher {
    private final DatabaseSettings settings;
    private final CompletionSink consumer;

    public OutboxDispatcher(DatabaseSettings settings) {
        this(settings, SchemaBootstrap.Mode.AUTO_LOCAL);
    }

    public OutboxDispatcher(DatabaseSettings settings, SchemaBootstrap.Mode mode) {
        this.settings = Objects.requireNonNull(settings, "settings");
        consumer = new JdbcCompletionConsumer(settings, mode);
    }

    /** 只有显式实验装配才选择另一个收件者；runtime模式依然只核验现有schema。 */
    public OutboxDispatcher(DatabaseSettings settings, SchemaBootstrap.Mode mode,
            CompletionSink consumer) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.consumer = Objects.requireNonNull(consumer, "consumer");
        SchemaBootstrap.prepare(settings, mode);
    }

    // region outbox-dispatch
    /** 先独立提交消费，再确认Outbox；确认丢失时下一次重投依靠收件主键去重。 */
    public DispatchResult dispatchBatch(int maxBatch) {
        if (maxBatch < 1 || maxBatch > 100) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                    "outbox batch must be in 1..100");
        }
        List<OutboxEvent> pending = pendingEvents(maxBatch);
        int recorded = 0;
        int duplicates = 0;
        int acknowledged = 0;
        for (OutboxEvent event : pending) {
            ReceiptResult receipt = consumer.accept(event);
            if (receipt == ReceiptResult.RECORDED) {
                recorded++;
            } else if (receipt == ReceiptResult.ALREADY_RECORDED) {
                duplicates++;
            } else {
                throw new StoreException("completion sink did not confirm a receipt; replay the batch");
            }
            acknowledge(event.eventId());
            acknowledged++;
        }
        return new DispatchResult(pending.size(), recorded, duplicates, acknowledged);
    }
    // endregion outbox-dispatch

    private List<OutboxEvent> pendingEvents(int maxBatch) {
        ArrayList<OutboxEvent> pending = new ArrayList<>();
        try (Connection connection = open();
                PreparedStatement query = query(connection,
                        "SELECT event_id, production_id, product_code, product_pieces "
                                + "FROM production_outbox WHERE delivered_at IS NULL "
                                + "ORDER BY event_id LIMIT ?")) {
            query.setInt(1, maxBatch);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    try {
                        ProductionCompleted completed = new ProductionCompleted(
                                rows.getString(2), rows.getString(3), rows.getInt(4));
                        pending.add(new OutboxEvent(rows.getLong(1), completed));
                    } catch (FactoryException corruption) {
                        throw new StoreException("stored outbox event is invalid", corruption);
                    }
                }
            }
            return List.copyOf(pending);
        } catch (SQLException failure) {
            throw new StoreException("cannot read pending production events", failure);
        }
    }

    private void acknowledge(long eventId) {
        try (Connection connection = open();
                PreparedStatement update = query(connection,
                        "UPDATE production_outbox SET delivered_at = CURRENT_TIMESTAMP(6) "
                                + "WHERE event_id = ? AND delivered_at IS NULL")) {
            update.setLong(1, eventId);
            int changed = update.executeUpdate();
            if (changed == 1) {
                return;
            }
            // 多个投递者可同时读pending；另一投递者已确认也是合法完成。
            if (changed != 0 || !alreadyAcknowledged(connection, eventId)) {
                throw new SQLException("outbox acknowledgement has no confirmed event");
            }
        } catch (SQLException failure) {
            throw new StoreException("cannot confirm outbox acknowledgement; replay the batch", failure);
        }
    }

    private static boolean alreadyAcknowledged(Connection connection, long eventId)
            throws SQLException {
        try (PreparedStatement query = query(connection,
                "SELECT delivered_at FROM production_outbox WHERE event_id = ?")) {
            query.setLong(1, eventId);
            try (ResultSet row = query.executeQuery()) {
                return row.next() && row.getTimestamp(1) != null;
            }
        }
    }

    private Connection open() throws SQLException {
        return DriverManager.getConnection(settings.url(), settings.user(), settings.password());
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
