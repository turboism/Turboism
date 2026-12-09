# Live2D Cubism Modeling Reference (Turboism MCP)

## Recommended Deformer Hierarchy
Organize character layers under a clean parent-child deformer tree so body motion carries the head, and head motion carries facial features, hair, and accessories:

```text
Body_Rot_Z (RotationDeformer, pivot at pelvis/waist center)
└── Body_Warp_XY (WarpDeformer 4x4, quadTransform=true, bounds around full torso + hips + shoulders)
    ├── Skirt_Legs_Warp (skirt/lower body follow-through + physics BlendShapes)
    ├── Neck_Rot_Z (RotationDeformer, pivot at neck base)
    │   └── Head_Rot_Z (RotationDeformer, pivot at mid-neck / jaw base)
    │       └── Head_Warp_XY (WarpDeformer 4x4, quadTransform=true, bounds around full head + hair)
    │           ├── Hair_Back_Warp_XY (WarpDeformer, crown locked + lower back hair moves opposite on X/Y)
    │           ├── Ears_Warp_XY (WarpDeformer, behind jaw pivot — negative parallax + far-ear inward tuck)
    │           ├── Face_Warp_XY (WarpDeformer 4x4, quadTransform=true, face skin + blush + jaw shadow)
    │           ├── Eyes_Warp_XY (WarpDeformer, left/right eyes + brows — or combined Features_Warp_XY)
    │           ├── Mouth_Warp_XY (WarpDeformer, mouth + oral cavity)
    │           ├── Nose_Warp_XY (WarpDeformer, front-most apex — strongest forward X/Y parallax)
    │           ├── Hair_Side_Warp_XY (WarpDeformer, cheek-framing side hair locks)
    │           └── Hair_Front_Warp_XY (WarpDeformer, bangs + ahoge — spherical forehead wrap)
    └── UpperBody_Warp (torso, chest, collar, ribbons, breath, and child arm RotationDeformers)
```

- **Strict Depth Separation**: Never merge `Nose` and `Ears` into `Face_Warp_XY`. The nose sits in front of the head sphere (strongest forward parallax), while ears sit behind the jaw pivot (negative parallax + far-ear tuck).
- **Motion-Parent / Physics-Child & Padding**: Keep angle-tracking (`XY`) deformers above secondary physics deformers (or layer physics via `Blend Shape`), keep arms inside child `RotationDeformer` nodes under `Breath_Warp` so breathing lifts shoulders without stretching arm proportions, and pad every `WarpDeformer` `6%–15%` beyond its children (`paddingRatio: 0.08..0.15`).

## Standard Parameter Sign Conventions
Cubism native canvas coordinates are **Y-down** (`+X` right, `+Y` down; head near smaller `Y`, feet near larger `Y`):
- `ParamAngleX` (-30..30): negative = head turns left, positive = head turns right. Front features shift `+X` on `+AngleX`; back hair shifts `-X` (parallax).
- `ParamAngleY` (-30..30): negative = head tilts down, positive = head tilts up. Front features shift **`-Y`** (upward) on `+AngleY`; back hair shifts **`+Y`** (downward). `project_head_volume` uses positive `degreesPerParameterUnit` on `PITCH` to match this convention.
- `ParamAngleZ` (-30..30): head roll/tilt around the neck pivot.
- `ParamBodyAngleX` (-10..10): torso turns/leans left (-) or right (+).
- `ParamBodyAngleY` (-10..10): torso leans down/forward (-) or up/back (+).
- `ParamBodyAngleZ` (-10..10): upper body tilts sideways around the waist/hip pivot.
- `ParamEyeLOpen` / `ParamEyeROpen` (0..1, default 1): 0 = closed, 1 = open.
- `ParamEyeLSmile` / `ParamEyeRSmile` (0..1, default 0): 1 = smiling curved eye.
- `ParamMouthOpenY` (0..1, default 0) and `ParamMouthForm` (-1..1, default 0 or 1): mouth opening and smile/frown width.
- `ParamBreath` (0..1, default 0): subtle chest/shoulder rise and breathing expansion.

## Mandatory Display Naming Standard (Parameters, Parameter Groups, Deformers)
Use one hyphen-delimited naming pattern for all created or renamed display `name` fields:
- **Parameter display name**: `<Object>[-Physics]-<Action>[-<Index>]`
  - Include `-Physics` only when physics simulation drives the parameter; omit it for non-physics parameters.
  - Append a 1-based index (`-1`, `-2`, `-3`) only when the parameter belongs to a multi-stage or multi-channel group; omit it for standalone parameters.
  - Examples: `Skirt-Physics-HorizontalSway-1`, `FrontHair-Physics-HorizontalSway-2`, `Chest-Physics-HorizontalSway`, `Head-Yaw`, `LeftEye-Open`.
  - Keep canonical Live2D SDK ASCII parameter IDs (`ParamAngleX`, `ParamEyeLOpen`, `ParamMouthOpenY`, `ParamBodyAngleX`, `ParamBreath`) intact; apply this standard to display `name` fields and use clean ASCII IDs for custom parameters.
- **Parameter group (folder) display name**: `<Object>[-Physics]-<Action>`
  - Treat each parameter group as the folder that stores related parameters under their shared prefix without the trailing index.
  - Examples: `Skirt-Physics-HorizontalSway` (holds `-1`, `-2`, `-3`), `FrontHair-Physics-HorizontalSway`, `Head-Rotation`, `Eyes-Expression`.
- **Deformer display name (WarpDeformer and RotationDeformer)**: `<Object>[-Physics]-<Action>[-<Index>]`
  - Follow the same pattern as parameters: omit `-Physics` on structural deformers and omit `-<Index>` on single deformers.
  - Examples: `Skirt-HorizontalSway`, `Face-TurnXY`, `Head-RollZ`, `Body-TurnXY`, `BackHair-Physics-HorizontalSway-1`.
- **Language & consistency**: Match `<Object>`, the physics tag, and `<Action>` to the user's language and the active Cubism Editor UI locale (check built-in parameter display names in `turboism.parameters.structure.read` or built-in presets in `turboism.physics.presets`). Use English display names when Cubism Editor runs in English (`Skirt-Physics-HorizontalSway-1`, `Skirt-Physics-HorizontalSway`, `Skirt-HorizontalSway`), and use the matching localized terms for other Editor locales while keeping the single hyphen (`-`) separator. Never leave default names such as `Param1` or `WarpDeformer1`.

## High-Velocity Turboism MCP Workflow
1. **Import PSD, Clipping Masks, and Auto-Mesh**:
   - Call `turboism.documents.read` to inspect open documents.
   - To import a PSD into a new model (dialog-free): `turboism.files.request_grant` (`mode: "READ"`, `allowedExtensions: ["psd"]`) -> poll `turboism.files.grant_status` -> `turboism.documents.import_psd`.
   - Apply all PSD clipping masks in one atomic batch: `turboism.authoring.masks.import_psd` (`overwritePolicy: "OVERWRITE_EXISTING"`). Adjust or clear individual masks (including inverted masks) with `turboism.authoring.masks.write` (`maskIds: []` clears masks).
   - Generate subdivided ArtMeshes before rigging: `turboism.authoring.meshes.auto_mesh` (`preset: "standard"` or `"deformation"`, with `applyToAll: true`, `partIds`, or `artMeshIds`). Use `turboism.authoring.meshes.replace_geometry` for custom mesh topology.
2. **Spatial Discovery (1 Call)**:
   - Call `turboism.authoring.spatial_summary.read({})` (or pass `partIds` / `nameContains` / `includeArtMeshes: true` / `includeBindings: true`) to get canvas dimensions, exact canvas-space bounding boxes for every Part and Deformer, and active state in one call.
3. **Create Deformer Tree & Reparent in One Batch**:
   - Name every created WarpDeformer and RotationDeformer with the `<Object>[-Physics]-<Action>[-<Index>]` display naming standard (for example `Face-TurnXY`, `Head-RollZ`, `Skirt-HorizontalSway`).
   - Use `turboism.model_objects.apply` with `tempId` aliases and `fitPartIds` so an entire deformer hierarchy and `reparent_part_meshes` execute in a single tool call:
     - `warp_deformer` with `fitPartIds: [...]`, `paddingRatio: 0.15`, `quadTransform: true`, `tempId: "$head"`. Use **high-density conversion grids (`16×16`–`24×24`)** on head, face, features, front/side hair dome, back hair, and neck warps (coarse `3×3`/`4×4` `quadTransform` grids create flat polygonal jaw ledges and mid-hair shelf kinks). Use `4×4`–`8×8` for small rigid accessories/eyes.
     - `rotation_deformer` with `fitPartIds: [...]`, `pivotAnchorX: 0.5`, `pivotAnchorY: 0.1`, `tempId: "$neckRot"`.
     - Child operations reference `parent: { kind: "warp_deformer", id: "$head" }`.
4. **Create Parameters, Parameter Groups & Label Colors**:
   - Inspect existing groups/parameters with `turboism.parameters.structure.read({})` or resource `turboism://active/model/parameters`.
   - Use `turboism.parameters.apply` for `create_group` (with optional native `labelColor` and optional palette `labelTextColor`), `rename_group`, `delete_group`, `move_to_group`, `set_group_label_color`, `set_parameter_label_text_color`, `combine`, `uncombine`, and `create` / `create_many` (with optional `groupId`, `type: "normal" | "blend_shape"`, `repeat: true|false`).
   - Color values accept `"default"`/`"none"`, presets (`"red"`, `"orange"`, `"yellow"`, `"green"`, `"blue"`, `"purple"`, `"gray"`), `#RRGGBB[#AA]`, or `{type, preset|hex|red,green,blue,alpha?}`.
   - Enforce the display naming standard on every parameter (`<Object>[-Physics]-<Action>[-<Index>]`) and enclosing parameter group folder (`<Object>[-Physics]-<Action>`), placing multi-stage parameters inside their matching group folder.
5. **Bind & Author Ordinary Keyforms in Batches (`keyforms.manage`)**:
   - Use `turboism.authoring.keyforms.manage` (up to 256 operations in one Undo transaction; consecutive edits on the same object are auto-batched into one native write):
     - `create_points`: binds parameter keys (e.g. `[-30, 0, 30]`).
     - **`subdivide_warp`**: losslessly upsamples an existing coarse `WarpDeformer` (`rows`, `columns` in `1..64`, optional `quadTransform: true`) while bilinearly resampling ALL stored ordinary keyforms and BlendShape morph targets in one Undo transaction. Always subdivide coarse (`< 12×12`) head, face, features, hair, and neck warps to **`16×16`–`24×24`** before running `project_head_3d` (you can place `subdivide_warp` immediately before `project_head_3d` in the same `keyforms.manage` batch).
     - **`project_head_3d` (PREFERRED for 9-axis Head XY/XYZ)**: projects all non-default head-axis keyforms using an aligned 3D anime head-and-neck reference mesh (`headReference: {preset: "anime_standard"|"anime_chibi"|"anime_sharp" | referenceId, landmarks: {centerX, faceHalfWidth, eyeY, chinY, neckBaseY?}, yawDeg?: 34, pitchDeg?: 26, rollDeg?: 14}`). Evaluates live ancestor `WarpDeformer` displacements and preserves ancestor `RotationDeformer` corner tilt automatically so nested hierarchies (`Face_XY -> Features_XY -> Nose_XY`) write exact residual deltas with zero double-transform (handles `WARP_NORMALIZED` child deformers seamlessly) and auto-maps bound `ParamAngleX/Y/Z` when `axes` is omitted. Apply per anatomical `layer`: `face` (studio anime cheek S-curve, shifted chin apex convergence, and `Y+30` vertical foreshortening), `features` (fold-free 3D frontal perspective: near eye stays compact ~0.85x while sweeping across face to expose near cheek skin, far eye compresses ~0.58x), `nose` (strongest forward profile apex), `ears` (asymmetric far-ear tuck + near-ear follow), `hair_front` & `hair_side` (unified cohesive 3D spherical hair dome so bangs and cheek-framing side locks wrap together cleanly—prefer projecting a shared `Hair_Front_Side_XY` dome warp at `20×20`!), `hair_back` (skull-sealed crown with down-tilt cranium drop + graceful lower opposite parallax swing), `neck` (collar pinned at `neckBaseY`, smooth upper stretch on diagonal up-tilts), and `head_rotation` (spherical 3D cross-axis diagonal tilt `∓3.6°` on up-corners / `±4.2°` on down-corners on a `RotationDeformer` bound to `ParamAngleX/Y` — keep `Head_Z_Rot` separate for `ParamAngleZ`). Neutralize unused macro wrappers (`layer: "head_macro", strength: 0`) before projecting child layers. To use a user's external `.glb`/`.obj` 3D head model, obtain a READ grant (`allowedExtensions: ["glb", "obj"]`) and call `turboism.authoring.head3d.load` to obtain a session `referenceId`.
     - `project_head_volume`: ellipsoidal dome fallback for torso/body XY (`Body_Warp_XY`) or standalone props (accepts optional `profile.anchorBottom: 0..1`).
     - `adjust_warp` / `adjust_mesh` / `adjust_rotation`: address cells with compact `coordinates: {"ParamAngleX": 30, "ParamAngleY": 0}` (omitted axes default to parameter default). **Default `fromDefault: true`** computes from the default keyform and replaces prior edits (set `fromDefault: false` to stack onto the current keyform). Supported `transform` fields (`units: "relative"` scales `translate` / `bend` / `sculpt` `dx/dy` by target bbox width/height and interprets `pivotX/Y` in `[0..1]`; always use `units: "relative"` on `WARP_NORMALIZED` child deformers):
       - `perspective: {x, y}` (`[-0.75, 0.75]`): fold-free 2.5D cylindrical foreshortening (`x: +0.30..+0.42` for `AngleX=+30` shifts midline `+X`, compresses far eye/cheek horizontally to ~65%–70%, widens near side; `y: -0.20..-0.30` for `AngleY=+30` shifts midline up and compresses forehead).
       - `sculpt: [{u, v, radius|radiusX|radiusY, dx, dy}]`: smooth raised-cosine local brushes in normalized `[0..1]` bbox space (`u=0` left..`1` right, `v=0` top..`1` bottom; weight `0` outside radius). Use for anime far-cheek S-contour, U/V chin curves, **pinned-bottom neck tracking** (`v: 0, radiusX: 1.2, radiusY: 0.95` moves top of neck with chin in X & Y while locking bottom edge `v=1` inside the collar), and **pinned-top back hair** (`v: 0.85, radiusY: 0.80` swings lower hair while locking crown `v=0`).
       - `taper: {top, bottom, left, right}`: **positive scale multipliers centered at `1.0`** (`0.90` = shrink 10%, `1.10` = expand 10%; NEVER pass deltas around `0`!). `top`/`bottom` scale X width; `left`/`right` scale Y height.
       - `bend: {archY, bendX}` (latitude arch on features/mouth), `scale`, `shear`, `rotateDeg`, `translate`, `mirrorXFrom` (auto-flips Warp columns to keep positive Jacobian), or explicit partial deltas (`controlPointDeltas`, `positionDeltas`, `drawOrder`, `opacity`).
     - **Neck & Face 3D Quality Checklist**: Always bind `Neck_Warp` to **both `ParamAngleX` and `ParamAngleY`** (not only `ParamAngleZ`) and run `project_head_3d` (`layer: "neck"`) so the upper neck tracks the 3D head-neck joint while the collar (`neckBaseY`) stays pinned. After `project_head_3d`, stack character-specific refinements (bangs, ribbons, cheek polish) using `adjust_warp` with `fromDefault: false` and `sculpt` brushes.
     - `adjust_mesh` supports `opacity` and `drawOrder` on both default and non-default keyforms in the same batch.
   - Run `turboism.validation.check` (`kind: "warp_deformer"`, `all: true`) to catch folded quads or slope spikes before visual QA.
6. **Author Blend Shapes (Physics Wave Chains & Opacity Toggles)**:
   - Blend Shapes coexist with ordinary Head/Body XYZ bindings on the same ArtMesh or WarpDeformer with zero Cartesian keyform explosion.
   - Read bound Blend Shapes with `turboism.authoring.blend_shapes.read` (`includeGeometry: false` for fast summary).
   - Batch-bind and edit up to 128 Blend Shape targets in one Undo transaction with `turboism.authoring.blend_shapes.apply`: auto-binds keys (use `[-30, 0, +30]` for studio physics outputs), supports `transform` including **`wave: {axis: "x"|"y"|"squash", anchor: "top"|"bottom"|"center", stage: 1|2|3, amplitude, flare?}`** (stage 1 = primary root-pinned swing, stage 2 = delayed S-wave follow-through, stage 3 = tip whip; `axis: "y"` with `flare` for vertical hair/chest bounce; `axis: "squash"` for jelly eyes/soft body), `sculpt`, `perspective`, `units: "relative"`, `pointDeltas`/`pointOverrides`, `opacity`, and `weightLimits`.
   - Update static appearance (`visible`, `locked`, `culling`, `opacity`, `drawOrder`, `invertedMask`, `colorComposition`, `multiplyColor`, `screenColor`), native `labelColor` (`parameter_group`, `part`, `warp_deformer`, `rotation_deformer`, `art_mesh`), and optional palette `labelTextColor` (including `parameter`) via `turboism.authoring.properties.read` / `write`.
7. **Configure Studio 120 FPS Physics Pendulums (`physics.apply`)**:
   - Inspect existing groups with `turboism.physics.read({})`.
   - **Preset-first policy (mandatory)**: call `turboism.physics.presets({action: "list"})` first. Prefer a built-in or saved `inputPreset` (Head, Body, Chest) with a `pendulumPreset` (2-stage Hair, 3-stage Hair, Light Cloth, Heavy Cloth, Small Chest, Large Chest). Create a custom preset only when the character design explicitly demands it.
   - **Multi-stage hair physics (mandatory)**: drive front hair, side hair, back hair, long tails, and ahoge with chained 2-stage or 3-stage pendulums (for example `##CUB3-1532` and `##CUB3-1533`). Map progressive outputs through `vertexIndex: 1, 2, 3` -> `ParamHairFront/2/3`, `ParamHairSide/2/3`, `ParamHairBack/2/3`, `ParamHairBackY/2/3`. Never ship single-stage rigid hair.
   - Create `type: "blend_shape"` physics output parameters (`range: [-30, 30], default: 0`) via `turboism.parameters.apply`, author their progressive 3-stage wave targets via `blend_shapes.apply` (`transform.wave` stages 1/2/3), and drive them via `turboism.physics.apply` (`settingFps: 120`, `gravityY: 1.0`):
     - **Front/Side Hair (`4-node`, `y: 0/10/20/28`, `mobility: 0.93/0.93/0.92`, `delay: 0.93/0.92/0.90`, `accel: 1.0/1.0/0.8`)**: inputs `ParamAngleX` (`X`, 70), `ParamAngleZ` (`ANGLE`, 70), `ParamBodyAngleX` (`X`, 30), `ParamBodyAngleZ` (`ANGLE`, 30) -> outputs `ParamHairFront/2/3` (`vertexIndex: 1/2/3`, `scale: 34/36/29`).
     - **Back Hair X & Y (`4-node`, `mobility: 0.94/0.92/0.92`, `delay: 0.93/0.93/0.90`)**: X driven by Head/Body X+Z -> `ParamHairBack/2/3` (`scale: 38/40/32`); Y driven by `ParamAngleY` (`ANGLE`, 70) -> `ParamHairBackY/2/3` (`scale: 38/40/32`).
     - **Jelly Eyes L/R (`3-node`, `y: 0/10/18`, `mobility: 0.95/0.94`, `delay: 0.80`, `accel: 1.5`)**: input `ParamEyeLOpen`/`ParamEyeROpen` (`X`, 100, `reverse: true`) -> outputs `ParamEyeJellyPhyXL/YL`, `ParamEyeHighlightPhyXL/YL` (`vertexIndex: 1/2`, `scale: 14/10`).
     - **Chest V/H (`4-node` V + `2-node` H, `delay: 0.80`, `accel: 1.5`)**: inputs `ParamBodyAngleX` (`X`, 70), `ParamBodyAngleZ` (`X`, 30), `ParamBreath` (`ANGLE`, 100) -> outputs `ParamBreastV/2/3` (`scale: 40/40/30`), `ParamBreastH` (`scale: 40`).
     - **Skirt/Ribbons/Sleeves (`4-node`, `mobility: 0.87`, `delay: 0.93/0.93/0.90`)**: inputs `ParamBodyAngleX` (`X`, 100), `ParamBodyAngleZ` (`ANGLE`, 100) -> outputs `ParamSkirtXPhy/2/3` (`scale: 42/54/45`).
     - **Augmented Physics (Elastic Follow-Through)**: optionally drive subtle secondary torso counter-twist, ear flutter, hat inertia, or cheek bounce with damped pendulums taking `ParamAngleX/Y/Z` so rapid head stops settle organically.
   - **Pendulum segment length (mandatory)**: set a positive `length` (`> 0`) on every moving node (`index >= 1`). Never pass `radius: 0` or `length: 0`.
   - **Output weight and boosted scale (mandatory)**: set output `weight` to `100` for primary physics channels. Never leave `scale` at the raw `1.0`. Set `autoBoostOutput: true` on `turboism.physics.apply`, or run `turboism.physics.simulate({action: "boost_output"})` (Cubism Increase Output / `导出调整(提升)`). Verify that peak `maxOutputPercent` reaches about 80–100%; run `reduce_output` when it exceeds 115%.
   - Inspect and tune the live simulator with `turboism.physics.simulate` (sweeps, output calibration, `.physics3.json` export and import) and `turboism.physics.window` (preview toggles, playback, cursor tracking, playlists, and scene groups).
8. **Visual QA Loop (`render.pose_grid`) & Export**:
   - Call `turboism.render.pose_grid` with `width`, `height`, optional `crop` (**in output pixel coordinates `[0..width-1]`, NOT canvas pixels**; keep `width * height * poses.length <= 4,194,304`, e.g., 3–4 poses per `1024×1024` call or 9 poses at `640×640`), and up to 9 `poses` (up to 24 axes, e.g. `{label: "default", values: {}}` or `{label: "HeadR", values: {"ParamAngleX": 30}}`). Omit `expectedState` unless strict CAS is needed (each scan updates `historyRevision` when setting/restoring parameters). Parameters restore automatically and image buffers auto-release after returning the PNG blocks.
   - **3D Head Reference Visual Overlay**: Pass `headReference: {preset: "anime_standard" | referenceId, mode: "overlay" | "side_by_side" | "reference_only", landmarks: {centerX, faceHalfWidth, eyeY, chinY, neckBaseY?}}` to `render.pose_grid` to superimpose or display side-by-side the shaded 3D anime head silhouette, facial midline, eye-line, mouth-line, and collar anchor directly over every pose frame, plus numeric landmark diagnostics (`farToNearHalfRatio`, `chinCanvas`, `noseCanvas`) on each frame.
   - Inspect renders for seams, clipping, folds, detached hair/neck, cheek flatness, or inverted signs—always include composite stress poses (**half-blink `ParamEyeLOpen/ROpen = 0.3`** and **diagonal wide-open mouth `ParamAngleX/Y = ±30` + `ParamMouthOpenY = 1.0`**); iterate with `project_head_3d` (`strength`/`yawDeg`/`pitchDeg`) or stacked `adjust_warp` (`fromDefault: false`, `sculpt`) until every pose is clean.
   - Inspect or pack texture atlases via `turboism.atlas.read` -> `plan` -> `apply` -> `result`, save the open project with `turboism.editor_commands.execute({kind: "direct", commandId: "save"})`, or save to a new path with `turboism.documents.save_as`.
   - Continue executing tool calls until the requested milestone is fully verified; avoid stopping mid-workflow with narration-only responses.

## Fine Facial Rigging & Production Guardrails
Author local facial expressions before Head XYZ turns, and enforce these high-value Cubism invariants:
- **Eyes (`2×2` Open × Smile + Anti-Sclera-Bleed)**: Couple `ParamEyeLOpen/ROpen` (`0..1`, optional `1.2..1.5`) with `ParamEyeLSmile/RSmile` (`0..1`); author `0` closure first with sclera tucked fully inside the lash line, and add a **`0.2–0.35` mid-blink keyform**. On `SDK 4.0+`, bond lash inner edges to the sclera with **Glue** (`turboism.glues.write`) or use **Reversed Masks** (`invertedMask: true`) instead of flat skin patches. Add subtle eyelid follow-through on `ParamEyeBallX/Y`.
- **Eyebrows**: Separate `ParamBrowLY/RY` + `LX/RX` (outer displacement deformer) from `ParamBrowLAngle/RAngle` + `LForm/RForm` (inner bend deformer or ArtMesh).
- **Mouths (`3×3`/`3×4` Chart, Blend Shape `AIUEO`, or VBridger)**:
  - General VTS: combine `ParamMouthForm` (`-1, 0, +1`) × `ParamMouthOpenY` (`0, 0.5, 1.0`; optional `0.15`) covering smile/neutral/frown closed, `I/E`, `U`, `O`, and `A`.
  - Cubism 5 Vowels: author `A/I/U/E/O` as `Blend Shape` parameters with **`weightLimits`** (`blend_shapes.apply`).
  - VBridger ARKit: layer `JawOpen`, `MouthFunnel`, `MouthPressLipOpen`, `MouthPuckerWiden`, `MouthX`, `MouthShrug`, `CheekPuffL/R`, and `TongueOut` (drive additive offsets with `Blend Shape` + damped follow-through physics).
- **Mesh, Glue, Mask & Expression Rules**:
  - **Double-row sandwich meshing**: Place two parallel vertex rows hugging both sides of thin dark strokes (lashes, lips, jawlines); avoid single-row centerlines and sliver triangles.
  - **Dual-track lip anchoring**: Lock outer lip-cover skin with a stationary boundary anchor when bending lip lines, and match hidden closed lower-lip arcs to the upper lip.
  - **Rigid rotation & Glue safety**: Use `RotationDeformer` for rigid arcs (keep Extended Interpolation `<= 10` points, spacing `>= 0.03`). Always unbind **Glue** before adding or deleting vertices. Keep unique mask combinations `<= 36` (Web/Native) and never mask with full-body textures.
  - **Profile line fading & `.exp3.json` blink rule**: Fade front chin/nostril accents via `Opacity` as `|ParamAngleX| -> 30`. In `.exp3.json`, always use **`Multiply`** (never positive `Add`) on `ParamEyeLOpen/ROpen` so tracked blinks close cleanly, and keep `ParamMouthOpenY` and `ParamEyeBallX/Y` at `0`.

## Eye Blink Secondary Motion & Polish
Layer secondary blink micro-motions on **Blend Shape parameters** (`type: "blend_shape"`, SDK `5.0+`) on top of base `ParamEyeLOpen/ROpen` and `ParamEyeLSmile/RSmile` so orbital follow-through and lash rebound never pollute `ParamAngleX/Y` Cartesian keyforms:
- **Orbital Skin & Blush Follow-Through**: Add an eye-socket `WarpDeformer` (brow + upper lid + under-eye) and a cheek-blush `WarpDeformer` on Blend Shapes so the brow dips gently and under-eye/blush flesh lifts and compresses during blink closure and `EyeSmile`.
- **Per-Cluster Lower Lashes & Upper Accents**: Give each lower eyelash cluster (3–4 per eye) a root-anchored `RotationDeformer` for staggered downward/outward blink flutter; wrap upper-lash sparkles/inner tufts in a compact `2×2` `WarpDeformer` so highlights stay locked to the closing lash curve.
- **Upper Eyelash Arc Preservation**: Linear open-to-closed interpolation collapses upward-swept lash tips mid-blink. In Cubism Editor, use `Extended Interpolation` (`Ellipse Interpolation`, `Points: 2–3`, `Scale: 1.0`) and `Deform Path` on the main lash; in Turboism MCP, bind explicit intermediate keys (`[0.0, 0.35, 0.7, 1.0]`) and author curved `bend`/`sculpt` arcs on `0.35` and `0.7` to preserve lash length and crescent smoothness.
- **Concentric Iris & Jelly Rebound**: Author concentric radial rings on the iris ArtMesh (`meshes.replace_geometry`), wrap key catchlights in a `2×2` Blend Shape `WarpDeformer`, apply `blend_shapes.apply` (`wave` `axis: "squash", anchor: "center"`), and drive jelly-eye rebound with a `3-node` 120 FPS pendulum taking `ParamEyeLOpen/ROpen` (`reverse: true`).
- **Bilateral Eye QA**: Render tight eye crops via `render.pose_grid` across Neutral Open (`1.0`), Mid-Blink (`0.7`, `0.35`), Normal Closed (`0.0`), Smiling Closed (`EyeOpen = 0.0, EyeSmile = 1.0`), and Happy Open + Mouth Open (`MouthOpenY = 1.0`).
