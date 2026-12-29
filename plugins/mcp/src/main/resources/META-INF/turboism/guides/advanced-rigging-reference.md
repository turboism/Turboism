# Live2D Advanced Rigging Reference (Turboism MCP)

Use this reference after the baseline workflow in `turboism://guides/modeling-reference`.
Read `turboism://guides/live2d-concepts` for Cubism object, parameter, file, and SDK definitions.
Read `turboism://guides/face-head-refinement-reference` for face artwork layers, chin-line masks, pose shadows, nose alignment, corner QA, and eye symmetry.
Read `turboism://guides/cubism5-advanced-features` for Glue, Skinning, 3D Rotation Expression, AI generators, and Cubism 5.2/5.3 tool procedures.
Apply these techniques only when the artwork and the requested expression need them.
Keep every connected layer connected. Verify each milestone with `turboism.validation.check` and `turboism.render.pose_grid`.

## 1. Deformer Planning and Editing Rules

### 1.1 Put deformation on deformers

- Build opening, closing, translation, and perspective motion on Warp Deformers.
- Keep ArtMesh keyforms for small local corrections only. Examples include lash closure lines and lip curvature.
- This rule preserves topology when you replace artwork, split variants, or mirror a finished side.
- Before you edit a keyform, list every touching layer. Include shared seams, clipped interiors, glued pairs, and masks.
- Move each touching layer in the same keyform pass, or stretch the bridging layer to absorb the travel.
- Do not leave a gap or an exposed edge between connected layers.

### 1.2 Center parent deformers before mirroring

- Hold `Ctrl` and put the parent Warp Deformer frame anchor on the character centerline.
- Motion Mirroring and horizontal reflection use the parent deformer center axis as the symmetry reference.
- An off-center parent moves mirrored parts away from their match points.
- Verify the axis before you author the first keyform. A later move changes every mirrored shape.

### 1.3 Control child keyforms and containment

- Select `Consider child keyforms` when you add a parent deformer around children with existing motion.
- This option protects child extremes and stops them from crossing the parent frame.
- Pad each parent deformer `6%–15%` beyond its child bounds. In MCP requests, use `paddingRatio: 0.08..0.15`.
- Run `turboism.deformer.validate_containment` (or `turboism.validation.check` with `checks: ["warp", "containment"]`) after each containment change. Resolve every fold (`FOLDED_BILINEAR_CELL`, `DEGENERATE_BILINEAR_CELL`) and child-overflow (`CHILD_OUTSIDE_PARENT_WARP_BOUNDS`) warning; on Cubism 5.3.00+, `turboism.deformer.smart_expand` can expand a parent warp deformer while preserving child positions.

### 1.4 Choose conversion grids and smoothing

- Use `15×20` or `20×18` conversion divisions for large contours. Examples include the head envelope and loose garments.
- Set Bezier editing to `Smooth All` for broad curves. This setting gives soft transitions across interior control points.
- Use `3×3` or `5×5` grids for small parts. Examples include blush, highlights, and small ornaments.
- Increase density only where the shape needs it. Dense grids add per-frame cost.
- Inspect the mesh at full and reduced zoom. Remove sliver triangles and sharp bends before keyform work.

### 1.5 Reuse Texture Atlas pixels

- Duplicate an ArtMesh with `Ctrl+C` and `Ctrl+V` to reuse the same Texture Atlas pixels.
- Apply `Multiply Color` for darker inner layers. Examples include back hair, skirt linings, and garment undersides.
- Apply `Screen Color` for brighter layers. Examples include highlights and translucent trim.
- The duplicate keeps the source UV region. It adds no new atlas pixels.
- Move every `0%` opacity mask or hidden helper mesh to a small corner area.
- Keep the helper visible to selection. Use the smallest area that still gives a stable mesh.
- Verify atlas placement with the mesh-count and page rules in `turboism://guides/modeling-reference`.

## 2. Reversed Mask Patterns

Reversed Masks require Target SDK `SDK 4.0` or later.
A Reversed Mask hides the clipped ArtMesh inside the mask shape.
Enter the mask ArtMesh ID in the target `Clipping ID` field. Select `Reverse mask` on the target.
Verify the mask at neutral, endpoints, and intermediate poses. A mask that works at rest can fail mid-turn.

### 2.1 Erase the chin outline during pitch and yaw

1. Separate `Face_Base` skin and `Face_Line` outline into two ArtMeshes.
2. Copy the skin mesh to `Face_Line`. Keep identical vertex positions.
3. Select both meshes and run `Glue` with `100%` weight. The outline and skin must move together.
4. Create `Chin_Erase_Mask` as a small solid ArtMesh. Place it under a parent Warp Deformer.
5. Set the parent deformer opacity to `0%`. This prevents a sudden mask flash when a keyframe misses opacity.
6. Set the `Clipping ID` of `Face_Line` to `Chin_Erase_Mask`. Select `Reverse mask`.
7. At `ParamAngleY = 0` and `-30`, move the mask away from the chin. Keep the full outline visible.
8. At `ParamAngleY = +30`, move the mask over the chin tip. Hide the line gradually.
9. At `ParamAngleX = ±30`, cover the jaw corner with the same mask. Shape the mask for each direction.
10. Verify the line fade at `±15` and `±30`. Check the neck and cheek boundary.
11. To remove a light edge seam, duplicate `Face_Line` below the shadow as `Face_Line_Underfill`. Disable `Reverse mask` on this copy.
12. Set `Multiply Color` to black. Sample `Screen Color` from the shadow.
13. Check the neutral render against the source artwork. Confirm that the seam is gone.

### 2.2 Move ears between front and back without Draw Order keys

Draw Order keys can flash during interpolation. Avoid them for ear depth changes.

1. Place both ear ArtMeshes above the face skin and outline in Draw Order.
2. Duplicate a bound `Face_Base` ArtMesh as `Ear_Clip_Mask`. Set its opacity to `0%`.
3. Enable `Reverse mask` on both ears. Set their `Clipping ID` to `Ear_Clip_Mask`.
4. At neutral pose, the invisible face mask hides the overlapped ear area. The visible ear reads behind the face.
5. At `ParamAngleX = +30`, push the left edge of `Ear_Clip_Mask` inward. Reveal the near ear in front of the cheek.
6. Mirror the procedure for the opposite turn. Verify the transition at `±10`, `±20`, and `±30`.
7. Check that the ear root does not detach from the skull. Keep the ear scale stable.

### 2.3 Open the mouth without skin color patches

1. Duplicate the skin around the mouth as `Mouth_Muscle_Mask`. Set its opacity to `0%`.
2. Clip the oral cavity, teeth, tongue, and interior shadow to this mask. Enable `Reverse mask`.
3. At closed mouth, the mask hides the oral interior. At open mouth, stretch the mask along the lip line.
4. The mask uses skin artwork. The cavity edge keeps the cheek gradient and shadow color.
5. Verify closed, `0.5`, and fully open states. Check `ParamAngleX/Y = ±30` during speech poses.
6. Confirm that no skin patch crosses the lip line at intermediate openings.

### 2.4 Clip iris overflow with a duplicated sclera

1. Duplicate the sclera ArtMesh above the iris and below the highlights.
2. Set the duplicate `Clipping ID` to the iris, pupil line, and related eye layers. Separate IDs with commas.
3. Enable `Reverse mask`. The duplicate hides iris pixels outside the original sclera shape.
4. Use this method when nested Clipping Masks are unavailable.
5. Verify the sclera edge at extreme gaze. Check `ParamEyeBallX/Y = ±1` and both eye turns.

### 2.5 Reveal brow and lash lines under bangs

1. Duplicate the animated brow and upper lash ArtMeshes. Place the copies above the front hair layer.
2. Set copy opacity to `25%–35%`. Keep the same deformers and parameter bindings as the source.
3. Verify that the line reveal stays subtle at neutral. Check the hair edge at head XY extremes.

## 3. Head XY and Z Refinement

### 3.1 Build the layered head response

- Start from the baseline hierarchy in `turboism://guides/modeling-reference`. Keep the outer `Head_XY` envelope and inner facial groups separate.
- Move the outer envelope first. Define near cheek compression and far jaw expansion.
- Move the inner facial group next. Push features slightly farther toward the turn direction than the face contour. This step creates depth.
- Add slight downward travel at the front and upward travel at the back on yaw. A pure horizontal slide looks flat.
- Check the cheekbone, brow ridge, and jaw corner at `±15` and `±30`.
- Preserve the original round, angular, or nonhuman silhouette. Do not force a human jaw curve on a stylized design.

### 3.2 Reveal the nose bridge line

1. Paint a hidden profile line at the artwork stage. Cover the line with `Nose_Mask` at neutral.
2. Keep only a small nose-tip area visible at `ParamAngleX = 0`.
3. At `ParamAngleX = ±30`, widen `Nose_Mask` and pull `Nose_XY` outward. The line becomes visible along the profile.
4. Cross-check the line against eye spacing and the far cheek. Avoid duplicate nose contours.
5. Verify `±15` and `±30` in both turn directions. Check the nostril line and the cheek shadow.

### 3.3 Separate eye layers for depth

- At `ParamAngleX = ±30`, compress both lids, lashes, and sclera of the far eye toward its own center. Keep iris volume.
- Move `Iris_XY` slightly toward the skull center. Move `Highlight_XY` farther toward the turn direction.
- This opposite travel creates a convex cornea and a recessed pupil.
- Push the top midpoints of upper-lid deformers toward the turn direction at `±15` and `±30`. Keep the lash arc smooth.
- Do not move an eye through the facial outline. Adjust the socket and cheek together when clearance runs out.

### 3.4 Adjust the oral interior under head rotation

- At `ParamMouthOpenY = 1.0` and `ParamAngleX = ±30`, pull the lower jaw, tongue, and lower teeth toward the skull center.
- Keep the upper teeth anchored to the upper jaw. Let the near lip overlap the far interior.
- At `ParamAngleY = +30`, expose more upper teeth and tuck the tongue lower.
- At `ParamAngleY = -30`, expose more lower teeth and upper tongue surface.
- Check every diagonal mouth pose with `turboism.render.pose_grid`. Confirm that no interior layer crosses the lip cover skin.

### 3.5 Add side-hair thickness with duplicate layers

1. Duplicate the left and right side-hair groups with their deformers. Rename the copies as back layers.
2. Move the copies behind the face and body in Draw Order. Set `Multiply Color` to a darker value.
3. At a turn, pull the back copy toward the skull center. The copy reads as the shaded inner side of the hair lock.
4. Keep the root pinned. Check the seam at neutral, half turn, and full turn.
5. Skip the duplicate when existing side layers already cover the silhouette.

### 3.6 Synthesize corners with control

- Use `Ctrl+4` to generate missing diagonal keyforms after both X and Y axes exist.
- On the outer `Head_XY`, inspect diagonal corners after synthesis. Pull the bulged cheek arc toward the sphere center.
- Mirror only the corrected X axis after both corners match the design.
- Inner facial children can keep synthesized corners. The outer envelope already supplies the curved base.
- Recheck `Nose_XY`, back hair, and independent eye highlights. Their depth differs from the face envelope. Inspect each corner manually.
- Check all nine XY poses after each corner edit. Confirm that the facial centerline stays continuous.

## 4. Chest Physics

### 4.1 Plan parameter ranges and deformer layers

- Keep the chest parameter range wider than the travel. Use `-10..10` or `-30..30` with output scale limits. This margin prevents range clipping.
- Split left and right chest layers when the design needs independent motion. Add a separate cleavage shadow layer.
- Use two coupled parameters for one chest group when both sides share a primary motion.
- Put main motion on `Bust_Y1` and delayed wave motion on `Bust_Y2`. Combine them in one Warp Deformer with `Ctrl+4`.
- Put the outer `Bust_Phys_X` deformer around the full travel. Keep every child deformer inside the parent frame.
- Run `turboism.validation.check` (with `checks: ["warp"]`) or `turboism.deformer.validate_containment` after each keyform update.

### 4.2 Preserve volume with squash and stretch

- Treat the chest as a soft volume. Keep the overall area nearly constant during bounce.
- At `Bust_Y1 = -10`, sink the mass and stretch it vertically. Narrow the sides slightly. Keep the upper slope flat.
- At `Bust_Y1 = +10`, lift the base and compress it vertically. Expand the sides slightly. Deepen the cleavage shadow.
- At `Bust_Y2 = +10`, let the lighter front layer lag the main body upward.
- At `Bust_Y2 = -10`, let the lighter front layer droop slightly.
- Keep the phase difference small. Excessive lag makes the layers look detached.
- For X sway, expand the outer chest and compress the inner chest toward the sternum on the move side.
- Mirror `+10` to produce `-10`. Use `Bust_X2` for delayed highlight and tip movement.
- Check the top, bottom, left, and right extremes. Confirm that the total volume stays stable.

### 4.3 Connect chest and arm anatomy

- Add a pectoral connection layer between the armpit and the chest when the design exposes the area.
- Stretch this layer when the arm lifts. Keep the chest body attached to the torso.
- Do not let the chest layer slide as a flat sticker across the torso.
- Verify arm raises, turns, and shoulder shrugs with the connection layer visible.

### 4.4 Separate chest, highlight, and garment layers

- Move chest highlights with a smaller amplitude and a later phase than the skin.
- Keep garment necklines, buttons, and front edges separate from the chest body.
- Move garment layers with a smaller amplitude and a slightly slower phase. Use the bulge brush to simulate fabric lift.
- Check seams at the collar, armholes, and waist. Keep connected edges joined.
- Sweep `ParamBreath` from `0` to `1` and back with physics inactive. Only the chest and its covering layers may move.

### 4.5 Set inputs and pendulum presets

- Use these starting inputs for chest groups. Adjust them to the measured travel and target frame rate.

| Physics group | Input parameter | Mapping | Influence |
| :--- | :--- | :--- | :--- |
| `Bust_X` | `ParamBodyAngleX` | `Position X` | `60%–80%` |
| `Bust_X` | `ParamAngleX` | `Position X` | `30%–50%` |
| `Bust_X` | `ParamBodyAngleZ` | `Angle` | `40%–60%` |
| `Bust_Y` | `ParamBodyAngleY` | `Position X` | `70%–90%` |
| `Bust_Y` | `ParamAngleY` | `Position X` | `30%–40%` |
| `Bust_Y` | `ParamBreath` | `Position X` | Small value for idle motion |

- Keep the total influence at or below `80%–90%` for a soft response. Use `100%` only for a sharp response.
- Use two or three pendulum stages. Tune after simulation with `turboism.physics.simulate`.

| Response profile | Duration | Ease of swinging | Reaction time | Convergence |
| :--- | :--- | :--- | :--- | :--- |
| Elastic and soft | `8–10` | `0.90–0.98` | `0.8–0.9` | `1.0–1.3` |
| Heavy and damped | `8–10` | `0.90–0.98` | `1.1–1.3` | `1.5–1.8` |
| Light and flowing | `8–10` | `0.90–0.98` | `0.5–0.6` | `1.0–1.3` |

- Verify each profile at the target FPS. Check rest, a slow sweep, a fast reversal, and settling.
- Reject persistent oscillation, root drift, and sudden stops.

## 5. Garment, Sleeve, and Accessory Physics

### 5.1 Separate garment parameter groups

- Give each garment item its own parameter group. Do not share shirt and skirt parameters.
- Keep tight underlayers fixed to the body. Add physics only to loose parts.
- Pin fixed points: waistband, collar, shoulder seam, and sleeve root.
- Do not add extra swing to forms that fit the skin closely. Examples include leggings and tight sleeves.

### 5.2 Build three-stage X and Y motion

- Use nested Blend Shape layers or Warp Deformers for loose garments.
- `X1` moves the lower garment side to side.
- `X2` pushes the hem center into a billow. Keep the sides nearly still.
- `X3` lifts the bottom corner slightly on the swing side. Check the corner angle.
- `Y1` lifts and widens the garment middle during body rise. Narrow it during body fall.
- `Y2` lifts the hem outward from the waist.
- `Y3` moves only the outer corners with a short delay.
- Lock the waistband and collar vertices. Keep the root fixed during every stage.
- Keep the outer deformer bounds large enough for all stages. Verify that no child deformer leaves the parent frame.
- Check every stage at rest, peak, and reversal. Confirm that the garment returns to neutral.

### 5.3 Simulate a back lining for hems and sleeves

1. Duplicate the main garment or sleeve ArtMesh as a `..._Back` layer.
2. Remove geometry that does not need a back layer. Move the copy behind the legs or arms in Draw Order.
3. Set `Multiply Color` to a darker lining color.
4. When the front hem rises, pull the back layer down slightly. Keep corner seams aligned.
5. The layer reveals a dark inner face without new texture pixels.
6. Verify neutral, lift, fall, and reversal. Reject visible seam gaps at the corners.

### 5.4 Move diagonal sleeves along their axis

- Push sleeve vertices along the sleeve direction, not the screen horizontal.
- Raise the turn-side corner and lower the opposite corner slightly. Keep sleeve width stable.
- Verify that sleeve length does not collapse at the midpoint. Check both arms raised and lowered.

### 5.5 Use Deform Paths for ribbons and bows

- Lock the knot center with fixed anchors on both sides.
- Place a Deform Path along each ribbon tail. Move path points in a delayed wave.
- Keep the knot shape rigid. Do not pull the knot with the tail.
- Verify each tail independently. Check crossing tails and body overlap.

### 5.6 Select rigid and chain accessories correctly

- Use a Rotation Deformer for hard pendants, gems, and metal ornaments. Warp Deformers bend hard surfaces.
- Use a Warp Deformer for a chain segment. Parent a Rotation Deformer at the pendant end.
- Drive the chain bend and pendant swing with two physics stages. The chain bends. The pendant rotates.
- Optionally, animate highlight opacity on `ParamAngleX/Y` to make gems glint during turns.
- Verify accessory rest, swing, and settle. Check collision with hair, collar, and shoulders.

### 5.7 Build seamless joints with Glue

1. Split upper arm and forearm into two ArtMeshes. Enter manual mesh editing with both selected.
2. Remove overlapping mesh in the elbow area with the lasso tool.
3. Add one continuous grid across the joint while both meshes stay selected. Keep shared vertices aligned.
4. Select the shared points and run `Bind` (`Ctrl+G`).
5. Open the Glue weight brush. Paint red on the forearm side and green on the upper-arm side.
6. Hold `Shift` to paint the opposite color. Adjust brush radius and weight per stroke.
7. Keep a yellow transition band at the joint center. The weight must change smoothly.
8. Verify the elbow at neutral, `45°`, and maximum bend.
9. Unbind Glue before you add or delete vertices. Rebind after the mesh change.

### 5.8 Add arm and finger follow-through

- Create three motion stages: upper arm, forearm, and wrist with fingers.
- Use `Modeling -> Temporary Deform Tool -> Rotation` for the arm stages.
- Put the rotation pivot at the shoulder, elbow, and wrist. Rotate outward and inward.
- Add a small finger spread and curl lag on the wrist stage.
- For a mirrored arm physics group, set the `Body Y` input to `Reflect / Flip` on the copied arm.
- Without this flip, both arms swing to the same side during body bounce.
- Check body up, body down, and turn poses. Confirm that both arms move away together and inward together.

### 5.9 Move off-shoulder garments with an invisible helper

1. Duplicate the full sweater ArtMesh in place. Name it `Sweater_ArmL_GlueHelper`.
2. Set helper opacity to `0%`. Keep the helper mesh identical to the source.
3. Select the original sweater and the helper. Bind only the shoulder vertices on the left side.
4. Put the helper under the left arm Rotation Deformer.
5. Weight the helper strongly at the shoulder edge. Decay the weight toward the chest.
6. When the left arm rotates, the hidden helper pulls the shoulder neckline. The chest and right shoulder stay still.
7. Repeat for the right side with a second helper.
8. Check both arms raised, lowered, and turned. Verify that the neckline follows without a gap.

### 5.10 Full-body torso, hips, and lean layers

- Split body motion into torso, hips, and lean modules.
- Drive `Torso X/Y/Z` from the waist upward. Lock the lower half with copied default shape keys.
- At `Torso Y+`, lift the chest. Let both shoulders sink slightly and move back.
- At `Torso Y-`, let the chest sink. Raise both shoulders slightly.
- Drive `Hips X/Z` from the waist and legs. Raise the heel on the lifted side. Bend the opposite knee slightly.
- Anchor both feet to the floor. Prevent foot drift.
- Add `Lean X/Y/Z` for forward and backward body weight.
- Use `Head_Size` and shoulder perspective when the model leans toward the camera.
- Scale the head and shoulders up slightly on a forward lean. Scale them down on a backward lean.
- Check full-body poses with `turboism.validation.check` and `turboism.render.pose_grid`.

## 6. Facial Micro-Motion and Extended Mouth Parameters

### 6.1 Build jelly-eye motion with staggered stages

- Raise `ParamEyeROpen` maximum to `1.3–1.4` for surprise. Add a `ParamEyeLSmile/RSmile = 0.5` buffer key to avoid half-lidded collapse.
- Use three pendulum stages for the right eye. Copy the eye and mirror it for the left eye. Do not reverse the eyeball X direction.
- Copy the eye physics group. Replace the first output ID from `R` to `L`. Use the editor batch replacement for matching IDs.
- Input `ParamEyeROpen` with `Position` at `70%`. Input `ParamEyeRSmile` with `Position` at `30%`.
- Use `Duration 10`, `Ease 0.9`, `Reaction 0.8`, and `Convergence 1.5` as starting stage values.
- Drive `Highlight X/Y` from `ParamEyeBallX/Y` through a slow stage.
- Use `Highlight 1/2/3` for inward gather, small spin, and breathing scale.
- Use `Bounce 1/2` for iris vertical and horizontal squash. Use `Bounce 2/3` for pupil vertical and horizontal squash with a slight phase lag.
- Drive `EyeSize` with a slow stage. Change default `0.7` to `1.0` for a delayed pupil contraction on surprise.
- Check full closure, wide open, gazes, and wink states at the target FPS.
- Sweep `ParamEyeLOpen = 0` and `ParamEyeROpen = 0` with smile at `0.5` and extreme gaze. Reject any visible sclera, iris, pupil, or highlight.

### 6.2 Author the extended mouth parameter set

- Keep the standard `ParamMouthForm` × `ParamMouthOpenY` base grid.
- Use these parameters for extended mouth and cheek control.

| Parameter ID | Range | Default | Behavior |
| :--- | :--- | :--- | :--- |
| `ParamMouthForm` | `-1..1` | `0` | `-1` frowns. `+1` smiles. |
| `ParamMouthOpenY` | `0..1` | `0` | `0` closes. `1` opens fully. |
| `MouthX` | `-1..1` | `0` | Moves the mouth sideways. Use five open points for interpolation. |
| `JawOpen` | `0..1` | `0` | Drops the lower jaw and lower teeth independently. |
| `MouthFunnel` | `0..1` | `0` | Rounds the lips and pulls corners inward. |
| `MouthPressLipOpen` | `-1..1` | `0` | `-1` presses lips into an M line. `+1` widens the mouth with teeth. |
| `MouthShrug` | `0..1` | `0` | Raises the lip center. Combine with smile for a cat mouth. |
| `MouthPuckerWiden` | `-1..1` | `0` | `-1` narrows the pucker. `+1` widens it. |
| `CheekPuff_L` | `0..1` | `0` | Puffs the left cheek. |
| `CheekPuff_R` | `0..1` | `0` | Puffs the right cheek. |

- Define extended channels as `type: "blend_shape"`.
- Set `Limit Blend Shape Weights` on cavity and lip channels. Keep weights at `100%` while closed. Decay them toward `0%` at full open.
- Clip each Blend Shape target to its parent facial container. Set weight limits before simulation.
- Bind `CheekPuff_L` and `CheekPuff_R` separately. Use `ParamAngleX` weight limits to hide the far cheek puff during side turns.
- Drive both cheek outputs from one `CheekPuff` input in physics.
- Check `ParamMouthOpenY` values `0`, `0.4`, `0.5`, and `1.0`. Check all Blend Shape extremes.
- Verify the lip seam, tooth clipping, and cheek color at each pose.

## 7. Global Follow-Through and Final Polish

### 7.1 Add augmented physics to head and body

- Move the nine-axis head parameters into new `Angle_X/Y/Z_Phys` parameters. Use `Select -> Change`.
- Drive them from `ParamAngleX/Y/Z` with `Angle` inputs at `100%` influence and normalized range `±50`.
- Use a single pendulum with `Duration 10`, `Ease 0.8`, `Reaction 0.4–1.0`, and `Convergence 1.0–1.5`.
- Add `ParamAngleX` as a `Position X` input to `Angle_Z_Phys` for a small tilt on quick turns.
- Bind head and body Z in opposite directions in the runtime mapping or physics input. The upper body tilts one way. The head counters slightly.
- Add vertical gravity response to long hair on `Angle Z`.
- Check head and body turns, reversals, and settle times. Avoid a second breathing cycle.

### 7.2 Build elastic long-hair motion

- Use three or four nested Warp Deformers for long hair `Hair_X1..X4`.
- Use `Temporary Deform Path` to shape the wave across the locks.
- Build `Hair_Y1..Y3` from `ParamAngleY` inputs. On pitch down, spread the hair outward. On pitch up, let it settle.
- Apply three to five point `Ellipse Extended Interpolation` to hair and accessory physics parameters.
- Keep extended interpolation at fewer than `10` points per multi-axis object. Keep key spacing at `0.03` or more.
- Verify roots, tips, midpoints, and reversal at the target FPS. Reject fold artifacts and sudden straight-line segments.

### 7.3 Polish compositing with Cubism 5.3 features

- Enable `Offscreen Drawing` on a Part when its children need one shared opacity, mask, or blend mode.
- Use `Disjoint` Alpha Blend to close 1-pixel seams between line art and fill layers.
- Use `Add (Glow)`, `Overlay`, and `Atop` for highlights and light wrap on masked layers.
- Avoid high-cost blend modes in large animated regions unless the target can pay the GPU cost.
- Inspect the final composite at neutral, extreme poses, and diagonal poses. Check edge flicker and color spill.
- Keep each advanced blend layer inside an `Offscreen Drawing` parent Part when the target requires it.

## 8. Verification Checklist

- Run `turboism.validation.check` with geometry, warp, and continuity checks. Require `local_fold == 0`.
- Render pose grids for head XY diagonals, mouth extremes, eye closure, torso turns, and chest or garment extremes. Verify parameter restoration.
- Inspect intermediate interpolation with `turboism.render.interpolation` for reversed masks, glue seams, and duplicated layers.
- Check every reversed mask at neutral, intermediate, and endpoint poses.
- Check every glued seam after any topology edit. Rebind Glue when vertices change.
- Check every mirrored arm, eye, hair, and garment layer for correct direction and counter-motion.
- Record measured ranges, keyframe values, and pending checks. Report blocked visual checks explicitly.
