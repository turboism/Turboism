#!/usr/bin/env python3
"""Python body for the SDK API baseline shell selftest."""

from __future__ import annotations

import argparse
import json
import re
import subprocess
from pathlib import Path

from sdk_api_baseline_selftest_fixtures import compile_fixture


COMMIT = "0123456789abcdef0123456789abcdef01234567"
VARIANTS = (
    "baseline",
    "additive",
    "reordered-fields",
    "changed-constant",
    "changed-default",
    "changed-descriptor",
    "forbidden",
    "incubating",
)


def main() -> None:
    args = parse_args()
    for variant in VARIANTS:
        compile_fixture(args.tmp, variant)
    verify_deterministic_dump(args)
    verify_current_surface(args)
    verify_incubating_exclusion(args)
    baseline = capture_baseline(args)
    verify_compatibility(args, baseline)
    verify_failures(args, baseline)
    verify_boolean_metadata(args, baseline)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser()
    parser.add_argument("--tool", type=Path, required=True)
    parser.add_argument("--tmp", type=Path, required=True)
    return parser.parse_args()


def run(tool: Path, *arguments: str) -> subprocess.CompletedProcess[str]:
    return subprocess.run(["python3", str(tool), *arguments], text=True, check=True)


def run_failure(tool: Path, *arguments: str) -> str:
    result = subprocess.run(["python3", str(tool), *arguments], text=True, capture_output=True)
    if result.returncode == 0:
        fail(f"command unexpectedly passed: {' '.join(arguments)}")
    return result.stdout + result.stderr


def verify_deterministic_dump(args: argparse.Namespace) -> None:
    baseline = args.tmp / "baseline" / "sdk.jar"
    first, second = args.tmp / "dump-a.txt", args.tmp / "dump-b.txt"
    run(args.tool, "dump", "--input", str(baseline), "--output", str(first))
    run(args.tool, "dump", "--input", str(baseline), "--output", str(second))
    if first.read_bytes() != second.read_bytes():
        fail("canonical dump is not deterministic")
    assert_dump_features(first.read_text(encoding="utf-8"))


def assert_dump_features(dump: str) -> None:
    checks = (
        (r"^sdk-api-schema\t1$", "schema header missing"),
        (r"annotation-default:value:", "annotation defaults missing"),
        (r"^package\tname=sample/api\tannotations=list:[1-9]", "package annotations missing"),
        (r"constant=string:6:", "String ConstantValue encoding missing"),
        (r"permitted=", "sealed permitted subclasses missing"),
    )
    for pattern, message in checks:
        if not re.search(pattern, dump, re.MULTILINE):
            fail(message)


def verify_current_surface(args: argparse.Namespace) -> None:
    current, generated = args.tmp / "current.txt", args.tmp / "generated.txt"
    original = b"sdk-api-schema\t1\nmethod\tname=before\n"
    current.write_bytes(original)
    generated.write_bytes(original)
    arguments = ("verify-current", "--input", str(generated), "--current", str(current))
    run(args.tool, *arguments)
    generated.write_bytes(original.replace(b"name=before", b"name=after"))
    output = run_failure(args.tool, *arguments)
    for fragment in (
        "--- sdk/api-contracts/current.txt",
        "+++ build/reports/sdk-api/current.txt",
        "@@",
        "-method\tname=before",
        "+method\tname=after",
        "./gradlew updateSdkApiCurrent",
    ):
        if fragment not in output:
            fail(f"current surface mismatch diagnostic missing {fragment!r}")
    if current.read_bytes() != original:
        fail("current surface check refreshed the reviewed file")
    verify_plugin_consumer_guard(args)


def verify_plugin_consumer_guard(args: argparse.Namespace) -> None:
    # A public type may not join the surface without a first-party plugin consumer,
    # and a nested type never counts as its own type.
    surface = args.tmp / "guard-surface.txt"
    surface.write_text(
        "sdk-api-schema\t1\n"
        "class\tname=dev/sdk/Consumed\tflags=public\n"
        "class\tname=dev/sdk/SharedConsumed\tflags=public\n"
        "class\tname=dev/sdk/Unconsumed\tflags=public\n"
        "class\tname=dev/sdk/Unconsumed$Nested\tflags=public\n"
        "class\tname=dev/sdk/CommentedOut\tflags=public\n"
        "class\tname=dev/sdk/BlockCommentedOut\tflags=public\n"
        "class\tname=dev/sdk/StringOnly\tflags=public\n",
        encoding="utf-8",
    )
    plugins = args.tmp / "guard-plugins"
    source = plugins / "demo" / "src" / "main" / "java" / "Demo.java"
    source.parent.mkdir(parents=True, exist_ok=True)
    # A type named only in a comment or a string literal never links the type.
    source.write_text(
        "final class Demo { Consumed consumed; }\n"
        "// CommentedOut is mentioned in prose only.\n"
        "/* BlockCommentedOut is mentioned in a block comment. */\n"
        'final class Names { static final String TEXT = "StringOnly"; }\n',
        encoding="utf-8",
    )
    shared_source = plugins / "shared" / "common" / "src" / "main" / "java" / "Shared.java"
    shared_source.parent.mkdir(parents=True, exist_ok=True)
    shared_source.write_text("final class Shared { SharedConsumed consumed; }\n", encoding="utf-8")
    allow_list = args.tmp / "guard-list.txt"
    allow_list.write_text(
        "# reviewed entries\ndev.sdk.Unconsumed\ndev.sdk.CommentedOut\n"
        "dev.sdk.BlockCommentedOut\ndev.sdk.StringOnly\n",
        encoding="utf-8",
    )
    arguments = (
        "--input",
        str(surface),
        "--current",
        str(surface),
        "--plugins",
        str(plugins),
        "--no-consumer-list",
        str(allow_list),
    )
    run(args.tool, "verify-current", *arguments)
    surface.write_text(
        surface.read_text(encoding="utf-8") + "class\tname=dev/sdk/Newcomer\tflags=public\n",
        encoding="utf-8",
    )
    output = run_failure(args.tool, "verify-current", *arguments)
    if "dev.sdk.Newcomer has no first-party plugin consumer" not in output:
        fail("plugin-consumer guard accepted a public type without a plugin consumer")
    if "dev.sdk.Consumed" in output or "dev.sdk.SharedConsumed" in output:
        fail("plugin-consumer guard reported a type a plugin source names")
    for mentioned in ("CommentedOut", "BlockCommentedOut", "StringOnly"):
        if mentioned in output:
            fail(f"plugin-consumer guard counted {mentioned} from a comment or string literal")


def verify_incubating_exclusion(args: argparse.Namespace) -> None:
    # The incubating variant adds only @Incubating declarations: an incubating
    # package, an incubating class with a nested class, and an incubating member
    # on a stable type. Its canonical dump must equal the baseline dump exactly.
    baseline_dump, incubating_dump = args.tmp / "incubating-base.txt", args.tmp / "incubating.txt"
    run(
        args.tool,
        "dump",
        "--input",
        str(args.tmp / "baseline" / "sdk.jar"),
        "--output",
        str(baseline_dump),
    )
    run(
        args.tool,
        "dump",
        "--input",
        str(args.tmp / "incubating" / "sdk.jar"),
        "--output",
        str(incubating_dump),
    )
    if baseline_dump.read_bytes() != incubating_dump.read_bytes():
        fail("@Incubating declarations leaked into the canonical dump")


def capture_baseline(args: argparse.Namespace) -> Path:
    baseline, output = args.tmp / "baseline" / "sdk.jar", args.tmp / "baseline.json"
    run(
        args.tool,
        "capture",
        "--input",
        str(baseline),
        "--role",
        "pre-phase",
        "--commit",
        COMMIT,
        "--output",
        str(output),
    )
    return output


def verify_compatibility(args: argparse.Namespace, baseline: Path) -> None:
    reference = args.tmp / "baseline" / "sdk.jar"
    for variant in ("baseline", "additive", "reordered-fields"):
        run(
            args.tool,
            "verify-compatible",
            "--input",
            str(args.tmp / variant / "sdk.jar"),
            "--reference-input",
            str(reference),
            "--baseline",
            str(baseline),
        )


def verify_failures(args: argparse.Namespace, baseline: Path) -> None:
    reference = args.tmp / "baseline" / "sdk.jar"
    assert_changed_constant(args, baseline, reference)
    for variant, command in failure_cases():
        output = run_failure(
            args.tool,
            command,
            "--input",
            str(args.tmp / variant / "sdk.jar"),
            "--reference-input",
            str(reference),
            "--baseline",
            str(baseline),
        )
        if not output:
            continue
    run_failure(
        args.tool,
        "verify-compatible",
        "--input",
        str(reference),
        "--reference-input",
        str(reference),
        "--baseline",
        str(args.tmp / "missing.json"),
    )
    malformed = args.tmp / "malformed.json"
    malformed.write_text('{"format":"wrong"}\n', encoding="utf-8")
    run_failure(
        args.tool,
        "verify-compatible",
        "--input",
        str(reference),
        "--reference-input",
        str(reference),
        "--baseline",
        str(malformed),
    )


def assert_changed_constant(args: argparse.Namespace, baseline: Path, reference: Path) -> None:
    output = run_failure(
        args.tool,
        "verify-compatible",
        "--input",
        str(args.tmp / "changed-constant" / "sdk.jar"),
        "--reference-input",
        str(reference),
        "--baseline",
        str(baseline),
    )
    if not re.search(r"removed|changed|incompatible", output):
        fail("changed constant failed without reviewable diagnostic")


def failure_cases() -> tuple[tuple[str, str], ...]:
    return (
        ("changed-default", "verify-compatible"),
        ("changed-descriptor", "verify-compatible"),
        ("additive", "verify-exact"),
        ("forbidden", "verify-compatible"),
    )


def verify_boolean_metadata(args: argparse.Namespace, baseline: Path) -> None:
    write_boolean_mutations(args.tmp, baseline)
    reference = args.tmp / "baseline" / "sdk.jar"
    for mutation in sorted(args.tmp.glob("baseline-*-bool.json")):
        output = run_failure(
            args.tool,
            "verify-compatible",
            "--input",
            str(reference),
            "--reference-input",
            str(reference),
            "--baseline",
            str(mutation),
        )
        if "sdk api baseline:" not in output.lower():
            fail(f"boolean metadata did not produce baseline diagnostic: {mutation.name}")


def write_boolean_mutations(tmp: Path, baseline: Path) -> None:
    source = json.loads(baseline.read_text(encoding="utf-8"))
    for name, path in boolean_paths().items():
        value = json.loads(json.dumps(source))
        target = value
        for key in path[:-1]:
            target = target[key]
        target[path[-1]] = True
        (tmp / f"{name}.json").write_text(json.dumps(value) + "\n", encoding="utf-8")


def boolean_paths() -> dict[str, tuple[str, ...]]:
    return {
        "baseline-schema-bool": ("schemaVersion",),
        "baseline-generator-bool": ("generatorVersion",),
        "baseline-line-count-bool": ("canonicalDump", "lineCount"),
        "baseline-artifact-size-bool": ("artifact", "size"),
    }


def fail(message: str) -> None:
    raise SystemExit(f"SDK API baseline selftest: {message}")


if __name__ == "__main__":
    main()
