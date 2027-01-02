---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.texture-atlas-nesting
version: 0.68.8
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: texture-atlas, packing, polygon, auto-layout
turboismApi: "[0.67.4,)"
requiresCubism: true
interface: none
---

# Bitmask Nesting

> **Official Turboism plugin** · **Status: Preview**

Independent current-page texture-atlas nesting using material-local concave contours, conservative bit masks, and run-skipping placement. Small pieces can occupy open concavities and gaps between separate contour regions. Exact rectangular inputs automatically use a lightweight BSSF path; irregular inputs retain contour collision checks. No other packing plugin is required.

| Detail | Value |
|---|---|
| Version | `0.68.8` |
| Plugin ID | `dev.turboism.plugin.texture-atlas-nesting` |
| Category | `modeling` |
| Tags | texture-atlas, packing, polygon, auto-layout |
| Requires Cubism | Yes |
| Interface | `none` |
| License | Project License |

## What it does

Independent current-page texture-atlas nesting using material-local concave contours, conservative bit masks, and run-skipping placement. Small pieces can occupy open concavities and gaps between separate contour regions. Exact rectangular inputs automatically use a lightweight BSSF path; irregular inputs retain contour collision checks. No other packing plugin is required.

## Requirements and compatibility

Java 17+, Turboism API [0.67.4,), and the reviewed Cubism 5.0–5.3 versions in the generated inventory. Cubism 5.2–5.3 supports contour nesting; 5.0–5.1 uses rectangle packing when the polygon service is unavailable. The existing AUTO backend slot is used with a concrete bitmask-nesting kernel diagnostic; no new SDK enum is required.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This official plugin is bundled with Turboism and is available through **Plugin Market**. Enable, disable or uninstall the installed plugin in **Plugin Management**.

## How to use

Open the current texture page and choose **Bitmask Nesting** in the native automatic-layout algorithm selector. Set the native scale and margin before running. Rotation disabled preserves issued angles; enabled adds quarter turns and minimum-area-box candidates. Margin 3 keeps at least 6 pixels between outlines, matching the native per-side convention. Fixed scale never silently shrinks items; automatic scale searches at or below 100%.

## Capabilities

`cubism.texture-atlas.layout` registers the native algorithm. The runtime owns snapshots, validation, affine writeback, undo, and stale-target checks.

## Permissions

`turboism.cubism.model.read` reads issued contours and transforms. `turboism.cubism.model.write` applies validated plans through the runtime.

## Privacy and data

The plugin processes geometry in memory. It does not export source images, write model files, access the network, or send telemetry. Diagnostic logs contain item counts, scale, grid size and planner duration.

## Status and limitations

Preview build. Native invocations pack the current page with real contours. Complete-atlas SDK requests, including Folder Atlas Layout, use available mesh contours at source size without rotation (full-image bounds when contours are unavailable); overflow creates pages within the budget or raises a typed packing failure. Unavailable contours use the SDK rectangular fallback. Closed holes are filled conservatively by the SDK; open concavities remain available. Finite grid positions and angles trade density for speed. The default mask grid has at most 512 cells per side (8px cells on 4096 pages); DENSE SDK requests use 1024 cells. Explicit padding remains independent of grid resolution. Mesh contours are not reconstructed from image alpha: a circular picture with a rectangular mesh remains a rectangle. Search is deterministic, serial and heuristic; it does not prove optimal density or maximum scale. The parallel checkbox is disabled.

## Troubleshooting

If the selector is missing, check plugin enablement, host compatibility and the runtime log. Overflow at fixed scale is left to the runtime current-page contract. Run `./gradlew :plugins:atlas-bitmask-nesting:test` for collision and geometry regressions. `:plugins:atlas-bitmask-nesting:nestingBenchmark` measures synthetic planner time; it is separate from Cubism UI time.

## Changelog

### 0.68.8

- Hoist scale-invariant fixed-item preprocessing out of the automatic-scale search loop, add lazy CSG gap validation, and fast-path single-ring outline shapes.

### 0.68.7

- Refresh the install-and-enable section so it states the current bundled and Plugin Market delivery.
- Align the status section wording with the declared preview status.

### 0.68.6

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.5

- Expand declared Cubism Editor compatibility to 5.0.00–5.3.05 (all 21 reviewed versions).

### 0.68.4

- Republish the plugin archive for Turboism 0.70.18.

### 0.68.3

- Update the Cubism 5.3.05 compatibility declaration.

### 0.68.0

- Align README metadata with the plugin descriptor.

### 0.1.0

- Initial release.

## Support and license

Report reproducible cases to the Turboism project at https://turboism.dev with the host version and diagnostic log. MIT license; see the repository LICENSE.
