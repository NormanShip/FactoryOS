import java.lang.reflect.Constructor;
import java.util.Arrays;

/** 只执行保存的E11制品；缺少新的收件契约是新实验需求的反例。 */
public final class BaselineNetworkProbe {
    public static void main(String[] arguments) throws Exception {
        if (arguments.length != 0) {
            throw new IllegalArgumentException("no arguments expected");
        }
        Class<?> dispatcher = Class.forName("factoryos.persistence.events.OutboxDispatcher");
        for (Constructor<?> constructor : dispatcher.getConstructors()) {
            System.out.println("ACTUAL old dispatcher constructor " + Arrays.toString(constructor.getParameterTypes()));
        }
        Class<?> existing = dispatcher.getDeclaredField("consumer").getType();
        System.out.println("ACTUAL old consumer field type " + existing.getName());
        try {
            Class.forName("factoryos.events.CompletionSink");
            throw new IllegalStateException("baseline artifact unexpectedly contains the new delivery contract");
        } catch (ClassNotFoundException missingNewContract) {
            System.out.println("FAIL new experiment requirement: accepted E11 artifact only wires a concrete local consumer");
            System.exit(1);
        }
    }
}
