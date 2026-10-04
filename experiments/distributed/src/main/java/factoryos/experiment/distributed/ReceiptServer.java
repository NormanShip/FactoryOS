package factoryos.experiment.distributed;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import factoryos.application.port.StoreException;
import factoryos.domain.FactoryException;
import factoryos.events.CompletionSink;
import factoryos.events.OutboxEvent;
import factoryos.events.ReceiptResult;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** 仅回环实验的收件入口；正常server没有延迟、断连或退出故障开关。 */
public final class ReceiptServer implements AutoCloseable {
    private final HttpServer server;
    private final ThreadPoolExecutor workers;
    private final CompletionSink sink;
    private final byte[] token;
    private final Semaphore receiptSlots = new Semaphore(2);
    private boolean closed;

    private ReceiptServer(HttpServer server, ThreadPoolExecutor workers,
            CompletionSink sink, String token) {
        this.server = server;
        this.workers = workers;
        this.sink = sink;
        this.token = token.getBytes(StandardCharsets.US_ASCII);
    }

    public static ReceiptServer start(int port, CompletionSink sink, String token) throws IOException {
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("receipt port must be 0..65535");
        }
        Objects.requireNonNull(sink, "sink");
        EventProtocol.requireToken(token);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 8);
        AtomicInteger threadNumber = new AtomicInteger();
        ThreadPoolExecutor workers = new ThreadPoolExecutor(4, 4, 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(8), task -> new Thread(task,
                        "receipt-worker-" + threadNumber.incrementAndGet()),
                new ThreadPoolExecutor.AbortPolicy());
        ReceiptServer receiver = new ReceiptServer(server, workers, sink, token);
        server.setExecutor(workers);
        // HttpServer匹配context前缀；真正的exact路径由handler再次检查。
        server.createContext("/", receiver::handle);
        try {
            server.start();
            return receiver;
        } catch (RuntimeException startupFailure) {
            receiver.close();
            throw startupFailure;
        }
    }

    public int port() {
        return server.getAddress().getPort();
    }

    private void handle(HttpExchange exchange) throws IOException {
        boolean acquired = false;
        try {
            if (!authenticated(exchange.getRequestHeaders().get("Authorization"))) {
                exchange.getResponseHeaders().set("WWW-Authenticate", "Bearer");
                refuse(exchange, 401, "UNAUTHENTICATED", "one valid bearer token is required");
                return;
            }
            if (!"/receipts".equals(exchange.getRequestURI().getRawPath())) {
                refuse(exchange, 404, "NOT_FOUND", "receipt path was not found");
                return;
            }
            if (!"POST".equals(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Allow", "POST");
                refuse(exchange, 405, "INVALID_INPUT", "receipt method must be POST");
                return;
            }
            if (exchange.getRequestURI().getRawQuery() != null) {
                refuse(exchange, 400, "INVALID_INPUT", "receipt query parameters are unsupported");
                return;
            }
            List<String> contentTypes = exchange.getRequestHeaders().get("Content-Type");
            if (contentTypes == null || contentTypes.size() != 1) {
                throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                        "one JSON Content-Type is required");
            }
            EventProtocol.requireJsonUtf8(contentTypes.getFirst());
            acquired = receiptSlots.tryAcquire();
            if (!acquired) {
                refuse(exchange, 503, "STORAGE", "receipt service is at capacity");
                return;
            }
            // 字节上限限制内存；JDK公开API没有慢body读取deadline，这仍是可信回环实验。
            byte[] bytes = exchange.getRequestBody().readNBytes(EventProtocol.MAX_BYTES + 1);
            if (bytes.length > EventProtocol.MAX_BYTES) {
                refuse(exchange, 413, "INVALID_INPUT", "receipt JSON exceeds 2048 bytes");
                return;
            }
            OutboxEvent event = EventProtocol.decodeEvent(bytes);
            ReceiptResult receipt = sink.accept(event);
            if (receipt != ReceiptResult.RECORDED && receipt != ReceiptResult.ALREADY_RECORDED) {
                throw new StoreException("completion sink did not confirm a receipt");
            }
            respond(exchange, 200, EventProtocol.encodeReceipt(event.eventId(), receipt));
        } catch (FactoryException malformedRequest) {
            refuse(exchange, 400, "INVALID_INPUT", "receipt requires one valid typed JSON event");
        } catch (RuntimeException unavailableReceipt) {
            // 存储异常及其cause可能包含连接信息；HTTP只返回稳定的安全类别。
            refuse(exchange, 503, "STORAGE", "receipt could not be confirmed; replay the same event");
        } finally {
            if (acquired) {
                receiptSlots.release();
            }
            exchange.close();
        }
    }

    private boolean authenticated(List<String> authorization) {
        if (authorization == null || authorization.size() != 1) {
            return false;
        }
        String header = authorization.getFirst();
        if (header.length() < 7 || header.length() > 135
                || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return false;
        }
        String presented = header.substring(7);
        return EventProtocol.validToken(presented)
                && MessageDigest.isEqual(token, presented.getBytes(StandardCharsets.US_ASCII));
    }

    private static void refuse(HttpExchange exchange, int status, String code, String message)
            throws IOException {
        respond(exchange, status, EventProtocol.refusal(code, message));
    }

    private static void respond(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        server.stop(0);
        workers.shutdownNow();
        try {
            if (!workers.awaitTermination(5, TimeUnit.SECONDS)) {
                throw new StoreException("receipt server did not terminate within five seconds");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new StoreException("receipt server shutdown was interrupted", interrupted);
        }
    }
}
