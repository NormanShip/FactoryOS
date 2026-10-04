package factoryos.governance;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

/** 三个服务器私有Bearer token；无默认密钥，轮换需要重启，不创建登录会话。 */
public final class TokenAuthenticator {
    private final byte[] viewerToken;
    private final byte[] operatorToken;
    private final byte[] managerToken;

    public TokenAuthenticator(String viewer, String operator, String manager) {
        if (!validToken(viewer) || !validToken(operator) || !validToken(manager)
                || viewer.equals(operator) || viewer.equals(manager) || operator.equals(manager)) {
            throw new IllegalArgumentException(
                    "three distinct 32..128 character ASCII URL-safe tokens are required");
        }
        viewerToken = viewer.getBytes(StandardCharsets.US_ASCII);
        operatorToken = operator.getBytes(StandardCharsets.US_ASCII);
        managerToken = manager.getBytes(StandardCharsets.US_ASCII);
    }

    // region bearer-authentication
    /** 重复Header、逗号合并值与额外空白均拒绝；比较全部候选后才选择服务器身份。 */
    public Actor authenticate(List<String> authorization) {
        if (authorization == null || authorization.size() != 1) {
            throw unauthenticated();
        }
        String header = authorization.getFirst();
        if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)
                || !validToken(header.substring(7))) {
            throw unauthenticated();
        }
        byte[] supplied = header.substring(7).getBytes(StandardCharsets.US_ASCII);
        boolean viewer = MessageDigest.isEqual(viewerToken, supplied);
        boolean operator = MessageDigest.isEqual(operatorToken, supplied);
        boolean manager = MessageDigest.isEqual(managerToken, supplied);
        if (viewer) {
            return new Actor("viewer", Role.VIEWER);
        }
        if (operator) {
            return new Actor("operator", Role.OPERATOR);
        }
        if (manager) {
            return new Actor("manager", Role.MANAGER);
        }
        throw unauthenticated();
    }
    // endregion bearer-authentication

    private static boolean validToken(String token) {
        return token != null && token.matches("[A-Za-z0-9_-]{32,128}");
    }

    private static AccessException unauthenticated() {
        return new AccessException(401, "UNAUTHENTICATED", "one valid Bearer token is required");
    }
}
