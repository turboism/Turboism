from __future__ import annotations

from release_tooling_tests.common import (
    ROOT,
    Path,
    notes,
    os,
    re,
    subprocess,
    tempfile,
    unittest,
)


class ReleaseNotesTest(unittest.TestCase):
    def test_extracts_exact_section(self):
        text = "# Changelog\n\n## [Unreleased]\n\nNext\n\n## [0.42.0] - 2026-08-25\n\nBody\n\n## [0.41.0] - 2026-08-01\n\nOld\n"
        self.assertEqual(notes.extract(text, "0.42.0"), "Body\n")

    def test_rejects_missing_section(self):
        with self.assertRaises(ValueError):
            notes.extract("# Changelog\n", "0.42.0")


class ReleaseWorkflowTest(unittest.TestCase):
    def test_ci_selects_pr_tasks_and_runs_full_main_checks(self):
        workflow = (ROOT / ".github/workflows/ci.yml").read_text(encoding="utf-8")
        self.assertRegex(workflow, r"(?m)^  pull_request:\s*$")
        self.assertRegex(workflow, r'(?m)^  push:\n    branches: \["main"\]\s*$')
        self.assertEqual(
            workflow.count('./gradlew --no-daemon "${TASKS[@]}" --console=plain'),
            1,
        )
        self.assertEqual(
            workflow.count(
                "./gradlew --no-daemon :buildSrc:test :buildSrc:spotlessCheck devCheckRuntimeIntegration --console=plain"
            ),
            1,
        )
        self.assertEqual(
            workflow.count("./gradlew --no-daemon devCheckPluginsGates --console=plain"),
            1,
        )
        self.assertNotIn(
            "./gradlew --no-daemon :buildSrc:test :buildSrc:spotlessCheck devCheck checkCompletedCommit",
            workflow,
        )
        self.assertNotIn("checkIntegration", workflow)
        self.assertNotIn("integration-tests", workflow)
        self.assertRegex(workflow, r"(?m)^permissions:\n  contents: read\s*$")

    def test_plugin_directory_publisher_is_unpinned_and_least_privileged(self):
        # The Plugin Directory publishes on its own main. A commit pin forced a framework
        # re-pin for every unrelated directory change, so the pin is gone; the publisher
        # stays idempotent and fail-closed on its own side.
        candidate_workflows = [
            (ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8"),
            (ROOT / ".github/workflows/publish-selected-plugins.yml").read_text(encoding="utf-8"),
        ]
        publisher = (ROOT / ".github/workflows/release-github-only.yml").read_text(encoding="utf-8")
        self.assertFalse((ROOT / ".github/workflows/release-publisher.yml").exists())
        for workflow in candidate_workflows + [publisher]:
            self.assertNotIn("PLUGIN_DIRECTORY_REVISION", workflow)
            self.assertNotIn("pluginDirectoryRevision", workflow)
        # workflow_dispatch needs a branch ref, so the request runs on main.
        self.assertIn("--ref main", publisher)
        verifier_refs = re.findall(
            r"repository: \$\{\{ env\.PLUGIN_DIRECTORY_REPOSITORY \}\}\n\s+ref: ([^\n]+)",
            publisher,
        )
        self.assertEqual(verifier_refs, ["main"])
        top_permissions = re.search(r"(?m)^permissions:\n((?:  [^\n]+\n)+)", publisher)
        self.assertIsNotNone(top_permissions)
        self.assertEqual(
            set(top_permissions.group(1).splitlines()),
            {"  actions: read", "  contents: read"},
        )
        self.assertEqual(publisher.count("contents: write"), 1)

    def test_does_not_claim_unavailable_licensed_evidence(self):
        workflow = (ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8")
        self.assertNotIn("TURBOISM_LEGACY_EVIDENCE", workflow)
        self.assertIn("./gradlew --no-daemon checkRelease", workflow)

    def test_release_notes_are_extracted_from_changelog(self):
        workflow = (ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8")
        self.assertIn("scripts/release/extract-release-notes.py", workflow)
        self.assertIn('CHANGELOG.md "$RELEASE_VERSION"', workflow)
        self.assertIn("build/release-orchestrator/release-notes.md", workflow)
        publisher = (ROOT / ".github/workflows/release-github-only.yml").read_text(encoding="utf-8")
        self.assertNotIn("--generate-notes", workflow + publisher)

    def test_release_workflow_never_clobbers_immutable_assets(self):
        workflow = (ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8")
        publisher = (ROOT / ".github/workflows/release-github-only.yml").read_text(encoding="utf-8")
        self.assertNotIn("--clobber", workflow + publisher)
        self.assertIn("scripts/check_remote_hygiene.py --all", workflow)
        self.assertIn("turboism-release.py", workflow)

    def test_all_release_verifier_calls_supply_roster_and_windows_stage(self):
        workflow = (ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8")
        candidate = (ROOT / "scripts/release/turboism_release/candidate.py").read_text(
            encoding="utf-8"
        )
        for text in (workflow,):
            self.assertIn("scripts/release/verify-release.py", text)
            self.assertIn("--release-plugins", text)
            self.assertIn("--windows-stage", text)
        self.assertIn("packaging/release-plugins.txt", candidate)
        self.assertIn('dist.resolve().parent / "staging"', candidate)
        self.assertIn("build/windows-installer/staging", workflow)

    def test_candidate_artifact_includes_windows_stage(self):
        workflow = (ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8")
        self.assertRegex(
            workflow,
            r"(?s)Upload verified candidate payload.*?build/windows-installer/dist"
            r".*?build/windows-installer/staging",
        )

    def test_product_candidate_is_read_only_and_does_not_stage_market_plugins(self):
        workflow = (ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8")
        self.assertIn("workflow_dispatch:", workflow)
        self.assertNotRegex(workflow, r"(?m)^  push:")
        self.assertIn("expected_source_sha:", workflow)
        self.assertIn('test "$EXPECTED_SOURCE_SHA" = "$GITHUB_SHA"', workflow)
        self.assertRegex(workflow, r"(?m)^permissions:\n  contents: read$")
        self.assertNotRegex(workflow, r"\$\{\{[^}]*\bsecrets[.\[]")
        self.assertIn("uses: ./.github/workflows/host-table-jar-verification.yml", workflow)
        self.assertNotIn("git push", workflow)
        self.assertNotIn("gh release create", workflow)
        self.assertLess(
            workflow.index("Verify checksums and release metadata"),
            workflow.index("promote-github-release.py candidate-tag"),
        )
        self.assertIn("--verify-bundled build/windows-installer/staging/plugins", workflow)
        self.assertNotIn("--build-root", workflow)
        self.assertNotIn("--market-dir", workflow)
        self.assertNotIn("turboism-market-release-", workflow)

    def test_release_and_ci_use_fail_closed_reusable_host_table_verification(self):
        release_text = (ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8")
        ci_text = (ROOT / ".github/workflows/ci.yml").read_text(encoding="utf-8")
        reusable_text = (ROOT / ".github/workflows/host-table-jar-verification.yml").read_text(
            encoding="utf-8"
        )

        self.assertNotRegex(release_text, r"\$\{\{[^}]*\bsecrets[.\[]")

        def job_block(text: str, job_name: str) -> str:
            match = re.search(
                rf"(?ms)^  {re.escape(job_name)}:\n.*?(?=^  [a-zA-Z0-9_-]+:\n|\Z)",
                text,
            )
            self.assertIsNotNone(match, f"missing job {job_name}")
            return match.group(0)

        rel_gate = job_block(release_text, "host-table-jar-verification")
        self.assertIn("uses: ./.github/workflows/host-table-jar-verification.yml", rel_gate)
        self.assertIn("secrets: inherit", rel_gate)
        self.assertIn("source_sha: ${{ github.sha }}", rel_gate)
        self.assertIn("require_token: true", rel_gate)
        for gated in ("sign-framework-update", "verify-release-candidate", "publish-nightly"):
            block = job_block(release_text, gated)
            self.assertRegex(block, r"needs:\s*\[[^\]]*\bhost-table-jar-verification\b")
            self.assertIn("needs.host-table-jar-verification.result == 'success'", block)

        ci_gate = job_block(ci_text, "host-table-jar-verification")
        self.assertIn("uses: ./.github/workflows/host-table-jar-verification.yml", ci_gate)
        self.assertIn("secrets: inherit", ci_gate)
        self.assertIn("source_sha: ${{ github.sha }}", ci_gate)
        self.assertIn("require_token: false", ci_gate)
        self.assertIn("github.repository == 'turboism/Turboism'", ci_gate)
        self.assertIn("github.event_name == 'push'", ci_gate)
        self.assertNotIn("github.event_name == 'merge_group'", ci_gate)
        self.assertNotIn(
            "github.event.pull_request.head.repo.full_name == github.repository", ci_gate
        )

        self.assertRegex(reusable_text, r"(?m)^  workflow_call:\s*$")
        self.assertRegex(reusable_text, r"(?m)^  workflow_dispatch:\s*$")
        self.assertNotRegex(reusable_text, r"(?m)^  schedule:\s*$")
        self.assertRegex(reusable_text, r"(?m)^permissions:\n  contents: read$")
        self.assertIn("github.repository == 'turboism/Turboism'", reusable_text)
        self.assertIn("inputs.source_sha == github.sha", reusable_text)
        self.assertIn("github.event_name == 'workflow_dispatch'", reusable_text)
        self.assertIn("github.ref == 'refs/heads/main'", reusable_text)
        self.assertIn("default: true", reusable_text)
        self.assertIn("REQUIRE_TOKEN", reusable_text)
        self.assertIn("GITHUB_STEP_SUMMARY", reusable_text)
        self.assertIn("turboism/cubism-host-artifacts", reusable_text)
        self.assertIn("contents: read", reusable_text)
        self.assertIn(
            "gh workflow run host-table-jar-verification.yml --repo turboism/Turboism --ref main",
            reusable_text,
        )
        self.assertIn("exit 1", reusable_text)
        self.assertIn("verifyReviewedCubismArtifacts", reusable_text)
        self.assertIn("checkCubismVersionCoverage", reusable_text)
        self.assertIn("-PturboismRequireCubismJars=true", reusable_text)

        releasing_doc = (ROOT / "docs/RELEASING.md").read_text(encoding="utf-8")
        self.assertIn("CUBISM_HOST_ARTIFACTS_TOKEN", releasing_doc)
        self.assertIn("turboism/cubism-host-artifacts", releasing_doc)
        self.assertIn("contents: read", releasing_doc)
        self.assertIn(
            "gh workflow run host-table-jar-verification.yml --repo turboism/Turboism --ref main",
            releasing_doc,
        )

        # Execute the token-availability shell block directly to verify fail-closed exit,
        # error annotation, and structured $GITHUB_STEP_SUMMARY output.
        token_step_match = re.search(
            r"(?ms)- name: Check host artifact token availability\n.*?        run: \|\n(.*?)(?=\n      - name: )",
            reusable_text,
        )
        self.assertIsNotNone(token_step_match, "missing token availability run block")
        script_body = (
            "\n".join(
                line[10:] if line.startswith(" " * 10) else line
                for line in token_step_match.group(1).splitlines()
            )
            + "\n"
        )

        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            output_file = tmp_path / "github_output.txt"
            summary_file = tmp_path / "step_summary.md"
            output_file.write_text("", encoding="utf-8")
            summary_file.write_text("", encoding="utf-8")

            base_env = {
                "PATH": os.environ.get("PATH", ""),
                "GITHUB_OUTPUT": str(output_file),
                "GITHUB_STEP_SUMMARY": str(summary_file),
                "CUBISM_HOST_ARTIFACTS_TOKEN": "",
                "REQUIRE_TOKEN": "true",
            }
            fail_closed = subprocess.run(
                ["bash", "-c", script_body],
                env=base_env,
                capture_output=True,
                text=True,
            )
            self.assertEqual(fail_closed.returncode, 1)
            self.assertIn(
                "::error::CUBISM_HOST_ARTIFACTS_TOKEN is required for 21-JAR host table verification.",
                fail_closed.stdout,
            )
            summary_text = summary_file.read_text(encoding="utf-8")
            self.assertIn("CUBISM_HOST_ARTIFACTS_TOKEN", summary_text)
            self.assertIn("turboism/cubism-host-artifacts", summary_text)
            self.assertIn("contents: read", summary_text)
            self.assertIn(
                "gh workflow run host-table-jar-verification.yml --repo turboism/Turboism --ref main",
                summary_text,
            )

            summary_file.write_text("", encoding="utf-8")
            optional_skip = subprocess.run(
                ["bash", "-c", script_body],
                env={**base_env, "REQUIRE_TOKEN": "false"},
                capture_output=True,
                text=True,
            )
            self.assertEqual(optional_skip.returncode, 0)
            self.assertIn("available=false", output_file.read_text(encoding="utf-8"))
            self.assertIn("skipping 21-JAR host table verification", optional_skip.stdout)
            self.assertEqual(summary_file.read_text(encoding="utf-8"), "")

    def test_protected_publisher_correlates_and_verifies_provider(self):
        publisher = (ROOT / ".github/workflows/release-github-only.yml").read_text(encoding="utf-8")
        self.assertIn(
            "if: startsWith(steps.source.outputs.artifact_name, 'turboism-plugin-candidate-')\n"
            "        id: market",
            publisher,
        )
        self.assertIn("publish-plugin-directory-v2.yml", publisher)
        self.assertIn("expected exactly one live Plugin Directory run", publisher)
        self.assertIn('select(.status != "completed" or .conclusion == "success")', publisher)
        self.assertIn("-f source_run_id=", publisher)
        self.assertIn("-f source_sha=", publisher)
        self.assertIn("-f artifact_name=", publisher)
        self.assertIn("-f request_id=", publisher)
        self.assertNotIn("-f plan_id=", publisher)
        self.assertIn("gh run watch", publisher)
        self.assertIn("verify-plugin-publication.py", publisher)
        self.assertIn("--timeout 300", publisher)
        self.assertIn("--verifier-repo build/github-release-fallback/plugin-directory", publisher)
        self.assertIn("curl -L --fail --silent --show-error --compressed", publisher)
        self.assertIn("https://turboism.dev/plugins", publisher)
        self.assertNotIn("turboism/turboism-updates", publisher)
        self.assertNotIn("UPDATES_RELEASE_DISPATCH_TOKEN", publisher)
        self.assertLess(
            publisher.index("Verify public signed catalog and planned plugin bytes"),
            publisher.index("Verify payload then create or resume official tag and Release"),
        )

    def test_windows_zip_writer_uses_a_fixed_timestamp(self):
        script = (ROOT / "packaging/windows-installer/assemble-release.sh").read_text(
            encoding="utf-8"
        )
        self.assertRegex(script, r"TIMESTAMP\s*=\s*\(1980, 1, 1, 0, 0, 0\)")
        self.assertIn("zipfile.ZipInfo(name, TIMESTAMP)", script)
        self.assertIsNone(re.search(r"\bz\.write\(", script))


class RootReadmeTest(unittest.TestCase):
    # Root READMEs moved to docs/<lang>/README.md; the root README.md is a
    # redirect stub pointing at docs/en/README.md.
    README_FILES = {
        "README.md": "docs/en/README.md",
        "README.zh-CN.md": "docs/zh/README.md",
        "README.ja.md": "docs/ja/README.md",
        "README.ko.md": "docs/ko/README.md",
    }
    # The switcher links are sibling-relative, so all four pages share it.
    SWITCHER_LINKS = ["../en/README.md", "../zh/README.md", "../ja/README.md", "../ko/README.md"]
    CUBISM_VERSION_COLUMN = re.compile(r"^\| (5\.[^|\n]+) \|", re.MULTILINE)
    CUBISM_VERSION_ROWS = (
        "5.0.00 – 5.0.06",
        "5.1.00 – 5.1.03",
        "5.2.00 – 5.2.03",
        "5.3.00 – 5.3.04",
        "5.3.05",
    )
    EULA_PATHS = {
        "README.md": "docs/en/EULA.md",
        "README.zh-CN.md": "docs/zh/EULA.md",
        "README.ja.md": "docs/ja/EULA.md",
        "README.ko.md": "docs/ko/EULA.md",
    }

    CAPABILITY_PATHS = {
        "README.md": "compatibility/cubism/capabilities.md",
        "README.zh-CN.md": "compatibility/cubism/capabilities_zh.md",
        "README.ja.md": "compatibility/cubism/capabilities_ja.md",
        "README.ko.md": "compatibility/cubism/capabilities_ko.md",
    }

    PAGES = {
        "README.md": [
            "Disclaimer",
            "About",
            "Screenshots",
            "Current Features",
            "Platform Support",
            "Cubism Support",
            "Installation",
            "Development",
            "Documentation",
            "Community",
            "License",
        ],
        "README.zh-CN.md": [
            "免责声明",
            "项目简介",
            "截图",
            "当前功能",
            "平台支持",
            "Cubism 兼容支持",
            "安装",
            "开发",
            "文档",
            "社区",
            "开源协议",
        ],
        "README.ja.md": [
            "免責事項",
            "概要",
            "スクリーンショット",
            "現在の機能",
            "対応プラットフォーム",
            "Cubism 対応状況",
            "インストール",
            "開発",
            "ドキュメント",
            "コミュニティ",
            "ライセンス",
        ],
        "README.ko.md": [
            "면책 조항",
            "소개",
            "스크린샷",
            "현재 기능",
            "플랫폼 지원",
            "Cubism 지원 현황",
            "설치",
            "개발",
            "문서",
            "커뮤니티",
            "라이선스",
        ],
    }

    PAGE_LOCALES = {
        "README.md": "en",
        "README.zh-CN.md": "zh",
        "README.ja.md": "ja",
        "README.ko.md": "ko",
    }

    def read_page(self, filename: str) -> str:
        return (ROOT / self.README_FILES[filename]).read_text(encoding="utf-8")

    def test_default_english_and_four_way_navigation_at_top(self):
        for filename in self.PAGES:
            with self.subTest(page=filename):
                first_line = self.read_page(filename).splitlines()[0]
                self.assertEqual(re.findall(r"\]\(([^)]+)\)", first_line), self.SWITCHER_LINKS)
                labels = re.findall(r"\[([^\]]+)\]\(", first_line)
                self.assertEqual(labels, ["English", "简体中文", "日本語", "한국어"])
                self.assertIn(" / ", first_line)

    def test_requested_section_order_and_installation_formats(self):
        for filename, headings in self.PAGES.items():
            with self.subTest(page=filename):
                text = self.read_page(filename)
                self.assertEqual(re.findall(r"(?m)^## (.+)$", text), headings)
                self.assertEqual(re.findall(r"(?m)^### (EXE|ZIP)\b", text), ["EXE", "ZIP"])
                disclaimer_section = text.split("## " + headings[1], 1)[0]
                self.assertIn("(../../LICENSE)", disclaimer_section)
                self.assertIn("(EULA.md)", disclaimer_section)
                self.assertIn("Live2D Inc.", disclaimer_section)
                eula_path = self.EULA_PATHS[filename]
                self.assertTrue((ROOT / eula_path).is_file())
                license_section = text.split("## " + headings[-1], 1)[1]
                self.assertIn("Copyright © 2026 Turboism Contributors", license_section)
                self.assertIn("(../../LICENSE)", license_section)

    def test_shared_versions_artifacts_and_development_requirements(self):
        for filename in self.PAGES:
            with self.subTest(page=filename):
                text = self.read_page(filename)
                self.assertEqual(
                    tuple(self.CUBISM_VERSION_COLUMN.findall(text)), self.CUBISM_VERSION_ROWS
                )
                for token in (
                    "Windows x64",
                    "macOS",
                    "Linux",
                    "JDK 17",
                    ".sha256",
                    "turboism-<version>.zip",
                    "TurboismInstaller-<version>.exe",
                    "configure_turboism.ps1",
                    "launch-cubism-turboism.bat",
                    "gradlew.bat",
                    "compileOnly",
                    "com.live2d.*",
                ):
                    self.assertIn(token, text)

    def test_links_exist_and_match_across_languages(self):
        from collections import Counter
        from urllib.parse import urlsplit

        english_links = None
        for filename in self.PAGES:
            links = re.findall(r"\[[^\]]+\]\(([^)]+)\)", self.read_page(filename))
            # Localized docs live in sibling language folders and reference the
            # same underlying page per language; normalize the folder so every
            # language must reference the same doc families while keeping its
            # localized file, mirroring the per-language EULA normalization. The
            # capability-matrix tokens match before the folder is normalized,
            # because `capabilities_zh.md` no longer equals its declared
            # per-language path once the folder is stripped.
            locale = self.PAGE_LOCALES[filename]
            locale_docs_prefix = f"https://turboism.dev/docs/{locale}/"
            normalized_links = [
                "EULA"
                if link == "EULA.md"
                else "CAPABILITIES"
                if link == f"../../{self.CAPABILITY_PATHS[filename]}"
                else "https://turboism.dev/docs/<locale>/" + link[len(locale_docs_prefix) :]
                if link.startswith(locale_docs_prefix)
                else re.sub(r"_(?:zh|ja|ko)\.md$", ".md", link)
                for link in links
            ]
            if english_links is None:
                english_links = Counter(normalized_links)
            self.assertEqual(Counter(normalized_links), english_links, filename)
            for link in links:
                parsed = urlsplit(link)
                if not parsed.scheme and parsed.path:
                    self.assertTrue(
                        (ROOT / "docs/en" / parsed.path).exists(), f"{filename}: broken link {link}"
                    )
            self.assertIn("https://docs.turboism.dev", links)
            self.assertIn("https://github.com/turboism/Turboism/releases/latest", links)

    def test_root_readme_and_eula_links_resolve(self):
        from urllib.parse import urlsplit

        root_eula = (ROOT / "EULA.md").read_text(encoding="utf-8")
        self.assertIn("TURBOISM END USER RUNTIME STATEMENT AND DISCLAIMER", root_eula)
        self.assertIn("The Simplified Chinese text is authoritative", root_eula)

        for filename in ("README.md", "EULA.md"):
            content = (ROOT / filename).read_text(encoding="utf-8")
            links = re.findall(r"\[[^\]]+\]\(([^)]+)\)", content)
            for link in links:
                parsed = urlsplit(link)
                if not parsed.scheme and parsed.path:
                    target = ROOT / parsed.path
                    self.assertTrue(target.exists(), f"root {filename}: broken link {link}")

        for lang in ("en", "zh", "ja", "ko"):
            eula_path = ROOT / f"docs/{lang}/EULA.md"
            self.assertTrue(eula_path.is_file(), f"missing localized EULA: {eula_path}")
            content = eula_path.read_text(encoding="utf-8")
            links = re.findall(r"\[[^\]]+\]\(([^)]+)\)", content)
            for link in links:
                parsed = urlsplit(link)
                if not parsed.scheme and parsed.path:
                    target = (eula_path.parent / parsed.path).resolve()
                    self.assertTrue(target.exists(), f"docs/{lang}/EULA.md: broken link {link}")
