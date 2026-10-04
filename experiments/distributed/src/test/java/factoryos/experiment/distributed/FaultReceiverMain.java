package factoryos.experiment.distributed;

import factoryos.application.port.StoreException;
import factoryos.events.CompletionSink;
import factoryos.events.ReceiptResult;
import factoryos.persistence.SchemaBootstrap;
import factoryos.persistence.events.JdbcCompletionConsumer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** 仅实验test入口；正常ReceiptServer与真实Jdbc收件者之间插入有期限闸门。 */
public final class FaultReceiverMain {
    private FaultReceiverMain() {
    }

    public static void main(String[] arguments) throws Exception {
        if (arguments.length != 1 || (!arguments[0].equals("RECEIVED") && !arguments[0].equals("COMMITTED"))) {
            throw new IllegalArgumentException("fault receiver requires RECEIVED or COMMITTED");
        }
        JdbcCompletionConsumer consumer = new JdbcCompletionConsumer(
                ExperimentDatabase.environment("FACTORYOS_RECEIPT_JDBC_"), SchemaBootstrap.Mode.REQUIRE_CURRENT);
        String mode = arguments[0];
        CountDownLatch blockedUntilKilled = new CountDownLatch(1);
        CompletionSink gate = event -> {
            ReceiptResult receipt = null;
            if (mode.equals("COMMITTED")) {
                receipt = consumer.accept(event); // 返回时真实独立连接已提交并关闭。
            }
            System.out.println(mode + " " + event.eventId());
            System.out.flush();
            try {
                if (!blockedUntilKilled.await(20, TimeUnit.SECONDS)) {
                    throw new StoreException("isolated receiver gate expired");
                }
            } catch (InterruptedException interruption) {
                Thread.currentThread().interrupt();
                throw new StoreException("isolated receiver gate interrupted", interruption);
            }
            return receipt == null ? consumer.accept(event) : receipt;
        };
        try (ReceiptServer server = ReceiptServer.start(0, gate, System.getenv("FACTORYOS_RECEIPT_TOKEN"))) {
            System.out.println("READY " + server.port());
            System.out.flush();
            if (!blockedUntilKilled.await(90, TimeUnit.SECONDS)) {
                throw new StoreException("fault receiver process lifetime expired");
            }
        }
    }
}
