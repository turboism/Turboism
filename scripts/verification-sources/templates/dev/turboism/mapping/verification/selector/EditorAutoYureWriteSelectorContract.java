package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for native Editor auto-Yure (Auto Sway) authoring writes.
 *
 * <p>Evidence (exact public class-file observation across Cubism 5.1.00 through 5.3.05):</p>
 * <ul>
 *   <li>{@code YureDeformConfig(float, float, float, double)} and
 *       {@code AutoYureConfig(YureDeformConfig, YureDeformConfig, boolean, YureRootDirection, boolean)}
 *       construct immutable native Auto Sway configuration values across all 5.1–5.3 releases.</li>
 *   <li>{@code CAutoYureConfigExtension(CWarpDeformerSource)}, {@code addConfig}, and
 *       {@code removeConfig} persist per-parameter bindings on warp deformer sources.</li>
 *   <li>The non-dialog sway generator service ({@code com.live2d.cubism.doc.model.deformer.autoYure.a}
 *       in 5.1.00; {@code com.live2d.cubism.doc.model.deformer.autoYure.e} in 5.1.01–5.3.05)
 *       generates left and right sway keyforms without opening {@code AutoYureDialog} or relying on
 *       UI selection state.</li>
 *   <li>Undo is admitted through verified {@code ACParameterControllableHandler.createUndo_forKeyformEdit},
 *       {@code ACParameterControllableHandler$Undo_AddOrRemove_Extension}, and {@code SimpleUndo}
 *       entries attached to the root {@code GroupUndo} edit.</li>
 * </ul>
 */
public final class EditorAutoYureWriteSelectorContract {

    /** Cubism Editor version for the primary reference verification record. */
    public static final String CUBISM_VERSION = "${record:cubism-5.3.02-editor-model.json:cubismVersion}";

    /** Adapter slice identifier owning the Auto Sway write verification record. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier required to authorize native Auto Sway authoring writes. */
    public static final String CAPABILITY_ID = "cubism.editor-model.auto-yure.write";

    /** Verified selector aliases required by {@link #CAPABILITY_ID}. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.app-controller.instance",
            "cubism.editor-model.app-controller.current-document",
            "cubism.editor-model.modeling-document.class",
            "cubism.editor-model.modeling-document.edit-mode",
            "cubism.editor-model.modeling-document.last-active-view",
            "cubism.editor-model.view.complete-pack",
            "cubism.editor-model.model.all-deformers",
            "cubism.editor-model.model-source.update-instances",
            "cubism.editor-model.warp.class",
            "cubism.editor-model.deformer.source",
            "cubism.editor-model.warp-source.class",
            "cubism.editor-model.model.parameter-set",
            "cubism.editor-model.parameter-set.parameters",
            "cubism.editor-model.parameter.class",
            "cubism.editor-model.parameter.source",
            "cubism.editor-model.parameter-source.guid",
            "cubism.editor-model.parameter.id",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.id.value",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.parameter-controllable-source.extensions",
            "cubism.editor-model.parameter-controllable-source.add-extension",
            "cubism.editor-model.parameter-controllable-source.remove-extension",
            "cubism.editor-model.parameter-controllable-source.handler",
            "cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit",
            "cubism.editor-model.undo-add-remove-extension.create",
            "cubism.editor-model.simple-undo.create",
            "cubism.editor-model.undo.add",
            "cubism.editor-model.undo.add-listener",
            "cubism.editor-model.undo-listener.class",
            "cubism.editor-model.auto-yure-config-extension.class",
            "cubism.editor-model.auto-yure-config-extension.create",
            "cubism.editor-model.auto-yure-config-extension.param-to-config-map",
            "cubism.editor-model.auto-yure-config-extension.add-config",
            "cubism.editor-model.auto-yure-config-extension.remove-config",
            "cubism.editor-model.auto-yure-config.class",
            "cubism.editor-model.auto-yure-config.create",
            "cubism.editor-model.auto-yure-config-root-direction.class",
            "cubism.editor-model.auto-yure-config-root-direction.top",
            "cubism.editor-model.auto-yure-config-root-direction.right",
            "cubism.editor-model.auto-yure-config-root-direction.bottom",
            "cubism.editor-model.auto-yure-config-root-direction.left",
            "cubism.editor-model.yure-deform-config.class",
            "cubism.editor-model.yure-deform-config.create",
            "cubism.editor-model.auto-yure-creator.create",
            "cubism.editor-model.auto-yure-creator.apply",
            "cubism.editor-model.auto-yure-creator.key-values");

    private EditorAutoYureWriteSelectorContract() {}
}
