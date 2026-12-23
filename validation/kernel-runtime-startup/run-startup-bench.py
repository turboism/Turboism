#!/usr/bin/env python3
"""Headless JVM cold-start benchmark for kernel-runtime-startup-time.

Measures KernelRuntime + LocalPluginRuntime plugin-loading initialization latency in
milliseconds (ms) across fresh headless JVM processes without requiring a Cubism
Editor GUI host.

Usage:
  python3 validation/kernel-runtime-startup/run-startup-bench.py \
      --warmup 1 --iterations 5 --plugins 3
"""

import argparse
import json
import math
import os
import shutil
import statistics
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
HARNESS_SOURCE = Path(__file__).with_name("KernelRuntimeStartupBench.java")
HARNESS_CLASS = "dev.turboism.validation.startup.KernelRuntimeStartupBench"
REPORT_FORMAT = "turboism.kernel-runtime.startup-benchmark"
METRIC_ID = "kernel-runtime-startup-time"
CLASSPATH_MARKER = "KERNEL_STARTUP_BENCH_CP="


def resolve_java_bin(java_home: str | None, tool: str) -> str:
    if java_home:
        candidate = Path(java_home) / "bin" / tool
        if candidate.is_file():
            return str(candidate)
    env_home = os.environ.get("JAVA_HOME")
    if env_home:
        candidate = Path(env_home) / "bin" / tool
        if candidate.is_file():
            return str(candidate)
    resolved = shutil.which(tool)
    if resolved:
        return resolved
    raise FileNotFoundError(f"Unable to locate {tool!r} on PATH or JAVA_HOME")


def resolve_runtime_classpath(
    java_home: str | None,
    gradle_init_script: str | None,
    offline: bool,
) -> str:
    """Builds :runtime:jar and resolves its production runtime classpath via Gradle."""
    with tempfile.NamedTemporaryFile(
        mode="w",
        prefix="kernel-startup-cp-",
        suffix=".gradle",
        delete=False,
        encoding="utf-8",
    ) as init_file:
        init_file.write(
            f"""
gradle.projectsEvaluated {{
    def rt = rootProject.findProject(':runtime')
    if (rt != null && rt.tasks.findByName('printKernelStartupBenchClasspath') == null) {{
        rt.tasks.register('printKernelStartupBenchClasspath') {{
            dependsOn rt.tasks.named('jar')
            doLast {{
                def jarFile = rt.tasks.named('jar').get().archiveFile.get().asFile
                def cp = [jarFile.absolutePath] + rt.configurations.runtimeClasspath.files.collect {{ it.absolutePath }}
                println('{CLASSPATH_MARKER}' + cp.join(File.pathSeparator))
            }}
        }}
    }}
}}
"""
        )
        init_path = init_file.name

    try:
        gradlew = str(ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew"))
        cmd = [
            gradlew,
            "--no-daemon",
            "--console=plain",
            "-q",
            "-I",
            init_path,
        ]
        if gradle_init_script:
            cmd.extend(["-I", gradle_init_script])
        if offline:
            cmd.append("--offline")
        if java_home:
            cmd.append(f"-Porg.gradle.java.installations.paths={java_home}")
        cmd.append(":runtime:printKernelStartupBenchClasspath")

        env = os.environ.copy()
        if java_home:
            env["JAVA_HOME"] = java_home
        result = subprocess.run(
            cmd,
            cwd=ROOT,
            env=env,
            capture_output=True,
            text=True,
            check=False,
        )
        if result.returncode != 0:
            raise RuntimeError(
                "Failed to resolve :runtime classpath via Gradle:\n"
                f"{result.stdout}\n{result.stderr}"
            )
        for line in result.stdout.splitlines():
            if line.startswith(CLASSPATH_MARKER):
                cp = line[len(CLASSPATH_MARKER) :].strip()
                if cp:
                    return cp
        raise RuntimeError(
            "Gradle completed without emitting runtime classpath marker.\n"
            f"stdout={result.stdout}\nstderr={result.stderr}"
        )
    finally:
        Path(init_path).unlink(missing_ok=True)


def percentile(values: list[float], pct: float) -> float:
    if not values:
        raise ValueError("values must not be empty")
    ordered = sorted(values)
    if len(ordered) == 1:
        return ordered[0]
    rank = (len(ordered) - 1) * (pct / 100.0)
    low = math.floor(rank)
    high = math.ceil(rank)
    if low == high:
        return ordered[low]
    weight = rank - low
    return ordered[low] * (1.0 - weight) + ordered[high] * weight


def summarize_iterations(
    measured: list[dict],
    warmup: int,
    plugins: int,
    heap_mb: int,
) -> dict:
    if not measured:
        raise ValueError("measured iterations must not be empty")
    totals = [float(item["totalInitMs"]) for item in measured]
    home_cfg = [float(item["homeAndConfigMs"]) for item in measured]
    services = [float(item["runtimeServicesMs"]) for item in measured]
    plugin_load = [float(item["pluginLoadMs"]) for item in measured]
    shutdown = [float(item["shutdownMs"]) for item in measured]

    return {
        "format": REPORT_FORMAT,
        "schemaVersion": 1,
        "metricId": METRIC_ID,
        "unit": "ms",
        "medianMs": round(statistics.median(totals), 3),
        "minMs": round(min(totals), 3),
        "maxMs": round(max(totals), 3),
        "meanMs": round(statistics.mean(totals), 3),
        "p95Ms": round(percentile(totals, 95.0), 3),
        "phaseMediansMs": {
            "homeAndConfigMs": round(statistics.median(home_cfg), 3),
            "runtimeServicesMs": round(statistics.median(services), 3),
            "pluginLoadMs": round(statistics.median(plugin_load), 3),
            "shutdownMs": round(statistics.median(shutdown), 3),
        },
        "config": {
            "warmupIterations": warmup,
            "measuredIterations": len(measured),
            "fixturePlugins": plugins,
            "heapMb": heap_mb,
            "headless": True,
        },
        "iterations": measured,
    }


def parse_single_iteration_output(stdout: str) -> dict:
    for line in reversed(stdout.splitlines()):
        stripped = line.strip()
        if stripped.startswith("{") and stripped.endswith("}"):
            return json.loads(stripped)
    raise RuntimeError(f"Benchmark process did not emit JSON summary line: {stdout!r}")


def run_benchmark(args: argparse.Namespace) -> dict:
    javac_bin = resolve_java_bin(args.java_home, "javac")
    java_bin = resolve_java_bin(args.java_home, "java")
    runtime_cp = (
        args.classpath
        if args.classpath
        else resolve_runtime_classpath(
            args.java_home, args.gradle_init_script, args.offline
        )
    )

    with tempfile.TemporaryDirectory(prefix="kernel-runtime-startup-") as work:
        work_dir = Path(work)
        classes_dir = work_dir / "classes"
        fixtures_dir = work_dir / "fixtures"
        classes_dir.mkdir()
        fixtures_dir.mkdir()

        subprocess.run(
            [
                javac_bin,
                "-cp",
                runtime_cp,
                "-d",
                str(classes_dir),
                str(HARNESS_SOURCE),
            ],
            check=True,
        )
        full_cp = f"{classes_dir}{os.pathsep}{runtime_cp}"

        subprocess.run(
            [
                java_bin,
                "-Djava.awt.headless=true",
                "-cp",
                full_cp,
                HARNESS_CLASS,
                "--build-fixtures",
                str(fixtures_dir),
                str(args.plugins),
            ],
            check=True,
        )
        fixture_jars = sorted(fixtures_dir.glob("*.jar"))

        measured: list[dict] = []
        total_runs = args.warmup + args.iterations
        for run_index in range(total_runs):
            is_warmup = run_index < args.warmup
            home_dir = work_dir / f"home-{run_index}"
            plugins_dir = home_dir / "plugins"
            plugins_dir.mkdir(parents=True)
            for jar in fixture_jars:
                shutil.copy2(jar, plugins_dir / jar.name)

            proc = subprocess.run(
                [
                    java_bin,
                    "-Djava.awt.headless=true",
                    "-Xms64m",
                    f"-Xmx{args.heap_mb}m",
                    "-cp",
                    full_cp,
                    HARNESS_CLASS,
                    "--run",
                    str(home_dir),
                    str(args.plugins),
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            if proc.returncode != 0:
                raise RuntimeError(
                    f"Cold-start iteration {run_index + 1}/{total_runs} failed "
                    f"(exit {proc.returncode}):\nstdout:\n{proc.stdout}\nstderr:\n{proc.stderr}"
                )
            sample = parse_single_iteration_output(proc.stdout)
            if not is_warmup:
                measured.append(sample)

    return summarize_iterations(measured, args.warmup, args.plugins, args.heap_mb)


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--warmup",
        type=int,
        default=1,
        help="Number of unmeasured cold-start JVM warmup iterations (default: 1)",
    )
    parser.add_argument(
        "--iterations",
        type=int,
        default=5,
        help="Number of measured cold-start JVM iterations (default: 5)",
    )
    parser.add_argument(
        "--plugins",
        type=int,
        default=3,
        help="Number of deterministic synthetic fixture plugins to load (default: 3)",
    )
    parser.add_argument(
        "--heap-mb",
        type=int,
        default=256,
        help="Maximum JVM heap size in MiB for each cold-start invocation (default: 256)",
    )
    parser.add_argument(
        "--classpath",
        help="Optional pre-resolved :runtime classpath (skips Gradle resolution)",
    )
    parser.add_argument(
        "--java-home",
        help="Optional JDK 17+ home directory for Gradle and benchmark JVM invocations",
    )
    parser.add_argument(
        "--gradle-init-script",
        help="Optional Gradle init script passed via -I when resolving the runtime classpath",
    )
    parser.add_argument(
        "--offline",
        action="store_true",
        help="Pass --offline to Gradle when resolving the runtime classpath",
    )
    parser.add_argument(
        "--json-output",
        help="Optional path to write the structured JSON benchmark summary",
    )
    parser.add_argument(
        "--quiet",
        action="store_true",
        help="Print only the structured JSON summary to stdout",
    )
    return parser


def validate_args(parser: argparse.ArgumentParser, args: argparse.Namespace) -> None:
    if args.warmup < 0:
        parser.error("--warmup must be >= 0")
    if args.iterations < 1:
        parser.error("--iterations must be >= 1")
    if args.plugins < 0:
        parser.error("--plugins must be >= 0")
    if args.heap_mb < 64:
        parser.error("--heap-mb must be >= 64")


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    validate_args(parser, args)
    summary = run_benchmark(args)

    if args.json_output:
        output_path = Path(args.json_output).expanduser().resolve()
        output_path.parent.mkdir(parents=True, exist_ok=True)
        output_path.write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")

    if not args.quiet:
        phases = summary["phaseMediansMs"]
        print(
            f"{METRIC_ID}: median={summary['medianMs']:.3f} ms "
            f"(min={summary['minMs']:.3f}, max={summary['maxMs']:.3f}, "
            f"mean={summary['meanMs']:.3f}, p95={summary['p95Ms']:.3f}) "
            f"[homeAndConfig={phases['homeAndConfigMs']:.3f} ms, "
            f"runtimeServices={phases['runtimeServicesMs']:.3f} ms, "
            f"pluginLoad={phases['pluginLoadMs']:.3f} ms, "
            f"plugins={summary['config']['fixturePlugins']}, "
            f"iterations={summary['config']['measuredIterations']}]",
            file=sys.stderr,
        )
    print(json.dumps(summary, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
