# Live2D Cubism Modeling Reference (Turboism MCP)

## Recommended Deformer Hierarchy
Organize character layers under a clean parent-child deformer tree so body motion carries the head and head motion carries facial features and hair:

```text
Body_Rot_Z (RotationDeformer, pivot at pelvis/waist center)
└── Body_Warp_XY (WarpDeformer 4x4, bounds around full torso + hips + shoulders)
    ├── LowerBody_Warp (optional, skirt/legs follow-through)
    ├── Neck_Rot_Z (RotationDeformer, pivot at neck base)
    │   └── Head_Rot_Z (RotationDeformer, pivot at mid-neck / jaw base)
    │       └── Head_Warp_XY (WarpDeformer 4x4, bounds around full head + hair)
    │           ├── Face_Warp_XY (WarpDeformer 3x3, face base + blush + nose)
    │           ├── Eyes_Warp_XY (WarpDeformer 3x3, left/right eyes + brows)
    │           ├── Mouth_Warp_XY (WarpDeformer 3x3, mouth + oral cavity)
    │           ├── Hair_Front_Warp_XY (WarpDeformer 3x3, bangs + ahoge)
    │           ├── Hair_Side_Warp_XY (WarpDeformer 3x3, side hair locks)
    │           └── Hair_Back_Warp_XY (WarpDeformer 3x3, back hair — moves opposite to face on X/Y)
    └── UpperBody_Warp (torso, chest, arms, sleeves, collar)
```

## Standard Parameter Sign Conventions
- `ParamAngleX` (-30..30): negative = head turns left, positive = head turns right. Front facial features shift toward +X on positive AngleX; back hair shifts slightly toward -X (parallax).
- `ParamAngleY` (-30..30): negative = head tilts down, positive = head tilts up. Front facial features shift upward on positive AngleY; back hair shifts slightly downward.
- `ParamAngleZ` (-30..30): head roll/tilt around the neck pivot.
- `ParamBodyAngleX` (-10..10): torso turns/leans left (-) or right (+).
- `ParamBodyAngleY` (-10..10): torso leans forward/down (-) or back/up (+).
- `ParamBodyAngleZ` (-10..10): upper body tilts sideways around the waist/hip pivot.

## High-Efficiency Turboism MCP Workflow
1. **Import PSD, Clipping Masks, and Auto-Mesh**:
   - Call `turboism.documents.read` to inspect open documents.
   - To import a PSD into a new model (dialog-free): `turboism.files.request_grant` (`mode: "READ"`, `allowedExtensions: ["psd"]`) -> poll `turboism.files.grant_status` -> `turboism.documents.import_psd` -> re-run `turboism.documents.read`.
   - To import all PSD clipping-mask relationships in one single-Undo batch: call `turboism.authoring.masks.import_psd` (`overwritePolicy: "SKIP_EXISTING"` or `"OVERWRITE_EXISTING"`).
   - To generate texture-contour ArtMeshes before rigging: call `turboism.authoring.meshes.auto_mesh` (`preset: "light" | "standard" | "heavy" | "deformation"`, with `applyToAll: true`, `partIds`, or `artMeshIds`) to invoke Cubism's native Auto-Mesh generator, or `turboism.authoring.meshes.replace_geometry` for custom LLM self-meshing (auto UV projection + auto Delaunay triangulation).
   - To open an existing CMO3: `turboism.files.request_grant` (`allowedExtensions: ["cmo3"]`) -> `turboism.documents.open`.
2. **Spatial Discovery (1 Call)**:
   - Call `turboism.authoring.spatial_summary.read({})` to get the model bounding box, every Part's aggregated bounding box, existing deformers, and active 6-field `state`. Never read hundreds of ArtMeshes individually just to find coordinates.
3. **Create Deformers & Bulk Reparent**:
   - Use `turboism.model_objects.apply` with `create` (`warp_deformer` with explicit `originX`, `originY`, `width`, `height`, `rows`, `columns`, `quadTransform: true`; `rotation_deformer` with explicit `originX`, `originY`, `angle: 0`, `scale: 1`).
   - Use `reparent_part_meshes` in `turboism.model_objects.apply` to move all ArtMeshes of a group of Parts under a deformer in one operation.
4. **Bind Parameters (Ordinary Grid)**:
   - Read parameters via `turboism.parameters.structure.read` (gives native `guid` and range for each parameter).
   - Read deformer snapshot via `turboism.authoring.warps.read` or `rotations.read`.
   - Call `turboism.authoring.bindings.initialize_plan` -> `turboism.authoring.bindings.initialize` (up to 3 axes, e.g., 3x3 for XY or 3x3x3 = 27 cells for XYZ).
5. **Plan & Write Keyforms**:
   - Re-read `warps.read` / `rotations.read` to get the fresh `snapshotId`.
   - For Head/Body 3D volume turns, use `turboism.rig.warp.plan` with `policy: "PROJECT_HEAD_VOLUME_FROM_DEFAULT"` and explicit `headVolume` (`centerX`, `centerY`, `radiusX`, `radiusY`, `depth`, `cameraDistance`).
   - For parallax shifts, shears, and secondary parts, use `turboism.rig.warp.plan` with `policy: "REPLACE_CONTROLS_FROM_DEFAULT"` and landmark `anchors`.
   - For RotationDeformers (Z tilt), use `turboism.rig.rotation.plan` with `policy: "REPLACE_ANGLE_FROM_DEFAULT"`.
   - Validate proposed warp edits with `turboism.validation.warp` (check zero folds), then commit via `turboism.authoring.keyforms.write`.
6. **Visual QA Loop**:
   - Call `turboism.render.state` -> `turboism.render.pose_grid` (up to 9 poses, e.g. 3x3 Head XY grid or XYZ extremes) with `restorePolicy: "always"`.
   - Inspect rendered images for clipping, folds, detached neck/hair, or inverted signs; iterate until clean, then release retained images with `turboism.render.pose_grid.release`.
7. **Target SDK, Advanced Features, and Official Manual**:
   - Always respect the active Target SDK constraint (e.g., Inverted Masks require SDK 4.0+, Multiply/Screen colors require SDK 4.2+, Blend Shapes require SDK 5.0+).
   - Use `turboism.glues.*` for seam stitching, `turboism.authoring.skinning.inspect`/`apply` for RotationDeformer-chain Skinning, `turboism.authoring.blend_shapes.read`/`bind`/`write` for Blend Shape authoring, `turboism.rig.advanced.capabilities` for Cubism 5.x feature discovery, and `turboism.parameters.apply` to define normal, repeat (`repeat: true`), or blend-shape (`type: "blend_shape"`) parameters.
   - When encountering unfamiliar Live2D Cubism concepts (such as Glue, Skinning, Extended Interpolation, Blend Shapes, Repeat parameters, Auto Facial Motion, Auto Sway Motion, or 3D Rotation Expression), consult the official Live2D Cubism Editor Manual before authoring.
