package factoryos.web;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import factoryos.application.FactoryApplication;
import factoryos.http.HttpPayload;
import factoryos.http.ServletServer;
import factoryos.persistence.FileCommandStore;
import factoryos.persistence.MemoryCommandStore;
import factoryos.application.port.StoreException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.catalina.connector.Connector;
import org.apache.coyote.AbstractProtocol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.web.embedded.tomcat.TomcatWebServer;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

/** 每个HTTP断言经过真实随机端口；同一输入同时经过Servlet与Boot作行为对照。 */
final class BootContractTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path directory;

    @Test
    void optInWorkshopUsesRealCommandsAndNeverSeedsFileStorage() throws Exception {
        try (var context = boot("--factoryos.sample=true"); var client = client()) {
            var url = endpoint(context).resolve("/workbench");
            var request = HttpRequest.newBuilder(url).GET().build();
            var reply = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertEquals(200, reply.statusCode());
            assertEquals("no-store", reply.headers().firstValue("Cache-Control").orElseThrow());
            var state = JSON.readTree(reply.body());
            assertEquals("LOCAL_TEACHING", state.path("role").asText());
            assertEquals("memory", state.path("mode").asText());
            assertEquals(3, state.at("/snapshot/warehouses").size());
            assertEquals(8, state.at("/snapshot/materials").size());
            assertEquals(200, command(client, endpoint(context), "warehouse add FOUR").status());
            var updated = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertEquals("FOUR", JSON.readTree(updated.body()).at("/snapshot/warehouses/3").asText());
        }
        Path file = directory.resolve("keep-empty.txt");
        startupFailure("factoryos.sample requires factoryos.store=memory", "--factoryos.sample=true",
                "--factoryos.store=file", "--factoryos.file=" + file);
        assertFalse(Files.exists(file));
    }

    @Test
    void explicitAndDuplicateKeysAreNotSilentlyIgnoredInOldModes() throws Exception {
        try (ConfigurableApplicationContext context = boot();
                FactoryApplication manual = new FactoryApplication(new MemoryCommandStore());
                ServletServer servlet = new ServletServer(manual, 0);
                HttpClient client = client()) {
            for (URI entrance : List.of(endpoint(context), endpoint(servlet))) {
                for (List<String> keys : List.of(List.of("K1"), List.of("K1", "K2"))) {
                    HttpRequest.Builder request = HttpRequest.newBuilder(entrance)
                            .timeout(Duration.ofSeconds(5)).header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(
                                    Map.of("command", "material add WOOD RAW"))));
                    keys.forEach(key -> request.header("Idempotency-Key", key));
                    HttpReply actual = reply(client.send(request.build(),
                            HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)));
                    assertRefusal(actual, 400, "INVALID_INPUT");
                    assertEquals(keys.size() == 1 ? "idempotency keys require reliable-mysql"
                            : "exactly one Idempotency-Key is allowed",
                            actual.body().get("message").textValue());
                    assertRefusal(command(client, entrance, "stock WOOD"), 404, "NOT_FOUND");
                }
            }
        }
    }

    @Test
    void controlledWorkflowAndRefusalsMatchServletAndCli() throws Exception {
        for (String prefix : List.of("workflow", "workflow-failures", "reservation", "reservation-failures",
                "warehouse", "warehouse-failures")) {
            try (ConfigurableApplicationContext context = boot();
                    FactoryApplication manual = new FactoryApplication(new MemoryCommandStore());
                    ServletServer servlet = new ServletServer(manual, 0);
                    HttpClient client = client()) {
                assertFixture(client, endpoint(context), endpoint(servlet), prefix);
            }
        }
    }

    @Test
    void goldenFixtureMatchesServletAndCliOverRealHttp() throws Exception {
        try (ConfigurableApplicationContext context = boot();
                FactoryApplication manual = new FactoryApplication(new MemoryCommandStore());
                ServletServer servlet = new ServletServer(manual, 0);
                HttpClient client = client()) {
            assertFixture(client, endpoint(context), endpoint(servlet), "golden");
        }
    }

    @Test
    void refusalFixturePreservesTheSameBalancesAndDocumentStates() throws Exception {
        try (ConfigurableApplicationContext context = boot();
                FactoryApplication manual = new FactoryApplication(new MemoryCommandStore());
                ServletServer servlet = new ServletServer(manual, 0);
                HttpClient client = client()) {
            assertFixture(client, endpoint(context), endpoint(servlet), "failures");
        }
    }

    @Test
    void malformedSchemasMatchServletAndDoNotCreateMaterial() throws Exception {
        List<String> requests = List.of("", "null", "[]", "{}", "{",
                "{\"command\":null}", "{\"command\":7}", "{\"command\":1.5}",
                "{\"command\":true}", "{\"command\":[]}", "{\"command\":{}}",
                "{\"command\":\"\"}", "{\"command\":\"  \"}",
                "{\"command\":\"material add WOOD RAW\",\"extra\":1}",
                "{\"command\":\"material add WOOD RAW\",\"command\":\"stock WOOD\"}",
                "{\"command\":\"material add WOOD RAW\"} {}",
                "{\"command\":\"material add WOOD RAW\"} null",
                "{\"command\":\"material add WOOD RAW\\nstock WOOD\"}",
                "{\"command\":\"material add WOOD RAW\\r\"}");
        try (ConfigurableApplicationContext context = boot();
                FactoryApplication manual = new FactoryApplication(new MemoryCommandStore());
                ServletServer servlet = new ServletServer(manual, 0);
                HttpClient client = client()) {
            for (String request : requests) {
                HttpReply actual = post(client, endpoint(context),
                        request.getBytes(StandardCharsets.UTF_8), "application/json");
                HttpReply previous = post(client, endpoint(servlet),
                        request.getBytes(StandardCharsets.UTF_8), "application/json");
                assertEquals(previous, actual);
                assertRefusal(actual, 400, "INVALID_INPUT");
                assertRefusal(command(client, endpoint(context), "stock WOOD"), 404, "NOT_FOUND");
            }
        }
    }

    @Test
    void byteUtf8AndCharacterBoundariesMatchServlet() throws Exception {
        try (ConfigurableApplicationContext context = boot();
                FactoryApplication manual = new FactoryApplication(new MemoryCommandStore());
                ServletServer servlet = new ServletServer(manual, 0);
                HttpClient client = client()) {
            URI current = endpoint(context);
            URI previous = endpoint(servlet);
            assertEquals(command(client, previous, "material add WOOD RAW"),
                    command(client, current, "material add WOOD RAW"));
            String json = "{\"command\":\"stock WOOD\"}";
            String limit = json + " ".repeat(HttpPayload.MAX_BODY_BYTES - json.length());
            HttpReply atLimit = post(client, current,
                    limit.getBytes(StandardCharsets.UTF_8), "application/json");
            assertEquals(200, atLimit.status());
            assertEquals(post(client, previous,
                    limit.getBytes(StandardCharsets.UTF_8), "application/json"), atLimit);
            for (byte[] invalid : List.of((limit + " ").getBytes(StandardCharsets.UTF_8),
                    new byte[] {(byte) 0xc3, (byte) 0x28})) {
                HttpReply actual = post(client, current, invalid, "application/json");
                assertRefusal(actual, 400, "INVALID_INPUT");
                assertEquals(post(client, previous, invalid, "application/json"), actual);
            }
            String commandLimit = "stock WOOD" + " ".repeat(512 - "stock WOOD".length());
            assertEquals("STOCK WOOD 0", command(client, current, commandLimit)
                    .body().get("result").textValue());
            assertEquals(command(client, previous, commandLimit),
                    command(client, current, commandLimit));
            HttpReply tooLong = command(client, current, commandLimit + " ");
            assertRefusal(tooLong, 400, "INVALID_INPUT");
            assertEquals(command(client, previous, commandLimit + " "), tooLong);
            assertEquals("STOCK WOOD 0", command(client, current, "stock WOOD")
                    .body().get("result").textValue());
        }
    }

    @Test
    void mediaTypeFailuresStay400InsteadOfFramework415() throws Exception {
        byte[] input = JSON.writeValueAsBytes(Map.of("command", "material add WOOD RAW"));
        try (ConfigurableApplicationContext context = boot();
                FactoryApplication manual = new FactoryApplication(new MemoryCommandStore());
                ServletServer servlet = new ServletServer(manual, 0);
                HttpClient client = client()) {
            URI current = endpoint(context);
            URI previous = endpoint(servlet);
            HttpReply missingType = post(client, current, input, null);
            assertRefusal(missingType, 400, "INVALID_INPUT");
            assertEquals(post(client, previous, input, null), missingType);
            for (String type : List.of("text/plain", "application/json;charset=ISO-8859-1",
                    "application/json;charset=UTF-8;extra=1", "application/json;charset=\"UTF\"-8")) {
                HttpReply actual = post(client, current, input, type);
                assertRefusal(actual, 400, "INVALID_INPUT");
                assertEquals(post(client, previous, input, type), actual);
            }
            assertEquals(post(client, previous, input, "application/json; charset=\"UTF-8\""),
                    post(client, current, input, "application/json; charset=\"UTF-8\""));
            assertEquals("STOCK WOOD 0", command(client, current, "stock WOOD")
                    .body().get("result").textValue());
        }
    }

    @Test
    void inputUnknownReferenceAndStateConflictKeepTheirStatuses() throws Exception {
        try (ConfigurableApplicationContext context = boot();
                HttpClient client = client()) {
            URI current = endpoint(context);
            assertRefusal(command(client, current, "unknown"), 400, "INVALID_INPUT");
            assertRefusal(command(client, current, "purchase show MISSING"), 404, "NOT_FOUND");
            assertEquals(200, command(client, current, "material add WOOD RAW").status());
            assertRefusal(command(client, current, "material add WOOD RAW"), 409, "DUPLICATE_ID");
            assertEquals(200, command(client, current, "material add SHELF PRODUCT").status());
            assertRefusal(command(client, current, "purchase create WRONG SHELF 1"), 400, "WRONG_KIND");
            assertEquals(200, command(client, current, "purchase create P1 WOOD 10").status());
            assertEquals(200, command(client, current, "purchase receive P1").status());
            assertRefusal(command(client, current, "purchase receive P1"), 409, "STATE_CONFLICT");
            assertEquals("STOCK WOOD 10", command(client, current, "stock WOOD")
                    .body().get("result").textValue());
        }
    }

    @Test
    void realFileAppendFailureMatchesServlet503AndLeavesNoPartialState() throws Exception {
        Path currentState = directory.resolve("boot-state.txt");
        Path previousState = directory.resolve("servlet-state.txt");
        try (ConfigurableApplicationContext context = boot("--factoryos.store=file",
                    "--factoryos.file=" + currentState);
                FactoryApplication manual = new FactoryApplication(new FileCommandStore(previousState));
                ServletServer servlet = new ServletServer(manual, 0);
                HttpClient client = client()) {
            HttpReply current = exerciseAppendFailure(client, endpoint(context), currentState);
            HttpReply previous = exerciseAppendFailure(client, endpoint(servlet), previousState);
            assertEquals(previous, current);
        }
    }

    @Test
    void nonPostMethodsKeepTyped405AndAllowPost() throws Exception {
        try (ConfigurableApplicationContext context = boot(
                    "--spring.mvc.dispatch-options-request=false");
                FactoryApplication manual = new FactoryApplication(new MemoryCommandStore());
                ServletServer servlet = new ServletServer(manual, 0);
                HttpClient client = client()) {
            for (String method : List.of("GET", "PUT", "PATCH", "DELETE", "OPTIONS", "BREW")) {
                HttpResponse<String> actual = client.send(HttpRequest.newBuilder(endpoint(context))
                        .timeout(Duration.ofSeconds(5))
                        .method(method, HttpRequest.BodyPublishers.noBody())
                        .build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                HttpResponse<String> previous = client.send(HttpRequest.newBuilder(endpoint(servlet))
                        .timeout(Duration.ofSeconds(5))
                        .method(method, HttpRequest.BodyPublishers.noBody())
                        .build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                assertEquals("POST", actual.headers().firstValue("Allow").orElseThrow());
                assertRefusal(reply(actual), 405, "INVALID_INPUT");
                assertEquals(reply(previous), reply(actual));
            }
            assertRefusal(command(client, endpoint(context), "stock WOOD"), 404, "NOT_FOUND");
        }
    }

    @Test
    void oneApplicationBeanOwnsFileLockUntilContextCloses() throws Exception {
        Path state = directory.resolve("owned.txt");
        try (ConfigurableApplicationContext context = boot("--factoryos.store=file",
                    "--factoryos.file=" + state);
                HttpClient client = client()) {
            assertEquals(1, context.getBeansOfType(FactoryApplication.class).size());
            FactoryApplication application = context.getBean(FactoryApplication.class);
            assertEquals("OK material WOOD RAW", application.execute("material add WOOD RAW"));
            assertEquals("STOCK WOOD 0", command(client, endpoint(context), "stock WOOD")
                    .body().get("result").textValue());
            assertThrows(StoreException.class, () -> new FileCommandStore(state));
        }
        try (FactoryApplication restored = new FactoryApplication(new FileCommandStore(state))) {
            assertEquals("STOCK WOOD 0", restored.execute("stock WOOD"));
        }
    }

    @Test
    void defaultMemoryDoesNotSurviveASecondContext() throws Exception {
        try (ConfigurableApplicationContext first = boot();
                HttpClient client = client()) {
            assertEquals(200, command(client, endpoint(first), "material add WOOD RAW").status());
        }
        try (ConfigurableApplicationContext second = boot();
                HttpClient client = client()) {
            assertRefusal(command(client, endpoint(second), "stock WOOD"), 404, "NOT_FOUND");
        }
    }

    @Test
    void explicitStoreConfigurationFailsRatherThanFallingBackToMemory() {
        startupFailure("factoryos.store must be memory, file, mysql, reliable-mysql or governed-mysql", "--factoryos.store=unknown");
        startupFailure("file store requires factoryos.file=PATH", "--factoryos.store=file");
        startupFailure("file store requires factoryos.file=PATH",
                "--factoryos.store=file", "--factoryos.file=");
        startupFailure("factoryos.file requires factoryos.store=file", "--factoryos.file=unused");
        startupFailure("factoryos.file requires factoryos.store=file", "--factoryos.store=mysql",
                "--factoryos.file=unused");
    }

    @Test
    void externalServerPropertiesCannotEnlargeTheLoopbackAndConnectionBounds() {
        try (ConfigurableApplicationContext context = boot("--server.address=0.0.0.0",
                    "--server.tomcat.threads.max=99", "--server.tomcat.accept-count=999",
                    "--server.tomcat.connection-timeout=90s")) {
            ServletWebServerApplicationContext web = (ServletWebServerApplicationContext) context;
            TomcatWebServer server = (TomcatWebServer) web.getWebServer();
            Connector connector = server.getTomcat().getConnector();
            AbstractProtocol<?> protocol = (AbstractProtocol<?>) connector.getProtocolHandler();
            assertEquals("127.0.0.1", protocol.getAddress().getHostAddress());
            assertEquals(16, protocol.getMaxThreads());
            assertEquals(32, protocol.getAcceptCount());
            assertEquals(5000, protocol.getConnectionTimeout());
            assertEquals("UTF-8", connector.getURIEncoding());
        }
    }

    @Test
    void invalidPortsCannotDisableListeningOrExceedTcpRange() {
        startupFailure("server.port must be 0..65535", "--server.port=-1");
        startupFailure("server.port must be 0..65535", "--server.port=65536");
        assertThrows(RuntimeException.class, () -> boot("--server.port=PORT"));
    }

    @Test
    void mainRejectsZeroAndReleasesOwnedFileLock() {
        Path state = directory.resolve("main-zero.txt");
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> FactoryWeb.main(new String[] {"--server.port=0", "--spring.main.banner-mode=off",
                        "--logging.level.root=OFF", "--factoryos.store=file",
                        "--factoryos.file=" + state}));
        assertEquals("main requires server.port in 1..65535", failure.getMessage());
        try (FileCommandStore reopened = new FileCommandStore(state)) {
            assertEquals(List.of(), reopened.load());
        }
    }

    private HttpReply exerciseAppendFailure(HttpClient client, URI endpoint, Path state)
            throws IOException, InterruptedException {
        assertEquals(200, command(client, endpoint, "material add WOOD RAW").status());
        byte[] committed = Files.readAllBytes(state);
        Path pending = state.resolveSibling(state.getFileName() + ".pending");
        Files.createDirectory(pending);
        HttpReply refusal = command(client, endpoint, "purchase create P1 WOOD 100");
        assertRefusal(refusal, 503, "STORAGE");
        assertEquals("command storage is unavailable", refusal.body().get("message").textValue());
        assertFalse(refusal.body().toString().contains(directory.toString()));
        assertArrayEquals(committed, Files.readAllBytes(state));
        assertTrue(Files.isDirectory(pending));
        assertRefusal(command(client, endpoint, "purchase show P1"), 404, "NOT_FOUND");
        assertEquals("STOCK WOOD 0", command(client, endpoint, "stock WOOD")
                .body().get("result").textValue());
        Files.delete(pending);
        assertEquals(200, command(client, endpoint, "purchase create P1 WOOD 100").status());
        assertEquals("PURCHASE P1 WOOD 100 OPEN", command(client, endpoint, "purchase show P1")
                .body().get("result").textValue());
        return refusal;
    }

    private static void assertFixture(HttpClient client, URI current, URI previous, String prefix)
            throws IOException, InterruptedException {
        List<String> commands = fixture(prefix + "-input.txt").lines()
                .filter(line -> !line.isBlank() && !line.stripLeading().startsWith("#")).toList();
        List<String> expected = fixture(prefix + "-output.txt").lines().toList();
        assertEquals(expected.size(), commands.size());
        for (int index = 0; index < commands.size(); index++) {
            HttpReply actual = command(client, current, commands.get(index));
            assertEquals(command(client, previous, commands.get(index)), actual, commands.get(index));
            String expectedLine = expected.get(index);
            if (expectedLine.startsWith("ERROR ")) {
                String code = expectedLine.split(" ", 3)[1];
                int status = switch (code) {
                    case "INVALID_INPUT", "WRONG_KIND" -> 400;
                    case "NOT_FOUND" -> 404;
                    default -> 409;
                };
                assertRefusal(actual, status, code);
            } else {
                assertEquals(200, actual.status());
                assertEquals(expectedLine, actual.body().get("result").textValue());
                assertTrue(actual.body().get("code").isNull());
                assertTrue(actual.body().get("message").isNull());
            }
        }
    }

    private static void startupFailure(String message, String... properties) {
        RuntimeException failure = assertThrows(RuntimeException.class, () -> boot(properties));
        Throwable cause = failure;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        assertEquals(message, cause.getMessage());
    }

    private static ConfigurableApplicationContext boot(String... properties) {
        ArrayList<String> args = new ArrayList<>(List.of(
                "--spring.main.banner-mode=off", "--logging.level.root=OFF"));
        if (Arrays.stream(properties).noneMatch(value -> value.startsWith("--server.port="))) {
            args.add("--server.port=0");
        }
        args.addAll(List.of(properties));
        return FactoryWeb.start(args.toArray(String[]::new));
    }

    private static HttpClient client() {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    }

    private static HttpReply command(HttpClient client, URI endpoint, String command)
            throws IOException, InterruptedException {
        return post(client, endpoint,
                JSON.writeValueAsBytes(Map.of("command", command)), "application/json");
    }

    private static HttpReply post(HttpClient client, URI endpoint, byte[] body, String contentType)
            throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(5))
                .POST(HttpRequest.BodyPublishers.ofByteArray(body));
        if (contentType != null) {
            request.header("Content-Type", contentType);
        }
        return reply(client.send(request.build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)));
    }

    private static HttpReply reply(HttpResponse<String> response) throws IOException {
        assertTrue(response.headers().firstValue("Content-Type").orElseThrow()
                .toLowerCase(Locale.ROOT).startsWith("application/json"));
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        JsonNode body = JSON.readTree(response.body());
        assertTrue(body.isObject());
        assertEquals(3, body.size());
        assertTrue(body.has("result") && body.has("code") && body.has("message"));
        return new HttpReply(response.statusCode(), body);
    }

    private static void assertRefusal(HttpReply reply, int status, String code) {
        assertEquals(status, reply.status());
        assertEquals(code, reply.body().get("code").textValue());
        assertTrue(reply.body().get("result").isNull());
        assertFalse(reply.body().get("message").textValue().isBlank());
    }

    private static URI endpoint(ConfigurableApplicationContext context) {
        int port = ((ServletWebServerApplicationContext) context).getWebServer().getPort();
        assertTrue(port > 0);
        return URI.create("http://127.0.0.1:" + port + "/commands");
    }

    private static URI endpoint(ServletServer server) {
        return URI.create("http://127.0.0.1:" + server.port() + "/commands");
    }

    private static String fixture(String name) throws IOException {
        return Files.readString(Path.of("fixtures", name), StandardCharsets.UTF_8);
    }

    private record HttpReply(int status, JsonNode body) {
    }
}
