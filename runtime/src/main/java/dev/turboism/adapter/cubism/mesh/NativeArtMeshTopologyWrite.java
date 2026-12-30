package dev.turboism.adapter.cubism.mesh;

import static dev.turboism.adapter.cubism.mesh.NativeMeshMirrorReflectionOps.NO_PARAMS;
import static dev.turboism.adapter.cubism.mesh.NativeMeshMirrorReflectionOps.call;
import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.NativeAutoMeshOptions;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Bridges ArtMesh topology replacement, native Auto-Mesh generation, contour-fit,
 * auto-connect triangulation, and mesh reset to the Editor's own editable-mesh and
 * generator extensions.
 */
public final class NativeArtMeshTopologyWrite {

    private static final String EXTENSIONS = "cubism.editor-model.parameter-controllable-source.extensions";
    private static final String EDITABLE_MESH_EXTENSION_CLASS = "cubism.editor-model.editable-mesh-extension.class";
    private static final String EDITABLE_MESH_EXTENSION_MESH = "cubism.editor-model.editable-mesh-extension.mesh";
    private static final String SOURCE_POSITIONS = "cubism.editor-model.art-mesh-source.positions";
    private static final String SOURCE_UVS = "cubism.editor-model.art-mesh-source.uvs";
    private static final String SET_SOURCE_UVS = "cubism.editor-model.art-mesh-source.set-uvs";

    private static final String MESH_GENERATOR_EXTENSION = hostSymbol("meshGeneratorExtension.class");
    private static final String KOTLIN_UNIT_CLASS = hostSymbol("meshGeneratorExtension.kotlinUnitClass");
    private static final String KOTLIN_UNIT_INSTANCE = hostSymbol("meshGeneratorExtension.kotlinUnitInstance");
    private static final String UPDATED_DIRECTLY_EVENT = hostSymbol("meshGeneratorExtension.updatedDirectly");
    private static final String UPDATE_MESH_METHOD = hostSymbol("meshGeneratorExtension.updateMesh");
    private static final String GET_MESH_GENERATE_SETTING_METHOD = hostSymbol("meshGeneratorExtension.getSetting");
    private static final String GET_COMPLETE_PACK_METHOD = hostSymbol("meshGeneratorExtension.getCompletePack");
    private static final String APP_CONTROLLER_CLASS = hostSymbol("appControllerClass");
    private static final String APP_INSTANCE_GETTER = hostSymbol("appInstanceGetter");

    private static final String SET_OUTER_DENSITY = hostSymbol("meshGenerateSetting.setOuterDensity");
    private static final String SET_INNER_DENSITY = hostSymbol("meshGenerateSetting.setInnerDensity");
    private static final String SET_MARGIN = hostSymbol("meshGenerateSetting.setMargin");
    private static final String SET_INNER_MARGIN = hostSymbol("meshGenerateSetting.setInnerMargin");
    private static final String SET_MIN_MARGIN = hostSymbol("meshGenerateSetting.setMinMargin");
    private static final String SET_DENSITY_SCALE = hostSymbol("meshGenerateSetting.setDensityScale");
    private static final String SET_MIN_BOUNDS_PT = hostSymbol("meshGenerateSetting.setMinBoundsPt");
    private static final String SET_THRESHOLD_ALPHA = hostSymbol("meshGenerateSetting.setThresholdAlpha");

    private static final String EDITABLE_MESH_AUTO_CONNECT_DEFAULT = hostSymbol("editableMesh.autoConnectDefault");
    private static final String EDITABLE_MESH_GET_POINTS = hostSymbol("editableMesh.getPoints");

    private static final int TRIANGLE_VERTICES = 3;
    private static final int UPDATE_MESH_ARITY_51 = 2;
    private static final int UPDATE_MESH_ARITY_50 = 3;
    private static final int AUTO_CONNECT_DEFAULT_ARITY = 6;
    private static final int AUTO_CONNECT_DEFAULT_PROGRESS_MASK = 1 << 2;
    private static final int MIN_TRIANGLE_VERTICES = 3;
    private static final int[] QUAD_INDICES = {0, 1, 2, 0, 2, 3};

    /** Tight contour-fit options with no interior grid subdivision. */
    private static final NativeAutoMeshOptions CONTOUR_FIT_OPTIONS =
            new NativeAutoMeshOptions(25, 0, 0, 0, 0, 1.0f, 3, 0);

    private NativeArtMeshTopologyWrite() {}

    /**
     * Rebuilds an ArtMesh source and its editable-mesh extension through the Editor's native
     * source-update action when the host exposes both.
     *
     * @return {@code true} when the native editable-mesh path applied the geometry, or {@code false}
     *     when the host does not expose the editable-mesh extension or source-update action
     * @param resolver the resolver
     * @param source the source
     * @param pointsXY the points xy
     * @param uvs the uvs
     * @param triangleIndices the triangle indices
     */
    public static boolean tryReplaceTopology(
            final VerifiedMemberResolver resolver,
            final Object source,
            final float[] pointsXY,
            final float[] uvs,
            final int[] triangleIndices) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(pointsXY, "pointsXY");
        Objects.requireNonNull(uvs, "uvs");
        Objects.requireNonNull(triangleIndices, "triangleIndices");
        try (GeneratedEditorMeshCallSites handles = GeneratedEditorMeshCallSites.bind(resolver)) {
            final Object editableMesh = findEditableMesh(handles, source);
            if (editableMesh == null) {
                return false;
            }
            try {
                NativeAutoMeshWrite.sourceUpdateAction(source.getClass(), editableMesh.getClass());
            } catch (ReflectiveOperationException absent) {
                return false;
            }
            final int vertexCount = pointsXY.length / 2;
            final int[] edgePairs = uniqueEdges(triangleIndices, vertexCount);
            try {
                NativeAutoMeshWrite.fireTopologyWillChange(source);
                NativeAutoMeshWrite.verifySource(source, false);
                NativeAutoMeshWrite.applyToSource(source, editableMesh, pointsXY, edgePairs);
                handles.artMeshSourceSetUvs().invoke(source, uvs.clone());
                verifyAfterReplace(source);
                NativeAutoMeshWrite.publishSourceChange(source, null);
                return true;
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(
                        "Native ArtMesh topology replacement failed: " + failure.getMessage(), failure);
            }
        }
    }

    /**
     * Runs Cubism's native texture-contour Auto-Mesh generator synchronously for one ArtMesh source
     * using a named preset ({@code "light"}, {@code "standard"}, {@code "heavy"}, or {@code "deformation"}).
     *
     * @return {@code true} when the native generator completed, or {@code false} when the ArtMesh has
     *     no compatible texture input
     * @param resolver the resolver
     * @param source the source
     * @param preset the preset
     * @throws IllegalArgumentException when {@code preset} is unknown
     * @throws UnsupportedOperationException when the host does not expose {@code CMeshGeneratorExtension}
     */
    public static boolean autoGenerateNativeMesh(
            final VerifiedMemberResolver resolver, final Object source, final String preset) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(source, "source");
        return autoGenerateNativeMesh(resolver, source, NativeAutoMeshOptions.forPreset(preset));
    }

    /**
     * Runs Cubism's native texture-contour Auto-Mesh generator synchronously for one ArtMesh source
     * using explicit {@link NativeAutoMeshOptions}.
     *
     * @param resolver verified host member resolver
     * @param source target native ArtMesh source object
     * @param options explicit native auto-mesh generation options
     * @return {@code true} when the native generator completed, or {@code false} when the ArtMesh has
     *     no compatible texture input
     * @throws UnsupportedOperationException when the host does not expose {@code CMeshGeneratorExtension}
     */
    public static boolean autoGenerateNativeMesh(
            final VerifiedMemberResolver resolver, final Object source, final NativeAutoMeshOptions options) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(options, "options");
        final Object generator = findMeshGeneratorExtension(resolver, source);
        if (generator == null) {
            throw new UnsupportedOperationException("Native Cubism Auto-Mesh generator extension is unavailable.");
        }
        try {
            final Object nativeSetting = call(generator, GET_MESH_GENERATE_SETTING_METHOD, NO_PARAMS);
            if (nativeSetting == null) {
                throw new UnsupportedOperationException("Native MeshGenerateSetting is unavailable.");
            }
            applyOptions(nativeSetting, options);
            final Method updateMesh = findUpdateMeshMethod(generator.getClass());
            final AtomicBoolean completed = new AtomicBoolean(false);
            final int arity = updateMesh.getParameterCount();
            final Object[] invokeArgs;
            if (arity == UPDATE_MESH_ARITY_51) {
                final Object eventValue = resolveUpdatedDirectlyEvent(updateMesh.getParameterTypes()[0]);
                final Object callback = createCompletionCallback(
                        updateMesh.getParameterTypes()[1], generator.getClass().getClassLoader(), completed);
                invokeArgs = new Object[] {eventValue, callback};
            } else {
                final Object pack = resolveCompletePack(generator.getClass().getClassLoader());
                if (pack == null) {
                    throw new UnsupportedOperationException(
                            "Native Cubism Auto-Mesh requires CECompletePack on this Cubism version.");
                }
                final Object eventValue = resolveUpdatedDirectlyEvent(updateMesh.getParameterTypes()[1]);
                final Object callback = createCompletionCallback(
                        updateMesh.getParameterTypes()[2], generator.getClass().getClassLoader(), completed);
                invokeArgs = new Object[] {pack, eventValue, callback};
            }
            NativeAutoMeshWrite.fireTopologyWillChange(source);
            HostHandleBinder.invokeMethod(updateMesh, generator, invokeArgs);
            if (!completed.get()) {
                return false;
            }
            verifyAfterReplace(source);
            NativeAutoMeshWrite.publishSourceChange(source, null);
            return true;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Native Auto-Mesh generation failed: " + failure.getMessage(), failure);
        }
    }

    /**
     * Fits one ArtMesh source's contour to its bound texture without requiring UI selection.
     *
     * @param resolver verified host member resolver
     * @param source target native ArtMesh source object
     * @return {@code true} when contour-fit updated the mesh, or {@code false} when the ArtMesh has
     *     no compatible texture input
     * @throws UnsupportedOperationException when the host does not expose {@code CMeshGeneratorExtension}
     */
    public static boolean fitArtMeshContour(final VerifiedMemberResolver resolver, final Object source) {
        return autoGenerateNativeMesh(resolver, source, CONTOUR_FIT_OPTIONS);
    }

    /**
     * Runs Cubism's native {@code GEditableMesh2.autoConnect} triangulation on one ArtMesh source
     * without requiring UI selection.
     *
     * @param resolver verified host member resolver
     * @param source target native ArtMesh source object
     * @return {@code true} when auto-connect triangulated the mesh, or {@code false} when the mesh has
     *     fewer than three vertices
     * @throws UnsupportedOperationException when the host does not expose the editable-mesh extension
     *     or {@code autoConnect$default}
     */
    public static boolean autoConnectMesh(final VerifiedMemberResolver resolver, final Object source) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(source, "source");
        final Object editableMesh = findEditableMesh(resolver, source);
        if (editableMesh == null) {
            throw new UnsupportedOperationException("Native ArtMesh editable-mesh extension is unavailable.");
        }
        try {
            final Object pointsObj = call(editableMesh, EDITABLE_MESH_GET_POINTS, NO_PARAMS);
            if (pointsObj instanceof Collection<?> points && points.size() < MIN_TRIANGLE_VERTICES) {
                return false;
            }
            final Method autoConnectDefault = findAutoConnectDefaultMethod(editableMesh.getClass());
            NativeAutoMeshWrite.fireTopologyWillChange(source);
            NativeAutoMeshWrite.verifySource(source, false);
            HostHandleBinder.invokeMethod(
                    autoConnectDefault,
                    null,
                    editableMesh,
                    Boolean.FALSE,
                    Boolean.FALSE,
                    null,
                    AUTO_CONNECT_DEFAULT_PROGRESS_MASK,
                    null);
            NativeAutoMeshWrite.applyEditableMeshToSource(source, editableMesh);
            verifyAfterReplace(source);
            NativeAutoMeshWrite.publishSourceChange(source, null);
            return true;
        } catch (NoSuchMethodException absent) {
            throw new UnsupportedOperationException(
                    "Native ArtMesh auto-connect triangulation is unavailable: " + absent.getMessage(), absent);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Native ArtMesh auto-connect failed: " + failure.getMessage(), failure);
        }
    }

    /**
     * Resets one ArtMesh source back to a four-vertex axis-aligned quad covering its current
     * position and UV bounds.
     *
     * @param resolver verified host member resolver
     * @param source target native ArtMesh source object
     * @return {@code true} when reset applied through the native editable-mesh path, or {@code false}
     *     when the source has no vertices or the native editable-mesh path is unavailable
     */
    public static boolean resetMesh(final VerifiedMemberResolver resolver, final Object source) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(source, "source");
        final QuadGeometry quad = computeResetQuad(resolver, source);
        if (quad == null) {
            return false;
        }
        return tryReplaceTopology(resolver, source, quad.positions(), quad.uvs(), QUAD_INDICES);
    }

    /**
     * Computes the default four-vertex bounding quad for an ArtMesh source's current positions and UVs.
     *
     * @param resolver verified host member resolver
     * @param source target native ArtMesh source object
     * @return computed bounding quad geometry, or {@code null} when the source has no vertices
     */
    public static QuadGeometry computeResetQuad(final VerifiedMemberResolver resolver, final Object source) {
        final Object rawPos;
        final Object rawUvs;
        try (GeneratedEditorMeshCallSites handles = GeneratedEditorMeshCallSites.bind(resolver)) {
            rawPos = handles.artMeshSourcePositions().invoke(source);
            rawUvs = handles.artMeshSourceUvs().invoke(source);
        }
        if (!(rawPos instanceof float[] positions)
                || !(rawUvs instanceof float[] uvs)
                || positions.length < 2
                || uvs.length < 2) {
            return null;
        }
        float minX = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        for (int i = 0; i + 1 < positions.length; i += 2) {
            final float x = positions[i];
            final float y = positions[i + 1];
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
        }
        float minU = Float.POSITIVE_INFINITY;
        float maxU = Float.NEGATIVE_INFINITY;
        float minV = Float.POSITIVE_INFINITY;
        float maxV = Float.NEGATIVE_INFINITY;
        for (int i = 0; i + 1 < uvs.length; i += 2) {
            final float u = uvs[i];
            final float v = uvs[i + 1];
            if (u < minU) minU = u;
            if (u > maxU) maxU = u;
            if (v < minV) minV = v;
            if (v > maxV) maxV = v;
        }
        final float[] quadPos = {minX, minY, maxX, minY, maxX, maxY, minX, maxY};
        final float[] quadUvs = {minU, minV, maxU, minV, maxU, maxV, minU, maxV};
        return new QuadGeometry(quadPos, quadUvs, QUAD_INDICES.clone());
    }

    /**
     * Immutable quad geometry produced for mesh reset.
     *
     * @param positions interleaved quad vertex XY positions
     * @param uvs interleaved quad vertex UV coordinates
     * @param indices triangle vertex indices
     */
    public record QuadGeometry(float[] positions, float[] uvs, int[] indices) {}

    static int[] uniqueEdges(final int[] triangleIndices, final int vertexCount) {
        final List<int[]> edges = new ArrayList<>();
        for (int block = 0; block + TRIANGLE_VERTICES <= triangleIndices.length; block += TRIANGLE_VERTICES) {
            for (int side = 0; side < TRIANGLE_VERTICES; side++) {
                final int first = triangleIndices[block + side];
                final int second = triangleIndices[block + (side + 1) % TRIANGLE_VERTICES];
                if (first < 0 || first >= vertexCount || second < 0 || second >= vertexCount) {
                    throw new IllegalArgumentException("Triangle index is outside the vertex range.");
                }
                if (first == second || containsEdge(edges, first, second)) {
                    continue;
                }
                edges.add(new int[] {first, second});
            }
        }
        final int[] pairs = new int[edges.size() * 2];
        for (int index = 0; index < edges.size(); index++) {
            pairs[index * 2] = edges.get(index)[0];
            pairs[index * 2 + 1] = edges.get(index)[1];
        }
        return pairs;
    }

    private static boolean containsEdge(final List<int[]> edges, final int first, final int second) {
        for (final int[] edge : edges) {
            if ((edge[0] == first && edge[1] == second) || (edge[0] == second && edge[1] == first)) {
                return true;
            }
        }
        return false;
    }

    private static Object findEditableMesh(final VerifiedMemberResolver resolver, final Object source) {
        try (GeneratedEditorMeshCallSites handles = GeneratedEditorMeshCallSites.bind(resolver)) {
            return findEditableMesh(handles, source);
        }
    }

    private static Object findEditableMesh(final GeneratedEditorMeshCallSites handles, final Object source) {
        try {
            final Object extensions =
                    handles.parameterControllableSourceExtensions().invoke(source);
            if (!(extensions instanceof Iterable<?> values)) {
                return null;
            }
            for (final Object extension : values) {
                if (extension != null && handles.editableMeshExtensionClass().isInstance(extension)) {
                    return handles.editableMeshExtensionMesh().invoke(extension);
                }
            }
            return null;
        } catch (RuntimeException | LinkageError ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    private static Object findMeshGeneratorExtension(final VerifiedMemberResolver resolver, final Object source) {
        final Object extensions;
        try (GeneratedEditorMeshCallSites handles = GeneratedEditorMeshCallSites.bind(resolver)) {
            extensions = handles.parameterControllableSourceExtensions().invoke(source);
        } catch (RuntimeException | LinkageError ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
        if (!(extensions instanceof Iterable<?> values)) {
            return null;
        }
        for (final Object extension : values) {
            if (extension != null
                    && MESH_GENERATOR_EXTENSION.equals(extension.getClass().getName())) {
                return extension;
            }
        }
        return null;
    }

    private static Method findUpdateMeshMethod(final Class<?> generatorClass) throws NoSuchMethodException {
        Method fallback50 = null;
        for (final Method method : generatorClass.getMethods()) {
            if (!UPDATE_MESH_METHOD.equals(method.getName())) {
                continue;
            }
            if (method.getParameterCount() == UPDATE_MESH_ARITY_51) {
                return method;
            }
            if (method.getParameterCount() == UPDATE_MESH_ARITY_50) {
                fallback50 = method;
            }
        }
        if (fallback50 != null) {
            return fallback50;
        }
        throw new NoSuchMethodException(generatorClass.getName() + "#" + UPDATE_MESH_METHOD);
    }

    private static Method findAutoConnectDefaultMethod(final Class<?> meshClass) throws NoSuchMethodException {
        for (final Method method : meshClass.getMethods()) {
            if (Modifier.isStatic(method.getModifiers())
                    && EDITABLE_MESH_AUTO_CONNECT_DEFAULT.equals(method.getName())
                    && method.getParameterCount() == AUTO_CONNECT_DEFAULT_ARITY) {
                final Class<?>[] params = method.getParameterTypes();
                if (params[0].isAssignableFrom(meshClass)
                        && params[1] == boolean.class
                        && params[2] == boolean.class
                        && params[4] == int.class
                        && params[5] == Object.class) {
                    return method;
                }
            }
        }
        throw new NoSuchMethodException(meshClass.getName() + "#" + EDITABLE_MESH_AUTO_CONNECT_DEFAULT);
    }

    private static Object resolveCompletePack(final ClassLoader loader) {
        try {
            final Class<?> appCtrlClass = HostClassCache.load(loader, APP_CONTROLLER_CLASS, false);
            final Object instance = HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(appCtrlClass, APP_INSTANCE_GETTER), null);
            if (instance == null) {
                return null;
            }
            return HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(instance.getClass(), GET_COMPLETE_PACK_METHOD), instance);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    // eventType.isEnum() is verified before reflective Enum.valueOf lookup.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object resolveUpdatedDirectlyEvent(final Class<?> eventType) throws NoSuchMethodException {
        if (!eventType.isEnum()) {
            throw new NoSuchMethodException("Expected enum event type, got " + eventType.getName());
        }
        return Enum.valueOf((Class<? extends Enum>) eventType, UPDATED_DIRECTLY_EVENT);
    }

    private static Object createCompletionCallback(
            final Class<?> functionInterface, final ClassLoader loader, final AtomicBoolean completed)
            throws ReflectiveOperationException {
        final Class<?> unitClass = HostClassCache.load(loader, KOTLIN_UNIT_CLASS, false);
        final Object unitInstance =
                HostHandleBinder.publicField(unitClass, KOTLIN_UNIT_INSTANCE).get(null);
        return Proxy.newProxyInstance(loader, new Class<?>[] {functionInterface}, (proxy, method, args) -> {
            if ("invoke".equals(method.getName())) {
                completed.set(true);
                return unitInstance;
            }
            if ("toString".equals(method.getName())) {
                return "NativeAutoMeshCallback";
            }
            return null;
        });
    }

    private static void applyOptions(final Object nativeSetting, final NativeAutoMeshOptions options)
            throws ReflectiveOperationException {
        final Class<?> type = nativeSetting.getClass();
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(type, SET_OUTER_DENSITY, int.class),
                nativeSetting,
                options.outerDensity());
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(type, SET_INNER_DENSITY, int.class),
                nativeSetting,
                options.innerDensity());
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(type, SET_MARGIN, int.class), nativeSetting, options.margin());
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(type, SET_INNER_MARGIN, int.class), nativeSetting, options.innerMargin());
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(type, SET_MIN_MARGIN, int.class), nativeSetting, options.minMargin());
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(type, SET_DENSITY_SCALE, float.class),
                nativeSetting,
                options.densityScale());
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(type, SET_MIN_BOUNDS_PT, int.class),
                nativeSetting,
                options.minBoundsPt());
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(type, SET_THRESHOLD_ALPHA, int.class),
                nativeSetting,
                options.thresholdAlpha());
    }

    private static void verifyAfterReplace(final Object source) throws ReflectiveOperationException {
        try {
            NativeAutoMeshWrite.verifySource(source, true);
        } catch (ReflectiveOperationException | RuntimeException failed) {
            FatalErrors.rethrowIfFatal(failed);
            NativeAutoMeshWrite.recoverSource(source);
            NativeAutoMeshWrite.verifySource(source, true);
        }
    }

    /**
     * Resolves a named preset to its {@link NativeAutoMeshOptions}.
     *
     * @param preset preset name ({@code "light"}, {@code "standard"}, {@code "heavy"}, or {@code "deformation"})
     * @return typed options for the preset
     */
    static NativeAutoMeshOptions presetOf(final String preset) {
        return NativeAutoMeshOptions.forPreset(preset);
    }
}
