---
name: turboism-live2d-modeling
description: Autonomous, aesthetically accurate Live2D Cubism rigging workflow via Turboism MCP. Covers user-supplied video/model reference intake, anatomical 2.5D head/body deformer hierarchies, silhouette S-curve and facial parallax targets, physics simulation pendulum tuning, Blend Shape additive parameters, high-efficiency batch MCP tool sequences, and two-tier pose-grid visual QA.
---

# Turboism Live2D Cubism Basic & Aesthetic Modeling Skill

Use this skill when rigging a Live2D character model in Cubism Editor through Turboism MCP, from PSD import through studio-grade **Head XYZ** and **Body XYZ** with clean 2.5D perspective and appealing anime silhouettes.

### Bundled Official Live2D References
Consult these official Cubism 5 manual summaries (from `docs.live2d.com/en/`) whenever you need exact Live2D rules, limits, standard parameter IDs, or animation/export contracts:
- [Live2D Official Modeling Reference](references/live2d-official-modeling.md): Production flow, file types, Target SDK matrix, PSD rules, ArtMeshes, Draw Order, Masks, Blend Modes, Offscreen Drawing, Deformer combinations, Standard Parameter List, Extended Interpolation, Repeat, Glue, Deform Paths, Skinning, Blend Shapes & weight limits, Cubism 5.x assisted rigging, Physics pendulum model, Texture Atlas, and SDK performance rules.
- [Live2D Official Animation & Export Reference](references/live2d-official-animation.md): Pre-animation ID/part contracts, `.can3` scenes & tracks, Dope Sheet & Graph Editor, Unity Bezier limits, Fading, Loop editing, Eye Blinking & Audio Lip-sync, Motion-sync & Physics baking, Pose switching (`.pose3.json`), Facial Expressions (`.exp3.json`), Form Animation (video-only), User Data/Events, and embedded SDK export checklist.

---

## 1. Anatomical Deformer Hierarchy (Head XYZ + Body XYZ)

Construct a strict top-down parent-child deformer tree so body motion carries the neck and head, and head motion separates foreground facial depth (`Nose` -> `Features` -> `Face Contour`) from background planes (`Ears`, `Back Hair`) without gaps or double-transforms:

```text
Body_Rot_Z                  (RotationDeformer — pivot at pelvis / lower waist center; bound to ParamBodyAngleZ)
└── Body_Warp_XY            (WarpDeformer 4x4, quadTransform=true — full torso + hips + shoulders; bound to ParamBodyAngleX, ParamBodyAngleY)
    ├── UpperBody_Warp      (WarpDeformer 3x3 — chest, collar, ribbons, sleeves/arms; secondary chest 3D volume turn on Body X/Y)
    ├── LowerBody_Warp      (WarpDeformer 3x3 — skirt, waist accessories, legs; subtle counter-sway on Body X/Y)
    ├── Neck_Rot_Z          (RotationDeformer — pivot at collarbone center; ~30-40% follow on ParamAngleZ + ParamBodyAngleZ)
    │   └── Head_Rot_Z      (RotationDeformer — pivot at upper neck / behind jaw base; bound to ParamAngleZ)
    │       └── Head_Warp_XY            (WarpDeformer 4x4, quadTransform=true — macro 3D skull volume; bound to ParamAngleX, ParamAngleY)
    │           ├── Hair_Back_XY        (WarpDeformer 3x3 — back hair; crown row locked to skull, mid/lower rows NEGATIVE parallax on Angle X/Y)
    │           ├── Ears_Warp_XY        (WarpDeformer 3x3 — left/right ears; NEGATIVE parallax on Angle X/Y + far-ear inward tuck)
    │           ├── Face_Warp_XY        (WarpDeformer 4x4, quadTransform=true — face skin, blush, jaw shadow; sculpts far-cheek S-curve & chin U/V)
    │           ├── Features_Warp_XY    (WarpDeformer 4x4, quadTransform=true — eyes, brows, mouth, oral cavity; forward shift + far-side foreshortening + latitude arch)
    │           ├── Nose_Warp_XY        (WarpDeformer 2x2 or 3x3 — nose line & highlight/shadow; STRONGEST forward apex parallax + bridge emergence)
    │           ├── Hair_Side_XY        (WarpDeformer 3x3 — side locks / sidelocks; frames cheek contour with mild forward follow + lower taper)
    │           └── Hair_Front_XY       (WarpDeformer 3x3 — bangs, ahoge; spherical forehead wrap, slightly stronger forward parallax than Face_Warp_XY)
```

### Key Hierarchy & Grid Rules
- **Parts vs. Deformers**: In Cubism, Parts are organizational folders and CANNOT be children of Deformers. Always reparent `ArtMesh` leaves (never Parts) under Deformers via `reparent_part_meshes`. Never separate clipping mask meshes (e.g., sclera `EyeWhite`, `MouthInterior`, `FaceBase`) from their clipped children across incompatible movement branches.
- **Why `4x4` Grids on `Head_Warp_XY`, `Face_Warp_XY`, and `Features_Warp_XY`**:
  - A WarpDeformer with `rows: R, columns: C` exposes `(R + 1) × (C + 1)` control points in row-major order: `index = r * (C + 1) + c`.
  - Setting `rows: 4, columns: 4` creates a `5 × 5` control cage where **column `c = 2` sits directly on the vertical facial meridian** (forehead center, nose bridge, philtrum, chin apex), and the 5 rows map cleanly to **Cranium (`r0`), Brow/Eye Socket (`r1`), Cheekbone/Malar Peak (`r2`), Mouth/Jaw (`r3`), and Chin Apex (`r4`)**. Always enable `quadTransform: true` to prevent diagonal bilinear shearing.
- **Deformer Bounds Padding**: Pad every WarpDeformer bounding box by **6–10%** beyond the union AABB of its child ArtMeshes so no vertex ever crosses outside the Bezier boundary.
- **Never Separate Nose & Ears into the Same Deformer**: The nose sits in front of the face sphere while the ears sit behind the jaw pivot. Grouping them together destroys 2.5D turn depth.

---

## 2. Coordinate Sign Derivation & Parameter Conventions

Before planning any angles or offsets, compute the native Y-axis sign factor `sY` from `turboism.authoring.spatial_summary.read`:
- Compare `face.centerY` against `lower_body.centerY` (or `neck.centerY`):
  - `sY = +1` if `face.centerY > neck.centerY` (native `+Y` points **UP**).
  - `sY = -1` if `face.centerY < neck.centerY` (native `+Y` points **DOWN**).
- Multiply every vertical translation (`ΔY`) and pitch gain below by `sY` so **visual UP** is always unambiguous.

| Parameter ID | Range (Default) | Visual Target at Positive Extreme | Visual Target at Negative Extreme |
| :--- | :--- | :--- | :--- |
| `ParamAngleX` | `-30` to `+30` (`0`) | Head turns to **viewer's right (`+X`)**. Nose/features/bangs shift `+X`; right side (`+X`, far side) foreshortens; left side (`-X`, near side) widens; ears & back hair shift `-X`. | Exact horizontal mirror toward **viewer's left (`-X`)**. |
| `ParamAngleY` | `-30` to `+30` (`0`) | Head tilts **UP (`+sY`)**. Chin rises and flattens into a soft U-curve; features arch upward; forehead compresses vertically; ears & back hair drop slightly (`-sY`). | Head tilts **DOWN (`-sY`)**. Chin lowers and sharpens into a V-point; cranium/bangs expand downward; features arch downward; ears & back hair rise (`+sY`). |
| `ParamAngleZ` | `-30` to `+30` (`0`) | Head rolls toward **viewer's right shoulder** (~`12°–16°` at `+30`). Typical gain: `-0.45` to `-0.75` deg/unit (verify roll direction on pose grid). | Head rolls toward **viewer's left shoulder**. |
| `ParamBodyAngleX` | `-10` to `+10` (`0`) | Torso turns toward **viewer's right (`+X`)**. Collarbone center/tie/chest shifts `+X`; far shoulder compresses inward; near shoulder widens slightly. | Exact horizontal mirror toward **viewer's left (`-X`)**. |
| `ParamBodyAngleY` | `-10` to `+10` (`0`) | Chest lifts / leans back slightly (`+sY`), upper ribcage expands subtly, skirt/hips counter-settle. | Chest dips / leans forward (`-sY`), upper torso foreshortens slightly. |
| `ParamBodyAngleZ` | `-10` to `+10` (`0`) | Upper body sways sideways from waist pivot (~`8°–11°` at `+10`). Typical gain: `-0.8` to `-1.1` deg/unit. | Mirror sway toward viewer's left. |

---

## 3. Aesthetic & Anatomical Target Standards (What Makes a Rig "Look Good")

An anime head is **not** a uniform sphere; it is a **spherical cranium + tapered wedge jaw + protruding nasal apex**. Pure 3D sphere projection alone causes "balloon cheeks" and skewed diagonal jaws. Enforce these 5 visual invariants across all 9 cells of `(ParamAngleX, ParamAngleY)`:

1. **Depth Parallax Hierarchy (Horizontal Yaw at `ParamAngleX = ±30`)**:
   - Relative horizontal displacement along `sign(ParamAngleX)` must obey strict depth ordering:
     `Nose Tip (+7% to +9% headW)` > `Bangs (+5% to +7%)` > `Eyes & Mouth (+4% to +6%)` > `Face Midline (+2% to +3%)` > `Pivot (0%)` > `Ears (-3% to -5%)` > `Lower Back Hair (-6% to -10%)`.
2. **Cheek Silhouette Asymmetry (Far-Side S-Curve vs. Near-Side Smooth Arc)**:
   - **Far Cheek** (the side the character turns *toward*, e.g., right edge at `ParamAngleX = +30`): Sculpt a subtle, smooth **3-phase S-contour**—indent slightly at the **outer eye socket**, preserve a soft outward curve at the **cheekbone / apple of the cheek**, and taper cleanly inward along the **lower jaw to the chin**. Never leave the far cheek as a bulging convex semicircle ("steamed-bun face") or sharp polygon kink.
   - **Near Cheek** (the trailing side, e.g., left edge at `ParamAngleX = +30`): Widen horizontally by `4%–8%` into a long, relaxed jawline sweeping toward the near ear.
3. **Nose Bridge Emergence & Inner-Canthus Clearance**:
   - As `|ParamAngleX|` approaches `30`, shift `Nose_Warp_XY` forward more than `Features_Warp_XY` so the nose transitions from a flat front mark into a 3D profile apex, **while keeping at least `5–8 px` of clean skin space between the nose tip and the far eye's inner corner** (never let the nose poke into the sclera).
4. **Chin Meridian Lock & Pitch U/V Rule**:
   - **Up-Tilt `(0, +30)`**: Widen and flatten the chin bottom (`c1..c3` on the bottom row) into a **soft U-arc**, revealing neck/under-jaw depth.
   - **Down-Tilt `(0, -30)`**: Narrow `c1` and `c3` toward `c2` to form a **crisp V-taper** while expanding the top cranium/forehead downward.
   - **Diagonal Corners `(±30, ±30)`**: The chin apex (`c = 2`, bottom row) MUST lie smoothly on the curved facial meridian passing through glabella -> nose base -> philtrum -> chin. Eliminate bilinear parallelogram jaw skew!
5. **Wrapping Feature Perspective & Ear Tuck**:
   - Compress the **far eye's horizontal width to `62%–75%`** of the near eye's width at `ParamAngleX = ±30`.
   - Arch the brow-line, eye-line, and mouth-line **concentrically** along spherical latitude curves: curving **upward (`∩`)** when looking UP (`+30`), and curving **downward (`∪`)** when looking DOWN (`-30`).
   - Compress the **far ear** horizontally by `40%–60%` and shift it inward so at least half of it tucks behind the far cheek silhouette, while fully exposing the near ear.

---

## 4. Reference Intake & Aesthetic Reference Search Protocol

### 4.1 Mandatory User Reference Intake (Full Head / Body / Complete Modeling)
Whenever the user asks to rig a **complete head**, **complete body**, or **any other full modeling scope**, **ask the user to provide a reference video URL or a designated reference model before authoring keyforms**:
- Use the supplied video or reference model to align silhouette curves, turn amplitude, facial parallax, expression feel, and secondary physics timing.
- If the user provides a reference video or model, distill concrete geometric and motion targets from it before planning deformers or keyforms.
- Only proceed without a user-supplied reference if the user explicitly declines or asks you to choose a default style.

### 4.2 Real-Time Aesthetic Reference Search Fallback
Whenever no user reference is supplied, when you encounter an unfamiliar art style (e.g., chibi round-face, sharp mature ikemen, semi-realistic thick-paint, complex multi-layer bangs/headgear, `±45°` wide-angle turns), OR when visual QA reveals flat/uncanny perspective, **proactively use your available web/image search tools** before guessing control-point offsets:

1. **Diagnose Style Archetype**: From initial PSD part ratios (`faceWidth / faceHeight`, eye-to-face ratio, nose detail), classify the model's proportions.
2. **Issue Targeted Search Queries** (use domain-native Chinese/Japanese/English Live2D terminology for highest-quality rigging guides):
   - Head 9-axis & cheek curves: `"Live2D 九轴 侧脸 脸型 颧骨 下巴 修型"`, `"Live2D 斜角 四角合成 脸歪 修正"`, `"Live2D head XY perspective cheek curve reference"`
   - Nose & profile illusion: `"Live2D 鼻子 侧脸 立体感 九轴"`, `"Live2D 鼻 角度XY 立体"`
   - Torso & outfit turn: `"Live2D 身体九轴 体转XYZ 胸腔 领口 透视"`
3. **Distill into Numeric Control Targets**: Translate retrieved rigger advice directly into Turboism parameter ratios before calling `turboism.rig.warp.plan` or `keyforms.write` (e.g., adjusting `depth`, yaw degree gain, malar row indentation, or diagonal corner chin offsets). Never blindly trial-and-error vertex grids without an explicit geometric hypothesis.

---

## 5. Physics Simulation & Blend Shape Parameters

### 5.1 Physics Simulation for Secondary Motion
For secondary-motion parameters — including **hair sway** (bangs, side locks, back hair, ahoge), **jelly eyes** (iris/highlight/eyelash micro-bounce), **clothing & accessory sway** (sleeves, ribbons, skirts, collars), and **soft-body / thigh jiggle** — **always add physics simulation** rather than leaving them as uncoupled manual parameters:
- **Tune pendulum parameters per material and motion requirement** (in Cubism Physics Settings / `.physics3.json`):
  - **Pendulum node count**: Use `1–2` nodes for short, snappy elements (jelly eyes, short bangs, thigh jiggle, collars); use `2–4+` chained nodes for long flowing parts (long hair, ribbons, skirts) so motion propagates with natural wave lag and follow-through.
  - **Shaking influence / strength**: Keep jelly eyes and soft-body jiggle subtle and well-damped to avoid noisy jitter; give lightweight hair strands and ribbons higher shaking influence; keep heavier fabrics restrained.
  - **Pendulum length**: Use shorter pendulum lengths for fast, high-frequency rebounds (jelly eyes, ahoge, thigh jiggle); use longer pendulum lengths for slower, broader arcs (long back hair, skirts, wide sleeves).
- Map primary rig drivers (`ParamAngleX/Y/Z`, `ParamBodyAngleX/Y/Z`, eye open/smile, breath) as physics inputs and bind the simulated outputs to dedicated secondary-motion parameters.

### 5.2 Blend Shape Parameters for Additive Layering
Whenever a parameter uses **additive superposition** on top of base rigging — especially **physics parameters** (hair sway, jelly eyes, cloth sway, thigh jiggle) and **show/hide visibility toggles** (expressions, accessories, props, outfit swaps) — **use Blend Shape parameters** instead of ordinary Cartesian parameter bindings (requires Target SDK `5.0+`):
- Define them with `type: "blend_shape"` via `turboism.parameters.apply`, and author their deformations via `turboism.authoring.blend_shapes.read`, `turboism.authoring.blend_shapes.bind`, and `turboism.authoring.blend_shapes.write` (using `TARGET` or `DELTA` geometry and optional `weightLimits`).
- Using Blend Shape parameters prevents Cartesian keyform explosion on shared ArtMeshes and Deformers, allowing physics and visibility toggles to layer cleanly over Head XYZ / Body XYZ without corrupting corner interpolation.
- Reserve ordinary multi-axis parameter bindings (`bindings.initialize_plan` / `initialize`) for tightly coupled primary rigs (`ParamAngleX/Y`, `ParamBodyAngleX/Y`) that require explicit corner sculpting.

---

## 6. High-Efficiency Turboism MCP Execution Sequence

Follow this exact sequence to minimize round-trips and prevent stale-snapshot retries:

### Phase 1: Import PSD or Bind Active Document
1. **Confirm Reference Intake**: If the request covers full head, body, or complete character modeling and no reference video URL or reference model has been provided yet, ask the user for one before proceeding (Section 4.1).
2. Call `turboism.documents.read({})`.
2. If no model is open and a PSD import is required:
   - `turboism.files.request_grant({ operationId, mode: "READ", purpose: "Import character PSD", allowedExtensions: ["psd"] })`
   - Poll `turboism.files.grant_status({ operationId })` until `state == "GRANTED"`.
   - `turboism.documents.import_psd({ operationId, grantId, documentSnapshotId })`
   - Re-call `turboism.documents.read({})` to confirm the active document and model IDs.
3. **Import PSD Clipping Masks (1 Call)**:
   - Call `turboism.authoring.masks.import_psd({ overwritePolicy: "SKIP_EXISTING" })` right after importing the PSD so all PSD clipping groups (eyes, blush, hair highlights, clothing shadows) are bound automatically in one single-Undo batch.
4. **Generate ArtMesh Topology (Adaptive Auto-Mesh & LLM Self-Meshing)**:
   - Newly imported PSD layers start as 4-vertex quads. Always subdivide ArtMeshes before rigging, sizing mesh `columns × rows` to the layer's deformation detail and aspect ratio (too few subdivisions prevent smooth high-precision curves!):
     - Rigid pins/buttons/small accessories: `preset: "standard"` (`4×4`) or low custom grid.
     - High-detail facial parts (`face`, `eyes`, `mouth`, `brows`): `preset: "heavy"` (`6×6`) or `preset: "deformation"` (`8×8`), or custom LLM self-meshing via `turboism.authoring.meshes.replace_geometry({ artMeshId, positions })` (auto UV projection + auto Delaunay triangulation).
     - Elongated flowing hair strands, ribbons, sleeves, or skirts: pass aspect-matched custom `columns` and `rows` (e.g. `columns: 4, rows: 12` for long vertical hair locks) so bends stay silky smooth.
   - Similarly, size **WarpDeformer conversion divisions (`columns × rows`) and Bezier divisions** to match detail requirements: use `4×4`–`6×6` for standard parts, and `6×6`–`9×9` (or aspect-matched `6×9`) for high-precision facial S-curves, full-body torso/chest turns, and long flowing hair/skirts.
5. **Target SDK, Glue, Skinning, Repeat/Blend-Shape Parameters & Official Docs**:
   - Strictly obey the model's Target SDK version (Inverted Masks require SDK 4.0+, Multiply/Screen colors require SDK 4.2+, Blend Shapes require SDK 5.0+).
   - **Repeat & Blend-Shape Parameters**: Use `turboism.parameters.apply` to define normal, repeat (`repeat: true`), or blend-shape (`type: "blend_shape"`) parameters. Ordinary repeat parameters are supported directly in `turboism.authoring.bindings.initialize_plan` / `initialize`; Blend Shape parameters use `turboism.authoring.blend_shapes.read` / `bind` / `write` (with `TARGET` or `DELTA` geometry and optional `weightLimits`). Prefer Blend Shape parameters for additive physics outputs and show/hide toggles (Section 5.2).
   - **Glue & Skinning**: Use `turboism.glues.*` for stitching adjacent ArtMesh seams, and `turboism.authoring.skinning.inspect` / `apply` for non-interactive Skinning from a RotationDeformer chain onto an ArtMesh.
   - **Cubism 5.x Advanced Capabilities**: Call `turboism.rig.advanced.capabilities` to inspect host version and availability of Auto Facial Motion, Auto Sway Motion, and 3D Rotation Expression.
   - Whenever encountering unfamiliar Cubism concepts (Target SDK limits, Standard Parameter IDs, Skinning, Extended Interpolation, Blend Shape weight limits, Auto Facial/Sway Motion, 3D Rotation Expression, Physics settings, or Animation/Export contracts), read `references/live2d-official-modeling.md` and `references/live2d-official-animation.md` first before authoring.

### Phase 2: One-Call Spatial, Style & Parameter Discovery
1. Call `turboism.authoring.spatial_summary.read({})`:
   - Extract the 6-field `state` (`documentId`, `modelId`, history binding), `modelBounds`, part bounding boxes, and `totalArtMeshCount`.
   - Compute `sY` (`+1` or `-1`) from `face.centerY` vs. `lower_body.centerY` / `neck.centerY`.
   - Classify all Parts into semantic buckets: `head_face`, `head_nose`, `head_ears`, `head_features` (eyes, brows, mouth, oral cavity), `hair_front`, `hair_side`, `hair_back`, `neck`, `upper_body`, `lower_body`.
   - *Optional*: If the character has unusual proportions or accessories, run the **Section 4 Real-Time Aesthetic Search** now to calibrate depth and silhouette targets.
2. Call `turboism.parameters.structure.read({ documentId, modelId })`:
   - Record native `guid`, `id`, `minValue`, `defaultValue`, and `maxValue` for `ParamAngleX`, `ParamAngleY`, `ParamAngleZ`, `ParamBodyAngleX`, `ParamBodyAngleY`, `ParamBodyAngleZ`.

### Phase 3: Level-Batched Deformer Tree & Single-Batch Mesh Reparenting
1. Call `turboism.model_objects.apply` level-by-level from root to leaves (capturing returned parent IDs at each level):
   - **Level 0**: `Body_Rot_Z` (pivot at `(torsoCenterX, hipOrWaistY)`).
   - **Level 1**: `Body_Warp_XY` (`4x4`, `quadTransform: true`, padded 8% around full body/torso).
   - **Level 2**: `UpperBody_Warp` (`3x3`), `LowerBody_Warp` (`3x3`), `Neck_Rot_Z` (pivot at `(neckCenterX, neckBottomY)`).
   - **Level 3**: `Head_Rot_Z` (child of `Neck_Rot_Z`, pivot at `(faceCenterX, neckTopY)`).
   - **Level 4**: `Head_Warp_XY` (`4x4`, `quadTransform: true`, padded 8% around head + hair).
   - **Level 5**: `Hair_Back_XY` (`3x3`), `Ears_Warp_XY` (`3x3`), `Face_Warp_XY` (`4x4`, `quadTransform: true`), `Features_Warp_XY` (`4x4`, `quadTransform: true`), `Nose_Warp_XY` (`2x2` or `3x3`), `Hair_Side_XY` (`3x3`), `Hair_Front_XY` (`3x3`).
2. Reparent all ArtMeshes into their target deformers in **one single batch call** to `turboism.model_objects.apply`:
```json
{
  "operations": [
    { "operation": "reparent_part_meshes", "partIds": ["Part_Face"], "includeDescendantParts": true, "parent": { "kind": "warp_deformer", "id": "<Face_Warp_XY>" } },
    { "operation": "reparent_part_meshes", "partIds": ["Part_Nose"], "includeDescendantParts": true, "parent": { "kind": "warp_deformer", "id": "<Nose_Warp_XY>" } },
    { "operation": "reparent_part_meshes", "partIds": ["Part_EarL", "Part_EarR"], "includeDescendantParts": true, "parent": { "kind": "warp_deformer", "id": "<Ears_Warp_XY>" } },
    { "operation": "reparent_part_meshes", "partIds": ["Part_EyeL", "Part_EyeR", "Part_BrowL", "Part_BrowR", "Part_Mouth"], "includeDescendantParts": true, "parent": { "kind": "warp_deformer", "id": "<Features_Warp_XY>" } }
  ]
}
```

### Phase 4: Parameter Binding, Volume Projection & Aesthetic Sculpting
Batch up to 8 deformers / 64 keyforms per `keyforms.write` call:
1. Read baseline deformer snapshots via `turboism.authoring.warps.read` and `turboism.authoring.rotations.read`.
2. Initialize `[min, default, max]` parameter grids (`initialize_plan` -> `initialize`):
   - 9-cell XY grids (`3 × 3`) on `Head_Warp_XY`, `Face_Warp_XY`, `Features_Warp_XY`, `Nose_Warp_XY`, `Ears_Warp_XY`, `Hair_Front_XY`, `Hair_Side_XY`, `Hair_Back_XY`, `Body_Warp_XY`, `UpperBody_Warp`, `LowerBody_Warp`.
   - 3-cell Z grids on `Head_Rot_Z`, `Neck_Rot_Z`, `Body_Rot_Z`.
3. Re-read `warps.read` / `rotations.read` to obtain fresh `snapshotId`s containing the initialized cells.
4. Plan keyforms by deformer role:
   - **Macro 3D Volume (`Head_Warp_XY`, `Body_Warp_XY`)** — call `turboism.rig.warp.plan` with `policy: "PROJECT_HEAD_VOLUME_FROM_DEFAULT"`:
     - `Head_Warp_XY`: `radiusX, radiusY` = `0.58–0.65` of deformer size; `depth` = `0.45–0.58 × radiusX`; `cameraDistance` = `4.5–6.0 × radiusX`; map `ParamAngleX` -> `YAW` (`0.85–1.05` deg/unit), `ParamAngleY` -> `PITCH` (`sY * 0.65` to `sY * 0.85` deg/unit).
     - `Body_Warp_XY`: `depth` = `0.35–0.45 × radiusX`; map `ParamBodyAngleX` -> `YAW` (`1.5–2.0` deg/unit), `ParamBodyAngleY` -> `PITCH` (`sY * 1.0` to `sY * 1.4` deg/unit).
   - **Anatomical Silhouette Sculpt (`Face_Warp_XY`, `4x4` = 25 control points)** — use `REPLACE_CONTROLS_FROM_DEFAULT` (and refine diagonal cells `(±30, ±30)` in `proposedEdits`):
     - At `ParamAngleX = +30`: Pull far-side eye-socket point (`r1, c4`) slightly inward (`-2%` to `-4%` faceW), hold malar peak (`r2, c4`) fuller (`+1%` to `0%`), and taper lower jaw (`r3, c4` and `r4, c3..4`) smoothly toward the chin meridian (`r4, c2`) to form the **far-cheek S-curve**. Gently widen near-side jaw (`r2..3, c0`).
     - At `ParamAngleY = +30` (Up): Lift chin row (`r4`) by `+3%` to `+5% × sY` and spread `c1, c3` slightly outward for a **soft U-chin**.
     - At `ParamAngleY = -30` (Down): Lower chin apex (`r4, c2`) while pulling `r4, c1` and `r4, c3` inward toward `c2` for a **sharp V-chin**.
     - At Diagonal Corners `(±30, ±30)`: Align chin apex (`r4, c2`) onto the curved facial midline so the jaw never skews into a parallelogram.
   - **Wrapping Features & Foreshortening (`Features_Warp_XY`, `4x4`)** — use `REPLACE_CONTROLS_FROM_DEFAULT`:
     - Shift forward `+4%` to `+6%` of head width/height along `ParamAngleX` / `ParamAngleY`.
     - Compress far-side columns (`c3..c4` at `+30`, `c0..c1` at `-30`) horizontally toward `c2` by an extra `12%–18%` so the far eye foreshortens naturally relative to the near eye.
     - Arch interior horizontal rows (`r1..r3`) upward at `ParamAngleY = +30` and downward at `ParamAngleY = -30` along concentric latitude arcs.
   - **Foreground & Background Parallax Layers (`REPLACE_CONTROLS_FROM_DEFAULT`)**:
     - `Nose_Warp_XY`: `+6.5%` to `+8.5%` forward shift on `ParamAngleX` (verify `5–8 px` clearance from far inner eye corner) + `+4%` to `+6% × sY` on `ParamAngleY`.
     - `Hair_Front_XY`: `+4.5%` to `+6.5%` forward shift + subtle downward forehead wrap on `-30` pitch.
     - `Hair_Side_XY`: `+2%` to `+3.5%` forward shift on upper rows, tapering gently inward near the jaw.
     - `Ears_Warp_XY`: **`-3.5%` to `-5.5%` opposite shift** on `ParamAngleX` and `ParamAngleY`, compressing the far-side column inward so the far ear tucks cleanly behind the cheek.
     - `Hair_Back_XY`: Anchor top row (`r0`) near `0%` shift so the crown never detaches from the skull, and apply **`-6%` to `-10%` opposite shift** on middle and bottom rows (`r1..r3`) for rich 3D back-of-head parallax.
   - **Rotation Deformers (`Head_Rot_Z`, `Neck_Rot_Z`, `Body_Rot_Z`)** — call `turboism.rig.rotation.plan` with `policy: "REPLACE_ANGLE_FROM_DEFAULT"`.
5. Run `turboism.validation.warp` on all `proposedEdits` and require **`local_fold == 0`** (zero self-intersecting or inverted Bezier cells) and **zero default-form drift** at `(0, 0)`.
6. Commit in batches via `turboism.authoring.keyforms.write`.

### Phase 5: Two-Tier Pose-Grid Visual QA & Refinement Loop
1. Call `turboism.render.state({})`.
2. Render high-detail verification sheets via `turboism.render.pose_grid` (`restorePolicy: "always"`):
   - **Grid 1 — Head XY 3×3 Matrix (9 poses)**: Full `{ -30, 0, +30 } × { -30, 0, +30 }` cross-product, **tightly cropped to the head & neck region** so cheek curves, nose clearance, and eye shapes are crisp.
   - **Grid 2 — Z Roll & Body XYZ (9 poses)**: Default `(0,0)`, `AngleZ ±30`, `BodyX ±10`, `BodyY ±10`, `BodyZ ±10` (full-body framing).
3. **Inspect Every Pose Against Both QA Tiers** (never sign off on a single pass if defects appear):
   - **Tier 1 — Mechanical & Topological Checks**:
     - [ ] Sign accuracy: `+X` turns viewer-right, `+Y` tilts head/chest UP, `+Z` rolls cleanly without neck gap or decapitation.
     - [ ] Zero orphaned ArtMeshes floating behind at `(0, 0)` when the head or torso moves.
     - [ ] Zero clipping leaks (pupils stay inside sclera; teeth/tongue stay inside mouth mask; bangs do not tear).
   - **Tier 2 — Aesthetic & 2.5D Anatomy Checks (Grid 1 Focus)**:
     - [ ] **Far-Cheek S-Curve**: At `(±30, 0)` and `(±30, -30)`, does the far cheek show a clean temple-to-cheekbone-to-chin S-taper rather than a round balloon bulge or jagged kink? *(If bulging -> pull `Face_Warp_XY` far-column `r1` and `r3` inward).*
     - [ ] **Chin Meridian & U/V Shape**: Is `(0, +30)` a soft U-chin and `(0, -30)` a tapered V-chin? On all 4 diagonal corners `(±30, ±30)`, does the chin point align smoothly with the nose-mouth midline instead of skewing sideways? *(If skewed -> adjust `Face_Warp_XY` cell `(±30, ±30)` at `r4, c2`).*
     - [ ] **Nose & Far-Eye Clearance**: Does the nose show forward profile depth at `±30` without touching or crossing the far inner eye corner? *(If crowding -> reduce `Nose_Warp_XY` X-shift by `1.5%–2%`).*
     - [ ] **Wrapping Feature Arch & Ear Tuck**: Is the far eye visibly narrower (`~65%–75%`) than the near eye, do eyes/brows/mouth curve together on up/down pitch, and does the far ear tuck behind the cheek while back hair moves opposite to bangs?
     - *Note*: If multiple aesthetic checks look stiff or unnatural for the character's specific art style, trigger the **Section 4 Real-Time Aesthetic Search**, refine control anchors on the target sub-deformer, re-validate (`local_fold == 0`), re-write keyforms, and re-render `pose_grid` to verify the fix.
4. Always release temporary renders via `turboism.render.pose_grid.release` once both Tier 1 and Tier 2 pass.