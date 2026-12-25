# Live2D Animation Reference (Turboism MCP)

Use this reference for animation work in Cubism Editor.
Read `turboism://guides/live2d-concepts` for file formats, parameter definitions, and interpolation rules.
Read `turboism://guides/modeling-reference` for rigging prerequisites.
Choose the output route before you create a `.can3` scene. Each route has different tracks, tools, and limits.

## 1. Choose the Output Route

| Topic | Embedded runtime route | Video or image route |
| :--- | :--- | :--- |
| Export command and format | `File -> Export Embedded File -> Export motion file` writes `.motion3.json` for the model. | `File -> Export Image/Video` writes MP4, WebM with alpha, PNG sequences, or GIF. |
| Timeline attribute groups | Use `Live2D Parameters` and Part visibility or opacity tracks. Do not use `Placement & Opacity` to move the model canvas. Motion export ignores canvas placement. | All timeline groups work. Move or scale the model, and add backgrounds, audio, and image-sequence effect tracks. |
| Form Animation | Unavailable for runtime export. Vertex edits do not export to any SDK. | Fully available. Edit vertices for shapes and perspective beyond parameter limits. |
| Frame-0 keys | Insert baseline keys at frame 0 for all active parameter groups. Right-click the group and select `Insert Keyframe`. This step prevents residual values after motion changes. | Optional. Start and end keys at shot boundaries. |
| Physics and lip-sync | Runtime or SDK can drive idle breath and sway. Bake action-specific hair, sleeve, and cloth motion to keys. | Bake or blend physics before video export. Key all hair and cloth motion. |

- Do not mix both routes in one scene. Video-only tracks and Form Animation do not export.
- Confirm the route before you key a scene. A route change can invalidate keys and interpolation settings.

## 2. Set Up the Scene and Timeline

1. Drag a `.cmo3` model from the Project palette into the Timeline. This action creates a Scene.
2. Check the Scene settings in the Inspector. Set the size, frame rate, and duration.
3. Use `1920×1080` for a standard full-HD canvas. Use `30` or `60` FPS for embedded runtime motion. Use `24` FPS for hand-drawn video timing.
4. Align the total length bar with both ends of the Work Area bar. Key only inside the intended export range.

### 2.1 Hide Unrelated Parameters with Shy

- Use `Shy` to hide parameters that you do not edit in the current pass. For example, hide `ParamBreath` and physics output parameters while you key body motion.
- Click the `Shy` icon beside a parameter or folder. Drag across rows to mark many items.
- Click the main `Shy` toggle above the timeline. The timeline then shows only the remaining parameters.
- Use the Shy menu option that masks properties without keyframes. This filters the list to parameters with current motion.
- Verify the hidden list before playback. Shy changes visibility only. It does not remove exported keys.

### 2.2 Use Parameter Bookmarks

- Right-click a body area on the Animation view canvas. Select `Show object at cursor`.
- The editor opens a slider popup for the parameters that drive that area. Examples include the right hand and the eyebrows.
- Click the tag button in the popup to pin a common parameter group to the top-right corner.
- Use bookmarks to avoid scrolling through hundreds of timeline rows.

### 2.3 Freeze Tracks and Use Lightweight Playback

- Freeze model tracks that you do not edit. Use this step for multi-character scenes or heavy textures.
- Enable Lightweight Playback during timing review. Check the motion at full playback rate before you refine curves.

### 2.4 Record Parameter Operations

- Click the record button in the Modeling view or the preview. The status shows `Recording...`.
- Move parameter sliders or Parameter Controllers in time with the audio.
- Release the control to stop recording. The editor writes the captured motion to `.can3` timeline keys as a draft.
- Use this method for quick motion ideas. Refine timing and curves after the recording.

### 2.5 Key Deform Paths with Level Edit 2

- Set the view edit level to `2` when the model uses skinning or Deform Paths.
- Drag a path control point on the canvas at the target frame. The editor inserts a key for the linked path or rotation parameter.
- Verify that the edit stays inside the intended parameter and track.

## 3. Inspect Motion with Onion Skin

Onion Skin shows past and future poses around the current frame. Use it to inspect spacing and motion arcs.
Spacing controls acceleration and deceleration. Arcs show whether a motion bends along a natural path.
Click the `Onion Skin` button in the viewer to toggle it. The Modeling, Animation, and Form Animation views store separate states.
Open `Display -> Onion Skin -> Onion Skin Settings`, or use the `∨` menu, to change the options.

### 3.1 Modeling View

- Enable track display for selected vertices or images when available.
- Drag a parameter slider. The canvas shows semi-transparent past and future poses.
- Colored lines show the motion paths of selected vertices or path control points.
- Check hair and cloth arcs. Use Ellipse Interpolation to remove sharp bends at intermediate values.

### 3.2 Animation and Form Animation Views

- The editor shows past poses with one color and future poses with another color. Cubism uses red and green as the default colors.
- Dense ghosts show slow motion or an ease-in and ease-out segment.
- Wide ghost spacing shows fast motion in the middle of a swing.
- Abrupt jumps between adjacent ghosts show broken curve handles or a missing related key.

### 3.3 Choose a Display Target

| Display target | Behavior and use |
| :--- | :--- |
| All Frames + Frame Interval | Shows sampled ghosts across the selected range. At 60 FPS, every-frame ghosts can cover the pose. Use a range of 10 frames before and after, with a frame interval of 5. This shows about two sample ghosts per side. Drag the red range handles to resize the range. |
| Keyframes Only | Shows ghosts only at keyed poses on the selected track. Use it to compare extreme poses and ranges. |
| Onion Skin Markers | Shows fixed ghost frames from dedicated markers, independent of the playhead. |

For Onion Skin Markers, select the marker mode at the top-left of the timeline. It replaces normal timeline markers.
Right-click the ruler to add markers. Lock the markers that you need.
Use `Ctrl+Shift+J` and `Ctrl+Shift+K` to jump between markers.
Use this mode to align a return to the frame-0 pose or to match distant action segments.

### 3.4 Adjust Visibility and Offset

- **Opacity Drop-off (`0–10`)**: Use about `5` to fade distant ghosts. This step separates each sample when many ghosts overlap.
- **XY Offset**: Use this setting for in-place motion such as breathing, blinks, or small nods.
  - Set `X = 150 px`, or set a Y offset.
  - The editor moves past and future ghosts to opposite sides. The overlap no longer hides the amplitude difference.
- **Front display**: Enable `Display Onion Skin in Front` to prevent foreground layers from hiding the ghosts.
- **Show while playing**: Clear `Show while playing` to hide ghosts during playback. Keep ghosts visible while you pause and adjust keys.

### 3.5 Track Trajectory for Moving Model Tracks

- In the video route, move the whole model track to create screen motion.
- Enable `Track Trajectory` in the timeline. The canvas then shows the spatial Bezier path of the model center.

## 4. Create and Shape Keyframes

### 4.1 Keying Shortcuts

- Move the blue time indicator to the target frame. Drag a parameter slider to insert a key automatically.
- Hold `Ctrl` and left-click an empty grid cell to insert a key.
- Hold `Ctrl` and left-click an existing key to delete it.
- In the Graph Editor, hold `Ctrl+Shift` and left-click a curve to insert a key. This action keeps the current curve shape.
- Hold `Shift` while you drag a slider for fine value control.
- Select keys, right-click, and choose `Reverse Keyframes` to mirror them around the parameter default value. Use it to reverse a head tilt or wave direction.

### 4.2 Use Parameter Controllers

Parameter Controllers are available in the Animation view from Cubism 5.2.

- Enable the Parameter Controller tool.
- Place a `Single-point Controller` at the nose tip, palm, or another translation target. Drag it on the canvas to move the model area.
- Place a `Direction Controller` on an arm, torso, or other rotating form. Drag it on the canvas to set the angle.
- Drag a controller handle. The editor solves the linked parameters and inserts keys for them together.
- For smoother solves, set arm rotation parameters to one tenth of the actual angle. Map a range of `-30°..60°` to parameter values of `-3..6`.
- Enable `Target Tracking` to attach one controller to another controller or to a prop. Use it for tasks such as clasped hands or feet pinned to the ground.
- If a straight-leg pose cannot solve a knee bend, disable tracking. Bend the knee slightly by hand. Enable tracking again.

### 4.3 Choose an Interpolation Type

Click the top-left edit-mode switch to change from the Dope Sheet to the Graph Editor.
Hold `Ctrl` to select several parameters and compare their curves.

| Type | Behavior | Use and caution |
| :--- | :--- | :--- |
| Linear | Moves at constant speed with straight segments and sharp corners. | Do not use it for body or head swings. Use it for constant-speed loops such as wheels or fans. It also suits a very short two-frame impact. |
| Auto Smooth | Generates automatic ease-in and ease-out S curves. Motion accelerates at the start and slows near the target. | Use it as the default base for turns, breathing, and nods. |
| Bezier with curve presets | Gives free handle angles and slopes. Enable continuous Bezier editing to keep both handles collinear. Use the curve preset list for common shapes. | Refine fast head turns, suspended holds, elastic overshoot, and loop-boundary slopes. |
| Step or Inverse Step | Holds the previous or next value, then jumps at the key. It has no intermediate transition. | Use it for costume or gesture Part toggles, highlight swaps, and expression texture swaps. It avoids visible halfway blends. |

- Hold `Ctrl` while you drag a Bezier handle to adjust its slope.
- Use curved handles for accelerating motion and overshoot returns.
- Use horizontal handles for a suspended hold.
- Match the incoming and outgoing handle slopes at a loop boundary.

### 4.4 Scale Key Ranges with the Bounding Box

- Box-select a run of keys in the Graph Editor. A red bounding box appears around the selection.
- Drag the horizontal edge to stretch or compress the timing of the whole range.
- Drag the vertical edge to increase or reduce the motion amplitude. Hold `Alt` to scale around the center.
- The editor keeps the original curve detail until you deselect the range.

## 5. Add Weight and Follow-Through

### 5.1 Add Anticipation, Overshoot, and Settle

- Add anticipation before a large move. Move the part in the opposite direction for a few frames before the main action.
- Example: move from `0` to `+20`. Insert a `-3` key 4–6 frames before the main move. Then swing to `+20`.
- Add overshoot near arrival. Let the part reach `+22.5` briefly, then settle back to `+20` over 6–10 frames.
- Use smaller values for subtle actions. Preserve the artwork range limits.

### 5.2 Offset Keys Along a Motion Chain

Do not place all keys on one vertical timeline line. A shared timing line makes the motion look rigid.

- **Gaze response order**: Move the gaze first. Turn the head next. Move the body and shoulders later. Let hair and arms settle last.
- Use offsets of `2–5` frames between these groups. Gaze can lead the head by `2–3` frames. Body motion can follow the head by `3–5` frames.
- For a large body turn, let the hips or body lead. Move the head `2–4` frames later. Move the head tilt and wrist follow-through `3–6` frames after the head.
- Add a fast blink during a large gaze shift or head turn where it fits the performance.
- In the Dope Sheet, select the rows for a secondary part. Drag the key range right by `3–4` frames.

### 5.3 Combine Axes and Use Arc Motion

- Do not key only `ParamAngleX` and `ParamAngleY` on a nod or turn.
- Add `ParamBodyAngleX`, `ParamBodyAngleY`, or `ParamBodyAngleZ` at `20%–35%` of the head motion.
- Add a small breath or weight shift. Add subtle brow motion with `ParamBrowLY/RY`, angle, or form during speech or a head tilt.
- For a wave, move the upper arm with a slight lag. Let the forearm swing. Make the wrist and hand follow with a half-beat delay at each reversal.
- A forearm-only rotation looks like a rigid pointer. Add the upper arm float and wrist follow-through to create an arc.

### 5.4 Timing Recipes at 30 FPS

Use these values as starting points. Adjust them to the character and artwork limits.

**Double nod**

| Frame | `ParamAngleY` | `ParamBodyAngleY` | Action |
| :--- | ---: | ---: | :--- |
| `0` | `0` | `0` | Neutral start. |
| `8` | `-15` | `0` | First nod down. |
| `10` | `-15` | `-3` | Body follows two frames later. |
| `16` | `+1` | `-1` | Small lift and recover. |
| `24` | `-8` | `-2` | Second nod, smaller than the first. |
| `34` | `0` | `0` | Slow return to rest. |

Pair the nod with a blink. Close the eye to `0` over 3 frames. Hold for 1–2 frames. Open to `1` over 5–6 frames. Fast closure and slower opening read as natural.

**Lively arm wave**

| Parameter | Key values |
| :--- | :--- |
| `ParamArmRA` | `0f: 0`, `12f: +20` raise, `24f: +22` optional float, `38f: +20` hold, `52f: 0` lower |
| `ParamHandR` or custom hand angle | `0f–10f: 0`, `18f: +8`, `24f: -8`, `30f: +8`, `36f: -6`, `48f: 0` |

- Replace placeholder IDs with the actual parameter IDs in the model.
- Keep the upper arm raised while the hand waves. Lower the arm over the last `14` frames.

### 5.5 Use Frame Step for Hand-Drawn Cadence

- Default interpolation at 60 FPS can look too smooth for a hand-drawn cadence.
- Open the `Placement & Opacity` group, or add a `Frame Step` property to a parameter group.
- Set `Frame Step` to `2` or `3` frames.
- When you export `.motion3.json`, select `Apply Frame Step` to write step interpolation to the curves.
- Use the timeline option `Exclude frame step when batch inserting keyframes` to avoid accidental edits to this property.

## 6. Build Seamless Idle Loops

### 6.1 Diagnose the Seam Defect

**Pose jump**

1. Compare the value at frame 0 with the value at the end boundary.
2. Match each parameter at both ends.
3. Check the cycle period of each parameter. Use the same period or an integer multiple.
4. Example: a 2-second body cycle with a 1.7-second head tilt cuts the head mid-cycle. The loop then jumps.

**Stutter with equal end values**

- **Flat boundary tangents**: Auto Smooth flattens the handles at the first and last keys. A passing pose at frame 0 then slows at the center each loop. Example: a pendulum crosses `0` on a path from `-3` to `+3`. Use handles that continue the slope across the seam.
- **Duplicate endpoint frame**: A 2-second loop at 30 FPS has 60 valid output frames, numbered `0–59`. Boundary frame `60` equals the next loop's frame `0`. Do not put a matching pose at frame `59`. Put the closing key at frame `60`. Frame `59` then holds a value near the end of the approach, such as `-0.29`. The next loop frame `0` continues from `0.00`.

### 6.2 Use Loop Editing Support

Loop Editing Support is available in Cubism 5.2 and later.

1. Select the Scene. In the Inspector, enable `Loop editing support`.
2. Enable editing before frame 0. Allow the time indicator to move outside the Scene range.
3. Back up the Scene first. Enabling this option can overwrite existing keys outside the Scene range.
4. Cubism mirrors keys into the gray areas left of frame 0 and right of the end frame. Edits inside the range update the mirrored keys.
5. Open the Graph Editor. Adjust the Bezier handles across frame 0 and the end boundary until both slopes match.
6. Keep horizontal handles at peaks and troughs. Carry continuous slope through center crossings.

### 6.3 Build a Multi-Cycle Idle Loop

Example: a 4-second loop at 30 FPS uses 120 frames.

- `ParamBreath`: one full cycle with `0f = 0`, `60f = 1`, and `120f = 0`.
- `ParamBodyAngleZ`, `ParamBodyAngleY`, `ParamAngleZ`, and `ParamAngleY`: one or two full sine cycles.
- Shift the head curves `8–12` frames right of the body curves. Use Loop Editing Support to fill the left boundary.
- Check the seam with Onion Skin and the Graph Editor. Confirm continuous values and continuous slopes at frame 0 and the end boundary.

## 7. Bake Physics and Lip-Sync

### 7.1 Bake Animation from Physics

1. Finish the main head and body motion.
2. Bake Parameter Controller Target Tracking first when controllers drive physics inputs. This step writes solved values to the input parameters.
3. Select the model track. Run `Animation -> Track -> Bake Animation from Physics`.
4. Select the hair, chest, hem, tail, and other physics outputs to bake.
5. Clear `ParamBreath` when the external runtime will drive idle breathing. Keep it when the motion owns breathing.
6. Choose `Automatically create optimal curves` for editable keys with smooth curves. Use `Key in every frame` only when exact replay matters more than editability.
7. Match the scene frame rate or the model physics `Calculate FPS`. Use `60` FPS as the common choice.
8. Enable `Duplicate and save the scene before applying` to keep a `_COPY` backup.

- The bake simulates the current range for two loops and stores the second loop. End-of-loop sway then feeds frame 0 and helps loop continuity.
- For a one-shot action, add `2–3` seconds of still frames at the end. Let the physics settle before the bake. Trim the blank frames after the bake.
- Check rest, reversal, and settle frames. Confirm that no unexpected sway appears at frame 0 of a one-shot action.

### 7.2 Bake Lip-Sync and Motion-Sync

- Drag a dialogue `.wav` file onto the timeline audio track.
- Select the model track. Run `Motion-sync Animation Bake` to create viseme-driven mouth keys.
- Keep the Motion-sync sample rate at or above the scene frame rate.
- Check closed, open, and vowel shapes after the bake. Adjust mouth form keys where the audio-only result lacks expression.
- Use standard mouth parameter IDs from `turboism://guides/live2d-concepts` for shared motions and runtime lip-sync.

### 7.3 Use Form Animation in the Video Route

- Select the model track and run `Start Form Editing`. The editor opens the Form Animation view.
- Edit ArtMesh or Deformer vertices on the current frame. Use free shaping for extreme views, perspective, or tension poses.
- The editor interpolates the shape between keys and keeps the source `.cmo3` unchanged.
- Form Animation does not export to any SDK. Use it only for video, image sequences, or GIF output.

## 8. Export and Runtime Integration

### 8.1 Reload Material After Model Edits

1. Save the `.cmo3` model in the Modeling workspace.
2. Return to the Animation workspace.
3. Right-click the model in the Project palette and run `Reload material`.
4. Check that the scene shows the updated model. Keep model, audio, and image paths relative for portability.

### 8.2 Check Export Inputs

- Timeline elements hidden with the eye icon do not export. Shy-masked parameters still export normally.
- Check the Work Area and the export range. Move or remove stray keys outside the intended range.
- For embedded motion, check frame-0 baseline keys, fade-in and fade-out values, and event keys.
- For a target SDK version, confirm that the animation target matches the runtime. Some target settings restrict Bezier handles or disable video-only features.
- For VTuber models, use Target SDK `SDK 5.0`. VTube Studio and other mainstream face-tracking runtimes currently support only Cubism 5.0 SDK.
- Export `.motion3.json` with `File -> Export Embedded File -> Export motion file`.
- Export video with `File -> Export Image/Video`. Choose MP4, WebM with alpha, PNG sequence, or GIF.

### 8.3 Set Up Runtime Motions

- **Idle motion**: Place the `.motion3.json` file with the model files. Assign it as the idle animation in the runtime.
  - Enable loop playback.
  - Disable `Loop Fade-in`. Otherwise every loop fades from the default pose and creates a visible pulse.
  - In Cubism Viewer (for OW), enable `Loop` and clear `Loop Fade-in` for the idle motion.
- **Toggle or costume motion**: Assign the motion to an action that plays the full animation.
  - Select `Stop on last frame`.
  - The final state then stays visible, such as a new outfit or prop, until the next trigger.
  - Confirm that a second trigger plays the intended reverse or release behavior.

### 8.4 Verify the Result

- Confirm the output route and remove tracks that the route does not export.
- Check frame-0 baseline keys for embedded motions. Check stray keys outside the Work Area.
- Check loop values and slopes across the boundary. Use Onion Skin from past frame 0 to after the end.
- Check arcs with onion-skin spacing and the Graph Editor.
- Bake Parameter Controller motion before the physics bake when both apply.
- Confirm that physics settles and that one-shot actions start without leftover tail sway.
- Save the model, reload material in the Animation workspace, and verify the scene.
- Test the exported motion or video in the target runtime. Record any pending checks.

## 9. Turboism MCP Animation and Export Tools

Use these typed MCP tools across Cubism Editor `5.0.00–5.3.05` when automating `.can3` animation workflows:

- **Open and import scenes**: Request a one-use READ grant via `turboism.files.request_grant`, then open `.can3` projects with `turboism.documents.open` or import scenes with `turboism.documents.import_scene_from_animation`. Replace referenced models via `turboism.documents.replace_model` or `replace_model_resource`.
- **Inspect and edit timelines**: Call `turboism.animation.read` to inspect scenes, tracks, attributes, keyframes, markers, and user data events. Call `turboism.animation.scene.write` to create or organize tracks (`addTrack`, `addChildTrack`) and edit track user data events (`setTrackUserDataEvent`, `removeTrackUserDataEvent`).
- **Keyframes, attributes, playback, and baking**: Call `turboism.animation.keyframe.write` to write keyframes, curve types, Bezier handles, and attribute flags (`setAttributeProperties` for `active` and `editable`). Use `turboism.animation.playback` for playhead and range control. Call `turboism.animation.bake` with `mode: "evaluated"` (default, `5.2.00–5.3.05`) for single-attribute evaluated curve baking, or `mode: "physics"` (`5.0.00–5.3.05`) for non-dialog native physics-to-animation baking across all or filtered physics groups/outputs with Cubism's two-loop settle pass, `OPTIMAL_CURVE` or `EVERY_FRAME` curve fitting, `ParamBreath` exclusion, optional `_COPY` scene backup, and a single native Undo step.
- **Eye Blink, Lip Sync, and MotionSync**: Use `turboism.effect_parameter_groups.read` and `.apply` (`5.0.00–5.3.05`) to manage Eye Blink and Lip Sync effect parameter groups separately from palette folders. Use `turboism.motion_sync.read` and `.apply` (`5.1.00–5.3.05`) to inspect or replace MotionSync settings (`operation: "replace"`) and run non-dialog programmatic WAV baking (`operation: "bake"` with an authorized `audioGrantId`).
- **Parameter Controllers (Cubism 5.2–5.3)**: Use `turboism.parameter_controller.read` (with optional `includeJson: true` for `.paramctrl3.json` export) and `turboism.parameter_controller.apply` (`upsert_controller`, `remove_controller`, `import_json`) to inspect and author Animation Parameter Controllers headlessly inside standalone native Undo.
- **Form Animation**: Use `turboism.animation.form.read` and `turboism.animation.form.write` to inspect, create, update, or remove `GLOBAL`/`LOCAL` Form Animation keyframes on a Live2D model track inside native Undo (video/GIF/PNG route only; not exported to Cubism SDK motions).
- **Import and export motions, media, and model runtime bundles**: Import external `.motion3.json` or legacy `.mtn` motions onto a Live2D model track via `turboism.documents.import_motion` (using a `READ` grant for `.json`/`.mtn` with optional `targetTrack`, `overwriteExistingKeyframes`, `mtnSimplificationThreshold`, and `versionMismatchPolicy`). Plan and write `.motion3.json` and `.userdata3.json` packages via `turboism.export.animation.plan` -> `execute` -> `result` (with `RuntimeAnimationExporter` parity for `PartOpacity`, `ModelOpacity`, `EyeBlink`, `LipSync`, and user data events), or invoke the native motion exporter via `turboism.documents.export_motion`. For rendered scene video (`.mp4`/`.mov`/`.webm` via off-EDT `ffmpeg`, video-only), animated GIF, or PNG image sequences (requiring a `bundleScoped: true` WRITE grant), use `turboism.export.media.plan` -> `execute` -> `result`. For model-side static bundles (including optional `.userdata3.json`, `HitAreas`, `.pose3.json`, `.exp3.json`, `.physics3.json`, and `.cdi3.json` without an open `.can3` scene), use `turboism.export.moc.plan` -> `execute`.
