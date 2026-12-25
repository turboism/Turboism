package dev.turboism.mapping.verification.selector;

import java.util.HashSet;
import java.util.Set;

/**
 * Exact additive selector contract for non-dialog programmatic physics-to-animation baking
 * across Cubism Editor 5.0.00+.
 */
public final class EditorPhysicsBakeSelectorContract {

    /** Cubism Editor version for the primary reference verification record. */
    public static final String CUBISM_VERSION = "${record:cubism-5.3.02-editor-model.json:cubismVersion}";

    /** Adapter slice identifier owning the verification record. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier required to authorize non-dialog physics-to-animation baking. */
    public static final String CAPABILITY_ID = "cubism.editor-model.physics.bake";

    /** Newly added verified selector aliases contributed by this contract across Cubism 5.0.00+. */
    public static final Set<String> NEW_ALIASES = Set.of(
            "cubism.editor-model.model-source.create-model-instance",
            "cubism.editor-model.model.save-parameters",
            "cubism.editor-model.model.load-parameters",
            "cubism.editor-model.parameter.set-value",
            "cubism.editor-model.physics-settings-source.enable",
            "cubism.editor-model.physics-output.destination",
            "cubism.editor-model.physics-controller.companion",
            "cubism.editor-model.physics-controller.step",
            "cubism.editor-model.physics-engine.create",
            "cubism.editor-model.physics-bake.noop-callback",
            "cubism.editor-model.mutable-sequence.companion",
            "cubism.editor-model.mutable-sequence.optimize-curve",
            "cubism.editor-model.mutable-sequence.clear",
            "cubism.editor-model.mutable-sequence.double-value",
            "cubism.editor-model.mutable-sequence.set-double-value-auto",
            "cubism.editor-model.mutable-sequence.points",
            "cubism.editor-model.mutable-sequence.create",
            "cubism.editor-model.bezier-point.pos",
            "cubism.editor-model.bezier-point.value");

    /** Verified selector aliases required by {@link #CAPABILITY_ID}. */
    public static final Set<String> REQUIRED_ALIASES = buildRequiredAliases();

    private static Set<String> buildRequiredAliases() {
        final HashSet<String> values = new HashSet<>(NEW_ALIASES);
        values.addAll(EditorAnimationTimelineReadSelectorContract.REQUIRED_ALIASES);
        values.addAll(EditorAnimationTimelineEditSelectorContract.ENVELOPE_ALIASES);
        values.addAll(Set.of(
                "cubism.editor-model.model-source.physics-settings-source-set",
                "cubism.editor-model.physics-settings-source-set.sources",
                "cubism.editor-model.physics-settings-source-set.gravity",
                "cubism.editor-model.physics-settings-source-set.wind",
                "cubism.editor-model.physics-settings-source-set.setting-fps",
                "cubism.editor-model.physics-settings-source.id",
                "cubism.editor-model.physics-settings-source.name",
                "cubism.editor-model.physics-settings-source.outputs",
                "cubism.editor-model.render-type.normal",
                "cubism.editor-model.model.parameter-set",
                "cubism.editor-model.parameter-set.parameters",
                "cubism.editor-model.parameter.id",
                "cubism.editor-model.parameter.source",
                "cubism.editor-model.parameter-source.default",
                "cubism.editor-model.parameter-source.guid",
                "cubism.editor-model.id.value",
                "cubism.editor-model.guid.value",
                "cubism.editor-model.attr-f.class",
                "cubism.editor-model.attr-f.value-data",
                "cubism.editor-model.attr.key-frames",
                "cubism.editor-model.attr.remove-value-auto",
                "cubism.editor-model.mutable-sequence.class",
                "cubism.editor-model.mutable-sequence.force-update",
                "cubism.editor-model.mutable-sequence.set-curve-type",
                "cubism.editor-model.bezier-ctrl-point.set-pos",
                "cubism.editor-model.bezier-ctrl-point.set-value",
                "cubism.editor-model.bezier-ctrl-point.set-corner",
                "cubism.editor-model.movie-info.fps",
                "cubism.editor-model.movie-info.loop-motion",
                "cubism.editor-model.scene-source.scene-instances",
                "cubism.editor-model.scene-instance.class",
                "cubism.editor-model.scene-instance.current-time",
                "cubism.editor-model.scene-time.frame",
                "cubism.editor-model.scene-time.set-frame",
                "cubism.editor-model.scene-source.deep-copy",
                "cubism.editor-model.scene-source.set-scene-name",
                "cubism.editor-model.scene-source.set-guid",
                "cubism.editor-model.scene-guid.create",
                "cubism.editor-model.animation-file-content.add-scene",
                "cubism.editor-model.animation-file-content.delete-scene",
                "cubism.editor-model.lambda-undo.create"));
        return Set.copyOf(values);
    }

    private EditorPhysicsBakeSelectorContract() {}
}
