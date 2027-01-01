#!/usr/bin/env python3
"""Track when each SDK member first shipped and verify plugin API floors against it.

--write  rebuild compatibility/sdk-api-since.json from the release tags plus the working tree
--check  compare each plugin's `turboismApi` lower bound with the newest SDK member it links, and
         reject a changed SDK surface inside an already released MAJOR.MINOR.PATCH
"""

from __future__ import annotations

import argparse
import ast
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path
from typing import Any

from turboism_dev.versions import framework_version

_ROOT_CANDIDATE = next(
    (
        p
        for p in Path(__file__).resolve().parents
        if (p / "gradle/common-java.gradle.kts").is_file()
        or ((p / "settings.gradle.kts").is_file() and (p / "scripts").is_dir())
    ),
    None,
)
if _ROOT_CANDIDATE is None:
    raise ValueError(f"no Turboism repository root above {Path(__file__).resolve()}")
ROOT: Path = _ROOT_CANDIDATE
SINCE_FILE = ROOT / "compatibility/sdk-api-since.json"
PYTHON_SINCE_FILE = ROOT / "compatibility/python-sdk-api-since.json"
HELPER = ROOT / "scripts/SdkApiRefs.java"
FORMAT = "turboism.sdk-api-since"
PYTHON_FORMAT = "turboism.python-sdk-api-since"
BASELINE = "0.67.0"
PYTHON_BASELINE = "0.70.0"
TAG = re.compile(r"^v(\d+\.\d+\.\d+)(?:-beta\.(\d+))?$")
NEWLINE = "\n"
# The frozen public SDK surfaces. A published base version keeps these files byte for byte.
SURFACE_FILE = "sdk/api-contracts/current.txt"
PYTHON_SURFACE_FILE = "sdk/api-contracts/python-current.json"
# Rank of a stable tag, above every beta of the same base version.
STABLE_RANK = 10**9


def version_key(version: str) -> tuple[int, ...]:
    """Handle version key for version."""
    return tuple(int(part) for part in version.split("."))


def rank_of(match: re.Match[str]) -> int:
    """Return the release rank of a matched tag: beta number, or stable rank for a stable tag."""
    return STABLE_RANK if match.group(2) is None else int(match.group(2))


def release_tags(tags: list[str]) -> list[tuple[str, str]]:
    """Return (api version, tag) per base from the baseline on, taking the tag that froze its surface.

    A stable release freezes the SDK surface of its MAJOR.MINOR.PATCH. A base without a stable
    release freezes at its first beta, because those betas shipped. A member that appears only
    in a later tag of a frozen base is attributed to the next base version that contains it.
    Nightly tags are ignored.
    """
    frozen: dict[str, tuple[int, str]] = {}
    for tag in tags:
        match = TAG.match(tag)
        if not match or version_key(match.group(1)) < version_key(BASELINE):
            continue
        rank = rank_of(match)
        base = match.group(1)
        current = frozen.get(base)
        if current is None:
            frozen[base] = (rank, tag)
        elif current[0] == STABLE_RANK:
            continue
        elif rank == STABLE_RANK or rank < current[0]:
            frozen[base] = (rank, tag)
    return [(base, frozen[base][1]) for base in sorted(frozen, key=version_key)]


def surface_failures(frozen: str, current: str, base: str, tag: str) -> list[str]:
    """Report SDK surface differences against the release that froze one base version."""
    old, new = set(frozen.splitlines()), set(current.splitlines())
    added, removed = sorted(new - old), sorted(old - new)
    if not added and not removed:
        return []
    sample = (added or removed)[0].split("\t", 2)[:2]
    return [
        f"{SURFACE_FILE} adds {len(added)} and removes {len(removed)} entries after {tag}, "
        f"the first release of {base}. First difference: {' '.join(sample)[:120]}. "
        "Ship SDK surface changes only in a new MAJOR.MINOR.PATCH. "
        "Bump turboismFrameworkVersion in gradle/common-java.gradle.kts."
    ]


def python_surface_failures(frozen: str, current: str, base: str, tag: str) -> list[str]:
    """Report Python SDK surface differences against the release that froze one base version."""
    if frozen == current:
        return []
    try:
        old_obj = json.loads(frozen)
        new_obj = json.loads(current)
        if old_obj == new_obj:
            return []
        old_keys = set(enumerate_python_surface(old_obj))
        new_keys = set(enumerate_python_surface(new_obj))
        added, removed = sorted(new_keys - old_keys), sorted(old_keys - new_keys)
        if added or removed:
            first_diff = (added or removed)[0]
            detail = (
                f"adds {len(added)} and removes {len(removed)} entries "
                f"(first difference: {first_diff[:120]})"
            )
        else:
            detail = "modifies existing symbol metadata/signatures"
    except (ValueError, json.JSONDecodeError):
        detail = "differs from frozen snapshot"
    return [
        (
            f"{PYTHON_SURFACE_FILE} {detail} after {tag}, "
            f"the first release of {base}. "
            "Ship Python SDK surface changes only in a new MAJOR.MINOR.PATCH. "
            "Bump turboismFrameworkVersion in gradle/common-java.gradle.kts."
        )
    ]


def surface_freeze() -> tuple[str, str] | None:
    """Return the base version and the tag that froze its surface, or None when it is unreleased."""
    base = framework_version(ROOT)
    tags = subprocess.run(
        ["git", "tag", "-l", "v*"], cwd=ROOT, capture_output=True, text=True, check=True
    ).stdout.split()
    tag = dict(release_tags(tags)).get(base)
    return (base, tag) if tag else None


def base_surface_failures() -> list[str]:
    """Compare the working tree Java and Python SDK surfaces with the tag that froze the base version."""
    freeze = surface_freeze()
    if freeze is None:
        return []
    base, tag = freeze
    failures: list[str] = []
    frozen = subprocess.run(
        ["git", "show", f"{tag}:{SURFACE_FILE}"],
        cwd=ROOT,
        capture_output=True,
        text=True,
        check=False,
    )
    if frozen.returncode == 0:
        failures.extend(
            surface_failures(
                frozen.stdout, (ROOT / SURFACE_FILE).read_text(encoding="utf-8"), base, tag
            )
        )
    py_surface_path = ROOT / PYTHON_SURFACE_FILE
    if py_surface_path.is_file():
        frozen_py = subprocess.run(
            ["git", "show", f"{tag}:{PYTHON_SURFACE_FILE}"],
            cwd=ROOT,
            capture_output=True,
            text=True,
            check=False,
        )
        if frozen_py.returncode == 0:
            failures.extend(
                python_surface_failures(
                    frozen_py.stdout, py_surface_path.read_text(encoding="utf-8"), base, tag
                )
            )
    return failures


def java_binary() -> str:
    """Handle java binary."""
    home = os.environ.get("JAVA_HOME")
    return str(Path(home) / "bin/java") if home else shutil.which("java") or "java"


def run_helper(*args: str) -> list[str]:
    """Run helper."""
    result = subprocess.run(
        [java_binary(), str(HELPER), *args], capture_output=True, text=True, check=False
    )
    if result.returncode != 0:
        raise RuntimeError(f"SdkApiRefs {args[0]} failed:\n{result.stderr}")
    return result.stdout.splitlines()


def compile_sdk(sources: Path, out: Path) -> None:
    """Compile one SDK snapshot through a javac argument file.

    The SDK has more sources than a Windows command line can carry, so the file list always travels
    in an argument file. Paths use forward slashes because javac treats a backslash as an escape.
    """
    files = sorted(str(path).replace("\\", "/") for path in sources.rglob("*.java"))
    out.mkdir(parents=True, exist_ok=True)
    out_argument = str(out).replace("\\", "/")
    argfile = out.parent / f"{out.name}-sources.txt"
    argfile.write_text(NEWLINE.join(f'"{path}"' for path in files) + NEWLINE, encoding="utf-8")
    subprocess.run(
        [
            str(Path(java_binary()).with_name("javac")),
            "-nowarn",
            "-proc:none",
            "-encoding",
            "UTF-8",
            "-d",
            out_argument,
            f"@{str(argfile).replace(chr(92), '/')}",
        ],
        check=True,
        capture_output=True,
    )


def class_of(key: str) -> str:
    """Handle class of for key."""
    return key.split("#", 1)[0]


def build_since(snapshots: list[tuple[str, list[str]]]) -> dict:
    """snapshots: ordered (api version, member keys). Keys first seen after the baseline are recorded."""
    first: dict[str, str] = {}
    for version, keys in snapshots:
        for key in keys:
            first.setdefault(key, version)
    classes = {key: v for key, v in first.items() if "#" not in key and v != BASELINE}
    members = {
        key: v
        for key, v in first.items()
        if "#" in key and v != BASELINE and v != classes.get(class_of(key))
    }
    return {
        "format": FORMAT,
        "baseline": BASELINE,
        "classes": dict(sorted(classes.items())),
        "members": dict(sorted(members.items())),
    }


def since_of(table: dict, key: str) -> str:
    """Handle since of for table, key."""
    return table["members"].get(key) or table["classes"].get(class_of(key)) or table["baseline"]


def enumerate_python_surface(surface: dict[str, Any]) -> list[str]:
    """Enumerate canonical Python SDK symbol and member keys from a python-current.json surface."""
    keys: set[str] = set()
    for mod_name, mod_data in surface.get("modules", {}).items():
        keys.add(mod_name)
        for exp in mod_data.get("exports", []):
            keys.add(f"{mod_name}#{exp}")
        for cname in mod_data.get("constants", {}):
            keys.add(f"{mod_name}#{cname}")
        for fname in mod_data.get("functions", {}):
            keys.add(f"{mod_name}#{fname}")
        for cls_name, cls_data in mod_data.get("classes", {}).items():
            cls_key = f"{mod_name}.{cls_name}"
            keys.add(cls_key)
            for fld_name in cls_data.get("fields", {}):
                keys.add(f"{cls_key}#{fld_name}")
            for mname in cls_data.get("methods", {}):
                keys.add(f"{cls_key}#{mname}")
    return sorted(keys)


def build_python_since(
    snapshots: list[tuple[str, list[str]]],
    *,
    baseline: str = PYTHON_BASELINE,
) -> dict[str, Any]:
    """Build a Python SDK symbol/member first-release index from ordered (version, keys) snapshots."""
    first: dict[str, str] = {}
    for version, keys in snapshots:
        for key in keys:
            first.setdefault(key, version)
    symbols = {key: v for key, v in first.items() if "#" not in key and v != baseline}
    members = {
        key: v
        for key, v in first.items()
        if "#" in key and v != baseline and v != symbols.get(class_of(key))
    }
    return {
        "format": PYTHON_FORMAT,
        "baseline": baseline,
        "symbols": dict(sorted(symbols.items())),
        "members": dict(sorted(members.items())),
    }


def python_since_of(table: dict[str, Any], key: str) -> str:
    """Return the first-release version of a canonical Python SDK symbol or member key."""
    if "#" in key:
        member_ver = table.get("members", {}).get(key)
        if member_ver is not None:
            return member_ver
    sym_ver = table.get("symbols", {}).get(class_of(key))
    if sym_ver is not None:
        return sym_ver
    return str(table.get("baseline", PYTHON_BASELINE))


def _resolve_attr_chain(node: ast.AST) -> list[str] | None:
    parts: list[str] = []
    cur: ast.AST = node
    while isinstance(cur, ast.Attribute):
        parts.append(cur.attr)
        cur = cur.value
    if isinstance(cur, ast.Name):
        parts.append(cur.id)
        parts.reverse()
        return parts
    return None


def _extract_python_file_sdk_refs(source: str, filename: str = "<plugin>") -> set[str]:
    """Extract canonical ``turboism.*`` symbol/member references from one Python source via AST."""
    tree = ast.parse(source, filename=filename)
    refs: set[str] = set()
    # Local name -> ("module", "turboism.foo") | ("symbol", "turboism.foo", "Bar")
    env: dict[str, tuple[str, str, str | None]] = {}
    # Local variable -> ("turboism.foo.Bar") for simple typed/constructed instances
    var_types: dict[str, str] = {}

    def _record_chain(parts: list[str]) -> str | None:
        if not parts:
            return None
        root = parts[0]
        if root in var_types:
            owner = var_types[root]
            refs.add(owner)
            if len(parts) >= 2:
                refs.add(f"{owner}#{parts[1]}")
            return owner
        binding = env.get(root)
        if binding is None:
            return None
        kind, mod, sym = binding
        if kind == "module":
            refs.add(mod)
            if len(parts) == 1:
                return mod
            # Could be submodule or symbol in module
            cand_sym = f"{mod}.{parts[1]}"
            refs.add(f"{mod}#{parts[1]}")
            refs.add(cand_sym)
            if len(parts) >= 3:
                # Either nested class/module or class member
                refs.add(f"{cand_sym}#{parts[2]}")
                nested = ".".join([mod, *parts[1:-1]])
                refs.add(nested)
                refs.add(f"{nested}#{parts[-1]}")
                return ".".join([mod, *parts[1:]])
            return cand_sym
        assert sym is not None
        owner = f"{mod}.{sym}"
        refs.add(mod)
        refs.add(f"{mod}#{sym}")
        refs.add(owner)
        if len(parts) >= 2:
            refs.add(f"{owner}#{parts[1]}")
            if len(parts) >= 3:
                nested = ".".join([owner, *parts[1:-1]])
                refs.add(nested)
                refs.add(f"{nested}#{parts[-1]}")
        return owner

    for node in ast.walk(tree):
        if isinstance(node, ast.Import):
            for alias in node.names:
                if alias.name == "turboism" or alias.name.startswith("turboism."):
                    refs.add(alias.name)
                    bound = alias.asname or alias.name.split(".", 1)[0]
                    target_mod = alias.name if alias.asname else alias.name.split(".", 1)[0]
                    env[bound] = ("module", target_mod, None)
        elif isinstance(node, ast.ImportFrom):
            mod = node.module or ""
            if mod == "turboism" or mod.startswith("turboism."):
                refs.add(mod)
                for alias in node.names:
                    if alias.name == "*":
                        continue
                    bound = alias.asname or alias.name
                    env[bound] = ("symbol", mod, alias.name)
                    refs.add(f"{mod}#{alias.name}")
                    refs.add(f"{mod}.{alias.name}")

    # Second pass: track simple local variable type annotations and constructor assignments
    for node in ast.walk(tree):
        if isinstance(node, ast.AnnAssign) and isinstance(node.target, ast.Name):
            ann_parts = _resolve_attr_chain(node.annotation)
            if ann_parts:
                resolved = _record_chain(ann_parts)
                if resolved and resolved.startswith("turboism."):
                    var_types[node.target.id] = resolved
        elif isinstance(node, ast.arg) and node.annotation is not None:
            ann_parts = _resolve_attr_chain(node.annotation)
            if ann_parts:
                resolved = _record_chain(ann_parts)
                if resolved and resolved.startswith("turboism."):
                    var_types[node.arg] = resolved
        elif isinstance(node, ast.Assign) and isinstance(node.value, ast.Call):
            call_parts = _resolve_attr_chain(node.value.func)
            if call_parts:
                resolved = _record_chain(call_parts)
                if resolved and resolved.startswith("turboism."):
                    for tgt in node.targets:
                        if isinstance(tgt, ast.Name):
                            var_types[tgt.id] = resolved

    # Third pass: record all attribute chains and bare symbol references
    for node in ast.walk(tree):
        if isinstance(node, ast.Attribute):
            parts = _resolve_attr_chain(node)
            if parts:
                _record_chain(parts)
        elif isinstance(node, ast.Name) and node.id in env:
            _record_chain([node.id])

    return refs


def extract_python_plugin_sdk_refs(plugin_dir: Path) -> set[str]:
    """Scan all first-party ``.py`` files in a Python plugin directory for ``turboism`` SDK refs."""
    refs: set[str] = set()
    skip_dirs = {"vendor", "__pycache__", ".venv", "venv", ".git"}
    for py_file in sorted(plugin_dir.rglob("*.py")):
        rel_parts = py_file.relative_to(plugin_dir).parts
        if any(part in skip_dirs or part.startswith(".") for part in rel_parts[:-1]):
            continue
        refs.update(
            _extract_python_file_sdk_refs(
                py_file.read_text(encoding="utf-8"),
                filename=str(py_file),
            )
        )
    return refs


def python_plugin_floors(
    python_table: dict[str, Any],
    plugin_refs: dict[str, set[str]],
) -> dict[str, tuple[str, list[str]]]:
    """Compute required minimum ``turboismApi`` version and culprits per Python plugin."""
    baseline = str(python_table.get("baseline", PYTHON_BASELINE))
    floors: dict[str, tuple[str, list[str]]] = {}
    for plugin, refs in sorted(plugin_refs.items()):
        best_ver = baseline
        culprits: list[str] = []
        for ref in sorted(refs):
            need = python_since_of(python_table, ref)
            if version_key(need) > version_key(best_ver):
                best_ver = need
                culprits = [ref]
            elif (
                need == best_ver and need != baseline and len(culprits) < 3 and ref not in culprits
            ):
                culprits.append(ref)
        floors[plugin] = (best_ver, culprits)
    return floors


def declared_python_lower(plugin_dir: Path) -> str:
    """Read the lower bound of ``turboismApi`` from a Python plugin's ``plugin.json``."""
    manifest_path = plugin_dir / "plugin.json"
    data = json.loads(manifest_path.read_text(encoding="utf-8"))
    api = data.get("turboismApi")
    if not isinstance(api, str) or not api.strip():
        raise ValueError(f"{manifest_path}: missing required 'turboismApi' version range")
    cleaned = api.strip()
    if cleaned[0] in "[(" and "," in cleaned:
        return cleaned[1:-1].split(",", 1)[0].strip()
    return cleaned


def load_python_since_table(since_path: Path | None = None) -> dict[str, Any]:
    """Load a committed Python since table or build one on the fly from git release tags."""
    target = since_path or PYTHON_SINCE_FILE
    if target.is_file():
        table = json.loads(target.read_text(encoding="utf-8"))
        if table.get("format") != PYTHON_FORMAT:
            raise ValueError(f"{target}: unexpected format")
        return table
    tags = subprocess.run(
        ["git", "tag", "-l", "v*"], cwd=ROOT, capture_output=True, text=True, check=False
    ).stdout.split()
    snapshots: list[tuple[str, list[str]]] = []
    for base, tag in release_tags(tags):
        shown = subprocess.run(
            ["git", "show", f"{tag}:{PYTHON_SURFACE_FILE}"],
            cwd=ROOT,
            capture_output=True,
            text=True,
            check=False,
        )
        if shown.returncode == 0 and shown.stdout.strip():
            snapshots.append((base, enumerate_python_surface(json.loads(shown.stdout))))
    cur_surface = ROOT / PYTHON_SURFACE_FILE
    if cur_surface.is_file():
        snapshots.append(
            (
                framework_version(ROOT),
                enumerate_python_surface(json.loads(cur_surface.read_text(encoding="utf-8"))),
            )
        )
    return build_python_since(snapshots)


def check_python_plugins(
    python_table: dict[str, Any],
    python_plugins: list[str],
) -> list[str]:
    """Verify every managed Python plugin's ``turboismApi`` lower bound covers its AST SDK refs."""
    failures: list[str] = []
    refs_by_plugin: dict[str, set[str]] = {}
    dirs_by_plugin: dict[str, Path] = {}
    for entry in python_plugins:
        plugin, raw_dir = entry.split("=", 1)
        pdir = Path(raw_dir)
        dirs_by_plugin[plugin] = pdir
        refs_by_plugin[plugin] = extract_python_plugin_sdk_refs(pdir)
    floors = python_plugin_floors(python_table, refs_by_plugin)
    for plugin in sorted(dirs_by_plugin):
        need, culprits = floors.get(
            plugin, (str(python_table.get("baseline", PYTHON_BASELINE)), [])
        )
        try:
            lower = declared_python_lower(dirs_by_plugin[plugin])
        except ValueError as err:
            failures.append(f"python plugin {plugin}: {err}")
            continue
        if version_key(lower) < version_key(need):
            failures.append(
                f"python plugin {plugin}: turboismApi starts at {lower} but it references Python SDK "
                f"members added in {need} ({', '.join(culprits)})"
            )
    return failures


def write() -> int:
    """Handle write."""
    tags = subprocess.run(
        ["git", "tag", "-l", "v*"], cwd=ROOT, capture_output=True, text=True, check=True
    ).stdout.split()
    current = framework_version(ROOT)
    selected = release_tags(tags)
    if not selected:
        print("No release tags found; fetch tags first (git fetch --tags).", file=sys.stderr)
        return 1
    with tempfile.TemporaryDirectory() as tmp:
        work = Path(tmp)
        snapshots = []
        for base, tag in selected:
            sources = work / f"{tag}-src"
            sources.mkdir()
            archive = subprocess.run(
                ["git", "archive", tag, "sdk/src/main/java"],
                cwd=ROOT,
                capture_output=True,
                check=True,
            ).stdout
            subprocess.run(["tar", "-x", "-C", str(sources)], input=archive, check=True)
            out = work / f"{tag}-out"
            compile_sdk(sources / "sdk/src/main/java", out)
            snapshots.append((base, run_helper("enumerate", str(out))))
        head_out = work / "head-out"
        compile_sdk(ROOT / "sdk/src/main/java", head_out)
        snapshots.append((current, run_helper("enumerate", str(head_out))))
    table = build_since(snapshots)
    SINCE_FILE.write_text(json.dumps(table, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(
        f"Wrote {SINCE_FILE.relative_to(ROOT)}: {len(table['classes'])} classes, {len(table['members'])} members after {BASELINE}."
    )
    return 0


def declared_lower(plugin: str) -> str:
    """Handle declared lower for plugin."""
    descriptor = ROOT / "plugins" / plugin / "src/main/resources/META-INF/turboism/plugin.json"
    api = json.loads(descriptor.read_text(encoding="utf-8"))["turboismApi"]
    return api[1:-1].split(",")[0]


def plugin_floors(table: dict, lines: list[str]) -> dict[str, tuple[str, list[str]]]:
    """Handle plugin floors for table, lines."""
    floors: dict[str, tuple[str, list[str]]] = {}
    for line in lines:
        plugin, owner, candidates = line.split("\t")
        keys = candidates.split(" ")
        resolved = [key for key in keys[1:] if not key.startswith("UNRESOLVED")]
        need = since_of(table, keys[0])
        if resolved:
            need = max(
                need,
                min((since_of(table, key) for key in resolved), key=version_key),
                key=version_key,
            )
        label = resolved[0] if resolved else owner
        best = floors.get(plugin)
        if best is None or version_key(need) > version_key(best[0]):
            floors[plugin] = (need, [label])
        elif need == best[0] and len(best[1]) < 3:
            best[1].append(label)
    return floors


def check(
    sdk_classes: str | None,
    plugins: list[str],
    python_plugins: list[str] | None = None,
    python_since_path: str | None = None,
) -> int:
    """Handle check for sdk_classes, plugins, python_plugins."""
    freeze = surface_freeze()
    failures = base_surface_failures()
    if sdk_classes or plugins:
        if sdk_classes is None:
            raise ValueError("--sdk-classes is required when checking Java plugins")
        table = json.loads(SINCE_FILE.read_text(encoding="utf-8"))
        if table.get("format") != FORMAT:
            raise ValueError(f"{SINCE_FILE}: unexpected format")
        floors = plugin_floors(table, run_helper("refs", sdk_classes, *plugins))
        for entry in plugins:
            plugin = entry.split("=", 1)[0]
            need, culprits = floors.get(plugin, (table["baseline"], []))
            lower = declared_lower(plugin)
            if version_key(lower) < version_key(need):
                failures.append(
                    f"plugins/{plugin}: turboismApi starts at {lower} but it links SDK members "
                    f"added in {need} ({', '.join(culprits)})"
                )
    py_plugins = list(python_plugins or [])
    if py_plugins:
        py_table = load_python_since_table(Path(python_since_path) if python_since_path else None)
        failures.extend(check_python_plugins(py_table, py_plugins))
    if failures:
        print("\n".join(failures), file=sys.stderr)
        return 1
    checked_parts: list[str] = []
    if plugins:
        checked_parts.append(f"{len(plugins)} Java plugins")
    if py_plugins:
        checked_parts.append(f"{len(py_plugins)} Python plugins")
    summary = ", ".join(checked_parts) or "0 plugins"
    print(f"Plugin API floors cover every linked SDK member ({summary} checked).")
    if freeze is None:
        print(f"SDK surface of {framework_version(ROOT)} is unreleased and may still grow.")
    else:
        print(f"SDK surface of {freeze[0]} matches {freeze[1]}.")
    return 0


def main() -> int:
    """CLI entry point for sdk_api_since.py."""
    parser = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    parser.add_argument("--write", action="store_true")
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--sdk-classes", help="compiled SDK classes directory (--check)")
    parser.add_argument("--plugin", action="append", default=[], metavar="NAME=CLASSES_DIR")
    parser.add_argument(
        "--python-plugin",
        action="append",
        default=[],
        metavar="NAME=PLUGIN_DIR",
        help="managed Python plugin directory to verify against Python SDK since index (--check)",
    )
    parser.add_argument(
        "--python-since",
        help="optional path to python-sdk-api-since.json (--check)",
    )
    args = parser.parse_args()
    if args.write == args.check:
        parser.error("choose exactly one of --write or --check")
    return (
        write()
        if args.write
        else check(args.sdk_classes, args.plugin, args.python_plugin, args.python_since)
    )


if __name__ == "__main__":
    raise SystemExit(main())
