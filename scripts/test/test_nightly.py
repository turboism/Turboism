"""Nightly policy tests: changed sources, shared identity and fail-closed publishing."""

import copy
import json
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT))
sys.path.insert(0, str(ROOT / "scripts/release"))
from turboism_release import build_identity as bi
from turboism_release import nightly as n

from scripts.release.test_build_identity import FakeGitHub as LedgerGitHub
from scripts.test.test_release_tooling import release

SHA = "a" * 40
OTHER = "b" * 40


def published(source=SHA, number=97, draft=False, contract="modern", base_version="1.2.4"):
    receipt = dict(
        bi.identity(f"{base_version}-0.nightly.{number}", source, str(100 + number), 1),
        buildNumber=number,
    )
    version = receipt["version"]
    if contract == "modern":
        names = [
            f"TurboismInstaller-{version}-full.exe",
            f"TurboismInstaller-{version}-thin.exe",
            f"turboism-{version}-full.zip",
            f"turboism-{version}-thin.zip",
            f"turboism-sdk-{version}.jar",
            f"turboism-event-processor-{version}.jar",
        ]
    elif contract == "legacy_core":
        names = [
            f"TurboismInstaller-{version}.exe",
            f"TurboismInstaller-{version}.jar",
            f"turboism-{version}-full.zip",
            f"turboism-{version}-lite.zip",
        ]
    elif contract == "legacy_sdk":
        names = [
            f"TurboismInstaller-{version}.exe",
            f"TurboismInstaller-{version}.jar",
            f"turboism-{version}-full.zip",
            f"turboism-{version}-lite.zip",
            f"turboism-sdk-{version}.jar",
        ]
    elif contract == "legacy_all":
        names = [
            f"TurboismInstaller-{version}.exe",
            f"TurboismInstaller-{version}.jar",
            f"turboism-{version}-full.zip",
            f"turboism-{version}-lite.zip",
            f"turboism-sdk-{version}.jar",
            f"turboism-event-processor-{version}.jar",
        ]
    else:
        raise ValueError(contract)
    return {
        "id": 1000 + number,
        "tag_name": "v" + version,
        "draft": draft,
        "prerelease": True,
        "published_at": "2026-09-09T00:00:00Z",
        "body": "<!-- turboism-build-v1 " + json.dumps(receipt) + " -->",
        "assets": [
            {"name": x, "state": "uploaded", "size": 123, "digest": "sha256:" + "c" * 64}
            for name in names
            for x in (name, name + ".sha256")
        ],
    }, receipt


class ReadOnlyGitHub:
    def __init__(self, releases):
        self.releases = releases
        self.calls = []

    def api(self, path, **kwargs):
        self.calls.append(path)
        if kwargs.get("method", "GET") != "GET":
            raise AssertionError("preflight must not mutate state")
        if path.startswith("releases?"):
            return copy.deepcopy(self.releases)
        if path.startswith("compare/"):
            return {"status": "ahead"}
        if path.startswith("git/ref/tags/"):
            raw = next(r for r in self.releases if r["tag_name"] == path.split("/")[-1])
            return {
                "object": {
                    "type": "commit",
                    "sha": n.receipt_from_body(raw["body"])["sourceRevision"],
                }
            }
        if path.startswith("contents/entries/"):
            rec = next(
                n.receipt_from_body(r["body"])
                for r in self.releases
                if path.split("/")[2].split(".json")[0]
                == f"{n.receipt_from_body(r['body'])['runId']}-{n.receipt_from_body(r['body'])['runAttempt']}"
            )
            import base64

            return {
                "encoding": "base64",
                "content": base64.b64encode(json.dumps(rec).encode()).decode(),
            }
        raise AssertionError(path)


class NightlyPolicyTest(unittest.TestCase):
    def test_first_run_builds(self):
        p = n.plan(ReadOnlyGitHub([]), SHA, "1.2.3")
        self.assertTrue(p["should_build"])
        self.assertEqual(p["source_sha"], SHA)

    def test_same_successful_source_skips_without_a_counter_write(self):
        api = ReadOnlyGitHub([published()[0]])
        p = n.plan(api, SHA, "1.2.3")
        self.assertFalse(p["should_build"])
        self.assertEqual(p["reason"], "already_published")
        self.assertTrue(all("counter.json" not in call for call in api.calls))

    def test_new_source_builds_even_if_commit_is_older_than_24_hours(self):
        self.assertTrue(n.plan(ReadOnlyGitHub([published()[0]]), OTHER, "1.2.3")["should_build"])

    def test_failed_unpublished_build_does_not_become_the_baseline(self):
        old, _ = published(OTHER, 96)
        failed, _ = published(SHA, 97, draft=True)
        self.assertTrue(n.plan(ReadOnlyGitHub([old, failed]), SHA, "1.2.3")["should_build"])

    def test_latest_success_uses_verified_build_sequence_not_api_order(self):
        old, _ = published(OTHER, 95)
        current, _ = published(SHA, 97)
        self.assertFalse(n.plan(ReadOnlyGitHub([old, current]), SHA, "1.2.3")["should_build"])

    def test_api_failure_is_not_no_change(self):
        class Failed:
            def api(self, *a, **k):
                raise RuntimeError("HTTP 403")

        with self.assertRaises(RuntimeError):
            n.plan(Failed(), SHA, "1.2.3")

    def test_malformed_published_nightly_is_not_silently_used_as_baseline(self):
        raw, _ = published()
        raw["assets"].pop()
        with self.assertRaises(ValueError):
            n.plan(ReadOnlyGitHub([raw]), SHA, "1.2.3")

    def test_next_version_line_is_after_latest_stable_without_changing_source(self):
        raw = {"id": 1, "tag_name": "v1.2.3", "draft": False, "prerelease": False}
        self.assertEqual(n.plan(ReadOnlyGitHub([raw]), SHA, "1.2.3")["base_version"], "1.2.4")
        self.assertEqual(n.plan(ReadOnlyGitHub([raw]), SHA, "1.3.0")["base_version"], "1.3.0")

    def test_nightly_base_never_regresses_behind_prior_nightly(self):
        raw, _ = published()
        self.assertEqual(n.plan(ReadOnlyGitHub([raw]), OTHER, "1.2.3")["base_version"], "1.2.4")

    def test_legacy_eight_asset_contract_recognized_as_published_baseline(self):
        legacy, _ = published(SHA, 101, contract="legacy_core")
        api = ReadOnlyGitHub([legacy])
        p = n.plan(api, SHA, "1.2.3")
        self.assertFalse(p["should_build"])
        self.assertEqual(p["reason"], "already_published")
        self.assertEqual(p["previous_source"], SHA)

    def test_legacy_ten_and_twelve_asset_contracts_recognized_as_published_baseline(self):
        for contract in ("legacy_sdk", "legacy_all"):
            with self.subTest(contract=contract):
                legacy, _ = published(SHA, 101, contract=contract)
                api = ReadOnlyGitHub([legacy])
                p = n.plan(api, SHA, "1.2.3")
                self.assertFalse(p["should_build"])
                self.assertEqual(p["reason"], "already_published")

    def test_legacy_baseline_builds_when_new_source_arrives(self):
        legacy, _ = published(SHA, 101, contract="legacy_core")
        api = ReadOnlyGitHub([legacy])
        p = n.plan(api, OTHER, "1.2.3")
        self.assertTrue(p["should_build"])
        self.assertEqual(p["reason"], "new_source")
        self.assertEqual(p["previous_source"], SHA)

    def test_diverged_source_history_reports_actionable_diagnostic_context(self):
        raw, _ = published(OTHER, 101, contract="legacy_core")

        class DivergedGitHub(ReadOnlyGitHub):
            def api(self, path, **kwargs):
                if path.startswith("compare/"):
                    return {"status": "diverged"}
                return super().api(path, **kwargs)

        with self.assertRaises(ValueError) as ctx:
            n.plan(DivergedGitHub([raw]), SHA, "1.2.3")
        msg = str(ctx.exception)
        self.assertIn("Nightly source history diverged", msg)
        self.assertIn(OTHER, msg)
        self.assertIn(SHA, msg)
        self.assertIn("relation='diverged'", msg)
        self.assertIn("workflow_dispatch", msg)

    def test_outdated_source_skips_cleanly(self):
        raw, _ = published(OTHER, 101, contract="legacy_core")
        for relation in ("behind", "identical"):
            with self.subTest(relation=relation):

                class RelatedGitHub(ReadOnlyGitHub):
                    _relation = relation

                    def api(self, path, **kwargs):
                        if path.startswith("compare/"):
                            return {"status": self._relation}
                        return super().api(path, **kwargs)

                p = n.plan(RelatedGitHub([raw]), SHA, "1.2.3")
                self.assertFalse(p["should_build"])
                self.assertEqual(p["reason"], "outdated_source")

    def test_missing_published_at_reports_tag_in_error_message(self):
        raw, _ = published(SHA, 101)
        raw["published_at"] = None
        with self.assertRaises(ValueError) as ctx:
            n.plan(ReadOnlyGitHub([raw]), SHA, "1.2.3")
        self.assertIn(raw["tag_name"], str(ctx.exception))

    def test_receipt_requires_unique_exact_nightly_identity(self):
        raw, rec = published(number=7)
        self.assertEqual(n.receipt_from_body(raw["body"]), rec)
        for body in [
            "",
            raw["body"] * 2,
            raw["body"].replace("1.2.4-0.nightly.7", "1.2.4-0.nightly.8"),
        ]:
            with self.assertRaises(ValueError):
                n.receipt_from_body(body)

    def test_pre_rewrite_mismatched_nightlies_are_skipped_and_preserve_version_floor(self):
        pre_rewrite_tags = [
            ("0.43.10", 3),
            ("0.45.0", 10),
            ("0.48.2", 18),
            ("0.50.1", 25),
            ("0.52.0", 31),
            ("0.55.1", 42),
            ("0.58.0", 50),
            ("0.60.2", 59),
            ("0.63.0", 67),
            ("0.65.1", 74),
            ("0.67.0", 81),
            ("0.68.1", 88),
        ]
        raws = []
        for base, num in pre_rewrite_tags:
            raw, _ = published(source="4" * 40, number=num, base_version=base)
            # Simulate rewritten/missing receipts and assets that would fail validate_published.
            raw["assets"].pop()
            raws.append(raw)

        class StrictNoTagOrCompareGitHub(ReadOnlyGitHub):
            def api(self, path, **kwargs):
                if path.startswith(("git/ref/tags/", "contents/entries/", "compare/")):
                    raise AssertionError(f"pre-rewrite nightly must not trigger {path}")
                return super().api(path, **kwargs)

        api = StrictNoTagOrCompareGitHub(raws)
        plan = n.plan(api, SHA, "0.67.0")
        self.assertTrue(plan["should_build"])
        self.assertEqual(plan["reason"], "first_nightly")
        self.assertIsNone(plan["previous_source"])
        self.assertEqual(plan["base_version"], "0.68.1")

        # Latest stable + 1 patch still advances base_version above 0.68.1.
        stable = {"id": 1, "tag_name": "v0.70.3", "draft": False, "prerelease": False}
        plan_with_stable = n.plan(StrictNoTagOrCompareGitHub([*raws, stable]), SHA, "0.70.3")
        self.assertTrue(plan_with_stable["should_build"])
        self.assertEqual(plan_with_stable["reason"], "first_nightly")
        self.assertEqual(plan_with_stable["base_version"], "0.70.4")

    def test_post_cutoff_tampered_nightly_fails_closed(self):
        build_num = n.PRE_REWRITE_MAX_BUILD_NUMBER + 1
        # 1. Missing asset
        raw, _ = published(SHA, build_num, base_version="0.70.4")
        raw["assets"].pop()
        with self.assertRaises(ValueError):
            n.plan(ReadOnlyGitHub([raw]), OTHER, "0.70.3")

        # 2. Altered asset digest
        raw, _ = published(SHA, build_num, base_version="0.70.4")
        raw["assets"][0]["digest"] = "sha256:not-a-valid-digest"
        with self.assertRaises(ValueError):
            n.plan(ReadOnlyGitHub([raw]), OTHER, "0.70.3")

        # 3. Mismatched tag SHA
        raw, _ = published(SHA, build_num, base_version="0.70.4")

        class BadTagGitHub(ReadOnlyGitHub):
            def api(self, path, **kwargs):
                if path.startswith("git/ref/tags/"):
                    return {"object": {"type": "commit", "sha": "d" * 40}}
                return super().api(path, **kwargs)

        with self.assertRaises(ValueError) as ctx:
            n.plan(BadTagGitHub([raw]), OTHER, "0.70.3")
        self.assertIn("Nightly source/tag mismatch", str(ctx.exception))

        # 4. Build-ledger discrepancy
        raw, rec = published(SHA, build_num, base_version="0.70.4")

        class BadLedgerGitHub(ReadOnlyGitHub):
            def api(self, path, **kwargs):
                if path.startswith("contents/entries/"):
                    import base64

                    tampered = {**rec, "sourceRevision": "e" * 40}
                    return {
                        "encoding": "base64",
                        "content": base64.b64encode(json.dumps(tampered).encode()).decode(),
                    }
                return super().api(path, **kwargs)

        with self.assertRaises(ValueError) as ctx:
            n.plan(BadLedgerGitHub([raw]), OTHER, "0.70.3")
        self.assertIn("build ledger", str(ctx.exception))

    def test_post_cutoff_nightly_becomes_baseline_after_pre_rewrite_releases(self):
        legacy, _ = published(
            source="4" * 40, number=n.PRE_REWRITE_MAX_BUILD_NUMBER, base_version="0.68.1"
        )
        legacy["assets"].pop()
        active, _ = published(
            source=SHA, number=n.PRE_REWRITE_MAX_BUILD_NUMBER + 1, base_version="0.70.4"
        )
        api = ReadOnlyGitHub([legacy, active])
        plan = n.plan(api, OTHER, "0.70.3")
        self.assertTrue(plan["should_build"])
        self.assertEqual(plan["reason"], "new_source")
        self.assertEqual(plan["previous_source"], SHA)
        self.assertEqual(plan["base_version"], "0.70.4")
        self.assertTrue(any(call == f"compare/{SHA}...{OTHER}" for call in api.calls))


class NightlyAllocationTest(unittest.TestCase):
    def test_nightly_uses_same_counter_and_version_suffix(self):
        api = LedgerGitHub()
        first = bi.allocate(api, bi.identity("1.2.3", SHA, "40", 1))
        second = bi.allocate(api, bi.identity("1.2.4", OTHER, "41", 1), nightly=True)
        self.assertEqual(first["buildNumber"], 1)
        self.assertEqual(second["buildNumber"], 2)
        self.assertEqual(second["version"], "1.2.4-0.nightly.2")
        self.assertEqual(second["channel"], "nightly")
        self.assertEqual(
            bi.allocate(api, bi.identity("1.2.4", OTHER, "41", 1), nightly=True), second
        )

    def test_rebuilt_attempt_gets_new_number_but_sync_does_not(self):
        api = LedgerGitHub()
        a = bi.allocate(api, bi.identity("1.2.4", SHA, "41", 1), nightly=True)
        b = bi.allocate(api, bi.identity("1.2.4", SHA, "41", 2), nightly=True)
        self.assertEqual(b["buildNumber"], a["buildNumber"] + 1)

    def test_allocator_rejects_prerelease_as_a_nightly_base(self):
        with self.assertRaises(ValueError):
            bi.allocate(LedgerGitHub(), bi.identity("1.2.4-beta.1", SHA, "1", 1), nightly=True)


class NightlyPayloadTest(unittest.TestCase):
    def test_nightly_version_is_opt_in_and_stable_rules_are_unchanged(self):
        with self.assertRaises(ValueError):
            release.release_artifacts(Path("."), "1.2.4-0.nightly.7")
        self.assertEqual(
            len(release.release_artifacts(Path("."), "1.2.4-0.nightly.7", channel="nightly")), 10
        )
        for v in ["1.2.4", "1.2.4-beta.7", "1.2.4-0.nightly.07"]:
            with self.assertRaises(ValueError):
                release.release_artifacts(Path("."), v, channel="nightly")

    def test_partial_published_release_or_modified_bytes_cannot_be_success(self):
        raw, rec = published()
        expected = {
            a["name"]: {"size": a["size"], "sha256": a["digest"][7:]} for a in raw["assets"]
        }
        self.assertEqual(n.missing_assets(raw, expected, raw["tag_name"]), [])
        for mutate in [
            lambda r: r["assets"].pop(),
            lambda r: r["assets"][0].update(digest="sha256:" + "e" * 64),
            lambda r: r.update(prerelease=False),
        ]:
            r = copy.deepcopy(raw)
            mutate(r)
            with self.assertRaises(ValueError):
                n.missing_assets(r, expected, raw["tag_name"])

    def test_canonical_sets_contain_expected_historical_and_modern_rosters(self):
        sets = n.canonical_sets_for("1.2.4-0.nightly.7")
        self.assertEqual(len(sets), 6)
        sizes = {len(s) for s in sets}
        self.assertEqual(sizes, {8, 10, 12})
        raw, rec = published()
        expected = {
            a["name"]: {"size": a["size"], "sha256": a["digest"][7:]} for a in raw["assets"]
        }
        expected["unexpected-extra.jar"] = {"size": 1, "sha256": "a" * 64}
        with self.assertRaises(ValueError):
            n.missing_assets(raw, expected, raw["tag_name"])

    def test_draft_upload_is_resumable_and_never_overwrites(self):
        raw, _ = published(draft=True)
        expected = {
            a["name"]: {"size": a["size"], "sha256": a["digest"][7:]} for a in raw["assets"]
        }
        missing = raw["assets"].pop()["name"]
        self.assertEqual(n.missing_assets(raw, expected, raw["tag_name"]), [missing])


class NightlyPublisherTest(unittest.TestCase):
    def test_upload_failure_leaves_draft_and_retry_does_not_replace_files(self):
        from turboism_release.promotion import ReleaseError

        from scripts.test.test_release_promotion import FakeGitHub as BaseRemote

        raw, receipt = published()
        notes = raw["body"]

        class Remote(BaseRemote):
            def api(self, path, *, method="GET", data=None, optional=False):
                result = super().api(path, method=method, data=data, optional=optional)
                if path == "releases" and method == "POST":
                    self.release.update(prerelease=True, body=data["body"])
                if path == "releases/42" and method == "PATCH" and data.get("draft") is False:
                    self.release["published_at"] = "2026-09-09T01:00:00Z"
                return result

            def upload(self, tag, path):
                super().upload(tag, path)
                self.release["assets"][-1]["state"] = "uploaded"

        api = Remote({})
        with tempfile.TemporaryDirectory() as folder:
            dist = Path(folder)
            for name in n.names_for(receipt["version"]):
                (dist / name).write_bytes(b"test payload")
            import hashlib

            manifest = {
                "version": receipt["version"],
                "artifacts": [
                    {
                        "name": p.name,
                        "size": p.stat().st_size,
                        "sha256": hashlib.sha256(p.read_bytes()).hexdigest(),
                    }
                    for p in dist.iterdir()
                ],
            }
            api.fail_upload = True
            with self.assertRaises(ReleaseError):
                n.publish(api, dist, receipt, manifest, notes)
            self.assertTrue(api.release["draft"])
            self.assertTrue(api.release["prerelease"])
            n.publish(api, dist, receipt, manifest, notes)
            self.assertFalse(api.release["draft"])
            self.assertEqual(api.release["make_latest"], "false")
            writes = len(api.writes)
            n.publish(api, dist, receipt, manifest, notes)
            self.assertEqual(len(api.writes), writes)


class NightlyWorkflowTest(unittest.TestCase):
    def test_daily_0420_shanghai_and_changes_before_allocation(self):
        text = (ROOT / ".github/workflows/release.yml").read_text()
        self.assertIn("cron: '20 20 * * *'", text)
        self.assertIn("Asia/Shanghai", text)
        self.assertIn("needs.preflight.outputs.should_build == 'true'", text)
        self.assertIn("cancel-in-progress: false", text)
        self.assertNotIn("--force", text)
        self.assertIn("./.github/workflows/allocate-build.yml", text)
        self.assertIn("checkRelease", text)
        self.assertIn("github.ref == 'refs/heads/main'", text)

    def test_sdk_keeps_its_reviewed_bytes_while_product_jars_get_identity(self):
        text = (ROOT / "gradle/common-java.gradle.kts").read_text()
        self.assertIn(
            'project.path != ":sdk" && turboismBuildNumber.isNotEmpty()',
            " ".join(text.split()),
        )
        # The SDK surface is guarded by one reviewed snapshot that ships in the
        # repository and is diffed on every check. The pre-1.0 per-version anchor
        # table and its reconstruction machinery are gone, so the gate must be the
        # snapshot diff and nothing else.
        verifier = (ROOT / "gradle/sdk-api.gradle.kts").read_text()
        self.assertIn("checkSdkApiCurrent", verifier)
        self.assertIn('"verify-current"', verifier)
        self.assertIn("sdk/api-contracts/current.txt", verifier)
        self.assertTrue((ROOT / "sdk/api-contracts/current.txt").is_file())
        self.assertNotIn("SdkBaselineAnchor(", verifier)
        self.assertNotIn("sdkBaselineAnchors", verifier)
        self.assertNotIn("verify-exact", verifier)
        self.assertFalse((ROOT / "sdk/api-contracts/baselines").exists())
        self.assertNotIn("sdkExactCompatibilityCheckTasks", verifier)

    def test_nightly_publishing_does_not_replace_stable_or_call_legacy(self):
        text = (ROOT / "scripts/release/turboism_release/prerelease.py").read_text()
        self.assertIn('"make_latest": "false"', text)
        self.assertNotIn("updates.turboism.dev", text)
        notify = (ROOT / ".github/workflows/notify-release-api.yml").read_text()
        self.assertIn("Product release candidate", notify)

    def test_scheduled_failure_notification_job_contract(self):
        text = (ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8")
        self.assertIn("notify-scheduled-failure:", text)
        self.assertIn("github.event_name == 'schedule'", text)
        self.assertIn("failure()", text)
        self.assertIn("issues: write", text)
        # preflight remains strictly read-only.
        preflight_block = text.split("  preflight:\n", 1)[1].split("  allocate-build:\n", 1)[0]
        self.assertIn("contents: read", preflight_block)
        self.assertIn("actions: read", preflight_block)
        self.assertNotIn(": write", preflight_block)


if __name__ == "__main__":
    unittest.main()
