from __future__ import annotations

from host_validation_scheduler_tests.common import (
    PREVIEW,
    REVIEWED_VERSIONS,
    REVIEWED_VERSIONS_DOTTED,
    ROOT,
    Path,
    class_pins,
    contextlib,
    io,
    json,
    mock,
    re,
    scheduler,
    subprocess,
    tempfile,
    unittest,
    version_derivation,
)


class HostValidationSchedulerTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.manifest_path = PREVIEW / "host-validation-tasks.json"
        cls.manifest = scheduler.load_manifest(cls.manifest_path)

    def request(self, spec: str) -> scheduler.Request:
        return scheduler.parse_request(spec, "test-run", self.manifest)

    def test_manifest_covers_supported_wrappers_and_resource_boundaries(self) -> None:
        expected = {
            "acp",
            "animation-timeline",
            "atlas",
            "atlas-folders",
            "atlas-nesting",
            "atlas-image",
            "atlas-polygon",
            "automesh",
            "backup",
            "backup-interactive",
            "backup-webdav",
            "bounding-box-overlay",
            "boundingbox-warp-mirror",
            "clipmask-viewer",
            "core-acquisition",
            "core-owned-moc",
            "cubism5-art-path",
            "cubism5-deform-path",
            "cubism5-moc-metadata-export",
            "cubism5-modeling-extensions",
            "deformer-rename",
            "dialog-automation",
            "edit",
            "edit-protocol",
            "external-psd-edit",
            "external-psd-fixture-preparation",
            "float-array",
            "fps",
            "host-locale",
            "image-archive",
            "incremental-update",
            "mcp",
            "mesh-edit",
            "mirror-relation",
            "model-import-3d",
            "model-import-3d-user-entry",
            "model-update-skip",
            "modeling-guide",
            "official-core",
            "official-viewer",
            "palette-flyout",
            "palette-label-style",
            "parameter",
            "parameter-batch-transfer",
            "parameter-lock",
            "parameter-sync",
            "paste-in-place",
            "physics-editor-group-batch",
            "physics-gif-recorder",
            "physics-runtime-parameter-monitor",
            "physics-step-response-diagnostics",
            "plugin-management-chooser",
            "project-inspector",
            "project-work-time",
            "protected-export",
            "psd-clip-mask",
            "psd-export-observation",
            "recent-preview",
            "recent-project-board",
            "resource",
            "rotation-chain-ik-fk",
            "scene-palette-enhancer",
            "selection-brush",
            "selection-lag",
            "semantic-history",
            "semantic-history-native-ui",
            "semantic-history-primary",
            "separate-save-path",
            "session-standard",
            "settings-page",
            "startup-suppression",
            "status-bar",
            "texture-atlas-stats",
            "texture-relations",
            "texture-upload",
            "theme",
            "update-check",
            "warp-deformer-alt-symmetry",
            "warp-position",
            "warp-row-column-deform",
            "workspace",
            "animation-curve-tools",
            "artmesh-mirror",
            "canvas-breadcrumb-bar",
            "command-palette",
            "cubism-tab-filter",
            "demo",
            "frame-animation-import",
            "geometric-mesh-layout",
            "main-view-ime-lock",
            "model-template-workbench",
            "shape-paste-workbench",
            "skinning-weight-tools",
            "viewport-solo-bar",
            "viewport-temp-snapshot-bar",
            "virtual-bone-deformer",
        }
        self.assertEqual(expected, set(self.manifest.tasks))
        for name, task in self.manifest.tasks.items():
            with self.subTest(task=name):
                self.assertEqual(version_derivation.derive_task_versions(name), task.versions)
        self.assertEqual(1, self.manifest.resources["host-slot"].capacity)
        self.assertEqual(
            {"host-slot": 1, "display-input": 1, "performance-host": 1},
            self.manifest.tasks["fps"].resources,
        )
        self.assertEqual(
            {"host-slot": 1, "display-input": 1, "interactive-desktop": 1},
            self.manifest.tasks["backup-interactive"].resources,
        )
        self.assertFalse(self.manifest.tasks["dialog-automation"].runnable)
        self.assertFalse(self.manifest.tasks["backup-interactive"].runnable)
        self.assertFalse(self.manifest.tasks["atlas-image"].runnable)
        self.assertFalse(self.manifest.tasks["semantic-history-native-ui"].runnable)

    def test_mcp_reserves_exact_host_and_display_for_native_close(self) -> None:
        task = self.manifest.tasks["mcp"]
        self.assertEqual(REVIEWED_VERSIONS, task.versions)
        self.assertEqual({"host-slot": 1, "display-input": 1}, task.resources)
        with mock.patch(
            "subprocess.run", side_effect=AssertionError("Plan must not start the host")
        ):
            for version in task.versions:
                command = scheduler.render_command(self.request("mcp:" + version), self.manifest)
                self.assertTrue(command[1].endswith("run-mcp-host-validation.sh"))
                self.assertEqual([version, "test-run"], command[2:])
        with self.assertRaises(scheduler.SchedulerError):
            self.request("mcp:5400")

    def test_owned_moc_is_separate_from_mcp_and_requires_observed_core_tuple(self) -> None:
        task = self.manifest.tasks["core-owned-moc"]
        self.assertEqual(REVIEWED_VERSIONS, task.versions)
        self.assertEqual({"host-slot": 1, "display-input": 1}, task.resources)
        with mock.patch(
            "subprocess.run", side_effect=AssertionError("Plan must not start the host")
        ):
            for version in task.versions:
                command = scheduler.render_command(
                    self.request("core-owned-moc:" + version), self.manifest
                )
                self.assertTrue(command[1].endswith("run-core-owned-moc-host-validation.sh"))
                self.assertEqual([version, "test-run"], command[2:])
        with self.assertRaises(scheduler.SchedulerError):
            self.request("core-owned-moc:5400")
        wrapper = (PREVIEW / "run-core-owned-moc-host-validation.sh").read_text()
        self.assertIn("state/core-owned-moc-result.properties", wrapper)
        self.assertIn("--require-fixture-unchanged", wrapper)
        self.assertNotIn("--client-script", wrapper)
        self.assertIn("-Dturboism.optimization.mesaGlThread=false", wrapper)
        self.assertIn("--linux-env 'mesa_glthread=false'", wrapper)

    def test_texture_relation_and_psd_observation_have_reviewed_exact_version_boundaries(
        self,
    ) -> None:
        self.assertEqual(
            version_derivation.derive_task_versions("texture-relations"),
            self.manifest.tasks["texture-relations"].versions,
        )
        self.assertEqual(
            version_derivation.derive_task_versions("psd-export-observation"),
            self.manifest.tasks["psd-export-observation"].versions,
        )
        for name in ("texture-relations", "psd-export-observation"):
            self.assertEqual(
                {"host-slot": 1, "display-input": 1}, self.manifest.tasks[name].resources
            )
            for version in self.manifest.tasks[name].versions:
                command = scheduler.render_command(
                    self.request(name + ":" + version + "@assisted"), self.manifest
                )
                self.assertEqual([version, "test-run"], command[2:4])
                self.assertIn("-Dturboism.validation.textures.startFree=true", command)
            with self.assertRaises(scheduler.SchedulerError):
                self.request(name + ":5400")

    def test_assisted_core_preflight_is_explicit_and_reserves_display(self) -> None:
        task = self.manifest.tasks["core-acquisition"]
        self.assertEqual(REVIEWED_VERSIONS, task.versions)
        self.assertEqual({"host-slot": 1, "display-input": 1}, task.resources)
        standard = scheduler.render_command(self.request("core-acquisition:5302"), self.manifest)
        self.assertEqual(["5302", "test-run"], standard[2:])
        assisted = scheduler.render_command(
            self.request("core-acquisition:5302@assisted"), self.manifest
        )
        self.assertEqual(
            [
                "5302",
                "test-run",
                "--jvm-option",
                "-Dturboism.coreAcquisition.startFree=true",
                "--jvm-option",
                "-Dturboism.optimization.mesaGlThread=false",
                "--linux-env",
                "mesa_glthread=false",
            ],
            assisted[2:],
        )

    def test_save_only_export_never_silently_replaces_readable_profile(self) -> None:
        standard = scheduler.render_command(
            self.request("psd-export-observation:5304"), self.manifest
        )
        self.assertNotIn("-Dturboism.validation.textures.exportSaveOnly=true", standard)
        saved = scheduler.render_command(
            self.request("psd-export-observation:5304@saved-only-assisted"), self.manifest
        )
        self.assertIn("-Dturboism.validation.textures.exportSaveOnly=true", saved)
        self.assertIn("-Dturboism.validation.textures.startFree=true", saved)

    # A wrapper that intentionally lets variant args override a pinned runner
    # option names the overridable names in a comment of this shape; without it
    # a name declared by both sides reaches the runner twice and fails argument
    # validation (the session-standard prepare failure on every -assisted run).
    CONDITIONAL_RUNNER_ARGS = re.compile(r"^\s*#\s*conditional-runner-args:\s*(\S.*?)\s*$")
    PIN_PATTERNS = (
        ("--linux-env", re.compile(r"--linux-env\s+['\"]?([A-Za-z_][A-Za-z0-9_]*)=")),
        ("--windows-env", re.compile(r"--windows-env\s+['\"]?([A-Za-z_][A-Za-z0-9_]*)=")),
        ("-D property", re.compile(r"--jvm-option\s+['\"]?-D([^\s='\"{}]+)=")),
    )

    def _wrapper_pins_and_conditionals(self, task: scheduler.Task) -> tuple[set, set]:
        """(kind, name) literals the wrapper hands the runner, and the names it
        marks variant-overridable via `# conditional-runner-args: ...`."""
        source = (self.manifest.root / task.command).read_text(encoding="utf-8")
        conditional: set[str] = set()
        code_lines: list[str] = []
        for line in source.splitlines():
            marker = self.CONDITIONAL_RUNNER_ARGS.match(line)
            if marker:
                conditional.update(marker.group(1).split())
                continue
            if line.lstrip().startswith("#"):
                continue
            code_lines.append(line)
        pinned: set[tuple[str, str]] = set()
        code = "\n".join(code_lines)
        for kind, pattern in self.PIN_PATTERNS:
            for match in pattern.finditer(code):
                pinned.add((kind, match.group(1)))
        return pinned, {name[2:] if name.startswith("-D") else name for name in conditional}

    @staticmethod
    def _declared_options(argv: list[str]) -> list[tuple[str, str]]:
        """(kind, name) entries declared by an expanded argument template."""
        declared: list[tuple[str, str]] = []
        previous = None
        for token in argv:
            if previous in ("--linux-env", "--windows-env"):
                match = re.match(r"([A-Za-z_][A-Za-z0-9_]*)=", token)
                if match:
                    declared.append((previous, match.group(1)))
            elif previous == "--jvm-option":
                match = re.match(r"-D([^\s='\"{}]+)=", token)
                if match:
                    declared.append(("-D property", match.group(1)))
            previous = token
        return declared

    def test_no_runner_option_name_repeats_in_expanded_argv(self) -> None:
        """Statically expand the final runner argv — the wrapper's pinned
        literals plus the selected variant's args — for every task x variant
        and assert no --linux-env/--windows-env name or -D property repeats.
        The runner fails repeated environment names at argument validation and
        a repeated -D property shadows silently; both belong in this gate."""
        problems: list[str] = []
        for task in self.manifest.tasks.values():
            pinned, conditional = self._wrapper_pins_and_conditionals(task)
            templates = (
                [(None, task.arguments)]
                if task.arguments is not None
                else sorted(task.variants.items())
            )
            for variant, template in templates:
                spec = task.name + ("@" + variant if variant else "")
                argv = [arg.format(version="5304", runLabel="check") for arg in template]
                seen: set[tuple[str, str]] = set()
                for kind, option in self._declared_options(argv):
                    if (kind, option) in seen:
                        problems.append(f"{spec}: repeats {kind} name {option} within its own args")
                    elif (kind, option) in pinned and option not in conditional:
                        problems.append(
                            f"{spec}: declares {kind} {option} which {Path(task.command).name} "
                            "also pins unconditionally; the runner rejects the repeated name "
                            "(mark it `# conditional-runner-args:` or drop one declaration)"
                        )
                    seen.add((kind, option))
        self.assertEqual([], problems)

    def test_update_check_runner_waits_for_agent_readiness_before_the_deferred_gl_gate(
        self,
    ) -> None:
        """update-check passes mesaGlThread=true in its current/new/demo variants, so the
        runner refuses the workload when the deferred GL error check marker is missing.
        Without a --ready-marker the readiness wait is skipped entirely and the gate
        fires seconds after launch, before the agent can log deferred=ACTIVE — the
        deterministic failure the wl-r1/r2 runs hit. Assert the runner declares a
        readiness marker (the variant args themselves carry no marker)."""
        task = self.manifest.tasks["update-check"]
        script = (self.manifest.root / task.command).read_text(encoding="utf-8")
        self.assertIn(
            "--ready-marker",
            script,
            "update-check runner must wait on a readiness marker before the "
            "deferred GL gate; mesa-on variants cannot pass otherwise",
        )

    def test_runner_seam_versions_match_reviewed_lifecycle_coverage(self) -> None:
        """The runner resolves mesaGlThread on for versions it marks
        uniform_seam_reviewed; the runtime admits the deferred GL error check
        on exactly the generations the uniform-location lifecycle pin table
        covers (DeferredGlErrorCheckTarget binds admission to that predicate).
        Replay the runner's own version dispatch so a drift between the two
        tables fails before a host slot is burned."""
        runner_source = (PREVIEW / "run-cubism-host-validation.sh").read_text(encoding="utf-8")
        seam = runner_source.index("uniform_seam_reviewed")
        case_start = runner_source.rindex('case "$version" in', 0, seam)
        depth = 0
        case_end = None
        offset = case_start
        for line in runner_source[case_start:].splitlines(keepends=True):
            depth += len(re.findall(r"\bcase\b", line)) - len(re.findall(r"\besac\b", line))
            offset += len(line)
            if depth == 0:
                case_end = offset
                break
        self.assertIsNotNone(case_end, "version dispatch case block has no closing esac")
        dispatch = runner_source[case_start:case_end]

        seam_reviewed = set()
        for version in REVIEWED_VERSIONS:
            result = subprocess.run(
                [
                    "bash",
                    "-c",
                    'version="$1"; fail() { exit 42; }\n'
                    + dispatch
                    + '\nprintf "SEAM=%s\\n" "${uniform_seam_reviewed:-unset}"',
                    "_",
                    version,
                ],
                text=True,
                capture_output=True,
            )
            self.assertEqual(0, result.returncode, f"version {version}: {result.stderr.strip()}")
            if "SEAM=1" in result.stdout:
                seam_reviewed.add(version)

        pins_path = (
            ROOT / "runtime/src/main/resources/dev/turboism/adapter/cubism"
            "/target-classes/uniform-location-lifecycle.json"
        )
        pin_versions = {
            version.replace(".", "")
            for version in class_pins.expand(
                json.loads(pins_path.read_text(encoding="utf-8")), REVIEWED_VERSIONS_DOTTED
            )
        }
        self.assertEqual(
            pin_versions,
            seam_reviewed,
            "runner uniform_seam_reviewed drifted from the reviewed lifecycle pin table",
        )
        target_source = (
            ROOT / "runtime/src/main/java/dev/turboism/adapter/cubism/optimization"
            "/deferred/DeferredGlErrorCheckTarget.java"
        ).read_text(encoding="utf-8")
        self.assertIn(
            "supportedEditorVersion",
            target_source,
            "deferred-GL admission must stay bound to the seam coverage predicate",
        )

    def test_non_mcp_startup_assistance_is_explicit_and_snapshotted(self) -> None:
        for name in ("parameter-batch-transfer", "animation-timeline", "workspace"):
            standard = scheduler.render_command(self.request(name + ":5304"), self.manifest)
            self.assertNotIn(
                "build/native-startup-assistance-agent.jar:native-startup-assistance-agent.jar",
                standard,
            )
            assisted = scheduler.render_command(
                self.request(name + ":5304@assisted"), self.manifest
            )
            self.assertIn("--aux-agent", assisted)
            self.assertIn(
                "build/native-startup-assistance-agent.jar:native-startup-assistance-agent.jar",
                assisted,
            )
            self.assertIn("-Dturboism.validation.startupAssistance=true", assisted)
        self.assertEqual(
            version_derivation.derive_task_versions("animation-timeline"),
            self.manifest.tasks["animation-timeline"].versions,
        )
        for excluded in set(REVIEWED_VERSIONS) - set(
            self.manifest.tasks["animation-timeline"].versions
        ):
            with self.subTest(excluded=excluded), self.assertRaises(scheduler.SchedulerError):
                self.request("animation-timeline:" + excluded)

    def test_atlas_has_fixed_preliminary_cases_and_exact_version(self) -> None:
        task = self.manifest.tasks["atlas"]
        self.assertEqual(
            {"host-slot": 1, "display-input": 1, "performance-host": 1}, task.resources
        )
        base_variants = (
            {
                f"geometry-{count}-{implementation}"
                for count in (100, 500, 1000, 2500)
                for implementation in ("native", "new")
            }
            | {
                f"ui-{dataset}-{count}-{implementation}"
                for dataset in ("circle", "geometry")
                for count in (100, 500, 1000, 2500)
                for implementation in ("native", "new")
            }
            | {
                f"ui-{dataset}-{count}-polygon"
                for dataset in ("circle", "geometry")
                for count in (100, 500, 1000)
            }
            | {
                f"ui-{dataset}-{count}-new-parallel"
                for dataset in ("circle", "geometry")
                for count in (100, 500)
            }
        )
        # Atlas measures layout timing: assisted-gl keeps mesaGlThread on so
        # default startup-assistance routing cannot change the measurement.
        self.assertEqual(
            (base_variants | {"ui-heavy-0-polygon"})
            | {f"{variant}-assisted-gl" for variant in base_variants | {"ui-heavy-0-polygon"}},
            set(task.variants),
        )
        self.assertEqual("geometry-100-new", self.request("atlas:5303").variant)
        for spec in (
            "atlas:9999",
            "atlas:5303@geometry-2500-both",
            "atlas:5303@geometry-2499-new",
            "atlas:5303@geometry-100-both",
            "atlas:5303@ui-geometry-2499-native",
            "atlas:5303@ui-circle-101-new",
            "atlas:5303@ui-circle-1000-new-parallel",
            "atlas:5303@ui-geometry-500-native-parallel",
            "atlas:5303@ui-circle-2500-polygon",
            "atlas:5303@geometry-100-polygon",
        ):
            with self.subTest(spec=spec), self.assertRaises(scheduler.SchedulerError):
                self.request(spec)
        for spec in ("atlas:5203@ui-circle-100-polygon", "atlas:5302@ui-geometry-1000-polygon"):
            with self.subTest(spec=spec):
                self.assertEqual(spec.split("@", 1)[1], self.request(spec).variant)
        with mock.patch(
            "subprocess.run", side_effect=AssertionError("Plan must not execute wrappers")
        ):
            command = scheduler.render_command(self.request("atlas:5303"), self.manifest)
            self.assertTrue(command[1].endswith("run-atlas-host-validation.sh"))
            self.assertEqual(["5303", "test-run", "geometry-100-new"], command[2:])

    def test_local_env_loads_data_without_overriding_exported_values(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            env_file = Path(directory) / ".env"
            env_file.write_text(
                "# local-only\n"
                "TURBOISM_HOST_VALIDATION_SSH_HOST=env@example.invalid\n"
                "TURBOISM_HOST_VALIDATION_FIXTURE_5302='/remote/fixture with spaces.cmo3'\n",
                encoding="utf-8",
            )
            host_key = "TURBOISM_HOST_VALIDATION_SSH_HOST"
            fixture_key = "TURBOISM_HOST_VALIDATION_FIXTURE_5302"
            values = scheduler.parse_local_env(env_file)
            environment = {host_key: "exported@example.invalid"}
            for name, value in values.items():
                environment.setdefault(name, value)
            self.assertEqual("exported@example.invalid", environment[host_key])
            self.assertEqual("/remote/fixture with spaces.cmo3", environment[fixture_key])

    def test_parser_selects_default_and_explicit_variants(self) -> None:
        default = self.request("parameter:5302")
        explicit = self.request("host-locale:5203@ja")
        self.assertEqual("matrix", default.variant)
        self.assertEqual("ja", explicit.variant)
        with self.assertRaisesRegex(scheduler.SchedulerError, "does not support version"):
            scheduler.parse_request("workspace:9999", "test-run", self.manifest)
        with self.assertRaisesRegex(scheduler.SchedulerError, "does not define variants"):
            scheduler.parse_request("core-owned-moc:5302@matrix", "test-run", self.manifest)

    def test_rendered_command_reuses_wrapper_and_common_placement_options(self) -> None:
        request = self.request("psd-clip-mask:5203@read")
        command = scheduler.render_command(request, self.manifest)
        # Windows must name the MSYS shell explicitly; POSIX keeps the bare name.
        self.assertTrue(command[0].lower().replace(".exe", "").endswith("bash"), command[0])
        self.assertTrue(command[1].endswith("run-psd-clip-mask-host-validation.sh"))
        self.assertEqual(["5203", "read", "test-run"], command[2:5])
        self.assertNotIn("--ssh-host", command)
        self.assertNotIn("--ssh-key", command)

    def test_cli_list_and_plan_do_not_require_host_access(self) -> None:
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            self.assertEqual(0, scheduler.main(["list"]))
        self.assertIn("workspace\t" + ",".join(REVIEWED_VERSIONS) + "\t", output.getvalue())

        output = io.StringIO()
        with (
            contextlib.redirect_stdout(output),
            mock.patch.object(
                scheduler.queue, "Store", side_effect=AssertionError("plan touched queue")
            ),
            mock.patch.object(
                scheduler.subprocess, "run", side_effect=AssertionError("plan executed a process")
            ),
        ):
            self.assertEqual(
                0,
                scheduler.main(
                    [
                        "plan",
                        "workspace:5302",
                        "fps:5203",
                        "--run-label",
                        "offline",
                    ]
                ),
            )
        rendered = output.getvalue()
        self.assertIn("local-only FIFO", rendered)
        self.assertIn("1. workspace:5302", rendered)
        self.assertIn("2. fps:5203", rendered)
        self.assertIn("workspace:5302", rendered)
        self.assertIn("fps:5203", rendered)

        errors = io.StringIO()
        with contextlib.redirect_stderr(errors):
            self.assertEqual(2, scheduler.main(["run", "dialog-automation:5302"]))
        self.assertIn("cannot run blocked tasks", errors.getvalue())

    def test_plan_reports_default_startup_assistance_routing(self) -> None:
        output = io.StringIO()
        with (
            contextlib.redirect_stdout(output),
            mock.patch.object(
                scheduler.queue, "Store", side_effect=AssertionError("plan touched queue")
            ),
            mock.patch.object(
                scheduler.subprocess, "run", side_effect=AssertionError("plan executed a process")
            ),
        ):
            self.assertEqual(
                0,
                scheduler.main(
                    [
                        "plan",
                        "workspace:5302",
                        "--run-label",
                        "offline",
                    ]
                ),
            )
        rendered = output.getvalue()
        self.assertIn("workspace:5302@assisted", rendered)
        self.assertIn("startup-assistance-default", rendered)

        output = io.StringIO()
        with (
            contextlib.redirect_stdout(output),
            mock.patch.object(
                scheduler.queue, "Store", side_effect=AssertionError("plan touched queue")
            ),
            mock.patch.object(
                scheduler.subprocess, "run", side_effect=AssertionError("plan executed a process")
            ),
        ):
            self.assertEqual(
                0,
                scheduler.main(
                    [
                        "plan",
                        "workspace:5302",
                        "--run-label",
                        "offline",
                        "--no-startup-assistance",
                    ]
                ),
            )
        rendered = output.getvalue()
        self.assertIn("workspace:5302@standard", rendered)
        self.assertNotIn("startup-assistance-default", rendered)

    def test_manifest_rejects_unknown_resources_and_unsafe_commands(self) -> None:
        source = json.loads(self.manifest_path.read_text(encoding="utf-8"))
        with tempfile.TemporaryDirectory(dir=PREVIEW) as directory:
            invalid = Path(directory) / "manifest.json"
            source["tasks"]["workspace"]["resources"]["missing"] = 1
            invalid.write_text(json.dumps(source), encoding="utf-8")
            with self.assertRaisesRegex(scheduler.SchedulerError, "unknown resource"):
                scheduler.load_manifest(invalid)

    def test_local_admission_is_atomic_and_owner_scoped(self) -> None:
        # Preserve the old lease test's exclusivity/owner guarantees, without SSH stubs.
        with tempfile.TemporaryDirectory() as directory:
            store = scheduler.queue.Store(Path(directory) / "queue")
            path = store.root / "admission.lock"
            owner = scheduler.queue.FileLock(path).acquire()
            other = scheduler.queue.FileLock(path)
            with self.assertRaises(scheduler.queue.QueueError):
                other.acquire()
            other.close()  # A non-owner cannot release the owner's lock.
            with self.assertRaises(scheduler.queue.QueueError):
                scheduler.queue.FileLock(path).acquire()
            owner.close()
            with scheduler.queue.FileLock(path):
                pass
            store.submit("prepared", "digest", "one")
            job = store.claim()
            store.quarantine(job["job_id"], "cleanup unknown")
            with contextlib.redirect_stderr(io.StringIO()):
                self.assertEqual(
                    2, scheduler.main(["release-stale", "--older-than", "3600", "--force"])
                )
            self.assertIsNone(store.claim())

    def test_attempt_ids_include_entropy(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            store = scheduler.queue.Store(Path(directory) / "queue")
            first = store.submit("prepared", "digest", "first")
            second = store.submit("prepared", "digest", "second")
            self.assertNotEqual(first["job_id"], second["job_id"])
            self.assertRegex(first["job_id"], scheduler.SAFE_NAME)
            self.assertRegex(second["job_id"], scheduler.SAFE_NAME)

    def test_legacy_remote_configuration_cannot_trigger_connections(self) -> None:
        with mock.patch.object(
            scheduler.subprocess, "run", side_effect=AssertionError("network execution")
        ):
            for arguments in (
                ["plan", "workspace:5302", "--ssh-host", "remote"],
                ["status", "--ssh-key=/secret"],
                ["run", "workspace:5302", "--keep-going"],
            ):
                with contextlib.redirect_stderr(io.StringIO()):
                    self.assertEqual(2, scheduler.main(arguments))

    def test_recovery_confirmation_requires_reason(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            store = scheduler.queue.Store(Path(directory) / "queue")
            with (
                mock.patch.object(scheduler.queue, "Store", return_value=store),
                mock.patch.object(
                    scheduler.queue,
                    "recover",
                    side_effect=AssertionError("invalid recovery invoked"),
                ),
                contextlib.redirect_stderr(io.StringIO()),
            ):
                for arguments in (
                    ["recover", "--confirm", "job"],
                    ["recover", "--confirm", "job", "--reason", " "],
                    ["recover", "--inspect", "job", "--reason", "reviewed"],
                ):
                    self.assertEqual(2, scheduler.main(arguments))

    def test_repo_root_missing_markers_raises_value_error(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            orphan = Path(directory) / "host_validation.py"
            orphan.write_text("# orphan\n", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "no Turboism repository root"):
                scheduler._repo_root(orphan)
