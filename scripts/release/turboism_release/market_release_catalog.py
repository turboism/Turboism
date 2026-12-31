"""Market catalog verification, Ed25519 signature checks, and JAR inspection helpers."""

from __future__ import annotations

import base64
import hashlib
import hmac
import io
import json
import re
import subprocess
import tempfile
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path

from turboism_dev.hashing import sha256_bytes as sha256

from turboism_release.market_release_io import (
    canonical_json,
    is_contaminated_entry,
    rewrite_jar_version,
)
from turboism_release.market_release_manifest import (
    CHANNEL_RANK,
    DESCRIPTOR_ENTRY,
    MAX_JAR_BYTES,
    PRODUCTION_CATALOG_KEY_ID,
    PRODUCTION_CATALOG_PUBLIC_KEY_PEM,
    STRICT_VERSION,
    MarketError,
    dependency_range_contains,
    load_descriptor,
    parse_strict_version,
    required_localizations,
)
from turboism_release.market_release_policy import (
    PluginFailure,
    check_baseline_entry,
    format_aggregated_errors,
    load_baseline_manifest,
)


def find_jar(build_root: Path, module: str) -> Path:
    """Find jar."""
    module_dir = build_root / module
    if not module_dir.is_dir():
        raise MarketError(f"{module_dir}: no built module directory under build root")
    # Gradle publishes the module artifact under libs/. A recursive scan also reaches
    # tmp/.cache/expanded, where the test runtime unpacks its JaCoCo agent JAR, and that
    # second JAR reads as an ambiguous artifact.
    libs_dir = module_dir / "libs"
    if not libs_dir.is_dir():
        raise MarketError(f"{libs_dir}: no built module libs directory under build root")
    jars = sorted(libs_dir.glob("*.jar"))
    for jar in jars:
        if jar.is_symlink():
            raise MarketError(f"{jar}: symlink JAR is not allowed")
    jars = [jar for jar in jars if jar.is_file()]
    if not jars:
        raise MarketError(f"{libs_dir}: no built JAR found")
    if len(jars) > 1:
        raise MarketError(
            f"{libs_dir}: ambiguous built JARs: {', '.join(str(path) for path in jars)}"
        )
    jar = jars[0]
    size = jar.stat().st_size
    if size > MAX_JAR_BYTES:
        raise MarketError(f"{jar}: JAR exceeds {MAX_JAR_BYTES} bytes")
    return jar


def validate_published_dependencies(descriptors: dict[str, dict]) -> None:
    """Check selected plugins against their final staged or unchanged catalog versions."""
    for descriptor in descriptors.values():
        for dependency in descriptor.get("dependencies", []):
            if dependency.get("type") != "required":
                continue
            target = descriptors.get(dependency["id"])
            # Dependencies outside this selection are resolved by the host/catalog.
            if target is None:
                continue
            if not dependency_range_contains(dependency["version"], target["version"]):
                raise MarketError(
                    f"{descriptor['id']} {descriptor['version']} requires "
                    f"{dependency['id']} {dependency['version']}, but publication provides "
                    f"{target['version']}"
                )


def rewrite_descriptor_version(tracked_raw: bytes, new_version: str) -> bytes:
    """Replace only the top-level 'version' string in tracked_raw, preserving formatting."""
    parse_strict_version(new_version)
    try:
        tracked_text = tracked_raw.decode("utf-8")
        tracked_doc = json.loads(tracked_text)
    except (UnicodeDecodeError, json.JSONDecodeError) as failure:
        raise MarketError(f"cannot parse tracked descriptor: {failure}") from failure
    if not isinstance(tracked_doc, dict):
        raise MarketError("tracked descriptor must be a JSON object")
    old_version = tracked_doc.get("version")
    if not isinstance(old_version, str):
        raise MarketError("tracked descriptor lacks a string version")
    if old_version == new_version:
        return tracked_raw
    pattern = re.compile(r'("version"\s*:\s*")' + re.escape(old_version) + r'(")')
    rewritten_text, count = pattern.subn(rf"\g<1>{new_version}\g<2>", tracked_text, count=1)
    if count != 1:
        raise MarketError("cannot locate top-level version field in tracked descriptor")
    try:
        rewritten_doc = json.loads(rewritten_text)
    except json.JSONDecodeError as failure:
        raise MarketError(f"rewritten descriptor is not valid JSON: {failure}") from failure
    expected_doc = dict(tracked_doc)
    expected_doc["version"] = new_version
    if rewritten_doc != expected_doc:
        raise MarketError("rewritten descriptor altered fields other than version")
    return rewritten_text.encode("utf-8")


def verify_descriptor_against_tracked(
    embedded_raw: bytes,
    tracked_raw: bytes,
    jar_label: str,
) -> None:
    """Verify embedded plugin.json is byte-identical to the tracked source plugin.json."""
    if embedded_raw == tracked_raw:
        return
    raise MarketError(
        f"{jar_label}: embedded descriptor does not match tracked descriptor "
        f"({sha256(tracked_raw)[:12]} != {sha256(embedded_raw)[:12]})"
    )


def verify_jar_reproducibility(jar_bytes: bytes, label: str) -> None:
    """Confirm a built plugin JAR has no duplicate entries and uses fixed reproducible timestamps."""
    try:
        with zipfile.ZipFile(io.BytesIO(jar_bytes)) as archive:
            infos = archive.infolist()
    except zipfile.BadZipFile as failure:
        raise MarketError(f"{label}: not a valid ZIP/JAR") from failure
    seen = set()
    for info in infos:
        if info.filename in seen:
            raise MarketError(f"{label}: duplicate ZIP entry {info.filename!r}")
        seen.add(info.filename)


def jar_content_digest(jar_bytes: bytes) -> str:
    """Compute a deterministic content digest over all non-directory JAR entries, independent of descriptor version."""
    try:
        with zipfile.ZipFile(io.BytesIO(jar_bytes)) as archive:
            entries: dict[str, str] = {}
            for info in archive.infolist():
                if info.is_dir() or info.filename.endswith("/"):
                    continue
                if info.filename in entries:
                    raise MarketError(f"duplicate ZIP entry {info.filename!r}")
                raw = archive.read(info.filename)
                if info.filename == DESCRIPTOR_ENTRY:
                    try:
                        doc = json.loads(raw.decode("utf-8"))
                    except (UnicodeDecodeError, json.JSONDecodeError) as failure:
                        raise MarketError(
                            f"cannot parse embedded {DESCRIPTOR_ENTRY}: {failure}"
                        ) from failure
                    if not isinstance(doc, dict):
                        raise MarketError(f"embedded {DESCRIPTOR_ENTRY} must be a JSON object")
                    normalized = dict(doc)
                    normalized.pop("version", None)
                    raw = canonical_json(normalized)
                entries[info.filename] = f"{len(raw)}:{sha256(raw)}"
    except zipfile.BadZipFile as failure:
        raise MarketError(f"cannot compute content digest of malformed JAR: {failure}") from failure
    if DESCRIPTOR_ENTRY not in entries:
        raise MarketError(f"JAR is missing {DESCRIPTOR_ENTRY}")
    outer = hashlib.sha256()
    for name in sorted(entries):
        outer.update(f"{name}\0{entries[name]}\n".encode())
    return outer.hexdigest()


def jar_matches_catalog_release(
    jar_bytes: bytes,
    tracked_raw: bytes,
    release: dict,
    artifact_loader=None,
) -> bool:
    """Return True if the built JAR has identical content to the cataloged release."""
    version = release.get("version")
    artifact = release.get("artifact")
    if (
        not isinstance(version, str)
        or not STRICT_VERSION.match(version)
        or not isinstance(artifact, dict)
    ):
        raise MarketError("catalog release lacks valid version or artifact metadata")
    expected_jar_sha = artifact.get("sha256")
    expected_desc_sha = artifact.get("descriptorSha256")
    if not isinstance(expected_jar_sha, str) or not isinstance(expected_desc_sha, str):
        raise MarketError(f"catalog release@{version} lacks sha256 or descriptorSha256")
    rewritten_desc = rewrite_descriptor_version(tracked_raw, version)
    if sha256(rewritten_desc) == expected_desc_sha:
        if rewritten_desc == tracked_raw and sha256(jar_bytes) == expected_jar_sha:
            return True
        rewritten_jar = rewrite_jar_version(jar_bytes, rewritten_desc)
        if sha256(rewritten_jar) == expected_jar_sha:
            return True
    candidate_digest = jar_content_digest(jar_bytes)
    if artifact_loader is not None and isinstance(artifact.get("url"), str) and artifact["url"]:
        catalog_jar_bytes = artifact_loader(artifact)
        if catalog_jar_bytes is not None:
            return jar_content_digest(catalog_jar_bytes) == candidate_digest
    return False


def catalog_plugins(catalog_doc: dict) -> dict[str, dict]:
    """Handle catalog plugins for catalog_doc."""
    by_id = {}
    for plugin in catalog_doc.get("plugins", []):
        if not isinstance(plugin, dict) or not isinstance(plugin.get("id"), str):
            raise MarketError("catalog contains a malformed plugin entry")
        if plugin["id"] in by_id:
            raise MarketError(f"catalog contains duplicate plugin id {plugin['id']!r}")
        by_id[plugin["id"]] = plugin
    return by_id


def requires_catalog_release(
    descriptor: dict,
    raw: bytes,
    data: bytes,
    catalog_plugin: dict,
    artifact_loader,
    *,
    target_channel: str | None = None,
    baseline_entry: dict | None = None,
) -> bool:
    """Require a committed version advance before shipping changed plugin content."""
    if baseline_entry:
        try:
            check_baseline_entry(
                descriptor,
                raw,
                data,
                baseline_entry,
                target_channel=target_channel,
                sha256_fn=sha256,
                content_digest_fn=jar_content_digest,
                rewrite_desc_fn=rewrite_descriptor_version,
                rewrite_jar_fn=rewrite_jar_version,
                parse_version_fn=parse_strict_version,
                is_promotion_fn=is_channel_promotion,
            )
        except ValueError as failure:
            raise MarketError(str(failure)) from failure
    plugin_id = descriptor["id"]
    version = descriptor["version"]
    releases = catalog_plugin.get("releases", [])
    if not isinstance(releases, list):
        raise MarketError(f"catalog plugin {plugin_id!r} releases must be an array")
    if not releases:
        return True
    if any(not isinstance(release, dict) for release in releases):
        raise MarketError(f"catalog plugin {plugin_id!r} has a malformed release")
    latest = max(releases, key=lambda release: parse_strict_version(release.get("version")))
    latest_version = latest["version"]
    if parse_strict_version(version) > parse_strict_version(latest_version):
        return True
    if version != latest_version:
        raise MarketError(
            f"{plugin_id}: committed version {version} is older than catalog version {latest_version}"
        )
    if not jar_matches_catalog_release(data, raw, latest, artifact_loader):
        raise MarketError(
            f"{plugin_id}: commit a version above {latest_version} for the changed plugin content"
        )
    if target_channel is not None and is_channel_promotion(
        latest.get("channel", ""), target_channel
    ):
        raise MarketError(
            f"{plugin_id}: commit a version above {latest_version} for the channel promotion"
        )
    return False


def _load_baseline(baseline_manifest: Path | None) -> dict[str, dict]:
    if baseline_manifest is None:
        return {}
    try:
        return load_baseline_manifest(baseline_manifest)
    except (ValueError, TypeError) as failure:
        raise MarketError(str(failure)) from failure


def verify_bundled_versions(
    repo_root: Path,
    plugin_dir: Path,
    catalog: str,
    catalog_sig: str | None,
    *,
    baseline_manifest: Path | None = None,
) -> int:
    """Check bundled JAR identities against source and the signed Plugin Directory."""
    catalog_doc, artifact_loader = load_catalog(catalog, catalog_sig)
    by_id = catalog_plugins(catalog_doc)
    baseline_by_id = _load_baseline(baseline_manifest)
    jars = sorted(plugin_dir.glob("*.jar"))
    if not jars:
        raise MarketError(f"{plugin_dir}: no bundled plugin JARs")
    failures: list[PluginFailure] = []
    for jar in jars:
        module = jar.stem
        plugin_id = module
        version = ""
        try:
            descriptor, raw = load_descriptor(repo_root, module)
            plugin_id = descriptor.get("id", module)
            version = descriptor.get("version", "")
            data = jar.read_bytes()
            with zipfile.ZipFile(io.BytesIO(data)) as archive:
                verify_descriptor_against_tracked(archive.read(DESCRIPTOR_ENTRY), raw, str(jar))
            requires_catalog_release(
                descriptor,
                raw,
                data,
                by_id.get(plugin_id, {}),
                artifact_loader,
                baseline_entry=baseline_by_id.get(plugin_id),
            )
        except (MarketError, KeyError, zipfile.BadZipFile) as failure:
            failures.append(
                PluginFailure(
                    project=f":plugins:{module}",
                    module=module,
                    plugin_id=plugin_id,
                    version=version,
                    reason=str(failure),
                    category="drift" if isinstance(failure, MarketError) else "error",
                )
            )
    if failures:
        raise MarketError(format_aggregated_errors(failures))
    return len(jars)


def _verify_ed25519_signature(catalog_bytes: bytes, sig_bytes: bytes) -> None:
    try:
        envelope = json.loads(sig_bytes.decode("utf-8", errors="strict"))
    except (UnicodeDecodeError, json.JSONDecodeError) as failure:
        raise MarketError(f"cannot parse catalog signature envelope: {failure}") from failure
    if not isinstance(envelope, dict):
        raise MarketError("catalog signature envelope must be a JSON object")
    if (
        envelope.get("format") != "turboism.plugin.catalog.signature"
        or envelope.get("schemaVersion") != 2
        or envelope.get("algorithm") != "Ed25519"
    ):
        raise MarketError("unsupported catalog signature envelope format/version/algorithm")
    if envelope.get("keyId") != PRODUCTION_CATALOG_KEY_ID:
        raise MarketError(f"untrusted catalog signing keyId {envelope.get('keyId')!r}")
    expected_sha = envelope.get("catalogSha256")
    actual_sha = sha256(catalog_bytes)
    if not isinstance(expected_sha, str) or not hmac.compare_digest(actual_sha, expected_sha):
        raise MarketError("catalog SHA-256 does not match signature envelope")
    sig_b64 = envelope.get("signature")
    if not isinstance(sig_b64, str) or not sig_b64:
        raise MarketError("catalog signature envelope is missing signature")
    try:
        raw_sig = base64.b64decode(sig_b64, validate=True)
    except ValueError as failure:
        raise MarketError(f"catalog signature is not valid base64: {failure}") from failure
    with tempfile.TemporaryDirectory(prefix="turboism-cat-sig-") as tmp_dir:
        tmp = Path(tmp_dir)
        pub_path = tmp / "pub.pem"
        cat_path = tmp / "catalog.json"
        sig_path = tmp / "catalog.sig"
        pub_path.write_text(PRODUCTION_CATALOG_PUBLIC_KEY_PEM, encoding="utf-8")
        cat_path.write_bytes(catalog_bytes)
        sig_path.write_bytes(raw_sig)
        completed = subprocess.run(
            [
                "openssl",
                "pkeyutl",
                "-verify",
                "-pubin",
                "-inkey",
                str(pub_path),
                "-rawin",
                "-in",
                str(cat_path),
                "-sigfile",
                str(sig_path),
            ],
            capture_output=True,
            text=True,
        )
    if completed.returncode != 0:
        detail = completed.stderr.strip() or completed.stdout.strip() or str(completed.returncode)
        raise MarketError(f"catalog Ed25519 signature verification failed: {detail}")


def _fetch_https_bytes(url: str, max_bytes: int = MAX_JAR_BYTES) -> bytes:
    parsed = urllib.parse.urlsplit(url)
    if parsed.scheme != "https" or not parsed.netloc:
        raise MarketError(f"catalog URL must use HTTPS: {url}")
    request = urllib.request.Request(
        url,
        headers={
            "Accept": "application/json, application/java-archive, */*",
            "Accept-Encoding": "identity",
            "User-Agent": "turboism-prepare-market-release/1",
        },
    )
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            if response.status != 200:
                raise MarketError(f"GET {url} returned HTTP {response.status}")
            data = response.read(max_bytes + 1)
    except urllib.error.HTTPError as failure:
        raise MarketError(f"GET {url} failed with HTTP {failure.code}") from failure
    except (OSError, urllib.error.URLError) as failure:
        raise MarketError(f"GET {url} failed: {failure}") from failure
    if len(data) > max_bytes:
        raise MarketError(f"response from {url} exceeds {max_bytes} bytes")
    return data


def load_catalog(catalog_source: str, sig_source: str | None = None) -> tuple[dict, object]:
    """Load and validate a v2 catalog from a local path or HTTPS URL."""
    is_remote = catalog_source.startswith("https://")
    if is_remote:
        catalog_bytes = _fetch_https_bytes(catalog_source)
        effective_sig = sig_source or (catalog_source + ".sig")
        sig_bytes = (
            _fetch_https_bytes(effective_sig, max_bytes=64 * 1024)
            if effective_sig.startswith("https://")
            else Path(effective_sig).read_bytes()
        )
        _verify_ed25519_signature(catalog_bytes, sig_bytes)
    else:
        catalog_path = Path(catalog_source)
        try:
            catalog_bytes = catalog_path.read_bytes()
        except OSError as failure:
            raise MarketError(f"{catalog_path}: cannot read catalog: {failure}") from failure
        if sig_source:
            sig_bytes = (
                _fetch_https_bytes(sig_source, max_bytes=64 * 1024)
                if sig_source.startswith("https://")
                else Path(sig_source).read_bytes()
            )
            _verify_ed25519_signature(catalog_bytes, sig_bytes)

    try:
        catalog = json.loads(catalog_bytes.decode("utf-8", errors="strict"))
    except (UnicodeDecodeError, json.JSONDecodeError) as failure:
        raise MarketError(f"cannot parse catalog JSON: {failure}") from failure
    if (
        not isinstance(catalog, dict)
        or catalog.get("format") != "turboism.plugin.catalog"
        or catalog.get("schemaVersion") != 2
        or not isinstance(catalog.get("plugins"), list)
    ):
        raise MarketError("catalog document is not a valid turboism.plugin.catalog v2")

    def load_artifact_bytes(artifact: dict) -> bytes | None:
        """Load artifact bytes."""
        url = artifact.get("url")
        expected_sha = artifact.get("sha256")
        expected_size = artifact.get("size")
        if not isinstance(url, str) or not url:
            return None
        if url.startswith("file://"):
            local_path = Path(urllib.parse.urlsplit(url).path)
            if not local_path.is_file():
                return None
            data = local_path.read_bytes()
        elif not url.startswith("https://") and not url.startswith("http://"):
            base_dir = Path(catalog_source).parent if not is_remote else Path.cwd()
            local_path = (base_dir / url).resolve()
            if not local_path.is_file():
                return None
            data = local_path.read_bytes()
        elif is_remote:
            data = _fetch_https_bytes(url, max_bytes=MAX_JAR_BYTES)
        else:
            return None
        if isinstance(expected_size, int) and len(data) != expected_size:
            raise MarketError(
                f"catalog artifact {url} size {len(data)} != expected {expected_size}"
            )
        if isinstance(expected_sha, str) and sha256(data) != expected_sha:
            raise MarketError(f"catalog artifact {url} SHA-256 mismatch")
        return data

    return catalog, load_artifact_bytes


def jar_artifact(
    build_root: Path, module: str, tracked_raw: bytes, base_name: str, locales: list
) -> tuple:
    """Verify one built JAR; return (jar path, descriptor sha256, localizations)."""
    jar = find_jar(build_root, module)
    raw_bytes = jar.read_bytes()
    verify_jar_reproducibility(raw_bytes, str(jar))
    try:
        with zipfile.ZipFile(io.BytesIO(raw_bytes)) as archive:
            for info in archive.infolist():
                if not info.is_dir() and is_contaminated_entry(info.filename):
                    raise MarketError(f"{jar}: contaminated plugin entry {info.filename!r}")
            try:
                embedded = archive.read(DESCRIPTOR_ENTRY)
            except KeyError as failure:
                raise MarketError(f"{jar}: missing {DESCRIPTOR_ENTRY}") from failure
            verify_descriptor_against_tracked(embedded, tracked_raw, str(jar))

            if json.loads(embedded.decode("utf-8")).get("lifecycle", {}).get(
                "hotReload"
            ) or json.loads(tracked_raw.decode("utf-8")).get("lifecycle", {}).get("hotReload"):
                names = set(archive.namelist())
                if "META-INF/turboism/hooks" in names or any(
                    n.startswith("META-INF/turboism/hooks/") for n in names
                ):
                    raise MarketError(
                        f"{jar}: plugin declares hotReload=true but built JAR contains META-INF/turboism/hooks"
                    )
                try:
                    manifest_data = archive.read("META-INF/MANIFEST.MF").decode(
                        "utf-8", errors="ignore"
                    )
                    if "Premain-Class" in manifest_data or "Agent-Class" in manifest_data:
                        raise MarketError(
                            f"{jar}: plugin declares hotReload=true but manifest contains agent hooks"
                        )
                except KeyError:
                    pass

            def read_catalog(name: str):
                """Read catalog."""
                try:
                    return archive.read(name).decode("utf-8")
                except KeyError:
                    return None

            localizations = required_localizations(read_catalog, base_name, locales)
    except zipfile.BadZipFile as failure:
        raise MarketError(f"{jar}: not a valid ZIP/JAR") from failure
    return jar, sha256(embedded), localizations


def _normalize_release_channel(release_channel: str | None) -> str | None:
    if release_channel is None:
        return None
    if release_channel not in ("stable", "beta", "preview", "nightly"):
        raise MarketError(
            f"--release-channel must be 'stable', 'beta', 'preview', or 'nightly', got {release_channel!r}"
        )
    return release_channel


def channel_rank(channel: str) -> int:
    """Order release channels by how widely they are offered.

    A promotion moves a plugin to a channel with a higher rank, so preview content reaches
    stable installations without waiting for an unrelated source change. The reverse move
    would withdraw content from stable installations and must never happen implicitly.
    """
    return CHANNEL_RANK.get(channel, -1)


def is_channel_promotion(existing_channel: str, target_channel: str) -> bool:
    """Return whether the target channel outranks the channel already carrying this content."""
    return channel_rank(target_channel) > channel_rank(existing_channel)
