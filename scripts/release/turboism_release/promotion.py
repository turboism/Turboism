"""Verify a candidate before creating an immutable GitHub release binding."""

from __future__ import annotations

import json
import os
import re
import subprocess
import sys
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from turboism_dev.paths import scripts_dir

from .build_identity import verify_receipt
from .candidate import _load_script, developer_artifacts, framework_artifacts, plugin_candidates
from .contracts import ReleaseError, plan_id, read_document, sha256_text, write_document
from .versions import (
    CHANGELOG_HEADING,
    SOURCE_SHA,
    STRICT_VERSION,
    compare_versions,
    framework_version,
    git_source,
)

REPOSITORY = "turboism/Turboism"
WORKFLOW = ".github/workflows/release.yml"
PLUGIN_WORKFLOW = ".github/workflows/publish-selected-plugins.yml"
SCRIPTS = scripts_dir(__file__) / "release"


def require(condition, message):
    """Handle require for condition, message."""
    if not condition:
        raise ReleaseError(message)


def warn_on_diverged_head(source_sha, head_sha=None):
    """Report a promotion run whose workflow head moved past the candidate source.

    GitHub refuses ref and release writes from ``GITHUB_TOKEN`` when the workflow head
    differs from the target commit, because that commit's workflow tree is no longer
    the default-branch tree. The refusal is not deterministic, so this never blocks a
    legitimate retry; it explains the likely failure before any remote mutation.
    """
    head = os.environ.get("GITHUB_SHA", "") if head_sha is None else head_sha
    if not head or head == source_sha:
        return
    print(
        f"::warning::Promotion workflow head {head} differs from candidate source "
        f"{source_sha}. GitHub may refuse tag and Release writes with HTTP 403 "
        f"(workflow scope is not grantable to GITHUB_TOKEN). Re-dispatch from the "
        f"candidate source commit if the promotion is refused.",
        file=sys.stderr,
        flush=True,
    )


def validate_run(run, run_id, source_sha, attempt=None):
    """Validate run."""
    require(re.fullmatch(r"[1-9][0-9]{0,19}", str(run_id)), "invalid candidate run id")
    require(SOURCE_SHA.fullmatch(source_sha), "invalid candidate source SHA")
    require(isinstance(run, dict), "candidate run response must be an object")
    require(str(run.get("id")) == str(run_id), "candidate run id mismatch")
    for key in ("repository", "head_repository"):
        require(
            isinstance(run.get(key), dict)
            and run[key].get("full_name", "").lower() == REPOSITORY.lower(),
            "candidate run must originate in the release repository",
        )
    path = run.get("path")
    name = run.get("name")
    is_product = path == WORKFLOW and name == "Product release candidate"
    is_plugin = path == PLUGIN_WORKFLOW and name == "Plugin release candidate"
    require(is_product or is_plugin, "unsupported candidate workflow")
    require(
        run.get("status") == "completed" and run.get("conclusion") == "success",
        "candidate run must have completed successfully",
    )
    require(run.get("head_sha") == source_sha, "candidate run source mismatch")
    actual_attempt = run.get("run_attempt")
    require(type(actual_attempt) is int and actual_attempt > 0, "invalid candidate run attempt")
    event = run.get("event")
    if is_plugin:
        require(
            run.get("head_branch") == "main" and event in ("push", "workflow_dispatch"),
            "plugin candidate must originate on main via push or workflow_dispatch",
        )
        require(attempt is not None, "plugin candidate requires an explicit run attempt")
        require(str(attempt) == str(actual_attempt), "candidate run attempt mismatch")
        return {
            "source_sha": source_sha,
            "run_attempt": actual_attempt,
            "artifact_name": f"turboism-plugin-candidate-{source_sha}-{run_id}-{actual_attempt}",
        }
    if event == "workflow_dispatch":
        require(run.get("head_branch") == "main", "dispatched candidate must originate on main")
        require(attempt is not None, "dispatched candidate requires an explicit run attempt")
    else:
        branch = run.get("head_branch", "")
        require(
            event == "push"
            and isinstance(branch, str)
            and branch.startswith("v")
            and STRICT_VERSION.fullmatch(branch[1:]),
            "unsupported candidate event/ref",
        )
    if attempt is not None:
        require(str(attempt) == str(actual_attempt), "candidate run attempt mismatch")
    return {
        "source_sha": source_sha,
        "run_attempt": actual_attempt,
        "artifact_name": f"turboism-release-candidate-{source_sha}-{run_id}-{actual_attempt}",
    }


def build_plugin_plan(source_root, source_sha, market_dir, output_path):
    """Validate a staged market bundle and write a canonical release plan for catalog verification."""
    require(SOURCE_SHA.fullmatch(source_sha), "invalid candidate source SHA")
    market_dir = Path(market_dir).resolve()
    sidecar_path = market_dir / "market-release.json"
    require(
        sidecar_path.is_file() and not sidecar_path.is_symlink(),
        "missing market-release.json sidecar",
    )
    try:
        sidecar = json.loads(sidecar_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as failure:
        raise ReleaseError(f"cannot parse market-release.json: {failure}") from failure
    require(
        sidecar.get("source") == {"revision": source_sha},
        "market release sidecar source revision mismatch",
    )
    plugins = plugin_candidates(Path(source_root).resolve(), market_dir)
    candidates = plugins.get("candidates", [])
    require(bool(candidates), "market release bundle contains no plugin candidates")
    payload = {
        "format": "turboism.release-plan",
        "schemaVersion": 1,
        "source": {"repository": REPOSITORY, "revision": source_sha, "tag": None},
        "intent": "plugins",
        "channel": "stable",
        "framework": {"action": "none", "reason": "plugin-directory handoff"},
        "plugins": {
            "action": "publish",
            "actions": [
                {
                    "id": item["id"],
                    "module": item["module"],
                    "version": item["version"],
                    "action": "publish",
                }
                for item in candidates
            ],
            "expectedCandidates": [
                {
                    "id": item["id"],
                    "version": item["version"],
                    "jarSha256": item["jarSha256"],
                    "jarSize": item["jarSize"],
                    "descriptorSha256": item["descriptorSha256"],
                    "policySha256": item["policySha256"],
                }
                for item in candidates
            ],
        },
        "steps": [],
    }
    plan = {**payload, "planId": plan_id(payload)}
    write_document(Path(output_path), plan, "plan")
    return plan


def prepare_candidate_tag(repo_root, expected_source_sha):
    """Local-only compatibility tag, called AFTER candidate checks, never pushed."""
    require(SOURCE_SHA.fullmatch(expected_source_sha), "invalid expected source SHA")
    source = git_source(repo_root, require_tag=False)
    require(source["revision"] == expected_source_sha, "candidate source changed")
    version = framework_version(repo_root)
    tag = f"v{version}"
    require(source["tag"] in (None, tag), "candidate has a different local release tag")
    if source["tag"] is None:
        result = subprocess.run(
            [
                "git",
                "-C",
                str(repo_root),
                "-c",
                "user.name=Turboism release candidate",
                "-c",
                "user.email=release@turboism.dev",
                "tag",
                "-a",
                tag,
                "-m",
                f"Verified candidate for {tag} at {expected_source_sha}",
                expected_source_sha,
            ],
            capture_output=True,
            text=True,
        )
        require(
            result.returncode == 0, "cannot create local candidate tag (possible version conflict)"
        )
    return tag


def unique_file(root, name):
    """Handle unique file for root, name."""
    files = list(root.rglob(name))
    require(len(files) == 1 and files[0].is_file(), f"candidate requires exactly one {name}")
    return files[0]


def verify_bundle(source_root, bundle_root, run, source_sha):
    """Verify bundle."""
    require(bundle_root.is_dir() and not bundle_root.is_symlink(), "candidate bundle missing")
    require(
        not any(path.is_symlink() for path in bundle_root.rglob("*")), "candidate contains symlinks"
    )
    result = subprocess.run(
        ["git", "-C", str(source_root), "rev-parse", "HEAD"], capture_output=True, text=True
    )
    require(
        result.returncode == 0 and result.stdout.strip() == source_sha, "source checkout mismatch"
    )
    # The compatibility matrix is a generated build product, not committed metadata.
    # stable_metadata() derives the published marker from reviewed-releases.json
    # (guarded here) and only cross-checks the matrix when a build produced it, so
    # there is no committed matrix file whose stability this guard must hold.
    clean = subprocess.run(
        [
            "git",
            "-C",
            str(source_root),
            "diff",
            "--quiet",
            "HEAD",
            "--",
            "gradle/common-java.gradle.kts",
            "docs/en/CHANGELOG.md",
            "packaging/release-plugins.txt",
            "distribution/release-notes",
            "scripts/release/turboism_release/release_notes.py",
            "compatibility/cubism/reviewed-releases.json",
            "runtime/src/main/java/dev/turboism/mapping/verification/contract/ReviewedHostArtifacts.java",
            "core/compatibility-policy/src/main/java/dev/turboism/compatibility/policy/ReviewedReleaseTable.java",
        ],
        capture_output=True,
    )
    require(clean.returncode == 0, "source release metadata was modified after checkout")
    document = read_document(unique_file(bundle_root, "candidate.json"), "candidate")
    version = framework_version(source_root)
    tag = f"v{version}"
    require(
        document.get("source") == {"repository": REPOSITORY, "revision": source_sha, "tag": tag},
        "candidate source/version binding mismatch",
    )
    if run["event"] == "push":
        require(run["head_branch"] == tag, "legacy candidate tag mismatch")
    framework = document.get("framework")
    require(
        isinstance(framework, dict)
        and framework.get("eligible") is True
        and framework.get("version") == version,
        "candidate framework is not eligible",
    )
    text = (source_root / "docs" / "en" / "CHANGELOG.md").read_text(encoding="utf-8")
    dates = [m.group(2) for m in CHANGELOG_HEADING.finditer(text) if m.group(1) == version]
    require(len(dates) == 1, "candidate changelog section must be unique")
    extractor = _load_script("promotion_release_notes", SCRIPTS / "extract-release-notes.py")
    notes = extractor.extract(text, version)
    require(
        framework.get("changelog") == {"date": dates[0], "sha256": sha256_text(notes)},
        "candidate changelog binding mismatch",
    )
    require(
        unique_file(bundle_root, "release-notes.md").read_bytes() == notes.encode("utf-8"),
        "candidate release notes differ from source",
    )
    archives = list(Path(bundle_root).rglob(f"turboism-{version}.zip"))
    dist = (
        unique_file(bundle_root, f"turboism-{version}.zip")
        if archives
        else unique_file(bundle_root, f"turboism-{version}-full.zip")
    ).parent
    artifacts = framework_artifacts(source_root, dist, version)
    require(framework.get("artifacts") == artifacts, "candidate artifact hashes/sizes differ")
    developer = developer_artifacts(dist, version)
    require(
        framework.get("developerArtifacts") == developer,
        "candidate developer artifact hashes/sizes differ",
    )
    return (
        tag,
        dist,
        notes,
        {
            item["name"]: {"size": item["size"], "sha256": item["sha256"]}
            for item in artifacts + developer
        },
    )


def tag_binding(github, tag, source_sha, binding=None):
    """Handle tag binding for github, tag, source_sha."""
    ref = github.api(f"git/ref/tags/{tag}", optional=True)
    if ref is None:
        return False
    require(isinstance(ref, dict) and isinstance(ref.get("object"), dict), "malformed tag ref")
    obj = ref["object"]
    require(
        obj.get("type") == "tag" and SOURCE_SHA.fullmatch(obj.get("sha", "")),
        "release ref must be an annotated tag",
    )
    annotation = github.api(f"git/tags/{obj['sha']}")
    require(
        isinstance(annotation, dict)
        and annotation.get("tag") == tag
        and annotation.get("object", {}).get("type") == "commit"
        and annotation["object"].get("sha") == source_sha,
        "release tag source conflict",
    )
    if binding is not None:
        require(
            f"Candidate payload SHA-256: {binding}" in annotation.get("message", "").splitlines(),
            "release tag candidate payload conflict",
        )
    return True


def missing_assets(release, expected, tag):
    """Handle missing assets for release, expected, tag."""
    require(
        isinstance(release, dict)
        and release.get("tag_name") == tag
        and release.get("prerelease") is False
        and type(release.get("draft")) is bool
        and type(release.get("id")) is int
        and release["id"] > 0,
        "invalid remote release identity",
    )
    verifier = _load_script("promotion_github_assets", SCRIPTS / "verify-github-assets.py")
    require(
        verifier.main(
            [
                "--expected-json",
                json.dumps(expected),
                "--release-json",
                json.dumps(release),
                "--allow-missing",
            ]
        )
        == 0,
        "remote release asset conflict",
    )
    names = {asset["name"] for asset in release["assets"]}
    missing = sorted(set(expected) - names)
    require(release["draft"] or not missing, "published release is incomplete")
    return missing


def ensure_tag(github, tag, source_sha, binding=None):
    """Ensure tag."""
    if tag_binding(github, tag, source_sha, binding):
        return
    annotation = github.api(
        "git/tags",
        method="POST",
        data={
            "tag": tag,
            "message": f"Turboism {tag[1:]} ({source_sha})"
            + (f"\nCandidate payload SHA-256: {binding}" if binding else ""),
            "object": source_sha,
            "type": "commit",
        },
    )
    require(
        isinstance(annotation, dict) and SOURCE_SHA.fullmatch(annotation.get("sha", "")),
        "invalid created tag object",
    )
    try:
        github.api(
            "git/refs", method="POST", data={"ref": f"refs/tags/{tag}", "sha": annotation["sha"]}
        )
    except ReleaseError:
        # A lost response or another publisher may have bound the same ref. Never update it.
        if not tag_binding(github, tag, source_sha, binding):
            raise
    require(tag_binding(github, tag, source_sha, binding), "tag binding was not persisted")


def find_release(github, tag):
    """Resolve a release by tag, including unpublished drafts.

    GitHub's ``releases/tags/{tag}`` endpoint returns HTTP 404 for draft
    releases, so a draft is only observable through the paginated list API.
    ``None`` therefore still means "no release exists for this tag"; a lookup
    that only used the tag endpoint would recreate a draft or abort a resume.
    """
    raw = github.api(f"releases/tags/{tag}", optional=True)
    if raw is not None:
        return raw
    for page in range(1, 101):
        batch = github.api(f"releases?per_page=100&page={page}")
        require(isinstance(batch, list), "invalid GitHub release list")
        for candidate in batch:
            if candidate.get("tag_name") == tag:
                return candidate
        if len(batch) < 100:
            return None
    raise ReleaseError("release enumeration exceeded the safety limit; not treating it as absence")


def release_by_id(github, release):
    """Read mutable release state; unlike the tag lookup this works for drafts."""
    require(
        isinstance(release, dict) and isinstance(release.get("id"), int),
        "release identity is unavailable",
    )
    return github.api(f"releases/{release['id']}")


def promote(
    github,
    source_root,
    bundle_root,
    run_id,
    source_sha,
    attempt,
    confirmation,
    *,
    verify_only=False,
    framework_publish=None,
    framework_reactivate=False,
):
    """Handle promote for github, source_root, bundle_root."""
    require(
        confirmation == f"publish-github-only:{source_sha}", "explicit source confirmation required"
    )
    require(re.fullmatch(r"[1-9][0-9]{0,19}", str(run_id)), "invalid candidate run id")
    require(
        framework_publish in (None, "admit", "initialize", "none"),
        f"unsupported framework publish mode: {framework_publish}",
    )
    require(isinstance(framework_reactivate, bool), "framework_reactivate must be a boolean")
    run = github.api(f"actions/runs/{run_id}")
    validate_run(run, run_id, source_sha, attempt)
    warn_on_diverged_head(source_sha)
    if run.get("path") == PLUGIN_WORKFLOW:
        require(
            framework_publish != "initialize",
            "plugin candidates do not support framework_publish=initialize",
        )
        require(not framework_reactivate, "plugin candidates do not support framework_reactivate")
        document = read_document(unique_file(Path(bundle_root), "candidate.json"), "candidate")
        require(
            document.get("source")
            == {"repository": REPOSITORY, "revision": source_sha, "tag": None},
            "plugin candidate source binding mismatch",
        )
        require(
            isinstance(document.get("framework"), dict)
            and document["framework"].get("eligible") is False,
            "plugin candidate must not be framework-eligible",
        )
        return "plugins"
    if verify_only and framework_publish not in (None, "none"):
        bundle = Path(bundle_root)
        evidence = bundle / "release-orchestrator" / "framework-bootstrap-evidence.json"
        update_dir = bundle / "release-orchestrator" / "framework-update"
        require(
            evidence.is_file()
            and not evidence.is_symlink()
            and update_dir.is_dir()
            and not update_dir.is_symlink(),
            "product candidate is missing signed framework update documents "
            "(release-orchestrator/framework-bootstrap-evidence.json and "
            "release-orchestrator/framework-update); pass framework_publish=none for GitHub-only",
        )
    prerelease_files = list(Path(bundle_root).rglob("prerelease-candidate.json"))
    if prerelease_files:
        require(
            len(prerelease_files) == 1 and not list(Path(bundle_root).rglob("candidate.json")),
            "candidate cannot contain mixed stable/prerelease identities",
        )
        require(
            run["event"] == "workflow_dispatch",
            "Beta promotion requires a manual verified candidate",
        )
        from .prerelease import publish as publish_prerelease
        from .prerelease import verify_candidate

        candidate_root = prerelease_files[0].parent
        import shutil

        if not (candidate_root / "dist").exists():
            dist_roots = [p for p in Path(bundle_root).glob("windows-installer/dist") if p.is_dir()]
            require(len(dist_roots) == 1, "prerelease artifact dist is missing")
            shutil.copytree(dist_roots[0], candidate_root / "dist")
        manifest, receipt, notes = verify_candidate(
            github,
            source_root,
            candidate_root,
            source_sha,
            str(run_id),
            run["run_attempt"],
            expected_channel="beta",
        )
        validate_run(github.api(f"actions/runs/{run_id}"), run_id, source_sha, run["run_attempt"])
        if verify_only:
            return f"v{receipt['version']}"
        return publish_prerelease(github, candidate_root / "dist", receipt, manifest, notes)
    tag, dist, notes, expected = verify_bundle(source_root, bundle_root, run, source_sha)
    receipt = verify_receipt(
        github, source_root, bundle_root, tag[1:], source_sha, str(run_id), run["run_attempt"]
    )
    if receipt is not None:
        from .release_notes import stable_metadata

        localized = stable_metadata(source_root, tag[1:], source_sha, notes)
        if localized:
            notes += "\n" + localized
        notes += (
            "\n\n<!-- turboism-build-v1 "
            + json.dumps(receipt, sort_keys=True, separators=(",", ":"))
            + " -->\n"
        )
        require(len(notes.encode("utf-8")) < 65000, "release notes exceed publication budget")
    binding = None
    if run["event"] == "workflow_dispatch":
        identity = {"source": source_sha, "tag": tag, "assets": expected, "notes": notes}
        binding = sha256_text(json.dumps(identity, sort_keys=True, separators=(",", ":")))
    bound = tag_binding(github, tag, source_sha, binding)
    release = find_release(github, tag)
    if release is not None:
        require(bound, "release exists without its annotated tag")
        missing_assets(release, expected, tag)
        if not release["draft"]:
            return tag  # Published and identical: strictly no mutation, including notes/latest.
    latest = github.api("releases/latest", optional=True)
    if latest is not None:
        latest_tag = latest.get("tag_name", "")
        require(
            isinstance(latest_tag, str)
            and latest_tag.startswith("v")
            and STRICT_VERSION.fullmatch(latest_tag[1:]),
            "invalid latest release version",
        )
        require(compare_versions(tag[1:], latest_tag[1:]) >= 0, "newer release already published")
    # All local verification and remote conflict observations precede the first remote write.
    validate_run(github.api(f"actions/runs/{run_id}"), run_id, source_sha, run["run_attempt"])
    if verify_only:
        return tag
    ensure_tag(github, tag, source_sha, binding)
    if release is None:
        release = github.api(
            "releases",
            method="POST",
            data={
                "tag_name": tag,
                "target_commitish": source_sha,
                "name": f"Turboism {tag[1:]}",
                "body": notes,
                "draft": True,
                "prerelease": False,
            },
        )
    upload_assets(github, tag, [dist / name for name in missing_assets(release, expected, tag)])
    release = release_by_id(github, release)
    require(not missing_assets(release, expected, tag), "release uploads incomplete")
    require(tag_binding(github, tag, source_sha, binding), "release tag disappeared")
    github.api(
        f"releases/{release['id']}",
        method="PATCH",
        data={"name": f"Turboism {tag[1:]}", "body": notes, "draft": False, "make_latest": "true"},
    )
    final = release_by_id(github, release)
    require(
        not missing_assets(final, expected, tag) and final["draft"] is False,
        "release did not become published",
    )
    return tag


def upload_assets(github, tag, paths):
    """Upload assets via batch-capable transport while keeping single-upload test fakes working."""
    targets = list(paths)
    if not targets:
        return
    if hasattr(github, "upload_many"):
        github.upload_many(tag, targets)
        return
    for path in targets:
        github.upload(tag, path)


class GitHub:
    """Narrow gh transport: confirmed HTTP 404 only, never stderr-as-absence."""

    def api(self, path, *, method="GET", data=None, optional=False):
        """Handle api for path."""
        max_attempts = 3 if method == "GET" and data is None else 1
        for attempt in range(1, max_attempts + 1):
            command = [
                "gh",
                "api",
                "--hostname",
                "github.com",
                "--include",
                "--method",
                method,
                f"repos/{REPOSITORY}/{path}",
            ]
            if data is not None:
                command += ["--input", "-"]
            try:
                result = subprocess.run(
                    command,
                    input=json.dumps(data) if data is not None else None,
                    text=True,
                    capture_output=True,
                    timeout=120,
                )
                response = result.stdout.replace("\r\n", "\n")
                headers, separator, body = response.partition("\n\n")
                status = re.match(r"HTTP/\S+ (\d{3})\b", headers)
                code = int(status.group(1)) if status else None
                if optional and method == "GET" and code == 404:
                    return None
                is_transient = (code is None) or (code in (429, 500, 502, 503, 504))
                if not (
                    result.returncode == 0 and code is not None and 200 <= code < 300 and separator
                ):
                    if is_transient and attempt < max_attempts:
                        print(
                            f"GitHub {method} {path} transient failure (HTTP {code or 'unknown'}), retrying ({attempt}/{max_attempts})...",
                            file=sys.stderr,
                            flush=True,
                        )
                        time.sleep(attempt)
                        continue
                    detail = ""
                    try:
                        parsed_error = json.loads(body) if body else None
                    except ValueError:
                        parsed_error = None
                    if isinstance(parsed_error, dict) and isinstance(
                        parsed_error.get("message"), str
                    ):
                        detail = f": {parsed_error['message'][:300]}"
                    require(
                        False, f"GitHub {method} {path} failed (HTTP {code or 'unknown'}){detail}"
                    )
                try:
                    return json.loads(body)
                except ValueError as failure:
                    raise ReleaseError(f"invalid GitHub response for {path}") from failure
            except subprocess.TimeoutExpired:
                if attempt < max_attempts:
                    print(
                        f"GitHub {method} {path} timed out, retrying ({attempt}/{max_attempts})...",
                        file=sys.stderr,
                        flush=True,
                    )
                    time.sleep(attempt)
                    continue
                raise

    MAX_UPLOAD_WORKERS = 4

    def upload(self, tag, path):
        """Handle upload for tag, path."""
        result = subprocess.run(
            ["gh", "release", "upload", tag, str(path.resolve()), "--repo", REPOSITORY],
            capture_output=True,
            text=True,
            timeout=600,
        )
        require(result.returncode == 0, f"GitHub asset upload failed: {path.name}")

    def upload_many(self, tag, paths):
        """Handle upload many for tag, paths."""
        targets = list(paths)
        if not targets:
            return
        if type(self) is GitHub and len(targets) > 1:
            with ThreadPoolExecutor(max_workers=min(self.MAX_UPLOAD_WORKERS, len(targets))) as pool:
                list(pool.map(lambda path: self.upload(tag, path), targets))
            return
        for path in targets:
            self.upload(tag, path)
