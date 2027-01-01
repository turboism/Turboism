[English](../en/CHANGELOG.md) / [简体中文](../zh/CHANGELOG.md) / [日本語](../ja/CHANGELOG.md) / [한국어](../ko/CHANGELOG.md)

# Changelog

All notable changes to Turboism are documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow Semantic Versioning.

## [Unreleased]

## [0.70.20] - 2027-01-01

### Added

- Added new official bundled plugins — **Modeling Guide** and **Parameter Lock** — and published **Turbo Mesh** to the Plugin Market; added source-repository `development-only` plugins **Virtual Bone Deformer** (Spine 2D FK/IK, 4-DOF physics, LBS/DQS baking, batch canvas-space warp keyform writes, and isolated export) and **Rotation Chain IK/FK**.
- Added the host canvas overlay render and pointer/cancel dispatch bridge, native CAFF document archive extension API and lifecycle hooks, `ModelSelectionService` (all object kinds, multi-select, and `clearSelection`), per-ArtMesh texel density metrics with a standalone **Texture Atlas Stats** window, and bound image replacement with PSD reload UV alpha coverage diagnostics.
- Expanded SDK, timeline, and MCP tooling with 2D point keyframe spatial corners, pure selection retime and Bezier-segment offset paste, seamless loop closure and `exactLoop` export, `AnimationParameterGroup` projection and `attrFrameStep`, cross-version MOC3 capability matrix and fidelity loss reports, cross-ArtMesh skinning and Glue weight transfer, rig-preserving local mesh topology editing, 60 Hz physics/VTS face-tracking audit, raster-free interval scanning (`turboism.validation.interval_scan`), event-driven draft sessions, SSE streams, and an offline static MCP help catalog.
- Split permanent Parameter Controller timeline baking from non-destructive `PreviewSceneCache` preview caching: `bake()` and `bakeParameterControllers()` perform explicit permanent bakes with optional `headControllerGuids` calculation-group filtering, while `refreshPreviewCache()`, `hasPreviewCacheForFrame()`, `countPreviewCachedFrames()`, and `clearPreviewCache()` inspect and manage preview state without modifying permanent keyframes, with matching MCP tools `bake`, `refresh_preview_cache`, `clear_preview_cache`, and `preview_cache_frame`/`preview_cache_range` read queries.
- Added source-repository `development-only` plugins **Model Template Workbench** (event-driven template browsing and management, dry-run ArtMesh mapping inspection, and merge configuration), **Viewport Solo Bar** (live solo target counts with Dim/Hide canvas presets), and **Skinning Weight Tools** (cross-ArtMesh Glue skinning weight transfer, dry-run unmatched-vertex canvas preview, and weight cleanup presets), along with AutoFace per-part deformer divisions with 7-region motion sliders, LipSync and EyeBlink effect baking to editable parameter curves, native whole-track shift APIs aligned with `AnimationTrack.setStartFrame`, an 11-column parameter CSV export with preflight import plus `replaceExisting` import and `emptyGuid` template export (Cubism 5.0.00–5.3.05), and headless selective and mirrored shape paste descriptors (Cubism 5.2+).
- Added a symmetric 4-phase `ImportLifecycleEvent` (`BeforeVeto`, `Before`, `On`, `After`) with a pure event-driven coordinator for all document-mutating import commands (CSV model and parameter imports, model part packages, scene-from-animation, motion import, and `PartPackageService.importParts`), bringing imports to parity with `ExportLifecycleEvent` and adding `turboism.cubism.import.observe`/`intercept` permissions for plugins.
- Added launcher **Safe Mode** with crash recovery and bulk plugin disable, non-destructive **Restricted Mode**, `turboism://` URI deep-link intake, portable profile export/import, Plugin Market rollback/bulk updates/changelog previews, WebDAV remote snapshot browser, **ACP** session search/rename/pin/Markdown export, **Settings** default contracts and cross-tab search, **Keybindings** keystroke search and JSON profiles, and **Command Palette** `@` entity hints and shortcut sync.
- Bake lip sync from multiple audio tracks and fit Bézier curves. Inspect physics responses with the new step response graph.
- Export NIZIMA bundles at two resolutions. Choose a background color for PNG and PSD exports.
- Use Mistral Vibe in ACP. Configure MCP tool access and rotate access tokens.

### Changed

- **Breaking (Python SDK)**: Unified zero-argument instance accessors on 50 Python SDK interface families (113 interface properties, 32 non-record proxy classes such as `BeforeVeto`/`Before`, and 3 record non-component overrides) to read-only `@property` attributes so interfaces, non-record proxies, and `@dataclass(frozen=True)` `SdkRecord` variants share identical polymorphic attribute access without `# pyright: ignore[reportIncompatibleMethodOverride]` suppressions (for example, `event.kind()` -> `event.kind`). See the [Python SDK Interface Property Migration Guide](../python-sdk-property-migration.md) for the complete symbol list and migration examples.
- Migrated runtime reflection hot paths to declarative prebound call-site tables, added load-session generation isolation with a unified model-open memory budget, and accelerated physics transient hot paths, render-pass topology epochs, soft-ref atlas LRU caching, analytical `DRY_RUN` pose solving, and PSD/PNG loading.
- Aligned `EDIT_MULTIKEY`, `EDIT_MULTIKEY_FOR_ARTPATH`, mesh draw-order commands, and `EditorMotionExportOptions` with native Cubism Editor semantics, and surfaced structured plugin failure diagnostics with filtered log navigation.
- Batch rename now supports multiple object types. Automatic mesh generation now accepts presets.
- Permanent Parameter Controller bakes now execute strictly headless and synchronously on Cubism Editor 5.2.00–5.3.05 without Swing modal dialogs or timers, validate and deduplicate `headControllerGuids` input while preserving host execution order, and guard the bake entry point with a JSON-externalized `CFrame` pre-check that throws a diagnostic `IllegalStateException` instead of silently returning `false`; the 21-JAR static host-table verification now covers the new bake and preview-cache selectors across all reviewed Cubism Editor releases (5.0.00–5.3.05).
- Consolidated a batch of performance work: drag-safe physics editing with in-place graph updates, async staged and ordered parallel GIF export with safe cancel/discard and event-driven progress, faster PSD/PNG loading and MOC/NIZIMA export, mesh mirror and modeling brush hot-path caches, window-state-gated ACP selection refresh, and deferred startup weaving and host classloading.

### Deprecated

- `previewBake()` and `previewBakeParameterControllers()` (and the MCP `preview_bake` tool) are deprecated binary-compatible aliases of `bake()` / `bakeParameterControllers()`; use the explicit permanent-bake or non-destructive preview-cache APIs instead.

### Fixed

- Restored the 21-JAR static host-table verification baseline on `main`, wired document format-check bootstrap and CAFF host mappings, and enforced semantic lifecycle and veto guardrails across SDK write services.
- Fixed Python SDK gateway codecs (`OptionalLong`, `BigDecimal`/`BigInteger`, `SdkWritableStream`, overloaded keyword binding), per-owner FIFO callback dispatch, ZIP extension guards, and Python AST scanner rules.
- Fixed motion-import Undo and lossless overlay merge, History Panel Swing host ID unwrapping and localized target tokens, and unified install/delivery wording across all 44 bundled official plugins.
- Texture updates now reload GPU textures and save relative texture paths.
- Consolidated dozens of smaller fixes: Warp Deformer division resampling, physics bake stepped sampling and sparse writeback, keyform shape preservation on move with BlendShape key routing, motion fade-time merging, parts palette reparenting, NIZIMA export atomicity, texture atlas stats state, viewport solo display settings, skinning weight tool feedback, History Panel decoding and group merges, ACP quick-command edit guards, and a Python SDK EDT affinity guard.

## [0.70.19-beta.1] - 2026-12-25

### Added

- Added Cubism 5.3 authoring APIs for Part compositing modes, Model Aliases, ArtPath attributes and custom brush textures, FormAnimation editing, and Cubism 5.0–5.1 Texture Atlas support.
- Expanded SDK and MCP tooling with Wave 1–3 parameterized `EditorCommand` actions, deformer containment validation (`validateContainment`), ArtMesh topology and draw-order shifting (`shiftDrawOrders`), unified interpolation and BlendShape baking, Parameter Controllers, asynchronous Physics and MotionSync baking, Animation effects/templates, and Expression/Pose services.
- Unified History Panel vocabulary across 46 native `ACUndoable` decoders, 17 `SimpleUndo` payloads, structured warp attribution, and Tier-2 Swing `UndoManager` ingress (`TURBOISM_SWING_UNDO_HOOK`).
- Upgraded Python SDK v3 with parameter-name, enum, and stream helpers, preflight checks, EDT read-only callbacks, and hardened per-worker Windows Job Object and PEP 578 sandboxing.

### Changed

- Replaced timer-based polling with event-driven lifecycles across FlatLaf startup (`EarlyThemeAppearanceBootstrap`), `RecentPreview`, `ExternalPsdEdit`, `PasteInPlace`, Settings, and runtime watchers, paired with O(1) prefix routing.
- Accelerated viewport rendering, editing, and persistence with `ClipMaskScissorBridge`, `GlDeleteQueue` VBO fast paths, `EditableMeshRenderOptimizer`, `SkippedFrameMeshSetupElisionBridge`, `WarpDeformEditBridge`, `ANIMATION_BAKING` dirty-parameter caching, `FastPngEncoder` deflater pooling, streaming XML saves, and `TURBOISM_MEMORY_LEAK_MITIGATION`.
- Extended 21-family static host verification (`1,952` selectors verified on Cubism 5.3.04) with member-binding sidecars.
- Changed Auto Mesh parameter sliders to stay in-memory during drag and persist presets only on explicit save.

### Fixed

- Fixed bootstrap `ClassLoader` null-pointer failures in `EditorSwingHistorySliceLoader` (`TURBOISM_SWING_UNDO_HOOK`) and `DeformerLifecycleSliceLoader` when running from `turboism-agent.jar` on real Cubism hosts.
- Declared missing `turboism.event.subscribe` and `turboism.plugin.lifecycle.observe` permissions on `external-psd-edit` and `recent-preview` so all 42 bundled plugins (including `recent-project-board`) load cleanly.
- Fixed History Panel kana leakage, `invertClippingMask` contract alignment, and bundled plugin version parity across updated official plugins.

## [0.70.18] - 2026-12-22

### Added

- Full-lifecycle Python plugins now run in isolated per-plugin CPython worker processes with directory hot reload/replace, layered OS and PEP 578 audit-hook sandboxing, isolated `vendor/` pure-Python dependency directories, bridge protocol v2 (read-through transactions, `SdkFuture`, typed maps, `CubismPlugin` hooks, Java inheritance hierarchies and static constants), standalone `turboism_sdk` wheel releases, an official starter template, and Plugin Market and auto-updater support for `.zip` Python plugin packages.
- Added the **Animation Baking** acceleration package (`TURBOISM_ANIMATION_BAKING`) with post-bake viewport flush, and added the curated **Heavy Editing** performance preset with catalog conflict enforcement.
- Expanded SDK and MCP authoring capabilities with Part, Glue, and TemporaryDeform APIs, default/non-default-axis/shared-form/opacity keyform writes, hierarchy-aware Rotation and Warp Deformer morphing, Undo-wrapped Deform Path editing, timeline animation authoring and export, unified physics authoring transactions, `EditorFileCommand` actions, and versioned MOC3 bundle export.
- Added a dedicated **WebDAV Backup** status and credentials window, a plugin-owned Swing **Theme Manager** dialog (`ui-theme`), and SDK `Password` and `Action` settings controls.
- **Command Palette** now exposes Turboism shell actions, keyboard shortcut badges, pinned commands, categorized history, a clear action, and an inline error banner.

### Changed

- Redesigned **Plugin Market** with shared shell theme tokens and components, and added inline feedback, selection guards, empty/active states, and localized status improvements across **MCP Connection**, **Plugin Management**, **Logs**, **Updates**, and **Settings** (including GraalVM fallback copy).
- Enforced Bearer authentication on MCP resource reads and discovery when read authentication is enabled, and added build-time plugin artifact attestations verified during release promotion.
- Improved rendering, packing, and runtime efficiency: lock-free shader uniform bridging, faster `ConstrainedDelaunay` auto-mesh and `MaxRects-BSSF`/`Dalsoo` texture-atlas planners (with direct RGBA prepack buffers up to 64 MiB), single-pass selection observation, bounded concurrent framework update downloads with HTTP keep-alive reuse, non-EDT shell plugin dispatch, stat-validated config caches, compiled SDK proxy dispatch, and transformer multiplexing.
- Expanded native Cubism history classification, decoders, and producers without adding new bytecode hooks.
- **ACP** (`0.68.31`) aligns markdown table grids and wraps cell content cleanly.

### Fixed

- Fixed clip-mask cache identity and viewport-bounds validation, wheel-settle crisp canvas rebuilds, `WeaveDeferral` uniform-seam races, `EditableMeshTopologyOptimizer` upper edge bounds, PNG/XML write exception isolation, and texture-atlas transform preservation inside authoring transactions.
- Fixed Windows self-update cache and receipt failures caused by strict filesystem privacy ACL gates.
- Restored UTF-8 BOM on Windows PowerShell 5.1 launcher and configurator scripts (`cubism-launch-common.ps1`, `configure_turboism.ps1`) so Chinese, Japanese, and Korean Windows systems launch cleanly.
- Fixed `TURBOISM_ANIMATION_BAKING` installation on Cubism 5.1–5.3.04 hosts by verifying mandatory real host classes and skipping absent optional fixture owners, and declared `turboism.cubism.edit` on `dev.turboism.plugin.mcp` so MCP Deform Path and Skinning mutations succeed cleanly.

## [0.70.17] - 2026-12-21

### Added

- The auto-mesh SDK adds `AutoMeshCompute.computeBatch`, so one algorithm can coordinate every selected target in a single run.
- `AutoMeshAlgorithmRegistry` adds parameter and preset control methods: `parameterValues`, `presets`, `selectedPresetName`, `selectPreset`, `setParameterValue` and `setParameterValues`.
- The auto-mesh SDK adds `AlgorithmParameterDescriptor.ObjectParameter`, `ArrayParameter` and `MapParameter`, with strict canonical JSON values, composed defaults, bounded collections and typed nested XML persistence.
- The Plugin Market shows download and like counts shared with the Turboism web directory. Desktop installs and updates report downloads asynchronously, and the heart button toggles a persistent like for each installation.

### Changed

- Auto-mesh requests and results now share the ArtMesh source base position space, so non-default keyforms no longer offset the generated mesh. The runtime applies returned positions and uvs directly, rejects geometry with no vertices, no triangles, a degenerate triangle or an unreferenced vertex, and derives every stored keyform from the returned layout.
- An auto-mesh compute timeout now cancels the compute token, so a long run stops and releases the shared compute lane.
- Turbo Mesh 0.1.5 now requires Turboism API 0.70.17, adds the semantic declarative ArtMesh solver, and adapts it to the source base-position Auto Mesh contract.
- Auto Mesh now refuses a target when the runtime cannot read its source base geometry, so the generated mesh never falls back to the current keyform.
- Refused, rejected and failed Auto Mesh runs now show a non-modal localized error dialog in addition to the status notification, and reuse one visible dialog instead of stacking new ones; applied and cancelled runs stay on the status bar.
- Official Cubism BAT integration now tolerates third-party rewrites. When the injected block stays byte-identical, the body below it becomes the new original and the superseded backup is kept as `<backup>.<sha8>.previous`, so JAR-swapping tools no longer fail install or upgrade.
- The injected block gained existence guards. When this directory is deleted or moved, the official BAT skips delegation and runs the original body.
- When the official BAT carries no injected block but an unattributable `.turboism-original.bak` remains, the install no longer skips that BAT: the stray backup is archived as `.previous` and the current file becomes the baseline.
- BAT integration no longer fails the installation because of one file: each file records `BAT_INTEGRATION_ISSUE` and a `BAT_INTEGRATION_HINT` repair step, then the install continues (exit code 6 only advises). A hand-edited block is archived before it is stripped, and an installation path with an ampersand is accepted.
- Older injection forms migrate to the guarded delegation: the unguarded delegation, the `JAVA_TOOL_OPTIONS` form, and the earliest `rem TURBOISM BEGIN/END` pair. A missing retained backup is rebuilt from the managed block instead of failing the upgrade.
- Uninstall removes only the Turboism block. External body edits no longer abort removal, and files whose ownership cannot be proven stay untouched with their backup.
- Blocks written by releases without ownership records are recognized and removed when BAT integration is disabled or Turboism is removed, so a later uninstall cannot leave a launcher reference behind.
- Managed launch no longer clears inherited `JAVA_TOOL_OPTIONS`, `_JAVA_OPTIONS`, and `JDK_JAVA_OPTIONS`. Only Turboism-owned tokens are removed, so user-installed agents keep working.
- When the official BAT shape is unrecognized, Turboism runs that BAT unchanged and injects options through `JAVA_TOOL_OPTIONS` instead of blocking the editor.
- Auto Mesh presets now persist as native-style typed XML in `automesh-presets.xml`, using `SerializeFormatVersion:2`, `xs.n` member names and `<i>`, `<d>`, `<b>`, `<s>` value types derived from each parameter descriptor. Existing `automesh-presets.properties` files migrate automatically, and the preset menu's save-location action now opens the folder after materializing the file.
- The startup loading window's progress text now follows the resolved locale: Japanese, Korean and Traditional Chinese ship their own wording, and the window honors the same language sources as the editor, including the `turboism.locale` property.
- Auto Mesh now writes the geometry an algorithm returns as it is and no longer rejects a degenerate triangle or an unreferenced vertex. Only a layout without vertices or without triangles stops the write, so the shape, coverage and deformation quality of a generated mesh belong to the algorithm.

### Removed

- The preview auto-mesh SDK removes `AutoMeshRequest.vertexTarget`, `AutoMeshRequest.hasVertexTarget`, `AutoMeshRequest.UNSPECIFIED_VERTEX_TARGET` and `AutoMeshAlgorithm.supportsMultiKeyform`. This breaking change applies before 1.0.

### Fixed

- Fixed upgrade failures and uninstall aborts (`ShortcutCleanupFailure`) after an external tool rewrote the official Cubism BAT.
- Uninstall now completes even when the state file is damaged: a lenient read recovers installation roots and cleans recognized blocks, and a shortcut that cannot be restored only warns instead of aborting. The README documents a last-resort uninstall and reinstall procedure.
- Auto Mesh presets now list only real presets, without a Custom placeholder. Parameter edits update and persist the selected preset while keeping it selected, the persisted preset list, selection and values load at Editor startup, and the selector row preset buttons match the native order and actions with named confirmation before Overwrite and Delete.
- ACP declarative ArtMesh placement now solves in the ArtMesh source base position space and writes the solver UVs through the native source-update path, so replaced meshes keep their texture on deformed and multi-keyform parts.
- Mirror pose evaluation and non-parameter mirror synchronization now restore `CParameterSet.updateVersion` after model instance refresh, so the active bounding box does not reset. The Parts palette fingerprint now includes live Part, ArtMesh, ArtPath and Alias draw order, so draw-order edits refresh without restarting.

## [0.70.16] - 2026-12-18

### Added

- **Paste in Place** is a new official plugin that duplicates selected Parts, Deformers and ArtMeshes in place: every copy stays under its original parent at its original palette position, including nested subtrees, and native multi-selection paste is handled in place. A **Paste to Targets** dialog lets you choose each copy's parent, name and ID. Standard packages bundle it and the Plugin Directory publishes it.

### Changed

- Local builds now display a crimson **Local** badge on the startup window and can self-upgrade to signed framework releases.

### Fixed

- **Main View IME Lock** now switches between Chinese and English input modes through AWT `InputContext` subsets after focus activation, and keeps identifier fields labeled with an `ID` suffix in English input mode.
- The update window now shows incremental release notes for skipped beta releases after a startup update.
- Multi-select Inspector edits now apply to every selected object when you confirm the first time, and dragging the color chooser updates the canvas live.
- **Parameter Batch Transfer** now follows the Parameter palette tree order and preserves extended-interpolation settings across transfers and Undo/Redo.
- **Paste in Place** now preserves cloned deformer subtrees in in-place and Paste to Targets results, removes Cubism's transient temporary deformer, hyphenates duplicate copy names, and expands the available target parents.
- Fixed the bounding box snapping back to its original position after mirror operations that evaluate temporary poses.

## [0.70.15] - 2026-12-17

### Changed

- MCP batch calls advertise `operations` as a standard array schema and document optional nested fields, so clients keep the full property schema.
- MCP schema validation reports every issue in one reply and accepts `translate.x`/`translate.y`, `scale.x`/`scale.y` and `bounds` aliases.
- MCP adds the `turboism.authoring.deform_paths.inspect` and `turboism.authoring.deform_paths.apply` tools to create, remove and deform native Cubism deform paths, together with the new SDK deform-path service.
- The active document resource exposes Cubism canvas hint warnings, and `turboism://active/canvas/hints` lists them.
- Codex agents can ask interactive questions: the turn waits for your answer, the question carries its title, and free-form text is accepted.
- The bundled Live2D modeling reference now covers connected layers, hair, lash, mouth, parameter and atlas rules.
- Settings now offers a garbage collector selector for the next Editor launch: G1 (default), ZGC, or Shenandoah. Existing `launcher.zgc` settings migrate to `launcher.gc`, and the installer configuration keeps the selected collector.
- The ArtMesh Mirror axis opens locked, and each lock toggle persists across restarts. Reset returns the axis to the locked default.

### Fixed

- **Parameter Batch Transfer** now orders transfer rows and target parameters by the model parameter order, matching the parameter palette.

## [0.70.14] - 2026-12-15

### Changed

- Reduced startup latency by loading native icons on demand, removing startup EDT stalls in tool hooks and keybindings, caching plugin summaries, and batching shell UI reconciliation.
- Redesigned the startup loading window with blue-white styling and clearer release channel labels.
- Sidebar Panels now lets you choose which panels appear in Plugin Settings, and floating flyout windows remember their position and size.
- Polished the Frame Animation Import dialog with persistent preferences, added an Open Home button, and improved log viewer scrolling and coloring.
- ACP adds editable quick-command presets, keyboard completion for slash commands in a popup beside the access tab, and Persistent mode for compatible Codex models.
- The bundled Live2D rigging guides explain blink and smile shapes more clearly and keep chest breathing separate from synchronized arm physics.

### Fixed

- Collapsed the right dock and closed open flyouts when no document is open.
- ACP now previews local history and retains Cubism context across turns.
- The color picker now previews changes immediately. Docked panel filters leave toolbar icons visible.
- Mirror partners now share BlendShape bindings. The Parts panel keeps its original font when you hide mirror relations.
- Moving the bounding box preserves deformation at nondefault parameter values. Changing divisions keeps child deformers in place regardless of layer order.
- Stale Cubism palette previews no longer stay on screen when a panel drag ends over another window.
- Glued meshes refresh immediately when you edit Warp Deformer weights or intensities in place.

## [0.70.13] - 2026-12-15

### Changed

- Frame Animation Import prepares PNGs in parallel and keeps each frame as a separate image in the project group.
- Mirror Relation remembers the axis preference and uses the midpoint between objects when the preferred axis is unavailable.
- You can open multiple sidebar panels side by side. ACP fades in replies as they arrive.

### Fixed

- Prevented a parts tree repaint loop that could slow down other windows, including the physics editor.
- Fixed duplicate mirror relations and reduced drag delays in models with many mirror relations.
- Fixed plugin update and removal conflicts. Disabled plugins now stay disabled after updates.
- Fixed Windows configuration access failures after switching between administrator and standard launches.

## [0.70.12] - 2026-12-14

### Changed

- **Sidebar Panels** keeps all known native Cubism palettes (including Scene and Timeline) and active custom tabs accessible on the vertical strip even when their docked tabs are closed, and adds dedicated native icons for Parameter Inspector, Resource, and Library.

### Fixed

- Inspector uses Cubism's native dark/light themed icon without a white square background in dark mode.
- Update checks honor OS system proxies by default and report catalog network failures clearly instead of falling back silently to stale cache.

## [0.70.11] - 2026-12-13

### Changed

- **Sidebar Panels** opens Cubism palettes and custom tabs from the vertical toolbar in one shared window.
- **ACP** supports conversation handoff and interruptions. Antigravity can access more tools.

### Fixed

- Mirror relations now return when you reopen a model. You can edit both endpoints together without changing their shape.
- Warp grids retain their theme colors during accelerated drawing.

## [0.70.10] - 2026-12-12

### Changed

- The update window shows progress beside the channel only during downloads and verification. The title shows the current status.
- **ACP** remembers the read or write mode for each project. **MCP** can inspect native rig interpolation.
- **MCP** previews PSD masks. Cubism and MCP can import clipping masks from multiple PSD files.
- **UI Theme** previews deformer colors and opacity as you edit. **ACP** lets you jump between messages and reuse prompts.

### Fixed

- Mirroring preserves editable ArtMesh data and matches overlapping copies. MCP now reads dependencies and applies ArtMesh blending correctly.
- Bitmask and Dalsoo atlas layouts now preserve model image contours.

## [0.70.9] - 2026-12-12

### Changed

- **MCP** can switch model tabs, protect reference models and transfer parameters and deformers. It also edits Warp and Rotation Inspector properties. **ACP** guides agents through PSD import.

### Fixed

- Canvas hints stay visible when Cubism skips frames. Mesh mirror handles now align with the mirror axis.

## [0.70.8] - 2026-12-11

### Changed

- Enhanced **MCP** and SDK/runtime texture atlas window control, occupancy metrics, and 16384px texture support, and improved **Turbo Mesh** texture-region seam placement across color transitions and shaded surfaces.
- Updated **History Panel** to show object names first, removed history flyout window chrome, and added recognition for warp deformer translations.
- **ACP** now sends modeling guidance once per session. **MCP** explains how to find model resources. The updater shows the channel beside the version.

### Fixed

- Fixed **Recent Project Board** repeated recent entries and full-path thumbnail hover tooltips, kept the editor responsive during **History Panel** jumps, and ignored hierarchy-only lock state in bounding-box warp mirror.
- Fixed **Recent Project Board** to display all recent entries instead of only the first eight, and updated the framework updater to show retry state and confirmed download totals.
- Polygon packing now respects the layout target. The Parts palette refreshes visibility and lock icons after external changes.
- Cubism selects its settings directory before optimization callbacks read settings. PNG and MOTION3 exports remember their directories. **Recent Project Board** clears deleted thumbnails immediately.

## [0.70.7] - 2026-12-09

### Added

- Added bidirectional **Mirror Relations** plugin and SDK/runtime APIs (`ObjectMirrorRelationService`), plus Parts tree custom object support (`PartsTreeCustomObjectRegistry`).
- Added reusable SDK card window (`TurboismCardWindow`), a three-page **ACP** onboarding guide, expanded Live2D rigging/VBridger/eye-blink/preference-extractor skills, and the MCP modeling reference resource.
- Added zero-compatibility-loss `.moc3` runtime hardening, hybrid deformer default with localized veto guidance, opt-in dual-channel invisible forensic watermarking with payload templates, local ledger lookup, and offline `.moc3`/`.png`/`.zip` inspection from the **Turboism** menu, opt-in visible texture-gutter watermarking, collapsible grouped settings, and an inline settings button in Cubism's Export Settings dialog to **Protected Export**.
- Exposed Cubism native Model Template management/application, full Physics Simulator API with preset CRUD and output calibration, 3D anime head 9-axis reference solver, `pose_grid` visual overlay, 2.5D sculpt transforms, nested warp compensation, lossless warp subdivision, cohesive 3D hair dome kinematics, and native `labelColor`/palette `labelTextColor` in **MCP**.
- Added ArtMesh texture inspection and constrained edge/ring meshing, ArtMesh/texture-atlas/deformer visual inspection with Inspector name/ID editing, and complete project save, runtime export bundling, and texture atlas editing/algorithm controls in **MCP**.
- Added native-style similar parameter auto-replace confirmation, multi-object selection, owner scope filtering, and progress feedback to **Parameter Batch Transfer**.
- Added automatic integration for newly installed Cubism versions, a launcher UI, and non-elevated installation when Cubism BAT paths are writable in the Windows installer.

### Changed

- Streamlined the MCP and ACP modeling surfaces, unified mesh triangulation and refinement into `dev.turboism.sdk.geometry`, and expanded `0.70.7` SDK physics, blend-shape, mirror-relation, and card-window APIs.
- Removed card borders in **Recent Project Board** and added animation project support with native icons to **Recent Project Board** and **Recent Preview**.

### Fixed

- Fixed pre-5.3 deformer and parts selection sync on palette reuse, Cubism 5.2 highlight toggle and Parts palette drag-and-drop, and composed `DerivedCacheSerializationPatch` with `StreamingXmlArchivePatcher`.
- Fixed **Parameter Batch Transfer** dialog alignment, duplicate-name pairing guards, and single-transaction batch transfer coalescing.
- Fixed Windows installer aborts (`BundledPluginIds contains an invalid plugin id`) caused by NSIS's 1024-byte string limit by passing bundled and disabled plugin ID lists through temporary files.
- Fixed Windows UAC split-token owner mismatches when initializing or verifying private state, receipt, and cache paths under an `Administrators`-owned installation root.
- Fixed Windows installer `Get-FileHash` failures under polluted `PSModulePath`, added silent-mode fallback `/SD IDOK`, and honored `/D=` custom installation paths.
- Fixed mesh-edit mirror toggle and mirror-panel buttons taking keyboard focus so Spacebar canvas panning no longer toggles mirror editing.
- Fixed clip mask picker checkbox hit bounds and added toggle-to-close popup behavior when clicking the trigger again.

## [0.70.6] - 2026-12-08

### Added

- ACP allows changing model, thinking level, and permissions while an agent turn is in progress.

### Changed

- MCP auto-mesh now uses native ArtMesh topology write, supports single-sided parameter axes and partial keyform writes, adds 503 grace waiting, and raises its SDK API floor to `[0.70.6,)`.

### Fixed

- Self-update startup preparation now reaps expired dead `LAUNCHING` leases after proving no live Cubism JVM uses the installation, and the Windows launcher displays an interactive error dialog when launch fails.
- Warp deformer bilinear quad inversion now matches Cubism's exact-zero and `1e-6f` tolerances.

## [0.70.5] - 2026-12-07

### Added

- SDK and MCP support for reading and writing canvas-space evaluated Warp deformer control points.

### Changed

- `launcher.zgc` now defaults to off; when enabled, launcher ZGC tuning keeps uncapped maximum heap while applying a physical-RAM-derived `SoftMaxHeapSize` (20% of RAM clamped to 512m–4096m when explicit heap flags are absent), `ZCollectionInterval=30`, and `ZUncommitDelay=15`.
- The MCP plugin raises its SDK API floor to `[0.70.5,)` for the new evaluated Warp deformer SDK surface.
- The Updates window aligns the version selector to the right edge and centers the version transition arrow.

### Fixed

- Windows private state ACLs now retain the active interactive user alongside `BUILTIN\Administrators` on admin-owned directories and files, preventing access lockouts under UAC split tokens.

## [0.70.4] - 2026-12-03

Changes since the previous stable release, **0.70.2**.

### Added

- The New User Guide and update release notes cards include a link to support the author.
- The About window links to the Turboism sponsor page.
- The SDK lets plugins register custom temporary deformation tools.
- Turboism bundles Warp Row/Column Deform to move entire rows or columns of Warp Deformer control points. Install it from the Plugin Market if your compatible installation lacks it.
- The canvas shows handles for moving mirror axes. ArtMesh Mirror adds axis lock and reset controls and uses a hollow circle for the pivot.
- After an update, Turboism shows the release notes in the selected language.
- ACP recognizes the agy CLI.
- Settings -> Performance adds toggles for warp deformer and brush editing acceleration, interactive mesh editing acceleration, texture atlas canvas interaction acceleration, and Cubism memory and OpenGL resource leak mitigation. The Windows installer configuration merge accepts the four new fields, and the optimized preset enables all of them.

- The Plugin Market reports a plugin that failed to load, shows the failure reason, and keeps the uninstall and enable/disable actions available.
### Changed

- Model opening and canvas texture loading run faster through hybrid streaming XML deserialization with zero-JDOM custom value fast paths, bounded archive prefetch and buffered ZIP reading, garbage-collection elision across both deserialization and modeling document open controllers, mode-aware active-texture PNG predecoding with background RGBA pre-packing and direct GL3 texture upload, amortized O(1) image cache-list tracking, parallel RGBA texture packing, and extended interpolation precompute optimization.
- Project save and auto-backup (`.cmo3` and `.can3`), large-model opening, `8192×8192` OpenGL texture upload, PSD import and re-import, multi-page texture atlas rebuilds, animation timeline and Graph Editor redraws, and physics simulation run faster with lower memory allocation and no UI-thread stalls during atlas reuse checks.
- Settings -> Performance unifies all Cubism optimization modules cleanly and updates the File I/O & Open acceleration description to cover project save and PSD import alongside model opening and export.
- The New User Guide entry moves into Settings -> Maintenance, and update checks support channel-aware release-note range queries.
- Modeling drag, Bezier warp evaluation, parts traversal, and parameter panel repaints run faster with zero-allocation indexed parts traversal, cached morph-target keys, O(1) untouched-mesh epoch skipping, primitive Cubism 5.3+ Bezier acceleration, compiled sorting accessors, and cached shader material parameter pairs.
- Settings -> Performance is consolidated into five clearer sections with 11 bundled tri-state switches, a collapsed Legacy & Experimental section for off-by-default or conflicting options, and plain-language tooltips across all six locales; upgrading from 0.70.3 beta.3 (defaults version 1 to 2) automatically enables deferred end-of-frame GL error checks while preserving explicit opt-outs and OFF presets.
- Rendering, deformer editing, and interactive mesh editing run faster with zero-allocation render matrix and material passes, reused morph buffers, elided inactive selection overlays, primitive bezier grid and keyform lookup fast paths, lock-free mesh setup tracking, and ConstantDynamic optimization slot dispatch.
- Drag input runs with less latency. The editor defers OpenGL driver work, schedules independent deformation tasks together, and skips redundant palette updates.
- The canvas context menu groups plugin actions.
- Heavy deformer dragging runs faster by updating only affected subtrees, combining queued drag events, and deferring inspector rebuilds.
- Performance groups have a checkbox that controls the entire group. The Balanced preset follows verified defaults. Warp position projection starts disabled.
- Startup settings clarify the update channel and startup options, and the dialog has fewer actions.
- Edit-mode warp deformation, deform brushes, Bezier grid evaluation, and overlay uploads run faster through reinitialization buffer reuse, inverse-quadratic and Bezier fast paths, overlay dirty-gating, and fused float loops.
- Interactive mesh editing runs faster through point-in-triangle acceleration, cached overlay sprites, viewport clipping, coalesced drag updates, and non-Delaunay auto-connect topology checks that skip unchanged arrays.
- Texture Atlas zoom, pan, and tile dragging avoid per-frame vector rasterization and redundant drag user-interface synchronization.
- Framework updates report real network download progress separately from verified bytes, and a staged or apply-pending update shows complete progress instead of an indeterminate bar.
- Framework updates reuse an unchanged installed file that the target manifest renames, so a version bump that only moves paths no longer downloads those bytes again.
- Framework JAR assembly fetches unchanged ZIP entry spans from the verified local archive and downloads only changed entries through HTTP ranges, with a full download whenever the archive format, range semantics, or savings threshold does not qualify.
- Several previously opt-in optimizations now start enabled from their platform default: mesh interpolation, shader uniform lookup, matrix scratch reuse, model instance coalescing, extended interpolation sibling elision, warp grid interpolation, warp normal point elision, camera matrix cache, render pass traversal, mesh hit test, scene handler cache, cursor validation elision, warp deformer edit acceleration, and parameter row repaint. Explicit user choices in `config.json` still win, and every switch can be turned off in Settings -> Performance.
- Warp position projection now admits any Java 17 or newer runtime instead of exactly Java 17.
- Cursor validation elision recognizes the JDK 25 `MouseInfo.getPointerInfo` call shape, so the elision stays correct after `SecurityManager` removal.
- Native shader uniform lookup uses method handles instead of reflective invocation, so a rejected lookup still falls back to the official query with the original exception.

- The public SDK surface is frozen for a published base version. Adding an SDK type or member now requires a new patch version, so a plugin API floor separates framework bases.
### Fixed

- Multi-page texture atlas cache reuse commits all reused pages properly, and Texture Atlas overlay rendering prevents translucent stroke alpha accumulation.
- Parameter Lock and Parameter Sync skip redundant parameter-row repainting, clear pending write-suppression echoes cleanly, bound background task execution, and recover gracefully from load failures.
- External harnesses such as DeepSeek attach reliably via explicit object-root MCP tool schemas, and Turbo Mesh and AutoMesh preserve generated texture coordinates and edge bleed beyond texture boundaries.
- Settings saves the custom GraalVM path before it validates the Cubism JVM selection.
- Mesh toolbar restores registered mesh tools and the radius slider by resolving the radius label during toolbar host verification.
- Cubism OpenGL cleanup drains pending VBOs across shared contexts on canvas reinitialization and panel disposal without GL errors, ArtMesh Mirror persists per-mesh axis lock, angle, and pivot with centered handles, 3D model preset imports ask for confirmation before replacing a scene, and Geometric Mesh Layout connects concentric rings independently of center spokes.
- Mesh layout preserves geometry and toolbar selection. AutoMesh keeps the selected preset, and Turbo Mesh improves transparent bleed, region separation, and adaptive vertex placement.
- ACP finds Antigravity more reliably and handles DeepSeek model selection.
- Automatic mesh generation resolves the correct ArtMesh update bridge on Cubism 5.3.
- ACP renders Markdown tables, improves code block contrast, shows transcript errors, and displays the context hint once.
- The Cubism Parts panel initializes again after a document closes, and native and core logs stay in sync.
- The update window aligns the channel controls to the left.
- Verified memory and OpenGL mitigation releases disposed VBOs and textures, bounds the undo history, and clears closed document and inspector references so long editing sessions stop growing without limit.
- Parts palette keeps a single key listener and skips redundant tree rebuilds, so the palette no longer accumulates listeners while a model stays open across document switches.
- The build applies the pinned Palantir Java Format style to the hook sources that the earlier main commit left unformatted, so the release formatting gate passes again.

- A plugin that links SDK types the installed framework lacks is rejected as incompatible instead of loading and failing without a visible error.
- Recent Preview, History Panel, Texture Atlas Statistics, WebDAV Backup and MCP load again after the update.
- Turboism starts again after the update. Host binding connected the texture-atlas provider before the session event broker existed, and bootstrap stopped with a null-broker error.
- The native log keeps the host theme colours. Startup notices no longer paint the log magenta before the host look-and-feel loads.

## [0.70.3] - 2026-11-23

Changes since the previous stable release, **0.70.2**.

### Added

- The New User Guide and update release notes cards include a link to support the author.
- The About window links to the Turboism sponsor page.
- The SDK lets plugins register custom temporary deformation tools.
- Turboism bundles Warp Row/Column Deform to move entire rows or columns of Warp Deformer control points. Install it from the Plugin Market if your compatible installation lacks it.
- The canvas shows handles for moving mirror axes. ArtMesh Mirror adds axis lock and reset controls and uses a hollow circle for the pivot.
- After an update, Turboism shows the release notes in the selected language.
- ACP recognizes the agy CLI.
- Settings -> Performance adds toggles for warp deformer and brush editing acceleration, interactive mesh editing acceleration, texture atlas canvas interaction acceleration, and Cubism memory and OpenGL resource leak mitigation. The Windows installer configuration merge accepts the four new fields, and the optimized preset enables all of them.

### Changed

- Model opening and canvas texture loading run faster through hybrid streaming XML deserialization with zero-JDOM custom value fast paths, bounded archive prefetch and buffered ZIP reading, garbage-collection elision across both deserialization and modeling document open controllers, mode-aware active-texture PNG predecoding with background RGBA pre-packing and direct GL3 texture upload, amortized O(1) image cache-list tracking, parallel RGBA texture packing, and extended interpolation precompute optimization.
- Project save and auto-backup (`.cmo3` and `.can3`), large-model opening, `8192×8192` OpenGL texture upload, PSD import and re-import, multi-page texture atlas rebuilds, animation timeline and Graph Editor redraws, and physics simulation run faster with lower memory allocation and no UI-thread stalls during atlas reuse checks.
- Settings -> Performance unifies all Cubism optimization modules cleanly and updates the File I/O & Open acceleration description to cover project save and PSD import alongside model opening and export.
- The New User Guide entry moves into Settings -> Maintenance, and update checks support channel-aware release-note range queries.
- Modeling drag, Bezier warp evaluation, parts traversal, and parameter panel repaints run faster with zero-allocation indexed parts traversal, cached morph-target keys, O(1) untouched-mesh epoch skipping, primitive Cubism 5.3+ Bezier acceleration, compiled sorting accessors, and cached shader material parameter pairs.
- Settings -> Performance is consolidated into five clearer sections with 11 bundled tri-state switches, a collapsed Legacy & Experimental section for off-by-default or conflicting options, and plain-language tooltips across all six locales; upgrading from 0.70.3 beta.3 (defaults version 1 to 2) automatically enables deferred end-of-frame GL error checks while preserving explicit opt-outs and OFF presets.
- Rendering, deformer editing, and interactive mesh editing run faster with zero-allocation render matrix and material passes, reused morph buffers, elided inactive selection overlays, primitive bezier grid and keyform lookup fast paths, lock-free mesh setup tracking, and ConstantDynamic optimization slot dispatch.
- Drag input runs with less latency. The editor defers OpenGL driver work, schedules independent deformation tasks together, and skips redundant palette updates.
- The canvas context menu groups plugin actions.
- Heavy deformer dragging runs faster by updating only affected subtrees, combining queued drag events, and deferring inspector rebuilds.
- Performance groups have a checkbox that controls the entire group. The Balanced preset follows verified defaults. Warp position projection starts disabled.
- Startup settings clarify the update channel and startup options, and the dialog has fewer actions.
- Edit-mode warp deformation, deform brushes, Bezier grid evaluation, and overlay uploads run faster through reinitialization buffer reuse, inverse-quadratic and Bezier fast paths, overlay dirty-gating, and fused float loops.
- Interactive mesh editing runs faster through point-in-triangle acceleration, cached overlay sprites, viewport clipping, coalesced drag updates, and non-Delaunay auto-connect topology checks that skip unchanged arrays.
- Texture Atlas zoom, pan, and tile dragging avoid per-frame vector rasterization and redundant drag user-interface synchronization.
- Framework updates report real network download progress separately from verified bytes, and a staged or apply-pending update shows complete progress instead of an indeterminate bar.
- Framework updates reuse an unchanged installed file that the target manifest renames, so a version bump that only moves paths no longer downloads those bytes again.
- Framework JAR assembly fetches unchanged ZIP entry spans from the verified local archive and downloads only changed entries through HTTP ranges, with a full download whenever the archive format, range semantics, or savings threshold does not qualify.
- Several previously opt-in optimizations now start enabled from their platform default: mesh interpolation, shader uniform lookup, matrix scratch reuse, model instance coalescing, extended interpolation sibling elision, warp grid interpolation, warp normal point elision, camera matrix cache, render pass traversal, mesh hit test, scene handler cache, cursor validation elision, warp deformer edit acceleration, and parameter row repaint. Explicit user choices in `config.json` still win, and every switch can be turned off in Settings -> Performance.
- Warp position projection now admits any Java 17 or newer runtime instead of exactly Java 17.
- Cursor validation elision recognizes the JDK 25 `MouseInfo.getPointerInfo` call shape, so the elision stays correct after `SecurityManager` removal.
- Native shader uniform lookup uses method handles instead of reflective invocation, so a rejected lookup still falls back to the official query with the original exception.

### Fixed

- Multi-page texture atlas cache reuse commits all reused pages properly, and Texture Atlas overlay rendering prevents translucent stroke alpha accumulation.
- Parameter Lock and Parameter Sync skip redundant parameter-row repainting, clear pending write-suppression echoes cleanly, bound background task execution, and recover gracefully from load failures.
- External harnesses such as DeepSeek attach reliably via explicit object-root MCP tool schemas, and Turbo Mesh and AutoMesh preserve generated texture coordinates and edge bleed beyond texture boundaries.
- Settings saves the custom GraalVM path before it validates the Cubism JVM selection.
- Mesh toolbar restores registered mesh tools and the radius slider by resolving the radius label during toolbar host verification.
- Cubism OpenGL cleanup drains pending VBOs across shared contexts on canvas reinitialization and panel disposal without GL errors, ArtMesh Mirror persists per-mesh axis lock, angle, and pivot with centered handles, 3D model preset imports ask for confirmation before replacing a scene, and Geometric Mesh Layout connects concentric rings independently of center spokes.
- Mesh layout preserves geometry and toolbar selection. AutoMesh keeps the selected preset, and Turbo Mesh improves transparent bleed, region separation, and adaptive vertex placement.
- ACP finds Antigravity more reliably and handles DeepSeek model selection.
- Automatic mesh generation resolves the correct ArtMesh update bridge on Cubism 5.3.
- ACP renders Markdown tables, improves code block contrast, shows transcript errors, and displays the context hint once.
- The Cubism Parts panel initializes again after a document closes, and native and core logs stay in sync.
- The update window aligns the channel controls to the left.
- Verified memory and OpenGL mitigation releases disposed VBOs and textures, bounds the undo history, and clears closed document and inspector references so long editing sessions stop growing without limit.
- Parts palette keeps a single key listener and skips redundant tree rebuilds, so the palette no longer accumulates listeners while a model stays open across document switches.
- The build applies the pinned Palantir Java Format style to the hook sources that the earlier main commit left unformatted, so the release formatting gate passes again.

[Full changes since 0.70.2](https://github.com/turboism/Turboism/compare/v0.70.2...v0.70.3)

## [0.70.2] - 2026-11-22

Changes since the previous stable release, **0.70.1**. This release includes the intervening beta changes.

### Added

- Turboism supports the reviewed Cubism Editor 5.3.05 release across runtime compatibility checks and optimization hooks.
- Settings -> Performance adds default-on toggles for Model Open & Texture Loading acceleration and Runtime Export acceleration, integrated with optimization presets and Windows installer configuration merge.
- Users can export ArtMesh display information and lock texture atlas scale for individual model images.

### Changed

- Model opening and texture loading run faster with direct OpenGL texture upload, direct RGBA PNG decoding, unchecked JDOM XML parsing, zero-copy archive reads, zero-split float deserialization, and parallel initial extended-interpolation setup.
- Export for Runtime runs faster and avoids out-of-memory failures on large models through direct in-memory JDOM and float-array cloning, parallel atlas rebuilds, striped edge processing, parallel lossless PNG encoding, and linear-time MOC3 indexing.
- Texture Atlas shows loading progress, enables parallel mesh triangulation by default, and uses spatial indexing to speed up large-model loading. Users can turn off the loading optimization.
- MCP and ACP improve tool schema efficiency, stdio bridge transport latency, parallel harness probing, and session cleanup. The MCP connection window uses a plain agent prompt label and shows the full prompt in a three-row field.

### Fixed

- Atlas cache reuse clears dirty state and records content-matched pages so runtime export avoids repeated full-page hashing.
- ACP terminates full Windows process trees cleanly on teardown and aligns Pi bridge timeout and cancellation handling.
- Texture Atlas saves image scale locks when users save the model and discards unsaved lock edits when the document closes.
- Cubism restores workspace controls on reviewed hosts and keeps supported features available when optional adapters are unavailable.
- Warp deformer mirroring follows native control-point drags. Recent Project Board preserves row height when users cycle layouts.
- The updater preserves the selected channel. Windows launchers handle Unicode paths and Cubism BAT backup conflicts.
- The Windows installer lets the UAC prompt appear during final configuration and clears stale framework update state on reinstall.
- Unsigned installers skip receipt refresh. The Windows uninstaller places the keep-configuration option below the installation path.

[Full changes since 0.70.1](https://github.com/turboism/Turboism/compare/v0.70.1...v0.70.2)

## [0.70.1] - 2026-11-18

Changes since the previous stable release, **0.67.4**. This release includes the intervening beta changes.

### Added

- Signed framework updates download changed files, verify signatures, and apply on the next managed launch with startup recovery.
- The update window combines framework and plugin updates, localized release notes, download progress, and compatible plugin selection.
- The Windows installer adds localized plugin previews and individual plugin selection. The Plugin Market adds installation counters and filters.
- Recent Project Board adds cached thumbnails, layout controls, thumbnail deletion, and native model and animation creation commands.
- Project Work Time tracks foreground editing sessions. A startup loading window and a product guide improve first launch.
- Physics Settings records previews as GIF or animated PNG. Parameter Sync, Geometric Mesh Layout, and Deformer Batch Rename expand editing tools.
- Parameter Batch Transfer can invert bindings in place. The 3D import dialog combines file selection and live preview.
- ACP adds interactive questions, task progress, speed indicators, collapsible tools, persistent connections, session approvals, and DeepSeek Harness support.
- Nine additional optimization hooks cover interpolation, warp grids, camera matrices, render traversal, mesh selection, scene handlers, cursors, and parameter repainting.
- Optimization presets synchronize the available controls. Reviewed compatibility covers Cubism 5.0.00 through 5.3.04.
- The SDK adds preview capture, host panels, mesh editing contributions, selection dialogs, foreground activity, recent-file access, and bounded UI teardown.

### Changed

- Stable and Beta allow updates in either direction only when the target Build number strictly exceeds the installed Build number.
- Framework API version advances to 0.70.1. Recent Preview and Recent Project Board require this API for cached-thumbnail replay.
- Plugin discovery and updates share channel and dependency checks. Plugin Market publication operates independently from installer bundling.
- All official plugins use open-ended minimum API ranges. The plugin template now lives in its own repository.
- Plugin management simplifies selection actions. Performance Monitor combines heap and non-heap memory charts and removes FPS and GC pause charts.
- Catalog verification and staging run outside the UI thread. Bounded logging and session rotation limit logging overhead.
- Removed obsolete SDK surfaces, redundant internal hashes, and unused permission aliases. Deprecated GIF commands now use the preview capture API.

### Fixed

- Recent previews capture the canvas again. Newly enabled boards receive cached thumbnails without an editor restart.
- Parameter Lock name clicks preserve native row selection. Lock clicks preserve the existing selection.
- Framework updates recognize complete installations and accept valid catalog explanations. Refused GitHub promotion withdraws its newly admitted update feed entry.
- Startup settlement, theme initialization, palette icons, canvas scrollbars, menus, and native dark controls behave consistently across reviewed hosts.
- Incremental callbacks, geometry invalidation, mirrored dragging, parameter synchronization, and plugin lifecycle cleanup preserve their state boundaries.
- Windows installation handles UAC cancellation, stale launchers, plugin checkbox state, and retained file arguments.
- The Windows uninstaller keep-config option no longer overlaps the installation path box. The option derives its row from the page layout and inherits the wizard font.

[Full changes since 0.67.4](https://github.com/turboism/Turboism/compare/v0.67.4...v0.70.1)

## [0.70.0] - 2026-11-15

### Added

- `recent-project-board` places two icon-only create controls left of the header layout control: a Lucide `plus` for a new model project and a `clapperboard` for a new animation project. Both dispatch the host's native New menu commands, so the resulting dialogs are the native ones, and a control whose host command is unavailable is hidden.
- Users can switch between the Stable and Beta update channels from the Startup settings tab and the update window. The choice persists in `update-preferences.json` as an optional `updateChannel`; its absence keeps the packaged channel. `RuntimeUpdateService` re-resolves its transport, parser and state store per channel, clears the previous channel's ETag cache and re-checks immediately, and refuses a switch while a download or an apply is pending. `UpdateManifestVerifier` admits cross-channel updates only with that opt-in, so Stable to Beta of the same core is a pre-release downgrade and Beta to Stable of the same core at a higher build is a graduation; Nightly stays inadmissible. Plugin market, auto-updater and coordinated planning follow the live channel, so switching to Beta immediately offers preview plugin releases.
- `RecentPreviewCacheService.requestReplay()` and the `ReplayHandler` provider contract let a dependent plugin ask the recent-preview provider to republish its cached thumbnails on demand, so a board installed or re-enabled from the Plugin Market shows existing previews without restarting Cubism.
- Plugin Market admission now shares `PluginReleaseCompatibility` with the background auto-updater (`stable` admits only `stable`, `beta`/`nightly` accept `preview` too, requiring `windows-x64` and satisfied `required` dependencies). `packaging/market-plugins.json` tracks per-plugin `publication` (`withheld` by default), and staging automatically patch-bumps and promotes unchanged `preview` plugins to `stable`.
- Added the `recent-project-board` official preview plugin and `RecentFileService.open`, `PanelView.Card`/`Grid`/`Centered`/`Link`, `RecentPreviewCacheService` (`RecentPreviewDeletedEvent`, `thumbnail.deleted`, `turboism.ui.recent-preview.manage`), pinned header layout controls (6-col, 3-col, details), empty-state project/animation links, per-card thumbnail deletion, and native offscreen model rendering for preview thumbnails (with component capture fallback).
- Added the `project-work-time` official plugin and shared runtime foreground-only session/project tracker (`CubismFacade.isEditorForeground()`, `activity()`, `CubismActivityChangedEvent`, `ProjectWorkTimeService`), active only while a project is open.
- Added a one-time product guide window on startup (`config.json` `guide.showOnStartup`, preserved across upgrades and reopenable from the Turboism menu).
- Added and promoted reviewed SDK capabilities: `PreviewFrameService` (`cubism.preview.capture`), `HostViewPanel` (`HostViewAnchors.TEXTURE_ATLAS_EDITOR`), `MeshCanvasSession` (`MeshToolContext.canvasSession()`), `MeshMirrorControl`, `MeshEditContributionSurface`, `SelectionTableFooter` (`openSelectionTableDialog(request, footer, listener)`), single-source `permission-ids.txt`, and unbounded half-open `turboismApi` ranges (`[lower,)`) across all 39 official plugins.
- Physics Settings preview recording supports GIF and in-process animated PNG export in `:plugins:physics-editor` with pause/resume/discard controls, shortcuts, size/Gifsicle optimization, persistent export folder, and host status bar feedback.
- `deformer-batch-rename` adds a read progress dialog and single-pass naming index; 3D preset import combines chooser and live preview in one window with color/number-coded logical faces.
- ACP composer adds random localized example placeholders from the plugin catalog, Paseo-style task progress (Todo) and turn-speed (TPS) pills with popovers, collapsible tool details, an interactive Q&A dialog, DeepSeek Harness support, session-scoped tool approvals, auto-approve mode, and local message timestamps.
- Added 9 JFR-verified hot-path bytecode weaves across Cubism 5.0.00–5.3.04 (`extendedInterpolationSiblingElision` fixing the Live2D Community #4556 freeze, `warpGridInterpolation`, `warpNormalPointElision`, `cameraMatrixCache`, `renderPassTraversal`, `meshHitTest`, `sceneHandlerCache`, `cursorValidationElision`, and `parameterRowRepaint`), persisted under a top collapsible Hot-Path section with a clickable `#4556` reference link and derived `OptimizationPreset` profiles (`Off`, `Balanced`, `Heavy Editing`, `Custom`) synchronized with all 35 toggles.

### Changed

- Plugin Manager footer splits into right-aligned acquisition and selection rows, dropping obsolete "Pending changes" and redundant close buttons; `PanelView.Centered` accepts zero in one dimension to keep the child's natural size.
- Extracted the plugin template into standalone repository `turboism/turboism-plugin-template`.
- `perf-stats` merges the JVM Heap and JVM Non-Heap charts into one Memory chart with two curves on a shared axis, and removes the FPS and GC Pause charts from the embedded panel and the standalone Performance Monitor window.

### Deprecated

- `PhysicsEditorService.gifCommand` and `PhysicsEditorService.GifCommand` are deprecated for removal (now accepted as no-ops; use `PreviewFrameService`).

### Removed

- Retired redundant inner self-hashes (`sourceSha256` in script manifests, `packageHash`/`pluginDescriptorSha256` in `.tplugin`, `abiSha256` on events, and `PublicEventAbi`) while retaining archive/catalog trust-boundary digests and backward-compatible loading.
- Retired dead permission ids (`turboism.ui.menu`, `turboism.ui.palette`, `turboism.ui.toolbar`) and collapsed five synonym capability ids onto canonical ids (`cubism.parameter.read`/`write`, `cubism.editor-history.read`/`move`).
- Removed unconsumed pre-1.0 SDK surfaces (`TextureAtlasEditorUi`/`Panel`, `MeshMirrorAxisService`/`Counterparts`/`MoveParticipation`/`ToolEligibility`, `MeshEditParticipation`/`UiService`, `UiHostCapabilityService.refreshOffCanvasAppearance()`, `EditorCommand.MOVE_END*`, `Motion3Validator`/`Issue`/`Report`, and `dev.turboism.sdk.failure`), replaced by `HostViewPanel`, `MeshMirrorControl`, `MeshEditContributionSurface`, and `PreviewFrameService`.

### Fixed

- A `recent-project-board` installed or re-enabled while `recent-preview` is already running now requests a cached-preview replay on enable, so its cards show existing thumbnails instead of placeholders until the next editor restart.
- A refused GitHub promotion now withdraws the framework feed release it had just admitted, so the feed never advertises an update whose GitHub Release does not exist. The promotion also reports when its workflow head differs from the candidate source, which is the condition under which GitHub refuses tag and Release writes from `GITHUB_TOKEN`.
- Runtime shell startup uses a dedicated deadline and off-worker settlement lane so theme manager and periodic refresh timers no longer time out or cancel; eliminated hot-path reflection and allocation churn including ArtMesh mirror drag ticks, and added fallback font resolution for startup subtitles.
- Fixed recent-project board hover/press feedback, list row styling, native rail coverage, `Bitmask Nesting` label consistency, content-fitted recent-preview popup sizing, and in-place thumbnail deletion without dropping recent-file entries.
- Fixed canvas scrollbar theming, DPI-scaled native palette icons (100–200%), `AcpChatWindow` `MultiUIDefaults` L&F resolution (preserving global `JComboBox` theming), hidden startup checkboxes and Runtime export-directory toggle placement in Settings, installer `LICENSE.txt` receipt alignment, and non-redirecting Wine mount checks in self-update.
- Kept ACP prompt interactive across all connection states, added direct persisted-agent connection, `user_message_chunk` & native Codex/Claude Code/Pi session replay, agent button display cleanup, full theme styling (including Todo popovers), incremental streaming updates, pre-cached Swing UIs, and image context menu.
- Fixed 3D/preset import post-atlas pre-interpolation snapshots (preventing donut rollback), localized generated Part/Deformer/ArtMesh names, field-first readback errors, batch-rename base-name labels, and clipmask GL scissor / ArtMesh mirror drag lag / selection button visibility issues.
- Moved the bundled ACP Pi MCP extension resource from `native/` to `extensions/` (eliminating `PLUGIN_CONTENT_CONTAMINATION` rejections during plugin auto-updates and coordinated framework updates) and enforced package contamination checks in first-party metadata verification and market staging.
- Fixed Windows installer UAC elevation parenting (`ShellExecuteExW` bound to the active installer/configurator window), PowerShell 5.1 `ERROR_CANCELLED` (`1223`) detection, full-installer receipt refresh on upgrades (`--refresh-receipt`), and framework self-update diagnostics distinguishing receipt/framework download failures from plugin errors.

## [0.68.1] - 2026-10-30

0.68.0 was published only as beta builds (`0.68.0-beta.1`, `0.68.0-beta.2`). This release includes every change from those betas.

### Added

- The update window lists pending framework and plugin updates together, hides components with no update, and shows the selected component's localized release notes on the right. Plugins can update independently; download size is shown in MB with elapsed time. Its three actions are Check updates, Cancel update, and Install update. Install automatically downloads, verifies, and prepares the selected updates; file replacement and activation occur on the next launch. Available framework updates stay selected; one check includes both framework and plugins. A compact header aligns the current and target versions around a centered arrow, with reduced notes padding and single-spaced status messages. The progress bar shows MB in the center and elapsed time such as `12m31s` at the right. Plugin downloads first try the agreed API/CDN route and automatically fall back to the signed catalog's original GitHub Release URL when the mirror is unavailable, retaining full file verification.

- Added signed framework self-updates for official Windows Stable/Beta packages: download changed framework files in Cubism, optionally queue selected compatible plugin updates, and apply the framework update on the next managed launch with startup recovery. Existing installations first need a full package that includes a signed installation receipt.
- The SDK adds the incubating `UiScheduler.runUiTeardown(Runnable, Duration)` for bounded UI cleanup during plugin disable. It runs inline on the EDT, otherwise waits up to the timeout; when the EDT is blocked or the caller is interrupted it returns `false`, keeps the cleanup queued to run exactly once, and restores the interrupt flag. The plugin generation fence admits it after disable.
- Added a first-party plugin selection page to the Windows installer, featuring RichEdit20W-rendered localized README previews (English, Simplified Chinese, Japanese, Korean), select-all/deselect-all controls, per-plugin install skip markers, and payload filtering.
- Enrolled `parameter-sync` (real-time normalized parameter value synchronization) and `deformer-batch-rename` (batch deformer renaming with native Cubism Warp and Rotation icon previews) into the official release manifests and bundled installer payloads.
- Added comprehensive Korean documentation (`README_ko.md`) across all official first-party plugins with runtime metadata and packaging support.
- Added installed and marketplace counters, left-aligned header details, and quick filter toggles (All, Installed, Not Installed) to the Plugin Market window.
- Added a compact undecorated startup loading window during early bootstrap to provide visual feedback before the editor interface opens.
- Parameter batch transfer supports inverting self-targeted parameter keyform bindings in place without requiring an external temporary parameter.
- Added dark-theme variants and palette matching for the selection brush and mesh edit mirror buttons across native dark toolbars.
- Added the `geometric-mesh-layout` official plugin (preview): a mesh-editing toolbar tool that places a center anchor on the canvas and generates circular or regular-polygon vertices and edges, including concentric rings and radial spokes.
- The SDK adds typed table-selection dialogs (`SelectionTableDialogRequest`, `SelectionTableDialogRequest.Row`, `SelectionTableDialogResultListener`), the `ArtMeshMirrorService.Unavailable` and `OrdinaryKeyformWriteSupport.Check.ABSENT` sentinels, and `@CubismEditor` version annotations across the remaining public hook, mesh, model, file-chooser and PSD interfaces.

### Changed

- `clipmask-viewer` and `project-inspector` dispose their windows through the new teardown API, so their minimum API requirement is now `0.68.1`; other official plugins keep their existing floors. `project-inspector` logs a warning instead of failing disable when the EDT does not respond in time.
- The runtime derives its first-party plugin list from the bundled `packaging/release-plugins.txt` instead of a hand-maintained copy, and fails closed when the manifest is missing or malformed.
- Decoupled Plugin Market publication (`packaging/market-plugins.txt`) from installer bundling (`packaging/release-plugins.txt`), enabling official plugins such as `parameter-lock` to publish independently through the Plugin Directory without installer bloat.
- Moved Plugin Market catalog download, archive verification, and staging disk operations completely off the Swing Event Dispatch Thread (EDT) onto bounded background workers.
- Bounded asynchronous file logging writes and added session log rotation to protect high-frequency logging from memory bloat.
- Unified the layout, naming and tooltips of the performance settings.
- Widened reviewed host support: protected export hooks now cover Cubism 5.1.00 and later, and control-appearance and deformer-source profiles cover every reviewed release from 5.0.00.
- `acp` accepts `mcp` plugin versions in `[0.1.0,1.0.0)`.

### Fixed

- Fixed coordinated plugin updates rejecting valid signed catalogs with long permission or dependency explanations; the client now matches the directory v2 limit of 2,000 Unicode code points.

- Full installations that only contain newer official plugins (`atlas-bitmask-nesting`, `atlas-dalsoo-polygon`, `atlas-folder-layout`, `deformer-batch-rename`, `frame-animation-import`, `parameter-sync`) are no longer misdetected as thin builds by the updater.
- Stabilized the WebDAV backup shutdown test by joining worker threads instead of polling, and made the admission mutation test report whether its mutation hook fired.
- Fixed native incremental callbacks replaying across threads, extended optimization compatibility, and reliably invalidated rebuilt geometries and mirrored selection drag ownership in Cubism.
- Restored canvas viewport capture and hover previews for recently opened files in the Recent Preview plugin.
- Handled UAC cancellation cleanly, bounded elevation wait timers, self-healed stale BAT launcher records, and stripped obsolete GraalVM launcher paths during reinstallation.
- Repaired 3D model import upgrade paths and compacted the import confirmation dialog.
- Hardened parameter-sync cache lifecycle and write suppression, removed the test preview slider, and fixed deformer-batch-rename Korean punctuation and stale preview detection.
- The view context menu and its bootstrap host profiles work across Cubism 5.0.00–5.3.04.
- The Windows installer plugin selection page reads checkbox states correctly when syncing the selection.
- Clicking a `parameter-lock` row label now reaches the row like clicking elsewhere on the row.
- Hardened plugin generation fencing and fatal error propagation.
- Compatibility probing of unreviewed hosts visits slices in a fixed order on every run; previously the order could change between launches.

## [0.67.4] - 2026-10-24

### Added

- One-click folder texture-atlas layout now supports Bitmask and Dalsoo polygon packing, with cross-folder page reuse to fill available space more densely.
- Plugin management displays installed and marketplace plugin counts. A shared progress window centers long-running operations on the editor.
- The SDK adds source outlines, polygon output pages and a reusable progress dialog. Existing texture-atlas constructor signatures remain available; record reflection, equality and string representations include the new components, and the former canonical constructors no longer expose parameter-name metadata.

### Changed

- `atlas-folder-layout`, `atlas-bitmask-nesting`, `atlas-dalsoo-polygon` and `psd-clip-mask-import` now require API `0.67.4` because they consume the new SDK. Other official plugins retain their previous minimum.

### Fixed

- One-click layout automatically creates a texture atlas for a newly imported PSD and generates its textures immediately, without native initial placement or a separate confirmation in the atlas editor.
- Clipped source outlines and exact single-polygon placement prevent false Bitmask size errors near the 4096-pixel page limit. Packing failures now distinguish oversized images from unsuccessful placement and report useful dimensions.
- Atlas layout dialogs no longer overlap, and launching a model preserves its file arguments.
- Windows installers use Turboism branding and hide the elevated configuration console.
- Simplified folder-layout and clipping-mask windows and unified PSD import progress presentation.

## [0.67.2] - 2026-10-23

### Added

- Added a plugin author guide covering lifecycle, threading, permissions, settings, storage, events and testing; clarified the pre-stable `@Incubating` policy.
- `SettingsControl` gained the `FilePath` variant; plugin authors must add a case to exhaustive switches over `SettingsControl` when recompiling.
- The texture-atlas SDK now supports per-page sizes, packing failure diagnostics and planner negotiation.

### Fixed

- Plugin management now labels SDK API compatibility ranges and displays declared exact Cubism versions separately for available, full and partial functionality. Missing or invalid declarations remain undeclared.
- README synchronization no longer raises every plugin's API floor on a framework patch release; each official plugin's minimum API records the SDK it actually uses.
- Derived full-functionality declarations now include SDK and endpoint version restrictions. Plugin READMEs name the reviewed range and full-functionality range, and remove stale pre-publication installation instructions.
- An interrupt that arrives while a task is starting on the Swing event thread now triggers the same abandonment compensation as an interrupt during execution.

### Changed

- `external-psd-edit`, `atlas-bitmask-nesting`, `atlas-folder-layout` and `atlas-maxrects-bssf` now require API `0.67.2`, because they use the SDK additions above. Other official plugins keep their previous minimum.

## [0.67.1] - 2026-10-20

### Fixed

- Release API monitoring now validates the standard EXE and portable ZIP pair, preventing false alarms caused by the retired four-download layout while still rejecting missing, duplicate or legacy assets.

### Changed

- Windows workspace validation now retries transient unavailable states within one readiness deadline, retries unchanged layout perturbations, and reselects the custom workspace before updating or resetting its default. This improves validation reliability; no new Windows host matrix run is claimed.

## [0.67.0] - 2026-10-19

### Added

- Multi-version Cubism Editor support across all 20 reviewed versions (5.0.00–5.3.04): 129 of 143 capabilities
  are admitted on every version; coverage is 100% on 5.3.x, 97.9% on 5.2.x, up to 95.1% on 5.1.x and 90.2% on
  5.0.x. Patch lines are monotonic, and every exclusion is an evidence-backed boundary in
  `compatibility/cubism/version-boundaries.json` (for example, 5.0.x has no auto-backup or protected export,
  the edit protocol starts at 5.1.02, and the animation timeline and selection brush start at 5.2.00).
  Capability and plugin matrices are published in four languages under `compatibility/cubism/`.
- Every first-party plugin JAR ships a derived `META-INF/turboism/cubism-versions.json` descriptor declaring
  its exact supported Editor versions generated from reviewed capability requirements. The SDK `@CubismEditor`
  annotation contract is established: a bare annotation without arguments declares availability across all 20
  reviewed versions, while explicit attributes define constrained subsets.
- First-party plugins widened: `parameter`, `recent-preview` and `warp-deformer-alt-symmetry` are fully
  functional on all 20 versions; `mesh-edit-mirror-axis-enhance`, `selection-brush` and `mcp` (including
  texture writes and transactions) run on all 20 versions with documented partial features; `command-palette`,
  `protected-export` and WebDAV auto-backup require 5.1.00 or later.
- Host validation automatically handles Cubism startup dialogs (PRO trial selection and confirmation, update
  notices, Home news, the newer-project warning and the 5.0.x JavaFX announcement). Its 56 tasks derive their
  versions from the compatibility matrix, and the probes cover all 20 reviewed versions.
- 3D Model Import plugin (`dev.turboism.plugin.model-import-3d`): native 3D model import supporting static
  opaque GLB, glTF, OBJ/MTL, and model ZIP archives with PNG/JPEG textures, full 360-degree XYZ rotation, and
  bounded geometry optimization committing through a single undoable authoring transaction.
- Turboism ACP plugin (`dev.turboism.plugin.acp`): connects user-installed ACP-compatible AI agents (Claude
  Agent ACP, Codex ACP, Pi, Gemini CLI, OpenCode, Antigravity, Devin CLI, or custom executables) to the
  authenticated Turboism MCP server, featuring executable detection on PATH, durable session persistence, and
  a credential-free stdio-to-HTTP MCP attachment bridge.
- Animation workspace support in the SDK and runtime: plugins can enumerate animation documents, project
  timelines, tracks, attributes, and keyframes; activate and rename scenes; seek playback; apply batched
  keyframe edits and curve types; and record evaluated values. A pure-SDK `Motion3Validator` reports structural
  issues in motion3 data. The animation workspace is available on Cubism 5.2.00–5.3.04.
- History Panel plugin (`dev.turboism.plugin.historypanel`): Photoshop-style docked history panel projecting
  the active document's native Undo history with snapshot-bound click-to-jump Undo/Redo navigation.
- Recent Preview plugin (`dev.turboism.plugin.recent-preview`): captures bounded viewport preview thumbnails
  for recently opened project files and contributes them to the host Recent Files hover bridge with
  memory-bounded caching.
- Texture Atlas packing plugins: MaxRects-BSSF auto-layout plugin (`dev.turboism.plugin.texture-atlas`), Dalsoo
  polygon packing plugin (`dev.turboism.plugin.texture-atlas-dalsoo`), and texture-atlas statistics; runtime
  tile-bbox processing and output cache reuse cutting editor open and export times.
- Selection Brush plugin (`dev.turboism.plugin.selection-brush`): modeling surface selection brush tool
  supporting weighted point selection.
- Warp Deformer Alt Symmetry plugin (`dev.turboism.plugin.warp-deformer-alt-symmetry`): Alt vertical and
  Alt+Shift horizontal symmetric dragging of warp deformer control points on all reviewed versions.
- Keybindings window and runtime dispatcher: customizable shortcut mapping in the Turboism menu,
  intercepting host key events to trigger plugin actions and rebind native shortcuts with conflict detection
  and persistent storage in `state/runtime/keybindings.properties`.
- Public SDK distribution: each release ships `turboism-sdk-<version>.jar` and SHA-256 sidecar as a
  standalone developer asset, with local Maven coordinates via `publishToMavenLocal` and a standalone project
  template in `templates/plugin-template`.
- Typed plugin service lookup via `PluginContext.services()` and `PluginServiceDirectory`.
- Process-wide window icon customization via `TurboismWindowFactory.installWindowIcon`.
- Performance settings tab controls for Cubism ZGC launch and automatic backup suspension during editing.
- Version-adaptation gates in `devCheck`: patch-line monotonicity, the literal version-set registry, the SDK
  `@CubismEditor` annotation baseline and host-validation task versions. The rules are documented in
  `CONTRIBUTING.md`.
- Test assets: small self-made GLB models in `test-assets/model-import-3d/`, and a versioned test corpus
  (`test-assets/corpus.json`, `scripts/test_corpus.py fetch|verify`) whose large CC0-1.0 texture-atlas
  CMO3/PSD set is published as a GitHub Release asset. Remote hygiene rejects committed `.cmo3`, `.can3`,
  `.psd` and `.moc3` files.
- Each release declares its supported Cubism Editor versions in its metadata; the download site shows them per
  channel and links to the new compatibility page (https://turboism.dev/docs/use/compatibility).
- Plugin developers can start from the standalone template repository `turboism/turboism-plugin-template`: its
  setup script fetches and verifies the SDK and the new `turboism-event-processor-<version>.jar` release asset
  (needed for `@SubscribeEvent`), renames the scaffold and writes the Cubism version declaration.
- In-Cubism Plugin Market (Turboism → Plugin Market…): browse, install, update and uninstall plugins from the
  signed Plugin Directory. Plugins declaring `lifecycle.hotReload` apply immediately; others apply after
  restarting Cubism. First-party plugins update automatically in the background and can be opted out in
  settings. The web market at https://turboism.dev/plugins shows each plugin's README and supports filtering.
- The Cubism menu is now named "Turboism" and gains a dedicated Plugin Settings window.
- Releases provide a Windows EXE installer (`TurboismInstaller-<v>.exe`) and a portable ZIP (`turboism-<v>.zip`). Both include every bundled first-party plugin and the complete offline GraalJS engine. GraalVM runtime installation remains separate. Existing installations can upgrade through the installer. The Java installer is no longer published.

### Changed

- SDK contract convergence with exact baseline v21 (v2–v20 kept as historical audits); affected plugins must
  migrate:
  - Deprecated per-service `PluginContext` getters are removed; use `ctx.services().find(...)` or
    `require(...)`.
  - The parameter query read plane is replaced by `ParameterAppearance` and
    `cubism().model().active().parameters().all()`.
  - The legacy command queue and `TransactionManager` are replaced by authoring transactions and
    `Parameter.setValue`, `StrictJson` by `dev.turboism.sdk.json.Json`, and auto-backup paths by
    `BackupArtifactHandle`.
  - `PermissionIds` is the single source of permission identifiers.
  - Public `dev.turboism.sdk.cubism` APIs carry `@CubismEditor` version declarations, and the art-mesh,
    render, MOC and interpolation APIs join the reviewed surface.
- The built-in core plugin is folded into the runtime as the framework shell (`dev.turboism.shell`),
  removing the separate plugin JAR while retaining config, task, and log attribution.
- Managed launches run Cubism on ZGC (`-XX:+UseZGC`) by default, eliminating second-scale G1 GC pauses and
  reducing steady-state RSS.
- Parameter CSV batch imports execute in a single authoring transaction instead of committing per write,
  reducing structure rebuilds by 89% and median write latency by 75%.
- Startup suppression (skip update check, splash screen, and info dialogs) is now enabled by default.
- Host hooks are declared in `META-INF/turboism/hooks` and scanned via `HookContributor`, replacing manual
  agent wiring while preserving fail-closed admission.
- Semantic event types relocated to `dev.turboism.sdk.cubism.event`.
- The plugin Turboism API now follows the framework base version (including beta/nightly builds). Plugin SDK API ranges start at `0.67.0` and end before `1.0.0`; legacy `[0.1.0,0.2.0)` plugins are rejected with the actual runtime API version. Runtime metadata records implementation and API versions; the reviewed SDK JAR is unchanged.
- The Windows installer now pre-selects official Cubism BAT integration, matching the legacy
  auto-start behavior: backing up and modifying the selected `CubismEditor5.bat` launchers is
  on by default, so existing Cubism shortcuts, file associations and other entry points load
  Turboism without going through the managed launcher. The option can still be unchecked on the
  launch-options page, stays hash-guarded and idempotent, and is restored on uninstall. Silent
  installs apply it as well; only the integration step elevates through UAC.

### Removed

- Completely removed the managed fx runtime: no bundled agent binaries, credential stores, or OpenAI gateway
  adapters; the development-only `turboism-with-fx` plugin id is retired.
- Removed `ParameterQueryService`, `ParameterSummary`, `ParameterBounds`, and `PluginContext.parameterQuery()`
  from the SDK.
- Removed deprecated per-service `PluginContext` convenience accessors, `availableServices()`, and the legacy
  `cubism.transaction` queue types.

### Fixed

- ACP-attached agents can use Turboism MCP write tools over a precompiled stdio bridge without requiring a
  compiler on the host JRE, and sessions auto-reconnect on MCP endpoint changes.
- `ClassPinTable.load` falls back to the system class loader when bootstrap agent classes have no defining loader.
- Enforced strict plugin scope lifecycle and permission checks across animation, clip mask, PSD, texture
  atlas, and physics services, invalidating access upon plugin scope disposal.
- Animation time scaling applies consistent affine transforms to Bézier control handles.
- Bounded memory growth: FIFO eviction on overlay button tables, weak caching for editor binding identities,
  and live-entry pruning for recent previews and palette walkers.
- Texture atlas cache reuse falls back to the rebuild path when input digests cannot be computed.
- `Motion3Validator` validates numeric ranges before narrowing segment identifiers.
- Managed Graal installer reconciles orphan activation markers left by interrupted installations.
- Document switching publishes newly bound models immediately, preventing evaluated reads from pinning
  stale models.
- Canvas context menu no longer receives extraneous workspace-level plugin injections.

### Security

- The MCP loopback server requires `Authorization: Bearer` token authentication for mutating `tools/call`
  requests and session lifecycle, backed by an owner-only persisted token and stdio bridge.
- Scope-isolated disposal guarantees and atomic hook unregistration prevent cross-session resource leaks and
  post-disposal operations.

## [0.44.0] - 2026-09-11

### Added

- Turboism now checks for stable updates against the deployed release API
  (`api.turboism.dev/v1/releases/stable.json`). The comparison uses the authoritative build number
  embedded in the installed package, so a lower build is never offered as an update and an equal build
  number with a different version is treated as an identity conflict rather than an update.
  Installations that predate build numbers keep comparing by version only and are never assigned an
  invented number.
- An available update is presented as a native Cubism hint over the drawing area, the same surface the
  host uses for its own lower-right messages, instead of an entry in the Turboism docked panel. The
  hint is keyed, so a newer offered build replaces the previous text, and it clears itself as soon as
  the update is no longer offered. Clicking it opens the fixed first-party download page; no URL from
  the release feed is opened or installed, and no installer is downloaded or executed automatically.
- The update checker is non-blocking and runs at most once per 24 hours, with a manual check that is
  always available. Automatic checks have their own persistent toggle in the Startup settings tab
  and are independent of Cubism's own update suppression.
- Plugins can show native Cubism hints over the drawing area through
  `UiHostCapabilityService.notifyCanvasHint`, `notifyDismissibleCanvasHint` and `showCanvasHintWhile`,
  with `CanvasHintNotification`, `CanvasHintHandle`, `CanvasHintPosition` and `ConditionalCanvasHint`.
  A plugin needs the new `turboism.ui.canvas.hint` permission to show one.
  The capability is version-routed through the verified 5.2.03, 5.3.02 and 5.3.03 host routes and
  reports itself unavailable on a host where the route cannot be resolved rather than approximating
  it. See the historical SDK v10 review record (archived; previously `sdk/api-contracts/sdk-api-v10-review.md`); this revision is purely
  additive and requires no plugin migration.
- Published release notes now carry reviewed Korean text as well as Simplified Chinese and Japanese.
  Release documents expose it as `notesByLanguage`, English remains the fallback the website shows
  when a translation is missing, and Nightly headings and warnings are translated in all four
  languages while raw commit subjects stay in their original language, explicitly labeled.

### Changed

- The reviewed SDK exact baseline is now v10, pinned to the canvas-hint commit. The revision adds 42
  API records and removes or changes none; v9 and v8 remain historical exact audits that every
  release still runs.
- The WebDAV backup plugin is renamed from `backup` to `webdav-backup`: its Gradle module and Java
  package are `webdav-backup`/`dev.turboism.plugin.webdavbackup`, its installer artifact is
  `plugins/webdav-backup.jar` (previously `plugins/backup.jar`), its plugin id is
  `dev.turboism.plugin.webdav` (previously `dev.turboism.plugin.backup`), and its menu entry is now
  localized. Stored endpoint settings in `backup/webdav.cfg` are unaffected.
- A `release-notes/<version>.json` file that names a language outside the reviewed matrix now fails
  the release instead of silently dropping it, so a typo cannot ship a release with a missing
  translation.

### Fixed

- The release API keeps serving the last verified release snapshot while GitHub is unreachable instead
  of answering every channel with "unavailable". A snapshot stays usable for up to 24 hours, a
  transient failure of one channel no longer discards that channel's previously verified data, and a
  failed refresh preserves the previous snapshot. Publication still notifies the API immediately, and a
  new scheduled monitor reports confirmed, deduplicated incidents.
- The Windows installer provisions the managed Graal runtime without requiring a pre-installed Java:
  it downloads and validates the archive directly, initializes the complete runtime configuration for
  a standalone install, and its Graal page no longer claims an obsolete Java prerequisite. The
  provisioning path is verified on Windows PowerShell 5.1 and 7.
- Upgrading an existing install no longer leaves two WebDAV plugin entries behind. Both installers
  remove the stale pre-rename JAR from `plugins/` by its embedded plugin id (so any filename is
  covered) during a managed upgrade, and the old id `dev.turboism.plugin.backup` joined the
  retired/superseded boundary: the runtime refuses to load it, plugin management does not list it,
  and `config.json` `disabledPlugins` no longer keeps it. The pre-rename WebDAV settings dialog also
  localizes every label, button, tooltip and status message instead of always showing Chinese.

## [0.43.11] - 2026-09-11

### Added

- The installer now offers an explicit language selection instead of relying on the host locale alone,
  and Korean joins English, Simplified Chinese, and Japanese. The NSIS wizard shows the standard
  language dialog before the welcome page and keeps every locale listed regardless of the host
  language; the IzPack installer ships the `kor` langpack, its licence resource, and the modal langpack
  selector. The chosen installer language stays installer-scoped and is never written to `config.json`.
- `GET /v1/downloads/<version>.json` reports per-release download request starts. Official mirror
  starts are added to GitHub's binary `download_count`, and the response carries one `assets` row per
  binary with its name, key, SHA-256, official, GitHub, and total values that reconcile with the release
  total. Checksum sidecars, HEAD/304, failed requests, nonzero resume ranges, and verification-prefixed
  traffic are excluded, and an unknown source stays `null` instead of printing a fabricated zero.
- Stable, Beta, and Nightly releases now carry reviewed Simplified Chinese and Japanese notes
  (`notesByLanguage`) with English as the fallback, and the website selects the language locally. A
  translation whose digest no longer matches the exact English section is rejected instead of reused.
  Nightly freezes its published, ancestral baseline and the real commit subjects while the candidate is
  prepared, so commits landing afterwards cannot change what an already-built candidate says.
- Reviewed translations also enrich historical releases without rewriting them: 0.43.10 and
  0.43.10-0.nightly.3 receive display supplements bound to their exact release ID, source revision, and
  original visible body, leaving their public Release bodies, tags, receipts, files, and build numbers
  untouched.
- Framework message catalogs are now held to the same locale matrix as the official plugins by
  `verifyFrameworkCatalogs`. Plugins already fail loudly on an incomplete catalog set; the framework
  resolves its chrome through `ResourceBundle`, where a missing catalog degraded silently to English.
  The new gate also rejects a framework module shipping catalogs outside the verified roots.

### Changed

- Beta and Nightly candidates record their frozen notes context (`schemaVersion: 2`), and promotion
  binds Stable notes to the exact `CHANGELOG.md` section plus the reviewed translation digest. A
  candidate whose `CHANGELOG.md`, `release-notes/`, or notes module changed after checkout now fails
  closed instead of publishing notes that were never reviewed.
- The Java uninstaller defaults to keeping `config.json`, matching the NSIS uninstaller, and headless or
  console runs without the property keep it as well.
- The reviewed SDK v9 exact anchor moved to the host-locale fix so the SDK contract keeps the applied
  language instead of the launcher's DISPLAY locale. The canonical API dump is unchanged; only the
  bytes of `UiHostCapabilityService.hostLocale()`'s default body moved, and the v2–v8 historical
  anchors remain as audited.

### Fixed

- Plugin UI language now follows the language chosen in Cubism Editor's File → Environment Settings →
  General → Language. The launcher's `-Duser.language` only selects the build's language version and
  never changes at runtime, so it is no longer treated as the host language. Because Cubism applies the
  saved setting to the process default locale after this runtime attaches, the effective locale is
  re-resolved once the verified host is ACTIVE; an explicit `-Dturboism.locale` or `config.json` locale
  still outranks the host.
- The framework's own `ResourceBundle` catalogs now carry the complete zh-Hans/zh-Hant/en/ja/ko
  matrix. `dev.turboism.ui.panel` was missing `messages_en.properties` and
  `messages_zh_Hans.properties`, so a Simplified Chinese host silently fell through to the legacy
  script-less `messages_zh.properties`. That catalog is kept as an optional compatibility alias, but
  it can no longer stand in for the script-suffixed one.
- Toolbar icons are loaded through the display-scale variants a plugin ships (125/150/175/200%) and
  resolved as one multi-resolution icon, so the installer entry is no longer drawn from a single
  unscaled bitmap on high-DPI displays.
- The Korean branch of the Java uninstaller's confirmation dialog is localized instead of falling back
  to English text, and the four README templates now describe the uninstaller's keep-by-default
  `config.json` checkbox instead of a delete-by-default one.

## [0.43.10] - 2026-09-09

### Added

- Current-page texture-atlas packing with an explicit scale contract and guarded native packing integration.
- Captured semantic history timeline with stable navigation and a configurable core toolbar icon.
- Independent release API, GitHub release synchronization, verified streaming mirrors, and globally allocated product build identities.

### Changed

- Adopted the reviewed SDK v9 exact release baseline and demoted v8 to a historical audit. The anchor adds one presentation field: `CubismOperationEvent` gained an optional `label` so an observed native Cubism Editor edit can carry the localizable native edit name. The component is appended after `subjectId` and is explicitly not an identity. **Plugin API migration may be required:** a plugin that constructs `CubismOperationEvent` directly must pass the new fifth component; see the historical SDK v9 review record (archived; previously `sdk/api-contracts/sdk-api-v9-review.md`).
- Adopted the reviewed SDK v8 exact release baseline and demoted v7 to a historical audit. The anchor captures the captured-semantic-timeline and UI surface that the v7 gate never recorded plus four new `CubismOperation` identities for native editor edits (`SET_HIERARCHY_PARENT`, `DETACH_HIERARCHY_PARENT`, `MOVE_DRAWABLE`, `SET_DRAWABLE_COLOR`, appended so no existing constant ordinal moves). **Plugin API migration may be required:** the `HistoryEntry`, `RuntimeSettings` and `PanelView.Toggle` constructors changed; see the historical SDK v8 review record (archived; previously `sdk/api-contracts/sdk-api-v8-review.md`).
- Split product releases into read-only candidate builds and explicit protected GitHub promotion. Failed candidate attempts reuse the intended version; only promotion creates the official annotated tag and publishes the verified bytes without rebuilding.
- Adopted the reviewed SDK v8 current-page texture layout contract.
- Added four-language project and installation documentation and task-contained local host validation supervision.

### Fixed

- Hardened the multi-version Scene palette bridge, added exact Cubism 5.3.03 routing, and preserved unified palette cleanup.
- Matched the core toolbar image to the host home icon size.
- Hardened host validation environment handling and rejection of malformed outcomes.

## [0.43.9] - 2026-09-06

This release supersedes the unpublished 0.43.4–0.43.8 candidates.

### Added

- Synchronous authoring transactions, grouped Glue writes, stable history entry/transaction identity, expanded typed MCP read/write operations, direct plugin installation from JAR files, and restored bounding-box overlay controls.

### Changed

- Adopted the reviewed SDK v7 exact release baseline while preserving v2–v6 historical baselines. **Plugin API migration may be required:** `McpHttpConnection` now takes endpoint/protocol only and no longer exposes `authorization()`; `HistoryEntry` carries additional identity fields; exception enum ordinals changed. See the historical SDK v7 review record (archived; previously `sdk/api-contracts/sdk-api-v7-review.md`).
- Unified palette toolbar/filter contributions and reduced repeated model and history scans.
- The local loopback MCP server operates without bearer authentication.
- Release packages exclude managed fx runtime bytes and the development-only Turboism with fx plugin.

### Fixed

- Stabilized snapshot-race and asynchronous plugin-disable regression tests, corrected bounding-box draft metadata, and separated native Java installer Full payload testing from Windows policy coverage without weakening production validation.
- Included installer configuration validation before payload changes, parameter batch-transfer row layout fixes, SDK interface proxy coverage, Cubism 5.3.03 texture-atlas auto-layout hook selection, and MCP/runtime transaction and lifecycle fixes.

## [0.43.8] - 2026-09-06

This release supersedes the unpublished 0.43.4–0.43.7 candidates.

### Added

- Synchronous authoring transactions, grouped Glue writes, expanded typed MCP read/write operations, direct plugin installation from JAR files, and restored bounding-box overlay controls.

### Changed

- Unified palette toolbar/filter contributions and reduced repeated model and history scans.
- The local loopback MCP server operates without bearer authentication.
- Release packages exclude managed fx runtime bytes and the development-only Turboism with fx plugin.

### Fixed

- Corrected release verification: deterministic snapshot-race and asynchronous plugin-disable tests, schema-compliant bounding-box draft metadata, and native-OS Java installer Full payload testing with separate Windows policy coverage. No production validation, lifecycle behavior, or host selectors were changed by these verification fixes.
- Included installer configuration validation before payload changes, parameter batch-transfer row layout fixes, SDK interface proxy coverage, Cubism 5.3.03 texture-atlas auto-layout hook selection, and MCP/runtime transaction and lifecycle fixes.

## [0.43.7] - 2026-09-06

This release supersedes the unpublished 0.43.4–0.43.6 candidates.

### Added

- Synchronous authoring transactions, grouped Glue writes, expanded typed MCP read/write operations, direct plugin installation from JAR files, and restored bounding-box overlay controls.

### Changed

- Unified palette toolbar/filter contributions and reduced repeated model and history scans.
- The local loopback MCP server operates without bearer authentication.
- Release packages exclude managed fx runtime bytes and the development-only Turboism with fx plugin.

### Fixed

- Corrected the Cubism 5.3.03 bounding-box draft mapping metadata to conform to the existing schema; selectors and verification records are unchanged, and the draft remains unverified.
- Made snapshot-race and asynchronous plugin-disable regression tests deterministic without changing production validation or lifecycle behavior.
- Included installer configuration validation before payload changes, parameter batch-transfer row layout fixes, SDK interface proxy coverage, Cubism 5.3.03 texture-atlas auto-layout hook selection, and MCP/runtime transaction and lifecycle fixes.

## [0.43.6] - 2026-09-06

This release supersedes the unpublished 0.43.4 and 0.43.5 candidates.

### Added

- Synchronous authoring transaction scopes, grouped Glue writes, expanded typed MCP read/write operations, direct plugin installation from JAR files, and restored bounding-box overlay controls.

### Changed

- Unified palette toolbar and filter contributions with production host lifecycle handling and reduced repeated model and history scans.
- The local loopback MCP server operates without bearer authentication.
- Release packages no longer include managed fx runtime bytes or the development-only Turboism with fx plugin.

### Fixed

- Stabilized release regression coverage: snapshot-copy races explicitly cover changed and preserved timestamps, and repeated plugin-disable tests await terminal lifecycle completion rather than callback entry. Production validation and lifecycle behavior are unchanged by these test fixes.
- Included installer configuration validation before payload changes, parameter batch-transfer row layout fixes, SDK interface proxy coverage, Cubism 5.3.03 texture-atlas auto-layout hook selection, and MCP/runtime transaction and lifecycle fixes.

## [0.43.5] - 2026-09-06

This release supersedes the unpublished 0.43.4 candidate and includes its changes below.

### Added

- Added synchronous authoring transaction scopes, grouped Glue writes, expanded typed MCP read/write operations, direct plugin installation from JAR files, and restored bounding-box overlay controls.

### Changed

- Unified palette toolbar and filter contributions with production host lifecycle handling and reduced repeated model and history scans.
- Changed the local loopback MCP server to operate without bearer authentication.
- Removed managed fx runtime bytes and the development-only Turboism with fx plugin from all release packages.

### Fixed

- Made the snapshot-copy ABA regression tests independent of filesystem timestamp resolution, covering both observable file changes and corrupt snapshots with unchanged timestamps without weakening production validation.
- Included installer configuration validation before payload changes, parameter batch-transfer row layout fixes, SDK interface proxy coverage, Cubism 5.3.03 texture-atlas auto-layout hook selection, and MCP/runtime transaction and lifecycle fixes.

## [0.43.4] - 2026-09-06

### Added

- Added synchronous authoring transaction scopes, including grouped Glue writes, and expanded typed MCP read/write operations.
- Added direct plugin installation from JAR files and restored bounding-box overlay controls.

### Changed

- Unified palette toolbar and filter contributions with production host lifecycle handling.
- Changed the local loopback MCP server to operate without bearer authentication.
- Reduced repeated model and history scans in runtime hot paths.

### Fixed

- Made Windows and Java installers validate or migrate `config.json` before payload mutation, require an integer schema token and runtime-valid v1 values, and apply upgrade plugin selections without overwriting unrelated settings.
- Removed the managed fx runtime payload from every release channel and documented that the development-only Turboism with fx plugin ships in no release package; made the optional Windows fx resolver test skip safely when its private fixture path is absent.
- Fixed overlapping parameter batch-transfer binding rows, SDK interface proxy coverage, and Cubism 5.3.03 texture-atlas auto-layout hook selection.
- Addressed MCP and runtime review findings around transaction outcomes and lifecycle handling.

## [0.43.3] - 2026-09-03

### Added

- Added a managed Windows x64 fx v0.0.5 product payload to Full installers and archives, verified by exact size and SHA-256 before launch; Windows product repair or reinstall restores it because upstream provides no Windows repair archive.
- Added the localized “For you, a bouquet” dedication to the Core About window beneath the Turboism title.
- Added the complete Simplified-Chinese-authoritative Turboism End User Runtime Declaration v2.0 at the repository root and in public installers, with four separate required acknowledgements for project identity, lawful Cubism authorization, user-content backups, and as-is operation.
- Added concise startup phase-duration diagnostics for configuration, services, host adapters, plugin loading, and final reporting.
- Added a Turboism MCP Connection window that shows the current local MCP address, its bearer token, explicit copy actions, and a bounded process-local connection and request history that never records bearer values or MCP session identifiers.
- Added a stable default MCP port `43123`, with `turboism.mcp.port=0` still selecting an ephemeral port, plus verified Claude Code, Visual Studio Code, and Codex CLI configuration examples.
- Added a direct **Turboism → fx Settings** menu entry so the runtime path, fx-owned shell, and provider setup are reachable before any MCP or ACP connection exists.
- Added saved fx provider profiles with modal add, edit, remove, and select dialogs: the fx-owned Vercel, Codex, and Grok built-ins launch their exact fx login commands, and custom OpenAI-compatible or self-hosted endpoints are served by a Turboism-owned loopback adapter.
- Added best-effort `/v1/models` discovery plus a modal manual model-ID dialog for custom provider profiles.
- Added persistent custom-provider API-key storage so a key is entered once: protected with Windows DPAPI for the current user where that succeeds, and otherwise written to `auth.json` in the plugin's own configuration directory.
- Added deterministic Windows installer payload handling that skips unchanged JARs and the fx product payload by SHA-256 and no longer shows an empty finish page.
- Added PSD Clip Mask Import progress reporting and prevented re-entry while an import is running.
- Added persistent installer-launcher and managed subprocess diagnostics and made MCP parameter and model write outcomes, explicit binding presence, and committed creates retry-safe and correlated into runtime diagnostics.

### Changed

- Made the Core About window display the framework version generated from the authoritative Gradle release version.
- Corrected the release-plugin allowlist to publish the History Panel and PSD Clip Mask Import business plugins while keeping development shells, demos, and legacy placeholders out of public installers and archives.
- Enlarged the Windows installer and made the manual configurator resizable and maximizable; installation now discovers exact supported Cubism Editor installations (5.2.03, 5.3.02, and 5.3.03), selects every compatible installation found, and applies the chosen Turboism-shortcut and hash-guarded official-BAT controls headlessly without opening the configurator.
- Made optional managed GraalVM installation failures or cancellation visible and logged without aborting the remaining Turboism installation.
- Defined ordinary bottom-status notifications as a latest-message slot and recorded every status invocation through the calling plugin's scoped Turboism logger; compact resident metrics retain independent keyed slots.
- Clarified in every official UI Theme locale that Cubism Editor should be restarted after applying a theme to ensure it is rendered correctly.
- Documented that the Windows fx candidate admits only Turboism's exact authenticated numeric-loopback HTTP MCP server and does not claim durable-session, native-tool, general networking, process, or persistence parity with official Linux/macOS fx assets.
- Made Clip Mask Viewer show a localized loading state immediately and move detached relationship indexing, counts, analysis, and graph projection off the Cubism host thread, with cancellation and stale-result guards.
- Documented that fx v0.0.5 has no Claude subscription login and that a Claude Pro/Max or Claude Code subscription is not an Anthropic API credential, so no such provider profile is offered; the custom adapter implements OpenAI Chat Completions only.
- Documented that fx's Gateway reasoning level is deliberately not forwarded to OpenAI-compatible endpoints instead of being translated into a guessed `reasoning_effort`.
- Made fx Agent windows connect automatically without requiring a provider, model, or compatibility selection; missing provider/model setup is now reported only when the user sends a prompt.
- Made custom-provider default models optional and made **Use** reconnect the selected profile immediately.

### Fixed

- Fixed MCP tool writes racing host model operations by keeping model object creation consistent with the Cubism runtime and separating runtime diagnostics resources from connection state.
- Fixed MCP writes not surviving retries, parameter bindings and committed creates being misreported, and invalid runtime requests being recorded unsafely; write warnings are now correlated with runtime diagnostics and applied schemas align with the binding runtime.
- Fixed PSD Clip Mask Import comparing model ids across namespaces, which could misfire on equal ids from different scenes; id comparison now stays within one namespace and imports report progress without re-entry.
- Fixed the Windows installer finish page appearing empty after the payload SHA-256 work, and kept installer-launcher diagnostics draining concurrent labelled stdout/stderr reliably.
- Fixed the Windows uninstaller configuration-retention checkbox being attached to the outer wizard window, which prevented reliable interaction and could make the confirmation page sluggish.
- Changed the uninstall option to the unambiguous, default-enabled “Keep config.json” behavior; configuration is deleted only when the user clears it.
- Restored History snapshot availability on Cubism Editor 5.2.03 while preserving exact-version SDK admission.
- Restored Windows MCP startup when Java exposes a usable ACL view or the existing per-user Windows path and reparse checks, without logging bearer values, endpoints, or private connection-file paths.
- Added persistent configurator and managed-GraalVM subprocess diagnostics, including concurrent labelled stdout and stderr draining, so failed BAT integration and optional runtime setup are actionable.
- Stopped plugin activation from creating empty per-plugin config, data, and cache directories; storage now creates only the directory needed by the first real operation, plugin logs use the shared runtime log, and the obsolete `palette-filter-attach.tsv` diagnostic is no longer produced.
- Removed the unsupported reflective outside-canvas repaint attempt; theme changes now use the reliable restart-required behavior confirmed on Cubism Editor 5.2.03 and 5.3.02.
- Fixed the fx Settings window requiring an established connection before the fx shell could be opened, which made provider and model setup unreachable on a fresh installation.
- Fixed the custom-endpoint adapter rejecting the reasoning field fx sends on every request, ignoring the `ai-language-model-id` request header, and requiring an API key for unauthenticated self-hosted endpoints.
- Fixed custom profiles inheriting an unrelated Codex or Grok selection from the user's normal fx home by launching adapted connections with a plugin-owned Gateway-only fx home and an optional direct `--model` argument.
- Fixed prompt text being cleared before Turboism could report that no usable provider or model was selected.
- Replaced the restricted Windows fx payload that rejected ACP MCP servers with an independently reproducible build limited to Turboism's exact authenticated numeric-loopback HTTP MCP server.
- Fixed managed Windows launches reparsing path-bearing Turboism JVM options as standalone `cmd.exe` commands; options are now inserted as quoted arguments in an ephemeral Cubism BAT while inherited Java option variables and stale Turboism integration blocks are excluded from the child process.

## [0.43.2] - 2026-08-29

### Fixed

- Fixed Turboism runtime startup aborting before Core plugin UI registration when Cubism's bundled JVM does not expose the optional `java.net.http` module; managed GraalVM controls now fail closed without disabling menus, toolbar entries, or panels.
- Extended the managed GraalVM whole-download deadline from 20 minutes to 4 hours so slow but continuously progressing Windows downloads are not terminated prematurely.

## [0.43.1] - 2026-08-29

### Changed

- Clarified the Windows configurator's independent-shortcut and shortcut-takeover modes, kept official Cubism BAT files unmodified in both modes, generated managed `.lnk` filenames without spaces, and added an install-finish option to open the Turboism directory.
- Added persistent managed-GraalVM installation progress and diagnostics at `logs/installer/managed-graal-install.log`.

### Fixed

- Fixed Windows PowerShell launch and managed-GraalVM helpers failing when their case-insensitive `$home` variables collided with PowerShell's read-only `$HOME` automatic variable.
- Fixed managed GraalVM installation rejecting ordinary Windows files and directories because OpenJDK reports a null `BasicFileAttributes.fileKey()` on Windows; Windows now revalidates file type, size, and reparse-point state without requiring the unavailable key.

## [0.43.0] - 2026-08-28

### Added

- Exact-version runtime, SDK availability, authoring, history, lifecycle, and texture-atlas support for Cubism Editor 5.3.03.
- Turboism with fx, including ACP integration, durable-session recovery, and reviewed managed fx runtime payloads for supported Linux and macOS Java-installer packages.

### Changed

- Expanded the GitHub README with the supported Windows host platform, exact Cubism Editor versions, installation choices, current capabilities, and verification guidance.
- Added a regression check that every GitHub Release takes its notes from the matching version section in `CHANGELOG.md`.
- Grouped reusable test support and cross-module integration tests under `testing/`, and moved reviewed SDK API contracts beneath the `sdk/` domain.
- Separated public Cubism compatibility contracts from ignored local Cubism references and host evidence, and moved generated reference reports under `build/reports/`.
- Strengthened repository hygiene so forced additions of local reference, research, AI review evidence, generated-report, and validation-output paths are rejected.
- Split Windows-safe and Java-installer payload staging so managed native fx runtimes are limited to reviewed Linux and macOS Java packages.
- Added deterministic release plans, exact candidate and payload verification, an immutable eight-asset framework contract, and coordinated Plugin Directory and Updates publication sequencing.

### Fixed

- Preserved legacy SDK history implementations while rejecting stale document bindings and retaining native bindings without leaking host object graphs.
- Made parameter-group and binding-batch access scale linearly, preserved every native texture-atlas entry, and bound atlas resolvers and views to one host generation.
- Hardened managed-runtime lifecycle, ACP durable-session replay, installer platform policy, and local JSON parsing, including ASCII-only JSON digits and Unicode escapes.
- Made MCP bearer publication fail closed where owner-only permissions or protected Windows DACL proof cannot be established.
- Verified exact plugin rosters, Windows/Java payload separation, and every release-verifier call site before publication.

### Known limitations

- Windows packages do not contain the managed native fx runtime. MCP-backed Turboism with fx remains unavailable on Windows until a native protected-DACL and reparse-safe bearer-file publication mechanism is available.
- Managed child-process cleanup remains best effort until native Unix process-group and Windows Job Object containment is implemented.
- Published binaries are not code-signed or notarized; verify the accompanying SHA-256 sidecars after downloading.

## [0.42.0] - 2026-08-25

### Added

- Java 17 agent runtime and public plugin SDK for Live2D Cubism Editor.
- Exact-version runtime adapters for Cubism Editor 5.2.03 and 5.3.02.
- Windows NSIS installer, Lite and Full ZIP distributions, and a cross-platform IzPack installer.
- Official first-party plugin bundle with plugin lifecycle, permission, configuration, localization, task, event, action, menu, toolbar, workspace, and Cubism integration services.
- Plugin package inspection and Plugin Directory integration with deterministic release metadata.
- SHA-256 sidecars for every published installer and archive.

### Changed

- Consolidated public SDK governance into one released API tier with exact Cubism Editor availability annotations.
- Unified runtime event delivery and hardened plugin activation, replacement, teardown, and failure isolation.
- Made release packaging use one shared staged payload and a single reviewed plugin allowlist.

### Fixed

- Stabilized exact-host hooks, public event verification, plugin shutdown, backup continuation fencing, and recent-preview hover thumbnails.
- Hardened package inspection, configuration merging, path handling, report redaction, and supply-chain verification.

### Known limitations

- Windows is the primary Cubism host platform.
- The Java installer is available for macOS and Linux, but macOS Cubism host readiness is not claimed and Linux Cubism hosting is unsupported.
- Published binaries are not code-signed or notarized in this release; verify the accompanying SHA-256 sidecars before installation.

[Unreleased]: https://github.com/turboism/Turboism/compare/v0.70.20...HEAD
[0.70.20]: https://github.com/turboism/Turboism/releases/tag/v0.70.20
[0.70.19-beta.1]: https://github.com/turboism/Turboism/releases/tag/v0.70.19-beta.1
[0.70.18]: https://github.com/turboism/Turboism/releases/tag/v0.70.18-beta.1
[0.70.17]: https://github.com/turboism/Turboism/releases/tag/v0.70.17-beta.3
[0.70.16]: https://github.com/turboism/Turboism/releases/tag/v0.70.16
[0.70.15]: https://github.com/turboism/Turboism/releases/tag/v0.70.15-beta.3
[0.70.14]: https://github.com/turboism/Turboism/releases/tag/v0.70.14-beta.5
[0.70.13]: https://github.com/turboism/Turboism/releases/tag/v0.70.13-beta.1
[0.70.12]: https://github.com/turboism/Turboism/releases/tag/v0.70.12-beta.3
[0.70.11]: https://github.com/turboism/Turboism/releases/tag/v0.70.11-beta.5
[0.70.10]: https://github.com/turboism/Turboism/releases/tag/v0.70.10-beta.2
[0.70.9]: https://github.com/turboism/Turboism/releases/tag/v0.70.9-beta.1
[0.70.8]: https://github.com/turboism/Turboism/releases/tag/v0.70.8-beta.3
[0.70.7]: https://github.com/turboism/Turboism/releases/tag/v0.70.7-beta.7
[0.70.6]: https://github.com/turboism/Turboism/releases/tag/v0.70.6-beta.1
[0.70.5]: https://github.com/turboism/Turboism/releases/tag/v0.70.5-beta.2
[0.70.4]: https://github.com/turboism/Turboism/releases/tag/v0.70.4-beta.9
[0.70.3]: https://github.com/turboism/Turboism/releases/tag/v0.70.3-beta.20
[0.70.2]: https://github.com/turboism/Turboism/releases/tag/v0.70.2
[0.70.1]: https://github.com/turboism/Turboism/releases/tag/v0.70.1
[0.70.0]: https://github.com/turboism/Turboism/releases/tag/v0.70.0-beta.5
[0.68.1]: https://github.com/turboism/Turboism/releases/tag/v0.68.1-beta.11
[0.67.4]: https://github.com/turboism/Turboism/releases/tag/v0.67.4
[0.67.2]: https://github.com/turboism/Turboism/releases/tag/v0.67.2
[0.67.1]: https://github.com/turboism/Turboism/releases/tag/v0.67.1
[0.67.0]: https://github.com/turboism/Turboism/releases/tag/v0.67.0
[0.44.0]: https://github.com/turboism/Turboism/releases/tag/v0.44.0
[0.43.11]: https://github.com/turboism/Turboism/releases/tag/v0.43.11
[0.43.10]: https://github.com/turboism/Turboism/releases/tag/v0.43.10
[0.43.9]: https://github.com/turboism/Turboism/releases/tag/v0.43.9
[0.43.8]: https://github.com/turboism/Turboism/releases/tag/v0.43.8
[0.43.7]: https://github.com/turboism/Turboism/releases/tag/v0.43.7
[0.43.6]: https://github.com/turboism/Turboism/releases/tag/v0.43.6
[0.43.5]: https://github.com/turboism/Turboism/releases/tag/v0.43.5
[0.43.4]: https://github.com/turboism/Turboism/releases/tag/v0.43.4
[0.43.3]: https://github.com/turboism/Turboism/releases/tag/v0.43.3
[0.43.2]: https://github.com/turboism/Turboism/releases/tag/v0.43.2
[0.43.1]: https://github.com/turboism/Turboism/releases/tag/v0.43.1
[0.43.0]: https://github.com/turboism/Turboism/releases/tag/v0.43.0
[0.42.0]: https://github.com/turboism/Turboism/releases/tag/v0.42.0
