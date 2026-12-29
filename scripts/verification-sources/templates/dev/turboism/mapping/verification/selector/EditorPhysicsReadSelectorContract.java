package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for Editor physics settings document reads.
 *
 * <p>Evidence (exact public class-file observation, Cubism 5.2.03, 5.3.02,
 * and 5.3.03):
 * {@code CModelSource.getPhysicsSettingsSourceSet()} exposes gravity/wind as
 * {@code GVector2} ({@code getX()}/{@code getY()}), an optional settings FPS,
 * and the source list; each {@code CPhysicsSettingsSource} exposes its id
 * ({@code CPhysicsSettingId extends Id}), name, total angle, and input/output/
 * vertex collections (counts read through {@code List} semantics).</p>
 */
public final class EditorPhysicsReadSelectorContract {

    /** Verification contract constant {@code CUBISM_VERSION}. */
    public static final String CUBISM_VERSION = "${record:cubism-5.3.02-editor-model.json:cubismVersion}";

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-model.physics.read";

    /** Write capability identifier for replacing Editor physics settings documents. */
    public static final String WRITE_CAPABILITY_ID = "cubism.editor-model.physics.write";

    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.model-source.physics-settings-source-set",
            "cubism.editor-model.physics-settings-source-set.class",
            "cubism.editor-model.physics-settings-source-set.gravity",
            "cubism.editor-model.physics-settings-source-set.wind",
            "cubism.editor-model.physics-settings-source-set.setting-fps",
            "cubism.editor-model.physics-settings-source-set.sources",
            "cubism.editor-model.physics-settings-source.class",
            "cubism.editor-model.physics-settings-source.id",
            "cubism.editor-model.physics-settings-source.name",
            "cubism.editor-model.physics-settings-source.total-angle",
            "cubism.editor-model.physics-settings-source.inputs",
            "cubism.editor-model.physics-settings-source.outputs",
            "cubism.editor-model.physics-settings-source.vertices",
            "cubism.editor-model.vector2.class",
            "cubism.editor-model.vector2.x",
            "cubism.editor-model.vector2.y",
            "cubism.editor-model.id.value");

    /** Selector aliases required to replace Editor physics settings documents. */
    public static final Set<String> WRITE_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.model-source.physics-settings-source-set",
            "cubism.editor-model.physics-settings-source-set.class",
            "cubism.editor-model.physics-settings-source-set.gravity",
            "cubism.editor-model.physics-settings-source-set.wind",
            "cubism.editor-model.physics-settings-source-set.setting-fps",
            "cubism.editor-model.physics-settings-source-set.sources",
            "cubism.editor-model.physics-settings-source.class",
            "cubism.editor-model.physics-settings-source.id",
            "cubism.editor-model.physics-settings-source.name",
            "cubism.editor-model.physics-settings-source.total-angle",
            "cubism.editor-model.physics-settings-source.inputs",
            "cubism.editor-model.physics-settings-source.outputs",
            "cubism.editor-model.physics-settings-source.vertices",
            "cubism.editor-model.vector2.class",
            "cubism.editor-model.vector2.x",
            "cubism.editor-model.vector2.y",
            "cubism.editor-model.id.value",
            "cubism.editor-model.model.parameter-set",
            "cubism.editor-model.parameter-set.parameters",
            "cubism.editor-model.parameter.source",
            "cubism.editor-model.parameter.id",
            "cubism.editor-model.parameter-source.guid",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.model-source.update-instances");

    private EditorPhysicsReadSelectorContract() {}
}
