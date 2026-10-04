package factoryos;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.function.Function;
import factoryos.persistence.DatabaseSettings;
import factoryos.persistence.FileCommandStore;
import factoryos.persistence.JdbcCommandStore;
import factoryos.persistence.JdbcRequestService;
import factoryos.persistence.StoreException;
import factoryos.events.DispatchResult;
import factoryos.events.OutboxDispatcher;

/** 默认命令行工厂在内存运行；可选文件或MySQL保存入口仍限单写者。 */
public final class FactoryOS {
    private final Factory factory = new Factory();

    public static void main(String[] args) throws IOException {
        PrintWriter output = new PrintWriter(
                new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true);
        int exitCode;
        Reader input = new InputStreamReader(System.in, StandardCharsets.UTF_8);
        try {
            if (args.length == 0) {
                exitCode = new FactoryOS().run(input, output);
            } else if (args.length == 2 && args[0].equals("--file")) {
                try (FactoryApplication application = new FactoryApplication(new FileCommandStore(Path.of(args[1])))) {
                    exitCode = runCommands(input, output, application::execute);
                }
            } else if (args.length == 1 && args[0].equals("--mysql")) {
                try (FactoryApplication application = new FactoryApplication(new JdbcCommandStore(DatabaseSettings.fromEnvironment()))) {
                    exitCode = runCommands(input, output, application::execute);
                }
            } else if (args.length == 1 && args[0].equals("--requests-mysql")) {
                try (CommandExecutor requests = new JdbcRequestService(DatabaseSettings.fromEnvironment())) {
                    exitCode = runCommands(input, output, command -> executeRequestLine(requests, command));
                }
            } else if (args.length == 2 && args[0].equals("--dispatch-outbox")) {
                int maxBatch;
                try {
                    maxBatch = Integer.parseInt(args[1]);
                } catch (NumberFormatException invalidBatch) {
                    throw invalidInput("outbox batch must be an integer in 1..100");
                }
                if (maxBatch < 1 || maxBatch > 100) {
                    throw invalidInput("outbox batch must be an integer in 1..100");
                }
                DispatchResult dispatched = new OutboxDispatcher(DatabaseSettings.fromEnvironment())
                        .dispatchBatch(maxBatch);
                output.println("DISPATCH loaded=" + dispatched.loaded() + " recorded=" + dispatched.recorded()
                        + " duplicates=" + dispatched.duplicates() + " acknowledged=" + dispatched.acknowledged());
                exitCode = 0;
            } else {
                output.println("ERROR INVALID_INPUT expected no arguments, --file PATH, --mysql, "
                        + "--requests-mysql or --dispatch-outbox MAX_BATCH");
                exitCode = 1;
            }
        } catch (FactoryException failure) {
            output.println("ERROR " + failure.code() + " " + failure.getMessage());
            exitCode = 1;
        } catch (StoreException failure) {
            output.println("ERROR STORAGE " + failure.getMessage());
            exitCode = 1;
        }
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    /** 显式可靠模式中request KEY COMMAND保留同key；普通命令每次是新请求。 */
    public static String executeRequestLine(CommandExecutor requests, String line) {
        java.util.Objects.requireNonNull(requests, "requests");
        if (line == null || line.isBlank() || line.length() > 600
                || line.indexOf('\n') >= 0 || line.indexOf('\r') >= 0) {
            throw invalidInput("request line must be one nonblank line of at most 600 characters");
        }
        String[] request = line.strip().split("\\s+", 3);
        if (request[0].equals("request")) {
            if (request.length != 3) {
                throw invalidInput("expected: request KEY COMMAND");
            }
            return requests.execute(request[1], request[2]);
        }
        return requests.execute(line);
    }

    // region command-loop
    /** 逐行执行；拒绝后继续以便查询状态，任何拒绝令最终退出码为1。流归调用者所有。 */
    public int run(Reader input, PrintWriter output) throws IOException {
        return runCommands(input, output, this::execute);
    }

    /** 入口格式化拒绝；无法确认落盘时返回存储失败。 */
    public static int runCommands(Reader input, PrintWriter output, Function<String, String> execute) throws IOException {
        BufferedReader lines = new BufferedReader(input);
        int exitCode = 0;
        String line;
        while ((line = lines.readLine()) != null) {
            if (line.isBlank() || line.stripLeading().startsWith("#")) {
                continue;
            }
            try {
                output.println(execute.apply(line));
            } catch (FactoryException rejection) {
                output.println("ERROR " + rejection.code() + " " + rejection.getMessage());
                exitCode = 1;
            } catch (StoreException failure) {
                output.println("ERROR STORAGE " + failure.getMessage());
                exitCode = 1;
            }
        }
        output.flush();
        return exitCode;
    }
    // endregion command-loop

    // region command-outcome
    /** 保留已发布的文本结果；只需要结果的CLI和历史重放丢弃当前事件。 */
    public String execute(String command) {
        return executeWithOutcome(command).result();
    }

    /** 执行当前命令；只有真实成功的完工路径携带类型明确事实，拒绝不修改状态。 */
    public CommandOutcome executeWithOutcome(String command) {
        if (command == null || command.length() > 512 || command.isBlank()) {
            throw invalidInput("command must contain 1..512 characters");
        }
        String[] words = command.strip().split("\\s+");
        return switch (words[0]) {
            case "material" -> {
                syntax(words, 4, "add");
                Material.Kind kind;
                try {
                    kind = Material.Kind.valueOf(words[3]);
                } catch (IllegalArgumentException invalidKind) {
                    throw invalidInput("material kind must be RAW or PRODUCT");
                }
                factory.addMaterial(words[2], kind);
                yield CommandOutcome.withoutEvent("OK material " + words[2] + " " + kind);
            }
            case "purchase" -> CommandOutcome.withoutEvent(purchaseCommand(words));
            case "production" -> productionCommand(words);
            case "stock" -> {
                if (words.length != 2) {
                    throw invalidInput("expected: stock CODE");
                }
                String code = identifier(words[1]);
                yield CommandOutcome.withoutEvent("STOCK " + code + " " + factory.stockPieces(code));
            }
            default -> throw invalidInput("unknown command: " + words[0]);
        };
    }

    // endregion command-outcome

    private String purchaseCommand(String[] words) {
        if (words.length < 2) {
            throw invalidInput("expected purchase action");
        }
        return switch (words[1]) {
            case "create" -> {
                boolean controlled = controlledCreation(words, 5);
                String id = identifier(words[2]);
                String code = identifier(words[3]);
                int pieces = positivePieces(words[4]);
                if (controlled) {
                    factory.createControlledPurchase(id, code, pieces);
                } else {
                    factory.createPurchase(id, code, pieces);
                }
                yield "OK purchase " + id + " " + factory.purchase(id).status();
            }
            case "approve", "cancel" -> {
                syntax(words, 3, words[1]);
                String id = identifier(words[2]);
                PurchaseOrder purchase = factory.purchase(id);
                if (words[1].equals("approve")) {
                    purchase.approve();
                } else {
                    purchase.cancel();
                }
                yield "OK purchase " + id + " " + purchase.status();
            }
            case "receive" -> {
                syntax(words, 3, "receive");
                String id = identifier(words[2]);
                factory.purchase(id).receive();
                yield "OK purchase " + id + " RECEIVED";
            }
            case "show" -> {
                syntax(words, 3, "show");
                String id = identifier(words[2]);
                PurchaseOrder purchase = factory.purchase(id);
                yield "PURCHASE " + id + " " + purchase.materialCode() + " " + purchase.pieces()
                        + " " + purchase.status();
            }
            default -> throw invalidInput("unknown purchase action: " + words[1]);
        };
    }

    private CommandOutcome productionCommand(String[] words) {
        if (words.length < 2) {
            throw invalidInput("expected production action");
        }
        return switch (words[1]) {
            case "create" -> {
                boolean controlled = controlledCreation(words, 7);
                String id = identifier(words[2]);
                String productCode = identifier(words[3]);
                String rawCode = identifier(words[4]);
                int productPieces = positivePieces(words[5]);
                int rawPerProduct = positivePieces(words[6]);
                if (controlled) {
                    factory.createControlledProduction(id, productCode, rawCode,
                            productPieces, rawPerProduct);
                } else {
                    factory.createProduction(id, productCode, rawCode, productPieces, rawPerProduct);
                }
                yield CommandOutcome.withoutEvent("OK production " + id + " " + factory.production(id).status());
            }
            case "approve", "issue", "rework", "cancel" -> {
                syntax(words, 3, words[1]);
                String id = identifier(words[2]);
                ProductionTask production = factory.production(id);
                switch (words[1]) {
                    case "approve" -> production.approve();
                    case "issue" -> production.issue();
                    case "rework" -> production.rework();
                    case "cancel" -> production.cancel();
                    default -> throw invalidInput("unknown production action: " + words[1]);
                }
                yield CommandOutcome.withoutEvent("OK production " + id + " " + production.status());
            }
            case "quality" -> {
                syntax(words, 4, "quality");
                String id = identifier(words[2]);
                ProductionTask.QualityResult result;
                try {
                    result = ProductionTask.QualityResult.valueOf(words[3]);
                } catch (IllegalArgumentException invalidResult) {
                    throw invalidInput("quality result must be PASS or FAIL");
                }
                ProductionTask production = factory.production(id);
                production.recordQuality(result);
                yield CommandOutcome.withoutEvent("OK production " + id + " " + production.status());
            }
            case "complete" -> {
                syntax(words, 3, "complete");
                String id = identifier(words[2]);
                // region production-completed-event
                ProductionTask production = factory.production(id);
                production.complete();
                ProductionCompleted completed = new ProductionCompleted(
                        production.id(), production.productCode(), production.productPieces());
                yield CommandOutcome.withCompletion("OK production " + id + " COMPLETED", completed);
                // endregion production-completed-event
            }
            case "show" -> {
                syntax(words, 3, "show");
                String id = identifier(words[2]);
                ProductionTask production = factory.production(id);
                yield CommandOutcome.withoutEvent("PRODUCTION " + id + " " + production.productCode()
                        + " " + production.rawCode() + " " + production.productPieces() + " "
                        + production.rawPerProduct() + " " + production.status());
            }
            default -> throw invalidInput("unknown production action: " + words[1]);
        };
    }

    /** 末尾controlled是显式兼容边界；缺少尾词继续按已发布的OPEN语义创建。 */
    private static boolean controlledCreation(String[] words, int count) {
        if (words.length == count) {
            return false;
        }
        if (words.length == count + 1 && words[count].equals("controlled")) {
            return true;
        }
        throw invalidInput("expected optional final token: controlled");
    }

    private static void syntax(String[] words, int count, String action) {
        if (words.length != count || !words[1].equals(action)) {
            throw invalidInput("wrong arguments for " + words[0] + " " + action);
        }
    }

    private static String identifier(String value) {
        return Identifiers.requireValid(value);
    }

    private static int positivePieces(String value) {
        if (!value.matches("[0-9]+")) {
            throw invalidInput("pieces must be an integer in 1..2147483647");
        }
        try {
            return Pieces.requirePositive(Integer.parseInt(value));
        } catch (NumberFormatException invalidNumber) {
            throw invalidInput("pieces must be an integer in 1..2147483647");
        }
    }

    private static FactoryException invalidInput(String message) {
        return new FactoryException(FactoryException.Code.INVALID_INPUT, message);
    }
}
