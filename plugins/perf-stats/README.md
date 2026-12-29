---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.perf-stats
version: 0.68.8
kind: feature
status: preview
delivery: store-candidate
category: performance
tags: metrics, diagnostics
turboismApi: "[0.68.1,)"
requiresCubism: true
interface: swing
---

# Performance Statistics

> **Official Turboism plugin** · **Status: Preview**

Displays live Cubism CPU and JVM memory (Heap and Non-Heap) statistics.

| Detail | Value |
|---|---|
| Version | `0.68.8` |
| Plugin ID | `dev.turboism.plugin.perf-stats` |
| Category | `performance` |
| Tags | metrics, diagnostics |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

- Adds an embedded Performance panel and a standalone Performance Monitor window.
- Samples a shared runtime statistics source once per second and retains a bounded 120-point chart history.
- Shows a compact CPU percentage in the Cubism status area, republished only when the displayed value changes.

## Requirements and compatibility

- **SDK API range:** `[0.68.1,)`.
- **Cubism:** Requires Cubism. Turboism currently admits exact reviewed Editor artifacts listed in the compatibility block below; this plugin exposes each host-facing feature only when its declared services and capabilities are available.
- **Interface mode:** `swing`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This official plugin is bundled with Turboism and is available through **Plugin Market**. Enable, disable or uninstall the installed plugin in **Plugin Management**.

## How to use

1. Open the embedded Performance panel for always-available compact charts.
2. Use **Turboism → Performance Monitor** to open the standalone window.
3. Observe CPU and combined JVM memory (Heap and Non-Heap) trends.

## Capabilities

| Declared capability | User effect |
|---|---|
| `performance.stats.read` | Reads local Cubism process and JVM performance samples. |
| `ui.embedded-panel.contribute` | Adds the live chart panel to the Cubism UI. |

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.performance.stats.read` | `application` | Reads Cubism process CPU and JVM memory statistics for live charts. |
| `turboism.ui.status.notify` | `application` | Shows the resident compact CPU percentage label in the Cubism status bar. |
| `turboism.ui.panel.contribute` | `application` | Adds the embedded performance chart panel to the Cubism palette area. |
| `turboism.action.register` | `application` | Registers the Performance Monitor window action. |
| `turboism.ui.menu.contribute` | `application` | Adds the Performance Monitor entry to the Turboism top-level menu. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Does not persist samples. Metrics and chart history remain in memory and are cleared with the plugin lifecycle.

### Telemetry

No telemetry is sent by this plugin.

Plugin lifecycle and failure records can appear in Turboism's session log and Cubism's host log with the plugin ID attached.

## Status and limitations

- **Status:** Preview.
- Requires the runtime performance statistics service and supported panel/status UI integration.
- Charts are diagnostic samples, not a benchmark guarantee; unsupported metrics may appear unavailable.

## Troubleshooting

| Symptom | What to check |
|---|---|
| Panel or menu is missing | Confirm the plugin is enabled and panel/menu contribution services are available. |
| Charts show no data | Wait for the one-second sampler and check performance-probe availability in the log. |
| CPU label disappears | Check status-notification availability and whether the plugin was disabled or reloaded. |

## Changelog

### 0.68.8

- Refresh the install-and-enable section so it states the current bundled and Plugin Market delivery.

### 0.68.7

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.6

- Replace the 1 Hz repeating Swing timer in the standalone Performance Monitor window with an event-driven `ChartStore` append listener.

### 0.68.5

- Update the Cubism 5.3.05 compatibility declaration.

### 0.68.1

- Bound UI teardown through the framework scheduler; reject stale queued window opens after disable or re-enable.

### 0.1.0

- Initial release.

## Support and license

- **Project website:** [https://turboism.dev](https://turboism.dev)
- **Publisher:** Turboism Contributors
- **License:** Project License
- **Plugin ID:** `dev.turboism.plugin.perf-stats`
