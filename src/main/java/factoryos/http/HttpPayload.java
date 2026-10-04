package factoryos.http;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import factoryos.application.port.CommandExecutor;
import factoryos.domain.FactoryException;
import factoryos.application.port.StoreException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** HTTP的字节、JSON和状态码契约；领域对象不需要知道网络协议。 */
public final class HttpPayload {
    public static final int MAX_BODY_BYTES = 2048;

    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .streamReadConstraints(StreamReadConstraints.builder()
                    .maxNestingDepth(4).maxStringLength(2048).maxNumberLength(20).build())
            .build()).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private HttpPayload() {
    }

    // region http-request
    /** 不做数字到字符串的宽松转换；完整验证后才把命令交给应用。 */
    public static String command(byte[] body, String contentType) {
        requireJsonUtf8(contentType);
        if (body == null || body.length == 0 || body.length > MAX_BODY_BYTES) {
            throw invalid("request body must contain 1..2048 bytes");
        }
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(body)).toString();
        } catch (CharacterCodingException invalidUtf8) {
            throw invalid("request body must be valid UTF-8");
        }
        JsonNode request;
        try {
            request = JSON.readTree(text);
        } catch (JsonProcessingException malformedJson) {
            throw invalid("request body must be one JSON object without duplicate fields");
        }
        if (request == null || !request.isObject() || request.size() != 1
                || !request.has("command") || !request.get("command").isTextual()) {
            throw invalid("request must contain only a command string");
        }
        String command = request.get("command").textValue();
        if (command.isBlank() || command.length() > 512
                || command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0) {
            throw invalid("command must be one nonblank line of 1..512 characters");
        }
        return command;
    }
    // endregion http-request

    /** 协议适配只呈现已知拒绝；未知程序故障不伪装成业务错误。 */
    public static Outcome execute(CommandExecutor application, String command) {
        return execute(application, command, null);
    }

    public static Outcome execute(CommandExecutor application, String command, String requestKey) {
        Objects.requireNonNull(application, "application");
        try {
            String result = requestKey == null ? application.execute(command)
                    : application.execute(requestKey, command);
            return new Outcome(200, new Response(result, null, null));
        } catch (FactoryException rejection) {
            return refusal(rejection);
        } catch (StoreException unavailable) {
            // 存储异常可能含文件路径或连接细节；客户端只得到稳定的可用性边界。
            return new Outcome(503, new Response(null, "STORAGE", "command storage is unavailable"));
        }
    }

    /** 重复的幂等Header有歧义；两个HTTP入口都在变更前拒绝。 */
    public static String requestKey(java.util.List<String> values) {
        Objects.requireNonNull(values, "values");
        if (values.size() > 1) {
            throw invalid("exactly one Idempotency-Key is allowed");
        }
        return values.isEmpty() ? null : values.getFirst();
    }

    public static Outcome refusal(FactoryException rejection) {
        Objects.requireNonNull(rejection, "rejection");
        int status = switch (rejection.code()) {
            case INVALID_INPUT, WRONG_KIND -> 400;
            case NOT_FOUND -> 404;
            case DUPLICATE_ID, STATE_CONFLICT, INSUFFICIENT_STOCK, QUANTITY_OVERFLOW -> 409;
        };
        return new Outcome(status,
                new Response(null, rejection.code().name(), rejection.getMessage()));
    }

    public static byte[] encode(Response response) throws IOException {
        return JSON.writeValueAsBytes(Objects.requireNonNull(response, "response"));
    }

    public record Response(String result, String code, String message) {
        public Response {
            boolean success = result != null && code == null && message == null;
            boolean failure = result == null && code != null && !code.isBlank()
                    && message != null && !message.isBlank();
            if (!success && !failure) {
                throw new IllegalArgumentException("response must contain a result or a refusal");
            }
        }
    }

    public record Outcome(int status, Response body) {
        public Outcome {
            if (status < 100 || status > 599) {
                throw new IllegalArgumentException("invalid HTTP status");
            }
            Objects.requireNonNull(body, "body");
        }
    }

    private static void requireJsonUtf8(String contentType) {
        if (contentType == null) {
            throw invalid("Content-Type must be application/json with UTF-8");
        }
        String[] parts = contentType.split(";", -1);
        if (!parts[0].strip().equalsIgnoreCase("application/json") || parts.length > 2) {
            throw invalid("Content-Type must be application/json with UTF-8");
        }
        if (parts.length == 2) {
            String charset = parts[1].strip();
            if (!charset.matches("(?i)charset\\s*=\\s*(UTF-8|\"UTF-8\")")) {
                throw invalid("JSON charset must be UTF-8");
            }
        }
    }

    private static FactoryException invalid(String message) {
        return new FactoryException(FactoryException.Code.INVALID_INPUT, message);
    }
}
