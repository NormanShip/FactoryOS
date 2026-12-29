"""Check real JDK class dependencies and the current, explicit SQL ownership contract.

This is a structural guard, not a Java/SQL interpreter or a JVM security boundary.
"""
from __future__ import annotations

import argparse
from dataclasses import asdict, dataclass
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import textwrap
import zlib


ROOT = Path(__file__).resolve().parents[1]
V3_SOURCE = "src/main/java/db/migration/V3__command_kind.java"
V3_CLASS = "db/migration/V3__command_kind.class"
V3_SOURCE_SHA256 = "6709a983a30ba5ef7c06f7f47c5be7bdbd2282033ffb3d0922bb7b3cf3d55909"
V3_CLASS_SHA256 = "5e32c7e7afdaba2c2e7975bd587eb859f1d72184257f3b60c600aaf2af388dee"
V3_CRC32 = 1597029548

# Exceptions are composition roots, not a permission for their whole package.
COMPOSITION_MODULES = {
    "factoryos.FactoryOS": {"bootstrap", "application", "domain", "governance", "history", "events", "persistence", "http", "web"},
    "factoryos.web.WebConfiguration": {"web", "http", "application", "domain", "governance", "history", "persistence"},
    "factoryos.http.ServletServer": {"http", "application", "domain", "persistence"},
}
MIGRATION_TOOL_TARGETS = {
    "factoryos.persistence.MigrationTool", "factoryos.persistence.DatabaseSettings",
    "factoryos.persistence.SchemaBootstrap", "factoryos.application.port.StoreException",
}
PUBLIC_EVENTS = {
    "factoryos.events.OutboxEvent", "factoryos.events.ReceiptResult", "factoryos.events.DispatchResult",
    "factoryos.events.CompletionSink",
}
# Logical business modules share a Java package. Grant cross-module access by target type.
DOMAIN_PREFIX = "factoryos.domain."
DOMAIN_MODULES = {
    "assembly": {"Factory"},
    "purchasing": {"PurchaseOrder"},
    "production": {"ProductionTask", "ProductionCompleted"},
    "stock": {"Stockroom", "Inventory", "WarehouseId", "StockPosition", "StockTransfer",
              "PurchaseReceipt", "ProductionStock"},
    "catalog": {"Material"},
    "shared": {"FactoryException", "Identifiers", "Pieces"},
}
DOMAIN_IMPORTS = {
    "assembly": {"Material", "PurchaseOrder", "ProductionTask", "WarehouseId", "StockPosition", "StockTransfer",
                 "Stockroom", "PurchaseReceipt", "ProductionStock", "FactoryException", "Identifiers"},
    "purchasing": {"WarehouseId", "PurchaseReceipt", "FactoryException", "Identifiers", "Pieces"},
    "production": {"WarehouseId", "ProductionStock", "FactoryException", "Identifiers", "Pieces"},
    "stock": {"Material", "FactoryException", "Identifiers", "Pieces"},
    "catalog": {"FactoryException", "Identifiers"},
    "shared": set(),
}
# Within domain, only Factory wires both stock capabilities. New callers need an explicit decision.
STOCK_CLIENTS = {
    "factoryos.domain.Stockroom": {"factoryos.domain.Factory"},
    "factoryos.domain.Inventory": {
        "factoryos.domain.Stockroom", "factoryos.domain.PurchaseReceipt", "factoryos.domain.ProductionStock",
    },
    "factoryos.domain.PurchaseReceipt": {
        "factoryos.domain.Stockroom", "factoryos.domain.Factory", "factoryos.domain.PurchaseOrder",
    },
    "factoryos.domain.ProductionStock": {
        "factoryos.domain.Stockroom", "factoryos.domain.Factory", "factoryos.domain.ProductionTask",
    },
}
DOCUMENTS = {"factoryos.domain.PurchaseOrder", "factoryos.domain.ProductionTask"}
ALLOWED_MODULES: dict[str, set[str]] = {
    "domain": {"domain"},
    "protocol": {"protocol", "domain"},
    "application": {"application", "domain", "protocol", "governance", "history"},
    "governance": {"governance", "domain", "protocol"},
    "history": {"history", "domain"},
    "events": {"events", "domain"},
    "persistence": {"persistence", "application", "domain", "governance", "history", "events"},
    "http": {"http", "application", "domain"},
    "web": {"web", "http", "application", "domain", "governance", "history"},
    "operations": {"operations", "persistence", "application", "domain"},
    "migration": {"migration", "history"},
    "bootstrap": {"bootstrap", "application", "domain", "governance", "history", "events", "persistence", "http", "web"},
}
PURE_JDK = ("java.lang.", "java.util.", "java.math.", "java.nio.charset.")
PURE_MODULES = {"domain", "protocol", "application", "governance", "history", "events"}
PROJECT = ("factoryos.", "db.migration.")
EDGE = re.compile(r"^\s+(\S+)\s+->\s+(\S+)\s+(.+)$")


@dataclass(frozen=True, order=True)
class Dependency:
    source: str
    target: str
    artifact: str = ""


@dataclass(frozen=True)
class Violation:
    rule: str
    source: str
    target: str
    reason: str
    line: int | None = None


def top_class(name: str) -> str:
    return name.split("$", 1)[0]


def module_of(name: str) -> str:
    name = top_class(name)
    if name == "factoryos.FactoryOS":
        return "bootstrap"
    if name == "db.migration.V3__command_kind":
        return "migration"
    for module in ALLOWED_MODULES:
        if name.startswith("factoryos." + module + "."):
            return module
    return "unknown"


def parse_jdeps(output: str) -> list[Dependency]:
    """Read class-level output; summaries are not fabricated class edges."""
    edges: set[Dependency] = set()
    for line in output.splitlines():
        match = EDGE.match(line)
        if match and match.group(1).startswith(PROJECT):
            edges.add(Dependency(*match.groups()))
    if not edges:
        raise ValueError("jdeps output contains no project class dependencies")
    return sorted(edges)


def dependency_violations(edges: list[Dependency]) -> list[Violation]:
    violations: list[Violation] = []
    classes = {top_class(edge.source) for edge in edges}
    for name in sorted(classes):
        if module_of(name) == "unknown":
            violations.append(Violation("CLASS_LOCATION", name, "", "class has no declared E11 owner"))
        if name.startswith("factoryos.events.") and name not in PUBLIC_EVENTS:
            violations.append(Violation("EVENT_API", name, "", "events package contains only the exact public values and completion sink protocol"))
    for edge in edges:
        source, target = top_class(edge.source), top_class(edge.target)
        module = module_of(source)
        if target.startswith(PROJECT):
            if source != target:
                if target in STOCK_CLIENTS and source not in STOCK_CLIENTS[target]:
                    violations.append(Violation("INVENTORY_BOUNDARY", edge.source, edge.target,
                                                f"allowed clients: {', '.join(sorted(STOCK_CLIENTS[target]))}"))
                if target in DOCUMENTS and (source in STOCK_CLIENTS or source in DOCUMENTS):
                    violations.append(Violation("INVENTORY_BOUNDARY", edge.source, edge.target,
                                                "stock types and other documents cannot depend on this document"))
            target_module = module_of(target)
            allowed = target_module in ALLOWED_MODULES.get(module, set())
            if source in COMPOSITION_MODULES:
                allowed = target_module in COMPOSITION_MODULES[source]
            if source == "factoryos.persistence.MigrationTool":
                allowed = target in MIGRATION_TOOL_TARGETS
            # The frozen migration links to exactly one public contract, not all future history implementations.
            if module == "migration" and target != source:
                allowed = target == "factoryos.history.CommandKind"
            if not allowed:
                violations.append(Violation("DEPENDENCY", edge.source, edge.target,
                                            f"{module} may not depend on {target_module}"))
        elif module in PURE_MODULES:
            allowed_jdk = target.startswith(PURE_JDK)
            if module == "governance":
                allowed_jdk |= target.startswith("java.security.")
            # Records/string switches carry compiler-generated MethodHandles bootstrap metadata.
            # Retain those raw edges; actual project reflection calls are checked in source below.
            if target.startswith(("java.lang.reflect.", "java.util.ServiceLoader")):
                allowed_jdk = False
            if not allowed_jdk:
                violations.append(Violation("PURE_RULES", edge.source, edge.target,
                                            "pure rules/contracts may not depend on SQL, IO or external frameworks"))
        elif module in {"web", "http"} and target.startswith("java.sql."):
            violations.append(Violation("TRANSPORT_SQL", edge.source, edge.target,
                                        "transport and assembly must use the persistence implementation, not SQL"))
    return violations


def strongly_connected(edges: list[tuple[str, str]]) -> list[list[str]]:
    """Report every nontrivial SCC; do not prune business edges to make the graph green."""
    graph: dict[str, set[str]] = {}
    for source, target in edges:
        graph.setdefault(source, set())
        graph.setdefault(target, set())
        if source != target:
            graph[source].add(target)
    next_index = 0
    indices: dict[str, int] = {}
    low: dict[str, int] = {}
    stack: list[str] = []
    active: set[str] = set()
    components: list[list[str]] = []

    def visit(node: str) -> None:
        nonlocal next_index
        indices[node] = low[node] = next_index
        next_index += 1
        stack.append(node)
        active.add(node)
        for target in sorted(graph[node]):
            if target not in indices:
                visit(target)
                low[node] = min(low[node], low[target])
            elif target in active:
                low[node] = min(low[node], indices[target])
        if low[node] == indices[node]:
            component: list[str] = []
            while True:
                member = stack.pop()
                active.remove(member)
                component.append(member)
                if member == node:
                    break
            if len(component) > 1:
                components.append(sorted(component))

    for node in sorted(graph):
        if node not in indices:
            visit(node)
    return sorted(components)


def domain_map(edges: list[Dependency], violations: list[Violation]) -> dict[str, object]:
    """Group direct cross-module references without interpreting them as runtime calls."""
    owners = {name: module for module, names in DOMAIN_MODULES.items() for name in names}
    if len(owners) != sum(map(len, DOMAIN_MODULES.values())) or DOMAIN_MODULES.keys() != DOMAIN_IMPORTS.keys():
        raise ValueError("domain types need exactly one owner and each module needs an import policy")
    references = {(top_class(edge.source).removeprefix(DOMAIN_PREFIX),
                   top_class(edge.target).removeprefix(DOMAIN_PREFIX))
                  for edge in edges if edge.source.startswith(DOMAIN_PREFIX) and edge.target.startswith(DOMAIN_PREFIX)}
    declared = {top_class(name).removeprefix(DOMAIN_PREFIX) for edge in edges
                for name in (edge.source, edge.target) if name.startswith(DOMAIN_PREFIX)}
    for name in sorted(declared - owners.keys()):
        violations.append(Violation("BUSINESS_OWNER", DOMAIN_PREFIX + name, "", "domain type has no business owner"))
    uses: dict[str, dict[str, set[str]]] = {module: {} for module in DOMAIN_MODULES}
    for source, target in sorted(references):
        owner, dependency = owners.get(source), owners.get(target)
        if not owner or not dependency or owner == dependency:
            continue
        uses[owner].setdefault(dependency, set()).add(target)
        if target not in DOMAIN_IMPORTS[owner]:
            violations.append(Violation("BUSINESS_DEPENDENCY", DOMAIN_PREFIX + source, DOMAIN_PREFIX + target,
                                        f"{owner} cannot import {target} from {dependency}"))
    for cycle in strongly_connected([(src, dst) for src in uses for dst in uses[src]]):
        violations.append(Violation("BUSINESS_CYCLE", cycle[0], " -> ".join(cycle), "business modules form a cycle"))
    return {module: {"types": sorted(names & declared),
                     "uses": {key: sorted(types) for key, types in sorted(uses[module].items())}}
            for module, names in DOMAIN_MODULES.items() if names & declared}


def check_domain_map(root: Path, graph: dict[str, object], update: bool, violations: list[Violation]) -> None:
    path = root / "fixtures/domain-map.json"
    if update:
        path.write_text(json.dumps(graph, indent=2) + "\n", encoding="utf-8", newline="\n")
    elif not path.exists() or json.loads(path.read_text(encoding="utf-8")) != graph:
        violations.append(Violation("BUSINESS_MAP", "fixtures/domain-map.json", "",
                                    "review domainModules in the report before --update-domain-map"))


def cycles(edges: list[Dependency]) -> tuple[list[list[str]], list[list[str]]]:
    internal = [(top_class(edge.source), top_class(edge.target)) for edge in edges if edge.target.startswith(PROJECT)]
    package_edges = [(source.rsplit(".", 1)[0], target.rsplit(".", 1)[0]) for source, target in internal]
    return strongly_connected(internal), strongly_connected(package_edges)


@dataclass(frozen=True)
class Token:
    kind: str
    value: str
    line: int


LEX = re.compile(
    r'(?P<space>\s+)|(?P<comment>//[^\n]*|/\*.*?\*/)|(?P<block>""".*?""")'
    r'|(?P<string>"(?:\\.|[^"\\])*")|(?P<char>\x27(?:\\.|[^\x27\\])*\x27)'
    r'|(?P<identifier>[A-Za-z_$][\w$]*)|(?P<punct>.)', re.DOTALL)
SQL_START = re.compile(r"^\s*(SELECT|INSERT|UPDATE|DELETE|ALTER|CREATE|DROP|TRUNCATE|RENAME|SET|LOCK|UNLOCK|CALL|EXPLAIN|ANALYZE)\b(?=\s+\S)", re.I)
TABLES = {"command_journal", "request_result", "request_audit", "production_outbox",
          "production_completion_receipt", "flyway_schema_history"}
SCHEMAS = {"factoryos_teaching", "factoryos_teaching_test", "factoryos_restore_test"}
SERVICE = "factoryos.persistence.JdbcRequestService"
STORE = "factoryos.persistence.JdbcCommandStore"
HISTORY = "factoryos.persistence.JdbcHistoryQuery"
CONSUMER = "factoryos.persistence.events.JdbcCompletionConsumer"
DISPATCHER = "factoryos.persistence.events.OutboxDispatcher"
SNAPSHOT = "factoryos.operations.DatabaseSnapshotCli"
MIGRATION = "db.migration.V3__command_kind"
SQL_OWNERS = {SERVICE, STORE, HISTORY, CONSUMER, DISPATCHER, SNAPSHOT, MIGRATION}
READS: dict[str, set[str]] = {
    SERVICE: {"command_journal", "request_result"}, STORE: {"command_journal"}, HISTORY: {"command_journal"},
    CONSUMER: {"production_completion_receipt"}, DISPATCHER: {"production_outbox"},
    SNAPSHOT: TABLES | {"information_schema.tables", "information_schema.columns"}, MIGRATION: {"command_journal"},
}
INSERT_COLUMNS: dict[tuple[str, str], set[str]] = {
    (STORE, "command_journal"): {"command_text", "command_kind"},
    (SERVICE, "command_journal"): {"command_text", "command_kind"},
    (SERVICE, "request_result"): {"request_key", "command_text", "result_text", "error_code", "error_message", "actor_id", "actor_role"},
    (SERVICE, "request_audit"): {"actor_id", "actor_role", "request_key", "command_text", "outcome_code", "is_retry", "result_text", "error_code", "error_message"},
    (SERVICE, "production_outbox"): {"event_id", "production_id", "product_code", "product_pieces"},
    (CONSUMER, "production_completion_receipt"): {"event_id", "production_id", "product_code", "product_pieces"},
}
IDENTIFIER = r"(?:`[A-Za-z_][A-Za-z0-9_]*`|[A-Za-z_][A-Za-z0-9_]*)(?:\s*\.\s*(?:`[A-Za-z_][A-Za-z0-9_]*`|[A-Za-z_][A-Za-z0-9_]*))?"


def java_tokens(source: str) -> list[Token]:
    tokens: list[Token] = []
    for match in LEX.finditer(source):
        kind = match.lastgroup
        if kind in {"space", "comment"}:
            continue
        value = match.group()
        if kind == "string":
            try:
                value = json.loads(value)
            except json.JSONDecodeError as failure:
                raise ValueError("unsupported Java string escape in source SQL guard") from failure
        elif kind == "block":
            kind = "string"
            value = textwrap.dedent(value[3:-3]).strip()
        tokens.append(Token(str(kind), value, source.count("\n", 0, match.start()) + 1))
    return tokens


def expression(tokens: list[Token], start: int) -> tuple[str, bool, int, str]:
    """Join literal concatenation; retain unknown runtime parts instead of inventing SQL."""
    literal: list[str] = []
    rendered: list[str] = []
    dynamic = False
    depth = 0
    cursor = start
    while cursor < len(tokens):
        token = tokens[cursor]
        if depth == 0 and token.value in {",", ";", ")", "}"}:
            break
        if token.value == "(":
            depth += 1
        elif token.value == ")":
            depth -= 1
        if token.kind == "string":
            literal.append(token.value)
        elif token.value != "+":
            dynamic = True
        rendered.append(token.value)
        cursor += 1
    return "".join(literal), dynamic, cursor, " ".join(rendered)


def table_name(raw: str) -> str:
    pieces = re.sub(r"[\s`]", "", raw).lower().split(".")
    if len(pieces) == 1:
        return pieces[0]
    if pieces[0] == "information_schema":
        return ".".join(pieces)
    if pieces[0] not in SCHEMAS:
        raise ValueError("qualified SQL table is outside the explicitly owned schemas")
    return pieces[-1]


def sql_violations(owner: str, sql: str, line: int = 1, dynamic: bool = False,
                   rendered: str = "") -> list[Violation]:
    def reject(rule: str, reason: str) -> list[Violation]:
        return [Violation(rule, owner, sql, reason, line)]
    match = SQL_START.match(sql)
    if not match:
        return reject("UNKNOWN_SQL", "SQL execution is not a known literal statement")
    if owner not in SQL_OWNERS:
        return reject("SQL_OWNER", "class does not own SQL execution")
    operation = match.group(1).upper()
    if ";" in sql.rstrip().rstrip(";"):
        return reject("UNKNOWN_SQL", "multiple SQL statements are not part of the ownership contract")
    if dynamic:
        # One inspected operations query has trusted table/PK names from a six-table whitelist.
        if owner == SNAPSHOT and sql == "SELECT * FROM  ORDER BY " and rendered == "SELECT * FROM  + quoted ( table ) +  ORDER BY  + ordering":
            return []
        return reject("DYNAMIC_SQL", "runtime SQL construction has no declared, inspected ownership path")
    try:
        if operation == "SELECT":
            references = [table_name(name) for name in re.findall(r"\b(?:FROM|JOIN)\s+(" + IDENTIFIER + ")", sql, re.I)]
            if not references:
                if owner in {SERVICE, STORE} and re.match(r"\s*SELECT\s+(?:GET_LOCK|RELEASE_LOCK)\s*\(", sql, re.I):
                    return []
                return reject("UNKNOWN_SQL", "SELECT has no declared table or factory lock function")
            if not set(references).issubset(READS[owner]):
                return reject("SQL_READ_OWNER", "SELECT crosses the class's declared table ownership")
            return []
        if operation == "INSERT":
            insert = re.match(r"\s*INSERT\s+INTO\s+(" + IDENTIFIER + r")\s*\(([^)]+)\)", sql, re.I)
            if not insert:
                return reject("UNKNOWN_SQL", "INSERT must declare a table and explicit column list")
            if re.search(r"\b(?:ON\s+DUPLICATE|SELECT|IGNORE)\b", sql, re.I):
                return reject("SQL_WRITE_COLUMN", "INSERT may not silently update, ignore or derive another fact")
            table = table_name(insert.group(1))
            columns = {name.strip().strip("`").lower() for name in insert.group(2).split(",")}
            allowed = INSERT_COLUMNS.get((owner, table))
            if allowed is None or columns != allowed:
                return reject("SQL_WRITE_OWNER", "INSERT table/columns differ from the declared writer's contract")
            return []
        if operation == "UPDATE":
            update = re.match(r"\s*UPDATE\s+(" + IDENTIFIER + r")\s+SET\s+(.*?)(?:\bWHERE\b|$)", sql, re.I | re.S)
            if not update:
                return reject("UNKNOWN_SQL", "UPDATE must declare its table and assigned columns")
            table = table_name(update.group(1))
            columns = {name.replace("`", "").lower().rsplit(".", 1)[-1]
                       for name in re.findall(r"(" + IDENTIFIER + r")\s*=", update.group(2))}
            allowed_update = ((owner == DISPATCHER and table == "production_outbox" and columns == {"delivered_at"})
                              or (owner == MIGRATION and table == "command_journal" and columns == {"command_kind"}))
            return [] if allowed_update else reject("SQL_WRITE_COLUMN", "writer may not update this table or these columns")
        if operation == "ALTER" and owner == MIGRATION:
            ddl = re.match(r"\s*ALTER\s+TABLE\s+(" + IDENTIFIER + r")\s+(?:ADD|MODIFY)\s+COLUMN\s+(" + IDENTIFIER + ")", sql, re.I)
            if ddl and table_name(ddl.group(1)) == "command_journal" and ddl.group(2).lower() == "command_kind":
                return []
        if operation == "SET" and owner == SNAPSHOT and sql == "SET SESSION time_zone = '+00:00'":
            return []
        return reject("UNKNOWN_SQL", "operation has no declared runtime table/column owner")
    except ValueError as failure:
        return reject("SQL_SCHEMA", str(failure))


def source_sql_violations(owner: str, source: str) -> tuple[list[Violation], list[dict[str, object]]]:
    tokens = java_tokens(source)
    violations: list[Violation] = []
    statements: list[dict[str, object]] = []
    seen: set[int] = set()
    for index, token in enumerate(tokens):
        if token.kind == "string" and SQL_START.match(token.value) and index not in seen:
            sql, dynamic, end, rendered = expression(tokens, index)
            seen.update(range(index, end))
            statements.append({"owner": owner, "line": token.line, "sql": sql, "dynamic": dynamic, "expression": rendered})
            violations.extend(sql_violations(owner, sql, token.line, dynamic, rendered))
    has_sql_types = any(token.value == "sql" and index >= 2 and tokens[index - 2].value == "java"
                        for index, token in enumerate(tokens))
    helpers = {SERVICE: "query", CONSUMER: "query", DISPATCHER: "query", MIGRATION: "execute"}
    constants: dict[str, str] = {}
    for index, token in enumerate(tokens[:-2]):
        if (index >= 3 and [item.value for item in tokens[index - 3:index]] == ["static", "final", "String"]
                and token.kind == "identifier" and tokens[index + 1].value == "="):
            literal, dynamic, _, _ = expression(tokens, index + 2)
            if not dynamic:
                constants[token.value] = literal
    calls = {"prepareStatement", "prepareCall"}
    if has_sql_types:
        calls |= {"execute", "executeQuery", "executeUpdate", "addBatch"}
    for index, token in enumerate(tokens[:-2]):
        if token.kind != "identifier" or token.value not in calls or tokens[index + 1].value != "(":
            continue
        if index == 0 or tokens[index - 1].value != "." or tokens[index + 2].value == ")":
            continue
        argument = tokens[index + 2]
        if argument.kind == "string":
            if not SQL_START.match(argument.value):
                violations.append(Violation("UNKNOWN_SQL", owner, argument.value, "JDBC receives an unrecognized SQL literal", token.line))
        elif argument.value in constants:
            violations.extend(sql_violations(owner, constants[argument.value], token.line))
        elif not (owner in helpers and argument.value == "sql"
                  and re.search(r"private\s+static\s+\w+\s+" + helpers[owner] + r"\s*\(\s*Connection\s+connection\s*,\s*String\s+sql\s*\)", source)):
            violations.append(Violation("DYNAMIC_SQL", owner, argument.value, "JDBC receives uninspected runtime SQL", token.line))
    # Helper forwarding is private and audited; all callers must also supply literal SQL.
    if owner in helpers:
        helper = helpers[owner]
        for index, token in enumerate(tokens[:-3]):
            if token.value == helper and tokens[index + 1].value == "(" and tokens[index + 2].value == "connection" and tokens[index + 3].value == ",":
                argument = tokens[index + 4]
                if argument.kind != "string":
                    if argument.value in constants:
                        violations.extend(sql_violations(owner, constants[argument.value], token.line))
                    else:
                        violations.append(Violation("DYNAMIC_SQL", owner, argument.value, "private SQL helper receives nonliteral SQL", token.line))
    executable = " ".join(token.value for token in tokens if token.kind not in {"string", "char"})
    if re.search(r"\bClass\s*\.\s*forName\s*\(", executable):
        violations.append(Violation("REFLECTION", owner, "Class.forName", "reflective project loading is not an approved boundary", None))
    if re.search(r"\bMethodHandles\s*\.\s*\w+\s*\(", executable):
        violations.append(Violation("REFLECTION", owner, "MethodHandles", "explicit reflective invocation is not an approved boundary", None))
    return violations, statements


def inspect_sources(root: Path) -> tuple[list[Violation], list[dict[str, object]], list[dict[str, str]]]:
    violations: list[Violation] = []
    statements: list[dict[str, object]] = []
    sources: list[dict[str, str]] = []
    for path in sorted((root / "src/main/java").rglob("*.java")):
        source = path.read_text(encoding="utf-8")
        package = re.search(r"^package\s+([\w.]+);", source, re.M)
        if package is None:
            violations.append(Violation("SOURCE_PACKAGE", path.as_posix(), "", "production Java source has no package"))
            continue
        owner = package.group(1) + "." + path.stem
        found, sql = source_sql_violations(owner, source)
        violations.extend(found)
        statements.extend(sql)
        sources.append({"class": owner, "path": path.relative_to(root).as_posix(), "sha256": hashlib.sha256(path.read_bytes()).hexdigest()})
    if not sources:
        raise ValueError("no production Java sources were inspected")
    return violations, statements, sources


def migration_violations(root: Path, classes: Path) -> tuple[list[Violation], dict[str, object]]:
    violations: list[Violation] = []
    source = root / V3_SOURCE
    bytecode = classes / V3_CLASS
    values: dict[str, object] = {}
    if source.exists():
        values["sourceSha256"] = hashlib.sha256(source.read_bytes()).hexdigest()
    if bytecode.exists():
        data = bytecode.read_bytes()
        values.update(classSha256=hashlib.sha256(data).hexdigest(), classCrc32=zlib.crc32(data))
    if values.get("sourceSha256") != V3_SOURCE_SHA256:
        violations.append(Violation("IMMUTABLE_MIGRATION", V3_SOURCE, "", "published V3 source fingerprint changed or is missing"))
    if values.get("classSha256") != V3_CLASS_SHA256 or values.get("classCrc32") != V3_CRC32:
        violations.append(Violation("IMMUTABLE_MIGRATION", V3_CLASS, "", "published V3 bytecode/checksum changed or is missing"))
    return violations, values


def inventory_violations(edges: list[Dependency], sources: list[dict[str, str]]) -> list[Violation]:
    compiled = {top_class(edge.source) for edge in edges}
    declared = {source["class"] for source in sources}
    missing = [Violation("CLASS_INVENTORY", name, "", "source class is missing from the inspected compiled graph")
               for name in sorted(declared - compiled)]
    stale = [Violation("CLASS_INVENTORY", name, "", "compiled class has no current production source owner")
             for name in sorted(compiled - declared)]
    return missing + stale


def find_jdeps() -> str:
    java_home = os.environ.get("JAVA_HOME")
    candidate = Path(java_home) / "bin" / ("jdeps.exe" if os.name == "nt" else "jdeps") if java_home else None
    executable = str(candidate) if candidate and candidate.exists() else shutil.which("jdeps")
    if not executable:
        raise ValueError("JDK21 jdeps is required; load tools/java-env.ps1 first")
    version = subprocess.run([executable, "--version"], capture_output=True, text=True, encoding="utf-8", check=False)
    if version.returncode != 0 or not version.stdout.strip().startswith("21."):
        raise ValueError("JDK21 jdeps is required; load tools/java-env.ps1 first")
    return executable


def capture_jdeps(classes: Path, stdout_path: Path) -> tuple[list[Dependency], list[str]]:
    command = [find_jdeps(), "-J-Duser.language=en", "-J-Duser.country=US", "-J-Dfile.encoding=UTF-8",
               "-verbose:class", "-filter:none", "--ignore-missing-deps", str(classes)]
    result = subprocess.run(command, capture_output=True, check=False)
    stdout_path.parent.mkdir(parents=True, exist_ok=True)
    stdout_path.write_bytes(result.stdout)
    stdout_path.with_suffix(".stderr.txt").write_bytes(result.stderr)
    if result.returncode != 0:
        raise ValueError(f"jdeps failed with exit {result.returncode}; raw output retained")
    return parse_jdeps(result.stdout.decode("utf-8")), command


def report_graph(edges: list[Dependency], violations: list[Violation]) -> dict[str, object]:
    class_cycles, package_cycles = cycles(edges)
    for cycle in class_cycles:
        violations.append(Violation("CLASS_CYCLE", cycle[0], " -> ".join(cycle), "nontrivial class SCC"))
    for cycle in package_cycles:
        violations.append(Violation("PACKAGE_CYCLE", cycle[0], " -> ".join(cycle), "nontrivial package SCC"))
    return {"rawDependencies": [asdict(edge) for edge in edges], "topLevelClasses": len({top_class(edge.source) for edge in edges}),
            "classCycles": class_cycles, "packageCycles": package_cycles,
            "normalization": "collapse nested/synthetic $ classes to their declaring top-level class; retain every raw edge"}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--classes", type=Path, default=ROOT / "target/classes")
    parser.add_argument("--root", type=Path, default=ROOT)
    parser.add_argument("--report", type=Path, default=ROOT / "target/architecture.json")
    parser.add_argument("--jdeps-input", type=Path)
    parser.add_argument("--update-domain-map", action="store_true",
                        help="publish the current passing business module graph for the book")
    parser.add_argument("--baseline", action="store_true", help="inspect saved compiled graph only; source SQL is explicitly NOT_RUN")
    arguments = parser.parse_args()
    if arguments.baseline and arguments.update_domain_map:
        parser.error("a historical baseline cannot update the current business map")
    report: dict[str, object] = {"capturedAt": datetime.now(timezone.utc).isoformat(), "mode": "BASELINE" if arguments.baseline else "CURRENT",
                               "verifierSha256": hashlib.sha256(Path(__file__).read_bytes()).hexdigest(),
                               "comparisonMeaning": "compiled dependencies are checked against current rules, including inventory ownership",
                               "blindSpots": ["jdeps cannot resolve reflection/string loading or runtime plugins; Class.forName in project source is rejected",
                                              "SQL guard supports current literal/concatenated SQL, not arbitrary Java data flow or a complete SQL grammar",
                                              "one exact snapshot dynamic SELECT is inspected separately; database grants/real behavior tests remain necessary",
                                              "external framework jars are not recursively scanned; declared project edges are retained even when artifact is not found",
                                              "matching class names does not prove fresh bytecode for an edited method; run Maven verify before this checker",
                                              "package visibility and this verifier are not a JVM/process security boundary"]}
    violations: list[Violation] = []
    try:
        if arguments.jdeps_input:
            if not arguments.baseline:
                raise ValueError("saved --jdeps-input is only a baseline; CURRENT must run real jdeps")
            edges = parse_jdeps(arguments.jdeps_input.read_text(encoding="utf-8"))
            report["graphInput"] = {"path": str(arguments.jdeps_input), "sha256": hashlib.sha256(arguments.jdeps_input.read_bytes()).hexdigest()}
        else:
            if arguments.baseline:
                raise ValueError("baseline requires an already captured --jdeps-input")
            edges, command = capture_jdeps(arguments.classes, arguments.report.with_suffix(".jdeps.txt"))
            report["command"] = command
        violations.extend(dependency_violations(edges))
        report.update(report_graph(edges, violations))
        graph = domain_map(edges, violations)
        report["domainModules"] = graph
        if arguments.baseline:
            report["sourceSql"] = "NOT_RUN: baseline contains only a saved compiled graph"
            report["immutableMigration"] = "NOT_RUN: baseline lacks original source and class files"
        else:
            found, statements, sources = inspect_sources(arguments.root)
            violations.extend(found)
            violations.extend(inventory_violations(edges, sources))
            report.update(sourceSql="EXECUTED", statements=statements, sources=sources)
            immutable, fingerprints = migration_violations(arguments.root, arguments.classes)
            violations.extend(immutable)
            report["immutableMigration"] = fingerprints
            if not violations:
                check_domain_map(arguments.root, graph, arguments.update_domain_map, violations)
    except (OSError, ValueError) as failure:
        violations.append(Violation("VERIFIER_INPUT", "", "", str(failure)))
    report.update(status="FAIL" if violations else ("PARTIAL" if arguments.baseline else "PASS"),
                  violations=[asdict(violation) for violation in violations])
    arguments.report.parent.mkdir(parents=True, exist_ok=True)
    arguments.report.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(f"{report['status']} architecture: {len(violations)} violations; report={arguments.report}")
    if report["status"] != "PASS":
        raise SystemExit(1)


if __name__ == "__main__":
    main()
