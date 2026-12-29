"""Bridge wire contract validation and baseline-vs-current compatibility checks."""

from __future__ import annotations

from collections.abc import Sequence
from pathlib import Path
from typing import Any

from sdk_api_compat_bridge_contract import (
    BRIDGE_CONTRACT_FORMAT,
    BRIDGE_CONTRACT_SCHEMA_VERSION,
    PYTHON_BRIDGE_CONTRACT_REL,
    PYTHON_GATEWAY_SESSION_REL,
    PYTHON_HOST_MANAGER_REL,
    PYTHON_MSGPACK_CODEC_REL,
    PYTHON_RUNTIME_REL,
    BridgeContractError,
    load_bridge_contract,
    parse_bridge_contract,
)
from sdk_api_compat_bridge_java_facts import (
    extract_java_gateway_facts,
    extract_java_host_facts,
)
from sdk_api_compat_bridge_python import (
    extract_python_bridge_facts,
    load_java_package_sources,
    load_python_runtime_sources,
)
from sdk_api_compat_java import CompatibilityViolation

def validate_bridge_wire_contract(
    contract: dict[str, Any],
    *,
    runtime_source: str | Sequence[str],
    host_manager_source: str,
    gateway_source: str,
    codec_source: str | None = None,
) -> list[CompatibilityViolation]:
    """Verify live Python and Java bridge sources match the committed bridge contract snapshot."""
    violations: list[CompatibilityViolation] = []
    py_facts = extract_python_bridge_facts(runtime_source)
    java_host_facts = extract_java_host_facts(host_manager_source, codec_source=codec_source)
    java_gw_facts = extract_java_gateway_facts(gateway_source)

    def _fail(code: str, symbol: str, message: str, remediation: str) -> None:
        violations.append(
            CompatibilityViolation(
                surface="bridge",
                code=code,
                symbol=symbol,
                message=message,
                remediation=remediation,
            )
        )

    # 1. Protocol versions
    contract_proto = contract["protocol"]
    for key in ("legacy_version", "min_version", "max_version"):
        py_val = py_facts["protocol"].get(key)
        java_val = java_host_facts["protocol"].get(key)
        expected = contract_proto[key]
        if py_val != expected:
            _fail(
                "BRIDGE_PROTOCOL_VERSION_MISMATCH",
                f"protocol.{key}",
                f"Python _runtime.py protocol.{key}={py_val!r} does not match contract {expected!r}.",
                f"Align scripts/python_sdk_template/_runtime.py with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
        if java_val != expected:
            _fail(
                "BRIDGE_PROTOCOL_VERSION_MISMATCH",
                f"protocol.{key}",
                f"Java PythonHostManager protocol.{key}={java_val!r} does not match contract {expected!r}.",
                f"Align {PYTHON_HOST_MANAGER_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
    java_ack_min = java_host_facts["protocol"].get("hello_ack_min_version")
    if java_ack_min != contract_proto["hello_ack_min_version"]:
        _fail(
            "BRIDGE_PROTOCOL_VERSION_MISMATCH",
            "protocol.hello_ack_min_version",
            f"Java PROTOCOL_VERSION_HELLO_ACK={java_ack_min!r} does not match contract "
            f"{contract_proto['hello_ack_min_version']!r}.",
            f"Align {PYTHON_HOST_MANAGER_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
        )

    # 2. Reserved wire tags (Python, Java, contract)
    expected_tags = set(contract["reserved_wire_tags"])
    py_tags = set(py_facts["reserved_wire_tags"])
    java_tags = set(java_gw_facts["reserved_wire_tags"])
    if py_tags != expected_tags:
        missing = sorted(expected_tags - py_tags)
        extra = sorted(py_tags - expected_tags)
        _fail(
            "BRIDGE_WIRE_TAGS_MISMATCH",
            "reserved_wire_tags.python",
            f"Python _RESERVED_WIRE_TAGS differs from contract (missing={missing}, extra={extra}).",
            f"Keep _RESERVED_WIRE_TAGS in {PYTHON_RUNTIME_REL} synchronized with {PYTHON_BRIDGE_CONTRACT_REL}.",
        )
    if java_tags != expected_tags:
        missing = sorted(expected_tags - java_tags)
        extra = sorted(java_tags - expected_tags)
        _fail(
            "BRIDGE_WIRE_TAGS_MISMATCH",
            "reserved_wire_tags.java",
            f"Java RESERVED_WIRE_TAGS differs from contract (missing={missing}, extra={extra}).",
            f"Keep RESERVED_WIRE_TAGS in {PYTHON_GATEWAY_SESSION_REL} synchronized with {PYTHON_BRIDGE_CONTRACT_REL}.",
        )

    # 3. Handshake frames
    expected_hello = set(contract["handshake"]["hello_fields"])
    py_hello = set(py_facts["hello_fields"])
    if py_hello != expected_hello:
        _fail(
            "BRIDGE_HANDSHAKE_FIELDS_MISMATCH",
            "handshake.hello_fields",
            f"Python HELLO frame keys differ from contract "
            f"(missing={sorted(expected_hello - py_hello)}, extra={sorted(py_hello - expected_hello)}).",
            f"Synchronize HELLO frame keys in {PYTHON_RUNTIME_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
        )

    expected_sync = set(contract["handshake"]["sync_table_fields"])
    py_sync = set(py_facts["sync_table_fields"])
    if py_sync != expected_sync:
        _fail(
            "BRIDGE_HANDSHAKE_FIELDS_MISMATCH",
            "handshake.sync_table_fields",
            f"Python SYNC_TABLE frame keys differ from contract "
            f"(missing={sorted(expected_sync - py_sync)}, extra={sorted(py_sync - expected_sync)}).",
            f"Synchronize SYNC_TABLE frame keys in {PYTHON_RUNTIME_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
        )

    expected_ack_all = set(contract["handshake"]["hello_ack_fields"]["required"]) | set(
        contract["handshake"]["hello_ack_fields"]["optional"]
    )
    java_ack_keys = set(java_host_facts["hello_ack_keys"])
    if java_ack_keys != expected_ack_all:
        _fail(
            "BRIDGE_HANDSHAKE_FIELDS_MISMATCH",
            "handshake.hello_ack_fields.java",
            f"Java HELLO_ACK frame keys differ from contract "
            f"(missing={sorted(expected_ack_all - java_ack_keys)}, extra={sorted(java_ack_keys - expected_ack_all)}).",
            f"Synchronize HELLO_ACK frame keys in {PYTHON_HOST_MANAGER_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
        )
    py_ack_keys = set(py_facts["hello_ack_accessed_keys"])
    unknown_py_ack = sorted(py_ack_keys - expected_ack_all)
    if unknown_py_ack:
        _fail(
            "BRIDGE_HANDSHAKE_FIELDS_MISMATCH",
            "handshake.hello_ack_fields.python",
            f"Python handle_hello_ack reads undeclared HELLO_ACK keys: {unknown_py_ack}.",
            f"Declare all HELLO_ACK fields in {PYTHON_BRIDGE_CONTRACT_REL}.",
        )
    if "capabilities" not in py_ack_keys:
        _fail(
            "BRIDGE_HANDSHAKE_CAPABILITIES_UNREAD",
            "handshake.hello_ack_fields.capabilities",
            "Python handle_hello_ack does not read 'capabilities' from HELLO_ACK.",
            f"Parse ack_frame.get('capabilities') in handle_hello_ack in {PYTHON_RUNTIME_REL}.",
        )

    # 4. Capabilities
    expected_caps = set(contract["capabilities"])
    java_caps = set(java_host_facts["capabilities"])
    py_caps = set(py_facts["queried_capabilities"])
    if java_caps != expected_caps:
        _fail(
            "BRIDGE_CAPABILITIES_MISMATCH",
            "capabilities.java",
            f"Java HOST_CAPABILITIES differs from contract "
            f"(missing={sorted(expected_caps - java_caps)}, extra={sorted(java_caps - expected_caps)}).",
            f"Keep HOST_CAPABILITIES in {PYTHON_HOST_MANAGER_REL} synchronized with {PYTHON_BRIDGE_CONTRACT_REL}.",
        )
    unknown_py_caps = sorted(py_caps - expected_caps)
    if unknown_py_caps:
        _fail(
            "BRIDGE_CAPABILITIES_MISMATCH",
            "capabilities.python",
            f"Python _runtime.py queries undeclared capabilities: {unknown_py_caps}.",
            f"Register queried capabilities in {PYTHON_BRIDGE_CONTRACT_REL} and {PYTHON_HOST_MANAGER_REL}.",
        )

    # 5. Synthetic overloads (EventBus)
    event_bus_owner = "dev.turboism.sdk.event.EventBus"
    contract_event_bus = contract["synthetic_overloads"].get(event_bus_owner, {})
    java_event_bus = java_gw_facts["event_bus_overloads"]
    expected_members = set(contract_event_bus.keys())
    actual_java_members = set(java_event_bus.keys())
    if actual_java_members != expected_members:
        _fail(
            "BRIDGE_SYNTHETIC_OVERLOAD_MISMATCH",
            event_bus_owner,
            f"Java handleOverloadInternal EventBus branches differ from contract "
            f"(missing={sorted(expected_members - actual_java_members)}, "
            f"extra={sorted(actual_java_members - expected_members)}).",
            f"Keep EventBus synthetic overload branches in {PYTHON_GATEWAY_SESSION_REL} "
            f"synchronized with {PYTHON_BRIDGE_CONTRACT_REL}.",
        )

    for member_name, spec in sorted(contract_event_bus.items()):
        if member_name not in java_event_bus:
            continue
        java_arities = java_event_bus[member_name]["arities"]
        if java_arities != spec["arities"]:
            _fail(
                "BRIDGE_SYNTHETIC_OVERLOAD_ARITY_MISMATCH",
                f"{event_bus_owner}#{member_name}",
                f"Java arities {java_arities} do not match contract arities {spec['arities']}.",
                f"Synchronize arities for {event_bus_owner}#{member_name} in {PYTHON_BRIDGE_CONTRACT_REL}.",
            )

    if "subscribeDescriptor" in contract_event_bus:
        sd_spec = contract_event_bus["subscribeDescriptor"]
        expected_req = set(sd_spec["payload_fields"]["required"])
        expected_opt = set(sd_spec["payload_fields"]["optional"])
        expected_all = expected_req | expected_opt
        py_sd = py_facts["subscribe_descriptor"]
        if not py_sd["invoked"]:
            _fail(
                "BRIDGE_SYNTHETIC_OVERLOAD_MISSING_CALLER",
                f"{event_bus_owner}#subscribeDescriptor",
                "Python register_event_subscribers no longer invokes subscribeDescriptor.",
                f"Verify subscribeDescriptor invocation in {PYTHON_RUNTIME_REL}.",
            )
        expected_cap = sd_spec.get("capability")
        if expected_cap and expected_cap not in py_sd["checked_capabilities"]:
            _fail(
                "BRIDGE_CAPABILITY_GUARD_MISSING",
                f"{event_bus_owner}#subscribeDescriptor",
                f"Python register_event_subscribers does not check capability {expected_cap!r} "
                "before invoking subscribeDescriptor.",
                f"Gate subscribeDescriptor on conn.has_capability({expected_cap!r}) in {PYTHON_RUNTIME_REL}.",
            )
        py_req = set(py_sd["required_fields"])
        py_opt = set(py_sd["optional_fields"])
        if py_req != expected_req or py_opt != expected_opt:
            _fail(
                "BRIDGE_PAYLOAD_FIELDS_MISMATCH",
                f"{event_bus_owner}#subscribeDescriptor.python",
                f"Python descriptor_payload keys differ from contract "
                f"(python required={sorted(py_req)}, optional={sorted(py_opt)}; "
                f"contract required={sorted(expected_req)}, optional={sorted(expected_opt)}).",
                f"Synchronize descriptor_payload fields in {PYTHON_RUNTIME_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
        if "subscribeDescriptor" in java_event_bus:
            java_sd_keys = set(java_event_bus["subscribeDescriptor"]["payload_keys"])
            if java_sd_keys != expected_all:
                _fail(
                    "BRIDGE_PAYLOAD_FIELDS_MISMATCH",
                    f"{event_bus_owner}#subscribeDescriptor.java",
                    f"Java subscribeDescriptor descMap.get(...) keys differ from contract "
                    f"(missing={sorted(expected_all - java_sd_keys)}, "
                    f"extra={sorted(java_sd_keys - expected_all)}).",
                    f"Synchronize subscribeDescriptor field reads in {PYTHON_GATEWAY_SESSION_REL} "
                    f"with {PYTHON_BRIDGE_CONTRACT_REL}.",
                )

    # 6. Runtime frames (bidirectional Java & Python)
    contract_frames = contract.get("runtime_frames")
    if contract_frames is None:
        _fail(
            "BRIDGE_CONTRACT_SECTION_MISSING",
            "runtime_frames",
            "Current bridge wire contract is missing 'runtime_frames'.",
            f"Upgrade {PYTHON_BRIDGE_CONTRACT_REL} to schema_version {BRIDGE_CONTRACT_SCHEMA_VERSION}.",
        )
    else:
        py_rf = py_facts["runtime_frames"]
        java_rf = java_host_facts["runtime_frames"]

        expected_py_sent = {
            f
            for f, spec in contract_frames.items()
            if "python" in spec["sides"] and spec["direction"] == "python_to_host"
        }
        expected_py_recv = {
            f
            for f, spec in contract_frames.items()
            if "python" in spec["sides"] and spec["direction"] == "host_to_python"
        }
        expected_java_sent = {
            f
            for f, spec in contract_frames.items()
            if "host" in spec["sides"] and spec["direction"] == "host_to_python"
        }
        expected_java_recv = {
            f
            for f, spec in contract_frames.items()
            if "host" in spec["sides"] and spec["direction"] == "python_to_host"
        }

        actual_py_sent = set(py_rf["sent"].keys())
        actual_py_recv = set(py_rf["received"].keys())
        actual_java_sent = set(java_rf["sent"].keys())
        actual_java_recv = set(java_rf["received"].keys())

        if py_rf.get("unclassified_sends"):
            _fail(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                "runtime_frames.python.sent.unclassified",
                "Python _runtime.py contains send_frame()/request() calls that cannot be statically "
                f"classified: {py_rf['unclassified_sends']}.",
                f"Construct sent frames statically with literal 't' keys in {PYTHON_RUNTIME_REL}.",
            )
        if java_rf.get("unclassified_sends"):
            _fail(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                "runtime_frames.java.sent.unclassified",
                "Java PythonHostManager contains sendFrame()/Map.of() calls that cannot be statically "
                f"classified: {java_rf['unclassified_sends']}.",
                f"Construct sent frames statically with literal 't' keys in {PYTHON_HOST_MANAGER_REL}.",
            )
        if java_rf.get("unclassified_received"):
            _fail(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                "runtime_frames.java.received.unclassified",
                "Java PythonHostManager contains frame type comparisons that cannot be statically "
                f"classified: {java_rf['unclassified_received']}.",
                f"Compare frame type against string literals in {PYTHON_HOST_MANAGER_REL}.",
            )

        if actual_py_sent != expected_py_sent:
            _fail(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                "runtime_frames.python.sent",
                f"Python sent runtime frames differ from contract "
                f"(missing={sorted(expected_py_sent - actual_py_sent)}, "
                f"extra={sorted(actual_py_sent - expected_py_sent)}).",
                f"Synchronize sent runtime frames in {PYTHON_RUNTIME_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
        if actual_py_recv != expected_py_recv:
            _fail(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                "runtime_frames.python.received",
                f"Python received runtime frames differ from contract "
                f"(missing={sorted(expected_py_recv - actual_py_recv)}, "
                f"extra={sorted(actual_py_recv - expected_py_recv)}).",
                f"Synchronize received runtime frames in {PYTHON_RUNTIME_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
        if actual_java_sent != expected_java_sent:
            _fail(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                "runtime_frames.java.sent",
                f"Java sent runtime frames differ from contract "
                f"(missing={sorted(expected_java_sent - actual_java_sent)}, "
                f"extra={sorted(actual_java_sent - expected_java_sent)}).",
                f"Synchronize sent runtime frames in {PYTHON_HOST_MANAGER_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
        if actual_java_recv != expected_java_recv:
            _fail(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                "runtime_frames.java.received",
                f"Java received runtime frames differ from contract "
                f"(missing={sorted(expected_java_recv - actual_java_recv)}, "
                f"extra={sorted(actual_java_recv - expected_java_recv)}).",
                f"Synchronize received runtime frames in {PYTHON_HOST_MANAGER_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )

        for frame_name, spec in sorted(contract_frames.items()):
            req_fields = set(spec["fields"]["required"])
            opt_fields = set(spec["fields"]["optional"])
            declared_all = req_fields | opt_fields
            sides = set(spec["sides"])
            direction = spec["direction"]

            sender_side = "python" if direction == "python_to_host" else "host"
            receiver_side = "host" if direction == "python_to_host" else "python"

            sender_always: set[str] = set()
            sender_all: set[str] = set()
            if sender_side in sides:
                sender_map = py_rf["sent"] if sender_side == "python" else java_rf["sent"]
                if frame_name in sender_map:
                    sender_always = set(sender_map[frame_name]["always"])
                    sender_all = set(sender_map[frame_name]["all"])
                    missing_req = sorted(req_fields - sender_always)
                    extra_sent = sorted(sender_all - declared_all)
                    if missing_req or extra_sent:
                        _fail(
                            "BRIDGE_RUNTIME_FRAME_FIELDS_MISMATCH",
                            f"runtime_frames.{frame_name}.{sender_side}",
                            f"{sender_side} sender for runtime frame '{frame_name}' differs from contract "
                            f"(missing_required={missing_req}, undeclared_sent={extra_sent}).",
                            f"Synchronize '{frame_name}' fields with {PYTHON_BRIDGE_CONTRACT_REL}.",
                        )

            receiver_reads: set[str] = set()
            if receiver_side in sides:
                recv_map = py_rf["received"] if receiver_side == "python" else java_rf["received"]
                if frame_name in recv_map:
                    receiver_reads = set(recv_map[frame_name])
                    extra_read = sorted(receiver_reads - declared_all)
                    if extra_read:
                        _fail(
                            "BRIDGE_RUNTIME_FRAME_FIELDS_MISMATCH",
                            f"runtime_frames.{frame_name}.{receiver_side}",
                            f"{receiver_side} receiver for runtime frame '{frame_name}' reads undeclared "
                            f"fields: {extra_read}.",
                            f"Declare all '{frame_name}' fields in {PYTHON_BRIDGE_CONTRACT_REL}.",
                        )

            # Ensure every declared field is actually sent or read by at least one active side.
            if (sender_side in sides and sender_all) or (receiver_side in sides and receiver_reads):
                observed = sender_all | receiver_reads | {"t"}
                unused_declared = sorted(declared_all - observed)
                if unused_declared:
                    _fail(
                        "BRIDGE_RUNTIME_FRAME_FIELDS_MISMATCH",
                        f"runtime_frames.{frame_name}.declared",
                        f"Runtime frame '{frame_name}' declares fields not observed in live sources: "
                        f"{unused_declared}.",
                        f"Synchronize '{frame_name}' fields in {PYTHON_BRIDGE_CONTRACT_REL} with live code.",
                    )

    # 7. Cross-frame envelope fields (bidirectional Java & Python)
    contract_env = contract.get("envelope_fields")
    if contract_env is None:
        _fail(
            "BRIDGE_CONTRACT_SECTION_MISSING",
            "envelope_fields",
            "Current bridge wire contract is missing 'envelope_fields'.",
            f"Upgrade {PYTHON_BRIDGE_CONTRACT_REL} to schema_version {BRIDGE_CONTRACT_SCHEMA_VERSION}.",
        )
    else:
        py_env = py_facts["envelope_fields"]
        java_env = java_host_facts["envelope_fields"]

        exp_py_to_host = set(contract_env["python_to_host"])
        if set(py_env["python_to_host"]) != exp_py_to_host:
            _fail(
                "BRIDGE_ENVELOPE_FIELDS_MISMATCH",
                "envelope_fields.python_to_host.python",
                f"Python written envelope keys differ from contract "
                f"(missing={sorted(exp_py_to_host - set(py_env['python_to_host']))}, "
                f"extra={sorted(set(py_env['python_to_host']) - exp_py_to_host)}).",
                f"Synchronize request/send_frame envelope keys in {PYTHON_RUNTIME_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
        if set(java_env["python_to_host"]) != exp_py_to_host:
            _fail(
                "BRIDGE_ENVELOPE_FIELDS_MISMATCH",
                "envelope_fields.python_to_host.java",
                f"Java read envelope keys differ from contract "
                f"(missing={sorted(exp_py_to_host - set(java_env['python_to_host']))}, "
                f"extra={sorted(set(java_env['python_to_host']) - exp_py_to_host)}).",
                f"Synchronize envelope key reads in {PYTHON_HOST_MANAGER_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )

        exp_host_to_py = set(contract_env["host_to_python"])
        if set(java_env["host_to_python"]) != exp_host_to_py:
            _fail(
                "BRIDGE_ENVELOPE_FIELDS_MISMATCH",
                "envelope_fields.host_to_python.java",
                f"Java written response envelope keys differ from contract "
                f"(missing={sorted(exp_host_to_py - set(java_env['host_to_python']))}, "
                f"extra={sorted(set(java_env['host_to_python']) - exp_host_to_py)}).",
                f"Synchronize response envelope keys in {PYTHON_HOST_MANAGER_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
        if set(py_env["host_to_python"]) != exp_host_to_py:
            _fail(
                "BRIDGE_ENVELOPE_FIELDS_MISMATCH",
                "envelope_fields.host_to_python.python",
                f"Python read response envelope keys differ from contract "
                f"(missing={sorted(exp_host_to_py - set(py_env['host_to_python']))}, "
                f"extra={sorted(set(py_env['host_to_python']) - exp_host_to_py)}).",
                f"Synchronize response envelope key reads in {PYTHON_RUNTIME_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )

        exp_err_req = set(contract_env["err_payload_fields"]["required"])
        exp_err_opt = set(contract_env["err_payload_fields"]["optional"])
        exp_err_all = exp_err_req | exp_err_opt
        java_err_req = set(java_env["err_payload_fields"]["required"])
        java_err_opt = set(java_env["err_payload_fields"]["optional"])
        if java_err_req != exp_err_req or java_err_opt != exp_err_opt:
            _fail(
                "BRIDGE_ENVELOPE_FIELDS_MISMATCH",
                "envelope_fields.err_payload_fields.java",
                f"Java sendRpcError err payload keys differ from contract "
                f"(java required={sorted(java_err_req)}, optional={sorted(java_err_opt)}; "
                f"contract required={sorted(exp_err_req)}, optional={sorted(exp_err_opt)}).",
                f"Synchronize err payload keys in {PYTHON_HOST_MANAGER_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
        py_err_keys = set(py_env["err_payload_fields"])
        if py_err_keys != exp_err_all:
            _fail(
                "BRIDGE_ENVELOPE_FIELDS_MISMATCH",
                "envelope_fields.err_payload_fields.python",
                f"Python request() err payload key reads differ from contract "
                f"(missing={sorted(exp_err_all - py_err_keys)}, "
                f"extra={sorted(py_err_keys - exp_err_all)}).",
                f"Synchronize err payload key reads in {PYTHON_RUNTIME_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )

    # 8. Typed exception fields (Java encodeExceptionFields)
    contract_exc = contract.get("exception_fields")
    if contract_exc is None:
        _fail(
            "BRIDGE_CONTRACT_SECTION_MISSING",
            "exception_fields",
            "Current bridge wire contract is missing 'exception_fields'.",
            f"Upgrade {PYTHON_BRIDGE_CONTRACT_REL} to schema_version {BRIDGE_CONTRACT_SCHEMA_VERSION}.",
        )
    else:
        unclassified_exc = java_gw_facts.get("unclassified_exception_fields") or []
        if unclassified_exc:
            _fail(
                "BRIDGE_EXCEPTION_FIELDS_MISMATCH",
                "exception_fields.unclassified",
                "Java encodeExceptionFields contains unsupported instanceof/else/fields.put "
                f"constructs: {unclassified_exc}.",
                f"Use braced 'if (failure instanceof ...)' blocks with literal fields.put(...) "
                f"keys in {PYTHON_GATEWAY_SESSION_REL}.",
            )
        java_exc = java_gw_facts["exception_fields"]
        expected_exc_types = set(contract_exc.keys())
        actual_exc_types = set(java_exc.keys())
        if actual_exc_types != expected_exc_types:
            _fail(
                "BRIDGE_EXCEPTION_FIELDS_MISMATCH",
                "exception_fields",
                f"Java encodeExceptionFields exception classes differ from contract "
                f"(missing={sorted(expected_exc_types - actual_exc_types)}, "
                f"extra={sorted(actual_exc_types - expected_exc_types)}).",
                f"Synchronize encodeExceptionFields in {PYTHON_GATEWAY_SESSION_REL} "
                f"with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
        for exc_name, expected_keys in sorted(contract_exc.items()):
            if exc_name not in java_exc:
                continue
            actual_keys = java_exc[exc_name]
            if actual_keys != expected_keys:
                _fail(
                    "BRIDGE_EXCEPTION_FIELDS_MISMATCH",
                    f"exception_fields.{exc_name}",
                    f"Java encodeExceptionFields keys for {exc_name} differ from contract "
                    f"(missing={sorted(set(expected_keys) - set(actual_keys))}, "
                    f"extra={sorted(set(actual_keys) - set(expected_keys))}).",
                    f"Keep snake_case exception field mappings for {exc_name} in "
                    f"{PYTHON_GATEWAY_SESSION_REL} synchronized with {PYTHON_BRIDGE_CONTRACT_REL}.",
                )

    return violations


def check_bridge_wire_compatibility(
    baseline: dict[str, Any],
    current: dict[str, Any],
) -> list[CompatibilityViolation]:
    """Detect breaking bridge wire-protocol changes between baseline and current contracts."""
    violations: list[CompatibilityViolation] = []

    def _fail(code: str, symbol: str, message: str, remediation: str) -> None:
        violations.append(
            CompatibilityViolation(
                surface="bridge",
                code=code,
                symbol=symbol,
                message=message,
                remediation=remediation,
            )
        )

    # 0. Schema version cannot be downgraded
    b_schema = baseline["schema_version"]
    c_schema = current["schema_version"]
    if c_schema < b_schema:
        _fail(
            "BRIDGE_SCHEMA_VERSION_DOWNGRADED",
            "schema_version",
            f"Bridge wire contract schema_version was downgraded from {b_schema} to {c_schema}.",
            "Never downgrade schema_version; keep schema_version monotonically non-decreasing.",
        )

    # 1. Protocol version range cannot shrink
    b_proto = baseline["protocol"]
    c_proto = current["protocol"]
    if c_proto["min_version"] > b_proto["min_version"]:
        _fail(
            "BRIDGE_PROTOCOL_MIN_VERSION_RAISED",
            "protocol.min_version",
            f"Minimum protocol version was raised from {b_proto['min_version']} to {c_proto['min_version']}.",
            "Preserve backward compatibility with older protocol versions instead of raising min_version.",
        )
    if c_proto["max_version"] < b_proto["max_version"]:
        _fail(
            "BRIDGE_PROTOCOL_MAX_VERSION_LOWERED",
            "protocol.max_version",
            f"Maximum protocol version was lowered from {b_proto['max_version']} to {c_proto['max_version']}.",
            "Do not shrink the supported protocol version range.",
        )
    if c_proto["legacy_version"] != b_proto["legacy_version"]:
        _fail(
            "BRIDGE_PROTOCOL_LEGACY_VERSION_CHANGED",
            "protocol.legacy_version",
            f"Legacy protocol version changed from {b_proto['legacy_version']} to {c_proto['legacy_version']}.",
            "Keep PROTOCOL_VERSION unchanged for legacy worker/host compatibility.",
        )
    if c_proto["hello_ack_min_version"] > b_proto["hello_ack_min_version"]:
        _fail(
            "BRIDGE_PROTOCOL_HELLO_ACK_MIN_VERSION_RAISED",
            "protocol.hello_ack_min_version",
            f"HELLO_ACK minimum version was raised from {b_proto['hello_ack_min_version']} "
            f"to {c_proto['hello_ack_min_version']}.",
            "Keep PROTOCOL_VERSION_HELLO_ACK backward compatible with existing v3 workers.",
        )

    # 2. Wire tags cannot be removed or renamed
    c_tags = set(current["reserved_wire_tags"])
    for tag in baseline["reserved_wire_tags"]:
        if tag not in c_tags:
            _fail(
                "BRIDGE_WIRE_TAG_REMOVED",
                f"reserved_wire_tags.{tag}",
                f"Reserved wire tag '{tag}' was removed or renamed.",
                "Never remove or rename existing wire tags; add new tags additively instead.",
            )

    # 3. Capabilities cannot be removed or renamed
    c_caps = set(current["capabilities"])
    for cap in baseline["capabilities"]:
        if cap not in c_caps:
            _fail(
                "BRIDGE_CAPABILITY_REMOVED",
                f"capabilities.{cap}",
                f"Bridge capability '{cap}' was removed or renamed.",
                "Keep existing capability identifiers stable so already-published wheels continue to negotiate.",
            )

    # 4. Handshake fields cannot be removed or renamed
    b_hs = baseline["handshake"]
    c_hs = current["handshake"]
    for field_name in ("hello_fields", "sync_table_fields"):
        c_set = set(c_hs[field_name])
        for key in b_hs[field_name]:
            if key not in c_set:
                _fail(
                    "BRIDGE_HANDSHAKE_FIELD_REMOVED",
                    f"handshake.{field_name}.{key}",
                    f"Handshake field '{key}' was removed from {field_name}.",
                    "Preserve existing handshake frame fields for cross-version compatibility.",
                )

    b_ack_req = set(b_hs["hello_ack_fields"]["required"])
    b_ack_opt = set(b_hs["hello_ack_fields"]["optional"])
    c_ack_req = set(c_hs["hello_ack_fields"]["required"])
    c_ack_opt = set(c_hs["hello_ack_fields"]["optional"])
    c_ack_all = c_ack_req | c_ack_opt
    for key in sorted(b_ack_req):
        if key not in c_ack_req:
            _fail(
                "BRIDGE_HANDSHAKE_FIELD_REMOVED",
                f"handshake.hello_ack_fields.{key}",
                f"Required HELLO_ACK field '{key}' was removed or weakened.",
                "Keep all required HELLO_ACK fields present.",
            )
    for key in sorted(b_ack_opt):
        if key not in c_ack_all:
            _fail(
                "BRIDGE_HANDSHAKE_FIELD_REMOVED",
                f"handshake.hello_ack_fields.{key}",
                f"Optional HELLO_ACK field '{key}' was removed or renamed.",
                "Preserve existing optional HELLO_ACK fields.",
            )
    for key in sorted(c_ack_req - b_ack_req):
        _fail(
            "BRIDGE_HANDSHAKE_REQUIRED_FIELD_ADDED",
            f"handshake.hello_ack_fields.{key}",
            f"New required HELLO_ACK field '{key}' breaks compatibility with older hosts.",
            "Add new HELLO_ACK fields under handshake.hello_ack_fields.optional instead.",
        )

    # 5. Synthetic overloads & payload fields
    b_ovls = baseline["synthetic_overloads"]
    c_ovls = current["synthetic_overloads"]
    for owner, b_members in sorted(b_ovls.items()):
        c_members = c_ovls.get(owner)
        if c_members is None:
            _fail(
                "BRIDGE_SYNTHETIC_OVERLOAD_REMOVED",
                owner,
                f"Synthetic overload owner '{owner}' was removed.",
                "Keep existing synthetic overload handlers for backward compatibility.",
            )
            continue
        for member, b_spec in sorted(b_members.items()):
            sym = f"{owner}#{member}"
            c_spec = c_members.get(member)
            if c_spec is None:
                _fail(
                    "BRIDGE_SYNTHETIC_OVERLOAD_REMOVED",
                    sym,
                    f"Synthetic overload '{sym}' was removed or renamed.",
                    "Preserve existing synthetic overload names on the Java gateway.",
                )
                continue
            c_arities = set(c_spec["arities"])
            for arity in b_spec["arities"]:
                if arity not in c_arities:
                    _fail(
                        "BRIDGE_SYNTHETIC_OVERLOAD_ARITY_REMOVED",
                        sym,
                        f"Supported arity {arity} was removed from synthetic overload '{sym}'.",
                        "Keep existing synthetic overload arities supported.",
                    )
            if b_spec.get("capability") and c_spec.get("capability") != b_spec.get("capability"):
                _fail(
                    "BRIDGE_SYNTHETIC_OVERLOAD_CAPABILITY_CHANGED",
                    sym,
                    f"Capability gate for '{sym}' changed from {b_spec.get('capability')!r} "
                    f"to {c_spec.get('capability')!r}.",
                    "Keep the capability identifier for existing synthetic overloads stable.",
                )

            b_req = set(b_spec["payload_fields"]["required"])
            b_opt = set(b_spec["payload_fields"]["optional"])
            c_req = set(c_spec["payload_fields"]["required"])
            c_opt = set(c_spec["payload_fields"]["optional"])
            c_all = c_req | c_opt
            for field in sorted(b_req | b_opt):
                if field not in c_all:
                    _fail(
                        "BRIDGE_PAYLOAD_FIELD_REMOVED",
                        f"{sym}.{field}",
                        f"Payload field '{field}' was removed or renamed on '{sym}'.",
                        "Preserve existing synthetic overload payload keys; add new keys as optional.",
                    )
            for field in sorted(c_req - b_req):
                _fail(
                    "BRIDGE_PAYLOAD_REQUIRED_FIELD_ADDED",
                    f"{sym}.{field}",
                    f"Payload field '{field}' was newly marked required on '{sym}', "
                    "which breaks older Python wheels that do not send it.",
                    "Add new payload fields as optional with a default on the Java gateway.",
                )

    # 6. Runtime frames (skipped when comparing against historical schema_version 1 baselines)
    b_frames = baseline.get("runtime_frames")
    if b_frames is not None:
        c_frames = current.get("runtime_frames")
        if c_frames is None:
            _fail(
                "BRIDGE_RUNTIME_FRAME_REMOVED",
                "runtime_frames",
                "The 'runtime_frames' contract section was removed.",
                "Do not downgrade or drop runtime_frames from the bridge wire contract.",
            )
        else:
            for frame_name, b_spec in sorted(b_frames.items()):
                c_spec = c_frames.get(frame_name)
                if c_spec is None:
                    _fail(
                        "BRIDGE_RUNTIME_FRAME_REMOVED",
                        f"runtime_frames.{frame_name}",
                        f"Runtime wire frame '{frame_name}' was removed or renamed.",
                        "Preserve existing runtime wire frames for cross-version compatibility.",
                    )
                    continue
                if c_spec["direction"] != b_spec["direction"]:
                    _fail(
                        "BRIDGE_RUNTIME_FRAME_DIRECTION_CHANGED",
                        f"runtime_frames.{frame_name}",
                        f"Direction of runtime frame '{frame_name}' changed from "
                        f"{b_spec['direction']!r} to {c_spec['direction']!r}.",
                        "Keep existing runtime frame directions stable.",
                    )
                c_sides = set(c_spec["sides"])
                for side in b_spec["sides"]:
                    if side not in c_sides:
                        _fail(
                            "BRIDGE_RUNTIME_FRAME_SIDE_REMOVED",
                            f"runtime_frames.{frame_name}.{side}",
                            f"Support for runtime frame '{frame_name}' on side '{side}' was removed.",
                            "Keep existing runtime frame handlers active on both sides.",
                        )
                b_req = set(b_spec["fields"]["required"])
                b_opt = set(b_spec["fields"]["optional"])
                c_req = set(c_spec["fields"]["required"])
                c_opt = set(c_spec["fields"]["optional"])
                c_all = c_req | c_opt
                for field in sorted(b_req):
                    if field not in c_req:
                        _fail(
                            "BRIDGE_RUNTIME_FRAME_FIELD_REMOVED",
                            f"runtime_frames.{frame_name}.{field}",
                            f"Required field '{field}' on runtime frame '{frame_name}' was removed or weakened.",
                            "Keep all required fields present on existing runtime frames.",
                        )
                for field in sorted(b_opt):
                    if field not in c_all:
                        _fail(
                            "BRIDGE_RUNTIME_FRAME_FIELD_REMOVED",
                            f"runtime_frames.{frame_name}.{field}",
                            f"Optional field '{field}' on runtime frame '{frame_name}' was removed or renamed.",
                            "Preserve existing optional runtime frame fields.",
                        )
                for field in sorted(c_req - b_req):
                    _fail(
                        "BRIDGE_RUNTIME_FRAME_REQUIRED_FIELD_ADDED",
                        f"runtime_frames.{frame_name}.{field}",
                        f"Field '{field}' was newly marked required on runtime frame '{frame_name}', "
                        "which breaks older peers that do not send it.",
                        "Add new runtime frame fields under fields.optional with backward-compatible defaults.",
                    )

    # 7. Envelope fields (skipped when comparing against historical schema_version 1 baselines)
    b_env = baseline.get("envelope_fields")
    if b_env is not None:
        c_env = current.get("envelope_fields")
        if c_env is None:
            _fail(
                "BRIDGE_ENVELOPE_FIELD_REMOVED",
                "envelope_fields",
                "The 'envelope_fields' contract section was removed.",
                "Do not downgrade or drop envelope_fields from the bridge wire contract.",
            )
        else:
            for dir_key in ("python_to_host", "host_to_python"):
                c_keys = set(c_env[dir_key])
                for key in b_env[dir_key]:
                    if key not in c_keys:
                        _fail(
                            "BRIDGE_ENVELOPE_FIELD_REMOVED",
                            f"envelope_fields.{dir_key}.{key}",
                            f"Cross-frame envelope key '{key}' was removed from {dir_key}.",
                            "Keep existing cross-frame envelope keys stable.",
                        )
            b_err_req = set(b_env["err_payload_fields"]["required"])
            b_err_opt = set(b_env["err_payload_fields"]["optional"])
            c_err_req = set(c_env["err_payload_fields"]["required"])
            c_err_opt = set(c_env["err_payload_fields"]["optional"])
            c_err_all = c_err_req | c_err_opt
            for key in sorted(b_err_req):
                if key not in c_err_req:
                    _fail(
                        "BRIDGE_ENVELOPE_FIELD_REMOVED",
                        f"envelope_fields.err_payload_fields.{key}",
                        f"Required error payload field '{key}' was removed or weakened.",
                        "Keep all required error payload fields present.",
                    )
            for key in sorted(b_err_opt):
                if key not in c_err_all:
                    _fail(
                        "BRIDGE_ENVELOPE_FIELD_REMOVED",
                        f"envelope_fields.err_payload_fields.{key}",
                        f"Optional error payload field '{key}' was removed or renamed.",
                        "Preserve existing optional error payload fields.",
                    )
            for key in sorted(c_err_req - b_err_req):
                _fail(
                    "BRIDGE_ENVELOPE_REQUIRED_FIELD_ADDED",
                    f"envelope_fields.err_payload_fields.{key}",
                    f"Error payload field '{key}' was newly marked required.",
                    "Add new error payload fields under err_payload_fields.optional instead.",
                )

    # 8. Typed exception fields (skipped when comparing against historical schema_version 1 baselines)
    b_exc = baseline.get("exception_fields")
    if b_exc is not None:
        c_exc = current.get("exception_fields")
        if c_exc is None:
            _fail(
                "BRIDGE_EXCEPTION_TYPE_REMOVED",
                "exception_fields",
                "The 'exception_fields' contract section was removed.",
                "Do not downgrade or drop exception_fields from the bridge wire contract.",
            )
        else:
            for exc_name, b_keys in sorted(b_exc.items()):
                c_keys = c_exc.get(exc_name)
                if c_keys is None:
                    _fail(
                        "BRIDGE_EXCEPTION_TYPE_REMOVED",
                        f"exception_fields.{exc_name}",
                        f"Typed exception '{exc_name}' was removed from exception_fields.",
                        "Preserve existing typed exception field serializers for Python plugins.",
                    )
                    continue
                c_key_set = set(c_keys)
                for key in b_keys:
                    if key not in c_key_set:
                        _fail(
                            "BRIDGE_EXCEPTION_FIELD_REMOVED",
                            f"exception_fields.{exc_name}.{key}",
                            f"Typed exception field '{key}' was removed or renamed on '{exc_name}'.",
                            "Keep existing snake_case exception field keys stable; add new keys additively.",
                        )

    return violations
