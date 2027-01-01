#!/usr/bin/env python3
"""Render deterministic Java handle tables and registry sources for call-site bundles."""

from __future__ import annotations

from typing import TYPE_CHECKING

if TYPE_CHECKING:
    from generate_call_site_bundles import BundleSpec, KindSpec, SubTableRef

REGISTRY_PACKAGE = "dev.turboism.mapping.verification"
MISSING_HANDLE_MESSAGE = "Verified host selector is unavailable in the access plan."


def escape_java(value: str) -> str:
    """Escape a Python string for inclusion in a Java string literal."""
    return (
        value.replace("\\", "\\\\")
        .replace('"', '\\"')
        .replace("\n", "\\n")
        .replace("\r", "\\r")
        .replace("\t", "\\t")
    )


def escape_javadoc(value: str) -> str:
    """Escape Javadoc comment terminators inside generated doc text."""
    return value.replace("*/", "*&#47;")


def _resolve_sub_tables(
    bundle: BundleSpec,
    bundles_by_resource: dict[str, BundleSpec] | None,
    error_cls: type[Exception],
) -> list[tuple[SubTableRef, BundleSpec]]:
    resolved: list[tuple[SubTableRef, BundleSpec]] = []
    if not bundle.sub_tables:
        return resolved
    if bundles_by_resource is None:
        raise error_cls(
            f"{bundle.resource_name}: bundles_by_resource is required when rendering subTables"
        )
    for ref in bundle.sub_tables:
        child = bundles_by_resource.get(ref.resource_name)
        if child is None:
            raise error_cls(
                f"{bundle.resource_name}: subTables.{ref.name} references unknown manifest "
                f"'{ref.resource_name}'"
            )
        resolved.append((ref, child))
    return resolved


def _render_alias_indexes(
    bundle: BundleSpec,
    kind_specs: dict[str, KindSpec],
    lines: list[str],
) -> None:
    for kind_name in bundle.alias_indexes:
        kind = kind_specs[kind_name]
        matching = [entry for entry in bundle.entries if entry.kind.json_name == kind_name]
        lines.extend(
            [
                "    /**",
                f"     * Looks up a prebound {{@link {kind.java_type}}} by verified selector alias.",
                "     *",
                "     * @param alias verified selector alias",
                "     * @return non-null prebound handle",
                "     * @throws VerifiedAccessException if {@code alias} is unknown or unavailable",
                "     */",
                f"    public {kind.java_type} {kind.alias_lookup_method}(final String alias) {{",
                '        Objects.requireNonNull(alias, "alias");',
            ]
        )
        if not matching:
            lines.extend(
                [
                    "        throw new VerifiedAccessException(",
                    "                alias, VerifiedAccessException.FailureKind.RESOLUTION, MISSING_HANDLE_MESSAGE, null);",
                ]
            )
        else:
            lines.append("        return switch (alias) {")
            for entry in matching:
                escaped_alias = escape_java(entry.alias)
                if entry.optional:
                    lines.append(
                        f'            case "{escaped_alias}" -> require({entry.name}, alias);'
                    )
                else:
                    lines.append(f'            case "{escaped_alias}" -> {entry.name};')
            lines.extend(
                [
                    "            default ->",
                    "                throw new VerifiedAccessException(",
                    "                        alias, VerifiedAccessException.FailureKind.RESOLUTION, MISSING_HANDLE_MESSAGE, null);",
                    "        };",
                ]
            )
        lines.extend(["    }", ""])


def render_bundle_java_source(
    bundle: BundleSpec,
    kind_specs: dict[str, KindSpec],
    bundles_by_resource: dict[str, BundleSpec] | None,
    error_cls: type[Exception],
) -> str:
    """Render one strongly-typed AutoCloseable VerifiedCallSiteBundle Java class."""
    resolved_sub_tables = _resolve_sub_tables(bundle, bundles_by_resource, error_cls)

    needs_require = any(entry.optional and entry.strict for entry in bundle.entries) or bool(
        bundle.alias_indexes
    )
    used_types = {entry.kind.java_type for entry in bundle.entries}
    for kind_name in bundle.alias_indexes:
        used_types.add(kind_specs[kind_name].java_type)

    imports = [
        "dev.turboism.mapping.verification.resolver.VerifiedCallSiteBundle",
        "dev.turboism.mapping.verification.resolver.VerifiedMemberResolver",
        "java.util.Objects",
    ]
    if needs_require:
        imports.append("dev.turboism.mapping.verification.resolver.VerifiedAccessException")
    for java_type in sorted(used_types):
        imports.append(f"dev.turboism.mapping.verification.resolver.{java_type}")
    for _, child in resolved_sub_tables:
        imports.append(child.qualified_class_name)
    imports = sorted(set(imports))

    lines: list[str] = [f"package {bundle.package_name};", ""]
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
            f" * {escape_javadoc(bundle.description)}",
            " *",
            f" * <p>Generated at build time from {{@code call-site-bundles/{bundle.resource_name}}}.",
            " * Binds every declared verified handle once through {@link VerifiedCallSiteBundle} and",
            " * releases all handles in reverse order when {@link #close()} is invoked.</p>",
            " */",
            f"public final class {bundle.class_name} implements AutoCloseable {{",
            "",
        ]
    )
    if needs_require:
        lines.append(
            f'    private static final String MISSING_HANDLE_MESSAGE = "{escape_java(MISSING_HANDLE_MESSAGE)}";'
        )
        lines.append("")
    lines.append("    private final VerifiedCallSiteBundle bundle;")

    for ref, child in resolved_sub_tables:
        lines.append(f"    private final {child.class_name} {ref.name};")
    for entry in bundle.entries:
        lines.append(f"    private final {entry.kind.java_type} {entry.name};")

    lines.extend(
        [
            "",
            f"    private {bundle.class_name}(final VerifiedCallSiteBundle bundle) {{",
            '        this.bundle = Objects.requireNonNull(bundle, "bundle");',
        ]
    )

    for ref, child in resolved_sub_tables:
        lines.append(f"        this.{ref.name} = {child.class_name}.bind(bundle);")
    for entry in bundle.entries:
        bind_fn = entry.kind.bind_optional_method if entry.optional else entry.kind.bind_method
        escaped_alias = escape_java(entry.alias)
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
            "    /**",
            f"     * Prebinds all call-site handles declared by {{@code {bundle.resource_name}}} into an",
            "     * existing {@link VerifiedCallSiteBundle} so composed tables share one reverse-order",
            "     * close lifecycle.",
            "     *",
            "     * @param bundle parent call-site bundle",
            "     * @return prebound handle table sharing {@code bundle}'s lifecycle",
            "     */",
            f"    public static {bundle.class_name} bind(final VerifiedCallSiteBundle bundle) {{",
            f"        return new {bundle.class_name}(bundle);",
            "    }",
            "",
        ]
    )

    for ref, child in resolved_sub_tables:
        lines.extend(
            [
                f"    /** @return composed sub-table from {{@code {escape_javadoc(ref.resource_name)}}} */",
                f"    public {child.class_name} {ref.name}() {{",
                f"        return {ref.name};",
                "    }",
                "",
            ]
        )

    for entry in bundle.entries:
        if entry.optional and entry.strict:
            escaped_alias = escape_java(entry.alias)
            lines.extend(
                [
                    f"    /** @return non-null prebound handle for {{@code {escape_javadoc(entry.alias)}}} */",
                    f"    public {entry.kind.java_type} {entry.name}() {{",
                    f'        return require({entry.name}, "{escaped_alias}");',
                    "    }",
                    "",
                    f"    /** @return whether optional handle {{@code {escape_javadoc(entry.alias)}}} is bound */",
                    f"    public boolean has{entry.name[0].upper()}{entry.name[1:]}() {{",
                    f"        return {entry.name} != null;",
                    "    }",
                    "",
                ]
            )
        else:
            optional_note = (
                " (may be {@code null} when absent on the active Cubism version)"
                if entry.optional
                else ""
            )
            lines.extend(
                [
                    f"    /** @return prebound handle for {{@code {escape_javadoc(entry.alias)}}}{optional_note} */",
                    f"    public {entry.kind.java_type} {entry.name}() {{",
                    f"        return {entry.name};",
                    "    }",
                    "",
                ]
            )

    _render_alias_indexes(bundle, kind_specs, lines)

    if needs_require:
        lines.extend(
            [
                "    private static <T> T require(final T handle, final String alias) {",
                "        if (handle == null) {",
                "            throw new VerifiedAccessException(",
                "                    alias, VerifiedAccessException.FailureKind.RESOLUTION, MISSING_HANDLE_MESSAGE, null);",
                "        }",
                "        return handle;",
                "    }",
                "",
            ]
        )

    lines.extend(
        [
            "    /** @return whether the underlying handle bundle has been closed */",
            "    public boolean isClosed() {",
            "        return bundle.isClosed();",
            "    }",
            "",
            "    @Override",
            "    public void close() {",
            "        bundle.close();",
            "    }",
            "}",
            "",
        ]
    )
    return "\n".join(lines)


def render_registry_java_source(bundles: list[BundleSpec]) -> str:
    """Render the central GeneratedCallSiteBundleRegistry for static & 21-JAR verification."""
    by_resource = {bundle.resource_name: bundle for bundle in bundles}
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
        "    /** One composed sub-table entry inside a composite call-site bundle. */",
        "    public record SubTableDescriptor(String name, String resourceName, String qualifiedClassName) {}",
        "",
        "    /** Metadata for one generated call-site bundle class. */",
        "    public record BundleDescriptor(",
        "            String resourceName,",
        "            String packageName,",
        "            String className,",
        "            List<EntryDescriptor> entries,",
        "            List<SubTableDescriptor> subTables) {",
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
        for b_idx in range(len(bundles)):
            b_comma = "," if b_idx + 1 < len(bundles) else ""
            lines.append(f"            bundle{b_idx}(){b_comma}")
        lines.append("    );")
        for b_idx, bundle in enumerate(bundles):
            lines.extend(
                [
                    "",
                    f"    private static BundleDescriptor bundle{b_idx}() {{",
                    "        return new BundleDescriptor(",
                    f'                "{escape_java(bundle.resource_name)}",',
                    f'                "{escape_java(bundle.package_name)}",',
                    f'                "{escape_java(bundle.class_name)}",',
                ]
            )
            if not bundle.entries:
                lines.append("                List.of(),")
            else:
                lines.append("                List.of(")
                for e_idx, entry in enumerate(bundle.entries):
                    e_comma = "," if e_idx + 1 < len(bundle.entries) else ""
                    opt_lit = "true" if entry.optional else "false"
                    lines.append(
                        f'                        new EntryDescriptor("{escape_java(entry.name)}", '
                        f'"{escape_java(entry.alias)}", HandleKind.{entry.kind.enum_name}, {opt_lit}){e_comma}'
                    )
                lines.append("                ),")
            if not bundle.sub_tables:
                lines.append("                List.of());")
            else:
                lines.append("                List.of(")
                for s_idx, sub_ref in enumerate(bundle.sub_tables):
                    s_comma = "," if s_idx + 1 < len(bundle.sub_tables) else ""
                    child = by_resource[sub_ref.resource_name]
                    child_fqcn = f"{child.package_name}.{child.class_name}"
                    lines.append(
                        f'                        new SubTableDescriptor("{escape_java(sub_ref.name)}", '
                        f'"{escape_java(sub_ref.resource_name)}", "{escape_java(child_fqcn)}"){s_comma}'
                    )
                lines.append("                ));")
            lines.append("    }")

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
