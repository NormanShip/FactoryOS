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
import factoryos.persistence.StoreException;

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
            } else {
                output.println("ERROR INVALID_INPUT expected no arguments, --file PATH or --mysql");
                exitCode = 1;
            }
        } catch (StoreException failure) {
            output.println("ERROR STORAGE " + failure.getMessage());
            exitCode = 1;
        }
        if (exitCode != 0) {
            System.exit(exitCode);
        }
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

    /** 执行一条命令，返回一行业务结果；已承诺的拒绝不修改任何状态。 */
    public String execute(String command) {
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
                yield "OK material " + words[2] + " " + kind;
            }
            case "purchase" -> purchaseCommand(words);
            case "production" -> productionCommand(words);
            case "stock" -> {
                if (words.length != 2) {
                    throw invalidInput("expected: stock CODE");
                }
                String code = identifier(words[1]);
                yield "STOCK " + code + " " + factory.stockPieces(code);
            }
            default -> throw invalidInput("unknown command: " + words[0]);
        };
    }

    private String purchaseCommand(String[] words) {
        if (words.length < 2) {
            throw invalidInput("expected purchase action");
        }
        return switch (words[1]) {
            case "create" -> {
                syntax(words, 5, "create");
                String id = identifier(words[2]);
                String code = identifier(words[3]);
                int pieces = positivePieces(words[4]);
                factory.createPurchase(id, code, pieces);
                yield "OK purchase " + id + " OPEN";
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

    private String productionCommand(String[] words) {
        if (words.length < 2) {
            throw invalidInput("expected production action");
        }
        return switch (words[1]) {
            case "create" -> {
                syntax(words, 7, "create");
                String id = identifier(words[2]);
                factory.createProduction(id, identifier(words[3]), identifier(words[4]),
                        positivePieces(words[5]), positivePieces(words[6]));
                yield "OK production " + id + " OPEN";
            }
            case "complete" -> {
                syntax(words, 3, "complete");
                String id = identifier(words[2]);
                factory.production(id).complete();
                yield "OK production " + id + " COMPLETED";
            }
            case "show" -> {
                syntax(words, 3, "show");
                String id = identifier(words[2]);
                ProductionTask production = factory.production(id);
                yield "PRODUCTION " + id + " " + production.productCode() + " "
                        + production.rawCode() + " " + production.productPieces() + " "
                        + production.rawPerProduct() + " "
                        + production.status();
            }
            default -> throw invalidInput("unknown production action: " + words[1]);
        };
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
