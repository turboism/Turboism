"""Repository artifact, contract, and metadata extraction."""

from __future__ import annotations

import json
import re
from pathlib import Path

from preview.reviewed_host_artifacts import load_releases
from turboism_dev import class_pins
from turboism_dev.family_records import resolve_family_records
from turboism_dev.java_source import strip_java_noise as _strip_java
from turboism_dev.json_io import read_json
from turboism_dev.versions import cubism_version_key as version_key
from turboism_dev.versions import reviewed_range_versions

from .constants import (
    ANNOTATION_RE,
    CAMPAIGN_JOBS,
    CAPABILITY_CONSTANT_RE,
    COMMAND_ENUMS,
    ENUM_ENTRY_RE,
    FAMILIES_DIR,
    FQCN_REF_RE,
    IMPORT_RE,
    MEMBER_RE,
    MONOTONICITY_EXCEPTIONS,
    OFFICIAL_TIMELINE,
    PACKAGE_RE,
    PLUGIN_DESCRIPTOR,
    QUOTED_VERSIONS_RE,
    REVIEWED_HOST_ARTIFACTS,
    RUNTIME_MAIN,
    SDK_BOUNDARY_CAPABILITIES,
    SDK_IMPORT_RE,
    SDK_MAIN,
    SUPPORTED_SET_RE,
    TARGET_CLASS_LOAD_RE,
    TARGET_CLASSES_DIR,
    TEMPLATES_DIR,
    TYPE_DECL_RE,
    VERIFICATION_DIR,
    VERSION_BOUNDARIES,
    VERSION_RE,
)


def load_reviewed_versions(root: Path) -> list[str]:
    """Return the ordered list of reviewed Cubism Editor versions from the host artifact catalog."""
    return [r["version"] for r in load_releases(root / REVIEWED_HOST_ARTIFACTS)]


def load_families(root: Path) -> tuple[dict[str, list[str]], dict[str, str]]:
    """Return (family -> record basenames, record basename -> family)."""
    families: dict[str, list[str]] = {}
    record_family: dict[str, str] = {}
    for path in sorted((root / FAMILIES_DIR).glob("*.json")):
        doc = read_json(path)
        family = doc.get("family")
        if not family or family == "compatibility-catalog":
            continue
        records = resolve_family_records(doc, root=root)
        families[family] = records
        for record in records:
            record_family[record] = family
    return families, record_family


def load_capabilities(root: Path) -> dict[str, dict]:
    """capability id -> {verified: {version: status}, records, families}."""
    caps: dict[str, dict] = {}
    _, record_family = load_families(root)
    for path in sorted((root / VERIFICATION_DIR).glob("*.json")):
        doc = read_json(path)
        version = doc.get("cubismVersion")
        status = doc.get("status")
        family = record_family.get(path.name)
        for cap in doc.get("capabilityIds", []):
            entry = caps.setdefault(cap, {"verified": {}, "records": {}, "families": set()})
            entry["verified"][version] = status
            entry["records"][version] = path.name
            if family:
                entry["families"].add(family)
    for entry in caps.values():
        entry["families"] = sorted(entry["families"])
    return caps


def load_verified_selector_versions(root: Path) -> dict[str, set[str]]:
    """Exact versions with a VERIFIED_STATIC record and selector for each alias."""
    aliases: dict[str, set[str]] = {}
    for path in sorted((root / VERIFICATION_DIR).glob("*.json")):
        doc = read_json(path)
        if doc.get("status") != "VERIFIED_STATIC":
            continue
        for selector in doc.get("selectors", []):
            if selector.get("status") == "VERIFIED_STATIC":
                aliases.setdefault(selector["alias"], set()).add(doc["cubismVersion"])
    return aliases


def _resolve_table_supported_versions(
    root: Path, text: str, body: str, reviewed: list[str]
) -> set[str]:
    match = re.search(
        r"(?:TargetClassTable|ReviewedResourceTable|HostTableVersions)\.supportedVersions\(\s*"
        r'(?:"([\w.-]+)"|(\w+))'
        r'(?:\s*,\s*(?:"([\w.-]+)"|(\w+)))?\s*\)',
        body,
    )
    if not match:
        return set()
    consts = dict(STRING_CONST_RE.findall(text))
    table_name = match.group(1) or consts.get(match.group(2))
    if not table_name:
        return set()
    since_id = match.group(3) or (consts.get(match.group(4)) if match.group(4) else None)
    if table_name == "host-symbols":
        table_path = root / "runtime/src/main/resources/dev/turboism/mapping/host-symbols.json"
    else:
        table_path = (
            root
            / "runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes"
            / f"{table_name}.json"
        )
    if not table_path.is_file():
        return set()
    doc = json.loads(table_path.read_text(encoding="utf-8"))
    if since_id:
        since = doc.get("values", {}).get("default", {}).get(since_id)
    else:
        since = doc.get("supportedSince")
    if not since:
        return set(reviewed)
    ordered = sorted(reviewed, key=version_key)
    return {v for v in ordered if version_key(v) >= version_key(since)}


def _extract_supported_versions(root: Path, text: str, body: str, reviewed: list[str]) -> list[str]:
    if "supportedVersions(" in body:
        versions = _resolve_table_supported_versions(root, text, body, reviewed)
    elif "ReviewedVersions." in body:
        versions = reviewed_range_versions(body, set(reviewed))
    else:
        versions = set(QUOTED_VERSIONS_RE.findall(body))
    return sorted(versions, key=version_key)


def load_contract_gates(root: Path) -> dict[str, list[dict]]:
    """capability id -> narrowing version sets from selector contracts.

    Only contracts that declare their capability id as a literal in the same
    file count: contracts that *reference* another contract's capability
    constant are variant/reduced forms (for example the no-alpha-composition
    inspector contract) and never narrow the base capability.
    """
    gates: dict[str, list[dict]] = {}
    reviewed = load_reviewed_versions(root)
    for base in (TEMPLATES_DIR, RUNTIME_MAIN):
        base_dir = root / base
        if not base_dir.is_dir():
            continue
        for path in sorted(base_dir.rglob("*.java")):
            text = path.read_text(encoding="utf-8")
            cap_ids = set(CAPABILITY_CONSTANT_RE.findall(text))
            if not cap_ids:
                continue
            rel = path.relative_to(root).as_posix()
            for symbol, body in SUPPORTED_SET_RE.findall(text):
                versions = _extract_supported_versions(root, text, body, reviewed)
                if not versions:
                    continue
                for cap in cap_ids:
                    gates.setdefault(cap, []).append(
                        {"source": f"{rel}:{symbol}", "versions": versions}
                    )
    sc_dir = root / "scripts/verification-sources/selector-contracts"
    if sc_dir.is_dir():
        reviewed_set = set(reviewed)
        for path in sorted(sc_dir.glob("*.json")):
            doc = read_json(path)
            rel = path.relative_to(root).as_posix()
            for contract in doc.get("contracts") or ():
                if not isinstance(contract, dict):
                    continue
                class_name = contract.get("className", "")
                constants = contract.get("constants") or ()
                cap_ids = {
                    c["value"]
                    for c in constants
                    if isinstance(c, dict)
                    and c.get("type") == "String"
                    and isinstance(c.get("value"), str)
                    and re.fullmatch(r"(?:[A-Z0-9_]*_)?CAPABILITY_ID", c.get("name", ""))
                }
                if not cap_ids:
                    continue
                for c in constants:
                    if not isinstance(c, dict) or c.get("type") != "Set<String>":
                        continue
                    cname = c.get("name", "")
                    if not re.fullmatch(r"(?:[A-Z0-9_]*_)?SUPPORTED_VERSIONS", cname):
                        continue
                    versions = []
                    if isinstance(c.get("reviewedVersions"), dict):
                        rv = c["reviewedVersions"]
                        op = rv.get("op")
                        if op == "since" and isinstance(rv.get("from"), str):
                            body = f'ReviewedVersions.since("{rv["from"]}")'
                            versions = sorted(
                                reviewed_range_versions(body, reviewed_set), key=version_key
                            )
                        elif (
                            op == "between"
                            and isinstance(rv.get("from"), str)
                            and isinstance(rv.get("to"), str)
                        ):
                            body = f'ReviewedVersions.between("{rv["from"]}", "{rv["to"]}")'
                            versions = sorted(
                                reviewed_range_versions(body, reviewed_set), key=version_key
                            )
                    elif isinstance(c.get("values"), list):
                        versions = sorted(
                            {
                                v
                                for v in c["values"]
                                if isinstance(v, str) and VERSION_RE.fullmatch(v)
                            },
                            key=version_key,
                        )
                    if not versions:
                        continue
                    for cap in cap_ids:
                        gates.setdefault(cap, []).append(
                            {"source": f"{rel}:{class_name}.{cname}", "versions": versions}
                        )
    return gates


SDK_BOUNDARY_CAPABILITIES_FORMAT = "turboism.sdk-boundary-capabilities/v1"
SDK_BOUNDARY_CAPABILITIES_SCHEMA_VERSION = 1


def _require_non_empty_str(value: object, context: str) -> str:
    if not isinstance(value, str) or not value.strip():
        raise ValueError(f"{context} must be a non-empty string")
    return value


def _require_str_list(value: object, context: str, *, allow_empty: bool = False) -> list[str]:
    if not isinstance(value, list):
        raise ValueError(f"{context} must be a JSON list")
    if not allow_empty and not value:
        raise ValueError(f"{context} must not be empty")
    result: list[str] = []
    for idx, item in enumerate(value):
        result.append(_require_non_empty_str(item, f"{context}[{idx}]"))
    return sorted(set(result))


def load_sdk_boundary_capabilities(root: Path) -> dict:
    """Load and validate the shared SDK boundary capability JSON contract."""
    path = root / SDK_BOUNDARY_CAPABILITIES
    if not path.is_file():
        raise FileNotFoundError(f"SDK boundary capability contract is missing: {path}")
    doc = read_json(path)
    if not isinstance(doc, dict):
        raise ValueError(f"SDK boundary capability contract root must be a JSON object: {path}")
    fmt = doc.get("format")
    if fmt != SDK_BOUNDARY_CAPABILITIES_FORMAT:
        raise ValueError(
            f"Unsupported SDK boundary capability contract format {fmt!r} in {path} "
            f"(expected {SDK_BOUNDARY_CAPABILITIES_FORMAT!r})"
        )
    schema_version = doc.get("schemaVersion")
    if schema_version != SDK_BOUNDARY_CAPABILITIES_SCHEMA_VERSION:
        raise ValueError(
            f"Unsupported SDK boundary capability contract schemaVersion {schema_version!r} in {path}"
        )

    raw_required = doc.get("requiredCapabilities")
    if not isinstance(raw_required, dict) or not raw_required:
        raise ValueError(
            f"SDK boundary capability contract 'requiredCapabilities' must be a non-empty object: {path}"
        )
    required: dict[str, list[str]] = {}
    for cls, caps in sorted(raw_required.items()):
        cls_name = _require_non_empty_str(cls, "requiredCapabilities key")
        required[cls_name] = _require_str_list(caps, f"requiredCapabilities[{cls_name!r}]")

    raw_methods = doc.get("methodCapabilities")
    if not isinstance(raw_methods, list) or not raw_methods:
        raise ValueError(
            f"SDK boundary capability contract 'methodCapabilities' must be a non-empty list: {path}"
        )
    methods: list[dict] = []
    for idx, entry in enumerate(raw_methods):
        ctx = f"methodCapabilities[{idx}]"
        if not isinstance(entry, dict):
            raise ValueError(f"{ctx} must be a JSON object")
        owner = _require_non_empty_str(entry.get("owner"), f"{ctx}.owner")
        method = _require_non_empty_str(entry.get("method"), f"{ctx}.method")
        raw_params = entry.get("parameterTypes")
        if not isinstance(raw_params, list):
            raise ValueError(f"{ctx}.parameterTypes must be a JSON list")
        params = [
            _require_non_empty_str(param, f"{ctx}.parameterTypes[{p_idx}]")
            for p_idx, param in enumerate(raw_params)
        ]
        caps = _require_str_list(entry.get("capabilities"), f"{ctx}.capabilities", allow_empty=True)
        methods.append(
            {
                "owner": owner,
                "method": method,
                "parameterTypes": params,
                "capabilities": caps,
            }
        )

    raw_texture = doc.get("textureWrite")
    if not isinstance(raw_texture, dict):
        raise ValueError(
            f"SDK boundary capability contract 'textureWrite' must be a JSON object: {path}"
        )
    texture_owner = _require_non_empty_str(raw_texture.get("owner"), "textureWrite.owner")
    texture_cap = _require_non_empty_str(raw_texture.get("capability"), "textureWrite.capability")
    texture_methods = _require_str_list(raw_texture.get("methods"), "textureWrite.methods")

    return {
        "requiredCapabilities": required,
        "methodCapabilities": methods,
        "textureWrite": {
            "owner": texture_owner,
            "capability": texture_cap,
            "methods": texture_methods,
        },
    }


def load_required_capabilities(root: Path) -> dict[str, list[str]]:
    """SDK class FQN -> capability ids required by the SDK boundary proxy."""
    return load_sdk_boundary_capabilities(root)["requiredCapabilities"]


def load_method_capabilities(root: Path) -> list[dict]:
    """Method-level capability overrides declared in the SDK boundary contract."""
    return load_sdk_boundary_capabilities(root)["methodCapabilities"]


def load_texture_write_capabilities(root: Path) -> dict:
    """Texture-write owner, capability id, and method names from the SDK boundary contract."""
    return load_sdk_boundary_capabilities(root)["textureWrite"]


def _parse_annotation_args(args: str, reviewed: list[str]) -> set[str]:
    """Resolve one @CubismEditor argument body to a reviewed-version subset."""
    exact: list[str] = []
    value_match = re.search(r"(?:value\s*=\s*)?\{([^}]*)\}", args)
    if value_match:
        exact = QUOTED_VERSIONS_RE.findall(value_match.group(1))
    elif args.strip().startswith('"'):
        exact = QUOTED_VERSIONS_RE.findall(args)
    from_match = re.search(r'from\s*=\s*"([^"]*)"', args)
    to_match = re.search(r'to\s*=\s*"([^"]*)"', args)
    if exact and not from_match and not to_match:
        selected = set(exact)
    else:
        lo = from_match.group(1) if from_match else ""
        hi = to_match.group(1) if to_match else ""
        selected = {
            v
            for v in reviewed
            if (not lo or version_key(v) >= version_key(lo))
            and (not hi or version_key(v) <= version_key(hi))
        }
        if exact:
            selected &= set(exact)
    exclude_match = re.search(r"exclude\s*=\s*\{([^}]*)\}", args)
    if exclude_match is None:
        exclude_match = re.search(r'exclude\s*=\s*"([^"]+)"', args)
    if exclude_match:
        selected -= set(QUOTED_VERSIONS_RE.findall(exclude_match.group(1)))
    return selected


def _skip_generics(stripped: str, pos: int) -> int:
    if pos < len(stripped) and stripped[pos] == "<":
        depth = 0
        while pos < len(stripped):
            if stripped[pos] == "<":
                depth += 1
            elif stripped[pos] == ">":
                depth -= 1
                if depth == 0:
                    return pos + 1
            pos += 1
    return pos


def _skip_parens(stripped: str, pos: int) -> int:
    if pos < len(stripped) and stripped[pos] == "(":
        depth = 0
        while pos < len(stripped):
            if stripped[pos] == "(":
                depth += 1
            elif stripped[pos] == ")":
                depth -= 1
                if depth == 0:
                    return pos + 1
            pos += 1
    return pos


def _type_spans(stripped: str) -> list[tuple[str, int, int]]:
    """(name, decl start, body end) for every type declaration, brace-matched."""
    spans: list[tuple[str, int, int]] = []
    for match in TYPE_DECL_RE.finditer(stripped):
        kind, name = match.group(1), match.group(2)
        pos = _skip_generics(stripped, match.end())
        if kind == "record":
            pos = _skip_parens(stripped, pos)
            pos = _skip_generics(stripped, pos)
        brace = stripped.find("{", pos)
        if brace == -1:
            continue
        # Ensure no ';' precedes the brace (a field/prototype, not a body).
        if ";" in stripped[pos:brace] or ")" in stripped[pos:brace]:
            continue
        depth = 0
        pos = brace
        while pos < len(stripped):
            if stripped[pos] == "{":
                depth += 1
            elif stripped[pos] == "}":
                depth -= 1
                if depth == 0:
                    break
            pos += 1
        spans.append((name, match.start(), pos))
    return spans


def parse_sdk_annotations(
    root: Path, reviewed: list[str]
) -> tuple[list[dict], dict[str, list[dict]]]:
    """Parse every @CubismEditor in the SDK.

    Returns (entries, accessor_map). Entries carry {api, kind, versions, file};
    accessor_map maps a method's return-type FQN to the annotated accessors
    producing it.
    """
    entries: list[dict] = []
    accessor_map: dict[str, list[dict]] = {}
    sdk_dir = root / SDK_MAIN
    for path in sorted(sdk_dir.rglob("*.java")):
        text = path.read_text(encoding="utf-8")
        rel = path.relative_to(root).as_posix()
        package_match = PACKAGE_RE.search(text)
        package = package_match.group(1) if package_match else ""
        imports = {m.split(".")[-1]: m for m in IMPORT_RE.findall(text)}
        stripped = _strip_java(text)
        spans = _type_spans(stripped)
        for match in ANNOTATION_RE.finditer(text):
            if stripped[match.start()] != "@":
                continue
            raw_args = match.group(1)
            versions = _parse_annotation_args(raw_args or "", reviewed)
            tail = text[match.end() : match.end() + 400].lstrip()
            enclosing = [s for s in spans if s[1] < match.start() < s[2]]
            enclosing.sort(key=lambda s: s[1])
            owner_chain = [s[0] for s in enclosing]
            type_pattern = (
                r"(?:@[\w.]+(?:\s*\([^)]*\))?\s+|"
                r"public\s+|protected\s+|private\s+|final\s+|abstract\s+|"
                r"static\s+|sealed\s+|non-sealed\s+)*"
                r"(?:class|interface|enum|@interface|record)\s+(\w+)"
            )
            type_match = re.match(type_pattern, tail)
            if type_match and not enclosing:
                api = f"{package}.{type_match.group(1)}"
                kind = "type"
            elif type_match:
                api = f"{package}." + ".".join(owner_chain + [type_match.group(1)])
                kind = "type"
            else:
                member_match = MEMBER_RE.match(tail)
                if not member_match:
                    continue
                return_type, method_name = member_match.groups()
                owner = ".".join(owner_chain) if owner_chain else path.stem
                api = f"{package}.{owner}#{method_name}()"
                kind = "method"
                bare = re.sub(r"<.*>", "", return_type).rstrip("[]")
                return_fqn = imports.get(bare)
                if return_fqn is None:
                    if "." in bare:
                        return_fqn = bare
                    elif bare[:1].isupper() and package:
                        # Same-package or nested type.
                        return_fqn = f"{package}.{bare}"
                if return_fqn:
                    accessor_map.setdefault(return_fqn, []).append(
                        {"api": api, "versions": versions, "file": rel}
                    )
            entries.append(
                {
                    "api": api,
                    "kind": kind,
                    "versions": sorted(versions, key=version_key),
                    "file": rel,
                }
            )
    return entries, accessor_map


def load_commands(root: Path, reviewed: list[str]) -> list[dict]:
    """Enum constants admitted on a strict subset of the reviewed versions."""
    commands: list[dict] = []
    full = set(reviewed)
    for rel in COMMAND_ENUMS:
        path = root / rel
        if not path.is_file():
            continue
        text = path.read_text(encoding="utf-8")
        enum_name = Path(rel).stem
        for match in ENUM_ENTRY_RE.finditer(text):
            name, body = match.group(1), match.group(2)
            versions = (
                reviewed_range_versions(body, full)
                if "ReviewedVersions." in body
                else set(QUOTED_VERSIONS_RE.findall(body))
            )
            if not versions and "Set.of" not in body and "ReviewedVersions." not in body:
                continue
            if versions != full:
                commands.append(
                    {
                        "enum": enum_name,
                        "name": name,
                        "versions": sorted(versions, key=version_key),
                    }
                )
    return commands


STRING_CONST_RE = re.compile(r'\bstatic\s+final\s+String\s+(\w+)\s*=\s*"([\w.-]+)"\s*;')
TARGET_CLASS_CALL_RE = re.compile(
    r"(?:TargetClassTable|ReviewedResourceTable|HostTableVersions)\.(?:load|baselineValue|value|values|flag|classes|supportedVersions)\(\s*"
    r'(?:"([\w.-]+)"|(\w+))\s*[,)]'
    r"|CubismVersionAdapter\.(?:ofTable|ofFullRuntimeTable)\(\s*"
    r'(?:"([\w.-]+)"|(\w+))\s*,'
)


def load_target_classes(root: Path) -> dict[str, dict]:
    """table name -> {versions, loadedBy} derived from table loader and version-adapter sites.

    A compact table's versions are the admitted ones it expands over; a legacy flat
    table keeps its own version keys.
    """
    loaded_by: dict[str, str] = {}
    for base_rel in (RUNTIME_MAIN, "bootstrap/src/main/java"):
        runtime_dir = root / base_rel
        if not runtime_dir.is_dir():
            continue
        for path in sorted(runtime_dir.rglob("*.java")):
            text = path.read_text(encoding="utf-8")
            constants = dict(STRING_CONST_RE.findall(text))
            rel = path.relative_to(root).as_posix()
            for pin in TARGET_CLASS_LOAD_RE.findall(text):
                loaded_by.setdefault(pin, rel)
            for lit_a, sym_a, lit_b, sym_b in TARGET_CLASS_CALL_RE.findall(text):
                pin = lit_a or lit_b or constants.get(sym_a or sym_b, "")
                if pin:
                    loaded_by.setdefault(pin, rel)
    pins: dict[str, dict] = {}
    pins_dir = root / TARGET_CLASSES_DIR
    if pins_dir.is_dir():
        admitted = sorted(load_reviewed_versions(root), key=version_key)
        for path in sorted(pins_dir.glob("*.json")):
            doc = read_json(path)
            if class_pins.is_compact(doc):
                versions = list(class_pins.expand(doc, admitted))
            else:
                versions = sorted((k for k in doc if VERSION_RE.match(k)), key=version_key)
            pins[path.stem] = {
                "versions": versions,
                "loadedBy": loaded_by.get(path.stem),
            }
    return pins


def load_runtime_gates(root: Path) -> list[dict]:
    """SUPPORTED_* sets that do not share a file with a capability-id literal
    (feature-level pins rather than capability contracts)."""
    gates: list[dict] = []
    reviewed = load_reviewed_versions(root)
    dirs = [root / RUNTIME_MAIN, root / "plugins"]
    for base in dirs:
        if not base.is_dir():
            continue
        for path in sorted(base.rglob("*.java")):
            if "/src/test/" in str(path):
                continue
            text = path.read_text(encoding="utf-8")
            if CAPABILITY_CONSTANT_RE.search(text):
                continue
            for symbol, body in SUPPORTED_SET_RE.findall(text):
                versions = _extract_supported_versions(root, text, body, reviewed)
                if versions:
                    gates.append(
                        {
                            "file": path.relative_to(root).as_posix(),
                            "symbol": symbol,
                            "versions": versions,
                        }
                    )
    return gates


def load_campaign(root: Path, reviewed: list[str]) -> dict[str, dict[str, dict]]:
    """task -> version -> latest FINAL job result (file order wins).

    Jobs record versions in three shapes observed in the campaign history:
    dotted (``"5.3.01"``), unpadded dotted (``"5.20.1"``), and bare matrix
    codes (``"5301"``). Normalization compares digit sequences against the
    reviewed versions, so a bare string can never resolve to an unreviewed
    version.
    """
    path = root / CAMPAIGN_JOBS
    if not path.is_file():
        return {}
    by_digits = {re.sub(r"\D", "", v): v for v in reviewed}

    def normalize_version(raw) -> str | None:
        """Map a raw job version string to its canonical reviewed version token."""
        if not raw:
            return None
        return by_digits.get(re.sub(r"\D", "", str(raw)))

    doc = read_json(path)
    latest: dict[str, dict[str, dict]] = {}
    for job in doc.get("jobs", []):
        if job.get("status") != "FINAL":
            continue
        task = job.get("task")
        version = normalize_version(job.get("version"))
        if not task or not version:
            continue
        result = job.get("result") or job
        validation = result.get("validationStatus")
        terminal = result.get("terminalState")
        if validation is None:
            validation = {"succeeded": "PASS", "failed": "FAIL"}.get(terminal)
        triage = job.get("triage") or {}
        latest.setdefault(task, {})[version] = {
            "validationStatus": validation,
            "terminalState": terminal,
            "triageCategory": triage.get("category"),
            "triageRule": triage.get("ruleId"),
            "round": job.get("round"),
            "jobId": job.get("jobId"),
        }
    return latest


# Triage categories that denote a real capability boundary (the feature is
# absent on that host), versus noise that must never surface as a failure on
# the user-facing page.


def load_monotonicity_exceptions(root: Path) -> list[dict]:
    """Sanctioned upward-closure violations used to label the nature of a
    version gap: entries with `pending` are adaptation work in flight; entries
    with `evidence` are deliberate, real boundaries."""
    path = root / MONOTONICITY_EXCEPTIONS
    if not path.is_file():
        return []
    doc = read_json(path)
    entries = []
    for entry in doc.get("exceptions", []):
        entries.append(
            {
                "kind": entry.get("kind"),
                "path": entry.get("path"),
                "site": entry.get("site"),
                "missing": set(entry.get("missing", [])),
                "pending": bool(entry.get("pending")),
                "evidence": bool(entry.get("evidence")),
            }
        )
    return entries


def load_version_boundaries(root: Path) -> dict[str, set[str]]:
    """Feature id -> versions where the host itself lacks the feature.

    These are the audit's proven genuine boundaries; anything absent from this
    file is not asserted to be a boundary.
    """
    path = root / VERSION_BOUNDARIES
    if not path.is_file():
        return {}
    doc = read_json(path)
    return {entry["id"]: set(entry.get("absentOn", [])) for entry in doc.get("boundaries", [])}


def _load_boundary_entries(root: Path) -> list[dict]:
    path = root / VERSION_BOUNDARIES
    if not path.is_file():
        return []
    entries = []
    for entry in read_json(path).get("boundaries", []):
        item = {
            "id": entry["id"],
            "absentOn": sorted(entry.get("absentOn", []), key=version_key),
            "reason": entry.get("reason"),
        }
        if "officialSource" in entry:
            item["officialSource"] = entry["officialSource"]
        entries.append(item)
    return entries


def load_official_timeline(root: Path) -> list[dict]:
    """Load official Cubism Editor feature timeline entries if present."""
    path = root / OFFICIAL_TIMELINE
    if not path.is_file():
        return []
    try:
        doc = read_json(path)
        return doc.get("features", [])
    except (OSError, ValueError, KeyError):
        return []


def index_official_timeline(features: list[dict]) -> dict[str, dict]:
    """Token -> timeline feature mapping.

    Keys include feature id, relatedCapabilities, relatedCommands (both
    enum-qualified, command:NAME, and bare NAME), and relatedSdkApis (with
    and without trailing ()).
    """
    index: dict[str, dict] = {}
    for feat in features:
        if "id" in feat:
            index[feat["id"]] = feat
        for cap in feat.get("relatedCapabilities", []):
            index[cap] = feat
        for cmd in feat.get("relatedCommands", []):
            index[cmd] = feat
            bare = cmd.split(".")[-1]
            index[bare] = feat
            index[f"command:{bare}"] = feat
        for api in feat.get("relatedSdkApis", []):
            index[api] = feat
            index[api.rstrip("()")] = feat
    return index


def task_base(task: str) -> str:
    """Strip a trailing 4-digit version suffix from a host-validation task name."""
    return re.sub(r"_\d{4}$", "", task)


def load_plugins(root: Path) -> list[dict]:
    """Discover all first-party plugins and extract their metadata, SDK references, and coverage."""
    plugins: list[dict] = []
    for descriptor in sorted((root / "plugins").glob(f"*/{PLUGIN_DESCRIPTOR}")):
        doc = json.loads(descriptor.read_text(encoding="utf-8"))
        # descriptor = plugins/<name>/src/main/resources/META-INF/turboism/plugin.json
        module = descriptor.parents[5]
        java_dir = module / "src/main/java"
        sdk_refs: set[str] = set()
        java_texts: list[str] = []
        if java_dir.is_dir():
            for source in sorted(java_dir.rglob("*.java")):
                text = source.read_text(encoding="utf-8")
                java_texts.append(text)
                sdk_refs |= set(SDK_IMPORT_RE.findall(text))
                sdk_refs |= set(FQCN_REF_RE.findall(text))
        coverage: list[dict] = []
        manifest_dir = module / "src/main/resources/META-INF/turboism"
        if manifest_dir.is_dir():
            for manifest in sorted(manifest_dir.glob("*-coverage.json")):
                cov_doc = json.loads(manifest.read_text(encoding="utf-8"))
                coverage.extend(cov_doc.get("entries", []))
        plugins.append(
            {
                "directory": module.name,
                "id": doc.get("id"),
                "name": doc.get("name"),
                "requiresCubism": bool(doc.get("environment", {}).get("requiresCubism")),
                "delivery": doc.get("delivery", ""),
                "capabilities": doc.get("capabilities", []),
                "sdkRefs": sorted(sdk_refs),
                "javaTexts": java_texts,
                "coverage": coverage,
            }
        )
    return plugins
