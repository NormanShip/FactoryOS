package factoryos.governance;

import factoryos.domain.FactoryException;
import factoryos.protocol.CommandLine;

/** 唯一动作权限表；领域仍负责数量、引用、库存和单据状态。 */
public final class AccessPolicy {
    // region access-policy
    public void authorize(Actor actor, String command) {
        if (actor == null) {
            throw invalid("authorization requires an actor");
        }
        if (actor.role() == Role.LOCAL_TEACHING) {
            // 本地模式在执行阶段确认语法拒绝，可靠入口才能保存拒绝结果供原键重试。
            CommandLine.requireSingleLine(command);
            return;
        }
        Permission permission = permission(CommandLine.parse(command));
        if (permission == Permission.READ || actor.role() == Role.MANAGER
                || (permission == Permission.OPERATE && actor.role() == Role.OPERATOR)) {
            return;
        }
        throw forbidden("actor role does not allow this action");
    }
    // endregion access-policy

    /** 只识别当前语法形状，未知动作不能被当作一个获准的新功能。 */
    private static Permission permission(CommandLine line) {
        String[] words = line.words();
        if (words.length >= 2 && words[0].equals("warehouse") && words[1].equals("add")) {
            return exact(words, 3, Permission.MANAGE);
        }
        if (words.length >= 2 && words[0].equals("transfer")) {
            return switch (words[1]) {
                case "show" -> exact(words, 3, Permission.READ);
                case "post" -> exact(words, 7, Permission.MANAGE);
                default -> throw invalid("unknown transfer action");
            };
        }
        if (words[0].equals("stock")) {
            if (words.length == 2 || (words.length == 3
                    && (words[1].equals("detail") || words[1].equals("total")))) {
                return Permission.READ;
            }
            if (words.length == 4 && words[1].equals("safety")) {
                return Permission.MANAGE;
            }
            throw invalid("unknown stock action");
        }
        if (words[0].equals("material") && words.length == 4 && words[1].equals("add")) {
            return Permission.OPERATE;
        }
        if (words.length < 2) {
            throw invalid("unknown command shape");
        }
        if (words[0].equals("purchase")) {
            return switch (words[1]) {
                case "show" -> exact(words, 3, Permission.READ);
                case "approve", "cancel" -> exact(words, 3, Permission.MANAGE);
                case "receive" -> exact(words, 3, Permission.OPERATE);
                case "create" -> creation(line);
                default -> throw invalid("unknown purchase action");
            };
        }
        if (words[0].equals("production")) {
            return switch (words[1]) {
                case "show" -> exact(words, 3, Permission.READ);
                case "approve", "cancel", "reserve", "release" -> exact(words, 3, Permission.MANAGE);
                case "issue", "rework", "complete" -> exact(words, 3, Permission.OPERATE);
                case "quality" -> exact(words, 4, Permission.OPERATE);
                case "create" -> creation(line);
                default -> throw invalid("unknown production action");
            };
        }
        throw invalid("unknown command shape");
    }

    private static Permission creation(CommandLine line) {
        if (!line.controlledCreation()) {
            throw forbidden("governed creation requires controlled approval workflow");
        }
        return Permission.OPERATE;
    }

    private static Permission exact(String[] words, int length, Permission permission) {
        if (words.length != length) {
            throw invalid("unknown command shape");
        }
        return permission;
    }

    private enum Permission {
        READ, OPERATE, MANAGE
    }

    private static FactoryException invalid(String message) {
        return new FactoryException(FactoryException.Code.INVALID_INPUT, message);
    }

    private static AccessException forbidden(String message) {
        return new AccessException(403, "FORBIDDEN", message);
    }
}
