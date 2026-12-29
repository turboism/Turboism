---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.scene-palette-enhancer
version: 0.68.7
kind: feature
status: preview
delivery: store-candidate
category: appearance
tags: scene, palette, enhancement, animation, loop
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# Scene Palette Enhancer

> **Official Turboism plugin** · **Status: Preview**

Adds natural sorting and persistent manual row ordering to Cubism's Scene palette.

| Detail | Value |
|---|---|
| Version | `0.68.7` |
| Plugin ID | `dev.turboism.plugin.scene-palette-enhancer` |
| Category | `appearance` |
| Tags | scene, palette, enhancement, animation, loop |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

- Cycles Scene palette sorting through ascending, descending, and manual order.
- Supports manual row dragging and displays header sort markers.
- Persists manual order per opaque scene scope and merges it with newly discovered live rows.
- Provides an interactive **Cyclic Loop Phase Offset** dialog under the **Turboism** menu with analytical Bezier subdivision, multi-attribute cascade offsets, dry-run preview, and single-Undo commit.

## Requirements and compatibility

- **SDK API range:** `[0.70.20,)`.
- **Cubism:** Requires Cubism. The Scene palette bridge is admitted for the exact reviewed Editor artifacts listed in the compatibility block below; any other artifact fails closed. All 23 Scene-specific private UI selectors were verified structurally against every exact reviewed artifact (member names, descriptors and access flags matching on each jar), and binding re-verifies them against the loaded host at attach time.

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

1. Open Cubism's Scene palette and use the column header to cycle sort modes.
2. Switch to manual order and drag rows into the desired sequence.
3. Return to the same scene scope to restore the persisted manual order.

## Capabilities

No capabilities are declared in the plugin manifest.

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.file.read` | `application` | Restores per-project Scene palette manual order. |
| `turboism.file.write` | `application` | Persists per-project Scene palette manual order. |
| `turboism.event.subscribe` | `application` | Registers generated annotation subscribers. |
| `turboism.ui.scene-table.observe` | `application` | Observes Runtime-owned Scene palette snapshots, header clicks, and reorder changes. |
| `turboism.action.register` | `application` | Registers the Cyclic Loop Phase Offset action. |
| `turboism.ui.menu.contribute` | `application` | Contributes the Cyclic Loop Phase Offset menu item under the Turboism menu. |
| `turboism.cubism.model.read` | `application` | Reads the active animation scene and runs dry-run cyclic phase-offset previews. |
| `turboism.cubism.model.write` | `application` | Applies cyclic loop phase offsets to the active animation scene in a single native Undo step. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Atomically stores a versioned `# turboism.scene.manual-order v1` header followed by newline-separated item IDs in plugin state files named `manual-order-<scopeId>.txt`. Legacy headerless files remain readable. Truncated or unknown future formats fail closed. The scope ID must be an opaque 64-character lowercase hexadecimal value; project paths are not stored by this plugin.

### Telemetry

No telemetry is sent by this plugin.

Plugin lifecycle and failure records can appear in Turboism's session log and Cubism's host log with the plugin ID attached.

## Status and limitations

- **Status:** Preview.
- Requires a supported Scene table service. If storage is unavailable, sorting can continue without persistent manual order.
- Stored IDs are reconciled with current rows: missing rows drop out and new rows are appended.

## Troubleshooting

| Symptom | What to check |
|---|---|
| Sorting controls are absent | Confirm the plugin is enabled and the current host exposes the Scene table service. |
| Manual order is not restored | Confirm the same scene scope is active and inspect state-storage diagnostics. |
| New rows appear at the end | This is expected when a stored manual order is merged with newly created scene items. |

## Changelog

### 0.68.7

- Add the interactive Cyclic Loop Phase Offset dialog with analytical Bezier subdivision, multi-attribute cascade offsets, dry-run preview, and single-Undo commit.

### 0.68.6

- Refresh the install-and-enable section so it states the current bundled and Plugin Market delivery.

### 0.68.5

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.4

- Harden manual-order persistence with bounded reads and atomic writes.

### 0.68.3

- Update the Cubism 5.3.05 compatibility declaration.

### 0.68.0

- Align README metadata with the plugin descriptor.

### 0.1.0

- Initial release.

## Support and license

- **Project website:** [https://turboism.dev](https://turboism.dev)
- **Publisher:** Turboism Contributors
- **License:** Project License
- **Plugin ID:** `dev.turboism.plugin.scene-palette-enhancer`
