package factoryos;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** 单线程、进程内的命令行工厂；退出即丢失状态，不提供持久化或并发保证。 */
public final class FactoryOS {
    private final Map<String, String> materialKinds = new LinkedHashMap<>();
    private final Map<String, Integer> stockPieces = new LinkedHashMap<>();
    private final Map<String, Purchase> purchases = new LinkedHashMap<>();
    private final Map<String, Production> productions = new LinkedHashMap<>();

    public static void main(String[] args) throws IOException {
        PrintWriter output = new PrintWriter(
                new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true);
        if (args.length != 0) {
            output.println("ERROR INVALID_INPUT commands must be supplied on standard input");
            System.exit(1);
        }
        int exitCode = new FactoryOS().run(
                new InputStreamReader(System.in, StandardCharsets.UTF_8), output);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    // region command-loop
    /** 逐行执行；拒绝后继续以便查询状态，任何拒绝令最终退出码为1。流归调用者所有。 */
    public int run(Reader input, PrintWriter output) throws IOException {
        BufferedReader lines = new BufferedReader(input);
        int exitCode = 0;
        String line;
        while ((line = lines.readLine()) != null) {
            if (line.isBlank() || line.stripLeading().startsWith("#")) {
                continue;
            }
            try {
                output.println(execute(line));
            } catch (Rejected rejection) {
                output.println("ERROR " + rejection.category + " " + rejection.getMessage());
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
            throw reject("INVALID_INPUT", "command must contain 1..512 characters");
        }
        String[] words = command.strip().split("\\s+");
        return switch (words[0]) {
            case "material" -> {
                syntax(words, 4, "add");
                yield addMaterial(words[2], words[3]);
            }
            case "purchase" -> purchaseCommand(words);
            case "production" -> productionCommand(words);
            case "stock" -> {
                if (words.length != 2) {
                    throw reject("INVALID_INPUT", "expected: stock CODE");
                }
                String code = identifier(words[1]);
                requireMaterial(code);
                yield "STOCK " + code + " " + stockPieces.get(code);
            }
            default -> throw reject("INVALID_INPUT", "unknown command: " + words[0]);
        };
    }

    private String purchaseCommand(String[] words) {
        if (words.length < 2) {
            throw reject("INVALID_INPUT", "expected purchase action");
        }
        return switch (words[1]) {
            case "create" -> {
                syntax(words, 5, "create");
                String id = identifier(words[2]);
                String code = identifier(words[3]);
                int pieces = positivePieces(words[4]);
                requireNewId(purchases, id);
                requireKind(code, "RAW");
                purchases.put(id, new Purchase(code, pieces, false));
                yield "OK purchase " + id + " OPEN";
            }
            case "receive" -> {
                syntax(words, 3, "receive");
                yield receivePurchase(identifier(words[2]));
            }
            case "show" -> {
                syntax(words, 3, "show");
                String id = identifier(words[2]);
                Purchase purchase = requirePurchase(id);
                yield "PURCHASE " + id + " " + purchase.materialCode + " " + purchase.pieces
                        + " " + (purchase.received ? "RECEIVED" : "OPEN");
            }
            default -> throw reject("INVALID_INPUT", "unknown purchase action: " + words[1]);
        };
    }

    private String productionCommand(String[] words) {
        if (words.length < 2) {
            throw reject("INVALID_INPUT", "expected production action");
        }
        return switch (words[1]) {
            case "create" -> {
                syntax(words, 7, "create");
                yield createProduction(identifier(words[2]), identifier(words[3]),
                        identifier(words[4]), positivePieces(words[5]), positivePieces(words[6]));
            }
            case "complete" -> {
                syntax(words, 3, "complete");
                yield completeProduction(identifier(words[2]));
            }
            case "show" -> {
                syntax(words, 3, "show");
                String id = identifier(words[2]);
                Production production = requireProduction(id);
                yield "PRODUCTION " + id + " " + production.productCode + " "
                        + production.rawCode + " " + production.productPieces + " "
                        + production.rawPerProduct + " "
                        + (production.completed ? "COMPLETED" : "OPEN");
            }
            default -> throw reject("INVALID_INPUT", "unknown production action: " + words[1]);
        };
    }

    private String addMaterial(String code, String kind) {
        identifier(code);
        if (!kind.equals("RAW") && !kind.equals("PRODUCT")) {
            throw reject("INVALID_INPUT", "material kind must be RAW or PRODUCT");
        }
        requireNewId(materialKinds, code);
        materialKinds.put(code, kind);
        stockPieces.put(code, 0);
        return "OK material " + code + " " + kind;
    }

    private String receivePurchase(String id) {
        Purchase purchase = requirePurchase(id);
        if (purchase.received) {
            throw reject("STATE_CONFLICT", "purchase already received: " + id);
        }
        int afterReceipt = checkedAdd(stockPieces.get(purchase.materialCode), purchase.pieces);
        stockPieces.put(purchase.materialCode, afterReceipt);
        purchases.put(id, new Purchase(purchase.materialCode, purchase.pieces, true));
        return "OK purchase " + id + " RECEIVED";
    }

    private String createProduction(
            String id, String productCode, String rawCode, int productPieces, int rawPerProduct) {
        requireNewId(productions, id);
        requireKind(productCode, "PRODUCT");
        requireKind(rawCode, "RAW");
        checkedMultiply(productPieces, rawPerProduct);
        productions.put(id, new Production(
                productCode, rawCode, productPieces, rawPerProduct, false));
        return "OK production " + id + " OPEN";
    }

    // region production-complete
    private String completeProduction(String id) {
        Production production = requireProduction(id);
        if (production.completed) {
            throw reject("STATE_CONFLICT", "production already completed: " + id);
        }
        int requiredRaw = checkedMultiply(production.productPieces, production.rawPerProduct);
        int availableRaw = stockPieces.get(production.rawCode);
        if (requiredRaw > availableRaw) {
            throw reject("INSUFFICIENT_STOCK", "material=" + production.rawCode
                    + ", available=" + availableRaw + ", requested=" + requiredRaw);
        }
        // 所有可预期拒绝先于写回；这不是崩溃恢复或并发事务。
        int afterProduction = checkedAdd(
                stockPieces.get(production.productCode), production.productPieces);
        stockPieces.put(production.rawCode, availableRaw - requiredRaw);
        stockPieces.put(production.productCode, afterProduction);
        productions.put(id, new Production(production.productCode, production.rawCode,
                production.productPieces, production.rawPerProduct, true));
        return "OK production " + id + " COMPLETED";
    }
    // endregion production-complete

    private void requireMaterial(String code) {
        if (!materialKinds.containsKey(code)) {
            throw reject("NOT_FOUND", "material not found: " + code);
        }
    }

    private void requireKind(String code, String kind) {
        requireMaterial(code);
        if (!materialKinds.get(code).equals(kind)) {
            throw reject("WRONG_KIND", "material " + code + " must be " + kind);
        }
    }

    private Purchase requirePurchase(String id) {
        Purchase purchase = purchases.get(id);
        if (purchase == null) {
            throw reject("NOT_FOUND", "purchase not found: " + id);
        }
        return purchase;
    }

    private Production requireProduction(String id) {
        Production production = productions.get(id);
        if (production == null) {
            throw reject("NOT_FOUND", "production not found: " + id);
        }
        return production;
    }

    private static void requireNewId(Map<String, ?> entries, String id) {
        if (entries.containsKey(id)) {
            throw reject("DUPLICATE_ID", "duplicate id: " + id);
        }
    }

    private static void syntax(String[] words, int count, String action) {
        if (words.length != count || !words[1].equals(action)) {
            throw reject("INVALID_INPUT", "wrong arguments for " + words[0] + " " + action);
        }
    }

    private static String identifier(String value) {
        if (!value.matches("[A-Z][A-Z0-9-]{0,39}")) {
            throw reject("INVALID_INPUT", "identifier must match [A-Z][A-Z0-9-]{0,39}");
        }
        return value;
    }

    private static int positivePieces(String value) {
        if (!value.matches("[0-9]+")) {
            throw reject("INVALID_INPUT", "pieces must be an integer in 1..2147483647");
        }
        try {
            int pieces = Integer.parseInt(value);
            if (pieces > 0) {
                return pieces;
            }
        } catch (NumberFormatException ignored) {
            // 将输入格式失败归入 CLI 契约，不隐藏业务或系统故障。
        }
        throw reject("INVALID_INPUT", "pieces must be an integer in 1..2147483647");
    }

    private static int checkedAdd(int available, int received) {
        try {
            return Math.addExact(available, received);
        } catch (ArithmeticException overflow) {
            throw reject("QUANTITY_OVERFLOW", "stock exceeds 2147483647 pieces");
        }
    }

    private static int checkedMultiply(int pieces, int perProduct) {
        try {
            return Math.multiplyExact(pieces, perProduct);
        } catch (ArithmeticException overflow) {
            throw reject("QUANTITY_OVERFLOW", "raw requirement exceeds 2147483647 pieces");
        }
    }

    private static Rejected reject(String category, String message) {
        return new Rejected(category, message);
    }

    private record Purchase(String materialCode, int pieces, boolean received) {
    }

    private record Production(
            String productCode, String rawCode, int productPieces, int rawPerProduct,
            boolean completed) {
    }

    private static final class Rejected extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        private final String category;

        private Rejected(String category, String message) {
            super(message);
            this.category = category;
        }
    }
}
