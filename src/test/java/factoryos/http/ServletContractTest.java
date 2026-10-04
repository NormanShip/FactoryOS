package factoryos.http;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import factoryos.application.FactoryApplication;
import factoryos.persistence.FileCommandStore;
import factoryos.persistence.MemoryCommandStore;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 全部协议断言经过真实Tomcat监听和JDK客户端，不直接调用Servlet。 */
final class ServletContractTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path directory;

    @Test
    void goldenFixtureUsesExactlyTheCliResultsOverRealHttp() throws Exception {
        try (FactoryApplication application = new FactoryApplication(new MemoryCommandStore());
                ServletServer server = new ServletServer(application, 0);
                HttpClient client = client()) {
            assertTrue(server.port() > 0);
            List<String> commands = commands("golden-input.txt");
            List<String> expected = fixture("golden-output.txt").lines().toList();
            assertEquals(expected.size(), commands.size());
            for (int index = 0; index < commands.size(); index++) {
                HttpReply response = command(client, server, commands.get(index));
                assertEquals(200, response.status(), commands.get(index));
                assertEquals(expected.get(index), response.body().get("result").textValue());
                assertTrue(response.body().get("code").isNull());
                assertTrue(response.body().get("message").isNull());
            }
        }
    }

    @Test
    void failureFixturePreservesBalancesAndDocumentStates() throws Exception {
        try (FactoryApplication application = new FactoryApplication(new MemoryCommandStore());
                ServletServer server = new ServletServer(application, 0);
                HttpClient client = client()) {
            List<String> commands = commands("failures-input.txt");
            List<String> expected = fixture("failures-output.txt").lines().toList();
            assertEquals(expected.size(), commands.size());
            for (int index = 0; index < commands.size(); index++) {
                HttpReply response = command(client, server, commands.get(index));
                String expectedLine = expected.get(index);
                if (expectedLine.startsWith("ERROR ")) {
                    assertRefusal(response, 409, expectedLine.split(" ", 3)[1]);
                } else {
                    assertEquals(200, response.status(), commands.get(index));
                    assertEquals(expectedLine, response.body().get("result").textValue());
                }
            }
        }
    }

    @Test
    void rejectsMalformedSchemasBeforeChangingTheFactory() throws Exception {
        List<String> invalidRequests = List.of("", "null", "[]", "{}", "{",
                "{\"command\":null}", "{\"command\":7}", "{\"command\":1.5}",
                "{\"command\":true}", "{\"command\":[]}", "{\"command\":{}}",
                "{\"command\":\"\"}", "{\"command\":\"  \"}",
                "{\"command\":\"material add WOOD RAW\",\"extra\":1}",
                "{\"command\":\"material add WOOD RAW\",\"command\":\"stock WOOD\"}",
                "{\"command\":\"material add WOOD RAW\"} {}",
                "{\"command\":\"material add WOOD RAW\"} null",
                "{\"command\":\"material add WOOD RAW\\nstock WOOD\"}",
                "{\"command\":\"material add WOOD RAW\\r\"}",
                "{\"command\":\"material add WOOD RAW\"} trailing");
        try (FactoryApplication application = new FactoryApplication(new MemoryCommandStore());
                ServletServer server = new ServletServer(application, 0);
                HttpClient client = client()) {
            for (String request : invalidRequests) {
                assertRefusal(post(client, server, request.getBytes(StandardCharsets.UTF_8),
                        "application/json"), 400, "INVALID_INPUT");
                assertRefusal(command(client, server, "stock WOOD"), 404, "NOT_FOUND");
            }
            assertEquals("OK material WOOD RAW",
                    command(client, server, "material add WOOD RAW").body().get("result").textValue());
        }
    }

    @Test
    void validatesByteLimitUtf8AndCommandCharacterLimit() throws Exception {
        try (FactoryApplication application = new FactoryApplication(new MemoryCommandStore());
                ServletServer server = new ServletServer(application, 0);
                HttpClient client = client()) {
            command(client, server, "material add WOOD RAW");
            String request = "{\"command\":\"stock WOOD\"}";
            String atByteLimit = request + " ".repeat(HttpPayload.MAX_BODY_BYTES - request.length());
            assertEquals(200, post(client, server, atByteLimit.getBytes(StandardCharsets.UTF_8),
                    "application/json").status());
            assertRefusal(post(client, server, (atByteLimit + " ").getBytes(StandardCharsets.UTF_8),
                    "application/json"), 400, "INVALID_INPUT");
            assertRefusal(post(client, server, new byte[] {(byte) 0xc3, (byte) 0x28},
                    "application/json"), 400, "INVALID_INPUT");
            String atCommandLimit = "stock WOOD" + " ".repeat(512 - "stock WOOD".length());
            assertEquals("STOCK WOOD 0", command(client, server, atCommandLimit)
                    .body().get("result").textValue());
            assertRefusal(command(client, server, atCommandLimit + " "), 400, "INVALID_INPUT");
            assertEquals("STOCK WOOD 0", command(client, server, "stock WOOD")
                    .body().get("result").textValue());
        }
    }

    @Test
    void requiresJsonAndUtf8InsteadOfGuessingTheBodyFormat() throws Exception {
        byte[] body = "{\"command\":\"material add WOOD RAW\"}".getBytes(StandardCharsets.UTF_8);
        try (FactoryApplication application = new FactoryApplication(new MemoryCommandStore());
                ServletServer server = new ServletServer(application, 0);
                HttpClient client = client()) {
            assertRefusal(post(client, server, body, null), 400, "INVALID_INPUT");
            for (String mediaType : List.of("text/plain", "application/json;charset=ISO-8859-1",
                    "application/json;charset=UTF-8;extra=1", "application/json;charset=\"UTF\"-8")) {
                assertRefusal(post(client, server, body, mediaType), 400, "INVALID_INPUT");
            }
            assertEquals(200, post(client, server, body, "application/json; charset=\"UTF-8\"").status());
            assertEquals("STOCK WOOD 0", command(client, server, "stock WOOD")
                    .body().get("result").textValue());
        }
    }

    @Test
    void separatesInputUnknownReferenceAndStateConflict() throws Exception {
        try (FactoryApplication application = new FactoryApplication(new MemoryCommandStore());
                ServletServer server = new ServletServer(application, 0);
                HttpClient client = client()) {
            assertRefusal(command(client, server, "unknown"), 400, "INVALID_INPUT");
            assertRefusal(command(client, server, "purchase show MISSING"), 404, "NOT_FOUND");
            command(client, server, "material add WOOD RAW");
            assertRefusal(command(client, server, "material add WOOD RAW"), 409, "DUPLICATE_ID");
            command(client, server, "purchase create P1 WOOD 10");
            command(client, server, "purchase receive P1");
            assertRefusal(command(client, server, "purchase receive P1"), 409, "STATE_CONFLICT");
            assertEquals("STOCK WOOD 10", command(client, server, "stock WOOD")
                    .body().get("result").textValue());
        }
    }

    @Test
    void realFilesystemAppendFailureBecomes503WithoutSuccessOrPartialState() throws Exception {
        Path state = directory.resolve("state.txt");
        Path pending = directory.resolve("state.txt.pending");
        try (FactoryApplication application = new FactoryApplication(new FileCommandStore(state));
                ServletServer server = new ServletServer(application, 0);
                HttpClient client = client()) {
            assertEquals(200, command(client, server, "material add WOOD RAW").status());
            byte[] committed = Files.readAllBytes(state);
            // 用真实目录占住暂存路径，让CREATE_NEW失败；默认入口没有故障开关。
            Files.createDirectory(pending);
            HttpReply refusal = command(client, server, "purchase create P1 WOOD 100");
            assertRefusal(refusal, 503, "STORAGE");
            assertFalse(refusal.body().toString().contains(directory.toString()));
            assertEquals("command storage is unavailable", refusal.body().get("message").textValue());
            assertArrayEquals(committed, Files.readAllBytes(state));
            assertTrue(Files.isDirectory(pending));
            assertRefusal(command(client, server, "purchase show P1"), 404, "NOT_FOUND");
            assertEquals("STOCK WOOD 0", command(client, server, "stock WOOD")
                    .body().get("result").textValue());
            Files.delete(pending);
            assertEquals(200, command(client, server, "purchase create P1 WOOD 100").status());
            assertEquals("PURCHASE P1 WOOD 100 OPEN", command(client, server, "purchase show P1")
                    .body().get("result").textValue());
        }
    }

    @Test
    void rejectsWrongHttpMethodWithJsonAndDoesNotExecuteIt() throws Exception {
        try (FactoryApplication application = new FactoryApplication(new MemoryCommandStore());
                ServletServer server = new ServletServer(application, 0);
                HttpClient client = client()) {
            HttpRequest request = HttpRequest.newBuilder(endpoint(server)).timeout(Duration.ofSeconds(5))
                    .GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertEquals(405, response.statusCode());
            assertEquals("POST", response.headers().firstValue("Allow").orElseThrow());
            assertRefusal(reply(response), 405, "INVALID_INPUT");
            assertRefusal(command(client, server, "stock WOOD"), 404, "NOT_FOUND");
        }
    }

    @Test
    void validatesPortAndKeepsApplicationOwnershipOutsideServer() throws Exception {
        assertEquals(8080, ServletServer.portArgument(new String[0]));
        assertEquals(65535, ServletServer.portArgument(new String[] {"65535"}));
        for (String argument : List.of("0", "-1", "65536", "8080.0", "+8080", "PORT")) {
            assertThrows(IllegalArgumentException.class,
                    () -> ServletServer.portArgument(new String[] {argument}));
        }
        assertThrows(IllegalArgumentException.class,
                () -> ServletServer.portArgument(new String[] {"8080", "extra"}));
        try (FactoryApplication application = new FactoryApplication(new MemoryCommandStore())) {
            assertThrows(IllegalArgumentException.class, () -> new ServletServer(application, -1));
            assertThrows(IllegalArgumentException.class, () -> new ServletServer(application, 65536));
            try (ServletServer server = new ServletServer(application, 0);
                    HttpClient client = client()) {
                assertEquals(200, command(client, server, "material add WOOD RAW").status());
            }
            assertEquals("STOCK WOOD 0", application.execute("stock WOOD"));
        }
    }

    private static HttpClient client() {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    }

    private static HttpReply command(HttpClient client, ServletServer server, String command)
            throws IOException, InterruptedException {
        byte[] body = JSON.writeValueAsBytes(java.util.Map.of("command", command));
        return post(client, server, body, "application/json");
    }

    private static HttpReply post(HttpClient client, ServletServer server, byte[] body, String contentType)
            throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(endpoint(server))
                .timeout(Duration.ofSeconds(5)).POST(HttpRequest.BodyPublishers.ofByteArray(body));
        if (contentType != null) {
            request.header("Content-Type", contentType);
        }
        HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        return reply(response);
    }

    private static HttpReply reply(HttpResponse<String> response) throws IOException {
        assertTrue(response.headers().firstValue("Content-Type").orElseThrow()
                .toLowerCase(java.util.Locale.ROOT).startsWith("application/json"));
        JsonNode body = JSON.readTree(response.body());
        assertTrue(body.isObject());
        assertEquals(3, body.size());
        assertTrue(body.has("result") && body.has("code") && body.has("message"));
        return new HttpReply(response.statusCode(), body);
    }

    private static void assertRefusal(HttpReply response, int status, String code) {
        assertEquals(status, response.status());
        assertEquals(code, response.body().get("code").textValue());
        assertTrue(response.body().get("result").isNull());
        assertFalse(response.body().get("message").textValue().isBlank());
    }

    private static URI endpoint(ServletServer server) {
        return URI.create("http://127.0.0.1:" + server.port() + "/commands");
    }

    private static List<String> commands(String name) throws IOException {
        return fixture(name).lines().filter(line -> !line.isBlank()
                && !line.stripLeading().startsWith("#")).toList();
    }

    private static String fixture(String name) throws IOException {
        return Files.readString(Path.of("fixtures", name), StandardCharsets.UTF_8);
    }

    private record HttpReply(int status, JsonNode body) {
    }
}
