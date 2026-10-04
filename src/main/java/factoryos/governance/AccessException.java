package factoryos.governance;

/** 认证/授权拒绝与领域的数量、状态拒绝具有不同的明确边界。 */
public final class AccessException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final int status;
    private final String code;

    public AccessException(int status, String code, String message) {
        super(message);
        if ((status != 401 && status != 403) || code == null || code.isBlank()
                || message == null || message.isBlank()) {
            throw new IllegalArgumentException("access refusal requires status 401/403, code and message");
        }
        this.status = status;
        this.code = code;
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }
}
