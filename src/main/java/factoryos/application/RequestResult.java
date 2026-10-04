package factoryos.application;

import factoryos.domain.FactoryException;

/** 可保存并原样重放的成功或业务拒绝；存储故障不属于已确认结果。 */
public record RequestResult(String result, FactoryException.Code code, String message) {
    public RequestResult {
        boolean success = result != null && !result.isBlank() && code == null && message == null;
        boolean refusal = result == null && code != null && message != null && !message.isBlank();
        if (!success && !refusal) {
            throw new IllegalArgumentException("request result must contain success or business refusal");
        }
    }

    public static RequestResult success(String result) {
        return new RequestResult(result, null, null);
    }

    public static RequestResult refusal(FactoryException refusal) {
        java.util.Objects.requireNonNull(refusal, "refusal");
        return new RequestResult(null, refusal.code(), refusal.getMessage());
    }

    public String valueOrThrow() {
        if (code != null) {
            throw new FactoryException(code, message);
        }
        return result;
    }
}
