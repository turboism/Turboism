package dev.turboism.mapping.verification.selector;

import dev.turboism.internal.ReviewedVersions;
import java.util.Set;

/**
 * Exact reviewed Cubism selector contract for raw-image PSD export and parse.
 *
 * <p>The contract deliberately includes the identity and layer-tree reads needed to prove that
 * the selected raw image and the parsed export are the intended resources. It does not authorize
 * a generic image export or an implementation-owned layer matcher.</p>
 */
public final class EditorRawImagePsdSelectorContract {
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-model.psd.raw-image.export";
    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "adapter.editor-model.readwrite";
    /** Reviewed generations carrying every identity, native export and integrity selector. */
    public static final Set<String> SUPPORTED_CUBISM_VERSIONS = ReviewedVersions.since("5.0.00");

    /**
     * Exact installations whose {@code ACLayerEntry} has no {@code isTransparencyShapesLayer}
     * member: the transparency-shape attribute is unrepresentable on the 5.2 document model, so
     * nothing exists for the export fidelity comparison to preserve there. The save path is
     * otherwise identical, so admission requires every other alias on these generations.
     */
    public static final Set<String> TRANSPARENCY_SHAPES_ABSENT_VERSIONS = ReviewedVersions.between("5.0.00", "5.2.03");

    /** Aliases that only the 5.3 layer model carries. */
    public static final Set<String> TRANSPARENCY_SHAPES_ALIASES =
            Set.of("cubism.editor-model.layer-entry.transparency-shapes");

    /** Selector alias constant {@code MODEL_SOURCE_TEXTURE_MANAGER_ALIAS}. */
    public static final String MODEL_SOURCE_TEXTURE_MANAGER_ALIAS = "cubism.editor-model.model-source.texture-manager";
    /** Selector alias constant {@code TEXTURE_MANAGER_RAW_IMAGES_ALIAS}. */
    public static final String TEXTURE_MANAGER_RAW_IMAGES_ALIAS = "cubism.editor-model.texture-manager.raw-images";
    /** Selector alias constant {@code LAYERED_IMAGE_WRAPPER_IMAGE_ALIAS}. */
    public static final String LAYERED_IMAGE_WRAPPER_IMAGE_ALIAS = "cubism.editor-model.layered-image-wrapper.image";
    /** Selector alias constant {@code LAYERED_IMAGE_CLASS_ALIAS}. */
    public static final String LAYERED_IMAGE_CLASS_ALIAS = "cubism.editor-model.layered-image.class";
    /** Selector alias constant {@code LAYERED_IMAGE_GUID_ALIAS}. */
    public static final String LAYERED_IMAGE_GUID_ALIAS = "cubism.editor-model.layered-image.guid";
    /** Selector alias constant {@code LAYERED_IMAGE_NAME_ALIAS}. */
    public static final String LAYERED_IMAGE_NAME_ALIAS = "cubism.editor-model.layered-image.name";
    /** Selector alias constant {@code LAYERED_IMAGE_WIDTH_ALIAS}. */
    public static final String LAYERED_IMAGE_WIDTH_ALIAS = "cubism.editor-model.layered-image.width";
    /** Selector alias constant {@code LAYERED_IMAGE_HEIGHT_ALIAS}. */
    public static final String LAYERED_IMAGE_HEIGHT_ALIAS = "cubism.editor-model.layered-image.height";
    /** Selector alias constant {@code LAYERED_IMAGE_PSD_DOC_ALIAS}. */
    public static final String LAYERED_IMAGE_PSD_DOC_ALIAS = "cubism.editor-model.layered-image.psd-doc";
    /** Selector alias constant {@code LAYERED_IMAGE_CHILDREN_ALIAS}. */
    public static final String LAYERED_IMAGE_CHILDREN_ALIAS = "cubism.editor-model.layered-image.children";
    /** Selector alias constant {@code LAYER_ENTRY_CLASS_ALIAS}. */
    public static final String LAYER_ENTRY_CLASS_ALIAS = "cubism.editor-model.layer-entry.class";
    /** Selector alias constant {@code LAYER_ENTRY_GUID_ALIAS}. */
    public static final String LAYER_ENTRY_GUID_ALIAS = "cubism.editor-model.layer-entry.guid";
    /** Selector alias constant {@code LAYER_ENTRY_NAME_ALIAS}. */
    public static final String LAYER_ENTRY_NAME_ALIAS = "cubism.editor-model.layer-entry.name";
    /** Selector alias constant {@code LAYER_ENTRY_VISIBLE_ALIAS}. */
    public static final String LAYER_ENTRY_VISIBLE_ALIAS = "cubism.editor-model.layer-entry.visible";
    /** Selector alias constant {@code LAYER_ENTRY_CLIPPING_ALIAS}. */
    public static final String LAYER_ENTRY_CLIPPING_ALIAS = "cubism.editor-model.layer-entry.clipping";
    /** Selector alias constant {@code LAYER_ENTRY_OPACITY_ALIAS}. */
    public static final String LAYER_ENTRY_OPACITY_ALIAS = "cubism.editor-model.layer-entry.opacity";
    /** Selector alias constant {@code LAYER_ENTRY_BLEND_ALIAS}. */
    public static final String LAYER_ENTRY_BLEND_ALIAS = "cubism.editor-model.layer-entry.blend";
    /** Selector alias constant {@code LAYER_ENTRY_TRANSPARENCY_SHAPES_ALIAS}. */
    public static final String LAYER_ENTRY_TRANSPARENCY_SHAPES_ALIAS =
            "cubism.editor-model.layer-entry.transparency-shapes";
    /** Selector alias constant {@code BLEND_CLASS_ALIAS}. */
    public static final String BLEND_CLASS_ALIAS = "cubism.editor-model.blend.class";
    /** Selector alias constant {@code BLEND_PSD_VALUE_ALIAS}. */
    public static final String BLEND_PSD_VALUE_ALIAS = "cubism.editor-model.blend.psd-value";
    /** Selector alias constant {@code PSD_BLEND_CLASS_ALIAS}. */
    public static final String PSD_BLEND_CLASS_ALIAS = "cubism.editor-model.psd-blend.class";
    /** Selector alias constant {@code PSD_BLEND_KEY_ALIAS}. */
    public static final String PSD_BLEND_KEY_ALIAS = "cubism.editor-model.psd-blend.key";
    /** Selector alias constant {@code LAYER_IDENTIFIER_CLASS_ALIAS}. */
    public static final String LAYER_IDENTIFIER_CLASS_ALIAS = "cubism.editor-model.layer-identifier.class";
    /** Selector alias constant {@code LAYER_IDENTIFIER_ID_ALIAS}. */
    public static final String LAYER_IDENTIFIER_ID_ALIAS = "cubism.editor-model.layer-identifier.id";
    /** Selector alias constant {@code LAYER_GROUP_LAYER_IDENTIFIER_ALIAS}. */
    public static final String LAYER_GROUP_LAYER_IDENTIFIER_ALIAS = "cubism.editor-model.layer-group.layer-identifier";
    /** Selector alias constant {@code LAYER_CLASS_ALIAS}. */
    public static final String LAYER_CLASS_ALIAS = "cubism.editor-model.layer.class";
    /** Selector alias constant {@code LAYER_LAYER_IDENTIFIER_ALIAS}. */
    public static final String LAYER_LAYER_IDENTIFIER_ALIAS = "cubism.editor-model.layer.layer-identifier";
    /** Selector alias constant {@code LAYER_BOUNDS_ALIAS}. */
    public static final String LAYER_BOUNDS_ALIAS = "cubism.editor-model.layer.bounds";
    /** Selector alias constant {@code RECT_CLASS_ALIAS}. */
    public static final String RECT_CLASS_ALIAS = "cubism.editor-model.rect.class";
    /** Selector alias constant {@code RECT_X_ALIAS}. */
    public static final String RECT_X_ALIAS = "cubism.editor-model.rect.x";
    /** Selector alias constant {@code RECT_Y_ALIAS}. */
    public static final String RECT_Y_ALIAS = "cubism.editor-model.rect.y";
    /** Selector alias constant {@code RECT_WIDTH_ALIAS}. */
    public static final String RECT_WIDTH_ALIAS = "cubism.editor-model.rect.width";
    /** Selector alias constant {@code RECT_HEIGHT_ALIAS}. */
    public static final String RECT_HEIGHT_ALIAS = "cubism.editor-model.rect.height";
    /** Selector alias constant {@code LAYER_GROUP_CLASS_ALIAS}. */
    public static final String LAYER_GROUP_CLASS_ALIAS = "cubism.editor-model.layer-group.class";
    /** Selector alias constant {@code LAYER_GROUP_CHILDREN_ALIAS}. */
    public static final String LAYER_GROUP_CHILDREN_ALIAS = "cubism.editor-model.layer-group.children";
    /** Selector alias constant {@code GUID_VALUE_ALIAS}. */
    public static final String GUID_VALUE_ALIAS = "cubism.editor-model.guid.value";

    /** Selector alias constant {@code PSD_DOCUMENT_CLASS_ALIAS}. */
    public static final String PSD_DOCUMENT_CLASS_ALIAS = "cubism.editor-model.psd-document.class";
    /** Selector alias constant {@code PSD_DOCUMENT_COMPANION_ALIAS}. */
    public static final String PSD_DOCUMENT_COMPANION_ALIAS = "cubism.editor-model.psd-document.companion";
    /** Selector alias constant {@code PSD_DOCUMENT_COMPANION_CLASS_ALIAS}. */
    public static final String PSD_DOCUMENT_COMPANION_CLASS_ALIAS = "cubism.editor-model.psd-document-companion.class";
    /** Selector alias constant {@code PSD_DOCUMENT_PARSE_FILE_ALIAS}. */
    public static final String PSD_DOCUMENT_PARSE_FILE_ALIAS = "cubism.editor-model.psd-document.parse-file";
    /** Selector alias constant {@code LAYERED_IMAGE_FROM_PSD_ALIAS}. */
    public static final String LAYERED_IMAGE_FROM_PSD_ALIAS = "cubism.editor-model.layered-image.from-psd";
    /** Selector alias constant {@code LAYERED_IMAGE_SAVE_PSD_ALIAS}. */
    public static final String LAYERED_IMAGE_SAVE_PSD_ALIAS = "cubism.editor-model.layered-image.save-psd";
    /** Selector alias constant {@code PSD_PROGRESS_CLASS_ALIAS}. */
    public static final String PSD_PROGRESS_CLASS_ALIAS = "cubism.editor-model.psd-progress.class";
    /** Selector alias constant {@code PSD_PROGRESS_DEFAULT_ALIAS}. */
    public static final String PSD_PROGRESS_DEFAULT_ALIAS = "cubism.editor-model.psd-progress.default";

    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            MODEL_SOURCE_TEXTURE_MANAGER_ALIAS,
            TEXTURE_MANAGER_RAW_IMAGES_ALIAS,
            LAYERED_IMAGE_WRAPPER_IMAGE_ALIAS,
            LAYERED_IMAGE_CLASS_ALIAS,
            LAYERED_IMAGE_GUID_ALIAS,
            LAYERED_IMAGE_PSD_DOC_ALIAS,
            LAYERED_IMAGE_CHILDREN_ALIAS,
            LAYER_ENTRY_CLASS_ALIAS,
            LAYER_ENTRY_GUID_ALIAS,
            LAYER_ENTRY_NAME_ALIAS,
            LAYER_ENTRY_VISIBLE_ALIAS,
            LAYER_ENTRY_CLIPPING_ALIAS,
            LAYER_ENTRY_OPACITY_ALIAS,
            LAYER_ENTRY_BLEND_ALIAS,
            LAYER_ENTRY_TRANSPARENCY_SHAPES_ALIAS,
            LAYER_GROUP_CLASS_ALIAS,
            LAYER_GROUP_CHILDREN_ALIAS,
            LAYER_GROUP_LAYER_IDENTIFIER_ALIAS,
            LAYER_CLASS_ALIAS,
            LAYER_LAYER_IDENTIFIER_ALIAS,
            LAYER_BOUNDS_ALIAS,
            LAYER_IDENTIFIER_CLASS_ALIAS,
            LAYER_IDENTIFIER_ID_ALIAS,
            RECT_CLASS_ALIAS,
            RECT_X_ALIAS,
            RECT_Y_ALIAS,
            RECT_WIDTH_ALIAS,
            RECT_HEIGHT_ALIAS,
            BLEND_CLASS_ALIAS,
            BLEND_PSD_VALUE_ALIAS,
            PSD_BLEND_CLASS_ALIAS,
            PSD_BLEND_KEY_ALIAS,
            GUID_VALUE_ALIAS,
            LAYERED_IMAGE_NAME_ALIAS,
            LAYERED_IMAGE_WIDTH_ALIAS,
            LAYERED_IMAGE_HEIGHT_ALIAS,
            PSD_DOCUMENT_CLASS_ALIAS,
            PSD_DOCUMENT_COMPANION_ALIAS,
            PSD_DOCUMENT_COMPANION_CLASS_ALIAS,
            PSD_DOCUMENT_PARSE_FILE_ALIAS,
            LAYERED_IMAGE_FROM_PSD_ALIAS,
            LAYERED_IMAGE_SAVE_PSD_ALIAS,
            PSD_PROGRESS_CLASS_ALIAS,
            PSD_PROGRESS_DEFAULT_ALIAS);

    private EditorRawImagePsdSelectorContract() {}
}
