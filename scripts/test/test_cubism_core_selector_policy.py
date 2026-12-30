#!/usr/bin/env python3
"""Offline gate for generated Cubism Core selector contracts."""

from __future__ import annotations

import copy
import sys
from collections.abc import Callable
from pathlib import Path
from typing import Any

_SCRIPTS_DIR = str(Path(__file__).resolve().parents[1])
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)
from turboism_dev.paths import repo_root

ROOT = repo_root()

from cubism_core_api import InventoryError
from cubism_core_selector_policy import (  # noqa: E402
    classify_selector_roster,
    compact_json,
    load_json,
    load_packs,
    load_records,
    normalize_policy,
    render_java,
    validate_policy,
)

POLICY = ROOT / "compatibility/cubism/core-api/policy/cubism-core-selector-policy.json"
PACK_DIR = ROOT / "build/generated/draft/mapping-packs"
PACK_51 = PACK_DIR / "cubism-5.1.03-core-model-read.json"
PACK_52 = PACK_DIR / "cubism-5.2.03-core-model-read.json"
PACK_53 = PACK_DIR / "cubism-5.3.02-core-model-read.json"


def require(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)


def expect_invalid(fragment: str, operation: Callable[[], Any]) -> None:
    try:
        operation()
    except InventoryError as exc:
        require(
            fragment in str(exc),
            f"expected error containing {fragment!r}, got {exc!r}",
        )
        return
    raise AssertionError(f"expected InventoryError containing {fragment!r}")


def selector(roster: list[dict[str, Any]], constant: str) -> dict[str, Any]:
    matches = [entry for entry in roster if entry["constant"] == constant]
    require(len(matches) == 1, f"expected one selector {constant}")
    return matches[0]


PACK_534 = PACK_DIR / "cubism-5.3.04-core-model-read.json"

ALL_PACKS = sorted(PACK_DIR.glob("cubism-*-core-model-read.json"))
ALL_VERSIONS = [
    pack.name.removeprefix("cubism-").removesuffix("-core-model-read.json") for pack in ALL_PACKS
]


def main() -> int:
    policy = load_json(POLICY)
    packs = load_packs(ALL_PACKS)
    require(len(packs) == 21, "the Core matrix must cover all reviewed versions")
    record_policy, record_roster = validate_policy(
        policy, load_records(ROOT / "build/generated/verification")
    )
    validated, roster = validate_policy(policy, packs)
    require(
        render_java(record_policy, record_roster) == render_java(validated, roster),
        "Core record and pack projections must generate byte-identical Java",
    )

    require(len(roster) == 108, "selector count drifted")
    require(
        validated["summary"]["selectorRosterSha256"]
        == "fde0afd28b01c2deae26203587fa35d22e3a1a0504ba23198ad1f6115e9c82a0",
        "selector roster digest drifted",
    )
    require(
        validated["summary"]["versions"]
        == {
            version: {
                "entryCount": 62 if version < "5.2.00" else (92 if version < "5.3.00" else 107)
            }
            for version in ALL_VERSIONS
        },
        "selector profile counts drifted",
    )

    repeat = selector(roster, "PARAMETERS_GET_REPEATS")
    require(
        repeat["alias"] == "cubism.core.parameters.repeats"
        and repeat["profiles"] == ["5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"]
        and repeat["descriptor"] == "()[Z",
        "5.3-only repeat selector drifted",
    )
    render_orders = selector(roster, "MODEL_GET_RENDER_ORDERS")
    require(
        render_orders["alias"] == "cubism.core.model.get-render-orders"
        and render_orders["profiles"]
        == ["5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"]
        and render_orders["descriptor"] == "()[I",
        "5.3-only model render-order selector drifted",
    )
    offscreen = selector(roster, "MODEL_GET_OFFSCREEN_RENDERING")
    require(
        offscreen["alias"] == "cubism.core.model.get-offscreen-rendering"
        and offscreen["role"] == "STRUCTURAL"
        and offscreen["profiles"]
        == ["5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"],
        "5.3-only offscreen rendering selector drifted",
    )
    partial_update = selector(roster, "MODEL_PARTIAL_UPDATE")
    require(
        partial_update["alias"] == "cubism.core.model.partial-update"
        and partial_update["role"] == "OWNED_MOC"
        and partial_update["profiles"]
        == [
            "5.2.00",
            "5.2.01",
            "5.2.02",
            "5.2.03",
            "5.3.00",
            "5.3.01",
            "5.3.02",
            "5.3.03",
            "5.3.04",
            "5.3.05",
        ],
        "5.2+ partial update selector drifted",
    )
    version = selector(roster, "GET_VERSION")
    require(
        version["role"] == "VERSION_PROBE" and version["profiles"] == ALL_VERSIONS,
        "version probe selector drifted",
    )
    require(
        sum(entry["role"] == "VERSION_PROBE" for entry in roster) == 9,
        "version probe selector count drifted",
    )

    normalized = normalize_policy(policy, packs)
    require(
        POLICY.read_text(encoding="utf-8") == compact_json(normalized),
        "tracked selector policy has drifted from deterministic normalization",
    )

    reversed_packs = load_packs(list(reversed(ALL_PACKS)))
    reversed_policy, reversed_roster = validate_policy(policy, reversed_packs)
    generated = render_java(validated, roster)
    require(
        generated == render_java(reversed_policy, reversed_roster),
        "selector contract generation depends on pack argument ordering",
    )
    require(
        "public final class CorePublicApiSelectorContract" in generated,
        "generated selector contract lost its public class",
    )
    require(
        "public static final String PARAMETERS_GET_REPEATS" in generated,
        "generated selector contract lost repeat selector",
    )
    require(
        "structuralMethodAliasesFor" in generated
        and "STRUCTURAL_METHOD_ALIASES_5_2" in generated
        and "STRUCTURAL_METHOD_ALIASES_5_3_02" in generated,
        "generated selector contract lost structural call-site metadata",
    )
    require(
        validated["summary"]["selectorRosterSha256"] in generated,
        "generated selector contract lost roster binding",
    )
    require(
        "import com.live2d." not in generated
        and "java.lang.reflect" not in generated
        and "MethodHandle" not in generated,
        "generated selector contract leaked Core/reflection types",
    )

    mutation = copy.deepcopy(policy)
    mutation["summary"]["selectorRosterSha256"] = "0" * 64
    expect_invalid(
        "summary/roster digest mismatch",
        lambda: validate_policy(mutation, packs),
    )

    mutation = copy.deepcopy(policy)
    mutation["selectors"] = mutation["selectors"][:-1]
    expect_invalid(
        "alias mismatch",
        lambda: validate_policy(mutation, packs),
    )

    mutation = copy.deepcopy(policy)
    mutation["selectors"][0]["constant"] = mutation["selectors"][1]["constant"]
    expect_invalid(
        "duplicate selector constant",
        lambda: validate_policy(mutation, packs),
    )

    mutation = copy.deepcopy(policy)
    target = next(
        entry for entry in mutation["selectors"] if entry["constant"] == "PARAMETERS_GET_REPEATS"
    )
    target["profiles"] = ["5.2.03", "5.3.02"]
    expect_invalid(
        "profile coverage mismatch",
        lambda: validate_policy(mutation, packs),
    )

    pack_mutation = copy.deepcopy(load_json(PACK_52))
    pack_mutation["entries"] = pack_mutation["entries"][:-1]
    mutated_packs = dict(packs)
    mutated_packs["5.2.03"] = classify_pack(pack_mutation)
    expect_invalid(
        "profile coverage mismatch",
        lambda: classify_selector_roster(policy, mutated_packs),
    )

    print("PASS: Cubism Core selector policy (108 selectors, 21 profiles, roster fde0afd2)")
    return 0


def classify_pack(document: dict[str, Any]) -> dict[str, dict[str, Any]]:
    aliases: dict[str, dict[str, Any]] = {}
    for entry in document["entries"]:
        aliases[entry["name"]] = entry
    return aliases


if __name__ == "__main__":
    raise SystemExit(main())
