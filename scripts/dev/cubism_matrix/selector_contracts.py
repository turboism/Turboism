"""Static bytecode contract verification for externalized Cubism selectors.

Enforces five invariants beyond erased JVM descriptor matching:
1. Generic ``Signature`` parameter element types match the caller contract
   (following 1-hop synthetic static Kotlin bridge methods).
2. Kotlin ``Intrinsics.checkNotNullParameter`` non-null parameter checks
   present in target bytecode are explicitly declared in the contract config.
3. Methods marked ``nonModal: true`` must not reference ``SceneImportSettingUI``
   or ``UUOption`` directly or through same-class helper invocations.
4. Methods declaring ``descriptorPrefix`` must have a JVM method descriptor
   starting with that exact parameter-list prefix.
5. Methods declaring ``tableSwitchParamBounds`` must have matching
   ``iload <param>; tableswitch [low..high]`` dispatch bounds in bytecode.
"""

from __future__ import annotations

import json
from collections import deque
from pathlib import Path

try:
    from .bytecode import JarIndex, extract_generic_param_element_types
except ImportError:
    from bytecode import JarIndex, extract_generic_param_element_types  # type: ignore[no-redef]

CONTRACT_FORMAT = "turboism.cubism-selector-contracts/v1"
FORBIDDEN_MODAL_UI_MARKERS = (
    "SceneImportSettingUI",
    "com/live2d/util/UUOption",
    "/UUOption",
)


def load_selector_contracts(path: Path) -> tuple[dict[str, dict], list[str]]:
    """Load and validate ``compatibility/cubism/selector-contracts.json``."""
    if not path.is_file():
        return {}, [f"missing selector contract manifest: {path}"]
    try:
        doc = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        return {}, [f"{path}: invalid JSON: {exc}"]
    if not isinstance(doc, dict) or doc.get("format") != CONTRACT_FORMAT:
        return {}, [f"{path}: format must be {CONTRACT_FORMAT!r}"]
    entries = doc.get("contracts")
    if not isinstance(entries, dict):
        return {}, [f"{path}: 'contracts' object is required"]
    errors: list[str] = []
    parsed: dict[str, dict] = {}
    for alias, entry in entries.items():
        if not isinstance(alias, str) or not alias or not isinstance(entry, dict):
            errors.append(f"{path}: malformed contract entry for {alias!r}")
            continue
        generic_params = entry.get("genericParamElementTypes")
        if generic_params is not None and (
            not isinstance(generic_params, dict)
            or not all(
                isinstance(k, str) and k.isdigit() and isinstance(v, str) and v
                for k, v in generic_params.items()
            )
        ):
            errors.append(
                f"{path}: {alias}: 'genericParamElementTypes' must map digit strings to internal class names"
            )
            continue
        non_null = entry.get("nonNullParamIndices")
        if non_null is not None and (
            not isinstance(non_null, list)
            or not all(isinstance(idx, int) and idx >= 0 for idx in non_null)
        ):
            errors.append(
                f"{path}: {alias}: 'nonNullParamIndices' must be a list of non-negative integers"
            )
            continue
        non_modal = entry.get("nonModal")
        if non_modal is not None and not isinstance(non_modal, bool):
            errors.append(f"{path}: {alias}: 'nonModal' must be a boolean")
            continue
        desc_prefix = entry.get("descriptorPrefix")
        if desc_prefix is not None and (not isinstance(desc_prefix, str) or not desc_prefix):
            errors.append(f"{path}: {alias}: 'descriptorPrefix' must be a non-empty string")
            continue
        switch_bounds = entry.get("tableSwitchParamBounds")
        if switch_bounds is not None and (
            not isinstance(switch_bounds, dict)
            or not all(
                isinstance(k, str)
                and k.isdigit()
                and isinstance(v, list)
                and len(v) == 2
                and isinstance(v[0], int)
                and not isinstance(v[0], bool)
                and isinstance(v[1], int)
                and not isinstance(v[1], bool)
                and v[0] <= v[1]
                for k, v in switch_bounds.items()
            )
        ):
            errors.append(
                f"{path}: {alias}: 'tableSwitchParamBounds' must map digit strings to [low, high] integer bounds"
            )
            continue
        parsed[alias] = entry
    return parsed, errors


def _effective_generic_param_elements(
    class_meta: dict, owner: str, method_name: str, descriptor: str
) -> dict[int, str]:
    """Return generic parameter element types, following 1-hop static bridge delegation."""
    method = class_meta["methods"].get((method_name, descriptor))
    if method is None:
        return {}
    direct = extract_generic_param_element_types(method["signature"])
    if direct:
        return direct
    is_static = bool(method["access"] & 0x0008)
    if is_static and len(method["invoked"]) == 1:
        op, tgt_owner, tgt_name, tgt_desc = method["invoked"][0]
        if op in (0xB6, 0xB7) and tgt_owner == owner:
            target = class_meta["methods"].get((tgt_name, tgt_desc))
            if target is not None:
                delegated = extract_generic_param_element_types(target["signature"])
                # Static bridge param 0 is receiver `this` of the instance target.
                return {idx + 1: elem for idx, elem in delegated.items()}
    return {}


def _reachable_same_class_owners(
    class_meta: dict, owner: str, method_name: str, descriptor: str
) -> set[str]:
    """Collect all class internal names referenced by a method and its same-class call chain."""
    visited: set[tuple[str, str]] = set()
    queue: deque[tuple[str, str]] = deque([(method_name, descriptor)])
    owners: set[str] = set()
    methods = class_meta["methods"]
    while queue:
        key = queue.popleft()
        if key in visited:
            continue
        visited.add(key)
        method = methods.get(key)
        if method is None:
            continue
        owners.update(method["referencedOwners"])
        for _op, tgt_owner, tgt_name, tgt_desc in method["invoked"]:
            if tgt_owner == owner and (tgt_name, tgt_desc) not in visited:
                queue.append((tgt_name, tgt_desc))
    return owners


def _is_forbidden_modal_owner(owner_internal_name: str) -> bool:
    return any(
        owner_internal_name == marker
        or owner_internal_name.endswith(marker)
        or marker in owner_internal_name
        for marker in FORBIDDEN_MODAL_UI_MARKERS
    )


def verify_selector_contract(
    jar: JarIndex,
    selector: dict,
    contract: dict,
    *,
    context_label: str = "",
) -> list[str]:
    """Verify one selector against its bytecode contract on a single JAR."""
    alias = selector.get("alias", "<unknown>")
    prefix = f"{context_label}: " if context_label else ""
    if selector.get("kind") not in ("method", "constructor"):
        return [f"{prefix}selector {alias!r} contract applies only to method/constructor selectors"]
    owner = selector["ownerInternalName"]
    member = selector["memberName"]
    descriptor = selector["descriptor"]
    class_meta = jar.contract_metadata(owner)
    if class_meta is None:
        return [f"{prefix}selector {alias!r}: unable to parse class {owner}"]
    method = class_meta["methods"].get((member, descriptor))
    if method is None:
        return [f"{prefix}selector {alias!r}: method {owner}.{member}{descriptor} not found"]

    failures: list[str] = []

    # 1. Generic Signature parameter element types
    declared_generic = {
        int(k): v for k, v in (contract.get("genericParamElementTypes") or {}).items()
    }
    actual_generic = _effective_generic_param_elements(class_meta, owner, member, descriptor)
    for param_idx, expected_elem in sorted(declared_generic.items()):
        actual_elem = actual_generic.get(param_idx)
        if actual_elem != expected_elem:
            failures.append(
                f"{prefix}selector {alias!r} generic param[{param_idx}] element mismatch: "
                f"expected {expected_elem!r}, actual {actual_elem!r}"
            )
    for param_idx, actual_elem in sorted(actual_generic.items()):
        if param_idx not in declared_generic:
            failures.append(
                f"{prefix}selector {alias!r} has undeclared generic param[{param_idx}] "
                f"element type {actual_elem!r} in JVM Signature"
            )

    # 2. Kotlin Intrinsics.checkNotNullParameter non-null parameters
    declared_non_null = sorted(set(contract.get("nonNullParamIndices") or ()))
    actual_non_null = method["nonNullParams"]
    if declared_non_null != actual_non_null:
        failures.append(
            f"{prefix}selector {alias!r} Kotlin non-null parameter mismatch: "
            f"declared {declared_non_null}, bytecode Intrinsics.checkNotNullParameter checks {actual_non_null}"
        )

    # 3. Non-modal command prohibition on SceneImportSettingUI / UUOption
    if contract.get("nonModal"):
        if contract.get("nonModalDirectOnly"):
            referenced = set(method["referencedOwners"])
            is_static = bool(method["access"] & 0x0008)
            if is_static and len(method["invoked"]) == 1:
                op, tgt_owner, tgt_name, tgt_desc = method["invoked"][0]
                if op in (0xB6, 0xB7) and tgt_owner == owner:
                    target = class_meta["methods"].get((tgt_name, tgt_desc))
                    if target is not None:
                        referenced.update(target["referencedOwners"])
        else:
            referenced = _reachable_same_class_owners(class_meta, owner, member, descriptor)
        forbidden = sorted(o for o in referenced if _is_forbidden_modal_owner(o))
        if forbidden:
            failures.append(
                f"{prefix}non-modal selector {alias!r} call chain references forbidden modal UI "
                f"class(es): {', '.join(forbidden)}"
            )

    # 4. Exact method descriptor prefix (guards parameter list / ordering across releases)
    expected_desc_prefix = contract.get("descriptorPrefix")
    if expected_desc_prefix is not None and not descriptor.startswith(expected_desc_prefix):
        failures.append(
            f"{prefix}selector {alias!r} descriptor prefix mismatch: "
            f"expected prefix {expected_desc_prefix!r}, actual {descriptor!r}"
        )

    # 5. Bytecode tableswitch dispatch bounds on integer mode parameters
    declared_switch_bounds = {
        int(k): [v[0], v[1]] for k, v in (contract.get("tableSwitchParamBounds") or {}).items()
    }
    if declared_switch_bounds:
        actual_switch_bounds = method.get("tableSwitchParamBounds") or {}
        for param_idx, expected_bounds in sorted(declared_switch_bounds.items()):
            actual_bounds = actual_switch_bounds.get(param_idx)
            if actual_bounds != expected_bounds:
                failures.append(
                    f"{prefix}selector {alias!r} tableswitch param[{param_idx}] bounds mismatch: "
                    f"expected {expected_bounds!r}, actual {actual_bounds!r}"
                )

    return failures


def verify_record_selector_contracts(
    jar: JarIndex,
    selectors: list[dict],
    contracts: dict[str, dict],
    *,
    context_label: str = "",
) -> list[str]:
    """Verify every selector in a record that has a contract entry."""
    failures: list[str] = []
    for selector in selectors:
        alias = selector.get("alias")
        if alias in contracts:
            failures.extend(
                verify_selector_contract(
                    jar, selector, contracts[alias], context_label=context_label
                )
            )
    return failures
