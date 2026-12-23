# VBridger (VB) Parameter Reference

The `turboism://guides/modeling-reference` guide builds the VB set by default; use this manual for the exact IDs, ranges and layering rules. Skip VB only when the user explicitly waives it, and fall back to the standard `3×3` / `3×4` mouth chart (`ParamMouthForm × ParamMouthOpenY`) or Cubism 5 `Blend Shape` vowels in [rigging-craft.md](rigging-craft.md).

## Official VBridger Resources
- [VBridger Official Steam Page & Bundled Manual (`VBridger_Manual`)](https://store.steampowered.com/app/1898830/VBridger/)
- [Official VBridger Tutorial Series (PiPuProductions)](https://www.youtube.com/@PiPuProductions)
- [Official VBridger Tutorial (2024) Pt. 3 — VBridger Mouth](https://www.youtube.com/watch?v=7ZpOy3_E3Zo)

---

## 1. Standard VBridger Parameter Table

Live2D parameter IDs are strictly **case-sensitive**. Keep exact ASCII IDs for automatic tracking recognition, and assign display `name` fields and enclosing parameter groups following the Section 2.3 `<Object>[-Physics]-<Action>[-<Index>]` naming standard.

### Core Mouth & Jaw Parameters

| Parameter ID | Min | Default | Max | Visual Semantics | Recommended Binding Layer |
| :--- | :---: | :---: | :---: | :--- | :--- |
| `ParamMouthOpenY` | `0` | `0` | `1` | Lip vertical opening (`0` closed, `1` open) | Ordinary primary mouth grid (coupled with `ParamMouthForm` / `MouthForm`) |
| `ParamMouthForm` *(or `MouthForm`)* | `-1` | `0` | `1` | `-1` frown/downturned, `0` neutral, `+1` smile | Ordinary primary mouth grid |
| `JawOpen` | `0` | `0` | `1` | Physical lower-jaw drop (lowers lower teeth, chin, and oral cavity independently of lip shape) | Dedicated jaw/chin deformer or primary mouth grid |
| `MouthFunnel` | `0` | `0` | `1` | Forward rounded "O / oo" funnel shape (draws corners inward and rounds lips) | Primary mouth grid or dedicated lip-shape deformer |
| `MouthPressLipOpen` | `-1` | `0` | `1` | `-1` lips pressed/rolled inward, `0` neutral, `+1` lips parted showing teeth | Dedicated lip-roll deformer or `Blend Shape` |
| `MouthPuckerWiden` | `-1` | `0` | `1` | `-1` horizontal lip pucker/contraction, `+1` horizontal stretch/widen | `Blend Shape` (or separate deformer + damped follow-through physics) |
| `MouthX` | `-1` | `0` | `1` | Horizontal mouth shift (`-1` left, `+1` right) | `Blend Shape` or outer mouth translation deformer |
| `MouthShrug` | `0` | `0` | `1` | Upward lip compression / chin shrug tension | `Blend Shape` or outer mouth deformer |
| `CheekPuff` *(or `CheekPuffL` / `CheekPuffR`)* | `0` | `0` | `1` | Outward cheek puff expansion (`+1` full puff with subtle lower-lid lift) | `Blend Shape` on face/cheek mesh |
| `TongueOut` | `0` | `0` | `1` | Tongue extension out of the oral cavity (`0` tucked inside, `1` extended) | Dedicated tongue ArtMesh/deformer (`Opacity` + shape/path) |

### Optional Eye & Brow Extensions
When the user requests full-face VB tracking beyond mouth/cheek channels, pair standard `ParamEyeLOpen/ROpen` (`0..1.5` for eye-wide) and `ParamBrowLY/RY` with optional channels such as `BrowInnerUp` (`0..1`, raises inner brow corners), `EyeSquintL/R` (`0..1`, lower-lid squint), and `CheekSquintL/R` (`0..1`, cheek raise).

---

## 2. Layering Rules & Turboism MCP Authoring Workflow

Avoid binding all VB mouth parameters onto one ordinary Cartesian keyform grid (which causes keyform explosion and corner tearing):

1. **Create Dedicated Parameter Groups**:
   - Call `turboism.parameters.write` (with `expectedState`) to create a matching group folder (e.g., `Mouth-VBridger` or localized equivalent) with optional native `labelColor`, then create each VB parameter with exact ASCII IDs and `type: "normal"` (primary jaw/mouth grid) or `type: "blend_shape"` (additive modifiers: `MouthPuckerWiden`, `MouthX`, `MouthShrug`, `CheekPuff`, optional `MouthPressLipOpen`).
2. **Separate Deformer & Blend Shape Layers**:
   - Keep `JawOpen` driving structural jaw/chin/lower-teeth drop cleanly under `Face_Warp_XY` / `Mouth_Warp_XY`.
   - Keep `ParamMouthOpenY × ParamMouthForm` (and `MouthFunnel` where needed) on the base mouth grid, while layering `MouthPuckerWiden`, `MouthX`, `MouthShrug`, and `CheekPuff` as **`Blend Shape` parameters** via `turboism.authoring.blend_shapes.apply` (configure `weightLimits` if simultaneous mouth shapes over-compress lip corners).
   - Optionally route `MouthX`, `MouthPuckerWiden`, and `CheekPuff` through short-period damped follow-through physics (`turboism.physics.apply`) for smooth tracking transitions.
3. **Preserve Lip Anchoring & Visual QA**:
   - Follow dual-track lip skin anchoring and double-row lip-line meshing from [rigging-craft.md](rigging-craft.md).
   - Validate `local_fold == 0` via `turboism.validation.check`, then inspect tight mouth/face crops in `turboism.render.pose_grid` across `JawOpen = 1`, `MouthFunnel = 1`, `MouthPressLipOpen = ±1`, `MouthPuckerWiden = ±1`, `MouthX = ±1`, `MouthShrug = 1`, `CheekPuff = 1`, `TongueOut = 1`, and combined diagonal head turns (`ParamAngleX/Y = ±30` + `JawOpen = 1`).
