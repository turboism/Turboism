# Cubism Editor 호환성 — capability 매트릭스

> `scripts/generate_compatibility_matrix.py`로 생성됨. 버전 커버리지 변경 후 다시 생성하세요(`--check`는 `devCheck`에서 강제됨).

검토 데이터에서 생성한, 검토된 Editor 아티팩트별로 허용되는 capability/SDK 표면 뷰.

## capability 그룹 × 검토 버전

범례: ✓ 그룹 내 모든 capability 허용 · ◐ 부분 허용 · ✗ 해당 버전에서 불허. 허용 = 정적 검증 레코드가 그 버전에서 capability를 인정하고, 이를 축소하는 선택자 계약/클래스 핀도 그 버전을 인정함.

| capability 그룹 | 5.0.00 | 5.0.01 | 5.0.02 | 5.0.03 | 5.0.04 | 5.0.05 | 5.0.06 | 5.1.00 | 5.1.01 | 5.1.02 | 5.1.03 | 5.2.00 | 5.2.01 | 5.2.02 | 5.2.03 | 5.3.00 | 5.3.01 | 5.3.02 | 5.3.03 | 5.3.04 | 5.3.05 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|

## 버전 제약이 있는 SDK 표면

`@CubismEditor`가 검토 집합의 진부분 집합으로 해석되는 표면만 나열합니다. 나열되지 않은 SDK API는 모든 검토 버전에서 사용 가능합니다(capability 허용에는 따름).

| API | 종류 | 버전 |
|---|---|---|

## 일부 버전에서만 사용 가능한 Editor 명령

허용 집합이 전체 검토 집합과 다른 명령만 나열합니다. 런타임 게이트는 `EditorCommand#supports`입니다.

| 명령 | 열거형 | 버전 | 성격 | 공식 도입 버전 |
|---|---|---|---|---|

## 확인된 버전 경계

Cubism Editor 자체에 기능이 없는 확인된 호스트 경계. 공식 업데이트 기록 및 검토된 바이트코드로 검증됨.

| 표면 / 식별자 | 미지원 버전 | 공식 도입 버전 | 이유 |
|---|---|---|---|
| `dev.turboism.sdk.cubism.template.ModelTemplateService` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Native Model Template chooser and merge packages (com/live2d/cubism/doc/modeling/ui/template/*) were introduced in Cubism 5.1.00. |
| `cubism.editor-model.template.read` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Native Model Template chooser and directory accessors (com/live2d/cubism/doc/modeling/ui/template/chooser/*) were introduced in Cubism 5.1.00. |
| `cubism.editor-model.template.write` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Native Model Template merge configuration and apply engine (com/live2d/cubism/doc/modeling/ui/template/merge/*) were introduced in Cubism 5.1.00. |
| `dev.turboism.sdk.cubism.model.AlphaComposition` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Alpha composition (blend modes) was introduced in Cubism 5.3. |
| `cubism.host-conflict-polygons.read` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Native host ConflictPolygon drawable interface (com/live2d/cubism/doc/model/drawable/ConflictPolygon/h) was introduced in Cubism 5.3.00. |
| `dev.turboism.sdk.cubism.model.CubismModel#hostConflictPolygons` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Native host ConflictPolygon drawable interface (com/live2d/cubism/doc/model/drawable/ConflictPolygon/h) was introduced in Cubism 5.3.00. |
| `dev.turboism.sdk.cubism.model.DrawableConflictPolygonCount` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Native host ConflictPolygon drawable interface (com/live2d/cubism/doc/model/drawable/ConflictPolygon/h) was introduced in Cubism 5.3.00. |
| `dev.turboism.sdk.cubism.model.HostConflictPolygonReport` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Native host ConflictPolygon drawable interface (com/live2d/cubism/doc/model/drawable/ConflictPolygon/h) was introduced in Cubism 5.3.00. |
| `cubism.host-conflict-polygons.control` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Native host ConflictPolygon cache control (ConflictPolygon/h) and viewport highlight settings (ConflictPolygon/b) were introduced in Cubism 5.3.00. |
| `dev.turboism.sdk.cubism.model.CubismModel#hostConflictPolygonHighlight` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Native host ConflictPolygon viewport highlight settings (com/live2d/cubism/doc/model/drawable/ConflictPolygon/b) were introduced in Cubism 5.3.00. |
| `dev.turboism.sdk.cubism.model.CubismModel#updateHostConflictPolygons` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Native host ConflictPolygon cache refresh (ConflictPolygon/h#updateConflictPolygon) was introduced in Cubism 5.3.00. |
| `dev.turboism.sdk.cubism.model.CubismModel#clearHostConflictPolygons` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Native host ConflictPolygon cache clear (ConflictPolygon/h#clearConflictPolygon) was introduced in Cubism 5.3.00. |
| `dev.turboism.sdk.cubism.model.CubismModel#setHostConflictPolygonHighlight` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Native host ConflictPolygon viewport highlight settings (com/live2d/cubism/doc/model/drawable/ConflictPolygon/b) were introduced in Cubism 5.3.00. |
| `dev.turboism.sdk.cubism.model.HostConflictPolygonQuery` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Native host ConflictPolygon drawable interface (com/live2d/cubism/doc/model/drawable/ConflictPolygon/h) was introduced in Cubism 5.3.00. |
| `dev.turboism.sdk.cubism.model.DrawableConflictPolygonDiagnostic` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Native host ConflictPolygon drawable interface (com/live2d/cubism/doc/model/drawable/ConflictPolygon/h) was introduced in Cubism 5.3.00. |
| `dev.turboism.sdk.cubism.model.HostConflictPolygonDiagnosticReport` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Native host ConflictPolygon drawable interface (com/live2d/cubism/doc/model/drawable/ConflictPolygon/h) was introduced in Cubism 5.3.00. |
| `dev.turboism.sdk.cubism.model.HostConflictPolygonHighlightState` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Native host ConflictPolygon viewport highlight settings (com/live2d/cubism/doc/model/drawable/ConflictPolygon/b) were introduced in Cubism 5.3.00. |
| `dev.turboism.sdk.cubism.command.EditorCreateYureRequest` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | CREATE_YURE and AutoYure authoring classes were introduced in Cubism 5.1.00. |
| `dev.turboism.sdk.cubism.command.EditorParameterGroupSettingRequest` | 5.0.00–5.1.01 | [5.1.02](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | OPEN_PARAMETER_GROUP_SETTING command was introduced in Cubism 5.1.02. |
| `dev.turboism.sdk.cubism.command.EditorDisplayMultiPasteShapeDialogRequest` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | DISPLAY_MULTI_PASTE_SHAPE_DIALOG command and AppSetting flag were introduced in Cubism 5.2.00. |
| `dev.turboism.sdk.cubism.model.Part#maskIds` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Part mask-id access requires the 5.3 inspector schema. |
| `dev.turboism.sdk.cubism.model.Part#alphaComposition` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Alpha composition exists only on Cubism 5.3. |
| `dev.turboism.sdk.cubism.model.Part#setAlphaComposition` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Alpha composition exists only on Cubism 5.3. |
| `dev.turboism.sdk.cubism.model.Part#setOpacity` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Part opacity writes through the inspector are 5.3-only. |
| `dev.turboism.sdk.cubism.core.CoreCapabilities#parameterRepeat` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Core parameterRepeat support is 5.3-only. |
| `cubism.editor-model.part-inspector.write` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | The extended part-inspector write schema (mask/alpha fields) exists only on 5.3. |
| `command:ADJUST_BOUNDING_BOX_ANGLE` | 5.0.00–5.2.02 | [5.2.03](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.03. |
| `command:SELECT_CHILD_ELEMENTS_OF_DEFORMER` | 5.0.00–5.2.02 | [5.2.03](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.03. |
| `command:SHOW_POPUP_HOVERING_OBJECT` | 5.0.00–5.2.02 | [5.2.03](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.03. |
| `command:CHANGE_ALL_MESH_DRAW_ORDER` | 5.0.00–5.2.02 | [5.2.03](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.03. |
| `command:CHANGE_MESH_DRAW_ORDER` | 5.0.00–5.2.02 | [5.2.03](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.03. |
| `command:EXPAND_WARPDEFORMER` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Command is 5.3-only. |
| `command:SETTING_GUIDES_MODELING_ADD_CENTER` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Command is 5.3-only. |
| `command:SHOW_DEFAULT_ZOOM` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Command is 5.3-only. |
| `command:SHOW_FULL_SCENE` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Command is 5.3-only. |
| `command:SWITCH_HIGHTLIGHT_CONFLICT_POLYGON` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Command is 5.3-only. |
| `command:SHOW_LABEL_COPY_DIALOG` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | 5.3 rename of the 5.2 SHOW_SHOW_LABEL_COPY_DIALOG command. |
| `command:MESH_EDIT_RESET` | 5.0.00–5.3.01 | [5.3.02](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Command added in Cubism 5.3.02. |
| `command:OPEN_FAQ_PAGE` | 5.3.00–5.3.05 | — | Command was dropped in Cubism 5.3 (present through 5.2.03). |
| `cubism.editor-model.auto-yure.read` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Package com/live2d/cubism/autoYure contains zero classes in every 5.0.x jar (59 classes in 5.1.00); the auto-sway document model was introduced in 5.1. |
| `cubism.editor-model.auto-yure.write` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Package com/live2d/cubism/doc/model/deformer/autoYure and CAutoYureConfigExtension contain zero classes in every 5.0.x jar; native auto-sway authoring was introduced in 5.1.00. |
| `cubism.editor-model.rotate-3d.read` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Package com/live2d/cubism/doc/model/extension/rotate3d and CRotate3DExtension contain zero classes in every 5.0.x jar; 3D rotation expression was introduced in 5.1.00. |
| `cubism.editor-model.rotate-3d.write` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Package com/live2d/cubism/doc/model/extension/rotate3d and CRotate3DExtension contain zero classes in every 5.0.x jar; 3D rotation expression was introduced in 5.1.00. |
| `cubism.editor-model.parameter-controller.read` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Package com/live2d/cubism/doc/animation/paramCtrl contains zero classes in every 5.0.x and 5.1.x jar; Animation Parameter Controllers were introduced in 5.2.00. |
| `cubism.editor-model.parameter-controller.write` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Package com/live2d/cubism/doc/animation/paramCtrl contains zero classes in every 5.0.x and 5.1.x jar; Animation Parameter Controllers were introduced in 5.2.00. |
| `cubism.editor-model.parameter-controller.timeline` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | IParamCtrlTrackSourceProvider and CMvEffect_ParamCtrlGroups do not exist in 5.0.x or 5.1.x jars; Animation Parameter Controllers and their timeline effect were introduced in 5.2.00. |
| `cubism.editor-model.parameter-controller.group-blend` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | CMvEffect_ParamCtrlGroups.findParamCtrlGroupBlendAttr(ParamCtrlGroup) was introduced in 5.3.00; 5.0.x-5.2.x jars do not expose per-group blend-weight curves. |
| `cubism.integration.edit-api-bridge.dispatch` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | On 5.0.x the com/live2d/cubism/doc/webSocket package is absent entirely (CLASS_MISSING on all WebSocket dispatch selectors); the external-app WebSocket Edit API was introduced in Cubism 5.1.00. |
| `cubism.integration.external-app-settings.edit-toggle` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Package com/live2d/cubism/doc/webSocket contains zero classes in every 5.0.x jar; the external-app settings dialog selectors are CLASS_MISSING on all 5.0.x. |
| `cubism.editor-model.part-opacity.write` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | com/live2d/cubism/doc/model/parts/CPartForm::getOpacity()F / setOpacity(F)V are absent on every 5.0.x/5.1.x/5.2.x jar — part-form opacity accessors were introduced in 5.3. |
| `cubism.geometry.read` | 5.0.00–5.1.03 | — | Core deformer/glue geometry read requires com/live2d/sdk/cubism/core/CubismDeformers and CubismGlues plus CubismModel.getDeformers/getGlues; both classes are absent from Live2DCubismCore.jar on all reviewed 5.0/5.1 builds and first appear in 5.2.00. |
| `dev.turboism.sdk.cubism.model.AutoYure` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Auto sway (Yure) was introduced in Cubism 5.1.00. |
| `dev.turboism.sdk.cubism.model.AutoYureBinding` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Auto sway (Yure) was introduced in Cubism 5.1.00. |
| `dev.turboism.sdk.cubism.model.AutoYureConfig` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Auto sway (Yure) was introduced in Cubism 5.1.00. |
| `dev.turboism.sdk.cubism.model.YureDeformConfig` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Auto sway (Yure) was introduced in Cubism 5.1.00. |
| `dev.turboism.sdk.cubism.model.Drawable#setAlphaComposition` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Alpha composition (blend modes) was introduced in Cubism 5.3.00. |
| `dev.turboism.sdk.cubism.model.Part#setMaskIds` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Part clipping masks (offscreen drawing) were introduced in Cubism 5.3.00. |
| `command:HIDE_OR_RESTORE_PALETTE` | 5.0.00–5.0.02 | [5.0.03](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates5/) | Command added in Cubism 5.0.03 (replacing 5.0.00–5.0.02 CMD_HIDE_PALETTE). |
| `command:HIDE_PALETTE` | 5.0.03–5.3.05 | [5.0.03](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates5/) | Command present in Cubism 5.0.00–5.0.02; replaced by CMD_HIDE_OR_RESTORE_PALETTE in 5.0.03. |
| `command:CHANGE_SYNC_PARAMETER_TO_SAME_MODEL` | 5.0.05–5.3.05 | [5.0.05](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates5/) | Command present in Cubism 5.0.00–5.0.04; replaced by CMD_SYNC_PARAMETERS_ACROSS_TABS in 5.0.05. |
| `command:CHANGE_VISIBLE_GUIDE_IMAGE` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.00. |
| `command:TOOL_MODE_MESH_EDIT_DEFORM_BRUSH` | 5.0.00–5.3.03 | [5.3.04](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Command added in Cubism 5.3.04. |
| `command:IMPORT_SCENE_FROM_ANIMATION` | 5.0.00–5.0.02 | [5.0.03](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates5/) | Command added in Cubism 5.0.03. |
| `command:SYNC_PARAMETERS_ACROSS_TABS` | 5.0.00–5.0.04 | [5.0.05](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates5/) | Command added in Cubism 5.0.05 (replacing 5.0.00–5.0.04 CMD_CHANGE_SYNC_PARAMETER_TO_SAME_MODEL). |
| `command:AUTO_CREATE_DEFORMERS` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Command added in Cubism 5.1.00 (automatic deformer generation). |
| `command:CREATE_YURE` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Command added in Cubism 5.1.00 (Auto Sway / Yure generation). |
| `command:EXPORT_AS_TEMPLATE` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Command added in Cubism 5.1.00 (modeling template enhancements). |
| `command:EXTERNAL_APP_SETTING` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Command added in Cubism 5.1.00 (external application integration). |
| `command:SHOW_ARTMESH_POINT` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Command added in Cubism 5.1.00 (show/hide mesh vertices). |
| `command:SHOW_HOME_DIALOG` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Command added in Cubism 5.1.00 (Home dialog). |
| `command:SHOW_ROTATE3D_SETTING_DIALOG` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Command added in Cubism 5.1.00 (3D rotation expression). |
| `command:OPEN_PARAMETER_GROUP_SETTING` | 5.0.00–5.1.01 | [5.1.02](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Command added in Cubism 5.1.02. |
| `command:DELETE_DEFORMER_ORIGINAL_SHAPE` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.00 (restore original shape support for deformers). |
| `command:DISPLAY_MULTI_PASTE_SHAPE_DIALOG` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.00 (special paste shape dialog). |
| `command:ENABLE_PLAYBACK_CACHE` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.00. |
| `command:PARAM_CONTROLLER_CONVERT_TO_LINE_PARAM_CTRL` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.00 (parameter controllers in animation). |
| `command:PARAM_CONTROLLER_DISPLAY_SETTING_DIALOG` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.00 (parameter controllers in animation). |
| `command:PARAM_CONTROLLER_LINE_PARAM_CTRL_REVERSE_DIRECTION` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.00 (parameter controllers in animation). |
| `command:PARAM_CONTROLLER_PREVIEW_BAKE` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.00 (parameter controllers in animation). |
| `command:PARAM_CONTROLLER_SPLIT_LINE_PARAM_CTRL` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.00 (parameter controllers in animation). |
| `command:PARAM_CTRL_CALC_ORDER_SETTING_DIALOG` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.00 (parameter controllers in animation). |
| `command:PART_PALETTE_CMD_CHANGE_VISIBLE_GUIDE_IMAGE` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.00. |
| `command:SELECT_OBJECT_BY_CURRENT_KEY_VALUE` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.00 (select objects associated with parameter keys). |
| `command:SHOW_PARAM_CONTROLLER_TARGET_TRACKING` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.00 (parameter controllers in animation). |
| `command:SHOW_PARAM_CTRL_MARKER` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.00 (parameter controllers in animation). |
| `command:SWITCH_LOOP_EDITING_SUPPORT` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.00 (loop editing support). |
| `command:UPDATE_DEFORMER_ORIGINAL_SHAPE` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Command added in Cubism 5.2.00 (restore original shape support for deformers). |
| `command:SHOW_SHOW_LABEL_COPY_DIALOG` | 5.3.00–5.3.05 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | 5.0–5.2 command id renamed to SHOW_LABEL_COPY_DIALOG in Cubism 5.3.00. |
| `cubism.editor-model.deformer.auto-create` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Auto-create deformers (autoDeformerCreate) was introduced in Cubism Editor 5.1.00. |
| `dev.turboism.sdk.cubism.model.AutoDeformerSlot` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Auto-create deformers slot taxonomy was introduced in Cubism Editor 5.1.00. |
| `dev.turboism.sdk.cubism.model.AutoCreateDeformersResult` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Auto-create deformers was introduced in Cubism Editor 5.1.00. |
| `dev.turboism.sdk.cubism.model.Deformers#autoCreate` | 5.0.00–5.0.06 | [5.1.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/) | Auto-create deformers was introduced in Cubism Editor 5.1.00. |
| `cubism.editor-model.deformer.original-shape.read` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | CDeformerOriginalShapeExtension and original-shape storage were introduced in Cubism Editor 5.2.00. |
| `cubism.editor-model.deformer.original-shape.write` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | CDeformerOriginalShapeExtension and original-shape operations were introduced in Cubism Editor 5.2.00. |
| `dev.turboism.sdk.cubism.model.Deformer#hasOriginalShape` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Deformer original-shape storage was introduced in Cubism Editor 5.2.00. |
| `dev.turboism.sdk.cubism.model.Deformer#restoreOriginalShape` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Deformer original-shape restore was introduced in Cubism Editor 5.2.00. |
| `dev.turboism.sdk.cubism.model.Deformer#updateOriginalShape` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Deformer original-shape update was introduced in Cubism Editor 5.2.00. |
| `dev.turboism.sdk.cubism.model.Deformer#deleteOriginalShape` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Deformer original-shape deletion was introduced in Cubism Editor 5.2.00. |
| `cubism.editor-model.deformer.smart-expand` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Smart warp deformer expansion was introduced in Cubism Editor 5.3.00. |
| `dev.turboism.sdk.cubism.model.WarpDeformer#smartExpand` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Smart warp deformer expansion was introduced in Cubism Editor 5.3.00. |
| `dev.turboism.sdk.cubism.command.EditorParamControllerDisplaySettingsRequest` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Parameter Controller and its canvas display settings dialog were introduced in Cubism Editor 5.2.00. |
| `dev.turboism.sdk.cubism.model.Part#blendMode` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Part color composition (blend mode) was introduced in Cubism 5.3. |
| `dev.turboism.sdk.cubism.model.Part#setColorComposition` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Part color composition editing was introduced in Cubism 5.3. |
| `dev.turboism.sdk.cubism.model.Part#getParameterBindings` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Offscreen Part parameter keyform binding was introduced in Cubism 5.3. |
| `dev.turboism.sdk.cubism.model.Part#ordinaryKeyformWriteSupport` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Offscreen Part ordinary keyform authoring was introduced in Cubism 5.3. |
| `dev.turboism.sdk.cubism.model.Part#authoringSnapshot` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Offscreen Part stored keyform authoring snapshot was introduced in Cubism 5.3. |
| `dev.turboism.sdk.cubism.model.Part#ordinaryKeyform` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Offscreen Part ordinary keyform lookup was introduced in Cubism 5.3. |
| `dev.turboism.sdk.cubism.model.Part#setOrdinaryKeyformValues` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Offscreen Part ordinary keyform batch editing was introduced in Cubism 5.3. |
| `dev.turboism.sdk.cubism.model.PartAuthoringSnapshot` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Offscreen Part stored keyform authoring snapshot was introduced in Cubism 5.3. |
| `dev.turboism.sdk.cubism.model.PartKeyform` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Offscreen Part ordinary keyform handle was introduced in Cubism 5.3. |
| `dev.turboism.sdk.cubism.model.PartKeyformValues` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Offscreen Part ordinary keyform batch values were introduced in Cubism 5.3. |
| `dev.turboism.sdk.cubism.model.CubismModel#aliases` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Model Alias objects (CAliasSource/CAliasForm) were introduced in Cubism 5.3. |
| `dev.turboism.sdk.cubism.model.Alias` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Model Alias objects (CAliasSource/CAliasForm) were introduced in Cubism 5.3. |
| `dev.turboism.sdk.cubism.model.Aliases` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Model Alias collection access was introduced in Cubism 5.3. |
| `dev.turboism.sdk.cubism.model.AliasId` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Model Alias identity (CAliasId) was introduced in Cubism 5.3. |
| `dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Model Alias stored keyform authoring snapshot was introduced in Cubism 5.3. |
| `dev.turboism.sdk.cubism.model.AliasKeyform` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Model Alias ordinary keyform handle was introduced in Cubism 5.3. |
| `dev.turboism.sdk.cubism.model.AliasKeyformValues` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Model Alias ordinary keyform batch values were introduced in Cubism 5.3. |
| `dev.turboism.sdk.cubism.motionsync.MotionSyncService#owAnalyzedResult` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | OWData_MotionSync#getAnalyzedResult() was introduced in Cubism Editor 5.2.00 (verified across all 21 reviewed Cubism Editor JARs 5.0.00..5.3.05). |
| `dev.turboism.sdk.cubism.motionsync.MotionSyncService.OwAnalyzedFrameSample` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | OWData_MotionSync#getAnalyzedResult() was introduced in Cubism Editor 5.2.00 (verified across all 21 reviewed Cubism Editor JARs 5.0.00..5.3.05). |
| `dev.turboism.sdk.cubism.motionsync.MotionSyncService.OwAnalyzedResult` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | OWData_MotionSync#getAnalyzedResult() was introduced in Cubism Editor 5.2.00 (verified across all 21 reviewed Cubism Editor JARs 5.0.00..5.3.05). |
| `dev.turboism.sdk.cubism.model.AnimationScene#loopMotionEditAssist` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | CSceneSource.getLoopMotionEditAssist() was introduced in Cubism 5.2.00. |
| `dev.turboism.sdk.cubism.model.AnimationScene#setLoopMotionEditAssist` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | CSceneSource.setLoopMotionEditAssist(boolean) was introduced in Cubism 5.2.00. |
| `dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService#mappedPaste` | 5.0.00–5.1.03 | [5.2.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-2/) | Multi-object mapped shape paste (MultiPasteDialog and ModelingUtil_CopyAndPaste Map-based blend paste) was introduced in Cubism Editor 5.2.00. |
| `dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService#constraintPaste` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | Morph-target blend-weight constraint paste (ConstraintPasteDialog and MorphTargetBlendWeightConstraintSet) was introduced in Cubism Editor 5.3.00. |
| `dev.turboism.sdk.cubism.model.AnimationParamCtrlGroupsEffect.Group#blendAttribute` | 5.0.00–5.2.03 | [5.3.00](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/) | CMvEffect_ParamCtrlGroups.findParamCtrlGroupBlendAttr(ParamCtrlGroup) was introduced in Cubism Editor 5.3.00; 5.0.x-5.2.x jars do not expose per-group blend-weight curves. |

## 런타임 허용 핀

검증된 capability를 특정 버전으로 좁히는 선택자 계약과 클래스 핀 테이블(기능은 존재하지만 적응이 미완료이거나 다른 버전에서는 사용 불가).

| 소스 | 심볼 | 버전 |
|---|---|---|
| target-classes/`animation-acceleration.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`animation-baking.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`animation-parameter-bookmark.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`atlas-interactive-render.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`atlas-tile-bbox.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`automesh-funnel.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`automesh-ui.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`clip-mask-dedup.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`clip-mask-picker.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`clip-mask-probe.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`deformer-color.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`edit-drag-responsiveness.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`editor-model-statistics.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`export-clone-bypass.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`export-host-profile.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`export-settings.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`external-app-callback.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`file-chooser-history.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`float-array-parse.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`gl-error-elision.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`host-conflict-polygons.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`host-identity.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`image-archive-reuse.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`incremental-update.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`inspector-property-bypass.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`matrix-scratch.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`memory-leak-mitigation.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`mesh-interpolation.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`mesh-mirror.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`mesh-triangulation-hash.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`mirror-relation.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`mirror-sync.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`model-update-skip.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`modeling-guide.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`motion-import.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`motionsync-presets-ow.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`object-context-menu.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`off-canvas-background.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`optimization-animation-host-names.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`optimization-atlas-host-names.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`optimization-common-host-names.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`optimization-deform-host-names.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`optimization-mesh-host-names.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`optimization-model-host-names.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`optimization-persistence-host-names.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`optimization-render-host-names.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`ow-expression-pose.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`ow-hitarea.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`ow-model-settings.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`ow-motion.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`ow-preview-diagnostics.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`ow-userdata.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`palette-host.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`parameter-point-context-menu.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`parameter-row-repaint.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`parts-tree-custom-object.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`performance-probe.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`physics-acceleration.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`physics-editor.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`physics-open.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`physics-viewer.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`project-lifecycle.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`protected-export.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`psd-pass-through-blend.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`reinit-pair-elision.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`render-pass-traversal.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`scene-table.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`shader-uniform.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`skipped-frame-upload-elision.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`startup-suppression.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`temporary-deform.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`temporary-motion-sync.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`texture-upload-preparation.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`ui-host-readiness.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`uniform-location-lifecycle.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`warp-alt-mirror.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`warp-deform-edit-acceleration.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| target-classes/`warp-position-projection.json` | `TargetClassTable` | 5.0.00–5.3.05 |
| `plugins/mcp/src/main/java/dev/turboism/plugin/mcp/domain/McpDrawableDomain.java` | `SUPPORTED_VERSIONS` | 5.0.00–5.3.05 |
| `plugins/mcp/src/main/java/dev/turboism/plugin/mcp/domain/McpHistoryCommandDomain.java` | `HISTORY_SUPPORTED_VERSIONS` | 5.0.00–5.3.05 |
| `plugins/mcp/src/main/java/dev/turboism/plugin/mcp/domain/McpPsdRoundTripDomain.java` | `SUPPORTED_VERSIONS` | 5.0.00–5.3.05 |
| `plugins/mcp/src/main/java/dev/turboism/plugin/mcp/domain/McpVisualInspectDomain.java` | `GLUE_WEIGHT_SUPPORTED_VERSIONS` | 5.0.00–5.3.05 |

## 버전 단조성 원칙

같은 마이너 라인 안에서 새 패치는 이전 패치의 상위 집합입니다. `5.x.y`에서 허용된 capability와 명령은 `5.x.y'`(`y' > y`)에서도 허용됩니다. 마이너 라인을 넘는 차이(예: `5.2.03`과 `5.3.00`)는 회귀가 아닌 실제 호스트 경계입니다.

## 런타임 capability 조회

플러그인은 버전 문자열로 분기하지 말고 capability를 조회하세요. `CubismFacade`의 각 접근자는 `isAvailable()`이 있는 센티널을 반환하고, `EditorCommand#supports(String)` / `supportedVersions()`가 명령별 집합을 노출하며, 어노테이션이 있는 표면은 호스트가 허용하지 않으면 `CubismEditorApiUnavailableException`으로 실패 차단됩니다.

## 실기 검증 태스크

`validation/cubism-version-matrix/campaign-jobs.json`의 태스크×버전별 최신 FINAL 결과를 capability 영역별로 집계. ✓ 통과 · ◇ 확인된 경계(CAPABILITY_BOUNDARY/ADMISSION_STATIC) · ? 미확인(인프라 재시도, 드리프트, 부적합, 불명 또는 미분류).

| 태스크 | 5.0.00 | 5.0.01 | 5.0.02 | 5.0.03 | 5.0.04 | 5.0.05 | 5.0.06 | 5.1.00 | 5.1.01 | 5.1.02 | 5.1.03 | 5.2.00 | 5.2.01 | 5.2.02 | 5.2.03 | 5.3.00 | 5.3.01 | 5.3.02 | 5.3.03 | 5.3.04 | 5.3.05 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
