package factoryos;

import factoryos.application.FactoryApplication;
import factoryos.application.FactoryReplay;
import factoryos.application.port.StoreException;
import factoryos.domain.FactoryException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import factoryos.http.HttpPayload;
import factoryos.persistence.MemoryCommandStore;
import java.util.List;
import org.junit.jupiter.api.Test;

final class ReliableEntryTest {
    @Test
    void oldModesRefuseAnExplicitKeyWithoutApplyingItsCommand() {
        try (FactoryApplication application = new FactoryApplication(new MemoryCommandStore())) {
            var outcome = HttpPayload.execute(application, "material add WOOD RAW", "KEY-1");
            assertEquals(400, outcome.status());
            assertEquals("INVALID_INPUT", outcome.body().code());
            assertEquals(404, HttpPayload.execute(application, "stock WOOD").status());
        }
    }

    @Test
    void duplicateIdempotencyHeadersAreRejectedBeforeExecution() {
        assertEquals(null, HttpPayload.requestKey(List.of()));
        assertEquals("FIRST", HttpPayload.requestKey(List.of("FIRST")));
        assertThrows(FactoryException.class,
                () -> HttpPayload.requestKey(List.of("FIRST", "SECOND")));
        assertThrows(FactoryException.class,
                () -> HttpPayload.requestKey(List.of("SAME", "SAME")));
    }

    @Test
    void requestCliGrammarValidatesTheWholeLineAndPreservesOrdinaryCommands() {
        try (FactoryApplication application = new FactoryApplication(new MemoryCommandStore())) {
            assertEquals("OK material WOOD RAW",
                    FactoryOS.executeRequestLine(application, "material add WOOD RAW"));
            for (String line : List.of("request", "request KEY",
                    "stock WOOD\n", "stock WOOD\r", " ", "x".repeat(601))) {
                assertEquals(FactoryException.Code.INVALID_INPUT,
                        assertThrows(FactoryException.class,
                                () -> FactoryOS.executeRequestLine(application, line)).code());
                assertEquals("STOCK WOOD 0", application.execute("stock WOOD"));
            }
            assertEquals("idempotency keys require reliable-mysql",
                    assertThrows(FactoryException.class, () -> FactoryOS.executeRequestLine(
                            application, "request\tKEY\tstock WOOD")).getMessage());
        }
    }

    @Test
    void replayRejectsCorruptCommandLinesInsteadOfTreatingNewlinesAsTokenSeparators() {
        for (String command : List.of("material\nadd\nWOOD\nRAW", "material add WOOD RAW\r",
                " ", "x".repeat(513), "material add \uD800 RAW")) {
            assertThrows(factoryos.application.port.StoreException.class,
                    () -> FactoryReplay.restore(List.of(command)));
        }
    }
}
