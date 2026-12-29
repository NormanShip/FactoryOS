package factoryos.application;

import factoryos.domain.Factory;
import factoryos.domain.FactoryException;
import factoryos.domain.Identifiers;
import factoryos.domain.Material;
import factoryos.domain.Pieces;
import factoryos.domain.ProductionCompleted;
import factoryos.domain.ProductionTask;
import factoryos.domain.PurchaseOrder;
import factoryos.domain.StockPosition;

/** 普通Java业务命令解析；不装配存储，不依赖CLI或网络入口。 */
public final class Commands {
    private final Factory factory = new Factory();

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
                yield CommandOutcome.mutation("OK material " + words[2] + " " + kind);
            }
            case "purchase" -> purchaseCommand(words);
            case "production" -> productionCommand(words);
            case "stock" -> stockCommand(words);
            default -> throw invalidInput("unknown command: " + words[0]);
        };
    }

    // endregion command-outcome

    private CommandOutcome stockCommand(String[] words) {
        if (words.length == 2) {
            String code = identifier(words[1]);
            return CommandOutcome.query("STOCK " + code + " " + factory.stockPieces(code));
        }
        if (words.length == 3 && words[1].equals("detail")) {
            String code = identifier(words[2]);
            StockPosition stock = factory.stockPosition(code);
            return CommandOutcome.query("STOCK " + code + " ON_HAND " + stock.onHand()
                    + " SAFETY " + stock.safety() + " RESERVED " + stock.reserved() + " FREE " + stock.free());
        }
        if (words.length == 4 && words[1].equals("safety")) {
            String code = identifier(words[2]);
            int pieces = parsePieces(words[3], 0);
            factory.setSafety(code, pieces);
            return CommandOutcome.mutation("OK stock " + code + " SAFETY " + pieces);
        }
        throw invalidInput("expected: stock CODE, stock detail CODE or stock safety CODE PIECES");
    }

    private CommandOutcome purchaseCommand(String[] words) {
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
                yield CommandOutcome.mutation("OK purchase " + id + " " + factory.purchase(id).status());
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
                yield CommandOutcome.mutation("OK purchase " + id + " " + purchase.status());
            }
            case "receive" -> {
                syntax(words, 3, "receive");
                String id = identifier(words[2]);
                factory.purchase(id).receive();
                yield CommandOutcome.mutation("OK purchase " + id + " RECEIVED");
            }
            case "show" -> {
                syntax(words, 3, "show");
                String id = identifier(words[2]);
                PurchaseOrder purchase = factory.purchase(id);
                yield CommandOutcome.query("PURCHASE " + id + " " + purchase.materialCode()
                        + " " + purchase.pieces() + " " + purchase.status());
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
                yield CommandOutcome.mutation("OK production " + id + " " + factory.production(id).status());
            }
            case "approve", "reserve", "release", "issue", "rework", "cancel" -> {
                syntax(words, 3, words[1]);
                String id = identifier(words[2]);
                ProductionTask production = factory.production(id);
                switch (words[1]) {
                    case "approve" -> production.approve();
                    case "reserve" -> production.reserve();
                    case "release" -> production.release();
                    case "issue" -> production.issue();
                    case "rework" -> production.rework();
                    case "cancel" -> production.cancel();
                    default -> throw invalidInput("unknown production action: " + words[1]);
                }
                yield CommandOutcome.mutation("OK production " + id + " " + production.status());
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
                yield CommandOutcome.mutation("OK production " + id + " " + production.status());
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
                yield CommandOutcome.query("PRODUCTION " + id + " " + production.productCode()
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
        return Pieces.requirePositive(parsePieces(value, 1));
    }

    private static int parsePieces(String value, int minimum) {
        if (!value.matches("[0-9]+")) {
            throw invalidInput("pieces must be an integer in " + minimum + "..2147483647");
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException invalidNumber) {
            throw invalidInput("pieces must be an integer in " + minimum + "..2147483647");
        }
    }

    private static FactoryException invalidInput(String message) {
        return new FactoryException(FactoryException.Code.INVALID_INPUT, message);
    }
}
