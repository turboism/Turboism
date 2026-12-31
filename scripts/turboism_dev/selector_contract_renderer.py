"""Template-free Java source renderer for ``*SelectorContract`` classes.

Replaces handwritten ``*SelectorContract.java`` templates under
``dev/turboism/mapping/verification/selector/`` with data-driven code
generation backed by structured JSON descriptors under
``scripts/verification-sources/selector-contracts/``.
"""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any

from turboism_dev.manifest_render_support import (
    ManifestRenderError,
    java_str,
    require_str,
    set_of_expr,
    set_of_raw_expr,
)

SELECTOR_CONTRACTS_FORMAT = "turboism.selector-contracts/v1"
SELECTOR_PACKAGE = "dev.turboism.mapping.verification.selector"
SELECTOR_PACKAGE_DIR = "dev/turboism/mapping/verification/selector"


def selector_contract_relpath(contract: dict[str, Any]) -> str:
    """Return the generated Java relative path for a selector contract descriptor."""
    class_name = require_str(contract, "className", "selector-contract")
    return f"{SELECTOR_PACKAGE_DIR}/{class_name}.java"


def load_selector_contracts(path: Path) -> list[dict[str, Any]]:
    """Load and validate a ``turboism.selector-contracts/v1`` JSON descriptor file."""
    data = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(data, dict):
        raise ManifestRenderError(f"{path}: expected JSON object")
    if data.get("format") != SELECTOR_CONTRACTS_FORMAT:
        raise ManifestRenderError(
            f"{path}: expected format {SELECTOR_CONTRACTS_FORMAT!r}, got {data.get('format')!r}"
        )
    contracts = data.get("contracts")
    if not isinstance(contracts, list) or not all(isinstance(c, dict) for c in contracts):
        raise ManifestRenderError(f"{path}: 'contracts' must be a list of JSON objects")
    return contracts


def _render_items_set(
    items: list[dict[str, Any]], context: str, indent: str = "            "
) -> str:
    """Render a ``Set.of(...)`` expression from mixed literal/reference item dicts."""
    raw: list[str] = []
    for idx, item in enumerate(items):
        if not isinstance(item, dict):
            raise ManifestRenderError(f"{context}.items[{idx}]: expected object")
        if "value" in item:
            val = item["value"]
            if not isinstance(val, str):
                raise ManifestRenderError(f"{context}.items[{idx}]: value must be string")
            raw.append(java_str(val))
        elif "ref" in item:
            ref = item["ref"]
            if not isinstance(ref, str) or not ref:
                raise ManifestRenderError(f"{context}.items[{idx}]: ref must be non-empty string")
            raw.append(ref)
        else:
            raise ManifestRenderError(f"{context}.items[{idx}]: requires 'value' or 'ref'")
    return set_of_raw_expr(raw, indent=indent)


def _render_set_operand(
    operand: dict[str, Any], context: str, indent: str = "                "
) -> str:
    """Render a single operand inside a ``union`` or ``difference`` set expression."""
    if not isinstance(operand, dict):
        raise ManifestRenderError(f"{context}: operand must be a JSON object")
    if "ref" in operand:
        return require_str(operand, "ref", context)
    if "values" in operand:
        vals = operand["values"]
        if not isinstance(vals, list) or not all(isinstance(v, str) for v in vals):
            raise ManifestRenderError(f"{context}: values must be a list of strings")
        return set_of_expr(vals, indent=indent)
    if "items" in operand:
        items = operand["items"]
        if not isinstance(items, list):
            raise ManifestRenderError(f"{context}: items must be a list")
        return _render_items_set(items, context, indent=indent)
    raise ManifestRenderError(f"{context}: operand requires 'ref', 'values', or 'items'")


def _render_reviewed_versions_expr(rv: dict[str, Any], context: str) -> str:
    """Render a ``ReviewedVersions.since(...)`` or ``ReviewedVersions.between(...)`` expression."""
    op = require_str(rv, "op", context)
    if op == "since":
        from_v = require_str(rv, "from", context)
        return f"ReviewedVersions.since({java_str(from_v)})"
    if op == "between":
        from_v = require_str(rv, "from", context)
        to_v = require_str(rv, "to", context)
        return f"ReviewedVersions.between({java_str(from_v)}, {java_str(to_v)})"
    raise ManifestRenderError(f"{context}: unsupported reviewedVersions op {op!r}")


def _render_constant_expr(const: dict[str, Any], context: str) -> str:
    """Render the Java initializer expression for one selector-contract constant."""
    ctype = require_str(const, "type", context)
    if ctype == "String":
        if "value" in const:
            val = const["value"]
            if not isinstance(val, str):
                raise ManifestRenderError(f"{context}: String value must be a string")
            return java_str(val)
        if "ref" in const:
            return require_str(const, "ref", context)
        raise ManifestRenderError(f"{context}: String constant requires 'value' or 'ref'")

    if ctype == "Set<String>":
        if "values" in const:
            vals = const["values"]
            if not isinstance(vals, list) or not all(isinstance(v, str) for v in vals):
                raise ManifestRenderError(f"{context}: values must be a list of strings")
            return set_of_expr(vals)
        if "items" in const:
            items = const["items"]
            if not isinstance(items, list):
                raise ManifestRenderError(f"{context}: items must be a list")
            return _render_items_set(items, context)
        if "reviewedVersions" in const:
            rv = const["reviewedVersions"]
            if not isinstance(rv, dict):
                raise ManifestRenderError(f"{context}: reviewedVersions must be an object")
            return _render_reviewed_versions_expr(rv, f"{context}.reviewedVersions")
        if "ref" in const:
            return require_str(const, "ref", context)
        if "union" in const:
            parts = const["union"]
            if not isinstance(parts, list) or not parts:
                raise ManifestRenderError(f"{context}: union must be a non-empty list")
            rendered = [
                _render_set_operand(part, f"{context}.union[{idx}]")
                for idx, part in enumerate(parts)
            ]
            if len(rendered) == 1:
                return f"unionAll({rendered[0]})"
            joined = ",\n            ".join(rendered)
            return f"unionAll(\n            {joined})"
        if "difference" in const:
            diff = const["difference"]
            if not isinstance(diff, dict):
                raise ManifestRenderError(f"{context}: difference must be an object")
            base_expr = _render_set_operand(diff.get("base"), f"{context}.difference.base")
            excl_expr = _render_set_operand(diff.get("exclude"), f"{context}.difference.exclude")
            return f"difference({base_expr}, {excl_expr})"
        raise ManifestRenderError(
            f"{context}: Set<String> constant requires 'values', 'items', 'reviewedVersions', 'ref', 'union', or 'difference'"
        )

    raise ManifestRenderError(f"{context}: unsupported constant type {ctype!r}")


def render_selector_contract(contract: dict[str, Any]) -> str:
    """Render one ``*SelectorContract.java`` source file from its JSON descriptor."""
    class_name = require_str(contract, "className", "selector-contract")
    constants = contract.get("constants")
    if not isinstance(constants, list):
        raise ManifestRenderError(f"{class_name}: 'constants' must be a list")
    javadoc = contract.get("javadoc") or f"Selector contract for {class_name}."

    uses_reviewed = any(isinstance(c, dict) and "reviewedVersions" in c for c in constants)
    uses_union = any(isinstance(c, dict) and "union" in c for c in constants)
    uses_difference = any(isinstance(c, dict) and "difference" in c for c in constants)
    uses_set = any(isinstance(c, dict) and c.get("type") == "Set<String>" for c in constants)

    imports: list[str] = []
    if uses_reviewed:
        imports.append("import dev.turboism.internal.ReviewedVersions;")
    if uses_union or uses_difference:
        imports.append("import java.util.HashSet;")
    if uses_set:
        imports.append("import java.util.Set;")

    lines: list[str] = [f"package {SELECTOR_PACKAGE};", ""]
    if imports:
        lines.extend(imports)
        lines.append("")
    lines.extend([f"/** {javadoc} */", f"public final class {class_name} {{", ""])

    for idx, const in enumerate(constants):
        if not isinstance(const, dict):
            raise ManifestRenderError(f"{class_name}.constants[{idx}]: expected object")
        cname = require_str(const, "name", f"{class_name}.constants[{idx}]")
        ctype = require_str(const, "type", f"{class_name}.{cname}")
        vis = const.get("visibility", "public")
        if vis not in ("public", "private", "package"):
            raise ManifestRenderError(f"{class_name}.{cname}: invalid visibility {vis!r}")
        expr = _render_constant_expr(const, f"{class_name}.{cname}")
        if vis == "public":
            doc = const.get("javadoc") or f"Selector contract constant {{@code {cname}}}."
            lines.append(f"    /** {doc} */")
            lines.append(f"    public static final {ctype} {cname} = {expr};")
        elif vis == "private":
            lines.append(f"    private static final {ctype} {cname} = {expr};")
        else:
            lines.append(f"    static final {ctype} {cname} = {expr};")
        lines.append("")

    if uses_union:
        lines.extend(
            [
                "    @SafeVarargs",
                "    private static Set<String> unionAll(final Set<String>... sets) {",
                "        final HashSet<String> merged = new HashSet<>();",
                "        for (final Set<String> set : sets) {",
                "            merged.addAll(set);",
                "        }",
                "        return Set.copyOf(merged);",
                "    }",
                "",
            ]
        )

    if uses_difference:
        lines.extend(
            [
                "    private static Set<String> difference(",
                "            final Set<String> base, final Set<String> excluded) {",
                "        final HashSet<String> values = new HashSet<>(base);",
                "        values.removeAll(excluded);",
                "        return Set.copyOf(values);",
                "    }",
                "",
            ]
        )

    lines.extend([f"    private {class_name}() {{}}", "}", ""])
    return "\n".join(lines)
