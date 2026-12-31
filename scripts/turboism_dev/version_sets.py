"""Shared version-set delta computation and Java lazy-accessor formatting.

Computes minimal subset deltas across reviewed Cubism versions and emits lazy
private static Java methods (``cubism<V><Suffix>()``) so generated manifests
such as ``EditorModelVerificationManifest`` stay well below the JVM 64KB
``<clinit>`` bytecode limit.
"""

from __future__ import annotations

from collections.abc import Iterable

MAX_LINE_LENGTH = 120


def version_tag(version: str) -> str:
    """Convert a dotted Cubism version like ``5.3.05`` to ``5_3_05``."""
    return version.replace(".", "_")


def _method_name(name: str) -> str:
    return name[0].lower() + name[1:]


def _escape_java_string(value: str) -> str:
    return value.replace("\\", "\\\\").replace('"', '\\"')


def set_literal(name: str, values: Iterable[str]) -> str:
    """Emit a lazy method returning ``Set.of(...)`` for a canonical set."""
    items_list = [f'"{_escape_java_string(v)}"' for v in values]
    method = _method_name(name)
    if not items_list:
        return f"    private static Set<String> {method}() {{\n        return Set.of();\n    }}"
    items = ",\n                ".join(items_list)
    return (
        f"    private static Set<String> {method}() {{\n"
        f"        return Set.of(\n"
        f"                {items});\n"
        f"    }}"
    )


def set_union(name: str, parent: str, values: Iterable[str]) -> str:
    """Emit a canonical set as a parent set plus version-specific additions."""
    items_list = [f'"{_escape_java_string(v)}"' for v in values]
    method = _method_name(name)
    parent_method = _method_name(parent)
    items = ",\n                        ".join(items_list)
    return (
        f"    private static Set<String> {method}() {{\n"
        f"        return union(\n"
        f"                {parent_method}(),\n"
        f"                Set.of(\n"
        f"                        {items}));\n"
        f"    }}"
    )


def set_delegate(name: str, canonical: str) -> str:
    """Emit a version accessor delegating to a shared canonical set."""
    return (
        f"    private static Set<String> {_method_name(name)}() {{\n"
        f"        return {_method_name(canonical)}();\n"
        f"    }}"
    )


def shared_version_sets(
    versions: list[str],
    values_by_version: dict[str, set[str]],
) -> tuple[
    list[tuple[frozenset[str], list[str]]],
    dict[str, int],
    list[int | None],
]:
    """Group versions by identical set content and pick each group's parent.

    A group reuses the largest proper-subset group as its base and emits only
    the additions. This keeps a nested evolution (for example 5.0 -> 5.3)
    linear in the cumulative delta rather than copying every full set.
    """
    groups: list[tuple[frozenset[str], list[str]]] = []
    by_value: dict[frozenset[str], int] = {}
    version_group: dict[str, int] = {}
    for version in versions:
        value = frozenset(values_by_version[version])
        index = by_value.get(value)
        if index is None:
            index = len(groups)
            by_value[value] = index
            groups.append((value, []))
        groups[index][1].append(version)
        version_group[version] = index
    parents: list[int | None] = []
    for index, (value, _members) in enumerate(groups):
        candidates = [
            (len(other), other_index)
            for other_index, (other, _other_members) in enumerate(groups)
            if other_index != index and other < value
        ]
        parents.append(
            max(candidates, key=lambda candidate: (candidate[0], -candidate[1]))[1]
            if candidates
            else None
        )
    return groups, version_group, parents


def version_set_methods(
    versions: list[str],
    values_by_version: dict[str, set[str]],
    suffix: str,
) -> list[str]:
    """Emit one lazy accessor per version, sharing canonical sets via deltas."""
    groups, version_group, parents = shared_version_sets(versions, values_by_version)
    representatives = [members[0] for _value, members in groups]
    methods: list[str] = []
    for version in versions:
        index = version_group[version]
        name = f"Cubism{version_tag(version)}{suffix}"
        canonical = f"Cubism{version_tag(representatives[index])}{suffix}"
        parent_index = parents[index]
        if version != representatives[index]:
            methods.append(set_delegate(name, canonical))
        elif parent_index is None:
            methods.append(set_literal(name, sorted(groups[index][0])))
        else:
            parent = f"Cubism{version_tag(representatives[parent_index])}{suffix}"
            methods.append(
                set_union(
                    name,
                    parent,
                    sorted(groups[index][0] - groups[parent_index][0]),
                )
            )
    return methods
