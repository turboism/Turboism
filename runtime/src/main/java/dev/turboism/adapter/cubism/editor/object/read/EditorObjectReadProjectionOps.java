package dev.turboism.adapter.cubism.editor.object.read;

import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpGrid;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Geometry, value conversion, and host source/form read projection collaborator for Cubism Editor
 * object reads.
 */
public final class EditorObjectReadProjectionOps {

    /** Label for ArtMesh UV validation errors. */
    public static final String UV_LABEL = "Editor ArtMesh UVs";

    /** Label for red color channel validation errors. */
    public static final String RED = "red";

    /** Label for green color channel validation errors. */
    public static final String GREEN = "green";

    /** Label for blue color channel validation errors. */
    public static final String BLUE = "blue";

    /** Label for alpha color channel validation errors. */
    public static final String ALPHA = "alpha";

    /** Diagnostic component name for texture pixel reads. */
    public static final String DIAGNOSTIC_COMPONENT = "EditorTexturePixels";

    /** Affine components the host's {@code CAffine.getMatrix()} returns, in x/y interleaved order. */
    public static final int AFFINE_COMPONENT_COUNT = 6;

    /** Smallest determinant an invertible raw-01 to cached-01 transform can have. */
    public static final double MINIMUM_INVERTIBLE_DETERMINANT = 1.0e-12;

    /** Maximum pixels for a single native texture or atlas raster (16384 x 16384). */
    public static final long MAX_TEXTURE_PIXELS = 16384L * 16384L;

    private final EditorObjectReadSessionContext context;

    /**
     * Creates a new read projection collaborator.
     *
     * @param context shared read session context
     */
    public EditorObjectReadProjectionOps(final EditorObjectReadSessionContext context) {
        this.context = Objects.requireNonNull(context, "context");
    }

    /**
     * Reports a diagnostic debug message for texture-pixel reads.
     *
     * @param message diagnostic message
     */
    public static void diagnoseTextureRead(final String message) {
        RuntimeDiagnostics.debug(DIAGNOSTIC_COMPONENT, message);
    }

    /**
     * Reports a diagnostic info message for editor object read projections.
     *
     * @param component diagnostic component name
     * @param message diagnostic message
     */
    public static void diagnoseInfo(final String component, final String message) {
        RuntimeDiagnostics.info(component, message);
    }

    /**
     * Reads a host float color object into an SDK {@link Color}.
     *
     * @param hostColor native float color object
     * @return decoded SDK color
     */
    public Color readColor(final Object hostColor) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        return new Color(
                number(handles.floatColorRed().invoke(hostColor), RED),
                number(handles.floatColorGreen().invoke(hostColor), GREEN),
                number(handles.floatColorBlue().invoke(hostColor), BLUE),
                number(handles.floatColorAlpha().invoke(hostColor), ALPHA));
    }

    /**
     * Transforms a single 2D point through the prebound deformer coordinate transform handle.
     *
     * @param deformerInstance live host deformer instance
     * @param localToCanvas {@code true} for local-to-canvas, {@code false} for canvas-to-local
     * @param src two-element source coordinate array
     * @param dst two-element destination coordinate array
     */
    public void transformDeformerPoint(
            final Object deformerInstance, final boolean localToCanvas, final float[] src, final float[] dst) {
        if (localToCanvas) {
            context.handles().deformerTransformLocalToCanvas().invoke(deformerInstance, src, dst, 1, 0, 2);
        } else {
            context.handles().deformerTransformCanvasToLocal().invoke(deformerInstance, src, dst, 1, 0, 2);
        }
    }

    /**
     * Reads the identifier of a host Part source.
     *
     * @param partSource host Part source
     * @return part identifier
     */
    public PartId partId(final Object partSource) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final Object id = handles.partSourceId().invoke(partSource);
        return new PartId(text(handles.partIdValue().invoke(id), "Editor Part ID"));
    }

    /**
     * Reads the target deformer source of a parameter-controllable source.
     *
     * @param objectSource host object source
     * @return target deformer source, or {@code null}
     */
    public Object targetDeformerSource(final Object objectSource) {
        return context.handles()
                .parameterControllableSourceTargetDeformerSource()
                .invoke(objectSource);
    }

    /**
     * Reads the string value of a host GUID object.
     *
     * @param guid host GUID object
     * @return non-blank GUID string
     */
    public String guidValue(final Object guid) {
        return text(context.handles().guidValue().invoke(guid), "Editor GUID");
    }

    /**
     * Reads the GUID text of a native model source object through the prebound handle table.
     *
     * @param source the native source object
     * @return the GUID text
     */
    public String sourceGuid(final Object source) {
        return guidValue(context.handles().artMeshSourceGuid().invoke(source));
    }

    /**
     * Resolves parameter indices for the given parameter IDs against the active model.
     *
     * @param model live host model
     * @param ids parameter identifiers to locate
     * @return parameter indices in matching order
     */
    public List<Integer> parameterIndices(final Object model, final List<ParameterId> ids) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final Object parameterSet = handles.modelParameterSet().invoke(model);
        final List<?> parameters =
                list(handles.parameterSetParameters().invoke(parameterSet), "Editor parameter collection");
        final HashMap<String, Integer> indices = new HashMap<>();
        for (int index = 0; index < parameters.size(); index++) {
            final Object parameter = parameters.get(index);
            if (!handles.parameterClass().isInstance(parameter)) {
                throw unavailable("Editor parameter collection contains an invalid value.");
            }
            final String id =
                    text(handles.idValue().invoke(handles.parameterId().invoke(parameter)), "Editor parameter ID");
            if (indices.put(id, index) != null) {
                throw unavailable("Editor parameter identifiers are not unique.");
            }
        }
        return ids.stream()
                .map(id -> {
                    final Integer index = indices.get(id.value());
                    if (index == null) {
                        throw unavailable("Editor parameter binding targets an absent parameter.");
                    }
                    return index;
                })
                .toList();
    }

    /**
     * Reads the host glue target ArtMesh source using the specified selector alias.
     *
     * @param glueSource host glue source
     * @param alias glue target selector alias
     * @return target ArtMesh source
     */
    public Object glueTargetSource(final Object glueSource, final String alias) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final VerifiedMethodCallSite site =
                switch (alias) {
                    case "cubism.editor-model.glue-source.target-art-mesh-a" -> handles.glueSourceTargetArtMeshA();
                    case "cubism.editor-model.glue-source.target-art-mesh-b" -> handles.glueSourceTargetArtMeshB();
                    default -> throw resolutionUnavailable(alias);
                };
        final Object target = site.invoke(glueSource);
        if (target == null) {
            throw unavailable("Editor Glue target ArtMesh is unavailable.");
        }
        return target;
    }

    /**
     * Reads the identifier string of a parameter-controllable host source.
     *
     * @param source host object source
     * @return object identifier string
     */
    public String objectId(final Object source) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final Object id = handles.parameterControllableSourceId().invoke(source);
        return text(handles.idValue().invoke(id), "Editor object ID");
    }

    /**
     * Reads the display name of a host source, falling back to its identifier.
     *
     * @param source host object source
     * @param id fallback identifier
     * @return display name or fallback id
     */
    public String objectName(final Object source, final String id) {
        return localObjectName(source).orElse(id);
    }

    /**
     * Reads the optional local display name of a host source.
     *
     * @param source host object source
     * @return local name if non-blank
     */
    public Optional<String> localObjectName(final Object source) {
        final Object value =
                context.handles().parameterControllableSourceLocalName().invoke(source);
        if (value == null) {
            return Optional.empty();
        }
        if (!(value instanceof String name)) {
            throw unavailable("Editor object name is invalid.");
        }
        return name.isBlank() ? Optional.empty() : Optional.of(name);
    }

    /**
     * Reads a boolean flag from a host source via the given selector alias.
     *
     * @param alias verified selector alias
     * @param source host object source
     * @param label diagnostic error label
     * @return boolean flag value
     */
    public boolean sourceFlag(final String alias, final Object source, final String label) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final VerifiedMethodCallSite site =
                switch (alias) {
                    case "cubism.editor-model.parameter-controllable-source.visible" ->
                        handles.parameterControllableSourceVisible();
                    case "cubism.editor-model.parameter-controllable-source.locked" ->
                        handles.parameterControllableSourceLocked();
                    case "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy" ->
                        handles.parameterControllableSourceVisibleInHierarchy();
                    case "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy" ->
                        handles.parameterControllableSourceLockedInHierarchy();
                    case "cubism.editor-model.art-mesh-source.inverted-mask" -> handles.artMeshSourceInvertedMask();
                    case "cubism.editor-model.art-mesh-source.culling" -> handles.artMeshSourceCulling();
                    default -> throw resolutionUnavailable(alias);
                };
        return flag(site.invoke(source), label);
    }

    /**
     * Reads a boolean flag from a host source via a prebound call site.
     *
     * @param site prebound method call site
     * @param source host object source
     * @param label diagnostic error label
     * @return boolean flag value
     */
    public boolean sourceFlag(final VerifiedMethodCallSite site, final Object source, final String label) {
        return flag(site.invoke(source), label);
    }

    /**
     * Reads the current keyform of a live ArtMesh instance.
     *
     * @param instance live ArtMesh instance
     * @return current keyform object
     */
    public Object artMeshForm(final Object instance) {
        final Object form = context.handles().artMeshCurrentKeyform().invoke(instance);
        if (form == null) {
            throw unavailable("Editor ArtMesh current keyform is unavailable.");
        }
        return form;
    }

    /**
     * Reads the current keyform of a live Deformer instance.
     *
     * @param instance live Deformer instance
     * @return current keyform object
     */
    public Object deformerForm(final Object instance) {
        final Object form = context.handles().deformerCurrentKeyform().invoke(instance);
        if (form == null) {
            throw unavailable("Editor Deformer current keyform is unavailable.");
        }
        return form;
    }

    /**
     * Reads ArtMesh geometry (positions, UVs, triangle indices) from a source and live instance.
     *
     * @param source host ArtMesh source
     * @param instance live ArtMesh instance
     * @return validated ArtMesh geometry
     */
    public ArtMeshGeometry geometry(final Object source, final Object instance) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final float[] positions =
                floats(handles.artMeshFormPositions().invoke(artMeshForm(instance)), "Editor ArtMesh positions");
        final float[] uvs = floats(handles.artMeshSourceUvs().invoke(source), UV_LABEL);
        final int[] indices = ints(handles.artMeshSourceIndices().invoke(source), "Editor ArtMesh indices");
        final List<Point2> positionPoints = points(positions, "ArtMesh positions");
        final List<Point2> uvPoints = points(uvs, "ArtMesh UVs");
        if (positionPoints.size() != uvPoints.size()) {
            throw unavailable("Editor ArtMesh positions and UVs have different vertex counts.");
        }
        validateTriangleIndices(indices, positionPoints.size(), "Editor ArtMesh indices");
        return new ArtMeshGeometry(positionPoints, uvPoints, boxed(indices));
    }

    /**
     * Reads Warp Deformer grid geometry from a source and live instance.
     *
     * @param source host Warp source
     * @param instance live Warp instance
     * @return warp grid
     */
    public WarpGrid warpGrid(final Object source, final Object instance) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final int rows = integer(handles.warpSourceRow().invoke(source), "Editor Warp row count");
        final int columns = integer(handles.warpSourceCol().invoke(source), "Editor Warp column count");
        final boolean quad = flag(handles.warpSourceQuadTransform().invoke(source), "Editor Warp quad-transform flag");
        final float[] positions =
                floats(handles.warpFormPositions().invoke(deformerForm(instance)), "Editor Warp control points");
        return new WarpGrid(rows, columns, quad, points(positions, "Warp control points"));
    }

    /**
     * Reads Rotation Deformer form values from a live instance.
     *
     * @param instance live Rotation Deformer instance
     * @return rotation deformer form
     */
    public RotationDeformerForm rotationForm(final Object instance) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final Object form = deformerForm(instance);
        return new RotationDeformerForm(
                number(handles.rotationFormAngle().invoke(form), "Rotation angle"),
                number(handles.rotationFormOriginX().invoke(form), "Rotation origin X"),
                number(handles.rotationFormOriginY().invoke(form), "Rotation origin Y"),
                number(handles.rotationFormScale().invoke(form), "Rotation scale"),
                flag(handles.rotationFormReflectX().invoke(form), "Rotation reflection X"),
                flag(handles.rotationFormReflectY().invoke(form), "Rotation reflection Y"));
    }

    /**
     * Locates a deformer source by identifier on the active model source.
     *
     * @param identity document identity
     * @param modelSource host model source
     * @param model live host model
     * @param id deformer identifier
     * @return matching deformer source, or {@code null}
     */
    public Object deformerSourceById(
            final String identity, final Object modelSource, final Object model, final DeformerId id) {
        context.requireCurrent(identity, model);
        final List<?> sources = list(
                context.handles().modelSourceAllDeformers().invoke(modelSource), "Editor Deformer source collection");
        for (Object source : sources) {
            if (id.value().equals(objectId(source))) {
                return source;
            }
        }
        return null;
    }

    /**
     * Checks whether the given Part source is present in the model source without using a read scope.
     *
     * @param modelSource host model source
     * @param partSource host Part source
     * @return {@code true} if present by identity
     */
    public boolean containsPartSourceUnscoped(final Object modelSource, final Object partSource) {
        final Object raw = context.handles().modelSourceParts().invoke(modelSource);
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

    /**
     * Resolves a Part source identifier string for stale-reference error messages.
     *
     * @param partSource host Part source
     * @return identifier string
     */
    public String partSourceIdForError(final Object partSource) {
        return context.handles().partSourceClass().isInstance(partSource)
                ? partId(partSource).value()
                : objectId(partSource);
    }

    /**
     * Reads the parent Part identifier of a host object source.
     *
     * @param objectSource host object source
     * @return parent Part identifier, if any
     */
    public Optional<PartId> parentPartId(final Object objectSource) {
        final Object parent = parentPartSource(objectSource);
        return parent == null ? Optional.empty() : Optional.of(partId(parent));
    }

    /**
     * Reads the parent Part index of a host object source within the model source.
     *
     * @param modelSource host model source
     * @param objectSource host object source
     * @return parent Part index, or {@code -1} if unparented
     */
    public int parentPartIndex(final Object modelSource, final Object objectSource) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final Object parent = parentPartSource(objectSource);
        if (parent == null) {
            return -1;
        }
        final List<?> parts = list(handles.modelSourceParts().invoke(modelSource), "Editor Part source collection");
        for (int index = 0; index < parts.size(); index++) {
            final Object candidate = parts.get(index);
            if (!handles.partSourceClass().isInstance(candidate)) {
                throw unavailable("Editor Part source type is invalid.");
            }
            if (candidate == parent) {
                return index;
            }
        }
        throw unavailable("Editor object parent Part is outside the active model.");
    }

    /**
     * Reads the validated parent Part source of a host object source.
     *
     * @param objectSource host object source
     * @return parent Part source, or {@code null}
     */
    public Object parentPartSource(final Object objectSource) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final Object parent = handles.partSourceParent().invoke(objectSource);
        if (parent != null && !handles.partSourceClass().isInstance(parent)) {
            throw unavailable("Editor object parent Part is invalid.");
        }
        return parent;
    }

    /**
     * Flattens a list of 2D points into an interleaved float array.
     *
     * @param points 2D points
     * @return interleaved XY float array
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
     * Converts boxed integer indices into a primitive int array.
     *
     * @param indices boxed indices
     * @return primitive int array
     */
    public static int[] indexArray(final List<Integer> indices) {
        return indices.stream().mapToInt(Integer::intValue).toArray();
    }

    /**
     * Validates that a host value is a {@link List} and returns an immutable copy.
     *
     * @param value host value
     * @param label diagnostic label
     * @return immutable list copy
     */
    public static List<?> list(final Object value, final String label) {
        if (!(value instanceof List<?> list)) {
            throw unavailable(label + " is unavailable.");
        }
        return List.copyOf(list);
    }

    /**
     * Validates that a host value is an {@link Iterable} and returns an immutable list copy.
     *
     * @param value host value
     * @param label diagnostic label
     * @return immutable list copy
     */
    public static List<?> iterable(final Object value, final String label) {
        if (!(value instanceof Iterable<?> iterable)) {
            throw unavailable(label + " is unavailable.");
        }
        final ArrayList<Object> copy = new ArrayList<>();
        iterable.forEach(copy::add);
        return List.copyOf(copy);
    }

    /**
     * Checks whether a list contains the expected object by reference identity.
     *
     * @param values candidate list
     * @param expected target reference
     * @return {@code true} if present by {@code ==}
     */
    public static boolean containsIdentity(final List<?> values, final Object expected) {
        for (Object value : values) {
            if (value == expected) {
                return true;
            }
        }
        return false;
    }

    /**
     * Validates that a host value is a non-blank {@link String}.
     *
     * @param value host value
     * @param label diagnostic label
     * @return non-blank string
     */
    public static String text(final Object value, final String label) {
        final String result = string(value, label);
        if (result.isBlank()) {
            throw unavailable(label + " is blank.");
        }
        return result;
    }

    /**
     * Validates that a host value is a {@link String}.
     *
     * @param value host value
     * @param label diagnostic label
     * @return string value
     */
    public static String string(final Object value, final String label) {
        if (!(value instanceof String result)) {
            throw unavailable(label + " is invalid.");
        }
        return result;
    }

    /**
     * Validates that a host value is a {@link Boolean}.
     *
     * @param value host value
     * @param label diagnostic label
     * @return boolean value
     */
    public static boolean flag(final Object value, final String label) {
        if (!(value instanceof Boolean result)) {
            throw unavailable(label + " is invalid.");
        }
        return result;
    }

    /**
     * Validates that a host value is an {@link Integer}.
     *
     * @param value host value
     * @param label diagnostic label
     * @return int value
     */
    public static int integer(final Object value, final String label) {
        if (!(value instanceof Integer result)) {
            throw unavailable(label + " is invalid.");
        }
        return result;
    }

    /**
     * Validates that a host value is a finite {@link Float}.
     *
     * @param value host value
     * @param label diagnostic label
     * @return finite float value
     */
    public static float number(final Object value, final String label) {
        if (!(value instanceof Float result) || !Float.isFinite(result)) {
            throw unavailable(label + " is invalid.");
        }
        return result;
    }

    /**
     * Validates that a host value is a finite {@code float[]} and returns a defensive copy.
     *
     * @param value host value
     * @param label diagnostic label
     * @return cloned finite float array
     */
    public static float[] floats(final Object value, final String label) {
        if (!(value instanceof float[] values)) {
            throw unavailable(label + " is invalid.");
        }
        final float[] copy = values.clone();
        for (float item : copy) {
            if (!Float.isFinite(item)) {
                throw unavailable(label + " contains a non-finite value.");
            }
        }
        return copy;
    }

    /**
     * Validates that a host value is an {@code int[]} and returns a defensive copy.
     *
     * @param value host value
     * @param label diagnostic label
     * @return cloned int array
     */
    public static int[] ints(final Object value, final String label) {
        if (!(value instanceof int[] values)) {
            throw unavailable(label + " is invalid.");
        }
        return values.clone();
    }

    /**
     * Converts an interleaved XY float array into an immutable list of {@link Point2}.
     *
     * @param values interleaved XY floats
     * @param label diagnostic label
     * @return immutable list of points
     */
    public static List<Point2> points(final float[] values, final String label) {
        if (values.length % 2 != 0) {
            throw unavailable(label + " does not contain XY pairs.");
        }
        final ArrayList<Point2> points = new ArrayList<>(values.length / 2);
        for (int index = 0; index < values.length; index += 2) {
            points.add(new Point2(values[index], values[index + 1]));
        }
        return List.copyOf(points);
    }

    /**
     * Validates triangle index triples against the supplied vertex count.
     *
     * @param values triangle index array
     * @param vertexCount valid vertex upper bound
     * @param label diagnostic label
     */
    public static void validateTriangleIndices(final int[] values, final int vertexCount, final String label) {
        if (values.length % 3 != 0) {
            throw unavailable(label + " does not contain triangle triples.");
        }
        for (int value : values) {
            if (value < 0 || value >= vertexCount) {
                throw unavailable(label + " contains an out-of-range vertex index.");
            }
        }
    }

    /**
     * Boxes a primitive int array into an immutable list of {@link Integer}.
     *
     * @param values primitive int array
     * @return boxed list
     */
    public static List<Integer> boxed(final int[] values) {
        return Arrays.stream(values).boxed().toList();
    }

    /**
     * Flattens a list of {@link Point2} into an immutable list of boxed floats.
     *
     * @param points 2D points
     * @return flattened float list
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
     * Wraps a list of floats in an immutable {@link FloatSequence}.
     *
     * @param values float values
     * @return float sequence
     */
    public static FloatSequence floatSequence(final List<Float> values) {
        final float[] copy = new float[values.size()];
        for (int index = 0; index < copy.length; index++) {
            copy[index] = values.get(index);
        }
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
     * Wraps a list of integers in an immutable {@link IntSequence}.
     *
     * @param values integer values
     * @return int sequence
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
     * Creates an {@link UnsupportedOperationException} for an unverified feature.
     *
     * @param feature feature label
     * @return exception instance
     */
    public static UnsupportedOperationException unsupported(final String feature) {
        return new UnsupportedOperationException(feature + " is unavailable without verified Editor semantics.");
    }

    /**
     * Creates an {@link IllegalStateException} for unavailable host state.
     *
     * @param message error message
     * @return exception instance
     */
    public static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    /**
     * Creates an {@link IllegalStateException} for a stale editor object reference.
     *
     * @param kind object kind label
     * @param id object identifier
     * @return exception instance
     */
    public static IllegalStateException stale(final String kind, final String id) {
        return new IllegalStateException(kind + " reference is stale: " + id);
    }

    private static VerifiedAccessException resolutionUnavailable(final String alias) {
        return new VerifiedAccessException(
                alias,
                VerifiedAccessException.FailureKind.RESOLUTION,
                "Verified host selector is unavailable in the access plan.",
                null);
    }
}
