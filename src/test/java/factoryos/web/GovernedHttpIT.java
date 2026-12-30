package factoryos.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import factoryos.governance.TokenAuthenticator;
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
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

/** 真实HTTP、服务器私有token与MySQL；只允许明确教学测试库，不跳过治理验收。 */
final class GovernedHttpIT {
    private static final ObjectMapper JSON = new ObjectMapper();
    private DatabaseSettings settings;
    private String viewer;
    private String operator;
    private String manager;

    @BeforeEach
    void prepareOnlyExplicitTestDatabaseAndPrivateTokens() throws Exception {
        String url = System.getenv("FACTORYOS_TEST_JDBC_URL");
        if (url == null || !url.matches("jdbc:mysql://(?:127\\.0\\.0\\.1|localhost):[0-9]{1,5}"
                + "/factoryos_teaching_test(?:\\?[^\\r\\n]*)?")) {
            throw new StoreException("governed HTTP tests require factoryos_teaching_test");
        }
        viewer = System.getenv("FACTORYOS_VIEWER_TOKEN");
        operator = System.getenv("FACTORYOS_OPERATOR_TOKEN");
        manager = System.getenv("FACTORYOS_MANAGER_TOKEN");
        new TokenAuthenticator(viewer, operator, manager); // 缺少私有配置即失败，不放入启动参数。
        settings = new DatabaseSettings(url, System.getenv("FACTORYOS_JDBC_USER"),
                System.getenv("FACTORYOS_JDBC_PASSWORD"));
        new JdbcRequestService(settings).close(); // 测试setup显式用原教学迁移凭据准备V5。
        clear();
    }

    @AfterEach
    void removeOnlyIsolatedTestFacts() throws Exception {
        if (settings != null) {
            clear();
        }
    }

    @Test
    void workbenchAuthenticatesBeforeReadingAndPublishesOnlyTheCurrentRole() throws Exception {
        try (var context = boot(); var client = client()) {
            success(post(client, context, operator, "ADD", "material add WOOD RAW"), "OK material WOOD RAW");
            var before = facts();
            refusal(send(client, context, "GET", "/workbench", null, null, null, false), 401, "UNAUTHENTICATED");
            refusal(send(client, context, "GET", "/workbench", manager, null, null, true), 401, "UNAUTHENTICATED");
            var response = send(client, context, "GET", "/workbench", viewer, null, null, false);
            assertEquals(200, response.status());
            assertEquals("VIEWER", response.body().path("role").asText());
            assertEquals("governed-mysql", response.body().path("mode").asText());
            assertEquals("WOOD", response.body().at("/snapshot/materials/0/code").asText());
            assertEquals(before, facts());
        }
    }

    @Test
    void everyCommandMethodAuthenticatesBeforeMethodOrBodyAndRejectsDuplicateHeaders()
            throws Exception {
        try (ConfigurableApplicationContext context = boot(); HttpClient client = client()) {
            Facts before = facts();
            for (String method : List.of("POST", "GET", "PUT", "OPTIONS", "BREW")) {
                refusal(send(client, context, method, "/commands", null, null,
                        Map.of("command", "material add WOOD RAW"), false), 401, "UNAUTHENTICATED");
            }
            String wrong = viewer.charAt(0) == 'X' ? "Y".repeat(43) : "X".repeat(43);
            refusal(post(client, context, wrong, "WRONG", "material add WOOD RAW"),
                    401, "UNAUTHENTICATED");
            refusal(send(client, context, "POST", "/commands", operator, "DUPLICATE",
                    Map.of("command", "material add WOOD RAW"), true), 401, "UNAUTHENTICATED");
            assertEquals(before, facts());
            for (String method : List.of("GET", "OPTIONS")) {
                Reply response = send(client, context, method, "/commands", viewer, null, null, false);
                refusal(response, 405, "INVALID_INPUT");
                assertEquals("POST", response.allow());
            }
        }
    }

    @Test
    void viewerCannotWriteAndOperatorCannotApproveOrCancelBeforeDocumentLookup() throws Exception {
        try (ConfigurableApplicationContext context = boot(); HttpClient client = client()) {
            refusal(post(client, context, viewer, "VIEWER-WRITE", "material add WOOD RAW"),
                    403, "FORBIDDEN");
            for (String command : List.of("purchase approve MISSING", "purchase cancel MISSING",
                    "production approve MISSING", "production cancel MISSING")) {
                refusal(post(client, context, operator, null, command), 403, "FORBIDDEN");
            }
            Facts denied = facts();
            assertEquals(new Facts(0, 0, 0, 0, 5), denied);
            assertEquals(5, count("SELECT COUNT(*) FROM request_audit WHERE outcome_code = 'FORBIDDEN'"));
        }
    }

    @Test
    void managerRunsTheActualControlledFixtureAndPersistsServerIdentityWithFacts80And10()
            throws Exception {
        List<String> commands = Files.readAllLines(Path.of("fixtures/workflow-input.txt"),
                StandardCharsets.UTF_8).stream()
                .filter(line -> !line.isBlank() && !line.stripLeading().startsWith("#")).toList();
        List<String> expected = Files.readAllLines(Path.of("fixtures/workflow-output.txt"),
                StandardCharsets.UTF_8);
        assertEquals(expected.size(), commands.size());
        try (ConfigurableApplicationContext context = boot(); HttpClient client = client()) {
            for (int index = 0; index < commands.size(); index++) {
                success(post(client, context, manager, "FLOW-" + index, commands.get(index)),
                        expected.get(index));
            }
            assertEquals(1, count("SELECT COUNT(*) FROM production_outbox"));
            assertEquals(commands.size(), count("SELECT COUNT(*) FROM request_audit "
                    + "WHERE actor_id = 'manager' AND actor_role = 'MANAGER' "
                    + "AND outcome_code = 'SUCCESS'"));
            assertEquals(commands.size(), count("SELECT COUNT(*) FROM request_result "
                    + "WHERE actor_id = 'manager' AND actor_role = 'MANAGER'"));
            success(post(client, context, viewer, null, "stock WOOD-BOARD"), "STOCK WOOD-BOARD 80");
            success(post(client, context, viewer, null, "stock SHELF"), "STOCK SHELF 10");
        }
    }

    @Test
    void clientActorFieldAndMalformedJsonAreRejectedBeforeApplicationEffects() throws Exception {
        try (ConfigurableApplicationContext context = boot(); HttpClient client = client()) {
            Facts before = facts();
            refusal(send(client, context, "POST", "/commands", operator, "INJECTION",
                    Map.of("command", "material add WOOD RAW", "actor", "manager"), false),
                    400, "INVALID_INPUT");
            HttpRequest duplicateJson = HttpRequest.newBuilder(endpoint(context, "/commands"))
                    .timeout(Duration.ofSeconds(5)).header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + manager)
                    .POST(HttpRequest.BodyPublishers.ofString(
                            "{\"command\":\"stock WOOD\",\"command\":\"stock SHELF\"}")).build();
            refusal(reply(client.send(duplicateJson, HttpResponse.BodyHandlers.ofString())),
                    400, "INVALID_INPUT");
            assertEquals(before, facts());
        }
    }

    @Test
    void requestKeyBindsServerActorAndSameActorRetrySurvivesHttpContextReconstruction()
            throws Exception {
        try (ConfigurableApplicationContext context = boot(); HttpClient client = client()) {
            success(post(client, context, operator, "BOUND", "material add WOOD RAW"),
                    "OK material WOOD RAW");
            refusal(post(client, context, manager, "BOUND", "material add WOOD RAW"), 403, "FORBIDDEN");
            success(post(client, context, operator, "BOUND", "material add WOOD RAW"),
                    "OK material WOOD RAW");
            assertEquals(new Facts(1, 1, 0, 0, 3), facts());
            assertEquals(1, count("SELECT COUNT(*) FROM request_result WHERE request_key = 'BOUND' "
                    + "AND actor_id = 'operator' AND actor_role = 'OPERATOR'"));
            assertEquals(1, count("SELECT COUNT(*) FROM request_audit WHERE is_retry = TRUE"));
        }
        try (ConfigurableApplicationContext restarted = boot(); HttpClient client = client()) {
            success(post(client, restarted, operator, "BOUND", "material add WOOD RAW"),
                    "OK material WOOD RAW");
            assertEquals(new Facts(1, 1, 0, 0, 4), facts());
            assertEquals(2, count("SELECT COUNT(*) FROM request_audit WHERE is_retry = TRUE"));
        }
    }

    @Test
    void operatorAndManagerCannotCreateLegacyOpenDocumentsToBypassApproval() throws Exception {
        try (ConfigurableApplicationContext context = boot(); HttpClient client = client()) {
            for (String token : List.of(operator, manager)) {
                refusal(post(client, context, token, null, "purchase create P1 WOOD 100"),
                        403, "FORBIDDEN");
                refusal(post(client, context, token, null, "production create T1 SHELF WOOD 10 2"),
                        403, "FORBIDDEN");
            }
            assertEquals(new Facts(0, 0, 0, 0, 4), facts());
        }
    }

    @Test
    void historyRequiresAuthenticationIncludingOptionsAndAuthenticatedReadAddsNoAccessAudit()
            throws Exception {
        try (ConfigurableApplicationContext context = boot(); HttpClient client = client()) {
            success(post(client, context, operator, "WOOD", "material add WOOD RAW"),
                    "OK material WOOD RAW");
            Facts before = facts();
            for (String method : List.of("GET", "POST", "PUT", "OPTIONS", "BREW")) {
                refusal(send(client, context, method, "/history?kind=MATERIAL_ADD", null, null,
                        null, false), 401, "UNAUTHENTICATED");
            }
            refusal(send(client, context, "GET", "/history?kind=MATERIAL_ADD", viewer,
                    null, null, true), 401, "UNAUTHENTICATED");
            Reply page = send(client, context, "GET", "/history?kind=MATERIAL_ADD", viewer,
                    null, null, false);
            assertEquals(200, page.status());
            assertEquals(1, page.body().get("entries").size());
            assertEquals("material add WOOD RAW",
                    page.body().get("entries").get(0).get("command").textValue());
            for (String method : List.of("POST", "OPTIONS")) {
                Reply response = send(client, context, method, "/history?kind=MATERIAL_ADD", viewer,
                        null, null, false);
                refusal(response, 405, "INVALID_INPUT");
                assertEquals("GET", response.allow());
            }
            assertEquals(before, facts());
        }
    }

    private ConfigurableApplicationContext boot() {
        return FactoryWeb.start("--server.port=0", "--spring.main.banner-mode=off",
                "--logging.level.root=OFF", "--factoryos.store=governed-mysql",
                "--factoryos.jdbc-url=" + settings.url());
    }

    private static HttpClient client() {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    }

    private Reply post(HttpClient client, ConfigurableApplicationContext context, String token,
            String key, String command) throws Exception {
        return send(client, context, "POST", "/commands", token, key,
                Map.of("command", command), false);
    }

    private Reply send(HttpClient client, ConfigurableApplicationContext context, String method,
            String path, String token, String key, Map<String, String> body, boolean duplicate)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(endpoint(context, path))
                .timeout(Duration.ofSeconds(5)).header("Content-Type", "application/json");
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
            if (duplicate) {
                request.header("Authorization", "Bearer " + token);
            }
        }
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body)));
        return reply(client.send(request.build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)));
    }

    private Reply reply(HttpResponse<String> response) throws Exception {
        assertTrue(response.headers().firstValue("Content-Type").orElseThrow()
                .toLowerCase(Locale.ROOT).startsWith("application/json"));
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        assertFalse(response.body().contains(viewer));
        assertFalse(response.body().contains(operator));
        assertFalse(response.body().contains(manager));
        if (response.statusCode() == 401) {
            assertEquals("Bearer", response.headers().firstValue("WWW-Authenticate").orElseThrow());
        }
        return new Reply(response.statusCode(), JSON.readTree(response.body()),
                response.headers().firstValue("Allow").orElse(null));
    }

    private static void success(Reply response, String result) {
        assertEquals(200, response.status());
        assertEquals(3, response.body().size());
        assertEquals(result, response.body().get("result").textValue());
        assertTrue(response.body().get("code").isNull());
        assertTrue(response.body().get("message").isNull());
    }

    private static void refusal(Reply response, int status, String code) {
        assertEquals(status, response.status());
        assertEquals(3, response.body().size());
        assertTrue(response.body().get("result").isNull());
        assertEquals(code, response.body().get("code").textValue());
        assertFalse(response.body().get("message").textValue().isBlank());
    }

    private static URI endpoint(ConfigurableApplicationContext context, String path) {
        int port = ((ServletWebServerApplicationContext) context).getWebServer().getPort();
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private Facts facts() throws Exception {
        return new Facts(count("SELECT COUNT(*) FROM command_journal"),
                count("SELECT COUNT(*) FROM request_result"), count("SELECT COUNT(*) FROM production_outbox"),
                count("SELECT COUNT(*) FROM production_completion_receipt"),
                count("SELECT COUNT(*) FROM request_audit"));
    }

    private Connection connection() throws Exception {
        return DriverManager.getConnection(settings.url(), settings.user(), settings.password());
    }

    private int count(String sql) throws Exception {
        try (Connection connection = connection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(5);
            try (ResultSet row = statement.executeQuery()) {
                assertTrue(row.next());
                return row.getInt(1);
            }
        }
    }

    private void clear() throws Exception {
        try (Connection connection = connection(); var statement = connection.createStatement()) {
            statement.setQueryTimeout(5);
            statement.executeUpdate("DELETE FROM request_audit");
            statement.executeUpdate("DELETE FROM production_completion_receipt");
            statement.executeUpdate("DELETE FROM production_outbox");
            statement.executeUpdate("DELETE FROM request_result");
            statement.executeUpdate("DELETE FROM command_journal");
        }
    }

    private record Reply(int status, JsonNode body, String allow) {
    }

    private record Facts(int journal, int results, int outbox, int receipts, int audits) {
    }
}
