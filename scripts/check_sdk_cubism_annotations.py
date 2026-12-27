#!/usr/bin/env python3
"""Fail when a public SDK type in the Cubism tree lacks ``@CubismEditor``.

Every public type under ``dev.turboism.sdk.cubism`` declares host-facing API:
reaching it means the plugin touched a Cubism capability surface, so the type
must carry an explicit ``@CubismEditor`` availability declaration — even a bare
``@CubismEditor`` that selects every reviewed version. "New API forgets the
annotation" is how an undocumented full-version grant ships.

A type counts as annotated when:

- it carries ``@CubismEditor`` on its own declaration;
- a lexically enclosing type carries it (a nested type ships inside its
  owner's availability contract); or
- an interface it extends (``extends``) or a class's implemented interface
  (``implements``) is annotated — mirroring the interface-parent walk in
  ``CubismEditorAvailabilityPolicy``. A superclass declaration deliberately
  does not count: the runtime policy never reads it.

Coverage is declared at type granularity: once a type is annotated, its
methods are covered (inherited from their enclosing type), so the baseline lists types only.
Method-level ``@CubismEditor`` annotations on an otherwise unannotated type
still leave the type unrestricted and do not satisfy the rule.

``sdk/api-contracts/cubism-annotation-baseline.json`` freezes the legacy gap:
every currently unannotated public type is registered there. The check fails
when a new unannotated type appears, when a registered type gains an
annotation (the entry is stale — remove it), and when a registered type
disappears. ``--update`` rewrites the baseline from the current sources; use
it only when deliberately shrinking or re-baselining the backlog.

Usage:

    check_sdk_cubism_annotations.py [repo-root]
    check_sdk_cubism_annotations.py --update [repo-root]
"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from compat_matrix.extract import parse_sdk_annotations
from turboism_dev.json_io import read_json, write_json
from turboism_dev.paths import repo_root
from turboism_dev.versions import cubism_version_key

ROOT = repo_root()

SDK_MAIN = Path("sdk/src/main/java")
SCOPE = "dev.turboism.sdk.cubism"
BASELINE = Path("sdk/api-contracts/cubism-annotation-baseline.json")
BASELINE_FORMAT = "turboism.sdk-cubism-annotation-baseline/v1"
REVIEWED_RELEASES = Path("compatibility/cubism/reviewed-releases.json")
VERSION_BOUNDARIES = Path("compatibility/cubism/version-boundaries.json")
MONOTONICITY_EXCEPTIONS = Path("scripts/version-monotonicity-exceptions.json")
VERIFICATION_SRC_DIR = Path("compatibility/cubism/verification-src")

# Pure name mappings (never version data) linking restrictive SDK type/method
# families to their backing boundary or verification capability ids.
SDK_FAMILY_BOUNDARIES: tuple[tuple[str, tuple[str, ...]], ...] = (
    ("dev.turboism.sdk.cubism.edit.", ("cubism.editor-model.edit.session.edit-begin",)),
    ("dev.turboism.sdk.cubism.CubismFacade#edit", ("cubism.editor-model.edit.session.edit-begin",)),
    (
        "dev.turboism.sdk.cubism.export.",
        (
            "cubism.protected-export.orchestration",
            "dev.turboism.sdk.cubism.export.ExportSettingsContributionService",
        ),
    ),
    (
        "dev.turboism.sdk.cubism.textureatlas.",
        (
            "dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession",
            "dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService",
        ),
    ),
    (
        "dev.turboism.sdk.cubism.model.ParameterControllerMarker#selectLock",
        ("cubism.editor-model.parameter-controller.select-lock",),
    ),
    (
        "dev.turboism.sdk.cubism.model.ParameterController",
        (
            "cubism.editor-model.parameter-controller.read",
            "cubism.editor-model.parameter-controller.write",
        ),
    ),
    (
        "dev.turboism.sdk.cubism.model.CubismModel#parameterControllers",
        ("cubism.editor-model.parameter-controller.read",),
    ),
    (
        "dev.turboism.sdk.cubism.model.Rotate3D",
        (
            "cubism.editor-model.rotate-3d.read",
            "cubism.editor-model.rotate-3d.write",
        ),
    ),
    (
        "dev.turboism.sdk.cubism.model.CubismModel#rotate3d",
        ("cubism.editor-model.rotate-3d.read",),
    ),
    (
        "dev.turboism.sdk.cubism.model.Part#",
        ("cubism.editor-model.part-inspector.write",),
    ),
    (
        "dev.turboism.sdk.cubism.model.ArtPath",
        ("cubism.editor-model.art-path-inspector.write",),
    ),
    (
        "dev.turboism.sdk.cubism.id.ArtPathId",
        ("cubism.editor-model.art-path-inspector.write",),
    ),
    (
        "dev.turboism.sdk.cubism.model.CubismModel#artPaths",
        ("cubism.editor-model.art-path-inspector.write",),
    ),
    (
        "dev.turboism.sdk.cubism.model.BlendShapeOperations#artPath",
        ("cubism.editor-model.art-path-inspector.write",),
    ),
    (
        "dev.turboism.sdk.cubism.model.ModelObjectCreateRequest#ArtPath",
        ("cubism.editor-model.art-path-inspector.write",),
    ),
    (
        "dev.turboism.sdk.cubism.externalapp.",
        ("cubism.integration.external-app.command",),
    ),
    (
        "dev.turboism.sdk.cubism.CubismFacade#externalAppLink",
        ("cubism.integration.external-app.command",),
    ),
    (
        "dev.turboism.sdk.cubism.event.ExternalAppLinkStateChangedEvent",
        ("cubism.integration.external-app.command",),
    ),
    (
        "dev.turboism.sdk.cubism.event.ExternalAppLinkLifecycleEvent",
        ("cubism.integration.external-app.command",),
    ),
)

ANNOTATION = re.compile(r"@(?:dev\.turboism\.sdk\.)?CubismEditor\b")
TYPE_DECL = re.compile(r"\b(class|interface|enum|@interface|record)\s+(\w+)")
PACKAGE = re.compile(r"^package\s+([\w.]+)\s*;", re.MULTILINE)
MODIFIER = re.compile(
    r"(?:public|protected|private|static|final|abstract|sealed|non-sealed|strictfp)\s*$"
)
ANNOTATION_TAIL = re.compile(r"@[\w.]+(?:\s*\([^()]*\))?\s*$")


class AnnotationCheckError(Exception):
    """Raised when a checked surface cannot be parsed at all."""


def strip_java(text: str) -> str:
    """Blank comments and literals while preserving offsets."""

    def repl(match: re.Match) -> str:
        return "".join("\n" if c == "\n" else " " for c in match.group(0))

    return re.sub(
        r"//[^\n]*|/\*.*?\*/|\"(?:\\.|[^\"\\])*\"|\'(?:\\.|[^\'\\])*\'",
        repl,
        text,
        flags=re.DOTALL,
    )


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


def type_spans(stripped: str) -> list[tuple[str, str, int, int]]:
    """(kind, name, decl start, body end) for every type declaration."""
    spans: list[tuple[str, str, int, int]] = []
    for match in TYPE_DECL.finditer(stripped):
        kind, name = match.group(1), match.group(2)
        pos = _skip_generics(stripped, match.end())
        if kind == "record":
            pos = _skip_parens(stripped, pos)
            pos = _skip_generics(stripped, pos)
        brace = stripped.find("{", pos)
        semi = stripped.find(";", pos)
        if brace == -1 or (semi != -1 and semi < brace):
            continue
        depth = 0
        i = brace
        while i < len(stripped):
            if stripped[i] == "{":
                depth += 1
            elif stripped[i] == "}":
                depth -= 1
                if depth == 0:
                    break
            i += 1
        if i >= len(stripped):
            raise AnnotationCheckError(f"unbalanced type body for {name}")
        spans.append((kind, name, match.start(), i))
    return spans


def decl_head(stripped: str, start: int) -> str:
    """The modifiers and annotations immediately preceding a declaration."""
    i = start
    while i > 0:
        match = ANNOTATION_TAIL.search(stripped, max(0, i - 400), i)
        if match and match.end() == i:
            i = match.start()
            continue
        match = MODIFIER.search(stripped, max(0, i - 60), i)
        if match and match.end() == i:
            i = match.start()
            continue
        break
    return stripped[i:start]


def _super_type_names(segment: str) -> list[str]:
    """Simple names named by extends/implements clauses of a declaration."""
    names: list[str] = []
    for keyword in ("extends", "implements"):
        match = re.search(rf"\b{keyword}\s+([\w.,\s<>]+?)(?:\bextends\b|\bimplements\b|$)", segment)
        if match:
            names.extend(
                entry.strip().split("<")[0].split()[-1]
                for entry in match.group(1).split(",")
                if entry.strip()
            )
    return names


class SdkTypeIndex:
    """Public type inventory of the ``dev.turboism.sdk.cubism`` tree."""

    def __init__(self) -> None:
        self.types: dict[str, dict] = {}
        self.supers: dict[str, list[str]] = {}

    def load(self, root: Path) -> None:
        base = root / SDK_MAIN
        if not base.is_dir():
            raise AnnotationCheckError(f"{SDK_MAIN}: directory missing")
        for path in sorted(base.rglob("*.java")):
            text = path.read_text(encoding="utf-8")
            package_match = PACKAGE.search(text)
            if package_match is None:
                continue
            package = package_match.group(1)
            if package != SCOPE and not package.startswith(SCOPE + "."):
                continue
            stripped = strip_java(text)
            spans = type_spans(stripped)
            relative = path.relative_to(root).as_posix()
            for kind, name, start, end in spans:
                enclosing = sorted((s for s in spans if s[2] < start < s[3]), key=lambda s: s[2])
                chain = [s[1] for s in enclosing] + [name]
                fqn = package + "." + ".".join(chain)
                head = decl_head(stripped, start)
                public = bool(re.search(r"\bpublic\b", head))
                segment = stripped[start : stripped.find("{", start)]
                self.types[fqn] = {
                    "kind": kind,
                    "public": public,
                    "file": relative,
                    "enclosing": (package + "." + ".".join(chain[:-1]) if len(chain) > 1 else None),
                    "annotated": bool(ANNOTATION.search(head)),
                }
                self.supers[fqn] = _super_type_names(segment)

    def _resolve_super(self, fqn: str, name: str) -> str | None:
        if name in self.types:
            return name
        package = fqn.rsplit(".", 1)[0]
        same_package = package + "." + name
        if same_package in self.types:
            return same_package
        matches = [t for t in self.types if t.rsplit(".", 1)[-1] == name]
        if len(matches) == 1:
            return matches[0]
        return None

    def effectively_annotated(self, fqn: str, seen: set[str] | None = None) -> bool:
        seen = seen or set()
        if fqn in seen:
            return False
        seen.add(fqn)
        info = self.types.get(fqn)
        if info is None:
            return False
        if info["annotated"]:
            return True
        enclosing = info["enclosing"]
        if enclosing and self.effectively_annotated(enclosing, seen):
            return True
        for name in self.supers.get(fqn, []):
            resolved = self._resolve_super(fqn, name)
            # The runtime policy walks interface parents only; a superclass
            # never transfers its declaration. Resolved parents in this index
            # are interfaces by construction: `extends` on an interface names
            # interfaces and `implements` names interfaces; a class's
            # superclass is collected too but filtered here by kind.
            if (
                resolved
                and self.types[resolved]["kind"] in ("interface", "@interface")
                and self.effectively_annotated(resolved, seen)
            ):
                return True
        return False

    def unannotated_public_types(self) -> list[str]:
        return sorted(
            fqn
            for fqn, info in self.types.items()
            if info["public"] and not self.effectively_annotated(fqn)
        )


def load_baseline(root: Path) -> list[str]:
    path = root / BASELINE
    if not path.is_file():
        raise AnnotationCheckError(f"{BASELINE}: baseline missing; create it with --update")
    document = read_json(path)
    if document.get("format") != BASELINE_FORMAT:
        raise AnnotationCheckError(f"{BASELINE}: unexpected format {document.get('format')!r}")
    entries = document.get("unannotatedTypes")
    if not isinstance(entries, list) or not all(isinstance(entry, str) for entry in entries):
        raise AnnotationCheckError(f"{BASELINE}: 'unannotatedTypes' must be a string list")
    if entries != sorted(entries) or len(set(entries)) != len(entries):
        raise AnnotationCheckError(f"{BASELINE}: entries must be unique and sorted")
    return entries


def write_baseline(root: Path, unannotated: list[str]) -> None:
    document = {
        "format": BASELINE_FORMAT,
        "comment": (
            "Frozen backlog of public dev.turboism.sdk.cubism types that predate the "
            "@CubismEditor requirement. Regenerate with "
            "`python3 scripts/check_sdk_cubism_annotations.py --update` only when "
            "annotating entries or deliberately re-baselining; new unannotated "
            "public types fail checkSdkCubismEditorAnnotations until annotated."
        ),
        "scope": SCOPE,
        "unannotatedTypes": sorted(unannotated),
    }
    path = root / BASELINE
    write_json(path, document, ensure_ascii=False, indent=2)


def _load_reviewed_versions(root: Path) -> list[str]:
    path = root / REVIEWED_RELEASES
    if not path.is_file():
        raise AnnotationCheckError(f"{REVIEWED_RELEASES}: file missing")
    document = read_json(path)
    releases = document.get("releases")
    if not isinstance(releases, list) or not releases:
        raise AnnotationCheckError(f"{REVIEWED_RELEASES}: 'releases' must be a non-empty list")
    versions = [
        entry["version"]
        for entry in releases
        if isinstance(entry, dict) and isinstance(entry.get("version"), str)
    ]
    if not versions:
        raise AnnotationCheckError(f"{REVIEWED_RELEASES}: no release versions found")
    return sorted(versions, key=cubism_version_key)


def _load_version_boundaries(root: Path) -> dict[str, set[str]]:
    path = root / VERSION_BOUNDARIES
    if not path.is_file():
        raise AnnotationCheckError(f"{VERSION_BOUNDARIES}: file missing")
    document = read_json(path)
    entries = document.get("boundaries")
    if not isinstance(entries, list):
        raise AnnotationCheckError(f"{VERSION_BOUNDARIES}: 'boundaries' must be a list")
    boundaries: dict[str, set[str]] = {}
    for entry in entries:
        if not isinstance(entry, dict):
            continue
        entry_id = entry.get("id")
        absent_on = entry.get("absentOn")
        if isinstance(entry_id, str) and isinstance(absent_on, list):
            boundaries[entry_id] = {v for v in absent_on if isinstance(v, str)}
    return boundaries


def _load_annotation_exceptions(root: Path) -> list[dict]:
    path = root / MONOTONICITY_EXCEPTIONS
    if not path.is_file():
        return []
    document = read_json(path)
    entries = document.get("exceptions")
    if not isinstance(entries, list):
        raise AnnotationCheckError(f"{MONOTONICITY_EXCEPTIONS}: 'exceptions' must be a list")
    return [
        entry
        for entry in entries
        if isinstance(entry, dict) and entry.get("kind") == "java-annotation"
    ]


def _expand_version_spec(spec: str, reviewed: list[str]) -> set[str]:
    if "-" not in spec:
        return {spec} if spec in reviewed else set()
    low_str, high_str = spec.split("-", 1)
    low = cubism_version_key(low_str) if low_str else None
    high = cubism_version_key(high_str) if high_str else None
    matched: set[str] = set()
    for version in reviewed:
        key = cubism_version_key(version)
        if (low is None or key >= low) and (high is None or key <= high):
            matched.add(version)
    return matched


def _load_verified_capabilities(root: Path, reviewed: list[str]) -> dict[str, set[str]]:
    src_dir = root / VERIFICATION_SRC_DIR
    if not src_dir.is_dir():
        return {}
    verified: dict[str, set[str]] = {}
    for path in sorted(src_dir.glob("*.json")):
        document = read_json(path)
        releases = document.get("releases")
        if not isinstance(releases, dict):
            continue
        base_caps = document.get("base", {}).get("capabilityIds", [])
        per_version: dict[str, set[str]] = {
            version: set(base_caps) for version in releases if isinstance(version, str)
        }
        for field_range in document.get("fieldRanges", []):
            if field_range.get("field") != "capabilityIds":
                continue
            spec = field_range.get("versions")
            value = field_range.get("value")
            if not isinstance(spec, str) or not isinstance(value, list):
                continue
            for version in _expand_version_spec(spec, reviewed):
                if version in per_version:
                    per_version[version] = {c for c in value if isinstance(c, str)}
        for version, caps in per_version.items():
            for cap in caps:
                verified.setdefault(cap, set()).add(version)
    return verified


def check_restrictive_annotations(root: Path) -> list[str]:
    """Fail when any restrictive @CubismEditor lacks matching boundary or exception backing."""
    reviewed = _load_reviewed_versions(root)
    reviewed_set = set(reviewed)
    boundaries = _load_version_boundaries(root)
    exceptions = _load_annotation_exceptions(root)
    verified_caps = _load_verified_capabilities(root, reviewed)
    sdk_entries, accessor_map = parse_sdk_annotations(root, reviewed)

    accessor_returns: dict[str, set[str]] = {}
    for return_fqn, accessors in accessor_map.items():
        for accessor in accessors:
            accessor_returns.setdefault(accessor["api"], set()).add(return_fqn)

    failures: list[str] = []
    for entry in sdk_entries:
        versions = set(entry["versions"])
        missing = reviewed_set - versions
        if not missing:
            continue
        api = entry["api"]
        file_rel = entry["file"]
        backed: set[str] = set()

        # 1. Direct id match (with or without trailing '()').
        backed |= boundaries.get(api, set())
        backed |= boundaries.get(api.rstrip("()"), set())

        # 2. Enclosing type match (nested types and methods on a bounded owner type).
        owner = api.split("#", 1)[0]
        parts = owner.split(".")
        for i in range(len(parts), 0, -1):
            candidate = ".".join(parts[:i])
            if candidate in boundaries:
                backed |= boundaries[candidate]

        # 3. Accessor return type match.
        for return_fqn in accessor_returns.get(api, set()):
            backed |= boundaries.get(return_fqn, set())

        # 4. Family boundary or verification-source coverage match.
        for prefix, boundary_ids in SDK_FAMILY_BOUNDARIES:
            if not api.startswith(prefix):
                continue
            for boundary_id in boundary_ids:
                backed |= boundaries.get(boundary_id, set())
                if boundary_id in verified_caps:
                    backed |= reviewed_set - verified_caps[boundary_id]

        # 5. Sanctioned java-annotation exception match.
        for exc in exceptions:
            if exc.get("path") == file_rel:
                backed |= {v for v in exc.get("missing", []) if isinstance(v, str)}

        unbacked = missing - backed
        if unbacked:
            ordered = ", ".join(sorted(unbacked, key=cubism_version_key))
            failures.append(
                f"unbacked restrictive @CubismEditor on {api} ({file_rel}): "
                f"excludes {ordered} without a matching entry in {VERSION_BOUNDARIES} "
                f"or {MONOTONICITY_EXCEPTIONS}"
            )
    return failures


def run(root: Path, update: bool) -> int:
    index = SdkTypeIndex()
    index.load(root)
    observed = index.unannotated_public_types()
    if update:
        write_baseline(root, observed)
        print(f"updated {BASELINE} with {len(observed)} unannotated public type(s)")
        return 0
    baseline = set(load_baseline(root))
    failures: list[str] = []
    for fqn in observed:
        if fqn not in baseline:
            failures.append(
                f"new unannotated public Cubism SDK type: {fqn} "
                f"(declare @CubismEditor on it or an interface parent)"
            )
    for fqn in sorted(baseline - set(observed)):
        info = index.types.get(fqn)
        if info is None:
            failures.append(
                f"stale baseline entry: {fqn} no longer exists; remove it from {BASELINE}"
            )
        else:
            failures.append(
                f"stale baseline entry: {fqn} is now annotated; remove it from {BASELINE}"
            )
    failures.extend(check_restrictive_annotations(root))
    for failure in failures:
        print(f"FAIL: {failure}")
    if failures:
        print(f"\n{len(failures)} annotation-baseline finding(s)", file=sys.stderr)
        return 1
    print(
        f"PASS: every public {SCOPE} type is @CubismEditor-annotated or baselined "
        f"({len(baseline)} legacy entrant(s) frozen) and every restrictive @CubismEditor "
        f"annotation is backed by verified boundaries"
    )
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("root", nargs="?", default=str(ROOT))
    parser.add_argument("--update", action="store_true")
    args = parser.parse_args(argv)
    try:
        return run(Path(args.root).resolve(), args.update)
    except AnnotationCheckError as exc:
        print(f"FAIL: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
