package factoryos;

import factoryos.application.CommandOutcome;
import factoryos.application.Commands;
import factoryos.application.FactoryApplication;
import factoryos.application.port.CommandExecutor;
import factoryos.domain.FactoryException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.function.Function;
import factoryos.persistence.DatabaseSettings;
import factoryos.persistence.FileCommandStore;
import factoryos.persistence.JdbcCommandStore;
import factoryos.persistence.JdbcRequestService;
import factoryos.application.port.StoreException;
import factoryos.events.DispatchResult;
import factoryos.persistence.events.OutboxDispatcher;

/** 默认命令行工厂在内存运行；可选文件或MySQL保存入口仍限单写者。 */
public final class FactoryOS {
    private final Commands commands = new Commands();

    public static void main(String[] args) throws IOException {
        PrintWriter output = new PrintWriter(
                new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true);
        int exitCode;
        Reader input = new InputStreamReader(System.in, StandardCharsets.UTF_8);
        try {
            if (args.length == 0) {
                exitCode = new FactoryOS().run(input, output);
            } else if (args.length == 2 && args[0].equals("--file")) {
                try (FactoryApplication application = new FactoryApplication(new FileCommandStore(Path.of(args[1])))) {
                    exitCode = runCommands(input, output, application::execute);
                }
            } else if (args.length == 1 && args[0].equals("--mysql")) {
                try (FactoryApplication application = new FactoryApplication(new JdbcCommandStore(DatabaseSettings.fromEnvironment()))) {
                    exitCode = runCommands(input, output, application::execute);
                }
            } else if (args.length == 1 && args[0].equals("--requests-mysql")) {
                try (CommandExecutor requests = new JdbcRequestService(DatabaseSettings.fromEnvironment())) {
                    exitCode = runCommands(input, output, command -> executeRequestLine(requests, command));
                }
            } else if (args.length == 2 && args[0].equals("--dispatch-outbox")) {
                int maxBatch;
                try {
                    maxBatch = Integer.parseInt(args[1]);
                } catch (NumberFormatException invalidBatch) {
                    throw invalidInput("outbox batch must be an integer in 1..100");
                }
                if (maxBatch < 1 || maxBatch > 100) {
                    throw invalidInput("outbox batch must be an integer in 1..100");
                }
                DispatchResult dispatched = new OutboxDispatcher(DatabaseSettings.fromEnvironment())
                        .dispatchBatch(maxBatch);
                output.println("DISPATCH loaded=" + dispatched.loaded() + " recorded=" + dispatched.recorded()
                        + " duplicates=" + dispatched.duplicates() + " acknowledged=" + dispatched.acknowledged());
                exitCode = 0;
            } else {
                output.println("ERROR INVALID_INPUT expected no arguments, --file PATH, --mysql, "
                        + "--requests-mysql or --dispatch-outbox MAX_BATCH");
                exitCode = 1;
            }
        } catch (FactoryException failure) {
            output.println("ERROR " + failure.code() + " " + failure.getMessage());
            exitCode = 1;
        } catch (StoreException failure) {
            output.println("ERROR STORAGE " + failure.getMessage());
            exitCode = 1;
        }
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    /** 显式可靠模式中request KEY COMMAND保留同key；普通命令每次是新请求。 */
    public static String executeRequestLine(CommandExecutor requests, String line) {
        java.util.Objects.requireNonNull(requests, "requests");
        if (line == null || line.isBlank() || line.length() > 600
                || line.indexOf('\n') >= 0 || line.indexOf('\r') >= 0) {
            throw invalidInput("request line must be one nonblank line of at most 600 characters");
        }
        String[] request = line.strip().split("\\s+", 3);
        if (request[0].equals("request")) {
            if (request.length != 3) {
                throw invalidInput("expected: request KEY COMMAND");
            }
            return requests.execute(request[1], request[2]);
        }
        return requests.execute(line);
    }

    // region command-loop
    /** 逐行执行；拒绝后继续以便查询状态，任何拒绝令最终退出码为1。流归调用者所有。 */
    public int run(Reader input, PrintWriter output) throws IOException {
        return runCommands(input, output, this::execute);
    }

    /** 入口格式化拒绝；无法确认落盘时返回存储失败。 */
    public static int runCommands(Reader input, PrintWriter output, Function<String, String> execute) throws IOException {
        BufferedReader lines = new BufferedReader(input);
        int exitCode = 0;
        String line;
        while ((line = lines.readLine()) != null) {
            if (line.isBlank() || line.stripLeading().startsWith("#")) {
                continue;
            }
            try {
                output.println(execute.apply(line));
            } catch (FactoryException rejection) {
                output.println("ERROR " + rejection.code() + " " + rejection.getMessage());
                exitCode = 1;
            } catch (StoreException failure) {
                output.println("ERROR STORAGE " + failure.getMessage());
                exitCode = 1;
            }
        }
        output.flush();
        return exitCode;
    }
    // endregion command-loop

    // region command-outcome
    /** 已发布的CLI兼容入口；业务解析只由Commands拥有。 */
    public String execute(String command) {
        return commands.execute(command);
    }

    public CommandOutcome executeWithOutcome(String command) {
        return commands.executeWithOutcome(command);
    }
    // endregion command-outcome

    private static FactoryException invalidInput(String message) {
        return new FactoryException(FactoryException.Code.INVALID_INPUT, message);
    }
}
