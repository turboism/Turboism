# Cubism 5 Advanced Features Reference (Turboism MCP)

Use this reference for advanced deformation tools and Cubism 5.x Editor features.
Read `turboism://guides/advanced-rigging-reference` for the rigging workflow rules.
Read `turboism://guides/live2d-concepts` for object, parameter, interpolation, and SDK definitions.

Editor generators write standard keyforms, mesh vertices, or deformer vertices. Their results export in `.moc3` data and run on existing SDKs.
Cubism 5.3 render features add pipeline behavior. They need a matching SDK runtime, Framework, and shaders.
Confirm the target SDK before you use versioned features.

For VTuber models, use `SDK 5.0` as the Target SDK baseline. VTube Studio and other mainstream face-tracking runtimes currently support only Cubism 5.0 SDK.
Use newer SDK features only when the user confirms runtime support. Cubism 5.3 render features, such as Offscreen Drawing and advanced Blend Modes, need a newer runtime.

## 1. Feature and SDK Compatibility Table

| Feature | Introduced or strengthened | Target objects | Main use | SDK compatibility |
| :--- | :--- | :--- | :--- | :--- |
| Glue | Base advanced feature. Blend Shape support in Cubism 5.0. | Two ArtMeshes with overlapping vertices. | Join seams on shoulders, elbows, wrists, lips, and cross-shoulder garments. Supports vertex weights and keyframed Glue Compatibility. | Standard SDK feature. Glue costs less than a Warp Deformer or Rotation Deformer. |
| Skinning | Base advanced feature. | One long, thin ArtMesh. | Split hair, tails, ribbons, or ropes across linked Rotation Deformers. Adds Glue between cuts and generates parameters. | Standard SDK output. The editor writes split meshes, Rotation Deformers, and Glue. |
| Apply 3D Rotation Expression | Cubism 5.1. | ArtMesh, ArtPath, Warp Deformer, Rotation Deformer. | Generates XY nine-cell perspective from a 3D plane projection and Depth Estimation. | Writes standard keyforms. It does not add a runtime feature. |
| Auto Generation of Sway Motion | Cubism 5.1. | Warp Deformer around a swaying object. Supports Blend Shape parameters. | Generates hair sway or gravity-based drop by `ParamAngleZ`. Includes live sliders. | Writes standard keyforms. It does not add a runtime feature. |
| Auto Generation of Deformers and facial motion | Cubism 5.0 and 5.1. | Front-facing humanoid PSD meshes and facial parts. | Builds a body deformer tree and facial XY perspective drafts. | Writes standard deformers and keyforms. It does not add a runtime feature. |
| Blend Shape extensions and Motion-sync | Cubism 5.0. | Deformers, Glue, colors, Draw Order, and audio lip-sync. | Removes Blend Shape target limits, adds weight limits, and drives mouth shapes from visemes. | Requires Cubism 5 SDK support. Real-time Motion-sync needs the SDK MotionSync Plugin. |
| External Application Integration API | Cubism 5.1. | Cubism Editor and external clients. | Lets external tracking tools read and write Editor parameters during live preview. | Editor integration only. It does not export runtime behavior. |
| Parameter Controller, Paste Inverted Shape, Restore Deformer Shape, Loop Editing Support | Cubism 5.2. | Animation scene, keyforms, Warp and Rotation Deformers. | Adds IK-style handles, symmetric shape paste, original-shape reset, and loop mirroring. | Editor authoring features. Parameter Controllers save in `.paramctrl3.json`. |
| Offscreen Drawing and advanced Blend Modes | Cubism 5.3. | Parts and ArtMeshes. | Composites a Part in a buffer and applies group opacity, masks, colors, and advanced blend modes. Adds brush shapes, Warp frame expansion, and alpha WebM export. | Requires Cubism 5.3 runtime support and matching Framework and shader updates. |

## 2. Glue

Glue binds overlapping vertices across two independent ArtMeshes. The seam stays closed during stretching and rotation.
Glue costs less at runtime than a Warp Deformer or Rotation Deformer. Use Glue before you add extra deformer depth.

### 2.1 Bind, Glue Weight, and Glue Compatibility

| Property | Control | Per-vertex setting | Keyframe or Blend Shape | Typical use |
| :--- | :--- | :--- | :--- | :--- |
| `Bind` | Connects two ArtMeshes at selected overlapping vertices. Shortcut: `Ctrl+G`. | Yes. Applies only to selected overlapping points. | No. | Link torso to shoulders, neck to collar, elbow parts, or upper and lower lips. One ArtMesh can hold several separate Glue relations. |
| `Glue Weight` (`0%–100%`) | Sets which ArtMesh drives a shared vertex. At `100%`, one side follows the other. At `50%:50%`, both meet at the midpoint. | Yes. Use the glue weight brush for smooth gradients. | No. | Blend a green upper arm into a red forearm through a yellow elbow zone. |
| `Glue Compatibility` (`0%–100%`) | Sets the overall adhesion strength for the Glue group. `100%` locks the vertices. `0%` releases them. | No. The value applies to the whole group. | Yes. Supports keyframes and Blend Shape. | Close lips at `ParamMouthOpenY = 0` with `100%`. Release them above `0.1` with `0%`. |

- Check the runtime cost order from high to low: Warp Deformer, Rotation Deformer, Glue.
- Use Glue Compatibility when a seam must lock at rest and separate during motion.

### 2.2 Create Glue with Five Steps

1. Hold `Ctrl` or `Shift` to select both ArtMeshes. Click `Manual Mesh Edit` in the toolbar.
   The two meshes show as red and green active outlines.
2. Select the old overlapping vertices with the lasso or eraser tool. Delete them.
3. Keep both meshes active. Add new vertices across the overlap. Each point writes to both meshes.
   The edges show both colors. Click `Auto connect` to form closed triangles.
   Alternatively, finish mesh A first. Copy its edge vertices and paste them into mesh B.
4. Select mesh A alone. Check that the mesh covers its image area and has no loose edges. Repeat for mesh B.
5. Select both meshes again. Box-select the overlapping vertices. Click `Bind` in the tool details panel, or press `Ctrl+G`.
   Exit mesh edit mode. A yellow `Glue` label appears on the canvas, and the Glue object appears in the Parts palette.

### 2.3 Refine Glue with the Weight Brush

- Click the yellow `Glue` label on the canvas, or select the Glue object in the Parts palette.
- Use the two-sided ratio brush (`Glue Weight A:B`). Lower the step percentage and increase the radius.
- Drag to give control to the red mesh. Hold `Shift` and drag to give control to the green mesh.
- Form a smooth fan-shaped gradient across the joint.
- Use `Glue Weight A` or `Glue Weight B` to separate selected edge vertices by a small amount.
- Use `Re-merge Glue Vertices` to restore the glued positions after you make a mistake.

### 2.4 Follow Glue Safety Rules

- Unbind Glue before you add or delete mesh vertices. Rebind after the mesh edit.
- Select both ArtMeshes and the Glue object when you copy or mirror a glued part.
  If you select only the ArtMeshes, the Glue relation does not follow the copy.
- Verify the seam at neutral, at endpoints, and at intermediate poses.
  Check the seam at `ParamAngleX/Y/Z = ±30` when the part follows the head or body.

## 3. Skinning

Skinning splits one long ArtMesh across a chain of linked Rotation Deformers. The editor adds Glue between adjacent cuts.
The original full ArtMesh stays in the model as a hidden backup. The editor puts the split meshes, Rotation Deformers, and Glue into a new Part folder.

### 3.1 Choose a Skinning Method

| Topic | Method A: manual Rotation Deformers | Method B: Deform Path Skinning |
| :--- | :--- | :--- |
| Preparation | Select the ArtMesh. Create parent-child Rotation Deformers from root to tip. | Select the ArtMesh. Place a Deform Path from root to tip with evenly spaced points. |
| Command | Select the mesh and all Rotation Deformers. Run `Modeling -> Skinning -> Skinning`. Then select the Rotation Deformers and run `Generate parameters for rotation deformers`. | Select the meshed Deform Path. Run `Modeling -> Skinning -> Apply Deform Path to Skinning`. This takes one step. |
| Generated parameters | Enter a parameter prefix in the dialog. Default angle range is `-30` to `30`. The editor numbers the parameters and appends them at the bottom of the Parameter palette. | The editor uses the ArtMesh name as the parameter prefix. Default range is `-45` to `45`. The editor creates a parameter folder automatically. |
| Animation view control | Use Level Edit `1` to rotate one joint at a time. | Use Level Edit `1` for one joint. Use Level Edit `2` to drag the whole Deform Path and move the chain smoothly. |

### 3.2 Build the Hierarchy First

- Put the ArtMesh under its parent head or body deformer before you run Skinning.
- If the hair or tail must follow `Head_XY` or `Head_Z`, parent it under those deformers first.
- If you add an outer Rotation Deformer after Skinning, path control in the Animation view can hit axis conflicts.

### 3.3 Match Mesh Density to Path Spacing

Sparse mesh vertices and dense path joints can fail during Skinning. The editor cannot split a mesh without enough vertices.
Use these starting ratios:

| Target result | Auto Mesh dot interval | Deform Path points |
| :--- | ---: | ---: |
| Standard smooth motion | `100` | `3` evenly spaced control points |
| High-precision multi-joint motion | `50` | `4` evenly spaced control points |

### 3.4 Test and Copy Skinned Parts

- Drag the auto-generated parameter sliders in the Parameter palette to test the curve.
  Do not rotate the on-canvas deformer handles directly. Direct handle edits change the default keyform shape.
- Select the whole Skinning Part folder when you copy a skinned hair or tail.
  Include every split child mesh, Rotation Deformer, and inner Glue.
- Check roots, joints, and tips at both parameter extremes. Confirm that each cut stays closed.
- In Turboism MCP, use `turboism.authoring.deform_paths.inspect` and `turboism.authoring.deform_paths.apply` (`targetType: "ART_MESH" | "WARP_DEFORMER"`, optional `coordinates` for keyform curves) inside `turboism.transaction.execute` to author native Deform Paths cleanly.

## 4. Apply 3D Rotation Expression

`Modeling -> Parameter -> Apply 3D Rotation Expression` is available from Cubism 5.1.
It works on ArtMesh, ArtPath, Warp Deformer, and Rotation Deformer objects.
The tool simulates a 3D camera projection. It writes XY nine-cell keyforms, including diagonals and corners.

- The tool overwrites existing keys on the linked X and Y parameters. Use it on new deformers or meshes before manual key cleanup.
- The linked parameter default value must hold a front-facing base key. Without that base key, the tool cannot calculate the neutral pose.
- Back up the model or scene before you overwrite keyforms.

### 4.1 Stage 1: Planar Base

1. Open `Apply 3D Rotation Expression`. Select the target deformer on the canvas, such as `Face_Base_Warp` or `Magic_Circle`.
2. Click `Register Object`.
3. In `Link Parameters`, click `Change Links`. Enable the X direction and link `ParamAngleX`.
   Enable the Y direction and link `ParamAngleY`.
4. In `3D Shape`, select `Flatten`. The tool treats the front view as a flat plane in 3D space.
5. Adjust the `3D Rotation` settings. Set the camera, perspective, and angle values.
6. Enable `Auto-update keyforms when settings change` for live updates. Otherwise, click `Update Keyforms`.
7. The tool creates nine planar perspective keys at the X and Y minimum, default, and maximum values.

### 4.2 Stage 2: Depth Estimation

1. Move the X or Y parameter slider to a non-default key. For example, set `ParamAngleX = +30` for a right turn.
   Do not stay at `0, 0`. The front view has no parallax, and Depth Estimation cannot infer depth from it.
2. Shape the side-view deformer on the canvas. Pull the nose bridge and face center forward. Move the cheek edges toward the skull.
3. For a symmetric face or object, enable `Make Z symmetric left-right` in `3D Shape`.
   This option works on Warp Deformers. `Make Z symmetric top-bottom` is also available.
   Shape only the right key. The tool mirrors the Z depth to the left key.
4. Select `Depth Estimation` in `3D Shape`. Click `Update Keyforms` once.
   The auto-update option does not react to canvas edits. Click `Update Keyforms` after each canvas edit.
5. The tool infers the Z depth of each control point from the side parallax. It then computes the Y pitch keys and all four diagonal corners.
6. Use `Keyforms to update` to protect finished keys. Select `Four Corners` or `Y-direction parameters` when you must keep the X keys unchanged.

### 4.3 Tune the Six 3D Rotation Settings

| Setting | Effect | Starting guidance |
| :--- | :--- | :--- |
| `Perspective Strength` | Sets the near-large and far-small projection. `0` gives an orthographic view. Larger values give stronger wide-angle distortion. | Use moderate values for natural face turns. Try `50–100` for strong perspective on punches or fast props. |
| `Camera Position` | Sets the virtual camera position on the canvas. `Perspective Strength` scales its effect. | Move the camera left to show more of the object's side wrap when the object turns right. |
| `Rotation Center` | Sets the XY pivot in canvas space. Z stays at `0`. | Use a larger orbit arc for objects far from the pivot. Put the eye pivot at the skull center so gaze parts orbit the head sphere. |
| `Z-direction Offset` | Moves the object forward or backward relative to the pivot before rotation. | Use positive values for bangs or floating screens. Use negative values for a back hair bun or a halo behind the head. |
| `Angle Range` | Sets the maximum 3D deflection angle. | Increase it for stronger side compression. Check the far eye and jaw edge. |
| `Rotation Method` | Sets the Euler order: X then Y, Y then X, or XY simultaneous. | Compare the three orders when diagonal corners look tilted. Keep the order that aligns the facial features. |

- Check all nine XY poses after you update keyforms.
- Verify the facial centerline, nose, mouth, and both eyes at the four diagonal corners.
- In Turboism MCP (`5.1.00–5.3.05`), use `turboism.rotate_3d.read` to inspect existing bindings and `turboism.rotate_3d.apply` (`apply_binding`, `remove_binding`) to update 3D Rotation settings headlessly inside standalone native Undo.

## 5. AI Generation Tools

Cubism provides local AI geometry tools for sway motion, body deformers, and facial motion.
Treat every output as an editable draft. Check containment, parameter names, key counts, and Undo behavior before delivery.

### 5.1 Auto Generation of Sway Motion

Open `Modeling -> Parameter -> Auto Generation of Sway Motion` in Cubism 5.1 or later.
It works on Warp Deformers around swaying objects. It does not work on Rotation Deformers.
It supports both normal parameters and Blend Shape parameters.

| Estimate type | Result | Use |
| :--- | :--- | :--- |
| `Hair Sway` | Adds left and right sway keys for bangs, side hair, fringes, and pendants. | Natural hanging hair and soft attachments. |
| `Pendulum Drop by Angle Z` | Adds gravity-driven counter motion around `ParamAngleZ`. | Stop hair from tilting with the head like a rigid plate. Keep the hair hanging downward during head tilt. |

1. Select one or more Warp Deformers. Click `Register Warp Deformer`.
   Right-click the list to use `Copy Settings` and `Paste Settings` across similar objects.
   The editor stores settings in the model. They survive a PSD re-import.
2. Choose `Pivot Position`: `Top`, `Bottom`, `Right`, or `Left`.
   Use `Top` for hanging hair. Use `Bottom` for upright ahoge or ears.
3. Use `Flip horizontal sway` for opposite swing direction on one side.
   Clear `Sync left-right settings` for asymmetric locks.
4. Tune the four response sliders. The tool estimates initial values from the deformer size.

| Slider | Effect |
| :--- | :--- |
| Horizontal sway size | Sets the left and right swing width. |
| Vertical sway size | Sets the vertical arc. Negative values pull the part downward for weight. |
| `Softness` | Higher values keep the root stable and move only the tip. Lower values move the whole piece. |
| `Scale` | Positive values widen the part during swing. Negative values narrow it. |

- Check the target parameter key count before you click `Update Keyforms`.
  If the parameter has no keys or a count other than three, the tool asks before resetting the keys.
- Review every registered deformer after generation. Check roots, tips, and shared edges.

### 5.2 Auto Generation of Deformers

Open `Modeling -> Deformer -> Auto Generation of Deformers` in Cubism 5.1 or later.
Use it on a split PSD with a front-facing, upright humanoid pose.
Accuracy drops on two-head chibi proportions, tilts over `30°`, and crossed arms. Do not use it on nonhuman animals.

1. Split the PSD and import it into the Modeling workspace.
2. Run `Auto Generation of Deformers` immediately after import.
3. The tool identifies each ArtMesh region: head, eyes, torso, or limbs.
4. It builds a standard body parent-child deformer tree and shows a preview list.
5. Drag incorrect items between preview groups. Enable `Generate deformer shapes and positions symmetrically` when the artwork is symmetric.
6. Click OK. Verify parent-child order, pivots, and bounds before you key motion.

### 5.3 Auto Generation of Facial Motion

Open `Modeling -> Parameter -> Auto Generation of Facial Motion` in Cubism 5.0 or later.
It has two stages: `Generate Facial Deformer` and `Generate Facial Motion`.
If the full-body generator already created the facial deformers, skip the first stage. Do not create a second set of facial deformers.

- Prepare face, left and right eye, left and right brow, and mouth deformers.
  This tool targets front-facing models.
- Link the X and Y angles to `ParamAngleX` and `ParamAngleY`.
- Adjust the movement level for translation range. Enable eyebrow follow for the eye movement where it fits.
- Adjust the transformation level for perspective squeeze.
- Generate the four facial corners after you set both levels.
- Verify both eyes, brows, mouth, and jaw at all four corners before delivery.
- In Turboism MCP (`5.0.00–5.3.05`), call `turboism.auto_face.status` to confirm local ONNX model files without network downloads, then call `turboism.auto_face.apply` (`generate_deformers`, `generate_motion`) inside standalone native Undo.

## 6. Cubism 5.2 and 5.3 Tools

### 6.1 Paste Form Special and Paste Inverted Shape

Open `Modeling -> Shape Edit -> Special Paste Options for Shapes`, or use the parameter palette menu icon.
This tool supports partial shape paste and mirrored paste for Cubism 5.2 and later.

- Clear vertex properties when you want to paste only color or state properties.
- Paste only `Multiply Color`, `Screen Color`, opacity, or Draw Order between keys.
  Example: copy state A to state B without changing the mesh vertices.
- Enable horizontal flip around the canvas center or vertical axis for Warp Deformer or ArtMesh shapes.
- Use mirrored paste to copy a finished right face or right sleeve shape to the left side.
- In Turboism MCP, use `turboism.authoring.mirror.inspect`, `mirror.warp`, `mirror.apply`, `mirror.art_mesh.read`, and `mirror.art_mesh.control` to inspect counterparts and apply symmetric mirroring cleanly.
- Check seams and asymmetric details after the paste. Mirrored shapes do not copy unique artwork details.

### 6.2 Restore Deformer Shape

Cubism 5.2 adds original-shape restoration for Warp and Rotation Deformers.
Older versions restored only ArtMeshes. A damaged deformer needed deletion and recreation before Cubism 5.2.

- The editor records an `Original Shape` when you create the deformer and when you first key it.
- Restore returns the absolute canvas appearance even after parent-child changes.
- Use `Modeling -> Shape Edit -> Update Deformer Original Shape` to store the current shape as the new baseline.
- Check child containment and keyforms after a restore. Verify that connected layers still meet.

### 6.3 Brush Shapes, Expansion Brush, and Warp Frame Expansion

Cubism 5.3 adds new brush shapes and Warp Deformer frame helpers.

- Use the `Square` brush shape for straight hems and mechanical edges.
- Use the `Line` brush shape for long straight strokes and thin eyelashes.
- Use the `Expansion Brush` to create a local spherical bulge or inward contraction.
  Common uses include cheek puff, lifted garment fabric, and a strong fist or prop perspective.
- Check the mesh after a brush stroke. Remove folds, slivers, and overlapping triangles before keying.
- A child vertex can cross a parent Warp Deformer boundary at a key. Use the Cubism 5.3 auto-expand frame helper in this case.
  The helper expands the parent frame without discarding the parent motion.
- Verify the expanded frame and child containment after every expansion.
- In Turboism MCP (Cubism `5.1.00–5.3.05`), use `turboism.art_paths.read` and `turboism.art_paths.write` (`create`, `set_geometry`, `set_brush`, `edit`, `rename`, `set_id`, `delete`) to author ArtPath strokes and bind parameters with `target.type: "art_path"`.

### 6.4 Offscreen Drawing and Blend Modes

Enable `Offscreen Drawing` on a Part from Cubism 5.3.
The Part first composites all child layers into a separate memory texture. Then it draws that texture to the main canvas.

- Use Offscreen Drawing for a group fade that must not expose internal layer overlaps.
- Apply one clipping mask, one Reversed Mask, unified color tint, or one blend mode to the whole Part.
- Keep large animated Parts in mind. Offscreen buffers add GPU memory and draw cost.
- Keep advanced blend layers inside an Offscreen Drawing Part when the runtime requires it.
- In Turboism MCP on Cubism `5.3.00–5.3.05`, read and write Part properties (`alphaComposition`, `multiplyColor`, `screenColor`, `maskIds`, `defaultOrder`, `shortName`, `editColor`, `sketch`) and Drawable `alphaComposition` through `turboism.authoring.properties.read` / `.write`, and update Part clipping masks and `invertClippingMask` through `turboism.authoring.masks.read` / `.write` with `kind: "part"`. Pre-5.3 hosts fail closed without partial writes.

**Color Blend modes (18):**

| Group | Modes |
| :--- | :--- |
| Current modes | `Normal`, `Add`, `Add (Glow)`, `Darken`, `Multiply`, `Color burn`, `Linear burn`, `Lighten`, `Screen`, `Color dodge`, `Overlay`, `Soft light`, `Hard light`, `Linear light`, `Hue`, `Color` |
| Compatibility modes | `Add (Before 5.3)`, `Multiply (Before 5.3)` |

**Alpha Blend modes (5):**

| Mode | Behavior |
| :--- | :--- |
| `Over` | Default composition over lower layers. |
| `Atop` | Applies alpha only where the lower canvas has alpha. Use it for clean mask edges. |
| `Out` | Cuts lower layers with inverted source alpha. |
| `Conjoint` | Keeps the larger alpha of both layers. Prevents a low-opacity layer from showing through. |
| `Disjoint` | Adds alpha values. Use it to close a 1-pixel white seam between line art and fill layers. |

- Check overlapping polygons in advanced blend modes. A self-overlap can flicker.
- Enable `Highlight overlapping polygons` to locate mesh folds that can flicker in advanced blend modes.
- Confirm that the target runtime supports Cubism 5.3 and the chosen blend modes. Do not use Cubism 5.3 render features in a `SDK 5.0` VTuber model for VTube Studio.
- Transparent WebM export is available in the video route. Do not add video-only layers to an embedded motion scene.
- For a VTuber model, set Target SDK to `SDK 5.0` and verify the exported files in VTube Studio.

## 7. Verification Checklist

- Confirm the target SDK before you use Cubism 5.2 or 5.3 features.
- For VTuber models, set Target SDK to `SDK 5.0` and test exported files in VTube Studio. Avoid Cubism 5.3 render features on that baseline.
- Check every Glue seam at neutral and extreme poses. Confirm that Glue Compatibility releases where intended.
- Unbind Glue before topology edits. Rebind and verify after the edit.
- Confirm parent hierarchy before Skinning. Check that the skinned Part includes every split mesh, deformer, and Glue.
- Copy skinned or glued parts with the complete Part folder or Glue object set.
- Check all nine XY poses after 3D Rotation Expression. Verify the four corners and the facial centerline.
- Treat AI generator output as a draft. Check object names, containment, key counts, and Undo behavior.
- Check partial paste and mirrored paste against asymmetric artwork details.
- After Restore Deformer Shape, verify child containment, keyforms, and connected seams.
- Check Offscreen Drawing cost and blend mode behavior on the target runtime.
- Record every pending real-host check. Do not infer runtime acceptance from Editor preview alone.
