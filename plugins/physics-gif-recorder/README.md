---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.physics-gif-recorder
version: 0.1.4
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: physics, simulation, recording
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# Physics GIF Recorder

> **Official Turboism plugin** · **Status: Preview**

Records the focused Physics Simulator preview surface with lossless RGBA PNG staging and exports numbered PNG sequences, true-color RGBA APNG, or GIF animations with configurable scaling, frame rate, background color options, and optional Gifsicle size optimization.

| Detail | Value |
|---|---|
| Version | `0.1.4` |
| Plugin ID | `dev.turboism.plugin.physics-gif-recorder` |
| Category | `modeling` |
| Tags | physics, simulation, recording |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

- **Preview control strip:** Attaches a control strip above the focused Physics Settings preview using event-driven `PreviewFrameService.subscribeFocusChanges` with **Record / Pause / Resume**, **Stop**, **Discard**, an **FPS** selector (1–50, default 30), and a status indicator.
- **Configurable shortcuts:** Registers default shortcuts (**F7** record/pause/resume, **Shift+F7** pause, **F8** stop/export, **F9** discard) scoped to the focused Physics preview.
- **Lossless RGBA PNG staging & ordered parallel export:** Captures the model framebuffer directly without UI overlays or the control strip, using an asynchronous `captureRaw` frame staging pipeline (`AsyncFrameStagingPipeline`) to stage lossless RGBA PNG frames on disk with configurable disk-space limits while omitting paused time from exported frames, and processes frames through an ordered parallel export pipeline (`OrderedParallelFramePipeline`) during export.
- **PNG sequence, true-color APNG, and GIF export:** Opens the **Export recording** settings dialog with format selection (numbered PNG sequence, true-color RGBA APNG without 256-color quantization, or GIF), transparent or solid background color options, percentage scaling, pixel width/height inputs, and an aspect-ratio lock, while reporting event-driven progress (`Encoding {0}/{1}` and `Optimizing {0}/{1}`) on the control strip.
- **Optional Gifsicle size optimization:** Supports **Optimize to target size** (default 20 MB, where 1 MB = 1,000,000 bytes) using a local `gifsicle` binary, preserving frame timing while reducing palette or scale as needed.
- **Safe cancellation, discard confirmation, and retry:** Supports safe cancellation while an export is running, asks for confirmation before discarding recorded frames, preserves captured frames on export failure or cancellation so you can retry, remembers the last export directory, and deletes temporary files on confirmed discard, preview close, or plugin disable.

## Requirements and compatibility

- **SDK API range:** `[0.70.19,)`.
- **Cubism:** Requires Cubism. Turboism admits reviewed Editor builds `5.0.00` through `5.3.05`; this plugin requires `PreviewFrameService` and the declared preview capture capability.
- **Interface mode:** `swing`.
- **External tool (optional for GIF optimization):** Install **Gifsicle** locally on `PATH`, specify its path in the export dialog, or pass `-Dturboism.gifsicle.path=<path>`. No executable is downloaded automatically.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

1. Install this plugin through Turboism's official release packaging, **Plugin Market**, or **Plugin Management**.
2. Enable **Physics GIF Recorder** in **Plugin Management**.
3. Open **Modeling → Open Physics/Scene Blending Settings** and focus the preview surface.

## How to use

1. Set the desired **FPS** (1–50, default 30) on the control strip above the Physics preview.
2. Click **Record** (or press **F7**) to start capturing; click **Pause** (**F7** or **Shift+F7**) to pause and **Resume** (**F7**) to continue. Keep the preview open and unresized while recording.
3. Click **Stop** (**F8**) to open the **Export recording** settings dialog, or **Discard** (**F9**) and confirm the prompt to delete the recording without exporting.
4. Choose a numbered PNG sequence, true-color RGBA APNG, or GIF, select a transparent or solid background color, configure dimensions or percentage scaling, optionally enable **Optimize to target size** (for GIF), and select a save location. Follow event-driven `Encoding {0}/{1}` and `Optimizing {0}/{1}` progress updates on the control strip, or cancel/discard safely if needed.

## Capabilities

| Capability | Why it is declared |
|---|---|
| `cubism.preview.capture` | Reads frames from the focused preview surface and places the plugin's recording control strip on it. |

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.action.register` | `application` | Register GIF recording, pause, stop, and discard actions with configurable shortcuts. |
| `turboism.file.read` | `application` | Checks the remembered GIF export directory and the exported file size. |
| `turboism.file.write` | `application` | Writes lossless RGBA PNG staging frames, temporary encoder output, and the exported PNG sequence, APNG, or GIF files. |
| `turboism.ui.viewport.read` | `application` | Reads frames from the focused preview surface so the recording strip follows it and captures frames. |
| `turboism.process.run` | `application` | Runs the user-supplied Gifsicle executable to optimize an exported GIF to the requested size. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Stages lossless RGBA PNG frames in a temporary capture directory during recording (protected by configurable disk-space limits), writes the exported PNG sequence, true-color RGBA APNG, or GIF output to the chosen path, and remembers the last successful export directory in local user preferences. Does not alter `.cmo3` project files.

### Telemetry

No telemetry is sent by this plugin. Plugin lifecycle and failure records can appear in Turboism's session log and Cubism's host log with the plugin ID attached.

## Status and limitations

- **Status:** Preview.
- Requires a focused preview surface provided by `PreviewFrameService`.
- Resizing or closing the preview while recording stops capture and cleans up temporary buffers.
- GIF target-size optimization requires a locally installed `gifsicle` binary.

## Troubleshooting

| Symptom | What to check |
|---|---|
| Control strip does not appear | Confirm the Physics Settings preview is focused and the plugin is enabled. Check the session log for `PreviewFrameService` availability. |
| Shortcuts do not trigger | Verify focus is inside the Physics Settings preview window and check for conflicting bindings in shortcut settings. |
| GIF optimization fails | Confirm `gifsicle` is on `PATH`, set its path in the export dialog, or pass `-Dturboism.gifsicle.path=<path>`. |
| Export fails due to disk or permission errors | Choose a writable output directory; captured frames remain available until you discard or close the preview. |

## Changelog

### 0.1.4

- Stage lossless RGBA PNG frames directly during recording with configurable disk-space limits, add numbered PNG sequence export, encode true-color RGBA APNG without 256-color quantization, and add transparent/solid background color options in the export dialog.
- Restore the asynchronous `captureRaw` frame staging pipeline (`AsyncFrameStagingPipeline`) and add ordered parallel frame export (`OrderedParallelFramePipeline`) across PNG sequence, APNG, and GIF encoders.
- Add safe export cancellation, secondary confirmation before discarding recorded frames (including while exporting), event-driven encoding and optimization progress updates (`Encoding {0}/{1}` and `Optimizing {0}/{1}`), and update the export dialog title to **Export recording**.

### 0.1.3

- Optimize `ApngEncoder` by reusing per-frame working buffers, adding direct raster read fast paths for indexed and packed-int frames, and writing `fdAT` chunks without copying compressed frame buffers.

### 0.1.2

- Name the Plugin Market delivery in the install-and-enable section alongside the bundled installer.

### 0.1.1

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.1.0

- Initial standalone release split from `physics-editor`, using event-driven `PreviewFrameService.subscribeFocusChanges` and supporting GIF and APNG export with optional Gifsicle optimization.

## Support and license

- **Project website:** [https://turboism.dev](https://turboism.dev)
- **Publisher:** Turboism Contributors
- **License:** Project License
- **Plugin ID:** `dev.turboism.plugin.physics-gif-recorder`
