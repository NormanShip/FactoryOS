package factoryos.http;

import factoryos.application.port.CommandExecutor;
import factoryos.domain.FactoryException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Objects;

/** 把一次HTTP请求送到已经存在的应用入口，不保存采购、生产或库存规则。 */
public final class CommandServlet extends HttpServlet {
    private static final long serialVersionUID = 1L;
    // 容器在装配时注入应用；不支持序列化Servlet实例来迁移库存或连接。
    private final transient CommandExecutor application;

    public CommandServlet(CommandExecutor application) {
        this.application = Objects.requireNonNull(application, "application");
    }

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        if (!request.getMethod().equals("POST")) {
            response.setHeader("Allow", "POST");
            write(response, new HttpPayload.Outcome(405,
                    new HttpPayload.Response(null, "INVALID_INPUT", "POST is required")));
            return;
        }
        doPost(request, response);
    }

    // region servlet-command
    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        HttpPayload.Outcome outcome;
        try {
            byte[] body = request.getInputStream().readNBytes(HttpPayload.MAX_BODY_BYTES + 1);
            String command = HttpPayload.command(body, request.getContentType());
            outcome = HttpPayload.execute(application, command,
                    HttpPayload.requestKey(java.util.Collections.list(request.getHeaders("Idempotency-Key"))));
        } catch (FactoryException invalidRequest) {
            outcome = HttpPayload.refusal(invalidRequest);
        }
        write(response, outcome);
    }

    // endregion servlet-command

    private static void write(HttpServletResponse response, HttpPayload.Outcome outcome)
            throws IOException {
        byte[] body = HttpPayload.encode(outcome.body());
        response.setStatus(outcome.status());
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Cache-Control", "no-store");
        response.setContentLength(body.length);
        response.getOutputStream().write(body);
    }
}
