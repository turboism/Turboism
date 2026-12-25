#!/usr/bin/env python3
"""Track when each SDK member first shipped and verify plugin API floors against it.

--write  rebuild compatibility/sdk-api-since.json from the release tags plus the working tree
--check  compare each plugin's `turboismApi` lower bound with the newest SDK member it links, and
         reject a changed SDK surface inside an already released MAJOR.MINOR.PATCH
"""

from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

from turboism_dev.versions import framework_version

ROOT = Path(__file__).resolve().parents[1]
SINCE_FILE = ROOT / "compatibility/sdk-api-since.json"
HELPER = ROOT / "scripts/SdkApiRefs.java"
FORMAT = "turboism.sdk-api-since"
BASELINE = "0.67.0"
TAG = re.compile(r"^v(\d+\.\d+\.\d+)(?:-beta\.(\d+))?$")
NEWLINE = "\n"
# The frozen public SDK surface. A published base version keeps this file byte for byte.
SURFACE_FILE = "sdk/api-contracts/current.txt"
# Rank of a stable tag, above every beta of the same base version.
STABLE_RANK = 10**9


def version_key(version: str) -> tuple[int, ...]:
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


def surface_freeze() -> tuple[str, str] | None:
    """Return the base version and the tag that froze its surface, or None when it is unreleased."""
    base = framework_version(ROOT)
    tags = subprocess.run(
        ["git", "tag", "-l", "v*"], cwd=ROOT, capture_output=True, text=True, check=True
    ).stdout.split()
    tag = dict(release_tags(tags)).get(base)
    return (base, tag) if tag else None


def base_surface_failures() -> list[str]:
    """Compare the working tree SDK surface with the tag that froze the declared base version."""
    freeze = surface_freeze()
    if freeze is None:
        return []
    base, tag = freeze
    frozen = subprocess.run(
        ["git", "show", f"{tag}:{SURFACE_FILE}"],
        cwd=ROOT,
        capture_output=True,
        text=True,
        check=False,
    )
    if frozen.returncode != 0:
        return []
    return surface_failures(
        frozen.stdout, (ROOT / SURFACE_FILE).read_text(encoding="utf-8"), base, tag
    )


def java_binary() -> str:
    home = os.environ.get("JAVA_HOME")
    return str(Path(home) / "bin/java") if home else shutil.which("java") or "java"


def run_helper(*args: str) -> list[str]:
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
    return table["members"].get(key) or table["classes"].get(class_of(key)) or table["baseline"]


def write() -> int:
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
    descriptor = ROOT / "plugins" / plugin / "src/main/resources/META-INF/turboism/plugin.json"
    api = json.loads(descriptor.read_text(encoding="utf-8"))["turboismApi"]
    return api[1:-1].split(",")[0]


def plugin_floors(table: dict, lines: list[str]) -> dict[str, tuple[str, list[str]]]:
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


def check(sdk_classes: str, plugins: list[str]) -> int:
    table = json.loads(SINCE_FILE.read_text(encoding="utf-8"))
    if table.get("format") != FORMAT:
        raise ValueError(f"{SINCE_FILE}: unexpected format")
    floors = plugin_floors(table, run_helper("refs", sdk_classes, *plugins))
    freeze = surface_freeze()
    failures = base_surface_failures()
    for entry in plugins:
        plugin = entry.split("=", 1)[0]
        need, culprits = floors.get(plugin, (table["baseline"], []))
        lower = declared_lower(plugin)
        if version_key(lower) < version_key(need):
            failures.append(
                f"plugins/{plugin}: turboismApi starts at {lower} but it links SDK members "
                f"added in {need} ({', '.join(culprits)})"
            )
    if failures:
        print("\n".join(failures), file=sys.stderr)
        return 1
    print(f"Plugin API floors cover every linked SDK member ({len(plugins)} plugins checked).")
    if freeze is None:
        print(f"SDK surface of {framework_version(ROOT)} is unreleased and may still grow.")
    else:
        print(f"SDK surface of {freeze[0]} matches {freeze[1]}.")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    parser.add_argument("--write", action="store_true")
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--sdk-classes", help="compiled SDK classes directory (--check)")
    parser.add_argument("--plugin", action="append", default=[], metavar="NAME=CLASSES_DIR")
    args = parser.parse_args()
    if args.write == args.check:
        parser.error("choose exactly one of --write or --check")
    return write() if args.write else check(args.sdk_classes, args.plugin)


if __name__ == "__main__":
    raise SystemExit(main())
