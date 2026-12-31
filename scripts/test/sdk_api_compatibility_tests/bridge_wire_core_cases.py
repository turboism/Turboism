"""SDK API compatibility test cases."""

from __future__ import annotations

import io
import json
import re
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

from sdk_api_compatibility_tests.common import (
    PYTHON_BRIDGE_CONTRACT_REL,
    PYTHON_GATEWAY_SESSION_REL,
    PYTHON_HOST_MANAGER_REL,
    PYTHON_RUNTIME_REL,
    ROOT,
    BridgeContractError,
    CompatPolicy,
    CompatPolicyError,
    PythonPropertyPromotionExceptionEntry,
    check_bridge_wire_compatibility,
    check_python_compatibility,
    compat_cli_main,
    extract_python_module_from_source,
    find_record_interface_method_collisions,
    load_bridge_contract,
    load_java_package_sources,
    load_python_runtime_sources,
    parse_bridge_contract,
    parse_compat_policy,
    validate_bridge_wire_contract,
    validate_python_compat_policy,
)


class _BridgeWireContractBase(unittest.TestCase):
    def _load_repo_bridge_inputs(self) -> tuple[dict, list[str], str, str]:
        contract = load_bridge_contract(ROOT / PYTHON_BRIDGE_CONTRACT_REL)
        runtime_src = load_python_runtime_sources(ROOT / PYTHON_RUNTIME_REL)
        host_src = load_java_package_sources(ROOT / PYTHON_HOST_MANAGER_REL)
        gateway_src = load_java_package_sources(ROOT / PYTHON_GATEWAY_SESSION_REL)
        return contract, runtime_src, host_src, gateway_src

    @staticmethod
    def _replace_runtime_source(
        runtime_sources: list[str], old: str, new: str, count: int = -1
    ) -> list[str]:
        if count < 0:
            return [src.replace(old, new) for src in runtime_sources]
        remaining = count
        out: list[str] = []
        for src in runtime_sources:
            if remaining > 0 and old in src:
                replaced = src.replace(old, new, remaining)
                remaining -= src.count(old)
                out.append(replaced)
            else:
                out.append(src)
        return out


class BridgeWireContractCoreTest(_BridgeWireContractBase):
    def test_repo_bridge_wire_contract_matches_live_sources(self) -> None:
        contract, runtime_src, host_src, gateway_src = self._load_repo_bridge_inputs()
        violations = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=host_src,
            gateway_source=gateway_src,
        )
        self.assertEqual(violations, [])

        out = io.StringIO()
        err = io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            rc = compat_cli_main(
                [
                    "check",
                    "--bridge-contract",
                    str(ROOT / PYTHON_BRIDGE_CONTRACT_REL),
                    "--repo-root",
                    str(ROOT),
                    "--no-git",
                ]
            )
        self.assertEqual(rc, 0, f"stderr={err.getvalue()} stdout={out.getvalue()}")
        self.assertIn("bridge:snapshot python-bridge-wire-contract.json", out.getvalue())

    def test_bridge_contract_tolerates_non_object_handle_overload_return_type(self) -> None:
        contract, runtime_src, host_src, gateway_src = self._load_repo_bridge_inputs()
        sig_pattern = re.compile(
            r"(?:\b(?:private|public|protected)\s+)?[A-Za-z_][\w$.<>]*\s+handleOverloadInternal\s*\("
        )
        for return_type in ("InvokeResponse", "Object"):
            mutated_gateway_src, count = sig_pattern.subn(
                f"private {return_type} handleOverloadInternal(",
                gateway_src,
                count=1,
            )
            self.assertEqual(count, 1)
            violations = validate_bridge_wire_contract(
                contract,
                runtime_source=runtime_src,
                host_manager_source=host_src,
                gateway_source=mutated_gateway_src,
            )
            self.assertEqual(violations, [])

    def test_bridge_contract_detects_wire_tag_and_payload_field_drift(self) -> None:
        contract, runtime_src, host_src, gateway_src = self._load_repo_bridge_inputs()

        # 1. Removing a wire tag in Python _runtime.py
        mutated_py_tags = self._replace_runtime_source(runtime_src, '"$cbm",', "")
        py_tag_violations = validate_bridge_wire_contract(
            contract,
            runtime_source=mutated_py_tags,
            host_manager_source=host_src,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_WIRE_TAGS_MISMATCH", {v.code for v in py_tag_violations})

        # 2. Removing a wire tag in Java PythonSdkGatewaySession.java
        mutated_java_tags = gateway_src.replace('"$cbm", ', "")
        java_tag_violations = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=host_src,
            gateway_source=mutated_java_tags,
        )
        self.assertIn("BRIDGE_WIRE_TAGS_MISMATCH", {v.code for v in java_tag_violations})

        # 3. Renaming a subscribeDescriptor payload field in Python _runtime.py
        mutated_py_payload = self._replace_runtime_source(
            runtime_src,
            'descriptor_payload["failureBoundary"]',
            'descriptor_payload["failureZone"]',
        )
        py_payload_violations = validate_bridge_wire_contract(
            contract,
            runtime_source=mutated_py_payload,
            host_manager_source=host_src,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_PAYLOAD_FIELDS_MISMATCH", {v.code for v in py_payload_violations})

        # 4. Renaming a subscribeDescriptor payload field in Java PythonSdkGatewaySession.java
        mutated_java_payload = gateway_src.replace(
            'descMap.get("failureBoundary")',
            'descMap.get("failureZone")',
        )
        java_payload_violations = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=host_src,
            gateway_source=mutated_java_payload,
        )
        self.assertIn("BRIDGE_PAYLOAD_FIELDS_MISMATCH", {v.code for v in java_payload_violations})

        # 5. Removing capability from Java HOST_CAPABILITIES
        mutated_java_caps = host_src.replace(
            "List.of(CAPABILITY_EVENT_BUS_SUBSCRIBE_DESCRIPTOR)",
            "List.of()",
        )
        cap_violations = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=mutated_java_caps,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_CAPABILITIES_MISMATCH", {v.code for v in cap_violations})

    def test_bridge_baseline_compatibility_blocks_breaking_and_allows_additive(self) -> None:
        baseline = load_bridge_contract(ROOT / PYTHON_BRIDGE_CONTRACT_REL)

        # Additive change: new optional payload field, new capability, expanded max_version -> OK
        additive = json.loads(json.dumps(baseline))
        additive["capabilities"].append("event_bus.batch_subscribe")
        additive["protocol"]["max_version"] = 4
        additive["synthetic_overloads"]["dev.turboism.sdk.event.EventBus"]["subscribeDescriptor"][
            "payload_fields"
        ]["optional"].append("debounceMs")
        self.assertEqual(check_bridge_wire_compatibility(baseline, additive), [])

        # Breaking change: remove wire tag, remove capability, rename payload field, shrink protocol
        breaking = json.loads(json.dumps(baseline))
        breaking["reserved_wire_tags"].remove("$cbm")
        breaking["capabilities"].remove("event_bus.subscribe_descriptor")
        breaking["protocol"]["min_version"] = 3
        sd_fields = breaking["synthetic_overloads"]["dev.turboism.sdk.event.EventBus"][
            "subscribeDescriptor"
        ]["payload_fields"]
        sd_fields["optional"].remove("failureBoundary")
        sd_fields["required"].append("newMandatoryField")
        codes = {v.code for v in check_bridge_wire_compatibility(baseline, breaking)}
        self.assertIn("BRIDGE_WIRE_TAG_REMOVED", codes)
        self.assertIn("BRIDGE_CAPABILITY_REMOVED", codes)
        self.assertIn("BRIDGE_PROTOCOL_MIN_VERSION_RAISED", codes)
        self.assertIn("BRIDGE_PAYLOAD_FIELD_REMOVED", codes)
        self.assertIn("BRIDGE_PAYLOAD_REQUIRED_FIELD_ADDED", codes)

    def test_cli_blocks_mutated_bridge_runtime_source(self) -> None:
        contract_text = (ROOT / PYTHON_BRIDGE_CONTRACT_REL).read_text(encoding="utf-8")
        runtime_dir = (ROOT / PYTHON_RUNTIME_REL).parent
        java_dirs = (
            (ROOT / PYTHON_HOST_MANAGER_REL).parent,
            (ROOT / PYTHON_GATEWAY_SESSION_REL).parent,
        )

        with tempfile.TemporaryDirectory() as tmp:
            tmp_root = Path(tmp)
            contract_dest = tmp_root / PYTHON_BRIDGE_CONTRACT_REL
            contract_dest.parent.mkdir(parents=True, exist_ok=True)
            contract_dest.write_text(contract_text, encoding="utf-8")

            for py_file in sorted(runtime_dir.glob("_runtime*.py")):
                rel = py_file.relative_to(ROOT)
                dest = tmp_root / rel
                dest.parent.mkdir(parents=True, exist_ok=True)
                content = py_file.read_text(encoding="utf-8").replace('"$cbm",', "")
                dest.write_text(content, encoding="utf-8")

            for java_dir in java_dirs:
                for java_file in sorted(java_dir.glob("*.java")):
                    rel = java_file.relative_to(ROOT)
                    dest = tmp_root / rel
                    dest.parent.mkdir(parents=True, exist_ok=True)
                    dest.write_text(java_file.read_text(encoding="utf-8"), encoding="utf-8")

            out = io.StringIO()
            err = io.StringIO()
            with redirect_stdout(out), redirect_stderr(err):
                rc = compat_cli_main(
                    [
                        "check",
                        "--bridge-contract",
                        str(tmp_root / PYTHON_BRIDGE_CONTRACT_REL),
                        "--repo-root",
                        str(tmp_root),
                        "--no-git",
                    ]
                )
            self.assertNotEqual(rc, 0)
            self.assertIn("BRIDGE_WIRE_TAGS_MISMATCH", err.getvalue())

    def test_python_property_promotion_exceptions_and_collision_audit(self) -> None:
        base_src = """
from dataclasses import dataclass

class SdkObject:
    pass

class SdkRecord:
    pass

class Event:
    def kind(self) -> str: ...
    def rename(self, new_name: str) -> str: ...

@dataclass(frozen=True)
class EventBefore(SdkRecord, Event):
    kind: str = ...
"""
        promoted_src = """
from dataclasses import dataclass

class SdkObject:
    pass

class SdkRecord:
    pass

class Event:
    @property
    def kind(self) -> str: ...
    def rename(self, new_name: str) -> str: ...

@dataclass(frozen=True)
class EventBefore(SdkRecord, Event):
    kind: str = ...
"""
        broken_ret_src = """
from dataclasses import dataclass

class SdkObject:
    pass

class SdkRecord:
    pass

class Event:
    @property
    def kind(self) -> int: ...
    def rename(self, new_name: str) -> str: ...

@dataclass(frozen=True)
class EventBefore(SdkRecord, Event):
    kind: str = ...
"""
        base_surface = extract_python_module_from_source("turboism.demo", base_src)
        promoted_surface = extract_python_module_from_source("turboism.demo", promoted_src)
        broken_ret_surface = extract_python_module_from_source("turboism.demo", broken_ret_src)

        # 1. Collision audit detects record-field vs interface-method collision before promotion,
        #    and returns empty once promoted to @property.
        self.assertEqual(
            find_record_interface_method_collisions(base_surface),
            [("turboism.demo.EventBefore", "turboism.demo.Event", "kind")],
        )
        self.assertEqual(find_record_interface_method_collisions(promoted_surface), [])

        # 2. Unlisted method -> property promotion is rejected.
        unlisted_violations = check_python_compatibility(base_surface, promoted_surface)
        self.assertEqual([v.code for v in unlisted_violations], ["PY_METHOD_SIGNATURE_CHANGED"])

        # 3. Audited zero-arg method -> property promotion is allowed, and validates cleanly.
        policy = CompatPolicy(
            python_property_promotion_exceptions=(
                PythonPropertyPromotionExceptionEntry(
                    symbol="turboism.demo.Event.kind",
                    rationale="Unified zero-arg accessor with record field.",
                ),
            )
        )
        self.assertEqual(
            check_python_compatibility(base_surface, promoted_surface, compat_policy=policy),
            [],
        )
        self.assertEqual(validate_python_compat_policy(policy, promoted_surface), [])

        # 4. Incompatible return type is still rejected even when listed.
        broken_ret_violations = check_python_compatibility(
            base_surface, broken_ret_surface, compat_policy=policy
        )
        self.assertEqual([v.code for v in broken_ret_violations], ["PY_METHOD_SIGNATURE_CHANGED"])

        # 5. Stale policy entry (symbol is still a regular method) is rejected.
        stale_violations = validate_python_compat_policy(policy, base_surface)
        self.assertEqual([v.code for v in stale_violations], ["PY_COMPAT_POLICY_INVALID"])

        # 6. Malformed policy JSON entries are rejected by parse_compat_policy.
        with self.assertRaises(CompatPolicyError):
            parse_compat_policy(
                {
                    "schema_version": 1,
                    "extensible_sealed_types": [],
                    "cubism_narrowing_exceptions": [],
                    "python_property_promotion_exceptions": [
                        {"symbol": "turboism.demo.Event.kind", "rationale": ""}
                    ],
                }
            )
        with self.assertRaises(CompatPolicyError):
            parse_compat_policy(
                {
                    "schema_version": 1,
                    "extensible_sealed_types": [],
                    "cubism_narrowing_exceptions": [],
                    "python_property_promotion_exceptions": [
                        {"symbol": "turboism.demo.Event.kind", "rationale": "a"},
                        {"symbol": "turboism.demo.Event.kind", "rationale": "b"},
                    ],
                }
            )

    def test_bridge_contract_declares_all_runtime_frames_envelopes_and_exceptions(self) -> None:
        contract, _runtime_src, _host_src, _gateway_src = self._load_repo_bridge_inputs()
        self.assertEqual(contract["schema_version"], 2)
        expected_frames = {
            "INV",
            "OVL",
            "TXB",
            "RES",
            "FUT_CANCEL",
            "FUT_DONE",
            "STREAM_READ",
            "STREAM_CLOSE",
            "CB",
            "CBR",
            "CB_RELEASE",
            "CB_DIAG",
            "RUN",
            "CANCEL",
            "DONE",
            "PL_RUN_INIT",
            "PL_ENABLE",
            "PL_DISABLE",
            "PL_SHUTDOWN",
            "PL_RES",
            "SHUTDOWN",
            "PL_INIT",
            "PL_LOAD",
            "PING",
            "PONG",
            "BYE",
        }
        self.assertEqual(set(contract["runtime_frames"].keys()), expected_frames)
        self.assertEqual(
            set(contract["envelope_fields"]["python_to_host"]),
            {"owner", "ctx", "cbReq", "shmAck", "rel"},
        )
        self.assertEqual(
            set(contract["envelope_fields"]["host_to_python"]),
            {"relCbs", "err"},
        )
        self.assertEqual(
            set(contract["exception_fields"].keys()),
            {
                "AnimationTimelineEditException",
                "CubismServiceException",
                "EditCancelledException",
                "EmptyVertexWeightsException",
                "ModelObjectOperationException",
                "ConfigRegistrationException",
                "ConfigSchemaValidationException",
                "CubismEditorApiUnavailableException",
                "TextureAtlasPackingException",
                "PluginServiceUnavailableException",
            },
        )

    def test_bridge_contract_detects_runtime_frame_envelope_and_exception_drift(self) -> None:
        contract, runtime_src, host_src, gateway_src = self._load_repo_bridge_inputs()

        # 1. Renaming a runtime frame in Python _runtime.py
        mutated_py_frame = self._replace_runtime_source(
            runtime_src, 'self.request("STREAM_READ",', 'self.request("STREAM_FETCH",'
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=mutated_py_frame,
            host_manager_source=host_src,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_RUNTIME_FRAMES_MISMATCH", {item.code for item in v})

        # 2. Renaming a runtime frame in Java PythonHostManager.java
        mutated_java_frame = host_src.replace(
            'frame.put("t", "PL_RUN_INIT");', 'frame.put("t", "PL_START");'
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=mutated_java_frame,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_RUNTIME_FRAMES_MISMATCH", {item.code for item in v})

        # 3. Removing a required field from a runtime frame in Python _runtime.py
        mutated_py_field = self._replace_runtime_source(
            runtime_src, '"elapsedNs": max(0, int(elapsed_ns)),', ""
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=mutated_py_field,
            host_manager_source=host_src,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_RUNTIME_FRAME_FIELDS_MISMATCH", {item.code for item in v})

        # 4. Renaming a field on a runtime frame in Java PythonHostManager.java
        mutated_java_field = host_src.replace('frame.put("vendorDir",', 'frame.put("depsDir",')
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=mutated_java_field,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_RUNTIME_FRAME_FIELDS_MISMATCH", {item.code for item in v})

        # 5. Drifting an envelope key in Python _runtime.py
        mutated_py_env = self._replace_runtime_source(
            runtime_src, 'frame["shmAck"] = shm_ack', 'frame["shmSeq"] = shm_ack'
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=mutated_py_env,
            host_manager_source=host_src,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_ENVELOPE_FIELDS_MISMATCH", {item.code for item in v})

        # 6. Drifting an envelope key in Java PythonHostManager.java
        mutated_java_env = host_src.replace('frame.get("cbReq")', 'frame.get("cbId")')
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=mutated_java_env,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_ENVELOPE_FIELDS_MISMATCH", {item.code for item in v})

        # 6b. Drifting direct-write RES envelope key in Java MessagePackCodec.java
        codec_src = (
            ROOT / "runtime/src/main/java/dev/turboism/script/msgpack/MessagePackCodec.java"
        ).read_text(encoding="utf-8")
        mutated_codec = codec_src.replace(
            'preencodeFixStr("relCbs")', 'preencodeFixStr("relCallbacks")'
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=host_src,
            gateway_source=gateway_src,
            codec_source=mutated_codec,
        )
        self.assertIn("BRIDGE_ENVELOPE_FIELDS_MISMATCH", {item.code for item in v})
        self.assertIn("BRIDGE_RUNTIME_FRAME_FIELDS_MISMATCH", {item.code for item in v})

        # 7. Drifting a snake_case exception field in Java PythonSdkGatewaySession.java
        mutated_java_exc = gateway_src.replace(
            'fields.put("committed_reference", session.toWire(ex.committedReference()));',
            'fields.put("committedRef", session.toWire(ex.committedReference()));',
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=host_src,
            gateway_source=mutated_java_exc,
        )
        self.assertIn("BRIDGE_EXCEPTION_FIELDS_MISMATCH", {item.code for item in v})

        # 8. Removing a nested exception subclass branch (EditCancelledException)
        mutated_java_exc_type = gateway_src.replace(
            "if (failure instanceof EditCancelledException cancelled) {\n"
            '                    fields.put("source", session.toWire(cancelled.source()));\n'
            "                }",
            "",
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=host_src,
            gateway_source=mutated_java_exc_type,
        )
        self.assertIn("BRIDGE_EXCEPTION_FIELDS_MISMATCH", {item.code for item in v})

    def test_bridge_baseline_compatibility_runtime_envelope_and_exceptions(self) -> None:
        baseline = load_bridge_contract(ROOT / PYTHON_BRIDGE_CONTRACT_REL)

        # Additive changes: new runtime frame, new optional field, new envelope key, new exception field -> OK
        additive = json.loads(json.dumps(baseline))
        additive["runtime_frames"]["HEARTBEAT"] = {
            "direction": "host_to_python",
            "sides": ["host", "python"],
            "fields": {"required": ["t"], "optional": ["seq"]},
        }
        additive["runtime_frames"]["INV"]["fields"]["optional"].append("traceId")
        additive["runtime_frames"]["PING"]["sides"].append("host")
        additive["runtime_frames"]["PING"].pop("legacy_receive_only", None)
        additive["envelope_fields"]["python_to_host"].append("traceId")
        additive["envelope_fields"]["err_payload_fields"]["optional"].append("causeChain")
        additive["exception_fields"]["TextureAtlasPackingException"].append("atlas_index")
        additive["exception_fields"]["NewSdkException"] = ["detail_code"]
        self.assertEqual(
            check_bridge_wire_compatibility(baseline, parse_bridge_contract(additive)), []
        )

        # Breaking changes across runtime_frames, envelope_fields, and exception_fields
        breaking = json.loads(json.dumps(baseline))
        del breaking["runtime_frames"]["TXB"]
        breaking["runtime_frames"]["DONE"]["direction"] = "host_to_python"
        breaking["runtime_frames"]["CB_DIAG"]["sides"].remove("host")
        breaking["runtime_frames"]["INV"]["fields"]["required"].remove("m")
        breaking["runtime_frames"]["PL_LOAD"]["fields"]["optional"].remove("vendorDir")
        breaking["runtime_frames"]["RES"]["fields"]["optional"].remove("v")
        breaking["runtime_frames"]["RES"]["fields"]["required"].append("v")
        breaking["envelope_fields"]["python_to_host"].remove("shmAck")
        breaking["envelope_fields"]["err_payload_fields"]["required"].append("stackTrace")
        del breaking["exception_fields"]["EditCancelledException"]
        breaking["exception_fields"]["ModelObjectOperationException"].remove("committed_reference")

        codes = {
            v.code
            for v in check_bridge_wire_compatibility(baseline, parse_bridge_contract(breaking))
        }
        self.assertIn("BRIDGE_RUNTIME_FRAME_REMOVED", codes)
        self.assertIn("BRIDGE_RUNTIME_FRAME_DIRECTION_CHANGED", codes)
        self.assertIn("BRIDGE_RUNTIME_FRAME_SIDE_REMOVED", codes)
        self.assertIn("BRIDGE_RUNTIME_FRAME_FIELD_REMOVED", codes)
        self.assertIn("BRIDGE_RUNTIME_FRAME_REQUIRED_FIELD_ADDED", codes)
        self.assertIn("BRIDGE_ENVELOPE_FIELD_REMOVED", codes)
        self.assertIn("BRIDGE_ENVELOPE_REQUIRED_FIELD_ADDED", codes)
        self.assertIn("BRIDGE_EXCEPTION_TYPE_REMOVED", codes)
        self.assertIn("BRIDGE_EXCEPTION_FIELD_REMOVED", codes)

    def test_bridge_legacy_schema_v1_baseline_compatibility(self) -> None:
        current_v2 = load_bridge_contract(ROOT / PYTHON_BRIDGE_CONTRACT_REL)

        # Build a historical schema_version 1 baseline (no runtime_frames / envelope_fields / exception_fields)
        legacy_v1_raw = {
            "format": current_v2["format"],
            "schema_version": 1,
            "protocol": current_v2["protocol"],
            "handshake": current_v2["handshake"],
            "capabilities": current_v2["capabilities"],
            "reserved_wire_tags": current_v2["reserved_wire_tags"],
            "synthetic_overloads": current_v2["synthetic_overloads"],
        }
        legacy_v1 = parse_bridge_contract(legacy_v1_raw)
        self.assertEqual(legacy_v1["schema_version"], 1)
        self.assertNotIn("runtime_frames", legacy_v1)
        self.assertNotIn("envelope_fields", legacy_v1)
        self.assertNotIn("exception_fields", legacy_v1)

        # Comparing v1 baseline against expanded v2 contract must have zero false positives
        self.assertEqual(check_bridge_wire_compatibility(legacy_v1, current_v2), [])

        # Downgrading schema_version (2 -> 1) must be rejected
        downgrade_codes = {v.code for v in check_bridge_wire_compatibility(current_v2, legacy_v1)}
        self.assertIn("BRIDGE_SCHEMA_VERSION_DOWNGRADED", downgrade_codes)

        # Real breaking changes in v1-covered sections must still be caught against v1 baseline
        broken_v2 = json.loads(json.dumps(current_v2))
        broken_v2["reserved_wire_tags"].remove("$fut")
        broken_v2["handshake"]["hello_fields"].remove("tok")
        codes = {v.code for v in check_bridge_wire_compatibility(legacy_v1, broken_v2)}
        self.assertIn("BRIDGE_WIRE_TAG_REMOVED", codes)
        self.assertIn("BRIDGE_HANDSHAKE_FIELD_REMOVED", codes)

        # Schema v2 parser must reject missing new sections, non-snake_case exception keys,
        # or receive-only frames that omit legacy_receive_only
        missing_section = json.loads(json.dumps(current_v2))
        del missing_section["runtime_frames"]
        with self.assertRaises(BridgeContractError):
            parse_bridge_contract(missing_section)

        bad_case_exc = json.loads(json.dumps(current_v2))
        bad_case_exc["exception_fields"]["ModelObjectOperationException"] = ["committedRef"]
        with self.assertRaises(BridgeContractError):
            parse_bridge_contract(bad_case_exc)

        missing_legacy_flag = json.loads(json.dumps(current_v2))
        missing_legacy_flag["runtime_frames"]["PING"].pop("legacy_receive_only", None)
        with self.assertRaises(BridgeContractError):
            parse_bridge_contract(missing_legacy_flag)

        misused_legacy_flag = json.loads(json.dumps(current_v2))
        misused_legacy_flag["runtime_frames"]["INV"]["legacy_receive_only"] = True
        with self.assertRaises(BridgeContractError):
            parse_bridge_contract(misused_legacy_flag)
