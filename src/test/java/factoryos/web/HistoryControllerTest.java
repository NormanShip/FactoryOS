package factoryos.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import factoryos.domain.FactoryException;
import factoryos.history.CommandKind;
import factoryos.history.HistoryQuery;
import factoryos.persistence.JdbcHistoryQuery;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

/** 参数测试不伪装SQL实验；无数据库模式的响应仍经过真实Boot网络入口。 */
final class HistoryControllerTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path directory;

    @Test
    void everyKnownKindUsesDefaultCursorAndPageSize() {
        for (CommandKind kind : CommandKind.values()) {
            HistoryQuery query = HistoryController.query(Map.of("kind", new String[] {kind.name()}));
            assertEquals(kind, query.kind());
            assertEquals(0, query.after());
            assertEquals(50, query.limit());
        }
    }

    @Test
    void acceptsNonnegativeLongBoundaryAndMaximumPage() {
        HistoryQuery query = HistoryController.query(Map.of("kind", new String[] {"MATERIAL_ADD"},
                "after", new String[] {Long.toString(Long.MAX_VALUE)}, "limit", new String[] {"100"}));
        assertEquals(Long.MAX_VALUE, query.after());
        assertEquals(100, query.limit());
        assertEquals(0, HistoryController.query(Map.of("kind", new String[] {"MATERIAL_ADD"},
                "after", new String[] {"000"}, "limit", new String[] {"001"})).after());
    }

    @Test
    void requiresKnownUniqueParametersAndOneKind() {
        rejected(Map.of());
        rejected(Map.of("kind", new String[] {"UNKNOWN"}));
        rejected(Map.of("kind", new String[] {"material_add"}));
        rejected(Map.of("kind", new String[] {"MATERIAL_ADD", "MATERIAL_ADD"}));
        rejected(Map.of("kind", new String[] {"MATERIAL_ADD"}, "other", new String[] {"1"}));
        rejected(Map.of("kind", new String[] {"MATERIAL_ADD"}, "after", new String[] {"0", "0"}));
        rejected(Map.of("kind", new String[] {"MATERIAL_ADD"}, "limit", new String[] {"1", "1"}));
        rejected(Map.of("kind", new String[0]));
        rejected(Map.of("kind", new String[] {null}));
        rejected(null);
    }

    @Test
    void decimalInputsCannotBeSignedFractionalBlankOrOutOfRange() {
        for (String after : List.of("", " ", "-1", "+1", "1.0", "1 ", "１２",
                "9223372036854775808")) {
            rejected(Map.of("kind", new String[] {"MATERIAL_ADD"}, "after", new String[] {after}));
        }
        for (String limit : List.of("", "0", "-1", "+1", "1.0", "101", "2147483648")) {
            rejected(Map.of("kind", new String[] {"MATERIAL_ADD"}, "limit", new String[] {limit}));
        }
    }

    @Test
    void memoryAndFileReturnUnsupportedRatherThanFakeEmptyHistory() throws Exception {
        for (String mode : List.of("memory", "file")) {
            String[] properties = mode.equals("file")
                    ? new String[] {"--factoryos.store=file",
                            "--factoryos.file=" + directory.resolve("state.txt")}
                    : new String[] {"--factoryos.store=memory"};
            try (ConfigurableApplicationContext context = boot(properties);
                    HttpClient client = client()) {
                assertTrue(context.getBeansOfType(JdbcHistoryQuery.class).isEmpty());
                HttpResponse<String> response = client.send(HttpRequest.newBuilder(endpoint(context,
                        "kind=MATERIAL_ADD")).timeout(Duration.ofSeconds(5)).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(501, response.statusCode());
                JsonNode body = JSON.readTree(response.body());
                assertEquals(3, body.size());
                assertTrue(body.get("result").isNull());
                assertEquals("UNSUPPORTED", body.get("code").textValue());
                assertEquals("history requires mysql or reliable-mysql storage",
                        body.get("message").textValue());
            }
        }
    }

    @Test
    void missingKindAndNonGetMethodsAreTypedEvenWithoutDatabaseCapability() throws Exception {
        try (ConfigurableApplicationContext context = boot(); HttpClient client = client()) {
            HttpResponse<String> invalid = client.send(HttpRequest.newBuilder(endpoint(context, ""))
                    .timeout(Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(400, invalid.statusCode());
            assertEquals("INVALID_INPUT", JSON.readTree(invalid.body()).get("code").textValue());
            for (String method : List.of("POST", "PUT", "OPTIONS", "BREW")) {
                HttpResponse<String> response = client.send(HttpRequest.newBuilder(endpoint(context,
                        "kind=MATERIAL_ADD")).timeout(Duration.ofSeconds(5))
                        .method(method, HttpRequest.BodyPublishers.noBody()).build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(405, response.statusCode());
                assertEquals("GET", response.headers().firstValue("Allow").orElseThrow());
                assertEquals("INVALID_INPUT", JSON.readTree(response.body()).get("code").textValue());
            }
        }
    }

    private static void rejected(Map<String, String[]> parameters) {
        FactoryException failure = assertThrows(FactoryException.class,
                () -> HistoryController.query(parameters));
        assertEquals(FactoryException.Code.INVALID_INPUT, failure.code());
    }

    private static ConfigurableApplicationContext boot(String... properties) {
        String[] args = new String[properties.length + 3];
        args[0] = "--server.port=0";
        args[1] = "--spring.main.banner-mode=off";
        args[2] = "--logging.level.root=OFF";
        System.arraycopy(properties, 0, args, 3, properties.length);
        return FactoryWeb.start(args);
    }

    private static HttpClient client() {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    }

    private static URI endpoint(ConfigurableApplicationContext context, String parameters) {
        int port = ((ServletWebServerApplicationContext) context).getWebServer().getPort();
        return URI.create("http://127.0.0.1:" + port + "/history?" + parameters);
    }
}
