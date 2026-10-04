package factoryos.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import factoryos.domain.FactoryException;
import factoryos.governance.AccessException;
import factoryos.governance.TokenAuthenticator;
import factoryos.history.CommandKind;
import factoryos.history.HistoryPage;
import factoryos.history.HistoryQuery;
import factoryos.http.HttpPayload;
import factoryos.application.port.HistoryReader;
import factoryos.application.port.StoreException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/** 历史是具体基础设施读取；Controller只处理协议，不回放业务或自行分页。 */
@RestController
public final class HistoryController {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> PARAMETERS = Set.of("kind", "after", "limit");
    private final Optional<HistoryReader> history;
    private final Optional<TokenAuthenticator> authentication;

    public HistoryController(Optional<HistoryReader> history) {
        this(history, Optional.empty());
    }

    @Autowired
    public HistoryController(Optional<HistoryReader> history,
            Optional<TokenAuthenticator> authentication) {
        this.history = Objects.requireNonNull(history, "history");
        this.authentication = Objects.requireNonNull(authentication, "authentication");
    }

    // region history-http
    /** nextAfter为null只说明本次读取到可见末页，不提供跨请求快照。 */
    @RequestMapping(path = "/history")
    public ResponseEntity<byte[]> history(HttpServletRequest request) throws IOException {
        try {
            if (authentication.isPresent()) {
                // 三个认证角色都可读取；此短连接查询暂不承诺持久访问审计。
                authentication.orElseThrow()
                        .authenticate(Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION)));
            }
            if (!request.getMethod().equals("GET")) {
                return getRequired();
            }
            HistoryQuery query = query(request.getParameterMap());
            if (history.isEmpty()) {
                return refusal(501, "UNSUPPORTED", "history requires mysql or reliable-mysql storage");
            }
            HistoryPage page = history.orElseThrow().page(query);
            return response(200, JSON.writeValueAsBytes(page));
        } catch (AccessException refused) {
            return refusal(refused.status(), refused.code(), refused.getMessage());
        } catch (FactoryException invalidRequest) {
            HttpPayload.Outcome outcome = HttpPayload.refusal(invalidRequest);
            return response(outcome.status(), HttpPayload.encode(outcome.body()));
        } catch (StoreException unavailable) {
            return refusal(503, "STORAGE", "history storage is unavailable");
        }
    }
    // endregion history-http

    /** 显式OPTIONS映射避免Spring自动200与既有方法拒绝边界分叉。 */
    @RequestMapping(path = "/history", method = RequestMethod.OPTIONS)
    public ResponseEntity<byte[]> options(HttpServletRequest request) throws IOException {
        return history(request);
    }

    static HistoryQuery query(Map<String, String[]> parameters) {
        if (parameters == null) {
            throw invalid("history query parameters are required");
        }
        for (Map.Entry<String, String[]> parameter : parameters.entrySet()) {
            String[] values = parameter.getValue();
            if (parameter.getKey() == null || !PARAMETERS.contains(parameter.getKey())
                    || values == null || values.length != 1 || values[0] == null) {
                throw invalid("history parameters must be known and occur exactly once");
            }
        }
        String kind = value(parameters, "kind", null);
        if (kind == null) {
            throw invalid("history requires a command kind");
        }
        try {
            String after = value(parameters, "after", "0");
            String limit = value(parameters, "limit", "50");
            if (!after.matches("[0-9]+") || !limit.matches("[0-9]+")) {
                throw invalid("after and limit must contain only decimal digits");
            }
            return new HistoryQuery(CommandKind.valueOf(kind), Long.parseLong(after),
                    Integer.parseInt(limit));
        } catch (IllegalArgumentException invalidValue) {
            if (invalidValue instanceof FactoryException rejection) {
                throw rejection;
            }
            throw invalid("kind, after or limit is outside the history query range");
        }
    }

    private static String value(Map<String, String[]> parameters, String name, String defaultValue) {
        String[] values = parameters.get(name);
        return values == null ? defaultValue : values[0];
    }

    private static FactoryException invalid(String message) {
        return new FactoryException(FactoryException.Code.INVALID_INPUT, message);
    }

    private static ResponseEntity<byte[]> getRequired() throws IOException {
        return refusal(405, "INVALID_INPUT", "GET is required");
    }

    private static ResponseEntity<byte[]> refusal(int status, String code, String message)
            throws IOException {
        return response(status, HttpPayload.encode(new HttpPayload.Response(null, code, message)));
    }

    private static ResponseEntity<byte[]> response(int status, byte[] body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("application", "json", StandardCharsets.UTF_8));
        headers.setCacheControl("no-store");
        headers.setContentLength(body.length);
        if (status == 405) {
            headers.set(HttpHeaders.ALLOW, "GET");
        }
        if (status == 401) {
            headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        return ResponseEntity.status(status).headers(headers).body(body);
    }
}
