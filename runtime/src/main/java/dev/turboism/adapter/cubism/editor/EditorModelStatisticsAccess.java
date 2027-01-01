package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.sdk.cubism.model.ModelStatistics;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;

/** Exact-version Editor projection of Cubism's model-statistics inputs. */
final class EditorModelStatisticsAccess implements AutoCloseable {

    /** Reviewed table that scopes the offscreen-statistics owner per version. */
    private static final String STATISTICS_TABLE = "editor-model-statistics";

    /** Table flag stating the host exposes the Part offscreen state. */
    private static final String OFFSCREEN_STATISTICS_FLAG = "supportsOffscreenStatistics";

    /** Reviewed versions the table declares, used to refuse an unreviewed version. */
    private static final Set<String> REVIEWED_VERSIONS =
            TargetClassTable.load(STATISTICS_TABLE).keySet();

    private final VerifiedMemberResolver resolver;
    private final GeneratedEditorCoreCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorCurrentGuard currentGuard;

    EditorModelStatisticsAccess(final VerifiedMemberResolver resolver, final EditorCurrentGuard currentGuard) {
        this(resolver, currentGuard, null);
    }

    EditorModelStatisticsAccess(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final GeneratedEditorCoreCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCallSites = sharedCallSites == null;
        this.callSites = sharedCallSites != null ? sharedCallSites : GeneratedEditorCoreCallSites.bind(this.resolver);
        this.currentGuard = Objects.requireNonNull(currentGuard, "currentGuard");
    }

    ModelStatistics statistics(final String identity, final Object source, final Object model) {
        requireAuthorized();
        currentGuard.requireCurrent(identity, model);
        final List<?> artMeshes = list(callSites.modelAllArtMeshes().invoke(model), "Editor ArtMesh collection");
        final List<?> deformers = list(callSites.modelAllDeformers().invoke(model), "Editor Deformer collection");
        final List<?> parts = list(callSites.modelSourceParts().invoke(source), "Editor Part collection");
        final Object parameterSet = callSites.modelParameterSet().invoke(model);
        final List<?> parameters =
                list(callSites.parameterSetParameters().invoke(parameterSet), "Editor parameter collection");

        int vertices = 0;
        int triangles = 0;
        int masked = 0;
        final Set<String> textures = new HashSet<>();
        final Set<List<String>> maskGroups = new HashSet<>();
        for (Object mesh : artMeshes) {
            final Object meshSource = callSites.artMeshSource().invoke(mesh);
            final int positionLength =
                    arrayLength(callSites.artMeshSourcePositions().invoke(meshSource), "Editor ArtMesh positions");
            if (positionLength % 2 != 0) {
                throw new IllegalStateException("Editor ArtMesh positions do not contain XY pairs.");
            }
            final int vertexCount = positionLength / 2;
            final int[] indices =
                    indices(callSites.artMeshSourceIndices().invoke(meshSource), "Editor ArtMesh indices");
            validateTriangleIndices(indices, vertexCount, "Editor ArtMesh indices");
            vertices = Math.addExact(vertices, vertexCount);
            triangles = Math.addExact(triangles, indices.length / 3);
            final Object texture = callSites.artMeshSourceTexture().invoke(meshSource);
            if (texture != null) {
                final Object textureGuid = callSites.textureGuid().invoke(texture);
                if (textureGuid != null) textures.add(text(callSites.guidValue().invoke(textureGuid)));
            }
            final List<?> clips =
                    list(callSites.artMeshSourceClipGuidList().invoke(meshSource), "Editor clipping-mask collection");
            if (!clips.isEmpty()) {
                masked++;
                final ArrayList<String> group = new ArrayList<>(clips.size());
                for (Object clip : clips) group.add(text(callSites.guidValue().invoke(clip)));
                maskGroups.add(List.copyOf(group));
            }
        }

        final OptionalInt offscreenCount;
        final OptionalInt maxOffscreenDepth;
        if (supportsOffscreenStatistics(resolver.cubismVersion())) {
            int count = 0;
            int depth = 0;
            for (Object part : parts) {
                if (offscreen(part)) {
                    count++;
                    depth = Math.max(depth, partDepth(part));
                }
            }
            offscreenCount = OptionalInt.of(count);
            maxOffscreenDepth = OptionalInt.of(depth);
        } else {
            offscreenCount = OptionalInt.empty();
            maxOffscreenDepth = OptionalInt.empty();
        }

        currentGuard.requireCurrent(identity, model);
        return new ModelStatistics(
                parameters.size(),
                parts.size(),
                artMeshes.size(),
                artMeshes.size(),
                deformers.size(),
                vertices,
                triangles,
                textures.size(),
                masked,
                maskGroups.size(),
                offscreenCount,
                maxOffscreenDepth);
    }

    private int partDepth(final Object part) {
        int depth = 1;
        final Set<Object> visited = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        visited.add(part);
        Object parent = callSites.partSourceParent().invoke(part);
        while (parent != null) {
            if (!visited.add(parent)) {
                throw new IllegalStateException("Editor Part hierarchy contains a cycle.");
            }
            if (offscreen(parent)) depth++;
            parent = callSites.partSourceParent().invoke(parent);
        }
        return depth;
    }

    private boolean offscreen(final Object part) {
        final Object value = callSites.partSourceUseOffscreen().invoke(part);
        if (!(value instanceof Boolean result)) {
            throw new IllegalStateException("Editor Part offscreen state is invalid.");
        }
        return result;
    }

    private void requireAuthorized() {
        final java.util.HashSet<String> aliases =
                new java.util.HashSet<>(EditorObjectReadSelectorContract.STATISTICS_ALIASES);
        if (supportsOffscreenStatistics(resolver.cubismVersion())) {
            aliases.addAll(EditorObjectReadSelectorContract.OFFSCREEN_STATISTICS_ALIASES);
        }
        if (!resolver.authorizesFeature(
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectReadSelectorContract.STATISTICS_CAPABILITY_ID,
                aliases)) {
            throw new UnsupportedOperationException("Editor model statistics require exact verified host evidence.");
        }
    }

    /**
     * @param cubismVersion the exact host version the resolver bound to
     * @return whether the reviewed table admits Part offscreen statistics on that version
     */
    static boolean supportsOffscreenStatistics(final String cubismVersion) {
        // An unreviewed version declares no row, so the offscreen inputs stay unavailable
        // instead of reading as an absent flag.
        return REVIEWED_VERSIONS.contains(cubismVersion)
                && TargetClassTable.flag(STATISTICS_TABLE, cubismVersion, OFFSCREEN_STATISTICS_FLAG);
    }

    private static List<?> list(final Object value, final String label) {
        if (value instanceof List<?> list) return list;
        if (value instanceof Iterable<?> iterable) {
            final ArrayList<Object> copy = new ArrayList<>();
            iterable.forEach(copy::add);
            return List.copyOf(copy);
        }
        throw new IllegalStateException(label + " is unavailable.");
    }

    private static int arrayLength(final Object value, final String label) {
        if (value == null || !value.getClass().isArray()) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return java.lang.reflect.Array.getLength(value);
    }

    private static int[] indices(final Object value, final String label) {
        if (!(value instanceof int[] indices)) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return indices;
    }

    private static void validateTriangleIndices(final int[] values, final int vertexCount, final String label) {
        if (values.length % 3 != 0) {
            throw new IllegalStateException(label + " does not contain triangle triples.");
        }
        for (int value : values) {
            if (value < 0 || value >= vertexCount) {
                throw new IllegalStateException(label + " contains an out-of-range vertex index.");
            }
        }
    }

    private static String text(final Object value) {
        if (value == null) throw new IllegalStateException("Editor statistics identity is unavailable.");
        return value.toString();
    }

    @Override
    public void close() {
        if (ownsCallSites) {
            callSites.close();
        }
    }
}
