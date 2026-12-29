package factoryos.application;

import static factoryos.domain.FactoryException.Code.*;
import static org.junit.jupiter.api.Assertions.*;

import factoryos.domain.FactoryException;
import factoryos.persistence.FileCommandStore;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class SafetyStockTest {
    private static final List<String> SEED = List.of(
            "material add WOOD RAW", "material add SHELF PRODUCT",
            "purchase create P WOOD 10", "purchase receive P",
            "production create A SHELF WOOD 4 2 controlled", "production approve A");

    @Test
    void policyRestrictsBothPathsAndDoesNotRewritePhysicalStock() {
        Commands commands = FactoryReplay.restore(SEED);
        commands.execute("production create B SHELF WOOD 8 1");
        assertEquals("OK stock WOOD SAFETY 3", commands.execute("stock safety WOOD 3"));
        for (String action : List.of("production complete B", "production issue A")) {
            assertEquals(INSUFFICIENT_STOCK, assertThrows(FactoryException.class,
                    () -> commands.execute(action)).code());
            assertEquals("STOCK WOOD 10", commands.execute("stock WOOD"));
            assertEquals("STOCK SHELF 0", commands.execute("stock SHELF"));
            assertEquals("STOCK WOOD ON_HAND 10 SAFETY 3 RESERVED 0 FREE 7",
                    commands.execute("stock detail WOOD"));
        }
        assertEquals("PRODUCTION A SHELF WOOD 4 2 APPROVED", commands.execute("production show A"));
        assertEquals("PRODUCTION B SHELF WOOD 8 1 OPEN", commands.execute("production show B"));
        commands.execute("stock safety WOOD 2");
        commands.execute("production complete B");
        assertEquals("STOCK WOOD ON_HAND 2 SAFETY 2 RESERVED 0 FREE 0", commands.execute("stock detail WOOD"));
        commands.execute("stock safety WOOD 0");
        assertEquals("STOCK WOOD ON_HAND 2 SAFETY 0 RESERVED 0 FREE 2", commands.execute("stock detail WOOD"));
    }

    @Test
    void changeTakesEffectAtItsJournalPositionAndSurvivesRestart(@TempDir Path dir) {
        Path file = dir.resolve("history.txt");
        try (var app = new FactoryApplication(new FileCommandStore(file))) {
            SEED.forEach(app::execute);
            app.execute("production issue A");
        }
        try (var app = new FactoryApplication(new FileCommandStore(file))) {
            app.execute("stock safety WOOD 3");
            app.execute("production quality A PASS");
            app.execute("production complete A");
            app.execute("production create B SHELF WOOD 1 1");
            assertEquals(INSUFFICIENT_STOCK, assertThrows(FactoryException.class,
                    () -> app.execute("production complete B")).code());
            assertEquals("STOCK WOOD ON_HAND 2 SAFETY 3 RESERVED 0 FREE 0", app.execute("stock detail WOOD"));
        }
        try (var store = new FileCommandStore(file); var app = new FactoryApplication(store)) {
            assertEquals(SEED.size() + 5, store.load().size());
            assertEquals("STOCK WOOD ON_HAND 2 SAFETY 3 RESERVED 0 FREE 0", app.execute("stock detail WOOD"));
            assertEquals("STOCK SHELF 4", app.execute("stock SHELF"));
            app.execute("purchase create MORE WOOD 2");
            app.execute("purchase receive MORE");
            assertEquals("OK production B COMPLETED", app.execute("production complete B"));
            assertEquals("STOCK WOOD 3", app.execute("stock WOOD"));
        }
    }

    @Test
    void invalidPolicyDoesNotReplaceLastValidSetting() {
        Commands commands = FactoryReplay.restore(SEED);
        commands.execute("stock safety WOOD 2147483647");
        for (String value : List.of("", "-1", "1.0", "+2", "2147483648", "3 4")) {
            assertEquals(INVALID_INPUT, assertThrows(FactoryException.class,
                    () -> commands.execute("stock safety WOOD " + value)).code());
        }
        assertEquals(WRONG_KIND, assertThrows(FactoryException.class,
                () -> commands.execute("stock safety SHELF 1")).code());
        assertEquals(NOT_FOUND, assertThrows(FactoryException.class,
                () -> commands.execute("stock safety MISSING 0")).code());
        assertEquals("STOCK WOOD ON_HAND 10 SAFETY 2147483647 RESERVED 0 FREE 0",
                commands.execute("stock detail WOOD"));
    }
}
