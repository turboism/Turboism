package dev.turboism.mapping.profile;

import dev.turboism.mapping.verification.contract.ReviewedResourceTable;

/**
 * Host UI widget class names the auto-mesh selector row instantiates.
 *
 * <p>The names are identical across every reviewed host release; the row reflects them
 * through the host class loader, so the values stay pinned here instead of spreading
 * across feature code.</p>
 *
 * <p>The obfuscated widget, event and alignment names come from the {@code automesh-ui}
 * table, because their bytes are host facts rather than plugin vocabulary. The table
 * declares no per-version override for them, so a newly reviewed release inherits the same
 * names, and {@code CubismAutoMeshUiProfileTest} refuses a table that disagrees.</p>
 */
public final class CubismAutoMeshUiProfile {
    private CubismAutoMeshUiProfile() {}

    /** Reviewed table that states the obfuscated host names of this row. */
    private static final String TABLE = "automesh-ui";

    /** Table value naming the popup-menu widget the row instantiates. */
    private static final String POPUP_MENU_TYPE_ID = "popupMenuType";

    /** Table value naming the layout-grow constant the row passes. */
    private static final String GROW_TYPE_ID = "growType";

    /** Table value naming the layout-alignment constant the row passes. */
    private static final String ALIGNMENT_TYPE_ID = "alignmentType";

    /** Table value naming the UI event the live-update entries consume. */
    private static final String EVENT_TYPE_ID = "eventType";

    /** Table value naming the direct-update event instance inside {@link #EVENT_TYPE}. */
    private static final String EVENT_DIRECT_UPDATE_FIELD_ID = "eventDirectUpdateField";

    /** Table value naming the inspector event the modeling popup consumes. */
    private static final String INSPECTOR_EVENT_TYPE_ID = "inspectorEventType";

    /** Table value naming the field of {@link #GROW_TYPE} that always expands its widget. */
    private static final String GROW_WEIGHT_FIELD_ID = "growWeightField";

    /** Table value naming the field of {@link #ALIGNMENT_TYPE} that aligns text to the trailing edge. */
    private static final String TRAILING_ALIGNMENT_FIELD_ID = "trailingAlignmentField";

    /** Table value naming the optional item-list getter of {@link #POPUP_MENU_TYPE}. */
    private static final String POPUP_ITEMS_METHOD_ID = "popupItemsMethod";

    /** Table value naming the host widget margin setter the row calls. */
    private static final String MARGIN_METHOD_ID = "marginMethod";

    /** Table value naming the Kotlin single-argument function type the host callbacks implement. */
    private static final String FUNCTION1_TYPE_ID = "function1Type";

    /** Table value naming the Kotlin Unit type a void host callback returns. */
    private static final String UNIT_TYPE_ID = "unitType";

    /** Table value naming the Kotlin synthetic-constructor marker the host constructors declare. */
    private static final String DEFAULT_MARKER_TYPE_ID = "defaultConstructorMarkerType";

    /** Label type. */
    public static final String LABEL_TYPE = "com.live2d.ui.control.CLabel";
    /** Combo type. */
    public static final String COMBO_TYPE = "com.live2d.ui.control.CComboBox";
    /** Button type. */
    public static final String BUTTON_TYPE = "com.live2d.ui.control.CButton";
    /** Row type. */
    public static final String ROW_TYPE = "com.live2d.ui.container.CHBox";
    /** Spacer type. */
    public static final String SPACER_TYPE = "com.live2d.ui.container.CSpacer";
    /** Container type. */
    public static final String CONTAINER_TYPE = "com.live2d.ui.container.CContainer";
    /** Widget type. */
    public static final String WIDGET_TYPE = "com.live2d.ui.CWidget";
    /** Vbox type. */
    public static final String VBOX_TYPE = "com.live2d.ui.container.CVBox";
    /** Titled border type. */
    public static final String TITLED_BORDER_TYPE = "com.live2d.ui.border.CTitledBorder";
    /** Border type. */
    public static final String BORDER_TYPE = "com.live2d.ui.border.CBorder";
    /** Dlg button type. */
    public static final String DLG_BUTTON_TYPE = "com.live2d.ui.control.CDlgButton";
    /** Button menu type. */
    public static final String BUTTON_MENU_TYPE = "com.live2d.ui.menu.CButtonMenu";
    /** Menu item type. */
    public static final String MENU_ITEM_TYPE = "com.live2d.ui.menu.CMenuItem";
    /** Popup menu type. */
    public static final String POPUP_MENU_TYPE = ReviewedResourceTable.baselineValue(TABLE, POPUP_MENU_TYPE_ID);
    /** Slidable int type. */
    public static final String SLIDABLE_INT_TYPE = "com.live2d.ui.control.CSlidableInt";
    /** Slidable float type. */
    public static final String SLIDABLE_FLOAT_TYPE = "com.live2d.ui.control.CSlidableFloat";
    /** Check box type. */
    public static final String CHECK_BOX_TYPE = "com.live2d.ui.control.CCheckBox";
    /** Text field type. */
    public static final String TEXT_FIELD_TYPE = "com.live2d.ui.control.CTextField";
    /** Insets type. */
    public static final String INSETS_TYPE = "com.live2d.type.CInsets";
    /** Grow type. */
    public static final String GROW_TYPE = ReviewedResourceTable.baselineValue(TABLE, GROW_TYPE_ID);
    /** Alignment type. */
    public static final String ALIGNMENT_TYPE = ReviewedResourceTable.baselineValue(TABLE, ALIGNMENT_TYPE_ID);

    /**
     * Container classes whose own live-update route re-places the selected ArtMeshes.
     *
     * <p>Each container declares one static entry that resolves the current Editor selection and
     * calls the guarded native funnel. The selector row calls that entry after it stores a change,
     * so a plugin selection behaves like the Editor's own modes.</p>
     */
    public static final String MODELING_PANEL_TYPE =
            "com.live2d.cubism.doc.model.extension.meshGenerator.ui.AutoMeshGenerate_DialogType$AutoGenerateMeshPanel";

    /** Modeling popup type. */
    public static final String MODELING_POPUP_TYPE =
            "com.live2d.cubism.doc.model.extension.meshGenerator.ui.AutoMeshGenerate_PopupType$AutoGenerateMeshDialog";

    /** Mesh editor popup type. */
    public static final String MESH_EDITOR_POPUP_TYPE =
            "com.live2d.cubism.doc.model.extension.meshGenerator.ui.AutoMeshGenerate_PopupType_InMeshEditor$AutoGenerateMeshDialog";

    /** Event type the live-update entries pass to the guarded funnel. */
    public static final String EVENT_TYPE = ReviewedResourceTable.baselineValue(TABLE, EVENT_TYPE_ID);

    /** Direct-update event instance the live-update entries read from {@link #EVENT_TYPE}. */
    public static final String EVENT_DIRECT_UPDATE_FIELD =
            ReviewedResourceTable.baselineValue(TABLE, EVENT_DIRECT_UPDATE_FIELD_ID);

    /** Undo group type of the modeling-mode live-update entry on builds that carry it. */
    public static final String GROUP_UNDO_TYPE = "com.live2d.undo.GroupUndo";

    /** Completion callback type of the modeling-mode live-update entry on builds that carry it. */
    public static final String FUNCTION0_TYPE = "kotlin.jvm.functions.Function0";

    /** Inspector event type the modeling popup's live-update entry consumes. */
    public static final String INSPECTOR_EVENT_TYPE =
            ReviewedResourceTable.baselineValue(TABLE, INSPECTOR_EVENT_TYPE_ID);

    /** Field of {@link #GROW_TYPE} that always expands its widget. */
    public static final String GROW_WEIGHT_FIELD = ReviewedResourceTable.baselineValue(TABLE, GROW_WEIGHT_FIELD_ID);

    /** Field of {@link #ALIGNMENT_TYPE} that aligns text to the trailing edge, which is right in LTR. */
    public static final String TRAILING_ALIGNMENT_FIELD =
            ReviewedResourceTable.baselineValue(TABLE, TRAILING_ALIGNMENT_FIELD_ID);

    /**
     * The popup item-list getter of {@link #POPUP_MENU_TYPE}.
     *
     * <p>The host publishes no stable name for the items of a button menu, so the reviewed builds
     * pin this obfuscated one. The read is optional: a refused lookup falls back to the bundle text.</p>
     */
    public static final String POPUP_ITEMS_METHOD = ReviewedResourceTable.baselineValue(TABLE, POPUP_ITEMS_METHOD_ID);

    /** Host widget margin setter the selector row calls with a pixel count. */
    public static final String MARGIN_METHOD = ReviewedResourceTable.baselineValue(TABLE, MARGIN_METHOD_ID);

    /** Kotlin single-argument function type the host widget callbacks implement. */
    public static final String FUNCTION1_TYPE = ReviewedResourceTable.baselineValue(TABLE, FUNCTION1_TYPE_ID);

    /** Kotlin Unit type the host returns from a void interop callback. */
    public static final String UNIT_TYPE = ReviewedResourceTable.baselineValue(TABLE, UNIT_TYPE_ID);

    /** Kotlin synthetic-constructor marker the host constructors declare as their last parameter. */
    public static final String DEFAULT_MARKER_TYPE = ReviewedResourceTable.baselineValue(TABLE, DEFAULT_MARKER_TYPE_ID);
}
