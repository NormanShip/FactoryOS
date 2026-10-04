package factoryos.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import factoryos.FactoryOS;
import factoryos.http.ServletServer;
import factoryos.persistence.DatabaseSettings;
import factoryos.persistence.JdbcRequestService;
import factoryos.application.port.StoreException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

/** 独立HTTP请求和真实CLI进程；数据库只允许明确教学测试库。 */
final class ReliableHttpIT {
    private static final ObjectMapper JSON = new ObjectMapper();
    private DatabaseSettings settings;

    @BeforeEach
    void prepareOnlyTheExplicitTestDatabase() throws Exception {
        String url = System.getenv("FACTORYOS_TEST_JDBC_URL");
        if (url == null || !url.matches("jdbc:mysql://(?:127\\.0\\.0\\.1|localhost):[0-9]{1,5}"
                + "/factoryos_teaching_test(?:\\?[^\\r\\n]*)?")) {
            throw new StoreException("HTTP tests require factoryos_teaching_test");
        }
        settings = new DatabaseSettings(url, System.getenv("FACTORYOS_JDBC_USER"),
                System.getenv("FACTORYOS_JDBC_PASSWORD"));
        new JdbcRequestService(settings).close(); // 真迁移完成后才清理隔离测试数据。
        clear();
    }

    @AfterEach
    void clearOnlyThisTestsFacts() throws Exception {
        if (settings != null) {
            clear();
        }
    }

    @Test
    void servletAndBootShareDurableRequestResultsAcrossRestart() throws Exception {
        try (ConfigurableApplicationContext context = boot();
                JdbcRequestService service = new JdbcRequestService(settings);
                ServletServer servlet = new ServletServer(service, 0);
                HttpClient client = client()) {
            List<String> commands = Files.readAllLines(Path.of("fixtures/golden-input.txt"),
                    StandardCharsets.UTF_8).stream()
                    .filter(line -> !line.isBlank() && !line.startsWith("#")).toList();
            List<String> expected = Files.readAllLines(Path.of("fixtures/golden-output.txt"),
                    StandardCharsets.UTF_8);
            for (int i = 0; i < commands.size(); i++) {
                Reply current = post(client, endpoint(context), "HTTP-" + i, commands.get(i));
                Reply previous = post(client, URI.create("http://127.0.0.1:" + servlet.port()
                        + "/commands"), "HTTP-" + i, commands.get(i));
                assertEquals(current, previous);
                assertEquals(200, current.status());
                assertEquals(expected.get(i), current.body().get("result").textValue());
            }
            assertEquals(409, post(client, endpoint(context), "HTTP-0",
                    "material add OTHER RAW").status());
            assertEquals(409, post(client, endpoint(context), "NEW-RECEIVE",
                    "purchase receive P-100").status());
        }
        try (ConfigurableApplicationContext restarted = boot(); HttpClient client = client()) {
            assertEquals("OK material WOOD-BOARD RAW", post(client, endpoint(restarted),
                    "HTTP-0", "material add WOOD-BOARD RAW").body().get("result").textValue());
            assertEquals("STOCK WOOD-BOARD 80", post(client, endpoint(restarted),
                    "FINAL-WOOD", "stock WOOD-BOARD").body().get("result").textValue());
            assertEquals("STOCK SHELF 10", post(client, endpoint(restarted),
                    "FINAL-SHELF", "stock SHELF").body().get("result").textValue());
        }
    }

    @Test
    void independentHttpRequestsCannotCompleteFifteenPiecesFromTenRaw() throws Exception {
        try (JdbcRequestService seed = new JdbcRequestService(settings)) {
            for (String command : List.of("material add WOOD RAW", "material add SHELF PRODUCT",
                    "purchase create P WOOD 10", "purchase receive P",
                    "production create T8 SHELF WOOD 8 1", "production create T7 SHELF WOOD 7 1")) {
                seed.execute(command);
            }
        }
        try (ConfigurableApplicationContext context = boot(); HttpClient client = client();
                var workers = Executors.newFixedThreadPool(2)) {
            CyclicBarrier start = new CyclicBarrier(2);
            var eight = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return post(client, endpoint(context), "ISSUE-8", "production complete T8");
            });
            var seven = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return post(client, endpoint(context), "ISSUE-7", "production complete T7");
            });
            Reply a = eight.get(10, TimeUnit.SECONDS);
            Reply b = seven.get(10, TimeUnit.SECONDS);
            int successfulPieces = (a.status() == 200 ? 8 : 0) + (b.status() == 200 ? 7 : 0);
            assertTrue(successfulPieces == 8 || successfulPieces == 7);
            assertEquals(1, (a.status() == 200 ? 1 : 0) + (b.status() == 200 ? 1 : 0));
            Reply rejected = a.status() == 200 ? b : a;
            assertEquals(409, rejected.status());
            assertEquals("INSUFFICIENT_STOCK", rejected.body().get("code").textValue());
            assertEquals("STOCK WOOD " + (10 - successfulPieces), post(client, endpoint(context),
                    "QUERY-RAW", "stock WOOD").body().get("result").textValue());
            assertEquals("STOCK SHELF " + successfulPieces, post(client, endpoint(context),
                    "QUERY-PRODUCT", "stock SHELF").body().get("result").textValue());
            assertEquals(a, post(client, endpoint(context), "ISSUE-8", "production complete T8"));
        }
    }

    @Test
    void independentReliableCliProcessesReuseSuccessAndPreserveAllFacts() throws Exception {
        ProcessResult first = cli(Files.readString(Path.of("fixtures/requests-input.txt"),
                StandardCharsets.UTF_8));
        assertEquals(0, first.exitCode(), first.output());
        assertEquals(Files.readString(Path.of("fixtures/requests-output.txt"),
                StandardCharsets.UTF_8), first.output());
        ProcessResult restarted = cli("request R-P-RECEIVE purchase receive P-100\n"
                + "request\tR-T-COMPLETE\tproduction complete T-10\nstock WOOD-BOARD\nstock SHELF\n");
        assertEquals(0, restarted.exitCode(), restarted.output());
        assertEquals("OK purchase P-100 RECEIVED\nOK production T-10 COMPLETED\n"
                + "STOCK WOOD-BOARD 80\nSTOCK SHELF 10\n", restarted.output());
    }

    @Test
    void reliableCliFailureFixtureKeepsOriginalRequestAndUnknownMaterialAbsent() throws Exception {
        ProcessResult actual = cli(Files.readString(Path.of("fixtures/requests-failures-input.txt"),
                StandardCharsets.UTF_8));
        assertEquals(1, actual.exitCode());
        List<String> expected = Files.readAllLines(Path.of("fixtures/requests-failures-output.txt"),
                StandardCharsets.UTF_8);
        List<String> lines = actual.output().lines().toList();
        assertEquals(expected.size(), lines.size());
        for (int i = 0; i < expected.size(); i++) {
            if (expected.get(i).endsWith(" <message>")) {
                String prefix = expected.get(i).replace("<message>", "");
                assertTrue(lines.get(i).startsWith(prefix));
                assertTrue(!lines.get(i).substring(prefix.length()).isBlank());
            } else {
                assertEquals(expected.get(i), lines.get(i));
            }
        }
    }

    private ConfigurableApplicationContext boot() {
        return FactoryWeb.start("--server.port=0", "--spring.main.banner-mode=off",
                "--logging.level.root=OFF", "--factoryos.store=reliable-mysql",
                "--factoryos.jdbc-url=" + settings.url());
    }

    private static URI endpoint(ConfigurableApplicationContext context) {
        return URI.create("http://127.0.0.1:"
                + ((ServletWebServerApplicationContext) context).getWebServer().getPort() + "/commands");
    }

    private static HttpClient client() {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    }

    private static Reply post(HttpClient client, URI endpoint, String key, String command)
            throws Exception {
        HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json").header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(Map.of("command", command))))
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return new Reply(response.statusCode(), JSON.readTree(response.body()));
    }

    private ProcessResult cli(String input) throws Exception {
        String executable = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        ProcessBuilder builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", executable)
                .toString(), "-Dfile.encoding=UTF-8", "-cp", System.getProperty("java.class.path"),
                FactoryOS.class.getName(), "--requests-mysql");
        builder.environment().put("FACTORYOS_JDBC_URL", settings.url());
        Process process = builder.start();
        try {
            try (var inputStream = process.getOutputStream()) {
                inputStream.write(input.getBytes(StandardCharsets.UTF_8));
            }
            assertTrue(process.waitFor(15, TimeUnit.SECONDS), "reliable CLI exceeded timeout");
            return new ProcessResult(process.exitValue(), new String(process.getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8).replace("\r\n", "\n"));
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private void clear() throws Exception {
        try (var connection = DriverManager.getConnection(settings.url(), settings.user(), settings.password());
                var statement = connection.createStatement()) {
            statement.setQueryTimeout(5);
            statement.executeUpdate("DELETE FROM request_audit");
            statement.executeUpdate("DELETE FROM production_completion_receipt");
            statement.executeUpdate("DELETE FROM production_outbox");
            statement.executeUpdate("DELETE FROM request_result");
            statement.executeUpdate("DELETE FROM command_journal");
        }
    }

    private record Reply(int status, JsonNode body) {
    }

    private record ProcessResult(int exitCode, String output) {
    }
}
