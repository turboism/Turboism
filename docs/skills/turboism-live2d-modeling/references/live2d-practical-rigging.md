# Live2D Cubism Practical Rigging, Pro Tips & Terminology Reference

Use this reference alongside [live2d-official-modeling.md](live2d-official-modeling.md), [live2d-official-animation.md](live2d-official-animation.md), and [eye-blink-secondary-motion.md](eye-blink-secondary-motion.md) for production-proven rigging order, facial expression authoring (eyes, brows, 9-point and VBridger mouths), topology rules, physics augmentation, and trilingual search keywords.

---

## 1. Eight-Stage Live2D Rigging SOP

Follow this non-destructive sequence so mesh regeneration or hierarchy edits never invalidate authored keyforms: **Topology -> Hierarchy -> Local Facial Expressions -> Head XYZ -> Body XYZ & Skinning -> Multi-Stage & Augmented Physics -> Atlas & Composite Visual QA -> Export**.

### Stage 1: PSD Separation & Overpaint Preparation
1. **Maintain Dual PSDs**:
   - **Working PSD**: Retain layer groups, live masks, line art, and paint layers for revisions.
   - **Import PSD**: Merge each movable part into one uniquely named layer in `RGB`, `8-bit/channel`, `sRGB` color profile. Use layer `Opacity` instead of `Fill`.
2. **Required Overpaint & Separation Checklist**:
   - **Eyes & Brows**: Separate eyebrows, double-eyelid creases, upper eyelashes (main line plus optional inner/mid/outer clusters), lower eyelashes, upper/lower eyelid cover skin (if used), sclera (`EyeWhite`), eyeball shadow, iris base, pupil, and 2–3 independent catchlights. Pull sclera edges slightly inside the eye opening so white never leaks when closed.
   - **Nose & Mouth**: Separate nose highlight/point from the profile bridge line. Separate upper lip line, lower lip line, upper/lower lip cover skin, mouth interior cavity, throat shadow, tongue, upper teeth, and lower teeth (clip teeth and tongue to the mouth interior). Overpaint upper and lower lip skin well outward so wide-open mouths never expose the cavity backing.
   - **Head & Hair**: Separate front bangs clusters and ahoge, layered left/right side locks, ear contours and inner ears, face base (complete under features and chin), cheek blush, jaw shadow, and back hair (crown cap plus multiple lower locks overpainted behind neck and shoulders).
   - **Torso & Limbs**: Extend the neck upward behind the chin and downward inside the collar. Separate chest/collar/ribbons, torso core, waist/pelvis, front/back skirt layers, and upper arm, forearm, and hand joints with **circular ball-joint overlap overpaint** so limb rotations never split open.

### Stage 2: Import, Clipping Masks, Meshing & Atlas Initialization
1. **Target SDK & Clipping Masks**: Confirm the Target SDK (`SDK 5.0` or `SDK 5.3`) immediately after import. Bind standard clipping groups (iris/pupil/shadow -> sclera; teeth/tongue -> mouth interior; blush/jaw shadow -> face base; hair highlights -> matching locks). In Turboism MCP, batch-sync PSD clipping groups with `turboism.authoring.masks.import_psd`.
2. **Generate Topology Before Rigging**: Imported PSD layers start as 4-vertex quads. Finish meshing before binding parameters because regenerating auto-mesh after rigging discards or distorts keyforms.
   - **Rigid or Flat Parts** (pins, buttons, flat panels): Use `turboism.authoring.meshes.auto_mesh` with `preset: "light"` or `"standard"`.
   - **High-Deformation Parts** (eyelashes, lip lines, eyebrows, long hair locks, ribbons): Use manual stroke/symmetric meshing, curvature-aware `turbo-mesh`, `turboism.authoring.meshes.auto_mesh` (`preset: "heavy"` or `"deformation"`), or explicit vertices via `turboism.authoring.meshes.replace_geometry`.
3. **Initialize Texture Atlas**: Create a power-of-two square Texture Atlas (`2048×2048` or `4096×4096`) and verify zero overlapping or out-of-bounds meshes (`turboism.atlas.read` / `plan` / `apply`).

### Stage 3: Top-Down Deformer Hierarchy Planning
Build the complete parent-child deformer tree before authoring any keyforms:
1. **Top-Down Skeleton Chain**: `Body_Rot_Z` (pelvis/hip pivot) -> `Body_Warp_XY` (`4×4` or high-density conversion grid) -> branching into `UpperBody_Warp`, `LowerBody_Warp`, `Breath_Warp`, left/right `UpperArm -> Forearm -> Hand` rotation chains, and `Neck_Rot_Z -> Head_Rot_Z -> Head_Warp_XY`.
2. **Strict Facial Depth-Parallax Separation**: Under `Head_Warp_XY`, separate layers strictly by Z-depth from front to back:
   - `Nose_Warp_XY` (front-most apex) -> `Hair_Front_XY` -> `Features_Warp_XY` (eyes, brows, mouth in independent child deformers) -> `Hair_Side_XY` -> `Face_Warp_XY` -> `Ears_Warp_XY` (behind jaw pivot) -> `Hair_Back_XY` (rear-most).
   - Never merge `Nose` and `Ears` into `Face_Warp_XY`; opposite parallax directions destroy 2.5D head turns.
3. **Motion-Parent / Physics-Child Nesting Rule**: Place angle-tracking (`XY`) deformers as parents and secondary swing (`Physics`) deformers as children—or layer physics on the same object via `Blend Shape` parameters. Putting physics above XY drags child ArtMeshes outside the XY control cage.
4. **Bounding-Box Safety Margin**: Pad every parent `WarpDeformer` **6%–15%** beyond its children (`paddingRatio: 0.08..0.15`). Vertices outside the Bezier hull trigger expensive runtime extrapolation (`1` -> `4 + 2n`) and cause edge tearing.

### Stage 4: Fine Facial Rigging (Eyes, Brows & Mouth)
Enable **Lock Default Forms** before authoring facial expressions so local shapes are verifiable during later Head XY turns.

1. **Eyes & Smile Eyes (`2×2` Coupled Grid)**:
   - Bind `ParamEyeLOpen` / `ParamEyeROpen` (`0` closed, `1` normal open, optional `1.2..1.5` wide surprise). Author `0` full closure first (align upper lash cleanly over lower lash and contract sclera completely inside the lash line), then add an intermediate mid-blink keyform at **`0.2–0.35`** to fix eyelid creases and lash arc collapse.
   - Bind `ParamEyeLSmile` / `ParamEyeRSmile` (`0` neutral, `1` smiling crescent). Combine `Open` and `Smile` (`turboism.parameters.apply` `combine`) and verify all four corners (`(0,0)`, `(1,0)`, `(0,1)`, `(1,1)`).
   - Bind `ParamEyeBallX` / `ParamEyeBallY` (`-1..1`) and `ParamEyeBallForm` (`-1..1`), adding subtle upper/lower eyelid follow-through as gaze shifts.
   - For organic orbital skin, blush lift, lower-lash flutter, and jelly-eye rebound, follow [eye-blink-secondary-motion.md](eye-blink-secondary-motion.md).
2. **Multi-Dimensional Eyebrows**:
   - Separate displacement from bending across nested deformers: bind `ParamBrowLY/RY` (vertical lift) and `ParamBrowLX/RX` (inner pinch) on an outer deformer, and bind `ParamBrowLAngle/RAngle` (sad/angry tilt) and `ParamBrowLForm/RForm` (arch curvature) on an inner deformer or ArtMesh.
3. **Mouth Rigging (Choose by Tracking Target)**:
   - **Option A — Standard `3×3` 9-Point Chart (Best General VTS Value)**: Combine `ParamMouthForm` (`-1` frown, `0` narrow neutral, `+1` wide smile) with `ParamMouthOpenY` (`0` closed, `0.5` half-open, `1.0` full open; optionally insert `0.15` for a `3×4` 12-point chart):
     - `(+1, 0.0)` smile closed; `(+1, 0.5)` upper teeth smile (`I` / `E`); `(+1, 1.0)` wide happy open (`A`).
     - `(0, 0.0)` neutral closed; `(0, 0.5)` small rounded open (`U`); `(0, 1.0)` tall oval open (`O`).
     - `(-1, 0.0)` sad or serious frown closed; `(-1, 0.5)` narrow trapezoid open; `(-1, 1.0)` angry or shocked downturned wide open.
   - **Option B — Cubism 5 Blend Shape Vowels (`A / I / U / E / O`)**: Author each vowel as an additive `Blend Shape` parameter (`0..1`) and configure **`weightLimits`** via `turboism.authoring.blend_shapes.apply` so simultaneous vowels never tear the lip corners.
   - **Option C — VBridger ARKit High-Precision Mouth**: Layer `JawOpen` (`0..1`), `MouthFunnel` (`0..1`), `MouthPressLipOpen` (`-1..1`), `MouthPuckerWiden` (`-1..1`), `MouthX` (`-1..1`), `MouthShrug` (`0..1`), `CheekPuffL/R` (`0..1`), and `TongueOut` (`0..1`). Drive additive offsets (`MouthX`, `MouthPuckerWiden`, `CheekPuffL/R`) with `Blend Shape` parameters and damped follow-through physics to avoid Cartesian keyform explosion.

### Stage 5: Head XYZ Nine-Axis & 2.5D Perspective Sculpting
Follow the **cardinal cross -> corner synthesis -> diagonal polish** order:
1. **Horizontal Yaw (`ParamAngleX`, `-30, 0, +30`)**: Enforce depth parallax (`Nose +7–9%` > `Bangs +5–7%` > `Eyes/Mouth +4–6%` > `Face Midline +2–3%` > `Neck Pivot 0%` > `Ears -3–5%` > `Lower Back Hair -6–10%`). Compress far eye width to `62%–75%`, sculpt a 3-phase far-cheek S-contour (outer socket indent -> cheekbone curve -> tapered jaw), and preserve `5–8 px` skin clearance between nose tip and far inner eye corner.
2. **Vertical Pitch (`ParamAngleY`, `-30, 0, +30`)**: Up-tilt (`+30`) lifts and rounds the chin into a soft U-arc while arching features upward (`∩`); down-tilt (`-30`) sharpens the chin into a V-taper while expanding the cranium downward, arching features downward (`∪`), and keeping the back-hair crown locked to the skull.
3. **Corner Synthesis & Diagonal Correction**: Use `turboism.authoring.keyforms.manage` with `project_head_3d` (preferred fold-free 3D anime solver across all 9 cells) or Synthesize Corners, then verify all four diagonals `(±30, ±30)` keep glabella -> nose -> philtrum -> chin on one smooth curved meridian with zero collar detachment.
4. **Head Roll (`ParamAngleZ`, `-30, 0, +30`)**: Rotate `Head_Rot_Z` `12°–16°` with `Neck_Rot_Z` following `30%–40%` plus soft neck stretching.

### Stage 6: Body XYZ, Breathing & Limb Skinning
1. **Body Nine-Axis (`ParamBodyAngleX / Y / Z`, `-10..10`)**: Shift collarbone, tie, and ribcage toward the turn side on `Body X` while foreshortening the far shoulder and counter-balancing the skirt/hips; expand ribcage subtly on `+Body Y`; rotate `8°–11°` around the pelvis/waist pivot on `Body Z`.
2. **Non-Stretching Arm Breathing (`ParamBreath`, `0..1`)**: Place `Breath_Warp` above upper-body shoulders and keep arms inside child `RotationDeformer` nodes. When a parent `WarpDeformer` lifts the shoulder points, child `RotationDeformer` arms translate and tilt slightly **without stretching or squashing arm proportions**.
3. **Skinning for Long Hair, Ribbons & Tails**: Lock the parent deformer hierarchy first, trace a root-to-tip path, and apply Skinning (`turboism.authoring.skinning.inspect` / `apply`) to build a glue-stitched rotation chain ready for multi-stage physics.

### Stage 7: Multi-Stage Pendulums, Jelly Eyes & Augmented Physics
1. **Preset-First Multi-Stage Blend Shape Waves**: Always query `turboism.physics.presets({action: "list"})` first. Drive front, side, and back hair, skirts, sleeves, and chest with 3–4 node `settingFps: 120` pendulums mapped to additive `Blend Shape` stages (`vertexIndex: 1, 2, 3`). Run `autoBoostOutput: true` or `turboism.physics.simulate({action: "boost_output"})` until peak `maxOutputPercent` lands at **`80%–100%`** (never clip continuously past `115%`).
2. **Jelly Eyes**: Drive short-period 3-node pendulums from `ParamEyeLOpen` / `ParamEyeROpen` (`reverse: true`) into iris squash and catchlight bounce Blend Shapes.
3. **Augmented Physics (Elastic Follow-Through)**: Route secondary layers (subtle chest counter-twist, ear flutter, hat/headband inertia, or soft cheek/face bounce) through damped physics groups taking `ParamAngleX / Y / Z` (`Angle` or `Position X` input, moderate mobility) so rapid head stops settle with organic recoil.

### Stage 8: Atlas Optimization, Composite Pose QA & Export
1. **Composite Stress Poses**: Test beyond isolated axes using `turboism.validation.check` (`local_fold == 0`) and `turboism.render.pose_grid`. Always inspect **half-blink (`ParamEyeLOpen/ROpen = 0.3`)** and **diagonal wide-open mouth (`ParamAngleX = ±30`, `ParamAngleY = ±30`, `ParamMouthOpenY = 1.0`)**.
2. **Runtime Draw-Call Hygiene**: Keep neighboring `Draw Order` layers sharing one texture page, blend mode, and clipping mask grouped together, and keep ordinary bindings per object at `<= 2–3`.
3. **Embedded Export**: Export `.moc3`, `.model3.json`, `.physics3.json`, and `.cdi3.json` (enable hidden parts needed for toggle poses) and calibrate live input curves in Cubism Viewer or VTube Studio.

---

## 2. Pro Tips & High-Frequency Gotchas

### Mesh Topology & Deform Paths
- **Double-Row Sandwich Line Meshing**: Never place a single center row of vertices along thin dark lines (eyelashes, lip lines, jawlines), because bending creates harsh angular kinks. Place **two tightly parallel rows hugging both edges of the stroke**, connected with balanced acute/equilateral triangles, and eliminate sliver triangles.
- **Dual-Track Lip Skin Anchoring**: When rigging lips with a Deform Path, drawing only one path along the lip line stretches the entire outer skin mask and causes self-intersections. Draw a **second stationary anchor path along the outer perimeter of the lip-cover skin** to lock surrounding face skin in place. On closed mouths, match the hidden lower lip arc to the upper lip curve so half-open interpolation never reveals stray lines.
- **Rotation Shrinkage & Extended Interpolation Limits**: Moving vertices or Warp control points across a wide arc with linear interpolation shrinks volume at the 50% midpoint. Use a `RotationDeformer` for rigid rotations. Reserve Extended Interpolation (Ellipse / SNS) for curved tracks that truly require it, and keep multi-parameter objects to **`<= 10` interpolation points** with key spacing **`>= 0.03`** to avoid `.moc3` bloat.

### Masks, Reversed Masks & Glue
- **Reversed Mask + Glue vs. Skin Patches**: Flat skin patches over sclera reveal hard color seams over gradients, blush, or translucent bangs. On `SDK 4.0+`, contract the sclera mesh and bond upper/lower lash inner edges to the sclera perimeter with **Glue**, or use a **Reversed Mask** (`invertedMask: true`) for complex multi-layer eye makeup.
- **Mask Caps & Offscreen Resolution**: Keep unique clipping mask combinations within **`36`** (Web/Native default; `64` per Unity scene). Never use a full-body layer as a clipping mask because its stretched offscreen resolution blurs every clipped edge.
- **Glue Topology Lock**: Copy and paste matching mesh topology (`Copy/Paste Mesh`) across seams before applying Glue (neck-to-collar, split sleeves, lash-to-sclera). **Always unbind Glue before adding or deleting mesh vertices** to prevent exploding vertices or corrupted weights.

### Silhouettes & Expressions
- **Profile Line Fading**: Separate front-only chin tip lines or nostril accents onto dedicated micro-layers and fade their `Opacity` out as `|ParamAngleX| -> 30` while fading in profile nose-bridge highlights.
- **Expression Blink-Lock Trap (`.exp3.json`)**: Never apply positive **`Add`** offsets (for example `+0.3`) to `ParamEyeLOpen / ROpen` in wide-eyed expressions, because tracked blinks (`0`) sum to `0.3` and refuse to close. Always set eye-open expression overrides to **`Multiply`**, and leave `ParamMouthOpenY` and `ParamEyeBallX/Y` at default `0`.

---

## 3. Trilingual Glossary & Turboism MCP / Plugin Mapping

| English | 中文 | 日本語 | Role & Turboism MCP / Plugin Mapping |
| :--- | :--- | :--- | :--- |
| **ArtMesh / Topology** | 图形网格 / 网格拓扑 | アートメッシュ / メッシュ割り | Textured triangle mesh; `turbo-mesh`, `geometric-mesh-layout`, `turboism.authoring.meshes.*` |
| **Warp Deformer** | 弯曲变形器 | ワープデフォーマ | Bezier control cage with conversion grid; `warp-deformer-alt-symmetry`, `turboism.authoring.warps.*` |
| **Rotation Deformer** | 旋转变形器 | 回転デフォーマ | Rigid pivot rotation and scale container; `turboism.authoring.rotations.*` |
| **Parameter & Keyform** | 参数与关键点 | パラメータ / キーフォーム | Value slider storing interpolated forms; `parameter`, `turboism.authoring.keyforms.manage` |
| **Synthesize Corners** | 四角合成 | 四隅のフォームを自動生成 | Generates diagonal corners from cardinal `X/Y` poses; prefer `project_head_3d` in MCP |
| **Blend Shape** | 融合变形 | ブレンドシェイプ | `SDK 5.0+` additive delta parameter without Cartesian explosion; `turboism.authoring.blend_shapes.*` |
| **Weight Limits** | 权重限制设置 | ブレンドシェイプの重み制限 | Caps simultaneous Blend Shape stacks (such as `AIUEO`); `blend_shapes.apply` `weightLimits` |
| **Deform Path** | 变形路径 | 変形パス | Spine control curve for smooth hair and lip arcs (width and hardness controls) |
| **Glue** | 胶水 | グルー | Weighted vertex seam binding across two ArtMeshes; `turboism.glues.read` / `write` |
| **Skinning** | 蒙皮 | スキニング | Splits a mesh along a Deform Path into a glued rotation chain; `turboism.authoring.skinning.*` |
| **Clipping / Reversed Mask** | 剪贴蒙版 / 反蒙版 | クリッピング / 反転マスク | Constrains rendering inside or outside mask shapes; `clipmask-viewer`, `turboism.authoring.masks.*` |
| **Draw Order / Group** | 绘制顺序 / 组 | 描画順 / グループ | `0–1000` depth sorting and part-level draw-order overrides |
| **Offscreen & Blend Mode** | 离屏绘制与混合模式 | オフスクリーン / ブレンド | `SDK 5.3+` Part offscreen compositing, opacity, and masks; `turboism.authoring.properties.*` |
| **Extended Interpolation** | 扩展插值 | 拡張補間 | Elliptic or SNS arc paths to avoid linear midpoint shrinkage |
| **Physics Pendulum** | 物理模拟（多段钟摆） | 物理演算（振り子） | Multi-node pendulum sway from angle/position inputs; `physics-editor`, `turboism.physics.*` |
| **Augmented Physics** | 物理增幅（弹性跟随） | 物理演算による動きの増幅 | Damped pendulum recoil layered over head, ear, or torso turns |
| **Jelly Eyes** | 果冻眼 | 瞳揺れ / 目パチ物理 | Reverse blink-triggered pendulum rebound on iris, highlights, and lashes |
| **Texture Atlas** | 纹理集 | テクスチャアトラス | Packed `2^n` square PNG sheets; `atlas-maxrects-bssf`, `atlas-dalsoo-polygon`, `turboism.atlas.*` |

---

## 4. Standard & VBridger Parameter Quick Reference

| Category | Standard Parameter ID (ASCII) | Range (Default) | Positive (`+`) Visual Meaning | Recommended Binding Mode |
| :--- | :--- | :--- | :--- | :--- |
| **Head XYZ** | `ParamAngleX` / `Y` / `Z` | `-30..30` (`0`) | `+X` turn viewer-right; `+Y` tilt up; `+Z` roll right | Ordinary (`X×Y` `3×3` grid; `Z` on `RotationDeformer`) |
| **Body XYZ** | `ParamBodyAngleX` / `Y` / `Z` | `-10..10` (`0`) | `+X` turn right; `+Y` chest lift; `+Z` lean right | Ordinary (`X×Y` `3×3` grid; `Z` on waist `RotationDeformer`) |
| **Eye Open** | `ParamEyeLOpen` / `ParamEyeROpen` | `0..1` (`1`; up to `1.5`) | `0` closed, `1` normal open, `>1` wide surprise | Ordinary (`2×2` coupled with `EyeSmile`; add `0.2–0.35` key) |
| **Eye Smile** | `ParamEyeLSmile` / `ParamEyeRSmile` | `0..1` (`0`) | `1` upward smiling crescent | Ordinary (combined with `EyeOpen`) |
| **Gaze & Pupil** | `ParamEyeBallX` / `Y`, `ParamEyeBallForm` | `-1..1` (`0`) | `+X` look right, `+Y` look up; `+Form` dilate | Ordinary `X×Y`; `Blend Shape` optional for `Form` |
| **Eyebrows** | `ParamBrowLY/RY`, `LX/RX`, `LAngle/RAngle`, `LForm/RForm` | `-1..1` (`0`) | `+Y` lift, `-X` knit, `-Angle/-Form` angry/sad | Outer deformer for `XY/Angle`; inner deformer for `Form` |
| **Standard Mouth** | `ParamMouthForm` × `ParamMouthOpenY` | `Form -1..1`, `OpenY 0..1` | `+Form` smile, `-Form` frown; `+OpenY` open | Ordinary `3×3` (9-point) or `3×4` (12-point with `0.15`) |
| **Breath & Cheek** | `ParamBreath`, `ParamCheek` | `0..1` (`0`) | `+Breath` inhale lift; `+Cheek` blush fade-in | `ParamBreath` ordinary/physics; `ParamCheek` Blend Shape |
| **Multi-Stage Physics** | `ParamHairFront/Side/Back` (+ `2/3`), `ParamBreastV/H` | `-30..30` or `-1..1` (`0`) | Pendulum nodes `1, 2, 3` root -> mid -> tip wave | **`Blend Shape`** (eliminates Cartesian keyform explosion) |
| **VBridger Core** | `JawOpen`, `MouthFunnel`, `MouthShrug`, `TongueOut` | `0..1` (`0`) | Jaw open, funnel pucker, lip shrug, tongue out | `JawOpen`/`Funnel` primary grid; `Shrug` outer/Blend Shape |
| **VBridger Lip/Cheek** | `MouthPressLipOpen`, `MouthPuckerWiden`, `MouthX`, `CheekPuffL/R` | `-1..1` (`CheekPuff 0..1`) | Press/open lips, pucker/widen, lateral shift, puff | Primary + damped physics driving additive `Blend Shape` |

---

## 5. Trilingual Aesthetic Reference Search Keywords

Combine these domain-native queries when researching unfamiliar proportions, facial curves, or advanced rigging techniques (Section 4.2 of `SKILL.md`):

| Rigging Challenge | English Queries | Chinese Queries (中文) | Japanese Queries (日本語) |
| :--- | :--- | :--- | :--- |
| **Head XY & Cheek S-Curve** | `Live2D head XY perspective cheek S-curve`, `Live2D synthesize corners diagonal jaw fix` | `Live2D 九轴 侧脸 S线 颧骨 下巴 修型`, `Live2D 四角合成 斜角 脸歪 修正` | `Live2D 角度XY 横顔 輪郭 立体感 コツ`, `Live2D 四隅自動生成 斜め 顔 歪み 修正` |
| **Nose Profile & Line Fade** | `Live2D anime nose 3D profile turn rigging` | `Live2D 鼻子 九轴 侧脸 立体感 藏线` | `Live2D 鼻 角度X 横顔 立体 線消し` |
| **Eye Rig, Reversed Mask & Jelly** | `Live2D advanced eye rigging inverted clipping glue`, `Live2D jelly eye physics pendulum settings` | `Live2D 眼睛 精细绑定 反蒙版 胶水 防漏白`, `Live2D 果冻眼 物理 参数设置` | `Live2D 目 モデリング 反転マスク グルー 白目 はみ出し`, `Live2D 瞳揺れ 物理演算 設定` |
| **9-Point & VBridger Mouth** | `Live2D 9-point mouth chart rigging deform path`, `Live2D VBridger mouth blendshape tutorial` | `Live2D 九格口型 十二格 AIUEO 变形路径`, `Live2D VBridger 口型 融合变形 教程` | `Live2D 口 9点 あいうえお 変形パス モデリング`, `Live2D VBridger 口 ブレンドシェイプ` |
| **Body XYZ & Breathing** | `Live2D body XYZ torso turn shoulder rig` | `Live2D 身体九轴 胸腔 透视 高低肩 呼吸` | `Live2D 体の動き XYZ 呼吸 肩 回転デフォーマ` |
| **Multi-Stage Hair & Augmented Physics** | `Live2D multi-stage hair physics skinning wave`, `Live2D augmented physics head bounce tutorial` | `Live2D 头发 三段物理 钟摆 蒙皮 S波`, `Live2D 物理增幅 弹性九轴` | `Live2D 髪揺れ 物理演算 3段 スキニング`, `Live2D 物理演算 動き 増幅 弾力` |
| **PSD Cutting & Overpaint** | `Live2D PSD layer separation cutting guide VTuber` | `Live2D 拆件规范 补图 眼睛 嘴巴 关节` | `Live2D パーツ分け 描き足し 口 目 関節` |

---

## 6. Curated Official & Community Tutorial Index

- **Official Live2D Documentation & Tutorials**
  - [Live2D Cubism 5 Editor Manual](https://docs.live2d.com/en/cubism-editor-manual/top/)
  - [Workflow Overview (PSD -> Modeling -> Animation -> Export)](https://docs.live2d.com/en/cubism-editor-manual/workflow/)
  - [Material Separation & Dual-PSD Guide](https://docs.live2d.com/en/cubism-editor-manual/divide-the-material/)
  - [Basic Tutorial 3: Adding Facial Expressions (Eyes, Dual-Track Lips, Brows)](https://docs.live2d.com/en/cubism-editor-tutorials/expression/)
  - [Basic Tutorial 5: Adding Facial XY Movement](https://docs.live2d.com/en/cubism-editor-tutorials/xy/)
  - [Glossary](https://docs.live2d.com/en/cubism-editor-manual/glossary/) and [Standard Parameter List](https://docs.live2d.com/en/cubism-editor-manual/standard-parameter-list/)
  - [Blend Shapes](https://docs.live2d.com/en/cubism-editor-manual/blend-shape/) and [Extended Interpolation](https://docs.live2d.com/en/cubism-editor-manual/extended-interpolation/)
- **Community Production Guides**
  - [Live2D Cubism Cookbook — Basic Workflow](https://r3dhummingbird.gitbook.io/live2d-cubism-cookbook/modeling-and-rigging/basic-workflow) and [Deformer Hierarchy](https://r3dhummingbird.gitbook.io/live2d-cubism-cookbook/modeling-and-rigging/deformer-hierarchy)
  - [VIVERSE — VTuber Rigging Tips & Workflow](https://news.viverse.com/post/vtuber-rigging-tips-and-tricks-for-beginners-workflow) and [Step-by-Step Rigging Checklist](https://news.viverse.com/post/rig-2d-vtuber-model-live2d-cubism)
  - [Shiroikarasu — Deform Path Tool Guide](https://shiroikarasu.net/live2d-deform-path-tool-guide-2026/)
  - [Chupuko — Cubism 5.0 Advanced Eye Rigging (Blend Shapes, Glue, Reversed Mask)](https://www.youtube.com/watch?v=p-T3srQ5RZ8) and [Head XYZ + Simple Augmented Physics](https://www.youtube.com/watch?v=1pFJuldwlOQ)
  - [Vyris2D — Complete Eye Rigging Guide](https://www.youtube.com/watch?v=r-qW3QxwP0U)
  - [Live2D Pro Ep.6 — Head Depth & Physics Augmentation](https://www.youtube.com/watch?v=Cd94VOUS7U8)
  - [9-Point Mouth Chart & `:3` Rigging Tutorial](https://www.youtube.com/watch?v=ZeTZLxud7L0)
  - [Official VBridger Tutorial Pt.3 — Advanced Mouth Rigging](https://www.youtube.com/watch?v=7ZpOy3_E3Zo)
