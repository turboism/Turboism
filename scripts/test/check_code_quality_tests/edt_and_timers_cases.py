"""Code quality self-test cases."""

from __future__ import annotations

from pathlib import Path

from check_code_quality_tests.common import (
    run,
    write,
)


def case_no_timers_rejects_forbidden_primitives(root: Path) -> None:
    samples = [
        (
            "runtime/src/main/java/dev/turboism/sample/SwingTimerBad.java",
            "package dev.turboism.sample;\n"
            "import javax.swing.Timer;\n"
            "public final class SwingTimerBad {\n"
            "    void start() { new Timer(100, e -> {}).start(); }\n"
            "}\n",
        ),
        (
            "bootstrap/src/main/java/dev/turboism/sample/UtilTimerBad.java",
            "package dev.turboism.sample;\n"
            "import java.util.Timer;\n"
            "public final class UtilTimerBad { Timer t = new Timer(); }\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/FixedRateBad.java",
            "package dev.turboism.sample;\n"
            "public final class FixedRateBad {\n"
            "    void start(java.util.concurrent.ScheduledExecutorService s) {\n"
            "        s.scheduleAtFixedRate(() -> {}, 1, 1, java.util.concurrent.TimeUnit.SECONDS);\n"
            "    }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/FixedDelayBad.java",
            "package dev.turboism.sample;\n"
            "public final class FixedDelayBad {\n"
            "    void start(java.util.concurrent.ScheduledExecutorService s) {\n"
            "        s.scheduleWithFixedDelay(() -> {}, 1, 1, java.util.concurrent.TimeUnit.SECONDS);\n"
            "    }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/SleepBad.java",
            "package dev.turboism.sample;\n"
            "public final class SleepBad {\n"
            "    void waitBit() throws InterruptedException { Thread.sleep(10); }\n"
            "}\n",
        ),
        (
            "plugins/demo/src/main/java/dev/turboism/plugin/demo/PluginSleepBad.java",
            "package dev.turboism.plugin.demo;\n"
            "import java.util.concurrent.TimeUnit;\n"
            "public final class PluginSleepBad {\n"
            "    void waitBit() throws InterruptedException { TimeUnit.MILLISECONDS.sleep(10); }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/SingleShotScheduleBad.java",
            "package dev.turboism.sample;\n"
            "public final class SingleShotScheduleBad {\n"
            "    void poll(java.util.concurrent.ScheduledExecutorService s) {\n"
            "        s.schedule(this::pollAgain, 250L, java.util.concurrent.TimeUnit.MILLISECONDS);\n"
            "    }\n"
            "    void pollAgain() {}\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/SerialTimerBad.java",
            "package dev.turboism.sample;\n"
            "import dev.turboism.runtime.exec.RuntimeThreads;\n"
            "public final class SerialTimerBad {\n"
            '    Object lane = RuntimeThreads.serialTimer(RuntimeThreads.daemonThreads("x"));\n'
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/DelayedExecutorBad.java",
            "package dev.turboism.sample;\n"
            "import java.util.concurrent.CompletableFuture;\n"
            "import java.util.concurrent.TimeUnit;\n"
            "public final class DelayedExecutorBad {\n"
            "    void defer(Runnable r) { CompletableFuture.delayedExecutor(10, TimeUnit.MILLISECONDS).execute(r); }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/SingleScheduledFactoryBad.java",
            "package dev.turboism.sample;\n"
            "import java.util.concurrent.Executors;\n"
            "public final class SingleScheduledFactoryBad {\n"
            "    Object s = Executors.newSingleThreadScheduledExecutor();\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ScheduledPoolFactoryBad.java",
            "package dev.turboism.sample;\n"
            "import java.util.concurrent.Executors;\n"
            "public final class ScheduledPoolFactoryBad {\n"
            "    Object s = Executors.newScheduledThreadPool(2);\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ScheduledPoolCtorBad.java",
            "package dev.turboism.sample;\n"
            "import java.util.concurrent.ScheduledThreadPoolExecutor;\n"
            "public final class ScheduledPoolCtorBad {\n"
            "    Object s = new ScheduledThreadPoolExecutor(1);\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/ParkNanosBad.java",
            "package dev.turboism.sample;\n"
            "import java.util.concurrent.locks.LockSupport;\n"
            "public final class ParkNanosBad {\n"
            "    void pause() { LockSupport.parkNanos(1_000_000L); }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/TimedWaitLoopBad.java",
            "package dev.turboism.sample;\n"
            "public final class TimedWaitLoopBad {\n"
            "    private final Object monitor = new Object();\n"
            "    void poll() throws InterruptedException {\n"
            "        synchronized (monitor) { while (true) { monitor.wait(50L); } }\n"
            "    }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/TimedWaitHelperBad.java",
            "package dev.turboism.sample;\n"
            "public final class TimedWaitHelperBad {\n"
            "    private final Object monitor = new Object();\n"
            "    void awaitTick() throws InterruptedException {\n"
            "        synchronized (monitor) { monitor.wait(50L, 0); }\n"
            "    }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/TimedTryAcquireBad.java",
            "package dev.turboism.sample;\n"
            "import java.util.concurrent.Semaphore;\n"
            "import java.util.concurrent.TimeUnit;\n"
            "public final class TimedTryAcquireBad {\n"
            "    private final Semaphore signal = new Semaphore(0);\n"
            "    long intervalMillis() { return 50L; }\n"
            "    void poll() throws InterruptedException {\n"
            "        signal.tryAcquire(intervalMillis(), TimeUnit.MILLISECONDS);\n"
            "    }\n"
            "}\n",
        ),
        (
            "runtime/src/main/java/dev/turboism/sample/TimedTryAcquirePermitsBad.java",
            "package dev.turboism.sample;\n"
            "import java.util.concurrent.Semaphore;\n"
            "import java.util.concurrent.TimeUnit;\n"
            "public final class TimedTryAcquirePermitsBad {\n"
            "    private final Semaphore signal = new Semaphore(0);\n"
            "    boolean poll() throws InterruptedException {\n"
            "        return signal.tryAcquire(2, 50L, TimeUnit.MILLISECONDS);\n"
            "    }\n"
            "}\n",
        ),
    ]
    for rel_path, content in samples:
        write(root, rel_path, content)
    result = run(root, "no-timers")
    assert result.returncode == 1, (
        f"forbidden timer/sleep primitives must fail, got:\n{result.stdout}"
    )
    for rel_path, _ in samples:
        assert rel_path in result.stdout, f"expected {rel_path} in output:\n{result.stdout}"


def case_no_timers_ignores_comments_strings_and_tests(root: Path) -> None:
    write(
        root,
        "runtime/src/main/java/dev/turboism/sample/EventDriven.java",
        "package dev.turboism.sample;\n"
        "// Avoid javax.swing.Timer and Thread.sleep(100) in production.\n"
        "/* Also avoid scheduleAtFixedRate( and java.util.Timer */\n"
        "public final class EventDriven {\n"
        '    static final String NOTE = "Thread.sleep(50) javax.swing.Timer";\n'
        "    private final Object monitor = new Object();\n"
        "    void awaitSignal() throws InterruptedException {\n"
        "        synchronized (monitor) { monitor.wait(); }\n"
        "    }\n"
        "    boolean nonBlockingTryAcquire(java.util.concurrent.Semaphore s) {\n"
        "        return s.tryAcquire() && s.tryAcquire(2) && checkPair(s.tryAcquire(), 1);\n"
        "    }\n"
        "    boolean checkPair(boolean ok, int n) { return ok && n > 0; }\n"
        "    void triggerZeroArg(Runnable r) { this.schedule(); }\n"
        "    void schedule() {}\n"
        "}\n",
    )
    write(
        root,
        "runtime/src/test/java/dev/turboism/sample/EventDrivenTest.java",
        "package dev.turboism.sample;\n"
        "public final class EventDrivenTest {\n"
        "    void test() throws InterruptedException { Thread.sleep(5); }\n"
        "}\n",
    )
    result = run(root, "no-timers")
    assert result.returncode == 0, (
        f"comments/strings/tests must pass no-timers, got:\n{result.stdout}"
    )


def case_no_timers_allowlist_and_stale_entry_rejection(root: Path) -> None:
    rel_path = "runtime/src/main/java/dev/turboism/sample/AllowlistedAnimation.java"
    write(
        root,
        rel_path,
        "package dev.turboism.sample;\n"
        "import javax.swing.Timer;\n"
        "public final class AllowlistedAnimation {\n"
        "    Timer t = new Timer(16, e -> {});\n"
        "}\n",
    )
    write(
        root,
        "scripts/test/timer-guardrail-allowlist.json",
        '{"entries": {"'
        + rel_path
        + '": {"category": "animation", "max_matches": 2, "rationale": "60fps spinner animation"}}}\n',
    )
    allowed = run(root, "no-timers")
    assert allowed.returncode == 0, (
        f"allowlisted file at exact max_matches must pass, got:\n{allowed.stdout}"
    )

    # Adding a second timer call in the allowlisted file must fail with count-exceeded.
    write(
        root,
        rel_path,
        "package dev.turboism.sample;\n"
        "import javax.swing.Timer;\n"
        "public final class AllowlistedAnimation {\n"
        "    Timer t = new Timer(16, e -> {});\n"
        "    Timer extra = new Timer(32, e -> {});\n"
        "}\n",
    )
    exceeded = run(root, "no-timers")
    assert exceeded.returncode == 1, (
        f"exceeding max_matches must fail closed, got:\n{exceeded.stdout}"
    )
    assert "allowlist count exceeded" in exceeded.stdout
    assert rel_path in exceeded.stdout
    assert "L5:new Timer(" in exceeded.stdout

    # Removing a forbidden token without lowering max_matches must fail with stale-count.
    write(
        root,
        rel_path,
        "package dev.turboism.sample;\n"
        "import javax.swing.Timer;\n"
        "public final class AllowlistedAnimation {}\n",
    )
    stale_count = run(root, "no-timers")
    assert stale_count.returncode == 1, (
        f"stale max_matches must fail closed, got:\n{stale_count.stdout}"
    )
    assert "stale timer-guardrail allowlist max_matches" in stale_count.stdout
    assert "lower max_matches from 2 to 1" in stale_count.stdout

    # Removing all timers without removing the allowlist entry must fail closed as stale.
    write(
        root,
        rel_path,
        "package dev.turboism.sample;\npublic final class AllowlistedAnimation {}\n",
    )
    stale = run(root, "no-timers")
    assert stale.returncode == 1, f"stale allowlist entry must fail closed, got:\n{stale.stdout}"
    assert "stale timer-guardrail allowlist entry" in stale.stdout

    # Malformed allowlists (missing max_matches, non-positive, or boolean) must fail closed with rc=2.
    for bad_payload in (
        '{"entries": {"bad": {}}}\n',
        '{"entries": {"'
        + rel_path
        + '": {"category": "animation", "rationale": "missing count"}}}\n',
        '{"entries": {"'
        + rel_path
        + '": {"category": "animation", "max_matches": 0, "rationale": "zero"}}}\n',
        '{"entries": {"'
        + rel_path
        + '": {"category": "animation", "max_matches": true, "rationale": "bool"}}}\n',
    ):
        write(root, "scripts/test/timer-guardrail-allowlist.json", bad_payload)
        malformed = run(root, "no-timers")
        assert malformed.returncode == 2, (
            f"malformed allowlist {bad_payload!r} must fail closed with rc=2, got:\n{malformed.stderr}"
        )


def case_no_timers_python_rejects_forbidden_primitives_and_polling_loops(root: Path) -> None:
    write(
        root,
        "scripts/python_sdk_template/_runtime.py",
        "import time\n"
        "import threading\n"
        "import asyncio as aio\n"
        "import sched\n"
        "from time import sleep as pause\n"
        "from threading import Timer\n"
        "\n"
        "def bad_runtime(event):\n"
        "    time.sleep(0.1)\n"
        "    pause(0.2)\n"
        "    threading.Timer(1.0, lambda: None)\n"
        "    Timer(2.0, lambda: None)\n"
        "    aio.sleep(0.5)\n"
        "    sched.scheduler()\n"
        "    while not event.is_set():\n"
        "        event.wait(0.05)\n",
    )
    write(
        root,
        "plugins/demo-py/src/main/python/plugin.py",
        "from asyncio import sleep\n"
        "def poll(cond):\n"
        "    for _ in range(3):\n"
        "        cond.wait(timeout=0.1)\n"
        "    return sleep(0.1)\n",
    )
    result = run(root, "no-timers")
    assert result.returncode == 1, (
        f"forbidden Python timer/sleep/polling primitives must fail, got:\n{result.stdout}"
    )
    for expected in (
        "time.sleep()",
        "threading.Timer()",
        "asyncio.sleep()",
        "sched.scheduler()",
        "polling-loop .wait(timeout)",
        "scripts/python_sdk_template/_runtime.py:9",
        "plugins/demo-py/src/main/python/plugin.py:4",
        "use event callbacks or async completion signals instead",
    ):
        assert expected in result.stdout, f"expected {expected!r} in output, got:\n{result.stdout}"


def case_no_timers_python_ignores_comments_strings_and_non_production_dirs(root: Path) -> None:
    write(
        root,
        "scripts/python_sdk_template/_runtime.py",
        '"""Docstring mentioning time.sleep(1) and threading.Timer(1, fn)."""\n'
        "# time.sleep(0.5)\n"
        'MSG = "threading.Timer(1.0, cb)"\n'
        "def wait_for_event(event):\n"
        "    while not event.is_set():\n"
        "        event.wait()\n"
        "    event.wait(None)\n"
        "    event.wait(timeout=None)\n"
        "    event.wait(0.5)\n",
    )
    write(
        root,
        "plugins/demo-py/src/test/python/test_plugin.py",
        "import time\ntime.sleep(0.1)\n",
    )
    write(
        root,
        "plugins/demo-py/artwork/generate_icons.py",
        "import time\ntime.sleep(0.1)\n",
    )
    write(
        root,
        "plugins/demo-py/prototypes/exp.py",
        "import threading\nthreading.Timer(1.0, lambda: None)\n",
    )
    result = run(root, "no-timers")
    assert result.returncode == 0, (
        f"Python comments/strings/untimed waits/test/artwork dirs must pass no-timers, got:\n{result.stdout}"
    )


def case_no_timers_python_allowlist_ratchet_and_syntax_error_fail_closed(root: Path) -> None:
    rel_path = "plugins/demo-py/plugin.py"
    write(
        root,
        rel_path,
        "import time\ndef backoff():\n    time.sleep(0.1)\n",
    )
    write(
        root,
        "scripts/test/timer-guardrail-allowlist.json",
        '{"entries": {"'
        + rel_path
        + '": {"category": "host-boundary", "max_matches": 1, "rationale": "audited retry boundary"}}}\n',
    )
    allowed = run(root, "no-timers")
    assert allowed.returncode == 0, (
        f"allowlisted Python file at exact max_matches must pass, got:\n{allowed.stdout}"
    )

    write(
        root,
        rel_path,
        "import time\ndef backoff():\n    time.sleep(0.1)\n    time.sleep(0.2)\n",
    )
    exceeded = run(root, "no-timers")
    assert exceeded.returncode == 1, (
        f"exceeding Python max_matches must fail closed, got:\n{exceeded.stdout}"
    )
    assert "allowlist count exceeded" in exceeded.stdout
    assert "L4:time.sleep()" in exceeded.stdout

    write(root, rel_path, "def clean():\n    return 1\n")
    stale = run(root, "no-timers")
    assert stale.returncode == 1, (
        f"stale Python allowlist entry must fail closed, got:\n{stale.stdout}"
    )
    assert "stale timer-guardrail allowlist entry" in stale.stdout

    write(root, "scripts/test/timer-guardrail-allowlist.json", '{"entries": {}}\n')
    write(root, rel_path, "def broken(:\n")
    syntax_err = run(root, "no-timers")
    assert syntax_err.returncode == 2, (
        f"Python syntax error must fail closed with rc=2, got:\n{syntax_err.stderr}"
    )


def case_buildsrc_javadoc_and_package_info_zero_ceiling(root: Path) -> None:
    """buildSrc/src/main/java is enforced at zero debt for package-info and Javadoc rules."""
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/package-info.java",
        "/** Sample package. */\npackage dev.turboism.sample;\n",
    )
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/Sample.java",
        "package dev.turboism.sample;\n\n"
        "/** Sample. */\n"
        "public final class Sample {\n"
        "    private Sample() {}\n"
        "}\n",
    )
    write(
        root,
        "buildSrc/src/main/java/dev/turboism/gradle/internal/Helper.java",
        "package dev.turboism.gradle.internal;\n\n"
        "/** Internal helper. */\n"
        "public final class Helper {\n"
        "    /** Creates a helper. */\n"
        "    public Helper() {}\n"
        "}\n",
    )
    missing_pkg = run(
        root,
        "javadoc,javadoc-constructors,javadoc-members,javadoc-tags,javadoc-packages",
    )
    assert missing_pkg.returncode == 1, "missing buildSrc package-info.java must fail closed"
    assert "buildSrc/src/main/java/dev/turboism/gradle/internal" in missing_pkg.stdout

    write(
        root,
        "buildSrc/src/main/java/dev/turboism/gradle/internal/package-info.java",
        "/** Internal build helpers. */\npackage dev.turboism.gradle.internal;\n",
    )
    clean = run(
        root,
        "javadoc,javadoc-constructors,javadoc-members,javadoc-tags,javadoc-packages",
    )
    assert clean.returncode == 0, f"documented buildSrc package must pass, got:\n{clean.stdout}"


def case_scripts_templates_javadoc_zero_ceiling(root: Path) -> None:
    """scripts/verification-sources/templates is enforced at zero debt."""
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/package-info.java",
        "/** Sample package. */\npackage dev.turboism.sample;\n",
    )
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/Sample.java",
        "package dev.turboism.sample;\n\n"
        "/** Sample. */\n"
        "public final class Sample {\n"
        "    private Sample() {}\n"
        "}\n",
    )
    write(
        root,
        "scripts/verification-sources/templates/dev/turboism/mapping/verification/SampleManifest.java",
        "package dev.turboism.mapping.verification;\n\n"
        "/** Sample manifest. */\n"
        "public final class SampleManifest {\n"
        '    public static final String SLICE_ID = "sample";\n'
        "    private SampleManifest() {}\n"
        "}\n",
    )
    regressed = run(
        root,
        "javadoc,javadoc-constructors,javadoc-members,javadoc-tags,javadoc-packages",
    )
    assert regressed.returncode == 1, "undocumented template field/package must fail at zero debt"
    assert "undocumented public field SLICE_ID" in regressed.stdout
    assert "missing package-info.java" in regressed.stdout

    write(
        root,
        "scripts/verification-sources/templates/dev/turboism/mapping/verification/package-info.java",
        "/** Verification templates. */\npackage dev.turboism.mapping.verification;\n",
    )
    write(
        root,
        "scripts/verification-sources/templates/dev/turboism/mapping/verification/SampleManifest.java",
        "package dev.turboism.mapping.verification;\n\n"
        "/** Sample manifest. */\n"
        "public final class SampleManifest {\n"
        "    /** Slice identifier. */\n"
        '    public static final String SLICE_ID = "sample";\n'
        "    private SampleManifest() {}\n"
        "}\n",
    )
    clean = run(
        root,
        "javadoc,javadoc-constructors,javadoc-members,javadoc-tags,javadoc-packages",
    )
    assert clean.returncode == 0, (
        f"documented verification template must pass, got:\n{clean.stdout}"
    )


def case_installer_and_test_support_javadoc_coverage(root: Path) -> None:
    """packaging/java-installer/listener-src and testing/test-support/src/main/java are enforced."""
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/package-info.java",
        "/** Sample package. */\npackage dev.turboism.sample;\n",
    )
    write(
        root,
        "sdk/src/main/java/dev/turboism/sample/Sample.java",
        "package dev.turboism.sample;\n\n"
        "/** Sample. */\n"
        "public final class Sample {\n"
        "    private Sample() {}\n"
        "}\n",
    )
    write(
        root,
        "packaging/java-installer/listener-src/dev/turboism/installer/InstallerHook.java",
        "package dev.turboism.installer;\n\npublic final class InstallerHook {}\n",
    )
    write(
        root,
        "testing/test-support/src/main/java/dev/turboism/test/FixtureHelper.java",
        "package dev.turboism.test;\n\npublic final class FixtureHelper {}\n",
    )
    rules = "javadoc,javadoc-constructors,javadoc-members,javadoc-tags,javadoc-packages"
    failed = run(root, rules)
    assert failed.returncode == 1, "undocumented installer and test-support types must fail"
    assert "packaging/java-installer/listener-src/dev/turboism/installer/InstallerHook.java" in (
        failed.stdout
    )
    assert "testing/test-support/src/main/java/dev/turboism/test/FixtureHelper.java" in (
        failed.stdout
    )

    write(
        root,
        "packaging/java-installer/listener-src/dev/turboism/installer/package-info.java",
        "/** Installer hooks. */\npackage dev.turboism.installer;\n",
    )
    write(
        root,
        "packaging/java-installer/listener-src/dev/turboism/installer/InstallerHook.java",
        "package dev.turboism.installer;\n\n/** Installer hook. */\npublic final class InstallerHook {\n"
        "    private InstallerHook() {}\n}\n",
    )
    write(
        root,
        "testing/test-support/src/main/java/dev/turboism/test/package-info.java",
        "/** Test fixtures. */\npackage dev.turboism.test;\n",
    )
    write(
        root,
        "testing/test-support/src/main/java/dev/turboism/test/FixtureHelper.java",
        "package dev.turboism.test;\n\n/** Fixture helper. */\npublic final class FixtureHelper {\n"
        "    private FixtureHelper() {}\n}\n",
    )
    clean = run(root, rules)
    assert clean.returncode == 0, (
        f"documented installer and test-support must pass:\n{clean.stdout}"
    )


def case_buildsrc_kdoc_rule(root: Path) -> None:
    """kdoc enforces KDoc on public Kotlin types/functions in buildSrc/src/main/kotlin."""
    write(
        root,
        "buildSrc/src/main/kotlin/dev/turboism/gradle/SampleTask.kt",
        "package dev.turboism.gradle\n\n"
        "abstract class SampleTask {\n"
        "    fun executeWork() {}\n"
        "    private fun internalHelper() {}\n"
        '    override fun toString(): String = "SampleTask"\n'
        "}\n",
    )
    # Convention scripts (*.gradle.kts) are outside kdoc scope.
    write(
        root,
        "buildSrc/src/main/kotlin/turboism.sample.gradle.kts",
        "fun helperInScript() {}\n",
    )
    failed = run(root, "kdoc")
    assert failed.returncode == 1, "undocumented public Kotlin class/fun must fail"
    assert "undocumented public Kotlin class SampleTask" in failed.stdout
    assert "undocumented public Kotlin fun executeWork" in failed.stdout
    assert "internalHelper" not in failed.stdout
    assert "toString" not in failed.stdout
    assert "helperInScript" not in failed.stdout

    write(
        root,
        "buildSrc/src/main/kotlin/dev/turboism/gradle/SampleTask.kt",
        "package dev.turboism.gradle\n\n"
        "/** Sample Gradle task. */\n"
        '@Suppress("unused")\n'
        "abstract class SampleTask {\n"
        "    /** Runs the task work. */\n"
        '    @Deprecated("example")\n'
        "    fun executeWork() {}\n"
        "    private fun internalHelper() {}\n"
        "    internal fun moduleOnly() {}\n"
        '    override fun toString(): String = "SampleTask"\n'
        "}\n",
    )
    clean = run(root, "kdoc")
    assert clean.returncode == 0, f"documented Kotlin declarations must pass:\n{clean.stdout}"


def case_python_runtime_docstrings(root: Path) -> None:
    """python-runtime-docstrings rejects undocumented public classes or callables in _runtime.py."""
    write(
        root,
        "scripts/python_sdk_template/_runtime.py",
        '"""Runtime module."""\n\n'
        "class PublicClass:\n"
        "    def missing_method(self) -> None:\n"
        "        pass\n"
        "    def _private_method(self) -> None:\n"
        "        pass\n\n"
        "def missing_func() -> None:\n"
        "    pass\n",
    )
    bad = run(root, "python-runtime-docstrings")
    assert bad.returncode == 1, "undocumented _runtime.py symbols must fail"
    assert "undocumented public Python runtime class PublicClass" in bad.stdout
    assert "undocumented public Python runtime callable missing_method" in bad.stdout
    assert "undocumented public Python runtime callable missing_func" in bad.stdout
    assert "_private_method" not in bad.stdout

    write(
        root,
        "scripts/python_sdk_template/_runtime.py",
        '"""Runtime module."""\n\n'
        "class PublicClass:\n"
        '    """Documented class."""\n'
        "    def documented_method(self) -> None:\n"
        '        """Documented method."""\n'
        "        pass\n"
        "    def _private_method(self) -> None:\n"
        "        pass\n\n"
        "def documented_func() -> None:\n"
        '    """Documented function."""\n'
        "    pass\n",
    )
    good = run(root, "python-runtime-docstrings")
    assert good.returncode == 0, f"fully documented _runtime.py must pass, got:\n{good.stdout}"

    write(
        root,
        "scripts/python_sdk_template/plugin_cli.py",
        '"""Plugin CLI."""\n\ndef cli_undocumented() -> None:\n    pass\n',
    )
    write(
        root,
        "scripts/generate_python_sdk.py",
        '"""Generator."""\n\ndef gen_undocumented() -> None:\n    pass\n',
    )
    write(
        root,
        "scripts/python_sdk_gen/helper.py",
        '"""Helper."""\n\nclass HelperUndocumented:\n    pass\n',
    )
    expanded_bad = run(root, "python-runtime-docstrings")
    assert expanded_bad.returncode == 1, "undocumented plugin_cli / generator symbols must fail"
    assert "undocumented public Python runtime callable cli_undocumented" in expanded_bad.stdout
    assert "undocumented public Python runtime callable gen_undocumented" in expanded_bad.stdout
    assert "undocumented public Python runtime class HelperUndocumented" in expanded_bad.stdout

    write(
        root,
        "scripts/python_sdk_template/plugin_cli.py",
        '"""Plugin CLI."""\n\ndef cli_documented() -> None:\n    """Documented CLI fn."""\n    pass\n',
    )
    write(
        root,
        "scripts/generate_python_sdk.py",
        '"""Generator."""\n\ndef gen_documented() -> None:\n    """Documented gen fn."""\n    pass\n',
    )
    write(
        root,
        "scripts/python_sdk_gen/helper.py",
        '"""Helper."""\n\nclass HelperDocumented:\n    """Documented helper class."""\n    pass\n',
    )
    expanded_good = run(root, "python-runtime-docstrings")
    assert expanded_good.returncode == 0, (
        f"documented runtime, plugin_cli, and generator modules must pass, got:\n{expanded_good.stdout}"
    )

    write(
        root,
        "scripts/python_sdk_template/_runtime.py",
        '"""Runtime facade."""\n_SUBMODULES = ("_runtime_wire", "_runtime_sandbox")\n',
    )
    missing_sub = run(root, "python-runtime-docstrings")
    assert missing_sub.returncode != 0, "split _runtime.py facade with missing submodules must fail"
    assert "_runtime_sandbox.py" in (missing_sub.stdout + missing_sub.stderr)


def case_validation_catalog_passes_and_fails_closed_on_parity_drift(root: Path) -> None:
    write(
        root,
        "plugins/alpha/src/main/resources/META-INF/turboism/plugin.json",
        '{"id": "dev.turboism.plugin.alpha"}\n',
    )
    write(
        root,
        "scripts/preview/host-validation-tasks.json",
        '{"schemaVersion": 1, "tasks": {"alpha": {"plugin": "alpha", "command": "scripts/preview/run-alpha.sh"}}}\n',
    )
    write(
        root,
        "scripts/compat_matrix/constants.py",
        'TASK_PLUGIN_ALIASES = {"alpha": "alpha"}\n',
    )
    passing = run(root, "validation-catalog")
    assert passing.returncode == 0, f"matching plugin catalog must pass, got:\n{passing.stdout}"

    # Adding a second plugin without a catalog task must fail closed.
    write(
        root,
        "plugins/beta/src/main/resources/META-INF/turboism/plugin.json",
        '{"id": "dev.turboism.plugin.beta"}\n',
    )
    unmapped = run(root, "validation-catalog")
    assert unmapped.returncode == 1, f"unmapped plugin must fail closed, got:\n{unmapped.stdout}"
    assert "plugins/beta" in unmapped.stdout

    # Pointing a catalog task or alias to a deleted plugin module must also fail closed.
    write(
        root,
        "scripts/preview/host-validation-tasks.json",
        '{"schemaVersion": 1, "tasks": {'
        '"alpha": {"plugin": "alpha", "command": "scripts/preview/run-alpha.sh"}, '
        '"beta": {"plugin": "beta", "command": "scripts/preview/run-beta.sh"}, '
        '"ghost": {"plugin": "deleted-module", "command": "scripts/preview/run-ghost.sh"}'
        "}}\n",
    )
    write(
        root,
        "scripts/compat_matrix/constants.py",
        'TASK_PLUGIN_ALIASES = {"alpha": "alpha", "beta": "beta", "ghost": "deleted-alias"}\n',
    )
    stale = run(root, "validation-catalog")
    assert stale.returncode == 1, f"stale plugin references must fail closed, got:\n{stale.stdout}"
    assert "deleted-module" in stale.stdout
    assert "deleted-alias" in stale.stdout


def case_edt_affinity_guard_enforces_manifest_and_exemptions(root: Path) -> None:
    adapter_rel = "runtime/src/main/java/dev/turboism/adapter/cubism/demo/DemoWindowController.java"
    adapter_src = (
        "package dev.turboism.adapter.cubism.demo;\n"
        "import java.awt.AWTEvent;\n"
        "import java.awt.Toolkit;\n"
        "import java.util.concurrent.CompletableFuture;\n"
        "import javax.swing.SwingUtilities;\n"
        "final class DemoWindowController {\n"
        "    boolean openWindow() {\n"
        "        if (SwingUtilities.isEventDispatchThread()) {\n"
        "            return false;\n"
        "        }\n"
        "        CompletableFuture<Boolean> opened = new CompletableFuture<>();\n"
        "        Toolkit.getDefaultToolkit().addAWTEventListener(e -> opened.complete(true), AWTEvent.WINDOW_EVENT_MASK);\n"
        "        return opened.getNow(false);\n"
        "    }\n"
        "}\n"
    )
    write(root, adapter_rel, adapter_src)
    write(
        root,
        "scripts/python-sdk-thread-affinity-manifest.json",
        '{"schemaVersion": 1, "entries": ['
        '{"owner": "dev/turboism/sdk/cubism/demo/DemoWindowService", '
        '"method": "openWindow", "affinity": "UI_THREAD_EXEMPT"}'
        "]}\n",
    )
    write(
        root,
        "scripts/test/edt-affinity-guard-config.json",
        '{"schemaVersion": 1, "sdkMappings": {'
        f'"{adapter_rel}": ['
        '{"owner": "dev/turboism/sdk/cubism/demo/DemoWindowService", "method": "openWindow"}'
        ']}, "exemptions": {}}\n',
    )

    passing = run(root, "edt-affinity-guard")
    assert passing.returncode == 0, (
        f"mapped and registered adapter must pass, got:\n{passing.stdout}"
    )

    # Removing the manifest entry must fail closed and name the missing owner#method.
    write(
        root,
        "scripts/python-sdk-thread-affinity-manifest.json",
        '{"schemaVersion": 1, "entries": []}\n',
    )
    missing_entry = run(root, "edt-affinity-guard")
    assert missing_entry.returncode == 1, (
        f"missing manifest entry must fail, got:\n{missing_entry.stdout}"
    )
    assert "dev/turboism/sdk/cubism/demo/DemoWindowService#openWindow" in missing_entry.stdout

    # Restore manifest entry and add an unmapped new adapter file with EDT skip-wait pattern.
    write(
        root,
        "scripts/python-sdk-thread-affinity-manifest.json",
        '{"schemaVersion": 1, "entries": ['
        '{"owner": "dev/turboism/sdk/cubism/demo/DemoWindowService", '
        '"method": "openWindow", "affinity": "UI_THREAD_EXEMPT"}'
        "]}\n",
    )
    new_adapter_rel = (
        "runtime/src/main/java/dev/turboism/adapter/cubism/demo/UnmappedController.java"
    )
    write(root, new_adapter_rel, adapter_src.replace("DemoWindowController", "UnmappedController"))
    unmapped = run(root, "edt-affinity-guard")
    assert unmapped.returncode == 1, (
        f"unmapped EDT skip-wait adapter must fail, got:\n{unmapped.stdout}"
    )
    assert new_adapter_rel in unmapped.stdout

    # Inline @edt-affinity-exempt annotation allows an audited internal EDT path.
    write(
        root,
        new_adapter_rel,
        adapter_src.replace("DemoWindowController", "UnmappedController").replace(
            "if (SwingUtilities.isEventDispatchThread()) {",
            "// @edt-affinity-exempt: internal helper not exposed on SDK\n"
            "        if (SwingUtilities.isEventDispatchThread()) {",
        ),
    )
    inline_exempt = run(root, "edt-affinity-guard")
    assert inline_exempt.returncode == 0, (
        f"inline exemption must pass, got:\n{inline_exempt.stdout}"
    )

    # Stale exemption entry must fail closed.
    write(
        root,
        "scripts/test/edt-affinity-guard-config.json",
        '{"schemaVersion": 1, "sdkMappings": {'
        f'"{adapter_rel}": ['
        '{"owner": "dev/turboism/sdk/cubism/demo/DemoWindowService", "method": "openWindow"}'
        ']}, "exemptions": {'
        '"runtime/src/main/java/dev/turboism/adapter/cubism/demo/GhostHelper.java": '
        '{"rationale": "stale"}'
        "}}\n",
    )
    stale_exempt = run(root, "edt-affinity-guard")
    assert stale_exempt.returncode == 1, f"stale exemption must fail, got:\n{stale_exempt.stdout}"
    assert "stale exemptions entry" in stale_exempt.stdout


def case_script_path_depth_rejects_parents_indexing_and_allows_marker_lookup(root: Path) -> None:
    """script-path-depth rejects Path(__file__).parents[N] in non-test scripts."""
    # Marker-anchored lookup and test files under scripts/test/ must pass.
    write(
        root,
        "scripts/clean_tool.py",
        "from pathlib import Path\n"
        "ROOT = next(\n"
        "    p for p in Path(__file__).resolve().parents if (p / 'settings.gradle.kts').is_file()\n"
        ")\n",
    )
    write(
        root,
        "scripts/test/test_fixture_helper.py",
        "from pathlib import Path\nROOT = Path(__file__).resolve().parents[2]\n",
    )
    clean = run(root, "script-path-depth")
    assert clean.returncode == 0, f"clean scripts must pass script-path-depth:\n{clean.stdout}"

    # Direct Path(__file__).resolve().parents[1] must fail.
    write(
        root,
        "scripts/release/bad_resolved.py",
        "from pathlib import Path\nROOT = Path(__file__).resolve().parents[1]\n",
    )
    # Direct Path(__file__).parents[1] must fail.
    write(
        root,
        "scripts/release/bad_direct.py",
        "from pathlib import Path\nROOT = Path(__file__).parents[1]\n",
    )
    # Aliased Path(__file__).resolve() -> here.parents[2] must fail.
    write(
        root,
        "scripts/dev/bad_alias.py",
        "from pathlib import Path\n_here = Path(__file__).resolve()\nROOT = _here.parents[2]\n",
    )
    failed = run(root, "script-path-depth")
    assert failed.returncode == 1, f"parents[N] violations must fail:\n{failed.stdout}"
    assert "scripts/release/bad_resolved.py:2:" in failed.stdout
    assert "scripts/release/bad_direct.py:2:" in failed.stdout
    assert "scripts/dev/bad_alias.py:3:" in failed.stdout
    assert "scripts/test/test_fixture_helper.py" not in failed.stdout
