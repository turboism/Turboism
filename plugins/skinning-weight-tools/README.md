---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.skinning-weight-tools
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: skinning, glue, weights, rigging, artmesh
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# Skinning Weight Workbench

> **Official Turboism plugin** · **Status: Development**

Interactive non-modal workbench for cross-mesh Glue skinning weight transfer, dry-run diagnostics, canvas unmatched-vertex preview, and weight cleanup.

| Detail | Value |
|---|---|
| Version | `0.1.0` |
| Plugin ID | `dev.turboism.plugin.skinning-weight-tools` |
| Category | `modeling` |
| Tags | skinning, glue, weights, rigging, artmesh |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

- **Cross-Mesh Weight Transfer:** Transfer Glue skinning weights from a reference ArtMesh to a retopologized or mirrored ArtMesh using `INTERPOLATE`, `NEAREST`, or `TOPOLOGY` sampling in `SOURCE` or `CURRENT_KEYFORM` geometry space, with optional `mirrorAxis`, explicit `glueMapping`, target Glue filtering, vertex index subsets, `createMissingGlues`, and post-transfer cleanup.
- **Dry-Run Diagnostics & Canvas Overlay Preview:** Run side-effect-free previews showing matched/unmatched vertex counts, truncation notices, affected Glues, planned new Glues, and changed weights. When `CanvasOverlaySurface` is render-ready, unmatched target vertices are highlighted on the modeling canvas and gracefully fall back to text diagnostics otherwise.
- **Weight Cleanup & Quick Presets:** Prune low weights (`cutoff`), limit maximum Glue influences per vertex (`maxInfluences`), restrict to selected Glues, choose `KEEP_DOMINANT` or `REJECT` empty-vertex policy, preview via `dryRun=true`, or trigger one-click quick cleanup presets (Normalize Only, Prune < 0.01, Limit Max 4) in a single native Undo step.
- **Event-Driven Synchronization:** Automatically marks the workbench stale and clears canvas overlay previews on Undo/Redo, project document changes, model object mutations, or drawable geometry edits with zero timers or polling loops.

## Requirements and compatibility

- **SDK API range:** `[0.70.20,)`.
- **Cubism:** Requires Cubism. Uses only public `dev.turboism.sdk` contracts (`SkinningWeightTransferService`, `SelectionQueryService`, `CanvasOverlaySurface`, `AuthoringTransactionService`) with zero new hardcoded host symbols, compatible across all 21 exact reviewed Cubism Editor 5.0.00–5.3.05 releases.
- **Interface mode:** `swing`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This is a **development-only** source-repository plugin. It is not currently distributed in standard Turboism release packages or the official Plugin Marketplace. Build and load it from this repository's development runtime, then enable **Skinning Weight Workbench** in **Turboism -> Plugin Management**.

## How to use

1. Open a model document in Cubism Editor.
2. Open **Turboism -> Skinning Weight Workbench...** (or trigger `Skinning Weight Workbench` or quick cleanup presets from Command Palette).
3. Use **Weight Transfer** to select source and target ArtMeshes, run **Preview (Dry-Run)** to inspect matched/unmatched vertices and canvas markers, then click **Apply Transfer (Single Undo)**.
4. Use **Weight Cleanup** to configure `maxInfluences`, `cutoff`, and `EmptyVertexPolicy` (or choose a quick preset), run **Dry-Run Preview**, then click **Apply Cleanup (Single Undo)**.

## Capabilities

No capabilities are declared in the plugin manifest.

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.event.subscribe` | `application` | Subscribes to history, project document, model object, and drawable geometry lifecycle events to invalidate stale snapshots and clear canvas previews without polling. |
| `turboism.action.register` | `application` | Registers Skinning Weight Workbench and quick weight cleanup actions discoverable in Command Palette. |
| `turboism.ui.menu.contribute` | `application` | Contributes Skinning Weight Workbench and quick cleanup entries under the Turboism menu. |
| `turboism.ui.overlay.contribute` | `application` | Highlights unmatched target ArtMesh vertices on the modeling canvas during weight transfer dry-run previews. |
| `turboism.cubism.model.read` | `application` | Reads ArtMesh geometry, Glue bindings, active selection, and computes side-effect-free weight transfer and cleanup previews. |
| `turboism.cubism.model.write` | `application` | Commits cross-mesh Glue weight transfers and weight pruning/normalization inside a single native Undo group. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Stores no local files or user data on disk.

### Telemetry

No telemetry is sent by this plugin.

Plugin lifecycle and failure records can appear in Turboism's session log and Cubism's host log with the plugin ID attached.

## Status and limitations

- **Status:** Development.
- Spatial transfer operations enforce SDK budget limits (`100,000` source/target vertices, `200,000` source triangles, `256` Glues per request).
- When `CanvasOverlaySurface` is unavailable, unmatched vertices are reported in text diagnostics without canvas markers.

## Troubleshooting

| Symptom | What to check |
|---|---|
| No active model | Open a Cubism model document and click **Refresh Model Snapshot**. |
| Host reported no selected ArtMesh | Use the searchable ArtMesh filter box to pick the source or target ArtMesh manually. |
| Cleanup rejected on empty vertex | Lower `cutoff`, relax `restrictToGlueIds`, or switch Empty Vertex Policy to **Keep Dominant**. |

## Changelog

### 0.1.0

- Initial release with Weight Transfer, Weight Cleanup, quick cleanup presets, and unmatched-vertex canvas overlay preview.

## Support and license

- **Project website:** [https://turboism.dev](https://turboism.dev)
- **Publisher:** Turboism Contributors
- **License:** Project License
- **Plugin ID:** `dev.turboism.plugin.skinning-weight-tools`
