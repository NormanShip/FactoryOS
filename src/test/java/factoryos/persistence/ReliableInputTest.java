package factoryos.persistence;

import factoryos.application.CommandRequest;
import factoryos.application.RequestResult;
import factoryos.application.port.StoreException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import factoryos.domain.FactoryException;
import java.util.List;
import org.junit.jupiter.api.Test;

final class ReliableInputTest {
    private static final String URL = "jdbc:mysql://127.0.0.1:13306/factoryos_teaching_test";

    @Test
    void requestKeyAndCommandAreTypedValidatedAndPreciselyCompared() {
        assertEquals("stock WOOD", new CommandRequest("Key-1", "  stock WOOD  ").command());
        assertEquals("Key-1", new CommandRequest("Key-1", "stock WOOD").requestKey());
        assertFalse(new CommandRequest("KEY-1", "stock WOOD")
                .equals(new CommandRequest("key-1", "stock WOOD")));
        for (String key : new String[] {null, "", "with space", "中文", "A".repeat(65), "_START"}) {
            assertEquals(FactoryException.Code.INVALID_INPUT, assertThrows(FactoryException.class,
                    () -> new CommandRequest(key, "stock WOOD")).code());
        }
        for (String command : new String[] {null, "", "  ", "stock WOOD\nstock SHELF",
                "stock WOOD\r", "A".repeat(513), "stock \ud800"}) {
            assertEquals(FactoryException.Code.INVALID_INPUT, assertThrows(FactoryException.class,
                    () -> new CommandRequest("K", command)).code());
        }
    }

    @Test
    void resultRetainsSuccessOrTheExactBusinessRefusal() {
        assertEquals("STOCK WOOD 10", RequestResult.success("STOCK WOOD 10").valueOrThrow());
        FactoryException refusal = new FactoryException(
                FactoryException.Code.INSUFFICIENT_STOCK, "need 8 but have 2");
        RequestResult result = RequestResult.refusal(refusal);
        FactoryException replayed = assertThrows(FactoryException.class, result::valueOrThrow);
        assertEquals(refusal.code(), replayed.code());
        assertEquals(refusal.getMessage(), replayed.getMessage());
        assertThrows(IllegalArgumentException.class, () -> new RequestResult(null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> new RequestResult("OK", FactoryException.Code.STATE_CONFLICT, "conflict"));
    }

    @Test
    void databaseUrlAddsFiniteDefaultsAndPreservesExplicitBoundedTimeouts() {
        DatabaseSettings defaults = new DatabaseSettings(URL, "teaching", "not-a-real-secret");
        assertEquals(URL + "?connectTimeout=2000&socketTimeout=8000", defaults.url());
        DatabaseSettings configured = new DatabaseSettings(URL
                + "?sslMode=DISABLED&connectTimeout=1000&socketTimeout=9000",
                "teaching", "not-a-real-secret");
        assertTrue(configured.url().contains("connectTimeout=1000"));
        assertTrue(configured.url().contains("socketTimeout=9000"));
        assertEquals(1, configured.url().split("connectTimeout=", -1).length - 1);
        assertEquals(1, configured.url().split("socketTimeout=", -1).length - 1);
        assertFalse(configured.toString().contains("not-a-real-secret"));
    }

    @Test
    void rejectsAmbiguousUnboundedOrInvalidDatabaseConfiguration() {
        for (String options : List.of("connectTimeout=0", "socketTimeout=0",
                "connectTimeout=-1", "socketTimeout=infinite", "connectTimeout=30001",
                "socketTimeout=60001", "socketTimeout=8&socketTimeout=9",
                "connectTimeout=2&connectTimeout=3", "SocketTimeout=9",
                "sslMode=UNKNOWN", "allowPublicKeyRetrieval=yes", "user=other", "bad=1", "")) {
            assertThrows(StoreException.class, () -> new DatabaseSettings(
                    URL + "?" + options, "teaching", "not-a-real-secret"), options);
        }
        for (String url : List.of("jdbc:mysql://example.com:13306/factoryos_teaching_test",
                "jdbc:mysql://127.0.0.1:0/factoryos_teaching_test",
                "jdbc:mysql://127.0.0.1:65536/factoryos_teaching_test",
                URL + "?connectTimeout=2000#fragment")) {
            assertThrows(StoreException.class, () -> new DatabaseSettings(
                    url, "teaching", "not-a-real-secret"));
        }
    }
}
