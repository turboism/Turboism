# kernel-runtime-startup — Headless Cold-Start Benchmark

Measures `kernel-runtime-startup-time`: the cold-start JVM initialization latency (in milliseconds)
of Turboism's kernel runtime (`TurboismHomeLayout`, `LegacyHomeMigration`,
`PendingPluginOperations`, `KernelLog`, `RuntimeConfigRepository`, `RuntimeScheduler`,
`HostSession`/`HostRuntimeIngress`, headless `LocalPluginRuntime` with `shellAdmission = null`,
and real `LocalPluginRuntime.loadAll()` plugin discovery/loading).

- **Needs a real Cubism Editor host?** No. Runs completely headlessly (`-Djava.awt.headless=true`)
  in CI or any local sandbox with JDK 17+ and Python 3.

## How to Run

Run the default benchmark (1 warmup + 5 measured cold-start JVM invocations with 3 deterministic
fixture plugins):

```bash
python3 validation/kernel-runtime-startup/run-startup-bench.py
```

Customizing iterations, plugin count, or writing JSON output:

```bash
python3 validation/kernel-runtime-startup/run-startup-bench.py \
    --warmup 1 \
    --iterations 5 \
    --plugins 3 \
    --heap-mb 256 \
    --json-output /tmp/kernel-runtime-startup.json
```

See all options:

```bash
python3 validation/kernel-runtime-startup/run-startup-bench.py --help
```

## Output Schema

The runner prints a one-line summary to `stderr` and a structured JSON document to `stdout` (and
optionally `--json-output`):

- `format`: `"turboism.kernel-runtime.startup-benchmark"`
- `schemaVersion`: `1`
- `metricId`: `"kernel-runtime-startup-time"`
- `unit`: `"ms"`
- `medianMs`, `minMs`, `maxMs`, `meanMs`, `p95Ms`: aggregate cold-start initialization latency
- `phaseMediansMs`: median per-phase breakdown (`homeAndConfigMs`, `runtimeServicesMs`,
  `pluginLoadMs`, `shutdownMs`)
- `iterations`: per-iteration raw readings including `loadedPlugins` and `failedPlugins`

## Automated Tests

```bash
python3 -m unittest -v validation/kernel-runtime-startup/test_startup_bench.py
```
