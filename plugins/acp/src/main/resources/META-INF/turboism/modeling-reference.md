# Live2D Cubism Modeling Reference (Turboism MCP)

Read `turboism://guides/live2d-concepts` for file formats, object definitions, Parameter ranges, interpolation, physics-model rules, animation, and SDK contracts.
Read `turboism://guides/advanced-rigging-reference` for deformer planning, Reversed Masks, head refinement, chest and garment physics, Glue helpers, and facial micro-motion.
Read `turboism://guides/face-head-refinement-reference` for face artwork layers, chin-line masks, pose shadows, nose alignment, corner QA, and eye symmetry.
Read `turboism://guides/cubism5-advanced-features` for Glue, Skinning, 3D Rotation Expression, AI generators, and Cubism 5.2/5.3 tool procedures.
Read `turboism://guides/live2d-animation-reference` for scene setup, keyframing, curves, seamless loops, physics and lip-sync baking, and export.

## 0. Highest Principle — Connected Layers Stay Connected

Before editing any keyform, list every layer that visually touches the piece you are about to deform: shared seams, overlapping strokes, clipped interiors, glued pairs and mask dependencies.
After the edit, those layers must still meet exactly as the artwork meets at neutral. A gap between them is a defect, even when each layer looks correct on its own.
- **Deform the whole connection**: Move every touching layer inside the same keyform pass, or stretch the bridging layer so it absorbs the travel. Never move one side alone and let a seam open.
- **Bind real seams with Glue**: Use `turboism.glues.write` (including `set_vertex_bindings` for per-vertex weights) on lash-to-sclera, lip line-to-lip skin, neck-to-collar, split sleeves and other true seams, with matching vertex topology on both sides. Bind parameters to Glue objects with `type: "glue"` in `turboism.parameter_bindings.write`. Always unbind Glue before adding or deleting vertices (`turboism.glues.read` first) and rebind after the mesh change.
- **Stretch rather than detach**: When a stroke must follow a widening or bending surface, lengthen and bend the stroke itself instead of leaving it at its neutral length. Preserve stroke thickness while its arc length changes.
- **Split or bridge when one piece cannot follow**: If a single layer cannot cover the movement without breaking its silhouette, add a bridging layer or split the stroke. Never hide the failure behind a gap or an exposed edge.
- **Verify everywhere**: Check the connection at neutral, at endpoints, at mid keys and on diagonal poses. A seam that holds at rest but separates mid-swing still fails.

## 1. Anatomical Deformer Hierarchy & Depth Parallax
Use this example for a layered human figure. Omit absent features and adapt pivots to the actual skeleton.
Let the body carry the head. Separate foreground features from rear planes to preserve depth.

```text
Body_Rot_Z (RotationDeformer, pivot at pelvis/waist center)
└── Body_Warp_XY (WarpDeformer 4x4, quadTransform=true, bounds around full torso + hips + shoulders)
    ├── Skirt_Legs_Warp (skirt/lower body follow-through + physics BlendShapes)
    ├── Neck_Rot_Z (RotationDeformer, pivot at neck base)
    │   └── Head_Rot_Z (RotationDeformer, pivot at mid-neck / jaw base)
    │       └── Head_Warp_XY (WarpDeformer 4x4, quadTransform=true, bounds around full head + hair)
    │           ├── Hair_Back_Warp_XY (WarpDeformer, crown locked + lower back hair moves opposite on X/Y)
    │           ├── Ears_Warp_XY (WarpDeformer, behind jaw pivot — negative parallax + far-ear inward tuck)
    │           ├── Face_Warp_XY (WarpDeformer 4x4, quadTransform=true, face skin + blush + jaw shadow)
    │           ├── Eyes_Warp_XY (WarpDeformer, left/right eyes + brows — or combined Features_Warp_XY)
    │           ├── Mouth_Warp_XY (WarpDeformer, mouth + oral cavity)
    │           ├── Nose_Warp_XY (WarpDeformer, front-most apex — strongest forward X/Y parallax)
    │           ├── Hair_Side_Warp_XY (WarpDeformer, cheek-framing side hair locks)
    │           └── Hair_Front_Warp_XY (WarpDeformer, bangs + ahoge — spherical forehead wrap)
    └── UpperBody_Warp (torso, chest, collar, ribbons, breath, and child arm RotationDeformers)
```

- **Strict Depth Separation**: Never merge `Nose` and `Ears` into `Face_Warp_XY`; opposite parallax directions destroy 2.5D head turns.
- **Motion hierarchy**. Place angle controls above secondary motion. Under `UpperBody_Warp`, place the chest-only `Breath_Warp` and both arm `RotationDeformer` chains as siblings. Keep shoulder pivots outside the breath warp. Preserve arm length. Pad each `WarpDeformer` `6%–15%` beyond its children (`paddingRatio: 0.08..0.15`).

## 2. Coordinate Signs & Standard Parameters
Cubism native canvas coordinates are **Y-down** (`+X` right, `+Y` down; head near smaller `Y`, feet near larger `Y`):
- `ParamAngleX` (-30..30) turns the face toward screen-right at positive values. Rear layers lag relative to facial features.
- `ParamAngleY` (-30..30) lifts front features toward smaller canvas Y at positive values. Check rear layers relative to the face.
- `ParamAngleZ` (-30..30): head roll/tilt around the neck pivot.
- `ParamBodyAngleX` (-10..10): torso turns/leans left (-) or right (+).
- `ParamBodyAngleY` (-10..10): torso leans down/forward (-) or up/back (+).
- `ParamBodyAngleZ` (-10..10): upper body tilts sideways around the waist/hip pivot.
- `ParamEyeLOpen` / `ParamEyeROpen` (0..1, default 1): 0 = closed, 1 = open (optional `1.2..1.5` wide open).
- `ParamEyeLSmile` / `ParamEyeRSmile` (0..1, default 0): 1 = smiling upward crescent.
- `ParamMouthOpenY` (0..1, default 0) and `ParamMouthForm` (-1..1, default 0 or 1): mouth opening and smile/frown width.
- `ParamBreath` (`0..1`, default `0`) controls chest expansion only. Keep shoulders stationary throughout breathing.
- **VB set on every model**: Author the VBridger default set unless the user explicitly waives it: `JawOpen`, `MouthFunnel`, `MouthShrug`, `CheekPuff`, `TongueOut` (`0..1`) and `MouthPressLipOpen`, `MouthPuckerWiden`, `MouthX` (`-1..1`), layered over the standard `ParamMouthOpenY` × `ParamMouthForm` base grid. Keep the exact case-sensitive ASCII IDs, drive `JawOpen` and `MouthFunnel` on the mouth grid, and put the additive channels on `type: "blend_shape"`.

## 3. Mandatory Display Naming Standard
Use one hyphen-delimited naming pattern for all created or renamed display `name` fields (never leave defaults such as `Param1` or `WarpDeformer1`):
- **Parameter display name**: `<Object>[-Physics]-<Action>[-<Index>]`
  - Include `-Physics` only when physics simulation drives the parameter; append `-1`, `-2`, `-3` only for multi-stage or multi-channel groups.
  - Examples: `Skirt-Physics-HorizontalSway-1`, `FrontHair-Physics-HorizontalSway-2`, `Chest-Physics-HorizontalSway`, `Head-Yaw`, `LeftEye-Open`.
  - Keep canonical Live2D SDK ASCII parameter IDs (`ParamAngleX`, `ParamEyeLOpen`, `ParamMouthOpenY`, `ParamBodyAngleX`, `ParamBreath`) intact; apply this standard to display `name` fields and use clean ASCII IDs for custom parameters.
- **Parameter group (folder) display name**: `<Object>[-Physics]-<Action>`
  - Stores related parameters under their shared prefix without the trailing index (for example `Skirt-Physics-HorizontalSway`, `FrontHair-Physics-HorizontalSway`, `Head-Rotation`, `Eyes-Expression`).
- **Grouping is mandatory**: Every parameter sits inside a named group, and each group holds only IDs sharing its prefix. Move stray parameters with `move_to_group` instead of leaving them at the root, and split a group when it mixes unrelated objects.
- **Gradient label colors**: Give each group a `labelColor` from one ordered hue ramp so the folder tree reads as a smooth gradient (for example `#697CE4` head, `#8A6BE0` eyes, `#C367C7` mouth, `#E27BA6` brows, `#3FA9A0` body, `#69C46F` physics). Keep saturation and lightness even, order groups by body region, reuse one color per group, and set `labelTextColor` so the text stays readable on the fill. Adjust later with `set_group_label_color`.
- **Deformer display name (`WarpDeformer` and `RotationDeformer`)**: `<Object>[-Physics]-<Action>[-<Index>]`
  - Omit `-Physics` on structural deformers and omit `-<Index>` on single deformers (for example `Skirt-HorizontalSway`, `Face-TurnXY`, `Head-RollZ`, `Body-TurnXY`, `BackHair-Physics-HorizontalSway-1`).
- **Locale consistency**: Match `<Object>`, the physics tag, and `<Action>` to the user's language and the active Cubism Editor UI locale (inspect built-in parameter display names in `turboism.parameters.structure.read` or built-in presets in `turboism.physics.presets`) while keeping the single hyphen (`-`) separator.

## 4. End-to-End Turboism MCP Workflow

Read `turboism://active/document` for identity. Use `?view=full` only for complete snapshots.
Query `turboism://active/model/overview?contains=Eye&page=1&pageSize=10` for matching IDs or names.
Use the same fields for `clip-masks`, `parameters` and `turboism.authoring.spatial_summary.read`.
Follow `pagination.nextPage` until it disappears. Restart after edits.
For targeted PSD previews, use `dryRun:true` with `contains` and `page`. Omit `layerOffset`.
Review all selected PSDs before applying changes. Preview filters never restrict writes.

### Calibrate motion to the artwork

Use this section before selecting presets or copying bindings. Keep reference identifiers and source imagery out of reusable guidance.

**Evidence and limits.** Reference rigs use head XY grids, independent roll, additional lip keys near closure and separate physics outputs.
At head Z endpoints of ±30, individual rotation layers reach about 11–13 degrees from rest.
A local rotation excludes parent motion. Always measure the final pose separately.
Approximate interpolation through nested warp grids gives lateral nose-control travel around 21–26% of neutral face-warp width at X endpoints.
This estimate stops before rotation parents and excludes final mesh interpolation. It cannot predict visible nose-tip travel.
The ranges below suggest starting values for new artwork. They describe visible motion unless a row specifies a control.
Prefer measured target poses and approved expression sheets. Never force an existing rig into these ranges.

#### Neutral measurements

1. Disable physics and expressions. Keep both eyes open, gaze centered and lips closed. Record actual defaults separately.
2. Fix crop, zoom and canvas coordinates across all comparisons. Measure skin width W across the neutral cheekbones, excluding ears and hair.
3. Measure H from the neutral brow midpoint to the chin. Measure eye spacing D between socket centers, independent of gaze.
4. Record each eye width E, lid gap G, lip width M, shoulder span S and neck-to-waist length T.
5. Mark the nose, lip center, chin, jaw corners, ear roots, temples and neck pivot. Preserve left and right asymmetry.
6. Compare D/W, E/W, H/W, jaw width/W and lip-to-chin distance/H. Check available side views for depth.
7. Subtract neck-pivot translation before measuring head travel. Remove roll before comparing yaw or pitch.
8. Compute horizontal travel as `(poseX - neutralX - pivotDeltaX) / W`. Use H for vertical travel.
9. Measure the composed result once. Correct the residual on child deformers. Never repeat the full displacement on every parent.

Use actual geometry across childlike, youthful, mature, masculine, feminine and stylized designs.
Never infer movement, body features or physics from age or gender. Choose each feature independently.

| Visible proportions | Nose travel at X ±30 | Far eye width relative to its own neutral width | Shape adjustment |
|---|---:|---:|---|
| Chibi, very large eyes, minimal lower face | 8–14% W | 85–98% | Keep iris clearance. Preserve the round chin and short mouth gap. |
| Broad cheeks, short jaw, large eyes | 12–18% W | 78–92% | Turn the cheek around the socket. Preserve cheek fullness. |
| Intermediate proportions | 15–22% W | 70–88% | Balance brow, nose and lip curvature. |
| Long lower face or strong facial projection | 18–25% W | 65–85% | Separate bridge and tip. Preserve jaw corners and chin length. |
| Muzzle, beak or other nonhuman structure | Derive from profile | Check actual occlusion | Split cranium, muzzle base, tip and jaw. Use the actual hinge. |

Interpolate between rows. Large eyes and a projecting nose can require different rows.
Use the lower travel bound when large eyes leave little skin between the outer lids and temples.
Use the upper bound only when the profile and side clearance support it.
For a short lower face, reduce jaw drop and chin travel before changing mouth width.
For a long lower face, preserve the lip-to-chin distance through pitch. Keep a broad jaw broad.
If the character lacks a nose, track the center of the front facial plane instead.
Replace missing landmarks with anatomical equivalents. Skip any ratio with a missing or zero denominator.
For a muzzle with known depth P, estimate extra lateral tip travel as `P × sin(yaw)` relative to its base.
Use the visible yaw angle from the design. Without depth evidence, test a small turn and inspect the silhouette first.
For flat masks or mechanical heads, preserve rigid edges. Use hinges, occlusion or alternate views where the design requires them.

#### Head XYZ and screen direction

At X +30, the nose moves screen-right. The screen-right eye approaches the silhouette and becomes the far eye.
At X -30, reverse screen directions. Preserve asymmetric hair, scars and accessories. Keep anatomical L/R IDs unchanged.

| Landmark | X -30 | X +30 |
|---|---|---|
| Nose tip | Left by the selected travel A | Right by A |
| Eye midpoint | Left by 65–90% of A | Right by 65–90% of A |
| Far cheek and eye | Compress left temple and left socket | Compress right temple and right socket |
| Near cheek and eye | Expose right cheek | Expose left cheek |
| Mouth center | Left by 65–90% of A | Right by 65–90% of A |
| Chin center | Left by 40–75% of A | Right by 40–75% of A |
| Ears and rear hair | Lag the face toward screen-right | Lag the face toward screen-left |

For W = 800 px and A = 18% W, start at +144 px for the nose.
At +30, try +108 px at the mouth and +72 px at the chin. Reverse signs at -30.
If a parent already supplies +80 px, add only +64 px at the nose in canvas space.
Convert that residual into the child's local coordinates before editing.

- Keep the near eye around 95–105% of its neutral width. Compress the far lids, iris and lashes together.
- Measure clearance C from the neutral far outer lid to the posed temple along the turn direction.
- Reserve a visible skin margin B from the design. Let R equal the proposed far-eye width divided by E.
- For symmetric eye scaling, limit eye-center travel to `C - B + E × (1 - R) / 2`.
- With C = 80 px, B = 12 px, E = 160 px and R = 0.8, allow 84 px.
- If clearance runs out, adjust the socket and cheek together. Use intentional occlusion for a true profile.
- Recheck both lids after asymmetric scaling. Never move an eye through the facial outline.
- Wrap the brow and mouth corners around the skull. Narrow the far lip half first.
- Bend the jaw contour through temple, cheek and chin. Preserve intentional round or angular silhouettes.
- Let the far ear disappear behind skin where appropriate. Rear layers can lag without moving backward in absolute coordinates.
- At Y +30, lift the nose by 6–14% H and expose the chin underside. Shorten the forehead projection.
- At Y -30, lower the nose by 8–18% H. Show more crown and compress the chin-to-lip gap.
- Keep the nose, philtrum and chin on one curved centerline. Check nostrils, jaw shadow and neck overlap separately.
- At Z ±30, try 10–15 degrees of total roll around the neck. Divide motion between neck and skull.
- Test each half-turn at ±15. Start near half the endpoint travel. Correct abrupt compression and direction reversals.
- Author all nine XY combinations. Correct corners independently after projection. Check both roll signs at diagonal poses.

#### Hair coverage and side volume

Head turns and tilts expose hidden skin first. After every XY, Z and diagonal key, inspect the skull top, the forehead, the near temple and the far hairline.
- **Cover with hair, never with skin**: Do not stretch, repaint or duplicate face or scalp skin to close a gap. Deform the covering pieces instead (`Hair_Front_Warp_XY` bangs over the forehead, `Hair_Side_Warp_XY` locks at the temple, `Hair_Back_Warp_XY` crown cap) while preserving stroke thickness and the drawn silhouette.
- **Forehead and crown margin**: Keep the crown row pinned to the skull and let the lower hair rows follow with a slight lag. At `ParamAngleY -30` (crown exposed) and at `ParamAngleX ±30`, require a visible bangs overlap across the forehead and reject any skin band between the hair root and the scalp line.
- **Compress the hidden side forehead**: The left and right forehead panels that stay behind the bangs or outside the silhouette are never visible, so compress them at the head XY keyframes instead of preserving their shape. Keep the compression inside the covered or off-silhouette region, keep the center forehead, the brow line and any visible skin edge untouched, and free the saved travel for the visible face. Reject keyframes where a compressed panel reappears at `±15` or `±30`, or where the squeeze reaches the temple highlight.
- **Duplicated strands for left-right volume**: To fake hair thickness in profile, duplicate a side lock or inner strand, keep the copy behind the original, and reveal it only on the side pose.
  - Drive the copy with a dedicated `type: "blend_shape"` parameter carrying `opacity` plus a small lateral `transform`, keyed against `ParamAngleX`.
  - Keep the copy fully transparent at `ParamAngleX = 0` so the front view keeps one clean edge; reveal it beyond roughly `±10` degrees with a smaller, slower offset than the visible outer lock.
  - Keep the duplicate in the same deformer branch and mesh topology as its source, then check the overlap seam: no doubled outline, no halo band at intermediate opacity, no hard step when it appears.
  - Skip the duplicate when physics or existing layers already provide the volume at that pose.

#### Eyes, brows and mouth

**Eye modeling guide (Open × Smile, sclera clipping mask, and lash articulation):**
- **Never flatten the whole eye**: Do not wrap the entire eye (lashes, sclera, iris, pupil, catchlights) in one deformer and squash it vertically (`scaleY -> 0`) to close the eye. Keep the iris, pupil, and highlights unflattened in volume so the lids occlude them naturally.
- **Lash anatomy**: Keep upper lashes, corner (side) lashes and lower lashes as separate ArtMeshes. Upper lashes follow the top sclera edge, corner lashes sit on the outer sclera edge, and lower lashes follow the bottom edge.
- **Closure contract**: At `Open = 0`, translate each corner lash inward along the closing arc until the upper lash covers it, then squeeze the sclera (the mask surface only, not the iris) into a single curved line that follows the upper-lash seam and hide it behind that lash. Never leave a corner lash outside the closed seam or a sclera edge protruding past the stroke.
- **Tight lash adjacency**: Throughout the sweep, keep the sclera boundary against the lash inner edge with no more than about `1% G` of clearance. Reject skin gaps between lash and sclera, sclera leaking above the upper lash or below the lower lash, and lashes that detach from the sclera edge at intermediate openings. Recheck at `Open = 1`, `0.7`, `0.3` and `0` for both Smile endpoints.
- **Core bindings**: Bind `ParamEyeLOpen` / `ParamEyeROpen` (`0..1`, default `1`) and `ParamEyeLSmile` / `ParamEyeRSmile` (`0..1`, default `0`) as a coupled `2×2` grid per eye. Bind `ParamEyeBallX` / `ParamEyeBallY` (`-1..1`, default `0`) on a separate eyeball/iris deformer so gaze stays independent of lid closure.
- **Sclera mask**. Clip the iris, pupil, iris shadows and all eye highlights to the sclera ArtMesh (`turboism.authoring.masks.write`). Deform the entire sclera with both lashes throughout Open × Smile. Move both edges and interior vertices together from corner to corner. Add a mid-blink key near Open `0.3` for both Smile endpoints. At zero Open, tuck the entire mask behind the lash seam for every Smile value. Show no sclera or eyeball detail during full closure. Preserve iris volume and lash thickness.
- **Bend, reverse-bend, and translate lashes**: Move and reshape upper lashes, lower lashes, and eyelid creases through **translation, bending, and reverse-bending** while preserving stroke thickness:

| Eye pose (`Open`, `Smile`) | Upper lash & eyelid crease | Lower lash | Sclera (clipping mask) |
|---|---|---|---|
| `(1, 0)` Neutral open | Default upward-convex arch | Default gentle downward curve | Full neutral aperture exposing the iris |
| `(0, 0)` Normal closed | Lower the upper lash and crease into a concave arc (∪) with its midpoint below the corner line | Lift slightly to meet the same arc | Tuck the entire sclera behind the concave seam |
| `(0, 1)` Smiling closed | Lower the upper lash less and form a convex arc (∩) with its midpoint above the corner line | Lift to match the upper arc | Tuck the entire sclera behind the convex seam |
| `(1, 1)` Smiling open | Keep open with a subtle happy arch | Lift upward and **reverse-bend** from a downward cup into a flat or gentle upward smile arc | Push the bottom edge up to match the lifted lower lash, clipping the lower iris naturally |

- Drive a subtle same-side brow drop with EyeOpen on a separate parent warp. Restore the original offset on reopening. Preserve independent brow controls and keep the opposite brow still.
- Test each wink with the opposite eye open. Check Open at `1`, `0.3` and `0` for both Smile endpoints. Hold Open at `0` and sweep Smile through `0.5` with extreme gaze. Reject any visible sclera, iris, pupil, shadow or eye highlight. Check both brows during closure and reopening.
- At `0.3`, target a `20–40% G` gap and shape the lash arc smoothly as it transitions toward reversal, keeping sclera edges strictly inside the lashes.
- Move gaze about `10–20% E` horizontally and `10–20% G` vertically. Limit travel by the painted iris and lid boundaries, and keep catchlights attached through gaze, wink, and yaw.
- **Iris / pupil & catchlight physics (two physics-driven Blend Shape methods)**:
  - **Catchlight physics**: Use 2-stage physics-driven `Blend Shape` parameters to shift eye highlights horizontally (left/right) and vertically (up/down).
  - **Jelly eyes (pupil / iris wobble)**: Use 2-stage physics-driven `Blend Shape` parameters to apply horizontal squash/stretch, vertical squash/stretch, and subtle concave/convex wobble on the iris/pupil ArtMesh.
- **Eyebrows (4 parameters per brow — parent deformer vs. ArtMesh split)**:
  - Bind `ParamBrowLY / RY` (up/down) and `ParamBrowLX / RX` (left/right) on the **brow's parent deformer** for clean, pure **translation** only.
  - Bind `ParamBrowLAngle / RAngle` (angle/tilt) and `ParamBrowLForm / RForm` (deformation) **directly on the eyebrow ArtMesh**; because eyebrows are elongated strips, rotating and bending them concave/convex directly on the mesh expresses emotion cleanly.
  - At brow endpoints `±1`, start with `20–40% G` vertical travel, `5–10% E` horizontal travel, and `5–12` degrees of tilt. Test inner and outer tips against bangs and closed lids.

**Mouth modeling guide (layering, clipping, `3×3` / `5×5` grids, anti-bleed occlusion, and oral perspective):**
- **Layer order and clipping relationships (front to back)**:
  1. **Upper & lower lip lines**: Front-most contour strokes; bend and stretch along the mouth aperture while preserving stroke thickness, bonded to the cavity rim (see Section 0).
  2. **Lip gloss / lip tint / lip highlights**: Track the upper and lower lip curves (clip to the matching lip-cover skin or bind alongside the lip lines) so gloss never detaches or floats over the open cavity.
  3. **Upper & lower lip cover skin**: Sit **in front of** the oral cavity to occlude interior layers; anchor their outer perimeter to the cheek and chin (`dual-track anchoring`) while their inner edge tracks the lip lines.
  4. **Upper teeth, lower teeth, tongue, and cavity shadow**: **Clip all of these strictly to the oral cavity background ArtMesh** (`turboism.authoring.masks.write` / `import_psd`) so interior layers never render outside the cavity mask.
  5. **Oral cavity background (mouth interior)**: Sits behind the upper and lower lip cover skin and serves as the clipping mask for teeth, tongue, and throat shadow.
- **Mouth form curvature**: `ParamMouthForm = -1` is the displeased arc, convex upward (`∩`): lift the seam center above the corner line and draw both corners down. `ParamMouthForm = +1` is the smile arc, concave (`∪`): drop the seam center below the corner line and lift both corners. Never invert these signs, and keep the curvature continuous through the intermediate keys.
- **Lip-line wrap and stretch**: Bond both lip lines to the oral cavity rim so each stroke hugs the aperture edge. As `ParamMouthOpenY` rises, the lines must deform and lengthen with the opening: the upper line rides the upper rim, the lower line rides the lower rim, stroke thickness stays constant while the arc stretches to the new aperture. Never leave a neutral-length line floating across the cavity, and never let the cavity edge separate from the lip stroke.
- **Prevent interior bleed (zero clipping through lip skin)**: Never let the oral cavity background, teeth, or tongue extend beyond the upper/lower lip cover skin onto the cheek or chin. On closed (`ParamMouthOpenY = 0`) and near-closure (`0.01..0.10`) poses, collapse the oral cavity background and tuck teeth and tongue strictly behind the sealed lip seam, and re-verify under `ParamAngleX/Y = ±30`.
- **Keyform grids (`3×3` standard and `5×5` high-precision)**: Couple `ParamMouthForm` (`-1..1`) with `ParamMouthOpenY` (`0..1`) across lip lines, lip cover skin, lip gloss, oral cavity background, upper/lower teeth, and tongue:
  - **`3×3` grid** (`Form ∈ {-1, 0, +1}` × `OpenY ∈ {0.0, 0.5, 1.0}`): Baseline standard for broad compatibility; insert a near-closure key (`0.01..0.10`) if teeth flash or the lip seam pops.
  - **`5×5` grid** (`Form ∈ {-1.0, -0.5, 0.0, +0.5, +1.0}` × `OpenY ∈ {0.0, 0.25, 0.5, 0.75, 1.0}`): High-precision grid for smoother intermediate vowels (`A / I / U / E / O`), subtle micro-openings, and cleaner half-smile/pout transitions.

Use columns for `ParamMouthForm` and rows for `ParamMouthOpenY`. Measure the inner opening against neutral lip width M.

| Open | -1 frown | 0 relaxed | +1 smile |
|---|---|---|---|
| 0 | Seal lips, corners down, arc convex up (`∩`); hide cavity behind lip skin | Seal the neutral seam; collapse cavity | Seal lips, corners up, arc concave (`∪`); hide cavity behind lip skin |
| 0.5 | Narrow arch | Rounded opening (`U`) | Widen corners, expose upper teeth (`I`/`E`) |
| 1 | Deep narrow opening | Drop the jaw, preserve upper anchor (`O`) | Broad opening, retain cheek lift (`A`) |

- **Oral interior perspective (teeth and tongue translation & deformation)**:
  - **Upper teeth**: Anchor to the upper jaw; arch subtly with the upper lip and expose naturally on smile/wide-open poses.
  - **Lower teeth**: Follow the lower jaw drop downward as `ParamMouthOpenY` increases, curving with the lower lip arc and hiding cleanly on narrow/closed poses.
  - **Tongue**: Sit deeper on the oral floor; drop and curve backward as the jaw opens, narrow horizontally on `O`/`U` (`Form <= 0`), and stay strictly inside the oral cavity mask.
  - **Head XY recessed parallax**: On **Yaw (`ParamAngleX ±30`)**, compress the far side of the lips, lip gloss, and dental arch, and give the teeth and tongue **less lateral travel** than the outer lips so the near lip naturally overlaps the far interior. On **Pitch Up (`ParamAngleY +30`)**, expose more of the upper teeth and tuck the tongue lower; on **Pitch Down (`ParamAngleY -30`)**, expose more of the lower teeth and upper tongue surface while tucking the upper teeth behind the upper lip.
- Start near `12–22% M` for the half-open gap and `25–45% M` for full opening.
- Try corner travel of `4–10% M` vertically. Limit jaw drop by chin clearance.
- Check all grid cells (`3×3` or `5×5`), intermediate vowels, and diagonal yaw/pitch extremes (`ParamAngleX/Y = ±30, ParamMouthOpenY = 1.0`).

#### Body, breathing and secondary motion

| Driver | Starting excursion | Attachment and test |
|---|---|---|
| Body X ±10 | Sternum travels 3–7% S laterally | Hold pelvis. Shorten the far shoulder and carry collar, arms and neck. |
| Body Y ±10 | Collar travels 2–5% T vertically | Compress the torso on the downward pose. Keep the waist seam closed. |
| Body Z ±10 | Roll 3–6 degrees | Pivot at the waist. Check opposite head roll and sleeve clearance. |
| Breath 0 to 1 | Lift and expand only the chest (`0.5–1.5% T` lift, `0.5–2% S` width). | Adjust travel to the artwork. Keep the shoulders, neck and hips fixed. |
| Arm swing during breathing | Use `ParamBreath` as the physics input for one shared `type: "blend_shape"` output, such as `ParamArmBreath`. Mirror rotations about the shoulder pivots. Both arms swing inward together and outward together. Keep the timing identical and the rotation signs opposite. | Keep the shoulder pivots fixed relative to the torso. |
| Female chest physics (`Blend Shape`) | Split into **H** (1 stage: left/right horizontal sway) and **V** (2 stages: Stage 1 up/down bounce; Stage 2 inward gathering / outward spread) | Separate inertia from breath. Preserve smooth visual continuity across cleavage, neckline, collar, and torso seams with zero tearing or kinks. |
| Garment physics (`Blend Shape`) | Use `Blend Shape` physics: **3-stage** for light, thin, or long garments (skirts, capes, flowing sleeves, long ribbons); **1-stage** for short or compact garments (short hems, collars, small bows) | Pin roots/seams. Delay tips more than midpoints. Skip rigid regions. |
| Fringe, side locks and back hair | Start with tip travel of 3–8%, 5–12% and 8–18% of each free length | Pin roots. Delay tips more than midpoints. Check both reversals. |

Check units at the final pose. Avoid adding a second breath cycle through physics.
Match displacement along shared edges and taper chest motion to zero at fixed boundaries. Preserve overlap beneath sleeves and straps. Sweep `ParamBreath` from `0` to `1` and back with physics off. Only the chest and its covering layers should move. Enable physics and repeat through body turns and reversals. Reject shoulder lift, gaps, exposed edges or abrupt steps at the neckline, armholes and torso seams.
Use head X/Z for lateral hair motion and Y for vertical response. Add torso inputs only where they improve follow-through.
Use body X/Z for lateral garment inertia and Y for vertical response.
Inspect the target simulation rate. Check playback separately at 60 FPS and 120 FPS.
Run rest, slow sweep, fast reversal, stop and return. Reject clipping, persistent oscillation, root drift and visible discontinuities.

#### Artwork-specific bindings

Inventory visible features, hidden variants, attachment points and available separation before creating parameters.
Classify each as inherited motion, independent control, physics, toggle or missing artwork. Skip absent features.
Keep voluntary motion above passive follow-through. Preserve existing IDs and avoid duplicate drivers.

| Artwork | Primary attachment and control | Secondary check |
|---|---|---|
| Movable ears | Attach to skull. Rotate each ear at its own root. Try 8–18 degrees. | Delay flexible tips. Check hats, hair and independent ear poses. |
| Tail | Attach to pelvis. Start with a 10–25 degree base arc. | Delay middle and tip. Check leg overlap, front/back order and costumes. |
| Wings, horns, antennae | Attach to shoulder or skull. Use the actual hinge. | Keep rigid horns fixed. Add tip lag only to flexible segments. |
| Glasses, jewelry, ribbons | Follow bridge, piercing or knot. | Preserve rigid frames. Swing hanging elements around the anchor. |
| Alternate outfits, detachable garments & accessories (jackets, hairbands, bows, props) | Bind intentional show/hide toggles (`Opacity: 0% <-> 100%`) to dedicated **`Blend Shape`** parameters (`type: "blend_shape"`). Reuse parent body/head drivers for motion. | Switch at extremes. Check masks, seams, and hidden duplicates. |

#### Texture atlas naming and packing

Preserve an existing consistent naming scheme. For new pages use `Atlas-<Region>-<NN>` with stable two-digit indices.
Examples include `Atlas-Face-01`, `Atlas-Hair-01`, `Atlas-Body-01`, `Atlas-Outfit-02` and `Atlas-Extras-01`.
Use `Atlas-Mixed-01` when grouping by region wastes a page. Keep export filenames and runtime references consistent.

Pack by mesh: every ArtMesh is one indivisible item with its own model image and placement. Never merge several meshes into one tile, split one mesh across pages, or scale a mesh's image independently of the mesh. Count items by ArtMesh and confirm every mesh still maps to exactly one page after repacking.
Default to the registered bitmask nesting algorithm (`turboism.atlas.plan` with `policy: "ALGORITHM"` and `algorithmId: "bitmask-nesting"`). It nests concave contours, so narrow pieces can fill gaps between separate regions. Use `SHELF_HEIGHT_DESCENDING` only when the host exposes no polygon layout service or the bitmask run fails, and `EDIT` only for explicit manual placements.

1. Read current placements, target texture limits and the pixel budget. Estimate base RGBA memory as four bytes per pixel.
2. Compare 2048 and 4096 pages first. Consider 8192 only when the target supports its memory and dimensions.
3. Prioritize eyes, mouth, facial lines and thin details. Keep paired features at equal density.
4. Group related assets by region and costume. Place large pieces first. Fill remaining spaces with smaller compatible items.
5. Start with four pixels of item padding and edge margin at final resolution. Increase clearance for mipmap bleed.
6. Compare page count, occupied area, texture switches and detail at delivery zoom. Reject overlap, clipping or missing variants.
7. Use `turboism.atlas.plan` with `ALGORITHM` + `algorithmId: "bitmask-nesting"` for the default pass. Fall back to `SHELF_HEIGHT_DESCENDING`, or to `EDIT` when explicit `pageNames`, `pageSizes` and `placementUpdates` are required.
8. Check supported transforms before repacking. Preserve unsupported rotations or scales through native editing.
9. Verify the plan before applying it. Read back the result and inspect fine lines at full and reduced resolution.

#### Inspect interpolation before accepting motion

Key poses alone cannot establish continuity. Inspect native composites between keys.
Use `turboism.render.interpolation` when the host permits temporary parameter writes. A scan can add an Undo entry.
Read `turboism.render.state` before each scan. Pass its state as `expectedState` and use a new `operationId`.
Require `parametersRestored:true` and `evidence:"READY"`. Stop on uncertain restoration and inspect the receipt.
Refresh state after each scan. Never retry a completed scan automatically.

1. Scan each blink, brow and mouth axis. Check both turn directions.
2. Hold smile and head angle with `fixedParameters`. Inspect sclera leaks, lashes, lip seams and teeth.
3. Use `matrix` for mouth form versus opening, gaze XY, head XY and body XY. Start with five samples per side.
4. Use `path` for diagonal motion. Reverse the secondary range to inspect the opposite diagonal.
5. Check the labeled PNG sheet. K marks a binding key. Read `samples` in row order using `axes`.
6. Review `largestChange` and neighboring cells. Normal movement can cause large pixel changes.
7. Narrow a suspect interval with `uniform` and explicit `from` and `to`. Request individual PNGs for precise inspection.
8. Compare a full composite before editing. Use `changed_pixels` to hide static pixels. Fully hidden objects remain invisible.
9. After corrections, repeat the same scan and inspect neighboring intervals. Report the sampled range and remaining uncertainty.

For a blink during a turn, add the current state and operation identity to this example.

```json
{
  "parameterId": "ParamEyeLOpen",
  "fixedParameters": {"ParamAngleX": 30, "ParamEyeLSmile": 1},
  "sampling": {"mode": "between_keys", "samplesPerInterval": 5, "refine": 2},
  "region": {"mode": "affected_region", "paddingRatio": 0.25},
  "output": ["contact_sheet", "gif"]
}
```

The crop includes visible changes across all samples. Use `full_model` to check static context.
Inspect PNGs even when a client displays only the first GIF frame.
Use separate physics simulation and playback for inertia. Static interpolation does not advance time.

#### Completion record

Report each feature as verified, partial, absent or blocked. Record neutral measurements, chosen ranges and actual endpoint travel.
Include head and body XY grids, separate Z sweeps, eye and brow extremes, all mouth cells and combined stress poses.
Add skull-top and forehead coverage, corner-lash tuck and sclera-to-lash adjacency at every opening step, and each duplicated-strand reveal.
Verify opposite head and body turns, a smiling blink, open mouth on diagonals, breath peaks and optional toggles.
Check geometry, neutral restoration, physics settling and atlas coverage. Mark visual checks pending when renders are unavailable.

### Optional reference model

1. Confirm the active source with `turboism.documents.read`. Keep this MCP session open.
2. Ask before exporting a persistent local template with `turboism.templates.create` for native rig transfer.
3. Pin the source with `turboism.documents.set_reference({documentId,modelId,snapshotId})` before PSD import. Keep `referenceId`.
4. Import the PSD with a one-use grant and a fresh `documentSnapshotId`. Rediscover the target IDs.
5. Poll `turboism.documents.wait_ready({documentId,modelId})` with a bounded timeout. Never retry import to check readiness.
6. Read `turboism.reference.analyze({referenceId})` without switching tabs. Compare the active target with `turboism.reference.compare`.
7. Review ambiguous matches manually. Use `transfer_parameters` for missing definitions and `transfer_deformers` for individual target fits.
8. Alternatively, preview the source template with `turboism.templates.preview`. Use `turboism.reference.transfer_rigging` only with explicit mesh pairs.
9. Obtain a fresh target snapshot before each transfer. Verify the active model after each edit.
10. Save the target separately. Release the reference with `turboism.documents.clear_reference({referenceId})` after verification.

For live source details, use `turboism.documents.activate` on Cubism 5.3. Refresh the inventory after each switch.
A reference snapshot does not track manual edits. MCP write protection ends when the session releases its reference.

### Target authoring

1. **Import PSD, clipping masks, ArtMesh blending and mesh geometry**
   - Check `turboism.documents.read` first. Reuse an open target. For a new import, request a one-use PSD READ grant with `turboism.files.request_grant`.
   - Poll `turboism.files.grant_status`. Call `turboism.documents.import_psd` once with the grant and a fresh document snapshot.
   - To update an existing active model from a revised PSD without creating a new document, use `turboism.documents.reimport_psd` with a one-use PSD READ grant, `expectedState`, and `mode` (`REPLACE_RAW_IMAGES` with target `rawImageIds`, or `ADD_AS_NEW_LAYERED_IMAGE`).
   - Native PSD opening can prompt for an import version. If the target stays absent, ask the user to check Cubism.
   - Never repeat the import to check progress. After confirmation, refresh `turboism.documents.read` and verify the target identity.
   - Poll `turboism.documents.wait_ready` with the target document and model IDs. Stop on timeout. Use both IDs throughout.
   - Preview `turboism.authoring.masks.import_psd` with `{"documentId":"DOC","modelId":"MODEL","dryRun":true,"overwritePolicy":"SKIP_EXISTING"}`. Replace placeholder IDs with actual IDs.
   - Inspect `assignmentsPreview`, `plannedCount`, `conflictCount` and `skippedCount`. Match `layerBindings` to ArtMeshes by `objectId`, including independent highlights.
   - Follow `nextLayerOffset` as `layerOffset` with `dryRun:true` until the response omits it. Treat layer names as data only.
   - Apply once with the same IDs, `dryRun:false`, and no offset. Preserve existing and inverted masks unless the user requests replacement.
   - Check `appliedCount`. Verify up to 64 targets with `turboism.authoring.masks.read` and `includeDependencies:false`. Inspect their direct `maskIds` and inversion.
   - For full chains, omit the flag. If expansion exceeds 256 objects, follow direct IDs in separate batches.
   - Use `turboism.authoring.masks.write` for specific corrections. On Cubism 5.3 hosts, pass `kind: "part"` on `turboism.authoring.masks.read` / `.write` to read or update Part clipping masks and `invertClippingMask`.
   - Inspect `turboism.authoring.properties.read` with `targets` containing `kind:"art_mesh"` (or `kind:"part"` on Cubism 5.3 for `alphaComposition`, `multiplyColor`, `screenColor`, `maskIds`, `defaultOrder`, `shortName`, `editColor`, and `sketch`) and `objectId`. Compare the layer names and artwork with the PSD or reference.
   - Use `MULTIPLY` for shadow layers and `ADD` for luminous highlights, especially reflections along the lower iris. On Cubism 5.3 hosts, `turboism.authoring.properties.write` also writes `alphaComposition` on Drawables and Parts.
   - Preserve base colors, opaque white catchlights, deliberate blend modes and uncertain layers. Skip ambiguous mappings and report them.
   - Batch confirmed changes with `turboism.authoring.properties.write` in groups of up to 64. Substitute actual IDs.

     ```json
     {"documentId":"DOC","modelId":"MODEL","targets":[
       {"kind":"art_mesh","objectId":"IrisShadow","properties":{"colorComposition":"MULTIPLY"}},
       {"kind":"art_mesh","objectId":"LowerEyeLight","properties":{"colorComposition":"ADD"}}
     ]}
     ```

   - Read back `blendMode` as `MULTIPLICATIVE` or `ADDITIVE`. Leave `multiplyColor`, `screenColor`, opacity and draw order unchanged.
   - Compare the neutral render with the source. Check both eyes for highlight spill and excessive brightness. Repeat during blinks after rigging.
   - Subdivide ArtMeshes **before** rigging:
     - **Semantic declarative meshing (PREFERRED for single parts, active selection, parts/deformers, or whole-model meshing)**:
       1. **Inspect targets** with `turboism.authoring.meshes.inspect_silhouette`:
          - Single part: pass `artMeshId` (and `includeBodyOverview: true` when you need full-body red-box context).
          - **Currently selected object(s)** ("mesh selected object(s)"): call `inspect_silhouette({})` (omitting `artMeshId` automatically resolves all selected ArtMeshes, Parts, and Deformers in the active Editor selection and returns cropped HD PNGs + per-mesh intrinsic summaries).
          - **All meshes or a Part subtree** ("mesh all meshes"): call `inspect_silhouette({ applyToAll: true, maxImages: 0 })` or `{ partIds: [...] }` to collect intrinsic summaries and starter recipes across the model, then visually inspect focal parts (flowers, irises, ribbons) with `artMeshId` + `includeBodyOverview: true`.
       2. Review the cropped PNG(s) and intrinsic summary JSON (`cropAspectRatio`, `opaqueAreaRatio`, `estimatedPeakCount`, `elongationRatio`, `shapeHint`, `recommendedRecipe`). Never guess raw canvas pixels or triangle indices.
       3. Choose or refine Schema v1 topology primitives in intrinsic space:
          - `concentric_radial`: multi-petal flowers, irises, stars, and badges (`pivot` in Crop UV `[0,1]^2`, ascending `ring_ratios`, `peak_prominence`, alternating outer peaks/valleys).
          - `medial_axis_strip`: tilted ribbons, belts, ahoge, hair strands, and chains (`length_segments`, symmetric `cross_ratios` spanning `[-1, 1]`).
          - `contour_offset_grid`: skirts, sleeves, and cloth panels with notches (`inset_rings`, `poisson_relaxation_iterations`, outward `outer_margin_px` `1.5–2.5 px`).
          - `feature_anchored_patch`: parts with internal creases or focal details (`regions` in Crop UV `[0,1]^2` with `density_multiplier`, plus optional `anchor_polylines`).
       4. Validate first with `turboism.authoring.meshes.apply_declarative` and `dry_run: true`:
          - Single mesh: `{ artMeshId, recipe, dry_run: true }`.
          - Custom multi-mesh batch (one Undo step): `{ items: [{ artMeshId, recipe }, ...], dry_run: true }`.
          - Active selection: `{ useSelection: true, dry_run: true }` (omit `recipe` to auto-derive each selected mesh's semantic primitive from its silhouette, or pass a shared `recipe`).
          - Whole model / Parts: `{ applyToAll: true, dry_run: true }` or `{ partIds: [...], dry_run: true }` (textureless meshes are safely skipped and reported in `results`).
       5. Confirm `quality.passed == true` (zero orphans/flips/overlaps), then commit once with `dry_run: false`. The in-process Java solver runs constrained Delaunay triangulation with concave-valley clipping and commits inside Undoable Editor transactions; unsupported hosts fail closed with `UNAVAILABLE`.
     - **Batch native or low-level custom meshing**: use `turboism.authoring.meshes.auto_mesh` (`preset: "light"|"standard"` for rigid parts; `"heavy"|"deformation"` for facial parts and flowing hair/cloth), or inspect exact affines with `turboism.authoring.meshes.inspect_texture` and place explicit vertices, `constrainedEdges`, `polylines`, and `domainRings` via `turboism.authoring.meshes.replace_geometry`.
2. **Spatial Discovery & Saved User Preferences (1 Call)**:
   - If the workspace or user provides a saved preference profile (for example `.turboism/live2d-preferences/active.json` -> `<profile>/preference.md`, `preference.json`, and 9-grid reference renders extracted via `docs/skills/turboism-live2d-preference-extractor/SKILL.md`), load and adopt its naming conventions, label colors, deformer tree, Bezier grid densities, physics settings, parameter habits, and Head 9-axis targets ahead of generic defaults.
   - Call `turboism.authoring.spatial_summary.read({})` (optional `partIds`, `nameContains`, `includeArtMeshes: true`, `includeBindings: true`) for canvas dimensions, per-part bounding boxes, and active state.
3. **Create Deformer Tree & Reparent in One Batch**:
   - Call `turboism.model_objects.read` first to obtain the current CAS `state` (`{documentId, modelId, historyGeneration, historyRevision}`), then call `turboism.model_objects.write` with `expectedState`, `tempId`, `fitPartIds`, `paddingRatio`, `pivotAnchorX/Y`, and Section 3 display names so the full Section 1 tree and `reparent_part_meshes` execute in one transaction (and can join `turboism.transaction.execute`).
   - Use **`16×16`–`24×24` conversion grids** (`quadTransform: true`) on head, face, features, front/side hair domes, back hair, and neck warps (`6×6`–`10×10` for localized eye/brow/mouth/ear warps).
4. **Parameters, Parameter Groups & Label Colors**:
   - Inspect structure via `turboism.parameters.structure.read({})` or `turboism://active/model/parameters`.
   - Send `{"operations":[{"operation":"help"}]}` alone to inspect batch tools such as `turboism.model_objects.write`, `turboism.parameters.write`, and `turboism.parameter_bindings.write`.
   - Use this template for `turboism.parameters.write` (passing `expectedState` from `turboism.model_objects.read` or `history.read`, and `turboism.parameters.update_definition` for typed definition updates; both are `transactionEligible: true`) to create a group and a parameter together.

     ```json
     {"expectedState":{"documentId":"...","modelId":"...","historyGeneration":1,"historyRevision":0},"operations":[
       {"operation":"create_group","tempId":"RigHead","name":"Head","labelColor":"#697CE4"},
       {"operation":"create","groupId":"RigHead","definition":{"id":"ParamPendant","name":"Pendant","minimumValue":-1,"defaultValue":0,"maximumValue":1}}
     ],"stopOnError":true}
     ```

   - Use the alias only within this batch. Save `results[0].result.groupId` for subsequent calls.
   - Use `definitions` for `create_many`. Creation defaults to `type: "normal"` and `repeat: false`. Specify `type: "blend_shape"` for a blend shape.
   - Inspect each receipt before retrying. A runtime failure can leave earlier writes in place.
   - Use `rename_group`, `delete_group`, `move_to_group`, `set_group_label_color`, `set_parameter_label_text_color`, `combine`, and `uncombine` for further edits.
   - Label colors accept `"default"`/`"none"`, presets (`"red"`, `"orange"`, `"yellow"`, `"green"`, `"blue"`, `"purple"`, `"gray"`), `#RRGGBB[#AA]`, or `{type, preset|hex|red,green,blue,alpha?}`. Batch static appearance (`visible`, `locked`, `culling`, `opacity`, `drawOrder`, `invertedMask`, `colorComposition`, `multiplyColor`, `screenColor`), native `labelColor`, and optional `labelTextColor` via `turboism.authoring.properties.read` / `write`.
   - Create the group in the same batch as its parameters (`create_group` first, then `create` / `create_many` with `groupId`), and confirm with `turboism.parameters.structure.read` that no parameter sits at the root.
   - Author the default VB set (Section 2) inside a `Mouth-VBridger` group, with `JawOpen` / `MouthFunnel` on the mouth grid and the additive channels as `blend_shape`.
   - Assign the gradient `labelColor` per group and check that the folder list reads as one continuous ramp; correct with `set_group_label_color` and `set_parameter_label_text_color`.
   - Manage Eye Blink and Lip Sync effect parameter groups separately from palette folders with `turboism.effect_parameter_groups.read` and `turboism.effect_parameter_groups.apply` (Cubism `5.0.00–5.3.05`).
5. **Fine Facial Rigging & Secondary Blink Polish (Before Head XYZ)**:
   - **Per-eye blink**. Couple `ParamEyeLOpen/ROpen` with `ParamEyeLSmile/RSmile` on each side (`0..1`). Keep gaze separate. Never flatten the whole eye.
      - **Sclera mask**. Clip the iris, pupil, iris shadows and all eye highlights to the sclera ArtMesh (`turboism.authoring.masks.write`). Deform the entire sclera with both lashes throughout Open × Smile. Move both edges and interior vertices together from corner to corner. Add a mid-blink key near Open `0.3` for both Smile endpoints. At zero Open, tuck the entire mask behind the lash seam for every Smile value. Show no sclera or eyeball detail during full closure. Preserve iris volume and lash thickness.
      - At zero Open, place the lash midpoint below the line between eye corners for Smile `0` (∪). Raise it above that line for Smile `1` (∩). Keep both lashes together throughout the transition.
      - **Corner lashes and sclera line**. Keep upper, corner (side) and lower lashes as separate ArtMeshes. At zero Open, tuck each corner lash behind the upper lash and squeeze the sclera (mask surface only) into one curved line along the lash seam. Through the sweep, hold the sclera boundary against the lash inner edge with no skin gap and no white leak.
      - Drive a subtle same-side brow drop with EyeOpen on a separate parent warp. Restore the original offset on reopening. Preserve independent brow controls and keep the opposite brow still.
   - **Optional eye physics (Blend Shape)**: Choose or combine two 2-stage physics-driven `Blend Shape` methods—**catchlight physics** (left/right and up/down highlight shift) and **jelly eyes** (horizontal/vertical pupil/iris squeeze and concave/convex wobble). Recheck full closure.
   - **Eyebrows**: Bind `ParamBrowLY/RY` + `LX/RX` on the brow's parent deformer for pure translation, and bind `ParamBrowLAngle/RAngle` + `LForm/RForm` directly on the eyebrow ArtMesh to rotate and curve (concave/convex) the elongated brow strip.
   - **Mouths**: Clip upper teeth, lower teeth, tongue, and cavity shadow strictly to the oral cavity background, and keep the cavity strictly behind upper/lower lip cover skin so interior layers never bleed onto cheek or chin skin. Author coupled `ParamMouthForm × ParamMouthOpenY` keyforms (`3×3` standard or `5×5` high-precision), track lip gloss with the lip contours, and author recessed 3D oral perspective (teeth/tongue translation and curvature under jaw drop and Head XY). Add near-closure keys (`0.01..0.10`) where teeth flash or seams pop. Keep `ParamMouthForm = -1` convex upward (`∩`) and `+1` concave (`∪`), and bond both lip lines to the cavity rim so they stretch with the opening instead of keeping their neutral length.
6. **Head & Body 9-Axis Keyforms (`keyforms.manage`)**:
   - Batch up to 256 operations in one Undo transaction via `turboism.authoring.keyforms.manage` (`create_points`, lossless `subdivide_warp` to `16×16`–`24×24`, `project_head_3d`, `project_head_volume`, `adjust_warp`, `adjust_mesh`, `adjust_rotation`):
     - **`project_head_3d` (PREFERRED for 9-axis Head XY/XYZ)**: Supply `headReference: {preset: "anime_standard"|"anime_chibi"|"anime_sharp" | referenceId, landmarks: {centerX, faceHalfWidth, eyeY, chinY, neckBaseY?}, yawDeg?: 34, pitchDeg?: 26, rollDeg?: 14}` (load external `.glb`/`.obj` via `files.request_grant` + `turboism.authoring.head3d.load`). Neutralize unused parent `Head_Warp_XY` (`layer: "head_macro", strength: 0`) first. Project each anatomical `layer` (`face`, `features`, `nose`, `ears`, `hair_front`, `hair_side`, `hair_back`, `neck` bound to BOTH `ParamAngleX` & `ParamAngleY`, and `head_rotation` on a dedicated `Head_XY_Rot` separate from `Head_Z_Rot`).
     - **`project_head_volume`**: Ellipsoidal dome fallback for `Body_Warp_XY` (`profile.anchorBottom: 0.7..0.9`) or standalone props.
     - **`adjust_warp` / `adjust_mesh` / `adjust_rotation`**: Default `fromDefault: true` replaces from default; set `fromDefault: false` to stack refinements after `project_head_3d`. Use `units: "relative"` on `WARP_NORMALIZED` children. `taper` takes positive multipliers centered at `1.0` (never deltas around `0`); `sculpt` uses raised-cosine brushes in `[0..1]` bbox space (`u` left..right, `v` top..bottom); `perspective` takes `[-0.75, 0.75]`.
     - **Symmetric mirroring (`turboism.authoring.mirror.*`)**: Use `mirror.inspect` to verify left/right counterparts, `mirror.warp` or `mirror.apply` to mirror symmetric Warp/object keyforms, and `mirror.art_mesh.read` / `mirror.art_mesh.control` for ArtMesh vertex mirroring.
     - **Deform Paths (`turboism.authoring.deform_paths.*`)**: Inspect and author native Deform Paths on ArtMeshes or Warp Deformers (including keyform `coordinates` and curve-driven deformation) with `deform_paths.inspect` and `deform_paths.apply` (`transactionEligible: true`).
     - **ArtPaths (`turboism.art_paths.*`, Cubism 5.1–5.3)**: Read control points, brush/curve settings, clipping masks, and parameter bindings via `turboism.art_paths.read`; author ArtPaths (`create`, `rename`, `set_id`, `edit`, `set_geometry`, `set_brush`, `delete`) via `turboism.art_paths.write` and bind parameters with `target.type: "art_path"` across `parameter_bindings.write`, `authoring.interpolation.*`, `blend_shapes.*`, and `keyforms.*`.
     - **3D Rotation & Auto Facial Motion (`turboism.rotate_3d.*`, `turboism.auto_face.*`)**: Read or apply native 3D Rotation Expression bindings (`5.1.00–5.3.05`) via `turboism.rotate_3d.read` / `.apply`. Check local ONNX model readiness via `turboism.auto_face.status` before generating facial deformers or XY/4-corner motion drafts via `turboism.auto_face.apply` (`5.0.00–5.3.05`, standalone native Undo).
     - **Parameter Controllers (`turboism.parameter_controller.*`, Cubism 5.2–5.3)**: Read or export `.paramctrl3.json` via `turboism.parameter_controller.read`, and upsert, remove, or import Parameter Controllers via `turboism.parameter_controller.apply`.
   - Run `turboism.validation.check` (`checks: ["geometry", "warp", "continuity"]`) and require `local_fold == 0`.
   - After the head XY pass, re-inspect skull-top and forehead coverage with hair visible. Cover exposed skin by deforming the `hair_front` / `hair_side` pieces and by revealing duplicated side locks through their `ParamAngleX`-keyed Blend Shapes. Compress the hidden left/right forehead panels at the keyframes instead of stretching them. Never stretch or duplicate visible skin to close the gap.
7. **Blend Shapes, MotionSync, and target-rate physics (`blend_shapes.*`, `motion_sync.*`, `physics.*`)**
   - Inspect Blend Shapes with `turboism.authoring.blend_shapes.read`, and author physics outputs, detachable garment/accessory toggles, key maintenance (`delete_key`, `unbind`, `move_key`), `drawOrder`, `multiplyColor`, and `screenColor` via `turboism.authoring.blend_shapes.apply` (`type: "blend_shape"`, `transform.wave`, `sculpt`, `opacity`, `weightLimits`):
     - **Garments**: Use **3-stage** Blend Shape physics for light/thin/long garments and **1-stage** for short/compact garments.
     - **Female chest**: Use **H** (horizontal sway) + **2-stage V** (Stage 1 vertical bounce, Stage 2 inward gathering / outward spread) Blend Shapes while keeping garment/skin seams continuous.
     - **Eye physics**: Use 2-stage Blend Shapes for catchlight shift (X/Y) and/or jelly-eye pupil squash & concave/convex wobble.
   - Read or replace MotionSync settings with `turboism.motion_sync.read` and `turboism.motion_sync.apply` (`operation: "replace"`), or run non-dialog WAV baking (`operation: "bake"` with an authorized WAV `audioGrantId`) on Cubism `5.0.00–5.3.05`.
   - Query `turboism.physics.presets({action: "list"})`. Start with one moving segment for short locks or compact garments, and two to three for long hair or flowing garments. Map each output to its moving `vertexIndex`.
   - Set `length > 0` on each moving node. Measure tip travel with `turboism.physics.simulate`. Adjust scale only after checking reversal and settling.
   - Treat `settingFps: 120` as an optional profile. Preserve the target rate, and read the live playback state with `turboism.physics.window`; its transport actions (`play`, `stop`, `toggle_play`, `next`) are rejected with `ERR_UNSUPPORTED_ACTION` on every mapped Cubism 5.0.00–5.3.05 build, so start and stop playback in the Editor.
8. **Composite Pose-Grid Visual QA & Export**:
   - Render verification grids via `turboism.render.pose_grid` (`crop` in output pixels `[0..width-1]`, keep `width * height * poses.length <= 4,194,304`, optional `headReference` overlay). Always inspect tight bilateral eye crops plus composite stress poses (**half-blink `ParamEyeLOpen/ROpen = 0.3`** and **diagonal wide-open mouth `ParamAngleX/Y = ±30` + `ParamMouthOpenY = 1.0`**). Add skull-top and forehead coverage crops at `ParamAngleY = ±30` and `ParamAngleX = ±30`, with each duplicated-strand reveal included.
   - Pack Texture Atlases via `turboism.atlas.read` -> `plan` -> `apply` -> `result`.
   - Export static MOC packages across Cubism `5.0.00–5.3.05` via `turboism.export.moc.plan` (passing `settings.targetFormat`, optional `includePhysics`, `includeUserData`, `includeHitAreas`, `includePose`/`poseGroups`, `expressions`, and `settings.includeArtMeshDisplayInfo`) -> `execute` (produces validated `.moc3`, textures, normalized native `model3.json`, and any requested `.cdi3.json`, `.physics3.json`, `.userdata3.json`, `.pose3.json`, `.exp3.json`, and `HitAreas`).
   - Run file workflows through user-authorized grants from `turboism.files.request_grant` (set `bundleScoped: true` for multi-file embedded exports): open `.cmo3`/`.can3`/`.psd` via `turboism.documents.open`, save via `turboism.documents.save` / `save_as`, and use dedicated `turboism.documents.*` tools (`export_embedded_model`, `export_motion`, `export_physics_settings`, `export_as_template`, `apply_modeling_template`, `csv_import_model_ids`, `csv_import_parameters`, `csv_export_model_ids`, `csv_export_parameters`, `import_scene_from_animation`, `replace_model`, `replace_model_resource`). Continue executing tool calls until the requested milestone is verified.

## 5. Production Guardrails
- **Double-Row Sandwich Line Meshing**: Place two parallel vertex rows hugging both sides of thin dark strokes (eyelashes, lip lines, jawlines); avoid single-row centerlines and sliver triangles.
- **Dual-Track Lip Anchoring**: Lock outer lip-cover skin with a stationary boundary anchor when bending lip lines, and align hidden closed lower-lip arcs to the upper lip.
- **Hair-Covered Skull Rule**: Cover skin exposed by head XY, Z or pitch with deformed hair pieces, never with stretched or duplicated skin. Compress the hidden left/right forehead panels at keyframes while keeping the compression under hair or outside the silhouette. Keep duplicated side locks hidden at neutral and reveal them only through a `ParamAngleX`-keyed Blend Shape.
- **Grouped Parameters & Gradient Labels**: Every parameter lives in a named group and adjacent groups follow one hue ramp. No root-level parameters, no group mixing unrelated prefixes, and no repeated label color inside one branch.
- **Rigid Rotation & Glue Safety**: Use `RotationDeformer` for rigid arcs (keep Extended Interpolation `< 10` points, spacing `>= 0.03`). Always unbind **Glue** before adding or deleting mesh vertices. Keep unique mask combinations `<= 36` (Web/Native) and avoid full-body mask textures.
- **Profile Line Fading & `.exp3.json` Blink Rule**: Fade front chin/nostril lines via `Opacity` as `|ParamAngleX| -> 30`. In `.exp3.json`, always use **`Multiply`** (never positive `Add`) on `ParamEyeLOpen/ROpen` so tracked blinks close completely, and keep `ParamMouthOpenY` and `ParamEyeBallX/Y` at `0`.
