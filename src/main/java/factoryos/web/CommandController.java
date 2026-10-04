package factoryos.web;

import factoryos.CommandExecutor;
import factoryos.FactoryException;
import factoryos.http.HttpPayload;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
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

    public CommandController(CommandExecutor application) {
        this.application = Objects.requireNonNull(application, "application");
    }

    // region controller-command
    /** 不使用宽松对象绑定或consumes过滤，保留E04严格JSON与400拒绝契约。 */
    @RequestMapping(path = "/commands")
    public ResponseEntity<byte[]> command(HttpServletRequest request) throws IOException {
        if (!request.getMethod().equals("POST")) {
            return postRequired();
        }
        HttpPayload.Outcome outcome;
        try {
            byte[] body = request.getInputStream().readNBytes(HttpPayload.MAX_BODY_BYTES + 1);
            String command = HttpPayload.command(body, request.getContentType());
            outcome = HttpPayload.execute(application, command,
                    HttpPayload.requestKey(java.util.Collections.list(request.getHeaders("Idempotency-Key"))));
        } catch (FactoryException invalidRequest) {
            outcome = HttpPayload.refusal(invalidRequest);
        }
        return response(outcome);
    }
    // endregion controller-command

    /** Spring对无method限制的映射自动处理OPTIONS；显式路由才能保留原405契约。 */
    @RequestMapping(path = "/commands", method = RequestMethod.OPTIONS)
    public ResponseEntity<byte[]> options() throws IOException {
        return postRequired();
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
        return ResponseEntity.status(outcome.status()).headers(headers).body(body);
    }
}
