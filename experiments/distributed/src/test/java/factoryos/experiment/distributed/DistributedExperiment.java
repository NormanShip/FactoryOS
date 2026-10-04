package factoryos.experiment.distributed;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import factoryos.application.port.StoreException;
import factoryos.domain.ProductionCompleted;
import factoryos.events.DispatchResult;
import factoryos.events.OutboxEvent;
import factoryos.events.ReceiptResult;
import factoryos.persistence.SchemaBootstrap;
import factoryos.persistence.events.OutboxDispatcher;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** 核心继续是默认单体；本main才组合真实DB、独立receiver JVM与隔离网络故障。 */
public final class DistributedExperiment {
    private static final Duration REQUEST_DEADLINE = Duration.ofMillis(1500);
    private static final String RECEIVER = "factoryos.experiment.distributed.ReceiverMain";
    private static final String FAULT_RECEIVER = "factoryos.experiment.distributed.FaultReceiverMain";
    private final ExperimentChecks checks = new ExperimentChecks();
    private final ExperimentDatabase database;
    private final String token;
    private int scenarios;

    private DistributedExperiment() throws Exception {
        token = System.getenv("FACTORYOS_RECEIPT_TOKEN");
        if (token == null || !token.matches("[A-Za-z0-9_-]{32,128}")) {
            throw new IllegalArgumentException("configure the private receipt token before running experiments");
        }
        database = new ExperimentDatabase(checks);
    }

    // region distributed-scenarios
    public static void main(String[] arguments) throws Exception {
        if (arguments.length != 0) {
            throw new IllegalArgumentException("distributed experiment accepts only private environment settings");
        }
        DistributedExperiment experiment = new DistributedExperiment();
        System.out.println("COORDINATOR pid=" + ProcessHandle.current().pid());
        experiment.scenario("normal-independent-jvm-and-protocol", experiment::normalAndProtocol);
        experiment.scenario("stopped-receiver-and-recovery", experiment::stoppedAndRecovery);
        experiment.scenario("received-before-commit-timeout", experiment::receivedTimeout);
        experiment.scenario("committed-response-lost-and-dedup", experiment::committedResponseLost);
        for (ResponseFault fault : ResponseFault.values()) {
            experiment.scenario("in-process-response-" + fault, event -> experiment.responseFault(event, fault));
        }
        experiment.database.requireEmpty();
        System.out.println("RESULT {\"checks\":" + experiment.checks.count() + ",\"scenarios\":"
                + experiment.scenarios + ",\"skipped\":0,\"childJvmCount\":" + ChildJvm.started() + "}");
    }

    private void scenario(String name, Scenario scenario) throws Exception {
        System.out.println("SCENARIO_BEGIN " + name);
        Throwable failure = null;
        try {
            OutboxEvent event = database.seed();
            database.facts(name + "-before", 0, 1);
            scenario.run(event);
            checks.require(name + "-producer-still-alive", ProcessHandle.current().isAlive());
        } catch (Exception | AssertionError error) {
            failure = error;
            throw error;
        } finally {
            try {
                database.clearOwned();
            } catch (Exception | AssertionError cleanup) {
                if (failure != null) {
                    failure.addSuppressed(cleanup);
                } else {
                    throw cleanup;
                }
            }
        }
        scenarios++;
        System.out.println("SCENARIO_PASS " + name);
    }

    private void normalAndProtocol(OutboxEvent event) throws Exception {
        try (ChildJvm receiver = new ChildJvm(RECEIVER, "0")) {
            URI endpoint = endpoint(receiver.readyPort());
            try (HttpClient raw = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
                    .proxy(new ProxySelector() {
                        @Override
                        public List<Proxy> select(URI uri) {
                            return List.of(Proxy.NO_PROXY);
                        }

                        @Override
                        public void connectFailed(URI uri, SocketAddress address, IOException failure) {
                            // 私有认证只到本机；不读取或使用用户系统代理。
                        }
                    }).build()) {
                byte[] good = EventProtocol.encodeEvent(event);
                rejected(raw, endpoint, "POST", good, "Bearer wrong-" + "x".repeat(40),
                        "application/json", 401, false);
                rejected(raw, endpoint, "POST", good, null, "application/json", 401, false);
                rejected(raw, endpoint, "POST", good, "Bearer " + token, "application/json", 401, true);
                rejected(raw, endpoint, "GET", new byte[0], "Bearer " + token,
                        "application/json", 405, false);
                rejected(raw, URI.create(endpoint + "/extra"), "POST", good, "Bearer " + token,
                        "application/json", 404, false);
                rejected(raw, URI.create(endpoint + "?unexpected=1"), "POST", good, "Bearer " + token,
                        "application/json", 400, false);
                rejected(raw, endpoint, "POST", good, "Bearer " + token, "text/plain", 400, false);
                rejected(raw, endpoint, "POST", good, "Bearer " + token,
                        "application/json; charset=UTF\"-8", 400, false);
                rejected(raw, endpoint, "POST", new byte[] {(byte) 0xc3, 0x28}, "Bearer " + token,
                        "application/json", 400, false);
                byte[] oversized = new byte[EventProtocol.MAX_BYTES + 1];
                Arrays.fill(oversized, (byte) 'x');
                rejected(raw, endpoint, "POST", oversized, "Bearer " + token, "application/json", 413, false);
                String id = Long.toString(event.eventId());
                for (String invalid : List.of(
                        "null", "[]", "{}",
                        "{\"eventId\":\"" + id + "\",\"productionId\":\"T-10\",\"productCode\":\"SHELF\"}",
                        "{\"eventId\":1,\"productionId\":\"T-10\",\"productCode\":\"SHELF\",\"productPieces\":10}",
                        "{\"eventId\":\"0\",\"productionId\":\"T-10\",\"productCode\":\"SHELF\",\"productPieces\":10}",
                        "{\"eventId\":\"-1\",\"productionId\":\"T-10\",\"productCode\":\"SHELF\",\"productPieces\":10}",
                        "{\"eventId\":\"9223372036854775808\",\"productionId\":\"T-10\","
                                + "\"productCode\":\"SHELF\",\"productPieces\":10}",
                        "{\"eventId\":\"" + id + "\",\"productionId\":null,\"productCode\":\"SHELF\",\"productPieces\":10}",
                        "{\"eventId\":\"" + id + "\",\"productionId\":\"T-10\",\"productCode\":\"SHELF\",\"productPieces\":0}",
                        "{\"eventId\":\"" + id + "\",\"productionId\":\"T-10\",\"productCode\":\"SHELF\",\"productPieces\":10.0}",
                        "{\"eventId\":\"" + id + "\",\"productionId\":\"T-10\",\"productCode\":\"SHELF\","
                                + "\"productPieces\":2147483648}",
                        "{\"eventId\":\"" + id + "\",\"productionId\":\"T-10\",\"productCode\":\"SHELF\",\"productPieces\":true}",
                        "{\"eventId\":\"" + id + "\",\"productionId\":\"T-10\",\"productCode\":\"SHELF\","
                                + "\"productPieces\":10,\"unknown\":1}",
                        "{\"eventId\":\"" + id + "\",\"productionId\":\"T-10\",\"productCode\":\"SHELF\","
                                + "\"productPieces\":10,\"productPieces\":10}",
                        new String(good, StandardCharsets.UTF_8) + " {}")) {
                    rejected(raw, endpoint, "POST", invalid.getBytes(StandardCharsets.UTF_8),
                            "Bearer " + token, "application/json", 400, false);
                }
            }
            database.facts("invalid-protocol-no-receipt-or-ack", 0, 1);
            try (HttpCompletionSink unauthorized = new HttpCompletionSink(
                    endpoint, "wrong-" + "x".repeat(40), REQUEST_DEADLINE)) {
                expectStorage("network-dispatch-auth-refusal",
                        () -> dispatcher(unauthorized).dispatchBatch(1), () -> { });
                database.facts("auth-failure-does-not-ack", 0, 1);
            }
            try (HttpCompletionSink sink = new HttpCompletionSink(endpoint, token, REQUEST_DEADLINE)) {
                checks.equal("first-real-network-receipt", ReceiptResult.RECORDED, sink.accept(event));
                database.facts("network-recorded-before-ack", 1, 1);
                OutboxEvent altered = new OutboxEvent(event.eventId(),
                        new ProductionCompleted("T-10", "SHELF", 11));
                expectStorage("same-id-different-pieces", () -> sink.accept(altered), () -> { });
                OutboxEvent otherProduction = new OutboxEvent(event.eventId(),
                        new ProductionCompleted("T-OTHER", "SHELF", 10));
                expectStorage("same-id-different-production", () -> sink.accept(otherProduction), () -> { });
                OutboxEvent otherProduct = new OutboxEvent(event.eventId(),
                        new ProductionCompleted("T-10", "OTHER", 10));
                expectStorage("same-id-different-product", () -> sink.accept(otherProduct), () -> { });
                database.facts("payload-conflicts-do-not-ack", 1, 1);
                checks.equal("network-replay-dedup-and-ack", new DispatchResult(1, 0, 1, 1),
                        dispatcher(sink).dispatchBatch(1));
                checks.equal("direct-complete-payload-replay", ReceiptResult.ALREADY_RECORDED, sink.accept(event));
                checks.equal("second-batch-empty", new DispatchResult(0, 0, 0, 0), dispatcher(sink).dispatchBatch(1));
            }
            database.facts("normal-independent-jvm", 1, 0);
            checks.require("normal-receiver-still-alive", receiver.alive());
        }
    }

    private void stoppedAndRecovery(OutboxEvent event) throws Exception {
        int port;
        try (ChildJvm receiver = new ChildJvm(RECEIVER, "0")) {
            port = receiver.readyPort();
            receiver.kill();
            checks.require("stopped-receiver-exited", !receiver.alive());
            try (HttpCompletionSink sink = new HttpCompletionSink(endpoint(port), token, REQUEST_DEADLINE)) {
                expectStorage("stopped-receiver-not-acked", () -> dispatcher(sink).dispatchBatch(1), () -> { });
            }
            database.facts("receiver-stopped", 0, 1);
        }
        try (ChildJvm restarted = new ChildJvm(RECEIVER, Integer.toString(port));
                HttpCompletionSink sink = new HttpCompletionSink(endpoint(restarted.readyPort()), token, REQUEST_DEADLINE)) {
            checks.equal("same-endpoint-recovery", new DispatchResult(1, 1, 0, 1), dispatcher(sink).dispatchBatch(1));
            checks.equal("recovery-full-payload", ReceiptResult.ALREADY_RECORDED, sink.accept(event));
            database.facts("stopped-receiver-recovered", 1, 0);
        }
    }

    private void receivedTimeout(OutboxEvent event) throws Exception {
        try (ChildJvm blocked = new ChildJvm(FAULT_RECEIVER, "RECEIVED")) {
            try (HttpCompletionSink sink = new HttpCompletionSink(endpoint(blocked.readyPort()), token, REQUEST_DEADLINE)) {
                expectStorage("received-gate-whole-request-timeout", () -> dispatcher(sink).dispatchBatch(1), () -> {
                    checks.equal("actual-received-signal", "RECEIVED " + event.eventId(),
                            blocked.await("RECEIVED ", Duration.ofSeconds(10)));
                    database.facts("received-but-not-committed", 0, 1);
                });
                checks.require("blocked-receiver-alive-after-client-timeout", blocked.alive());
            }
            blocked.kill();
            checks.require("received-fault-child-exited", !blocked.alive());
        }
        try (ChildJvm restarted = new ChildJvm(RECEIVER, "0");
                HttpCompletionSink sink = new HttpCompletionSink(endpoint(restarted.readyPort()), token, REQUEST_DEADLINE)) {
            checks.equal("received-timeout-recovery", new DispatchResult(1, 1, 0, 1), dispatcher(sink).dispatchBatch(1));
            database.facts("received-timeout-recovered", 1, 0);
        }
    }

    private void committedResponseLost(OutboxEvent event) throws Exception {
        Duration commitLossDeadline = Duration.ofSeconds(8);
        try (ChildJvm committed = new ChildJvm(FAULT_RECEIVER, "COMMITTED");
                HttpCompletionSink sink = new HttpCompletionSink(endpoint(committed.readyPort()), token, commitLossDeadline)) {
            expectStorage("committed-response-lost", () -> dispatcher(sink).dispatchBatch(1), () -> {
                checks.equal("actual-committed-signal", "COMMITTED " + event.eventId(),
                        committed.await("COMMITTED ", Duration.ofSeconds(10)));
                checks.equal("actual-db-commit-before-kill", 1,
                        database.count("SELECT COUNT(*) FROM production_completion_receipt"));
                checks.equal("actual-pending-before-kill", 1,
                        database.count("SELECT COUNT(*) FROM production_outbox WHERE delivered_at IS NULL"));
                committed.kill();
                checks.require("committed-fault-child-exited", !committed.alive());
            }, commitLossDeadline);
            database.facts("committed-but-response-lost", 1, 1);
        }
        try (ChildJvm restarted = new ChildJvm(RECEIVER, "0");
                HttpCompletionSink sink = new HttpCompletionSink(endpoint(restarted.readyPort()), token, REQUEST_DEADLINE)) {
            checks.equal("restart-deduplicates-and-acks-original-event",
                    new DispatchResult(1, 0, 1, 1), dispatcher(sink).dispatchBatch(1));
            database.facts("commit-loss-recovered", 1, 0);
        }
    }
    // endregion distributed-scenarios

    private void responseFault(OutboxEvent event, ResponseFault fault) throws Exception {
        try (FaultResponseServer server = new FaultResponseServer(fault);
                HttpCompletionSink sink = new HttpCompletionSink(endpoint(server.port()), token, REQUEST_DEADLINE)) {
            expectStorage("reject-response-" + fault, () -> dispatcher(sink).dispatchBatch(1), () -> {
                if (fault == ResponseFault.STALL_BODY) {
                    checks.require("actual-headers-and-partial-body",
                            server.bodyStarted.await(5, TimeUnit.SECONDS));
                }
            });
            database.facts("bad-response-" + fault, 0, 1);
            checks.equal("same-original-event-still-pending", event, database.event());
        }
    }

    private void rejected(HttpClient client, URI endpoint, String method, byte[] body,
            String authorization, String contentType, int status, boolean duplicateAuthorization) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(5))
                .header("Content-Type", contentType).method(method, HttpRequest.BodyPublishers.ofByteArray(body));
        if (authorization != null) {
            request.header("Authorization", authorization);
            if (duplicateAuthorization) {
                request.header("Authorization", authorization);
            }
        }
        HttpResponse<byte[]> response = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        checks.equal("real-http-" + method + "-" + status, status, response.statusCode());
        checks.require("error-response-is-bounded", response.body().length <= EventProtocol.MAX_BYTES);
    }

    private OutboxDispatcher dispatcher(HttpCompletionSink sink) {
        return new OutboxDispatcher(database.producer, SchemaBootstrap.Mode.REQUIRE_CURRENT, sink);
    }

    /** 将整个真实调用放进有期限Future；错误响应或挂起body都不能越过此门。 */
    private void expectStorage(String name, CheckedAction action, CheckedAction whileInFlight) throws Exception {
        expectStorage(name, action, whileInFlight, REQUEST_DEADLINE);
    }

    private void expectStorage(String name, CheckedAction action, CheckedAction whileInFlight,
            Duration configuredDeadline) throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "bounded-dispatch-attempt");
            thread.setDaemon(true);
            return thread;
        });
        long started = System.nanoTime();
        Future<StoreException> attempt = worker.submit(() -> {
            try {
                action.run();
                return null;
            } catch (StoreException refused) {
                return refused;
            }
        });
        try {
            whileInFlight.run();
            checks.require(name + "-storage-refusal", attempt.get(6, TimeUnit.SECONDS) != null);
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            checks.require(name + "-bounded-completion", elapsedMillis < 6000);
            System.out.println("DEADLINE " + name + " elapsedMillis=" + elapsedMillis
                    + " configuredMillis=" + configuredDeadline.toMillis());
        } finally {
            attempt.cancel(true);
            worker.shutdownNow();
            checks.require(name + "-worker-terminated", worker.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    private static URI endpoint(int port) {
        return URI.create("http://127.0.0.1:" + port + "/receipts");
    }

    @FunctionalInterface
    private interface Scenario {
        void run(OutboxEvent event) throws Exception;
    }

    @FunctionalInterface
    private interface CheckedAction {
        void run() throws Exception;
    }

    private enum ResponseFault {
        WRONG_ID, OVERSIZED, DUPLICATE_FIELD, TRAILING_JSON, INVALID_UTF8, UNKNOWN_RECEIPT,
        ERROR_STATUS, STALL_BODY
    }

    /** 这几种畸形响应是同JVM真实HTTP反例；不冒称独立receiver部署。 */
    private static final class FaultResponseServer implements AutoCloseable {
        private final HttpServer server;
        private final ExecutorService worker = Executors.newSingleThreadExecutor();
        private final CountDownLatch releaseBody = new CountDownLatch(1);
        private final CountDownLatch bodyStarted = new CountDownLatch(1);
        private final ResponseFault fault;

        FaultResponseServer(ResponseFault fault) throws IOException {
            this.fault = fault;
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 8);
            server.createContext("/receipts", this::respond);
            server.setExecutor(worker);
            server.start();
            System.out.println("FAULT_SERVER in_process mode=" + fault + " port=" + port());
        }

        int port() {
            return server.getAddress().getPort();
        }

        private void respond(HttpExchange exchange) throws IOException {
            try (exchange) {
                OutboxEvent event = EventProtocol.decodeEvent(exchange.getRequestBody().readNBytes(EventProtocol.MAX_BYTES + 1));
                byte[] correct = EventProtocol.encodeReceipt(event.eventId(), ReceiptResult.RECORDED);
                byte[] response = switch (fault) {
                    case WRONG_ID -> EventProtocol.encodeReceipt(Math.addExact(event.eventId(), 1), ReceiptResult.RECORDED);
                    case OVERSIZED -> new byte[EventProtocol.MAX_BYTES + 1];
                    case DUPLICATE_FIELD -> ("{\"eventId\":\"" + event.eventId()
                            + "\",\"receipt\":\"RECORDED\",\"receipt\":\"ALREADY_RECORDED\"}").getBytes(StandardCharsets.UTF_8);
                    case TRAILING_JSON -> (new String(correct, StandardCharsets.UTF_8) + " {}").getBytes(StandardCharsets.UTF_8);
                    case INVALID_UTF8 -> new byte[] {(byte) 0xc3, 0x28};
                    case UNKNOWN_RECEIPT -> ("{\"eventId\":\"" + event.eventId()
                            + "\",\"receipt\":\"UNKNOWN\"}").getBytes(StandardCharsets.UTF_8);
                    case ERROR_STATUS, STALL_BODY -> correct;
                };
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
                exchange.sendResponseHeaders(fault == ResponseFault.ERROR_STATUS ? 503 : 200, response.length);
                if (fault == ResponseFault.STALL_BODY) {
                    exchange.getResponseBody().write(response, 0, 1);
                    exchange.getResponseBody().flush();
                    bodyStarted.countDown();
                    try {
                        if (!releaseBody.await(10, TimeUnit.SECONDS)) {
                            throw new IOException("isolated response body gate expired");
                        }
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IOException("isolated response body interrupted", interrupted);
                    }
                } else {
                    exchange.getResponseBody().write(response);
                }
            }
        }

        @Override
        public void close() {
            releaseBody.countDown();
            server.stop(0);
            worker.shutdownNow();
            try {
                if (!worker.awaitTermination(5, TimeUnit.SECONDS)) {
                    throw new AssertionError("isolated response server did not terminate");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted while closing isolated response server", interrupted);
            }
        }
    }
}
