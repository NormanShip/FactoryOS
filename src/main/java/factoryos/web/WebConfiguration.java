package factoryos.web;

import factoryos.application.FactoryApplication;
import factoryos.application.WorkshopService;
import factoryos.application.port.CommandExecutor;
import factoryos.governance.TokenAuthenticator;
import factoryos.application.port.CommandStore;
import factoryos.persistence.DatabaseSettings;
import factoryos.persistence.FileCommandStore;
import factoryos.persistence.JdbcCommandStore;
import factoryos.persistence.JdbcHistoryQuery;
import factoryos.persistence.JdbcRequestService;
import factoryos.persistence.MemoryCommandStore;
import factoryos.persistence.SchemaBootstrap;
import java.nio.file.Path;
import java.util.Optional;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

/** 只在装配边界选择具体存储，不让领域对象查找Spring Context。 */
@Configuration(proxyBeanMethods = false)
public class WebConfiguration {
    // region bean-assembly
    /** 应用拥有存储；Context只关闭应用一次，避免两个Bean重复释放同一锁。 */
    @Bean(destroyMethod = "close")
    public WorkshopService factoryApplication(Environment environment,
            Optional<TokenAuthenticator> authentication) {
        String mode = environment.getProperty("factoryos.store", "memory");
        String file = environment.getProperty("factoryos.file");
        boolean sample = environment.getProperty("factoryos.sample", Boolean.class, false);
        if (sample && !mode.equals("memory")) {
            throw new IllegalArgumentException("factoryos.sample requires factoryos.store=memory");
        }
        if (!mode.equals("file") && file != null) {
            throw new IllegalArgumentException("factoryos.file requires factoryos.store=file");
        }
        if (mode.equals("reliable-mysql")) {
            return new JdbcRequestService(databaseSettings(environment));
        }
        if (mode.equals("governed-mysql")) {
            // Bean依赖先检查私有认证配置，再用已迁移schema运行；不存在认证降级。
            authentication.orElseThrow(
                    () -> new IllegalStateException("governed authentication is required"));
            return JdbcRequestService.governed(databaseSettings(environment));
        }
        CommandStore store = switch (mode) {
            case "memory" -> new MemoryCommandStore();
            case "file" -> {
                if (file == null || file.isBlank()) {
                    throw new IllegalArgumentException("file store requires factoryos.file=PATH");
                }
                yield new FileCommandStore(Path.of(file));
            }
            case "mysql" -> new JdbcCommandStore(databaseSettings(environment));
            default -> throw new IllegalArgumentException(
                    "factoryos.store must be memory, file, mysql, reliable-mysql or governed-mysql");
        };
        var app = new FactoryApplication(store);
        if (sample) {
            try (var input = WebConfiguration.class.getResourceAsStream("/workshop.txt")) {
                new String(java.util.Objects.requireNonNull(input).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
                        .lines().filter(line -> !line.isBlank() && !line.startsWith("#")).forEach(app::execute);
            } catch (java.io.IOException failure) {
                throw new IllegalStateException("cannot read workshop example", failure);
            }
        }
        return app;
    }
    // endregion bean-assembly

    /** URL可选明确教学库；凭据仍只从进程环境读取，不放进命令参数或教材。 */
    private static DatabaseSettings databaseSettings(Environment environment) {
        return new DatabaseSettings(environment.getProperty("factoryos.jdbc-url",
                System.getenv("FACTORYOS_JDBC_URL")), System.getenv("FACTORYOS_JDBC_USER"),
                System.getenv("FACTORYOS_JDBC_PASSWORD"));
    }

    /** 参数依赖使命令入口先完成迁移；只有真实MySQL模式提供历史，Context关闭查询入口。 */
    @Bean(destroyMethod = "close")
    @Conditional(MySqlHistoryCondition.class)
    public JdbcHistoryQuery historyQuery(CommandExecutor commandExecutor, Environment environment) {
        java.util.Objects.requireNonNull(commandExecutor, "commandExecutor");
        if (environment.getProperty("factoryos.store", "memory").equals("governed-mysql")) {
            return new JdbcHistoryQuery(databaseSettings(environment), SchemaBootstrap.Mode.REQUIRE_CURRENT);
        }
        return new JdbcHistoryQuery(databaseSettings(environment));
    }

    /** token只从进程环境取；命令参数、配置默认值和响应均不携带凭据。 */
    @Bean
    @Conditional(GovernedCondition.class)
    public TokenAuthenticator tokenAuthenticator() {
        return new TokenAuthenticator(System.getenv("FACTORYOS_VIEWER_TOKEN"),
                System.getenv("FACTORYOS_OPERATOR_TOKEN"), System.getenv("FACTORYOS_MANAGER_TOKEN"));
    }

    /** 显式数据库模式共用查询，不让memory/file装配假的空历史。 */
    private static final class MySqlHistoryCondition implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            String mode = context.getEnvironment().getProperty("factoryos.store", "memory");
            return mode.equals("mysql") || mode.equals("reliable-mysql") || mode.equals("governed-mysql");
        }
    }

    private static final class GovernedCondition implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return context.getEnvironment().getProperty("factoryos.store", "memory")
                    .equals("governed-mysql");
        }
    }

    @Bean
    public WebServerFactoryCustomizer<TomcatServletWebServerFactory> localTomcat() {
        return new LocalTomcatCustomizer();
    }

    /** 在Boot属性定制之后执行；外部server.address等配置不能扩大教学入口边界。 */
    private static final class LocalTomcatCustomizer
            implements WebServerFactoryCustomizer<TomcatServletWebServerFactory>, Ordered {
        @Override
        public int getOrder() {
            return Ordered.LOWEST_PRECEDENCE;
        }

        @Override
        public void customize(TomcatServletWebServerFactory factory) {
            if (factory.getPort() < 0 || factory.getPort() > 65535) {
                throw new IllegalArgumentException("server.port must be 0..65535");
            }
            factory.addConnectorCustomizers(connector -> {
                connector.setProperty("address", "127.0.0.1");
                connector.setProperty("connectionTimeout", "5000");
                connector.setProperty("maxThreads", "16");
                connector.setProperty("acceptCount", "32");
                connector.setProperty("maxSwallowSize", "2048");
                connector.setURIEncoding("UTF-8");
            });
        }
    }
}
