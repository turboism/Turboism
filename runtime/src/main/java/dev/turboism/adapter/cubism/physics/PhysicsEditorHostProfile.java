package dev.turboism.adapter.cubism.physics;

import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Exact reviewed selector tuple for the supported Physics Settings group-list host.
 *
 * <p>The reviewed {@code physics-editor} target-class table owns the panel class and every
 * obfuscated member the hook calls, so a newly reviewed generation changes data only. The
 * table declares one shared row because the whole member chain verifies identically on every
 * admitted artifact.</p>
 */
public record PhysicsEditorHostProfile(
        String panelOwnerInternalName,
        String tableGetter,
        String outerField,
        String sourceSetGetter,
        String sourcesGetter,
        String enableGetter,
        String enableSetter,
        String identityGetter,
        String checkpointMethod,
        String commitMethod,
        String rollbackMethod) {

    private static final String TABLE = "physics-editor";

    /** Table value id naming the group-list panel class the hook constructs. */
    private static final String PANEL_OWNER = "panelOwner";

    private static final String TABLE_GETTER = "tableGetter";
    private static final String OUTER_FIELD = "outerField";
    private static final String SOURCE_SET_GETTER = "sourceSetGetter";
    private static final String SOURCES_GETTER = "sourcesGetter";
    private static final String ENABLE_GETTER = "enableGetter";
    private static final String ENABLE_SETTER = "enableSetter";
    private static final String IDENTITY_GETTER = "identityGetter";
    private static final String CHECKPOINT_METHOD = "checkpointMethod";
    private static final String COMMIT_METHOD = "commitMethod";
    private static final String ROLLBACK_METHOD = "rollbackMethod";

    public PhysicsEditorHostProfile {
        panelOwnerInternalName = Requirements.text(panelOwnerInternalName, "panelOwnerInternalName");
        tableGetter = Requirements.text(tableGetter, "tableGetter");
        outerField = Requirements.text(outerField, "outerField");
        sourceSetGetter = Requirements.text(sourceSetGetter, "sourceSetGetter");
        sourcesGetter = Requirements.text(sourcesGetter, "sourcesGetter");
        enableGetter = Requirements.text(enableGetter, "enableGetter");
        enableSetter = Requirements.text(enableSetter, "enableSetter");
        identityGetter = Requirements.text(identityGetter, "identityGetter");
        checkpointMethod = Requirements.text(checkpointMethod, "checkpointMethod");
        commitMethod = Requirements.text(commitMethod, "commitMethod");
        rollbackMethod = Requirements.text(rollbackMethod, "rollbackMethod");
    }

    /**
     * Resolves the reviewed selector tuple for a host artifact.
     *
     * <p>Any artifact outside the reviewed set yields empty, which is the fail-closed signal that
     * the physics editor hook must not be installed against an unreviewed host.</p>
     *
     * @param artifact digest of the host jar actually loaded
     * @return the matching profile, or empty when the artifact is not a reviewed build
     * @throws NullPointerException if {@code artifact} is {@code null}
     */
    public static Optional<PhysicsEditorHostProfile> forArtifact(final HostArtifactDigest artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return ReviewedHostArtifacts.cubismVersionOf(artifact).flatMap(PhysicsEditorHostProfile::forReviewedVersion);
    }

    /**
     * Resolves the reviewed selector tuple by declared reviewed generation for
     * a compatibility host that bound its declared version: the artifact
     * digest is not identical but the slice contract verified the declared
     * generation's whole record against it.
     *
     * @param cubismVersion host-declared reviewed version
     * @return the matching profile, or empty for any unreviewed version
     */
    public static Optional<PhysicsEditorHostProfile> forReviewedVersion(final String cubismVersion) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        if (!ReviewedHostArtifacts.admitsFullRuntime(cubismVersion)
                || !TargetClassTable.load(TABLE).containsKey(cubismVersion)) {
            return Optional.empty();
        }
        return Optional.of(reviewed(cubismVersion));
    }

    /**
     * Reads the reviewed row for one admitted generation.
     *
     * @param cubismVersion host-declared reviewed version the table declares
     * @return the selector tuple that row states
     * @throws IllegalStateException when the table scopes a class other than the panel it names
     */
    private static PhysicsEditorHostProfile reviewed(final String cubismVersion) {
        final String panelOwner = TargetClassTable.value(TABLE, cubismVersion, PANEL_OWNER);
        final List<String> declared = TargetClassTable.classes(TABLE, cubismVersion);
        if (!declared.equals(List.of(panelOwner))) {
            throw new IllegalStateException("physics-editor table scopes " + declared + " for version " + cubismVersion
                    + " but names " + panelOwner);
        }
        return new PhysicsEditorHostProfile(
                panelOwner,
                TargetClassTable.value(TABLE, cubismVersion, TABLE_GETTER),
                TargetClassTable.value(TABLE, cubismVersion, OUTER_FIELD),
                TargetClassTable.value(TABLE, cubismVersion, SOURCE_SET_GETTER),
                TargetClassTable.value(TABLE, cubismVersion, SOURCES_GETTER),
                TargetClassTable.value(TABLE, cubismVersion, ENABLE_GETTER),
                TargetClassTable.value(TABLE, cubismVersion, ENABLE_SETTER),
                TargetClassTable.value(TABLE, cubismVersion, IDENTITY_GETTER),
                TargetClassTable.value(TABLE, cubismVersion, CHECKPOINT_METHOD),
                TargetClassTable.value(TABLE, cubismVersion, COMMIT_METHOD),
                TargetClassTable.value(TABLE, cubismVersion, ROLLBACK_METHOD));
    }
}
