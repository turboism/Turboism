package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.*;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport.Check;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport.Operation;
import java.util.Set;

/** Metadata queries only: never resolves/invokes a host member or starts a transaction. */
public final class EditorOrdinaryKeyformWriteSupport {
    /**
     * Performs read on the active editor adapter.
     *
     * @param resolver resolver
     * @param kind kind
     * @param coordinatorPresent coordinator present
     * @return read result
     */
    public static OrdinaryKeyformWriteSupport read(
            VerifiedMemberResolver resolver, EditorObjectReadCore.Kind kind, boolean coordinatorPresent) {
        String capability;
        Set<String> aliases;
        switch (kind) {
            case ART_MESH -> {
                capability = EditorArtMeshKeyformSelectorContract.CAPABILITY_ID;
                aliases = EditorArtMeshKeyformSelectorContract.REQUIRED_ALIASES;
            }
            case WARP -> {
                capability = EditorWarpAuthoringSelectorContract.WRITE_CAPABILITY_ID;
                aliases = EditorWarpAuthoringSelectorContract.WRITE_ALIASES;
            }
            case ROTATION -> {
                capability = EditorRotationAuthoringSelectorContract.WRITE_CAPABILITY_ID;
                aliases = EditorRotationAuthoringSelectorContract.WRITE_ALIASES;
            }
            default -> throw new IllegalArgumentException();
        }
        boolean writer =
                resolver.authorizesFeature(EditorArtMeshKeyformSelectorContract.ADAPTER_SLICE_ID, capability, aliases);
        // Rotation's stored writer also calls the source-writer admission guard.
        if (kind == EditorObjectReadCore.Kind.ROTATION)
            writer &= resolver.authorizesFeature(
                    EditorObjectWriteSelectorContract.ADAPTER_SLICE_ID,
                    EditorObjectWriteSelectorContract.ROTATION_CAPABILITY_ID,
                    EditorObjectWriteSelectorContract.ROTATION_REQUIRED_ALIASES);
        var operations = new java.util.EnumMap<Operation, Check>(Operation.class);
        switch (kind) {
            case ART_MESH -> {
                for (var operation : java.util.List.of(
                        Operation.ART_MESH_POSITIONS, Operation.ART_MESH_DRAW_ORDERS, Operation.ART_MESH_VALUES))
                    operations.put(operation, check(writer));
                operations.put(
                        Operation.ART_MESH_VALUES_WITH_OPACITY,
                        check(resolver.authorizesFeature(
                                EditorArtMeshKeyformSelectorContract.ADAPTER_SLICE_ID,
                                EditorArtMeshKeyformSelectorContract.CAPABILITY_ID,
                                EditorArtMeshKeyformSelectorContract.OPACITY_REQUIRED_ALIASES)));
                operations.put(
                        Operation.ART_MESH_VALUES_WITH_COLORS,
                        check(writer
                                && resolver.authorizesFeature(
                                        EditorArtMeshKeyformSelectorContract.ADAPTER_SLICE_ID,
                                        EditorArtMeshKeyformSelectorContract.CAPABILITY_ID,
                                        EditorArtMeshKeyformSelectorContract.COLOR_REQUIRED_ALIASES)));
            }
            case WARP -> {
                operations.put(Operation.WARP_CONTROL_POINTS, check(writer));
                operations.put(Operation.WARP_VALUES, check(writer));
                operations.put(
                        Operation.WARP_VALUES_WITH_OPACITY,
                        check(resolver.authorizesFeature(
                                EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
                                EditorWarpAuthoringSelectorContract.WRITE_CAPABILITY_ID,
                                EditorWarpAuthoringSelectorContract.OPACITY_WRITE_ALIASES)));
                operations.put(
                        Operation.WARP_VALUES_WITH_COLORS,
                        check(writer
                                && resolver.authorizesFeature(
                                        EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
                                        EditorWarpAuthoringSelectorContract.WRITE_CAPABILITY_ID,
                                        EditorWarpAuthoringSelectorContract.COLOR_WRITE_ALIASES)));
            }
            case ROTATION -> {
                operations.put(Operation.ROTATION_FORMS, check(writer));
                operations.put(Operation.ROTATION_VALUES, check(writer));
                final boolean rotationSourceAuthorized = resolver.authorizesFeature(
                        EditorObjectWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorObjectWriteSelectorContract.ROTATION_CAPABILITY_ID,
                        EditorObjectWriteSelectorContract.ROTATION_REQUIRED_ALIASES);
                final boolean rotationOpacityWriter = resolver.authorizesFeature(
                                EditorRotationAuthoringSelectorContract.ADAPTER_SLICE_ID,
                                EditorRotationAuthoringSelectorContract.WRITE_CAPABILITY_ID,
                                EditorRotationAuthoringSelectorContract.OPACITY_WRITE_ALIASES)
                        && rotationSourceAuthorized;
                operations.put(Operation.ROTATION_VALUES_WITH_OPACITY, check(rotationOpacityWriter));
                final boolean rotationColorWriter = writer
                        && resolver.authorizesFeature(
                                EditorRotationAuthoringSelectorContract.ADAPTER_SLICE_ID,
                                EditorRotationAuthoringSelectorContract.WRITE_CAPABILITY_ID,
                                EditorRotationAuthoringSelectorContract.COLOR_WRITE_ALIASES)
                        && rotationSourceAuthorized;
                operations.put(Operation.ROTATION_VALUES_WITH_COLORS, check(rotationColorWriter));
            }
        }
        return new OrdinaryKeyformWriteSupport(
                resolver.cubismVersion(),
                check(EditorReviewedGeneration.admits(resolver)),
                check(writer),
                check(resolver.authorizesFeature(
                        "adapter.editor-model.readwrite",
                        "cubism.editor-history.read",
                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)),
                check(coordinatorPresent),
                Check.UNKNOWN,
                operations);
    }

    /**
     * Performs read art path on the active editor adapter.
     *
     * @param resolver resolver
     * @param coordinatorPresent coordinator present
     * @return read art path result
     */
    public static OrdinaryKeyformWriteSupport readArtPath(VerifiedMemberResolver resolver, boolean coordinatorPresent) {
        final boolean writer = resolver.authorizesFeature(
                EditorArtPathKeyformSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathKeyformSelectorContract.CAPABILITY_ID,
                EditorArtPathKeyformSelectorContract.REQUIRED_ALIASES);
        final var operations = new java.util.EnumMap<Operation, Check>(Operation.class);
        operations.put(Operation.ART_PATH_VALUES, check(writer));
        operations.put(
                Operation.ART_PATH_VALUES_WITH_OPACITY,
                check(resolver.authorizesFeature(
                        EditorArtPathKeyformSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathKeyformSelectorContract.CAPABILITY_ID,
                        EditorArtPathKeyformSelectorContract.OPACITY_REQUIRED_ALIASES)));
        operations.put(
                Operation.ART_PATH_VALUES_WITH_COLORS,
                check(writer
                        && resolver.authorizesFeature(
                                EditorArtPathKeyformSelectorContract.ADAPTER_SLICE_ID,
                                EditorArtPathKeyformSelectorContract.CAPABILITY_ID,
                                EditorArtPathKeyformSelectorContract.COLOR_REQUIRED_ALIASES)));
        return new OrdinaryKeyformWriteSupport(
                resolver.cubismVersion(),
                check(EditorReviewedGeneration.admits(resolver)),
                check(writer),
                check(resolver.authorizesFeature(
                        "adapter.editor-model.readwrite",
                        "cubism.editor-history.read",
                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)),
                check(coordinatorPresent),
                Check.UNKNOWN,
                operations);
    }

    /**
     * Performs read glue on the active editor adapter.
     *
     * @param resolver resolver
     * @param coordinatorPresent coordinator present
     * @return read glue result
     */
    public static OrdinaryKeyformWriteSupport readGlue(VerifiedMemberResolver resolver, boolean coordinatorPresent) {
        final boolean writer = resolver.authorizesFeature(
                EditorGlueKeyformSelectorContract.ADAPTER_SLICE_ID,
                EditorGlueKeyformSelectorContract.CAPABILITY_ID,
                EditorGlueKeyformSelectorContract.REQUIRED_ALIASES);
        final var operations = new java.util.EnumMap<Operation, Check>(Operation.class);
        operations.put(Operation.GLUE_VALUES, check(writer));
        return new OrdinaryKeyformWriteSupport(
                resolver.cubismVersion(),
                check(EditorReviewedGeneration.admits(resolver)),
                check(writer),
                check(resolver.authorizesFeature(
                        "adapter.editor-model.readwrite",
                        "cubism.editor-history.read",
                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)),
                check(coordinatorPresent),
                Check.UNKNOWN,
                operations);
    }

    private static Check check(boolean value) {
        return value ? Check.PRESENT : Check.ABSENT;
    }
}
