# Live2D Cubism Core Concepts Reference (Turboism MCP)

Use this reference to interpret Cubism documents, file formats, object types, parameters, interpolation, physics, animation, and SDK contracts during Turboism MCP work.
Read it before planning edits that depend on version support or runtime export.
The baseline workflow in `turboism://guides/modeling-reference` gives the procedure.
`turboism://guides/advanced-rigging-reference` gives advanced modeling patterns.
Read `turboism://guides/face-head-refinement-reference` for face artwork layers, chin-line masks, pose shadows, nose alignment, corner QA, and eye symmetry.
Read `turboism://guides/cubism5-advanced-features` for Glue, Skinning, 3D Rotation Expression, AI generators, and Cubism 5.2/5.3 tool procedures.
Read `turboism://guides/live2d-animation-reference` for scene setup, keyframing, curves, seamless loops, physics and lip-sync baking, and export.
Use one term for one object throughout a task.

## 1. File Formats and Project Boundaries

Cubism separates project source files from embedded runtime files.
Project files open in Cubism Editor only. Runtime files load through Cubism Core or Cubism SDK.
Project files are backward compatible only. Older project files open in newer Editors. Newer project files can fail or corrupt in older Editors.

| Extension | Stage | Reader or producer | Purpose |
| :--- | :--- | :--- | :--- |
| `.cmo3` | Modeling | Cubism Editor | Model project source. Stores meshes, deformers, parameters, keyforms, and physics settings. |
| `.cmp3` | Modeling | Cubism Editor | Exported part package for reuse in another `.cmo3` file. |
| `.can3` | Animation | Cubism Editor | Animation project source. Stores scenes, tracks, keyframes, and Form Animation data. |
| `.ctmp3` | Animation | Cubism Editor | Animation template for reusing a timeline sequence across models. |
| `.moc3` | Runtime | `CubismMoc` and `CubismModel` | Binary model data. Stores topology, parameters, keyforms, and runtime model state. |
| `.png` | Runtime | `CubismRenderer` | Texture Atlas pages. Use power-of-two dimensions when the target requires them. |
| `.model3.json` | Runtime | `CubismModelSettingJson` | Model manifest. Indexes `.moc3`, textures, physics, Motion-sync, motions, expressions, poses, user data, display info, and blink or lip-sync parameter lists. |
| `.physics3.json` | Runtime | `CubismPhysics` | Physics inputs, pendulum groups, and output mappings. |
| `.motionsync3.json` | Runtime | MotionSync Plugin | Audio analysis mode, viseme mappings, blending weights, and smoothing settings. |
| `.userdata3.json` | Runtime | `CubismModelUserData` | Per-ArtMesh string tags for application logic, events, or collider checks. |
| `.cdi3.json` | Runtime | Display-info parser | Human-readable parameter names, parameter groups, and part names. |
| `.motion3.json` | Animation or runtime | `CubismMotion` | Motion curves, fade times, and timeline events. |
| `.paramctrl3.json` | Animation | Cubism Editor | Parameter Controller configuration. |
| `.pose3.json` | Runtime | `CubismPose` | Exclusive part groups and their opacity switching rules. |
| `.exp3.json` | Runtime | `CubismExpressionMotion` | Expression parameter deltas and per-parameter blending modes. |

- Cubism 5.0 writes `.moc3` version 5. Cubism 5.3 writes `.moc3` version 6.
- Older Cubism Core versions cannot load newer `.moc3` files.
- `.model3.json` no longer embeds motion data bodies since Cubism 3. It indexes separate motion files.
- Treat every runtime file as a compiled output. Regenerate it after model edits.

## 2. Model Objects and Rendering

### 2.1 Parts, Draw Order, and Draw Order Groups

- A Part groups ArtMeshes and Deformers for visibility, locking, selection, and group opacity.
- Keep Parts at the top level of the model tree. A Part cannot become a child of a Deformer.
- Draw Order runs from `0` to `1000`. A larger value renders in front.
- Draw Order supports parameter keyforms. Use it for limbs and props that pass in front of the body.
- Draw Order Groups give a Part one global Draw Order value. Default is `500`.
- Inside a Draw Order Group, child ArtMeshes use local order. Use the group for clean limb swaps and character layering.
- Equal Draw Order values resolve by Parts palette order. Set explicit values when order must be stable.

### 2.2 ArtMeshes, Meshes, and Guides

- A Mesh contains vertices, edges, and triangular polygons.
- An ArtMesh maps one texture region to a Mesh. It is the main deformable render object.
- Use the automatic mesh generator for a quick base. Use manual mesh editing for seams, strokes, and controlled curvature.
- Subdivide ArtMeshes before authoring keyforms. Mesh regeneration after rigging can discard or distort forms.
- An ArtPath draws a vector-like line along control points. It works only with Target SDK `SDK(N/A)/Latest Cubism` and does not export to SDK.
- A guide image sits in the editor as a reference. It does not export to runtime data.
- A hit area is an invisible ArtMesh with `0%` opacity. Use a simple rectangle or polygon with `CubismRaycaster` for click and touch checks.

### 2.3 Clipping Masks and Reversed Masks

- Enter one or more ArtMesh IDs in `Clipping ID`. Separate multiple IDs with commas.
- A Clipping Mask shows the target only inside the mask shape.
- A Reversed Mask hides the target inside the mask shape. It requires Target SDK `SDK 4.0` or later.
- Only drawable object IDs work in `Clipping ID`. Part IDs do not work.
- Avoid very large masks when the target uses fixed-resolution mask textures. Enlarged masks can blur edges.
- Keep the number of unique mask combinations within the target SDK limit. Check `plugins/mcp` compatibility limits and the target runtime settings.
- Layered masks need clear parent order. Verify that clipped targets and masks move in compatible deformer branches.

### 2.4 Multiply Color and Screen Color

- Multiply Color darkens the object with a multiplied color. The default value is `(1.0, 1.0, 1.0)`.
- Screen Color brightens the object with a screen color. The default value is `(0.0, 0.0, 0.0)`.
- Both colors support keyforms and runtime changes from Cubism 4.2.
- A parent Deformer color propagates to its children. Check parent tint before you edit child colors.
- Use Multiply Color for shadows, inner layers, and back linings. Use Screen Color for highlights and light wrap.

### 2.5 Offscreen Drawing

- Enable Offscreen Drawing on a Part from Cubism 5.3.
- The editor draws all children of that Part into an offscreen buffer. It then draws the buffer to the main canvas as one group.
- Enabling Offscreen Drawing also enables Draw Order Group on that Part.
- Offscreen Drawing supports group opacity, group clipping, Reversed Mask, group Multiply and Screen Color, and advanced blend modes.
- Opacity, Multiply Color, and Screen Color support keyforms on the offscreen Part.
- Offscreen buffers add GPU cost. Enable them only for Parts that need group compositing.
- Keep advanced blend layers inside an Offscreen Drawing Part when the runtime requires it.

### 2.6 Blend Modes (Cubism 5.3)

Cubism 5.3 separates Color Blend from Alpha Blend and uses straight alpha for advanced modes.

| Color Blend mode | Typical use |
| :--- | :--- |
| `Normal` | Default opaque or alpha blend. |
| `Add` | Brighten with linear addition. |
| `Add (Glow)` | Brighten with a soft glow response. |
| `Darken` | Select the darker value per channel. |
| `Multiply` | Darken with multiplied color. |
| `Color burn` | Darken with contrast buildup. |
| `Linear burn` | Darken with a linear subtract response. |
| `Lighten` | Select the lighter value per channel. |
| `Screen` | Brighten with a screen response. |
| `Color dodge` | Brighten with contrast lift. |
| `Overlay` | Increase midtone contrast. |
| `Soft light` | Apply a soft light response. |
| `Hard light` | Apply a strong light response. |
| `Linear light` | Apply a linear light response. |
| `Hue` | Apply hue only. |
| `Color` | Apply hue and saturation. |
| `Add (Before 5.3)` | Legacy premultiplied add mode. |
| `Multiply (Before 5.3)` | Legacy premultiplied multiply mode. |

| Alpha Blend mode | Behavior |
| :--- | :--- |
| `Over` | Default composition over lower layers. |
| `Atop` | Apply alpha only where the lower canvas has alpha. Use it for clean mask edges. |
| `Out` | Cut lower layers with inverted source alpha. |
| `Conjoint` | Keep the larger alpha of the two layers. Prevent low-opacity layers from showing through. |
| `Disjoint` | Add alpha values. Use it to close thin white seams between line art and fill layers. |

- Non-`Over` Alpha Blend modes need an Offscreen Drawing parent Part in the runtime.
- Self-overlapping polygons can flicker in advanced modes. Fix topology folds before delivery.
- Keep legacy `Before 5.3` modes when the target runtime does not support Cubism 5.3.

### 2.7 Texture Atlas

- A Texture Atlas packs model images into one or more pages. Pages usually use power-of-two dimensions.
- Each ArtMesh uses one image item and one placement. Do not split one ArtMesh across pages.
- Run texture placement verification before export. Reject overlap, out-of-bounds pixels, and clipped edges.
- Keep transparent padding around items when mipmaps or filtering can bleed colors.
- Invisible masks and helpers should use small atlas areas.

## 3. Deformers and Vertex Binding

### 3.1 Deformer Types

| Deformer | Capability | Use |
| :--- | :--- | :--- |
| Warp Deformer | Deforms children through a Bezier grid. Supports curvature, perspective compression, scaling, and opacity. | Face perspective, breathing, cloth, hair, and soft surfaces. |
| Rotation Deformer | Rotates, scales, and changes opacity around a pivot. It avoids linear interpolation shrinkage. | Neck roll, limb joints, hard props, and pendulum roots. |
| Deformer for positioning | Wraps pasted or imported objects during placement. | Use temporarily. Delete it after placement. |

- Warp conversion divisions set internal tessellation. Bezier divisions set editable control points.
- Set `quadTransform` when a Warp Deformer needs four-corner perspective control.
- Cubism 5.3 provides an auto-expand aid when children exceed a Warp Deformer frame. Verify containment after edits.
- Rotation Deformers support a neutral angle reset and rigid scale. Use them for objects that must keep shape under rotation.
- Delete positioning helpers before delivery. They add cost and clutter without motion value.

### 3.2 Parent-Child Hierarchy

- A child object inherits the transform of its parent Deformer.
- Build the hierarchy from the root body to limbs to facial features.
- Keep motion parents above secondary physics layers.
- Use the editor deformer validation tool to find vertices outside a Warp frame. Fix overflow before keyform work.
- Pad parents beyond child bounds. A tight frame causes clipped vertices and folds.
- Do not put a Part below a Deformer. Reparent the ArtMesh leaves instead.

### 3.3 Deform Paths

- A Deform Path places a chain of control points across one or more ArtMeshes.
- Moving the path bends hair, ribbons, tails, or cloth along a smooth curve.
- Path width and hardness shape the influence falloff.
- Use fixed anchors at roots and knots. Move the free points with delayed motion.
- Keep path points inside the affected surface. Points outside the mesh do nothing.

### 3.4 Glue

- Glue binds overlapping vertices across two ArtMeshes. Bound vertices move together within the weight blend.
- Run `Bind` on selected overlapping vertices. Use one shared grid across the seam for smooth results.
- Glue weight sets the influence split per vertex. It is not keyframeable.
- Glue compatibility runs from `0%` to `100%`. It is keyframeable for dynamic attach and detach.
- Always unbind Glue before adding or deleting vertices. Rebind after mesh changes.
- Glue costs less than an extra nested Warp or Rotation Deformer. Use Glue for seams before adding containers.
- Cost order from high to low is Warp Deformer, Rotation Deformer, Glue.

### 3.5 Skinning

- Skinning splits a long ArtMesh across multiple linked Rotation Deformers.
- It suits hair, tails, ropes, and other long flexible forms.
- Create the chain manually or convert a Deform Path into a rotation chain.
- The editor cuts the mesh between joints and adds Glue automatically.
- Batch-generate rotation parameters for the chain when the target supports them.
- Check every joint for pinching, gaps, and weight discontinuities.

### 3.6 Edit Levels and Authoring Tools

- Edit Level 1 selects individual control points at conversion resolution.
- Edit Level 2 selects all Bezier control points and runs Deform Path drags across linked joints.
- Edit Level 3 selects the outer bounding frame.
- Deform Brushes push, bend, inflate, and smooth vertices inside a radius.
- Temporary Deform Tools apply rotation, perspective, or other transforms without a permanent container.
- Canvas coordinate editing changes vertices in model space without manual conversion.
- `Restore Deformer Shape` resets a deformer shape in Cubism 5.2 and later.
- The 3D Rotation Expression tool in Cubism 5.1 creates a base for head XY turns.
- AI generators create facial deformers, body deformers, or sway motion in Cubism 5.0 and later. Treat generated results as drafts. Validate containment, weight limits, and Undo behavior before adoption.

## 4. Parameters, Keyforms, and Interpolation

### 4.1 Parameter and Keyform Model

- A Parameter is one numeric axis. It stores a display name, ID, minimum value, default value, and maximum value.
- A Key is one value position on a Parameter axis.
- A Keyform is the stored object state at one Key. The runtime interpolates between neighboring Keyforms.
- The runtime evaluates every object that the Parameter drives. Unbound objects do not change.
- Parameter display names are metadata. Runtime logic uses parameter IDs.
- Use standard parameter IDs for common motion. Use clear ASCII IDs for custom parameters.

### 4.2 Parameter Multiplication

- Binding one object to multiple Parameters creates a multi-axis grid of Keyforms.
- Three values on each of `n` axes produce `3^n` Keyforms. The cost grows fast.
- Author the grid through linked axes. Use corner synthesis for diagonals, then correct each corner.
- Avoid multiplying more than three ordinary Parameters on one object. Use Blend Shapes for additive layers instead.
- Keep ordinary grids under the target SDK keyform and model-size limits.

### 4.3 Blend Shapes

- A Blend Shape stores one delta from a Base Key at value `0.0`.
- The runtime adds or scales that delta over the current ordinary keyform pose.
- Blend Shapes do not create a Cartesian grid. This avoids exponential form growth.
- Use `type: "blend_shape"` with range `0..1` and default `0` unless the design needs another scale.
- Blend Shapes support ArtMesh, Warp Deformer, Rotation Deformer, opacity, Draw Order, Multiply Color, Screen Color, Extended Interpolation, and Glue.
- Opacity delta from `0%` to `100%` supports show-hide toggles for garments, accessories, and expressions.
- Set `Lock Default Forms` before authoring. Do not edit default shapes after you create Blend Shapes.
- Use `Limit Blend Shape Weights` to prevent excessive stacking. Check voice and expression combinations.
- Blend Shapes do not support motion mirroring reversal. Author both sides when they differ.

### 4.4 Extended Interpolation and Repeat

- Linear interpolation moves vertices on straight paths between Keyforms. Large arcs can shrink at midpoints.
- Use a Rotation Deformer for rigid rotation. Use Extended Interpolation for soft curved paths.
- Ellipse Interpolation follows an elliptical arc. Set point count and scale.
- SNS Interpolation samples a smooth curve without a fixed arc. Tune sample points.
- On multi-axis objects, keep Ellipse or SNS points below `10` where possible. At up to `20` points, keep key spacing at `0.03` or more.
- Extended Interpolation adds small SDK load cost. Runtime vertex cost stays close to linear interpolation.
- Enable `Repeat` on a Parameter to join its minimum and maximum ends. Use it for continuous loops such as wheels or rotating symbols.
- Confirm that the target runtime supports Repeat. Video output always supports it.
- The target runtime and export format must support every interpolation mode you use.

### 4.5 Standard Parameter List

Use these standard IDs when the model exposes the matching feature. They keep motions, expressions, eye blink, lip-sync, and tracker mappings compatible.

| Area | Parameter | Standard ID | Min / Default / Max | Positive direction |
| :--- | :--- | :--- | :--- | :--- |
| Head rotation | Angle X | `ParamAngleX` | `-30 / 0 / 30` | Turns the face toward screen right. |
| Head rotation | Angle Y | `ParamAngleY` | `-30 / 0 / 30` | Lifts the face upward. |
| Head rotation | Angle Z | `ParamAngleZ` | `-30 / 0 / 30` | Tilts the head toward screen right. |
| Eye open | Left eye open | `ParamEyeLOpen` | `0 / 1 / 1` | Opens the left eye. |
| Eye open | Right eye open | `ParamEyeROpen` | `0 / 1 / 1` | Opens the right eye. |
| Eye smile | Left eye smile | `ParamEyeLSmile` | `0 / 0 / 1` | Raises the lower lid into a smile. |
| Eye smile | Right eye smile | `ParamEyeRSmile` | `0 / 0 / 1` | Raises the lower lid into a smile. |
| Gaze | EyeBall X | `ParamEyeBallX` | `-1 / 0 / 1` | Moves the gaze toward screen right. |
| Gaze | EyeBall Y | `ParamEyeBallY` | `-1 / 0 / 1` | Moves the gaze upward. |
| Gaze | EyeBall Form | `ParamEyeBallForm` | `-1 / 0 / 1` | `-1` shrinks the pupil. `+1` enlarges it. |
| Brow | Brow Y | `ParamBrowLY`, `ParamBrowRY` | `-1 / 0 / 1` | Raises or lowers the brow. |
| Brow | Brow X | `ParamBrowLX`, `ParamBrowRX` | `-1 / 0 / 1` | Negative values pull the inner brow toward the center. |
| Brow | Brow angle | `ParamBrowLAngle`, `ParamBrowRAngle` | `-1 / 0 / 1` | Negative values angle the brow downward. |
| Brow | Brow form | `ParamBrowLForm`, `ParamBrowRForm` | `-1 / 0 / 1` | `-1` lowers or flattens the brow shape. |
| Mouth | Mouth form | `ParamMouthForm` | `-1 / 0 / 1` | `+1` smiles. `-1` frowns. |
| Mouth | Mouth open | `ParamMouthOpenY` | `0 / 0 / 1` | Opens the mouth. |
| Cheek | Cheek blush | `ParamCheek` | `0 / design default / 1` | Adds cheek blush. |
| Body rotation | Body X | `ParamBodyAngleX` | `-10 / 0 / 10` | Turns the torso toward screen right. |
| Body rotation | Body Y | `ParamBodyAngleY` | `-10 / 0 / 10` | Leans the torso up and back. |
| Body rotation | Body Z | `ParamBodyAngleZ` | `-10 / 0 / 10` | Tilts the torso toward screen right. |
| Body | Breath | `ParamBreath` | `0 / 0 / 1` | Expands the chest on inhale. |
| Body | Shoulder | `ParamShoulderY` | `-10 / 0 / 10` | Raises or lowers the shoulders. |
| Arms | Arm A | `ParamArmLA`, `ParamArmRA` | `-30 / 0 / 30` | Moves the upper arm or raises it. |
| Arms | Arm B | `ParamArmLB`, `ParamArmRB` | `-10 / 0 / 10` | Moves the lower arm or hand. |
| Arms | Hand | `ParamHandL`, `ParamHandR` | Design range | Shapes or moves the hand. |
| Hair physics | Hair targets | `ParamHairFront`, `ParamHairSide`, `ParamHairBack`, `ParamHairFluffy` | `-1 / 0 / 1` | Drives hair sway. |
| Chest physics | Bust targets | `ParamBustX`, `ParamBustY` | `-1 / 0 / 1` | Drives chest sway. |
| Global position | Base X / Y | `ParamBaseX`, `ParamBaseY` | Design range | Moves the whole model. |

- Standard parameter groups use IDs such as `ParamGroupFace`, `ParamGroupHead`, `ParamGroupEyes`, `ParamGroupMouth`, `ParamGroupBody`, `ParamGroupSway`, and `ParamGroupHair`.
- Extended designs can widen ranges. Document the range and update every binding that depends on it.
- Use the same standard IDs across models when you plan to share motions, expressions, or tracking data.

### 4.6 Motion-sync

Motion-sync is the viseme-based lip-sync system introduced in Cubism 5.0.
It analyzes audio into a viseme time series instead of using volume alone.
It blends vowel shapes with a configured sample rate, blending ratio, and smoothing value.
You can bake the result to animation keyframes or export `.motionsync3.json` for the MotionSync Plugin.
Keep standard mouth parameters available as a fallback for runtimes without MotionSync.

## 5. Physics Simulation

- Physics runs a chain of pendulum nodes at runtime. Each node delays and scales selected parameter motion.
- Physics settings export to `.physics3.json`.
- Group related objects such as front hair, side hair, skirts, and accessories. Set calculation order between groups when needed.
- `Calculate FPS` sets the physics step rate. Use `15`, `30`, `60`, or `120` FPS. Cubism 5.0 defaults to `60`.
- Match the authoring FPS to the runtime frame rate. Different FPS changes phase and amplitude.
- An input maps a source parameter to either `Position X` or `Angle`.
- Each input has an influence percentage and an optional flip.
- Keep the sum of influences of the same type at or below `100%`.
- Input Normalization maps the input minimum, center, and maximum to a gravity-space tilt. The default spans `-10.0`, `0.0`, and `10.0`.
- Tune pendulum nodes with Duration, Ease of swinging, Reaction time, and Speed of convergence.
- Duration sets cycle length. Smaller values swing faster.
- Ease of swinging runs from `0.7` to `0.99`. Higher values swing longer.
- Reaction time defaults to `1`. Higher values respond faster.
- Convergence defaults to `1`. Higher values settle faster.
- Each output multiplies a pendulum angle by a scale and an influence percentage. It writes to a target parameter.
- Use a Playlist to test combined motions. Check rest, sweep, reversal, and stop.
- Use `Bake Animation from Physics` in the Animation workspace to convert simulation to `.motion3.json` keyframes.
- Keep roots pinned. Physics moves free vertices only.
- Avoid a second breathing cycle through physics when `ParamBreath` already drives the chest.

## 6. Animation and External Integration

### 6.1 Timeline Editing

- A `.can3` project contains one or more scenes. Each scene sets frame rate, resolution, and background audio.
- Tracks include model tracks, audio tracks, image-sequence tracks, and group tracks.
- Dope Sheet supports keyframe placement, selection, and time scaling.
- Graph Editor supports curve shape and easing.
- Onion Skin shows neighboring frames. Track Trajectory shows motion paths.
- Frame Step creates stepped motion. Use it for hand-drawn timing.
- Parameter bookmarks, Shy, and Freeze manage dense timelines.
- Cubism 5.2 adds Loop Editing Support. It mirrors keyframes across scene bounds for seamless loops.
- Motion fades control transition time when an SDK changes motions.
- Set fade-in and fade-out per motion or per parameter.

### 6.2 Parameter Controller

Parameter Controller is available in the Animation workspace from Cubism 5.2.
A Single-point Controller places a handle on one model position.
A Direction Controller places a handle with start and end points.
Dragging a handle solves and keys several related parameters together.
Configure a tracked target with a weight from `0` to `100`.
Use it for linked hands, grounded feet, or simple inverse-kinematics-like motion.
The editor stores the setup in `.paramctrl3.json`. This file supports authoring, not runtime playback.

### 6.3 Form Animation

- Form Animation edits vertices per animation frame without changing the source model.
- It works on ArtMeshes, Deformers, Draw Order Groups, and Offscreen Drawing Parts.
- Use Adjustment Mode 1 or 2 and Time Remapping to control timing.
- Form Animation is video-only. It does not export to Cubism SDK.
- Do not rely on Form Animation for embedded runtime assets. Use model parameters and keyforms instead.

### 6.4 External Application Integration API

- Cubism 5.1 adds a local WebSocket API. Cubism Editor acts as the server and the external application acts as the client.
- Messages use UTF-8 JSON. Message types are Request, Response, Event, and Error.
- A client registers once with `RegisterPlugin` and receives a token. The user approves access in the Editor settings.
- A stored token reconnects without a new approval prompt.
- The API reads and writes model parameters through a temporary Model UID and a parameter ID.
- Use it for live capture preview or external tooling during authoring. Do not depend on it for exported runtime behavior.

## 7. SDK Architecture and Runtime Contracts

### 7.1 SDK Layers

- Cubism Core is a native C library. It loads `.moc3` data and evaluates vertex positions from parameter values.
- Cubism Core targets multiple CPU architectures and supports vector acceleration on some platforms.
- Cubism Framework supplies motion, expression, pose, physics, eye blink, breath, look-at, lip-sync, user data, and raycasting helpers.
- Cubism Framework leaves rendering to the `CubismRenderer` subclass for each platform.
- Sample projects connect Core and Framework to OpenGL, DirectX, Metal, Vulkan, WebGL, Unity, Unreal Engine, and other targets.
- Keep Core, Framework, and sample responsibilities separate when you debug a runtime problem.

### 7.2 MOC3 Integrity Verification

- The SDK exposes a consistency check through `csmHasMocConsistency`.
- Run the check before loading an external or user-supplied `.moc3` file.
- The check helps detect malformed or modified model data. It does not prove visual quality.
- Reject a failed file instead of loading it.

### 7.3 Original Workflow and Engine-Native Workflow

Native, Web, Java, and Unreal Engine SDKs use Original Workflow by default.
Unity projects can choose Original Workflow or the engine-native Animator workflow.

| Topic | Original Workflow | Engine-native workflow |
| :--- | :--- | :--- |
| Motion and state setup | `.model3.json`, `.exp3.json`, and `.pose3.json` through Cubism Viewer for Original Workflow. Code plays motions with `CubismMotionManager`. | The importer converts `.motion3.json` into engine animation clips. Graph state machines and blend trees play them. |
| Parameters after a motion ends | Parameters keep their last frame values. This suits short motions that act as state changes. | Engine defaults can reset unspecified properties. Check `Write Defaults` and state transitions. |
| Expressions | `.exp3.json` through `CubismExpressionMotion`. Each parameter uses Add, Multiply, or Overwrite. | Use multiple animation layers, or attach the Original Workflow expression controller in Unity. |
| Exclusive part poses | `CubismPose` reads `.pose3.json` and manages part visibility and opacity. | Author explicit `0` and `1` keys on all switching parts. Avoid blend-tree mixing for exclusive poses. |
| Update order in Unity Original Workflow | Use `CubismUpdateController` and `CubismParameterStore`. Restore the baseline before animation sampling, then save the result. | Animation runs in the engine update loop. Edit parameters in `LateUpdate` to avoid overwrite by the Animator. |

- Match the workflow to the target team and engine. Do not mix both workflows on one character.
- Check default value resets after a motion ends. Unexpected blends can move facial features or limbs.
- Keep expression blending modes explicit. `Multiply` suits additive-style deltas where the runtime supports it.

### 7.4 VTuber Runtime Baseline

- VTube Studio and other mainstream face-tracking runtimes currently support only Cubism 5.0 SDK.
- For VTuber models, set the Cubism Target SDK to `SDK 5.0` unless the user confirms a runtime with newer SDK support.
- Confirm that every dependency, Blend Shape type, and runtime feature works under `SDK 5.0`. Then test the exported model in VTube Studio.
- Use Cubism 5.2 and 5.3 render features only for video output or for a runtime that explicitly supports them.

### 7.5 Mask Preprocessing Across SDKs

Clipping Masks affect draw calls, mask texture memory, and frame time.
Pre-processing technologies share mask render textures. High-definition mask modes create separate masks per draw and remove fixed count limits.

| Target | Default mask handling | Mask texture sharing | Draw ordering | Platform notes |
| :--- | :--- | :--- | :--- | :--- |
| Unity R5+ (URP) | High-definition masks in R5. Default `36` masks in R6 and later. High-definition mode removes the limit. | Shared inside a model, or shared through a high-definition single mask texture. | Draw Order or Z value, ascending or descending. Dynamic batching, with external sprite interleaving. | Windows, macOS, Linux, iOS, Android, WebGL, HarmonyOS, and consoles. |
| Unity R4 (BiRP) | `64` masks with the Subdivisions method. Adjustable from `4` to `1024`. The multi-mask method uses `36`. | Shared through a `GlobalMaskTexture` or `CubismMaskController` mask texture across models. Release AssetBundle textures to prevent leaks. | Draw Order or Z value, ascending or descending. | Same as Unity R5. |
| Native C++ | Default `36` masks. `_useHighPrecisionMask` removes the limit. | Per model. | Model Draw Order, ascending. | Windows, macOS, Linux, iOS, Android, WebGL, HarmonyOS, and consoles. |
| Web TypeScript | Default `36` masks. High-definition mask mode removes the limit. | Per model. | Model Draw Order, ascending. | Web browsers. Supports multiple canvases on one page. |
| Java | Default `36` masks. High-definition mask mode removes the limit. | Per model. | Model Draw Order, ascending. | Android. |

- Pre-processing suits models with many small masks and a stable limit.
- High-definition masks reduce limit pressure and add draw calls. Test on the final target device.
- Omit raster ordering complexity when the target renders only by model Draw Order.
- Verify mask edges, translucent overlaps, and frame time on the target device.

## 8. Glossary

| Term | Meaning in this documentation |
| :--- | :--- |
| ArtMesh | Textured mesh object. The main deformable render unit. |
| Warp Deformer | Bezier-grid container that deforms child objects. |
| Rotation Deformer | Pivot container that rotates, scales, and fades child objects. |
| Parameter | Numeric control axis with an ID and range. |
| Keyform | Stored object state at one Parameter key. |
| Parameter Group | Folder that organizes related Parameters. |
| Blend Shape | Additive delta Parameter stored against a locked Base Key. |
| Deform Path | Control-point path that bends a mesh along a curve. |
| Glue | Weighted binding between overlapping vertices of two ArtMeshes. |
| Skinning | Rotation chain and Glue setup for long flexible ArtMeshes. |
| Clipping Mask | Surface that limits drawing to its interior. |
| Reversed Mask | Surface that hides drawing inside its shape. |
| Draw Order | Depth sort value from `0` to `1000`. Larger values render in front. |
| Offscreen Drawing | Part-level buffer that composites children as one group. |
| Texture Atlas | Packed image page used by ArtMeshes. |
| Extended Interpolation | Curved interpolation mode for Keyform transitions. |
| Motion-sync | Viseme-based audio lip-sync system. |
| Original Workflow | Cubism runtime-driven workflow for motions, poses, and expressions. |
| Target SDK | Editor setting that limits features to a selected SDK version. |
