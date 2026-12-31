#!/usr/bin/env python3
"""Strict offline admission gate for the exact Cubism 5.3.02 validation performance probe.

Stdlib-only (json/re/argparse/datetime). Validates the probe report, the
task-scoped diagnostics capture, the run envelope (run.properties), and the
rollback manifest, and correlates every evidence piece to one exact run
(run id, variant, scenario). Any missing, mismatched, or stale piece fails the
run closed; this tool never invents restoration evidence.

Usage:
  verify-cubism-performance-probe.py --variant on|off --run-id RUN_ID \
      --diagnostics DIAGNOSTICS.txt --run-properties RUN.properties \
      --rollback-manifest MANIFEST.json \
      [--report REPORT.json] --scenario camera|edit
  verify-cubism-performance-probe.py --self-test
"""

import argparse
import datetime as dt
import json
import os
import re
import sys
from collections.abc import Callable
from pathlib import Path
from typing import Any

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
_SCRIPTS_DIR = Path(__file__).resolve().parents[1]
if (_SCRIPTS_DIR / "turboism_dev").is_dir() and str(_SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(_SCRIPTS_DIR))

import reviewed_host_artifacts  # noqa: E402

try:
    from turboism_dev.json_io import read_json as _read_json  # noqa: E402
except ModuleNotFoundError:  # pragma: no cover - flat task directory staging

    def _read_json(
        path: Path | str,
        *,
        encoding: str = "utf-8",
        object_pairs_hook: Callable[[list[tuple[Any, Any]]], Any] | None = None,
    ) -> Any:
        with open(path, encoding=encoding) as source:
            return json.load(source, object_pairs_hook=object_pairs_hook)


CUBISM_VERSION = "5.3.02"
ARTIFACT_SHA256 = reviewed_host_artifacts.sha256(CUBISM_VERSION)
REPORT_FORMAT = "turboism.cubism.performance-probe"
ROLLBACK_FORMAT = "turboism.cubism.performance-probe-rollback"
SCHEMA_VERSION = 1

METRIC_NAMES = [
    "renderScene",
    "modelingPreRenderUpdate",
    "renderSystem",
    "sceneTraversal",
    "rendererDispatch",
    "updateModelInstances",
    "reinitModelInstanceExe",
]
P0_METRICS = METRIC_NAMES[:5]
P1_METRICS = METRIC_NAMES[5:]
METRIC_FIELDS = ("calls", "sampled", "totalNanos", "maxNanos")

OWNER_CLASSES = [
    "com.live2d.cubism.view.context.CEViewContext",
    "com.live2d.cubism.view.context.K",
    "com.live2d.graphics3d.rendering.e",
    "com.live2d.cubism.doc.model.CModelSource",
    "com.live2d.cubism.doc.model.CModel",
]

# owner, method, descriptor, report metric name — mirrors
# PerformanceProbeTargets.cubism5302().
SELECTORS = [
    (
        "com.live2d.cubism.view.context.CEViewContext",
        "renderScene_exe",
        "(Lcom/live2d/graphics3d/a;Lcom/live2d/type/CRect;Lcom/live2d/type/CRect;)V",
        "renderScene",
    ),
    (
        "com.live2d.cubism.view.context.K",
        "a",
        "(Lcom/live2d/graphics3d/a;)V",
        "modelingPreRenderUpdate",
    ),
    (
        "com.live2d.graphics3d.rendering.e",
        "b",
        "(Lcom/live2d/graphics3d/a;Lcom/live2d/type/CRect;ZZ)V",
        "renderSystem",
    ),
    (
        "com.live2d.graphics3d.rendering.e",
        "a",
        "(Lcom/live2d/graphics3d/entity/GEntity;ZZZLjava/util/ArrayList;)V",
        "sceneTraversal",
    ),
    (
        "com.live2d.graphics3d.rendering.e",
        "a",
        "(Lcom/live2d/graphics3d/component/AGRenderer;Lcom/live2d/graphics3d/a;Lcom/live2d/type/CRect;)V",
        "rendererDispatch",
    ),
    (
        "com.live2d.cubism.doc.model.CModelSource",
        "updateModelInstances",
        "()V",
        "updateModelInstances",
    ),
    (
        "com.live2d.cubism.doc.model.CModel",
        "reinitModelInstance_exe",
        "()V",
        "reinitModelInstanceExe",
    ),
]

IMAGE_SELECTORS = [
    (
        "com.live2d.graphics.CWritableImage$b",
        "a",
        "(Ljava/io/InputStream;Lcom/live2d/graphics/n;)Lcom/live2d/graphics/CWritableImage;",
        "imageDecode",
    ),
    (
        "com.live2d.graphics.CWritableImage",
        "writeImageAsPng",
        "(Ljava/io/OutputStream;)V",
        "pngEncode",
    ),
    ("com.live2d.graphics.CImageResource", "archive", "()V", "imageArchive"),
    (
        "com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas",
        "setupCacheImage$cubism",
        "(ZLcom/live2d/util/a/a;)V",
        "atlasRebuild",
    ),
    (
        "com.live2d.graphics3d.texture.GTexture2D",
        "redrawTexture",
        "(Lcom/live2d/graphics3d/a;)V",
        "textureRedraw",
    ),
]
IMAGE_METRICS = [selector[3] for selector in IMAGE_SELECTORS]
IMAGE_MEASUREMENT = {
    "timing": "sampled-inclusive-method-wall-time",
    "quantiles": "base2-bucket-upper-bound",
    "counts": "method-entries-including-failures",
    "gpuTime": "not-measured",
    "uploadBytes": "not-measured",
}
LATENCY_FIELDS = ("samples", "p50UpperBoundNanos", "p95UpperBoundNanos", "p99UpperBoundNanos")
STARTUP_TIMELINE_FIELDS = (
    "metricId",
    "preRuntimeMs",
    "hostObservedMs",
    "loadingWindowClosedMs",
    "complete",
)
STARTUP_METRIC_ID = "host-startup-time"

MIN_CAPTURE_MS = 5_000  # documented capture duration range (5-120 s)
MAX_CAPTURE_MS = 120_000
MIN_OVERLAP_MS = 1_000

INSTALL_DIAGNOSTIC = "Turboism validation performance probe installed"
FAILURE_DIAGNOSTICS = (
    "performance probe disabled safely",
    "performance probe cleanup failed",
    "performance probe report failed",
    "performance probe capture rejected",
)

RUN_ID = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
PROPERTY_LINE = re.compile(r"^([A-Za-z0-9_]+)=(.*)$")


class AdmissionError(Exception):
    """One concrete admission failure; message is the reason."""


def fail(reason):
    """Handle fail for reason."""
    raise AdmissionError(reason)


def load_json(path, label):
    """Load json."""
    try:
        return _read_json(path)
    except (OSError, ValueError) as error:
        fail(f"{label} {path} is not readable JSON: {error}")


def require_schema_int_one(value, label):
    """Require schema int one."""
    if not isinstance(value, int) or isinstance(value, bool) or value != 1:
        fail(f"{label} must be the integer 1, got {value!r}")


def require_positive_int(value, label):
    """Require positive int."""
    if not isinstance(value, int) or isinstance(value, bool) or value < 0:
        fail(f"{label} must be a non-negative integer, got {value!r}")


def parse_properties(path):
    """Parse properties."""
    result = {}
    with open(path, encoding="utf-8") as source:
        for line_number, raw in enumerate(source, start=1):
            line = raw.strip()
            if not line:
                continue
            match = PROPERTY_LINE.match(line)
            if not match:
                fail(f"run properties line {line_number} is malformed: {line!r}")
            key, value = match.group(1), match.group(2)
            if key in result:
                fail(f"run properties line {line_number} repeats key {key!r}")
            result[key] = value
    return result


def validate_run_properties(path, run_id, variant, scenario):
    """Validate and return the run envelope; every listed field is required."""
    try:
        properties = parse_properties(path)
    except OSError as error:
        fail(f"run properties {path} unreadable: {error}")
    expected = {
        "variant": variant,
        "scenario": scenario,
        "run_id": run_id,
    }
    for key, value in expected.items():
        actual = properties.get(key)
        if actual is None:
            fail(f"run properties is missing required field {key}")
        if actual != value:
            fail(f"run properties {key}={actual!r} does not match expected {value!r}")
    if "launch_epoch_ms" not in properties:
        fail("run properties is missing required field launch_epoch_ms")
    try:
        require_positive_int(int(properties["launch_epoch_ms"]), "run-properties launch_epoch_ms")
    except ValueError:
        fail(f"run-properties launch_epoch_ms is not an integer: {properties['launch_epoch_ms']!r}")
    for key in ("scenario_start_epoch_ms", "scenario_end_epoch_ms"):
        if key not in properties:
            fail(f"run properties is missing required field {key}")
        try:
            require_positive_int(int(properties[key]), f"run-properties {key}")
        except ValueError:
            fail(f"run-properties {key} is not an integer: {properties[key]!r}")
    scenario_start = int(properties["scenario_start_epoch_ms"])
    scenario_end = int(properties["scenario_end_epoch_ms"])
    launch = int(properties["launch_epoch_ms"])
    if scenario_end <= scenario_start:
        fail("run-properties scenario window must have end strictly after start")
    if launch > scenario_start:
        fail(
            f"run-properties scenario starts before launch: scenario_start={scenario_start} "
            f"< launch_epoch_ms={launch}"
        )
    return properties


def validate_diagnostics(path):
    """Validate diagnostics."""
    try:
        with open(path, encoding="utf-8") as source:
            text = source.read()
    except OSError as error:
        fail(f"diagnostics capture {path} unreadable: {error}")
    lowered = text.lower()
    if not lowered.strip():
        fail(f"diagnostics capture {path} is empty; probe install diagnostic was not observed")
    if INSTALL_DIAGNOSTIC.lower() not in lowered:
        fail(f"diagnostics capture {path} lacks required install diagnostic {INSTALL_DIAGNOSTIC!r}")
    for pattern in FAILURE_DIAGNOSTICS:
        if pattern.lower() in lowered:
            fail(f"diagnostics capture {path} contains failure diagnostic {pattern!r}")


def validate_rollback_manifest(path, run_id, variant, scenario):
    """Validate rollback manifest."""
    manifest = load_json(path, "rollback manifest")
    if manifest.get("format") != ROLLBACK_FORMAT:
        fail(f"rollback manifest format {manifest.get('format')!r} is not {ROLLBACK_FORMAT!r}")
    require_schema_int_one(manifest.get("schemaVersion"), "rollback manifest schemaVersion")
    if manifest.get("cubismVersion") != CUBISM_VERSION:
        fail(
            f"rollback manifest cubismVersion {manifest.get('cubismVersion')!r} != {CUBISM_VERSION!r}"
        )
    if manifest.get("artifactSha256") != ARTIFACT_SHA256:
        fail("rollback manifest artifactSha256 does not match the reviewed 5.3.02 artifact")
    expected = {
        "runId": run_id,
        "variant": variant,
        "scenario": scenario,
    }
    for key, value in expected.items():
        actual = manifest.get(key)
        if actual != value:
            fail(f"rollback manifest {key}={actual!r} does not match expected {value!r}")

    expected_selectors = SELECTORS + (IMAGE_SELECTORS if scenario == "images" else [])
    expected_owners = {selector[0] for selector in expected_selectors}
    owners = manifest.get("owners")
    if not isinstance(owners, list):
        fail("rollback manifest owners must be a list")
    if sorted(owners) != sorted(expected_owners):
        fail(
            f"rollback manifest owners {sorted(owners)} must equal the target owners "
            f"{sorted(expected_owners)}"
        )

    selectors = manifest.get("selectors")
    if not isinstance(selectors, list):
        fail("rollback manifest selectors must be a list")
    seen_selectors = []
    for entry in selectors:
        if not isinstance(entry, dict):
            fail("rollback manifest selector entry must be an object")
        key = (
            entry.get("owner"),
            entry.get("method"),
            entry.get("descriptor"),
            entry.get("metric"),
        )
        if key not in expected_selectors:
            fail(f"rollback manifest selector {key} is not an expected target selector")
        if key in seen_selectors:
            fail(f"rollback manifest selector {key} appears more than once")
        seen_selectors.append(key)
        require_schema_int_one(
            entry.get("matches"), f"rollback manifest selector {key} match count"
        )
    missing_selectors = [
        selector for selector in expected_selectors if selector not in seen_selectors
    ]
    if missing_selectors:
        fail(f"rollback manifest lacks selectors: {missing_selectors}")


def validate_report(path, scenario, run_properties):
    """Validate report."""
    report = load_json(path, "probe report")
    if report.get("format") != REPORT_FORMAT:
        fail(f"probe report format {report.get('format')!r} is not {REPORT_FORMAT!r}")
    images = scenario == "images"
    startup = scenario == "startup"
    expected_schema = 3 if startup else (2 if images else 1)
    if type(report.get("schemaVersion")) is not int or report["schemaVersion"] != expected_schema:
        fail(f"probe report schemaVersion must be the integer {expected_schema}")
    if images and report.get("measurement") != IMAGE_MEASUREMENT:
        fail(
            "image report must explicitly declare sampled method timings and unmeasured GPU/byte metrics"
        )
    if report.get("cubismVersion") != CUBISM_VERSION:
        fail(f"probe report cubismVersion {report.get('cubismVersion')!r} != {CUBISM_VERSION!r}")
    if report.get("artifactSha256") != ARTIFACT_SHA256:
        fail("probe report artifactSha256 does not match the reviewed 5.3.02 artifact")
    if report.get("scenario") != scenario:
        fail(
            f"probe report scenario {report.get('scenario')!r} does not match selected {scenario!r}"
        )

    capture = report.get("capture")
    if not isinstance(capture, dict):
        fail("probe report capture must be an object")
    start, end = capture.get("startEpochMs"), capture.get("endEpochMs")
    require_positive_int(start, "capture.startEpochMs")
    require_positive_int(end, "capture.endEpochMs")
    if start >= end:
        fail(f"capture window inverted or empty: {start} >= {end}")
    duration = end - start
    if duration < MIN_CAPTURE_MS or duration > MAX_CAPTURE_MS:
        fail(
            f"capture duration {duration} ms outside documented bounds "
            f"[{MIN_CAPTURE_MS}, {MAX_CAPTURE_MS}]"
        )
    require_positive_int(capture.get("dropped"), "capture.dropped")
    if capture.get("dropped") != 0:
        fail(f"capture dropped={capture.get('dropped')!r}; dropped samples are not admissible")
    require_positive_int(capture.get("failures"), "capture.failures")
    if capture.get("failures") != 0:
        fail(f"capture failures={capture.get('failures')!r}; failed capture is not admissible")

    written_at = report.get("writtenAt")
    try:
        # Python 3.10 fromisoformat rejects the Z suffix, so normalize it for CI and local runs.
        dt.datetime.fromisoformat(str(written_at).replace("Z", "+00:00"))
    except (TypeError, ValueError):
        fail(f"probe report writtenAt {written_at!r} is not ISO-8601")

    window_start = int(run_properties["scenario_start_epoch_ms"])
    window_end = int(run_properties["scenario_end_epoch_ms"])
    overlap = min(end, window_end) - max(start, window_start)
    if overlap < MIN_OVERLAP_MS:
        fail(
            f"capture window [{start}, {end}] does not overlap the scenario window "
            f"[{window_start}, {window_end}] by at least {MIN_OVERLAP_MS} ms"
        )

    metrics = report.get("metrics")
    if not isinstance(metrics, dict):
        fail("probe report metrics must be an object")
    expected_names = METRIC_NAMES + (IMAGE_METRICS if images else [])
    expected_fields = set(METRIC_FIELDS) | ({"latency"} if images else set())
    if sorted(metrics.keys()) != sorted(expected_names):
        fail(f"probe report metric set {sorted(metrics.keys())} != expected {expected_names}")
    for name, metric in metrics.items():
        if not isinstance(metric, dict) or set(metric.keys()) != expected_fields:
            fail(f"probe report metric {name} must have exactly fields {sorted(expected_fields)}")
        for field in METRIC_FIELDS:
            require_positive_int(metric[field], f"metrics.{name}.{field}")
        calls, sampled, total, maximum = (metric[field] for field in METRIC_FIELDS)
        if sampled > calls:
            fail(f"metrics.{name}.sampled={sampled} exceeds calls={calls}")
        if maximum > total:
            fail(f"metrics.{name}.maxNanos={maximum} exceeds totalNanos={total}")
        if sampled == 0 and (total != 0 or maximum != 0):
            fail(f"metrics.{name} has sampled=0 but nonzero totalNanos/maxNanos")
        if images:
            sample_every = {"sceneTraversal": 16, "rendererDispatch": 64}.get(name, 1)
            if sampled != (calls + sample_every - 1) // sample_every:
                fail(f"metrics.{name} sample count does not match the declared sampling rate")
            validate_latency(metric, name)
    if images and not any(metrics[name]["calls"] > 0 for name in IMAGE_METRICS):
        fail("image scenario recorded no image-pipeline work; capture is empty")
    if scenario == "camera":
        for name in P1_METRICS:
            if metrics[name]["calls"] != 0:
                fail(f"camera scenario recorded P1 calls for {name}; P1 must stay masked")
        for name in P0_METRICS:
            if metrics[name]["calls"] == 0:
                fail(f"camera scenario recorded zero calls for P0 metric {name}; capture is empty")
    if startup:
        validate_startup_timeline(report)


def validate_startup_timeline(report):
    """Validate startup timeline."""
    timeline = report.get("startupTimeline")
    if not isinstance(timeline, dict) or set(timeline.keys()) != set(STARTUP_TIMELINE_FIELDS):
        fail(f"probe report startupTimeline must have exactly fields {STARTUP_TIMELINE_FIELDS}")
    if timeline.get("metricId") != STARTUP_METRIC_ID:
        fail(
            f"startupTimeline.metricId must be {STARTUP_METRIC_ID!r}, got {timeline.get('metricId')!r}"
        )
    if timeline.get("complete") is not True:
        fail(f"startupTimeline.complete must be true, got {timeline.get('complete')!r}")
    pre_runtime = timeline.get("preRuntimeMs")
    host_observed = timeline.get("hostObservedMs")
    loading_closed = timeline.get("loadingWindowClosedMs")
    require_positive_int(pre_runtime, "startupTimeline.preRuntimeMs")
    require_positive_int(host_observed, "startupTimeline.hostObservedMs")
    require_positive_int(loading_closed, "startupTimeline.loadingWindowClosedMs")
    if pre_runtime > host_observed:
        fail(f"startupTimeline.preRuntimeMs={pre_runtime} exceeds hostObservedMs={host_observed}")
    if host_observed > loading_closed:
        fail(
            f"startupTimeline.hostObservedMs={host_observed} exceeds "
            f"loadingWindowClosedMs={loading_closed}"
        )


def validate_latency(metric, name):
    """Validate latency."""
    latency = metric.get("latency")
    if not isinstance(latency, dict) or set(latency) != set(LATENCY_FIELDS):
        fail(f"metrics.{name}.latency must have exactly fields {LATENCY_FIELDS}")
    for field in LATENCY_FIELDS:
        require_positive_int(latency[field], f"metrics.{name}.latency.{field}")
    if latency["samples"] != metric["sampled"]:
        fail(f"metrics.{name} has undrained or inconsistent latency samples")
    bounds = [latency[field] for field in LATENCY_FIELDS[1:]]
    max_bound = (1 << metric["maxNanos"].bit_length()) - 1
    if bounds != sorted(bounds) or any(value > max_bound for value in bounds):
        fail(
            f"metrics.{name} percentile bounds are not ordered or exceed the observed maximum bucket"
        )
    if any(value & (value + 1) for value in bounds):
        fail(f"metrics.{name} percentile bounds must be base-2 bucket upper bounds")
    if latency["samples"] == 0 and any(bounds):
        fail(f"metrics.{name} has latency bounds without samples")


def verify(arguments):
    """Handle verify for arguments."""
    if arguments.variant not in ("on", "off"):
        fail("--variant must be on or off")
    if arguments.scenario not in ("camera", "edit", "images", "startup"):
        fail("--scenario must be camera, edit, images or startup")
    if not isinstance(arguments.run_id, str) or not RUN_ID.match(arguments.run_id):
        fail(f"--run-id must match {RUN_ID.pattern}, got {arguments.run_id!r}")
    if not arguments.run_properties:
        fail("--run-properties is required")
    if not arguments.diagnostics:
        fail("--diagnostics is required")
    if not arguments.rollback_manifest:
        fail("--rollback-manifest is required")

    run_properties = validate_run_properties(
        arguments.run_properties,
        arguments.run_id,
        arguments.variant,
        arguments.scenario,
    )
    validate_diagnostics(arguments.diagnostics)
    validate_rollback_manifest(
        arguments.rollback_manifest,
        arguments.run_id,
        arguments.variant,
        arguments.scenario,
    )
    if arguments.variant == "on":
        if not arguments.report:
            fail("--report is required when --variant on")
        validate_report(arguments.report, arguments.scenario, run_properties)
    elif arguments.report:
        fail("--report must be absent when --variant off")


def _self_test_report(
    scenario="camera",
    failures=0,
    dropped=0,
    zero_p1=False,
    metric_set=None,
    duration_ms=35_000,
    start_ms=1_700_000_000_000,
):
    metrics = {
        name: {"calls": 100, "sampled": 100, "totalNanos": 0, "maxNanos": 0}
        for name in METRIC_NAMES
    }
    if zero_p1:
        for name in P1_METRICS:
            metrics[name] = {"calls": 0, "sampled": 0, "totalNanos": 0, "maxNanos": 0}
    if metric_set is not None:
        metrics = metric_set
    return {
        "format": REPORT_FORMAT,
        "schemaVersion": SCHEMA_VERSION,
        "cubismVersion": CUBISM_VERSION,
        "artifactSha256": ARTIFACT_SHA256,
        "scenario": scenario,
        "capture": {
            "startEpochMs": start_ms,
            "endEpochMs": start_ms + duration_ms,
            "dropped": dropped,
            "failures": failures,
        },
        "metrics": metrics,
        "writtenAt": "2026-08-02T12:00:00Z",
    }


def _self_test_manifest():
    return {
        "format": ROLLBACK_FORMAT,
        "schemaVersion": SCHEMA_VERSION,
        "cubismVersion": CUBISM_VERSION,
        "artifactSha256": ARTIFACT_SHA256,
        "runId": "run-01",
        "variant": "on",
        "scenario": "camera",
        "owners": OWNER_CLASSES,
        "selectors": [
            {
                "owner": owner,
                "method": method,
                "descriptor": descriptor,
                "metric": metric,
                "matches": 1,
            }
            for owner, method, descriptor, metric in SELECTORS
        ],
    }


def _self_test_run_properties_text(
    variant="on",
    scenario="camera",
    run_id="run-01",
    start_ms=1_699_999_000_000,
    end_ms=1_700_000_040_000,
    launch_ms=1_699_998_000_000,
):
    return (
        "\n".join(
            [
                f"variant={variant}",
                f"scenario={scenario}",
                f"run_id={run_id}",
                f"launch_epoch_ms={launch_ms}",
                f"scenario_start_epoch_ms={start_ms}",
                f"scenario_end_epoch_ms={end_ms}",
            ]
        )
        + "\n"
    )


def self_test():
    """Minimal runnable self-check: a valid evidence set passes; each corruption fails."""
    report = _self_test_report
    manifest = _self_test_manifest
    run_properties_text = _self_test_run_properties_text

    import tempfile

    with tempfile.TemporaryDirectory() as directory:
        report_path = os.path.join(directory, "report.json")
        manifest_path = os.path.join(directory, "manifest.json")
        diagnostics_path = os.path.join(directory, "diagnostics.txt")
        properties_path = os.path.join(directory, "run.properties")
        with open(report_path, "w", encoding="utf-8") as target:
            json.dump(report(zero_p1=True), target)
        with open(manifest_path, "w", encoding="utf-8") as target:
            json.dump(manifest(), target)
        with open(diagnostics_path, "w", encoding="utf-8") as target:
            target.write(INSTALL_DIAGNOSTIC + "\n")
        with open(properties_path, "w", encoding="utf-8") as target:
            target.write(run_properties_text())

        def args(**overrides):
            """Build an argparse.Namespace for self-test verification."""
            base = {
                "variant": "on",
                "scenario": "camera",
                "run_id": "run-01",
                "report": report_path,
                "run_properties": properties_path,
                "diagnostics": diagnostics_path,
                "rollback_manifest": manifest_path,
            }
            base.update(overrides)
            return argparse.Namespace(**base)

        verify(args())
        off_manifest = manifest()
        off_manifest["variant"] = "off"
        off_args = args(
            variant="off",
            report=None,
            run_properties=_write(
                directory, "run-off.properties", run_properties_text(variant="off")
            ),
            rollback_manifest=_write(directory, "manifest-off.json", off_manifest),
        )
        verify(off_args)
        corrupt = []
        cases = [
            ("report failures=1", {"report": _write(directory, "r1", report(failures=1))}),
            ("report dropped=1", {"report": _write(directory, "r2", report(dropped=1))}),
            (
                "report P1 calls for camera",
                {"report": _write(directory, "r3", report(zero_p1=False))},
            ),
            (
                "report empty P0",
                {
                    "report": _write(
                        directory,
                        "r4",
                        report(
                            metric_set={
                                name: {
                                    "calls": 0 if name in P0_METRICS else 100,
                                    "sampled": 0,
                                    "totalNanos": 0,
                                    "maxNanos": 0,
                                }
                                for name in METRIC_NAMES
                            }
                        ),
                    )
                },
            ),
            ("report wrong scenario", {"report": _write(directory, "r5", report(scenario="edit"))}),
            (
                "report wrong metric set",
                {
                    "report": _write(
                        directory,
                        "r7",
                        report(
                            metric_set={
                                "renderScene": {
                                    "calls": 1,
                                    "sampled": 1,
                                    "totalNanos": 0,
                                    "maxNanos": 0,
                                }
                            }
                        ),
                    )
                },
            ),
            (
                "report capture window inverted",
                {"report": _write(directory, "r8", report(duration_ms=-1))},
            ),
            (
                "report stale non-overlapping capture",
                {"report": _write(directory, "r9", report(start_ms=1_800_000_000_000))},
            ),
            (
                "run properties variant mismatch",
                {"run_properties": _write(directory, "p1", run_properties_text(variant="off"))},
            ),
            (
                "run properties missing scenario",
                {
                    "run_properties": _write(
                        directory, "p2", run_properties_text().replace("scenario=camera\n", "")
                    )
                },
            ),
            (
                "run properties inverted window",
                {
                    "run_properties": _write(
                        directory,
                        "p3",
                        run_properties_text(start_ms=1_700_000_040_000, end_ms=1_699_995_000_000),
                    )
                },
            ),
            (
                "manifest selector count 0",
                {
                    "rollback_manifest": _write(
                        directory, "m2", _manifest_selector_changed(manifest())
                    )
                },
            ),
            (
                "manifest stale run id",
                {
                    "rollback_manifest": _write(
                        directory, "m4", _manifest_run_id_changed(manifest())
                    )
                },
            ),
            (
                "missing rollback manifest",
                {"rollback_manifest": os.path.join(directory, "absent.json")},
            ),
            ("empty diagnostics", {"diagnostics": _write(directory, "d1", "")}),
            (
                "diagnostics with non-validation failure wording",
                {
                    "diagnostics": _write(
                        directory,
                        "d2",
                        INSTALL_DIAGNOSTIC
                        + "\n"
                        + "Turboism performance probe cleanup failed safely\n",
                    )
                },
            ),
            (
                "diagnostics with failure in mixed case",
                {
                    "diagnostics": _write(
                        directory,
                        "d3",
                        INSTALL_DIAGNOSTIC
                        + "\n"
                        + "Turboism PERFORMANCE Probe capture REJECTED safely\n",
                    )
                },
            ),
            (
                "report failures as string",
                {"report": _write(directory, "r10", report(failures="0"))},
            ),
            (
                "report sampled exceeds calls",
                {
                    "report": _write(
                        directory,
                        "r11",
                        report(
                            metric_set={
                                name: {"calls": 100, "sampled": 200, "totalNanos": 0, "maxNanos": 0}
                                for name in METRIC_NAMES
                            }
                        ),
                    )
                },
            ),
            (
                "report maxNanos exceeds totalNanos",
                {
                    "report": _write(
                        directory,
                        "r12",
                        report(
                            metric_set={
                                name: {"calls": 100, "sampled": 100, "totalNanos": 5, "maxNanos": 9}
                                for name in METRIC_NAMES
                            }
                        ),
                    )
                },
            ),
            (
                "report zero calls with nonzero totals",
                {
                    "report": _write(
                        directory,
                        "r13",
                        report(
                            metric_set={
                                name: {"calls": 0, "sampled": 0, "totalNanos": 7, "maxNanos": 0}
                                for name in METRIC_NAMES
                            }
                        ),
                    )
                },
            ),
            (
                "run properties duplicate key",
                {"run_properties": _write(directory, "p6", "variant=on\n" + run_properties_text())},
            ),
            (
                "run properties malformed line",
                {
                    "run_properties": _write(
                        directory,
                        "p7",
                        run_properties_text().replace("variant=on\n", "variant on\n"),
                    )
                },
            ),
            (
                "run properties nonnumeric launch",
                {"run_properties": _write(directory, "p8", run_properties_text(launch_ms="abc"))},
            ),
            (
                "run properties equal scenario window",
                {
                    "run_properties": _write(
                        directory,
                        "p9",
                        run_properties_text(start_ms=1_700_000_040_000, end_ms=1_700_000_040_000),
                    )
                },
            ),
            (
                "run properties pre-launch scenario",
                {
                    "run_properties": _write(
                        directory,
                        "p10",
                        run_properties_text(
                            start_ms=1_699_997_000_000, launch_ms=1_699_998_000_000
                        ),
                    )
                },
            ),
            (
                "report schemaVersion as boolean",
                {"report": _write(directory, "r14", _schema_bool(report()))},
            ),
            (
                "manifest schemaVersion as boolean",
                {"rollback_manifest": _write(directory, "m9", _schema_bool(manifest()))},
            ),
            (
                "manifest matches as boolean",
                {"rollback_manifest": _write(directory, "m10", _selector_matches_bool(manifest()))},
            ),
            (
                "report sampled zero with nonzero total",
                {
                    "report": _write(
                        directory,
                        "r15",
                        report(
                            metric_set={
                                name: {
                                    "calls": 0 if name in P1_METRICS else 100,
                                    "sampled": 0,
                                    "totalNanos": 5,
                                    "maxNanos": 0,
                                }
                                for name in METRIC_NAMES
                            }
                        ),
                    )
                },
            ),
        ]
        for label, overrides in cases:
            try:
                verify(args(**overrides))
                corrupt.append(label)
            except AdmissionError:
                pass
        if corrupt:
            raise SystemExit(f"self-test FAILED: admission accepted: {corrupt}")
    print("verify-cubism-performance-probe.py self-test: PASS")


def _write(directory, name, data):
    path = os.path.join(directory, name)
    with open(path, "w", encoding="utf-8") as target:
        if isinstance(data, str):
            target.write(data)
        else:
            json.dump(data, target)
    return path


def _manifest_selector_changed(manifest):
    manifest["selectors"][0]["matches"] = 0
    return manifest


def _manifest_run_id_changed(manifest):
    manifest["runId"] = "other-run"
    return manifest


def _schema_bool(doc):
    doc["schemaVersion"] = True
    return doc


def _selector_matches_bool(manifest):
    manifest["selectors"][0]["matches"] = True
    return manifest


def main():
    """CLI entry point for verify-cubism-performance-probe.py."""
    if "--self-test" in sys.argv:
        self_test()
        return
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--variant", choices=("on", "off"), required=True)
    parser.add_argument("--run-id", required=True)
    parser.add_argument("--report")
    parser.add_argument("--diagnostics", required=True)
    parser.add_argument("--rollback-manifest", required=True)
    parser.add_argument("--run-properties", required=True)
    parser.add_argument(
        "--scenario", choices=("camera", "edit", "images", "startup"), required=True
    )
    parser.add_argument("--self-test", action="store_true")
    arguments = parser.parse_args()
    if arguments.self_test:
        self_test()
        return
    try:
        verify(arguments)
    except AdmissionError as error:
        print(f"performance probe evidence admission: FAIL — {error}", file=sys.stderr)
        raise SystemExit(1) from error
    print("performance probe evidence admission: PASS")


if __name__ == "__main__":
    main()
