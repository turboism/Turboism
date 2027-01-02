#!/usr/bin/env python3
"""Generate verification manifests and selector contracts from records + authoring files.

The ``*VerificationManifest`` classes and ``selector/*Contract`` classes under
``dev.turboism.mapping.verification`` are generated artifacts, as is each
``<Family>Aliases`` vocabulary class whose family declares an ``aliases`` block.
Their source of truth is:

- the verification records under ``build/generated/verification/``
  (verificationId, cubismVersion, profileId, adapterSliceId and artifact
  identity are substituted from record bytes at render time, so a Java pin can
  never drift from the audited record), and
- per-family authoring files under ``scripts/verification-sources/`` that carry
  the data records do not model: class Javadoc, capability/alias grouping,
  method bodies and every other authored line, expressed as Java templates with
  ``${record:<record-file>:<field>}`` placeholders.

Modes:

- ``render --out DIR`` writes generated sources below DIR and validates them;
  unresolved placeholders, unbound literals and coverage gaps fail closed.
- ``--check`` renders everything, applies the same validation, then compares
  each rendered file byte-for-byte with its checked-in counterpart under
  ``runtime/src/main/java``. Byte-level equivalence is used because templates
  preserve all formatting: rendering back identical bytes is the strongest
  possible equivalence proof, and a normalized-AST comparison would only be
  needed if templates re-rendered a different surface syntax. Once checked-in
  sources are removed, ``--check`` instead enforces that none of the generated
  targets reappear under ``src/main/java`` (migration completeness) while still
  running render+validation.
- ``extract`` (maintenance) rewrites the authoring templates and family files
  from the current checked-in sources; use it when intentionally migrating a
  new file into generation.

Usage: generate_verification_sources.py [repo-root] render --out DIR
       generate_verification_sources.py [repo-root] --check
       generate_verification_sources.py [repo-root] extract
"""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
from pathlib import Path

from turboism_dev import class_pins
from turboism_dev.alias_vocabulary import VocabularyError
from turboism_dev.alias_vocabulary import constants as vocabulary_constants
from turboism_dev.alias_vocabulary import declaration as vocabulary_declaration
from turboism_dev.family_records import resolve_family_packs, resolve_family_records
from turboism_dev.json_io import read_json
from turboism_dev.manifest_renderer import (
    SLICE_CATALOG_RELPATH,
    ManifestRenderError,
    manifest_relpaths,
    render_manifest,
    render_slice_catalog,
)
from turboism_dev.paths import repo_root
from turboism_dev.selector_contract_renderer import (
    load_selector_contracts,
    render_selector_contract,
    selector_contract_relpath,
)

ROOT = repo_root()
AUTHORING_ROOT = Path("scripts/verification-sources")
FAMILY_DIR = AUTHORING_ROOT / "families"
TEMPLATE_ROOT = AUTHORING_ROOT / "templates"
VERIFICATION_DIR = Path("build/generated/verification")
PACK_DIR = Path("build/generated/draft/mapping-packs")
SOURCE_ROOT = Path("runtime/src/main/java")
VERIFICATION_PACKAGE = "dev/turboism/mapping/verification"

FAMILY_FORMAT = "turboism.verification-source-family/v1"
# Targets rendered from an authoring template under TEMPLATE_ROOT.
GENERATED_TARGETS = re.compile(
    r"^" + VERIFICATION_PACKAGE + r"/(?:[^/]*VerificationManifest|selector/[^/]+)\.java$"
)
# Derived from a family's ``aliases`` block plus its records: no Java template, because every line
# of the vocabulary is a constant whose name and value come from the reviewed records.
ALIAS_VOCABULARY_TARGET = re.compile(
    r"^" + VERIFICATION_PACKAGE + r"/([A-Z][A-Za-z0-9]*Aliases)\.java$"
)
# Palantir format wraps long declarations instead of running past the column limit; the generated
# vocabulary keeps the same shape so a reader cannot tell generated from formatted source.
MAX_LINE_LENGTH = 120

PLACEHOLDER = re.compile(r"\$\{record:([^}:]+):((?:artifact\.)?[a-zA-Z0-9]+)(?::([a-z]+))?\}")
FAMILY_LIST_PLACEHOLDER = re.compile(r'"\$\{family:([a-zA-Z0-9_]+)\}"')
RECORD_FILE_NAME = re.compile(r"^cubism-\d+\.\d+\.\d+-.+\.json$")
STRING_LITERAL = re.compile(r'"((?:[^"\\]|\\.)*)"')
EVIDENCE_SET = re.compile(r"(?:Set|List|Map)\.of\s*\(|union\s*\(|Set\.copyOf\s*\(")
EVIDENCE_CONSTANT = re.compile(r"\bString\s+([A-Z][A-Z0-9_]*)\s*=\s*\"((?:[^\"\\]|\\.)*)\"")
EVIDENCE_NAME = re.compile(
    r"^(REQUIRED_ALIASES|[A-Z0-9_]*_ALIASES|[A-Z0-9_]*_ALIAS|[A-Z0-9_]*_CAPABILITY_ID"
    r"|CAPABILITY_ID|ADAPTER_SLICE_ID|VERIFICATION_ID[A-Z0-9_]*"
    r"|PROFILE_ID[A-Z0-9_]*|CUBISM_VERSION[A-Z0-9_]*)$"
)
SCALAR_FIELDS = (
    "verificationId",
    "cubismVersion",
    "profileId",
    "adapterSliceId",
    "artifact.name",
    "artifact.sha256",
)


class GenerationError(Exception):
    """Raised for unreadable, unparseable or inconsistent authoring inputs."""


def _read(path: Path) -> str:
    try:
        return path.read_text(encoding="utf-8")
    except OSError as exc:
        raise GenerationError(f"unable to read {path}: {exc}") from exc


def mask_comments(text: str) -> str:
    """Returns ``text`` with comment contents blanked to spaces.

    String literals are skipped so ``//`` inside a literal is never treated as a
    comment start. Newlines are preserved so offsets still map to ``text``.
    """
    out = list(text)
    index = 0
    length = len(text)
    while index < length:
        char = text[index]
        if char == '"':
            index += 1
            while index < length and text[index] != '"':
                index += 2 if text[index] == "\\" else 1
            index += 1
            continue
        if char == "'":
            index += 1
            while index < length and text[index] != "'":
                index += 2 if text[index] == "\\" else 1
            index += 1
            continue
        if char == "/" and index + 1 < length and text[index + 1] == "/":
            while index < length and text[index] != "\n":
                out[index] = " "
                index += 1
            continue
        if char == "/" and index + 1 < length and text[index + 1] == "*":
            out[index] = out[index + 1] = " "
            index += 2
            while index + 1 < length and not (text[index] == "*" and text[index + 1] == "/"):
                if text[index] != "\n":
                    out[index] = " "
                index += 1
            if index + 1 < length:
                out[index] = out[index + 1] = " "
                index += 2
            continue
        index += 1
    return "".join(out)


def load_records(root: Path) -> dict[str, dict]:
    """Returns record filename -> parsed record with its alias and capability sets."""
    records: dict[str, dict] = {}
    base = root / VERIFICATION_DIR
    for path in sorted(base.glob("*.json")):
        try:
            document = read_json(path)
        except Exception as exc:
            raise GenerationError(f"{path.name}: invalid JSON: {exc}") from exc
        selectors = document.get("selectors") or []
        records[path.name] = {
            "document": document,
            "aliases": {s.get("alias") for s in selectors},
            "capabilityIds": set(document.get("capabilityIds") or ()),
        }
    return records


def load_packs(root: Path) -> dict[str, set[str]]:
    """Returns pack filename -> entry names for alias validation."""
    packs: dict[str, set[str]] = {}
    base = root / PACK_DIR
    for path in sorted(base.glob("*.json")):
        try:
            document = json.loads(_read(path))
        except json.JSONDecodeError as exc:
            raise GenerationError(f"{path.name}: invalid JSON: {exc}") from exc
        packs[path.name] = {entry.get("name") for entry in document.get("entries") or ()}
    return packs


def load_families(root: Path) -> list[dict]:
    """Load families."""
    families = []
    base = root / FAMILY_DIR
    if not base.is_dir():
        raise GenerationError(f"missing family authoring directory {FAMILY_DIR}")
    for path in sorted(base.glob("*.json")):
        try:
            family = json.loads(_read(path))
        except json.JSONDecodeError as exc:
            raise GenerationError(f"{path.name}: invalid JSON: {exc}") from exc
        if family.get("format") != FAMILY_FORMAT:
            raise GenerationError(f"{path.name}: format must be {FAMILY_FORMAT!r}")
        for key in ("family", "files"):
            if key not in family:
                raise GenerationError(f"{path.name}: missing key {key!r}")
        try:
            family["records"] = resolve_family_records(family, root=root)
            family["packs"] = resolve_family_packs(family, root=root)
        except (OSError, ValueError) as exc:
            raise GenerationError(f"{path.name}: invalid record/pack specification: {exc}") from exc
        family.setdefault("extraLiterals", [])
        family.setdefault("coverageSources", [])
        family.setdefault("coverageSourceGlobs", [])
        family.setdefault("coverage", False)
        family.setdefault("aliases", None)
        family.setdefault("manifest", None)
        family.setdefault("manifests", None)
        family.setdefault("sliceCatalog", None)
        family.setdefault("selectorContracts", None)
        family.setdefault("runtimeScopeVersions", [])
        family["path"] = path.name
        families.append(family)
    return families


def record_field(record: dict, field: str, name: str) -> str:
    """Record field."""
    document = record["document"]
    if field in ("verificationId", "cubismVersion", "profileId", "adapterSliceId"):
        value = document.get(field)
        if not isinstance(value, str):
            raise GenerationError(f"{name}: record field {field!r} is not a string")
        return value
    if field.startswith("artifact."):
        artifact = document.get("artifact") or {}
        value = artifact.get(field.split(".", 1)[1])
        if value is None:
            raise GenerationError(f"{name}: record artifact lacks {field!r}")
        return str(value)
    raise GenerationError(f"{name}: unsupported record field {field!r}")


def render_template(template: str, family: dict, records: dict[str, dict]) -> str:
    """Substitutes every ``${record:...}`` placeholder; fails on unknown input."""
    bound = set(family["records"])

    def replace(match: re.Match) -> str:
        """Handle replace for match."""
        name, field, _modifier = match.group(1), match.group(2), match.group(3)
        if name not in bound:
            raise GenerationError(
                f"{family['path']}: placeholder binds {name} which is not a declared family record"
            )
        if name not in records:
            raise GenerationError(f"{family['path']}: placeholder references missing record {name}")
        return record_field(records[name], field, name)

    def replace_family_list(match: re.Match) -> str:
        """Handle replace family list for match."""
        key = match.group(1)
        values = family.get(key)
        if not isinstance(values, list) or not all(isinstance(v, str) for v in values):
            raise GenerationError(
                f"{family['path']}: placeholder ${{family:{key}}} requires a string list"
            )
        return ", ".join(json.dumps(v) for v in values)

    rendered = PLACEHOLDER.sub(replace, template)
    return FAMILY_LIST_PLACEHOLDER.sub(replace_family_list, rendered)


def literal_spans(masked: str):
    """Yields (start, end, raw_content) for each string literal outside comments."""
    for match in STRING_LITERAL.finditer(masked):
        yield match.start(1), match.end(1), match.group(1)


def evidence_literals(masked: str) -> set[str]:
    """Collects literals in evidence positions: collection-expression arguments
    and constants whose names claim record evidence (aliases, capability ids,
    verification ids, digests, versions)."""
    literals: set[str] = set()
    for match in EVIDENCE_SET.finditer(masked):
        depth = 0
        index = match.end() - 1
        while index < len(masked):
            char = masked[index]
            if char == "(":
                depth += 1
            elif char == ")":
                depth -= 1
                if depth == 0:
                    break
            index += 1
        for _s, _e, content in literal_spans(masked[match.end() : index]):
            literals.add(content)
    for match in EVIDENCE_CONSTANT.finditer(masked):
        if EVIDENCE_NAME.match(match.group(1)):
            literals.add(match.group(2))
    return literals


def family_universe(family: dict, records: dict, packs: dict) -> set[str]:
    """All literals a bound family may legitimately state as record evidence."""
    universe: set[str] = set()
    for name in family["records"]:
        record = records[name]
        universe.add(name)
        universe |= record["aliases"]
        universe |= record["capabilityIds"]
        for field in SCALAR_FIELDS:
            universe.add(record_field(record, field, name))
    for name in family["packs"]:
        universe |= packs[name]
    universe |= set(family["extraLiterals"])
    universe |= set(family.get("runtimeScopeVersions", []))
    return universe


def validate_family(
    root: Path, family: dict, records: dict, packs: dict, rendered: dict[str, str]
) -> list[str]:
    """Validate family."""
    violations = []
    for name in family["records"]:
        if name not in records:
            violations.append(f"{family['path']}: binds missing record {name}")
        elif not RECORD_FILE_NAME.match(name):
            violations.append(f"{family['path']}: {name} is not a record filename")
    for name in family["packs"]:
        if name not in packs:
            violations.append(f"{family['path']}: binds missing pack {name}")
    if violations:
        return violations
    universe = family_universe(family, records, packs)
    for relpath in family["files"]:
        text = rendered.get(relpath)
        if text is None:
            continue
        unbound = sorted(evidence_literals(mask_comments(text)) - universe)
        if unbound:
            violations.append(
                f"{relpath}: {len(unbound)} literal(s) claim evidence not in "
                f"the {family['family']} universe, e.g. {unbound[:3]}"
            )
    if family["coverage"]:
        covered: set[str] = set()
        for relpath in family["files"]:
            if relpath not in rendered:
                continue
            for _s, _e, content in literal_spans(mask_comments(rendered[relpath])):
                covered.add(content)
        for extra in family["coverageSources"]:
            for _s, _e, content in literal_spans(mask_comments(_read(root / extra))):
                covered.add(content)
        for pattern in family["coverageSourceGlobs"]:
            matched = sorted(root.glob(pattern))
            if not matched:
                violations.append(
                    f"{family['path']}: coverageSourceGlobs {pattern!r} matched no files"
                )
            for extra in matched:
                if extra.suffix != ".java" or not extra.is_file():
                    continue
                for _s, _e, content in literal_spans(mask_comments(_read(extra))):
                    covered.add(content)
        for name in family["records"]:
            missing = records[name]["aliases"] - covered
            if missing:
                violations.append(
                    f"{family['path']}: record {name} has {len(missing)} "
                    f"selector alias(es) absent from generated sources, "
                    f"e.g. {sorted(missing)[:3]}"
                )
    return violations


def target_files(families: list[dict]) -> dict[str, dict]:
    """Maps package-relative target path -> owning family; rejects duplicates."""
    targets: dict[str, dict] = {}
    for family in families:
        for relpath in family["files"]:
            if ALIAS_VOCABULARY_TARGET.match(relpath):
                raise GenerationError(
                    f"{family['path']}: {relpath} is derived from the family's aliases "
                    "block; do not list it under files"
                )
            if not GENERATED_TARGETS.match(relpath):
                raise GenerationError(
                    f"{family['path']}: {relpath} is not a generated target; "
                    "only *VerificationManifest.java and selector/*.java may be "
                    "generated under dev.turboism.mapping.verification"
                )
            if relpath in targets:
                raise GenerationError(
                    f"{relpath}: claimed by both {targets[relpath]['path']} and {family['path']}"
                )
            targets[relpath] = family
    return targets


MODEL_UPDATE_SOURCE = AUTHORING_ROOT / "model-update-targets.json"
MODEL_UPDATE_PINS = Path("runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes")
MODEL_UPDATE_TARGET = VERIFICATION_PACKAGE + "/ModelUpdateTargetTable.java"
MODEL_UPDATE_ADAPTERS = (
    "optimization/modelupdate/ModelUpdateSkipTarget.java",
    "optimization/modelupdate/incremental/IncrementalUpdateTarget.java",
)


def unique_model_update_object(pairs: list[tuple]) -> dict:
    """Reject duplicate declaration keys instead of silently choosing the last value."""
    result = {}
    for key, value in pairs:
        if key in result:
            raise GenerationError(f"model-update targets: duplicate JSON key {key}")
        result[key] = value
    return result


def render_model_update_targets(root: Path) -> dict[str, str]:
    """Render declaration data only; adapters retain dependencies and admission policy.

    Exact version references never expand ranges. Shared updater/context names occur
    once per profile; entry descriptors must resolve those same names. Artifact
    identity and ordering come exclusively from the reviewed release registry.
    """
    from preview.reviewed_host_artifacts import SOURCE_RELATIVE, load_releases

    source = root / MODEL_UPDATE_SOURCE
    releases_path = root / SOURCE_RELATIVE
    # Small isolated manifest fixtures need no release registry. A real tree with
    # either input must contain both; deleting the authoring file cannot bypass coverage.
    if not source.exists() and not releases_path.exists():
        return {}
    try:
        document = read_json(source, object_pairs_hook=unique_model_update_object)
        releases = load_releases(releases_path)
    except (ValueError, OSError) as exc:
        raise GenerationError(str(exc)) from exc
    if not isinstance(document, dict) or set(document) != {
        "format",
        "entryDescriptor",
        "profiles",
        "targets",
    }:
        raise GenerationError("model-update targets: unexpected or missing schema fields")
    if document["format"] != "turboism.model-update-targets/v1":
        raise GenerationError("model-update targets: unsupported format")
    profiles = document["profiles"]
    fields = (
        "updater",
        "updateContext",
        "contextParam",
        "developSetting",
        "appearanceSetting",
        "conflictPolygonFlag",
        "extendedUpdateContext",
        "appearanceAuxSettings",
    )
    if not isinstance(profiles, dict) or not profiles:
        raise GenerationError("model-update targets: missing profiles")
    for name, profile in profiles.items():
        if not isinstance(profile, dict) or set(profile) != set(fields):
            raise GenerationError(f"{name}: unexpected or missing profile fields")
        for field in fields[:5]:
            separator = "/" if field in fields[:3] else "."
            pattern = (
                r"[A-Za-z_$][A-Za-z0-9_$]*(?:"
                + re.escape(separator)
                + r"[A-Za-z_$][A-Za-z0-9_$]*)+"
            )
            if not isinstance(profile[field], str) or not re.fullmatch(pattern, profile[field]):
                raise GenerationError(f"{name}: invalid class name {field}")
        if any(type(profile[field]) is not bool for field in fields[5:]):
            raise GenerationError(f"{name}: variant flags must be booleans")
    targets = document["targets"]
    if not isinstance(targets, list):
        raise GenerationError("model-update targets: targets must be a list")
    by_version = {}
    used = set()
    for target in targets:
        if not isinstance(target, dict) or set(target) != {"version", "profile"}:
            raise GenerationError("model-update targets: invalid target reference")
        version, profile = target["version"], target["profile"]
        if not isinstance(version, str) or not isinstance(profile, str):
            raise GenerationError("model-update targets: references must be strings")
        if version in by_version:
            raise GenerationError(f"{version}: duplicate/conflicting model-update target")
        if profile not in profiles:
            raise GenerationError(f"{version}: unknown profile {profile}")
        by_version[version] = profiles[profile]
        used.add(profile)
    versions = [r["version"] for r in releases if r["fullRuntime"]]
    if set(by_version) != set(versions):
        raise GenerationError(
            "model-update targets: missing/unknown reviewed versions: "
            + str(sorted(set(by_version) ^ set(versions)))
        )
    if used != set(profiles):
        raise GenerationError("model-update targets: unused profiles")
    try:
        pins = {
            name: class_pins.load(root / MODEL_UPDATE_PINS / (name + ".json"), versions)
            for name in ("model-update-skip", "incremental-update")
        }
    except (class_pins.ClassPinError, OSError) as exc:
        raise GenerationError(f"model-update targets: missing/invalid class pins: {exc}") from exc
    rows = []
    shape = document["entryDescriptor"]
    if not isinstance(shape, str) or any(
        shape.count("${" + field + "}") != 1
        for field in ("updateContext", "contextParam", "conflictPolygonFlag")
    ):
        raise GenerationError(
            "model-update targets: descriptor must reference shared context and variant fields"
        )
    for version in versions:
        p = by_version[version]
        for family, names in (
            (
                "model-update-skip",
                [
                    p["updater"],
                    p["updateContext"],
                    p["developSetting"].replace(".", "/"),
                    p["appearanceSetting"].replace(".", "/"),
                ],
            ),
            ("incremental-update", [p["updater"], p["updateContext"], p["contextParam"]]),
        ):
            missing = set(names) - set(pins[family].get(version, {}))
            if missing:
                raise GenerationError(
                    f"{version}: unknown class pin references in {family}: {sorted(missing)}"
                )
        descriptor = shape
        for field in ("updateContext", "contextParam", "conflictPolygonFlag"):
            value = ("Z" if p[field] else "") if field == "conflictPolygonFlag" else p[field]
            descriptor = descriptor.replace("${" + field + "}", value)
        atom = r"(?:[BCDFIJSZ]|L[A-Za-z_$][A-Za-z0-9_$]*(?:/[A-Za-z_$][A-Za-z0-9_$]*)*;)"
        if not re.fullmatch(
            r"\((?:\[{0,255}" + atom + r")*\)(?:V|\[{0,255}" + atom + r")", descriptor
        ):
            raise GenerationError(f"{version}: invalid method descriptor {descriptor}")
        symbol = "ReviewedHostArtifacts.CUBISM_" + version.replace(".", "_")
        values = [symbol, json.dumps(version)] + [json.dumps(p[f]) for f in fields[:3]]
        values += [json.dumps(descriptor)] + [json.dumps(p[f]) for f in fields[3:]]
        rows.append("            new Row(" + ", ".join(values) + ")")
    for relative in MODEL_UPDATE_ADAPTERS:
        path = root / SOURCE_ROOT / "dev/turboism/adapter/cubism" / relative
        if path.exists():
            text = mask_comments(_read(path))
            if re.search(
                r'\bCUBISM_\d|"com[./]live2d[./]cubism[./](?:view[./](?!context[./]CEViewContext)|doc[./]model[./](?:au|ax|ay|az)\b)',
                text,
            ):
                raise GenerationError(f"{relative}: migrated declaration shadow table reappeared")
            if re.search(
                r"new\s+(?:ModelUpdateSkipTarget|IncrementalUpdateTarget)\s*\(\s*(?!row\.)\S", text
            ):
                raise GenerationError(f"{relative}: targets must consume generated rows")
    content = """package dev.turboism.mapping.verification;

import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;

/** Reviewed model-update declaration data; generated from verification-sources/model-update-targets.json. */
public final class ModelUpdateTargetTable {
    private ModelUpdateTargetTable() {}

    /** Shared declaration facts; each adapter retains its independent evidence and admission policy. */
    public record Row(
            HostArtifactDigest digest, String version, String updater, String updateContext,
            String contextParam, String entryDescriptor, String developSetting, String appearanceSetting,
            boolean conflictPolygonFlag, boolean extendedUpdateContext, boolean appearanceAuxSettings) {}

    private static final List<Row> ROWS = List.of(
"""
    content += (
        ",\n".join(rows)
        + """);

    /** All explicitly reviewed targets, in reviewed registry order. */
    public static List<Row> all() {
        return ROWS;
    }
}
"""
    )
    return {MODEL_UPDATE_TARGET: content}


def family_alias_union(family: dict, records: dict[str, dict]) -> set[str]:
    """Returns every selector alias the family's records declare, whatever its kind."""
    aliases: set[str] = set()
    for name in family["records"]:
        if name not in records:
            raise GenerationError(f"{family['path']}: alias vocabulary binds missing record {name}")
        aliases |= records[name]["aliases"]
    if not aliases:
        raise GenerationError(
            f"{family['path']}: alias vocabulary would be empty; the family records carry no selector"
        )
    return aliases


def render_alias_vocabulary(family: dict, class_name: str, constants: dict[str, str]) -> str:
    """Renders one ``<Family>Aliases`` class: one constant per record alias plus its ``ALL`` set.

    The constant names and values are the whole content, so the class carries no logic to test: the
    derivation lives in ``turboism_dev.alias_vocabulary`` and the host alias vocabulary check reads
    the same table back when it resolves ``<Family>Aliases.<CONSTANT>`` references.
    """
    lines = [
        "package dev.turboism.mapping.verification;",
        "",
        "import java.util.Set;",
        "",
        "/**",
        f" * Record-derived selector aliases for the {{@code {family['family']}}} family.",
        " *",
        " * <p>Generated from the byte-hashed verification records this family binds; every constant is",
        " * the record alias it names, so an adapter names a host member instead of spelling it. Adding",
        " * a selector to a record adds a constant here; a name collision fails generation rather than",
        " * silently dropping an alias.</p>",
        " */",
        f"public final class {class_name} {{",
        f"    private {class_name}() {{}}",
    ]
    for name, alias in constants.items():
        declaration_line = f'    public static final String {name} = "{alias}";'
        lines.append("")
        lines.append(f"    /** {{@code {alias}}}. */")
        if len(declaration_line) <= MAX_LINE_LENGTH:
            lines.append(declaration_line)
        else:
            lines.append(f"    public static final String {name} =")
            lines.append(f'            "{alias}";')
    lines.extend(
        [
            "",
            "    /** Every alias of this family; the declared side of the host alias vocabulary check. */",
            "    public static final Set<String> ALL =",
            "            Set.of(",
        ]
    )
    names = list(constants)
    for index, name in enumerate(names):
        suffix = ");" if index == len(names) - 1 else ","
        lines.append(f"                    {name}{suffix}")
    lines.extend(["}", ""])
    return "\n".join(lines)


def render_alias_vocabularies(families: list[dict], records: dict[str, dict]) -> dict[str, str]:
    """Renders one alias vocabulary per family that declares an ``aliases`` block."""
    rendered: dict[str, str] = {}
    owners: dict[str, str] = {}
    for family in families:
        block = family.get("aliases")
        if block is None:
            continue
        try:
            class_name, prefixes = vocabulary_declaration(block, family["path"])
            constants = vocabulary_constants(family_alias_union(family, records), prefixes)
        except VocabularyError as exc:
            raise GenerationError(str(exc)) from exc
        relpath = f"{VERIFICATION_PACKAGE}/{class_name}.java"
        if relpath in owners:
            raise GenerationError(
                f"{relpath}: claimed by both {owners[relpath]} and {family['path']}"
            )
        owners[relpath] = family["path"]
        rendered[relpath] = render_alias_vocabulary(family, class_name, constants)
    return rendered


def render_all(root: Path) -> dict[str, str]:
    """Renders and validates every declared target; returns relpath -> text."""
    records = load_records(root)
    packs = load_packs(root)
    families = load_families(root)
    targets = target_files(families)
    rendered: dict[str, str] = {}
    violations: list[str] = []
    selector_contracts_by_family: dict[str, dict[str, dict]] = {}
    for family in families:
        sc_ref = family.get("selectorContracts")
        if sc_ref is None:
            continue
        sc_paths = [sc_ref] if isinstance(sc_ref, str) else sc_ref
        if not isinstance(sc_paths, list) or not all(isinstance(p, str) and p for p in sc_paths):
            violations.append(
                f"{family['path']}: selectorContracts must be a string path or list of paths"
            )
            continue
        sc_map: dict[str, dict] = {}
        for rel in sc_paths:
            sc_path = root / rel
            if not sc_path.is_file():
                violations.append(f"{family['path']}: missing selectorContracts {rel}")
                continue
            try:
                for contract in load_selector_contracts(sc_path):
                    sc_rel = selector_contract_relpath(contract)
                    if sc_rel in sc_map:
                        violations.append(f"{family['path']}: duplicate selector contract {sc_rel}")
                        continue
                    sc_map[sc_rel] = contract
            except (ManifestRenderError, json.JSONDecodeError, OSError) as exc:
                violations.append(f"{family['path']}: {exc}")
        selector_contracts_by_family[family["path"]] = sc_map
    for relpath, family in sorted(targets.items()):
        template_path = root / TEMPLATE_ROOT / relpath
        slice_catalog_rel = family.get("sliceCatalog")
        is_slice_catalog = bool(slice_catalog_rel) and relpath == SLICE_CATALOG_RELPATH
        is_manifest = False
        if family.get("manifest") is not None or family.get("manifests") is not None:
            try:
                is_manifest = relpath in manifest_relpaths(family)
            except ManifestRenderError as exc:
                violations.append(f"{family['path']}: {exc}")
                continue
        sc_contract = selector_contracts_by_family.get(family["path"], {}).get(relpath)
        if is_slice_catalog:
            if template_path.is_file():
                violations.append(
                    f"{relpath}: template-free slice catalog must not also have an authoring template"
                )
                continue
            if not isinstance(slice_catalog_rel, str):
                violations.append(f"{family['path']}: sliceCatalog must be a string path")
                continue
            catalog_path = root / slice_catalog_rel
            if not catalog_path.is_file():
                violations.append(f"{family['path']}: missing slice catalog {slice_catalog_rel}")
                continue
            try:
                catalog_spec = read_json(catalog_path)
                rendered[relpath] = render_slice_catalog(catalog_spec, family, records)
            except (ManifestRenderError, json.JSONDecodeError, OSError) as exc:
                violations.append(f"{relpath}: {exc}")
            continue
        if is_manifest:
            if template_path.is_file():
                violations.append(
                    f"{relpath}: template-free manifest must not also have an authoring template"
                )
                continue
            try:
                rendered[relpath] = render_manifest(family, records, relpath=relpath)
            except ManifestRenderError as exc:
                violations.append(f"{relpath}: {exc}")
            continue
        if sc_contract is not None:
            if template_path.is_file():
                violations.append(
                    f"{relpath}: template-free selector contract must not also have an authoring template"
                )
                continue
            try:
                rendered[relpath] = render_selector_contract(sc_contract)
            except ManifestRenderError as exc:
                violations.append(f"{relpath}: {exc}")
            continue
        violations.append(
            f"{relpath}: no declarative renderer (expected sliceCatalog, manifest/manifests, or selectorContracts)"
        )
    for family in families:
        owned = {k: v for k, v in rendered.items() if k in family["files"]}
        violations.extend(validate_family(root, family, records, packs, owned))
    if violations:
        raise GenerationError("; ".join(violations))
    rendered.update(render_alias_vocabularies(families, records))
    rendered.update(render_model_update_targets(root))
    return rendered


def checked_in_targets(root: Path) -> set[str]:
    """Handle checked in targets for root."""
    base = root / SOURCE_ROOT / VERIFICATION_PACKAGE
    if not base.is_dir():
        return set()
    found = set()
    for path in sorted(base.rglob("*.java")):
        if path.name == "package-info.java":
            continue
        relative = path.relative_to(root / SOURCE_ROOT).as_posix()
        if (
            GENERATED_TARGETS.match(relative)
            or ALIAS_VOCABULARY_TARGET.match(relative)
            or relative == MODEL_UPDATE_TARGET
        ):
            found.add(relative)
    return found


def check(root: Path, expect: str = "either") -> tuple[list[str], int]:
    """Returns (violations, equivalent_checked_in_count).

    ``expect`` pins the migration state: ``checked-in`` requires every declared
    target to exist under src/main/java and render byte-identical;
    ``generated`` requires none of them to remain checked in; ``either``
    accepts a complete checked-in set or a complete generated set but never a
    mix.
    """
    violations: list[str] = []
    try:
        rendered = render_all(root)
    except GenerationError as exc:
        return [f"render: {exc}"], 0
    on_disk = checked_in_targets(root)
    declared = set(rendered)
    if not declared:
        return ["no generated targets declared; the gate would be vacuous"], 0
    present = declared & on_disk
    absent = declared - on_disk
    extra = on_disk - declared
    if expect == "checked-in" and absent:
        violations.append(
            f"{len(absent)} generated target(s) are not checked in under "
            f"src/main/java, e.g. {sorted(absent)[:3]}"
        )
    if expect == "generated" and present:
        violations.append(
            f"{len(present)} generated target(s) reappeared under "
            f"src/main/java, e.g. {sorted(present)[:3]}"
        )
    if expect == "either" and present and absent:
        violations.append(
            "mixed migration state: only "
            f"{len(present)}/{len(declared)} generated targets remain checked in"
        )
    equivalent = 0
    for relpath in sorted(present):
        source = _read(root / SOURCE_ROOT / relpath)
        if source != rendered[relpath]:
            violations.append(
                f"{relpath}: rendered output differs from the checked-in "
                "source; regenerate the authoring template or revert the "
                "record/template change"
            )
        else:
            equivalent += 1
    for relpath in sorted(extra):
        violations.append(
            f"{relpath}: checked-in source has no authoring family; either "
            "bind it to a family or remove it"
        )
    return violations, equivalent


def extract(root: Path) -> int:
    """Rewrites templates from checked-in sources (migration/maintenance)."""
    records = load_records(root)
    families = load_families(root)
    targets = target_files(families)
    written = 0
    for relpath, family in sorted(targets.items()):
        source_path = root / SOURCE_ROOT / relpath
        if not source_path.is_file():
            print(f"SKIP {relpath}: no checked-in source")
            continue
        text = _read(source_path)
        masked = mask_comments(text)
        # literal value -> placeholder, first bound record wins per value
        value_map: dict[str, str] = {}
        for name in sorted(family["records"]):
            record = records[name]
            for field in SCALAR_FIELDS:
                value = record_field(record, field, name)
                value_map.setdefault(value, f"${{record:{name}:{field}}}")
        edits = []
        for start, end, content in literal_spans(masked):
            if content in value_map:
                edits.append((start, end, value_map[content]))
        template = text
        for start, end, replacement in sorted(edits, reverse=True):
            template = template[:start] + replacement + template[end:]
        # sanity: rendering must reproduce the source byte-for-byte
        if render_template(template, family, records) != text:
            raise GenerationError(
                f"{relpath}: extraction did not reproduce the source; refusing "
                "to write a lossy template"
            )
        out = root / TEMPLATE_ROOT / relpath
        out.parent.mkdir(parents=True, exist_ok=True)
        out.write_text(template, encoding="utf-8")
        written += 1
    print(f"extracted {written} template(s)")
    return 0


def main() -> int:
    """CLI entry point for generate_verification_sources.py."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", nargs="?", default=str(ROOT))
    sub = parser.add_subparsers(dest="command")
    render_parser = sub.add_parser("render", help="write generated sources")
    render_parser.add_argument("--out", required=True, help="output root")
    check_parser = sub.add_parser("check", help="verify equivalence with checked-in sources")
    check_parser.add_argument(
        "--expect",
        choices=("either", "checked-in", "generated"),
        default="either",
        help="required migration state for declared targets",
    )
    sub.add_parser("extract", help="rewrite templates from checked-in sources")
    args = parser.parse_args()
    root = Path(args.root).resolve()

    if args.command == "render":
        try:
            rendered = render_all(root)
        except GenerationError as exc:
            print(f"FAIL: {exc}", file=sys.stderr)
            return 2
        base = Path(args.out)
        package_dir = base / VERIFICATION_PACKAGE
        if package_dir.is_dir():
            for stale in package_dir.rglob("*.java"):
                stale_path = str(stale.resolve())
                if (
                    os.name == "nt"
                    and len(stale_path) >= 240
                    and not stale_path.startswith("\\\\?\\")
                ):
                    stale_path = "\\\\?\\" + stale_path
                os.unlink(stale_path)
        for relpath, text in sorted(rendered.items()):
            out = base / relpath
            out.parent.mkdir(parents=True, exist_ok=True)
            target = str(out.resolve())
            if os.name == "nt" and len(target) >= 240 and not target.startswith("\\\\?\\"):
                target = "\\\\?\\" + target
            with open(target, "w", encoding="utf-8") as destination:
                destination.write(text)
        print(f"rendered {len(rendered)} generated verification sources")
        return 0

    if args.command == "extract":
        try:
            return extract(root)
        except GenerationError as exc:
            print(f"FAIL: {exc}", file=sys.stderr)
            return 2

    violations, equivalent = check(root, expect=getattr(args, "expect", "either"))
    for violation in violations:
        print(f"FAIL: {violation}")
    if violations:
        print(f"\n{len(violations)} generated-source finding(s)")
        return 1
    suffix = (
        f"; byte-level equivalence holds for all {equivalent} checked-in targets"
        if equivalent
        else ""
    )
    print(f"PASS: generated verification sources match records and authoring files{suffix}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
