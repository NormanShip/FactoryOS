package factoryos.experiments.history;

import com.fasterxml.jackson.databind.ObjectMapper;
import factoryos.FactoryOS;
import factoryos.persistence.DatabaseSettings;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/** 隔离的真实MySQL查询实验；不修改正常journal，也不从SQL计时推断整个应用性能。 */
public final class HistoryQueryExperiment {
    private static final int FACTORIES = 25_000;
    private static final int ROW_COUNT = 2 + FACTORIES * 4;
    private static final int PAGE_SIZE = 100;
    private static final int WARMUP_ROUNDS = 5;
    private static final int MEASUREMENT_ROUNDS = 30;
    private static final long ORDER_SEED = 42;
    private static final String KIND = "PURCHASE_RECEIVE";
    private static final int QUERY_TIMEOUT_SECONDS = 5;
    private static final String TEST_DATABASE = "factoryos_teaching_test";
    private static final ObjectMapper JSON = new ObjectMapper();

    private HistoryQueryExperiment() { }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            System.err.println("Usage: HistoryQueryExperiment OUTPUT_JSON (existing output is protected)");
            System.exit(2);
            return;
        }
        Path output = Path.of(args[0]).toAbsolutePath().normalize();
        Files.createDirectories(output.getParent());
        // 独占创建保护先前真实结果；后续只更新本次拥有的报告文件。
        Files.createFile(output);
        Evidence evidence = new Evidence();
        try {
            run(evidence);
        } catch (Exception failure) {
            evidence.failures.add(failureEvidence(evidence.phase, failure));
        } finally {
            evidence.finishedAt = Instant.now().toString();
            JSON.writerWithDefaultPrettyPrinter().writeValue(output.toFile(), evidence.snapshot());
        }
        String status = evidence.failures.isEmpty() ? "PASS" : "FAIL";
        System.out.println(status + " isolated history query experiment: " + output);
        if (!evidence.failures.isEmpty()) {
            System.exit(1);
        }
    }

    // region experiment-flow
    private static void run(Evidence evidence) throws SQLException {
        evidence.phase = "guard";
        DatabaseSettings settings = guardedSettings();
        evidence.phase = "validate-business-seed";
        List<Entry> entries = validatedCommands(evidence);
        evidence.dataSha256 = hash(entries);
        List<PagePosition> positions = pagePositions(entries);
        evidence.pages.addAll(positions);

        String suffix = UUID.randomUUID().toString().replace("-", "");
        String baseline = "e08_history_baseline_" + suffix;
        String indexed = "e08_history_indexed_" + suffix;
        boolean baselineOwned = false;
        boolean indexedOwned = false;
        evidence.phase = "connect";
        try (Connection connection = DriverManager.getConnection(settings.url(), settings.user(), settings.password())) {
            require(TEST_DATABASE.equals(connection.getCatalog()), "connection catalog must be the teaching test database");
            evidence.environment = environment(connection);
            try {
                evidence.phase = "create-owned-tables";
                createTable(connection, baseline, false);
                baselineOwned = true;
                createTable(connection, indexed, true);
                indexedOwned = true;
                System.out.println("Validated " + entries.size() + " business commands; loading only two owned experiment tables.");
                evidence.phase = "insert-owned-data";
                insertEntries(connection, baseline, indexed, entries);
                evidence.phase = "verify-database-data";
                evidence.tables.add(verifyTable(connection, baseline, false, entries));
                evidence.tables.add(verifyTable(connection, indexed, true, entries));
                analyzeTable(connection, baseline);
                analyzeTable(connection, indexed);
                List<QueryCase> cases = queryCases(baseline, indexed, positions, entries);
                evidence.phase = "equivalence-and-explain";
                for (QueryCase query : cases) {
                    requireSamePage(query, queryOnce(connection, query).entries());
                    evidence.plans.add(new Plan(query.variant(), query.page().name(), query.sql(),
                            query.page().afterSequence(), query.page().offset(), PAGE_SIZE,
                            explain(connection, query, "EXPLAIN FORMAT=JSON "),
                            explain(connection, query, "EXPLAIN ANALYZE FORMAT=TREE ")));
                }
                System.out.println("All twelve query cases return the same expected pages; plans captured. Warming five rounds.");
                Random order = new Random(ORDER_SEED);
                evidence.phase = "warmup";
                for (int round = 1; round <= WARMUP_ROUNDS; round++) {
                    runRound(connection, cases, order, round, false, evidence);
                }
                System.out.println("Warmup complete; measuring thirty interleaved rounds.");
                evidence.phase = "measure";
                for (int round = 1; round <= MEASUREMENT_ROUNDS; round++) {
                    runRound(connection, cases, order, round, true, evidence);
                }
                evidence.statistics.addAll(statistics(cases, evidence.samples));
            } finally {
                String precedingPhase = evidence.phase;
                evidence.phase = "cleanup";
                if (indexedOwned) {
                    dropOwnedTable(connection, indexed, evidence);
                }
                if (baselineOwned) {
                    dropOwnedTable(connection, baseline, evidence);
                }
                evidence.phase = precedingPhase;
            }
        }
        evidence.phase = "complete";
    }
    // endregion experiment-flow

    private static DatabaseSettings guardedSettings() {
        String url = System.getenv("FACTORYOS_TEST_JDBC_URL");
        require(url != null && url.matches("jdbc:mysql://(?:127\\.0\\.0\\.1|localhost):[0-9]{1,5}"
                + "/factoryos_teaching_test(?:\\?[^\\r\\n]*)?"),
                "FACTORYOS_TEST_JDBC_URL must explicitly select factoryos_teaching_test on loopback");
        return new DatabaseSettings(url, System.getenv("FACTORYOS_JDBC_USER"),
                System.getenv("FACTORYOS_JDBC_PASSWORD"));
    }

    private static List<Entry> validatedCommands(Evidence evidence) {
        FactoryOS factory = new FactoryOS();
        List<Entry> entries = new ArrayList<>(ROW_COUNT);
        addValidated(entries, factory, "MATERIAL_ADD", "material add WOOD-BOARD RAW");
        addValidated(entries, factory, "MATERIAL_ADD", "material add SHELF PRODUCT");
        for (int number = 1; number <= FACTORIES; number++) {
            String purchase = "P-" + number;
            String production = "T-" + number;
            addValidated(entries, factory, "PURCHASE_CREATE", "purchase create " + purchase + " WOOD-BOARD 2");
            addValidated(entries, factory, "PURCHASE_RECEIVE", "purchase receive " + purchase);
            addValidated(entries, factory, "PRODUCTION_CREATE", "production create " + production + " SHELF WOOD-BOARD 1 2");
            addValidated(entries, factory, "PRODUCTION_COMPLETE", "production complete " + production);
        }
        String raw = factory.execute("stock WOOD-BOARD");
        String product = factory.execute("stock SHELF");
        require(raw.equals("STOCK WOOD-BOARD 0"), "validated raw stock must be zero");
        require(product.equals("STOCK SHELF 25000"), "validated product stock must be 25000");
        require(entries.size() == ROW_COUNT, "validated seed must contain exactly 100002 commands");
        evidence.validation = new Validation(entries.size(), raw, product,
                "one real FactoryOS, every generated command executed successfully before SQL insertion");
        return List.copyOf(entries);
    }

    private static void addValidated(List<Entry> entries, FactoryOS factory, String kind, String command) {
        String output = factory.execute(command);
        require(output.startsWith("OK "), "generated business command must succeed: " + command);
        entries.add(new Entry(entries.size() + 1L, kind, command));
    }

    private static List<PagePosition> pagePositions(List<Entry> entries) {
        List<Entry> matching = entries.stream().filter(entry -> KIND.equals(entry.kind())).toList();
        List<PagePosition> positions = new ArrayList<>();
        String[] names = {"first", "middle", "late"};
        int[] offsets = {0, 12_000, 24_000};
        for (int index = 0; index < offsets.length; index++) {
            int offset = offsets[index];
            long cursor = offset == 0 ? 0 : matching.get(offset - 1).sequence();
            List<Entry> page = matching.subList(offset, offset + PAGE_SIZE);
            positions.add(new PagePosition(names[index], KIND, offset, cursor, page.getFirst().sequence(),
                    page.getLast().sequence(), hash(page)));
        }
        return List.copyOf(positions);
    }

    private static Environment environment(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
            try (ResultSet result = statement.executeQuery("SELECT VERSION()")) {
                require(result.next(), "MySQL version query must return one row");
                return new Environment(connection.getCatalog(), result.getString(1),
                        connection.getMetaData().getDriverName(), connection.getMetaData().getDriverVersion(),
                        Runtime.version().toString(), System.getProperty("java.vendor"), QUERY_TIMEOUT_SECONDS);
            }
        }
    }

    private static void createTable(Connection connection, String table, boolean indexed) throws SQLException {
        String index = indexed ? ", INDEX ix_kind_sequence (command_kind, sequence_number)" : "";
        try (Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(30);
            // 没有IF NOT EXISTS：名称冲突时拒绝，不把既有表认成本次拥有。
            statement.executeUpdate("CREATE TABLE " + table + " (sequence_number BIGINT NOT NULL, "
                    + "command_kind VARCHAR(32) NOT NULL, command_text VARCHAR(512) NOT NULL, "
                    + "PRIMARY KEY (sequence_number)" + index + ") ENGINE=InnoDB");
        }
    }

    private static void insertEntries(Connection connection, String baseline, String indexed,
            List<Entry> entries) throws SQLException {
        connection.setAutoCommit(false);
        try (PreparedStatement first = insertStatement(connection, baseline);
                PreparedStatement second = insertStatement(connection, indexed)) {
            int pending = 0;
            for (Entry entry : entries) {
                bindInsert(first, entry);
                bindInsert(second, entry);
                pending++;
                if (pending == 500) {
                    first.executeBatch();
                    second.executeBatch();
                    connection.commit();
                    pending = 0;
                }
            }
            if (pending != 0) {
                first.executeBatch();
                second.executeBatch();
                connection.commit();
            }
        } catch (SQLException failure) {
            connection.rollback();
            throw failure;
        } finally {
            connection.setAutoCommit(true);
        }
    }

    private static PreparedStatement insertStatement(Connection connection, String table) throws SQLException {
        PreparedStatement statement = connection.prepareStatement("INSERT INTO " + table
                + " (sequence_number, command_kind, command_text) VALUES (?, ?, ?)");
        statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
        return statement;
    }

    private static void bindInsert(PreparedStatement statement, Entry entry) throws SQLException {
        statement.setLong(1, entry.sequence());
        statement.setString(2, entry.kind());
        statement.setString(3, entry.command());
        statement.addBatch();
    }

    private static TableData verifyTable(Connection connection, String table, boolean indexed,
            List<Entry> expected) throws SQLException {
        List<Entry> actual = new ArrayList<>(ROW_COUNT);
        try (Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
            try (ResultSet result = statement.executeQuery("SELECT sequence_number, command_kind, command_text FROM "
                    + table + " ORDER BY sequence_number")) {
                while (result.next()) {
                    actual.add(readEntry(result));
                }
            }
        }
        require(actual.equals(expected), "actual database rows must exactly equal the validated command seed");
        return new TableData(table, indexed ? "PRIMARY(sequence_number), INDEX(command_kind,sequence_number)"
                : "PRIMARY(sequence_number) only", actual.size(), hash(actual));
    }

    private static void analyzeTable(Connection connection, String table) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(30);
            try (ResultSet result = statement.executeQuery("ANALYZE TABLE " + table)) {
                boolean succeeded = false;
                while (result.next()) {
                    succeeded |= "status".equals(result.getString("Msg_type"))
                            && "OK".equals(result.getString("Msg_text"));
                }
                require(succeeded, "ANALYZE TABLE must report OK before measurement");
            }
        }
    }

    private static List<QueryCase> queryCases(String baseline, String indexed,
            List<PagePosition> positions, List<Entry> entries) {
        List<Entry> matching = entries.stream().filter(entry -> KIND.equals(entry.kind())).toList();
        List<QueryCase> cases = new ArrayList<>();
        for (PagePosition position : positions) {
            List<Entry> expected = List.copyOf(matching.subList(position.offset(), position.offset() + PAGE_SIZE));
            cases.add(queryCase("primary-only-offset", baseline, false, position, expected));
            cases.add(queryCase("composite-index-offset", indexed, false, position, expected));
            cases.add(queryCase("primary-only-keyset", baseline, true, position, expected));
            cases.add(queryCase("composite-index-keyset", indexed, true, position, expected));
        }
        return List.copyOf(cases);
    }

    private static QueryCase queryCase(String variant, String table, boolean keyset,
            PagePosition position, List<Entry> expected) {
        String sql = "SELECT sequence_number, command_kind, command_text FROM " + table
                + " WHERE command_kind = ?" + (keyset ? " AND sequence_number > ?" : "")
                + " ORDER BY sequence_number LIMIT ?" + (keyset ? "" : " OFFSET ?");
        return new QueryCase(variant, keyset, position, sql, expected);
    }

    private static PreparedStatement queryStatement(Connection connection, QueryCase query, String prefix)
            throws SQLException {
        PreparedStatement statement = connection.prepareStatement(prefix + query.sql());
        statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
        statement.setString(1, query.page().kind());
        if (query.keyset()) {
            statement.setLong(2, query.page().afterSequence());
            statement.setInt(3, PAGE_SIZE);
        } else {
            statement.setInt(2, PAGE_SIZE);
            statement.setInt(3, query.page().offset());
        }
        return statement;
    }

    private static String explain(Connection connection, QueryCase query, String prefix) throws SQLException {
        StringBuilder output = new StringBuilder();
        try (PreparedStatement statement = queryStatement(connection, query, prefix);
                ResultSet result = statement.executeQuery()) {
            while (result.next()) {
                if (!output.isEmpty()) {
                    output.append('\n');
                }
                output.append(result.getString(1));
            }
        }
        return output.toString();
    }

    // region measured-query
    private static TimedPage queryOnce(Connection connection, QueryCase query) throws SQLException {
        List<Entry> actual = new ArrayList<>(PAGE_SIZE);
        // 准备与绑定不计时；窗口包含执行、取回、100行映射与ResultSet关闭。
        try (PreparedStatement statement = queryStatement(connection, query, "")) {
            long started = System.nanoTime();
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    actual.add(readEntry(result));
                }
            }
            long elapsed = System.nanoTime() - started;
            return new TimedPage(List.copyOf(actual), elapsed);
        }
    }
    // endregion measured-query

    private static Entry readEntry(ResultSet result) throws SQLException {
        return new Entry(result.getLong(1), result.getString(2), result.getString(3));
    }

    private static void requireSamePage(QueryCase query, List<Entry> actual) {
        require(actual.size() == PAGE_SIZE && actual.equals(query.expected()),
                "same-page comparison failed for " + query.variant() + "/" + query.page().name());
    }

    private static void runRound(Connection connection, List<QueryCase> cases, Random order,
            int round, boolean measured, Evidence evidence) throws SQLException {
        List<QueryCase> shuffled = new ArrayList<>(cases);
        Collections.shuffle(shuffled, order);
        int position = 0;
        for (QueryCase query : shuffled) {
            position++;
            TimedPage page = queryOnce(connection, query);
            requireSamePage(query, page.entries());
            Sample sample = new Sample(query.variant(), query.page().name(), round, position,
                    page.elapsedNanos(), page.entries().size(), hash(page.entries()));
            if (measured) {
                evidence.samples.add(sample);
            } else {
                evidence.warmupSamples.add(sample);
            }
        }
    }

    private static List<Summary> statistics(List<QueryCase> cases, List<Sample> samples) {
        List<Summary> summaries = new ArrayList<>();
        for (QueryCase query : cases) {
            List<Long> elapsed = samples.stream()
                    .filter(sample -> sample.variant().equals(query.variant()) && sample.page().equals(query.page().name()))
                    .map(Sample::elapsedNanos).sorted(Comparator.naturalOrder()).toList();
            require(elapsed.size() == MEASUREMENT_ROUNDS, "each query case must have thirty measured samples");
            summaries.add(new Summary(query.variant(), query.page().name(), elapsed.size(),
                    percentile(elapsed, 0.50), percentile(elapsed, 0.95), elapsed.getFirst(), elapsed.getLast(),
                    query.page().expectedPageSha256()));
        }
        return List.copyOf(summaries);
    }

    private static long percentile(List<Long> sorted, double quantile) {
        return sorted.get((int) Math.ceil(sorted.size() * quantile) - 1);
    }

    private static String hash(List<Entry> entries) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is required by the JDK", unavailable);
        }
        for (Entry entry : entries) {
            String line = entry.sequence() + "\t" + entry.kind() + "\t" + entry.command() + "\n";
            digest.update(line.getBytes(StandardCharsets.UTF_8));
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void dropOwnedTable(Connection connection, String table, Evidence evidence) {
        try (Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(30);
            statement.executeUpdate("DROP TABLE " + table);
            evidence.cleanup.add(new Cleanup(table, "DROPPED"));
        } catch (SQLException failure) {
            evidence.cleanup.add(new Cleanup(table, "FAILED"));
            evidence.failures.add(failureEvidence("cleanup " + table, failure));
        }
    }

    private static Failure failureEvidence(String phase, Exception failure) {
        // JDBC原始错误可能包含连接信息；保留类型、SQLState和厂商码，不保存凭据。
        if (failure instanceof SQLException sqlFailure) {
            return new Failure(phase, failure.getClass().getName(), sqlFailure.getSQLState(),
                    sqlFailure.getErrorCode(), "SQL operation failed; no connection credentials recorded");
        }
        String reason = failure instanceof IllegalStateException ? failure.getMessage()
                : "operation failed; no connection credentials recorded";
        return new Failure(phase, failure.getClass().getName(), null, 0, reason);
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    private record QueryCase(String variant, boolean keyset, PagePosition page, String sql, List<Entry> expected) { }
    private record TimedPage(List<Entry> entries, long elapsedNanos) { }
    public record Entry(long sequence, String kind, String command) { }
    public record PagePosition(String name, String kind, int offset, long afterSequence,
            long firstSequence, long lastSequence, String expectedPageSha256) { }
    public record Environment(String database, String mysqlVersion, String driverName, String driverVersion,
            String javaVersion, String javaVendor, int queryTimeoutSeconds) { }
    public record Validation(int successfulCommands, String rawStock, String productStock, String method) { }
    public record TableData(String table, String indexes, int actualRows, String sha256) { }
    public record Plan(String variant, String page, String sql, long afterSequence, int offset, int limit,
            String explainJson, String explainAnalyzeTree) { }
    public record Sample(String variant, String page, int round, int executionOrder,
            long elapsedNanos, int returnedRows, String pageSha256) { }
    public record Summary(String variant, String page, int samples, long p50Nanos, long p95Nanos,
            long minimumNanos, long maximumNanos, String pageSha256) { }
    public record Cleanup(String table, String result) { }
    public record Failure(String phase, String exceptionType, String sqlState, int vendorCode, String reason) { }
    public record Report(String status, String startedAt, String finishedAt, int productionRuns, int expectedRows,
            long shuffleSeed, int pageSize, int warmupRounds, int measurementRounds, String dataGeneration,
            String timingBoundary, String percentileDefinition, String scope, Environment environment,
            Validation businessValidation, String dataSha256, List<TableData> tables, List<PagePosition> pages,
            List<Plan> plans, List<Sample> warmupSamples, List<Sample> samples, List<Summary> statistics,
            List<Cleanup> cleanup, List<Failure> failures) { }

    private static final class Evidence {
        private final String startedAt = Instant.now().toString();
        private String finishedAt;
        private String phase = "start";
        private Environment environment;
        private Validation validation;
        private String dataSha256;
        private final List<TableData> tables = new ArrayList<>();
        private final List<PagePosition> pages = new ArrayList<>();
        private final List<Plan> plans = new ArrayList<>();
        private final List<Sample> warmupSamples = new ArrayList<>();
        private final List<Sample> samples = new ArrayList<>();
        private final List<Summary> statistics = new ArrayList<>();
        private final List<Cleanup> cleanup = new ArrayList<>();
        private final List<Failure> failures = new ArrayList<>();

        private Report snapshot() {
            return new Report(failures.isEmpty() ? "PASS" : "FAIL", startedAt, finishedAt, FACTORIES,
                    ROW_COUNT, ORDER_SEED, PAGE_SIZE, WARMUP_ROUNDS, MEASUREMENT_ROUNDS,
                    "deterministic 25000 cycles: purchase 2, receive, produce 1 consuming 2, complete; seed42 shuffles query order only",
                    "System.nanoTime around executeQuery + ResultSet drain + 100 Entry mappings + ResultSet close;"
                            + " excludes prepare/bind, connection, seed validation, insertion, hash, assertion, EXPLAIN and report; no HTTP timing",
                    "nearest rank: sorted samples[ceil(q*N)-1], q=0.50/0.95; no performance threshold",
                    "two owned, frozen experiment tables only; no journal, ledger, request result or whole-command replay optimization",
                    environment, validation, dataSha256, List.copyOf(tables), List.copyOf(pages),
                    List.copyOf(plans), List.copyOf(warmupSamples), List.copyOf(samples), List.copyOf(statistics),
                    List.copyOf(cleanup), List.copyOf(failures));
        }
    }
}
