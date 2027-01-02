"""Source-bound Beta/Nightly candidates and immutable prerelease publication."""

from __future__ import annotations

import json
import re
import subprocess
from pathlib import Path

from turboism_dev.paths import scripts_dir

from .build_identity import identity, verify_receipt
from .candidate import _load_script
from .channels import NIGHTLY, channel_for, resolve_version
from .contracts import sha256_text
from .promotion import ensure_tag, find_release, release_by_id, tag_binding, upload_assets
from .versions import framework_version

SCRIPTS = scripts_dir(__file__) / "release"
RECEIPT = re.compile(r"<!-- turboism-build-v1 (.*?) -->", re.DOTALL)


def require(condition, message):
    """Handle require for condition, message."""
    if not condition:
        raise ValueError(message)


def receipt_from_body(body, expected_channel=None):
    """Handle receipt from body for body, expected_channel."""
    matches = RECEIPT.findall(str(body or ""))
    require(len(matches) == 1, "Prerelease requires exactly one build receipt")
    record = json.loads(matches[0])
    require(isinstance(record, dict), "Invalid build receipt")
    expected = identity(
        record["version"], record["sourceRevision"], record["runId"], record["runAttempt"]
    )
    channel = channel_for(record["version"])
    require(
        channel in ("beta", "nightly")
        and (expected_channel is None or channel == expected_channel),
        "Prerelease channel mismatch",
    )
    number = record.get("buildNumber")
    require(type(number) is int and 0 < number < 9007199254740991, "Invalid allocated build number")
    require(record == {**expected, "buildNumber": number}, "Build receipt has changed fields")
    if channel == "nightly":
        require(
            int(NIGHTLY.fullmatch(record["version"])[4]) == number,
            "Nightly version/build identity mismatch",
        )
    return record


def canonical_sets_for(version):
    """Handle canonical sets for for version."""
    require(channel_for(version) in ("beta", "nightly"), "Not a prerelease version")
    from .artifact_layout import DEVELOPER_PRIMARY, PRODUCT_PRIMARY, format_artifact_name

    standard = [
        format_artifact_name(name, version) for name in (*PRODUCT_PRIMARY, *DEVELOPER_PRIMARY)
    ]
    prev_standard = [
        f"TurboismInstaller-{version}.exe",
        f"turboism-{version}.zip",
        f"turboism-sdk-{version}.jar",
        f"turboism-event-processor-{version}.jar",
    ]
    modern = [
        f"TurboismInstaller-{version}-full.exe",
        f"TurboismInstaller-{version}-thin.exe",
        f"turboism-{version}-full.zip",
        f"turboism-{version}-thin.zip",
        f"turboism-sdk-{version}.jar",
        f"turboism-event-processor-{version}.jar",
    ]
    legacy_core = [
        f"TurboismInstaller-{version}.exe",
        f"TurboismInstaller-{version}.jar",
        f"turboism-{version}-full.zip",
        f"turboism-{version}-lite.zip",
    ]
    legacy12 = legacy_core + [
        f"turboism-sdk-{version}.jar",
        f"turboism-event-processor-{version}.jar",
    ]
    legacy10 = legacy_core + [f"turboism-sdk-{version}.jar"]
    return [
        {name for item in standard for name in (item, item + ".sha256")},
        {name for item in prev_standard for name in (item, item + ".sha256")},
        {name for item in modern for name in (item, item + ".sha256")},
        {name for item in legacy12 for name in (item, item + ".sha256")},
        {name for item in legacy10 for name in (item, item + ".sha256")},
        {name for item in legacy_core for name in (item, item + ".sha256")},
    ]


def names_for(version):
    """Handle names for for version."""
    return canonical_sets_for(version)[0]


def missing_assets(raw, expected, tag):
    """Handle missing assets for raw, expected, tag."""
    require(
        isinstance(raw, dict)
        and raw.get("tag_name") == tag
        and raw.get("prerelease") is True
        and type(raw.get("draft")) is bool
        and type(raw.get("id")) is int
        and raw["id"] > 0,
        "Invalid prerelease identity",
    )
    require(set(expected) in canonical_sets_for(tag[1:]), "Invalid canonical asset set")
    require(isinstance(raw.get("assets"), list), "Invalid remote asset list")
    seen = set()
    for asset in raw["assets"]:
        name = asset.get("name")
        require(
            name in expected and name not in seen and asset.get("state") == "uploaded",
            "Unexpected or unfinished asset",
        )
        wanted = expected[name]
        require(
            type(wanted.get("size")) is int
            and wanted["size"] > 0
            and re.fullmatch("[a-f0-9]{64}", wanted.get("sha256", "")),
            "Invalid expected digest",
        )
        require(
            asset.get("size") == wanted["size"]
            and asset.get("digest") == "sha256:" + wanted["sha256"],
            "Same version has changed bytes",
        )
        seen.add(name)
    missing = sorted(set(expected) - seen)
    require(raw["draft"] or not missing, "Published prerelease is incomplete")
    return missing


def notes_for(source_root, receipt):
    """Handle notes for for source_root, receipt."""
    channel, version = receipt["channel"], receipt["version"]
    heading = f"# Turboism {version}\n\n{channel.capitalize()} development build; back up projects before use.\n"
    if channel == "beta":
        base = framework_version(source_root)
        resolve_version(base, "beta", version)
        extractor = _load_script("prerelease_notes", SCRIPTS / "extract-release-notes.py")
        heading += "\n" + extractor.extract(
            (Path(source_root) / "docs" / "en" / "CHANGELOG.md").read_text(encoding="utf-8"), base
        )
    return (
        heading
        + f"\nSource: {receipt['sourceRevision']}\nBuild: {receipt['buildNumber']}\n"
        + "\n<!-- turboism-build-v1 "
        + json.dumps(receipt, sort_keys=True, separators=(",", ":"))
        + " -->\n"
    )


def verify_files(
    github,
    source_root,
    bundle_root,
    source_sha,
    run_id,
    attempt,
    version,
    *,
    include_installer=True,
):
    """Verify files."""
    channel = channel_for(version)
    require(channel in ("beta", "nightly"), "Not a prerelease candidate")
    root, bundle = Path(source_root), Path(bundle_root)
    require(
        bundle.is_dir()
        and not bundle.is_symlink()
        and not any(p.is_symlink() for p in bundle.rglob("*")),
        "Unsafe candidate bundle",
    )
    actual = subprocess.run(
        ["git", "-C", str(root), "rev-parse", "HEAD"], capture_output=True, text=True, check=True
    ).stdout.strip()
    require(actual == source_sha, "Source checkout differs from candidate")
    clean = subprocess.run(
        ["git", "-C", str(root), "diff", "--quiet", "HEAD", "--"], capture_output=True
    )
    require(clean.returncode == 0, "Source changed after checkout")
    if channel == "beta":
        resolve_version(framework_version(root), channel, version)
    verifier = _load_script("prerelease_payload_verifier", SCRIPTS / "verify-release.py")
    manifest = verifier.artifact_manifest(
        bundle / "dist",
        version,
        root / "packaging/release-plugins.txt",
        channel=channel,
        include_installer=include_installer,
    )
    receipt = verify_receipt(github, root, bundle, version, source_sha, str(run_id), int(attempt))
    require(receipt["channel"] == channel, "Artifact channel mismatch")
    receipt_from_body("<!-- turboism-build-v1 " + json.dumps(receipt) + " -->", channel)
    return manifest, receipt


def prepare(
    github,
    source_root,
    bundle_root,
    source_sha,
    run_id,
    attempt,
    version,
    *,
    include_installer=True,
    allow_synthetic_qa_fallback=False,
):
    """Handle prepare for github, source_root, bundle_root."""
    manifest, receipt = verify_files(
        github,
        source_root,
        bundle_root,
        source_sha,
        run_id,
        attempt,
        version,
        include_installer=include_installer,
    )
    from . import release_notes

    context = (
        release_notes.select_context(github, source_root, receipt)
        if receipt["channel"] == "nightly"
        else None
    )
    notes = release_notes.candidate_notes(
        source_root, receipt, context, allow_synthetic_qa_fallback=allow_synthetic_qa_fallback
    )
    candidate = {
        "schemaVersion": 2,
        "type": "turboism.prerelease-candidate",
        "receipt": receipt,
        "manifest": manifest,
        "notesContext": context,
    }
    bundle = Path(bundle_root)
    (bundle / "release-notes.md").write_text(notes, encoding="utf-8")
    (bundle / "prerelease-candidate.json").write_text(
        json.dumps(candidate, sort_keys=True, separators=(",", ":")) + "\n"
    )
    return candidate


def verify_candidate(
    github,
    source_root,
    bundle_root,
    source_sha,
    run_id,
    attempt,
    expected_channel=None,
    *,
    allow_synthetic_qa_fallback=False,
):
    """Verify candidate."""
    bundle = Path(bundle_root)
    path = bundle / "prerelease-candidate.json"
    require(
        path.is_file() and not path.is_symlink() and path.stat().st_size < 128 * 1024,
        "Missing or invalid prerelease candidate",
    )
    value = json.loads(path.read_text())
    # Legacy candidates carried a notesSha256 self-hash; tolerate it without requiring it.
    keys = {"schemaVersion", "type", "receipt", "manifest"}
    if value.get("schemaVersion") == 2:
        keys.add("notesContext")
    require(
        set(value) == keys
        and value["schemaVersion"] in (1, 2)
        and value["type"] == "turboism.prerelease-candidate",
        "Invalid candidate schema",
    )
    receipt = receipt_from_body(
        "<!-- turboism-build-v1 " + json.dumps(value["receipt"]) + " -->", expected_channel
    )
    manifest, actual = verify_files(
        github, source_root, bundle_root, source_sha, run_id, attempt, receipt["version"]
    )
    if value["schemaVersion"] == 1:
        notes = notes_for(Path(source_root), actual)
    else:
        from .release_notes import candidate_notes

        notes = candidate_notes(
            source_root,
            actual,
            value["notesContext"],
            allow_synthetic_qa_fallback=allow_synthetic_qa_fallback,
        )
    require(
        receipt == actual and value["manifest"] == manifest, "Candidate manifest/receipt changed"
    )
    require(
        (bundle / "release-notes.md").read_bytes() == notes.encode(),
        "Candidate notes are not source-bound",
    )
    return manifest, actual, notes


def publish(github, dist, receipt, manifest, notes):
    """Handle publish for github, dist, receipt."""
    version, source = receipt["version"], receipt["sourceRevision"]
    tag = "v" + version
    require(
        receipt_from_body(notes, receipt["channel"]) == receipt,
        "Notes have a different build receipt",
    )
    require(manifest["version"] == version, "Manifest version mismatch")
    expected = {
        a["name"]: {"size": a["size"], "sha256": a["sha256"]} for a in manifest["artifacts"]
    }
    require(
        set(expected) in canonical_sets_for(version)
        and len(manifest["artifacts"]) == len(expected),
        "Prerelease requires a complete verified asset set",
    )
    binding = sha256_text(
        json.dumps({"receipt": receipt, "assets": expected, "notes": notes}, sort_keys=True)
    )
    bound = tag_binding(github, tag, source, binding)
    raw = find_release(github, tag)
    if raw is not None:
        require(
            bound and raw.get("body") == notes,
            "Existing release has a different source/notes binding",
        )
        missing_assets(raw, expected, tag)
    # All observations precede the first mutation; tags/files are never overwritten.
    ensure_tag(github, tag, source, binding)
    if raw is None:
        raw = github.api(
            "releases",
            method="POST",
            data={
                "tag_name": tag,
                "target_commitish": source,
                "name": f"Turboism {version}",
                "body": notes,
                "draft": True,
                "prerelease": True,
                "make_latest": "false",
            },
        )
    upload_assets(github, tag, [Path(dist) / name for name in missing_assets(raw, expected, tag)])
    raw = release_by_id(github, raw)
    require(
        not missing_assets(raw, expected, tag) and tag_binding(github, tag, source, binding),
        "Prerelease upload verification failed",
    )
    if raw["draft"]:
        github.api(
            f"releases/{raw['id']}",
            method="PATCH",
            data={"draft": False, "prerelease": True, "make_latest": "false"},
        )
    final = release_by_id(github, raw)
    require(
        final["draft"] is False
        and final.get("published_at")
        and not missing_assets(final, expected, tag),
        "Prerelease publication not confirmed",
    )
    return tag
