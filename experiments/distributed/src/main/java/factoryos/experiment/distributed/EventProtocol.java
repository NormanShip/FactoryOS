package factoryos.experiment.distributed;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import factoryos.application.port.StoreException;
import factoryos.domain.FactoryException;
import factoryos.domain.ProductionCompleted;
import factoryos.events.OutboxEvent;
import factoryos.events.ReceiptResult;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** 实验的严格字节协议；eventId使用字符串，避免客户端整数精度丢失。 */
public final class EventProtocol {
    public static final int MAX_BYTES = 2048;
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .streamReadConstraints(StreamReadConstraints.builder()
                    .maxNestingDepth(2).maxStringLength(MAX_BYTES).maxNumberLength(20).build())
            .build()).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private EventProtocol() {
    }

    public static byte[] encodeEvent(OutboxEvent event) {
        if (event == null) {
            throw invalid("event is required");
        }
        ObjectNode body = JSON.createObjectNode();
        body.put("eventId", Long.toString(event.eventId()));
        body.put("productionId", event.production().productionId());
        body.put("productCode", event.production().productCode());
        body.put("productPieces", event.production().productPieces());
        return encode(body);
    }

    public static OutboxEvent decodeEvent(byte[] bytes) {
        JsonNode body = object(bytes);
        if (body.size() != 4 || !body.has("eventId") || !body.has("productionId")
                || !body.has("productCode") || !body.has("productPieces")
                || !body.get("productionId").isTextual() || !body.get("productCode").isTextual()
                || !body.get("productPieces").isIntegralNumber()
                || !body.get("productPieces").canConvertToInt()) {
            throw invalid("event requires exactly four typed fields");
        }
        return new OutboxEvent(eventId(body.get("eventId")), new ProductionCompleted(
                body.get("productionId").textValue(), body.get("productCode").textValue(),
                body.get("productPieces").intValue()));
    }

    public static byte[] encodeReceipt(long eventId, ReceiptResult receipt) {
        if (eventId <= 0 || receipt == null) {
            throw invalid("receipt requires a positive event ID and confirmed result");
        }
        ObjectNode body = JSON.createObjectNode();
        body.put("eventId", Long.toString(eventId));
        body.put("receipt", receipt.name());
        return encode(body);
    }

    /** 成功HTTP状态仍不足以确认；ID必须对应当前事件，枚举也必须明确。 */
    public static ReceiptResult decodeReceipt(byte[] bytes, long expectedEventId) {
        JsonNode body = object(bytes);
        if (expectedEventId <= 0 || body.size() != 2 || !body.has("eventId")
                || !body.has("receipt") || !body.get("receipt").isTextual()
                || eventId(body.get("eventId")) != expectedEventId) {
            throw invalid("receipt must confirm exactly the expected event");
        }
        try {
            return ReceiptResult.valueOf(body.get("receipt").textValue());
        } catch (IllegalArgumentException unknownReceipt) {
            throw invalid("receipt result is unknown");
        }
    }

    static byte[] refusal(String code, String message) {
        ObjectNode body = JSON.createObjectNode();
        body.putNull("result");
        body.put("code", code);
        body.put("message", message);
        return encode(body);
    }

    static void requireJsonUtf8(String contentType) {
        if (contentType == null) {
            throw invalid("Content-Type must be application/json with UTF-8");
        }
        String[] parts = contentType.split(";", -1);
        if (!parts[0].strip().equalsIgnoreCase("application/json") || parts.length > 2
                || (parts.length == 2 && !parts[1].strip()
                        .matches("(?i)charset\\s*=\\s*(UTF-8|\"UTF-8\")"))) {
            throw invalid("Content-Type must be application/json with UTF-8");
        }
    }

    static void requireToken(String token) {
        if (!validToken(token)) {
            throw new IllegalArgumentException("one private 32..128 character URL-safe token is required");
        }
    }

    static boolean validToken(String token) {
        return token != null && token.matches("[A-Za-z0-9_-]{32,128}");
    }

    private static JsonNode object(byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_BYTES) {
            throw invalid("JSON body must contain 1..2048 bytes");
        }
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException invalidUtf8) {
            throw invalid("JSON body must be valid UTF-8");
        }
        try {
            JsonNode body = JSON.readTree(text);
            if (body == null || !body.isObject()) {
                throw invalid("JSON body must be one object");
            }
            return body;
        } catch (JsonProcessingException malformedJson) {
            throw invalid("JSON body must be one object without duplicate fields or trailing tokens");
        }
    }

    private static long eventId(JsonNode node) {
        if (!node.isTextual() || !node.textValue().matches("[1-9][0-9]{0,18}")) {
            throw invalid("eventId must be a positive decimal string");
        }
        try {
            return Long.parseLong(node.textValue());
        } catch (NumberFormatException overflow) {
            throw invalid("eventId exceeds the signed long range");
        }
    }

    private static byte[] encode(ObjectNode body) {
        try {
            return JSON.writeValueAsBytes(body);
        } catch (JsonProcessingException encodingFailure) {
            throw new StoreException("cannot encode the receipt protocol", encodingFailure);
        }
    }

    private static FactoryException invalid(String message) {
        return new FactoryException(FactoryException.Code.INVALID_INPUT, message);
    }
}
