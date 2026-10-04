package factoryos.experiment.distributed;

import factoryos.application.port.StoreException;
import factoryos.domain.FactoryException;
import factoryos.events.CompletionSink;
import factoryos.events.OutboxEvent;
import factoryos.events.ReceiptResult;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** 隔离实验才显式装配的网络收件；不重试猜测结果，不把失败转换成ACK。 */
public final class HttpCompletionSink implements CompletionSink, AutoCloseable {
    private final URI endpoint;
    private final String token;
    private final Duration deadline;
    private final HttpClient client;
    private final Semaphore slots = new Semaphore(4);
    private final Set<CompletableFuture<?>> inFlight = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    public HttpCompletionSink(URI endpoint, String token, Duration deadline) {
        if (endpoint == null || !"http".equals(endpoint.getScheme())
                || !"127.0.0.1".equals(endpoint.getHost()) || endpoint.getPort() < 1
                || endpoint.getPort() > 65535 || !"/receipts".equals(endpoint.getRawPath())
                || endpoint.getRawQuery() != null || endpoint.getRawFragment() != null
                || endpoint.getRawUserInfo() != null) {
            throw new IllegalArgumentException("receipt endpoint must be an explicit loopback /receipts URL");
        }
        EventProtocol.requireToken(token);
        if (deadline == null || deadline.isZero() || deadline.isNegative()
                || deadline.compareTo(Duration.ofSeconds(30)) > 0) {
            throw new IllegalArgumentException("receipt deadline must be positive and at most 30 seconds");
        }
        this.endpoint = endpoint;
        this.token = token;
        this.deadline = deadline;
        client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(deadline.compareTo(Duration.ofSeconds(2)) < 0
                        ? deadline : Duration.ofSeconds(2))
                .proxy(new ProxySelector() {
                    @Override
                    public List<Proxy> select(URI uri) {
                        return List.of(Proxy.NO_PROXY);
                    }

                    @Override
                    public void connectFailed(URI uri, SocketAddress address, IOException failure) {
                        // 没有代理连接；所有请求都直接指向固定回环地址。
                    }
                }).build();
    }

    /** deadline覆盖完整响应body；成功状态与匹配当前事件的收件结果同时成立才返回。 */
    @Override
    public ReceiptResult accept(OutboxEvent event) {
        if (event == null) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT, "event is required");
        }
        if (closed || !slots.tryAcquire()) {
            throw new StoreException("remote receipt client is closed or at capacity");
        }
        CompletableFuture<HttpResponse<byte[]>> request = null;
        try {
            if (closed) {
                throw new StoreException("remote receipt client is closed");
            }
            HttpRequest message = HttpRequest.newBuilder(endpoint).timeout(deadline)
                    .header("Authorization", "Bearer " + token)
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(EventProtocol.encodeEvent(event))).build();
            // region remote-receipt-confirmation
            long started = System.nanoTime();
            request = client.sendAsync(message, response -> new BoundedBody());
            inFlight.add(request);
            long remaining = deadline.toNanos() - (System.nanoTime() - started);
            if (remaining <= 0) {
                throw new TimeoutException("receipt deadline elapsed");
            }
            HttpResponse<byte[]> response = request.get(remaining, TimeUnit.NANOSECONDS);
            if (response.statusCode() != 200 || response.headers().allValues("Content-Type").size() != 1) {
                throw new StoreException("remote service did not confirm a receipt");
            }
            EventProtocol.requireJsonUtf8(response.headers().firstValue("Content-Type").orElseThrow());
            return EventProtocol.decodeReceipt(response.body(), event.eventId());
            // endregion remote-receipt-confirmation
        } catch (TimeoutException | ExecutionException | FactoryException
                | IllegalStateException failure) {
            throw new StoreException("remote receipt could not be confirmed; replay the event", failure);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new StoreException("remote receipt was interrupted; replay the event", interrupted);
        } finally {
            if (request != null) {
                if (!request.isDone()) {
                    request.cancel(true);
                }
                inFlight.remove(request);
            }
            slots.release();
        }
    }

    /** 不用orderly close无限等未完成body；取消在途请求并有期限地回收客户端。 */
    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        inFlight.forEach(request -> request.cancel(true));
        client.shutdownNow();
        try {
            if (!client.awaitTermination(Duration.ofSeconds(5))) {
                throw new StoreException("remote receipt client did not terminate within five seconds");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new StoreException("remote receipt client shutdown was interrupted", interrupted);
        }
    }

    /** 在积累字节前检查上限；getBody只在整个body完成后才成功。 */
    private static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream(EventProtocol.MAX_BYTES);
        private final CompletableFuture<byte[]> body = new CompletableFuture<>();
        private Flow.Subscription subscription;

        @Override
        public CompletionStage<byte[]> getBody() {
            return body;
        }

        @Override
        public void onSubscribe(Flow.Subscription value) {
            if (subscription != null) {
                value.cancel();
                return;
            }
            subscription = value;
            value.request(1);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            long incoming = bytes.size();
            for (ByteBuffer buffer : buffers) {
                incoming += buffer.remaining();
            }
            if (incoming > EventProtocol.MAX_BYTES) {
                subscription.cancel();
                body.completeExceptionally(new IOException("receipt response exceeds 2048 bytes"));
                return;
            }
            for (ByteBuffer buffer : buffers) {
                byte[] part = new byte[buffer.remaining()];
                buffer.get(part);
                bytes.writeBytes(part);
            }
            subscription.request(1);
        }

        @Override
        public void onError(Throwable failure) {
            body.completeExceptionally(failure);
        }

        @Override
        public void onComplete() {
            body.complete(bytes.toByteArray());
        }
    }
}
