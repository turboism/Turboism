package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Exact reviewed lifecycle selectors for supported Cubism Editor artifacts.
 *
 * <p>The reviewed {@code project-lifecycle} target-class table owns the three host classes and the
 * seven method selectors this hook binds. Every reviewed generation carries the same selectors, so
 * the table declares one shared row and a future generation that moves a selector changes data
 * only.</p>
 */
public record ProjectLifecycleHostProfile(
        String hostVersion, List<ProjectLifecycleNativeMethodTransformer.Binding> bindings) {

    private static final String TABLE = "project-lifecycle";

    private static final String APP_OWNER = "appOwner";
    private static final String MODEL_OWNER = "modelOwner";
    private static final String ANIMATION_OWNER = "animationOwner";
    private static final String MODEL_OPEN_METHOD = "modelOpenMethod";
    private static final String MODEL_OPEN_DESCRIPTOR = "modelOpenDescriptor";
    private static final String ANIMATION_OPEN_METHOD = "animationOpenMethod";
    private static final String ANIMATION_OPEN_DESCRIPTOR = "animationOpenDescriptor";
    private static final String EDITOR_EXIT_METHOD = "editorExitMethod";
    private static final String EDITOR_EXIT_DESCRIPTOR = "editorExitDescriptor";
    private static final String MODEL_SAVE_METHOD = "modelSaveMethod";
    private static final String MODEL_SAVE_DESCRIPTOR = "modelSaveDescriptor";
    private static final String MODEL_CLOSE_METHOD = "modelCloseMethod";
    private static final String MODEL_CLOSE_DESCRIPTOR = "modelCloseDescriptor";
    private static final String ANIMATION_SAVE_METHOD = "animationSaveMethod";
    private static final String ANIMATION_SAVE_DESCRIPTOR = "animationSaveDescriptor";
    private static final String ANIMATION_CLOSE_METHOD = "animationCloseMethod";
    private static final String ANIMATION_CLOSE_DESCRIPTOR = "animationCloseDescriptor";

    public ProjectLifecycleHostProfile {
        hostVersion = Requirements.text(hostVersion, "hostVersion");
        bindings = List.copyOf(Objects.requireNonNull(bindings, "bindings"));
        if (bindings.isEmpty()) throw new IllegalArgumentException("bindings must not be empty");
    }

    /**
     * Resolves the reviewed lifecycle bindings for a host artifact. Runtime admission is decided
     * separately.
     *
     * @param artifact digest of the host artifact actually loaded
     * @return the matching profile, or empty when the artifact is not a reviewed Cubism build, in which
     *     case no lifecycle transformation may be installed
     * @throws NullPointerException when {@code artifact} is null
     */
    public static Optional<ProjectLifecycleHostProfile> forArtifact(final HostArtifactDigest artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return ReviewedHostArtifacts.cubismVersionOf(artifact).flatMap(ProjectLifecycleHostProfile::forReviewedVersion);
    }

    /**
     * Resolves the reviewed lifecycle binding set by declared reviewed
     * generation for a compatibility host that bound its declared version.
     *
     * @param version host-declared reviewed version
     * @return the matching profile, or empty for any unreviewed version
     * @throws IllegalStateException when the table scopes a class other than the owners it names
     */
    public static Optional<ProjectLifecycleHostProfile> forReviewedVersion(final String version) {
        if (!ReviewedHostArtifacts.admitsFullRuntime(version)
                || !TargetClassTable.load(TABLE).containsKey(version)) {
            return Optional.empty();
        }

        final String app = TargetClassTable.value(TABLE, version, APP_OWNER);
        final String model = TargetClassTable.value(TABLE, version, MODEL_OWNER);
        final String animation = TargetClassTable.value(TABLE, version, ANIMATION_OWNER);
        final List<String> declared = TargetClassTable.classes(TABLE, version);
        if (!declared.equals(List.of(app, model, animation))) {
            throw new IllegalStateException("project-lifecycle table scopes " + declared + " for version " + version
                    + " but names " + List.of(app, model, animation));
        }

        return Optional.of(new ProjectLifecycleHostProfile(
                version,
                List.of(
                        ProjectLifecycleNativeMethodTransformer.Binding.modelOpen(
                                app,
                                TargetClassTable.value(TABLE, version, MODEL_OPEN_METHOD),
                                TargetClassTable.value(TABLE, version, MODEL_OPEN_DESCRIPTOR)),
                        ProjectLifecycleNativeMethodTransformer.Binding.animationOpen(
                                app,
                                TargetClassTable.value(TABLE, version, ANIMATION_OPEN_METHOD),
                                TargetClassTable.value(TABLE, version, ANIMATION_OPEN_DESCRIPTOR)),
                        ProjectLifecycleNativeMethodTransformer.Binding.editorExit(
                                app,
                                TargetClassTable.value(TABLE, version, EDITOR_EXIT_METHOD),
                                TargetClassTable.value(TABLE, version, EDITOR_EXIT_DESCRIPTOR)),
                        ProjectLifecycleNativeMethodTransformer.Binding.content(
                                model,
                                TargetClassTable.value(TABLE, version, MODEL_SAVE_METHOD),
                                TargetClassTable.value(TABLE, version, MODEL_SAVE_DESCRIPTOR),
                                ProjectContentKind.MODEL,
                                ProjectFileOperationType.SAVE),
                        ProjectLifecycleNativeMethodTransformer.Binding.content(
                                model,
                                TargetClassTable.value(TABLE, version, MODEL_CLOSE_METHOD),
                                TargetClassTable.value(TABLE, version, MODEL_CLOSE_DESCRIPTOR),
                                ProjectContentKind.MODEL,
                                ProjectFileOperationType.CLOSE),
                        ProjectLifecycleNativeMethodTransformer.Binding.content(
                                animation,
                                TargetClassTable.value(TABLE, version, ANIMATION_SAVE_METHOD),
                                TargetClassTable.value(TABLE, version, ANIMATION_SAVE_DESCRIPTOR),
                                ProjectContentKind.ANIMATION,
                                ProjectFileOperationType.SAVE),
                        ProjectLifecycleNativeMethodTransformer.Binding.content(
                                animation,
                                TargetClassTable.value(TABLE, version, ANIMATION_CLOSE_METHOD),
                                TargetClassTable.value(TABLE, version, ANIMATION_CLOSE_DESCRIPTOR),
                                ProjectContentKind.ANIMATION,
                                ProjectFileOperationType.CLOSE))));
    }
}
