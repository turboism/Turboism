package dev.turboism.adapter.cubism.physics;

import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.compat.CubismVersionAdapter;
import dev.turboism.mapping.verification.compat.CubismVersionAdapter.VersionFacts;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import java.util.List;
import java.util.Optional;

/**
 * Exact reviewed selector tuple for the supported Physics Settings group-list host.
 *
 * <p>The reviewed {@code physics-editor} target-class table owns the panel class and every
 * obfuscated member the hook calls, so a newly reviewed generation changes data only. The
 * table declares one shared row because the whole member chain verifies identically on every
 * admitted artifact.</p>
 *
 * @param panelOwnerInternalName the panel owner internal name
 * @param tableGetter the table getter
 * @param outerField the outer field
 * @param sourceSetGetter the source set getter
 * @param sourcesGetter the sources getter
 * @param enableGetter the enable getter
 * @param enableSetter the enable setter
 * @param identityGetter the identity getter
 * @param checkpointMethod the checkpoint method
 * @param commitMethod the commit method
 * @param rollbackMethod the rollback method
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

    private static final CubismVersionAdapter<PhysicsEditorHostProfile> PROFILES =
            CubismVersionAdapter.ofFullRuntimeTable(TABLE, PhysicsEditorHostProfile::reviewed);

    /**
     * Creates a new {@code PhysicsEditorHostProfile} instance.
     *
     * @param panelOwnerInternalName the panel owner internal name
     * @param tableGetter the table getter
     * @param outerField the outer field
     * @param sourceSetGetter the source set getter
     * @param sourcesGetter the sources getter
     * @param enableGetter the enable getter
     * @param enableSetter the enable setter
     * @param identityGetter the identity getter
     * @param checkpointMethod the checkpoint method
     * @param commitMethod the commit method
     * @param rollbackMethod the rollback method
     */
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
        return PROFILES.forArtifact(artifact);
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
        return PROFILES.forReviewedVersion(cubismVersion);
    }

    private static PhysicsEditorHostProfile reviewed(final VersionFacts facts) {
        final String panelOwner = facts.value(PANEL_OWNER);
        final List<String> declared = facts.classes();
        if (!declared.equals(List.of(panelOwner))) {
            throw new IllegalStateException("physics-editor table scopes " + declared + " for version "
                    + facts.version() + " but names " + panelOwner);
        }
        return new PhysicsEditorHostProfile(
                panelOwner,
                facts.value(TABLE_GETTER),
                facts.value(OUTER_FIELD),
                facts.value(SOURCE_SET_GETTER),
                facts.value(SOURCES_GETTER),
                facts.value(ENABLE_GETTER),
                facts.value(ENABLE_SETTER),
                facts.value(IDENTITY_GETTER),
                facts.value(CHECKPOINT_METHOD),
                facts.value(COMMIT_METHOD),
                facts.value(ROLLBACK_METHOD));
    }
}
