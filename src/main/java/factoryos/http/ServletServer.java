package factoryos.http;

import factoryos.application.FactoryApplication;
import factoryos.application.port.CommandExecutor;
import factoryos.persistence.MemoryCommandStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Objects;
import org.apache.catalina.Context;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.connector.Connector;
import org.apache.catalina.startup.Tomcat;

/** 手工装配的Servlet入口；只绑定回环，应用及存储仍由调用者持有。 */
public final class ServletServer implements AutoCloseable {
    private final Tomcat tomcat = new Tomcat();
    private final Path workDirectory;
    private boolean closed;

    // region servlet-start
    /** 构造完成即可请求；0仅用于测试时由系统分配空闲端口。 */
    public ServletServer(CommandExecutor application, int port)
            throws IOException, LifecycleException {
        Objects.requireNonNull(application, "application");
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("port must be 0..65535");
        }
        workDirectory = Files.createTempDirectory("factoryos-servlet-");
        try {
            tomcat.setBaseDir(workDirectory.toString());
            tomcat.setPort(port);
            Connector connector = tomcat.getConnector();
            connector.setProperty("address", "127.0.0.1");
            connector.setProperty("connectionTimeout", "5000");
            connector.setProperty("maxThreads", "16");
            connector.setProperty("acceptCount", "32");
            connector.setProperty("maxSwallowSize", "2048");
            connector.setURIEncoding("UTF-8");
            Path documentRoot = Files.createDirectory(workDirectory.resolve("root"));
            Context context = tomcat.addContext("", documentRoot.toString());
            context.setParentClassLoader(ServletServer.class.getClassLoader());
            context.setIgnoreAnnotations(true);
            Tomcat.addServlet(context, "commands", new CommandServlet(application));
            context.addServletMappingDecoded("/commands", "commands");
            tomcat.start();
        } catch (IOException | LifecycleException | RuntimeException failure) {
            try {
                close();
            } catch (IOException | LifecycleException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }
    // endregion servlet-start

    public int port() {
        return tomcat.getConnector().getLocalPort();
    }

    public void await() {
        tomcat.getServer().await();
    }

    @Override
    public void close() throws IOException, LifecycleException {
        if (closed) {
            return;
        }
        closed = true;
        LifecycleException lifecycleFailure = null;
        try {
            tomcat.stop();
        } catch (LifecycleException failure) {
            lifecycleFailure = failure;
        }
        try {
            tomcat.destroy();
        } catch (LifecycleException failure) {
            if (lifecycleFailure == null) {
                lifecycleFailure = failure;
            } else {
                lifecycleFailure.addSuppressed(failure);
            }
        }
        try (var paths = Files.walk(workDirectory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        } catch (IOException failure) {
            if (lifecycleFailure == null) {
                throw failure;
            }
            lifecycleFailure.addSuppressed(failure);
        }
        if (lifecycleFailure != null) {
            throw lifecycleFailure;
        }
    }

    public static void main(String[] args) throws IOException, LifecycleException {
        int port = portArgument(args);
        try (FactoryApplication application = new FactoryApplication(new MemoryCommandStore());
                ServletServer server = new ServletServer(application, port)) {
            System.out.println("FactoryOS Servlet listening on http://127.0.0.1:" + server.port());
            server.await();
        }
    }

    static int portArgument(String[] args) {
        Objects.requireNonNull(args, "args");
        if (args.length == 0) {
            return 8080;
        }
        if (args.length != 1 || args[0] == null || !args[0].matches("[0-9]{1,5}")) {
            throw new IllegalArgumentException("expected one port argument in 1..65535");
        }
        int port = Integer.parseInt(args[0]);
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("port must be 1..65535");
        }
        return port;
    }
}
