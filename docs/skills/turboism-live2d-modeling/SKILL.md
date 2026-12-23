---
name: turboism-live2d-modeling
description: Autonomous, aesthetically accurate Live2D Cubism rigging workflow via Turboism MCP. Covers user-supplied reference intake, anatomical 2.5D head/body deformer hierarchies, hyphenated display naming, fine facial rigging and secondary blink polish, 3D anime head projection, preset-first multi-stage Blend Shape physics, high-efficiency batch MCP tool sequences, and two-tier composite pose-grid visual QA.
---

# Turboism Live2D Cubism Modeling Skill

Use this skill to rig a Live2D character model in Cubism Editor through Turboism MCP, from PSD import through studio-grade facial expressions, **Head XYZ**, **Body XYZ**, and multi-stage physics.

---

## 1. Knowledge Map & Reference Routing

This skill separates actionable MCP orchestration (this file) from four focused domain manuals with zero duplicated specifications:

| Reference Manual | Scope | When to Load |
| :--- | :--- | :--- |
| [Live2D Official Modeling Reference](references/live2d-official-modeling.md) | Cubism 5 modeling mechanics, file extensions, Target SDK matrix, PSD import specs, Parts/DrawOrder/Masks/Offscreen, Deformer combinations, Official Standard Parameter List, Extended Interpolation, Repeat, Glue, Skinning, Blend Shape limits, Texture Atlas, and SDK performance rules. | Whenever verifying Target SDK constraints, standard parameter IDs, mask limits, or Cubism Editor limits. |
| [Live2D Rigging Craft & Secondary Motion Reference](references/rigging-craft.md) | Non-destructive rigging order, overpaint checklist, double-row stroke meshing, concentric iris rings, `2×2` eyes + reversed-mask/Glue sealing, 7-stage additive eye-blink polish, `3×3`/`3×4` mouths, dual-track lip skin anchoring, 2.5D sculpting, damped follow-through physics, trilingual glossary, and search keywords. | Whenever authoring facial expressions, eye-blink micro-motion, lip topology, custom meshes, or looking up trilingual search queries. |
| [VBridger (VB) Parameter Reference](references/vbridger-parameters.md) | Exact case-sensitive VBridger / VB parameter IDs (`JawOpen`, `MouthFunnel`, `MouthPressLipOpen`, `MouthPuckerWiden`, `MouthX`, `MouthShrug`, `CheekPuff`, `TongueOut`), ranges, Blend Shape layering, MCP setup, and official VBridger tutorials. | Whenever the user requests VBridger / VB facial-capture parameters. |
| [Live2D Official Animation & Export Reference](references/live2d-official-animation.md) | Pre-animation ID freeze contract, `.can3` scenes & tracks, Dope Sheet/Graph Editor, Fading, Lip-sync, Motion-sync, Physics baking, `.pose3.json`, `.exp3.json` (`Add` vs. `Multiply` blink-lock rules), Form Animation, and embedded SDK export checklist. | Whenever preparing models for `.can3` timelines, authoring `.exp3.json` / `.pose3.json`, or exporting runtime assets. |
| [Live2D Preference Extractor Skill](../turboism-live2d-preference-extractor/SKILL.md) | Read-only extraction of a user's personal naming habits, label colors, deformer topology, Bezier grid sizes, parameter habits, physics settings, head 9-axis amplitudes, and 9-grid visual references from an existing `.cmo3` model. | Whenever the user wants to extract, update, or inspect their reusable rigging preferences from an existing project. |

---

## 2. Anatomical Hierarchy, Coordinates & Mandatory Display Naming

### 2.1 Top-Down Deformer Tree (Head XYZ + Body XYZ)

Build a strict parent-child deformer tree before authoring any keyforms so body motion carries the neck and head, and head motion separates foreground facial depth (`Nose` -> `Features` -> `Face Contour`) from rear planes (`Ears`, `Back Hair`):

```text
Body_Rot_Z                  (RotationDeformer — pivot at pelvis / lower waist center; bound to ParamBodyAngleZ)
└── Body_Warp_XY            (WarpDeformer 4x4, quadTransform=true — full torso + hips + shoulders; bound to ParamBodyAngleX, ParamBodyAngleY)
    ├── UpperBody_Warp      (WarpDeformer 3x3 — chest, collar, ribbons, breath, child arm RotationDeformers)
    ├── LowerBody_Warp      (WarpDeformer 3x3 — skirt, waist accessories, legs; subtle counter-sway on Body X/Y)
    ├── Neck_Rot_Z          (RotationDeformer — pivot at collarbone center; ~30-40% follow on ParamAngleZ + ParamBodyAngleZ)
    │   └── Head_Rot_Z      (RotationDeformer — pivot at upper neck / behind jaw base; bound to ParamAngleZ)
    │       └── Head_Warp_XY            (WarpDeformer 4x4, quadTransform=true — macro 3D skull volume; bound to ParamAngleX, ParamAngleY)
    │           ├── Hair_Back_XY        (WarpDeformer — crown locked to skull; mid/lower rows NEGATIVE parallax on Angle X/Y)
    │           ├── Ears_Warp_XY        (WarpDeformer — behind jaw pivot; NEGATIVE parallax on Angle X/Y + far-ear inward tuck)
    │           ├── Face_Warp_XY        (WarpDeformer 4x4, quadTransform=true — face skin, blush, jaw shadow; far-cheek S-curve & chin U/V)
    │           ├── Features_Warp_XY    (WarpDeformer 4x4, quadTransform=true — eyes, brows, mouth, oral cavity; forward shift + foreshortening + arch)
    │           ├── Nose_Warp_XY        (WarpDeformer — nose line & highlight/shadow; STRONGEST forward apex parallax)
    │           ├── Hair_Side_XY        (WarpDeformer — side locks framing cheek contour)
    │           └── Hair_Front_XY       (WarpDeformer — bangs & ahoge; spherical forehead wrap)
```

Core structural invariants:
- **Parts vs. Deformers**: Parts are folders and cannot be children of Deformers. Reparent `ArtMesh` leaves via `reparent_part_meshes`, keeping clipping masks and their clipped targets in compatible motion branches.
- **Strict Depth Separation**: Never combine `Nose` and `Ears` in `Face_Warp_XY`.
- **Motion hierarchy**. Place `XY` controls above secondary motion. Under `UpperBody_Warp`, place the chest-only `Breath_Warp` and both arm `RotationDeformer` chains as siblings. Keep shoulder pivots outside the breath warp. Preserve arm length.
- **Meridian Grid & Padding**: Use `rows: 4, columns: 4` with `quadTransform: true` on `Head_Warp_XY`, `Face_Warp_XY`, and `Features_Warp_XY` so column `c = 2` aligns on the vertical facial meridian (with `16×16`–`24×24` conversion divisions before `project_head_3d`), and pad every `WarpDeformer` **6%–15%** beyond child bounds.

### 2.2 Coordinate Sign Derivation (`sY`) & Standard Sign Conventions

Before planning offsets, derive `sY` from `turboism.authoring.spatial_summary.read`:
- `sY = +1` when `face.centerY > neck.centerY` (native `+Y` points **UP**).
- `sY = -1` when `face.centerY < neck.centerY` (native `+Y` points **DOWN**).
- Multiply every vertical delta (`ΔY`) and pitch gain by `sY`.

| Parameter ID | Range (Default) | Visual Target at Positive (`+`) Extreme |
| :--- | :--- | :--- |
| `ParamAngleX` | `-30..30` (`0`) | Positive X turns screen-right. Rear layers lag relative to the face. |
| `ParamAngleY` | `-30..30` (`0`) | Positive Y lifts the nose. Check the crown, jaw and collar. |
| `ParamAngleZ` | `-30..30` (`0`) | Try 10–15 degrees of composed head roll. Check the neck pivot. |
| `ParamBodyAngleX` | `-10..10` (`0`) | Torso turns **viewer-right (`+X`)**: collarbone/chest shifts `+X`, far shoulder compresses, skirt counter-settles. |
| `ParamBodyAngleY` | `-10..10` (`0`) | Chest lifts / leans back slightly (`+sY`), ribcage expands subtly. |
| `ParamBodyAngleZ` | `-10..10` (`0`) | Upper body sways right around waist/hip pivot (`~8°–11°`). |

### 2.3 Mandatory Display Naming Standard

Apply one hyphen-delimited naming pattern to every created or renamed display `name` (never leave default names like `Param1` or `WarpDeformer1`):

| Entity | Display `name` Pattern | Rules | Examples |
| :--- | :--- | :--- | :--- |
| **Parameter** | `<Object>[-Physics]-<Action>[-<Index>]` | Include `-Physics` only for physics-driven parameters. Append `-1`, `-2`, `-3` only for multi-item groups. | `Skirt-Physics-HorizontalSway-1`, `FrontHair-Physics-HorizontalSway-2`, `Chest-Physics-HorizontalSway`, `Head-Yaw`, `LeftEye-Open` |
| **Parameter Group** | `<Object>[-Physics]-<Action>` | Folder grouping related parameters under their shared prefix without the trailing index. | `Skirt-Physics-HorizontalSway`, `FrontHair-Physics-HorizontalSway`, `Head-Rotation`, `Eyes-Expression` |
| **Deformer** | `<Object>[-Physics]-<Action>[-<Index>]` | Mirror the parameter pattern for WarpDeformers and RotationDeformers. Omit `-Physics` on structural deformers and omit `-<Index>` on single deformers. | `Skirt-HorizontalSway`, `Face-TurnXY`, `Head-RollZ`, `Body-TurnXY`, `BackHair-Physics-HorizontalSway-1` |

Enforce three naming invariants:
1. **Preserve canonical ASCII parameter IDs** (`ParamAngleX`, `ParamEyeLOpen`, `ParamMouthOpenY`, `ParamBodyAngleX`, `ParamBreath`) for tracking compatibility; apply this pattern to display `name` fields and use clean ASCII IDs for custom parameters.
2. **Group multi-stage outputs**: Place every indexed stage (`-1`, `-2`, `-3`) inside its matching group folder (`<Object>-Physics-<Action>`), optionally styling groups and objects with native `labelColor` and optional palette `labelTextColor`.
3. **Match user and Cubism Editor locale**: Write `<Object>`, the physics tag, and `<Action>` in the user's language and the active Editor UI locale (observable from `turboism.parameters.structure.read` or `turboism.physics.presets`) while keeping the single hyphen (`-`) separator.

---

## 3. Core Aesthetic & Rigging Invariants

1. **Head 9-Axis Anatomy** (details in `references/rigging-craft.md` Section 6):
   - Read `turboism://guides/modeling-reference` before choosing amplitudes. Measure neutral cheek width, eye spacing, jaw proportions and attachment points.
   - Match cheek curvature to the silhouette. Preserve round, angular and nonhuman anatomy.
   - Check nose clearance against the far eye at delivery zoom. Use actual occlusion for projecting muzzles.
   - Keep the facial centerline continuous across all four diagonals. Preserve the original jaw shape.
   - Compare each eye against its own neutral width. Check ear visibility and the mouth grid on both turns.
2. **Fine Facial Rigging & Production Guardrails** (full SOP in `references/rigging-craft.md` Sections 2, 4, 5):
   - **Per-eye blink**. Couple `ParamEyeLOpen/ROpen` with `ParamEyeLSmile/RSmile` on each side (`0..1`). Keep gaze separate. Never flatten the whole eye.
      - **Sclera mask**. Clip the iris, pupil, iris shadows and all eye highlights to the sclera ArtMesh (`turboism.authoring.masks.write`). Deform the entire sclera with both lashes throughout Open × Smile. Move both edges and interior vertices together from corner to corner. Add a mid-blink key near Open `0.3` for both Smile endpoints. At zero Open, tuck the entire mask behind the lash seam for every Smile value. Show no sclera or eyeball detail during full closure. Preserve iris volume and lash thickness.
      - At zero Open, place the lash midpoint below the line between eye corners for Smile `0` (∪). Raise it above that line for Smile `1` (∩). Keep both lashes together throughout the transition.
      - Drive a subtle same-side brow drop with EyeOpen on a separate parent warp. Restore the original offset on reopening. Preserve independent brow controls and keep the opposite brow still.
   - **Mouth layering, anti-bleed & oral perspective**: Couple `ParamMouthForm × ParamMouthOpenY` (`3×3` standard or `5×5` high-precision); clip upper/lower teeth, tongue, and throat shadow strictly to the **oral cavity background**, keep the cavity strictly behind upper/lower lip cover skin (zero bleed onto cheek/chin), anchor lip gloss to lip contours, and articulate recessed 3D teeth/tongue translation and deformation across jaw drop and Head XY.
   - Test open and smiling blinks, independent brows and all mouth grid poses before head XYZ.
   - Add intermediate keys or secondary motion only where the artwork needs correction.
   - Consult `references/vbridger-parameters.md` for VBridger requests.
   - Enforce double-row sandwich meshing along thin dark strokes, dual-track boundary anchoring on lip-cover skin, Glue unbinding before mesh edits, `RotationDeformer` for rigid arcs, mask caps (`<= 36` Web/Native), and `.exp3.json` **`Multiply`** (never positive `Add`) on `ParamEyeLOpen/ROpen`.

---

## 4. Saved User Preferences, Reference Intake & Aesthetic Search

### 4.1 Auto-Load Saved User Preferences & Mandatory Reference Intake
1. **Check Saved Preference Profile First**: Before applying generic defaults, check whether the user has an active preference profile (for example `.turboism/live2d-preferences/active.json` -> `<profile>/preference.md` and `preference.json`, or a user-specified profile path extracted via `turboism-live2d-preference-extractor`). When found, automatically adopt its naming patterns, label colors, deformer hierarchy, Bezier/conversion grid sizes, parameter architecture (including VBridger / VB if configured), physics profiles, and Head 9-axis amplitudes + 9-grid visual reference sheets—while preserving core topological safety (`local_fold == 0`).
2. **Mandatory Reference Intake (When No Preference Profile Covers the Scope)**: Whenever the user requests a **complete head**, **complete body**, or **full character rig** without an active preference profile or reference, ask for a reference video URL, reference `.cmo3` model (which can also be extracted into a reusable preference profile), or explicit permission to use default style targets before authoring keyforms.

### 4.2 Real-Time Aesthetic Search Fallback
When no user reference is supplied, proportions are unusual (chibi, sharp mature, heavy headgear, `±45°` wide turns), or visual QA looks flat:
1. Classify proportions from `spatial_summary.read` (`faceWidth / faceHeight`, eye ratio, nose detail).
2. Run targeted trilingual Live2D queries from `references/rigging-craft.md` Section 7.2 (head XY S-curve, diagonal jaw fix, reversed-mask eyes, 9-point/extended mouths, multi-stage hair & follow-through physics).
3. Translate findings into explicit numeric control targets (`depth`, yaw/pitch gain, `sculpt` brush anchors, pendulum settings) before calling `keyforms.manage`.

---

## 5. Physics Simulation & Additive Blend Shape Layering

1. **Blend Shapes for Additive Layering (`SDK 5.0+`)**: Always use `type: "blend_shape"` parameters (`turboism.authoring.blend_shapes.read` / `apply` supporting `TARGET`, `DELTA`, `transform`, `opacity`, and `weightLimits`) for physics outputs, secondary blink micro-motion, and detachable garment/accessory show-hide toggles (jackets, hairbands, bows) so they layer over Head/Body XYZ without Cartesian keyform explosion.
2. **Preset-First Policy (Mandatory)**: Call `turboism.physics.presets({action: "list"})` before writing raw pendulum values. Prefer Cubism built-in or saved `inputPreset` (Head, Body, Chest) and `pendulumPreset` (2-stage Hair, 3-stage Hair, Light/Heavy Cloth, Small/Large Chest). Create custom presets only when the design demands it.
3. **Domain Physics Stage Rules (Blend Shapes)**:
   - **Hair & Garments**: Match chain length to free length—use **3-stage Blend Shape physics** for light, thin, or long garments (and long hair) and **1-stage** for short or compact garments. Keep rigid ornaments fixed and delay flexible tips.
   - **Female Chest**: Split into **H** (1-stage left/right horizontal deformation) and **V** (2-stage: Stage 1 up/down bounce; Stage 2 inward gathering / outward spread), maintaining smooth visual continuity across neckline, collar, and torso seams.
   - **Eye Physics (2-Stage)**: Use 2-stage Blend Shapes for **catchlight physics** (left/right & up/down highlight shift) and/or **jelly eyes** (horizontal/vertical pupil squash and concave/convex wobble).
4. **Progressive 3-Stage Wave Targets**: Author smooth waves in one batch via `turboism.authoring.blend_shapes.apply` with `transform: { wave: { axis: "x"|"y"|"squash", anchor: "top"|"bottom"|"center", stage: 1|2|3, amplitude, flare? } }`.
5. **Pendulum length and travel**
   - Set positive **`length > 0`** on every moving node (`index >= 1`). Never pass `radius: 0` or `length: 0`.
   - Fit output scale to measured travel. Check roots, reversals and settling at the target frame rate.
6. **Optional 120 FPS examples for compatible targets**
   - **Hair & Skirts (`4-node`, `y: 0/10/20/28`, `mobility: 0.87..0.94`, `delay: 0.90..0.93`, `accel: 1.0/1.0/0.8`)** -> 3 outputs (`vertexIndex: 1, 2, 3`).
   - **Jelly Eyes (`3-node`, `y: 0/10/18`, `mobility: 0.95/0.94`, `delay: 0.80`, `accel: 1.5`)** driven by `ParamEyeLOpen/ROpen` (`reverse: true`) -> outputs `vertexIndex: 1, 2`.
   - **Chest inertia** (`4-node` V + `2-node` H, `mobility: 0.95`, `delay: 0.80`, `accel: 1.5`). Use `ParamBodyAngleX/Z` to avoid a second breath cycle.
   - **Damped Follow-Through**: Optionally drive subtle torso counter-twist, ear flutter, hat inertia, or cheek settle from `ParamAngleX/Y/Z` (`Angle` or `Position X`, moderate mobility).
7. **Simulator & Preset Tooling**: Use `turboism.physics.presets` (preset CRUD + XML), `turboism.physics.simulate` (sweeps, `boost_output`/`reduce_output`/`fit_output`, `.physics3.json`), `turboism.physics.window` (live simulator window, cursor tracking, playlists, scene groups), and `turboism.physics.read` (`includeCursorTracking`, `includeWindowState`, `includePresets`, `includePlaylists`).

---

## 6. Five-Phase Turboism MCP Execution Sequence

### Phase 1: Document Binding, PSD Import, Clipping Masks & Meshing
1. Confirm Reference Intake (Section 4.1) when rigging a full head, body, or character.
2. Call `turboism.documents.read({})`. If PSD import is needed: `turboism.files.request_grant` (`mode: "READ"`, `allowedExtensions: ["psd"]`) -> poll `files.grant_status` -> `turboism.documents.import_psd` -> re-call `documents.read({})`.
   - If the target stays absent, check Cubism for an import version prompt. Never resubmit the import to check progress.
   - After confirmation, refresh `turboism.documents.read` and check `turboism.documents.wait_ready` with the target IDs.
3. Restore clipping and blending before meshing. Use the target `documentId` and `modelId` throughout.
   - Preview `turboism.authoring.masks.import_psd` with `dryRun:true` and `overwritePolicy:"SKIP_EXISTING"`. Review conflicts and follow `nextLayerOffset` as `layerOffset`.
   - Apply once with `dryRun:false` and no offset. Preserve manual and inverted masks.
   - Verify up to 64 targets per `turboism.authoring.masks.read` call with `includeDependencies:false`. Follow direct mask IDs separately for large graphs.
   - Match `layerBindings` to the artwork, including unclipped layers. Inspect `blendMode` with `turboism.authoring.properties.read`.
   - Use `turboism.authoring.properties.write` with `targets:[{kind:"art_mesh",objectId,properties:{colorComposition:"MULTIPLY"}}]` for shadows.
   - Use `colorComposition:"ADD"` for luminous highlights such as lower iris reflections. Preserve opaque catchlights, intentional modes and uncertain layers.
   - Verify `MULTIPLICATIVE` and `ADDITIVE` on readback. Compare the render with the source and check for light outside the iris.
4. Subdivide all ArtMeshes before rigging: prefer semantic declarative meshing via `turboism.authoring.meshes.inspect_silhouette` (supports single `artMeshId`, active selection `{}` expanding selected ArtMeshes/Parts/Deformers, `partIds`, or `applyToAll: true`, with cropped PNGs, optional full-body red-box overview, and intrinsic summaries) followed by `turboism.authoring.meshes.apply_declarative` (supports single `artMeshId`, per-mesh `items[]`, `useSelection: true`, `partIds`, or `applyToAll: true`, with explicit Schema v1 recipes or automatic per-mesh silhouette derivation, `dry_run: true` manifold verification, and batched Undo transactions); use `turboism.authoring.meshes.auto_mesh` (`light`/`standard` for rigid accessories; `heavy`/`deformation` for general batches) or `turboism.authoring.meshes.replace_geometry` for low-level explicit vertex placement.
5. Enforce Target SDK rules (`references/live2d-official-modeling.md`), organize parameters/groups/label colors via `turboism.parameters.write` (`create_group`, `rename_group`, `delete_group`, `move_to_group`, `set_group_label_color`, `set_parameter_label_text_color`, `combine`, `uncombine`, passing `expectedState` from `turboism.model_objects.read` or `turboism://active/document` + `history.read`, and `turboism.parameters.update_definition` for standalone definition updates), update batched properties and label colors via `turboism.authoring.properties.read`/`write`, and stitch seams or skin chains via `turboism.glues.*` and `turboism.authoring.skinning.*`.

### Phase 2: One-Call Spatial & Parameter Discovery

For focused reads, check identity with `turboism://active/document`.
Query `turboism://active/model/overview?contains=Eye&page=1&pageSize=10` for matching IDs or names.
Use the same fields with `clip-masks`, `parameters`, spatial summaries and PSD previews.
Follow `pagination.nextPage` until it disappears. Omit `layerOffset` for paged PSD previews.
Preview filters never restrict writes. Review the full PSD plan before applying masks.

1. Call `turboism.authoring.spatial_summary.read({})` to collect canvas bounds, per-part bboxes, and compute `sY`; bucket Parts into `head_face`, `head_nose`, `head_ears`, `head_features`, `hair_front`, `hair_side`, `hair_back`, `neck`, `upper_body`, and `lower_body`.
2. Call `turboism.parameters.structure.read({})` to inspect existing groups, display names (confirming Editor UI locale), and native `guid`/range metadata.

### Phase 3: Single-Batch Deformer Tree & Mesh Reparenting
Create the entire Section 2.1 hierarchy and reparent ArtMesh leaves in one `turboism.model_objects.write` batch (with `expectedState`) using `tempId`, `fitPartIds`, `paddingRatio`, `pivotAnchorX/Y`, and Section 2.3 display names:

```json
{
  "operations": [
    { "operation": "create", "kind": "warp_deformer", "tempId": "face_warp", "name": "Face-TurnXY", "parent": { "kind": "warp_deformer", "id": "head_warp" }, "fitPartIds": ["Part_Face"], "paddingRatio": 0.08, "rows": 4, "columns": 4, "quadTransform": true },
    { "operation": "reparent_part_meshes", "partIds": ["Part_Face"], "includeDescendantParts": true, "parent": { "kind": "warp_deformer", "id": "face_warp" } }
  ]
}
```

Size WarpDeformer conversion divisions at `6×6`–`10×10` for localized eye/brow/mouth/ear warps, and **`16×16`–`24×24`** for head, face, features, hair domes, neck, and torso warps (upgrade coarse warps losslessly via `keyforms.manage` `action: "subdivide_warp"` before `project_head_3d`).

### Phase 4: Batched Facial Rigging, 3D Projection, Blend Shapes & Physics
Use `turboism.authoring.keyforms.manage` (up to 256 operations per Undo transaction):
1. Author local facial expressions first (`ParamEyeLOpen/ROpen × ParamEyeLSmile/RSmile`, gaze, brows, mouth chart) per `references/rigging-craft.md` Sections 4–5 (and `references/vbridger-parameters.md` when the user requests VBridger / VB parameters).
2. Bind head/body XY (`3×3`) and Z (`3-cell`) grids via `action: "create_points"`.
3. **3D Anime Head 9-Axis Solver (`project_head_3d`, preferred)**:
   - Measure landmarks (`centerX`, `faceHalfWidth`, `eyeY`, `chinY`, `neckBaseY`) from `spatial_summary.read` (`includeArtMeshes: true`).
   - Select `"anime_standard"`, `"anime_chibi"`, `"anime_sharp"`, or load a user `.glb`/`.obj` via `files.request_grant` + `turboism.authoring.head3d.load` (`referenceId`).
   - Neutralize any unused parent `Head_Warp_XY` (`layer: "head_macro", strength: 0`) to prevent double-transforms.
   - Project per anatomical `layer` in one batch (`face`, `features`, `nose`, `ears`, `hair_front`, `hair_side`, `hair_back`, `neck` bound to BOTH `ParamAngleX` & `ParamAngleY`, and optional `head_rotation` on a dedicated `Head_XY_Rot` separate from `Head_Z_Rot`), then stack character polish via `adjust_warp` (`fromDefault: false`, `units: "relative"`, `sculpt`).
4. **Body & Rotations**: Project `Body_Warp_XY` with `project_head_volume` (`profile.anchorBottom: 0.7..0.9`); author `Head_Rot_Z`, `Neck_Rot_Z`, `Body_Rot_Z` via `adjust_rotation`.
5. Fit secondary motion to actual attachments and the target simulation rate. Verify breathing and independent inertia separately.
   - **Chest**. Bind `ParamBreath` directly to chest lift and expansion only. Keep both shoulders still during breathing.
   - **Arm swing**. Use `ParamBreath` as the physics input for one shared `type: "blend_shape"` output, such as `ParamArmBreath`. Mirror rotations about the shoulder pivots. Both arms swing inward together and outward together. Keep the timing identical and the rotation signs opposite.
   - **Layer continuity**. Match displacement along shared edges and taper chest motion to zero at fixed boundaries. Preserve overlap beneath sleeves and straps. Sweep `ParamBreath` from `0` to `1` and back with physics off. Only the chest and its covering layers should move. Enable physics and repeat through body turns and reversals. Reject shoulder lift, gaps, exposed edges or abrupt steps at the neckline, armholes and torso seams.
6. Validate geometry with `turboism.validation.check` (`checks: ["geometry", "warp", "continuity"]`), requiring **`local_fold == 0`** and zero default-form drift.

### Phase 5: Composite poses and texture review

Use the atlas checklist in `turboism://guides/modeling-reference`. Check page names, padding, detail, memory and costume coverage.
Inspect intermediate poses with `turboism.render.interpolation` before accepting motion. Follow the shared guide's interpolation checklist.
Check native PNGs between keys, paired-axis matrices and diagonal paths. Confirm restoration and refresh state before edits.
Review pixel changes as leads. Verify physics separately during playback.

1. Render tightly cropped verification sheets via `turboism.render.pose_grid` (`autoRelease: true`):
   - **Grid 1 — Head XY 3×3 Matrix (9 poses)**: Full `{-30, 0, +30} × {-30, 0, +30}` head/neck crop with `headReference` overlay (`mode: "overlay"` or `"side_by_side"`), plus a clean final render without overlay.
   - **Grid 2 — Z Roll, Body XYZ, Expressions & Composite Stress Poses (9+ poses)**: Default `(0,0)`, `AngleZ ±30`, `BodyX/Y/Z ±10`, **half-blink (`ParamEyeLOpen = 0.3, ParamEyeROpen = 0.3`)**, full blink & smiling closed eye, **diagonal wide-open mouth (`ParamAngleX = ±30, ParamAngleY = ±30, ParamMouthOpenY = 1.0`)**, and toggle checks.
2. **Verify Both QA Tiers Before Sign-Off**:
   - **Tier 1 (Mechanical & Topological)**. Verify `+X` viewer-right, `+Y` up and neck-continuous `+Z` roll. Check for orphan ArtMeshes at `(0,0)`. Keep pupils inside the aperture at half-blink and teeth and tongue inside the mouth mask on diagonals. Test each wink with the opposite eye open. Check Open at `1`, `0.3` and `0` for both Smile endpoints. Hold Open at `0` and sweep Smile through `0.5` with extreme gaze. Reject any visible sclera, iris, pupil, shadow or eye highlight. Check both brows during closure and reopening.
   - **Tier 2 (Aesthetic and anatomical)**. Verify cheek, jaw, collar and eye clearance against the calibrated proportions at intermediate poses.
   - Iterate with `project_head_3d` or stacked `adjust_warp` (`fromDefault: false`), re-run `validation.check`, and re-render `pose_grid` until every pose passes cleanly.
