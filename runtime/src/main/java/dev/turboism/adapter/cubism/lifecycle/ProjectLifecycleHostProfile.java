package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.compat.CubismVersionAdapter;
import dev.turboism.mapping.verification.compat.CubismVersionAdapter.VersionFacts;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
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
 *
 * @param hostVersion the host version
 * @param bindings the bindings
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

    private static final CubismVersionAdapter<ProjectLifecycleHostProfile> PROFILES =
            CubismVersionAdapter.ofFullRuntimeTable(TABLE, ProjectLifecycleHostProfile::reviewed);

    /**
     * Creates a new {@code ProjectLifecycleHostProfile} instance.
     *
     * @param hostVersion the host version
     * @param bindings the bindings
     */
    public ProjectLifecycleHostProfile {
        hostVersion = Requirements.text(hostVersion, "hostVersion");
        bindings = List.copyOf(Objects.requireNonNull(bindings, "bindings"));
        if (bindings.isEmpty()) throw new IllegalArgumentException("bindings must not be empty");
    }

    /**
     * Resolves the reviewed lifecycle bindings for a host artifact.
     *
     * @param artifact digest of the loaded host artifact
     * @return the matching profile, or empty when the artifact is unreviewed
     * @throws NullPointerException when {@code artifact} is null
     */
    public static Optional<ProjectLifecycleHostProfile> forArtifact(final HostArtifactDigest artifact) {
        return PROFILES.forArtifact(artifact);
    }

    /**
     * Resolves the reviewed lifecycle binding set by declared reviewed generation.
     *
     * @param version host-declared reviewed version
     * @return the matching profile, or empty for any unreviewed or unadmitted version
     */
    public static Optional<ProjectLifecycleHostProfile> forReviewedVersion(final String version) {
        if (version == null) {
            return Optional.empty();
        }
        return PROFILES.forReviewedVersion(version);
    }

    private static ProjectLifecycleHostProfile reviewed(final VersionFacts facts) {
        final String app = facts.value(APP_OWNER);
        final String model = facts.value(MODEL_OWNER);
        final String animation = facts.value(ANIMATION_OWNER);
        final List<String> declared = facts.classes();
        if (!declared.equals(List.of(app, model, animation))) {
            throw new IllegalStateException("project-lifecycle table scopes " + declared + " for version "
                    + facts.version() + " but names " + List.of(app, model, animation));
        }

        return new ProjectLifecycleHostProfile(
                facts.version(),
                List.of(
                        ProjectLifecycleNativeMethodTransformer.Binding.modelOpen(
                                app, facts.value(MODEL_OPEN_METHOD), facts.value(MODEL_OPEN_DESCRIPTOR)),
                        ProjectLifecycleNativeMethodTransformer.Binding.animationOpen(
                                app, facts.value(ANIMATION_OPEN_METHOD), facts.value(ANIMATION_OPEN_DESCRIPTOR)),
                        ProjectLifecycleNativeMethodTransformer.Binding.editorExit(
                                app, facts.value(EDITOR_EXIT_METHOD), facts.value(EDITOR_EXIT_DESCRIPTOR)),
                        ProjectLifecycleNativeMethodTransformer.Binding.content(
                                model,
                                facts.value(MODEL_SAVE_METHOD),
                                facts.value(MODEL_SAVE_DESCRIPTOR),
                                ProjectContentKind.MODEL,
                                ProjectFileOperationType.SAVE),
                        ProjectLifecycleNativeMethodTransformer.Binding.content(
                                model,
                                facts.value(MODEL_CLOSE_METHOD),
                                facts.value(MODEL_CLOSE_DESCRIPTOR),
                                ProjectContentKind.MODEL,
                                ProjectFileOperationType.CLOSE),
                        ProjectLifecycleNativeMethodTransformer.Binding.content(
                                animation,
                                facts.value(ANIMATION_SAVE_METHOD),
                                facts.value(ANIMATION_SAVE_DESCRIPTOR),
                                ProjectContentKind.ANIMATION,
                                ProjectFileOperationType.SAVE),
                        ProjectLifecycleNativeMethodTransformer.Binding.content(
                                animation,
                                facts.value(ANIMATION_CLOSE_METHOD),
                                facts.value(ANIMATION_CLOSE_DESCRIPTOR),
                                ProjectContentKind.ANIMATION,
                                ProjectFileOperationType.CLOSE)));
    }
}
