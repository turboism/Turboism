# 5.0.00–5.0.06 editor-model ArtPath Alias Backfill Evidence

All 42 ArtPath and spline-curve-point members (33 core/authoring selectors plus 9 brush catalog selectors) exist with identical owners, descriptors, and access flags across all seven Cubism 5.0.x releases. The original gap was an omission in the verification records and manifests.

This round reads the archived JARs only. Cubism was not started.

## Archived JAR identities

Each identity agrees with `ReviewedHostArtifacts.CUBISM_5_0_0x` and `compatibility/cubism/reviewed-releases.json`.

| Version | Size (bytes) | SHA-256 | Selector count |
| --- | --- | --- | --- |
| `5.0.00` | `36091669` | `42ee222a05478f48739bb1fbf7e7bc7350b21004e506e1b555d1d55c584d99cd` | `1308` |
| `5.0.01` | `36099677` | `1aa93b1d9d8da88e8c28de06b680c41a73fc70243307d856d4a2967e6e487a0b` | `1310` |
| `5.0.02` | `36100830` | `39e73c8238acba5270422a6e0f228c66a733177d009c710721381285ab0af072` | `1310` |
| `5.0.03` | `36098490` | `05bc9b872527fed3dc2641ff833b03d86e6fdafbe6faa294eb3d0afcc0f88a66` | `1311` |
| `5.0.04` | `36098501` | `7298c5731525a2bd5ac4e6d5246f1f08603651b0ec37cf5dc3e8ad1802ad8758` | `1311` |
| `5.0.05` | `36644752` | `1225893a466d486415773b0a62ec61a75badb2cb5cb2fce8ae744b0123becec4` | `1311` |
| `5.0.06` | `36677328` | `cbb9d9ecddb9be0252733ece055ecae7d709de5c56647b7226f6c44607e646f2` | `1311` |

## Verification commands

```bash
python3 scripts/materialize_verification_records.py
./gradlew materializeDraftContracts :runtime:generateVerificationSources
for v in 5.0.00 5.0.01 5.0.02 5.0.03 5.0.04 5.0.05 5.0.06; do
  ./gradlew verifyStaticHostSelectors \
    -PturboismStaticVerificationRecord="build/generated/verification/cubism-${v}-editor-model.json" \
    -PturboismHostArtifact="cubism-host-artifacts/${v}/Live2D_Cubism.jar"
done
```

## Backfilled capabilities

- `cubism.editor-model.art-path-inspector.write`
- `cubism.editor-model.art-path.authoring.write`
- `cubism.editor-model.art-path.parameter-bindings.write`
- `cubism.editor-model.art-path.parameter-interpolation.write`

## Backfilled selectors (42)

Every alias starts with `cubism.editor-model.`. No name in the table is obfuscated.

| Alias suffix | owner | member + descriptor | required / forbidden access | classfile result (5.0.00–5.0.06) |
| --- | --- | --- | --- | --- |
| `model-source.all-art-paths` | `com.live2d.cubism.doc.model.CModelSource` | `getAllArtPaths()Ljava/util/List;` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-source.class` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathSource` | `(class)` | `1 / 0` | `VERIFIED_STATIC` |
| `art-path-source.brush-guid` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathSource` | `getBrushGuid()Lcom/live2d/type/CArtPathBrushGuid;` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-source.line-algorithm` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathSource` | `getLineAlgorithm()Lcom/live2d/cubism/doc/model/drawable/artPath/LineAlgorithm;` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-source.default-key-form` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathSource` | `getDefaultKeyForm()Lcom/live2d/cubism/doc/model/drawable/artPath/CArtPathForm;` | `1 / 8` | `VERIFIED_STATIC` |
| `art-path-source.create-undo-for-basic-settings` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathSource` | `createUndoable_forBasicSettings(Ljava/lang/String;)Lcom/live2d/undo/ACUndoable;` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path.class` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPath` | `(class)` | `1 / 0` | `VERIFIED_STATIC` |
| `art-path.current-keyform` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPath` | `getCurrentKeyform()Lcom/live2d/cubism/doc/model/drawable/artPath/CArtPathForm;` | `1 / 8` | `VERIFIED_STATIC` |
| `art-path-form.class` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathForm` | `(class)` | `1 / 0` | `VERIFIED_STATIC` |
| `art-path-form.positions` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathForm` | `getPositions()Lcom/live2d/type/CArrayList;` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-point.class` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint` | `(class)` | `1 / 0` | `VERIFIED_STATIC` |
| `art-path-source.create` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathSource` | `<init>(Lcom/live2d/cubism/doc/model/CModelSource;)V` | `1 / 8` | `VERIFIED_STATIC` |
| `art-path-source.keyforms` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathSource` | `getKeyforms()Lcom/live2d/type/CArrayList;` | `1 / 8` | `VERIFIED_STATIC` |
| `art-path-source.set-brush-guid` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathSource` | `setBrushGuid(Lcom/live2d/type/CArtPathBrushGuid;)V` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-source.set-line-algorithm` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathSource` | `setLineAlgorithm(Lcom/live2d/cubism/doc/model/drawable/artPath/LineAlgorithm;)V` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-source.closed` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathSource` | `isClosed()Z` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-source.set-closed` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathSource` | `setClosed(Z)V` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-brush-guid.create` | `com.live2d.type.CArtPathBrushGuid` | `<init>(Ljava/lang/String;)V` | `1 / 8` | `VERIFIED_STATIC` |
| `art-path-line-algorithm.value-of` | `com.live2d.cubism.doc.model.drawable.artPath.LineAlgorithm` | `valueOf(Ljava/lang/String;)Lcom/live2d/cubism/doc/model/drawable/artPath/LineAlgorithm;` | `9 / 0` | `VERIFIED_STATIC` |
| `art-path-form.create` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathForm` | `<init>(Lcom/live2d/cubism/doc/model/drawable/artPath/CArtPathSource;Lcom/live2d/cubism/doc/model/drawable/artPath/CArtPath;Lcom/live2d/doc/CoordType;)V` | `1 / 8` | `VERIFIED_STATIC` |
| `art-path-form.set-positions` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathForm` | `setPositions(Lcom/live2d/type/CArrayList;)V` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-point.create` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint` | `<init>(Lcom/live2d/type/CDrawableGuid;)V` | `1 / 8` | `VERIFIED_STATIC` |
| `art-path-point.id` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint` | `getCtrlPtId()Lcom/live2d/type/CArtPathPointGuid;` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-point.curve-position` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint` | `getCurvePointPosition()Lcom/live2d/graphics/splineCurve/CSplineCurvePoint;` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-point.width` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint` | `getWidth()F` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-point.set-width` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint` | `setWidth(F)V` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-point.opacity` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint` | `getOpacity()F` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-point.set-opacity` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint` | `setOpacity(F)V` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-point.color` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint` | `getColor()Lcom/live2d/type/CFloatColor;` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-point.corner` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint` | `isCorner()Z` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-point.set-corner` | `com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint` | `setCorner(Z)V` | `17 / 8` | `VERIFIED_STATIC` |
| `spline-curve-point.point` | `com.live2d.graphics.splineCurve.CSplineCurvePoint` | `getPoint()Lcom/live2d/graphics3d/type/GVector2;` | `17 / 8` | `VERIFIED_STATIC` |
| `spline-curve-point.set-point` | `com.live2d.graphics.splineCurve.CSplineCurvePoint` | `setPoint(Lcom/live2d/graphics3d/type/GVector2;)V` | `17 / 8` | `VERIFIED_STATIC` |
| `model-source.art-path-brushes-setting` | `com.live2d.cubism.doc.model.CModelSource` | `getArtPathBrushesSetting()Lcom/live2d/cubism/doc/model/drawable/artPath/Line/CArtPathBrushSetting;` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-brush-setting.class` | `com.live2d.cubism.doc.model.drawable.artPath.Line.CArtPathBrushSetting` | `(class)` | `1 / 0` | `VERIFIED_STATIC` |
| `art-path-brush-setting.brushes` | `com.live2d.cubism.doc.model.drawable.artPath.Line.CArtPathBrushSetting` | `getBrushes()Lcom/live2d/type/CArrayList;` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-brush.class` | `com.live2d.cubism.doc.model.drawable.artPath.Line.CArtPathBrush` | `(class)` | `1 / 0` | `VERIFIED_STATIC` |
| `art-path-brush.guid` | `com.live2d.cubism.doc.model.drawable.artPath.Line.CArtPathBrush` | `getGuid()Lcom/live2d/type/CArtPathBrushGuid;` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-brush.name` | `com.live2d.cubism.doc.model.drawable.artPath.Line.CArtPathBrush` | `getName()Ljava/lang/String;` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-brush.id` | `com.live2d.cubism.doc.model.drawable.artPath.Line.CArtPathBrush` | `getId()Lcom/live2d/cubism/doc/model/id/CArtPathBrushId;` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-brush.drawing-curve-type` | `com.live2d.cubism.doc.model.drawable.artPath.Line.CArtPathBrush` | `getDrawingCurveType()Lcom/live2d/cubism/doc/model/drawable/artPath/CArtPathDrawingCurveType;` | `17 / 8` | `VERIFIED_STATIC` |
| `art-path-brush.width-coefficient` | `com.live2d.cubism.doc.model.drawable.artPath.Line.CArtPathBrush` | `getWidthCoefficient()F` | `17 / 8` | `VERIFIED_STATIC` |

## Summary

- `compatibility/cubism/verification-src/editor-model.json`: added the 4 ArtPath capabilities to `base.capabilityIds` and `base.capabilityConditions`, extended the 42 selector and `mappingId` ranges from `5.1.00-` to `5.0.00-`, and appended the 42 indices to the `5.0.00`, `5.0.01-5.0.02`, `5.0.03-5.0.04`, and `5.0.05-5.0.06` `selectorOrder` lists.
- `compatibility/cubism/draft-src/editor-model-read.json`: extended all 42 ArtPath and spline-curve-point draft alias ranges from `5.1.00-5.3.05` to `5.0.00-5.3.05`.
- `scripts/verification-sources/templates/dev/turboism/mapping/verification/EditorModelVerificationManifest.java`: moved the 4 ArtPath capabilities and 42 aliases from `cubism5_1_00*()` to `cubism5_0_00*()`.
- All 21 materialized `editor-model` records (`5.0.00` through `5.3.05`) pass `./gradlew verifyStaticHostSelectors` with zero failures.

This evidence proves the static member contract only. It does not prove live-host readiness until `cubism5-art-path` runs on live Cubism 5.0.x hosts.
