---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.physics-step-response-diagnostics
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: physics, simulation
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# Physics Step Response Diagnostics

> **Official Turboism plugin** · **Status: Development**

Renders an event-driven 60Hz deterministic step-response diagnostics curve with peak saturation and settling time inside the Cubism Physics Simulator parameter panel.

| Detail | Value |
|---|---|
| Version | `0.1.0` |
| Plugin ID | `dev.turboism.plugin.physics-step-response-diagnostics` |
| Category | `modeling` |
| Tags | physics, simulation |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

- **Deterministic 60Hz step-response curve:** Runs a read-only 1.0s hold and release-to-3.5s step-response simulation via `PhysicsSimulatorService#simulateTransientAsync` and plots the input waveform alongside every output channel of the selected physics group inside `HostPanelSurfaceService`.
- **Peak saturation and clipping warning:** Shows per-channel peak saturation percentage (using unclamped reach) and highlights channels exceeding 100% (`±1.0` bounds) with a clipping warning badge and dashed threshold lines.
- **Settling time diagnostics:** Reports each output channel's settling time (`s`) next to its legend entry so you can tune damping, scale, and pendulum length without leaving the Physics Simulator panel.
- **Purely event-driven, zero polling:** Recalculates only when the selected physics group changes, a physics setting revision changes, the section is expanded, or you click **Recalculate Step Response**. Cancels any in-flight simulation immediately and skips simulation while collapsed.
- **Persisted collapse state & peaceful coexistence:** Persists collapse preference across editor restarts and coexists with **Physics Runtime Parameter Monitor** in the same panel slot.

## Requirements and compatibility

- **SDK API range:** `[0.70.19,)`.
- **Cubism:** Requires Cubism. Turboism admits reviewed Editor builds `5.0.00` through `5.3.05`; this plugin activates only when `HostPanelSurfaceService` is available.
- **Interface mode:** `swing`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This is a **development-only** source-repository plugin. It is not currently distributed in standard Turboism release packages or the official Plugin Marketplace.

1. Build and load this plugin from this repository's development runtime.
2. Enable **Physics Step Response Diagnostics** in **Turboism → Plugin Management**.
3. Open **Modeling → Open Physics/Scene Blending Settings** in Cubism Editor.

## How to use

1. Open the Physics/Scene Blending Settings window for the active model and select a physics group.
2. Inspect the **Step Response** section above the parameter list to see the dashed input step (1.0s hold, released at `t = 1.0s`), output curves, `±1.0` saturation bounds, peak saturation %, and settling time.
3. Adjust pendulum length, shaking influence, reaction time, or output scale and observe the curve refresh automatically on settings change.
4. Click **↻ Recalculate Step Response** to force a fresh simulation at any time, or click the **Step Response** header to collapse the graph and pause recalculation.

## Capabilities

No capabilities are declared in the plugin manifest.

## Permissions

The manifest declares no permissions.

## Privacy and data

### Network

Makes no network connections.

### Local data

Stores only a single boolean collapse preference (`collapsed`) in standard Java user preferences (`turboism/plugin/physics-step-response-diagnostics`). Does not alter `.cmo3` project files.

### Telemetry

No telemetry is sent by this plugin. Plugin lifecycle and failure records can appear in Turboism's session log and Cubism's host log with the plugin ID attached.

## Status and limitations

- **Status:** Development.
- Requires an active `HostPanelSurfaceService` and `PhysicsSimulatorService` on the Cubism host.
- Runs read-only offline transient simulation (`applyToLiveOutputs = false`) and restores the live model pose after every slice.

## Troubleshooting

| Symptom | What to check |
|---|---|
| Step Response section does not appear | Confirm the plugin is enabled before opening Physics Settings, or close and reopen the window. Check the session log for `HostPanelSurfaceService` availability. |
| Graph stays collapsed or does not recalculate | Click the **Step Response** header to expand it; simulations are intentionally skipped while collapsed. |
| Curve shows clipping warning (`>100%`) | Reduce output scale, input weight, or pendulum shaking influence in the selected physics group so peak reach stays within `±1.0`. |

## Changelog

### 0.1.0

- Initial release adding embedded, event-driven 60Hz deterministic step-response diagnostics curves with peak saturation, clipping warnings, settling time, manual recalculation, and persisted collapse state.

## Support and license

- **Project website:** [https://turboism.dev](https://turboism.dev)
- **Publisher:** Turboism Contributors
- **License:** Project License
- **Plugin ID:** `dev.turboism.plugin.physics-step-response-diagnostics`
