package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;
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

    public Object replayDeformerSource(
            final String identity, final Object modelSource, final Object model, final DeformerRef expected) {
        // Native Undo/Redo may rebuild evaluated instances before listeners run.
        // Authoring membership belongs to the persistent source, not that instance.
        final Object source = deformerSourceById(identity, modelSource, model, new DeformerId(expected.id()));
        if (source != expected.source()) throw stale("Deformer", expected.id());
        return source;
    }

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
        final List<?> sources = list(
                resolver.invoke("cubism.editor-model.model-source.all-art-meshes", source),
                "Editor ArtMesh source collection");
        final List<?> instances = list(
                resolver.invoke("cubism.editor-model.model.all-art-meshes", model),
                "Editor ArtMesh instance collection");
        // Snapshot-local identity membership avoids a source scan per instance. Do not
        // retain this index across native updates: source/instance bindings can change.
        final IdentityHashMap<Object, Boolean> sourceIdentities = new IdentityHashMap<>();
        for (Object objectSource : sources) sourceIdentities.put(objectSource, Boolean.TRUE);
        final IdentityHashMap<Object, Object> instancesBySource = new IdentityHashMap<>();
        for (Object instance : instances) {
            if (!resolver.isInstance("cubism.editor-model.art-mesh.class", instance)) {
                throw unavailable("Editor ArtMesh instance type is invalid.");
            }
            final Object objectSource = resolver.invoke("cubism.editor-model.art-mesh.source", instance);
            if (!sourceIdentities.containsKey(objectSource)
                    || !resolver.isInstance("cubism.editor-model.art-mesh-source.class", objectSource)
                    || instancesBySource.put(objectSource, instance) != null) {
                throw unavailable("Editor ArtMesh source/instance binding is invalid.");
            }
        }
        final IdentityHashMap<Object, Boolean> seenSources = new IdentityHashMap<>();
        for (Object objectSource : sources) {
            if (!resolver.isInstance("cubism.editor-model.art-mesh-source.class", objectSource)) {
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
        final List<?> sources = list(
                resolver.invoke("cubism.editor-model.model-source.all-deformers", source),
                "Editor Deformer source collection");
        final List<?> instances = list(
                resolver.invoke("cubism.editor-model.model.all-deformers", model),
                "Editor Deformer instance collection");
        // Match the ArtMesh projection: build a snapshot-local identity index rather
        // than scanning every source again for every deformer instance. No index survives
        // a native update, so source replacement and stale references still fail closed.
        final IdentityHashMap<Object, Boolean> sourceIdentities = new IdentityHashMap<>();
        for (Object objectSource : sources) sourceIdentities.put(objectSource, Boolean.TRUE);
        final IdentityHashMap<Object, Object> instancesBySource = new IdentityHashMap<>();
        for (Object instance : instances) {
            final Object objectSource = resolver.invoke("cubism.editor-model.deformer.source", instance);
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
        final List<?> sources = list(
                resolver.invoke("cubism.editor-model.model-source.all-glues", source), "Editor Glue source collection");
        final IdentityHashMap<Object, Boolean> seenSources = new IdentityHashMap<>();
        for (Object glueSource : sources) {
            if (!resolver.isInstance("cubism.editor-model.glue-source.class", glueSource)) {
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
        final List<?> sources = list(
                resolver.invoke("cubism.editor-model.model-source.all-art-paths", source),
                "Editor ArtPath source collection");
        final IdentityHashMap<Object, Integer> indexBySource = new IdentityHashMap<>();
        for (int index = 0; index < sources.size(); index++) {
            final Object artPathSource = sources.get(index);
            if (!resolver.isInstance("cubism.editor-model.art-path-source.class", artPathSource)) {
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

    public int artPathIndex(
            final String identity, final Object modelSource, final Object model, final Object artPathSource) {
        final Integer index = artPathSnapshot(identity, modelSource, model).index(artPathSource);
        if (index != null) {
            return index;
        }
        throw unavailable("Editor ArtPath is outside the active model.");
    }

    public Object artPathForm(final Object model, final Object artPathSource) {
        final Object idObject = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", artPathSource);
        final Object instance = resolver.invoke("cubism.editor-model.model.get-object", model, idObject);
        Object form = null;
        if (instance != null) {
            if (!resolver.isInstance("cubism.editor-model.art-path.class", instance)) {
                throw unavailable("Editor ArtPath instance type is invalid.");
            }
            form = resolver.invoke("cubism.editor-model.art-path.current-keyform", instance);
        }
        if (form == null) {
            form = resolver.invoke("cubism.editor-model.art-path-source.default-key-form", artPathSource);
        }
        if (form == null || !resolver.isInstance("cubism.editor-model.art-path-form.class", form)) {
            throw unavailable("Editor ArtPath form is unavailable.");
        }
        return form;
    }

    public Optional<String> artPathBrushGuid(final Object artPathSource) {
        final Object guid = resolver.invoke("cubism.editor-model.art-path-source.brush-guid", artPathSource);
        if (guid == null) return Optional.empty();
        final Object raw = resolver.invoke("cubism.editor-model.guid.value", guid);
        if (!(raw instanceof String value) || value.isBlank()) return Optional.empty();
        return Optional.of(value);
    }

    public Optional<String> artPathCurveType(final Object artPathSource) {
        final Object algorithm = resolver.invoke("cubism.editor-model.art-path-source.line-algorithm", artPathSource);
        if (algorithm == null) return Optional.empty();
        final String name = algorithm instanceof Enum<?> enumValue ? enumValue.name() : algorithm.toString();
        return name == null || name.isBlank() ? Optional.empty() : Optional.of(name);
    }

    public int artPathControlPointCount(final Object model, final Object artPathSource) {
        final Object form = artPathForm(model, artPathSource);
        final List<?> points = list(
                resolver.invoke("cubism.editor-model.art-path-form.positions", form), "Editor ArtPath control points");
        for (Object point : points) {
            if (!resolver.isInstance("cubism.editor-model.art-path-point.class", point)) {
                throw unavailable("Editor ArtPath control point type is invalid.");
            }
        }
        return points.size();
    }

    public void requireArtPathAuthoringAuthorized() {
        requireArtPathReadAuthorized();
        if (!resolver.authorizesFeature(
                EditorArtPathAuthoringSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathAuthoringSelectorContract.CAPABILITY_ID,
                EditorArtPathAuthoringSelectorContract.REQUIRED_ALIASES)) {
            throw unavailable("Editor ArtPath authoring requires exact verified Cubism 5.0+ host evidence.");
        }
    }

    public List<ArtPathPoint> artPathControlPoints(final Object model, final Object artPathSource) {
        requireArtPathAuthoringAuthorized();
        final Object form = artPathForm(model, artPathSource);
        final List<?> points = list(
                resolver.invoke("cubism.editor-model.art-path-form.positions", form), "Editor ArtPath control points");
        final ArrayList<ArtPathPoint> result = new ArrayList<>(points.size());
        for (Object point : points) {
            if (!resolver.isInstance("cubism.editor-model.art-path-point.class", point)) {
                throw unavailable("Editor ArtPath control point type is invalid.");
            }
            final Object rawPointId = resolver.invoke("cubism.editor-model.art-path-point.id", point);
            final Optional<String> pointId = (rawPointId instanceof String text && !text.isBlank())
                    ? Optional.of(text.trim())
                    : Optional.empty();
            final Object curvePos = resolver.invoke("cubism.editor-model.art-path-point.curve-position", point);
            final Object vec = resolver.invoke("cubism.editor-model.spline-curve-point.point", curvePos);
            final float x = number(resolver.invoke("cubism.editor-model.vector.x", vec), "ArtPath point x");
            final float y = number(resolver.invoke("cubism.editor-model.vector.y", vec), "ArtPath point y");
            final float width =
                    number(resolver.invoke("cubism.editor-model.art-path-point.width", point), "ArtPath point width");
            final float opacity = number(
                    resolver.invoke("cubism.editor-model.art-path-point.opacity", point), "ArtPath point opacity");
            final Object nativeColor = resolver.invoke("cubism.editor-model.art-path-point.color", point);
            final Color color = new Color(
                    number(resolver.invoke(ALIAS_RED, nativeColor), RED),
                    number(resolver.invoke(ALIAS_GREEN, nativeColor), GREEN),
                    number(resolver.invoke(ALIAS_BLUE, nativeColor), BLUE),
                    number(resolver.invoke(ALIAS_ALPHA, nativeColor), ALPHA));
            final boolean corner =
                    Boolean.TRUE.equals(resolver.invoke("cubism.editor-model.art-path-point.corner", point));
            result.add(new ArtPathPoint(pointId, new Point2(x, y), width, opacity, color, corner));
        }
        return List.copyOf(result);
    }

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

    public List<ArtPathBrushPreset> artPathBrushes(final Object modelSource) {
        requireArtPathBrushCatalogAuthorized();
        final Object setting =
                resolver.invoke("cubism.editor-model.model-source.art-path-brushes-setting", modelSource);
        if (setting == null) {
            return List.of();
        }
        if (!resolver.isInstance("cubism.editor-model.art-path-brush-setting.class", setting)) {
            throw unavailable("Editor ArtPath brush setting type is invalid.");
        }
        final Object rawBrushes = resolver.invoke("cubism.editor-model.art-path-brush-setting.brushes", setting);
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

    public ArtPathBrushPreset readArtPathBrushPreset(final Object brush, final boolean detailsAuthorized) {
        if (!resolver.isInstance("cubism.editor-model.art-path-brush.class", brush)) {
            throw unavailable("Editor ArtPath brush entry type is invalid.");
        }
        final Object guidObj = resolver.invoke("cubism.editor-model.art-path-brush.guid", brush);
        if (guidObj == null) {
            throw unavailable("Editor ArtPath brush GUID is missing.");
        }
        final String guid =
                string(resolver.invoke("cubism.editor-model.guid.value", guidObj), "Editor ArtPath brush GUID");
        final Object rawIdObj = resolver.invoke("cubism.editor-model.art-path-brush.id", brush);
        Optional<String> id = Optional.empty();
        if (rawIdObj != null) {
            final Object rawId = resolver.invoke("cubism.editor-model.id.value", rawIdObj);
            if (rawId instanceof String text && !text.isBlank()) {
                id = Optional.of(text.trim());
            }
        }
        final Object rawName = resolver.invoke("cubism.editor-model.art-path-brush.name", brush);
        final String name = (rawName instanceof String text && !text.isBlank()) ? text : id.orElse(guid);
        final Object rawCurveType = resolver.invoke("cubism.editor-model.art-path-brush.drawing-curve-type", brush);
        Optional<String> curveType = Optional.empty();
        if (rawCurveType != null) {
            final String curveName =
                    rawCurveType instanceof Enum<?> enumValue ? enumValue.name() : rawCurveType.toString();
            if (curveName != null && !curveName.isBlank()) {
                curveType = Optional.of(curveName);
            }
        }
        final float widthCoefficient = number(
                resolver.invoke("cubism.editor-model.art-path-brush.width-coefficient", brush),
                "Editor ArtPath brush width coefficient");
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
        final Object uv = resolver.invoke("cubism.editor-model.art-path-brush.texture-uv-data", brush);
        if (uv == null) {
            return Optional.empty();
        }
        if (!resolver.isInstance("cubism.editor-model.art-path-texture-uv-data.class", uv)) {
            throw unavailable("Editor ArtPath brush TextureUvData type is invalid.");
        }
        return Optional.of(new ArtPathBrushPreset.TextureUvData(
                number(resolver.invoke("cubism.editor-model.art-path-texture-uv-data.up", uv), "TextureUvData.up"),
                number(
                        resolver.invoke("cubism.editor-model.art-path-texture-uv-data.up-inter", uv),
                        "TextureUvData.upInter"),
                number(
                        resolver.invoke("cubism.editor-model.art-path-texture-uv-data.center", uv),
                        "TextureUvData.center"),
                number(
                        resolver.invoke("cubism.editor-model.art-path-texture-uv-data.down-inter", uv),
                        "TextureUvData.downInter"),
                number(resolver.invoke("cubism.editor-model.art-path-texture-uv-data.down", uv), "TextureUvData.down"),
                number(
                        resolver.invoke("cubism.editor-model.art-path-texture-uv-data.in-start", uv),
                        "TextureUvData.inStart"),
                number(
                        resolver.invoke("cubism.editor-model.art-path-texture-uv-data.repeat-start", uv),
                        "TextureUvData.repeatStart"),
                number(
                        resolver.invoke("cubism.editor-model.art-path-texture-uv-data.repeat-end", uv),
                        "TextureUvData.repeatEnd"),
                number(
                        resolver.invoke("cubism.editor-model.art-path-texture-uv-data.out-end", uv),
                        "TextureUvData.outEnd")));
    }

    Optional<ArtPathBrushPreset.FixWidthData> readBrushFixWidthData(final Object brush) {
        final Object fixWidth = resolver.invoke("cubism.editor-model.art-path-brush.fix-width-data", brush);
        if (fixWidth == null) {
            return Optional.empty();
        }
        if (!resolver.isInstance("cubism.editor-model.art-path-fix-width-data.class", fixWidth)) {
            throw unavailable("Editor ArtPath brush FixWidthData type is invalid.");
        }
        return Optional.of(new ArtPathBrushPreset.FixWidthData(
                number(
                        resolver.invoke("cubism.editor-model.art-path-fix-width-data.up-fixed-width", fixWidth),
                        "FixWidthData.upFixedWidth"),
                number(
                        resolver.invoke("cubism.editor-model.art-path-fix-width-data.down-fixed-width", fixWidth),
                        "FixWidthData.downFixedWidth")));
    }

    Optional<ArtPathBrushPreset.TextureInput> readBrushTextureInput(final Object brush) {
        final Object currentInput = resolver.invoke("cubism.editor-model.art-path-brush.current-texture-input", brush);
        if (currentInput == null) {
            return Optional.empty();
        }
        if (resolver.isInstance("cubism.editor-model.texture-input-model-image.class", currentInput)) {
            final Object guidObj =
                    resolver.invoke("cubism.editor-model.texture-input-model-image.model-image-guid", currentInput);
            if (guidObj == null) {
                return Optional.empty();
            }
            final String guid = string(resolver.invoke("cubism.editor-model.guid.value", guidObj), "ModelImage GUID");
            return Optional.of(
                    new ArtPathBrushPreset.TextureInput(ArtPathBrushPreset.TextureInput.KIND_MODEL_IMAGE, guid));
        }
        if (resolver.isInstance("cubism.editor-model.texture-input-texture-atlas-region.class", currentInput)) {
            final Object guidObj = resolver.invoke(
                    "cubism.editor-model.texture-input-texture-atlas-region.texture-atlas-guid", currentInput);
            if (guidObj == null) {
                return Optional.empty();
            }
            final String guid = string(resolver.invoke("cubism.editor-model.guid.value", guidObj), "TextureAtlas GUID");
            return Optional.of(new ArtPathBrushPreset.TextureInput(
                    ArtPathBrushPreset.TextureInput.KIND_TEXTURE_ATLAS_REGION, guid));
        }
        return Optional.empty();
    }

    public Optional<ArtPathBrushPreset.SpriteData> readBrushSpriteData(final Object brush) {
        final Object spriteData = resolver.invoke("cubism.editor-model.art-path-brush.sprite-data", brush);
        if (spriteData == null) {
            return Optional.empty();
        }
        if (!resolver.isInstance("cubism.editor-model.art-path-sprite-data.class", spriteData)) {
            throw unavailable("Editor ArtPath brush SpriteData type is invalid.");
        }
        final float density = number(
                resolver.invoke("cubism.editor-model.art-path-sprite-data.density", spriteData), "SpriteData.density");
        final Object rawAtlasSize =
                resolver.invoke("cubism.editor-model.art-path-sprite-data.atlas-size-info", spriteData);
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
        final Object rawAtlasUv = resolver.invoke("cubism.editor-model.art-path-sprite-data.atlas-uv-info", spriteData);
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
                resolver.invoke("cubism.editor-model.art-path-sprite-data.use-texture-magnification", spriteData),
                "SpriteData.useTextureMagnification");
        return Optional.of(
                new ArtPathBrushPreset.SpriteData(density, atlasSizeInfo, atlasUvInfo, useTextureMagnification));
    }

    public dev.turboism.sdk.cubism.model.BlendMode artPathBlendMode(final Object artPathSource) {
        final Object composition =
                resolver.invoke("cubism.editor-model.art-path-source.color-composition", artPathSource);
        if (!(composition instanceof Enum<?> mode)) {
            return dev.turboism.sdk.cubism.model.BlendMode.UNKNOWN;
        }
        return switch (mode.name()) {
            case "NORMAL" -> dev.turboism.sdk.cubism.model.BlendMode.NORMAL;
            case "ADD" -> dev.turboism.sdk.cubism.model.BlendMode.ADDITIVE;
            case "MULTIPLY" -> dev.turboism.sdk.cubism.model.BlendMode.MULTIPLICATIVE;
            default -> dev.turboism.sdk.cubism.model.BlendMode.ADVANCED;
        };
    }

    public Color artPathMultiplyColor(final Object model, final Object artPathSource) {
        final Object form = artPathForm(model, artPathSource);
        return readColor(resolver.invoke("cubism.editor-model.drawable-form.multiply-color", form));
    }

    public Color artPathScreenColor(final Object model, final Object artPathSource) {
        final Object form = artPathForm(model, artPathSource);
        return readColor(resolver.invoke("cubism.editor-model.drawable-form.screen-color", form));
    }

    public String artPathUserData(final Object artPathSource) {
        final Object value = resolver.invoke("cubism.editor-model.art-path-source.user-data", artPathSource);
        return value instanceof String text ? text : "";
    }

    public boolean artPathClosed(final Object model, final Object artPathSource) {
        requireArtPathAuthoringAuthorized();
        return Boolean.TRUE.equals(resolver.invoke("cubism.editor-model.art-path-source.closed", artPathSource));
    }

    public Optional<ArtPathLineAlignment> artPathLineAlignment(final Object artPathSource) {
        requireArtPathAuthoringAuthorized();
        final Object raw = resolver.invoke("cubism.editor-model.art-path-source.line-alignment", artPathSource);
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

    public Object resolveNativeLineAlignment(final ArtPathLineAlignment alignment) {
        Objects.requireNonNull(alignment, "alignment");
        try {
            return resolver.invokeStatic("cubism.editor-model.art-path-line-alignment.value-of", alignment.name());
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Unsupported ArtPath lineAlignment: " + alignment.name());
        }
    }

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

    public Object resolveDefaultBrushSettingNative() {
        final Object holder = resolver.readStaticField("cubism.editor-model.art-path-default-brush-holder.instance");
        if (holder == null || !resolver.isInstance("cubism.editor-model.art-path-default-brush-holder.class", holder)) {
            throw unavailable("Editor ArtPath default brush holder is unavailable.");
        }
        final Object setting = resolver.invoke("cubism.editor-model.art-path-default-brush-holder.setting", holder);
        if (setting == null
                || !resolver.isInstance("cubism.editor-model.art-path-default-brush-setting.class", setting)) {
            throw unavailable("Editor ArtPath default brush setting is unavailable.");
        }
        return setting;
    }

    public ArtPathDefaultBrushSetting readDefaultBrushSettingNative(final Object setting) {
        final float width = number(
                resolver.invoke("cubism.editor-model.art-path-default-brush-setting.width", setting),
                "ArtPathDefaultBrushSetting.width");
        final float opacity = number(
                resolver.invoke("cubism.editor-model.art-path-default-brush-setting.opacity", setting),
                "ArtPathDefaultBrushSetting.opacity");
        final Object nativeColor = resolver.invoke("cubism.editor-model.art-path-default-brush-setting.color", setting);
        if (nativeColor == null) {
            throw unavailable("Editor ArtPath default brush color is missing.");
        }
        final Color color = new Color(
                number(resolver.invoke("cubism.editor-model.color.red", nativeColor), RED),
                number(resolver.invoke("cubism.editor-model.color.green", nativeColor), GREEN),
                number(resolver.invoke("cubism.editor-model.color.blue", nativeColor), BLUE),
                number(resolver.invoke("cubism.editor-model.color.alpha", nativeColor), ALPHA));
        final Object nativeGuid =
                resolver.invoke("cubism.editor-model.art-path-default-brush-setting.brush-guid", setting);
        final Optional<String> brushGuid;
        if (nativeGuid == null) {
            brushGuid = Optional.empty();
        } else {
            final Object rawGuid = resolver.invoke("cubism.editor-model.guid.value", nativeGuid);
            brushGuid =
                    (rawGuid instanceof String text && !text.isBlank()) ? Optional.of(text.trim()) : Optional.empty();
        }
        return new ArtPathDefaultBrushSetting(width, opacity, color, brushGuid);
    }

    public ArtPathDefaultBrushSetting artPathDefaultBrushSetting() {
        requireArtPathDefaultBrushReadAuthorized();
        return readDefaultBrushSettingNative(resolveDefaultBrushSettingNative());
    }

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
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object completePack =
                app == null ? null : resolver.invoke("cubism.editor-model.app-controller.complete-pack", app);
        final Object viewContext = completePack == null
                ? null
                : resolver.invoke("cubism.editor-model.complete-pack.current-view-context", completePack);
        final Object actionPack = viewContext == null
                ? null
                : resolver.invoke("cubism.editor-model.view-context.last-action-pack", viewContext);
        if (actionPack == null || !resolver.isInstance("cubism.editor-model.modeling-action-pack.class", actionPack)) {
            throw new IllegalStateException(
                    "Active Cubism modeling view context is unavailable for ArtPath line info picking.");
        }
        final Object handler = resolver.invoke("cubism.editor-model.art-mesh-source.handler", meshRef.source());
        if (handler == null || !resolver.isInstance("cubism.editor-model.art-mesh-handler.class", handler)) {
            throw unavailable("Editor ArtMesh handler is unavailable.");
        }
        final Object startVec = resolver.construct(
                "cubism.editor-model.vector.create", Float.valueOf(startPoint.x()), Float.valueOf(startPoint.y()));
        final Object endVec = resolver.construct(
                "cubism.editor-model.vector.create", Float.valueOf(endPoint.x()), Float.valueOf(endPoint.y()));
        final Object nativeParam = resolver.construct("cubism.editor-model.line-info-pick-param.create");
        if (nativeParam == null
                || !resolver.isInstance("cubism.editor-model.line-info-pick-param.class", nativeParam)) {
            throw unavailable("Editor LineInfoPickParam construction is invalid.");
        }
        resolver.invoke(
                "cubism.editor-model.line-info-pick-param.set-color-diff-threshold",
                nativeParam,
                Float.valueOf(param.colorDiffThreshold()));
        resolver.invoke(
                "cubism.editor-model.line-info-pick-param.set-max-line-width",
                nativeParam,
                Float.valueOf(param.maxLineWidth()));
        resolver.invoke(
                "cubism.editor-model.line-info-pick-param.set-line-step", nativeParam, Float.valueOf(param.lineStep()));
        resolver.invoke(
                "cubism.editor-model.line-info-pick-param.set-alpha-threshold",
                nativeParam,
                Float.valueOf(param.alphaThreshold()));
        resolver.invoke(
                "cubism.editor-model.line-info-pick-param.set-search-range",
                nativeParam,
                Float.valueOf(param.searchRange()));
        resolver.invoke(
                "cubism.editor-model.line-info-pick-param.set-ignore-invisible-point",
                nativeParam,
                Boolean.valueOf(param.ignoreInvisiblePoint()));
        final Object rawWidth = resolver.invoke(
                "cubism.editor-model.art-mesh-handler.pick-line-width",
                handler,
                actionPack,
                startVec,
                endVec,
                nativeParam);
        final Object rawCenter = resolver.invoke(
                "cubism.editor-model.art-mesh-handler.pick-line-center",
                handler,
                actionPack,
                startVec,
                endVec,
                nativeParam);
        final Optional<Float> lineWidth;
        if (rawWidth instanceof Number w && Float.isFinite(w.floatValue())) {
            lineWidth = Optional.of(w.floatValue());
        } else {
            lineWidth = Optional.empty();
        }
        final Optional<Point2> lineCenter;
        if (rawCenter != null) {
            final float cx = number(resolver.invoke("cubism.editor-model.vector.x", rawCenter), "lineCenter.x");
            final float cy = number(resolver.invoke("cubism.editor-model.vector.y", rawCenter), "lineCenter.y");
            lineCenter = Optional.of(new Point2(cx, cy));
        } else {
            lineCenter = Optional.empty();
        }
        return new ArtPathLineInfoPickResult(lineWidth, lineCenter);
    }

    public List<ArtMeshId> artPathClippingMaskIds(
            final String identity, final Object modelSource, final Object model, final Object artPathSource) {
        return maskIds(identity, modelSource, model, artPathSource);
    }

    public boolean artPathInvertClippingMask(final Object artPathSource) {
        return sourceFlag(
                "cubism.editor-model.art-mesh-source.inverted-mask", artPathSource, "ArtPath inverted-mask state");
    }

    public Object buildNativeArtPathPoint(final Object drawableGuid, final ArtPathPoint point) {
        final Object nativePoint = resolver.construct("cubism.editor-model.art-path-point.create", drawableGuid);
        final Object curvePos = resolver.invoke("cubism.editor-model.art-path-point.curve-position", nativePoint);
        final Object vec = resolver.construct(
                "cubism.editor-model.vector.create",
                Float.valueOf(point.position().x()),
                Float.valueOf(point.position().y()));
        resolver.invoke("cubism.editor-model.spline-curve-point.set-point", curvePos, vec);
        resolver.invoke("cubism.editor-model.art-path-point.set-width", nativePoint, Float.valueOf(point.width()));
        resolver.invoke("cubism.editor-model.art-path-point.set-opacity", nativePoint, Float.valueOf(point.opacity()));
        final Object color = resolver.invoke("cubism.editor-model.art-path-point.color", nativePoint);
        resolver.invoke(
                "cubism.editor-model.float-color.set-red",
                color,
                Float.valueOf(point.color().red()));
        resolver.invoke(
                "cubism.editor-model.float-color.set-green",
                color,
                Float.valueOf(point.color().green()));
        resolver.invoke(
                "cubism.editor-model.float-color.set-blue",
                color,
                Float.valueOf(point.color().blue()));
        resolver.invoke(
                "cubism.editor-model.float-color.set-alpha",
                color,
                Float.valueOf(point.color().alpha()));
        resolver.invoke("cubism.editor-model.art-path-point.set-corner", nativePoint, Boolean.valueOf(point.corner()));
        return nativePoint;
    }

    public Object resolveNativeLineAlgorithm(final String curveType) {
        final String requested = curveType == null ? "" : curveType.trim();
        if (requested.isEmpty()) {
            throw new IllegalArgumentException("curveType must not be blank");
        }
        final String normalized = requested.toUpperCase(Locale.ROOT);
        try {
            return resolver.invokeStatic("cubism.editor-model.art-path-line-algorithm.value-of", normalized);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Unsupported ArtPath curveType: " + requested);
        }
    }

    Kind deformerKind(final Object instance, final Object objectSource) {
        if (resolver.isInstance("cubism.editor-model.warp.class", instance)
                && resolver.isInstance("cubism.editor-model.warp-source.class", objectSource)) {
            return Kind.WARP;
        }
        if (resolver.isInstance("cubism.editor-model.rotation.class", instance)
                && resolver.isInstance("cubism.editor-model.rotation-source.class", objectSource)) {
            return Kind.ROTATION;
        }
        throw unavailable("Editor Deformer type is unsupported by this verified projection.");
    }

    public Optional<PartId> parentPartId(final Object objectSource) {
        final Object parent = parentPartSource(objectSource);
        return parent == null ? Optional.empty() : Optional.of(partId(parent));
    }

    public int parentPartIndex(final Object modelSource, final Object objectSource) {
        final Object parent = parentPartSource(objectSource);
        if (parent == null) return -1;
        final List<?> parts = list(
                resolver.invoke("cubism.editor-model.model-source.parts", modelSource),
                "Editor Part source collection");
        for (int index = 0; index < parts.size(); index++) {
            final Object candidate = parts.get(index);
            if (!resolver.isInstance("cubism.editor-model.part-source.class", candidate)) {
                throw unavailable("Editor Part source type is invalid.");
            }
            if (candidate == parent) return index;
        }
        throw unavailable("Editor object parent Part is outside the active model.");
    }

    Object parentPartSource(final Object objectSource) {
        final Object parent = resolver.invoke("cubism.editor-model.part-source.parent", objectSource);
        if (parent != null && !resolver.isInstance("cubism.editor-model.part-source.class", parent)) {
            throw unavailable("Editor object parent Part is invalid.");
        }
        return parent;
    }

    public Optional<DeformerId> parentDeformerId(
            final String identity, final Object modelSource, final Object model, final Object objectSource) {
        final Object target = targetDeformerSource(objectSource);
        if (target == null) return Optional.empty();
        return Optional.of(
                new DeformerId(deformerRef(identity, modelSource, model, target).id()));
    }

    public abstract Color readColor(Object hostColor);

    @Override
    public abstract ReadSnapshotState activeReadSnapshot(
            final String identity, final Object modelSource, final Object model);

    @Override
    public abstract void requireCurrent(final String identity, final Object model);

    public abstract boolean sourceBatchActive();

    public abstract void requireArtPathReadAuthorized();

    @Override
    public abstract List<ObjectRef> artMeshes(final String identity, final Object source, final Object model);

    abstract List<ObjectRef> projectMeshes(ArtMeshSnapshot snapshot);
}
