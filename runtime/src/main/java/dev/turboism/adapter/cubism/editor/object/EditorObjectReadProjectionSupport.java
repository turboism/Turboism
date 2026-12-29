package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;
import dev.turboism.adapter.cubism.editor.object.composition.EditorCompositionCodec;
import dev.turboism.mapping.verification.selector.EditorArtPathAuthoringSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathBrushCatalogSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathDefaultBrushSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathLineInfoPickSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting;
import dev.turboism.sdk.cubism.model.ArtPathLineAlignment;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickParam;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickResult;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/** Geometry, deformer, clip-mask, brush, and thumbnail projection helpers for {@link EditorObjectReadCore}. */
abstract class EditorObjectReadProjectionSupport extends EditorObjectReadSnapshotSupport {

    BatchMeshes batchMeshes(String identity, Object source, Object model) {
        currentGuard.requireCurrent(identity, model);
        return coordinator.sourceBatchMeshIndex(source, BatchMeshes.class, () -> {
            final var snapshot = artMeshSnapshot(identity, source, model);
            return new BatchMeshes(snapshot, projectMeshes(snapshot));
        });
    }

    /**
     * Model.
     *
     * @param model the model
     * @param source the source
     * @param identity the identity
     * @return the art path refs
     */
    public List<ArtPathRef> artPathRefs(final String identity, final Object source, final Object model) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.artPathRefs != null) {
            currentGuard.requireCurrent(identity, model);
            return scope.artPathRefs;
        }
        final List<?> sources = artPathSnapshot(identity, source, model).sources();
        final ArrayList<ArtPathRef> values = new ArrayList<>(sources.size());
        final java.util.HashSet<String> ids = new java.util.HashSet<>();
        for (Object artPathSource : sources) {
            final String id = objectId(artPathSource);
            if (!ids.add(id)) throw unavailable("Editor ArtPath identifiers are not unique.");
            values.add(new ArtPathRef(id, artPathSource));
        }
        final List<ArtPathRef> projected = List.copyOf(values);
        if (scope != null) {
            scope.artPathRefs = projected;
        }
        return projected;
    }

    /**
     * Current art mesh.
     *
     * @param identity the identity
     * @param expected the expected
     * @param modelSource the model source
     * @param model the model
     * @return the current art mesh
     */
    public ObjectRef currentArtMesh(
            final String identity, final Object modelSource, final Object model, final ObjectRef expected) {
        // Liveness needs the complete source/instance bijection, but not the IDs of
        // unrelated objects. Duplicate IDs on a different source cannot make this
        // handle ambiguous because matching is by source and instance identity. The
        // full artMeshes projection still enforces global ID uniqueness.
        final ArtMeshSnapshot snapshot = coordinator != null && coordinator.sourceBatchActive()
                ? batchMeshes(identity, modelSource, model).snapshot()
                : artMeshSnapshot(identity, modelSource, model);
        if (!snapshot.contains(expected.source()) || snapshot.instance(expected.source()) != expected.instance()) {
            throw stale("ArtMesh", expected.id());
        }
        if (!objectId(expected.source()).equals(expected.id())) throw stale("ArtMesh", expected.id());
        return expected;
    }

    /**
     * Current deformer.
     *
     * @param identity the identity
     * @param model the model
     * @param expected the expected
     * @param modelSource the model source
     * @return the current deformer
     */
    public DeformerRef currentDeformer(
            final String identity, final Object modelSource, final Object model, final DeformerRef expected) {
        // As above, validate every binding and kind while resolving only the requested
        // source's ID. The full deformerRefs projection retains global ID uniqueness.
        final DeformerSnapshot snapshot = deformerSnapshot(identity, modelSource, model);
        if (!snapshot.contains(expected.source())
                || snapshot.instance(expected.source()) != expected.instance()
                || snapshot.kind(expected.source()) != expected.kind()
                || !objectId(expected.source()).equals(expected.id())) {
            throw stale("Deformer", expected.id());
        }
        return expected;
    }

    /**
     * Replay deformer source.
     *
     * @param expected the expected
     * @param model the model
     * @param modelSource the model source
     * @param identity the identity
     * @return the replay deformer source
     */
    public Object replayDeformerSource(
            final String identity, final Object modelSource, final Object model, final DeformerRef expected) {
        // Native Undo/Redo may rebuild evaluated instances before listeners run.
        // Authoring membership belongs to the persistent source, not that instance.
        final Object source = deformerSourceById(identity, modelSource, model, new DeformerId(expected.id()));
        if (source != expected.source()) throw stale("Deformer", expected.id());
        return source;
    }

    /**
     * Current glue.
     *
     * @param model the model
     * @param modelSource the model source
     * @param identity the identity
     * @param expected the expected
     * @return the current glue
     */
    public GlueRef currentGlue(
            final String identity, final Object modelSource, final Object model, final GlueRef expected) {
        // Glue has no instance layer, so validate every source type (including duplicate
        // source identities) and resolve only the requested source's ID.
        final GlueSnapshot snapshot = glueSnapshot(identity, modelSource, model);
        if (!snapshot.contains(expected.source())
                || !objectId(expected.source()).equals(expected.id())) {
            throw stale("Glue", expected.id());
        }
        return expected;
    }

    /**
     * Current art path.
     *
     * @param model the model
     * @param expected the expected
     * @param modelSource the model source
     * @param identity the identity
     * @return the current art path
     */
    public ArtPathRef currentArtPath(
            final String identity, final Object modelSource, final Object model, final ArtPathRef expected) {
        final ArtPathSnapshot snapshot = artPathSnapshot(identity, modelSource, model);
        if (!snapshot.contains(expected.source())
                || !objectId(expected.source()).equals(expected.id())) {
            throw stale("ArtPath", expected.id());
        }
        return expected;
    }

    ArtMeshSnapshot artMeshSnapshot(final String identity, final Object source, final Object model) {
        currentGuard.requireCurrent(identity, model);
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.artMeshSnapshot != null) {
            return scope.artMeshSnapshot;
        }
        final List<?> sources =
                list(handles().modelSourceAllArtMeshes().invoke(source), "Editor ArtMesh source collection");
        final List<?> instances =
                list(handles().modelAllArtMeshes().invoke(model), "Editor ArtMesh instance collection");
        // Snapshot-local identity membership avoids a source scan per instance. Do not
        // retain this index across native updates: source/instance bindings can change.
        final IdentityHashMap<Object, Boolean> sourceIdentities = new IdentityHashMap<>();
        for (Object objectSource : sources) sourceIdentities.put(objectSource, Boolean.TRUE);
        final IdentityHashMap<Object, Object> instancesBySource = new IdentityHashMap<>();
        for (Object instance : instances) {
            if (!handles().artMeshClass().isInstance(instance)) {
                throw unavailable("Editor ArtMesh instance type is invalid.");
            }
            final Object objectSource = handles().artMeshSource().invoke(instance);
            if (!sourceIdentities.containsKey(objectSource)
                    || !handles().artMeshSourceClass().isInstance(objectSource)
                    || instancesBySource.put(objectSource, instance) != null) {
                throw unavailable("Editor ArtMesh source/instance binding is invalid.");
            }
        }
        final IdentityHashMap<Object, Boolean> seenSources = new IdentityHashMap<>();
        for (Object objectSource : sources) {
            if (!handles().artMeshSourceClass().isInstance(objectSource)) {
                throw unavailable("Editor ArtMesh source type is invalid.");
            }
            if (!instancesBySource.containsKey(objectSource) || seenSources.put(objectSource, Boolean.TRUE) != null) {
                throw unavailable("Editor ArtMesh source has no active instance.");
            }
        }
        if (instancesBySource.size() != sources.size()) {
            throw unavailable("Editor ArtMesh instance has no source.");
        }
        final ArtMeshSnapshot snapshot = new ArtMeshSnapshot(sources, instancesBySource);
        if (scope != null) {
            scope.artMeshSnapshot = snapshot;
        }
        return snapshot;
    }

    DeformerSnapshot deformerSnapshot(final String identity, final Object source, final Object model) {
        currentGuard.requireCurrent(identity, model);
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.deformerSnapshot != null) {
            return scope.deformerSnapshot;
        }
        final List<?> sources =
                list(handles().modelSourceAllDeformers().invoke(source), "Editor Deformer source collection");
        final List<?> instances =
                list(handles().modelAllDeformers().invoke(model), "Editor Deformer instance collection");
        // Match the ArtMesh projection: build a snapshot-local identity index rather
        // than scanning every source again for every deformer instance. No index survives
        // a native update, so source replacement and stale references still fail closed.
        final IdentityHashMap<Object, Boolean> sourceIdentities = new IdentityHashMap<>();
        for (Object objectSource : sources) sourceIdentities.put(objectSource, Boolean.TRUE);
        final IdentityHashMap<Object, Object> instancesBySource = new IdentityHashMap<>();
        for (Object instance : instances) {
            final Object objectSource = handles().deformerSource().invoke(instance);
            if (!sourceIdentities.containsKey(objectSource) || instancesBySource.put(objectSource, instance) != null) {
                throw unavailable("Editor Deformer source/instance binding is invalid.");
            }
        }
        final IdentityHashMap<Object, Kind> kindsBySource = new IdentityHashMap<>();
        final IdentityHashMap<Object, Boolean> seenSources = new IdentityHashMap<>();
        for (Object objectSource : sources) {
            final Object instance = instancesBySource.get(objectSource);
            if (instance == null || seenSources.put(objectSource, Boolean.TRUE) != null) {
                throw unavailable("Editor Deformer source has no active instance.");
            }
            kindsBySource.put(objectSource, deformerKind(instance, objectSource));
        }
        if (instancesBySource.size() != sources.size()) {
            throw unavailable("Editor Deformer instance has no source.");
        }
        final DeformerSnapshot snapshot = new DeformerSnapshot(sources, instancesBySource, kindsBySource);
        if (scope != null) {
            scope.deformerSnapshot = snapshot;
        }
        return snapshot;
    }

    GlueSnapshot glueSnapshot(final String identity, final Object source, final Object model) {
        currentGuard.requireCurrent(identity, model);
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.glueSnapshot != null) {
            return scope.glueSnapshot;
        }
        final List<?> sources = list(handles().modelSourceAllGlues().invoke(source), "Editor Glue source collection");
        final IdentityHashMap<Object, Boolean> seenSources = new IdentityHashMap<>();
        for (Object glueSource : sources) {
            if (!handles().glueSourceClass().isInstance(glueSource)) {
                throw unavailable("Editor Glue source type is invalid.");
            }
            if (seenSources.put(glueSource, Boolean.TRUE) != null) {
                throw unavailable("Editor Glue identifiers are not unique.");
            }
        }
        final GlueSnapshot snapshot = new GlueSnapshot(sources, seenSources);
        if (scope != null) {
            scope.glueSnapshot = snapshot;
        }
        return snapshot;
    }

    ArtPathSnapshot artPathSnapshot(final String identity, final Object source, final Object model) {
        currentGuard.requireCurrent(identity, model);
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.artPathSnapshot != null) {
            return scope.artPathSnapshot;
        }
        final List<?> sources =
                list(handles().modelSourceAllArtPaths().invoke(source), "Editor ArtPath source collection");
        final IdentityHashMap<Object, Integer> indexBySource = new IdentityHashMap<>();
        for (int index = 0; index < sources.size(); index++) {
            final Object artPathSource = sources.get(index);
            if (!handles().artPathSourceClass().isInstance(artPathSource)) {
                throw unavailable("Editor ArtPath source type is invalid.");
            }
            if (indexBySource.put(artPathSource, index) != null) {
                throw unavailable("Editor ArtPath identifiers are not unique.");
            }
        }
        final ArtPathSnapshot snapshot = new ArtPathSnapshot(sources, indexBySource);
        if (scope != null) {
            scope.artPathSnapshot = snapshot;
        }
        return snapshot;
    }

    /**
     * Art path index.
     *
     * @param identity the identity
     * @param artPathSource the art path source
     * @param modelSource the model source
     * @param model the model
     * @return the art path index
     */
    public int artPathIndex(
            final String identity, final Object modelSource, final Object model, final Object artPathSource) {
        final Integer index = artPathSnapshot(identity, modelSource, model).index(artPathSource);
        if (index != null) {
            return index;
        }
        throw unavailable("Editor ArtPath is outside the active model.");
    }

    /**
     * Art path source.
     *
     * @param artPathSource the art path source
     * @param model the model
     * @return the art path form
     */
    public Object artPathForm(final Object model, final Object artPathSource) {
        final Object idObject = handles().parameterControllableSourceId().invoke(artPathSource);
        final Object instance = handles().modelGetObject().invoke(model, idObject);
        Object form = null;
        if (instance != null) {
            if (!handles().artPathClass().isInstance(instance)) {
                throw unavailable("Editor ArtPath instance type is invalid.");
            }
            form = handles().artPathCurrentKeyform().invoke(instance);
        }
        if (form == null) {
            form = handles().artPathSourceDefaultKeyForm().invoke(artPathSource);
        }
        if (form == null || !handles().artPathFormClass().isInstance(form)) {
            throw unavailable("Editor ArtPath form is unavailable.");
        }
        return form;
    }

    /**
     * Art path source.
     *
     * @param artPathSource the art path source
     * @return the art path brush guid
     */
    public Optional<String> artPathBrushGuid(final Object artPathSource) {
        final Object guid = handles().artPathSourceBrushGuid().invoke(artPathSource);
        if (guid == null) return Optional.empty();
        final Object raw = handles().guidValue().invoke(guid);
        if (!(raw instanceof String value) || value.isBlank()) return Optional.empty();
        return Optional.of(value);
    }

    /**
     * Art path source.
     *
     * @param artPathSource the art path source
     * @return the art path curve type
     */
    public Optional<String> artPathCurveType(final Object artPathSource) {
        final Object algorithm = handles().artPathSourceLineAlgorithm().invoke(artPathSource);
        if (algorithm == null) return Optional.empty();
        final String name = algorithm instanceof Enum<?> enumValue ? enumValue.name() : algorithm.toString();
        return name == null || name.isBlank() ? Optional.empty() : Optional.of(name);
    }

    /**
     * Art path source.
     *
     * @param artPathSource the art path source
     * @param model the model
     * @return the art path control point count
     */
    public int artPathControlPointCount(final Object model, final Object artPathSource) {
        final Object form = artPathForm(model, artPathSource);
        final List<?> points = list(handles().artPathFormPositions().invoke(form), "Editor ArtPath control points");
        for (Object point : points) {
            if (!handles().artPathPointClass().isInstance(point)) {
                throw unavailable("Editor ArtPath control point type is invalid.");
            }
        }
        return points.size();
    }

    /** Require art path authoring authorized. */
    public void requireArtPathAuthoringAuthorized() {
        requireArtPathReadAuthorized();
        if (!resolver.authorizesFeature(
                EditorArtPathAuthoringSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathAuthoringSelectorContract.CAPABILITY_ID,
                EditorArtPathAuthoringSelectorContract.REQUIRED_ALIASES)) {
            throw unavailable("Editor ArtPath authoring requires exact verified Cubism 5.0+ host evidence.");
        }
    }

    /**
     * Art path source.
     *
     * @param artPathSource the art path source
     * @param model the model
     * @return the art path control points
     */
    public List<ArtPathPoint> artPathControlPoints(final Object model, final Object artPathSource) {
        requireArtPathAuthoringAuthorized();
        final Object form = artPathForm(model, artPathSource);
        final List<?> points = list(handles().artPathFormPositions().invoke(form), "Editor ArtPath control points");
        final ArrayList<ArtPathPoint> result = new ArrayList<>(points.size());
        for (Object point : points) {
            if (!handles().artPathPointClass().isInstance(point)) {
                throw unavailable("Editor ArtPath control point type is invalid.");
            }
            final Object rawPointId = handles().artPathPointId().invoke(point);
            final Optional<String> pointId = (rawPointId instanceof String text && !text.isBlank())
                    ? Optional.of(text.trim())
                    : Optional.empty();
            final Object curvePos = handles().artPathPointCurvePosition().invoke(point);
            final Object vec = handles().splineCurvePointPoint().invoke(curvePos);
            final float x = number(handles().vectorX().invoke(vec), "ArtPath point x");
            final float y = number(handles().vectorY().invoke(vec), "ArtPath point y");
            final float width = number(handles().artPathPointWidth().invoke(point), "ArtPath point width");
            final float opacity = number(handles().artPathPointOpacity().invoke(point), "ArtPath point opacity");
            final Object nativeColor = handles().artPathPointColor().invoke(point);
            final Color color = new Color(
                    number(handles().floatColorRed().invoke(nativeColor), RED),
                    number(handles().floatColorGreen().invoke(nativeColor), GREEN),
                    number(handles().floatColorBlue().invoke(nativeColor), BLUE),
                    number(handles().floatColorAlpha().invoke(nativeColor), ALPHA));
            final boolean corner =
                    Boolean.TRUE.equals(handles().artPathPointCorner().invoke(point));
            result.add(new ArtPathPoint(pointId, new Point2(x, y), width, opacity, color, corner));
        }
        return List.copyOf(result);
    }

    /** Require art path brush catalog authorized. */
    public void requireArtPathBrushCatalogAuthorized() {
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(
                        EditorArtPathBrushCatalogSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathBrushCatalogSelectorContract.CAPABILITY_ID,
                        EditorArtPathBrushCatalogSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath brush catalog requires exact verified Cubism 5.0+ host evidence.");
        }
    }

    /**
     * Model source.
     *
     * @param modelSource the model source
     * @return the art path brushes
     */
    public List<ArtPathBrushPreset> artPathBrushes(final Object modelSource) {
        requireArtPathBrushCatalogAuthorized();
        final Object setting = handles().modelSourceArtPathBrushesSetting().invoke(modelSource);
        if (setting == null) {
            return List.of();
        }
        if (!handles().artPathBrushSettingClass().isInstance(setting)) {
            throw unavailable("Editor ArtPath brush setting type is invalid.");
        }
        final Object rawBrushes = handles().artPathBrushSettingBrushes().invoke(setting);
        if (rawBrushes == null) {
            return List.of();
        }
        final List<?> brushes = list(rawBrushes, "Editor ArtPath brush catalog");
        final boolean detailsAuthorized = resolver.authorizesFeature(
                EditorArtPathBrushCatalogSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathBrushCatalogSelectorContract.CAPABILITY_ID,
                EditorArtPathBrushCatalogSelectorContract.DETAIL_READ_ALIASES);
        final var result = new ArrayList<ArtPathBrushPreset>(brushes.size());
        for (final Object brush : brushes) {
            result.add(readArtPathBrushPreset(brush, detailsAuthorized));
        }
        return List.copyOf(result);
    }

    /**
     * Details authorized.
     *
     * @param brush the brush
     * @param detailsAuthorized the details authorized
     * @return the read art path brush preset
     */
    public ArtPathBrushPreset readArtPathBrushPreset(final Object brush, final boolean detailsAuthorized) {
        if (!handles().artPathBrushClass().isInstance(brush)) {
            throw unavailable("Editor ArtPath brush entry type is invalid.");
        }
        final Object guidObj = handles().artPathBrushGuid().invoke(brush);
        if (guidObj == null) {
            throw unavailable("Editor ArtPath brush GUID is missing.");
        }
        final String guid = string(handles().guidValue().invoke(guidObj), "Editor ArtPath brush GUID");
        final Object rawIdObj = handles().artPathBrushId().invoke(brush);
        Optional<String> id = Optional.empty();
        if (rawIdObj != null) {
            final Object rawId = handles().idValue().invoke(rawIdObj);
            if (rawId instanceof String text && !text.isBlank()) {
                id = Optional.of(text.trim());
            }
        }
        final Object rawName = handles().artPathBrushName().invoke(brush);
        final String name = (rawName instanceof String text && !text.isBlank()) ? text : id.orElse(guid);
        final Object rawCurveType = handles().artPathBrushDrawingCurveType().invoke(brush);
        Optional<String> curveType = Optional.empty();
        if (rawCurveType != null) {
            final String curveName =
                    rawCurveType instanceof Enum<?> enumValue ? enumValue.name() : rawCurveType.toString();
            if (curveName != null && !curveName.isBlank()) {
                curveType = Optional.of(curveName);
            }
        }
        final float widthCoefficient = number(
                handles().artPathBrushWidthCoefficient().invoke(brush), "Editor ArtPath brush width coefficient");
        if (!detailsAuthorized) {
            return new ArtPathBrushPreset(guid, name, id, curveType, widthCoefficient);
        }
        final Optional<ArtPathBrushPreset.TextureUvData> textureUvData = readBrushTextureUvData(brush);
        final Optional<ArtPathBrushPreset.FixWidthData> fixWidthData = readBrushFixWidthData(brush);
        final Optional<ArtPathBrushPreset.TextureInput> textureInput = readBrushTextureInput(brush);
        final Optional<ArtPathBrushPreset.SpriteData> spriteData = readBrushSpriteData(brush);
        return new ArtPathBrushPreset(
                guid, name, id, curveType, widthCoefficient, textureUvData, fixWidthData, textureInput, spriteData);
    }

    Optional<ArtPathBrushPreset.TextureUvData> readBrushTextureUvData(final Object brush) {
        final Object uv = handles().artPathBrushTextureUvData().invoke(brush);
        if (uv == null) {
            return Optional.empty();
        }
        if (!handles().artPathTextureUvDataClass().isInstance(uv)) {
            throw unavailable("Editor ArtPath brush TextureUvData type is invalid.");
        }
        return Optional.of(new ArtPathBrushPreset.TextureUvData(
                number(handles().artPathTextureUvDataUp().invoke(uv), "TextureUvData.up"),
                number(handles().artPathTextureUvDataUpInter().invoke(uv), "TextureUvData.upInter"),
                number(handles().artPathTextureUvDataCenter().invoke(uv), "TextureUvData.center"),
                number(handles().artPathTextureUvDataDownInter().invoke(uv), "TextureUvData.downInter"),
                number(handles().artPathTextureUvDataDown().invoke(uv), "TextureUvData.down"),
                number(handles().artPathTextureUvDataInStart().invoke(uv), "TextureUvData.inStart"),
                number(handles().artPathTextureUvDataRepeatStart().invoke(uv), "TextureUvData.repeatStart"),
                number(handles().artPathTextureUvDataRepeatEnd().invoke(uv), "TextureUvData.repeatEnd"),
                number(handles().artPathTextureUvDataOutEnd().invoke(uv), "TextureUvData.outEnd")));
    }

    Optional<ArtPathBrushPreset.FixWidthData> readBrushFixWidthData(final Object brush) {
        final Object fixWidth = handles().artPathBrushFixWidthData().invoke(brush);
        if (fixWidth == null) {
            return Optional.empty();
        }
        if (!handles().artPathFixWidthDataClass().isInstance(fixWidth)) {
            throw unavailable("Editor ArtPath brush FixWidthData type is invalid.");
        }
        return Optional.of(new ArtPathBrushPreset.FixWidthData(
                number(handles().artPathFixWidthDataUpFixedWidth().invoke(fixWidth), "FixWidthData.upFixedWidth"),
                number(handles().artPathFixWidthDataDownFixedWidth().invoke(fixWidth), "FixWidthData.downFixedWidth")));
    }

    Optional<ArtPathBrushPreset.TextureInput> readBrushTextureInput(final Object brush) {
        final Object currentInput = handles().artPathBrushCurrentTextureInput().invoke(brush);
        if (currentInput == null) {
            return Optional.empty();
        }
        if (handles().textureInputModelImageClass().isInstance(currentInput)) {
            final Object guidObj =
                    handles().textureInputModelImageModelImageGuid().invoke(currentInput);
            if (guidObj == null) {
                return Optional.empty();
            }
            final String guid = string(handles().guidValue().invoke(guidObj), "ModelImage GUID");
            return Optional.of(
                    new ArtPathBrushPreset.TextureInput(ArtPathBrushPreset.TextureInput.KIND_MODEL_IMAGE, guid));
        }
        if (handles().textureInputTextureAtlasRegionClass().isInstance(currentInput)) {
            final Object guidObj =
                    handles().textureInputTextureAtlasRegionTextureAtlasGuid().invoke(currentInput);
            if (guidObj == null) {
                return Optional.empty();
            }
            final String guid = string(handles().guidValue().invoke(guidObj), "TextureAtlas GUID");
            return Optional.of(new ArtPathBrushPreset.TextureInput(
                    ArtPathBrushPreset.TextureInput.KIND_TEXTURE_ATLAS_REGION, guid));
        }
        return Optional.empty();
    }

    /**
     * Brush.
     *
     * @param brush the brush
     * @return the read brush sprite data
     */
    public Optional<ArtPathBrushPreset.SpriteData> readBrushSpriteData(final Object brush) {
        final Object spriteData = handles().artPathBrushSpriteData().invoke(brush);
        if (spriteData == null) {
            return Optional.empty();
        }
        if (!handles().artPathSpriteDataClass().isInstance(spriteData)) {
            throw unavailable("Editor ArtPath brush SpriteData type is invalid.");
        }
        final float density = number(handles().artPathSpriteDataDensity().invoke(spriteData), "SpriteData.density");
        final Object rawAtlasSize = handles().artPathSpriteDataAtlasSizeInfo().invoke(spriteData);
        final List<Integer> atlasSizeInfo;
        if (rawAtlasSize == null) {
            atlasSizeInfo = List.of();
        } else if (rawAtlasSize instanceof int[] sizes) {
            final ArrayList<Integer> copy = new ArrayList<>(sizes.length);
            for (final int v : sizes) {
                copy.add(Integer.valueOf(v));
            }
            atlasSizeInfo = List.copyOf(copy);
        } else {
            throw unavailable("Editor ArtPath brush SpriteData atlasSizeInfo is invalid.");
        }
        final Object rawAtlasUv = handles().artPathSpriteDataAtlasUvInfo().invoke(spriteData);
        final List<Float> atlasUvInfo;
        if (rawAtlasUv == null) {
            atlasUvInfo = List.of();
        } else if (rawAtlasUv instanceof float[] uvs) {
            final ArrayList<Float> copy = new ArrayList<>(uvs.length);
            for (final float v : uvs) {
                copy.add(Float.valueOf(v));
            }
            atlasUvInfo = List.copyOf(copy);
        } else {
            throw unavailable("Editor ArtPath brush SpriteData atlasUvInfo is invalid.");
        }
        final float useTextureMagnification = number(
                handles().artPathSpriteDataUseTextureMagnification().invoke(spriteData),
                "SpriteData.useTextureMagnification");
        return Optional.of(
                new ArtPathBrushPreset.SpriteData(density, atlasSizeInfo, atlasUvInfo, useTextureMagnification));
    }

    /**
     * Reports whether this host exposes an ArtMesh color composition getter.
     *
     * @return {@code true} when {@code cubism.editor-model.art-mesh-source.color-composition} is bound
     */
    public boolean hasArtMeshColorComposition() {
        return handles().artMeshSourceColorComposition != null;
    }

    /**
     * Decodes this ArtMesh's host color composition.
     *
     * @param artMeshSource the art mesh source
     * @return the art mesh color composition
     */
    public dev.turboism.sdk.cubism.model.ColorComposition artMeshColorComposition(final Object artMeshSource) {
        final Object composition = handles().artMeshSourceColorComposition().invoke(artMeshSource);
        return EditorCompositionCodec.decodeColorComposition(composition);
    }

    /**
     * Reports whether this host exposes an ArtMesh alpha composition getter.
     *
     * @return {@code true} when {@code cubism.editor-model.art-mesh-source.alpha-composition} is bound
     */
    public boolean hasArtMeshAlphaComposition() {
        return handles().artMeshSourceAlphaComposition != null;
    }

    /**
     * Decodes this ArtMesh's host alpha composition.
     *
     * @param artMeshSource the art mesh source
     * @return the art mesh alpha composition
     */
    public dev.turboism.sdk.cubism.model.AlphaComposition artMeshAlphaComposition(final Object artMeshSource) {
        final Object composition = handles().artMeshSourceAlphaComposition().invoke(artMeshSource);
        return EditorCompositionCodec.decodeAlphaComposition(composition);
    }

    /**
     * Art path source.
     *
     * @param artPathSource the art path source
     * @return the art path blend mode
     */
    public dev.turboism.sdk.cubism.model.BlendMode artPathBlendMode(final Object artPathSource) {
        return EditorCompositionCodec.toBlendMode(artPathColorComposition(artPathSource));
    }

    /**
     * Decodes this ArtPath's host color composition.
     *
     * @param artPathSource the art path source
     * @return the art path color composition
     */
    public dev.turboism.sdk.cubism.model.ColorComposition artPathColorComposition(final Object artPathSource) {
        final Object composition = handles().artPathSourceColorComposition().invoke(artPathSource);
        return EditorCompositionCodec.decodeColorComposition(composition);
    }

    /**
     * Art path source.
     *
     * @param model the model
     * @param artPathSource the art path source
     * @return the art path multiply color
     */
    public Color artPathMultiplyColor(final Object model, final Object artPathSource) {
        final Object form = artPathForm(model, artPathSource);
        return readColor(handles().drawableFormMultiplyColor().invoke(form));
    }

    /**
     * Art path source.
     *
     * @param artPathSource the art path source
     * @param model the model
     * @return the art path screen color
     */
    public Color artPathScreenColor(final Object model, final Object artPathSource) {
        final Object form = artPathForm(model, artPathSource);
        return readColor(handles().drawableFormScreenColor().invoke(form));
    }

    /**
     * Art path source.
     *
     * @param artPathSource the art path source
     * @return the art path user data
     */
    public String artPathUserData(final Object artPathSource) {
        final Object value = handles().artPathSourceUserData().invoke(artPathSource);
        return value instanceof String text ? text : "";
    }

    /**
     * Art path source.
     *
     * @param artPathSource the art path source
     * @param model the model
     * @return the art path closed
     */
    public boolean artPathClosed(final Object model, final Object artPathSource) {
        requireArtPathAuthoringAuthorized();
        return Boolean.TRUE.equals(handles().artPathSourceClosed().invoke(artPathSource));
    }

    /**
     * Reads the curve subdivision count ({@code divNum}) of the given ArtPath source.
     *
     * @param artPathSource the host ArtPath source
     * @return the curve subdivision count
     */
    public int artPathDivNum(final Object artPathSource) {
        requireArtPathAuthoringAuthorized();
        final Object raw = handles().artPathSourceDivNum().invoke(artPathSource);
        if (!(raw instanceof Number number)) {
            throw unavailable("Editor ArtPath divNum is invalid.");
        }
        return number.intValue();
    }

    /**
     * Art path source.
     *
     * @param artPathSource the art path source
     * @return the art path line alignment
     */
    public Optional<ArtPathLineAlignment> artPathLineAlignment(final Object artPathSource) {
        requireArtPathAuthoringAuthorized();
        final Object raw = handles().artPathSourceLineAlignment().invoke(artPathSource);
        if (raw == null) {
            return Optional.empty();
        }
        final String name = raw instanceof Enum<?> e ? e.name() : raw.toString();
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(ArtPathLineAlignment.valueOf(name.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException exception) {
            throw unavailable("Unsupported Editor ArtPath LineAlignment: " + name);
        }
    }

    /**
     * Alignment.
     *
     * @param alignment the alignment
     * @return the resolved native line alignment
     */
    public Object resolveNativeLineAlignment(final ArtPathLineAlignment alignment) {
        Objects.requireNonNull(alignment, "alignment");
        try {
            return handles().artPathLineAlignmentValueOf().invokeStatic(alignment.name());
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Unsupported ArtPath lineAlignment: " + alignment.name());
        }
    }

    /** Require art path default brush read authorized. */
    public void requireArtPathDefaultBrushReadAuthorized() {
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(
                        EditorArtPathDefaultBrushSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathDefaultBrushSelectorContract.CAPABILITY_ID,
                        EditorArtPathDefaultBrushSelectorContract.READ_REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath default brush settings require exact verified Cubism 5.0+ host evidence.");
        }
    }

    /**
     * Resolve default brush setting native.
     *
     * @return the resolved default brush setting native
     */
    public Object resolveDefaultBrushSettingNative() {
        final Object holder = handles().artPathDefaultBrushHolderInstance().readStatic();
        if (holder == null || !handles().artPathDefaultBrushHolderClass().isInstance(holder)) {
            throw unavailable("Editor ArtPath default brush holder is unavailable.");
        }
        final Object setting = handles().artPathDefaultBrushHolderSetting().invoke(holder);
        if (setting == null || !handles().artPathDefaultBrushSettingClass().isInstance(setting)) {
            throw unavailable("Editor ArtPath default brush setting is unavailable.");
        }
        return setting;
    }

    /**
     * Setting.
     *
     * @param setting the setting
     * @return the read default brush setting native
     */
    public ArtPathDefaultBrushSetting readDefaultBrushSettingNative(final Object setting) {
        final float width =
                number(handles().artPathDefaultBrushSettingWidth().invoke(setting), "ArtPathDefaultBrushSetting.width");
        final float opacity = number(
                handles().artPathDefaultBrushSettingOpacity().invoke(setting), "ArtPathDefaultBrushSetting.opacity");
        final Object nativeColor = handles().artPathDefaultBrushSettingColor().invoke(setting);
        if (nativeColor == null) {
            throw unavailable("Editor ArtPath default brush color is missing.");
        }
        final Color color = new Color(
                number(handles().colorRed().invoke(nativeColor), RED),
                number(handles().colorGreen().invoke(nativeColor), GREEN),
                number(handles().colorBlue().invoke(nativeColor), BLUE),
                number(handles().colorAlpha().invoke(nativeColor), ALPHA));
        final Object nativeGuid =
                handles().artPathDefaultBrushSettingBrushGuid().invoke(setting);
        final Optional<String> brushGuid;
        if (nativeGuid == null) {
            brushGuid = Optional.empty();
        } else {
            final Object rawGuid = handles().guidValue().invoke(nativeGuid);
            brushGuid =
                    (rawGuid instanceof String text && !text.isBlank()) ? Optional.of(text.trim()) : Optional.empty();
        }
        return new ArtPathDefaultBrushSetting(width, opacity, color, brushGuid);
    }

    /**
     * Art path default brush setting.
     *
     * @return the art path default brush setting
     */
    public ArtPathDefaultBrushSetting artPathDefaultBrushSetting() {
        requireArtPathDefaultBrushReadAuthorized();
        return readDefaultBrushSettingNative(resolveDefaultBrushSettingNative());
    }

    /** Require art path line info pick authorized. */
    public void requireArtPathLineInfoPickAuthorized() {
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(
                        EditorArtPathLineInfoPickSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathLineInfoPickSelectorContract.CAPABILITY_ID,
                        EditorArtPathLineInfoPickSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath line info picking requires exact verified Cubism 5.0+ host evidence.");
        }
    }

    /**
     * Pick art path line info.
     *
     * @param modelSource the model source
     * @param param the param
     * @param artMeshId the art mesh id
     * @param identity the identity
     * @param startPoint the start point
     * @param endPoint the end point
     * @param model the model
     * @return the pick art path line info
     */
    public ArtPathLineInfoPickResult pickArtPathLineInfo(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtMeshId artMeshId,
            final Point2 startPoint,
            final Point2 endPoint,
            final ArtPathLineInfoPickParam param) {
        Objects.requireNonNull(artMeshId, "artMeshId");
        Objects.requireNonNull(startPoint, "startPoint");
        Objects.requireNonNull(endPoint, "endPoint");
        Objects.requireNonNull(param, "param");
        requireArtPathLineInfoPickAuthorized();
        currentGuard.requireCurrent(identity, model);
        final ObjectRef meshRef = artMeshes(identity, modelSource, model).stream()
                .filter(candidate -> candidate.id().equals(artMeshId.value()))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Cubism ArtMesh is absent: " + artMeshId.value()));
        final Object app = handles().appControllerInstance().invokeStatic();
        final Object completePack =
                app == null ? null : handles().appControllerCompletePack().invoke(app);
        final Object viewContext = completePack == null
                ? null
                : handles().completePackCurrentViewContext().invoke(completePack);
        final Object actionPack = viewContext == null
                ? null
                : handles().viewContextLastActionPack().invoke(viewContext);
        if (actionPack == null || !handles().modelingActionPackClass().isInstance(actionPack)) {
            throw new IllegalStateException(
                    "Active Cubism modeling view context is unavailable for ArtPath line info picking.");
        }
        final Object handler = handles().artMeshSourceHandler().invoke(meshRef.source());
        if (handler == null || !handles().artMeshHandlerClass().isInstance(handler)) {
            throw unavailable("Editor ArtMesh handler is unavailable.");
        }
        final Object startVec = handles()
                .construct(
                        "cubism.editor-model.vector.create",
                        Float.valueOf(startPoint.x()),
                        Float.valueOf(startPoint.y()));
        final Object endVec = handles()
                .construct(
                        "cubism.editor-model.vector.create", Float.valueOf(endPoint.x()), Float.valueOf(endPoint.y()));
        final Object nativeParam = handles().construct("cubism.editor-model.line-info-pick-param.create");
        if (nativeParam == null || !handles().lineInfoPickParamClass().isInstance(nativeParam)) {
            throw unavailable("Editor LineInfoPickParam construction is invalid.");
        }
        handles()
                .lineInfoPickParamSetColorDiffThreshold()
                .invoke(nativeParam, Float.valueOf(param.colorDiffThreshold()));
        handles().lineInfoPickParamSetMaxLineWidth().invoke(nativeParam, Float.valueOf(param.maxLineWidth()));
        handles().lineInfoPickParamSetLineStep().invoke(nativeParam, Float.valueOf(param.lineStep()));
        handles().lineInfoPickParamSetAlphaThreshold().invoke(nativeParam, Float.valueOf(param.alphaThreshold()));
        handles().lineInfoPickParamSetSearchRange().invoke(nativeParam, Float.valueOf(param.searchRange()));
        handles()
                .lineInfoPickParamSetIgnoreInvisiblePoint()
                .invoke(nativeParam, Boolean.valueOf(param.ignoreInvisiblePoint()));
        final Object rawWidth =
                handles().artMeshHandlerPickLineWidth().invoke(handler, actionPack, startVec, endVec, nativeParam);
        final Object rawCenter =
                handles().artMeshHandlerPickLineCenter().invoke(handler, actionPack, startVec, endVec, nativeParam);
        final Optional<Float> lineWidth;
        if (rawWidth instanceof Number w && Float.isFinite(w.floatValue())) {
            lineWidth = Optional.of(w.floatValue());
        } else {
            lineWidth = Optional.empty();
        }
        final Optional<Point2> lineCenter;
        if (rawCenter != null) {
            final float cx = number(handles().vectorX().invoke(rawCenter), "lineCenter.x");
            final float cy = number(handles().vectorY().invoke(rawCenter), "lineCenter.y");
            lineCenter = Optional.of(new Point2(cx, cy));
        } else {
            lineCenter = Optional.empty();
        }
        return new ArtPathLineInfoPickResult(lineWidth, lineCenter);
    }

    /**
     * Art path clipping mask ids.
     *
     * @param modelSource the model source
     * @param identity the identity
     * @param artPathSource the art path source
     * @param model the model
     * @return the art path clipping mask ids
     */
    public List<ArtMeshId> artPathClippingMaskIds(
            final String identity, final Object modelSource, final Object model, final Object artPathSource) {
        return maskIds(identity, modelSource, model, artPathSource);
    }

    /**
     * Art path source.
     *
     * @param artPathSource the art path source
     * @return the art path invert clipping mask
     */
    public boolean artPathInvertClippingMask(final Object artPathSource) {
        return sourceFlag(
                "cubism.editor-model.art-mesh-source.inverted-mask", artPathSource, "ArtPath inverted-mask state");
    }

    /**
     * Point.
     *
     * @param point the point
     * @param drawableGuid the drawable guid
     * @return the built native art path point
     */
    public Object buildNativeArtPathPoint(final Object drawableGuid, final ArtPathPoint point) {
        final Object nativePoint = handles().construct("cubism.editor-model.art-path-point.create", drawableGuid);
        final Object curvePos = handles().artPathPointCurvePosition().invoke(nativePoint);
        final Object vec = handles()
                .construct(
                        "cubism.editor-model.vector.create",
                        Float.valueOf(point.position().x()),
                        Float.valueOf(point.position().y()));
        handles().splineCurvePointSetPoint().invoke(curvePos, vec);
        handles().artPathPointSetWidth().invoke(nativePoint, Float.valueOf(point.width()));
        handles().artPathPointSetOpacity().invoke(nativePoint, Float.valueOf(point.opacity()));
        final Object color = handles().artPathPointColor().invoke(nativePoint);
        handles().floatColorSetRed().invoke(color, Float.valueOf(point.color().red()));
        handles().floatColorSetGreen().invoke(color, Float.valueOf(point.color().green()));
        handles().floatColorSetBlue().invoke(color, Float.valueOf(point.color().blue()));
        handles().floatColorSetAlpha().invoke(color, Float.valueOf(point.color().alpha()));
        handles().artPathPointSetCorner().invoke(nativePoint, Boolean.valueOf(point.corner()));
        return nativePoint;
    }

    /**
     * Curve type.
     *
     * @param curveType the curve type
     * @return the resolved native line algorithm
     */
    public Object resolveNativeLineAlgorithm(final String curveType) {
        final String requested = curveType == null ? "" : curveType.trim();
        if (requested.isEmpty()) {
            throw new IllegalArgumentException("curveType must not be blank");
        }
        final String normalized = requested.toUpperCase(Locale.ROOT);
        try {
            return handles().artPathLineAlgorithmValueOf().invokeStatic(normalized);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Unsupported ArtPath curveType: " + requested);
        }
    }

    Kind deformerKind(final Object instance, final Object objectSource) {
        if (handles().warpClass().isInstance(instance)
                && handles().warpSourceClass().isInstance(objectSource)) {
            return Kind.WARP;
        }
        if (handles().rotationClass().isInstance(instance)
                && handles().rotationSourceClass().isInstance(objectSource)) {
            return Kind.ROTATION;
        }
        throw unavailable("Editor Deformer type is unsupported by this verified projection.");
    }

    /**
     * Object source.
     *
     * @param objectSource the object source
     * @return the parent part id
     */
    public Optional<PartId> parentPartId(final Object objectSource) {
        final Object parent = parentPartSource(objectSource);
        return parent == null ? Optional.empty() : Optional.of(partId(parent));
    }

    /**
     * Object source.
     *
     * @param objectSource the object source
     * @param modelSource the model source
     * @return the parent part index
     */
    public int parentPartIndex(final Object modelSource, final Object objectSource) {
        final Object parent = parentPartSource(objectSource);
        if (parent == null) return -1;
        final List<?> parts = list(handles().modelSourceParts().invoke(modelSource), "Editor Part source collection");
        for (int index = 0; index < parts.size(); index++) {
            final Object candidate = parts.get(index);
            if (!handles().partSourceClass().isInstance(candidate)) {
                throw unavailable("Editor Part source type is invalid.");
            }
            if (candidate == parent) return index;
        }
        throw unavailable("Editor object parent Part is outside the active model.");
    }

    Object parentPartSource(final Object objectSource) {
        final Object parent = handles().partSourceParent().invoke(objectSource);
        if (parent != null && !handles().partSourceClass().isInstance(parent)) {
            throw unavailable("Editor object parent Part is invalid.");
        }
        return parent;
    }

    /**
     * Parent deformer id.
     *
     * @param identity the identity
     * @param modelSource the model source
     * @param model the model
     * @param objectSource the object source
     * @return the parent deformer id
     */
    public Optional<DeformerId> parentDeformerId(
            final String identity, final Object modelSource, final Object model, final Object objectSource) {
        final Object target = targetDeformerSource(objectSource);
        if (target == null) return Optional.empty();
        return Optional.of(
                new DeformerId(deformerRef(identity, modelSource, model, target).id()));
    }

    /**
     * Host color.
     *
     * @param hostColor the host color
     * @return the read color
     */
    public abstract Color readColor(Object hostColor);

    @Override
    public abstract ReadSnapshotState activeReadSnapshot(
            final String identity, final Object modelSource, final Object model);

    @Override
    public abstract void requireCurrent(final String identity, final Object model);

    /**
     * Source batch active.
     *
     * @return the source batch active
     */
    public abstract boolean sourceBatchActive();

    /** Require art path read authorized. */
    public abstract void requireArtPathReadAuthorized();

    @Override
    public abstract List<ObjectRef> artMeshes(final String identity, final Object source, final Object model);

    abstract List<ObjectRef> projectMeshes(ArtMeshSnapshot snapshot);
}
