package factoryos.persistence;

import factoryos.application.port.CommandStore;
import factoryos.application.port.StoreException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import factoryos.application.FactoryApplication;
import factoryos.domain.FactoryException;
import factoryos.FactoryOS;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 同一业务断言供内存、文件与真实MySQL调用；不mock领域对象。 */
final class StoreContractTest {
    @TempDir
    Path directory;

    @Test
    void warehouseFixturesRestoreBoundDocumentsAndOnlyPostSuccessfulTransfers() throws IOException {
        for (String prefix : List.of("warehouse", "warehouse-failures")) {
            try (CommandStore memory = new MemoryCommandStore()) {
                assertWorkflowFixture(memory, prefix);
            }
            Path file = directory.resolve(prefix + ".txt");
            try (CommandStore store = new FileCommandStore(file)) {
                assertWorkflowFixture(store, prefix);
            }
            byte[] committed = Files.readAllBytes(file);
            try (var app = new FactoryApplication(new FileCommandStore(file))) {
                assertEquals("TRANSFER M WOOD MAIN EAST 2 POSTED", app.execute("transfer show M"));
                assertEquals("STOCK WOOD 8", app.execute("stock WOOD"));
                if (prefix.equals("warehouse")) {
                    assertEquals("STOCK WOOD TOTAL 9", app.execute("stock total WOOD"));
                    assertEquals("PRODUCTION B SHELF WOOD 2 3 COMPLETED AT EAST", app.execute("production show B"));
                    assertEquals("STOCK WOOD ON_HAND 8 SAFETY 2 RESERVED 6 FREE 0", app.execute("stock detail WOOD"));
                } else {
                    assertEquals("STOCK WOOD TOTAL 2147483655", app.execute("stock total WOOD"));
                    assertEquals(FactoryException.Code.NOT_FOUND,
                            assertThrows(FactoryException.class, () -> app.execute("transfer show X")).code());
                }
            }
            org.junit.jupiter.api.Assertions.assertArrayEquals(committed, Files.readAllBytes(file));
        }
    }

    @Test
    void twoReservationsSurviveRestartAndSettleIndependently() {
        Path journal = directory.resolve("reservations.txt");
        try (var app = new FactoryApplication(new FileCommandStore(journal))) {
            for (String command : List.of("material add WOOD RAW", "material add SHELF PRODUCT",
                    "purchase create P WOOD 10", "purchase receive P",
                    "production create A SHELF WOOD 6 1 controlled", "production approve A",
                    "production create B SHELF WOOD 4 1 controlled", "production approve B",
                    "production reserve A", "production reserve B", "stock safety WOOD 2147483647")) {
                app.execute(command);
            }
        }
        try (var app = new FactoryApplication(new FileCommandStore(journal))) {
            assertEquals("STOCK WOOD ON_HAND 10 SAFETY 2147483647 RESERVED 10 FREE 0",
                    app.execute("stock detail WOOD"));
            assertEquals("PRODUCTION A SHELF WOOD 6 1 RESERVED", app.execute("production show A"));
            app.execute("production issue B");
            assertEquals("STOCK WOOD ON_HAND 6 SAFETY 2147483647 RESERVED 6 FREE 0",
                    app.execute("stock detail WOOD"));
            app.execute("production cancel A");
            app.execute("stock safety WOOD 0");
        }
        try (var app = new FactoryApplication(new FileCommandStore(journal))) {
            assertEquals("STOCK WOOD ON_HAND 6 SAFETY 0 RESERVED 0 FREE 6", app.execute("stock detail WOOD"));
            assertEquals("PRODUCTION B SHELF WOOD 4 1 ISSUED", app.execute("production show B"));
        }
    }

    @Test
    void controlledWorkflowAndRefusalsUseTheSameMemoryJournal() throws IOException {
        try (CommandStore store = new MemoryCommandStore()) {
            assertWorkflowFixture(store, "workflow");
        }
        try (CommandStore store = new MemoryCommandStore()) {
            assertWorkflowFixture(store, "workflow-failures");
        }
    }

    @Test
    void controlledFileWorkflowRestoresAfterClosingTheWriter() throws IOException {
        for (String prefix : List.of("workflow", "workflow-failures")) {
            Path state = directory.resolve(prefix + ".txt");
            String purchase = prefix.equals("workflow") ? "PC-100" : "P-100";
            String production = prefix.equals("workflow") ? "TC-10" : "T-10";
            ArrayList<String> queries = new ArrayList<>(List.of("stock WOOD-BOARD", "stock SHELF",
                    "purchase show " + purchase, "production show " + production,
                    "purchase show PC-CANCEL"));
            queries.add(prefix.equals("workflow") ? "production show TC-CANCEL"
                    : "production show TC-5");
            List<String> before;
            try (CommandStore store = new FileCommandStore(state)) {
                assertWorkflowFixture(store, prefix);
                FactoryApplication application = new FactoryApplication(store);
                before = queries.stream().map(application::execute).toList();
            }
            try (FactoryApplication reopened = new FactoryApplication(new FileCommandStore(state))) {
                assertEquals(before, queries.stream().map(reopened::execute).toList());
            }
        }
    }

    @Test
    void controlledFactsSurviveIndependentCliProcesses() throws Exception {
        Path state = directory.resolve("controlled.txt");
        ProcessResult first = startFileCli(state, Files.readString(
                Path.of("fixtures/workflow-input.txt"), StandardCharsets.UTF_8));
        assertEquals(0, first.exitCode());
        assertEquals(Files.readString(Path.of("fixtures/workflow-output.txt"),
                StandardCharsets.UTF_8), first.output());
        assertEquals("", first.error());
        byte[] committed = Files.readAllBytes(state);
        ProcessResult restarted = startFileCli(state,
                "stock WOOD-BOARD\nstock SHELF\npurchase show PC-100\nproduction show TC-10\n");
        assertEquals(0, restarted.exitCode());
        assertEquals("", restarted.error());
        assertEquals("STOCK WOOD-BOARD 80\nSTOCK SHELF 10\n"
                + "PURCHASE PC-100 WOOD-BOARD 100 RECEIVED\n"
                + "PRODUCTION TC-10 SHELF WOOD-BOARD 10 2 COMPLETED\n", restarted.output());
        org.junit.jupiter.api.Assertions.assertArrayEquals(committed, Files.readAllBytes(state));
    }

    @Test
    void memoryRunsTheUnchangedGoldenFixture() throws IOException {
        try (CommandStore store = new MemoryCommandStore()) {
            assertGoldenFixture(store);
        }
    }

    @Test
    void fileRunsTheUnchangedGoldenFixture() throws IOException {
        try (CommandStore store = new FileCommandStore(directory.resolve("state.txt"))) {
            assertGoldenFixture(store);
        }
    }

    @Test
    void memoryRefusalsPreserveAllAffectedStateAndJournal() throws IOException {
        try (CommandStore store = new MemoryCommandStore()) {
            assertFailureFixture(store);
        }
    }

    @Test
    void fileRefusalsPreserveAllAffectedStateAndJournal() throws IOException {
        try (CommandStore store = new FileCommandStore(directory.resolve("state.txt"))) {
            assertFailureFixture(store);
        }
    }

    @Test
    void memoryQueriesNeverAppendToJournal() {
        try (CommandStore store = new MemoryCommandStore()) {
            assertQueriesDoNotAppend(store);
        }
    }

    @Test
    void fileQueriesNeverAppendToJournal() {
        try (CommandStore store = new FileCommandStore(directory.resolve("state.txt"))) {
            assertQueriesDoNotAppend(store);
        }
    }

    @Test
    void storageRefusalIsDistinctFromBusinessRefusalAndDoesNotPublishReceipt() {
        RefusingStore store = new RefusingStore();
        try (FactoryApplication application = new FactoryApplication(store)) {
            application.execute("material add WOOD-BOARD RAW");
            application.execute("purchase create P-100 WOOD-BOARD 100");
            List<String> before = store.load();
            store.refuseAppend = true;

            assertThrows(StoreException.class,
                    () -> application.execute("purchase receive P-100"));

            assertEquals(before, store.load());
            assertEquals("STOCK WOOD-BOARD 0", application.execute("stock WOOD-BOARD"));
            assertEquals("PURCHASE P-100 WOOD-BOARD 100 OPEN",
                    application.execute("purchase show P-100"));
            store.refuseAppend = false;
            assertEquals("OK purchase P-100 RECEIVED",
                    application.execute("purchase receive P-100"));
            assertEquals("STOCK WOOD-BOARD 100", application.execute("stock WOOD-BOARD"));
        }
    }

    @Test
    void actualFileWriteFailureDoesNotChangeApplicationOrCommittedBytes() throws IOException {
        Path state = directory.resolve("state.txt");
        Path pending = directory.resolve("state.txt.pending");
        try (FactoryApplication application = new FactoryApplication(new FileCommandStore(state))) {
            application.execute("material add WOOD-BOARD RAW");
            application.execute("purchase create P-100 WOOD-BOARD 100");
            String before = Files.readString(state, StandardCharsets.UTF_8);
            Files.createDirectory(pending);

            assertThrows(StoreException.class,
                    () -> application.execute("purchase receive P-100"));

            assertEquals(before, Files.readString(state, StandardCharsets.UTF_8));
            assertEquals("STOCK WOOD-BOARD 0", application.execute("stock WOOD-BOARD"));
            assertEquals("PURCHASE P-100 WOOD-BOARD 100 OPEN",
                    application.execute("purchase show P-100"));
            Files.delete(pending);
            application.execute("purchase receive P-100");
            assertEquals("STOCK WOOD-BOARD 100", application.execute("stock WOOD-BOARD"));
        }
    }

    @Test
    void aNewFileStoreAndApplicationRestoreTheCompleteGoldenState() throws IOException {
        Path state = directory.resolve("state.txt");
        try (CommandStore first = new FileCommandStore(state)) {
            assertGoldenFixture(first);
        }
        try (FactoryApplication restarted = new FactoryApplication(new FileCommandStore(state))) {
            assertGoldenQueries(restarted);
        }
    }

    @Test
    void semanticCorruptionFailsExplicitlyWithoutRewritingHistory() {
        Path state = directory.resolve("state.txt");
        try (CommandStore store = new FileCommandStore(state)) {
            store.append("purchase receive MISSING");
            StoreException corrupted = assertThrows(StoreException.class,
                    () -> new FactoryApplication(store));
            assertTrue(corrupted.getCause() instanceof FactoryException);
        }
        try (CommandStore reopened = new FileCommandStore(state)) {
            assertEquals(List.of("purchase receive MISSING"), reopened.load());
        }
    }

    @Test
    void aReadCommandInHistoryCannotBecomeACommittedMutation() {
        Path state = directory.resolve("state.txt");
        try (CommandStore store = new FileCommandStore(state)) {
            store.append("material add WOOD-BOARD RAW");
            store.append("stock WOOD-BOARD");
            assertThrows(StoreException.class, () -> new FactoryApplication(store));
        }
        try (CommandStore reopened = new FileCommandStore(state)) {
            assertEquals(List.of("material add WOOD-BOARD RAW", "stock WOOD-BOARD"),
                    reopened.load());
        }
    }

    @Test
    void independentCliProcessesRestoreGoldenFactsAndRefuseDuplicateActions() throws Exception {
        Path state = directory.resolve("state.txt");
        ProcessResult first = startFileCli(state,
                Files.readString(Path.of("fixtures", "golden-input.txt"), StandardCharsets.UTF_8));
        assertEquals(0, first.exitCode());
        assertEquals("", first.error());
        assertEquals(Files.readString(Path.of("fixtures", "golden-output.txt"),
                StandardCharsets.UTF_8).replace("\r\n", "\n"), first.output());
        byte[] committed = Files.readAllBytes(state);

        ProcessResult restarted = startFileCli(state, "stock WOOD-BOARD\nstock SHELF\n"
                + "purchase show P-100\nproduction show T-10\n");
        assertEquals(0, restarted.exitCode());
        assertEquals("", restarted.error());
        assertEquals("STOCK WOOD-BOARD 80\nSTOCK SHELF 10\n"
                + "PURCHASE P-100 WOOD-BOARD 100 RECEIVED\n"
                + "PRODUCTION T-10 SHELF WOOD-BOARD 10 2 COMPLETED\n", restarted.output());
        assertEquals(new String(committed, StandardCharsets.UTF_8), Files.readString(state));

        ProcessResult duplicate = startFileCli(state,
                "purchase receive P-100\nproduction complete T-10\nstock WOOD-BOARD\nstock SHELF\n");
        assertEquals(1, duplicate.exitCode());
        assertEquals("", duplicate.error());
        List<String> lines = duplicate.output().lines().toList();
        assertEquals(4, lines.size());
        assertTrue(lines.get(0).startsWith("ERROR STATE_CONFLICT "));
        assertTrue(lines.get(1).startsWith("ERROR STATE_CONFLICT "));
        assertEquals("STOCK WOOD-BOARD 80", lines.get(2));
        assertEquals("STOCK SHELF 10", lines.get(3));
        assertEquals(new String(committed, StandardCharsets.UTF_8), Files.readString(state));
    }

    @Test
    void independentCliRejectsCorruptFileBeforeExecutingNewCommands() throws Exception {
        Path state = directory.resolve("state.txt");
        for (String corrupt : List.of("FACTORYOS-COMMANDS 99\n",
                "FACTORYOS-COMMANDS 1\npurchase receive MISSING\n")) {
            Files.writeString(state, corrupt, StandardCharsets.UTF_8);
            ProcessResult result = startFileCli(state, "material add NEW RAW\nstock NEW\n");
            assertEquals(1, result.exitCode());
            assertEquals("", result.error());
            assertEquals(1, result.output().lines().count());
            assertTrue(result.output().startsWith("ERROR STORAGE "));
            assertEquals(corrupt, Files.readString(state, StandardCharsets.UTF_8));
        }
    }

    @Test
    void failedApplicationConstructionReleasesTheOwnedFileLock() throws IOException {
        Path state = directory.resolve("state.txt");
        Files.writeString(state, "FACTORYOS-COMMANDS 1\npurchase receive MISSING\n",
                StandardCharsets.UTF_8);
        assertThrows(StoreException.class,
                () -> new FactoryApplication(new FileCommandStore(state)));
        try (CommandStore reopened = new FileCommandStore(state)) {
            assertEquals(List.of("purchase receive MISSING"), reopened.load());
        }
    }

    static void assertGoldenFixture(CommandStore store) throws IOException {
        assertFixture(store, "golden-input.txt", "golden-output.txt");
        assertEquals(6, store.load().size());
        assertGoldenQueries(new FactoryApplication(store));
    }

    static void assertWorkflowFixture(CommandStore store, String prefix) throws IOException {
        assertFixture(store, prefix + "-input.txt", prefix + "-output.txt");
    }

    static void assertFailureFixture(CommandStore store) throws IOException {
        assertFixture(store, "failures-input.txt", "failures-output.txt");
        assertEquals(7, store.load().size());
        FactoryApplication application = new FactoryApplication(store);
        assertGoldenQueries(application);
        assertEquals("PRODUCTION TOO-MUCH SHELF WOOD-BOARD 81 1 OPEN",
                application.execute("production show TOO-MUCH"));
    }

    static void assertQueriesDoNotAppend(CommandStore store) {
        FactoryApplication application = new FactoryApplication(store);
        application.execute("material add WOOD-BOARD RAW");
        application.execute("purchase create P-100 WOOD-BOARD 100");
        List<String> before = store.load();
        assertEquals("STOCK WOOD-BOARD 0", application.execute("stock WOOD-BOARD"));
        assertEquals("PURCHASE P-100 WOOD-BOARD 100 OPEN",
                application.execute("purchase show P-100"));
        assertEquals(before, store.load());
    }

    static void assertGoldenQueries(FactoryApplication application) {
        assertEquals("STOCK WOOD-BOARD 80", application.execute("stock WOOD-BOARD"));
        assertEquals("STOCK SHELF 10", application.execute("stock SHELF"));
        assertEquals("PURCHASE P-100 WOOD-BOARD 100 RECEIVED",
                application.execute("purchase show P-100"));
        assertEquals("PRODUCTION T-10 SHELF WOOD-BOARD 10 2 COMPLETED",
                application.execute("production show T-10"));
    }

    private static void assertFixture(CommandStore store, String inputName, String outputName)
            throws IOException {
        FactoryApplication application = new FactoryApplication(store);
        ArrayList<String> actual = new ArrayList<>();
        ArrayList<String> committed = new ArrayList<>();
        for (String command : Files.readAllLines(Path.of("fixtures", inputName),
                StandardCharsets.UTF_8)) {
            if (command.isBlank() || command.stripLeading().startsWith("#")) {
                continue;
            }
            try {
                String result = application.execute(command);
                actual.add(result);
                if (result.startsWith("OK ")) {
                    committed.add(command.strip());
                }
            } catch (FactoryException refusal) {
                actual.add("ERROR " + refusal.code() + " " + refusal.getMessage());
            }
        }
        List<String> expected = Files.readAllLines(Path.of("fixtures", outputName),
                StandardCharsets.UTF_8);
        assertEquals(expected.size(), actual.size(), "fixture output count");
        for (int line = 0; line < expected.size(); line++) {
            String expectedLine = expected.get(line);
            String actualLine = actual.get(line);
            if (expectedLine.endsWith(" <message>")) {
                String prefix = expectedLine.substring(0,
                        expectedLine.length() - "<message>".length());
                assertTrue(actualLine.startsWith(prefix), "fixture line " + (line + 1));
                assertTrue(!actualLine.substring(prefix.length()).isBlank(),
                        "refusal must explain its cause");
            } else {
                assertEquals(expectedLine, actualLine, "fixture line " + (line + 1));
            }
        }
        assertEquals(committed, store.load(), "only successful mutations are persisted");
    }

    private static ProcessResult startFileCli(Path state, String input) throws Exception {
        String executable = System.getProperty("os.name").startsWith("Windows")
                ? "java.exe" : "java";
        Path java = Path.of(System.getProperty("java.home"), "bin", executable);
        Path classes = Path.of(FactoryOS.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI());
        Process process = new ProcessBuilder(java.toString(), "-Dfile.encoding=UTF-8",
                "-cp", classes.toString(), FactoryOS.class.getName(), "--file", state.toString())
                .start();
        try {
            try (var stdin = process.getOutputStream()) {
                stdin.write(input.getBytes(StandardCharsets.UTF_8));
            }
            assertTrue(process.waitFor(10, TimeUnit.SECONDS), "file CLI exceeded timeout");
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8)
                    .replace("\r\n", "\n");
            String error = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8)
                    .replace("\r\n", "\n");
            return new ProcessResult(process.exitValue(), output, error);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private record ProcessResult(int exitCode, String output, String error) {
    }

    /** 故障仅在存储边界；领域仍使用实际FactoryOS。 */
    private static final class RefusingStore implements CommandStore {
        private final List<String> commands = new ArrayList<>();
        private boolean refuseAppend;

        @Override
        public List<String> load() {
            return List.copyOf(commands);
        }

        @Override
        public void append(String command) {
            if (refuseAppend) {
                throw new StoreException("injected storage refusal");
            }
            commands.add(command);
        }

        @Override
        public void close() {
        }
    }
}
