package factoryos.persistence;

/** E03只允许本机教学库。缺失配置立即失败，不内置口令。 */
public record DatabaseSettings(String url, String user, String password) {
    public DatabaseSettings {
        if (url == null || !url.matches("jdbc:mysql://(?:127\\.0\\.0\\.1|localhost):[0-9]{1,5}/[a-z][a-z0-9_]{0,63}(?:\\?[^\\r\\n]*)?")
                || user == null || user.isBlank() || password == null || password.isBlank()) {
            throw new StoreException("configure a loopback JDBC URL, user and nonempty password");
        }
    }

    public static DatabaseSettings fromEnvironment() {
        return new DatabaseSettings(System.getenv("FACTORYOS_JDBC_URL"),
                System.getenv("FACTORYOS_JDBC_USER"), System.getenv("FACTORYOS_JDBC_PASSWORD"));
    }

    @Override
    public String toString() {
        return "DatabaseSettings[credentials redacted]";
    }
}
