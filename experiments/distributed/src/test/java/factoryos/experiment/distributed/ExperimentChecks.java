package factoryos.experiment.distributed;

import java.util.Objects;

/** 每次断言实际执行才计数；失败立即停止，不打印预填的测试数量。 */
final class ExperimentChecks {
    private int count;

    void require(String name, boolean condition) {
        count++;
        System.out.println("CHECK " + name + " " + (condition ? "PASS" : "FAIL"));
        if (!condition) {
            throw new AssertionError(name);
        }
    }

    void equal(String name, Object expected, Object actual) {
        boolean equal = Objects.equals(expected, actual);
        require(equal ? name : name + ": expected=" + expected + ", actual=" + actual, equal);
    }

    int count() {
        return count;
    }
}
