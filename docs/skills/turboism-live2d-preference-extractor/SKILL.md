---
name: turboism-live2d-preference-extractor
description: Extract a rigger's personal Live2D Cubism modeling preferences from an existing .cmo3 project via Turboism MCP into a reusable preference profile (naming patterns, label colors, deformer topology, Bezier and conversion grid sizes, parameter habits, physics settings, head 9-axis amplitudes, and 9-grid visual references). Use when the user asks to extract, learn, save, update, or summarize their modeling habits, rigging style, or preferences from an existing Live2D model or reference project.
---

# Turboism Live2D Preference Extractor

Extract a reusable, read-only **Live2D Rigging Preference Profile** from a user's existing `.cmo3` model open in Cubism Editor so `turboism-live2d-modeling` automatically adopts the user's personal rigging habits on future projects.

## Safety Guarantee
- **Read-only inspection**: Never mutate the source `.cmo3` project, never save over it, and never alter its hierarchy, meshes, keyforms, or physics.
- `turboism.render.pose_grid` restores all parameter values automatically after rendering reference sheets (`restorePolicy: "always"`, `autoRelease: true`).

## Quick Start
1. Confirm the source `.cmo3` model is open in Cubism Editor via `turboism.documents.read({})`.
2. Ask (or confirm) the target **profile name** (e.g., `default` or `<studio-style>`) and output directory (default: `.turboism/live2d-preferences/<profile-name>/`).
3. Run the 6-step extraction workflow below.
4. Write `preference.md` (human-readable + agent-actionable) and `preference.json` (machine-readable numeric targets) plus optional captured reference renders using the exact schema in [references/preference-schema.md](references/preference-schema.md).
5. Summarize extracted habits concisely and confirm with the user which rules should override generic defaults.

## Extraction Workflow

Follow this exact sequence to capture every preference dimension with minimal MCP calls:

1. **Model Identity & Locale (`documents.read`, `parameters.structure.read`)**:
   - Read `turboism.documents.read({})` and `turboism://active/document` for model name, canvas dimensions, and Target SDK context.
   - Read `turboism.parameters.structure.read({})` to infer UI language/locale, naming delimiter, prefix/suffix rules, parameter groups, combined pairs, ranges/defaults, normal vs. `blend_shape` vs. `repeat` splits, and whether VBridger / VB parameters are used.
2. **Hierarchy, Padding & Label Colors (`hierarchy`, `spatial_summary.read`, `properties.read`)**:
   - Read `turboism://active/model/hierarchy` and `turboism.authoring.spatial_summary.read({ includeArtMeshes: true, includeBindings: true })`.
   - Derive `sY`, canonical deformer tree skeleton (noting depth separation such as Nose/Ears/Hair layers), deformer naming patterns, average `WarpDeformer` bounding-box padding ratios, and `RotationDeformer` pivot anchors.
   - Sample representative parameter groups, parts, and deformers via `turboism.authoring.properties.read` to capture native `labelColor` conventions.
3. **Bezier Grids & Keyform Densities (`warps.read`, `rotations.read`, `blend_shapes.read`)**:
   - Call `turboism.authoring.warps.read` on key structural warps (head, face, features, eyes, mouth, nose, ears, hair front/side/back, neck, body) to record `rows × columns` Bezier divisions, conversion grid densities, `quadTransform` flags, and bound axis key densities (e.g., `[0, 0.35, 0.7, 1.0]` eye blink keys or `3×3` vs. `3×4` mouth grids).
   - Call `turboism.authoring.rotations.read` on `Head_Rot_Z`, `Neck_Rot_Z`, `Body_Rot_Z`, and optional `Head_XY_Rot` / lower-lash pivots to record exact `deg/unit` angular gains and diagonal tilt angles.
   - Call `turboism.authoring.blend_shapes.read({ includeGeometry: false })` to record which channels use additive Blend Shapes and whether `weightLimits` are configured.
4. **Physics Habits (`physics.read`)**:
   - Call `turboism.physics.read({ includePresets: true, includeCursorTracking: true })`.
   - Record `settingFps`, gravity/wind, group naming, preset usage, typical pendulum node counts, segment lengths, `mobility` / `delay` / `accel` ranges by category (front/side/back hair, jelly eyes, chest, skirt/cloth, damped follow-through), output `weight` & `scale` targets, and whether outputs drive `Blend Shape` or ordinary parameters.
5. **Head 9-Axis Amplitudes & 9-Grid Visual Reference (`render.pose_grid`)**:
   - Measure horizontal yaw (`ParamAngleX = ±30`) depth parallax per anatomical layer as `%` of `headWidth`, far-to-near eye compression ratio, up/down chin U/V shift (`ParamAngleY = ±30`), and diagonal corner behavior from stored warps/landmarks.
   - Render tightly cropped **Head XY 3×3 (9-cell)** and **Body XYZ & Expressions** reference sheets via `turboism.render.pose_grid` (passing `headReference` on one Head XY pass to capture numeric `farToNearHalfRatio`, `chinCanvas`, and `noseCanvas` diagnostics alongside a clean render).
6. **Persist & Index the Preference Profile**:
   - Write `preference.md` and `preference.json` into `.turboism/live2d-preferences/<profile-name>/` (saving rendered reference PNGs alongside them when file-writing is available, and always recording the exact `pose_grid` framing + visual notes in `preference.md`).
   - Update `.turboism/live2d-preferences/active.json` (`{ "activeProfile": "<profile-name>" }`) when the user wants this profile auto-loaded on future rigs.

## Detailed Schema & Merge Rules
- See [references/preference-schema.md](references/preference-schema.md) for the exact `preference.md` and `preference.json` templates, measurement formulas, and multi-model preference merging rules.
