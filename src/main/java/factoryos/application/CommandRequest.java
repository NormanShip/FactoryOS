package factoryos.application;

import factoryos.domain.FactoryException;
import java.nio.charset.StandardCharsets;

/** 一个幂等key只绑定一个精确命令；仅去除行首尾空白，不猜测语义等价。 */
public record CommandRequest(String requestKey, String command) {
    public CommandRequest {
        if (requestKey == null || !requestKey.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,63}")) {
            throw invalid("request key must contain 1..64 ASCII identifier characters");
        }
        if (command == null || command.isBlank() || command.length() > 512
                || command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0
                || !StandardCharsets.UTF_8.newEncoder().canEncode(command)) {
            throw invalid("command must be one valid Unicode line of 1..512 characters");
        }
        command = command.strip();
    }

    private static FactoryException invalid(String message) {
        return new FactoryException(FactoryException.Code.INVALID_INPUT, message);
    }
}
