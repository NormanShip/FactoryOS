# E07 参考答案：协调、原子性与原结果

1. 不能。隔离 `isolatedUncoordinatedExperimentAcceptsFifteenWhileBalanceStillLooksValid`用CyclicBarrier保证两连接都先读10，各自写2或3并记录8/7，最后余额合法却累计接受15。正常 `independentConnectionsCanIssueEightOrSevenButNeverBothFromTen`断言恰好一个成功/一个INSUFFICIENT_STOCK，成功总量≤10，余额10减成功量，成品0，两任务分别ISSUED/APPROVED，journal只增一条且两请求结果都保存。
2. 合作锁确保本请求重建与提交期间没有另一合作写者改变事实，事务保证本次写入共同提交。取得锁不会替换调用者已经读到的对象或旧快照。`JdbcRequestService.execute`先acquireLock，再关闭autocommit，再查原结果/读取日志，避免依赖先前事实；这些顺序不是随意重排的模板。
3. 正常 `actualLedgerInsertFailureRollsBackThePreviouslyInsertedBusinessCommand`断言journal和结果数量保持、FAULT key不存在、原料0、采购OPEN；移除trigger后同key成功且收货仅一条。隔离autocommit实验第一条已确认journal，第二条失败，驱动拒绝事后rollback，重新恢复库存已10。事务必须在第一条写入前开始，不能事后补一个rollback方法名。
4. 原结果确认的是当时那个请求，`businessRefusalRemainsOriginalEvenWhenTheWorldLaterAllowsTheCommand`重新打开服务后仍返回原NOT_FOUND，库存0、采购OPEN。调用者在世界变化后明确发起新的业务尝试才用新key；同一未知结果的重试不能换key。业务拒绝与存储故障不同，后者没有已确认原结果。
5. 同SNAPSHOT返回原0，无key分配新UUID并读现在10，见 `repeatedQueryReturnsOriginalSnapshotWithoutAddingJournalCommands`。该协议保存请求答复，无TTL、自动刷新或读缓存的命中语义，不能因返回旧值把它当实时查询。
6. V2 ascii_bin及CommandRequest使Key/key是两个key。命令strip首尾后精确比较，内部双空格是异命令并冲突，首尾空白与原命令相同。无key重复收货分配新UUID，领域仍拒绝第二次收货，不返回第一次OK。旧file继承CommandExecutor带key默认INVALID_INPUT，不能忽略幂等要求。`HttpPayload.requestKey`拒绝多个Header，两个HTTP入口共用它；参数验证失败在变更前完成。
7. 不能确认未发生。数据库可能已经commit，调用者仅失去回应；明确同key重试由savedResult读取原成功/拒绝，无原结果则执行并确认。未提供key时内部UUID未成为调用者已知的重试契约，不能换一个请求盲目认作同次。trigger回滚、真实新会话/进程恢复与重复请求实验证明它们各自边界；commit后恰好断网的实验没有执行时仍为NOT_RUN，不用普通异常测试伪装它。

## 同一次库存不足，为什么会抛出两种异常

两份工厂各自从 10 块开始，因此两次领料单独看都能成功。合并后，无论谁先领，`Inventory.requireCanIssue` 都会拒绝第二笔。先领 8 块就只剩 2 块，先领 7 块就只剩 3 块。

如果第二笔刚刚提出，`FactoryException` 表示一次可以解释的业务拒绝。工厂仍然可用，第二张生产单仍为 `APPROVED`。如果第二笔已经被记作成功，`FactoryReplay.restore` 就无法重建一份与历史一致的工厂。它用 `StoreException` 报告恢复失败，并把原来的业务异常保留为原因。静默跳过这条记录，会让之前拿到成功答复的领料员无从对账。

从仓库根目录执行 `git worktree add --detach ../factoryos-e07 era-07`，进入新目录 `../factoryos-e07`，将下面的测试保存为 `src/test/java/factoryos/TwoDecisionsTest.java`。运行 `./mvnw -Dtest=TwoDecisionsTest test`，Windows 使用 `./mvnw.cmd -Dtest=TwoDecisionsTest test`。这项测试只验证回放与领域规则，实际并发控制见同一版本的 `JdbcRequestServiceIT.independentConnectionsCanIssueEightOrSevenButNeverBothFromTen`。

```java
package factoryos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import factoryos.persistence.StoreException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class TwoDecisionsTest {
    @Test
    void replayBothOrders() {
        var base = List.of("material add WOOD RAW", "material add SHELF PRODUCT",
                "purchase create P1 WOOD 10", "purchase receive P1",
                "production create T8 SHELF WOOD 8 1 controlled", "production approve T8",
                "production create T7 SHELF WOOD 7 1 controlled", "production approve T7");

        for (int first : new int[] {8, 7}) {
            int second = first == 8 ? 7 : 8;
            String firstIssue = "production issue T" + first;
            String secondIssue = "production issue T" + second;
            assertEquals("OK production T" + first + " ISSUED",
                    FactoryReplay.restore(base).execute(firstIssue));
            assertEquals("OK production T" + second + " ISSUED",
                    FactoryReplay.restore(base).execute(secondIssue));

            // 第一笔已经成功，第二笔仍是待判断的新请求。
            var history = new ArrayList<>(base);
            history.add(firstIssue);
            var factory = FactoryReplay.restore(history);
            var refusal = assertThrows(FactoryException.class, () -> factory.execute(secondIssue));
            assertEquals(FactoryException.Code.INSUFFICIENT_STOCK, refusal.code());
            assertEquals("STOCK WOOD " + (10 - first), factory.execute("stock WOOD"));
            assertTrue(factory.execute("production show T" + second).endsWith(" APPROVED"));

            // 故意把第二笔也记成成功，验证这段历史还能否恢复。
            history.add(secondIssue);
            var failure = assertThrows(StoreException.class, () -> FactoryReplay.restore(history));
            var cause = assertInstanceOf(FactoryException.class, failure.getCause());
            assertEquals(FactoryException.Code.INSUFFICIENT_STOCK, cause.code());
        }
    }
}
```
