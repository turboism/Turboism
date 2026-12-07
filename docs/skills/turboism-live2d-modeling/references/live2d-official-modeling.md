# Live2D Cubism Official Modeling Reference

Source: [Live2D Cubism Editor Manual (Cubism 5)](https://docs.live2d.com/en/cubism-editor-manual/top/)

Use this reference when authoring, validating, or troubleshooting Live2D Cubism models (`.cmo3`) through Turboism MCP. It summarizes official Cubism Editor concepts, constraints, standard parameter conventions, and production workflows.

---

## 1. End-to-End Production Flow & File Types

The official Live2D Cubism production flow has four stages:

1. **Source Image Preparation**: Separate the illustration into movable layers and paint hidden areas that become visible during motion.
2. **Modeling (`.cmo3`)**: Import the PSD, generate ArtMeshes, organize Parts and Draw Order, build Deformer hierarchies, bind Parameters and Keyforms, configure Blend Shapes / Glue / Skinning / Physics, and pack the Texture Atlas.
3. **Animation (`.can3`)**: Load `.cmo3` models into scenes, keyframe parameters on the Dope Sheet and Graph Editor, apply Lip-sync / Motion-sync / Physics Bake, and configure Fading or Facial Expressions.
4. **Export**: Export video/images for media pipelines, or embedded runtime files (`.moc3`, `.model3.json`, `.motion3.json`, `.physics3.json`, `.pose3.json`, `.exp3.json`, `.motionsync3.json`, `.cdi3.json`, `.userdata3.json`) for SDK applications.

### Core Modeling & Runtime File Extensions

| Extension | Role |
| :--- | :--- |
| `.cmo3` | Model Workspace source file (includes model geometry, deformers, parameters, and embedded physics settings). |
| `.cmp3` | Exported reusable model part package for import into other `.cmo3` models. |
| `.moc3` | Compiled binary Live2D model data for SDK runtime embedding. |
| `.model3.json` | Manifest linking `.moc3`, texture `.png` files, `.physics3.json`, `.motionsync3.json`, `.userdata3.json`, `.cdi3.json`, and eye-blink/lip-sync parameter groups. |
| `.physics3.json` | Real-time pendulum physics configuration exported from `.cmo3`. |
| `.motionsync3.json` | Audio-to-viseme Motion-sync configuration exported from `.cmo3`. |
| `.cdi3.json` | Display metadata containing human-readable parameter names, part names, and parameter groups. |
| `.userdata3.json` | Per-ArtMesh custom string metadata for SDK runtime hooks. |

> **Compatibility Rule**: `.cmo3`, `.can3`, and `.cmp3` files are backward compatible only. Older files open in newer Editors, but files saved in a newer Editor may fail or corrupt in older Editors.

---

## 2. Target Version & SDK Feature Compatibility

Always match the model's **Target Version** to the destination SDK before authoring features. Selecting a lower Target Version restricts unsupported features. For video-only output (no SDK embedding), use **`SDK(N/A)/Latest Cubism`**.

| Feature | Minimum Target Version | Notes |
| :--- | :--- | :--- |
| New Warp Deformer method | `SDK 3.3 / Cubism 3.3` | Standard for all modern models. |
| Reversed Mask | `SDK 4.0 / Cubism 4.0` | Inverts clipping mask visibility. |
| Multiply Color & Screen Color | `SDK 4.2 / Cubism 4.2` | Keyform-interpolated tinting on Drawables and Deformers. |
| Blend Shape (ArtMesh & Warp Deformer) | `SDK 4.2 / Cubism 4.2` | Additive shape differences on ArtMeshes and Warp Deformers. |
| Blend Shape (Parts, Rotation Deformer, Glue) | `SDK 5.0 / Cubism 5.0` | Full 6-object Blend Shape support. |
| Motion-sync | `SDK 5.0 / Cubism 5.0` | Viseme-driven audio mouth motion. |
| Parameter Repeat (SDK runtime) | `Cubism 5 SDK R4+` | Earlier SDKs do not support Repeat; video output always supports it. |
| Advanced Blend Mode (`Color blend` / `Alpha blend`) | `SDK 5.3 / Cubism 5.3` | Straight-alpha paint-style compositing; higher GPU load than 5.2 modes. |
| Offscreen Drawing (on Parts) | `SDK 5.3 / Cubism 5.3` | Renders child objects to an offscreen buffer before compositing; higher GPU load. |
| ArtPath | `SDK(N/A) / Latest Cubism` only | Not supported in embedded SDKs (video/media pipelines only). |

---

## 3. PSD Preparation & Material Separation Rules

Maintain two PSD files during production: a **Material Separation PSD** (retains layer masks and unmerged folders for art edits) and an **Import PSD** (one merged layer per movable part).

### Mandatory PSD Import Requirements
- **Format**: `.psd` (PNG files load only as modeling guide images, animation backgrounds, or beta atlas texture replacements).
- **Color Mode**: `RGB` only (`CMYK` and `Grayscale` fail import).
- **Color Depth**: `8bit/channel` only (`16bit` and `32bit` fail import).
- **Color Profile**: Convert (do not merely assign) to `sRGB` to prevent color shifts.
- **Layer Attributes**:
  - Give every layer a unique name to prevent re-import collisions.
  - Flatten line art, fills, filter effects, and layer masks into one layer per part (do not leave unapplied layer masks).
  - Use **Opacity** instead of **Fill** (`Fill` imports as `100%`).
  - Unsupported Photoshop blend modes fall back to `Normal`.
  - Remove vector path information from Photoshop CC2019+ PSDs if import fails.

---

## 4. Parts, Draw Order, ArtMeshes, Masks & Compositing

### Parts & Draw Order
- **Parts**: Hierarchical folders that group ArtMeshes and Deformers for visibility, locking, selection, and SDK part-opacity control. Parts are organizational containers and **cannot** be children of Deformers.
- **Draw Order (`0–1000`)**: Higher values render in front. Equal values resolve by Parts palette top-to-bottom order. Draw Order supports parameter keyforms.
- **Draw Order Groups**: Setting a Part as a Draw Order Group gives the Part itself a single global Draw Order (default `500`) and scopes child ArtMeshes to local Draw Order. Use this to swap entire limbs or characters in front of/behind another object cleanly without mid-interpolation interleaving.

### ArtMeshes & Auto Mesh Generation
- Every imported PSD layer becomes an **ArtMesh** (a polygon mesh mapped to a texture region). Imported layers start with minimal vertices; always subdivide before binding parameters.
- **Important**: Avoid running Automatic Mesh Generation *after* authoring keyforms, because regenerating topology can reset or distort existing deformations.
- **Auto Mesh Controls**:
  - Presets: `Standard`, `Deformation (small)`, `Deformation (large)`.
  - Key settings: `Dot interval (outside/inside)`, `Boundary margin (outside/inside)`, `Minimum margin of boundary`, `Minimum number of points of boundary` (3 or 4), and `Alpha value to be considered transparent` (`0–255`; raise slightly from `0` to exclude stray semi-transparent pixels).
- **Culling**: Default is `Off` (double-sided rendering). Enable `On` (one-sided) when flipped polygons should disappear; keep `Off` when intentionally flipping a part horizontally.

### Clipping Masks & Reversed Masks
- Specify one or more comma-separated ArtMesh IDs in `Clipping ID` (only drawable object IDs are valid, not Part IDs).
- **Reversed Mask** (`SDK 4.0+`): Hides the clipped object where the mask overlaps instead of showing it.
- **SDK Mask Limits**:
  - **Cubism SDK for Native**: `36` unique mask combinations per model (unlimited if `CubismRenderer::_useHighPrecisionMask = true`).
  - **Cubism SDK for Web**: `36` unique mask combinations per model.
  - **Cubism SDK for Unity**: `64` per Scene.
- **Mask Resolution Rule**: Avoid using very large masks that cover a large screen area; mask texture resolution does not scale up with enlarged meshes and causes blurry edges.

### Blend Modes, Multiply/Screen Color & Offscreen Drawing
- **Multiply Color & Screen Color** (`SDK 4.2+`): Keyform-animatable tinting on Drawables and Deformers. Defaults are `#FFFFFF` (Multiply, darkens) and `#000000` (Screen, brightens). Colors set on a parent Deformer propagate to children.
- **Advanced Blend Mode** (`SDK 5.3+`): Separate `Color blend` (Normal, Add, Add (Glow), Darken, Multiply, Color burn, Linear burn, Lighten, Screen, Color dodge, Overlay, Soft light, Hard light, Linear light, etc.) and `Alpha blend` (default `Over`). Non-`Over` Alpha blend targets must sit inside a Part with **Offscreen drawing** enabled and affect all lower-Draw-Order objects in that Part.
- **Offscreen Drawing** (`SDK 5.3+`): Enabled on a Part; automatically enables Draw Order Group. Draws all children into an offscreen buffer, then applies group-wide Opacity, Clipping ID, Reverse Mask, Multiply/Screen Color, and Blend Mode. Supports keyforms on Opacity, Multiply Color, and Screen Color. Use sparingly due to GPU render-target overhead.

### ArtPaths (Video-Only)
- Vector-like line strokes (`LCNS` or `SNS` curve methods; Sprite or Mesh brushes) that preserve line width under deformer scaling.
- Available **only** under Target Version `SDK(N/A)/Latest Cubism`.

---

## 5. Deformers & Parent-Child Hierarchy Rules

Cubism interpolates vertices linearly between keyforms. Rotating an ArtMesh or Warp Deformer directly causes **linear-interpolation shrinkage** at midpoints. Use **Rotation Deformers** for rigid rotations.

### Deformer Types
- **Warp Deformer**: Deforms child vertices smoothly via a Bezier grid.
  - **Conversion divisions** (default `5 × 5`): Internal tessellation resolution; higher values follow curves more closely at higher CPU cost.
  - **Bezier divisions** (common defaults `2 × 2` or `3 × 3`; use `4 × 4` for centered facial meridians): Editable control-point grid.
  - **Level Edit**: Level 1 edits conversion division points only; Level 2 (default) edits all Bezier control points; Level 3 edits a `1 × 1` outer frame.
- **Rotation Deformer**: Rotates and scales children around a pivot without shrinkage. Supports **Standard Angle** (re-zeros the neutral rest angle).
- **Deformer for Positioning**: Temporary wrapper inserted during copy/paste or part import; delete after positioning.

### Official Parent-Child Deformer Combinations

| Parent + Child | Behavior | Typical Use |
| :--- | :--- | :--- |
| **Warp + Warp** | Child deforms locally while parent translates/warps it. | Face/Head XY, eyes, brows, hair layers. |
| **Rotation + Warp** | Child rotates cleanly without shrinkage while warping locally. | Neck/Head Z roll carrying Head XY warp; torso roll. |
| **Rotation + Rotation** | Articulated hierarchical joint chain. | Arms, legs, tails, multi-joint accessories. |
| **Warp + Rotation** | Moving parent Warp control points translates and tilts the child Rotation Deformer **without distorting** its children. | Breathing, shoulder shrugging, rigid badges/buttons on soft cloth. |

### Critical Containment Rule (Child Protrusion)
- Keep every child ArtMesh and child Warp Deformer **strictly inside** its parent Warp Deformer across all keyforms (Rotation Deformer parents have no containment constraint).
- Vertices protruding outside a parent Warp Deformer incur an extra extrapolation cost of **`4 + 2n`** (vs. `1` per in-bounds vertex), slowing runtime conversion.
- Fix protrusions with `Extend warp deformer based on protruding child` (expands conversion divisions outward while preserving existing keyforms).

---

## 6. Parameters, Standard Parameter List & Interpolation

### Parameter Rules
- A **Parameter** maps a numeric range (`Min`, `Default`, `Max`) to interpolated **Keyforms** on bound objects.
- **Parameter Multiplication Limit**: Keep **at most 2–3 ordinary parameters** bound to the same object (official performance guideline: **<= 2** where possible). Binding `k` parameters with `n` keys each multiplies keyform count (`n^k`) and blending cost. Replace extra additive layers with **Blend Shapes**.
- **Standardize Parameter IDs**: Use the official IDs below so animations, templates, and face-tracking tools transfer cleanly across models.

### Official Standard Parameter List

| Category | Standard ID | Range (Default) | Positive (`+`) Direction / Notes |
| :--- | :--- | :--- | :--- |
| **Head** | `ParamAngleX` | `-30` to `30` (`0`) | Face turns to viewer's right (use `±45` for wide turns). |
| **Head** | `ParamAngleY` | `-30` to `30` (`0`) | Face tilts up. |
| **Head** | `ParamAngleZ` | `-30` to `30` (`0`) | Head tilts toward viewer's right. |
| **Eyes** | `ParamEyeLOpen`, `ParamEyeROpen` | `0` to `1` (`1`) | `0` = closed, `1` = open (`1.5–2.0` wide open, `-0.5` tight close). |
| **Eyes** | `ParamEyeLSmile`, `ParamEyeRSmile` | `0` to `1` (`0`) | `1` = smiling eye shape. |
| **Eyes** | `ParamEyeBallX`, `ParamEyeBallY` | `-1` to `1` (`0`) | `+X` looks right, `+Y` looks up. |
| **Eyes** | `ParamEyeBallForm` | `-1` to `1` (`0`) | `-1` smaller, `0` normal, `+1` larger (optional). |
| **Brows** | `ParamBrowLY`, `ParamBrowRY` | `-1` to `1` (`0`) | `+` raises eyebrow. |
| **Brows** | `ParamBrowLX`, `ParamBrowRX` | `-1` to `1` (`0`) | `-` draws eyebrows inward toward center. |
| **Brows** | `ParamBrowLAngle`, `ParamBrowRAngle` | `-1` to `1` (`0`) | `-` angry tilt (left brow declines left, right brow declines right). |
| **Brows** | `ParamBrowLForm`, `ParamBrowRForm` | `-1` to `1` (`0`) | `-` angry deformation. |
| **Mouth** | `ParamMouthForm` | `-1` to `1` (`0`) | `+` smiling mouth, `-` angry/frowning mouth. |
| **Mouth** | `ParamMouthOpenY` | `0` to `1` (`0`) | `0` = closed, `1` = open (`1.5` wide open). |
| **Face** | `ParamCheek` | `0` to `1` (`0` or char default) | `+` increases blush. |
| **Body** | `ParamBodyAngleX` | `-10` to `10` (`0`) | Torso turns toward viewer's right. |
| **Body** | `ParamBodyAngleY` | `-10` to `10` (`0`) | Torso moves upward. |
| **Body** | `ParamBodyAngleZ` | `-10` to `10` (`0`) | Torso tilts toward viewer's right. |
| **Body** | `ParamBreath` | `0` to `1` (`0`) | `+` inhales. |
| **Limbs** | `ParamArmLA/RA`, `ParamArmLB/RB` | `-30` to `30` (`0`) | `+` spreads arm (optional; adjust range to motion amplitude). |
| **Limbs** | `ParamHandL`, `ParamHandR` | `-10` to `10` (`0`) | `+` deforms hand (optional). |
| **Physics** | `ParamHairFront`, `ParamHairSide`, `ParamHairBack` | `-1` to `1` (`0`) | `+` sways right (typically driven by Physics). |
| **Physics** | `ParamHairFluffy` | `-1` to `1` (`0`) | `+` spreads hair outward (optional). |
| **Body** | `ParamShoulderY` | `-10` to `10` (`0`) | `+` shrugs upward (optional). |
| **Physics** | `ParamBustX`, `ParamBustY` | `-1` to `1` (`0`) | `+X` right, `+Y` upward (optional). |
| **Root** | `ParamBaseX`, `ParamBaseY` | `-10` to `10` (`0`) | Overall model X/Y translation (optional). |

Standard Parameter Group IDs: `ParamGroupFace`, `ParamGroupHead`, `ParamGroupEyes`, `ParamGroupBrows`, `ParamGroupMouth`, `ParamGroupBody`, `ParamGroupArms`, `ParamGroupArmL`, `ParamGroupArmR`, `ParamGroupHands`, `ParamGroupHandL`, `ParamGroupHandR`, `ParamGroupLegs`, `ParamGroupLegL`, `ParamGroupLegR`, `ParamGroupSway`, `ParamGroupExpression`, `ParamGroupHair`, `ParamGroupOverall`.

### Extended Interpolation & Repeat
- **Extended Interpolation** (`Ellipse` or `SNS`): Inserts hidden intermediate keys along curved arcs to fix linear-interpolation shrinkage on curved motions.
  - **Limits**: Keep extension points **< 10** on objects with 2+ multiplied parameters. At max `20` points, keep key spacing **>= 0.03**. Multiplied extended interpolation inflates `.moc3` file size and model load time.
- **Repeat**: Loops parameter values seamlessly from max back to min (slider dot turns purple; rightmost key is ignored except for `360°` rotation deformers, where setting `+360°` or `-360°` on the rightmost key prevents reverse spinning). Cannot be enabled on Eye Blinking or Lip-sync parameters.

---

## 7. Keyform Authoring & Advanced Rigging Tools

### XY Keyforms & Automatic Generation of Four Corner Forms
- Standard XY workflow: Author the 4 cardinal extremes (`±X` at `Y=0`, and `±Y` at `X=0`) first, then synthesize the 4 diagonal corners (`±X, ±Y`) using **Automatic Generation of Four Corner Forms** (referencing `Default value` or `Center of Parameters`), and finally sculpt diagonal corrections manually.
- **Caution**: Re-running Four Corner Generation overwrites manual diagonal edits.

### Glue
- Adheres overlapping vertices between two ArtMeshes so seams stay stitched during deformation (e.g., neck-to-torso, shoulder-to-arm).
- **Glue Weight (`0–100%`)**: Configurable **per vertex**, not per keyform.
- **Glue Compatibility**: Configurable **per keyform**, not per vertex (scales glue strength on/off across poses).
- **Caution**: Always unbind Glue before editing ArtMesh topology; otherwise mesh geometry can corrupt.

### Deform Paths
- Spline control points placed along an ArtMesh (or multiple ArtMeshes) for organic bending (hair, cloth, mouths).
- **Width** (red circle) and **Hardness** (`0–100%`, blue circle): Larger values preserve mesh spacing and prevent folding; smaller values permit sharp folds or flips.
- **Level Edit**: Level 1 edits raw ArtMesh vertices; Level 2 and Level 3 maintain **independent** Deform Path sets (e.g., Level 2 separate upper/lower mouth paths for open mouth; Level 3 shared path for closed mouth).
- **Multi-ArtMesh Caution**: Sub-target meshes misalign on keyform changes; use multi-mesh Deform Paths temporarily and delete after sculpting.

### Skinning
- Splits a single long ArtMesh automatically into glued segments driven by a chain of Rotation Deformers (ideal for long hair, ribbons, tails, strings).
- **Mandatory Order**: Establish the target ArtMesh's parent deformer hierarchy **before** applying Skinning. Changing parent deformers afterward can break Animation View path manipulation.
- **Workflow**: Draw a Deform Path from **root to tip**, then run `Use deform paths for Skinning`. Cubism generates the Rotation Deformers, splits and glues the ArtMesh (hiding the original), and auto-generates numbered parameters (`-45` to `45` default). Drive these parameters with Physics for natural multi-segment wave sway.

### Blend Shapes & Weight Limits
- **Purpose**: Adds geometric and property deltas (`Weight × Form Difference`) on top of base keyforms **without** multiplying Cartesian parameter grids.
- **Supported Objects (`SDK 5.0+`)**: ArtMesh, Warp Deformer, Rotation Deformer, Part, ArtPath, Glue.
- **Recommended Range**: `Min = 0`, `Default = 0` (Base key, rectangular border), `Max = 1`.
- **Supported Properties**: Vertex/control geometry plus Draw Order (`0–1000`), Opacity (`0–100%`), Multiply/Screen Color, Rotation Angle/Scale, Glue Compatibility, and ArtPath width/color/opacity.
- **Weight Limit Settings**: Suppress shape breakage when multiple Blend Shapes activate simultaneously (classic example: vowel mouth Blend Shapes `A / I / U / E / O`). The effective weight equals `baseWeight × min(limitGraphs)`. You cannot add or edit keys on a Blend Shape while another parameter reduces its weight limit below `100%`.

### Cubism 5.x Assisted Rigging Features
- **Auto Generation of Facial Motion**: Generates baseline facial keyforms (`Angle XY`, eyes, brows, mouth) on standard parts.
- **Auto Generation of Sway Motion**: Generates 3-key sway deformations on **Warp Deformers** only (not Rotation Deformers) for `Hair sway` or `Drooping by angle Z`, controlled by fulcrum (`Top/Bottom/Left/Right`), horizontal/vertical magnitude, softness, and zoom. Overwrites existing keys if key count is not 3.
- **Application of 3D Rotation Expression**: Projects registered ArtMeshes, ArtPaths, or Deformers in 3D space (using Flattening -> Depth Estimation -> Camera Position / Rotation Center / Z-Offset / Perspective Strength / Angle Range) to generate XY and four-corner keyforms. Register objects before manual keyform edits, as updates overwrite existing keyforms.

---

## 8. Physics Simulation (Pendulum Model)

Configured in `Modeling -> Open Physics Settings` and saved inside `.cmo3` (exported as `.physics3.json`).

1. **Calculate FPS**: Default is **`60 fps`** (Cubism 5.0+; match target runtime FPS).
2. **Physics Groups**: Create one group per independent swaying chain (e.g., front hair, side hair, back hair, skirt, ribbons).
3. **Input Settings**: Map driver parameters (`ParamAngleX/Z`, `ParamBodyAngleX/Y/Z`, arm/eye params) as `Position X` (lateral motion) or `Angle` (Z tilt). Total **Influence (%)** within the same input `Type` cannot exceed `100%`. Normalize Angle input (`-10 / 0 / 10` default) so hair hangs vertically under gravity.
4. **Physical Model Settings (Pendulum Nodes)**:
   - **Duration**: Swing period (smaller = faster swing, larger = slower).
   - **Ease of swinging**: Amplitude sensitivity (official rule of thumb: **`0.7` to `0.99`**).
   - **Reaction time**: Agility to input (`1.0` neutral, `> 1` faster response, `< 1` laggier).
   - **Speed of convergence**: Damping rate (`1.0` neutral, `> 1` settles faster, `< 1` swings longer).
5. **Output Settings**: Bind pendulum angles to pre-authored sway parameters (prefer Blend Shape parameters to avoid grid explosion). Tune `Scale` while checking `Output Maximum (%)` so outputs do not clip prematurely.

---

## 9. Texture Atlas & SDK Performance Guidelines

### Texture Atlas
- Pack all visible/exported ArtMeshes onto power-of-two square textures (e.g., `2048 × 2048` or `4096 × 4096`; non-square sizes are not supported on all SDK platforms).
- Verify placement with **Verify placement** to catch overlapping or out-of-bounds ArtMeshes before `.moc3` export.

### SDK Runtime Performance Rules
- **Minimize Draw-State Switchovers**: Cubism draws ArtMeshes back-to-front. Switching **texture sheet**, **Blend Mode**, or **Clipping state** between consecutive ArtMeshes triggers a GPU state change. Group ArtMeshes with identical texture/blend/clipping settings in adjacent Draw Order slots where visually acceptable.
- **Control Geometry & Parameter Budgets**: Minimize total ArtMeshes, polygons, Deformers, Warp conversion divisions, Deformer hierarchy depth, and parameters per object (keep ordinary parameters **<= 2** per object; offload extras to **Blend Shapes**).
- **Avoid Overhangs & Heavy 5.3 Effects**: Keep children inside parent Warp Deformers, limit Offscreen Drawing and advanced 5.3 Blend Modes to essential layers, and limit Extended Interpolation on multi-parameter objects to keep `.moc3` load times fast.
