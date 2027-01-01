package dev.turboism.adapter.cubism.editor.timeline.loopassist;

import dev.turboism.mapping.verification.compat.CubismVersionAdapter;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable per-version host symbol profile for Cubism's native loop motion edit assist engine,
 * loaded from {@code target-classes/animation-loop-edit-assist.json} through
 * {@link CubismVersionAdapter}.
 *
 * <p>Cubism introduced loop motion edit assist in {@code 5.2.00} and evolved it across two
 * generations:</p>
 * <ul>
 *   <li>{@code 5.0.00}–{@code 5.1.03}: {@link Mode#NOOP} (feature absent).</li>
 *   <li>{@code 5.2.00}–{@code 5.2.02}: {@link Mode#POST_SYNC} (single post-mutation sync call
 *       accepting {@code CSceneSource}).</li>
 *   <li>{@code 5.2.03}–{@code 5.3.05}: {@link Mode#BEFORE_AFTER_SNAPSHOT} (pre-mutation snapshot
 *       call followed by post-mutation diff/mirror call and static snapshot field cleanup).</li>
 * </ul>
 *
 * <p>Construction fails closed: an unadmitted version, malformed table, unknown mode, or missing
 * symbol key stops binding before any host class loads.</p>
 */
final class AnimationLoopEditAssistHostProfile {

    static final String TABLE = "animation-loop-edit-assist";

    private static final String MODE_KEY = "mode";
    private static final String ASSIST_OWNER_KEY = "assistOwner";
    private static final String ASSIST_INSTANCE_FIELD_KEY = "assistInstanceField";
    private static final String BEFORE_EDIT_METHOD_KEY = "beforeEditMethod";
    private static final String AFTER_EDIT_METHOD_KEY = "afterEditMethod";
    private static final String STATE_FIELD_B_KEY = "stateFieldB";
    private static final String STATE_FIELD_C_KEY = "stateFieldC";
    private static final String STATE_FIELD_D_KEY = "stateFieldD";
    private static final String STATE_FIELD_E_KEY = "stateFieldE";
    private static final String STATE_FIELD_F_KEY = "stateFieldF";
    private static final String SNAPSHOT_FIELD_H_KEY = "snapshotFieldH";
    private static final String SNAPSHOT_FIELD_I_KEY = "snapshotFieldI";
    private static final String SNAPSHOT_RANGE_FIELD_J_KEY = "snapshotRangeFieldJ";

    private static final CubismVersionAdapter<AnimationLoopEditAssistHostProfile> ADAPTER =
            CubismVersionAdapter.ofFullRuntimeTable(TABLE, AnimationLoopEditAssistHostProfile::new);

    /** Execution strategy for one reviewed Cubism generation. */
    enum Mode {
        /** Host generation does not support loop motion edit assist. */
        NOOP,
        /** Host generation runs a single post-mutation sync call. */
        POST_SYNC,
        /** Host generation captures a pre-mutation snapshot and runs post-mutation diff/mirror. */
        BEFORE_AFTER_SNAPSHOT;

        private static Mode parse(final String raw, final String version) {
            return switch (Objects.requireNonNull(raw, "mode")) {
                case "noop" -> NOOP;
                case "post-sync" -> POST_SYNC;
                case "before-after-snapshot" -> BEFORE_AFTER_SNAPSHOT;
                default ->
                    throw new IllegalStateException(
                            "Unsupported animation-loop-edit-assist mode '" + raw + "' for version " + version);
            };
        }
    }

    private final String version;
    private final List<String> classes;
    private final String sceneSourceClass;
    private final Mode mode;
    private final String assistOwner;
    private final String assistInstanceField;
    private final String beforeEditMethod;
    private final String afterEditMethod;
    private final List<String> cleanupFields;

    private AnimationLoopEditAssistHostProfile(final CubismVersionAdapter.VersionFacts facts) {
        this.version = facts.version();
        this.classes = facts.classes();
        if (this.classes.isEmpty()) {
            throw new IllegalStateException(
                    "Table '" + TABLE + "' declares no host classes for version " + this.version);
        }
        this.sceneSourceClass = this.classes.get(0);
        this.mode = Mode.parse(facts.value(MODE_KEY), this.version);
        if (this.mode == Mode.NOOP) {
            this.assistOwner = null;
            this.assistInstanceField = null;
            this.beforeEditMethod = null;
            this.afterEditMethod = null;
            this.cleanupFields = List.of();
        } else if (this.mode == Mode.POST_SYNC) {
            this.assistOwner = facts.value(ASSIST_OWNER_KEY);
            this.assistInstanceField = facts.value(ASSIST_INSTANCE_FIELD_KEY);
            this.beforeEditMethod = null;
            this.afterEditMethod = facts.value(AFTER_EDIT_METHOD_KEY);
            this.cleanupFields = List.of(
                    facts.value(STATE_FIELD_B_KEY),
                    facts.value(STATE_FIELD_C_KEY),
                    facts.value(STATE_FIELD_D_KEY),
                    facts.value(STATE_FIELD_E_KEY),
                    facts.value(STATE_FIELD_F_KEY));
        } else {
            this.assistOwner = facts.value(ASSIST_OWNER_KEY);
            this.assistInstanceField = facts.value(ASSIST_INSTANCE_FIELD_KEY);
            this.beforeEditMethod = facts.value(BEFORE_EDIT_METHOD_KEY);
            this.afterEditMethod = facts.value(AFTER_EDIT_METHOD_KEY);
            this.cleanupFields = List.of(
                    facts.value(STATE_FIELD_B_KEY),
                    facts.value(STATE_FIELD_C_KEY),
                    facts.value(STATE_FIELD_D_KEY),
                    facts.value(STATE_FIELD_E_KEY),
                    facts.value(STATE_FIELD_F_KEY),
                    facts.value(SNAPSHOT_FIELD_H_KEY),
                    facts.value(SNAPSHOT_FIELD_I_KEY),
                    facts.value(SNAPSHOT_RANGE_FIELD_J_KEY));
        }
    }

    /**
     * Resolves the reviewed host profile for one Cubism Editor version.
     *
     * @param cubismVersion exact reviewed Cubism Editor version string
     * @return the profile, or empty when the version is unreviewed or not admitted
     */
    static Optional<AnimationLoopEditAssistHostProfile> forVersion(final String cubismVersion) {
        if (cubismVersion == null || cubismVersion.isBlank()) {
            return Optional.empty();
        }
        return ADAPTER.forReviewedVersion(cubismVersion);
    }

    /**
     * Returns the reviewed Cubism Editor versions this profile supports.
     *
     * @return the admitted version list, oldest release first
     */
    static List<String> supportedVersions() {
        return ADAPTER.supportedVersions();
    }

    /**
     * Returns the exact reviewed Cubism Editor version this profile binds.
     *
     * @return the version text, such as {@code "5.3.05"}
     */
    String version() {
        return version;
    }

    /**
     * Returns the host classes this generation declares.
     *
     * @return the declared JVM internal names, in table order
     */
    List<String> classes() {
        return classes;
    }

    /**
     * Returns the JVM internal name of {@code CSceneSource} declared for this generation.
     *
     * @return the {@code CSceneSource} internal name
     */
    String sceneSourceClass() {
        return sceneSourceClass;
    }

    /**
     * Returns the execution mode for this Cubism generation.
     *
     * @return the generation mode
     */
    Mode mode() {
        return mode;
    }

    /**
     * Returns the JVM internal name of the native loop assist singleton class, or {@code null} for
     * {@link Mode#NOOP}.
     *
     * @return the assist owner internal name, or {@code null}
     */
    String assistOwner() {
        return assistOwner;
    }

    /**
     * Returns the static singleton field name on {@link #assistOwner()}, or {@code null} for
     * {@link Mode#NOOP}.
     *
     * @return the singleton field name, or {@code null}
     */
    String assistInstanceField() {
        return assistInstanceField;
    }

    /**
     * Returns the pre-mutation snapshot method name, or {@code null} unless
     * {@link Mode#BEFORE_AFTER_SNAPSHOT}.
     *
     * @return the pre-mutation method name, or {@code null}
     */
    String beforeEditMethod() {
        return beforeEditMethod;
    }

    /**
     * Returns the post-mutation sync/mirror method name, or {@code null} for {@link Mode#NOOP}.
     *
     * @return the post-mutation method name, or {@code null}
     */
    String afterEditMethod() {
        return afterEditMethod;
    }

    /**
     * Returns the ordered static field names cleared on cleanup for this generation.
     *
     * @return immutable list of static field names (empty for {@link Mode#NOOP})
     */
    List<String> cleanupFields() {
        return cleanupFields;
    }
}
