---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.mcp
version: 0.68.64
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
| Version | `0.68.64` |
| Plugin ID | `dev.turboism.plugin.mcp` |
| Public catalog | 248 tools · 27 resources · 2 templates · 11 prompts |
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

1. Install and enable the plugin through Turboism's official release packaging, **Plugin Market**, or **Plugin Management**.
2. Open **Turboism → MCP Connection**. This window shows the current local address and bounded process-local connection/request history.
3. Copy the **Stdio client config** line into a local MCP client (recommended), the HTTP **Address** into a direct-HTTP client, or the **Agent prompt** into an agent that should configure the client itself. The preferred default is `http://127.0.0.1:43123/mcp`; if that port is already occupied (for example, when running multiple Cubism instances), the server automatically falls back to the next free consecutive loopback port (controlled by Plugin Settings or `-Dturboism.mcp.autoPortFallback=true|false` and `-Dturboism.mcp.maxPortProbeCount=64`). Stdio clients never see the token; direct-HTTP clients must send `Authorization: Bearer <token>` (contents of `mcp.token` in the plugin state directory) for mutating tool calls and session close.
4. Keep the window open when diagnosing a client connection; use **Refresh** to load the newest history entries.
5. Programmatic local consumers may inspect per-instance discovery records under `instances/<instanceId>.json` or read the owner-protected `mcp-connection.json` from the per-user plugin state directory. When multiple Cubism instances run simultaneously, `TurboismMcpBridge` supports `--list-instances`, `--instance <id|pid>` (`TURBOISM_MCP_INSTANCE`), `--project <name|path|documentId>` (`TURBOISM_MCP_PROJECT`), and `--endpoint <loopback-url>` (`TURBOISM_MCP_ENDPOINT`), defaulting to the most recently active live instance.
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

**Mistral Vibe CLI**

1. Open the MCP connection window and select **Mistral Vibe**.
2. Choose the tool scope and copy the TOML snippet.
3. Add the snippet to `~/.vibe/config.toml`. Replace any existing `turboism` server entry.
4. Restart Vibe with a JDK on its `PATH`.

The stdio bridge reads the token locally. The snippet contains no credentials.
The Turboism ACP plugin attaches the bridge automatically when it launches Vibe.

### Offline help and catalog discovery

On startup, the plugin atomically publishes `help-catalog.json` next to `TurboismMcpBridge.java` in its state directory. External agents can inspect domains, operation schemas, and bundled reference guides offline (without Cubism running or opening any network socket):

```bash
java <plugin-state-dir>/TurboismMcpBridge.java help domains --output json
java <plugin-state-dir>/TurboismMcpBridge.java help domain blend_shapes --output json
java <plugin-state-dir>/TurboismMcpBridge.java help operation turboism.blend_shapes.write --output json
java <plugin-state-dir>/TurboismMcpBridge.java help search "blend shape" --limit 10 --output json
java <plugin-state-dir>/TurboismMcpBridge.java help guide modeling-reference --section "Workflow" --output text
```

Supported flags include `--output json|text`, `--scope read_only|modeling|animation|authoring|all`, `--type all|operation|guide`, `--domain <domain>`, `--limit <n>`, `--section <heading>`, `--start-line <n>`, `--end-line <n>`, `--state-dir <dir>`, and `--catalog <path>`. You can also query the JAR-bundled snapshot directly via `java -cp <mcp-plugin.jar> dev.turboism.plugin.mcp.support.McpHelpCli <subcommand>`.

When connected to a live server in `minimal` or `grouped` tool shape, the same catalog and search engine are exposed as read-only meta-discovery tools alongside `turboism.catalog.call`:

- `turboism.catalog.list_operations`: lists domains and operations with scope/query filters.
- `turboism.catalog.get_operation`: returns full `inputSchema`, `outputSchema`, `scopes`, and `relatedGuides` for an operation.
- `turboism.catalog.search`: multi-token weighted search across operations and bundled guide sections with ranked snippets.
- `turboism.catalog.get_guide_section`: lists bundled guides, returns a guide table of contents, or reads a specific section (with optional `startLine`/`endLine` clipping).

### One-shot and batch CLI (`McpCallCli`)

On startup, the plugin also publishes thin cross-platform launcher scripts (`turboism-mcp-call` and `turboism-mcp-call.cmd`) next to `TurboismMcpBridge.java` and `help-catalog.json` in its state directory. Terminal agents and automation scripts can invoke MCP tools directly without configuring an MCP Host, with local `McpJsonSchema` pre-flight validation and automatic decoding of PNG/JPEG/WebP `ImageContent` to `--out-dir`:

```bash
<plugin-state-dir>/turboism-mcp-call turboism.documents.read
<plugin-state-dir>/turboism-mcp-call turboism.render.pose --out-dir ./shots --width 512 --height 512
printf '{"tool":"turboism.documents.read","arguments":{}}\n' | <plugin-state-dir>/turboism-mcp-call --batch-stdin --out-dir ./shots
java -cp <mcp-plugin.jar> dev.turboism.plugin.mcp.support.McpCallCli turboism.documents.read --state-dir <plugin-state-dir>
```

Supported options include `--instance <id|pid>`, `--project <name|id|path>`, `--endpoint <url>`, `--state-dir <dir>`, `--body-json <json>`, `--stdin`, `--batch-stdin`, `--out-dir <dir>`, `--inline-images`, `--list-instances`, and schema-driven `--<param> <value>` flags. Exit codes distinguish success (`0`), tool/business error (`1`), usage/schema validation error (`2`), and connection/auth error (`3`).

## Public MCP catalog

### Tools

| Tool | Purpose |
|---|---|
| `turboism.model_objects.read` | Reads bounded active model objects and returns the CAS `state` (`documentId`, `modelId`, `historyGeneration`, `historyRevision`) for guarded writes. |
| `turboism.model_objects.write` | Applies ordered create, rename, reparent, and delete operations with `expectedState` CAS validation (`transactionEligible: true`; `delete` requires `confirmDelete: true`). |
| `turboism.parameters.write` | Applies typed parameter value, creation, group, native `labelColor`, and optional `labelTextColor` operations with `expectedState` CAS validation (`transactionEligible: true`). |
| `turboism.parameters.update_definition` | Updates an existing parameter definition with `expectedState` CAS validation (`transactionEligible: true`). |
| `turboism.parameters.structure.read` | Read bounded parameter folder mixed order, definitions and explicit Combined metadata. |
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
| `turboism.drawables.write` | Applies typed drawable writes (including `create_hit_test`) with `expectedState` CAS validation (`transactionEligible: true`). |
| `turboism.textures.psd.export` | Starts an authorized PSD export for an existing raw image. |
| `turboism.textures.psd.status` | Queries retained status for an asynchronous PSD round-trip job. |
| `turboism.textures.psd.replace` | Replaces an existing raw image from an authorized PSD grant. |
| `turboism.textures.psd.release` | Releases retained PSD round-trip job state. |
| `turboism.glues.read` | Lists or reads exact-version Glue authoring state and vertex weights. |
| `turboism.glues.write` | Applies one Undo-aware Glue mutation, including `set_vertex_bindings`. |
| `turboism.textures.read` | Reads bounded texture-library metadata (`rawImages`, `modelImageGroups`, `textureAtlases` with `lockedCachedAtlas`, `textureInputMode`, `previewReductionRatio`, and capabilities) and a fresh state token. |
| `turboism.textures.write` | Applies one guarded texture-library operation (including `resize_texture_atlas`, `set_texture_input_mode`, `set_preview_reduction_ratio`, and `generate_raw_images_from_atlas`) with native Undo (`transactionEligible: true`). |
| `turboism.atlas.read` | Read a bounded session-retained complete atlas snapshot. |
| `turboism.atlas.plan` | Build a deterministic shelf plan, invoke a registered third-party packing algorithm (`ALGORITHM`), or patch placements/pages (`EDIT`) without writes. |
| `turboism.atlas.apply` | Apply a complete texture-atlas layout (rectangle or rotated/scaled polygon placements) with native Undo (`transactionEligible: true`; synchronous inside transactions, async job standalone). |
| `turboism.atlas.result` | Read retained atlas job outcome without host access. |
| `turboism.atlas.cancel` | Request cancellation before native admission. |
| `turboism.atlas.window` | Inspect live Texture Atlas editor session summary, list native and third-party packing algorithms, and select the active auto-layout algorithm. |
| `turboism.export.moc.plan` | Inspect export settings/source metadata (Cubism 5.0.00–5.3.05, optional `settings.targetFormat`, `settings.exportType` (`SDK`/`NIZIMA`), `settings.nizimaModelName`, `settings.nizimaPreviewTextureScale`, `includePhysics`, `includeUserData`, `includeHitAreas`, `includePose`/`poseGroups`, `expressions`, and `settings.includeArtMeshDisplayInfo`), validate saved `.cmo3` availability and unified dual-resolution pixel budgets for `NIZIMA`, and issue an immutable session plan without exporting or consuming a grant. |
| `turboism.export.moc.execute` | Start official MOC/Core validation, ZIP encoding — either default `SDK` single-bundle (`MOC_STATIC_PACKAGE`: `model.moc3`, PNG atlas, normalized native `model3.json` with optional `.cdi3.json`, `.physics3.json`, `.userdata3.json`, `.pose3.json`, `expressions/*.exp3.json`, and `HitAreas`) or `NIZIMA` dual-resolution three-bundle (`MOC_NIZIMA_PACKAGE`: `export.zip`, `preview.zip`, `original.zip`, `export-fidelity-report.json`, and `export-manifest.json`) — and an authorized atomic file write. |
| `turboism.export.moc.result` | Read retained export/file outcome and artifact hashes without host reads. |
| `turboism.export.moc.cancel` | Request cancellation before file-write admission. |
| `turboism.history.read` | Reads the immutable native Undo-history snapshot. |
| `turboism.history.undo` | Performs guarded Undo with generation, revision, and optional entry identities. |
| `turboism.history.redo` | Performs guarded Redo with generation, revision, and optional entry identities. |
| `turboism.transaction.execute` | Groups eligible reads and Undo-aware writes into one authoring transaction. |
| `turboism.transaction.read_batch` | Runs up to 32 eligible read-only tools atomically in one UI-thread snapshot with backward `$ref` resolution and consistent state verification. |
| `turboism.draft.create` | Opens a session-owned staging draft pinned to the current document/model/history revision without mutating the model. |
| `turboism.draft.stage` | Validates and stages ordered transaction-eligible steps onto an open draft, incrementing its monotonic `draftSequence`. |
| `turboism.draft.preview` | Computes non-mutating candidate diffs (parameter, model-object, snapshot, and target summaries) and staleness status for a staged draft. |
| `turboism.draft.publish` | Re-verifies pinned document/model/history state and atomically commits all staged steps in a single Undo-wrapped authoring transaction (rejecting stale drafts with `STALE_STATE`). |
| `turboism.draft.cancel` | Discards an open draft and releases its session-local staging state without touching Cubism Undo history. |
| `turboism.authoring.meshes.read` | Read paged immutable ArtMesh source geometry, GUID axes/cells/forms and morph identities. |
| `turboism.authoring.warps.read` | Read stored Warp grids, complete GUID axes/cells/forms and control points. |
| `turboism.authoring.rotations.read` | Read Rotation base angle and each stored form, with complete GUID axes/cells. |
| `turboism.render.state` | Read the active document/history/pose binding and render budgets without invoking the renderer. |
| `turboism.render.capture` | Capture a state-bound native model PNG as typed MCP image content. |
| `turboism.render.pose_grid` | Render up to nine explicit poses on a detached immutable snapshot without mutating live parameters or adding Undo entries. |
| `turboism.render.interpolation` | Inspect key intervals, parameter matrices and paths with labeled PNG sheets, individual PNGs or GIF previews. |
| `turboism.authoring.masks.read` | Read a bounded ArtMesh or Cubism 5.3 Part (`kind: "art_mesh" \| "part"`) clipping mask dependency snapshot with source GUIDs. |
| `turboism.authoring.masks.write` | Conditionally replace ArtMesh or Cubism 5.3 Part clipping mask lists and `replacements[].inverted` in one SDK transaction. |
| `turboism.authoring.mirror.warp` | Mirror Warp Deformer geometry across an explicit axis without mutating stored model state. |
| `turboism.authoring.mirror.inspect` | Inspect symmetric mirror pairing and counterpart diagnostics for active model objects. |
| `turboism.authoring.mirror.apply` | Apply verified symmetric mirror updates to Warp Deformers and paired objects. |
| `turboism.authoring.mirror.art_mesh.read` | Read ArtMesh mirror counterpart candidates and symmetry metadata. |
| `turboism.authoring.mirror.art_mesh.control` | Apply bounded ArtMesh mirror symmetry controls across paired vertices. |
| `turboism.authoring.deform_paths.inspect` | Inspect native Deform Path curves and control points on ArtMeshes or Warp Deformers (optional `coordinates` for keyform curves). |
| `turboism.authoring.deform_paths.apply` | Create, update, deform, or remove native Deform Paths on ArtMeshes or Warp Deformers inside authoring transactions (`transactionEligible: true`). |
| `turboism.authoring.properties.read` | Read source visibility, lock, culling, colors, Cubism 5.3 `alphaComposition` and Part compositing properties (`maskIds`, `defaultOrder`, `shortName`, `editColor`, `sketch`), native `labelColor`, and optional `labelTextColor`. |
| `turboism.authoring.properties.write` | Batch-update source properties (including Cubism 5.3 `alphaComposition` and Part properties), native `labelColor`, and optional palette `labelTextColor` for up to 64 objects. |
| `turboism.files.request_grant` | Request a user-chosen session file grant asynchronously (supports `bundleScoped: true` for multi-file embedded exports). |
| `turboism.files.grant_status` | Poll authorization without waiting for the native chooser. |
| `turboism.files.revoke_grant` | Withdraw a grant and discard any late native authorization. |
| `turboism.documents.open` | Open a `.cmo3`, `.can3`, or `.psd` file with a one-use READ grant. |
| `turboism.documents.import_psd` | Import an authorized PSD into a new modeling document (optional `blendModePolicy`: `FOLLOW_TARGET_VERSION` default or `FORCE_5_2_EARLIER` on Cubism `5.3.01+`; optional `previewReductionRatio`: `1`, `2`, `4`, or `8`). |
| `turboism.documents.reimport_psd` | Re-import an authorized PSD into the active modeling document (`REPLACE_RAW_IMAGES` or `ADD_AS_NEW_LAYERED_IMAGE`; optional `blendModePolicy`: `FOLLOW_TARGET_VERSION` or `FORCE_5_2_EARLIER` for `ADD_AS_NEW_LAYERED_IMAGE` on Cubism `5.3.01+`) under Undo. |
| `turboism.documents.save` | Save the expected active model in place with CAS verification. |
| `turboism.documents.save_as` | Save the expected active model to a user-authorized destination (`REJECT_EXISTING` or `REPLACE_EXISTING`). |
| `turboism.documents.csv_import_model_ids` | Import model object IDs from CSV through an authorized READ grant. |
| `turboism.documents.csv_import_parameters` | Import parameter definitions from CSV through an authorized READ grant. |
| `turboism.documents.csv_export_model_ids` | Export model object IDs to CSV through an authorized WRITE grant. |
| `turboism.documents.csv_export_parameters` | Export parameter definitions to CSV through an authorized WRITE grant. |
| `turboism.documents.import_scene_from_animation` | Import scenes from an authorized `.can3` animation file through a `READ` grant (optional `sceneNames`, `sceneGuids`, `tagSuffix`, `openImportedScenes`) wrapped in a single animation-document Undo group. |
| `turboism.documents.export_as_template` | Export the active model as a `.cmo3` template through an authorized WRITE grant. |
| `turboism.documents.export_embedded_model` | Export embedded MOC3 model artifacts through a bundle-scoped WRITE grant with typed export options. |
| `turboism.documents.export_motion` | Export `.motion3.json` motion files through an authorized WRITE grant with typed export options. |
| `turboism.documents.import_motion` | Import `.motion3.json` or legacy `.mtn` motion files onto a Live2D model track through an authorized READ grant with typed import options. |
| `turboism.documents.export_physics_settings` | Export `.physics3.json` settings through an authorized WRITE grant (supports optional `ignorePhysicsFps`). |
| `turboism.documents.export_model_as_png` | Export the active model as a PNG image through an authorized WRITE grant (`widthPixels`, `heightPixels`, optional `backgroundColor`). |
| `turboism.documents.export_model_as_psd` | Export the active model as a layered PSD image through an authorized WRITE grant (`widthPixels`, `heightPixels`, optional `backgroundColor`). |
| `turboism.documents.apply_modeling_template` | Apply a `.cmo3` modeling template through an authorized READ grant. |
| `turboism.documents.replace_model` | Replace a model reference in an animation track through an authorized READ grant. |
| `turboism.documents.replace_model_resource` | Replace a model resource through an authorized READ grant. |
| `turboism.documents.inspect_part_package` | Inspect a `.cmp3` Cubism part package header and metadata through an authorized READ grant without mutating the active model. |
| `turboism.documents.export_part_package` | Export selected model parts to a reusable `.cmp3` part package through an authorized WRITE grant. |
| `turboism.documents.import_part_package` | Import a `.cmp3` Cubism part package into the active modeling document through an authorized READ grant. |
| `turboism.documents.file_result` | Read a retained native file-command outcome without waiting for UI. |
| `turboism.capabilities.read` | Reads operation effects, version support, transaction eligibility, and SDK coverage. |
| `turboism.editor_commands.execute` | Executes discoverable direct and verified typed non-file Editor commands (`canvas_settings`, `external_app_settings`, `grid_settings`, `resize_model`, `modeling_reflection`, `new_animation`, plus verified Wave 1/2 modeling and animation commands; listed dynamically in `turboism://host/editor-commands`). |
| `turboism.physics.presets` | Lists, edits, applies, and resets physics presets, and imports or exports preset XML. |
| `turboism.physics.simulate` | Simulates physics sweeps, runs 60Hz transient and release-response audits (`audit_transient`, `audit_release_response`), calibrates output scale, and exchanges `.physics3.json`. |
| `turboism.physics.window` | Controls the Physics Simulator window, cursor tracking, playlists, and scene groups. |
| `turboism.animation.read` | Reads active `.can3` animation scenes, tracks, attributes, keyframes, markers, and user data events across Cubism 5.0.00–5.3.05. |
| `turboism.animation.scene.write` | Mutates animation scenes and tracks, including `addTrack`, `addChildTrack`, `setTrackUserDataEvent`, and `removeTrackUserDataEvent`. |
| `turboism.animation.keyframe.write` | Edits animation keyframes, curve types, Bezier handles, and `setAttributeProperties` (`active`/`editable`). |
| `turboism.animation.playback` | Controls animation timeline playhead, playback state, and preview range across Cubism 5.0.00–5.3.05. |
| `turboism.animation.bake` | Runs native animation bake workflows: `mode: "evaluated"` (default, 5.2.00–5.3.05) for single-attribute evaluated curve baking, or `mode: "physics"` (5.0.00–5.3.05) for non-dialog native multi-output physics-to-animation baking with two-loop settle pass, `OPTIMAL_CURVE`/`EVERY_FRAME` fitting, `ParamBreath` exclusion, optional `_COPY` scene backup, and single native Undo step. |
| `turboism.animation.form.read` | Reads Form Animation object tracks and keyframes on a Live2D model animation track (`GLOBAL` / `LOCAL` scopes). |
| `turboism.animation.form.write` | Creates, updates, or removes Form Animation keyframes on a Live2D model animation track with native Undo. |
| `turboism.animation.frame.evaluate` | Evaluates animation timeline frames offline on a detached immutable snapshot (parameters, Part opacities, optional Form Animation, non-mutating `onlyTrackGuids` / `excludeTrackGuids` filters, nested scene tracks) and optionally software-renders PNGs without mutating live playhead, `soloSwitch`, parameters, or Undo history (Cubism 5.0.00–5.3.05). |
| `turboism.animation.frame.trace` | Traces ordered channel writes and override reasons (`applied`, `overridden`, `muted`, `hidden`, `filtered_out`, `zero_weight`, `inactive_attribute`, `out_of_range`, `unsupported_dynamic_effect`) at a frame offline on a detached snapshot with zero live side effects (Cubism 5.0.00–5.3.05). |
| `turboism.effect_parameter_groups.read` | Reads Eye Blink and Lip Sync effect parameter groups across Cubism 5.0.00–5.3.05. |
| `turboism.effect_parameter_groups.apply` | Replaces Eye Blink and Lip Sync effect parameter groups with CAS validation and native Undo. |
| `turboism.motion_sync.read` | Reads active model MotionSync settings across Cubism 5.0.00–5.3.05. |
| `turboism.motion_sync.apply` | Replaces MotionSync settings or runs non-dialog WAV MotionSync baking from an authorized audio grant. |
| `turboism.rotate_3d.read` | Reads native Apply 3D Rotation Expression (`CRotate3DExtension`) bindings across Cubism 5.1.00–5.3.05 with a fresh CAS state token. |
| `turboism.rotate_3d.apply` | Applies or removes 3D Rotation bindings on deformers, ArtMeshes, or ArtPaths with `expectedState` CAS validation and standalone native Undo (`5.1.00–5.3.05`). |
| `turboism.parameter_controller.read` | Reads Cubism 5.2.00–5.3.05 Animation Parameter Controllers on the active model track, optionally exports `.paramctrl3.json`, and queries non-destructive `PreviewSceneCache` status via `previewCacheFrame` or `previewCacheRange`. |
| `turboism.parameter_controller.apply` | Creates, updates, removes, or imports `.paramctrl3.json` Parameter Controllers, runs permanent headless `bake` (with optional `headControllerGuids` filtering; `preview_bake` is a deprecated compatibility alias for permanent bake), or manages non-destructive `PreviewSceneCache` (`refresh_preview_cache`, `clear_preview_cache`) with `expectedState` CAS validation and standalone native Undo (`5.2.00–5.3.05`). |
| `turboism.auto_face.status` | Checks local Auto Facial Motion ONNX model readiness without network downloads across Cubism 5.0.00–5.3.05 and returns 7-region motion slider state (`motionSliders`) plus a fresh CAS state token. |
| `turboism.auto_face.apply` | Generates facial deformers (with optional per-part mesh `divisionOverrides`), generates XY/4-corner facial motion keyforms, or adjusts 7-region motion sliders (`adjust_motion_sliders`) headlessly inside standalone native Undo after verifying local ONNX models (`5.0.00–5.3.05`). |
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
| `turboism.modeling.solo.read` | Reads the active Cubism modeling-view solo state, target object IDs, mask color, temporary lock summary, and Cubism `5.3.00+` display-control flags (`applyOpacity`, `applyColor`). |
| `turboism.modeling.solo.write` | Updates the active Cubism modeling-view solo state, target object IDs, mask color, and Cubism `5.3.00+` display-control flags on the Swing EDT without modifying model files or Undo history. |
| `turboism.plugins.list` | Lists installed plugins with runtime state, active generation, `hotReloadSafe` flag, and sanitized diagnostics (no host paths). |
| `turboism.plugins.details` | Reads full metadata, permissions, capabilities, dependencies, and sanitized diagnostics for a specific `pluginId`. |
| `turboism.plugins.dev_contract` | Returns the machine-readable host plugin development contract (SDK API/build info, Cubism version, permission IDs, service types, hot-reload preconditions). |
| `turboism.plugins.inspect_package` | Performs zero-execution offline JAR/ZIP package preflight via a `READ` `grantId` from `turboism.files.request_grant` (manifest, hooks/capabilities, `hotReloadSafe`, no extraction to disk). |
| `turboism.plugins.hot_reload` | Performs controlled hot-reload of a user-granted `.jar`/`.zip` package (`EXTERNAL_SIDE_EFFECT`, Bearer-gated, blocked in read-only mode; rejects core/self/unsafe plugins). |
| `turboism.plugins.set_enabled` | Toggles a non-core, non-self plugin's enabled state at runtime (`EXTERNAL_SIDE_EFFECT`, Bearer-gated, blocked in read-only mode). |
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
| `turboism.animation.selection.retime` | Atomically retimes an explicit multi-track selection of keyframes, scene markers, and track user-data events around `EARLIEST` or `LATEST` with `dryRun` preview. |
| `turboism.animation.keyframe.paste` | Atomically pastes keyframes with incoming Bezier segments or easing presets at an offset, auto-creating or activating missing parameter attributes, with `dryRun` preview. |
| `turboism.animation.loop.phase_offset` | Atomically shifts cyclic loop animation curves inside `[loopStartFrame, loopEndFrame]` with analytical de Casteljau Bezier subdivision and optional per-attribute cascade offsets in a single Undo step, with `dryRun` preview. |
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
| `turboism.motion_sync.analyze_headless` | Queries the native CRI MotionSync engine and runs stateless headless audio analysis off-EDT from a WAV grant or mono PCM samples without opening OWViewer. |
| `turboism.auto_yure.read` | Reads native Cubism Auto Sway (`AutoYure`) bindings and deformation configurations (Cubism `5.1.00+`). |
| `turboism.auto_yure.apply` | Applies or removes native Cubism Auto Sway (`AutoYure`) bindings with `expectedState` CAS validation and standalone native Undo (Cubism `5.1.00+`). |
| `turboism.deformer.auto_create` | Creates Warp or Rotation deformers sized around selected or specified child objects in one native Undo step. |
| `turboism.deformer.smart_expand` | Expands a Warp Deformer's bounds to enclose its child ArtMeshes and deformers with native Undo. |
| `turboism.deformer.reshape` | Reshapes a Warp Deformer's Bezier/conversion division grid while preserving child deformation with native Undo. |
| `turboism.deformer.original_shape` | Resets or restores a deformer's original un-deformed shape with native Undo. |
| `turboism.deformer.add_rotation_parameter` | Creates and binds a rotation parameter to a Rotation Deformer with native Undo. |
| `turboism.rig.rotation_chain.solve_preview` | Evaluates a 2D Rotation Deformer chain IK (1-bone/2-bone) or parent-first FK pose in zero-Undo dry-run mode and returns solved angles, canvas positions, and residuals. |
| `turboism.rig.rotation_chain.apply_pose` | Solves and applies a 2D Rotation Deformer chain IK/FK pose atomically in a single native Undo group (or joins an ambient transaction/draft) with optional CAS snapshot verification. |
| `turboism.deformer.validate_containment` | Checks whether child ArtMeshes and deformers lie within their parent Warp Deformer bounds. |
| `turboism.deformer.delete_and_reflect` | Deletes a deformer while reflecting its current deformation onto its child objects in one native Undo step. |
| `turboism.draft.reset_from_baseline` | Clears or atomically replaces all staged steps of an open session-owned draft back to its pinned `baseState` without mutating Cubism state or Undo history. |
| `turboism.authoring.aliases.read` | Reads stored ArtMesh/deformer alias entries from an authoring snapshot. |
| `turboism.authoring.art_paths.read` | Reads stored ArtPath geometry and keyforms from an authoring snapshot. |
| `turboism.authoring.glues.read` | Reads stored Glue entries and vertex bindings from an authoring snapshot. |
| `turboism.authoring.parts.read` | Reads stored Part hierarchy and properties from an authoring snapshot. |
| `turboism.authoring.spatial_summary.read` | Returns bounded active model spatial bounds and object counts with optional `partIds` and `nameContains` filtering. |
| `turboism.authoring.blend_shapes.read` | Reads Blend Shape parameter definitions, weights, and stored forms from an authoring snapshot. |
| `turboism.authoring.blend_shapes.apply` | Applies typed Blend Shape parameter weight and form updates with native Undo. |
| `turboism.authoring.head3d.load` | Loads a user-authorized `.glb` or `.obj` 3D head reference mesh from a one-use READ grant into the current MCP session. |
| `turboism.authoring.intent.compile` | Compiles a declarative `axis` or `physics` authoring intent into schema-validated transaction `steps` with optional `expectedState` verification without mutating the model or Undo history. |
| `turboism.authoring.intent.apply` | Compiles and atomically applies a declarative `axis` or `physics` authoring intent in one named Undo transaction with `expectedState` CAS checks and `geometrySafety` (`enforce` or `warn_only`) gating. |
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
| `turboism.authoring.meshes.edit_snapshot` | Reads point and edge topology or paginated `vertices`/`triangles`/`outline` sections with an optimistic concurrency `state` token for an explicit `artMeshId`, or reads the active `MeshEditService` session when `artMeshId` is omitted. |
| `turboism.authoring.meshes.edit_points_edges` | Applies `add_points`, `move_points`, `delete_points`, `add_edges`, or `delete_edges` to an ArtMesh or active mesh-edit session with native Undo. |
| `turboism.authoring.meshes.topology_edit` | Applies rig-preserving local mesh topology edits (`knife`, `subdivide`, `merge`, `connect`, `delete_with_fill`, `local_retriangulate`) with optimistic `expectedState`, `dryRun` preview, multi-shape convexity checks across rest/ordinary/morph keyforms, Glue binding migration, and single-Undo transactional commit. |
| `turboism.authoring.skinning.inspect` | Lists ArtMesh identities, parent-first connected rotation-chain candidates, and existing Glue identities for Skinning workflows. |
| `turboism.authoring.skinning.apply` | Applies native Skinning to a single ArtMesh along a connected Rotation Deformer chain with native Undo. |
| `turboism.authoring.skinning.apply_from_deform_path` | Generates a Rotation Deformer chain and applies native Skinning from an ArtMesh Deform Path with native Undo. |
| `turboism.authoring.skinning.apply_multi` | Applies native Skinning across multiple ArtMeshes sharing a connected Rotation Deformer chain in one native Undo step. |
| `turboism.authoring.skinning.transfer_weights.preview` | Computes a read-only preview of cross-mesh Glue skinning weight transfer (INTERPOLATE, NEAREST, or TOPOLOGY) without writing or modifying Undo history. |
| `turboism.authoring.skinning.transfer_weights.apply` | Transfers Glue skinning weights from a source ArtMesh to a target ArtMesh in one native Undo group after verifying `expectedState`. |
| `turboism.authoring.skinning.cleanup_weights` | Prunes low-weight and excess Glue influences on an ArtMesh and deterministically re-normalizes remaining weights, with optional `dryRun`. |
| `turboism.render.art_mesh` | Renders an isolated read-only visual inspection PNG of an ArtMesh (with optional wireframe and UV/bounds overlays). |
| `turboism.render.texture_atlas` | Renders a read-only visual inspection PNG of a Texture Atlas page with mesh UV outlines and labels. |
| `turboism.render.deformer` | Renders a read-only visual inspection PNG of a deformer subtree and its grid/pivot overlay at the current pose. |
| `turboism.render.inspect` | Renders a read-only diagnostic composite PNG of the active model with optional bounding boxes, pivots, and labels. |
| `turboism.render.compare` | Compares two retained session captures with exact registration validation, RGB/alpha/region diff metrics, and optional diff highlight PNG. |
| `turboism.render.release_capture` | Releases one, several, or all retained captures in the current MCP session's capture store. |
| `turboism.render.pick` | Hit-tests visible ArtMeshes and deformers at explicit canvas points or rectangular regions (with optional detached pose overrides) without mutating selection, parameters, or Undo history. |
| `turboism.validation.check` | Runs direct warp Jacobian fold checks, ArtMesh topology/overlap checks, and keyform slope continuity checks across up to 64 active model objects without prior snapshot tokens. |
| `turboism.validation.interval_scan` | Read-only, raster-free adaptive interval scanner for intermediate-pose ArtMesh flips, degeneracies, edge stretch, and tracked-vertex trajectory deviation along parameter paths or animation timelines. |
| `turboism.validation.vts_audit` | Read-only deterministic 60Hz VTube Studio (`.vtube.json`) closed-loop face-tracking auditor checking nod-to-mouth leak, single-eye sclera containment across 16 extreme poses, gaze polarity, fast blink/speech response, and pitch/brow gain (G-VTS1..G-VTS5). |
| `turboism.deform_brush.get` | Reads native Cubism Editor deformation brush capabilities and current settings snapshots for one brush kind or all supported kinds (`DEFORM`, `RESHAPE_WARP_DEFORMER`, `EXPANSION` on `5.3.00+`, `MESH_EDITOR_DEFORM` on `5.3.04+`), including `5.3.00+` shape and rotation. |
| `turboism.deform_brush.update` | Partially updates one native Cubism Editor deformation brush setting (`size`, `hardness`, `level`, `pressureAdjustsSize`, and `5.3.00+` `shape`/`rotationDegrees`), with optional `EditorCommand.TOOL_MODE_MESH_EDIT_DEFORM_BRUSH` activation when `kind` is `MESH_EDITOR_DEFORM`. |
| `turboism.temp_snapshot.get` | Reads the current state of the 4 native Cubism Editor modeling-view temporary snapshot slots (`0..3`), including saved/visible/save-pending flags; fails closed outside modeling views. |
| `turboism.temp_snapshot.control` | Saves, shows, toggles, or hides native Cubism Editor modeling-view temporary snapshots across slots `0..3` (`SAVE`, `SHOW`, `TOGGLE`, `HIDE`); fails closed outside modeling views. |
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
| `turboism://active/modeling/solo` | Live Cubism modeling-view solo state, target object IDs, mask color, temporary lock summary, and Cubism 5.3.00+ display-control flags. |
| `turboism://plugins/catalog` | Live installed-plugin catalog snapshot (path-redacted, updated via `PluginLifecycleEvent`). |
| `turboism://plugins/dev-contract` | Machine-readable host plugin development contract (SDK/host versions, permission IDs, service types, hot-reload preconditions). |
| `turboism://guides/modeling-reference` | Bundled Live2D Cubism rigging hierarchy, naming standard, facial/head/body workflow, physics rules, and MCP execution guide (`text/markdown`). |
| `turboism://guides/advanced-rigging-reference` | Bundled advanced Live2D rigging guide for deformer planning, Reversed Masks, head refinement, chest and garment physics, Glue helpers, facial micro-motion, and verification (`text/markdown`). |
| `turboism://guides/face-head-refinement-reference` | Bundled face and head refinement guide for artwork layers, chin-line Reversed Masks, pose-driven shadow handoff, nose-bridge alignment, corner correction, closed-eye QA, dense mouth grids, and eye symmetry (`text/markdown`). |
| `turboism://guides/live2d-concepts` | Bundled Live2D Cubism concepts reference for files, model objects, deformers, parameters, Blend Shapes, interpolation, physics, animation, and SDK contracts (`text/markdown`). |
| `turboism://guides/cubism5-advanced-features` | Bundled Cubism 5 advanced-feature guide for Glue, Skinning, Apply 3D Rotation Expression, AI generators, 5.2 shape tools, 5.3 brushes, Offscreen Drawing, Blend Modes, and VTuber SDK 5.0 limits (`text/markdown`). |
| `turboism://guides/live2d-animation-reference` | Bundled Live2D animation guide for output routes, scene setup, keyframing, Onion Skin, Graph Editor curves, follow-through, seamless loops, physics and lip-sync baking, and export (`text/markdown`). |
| `turboism://guides/plugin-development` | Bundled Turboism plugin development guide for Java plugins, Python plugins and Python scripts with the Python SDK, manifests, lifecycle, packaging, installation, enablement, Plugin Directory submission and official documentation links (`text/markdown`). |

Resources are point-in-time snapshots. The server advertises `resources.subscribe: true` and `resources.listChanged: true`, pushing `notifications/resources/updated` and `notifications/resources/list_changed` over `GET /mcp` SSE (see [Server-Sent Events (SSE), Resource Subscriptions, and Job Await](#server-sent-events-sse-resource-subscriptions-and-job-await)).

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
| `mcp.tools` | Publishes 248 typed tool workflows. |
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
| `turboism.plugin.lifecycle.observe` | `application` | Subscribes to `PluginLifecycleEvent` to push `notifications/resources/updated` for `turboism://plugins/catalog` without polling. |
| `turboism.plugin.catalog.read` | `application` | Reads the installed plugin catalog, plugin descriptor details, and machine-readable host plugin development contract without exposing host paths. |
| `turboism.plugin.package.inspect` | `application` | Performs zero-execution offline JAR/ZIP plugin package preflight inspection via user-authorized file grants. |
| `turboism.plugin.dev.reload` | `application` | Performs controlled hot-reload and enablement of non-core, non-self development plugins via user-authorized file grants. |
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
- `GET /mcp` SSE streams, `resources/subscribe` / `resources/unsubscribe`, `notifications/resources/updated`, `notifications/resources/list_changed`, `Last-Event-ID` replay (`EVENT_GAP`), and async `notifications/turboism/job_completed` / `awaitTimeoutMs` are supported; progress notifications, `tools`/`prompts` list-changed notifications, and MCP Tasks are not implemented.
- Workspace switching and default-layout mutation are intentionally unavailable via MCP because the MCP plugin does not declare `turboism.ui.workspace.modify`.
- Handle-based `EditorFileCommandRequest` workflows (open `.cmo3`/`.can3`, import PSD, save-as, CSV transfer, template import/export, physics export, embedded MOC3 export via bundle-scoped write grants, animation scene import, motion export, and model replacement) are exposed through dedicated `turboism.documents.*` tools using one-use `UserFileHandle` grants from `turboism.files.request_grant` without accepting raw filesystem paths; `turboism.documents.import_scene_from_animation` is wrapped in a single animation-document Undo group, whereas external file side effects are not Undoable and native `EXECUTED` is not disk persistence or reopen proof.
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

### 0.68.64

- Update the bundled plugin development guide, MCP help catalog, and SDK coverage ledger for the `DeformPathLifecycleEvent`, `ModelExtensionLifecycleEvent`, and `BlendShapeLifecycleEvent` families and their intercept permissions (`98` canonical `PermissionIds`).

### 0.68.63

- Update the bundled plugin development guide, MCP help catalog, and SDK coverage ledger for the `PhysicsSimulatorLifecycleEvent` family and its intercept permission (`95` canonical `PermissionIds`).

### 0.68.62

- Expand MCP Connection client presets to 11 formats (adding WorkBuddy / CodeBuddy, Cursor, VS Code / Copilot, OpenCode, Gemini CLI, and TRAE / Qoder / Cline / Kiro) and upgrade client selection from tabs to a scalable combo box with per-client configuration hints.

### 0.68.61

- Update the bundled plugin development guide, MCP help catalog, and SDK coverage ledger for the `ModelingCommandLifecycleEvent` family and its intercept permission (`93` canonical `PermissionIds`).

### 0.68.60

- Update the bundled plugin development guide, MCP help catalog, and SDK coverage ledger for the `ImportLifecycleEvent` family and its observe/intercept permissions (`92` canonical `PermissionIds`).

### 0.68.59

- Update the bundled plugin development guide, MCP help catalog, and SDK coverage ledger for the `ModelingTempSnapshotLifecycleEvent` and `ModelingSoloLifecycleEvent` families and their intercept permissions (`96` canonical `PermissionIds`).

### 0.68.58

- Add `extend_texture_edge_color` action to `turboism.ow.model_settings` (Cubism 5.0.03–5.3.05, default 8 px) with atomic PNG write-back and synchronous GPU texture reload, and fix relative texture path storage plus GPU texture reload on `update_texture_settings`.

### 0.68.57

- Update the bundled plugin development guide, MCP help catalog, and SDK coverage ledger for the `DeformBrushLifecycleEvent`, `ModelingGuideLifecycleEvent`, and `ArtMeshMirrorLifecycleEvent` families and their intercept permissions (`88` canonical `PermissionIds`).
- Extend `generate_mesh_in_modeling_mode` and `generate_mesh_in_mesh_editor_mode` parameterized editor commands with optional `preset` (`light`, `standard`, `heavy`, `deformation`) and all five remaining native `MeshGenerateSetting` fields (`innerMargin`, `minMargin`, `densityScale`, `minBoundsPt`, `thresholdAlpha`), relaxing `innerDensity` minimum to `0`.

### 0.68.55

- Complete native `NIZIMA` dual-resolution three-bundle MOC export (`export.zip`, `preview.zip`, `original.zip`) in `turboism.export.moc.plan` / `execute` with `settings.nizimaModelName` and `settings.nizimaPreviewTextureScale`, saved `.cmo3` availability checks, unified dual-resolution pixel budgets, and `MOC_NIZIMA_PACKAGE` manifest output while preserving `SDK` mode unchanged.

### 0.68.54

- Add optional `ignorePhysicsFps` support to `turboism.documents.export_physics_settings` and add `turboism.documents.export_model_as_png` and `turboism.documents.export_model_as_psd` tools with optional `backgroundColor` (`#RRGGBB`/`#RRGGBBAA` hex or normalized RGBA object).

### 0.68.53

- Extend the typed `texture_atlas` Editor command contract (`turboism.editor_commands.execute`) with optional `autoInsertType` (`VISIBLE`, `ALL`, `NONE`) and optional `autoLayout` (`enabled`, `margin`, `allowRotation`, `useModelImageBounds`, `scale`) parameters for native synchronous first-atlas auto-layout.

### 0.68.52

- Add **Mistral Vibe** TOML configuration output using the token-free stdio bridge with the active tool shape and scope options.
- Expose the optional `fitCurve` (default `true`) and baking options on the parameterized `lipsync` command contract to support native Bezier curve fitting and raw-frame baking modes.

### 0.68.51

- Add modeling-view temporary snapshot inspection (`turboism.temp_snapshot.get`) and slot control (`turboism.temp_snapshot.control`) tools supporting all 4 native temporary snapshot slots (`save`, `show`, `toggle`, `hide`) across all 21 reviewed Cubism Editor versions (`5.0.00`–`5.3.05`).

### 0.68.50

- Document `options` (`makingCurve`, `adjustTrackLength`, `audioLevelLimit`, `audioLevelEffectRatio`) and `target` (`animationName`, `sceneGuid`, `trackGuid`) schemas on `turboism.motion_sync.apply` (`operation="bake"`) to match native curve fitting, linear simplification, and track/scene/work-area boundary synchronization semantics.

### 0.68.49

- Add modeling-view solo mode tools (`turboism.modeling.solo.read`, `turboism.modeling.solo.write`) and read-only resource `turboism://active/modeling/solo`, including Cubism 5.3.00+ solo opacity/color display controls.
- Add atomic read-only batch tool (`turboism.transaction.read_batch`) running up to 32 eligible read-only tools in one UI-thread snapshot with backward `$ref` resolution, and extend `turboism.render.pick` to support rectangular region hit-testing and optional detached pose overrides.

### 0.68.48

- Add stateless headless native MotionSync audio analysis tool (`turboism.motion_sync.analyze_headless`) supporting CRI engine inspection and off-EDT analysis from WAV file grants or mono PCM samples without opening OWViewer.

### 0.68.47

- Add declarative authoring intent compilation (`turboism.authoring.intent.compile`) and single-transaction atomic execution (`turboism.authoring.intent.apply`) for `axis` and `physics` authoring workflows with `expectedState` CAS checks and `geometrySafety` gating.

### 0.68.46

- Update the bundled plugin development guide and MCP help catalog for the `turboism.ui.workspace.modify` permission (`83` canonical `PermissionIds`).

### 0.68.45

- Add read-only, revision-anchored deletion impact preview (`preview_delete`, `preview_remove`) and bidirectional object reference graph (`relations`) operations to `turboism.model_objects.read` and `turboism.drawables.read`.

### 0.68.44

- Extend `fade_setting` (`-1` inherit duration and optional `scope`) and `reflect_fade` (optional `sourceModelTrackName` and `targetSceneNames`) MCP parameterized command contracts for Cubism 5.3.00+.
- Support optional `sceneScope` (`ACTIVE_SCENE`, `EXPORT_FLAGGED_SCENES`, `EXPLICIT_SCENES`) in MCP motion, video, animated GIF, and PNG sequence export options via `EditorSceneExportScope`.

### 0.68.43

- Name the Plugin Market delivery in the install-and-enable section alongside the bundled installer.

### 0.68.42

- Add automatic consecutive loopback port fallback (`autoPortFallback`, default `true`) and per-instance discovery registry under `instances/<instanceId>.json` with ownership-verified cleanup so multiple Cubism Editor instances can run MCP concurrently.
- Extend `TurboismMcpBridge` with `--list-instances`, `--instance`, `--project`, and `--endpoint` targeting (plus `TURBOISM_MCP_*` environment variables), dual-directory `WatchService` discovery, and automatic ACP instance pinning.

### 0.68.41

- Add modal-free `.cmp3` Cubism part package inspection, export, and import tools (`turboism.documents.inspect_part_package`, `turboism.documents.export_part_package`, `turboism.documents.import_part_package`) backed by `PartPackageService` and `UserFileAccessService` grants.
- Subscribe to `ExternalAppLinkLifecycleEvent.After` alongside `ExternalAppLinkStateChangedEvent` to push MCP resource updates on external-application link lifecycle changes.

### 0.68.40

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.39

- Extend `turboism.parameter_controller.read` and `turboism.parameter_controller.apply` with all four assessor modes (`SINGLE_POINT_POSITION`, `DIRECTION`, `AIM`, `AREA_POSITION`), contact clamping flags (`enablePreStartContact`, `enablePostEndContact`), cross-track `targetTrackGuid`, marker `pointColor`, and Cubism 5.3+ `selectLock`.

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

ArtMesh `mesh_form` rows also expose `opacity`: a finite native stored value, or `null` when that selector is not admitted or a legacy SDK implementation has no observation. Unknown never means `1`. Stored Morph values are returned without clamping or treating them as absolute ordinary opacity. These observations are included in immutable snapshot equality/CAS, and position/draw-order writers and landmark plans preserve them. This read does not mutate opacity or parameter pose; ordinary keyform management uses `turboism.authoring.keyforms.manage`; Warp/Rotation opacity and stored colors still require separate contracts.

The `ordinary_write_support` row now includes a closed `operationSelectors` map: ART_MESH_POSITIONS, ART_MESH_DRAW_ORDERS, ART_MESH_VALUES (positions/order), ART_MESH_VALUES_WITH_OPACITY, WARP_CONTROL_POINTS, or ROTATION_FORMS for the observed object kind. The opacity entry independently checks its native selector extension, so geometry PRESENT can coexist with opacity ABSENT. Missing entries mean UNKNOWN; legacy providers return an empty map. These are snapshot-time selector observations, separate from reviewedHost, historySelectors, transactionCoordinator, writePermission and per-form eligibility. PRESENT does not grant a write or bypass default/shared/Morph/edit-state/CAS/budget/transaction checks. Rediscover after state changes; the writer still validates live. Dynamic session views retain these observations and the actual Warp/Rotation subtype through generic deformers.find/all, with the same generation guards.

Rows preserve native source/form/parameter GUIDs, complete axes and cells, shared references, default axis values, and parent identities. Never infer a default form from the first key or treat a display parameter ID as a GUID. Coordinates remain native SDK values; parent transforms and canvas/pixel conversion are not synthesized. Snapshot tokens belong to the requesting MCP session and expire after five minutes. Limits: 16 snapshots, 4MiB serialized rows per snapshot, 16MiB total serialized rows, 100,000 projected rows, 512 rows/240KiB per page. History/document changes require a new snapshot.

Stored ArtMesh/Warp/Rotation pages include `ordinary_write_eligibility` rows before geometry rows, plus `ordinary_write_support` observations (`hostVersion`, `reviewedHost`, `writerSelectors`, `historySelectors`, `transactionCoordinator`, and `writePermission`). These observations belong to the immutable issued snapshot and are not renewed on later pages.

### Pose scans with mandatory restoration

Pass optional `expectedState`, `operationId`, `width`/`height`, `poses`, `timeBudgetMs`, and `restorePolicy:"always"` to `render.pose_grid`. Each pose has a unique label and `values` as `{parameterId: value}` or `[{parameterId,value}]`. Partial poses are relative to the original baseline, never the previous pose. This is a read-only tool (`software.pose_evaluator`) that captures one immutable UI-thread snapshot and evaluates/rasterizes poses off-thread without mutating live parameters, opening authoring transactions, or creating Undo entries (`receipt` and `transactionOutcome` are `null`).

Limits: 9 poses, 6 target parameters, 1,048,576 total pixels, 3 MiB total PNG, 240 KiB result metadata and 128 KiB planning/baseline metadata. At most 60 value writes/restores fit the SDK's 64-item transaction bound. Render state/capture parameter metadata is also bounded to 128 KiB. Duplicate parameter display IDs fail closed because the current SDK list aliases those handles; ordinal is not native GUID identity.

Each frame includes its actual pose state, parameter values, capture ID, PNG hash and imageContentIndex into this response's typed image blocks. Nine poses return nine images. The attachment count increases from eight to nine for XY grids; the 3 MiB PNG, 1 MiB HTTP request, 8 MiB Pi bridge and 256 KiB transaction step-result budgets do not increase.

`render.capture` and `render.pose_grid` accept optional `crop:{x,y,width,height}` in native raster pixels (top-left origin, x right, y down). Input width/height remain the full native raster dimensions, at most 1024 each; cropping does not change rendering or increase resolution. Crop must be a positive rectangle entirely inside that raster; invalid crops are rejected before rendering. PNG/frame width/height describe the cropped output. `renderWidth`/`renderHeight` describe the source raster and `crop` records its rectangle; source pixel = output pixel + crop origin. Without crop, this metadata explicitly describes the full raster. `modelToPixelTransform` remains null; no inferred conversion to stored geometry is provided.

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

## Complete rectangle atlas jobs

Use `turboism.atlas.read` with discovered documentId/modelId and explicit maxTotalPixels (1..67108864). The server retains the opaque native target for five minutes, up to 16 snapshots per server, bound to the MCP session and full document/model/history/native planning state. No target or filesystem path is returned or accepted. Temporary native packing invocations and polygon layouts are unavailable in this route.

`turboism.atlas.plan` accepts snapshotId, operationId and policy `SHELF_HEIGHT_DESCENDING`. Its applyRequest can be inspected and sent to `turboism.atlas.apply`; planning performs no writes or operation reservation and claims no optimal packing. Apply also accepts an explicit complete layout (including optional `rotationDegrees` and `scale`, empty planning canvases, explicit unique page names/sizes, exact margins/padding and page/pixel budgets) and runs synchronously inside `turboism.transaction.execute` (`transactionEligible: true`). `turboism.atlas.window` also supports interactive `add_page`, `delete_page`, and `resize_page`. Limits: 512 images, 32 pages, dimension 8192, 8192 total outline vertices, 240KiB projection/request.

Standalone `turboism.atlas.apply` is asynchronous with standalone native Undo; poll `turboism.atlas.result`. Inside `turboism.transaction.execute`, `turboism.atlas.apply` runs synchronously (`transactionEligible: true`). One global active job and 256 retained operation identities prevent blind replay. `turboism.atlas.cancel` prevents native admission only; cancellation/disconnect/stop cannot claim admitted host work was cancelled. Exact Runtime admission remains authoritative. Provider failure/rejection or response loss is OUTCOME_UNKNOWN; a successful apply with failed readback is APPLIED_WITH_READBACK_WARNING. Normalized layout hashes/readback verify metadata only: ArtMesh texture bindings, pixel sampling, real Undo/Redo and save/reopen still require host acceptance.

## Authorized MOC packages

`turboism.export.moc.plan` accepts documentId/modelId, operationId, a same-session WRITE grantId with exactly ["zip"] filter, explicit writePolicy=REPLACE_AUTHORIZED_FILE, all native export settings (originX/originY/pixelsPerUnit, the five inclusion/edge booleans, and optional `settings.targetFormat`, `settings.textureScale`, `settings.exportType` (`SDK` default or `NIZIMA`), `settings.nizimaModelName` (default `model`), and `settings.nizimaPreviewTextureScale`), and budgets (maxMocBytes 64..67108864, maxArchiveBytes 1..134217728, maxTotalPixels 1..33554432). It normalizes native float settings, checks populated atlas metadata/Core inspection availability, validates saved `.cmo3` availability and unified dual-resolution pixel budgets when `settings.exportType` is `NIZIMA`, and returns an exact executeRequest. Planning neither invokes export/Core byte inspection nor consumes the grant; writeAdmission remains NOT_CHECKED. Plans last 5 minutes, maximum 16 retained. Source identity covers history and atlas metadata/order, not a full immutable geometry snapshot.

Send the issued executeRequest unchanged to `turboism.export.moc.execute`; poll result, and use cancel only to prevent file-write admission. The asynchronous job rechecks source/history, calls official MOC export across Cubism 5.0.00–5.3.05, requires exact settings and native texture order/dimensions, and requires admitted Core inspection. It encodes top-left ARGB to PNG, preserving MOC texture indices. Default `SDK` single-bundle mode remains unchanged (`export-manifest.json` format `MOC_STATIC_PACKAGE`) and emits `model.moc3`, `textures/texture_NN.png`, normalized `model.model3.json` (plus optional `model.cdi3.json`, `model.physics3.json`, `model.userdata3.json`, `model.pose3.json`, `expressions/<name>.exp3.json`, and `HitAreas`), `export-fidelity-report.json`, and `export-manifest.json`. When `settings.exportType` is `NIZIMA`, it emits a deterministic three-bundle archive (`export-manifest.json` format `MOC_NIZIMA_PACKAGE`) using `settings.nizimaModelName` (default `model`) containing `export.zip` (main `textureScale`), `preview.zip` (`settings.nizimaPreviewTextureScale`), `original.zip` (saved `.cmo3`), `export-fidelity-report.json`, and `export-manifest.json`. No arbitrary archive paths or inline bytes. Unrequested assets are explicitly omitted; `fullCharacterDelivery`/`playerLoadVerified=false`.

Before writing, recheck TTL/history/atlas metadata and consume the one-use ZIP WRITE grant. REPLACE_AUTHORIZED_FILE explicitly permits atomic replacement of that user-selected target. New SDK writeBytesAtomicBounded supports explicit budgets up to128MiB in Runtime; the original writer retains its8MiB limit. The compatibility default delegates at most8MiB and fails closed above it. SDK native MOC/texture allocations occur before tighter MCP post-return budgets; encoding also requires temporary pixel/PNG/ZIP copies. One global job,128retained identities; exact replay never exports/writes again. Pending writes retain their lease/global slot until real completion, including cancel/disconnect/stop. WRITTEN means SDK atomic replacement reported success; false means NOT_WRITTEN, exceptional/lost completion OUTCOME_UNKNOWN. There is no Undo/automatic retry, file reread or player acceptance guarantee. Results contain only hashes/metadata, no ZIP/base64/paths/handles.

### Parameter structure reads

`parameters.structure.read` requires documentId/modelId and reads whole bounded folders, actual mixed folder/parameter child order, definitions and nullable Combined flags/reciprocal partners. Limits: 128 folders, 512 parameters, 192KiB structural data; no current values, bindings, geometry, pose or selection changes. Duplicate display IDs and inconsistent trees/pairs fail closed. Each parameter row includes its opaque native `guid`; identity scope is parameter GUIDs plus unique display IDs, full structural fields and six history bindings. Duplicate native parameter GUIDs and unavailable GUID readers fail closed; no ID/index fallback. Unknown Combined metadata remains null.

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

### Authorized CMO3 and PSD OPEN

`documents.open({operationId,grantId,documentSnapshotId})` consumes a same-session READ grant restricted to `["cmo3"]` or `["psd"]` and a current `documents.read` snapshot. Full document inventory and authoring state are checked before consumption and native dispatch, with TTL and capacity limits. Runtime requires model read/write and file read permissions; the host must support the file command. No paths, handles, arbitrary formats, close operations or overwrite are accepted.

`EXECUTED` / `NATIVE_OPEN_DISPATCHED_REDISCOVER_DOCUMENTS` means only native dispatch returned, including focus of an existing tab. Rediscover with `documents.read`; it proves neither first-open readiness nor file identity, persistence or reopened content. Query `documents.file_result` after uncertainty. OPEN and SAVE_AS share session-bound operation identities; replay does not redispatch. No Undo or native cancellation is promised.

`documents.read.state.hostObserved=false` can mean no observed project/document while the Editor command service remains available. It does not itself reject authorized OPEN. The current snapshot, command service, exact Runtime version/permissions and grant checks still apply.

### Server-Sent Events (SSE), Resource Subscriptions, and Job Await

- **SSE stream (`GET /mcp`)**: After completing `initialize` and `notifications/initialized`, clients may open a `GET /mcp` stream with `Accept: text/event-stream`, `MCP-Session-Id`, and `MCP-Protocol-Version` (plus `Authorization: Bearer <token>` when `requireAuthForRead` is enabled). Streams run on a dedicated bounded executor separate from the 4-thread POST request pool so open streams never starve tool calls or resource reads.
- **Resource subscriptions**: `initialize` advertises `resources.subscribe: true` and `resources.listChanged: true`. Call `resources/subscribe` and `resources/unsubscribe` with any supported resource URI (unknown URIs return JSON-RPC error `-32002`). The server subscribes directly to the Turboism SDK `EventBus` (`ProjectDocumentLifecycleEvent.After`, `HistoryLifecycleEvent.After`, `ModelUpdateEvent.After`, `SelectionChangedEvent`, `TextureAtlasLifecycleEvent`, and `PluginLifecycleEvent`) and pushes `notifications/resources/updated` (and `notifications/resources/list_changed` on document lifecycle transitions) without polling.
- **Replay cursor and `EVENT_GAP`**: Each session retains a bounded ring buffer of emitted events with monotonic sequence IDs. Reconnecting with `Last-Event-ID: <seq>` replays missed events in order; if `<seq>` fell behind the retained floor cursor, the server responds with HTTP `409 Conflict` and `code: "EVENT_GAP"` so the client can resynchronize from a fresh resource snapshot.
- **Async job completion and `awaitTimeoutMs`**: All async job domains (`turboism.files.grant_status`, `turboism.textures.psd.status`, `turboism.atlas.result`, `turboism.export.moc.result`, `turboism.export.animation.result`, `turboism.export.media.result`, and `turboism.export.collected.result`) push `notifications/turboism/job_completed` on terminal transition and accept an optional bounded `awaitTimeoutMs` (`0..60000`) parameter that wakes immediately via `CompletableFuture` or request cancellation without blocking the Cubism UI thread or `McpHostWorkLane`.
- **Stdio bridge**: `TurboismMcpBridge` automatically opens a companion `GET /mcp` SSE reader after `notifications/initialized` succeeds and forwards pushed JSON-RPC notifications to stdout alongside POST responses (disable with `-Dturboism.mcp.bridge.sse=false`). Session teardown (`DELETE /mcp` or idle expiry) cleans up subscriptions, ring buffers, and open SSE streams.
