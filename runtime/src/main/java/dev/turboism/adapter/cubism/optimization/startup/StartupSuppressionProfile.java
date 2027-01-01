package dev.turboism.adapter.cubism.optimization.startup;

import dev.turboism.adapter.cubism.optimization.OptimizationModelHostNames;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

record StartupSuppressionProfile(
        String cubismVersion,
        HostArtifactDigest artifact,
        String targetOwner,
        MethodSelector startupMethod,
        MethodSelector updateCheckCall,
        Optional<MethodSelector> informationCall,
        MethodSelector splashMethod) {

    private static final String TARGET_OWNER = "com/live2d/cubism/CECubismEditorApp";
    private static final String APP_CONTROLLER_OWNER = "com/live2d/cubism/CEAppCtrl";
    private static final String STARTUP_DESCRIPTOR = "([Ljava/lang/String;)V";
    private static final String STARTUP_METHOD = OptimizationModelHostNames.STARTUP_METHOD;
    private static final String UPDATE_CHECK_CALL_DESCRIPTOR = "()V";

    /** Target-class table stating the reviewed suppression shape of every release. */
    private static final String TABLE = "startup-suppression";

    /** Table value id naming the splash-factory accessor on the editor application. */
    private static final String SPLASH_METHOD_VALUE = "splashMethod";

    /** Table value id naming the descriptor of the splash-factory accessor. */
    private static final String SPLASH_DESCRIPTOR_VALUE = "splashDescriptor";

    /** Table flag id reporting whether the startup entry invokes the information dialog. */
    private static final String INFORMATION_CALL_FLAG = "informationCall";

    private static final MethodSelector UPDATE_CHECK_CALL =
            new MethodSelector(APP_CONTROLLER_OWNER, "command_checkUpdate", UPDATE_CHECK_CALL_DESCRIPTOR);

    /**
     * Canonical {@code CEAppCtrl.showInformation()V} target, present on every reviewed
     * generation except 5.0.x — the transformer still counts it there so an
     * unexpected invocation fails closed instead of surviving untracked.
     */
    static final MethodSelector INFORMATION_CALL = new MethodSelector(APP_CONTROLLER_OWNER, "showInformation", "()V");

    StartupSuppressionProfile {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        Objects.requireNonNull(artifact, "artifact");
        Objects.requireNonNull(targetOwner, "targetOwner");
        Objects.requireNonNull(startupMethod, "startupMethod");
        Objects.requireNonNull(updateCheckCall, "updateCheckCall");
        Objects.requireNonNull(informationCall, "informationCall");
        Objects.requireNonNull(splashMethod, "splashMethod");
    }

    static Optional<StartupSuppressionProfile> forArtifact(final HostArtifactDigest artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return ReviewedHostArtifacts.cubismVersionOf(artifact)
                .flatMap(version -> forReviewedVersion(version, artifact));
    }

    /**
     * Returns the reviewed suppression profile for a declared reviewed version,
     * carrying the artifact's own observed digest — never a reviewed digest — so
     * downstream evidence stays honest for repackaged hosts. Callers must still
     * verify {@link #targetClasses()} entries against the actual artifact.
     *
     * <p>The {@code startup-suppression} table states the splash-factory selector and whether the
     * startup entry invokes the information dialog, so a newly reviewed host is admitted by data
     * alone.</p>
     */
    static Optional<StartupSuppressionProfile> forReviewedVersion(
            final String version, final HostArtifactDigest observedArtifact) {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(observedArtifact, "observedArtifact");
        if (!reviewedCubismVersions().contains(version)) {
            return Optional.empty();
        }
        return Optional.of(new StartupSuppressionProfile(
                version,
                observedArtifact,
                TARGET_OWNER,
                new MethodSelector(TARGET_OWNER, STARTUP_METHOD, STARTUP_DESCRIPTOR),
                UPDATE_CHECK_CALL,
                TargetClassTable.flag(TABLE, version, INFORMATION_CALL_FLAG)
                        ? Optional.of(INFORMATION_CALL)
                        : Optional.empty(),
                new MethodSelector(
                        TARGET_OWNER,
                        TargetClassTable.value(TABLE, version, SPLASH_METHOD_VALUE),
                        TargetClassTable.value(TABLE, version, SPLASH_DESCRIPTOR_VALUE))));
    }

    /**
     * Target classes of the two host classes the transformer rewrites, keyed by
     * internal name, per reviewed generation. A repackaged or differently-declared
     * artifact is admissible only when exactly one generation's class list matches.
     */
    static Map<String, List<String>> targetClasses() {
        return REVIEWED_CLASSES;
    }

    /** The reviewed Cubism versions carrying an admitted suppression profile. */
    static java.util.Set<String> reviewedCubismVersions() {
        return TargetClassTable.load(TABLE).keySet();
    }

    private static final Map<String, List<String>> REVIEWED_CLASSES = TargetClassTable.load(TABLE);

    record MethodSelector(String owner, String name, String descriptor) {
        MethodSelector {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(descriptor, "descriptor");
        }
    }
}
