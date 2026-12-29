#!/usr/bin/env python3
"""Generate strongly-typed VerifiedCallSiteBundle handle tables from declarative JSON manifests.

Reads declarative call-site bundle definitions from
``runtime/src/main/resources/dev/turboism/mapping/call-site-bundles/*.json``
(schema ``turboism.call-site-bundle/v1``), cross-validates every alias and member kind against the
materialized verification records across all reviewed Cubism Editor releases
(``compatibility/cubism/reviewed-releases.json``), and emits deterministic, ``AutoCloseable``
Java handle tables backed by ``VerifiedCallSiteBundle`` plus a central
``dev.turboism.mapping.verification.GeneratedCallSiteBundleRegistry``.

No obfuscated host symbols are hardcoded in this generator or in any generated Java source:
generated classes bind solely by verified selector alias through ``VerifiedCallSiteBundle``.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from dataclasses import dataclass
from pathlib import Path

SCRIPTS_DIR = Path(__file__).resolve().parent
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

from preview.reviewed_host_artifacts import SOURCE_RELATIVE, load_releases
from turboism_dev.json_io import read_json

BUNDLES_REL = Path("runtime/src/main/resources/dev/turboism/mapping/call-site-bundles")
VERIFICATION_DIR_REL = Path("build/generated/verification")
EXPECTED_FORMAT = "turboism.call-site-bundle/v1"
EXPECTED_SCHEMA_VERSION = 1
ACC_STATIC = 0x0008

REGISTRY_PACKAGE = "dev.turboism.mapping.verification"
REGISTRY_REL = Path("dev/turboism/mapping/verification/GeneratedCallSiteBundleRegistry.java")

PACKAGE_RE = re.compile(r"^[a-z][a-z0-9_]*(?:\.[a-z][a-z0-9_]*)*$")
CLASS_NAME_RE = re.compile(r"^[A-Z][A-Za-z0-9_]*$")
ENTRY_NAME_RE = re.compile(r"^[a-z][A-Za-z0-9_]*$")

RESERVED_ENTRY_NAMES = frozenset(
    {
        "abstract",
        "assert",
        "bind",
        "boolean",
        "break",
        "bundle",
        "byte",
        "case",
        "catch",
        "char",
        "class",
        "close",
        "const",
        "continue",
        "default",
        "do",
        "double",
        "else",
        "enum",
        "equals",
        "extends",
        "false",
        "final",
        "finally",
        "float",
        "for",
        "getClass",
        "goto",
        "hashCode",
        "if",
        "implements",
        "import",
        "instanceof",
        "int",
        "interface",
        "long",
        "native",
        "new",
        "notify",
        "notifyAll",
        "null",
        "package",
        "private",
        "protected",
        "public",
        "return",
        "short",
        "static",
        "strictfp",
        "super",
        "switch",
        "synchronized",
        "this",
        "throw",
        "throws",
        "toString",
        "transient",
        "true",
        "try",
        "void",
        "volatile",
        "wait",
        "while",
    }
)


@dataclass(frozen=True)
class KindSpec:
    """Mapping from JSON handle kind to Java handle type and VerifiedCallSiteBundle binder."""

    json_name: str
    enum_name: str
    java_type: str
    bind_method: str
    bind_optional_method: str
    selector_kind: str
    expect_static: bool | None


KIND_SPECS: dict[str, KindSpec] = {
    spec.json_name: spec
    for spec in (
        KindSpec(
            json_name="method",
            enum_name="METHOD",
            java_type="VerifiedMethodCallSite",
            bind_method="bind",
            bind_optional_method="bindOptional",
            selector_kind="method",
            expect_static=False,
        ),
        KindSpec(
            json_name="staticMethod",
            enum_name="STATIC_METHOD",
            java_type="VerifiedMethodCallSite",
            bind_method="bindStatic",
            bind_optional_method="bindStaticOptional",
            selector_kind="method",
            expect_static=True,
        ),
        KindSpec(
            json_name="constructor",
            enum_name="CONSTRUCTOR",
            java_type="VerifiedConstructorCallSite",
            bind_method="bindConstructor",
            bind_optional_method="bindConstructorOptional",
            selector_kind="constructor",
            expect_static=None,
        ),
        KindSpec(
            json_name="field",
            enum_name="FIELD",
            java_type="VerifiedFieldHandle",
            bind_method="bindField",
            bind_optional_method="bindFieldOptional",
            selector_kind="field",
            expect_static=False,
        ),
        KindSpec(
            json_name="writableField",
            enum_name="WRITABLE_FIELD",
            java_type="VerifiedFieldHandle",
            bind_method="bindWritableField",
            bind_optional_method="bindWritableFieldOptional",
            selector_kind="field",
            expect_static=False,
        ),
        KindSpec(
            json_name="staticField",
            enum_name="STATIC_FIELD",
            java_type="VerifiedFieldHandle",
            bind_method="bindStaticField",
            bind_optional_method="bindStaticFieldOptional",
            selector_kind="field",
            expect_static=True,
        ),
        KindSpec(
            json_name="class",
            enum_name="CLASS",
            java_type="VerifiedClassCheck",
            bind_method="bindClass",
            bind_optional_method="bindClassOptional",
            selector_kind="class",
            expect_static=None,
        ),
    )
}


@dataclass(frozen=True)
class BundleEntry:
    """One strongly-typed handle entry inside a declarative call-site bundle."""

    name: str
    alias: str
    kind: KindSpec
    optional: bool


@dataclass(frozen=True)
class BundleSpec:
    """Validated declarative call-site bundle manifest."""

    resource_name: str
    package_name: str
    class_name: str
    description: str
    entries: tuple[BundleEntry, ...]

    @property
    def relative_java_path(self) -> Path:
        return Path(*self.package_name.split(".")) / f"{self.class_name}.java"


class CallSiteBundleError(ValueError):
    """Raised when a call-site bundle manifest fails schema or cross-version validation."""


def _reject_duplicate_keys(pairs: list[tuple[str, object]]) -> dict[str, object]:
    result: dict[str, object] = {}
    for key, value in pairs:
        if key in result:
            raise CallSiteBundleError(f"duplicate JSON key '{key}'")
        result[key] = value
    return result


def _escape_java(value: str) -> str:
    return (
        value.replace("\\", "\\\\")
        .replace('"', '\\"')
        .replace("\n", "\\n")
        .replace("\r", "\\r")
        .replace("\t", "\\t")
    )


def _escape_javadoc(value: str) -> str:
    return value.replace("*/", "*&#47;")


def parse_bundle_manifest(path: Path, resource_name: str) -> BundleSpec:
    """Load and validate one ``call-site-bundles/*.json`` manifest."""
    try:
        doc = read_json(path, object_pairs_hook=_reject_duplicate_keys)
    except (OSError, ValueError, json.JSONDecodeError) as exc:
        raise CallSiteBundleError(f"{resource_name}: {exc}") from exc

    if not isinstance(doc, dict):
        raise CallSiteBundleError(f"{resource_name}: top-level JSON must be an object")
    if doc.get("format") != EXPECTED_FORMAT:
        raise CallSiteBundleError(
            f"{resource_name}: format must be '{EXPECTED_FORMAT}', found {doc.get('format')!r}"
        )
    if doc.get("schemaVersion") != EXPECTED_SCHEMA_VERSION:
        raise CallSiteBundleError(
            f"{resource_name}: schemaVersion must be {EXPECTED_SCHEMA_VERSION}, "
            f"found {doc.get('schemaVersion')!r}"
        )

    package_name = doc.get("package")
    if not isinstance(package_name, str) or not PACKAGE_RE.fullmatch(package_name):
        raise CallSiteBundleError(f"{resource_name}: invalid package name {package_name!r}")

    class_name = doc.get("className")
    if not isinstance(class_name, str) or not CLASS_NAME_RE.fullmatch(class_name):
        raise CallSiteBundleError(f"{resource_name}: invalid className {class_name!r}")

    description = doc.get("description")
    if not isinstance(description, str) or not description.strip():
        raise CallSiteBundleError(f"{resource_name}: description must be a non-empty string")

    raw_entries = doc.get("entries")
    if not isinstance(raw_entries, dict) or not raw_entries:
        raise CallSiteBundleError(f"{resource_name}: entries must be a non-empty JSON object")

    entries: list[BundleEntry] = []
    for entry_name, raw_entry in raw_entries.items():
        if not isinstance(entry_name, str) or not ENTRY_NAME_RE.fullmatch(entry_name):
            raise CallSiteBundleError(
                f"{resource_name}: entry name {entry_name!r} is not a valid Java field/method name"
            )
        if entry_name in RESERVED_ENTRY_NAMES:
            raise CallSiteBundleError(
                f"{resource_name}: entry name '{entry_name}' is reserved in generated bundle classes"
            )
        if not isinstance(raw_entry, dict):
            raise CallSiteBundleError(f"{resource_name}: entries.{entry_name} must be an object")

        alias = raw_entry.get("alias")
        if not isinstance(alias, str) or not alias.strip():
            raise CallSiteBundleError(
                f"{resource_name}: entries.{entry_name}.alias must be a non-empty string"
            )

        raw_kind = raw_entry.get("kind")
        if not isinstance(raw_kind, str) or raw_kind not in KIND_SPECS:
            allowed = ", ".join(sorted(KIND_SPECS))
            raise CallSiteBundleError(
                f"{resource_name}: entries.{entry_name}.kind must be one of [{allowed}], "
                f"found {raw_kind!r}"
            )

        raw_optional = raw_entry.get("optional", False)
        if not isinstance(raw_optional, bool):
            raise CallSiteBundleError(
                f"{resource_name}: entries.{entry_name}.optional must be a boolean"
            )

        entries.append(
            BundleEntry(
                name=entry_name,
                alias=alias.strip(),
                kind=KIND_SPECS[raw_kind],
                optional=raw_optional,
            )
        )

    return BundleSpec(
        resource_name=resource_name,
        package_name=package_name,
        class_name=class_name,
        description=description.strip(),
        entries=tuple(entries),
    )


def load_selector_index(repo_root: Path) -> dict[str, list[tuple[str, dict[str, object]]]]:
    """Index all materialized verification selectors by alias across reviewed Cubism versions."""
    ver_dir = repo_root / VERIFICATION_DIR_REL
    if not ver_dir.is_dir():
        raise CallSiteBundleError(
            f"missing verification records directory: {ver_dir} "
            "(run :materializeVerificationRecords first)"
        )
    reviewed = {str(rel["version"]) for rel in load_releases(repo_root / SOURCE_RELATIVE)}
    index: dict[str, list[tuple[str, dict[str, object]]]] = {}
    for rec_path in sorted(ver_dir.glob("cubism-*.json")):
        rec = read_json(rec_path)
        version = str(rec.get("cubismVersion", ""))
        if version not in reviewed:
            continue
        for selector in rec.get("selectors", []):
            alias = selector.get("alias")
            if isinstance(alias, str) and alias:
                index.setdefault(alias, []).append((version, selector))
    return index


def validate_bundles_against_records(
    bundles: list[BundleSpec],
    selector_index: dict[str, list[tuple[str, dict[str, object]]]],
) -> None:
    """Verify every bundle entry alias and kind matches materialized verification records."""
    errors: list[str] = []
    seen_fqcn: dict[str, str] = {}
    for bundle in bundles:
        fqcn = f"{bundle.package_name}.{bundle.class_name}"
        if fqcn in seen_fqcn:
            errors.append(
                f"{bundle.resource_name}: duplicate generated class {fqcn} "
                f"(also declared by {seen_fqcn[fqcn]})"
            )
        else:
            seen_fqcn[fqcn] = bundle.resource_name

        for entry in bundle.entries:
            matches = selector_index.get(entry.alias)
            if not matches:
                errors.append(
                    f"{bundle.resource_name}: entries.{entry.name} references unknown alias "
                    f"'{entry.alias}' (not found in any reviewed verification record)"
                )
                continue
            for version, selector in matches:
                actual_kind = selector.get("kind")
                if actual_kind != entry.kind.selector_kind:
                    errors.append(
                        f"{bundle.resource_name}: entries.{entry.name} ('{entry.alias}') declares "
                        f"kind '{entry.kind.json_name}' (expects selector kind "
                        f"'{entry.kind.selector_kind}'), but {version} record has '{actual_kind}'"
                    )
                    break
                if entry.kind.expect_static is not None:
                    raw_flags = selector.get("requiredAccessFlags", 0)
                    req_flags = raw_flags if isinstance(raw_flags, int) else 0
                    is_static = (req_flags & ACC_STATIC) != 0
                    if is_static != entry.kind.expect_static:
                        expected_label = "static" if entry.kind.expect_static else "instance"
                        actual_label = "static" if is_static else "instance"
                        errors.append(
                            f"{bundle.resource_name}: entries.{entry.name} ('{entry.alias}') "
                            f"declares {expected_label} kind '{entry.kind.json_name}', but "
                            f"{version} record marks it {actual_label} (flags={req_flags})"
                        )
                        break

    if errors:
        raise CallSiteBundleError(
            f"call-site bundle validation failed ({len(errors)} error(s)):\n  "
            + "\n  ".join(errors)
        )


def render_bundle_java(bundle: BundleSpec) -> str:
    """Render one strongly-typed AutoCloseable VerifiedCallSiteBundle Java class."""
    used_types = sorted({entry.kind.java_type for entry in bundle.entries})
    imports = [
        "dev.turboism.mapping.verification.VerifiedCallSiteBundle",
        "dev.turboism.mapping.verification.VerifiedMemberResolver",
    ]
    for java_type in used_types:
        imports.append(f"dev.turboism.mapping.verification.{java_type}")
    imports = sorted(set(imports))

    lines: list[str] = [
        f"package {bundle.package_name};",
        "",
    ]
    for imp in imports:
        if (
            not imp.startswith(bundle.package_name + ".")
            or "." in imp[len(bundle.package_name) + 1 :]
        ):
            lines.append(f"import {imp};")
    lines.extend(
        [
            "",
            "/**",
            f" * {_escape_javadoc(bundle.description)}",
            " *",
            f" * <p>Generated at build time from {{@code call-site-bundles/{bundle.resource_name}}}.",
            " * Binds every declared verified handle once through {@link VerifiedCallSiteBundle} and",
            " * releases all handles in reverse order when {@link #close()} is invoked.</p>",
            " */",
            f"public final class {bundle.class_name} implements AutoCloseable {{",
            "",
            "    private final VerifiedCallSiteBundle bundle;",
        ]
    )

    for entry in bundle.entries:
        lines.append(f"    private final {entry.kind.java_type} {entry.name};")

    lines.extend(
        [
            "",
            f"    private {bundle.class_name}(final VerifiedCallSiteBundle bundle) {{",
            "        this.bundle = bundle;",
        ]
    )

    for entry in bundle.entries:
        bind_fn = entry.kind.bind_optional_method if entry.optional else entry.kind.bind_method
        escaped_alias = _escape_java(entry.alias)
        lines.append(f'        this.{entry.name} = bundle.{bind_fn}("{escaped_alias}");')

    lines.extend(
        [
            "    }",
            "",
            "    /**",
            f"     * Prebinds all call-site handles declared by {{@code {bundle.resource_name}}}.",
            "     *",
            "     * @param resolver verified member resolver",
            "     * @return prebound handle table",
            "     */",
            f"    public static {bundle.class_name} bind(final VerifiedMemberResolver resolver) {{",
            f"        return VerifiedCallSiteBundle.build(resolver, {bundle.class_name}::new);",
            "    }",
            "",
        ]
    )

    for entry in bundle.entries:
        optional_note = (
            " (may be {@code null} when absent on the active Cubism version)"
            if entry.optional
            else ""
        )
        lines.extend(
            [
                f"    /** @return prebound handle for {{@code {_escape_javadoc(entry.alias)}}}{optional_note} */",
                f"    public {entry.kind.java_type} {entry.name}() {{",
                f"        return {entry.name};",
                "    }",
                "",
            ]
        )

    lines.extend(
        [
            "    @Override",
            "    public void close() {",
            "        bundle.close();",
            "    }",
            "}",
            "",
        ]
    )
    return "\n".join(lines)


def render_registry_java(bundles: list[BundleSpec]) -> str:
    """Render the central GeneratedCallSiteBundleRegistry for static & 21-JAR verification."""
    lines: list[str] = [
        f"package {REGISTRY_PACKAGE};",
        "",
        "import java.util.List;",
        "",
        "/**",
        " * Generated registry of all declarative {@link VerifiedCallSiteBundle} tables produced at build time.",
        " *",
        " * <p>Consumed by static verification tests to validate every generated bundle entry across",
        " * all reviewed Cubism Editor JARs.</p>",
        " */",
        "public final class GeneratedCallSiteBundleRegistry {",
        "",
        "    /** Declarative handle kind corresponding to {@code turboism.call-site-bundle/v1}. */",
        "    public enum HandleKind {",
        "        METHOD,",
        "        STATIC_METHOD,",
        "        CONSTRUCTOR,",
        "        FIELD,",
        "        WRITABLE_FIELD,",
        "        STATIC_FIELD,",
        "        CLASS",
        "    }",
        "",
        "    /** One generated handle entry inside a call-site bundle. */",
        "    public record EntryDescriptor(String name, String alias, HandleKind kind, boolean optional) {}",
        "",
        "    /** Metadata for one generated call-site bundle class. */",
        "    public record BundleDescriptor(",
        "            String resourceName, String packageName, String className, List<EntryDescriptor> entries) {",
        "        /** @return fully-qualified Java class name */",
        "        public String qualifiedClassName() {",
        '            return packageName + "." + className;',
        "        }",
        "    }",
        "",
    ]

    if not bundles:
        lines.append("    private static final List<BundleDescriptor> BUNDLES = List.of();")
    else:
        lines.append("    private static final List<BundleDescriptor> BUNDLES = List.of(")
        for b_idx, bundle in enumerate(bundles):
            b_comma = "," if b_idx + 1 < len(bundles) else ""
            lines.append("            new BundleDescriptor(")
            lines.append(f'                    "{_escape_java(bundle.resource_name)}",')
            lines.append(f'                    "{_escape_java(bundle.package_name)}",')
            lines.append(f'                    "{_escape_java(bundle.class_name)}",')
            lines.append("                    List.of(")
            for e_idx, entry in enumerate(bundle.entries):
                e_comma = "," if e_idx + 1 < len(bundle.entries) else ""
                opt_lit = "true" if entry.optional else "false"
                lines.append(
                    f'                            new EntryDescriptor("{_escape_java(entry.name)}", '
                    f'"{_escape_java(entry.alias)}", HandleKind.{entry.kind.enum_name}, {opt_lit}){e_comma}'
                )
            lines.append(f"                    )){b_comma}")
        lines.append("    );")

    lines.extend(
        [
            "",
            "    private GeneratedCallSiteBundleRegistry() {}",
            "",
            "    /** @return immutable list of all generated call-site bundle descriptors */",
            "    public static List<BundleDescriptor> all() {",
            "        return BUNDLES;",
            "    }",
            "}",
            "",
        ]
    )
    return "\n".join(lines)


def collect_bundles(repo_root: Path) -> list[BundleSpec]:
    """Discover and parse all call-site bundle manifests in deterministic order."""
    bundles_dir = repo_root / BUNDLES_REL
    if not bundles_dir.is_dir():
        return []
    specs: list[BundleSpec] = []
    for path in sorted(bundles_dir.glob("*.json")):
        specs.append(parse_bundle_manifest(path, path.name))
    return specs


def render_all(repo_root: Path, out_dir: Path) -> int:
    """Validate all manifests and render deterministic Java sources under ``out_dir``."""
    bundles = collect_bundles(repo_root)
    if bundles:
        selector_index = load_selector_index(repo_root)
        validate_bundles_against_records(bundles, selector_index)

    rendered: dict[Path, str] = {}
    for bundle in bundles:
        rendered[out_dir / bundle.relative_java_path] = render_bundle_java(bundle)
    rendered[out_dir / REGISTRY_REL] = render_registry_java(bundles)

    # Remove stale generated Java files no longer produced by any manifest.
    if out_dir.is_dir():
        expected_paths = set(rendered)
        for existing in sorted(out_dir.rglob("*.java")):
            if existing not in expected_paths:
                existing.unlink()

    for target, content in sorted(rendered.items()):
        target.parent.mkdir(parents=True, exist_ok=True)
        if not target.is_file() or target.read_text(encoding="utf-8") != content:
            target.write_text(content, encoding="utf-8")

    return len(rendered)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Validate declarative call-site bundle JSON manifests and render Java handle tables."
    )
    parser.add_argument("repo_root", type=Path, help="Repository root directory")
    parser.add_argument(
        "mode",
        choices=("render", "--check"),
        help="'render' generates Java sources under --out; '--check' validates manifests only",
    )
    parser.add_argument("--out", type=Path, help="Output root directory for rendered Java sources")
    args = parser.parse_args(argv)

    repo_root = args.repo_root.resolve()
    try:
        if args.mode == "--check":
            bundles = collect_bundles(repo_root)
            if bundles:
                selector_index = load_selector_index(repo_root)
                validate_bundles_against_records(bundles, selector_index)
            print(f"validated {len(bundles)} declarative call-site bundle manifest(s)")
            return 0
        if args.out is None:
            parser.error("render mode requires --out DIR")
        count = render_all(repo_root, args.out.resolve())
        print(f"rendered {count} generated call-site bundle source(s)")
        return 0
    except CallSiteBundleError as exc:
        print(f"generate_call_site_bundles: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
