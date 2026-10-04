package factoryos.persistence;

import factoryos.application.port.StoreException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 只允许明确的本机教学连接；有限超时对Flyway与所有JDBC入口同时生效。 */
public record DatabaseSettings(String url, String user, String password) {
    private static final Pattern LOCAL_URL = Pattern.compile(
            "jdbc:mysql://(127\\.0\\.0\\.1|localhost):([0-9]{1,5})/"
                    + "([a-z][a-z0-9_]{0,63})(?:\\?([^\\r\\n#]*))?");
    private static final Set<String> PARAMETERS = Set.of(
            "sslMode", "allowPublicKeyRetrieval", "connectionTimeZone",
            "connectTimeout", "socketTimeout");

    public DatabaseSettings {
        if (url == null || user == null || user.isBlank() || password == null || password.isBlank()) {
            throw new StoreException("configure a loopback JDBC URL, user and nonempty password");
        }
        url = normalizedUrl(url);
    }

    public static DatabaseSettings fromEnvironment() {
        return new DatabaseSettings(System.getenv("FACTORYOS_JDBC_URL"),
                System.getenv("FACTORYOS_JDBC_USER"), System.getenv("FACTORYOS_JDBC_PASSWORD"));
    }

    @Override
    public String toString() {
        return "DatabaseSettings[credentials redacted]";
    }

    private static String normalizedUrl(String url) {
        Matcher address = LOCAL_URL.matcher(url);
        if (!address.matches()) {
            throw new StoreException("JDBC URL must identify one loopback database");
        }
        int port = Integer.parseInt(address.group(2));
        if (port < 1 || port > 65535) {
            throw new StoreException("database port must be 1..65535");
        }
        Map<String, String> parameters = new LinkedHashMap<>();
        String query = address.group(4);
        if (query != null) {
            for (String item : query.split("&", -1)) {
                String[] entry = item.split("=", -1);
                if (entry.length != 2 || !PARAMETERS.contains(entry[0])
                        || !entry[1].matches("[A-Za-z0-9_./:+%-]{1,128}")
                        || parameters.putIfAbsent(entry[0], entry[1]) != null) {
                    throw new StoreException("JDBC parameters must be known, explicit and unique");
                }
            }
        }
        parameters.putIfAbsent("connectTimeout", "2000");
        parameters.putIfAbsent("socketTimeout", "8000");
        requireFiniteTimeout(parameters.get("connectTimeout"), 30000);
        requireFiniteTimeout(parameters.get("socketTimeout"), 60000);
        String sslMode = parameters.get("sslMode");
        if (sslMode != null && !Set.of("DISABLED", "PREFERRED", "REQUIRED",
                "VERIFY_CA", "VERIFY_IDENTITY").contains(sslMode)) {
            throw new StoreException("unknown JDBC sslMode");
        }
        String keyRetrieval = parameters.get("allowPublicKeyRetrieval");
        if (keyRetrieval != null && !keyRetrieval.equals("true") && !keyRetrieval.equals("false")) {
            throw new StoreException("allowPublicKeyRetrieval must be true or false");
        }
        String options = String.join("&", parameters.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue()).toList());
        return "jdbc:mysql://" + address.group(1) + ":" + port + "/" + address.group(3) + "?" + options;
    }

    private static void requireFiniteTimeout(String value, int maximumMillis) {
        if (!value.matches("[1-9][0-9]{0,4}") || Integer.parseInt(value) > maximumMillis) {
            throw new StoreException("JDBC timeouts must be positive and within the teaching limit");
        }
    }
}
