# Eye Blink Secondary Motion & Polish Reference

Use this reference after base eyelid open/close rigging (`ParamEyeLOpen`, `ParamEyeROpen`, `ParamEyeLSmile`, `ParamEyeRSmile`) to add organic orbital skin compression, lash arc preservation, lower-lash flutter, and jelly-eye rebound.

---

## 1. Core Architecture: Additive Blend Shape Layering

Author secondary blink micro-motions on **Blend Shape parameters** (`type: "blend_shape"`, Target SDK `5.0+`) rather than binding them onto ordinary multi-axis `ParamAngleX/Y` keyforms:

- **Zero Cartesian Explosion**: Brow dip, cheek/blush lift, orbital skin compression, lash flutter, and highlight squash layer additively over Head XYZ, Gaze XY, and facial expressions without multiplying keyform counts.
- **Clean Separation**: Keep base eyelid opening/closing on ordinary `ParamEyeLOpen` / `ParamEyeROpen` (`0..1`, default `1`) and `ParamEyeLSmile` / `ParamEyeRSmile` (`0..1`, default `0`). Drive secondary skin, lash, and iris rebound through Blend Shape parameters and 120 FPS physics outputs.

---

## 2. Seven-Stage Secondary Blink Polish Workflow

### Stage 1: Orbital Skin & Eyebrow Follow-Through
- **Target**: A `WarpDeformer` enclosing the eyebrow, upper eyelid socket, and under-eye cheek region (on an additive Blend Shape parameter, e.g. `[-1.0, 0.0]`).
- **Motion**:
  - Dip the eyebrow gently downward as the upper lid closes to reflect orbicularis oculi contraction.
  - Lift the under-eye skin subtly upward to meet the descending upper lid.
- **Visual Goal**: The eye socket moves as soft living tissue instead of a rigid eyelid sliding over a static face.

### Stage 2: Cheek Blush & Lower-Lid Flesh Compression
- **Target**: A dedicated `WarpDeformer` covering the cheek blush (`blush`) and lower-lid area on a Blend Shape parameter.
- **Motion**: Compress vertically and lift slightly during blink closure and `ParamEyeLSmile` / `ParamEyeRSmile`.
- **Visual Goal**: Reinforces soft cheek volume rise during both normal blinks and smiling eyes.

### Stage 3: Per-Cluster Lower Eyelash Rotation
- **Target**: Assign an individual `RotationDeformer` to each lower eyelash cluster (typically 3–4 clusters per eye), placing each pivot directly at the lash root along the lower lash line.
- **Motion**: Rotate each lower lash cluster slightly downward and outward on blink closure and spring it back via eye-blink physics rebound.
- **Visual Goal**: Produces subtle, staggered lower-lash flutter instead of a stiff, flat lower lash strip.

### Stage 4: Upper Eyelash Accent & Highlight Tracking
- **Target**: A compact `2×2` `WarpDeformer` on inner lash tufts, upper-lid sparkles, or lash highlights.
- **Motion**: Shift and compress the highlight accent independently along the closing lash line.
- **Visual Goal**: Prevents upper-lid sparkles from detaching, smearing, or floating above the closed lash crescent.

### Stage 5: Upper Eyelash Arc Preservation & Silhouette Curve
- **Wing / Tip Lash Tufts**:
  - Sculpt individual upper lash tip ArtMeshes across open, mid-blink, and closed states.
  - **Cubism Native Curve Control**: Enable **`Extended Interpolation`** with **`Ellipse Interpolation`**, **`Points: 2–3`**, and **`Scale: 1.0`**. Linear interpolation collapses an upward-swept lash straight inward at mid-blink; elliptic interpolation preserves lash length along a curved arc.
  - **Turboism MCP Equivalent**: Because `Extended Interpolation` is not yet an exposed MCP write tool, bind explicit intermediate keyforms (for example `[0.0, 0.35, 0.7, 1.0]` on `ParamEyeLOpen` / `ParamEyeROpen`) and author curved arc positions at `0.35` and `0.7` so the lash tip sweeps outward instead of shrinking linearly.
- **Main Upper Eyelash Line**:
  - **Cubism Native**: Trace a **Deform Path** along the main upper eyelash ArtMesh to bend the open arch into a smooth, kink-free closed crescent.
  - **Turboism MCP Equivalent**: Apply `bend` (`archY`) and `sculpt` brushes on the lash ArtMesh or a high-density local `WarpDeformer` (`8×8`–`12×12`), then verify zero local folds.

### Stage 6: Concentric Iris Mesh & Highlight Jelly Rebound
- **Eye Highlight**: Wrap prominent iris highlights (e.g., star/paw/catchlight layers) in a compact `2×2` Blend Shape `WarpDeformer` for independent vertical drift and squash.
- **Iris & Pupil Radial Topology**:
  - Author the iris ArtMesh with **concentric circular rings** (outer iris rim, mid-iris band, inner pupil ring) via `turboism.authoring.meshes.replace_geometry`.
  - Apply radial expansion/contraction and volume-preserving squash (in Cubism Editor via radial vertex scaling + `Blend Settings` form blending; in Turboism MCP via `turboism.authoring.blend_shapes.apply` with `transform.wave` `axis: "squash", anchor: "center"`).
- **Physics Coupling**: Drive `ParamEyeJellyPhyXL/YL/XR/YR` and highlight rebound channels with a `3-node` 120 FPS pendulum (`mobility: 0.95/0.94`, `delay: 0.80`, `accel: 1.5`) taking `ParamEyeLOpen` / `ParamEyeROpen` (`X`, weight `100`, `reverse: true`).

### Stage 7: Macro Orbital Unification & Bilateral QA
- **Macro Follow-Through**: Add a broad forehead-to-cheek Blend Shape `WarpDeformer` (`8×8` conversion grid) to apply subtle macro squash-and-stretch across the entire eye socket and brow.
- **Bilateral Verification**: Inspect both eyes simultaneously with front hair visible across the full expression sequence:
  1. Neutral Open (`EyeOpen = 1.0, EyeSmile = 0.0`)
  2. Mid-Blink (`EyeOpen = 0.35` and `0.70`) — verify lash arc length and zero linear collapse
  3. Normal Closed (`EyeOpen = 0.0, EyeSmile = 0.0`) — relaxed downward-curving crescent
  4. Smiling Closed (`EyeOpen = 0.0, EyeSmile = 1.0`) — upward-curving `^ ^` crescent with cheek/blush lift
  5. Happy Open + Mouth Open (`EyeOpen = 1.0, EyeSmile = 0.5..1.0, MouthOpenY = 1.0`)

---

## 3. Turboism MCP Tool Mapping

| Stage | Target Elements | Recommended Turboism MCP Operations |
| :--- | :--- | :--- |
| **Blend Shape Parameters** | Orbital follow-through, blush lift, lash rebound, jelly iris/highlights | `turboism.parameters.apply` (`type: "blend_shape"`, `range: [-30, 30]` or `[-1, 1]`) |
| **Lower Lash Pivots** | 3–4 lower eyelash clusters per eye | `turboism.model_objects.apply` (`kind: "rotation_deformer"`, root-anchored pivots) + `turboism.authoring.keyforms.manage` (`adjust_rotation`) or `blend_shapes.apply` |
| **Orbital / Blush / Highlight Warps** | Eye-socket warp, blush warp, `2×2` highlight warps | `turboism.model_objects.apply` (`kind: "warp_deformer"`, `quadTransform: true`) + `turboism.authoring.blend_shapes.apply` (`sculpt`, `translate`, `scale`) |
| **Upper Lash Arcs** | Main upper lash + wing lash tufts | `turboism.authoring.keyforms.manage` (`create_points` with `[0.0, 0.35, 0.7, 1.0]`, `adjust_mesh` / `adjust_warp` with `bend` + `sculpt`) |
| **Concentric Iris Mesh & Squash** | Iris, pupil, catchlights | `turboism.authoring.meshes.replace_geometry` (concentric rings) + `turboism.authoring.blend_shapes.apply` (`transform: { wave: { axis: "squash", anchor: "center" } }`) |
| **Blink Rebound Physics** | Jelly iris, highlights, lower/upper lash flutter | `turboism.physics.presets` -> `turboism.physics.apply` (`3-node`, `settingFps: 120`, `autoBoostOutput: true`, input `ParamEyeLOpen/ROpen` `reverse: true`) -> `turboism.physics.simulate` |
| **Geometry & Visual QA** | All modified eye deformers and ArtMeshes | `turboism.validation.check` (`local_fold == 0`) + `turboism.render.pose_grid` (tight eye crop covering `EyeOpen = 1.0, 0.7, 0.35, 0.0`, `EyeSmile = 1.0`, and `MouthOpenY = 1.0`) |
