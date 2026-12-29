package dev.turboism.mapping.verification.selector;

import dev.turboism.internal.ReviewedVersions;
import java.util.Set;

/**
 * Exact reviewed Cubism selector contract for the native PSD raw-image replace seam.
 *
 * <p>The native process owns the Import PSD transaction. The adapter only reads the current edit
 * state and invokes the explicit five-argument entry; the begin/end and GroupUndo selectors below
 * are retained as static evidence of that ownership and are deliberately not invoked by the
 * adapter.</p>
 */
public final class EditorRawImagePsdReplaceSelectorContract {
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-model.psd.raw-image.replace";
    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "adapter.editor-model.readwrite";
    /** Reviewed generations carrying both native replacement and issued-PSD export dependencies. */
    public static final Set<String> SUPPORTED_CUBISM_VERSIONS = ReviewedVersions.since("5.0.00");

    /** Existing exact selectors reused for the current document/edit-state checks. */
    public static final String APP_CONTROLLER_CLASS_ALIAS = "cubism.editor-model.app-controller.class";

    /** Selector alias constant {@code MODELING_DOCUMENT_CLASS_ALIAS}. */
    public static final String MODELING_DOCUMENT_CLASS_ALIAS = "cubism.editor-model.modeling-document.class";
    /** Selector alias constant {@code CURRENT_EDIT_MODE_ALIAS}. */
    public static final String CURRENT_EDIT_MODE_ALIAS = "cubism.editor-command.canvas.edit-mode";
    /** Selector alias constant {@code EDITING_STATE_ALIAS}. */
    public static final String EDITING_STATE_ALIAS = "cubism.editor-command.canvas.is-editing";
    /** Selector alias constant {@code LAYERED_IMAGE_CLASS_ALIAS}. */
    public static final String LAYERED_IMAGE_CLASS_ALIAS = EditorRawImagePsdSelectorContract.LAYERED_IMAGE_CLASS_ALIAS;

    /** Exact Kotlin-object receiver selectors for {@code com.live2d.cubism.process.psd.a}. */
    public static final String PSD_IMPORT_PROCESS_CLASS_ALIAS = "cubism.editor-model.psd-import-process.class";

    /** Selector alias constant {@code PSD_IMPORT_PROCESS_INSTANCE_ALIAS}. */
    public static final String PSD_IMPORT_PROCESS_INSTANCE_ALIAS = "cubism.editor-model.psd-import-process.instance";
    /** Selector alias constant {@code PSD_IMPORT_REPLACE_ALIAS}. */
    public static final String PSD_IMPORT_REPLACE_ALIAS = "cubism.editor-model.psd-import-process.replace";

    // Static evidence selectors for the transaction native owns (native-edit-mode.class,
    // native-edit-mode.begin/end, group-undo.class) are deliberately not declared here: the
    // adapter never resolves or invokes them, and generated contracts may only carry literals
    // that exist in the reviewed record universe.
    /**
     * Aliases invoked by this internal slice and therefore required for production admission.
     * Transaction evidence is deliberately kept out of this set: the native five-argument entry
     * owns that boundary and the adapter never resolves or invokes begin/end/GroupUndo members.
     */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            APP_CONTROLLER_CLASS_ALIAS,
            MODELING_DOCUMENT_CLASS_ALIAS,
            CURRENT_EDIT_MODE_ALIAS,
            EDITING_STATE_ALIAS,
            LAYERED_IMAGE_CLASS_ALIAS,
            PSD_IMPORT_PROCESS_CLASS_ALIAS,
            PSD_IMPORT_PROCESS_INSTANCE_ALIAS,
            PSD_IMPORT_REPLACE_ALIAS);

    private EditorRawImagePsdReplaceSelectorContract() {}
}
