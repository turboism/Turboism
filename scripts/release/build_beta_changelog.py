"""Preserve beta deltas from tagged release snapshots for the update service."""

from __future__ import annotations

import json
import re
import subprocess
from functools import cmp_to_key
from pathlib import Path

from turboism_release import changelog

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
OUTPUT = ROOT / "distribution" / "beta-changelog.json"
TAG = re.compile(r"v(\d+\.\d+\.\d+)(?:-beta\.[1-9]\d*)?")
TAG_LIST = ("tag", "--list", "v*", "--format=%(refname:short) %(creatordate:short)")
NOTES = "distribution/release-notes/{core}.json"
HISTORY = "distribution/changelog.json"
SUBJECTS = ("log", "--first-parent", "--format=%s")
CHANGED = "changed"
EN = changelog.DEFAULT_LOCALE
Sections = dict[str, list[dict[str, str]]]


def git(*args: str) -> str:
    """Handle git."""
    return subprocess.check_output(["git", *args], cwd=ROOT, encoding="utf-8")


def snapshot(tag: str, core: str) -> Sections:
    """Handle snapshot for tag, core."""
    paths = git("ls-tree", "--name-only", tag, HISTORY, NOTES.format(core=core)).splitlines()
    if HISTORY in paths:
        data = json.loads(git("show", f"{tag}:{HISTORY}"))
        for release in data["releases"]:
            if release["version"] in (tag.removeprefix("v"), core):
                return release["sections"]
    if not paths or NOTES.format(core=core) not in paths:
        return {}
    notes = json.loads(git("show", f"{tag}:{NOTES.format(core=core)}"))
    localized = {
        lang: changelog._parse_release_body(body)["sections"]
        for lang, body in notes["locales"].items()
    }
    return {
        key: changelog._merge_localized_items(
            {lang: groups.get(key, []) for lang, groups in localized.items()}
        )
        for key in localized.get(EN, {})
    }


def delta(sections: Sections, seen: set[str]) -> Sections:
    """Handle delta for sections, seen."""
    result: Sections = {}
    for category, entries in sections.items():
        for entry in entries:
            if entry[EN] not in seen:
                result.setdefault(category, []).append(entry)
                seen.add(entry[EN])
    return result


def build() -> None:
    """Handle build."""
    if git("rev-parse", "--is-shallow-repository").strip() == "true":
        print("Using committed beta history in a shallow checkout.")
        return
    dates = dict(
        line.split() for line in git(*TAG_LIST).splitlines() if TAG.fullmatch(line.split()[0])
    )
    existing = (
        {item["version"]: item for item in json.loads(OUTPUT.read_text(encoding="utf-8"))}
        if OUTPUT.exists()
        else {}
    )
    for version, item in existing.items():
        dates.setdefault(f"v{version}", item["date"])
    previous = None
    covered: dict[str, set[str]] = {}
    for version in sorted(
        (changelog.normalize_version(tag) for tag in dates),
        key=cmp_to_key(changelog.compare_semver),
    ):
        tag = f"v{version}"
        core = version.partition("-")[0]
        if core != version:
            seen = covered.setdefault(core, set())
            if version in existing:
                delta(existing[version]["sections"], seen)
            else:
                sections = delta(snapshot(tag, core), seen)
                if not sections and previous:
                    subjects = git(*SUBJECTS, f"{previous}..{tag}").splitlines()
                    sections = delta({CHANGED: [{EN: title} for title in subjects]}, seen)
                existing[version] = {
                    "version": version,
                    "date": dates[tag],
                    "previousVersion": previous and changelog.normalize_version(previous),
                    "sections": sections,
                }
        previous = tag
    versions = sorted(existing, key=cmp_to_key(changelog.compare_semver), reverse=True)
    output = json.dumps([existing[key] for key in versions], ensure_ascii=False, indent=2)
    if not OUTPUT.exists() or OUTPUT.read_text(encoding="utf-8").strip() != output:
        OUTPUT.write_text(output + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    build()
