from __future__ import annotations

from check_cubism_version_coverage_tests.common import (
    REPO_ROOT,
    CubismVersionCoverageBase,
    Path,
    _build_synthetic_jar,
    _create_synthetic_repo,
    _write_json,
    check_cubism_version_coverage,
    hashlib,
    json,
    tempfile,
    zipfile,
)


class CubismVersionCoverageTestsPart2(CubismVersionCoverageBase):
    def test_selector_contracts_catch_descriptor_prefix_and_tableswitch_bounds(
        self,
    ) -> None:
        """Bytecode contract gate catches descriptor prefix and tableswitch mode-bound drift."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / "repo"
            jar_dir = Path(tmp) / "cubism-ref"
            _create_synthetic_repo(root, with_jars=True, jar_dir=jar_dir)

            java_source = (
                "package com.live2d.cubism.demo;\n"
                "public class HostTarget {\n"
                "    public int counter;\n"
                "    public void ping(int value) { this.counter = value; }\n"
                "    public String exportMotion(Object doc, Object target, boolean workArea, int paramMode, int partMode) {\n"
                "        int acc = workArea ? 1 : 0;\n"
                "        switch (paramMode) {\n"
                "            case 1: acc += 10; break;\n"
                "            case 2: acc += 20; break;\n"
                "            case 3: acc += 30; break;\n"
                "            default: break;\n"
                "        }\n"
                "        switch (partMode) {\n"
                "            case 1: acc += 100; break;\n"
                "            case 2: acc += 200; break;\n"
                "            case 3: acc += 300; break;\n"
                "            default: break;\n"
                "        }\n"
                '        return doc + ":" + target + ":" + acc;\n'
                "    }\n"
                "}\n"
            )
            sha_50, size_50 = _build_synthetic_jar(
                jar_dir / "5.0.00" / "Live2D_Cubism.jar",
                java_source,
                "com/live2d/cubism/demo/HostTarget.class",
            )
            sha_51, size_51 = _build_synthetic_jar(
                jar_dir / "5.1.00" / "Live2D_Cubism.jar",
                java_source.replace(
                    "public int counter;", "public int counter;\n    public int v = 51;"
                ),
                "com/live2d/cubism/demo/HostTarget.class",
            )
            releases_path = root / "compatibility/cubism/reviewed-releases.json"
            releases_doc = json.loads(releases_path.read_text(encoding="utf-8"))
            releases_doc["releases"][0]["artifact"]["sha256"] = sha_50
            releases_doc["releases"][0]["artifact"]["size"] = size_50
            releases_doc["releases"][1]["artifact"]["sha256"] = sha_51
            releases_doc["releases"][1]["artifact"]["size"] = size_51
            _write_json(releases_path, releases_doc)

            ver_path = root / "compatibility/cubism/verification-src/core-slice.json"
            ver_doc = json.loads(ver_path.read_text(encoding="utf-8"))
            ko = ver_doc["selectors"][0]["keyOrder"]
            ver_doc["selectors"].append(
                {
                    "base": {
                        "alias": "demo.export-motion",
                        "kind": "method",
                        "ownerInternalName": "com/live2d/cubism/demo/HostTarget",
                        "memberName": "exportMotion",
                        "descriptor": "(Ljava/lang/Object;Ljava/lang/Object;ZII)Ljava/lang/String;",
                        "requiredAccessFlags": 1,
                        "forbiddenAccessFlags": 8,
                        "status": "VERIFIED_STATIC",
                    },
                    "keyOrder": ko,
                    "versions": "5.0.00-",
                    "mappingId": [{"versions": "5.0.00-", "id": "demo.export"}],
                }
            )
            ver_doc["selectorOrder"] = [
                {"versions": "5.0.00-", "value": list(range(len(ver_doc["selectors"])))}
            ]
            _write_json(ver_path, ver_doc)

            contracts_path = root / "compatibility/cubism/selector-contracts.json"
            # 1) Wrong descriptorPrefix and wrong tableswitch bounds fail closed
            _write_json(
                contracts_path,
                {
                    "format": "turboism.cubism-selector-contracts/v1",
                    "contracts": {
                        "demo.export-motion": {
                            "genericParamElementTypes": {},
                            "nonNullParamIndices": [],
                            "nonModal": True,
                            "descriptorPrefix": "(Ljava/lang/Object;Ljava/lang/Object;ZZI)",
                            "tableSwitchParamBounds": {"3": [1, 5], "4": [1, 2]},
                        }
                    },
                },
            )
            failures, _ = check_cubism_version_coverage(root, cubism_ref=jar_dir, require_jars=True)
            self.assertTrue(
                any("descriptor prefix mismatch" in f for f in failures),
                f"expected descriptor prefix mismatch failure, got: {failures}",
            )
            self.assertTrue(
                any("tableswitch param[3] bounds mismatch" in f for f in failures),
                f"expected tableswitch param[3] bounds mismatch failure, got: {failures}",
            )

            # 2) Accurate descriptorPrefix and tableswitch bounds pass cleanly
            _write_json(
                contracts_path,
                {
                    "format": "turboism.cubism-selector-contracts/v1",
                    "contracts": {
                        "demo.export-motion": {
                            "genericParamElementTypes": {},
                            "nonNullParamIndices": [],
                            "nonModal": True,
                            "descriptorPrefix": "(Ljava/lang/Object;Ljava/lang/Object;ZII)",
                            "tableSwitchParamBounds": {"3": [1, 3], "4": [1, 3]},
                        }
                    },
                },
            )
            failures, summary = check_cubism_version_coverage(
                root, cubism_ref=jar_dir, require_jars=True
            )
            self.assertEqual(
                failures,
                [],
                f"expected accurate switch contract to pass, got: {failures}",
            )
            self.assertTrue(summary["jarsVerified"])

    def test_motion_export_contract_matches_selector_contract(self) -> None:
        """Runtime motion-export-contract.json stays in lockstep with selector-contracts.json."""
        selector_contracts = json.loads(
            (REPO_ROOT / "compatibility/cubism/selector-contracts.json").read_text(encoding="utf-8")
        )["contracts"]
        runtime_contract = json.loads(
            (
                REPO_ROOT
                / "runtime/src/main/resources/dev/turboism/adapter/cubism/command/motion-export-contract.json"
            ).read_text(encoding="utf-8")
        )
        alias = runtime_contract["selectorAlias"]
        self.assertIn(alias, selector_contracts)
        sel_contract = selector_contracts[alias]
        self.assertEqual(runtime_contract["descriptorPrefix"], sel_contract["descriptorPrefix"])

        expected_switch_bounds = {
            str(param["methodParamIndex"]): param["tableSwitchRange"]
            for param in runtime_contract["parameters"]
            if param["kind"] == "enum"
        }
        self.assertEqual(expected_switch_bounds, sel_contract["tableSwitchParamBounds"])
        for param in runtime_contract["parameters"]:
            if param["kind"] == "enum":
                low, high = param["tableSwitchRange"]
                self.assertEqual(
                    sorted(param["values"].values()),
                    list(range(high + 1)),
                    f"enum values for {param['option']} must cover 0..{high}",
                )
                self.assertEqual(low, 1)

    def test_official_feature_timeline_rejects_mismatched_command_introduced_in(
        self,
    ) -> None:
        """Negative test: 5.1.00 (or 5.3.03) feature mis-mapped to a 5.0.00 command fails closed."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root)
            _write_json(
                root / "compatibility/cubism/official-feature-timeline.json",
                {
                    "format": "turboism.official-feature-timeline/v1",
                    "features": [
                        {
                            "id": "move-param-after-target-and-default-value",
                            "introducedIn": "5.1.00",
                            "nameZh": "将当前参数值设为默认值",
                            "nameEn": "Set current parameter value as default",
                            "relatedCommands": ["EditorCommand.SET_DEFAULT_PARAMETERS"],
                        }
                    ],
                },
            )
            failures, _ = check_cubism_version_coverage(root)
            self.assertTrue(
                any(
                    "move-param-after-target-and-default-value" in f
                    and "introducedIn='5.1.00'" in f
                    and "first appears in '5.0.00'" in f
                    for f in failures
                ),
                f"expected timeline version mismatch failure, got: {failures}",
            )

    def test_native_editor_command_ids_json_detects_missing_enum_mapping(self) -> None:
        """Offline gate fails when an EditorCommand constant is absent from native-editor-command-ids.json."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root)
            enum_path = (
                root / "sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorCommand.java"
            )
            enum_path.parent.mkdir(parents=True, exist_ok=True)
            enum_path.write_text(
                "public enum EditorCommand {\n"
                '    SAVE(ReviewedVersions.since("5.0.00")),\n'
                '    SET_CURRENT_PARAMETER_AS_DEFAULT(ReviewedVersions.since("5.1.00"));\n'
                "}\n",
                encoding="utf-8",
            )
            _write_json(
                root
                / "runtime/src/main/resources/dev/turboism/adapter/cubism/command/native-editor-command-ids.json",
                {
                    "format": "turboism.native-editor-command-ids/v1",
                    "schemaVersion": 1,
                    "commands": {"SAVE": "CMD_SAVE"},
                },
            )
            failures, _ = check_cubism_version_coverage(root)
            self.assertTrue(
                any(
                    "missing EditorCommand constant(s): SET_CURRENT_PARAMETER_AS_DEFAULT" in f
                    for f in failures
                ),
                f"expected missing EditorCommand mapping failure, got: {failures}",
            )

    def test_jar_command_constants_gate_rejects_unclassified_cmd(self) -> None:
        """JAR gate fails when a reviewed JAR introduces an unclassified CMD_* constant."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            jar_dir = root / "cubism-ref"
            cmd_src_50 = (
                "package com.live2d.cubism;\n"
                "public final class o {\n"
                '    public static final String A = "CMD_SAVE";\n'
                "}\n"
            )
            cmd_src_51 = (
                "package com.live2d.cubism;\n"
                "public final class q {\n"
                '    public static final String A = "CMD_SAVE";\n'
                '    public static final String B = "CMD_NEW_UNMAPPED_COMMAND";\n'
                "}\n"
            )
            _create_synthetic_repo(root, with_jars=True, jar_dir=jar_dir)
            # Add command constant classes into the synthetic JARs and refresh hashes.
            for ver, src, rel in (
                ("5.0.00", cmd_src_50, "com/live2d/cubism/o.class"),
                ("5.1.00", cmd_src_51, "com/live2d/cubism/q.class"),
            ):
                jar_path = jar_dir / ver / "Live2D_Cubism.jar"
                tmp_cmd_jar = root / f"cmd-{ver}.jar"
                _build_synthetic_jar(tmp_cmd_jar, src, rel)
                with (
                    zipfile.ZipFile(tmp_cmd_jar, "r") as zsrc,
                    zipfile.ZipFile(jar_path, "a") as zdst,
                ):
                    zdst.writestr(rel, zsrc.read(rel))
                raw = jar_path.read_bytes()
                releases_path = root / "compatibility/cubism/reviewed-releases.json"
                rel_doc = json.loads(releases_path.read_text(encoding="utf-8"))
                for item in rel_doc["releases"]:
                    if item["version"] == ver:
                        item["artifact"]["sha256"] = hashlib.sha256(raw).hexdigest()
                        item["artifact"]["size"] = len(raw)
                _write_json(releases_path, rel_doc)

            enum_path = (
                root / "sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorCommand.java"
            )
            enum_path.parent.mkdir(parents=True, exist_ok=True)
            enum_path.write_text(
                'public enum EditorCommand {\n    SAVE(ReviewedVersions.since("5.0.00"));\n}\n',
                encoding="utf-8",
            )
            _write_json(
                root
                / "runtime/src/main/resources/dev/turboism/adapter/cubism/command/native-editor-command-ids.json",
                {
                    "format": "turboism.native-editor-command-ids/v1",
                    "schemaVersion": 1,
                    "commands": {"SAVE": "CMD_SAVE"},
                },
            )
            _write_json(
                root / "scripts/verification-sources/cubism-command-constants.json",
                {
                    "format": "turboism.cubism-command-constants/v1",
                    "schemaVersion": 1,
                    "commandConstantClassesByVersion": {
                        "5.0.00": "com/live2d/cubism/o",
                        "5.1.00": "com/live2d/cubism/q",
                    },
                    "legacyAliasCommands": {},
                    "metadataOnlyPropertyNames": {},
                    "excludedCommands": {},
                },
            )
            failures, _ = check_cubism_version_coverage(root, cubism_ref=jar_dir, require_jars=True)
            self.assertTrue(
                any("CMD_NEW_UNMAPPED_COMMAND" in f for f in failures),
                f"expected unclassified CMD_NEW_UNMAPPED_COMMAND failure, got: {failures}",
            )
