package factoryos.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import factoryos.application.port.CommandExecutor;
import factoryos.history.CommandKind;
import factoryos.history.HistoryQuery;
import factoryos.persistence.DatabaseSettings;
import factoryos.persistence.JdbcHistoryQuery;
import factoryos.persistence.JdbcRequestService;
import factoryos.application.port.StoreException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

/** 真实MySQL+HTTP；不读取性能实验表，不把这些正确性检查称为计时样本。 */
final class HistoryHttpIT {
    private static final ObjectMapper JSON = new ObjectMapper();
    private DatabaseSettings settings;

    @BeforeEach
    void prepareOnlyTheExplicitTeachingTestDatabase() throws Exception {
        String url = System.getenv("FACTORYOS_TEST_JDBC_URL");
        if (url == null || !url.matches("jdbc:mysql://(?:127\\.0\\.0\\.1|localhost):[0-9]{1,5}"
                + "/factoryos_teaching_test(?:\\?[^\\r\\n]*)?")) {
            throw new StoreException("history HTTP tests require factoryos_teaching_test");
        }
        settings = new DatabaseSettings(url, System.getenv("FACTORYOS_JDBC_USER"),
                System.getenv("FACTORYOS_JDBC_PASSWORD"));
        new JdbcRequestService(settings).close();
        clear();
    }

    @AfterEach
    void clearOnlyTheOwnedTestFacts() throws Exception {
        if (settings != null) {
            clear();
        }
    }

    @Test
    void boundedPagesAreDisjointAndLaterWritesAreNotACrossPageSnapshot() throws Exception {
        seedMaterials(101);
        try (ConfigurableApplicationContext context = boot("reliable-mysql");
                HttpClient client = client()) {
            Facts before = facts();
            Reply first = get(client, context, "kind=MATERIAL_ADD&limit=100");
            assertPage(first, 100);
            Set<String> sequences = new HashSet<>();
            long previous = 0;
            for (JsonNode entry : first.body().get("entries")) {
                long sequence = Long.parseLong(entry.get("sequence").textValue());
                assertTrue(sequence > previous);
                assertTrue(sequences.add(entry.get("sequence").textValue()));
                previous = sequence;
                assertEquals("MATERIAL_ADD", entry.get("kind").textValue());
            }
            String cursor = first.body().get("nextAfter").textValue();
            assertEquals(Long.toString(previous), cursor);
            assertEquals(before, facts());
            // 新写入应在后页可见；API明确没有把首请求变成整个历史的快照。
            context.getBean(CommandExecutor.class).execute("material add LATER RAW");
            Facts afterWrite = facts();
            Reply second = get(client, context, "kind=MATERIAL_ADD&limit=100&after=" + cursor);
            assertPage(second, 2);
            assertTrue(second.body().get("nextAfter").isNull());
            assertEquals("material add RAW-100 RAW",
                    second.body().get("entries").get(0).get("command").textValue());
            assertEquals("material add LATER RAW",
                    second.body().get("entries").get(1).get("command").textValue());
            for (JsonNode entry : second.body().get("entries")) {
                assertTrue(Long.parseLong(entry.get("sequence").textValue()) > previous);
                assertTrue(sequences.add(entry.get("sequence").textValue()));
            }
            assertEquals(102, sequences.size());
            assertEquals(afterWrite, facts());
        }
    }

    @Test
    void emptyAndLongMaxCursorPagesAndRejectedRequestsDoNotModifyFacts() throws Exception {
        try (ConfigurableApplicationContext context = boot("reliable-mysql");
                HttpClient client = client()) {
            Facts before = facts();
            Reply empty = get(client, context, "kind=PURCHASE_RECEIVE");
            assertPage(empty, 0);
            assertTrue(empty.body().get("nextAfter").isNull());
            Reply max = get(client, context, "kind=MATERIAL_ADD&after=" + Long.MAX_VALUE);
            assertPage(max, 0);
            assertTrue(max.body().get("nextAfter").isNull());
            for (String query : List.of("", "kind=UNKNOWN", "kind=material_add", "kind=",
                    "kind=MATERIAL_ADD&kind=MATERIAL_ADD", "kind=MATERIAL_ADD&unknown=1",
                    "kind=MATERIAL_ADD&after=-1", "kind=MATERIAL_ADD&after=%2B1",
                    "kind=MATERIAL_ADD&after=9223372036854775808", "kind=MATERIAL_ADD&after=1.0",
                    "kind=MATERIAL_ADD&after=0&after=0", "kind=MATERIAL_ADD&limit=0",
                    "kind=MATERIAL_ADD&limit=101", "kind=MATERIAL_ADD&limit=1&limit=1")) {
                assertRefusal(get(client, context, query), 400, "INVALID_INPUT");
                assertEquals(before, facts());
            }
            HttpRequest post = HttpRequest.newBuilder(endpoint(context, "kind=MATERIAL_ADD"))
                    .timeout(Duration.ofSeconds(5)).POST(HttpRequest.BodyPublishers.noBody()).build();
            HttpResponse<String> refused = client.send(post, HttpResponse.BodyHandlers.ofString());
            assertEquals("GET", refused.headers().firstValue("Allow").orElseThrow());
            assertRefusal(reply(refused), 405, "INVALID_INPUT");
            assertEquals(before, facts());
        }
    }

    @Test
    void mysqlModeAlsoQueriesHistoryAndContextClosesTheActualQueryService() throws Exception {
        JdbcHistoryQuery query;
        try (ConfigurableApplicationContext context = boot("mysql"); HttpClient client = client()) {
            assertEquals(1, context.getBeansOfType(JdbcHistoryQuery.class).size());
            query = context.getBean(JdbcHistoryQuery.class);
            context.getBean(CommandExecutor.class).execute("material add WOOD RAW");
            Reply page = get(client, context, "kind=MATERIAL_ADD&limit=1");
            assertPage(page, 1);
            assertTrue(page.body().get("nextAfter").isNull());
            assertEquals("material add WOOD RAW",
                    page.body().get("entries").get(0).get("command").textValue());
        }
        assertThrows(StoreException.class,
                () -> query.page(new HistoryQuery(CommandKind.MATERIAL_ADD, 0, 1)));
    }

    @Test
    void closedHistoryQueryReturns503WithoutConnectionDetailsOrFactChanges() throws Exception {
        seedMaterials(1);
        try (ConfigurableApplicationContext context = boot("reliable-mysql");
                HttpClient client = client()) {
            Facts before = facts();
            context.getBean(JdbcHistoryQuery.class).close();
            Reply unavailable = get(client, context, "kind=MATERIAL_ADD");
            assertRefusal(unavailable, 503, "STORAGE");
            assertEquals("history storage is unavailable",
                    unavailable.body().get("message").textValue());
            assertFalse(unavailable.body().toString().contains(settings.url()));
            assertFalse(unavailable.body().toString().contains(settings.password()));
            assertEquals(before, facts());
        }
    }

    private void seedMaterials(int count) {
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            for (int index = 0; index < count; index++) {
                assertEquals("OK material RAW-" + index + " RAW",
                        service.execute("material add RAW-" + index + " RAW"));
            }
        }
    }

    private ConfigurableApplicationContext boot(String mode) {
        return FactoryWeb.start("--server.port=0", "--spring.main.banner-mode=off",
                "--logging.level.root=OFF", "--factoryos.store=" + mode,
                "--factoryos.jdbc-url=" + settings.url());
    }

    private static void assertPage(Reply reply, int size) {
        assertEquals(200, reply.status());
        assertEquals(2, reply.body().size());
        assertTrue(reply.body().get("entries").isArray());
        assertEquals(size, reply.body().get("entries").size());
        assertTrue(reply.body().get("nextAfter").isNull() || reply.body().get("nextAfter").isTextual());
        for (JsonNode entry : reply.body().get("entries")) {
            assertEquals(3, entry.size());
            assertTrue(entry.get("sequence").isTextual());
            assertTrue(entry.get("sequence").textValue().matches("[1-9][0-9]*"));
            assertTrue(entry.get("kind").isTextual());
            assertTrue(entry.get("command").isTextual());
        }
    }

    private static void assertRefusal(Reply reply, int status, String code) {
        assertEquals(status, reply.status());
        assertEquals(3, reply.body().size());
        assertTrue(reply.body().get("result").isNull());
        assertEquals(code, reply.body().get("code").textValue());
        assertFalse(reply.body().get("message").textValue().isBlank());
    }

    private static HttpClient client() {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    }

    private static Reply get(HttpClient client, ConfigurableApplicationContext context, String query)
            throws Exception {
        return reply(client.send(HttpRequest.newBuilder(endpoint(context, query))
                .timeout(Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.ofString()));
    }

    private static Reply reply(HttpResponse<String> response) throws Exception {
        assertTrue(response.headers().firstValue("Content-Type").orElseThrow()
                .toLowerCase(Locale.ROOT).startsWith("application/json"));
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        return new Reply(response.statusCode(), JSON.readTree(response.body()));
    }

    private static URI endpoint(ConfigurableApplicationContext context, String query) {
        int port = ((ServletWebServerApplicationContext) context).getWebServer().getPort();
        return URI.create("http://127.0.0.1:" + port + "/history?" + query);
    }

    private Facts facts() throws Exception {
        try (var connection = DriverManager.getConnection(
                    settings.url(), settings.user(), settings.password());
                var statement = connection.createStatement()) {
            statement.setQueryTimeout(5);
            try (var result = statement.executeQuery("SELECT (SELECT COUNT(*) FROM command_journal),"
                    + "(SELECT COUNT(*) FROM request_result)")) {
                assertTrue(result.next());
                return new Facts(result.getLong(1), result.getLong(2));
            }
        }
    }

    private void clear() throws Exception {
        try (var connection = DriverManager.getConnection(
                    settings.url(), settings.user(), settings.password());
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

    private record Facts(long journal, long requestResults) {
    }
}
