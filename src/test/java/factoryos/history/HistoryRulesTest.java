package factoryos.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import factoryos.domain.FactoryException;
import factoryos.FactoryOS;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.Test;

final class HistoryRulesTest {
    @Test
    void everyCurrentSuccessfulMutationHasOneHistoryKind() {
        FactoryOS factory = new FactoryOS();
        List<String> commands = List.of(
                "material add WOOD RAW", "material add SHELF PRODUCT", "stock safety WOOD 3",
                "purchase create P WOOD 20 controlled", "purchase approve P", "purchase receive P",
                "purchase create PC WOOD 1 controlled", "purchase cancel PC",
                "production create T SHELF WOOD 4 1 controlled", "production approve T",
                "production reserve T", "production release T", "production issue T", "production quality T FAIL", "production rework T",
                "production quality T PASS", "production complete T",
                "production create TC SHELF WOOD 1 1 controlled", "production cancel TC",
                "warehouse add EAST", "transfer post M WOOD MAIN EAST 1", "transfer post N WOOD EAST MAIN 1");
        EnumSet<CommandKind> actual = EnumSet.noneOf(CommandKind.class);
        for (String command : commands) {
            assertTrue(factory.execute(command).startsWith("OK "));
            actual.add(CommandKind.fromCommand(command));
        }
        assertEquals(EnumSet.allOf(CommandKind.class), actual);
        assertEquals("STOCK WOOD 16", factory.execute("stock WOOD"));
        assertEquals("STOCK SHELF 4", factory.execute("stock SHELF"));
    }

    @Test
    void whitespaceClassifiesWithoutRewritingTheFact() {
        String original = " \tproduction\t  quality T PASS \t";
        assertEquals(CommandKind.PRODUCTION_QUALITY, CommandKind.fromCommand(original));
        HistoryEntry entry = new HistoryEntry("17", CommandKind.PRODUCTION_QUALITY, original);
        assertEquals(original, entry.command());
    }

    @Test
    void readOnlyUnknownAndMultilineInputsCannotBecomeMutationMetadata() {
        for (String command : List.of("stock WOOD", "stock detail WOOD", "stock total WOOD",
                "transfer show M", "stock WOOD at EAST", "purchase show P", "production show T",
                "production unlock T", "material\nadd WOOD RAW", "purchase", "", "x".repeat(513))) {
            FactoryException refusal = assertThrows(FactoryException.class, () -> CommandKind.fromCommand(command));
            assertEquals(FactoryException.Code.INVALID_INPUT, refusal.code());
        }
        assertThrows(FactoryException.class, () -> CommandKind.fromCommand(null));
    }

    @Test
    void queryBoundsAcceptBothEndsAndRejectUnboundedPages() {
        assertEquals(0, new HistoryQuery(CommandKind.PURCHASE_RECEIVE, 0, 1).after());
        assertEquals(Long.MAX_VALUE, new HistoryQuery(CommandKind.PURCHASE_RECEIVE, Long.MAX_VALUE, 100).after());
        assertThrows(FactoryException.class, () -> new HistoryQuery(null, 0, 1));
        assertThrows(FactoryException.class, () -> new HistoryQuery(CommandKind.MATERIAL_ADD, -1, 1));
        for (int limit : List.of(Integer.MIN_VALUE, -1, 0, 101, Integer.MAX_VALUE)) {
            assertThrows(FactoryException.class, () -> new HistoryQuery(CommandKind.MATERIAL_ADD, 0, limit));
        }
    }

    @Test
    void jsonPreservesSequencesBeyondJavaScriptIntegerPrecision() throws Exception {
        HistoryEntry entry = new HistoryEntry("9007199254740993", CommandKind.MATERIAL_ADD, "material add WOOD RAW");
        HistoryPage page = new HistoryPage(List.of(entry), entry.sequence());
        var json = new ObjectMapper().readTree(new ObjectMapper().writeValueAsBytes(page));
        assertTrue(json.path("entries").get(0).path("sequence").isTextual());
        assertEquals("9007199254740993", json.path("entries").get(0).path("sequence").textValue());
        assertEquals("9007199254740993", json.path("nextAfter").textValue());
        assertNotNull(new HistoryEntry(Long.toString(Long.MAX_VALUE), CommandKind.MATERIAL_ADD, "material add WOOD RAW"));
        for (String sequence : List.of("0", "01", "-1", "9223372036854775808", "1.0")) {
            assertThrows(FactoryException.class,
                    () -> new HistoryEntry(sequence, CommandKind.MATERIAL_ADD, "material add WOOD RAW"));
        }
        assertThrows(FactoryException.class,
                () -> new HistoryEntry("1", CommandKind.PURCHASE_CREATE, "material add WOOD RAW"));
    }

    @Test
    void pageCopiesEntriesAndRejectsDuplicatesOrderChangesAndInventedCursors() {
        HistoryEntry first = new HistoryEntry("1", CommandKind.MATERIAL_ADD, "material add WOOD RAW");
        HistoryEntry second = new HistoryEntry("5", CommandKind.MATERIAL_ADD, "material add SHELF PRODUCT");
        List<HistoryEntry> source = new ArrayList<>(List.of(first, second));
        HistoryPage page = new HistoryPage(source, "5");
        source.clear();
        assertEquals(List.of(first, second), page.entries());
        assertThrows(UnsupportedOperationException.class, () -> page.entries().clear());
        assertThrows(FactoryException.class, () -> new HistoryPage(List.of(first, first), null));
        assertThrows(FactoryException.class, () -> new HistoryPage(List.of(second, first), null));
        assertThrows(FactoryException.class, () -> new HistoryPage(List.of(first), "5"));
        assertThrows(FactoryException.class, () -> new HistoryPage(List.of(), "0"));
        assertThrows(FactoryException.class, () -> new HistoryPage(java.util.Collections.nCopies(101, first), null));
        assertNull(new HistoryPage(List.of(), null).nextAfter());
        assertNull(new HistoryPage(List.of(first), null).nextAfter());
    }
}
