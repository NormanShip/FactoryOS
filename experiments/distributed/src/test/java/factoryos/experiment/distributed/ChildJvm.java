package factoryos.experiment.distributed;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** 持有实际Process才有停止权限；信号来自stdout而不是固定sleep。 */
final class ChildJvm implements AutoCloseable {
    private static final AtomicInteger STARTED = new AtomicInteger();
    private static final String EOF = "\u0000PROCESS_EOF";
    private final Process process;
    private final BlockingQueue<String> signals = new ArrayBlockingQueue<>(128);
    private final AtomicReference<Throwable> readerFailure = new AtomicReference<>();
    private final Thread reader;
    private boolean exitReported;

    ChildJvm(String mainClass, String... arguments) throws IOException {
        String binary = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", binary).toString(),
                "-Dfile.encoding=UTF-8", "--add-modules", "jdk.httpserver", "-cp",
                System.getProperty("java.class.path"), mainClass));
        command.addAll(List.of(arguments));
        process = new ProcessBuilder(command).redirectErrorStream(true).start();
        STARTED.incrementAndGet();
        System.out.println("PROCESS_START pid=" + process.pid() + " main=" + mainClass);
        reader = new Thread(this::readSignals, "receipt-signals-" + process.pid());
        reader.setDaemon(true);
        reader.start();
    }

    private void readSignals() {
        try (BufferedReader lines = new BufferedReader(new InputStreamReader(
                process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = lines.readLine()) != null) {
                if (line.length() > 4096) {
                    throw new IOException("child emitted an oversized diagnostic line");
                }
                System.out.println("CHILD pid=" + process.pid() + " " + line);
                if (!signals.offer(line, 2, TimeUnit.SECONDS)) {
                    throw new IOException("child signal queue exceeded its finite capacity");
                }
            }
        } catch (IOException | InterruptedException failure) {
            readerFailure.set(failure);
            if (failure instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
        } finally {
            signals.offer(EOF);
        }
    }

    String await(String prefix, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (true) {
            Throwable failure = readerFailure.get();
            if (failure != null) {
                throw new AssertionError("cannot read owned child signals", failure);
            }
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                throw new AssertionError("child did not emit " + prefix + " within " + timeout);
            }
            String line = signals.poll(remaining, TimeUnit.NANOSECONDS);
            if (line == null || line.equals(EOF)) {
                throw new AssertionError("owned child ended or timed out before " + prefix);
            }
            if (line.startsWith(prefix)) {
                return line;
            }
        }
    }

    int readyPort() throws InterruptedException {
        String line = await("READY ", Duration.ofSeconds(25));
        int port = Integer.parseInt(line.substring("READY ".length()));
        if (port < 1 || port > 65535) {
            throw new AssertionError("receiver did not publish a real bound port");
        }
        return port;
    }

    boolean alive() {
        return process.isAlive();
    }

    void kill() throws InterruptedException {
        if (process.isAlive()) {
            process.destroyForcibly();
        }
        if (!process.waitFor(10, TimeUnit.SECONDS)) {
            throw new AssertionError("owned receiver did not exit after forced termination");
        }
        reportExit("killed");
    }

    private void reportExit(String action) {
        if (!exitReported) {
            System.out.println("PROCESS_EXIT pid=" + process.pid()
                    + " exit=" + process.exitValue() + " action=" + action);
            exitReported = true;
        }
    }

    static int started() {
        return STARTED.get();
    }

    @Override
    public void close() {
        try {
            if (process.isAlive()) {
                process.destroy();
                if (!process.waitFor(10, TimeUnit.SECONDS)) {
                    kill();
                }
            }
            reportExit("closed");
            reader.join(5000);
            if (reader.isAlive()) {
                throw new AssertionError("owned child output reader did not terminate");
            }
        } catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IllegalStateException("interrupted while stopping the owned receiver", interruption);
        }
    }
}
