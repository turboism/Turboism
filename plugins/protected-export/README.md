---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.protected-export
version: 0.68.10
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: export, protected, candidate
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# Protected Export

> **Official Turboism plugin** · **Status: Preview**

Runs a protected runtime-model export on a task-owned copy of the active model: flattens deformers, hardens runtime identifiers and geometry/atlas layout with zero SDK compatibility loss, embeds invisible dual-channel forensic watermarks, and verifies the staged output before atomic publication.

| Detail | Value |
|---|---|
| Version | `0.68.10` |
| Plugin ID | `dev.turboism.plugin.protected-export` |
| Category | `workflow` |
| Tags | export, protected, candidate |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

- Runs a protected runtime-model export on a task-owned copy of the active model: the authoring document is never written.
- Flattens Warp and Rotation deformer state into the staged copy (or selectively obfuscates over-budget deformers in Hybrid mode), then obfuscates ArtMesh, non-preserved Part, internal physics-only Parameter, and Glue identities while keeping external tracking parameters and Cubism Core compatibility intact.
- Hardens the staged runtime artifacts by flattening pure-folder Part hierarchies, stripping or filtering `.cdi3.json`, conservatively merging contiguous draw-order-compatible ArtMeshes, and losslessly scrambling texture atlas islands with 90-degree rotations.
- Optionally stamps a visible gap-adaptive texture-gutter watermark (off by default; configurable text with placeholder expansion, `#RRGGBB` color, and `1-100%` opacity) exclusively inside empty spaces outside ArtMesh UV contours plus a 10 px safety margin so runtime rendering stays untouched.
- Optionally embeds a blind-detectable 96-bit authenticated invisible forensic watermark (off by default; opt-in via Plugin Settings) across both `.moc3` geometry (spatial-cell QIM) and texture `.png` pixels (tiled Blue-channel LSB). The payload defaults to `%time%-%guid%` (export UTC timestamp and model GUID), supports structured fields (`author`, `recipient`, `note`) and custom placeholder templates (`%time%`, `%date%`, `%guid%`, `%model%`, `%author%`, `%recipient%`, `%note%`), and can optionally prompt for per-export metadata during export.
- Records non-secret published watermark entries in a private local ledger (`watermark-ledger.jsonl`) so the offline **Inspect Protected Export Watermark** action can resolve dynamic timestamped tags directly back to their export metadata.
- Captures the source model's behavior as deterministic parameter samples, verifies `hasMocConsistency`, behavior equivalence (including merged ArtMesh provenance slices), physics/expression references, and watermark readback before publishing atomically.

## Requirements and compatibility

- **SDK API range:** `[0.70.20,)`.
- **Cubism:** Requires Cubism. Admissions are recorded per exact reviewed Editor version (see the compatibility block below); unsupported or unreviewed hosts fail closed during preflight.
- **Models:** Only eligible models are admitted. Models with unsupported families, non-stored keyforms, degenerate geometry, or missing pairs are vetoed with a blocker reason instead of partially exported.
- **Interface mode:** `swing` — the plugin drives the export through framework actions, provides an event-driven Swing export preflight window, and reports through dialogs, notifications, and logs.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This official plugin is bundled with Turboism and is available through **Plugin Market**. Enable, disable or uninstall the installed plugin in **Plugin Management**.

## How to use

1. Enable the plugin on a reviewed exact Cubism host.
2. Optionally configure hardening toggles (Part flattening/obfuscation, `.cdi3.json` policy, ArtMesh merging, texture atlas scrambling, strict vs. hybrid deformer mode, preserve allowlists), visible texture-gutter watermark options (text, `#RRGGBB` color, opacity), and invisible forensic watermark defaults (default author/recipient/note, payload template such as `%time%-%guid%` or `%author%-%time%`, optional verification secret, and the **Prompt for per-export watermark metadata when exporting** toggle) in **Plugin Settings -> Protected Export**, or directly via **Edit Protected Export Settings...** below the **Protected export** checkbox inside Cubism's Export Settings dialog.
3. Open a model, check **Protected export** in the Export Settings dialog, fill in session-only watermark details if the export-time prompt is enabled, and wait for the staged pipeline to finish: copy binding, source behavior capture, flatten, obfuscation, post-export hardening/watermarking, and validation.
4. Confirm the published artifact, or read the reported blocker/veto reason when the pipeline fails closed.
5. Click **Turboism -> Inspect Protected Export Watermark...** to verify invisible watermarks inside any exported `.moc3`, texture `.png`, or zipped runtime archive (`.zip`) offline and resolve matching entries from the local watermark ledger.

## Capabilities

| Capability | Effect |
|---|---|
| `cubism.export.protected` | Admits the declaring plugin as the single owner that drives the runtime protected-export pipeline for its own export-settings option. |

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.cubism.model.read` | `application` | Reads the active Cubism model for protected-export preflight and the runtime orchestration's model census; the authoring document is never written. |
| `turboism.config.plugin.read` | `application` | Reads saved protected-export hardening and forensic watermark settings. |
| `turboism.config.plugin.write` | `application` | Persists user-configured protected-export hardening and forensic watermark settings. |
| `turboism.ui.settings.contribute` | `application` | Exposes hardening toggles, deformer mode, allowlists, and watermark controls in Plugin Settings. |
| `turboism.action.register` | `application` | Registers the read-only forensic watermark inspection action. |
| `turboism.ui.menu.contribute` | `application` | Exposes the forensic watermark inspection action in the Turboism menu. |
| `turboism.ui.file-chooser.request` | `application` | Prompts the user to select an exported `.moc3`, `.png`, or `.zip` file for read-only watermark inspection. |
| `turboism.file.read` | `application` | Reads the user-selected `.moc3`, `.png`, or `.zip` file to inspect embedded forensic watermarks. |
| `turboism.ui.dialog.contribute` | `application` | Displays the forensic watermark inspection result dialog. |

## Privacy and data

The plugin reads the active model in memory and writes export artifacts only to the task-owned output location you confirm. Identity obfuscation applies to the staged copy before publication. Published watermark metadata (without any verification secret) is appended only to the plugin's private local data directory (`watermark-ledger.jsonl`) and never written into exported model directories. No model content, identity mapping, or diagnostic trace leaves the machine; logs stay in the local Turboism log directory.

## Status and limitations

- **Status:** preview. The pipeline is admitted only on reviewed exact Cubism versions and eligible models, and it fails closed on every unadmitted input.
- Flattening covers Warp and Rotation deformers; other families pass through untouched or veto the export, depending on the admission record.
- Behavior verification is bounded by the deterministic sample matrix; unobserved parameter combinations are not covered.

## Troubleshooting

- **Preflight rejected:** the host or model is not admitted; check the reported blocker reason and the exact-version admission records.
- **Behavior mismatch:** the staged output diverged from the captured source behavior; the artifact is discarded, not published.
- **Restore failures and vetoes** are logged with their phase; review the plugin log lines around the failure for the failing stage.

## Changelog

### 0.68.10

- Expose typed configuration key default values through shared settings bindings so inline and page-level reset controls restore plugin settings.
- Reorganize plugin internals into `service/` and `ui/` sub-packages and update bundled `:plugins:shared:settings-binding` helpers.

### 0.68.9

- Refresh the install-and-enable section so it states the current bundled and Plugin Market delivery.

### 0.68.8

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.7

- Orchestrate watermark inspection asynchronously and offload file parsing from the EDT.

### 0.68.6

- Extract shared plugin settings binding and revision-chained config bridge into internal `plugins/shared/settings-binding`.

### 0.68.5

- Group settings into collapsible sections by control type, add the inline **Edit Protected Export Settings...** button inside Cubism's Export Settings dialog, default deformer protection to Hybrid mode, and localize veto guidance.
- Add the opt-in visible texture-gutter watermark (configurable text/placeholders, `#RRGGBB` color, and `1-100%` opacity with a 10 px UV/opaque safety margin), switch invisible forensic watermarking to opt-in (off by default), and expose **Turboism -> Inspect Protected Export Watermark...** with `.moc3`, `.png`, and `.zip` support.

### 0.68.4

- Add zero-compatibility-loss runtime hardening (Part hierarchy flattening and ID obfuscation, `.cdi3.json` stripping/filtering, internal physics Parameter and Glue ID obfuscation, draw-order-safe ArtMesh merging, lossless 90-degree texture atlas scrambling, and optional hybrid deformer fallback).
- Add dual-channel invisible forensic watermarking (`.moc3` spatial-cell QIM + texture `.png` tiled LSB), watermark payload templates, local ledger lookup, opt-in export prompt, typed Plugin Settings controls, and the offline watermark inspection action.

### 0.68.3

- Update the Cubism 5.3.05 compatibility declaration.

### 0.68.0

- Align README metadata with the plugin descriptor.

### 0.1.0

- Initial release.

## Support and license

| Item | Value |
|---|---|
| License | Project License |
| Website | https://turboism.dev |
| Issues | https://github.com/turboism/Turboism/issues |

This is an official first-party plugin. See the project [EULA](https://github.com/turboism/Turboism/blob/main/EULA.md) and repository license for distribution terms.
