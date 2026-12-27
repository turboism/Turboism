---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.mcp
version: 0.68.41
kind: feature
status: preview
delivery: store-candidate
category: integration
tags: mcp, automation, external-tools
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# Turboism MCP Server

> **Official Turboism plugin** · **Status: Preview**

Runs a token-gated MCP Streamable HTTP server on the local loopback interface, plus a stdio bridge so MCP clients need no credential handling.

| Detail | Value |
|---|---|
| Version | `0.68.41` |
| Plugin ID | `dev.turboism.plugin.mcp` |
| Public catalog | 215 tools · 24 resources · 2 templates · 11 prompts |
| Requires Cubism | Yes |
| Interface | `swing` |

## What it does

- Exposes typed, domain-level model-object, parameter, binding, history, and Editor-command tools.
- Exposes active-document, model, workspace, Cubism Core, and sanitized runtime diagnostics as JSON resources, plus bundled Live2D modeling, advanced-rigging, face-refinement, concepts, Cubism 5 advanced-feature, animation, and Turboism plugin-development references as Markdown resources.
- Provides workflow prompts for inspection, diagnostics, editing, recovery, and bounded Editor automation.
- Serves only loopback clients and enforces origin, body-size, protocol, session, and rate limits.
- Gates mutating tool calls and session close behind a per-user bearer token that the stdio bridge supplies automatically.
- Publishes a credential-free stdio launch descriptor (the running JVM's launcher, the plugin classpath, the bridge main class, and the state directory) through the runtime connection boundary, so bundled consumers such as the ACP plugin attach agents to a precompiled bridge without handling the token.

## Requirements and compatibility

- **SDK API range:** `[0.70.20,)`.
- **Cubism:** Turboism currently admits exact reviewed Editor artifacts listed in the compatibility block below. A host-facing resource fails closed when its public SDK capability is unavailable; it never fabricates an empty success.
- **Transport:** MCP Streamable HTTP using protocol `2025-11-25`, with compatibility negotiation for the supported earlier protocol versions.
- **Interface mode:** `swing`, with a local connection-details window.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.3.05.
- Alpha composition (blend modes) only on 5.3.00–5.3.05（[Cubism 5.3.00 added Blend modes (independent RGB & Alpha composition)](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- Drawable alpha composition writes only on 5.3.00–5.3.05（[Cubism 5.3.00 added Blend modes (independent RGB & Alpha composition)](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- Part clipping mask IDs only on 5.3.00–5.3.05（[Cubism 5.3.00 added Part offscreen drawing (part opacity and clipping masks)](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- Part alpha composition writes only on 5.3.00–5.3.05（[Cubism 5.3.00 added Blend modes (independent RGB & Alpha composition)](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- Part clipping mask writes only on 5.3.00–5.3.05（[Cubism 5.3.00 added Part offscreen drawing (part opacity and clipping masks)](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- Part opacity writes only on 5.3.00–5.3.05（[Cubism 5.3.00 added Part offscreen drawing (part opacity and clipping masks)](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- Auto sway (yure) not on 5.0.00–5.0.06（[Cubism 5.1.00 added Auto sway (Yure) generation](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/)）
- Auto sway bindings not on 5.0.00–5.0.06（[Cubism 5.1.00 added Auto sway (Yure) generation](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/)）
- Auto sway config not on 5.0.00–5.0.06（[Cubism 5.1.00 added Auto sway (Yure) generation](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/)）
- Sway deformation config not on 5.0.00–5.0.06（[Cubism 5.1.00 added Auto sway (Yure) generation](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/)）
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

1. Install and enable the plugin through Turboism's official release packaging and **Plugin Management**.
2. Open **Turboism → MCP Connection**. This window shows the current local address and bounded process-local connection/request history.
3. Copy the **Stdio client config** line into a local MCP client (recommended), the HTTP **Address** into a direct-HTTP client, or the **Agent prompt** into an agent that should configure the client itself. The default is `http://127.0.0.1:43123/mcp`. Stdio clients never see the token; direct-HTTP clients must send `Authorization: Bearer <token>` (contents of `mcp.token` in the plugin state directory) for mutating tool calls and session close.
4. Keep the window open when diagnosing a client connection; use **Refresh** to load the newest history entries.
5. Programmatic local consumers may still read the owner-protected `mcp-connection.json` from the per-user plugin state directory.
6. Complete `initialize`, retain `MCP-Session-Id`, send `notifications/initialized`, and include the negotiated protocol version on later requests.

Turboism binds the transport to loopback, rejects unsafe connection-file paths, verifies owner and file type, avoids following symbolic links, and uses owner-only permissions where the platform exposes them. The visible history never includes MCP session IDs and is discarded when the process exits.

## How to use

Connect a local MCP client with the configuration shown in **Turboism → MCP Connection**, initialize the session, then use the catalog below. Start with read resources and prompts; invoke write tools only after reviewing the requested operations and their permission scope.

### Common coding agents

**stdio (recommended)** — the plugin publishes `TurboismMcpBridge.java` next to `mcp.token` in its state directory; the bridge relays stdio frames to the loopback endpoint with the bearer token attached. Bundled in-process consumers such as the ACP plugin instead launch the precompiled bridge class shipped inside this plugin JAR with the state directory as an argument, which also works on JREs without `jdk.compiler`. The connection window shows the exact, copyable line:

```json
{
  "mcpServers": {
    "turboism": {
      "command": "java",
      "args": ["<plugin-state-dir>/TurboismMcpBridge.java"]
    }
  }
}
```

**Claude Code (HTTP)**

```bash
claude mcp add --transport http turboism \
  http://127.0.0.1:43123/mcp
```

Direct-HTTP clients keep working for read-only methods; mutating tool calls and session close also need the header `Authorization: Bearer <token>`, where `<token>` is the contents of `mcp.token` in the plugin state directory.

Equivalent Claude Code JSON configuration:

```json
{
  "mcpServers": {
    "turboism": {
      "type": "http",
      "url": "http://127.0.0.1:43123/mcp"
    }
  }
}
```

**Visual Studio Code**

```json
{
  "servers": {
    "turboism": {
      "type": "http",
      "url": "http://127.0.0.1:43123/mcp"
    }
  }
}
```

**Codex CLI**

Add:

```toml
[mcp_servers.turboism]
url = "http://127.0.0.1:43123/mcp"
```

## Public MCP catalog

### Tools

| Tool | Purpose |
|---|---|
| `turboism.model_objects.read` | Reads bounded active model objects and returns the CAS `state` (`documentId`, `modelId`, `historyGeneration`, `historyRevision`) for guarded writes. |
| `turboism.model_objects.write` | Applies ordered create, rename, reparent, and delete operations with `expectedState` CAS validation (`transactionEligible: true`; `delete` requires `confirmDelete: true`). |
| `turboism.parameters.write` | Applies typed parameter value, creation, group, native `labelColor`, and optional `labelTextColor` operations with `expectedState` CAS validation (`transactionEligible: true`). |
| `turboism.parameters.update_definition` | Updates an existing parameter definition with `expectedState` CAS validation (`transactionEligible: true`). |
| `turboism.parameters.structure.read` | Read bounded parameter folder mixed order, definitions and explicit Combined metadata. |
| `turboism.parameters.structure.plan` | Preview sequential folder/parameter organization edits, created references and exact deletion effects. |
| `turboism.parameters.structure.apply` | Conditionally apply a session plan inside one owned native authoring transaction. |
| `turboism.parameters.structure.result` | Read retained operation results without host reads. |
| `turboism.authoring.meshes.triangulate` | Preview detached native triangulation; return actual reordered positions/indices without inferred UV mapping. |
| `turboism.authoring.meshes.create_plan` | Plan new source/default meshes with explicit parent, normalized UVs and optional image binding. |
| `turboism.authoring.meshes.create` | Create the batch and optionally bind images in one owned transaction with scoped CAS/readback. |
| `turboism.authoring.meshes.create_result` | Read retained creation outcome without host reads. |
| `turboism.documents.read` | Read bounded project document identities, including empty sessions, without paths. |
| `turboism.documents.activate` | Select a single-view model tab on Cubism 5.3. |
| `turboism.documents.close` | Close only a clean, active model with an existing file and one view. |
| `turboism.documents.wait_ready` | Check stable active authoring identity once. |
| `turboism.documents.set_reference` | Capture an active source model and block MCP writes to it. |
| `turboism.documents.clear_reference` | Release this session's reference. |
| `turboism.reference.analyze` | Read the frozen structure without changing tabs. |
| `turboism.reference.match_parts` | Find unique exact part names and report ambiguity. |
| `turboism.reference.compare` | Compare names and parameter IDs against the active model. |
| `turboism.reference.transfer_parameters` | Create independent normal parameter definitions in a target model. |
| `turboism.reference.transfer_deformers` | Fit a warp grid or rotation pivot to one target part. |
| `turboism.reference.transfer_rigging` | Apply explicit mesh pairs from a matching native template in ADD mode. |
| `turboism.parameter_bindings.write` | Applies typed parameter-binding operations and native atomic transfers with `expectedState` CAS validation (`transactionEligible: true`). |
| `turboism.authoring.interpolation.read` | Reads extended parameter interpolation settings on ArtMeshes, ArtPaths, WarpDeformers, and RotationDeformers. |
| `turboism.authoring.interpolation.apply` | Writes verified `LINEAR`, `ELLIPSE`, and `SNS_CURVE` parameter interpolation settings across ArtMeshes, ArtPaths, deformers, and morphs. |
| `turboism.art_paths.read` | Reads Cubism 5.1–5.3 ArtPath metadata, control points, curve/brush settings, clipping masks, and parameter bindings. |
| `turboism.art_paths.write` | Creates, renames, edits, updates geometry/brush, or deletes Cubism 5.1–5.3 ArtPaths with `expectedState` CAS validation (`transactionEligible: true`). |
| `turboism.drawables.read` | Reads typed drawable metadata and CAS `state` for active ArtMeshes. |
| `turboism.drawables.select` | Selects explicit drawable IDs on the active model. |
| `turboism.drawables.write` | Applies typed drawable writes with `expectedState` CAS validation (`transactionEligible: true`). |
| `turboism.textures.psd.export` | Starts an authorized PSD export for an existing raw image. |
| `turboism.textures.psd.status` | Queries retained status for an asynchronous PSD round-trip job. |
| `turboism.textures.psd.replace` | Replaces an existing raw image from an authorized PSD grant. |
| `turboism.textures.psd.release` | Releases retained PSD round-trip job state. |
| `turboism.glues.read` | Lists or reads exact-version Glue authoring state and vertex weights. |
| `turboism.glues.write` | Applies one Undo-aware Glue mutation, including `set_vertex_bindings`. |
| `turboism.textures.read` | Reads bounded texture-library metadata (`rawImages`, `modelImageGroups`, `textureAtlases` with `lockedCachedAtlas`, `textureInputMode`, `previewReductionRatio`, and capabilities) and a fresh state token. |
| `turboism.textures.write` | Applies one guarded texture-library operation (including `resize_texture_atlas`, `set_texture_input_mode`, `set_preview_reduction_ratio`, and `generate_raw_images_from_atlas`) with native Undo (`transactionEligible: true`). |
| `turboism.assets.binding.read` | Read an ArtMesh authored image/atlas input and bounded registered image candidates against an authoring snapshot. |
| `turboism.assets.binding.bind` | Bind one discovered existing model image with full CAS, exact native readback and an owned SDK transaction. |
| `turboism.assets.binding.result` | Read retained historical binding results without querying the host. |
| `turboism.assets.images.register` | Start bounded PNG registration and binding from a one-use authorized READ grant; returns a retained asynchronous job. |
| `turboism.assets.images.result` | Read registration phase, content hash and historical native transaction/binding result without host reads. |
| `turboism.assets.images.cancel` | Request cooperative cancellation before native transaction admission; never interrupt admitted host work. |
| `turboism.atlas.read` | Read a bounded session-retained complete atlas snapshot. |
| `turboism.atlas.plan` | Build a deterministic shelf plan, invoke a registered third-party packing algorithm (`ALGORITHM`), or patch placements/pages (`EDIT`) without writes. |
| `turboism.atlas.apply` | Apply a complete texture-atlas layout (rectangle or rotated/scaled polygon placements) with native Undo (`transactionEligible: true`; synchronous inside transactions, async job standalone). |
| `turboism.atlas.result` | Read retained atlas job outcome without host access. |
| `turboism.atlas.cancel` | Request cancellation before native admission. |
| `turboism.atlas.window` | Inspect live Texture Atlas editor session summary, list native and third-party packing algorithms, and select the active auto-layout algorithm. |
| `turboism.export.moc.plan` | Inspect export settings/source metadata (Cubism 5.0.00–5.3.05, optional `settings.targetFormat`, `includePhysics`, `includeUserData`, `includeHitAreas`, `includePose`/`poseGroups`, `expressions`, and `settings.includeArtMeshDisplayInfo`) and issue an immutable session plan without exporting or consuming a grant. |
| `turboism.export.moc.execute` | Start official MOC/Core validation, PNG/normalized native `model3.json` (with optional `.cdi3.json`, `.physics3.json`, `.userdata3.json`, `.pose3.json`, `expressions/*.exp3.json`, and `HitAreas`) ZIP encoding, and an authorized atomic file write. |
| `turboism.export.moc.result` | Read retained export/file outcome and artifact hashes without host reads. |
| `turboism.export.moc.cancel` | Request cancellation before file-write admission. |
| `turboism.history.read` | Reads the immutable native Undo-history snapshot. |
| `turboism.history.undo` | Performs guarded Undo with generation, revision, and optional entry identities. |
| `turboism.history.redo` | Performs guarded Redo with generation, revision, and optional entry identities. |
| `turboism.transaction.execute` | Groups eligible reads and Undo-aware writes into one authoring transaction. |
| `turboism.draft.create` | Opens a session-owned staging draft pinned to the current document/model/history revision without mutating the model. |
| `turboism.draft.stage` | Validates and stages ordered transaction-eligible steps onto an open draft, incrementing its monotonic `draftSequence`. |
| `turboism.draft.preview` | Computes non-mutating candidate diffs (parameter, model-object, snapshot, and target summaries) and staleness status for a staged draft. |
| `turboism.draft.publish` | Re-verifies pinned document/model/history state and atomically commits all staged steps in a single Undo-wrapped authoring transaction (rejecting stale drafts with `STALE_STATE`). |
| `turboism.draft.cancel` | Discards an open draft and releases its session-local staging state without touching Cubism Undo history. |
| `turboism.authoring.meshes.read` | Read paged immutable ArtMesh source geometry, GUID axes/cells/forms and morph identities. |
| `turboism.authoring.meshes.evaluated.read` | Observe native last-calculated positions and GUID parameter consumption without asserting freshness. |
| `turboism.authoring.warps.read` | Read stored Warp grids, complete GUID axes/cells/forms and control points. |
| `turboism.authoring.rotations.read` | Read Rotation base angle and each stored form, with complete GUID axes/cells. |
| `turboism.authoring.keyforms.preview` | Preview the exact typed write request with full CAS, compact native-space diffs and predicted hashes. |
| `turboism.authoring.keyforms.write` | Write ordinary ArtMesh positions/draw order/opacity, Warp controls and Rotation forms with full snapshot CAS. |
| `turboism.authoring.keyforms.result` | Query a retained session-owned historical operation result without model access. |
| `turboism.render.state` | Read the active document/history/pose binding and render budgets without invoking the renderer. |
| `turboism.render.capture` | Capture a state-bound native model PNG as typed MCP image content. |
| `turboism.render.pose_grid` | Render up to nine explicit poses on a detached immutable snapshot without mutating live parameters or adding Undo entries. |
| `turboism.render.interpolation` | Inspect key intervals, parameter matrices and paths with labeled PNG sheets, individual PNGs or GIF previews. |
| `turboism.render.pose_grid.status` | Read progress and terminal state without entering the UI queue. |
| `turboism.render.pose_grid.cancel` | Request cooperative cancellation; do not interrupt a native call or restoration. |
| `turboism.render.pose_grid.result` | Read retained per-pose typed images, restoration evidence and transaction receipt. |
| `turboism.render.pose_grid.release` | Release consumed terminal images while retaining metadata and replay protection. |
| `turboism.validation.geometry` | Read-only scoped ArtMesh topology, area, aspect, winding and edge-ratio findings; no automatic repair. |
| `turboism.validation.warp` | Read-only stored/proposed Warp bilinear control-cell fold, degeneracy and reference-orientation diagnostics. |
| `turboism.validation.raster` | Inspect explicit color fractions/frame differences in session-retained pose PNG regions; no host access or artistic acceptance. |
| `turboism.rig.rotation.plan` | Read-only Rotation angle replacement on explicit one to three ordinary axes from a live-verified stored snapshot; returns a separate CAS write request. |
| `turboism.rig.warp.plan` | Preview native-coordinate landmark displacement fields for an existing one to three axis Warp grid; no write or anatomical inference. |
| `turboism.rig.mesh.plan` | Preview native stored ArtMesh vertex landmark fields and explicit XY residuals; returns a separate typed write request. |
| `turboism.authoring.masks.read` | Read a bounded ArtMesh or Cubism 5.3 Part (`kind: "art_mesh" | "part"`) clipping mask dependency snapshot with source GUIDs. |
| `turboism.authoring.masks.write` | Conditionally replace ArtMesh or Cubism 5.3 Part clipping mask lists and `invertClippingMask` in one SDK transaction. |
| `turboism.authoring.masks.result` | Query retained session-local mask operation results without waiting for UI. |
| `turboism.authoring.mirror.warp` | Mirror Warp Deformer geometry across an explicit axis without mutating stored model state. |
| `turboism.authoring.mirror.inspect` | Inspect symmetric mirror pairing and counterpart diagnostics for active model objects. |
| `turboism.authoring.mirror.apply` | Apply verified symmetric mirror updates to Warp Deformers and paired objects. |
| `turboism.authoring.mirror.art_mesh.read` | Read ArtMesh mirror counterpart candidates and symmetry metadata. |
| `turboism.authoring.mirror.art_mesh.control` | Apply bounded ArtMesh mirror symmetry controls across paired vertices. |
| `turboism.authoring.deform_paths.inspect` | Inspect native Deform Path curves and control points on ArtMeshes or Warp Deformers (optional `coordinates` for keyform curves). |
| `turboism.authoring.deform_paths.apply` | Create, update, deform, or remove native Deform Paths on ArtMeshes or Warp Deformers inside authoring transactions (`transactionEligible: true`). |
| `turboism.authoring.properties.read` | Read source visibility, lock, culling, colors, Cubism 5.3 `alphaComposition` and Part compositing properties (`maskIds`, `defaultOrder`, `shortName`, `editColor`, `sketch`), native `labelColor`, and optional `labelTextColor`. |
| `turboism.authoring.properties.write` | Batch-update source properties (including Cubism 5.3 `alphaComposition` and Part properties), native `labelColor`, and optional palette `labelTextColor` for up to 64 objects. |
| `turboism.authoring.properties.result` | Read retained source property results without entering the UI queue. |
| `turboism.files.request_grant` | Request a user-chosen session file grant asynchronously (supports `bundleScoped: true` for multi-file embedded exports). |
| `turboism.files.grant_status` | Poll authorization without waiting for the native chooser. |
| `turboism.files.revoke_grant` | Withdraw a grant and discard any late native authorization. |
| `turboism.documents.open` | Open a `.cmo3`, `.can3`, or `.psd` file with a one-use READ grant. |
| `turboism.documents.import_psd` | Import a PSD into a new modeling document. |
| `turboism.documents.reimport_psd` | Re-import an authorized PSD into the active modeling document (`REPLACE_RAW_IMAGES` or `ADD_AS_NEW_LAYERED_IMAGE`) under Undo. |
| `turboism.documents.save` | Save the expected active model in place with CAS verification. |
| `turboism.documents.save_as` | Save the expected active model to a user-authorized destination (`REJECT_EXISTING` or `REPLACE_EXISTING`). |
| `turboism.documents.csv_import_model_ids` | Import model object IDs from CSV through an authorized READ grant. |
| `turboism.documents.csv_import_parameters` | Import parameter definitions from CSV through an authorized READ grant. |
| `turboism.documents.csv_export_model_ids` | Export model object IDs to CSV through an authorized WRITE grant. |
| `turboism.documents.csv_export_parameters` | Export parameter definitions to CSV through an authorized WRITE grant. |
| `turboism.documents.import_scene_from_animation` | Import a scene from an animation file through an authorized READ grant. |
| `turboism.documents.export_as_template` | Export the active model as a `.cmo3` template through an authorized WRITE grant. |
| `turboism.documents.export_embedded_model` | Export embedded MOC3 model artifacts through a bundle-scoped WRITE grant with typed export options. |
| `turboism.documents.export_motion` | Export `.motion3.json` motion files through an authorized WRITE grant with typed export options. |
| `turboism.documents.import_motion` | Import `.motion3.json` or legacy `.mtn` motion files onto a Live2D model track through an authorized READ grant with typed import options. |
| `turboism.documents.export_physics_settings` | Export `.physics3.json` settings through an authorized WRITE grant. |
| `turboism.documents.apply_modeling_template` | Apply a `.cmo3` modeling template through an authorized READ grant. |
| `turboism.documents.replace_model` | Replace a model reference in an animation track through an authorized READ grant. |
| `turboism.documents.replace_model_resource` | Replace a model resource through an authorized READ grant. |
| `turboism.documents.inspect_part_package` | Inspect a `.cmp3` Cubism part package header and metadata through an authorized READ grant without mutating the active model. |
| `turboism.documents.export_part_package` | Export selected model parts to a reusable `.cmp3` part package through an authorized WRITE grant. |
| `turboism.documents.import_part_package` | Import a `.cmp3` Cubism part package into the active modeling document through an authorized READ grant. |
| `turboism.documents.file_result` | Read a retained native file-command outcome without waiting for UI. |
| `turboism.files.inspect` | Asynchronously observe byte count and SHA-256 through a one-use READ grant. |
| `turboism.files.inspect_result` | Read the retained bounded file observation without waiting for I/O. |
| `turboism.capabilities.read` | Reads operation effects, version support, transaction eligibility, and SDK coverage. |
| `turboism.editor_commands.execute` | Executes discoverable direct and verified typed non-file Editor commands (`canvas_settings`, `external_app_settings`, `grid_settings`, `resize_model`, `modeling_reflection`, `new_animation`, plus verified Wave 1/2 modeling and animation commands; listed dynamically in `turboism://host/editor-commands`). |
| `turboism.physics.presets` | Lists, edits, applies, and resets physics presets, and imports or exports preset XML. |
| `turboism.physics.simulate` | Simulates physics sweeps, calibrates output scale, and exchanges `.physics3.json`. |
| `turboism.physics.window` | Controls the Physics Simulator window, cursor tracking, playlists, and scene groups. |
| `turboism.animation.read` | Reads active `.can3` animation scenes, tracks, attributes, keyframes, markers, and user data events across Cubism 5.0.00–5.3.05. |
| `turboism.animation.scene.write` | Mutates animation scenes and tracks, including `addTrack`, `addChildTrack`, `setTrackUserDataEvent`, and `removeTrackUserDataEvent`. |
| `turboism.animation.keyframe.write` | Edits animation keyframes, curve types, Bezier handles, and `setAttributeProperties` (`active`/`editable`). |
| `turboism.animation.playback` | Controls animation timeline playhead, playback state, and preview range across Cubism 5.0.00–5.3.05. |
| `turboism.animation.bake` | Runs native animation bake workflows: `mode: "evaluated"` (default, 5.2.00–5.3.05) for single-attribute evaluated curve baking, or `mode: "physics"` (5.0.00–5.3.05) for non-dialog native multi-output physics-to-animation baking with two-loop settle pass, `OPTIMAL_CURVE`/`EVERY_FRAME` fitting, `ParamBreath` exclusion, optional `_COPY` scene backup, and single native Undo step. |
| `turboism.animation.form.read` | Reads Form Animation object tracks and keyframes on a Live2D model animation track (`GLOBAL` / `LOCAL` scopes). |
| `turboism.animation.form.write` | Creates, updates, or removes Form Animation keyframes on a Live2D model animation track with native Undo. |
| `turboism.effect_parameter_groups.read` | Reads Eye Blink and Lip Sync effect parameter groups across Cubism 5.0.00–5.3.05. |
| `turboism.effect_parameter_groups.apply` | Replaces Eye Blink and Lip Sync effect parameter groups with CAS validation and native Undo. |
| `turboism.motion_sync.read` | Reads active model MotionSync settings across Cubism 5.0.00–5.3.05. |
| `turboism.motion_sync.apply` | Replaces MotionSync settings or runs non-dialog WAV MotionSync baking from an authorized audio grant. |
| `turboism.rotate_3d.read` | Reads native Apply 3D Rotation Expression (`CRotate3DExtension`) bindings across Cubism 5.1.00–5.3.05 with a fresh CAS state token. |
| `turboism.rotate_3d.apply` | Applies or removes 3D Rotation bindings on deformers, ArtMeshes, or ArtPaths with `expectedState` CAS validation and standalone native Undo (`5.1.00–5.3.05`). |
| `turboism.parameter_controller.read` | Reads Cubism 5.2.00–5.3.05 Animation Parameter Controllers on the active model track and optionally exports `.paramctrl3.json`. |
| `turboism.parameter_controller.apply` | Creates, updates, removes, or imports `.paramctrl3.json` Parameter Controllers with `expectedState` CAS validation and standalone native Undo (`5.2.00–5.3.05`). |
| `turboism.auto_face.status` | Checks local Auto Facial Motion ONNX model readiness without network downloads across Cubism 5.0.00–5.3.05 and returns a fresh CAS state token. |
| `turboism.auto_face.apply` | Generates facial deformers or XY/4-corner facial motion keyforms headlessly inside standalone native Undo after verifying local ONNX models (`5.0.00–5.3.05`). |
| `turboism.export.animation.plan` | Plans bounded `.motion3.json` and `.userdata3.json` exports with full `RuntimeAnimationExporter` parity across Cubism 5.0.00–5.3.05. |
| `turboism.export.animation.execute` | Executes a planned animation export to an authorized WRITE grant. |
| `turboism.export.animation.result` | Reads retained animation export outcomes and artifact hashes without host reads. |
| `turboism.export.animation.cancel` | Requests cooperative cancellation before file-write admission. |
| `turboism.export.media.plan` | Plans an authorized scene media export (`VIDEO`, `ANIMATED_GIF`, or `PNG_SEQUENCE`) without writing files. |
| `turboism.export.media.execute` | Executes a planned scene media export asynchronously (`PNG_SEQUENCE` requires `bundleScoped: true` WRITE grant; `VIDEO` encodes off-EDT via `ffmpeg`, mixing active unmuted audio tracks when `includeAudio: true`). |
| `turboism.export.media.result` | Reads retained scene media export outcomes without host reads. |
| `turboism.export.media.cancel` | Requests cooperative cancellation of a scene media export before write admission. |
| `turboism.export.collected.plan` | Plans a collected runtime export bundle (`.moc3`, textures, motions, expressions, pose, physics, and `model3.json`) without writing files. |
| `turboism.export.collected.execute` | Executes a planned collected runtime export bundle asynchronously to an authorized bundle-scoped WRITE grant. |
| `turboism.export.collected.result` | Reads retained collected runtime export outcomes and artifact hashes without host reads. |
| `turboism.export.collected.cancel` | Requests cooperative cancellation of a collected runtime export before file-write admission. |
| `turboism.export.preflight` | Runs zero-side-effect multi-stage Cubism runtime export preflight across `moc3`, textures, `motion3`, `exp3`, `pose3`, `userdata3`, `fade`, `cdi3`, `model3`, and `physics3`. |
| `turboism.templates.list` | Lists local and official Cubism Model Templates available in the host library (Cubism `5.1.00+`). |
| `turboism.templates.create` | Saves the active modeling document into Cubism's local model template library without dialogs (Cubism `5.1.00+`). |
| `turboism.templates.import` | Imports a user-authorized `.cmo3` file grant into Cubism's local model template library (Cubism `5.1.00+`). |
| `turboism.templates.delete` | Deletes a local user model template by `templateId`; official templates are read-only (Cubism `5.1.00+`). |
| `turboism.templates.preview` | Inspects a template's ArtMeshes, deformers, and parameters and computes native auto-pairings against the active model without mutating it (Cubism `5.1.00+`). |
| `turboism.templates.apply` | Applies a native Cubism Model Template to the active modeling document in one standalone Undo group (Cubism `5.1.00+`). |
| `turboism.external_app.read` | Reads Cubism `5.1.00+` external-application WebSocket server status, active client sessions, authorized client entries (tokens masked), or per-token authorization state. |
| `turboism.external_app.write` | Starts, stops, or restarts the Cubism `5.1.00+` external-application WebSocket server and manages client authorization entries (`set_auth`, `revoke_auth`, `save_auth`, `clear_old_auth`, `reset_auth`). |
| `turboism.ow.hit_areas` | Lists, inspects, creates, renames, rebinds, and deletes native Cubism Original Workflow (OWViewer) HitArea entries bound to model Drawable IDs. |
| `turboism.ow.motions` | Lists, inspects, imports (via file grant), groups, configures fade/loop/audio settings, deletes, and previews native `.motion3.json` assets and motion UserData events in OWViewer. |
| `turboism.ow.user_data` | Lists loaded `.userdata3.json` entries, imports a `.userdata3.json` file via authorized grant, or unloads UserData in OWViewer. |
| `turboism.ow.model_settings` | Queries capabilities, reads and updates model/part settings, evaluates live physics steps, and reads or updates texture settings in OWViewer. |
| `turboism.ow.preview` | Queries preview capabilities and controls camera scale, framing, centering, mouse motion reset, background colors, translucent mode, and target FPS in OWViewer. |
| `turboism.ow.project` | Queries `OWData_Project` state (`projectLoaded`, `projectPath`, `model3JsonName`, `dirty`), updates dirty state, and performs headless `save_project` or grant-backed `save_project_as`. |
| `turboism.ow.diagnostics` | Queries diagnostics capabilities and reads on-demand model statistics and Cubism `5.3.00+` render-order snapshots from OWViewer. |
| `turboism.expression_pose.expressions` | Lists, reads, creates, imports, updates, saves, saves-to (via grant), and deletes native `.exp3.json` expressions in the active Cubism Original Workflow project. |
| `turboism.expression_pose.pose` | Reads, creates, imports, updates, saves, saves-to (via grant), and deletes the native `.pose3.json` configuration in the active Cubism Original Workflow project. |
| `turboism.expression_pose.window` | Reads, opens, and closes OWViewer, opens or saves `.model3.json` projects through authorized file grants, and triggers live expression/pose previews. |
| `turboism.animation.keyframe.batch_write` | Applies batched animation keyframe writes, curve updates, and attribute edits across tracks in one native Undo step. |
| `turboism.animation.effects.read` | Reads active animation track effects (Eye Blink, Lip Sync, and MotionSync playback bindings) on a `.can3` scene. |
| `turboism.animation.effects.write` | Updates animation track effect settings on a `.can3` scene with native Undo. |
| `turboism.animation.bookmark.read` | Reads timeline bookmarks and markers on the active `.can3` animation scene. |
| `turboism.animation.bookmark.write` | Creates, updates, or deletes timeline bookmarks on the active `.can3` animation scene with native Undo. |
| `turboism.animation.template.read` | Reads available animation templates and track-mapping metadata for the active `.can3` scene. |
| `turboism.animation.template.apply` | Applies an animation template to the active `.can3` scene with native Undo. |
| `turboism.animation.resource.read` | Reads animation resource tree entries (models, audio, images, and references) in the active `.can3` document. |
| `turboism.animation.resource.write` | Updates or organizes animation resource entries in the active `.can3` document with native Undo. |
| `turboism.physics.read` | Reads active Cubism physics settings, pendulum vertices, inputs, and output scales. |
| `turboism.physics.apply` | Maintains Cubism physics groups in one native write (`upsert`, `replace`, `delete`, `duplicate`, `reorder`, `set_enabled`, `separate_groups`, `clean_invalid`, `reset_fps`, `reset_parameters`). |
| `turboism.motion_sync.presets` | Lists, reads, applies, and manages native Cubism MotionSync presets. |
| `turboism.motion_sync.io` | Imports and exports `.motionsync3.json` configurations through user-authorized file grants. |
| `turboism.motion_sync.ow_preview` | Controls live MotionSync preview playback and diagnostics in OWViewer. |
| `turboism.auto_yure.read` | Reads native Cubism Auto Sway (`AutoYure`) bindings and deformation configurations (Cubism `5.1.00+`). |
| `turboism.auto_yure.apply` | Applies or removes native Cubism Auto Sway (`AutoYure`) bindings with `expectedState` CAS validation and standalone native Undo (Cubism `5.1.00+`). |
| `turboism.deformer.auto_create` | Creates Warp or Rotation deformers sized around selected or specified child objects in one native Undo step. |
| `turboism.deformer.smart_expand` | Expands a Warp Deformer's bounds to enclose its child ArtMeshes and deformers with native Undo. |
| `turboism.deformer.reshape` | Reshapes a Warp Deformer's Bezier/conversion division grid while preserving child deformation with native Undo. |
| `turboism.deformer.original_shape` | Resets or restores a deformer's original un-deformed shape with native Undo. |
| `turboism.deformer.add_rotation_parameter` | Creates and binds a rotation parameter to a Rotation Deformer with native Undo. |
| `turboism.deformer.validate_containment` | Checks whether child ArtMeshes and deformers lie within their parent Warp Deformer bounds. |
| `turboism.deformer.delete_and_reflect` | Deletes a deformer while reflecting its current deformation onto its child objects in one native Undo step. |
| `turboism.draft.reset_from_baseline` | Clears or atomically replaces all staged steps of an open session-owned draft back to its pinned `baseState` without mutating Cubism state or Undo history. |
| `turboism.authoring.aliases.read` | Reads stored ArtMesh/deformer alias entries from an authoring snapshot. |
| `turboism.authoring.art_paths.read` | Reads stored ArtPath geometry and keyforms from an authoring snapshot. |
| `turboism.authoring.glues.read` | Reads stored Glue entries and vertex bindings from an authoring snapshot. |
| `turboism.authoring.parts.read` | Reads stored Part hierarchy and properties from an authoring snapshot. |
| `turboism.authoring.spatial_summary.read` | Returns bounded active model spatial bounds and object counts with optional `partIds` and `nameContains` filtering. |
| `turboism.authoring.blend_shapes.read` | Reads Blend Shape parameter definitions, weights, and stored forms from an authoring snapshot. |
| `turboism.authoring.blend_shapes.apply` | Applies typed Blend Shape parameter weight and form updates with `expectedState` CAS validation and native Undo. |
| `turboism.authoring.head3d.load` | Loads a user-authorized `.glb` or `.obj` 3D head reference mesh from a one-use READ grant into the current MCP session. |
| `turboism.authoring.keyforms.manage` | Adds, removes, copies, reflects, or normalizes ordinary keyform entries on ArtMeshes, Warp Deformers, and Rotation Deformers with native Undo. |
| `turboism.authoring.masks.import_psd` | Previews (`dryRun: true`) or imports clipping-mask relationships from an authorized PSD into the active model with native Undo. |
| `turboism.authoring.meshes.inspect_texture` | Returns an ArtMesh's cropped PNG texture (optional wireframe overlay), coordinate affines, and alpha contours. |
| `turboism.authoring.meshes.inspect_silhouette` | Inspects one or more ArtMesh silhouettes and intrinsic geometry for declarative meshing. |
| `turboism.authoring.meshes.apply_declarative` | Applies declarative semantic ArtMesh topology to a single mesh, selection, batch, or all meshes in one native Undo step. |
| `turboism.authoring.meshes.replace_geometry` | Replaces an existing ArtMesh's vertex positions, UVs, and triangle topology in one native Undo step. |
| `turboism.authoring.meshes.auto_mesh` | Runs Cubism's native texture-contour Auto-Mesh generator or a registered AutoMesh algorithm in batch. |
| `turboism.authoring.meshes.resize_with_scale` | Scales an ArtMesh's source geometry and all stored keyforms around an anchor point in one native Undo step. |
| `turboism.authoring.meshes.shift_draw_orders` | Batch-shifts ArtMesh draw orders (relative delta or absolute, clamped to `[0, 1000]`) across explicit meshes, parts, or all ArtMeshes. |
| `turboism.authoring.meshes.topology_op` | Runs target-addressed ArtMesh topology operations (`fit_contour`, `auto_connect`, or `reset`) without requiring UI selection. |
| `turboism.authoring.meshes.get_extensions` | Reads ArtMesh extensions (smoothing subdivision settings, mesh-topology lock state, and persisted Auto-Mesh options). |
| `turboism.authoring.meshes.set_smoothing` | Updates `CSubdivisionExtension` smoothing settings (`enabled`, `divisions`, `useEdgeRefine`) on an ArtMesh in one native Undo step. |
| `turboism.authoring.meshes.set_mesh_lock` | Updates `CEditableMeshExtension` mesh-topology lock state independently from object-level lock in one native Undo step. |
| `turboism.authoring.meshes.set_auto_mesh_options` | Persists `MeshGenerateSetting` Auto-Mesh options on an ArtMesh without invoking `updateMesh` in one native Undo step. |
| `turboism.authoring.meshes.list_auto_mesh_presets` | Lists built-in default and user-saved native Cubism `MeshGeneratePreset` entries. |
| `turboism.authoring.meshes.apply_auto_mesh_preset` | Applies a named native `MeshGeneratePreset` to an ArtMesh's persisted `MeshGenerateSetting` in one native Undo step. |
| `turboism.authoring.meshes.algorithms_inspect` | Lists registered AutoMesh algorithms from `AutoMeshAlgorithmRegistry` along with their parameters, presets, and active selection. |
| `turboism.authoring.meshes.algorithms_configure` | Selects a registered AutoMesh algorithm, selects a preset, or updates algorithm parameter values in session. |
| `turboism.authoring.meshes.edit_snapshot` | Reads point and edge topology for an explicit `artMeshId` or the active `MeshEditService` session. |
| `turboism.authoring.meshes.edit_points_edges` | Applies `add_points`, `move_points`, `delete_points`, `add_edges`, or `delete_edges` to an ArtMesh or active mesh-edit session with native Undo. |
| `turboism.authoring.skinning.inspect` | Lists ArtMesh identities, parent-first connected rotation-chain candidates, and existing Glue identities for Skinning workflows. |
| `turboism.authoring.skinning.apply` | Applies native Skinning to a single ArtMesh along a connected Rotation Deformer chain with native Undo. |
| `turboism.authoring.skinning.apply_from_deform_path` | Generates a Rotation Deformer chain and applies native Skinning from an ArtMesh Deform Path with native Undo. |
| `turboism.authoring.skinning.apply_multi` | Applies native Skinning across multiple ArtMeshes sharing a connected Rotation Deformer chain in one native Undo step. |
| `turboism.render.art_mesh` | Renders an isolated read-only visual inspection PNG of an ArtMesh (with optional wireframe and UV/bounds overlays). |
| `turboism.render.texture_atlas` | Renders a read-only visual inspection PNG of a Texture Atlas page with mesh UV outlines and labels. |
| `turboism.render.deformer` | Renders a read-only visual inspection PNG of a deformer subtree and its grid/pivot overlay at the current pose. |
| `turboism.render.inspect` | Renders a read-only diagnostic composite PNG of the active model with optional bounding boxes, pivots, and labels. |
| `turboism.render.pick` | Hit-tests visible ArtMeshes and deformers at explicit canvas coordinates without mutating selection or state. |
| `turboism.validation.check` | Runs direct warp Jacobian fold checks, ArtMesh topology/overlap checks, and keyform slope continuity checks across up to 64 active model objects without prior snapshot tokens. |
| `turboism.shape.copy` | Copies current interpolated shapes for explicit model object IDs into a headless session snapshot without opening dialogs or mutating the system clipboard. |
| `turboism.shape.blend_paste` | Applies a single-target or multi-target blend paste from a copied shape session within a single atomic native Undo transaction. |
| `turboism.shape.mapped_paste` | Applies explicit source-to-target multi-object mapped shape paste (Cubism 5.2.00+; includes `CPart` and `CAlias` on 5.3.00+) within a single atomic native Undo transaction. |
| `turboism.shape.constraint_paste` | Copies morph-target blend-weight constraints from one source object to target objects (Cubism 5.3.00+) within a single atomic native Undo transaction. |
| `turboism.shape.paste_blend_settings` | Reads or updates host paste-blend settings (`overwriteKeyform`, `blendWeight`) with readback verification and rollback on failure across Cubism 5.0.00–5.3.05. |

The complete batch is checked against its input schema before the first write. A malformed later entry rejects the request without applying earlier entries. Valid-shaped batches can still partially succeed when a runtime operation fails; completed results are preserved and `stopOnError` controls subsequent execution. A native atomic sub-operation does not make the whole MCP batch a transaction.

##### Batch help and parameter creation

Send `{"operations":[{"operation":"help"}]}` alone to request operation signatures and a sample without accessing the model.
The model object, parameter, binding, blend shape, and keyform batch tools support this request.

This example calls `turboism.parameters.write` with `expectedState`, a group alias, and a flat definition.

```json
{
  "expectedState": {
    "documentId": "...",
    "modelId": "...",
    "historyGeneration": 1,
    "historyRevision": 0
  },
  "operations": [
    {"operation":"create_group","groupId":"RigHead","name":"Head","labelColor":"#697CE4"},
    {"operation":"create","groupId":"RigHead","parameterId":"ParamPendant","name":"Pendant","minimumValue":-1,"defaultValue":0,"maximumValue":1}
  ],
  "stopOnError": true
}
```

Cubism assigns the group ID. Use `tempId` or `groupId` on `create_group` to declare a unique alias for subsequent operations in this batch.
Use the returned `results[0].result.groupId` in later requests.

Supply creation fields directly or under `definition`. Choose one identifier field, `id` or `parameterId`.
For `create_many`, supply an array of these definitions in `definitions`.
Creation defaults to `type: "normal"` and `repeat: false`. Supply all fields for `update_definition`.
The server checks creation ranges before writes. Runtime failures can leave earlier changes in place. Check receipts before retrying.

##### Write outcomes and inversion migration

Confirmed parameter writes retain `outcome`, `retryable: false`, and their identity even when subsequent reads fail. A detail read failure returns `APPLIED_WITH_READBACK_WARNING`. If the optional final parameter snapshot fails, `parameters` is `null` and `parameterSnapshotWarning` explains why; completed `results` remain intact. Do not retry a confirmed write just because its readback is unavailable.

**Protocol-level write idempotency and response replay:** If an HTTP connection drops, the stdio bridge reports an interrupted transport (`OUTCOME_UNKNOWN` with `retryWithSameId: true`), or a client read times out while calling any non-read tool (`McpOperationEffect != READ`), do **not** generate a new JSON-RPC `id` and blindly re-submit the mutation. Instead, resend the **exact original JSON-RPC `tools/call` envelope** (the same `MCP-Session-Id`, `id`, tool `name`, and `arguments`) within the same MCP session:

- **Completed write:** When the canonical request digest matches (normalizing object key order and equivalent JSON numeric representations such as `1` and `1.0`), the server replays the cached response envelope with a normalized JSON-RPC `id` (whether success or a structured business failure) without re-executing the host write or adding a duplicate Undo entry.
- **In-flight write:** When the original call is still executing, the duplicate request is offloaded from the host-work lane and waits with a bounded timeout for the original call to finish, receiving the same outcome without aborting the primary write if the waiter times out or disconnects (returning JSON-RPC `-32000` with `REQUEST_IN_FLIGHT` and `retryWithSameId: true` if still running).
- **Conflicting reuse:** Reusing a previous `id` in the same session with a different tool or different `arguments` is rejected before execution with JSON-RPC `-32602` (`IDEMPOTENCY_CONFLICT`); generate a new unique `id` for a distinct write.
- **Scope and bounds:** Read-only tools (`McpOperationEffect.READ`) and pre-execution rejections (HTTP `401`/`403`/`429`/`503`, schema validation failures, or strictly pre-commit cancellations before host submission) are never cached. Cancellations after host submission (or without a pre-commit guarantee) return a cached non-retryable `OUTCOME_UNKNOWN` receipt so retries cannot re-execute an ambiguous write. Oversized write responses degrade to a compact non-replayable receipt (`REPLAY_PAYLOAD_TOO_LARGE`, `replayable: false`) to bound per-session memory. The replay cache is session-scoped (bounded by entry count, byte budget, and idle TTL), cleared immediately on `DELETE /mcp` or session idle expiry (failing any pending in-flight waiters with `SESSION_CLOSED`), and does not persist across Cubism process restarts.

The ambiguous parameter-binding operation `invert` is rejected before dispatch. To explicitly reverse **every normal keyform binding** on selected targets, use:

```json
{
  "operations": [{
    "operation": "invert_all_bindings",
    "scope": "all_target_bindings",
    "targets": [{"type": "art_mesh", "id": "ArtMesh1"}]
  }]
}
```

This is not single-parameter inversion and does not invert blend-shape bindings. The receipt includes the scope and affected parameter IDs; successful readback includes all affected normal bindings. A `parameterId` field is not accepted for this operation. Single-parameter inversion requires a separate verified provider contract.

The typed `turboism.model_objects.write`, `turboism.parameters.write`, `turboism.parameters.update_definition`, and `turboism.parameter_bindings.write` tools replace the removed legacy `.apply` endpoints; all four enforce `expectedState` CAS checks and are `transactionEligible: true`, so `turboism.transaction.execute` can group them into one authoring transaction. `turboism.capabilities.read` exposes each tool's exact effect, transaction eligibility, and coverage ledger entry.

### Texture-library authoring

Call `turboism.textures.read` with `operation: "list"`, then pass its returned **`state` object**
unchanged as `expectedState` to `turboism.textures.write`. The separate `stateToken` string is a
read-correlation ID, not the write precondition or authorization. Re-read `state` after any write or history movement.

The five operations cover the reviewed Cubism versions listed in the compatibility block below: `add_model_image_group` (`name`),
`remove_model_image` (`id`), `add_texture_atlas` (`name`, `widthPixels`, `heightPixels`),
`remove_texture_atlas` (`id`), and `remove_raw_image` (`id`). Every removal requires
`confirmDelete: true`. Invalid arguments, duplicate group names and stale state are rejected before
mutation. Groups have names, not invented GUIDs. Names and IDs are limited to 256 Unicode code
points; atlas dimensions are 1–16384 pixels. Reads reject projections exceeding 1024 items per
library collection or 1024 total nested model images instead of silently truncating them.
Confirmed write receipts remain non-retryable even if observational readback fails: an unavailable
`postState` is `null`, never a fabricated pre-write snapshot. An untyped native write exception
returns `OUTCOME_UNKNOWN`, not a false `NOT_APPLIED`. Host exception messages are not exposed.
Native history must be available before a guarded write is admitted.

These writes support native Undo and are `transactionEligible: true` (`MCP_WRITE_UNDOABLE`), so they can join `turboism.transaction.execute` authoring transactions.
Raw-image removal clears only the selected raw image and its input connections, retaining model
images, ArtMeshes and atlases. Exact5.2 composes native Undo factories without opening a dialog.
This is library CRUD, not arbitrary pixel upload, file import/export or MCP layout-plan application.
Version metadata identifies runtime adapters and tests; exact-host acceptance is tracked separately
and must not be inferred from a capability row or from synthetic tests alone.

### Inspect parameter interpolation

Call `turboism.render.interpolation` with a parameter ID. The tool captures one immutable model snapshot on the UI thread, evaluates poses off-thread with `software.pose_evaluator`, and never mutates live parameters or creates Undo entries.
It is read-only and works with `X-Turboism-Read-Only` clients. Use a fresh operation ID for each scan.
The tool releases preview pixels after returning them. Replaying an operation ID cannot regenerate released images.
Inspect `outcome`, `renderer`, `diagnostics`, and `evidence` in the response.

```json
{
  "parameterId": "ParamMouthForm",
  "secondaryParameterId": "ParamMouthOpenY",
  "sampling": {"mode": "matrix", "count": 5},
  "fixedParameters": {"ParamAngleX": -30},
  "output": ["contact_sheet"]
}
```

| Sampling mode | Inputs |
|---|---|
| `between_keys` (default) | Combine binding keys in ascending order. Use declared keys if bindings provide none. Include both ends and share common endpoints. Set `samplesPerInterval` to 3–49, default 5. Restrict `from` and `to` to actual keys. |
| `uniform` | Set `count` to 2–49. Omit `from` and `to` for the full parameter range. |
| `matrix` | Supply `secondaryParameterId`. Use 2–7 samples per side. The first axis spans columns. The second spans rows. |
| `path` | Supply `secondaryParameterId`. Move both axes together. Both two-axis modes accept `secondaryFrom` and `secondaryTo`. |

Count defaults to five. Set `sampling.refine` to add up to eight midpoints in the most changed intervals.
Request at most one midpoint per original interval. Matrix scans exclude refinement.
Read `samples` in display order. `intervals` reports changed pixel counts between neighbors. They cannot establish occlusion or quality.
Hold up to 24 total axes including `fixedParameters`. Unspecified axes retain their baseline.

Default `region.mode` uses `affected_region` (alias `affected_objects`). It encloses all visible pixel changes with 15% padding per side.
Set `region.paddingRatio` between zero and one. No visible change returns the full image.
Use `full_model` for native context or pass a fixed `crop` in source pixels. Cropping preserves native resolution.
Use `changed_pixels` to clear static pixels across all frames. This mode preserves native compositing at every changed location.
An unchanged sequence produces transparent PNG frames. Fully hidden objects contribute no visible pixels.

Request any combination of `contact_sheet`, `frames` and `gif` in `output`. The default returns a sheet.
PNG frames preserve alpha. Sheets and GIFs use a dark background. GIFs advance every 120 ms without physics.
Use `attachments[].imageContentIndex` to locate each image. Sheet labels show axis values or a sample index when space runs out.
The tool limits scans to 49 samples, 9 individual PNGs, 1024 pixels per side and 4,194,304 source pixels total.
Explicit dimensions include the refinement budget. The tool chooses smaller defaults for dense grids.
The combined attachment budget is 3 MiB. Reduce dimensions or formats on overflow before another scan.

### Resources

Read `turboism://active/document` for identity. Append `?view=full` for the previous full snapshot.
Use `turboism://active/model/overview?contains=Eye&page=2&pageSize=10` for the second page of matching objects.
The `clip-masks` and `parameters` lists accept the same query. Encode special characters in UTF-8 with percent escapes.
The server matches IDs or names without case sensitivity before pagination. Mask rows retain all ordered sources.
Any query enables pagination. Pages start at 1. Page size defaults to 32 and accepts 1 through 64.
Read `pagination.total` for matches and follow `pagination.nextPage` until it disappears. Out-of-range pages contain no rows.
Omit query fields for the original list behavior. Restart pagination after edits or document switches.

Use the same fields in `turboism.authoring.spatial_summary.read` and `turboism.authoring.masks.import_psd` previews.
Spatial pages span enabled ArtMeshes, Parts, Warp deformers and Rotation deformers in order. Bounds and counts describe the model.
PSD queries require `dryRun:true` and exclude `layerOffset`. They match layer names, layer IDs and ArtMesh IDs.
Each page includes matching bindings and their target assignments. Plan counts cover all selected PSDs.
Review the complete plan before applying it. Never use a preview filter to restrict a write.

Single property and BlendShape reads return fields directly. Use `targets` for an `objects` array.
`turboism.parameters.write` returns operation receipts and `postState`. Set `includeParameters:true` to request the final list.

| Resource URI | Purpose |
|---|---|
| `turboism://active/document` | Project, document and model identity, nonempty selection and workspace summary. |
| `turboism://active/canvas/hints` | Active bottom-right Cubism canvas overlay warnings and hints. |
| `turboism://active/model/overview` | Compact active model and selection overview. |
| `turboism://active/model/hierarchy` | Active model object hierarchy. |
| `turboism://active/model/clip-masks` | Active model ArtMesh clip-mask records. |
| `turboism://active/model/parameters` | Actual active-model parameter state. |
| `turboism://active/model/statistics` | Structural, geometry, texture, mask, and optional offscreen counts. |
| `turboism://active/model/textures` | Raw-image, model-image-group, and texture-atlas metadata without paths or bytes. |
| `turboism://active/model/parameter-bindings` | Aggregated parameter-binding state for the active model. |
| `turboism://active/document/history` | Native Undo availability, entries, generation, revision, and position. |
| `turboism://environment/cubism-core` | Admitted Cubism Core version and public capability flags. |
| `turboism://environment/workspace` | Current and available workspaces with typed availability. |
| `turboism://environment/workspace/layout` | Ordered read-only dock-layout tree with typed availability. |
| `turboism://environment/diagnostics` | Bounded, path-redacted Turboism startup diagnostic problems. |
| `turboism://environment/runtime-diagnostics` | Recent bounded and sanitized MCP runtime outcomes. |
| `turboism://host/editor-commands` | Currently available supported Editor commands and typed request schemas. |
| `turboism://external-app/status` | Live Cubism 5.1.00+ external-application WebSocket server status, active sessions, and authorized client summary (tokens masked). |
| `turboism://guides/modeling-reference` | Bundled Live2D Cubism rigging hierarchy, naming standard, facial/head/body workflow, physics rules, and MCP execution guide (`text/markdown`). |
| `turboism://guides/advanced-rigging-reference` | Bundled advanced Live2D rigging guide for deformer planning, Reversed Masks, head refinement, chest and garment physics, Glue helpers, facial micro-motion, and verification (`text/markdown`). |
| `turboism://guides/face-head-refinement-reference` | Bundled face and head refinement guide for artwork layers, chin-line Reversed Masks, pose-driven shadow handoff, nose-bridge alignment, corner correction, closed-eye QA, dense mouth grids, and eye symmetry (`text/markdown`). |
| `turboism://guides/live2d-concepts` | Bundled Live2D Cubism concepts reference for files, model objects, deformers, parameters, Blend Shapes, interpolation, physics, animation, and SDK contracts (`text/markdown`). |
| `turboism://guides/cubism5-advanced-features` | Bundled Cubism 5 advanced-feature guide for Glue, Skinning, Apply 3D Rotation Expression, AI generators, 5.2 shape tools, 5.3 brushes, Offscreen Drawing, Blend Modes, and VTuber SDK 5.0 limits (`text/markdown`). |
| `turboism://guides/live2d-animation-reference` | Bundled Live2D animation guide for output routes, scene setup, keyframing, Onion Skin, Graph Editor curves, follow-through, seamless loops, physics and lip-sync baking, and export (`text/markdown`). |
| `turboism://guides/plugin-development` | Bundled Turboism plugin development guide for Java plugins, Python plugins and Python scripts with the Python SDK, manifests, lifecycle, packaging, installation, enablement, Plugin Directory submission and official documentation links (`text/markdown`). |

Resources are point-in-time snapshots. The server does not currently declare subscriptions or resource-update notifications.

Workspace and layout resources may successfully return `availability: "UNAVAILABLE"` with a diagnostic code. That is a typed host state, distinct from JSON-RPC errors for permission denial (`-32001`), resource absence (`-32002`), unsupported capability (`-32003`), timeout (`-32004`), or cancellation (`-32800`).

### Resource templates

- `turboism://active/model/parameters/{parameterId}`
- `turboism://active/model/parameters/{parameterId}/bindings`

### Prompts

- `inspect_active_document`
- `edit_model_structure`
- `normalize_parameters`
- `repair_parameter_bindings`
- `recover_document_history`
- `run_editor_command`
- `diagnose_environment`
- `inspect_model_diagnostics`
- `rig_live2d_model`
- `animate_live2d_model`
- `develop_turboism_plugin`

Prompts accept no arguments. The two diagnostic prompts explicitly prohibit mutations.

## Capabilities

| Capability | User effect |
|---|---|
| `mcp.streamable-http` | Serves token-gated MCP Streamable HTTP on numeric loopback (bearer required for mutating operations). |
| `mcp.tools` | Publishes 215 typed tool workflows. |
| `mcp.resources` | Publishes static and templated JSON resources. |
| `mcp.prompts` | Publishes user-controlled workflow prompts. |
| `cubism.workspace.read` | Reads typed workspace status and dock-layout snapshots. |
| `cubism.model.objects.read` | Inspects supported model objects. |
| `cubism.model.objects.write` | Creates, renames, reparents, and deletes supported model objects. |
| `cubism.parameter.read` | Reads active-model parameters. |
| `cubism.parameter.write` | Applies typed parameter value and definition operations. |
| `cubism.parameter-bindings.read` | Reads parameter bindings. |
| `cubism.parameter-bindings.write` | Applies typed binding operations and native atomic transfers. |
| `cubism.editor-history.read` | Reads native Undo history. |
| `cubism.editor-history.move` | Moves native Undo history with generation and revision guards. |
| `cubism.editor-commands.execute` | Executes the bounded supported Editor-command surface. |
| `cubism.mesh.automesh-algorithms` | Inspects, selects, configures, and invokes registered AutoMesh algorithms. |
| `ui.appearance.modify` | Applies optional palette label text color overrides for ArtMeshes, Deformers, Parts, ParameterGroups, and Parameters. |

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.cubism.model.read` | `application` | Reads active model objects, Core metadata, statistics, and texture metadata. |
| `turboism.cubism.parameter.read` | `application` | Declares the parameter-read intent for tooling surfaces; parameter reads themselves are enforced at runtime by the model-read permission above. |
| `turboism.cubism.project.read` | `application` | Reads active project, workspace, layout, and theme state. |
| `turboism.cubism.model.write` | `application` | Applies typed model, parameter, binding, history, and model-setting writes. |
| `turboism.cubism.edit` | `application` | Executes native Undo-wrapped Deform Path and Skinning authoring mutations requested through MCP. |
| `turboism.cubism.mesh.automesh.contribute` | `application` | Inspects, selects, configures, and executes registered AutoMesh algorithms through `AutoMeshAlgorithmRegistry`. |
| `turboism.ui.file-chooser.request` | `application` | Requests user approval through the file chooser before issuing session-scoped file grants. |
| `turboism.file.read` | `application` | Verifies MCP connection-file metadata (existence, ownership, symlink checks) before publishing the loopback endpoint. |
| `turboism.file.write` | `application` | Allows the direct Editor `SAVE` command and writes the owner-only loopback connection file under the MCP state directory. |
| `turboism.network.fetch` | `application` | Allows the typed external-application settings command and binds the Origin-guarded loopback HTTP transport. |
| `turboism.process.run` | `application` | Allows the typed external-application settings command. |
| `turboism.mcp.connection.publish` | `application` | Publishes the active token-gated loopback endpoint to permission-approved automation plugins through the process-local runtime exchange. |
| `turboism.action.register` | `application` | Registers the local MCP Connection window action. |
| `turboism.config.plugin.read` | `application` | Reads the MCP server preferences. |
| `turboism.config.plugin.write` | `application` | Saves changes to the MCP server preferences. |
| `turboism.ui.settings.contribute` | `application` | Adds MCP server controls to Plugin Settings. |
| `turboism.ui.menu.contribute` | `application` | Adds **MCP Connection** to the Turboism menu. |
| `turboism.ui.appearance.modify` | `application` | Applies optional palette label text color overrides through the Cubism UI palette API. |
| `turboism.event.subscribe` | `application` | Subscribes to Cubism document, history, model update, selection, and texture atlas lifecycle events to push MCP resource subscription notifications over SSE and invalidate open MCP draft sessions when the model or active document changes without polling. |
| `turboism.cubism.model.observe` | `application` | Observes Cubism history, model update, selection, and texture atlas lifecycle events to push MCP resource subscription notifications over SSE and invalidate open MCP draft sessions on Undo, Redo, or model edits without polling. |
| `turboism.cubism.selection.observe` | `application` | Observes Cubism selection changes to push MCP resource subscription notifications over SSE without polling. |

The diagnostic expansion adds no `host.unsafe`, performance, file-read, config, event, or UI-mutation permission.

## Privacy and data minimization

### Network

The server listens only on `127.0.0.1`. Requests require a loopback `Host` header (`127.0.0.1`, `localhost`, or `[::1]`, with an optional `:port`), an accepted loopback origin, a body no larger than 1 MiB, the negotiated MCP session/protocol headers, and the configured rate limit. Mutating tool calls and session close additionally require `Authorization: Bearer <token>` (contents of `mcp.token`); read-only methods need no credential. Set the system property `turboism.mcp.requireAuthForRead=true` (or enable the Plugin Settings toggle) to extend the bearer requirement to every `tools/call`, `resources/read`, and post-initialization discovery method (`resources/list`, `resources/templates/list`, `tools/list`, `prompts/list`, and `prompts/get`). It is not designed for remote access.

### Local data

The plugin writes only its connection metadata, a per-user bearer token, and the stdio bridge source in plugin state storage, each with owner-only permissions. The bounded connection/request history is process-local and is not persisted. On POSIX systems it attempts owner-only permissions. Diagnostic and model resources do not expose raw filesystem paths, native host objects, or image bytes.

`turboism://environment/diagnostics` omits `DiagnosticReport.Problem.path()`, bounds the problem list, converts messages to one line, caps message length, and redacts Unix paths, Windows paths, and `file:` URIs.

### Telemetry

No telemetry is sent by this plugin. Plugin lifecycle and failure records can appear in Turboism's session log and Cubism's host log with the plugin ID attached.

## Status and limitations

- **Status:** Preview.
- The stable default port is `43123`. Set `turboism.mcp.port=0` explicitly for an ephemeral port. `turboism.mcp.requestsPerMinute` is the advanced rate-limit system-property override. `turboism.mcp.requireAuthForRead` (`true`/`false`, default `false`) gates read-effect `tools/call`, `resources/read`, and discovery methods (`resources/list`, `resources/templates/list`, `tools/list`, `prompts/list`, and `prompts/get`) behind the bearer token as well.
- GET SSE, resource subscriptions, list-changed notifications, progress notifications, and MCP Tasks are not implemented.
- Workspace switching and default-layout mutation are intentionally unavailable because the runtime currently gates them with `turboism.host.unsafe`.
- Handle-based `EditorFileCommandRequest` workflows (open `.cmo3`/`.can3`, import PSD, save-as, CSV transfer, template import/export, physics export, embedded MOC3 export via bundle-scoped write grants, animation scene import, motion export, and model replacement) are exposed through dedicated `turboism.documents.*` tools using one-use `UserFileHandle` grants from `turboism.files.request_grant` without accepting raw filesystem paths; external file side effects are not Undoable and native `EXECUTED` is not disk persistence or reopen proof.
- Generic SDK invocation, reflection, arbitrary native members, shell execution, raw paths, dialog automation, and lifecycle-registration APIs are not exposed.
- Performance sampling, canvas/profile, texture pixel ingestion, screenshots, and binary resources remain separate future capabilities. Texture-library CRUD, physics simulation/presets, animation authoring/export, and atlas layout planning/application are provided by the typed tools above.
- Delete is destructive. The default rejects referenced objects; cascade must be requested explicitly.

## Troubleshooting

| Symptom | What to check |
|---|---|
| MCP client cannot connect | Open **Turboism → MCP Connection**, confirm the process is running, and use the exact displayed loopback address. If port `43123` is occupied, stop the conflicting process or set an explicit advanced port override. |
| Request is rejected before dispatch | Check method, origin, session, MCP protocol version, body size, content type, and rate limit. |
| Resource returns `UNAVAILABLE` | Check active document/model state and exact-host capability admission; do not treat it as an empty successful value. |
| Resource returns permission denied | Check the plugin descriptor grant and the specific runtime permission named above. |

## Changelog

### 0.68.41

- Add modal-free `.cmp3` Cubism part package inspection, export, and import tools (`turboism.documents.inspect_part_package`, `turboism.documents.export_part_package`, `turboism.documents.import_part_package`) backed by `PartPackageService` and `UserFileAccessService` grants.
- Subscribe to `ExternalAppLinkLifecycleEvent.After` alongside `ExternalAppLinkStateChangedEvent` to push MCP resource updates on external-application link lifecycle changes.

### 0.68.40

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.39

- Extend `turboism.parameter_controller.read` and `turboism.parameter_controller.write` with all four assessor modes (`SINGLE_POINT_POSITION`, `DIRECTION`, `AIM`, `AREA_POSITION`), contact clamping flags (`enablePreStartContact`, `enablePostEndContact`), cross-track `targetTrackGuid`, marker `pointColor`, and Cubism 5.3+ `selectLock`.

### 0.68.38

- Add animation resource tree inspection and undo-protected editing (`turboism.animation.resource.read`, `turboism.animation.resource.write`) and two-phase dialog-free collected animation export (`turboism.export.collected.plan`, `turboism.export.collected.execute`, `turboism.export.collected.result`, `turboism.export.collected.cancel`) supporting directory bundles and deterministic ZIP archives.

### 0.68.37

- Add MotionSync preset management (`turboism.motion_sync.presets`), standalone `.motionsync3.json` export/import (`turboism.motion_sync.io`), and event-driven Original Workflow Viewer audio preview/analysis (`turboism.motion_sync.ow_preview`) tools backed by `MotionSyncService` and `UserFileAccessService` grants.

### 0.68.36

- Add session-owned, event-driven MCP draft sessions (`turboism.draft.create`, `turboism.draft.stage`, `turboism.draft.preview`, `turboism.draft.publish`, `turboism.draft.cancel`) with non-mutating candidate preview diffs, optimistic revision pinning (`STALE_STATE`), and single-Undo-step atomic publishing.

### 0.68.35

- Replace live UI-thread parameter mutations and authoring transactions in `turboism.render.pose_grid` and `turboism.render.interpolation` with a detached, read-only software pose evaluator (`software.pose_evaluator`), reclassifying both tools as read-only (`X-Turboism-Read-Only` compatible) with zero Undo entries or live slider side effects.

### 0.68.34

- Add read-only full-model software diagnostic inspection (`turboism.render.inspect`) with explicit ROI / target auto-framing, exact reversible `modelToPixelTransform`, and toggleable wireframe, deformation strain heatmap, deformer hierarchy, bounds, isolate, and background dimming overlays, plus read-only CPU hit-picking (`turboism.render.pick`).

### 0.68.33

- Add event-driven MCP Streamable HTTP SSE streams (`GET /mcp`) on a dedicated bounded executor, `resources/subscribe` and `resources/unsubscribe` backed directly by the Turboism SDK `EventBus`, bounded per-session replay cursors with `Last-Event-ID` replay and deterministic `EVENT_GAP` (`409 Conflict`) detection, direct `notifications/turboism/job_completed` notifications with bounded `awaitTimeoutMs` across all seven async job domains, and an automatic companion SSE reader in `TurboismMcpBridge`.

### 0.68.32

- Restore explicit `AutoFace` type binding in `McpAutoFaceDomain` so the SDK plugin-consumer guard recognizes MCP's first-party `AutoFace` usage.

### 0.68.31

- Register the new `NativeExpressionPoseService` `UserFileHandle` save-as overloads (`saveExpressionTo`, `savePoseTo`) in the MCP SDK coverage ledger (`mcp-sdk-coverage.json`).
- Consolidate shared MCP domain primitives and Wave 1 native extension tool support across BlendShape, Parameter Interpolation, Rotate3D, AutoYure, AutoFace, and Parameter Controller domains, and align `McpParameterInterpolationDomain` error mapping so missing-model and budget failures report `NO_ACTIVE_MODEL` and `BUDGET_EXCEEDED`.

### 0.68.30

- Add native 3D Rotation (`turboism.rotate_3d.read`, `turboism.rotate_3d.apply`, Cubism 5.1.00–5.3.05), Parameter Controllers (`turboism.parameter_controller.read`, `turboism.parameter_controller.apply`, Cubism 5.2.00–5.3.05), and Auto Facial Motion (`turboism.auto_face.status`, `turboism.auto_face.apply`, Cubism 5.0.00–5.3.05) domains with `expectedState` optimistic concurrency tokens and standalone native-Undo readback envelopes.

### 0.68.29

- Add Eye Blink and Lip Sync effect parameter group tools (`turboism.effect_parameter_groups.read`, `turboism.effect_parameter_groups.apply`) for Cubism Editor 5.0.00 through 5.3.05, kept distinct from UI palette parameter folders.
- Add MotionSync settings inspection, undoable replacement, and non-dialog programmatic WAV baking tools (`turboism.motion_sync.read`, `turboism.motion_sync.apply`) for Cubism Editor 5.1.00 through 5.3.05.
- Add Glue vertex weight authoring (`set_vertex_bindings` in `turboism.glues.write`, vertex binding reads in `turboism.glues.read`) and transactional `GLUE` parameter binding targets in `turboism.parameter_bindings.write`.
- Extend `turboism.authoring.blend_shapes.read`/`.apply` with `delete_key`, `unbind`, `move_key`, `drawOrder`, `multiplyColor`, and `screenColor` morph authoring.
- Add Cubism 5.3 Part property read/write parity (`alphaComposition`, `multiplyColor`, `screenColor`, `maskIds`, `defaultOrder`, `shortName`, `editColor`, `sketch`) and `Drawable#setAlphaComposition` support to `turboism.authoring.properties.read`/`.write`.
- Extend `turboism.authoring.masks.read`/`.write` with an optional `kind` selector (`art_mesh` default, plus `part`) for Part clipping mask and `invertClippingMask` batch updates with preflight drawable validation and fail-closed rollback on pre-5.3 hosts.
- Add the stateless `turboism.authoring.mirror.*` domain (`warp`, `inspect`, `apply`, `art_mesh.read`, `art_mesh.control`) and upgrade `McpSdkCoverageGuardTest` to scan the full public `dev.turboism.sdk.cubism` interface surface automatically.
- Enable `turboism.export.moc.*` across Cubism 5.0.00–5.3.05 with `settings.targetFormat` selection and normalized native `model3.json` output, and enforce strict `McpRegisteredTool` capability/transaction registration parity.
- Add 12 handle-based `turboism.documents.*` workflow tools (CSV transfer, templates, physics/motion/embedded MOC3 export, animation scene import, and model replacement), `.can3` support in `turboism.documents.open`, and `bundleScoped` grants in `turboism.files.request_grant`.
- Align `turboism.animation.*` and `turboism.export.animation.*` gates to Cubism 5.0.00–5.3.05 with `RuntimeAnimationExporter` parity and add timeline mutator actions (`addTrack`, `addChildTrack`, `setTrackUserDataEvent`, `removeTrackUserDataEvent`, and `setAttributeProperties`).

### 0.68.28

- Add native Auto Sway (`AutoYure`) inspection (`turboism.auto_yure.read`) and standalone native-Undo authoring (`turboism.auto_yure.apply`) for Cubism Editor 5.1.00 through 5.3.05.
- Add verified Glue creation and Cubism 5.3 Part compositing setters (`useOffscreen`, `invertClippingMask`, `enableDrawOrderGroup`) across MCP domains and raise the SDK API floor to `[0.70.20,)`.
- Generalize parameter interpolation across ArtMesh/Warp/Rotation (`LINEAR`, `ELLIPSE`, `SNS_CURVE`) with `turboism.authoring.interpolation.read`/`.apply`, replace legacy `.apply` endpoints with CAS-guarded, transaction-eligible `.write` tools (`model_objects.write`, `parameters.write`, `parameter_bindings.write`, plus `parameters.update_definition`), and add `drawables.*` and `textures.psd.*` domains.

### 0.68.27

- Add Cubism 5 ArtPath inspection and editing tools (`turboism.art_paths.read`, `turboism.art_paths.write`) and support `art_path` object kinds across MCP model tools.
- Delegate MCP ArtMesh texture contour extraction to the shared `ContourTracer`, including its self-intersection fallback guard.
- Consolidate shared MCP domain error-code mapping, `parent_space` snapshot verification, and landmark rig input parsing helpers without changing wire contracts or runtime behavior.

### 0.68.26

- Enforce Bearer authentication on read and discovery methods when `requireAuthForRead` is enabled.
- Add inline feedback, empty states, and refresh status to `McpConnectionWindow`.
- Unlock default, non-default-axis, shared-form, and opacity keyform writes across ArtMesh, Warp, and Rotation deformers.

### 0.68.25

- Publish the bundled Live2D animation, Cubism 5 advanced-features, and face and head refinement guide resources, add the `animate_live2d_model` workflow prompt, and route the `rig_live2d_model` prompt to them.
- Expose semantic declarative ArtMesh tools (`inspect_silhouette` and `apply_declarative`) with selection, batch, whole-model, and Undoable transaction support.
- Align ArtMesh geometry tools with the 0.70.17 source-base Auto Mesh contract and document Python script plugins in the plugin-development guide.

### 0.68.24

- Publish bundled advanced-rigging and Live2D concepts guide resources and route the `rig_live2d_model` prompt to them.
- Publish the bundled plugin-development guide resource and add the `develop_turboism_plugin` workflow prompt with official documentation and public SDK links.
- Expand the plugin-development guide and prompt with Python SDK, Python plugin, Python script, packaging, Manage Plugins enablement and Plugin Directory submission workflows.

### 0.68.23

- Advertise batch `operations` as a standard array schema and document optional nested fields, so MCP clients keep nested property schemas.
- Report every schema issue in one reply and accept `translate.x`/`translate.y`, `scale.x`/`scale.y` and `bounds` aliases without conflicting duplicates.
- Add `turboism.authoring.deform_paths.inspect` and `turboism.authoring.deform_paths.apply` for native Cubism deform paths.
- Expose active canvas hint warnings through `turboism://active/canvas/hints` and the active document resource.
- Extend the bundled Live2D modeling reference with connectivity, hair, lash, mouth, parameter and atlas rules.

### 0.68.22

- Clarify Live2D blink, smile, and breathing physics guidance in the bundled modeling references.

### 0.68.21

- Configure server limits in Plugin Settings. Each session now keeps its own results.

### 0.68.20

- Update SDK coverage for image groups and progress dialogs.

### 0.68.19

- Expand the bundled `turboism://guides/modeling-reference` resource with eye sclera-mask blink/smile articulation, mouth layering/clipping and oral perspective, 4-parameter brow separation, eye/chest/garment Blend Shape physics, breathing scaling, and detachable garment toggles.

### 0.68.18

- Improve tool access for Antigravity and verify Cubism Undo operations.

### 0.68.17

- Inspect native rig interpolation and read modeling data with fewer requests.

### 0.68.16

- Switch model tabs, protect reference models, transfer parameters and deformers, and edit Warp and Rotation Inspector properties.

### 0.68.15

- Describe resource discovery and revision checks in the server instructions.

### 0.68.14

- Enhance texture atlas window control, occupancy metrics, and 16384px texture support (`#513`).

### 0.68.13

- Add ArtMesh texture inspection and constrained edge/ring meshing (`#499`).
- Add ArtMesh, texture atlas, and deformer visual inspection plus Inspector name/ID editing (`#501`).
- Complete project save, runtime export bundling, and texture atlas editing/algorithm controls (`#500`).

### 0.68.12

- Raise the API floor to `0.70.7`, expose Cubism native Model Template management and application, and streamline the MCP modeling surface.
- Add 3D anime head 9-axis reference solver, `pose_grid` overlay, 2.5D sculpt transforms, nested warp compensation, wave physics calibration, lossless warp subdivision, and cohesive 3D hair dome kinematics.
- Expose pendulum segment length, output scale and weight, preset-first physics authoring, output-scale calibration, `.physics3.json` exchange, cursor tracking, playlists, and live Physics Simulator window control.
- Expose native `labelColor` and optional palette `labelTextColor` styling for ParameterGroups, Parameters, Parts, Deformers, and ArtMeshes.
- Expose the bundled read-only Live2D modeling guide resource (`turboism://guides/modeling-reference`) and the `rig_live2d_model` workflow prompt for standalone MCP clients.

### 0.68.11

- Raise the API floor to 0.70.6, switch auto-mesh to native topology write, fix topology sync, support single-sided parameter axes and partial keyform writes, and add 503 grace waiting.

### 0.68.10

- Raise the API floor to 0.70.5, add canvas-space evaluated Warp deformer read and write tools, and preserve active user access on admin-owned Windows private state ACLs.

### 0.68.9

- Raise the API floor to 0.70.4 because the plugin links SDK skinning and blend-shape types that first shipped in 0.70.4.

### 0.68.8

- Add tools for PSD import, clipping masks, auto mesh, blend shapes, and skinning.

### 0.68.7

- Enforce object root types on tool schemas so external harnesses such as DeepSeek attach cleanly.

### 0.68.6

- Show the full agent prompt in a three-row field and consolidate SHA-256 handling.

### 0.68.5

- Extend Cubism 5.3.05 support and update the SDK coverage inventory.

### 0.68.2

- Bound UI teardown through the framework scheduler; reject stale queued window opens after disable or re-enable.

### 0.68.1

- Raised the minimum Turboism API to [0.70.20,), matching the SDK members this plugin uses.

### 0.1.0

- Initial release.

## Support and license

- **Project website:** [https://turboism.dev](https://turboism.dev)
- **Publisher:** Turboism Contributors
- **License:** Project License
- **Plugin ID:** `dev.turboism.plugin.mcp`

## Native model rendering

Call `turboism.render.state({})`, then pass its complete `state` as `expectedState` with explicit `width` and `height` to `turboism.render.capture`. Rendering reads the current pose without moving parameters or selection. Runtime validates exact host authorization and GPU readiness; failures return no cached or thumbnail fallback. State discovery alone does not establish renderer availability.

Limits: 1024 per dimension, 1,048,576 pixels, 3 MiB PNG, 2048 parameter metadata entries. These tools are excluded from authoring transactions because image results can exceed the per-step result budget. A changed document/history/pose discards the image. Returned metadata includes capture identity, timestamp, pose, history, dimensions and SHA-256. Pixel coordinates start at the top left; the SDK does not expose a model-to-pixel matrix, so `modelToPixelTransform` is null. Crop, pose-grid and scoped diagnostics are described below; real-host acceptance remains outstanding.

## Stored authoring geometry

`turboism.authoring.meshes.read`, `warps.read`, and `rotations.read` require discovered `documentId`, `modelId`, and `objectId`. The initial call omits `snapshotId` and starts at offset zero. Follow `nextOffset` with the same `snapshotId`; each page contains typed rows from one immutable SDK snapshot. No parameter, selection, or evaluation changes are performed. Source geometry, stored forms, and evaluated geometry remain distinct; these endpoints expose source/stored data only.

ArtMesh `mesh_form` rows also expose `opacity`: a finite native stored value, or `null` when that selector is not admitted or a legacy SDK implementation has no observation. Unknown never means `1`. Stored Morph values are returned without clamping or treating them as absolute ordinary opacity. These observations are included in immutable snapshot equality/CAS, and position/draw-order writers and landmark plans preserve them. This read does not mutate opacity or parameter pose; ordinary opacity writing is separately admitted through keyforms.write; Warp/Rotation opacity and stored colors still require separate contracts.

The `ordinary_write_support` row now includes a closed `operationSelectors` map: ART_MESH_POSITIONS, ART_MESH_DRAW_ORDERS, ART_MESH_VALUES (positions/order), ART_MESH_VALUES_WITH_OPACITY, WARP_CONTROL_POINTS, or ROTATION_FORMS for the observed object kind. The opacity entry independently checks its native selector extension, so geometry PRESENT can coexist with opacity ABSENT. Missing entries mean UNKNOWN; legacy providers return an empty map. These are snapshot-time selector observations, separate from reviewedHost, historySelectors, transactionCoordinator, writePermission and per-form eligibility. PRESENT does not grant a write or bypass default/shared/Morph/edit-state/CAS/budget/transaction checks. Rediscover after state changes; the writer still validates live. Dynamic session views retain these observations and the actual Warp/Rotation subtype through generic deformers.find/all, with the same generation guards.

Rows preserve native source/form/parameter GUIDs, complete axes and cells, shared references, default axis values, and parent identities. Never infer a default form from the first key or treat a display parameter ID as a GUID. Coordinates remain native SDK values; parent transforms and canvas/pixel conversion are not synthesized. Snapshot tokens belong to the requesting MCP session and expire after five minutes. Limits: 16 snapshots, 4MiB serialized rows per snapshot, 16MiB total serialized rows, 100,000 projected rows, 512 rows/240KiB per page. History/document changes require a new snapshot. Tokens retain the full SDK expected state for future CAS writers; they do not authorize writes. Stored writes use the separate keyforms.write contract; real-host acceptance remains pending.

### Ordinary stored keyform writes

Read issued authoring snapshots first. `turboism.authoring.keyforms.write` requires explicit `documentId`, `modelId`, unique `operationId` and `targets`. Each target supplies `kind`, `objectId`, `snapshotId`, and `edits`. Edits use a real `formGuid`, complete parameter-GUID `coordinates`, and full mesh `positions`, warp `controlPoints`, or rotation `form`, according to the live closed input schema. Complete snapshots and parent identities are checked for all targets before any setter and again inside one SDK transaction. Only independent, existing non-default ordinary forms are admitted; default/shared/Morph/topology edits are excluded. Limits: 8 objects, 64 forms, 16,384 points total and 768 KiB. This tool owns its transaction and cannot nest in `transaction.execute`. Rediscover snapshots after success/no-change.

Results include transaction receipts, full snapshot hashes and readback verification. After a lost response, call `turboism.authoring.keyforms.result` with `operationId`. Exact request reuse returns the retained result; conflicting reuse rejects. Treat RUNNING, ROLLED_BACK, OUTCOME_UNKNOWN and APPLIED_WITH_READBACK_WARNING distinctly. A missing result is unknown, not proof of no mutation. Retention is session-isolated, process-local and capped at 256 admitted operations across the server; entries are never evicted to allow replay, and new writes reject when full. Agent cancellation does not prove host rollback. Cross-session/restart recovery, real-host Undo/Redo and save/reopen remain separately unverified.

### Pose scans with mandatory restoration

Pass optional `expectedState`, `operationId`, `width`/`height`, `poses`, `timeBudgetMs`, and `restorePolicy:"always"` to `render.pose_grid`. Each pose has a unique label and `values` as `{parameterId: value}` or `[{parameterId,value}]`. Partial poses are relative to the original baseline, never the previous pose. This is a read-only tool (`software.pose_evaluator`) that captures one immutable UI-thread snapshot and evaluates/rasterizes poses off-thread without mutating live parameters, opening authoring transactions, or creating Undo entries (`receipt` and `transactionOutcome` are `null`).

Limits: 9 poses, 6 target parameters, 1,048,576 total pixels, 3 MiB total PNG, 240 KiB result metadata and 128 KiB planning/baseline metadata. At most 60 value writes/restores fit the SDK's 64-item transaction bound. Render state/capture parameter metadata is also bounded to 128 KiB. Duplicate parameter display IDs fail closed because the current SDK list aliases those handles; ordinal is not native GUID identity.

Each frame includes its actual pose state, parameter values, capture ID, PNG hash and imageContentIndex into this response's typed image blocks. Nine poses return nine images. The attachment count increases from eight to nine for XY grids; the 3 MiB PNG, 1 MiB HTTP request, 8 MiB Pi bridge and 256 KiB transaction step-result budgets do not increase.

After a transport timeout use status/result with operationId. Cancel and the maximum 30-second time budget are cooperative between host calls; they cannot forcibly interrupt GPU, setters or restoration. Failures/cancellation still restore and verify the full baseline; document/model/generation drift prevents writes to a new scope. parametersRestored=true means all baseline values were verified in the original scope; false means restoration is unproven. Distinguish FAILED, CANCELLED, TIME_BUDGET_EXCEEDED, RESTORE_UNVERIFIED and OUTCOME_UNKNOWN.

Retention is session-isolated and process-local: two image-bearing scans and 64 operation identities. Explicitly release terminal images after consuming evidence to permit further scans; metadata and replay protection remain. Released results contain no images, have null frame imageContentIndex and imagesReleased=true. Missing results are unknown, and cross-session/restart recovery is not provided. Real-host/GPU, visual-model consumption, quality and save/reopen acceptance remain separate.

## Scoped geometry diagnostics

`turboism.validation.geometry` consumes an issued `authoring.meshes.read` snapshot. Supply documentId/modelId/objectId/snapshotId, includeSource, referenceFormGuid, formGuids, thresholds and maxFindings. Stored comparisons require an explicit ordinary reference form of the same object; source-only uses an empty form list and null reference. Default/shared ordinary forms may be diagnosed; Morph-referenced or non-grid forms reject. Full native snapshot, parent and history identities are checked before and after analysis, including geometry changes without a revision change.

Implemented checks cover empty/unused/duplicate/non-manifold topology, winding consistency, triangle area/aspect, stored-reference winding/edge ratios and positive-area triangle interior overlaps within each selected geometry. Area uses absolute double-area relative to bounding-box diagonal squared; aspect is sum(edge length squared)/(2*sqrt(3)*absolute double-area). Set explicit finite thresholds. Limits: 32 target forms, 200 retained findings, 2M estimated work, 240 KiB result. Truncation or undefined comparisons produce INCOMPLETE; ok means diagnostics ran, never model acceptance. Boundary contacts, cross-object intersections, cracks, evaluated/interpolated geometry, UV/atlas, canvas, masks/occlusion and art quality remain explicitly unimplemented. This tool does not move parameters, selection, render or write.

Interior overlap uses an X-sorted bounding-box sweep and a separating-axis test on exact represented float coordinates. A conservative double roundoff bound selects exact binary-float BigDecimal predicates when needed. Containment, coincident triangles and adjacent fold-over can be warnings; shared edges/vertices or boundary contact alone are excluded. Findings locate triangleIndex and relatedTriangleIndex; indices describe the first triangle, while the issued topology locates the second. Source and each stored form are checked separately, with no cross-object comparison or automatic repair.

The existing 2M estimated-work budget is shared across base diagnostics, sorting, sweep visits and robust predicates. Exhaustion returns intersectionCheckComplete=false, analysisComplete=false, comparisonComplete=false and INCOMPLETE, rather than an all-clear. statistics reports completed intersectionPairsTested, intersectionSweepVisits (including pruned pairs) and estimatedWork. Findings/counts then describe only the inspected portion; reduce the selected form scope before another check. Finding retention truncation and undefined reference comparisons independently remain INCOMPLETE. Exact positive overlap is geometric evidence, not proof of an art defect or whole-model acceptance.

ArtMesh edits in `authoring.keyforms.write` may supply `positions`, `drawOrder` (integer 0..1000), or both with the same discovered formGuid and complete coordinates. A batch can mix these forms of edit. Order-only calls use the typed draw-order SDK writer and preserve vertices; combined/mixed calls use one combined SDK contribution. Omitted fields are filled from the immutable expected snapshot so both SDK lists identify the same forms. Retained positions also count against the 16,384-point budget. Default/shared/Morph protections, cross-object transaction, full readback, operationId and result semantics remain in force. Equal expected/after state skips setters inside the verified transaction; real-host Undo/Redo and visual occlusion still require acceptance.

ArtMesh ordinary edits also accept `opacity` (finite 0..1), alone or with positions/drawOrder. The corresponding stored opacity must be known and within the supported ordinary range. Mixed edits use the closed SDK `ArtMeshKeyformValues` batch, with omitted values retained from the complete expected snapshot; all target vertices, including retained positions, count toward the existing 16,384-point budget. Runtime independently admits the stored opacity read/write selectors, preflights every tuple/form/default/shared/Morph rule before mutation and uses one native keyform contribution. Full readback and existing operationId/result/rollback semantics apply. Existing ordinary_write_support.writerSelectors reports geometry infrastructure, not opacity-selector admission. This is stored ordinary opacity, not a current-pose setter, Morph opacity or automatic eye/mouth fading. Exact-host Undo/Redo, rendering and persistence still require acceptance.

## ArtMesh clipping masks

Native PSD opening can prompt for an import version. Complete that prompt before checking for an active model.
Refresh `turboism.documents.read` and check `turboism.documents.wait_ready`. Use the target `documentId` and `modelId` throughout.
Preview `turboism.authoring.masks.import_psd` with `dryRun:true` and `overwritePolicy:"SKIP_EXISTING"`.
Check `plannedCount`, `conflictCount`, `skippedCount` and the first 64 proposed assignments.
The preview also lists up to 64 PSD layer bindings per page, including unclipped artwork.
Pass `nextLayerOffset` as `layerOffset` on subsequent previews. Keep the source unchanged between pages.
Apply once with `dryRun:false` and omit the offset. The import processes the whole model.
Use `OVERWRITE_EXISTING` only for intentional replacement of manual masks.

Read up to 64 target IDs with `turboism.authoring.masks.read`. The default traversal includes up to 256 distinct ArtMeshes.
Use `includeDependencies:false` for direct inspection. Each target retains its `maskIds` and `inverted` flag.
Follow the returned IDs in separate batches for larger graphs.
For individual corrections, send `replacements:[{objectId,maskIds,inverted}]` to `turboism.authoring.masks.write`. An empty `maskIds` list clears a mask.

Match `layerBindings[].objectId` to the artwork and inspect `turboism.authoring.properties.read`.
For confirmed shadows, set ArtMesh `properties.colorComposition` to `MULTIPLY` via `turboism.authoring.properties.write`.
Use `ADD` for luminous highlights such as lower iris reflections. Preserve uncertain layers and intentional blend modes.
Check `blendMode` for `MULTIPLICATIVE` or `ADDITIVE`. Verify the render against the source.
After a lost response, inspect the current state before another write.

## Last-calculated ArtMesh observation

`authoring.meshes.evaluated.read` takes documentId/modelId/objectId and a same-session meshes.read authoringSnapshotId; optional snapshotId/offset/limit page through one immutable observation. It verifies full stored authoring state, parent/history and the complete native sample on every page; pose/calculated changes reject rather than mixing pages. It never calls model.update, renders, moves parameters or substitutes stored/Core geometry. Native GUID parameters preserve duplicate display IDs.

Freshness is always UNPROVEN: native passEntryTimeMillis marks entry, not successful completion. liveConsumedValuesMatch compares GUID/value maps only; live/consumed updateVersion values are independent signed counters, and interpolatedIdentity is native identity equality. None proves interpolation/evaluation succeeded. A missing calculated form produces no positions. CoordinateType remains a native label, with no asserted units or source/Core/pixel conversion.

Limits: 65,536 positions, 2,048 live and consumed parameters each, 4 MiB immutable sample; 512 rows/240 KiB per page. Shared authoring cache/session/TTL budgets apply; insertion retains the authoring parent without extending its TTL. This enables explicit observations for further diagnostics, not a fresh-frame or visual acceptance claim.

## Source-level object properties

`authoring.properties.read` accepts `kind` and `objectId`, or a `targets` array. Supply `documentId` and `modelId` to reject stale scopes.
`authoring.properties.write` accepts up to 64 targets. Each target needs `kind`, `objectId`, and a nonempty `properties` patch.
Read the target again after each edit. Inspect document history before retrying an uncertain write.

Both deformer kinds support `name`, `id`, `partId`, `parentDeformerId`, `opacity`, `multiplyColor`, and `screenColor`.
Use the actual part ID. Set `parentDeformerId` to `[Root]` to detach the parent deformer.
Use normalized opacity and RGBA channels. A scale of 1 means 100 percent.

| Kind | Inspector fields |
|---|---|
| `rotation_deformer` | `angle` and `baseAngle` use degrees. Positive `scale` changes the current form. The patch preserves pivot coordinates and reflections. |
| `warp_deformer` | `columns` and `rows` change conversion divisions. Resampling can change stored shapes. |
| `warp_deformer` | `bezierColumns` and `bezierRows` change an existing handle grid. Select `bezierEditLevel` 2 (default) or 3. Read `bezierLevels` first. |

Cubism shares `bezierEditType` across documents. Ask the user before changing this global preference.
Send only this field for one Warp and set top-level `confirmGlobalSetting` to true. Document Undo cannot restore this preference.
Cubism exposes `KEEP_RELATION`, `SMOOTH_1`, `SMOOTH_2`, `SMOOTH_3`, `SMOOTH_ALL`, and `TYPE_CUBISM_2_1`.

## Session file grants

`files.request_grant({operationId,mode,purpose,allowedExtensions})` requires an authenticated mutation request. Mode is READ or WRITE, purpose is printable text up to 200 characters, and 1–8 extension filters are required. The SDK owns the native chooser and permission checks. No path, native handle or file content is accepted or returned. Poll `files.grant_status({operationId})`; a granted result contains a session/process-only opaque grantId. The typed documents.save_as consumer is available; CMO3 OPEN uses a READ grant; general file content transfer is not exposed.

Requests and grants expire five minutes after admission, without renewal. `files.revoke_grant({operationId})`, session deletion and server shutdown invalidate the bridge capability and release native handles. Late grants are disposed. Revoking a pending request does not prove that the native chooser closed: nativeChooserPending and hostCancellationConfirmed distinguish these facts. Only one native chooser may remain pending, including after revocation/expiry; up to 128 request identities are retained without replay-enabling eviction. Full storage rejects new requests. Status not found does not prove a file operation's outcome. Grant creation has no Undo and does not open/save a model. Real-host chooser and persistence acceptance remain pending.

## Authorized model Save As

`documents.save_as` takes operationId, a same-session WRITE grantId restricted to allowedExtensions=["cmo3"], expectedState (the six-field state from stored authoring reads), and overwritePolicy=REJECT_EXISTING. Document/model/history are checked before grant consumption and again immediately before native dispatch. One-use bridge consumption reports CONSUMED; the native handle remains pinned through the invocation and is released on every completion path. READ, foreign, expired and spent grants fail closed. The operation is an external filesystem effect with no Undo; it cannot run inside transaction.execute.

Use `documents.file_result({operationId})` after response loss. Up to 128 operation identities are retained without eviction, isolated by session; identical replay never dispatches again. UI queue admission respects MCP cancellation, while an admitted native call is awaited to its actual result. EXECUTED records native SAVE_AS success, including possible no-op; FAILED/exception after dispatch yields OUTCOME_UNKNOWN. Readback changes produce STATE_READBACK_WARNING. persistenceVerified and reopenVerified remain false: no byte/hash or reopen validation is implied. Check the live command permissions and version before opening a CMO3 or PSD. Replacement is excluded until a user-visible overwrite-approval contract exists; the ordinary file chooser alone does not establish it.

## Authorized file observation

`files.inspect({operationId,grantId,maxBytes})` consumes a same-session READ grant and returns immediately; poll `files.inspect_result({operationId})`. maxBytes is explicit, 1..134217728. The SDK may report RUNTIME_UNAVAILABLE above 16 MiB on older implementations. The single global I/O/hash slot remains occupied until native read/hash completion; the SDK can transiently allocate multiple buffers. Results retain only small metadata, never paths, filenames or file bytes. Up to 128 operation identities are retained without replay-enabling eviction; identical replay does not read again. Grant consumption requires Bearer and is not transaction-eligible, even though it performs no filesystem write.

COMPLETE returns byteLength and SHA-256 only after a nontruncated read. TRUNCATED returns no hash. RUNNING/FAILED remain distinct. Hashing uses a dedicated worker outside registry locks; session deletion/server close discard late results and release handles after actual completion, without pretending native cancellation. fileStability=UNPROVEN: the SDK does not guarantee an immutable view while another process changes the file. documentAssociation=UNVERIFIED: a newly selected READ grant is not proof that the file is the SAVE_AS destination or matches model geometry. Compare observed hashes for evidence, then separately validate file identity, format and reopened model; this tool does not set documents.save_as persistenceVerified/reopenVerified.

`turboism.rig.rotation.plan` is a read-only building block for semi-automatic rigging. Supply an issued rotations.read snapshot, proposed write operationId and policy=REPLACE_ANGLE_FROM_DEFAULT. Choose either the legacy single-axis parameterGuid/nativeAnglePerParameterUnit pair, or axes with 1..3 explicit {parameterGuid,nativeAnglePerParameterUnit} entries covering every ordinary axis exactly once. Each axis requires at least two unique in-range keys and an exact default; the complete independent Cartesian grid is limited to 65 cells/64 non-default edits. Target angle = all-default stored angle + sum((cellKey - axisDefault) * gain), summed in snapshot axis order and rounded once to float. This replaces existing target angles and preserves each form's pivot/scale/reflections, default form, baseAngle, axes/cells and unrelated forms. Axis and cell coordinate identity uses GUIDs, not display IDs or input ordering. This is additive stored-angle planning, not composition of rotations or semantic XYZ/pivot inference; no native unit conversion. Preview is bounded to 128KiB. Complete native state, parent and history are checked before and after planning. Returned keyforms.write requires separate write admission and fresh CAS; no setter, pose movement, render or transaction occurs during planning. Evaluated interpolation, head volume/eye/mouth coordination and visual acceptance remain unverified.

Stored ArtMesh/Warp/Rotation pages now include `ordinary_write_eligibility` rows before geometry rows. Each has formGuid, snapshotEligible, reason and hostWriteAdmission=UNPROVEN. Reasons distinguish default/shared/Morph-referenced/unreferenced forms, missing default keys/cells, duplicate cells and shared defaults. The classification shares ordinary writer grid logic; it does not test host write selectors, permissions, edit mode, payload budgets or transaction admission. A malformed grid blocks all targets but remains readable. Metadata belongs to the immutable issued snapshot; pages do not reread native geometry. The write tool must still perform live CAS and native admission. No new tool is added.

Stored pages also include `ordinary_write_support`: hostVersion and UNKNOWN/PRESENT/ABSENT observations of reviewedHost, writerSelectors, historySelectors, transactionCoordinator and writePermission. New Runtime object views query existing selector authorization metadata without invoking setters or starting Undo; permission wrappers require model.read and report model.write independently. SDK defaults and unsupported legacy queries preserve UNKNOWN. These observations are captured with the issued snapshot, not renewed on later pages, and do not prove edit mode, default/form scope, payload/CAS or transaction admission. Even all PRESENT must not be interpreted as a successful write or exact-host acceptance. Per-form hostWriteAdmission stays UNPROVEN.

`turboism.rig.warp.plan` plans an existing complete, independent Warp ordinary grid with one to three explicit axis GUIDs. Each axis must have an exact default and declared keys on both sides; at most 65 cells. Supply 1..16 negative/positive endpoint anchors per axis (`controlPointIndex`, `dx`, `dy`, native stored coordinates). Controls use normalized inverse-square-distance interpolation; exact landmarks reproduce the requested displacement. Each key scales the field by its distance from default relative to the declared extreme key. Axis fields add. Optional `cornerCorrections` specify two or three distinct bound GUID/NEGATIVE-or-POSITIVE directions and 1..16 residual displacement anchors. Up to 20 unique side maps (12 pair quadrants + 8 triple octants for three axes) are allowed. Residual weights multiply only the declared axes' normalized side fractions, zero on any declared default/opposite side and one at the matching endpoint corner. Pair residuals extend across all third-axis keys; triple residuals vanish on any default plane. These are explicit stored-key corrections, not inferred perspective or evaluated interpolation. `REPLACE_CONTROLS_FROM_DEFAULT` replaces existing target controls, preserving default, dimensions, quadTransform, axes/cells and unreferenced forms. Max 64 edits/4096 planned points/240KiB output. Full native/parent/history checks run before and after planning; ordinary writer preflight is reused. Returns keyforms.write for separate permission/transaction/live CAS. It neither writes nor proves anatomical, perspective, foldover, continuity or visual quality. Replanning is stable, not cumulative.

`turboism.validation.warp` takes an issued warps.read snapshot, explicit ordinary referenceFormGuid, 1..32 formGuids, minimumAbsJacobianRatio and maxFindings. Optional proposedEdits use the existing ordinary writer preflight without committing; only selected targets may change, never the reference. Compare stored or proposed row-major control cells using four exact binary-float bilinear corner Jacobian determinants. Mixed signs flag local folding; corner abs(det)/cell bounding-box diagonal squared at or below the supplied threshold flags degeneracy. Regular cells compare orientation against the explicit reference; a mirrored regular reference is valid. Findings locate row/column and all four control indices. Irregular reference/target cells skip orientation comparison and comparisonComplete=false. Default/shared ordinary forms may be observed; unreferenced forms are rejected. Budget: 8192 cell samples including reference, 200 retained findings, 240KiB result; over budget returns no verdict. Truncation retains total counts. This is a bilinear control-grid proxy even with quadTransform=true: native interpolation, global overlaps, evaluated geometry, parent transforms, pose continuity and visual quality are omitted. Native state/parent/document/history are checked before and after; no write, render or transaction. Submit separately through keyforms.write with fresh CAS after review.

For a rig.warp.plan result, pass the selected target’s edits as proposedEdits and derive formGuids from those edits, rather than every form in the snapshot (which can include unreferenced forms). Choose the actual unchanged ordinary reference from the snapshot. Diagnostics do not authorize the subsequent write.

`turboism.rig.mesh.plan` uses an issued meshes.read snapshot and one to three explicit ordinary axis GUIDs on a complete independent grid, with an exact default and declared keys on both sides (max 65 cells). Each axis supplies 1..16 negativeAnchors/positiveAnchors (`vertexIndex`, `dx`, `dy`), using native stored positions and vertex order, never source/image/evaluated coordinates. Optional cornerCorrections use the same two/three-GUID NEGATIVE/POSITIVE directions and up to 20 unique pair/triple residuals as Warp. The shared inverse-square landmark engine scales each axis field from default to declared endpoints; residuals multiply only declared side fractions. Pair corrections extend across the third axis, while triple corrections vanish on any default plane. `REPLACE_POSITIONS_FROM_DEFAULT` replaces existing non-default target vertices without accumulating on replanning. Preserves source positions/UV/triangleIndices, stored draw orders, default, axes/cells and unrelated forms/Morph records. The mesh ordinary writer preflight rejects shared/default/Morph-referenced targets or reference; planning does not promise host write admission. Max 64 edits/4096 planned vertices/240KiB output; full native/parent/history checks before and after. No topology edit, inferred anatomy/perspective, rendering, pose movement or transaction. The returned keyforms.write request still needs separate admission and fresh CAS.

`validation.geometry` also accepts optional positions-only proposedEdits. Pass the mesh planner target edits directly and derive formGuids from those edits; select an unchanged explicit ordinary reference. Preflight constructs a detached proposed snapshot, rejects reference or unselected edits, and preserves source/UV/indices/draw order. The output reports proposedEditCount; original snapshot state is checked before and after, never written. Existing geometric checks, budgets, truncation/INCOMPLETE semantics and omitted visual/evaluated checks remain. A successful read or empty findings is not modeling acceptance.

`render.capture` and `render.pose_grid` accept optional `crop:{x,y,width,height}` in native raster pixels (top-left origin, x right, y down). Input width/height remain the full native raster dimensions, at most 1024 each; cropping does not change rendering or increase resolution. Crop must be a positive rectangle entirely inside that raster; invalid crops are rejected before rendering, or before pose writes in a scan. PNG/frame width/height describe the cropped output. renderWidth/renderHeight describe the source raster, crop records its rectangle; source pixel = output pixel + crop origin. Without crop, this metadata explicitly describes the full raster. modelToPixelTransform remains null; no inferred conversion to stored geometry is provided.

Pose scans use the same crop for every pose and retain source mapping with each typed image, including partial-failure evidence and restored results. Changing crop under an existing operationId is a conflict; replay/result returns retained pixels without a new render. Native per-frame/total pixel and time budgets still count the full raster; PNG byte budgets count returned crop bytes. This supports local eye/mouth comparison without claiming visual acceptance, native zoom or real-host verification.

`turboism.validation.raster` inspects PNGs retained by a terminal, unreleased pose-grid operation in the same MCP session. It never reads the live model or recaptures an image. Supply operationId and 1..32 unique checks with frameIndex, an explicit region (x/y/width/height in the cropped PNG, top-left origin), and inclusive minimumFraction/maximumFraction. color_fraction additionally requires minimumRgba/maximumRgba arrays in R,G,B,A order, with inclusive byte bounds; select alpha explicitly to exclude transparency/background. frame_difference requires referenceFrameIndex and byte tolerance: a pixel matches when any premultiplied-sRGB RGB or alpha channel difference strictly exceeds tolerance. Coordinates must have identical full raster/crop metadata; no registration or resampling occurs. Fractions use all ROI pixels as the denominator, with exact count-to-threshold comparisons. At most 4,194,304 ROI samples, 1,048,576 decoded pixels, 3MiB original PNG and 240KiB report. PNG byte length/SHA-256/actual dimensions are verified before use. Reports contain check configuration/counts/fractions/pass flags and checked frames' captureId/hash/pose/state/crop, with null imageContentIndex and no image/base64. checksPassed only covers the explicit thresholds; ok means the analysis ran, even when checks fail. Partial terminal scans may be inspected, while scanOutcome/parametersRestored/allRequestedPosesCaptured remain separate. Retained images do not prove current model freshness. Running/released/missing frames fail closed. This supports explicit eye-white/color-area/difference evidence where a caller has supplied meaningful ROIs and thresholds; it does not infer eye/mouth semantics or certify artistic quality.

The same `rig.warp.plan` also accepts `policy: "PROJECT_HEAD_VOLUME_FROM_DEFAULT"` with mutually exclusive `headVolume:{centerX,centerY,radiusX,radiusY,depth,cameraDistance}` and `axes:[{parameterGuid,component,degreesPerParameterUnit}]`. Cover all actual ordinary GUIDs exactly once with unique YAW/PITCH/ROLL components; no landmark/cornerCorrections fields are allowed in this mode. The profile uses native stored parent-space coordinates, with positive depth toward the virtual camera. For each stored default control, let u=(x-centerX)/radiusX, v=(y-centerY)/radiusY and z=depth*sqrt(max(0,1-u²-v²)); outside the ellipse z=0. Camera distance d lifts default 2D points along their rays: X=(x-centerX)*(d-z)/d, Y likewise. Apply mathematical right-handed yaw about +Y, then pitch +X, then roll +Z, around center/z=0, using (cellKey-axisDefault)*gain degrees; project centerX+d*X'/(d-Z') and similarly Y. This ray lift preserves the default view; zero-angle points are copied exactly. This is an image-defined depth approximation, not a reconstructed 3D ellipsoid or inferred anatomy. Radii must be positive, depth nonnegative, cameraDistance>depth with cameraDistance-depth at least 1% of cameraDistance. Per-cell yaw/pitch are limited to ±85°, roll to ±180°; reject initial/projected camera denominators below 1% of d and nonfinite/native-float overflow. Existing ordinary grid/default/shared and 65 cells/64 edits/4096 points/240KiB limits remain. The mode replaces each target from default rather than adding to existing rig geometry, preserves default/grid/quadTransform/axes/cells/unrelated forms and returns cornerCorrectionCount=0. Preview and `validation.warp` proposedEdits are read-only; actual writes require separate fresh CAS/authorization. The caller must confirm the head Warp, coordinate space, profile, axis signs, parent/child suitability and rendered poses; child interpolation, occlusion, eye/mouth coordination and artistic acceptance are not established by this template.

`turboism.authoring.keyforms.preview` accepts the exact `keyforms.write` request. It shares closed typed preflight, independent ordinary form restrictions, full native/parent/history CAS and aggregate budgets; it rechecks state after computing compact per-object/form differences and before/expected-after hashes. Reports requested/changed forms and points, draw order/opacity/reflection changes, maximum native point/origin displacement, absolute native angle delta (no wrapping/unit conversion) and scale delta. No-op forms retain empty changedFields. Distances belong to each object’s native stored space. Limits: 8 targets, 64 forms, 16,384 budgeted points (including retained positions in opacity/combined batches; order-only counts zero points), 768KiB input, 240KiB preview. `applied=false`, `readbackVerified=false` and `writeAdmission=NOT_CHECKED`: no transaction lookup, setter, pose/render, operation reservation or snapshot invalidation. Repeated preview is stable while state is unchanged; an already admitted operationId must use result lookup. Submit the reviewed request separately: write performs fresh CAS and live admission. Preview is neither write authorization nor geometry/visual acceptance.

`turboism.assets.binding.read` requires documentId/modelId/objectId and an issued meshes.read authoringSnapshotId. It reports source locked state, the exact authored textureInput (null only for truly unbound), and up to 1024 unique registered model images with id/name/dimensions/groupIndex. Atlas-region input is a separate kind, never a model-image guess. This is metadata/identity, not image pixels, source-layer semantics or proof of GPU sampling. Native hierarchy-lock/extension/host admission is authoritative.

Use the returned binding snapshotId with `turboism.assets.binding.bind`, an unused operationId and a discovered modelImageId. Full native geometry/forms/source, parents, lock, exact previous input (including native model generation), candidate metadata and history are compared before and inside an owned SDK transaction. Unbound unlocked ArtMesh with no parent deformer only; same-image input is a verified NO_CHANGE without calling native bind. Different images/atlas inputs are rejected; no overwrite/unlock/reparent. The SDK binding handle and exact textureInput must agree on model/image/mesh/generation, with geometry/UV/forms/parents/catalog preserved. In-transaction failures roll back. Native per-host permissions/Undo/extension limits still apply. Snapshot validity uses the shared 5-minute/16-entry/16MiB authoring cache, including retained native state; read output max 240KiB. No file grant, path, upload or pixel bytes are accepted here; authorized PNG registration uses separate assets.images.register jobs.

`assets.binding.result` returns retained historical evidence without host reads. Max 256 admitted operations per server, no eviction; identical requests replay without a new bind, conflicts reject. A missing result does not prove unchanged host state. Post-commit readback failure is APPLIED_WITH_READBACK_WARNING; lost response/recovery failure is OUTCOME_UNKNOWN. Neither is safe to retry blindly. Successful responses include native textureInput and a transaction receipt. Hashes cover document/model/mesh/source GUID and input kind/resource IDs, excluding generation/geometry (separately CAS checked). The successful binding token is invalidated; reread for another operation. This tool owns its transaction and is not eligible for transaction.execute. Rendering, visual acceptance and actual host Undo/Redo remain independent gates.

`turboism.assets.images.register` completes the PNG route from user-authorized bytes to a registered raw image/group/model image and ArtMesh binding. First discover the target with meshes.read and assets.binding.read; request a same-session READ grant with allowedExtensions=["png"]. Submit documentId/modelId/objectId, the binding snapshotId, grantId, unused operationId, name (1..128 nonblank/control-free characters), maxPngBytes (1..16MiB), maxPixels (1..16777216) and optionally lowercase expectedSha256. No filesystem path, attachment path, inline base64, overwrite or automatic unlock is accepted. Native source/group/image names use the explicit name, never the chosen filename.

Start returns immediately with a job; poll assets.images.result through QUEUED/PREFLIGHT/READING/VALIDATING/HOST_PENDING/HOST_RUNNING/TERMINAL. Model preflight occurs before the grant is consumed. Actual nontruncated bytes must satisfy header/pixel budgets (each dimension <=8192); the immutable authorized content is hashed, and Runtime validates native decode/dimensions. Failed/truncated/hash-mismatched reads never call registration. File evidence is not an immutable disk snapshot: fileStability=UNPROVEN. Native admission rechecks token TTL and complete geometry/forms/source/parents/lock/input/catalog/history CAS. The single owned SDK transaction must append exactly one raw image/group/model image with the declared name/dimensions and bind the intended model/mesh/generation, preserving old metadata and all native geometry/UV/forms. Failures roll back or report recovery failure. Read now exposes groupCount so new empty groups cannot escape the metadata checks; native extension/hierarchy/host/permissions/Undo still fail closed.

One global job holds the I/O/worker/host slot until actual completion. Max 128 operation IDs, no replay-enabling eviction; exact requests replay, conflicts reject. Pending reads are not cancelled; their lease closes only at actual read completion. Explicit assets.images.cancel prevents native admission, including the final transaction boundary; after hostAdmitted it records intent while retaining the actual commit/rollback/unknown result. Agent Abort/disconnect/server shutdown do not prove host cancellation. Session close blocks pre-admission work and removes result access; a missing result means unknown model outcome. Successful writeResult carries the actual rawImageId/textureInput, native receipt and full metadata hashes; fileEvidence is SHA-256/byte count/dimensions of exactly the immutable authorized content. Neither geometry/pixels nor disk stability are covered by metadata hashes; geometry has separate full CAS. Post-commit readback failure is APPLIED_WITH_READBACK_WARNING; a lost native response is OUTCOME_UNKNOWN, never a blind retry. Jobs retain no PNG bytes in result storage, cannot join transaction.execute, and do not prove GPU rendering, real-host Undo/Redo, save/reopen or complete PSD import.

The production catalog now spans multiple tools/list pages (50 per page). Follow nextCursor; Pi discovery tests include 83 tools and execute the second-page result/cancel tools.

## Complete rectangle atlas jobs

Use `turboism.atlas.read` with discovered documentId/modelId and explicit maxTotalPixels (1..67108864). The server retains the opaque native target for five minutes, up to 16 snapshots per server, bound to the MCP session and full document/model/history/native planning state. No target or filesystem path is returned or accepted. Temporary native packing invocations and polygon layouts are unavailable in this route.

`turboism.atlas.plan` accepts snapshotId, operationId and policy `SHELF_HEIGHT_DESCENDING`. Its applyRequest can be inspected and sent to `turboism.atlas.apply`; planning performs no writes or operation reservation and claims no optimal packing. Apply also accepts an explicit complete layout (including optional `rotationDegrees` and `scale`, empty planning canvases, explicit unique page names/sizes, exact margins/padding and page/pixel budgets) and runs synchronously inside `turboism.transaction.execute` (`transactionEligible: true`). `turboism.atlas.window` also supports interactive `add_page`, `delete_page`, and `resize_page`. Limits: 512 images, 32 pages, dimension 8192, 8192 total outline vertices, 240KiB projection/request.

Apply is asynchronous; poll `turboism.atlas.result`. One global active job and 256 retained operation identities prevent blind replay. `turboism.atlas.cancel` prevents native admission only; cancellation/disconnect/stop cannot claim admitted host work was cancelled. Native apply owns standalone atlas Undo; this is not transactionEligible, has no SDK transaction receipt and promises no MCP rollback. Exact Runtime admission remains authoritative. Provider failure/rejection or response loss is OUTCOME_UNKNOWN; a successful apply with failed readback is APPLIED_WITH_READBACK_WARNING. Normalized layout hashes/readback verify metadata only: ArtMesh texture bindings, pixel sampling, real Undo/Redo and save/reopen still require host acceptance.

## Authorized MOC packages

`turboism.export.moc.plan` accepts documentId/modelId, operationId, a same-session WRITE grantId with exactly ["zip"] filter, explicit writePolicy=REPLACE_AUTHORIZED_FILE, all native export settings (originX/originY/pixelsPerUnit and the five inclusion/edge booleans), and budgets (maxMocBytes64..67108864, maxArchiveBytes1..134217728, maxTotalPixels1..33554432). It normalizes native float settings, checks populated atlas metadata/Core inspection availability, and returns an exact executeRequest. Planning neither invokes export/Core byte inspection nor consumes the grant; writeAdmission remains NOT_CHECKED. Plans last5minutes, maximum16 retained. Source identity covers history and atlas metadata/order, not a full immutable geometry snapshot.

Send the issued executeRequest unchanged to `turboism.export.moc.execute`; poll result, and use cancel only to prevent file-write admission. The asynchronous job rechecks source/history, calls official MOC export across Cubism 5.0.00–5.3.05, requires exact settings and native texture order/dimensions, and requires admitted Core inspection. It encodes top-left ARGB to PNG, preserving MOC texture indices, and creates `model.moc3`, `textures/texture_NN.png`, normalized `model.model3.json` (plus optional `model.cdi3.json`, `model.physics3.json`, `model.userdata3.json`, `model.pose3.json`, `expressions/<name>.exp3.json`, and `HitAreas`), and `export-manifest.json`. No arbitrary archive paths or inline bytes. Unrequested assets are explicitly omitted; `fullCharacterDelivery`/`playerLoadVerified=false`.

Before writing, recheck TTL/history/atlas metadata and consume the one-use ZIP WRITE grant. REPLACE_AUTHORIZED_FILE explicitly permits atomic replacement of that user-selected target. New SDK writeBytesAtomicBounded supports explicit budgets up to128MiB in Runtime; the original writer retains its8MiB limit. The compatibility default delegates at most8MiB and fails closed above it. SDK native MOC/texture allocations occur before tighter MCP post-return budgets; encoding also requires temporary pixel/PNG/ZIP copies. One global job,128retained identities; exact replay never exports/writes again. Pending writes retain their lease/global slot until real completion, including cancel/disconnect/stop. WRITTEN means SDK atomic replacement reported success; false means NOT_WRITTEN, exceptional/lost completion OUTCOME_UNKNOWN. There is no Undo/automatic retry, file reread or player acceptance guarantee. Results contain only hashes/metadata, no ZIP/base64/paths/handles.

### Parameter organization plans

`parameters.structure.read` requires documentId/modelId and reads whole bounded folders, actual mixed folder/parameter child order, definitions and nullable Combined flags/reciprocal partners. Limits:128 folders,512 parameters,192KiB structural data; no current values, bindings, geometry, pose or selection changes. Duplicate display IDs and inconsistent trees/pairs fail closed. Each parameter row now includes its opaque native `guid`; identity scope is parameter GUIDs plus unique display IDs, full structural fields and six history bindings. Folder identity still uses display IDs/fields, **not native folder GUID CAS**. Same-display-ID parameter recreation with a different GUID rejects stale plans. Duplicate native parameter GUIDs and unavailable GUID readers fail closed; no ID/index fallback. Unknown Combined metadata remains null; it is not permission to move or pair that parameter.

`parameters.structure.plan` takes snapshotId and up to16 sequential closed edits: create_group (under root only), rename_group, remove_group, move_parameter, combine, uncombine. Create supplies ref; later edits may use `{"createdRef":"eyes"}` instead of existing-folder `{"id":"discovered-id"}`. The returned `~created-group:` IDs are provisional, never native inputs. Creating then immediately deleting that folder is unsupported, as are group reparent/reorder operations. Move uses explicit post-removal mixed-list insertIndex; uncombine before moving paired parameters or splitting a pair. Combine supports unpaired NORMAL parameters in one folder; the same existing pair is a no-op.

remove_group **deletes all descendant folders and parameters/rig data**. expectedGroupIds must exactly disclose the pre-order subtree including itself; expectedParameterIds must exactly match its parameters in model order. This is not a rig-preserving folder removal. Preview writes nothing and returns writeAdmission=NOT_CHECKED, expectedStructure, effects and hashes. Snapshots/plans share the source5min expiry,16 retained each.

Apply documentId/modelId/planId/operationId inside one owned SDK authoring transaction, with source/history checks and per-step structural readback; exact native folder/move/Combined/group-undo admission remains required. This tool cannot nest in transaction.execute and does not change legacy apply eligibility. Results include receipt, readbackVerified, rollbackStateVerified, observed createdGroups and actualAfterHash. Expected hashes use provisional IDs, actual hashes use discovered IDs. Rollback verification covers structural fields, not restored binding/form contents; created IDs in failed/unknown results may no longer exist.256 operation IDs retained without eviction; result and exact replay read no host. Query after timeout, never blindly replan/rewrite; stopping bridge waiting does not cancel a native commit. No restart recovery or live-host acceptance claim.

### New source/default meshes

`authoring.meshes.triangulate` previews detached native triangulation with explicit document/model, CANVAS geometry and normalized UVs. Returned positions may be merged/reordered; no UV correspondence is inferred or returned, and no model/selection is changed.

`authoring.meshes.create_plan` takes 1..8 meshes with name, existing parentPartId, nullable modelImageId, sourceGeometry and separate defaultPositions. Source/default share vertex count/order; UVs are [0,1]; empty, duplicate and degenerate faces are rejected. Limits:4096 vertices/24576 indices per mesh,16384/65536 total,768KiB request. Parent ancestry must be visible/unlocked. Null image deliberately creates an unbound mesh for later authorized PNG registration; it is no visibility claim. The plan captures all existing native mesh source/stored snapshots/GUIDs/parents/locks/image bindings, declared Part fields and image metadata/history. Part identity uses IDs/fields/history, not native GUID CAS. Max512 meshes/512 Parts/128 image groups/1024 images/262144 source+stored points/4MiB encoded state. Native allocation precedes post-return checks. Max16 plans/5min TTL, roughly64MiB encoded state plus native DTO overhead. Write admission is not checked by planning.

`authoring.meshes.create` uses planId+operationId inside one owned SDK transaction for batch creation and optional image binding. It checks full declared state, actual IDs/GUIDs/default forms, source/default/UV/topology and preservation of existing scoped objects. Returned default draw order/nullable opacity are observations, not rendered visibility. `create_result` and exact replay perform zero host reads;256 operation identities without eviction or restart recovery. All createdMeshes rows are historical observations: verified=true means readback succeeded then, not that the ID survives rollback. Use overall outcome/readbackVerified/rollbackStateVerified. expectedAfterHash is the request payload hash. Unknown outcome or committed readback warning is not retry-safe. Bridge cancellation only prevents admission; no native cancel or transaction.execute nesting. Real-host render/Undo/Redo/save/reopen acceptance remains pending.

### Reference modeling across tabs

Use the `turboism.` prefix for every tool below. Keep the same authenticated MCP session throughout the task.

1. Open the source model. Call `documents.read({})` and confirm its identity with the user.
2. For native rig transfer, ask before creating a persistent local template with `templates.create`. Do not overwrite existing templates.
3. Call `documents.set_reference({documentId,modelId,snapshotId})` with the current source identity. Keep the returned `referenceId`.
4. Request a `READ` grant with `allowedExtensions:["psd"]`. Let the user choose the target PSD.
5. Poll `files.grant_status`. Pass the grant and a fresh inventory snapshot to `documents.import_psd({operationId,grantId,documentSnapshotId})`.
6. Rediscover the new document and model IDs. Poll `documents.wait_ready({documentId,modelId})` until `ready:true`. Stop after a bounded timeout.
7. Inspect `reference.analyze({referenceId})`. Call `reference.match_parts` or `reference.compare` with `referenceId`, `documentId` and `modelId` for the active target.
8. Review the candidates. Choose either native template transfer or individual structural edits. Inspect the target after each change.
9. Save the target to a new file. Call `documents.clear_reference({referenceId})` after verification.

Each transfer requires `referenceId`, target `documentId`, target `modelId` and a fresh target `documents.read` `snapshotId`.

| Transfer | Additional arguments | Limits |
| --- | --- | --- |
| `reference.transfer_parameters` | `parameterIds` | Up to 128 unique, missing normal parameters. No folder or pair migration. |
| `reference.transfer_deformers` | `sourceDeformerId`, `targetPartId` | Creates one deformer. Does not copy keyforms, reparent meshes or reconstruct a tree. |
| `reference.transfer_rigging` | `templateId`, `artMeshMappings:[{templateArtMeshId,targetArtMeshId}]` | Preview the template first. Supply up to 128 explicit one-to-one pairs. |

The rig tool checks template mesh and deformer IDs. It checks parameter IDs when the reference contains parameter structure.
Matching IDs do not prove template provenance or deformation quality. Confirm the template and inspect the result in Cubism.
The native writers return their usual tool results. Never replay uncertain writes without inspecting target state and Undo history.

Each session can pin one source. The server accepts eight references with a 2 MiB limit per reference.
The snapshot includes spatial summaries, available bindings and optional parameter structure. It excludes live keyforms, pixels and physics.
Check `artMeshesTruncated` and `incomplete` before interpreting missing data. Release and recapture after source changes.
The server blocks model writes to pinned documents across its MCP sessions. Session cleanup releases that session's protection.
The guard does not prevent manual edits, other plugins or previously admitted native work.

Use `documents.activate({snapshotId,expectedActiveDocumentId,documentId})` for live inspection. Refresh the inventory after every switch.
`documents.close` takes the same arguments. Activate the target first. The host rejects ambiguous views and unsaved changes.
If confirmation fails, inspect the inventory before taking further action. Never infer file persistence from readiness.

### Document identity

`documents.read({})` works with empty/no-document sessions. It returns bounded path-free project/document/content identity metadata and active document; active model authoring/history binding is nullable when unavailable. Names are user-visible; no paths, resource pixels or native handles. It checks declared fields twice, not full model geometry or native document GUID identity. Max128 documents/128 contents/256 associations/192KiB,16 session snapshots/5min TTL; native snapshot allocation precedes budget checks. The content projection is not a full asset inventory.


### Initialize an ordinary parameter grid

`authoring.bindings.initialize_plan` takes documentId/modelId, kind (`art_mesh`, `warp_deformer`, `rotation_deformer`), objectId, an issued authoringSnapshotId, and 1..3 axes with explicit parameterId/parameterGuid/keys. Only a zero-axis source with one cell/form is admitted. Axes must be ordinary, nonrepeat, noncombined, currently at default; 3..9 distinct finite keys must include the exact default and values on both sides within range. Duplicate parameter display IDs/GUIDs are rejected. Limits: 27 Cartesian cells, 4096 source/control points, 32768 total stored samples; 512 parameter definitions/values and 240KiB metadata; 4MiB initial encoded state, 16 plans/16MiB total/5min TTL. The source snapshot's original TTL still applies. Planning neither changes pose/selection nor proves write admission.

`authoring.bindings.initialize({documentId,modelId,planId,operationId,target})` must echo the returned `plan.target` unchanged, making actual object/source/parameter/key scope visible in permission UI. It owns one SDK transaction, checks full native source/parent/lock/edit-level/history and all parameter GUID/definitions/values before and during writes, and calls value-based binding without invented point IDs. After each axis, readback must contain the exact complete Cartesian tuples, independent form GUIDs and unchanged original form content (mesh positions/draw order/nullable opacity, Warp controls, or complete Rotation value), including the default tuple. Source geometry/grid/baseAngle remain identical. Shared/missing/extra cells or changed content cause rollback; original form GUID placement is not assumed. Runtime exact-host/hierarchy/extension/permission/Undo admission is authoritative. Native allocation can precede MCP readback budgets; no real-host acceptance is claimed.

Only successfully verified final results return actual form GUID tuples. Re-read authoring snapshots and binding resources before rig edits; tuples are not writable snapshot tokens. Hashes cover document/model/object/source identity and stored projection, not whole-model state or rendered pixels. `initialize_result({operationId})` and exact replay read retained results without host reads; max128 admitted operations, no eviction or restart recovery. Missing/unknown/warning is not safe blind retry. Cancellation only prevents bridge admission; this is not transactionEligible or a native cancellation API. Rendering, geometry quality, Undo/Redo and save/reopen on a real model remain separate acceptance gates.


### Asset sources and layer relationship metadata

`turboism.assets.sources.read` takes documentId/modelId and `query:{artMeshIds:[],modelImageIds:[]}` (at most64 unique IDs per kind). An empty query reads binding metadata only. `turboism.assets.relations.read` reads the bounded full relationship projection and accepts no query. Both use typed texture metadata reads only: no PSD opening, pixels, file paths or mutations. Missing explicit anchors emit unresolved_anchor. currentRawImageId is distinct from linkedRawImageIds candidates; missing current metadata remains unresolved without candidate fallback. rawLayerId is scoped by rawImageId; nullable numeric psdLayerId is a separate identity. usingArtMeshIds can include inactive inputs; nullable currentInputIndex or empty inputs do not prove an unbound mesh. UNKNOWN source kind and transform/clipping availability are preserved without invented matrices, clipping values, left/right or facial semantics.

First read omits snapshotId with offset=0; later pages repeat the same session/tool/query/snapshotId. limit defaults128, range1..256; pages are capped240KiB and may contain fewer rows. Two typed reads must agree on projected data/native binding/generation; native observation revision may advance but never decrease. It is an observation sequence, not a history revision or write CAS. Cached pages are immutable historical metadata: subsequent pages check active document/model/history binding without rereading native relations or proving current freshness/whole-model atomicity. Non-renewing5min TTL,16 entries/16MiB total,4MiB complete encoding per entry;1024 raw images,2048 model images/meshes,256 groups,8192 layers/depth64,16384 links,32768 rows,192KiB per row. Native DTO allocation precedes MCP budget checks. These snapshots are not write tokens, file grants or visual acceptance.


### Ordinary keyform secant-slope diagnostics

`turboism.validation.keyform_continuity` takes a same-session authoring snapshotId, documentId/modelId, explicit kind/objectId, thresholds (maximumPositionSlopeChange/maximumAngleSlopeChange/maximumScaleSlopeChange, finite0..1e12) and maxFindings1..200. Requires a complete Cartesian grid of1..3 axes,3..9 distinct in-range keys each, at most27 cells/forms,4096 points/form and32768 stored samples. Actual keys are sorted and matched by parameter GUID; all adjacent triples on every axis line are checked with the remaining full tuple fixed. Missing/duplicate tuples, orphan forms, unsupported/over-budget grids fail without a verdict. Default/shared ordinary forms may be read; ArtMesh Morph snapshots are rejected, Warp/Rotation snapshots do not describe Morph combinations.

Each secant is delta stored value divided by (delta key / full parameter range); compare right minus left secant. Mesh vertices, Warp controls and Rotation origins use the Euclidean norm; Rotation angles use raw native degrees without shortest-angle wrapping, scale uses the raw scalar, and reflection changes always warn. Caller thresholds are explicit, not aesthetic defaults. Reports include actual axes/ranges/keys, three form GUIDs, full center tuple/key values, pointIndex or Rotation component, observed value and threshold. Inapplicable angle/scale maxima are null. analysisComplete=true requires all scoped comparisons; maxFindings only caps retained rows and findingsTruncated remains explicit.

Optional closed proposedEdits accept positions/controlPoints/full Rotation form and full GUID coordinates, reuse ordinary writer preflight, and cannot edit default/shared forms; nothing commits. Native full snapshot/parents/history are checked before and after analysis, without pose/selection/render/write. Request768KiB/result240KiB; native read allocation precedes algorithm budgets. Intentional curvature/reflection may warn; no findings only means these implemented stored-slope checks did not exceed thresholds. Native C0/C1 interpolation, between-key geometry safety, mixed derivatives, drawOrder/opacity, parent deformation and visual acceptance remain omitted.


### Explicit transfer of existing rig geometry

`turboism.rig.transfer_geometry.plan` generates a target-only keyforms.write request from two distinct objects of the same kind. Supply documentId/modelId/operationId, kind, policy=REPLACE_FROM_SOURCE_DEFAULT_DELTAS, source/target objectId/snapshotId, and axes mapping every sourceParameterGuid to a unique targetParameterGuid with complete sourceValue→targetValue key pairs. Exact defaults must map to defaults. No display-ID/nearest-key/name inference, resampling or binding creation. Both snapshots require complete1..3-axis Cartesian grids,2..65 keys per axis, at most65 cells/forms each and no orphan forms. ArtMesh Morph snapshots are rejected; Warp/Rotation snapshots do not describe Morph combinations. Source shared ordinary forms may be read; targets retain ordinary writer default/shared protection.

Mesh/Warp require equal point counts and an explicit full permutation sourcePointIndices[targetIndex]=sourceIndex. With an explicit invertible deltaTransform={xx,xy,yx,yy}, finite coefficients within +/-1e6, target points become targetDefault+matrix*(sourceForm-sourceDefault). Target default/source geometry/UV/topology/bindings/drawOrder/opacity are preserved; point correspondence and parent coordinate compatibility are caller decisions. Rotation instead requires angleGain within +/-1000 and reflectionPolicy=RELATIVE_XOR: add scaled raw angle delta to targetDefault, transform origin delta, multiply targetDefault scale by sourceForm/sourceDefault scale, and XOR the three reflection bits. Component transfer is not affine/rotation composition; angleGain is independent of matrix determinant.

All nondefault target forms are replaced by this policy, not merged with existing rig values. Both full native snapshots/identities/parents/history are checked before and after planning. Output state/default identities document that observation. sourceReadScope=VERIFIED_AT_PLAN_ONLY: generated values are historical; subsequent write CAS guards only target, not later source changes. Max4096 points/form,262144 combined stored samples,4096 planned samples (one form/origin sample per Rotation),768KiB request/240KiB output; native allocation precedes checks. Read-only, no operation reservation, snapshot invalidation, transactions, writes, pose/selection/render. Preview, separate write authorization/admission, geometry and rendered-pose checks remain required. This is not complete rig-copy or visual acceptance.

### Authorized CMO3 and PSD OPEN

`documents.open({operationId,grantId,documentSnapshotId})` consumes a same-session READ grant restricted to `["cmo3"]` or `["psd"]` and a current `documents.read` snapshot. Full document inventory and authoring state are checked before consumption and native dispatch, with TTL and capacity limits. Runtime requires model read/write and file read permissions; the host must support the file command. No paths, handles, arbitrary formats, close operations or overwrite are accepted.

`EXECUTED` / `NATIVE_OPEN_DISPATCHED_REDISCOVER_DOCUMENTS` means only native dispatch returned, including focus of an existing tab. Rediscover with `documents.read`; it proves neither first-open readiness nor file identity, persistence or reopened content. Query `documents.file_result` after uncertainty. OPEN and SAVE_AS share session-bound operation identities; replay does not redispatch. No Undo or native cancellation is promised.

`documents.read.state.hostObserved=false` can mean no observed project/document while the Editor command service remains available. It does not itself reject authorized OPEN. The current snapshot, command service, exact Runtime version/permissions and grant checks still apply.

### Server-Sent Events (SSE), Resource Subscriptions, and Job Await

- **SSE stream (`GET /mcp`)**: After completing `initialize` and `notifications/initialized`, clients may open a `GET /mcp` stream with `Accept: text/event-stream`, `MCP-Session-Id`, and `MCP-Protocol-Version` (plus `Authorization: Bearer <token>` when `requireAuthForRead` is enabled). Streams run on a dedicated bounded executor separate from the 4-thread POST request pool so open streams never starve tool calls or resource reads.
- **Resource subscriptions**: `initialize` advertises `resources.subscribe: true` and `resources.listChanged: true`. Call `resources/subscribe` and `resources/unsubscribe` with any supported resource URI (unknown URIs return JSON-RPC error `-32002`). The server subscribes directly to the Turboism SDK `EventBus` (`ProjectDocumentLifecycleEvent.After`, `HistoryLifecycleEvent.After`, `ModelUpdateEvent.After`, `SelectionChangedEvent`, and `TextureAtlasLifecycleEvent`) and pushes `notifications/resources/updated` (and `notifications/resources/list_changed` on document lifecycle transitions) without polling.
- **Replay cursor and `EVENT_GAP`**: Each session retains a bounded ring buffer of emitted events with monotonic sequence IDs. Reconnecting with `Last-Event-ID: <seq>` replays missed events in order; if `<seq>` fell behind the retained floor cursor, the server responds with HTTP `409 Conflict` and `code: "EVENT_GAP"` so the client can resynchronize from a fresh resource snapshot.
- **Async job completion and `awaitTimeoutMs`**: All async job domains (`files.grant.status`, `authoring.pose_grid`, `psd.roundtrip.status`, `authoring.image.register_result`, `authoring.atlas.apply_result`, `export.moc_result`, `export.animation.result`, and `export.animation.media_result`) push `notifications/turboism/job_completed` on terminal transition and accept an optional bounded `awaitTimeoutMs` (`0..60000`) parameter that wakes immediately via `CompletableFuture` or request cancellation without blocking the Cubism UI thread or `McpHostWorkLane`.
- **Stdio bridge**: `TurboismMcpBridge` automatically opens a companion `GET /mcp` SSE reader after `notifications/initialized` succeeds and forwards pushed JSON-RPC notifications to stdout alongside POST responses (disable with `-Dturboism.mcp.bridge.sse=false`). Session teardown (`DELETE /mcp` or idle expiry) cleans up subscriptions, ring buffers, and open SSE streams.
