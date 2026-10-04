package factoryos.web;

import java.util.Map;
import java.util.Objects;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

/** Boot只装配Web入口；JDBC与Flyway仍由既有存储边界显式拥有。 */
@SpringBootApplication(proxyBeanMethods = false,
        exclude = {DataSourceAutoConfiguration.class, FlywayAutoConfiguration.class})
public class FactoryWeb {
    public static void main(String[] args) {
        ConfigurableApplicationContext context = start(args);
        int requestedPort = context.getEnvironment().getProperty("server.port", Integer.class, 8080);
        if (requestedPort == 0) {
            context.close();
            throw new IllegalArgumentException("main requires server.port in 1..65535");
        }
        int port = ((ServletWebServerApplicationContext) context).getWebServer().getPort();
        System.out.println("FactoryOS Boot listening on http://127.0.0.1:" + port);
    }

    /** 同一装配允许port=0分配测试端口；调用者关闭Context，主入口使用Boot关闭钩子。 */
    public static ConfigurableApplicationContext start(String... args) {
        Objects.requireNonNull(args, "args");
        SpringApplication application = new SpringApplication(FactoryWeb.class);
        // 此属性是既有HTTP方法契约，不能被用户配置成Spring自动OPTIONS响应。
        application.addInitializers(context -> context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("factoryos-http-contract",
                        Map.of("spring.mvc.dispatch-options-request", true))));
        return application.run(args);
    }
}
