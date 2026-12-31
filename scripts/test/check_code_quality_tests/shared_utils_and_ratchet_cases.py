"""Code quality self-test cases."""

from __future__ import annotations

from pathlib import Path

from check_code_quality_tests.common import (
    run,
    write,
)


def case_validation_guardrail_ratchet_enforces_host_mapping_reflection_and_timers(
    root: Path,
) -> None:
    rel_path = "validation/sample-probe/src/dev/turboism/validation/sample/SampleProbe.java"
    write(
        root,
        rel_path,
        "package dev.turboism.validation.sample;\n"
        "public final class SampleProbe {\n"
        '    static final String OWNER = "com.live2d.cubism.doc.webSocket.y";\n'
        "    void probe() throws Exception {\n"
        '        Class.forName(OWNER).getDeclaredField("a");\n'
        "        Thread.sleep(50L);\n"
        "    }\n"
        "}\n",
    )

    # Without a validation allowlist entry, all three guardrails must fail closed.
    for rule in ("host-mapping-externalization", "adapter-reflection-guardrail", "no-timers"):
        res = run(root, rule)
        assert res.returncode == 1, (
            f"{rule} must reject unallowlisted validation/ hit:\n{res.stdout}"
        )
        assert rel_path in res.stdout, f"{rule} output must mention {rel_path}:\n{res.stdout}"

    # With exact maxOccurrences in validation-guardrail-allowlist.json, all three pass.
    # Both the obfuscated class literal and getDeclaredField("a") count as hostMapping hits.
    allowlist_path = "scripts/test/validation-guardrail-allowlist.json"
    write(
        root,
        allowlist_path,
        '{"schemaVersion": 1, '
        '"hostMapping": {"' + rel_path + '": {"maxOccurrences": 2, "rationale": "seeded"}}, '
        '"reflection": {"' + rel_path + '": {"maxOccurrences": 2, "rationale": "seeded"}}, '
        '"timers": {"' + rel_path + '": {"maxOccurrences": 1, "rationale": "seeded"}}, '
        '"obfuscatedClasses": {}}\n',
    )
    for rule in ("host-mapping-externalization", "adapter-reflection-guardrail", "no-timers"):
        res = run(root, rule)
        assert res.returncode == 0, f"{rule} must pass with exact validation ratchet:\n{res.stdout}"

    # Exceeding the ceiling must fail.
    write(
        root,
        rel_path,
        "package dev.turboism.validation.sample;\n"
        "public final class SampleProbe {\n"
        '    static final String OWNER_A = "com.live2d.cubism.doc.webSocket.y";\n'
        '    static final String OWNER_B = "com.live2d.cubism.doc.webSocket.z";\n'
        "    void probe() throws Exception {\n"
        '        Class.forName(OWNER_A).getDeclaredField("a");\n'
        "        Thread.sleep(50L);\n"
        "    }\n"
        "}\n",
    )
    exceeded = run(root, "host-mapping-externalization")
    assert exceeded.returncode == 1, f"exceeding validation ceiling must fail:\n{exceeded.stdout}"

    # Underutilized ceiling (stale maxOccurrences) must fail so the ratchet tightens.
    write(
        root,
        rel_path,
        "package dev.turboism.validation.sample;\n"
        "public final class SampleProbe {\n"
        '    static final String OWNER = "com.live2d.cubism.doc.webSocket.y";\n'
        "    void probe() throws Exception {\n"
        "        Class.forName(OWNER);\n"
        "        Thread.sleep(50L);\n"
        "    }\n"
        "}\n",
    )
    stale_ceiling = run(root, "adapter-reflection-guardrail")
    assert stale_ceiling.returncode == 1, (
        f"underutilized validation ceiling must fail:\n{stale_ceiling.stdout}"
    )

    # Zero hits on an allowlisted file (stale entry) must fail.
    write(
        root,
        rel_path,
        "package dev.turboism.validation.sample;\n"
        "public final class SampleProbe {\n"
        "    void probe() {}\n"
        "}\n",
    )
    stale_entry = run(root, "no-timers")
    assert stale_entry.returncode == 1, (
        f"stale zero-hit validation allowlist entry must fail:\n{stale_entry.stdout}"
    )
