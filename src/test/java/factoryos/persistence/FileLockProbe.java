package factoryos.persistence;

import factoryos.application.port.CommandStore;
import factoryos.application.port.StoreException;
import java.nio.file.Path;

/** 独立JVM锁探针；只在临时测试目录执行，不访问默认工厂数据。 */
public final class FileLockProbe {
    private FileLockProbe() {
    }

    public static void main(String[] arguments) {
        if (arguments.length != 1) {
            throw new IllegalArgumentException("expected temporary state-file path");
        }
        try (CommandStore store = new FileCommandStore(Path.of(arguments[0]))) {
            store.load();
            System.out.println("OPEN");
        } catch (StoreException locked) {
            System.out.println("LOCKED");
        }
    }
}
