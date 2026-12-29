"""Negative cases prove the architecture guard rejects dependencies and SQL ownership drift."""
from __future__ import annotations

from pathlib import Path
import tempfile
import unittest

from verify_architecture import (
    CONSUMER, DISPATCHER, HISTORY, MIGRATION, SERVICE, SNAPSHOT, STORE,
    Dependency, check_domain_map, cycles, dependency_violations, domain_map, parse_jdeps,
    source_sql_violations, sql_violations, strongly_connected, inventory_violations,
)


class CompiledArchitectureTest(unittest.TestCase):
    def test_jdeps_reads_qualified_and_same_package_edges_not_just_imports(self) -> None:
        edges = parse_jdeps("classes -> java.base\n"
                            "   factoryos.application.Commands -> factoryos.persistence.JdbcRequestService classes\n"
                            "   factoryos.application.Commands -> factoryos.application.FactoryReplay classes\n")
        self.assertEqual(2, len(edges))
        rejected = dependency_violations(edges)
        self.assertTrue(any(item.rule == "DEPENDENCY" and item.target == SERVICE for item in rejected))

    def test_only_exact_composition_classes_can_import_infrastructure(self) -> None:
        for source in ("factoryos.FactoryOS", "factoryos.web.WebConfiguration", "factoryos.http.ServletServer"):
            self.assertEqual([], dependency_violations([Dependency(source, STORE)]))
        for source in ("factoryos.web.CommandController", "factoryos.web.HistoryController", "factoryos.http.HttpPayload"):
            self.assertTrue(dependency_violations([Dependency(source, HISTORY)]))
        self.assertTrue(dependency_violations([Dependency("factoryos.web.WebConfiguration", SNAPSHOT)]))
        self.assertTrue(dependency_violations([Dependency("factoryos.persistence.MigrationTool", SERVICE)]))

    def test_domain_application_governance_and_public_events_are_pure(self) -> None:
        for source, target in (
            ("factoryos.domain.Inventory", "java.sql.Connection"),
            ("factoryos.protocol.CommandLine", "java.nio.file.Path"),
            ("factoryos.protocol.CommandLine", "factoryos.application.Commands"),
            ("factoryos.protocol.CommandLine", "factoryos.governance.AccessPolicy"),
            ("factoryos.domain.WarehouseId", "factoryos.protocol.CommandLine"),
            ("factoryos.application.FactoryApplication", STORE),
            ("factoryos.application.port.CommandStore", "java.nio.file.Path"),
            ("factoryos.governance.AccessPolicy", "com.fasterxml.jackson.databind.ObjectMapper"),
            ("factoryos.events.OutboxEvent", "org.springframework.context.ApplicationContext"),
            ("factoryos.operations.DatabaseSnapshotCli", "factoryos.governance.Actor"),
        ):
            self.assertTrue(dependency_violations([Dependency(source, target)]), (source, target))
        self.assertEqual([], dependency_violations([
            Dependency("factoryos.application.port.CommandExecutor", "factoryos.governance.Actor"),
            Dependency("factoryos.governance.Actor", "factoryos.domain.FactoryException"),
            Dependency("factoryos.history.HistoryPage", "factoryos.domain.FactoryException"),
            Dependency("factoryos.events.OutboxEvent", "factoryos.domain.ProductionCompleted"),
            Dependency("factoryos.domain.Material", "java.lang.invoke.MethodHandles$Lookup"),
        ]))

    def test_frozen_migration_has_one_exact_public_project_dependency(self) -> None:
        self.assertEqual([], dependency_violations([Dependency(MIGRATION, "factoryos.history.CommandKind")]))
        self.assertTrue(dependency_violations([Dependency(MIGRATION, "factoryos.history.HistoryPage")]))
        self.assertTrue(dependency_violations([Dependency("db.migration.V6__unexpected", "java.lang.Object")]))

    def test_factory_wires_the_two_document_specific_stock_capabilities(self) -> None:
        domain = "factoryos.domain."
        self.assertEqual([], dependency_violations([
            Dependency(domain + source, domain + target) for source, target in (
                ("Stockroom", "Inventory"), ("Stockroom", "PurchaseReceipt"), ("Stockroom", "ProductionStock"),
                ("Factory", "Stockroom"), ("Factory", "PurchaseReceipt"), ("Factory", "ProductionStock"),
                ("Factory", "PurchaseOrder"), ("Factory", "ProductionTask"),
                ("PurchaseOrder", "PurchaseReceipt"), ("ProductionTask", "ProductionStock"),
                ("PurchaseReceipt", "Inventory"), ("ProductionStock", "Inventory"),
                ("Inventory$Entry", "Inventory"), ("ProductionTask", "ProductionTask$Status"),
                ("PurchaseOrder", "Material"), ("ProductionStock", "Pieces"),
            )
        ]))

    def test_stock_access_is_restricted_even_inside_domain(self) -> None:
        domain = "factoryos.domain."
        for source, target in (
            ("PurchaseOrder", "Inventory"), ("ProductionTask", "Inventory"), ("Factory", "Inventory"),
            ("PurchaseOrder", "Stockroom"), ("ProductionTask", "Stockroom"), ("Stockroom", "PurchaseOrder"),
            ("PurchaseOrder", "ProductionStock"), ("ProductionTask", "PurchaseReceipt"),
            ("PurchaseOrder", "ProductionTask"), ("ProductionTask", "PurchaseOrder"),
            ("Inventory", "PurchaseOrder"), ("ProductionStock", "ProductionTask"),
            ("PurchaseReceipt", "ProductionTask"), ("PurchaseReceipt", "ProductionStock"),
            ("FactoryHelper", "Inventory"), ("FactoryHelper", "PurchaseReceipt"),
            ("PurchaseOrder$Status", "Inventory$Entry"),
        ):
            with self.subTest(source=source, target=target):
                edge = Dependency(domain + source, domain + target)
                self.assertEqual([("INVENTORY_BOUNDARY", edge.source, edge.target)],
                                 [(v.rule, v.source, v.target) for v in dependency_violations([edge])])
        outside = Dependency("factoryos.application.Commands", domain + "ProductionStock")
        self.assertEqual(["INVENTORY_BOUNDARY"], [v.rule for v in dependency_violations([outside])])

    def test_business_map_collapses_nested_types_and_lists_actual_cross_module_contracts(self) -> None:
        prefix = "factoryos.domain."
        edges = [Dependency(prefix + source, prefix + target) for source, target in (
            ("PurchaseOrder", "PurchaseOrder$Status"), ("PurchaseOrder", "PurchaseReceipt"),
            ("PurchaseOrder$Status", "PurchaseReceipt"), ("PurchaseOrder", "WarehouseId"),
            ("PurchaseReceipt", "Inventory"), ("Inventory", "Material$Kind"))]
        violations = []
        graph = domain_map(edges, violations)
        self.assertEqual([], violations)
        self.assertEqual({"types": ["PurchaseOrder"], "uses": {"stock": ["PurchaseReceipt", "WarehouseId"]}},
                         graph["purchasing"])
        self.assertEqual({"catalog": ["Material"]}, graph["stock"]["uses"])
        self.assertEqual({}, graph["catalog"]["uses"])

    def test_business_owner_and_cross_module_imports_fail_closed(self) -> None:
        violations = []
        domain_map([Dependency("factoryos.domain.PurchaseOrder", "factoryos.domain.StockTransfer"),
                    Dependency("factoryos.domain.NewDemand", "java.lang.Object"),
                    Dependency("factoryos.domain.ProductionTask", "factoryos.domain.Factory")], violations)
        self.assertEqual(["BUSINESS_OWNER", "BUSINESS_DEPENDENCY", "BUSINESS_DEPENDENCY"],
                         [v.rule for v in violations])

    def test_business_cycle_can_exist_even_when_no_two_classes_form_a_cycle(self) -> None:
        edges = [Dependency("factoryos.domain.ProductionTask", "factoryos.domain.ProductionStock"),
                 Dependency("factoryos.domain.Stockroom", "factoryos.domain.ProductionCompleted")]
        self.assertEqual(([], []), cycles(edges))
        violations = []
        domain_map(edges, violations)
        self.assertEqual(["BUSINESS_DEPENDENCY", "BUSINESS_CYCLE"], [v.rule for v in violations])

    def test_a_stale_book_diagram_requires_an_explicit_refresh(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "fixtures").mkdir()
            violations = []
            graph = {"stock": {"types": ["WarehouseId"], "uses": {}}}
            check_domain_map(root, graph, True, violations)
            check_domain_map(root, graph, False, violations)
            self.assertEqual([], violations)
            check_domain_map(root, {}, False, violations)
            self.assertEqual(["BUSINESS_MAP"], [v.rule for v in violations])
            check_domain_map(root, graph, False, violations)
            self.assertEqual(1, len(violations))

    def test_real_business_cycle_survives_nested_class_normalization(self) -> None:
        edges = [Dependency("factoryos.FactoryOS", "factoryos.FactoryApplication"),
                 Dependency("factoryos.FactoryApplication", "factoryos.FactoryReplay"),
                 Dependency("factoryos.FactoryReplay", "factoryos.FactoryOS"),
                 Dependency("factoryos.FactoryOS$Helper", "factoryos.FactoryOS")]
        class_cycles, _ = cycles(edges)
        self.assertEqual([["factoryos.FactoryApplication", "factoryos.FactoryOS", "factoryos.FactoryReplay"]], class_cycles)
        self.assertEqual(([], []), cycles([Dependency("factoryos.domain.Material", "factoryos.domain.Material$Kind"),
                                          Dependency("factoryos.domain.Material$Kind", "factoryos.domain.Material")]))

    def test_package_cycle_is_reported_without_removing_composition_edges(self) -> None:
        _, package_cycles = cycles([Dependency("factoryos.governance.Actor", SERVICE),
                                    Dependency(SERVICE, "factoryos.governance.Actor")])
        self.assertEqual([["factoryos.governance", "factoryos.persistence"]], package_cycles)
        self.assertEqual([["a", "b", "c"]], strongly_connected([("a", "b"), ("b", "c"), ("c", "a")]))

    def test_empty_or_summary_only_jdeps_output_is_not_a_pass(self) -> None:
        for output in ("", "classes -> java.base\n"):
            with self.assertRaises(ValueError):
                parse_jdeps(output)

    def test_current_source_and_compiled_class_inventory_must_match(self) -> None:
        edges = [Dependency("factoryos.application.Commands", "java.lang.Object")]
        sources = [{"class": "factoryos.application.Commands"}]
        self.assertEqual([], inventory_violations(edges, sources))
        self.assertTrue(inventory_violations(edges, sources + [{"class": "factoryos.domain.Factory"}]))
        self.assertTrue(inventory_violations(edges + [Dependency("factoryos.FactoryReplay", "java.lang.Object")], sources))


class SqlOwnershipTest(unittest.TestCase):
    def test_business_action_word_create_is_not_a_sql_statement(self) -> None:
        source = 'class Commands { String action = "create"; String table = "purchase"; }'
        self.assertEqual(([], []), source_sql_violations("factoryos.application.Commands", source))
        self.assertTrue(source_sql_violations(HISTORY, 'import java.sql.Connection; class JdbcHistoryQuery { void read(Connection c) { c.prepareStatement("create"); } }')[0])

    def test_static_final_sql_constants_are_resolved_without_trusting_mutable_values(self) -> None:
        source = '''import java.sql.Connection; import java.sql.PreparedStatement;
            class JdbcRequestService {
              private static final String ACQUIRE_LOCK = "SELECT GET_LOCK(CONCAT('factoryos:', SHA1(DATABASE())), 2)";
              void request(Connection connection) { query(connection, ACQUIRE_LOCK); }
              private static PreparedStatement query(Connection connection, String sql) {
                return connection.prepareStatement(sql);
              }
            }'''
        self.assertEqual([], source_sql_violations(SERVICE, source)[0])
        self.assertTrue(source_sql_violations(SERVICE, source.replace("static final String", "static String"))[0])
        self.assertTrue(source_sql_violations(SERVICE, source.replace("SELECT GET_LOCK(CONCAT('factoryos:', SHA1(DATABASE())), 2)", "VACUUM undocumented"))[0])

    def test_current_writers_have_exact_table_and_column_contracts(self) -> None:
        self.assertEqual([], sql_violations(STORE, "INSERT INTO command_journal(command_text,command_kind) VALUES (?,?)"))
        self.assertEqual([], sql_violations(SERVICE, "INSERT INTO production_outbox(event_id,production_id,product_code,product_pieces) VALUES (?,?,?,?)"))
        self.assertEqual([], sql_violations(CONSUMER, "INSERT INTO production_completion_receipt(event_id,production_id,product_code,product_pieces) VALUES (?,?,?,?)"))
        self.assertEqual([], sql_violations(DISPATCHER, "UPDATE production_outbox SET delivered_at=CURRENT_TIMESTAMP(6) WHERE event_id=? AND delivered_at IS NULL"))
        self.assertEqual([], sql_violations(MIGRATION, "ALTER TABLE command_journal ADD COLUMN command_kind VARCHAR(32) NULL"))

    def test_qualified_sql_targets_do_not_bypass_owner_or_schema_checks(self) -> None:
        self.assertEqual([], sql_violations(STORE, "INSERT INTO `factoryos_teaching_test`.`command_journal` (`command_text`,`command_kind`) VALUES (?,?)"))
        self.assertTrue(sql_violations(HISTORY, "INSERT INTO factoryos_teaching_test.command_journal(command_text,command_kind) VALUES (?,?)"))
        self.assertTrue(sql_violations(STORE, "INSERT INTO external.command_journal(command_text,command_kind) VALUES (?,?)"))

    def test_dispatcher_cannot_change_event_payload_or_receipt(self) -> None:
        for sql in (
            "UPDATE production_outbox SET product_pieces=1 WHERE event_id=?",
            "UPDATE production_outbox SET delivered_at=NOW(),product_code='OTHER' WHERE event_id=?",
            "DELETE FROM production_completion_receipt WHERE event_id=?",
            "INSERT INTO production_outbox(event_id,production_id,product_code,product_pieces) VALUES (?,?,?,?)",
        ):
            self.assertTrue(sql_violations(DISPATCHER, sql), sql)
        self.assertTrue(sql_violations(CONSUMER,
            "INSERT INTO production_completion_receipt(event_id,production_id,product_code,product_pieces) "
            "VALUES (?,?,?,?) ON DUPLICATE KEY UPDATE product_code='OTHER'"))

    def test_unknown_sql_or_table_is_fail_closed(self) -> None:
        for sql in ("VACUUM anything", "SELECT 1", "SELECT * FROM other_table", "CALL undocumented()",
                    "DELETE FROM command_journal", "UPDATE command_journal SET command_kind=? WHERE sequence_number=?"):
            self.assertTrue(sql_violations(HISTORY, sql), sql)
        self.assertTrue(sql_violations(STORE, "SELECT command_text FROM command_journal; DELETE FROM command_journal"))

    def test_comment_and_message_are_not_executed_while_literal_concatenation_is_joined(self) -> None:
        source = '''package factoryos.persistence;
            import java.sql.Connection;
            // "DELETE FROM command_journal"
            class JdbcCommandStore {
              void append(Connection connection) throws Exception {
                connection.prepareStatement("INSERT INTO command_journal(command_text, "
                    + "command_kind) VALUES (?, ?)");
              }
            }'''
        violations, statements = source_sql_violations(STORE, source)
        self.assertEqual([], violations)
        self.assertEqual(1, len(statements))
        self.assertIn("command_kind", str(statements[0]["sql"]))

    def test_nonliteral_and_unrecognized_jdbc_arguments_cannot_hide_sql(self) -> None:
        for argument in ("runtimeSql", '"totally unknown statement"'):
            source = f"package factoryos.persistence; import java.sql.Connection; class JdbcHistoryQuery {{ void read(Connection c) throws Exception {{ c.prepareStatement({argument}); }} }}"
            violations, _ = source_sql_violations(HISTORY, source)
            self.assertTrue(violations, argument)
        violations, _ = source_sql_violations(STORE, 'import java.sql.Connection; class JdbcCommandStore { void x(Connection c) { c.prepareStatement("SELECT * FROM " + table); } }')
        self.assertTrue(any(item.rule == "DYNAMIC_SQL" for item in violations))

    def test_private_sql_wrapper_cannot_accept_an_unknown_call_site(self) -> None:
        source = '''import java.sql.Connection; import java.sql.PreparedStatement;
            class JdbcRequestService {
              void request(Connection connection) { query(connection, runtimeSql); }
              private static PreparedStatement query(Connection connection, String sql) {
                return connection.prepareStatement(sql);
              }
            }'''
        violations, _ = source_sql_violations(SERVICE, source)
        self.assertTrue(any(item.rule == "DYNAMIC_SQL" and item.target == "runtimeSql" for item in violations))

    def test_only_exact_snapshot_select_concatenation_has_an_audited_exception(self) -> None:
        source = '''import java.sql.Statement;
            class DatabaseSnapshotCli { void read(Statement statement) {
              statement.executeQuery("SELECT * FROM " + quoted(table) + " ORDER BY " + ordering);
            }}'''
        self.assertEqual([], source_sql_violations(SNAPSHOT, source)[0])
        self.assertTrue(source_sql_violations(HISTORY, source)[0])
        self.assertTrue(source_sql_violations(SNAPSHOT, source.replace("quoted(table)", "untrustedTable"))[0])

    def test_reflection_is_not_hidden_by_a_string_project_name(self) -> None:
        violations, _ = source_sql_violations("factoryos.application.Commands", 'class Commands { void x() { Class.forName("factoryos.persistence.JdbcRequestService"); } }')
        self.assertTrue(any(item.rule == "REFLECTION" for item in violations))


if __name__ == "__main__":
    unittest.main()
