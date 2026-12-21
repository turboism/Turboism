# Face and Head Refinement Reference (Turboism MCP)

Use this reference for high-mobility face artwork, head XY refinement, and facial expression polish.
Read `turboism://guides/modeling-reference` for the hierarchy, naming standard, and base calibration workflow.
Read `turboism://guides/advanced-rigging-reference` for Reversed Mask setup, head response, and physics layers.
Read `turboism://guides/live2d-concepts` for parameters, interpolation, and SDK contracts.

This guide covers the face artwork stack, chin-line erasing, pose-driven shadows, nose-bridge alignment, corner correction, high-density mouth grids, and eye symmetry.

## 1. Prepare the Artwork

- Use a high-resolution canvas for large head turns. Start with a height of `6000 px` at `350 dpi` when the artwork supports it.
- Enable a symmetry ruler that aligns with the exact canvas center during drawing and layer splitting.
- Separate the facial layers before you bind deformers. Keep one naming set across the model.
- Overpaint hidden areas generously. Check ear roots, neck top, face edges, and shadow layers at all extremes.

## 2. Face Artwork Layer Stack

Use this order from top to bottom. Adjust names to the project language while keeping one clear role per layer.

| Order | Layer or ArtMesh | Clipping and blend | Purpose and requirement |
| :--- | :--- | :--- | :--- |
| 1 | `Chin_Erase_Mask` | Opacity `0%`. No Clipping Mask. | Feathered circular or elliptical solid shape. `Face_Line` uses its ID as a Reversed Mask. The feather gives the line a soft tapered fade instead of a hard cut. |
| 2 | `Face_Line` | `Clipping ID: Chin_Erase_Mask` with `Reverse mask`. | Face cheek and chin contour lines only. Never merge it with the skin fill. Use an exact copy of the `Face_Base` mesh or bind both sides with Glue. |
| 3 | `Face_Shadow` | `Clipping ID: Face_Base`. Multiply or semi-transparent shadow color. | Paint the side and lower-face shadow with a wide margin outside the face silhouette. The shadow then slides into the face during turns and pitch changes. |
| 4 | `Face_Line_Underfill` | No Reversed Mask. Multiply color black and Screen color sampled from the shadow. | Duplicate of `Face_Line` below the shadow. It fills the light 1-pixel seam that can show when `Face_Shadow` clips to `Face_Base` and `Face_Line` fades out. |
| 5 | `Face_Base` | Skin fill. Serves as the clipping source for blush and shadow layers. | Clean skin base with no black contour lines. |
| 6 | `Ears_L`, `Ears_R`, and `Ear_Clip_Mask` | Ears use a Reversed Mask against a `0%` opacity copy of the face mesh named `Ear_Clip_Mask`. | Overpaint each ear root inward past the face contour line. The hidden face mask and reversed clipping give a smooth near-ear reveal without Draw Order keys. |
| 7 | `Neck_Base` and `Neck_Shadow` | `Neck_Shadow` uses `Clipping ID: Neck_Base` with Multiply. | Keep the neck cast shadow on its own layer. Overpaint the top edge of the neck base upward behind the face so pitch up does not open a gap. |

- Keep `Head_XY` and the inner facial groups separate. The outer envelope controls the skull outline and cheek volume.
- Use `Modeling` hierarchy rules from `turboism://guides/modeling-reference` for the full deformer tree.
- Check every hidden backup mesh for small atlas cost. Keep visible helpers minimal.

## 3. Finish Base Expressions Before Head XY

- Author base blink, brow, and mouth open and close shapes before you push large head XY keys.
- This order lets you test large turns with closed eyes and an open mouth.
- Verify that each provisional expression still holds at `ParamAngleX = ±30`, `ParamAngleY = ±30`, and the four corners.

## 4. Match Skin and Contour Meshes

1. Create a clean symmetric mesh on `Face_Base`.
2. Select all vertices and press `Ctrl+C`.
3. Open manual mesh editing on `Face_Line`. Delete the default points. Press `Ctrl+V`.
4. Keep the pasted topology identical to `Face_Base`.
5. Select matching vertices on both meshes and press `Ctrl+G` to glue them.
6. Duplicate `Face_Line` as `Face_Line_Underfill`. Move the copy below `Face_Shadow`.
7. Disable `Reverse mask` on the copy. Set Multiply Color to black and sample Screen Color from the shadow.

- Check that the two meshes move together at neutral and at every head extreme.
- Verify that the underfill copy does not show a dark outline in the neutral view. Adjust Screen Color to the local shadow tone.

## 5. Shape the Head Contours on X and Y

### 5.1 Yaw on `ParamAngleX = ±30`

- Narrow the near side cheek. Let the near temple pull inward under the bangs.
- Curve the far jaw in a smooth arc around the skull. Add slight fullness at the cheekbone and jaw corner.
- Add a subtle tilt: lower the front and raise the back on yaw. A pure horizontal shift looks flat.
- Check the near eye, far eye, nose, and mouth against the facial centerline.
- Finish one side, then run `Motion Mirroring` to produce the opposite yaw.
- Preserve asymmetric scars, hair, and accessories after the mirror.

### 5.2 Pitch on `ParamAngleY = ±30`

- Do not mirror pitch. Shape the up and down keys separately.
- At `+30`, shorten and round the chin. Compress the crown and lift the jaw line.
- At `-30`, lengthen and point the chin. Expand the forehead and crown. Let the bangs cover more of the brow.
- Check the jaw seam and neck overlap at both ends.

## 6. Erase Chin and Contour Lines by Pose

Use the Reversed Mask setup in `turboism://guides/advanced-rigging-reference` Section 2.1.
Set the `Chin_Erase_Mask` position and shape at each head pose.

| Pose | Mask action | Result |
| :--- | :--- | :--- |
| Neutral `(0, 0)` and pitch down `Y = -30` | Move the mask to the face center. Keep it away from the edge lines. | The chin outline stays complete and sharp. The chin acts as a foreground edge at high contrast. |
| Pitch up `Y = +30` | Pull the mask down over the lowest central chin arc. | The feathered edge tapers the chin tip line like a pen stroke. The chin underside shadow takes over the boundary. |
| Yaw `X = ±30` | Move the mask or a second ear-front mask over the near ear root and jaw seam. Lightly brush the lowest chin turn. | The ear root meets the cheek without a hard seam. Shadows define the jaw edge. |
| Diagonal up `X = ±30, Y = +30` | Widen the mask along the lower jaw line toward the neck. Arch the neck mesh top upward under the chin. | The jaw and neck blend into one underside plane. Check the chin line and neck top for gaps. |

- Keep the mask edge feathered. A hard mask edge creates a visible cut in the line.
- Verify `ParamAngleX` and `ParamAngleY` at `±15` as well as at endpoints.
- Verify that the reversed mask keeps the cheek line at the ear root and neck seam.

## 7. Hand Off Boundaries to Three Shadow Layers

When a contour line fades, a shadow must carry the boundary. A plain skin fill leaves the chin and neck fused.

| Shadow layer | Neutral `(0, 0)` | Pitch up `Y = +30` | Pitch down `Y = -30` | Yaw `X = ±30` |
| :--- | :--- | :--- | :--- | :--- |
| Chin underside shadow, clipped to `Face_Base` | Hide it beyond the bottom face edge or keep a very thin warm rim. | Slide it up into the chin base. It fills the area where the erased chin line fades. | Move it below the face edge and hide it. | Slide it along the far jaw edge to show jaw thickness. |
| Side contour and bang shadow, clipped to `Face_Base` | Keep a narrow band at the temples and a light shadow under the bangs. | Narrow it slightly and move it down. The lifted bangs reduce forehead shadow. | Push the bang shadow down over the forehead and eye socket. This deepens the downward look. | Expand the shadow on the far or near-ear side into the face. Recede the shadow on the turn side. |
| Neck cast shadow, clipped to `Neck_Base` with Multiply | Cover the upper neck with a natural downward arc. | Move the top edge up with the chin. Narrow the shadow and flatten its arc as more neck faces light. | Push the shadow far down the neck and deepen it. | Shift the shadow horizontally with the chin across the neck. At the upper corners, meet the arched neck top cleanly. |

- Key all three shadow layers across neutral, yaw, pitch, and corner poses. Do not leave them fixed.
- For example, at `ParamAngleX = -30`, expand the shadow on the screen-right near-ear side into the face. Recede the opposite side.
- Check the dark-and-light boundary on the face and neck at every extreme.
- Verify that erased lines always reveal a shadow or shape boundary underneath.

## 8. Use the Nose Bridge as an Alignment Anchor

1. Bind the nose before the other facial features.
2. Put the `Nose_XY` Warp Deformer center on the nose bridge apex.
   The lower half of the frame can extend beyond the nose mesh.
3. On yaw, pull a clear angular side-profile bend from the bridge. Keep the lower end of that profile line pointed toward the chin tip.
4. Compress the far side of the nose on pitch and diagonal poses.
5. Align the eyes and mouth to the nose bridge at `±15`, `±30`, and each corner.
6. Check clearance between the nose and the far eye. Use real occlusion only where the profile requires it.

## 9. Correct Synthesized Corners and Closed-Eye Poses

- `Synthesize Corners` adds 2D vectors. It does not supply 3D perspective.
- The outer `Head_XY` often bulges outward at the diagonals after synthesis.
- Switch to Level Edit `3` to move the outer bounding frame. Push the bulged diagonal cheek arcs back toward the sphere center.
- Keep inner child deformers such as `Face_XY`, eye, brow, and mouth groups on their own synthesized corners. The outer envelope already supplies the corner wrap.
- Mirror only the corrected `ParamAngleX` axis to copy the fixed corners to the opposite side.
- Add `3–5` point Ellipse Extended Interpolation on `ParamAngleX`. This removes angular steps in diagonal travel.
- Check the closed-eye corners. Set `ParamEyeLOpen = 0` and `ParamEyeROpen = 0` at all four diagonals.
- Inspect the lash arc, sclera tuck, and iris volume at each corner. Reject twisted eyelids or exposed sclera.

## 10. Use High-Density Mouth Grids for Extreme Head Angles

- Use an `18`-point grid when closed and open mouth shapes need different side perspective.
- Link `Mouth_XY` and `Lower_Jaw_XY` to `ParamAngleX` (`3` keys) × `ParamAngleY` (`3` keys) × `ParamMouthOpenY` (`2` keys: `0` and `1`).
- Calibrate the closed-mouth side view and the open-mouth side view separately.
- Check the closed downturned frown at `ParamAngleX = ±30`, `ParamAngleY = ±30`. Reject stretched or offset mouth corners.
- A full `81`-point grid uses `ParamAngleX` (`3`) × `ParamAngleY` (`3`) × `ParamMouthOpenY` (`3`) × `ParamMouthForm` (`3`). Reserve it for extreme styles where simpler grids fail.
- Prefer Blend Shape mouth layers over a four-axis Cartesian grid. Blend Shapes avoid exponential keyform growth.
- Check diagonal wide-open and closed-frown poses before delivery.

## 11. Mirror and Articulate the Eye Unit

### 11.1 High-Expression Eye Setup

- Extend `ParamEyeLOpen` and `ParamEyeROpen` maximum to `1.3–1.4` for surprise.
  Lift the upper lid, raise the brow slightly, and shrink the pupil at this range.
- Insert a `ParamEyeLSmile` and `ParamEyeRSmile = 0.5` buffer key. It prevents a half-lidded neutral pose.
- Add an eyelid follow layer that moves `5%–10%` with `ParamEyeBallX` and `ParamEyeBallY`.
- Keep the sclera, iris, pupil, and highlights separate from the eyelid follow layer.

### 11.2 Mirror the Finished Eye

1. Finish the right eye first. Include every deformer, mesh, and physics output `R1–R3`.
2. Expand all eye layers. Select them and press `Ctrl+C`, then `Ctrl+V`.
3. Right-click the copy and choose `Reflect`.
4. Flip the `ParamAngleX` sign where the eye deformer follows head motion.
5. Do not flip `ParamEyeBallX` or highlight X direction.
6. Move and align the copy to the left eye socket.
7. Use `Select -> Change` in the Parameter palette to remap the copy to the left-eye parameters.
8. Copy the right-eye physics group in the Physics window.
9. Change the first output `R1` to `L1`. Use the similar-ID batch replacement prompt to update the remaining outputs.
10. Check both eyes at neutral, closed, wide open, wink, and extreme gaze.

- Mirror the sclera clipping mask and lash layers together. Verify that no mask points stay bound to the right eye.
- Recheck the eye inside the head XY corners after the mirror.
- Keep left and right highlight directions consistent with the light source.

## 12. Verification Checklist

- Confirm the face artwork layer order, mask ownership, and opacity values.
- Check `Chin_Erase_Mask` at neutral, pitch up, pitch down, yaw, and both upper corners.
- Check all three shadow layers at every head extreme. Confirm that no faded line exposes a flat skin edge.
- Check `Face_Line_Underfill` for white seams at neutral and turned poses.
- Check ear root coverage and neck top coverage at opposite turns and pitch up.
- Confirm the nose bridge anchor and far-eye clearance at all four corners.
- Check `Synthesize Corners` correction on the outer envelope. Confirm that inner children stay aligned.
- Set both eyes closed at every corner. Reject sclera leaks, twisted lashes, and iris flattening.
- Check the `18`-point mouth grid or the chosen Blend Shape solution at diagonal open and closed-frown poses.
- Confirm that the mirrored left eye uses left parameters, left physics outputs, and correct gaze directions.
- Use `turboism.validation.check` and `turboism.render.pose_grid` after MCP edits. Record pending visual checks.
