---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.physics-runtime-parameter-monitor
version: 0.1.2
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: physics, simulation
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# Physics Runtime Parameter Monitor

> **Official Turboism plugin** · **Status: Preview**

Adds a collapsible native input and output parameter overview above the Cubism Physics Simulator parameter list and persists section collapse states across editor restarts.

| Detail | Value |
|---|---|
| Version | `0.1.2` |
| Plugin ID | `dev.turboism.plugin.physics-runtime-parameter-monitor` |
| Category | `modeling` |
| Tags | physics, simulation |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

- **Live parameter overview:** Inserts a native-control overview above the Physics Simulator parameter list via `HostPanelSurfaceService`, displaying the current group name, its input parameters, and live output parameters across all groups in amber, blue, and green tinted sections.
- **Native parameter row reuse:** Reuses Cubism's native parameter row widgets so slider edits flow directly through the host parameter model and live outputs refresh continuously.
- **Independent section collapse:** Lets you collapse or expand the input and output sections independently to save vertical space.
- **Persisted collapse state:** Saves input and output collapse toggles in user preferences and restores them automatically on subsequent editor startups.
- **Clean lifecycle teardown:** Removes the contributed panel surface cleanly when disabled or hot-reloaded.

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

1. Install this plugin through Turboism's official release packaging, **Plugin Market**, or **Plugin Management**.
2. Enable **Physics Runtime Parameter Monitor** in **Plugin Management**.
3. Open **Modeling → Open Physics/Scene Blending Settings** in Cubism Editor.

## How to use

1. Open the Physics/Scene Blending Settings window for the active model.
2. View the parameter overview panel above the simulator's parameter list to see the active group's name, its input sliders, and live output parameters from every group.
3. Drag native input sliders to drive physics responses directly while watching output values update in real time.
4. Click the input or output section headers to collapse or expand each section; your collapse preference persists across restarts.

## Capabilities

No capabilities are declared in the plugin manifest.

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.cubism.model.write` | `application` | Displays native Physics Simulator input and output parameter rows that write slider edits back to the host model. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Stores only the two boolean section collapse states (`inputsCollapsed` and `outputsCollapsed`) in standard Java user preferences (`turboism/plugin/physics-runtime-parameter-monitor`). Does not alter `.cmo3` project files.

### Telemetry

No telemetry is sent by this plugin. Plugin lifecycle and failure records can appear in Turboism's session log and Cubism's host log with the plugin ID attached.

## Status and limitations

- **Status:** Preview.
- Requires an active `HostPanelSurfaceService` on the Cubism host.
- Displays live simulation state and edits parameters through Cubism's native rows; it does not replace or modify the physics solver.

## Troubleshooting

| Symptom | What to check |
|---|---|
| Overview panel does not appear | Confirm the plugin is enabled before opening Physics Settings, or close and reopen the window. Check the session log for `HostPanelSurfaceService` availability. |
| Collapse state resets after restart | Verify that the OS user preferences store is writable and check the session log for preference backing-store warnings. |
| Output parameters do not move | Confirm the active physics group is enabled and the simulator is running. |

## Changelog

### 0.1.2

- Name the Plugin Market delivery in the install-and-enable section alongside the bundled installer.

### 0.1.1

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.1.0

- Initial standalone release split from `physics-editor`, built on `HostPanelSurfaceService` with persisted input and output section collapse states.

## Support and license

- **Project website:** [https://turboism.dev](https://turboism.dev)
- **Publisher:** Turboism Contributors
- **License:** Project License
- **Plugin ID:** `dev.turboism.plugin.physics-runtime-parameter-monitor`
