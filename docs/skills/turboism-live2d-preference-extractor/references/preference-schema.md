# Live2D Preference Profile Schema & Measurement Guide

Use this schema when writing or updating a user's extracted Live2D rigging preference profile under `.turboism/live2d-preferences/<profile-name>/` (or any user-chosen path).

---

## 1. Profile Directory Layout

```text
.turboism/live2d-preferences/
├── active.json                         # Optional pointer: { "activeProfile": "<profile-name>" }
└── <profile-name>/
    ├── preference.md                   # Human-readable & agent-ready summary (authoritative for prompts)
    ├── preference.json                 # Structured numeric metrics & config for deterministic lookup
    ├── head-xy-9grid.png               # Optional clean 3x3 Head XY reference render ({-30,0,+30}^2)
    ├── head-xy-9grid-overlay.png       # Optional 3x3 Head XY render with 3D headReference overlay
    └── body-expressions-grid.png       # Optional AngleZ, Body XYZ, half-blink, blink, smile & mouth sheet
```

If the host environment cannot save binary PNG files from MCP image responses directly, omit the `.png` files and record the exact `render.pose_grid` crop/parameters plus concise visual observations in `preference.md`.

---

## 2. Quantitative Measurement Formulas

Compute normalized metrics so preferences transfer cleanly across models with different canvas resolutions:

1. **Head Landmarks (from `spatial_summary.read` with `includeArtMeshes: true`)**:
   - `headWidth`: horizontal width of the face-base ArtMesh (`face.maxX - face.minX`).
   - `headHeight`: vertical span from brow/forehead top to chin (`face.maxY - face.minY`).
   - `centerX`, `faceHalfWidth`, `eyeY`, `chinY`, `neckBaseY`: same landmark definitions used by `project_head_3d` and `render.pose_grid`.
2. **Head 9-Axis Parallax Ratios (`ParamAngleX = ±30`)**:
   - For each anatomical layer (`nose`, `hair_front`, `eyes_mouth`, `face`, `ears`, `hair_back`), compute horizontal shift relative to default `(0, 0)` divided by `headWidth`:
     `parallaxPercent = (deltaX_at_plus30 / headWidth) * 100`.
   - Record `farToNearEyeWidthRatio` (`farEyeWidth / nearEyeWidth` at `±30`) and `farToNearHalfRatio` (reported directly by `render.pose_grid` when `headReference` is enabled).
3. **Angular Gains (`RotationDeformer`)**:
   - `degPerUnit = (angle_at_max - angle_at_default) / (paramMax - paramDefault)` for `Head_Rot_Z`, `Neck_Rot_Z`, `Body_Rot_Z`, and diagonal tilt angles on `Head_XY_Rot` at `(±30, ±30)`.
4. **Bezier & Conversion Grid Densities (`WarpDeformer`)**:
   - Record `(bezierRows × bezierCols)`, `(conversionRows × conversionCols)`, `quadTransform`, and `paddingRatio = (warpSpan - childUnionSpan) / (2 * childUnionSpan)` grouped by anatomical role (`macro_head`, `face`, `features`, `nose`, `ears`, `hair_front_side`, `hair_back`, `neck`, `body`, `skirt_cloth`).

---

## 3. `preference.md` Template

Write `preference.md` in the user's preferred technical language (or English with verbatim localized naming examples from the source model):

```markdown
# Live2D Rigging Preference Profile: <profile-name>

- **Source Model(s)**: `<model-name>` (Canvas `<W>x<H>`, Target SDK `<version>`, Extracted `<YYYY-MM-DD>`)
- **UI Locale / Naming Language**: `<en / zh / ja>`
- **Precedence**: Apply these preferences ahead of generic defaults when rigging new models for this user.

## 1. Naming & Color Conventions
- **Delimiter & Case**: `<e.g. hyphen '-', PascalCase / localized Chinese>`
- **Parameter Display Pattern**: `<observed pattern + 3–5 concrete examples from source model>`
- **Parameter Group Pattern**: `<observed folder structure + examples>`
- **Deformer Display Pattern**: `<WarpDeformer & RotationDeformer examples>`
- **Native Label Color Map**:
  - `<group/category>`: `<preset or #RRGGBB>` (optional text color if used)

## 2. Deformer Topology & Grid Sizing
```text
<Extracted canonical parent-child deformer tree using the user's structural roles>
```
- **Bezier & Conversion Grid Table**:

| Role | Bezier Grid (`R×C`) | Conversion Grid | `quadTransform` | Typical Padding |
| :--- | :---: | :---: | :---: | :---: |
| Head Macro (`Head_Warp_XY`) | `4×4` | `20×20` | `true` | `10%` |
| Face (`Face_Warp_XY`) | `4×4` | `20×20` | `true` | `8%` |
| Features / Eyes / Mouth | `...` | `...` | `...` | `...` |
| Hair Front / Side / Back | `...` | `...` | `...` | `...` |
| Body / Upper / Lower | `...` | `...` | `...` | `...` |

- **Rotation Pivots & Gains**:
  - `Head_Rot_Z`: pivot `<anchor>`, `<deg>` at `±30` (`<deg/unit>`)
  - `Neck_Rot_Z`: pivot `<anchor>`, `<deg>` at `±30` (`<follow %>`)
  - `Body_Rot_Z`: pivot `<anchor>`, `<deg>` at `±10` (`<deg/unit>`)
  - `Head_XY_Rot` (if present): up-corner `<deg>`, down-corner `<deg>`

## 3. Parameter Architecture & Facial Habits
- **Eye Blink / Smile**: `<keys e.g. [0, 0.35, 0.7, 1.0], 2x2 coupled, Glue/ReversedMask preference, secondary blink Blend Shapes>`
- **Mouth Architecture**: `<3x3 | 3x4 | BlendShape AIUEO | VBridger (list exact VB IDs observed)>`
- **Blend Shape Usage**: `<list categories using type: "blend_shape" and weightLimits policy>`
- **Repeat Parameters**: `<list any repeat parameters if present>`

## 4. Physics Habits
- **FPS & Environment**: `settingFps: <60|120>`, gravity `(x, y)`
- **Preset Policy**: `<built-in presets vs. custom presets observed>`
- **Category Profiles**:

| Category | Output Type | Nodes / Lengths | Mobility | Delay | Accel | Output Scale / Weight |
| :--- | :--- | :--- | :---: | :---: | :---: | :---: |
| Front Hair | `Blend Shape` (3-stage) | `...` | `...` | `...` | `...` | `...` |
| Side / Back Hair | `...` | `...` | `...` | `...` | `...` | `...` |
| Jelly Eyes | `...` | `...` | `...` | `...` | `...` | `...` |
| Chest / Cloth | `...` | `...` | `...` | `...` | `...` | `...` |

## 5. Head 9-Axis Amplitudes & Visual Reference
- **3D Reference Preset Fit**: `<anime_standard | anime_chibi | anime_sharp | custom>`, `yawDeg`, `pitchDeg`, `rollDeg`
- **Observed Horizontal Parallax (`ParamAngleX = ±30`, `%` of `headWidth`)**:
  - `Nose`: `<+X%>`, `Bangs`: `<+X%>`, `Eyes/Mouth`: `<+X%>`, `Face`: `<+X%>`, `Ears`: `<-X%>`, `BackHair`: `<-X%>`
- **Perspective Ratios & Silhouette Style**:
  - `farToNearEyeWidthRatio`: `<0.xx>`, `farToNearHalfRatio`: `<0.xx>`
  - Cheek S-curve style, chin U/V sharpness, nose-to-eye clearance, profile line-fade notes
- **Visual Reference Sheets**:
  - Head XY 9-Grid: `head-xy-9grid.png` (overlay: `head-xy-9grid-overlay.png`)
  - Body & Expressions: `body-expressions-grid.png`
  - Key visual observations from the rendered 9-grid: `<bullet summary>`
```

---

## 4. `preference.json` Structure

Store machine-readable defaults alongside `preference.md`:

```json
{
  "schemaVersion": 1,
  "profileName": "default",
  "sourceModels": ["<model-name>"],
  "locale": "zh",
  "naming": {
    "delimiter": "-",
    "parameterPattern": "<Object>[-Physics]-<Action>[-<Index>]",
    "groupPattern": "<Object>[-Physics]-<Action>",
    "deformerPattern": "<Object>[-Physics]-<Action>[-<Index>]",
    "labelColors": {}
  },
  "deformers": {
    "gridsByRole": {
      "face": { "bezierRows": 4, "bezierCols": 4, "conversionRows": 20, "conversionCols": 20, "quadTransform": true, "paddingRatio": 0.08 }
    },
    "rotationDegPerUnit": {
      "headZ": -0.5,
      "neckZ": -0.18,
      "bodyZ": -0.95
    }
  },
  "parameters": {
    "eyeOpenKeys": [0.0, 0.35, 0.7, 1.0],
    "mouthArchitecture": "3x3",
    "usesVBridger": false,
    "vbridgerIds": [],
    "blendShapeCategories": ["hair_physics", "jelly_eyes", "cloth_physics", "toggles"]
  },
  "physics": {
    "settingFps": 120,
    "preferPresets": true,
    "targetMaxOutputPercent": [80, 100],
    "categories": {}
  },
  "head9Axis": {
    "referencePreset": "anime_standard",
    "yawDeg": 34,
    "pitchDeg": 26,
    "rollDeg": 14,
    "parallaxPercentOfHeadWidth": {
      "nose": 8.0,
      "bangs": 6.0,
      "features": 5.0,
      "face": 2.5,
      "ears": -4.0,
      "backHair": -8.0
    },
    "farToNearEyeWidthRatio": 0.68,
    "referenceImages": {
      "headXy9Grid": "head-xy-9grid.png",
      "headXy9GridOverlay": "head-xy-9grid-overlay.png",
      "bodyExpressionsGrid": "body-expressions-grid.png"
    }
  }
}
```

---

## 5. Multi-Project Update & Merge Rules

When extracting from a second or newer project into an existing profile:
1. Preserve unchanged sections and append the new model to `sourceModels`.
2. Highlight every meaningful difference (for example, `60 fps` vs. `120 fps`, `3×3` vs. `VBridger` mouth, or tighter Bezier grids) before overwriting numeric targets.
3. Never delete saved 9-grid reference images unless the user asks to replace them; version additional sheets as `head-xy-9grid-<model>.png` when keeping multiple style references.
