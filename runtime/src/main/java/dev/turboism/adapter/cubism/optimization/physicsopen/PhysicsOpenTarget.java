package dev.turboism.adapter.cubism.optimization.physicsopen;

import dev.turboism.adapter.cubism.optimization.OptimizationProperties;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.compat.CubismVersionAdapter;
import dev.turboism.mapping.verification.compat.CubismVersionAdapter.VersionFacts;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Reviewed host contract for Physics Simulator window open-path acceleration.
 *
 * <p>Every open of the Physics Simulator window constructs a fresh preview model holder. That holder
 * stores one {@code ModelDrawWrapper} in a private field this contract proves unreachable: the field
 * has no accessor, a single write, and no read on any reviewed build. The wrapper's constructor is
 * therefore pure eager work per open, because it allocates an offscreen OpenGL render target, a second
 * scene graph, a render system, a camera, and an inspector adapter before registering the preview
 * model into that scene graph.</p>
 *
 * <p>The target-class table owns the obfuscated holder class and every obfuscated member the hook
 * rewrites or reads, so a newly reviewed generation changes data only.</p>
 *
 * @param version reviewed Cubism release version
 * @param previewHolderOwner internal name of the per-open preview model holder
 * @param previewHolderConstructorDescriptor exact descriptor of the holder constructor
 * @param unusedRenderWrapperOwner internal name of the render wrapper the holder stores
 * @param unusedRenderWrapperField holder field the render wrapper is stored in
 * @param unusedRenderWrapperFieldDescriptor exact descriptor of that holder field
 * @param unusedRenderWrapperConstructorDescriptor exact descriptor of the wrapper constructor
 * @param targetClasses reviewed host internal class names for this build
 */
public record PhysicsOpenTarget(
        String version,
        String previewHolderOwner,
        String previewHolderConstructorDescriptor,
        String unusedRenderWrapperOwner,
        String unusedRenderWrapperField,
        String unusedRenderWrapperFieldDescriptor,
        String unusedRenderWrapperConstructorDescriptor,
        List<String> targetClasses) {

    /** Shared umbrella preference gating edit-mode acceleration features. */
    public static final String ENABLE_PROPERTY = OptimizationProperties.EDIT_DRAG_RESPONSIVENESS_ENABLE;

    /** Explicit validation override property isolated from the persisted launcher preference. */
    public static final String VALIDATION_PROPERTY = "turboism.validation.physicsOpen";

    /** Operator-facing hook identity the startup kill switch matches. */
    public static final String HOOK_ID = "TURBOISM_PHYSICS_OPEN";

    /** Reviewed target-class pin table resource name. */
    public static final String TARGET_CLASSES_RESOURCE = "physics-open";

    /** Number of rewritten class definitions required for admission. */
    public static final int EXPECTED_MATCHES = 1;

    /** Number of transformed class owners for restoration verification. */
    public static final int EXPECTED_OWNERS = 1;

    /** Table value id naming the per-open preview model holder. */
    private static final String PREVIEW_HOLDER_OWNER = "previewHolderOwner";

    /** Table value id naming the holder constructor descriptor. */
    private static final String PREVIEW_HOLDER_CONSTRUCTOR_DESCRIPTOR = "previewHolderConstructorDescriptor";

    /** Table value id naming the render wrapper class the holder stores. */
    private static final String UNUSED_RENDER_WRAPPER_OWNER = "unusedRenderWrapperOwner";

    /** Table value id naming the holder field the render wrapper is stored in. */
    private static final String UNUSED_RENDER_WRAPPER_FIELD = "unusedRenderWrapperField";

    /** Table value id naming the descriptor of that holder field. */
    private static final String UNUSED_RENDER_WRAPPER_FIELD_DESCRIPTOR = "unusedRenderWrapperFieldDescriptor";

    /** Table value id naming the descriptor of the render wrapper constructor. */
    private static final String UNUSED_RENDER_WRAPPER_CONSTRUCTOR_DESCRIPTOR =
            "unusedRenderWrapperConstructorDescriptor";

    private static final CubismVersionAdapter<PhysicsOpenTarget> TARGETS =
            CubismVersionAdapter.ofFullRuntimeTable(TARGET_CLASSES_RESOURCE, PhysicsOpenTarget::reviewed);

    /**
     * Creates a new {@code PhysicsOpenTarget} instance.
     *
     * @param version the version
     * @param previewHolderOwner the preview holder owner
     * @param previewHolderConstructorDescriptor the preview holder constructor descriptor
     * @param unusedRenderWrapperOwner the unused render wrapper owner
     * @param unusedRenderWrapperField the unused render wrapper field
     * @param unusedRenderWrapperFieldDescriptor the unused render wrapper field descriptor
     * @param unusedRenderWrapperConstructorDescriptor the unused render wrapper constructor descriptor
     * @param targetClasses the target classes
     */
    public PhysicsOpenTarget {
        Requirements.text(version, "version");
        Requirements.text(previewHolderOwner, "previewHolderOwner");
        Requirements.text(previewHolderConstructorDescriptor, "previewHolderConstructorDescriptor");
        Requirements.text(unusedRenderWrapperOwner, "unusedRenderWrapperOwner");
        Requirements.text(unusedRenderWrapperField, "unusedRenderWrapperField");
        Requirements.text(unusedRenderWrapperFieldDescriptor, "unusedRenderWrapperFieldDescriptor");
        Requirements.text(unusedRenderWrapperConstructorDescriptor, "unusedRenderWrapperConstructorDescriptor");
        targetClasses = List.copyOf(Objects.requireNonNull(targetClasses, "targetClasses"));
    }

    /**
     * Resolves the reviewed open-path contract for a host artifact.
     *
     * @param digest digest of the host jar actually loaded
     * @return the matching contract, or empty when the artifact is not a reviewed build
     * @throws NullPointerException if {@code digest} is {@code null}
     */
    public static Optional<PhysicsOpenTarget> of(final HostArtifactDigest digest) {
        return TARGETS.forArtifact(Objects.requireNonNull(digest, "digest"));
    }

    /**
     * Resolves the reviewed contract by declared reviewed generation.
     *
     * @param cubismVersion host-declared reviewed version
     * @return the matching contract, or empty for any unreviewed version
     */
    public static Optional<PhysicsOpenTarget> forReviewedVersion(final String cubismVersion) {
        return TARGETS.forReviewedVersion(cubismVersion);
    }

    /**
     * Returns all target class names mapped for a reviewed Cubism version.
     *
     * @param version dotted Cubism release string
     * @return immutable list of reviewed class internal names
     */
    public static List<String> targetClasses(final String version) {
        return TargetClassTable.classes(TARGET_CLASSES_RESOURCE, version);
    }

    /**
     * Returns the full version-keyed target-class table map.
     *
     * @return immutable map from dotted version to target-class list
     */
    public static Map<String, List<String>> targetClassesByVersion() {
        return TargetClassTable.load(TARGET_CLASSES_RESOURCE);
    }

    private static PhysicsOpenTarget reviewed(final VersionFacts facts) {
        final String holderOwner = facts.value(PREVIEW_HOLDER_OWNER);
        final List<String> declared = facts.classes();
        if (!declared.equals(List.of(holderOwner))) {
            throw new IllegalStateException("physics-open table scopes " + declared + " for version " + facts.version()
                    + " but names " + holderOwner);
        }
        return new PhysicsOpenTarget(
                facts.version(),
                holderOwner,
                facts.value(PREVIEW_HOLDER_CONSTRUCTOR_DESCRIPTOR),
                facts.value(UNUSED_RENDER_WRAPPER_OWNER),
                facts.value(UNUSED_RENDER_WRAPPER_FIELD),
                facts.value(UNUSED_RENDER_WRAPPER_FIELD_DESCRIPTOR),
                facts.value(UNUSED_RENDER_WRAPPER_CONSTRUCTOR_DESCRIPTOR),
                declared);
    }
}
