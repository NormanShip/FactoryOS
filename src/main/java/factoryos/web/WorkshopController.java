package factoryos.web;

import factoryos.application.WorkshopService;
import factoryos.application.WorkshopSnapshot;
import factoryos.application.port.StoreException;
import factoryos.governance.AccessException;
import factoryos.governance.Actor;
import factoryos.governance.Role;
import factoryos.governance.TokenAuthenticator;
import factoryos.http.HttpPayload;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.Optional;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 所有已认证角色都可查看工厂。权限由服务端判定，前端只据此安排操作入口。 */
@RestController
public final class WorkshopController {
    public record State(String mode, Role role, boolean sample, WorkshopSnapshot snapshot) {}

    private final WorkshopService service;
    private final Optional<TokenAuthenticator> authentication;
    private final String mode;
    private final boolean sample;

    public WorkshopController(WorkshopService service, Optional<TokenAuthenticator> authentication,
            Environment environment) {
        this.service = service;
        this.authentication = authentication;
        mode = environment.getProperty("factoryos.store", "memory");
        sample = environment.getProperty("factoryos.sample", Boolean.class, false);
    }

    @GetMapping(path = "/workbench", produces = "application/json")
    public ResponseEntity<?> read(HttpServletRequest request) {
        var headers = new HttpHeaders();
        headers.setCacheControl("no-store");
        try {
            Actor actor = authentication.map(auth -> auth.authenticate(
                    Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION)))).orElseGet(Actor::localTeaching);
            return ResponseEntity.ok().headers(headers).body(new State(mode, actor.role(), sample, service.snapshot()));
        } catch (AccessException refusal) {
            headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            return ResponseEntity.status(refusal.status()).headers(headers)
                    .body(new HttpPayload.Response(null, refusal.code(), refusal.getMessage()));
        } catch (StoreException unavailable) {
            return ResponseEntity.status(503).headers(headers)
                    .body(new HttpPayload.Response(null, "STORAGE", "workshop snapshot is unavailable"));
        }
    }
}
