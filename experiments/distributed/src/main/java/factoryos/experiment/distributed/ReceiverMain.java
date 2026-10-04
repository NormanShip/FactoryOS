package factoryos.experiment.distributed;

import factoryos.application.port.StoreException;
import factoryos.persistence.DatabaseSettings;
import factoryos.persistence.SchemaBootstrap;
import factoryos.persistence.events.JdbcCompletionConsumer;
import java.io.IOException;

/** 第二个正常JVM；必须显式提供已迁移schema的收件账号及私有token。 */
public final class ReceiverMain {
    private ReceiverMain() {
    }

    public static void main(String[] arguments) {
        try {
            if (arguments == null || arguments.length != 1
                    || arguments[0] == null || !arguments[0].matches("[0-9]{1,5}")) {
                throw new IllegalArgumentException("usage: ReceiverMain PORT (0..65535)");
            }
            int port = Integer.parseInt(arguments[0]);
            if (port > 65535) {
                throw new IllegalArgumentException("receipt port must be 0..65535");
            }
            String token = System.getenv("FACTORYOS_RECEIPT_TOKEN");
            EventProtocol.requireToken(token);
            DatabaseSettings settings = new DatabaseSettings(
                    System.getenv("FACTORYOS_RECEIPT_JDBC_URL"),
                    System.getenv("FACTORYOS_RECEIPT_JDBC_USER"),
                    System.getenv("FACTORYOS_RECEIPT_JDBC_PASSWORD"));
            JdbcCompletionConsumer consumer = new JdbcCompletionConsumer(
                    settings, SchemaBootstrap.Mode.REQUIRE_CURRENT);
            ReceiptServer receiver = ReceiptServer.start(port, consumer, token);
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    receiver.close();
                } catch (StoreException shutdownFailure) {
                    System.err.println("ERROR receipt server could not close cleanly");
                }
            }, "receipt-shutdown"));
            System.out.println("READY " + receiver.port());
            System.out.flush();
        } catch (IOException | IllegalArgumentException | StoreException startupFailure) {
            // 失败是明确进程状态；不把数据库URL、密码、token或cause输出到控制台。
            System.err.println("ERROR receipt server requires a port, private token and current receipt schema");
            System.exit(1);
        }
    }
}
