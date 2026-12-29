package factoryos.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import factoryos.domain.FactoryException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 网页只读这份预期表。逐步核对真实命令、拒绝和只包含成功变更的日志重放。 */
final class TransferLabTest {
    private record Step(String command, String result, int main, int held, int free, int east) {}
    private record Trial(int pieces, boolean reserveFirst, List<Step> steps) {}
    private record Lab(List<String> seed, List<Trial> trials) {}

    @Test
    void bothOrdersOfEveryChoiceMatchLiveCommandsAndRecovery() throws IOException {
        Lab lab = new ObjectMapper().readValue(Path.of("fixtures/transfer-lab.json").toFile(), Lab.class);
        assertEquals(20, lab.trials().size());
        for (int i = 0; i < lab.trials().size(); i++) {
            Trial trial = lab.trials().get(i);
            assertEquals(i / 2 + 1, trial.pieces());
            assertEquals(i % 2 == 0, trial.reserveFirst());
            String move = "transfer post M WOOD MAIN EAST " + trial.pieces();
            String hold = "production reserve A";
            assertEquals(trial.reserveFirst() ? List.of(hold, move) : List.of(move, hold),
                    trial.steps().stream().map(Step::command).toList());
            var journal = new ArrayList<>(lab.seed());
            Commands live = FactoryReplay.restore(journal);
            for (Step step : trial.steps()) {
                if (step.result().equals("INSUFFICIENT_STOCK")) {
                    var error = assertThrows(FactoryException.class, () -> live.execute(step.command()));
                    assertEquals(FactoryException.Code.INSUFFICIENT_STOCK, error.code());
                } else {
                    var outcome = live.executeWithOutcome(step.command());
                    assertEquals(step.result(), outcome.result());
                    assertEquals(CommandOutcome.Effect.MUTATION, outcome.effect());
                    assertTrue(outcome.productionCompleted().isEmpty());
                    journal.add(step.command());
                }
                checkBalances(live, step);
                checkBalances(FactoryReplay.restore(journal), step);
            }
        }
    }

    private static void checkBalances(Commands commands, Step step) {
        assertEquals("STOCK WOOD ON_HAND " + step.main() + " SAFETY 2 RESERVED " + step.held()
                + " FREE " + step.free(), commands.execute("stock detail WOOD"));
        assertEquals("STOCK WOOD " + step.east() + " AT EAST", commands.execute("stock WOOD at EAST"));
        assertEquals("STOCK WOOD TOTAL 10", commands.execute("stock total WOOD"));
        assertEquals("PRODUCTION A SHELF WOOD 3 2 " + (step.held() == 6 ? "RESERVED" : "APPROVED"),
                commands.execute("production show A"));
        if (step.east() > 0) {
            assertEquals("TRANSFER M WOOD MAIN EAST " + step.east() + " POSTED", commands.execute("transfer show M"));
        } else {
            assertEquals(FactoryException.Code.NOT_FOUND,
                    assertThrows(FactoryException.class, () -> commands.execute("transfer show M")).code());
        }
    }
}
