# Live2D Cubism Official Animation & Export Reference

Source: [Live2D Cubism Editor Manual (Cubism 5)](https://docs.live2d.com/en/cubism-editor-manual/top/)

Use this reference when preparing rigged models (`.cmo3`) for animation, authoring timelines (`.can3`), baking physics or lip-sync, creating facial expressions (`.exp3.json`), or exporting embedded SDK assets.

---

## 1. Pre-Animation Preparation (Model-to-Animation Contract)

Verify these modeling invariants **before** creating `.can3` scenes:

1. **Freeze All Model & Parameter IDs**: Changing parameter IDs after creating animations breaks timeline links and can silently drop keyframes. If renaming is unavoidable, use a two-step temporary ID swap (rename to unused temp ID -> open & save `.can3` -> rename to final ID -> open & save `.can3`).
2. **Confirm Runtime-Driven Parameters**: In game/app pipelines, breathing (`ParamBreath`), eye blinking, lip-sync, and physics sway are often driven at runtime. Do not keyframe parameters that the host application overwrites unless explicitly requested.
3. **Expose Switchable Parts**: Objects that toggle visibility in the Animation Workspace (such as alternate arm poses or props) MUST either belong to dedicated **Parts** (controlled via `Live2D Parts Visibility`) or be bound to a **Parameter**. Unparted, unbound ArtMeshes cannot be toggled in Animation View.
4. **Select Animation Target Version First**:
   - `SDK (Unity)`: Restricts Graph Editor Bezier handles to **vertical editing only** (angle-only tangents). Disables ArtPath and Form Animation. Switching to `SDK (Unity)` *after* animating alters existing Bezier curves.
   - `SDK (Other)` / `AE plug-in`: Disables ArtPath and Form Animation.
   - `Video`: Enables all features including ArtPath and Form Animation (not exportable to SDKs).
5. **Maintain Relative Material Links**: Keep `.cmo3`, `.wav`, and background images in stable relative paths from `.can3`. After editing a `.cmo3` model, right-click the model in the Animation Workspace **Project** palette and run **Reload material** (or **Replace material** to swap models with matching parameter IDs).

---

## 2. Animation Files, Scenes & Tracks

### Animation File Types

| Extension | Role |
| :--- | :--- |
| `.can3` | Animation Workspace project containing one or more Scenes, tracks, keyframes, and Form Animations. |
| `.ctmp3` | Reusable Animation Template data. |
| `.motion3.json` | Exported runtime motion curve data (one file per Scene). |
| `.exp3.json` | Facial expression delta data converted from `.motion3.json` in Cubism Viewer (for OW). |
| `.pose3.json` | Mutually exclusive Part switching and crossfade rules configured in Cubism Viewer (for OW). |
| `.paramctrl3.json` | Parameter Controller configuration data. |

### Scene Management & Track Composition
- **Scenes**: Managed in the Scene palette. Each Scene defines `Scene Name`, `Tag`, `Size`, `Start Frame` (`0` or `1`), `Duration`, `Frame rate`, `Loop editing support`, `Default Interpolation` (Parameters / Parts), `Target Settings`, and `Motion export`.
- **Scene Tracks**: Insert any Scene as a nested track inside another Scene. Supports **Time Remapping** (speed up, slow down, reverse, ease) and **Repeat** playback.
- **Group Tracks**: Group models, backgrounds, and audio tracks to animate shared `Placement & Opacity`. Hidden Group Tracks are **excluded** from export.
- **Embedded SDK Frame-0 Rule**: For game/app embedding, insert a baseline keyframe at **frame 0** across all active `Live2D Parameters` so playback starts from a deterministic state.

---

## 3. Timeline Editing: Dope Sheet, Graph Editor, Looping & Fading

### Dope Sheet vs. Graph Editor
- **Dope Sheet**: Displays keyframes as dots for rapid timing, shifting, batch insertion (`Ctrl+Click` on track or property group), and cross-parameter copy/paste (`Paste Keyframes to Selected Rows` with ratio scaling when ranges differ).
- **Direct View Keyframing**:
  - `Level edit 1`: Drag Rotation Deformers directly in Animation View to insert parameter keyframes (Part must be unlocked).
  - `Level edit 2`: Drag Deform Paths directly in Animation View (especially for skinned hair/cloth).
- **Graph Editor**: Edits parameter interpolation curves (`Smooth`, `Linear`, Bezier, Step, Inverse Step). Supports continuous Bezier alignment (`Ctrl+Drag` handle), bounding-box multi-key scaling, and curve dragging.
- **Loop Editing Support** (per Scene): Automatically mirrors keyframes before frame 0 and after scene end so idle/loop motions connect seamlessly. **Not supported** on Form Animation, Time Remapping, Lip-sync `Scale`/`Default Value`, or Audio tracks.

### Motion Fading (Original Workflow SDK)
- **Purpose**: Smoothly blends parameter values between consecutive motions at runtime (not a video opacity fade). Default fade time is **`1.0 sec`**.
- **Precedence**: Per-parameter fade settings override scene-wide fade settings.
- **Overlap Pitfall**: During fade-in, Cubism blends the outgoing motion and incoming motion linearly (`A × (1 - t) + B × t`). A fast action (such as an eye blink) placed inside a `1.0 sec` fade-in will only half-close. Keep major motions outside the fade-in window or shorten the fade time (e.g., `0.3 sec` or per-parameter override).

---

## 4. Automated & Procedural Animation Workflows

### Eye Blinking & Audio Lip-Sync (Volume-Based)
1. **Model Prerequisite**: In Modeling Workspace, open `Parameter palette menu -> Settings for Eye Blinking and Lip-sync` and check the Eye Blinking (`ParamEyeLOpen`, `ParamEyeROpen`) and Lip-sync (`ParamMouthOpenY`) parameters. Save `.cmo3` and **Reload material** in `.can3`.
2. **Apply Lip-Sync**: Place a `.wav` audio track on the timeline and run `Apply Lip-sync from the Audio File` (or batch-create scenes with `Generating scenes automatically from the audio files`, where each audio filename becomes the scene and exported `.motion3.json` name).
3. **Tune Lip-Sync Properties**:
   - `Volume`: Keyframed waveform amplitude.
   - `Scale` (constant): Multiplier for quiet audio (e.g., peak `0.4` -> set `Scale = 2.5`).
   - `Default Value` (constant): Noise floor threshold below which the mouth stays closed.
   - `Effect` (`0–100%`): Keyframable master enable/disable toggle.

### Motion-sync & Motion-sync Animation Bake (Viseme-Based, `SDK 5.0+`)
- Converts `.wav` speech (`16-bit, 44100 Hz`, mono preferred for accuracy) into time-series **visemes** (`Silence`, `A`, `I`, `U`, `E`, `O`) via CRI LipSync and blends user-mapped mouth shapes.
- Configure mapping in Modeling Workspace (`Parameter -> Motion-sync Settings`), tuning:
  - **Sample rate**: Samples/sec (raise to `~60` for fast speech; keep `>=` scene FPS when baking to avoid thinning).
  - **Blending ratio (`0.0–1.0`)**: Lower = dominant viseme crispness; higher = smoother multi-viseme blending.
  - **Smoothing (`1–100`)**: Higher values damp micro-jitter.
- **Bake to Timeline**: Run `Animation -> Track -> Motion-sync Animation Bake`. Choose `Automatically create optimal curves` (easier to edit) or `Key in every frame` (exact fidelity).

### Bake Animation from Physics
- Bakes `.cmo3` pendulum physics onto timeline keyframes (`Animation -> Track -> Bake Animation from Physics`).
- **Two-Round Simulation Rule**: Cubism simulates the track for **two full loops** before baking so seamless loops inherit tail sway. To prevent tail sway from bleeding into frame 0 on non-looping clips, leave a blank stillness buffer at the end of the track and trim it after baking.
- **Order with Parameter Controllers**: If Parameter Controller target tracking drives physics input parameters, bake the Parameter Controller **before** baking Physics.
- **Frame Rate Option**: Prefer `Calculate FPS of Physics` (stored in `.cmo3` since Cubism 4.1.02) for exact match with Physics Settings, or `Frame rate of the scene`. Enable `Duplicate and save the scene before applying` to preserve a `_COPY` backup.

---

## 5. Pose Switching & Facial Expressions (SDK Workflows)

### Pose Switching (`.pose3.json`)
- Place mutually exclusive variants (e.g., Arm Pose A, Arm Pose B) in separate Parts in `.cmo3`.
- **Export Requirement**: Export `.moc3` with all switchable Parts visible or with **`Export Hidden Parts`** checked; omitted Parts cannot be switched at runtime.
- In Animation View, keyframe `Live2D Parts Visibility` at frame 0 (`100` for active Part, `0` for inactive Parts).
- For Original Workflow SDKs, author `.pose3.json` in Cubism Viewer (for OW) to enforce mutual exclusion and clean crossfading. To minimize double-alpha overlap artifacts during crossfades, keep overlapping seam areas small and feather seam edges in the PSD.

### Facial Expressions (`.exp3.json`)
- Create a dedicated expression project (e.g., `<character>_exp.can3`) with **Scene Duration >= 2 frames** (1-frame scenes fail `.motion3.json` export).
- Keyframe **only** expression-related parameters (brows, mouth form, cheek blush, eye smile). Do not keyframe head angles or hair sway.
- Convert exported `.motion3.json` files into `.exp3.json` in Cubism Viewer (for OW).
- **Delta Blend Math (`Add` vs. `Multiply`)**:
  - By default, expressions apply `ExpressionValue - DefaultValue` **additively** on top of playing motions.
  - **Eye Open/Close (`ParamEyeLOpen` / `ParamEyeROpen`)**: Additive `+0.2` (wide-open surprise) prevents blinks from reaching `0` (eyes stay partially open). Use **`Multiply`** blend mode for eye-open expression modifiers.
  - **Eyeball X/Y (`ParamEyeBallX` / `ParamEyeBallY`)**: Leave at default (`0`) in expressions so gaze tracking or motion curves are not offset unintentionally.
  - **Mouth Open/Close (`ParamMouthOpenY`)**: Keep at `0` (or exclude) so lip-sync closes the mouth completely during silence.

---

## 6. Form Animation (FA) — Video-Only Direct Sculpting

- **Purpose**: Deforms ArtMeshes, Deformers, Draw Order Groups, and Offscreen Drawing Parts directly on the `.can3` timeline without binding parameters, without mutating `.cmo3`.
- **Hard Restriction**: Form Animation is **`Video` target only** and **cannot be exported to any SDK** (nor reflected in Physics Settings preview).
- **Adjustment Modes**:
  - **Adjustment Mode 1 (Red label, default)**: Applied **before Glue** (`Form Transform -> Apply Glue`); follows parent deformer rotation normally; supports Draw Order, Opacity, and Multiply/Screen Color edits.
  - **Adjustment Mode 2 (Blue label)**: Applied **after Glue** (`Apply Glue -> Form Transform`); ignores parent rotation for offset direction and overrides Glue constraints (movement/shape only). Recommended workflow on glued meshes: rough edit in Mode 1, fine-tune glued seam vertices in Mode 2.
- **Hierarchy Warning**: Replacing an object's **direct parent deformer** in `.cmo3` discards its Mode 1 Form Animation edits. Never use `Ctrl+Drag` on deformers inside Form Animation View, as that mutates the underlying `.cmo3` structure.

---

## 7. User Data, Events & Embedded Export Checklist

### User Data & Timeline Events
- **ArtMesh User Data**: Arbitrary string tags attached to ArtMeshes in Modeling Inspector; exported via `Export user data file (userdata3.json)` during `.moc3` export.
- **Timeline Events**: Frame-pinned event markers added on the Animation timeline; exported via `Export Events` inside `.motion3.json`. (Event keyframes cannot be moved or copy/pasted independently of moving the entire track.)

### Final Embedded SDK Export Checklist
1. **Model Export (`File -> Export Embedded File -> Export as MOC3 file`)**:
   - Confirm Target Version matches destination SDK (`SDK 4.0`, `4.2`, `5.0`, or `5.3`).
   - Verify Texture Atlas layout (no overlaps or out-of-bounds meshes; square textures if required by platform).
   - Ensure required Parts are visible (or enable `Export Hidden Parts` for pose-switching Parts).
   - Enable export flags as needed: `.model3.json`, `.physics3.json`, `.motionsync3.json`, `.userdata3.json`, `.cdi3.json`.
2. **Motion Export (`File -> Export Embedded File -> Export motion file`)**:
   - Verify Animation Target Version (`SDK (Unity)` vs. `SDK (Other)`).
   - Confirm frame-0 baseline keys, fade-in/fade-out values, and `Export Events` if timeline events exist.
   - Verify hidden Group Tracks do not accidentally exclude required elements.
3. **Viewer Verification**:
   - Validate `.model3.json`, `.physics3.json`, `.pose3.json`, `.exp3.json`, fade transitions, and ArtMesh draw-state switchovers in **Cubism Viewer (for OW)** or **Cubism Viewer for Unity** before shipping.
