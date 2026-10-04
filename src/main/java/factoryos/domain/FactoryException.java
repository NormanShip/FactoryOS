package factoryos.domain;

import java.util.Objects;

/** 可预期的业务拒绝；调用者通过类别决定如何呈现，不吞掉未知系统故障。 */
public final class FactoryException extends IllegalArgumentException {
    private static final long serialVersionUID = 1L;

    public enum Code {
        INVALID_INPUT, DUPLICATE_ID, NOT_FOUND, WRONG_KIND, STATE_CONFLICT,
        INSUFFICIENT_STOCK, QUANTITY_OVERFLOW
    }

    private final Code code;

    public FactoryException(Code code, String message) {
        super(Objects.requireNonNull(message, "message"));
        this.code = Objects.requireNonNull(code, "code");
    }

    public Code code() {
        return code;
    }
}
