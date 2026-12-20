package dev.turboism.adapter.cubism.mesh;

import static dev.turboism.adapter.cubism.mesh.NativeMeshMirrorReflectionOps.NO_PARAMS;
import static dev.turboism.adapter.cubism.mesh.NativeMeshMirrorReflectionOps.call;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Bridges ArtMesh topology replacement and native Auto-Mesh generation to the Editor's own
 * editable-mesh and generator extensions.
 */
public final class NativeArtMeshTopologyWrite {

    private static final String EXTENSIONS = "cubism.editor-model.parameter-controllable-source.extensions";
    private static final String EDITABLE_MESH_EXTENSION_CLASS = "cubism.editor-model.editable-mesh-extension.class";
    private static final String EDITABLE_MESH_EXTENSION_MESH = "cubism.editor-model.editable-mesh-extension.mesh";
    private static final String SET_SOURCE_UVS = "cubism.editor-model.art-mesh-source.set-uvs";

    private static final String MESH_GENERATOR_EXTENSION =
            "com.live2d.cubism.doc.model.extension.meshGenerator.CMeshGeneratorExtension";
    private static final String KOTLIN_UNIT_CLASS = "kotlin.Unit";
    private static final String KOTLIN_UNIT_INSTANCE = "INSTANCE";
    private static final String UPDATED_DIRECTLY_EVENT = "UPDATED_DIRECTLY";
    private static final String UPDATE_MESH_METHOD = "updateMesh";
    private static final String GET_MESH_GENERATE_SETTING_METHOD = "getMeshGenerateSetting";

    private static final int TRIANGLE_VERTICES = 3;
    private static final int UPDATE_MESH_ARITY = 2;

    private static final String PRESET_LIGHT = "light";
    private static final String PRESET_STANDARD = "standard";
    private static final String PRESET_HEAVY = "heavy";
    private static final String PRESET_DEFORMATION = "deformation";

    private static final MeshPreset LIGHT_SETTINGS = new MeshPreset(80, 80, 14, 14, 5, 1.0F, 15, 0);
    private static final MeshPreset STANDARD_SETTINGS = new MeshPreset(50, 50, 14, 14, 5, 1.0F, 10, 0);
    private static final MeshPreset HEAVY_SETTINGS = new MeshPreset(25, 25, 3, 2, 2, 1.0F, 5, 0);

    private NativeArtMeshTopologyWrite() {}

    /**
     * Rebuilds an ArtMesh source and its editable-mesh extension through the Editor's native
     * source-update action when the host exposes both.
     *
     * @return {@code true} when the native editable-mesh path applied the geometry, or {@code false}
     *     when the host does not expose the editable-mesh extension or source-update action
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
        final Object editableMesh = findEditableMesh(resolver, source);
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
            // Apply the caller's UVs in the base position space the fresh mesh carries. The native
            // source-update action remaps old UVs from its own fresh mesh and cannot know a solver's
            // new correspondence, so skipping this step leaves old UVs alongside new topology.
            resolver.invoke(SET_SOURCE_UVS, source, uvs.clone());
            verifyAfterReplace(source);
            NativeAutoMeshWrite.publishSourceChange(source, null);
            return true;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(
                    "Native ArtMesh topology replacement failed: " + failure.getMessage(), failure);
        }
    }

    /**
     * Runs Cubism's native texture-contour Auto-Mesh generator synchronously for one ArtMesh source.
     *
     * @return {@code true} when the native generator completed, or {@code false} when the ArtMesh has
     *     no compatible texture input
     * @throws IllegalArgumentException when {@code preset} is unknown
     * @throws UnsupportedOperationException when the host does not expose {@code CMeshGeneratorExtension}
     */
    public static boolean autoGenerateNativeMesh(
            final VerifiedMemberResolver resolver, final Object source, final String preset) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(source, "source");
        final MeshPreset settings = presetOf(preset);
        final Object generator = findMeshGeneratorExtension(resolver, source);
        if (generator == null) {
            throw new UnsupportedOperationException("Native Cubism Auto-Mesh generator extension is unavailable.");
        }
        try {
            final Object nativeSetting = call(generator, GET_MESH_GENERATE_SETTING_METHOD, NO_PARAMS);
            if (nativeSetting == null) {
                throw new UnsupportedOperationException("Native MeshGenerateSetting is unavailable.");
            }
            applyPreset(nativeSetting, settings);
            final Method updateMesh = findUpdateMeshMethod(generator.getClass());
            final Object eventValue = resolveUpdatedDirectlyEvent(updateMesh.getParameterTypes()[0]);
            final AtomicBoolean completed = new AtomicBoolean(false);
            final Object callback = createCompletionCallback(
                    updateMesh.getParameterTypes()[1], generator.getClass().getClassLoader(), completed);
            NativeAutoMeshWrite.fireTopologyWillChange(source);
            updateMesh.invoke(generator, eventValue, callback);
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
        try {
            final Object extensions = resolver.invoke(EXTENSIONS, source);
            if (!(extensions instanceof Iterable<?> values)) {
                return null;
            }
            for (final Object extension : values) {
                if (extension != null && resolver.isInstance(EDITABLE_MESH_EXTENSION_CLASS, extension)) {
                    return resolver.invoke(EDITABLE_MESH_EXTENSION_MESH, extension);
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
        try {
            extensions = resolver.invoke(EXTENSIONS, source);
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
        for (final Method method : generatorClass.getMethods()) {
            if (UPDATE_MESH_METHOD.equals(method.getName()) && method.getParameterCount() == UPDATE_MESH_ARITY) {
                return method;
            }
        }
        throw new NoSuchMethodException(generatorClass.getName() + "#" + UPDATE_MESH_METHOD);
    }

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
        final Class<?> unitClass = Class.forName(KOTLIN_UNIT_CLASS, false, loader);
        final Object unitInstance = unitClass.getField(KOTLIN_UNIT_INSTANCE).get(null);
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

    private static void applyPreset(final Object nativeSetting, final MeshPreset preset)
            throws ReflectiveOperationException {
        final Class<?> type = nativeSetting.getClass();
        type.getMethod("setPolygonOuterDensity", int.class).invoke(nativeSetting, preset.outerDensity());
        type.getMethod("setPolygonInnerDensity", int.class).invoke(nativeSetting, preset.innerDensity());
        type.getMethod("setPolygonMargin", int.class).invoke(nativeSetting, preset.margin());
        type.getMethod("setPolygonInnerMargin", int.class).invoke(nativeSetting, preset.innerMargin());
        type.getMethod("setPolygonMinMargin", int.class).invoke(nativeSetting, preset.minMargin());
        type.getMethod("setPolygonDensityScale", float.class).invoke(nativeSetting, preset.densityScale());
        type.getMethod("setPolygonMinBoundsPt", int.class).invoke(nativeSetting, preset.minBoundsPt());
        type.getMethod("setThresholdAlpha", int.class).invoke(nativeSetting, preset.thresholdAlpha());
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

    static MeshPreset presetOf(final String preset) {
        final String normalized = Objects.requireNonNull(preset, "preset");
        return switch (normalized) {
            case PRESET_LIGHT -> LIGHT_SETTINGS;
            case PRESET_STANDARD -> STANDARD_SETTINGS;
            case PRESET_HEAVY, PRESET_DEFORMATION -> HEAVY_SETTINGS;
            default -> throw new IllegalArgumentException("Unsupported auto-mesh preset: " + normalized);
        };
    }

    record MeshPreset(
            int outerDensity,
            int innerDensity,
            int margin,
            int innerMargin,
            int minMargin,
            float densityScale,
            int minBoundsPt,
            int thresholdAlpha) {}
}
