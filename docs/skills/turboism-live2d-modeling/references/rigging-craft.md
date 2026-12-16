# Live2D Rigging Craft, Secondary Motion & Terminology Reference

Use this reference alongside [live2d-official-modeling.md](live2d-official-modeling.md) (Cubism 5 feature specs, Target SDK limits, and standard parameters) and [live2d-official-animation.md](live2d-official-animation.md) (`.can3` timelines, `.exp3.json` expressions, and embedded SDK export). This guide covers practical rigging craft: overpaint preparation, mesh topology, depth-parallax hierarchies, facial expressions, secondary blink micro-motion, 2.5D head/body sculpting, damped physics follow-through, and trilingual terminology.

---

## 1. Production Order & Asset Overpaint Checklist

Follow a non-destructive rigging order so topology or hierarchy changes never discard authored keyforms:
1. **Asset Prep & Import**: Verify dual-PSD preparation (working PSD + flattened import PSD), Target SDK version, and clipping mask binding (`turboism.authoring.masks.import_psd`).
2. **Topology & Atlas**: Subdivide all ArtMeshes before binding parameters, and initialize a power-of-two square Texture Atlas (`2048×2048` or `4096×4096`).
3. **Top-Down Deformer Hierarchy**: Build the full parent-child skeleton and reparent ArtMesh leaves before creating keyforms.
4. **Local Facial Rigging**: Author eyes, brows, and mouth expressions first (with **Lock Default Forms** enabled) so facial motion can be verified under later 2.5D turns.
5. **Macro Head XYZ & Body XYZ**: Solve 9-axis head and torso perspectives, then refine diagonal corners.
6. **Additive Secondary Motion & Physics**: Layer Blend Shape micro-motions, multi-stage hair/cloth/chest pendulums, jelly-eye rebound, and damped follow-through recoil.
7. **Composite Visual QA & Export**: Run geometry validation and multi-pose visual QA (including composite stress poses), then export embedded runtime assets.

### Layer Separation & Overpaint Checklist
- **Eyes & Brows**: Separate eyebrows, double-eyelid creases, upper eyelashes (main arc plus optional inner/mid/outer clusters), lower eyelashes, eyelid cover skin (if used), sclera, eyeball shadow, iris base, pupil, and 2–3 independent catchlights. Pull sclera margins slightly inside the open eye contour so white never leaks on closure.
- **Nose & Mouth**: Separate the nose highlight/dot from the profile bridge line. Separate upper lip line, lower lip line, upper/lower lip cover skin, mouth interior cavity, throat shadow, tongue, upper teeth, and lower teeth (clip teeth and tongue to the mouth interior). Overpaint upper and lower lip cover skin generously outward so wide-open mouths never expose the cavity backing.
- **Head & Hair**: Separate front bangs clusters and ahoge, layered left/right side locks, ear contours and inner ears, face skin base (completed behind features and chin), cheek blush, jaw shadow, and back hair (crown cap plus multiple lower locks overpainted behind neck and shoulders).
- **Torso & Limbs**: Extend the neck upward behind the chin and downward inside the collar. Separate chest/collar/ribbons, torso core, waist/pelvis, front/back skirt layers, and limb joints using **circular ball-joint overlap overpaint** so shoulder, elbow, and wrist rotations never split open.

---

## 2. Mesh Topology & Seam Craft

- **Double-Row Sandwich Line Meshing**: Never place a single centerline row of vertices along thin dark strokes (eyelashes, lip lines, jawlines), because bending produces sharp polygonal kinks. Place **two tightly parallel vertex rows hugging both sides of the stroke**, connected with balanced triangles, and eliminate narrow sliver triangles.
- **Concentric Radial Iris Topology**: Author iris ArtMeshes with concentric circular vertex rings (outer rim, mid-iris band, inner pupil ring) via `turboism.authoring.meshes.replace_geometry` so radial expansion, contraction, and volume-preserving squash stay circular.
- **Mesh Density Sizing**: Use `preset: "light"` or `"standard"` (`turboism.authoring.meshes.auto_mesh`) for rigid pins, buttons, and flat panels; use `preset: "heavy"` or `"deformation"` (or curvature-aware `turbo-mesh`) for lashes, lips, brows, facial skin, and flowing hair/cloth.
- **Seam Topology & Glue Safety**: Copy matching seam topology across adjacent ArtMeshes before stitching them with **Glue** (`turboism.glues.write`), such as neck-to-collar, split sleeves, or lash-to-sclera seams. **Always unbind Glue before adding or deleting vertices** to prevent corrupted weights or exploding geometry.
- **Rigid Rotation vs. Linear Shrinkage**: Moving ArtMesh vertices or Warp control points across large arcs shrinks volume at the 50% linear midpoint. Use a `RotationDeformer` for rigid rotations. Reserve Extended Interpolation (Ellipse / SNS) for curved paths that genuinely require it, and respect official limits (`< 10` points on multi-axis objects; spacing `>= 0.03`).

---

## 3. Anatomical Hierarchy & Depth Parallax

Construct the complete deformer tree before authoring any keyforms:
- **Top-Down Skeleton Chain**: `Body_Rot_Z` (pelvis/hip pivot) -> `Body_Warp_XY` -> branching into `UpperBody_Warp`, `LowerBody_Warp`, `Breath_Warp`, left/right limb `RotationDeformer` chains, and `Neck_Rot_Z -> Head_Rot_Z -> Head_Warp_XY`.
- **Strict Facial Z-Depth Separation**: Under `Head_Warp_XY`, order depth planes strictly from front to back:
  `Nose_Warp_XY` (front-most apex) -> `Hair_Front_XY` -> `Features_Warp_XY` (`Eyes_Warp_XY`, `Mouth_Warp_XY`) -> `Hair_Side_XY` -> `Face_Warp_XY` -> `Ears_Warp_XY` (behind jaw pivot) -> `Hair_Back_XY` (rear-most).
  - Never merge `Nose` and `Ears` into `Face_Warp_XY`; opposite turn parallax destroys 2.5D head depth.
- **Motion-Parent / Physics-Child Nesting**: Place angle-tracking (`XY`) deformers above secondary swing (`Physics`) deformers—or apply physics on the same object via `Blend Shape` parameters. Putting physics above XY drags child ArtMeshes outside the XY control cage.
- **Breath and arm hierarchy**. Under `UpperBody_Warp`, place the chest-only `Breath_Warp` and both arm `RotationDeformer` chains as siblings. Keep shoulder pivots outside the breath warp. Preserve arm length.
- **Bounding-Box Padding**: Pad every parent `WarpDeformer` **6%–15%** beyond its children (`paddingRatio: 0.08..0.15`) so no vertex protrudes outside the Bezier hull.

---

## 4. Eyes, Brows & Secondary Blink Micro-Motion

### 4.1 Base Eyelid, Smile & Gaze Rigging
1. **No Whole-Eye Flattening (Sclera Mask + Lash Articulation Rule)**:
   - **Never squash the entire eye vertically** (`scaleY -> 0` on a shared eye deformer) to close the eyelid. Flattening the whole eye crushes the iris, pupil, highlights, and lash stroke thickness unnaturally.
   - **Sclera mask**. Clip the iris, pupil, iris shadows and all eye highlights to the sclera ArtMesh (`turboism.authoring.masks.write`). Deform the entire sclera with both lashes throughout Open × Smile. Move both edges and interior vertices together from corner to corner. Add a mid-blink key near Open `0.3` for both Smile endpoints. At zero Open, tuck the entire mask behind the lash seam for every Smile value. Show no sclera or eyeball detail during full closure. Preserve iris volume and lash thickness.
   - **Bend, Reverse-Bend & Translate Lashes**: Articulate upper lashes, lower lashes, and eyelid creases through **translation, bending, and reverse-bending** while preserving stroke thickness rather than scaling them flat.
2. **`2×2` Open × Smile Grid**: Couple `ParamEyeLOpen / ROpen` (`0` closed, `1` normal open, optional `1.2..1.5` wide surprise) with `ParamEyeLSmile / RSmile` (`0` neutral, `1` smiling crescent) via `turboism.parameters.apply` (`combine`):
   - **`(1, 0)` Neutral Open**: Default open artwork; upper lash arches upward, lower lash curves gently downward, and the sclera exposes the full iris.
   - **`(0, 0)` Normal Closed**. Lower the upper lash and crease. Lift the lower lash slightly. Join both lashes in a concave arc (∪) with its midpoint below the line between eye corners.
   - **`(0, 1)` Smiling Closed**. Lift the lower lash further and lower the upper lash less. Join both lashes in a convex arc (∩) with its midpoint above the line between eye corners.
   - **`(1, 1)` Smiling Open**: Lift the lower lash upward and **reverse-bend** it from a downward cup into a flat or gentle upward smile arc; keep the upper lash open with a subtle happy arch; push the sclera mask's bottom edge upward to match the lifted lower lash so the lower iris clips naturally without squashing the iris.
   - Insert an explicit mid-blink keyform at **`0.2–0.35`** (or `[0.0, 0.35, 0.7, 1.0]` for curved lash tips) to smooth the lash curvature reversal and keep sclera edges strictly inside the lashes.
3. **Anti-Sclera-Bleed Sealing (`SDK 4.0+`)**: Flat skin patches over sclera reveal hard color seams against cheek blush gradients or translucent bangs. Contract the sclera mesh and bond upper/lower lash inner edges to the sclera boundary with **Glue**, or use a **Reversed Mask** (`invertedMask: true`) for layered eye makeup.
4. **Gaze & Lid Follow-Through**: Bind `ParamEyeBallX / Y` (`-1..1`) and `ParamEyeBallForm` (`-1..1`) on an eyeball/iris deformer separate from the sclera mask collapse, adding subtle upper and lower eyelid follow-through as the iris shifts.
5. **Brow follow-through**. Drive a subtle same-side brow drop with EyeOpen on a separate parent warp. Restore the original offset on reopening. Preserve independent brow controls and keep the opposite brow still. Bind `ParamBrowLY/RY` and `ParamBrowLX/RX` to the translation warp beneath the blink warp. Bind `ParamBrowLAngle/RAngle` and `ParamBrowLForm/RForm` directly to the brow ArtMesh.
6. **Wink verification**. Test each wink with the opposite eye open. Check Open at `1`, `0.3` and `0` for both Smile endpoints. Hold Open at `0` and sweep Smile through `0.5` with extreme gaze. Reject any visible sclera, iris, pupil, shadow or eye highlight. Check both brows during closure and reopening.

### 4.2 Seven-Stage Additive Eye-Blink Secondary Motion (`SDK 5.0+`)
Layer secondary blink micro-motions on **Blend Shape parameters** (`type: "blend_shape"`) rather than ordinary `ParamAngleX/Y` grids so orbital skin, lash flutter, and jelly-eye rebound never trigger Cartesian keyform explosion:

1. **Orbital skin**. Lift the under-eye cheek subtly during closure. Keep the base brow drop in Section 4.1 independent of physics. Avoid a second brow drop.
2. **Cheek Blush & Lower-Lid Compression**: Add a Blend Shape `WarpDeformer` over the blush and lower lid to compress vertically and lift softly during blinks and `EyeSmile`.
3. **Per-Cluster Lower-Lash Rotation**: Assign an individual root-anchored `RotationDeformer` to each lower eyelash cluster (3–4 clusters per eye) for staggered downward/outward flutter and blink-rebound springback.
4. **Upper-Lash Accent & Highlight Tracking**: Wrap inner lash tufts or upper-lid sparkles in a compact `2×2` `WarpDeformer` so highlights follow the closing lash curve without detaching or smearing.
5. **Upper-Lash Arc Preservation**:
   - In Cubism Editor, enable `Extended Interpolation` (`Ellipse Interpolation`, `Points: 2–3`, `Scale: 1.0`) on wing lash tufts and trace a `Deform Path` along the main upper lash line.
   - In Turboism MCP, bind explicit intermediate keys (`[0.0, 0.35, 0.7, 1.0]`) on `ParamEyeLOpen / ROpen` and author curved `bend` (`archY`) + `sculpt` arcs at `0.35` and `0.7` with `local_fold == 0`.
6. **Iris / Pupil & Catchlight Physics (Two 2-Stage Blend Shape Methods)**:
   - **Catchlight Physics**: Bind two physics-driven `Blend Shape` parameters to translate eye highlights horizontally (left/right) and vertically (up/down).
   - **Jelly Eyes (Pupil / Iris Wobble)**: Use concentric radial iris topology and bind two physics-driven `Blend Shape` parameters to apply horizontal squeeze, vertical squeeze, and subtle concave/convex wobble on the iris/pupil ArtMesh. Verify complete closure at the target frame rate.
7. **Macro Orbital Unification & Bilateral QA**: Optionally add a broad forehead-to-cheek Blend Shape `WarpDeformer` (`8×8` conversion grid) for subtle orbital squash-and-stretch, then verify both eyes together with front hair visible across Neutral Open (`1.0`), Mid-Blink (`0.7`, `0.35`), Normal Closed (`0.0`), Smiling Closed (`EyeOpen = 0.0, EyeSmile = 1.0`), and Happy Open + Mouth Open (`MouthOpenY = 1.0`).

| Blink Polish Stage | Target Elements | Recommended Turboism MCP Operations |
| :--- | :--- | :--- |
| **Blend Shape Channels** | Orbital follow-through, blush lift, lash rebound, jelly iris | `turboism.parameters.apply` (`type: "blend_shape"`, `range: [-30, 30]` or `[-1, 1]`) |
| **Lower-Lash Pivots** | 3–4 lower eyelash clusters per eye | `turboism.model_objects.apply` (`kind: "rotation_deformer"`, root pivots) + `keyforms.manage` or `blend_shapes.apply` |
| **Orbital / Blush / Accent Warps** | Socket warp, blush warp, `2×2` highlight warps | `turboism.model_objects.apply` (`kind: "warp_deformer"`, `quadTransform: true`) + `blend_shapes.apply` (`sculpt`, `translate`, `scale`) |
| **Upper-Lash Arcs** | Main upper lash + wing lash tufts | `turboism.authoring.keyforms.manage` (`create_points` `[0.0, 0.35, 0.7, 1.0]`, `adjust_mesh` / `adjust_warp` with `bend` + `sculpt`) |
| **Iris Topology & Squash** | Iris, pupil, catchlights | `turboism.authoring.meshes.replace_geometry` (concentric rings) + `blend_shapes.apply` (`wave` `axis: "squash", anchor: "center"`) |
| **Blink Rebound Physics** | Optional iris, highlights or lash movement | Check the target frame rate and verify complete closure after simulation. |
| **Geometry & Visual QA** | All modified eye deformers and ArtMeshes | `turboism.validation.check` (`local_fold == 0`) + `turboism.render.pose_grid` (tight bilateral eye crop) |

---

## 5. Mouth Craft & Extended Facial-Capture Channels

### 5.1 Layering, Clipping Mask Discipline & Dual-Track Lip Skin Anchoring
Establish strict Draw Order and clipping relationships before authoring mouth keyforms so interior layers never poke through the cheek or chin skin:
- **Draw Order (front to back)**: `Upper/Lower Lip Lines` -> `Lip Gloss / Lip Tint` -> `Upper/Lower Lip Cover Skin` -> `Upper Teeth`, `Lower Teeth`, `Tongue`, `Throat Shadow` -> `Oral Cavity Background`.
- **Clipping Mask Discipline**:
  - **Clip all interior layers** (`Upper Teeth`, `Lower Teeth`, `Tongue`, and `Throat Shadow`) strictly to the **Oral Cavity Background** ArtMesh (`turboism.authoring.masks.write` / `import_psd`).
  - Keep **Lip Gloss / Lip Tint** anchored to the upper and lower lip contours (clip to the matching lip-cover skin or bind directly with the lip lines) so gloss never floats over the open cavity.
  - **Zero Bleed Past Lip Cover Skin**: Keep the Oral Cavity Background strictly inside the occlusion area of the upper and lower lip cover skin across all mouth poses and Head XY extremes. On closed (`ParamMouthOpenY = 0`) and near-closure (`0.01..0.10`) poses, collapse the cavity background completely behind the sealed lip seam so teeth, tongue, or dark cavity edges never pierce the lip cover skin.
- **Dual-Track Lip Skin Anchoring**: When sculpting lip curves with Deform Paths or local deformers, pulling only the lip edge drags the outer lip-cover skin into folds and color seams:
  - Anchor the outer perimeter of upper and lower lip-cover skin with a **second stationary boundary path** (or zero-delta boundary vertices) so surrounding cheek and chin skin stays locked.
  - On closed-mouth keyforms, shape the hidden lower lip line to match the upper lip arc closely so half-open interpolation never flashes stray dark lines.

### 5.2 Mouth Rigging Architectures (`3×3`, `5×5` & Extended Capture)
1. **Standard `3×3` (9-Point) or `3×4` (12-Point) Chart (Broad Runtime Compatibility)**:
   - Couple `ParamMouthForm` (`-1` frown, `0` narrow neutral, `+1` wide smile) with `ParamMouthOpenY` (`0.0` closed, `0.5` half-open, `1.0` full open; optionally insert `0.05..0.15` for micro-open/closure safety) across lip lines, lip cover skin, lip gloss, oral cavity background, upper/lower teeth, and tongue:
     - `(+1, 0.0)` smile closed; `(+1, 0.5)` upper-teeth smile (`I` / `E`); `(+1, 1.0)` wide happy open (`A`).
     - `(0, 0.0)` neutral closed; `(0, 0.5)` small rounded open (`U`); `(0, 1.0)` tall oval open (`O`).
     - `(-1, 0.0)` frown closed; `(-1, 0.5)` narrow trapezoid open; `(-1, 1.0)` downturned wide open.
2. **High-Precision `5×5` (25-Point) Chart**:
   - Couple `ParamMouthForm` (`-1.0, -0.5, 0.0, +0.5, +1.0`) with `ParamMouthOpenY` (`0.0, 0.25, 0.5, 0.75, 1.0`) when the character needs finer vowel differentiation (`A / I / U / E / O`), delicate micro-openings, and smooth half-smile/pout transitions without linear-interpolation collapse.
3. **Cubism 5 Blend Shape Vowels (`A / I / U / E / O`)**:
   - Author each vowel as an additive `Blend Shape` parameter (`0..1`) and configure **`weightLimits`** (`turboism.authoring.blend_shapes.apply`) so simultaneous visemes never tear lip corners.
4. **VBridger (VB) Parameters (Optional)**:
   - When the user requests **VBridger / VB parameters**, consult [vbridger-parameters.md](vbridger-parameters.md) for the exact case-sensitive parameter IDs, value ranges, Blend Shape layering rules, and official VBridger tutorials.

### 5.3 Oral Interior Perspective (Teeth & Tongue Translation and Deformation)
Do not leave teeth and tongue as flat static stickers inside the cavity; articulate recessed 3D depth across both mouth keyforms and Head XY turns:
- **Jaw & Form Articulation**:
  - **Upper Teeth**: Stay anchored to the upper jaw; curve along the upper dental arch and reveal subtly on smile/half-open (`I`/`E`) and wide-open (`A`) poses.
  - **Lower Teeth**: Translate downward with the lower jaw drop on `ParamMouthOpenY`, curving along the lower lip contour and tucking cleanly behind the lower lip when closed or narrow.
  - **Tongue**: Sit deeper on the oral floor; drop and curve backward as the jaw opens, compress horizontally on narrow rounded vowels (`O`/`U`), and stay strictly inside the oral cavity clipping mask.
- **Head XY Recessed Parallax (`ParamAngleX / ParamAngleY`)**:
  - **Yaw (`ParamAngleX ±30`)**: Compress the far half of the lips, lip gloss, and dental arch, and give upper/lower teeth and tongue **less lateral travel** than the outer lips so the near lip naturally overlaps the far interior.
  - **Pitch (`ParamAngleY ±30`)**: On pitch up (`+30`), expose more of the upper teeth and drop the tongue deeper; on pitch down (`-30`), expose more of the lower teeth and upper tongue surface while tucking the upper teeth behind the upper lip.
  - Verify diagonal wide-open poses (`ParamAngleX = ±30, ParamAngleY = ±30, ParamMouthOpenY = 1.0`) to confirm clean interior perspective and zero bleed outside the lip cover skin.

---

## 6. 2.5D Sculpting, Multi-Stage Physics & Composite QA

### 6.1 Head & Body 2.5D Sculpting Targets
- **Horizontal yaw**. Use the calibration table in `turboism://guides/modeling-reference`. Measure both eyes independently. Test cheek clearance and nose travel at ±15 and ±30.
- **Profile Line Fading**: Place front-only chin tip lines or nostril accents on separate micro-layers and fade their `Opacity` down as `|ParamAngleX| -> 30` while fading in profile bridge highlights.
- **Pitch and diagonals**. Preserve the original chin contour and skull volume. Check the facial centerline, hair roots and collar at each corner.
- **Body XYZ and breathing**. Hold the pelvis and compress the far shoulder on turns. Start with 3–6 degrees of waist roll at Z endpoints. Bind `ParamBreath` directly to chest lift and expansion only. Keep both shoulders still during breathing.
- **Arm swing**. Use `ParamBreath` as the physics input for one shared `type: "blend_shape"` output, such as `ParamArmBreath`. Mirror rotations about the shoulder pivots. Both arms swing inward together and outward together. Keep the timing identical and the rotation signs opposite.
- **Layer continuity**. Match displacement along shared edges and taper chest motion to zero at fixed boundaries. Preserve overlap beneath sleeves and straps. Sweep `ParamBreath` from `0` to `1` and back with physics off. Only the chest and its covering layers should move. Enable physics and repeat through body turns and reversals. Reject shoulder lift, gaps, exposed edges or abrupt steps at the neckline, armholes and torso seams.

### 6.2 Multi-Stage Physics, Chest/Garment Blend Shapes & Toggles
- **Physics**. Query `turboism.physics.presets` first. Choose the target frame rate. Tune each positive-length segment to actual movement and clearance.
- **Female Chest Physics (`Blend Shape`)**: Author chest physics on `type: "blend_shape"` parameters split into **Horizontal (`H`, 1 stage: left/right horizontal deformation)** and **Vertical (`V`, 2 stages: Stage 1 up/down bounce deformation; Stage 2 inward gathering and outward spread)**. Preserve smooth visual continuity across cleavage, neckline, collar, and adjacent torso artwork throughout all H/V combinations.
- **Garment Physics (`Blend Shape`)**: Use `type: "blend_shape"` parameters driven by physics—use **3-stage physics** for light, thin, or long garments (skirts, capes, flowing sleeves, long ribbons) and **1-stage physics** for short or compact garments (short hems, collars, small bows).
- **Detachable Garment & Accessory Toggles (`Blend Shape`)**: For items designed to be removable or intentionally toggleable (jackets, hairbands, bows, props), control visibility (`Opacity: 0% <-> 100%`) via dedicated `type: "blend_shape"` parameters rather than ordinary multiplied parameters.
- **Damped Follow-Through (Elastic Recoil)**: Optionally route secondary layers (subtle torso counter-twist, ear flutter, hat/headband inertia, or soft cheek settle) through damped physics groups driven by `ParamAngleX / Y / Z` (`Angle` or `Position X`, moderate mobility) so rapid turns settle with natural inertia.

### 6.3 Composite Stress QA & Runtime Hygiene
- Always validate both isolated axes and **composite stress poses** via `turboism.validation.check` (`local_fold == 0`) and `turboism.render.pose_grid`:
  - **Half-Blink**: `ParamEyeLOpen = 0.3, ParamEyeROpen = 0.3` (verify zero sclera bleed, clean lash arc, and no lid creasing).
  - **Diagonal Wide-Open Mouth**: `ParamAngleX = ±30, ParamAngleY = ±30, ParamMouthOpenY = 1.0` (verify lip-skin coverage, teeth/tongue clipping, chin meridian continuity, and pinned neck collar).
- For `.exp3.json` expressions, use **`Multiply`** (never positive `Add`) on `ParamEyeLOpen / ROpen` and keep `ParamMouthOpenY` and `ParamEyeBallX / Y` at `0` (details in [live2d-official-animation.md](live2d-official-animation.md)).

---

## 7. Trilingual Glossary & Vendor-Neutral Search Keywords

### 7.1 Trilingual Terminology & Turboism Mapping

| English | 中文 | 日本語 | Role & Turboism MCP / Plugin Mapping |
| :--- | :--- | :--- | :--- |
| **ArtMesh / Topology** | 图形网格 / 网格拓扑 | アートメッシュ / メッシュ割り | Textured triangle mesh; `turbo-mesh`, `geometric-mesh-layout`, `turboism.authoring.meshes.*` |
| **Warp Deformer** | 弯曲变形器 | ワープデフォーマ | Bezier control cage with conversion grid; `warp-deformer-alt-symmetry`, `turboism.authoring.warps.*` |
| **Rotation Deformer** | 旋转变形器 | 回転デフォーマ | Rigid pivot rotation and scale container; `turboism.authoring.rotations.*` |
| **Parameter & Keyform** | 参数与关键点 | パラメータ / キーフォーム | Value slider storing interpolated forms; `parameter`, `turboism.authoring.keyforms.manage` |
| **Synthesize Corners** | 四角合成 | 四隅のフォームを自動生成 | Generates diagonals from cardinal `X/Y` poses; prefer `project_head_3d` in MCP |
| **Blend Shape** | 融合变形 | ブレンドシェイプ | `SDK 5.0+` additive delta parameter without grid explosion; `turboism.authoring.blend_shapes.*` |
| **Weight Limits** | 权重限制设置 | ブレンドシェイプの重み制限 | Caps simultaneous Blend Shape stacks (such as `AIUEO`); `blend_shapes.apply` `weightLimits` |
| **Deform Path** | 变形路径 | 変形パス | Spine control curve for smooth hair and lip arcs (width and hardness controls) |
| **Glue** | 胶水 | グルー | Weighted vertex seam binding across two ArtMeshes; `turboism.glues.read` / `write` |
| **Skinning** | 蒙皮 | スキニング | Splits a mesh along a Deform Path into a glued rotation chain; `turboism.authoring.skinning.*` |
| **Clipping / Reversed Mask** | 剪贴蒙版 / 反蒙版 | クリッピング / 反転マスク | Constrains rendering inside or outside mask shapes; `clipmask-viewer`, `turboism.authoring.masks.*` |
| **Draw Order / Group** | 绘制顺序 / 组 | 描画順 / グループ | `0–1000` depth sorting and part-level draw-order overrides |
| **Offscreen & Blend Mode** | 离屏绘制与混合模式 | オフスクリーン / ブレンド | `SDK 5.3+` Part offscreen compositing, opacity, and masks; `turboism.authoring.properties.*` |
| **Extended Interpolation** | 扩展插值 | 拡張補間 | Elliptic or SNS arc paths to avoid linear midpoint shrinkage |
| **Physics Pendulum** | 物理模拟（多段钟摆） | 物理演算（振り子） | Multi-node pendulum sway from angle/position inputs; `physics-editor`, `turboism.physics.*` |
| **Damped Follow-Through** | 物理增幅（弹性跟随） | 物理演算による動きの増幅 | Damped pendulum recoil layered over head, ear, or torso turns |
| **Jelly Eyes** | 果冻眼 | 瞳揺れ / 目パチ物理 | Reverse blink-triggered pendulum rebound on iris, highlights, and lashes |
| **Texture Atlas** | 纹理集 | テクスチャアトラス | Packed `2^n` square PNG sheets; `atlas-maxrects-bssf`, `atlas-dalsoo-polygon`, `turboism.atlas.*` |

### 7.2 Vendor-Neutral Trilingual Search Keywords

Use these domain-native queries when researching unfamiliar proportions, facial contours, or motion dynamics (see `SKILL.md` Section 4.2):

| Rigging Challenge | English Queries | Chinese Queries (中文) | Japanese Queries (日本語) |
| :--- | :--- | :--- | :--- |
| **Head XY & Cheek S-Curve** | `Live2D head XY perspective cheek S-curve`, `Live2D synthesize corners diagonal jaw fix` | `Live2D 九轴 侧脸 S线 颧骨 下巴 修型`, `Live2D 四角合成 斜角 脸歪 修正` | `Live2D 角度XY 横顔 輪郭 立体感 コツ`, `Live2D 四隅自動生成 斜め 顔 歪み 修正` |
| **Nose Profile & Line Fade** | `Live2D anime nose 3D profile turn rigging` | `Live2D 鼻子 九轴 侧脸 立体感 藏线` | `Live2D 鼻 角度X 横顔 立体 線消し` |
| **Eye Rig, Reversed Mask & Jelly** | `Live2D eye rigging reversed mask glue sclera`, `Live2D jelly eye physics pendulum settings` | `Live2D 眼睛 精细绑定 反蒙版 胶水 防漏白`, `Live2D 果冻眼 物理 参数设置` | `Live2D 目 モデリング 反転マスク グルー 白目 はみ出し`, `Live2D 瞳揺れ 物理演算 設定` |
| **Mouth Grids & Extended Capture** | `Live2D 9-point mouth chart rigging deform path`, `Live2D ARKit mouth blendshape rigging` | `Live2D 九格口型 十二格 AIUEO 变形路径`, `Live2D 面捕 精细口型 融合变形` | `Live2D 口 9点 あいうえお 変形パス モデリング`, `Live2D 口 ブレンドシェイプ 拡張` |
| **Body XYZ & Breathing** | `Live2D body XYZ torso turn shoulder rig` | `Live2D 身体九轴 胸腔 透视 高低肩 呼吸` | `Live2D 体の動き XYZ 呼吸 肩 回転デフォーマ` |
| **Multi-Stage Hair & Follow-Through** | `Live2D multi-stage hair physics skinning wave`, `Live2D secondary physics head bounce follow-through` | `Live2D 头发 三段物理 钟摆 蒙皮 S波`, `Live2D 物理增幅 弹性九轴` | `Live2D 髪揺れ 物理演算 3段 スキニング`, `Live2D 物理演算 動き 増幅 弾力` |
| **PSD Cutting & Overpaint** | `Live2D PSD layer separation overpaint guide` | `Live2D 拆件规范 补图 眼睛 嘴巴 关节` | `Live2D パーツ分け 描き足し 口 目 関節` |
