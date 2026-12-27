package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpGrid;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Snapshot scope, binding cache, and collection enumeration helpers for {@link EditorObjectReadCore}. */
abstract class EditorObjectReadSnapshotSupport {

    static final String UV_SOURCE = "cubism.editor-model.art-mesh-source.uvs";

    static final String UV_LABEL = "Editor ArtMesh UVs";

    static final String ALIAS_RED = "cubism.editor-model.float-color.red";

    static final String ALIAS_GREEN = "cubism.editor-model.float-color.green";

    static final String ALIAS_BLUE = "cubism.editor-model.float-color.blue";

    static final String ALIAS_ALPHA = "cubism.editor-model.float-color.alpha";

    static final String RED = "red";

    static final String GREEN = "green";

    static final String BLUE = "blue";

    static final String ALPHA = "alpha";

    static final String DIAGNOSTIC_COMPONENT = "EditorTexturePixels";

    static final String ART_MESH_TEXTURE_INPUT_EXTENSION_ALIAS =
            "cubism.editor-model.art-mesh-source.texture-input-extension";

    static final String CURRENT_TEXTURE_INPUT_ALIAS =
            "cubism.editor-model.texture-input-extension.current-texture-input-data";

    static final String TEXTURE_INPUT_CACHED_IMAGE_ALIAS = "cubism.editor-model.texture-input.cached-image";

    static final String CACHED_IMAGE_PARAM_COMPANION_ALIAS = "cubism.editor-model.cached-image-param.companion";

    static final String CACHED_IMAGE_PARAM_DEFAULT_ALIAS = "cubism.editor-model.cached-image-param.default";

    static final String CACHED_IMAGE_SIZE_ALIAS = "cubism.editor-model.cached-image.size";

    static final String CACHED_IMAGE_RESOURCE_ALIAS = "cubism.editor-model.cached-image.resource";

    static final String CACHED_IMAGE_RAW_TO_CACHED_ALIAS = "cubism.editor-model.cached-image.raw01-to-cached01";

    static final String C_SIZE_WIDTH_ALIAS = "cubism.editor-model.csize.width";

    static final String C_SIZE_HEIGHT_ALIAS = "cubism.editor-model.csize.height";

    static final String IMAGE_RESOURCE_IMAGE_ALIAS = "cubism.editor-model.image-resource.image";

    static final String C_AFFINE_MATRIX_ALIAS = "cubism.editor-model.caffine.matrix";

    static final String WRITABLE_IMAGE_WIDTH_ALIAS = "cubism.editor-model.writable-image.width";

    static final String WRITABLE_IMAGE_HEIGHT_ALIAS = "cubism.editor-model.writable-image.height";

    static final String WRITABLE_IMAGE_INT_BUFFER_ALIAS = "cubism.editor-model.writable-image.int-buffer";

    static final String WRITABLE_IMAGE_BUFFERED_ALIAS = "cubism.editor-model.writable-image.jbuffered";

    /** Affine components the host's {@code CAffine.getMatrix()} returns, in x/y interleaved order. */
    static final int AFFINE_COMPONENT_COUNT = 6;

    /** Smallest determinant an invertible raw-01 to cached-01 transform can have. */
    static final double MINIMUM_INVERTIBLE_DETERMINANT = 1.0e-12;

    VerifiedMemberResolver resolver;

    EditorCurrentGuard currentGuard;

    dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin;

    java.util.function.Function<String, Boolean> lazyPublish;

    EditorAuthoringTransactionCoordinator coordinator;

    final ThreadLocal<ExplicitScope> explicitScope = new ThreadLocal<>();

    /** Maximum pixels for a single native texture or atlas raster (16384 x 16384). */
    public static final long MAX_TEXTURE_PIXELS = 16384L * 16384L;

    /** Thread-confined read-snapshot scope handle closed with try-with-resources. */
    PartId partId(final Object partSource) {
        final Object id = resolver.invoke("cubism.editor-model.part-source.id", partSource);
        return new PartId(text(resolver.invoke("cubism.editor-model.part-id.value", id), "Editor Part ID"));
    }

    public int parentDeformerIndex(
            final String identity, final Object modelSource, final Object model, final Object objectSource) {
        final Object target = targetDeformerSource(objectSource);
        if (target == null) return -1;
        final Integer index = lookupDeformerIndex(identity, modelSource, model, target);
        if (index != null) return index;
        throw unavailable("Editor object target Deformer is outside the active model.");
    }

    public Object targetDeformerSource(final Object objectSource) {
        return resolver.invoke(
                "cubism.editor-model.parameter-controllable-source.target-deformer-source", objectSource);
    }

    DeformerRef deformerRef(final String identity, final Object modelSource, final Object model, final Object source) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null) {
            final DeformerRef found = scope.deformerRefBySource(deformerRefs(identity, modelSource, model))
                    .get(source);
            if (found != null) return found;
            throw unavailable("Editor object target Deformer is outside the active model.");
        }
        return deformerRefs(identity, modelSource, model).stream()
                .filter(value -> value.source() == source)
                .findFirst()
                .orElseThrow(() -> unavailable("Editor object target Deformer is outside the active model."));
    }

    public List<ArtMeshId> maskIds(
            final String identity, final Object modelSource, final Object model, final Object artMeshSource) {
        currentGuard.requireCurrent(identity, model);
        final List<?> masks = iterable(
                resolver.invoke("cubism.editor-model.art-mesh-source.clip-guid-list", artMeshSource),
                "Editor ArtMesh clipping masks");
        if (masks.isEmpty()) {
            return List.of();
        }
        final Map<String, ArtMeshId> idsByGuid = artMeshIdsByGuid(identity, modelSource, model);
        final ArrayList<ArtMeshId> result = new ArrayList<>(masks.size());
        for (Object mask : masks) {
            final String guid = guidValue(mask);
            final ArtMeshId id = idsByGuid.get(guid);
            if (id == null) throw unavailable("Editor ArtMesh clipping mask is outside the active model.");
            result.add(id);
        }
        return List.copyOf(result);
    }

    Map<String, ArtMeshId> artMeshIdsByGuid(final String identity, final Object modelSource, final Object model) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null && scope.artMeshIdsByGuid != null) {
            return scope.artMeshIdsByGuid;
        }
        final List<ObjectRef> meshes = artMeshes(identity, modelSource, model);
        final HashMap<String, ArtMeshId> idsByGuid = new HashMap<>(meshes.size());
        for (ObjectRef mesh : meshes) {
            final String guid = guidValue(resolver.invoke("cubism.editor-model.art-mesh-source.guid", mesh.source()));
            if (idsByGuid.put(guid, new ArtMeshId(mesh.id())) != null) {
                throw unavailable("Editor ArtMesh GUIDs are not unique.");
            }
        }
        if (scope != null) {
            scope.artMeshIdsByGuid = idsByGuid;
        }
        return idsByGuid;
    }

    public String guidValue(final Object guid) {
        return text(resolver.invoke("cubism.editor-model.guid.value", guid), "Editor GUID");
    }

    public List<Integer> parameterIndices(final Object model, final List<ParameterId> ids) {
        final Object parameterSet = resolver.invoke("cubism.editor-model.model.parameter-set", model);
        final List<?> parameters = list(
                resolver.invoke("cubism.editor-model.parameter-set.parameters", parameterSet),
                "Editor parameter collection");
        final java.util.HashMap<String, Integer> indices = new java.util.HashMap<>();
        for (int index = 0; index < parameters.size(); index++) {
            final Object parameter = parameters.get(index);
            if (!resolver.isInstance("cubism.editor-model.parameter.class", parameter)) {
                throw unavailable("Editor parameter collection contains an invalid value.");
            }
            final String id = text(
                    resolver.invoke(
                            "cubism.editor-model.id.value",
                            resolver.invoke("cubism.editor-model.parameter.id", parameter)),
                    "Editor parameter ID");
            if (indices.put(id, index) != null) {
                throw unavailable("Editor parameter identifiers are not unique.");
            }
        }
        return ids.stream()
                .map(id -> {
                    final Integer index = indices.get(id.value());
                    if (index == null) throw unavailable("Editor parameter binding targets an absent parameter.");
                    return index;
                })
                .toList();
    }

    public int artMeshIndex(final String identity, final Object modelSource, final Object model, final Object source) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null) {
            final Integer index = scope.artMeshIndexBySource(artMeshes(identity, modelSource, model))
                    .get(source);
            if (index != null) return index;
            throw unavailable("Editor ArtMesh is outside the active model.");
        }
        final List<ObjectRef> values = artMeshes(identity, modelSource, model);
        for (int index = 0; index < values.size(); index++) {
            if (values.get(index).source() == source) return index;
        }
        throw unavailable("Editor ArtMesh is outside the active model.");
    }

    public int deformerIndex(final String identity, final Object modelSource, final Object model, final Object source) {
        final Integer index = lookupDeformerIndex(identity, modelSource, model, source);
        if (index != null) return index;
        throw unavailable("Editor Deformer is outside the active model.");
    }

    Integer lookupDeformerIndex(
            final String identity, final Object modelSource, final Object model, final Object source) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null) {
            return scope.deformerIndexBySource(deformerRefs(identity, modelSource, model))
                    .get(source);
        }
        final List<DeformerRef> values = deformerRefs(identity, modelSource, model);
        for (int index = 0; index < values.size(); index++) {
            if (values.get(index).source() == source) return index;
        }
        return null;
    }

    public List<Integer> artMeshIndices(
            final String identity, final Object modelSource, final Object model, final List<ArtMeshId> ids) {
        final List<ObjectRef> meshes = artMeshes(identity, modelSource, model);
        final HashMap<String, Integer> indices = new HashMap<>();
        for (int index = 0; index < meshes.size(); index++)
            indices.put(meshes.get(index).id(), index);
        return ids.stream()
                .map(id -> {
                    final Integer index = indices.get(id.value());
                    if (index == null) throw unavailable("Editor ArtMesh relation targets an absent ArtMesh.");
                    return index;
                })
                .toList();
    }

    public ObjectRef glueTarget(
            final String identity,
            final Object modelSource,
            final Object model,
            final GlueRef glue,
            final String alias) {
        final Object target = resolver.invoke(alias, glue.source());
        if (target == null) throw unavailable("Editor Glue target ArtMesh is unavailable.");
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null) {
            final ObjectRef found = scope.artMeshRefBySource(artMeshes(identity, modelSource, model))
                    .get(target);
            if (found != null) return found;
            throw unavailable("Editor Glue target ArtMesh is outside the active model.");
        }
        return artMeshes(identity, modelSource, model).stream()
                .filter(value -> value.source() == target)
                .findFirst()
                .orElseThrow(() -> unavailable("Editor Glue target ArtMesh is outside the active model."));
    }

    public String objectId(final Object source) {
        final Object id = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", source);
        return text(resolver.invoke("cubism.editor-model.id.value", id), "Editor object ID");
    }

    public String objectName(final Object source, final String id) {
        return localObjectName(source).orElse(id);
    }

    public Optional<String> localObjectName(final Object source) {
        final Object value = resolver.invoke("cubism.editor-model.parameter-controllable-source.local-name", source);
        if (value == null) return Optional.empty();
        if (!(value instanceof String name)) throw unavailable("Editor object name is invalid.");
        return name.isBlank() ? Optional.empty() : Optional.of(name);
    }

    public boolean sourceFlag(final String alias, final Object source, final String label) {
        return flag(resolver.invoke(alias, source), label);
    }

    public Object artMeshForm(final Object instance) {
        final Object form = resolver.invoke("cubism.editor-model.art-mesh.current-keyform", instance);
        if (form == null) throw unavailable("Editor ArtMesh current keyform is unavailable.");
        return form;
    }

    public Object deformerForm(final Object instance) {
        final Object form = resolver.invoke("cubism.editor-model.deformer.current-keyform", instance);
        if (form == null) throw unavailable("Editor Deformer current keyform is unavailable.");
        return form;
    }

    public ArtMeshGeometry geometry(final Object source, final Object instance) {
        final float[] positions = floats(
                resolver.invoke("cubism.editor-model.art-mesh-form.positions", artMeshForm(instance)),
                "Editor ArtMesh positions");
        final float[] uvs = floats(resolver.invoke(UV_SOURCE, source), UV_LABEL);
        final int[] indices =
                ints(resolver.invoke("cubism.editor-model.art-mesh-source.indices", source), "Editor ArtMesh indices");
        final List<Point2> positionPoints = points(positions, "ArtMesh positions");
        final List<Point2> uvPoints = points(uvs, "ArtMesh UVs");
        if (positionPoints.size() != uvPoints.size()) {
            throw unavailable("Editor ArtMesh positions and UVs have different vertex counts.");
        }
        validateTriangleIndices(indices, positionPoints.size(), "Editor ArtMesh indices");
        return new ArtMeshGeometry(positionPoints, uvPoints, boxed(indices));
    }

    public WarpGrid warpGrid(final Object source, final Object instance) {
        final int rows =
                integer(resolver.invoke("cubism.editor-model.warp-source.row", source), "Editor Warp row count");
        final int columns =
                integer(resolver.invoke("cubism.editor-model.warp-source.col", source), "Editor Warp column count");
        final boolean quad = flag(
                resolver.invoke("cubism.editor-model.warp-source.quad-transform", source),
                "Editor Warp quad-transform flag");
        final float[] positions = floats(
                resolver.invoke("cubism.editor-model.warp-form.positions", deformerForm(instance)),
                "Editor Warp control points");
        return new WarpGrid(rows, columns, quad, points(positions, "Warp control points"));
    }

    public RotationDeformerForm rotationForm(final Object instance) {
        final Object form = deformerForm(instance);
        return new RotationDeformerForm(
                number(resolver.invoke("cubism.editor-model.rotation-form.angle", form), "Rotation angle"),
                number(resolver.invoke("cubism.editor-model.rotation-form.origin-x", form), "Rotation origin X"),
                number(resolver.invoke("cubism.editor-model.rotation-form.origin-y", form), "Rotation origin Y"),
                number(resolver.invoke("cubism.editor-model.rotation-form.scale", form), "Rotation scale"),
                flag(resolver.invoke("cubism.editor-model.rotation-form.reflect-x", form), "Rotation reflection X"),
                flag(resolver.invoke("cubism.editor-model.rotation-form.reflect-y", form), "Rotation reflection Y"));
    }

    public static float[] flattenArray(final List<Point2> points) {
        final float[] values = new float[points.size() * 2];
        for (int index = 0; index < points.size(); index++) {
            values[index * 2] = points.get(index).x();
            values[index * 2 + 1] = points.get(index).y();
        }
        return values;
    }

    public static int[] indexArray(final List<Integer> indices) {
        return indices.stream().mapToInt(Integer::intValue).toArray();
    }

    public Object deformerSourceById(
            final String identity, final Object modelSource, final Object model, final DeformerId id) {
        currentGuard.requireCurrent(identity, model);
        final List<?> sources = list(
                resolver.invoke("cubism.editor-model.model-source.all-deformers", modelSource),
                "Editor Deformer source collection");
        for (Object source : sources) {
            if (id.value().equals(objectId(source))) {
                return source;
            }
        }
        return null;
    }

    public void requireCurrentPartSource(final Object modelSource, final Object partSource) {
        if (partSource == null) return;
        final List<?> parts = list(
                resolver.invoke("cubism.editor-model.model-source.parts", modelSource),
                "Editor Part source collection");
        for (Object candidate : parts) {
            if (candidate == partSource) return;
        }
        throw stale("Part", objectId(partSource));
    }

    public void requireCurrentDeformerSource(
            final String identity, final Object modelSource, final Object model, final Object deformerSource) {
        if (deformerSource == null) return;
        if (deformerRefs(identity, modelSource, model).stream().noneMatch(value -> value.source() == deformerSource)) {
            throw stale("Deformer", objectId(deformerSource));
        }
    }

    public void requireCurrentArtMeshSource(
            final String identity, final Object modelSource, final Object model, final Object artMeshSource) {
        if (artMeshes(identity, modelSource, model).stream().noneMatch(value -> value.source() == artMeshSource)) {
            throw stale("ArtMesh", objectId(artMeshSource));
        }
    }

    public static List<?> list(final Object value, final String label) {
        if (!(value instanceof List<?> list)) throw unavailable(label + " is unavailable.");
        return List.copyOf(list);
    }

    public static List<?> iterable(final Object value, final String label) {
        if (!(value instanceof Iterable<?> iterable)) throw unavailable(label + " is unavailable.");
        final ArrayList<Object> copy = new ArrayList<>();
        iterable.forEach(copy::add);
        return List.copyOf(copy);
    }

    public static boolean containsIdentity(final List<?> values, final Object expected) {
        for (Object value : values) if (value == expected) return true;
        return false;
    }

    public static String text(final Object value, final String label) {
        final String result = string(value, label);
        if (result.isBlank()) throw unavailable(label + " is blank.");
        return result;
    }

    public static String string(final Object value, final String label) {
        if (!(value instanceof String result)) throw unavailable(label + " is invalid.");
        return result;
    }

    public static boolean flag(final Object value, final String label) {
        if (!(value instanceof Boolean result)) throw unavailable(label + " is invalid.");
        return result;
    }

    public static int integer(final Object value, final String label) {
        if (!(value instanceof Integer result)) throw unavailable(label + " is invalid.");
        return result;
    }

    public static float number(final Object value, final String label) {
        if (!(value instanceof Float result) || !Float.isFinite(result)) throw unavailable(label + " is invalid.");
        return result;
    }

    public static float[] floats(final Object value, final String label) {
        if (!(value instanceof float[] values)) throw unavailable(label + " is invalid.");
        final float[] copy = values.clone();
        for (float item : copy) if (!Float.isFinite(item)) throw unavailable(label + " contains a non-finite value.");
        return copy;
    }

    public static int[] ints(final Object value, final String label) {
        if (!(value instanceof int[] values)) throw unavailable(label + " is invalid.");
        return values.clone();
    }

    public static List<Point2> points(final float[] values, final String label) {
        if (values.length % 2 != 0) throw unavailable(label + " does not contain XY pairs.");
        final ArrayList<Point2> points = new ArrayList<>(values.length / 2);
        for (int index = 0; index < values.length; index += 2) points.add(new Point2(values[index], values[index + 1]));
        return List.copyOf(points);
    }

    public static void validateTriangleIndices(final int[] values, final int vertexCount, final String label) {
        if (values.length % 3 != 0) throw unavailable(label + " does not contain triangle triples.");
        for (int value : values)
            if (value < 0 || value >= vertexCount) throw unavailable(label + " contains an out-of-range vertex index.");
    }

    public static List<Integer> boxed(final int[] values) {
        return java.util.Arrays.stream(values).boxed().toList();
    }

    public static List<Float> flatten(final List<Point2> points) {
        final ArrayList<Float> values = new ArrayList<>(points.size() * 2);
        for (Point2 point : points) {
            values.add(point.x());
            values.add(point.y());
        }
        return List.copyOf(values);
    }

    public static FloatSequence floatSequence(final List<Float> values) {
        final float[] copy = new float[values.size()];
        for (int index = 0; index < copy.length; index++) copy[index] = values.get(index);
        return new FloatSequence() {
            @Override
            public int size() {
                return copy.length;
            }

            @Override
            public float get(final int index) {
                return copy[index];
            }
        };
    }

    public static IntSequence intSequence(final List<Integer> values) {
        final int[] copy = values.stream().mapToInt(Integer::intValue).toArray();
        return new IntSequence() {
            @Override
            public int size() {
                return copy.length;
            }

            @Override
            public int get(final int index) {
                return copy[index];
            }
        };
    }

    public static UnsupportedOperationException unsupported(final String feature) {
        return new UnsupportedOperationException(feature + " is unavailable without verified Editor semantics.");
    }

    public static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    public static IllegalStateException stale(final String kind, final String id) {
        return new IllegalStateException(kind + " reference is stale: " + id);
    }

    public dev.turboism.adapter.cubism.core.CoreDrawableDefinition evaluated(final String identity, final String id) {
        if (evaluatedJoin == null) {
            throw new IllegalStateException("Core evaluated data is unavailable: no Core evaluated join is installed.");
        }
        try {
            return evaluatedJoin.evaluated(identity).drawable(id);
        } catch (IllegalStateException unavailable) {
            if (lazyPublish == null || !unavailable.getMessage().contains("No verified active Core model")) {
                throw unavailable;
            }
            if (!lazyPublish.apply(identity)) {
                throw unavailable;
            }
            // Retried once after a successful lazy publish; any further failure propagates.
            return evaluatedJoin.evaluated(identity).drawable(id);
        }
    }

    public abstract ReadSnapshotState activeReadSnapshot(
            final String identity, final Object modelSource, final Object model);

    public abstract void requireCurrent(final String identity, final Object model);

    public abstract List<ObjectRef> artMeshes(final String identity, final Object source, final Object model);

    public abstract List<DeformerRef> deformerRefs(final String identity, final Object source, final Object model);
}
