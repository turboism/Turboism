---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.animation-curve-tools
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: workflow
tags: animation, curve, easing, retime, timeline
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# Animation Curve Tools

> **Official Turboism plugin** · **Status: Development**

Interactive animation curve easing presets, favorites, handle tidying, frame-step baking, curve-preserving cross-track paste, and multi-track selection retiming workbench.

| Detail | Value |
|---|---|
| Version | `0.1.0` |
| Plugin ID | `dev.turboism.plugin.animation-curve-tools` |
| Category | `workflow` |
| Tags | animation, curve, easing, retime, timeline |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

- **Easing Presets & Curve Refinement:** Browse all 8 easing families (25 `AnimationEasingPreset` curves) with static Java2D cubic-Bezier curve thumbnails, category/search filtering, and persistent `★` favorites; apply easing presets, tidy out-of-range Bezier handles, or bake frame steps (`stepFrames >= 2`) in a single native Undo step.
- **Cross-Track Curve Paste:** Capture source float-parameter keyframe ranges with full Bezier handle metadata, preview conflicts and missing-parameter policies (`FAIL_ON_MISSING`, `SKIP_MISSING`, `AUTO_CREATE_OR_ACTIVATE`) via side-effect-free dry-run plans, and paste curves atomically.
- **Multi-Track Selection Retime:** Retime selected float attributes, scene markers, and track user-data events around a fixed anchor (`EARLIEST`, `LATEST`, `ORIGIN`, `CUSTOM`) with a scale factor and optional interval easing preset, backed by dry-run validation and single-Undo commit.
- **Event-Driven Scene Synchronization:** Automatically flags stale previews on Undo/Redo or resource mutations and rebinds when switching active documents without polling timers.

## Requirements and compatibility

- **SDK API range:** `[0.70.20,)`.
- **Cubism:** Requires Cubism. Uses only public `dev.turboism.sdk` animation timeline APIs with zero new hardcoded host symbols, compatible across all 21 exact reviewed Cubism Editor 5.0.00–5.3.05 releases.
- **Interface mode:** `swing`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This is a **development-only** source-repository plugin. It is not currently distributed in standard Turboism release packages or the official Plugin Marketplace. Build and load it from this repository's development runtime, then enable **Animation Curve Tools** in **Turboism -> Plugin Management**.

## How to use

1. Open an animation document in Cubism Editor.
2. Open **Turboism -> Animation Curve Tools...** (or trigger `Animation Curve Tools` from Command Palette) to launch the non-modal workbench.
3. Choose **Easing Presets & Curve Refinement**, **Cross-Track Curve Paste**, or **Multi-Track Selection Retime**, run **Dry-Run Preview** to inspect exact counts and conflicts, then click **Apply (Single Undo)** to commit.

## Capabilities

No capabilities are declared in the plugin manifest.

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.event.subscribe` | `application` | Subscribes to history, project document, and animation resource lifecycle events to keep the workbench synchronized without polling. |
| `turboism.action.register` | `application` | Registers Animation Curve Tools workbench actions discoverable in Command Palette. |
| `turboism.ui.menu.contribute` | `application` | Contributes Animation Curve Tools workbench entries under the Turboism menu. |
| `turboism.cubism.model.read` | `application` | Reads active animation scenes, tracks, keyframes, markers, and runs side-effect-free paste and retime dry-run plans. |
| `turboism.cubism.model.write` | `application` | Commits easing presets, handle tidying, frame-step baking, curve-preserving paste, and multi-track selection retiming in single native Undo steps. |
| `turboism.file.read` | `application` | Loads favorite easing presets from plugin state storage. |
| `turboism.file.write` | `application` | Persists favorite easing presets to plugin state storage. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Atomically stores a versioned `# turboism.animation-curve-tools.favorites v1` header followed by newline-separated `AnimationEasingPreset` names in plugin state file `favorite-easing-presets.txt`. If plugin state storage is unavailable, favorites remain functional in memory for the current session. No project paths or user animation content are persisted.

### Telemetry

No telemetry is sent by this plugin.

Plugin lifecycle and failure records can appear in Turboism's session log and Cubism's host log with the plugin ID attached.

## Status and limitations

- **Status:** Development.
- Batch refinement operations are bounded by `AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS` (4096 operations per commit).
- Frame-step baking is destructive for intermediate Bezier curves and warns before commit.
- If a host contract does not support an animation write operation, the workbench degrades gracefully and keeps **Apply** disabled.

## Troubleshooting

| Symptom | What to check |
|---|---|
| No active animation scene | Open an animation (`.can3`) document in Cubism Editor and click **Refresh Scene**. |
| Apply button is disabled | Run **Dry-Run Preview** first and resolve any reported validation issues or frame conflicts. |
| Favorites do not persist across restarts | Inspect plugin state-storage diagnostics; in-memory favorites remain available during the session. |

## Changelog

### 0.1.0

- Initial release with Easing Presets & Curve Refinement, Cross-Track Curve Paste, and Multi-Track Selection Retime workbench tabs.

## Support and license

- **Project website:** [https://turboism.dev](https://turboism.dev)
- **Publisher:** Turboism Contributors
- **License:** Project License
- **Plugin ID:** `dev.turboism.plugin.animation-curve-tools`
