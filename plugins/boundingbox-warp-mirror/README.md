---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.boundingbox-warp-mirror
version: 0.68.8
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: deformer, warp, editing, symmetry, boundingbox
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: none
---

# BoundingBox Warp Mirror

> **Official Turboism plugin** · **Status: Preview**

Ports the legacy BoundingBox overlay mirror workflow: an overlay button opens a
mirror-direction dialog and applies a one-shot, whole-object mirror to every selected
Warp Deformer. It complements `warp-deformer-alt-symmetry` (the interactive Alt drag
mirror), which is untouched by this plugin.

| Detail | Value |
|---|---|
| Version | `0.68.8` |
| Plugin ID | `dev.turboism.plugin.boundingbox-warp-mirror` |
| Category | `modeling` |
| Tags | deformer, warp, editing, symmetry, boundingbox |
| Requires Cubism | Yes |
| Interface | `none` |
| License | Project License |

## What it does

- Contributes one button to the native bounding-box overlay (`boundingbox-warp-mirror.mirror`).
- Clicking it opens a modal direction chooser with four directions — Left → Right,
  Right → Left, Top → Bottom, Bottom → Top — plus the「不影响子物体」"do not affect
  child objects" checkbox (checked on first use, loaded at plugin startup, and persisted on toggle).
- Confirming mirrors the entire control-point grid of each selected Warp Deformer.
  Cancelling performs no write.
- With preservation enabled, every descendant (ArtMesh, nested Warp, and Rotation
  deformer) keeps its current canvas geometry; when the runtime cannot prove that
  guarantee it rejects the operation instead of silently skipping descendants.
- Parent write plus all descendant compensations commit inside one host transaction —
  a single Undo entry — and failures roll back with a typed, user-visible reason.

## Requirements and compatibility

- **SDK API range:** `[0.70.19,)`.
- Requires a running Cubism Editor session backed by the Turboism runtime.
- Requires the exact verified Editor model slice; on unsupported host versions the
  service reports `UNAVAILABLE` and the overlay button still renders.
- Direction labels describe the actual result; the legacy dialog's inverted left/right
  wiring is intentionally corrected.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This official plugin is bundled with Turboism and is available through **Plugin Market**. Enable, disable or uninstall it in **Plugin Management**; the overlay button appears while the plugin is enabled.

## How to use

1. Select one or more Warp Deformers (parents are applied before children).
2. Click the mirror button on the bounding-box overlay.
3. Pick a direction, keep or clear「不影响子物体」, and confirm.
4. Blocked or failed targets are listed in a notice; nothing is written for them.

## Capabilities

- `cubism.deformer.read`
- `cubism.deformer.warp-mirror`

## Permissions

- `turboism.cubism.model.read`
- `turboism.cubism.model.write`
- `turboism.ui.overlay.contribute`
- `turboism.config.plugin.read`
- `turboism.config.plugin.write`

## Privacy and data

The plugin reads live selection and model geometry, stores only the
preserve-descendants checkbox preference in plugin config, and sends nothing anywhere.

## Status and limitations

- Preview status. Whole-object mirroring only — control-point subsets are not
  supported. ArtMesh and Rotation Deformers are never mirror targets.
- Rejects locked targets/descendants, Glue-bearing models, non-stored keyform edit
  contexts, degenerate grids, and unsolvable compensation instead of weakening the
  preservation guarantee.

## Troubleshooting

- Button does nothing on click: check that at least one Warp Deformer is selected.
- A target is reported blocked: read the typed reason in the notice (lock state, Glue
  presence, interpolated edit context, or unsolvable compensation).

## Changelog


### 0.68.8

- Migrate settings persistence to the shared `:plugins:shared:settings-binding` module.
### 0.68.7

- Name the Plugin Market delivery in the install-and-enable section alongside the bundled installer.

### 0.68.6

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.5

- Migrate `MirrorDirectionDialog` colors to shared `TurboismThemeTokens` for light and dark host themes with live Look and Feel updates and raise the SDK API floor to `[0.70.19,)`.
- Parent modal dialogs and notices to the active Cubism Editor window via `TurboismWindowFactory.editorOwner()`.

### 0.68.4

- Remember the preserve-descendants option between mirror operations.

### 0.68.3

- Update the Cubism 5.3.05 compatibility declaration.

### 0.68.0

- Align README metadata with the plugin descriptor.

### 0.1.0

- Initial release.

## Support and license

Project License. Report issues through the standard Turboism support channel.
