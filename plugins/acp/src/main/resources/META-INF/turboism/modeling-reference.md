# Live2D Cubism Modeling Reference (Turboism MCP)

## 1. Anatomical Deformer Hierarchy & Depth Parallax
Organize character layers under one top-down parent-child deformer tree before authoring any keyforms so body motion carries the head, and head motion separates foreground depth (`Nose` -> `Features` -> `Face`) from rear planes (`Ears`, `Back Hair`):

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

- **Strict Depth Separation**: Never merge `Nose` and `Ears` into `Face_Warp_XY`; opposite parallax directions destroy 2.5D head turns.
- **Motion-Parent / Physics-Child & Padding**: Keep angle-tracking (`XY`) deformers above secondary physics deformers (or layer physics via `Blend Shape`). Keep limb `RotationDeformer` chains inside `UpperBody_Warp` / `Breath_Warp` so breathing lifts shoulders without stretching arm proportions. Pad every `WarpDeformer` `6%–15%` beyond its children (`paddingRatio: 0.08..0.15`).

## 2. Coordinate Signs & Standard Parameters
Cubism native canvas coordinates are **Y-down** (`+X` right, `+Y` down; head near smaller `Y`, feet near larger `Y`):
- `ParamAngleX` (-30..30): negative = head turns left, positive = head turns right. Front features shift `+X` on `+AngleX`; ears and back hair shift `-X` (parallax).
- `ParamAngleY` (-30..30): negative = head tilts down, positive = head tilts up. Front features shift **`-Y`** (upward) on `+AngleY`; ears and back hair shift **`+Y`** (downward). `project_head_volume` uses positive `degreesPerParameterUnit` on `PITCH` to match this convention.
- `ParamAngleZ` (-30..30): head roll/tilt around the neck pivot.
- `ParamBodyAngleX` (-10..10): torso turns/leans left (-) or right (+).
- `ParamBodyAngleY` (-10..10): torso leans down/forward (-) or up/back (+).
- `ParamBodyAngleZ` (-10..10): upper body tilts sideways around the waist/hip pivot.
- `ParamEyeLOpen` / `ParamEyeROpen` (0..1, default 1): 0 = closed, 1 = open (optional `1.2..1.5` wide open).
- `ParamEyeLSmile` / `ParamEyeRSmile` (0..1, default 0): 1 = smiling upward crescent.
- `ParamMouthOpenY` (0..1, default 0) and `ParamMouthForm` (-1..1, default 0 or 1): mouth opening and smile/frown width.
- `ParamBreath` (0..1, default 0): subtle chest/shoulder rise and breathing expansion.

## 3. Mandatory Display Naming Standard
Use one hyphen-delimited naming pattern for all created or renamed display `name` fields (never leave defaults such as `Param1` or `WarpDeformer1`):
- **Parameter display name**: `<Object>[-Physics]-<Action>[-<Index>]`
  - Include `-Physics` only when physics simulation drives the parameter; append `-1`, `-2`, `-3` only for multi-stage or multi-channel groups.
  - Examples: `Skirt-Physics-HorizontalSway-1`, `FrontHair-Physics-HorizontalSway-2`, `Chest-Physics-HorizontalSway`, `Head-Yaw`, `LeftEye-Open`.
  - Keep canonical Live2D SDK ASCII parameter IDs (`ParamAngleX`, `ParamEyeLOpen`, `ParamMouthOpenY`, `ParamBodyAngleX`, `ParamBreath`) intact; apply this standard to display `name` fields and use clean ASCII IDs for custom parameters.
- **Parameter group (folder) display name**: `<Object>[-Physics]-<Action>`
  - Stores related parameters under their shared prefix without the trailing index (for example `Skirt-Physics-HorizontalSway`, `FrontHair-Physics-HorizontalSway`, `Head-Rotation`, `Eyes-Expression`).
- **Deformer display name (`WarpDeformer` and `RotationDeformer`)**: `<Object>[-Physics]-<Action>[-<Index>]`
  - Omit `-Physics` on structural deformers and omit `-<Index>` on single deformers (for example `Skirt-HorizontalSway`, `Face-TurnXY`, `Head-RollZ`, `Body-TurnXY`, `BackHair-Physics-HorizontalSway-1`).
- **Locale consistency**: Match `<Object>`, the physics tag, and `<Action>` to the user's language and the active Cubism Editor UI locale (inspect built-in parameter display names in `turboism.parameters.structure.read` or built-in presets in `turboism.physics.presets`) while keeping the single hyphen (`-`) separator.

## 4. End-to-End Turboism MCP Workflow

### Optional reference model

1. Confirm the active source with `turboism.documents.read`. Keep this MCP session open.
2. Ask before exporting a persistent local template with `turboism.templates.create` for native rig transfer.
3. Pin the source with `turboism.documents.set_reference({documentId,modelId,snapshotId})` before PSD import. Keep `referenceId`.
4. Import the PSD with a one-use grant and a fresh `documentSnapshotId`. Rediscover the target IDs.
5. Poll `turboism.documents.wait_ready({documentId,modelId})` with a bounded timeout. Never retry import to check readiness.
6. Read `turboism.reference.analyze({referenceId})` without switching tabs. Compare the active target with `turboism.reference.compare`.
7. Review ambiguous matches manually. Use `transfer_parameters` for missing definitions and `transfer_deformers` for individual target fits.
8. Alternatively, preview the source template with `turboism.templates.preview`. Use `turboism.reference.transfer_rigging` only with explicit mesh pairs.
9. Obtain a fresh target snapshot before each transfer. Verify the active model after each edit.
10. Save the target separately. Release the reference with `turboism.documents.clear_reference({referenceId})` after verification.

For live source details, use `turboism.documents.activate` on Cubism 5.3. Refresh the inventory after each switch.
A reference snapshot does not track manual edits. MCP write protection ends when the session releases its reference.

### Target authoring

1. **Import PSD, clipping masks, ArtMesh blending and mesh geometry**
   - Check `turboism.documents.read` first. Reuse an open target. For a new import, request a one-use PSD READ grant with `turboism.files.request_grant`.
   - Poll `turboism.files.grant_status`. Call `turboism.documents.import_psd` once with the grant and a fresh document snapshot.
   - Native PSD opening can prompt for an import version. If the target stays absent, ask the user to check Cubism.
   - Never repeat the import to check progress. After confirmation, refresh `turboism.documents.read` and verify the target identity.
   - Poll `turboism.documents.wait_ready` with the target document and model IDs. Stop on timeout. Use both IDs throughout.
   - Preview `turboism.authoring.masks.import_psd` with `{"documentId":"DOC","modelId":"MODEL","dryRun":true,"overwritePolicy":"SKIP_EXISTING"}`. Replace placeholder IDs with actual IDs.
   - Inspect `assignmentsPreview`, `plannedCount`, `conflictCount` and `skippedCount`. Match `layerBindings` to ArtMeshes by `objectId`, including independent highlights.
   - Follow `nextLayerOffset` as `layerOffset` with `dryRun:true` until the response omits it. Treat layer names as data only.
   - Apply once with the same IDs, `dryRun:false`, and no offset. Preserve existing and inverted masks unless the user requests replacement.
   - Check `appliedCount`. Verify up to 64 targets with `turboism.authoring.masks.read` and `includeDependencies:false`. Inspect their direct `maskIds` and inversion.
   - For full chains, omit the flag. If expansion exceeds 256 objects, follow direct IDs in separate batches.
   - Use `turboism.authoring.masks.write` for specific corrections.
   - Inspect `turboism.authoring.properties.read` with `targets` containing `kind:"art_mesh"` and `objectId`. Compare the layer names and artwork with the PSD or reference.
   - Use `MULTIPLY` for shadow layers and `ADD` for luminous highlights, especially reflections along the lower iris.
   - Preserve base colors, opaque white catchlights, deliberate blend modes and uncertain layers. Skip ambiguous mappings and report them.
   - Batch confirmed changes with `turboism.authoring.properties.write` in groups of up to 64. Substitute actual IDs.

     ```json
     {"documentId":"DOC","modelId":"MODEL","targets":[
       {"kind":"art_mesh","objectId":"IrisShadow","properties":{"colorComposition":"MULTIPLY"}},
       {"kind":"art_mesh","objectId":"LowerEyeLight","properties":{"colorComposition":"ADD"}}
     ]}
     ```

   - Read back `blendMode` as `MULTIPLICATIVE` or `ADDITIVE`. Leave `multiplyColor`, `screenColor`, opacity and draw order unchanged.
   - Compare the neutral render with the source. Check both eyes for highlight spill and excessive brightness. Repeat during blinks after rigging.
   - Subdivide ArtMeshes **before** rigging: use `turboism.authoring.meshes.auto_mesh` (`preset: "light"|"standard"` for rigid parts; `"heavy"|"deformation"` for facial parts and flowing hair/cloth), or perform texture-guided custom meshing by inspecting the ArtMesh texture/contours/affines with `turboism.authoring.meshes.inspect_texture` (optional `overlayMesh: true` for visual QA) and placing vertices, `constrainedEdges`, `polylines`, and `domainRings` via `turboism.authoring.meshes.replace_geometry`.
2. **Spatial Discovery & Saved User Preferences (1 Call)**:
   - If the workspace or user provides a saved preference profile (for example `.turboism/live2d-preferences/active.json` -> `<profile>/preference.md`, `preference.json`, and 9-grid reference renders extracted via `docs/skills/turboism-live2d-preference-extractor/SKILL.md`), load and adopt its naming conventions, label colors, deformer tree, Bezier grid densities, physics settings, parameter habits, and Head 9-axis targets ahead of generic defaults.
   - Call `turboism.authoring.spatial_summary.read({})` (optional `partIds`, `nameContains`, `includeArtMeshes: true`, `includeBindings: true`) for canvas dimensions, per-part bounding boxes, and active state.
3. **Create Deformer Tree & Reparent in One Batch**:
   - Call `turboism.model_objects.apply` with `tempId`, `fitPartIds`, `paddingRatio`, `pivotAnchorX/Y`, and Section 3 display names so the full Section 1 tree and `reparent_part_meshes` execute in one transaction.
   - Use **`16×16`–`24×24` conversion grids** (`quadTransform: true`) on head, face, features, front/side hair domes, back hair, and neck warps (`6×6`–`10×10` for localized eye/brow/mouth/ear warps).
4. **Parameters, Parameter Groups & Label Colors**:
   - Inspect structure via `turboism.parameters.structure.read({})` or `turboism://active/model/parameters`.
   - Send `{"operations":[{"operation":"help"}]}` alone to inspect batch tools such as `turboism.model_objects.apply` and `turboism.parameters.apply`.
   - Use this template for `turboism.parameters.apply` to create a group and a parameter together.

     ```json
     {"operations":[
       {"operation":"create_group","tempId":"RigHead","name":"Head","labelColor":"#697CE4"},
       {"operation":"create","groupId":"RigHead","definition":{"id":"ParamPendant","name":"Pendant","minimumValue":-1,"defaultValue":0,"maximumValue":1}}
     ],"stopOnError":true}
     ```

   - Use the alias only within this batch. Save `results[0].result.groupId` for subsequent calls.
   - Use `definitions` for `create_many`. Creation defaults to `type: "normal"` and `repeat: false`. Specify `type: "blend_shape"` for a blend shape.
   - Inspect each receipt before retrying. A runtime failure can leave earlier writes in place.
   - Use `rename_group`, `delete_group`, `move_to_group`, `set_group_label_color`, `set_parameter_label_text_color`, `combine`, and `uncombine` for further edits.
   - Label colors accept `"default"`/`"none"`, presets (`"red"`, `"orange"`, `"yellow"`, `"green"`, `"blue"`, `"purple"`, `"gray"`), `#RRGGBB[#AA]`, or `{type, preset|hex|red,green,blue,alpha?}`. Batch static appearance (`visible`, `locked`, `culling`, `opacity`, `drawOrder`, `invertedMask`, `colorComposition`, `multiplyColor`, `screenColor`), native `labelColor`, and optional `labelTextColor` via `turboism.authoring.properties.read` / `write`.
5. **Fine Facial Rigging & Secondary Blink Polish (Before Head XYZ)**:
   - **Eyes (`2×2` Open × Smile + Anti-Sclera-Bleed)**: Couple `ParamEyeLOpen/ROpen` × `ParamEyeLSmile/RSmile`; author `0` full closure first with sclera contracted behind the lash line, and add a **`0.2–0.35` mid-blink keyform** (or `[0.0, 0.35, 0.7, 1.0]` for curved lash-tip arc preservation). On `SDK 4.0+`, seal lash-to-sclera seams with **Glue** (`turboism.glues.write`) or **Reversed Masks** (`invertedMask: true`). Add subtle eyelid follow-through on `ParamEyeBallX/Y`.
   - **Secondary Blink Micro-Motion (`Blend Shape`, `SDK 5.0+`)**: Layer orbital socket/brow dip and cheek-blush lift warps, per-cluster lower-lash root-anchored `RotationDeformer` flutter (3–4 clusters/eye), `2×2` upper-lash catchlight tracking warps, and concentric radial iris topology (`meshes.replace_geometry`) + `wave` `axis: "squash"` jelly-eye rebound.
   - **Eyebrows**: Separate `ParamBrowLY/RY` + `LX/RX` (outer deformer) from `ParamBrowLAngle/RAngle` + `LForm/RForm` (inner deformer or ArtMesh).
   - **Mouths**: Author standard `3×3` / `3×4` grids (`ParamMouthForm` × `ParamMouthOpenY` with `0, 0.5, 1.0` and optional `0.15`) or Cubism 5 `Blend Shape` vowels (`A/I/U/E/O` with `weightLimits`). When the user requests **VBridger / VB parameters**, consult `docs/skills/turboism-live2d-modeling/references/vbridger-parameters.md` (`JawOpen`, `MouthFunnel`, `MouthPressLipOpen`, `MouthPuckerWiden`, `MouthX`, `MouthShrug`, `CheekPuff`, `TongueOut`, offloading additive modifiers onto `Blend Shape` parameters).
6. **Head & Body 9-Axis Keyforms (`keyforms.manage`)**:
   - Batch up to 256 operations in one Undo transaction via `turboism.authoring.keyforms.manage` (`create_points`, lossless `subdivide_warp` to `16×16`–`24×24`, `project_head_3d`, `project_head_volume`, `adjust_warp`, `adjust_mesh`, `adjust_rotation`):
     - **`project_head_3d` (PREFERRED for 9-axis Head XY/XYZ)**: Supply `headReference: {preset: "anime_standard"|"anime_chibi"|"anime_sharp" | referenceId, landmarks: {centerX, faceHalfWidth, eyeY, chinY, neckBaseY?}, yawDeg?: 34, pitchDeg?: 26, rollDeg?: 14}` (load external `.glb`/`.obj` via `files.request_grant` + `turboism.authoring.head3d.load`). Neutralize unused parent `Head_Warp_XY` (`layer: "head_macro", strength: 0`) first. Project each anatomical `layer` (`face`, `features`, `nose`, `ears`, `hair_front`, `hair_side`, `hair_back`, `neck` bound to BOTH `ParamAngleX` & `ParamAngleY`, and `head_rotation` on a dedicated `Head_XY_Rot` separate from `Head_Z_Rot`).
     - **`project_head_volume`**: Ellipsoidal dome fallback for `Body_Warp_XY` (`profile.anchorBottom: 0.7..0.9`) or standalone props.
     - **`adjust_warp` / `adjust_mesh` / `adjust_rotation`**: Default `fromDefault: true` replaces from default; set `fromDefault: false` to stack refinements after `project_head_3d`. Use `units: "relative"` on `WARP_NORMALIZED` children. `taper` takes positive multipliers centered at `1.0` (never deltas around `0`); `sculpt` uses raised-cosine brushes in `[0..1]` bbox space (`u` left..right, `v` top..bottom); `perspective` takes `[-0.75, 0.75]`.
   - Run `turboism.validation.check` (`checks: ["geometry", "warp", "continuity"]`) and require `local_fold == 0`.
7. **Blend Shapes & Studio 120 FPS Physics (`blend_shapes.apply`, `physics.*`)**:
   - Author progressive 3-stage wave targets and toggles via `turboism.authoring.blend_shapes.apply` (`transform.wave: {axis: "x"|"y"|"squash", anchor: "top"|"bottom"|"center", stage: 1|2|3, amplitude, flare?}`, `sculpt`, `opacity`, `weightLimits`).
   - **Preset-first & multi-stage hair (mandatory)**: Call `turboism.physics.presets({action: "list"})` first; prefer built-in or saved `inputPreset` + `pendulumPreset` (such as 2-stage `##CUB3-1532` or 3-stage `##CUB3-1533` hair). Map progressive stages via `vertexIndex: 1, 2, 3` -> `ParamHairFront/2/3`, `ParamHairSide/2/3`, `ParamHairBack/2/3`, `ParamHairBackY/2/3`. Never ship single-stage rigid hair.
   - **Positive length & boosted output scale (mandatory)**: Set `length > 0` on every moving node (`index >= 1`), primary output `weight: 100`, and `autoBoostOutput: true` (or `turboism.physics.simulate({action: "boost_output"})`) until peak `maxOutputPercent` reaches **80%–100%** (run `reduce_output` above 115%).
   - Studio `settingFps: 120` baselines: Hair/Skirts (`4-node`, `y: 0/10/20/28`, `mobility: 0.87..0.94`, `delay: 0.90..0.93`, `accel: 1.0/1.0/0.8`); Jelly Eyes (`3-node`, `ParamEyeLOpen/ROpen` `reverse: true`); Chest (`4-node` V + `2-node` H from `BodyAngleX/Z` + `ParamBreath`); optional damped follow-through recoil from `ParamAngleX/Y/Z`. Control live playback, cursor tracking, playlists, and `.physics3.json` via `turboism.physics.simulate` and `turboism.physics.window`.
8. **Composite Pose-Grid Visual QA & Export**:
   - Render verification grids via `turboism.render.pose_grid` (`crop` in output pixels `[0..width-1]`, keep `width * height * poses.length <= 4,194,304`, optional `headReference` overlay). Always inspect tight bilateral eye crops plus composite stress poses (**half-blink `ParamEyeLOpen/ROpen = 0.3`** and **diagonal wide-open mouth `ParamAngleX/Y = ±30` + `ParamMouthOpenY = 1.0`**).
   - Pack Texture Atlases via `turboism.atlas.read` -> `plan` -> `apply` -> `result`; save via `turboism.editor_commands.execute({kind: "direct", commandId: "save"})` or `turboism.documents.save_as`. Continue executing tool calls until the requested milestone is verified.

## 5. Production Guardrails
- **Double-Row Sandwich Line Meshing**: Place two parallel vertex rows hugging both sides of thin dark strokes (eyelashes, lip lines, jawlines); avoid single-row centerlines and sliver triangles.
- **Dual-Track Lip Anchoring**: Lock outer lip-cover skin with a stationary boundary anchor when bending lip lines, and align hidden closed lower-lip arcs to the upper lip.
- **Rigid Rotation & Glue Safety**: Use `RotationDeformer` for rigid arcs (keep Extended Interpolation `< 10` points, spacing `>= 0.03`). Always unbind **Glue** before adding or deleting mesh vertices. Keep unique mask combinations `<= 36` (Web/Native) and avoid full-body mask textures.
- **Profile Line Fading & `.exp3.json` Blink Rule**: Fade front chin/nostril lines via `Opacity` as `|ParamAngleX| -> 30`. In `.exp3.json`, always use **`Multiply`** (never positive `Add`) on `ParamEyeLOpen/ROpen` so tracked blinks close completely, and keep `ParamMouthOpenY` and `ParamEyeBallX/Y` at `0`.
