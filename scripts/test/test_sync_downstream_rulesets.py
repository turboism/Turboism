#!/usr/bin/env python3
"""Stdlib unit tests for scripts/sync_downstream_rulesets.py and
tooling/rulesets/downstream-rulesets.json.

Run: python3 scripts/test/test_sync_downstream_rulesets.py
"""

from __future__ import annotations

import copy
import http.server
import io
import json
import os
import sys
import tempfile
import threading
import unittest
import urllib.parse
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parents[2]
_SCRIPTS_DIR = str(ROOT / "scripts")
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

import sync_downstream_rulesets as sdr


class MockGitHubState:
    """In-memory GitHub REST API fixture for branches and rulesets."""

    def __init__(self) -> None:
        self.next_id = 100
        self.rulesets: dict[str, dict[int, dict[str, Any]]] = {
            "turboism/turboism-www": {},
            "turboism/turboism-docs": {},
            "turboism/turboism-plugin-directory": {},
        }
        self.private_free_repos = {"turboism/cubism-host-artifacts"}
        self.check_runs: dict[str, dict[str, list[dict[str, Any]]]] = {}
        self.requests: list[tuple[str, str]] = []

    def is_branch_protected(self, repo: str) -> bool:
        return any(
            rs.get("enforcement") == "active"
            and "refs/heads/main"
            in (rs.get("conditions") or {}).get("ref_name", {}).get("include", [])
            for rs in self.rulesets.get(repo, {}).values()
        )


def start_mock_server(state: MockGitHubState) -> tuple[http.server.ThreadingHTTPServer, str]:
    class Handler(http.server.BaseHTTPRequestHandler):
        def log_message(self, format: str, *args: Any) -> None:
            return

        def _send_json(self, status: int, body: Any) -> None:
            encoded = json.dumps(body).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(encoded)))
            self.end_headers()
            self.wfile.write(encoded)

        def _read_json(self) -> Any:
            length = int(self.headers.get("Content-Length", "0"))
            raw = self.rfile.read(length).decode("utf-8") if length else ""
            return json.loads(raw) if raw else None

        def do_GET(self) -> None:
            state.requests.append(("GET", self.path))
            path_only = self.path.split("?", 1)[0]
            parts = path_only.strip("/").split("/")
            if len(parts) < 4 or parts[0] != "repos":
                self._send_json(404, {"message": "Not Found"})
                return
            repo = f"{parts[1]}/{parts[2]}"
            rest = parts[3:]

            if rest == ["branches", "main"]:
                self._send_json(200, {"name": "main", "protected": state.is_branch_protected(repo)})
                return

            if len(rest) == 3 and rest[0] == "commits" and rest[2] == "check-runs":
                ref = rest[1]
                runs = state.check_runs.get(repo, {}).get(ref, [])
                query = urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query)
                per_page = int(query.get("per_page", ["30"])[0])
                page = int(query.get("page", ["1"])[0])
                start = (page - 1) * per_page
                page_runs = runs[start : start + per_page]
                self._send_json(200, {"total_count": len(runs), "check_runs": page_runs})
                return

            if rest == ["rulesets"]:
                if repo in state.private_free_repos:
                    self._send_json(
                        403,
                        {
                            "message": (
                                "Upgrade to GitHub Pro or make this repository public "
                                "to enable this feature."
                            )
                        },
                    )
                    return
                summaries = [
                    {
                        "id": rs["id"],
                        "name": rs["name"],
                        "target": rs["target"],
                        "enforcement": rs["enforcement"],
                    }
                    for rs in state.rulesets.get(repo, {}).values()
                ]
                self._send_json(200, summaries)
                return

            if len(rest) == 2 and rest[0] == "rulesets":
                rs_id = int(rest[1])
                rs = state.rulesets.get(repo, {}).get(rs_id)
                if rs is None:
                    self._send_json(404, {"message": "Not Found"})
                else:
                    self._send_json(200, rs)
                return

            self._send_json(404, {"message": "Not Found"})

        def do_POST(self) -> None:
            state.requests.append(("POST", self.path))
            parts = self.path.strip("/").split("/")
            if len(parts) == 4 and parts[0] == "repos" and parts[3] == "rulesets":
                repo = f"{parts[1]}/{parts[2]}"
                payload = self._read_json()
                rs_id = state.next_id
                state.next_id += 1
                stored = copy.deepcopy(payload)
                stored["id"] = rs_id
                stored["current_user_can_bypass"] = "never"
                state.rulesets.setdefault(repo, {})[rs_id] = stored
                self._send_json(201, stored)
                return
            self._send_json(404, {"message": "Not Found"})

        def do_PUT(self) -> None:
            state.requests.append(("PUT", self.path))
            parts = self.path.strip("/").split("/")
            if len(parts) == 5 and parts[0] == "repos" and parts[3] == "rulesets":
                repo = f"{parts[1]}/{parts[2]}"
                rs_id = int(parts[4])
                if rs_id not in state.rulesets.get(repo, {}):
                    self._send_json(404, {"message": "Not Found"})
                    return
                payload = self._read_json()
                stored = copy.deepcopy(payload)
                stored["id"] = rs_id
                stored["current_user_can_bypass"] = "never"
                state.rulesets[repo][rs_id] = stored
                self._send_json(200, stored)
                return
            self._send_json(404, {"message": "Not Found"})

    server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    host, port = server.server_address
    return server, f"http://{host}:{port}"


def invoke_cli(
    argv: list[str], env_overrides: dict[str, str | None] | None = None
) -> tuple[int, str, str]:
    saved_env: dict[str, str | None] = {}
    if env_overrides:
        for key, value in env_overrides.items():
            saved_env[key] = os.environ.get(key)
            if value is None:
                os.environ.pop(key, None)
            else:
                os.environ[key] = value
    stdout_buf = io.StringIO()
    stderr_buf = io.StringIO()
    try:
        with redirect_stdout(stdout_buf), redirect_stderr(stderr_buf):
            code = sdr.run(argv)
        return code, stdout_buf.getvalue(), stderr_buf.getvalue()
    finally:
        for key, old_val in saved_env.items():
            if old_val is None:
                os.environ.pop(key, None)
            else:
                os.environ[key] = old_val


class DeclarativeConfigContractTest(unittest.TestCase):
    def test_default_config_matches_baseline_requirements(self) -> None:
        config = sdr.load_config(sdr.DEFAULT_CONFIG_PATH)
        baseline = config["baseline"]

        self.assertEqual(baseline["source_repository"], "turboism/Turboism")
        self.assertEqual(baseline["source_ruleset_id"], 26441981)
        self.assertEqual(baseline["ruleset_name"], "protect-main")
        self.assertEqual(baseline["target"], "branch")
        self.assertEqual(baseline["enforcement"], "active")
        self.assertEqual(baseline["bypass_actors"], [])
        self.assertEqual(baseline["conditions"]["ref_name"]["include"], ["refs/heads/main"])

        rules_by_type = {rule["type"]: rule for rule in baseline["rules"]}
        self.assertEqual(
            set(rules_by_type),
            {"deletion", "non_fast_forward", "pull_request", "required_status_checks"},
        )

        pr_params = rules_by_type["pull_request"]["parameters"]
        self.assertEqual(pr_params["required_approving_review_count"], 0)
        self.assertTrue(pr_params["dismiss_stale_reviews_on_push"])
        self.assertTrue(pr_params["require_extra_approval_for_unattributed_changes"])
        self.assertEqual(pr_params["allowed_merge_methods"], ["merge", "squash", "rebase"])

        rsc_params = rules_by_type["required_status_checks"]["parameters"]
        self.assertFalse(rsc_params["strict_required_status_checks_policy"])
        self.assertFalse(rsc_params["do_not_enforce_on_create"])
        self.assertEqual(
            rsc_params["required_status_checks"],
            [
                {"context": "Commit hygiene / Check commit messages", "integration_id": 15368},
                {"context": "Check and build", "integration_id": 15368},
                {"context": "Browser verify", "integration_id": 15368},
            ],
        )

        managed_repos = [entry["repository"] for entry in config["managed_repositories"]]
        self.assertEqual(
            managed_repos,
            [
                "turboism/turboism-www",
                "turboism/turboism-docs",
                "turboism/turboism-plugin-directory",
            ],
        )

        managed_by_repo = {entry["repository"]: entry for entry in config["managed_repositories"]}
        self.assertEqual(
            managed_by_repo["turboism/turboism-plugin-directory"]["direct_main_push_workflows"],
            [".github/workflows/publish-plugin-directory-v2.yml"],
        )
        raw_downstream_text = sdr.DEFAULT_CONFIG_PATH.read_text(encoding="utf-8")
        self.assertNotIn("migrate-combined-release.yml", raw_downstream_text)

        exceptions = {entry["repository"]: entry for entry in config["exceptions"]}
        self.assertIn("turboism/cubism-host-artifacts", exceptions)
        artifacts = exceptions["turboism/cubism-host-artifacts"]
        self.assertTrue(artifacts["do_not_make_public"])
        self.assertEqual(artifacts["expected_http_status"], 403)
        self.assertEqual(artifacts["actions_billing_incident"]["job_id"], 160150737455)
        self.assertFalse(artifacts["actions_billing_incident"]["commit_hygiene_violation"])

    def test_validate_config_cli_offline(self) -> None:
        code, stdout, stderr = invoke_cli(["--validate-config", "--json"])
        self.assertEqual(code, 0, stderr)
        parsed = json.loads(stdout)
        self.assertEqual(parsed["status"], "VALID")
        self.assertEqual(len(parsed["managed_repositories"]), 3)
        self.assertEqual(parsed["exceptions"], ["turboism/cubism-host-artifacts"])


class MockGitHubSyncAndAuditTest(unittest.TestCase):
    def setUp(self) -> None:
        self.state = MockGitHubState()
        self.server, self.api_base = start_mock_server(self.state)

    def tearDown(self) -> None:
        self.server.shutdown()
        self.server.server_close()

    def test_audit_detects_drift_and_reports_private_exception_without_403_crash(self) -> None:
        code, stdout, stderr = invoke_cli(
            ["--mode", "audit", "--api-base", self.api_base, "--json"],
            env_overrides={"GITHUB_TOKEN": None, "GH_TOKEN": None},
        )
        self.assertEqual(code, 1, stderr)
        report = json.loads(stdout)
        by_repo = {item["repository"]: item for item in report["results"]}
        for repo in (
            "turboism/turboism-www",
            "turboism/turboism-docs",
            "turboism/turboism-plugin-directory",
        ):
            self.assertEqual(by_repo[repo]["status"], "DRIFT")
            self.assertFalse(by_repo[repo]["branch_protected"])
        artifacts = by_repo["turboism/cubism-host-artifacts"]
        self.assertEqual(artifacts["status"], "KNOWN_EXCEPTION")
        self.assertEqual(artifacts["observed_http_status"], 403)
        self.assertFalse(artifacts["ready_to_onboard"])

    def test_apply_requires_explicit_token_and_fails_closed(self) -> None:
        code, _stdout, stderr = invoke_cli(
            ["--mode", "apply", "--api-base", self.api_base],
            env_overrides={"GITHUB_TOKEN": None, "GH_TOKEN": None},
        )
        self.assertEqual(code, 2)
        self.assertIn("fail closed", stderr)
        self.assertEqual(self.state.requests, [])

    def test_apply_is_idempotent_and_subsequent_audit_passes(self) -> None:
        fake_token = "ghp_" + "A" * 36
        # First apply creates protect-main on all 3 public repos.
        code, stdout, stderr = invoke_cli(
            ["--mode", "apply", "--api-base", self.api_base, "--json"],
            env_overrides={"GITHUB_TOKEN": fake_token},
        )
        self.assertEqual(code, 0, stderr)
        first = {item["repository"]: item for item in json.loads(stdout)["results"]}
        for repo in (
            "turboism/turboism-www",
            "turboism/turboism-docs",
            "turboism/turboism-plugin-directory",
        ):
            self.assertEqual(first[repo]["status"], "CREATED")
        self.assertEqual(first["turboism/cubism-host-artifacts"]["status"], "KNOWN_EXCEPTION")

        # Second apply is a pure no-op (no POST or PUT calls).
        self.state.requests.clear()
        code2, stdout2, stderr2 = invoke_cli(
            ["--mode", "apply", "--api-base", self.api_base, "--json"],
            env_overrides={"GITHUB_TOKEN": fake_token},
        )
        self.assertEqual(code2, 0, stderr2)
        second = {item["repository"]: item for item in json.loads(stdout2)["results"]}
        for repo in (
            "turboism/turboism-www",
            "turboism/turboism-docs",
            "turboism/turboism-plugin-directory",
        ):
            self.assertEqual(second[repo]["status"], "UNCHANGED")
        write_calls = [req for req in self.state.requests if req[0] in ("POST", "PUT")]
        self.assertEqual(write_calls, [])

        # Audit now passes with exit code 0 across all 4 downstream repos.
        code3, stdout3, stderr3 = invoke_cli(
            ["--mode", "audit", "--api-base", self.api_base],
            env_overrides={"GITHUB_TOKEN": fake_token},
        )
        self.assertEqual(code3, 0, stderr3)
        self.assertIn("[IN_SYNC] turboism/turboism-www", stdout3)
        self.assertIn("[IN_SYNC] turboism/turboism-docs", stdout3)
        self.assertIn("[IN_SYNC] turboism/turboism-plugin-directory", stdout3)
        self.assertIn("[KNOWN_EXCEPTION] turboism/cubism-host-artifacts", stdout3)

    def test_apply_updates_drifted_ruleset_via_put(self) -> None:
        fake_token = "ghp_" + "B" * 36
        # Create baseline first.
        code, _stdout, stderr = invoke_cli(
            ["--mode", "apply", "--api-base", self.api_base, "--repo", "turboism/turboism-www"],
            env_overrides={"GITHUB_TOKEN": fake_token},
        )
        self.assertEqual(code, 0, stderr)

        # Introduce drift: drop Browser verify check.
        rs = next(iter(self.state.rulesets["turboism/turboism-www"].values()))
        for rule in rs["rules"]:
            if rule["type"] == "required_status_checks":
                rule["parameters"]["required_status_checks"] = [
                    c
                    for c in rule["parameters"]["required_status_checks"]
                    if c["context"] != "Browser verify"
                ]

        # Audit detects drift.
        audit_code, audit_out, _ = invoke_cli(
            [
                "--mode",
                "audit",
                "--api-base",
                self.api_base,
                "--repo",
                "turboism/turboism-www",
                "--json",
            ],
            env_overrides={"GITHUB_TOKEN": fake_token},
        )
        self.assertEqual(audit_code, 1)
        self.assertEqual(json.loads(audit_out)["results"][0]["status"], "DRIFT")

        # Apply repairs drift via PUT.
        self.state.requests.clear()
        apply_code, apply_out, apply_err = invoke_cli(
            [
                "--mode",
                "apply",
                "--api-base",
                self.api_base,
                "--repo",
                "turboism/turboism-www",
                "--json",
            ],
            env_overrides={"GITHUB_TOKEN": fake_token},
        )
        self.assertEqual(apply_code, 0, apply_err)
        self.assertEqual(json.loads(apply_out)["results"][0]["status"], "UPDATED")
        put_calls = [req for req in self.state.requests if req[0] == "PUT"]
        self.assertEqual(len(put_calls), 1)

    def test_token_redaction_helper(self) -> None:
        secret = "ghp_" + "Z" * 36
        pat = "github_pat_" + "A1_" * 12
        self.assertNotIn(secret, sdr.redact(f"failed with {secret}"))
        self.assertNotIn(pat, sdr.redact(f"Authorization: Bearer {pat}"))

    def test_audit_pending_repos_writes_drift_and_exception_to_step_summary(self) -> None:
        with tempfile.TemporaryDirectory() as tmp_dir:
            summary_file = Path(tmp_dir) / "pending-summary.md"
            code, _stdout, _stderr = invoke_cli(
                [
                    "--mode",
                    "audit",
                    "--repo",
                    "turboism/turboism-plugin-directory",
                    "--repo",
                    "turboism/cubism-host-artifacts",
                    "--github-step-summary",
                    "--api-base",
                    self.api_base,
                ],
                env_overrides={
                    "GITHUB_TOKEN": None,
                    "GH_TOKEN": None,
                    "GITHUB_STEP_SUMMARY": str(summary_file),
                },
            )
            self.assertEqual(code, 1)
            summary_text = summary_file.read_text(encoding="utf-8")
            self.assertIn("turboism/turboism-plugin-directory", summary_text)
            self.assertIn(".github/workflows/publish-plugin-directory-v2.yml", summary_text)
            self.assertNotIn("migrate-combined-release.yml", summary_text)
            self.assertIn("Known Exception Repositories", summary_text)
            self.assertIn("turboism/cubism-host-artifacts", summary_text)
            self.assertIn("KNOWN_EXCEPTION", summary_text)
            self.assertIn("HTTP `403`", summary_text)
            self.assertIn("ready_to_onboard=false", summary_text)

            # Even when managed repos are in sync and exception repo upgrades to HTTP 200,
            # GITHUB_STEP_SUMMARY still reports the exception's upgrade readiness.
            fake_token = "ghp_" + "D" * 36
            apply_code, _out, apply_err = invoke_cli(
                [
                    "--mode",
                    "apply",
                    "--repo",
                    "turboism/turboism-plugin-directory",
                    "--api-base",
                    self.api_base,
                ],
                env_overrides={"GITHUB_TOKEN": fake_token},
            )
            self.assertEqual(apply_code, 0, apply_err)
            self.state.private_free_repos.discard("turboism/cubism-host-artifacts")
            self.state.rulesets["turboism/cubism-host-artifacts"] = {}

            upgraded_summary = Path(tmp_dir) / "upgraded-summary.md"
            code2, _stdout2, stderr2 = invoke_cli(
                [
                    "--mode",
                    "audit",
                    "--repo",
                    "turboism/turboism-plugin-directory",
                    "--repo",
                    "turboism/cubism-host-artifacts",
                    "--github-step-summary",
                    "--api-base",
                    self.api_base,
                ],
                env_overrides={
                    "GITHUB_TOKEN": None,
                    "GH_TOKEN": None,
                    "GITHUB_STEP_SUMMARY": str(upgraded_summary),
                },
            )
            self.assertEqual(code2, 0, stderr2)
            upgraded_text = upgraded_summary.read_text(encoding="utf-8")
            self.assertIn("turboism/cubism-host-artifacts", upgraded_text)
            self.assertIn("HTTP `200`", upgraded_text)
            self.assertIn("Plan upgrade detected", upgraded_text)

    def test_print_remediation_summary_downstream_offline(self) -> None:
        self.state.requests.clear()
        with tempfile.TemporaryDirectory() as tmp_dir:
            summary_file = Path(tmp_dir) / "downstream-pr-summary.md"
            code, stdout, stderr = invoke_cli(
                ["--print-remediation-summary", "--github-step-summary"],
                env_overrides={"GITHUB_STEP_SUMMARY": str(summary_file)},
            )
            self.assertEqual(code, 0, stderr)
            self.assertEqual(self.state.requests, [])
            summary_text = summary_file.read_text(encoding="utf-8")
            self.assertEqual(stdout.strip(), summary_text.strip())
            self.assertIn("tooling/rulesets/downstream-rulesets.json", summary_text)
            self.assertIn("docs/architecture/DOWNSTREAM_RULESETS.md", summary_text)
            self.assertNotIn("26441981", summary_text)
            self.assertNotIn("merge_queue", summary_text)


class MainRulesetGovernanceTest(unittest.TestCase):
    def setUp(self) -> None:
        self.state = MockGitHubState()
        self.server, self.api_base = start_mock_server(self.state)
        self.config = sdr.load_config(sdr.MAIN_RULESET_CONFIG_PATH)
        self.main_entry = self.config["managed_repositories"][0]
        desired = sdr.build_desired_ruleset_payload(self.config["baseline"], self.main_entry)
        stored = copy.deepcopy(desired)
        stored["id"] = 26441981
        stored["current_user_can_bypass"] = "never"
        self.state.rulesets["turboism/Turboism"] = {26441981: stored}
        self.state.check_runs["turboism/Turboism"] = {
            "main": [
                {
                    "id": 1001,
                    "name": "devCheck",
                    "status": "completed",
                    "conclusion": "success",
                    "app": {"id": 15368},
                },
                {
                    "id": 1002,
                    "name": "scan reachable history",
                    "status": "completed",
                    "conclusion": "success",
                    "app": {"id": 15368},
                },
            ]
        }

    def tearDown(self) -> None:
        self.server.shutdown()
        self.server.server_close()

    def test_main_ruleset_config_matches_merge_queue_requirements(self) -> None:
        baseline = self.config["baseline"]
        self.assertEqual(baseline["source_repository"], "turboism/Turboism")
        self.assertEqual(baseline["source_ruleset_id"], 26441981)
        self.assertEqual(baseline["ruleset_name"], "protect-main")
        self.assertEqual(baseline["enforcement"], "active")
        self.assertEqual(baseline["bypass_actors"], [])
        self.assertEqual(baseline["conditions"]["ref_name"]["include"], ["refs/heads/main"])

        rules_by_type = {rule["type"]: rule for rule in baseline["rules"]}
        self.assertEqual(
            set(rules_by_type),
            {
                "deletion",
                "non_fast_forward",
                "pull_request",
                "required_status_checks",
                "merge_queue",
            },
        )
        rsc_params = rules_by_type["required_status_checks"]["parameters"]
        self.assertEqual(
            rsc_params["required_status_checks"],
            [
                {"context": "devCheck", "integration_id": 15368},
                {"context": "scan reachable history", "integration_id": 15368},
            ],
        )
        mq_params = rules_by_type["merge_queue"]["parameters"]
        self.assertEqual(mq_params["grouping_strategy"], "HEADGREEN")
        self.assertEqual(mq_params["check_response_timeout_minutes"], 240)
        self.assertEqual(mq_params["min_entries_to_merge"], 1)
        self.assertEqual(mq_params["max_entries_to_build"], 4)
        self.assertEqual(mq_params["max_entries_to_merge"], 10)
        self.assertEqual(mq_params["min_entries_to_merge_wait_minutes"], 1)
        self.assertEqual(mq_params["merge_method"], "SQUASH")

    def test_validate_main_config_cli_offline(self) -> None:
        code, stdout, stderr = invoke_cli(["--main", "--validate-config", "--json"])
        self.assertEqual(code, 0, stderr)
        parsed = json.loads(stdout)
        self.assertEqual(parsed["status"], "VALID")
        self.assertEqual(parsed["managed_repositories"], ["turboism/Turboism"])
        self.assertEqual(parsed["exceptions"], [])

    def test_main_flag_rejects_explicit_config_combination(self) -> None:
        code, _stdout, stderr = invoke_cli(
            ["--main", "--config", str(sdr.DEFAULT_CONFIG_PATH), "--validate-config"]
        )
        self.assertEqual(code, 2)
        self.assertIn("--main cannot be combined", stderr)

    def test_audit_main_ruleset_in_sync_and_detects_merge_queue_drift(self) -> None:
        # In-sync read-only audit exits 0.
        code, stdout, stderr = invoke_cli(
            ["--main", "--mode", "audit", "--api-base", self.api_base, "--json"],
            env_overrides={"GITHUB_TOKEN": None, "GH_TOKEN": None},
        )
        self.assertEqual(code, 0, stderr)
        report = json.loads(stdout)["results"][0]
        self.assertEqual(report["repository"], "turboism/Turboism")
        self.assertEqual(report["status"], "IN_SYNC")
        self.assertEqual(report["ruleset_id"], 26441981)
        self.assertEqual(report["diffs"], [])

        # Removing merge_queue rule causes audit to fail with exit code 1.
        live = self.state.rulesets["turboism/Turboism"][26441981]
        live["rules"] = [r for r in live["rules"] if r["type"] != "merge_queue"]
        code_removed, out_removed, _ = invoke_cli(
            ["--main", "--mode", "audit", "--api-base", self.api_base, "--json"],
            env_overrides={"GITHUB_TOKEN": None, "GH_TOKEN": None},
        )
        self.assertEqual(code_removed, 1)
        removed_report = json.loads(out_removed)["results"][0]
        self.assertEqual(removed_report["status"], "DRIFT")
        self.assertIn("rules.merge_queue: missing", removed_report["diffs"])

        # Applying repairs drift via PUT /repos/turboism/Turboism/rulesets/26441981.
        fake_token = "ghp_" + "M" * 36
        self.state.requests.clear()
        apply_code, apply_out, apply_err = invoke_cli(
            ["--main", "--mode", "apply", "--api-base", self.api_base, "--json"],
            env_overrides={"GITHUB_TOKEN": fake_token},
        )
        self.assertEqual(apply_code, 0, apply_err)
        self.assertEqual(json.loads(apply_out)["results"][0]["status"], "UPDATED")
        self.assertIn(("PUT", "/repos/turboism/Turboism/rulesets/26441981"), self.state.requests)

        # Mutating merge_queue timeout and required checks triggers drift detection.
        live = self.state.rulesets["turboism/Turboism"][26441981]
        for rule in live["rules"]:
            if rule["type"] == "merge_queue":
                rule["parameters"]["check_response_timeout_minutes"] = 30
            elif rule["type"] == "required_status_checks":
                rule["parameters"]["required_status_checks"] = [
                    {"context": "devCheck", "integration_id": 15368}
                ]
        code_drift, out_drift, _ = invoke_cli(
            ["--main", "--mode", "audit", "--api-base", self.api_base, "--json"],
            env_overrides={"GITHUB_TOKEN": None, "GH_TOKEN": None},
        )
        self.assertEqual(code_drift, 1)
        diffs = json.loads(out_drift)["results"][0]["diffs"]
        self.assertTrue(any("rules.merge_queue.check_response_timeout_minutes" in d for d in diffs))
        self.assertTrue(
            any("rules.required_status_checks.required_status_checks" in d for d in diffs)
        )

    def test_validate_config_rejects_invalid_merge_queue_parameters(self) -> None:
        bad_strategy = copy.deepcopy(self.config)
        for rule in bad_strategy["baseline"]["rules"]:
            if rule["type"] == "merge_queue":
                rule["parameters"]["grouping_strategy"] = "INVALID"
        with self.assertRaisesRegex(sdr.RulesetSyncError, "grouping_strategy"):
            sdr.validate_config(bad_strategy)

        bad_timeout = copy.deepcopy(self.config)
        for rule in bad_timeout["baseline"]["rules"]:
            if rule["type"] == "merge_queue":
                rule["parameters"]["check_response_timeout_minutes"] = 0
        with self.assertRaisesRegex(sdr.RulesetSyncError, "check_response_timeout_minutes"):
            sdr.validate_config(bad_timeout)

        bad_batch = copy.deepcopy(self.config)
        for rule in bad_batch["baseline"]["rules"]:
            if rule["type"] == "merge_queue":
                rule["parameters"]["min_entries_to_merge"] = 5
                rule["parameters"]["max_entries_to_merge"] = 2
        with self.assertRaisesRegex(sdr.RulesetSyncError, "max_entries_to_merge"):
            sdr.validate_config(bad_batch)

    def _drop_live_merge_queue(self) -> None:
        live = self.state.rulesets["turboism/Turboism"][26441981]
        live["rules"] = [r for r in live["rules"] if r["type"] != "merge_queue"]

    def test_apply_main_preflight_passes_when_main_checks_green_and_prints_audit_hint(self) -> None:
        self._drop_live_merge_queue()
        # Include an older failed run superseded by a newer successful re-run.
        self.state.check_runs["turboism/Turboism"]["main"] = [
            {
                "id": 900,
                "name": "devCheck",
                "status": "completed",
                "conclusion": "failure",
                "app": {"id": 15368},
            },
            {
                "id": 1001,
                "name": "devCheck",
                "status": "completed",
                "conclusion": "success",
                "app": {"id": 15368},
            },
            {
                "id": 1002,
                "name": "scan reachable history",
                "status": "completed",
                "conclusion": "success",
                "app": {"id": 15368},
            },
        ]
        fake_token = "ghp_" + "G" * 36
        self.state.requests.clear()
        code, stdout, stderr = invoke_cli(
            ["--main", "--mode", "apply", "--api-base", self.api_base],
            env_overrides={"GITHUB_TOKEN": fake_token},
        )
        self.assertEqual(code, 0, stderr)
        self.assertIn("[UPDATED] turboism/Turboism (ruleset_id=26441981)", stdout)
        self.assertIn("scripts/sync_downstream_rulesets.py --main --mode audit", stdout)
        self.assertIn(("PUT", "/repos/turboism/Turboism/rulesets/26441981"), self.state.requests)

    def test_apply_main_preflight_blocks_when_required_check_failed(self) -> None:
        self._drop_live_merge_queue()
        self.state.check_runs["turboism/Turboism"]["main"] = [
            {
                "id": 2001,
                "name": "devCheck",
                "status": "completed",
                "conclusion": "failure",
                "app": {"id": 15368},
            },
            {
                "id": 2002,
                "name": "scan reachable history",
                "status": "completed",
                "conclusion": "success",
                "app": {"id": 15368},
            },
        ]
        fake_token = "ghp_" + "R" * 36
        self.state.requests.clear()
        code, _stdout, stderr = invoke_cli(
            ["--main", "--mode", "apply", "--api-base", self.api_base],
            env_overrides={"GITHUB_TOKEN": fake_token},
        )
        self.assertEqual(code, 2)
        self.assertIn("devCheck", stderr)
        self.assertIn("failure", stderr)
        self.assertIn("--skip-main-status-check", stderr)
        write_calls = [req for req in self.state.requests if req[0] in ("POST", "PUT")]
        self.assertEqual(write_calls, [])

    def test_apply_main_preflight_blocks_when_required_check_in_progress_or_missing(self) -> None:
        self._drop_live_merge_queue()
        self.state.check_runs["turboism/Turboism"]["main"] = [
            {
                "id": 3001,
                "name": "devCheck",
                "status": "in_progress",
                "conclusion": None,
                "app": {"id": 15368},
            }
        ]
        fake_token = "ghp_" + "P" * 36
        self.state.requests.clear()
        code, _stdout, stderr = invoke_cli(
            ["--main", "--mode", "apply", "--api-base", self.api_base],
            env_overrides={"GITHUB_TOKEN": fake_token},
        )
        self.assertEqual(code, 2)
        self.assertIn("devCheck", stderr)
        self.assertIn("in_progress", stderr)
        self.assertIn("scan reachable history", stderr)
        write_calls = [req for req in self.state.requests if req[0] in ("POST", "PUT")]
        self.assertEqual(write_calls, [])

    def test_apply_main_skip_main_status_check_override_allows_emergency_recovery(self) -> None:
        self._drop_live_merge_queue()
        self.state.check_runs["turboism/Turboism"]["main"] = [
            {
                "id": 4001,
                "name": "devCheck",
                "status": "completed",
                "conclusion": "failure",
                "app": {"id": 15368},
            }
        ]
        fake_token = "ghp_" + "E" * 36
        self.state.requests.clear()
        code, stdout, stderr = invoke_cli(
            [
                "--main",
                "--mode",
                "apply",
                "--skip-main-status-check",
                "--api-base",
                self.api_base,
                "--json",
            ],
            env_overrides={"GITHUB_TOKEN": fake_token},
        )
        self.assertEqual(code, 0, stderr)
        self.assertEqual(json.loads(stdout)["results"][0]["status"], "UPDATED")
        self.assertIn(("PUT", "/repos/turboism/Turboism/rulesets/26441981"), self.state.requests)

    def test_audit_drift_writes_github_step_summary_with_ordered_remediation_steps(self) -> None:
        self._drop_live_merge_queue()
        with tempfile.TemporaryDirectory() as tmp_dir:
            summary_file = Path(tmp_dir) / "step-summary.md"
            code, _stdout, _stderr = invoke_cli(
                [
                    "--main",
                    "--mode",
                    "audit",
                    "--github-step-summary",
                    "--api-base",
                    self.api_base,
                ],
                env_overrides={
                    "GITHUB_TOKEN": None,
                    "GH_TOKEN": None,
                    "GITHUB_STEP_SUMMARY": str(summary_file),
                },
            )
            self.assertEqual(code, 1)
            summary_text = summary_file.read_text(encoding="utf-8")
            self.assertIn("rules.merge_queue: missing", summary_text)
            step1 = summary_text.index(
                "1. Confirm `main` is green (`devCheck` and `scan reachable history`)"
            )
            step2 = summary_text.index(
                "2. Run `python3 scripts/sync_downstream_rulesets.py --main --mode audit`"
            )
            step3 = summary_text.index("3. Reconcile `protect-main` (ID `26441981`)")
            step4 = summary_text.index(
                "4. Re-run `python3 scripts/sync_downstream_rulesets.py --main --mode audit`"
            )
            self.assertTrue(step1 < step2 < step3 < step4)
            self.assertIn(
                'GITHUB_TOKEN="<admin-token>" python3 scripts/sync_downstream_rulesets.py --main --mode apply',
                summary_text,
            )

    def test_print_remediation_summary_offline_writes_github_step_summary_without_network(
        self,
    ) -> None:
        self.state.requests.clear()
        with tempfile.TemporaryDirectory() as tmp_dir:
            summary_file = Path(tmp_dir) / "pr-summary.md"
            code, stdout, stderr = invoke_cli(
                ["--main", "--print-remediation-summary", "--github-step-summary"],
                env_overrides={"GITHUB_STEP_SUMMARY": str(summary_file)},
            )
            self.assertEqual(code, 0, stderr)
            self.assertEqual(self.state.requests, [])
            summary_text = summary_file.read_text(encoding="utf-8")
            self.assertEqual(stdout.strip(), summary_text.strip())
            self.assertIn("tooling/rulesets/main-ruleset.json", summary_text)
            self.assertIn("1. Confirm `main` is green", summary_text)
            self.assertIn("workflow_dispatch", summary_text)

    def test_apply_main_preflight_paginates_check_runs_beyond_100(self) -> None:
        self._drop_live_merge_queue()
        filler_runs = [
            {
                "id": 5000 + idx,
                "name": f"auxiliary-check-{idx}",
                "status": "completed",
                "conclusion": "success",
                "app": {"id": 15368},
            }
            for idx in range(110)
        ]
        # Place both required checks on page 2 (>100) to verify pagination.
        self.state.check_runs["turboism/Turboism"]["main"] = [
            *filler_runs,
            {
                "id": 6001,
                "name": "devCheck",
                "status": "completed",
                "conclusion": "success",
                "app": {"id": 15368},
            },
            {
                "id": 6002,
                "name": "scan reachable history",
                "status": "completed",
                "conclusion": "success",
                "app": {"id": 15368},
            },
        ]
        fake_token = "ghp_" + "P" * 36
        self.state.requests.clear()
        code, stdout, stderr = invoke_cli(
            ["--main", "--mode", "apply", "--api-base", self.api_base, "--json"],
            env_overrides={"GITHUB_TOKEN": fake_token},
        )
        self.assertEqual(code, 0, stderr)
        self.assertEqual(json.loads(stdout)["results"][0]["status"], "UPDATED")
        check_run_requests = [
            path
            for method, path in self.state.requests
            if method == "GET" and "/check-runs" in path
        ]
        self.assertEqual(
            check_run_requests,
            [
                "/repos/turboism/Turboism/commits/main/check-runs?per_page=100&page=1",
                "/repos/turboism/Turboism/commits/main/check-runs?per_page=100&page=2",
            ],
        )
        self.assertIn(("PUT", "/repos/turboism/Turboism/rulesets/26441981"), self.state.requests)

    def test_render_remediation_summary_handles_empty_managed_repositories(self) -> None:
        empty_managed_config = copy.deepcopy(self.config)
        empty_managed_config["managed_repositories"] = []
        summary = sdr.render_remediation_summary(empty_managed_config, is_main=True)
        self.assertIn("No managed repositories", summary)
        self.assertIn("tooling/rulesets/main-ruleset.json", summary)

        completely_empty_summary = sdr.render_remediation_summary({}, is_main=False)
        self.assertIn("No managed repositories", completely_empty_summary)
        self.assertIn("tooling/rulesets/downstream-rulesets.json", completely_empty_summary)

    def test_missing_repo_root_marker_raises_value_error(self) -> None:
        import importlib.util

        source = ROOT / "scripts" / "sync_downstream_rulesets.py"
        with tempfile.TemporaryDirectory() as tmpdir:
            orphan = Path(tmpdir) / "sync_downstream_rulesets_orphan.py"
            orphan.write_text(source.read_text(encoding="utf-8"), encoding="utf-8")
            spec = importlib.util.spec_from_file_location("_orphan_sdr", orphan)
            assert spec is not None and spec.loader is not None
            module = importlib.util.module_from_spec(spec)
            with self.assertRaisesRegex(ValueError, "no Turboism repository root above"):
                spec.loader.exec_module(module)


if __name__ == "__main__":
    unittest.main(verbosity=2)
