---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.deformer-batch-rename
version: 0.69.0
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: deformer, rename, batch-edit
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# Batch Rename

> **Official Turboism plugin** · **Status: Preview**

Preview and batch rename Parts, Deformers, ArtMeshes, and Parameters with composable rules or deformer auto-derivation.

| Detail | Value |
|---|---|
| Version | `0.69.0` |
| Plugin ID | `dev.turboism.plugin.deformer-batch-rename` |
| Category | `modeling` |
| Tags | deformer, rename, batch-edit |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

Generate name suggestions for Warp and Rotation Deformers in the current model from descendant names and bound parameters. Review and select changes before applying the batch.

## Requirements and compatibility

Requires Turboism 0.70.20 or later and a Cubism model. The generated block below describes SDK-derived compatibility, not real-host validation.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This official plugin is bundled with Turboism and is available through **Plugin Market**. Enable, disable or uninstall the installed plugin in **Plugin Management**.

## How to use

1. Open a Cubism model and choose **Turboism → Plugins → Batch Rename Deformers**.
2. Review the four columns: native Warp/Rotation icon, original name, target name, and apply checkbox.
3. Select the rows to rename. Click the fourth column header to select or clear all; unchanged rows cannot be selected.
4. Click **Confirm** to apply. **Cancel**, closing the window, and Escape discard the preview.
5. Use Cubism Undo to undo the entire batch in one operation.

Target names are generated automatically and cannot be edited in this dialog.

Names use the longest common prefix of descendant leaf names. Without a common prefix, use the shortest name; ties follow model order. Empty child deformers contribute their own names; childless deformers stay unchanged. Append own bound parameter display names, falling back to IDs. Matching X/Y/Z suffixes are compacted in binding order: `Hair1` and `Hair1 Shadow`, bound to `HeadX` and `HeadY`, produce `Hair1 HeadXY`.

### Naming examples

| Descendant leaf names | Own bound parameters | Target name |
| --- | --- | --- |
| `Hair1`, `Hair1 Shadow` | None | `Hair1` |
| `Hair1`, `Hair1 Shadow` | `HeadX`, `HeadY` | `Hair1 HeadXY` |
| `EyeL`, `RightEyeShadow` | None | `EyeL` |

Only display names change. Object IDs, hierarchy and parameter bindings stay unchanged. Duplicate names are not automatically resolved.

## Capabilities

- `cubism.model.read`
- `cubism.model.write`
- `ui.dialog.contribute`
- `ui.menu.contribute`
- `ui.status.notify`

## Permissions

- `turboism.cubism.model.read`
- `turboism.cubism.model.write`
- `turboism.action.register`
- `turboism.ui.dialog.contribute`
- `turboism.ui.menu.contribute`
- `turboism.ui.status.notify`
- `turboism.event.subscribe`
- `turboism.cubism.model.observe`
- `turboism.cubism.project.read`

## Privacy and data

Works locally; no network, file export or persistent settings.

## Status and limitations

Release candidate. The preview and both native deformer icon types were verified in Cubism 5.3.03 (12 native icon cells, no text fallbacks). Full rename/Undo validation across supported versions remains pending. Duplicate display names are allowed; IDs stay unchanged. The batch uses one native Undo transaction.

## Troubleshooting

Open a model first. If you switch models or change hierarchy, names or parameter bindings while the preview is open, cancel and reopen it. Confirmation rejects a stale preview. For failed transactions, check the plugin log and the reported transaction outcome.

## Changelog

### 0.69.0

- Upgrade into a unified multi-object batch rename workbench supporting Parts, Deformers, ArtMeshes, and Parameters with composable rules alongside deformer auto-derivation.
- Raise the minimum Turboism API to `[0.70.20,)` for the multi-object batch rename SDK and window factory APIs.

### 0.68.9

- Refresh the install-and-enable section so it states the current bundled and Plugin Market delivery.

### 0.68.8

- Complete public API Javadoc coverage and enforce strict doclint compliance.

### 0.68.7

- Compatibility and runtime maintenance updates for Turboism 0.70.19.

### 0.68.6

- Republish the plugin archive for Turboism 0.70.18.

### 0.68.5

- Enable full batch rename features on Cubism 5.0.

### 0.68.4

- Update the Cubism 5.3.05 compatibility declaration.

### 0.68.1

- Raised the minimum Turboism API to [0.70.20,), matching the SDK members this plugin uses.

### 0.1.0

- Initial release.

## Support and license

[Report issues](https://github.com/turboism/Turboism/issues). Distributed under the repository license.
