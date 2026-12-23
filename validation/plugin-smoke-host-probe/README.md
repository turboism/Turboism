# plugin-smoke-host-probe

Shared real-host lifecycle, service-registration, and UI-activation smoke probe for first-party Turboism plugins.

## Purpose

Instead of duplicating per-plugin exerciser boilerplate for plugins that do not yet have a dedicated deep feature probe, this single module runs alongside any target plugin JAR on a real Cubism Editor host and verifies:

1. **Lifecycle load**: The runner asserts `[<pluginId>] Plugin lifecycle: load succeeded` and `Plugin load complete` before triggering the probe.
2. **Host & model readiness**: Waits for an active Cubism model (`context.cubism().activeModel()`).
3. **Service registration**: Verifies `context.services().installed()` is populated and the runtime context services are registered cleanly.
4. **Diagnostics hygiene**: Verifies `context.diagnostics().problems()` contains zero `ERROR`-severity problems.
5. **Clean UI activation**: Executes a bounded EDT round-trip via `SwingUtilities.invokeAndWait`, confirms at least one visible Cubism host `Frame` is active, and checks that UI activation completed without unhandled exceptions.

## Evidence classification

Every result file explicitly tags itself with:

```properties
probe=plugin-smoke-host-probe
probeKind=lifecycle-smoke
probeScope=lifecycle-service-ui-smoke
targetPluginDir=<plugin-dir>
targetPluginId=<plugin-id>
targetPluginUiMode=<none|swing|embedded>
```

This keeps automated lifecycle smoke passes clearly distinguishable from dedicated deep feature probes in archived evidence.

## Build & Run

```bash
./gradlew :sdk:jar :plugins:<plugin-dir>:jar
bash validation/plugin-smoke-host-probe/build.sh
bash scripts/preview/run-plugin-smoke-host-validation.sh <plugin-dir> 5303
```
