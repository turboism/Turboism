---
name: turboism-live2d-modeling
description: Autonomous, aesthetically accurate Live2D Cubism rigging workflow via Turboism MCP. Covers user-supplied video/model reference intake, anatomical 2.5D head/body deformer hierarchies, silhouette S-curve and facial parallax targets, physics simulation pendulum tuning, Blend Shape additive parameters, high-efficiency batch MCP tool sequences, and two-tier pose-grid visual QA.
---

# Turboism Live2D Cubism Basic & Aesthetic Modeling Skill

Use this skill when rigging a Live2D character model in Cubism Editor through Turboism MCP, from PSD import through studio-grade **Head XYZ** and **Body XYZ** with clean 2.5D perspective and appealing anime silhouettes.

### Bundled Live2D References
Consult these bundled references whenever you need exact Live2D rules, limits, standard parameter IDs, studio eye-blink polish workflows, or animation/export contracts:
- [Live2D Official Modeling Reference](references/live2d-official-modeling.md): Production flow, file types, Target SDK matrix, PSD rules, ArtMeshes, Draw Order, Masks, Blend Modes, Offscreen Drawing, Deformer combinations, Standard Parameter List, Extended Interpolation, Repeat, Glue, Deform Paths, Skinning, Blend Shapes & weight limits, Cubism 5.x assisted rigging, Physics pendulum model, Texture Atlas, and SDK performance rules.
- [Live2D Official Animation & Export Reference](references/live2d-official-animation.md): Pre-animation ID/part contracts, `.can3` scenes & tracks, Dope Sheet & Graph Editor, Unity Bezier limits, Fading, Loop editing, Eye Blinking & Audio Lip-sync, Motion-sync & Physics baking, Pose switching (`.pose3.json`), Facial Expressions (`.exp3.json`), Form Animation (video-only), User Data/Events, and embedded SDK export checklist.
- [Live2D Practical Rigging, Pro Tips & Terminology Reference](references/live2d-practical-rigging.md): Eight-stage production SOP, PSD dual-file overpaint checklist, double-row sandwich line meshing, dual-track lip skin anchoring, `2×2` eye-blink/smile & reversed-mask/Glue anti-sclera-bleed, `3×3`/`3×4` & VBridger ARKit mouth rigging, Augmented Physics bounce, `.exp3.json` Multiply rules, trilingual EN/CN/JP glossary, and search keyword library.
- [Eye Blink Secondary Motion & Polish Reference](references/eye-blink-secondary-motion.md): Additive Blend Shape layering for orbital skin/brow follow-through, blush compression, per-cluster lower-lash `RotationDeformer` flutter, upper-lash highlight tracking, elliptic arc preservation (or explicit mid-blink keyforms `[0.0, 0.35, 0.7, 1.0]`), concentric radial iris topology + jelly-eye rebound physics, and bilateral blink/smile QA.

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
- **Role Labels vs. Display Names**: The hierarchy diagram above uses short English role labels for anatomical structure. Assign every created deformer's display `name` according to the Section 2.1 naming standard.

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

### 2.1 Mandatory Display Naming Standard (Parameters, Parameter Groups, and Deformers)

Apply one consistent hyphen-delimited naming standard to every authored parameter display name, parameter group folder, and deformer display name. Never use generic names such as `Param1`, `WarpDeformer1`, or mixed separators.

| Entity | Display `name` Pattern | Rules | Examples |
| :--- | :--- | :--- | :--- |
| **Parameter** | `<Object>[-Physics]-<Action>[-<Index>]` | Include `-Physics` only for physics-driven parameters. Append `-1`, `-2`, `-3` only when the parameter belongs to a multi-item group. | `Skirt-Physics-HorizontalSway-1`, `FrontHair-Physics-HorizontalSway-2`, `Chest-Physics-HorizontalSway`, `Head-Yaw`, `LeftEye-Open` |
| **Parameter Group** | `<Object>[-Physics]-<Action>` | Use the parameter group as a folder that collects related parameters under one shared prefix without a trailing index. | `Skirt-Physics-HorizontalSway`, `FrontHair-Physics-HorizontalSway`, `Head-Rotation`, `Eyes-Expression` |
| **Deformer** | `<Object>[-Physics]-<Action>[-<Index>]` | Mirror the parameter pattern for WarpDeformers and RotationDeformers. Omit `-Physics` on structural deformers and omit `-<Index>` on single deformers. | `Skirt-HorizontalSway`, `Face-TurnXY`, `Head-RollZ`, `Body-TurnXY`, `BackHair-Physics-HorizontalSway-1` |

Enforce these naming invariants on every model edit:
1. **Preserve canonical parameter IDs**: Keep standard Live2D SDK ASCII IDs (`ParamAngleX`, `ParamEyeLOpen`, `ParamMouthOpenY`, `ParamBodyAngleX`, `ParamBreath`) intact for tracking compatibility. Apply this standard to display `name` fields and use clean ASCII IDs for custom parameters.
2. **Group multi-stage outputs cleanly**: Create one matching parameter group folder (such as `<Object>-Physics-<Action>`) and move every indexed stage (`-1`, `-2`, `-3`) into that folder via `turboism.parameters.apply`.
3. **Follow the user and Cubism Editor language**: Write `<Object>`, the physics tag, and `<Action>` in the user's language and the active Cubism Editor locale (observable from built-in parameter display names in `turboism.parameters.structure.read` or built-in preset display names in `turboism.physics.presets`). When the Cubism Editor uses English, write English display names (`Skirt-Physics-HorizontalSway-1`, `Skirt-Physics-HorizontalSway`, `Skirt-HorizontalSway`). When the Editor uses another locale (such as Chinese or Japanese), write the equivalent localized words while keeping the exact single hyphen (`-`) delimiter and optional segment rules.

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

### 3.1 Fine Facial Rigging (Eyes, Brows & Mouth) & Production Guardrails

Author local facial expressions before Head XYZ turns so every expression stays clean under 2.5D head rotation (see `references/live2d-practical-rigging.md` for full SOP and tables):

1. **Eyes & Smile Eyes (`2×2` Coupled Grid + Anti-Sclera-Bleed)**:
   - Couple `ParamEyeLOpen/ROpen` (`0..1`, optional `1.2..1.5` wide open) with `ParamEyeLSmile/RSmile` (`0..1`). Author `0` full closure first, contract the sclera completely inside the lash arc, and insert a **`0.2–0.35` mid-blink transition keyform** to prevent eyelid creases or lash-tip collapse.
   - On `SDK 4.0+`, avoid flat skin-patch eye covers over blush gradients; bind upper/lower lash inner edges to the sclera perimeter with **Glue** (`turboism.glues.write`) or use a **Reversed Mask** (`invertedMask: true`). Pair `ParamEyeBallX/Y` gaze with subtle upper/lower eyelid follow-through.
2. **Separated Brow Deformers**:
   - Bind `ParamBrowLY/RY` (vertical lift) and `ParamBrowLX/RX` (inner pinch) on an outer deformer, and bind `ParamBrowLAngle/RAngle` (tilt) and `ParamBrowLForm/RForm` (arch curvature) on an inner deformer or ArtMesh.
3. **Mouth Rigging Architectures**:
   - **Standard `3×3` / `3×4` Chart**: Couple `ParamMouthForm` (`-1` frown, `0` neutral narrow, `+1` smile) with `ParamMouthOpenY` (`0, 0.5, 1.0`; optional `0.15` micro-open) covering smile/neutral/frown closed, `I/E`, `U`, `O`, and `A` shapes.
   - **Cubism 5 Blend Shape Vowels**: Author `A / I / U / E / O` as additive `Blend Shape` parameters with **`weightLimits`** (`blend_shapes.apply`) to prevent corner tearing when vowels overlap.
   - **VBridger ARKit Mouth**: Layer `JawOpen`, `MouthFunnel`, `MouthPressLipOpen`, `MouthPuckerWiden`, `MouthX`, `MouthShrug`, `CheekPuffL/R`, and `TongueOut`, placing additive offsets (`MouthX`, `MouthPuckerWiden`, `CheekPuffL/R`) on `Blend Shape` parameters with damped physics.
4. **Critical Mesh, Mask & Expression Invariants**:
   - **Double-row sandwich line meshing**: Place two tightly parallel vertex rows hugging both edges of thin dark strokes (lashes, lip lines, jawlines) rather than a single centerline row.
   - **Dual-track lip skin anchoring**: Anchor the outer perimeter of lip-cover skin separately when bending lip lines, and align the hidden lower lip curve to the upper lip on closed mouths.
   - **Motion-parent / Physics-child nesting**: Keep angle-tracking (`XY`) deformers above physics-swing child deformers (or layer physics via `Blend Shape`), and keep arms inside child `RotationDeformer` nodes under `Breath_Warp` so breathing lifts shoulders without stretching arm proportions.
   - **Glue & Extended Interpolation safety**: Always unbind Glue before adding or removing mesh vertices. Use `RotationDeformer` for rigid arcs; cap Extended Interpolation at `<= 10` points (`>= 0.03` spacing) on multi-axis targets.
   - **Profile line fading & `.exp3.json` Multiply rule**: Fade front-only chin or nostril accents via `Opacity` as `|ParamAngleX| -> 30`. In facial expression files, always use **`Multiply`** (never positive `Add`) on `ParamEyeLOpen/ROpen` so tracked blinks still close fully, and leave `ParamMouthOpenY` and `ParamEyeBallX/Y` at `0`.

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
   - Eyes, mouths & physics: `"Live2D 眼睛 反蒙版 胶水 防漏白"`, `"Live2D 9-point mouth chart rigging"`, `"Live2D VBridger mouth blendshape tutorial"`, `"Live2D augmented physics head bounce tutorial"` (see full trilingual keyword library in `references/live2d-practical-rigging.md`)
   - Torso & outfit turn: `"Live2D 身体九轴 体转XYZ 胸腔 领口 透视"`
3. **Distill into Numeric Control Targets**: Translate retrieved rigger advice directly into Turboism transform parameters, projection settings, or control-point deltas before calling `turboism.authoring.keyforms.manage` (e.g., adjusting `depth`, yaw degree gain, malar row indentation, or diagonal corner chin offsets). Never blindly trial-and-error vertex grids without an explicit geometric hypothesis.

---

## 5. Physics Simulation & Blend Shape Parameters

### 5.1 Studio 120 FPS Physics Simulation & Multi-Stage BlendShape Waves
For secondary-motion parameters — including **front/side/back hair** (3-stage horizontal + vertical waves), **jelly eyes** (iris/highlight/eyelash blink rebound), **chest vertical & horizontal jiggle**, **skirt/ribbon/sleeve waves**, and **accessories** — follow the studio pattern:
1. **Preset-first policy (mandatory)**: call `turboism.physics.presets({action: "list"})` before authoring raw pendulum values. Prefer a Cubism built-in or saved preset: an `inputPreset` such as Head, Body, or Chest, and a `pendulumPreset` such as 2-stage Hair, 3-stage Hair, Light Cloth, Heavy Cloth, Small Chest, or Large Chest. Create a custom preset (`turboism.physics.presets`) only when the character design explicitly demands it.
2. **Multi-stage hair physics (mandatory)**: drive front hair, side hair, back hair, long tails, and ahoge with chained **2-stage or 3-stage** pendulums, for example the 2-stage and 3-stage hair presets `##CUB3-1532` and `##CUB3-1533`. Map progressive outputs to BlendShape stages through `vertexIndex: 1, 2, 3` -> `ParamHairFront/2/3`, `ParamHairSide/2/3`, `ParamHairBack/2/3`, and `ParamHairBackY/2/3`. Never ship single-stage rigid hair.
3. Create `type: "blend_shape"` output parameters (`range: [-30, 30], default: 0`) via `turboism.parameters.apply` (e.g., `ParamHairFront/2/3`, `ParamHairBack/2/3`, `ParamHairBackY/2/3`, `ParamEyeJellyPhyXL/YL/XR/YR`, `ParamBreastV/2/3`, `ParamBreastH`, `ParamSkirtXPhy/2/3`). Name each parameter display `name` and enclosing parameter group strictly with the Section 2.1 convention (`<Object>-Physics-<Action>-<Index>` inside folder `<Object>-Physics-<Action>`).
4. Author smooth 3-stage wave targets in one batch via `turboism.authoring.blend_shapes.apply` using `transform: { wave: { axis: "x"|"y"|"squash", anchor: "top"|"bottom"|"center", stage: 1|2|3, amplitude, flare? } }`:
   - Stage 1 (`stage: 1`): primary root-pinned pendulum swing with subtle arc lift.
   - Stage 2 (`stage: 2`): delayed mid-shaft S-wave follow-through.
   - Stage 3 (`stage: 3`): trailing tip whip (upper 35% pinned).
   - Vertical float/bounce (`axis: "y"`, `flare: 0.12..0.22`) for `HairBackY` and `BreastV`; volume-preserving `axis: "squash"` (`anchor: "center"`) for jelly eyes and soft-body bounce.
5. **Pendulum segment length (mandatory)**: set a positive **`length`** (`> 0`) on every moving node (`index >= 1`). Never pass `radius: 0` or `length: 0`. The tool derives a length only from non-zero `(x, y)` deltas.
6. **Output weight and boosted scale (mandatory)**: set output `weight` (influence percent) to `100` for primary physics channels. Never leave output `scale` at the raw `1.0`. Set `autoBoostOutput: true` on `turboism.physics.apply`, or run `turboism.physics.simulate({action: "boost_output"})` (Cubism Increase Output / `导出调整(提升)`). Verify that peak `maxOutputPercent` reaches about 80–100%; run `reduce_output` when it exceeds 115%.
7. Configure `settingFps: 120` multi-node pendulums via `turboism.physics.apply` (`mode: "upsert"`):
   - **Hair & Skirts (`4-node`, `y: 0/10/20/28`, `mobility: 0.87..0.94`, `delay: 0.90..0.93`, `accel: 1.0/1.0/0.8`)**: 3 outputs mapped to `vertexIndex: 1, 2, 3` (`scale: 29..54`).
   - **Jelly Eyes (`3-node`, `y: 0/10/18`, `mobility: 0.95/0.94`, `delay: 0.80`, `accel: 1.5`)**: driven by `ParamEyeLOpen`/`ParamEyeROpen` (`reverse: true`) -> outputs `vertexIndex: 1, 2` (`scale: 10..14`).
   - **Chest (`4-node` V + `2-node` H, `mobility: 0.95`, `delay: 0.80`, `accel: 1.5`)**: driven by `ParamBodyAngleX/Z` + `ParamBreath` (`scale: 30..40`).
   - **Augmented Physics (Elastic Follow-Through)**: optionally route secondary torso counter-twist, ear flutter, hat/headband inertia, or subtle cheek recoil through damped pendulums driven by `ParamAngleX/Y/Z` (`Angle` or `Position X`, moderate mobility) so rapid head turns settle with natural bounce.

### 5.2 Blend Shape Parameters for Additive Layering
Whenever a parameter uses **additive superposition** on top of base rigging — especially **physics parameters** (hair sway, jelly eyes, cloth sway, thigh jiggle) and **show/hide visibility toggles** (expressions, accessories, props, outfit swaps) — **use Blend Shape parameters** instead of ordinary Cartesian parameter bindings (requires Target SDK `5.0+`):
- Define them with `type: "blend_shape"` via `turboism.parameters.apply`, and author their deformations or opacity toggles via `turboism.authoring.blend_shapes.read` and batched `turboism.authoring.blend_shapes.apply` (supporting `TARGET`, `DELTA`, `transform`, `opacity`, and `weightLimits` with automatic binding).
- Blend Shape parameters coexist safely with ordinary keyforms on the same deformer or ArtMesh without Cartesian keyform explosion, allowing physics and visibility toggles to layer cleanly over Head XYZ / Body XYZ without corrupting corner interpolation.
- Reserve ordinary multi-axis parameter bindings (`turboism.authoring.keyforms.manage` `create_points`) for tightly coupled primary rigs (`ParamAngleX/Y`, `ParamBodyAngleX/Y`) that require explicit corner sculpting.

### 5.3 Preset, Simulation & Simulator Tooling
- `turboism.physics.presets`: list, get, create, update, rename, delete, apply, reset input or pendulum presets, and import or export preset XML through a session file grant.
- `turboism.physics.simulate`: run sweeps, calibrate output scale (`boost_output`, `reduce_output`, `fit_output`, `reset_output_scale`, `reset_max_output`), and export or import `.physics3.json` inline or through a session file grant.
- `turboism.physics.window`: read, open, close, and configure the live simulator window; toggle preview flags; drive playback; read or write cursor tracking; and manage playlists and scene groups.
- Call `turboism.physics.read` with `includeCursorTracking`, `includeWindowState`, `includePresets`, or `includePlaylists` when the workflow needs that state in one read.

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
4. **Generate ArtMesh Topology (Native Auto-Mesh & LLM Self-Meshing)**:
   - Newly imported PSD layers start as 4-vertex quads. Always run `turboism.authoring.meshes.auto_mesh` before rigging to invoke Cubism's native texture-contour Auto-Mesh generator:
     - Rigid pins/buttons/small accessories: `preset: "light"` or `preset: "standard"`.
     - High-detail facial parts (`face`, `eyes`, `mouth`, `brows`) and flowing hair/ribbons/sleeves/skirts: `preset: "heavy"` or `preset: "deformation"`.
     - When you need explicit custom vertex placement along anatomical seams or fold lines, use `turboism.authoring.meshes.replace_geometry({ artMeshId, positions })` (auto UV projection + auto Delaunay triangulation).
   - Similarly, size **WarpDeformer conversion divisions (`columns × rows`)** for smooth `quadTransform: true` curvature: use `6×6`–`10×10` for smaller localized parts (eyes, brows, mouth, ears), and **`16×16`–`24×24`** for high-precision facial S-curves, features, cohesive front/side hair domes, long flowing back hair, neck, and torso turns. Upgrade existing coarse warps losslessly via `turboism.authoring.keyforms.manage` `action: "subdivide_warp"` before running `project_head_3d`.
5. **Target SDK, Glue, Skinning, Repeat/Blend-Shape Parameters & Official Docs**:
   - Strictly obey the model's Target SDK version (Inverted Masks require SDK 4.0+, Multiply/Screen colors require SDK 4.2+, Blend Shapes require SDK 5.0+).
   - **Repeat, Groups & Blend-Shape Parameters**: Use `turboism.parameters.apply` to define normal, repeat (`repeat: true`), or blend-shape (`type: "blend_shape"`) parameters, organize groups (`create_group`, `rename_group`, `delete_group`, `move_to_group`, `set_group_label_color`, `set_parameter_label_text_color`), and pair linked axes (`combine`, `uncombine`). Follow the Section 2.1 naming standard for every parameter display `name` and parameter group folder. Optionally style parameter groups with native Cubism `labelColor` (`"default"`/`"none"`, presets `"red"`..`"gray"`, `#RRGGBB`, or `{red, green, blue, alpha?}`) and optional Turboism palette `labelTextColor` directly in `create_group` or via `set_group_label_color` / `set_parameter_label_text_color`. Ordinary repeat parameters are initialized via `turboism.authoring.keyforms.manage`; Blend Shape parameters use `turboism.authoring.blend_shapes.read` and `turboism.authoring.blend_shapes.apply` (with `TARGET`, `DELTA`, `transform`, `opacity`, and `weightLimits`). Prefer Blend Shape parameters for additive physics outputs and show/hide toggles (Section 5.2).
   - **Batch Properties, Label Colors & Masks**: Use `turboism.authoring.properties.read` / `write` for batch opacity, drawOrder, invertedMask, blendMode, colorComposition, multiply/screen colors, native `labelColor` (`parameter_group`, `part`, `warp_deformer`, `rotation_deformer`, `art_mesh`), and optional palette `labelTextColor` (including `parameter`), and `turboism.authoring.masks.read` / `write` to inspect, set, or clear clipping masks (`maskIds: []`).
   - **Glue & Skinning**: Use `turboism.glues.*` for stitching adjacent ArtMesh seams, and `turboism.authoring.skinning.inspect` / `apply` for non-interactive Skinning from a RotationDeformer chain onto an ArtMesh.
   - Whenever encountering unfamiliar Cubism concepts (Target SDK limits, Standard Parameter IDs, Skinning, Extended Interpolation, Blend Shape weight limits, Physics settings, or Animation/Export contracts), read `references/live2d-official-modeling.md` and `references/live2d-official-animation.md` first before authoring. For practical facial rigging (2×2 eyes, reversed-mask/Glue eyelids, 9-point & VBridger mouths), double-row line meshing, Augmented Physics, and trilingual search keywords, consult `references/live2d-practical-rigging.md`. When polishing eye blinking, eyelash arcs, orbital skin follow-through, or jelly-eye rebound, consult `references/eye-blink-secondary-motion.md`.

### Phase 2: One-Call Spatial, Style & Parameter Discovery
1. Call `turboism.authoring.spatial_summary.read({})`:
   - Extract `canvas`, `modelBounds`, per-part canvas-space bounding boxes, and `totalArtMeshCount` (use `nameContains` or `includeBindings` when filtering large models).
   - Compute `sY` (`+1` or `-1`) from `face.centerY` vs. `lower_body.centerY` / `neck.centerY`.
   - Classify all Parts into semantic buckets: `head_face`, `head_nose`, `head_ears`, `head_features` (eyes, brows, mouth, oral cavity), `hair_front`, `hair_side`, `hair_back`, `neck`, `upper_body`, `lower_body`.
   - *Optional*: If the character has unusual proportions or accessories, run the **Section 4 Real-Time Aesthetic Search** now to calibrate depth and silhouette targets.
2. Call `turboism.parameters.structure.read({})`:
   - Record native `guid`, `id`, `minValue`, `defaultValue`, and `maxValue` for `ParamAngleX`, `ParamAngleY`, `ParamAngleZ`, `ParamBodyAngleX`, `ParamBodyAngleY`, `ParamBodyAngleZ`.

### Phase 3: Single-Batch Deformer Tree & Mesh Reparenting
1. Call `turboism.model_objects.apply` in **one single batch** using intra-batch `tempId` references and `fitPartIds` (plus `paddingRatio`, `pivotAnchorX`, `pivotAnchorY`) so parent deformers, child deformers, auto-fitted bounds, and `reparent_part_meshes` execute together in a single transaction:
   - **Root to Leaf Hierarchy**: `Body_Rot_Z` -> `Body_Warp_XY` (`4x4`, `quadTransform: true`) -> `UpperBody_Warp`, `LowerBody_Warp`, `Neck_Rot_Z` -> `Head_Rot_Z` -> `Head_Warp_XY` (`4x4`, `quadTransform: true`) -> `Hair_Back_XY`, `Ears_Warp_XY`, `Face_Warp_XY`, `Features_Warp_XY`, `Nose_Warp_XY`, `Hair_Side_XY`, `Hair_Front_XY`. Set every created deformer's display `name` with the Section 2.1 `<Object>[-Physics]-<Action>[-<Index>]` standard (such as `Face-TurnXY`, `Head-RollZ`, `Skirt-HorizontalSway`).
   - Pass `"parent": { "kind": "warp_deformer", "id": "$Head_Warp_XY" }` (or the declared `tempId`) in subsequent `create` and `reparent_part_meshes` operations within the same batch.
```json
{
  "operations": [
    { "operation": "create", "kind": "warp_deformer", "tempId": "face_warp", "name": "Face_Warp_XY", "parent": { "kind": "warp_deformer", "id": "head_warp" }, "fitPartIds": ["Part_Face"], "paddingRatio": 0.08, "rows": 4, "columns": 4, "quadTransform": true },
    { "operation": "reparent_part_meshes", "partIds": ["Part_Face"], "includeDescendantParts": true, "parent": { "kind": "warp_deformer", "id": "face_warp" } }
  ]
}
```

### Phase 4: Batched Keyform Binding, Volume Projection & Aesthetic Sculpting
Use `turboism.authoring.keyforms.manage` (up to 256 operations per batch; consecutive edits on the same object coalesce into one native write):
1. Initialize `[min, default, max]` parameter grids via `action: "create_points"` inside `turboism.authoring.keyforms.manage`:
   - 9-cell XY grids (`3 × 3`) on `Head_Warp_XY`, `Face_Warp_XY`, `Features_Warp_XY`, `Nose_Warp_XY`, `Ears_Warp_XY`, `Hair_Front_XY`, `Hair_Side_XY`, `Hair_Back_XY`, `Body_Warp_XY`, `UpperBody_Warp`, `LowerBody_Warp`.
   - 3-cell Z grids on `Head_Rot_Z`, `Neck_Rot_Z`, `Body_Rot_Z`.
2. Author keyforms in the same or follow-up `turboism.authoring.keyforms.manage` batch (omitted coordinate axes default to parameter defaults):
   - **PREFERRED — 3D Anime Head Reference 9-Axis Solver (`project_head_3d`)**:
     - Measure canvas landmarks from `spatial_summary.read` (`includeArtMeshes: true` on head/face/eyes/neck parts):
       - `centerX`: horizontal face center (`face.centerX`).
       - `faceHalfWidth`: half of the face contour width at eye level (`~0.48 * face.width`).
       - `eyeY`: vertical center of the eyes (`eyes.centerY`).
       - `chinY`: bottom edge of the face skin ArtMesh (`face.maxY`).
       - `neckBaseY`: bottom edge of the neck/collar ArtMesh (`neck.maxY`).
     - Choose a built-in 3D anime preset (`"anime_standard"`, `"anime_chibi"`, or `"anime_sharp"`) OR load a user-supplied `.glb`/`.obj` 3D head model via `turboism.files.request_grant` (`mode: "READ"`, `allowedExtensions: ["glb", "obj"]`) -> `turboism.authoring.head3d.load` (`referenceId`).
     - **Neutralize Parent `Head_Warp_XY` First**: If a parent `Head_Warp_XY` sits above per-layer head deformers, call `project_head_3d` with `layer: "head_macro", strength: 0` on `Head_Warp_XY` so child layers never double-transform!
     - Project every anatomical head/neck layer in ONE `keyforms.manage` batch (no need to specify `axes` when standard `ParamAngleX/Y/Z` are bound; `WARP_NORMALIZED` child coordinates convert automatically):
       - `Face_Warp_XY` -> `layer: "face"` (3D occluding cheek S-curve + chin U/V silhouette, guaranteed fold-free)
       - `Features_Warp_XY` (or `Eyes_Warp_XY`, `Mouth_Warp_XY`) -> `layer: "features"` (true 3D eye foreshortening + latitude arch)
       - `Nose_Warp_XY` -> `layer: "nose"` (strongest forward profile apex)
       - `Ears_Warp_XY` -> `layer: "ears"` (behind-jaw parallax + far-ear tuck)
       - `Hair_Front_XY` -> `layer: "hair_front"` (spherical forehead wrap + lower side-bang damping)
       - `Hair_Side_XY` -> `layer: "hair_side"` (cheek-framing side locks)
       - `Hair_Back_XY` -> `layer: "hair_back"` (crown-locked to prevent pitch-down bald-egg ballooning + lower parallax swing)
       - `Neck_Warp` (bound to BOTH `ParamAngleX` and `ParamAngleY`) -> `layer: "neck"` (upper neck skinned to exact 3D skull-neck pivot, collar `neckBaseY` 100% pinned)
       - `Head_XY_Rot` (dedicated `RotationDeformer` bound to `ParamAngleX` & `ParamAngleY`, separate from `Head_Z_Rot` on `ParamAngleZ`) -> `layer: "head_rotation"` (applies spherical 3D cross-axis diagonal tilt `∓3.6°` on up-corners and `±4.2°` on down-corners while keeping cardinal axes level)
     - Stack character-specific fine polish (bangs clearance, ribbons, expression cheek tweaks) AFTER `project_head_3d` using `adjust_warp` with **`fromDefault: false`** and `transform: {units: "relative", sculpt: [...]}`.
   - **Body Volume Projection (`Body_Warp_XY`)** — use `action: "project_head_volume"` (auto-fits a fold-safe dome `profile`; pass `profile: {anchorBottom: 0.7..0.9}` to anchor the waist/pelvis):
     - `Body_Warp_XY`: pass `axes: [{parameterId: "ParamBodyAngleX", component: "YAW", degreesPerUnit: 1.7}, {parameterId: "ParamBodyAngleY", component: "PITCH", degreesPerUnit: 1.2}]`.
   - **Rotation Deformers (`Head_Rot_Z`, `Neck_Rot_Z`, `Body_Rot_Z`)** — use `action: "adjust_rotation"` with `form: { angle }` (or `project_head_3d` with `layer: "head_rotation"`).
3. Author additive secondary-motion targets and expression/prop opacity toggles via `turboism.authoring.blend_shapes.apply`, and configure pendulums via `turboism.physics.apply`.
4. Run `turboism.validation.check` across all modified deformers and ArtMeshes (`checks: ["geometry", "warp", "continuity"]`) and require **`local_fold == 0`** (zero self-intersecting or inverted Bezier cells) and **zero default-form drift** at `(0, 0)`.

### Phase 5: Two-Tier Pose-Grid Visual QA & Refinement Loop
1. Render high-detail verification sheets directly via `turboism.render.pose_grid` (supports up to 24 axes, `{paramId: value}` coordinate maps, and automatic cleanup via `autoRelease: true` by default):
   - **Grid 1 — Head XY 3×3 Matrix with 3D Head Reference Overlay (9 poses)**: Full `{ -30, 0, +30 } × { -30, 0, +30 }` cross-product, **tightly cropped to the head & neck region**, passing `headReference: {preset: "anime_standard" | referenceId, mode: "overlay" | "side_by_side", landmarks}` so you can visually verify cheek silhouette, facial midline, eye-line, mouth-line, and neck collar directly against the 3D reference model (plus clean render without overlay for final visual polish).
   - **Grid 2 — Z Roll, Body XYZ, Expressions & Composite Stress Poses (9+ poses)**: Default `(0,0)`, `AngleZ ±30`, `BodyX ±10`, `BodyY ±10`, `BodyZ ±10`, half-blink (`ParamEyeLOpen = 0.3, ParamEyeROpen = 0.3`), full blink & smiling closed eye, diagonal wide-open mouth (`ParamAngleX = ±30, ParamAngleY = ±30, ParamMouthOpenY = 1.0`), and toggle checks.
2. **Inspect Every Pose Against Both QA Tiers** (never sign off on a single pass if defects appear):
   - **Tier 1 — Mechanical & Topological Checks**:
     - [ ] Sign accuracy: `+X` turns viewer-right, `+Y` tilts head/chest UP, `+Z` rolls cleanly without neck gap or decapitation.
     - [ ] Zero orphaned ArtMeshes floating behind at `(0, 0)` when the head or torso moves.
     - [ ] Zero clipping leaks or composite breakdowns (pupils stay inside sclera during half-blink `0.3` and full blink; teeth/tongue stay inside mouth mask on diagonal wide-open mouth `(±30, ±30)` + `MouthOpenY = 1.0`; bangs do not tear).
   - **Tier 2 — Aesthetic & 2.5D Anatomy Checks (Grid 1 Focus)**:
     - [ ] **Far-Cheek S-Curve**: At `(±30, 0)` and `(±30, -30)`, does the far cheek show a clean temple-to-cheekbone-to-chin S-taper rather than a round balloon bulge or jagged kink? *(If bulging -> pull `Face_Warp_XY` far-column `r1` and `r3` inward).*
     - [ ] **Chin Meridian & U/V Shape**: Is `(0, +30)` a soft U-chin and `(0, -30)` a tapered V-chin? On all 4 diagonal corners `(±30, ±30)`, does the chin point align smoothly with the nose-mouth midline instead of skewing sideways? *(If skewed -> adjust `Face_Warp_XY` cell `(±30, ±30)` at `r4, c2`).*
     - [ ] **Nose & Far-Eye Clearance**: Does the nose show forward profile depth at `±30` without touching or crossing the far inner eye corner? *(If crowding -> reduce `Nose_Warp_XY` X-shift by `1.5%–2%`).*
     - [ ] **Neck-Chin Continuity on Up/Down & Left/Right**: Inspect tight crops of **`(0, +30)` (looking up)**, **`(0, -30)` (looking down)**, and **`(±30, ±30)`** — verify the neck and chin shadow stay seamlessly joined under the jawline with zero detached gap or frozen horizontal neck seam. *(If separated -> bind `Neck_Warp` to `ParamAngleX` + `ParamAngleY` and apply top-edge `sculpt` with `v: 0, radiusY: 0.95`).*
     - [ ] **Wrapping Feature Arch & Ear Tuck**: Is the far eye visibly narrower (`~65%–75%`) than the near eye, do eyes/brows/mouth curve together on up/down pitch, and does the far ear tuck behind the cheek while back hair moves opposite to bangs?
     - *Note*: If multiple aesthetic checks look stiff or unnatural for the character's specific art style, trigger the **Section 4 Real-Time Aesthetic Search**, refine control anchors via `turboism.authoring.keyforms.manage`, re-validate via `turboism.validation.check`, and re-render `pose_grid` to verify the fix.