package factoryos.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import factoryos.domain.FactoryException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 从真实命令推演书站的有限场景，浏览器只查表。表中每种局面保留一条可重放的路径。 */
final class ReservationLabTest {
    private static final List<String> SEED = List.of(
            "material add WOOD RAW", "material add SHELF PRODUCT",
            "purchase create P WOOD 10", "purchase receive P", "stock safety WOOD 2",
            "production create A SHELF WOOD 3 2 controlled", "production approve A",
            "production create B SHELF WOOD 4 1 controlled", "production approve B");
    private static final List<String> ACTIONS = List.of(
            "production reserve A", "production release A", "production issue A", "production cancel A",
            "production reserve B", "production release B", "production issue B", "production cancel B",
            "stock safety WOOD 0", "stock safety WOOD 2", "stock safety WOOD 5");

    private record Snapshot(String a, String b, int onHand, int safety, int reserved, int free) {}
    private record Row(Snapshot stock, Map<String, Object> next) {}

    @Test
    void everyPublishedMoveMatchesExecutionAndJournalReplay() throws IOException {
        var states = new ArrayList<Snapshot>();
        var paths = new ArrayList<List<String>>();
        var rows = new ArrayList<Row>();
        states.add(snapshot(FactoryReplay.restore(SEED)));
        paths.add(SEED);
        for (int i = 0; i < states.size(); i++) {
            Map<String, Object> next = new LinkedHashMap<>();
            for (String action : ACTIONS) {
                Commands live = FactoryReplay.restore(paths.get(i));
                try {
                    CommandOutcome outcome = live.executeWithOutcome(action);
                    assertTrue(outcome.productionCompleted().isEmpty());
                    Snapshot after = snapshot(live);
                    var journal = new ArrayList<>(paths.get(i));
                    journal.add(action);
                    assertEquals(after, snapshot(FactoryReplay.restore(journal)), action);
                    if (!states.contains(after)) {
                        states.add(after);
                        paths.add(journal);
                    }
                    next.put(action, states.indexOf(after));
                } catch (FactoryException refusal) {
                    assertEquals(states.get(i), snapshot(live), action);
                    assertTrue(refusal.code() == FactoryException.Code.STATE_CONFLICT
                            || refusal.code() == FactoryException.Code.INSUFFICIENT_STOCK);
                    next.put(action, refusal.code().name());
                }
            }
            rows.add(new Row(states.get(i), next));
        }
        // 每张任务有已批准、已预留、已领料、已取消四种状态。下限有三个档位。
        assertEquals(4 * 4 * 3, rows.size());
        ObjectMapper json = new ObjectMapper();
        var file = new StringBuilder("{\n  \"seed\": ").append(json.writeValueAsString(SEED))
                .append(",\n  \"states\": [\n");
        for (int i = 0; i < rows.size(); i++) {
            if (i > 0) {
                file.append(",\n");
            }
            file.append("    ").append(json.writeValueAsString(rows.get(i)));
        }
        Path generated = Files.writeString(Path.of("target/reservation-lab.json"), file.append("\n  ]\n}\n"));
        assertEquals(-1L, Files.mismatch(generated, Path.of("fixtures/reservation-lab.json")),
                "review target/reservation-lab.json before refreshing the book fixture");
    }

    private static Snapshot snapshot(Commands commands) {
        String a = status(commands, "A");
        String b = status(commands, "B");
        String[] fields = commands.execute("stock detail WOOD").split(" ");
        int safety = Integer.parseInt(fields[5]);
        // 独立按两张任务单核算，不能把页面与错误的实现一起更新就当作通过。
        int onHand = 10 - ("ISSUED".equals(a) ? 6 : 0) - ("ISSUED".equals(b) ? 4 : 0);
        int held = ("RESERVED".equals(a) ? 6 : 0) + ("RESERVED".equals(b) ? 4 : 0);
        int free = Math.max(0, onHand - held - safety);
        assertEquals("STOCK WOOD ON_HAND " + onHand + " SAFETY " + safety
                + " RESERVED " + held + " FREE " + free, String.join(" ", fields));
        return new Snapshot(a, b, onHand, safety, held, free);
    }

    private static String status(Commands commands, String id) {
        String shown = commands.execute("production show " + id);
        return shown.substring(shown.lastIndexOf(' ') + 1);
    }
}
