package factoryos.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import factoryos.domain.FactoryException;
import factoryos.persistence.MemoryCommandStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class WorkshopSnapshotTest {
    @Test
    void readingAndRejectingNeverAppendOrChangeEarlierViews() {
        var store = new MemoryCommandStore();
        try (var app = new FactoryApplication(store)) {
            app.execute("material add WOOD RAW");
            app.execute("warehouse add EAST");
            var before = app.snapshot();
            assertTrue(before.positions().isEmpty());
            app.execute("purchase create P WOOD 10 at EAST");
            app.execute("purchase receive P");
            app.execute("stock safety WOOD 5 at EAST");
            app.execute("transfer post M WOOD EAST MAIN 3");
            var now = app.snapshot();
            assertEquals(List.of("MAIN", "EAST"), now.warehouses());
            assertEquals("EAST", now.purchases().getFirst().warehouse());
            assertEquals(new WorkshopSnapshot.Balance("EAST", "WOOD", 7, 5, 0, 2), now.positions().getLast());
            assertEquals(1, now.transfers().size());
            assertTrue(before.purchases().isEmpty());
            assertThrows(FactoryException.class, () -> app.execute("transfer post N WOOD EAST MAIN 3"));
            assertEquals(now, app.snapshot());
            assertEquals(6, store.load().size());
        }
    }

    private record Frame(String command, String result, WorkshopSnapshot snapshot) {}

    @Test
    void publishedTourMatchesEachRealJavaTransition() throws IOException {
        var seed = Files.readAllLines(Path.of("src/main/resources/workshop.txt")).stream()
                .filter(line -> !line.isBlank() && !line.startsWith("#")).toList();
        var app = FactoryReplay.restore(seed);
        var frames = new ArrayList<Frame>();
        frames.add(new Frame("", "", app.snapshot()));
        assertEquals("STOCK WOOD-BOARD ON_HAND 80 SAFETY 0 RESERVED 0 FREE 80 AT EAST",
                app.execute("stock detail WOOD-BOARD at EAST"));
        for (String action : List.of("reserve", "issue", "quality", "complete")) {
            String text = "production " + action + " T-104" + (action.equals("quality") ? " PASS" : "");
            frames.add(new Frame(text, app.execute(text), app.snapshot()));
        }
        assertEquals("STOCK STOOL 12 AT EAST", app.execute("stock STOOL at EAST"));
        assertEquals("STOCK WOOD-BOARD 56 AT EAST", app.execute("stock WOOD-BOARD at EAST"));
        var json = new ObjectMapper();
        var output = new StringBuilder("[\n");
        for (Frame frame : frames) {
            if (output.length() > 2) output.append(",\n");
            output.append("  ").append(json.writeValueAsString(frame));
        }
        var file = Files.writeString(Path.of("target/workshop-tour.json"), output.append("\n]\n"));
        assertEquals(-1L, Files.mismatch(file, Path.of("fixtures/workshop-tour.json")),
                "review target/workshop-tour.json before updating the static tour");
    }
}
