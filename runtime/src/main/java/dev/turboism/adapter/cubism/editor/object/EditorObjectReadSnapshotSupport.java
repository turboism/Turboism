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
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Snapshot scope, binding cache, and collection enumeration helpers for {@link EditorObjectReadCore}. */
abstract class EditorObjectReadSnapshotSupport {

    static final String UV_LABEL = "Editor ArtMesh UVs";

    static final String RED = "red";

    static final String GREEN = "green";

    static final String BLUE = "blue";

    static final String ALPHA = "alpha";

    static final String DIAGNOSTIC_COMPONENT = "EditorTexturePixels";

    /** Affine components the host's {@code CAffine.getMatrix()} returns, in x/y interleaved order. */
    static final int AFFINE_COMPONENT_COUNT = 6;

    /** Smallest determinant an invertible raw-01 to cached-01 transform can have. */
    static final double MINIMUM_INVERTIBLE_DETERMINANT = 1.0e-12;

    VerifiedMemberResolver resolver;

    EditorCurrentGuard currentGuard;

    dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin;

    java.util.function.Function<String, Boolean> lazyPublish;

    EditorAuthoringTransactionCoordinator coordinator;

    EditorObjectCallSites sharedObjectCallSites;

    final ThreadLocal<ExplicitScope> explicitScope = new ThreadLocal<>();

    volatile EditorObjectReadCallSites callSites;

    volatile boolean closed;

    /** Maximum pixels for a single native texture or atlas raster (16384 x 16384). */
    public static final long MAX_TEXTURE_PIXELS = 16384L * 16384L;

    EditorObjectReadCallSites handles() {
        EditorObjectReadCallSites current = callSites;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (closed) {
                throw new IllegalStateException("EditorObjectReadCore is closed.");
            }
            current = callSites;
            if (current == null) {
                current = EditorObjectReadCallSites.bind(resolver, sharedObjectCallSites);
                callSites = current;
            }
            return current;
        }
    }

    /** Thread-confined read-snapshot scope handle closed with try-with-resources. */
    PartId partId(final Object partSource) {
        final Object id = handles().partSourceId().invoke(partSource);
        return new PartId(text(handles().partIdValue().invoke(id), "Editor Part ID"));
    }

    /**
     * Parent deformer index.
     *
     * @param objectSource the object source
     * @param model the model
     * @param modelSource the model source
     * @param identity the identity
     * @return the parent deformer index
     */
    public int parentDeformerIndex(
            final String identity, final Object modelSource, final Object model, final Object objectSource) {
        final Object target = targetDeformerSource(objectSource);
        if (target == null) return -1;
        final Integer index = lookupDeformerIndex(identity, modelSource, model, target);
        if (index != null) return index;
        throw unavailable("Editor object target Deformer is outside the active model.");
    }

    /**
     * Object source.
     *
     * @param objectSource the object source
     * @return the target deformer source
     */
    public Object targetDeformerSource(final Object objectSource) {
        return handles().parameterControllableSourceTargetDeformerSource().invoke(objectSource);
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

    /**
     * Mask ids.
     *
     * @param identity the identity
     * @param artMeshSource the art mesh source
     * @param model the model
     * @param modelSource the model source
     * @return the mask ids
     */
    public List<ArtMeshId> maskIds(
            final String identity, final Object modelSource, final Object model, final Object artMeshSource) {
        currentGuard.requireCurrent(identity, model);
        final List<?> masks =
                iterable(handles().artMeshSourceClipGuidList().invoke(artMeshSource), "Editor ArtMesh clipping masks");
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
            final String guid = guidValue(handles().artMeshSourceGuid().invoke(mesh.source()));
            if (idsByGuid.put(guid, new ArtMeshId(mesh.id())) != null) {
                throw unavailable("Editor ArtMesh GUIDs are not unique.");
            }
        }
        if (scope != null) {
            scope.artMeshIdsByGuid = idsByGuid;
        }
        return idsByGuid;
    }

    /**
     * Guid.
     *
     * @param guid the guid
     * @return the guid value
     */
    public String guidValue(final Object guid) {
        return text(handles().guidValue().invoke(guid), "Editor GUID");
    }

    /**
     * Reads the GUID text of a native model source object through the prebound handle table.
     *
     * @param source the native source object
     * @return the GUID text
     */
    public String sourceGuid(final Object source) {
        return guidValue(handles().artMeshSourceGuid().invoke(source));
    }

    /**
     * Ids.
     *
     * @param ids the ids
     * @param model the model
     * @return the parameter indices
     */
    public List<Integer> parameterIndices(final Object model, final List<ParameterId> ids) {
        final Object parameterSet = handles().modelParameterSet().invoke(model);
        final List<?> parameters =
                list(handles().parameterSetParameters().invoke(parameterSet), "Editor parameter collection");
        final java.util.HashMap<String, Integer> indices = new java.util.HashMap<>();
        for (int index = 0; index < parameters.size(); index++) {
            final Object parameter = parameters.get(index);
            if (!handles().parameterClass().isInstance(parameter)) {
                throw unavailable("Editor parameter collection contains an invalid value.");
            }
            final String id =
                    text(handles().idValue().invoke(handles().parameterId().invoke(parameter)), "Editor parameter ID");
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

    /**
     * Source.
     *
     * @param source the source
     * @param identity the identity
     * @param modelSource the model source
     * @param model the model
     * @return the art mesh index
     */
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

    /**
     * Source.
     *
     * @param modelSource the model source
     * @param model the model
     * @param source the source
     * @param identity the identity
     * @return the deformer index
     */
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

    /**
     * Art mesh indices.
     *
     * @param modelSource the model source
     * @param model the model
     * @param identity the identity
     * @param ids the ids
     * @return the art mesh indices
     */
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

    /**
     * Glue target.
     *
     * @param identity the identity
     * @param alias the alias
     * @param model the model
     * @param glue the glue
     * @param modelSource the model source
     * @return the glue target
     */
    public ObjectRef glueTarget(
            final String identity,
            final Object modelSource,
            final Object model,
            final GlueRef glue,
            final String alias) {
        final Object target = handles().glueTargetSite(alias).invoke(glue.source());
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

    /**
     * Source.
     *
     * @param source the source
     * @return the object id
     */
    public String objectId(final Object source) {
        final Object id = handles().parameterControllableSourceId().invoke(source);
        return text(handles().idValue().invoke(id), "Editor object ID");
    }

    /**
     * Id.
     *
     * @param id the id
     * @param source the source
     * @return the object name
     */
    public String objectName(final Object source, final String id) {
        return localObjectName(source).orElse(id);
    }

    /**
     * Source.
     *
     * @param source the source
     * @return the local object name
     */
    public Optional<String> localObjectName(final Object source) {
        final Object value = handles().parameterControllableSourceLocalName().invoke(source);
        if (value == null) return Optional.empty();
        if (!(value instanceof String name)) throw unavailable("Editor object name is invalid.");
        return name.isBlank() ? Optional.empty() : Optional.of(name);
    }

    /**
     * Label.
     *
     * @param alias the alias
     * @param label the label
     * @param source the source
     * @return the source flag
     */
    public boolean sourceFlag(final String alias, final Object source, final String label) {
        return flag(handles().sourceFlagSite(alias).invoke(source), label);
    }

    boolean sourceFlag(
            final dev.turboism.mapping.verification.VerifiedMethodCallSite site,
            final Object source,
            final String label) {
        return flag(site.invoke(source), label);
    }

    /**
     * Instance.
     *
     * @param instance the instance
     * @return the art mesh form
     */
    public Object artMeshForm(final Object instance) {
        final Object form = handles().artMeshCurrentKeyform().invoke(instance);
        if (form == null) throw unavailable("Editor ArtMesh current keyform is unavailable.");
        return form;
    }

    /**
     * Instance.
     *
     * @param instance the instance
     * @return the deformer form
     */
    public Object deformerForm(final Object instance) {
        final Object form = handles().deformerCurrentKeyform().invoke(instance);
        if (form == null) throw unavailable("Editor Deformer current keyform is unavailable.");
        return form;
    }

    /**
     * Instance.
     *
     * @param source the source
     * @param instance the instance
     * @return the geometry
     */
    public ArtMeshGeometry geometry(final Object source, final Object instance) {
        final float[] positions =
                floats(handles().artMeshFormPositions().invoke(artMeshForm(instance)), "Editor ArtMesh positions");
        final float[] uvs = floats(handles().artMeshSourceUvs().invoke(source), UV_LABEL);
        final int[] indices = ints(handles().artMeshSourceIndices().invoke(source), "Editor ArtMesh indices");
        final List<Point2> positionPoints = points(positions, "ArtMesh positions");
        final List<Point2> uvPoints = points(uvs, "ArtMesh UVs");
        if (positionPoints.size() != uvPoints.size()) {
            throw unavailable("Editor ArtMesh positions and UVs have different vertex counts.");
        }
        validateTriangleIndices(indices, positionPoints.size(), "Editor ArtMesh indices");
        return new ArtMeshGeometry(positionPoints, uvPoints, boxed(indices));
    }

    /**
     * Instance.
     *
     * @param instance the instance
     * @param source the source
     * @return the warp grid
     */
    public WarpGrid warpGrid(final Object source, final Object instance) {
        final int rows = integer(handles().warpSourceRow().invoke(source), "Editor Warp row count");
        final int columns = integer(handles().warpSourceCol().invoke(source), "Editor Warp column count");
        final boolean quad =
                flag(handles().warpSourceQuadTransform().invoke(source), "Editor Warp quad-transform flag");
        final float[] positions =
                floats(handles().warpFormPositions().invoke(deformerForm(instance)), "Editor Warp control points");
        return new WarpGrid(rows, columns, quad, points(positions, "Warp control points"));
    }

    /**
     * Instance.
     *
     * @param instance the instance
     * @return the rotation form
     */
    public RotationDeformerForm rotationForm(final Object instance) {
        final Object form = deformerForm(instance);
        return new RotationDeformerForm(
                number(handles().rotationFormAngle().invoke(form), "Rotation angle"),
                number(handles().rotationFormOriginX().invoke(form), "Rotation origin X"),
                number(handles().rotationFormOriginY().invoke(form), "Rotation origin Y"),
                number(handles().rotationFormScale().invoke(form), "Rotation scale"),
                flag(handles().rotationFormReflectX().invoke(form), "Rotation reflection X"),
                flag(handles().rotationFormReflectY().invoke(form), "Rotation reflection Y"));
    }

    /**
     * Points.
     *
     * @param points the points
     * @return the flatten array
     */
    public static float[] flattenArray(final List<Point2> points) {
        final float[] values = new float[points.size() * 2];
        for (int index = 0; index < points.size(); index++) {
            values[index * 2] = points.get(index).x();
            values[index * 2 + 1] = points.get(index).y();
        }
        return values;
    }

    /**
     * Indices.
     *
     * @param indices the indices
     * @return the index array
     */
    public static int[] indexArray(final List<Integer> indices) {
        return indices.stream().mapToInt(Integer::intValue).toArray();
    }

    /**
     * Deformer source by id.
     *
     * @param model the model
     * @param modelSource the model source
     * @param id the id
     * @param identity the identity
     * @return the deformer source by id
     */
    public Object deformerSourceById(
            final String identity, final Object modelSource, final Object model, final DeformerId id) {
        currentGuard.requireCurrent(identity, model);
        final List<?> sources =
                list(handles().modelSourceAllDeformers().invoke(modelSource), "Editor Deformer source collection");
        for (Object source : sources) {
            if (id.value().equals(objectId(source))) {
                return source;
            }
        }
        return null;
    }

    /**
     * Part source.
     *
     * @param modelSource the model source
     * @param partSource the part source
     */
    public void requireCurrentPartSource(final Object modelSource, final Object partSource) {
        if (partSource == null) return;
        if (!containsPartSourceUnscoped(modelSource, partSource)) {
            throw stale("Part", partSourceIdForError(partSource));
        }
    }

    /**
     * Part source validated against the active read snapshot when a read scope is open.
     *
     * @param identity the identity
     * @param modelSource the model source
     * @param model the model
     * @param partSource the part source
     */
    public void requireCurrentPartSource(
            final String identity, final Object modelSource, final Object model, final Object partSource) {
        if (partSource == null) return;
        if (!containsPartSource(identity, modelSource, model, partSource)) {
            throw stale("Part", partSourceIdForError(partSource));
        }
    }

    boolean containsPartSourceUnscoped(final Object modelSource, final Object partSource) {
        final Object raw = handles().modelSourceParts().invoke(modelSource);
        if (!(raw instanceof List<?> parts)) {
            throw unavailable("Editor Part source collection is unavailable.");
        }
        for (Object candidate : parts) {
            if (candidate == partSource) {
                return true;
            }
        }
        return false;
    }

    private String partSourceIdForError(final Object partSource) {
        return handles().partSourceClass().isInstance(partSource)
                ? partId(partSource).value()
                : objectId(partSource);
    }

    /**
     * Require current deformer source.
     *
     * @param model the model
     * @param deformerSource the deformer source
     * @param modelSource the model source
     * @param identity the identity
     */
    public void requireCurrentDeformerSource(
            final String identity, final Object modelSource, final Object model, final Object deformerSource) {
        if (deformerSource == null) return;
        if (!containsDeformerSource(identity, modelSource, model, deformerSource)) {
            throw stale("Deformer", objectId(deformerSource));
        }
    }

    /**
     * Require current art mesh source.
     *
     * @param identity the identity
     * @param artMeshSource the art mesh source
     * @param model the model
     * @param modelSource the model source
     */
    public void requireCurrentArtMeshSource(
            final String identity, final Object modelSource, final Object model, final Object artMeshSource) {
        if (!containsArtMeshSource(identity, modelSource, model, artMeshSource)) {
            throw stale("ArtMesh", objectId(artMeshSource));
        }
    }

    /**
     * Label.
     *
     * @param value the value
     * @param label the label
     * @return the list
     */
    public static List<?> list(final Object value, final String label) {
        if (!(value instanceof List<?> list)) throw unavailable(label + " is unavailable.");
        return List.copyOf(list);
    }

    /**
     * Label.
     *
     * @param value the value
     * @param label the label
     * @return the iterable
     */
    public static List<?> iterable(final Object value, final String label) {
        if (!(value instanceof Iterable<?> iterable)) throw unavailable(label + " is unavailable.");
        final ArrayList<Object> copy = new ArrayList<>();
        iterable.forEach(copy::add);
        return List.copyOf(copy);
    }

    /**
     * Expected.
     *
     * @param values the values
     * @param expected the expected
     * @return the contains identity
     */
    public static boolean containsIdentity(final List<?> values, final Object expected) {
        for (Object value : values) if (value == expected) return true;
        return false;
    }

    /**
     * Label.
     *
     * @param label the label
     * @param value the value
     * @return the text
     */
    public static String text(final Object value, final String label) {
        final String result = string(value, label);
        if (result.isBlank()) throw unavailable(label + " is blank.");
        return result;
    }

    /**
     * Label.
     *
     * @param value the value
     * @param label the label
     * @return the string
     */
    public static String string(final Object value, final String label) {
        if (!(value instanceof String result)) throw unavailable(label + " is invalid.");
        return result;
    }

    /**
     * Label.
     *
     * @param value the value
     * @param label the label
     * @return the flag
     */
    public static boolean flag(final Object value, final String label) {
        if (!(value instanceof Boolean result)) throw unavailable(label + " is invalid.");
        return result;
    }

    /**
     * Label.
     *
     * @param value the value
     * @param label the label
     * @return the integer
     */
    public static int integer(final Object value, final String label) {
        if (!(value instanceof Integer result)) throw unavailable(label + " is invalid.");
        return result;
    }

    /**
     * Label.
     *
     * @param value the value
     * @param label the label
     * @return the number
     */
    public static float number(final Object value, final String label) {
        if (!(value instanceof Float result) || !Float.isFinite(result)) throw unavailable(label + " is invalid.");
        return result;
    }

    /**
     * Label.
     *
     * @param value the value
     * @param label the label
     * @return the floats
     */
    public static float[] floats(final Object value, final String label) {
        if (!(value instanceof float[] values)) throw unavailable(label + " is invalid.");
        final float[] copy = values.clone();
        for (float item : copy) if (!Float.isFinite(item)) throw unavailable(label + " contains a non-finite value.");
        return copy;
    }

    /**
     * Label.
     *
     * @param value the value
     * @param label the label
     * @return the ints
     */
    public static int[] ints(final Object value, final String label) {
        if (!(value instanceof int[] values)) throw unavailable(label + " is invalid.");
        return values.clone();
    }

    /**
     * Label.
     *
     * @param label the label
     * @param values the values
     * @return the points
     */
    public static List<Point2> points(final float[] values, final String label) {
        if (values.length % 2 != 0) throw unavailable(label + " does not contain XY pairs.");
        final ArrayList<Point2> points = new ArrayList<>(values.length / 2);
        for (int index = 0; index < values.length; index += 2) points.add(new Point2(values[index], values[index + 1]));
        return List.copyOf(points);
    }

    /**
     * Label.
     *
     * @param label the label
     * @param values the values
     * @param vertexCount the vertex count
     */
    public static void validateTriangleIndices(final int[] values, final int vertexCount, final String label) {
        if (values.length % 3 != 0) throw unavailable(label + " does not contain triangle triples.");
        for (int value : values)
            if (value < 0 || value >= vertexCount) throw unavailable(label + " contains an out-of-range vertex index.");
    }

    /**
     * Values.
     *
     * @param values the values
     * @return the boxed
     */
    public static List<Integer> boxed(final int[] values) {
        return java.util.Arrays.stream(values).boxed().toList();
    }

    /**
     * Points.
     *
     * @param points the points
     * @return the flatten
     */
    public static List<Float> flatten(final List<Point2> points) {
        final ArrayList<Float> values = new ArrayList<>(points.size() * 2);
        for (Point2 point : points) {
            values.add(point.x());
            values.add(point.y());
        }
        return List.copyOf(values);
    }

    /**
     * Values.
     *
     * @param values the values
     * @return the float sequence
     */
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

    /**
     * Values.
     *
     * @param values the values
     * @return the int sequence
     */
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

    /**
     * Feature.
     *
     * @param feature the feature
     * @return the unsupported
     */
    public static UnsupportedOperationException unsupported(final String feature) {
        return new UnsupportedOperationException(feature + " is unavailable without verified Editor semantics.");
    }

    /**
     * Message.
     *
     * @param message the message
     * @return the unavailable
     */
    public static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    /**
     * Id.
     *
     * @param id the id
     * @param kind the kind
     * @return the stale
     */
    public static IllegalStateException stale(final String kind, final String id) {
        return new IllegalStateException(kind + " reference is stale: " + id);
    }

    /**
     * Id.
     *
     * @param identity the identity
     * @param id the id
     * @return the evaluated
     */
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

    /**
     * Derives an ArtPath's legacy blend mode from its host color composition.
     *
     * @param artPathSource the art path source
     * @return the art path blend mode
     */
    public dev.turboism.sdk.cubism.model.BlendMode artPathBlendMode(final Object artPathSource) {
        return handles().composition.artPathBlendMode(artPathSource);
    }

    /**
     * Decodes this ArtPath's host color composition.
     *
     * @param artPathSource the art path source
     * @return the art path color composition
     */
    public dev.turboism.sdk.cubism.model.ColorComposition artPathColorComposition(final Object artPathSource) {
        return handles().composition.artPathColorComposition(artPathSource);
    }

    /**
     * Active read snapshot.
     *
     * @param identity the identity
     * @param modelSource the model source
     * @param model the model
     * @return the active read snapshot
     */
    public abstract ReadSnapshotState activeReadSnapshot(
            final String identity, final Object modelSource, final Object model);

    /**
     * Model.
     *
     * @param model the model
     * @param identity the identity
     */
    public abstract void requireCurrent(final String identity, final Object model);

    /**
     * Model.
     *
     * @param model the model
     * @param source the source
     * @param identity the identity
     * @return the art meshes
     */
    public abstract List<ObjectRef> artMeshes(final String identity, final Object source, final Object model);

    /**
     * Model.
     *
     * @param model the model
     * @param source the source
     * @param identity the identity
     * @return the deformer refs
     */
    public abstract List<DeformerRef> deformerRefs(final String identity, final Object source, final Object model);

    /**
     * Checks whether the given ArtMesh native source belongs to the active model, using the active
     * read-snapshot identity index when a read scope is open.
     *
     * @param identity the identity
     * @param modelSource the model source
     * @param model the model
     * @param artMeshSource the ArtMesh native source
     * @return {@code true} if the ArtMesh source belongs to the active model
     */
    public abstract boolean containsArtMeshSource(
            final String identity, final Object modelSource, final Object model, final Object artMeshSource);

    /**
     * Checks whether the given Deformer native source belongs to the active model, using the active
     * read-snapshot identity index when a read scope is open.
     *
     * @param identity the identity
     * @param modelSource the model source
     * @param model the model
     * @param deformerSource the Deformer native source
     * @return {@code true} if the Deformer source belongs to the active model
     */
    public abstract boolean containsDeformerSource(
            final String identity, final Object modelSource, final Object model, final Object deformerSource);

    /**
     * Checks whether the given Part native source belongs to the active model, using the active
     * read-snapshot identity index when a read scope is open.
     *
     * @param identity the identity
     * @param modelSource the model source
     * @param model the model
     * @param partSource the Part native source
     * @return {@code true} if the Part source belongs to the active model
     */
    public abstract boolean containsPartSource(
            final String identity, final Object modelSource, final Object model, final Object partSource);

    record ArtMeshSnapshot(List<?> sources, IdentityHashMap<Object, Object> instancesBySource) {
        boolean contains(final Object source) {
            return instancesBySource.containsKey(source);
        }

        Object instance(final Object source) {
            return instancesBySource.get(source);
        }
    }

    record DeformerSnapshot(
            List<?> sources,
            IdentityHashMap<Object, Object> instancesBySource,
            IdentityHashMap<Object, Kind> kindsBySource) {
        boolean contains(final Object source) {
            return instancesBySource.containsKey(source);
        }

        Object instance(final Object source) {
            return instancesBySource.get(source);
        }

        Kind kind(final Object source) {
            return kindsBySource.get(source);
        }
    }

    record GlueSnapshot(List<?> sources, IdentityHashMap<Object, Boolean> sourceIdentities) {
        boolean contains(final Object source) {
            return sourceIdentities.containsKey(source);
        }
    }

    record ArtPathSnapshot(List<?> sources, IdentityHashMap<Object, Integer> indexBySource) {
        boolean contains(final Object source) {
            return indexBySource.containsKey(source);
        }

        Integer index(final Object source) {
            return indexBySource.get(source);
        }
    }
}
