---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.texture-atlas-folders
version: 0.68.7
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: texture-atlas, packing, auto-layout
turboismApi: "[0.67.4,)"
requiresCubism: true
interface: swing
---

# Folder Atlas Layout

> **Official Turboism plugin** · **Status: Preview**

Creates texture pages by top-level Part folders, recursively splitting overflowing folders. Packing algorithms are discovered from the live registry; no specific algorithm plugin is required.

| Detail | Value |
|---|---|
| Version | `0.68.7` |
| Plugin ID | `dev.turboism.plugin.texture-atlas-folders` |
| Category | `modeling` |
| Tags | texture-atlas, packing, auto-layout |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

Creates texture pages by top-level Part folders, recursively splitting overflowing folders. Packing algorithms are discovered from the live registry; no specific algorithm plugin is required.

## Requirements and compatibility

Requires Java 17+, Turboism API [0.67.4,), an active editable Cubism model. Enable at least one algorithm that supports complete-atlas layout.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This official plugin is bundled with Turboism and is available through **Plugin Market**. Enable, disable or uninstall the installed plugin in **Plugin Management**. Enable a complete-atlas algorithm plugin, such as MaxRects-BSSF, Bitmask Nesting or Dalsoo.

Bitmask Nesting and Dalsoo use material-local mesh contours when available, with an explicit full-image rectangle fallback for unsupported sources. Packing preserves source size without rotation. Folder order guides grouping; spare space is reused across folders and overflowing leaves are filled greedily before new pages are created.

## How to use

Open **Turboism → Arrange Atlas by Part Folders**. Choose the maximum texture edge (1024, 2048, 4096 or 8192), algorithm, margin, padding and automatic page sizing. The operation replaces the complete atlas as one undoable edit; page order follows the Parts tree.


For a newly imported PSD without an atlas, the operation creates the output pages directly without native initial placement. It generates the texture images and commits the result in one undoable edit; opening the atlas editor to confirm is unnecessary.

## Capabilities

- `cubism.texture-atlas.layout`
- `cubism.model.read`
- `ui.menu.contribute`
- `ui.status.notify`

## Permissions

- `turboism.action.register`
- `turboism.ui.menu.contribute`
- `turboism.ui.status.notify`
- `turboism.cubism.model.read`
- `turboism.cubism.model.write`

## Privacy and data

Reads the active model and writes its atlas layout in the Editor. This plugin does not upload model data or make network requests.

## Status and limitations

Preview. Current-page-only algorithms are listed but disabled for complete-atlas layout. The menu remains available independently of MaxRects; an enabled complete-atlas algorithm is still required.

## Troubleshooting

If no algorithm is available, enable a compatible algorithm plugin. If no atlas is open, create or open one for the active model. Use Undo to restore the previous layout.

## Changelog

### 0.68.7

- Refresh the install-and-enable section so it states the current bundled and Plugin Market delivery.

### 0.68.6

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.5

- Add Cubism 5.0-5.1 texture atlas compatibility and runtime maintenance updates for Turboism 0.70.19.

### 0.68.4

- Enable full folder layout features on Cubism 5.0.

### 0.68.3

- Update the Cubism 5.3.05 compatibility declaration.

### 0.68.0

- Align README metadata with the plugin descriptor.

### 0.1.0

- Initial release.

## Support and license

Report reproducible issues at https://github.com/turboism/Turboism/issues with the Editor version and selected algorithm. Covered by the repository Project License.
