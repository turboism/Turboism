---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.viewport-temp-snapshot-bar
version: 0.70.20
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: snapshot, ghosting, onion-skin, viewport, modeling
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: none
---

# Viewport Temp Snapshot Bar

> **Official Turboism plugin** · **Status: Preview**

Adds a purely event-driven temporary snapshot control bar directly above the Live2D Cubism modeling canvas for 4-slot pose capture, one-click ghosting toggle, and instant hide across all 21 reviewed Cubism Editor versions (`5.0.00`–`5.3.05`).

| Detail | Value |
|---|---|
| Version | `0.70.20` |
| Plugin ID | `dev.turboism.plugin.viewport-temp-snapshot-bar` |
| Category | `workflow` |
| Tags | snapshot, ghosting, onion-skin, viewport, modeling |
| Requires Cubism | Yes |
| Interface | `none` |
| License | Project License |

## What it does

- Mounts a compact declarative `HorizontalStripView` above the modeling canvas with 4 temporary snapshot slot chips (`1`–`4`), a `Hide` chip, and a compact `Snap` action menu.
- Visually distinguishes all 4 slot states: empty (`S1 ○`), saved (`S1`), currently visible (`S1 ●`, emphasized), and capture pending on next render pass (`S1...`).
- Click an empty slot to capture the current modeling canvas (`save(slotIndex)`), click a saved slot to toggle its overlay (`toggle(slotIndex)`), Shift+Click or Right-Click any slot to overwrite it (`save(slotIndex)`), and click `Hide` to clear the active overlay (`hide()`).
- Registers rebindable global commands and default shortcuts (`Ctrl+Alt+1`..`4` to toggle slots, `Ctrl+Alt+Shift+1`..`4` to save slots, `Ctrl+Alt+0` to hide, `Ctrl+Alt+R` to refresh) automatically indexed by the Command Palette.
- Updates purely from `ModelingTempSnapshotLifecycleEvent.After`, `ProjectDocumentLifecycleEvent.After`, and host UI readiness events with zero polling timers, and fails closed by automatically hiding outside modeling views.

## Requirements and compatibility

- Turboism API `[0.70.20,)`
- Live2D Cubism Editor `5.0.00` – `5.3.05`
- **Distribution & installation:** Distributed exclusively via the official **Turboism Plugin Marketplace / Plugin Directory** (`turboism-plugin-directory`). Not bundled in standard Turboism release packages or installers.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

- This plugin is distributed **exclusively via the official Turboism Plugin Marketplace / Plugin Directory** and is not bundled in standard Turboism release packages or the installer bundle.
- Open **Turboism → Plugin Management → Marketplace** (or download from the official Plugin Directory), install **Viewport Temp Snapshot Bar**, enable it, and restart Cubism Editor if prompted.

## How to use

1. Open any modeling document in Live2D Cubism Editor.
2. Click an empty slot (`S1 ○`–`S4 ○`) or press `Ctrl+Alt+Shift+1`–`4` to capture the current modeling canvas into that slot.
3. Click a saved slot (`S1`–`S4`) or press `Ctrl+Alt+1`–`4` to toggle its temporary snapshot overlay for pose or symmetry comparison.
4. Shift+Click or Right-Click any slot to overwrite it with the current canvas, or click **Hide** (`Ctrl+Alt+0`) to hide the active overlay.
5. Open the **Snap ▾** menu to save any slot directly or manually refresh snapshot state (`Ctrl+Alt+R`) if you used Cubism's native menus.

## Capabilities

- `cubism.model.read`: Reads active modeling-view temporary snapshot slot state and availability.
- `cubism.model.write`: Saves, toggles, and hides native modeling-view temporary snapshot slots.
- `ui.toolbar.main.contribute`: Mounts the declarative temporary snapshot control strip above the modeling canvas.

## Permissions

- `turboism.action.register` (`application`): Register global temporary snapshot slot toggle, slot save, hide, and refresh actions and shortcuts.
- `turboism.ui.toolbar.main.contribute` (`application`): Mount the declarative temporary snapshot control strip above the modeling canvas.
- `turboism.cubism.model.read` (`application`): Read active modeling-view temporary snapshot slot state and availability.
- `turboism.cubism.model.write` (`application`): Save, toggle, and hide native modeling-view temporary snapshot slots.
- `turboism.cubism.project.read` (`application`): Observe document switches and closes to refresh or hide the temporary snapshot strip.
- `turboism.event.subscribe` (`application`): Subscribe to temporary snapshot and document lifecycle events for purely event-driven refresh.

## Privacy and data

- Operates entirely locally inside the Cubism Editor process.
- Collects, stores, or transmits no user data, model content, or telemetry.

## Status and limitations

- Status: Preview.
- Requires an active Cubism modeling view; automatically hides when viewing animation timelines or when no document is open.
- Does not intercept Cubism's native temporary snapshot menu items or native shortcuts; use the **Refresh Snapshot State** action (`Ctrl+Alt+R` or via **Snap ▾**) to resync if changed via native menus.

## Troubleshooting

- If the temporary snapshot bar is hidden, switch to an active modeling document view.
- Disabling the plugin immediately unmounts the top canvas strip and disposes all event subscriptions and action registrations.

## Changelog

### 0.70.20

- Initial release of Viewport Temp Snapshot Bar with 4-slot status chips, one-click capture/toggle/hide, Shift+Click / Right-Click overwrite, global shortcuts, event-driven lifecycle sync, and 5-locale i18n.

## Support and license

- Report issues and feature requests on the [Turboism issue tracker](https://github.com/turboism/Turboism/issues).
- Licensed under the Turboism Project License.
