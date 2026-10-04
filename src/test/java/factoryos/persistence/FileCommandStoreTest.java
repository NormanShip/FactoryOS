package factoryos.persistence;

import factoryos.application.port.CommandStore;
import factoryos.application.port.StoreException;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class FileCommandStoreTest {
    @TempDir
    Path directory;

    @Test
    void missingFileIsANewFactoryWithoutCreatingState() {
        Path state = directory.resolve("new/state.txt");
        try (CommandStore store = new FileCommandStore(state)) {
            assertEquals(List.of(), store.load());
            assertFalse(Files.exists(state));
        }
    }

    @Test
    void appendWritesVersionAndPreservesCommandOrder() throws IOException {
        Path state = directory.resolve("state.txt");
        try (CommandStore store = new FileCommandStore(state)) {
            store.append("material add WOOD-BOARD RAW");
            store.append("purchase create P1 WOOD-BOARD 100");
            assertEquals(List.of("material add WOOD-BOARD RAW",
                    "purchase create P1 WOOD-BOARD 100"), store.load());
            assertEquals("FACTORYOS-COMMANDS 1\nmaterial add WOOD-BOARD RAW\n"
                    + "purchase create P1 WOOD-BOARD 100\n",
                    Files.readString(state, StandardCharsets.UTF_8));
            assertThrows(UnsupportedOperationException.class,
                    () -> store.load().add("purchase receive P1"));
            assertFalse(Files.exists(directory.resolve("state.txt.pending")));
        }
    }

    @Test
    void reopeningRestoresEveryCommittedCommand() {
        Path state = directory.resolve("state.txt");
        List<String> commands = List.of("material add WOOD-BOARD RAW",
                "purchase create P1 WOOD-BOARD 100", "purchase receive P1");
        try (CommandStore first = new FileCommandStore(state)) {
            commands.forEach(first::append);
        }
        try (CommandStore restarted = new FileCommandStore(state)) {
            assertEquals(commands, restarted.load());
            restarted.append("material add SHELF PRODUCT");
            assertEquals(4, restarted.load().size());
        }
        try (CommandStore restartedAgain = new FileCommandStore(state)) {
            assertEquals("material add SHELF PRODUCT", restartedAgain.load().get(3));
        }
    }

    @Test
    void rejectsWrongVersionEmptyFileAndIncompleteLastLine() throws IOException {
        Path state = directory.resolve("state.txt");
        for (String broken : List.of("", "FACTORYOS-COMMANDS 2\n",
                "FACTORYOS-COMMANDS 1\nmaterial add WOOD RAW",
                "\ufeffFACTORYOS-COMMANDS 1\n",
                "FACTORYOS-COMMANDS 1\r\n")) {
            Files.writeString(state, broken, StandardCharsets.UTF_8);
            try (CommandStore store = new FileCommandStore(state)) {
                assertThrows(StoreException.class, store::load);
                assertEquals(broken, Files.readString(state, StandardCharsets.UTF_8));
            }
        }
    }

    @Test
    void rejectsInvalidUtf8InsteadOfReplacingBytes() throws IOException {
        Path state = directory.resolve("state.txt");
        byte[] invalid = new byte[] {(byte) 0xc3, (byte) 0x28};
        Files.write(state, invalid);
        try (CommandStore store = new FileCommandStore(state)) {
            assertThrows(StoreException.class, store::load);
            assertArrayEquals(invalid, Files.readAllBytes(state));
        }
    }

    @Test
    void rejectsBlankOrOverlongPersistedLines() throws IOException {
        Path state = directory.resolve("state.txt");
        for (String command : List.of("", " \t", "X".repeat(513))) {
            String broken = "FACTORYOS-COMMANDS 1\n" + command + "\n";
            Files.writeString(state, broken, StandardCharsets.UTF_8);
            try (CommandStore store = new FileCommandStore(state)) {
                assertThrows(StoreException.class, store::load);
                assertEquals(broken, Files.readString(state, StandardCharsets.UTF_8));
            }
        }
    }

    @Test
    void rejectsMalformedAppendBeforeChangingCommittedFile() throws IOException {
        Path state = directory.resolve("state.txt");
        try (CommandStore store = new FileCommandStore(state)) {
            store.append("material add WOOD RAW");
            byte[] before = Files.readAllBytes(state);
            for (String invalid : new String[] {null, "", " ", "X".repeat(513),
                    "purchase receive P1\nstock WOOD", "purchase receive P1\r",
                    "material add \ud800 RAW"}) {
                assertThrows(StoreException.class, () -> store.append(invalid));
                assertArrayEquals(before, Files.readAllBytes(state));
                assertEquals(List.of("material add WOOD RAW"), store.load());
            }
        }
    }

    @Test
    void genuineFilesystemWriteFailurePreservesCommittedFile() throws IOException {
        Path state = directory.resolve("state.txt");
        Path pending = directory.resolve("state.txt.pending");
        try (CommandStore store = new FileCommandStore(state)) {
            store.append("material add WOOD RAW");
            byte[] before = Files.readAllBytes(state);
            // 真实目录占据暂存路径；无需依赖OS权限差异或测试专用写入实现。
            Files.createDirectory(pending);

            StoreException failure = assertThrows(StoreException.class,
                    () -> store.append("purchase create P1 WOOD 100"));

            assertTrue(failure.getCause() instanceof IOException);
            assertArrayEquals(before, Files.readAllBytes(state));
            assertEquals(List.of("material add WOOD RAW"), store.load());
            assertTrue(Files.isDirectory(pending));
            Files.delete(pending);
            store.append("purchase create P1 WOOD 100");
            assertEquals(2, store.load().size());
        }
    }

    @Test
    void existingPendingEvidenceIsNeverOverwrittenOrDeleted() throws IOException {
        Path state = directory.resolve("state.txt");
        Path pending = directory.resolve("state.txt.pending");
        Files.writeString(pending, "unfinished snapshot", StandardCharsets.UTF_8);
        try (CommandStore store = new FileCommandStore(state)) {
            assertEquals(List.of(), store.load());
            assertThrows(StoreException.class, () -> store.append("material add WOOD RAW"));
            assertFalse(Files.exists(state));
            assertEquals("unfinished snapshot", Files.readString(pending));
        }
    }

    @Test
    void corruptionBetweenAppendsCannotBecomeAnEmptyFactory() throws IOException {
        Path state = directory.resolve("state.txt");
        try (CommandStore store = new FileCommandStore(state)) {
            store.append("material add WOOD RAW");
            Files.writeString(state, "corrupted\n", StandardCharsets.UTF_8);
            assertThrows(StoreException.class,
                    () -> store.append("purchase create P1 WOOD 100"));
            assertEquals("corrupted\n", Files.readString(state));
            assertFalse(Files.exists(directory.resolve("state.txt.pending")));
        }
    }

    @Test
    void oversizedStateIsExplicitlyRejected() throws IOException {
        Path state = directory.resolve("state.txt");
        Files.write(state, new byte[8 * 1024 * 1024 + 1]);
        try (CommandStore store = new FileCommandStore(state)) {
            assertThrows(StoreException.class, store::load);
            assertEquals(8 * 1024 * 1024 + 1, Files.size(state));
        }
    }

    @Test
    void aSecondWriterMustWaitForExplicitOwnerClose() {
        Path state = directory.resolve("state.txt");
        try (CommandStore first = new FileCommandStore(state)) {
            assertThrows(StoreException.class, () -> new FileCommandStore(state));
            assertEquals(List.of(), first.load());
        }
        try (CommandStore nextOwner = new FileCommandStore(state)) {
            nextOwner.append("material add WOOD RAW");
            assertEquals(List.of("material add WOOD RAW"), nextOwner.load());
        }
    }

    @Test
    void realFileLockRejectsAnotherJvmAndAllowsItAfterClose() throws Exception {
        Path state = directory.resolve("state.txt");
        try (CommandStore first = new FileCommandStore(state)) {
            assertEquals("LOCKED\n", startLockProbe(state));
            assertEquals(List.of(), first.load());
        }
        assertEquals("OPEN\n", startLockProbe(state));
    }

    @Test
    void closeIsIdempotentAndClosesReadAndWriteBoundary() {
        FileCommandStore store = new FileCommandStore(directory.resolve("state.txt"));
        store.close();
        store.close();
        assertThrows(StoreException.class, store::load);
        assertThrows(StoreException.class, () -> store.append("material add WOOD RAW"));
    }

    private static String startLockProbe(Path state) throws Exception {
        String executable = System.getProperty("os.name").startsWith("Windows")
                ? "java.exe" : "java";
        Path java = Path.of(System.getProperty("java.home"), "bin", executable);
        String classpath = Path.of(FileLockProbe.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI()) + System.getProperty("path.separator")
                + Path.of(FileCommandStore.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI());
        Process process = new ProcessBuilder(java.toString(), "-cp", classpath,
                FileLockProbe.class.getName(), state.toString()).start();
        try {
            assertTrue(process.waitFor(10, TimeUnit.SECONDS), "lock probe exceeded timeout");
            assertEquals(0, process.exitValue());
            assertEquals("", new String(process.getErrorStream().readAllBytes(),
                    StandardCharsets.UTF_8));
            return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8)
                    .replace("\r\n", "\n");
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }
}
