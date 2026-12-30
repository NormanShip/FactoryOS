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
import factoryos.domain.StockTransfer;
import factoryos.domain.WarehouseId;
import factoryos.protocol.CommandLine;

/** 普通Java业务命令解析；不装配存储，不依赖CLI或网络入口。 */
public final class Commands {
    private final Factory factory = new Factory();

    public WorkshopSnapshot snapshot() {
        return WorkshopSnapshot.from(factory);
    }

    // region command-outcome
    /** 保留已发布的文本结果；只需要结果的CLI和历史重放丢弃当前事件。 */
    public String execute(String command) {
        return executeWithOutcome(command).result();
    }

    /** 执行当前命令；只有真实成功的完工路径携带类型明确事实，拒绝不修改状态。 */
    public CommandOutcome executeWithOutcome(String command) {
        CommandLine line = CommandLine.parse(command);
        String[] words = line.words();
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
            case "warehouse" -> {
                syntax(words, 3, "add");
                factory.addWarehouse(new WarehouseId(words[2]));
                yield CommandOutcome.mutation("OK warehouse " + words[2]);
            }
            case "transfer" -> transferCommand(words);
            case "purchase" -> purchaseCommand(line);
            case "production" -> productionCommand(line);
            case "stock" -> stockCommand(words, line.warehouse());
            default -> throw invalidInput("unknown command: " + words[0]);
        };
    }

    // endregion command-outcome

    private CommandOutcome transferCommand(String[] words) {
        if (words.length == 3 && words[1].equals("show")) {
            StockTransfer move = factory.transfer(words[2]);
            return CommandOutcome.query("TRANSFER " + move.id() + " " + move.code() + " "
                    + move.from().value() + " " + move.to().value() + " " + move.pieces() + " POSTED");
        }
        syntax(words, 7, "post");
        StockTransfer move = new StockTransfer(words[2], words[3], new WarehouseId(words[4]),
                new WarehouseId(words[5]), positivePieces(words[6]));
        factory.postTransfer(move);
        return CommandOutcome.mutation("OK transfer " + move.id() + " POSTED");
    }

    private static String location(WarehouseId warehouse) {
        return WarehouseId.MAIN.equals(warehouse) ? "" : " AT " + warehouse.value();
    }

    private CommandOutcome stockCommand(String[] words, WarehouseId warehouse) {
        String suffix = location(warehouse);
        if (words.length == 3 && words[1].equals("total")) {
            String code = identifier(words[2]);
            return CommandOutcome.query("STOCK " + code + " TOTAL " + factory.totalOnHand(code));
        }
        if (words.length == 2) {
            String code = identifier(words[1]);
            return CommandOutcome.query("STOCK " + code + " " + factory.stockPosition(warehouse, code).onHand() + suffix);
        }
        if (words.length == 3 && words[1].equals("detail")) {
            String code = identifier(words[2]);
            StockPosition stock = factory.stockPosition(warehouse, code);
            return CommandOutcome.query("STOCK " + code + " ON_HAND " + stock.onHand()
                    + " SAFETY " + stock.safety() + " RESERVED " + stock.reserved() + " FREE " + stock.free() + suffix);
        }
        if (words.length == 4 && words[1].equals("safety")) {
            String code = identifier(words[2]);
            int pieces = parsePieces(words[3], 0);
            factory.setSafety(warehouse, code, pieces);
            return CommandOutcome.mutation("OK stock " + code + " SAFETY " + pieces + suffix);
        }
        throw invalidInput("expected stock CODE, stock detail CODE, stock safety CODE PIECES or stock total CODE");
    }

    private CommandOutcome purchaseCommand(CommandLine line) {
        String[] words = line.words();
        if (words.length < 2) {
            throw invalidInput("expected purchase action");
        }
        return switch (words[1]) {
            case "create" -> {
                boolean controlled = line.controlledCreation();
                String id = identifier(words[2]);
                String code = identifier(words[3]);
                int pieces = positivePieces(words[4]);
                if (controlled) {
                    factory.createControlledPurchase(line.warehouse(), id, code, pieces);
                } else {
                    factory.createPurchase(line.warehouse(), id, code, pieces);
                }
                yield CommandOutcome.mutation("OK purchase " + id + " " + factory.purchase(id).status()
                        + location(line.warehouse()));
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
                        + " " + purchase.pieces() + " " + purchase.status() + location(purchase.warehouse()));
            }
            default -> throw invalidInput("unknown purchase action: " + words[1]);
        };
    }

    private CommandOutcome productionCommand(CommandLine line) {
        String[] words = line.words();
        if (words.length < 2) {
            throw invalidInput("expected production action");
        }
        return switch (words[1]) {
            case "create" -> {
                boolean controlled = line.controlledCreation();
                String id = identifier(words[2]);
                String productCode = identifier(words[3]);
                String rawCode = identifier(words[4]);
                int productPieces = positivePieces(words[5]);
                int rawPerProduct = positivePieces(words[6]);
                if (controlled) {
                    factory.createControlledProduction(line.warehouse(), id, productCode, rawCode,
                            productPieces, rawPerProduct);
                } else {
                    factory.createProduction(line.warehouse(), id, productCode, rawCode, productPieces, rawPerProduct);
                }
                yield CommandOutcome.mutation("OK production " + id + " " + factory.production(id).status()
                        + location(line.warehouse()));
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
                        + production.rawPerProduct() + " " + production.status()
                        + location(production.warehouse()));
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
