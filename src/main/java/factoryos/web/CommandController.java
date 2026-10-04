package factoryos.web;

import factoryos.application.port.CommandExecutor;
import factoryos.domain.FactoryException;
import factoryos.governance.AccessException;
import factoryos.governance.Actor;
import factoryos.governance.TokenAuthenticator;
import factoryos.http.HttpPayload;
import factoryos.application.port.StoreException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Objects;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/** Controller接收有界字节；JSON、HTTP拒绝与业务执行复用Servlet已经验证的边界。 */
@RestController
public final class CommandController {
    private final CommandExecutor application;
    private final Optional<TokenAuthenticator> authentication;

    public CommandController(CommandExecutor application) {
        this(application, Optional.empty());
    }

    @Autowired
    public CommandController(CommandExecutor application, Optional<TokenAuthenticator> authentication) {
        this.application = Objects.requireNonNull(application, "application");
        this.authentication = Objects.requireNonNull(authentication, "authentication");
    }

    // region controller-command
    /** 不使用宽松对象绑定或consumes过滤，保留E04严格JSON与400拒绝契约。 */
    @RequestMapping(path = "/commands")
    public ResponseEntity<byte[]> command(HttpServletRequest request) throws IOException {
        HttpPayload.Outcome outcome;
        try {
            Actor actor = authentication.isEmpty() ? null : authentication.orElseThrow()
                    .authenticate(Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION)));
            if (!request.getMethod().equals("POST")) {
                return postRequired();
            }
            byte[] body = request.getInputStream().readNBytes(HttpPayload.MAX_BODY_BYTES + 1);
            String command = HttpPayload.command(body, request.getContentType());
            String key = HttpPayload.requestKey(
                    Collections.list(request.getHeaders("Idempotency-Key")));
            if (actor == null) {
                outcome = HttpPayload.execute(application, command, key);
            } else {
                // 授权、幂等归属和审计同属应用事务，Controller不复制业务政策。
                outcome = new HttpPayload.Outcome(200,
                        new HttpPayload.Response(application.execute(actor, key, command), null, null));
            }
        } catch (AccessException refused) {
            outcome = new HttpPayload.Outcome(refused.status(),
                    new HttpPayload.Response(null, refused.code(), refused.getMessage()));
        } catch (FactoryException invalidRequest) {
            outcome = HttpPayload.refusal(invalidRequest);
        } catch (StoreException unavailable) {
            outcome = new HttpPayload.Outcome(503,
                    new HttpPayload.Response(null, "STORAGE", "command storage is unavailable"));
        }
        return response(outcome);
    }
    // endregion controller-command

    /** Spring对无method限制的映射自动处理OPTIONS；显式路由才能保留原405契约。 */
    @RequestMapping(path = "/commands", method = RequestMethod.OPTIONS)
    public ResponseEntity<byte[]> options(HttpServletRequest request) throws IOException {
        return command(request);
    }

    private static ResponseEntity<byte[]> postRequired() throws IOException {
        return response(new HttpPayload.Outcome(405,
                new HttpPayload.Response(null, "INVALID_INPUT", "POST is required")));
    }

    private static ResponseEntity<byte[]> response(HttpPayload.Outcome outcome) throws IOException {
        byte[] body = HttpPayload.encode(outcome.body());
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("application", "json", StandardCharsets.UTF_8));
        headers.setCacheControl("no-store");
        headers.setContentLength(body.length);
        if (outcome.status() == 405) {
            headers.set(HttpHeaders.ALLOW, "POST");
        }
        if (outcome.status() == 401) {
            headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        return ResponseEntity.status(outcome.status()).headers(headers).body(body);
    }
}
