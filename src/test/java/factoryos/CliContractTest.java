package factoryos;

import factoryos.domain.FactoryException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

/** 领域断言之外，独立 JVM 证明入口退出码，流测试证明命令边界。 */
final class CliContractTest {
    @Test
    void goldenFixtureMatchesExactly() throws Exception {
        CliResult result = startCli(fixture("golden-input.txt"));
        assertEquals(0, result.exitCode());
        assertEquals("", result.error());
        assertEquals(fixture("golden-output.txt"), result.output());
    }

    @Test
    void failuresFixtureChecksRefusalAndFollowingState() throws Exception {
        CliResult result = startCli(fixture("failures-input.txt"));
        assertEquals(1, result.exitCode());
        assertEquals("", result.error());
        assertOutput(fixture("failures-output.txt"), result.output());
    }

    @Test
    void syntaxRejectionsContinueToLaterCommands() throws IOException {
        String input = """
                unknown
                material
                material add WOOD RAW EXTRA
                material add WOOD UNKNOWN
                material add WOOD RAW
                stock WOOD # inline comments are not supported
                stock WOOD
                """;
        String expected = """
                ERROR INVALID_INPUT <message>
                ERROR INVALID_INPUT <message>
                ERROR INVALID_INPUT <message>
                ERROR INVALID_INPUT <message>
                OK material WOOD RAW
                ERROR INVALID_INPUT <message>
                STOCK WOOD 0
                """;
        StringWriter output = new StringWriter();
        int exitCode = new FactoryOS().run(new StringReader(input), new PrintWriter(output));
        assertEquals(1, exitCode);
        assertOutput(expected, normalizeNewlines(output.toString()));
    }

    @Test
    void commandLengthBoundaryRejectsBeforeChangingState() {
        FactoryOS cli = new FactoryOS();
        assertEquals("OK material WOOD RAW", cli.execute("material add WOOD RAW"));
        String stock = "stock WOOD";
        String atLimit = stock + " ".repeat(512 - stock.length());
        assertEquals("STOCK WOOD 0", cli.execute(atLimit));
        rejected(() -> cli.execute(atLimit + " "));
        assertEquals("STOCK WOOD 0", cli.execute(stock));
    }

    @Test
    void commentsAndBlankLinesProduceNoOutput() throws IOException {
        String input = "\n \t\n   # comment\nmaterial add WOOD RAW\n\tstock WOOD\n";
        StringWriter output = new StringWriter();
        int exitCode = new FactoryOS().run(new StringReader(input), new PrintWriter(output));
        assertEquals(0, exitCode);
        assertEquals("OK material WOOD RAW\nSTOCK WOOD 0\n",
                normalizeNewlines(output.toString()));
    }

    @Test
    void nullAndBlankSingleCommandsAreRejected() {
        FactoryOS cli = new FactoryOS();
        for (String invalid : new String[] {null, "", " \t"}) {
            rejected(() -> cli.execute(invalid));
        }
        assertEquals("OK material WOOD RAW", cli.execute("material add WOOD RAW"));
        assertEquals("STOCK WOOD 0", cli.execute("stock WOOD"));
    }

    @Test
    void integerInputsAreValidatedBeforeOrderExists() {
        FactoryOS cli = new FactoryOS();
        assertEquals("OK material WOOD RAW", cli.execute("material add WOOD RAW"));
        for (String invalid : List.of("0", "-1", "2147483648", "1.0", "+1", "many")) {
            rejected(() -> cli.execute("purchase create P WOOD " + invalid));
            FactoryException missing = assertThrows(FactoryException.class,
                    () -> cli.execute("purchase show P"));
            assertEquals(FactoryException.Code.NOT_FOUND, missing.code());
            assertEquals("STOCK WOOD 0", cli.execute("stock WOOD"));
        }
        assertEquals("OK purchase MAX OPEN",
                cli.execute("purchase create MAX WOOD 2147483647"));
        assertEquals("OK purchase MAX RECEIVED", cli.execute("purchase receive MAX"));
        assertEquals("STOCK WOOD 2147483647", cli.execute("stock WOOD"));
    }

    @Test
    void mainRejectsUnexpectedArgumentsWithExitOne() throws Exception {
        CliResult result = startCli("", "unexpected");
        assertEquals(1, result.exitCode());
        assertEquals("", result.error());
        assertOutput("ERROR INVALID_INPUT <message>\n", result.output());
    }

    @Test
    void readerFailurePropagatesInsteadOfBecomingBusinessRefusal() {
        Reader brokenInput = new Reader() {
            @Override
            public int read(char[] buffer, int offset, int length) throws IOException {
                throw new IOException("input unavailable");
            }

            @Override
            public void close() {
            }
        };
        StringWriter output = new StringWriter();
        IOException failure = assertThrows(IOException.class,
                () -> new FactoryOS().run(brokenInput, new PrintWriter(output)));
        assertEquals("input unavailable", failure.getMessage());
        assertEquals("", output.toString());
    }

    private static String fixture(String name) throws IOException {
        return Files.readString(Path.of("fixtures", name), StandardCharsets.UTF_8);
    }

    private static String normalizeNewlines(String text) {
        return text.replace("\r\n", "\n");
    }

    private static void rejected(Runnable action) {
        FactoryException refusal = assertThrows(FactoryException.class, action::run);
        assertEquals(FactoryException.Code.INVALID_INPUT, refusal.code());
    }

    private static void assertOutput(String expected, String actual) {
        assertTrue(actual.endsWith("\n"), "CLI output must end with a newline");
        List<String> expectedLines = expected.lines().toList();
        List<String> actualLines = actual.lines().toList();
        assertEquals(expectedLines.size(), actualLines.size(), "output line count");
        for (int index = 0; index < expectedLines.size(); index++) {
            String expectedLine = expectedLines.get(index);
            String actualLine = actualLines.get(index);
            String position = "output line " + (index + 1);
            if (expectedLine.endsWith(" <message>")) {
                String prefix = expectedLine.substring(
                        0, expectedLine.length() - "<message>".length());
                assertTrue(actualLine.startsWith(prefix), position + ": " + actualLine);
                assertFalse(actualLine.substring(prefix.length()).isBlank(), position + " message");
            } else {
                assertEquals(expectedLine, actualLine, position);
            }
        }
    }

    private static CliResult startCli(String input, String... arguments) throws Exception {
        String executable = System.getProperty("os.name").startsWith("Windows")
                ? "java.exe" : "java";
        Path java = Path.of(System.getProperty("java.home"), "bin", executable);
        Path classes = Path.of(FactoryOS.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI());
        ArrayList<String> command = new ArrayList<>(List.of(
                java.toString(), "-Dfile.encoding=UTF-8", "-cp", classes.toString(),
                "factoryos.FactoryOS"));
        command.addAll(List.of(arguments));
        Process process = new ProcessBuilder(command).start();
        try {
            try (var stdin = process.getOutputStream()) {
                stdin.write(input.getBytes(StandardCharsets.UTF_8));
            }
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                fail("CLI process did not exit within 10 seconds");
            }
            String output = normalizeNewlines(new String(
                    process.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
            String error = normalizeNewlines(new String(
                    process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8));
            return new CliResult(process.exitValue(), output, error);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private record CliResult(int exitCode, String output, String error) {
    }
}
