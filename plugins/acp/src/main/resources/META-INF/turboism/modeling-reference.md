# Live2D Cubism Modeling Reference (Turboism MCP)

## Recommended Deformer Hierarchy
Organize character layers under a clean parent-child deformer tree so body motion carries the head, and head motion carries facial features, hair, and accessories:

```text
Body_Rot_Z (RotationDeformer, pivot at pelvis/waist center)
└── Body_Warp_XY (WarpDeformer 4x4, bounds around full torso + hips + shoulders)
    ├── Skirt_Legs_Warp (skirt/lower body follow-through + physics BlendShapes)
    ├── Neck_Rot_Z (RotationDeformer, pivot at neck base)
    │   └── Head_Rot_Z (RotationDeformer, pivot at mid-neck / jaw base)
    │       └── Head_Warp_XY (WarpDeformer 4x4, bounds around full head + hair)
    │           ├── Face_Warp_XY (WarpDeformer 3x3, face base + blush + nose + ears)
    │           ├── Eyes_Warp_XY (WarpDeformer 3x3, left/right eyes + brows)
    │           ├── Mouth_Warp_XY (WarpDeformer 3x3, mouth + oral cavity)
    │           ├── Hair_Front_Warp_XY (WarpDeformer 3x3, bangs + ahoge)
    │           ├── Hair_Side_Warp_XY (WarpDeformer 3x3, side hair locks)
    │           └── Hair_Back_Warp_XY (WarpDeformer 3x3, back hair — moves opposite to face on X/Y)
    └── UpperBody_Warp (torso, chest, collar, ribbons, arms, sleeves)
```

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

## High-Velocity Turboism MCP Workflow
1. **Import PSD, Clipping Masks, and Auto-Mesh**:
   - Call `turboism.documents.read` to inspect open documents.
   - To import a PSD into a new model (dialog-free): `turboism.files.request_grant` (`mode: "READ"`, `allowedExtensions: ["psd"]`) -> poll `turboism.files.grant_status` -> `turboism.documents.import_psd`.
   - Apply all PSD clipping masks in one atomic batch: `turboism.authoring.masks.import_psd` (`overwritePolicy: "OVERWRITE_EXISTING"`). Adjust or clear individual masks (including inverted masks) with `turboism.authoring.masks.write` (`maskIds: []` clears masks).
   - Generate subdivided ArtMeshes before rigging: `turboism.authoring.meshes.auto_mesh` (`preset: "standard"` or `"deformation"`, with `applyToAll: true`, `partIds`, or `artMeshIds`). Use `turboism.authoring.meshes.replace_geometry` for custom mesh topology.
2. **Spatial Discovery (1 Call)**:
   - Call `turboism.authoring.spatial_summary.read({})` (or pass `partIds` / `nameContains` / `includeArtMeshes: true` / `includeBindings: true`) to get canvas dimensions, exact canvas-space bounding boxes for every Part and Deformer, and active state in one call.
3. **Create Deformer Tree & Reparent in One Batch**:
   - Use `turboism.model_objects.apply` with `tempId` aliases and `fitPartIds` so an entire deformer hierarchy and `reparent_part_meshes` execute in a single tool call:
     - `warp_deformer` with `fitPartIds: [...]`, `paddingRatio: 0.15`, `rows: 3`, `columns: 3`, `quadTransform: true`, `tempId: "$head"`.
     - `rotation_deformer` with `fitPartIds: [...]`, `pivotAnchorX: 0.5`, `pivotAnchorY: 0.1`, `tempId: "$neckRot"`.
     - Child operations reference `parent: { kind: "warp_deformer", id: "$head" }`.
4. **Create Parameters & Parameter Groups**:
   - Inspect existing groups/parameters with `turboism.parameters.structure.read({})` or resource `turboism://active/model/parameters`.
   - Use `turboism.parameters.apply` for `create_group`, `rename_group`, `delete_group`, `move_to_group`, `combine`, `uncombine`, and `create` / `create_many` (with optional `groupId`, `type: "normal" | "blend_shape"`, `repeat: true|false`).
5. **Bind & Author Ordinary Keyforms in Batches (`keyforms.manage`)**:
   - Use `turboism.authoring.keyforms.manage` (up to 256 operations in one Undo transaction; consecutive edits on the same object are auto-batched into one native write):
     - `create_points`: binds parameter keys (e.g. `[-30, 0, 30]`).
     - `project_head_volume`: projects all non-default 3x3 or 3x3x3 Head/Body XY(Z) WarpDeformer keyforms in one operation using a fold-safe 3D ellipsoidal dome (auto-fits `profile` with safe rim margin when omitted; pass `profile: {anchorBottom: 0.5..0.85}` when the deformer extends to the neck junction so the base stays steady).
     - `adjust_warp` / `adjust_mesh` / `adjust_rotation`: address cells with compact `coordinates: {"ParamAngleX": 30, "ParamAngleY": 0}` (omitted axes default to parameter default). **Default `fromDefault: true`** computes from the default keyform and replaces prior edits (set `fromDefault: false` to stack onto the current keyform). Supported `transform` fields (`units: "relative"` scales `translate` / `bend` / `sculpt` `dx/dy` by target bbox width/height and interprets `pivotX/Y` in `[0..1]`; always use `units: "relative"` on `WARP_NORMALIZED` child deformers):
       - `perspective: {x, y}` (`[-0.75, 0.75]`): fold-free 2.5D cylindrical foreshortening (`x: +0.30..+0.42` for `AngleX=+30` shifts midline `+X`, compresses far eye/cheek horizontally to ~65%–70%, widens near side; `y: -0.20..-0.30` for `AngleY=+30` shifts midline up and compresses forehead).
       - `sculpt: [{u, v, radius|radiusX|radiusY, dx, dy}]`: smooth raised-cosine local brushes in normalized `[0..1]` bbox space (`u=0` left..`1` right, `v=0` top..`1` bottom; weight `0` outside radius). Use for anime far-cheek S-contour, U/V chin curves, **pinned-bottom neck tracking** (`v: 0, radiusX: 1.2, radiusY: 0.95` moves top of neck with chin in X & Y while locking bottom edge `v=1` inside the collar), and **pinned-top back hair** (`v: 0.85, radiusY: 0.80` swings lower hair while locking crown `v=0`).
       - `taper: {top, bottom, left, right}`: **positive scale multipliers centered at `1.0`** (`0.90` = shrink 10%, `1.10` = expand 10%; NEVER pass deltas around `0`!). `top`/`bottom` scale X width; `left`/`right` scale Y height.
       - `bend: {archY, bendX}` (latitude arch on features/mouth), `scale`, `shear`, `rotateDeg`, `translate`, `mirrorXFrom` (auto-flips Warp columns to keep positive Jacobian), or explicit partial deltas (`controlPointDeltas`, `positionDeltas`, `drawOrder`, `opacity`).
     - **Neck & Face 3D Quality Checklist**: Always bind `Neck_Warp` to **both `ParamAngleX` and `ParamAngleY`** (not only `ParamAngleZ`), stretching/leaning the neck top (`v=0`) seamlessly under the chin when looking up (`Y=+30`), down (`Y=-30`), and left/right (`X=±30`). Combine `perspective` + `sculpt` on `Face_Warp_XY` and `Features_Warp_XY` so 3/4 faces have true horizontal foreshortening and cheek volume instead of flat slides.
     - `adjust_mesh` supports `opacity` and `drawOrder` on both default and non-default keyforms in the same batch.
   - Run `turboism.validation.check` (`kind: "warp_deformer"`, `all: true`) to catch folded quads or slope spikes before visual QA.
6. **Author Blend Shapes (Geometry + Opacity Toggles)**:
   - Blend Shapes coexist with ordinary parameter bindings on the same ArtMesh or WarpDeformer.
   - Read bound Blend Shapes with `turboism.authoring.blend_shapes.read` (`includeGeometry: false` for fast summary).
   - Batch-bind and edit up to 128 Blend Shape targets in one Undo transaction with `turboism.authoring.blend_shapes.apply`: auto-binds all batch keys (e.g. `[-1, 0, +1]`), supports `transform` (including `units: "relative"`), `pointDeltas`/`pointOverrides`, full `geometry` (`DELTA` or `TARGET`), keyform `opacity` (`0..1` for visibility toggles on WarpDeformers or ArtMeshes such as eye highlights, blush, outfit/accessory swaps), and `weightLimits`.
   - Update static appearance (`visible`, `locked`, `culling`, `opacity`, `drawOrder`, `invertedMask`, `colorComposition`, `multiplyColor`, `screenColor`) via `turboism.authoring.properties.write`.
7. **Configure Physics Pendulums (`physics.apply`)**:
   - Inspect existing groups with `turboism.physics.read({})`.
   - Add or update hair, chest, skirt, eye, and accessory pendulum chains with `turboism.physics.apply` (`mode: "upsert" | "replace" | "delete"`, `gravityX/Y`, `windX/Y`, `settingFps`, `groups` with `inputs`, `outputs`, and `vertices`).
8. **Visual QA Loop (`render.pose_grid`) & Export**:
   - Call `turboism.render.pose_grid` with `width`, `height`, and up to 9 `poses` (up to 24 axes, e.g. `{label: "default", values: {}}` or `{label: "HeadR", values: {"ParamAngleX": 30}}`). Omit `expectedState` unless strict CAS is needed (each scan updates `historyRevision` when setting/restoring parameters). Parameters restore automatically and image buffers auto-release after returning the PNG blocks.
   - Inspect renders for seams, clipping, folds, detached hair/neck, or inverted signs; iterate until every pose is clean.
   - Inspect or pack texture atlases via `turboism.atlas.read` -> `plan` -> `apply` -> `result`, save the open project with `turboism.editor_commands.execute({kind: "direct", commandId: "save"})`, or save to a new path with `turboism.documents.save_as`.
   - Continue executing tool calls until the requested milestone is fully verified; avoid stopping mid-workflow with narration-only responses.
