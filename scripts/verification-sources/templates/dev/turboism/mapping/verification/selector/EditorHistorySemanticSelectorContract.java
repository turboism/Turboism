package dev.turboism.mapping.verification.selector;

import java.util.Set;

/** Optional exact selector families for bounded native history semantic projection. */
public final class EditorHistorySemanticSelectorContract {

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-history.semantic-read";

    /** Required selector aliases for {@code GROUP_REQUIRED_ALIASES}. */
    public static final Set<String> GROUP_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.group.class",
            "cubism.editor-history.semantic.group.edits",
            "cubism.editor-history.semantic.group.count",
            "cubism.editor-history.entry.presentation-name");

    /** Required selector aliases for {@code PROPERTY_REQUIRED_ALIASES}. */
    public static final Set<String> PROPERTY_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.property.class",
            "cubism.editor-history.semantic.property.name",
            "cubism.editor-history.semantic.property.object",
            "cubism.editor-history.semantic.property.property",
            "cubism.editor-history.semantic.property.can-redo",
            "cubism.editor-history.semantic.property.previous",
            "cubism.editor-history.semantic.property.post");

    /** Required selector aliases for {@code SIMPLE_REQUIRED_ALIASES}. */
    public static final Set<String> SIMPLE_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.simple.class",
            "cubism.editor-history.semantic.simple.target",
            "cubism.editor-history.semantic.simple.undo",
            "cubism.editor-history.semantic.simple.redo");

    /** Required selector aliases for {@code LIST_REQUIRED_ALIASES}. */
    public static final Set<String> LIST_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.list.class",
            "cubism.editor-history.semantic.list.target",
            "cubism.editor-history.semantic.list.undo",
            "cubism.editor-history.semantic.list.redo");

    /** Required selector aliases for {@code ART_MESH_FORM_REQUIRED_ALIASES}. */
    public static final Set<String> ART_MESH_FORM_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.art-mesh-form.class",
            "cubism.editor-history.semantic.art-mesh-form.source",
            "cubism.editor-history.semantic.form.guid",
            "cubism.editor-model.form-guid.value",
            "cubism.editor-model.drawable-form.opacity",
            "cubism.editor-model.drawable-form.draw-order",
            "cubism.editor-model.drawable-form.multiply-color",
            "cubism.editor-model.drawable-form.screen-color",
            "cubism.editor-model.art-mesh-form.positions",
            "cubism.editor-model.float-color.red",
            "cubism.editor-model.float-color.green",
            "cubism.editor-model.float-color.blue",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.parameter-controllable-source.local-name",
            "cubism.editor-model.id.value",
            "cubism.editor-model.parameter-controllable.keyform-grid",
            "cubism.editor-model.keyform-grid.bindings",
            "cubism.editor-history.semantic.keyform-grid.forms-for-guid",
            "cubism.editor-history.semantic.keyform-on-grid.class",
            "cubism.editor-history.semantic.keyform-on-grid.access-key",
            "cubism.editor-history.semantic.keyform-access-key.class",
            "cubism.editor-history.semantic.keyform-access-key.coordinates",
            "cubism.editor-history.semantic.key-on-parameter.class",
            "cubism.editor-history.semantic.key-on-parameter.binding",
            "cubism.editor-history.semantic.key-on-parameter.value",
            "cubism.editor-model.keyform-binding.class",
            "cubism.editor-history.semantic.keyform-binding.parameter",
            "cubism.editor-model.parameter-source.id",
            "cubism.editor-model.parameter-source.name");

    /** Form identity and keyform-context selectors shared by every form family. */
    private static final Set<String> FORM_CONTEXT_ALIASES = Set.of(
            "cubism.editor-history.semantic.form.guid",
            "cubism.editor-model.form-guid.value",
            "cubism.editor-model.float-color.red",
            "cubism.editor-model.float-color.green",
            "cubism.editor-model.float-color.blue",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.parameter-controllable-source.local-name",
            "cubism.editor-model.id.value",
            "cubism.editor-model.parameter-controllable.keyform-grid",
            "cubism.editor-model.keyform-grid.bindings",
            "cubism.editor-history.semantic.keyform-grid.forms-for-guid",
            "cubism.editor-history.semantic.keyform-on-grid.class",
            "cubism.editor-history.semantic.keyform-on-grid.access-key",
            "cubism.editor-history.semantic.keyform-access-key.class",
            "cubism.editor-history.semantic.keyform-access-key.coordinates",
            "cubism.editor-history.semantic.key-on-parameter.class",
            "cubism.editor-history.semantic.key-on-parameter.binding",
            "cubism.editor-history.semantic.key-on-parameter.value",
            "cubism.editor-model.keyform-binding.class",
            "cubism.editor-history.semantic.keyform-binding.parameter",
            "cubism.editor-model.parameter-source.id",
            "cubism.editor-model.parameter-source.name");

    /** Optional morph-target keyform context selectors verified across Cubism 5.0.00-5.3.05. */
    public static final Set<String> MORPH_KEYFORM_CONTEXT_ALIASES = Set.of(
            "cubism.editor-model.parameter-controllable.morph-target-set",
            "cubism.editor-model.morph-target-set.morph-targets",
            "cubism.editor-model.morph-target.keyform-guid",
            "cubism.editor-model.morph-target.key-value",
            "cubism.editor-model.morph-target.parameter-source");

    private static final Set<String> DEFORMER_FORM_SCALARS = Set.of(
            "cubism.editor-model.deformer-form.opacity",
            "cubism.editor-model.deformer-form.multiply-color",
            "cubism.editor-model.deformer-form.screen-color");

    /** Optional form-level selectors for ArtPath; checked independently so missing ArtPath selectors fail closed. */
    public static final Set<String> ART_PATH_FORM_REQUIRED_ALIASES = union(
            FORM_CONTEXT_ALIASES,
            Set.of(
                    "cubism.editor-model.art-path-form.class",
                    "cubism.editor-history.semantic.art-path-form.source",
                    "cubism.editor-model.drawable-form.opacity",
                    "cubism.editor-model.drawable-form.draw-order",
                    "cubism.editor-model.drawable-form.multiply-color",
                    "cubism.editor-model.drawable-form.screen-color",
                    "cubism.editor-model.art-path-form.positions",
                    "cubism.editor-model.art-path-point.class",
                    "cubism.editor-model.art-path-point.curve-position",
                    "cubism.editor-model.art-path-point.width",
                    "cubism.editor-model.art-path-point.opacity",
                    "cubism.editor-model.art-path-point.color",
                    "cubism.editor-model.art-path-point.corner",
                    "cubism.editor-model.spline-curve-point.point",
                    "cubism.editor-model.vector.x",
                    "cubism.editor-model.vector.y",
                    "cubism.editor-model.float-color.alpha"),
            Set.of());

    /** Required selector aliases for {@code WARP_FORM_REQUIRED_ALIASES}. */
    public static final Set<String> WARP_FORM_REQUIRED_ALIASES = union(
            FORM_CONTEXT_ALIASES,
            DEFORMER_FORM_SCALARS,
            Set.of(
                    "cubism.editor-history.semantic.warp-form.class",
                    "cubism.editor-history.semantic.deformer-form.source",
                    "cubism.editor-model.warp-form.positions"));

    /** Required selector aliases for {@code ROTATION_FORM_REQUIRED_ALIASES}. */
    public static final Set<String> ROTATION_FORM_REQUIRED_ALIASES = union(
            FORM_CONTEXT_ALIASES,
            DEFORMER_FORM_SCALARS,
            Set.of(
                    "cubism.editor-history.semantic.rotation-form.class",
                    "cubism.editor-history.semantic.deformer-form.source",
                    "cubism.editor-model.rotation-form.angle",
                    "cubism.editor-model.rotation-form.origin-x",
                    "cubism.editor-model.rotation-form.origin-y",
                    "cubism.editor-model.rotation-form.scale",
                    "cubism.editor-model.rotation-form.reflect-x",
                    "cubism.editor-model.rotation-form.reflect-y"));

    /** Required selector aliases for {@code ADD_REMOVE_REQUIRED_ALIASES}. */
    public static final Set<String> ADD_REMOVE_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.class",
            "cubism.editor-history.semantic.add-remove.owner",
            "cubism.editor-history.semantic.add-remove.index",
            "cubism.editor-history.semantic.add-remove.is-add");

    /** Required selector aliases for {@code ADD_REMOVE_PARAMETER_REQUIRED_ALIASES}. */
    public static final Set<String> ADD_REMOVE_PARAMETER_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.parameter.class",
            "cubism.editor-history.semantic.add-remove.parameter.item",
            "cubism.editor-model.parameter-source.id",
            "cubism.editor-model.id.value");

    /** Required selector aliases for {@code ADD_REMOVE_PART_REQUIRED_ALIASES}. */
    public static final Set<String> ADD_REMOVE_PART_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.part.class",
            "cubism.editor-history.semantic.add-remove.part.item",
            "cubism.editor-model.part-source.id",
            "cubism.editor-model.part-id.value");

    /** Required selector aliases for {@code ADD_REMOVE_DRAWABLE_REQUIRED_ALIASES}. */
    public static final Set<String> ADD_REMOVE_DRAWABLE_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.drawable.class",
            "cubism.editor-history.semantic.add-remove.drawable.item",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.id.value");

    /** Required selector aliases for {@code ADD_REMOVE_DEFORMER_REQUIRED_ALIASES}. */
    public static final Set<String> ADD_REMOVE_DEFORMER_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.deformer.class",
            "cubism.editor-history.semantic.add-remove.deformer.item",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.id.value");

    /** Required selector aliases for {@code ADD_REMOVE_PARAMETER_GROUP_REQUIRED_ALIASES}. */
    public static final Set<String> ADD_REMOVE_PARAMETER_GROUP_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.parameter-group.class",
            "cubism.editor-history.semantic.add-remove.parameter-group.item",
            "cubism.editor-model.parameter-group.id",
            "cubism.editor-model.id.value");

    /** Required selector aliases for {@code PART_MEMBERSHIP_REQUIRED_ALIASES}. */
    public static final Set<String> PART_MEMBERSHIP_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.part-membership.class",
            "cubism.editor-history.semantic.part-membership.part",
            "cubism.editor-history.semantic.part-membership.child",
            "cubism.editor-history.semantic.part-membership.index",
            "cubism.editor-history.semantic.part-membership.is-add",
            "cubism.editor-model.part-source.class",
            "cubism.editor-model.part-source.id",
            "cubism.editor-model.part-id.value",
            "cubism.editor-model.art-mesh-source.class",
            "cubism.editor-model.art-path-source.class",
            "cubism.editor-model.warp-source.class",
            "cubism.editor-model.rotation-source.class",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.parameter-controllable-source.local-name",
            "cubism.editor-model.id.value");

    /** Required selector aliases for {@code SELECTION_REQUIRED_ALIASES}. */
    public static final Set<String> SELECTION_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.selection.class",
            "cubism.editor-history.semantic.entry.pre-selection",
            "cubism.editor-history.semantic.entry.post-selection");

    /** Required aliases for projecting ArtMesh object and vertex selection snapshots. */
    public static final Set<String> SELECTION_PROJECTION_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.entry.pre-selection",
            "cubism.editor-history.semantic.entry.post-selection",
            "cubism.editor-history.semantic.selection-snapshot.class",
            "cubism.editor-history.semantic.selection-snapshot.copy",
            "cubism.editor-history.semantic.art-mesh-selection.class",
            "cubism.editor-history.semantic.art-mesh-selection.source",
            "cubism.editor-history.semantic.art-mesh-selection.point-selector",
            "cubism.editor-model.point-selector.selected-points",
            "cubism.editor-model.modeling-mesh-point.class",
            "cubism.editor-model.modeling-mesh-point.index");

    /** Universal base aliases used to inspect active canvas move gestures across Cubism 5.0+. */
    public static final Set<String> GESTURE_BASE_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.app-controller.instance",
            "cubism.editor-model.app-controller.current-view",
            "cubism.editor-model.app-controller.current-document",
            "cubism.editor-history.gesture.view.action-manager",
            "cubism.editor-history.gesture.action-manager.current-action",
            "cubism.editor-model.modeling-document.class",
            "cubism.editor-model.modeling-document.selector",
            "cubism.editor-history.gesture.modeling-selector.class",
            "cubism.editor-model.modeling-selector.selected-objects",
            "cubism.editor-history.gesture.box-action-kind.code",
            "cubism.editor-history.gesture.point-hit.point",
            "cubism.editor-model.modeling-mesh-point.class",
            "cubism.editor-history.gesture.mesh-point.source",
            "cubism.editor-history.gesture.rotation-point.class",
            "cubism.editor-history.gesture.rotation-point.source");

    /** Universal aliases for inspecting bounding-box move gestures across Cubism 5.0+. */
    public static final Set<String> GESTURE_BOX_ACTION_ALIASES = Set.of(
            "cubism.editor-history.gesture.box-action.class",
            "cubism.editor-history.gesture.box-action.kind",
            "cubism.editor-history.gesture.box-action.undo");

    /** Universal aliases for inspecting mesh-point move gestures across Cubism 5.0+. */
    public static final Set<String> GESTURE_MESH_POINT_ACTION_ALIASES = Set.of(
            "cubism.editor-history.gesture.mesh-point-action.class",
            "cubism.editor-history.gesture.mesh-point-action.hit",
            "cubism.editor-history.gesture.mesh-point-action.undo");

    /** Universal aliases for inspecting rotation-point move gestures across Cubism 5.0+. */
    public static final Set<String> GESTURE_ROTATION_POINT_ACTION_ALIASES = Set.of(
            "cubism.editor-history.gesture.rotation-point-action.class",
            "cubism.editor-history.gesture.rotation-point-action.hit",
            "cubism.editor-history.gesture.rotation-point-action.undo");

    /** Universal required gesture action selectors present across Cubism 5.0+. */
    public static final Set<String> GESTURE_ACTIONS_REQUIRED_ALIASES =
            union(GESTURE_BOX_ACTION_ALIASES, GESTURE_MESH_POINT_ACTION_ALIASES, GESTURE_ROTATION_POINT_ACTION_ALIASES);

    /** Required selector aliases for {@code GLUE_FORM_REQUIRED_ALIASES}. */
    public static final Set<String> GLUE_FORM_REQUIRED_ALIASES = union(
            FORM_CONTEXT_ALIASES,
            Set.of(
                    "cubism.editor-model.glue-form.class",
                    "cubism.editor-history.semantic.glue-form.source",
                    "cubism.editor-model.glue-form.intensity"),
            Set.of());

    /** Required all-version selectors for {@code CPartForm} (5.0.00+). */
    public static final Set<String> PART_FORM_REQUIRED_ALIASES = union(
            FORM_CONTEXT_ALIASES,
            Set.of(
                    "cubism.editor-model.part-form.class",
                    "cubism.editor-history.semantic.part-form.source",
                    "cubism.editor-model.part-form.draw-order",
                    "cubism.editor-model.part-source.class",
                    "cubism.editor-model.part-source.id",
                    "cubism.editor-model.part-id.value"),
            Set.of());

    /** Optional Cubism 5.3.00+ selectors for {@code CPartForm} opacity and blend colors. */
    public static final Set<String> PART_FORM_53_OPTIONAL_ALIASES = Set.of(
            "cubism.editor-model.part-form.opacity",
            "cubism.editor-model.part-form.multiply-color",
            "cubism.editor-model.part-form.screen-color",
            "cubism.editor-model.float-color.red",
            "cubism.editor-model.float-color.green",
            "cubism.editor-model.float-color.blue");

    /** Optional Cubism 5.3.00+ selectors for {@code CAliasForm}; fails closed on 5.0.00-5.2.03. */
    public static final Set<String> ALIAS_FORM_REQUIRED_ALIASES = union(
            FORM_CONTEXT_ALIASES,
            Set.of(
                    "cubism.editor-model.alias-form.class",
                    "cubism.editor-history.semantic.alias-form.source",
                    "cubism.editor-model.alias-form.draw-order",
                    "cubism.editor-model.alias-form.opacity",
                    "cubism.editor-model.alias-form.multiply-color",
                    "cubism.editor-model.alias-form.screen-color",
                    "cubism.editor-model.alias-source.class"),
            Set.of());

    /** Required all-version selectors for {@code CParameterSource} SimpleUndo snapshot decoding. */
    public static final Set<String> PARAMETER_SNAPSHOT_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.parameter-source.class",
            "cubism.editor-model.parameter-source.id",
            "cubism.editor-model.parameter-source.name",
            "cubism.editor-model.parameter-source.description",
            "cubism.editor-model.parameter-source.default",
            "cubism.editor-model.parameter-source.minimum",
            "cubism.editor-model.parameter-source.maximum",
            "cubism.editor-model.parameter-source.repeat",
            "cubism.editor-model.parameter-source.combined",
            "cubism.editor-model.parameter-source.parent-group-guid",
            "cubism.editor-model.parameter-source.decimal-places",
            "cubism.editor-model.parameter-source.snap-epsilon",
            "cubism.editor-model.parameter-source.param-type",
            "cubism.editor-model.id.value",
            "cubism.editor-model.guid.value");

    /** Required all-version selectors for {@code CParameterGroup} SimpleUndo snapshot decoding. */
    public static final Set<String> PARAMETER_GROUP_SNAPSHOT_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.parameter-group.class",
            "cubism.editor-model.parameter-group.id",
            "cubism.editor-model.parameter-group.name",
            "cubism.editor-model.parameter-group.description",
            "cubism.editor-model.parameter-group.parent-group-guid",
            "cubism.editor-model.parameter-group.child-guids",
            "cubism.editor-model.parameter-group.folder-is-opened",
            "cubism.editor-model.parameter-group.label-color",
            "cubism.editor-model.id.value",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.label-color.color",
            "cubism.editor-model.color.red",
            "cubism.editor-model.color.green",
            "cubism.editor-model.color.blue");

    /** Required selector aliases for {@code BASIC_DATA_REQUIRED_ALIASES}. */
    public static final Set<String> BASIC_DATA_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.basic-data.class",
            "cubism.editor-history.semantic.basic-data.original",
            "cubism.editor-history.semantic.basic-data.target-deformer-guid",
            "cubism.editor-history.semantic.basic-data.local-name",
            "cubism.editor-history.semantic.basic-data.visible",
            "cubism.editor-history.semantic.basic-data.locked",
            "cubism.editor-history.semantic.basic-data.label-color",
            "cubism.editor-history.semantic.basic-data.affecter.class",
            "cubism.editor-history.semantic.basic-data.affecter.id",
            "cubism.editor-history.semantic.basic-data.deformer.class",
            "cubism.editor-history.semantic.basic-data.deformer.id",
            "cubism.editor-history.semantic.basic-data.drawable.class",
            "cubism.editor-history.semantic.basic-data.drawable.id",
            "cubism.editor-history.semantic.basic-data.drawable.clip-guid-list",
            "cubism.editor-history.semantic.basic-data.drawable.invert-clipping-mask",
            "cubism.editor-history.semantic.basic-data.art-mesh.class",
            "cubism.editor-history.semantic.basic-data.art-mesh.culling",
            "cubism.editor-history.semantic.basic-data.art-mesh.color-composition",
            "cubism.editor-history.semantic.basic-data.art-mesh.user-data",
            "cubism.editor-history.semantic.basic-data.art-path.class",
            "cubism.editor-history.semantic.basic-data.art-path.div-num",
            "cubism.editor-history.semantic.basic-data.art-path.line-algorithm",
            "cubism.editor-history.semantic.basic-data.art-path.line-alignment",
            "cubism.editor-history.semantic.basic-data.art-path.brush-guid",
            "cubism.editor-history.semantic.basic-data.art-path.closed",
            "cubism.editor-history.semantic.basic-data.warp.class",
            "cubism.editor-history.semantic.basic-data.warp.col",
            "cubism.editor-history.semantic.basic-data.warp.row",
            "cubism.editor-history.semantic.basic-data.warp.quad-transform",
            "cubism.editor-history.semantic.basic-data.rotation.class",
            "cubism.editor-history.semantic.basic-data.rotation.base-angle",
            "cubism.editor-history.semantic.basic-data.rotation.use-bone-ui",
            "cubism.editor-history.semantic.basic-data.rotation.handle-length-on-canvas",
            "cubism.editor-history.semantic.basic-data.rotation.circle-radius-on-canvas",
            "cubism.editor-history.semantic.basic-data.part.class",
            "cubism.editor-history.semantic.basic-data.part.id",
            "cubism.editor-history.semantic.basic-data.part.enable-draw-order-group",
            "cubism.editor-history.semantic.basic-data.part.default-order",
            "cubism.editor-history.semantic.basic-data.part.sketch",
            "cubism.editor-history.semantic.basic-data.part.edit-color",
            "cubism.editor-history.semantic.basic-data.glue.class",
            "cubism.editor-history.semantic.basic-data.glue.target-art-mesh-a",
            "cubism.editor-history.semantic.basic-data.glue.target-art-mesh-b",
            "cubism.editor-history.semantic.basic-data.glue.bind-vertex-uids",
            "cubism.editor-history.semantic.basic-data.glue.weights",
            "cubism.editor-history.semantic.basic-data.glue.editing",
            "cubism.editor-history.semantic.basic-data.glue.tab-pos-on-canvas",
            "cubism.editor-model.drawable-source.invert-clipping-mask",
            "cubism.editor-model.art-mesh-source.class",
            "cubism.editor-model.art-mesh-source.clip-guid-list",
            "cubism.editor-model.art-mesh-source.culling",
            "cubism.editor-model.art-mesh-source.color-composition",
            "cubism.editor-model.art-mesh-source.user-data",
            "cubism.editor-model.art-path-source.class",
            "cubism.editor-model.art-path-source.div-num",
            "cubism.editor-model.art-path-source.line-algorithm",
            "cubism.editor-model.art-path-source.line-alignment",
            "cubism.editor-model.art-path-source.brush-guid",
            "cubism.editor-model.art-path-source.closed",
            "cubism.editor-model.warp-source.class",
            "cubism.editor-model.warp-source.col",
            "cubism.editor-model.warp-source.row",
            "cubism.editor-model.warp-source.quad-transform",
            "cubism.editor-model.rotation-source.class",
            "cubism.editor-model.rotation-source.base-angle",
            "cubism.editor-model.rotation-source.use-bone-ui",
            "cubism.editor-model.rotation-source.handle-length-on-canvas",
            "cubism.editor-model.rotation-source.circle-radius-on-canvas",
            "cubism.editor-model.part-source.class",
            "cubism.editor-model.part-source.id",
            "cubism.editor-model.part-source.enable-draw-order-group",
            "cubism.editor-model.part-source.default-order",
            "cubism.editor-model.part-source.sketch",
            "cubism.editor-model.part-source.edit-color",
            "cubism.editor-model.part-id.value",
            "cubism.editor-model.glue-source.class",
            "cubism.editor-model.glue-source.target-art-mesh-a",
            "cubism.editor-model.glue-source.target-art-mesh-b",
            "cubism.editor-model.glue-source.bind-vertex-uids",
            "cubism.editor-model.glue-source.weights",
            "cubism.editor-model.glue-source.editing",
            "cubism.editor-model.glue-source.tab-pos-on-canvas",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.parameter-controllable-source.target-deformer-guid",
            "cubism.editor-model.parameter-controllable-source.local-name",
            "cubism.editor-model.parameter-controllable-source.visible",
            "cubism.editor-model.parameter-controllable-source.locked",
            "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
            "cubism.editor-model.parameter-controllable-source.label-color",
            "cubism.editor-model.label-color.label-type",
            "cubism.editor-model.label-color.customized-color",
            "cubism.editor-model.label-color.color",
            "cubism.editor-model.color.red",
            "cubism.editor-model.color.green",
            "cubism.editor-model.color.blue",
            "cubism.editor-model.color.alpha",
            "cubism.editor-model.vector2.x",
            "cubism.editor-model.vector2.y",
            "cubism.editor-model.id.value",
            "cubism.editor-model.guid.value");

    /**
     * Version-scoped optional basic-data selectors introduced in Cubism 5.0.05+, 5.2.00+, or 5.3.00+.
     * Checked dynamically per field descriptor via {@code hasAlias} so Cubism 5.0.00+ stays authorized.
     */
    public static final Set<String> BASIC_DATA_OPTIONAL_VERSIONED_ALIASES = Set.of(
            "cubism.editor-history.semantic.basic-data.locked-in-hierarchy",
            "cubism.editor-history.semantic.basic-data.art-mesh.alpha-composition",
            "cubism.editor-model.art-mesh-source.alpha-composition",
            "cubism.editor-history.semantic.basic-data.part.use-offscreen",
            "cubism.editor-history.semantic.basic-data.part.clip-guid-list",
            "cubism.editor-history.semantic.basic-data.part.invert-clipping-mask",
            "cubism.editor-history.semantic.basic-data.part.color-composition",
            "cubism.editor-history.semantic.basic-data.part.color-overlap",
            "cubism.editor-model.part-source.use-offscreen",
            "cubism.editor-model.part-source.clip-guid-list",
            "cubism.editor-model.part-source.invert-clipping-mask",
            "cubism.editor-model.part-source.color-composition",
            "cubism.editor-model.part-source.alpha-composition",
            "cubism.editor-history.semantic.scene-basic-data.loop-motion-edit-assist",
            "cubism.editor-model.scene-source.loop-motion-edit-assist");

    /** Required selectors for decoding {@code ArtPathBrush_forUndo} payloads. */
    public static final Set<String> ART_PATH_BRUSH_UNDO_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.art-path-brush-undo.class",
            "cubism.editor-history.semantic.art-path-brush-undo.original",
            "cubism.editor-history.semantic.art-path-brush-undo.id",
            "cubism.editor-history.semantic.art-path-brush-undo.name",
            "cubism.editor-history.semantic.art-path-brush-undo.drawing-curve-type",
            "cubism.editor-history.semantic.art-path-brush-undo.width-coefficient",
            "cubism.editor-history.semantic.art-path-brush-undo.texture-uv-data",
            "cubism.editor-history.semantic.art-path-brush-undo.fix-width-data",
            "cubism.editor-history.semantic.art-path-brush-undo.sprite-data",
            "cubism.editor-history.semantic.art-path-brush-undo.texture-input",
            "cubism.editor-model.art-path-brush.class",
            "cubism.editor-model.art-path-brush.id",
            "cubism.editor-model.art-path-brush.guid",
            "cubism.editor-model.art-path-brush.name",
            "cubism.editor-model.art-path-brush.drawing-curve-type",
            "cubism.editor-model.art-path-brush.width-coefficient",
            "cubism.editor-model.art-path-brush.texture-uv-data",
            "cubism.editor-model.art-path-brush.fix-width-data",
            "cubism.editor-model.art-path-brush.sprite-data",
            "cubism.editor-model.art-path-brush.texture-input",
            "cubism.editor-model.art-path-texture-uv-data.up",
            "cubism.editor-model.art-path-texture-uv-data.up-inter",
            "cubism.editor-model.art-path-texture-uv-data.center",
            "cubism.editor-model.art-path-texture-uv-data.down-inter",
            "cubism.editor-model.art-path-texture-uv-data.down",
            "cubism.editor-model.art-path-texture-uv-data.in-start",
            "cubism.editor-model.art-path-texture-uv-data.repeat-start",
            "cubism.editor-model.art-path-texture-uv-data.repeat-end",
            "cubism.editor-model.art-path-texture-uv-data.out-end",
            "cubism.editor-model.art-path-fix-width-data.up-fixed-width",
            "cubism.editor-model.art-path-fix-width-data.down-fixed-width",
            "cubism.editor-model.art-path-sprite-data.density",
            "cubism.editor-model.art-path-sprite-data.use-texture-magnification",
            "cubism.editor-model.art-path-sprite-data.atlas-size-info",
            "cubism.editor-model.art-path-sprite-data.atlas-uv-info",
            "cubism.editor-model.art-path-brush-texture-input.texture-state",
            "cubism.editor-model.art-path-brush-texture-input.color-composition",
            "cubism.editor-model.art-path-brush-texture-input.inputs",
            "cubism.editor-model.id.value",
            "cubism.editor-model.guid.value");

    /** Required selectors for decoding {@code SceneSourceBasicData_forUndo} payloads. */
    public static final Set<String> SCENE_BASIC_DATA_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.scene-basic-data.class",
            "cubism.editor-history.semantic.scene-basic-data.original",
            "cubism.editor-history.semantic.scene-basic-data.scene-name",
            "cubism.editor-history.semantic.scene-basic-data.tag",
            "cubism.editor-history.semantic.scene-basic-data.canvas",
            "cubism.editor-history.semantic.scene-basic-data.marker",
            "cubism.editor-history.semantic.scene-basic-data.lock-marker",
            "cubism.editor-history.semantic.scene-basic-data.onion-skin-marker",
            "cubism.editor-history.semantic.scene-basic-data.lock-onion-skin-marker",
            "cubism.editor-history.semantic.scene-basic-data.movie-info",
            "cubism.editor-history.semantic.scene-basic-data.default-parameter-curve-type",
            "cubism.editor-history.semantic.scene-basic-data.default-part-curve-type",
            "cubism.editor-history.semantic.scene-basic-data.fix-aspect",
            "cubism.editor-history.semantic.scene-basic-data.target-version",
            "cubism.editor-history.semantic.scene-basic-data.export-motion-file",
            "cubism.editor-model.scene-source.class",
            "cubism.editor-model.scene-source.guid",
            "cubism.editor-model.scene-source.scene-name",
            "cubism.editor-model.scene-source.tag",
            "cubism.editor-model.scene-source.canvas",
            "cubism.editor-model.scene-source.marker",
            "cubism.editor-model.scene-source.lock-marker",
            "cubism.editor-model.scene-source.onion-skin-marker",
            "cubism.editor-model.scene-source.lock-onion-skin-marker",
            "cubism.editor-model.scene-source.movie-info",
            "cubism.editor-model.scene-source.default-curve-type",
            "cubism.editor-model.scene-source.default-part-curve-type",
            "cubism.editor-model.scene-source.fix-aspect",
            "cubism.editor-model.scene-source.target-version",
            "cubism.editor-model.scene-source.export-motion-file",
            "cubism.editor-model.image-canvas.width",
            "cubism.editor-model.image-canvas.height",
            "cubism.editor-model.image-canvas.background",
            "cubism.editor-model.color.red",
            "cubism.editor-model.color.green",
            "cubism.editor-model.color.blue",
            "cubism.editor-model.color.alpha",
            "cubism.editor-model.movie-info.width",
            "cubism.editor-model.movie-info.height",
            "cubism.editor-model.movie-info.fps",
            "cubism.editor-model.movie-info.start-frame",
            "cubism.editor-model.movie-info.duration",
            "cubism.editor-model.movie-info.workspace-start",
            "cubism.editor-model.movie-info.workspace-end",
            "cubism.editor-model.movie-info.loop-motion",
            "cubism.editor-model.guid.value");

    /** Required selectors for decoding {@code SceneSourceSelectionInfo_forUndo} payloads. */
    public static final Set<String> SCENE_SELECTION_INFO_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.scene-selection-info.class",
            "cubism.editor-history.semantic.scene-selection-info.original",
            "cubism.editor-history.semantic.scene-selection-info.select-start-frame",
            "cubism.editor-history.semantic.scene-selection-info.select-end-frame",
            "cubism.editor-history.semantic.scene-selection-info.select-start-row",
            "cubism.editor-history.semantic.scene-selection-info.select-end-row",
            "cubism.editor-history.semantic.scene-selection-info.absolute-range-start",
            "cubism.editor-history.semantic.scene-selection-info.absolute-range-end",
            "cubism.editor-history.semantic.scene-selection-info.selected-track",
            "cubism.editor-history.semantic.scene-selection-info.drag-on",
            "cubism.editor-history.semantic.scene-selection-info.current-frame-pos",
            "cubism.editor-history.semantic.scene-selection-info.previous-frame-pos",
            "cubism.editor-model.scene-source.class",
            "cubism.editor-model.scene-source.guid",
            "cubism.editor-model.scene-source.scene-name",
            "cubism.editor-model.scene-source.timeline-info",
            "cubism.editor-model.scene-timeline-info.select-start-frame",
            "cubism.editor-model.scene-timeline-info.select-end-frame",
            "cubism.editor-model.scene-timeline-info.select-start-row",
            "cubism.editor-model.scene-timeline-info.select-end-row",
            "cubism.editor-model.scene-timeline-info.absolute-range-start",
            "cubism.editor-model.scene-timeline-info.absolute-range-end",
            "cubism.editor-model.scene-timeline-info.selected-track",
            "cubism.editor-model.scene-timeline-info.drag-on",
            "cubism.editor-model.scene-timeline-info.current-frame-pos",
            "cubism.editor-model.scene-timeline-info.previous-frame-pos",
            "cubism.editor-model.track-source.guid",
            "cubism.editor-model.guid.value");

    /** Required selectors for decoding {@code TrackBasicData_forundo} payloads. */
    public static final Set<String> TRACK_BASIC_DATA_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.track-basic-data.class",
            "cubism.editor-history.semantic.track-basic-data.original",
            "cubism.editor-history.semantic.track-basic-data.name",
            "cubism.editor-history.semantic.track-basic-data.start",
            "cubism.editor-history.semantic.track-basic-data.internal-offset",
            "cubism.editor-history.semantic.track-basic-data.duration",
            "cubism.editor-history.semantic.track-basic-data.editable",
            "cubism.editor-history.semantic.track-basic-data.visible",
            "cubism.editor-history.semantic.track-basic-data.mute",
            "cubism.editor-history.semantic.track-basic-data.guide",
            "cubism.editor-history.semantic.track-basic-data.user-data",
            "cubism.editor-history.semantic.track-basic-data.start-frame",
            "cubism.editor-model.track-source.class",
            "cubism.editor-model.track-source.guid",
            "cubism.editor-model.track-source.name",
            "cubism.editor-model.track-source.start",
            "cubism.editor-model.track-source.internal-offset",
            "cubism.editor-model.track-source.duration",
            "cubism.editor-model.track-source.editable",
            "cubism.editor-model.track-source.visible",
            "cubism.editor-model.track-source.mute",
            "cubism.editor-model.track-source.guide",
            "cubism.editor-model.track-source.user-data",
            "cubism.editor-model.sound-track.class",
            "cubism.editor-model.sound-track.start-frame",
            "cubism.editor-model.guid.value");

    /** Required selectors for decoding {@code TrackFormAnimationData_forundo} payloads. */
    public static final Set<String> TRACK_FORM_ANIMATION_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.track-form-animation.class",
            "cubism.editor-history.semantic.track-form-animation.original",
            "cubism.editor-history.semantic.track-form-animation.form-animation-set",
            "cubism.editor-history.semantic.track-form-animation.form-edit-effect",
            "cubism.editor-model.track-source.class",
            "cubism.editor-model.track-source.guid",
            "cubism.editor-model.track-source.name",
            "cubism.editor-model.track-model.class",
            "cubism.editor-model.track-model.form-animation-set",
            "cubism.editor-model.track-model.form-edit",
            "cubism.editor-model.effect-form-edit.apply-edit-result",
            "cubism.editor-model.effect-form-edit.local-form-animation",
            "cubism.editor-model.effect-form-edit.flatten-view",
            "cubism.editor-model.form-animation-set.form-map",
            "cubism.editor-model.form-key-forms.keyframes",
            "cubism.editor-model.guid.value");

    /**
     * Independently authorized Cubism 5.3.00+ alias payload selectors.
     * Deliberately excluded from {@link #REQUIRED_ALIASES} so Cubism 5.0.00 through 5.2.03 remain
     * authorized without alias classes.
     */
    public static final Set<String> ALIAS_BASIC_DATA_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.basic-data.original",
            "cubism.editor-history.semantic.basic-data.local-name",
            "cubism.editor-history.semantic.basic-data.visible",
            "cubism.editor-history.semantic.basic-data.locked",
            "cubism.editor-history.semantic.basic-data.alias.class",
            "cubism.editor-history.semantic.basic-data.alias.id",
            "cubism.editor-history.semantic.basic-data.alias.clip-guid-list",
            "cubism.editor-history.semantic.basic-data.alias.reference-object-guid",
            "cubism.editor-history.semantic.basic-data.alias.use-offscreen",
            "cubism.editor-history.semantic.basic-data.alias.invert-clipping-mask",
            "cubism.editor-history.semantic.basic-data.alias.color-composition",
            "cubism.editor-history.semantic.basic-data.alias.alpha-composition",
            "cubism.editor-model.alias-source.class",
            "cubism.editor-model.alias-source.clip-guid-list",
            "cubism.editor-model.alias-source.reference-object-guid",
            "cubism.editor-model.alias-source.use-offscreen",
            "cubism.editor-model.alias-source.invert-clipping-mask",
            "cubism.editor-model.alias-source.color-composition",
            "cubism.editor-model.alias-source.alpha-composition",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.parameter-controllable-source.local-name",
            "cubism.editor-model.parameter-controllable-source.visible",
            "cubism.editor-model.parameter-controllable-source.locked",
            "cubism.editor-model.id.value",
            "cubism.editor-model.guid.value");

    /** Optional basic-data selectors for ArtPath; checked independently so missing ArtPath selectors fail closed. */
    public static final Set<String> BASIC_DATA_ART_PATH_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.basic-data.art-path.class", "cubism.editor-model.art-path-source.class");

    /** Required selector aliases for {@code ART_MESH_TOPOLOGY_REQUIRED_ALIASES}. */
    public static final Set<String> ART_MESH_TOPOLOGY_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.art-mesh-topology.class",
            "cubism.editor-history.semantic.art-mesh-topology.original",
            "cubism.editor-history.semantic.art-mesh-topology.positions",
            "cubism.editor-history.semantic.art-mesh-topology.indices",
            "cubism.editor-history.semantic.art-mesh-topology.uvs",
            "cubism.editor-history.semantic.art-mesh-topology.culling",
            "cubism.editor-model.art-mesh-source.positions",
            "cubism.editor-model.art-mesh-source.indices",
            "cubism.editor-model.art-mesh-source.uvs",
            "cubism.editor-model.art-mesh-source.culling",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.parameter-controllable-source.local-name",
            "cubism.editor-model.id.value");

    /** Required selector aliases for {@code KEYFORM_GRID_REQUIRED_ALIASES}. */
    public static final Set<String> KEYFORM_GRID_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.keyform-grid-undo.class",
            "cubism.editor-history.semantic.keyform-grid-undo.target",
            "cubism.editor-history.semantic.keyform-grid-undo.before",
            "cubism.editor-history.semantic.keyform-grid-undo.after",
            "cubism.editor-history.semantic.keyform-grid-undo.before-grid",
            "cubism.editor-history.semantic.keyform-grid-undo.after-grid",
            "cubism.editor-model.art-mesh-source.class",
            "cubism.editor-model.art-path-source.class",
            "cubism.editor-model.warp-source.class",
            "cubism.editor-model.rotation-source.class",
            "cubism.editor-model.part-source.class",
            "cubism.editor-model.part-source.id",
            "cubism.editor-model.part-id.value",
            "cubism.editor-model.glue-source.class",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.parameter-controllable-source.local-name",
            "cubism.editor-model.parameter-controllable.keyforms",
            "cubism.editor-model.parameter-controllable.keyform-grid",
            "cubism.editor-model.keyform-grid.bindings",
            "cubism.editor-model.id.value");

    /** Required selector aliases for {@code ADD_REMOVE_AFFECTER_REQUIRED_ALIASES}. */
    public static final Set<String> ADD_REMOVE_AFFECTER_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.affecter.class",
            "cubism.editor-history.semantic.add-remove.affecter.item",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.id.value");

    /** Required selector aliases for add remove texture atlas history decoding. */
    public static final Set<String> ADD_REMOVE_TEXTURE_ATLAS_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.texture-atlas.class",
            "cubism.editor-history.semantic.add-remove.texture-atlas.item",
            "cubism.editor-model.texture-atlas.name");

    /** Required selector aliases for add remove model image history decoding. */
    public static final Set<String> ADD_REMOVE_MODEL_IMAGE_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.model-image.class",
            "cubism.editor-history.semantic.add-remove.model-image.item",
            "cubism.editor-model.model-image.name");

    /** Required selector aliases for add remove model image group history decoding. */
    public static final Set<String> ADD_REMOVE_MODEL_IMAGE_GROUP_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.model-image-group.class",
            "cubism.editor-history.semantic.add-remove.model-image-group.item",
            "cubism.editor-model.model-image-group.group-name");

    /** Required selector aliases for add remove raw image history decoding. */
    public static final Set<String> ADD_REMOVE_RAW_IMAGE_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.raw-image.class",
            "cubism.editor-history.semantic.add-remove.raw-image.item",
            "cubism.editor-model.layered-image.guid",
            "cubism.editor-model.layered-image.name",
            "cubism.editor-model.guid.value");

    /** Required selector aliases for add remove raw image wrapper history decoding. */
    public static final Set<String> ADD_REMOVE_RAW_IMAGE_WRAPPER_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.raw-image-wrapper.class",
            "cubism.editor-history.semantic.add-remove.raw-image-wrapper.item",
            "cubism.editor-model.layered-image-wrapper.image",
            "cubism.editor-model.layered-image.guid",
            "cubism.editor-model.layered-image.name",
            "cubism.editor-model.guid.value");

    /** Required selector aliases for add remove model image input history decoding. */
    public static final Set<String> ADD_REMOVE_MODEL_IMAGE_INPUT_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.model-image-input.class",
            "cubism.editor-history.semantic.add-remove.model-image-input.item",
            "cubism.editor-model.model-image.name");

    /** Required selector aliases for add remove layer input history decoding. */
    public static final Set<String> ADD_REMOVE_LAYER_INPUT_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.layer-input.class",
            "cubism.editor-history.semantic.add-remove.layer-input.guid",
            "cubism.editor-model.guid.value");

    /** Required selector aliases for add remove child layer history decoding. */
    public static final Set<String> ADD_REMOVE_CHILD_LAYER_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.child-layer.class",
            "cubism.editor-history.semantic.add-remove.child-layer.item",
            "cubism.editor-model.layer-entry.guid",
            "cubism.editor-model.layer-entry.name",
            "cubism.editor-model.guid.value");

    /** Required selector aliases for add remove model extension history decoding. */
    public static final Set<String> ADD_REMOVE_MODEL_EXTENSION_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.extension.class",
            "cubism.editor-history.semantic.add-remove.extension.item",
            "cubism.editor-history.semantic.extension.guid",
            "cubism.editor-model.guid.value");

    /** Required selector aliases for add remove track history decoding. */
    public static final Set<String> ADD_REMOVE_TRACK_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.track.class",
            "cubism.editor-history.semantic.add-remove.track.item",
            "cubism.editor-model.track-source.guid",
            "cubism.editor-model.track-source.name",
            "cubism.editor-model.guid.value");

    /** Required selector aliases for add remove step frame history decoding. */
    public static final Set<String> ADD_REMOVE_STEP_FRAME_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.step-frame.class",
            "cubism.editor-history.semantic.add-remove.step-frame.item",
            "cubism.editor-model.attr.guid",
            "cubism.editor-model.attr.name",
            "cubism.editor-model.guid.value");

    /** Required selector aliases for add remove param ctrl group history decoding. */
    public static final Set<String> ADD_REMOVE_PARAM_CTRL_GROUP_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.param-ctrl-group.class",
            "cubism.editor-history.semantic.add-remove.param-ctrl-group.item",
            "cubism.editor-model.mv-param-ctrl-group.head-guid",
            "cubism.editor-model.guid.value");

    /** Required selector aliases for add remove marker attr history decoding. */
    public static final Set<String> ADD_REMOVE_MARKER_ATTR_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.add-remove.marker-attr.class",
            "cubism.editor-history.semantic.add-remove.marker-attr.item",
            "cubism.editor-model.attr.guid",
            "cubism.editor-model.attr.name",
            "cubism.editor-model.guid.value");

    /** Required selector aliases for add remove auto deformer ignore history decoding. */
    public static final Set<String> ADD_REMOVE_AUTO_DEFORMER_IGNORE_REQUIRED_ALIASES =
            Set.of("cubism.editor-history.semantic.add-remove.auto-deformer-ignore.class");

    /** Required selector aliases for add remove auto deformer node history decoding. */
    public static final Set<String> ADD_REMOVE_AUTO_DEFORMER_NODE_REQUIRED_ALIASES =
            Set.of("cubism.editor-history.semantic.add-remove.auto-deformer-node.class");

    /** Required selector aliases for part membership handler history decoding. */
    public static final Set<String> PART_MEMBERSHIP_HANDLER_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.part-membership.handler.class",
            "cubism.editor-history.semantic.part-membership.handler.part",
            "cubism.editor-history.semantic.part-membership.handler.child",
            "cubism.editor-history.semantic.part-membership.handler.index",
            "cubism.editor-history.semantic.part-membership.handler.is-add",
            "cubism.editor-model.part-source.class",
            "cubism.editor-model.part-source.id",
            "cubism.editor-model.part-id.value",
            "cubism.editor-model.art-mesh-source.class",
            "cubism.editor-model.warp-source.class",
            "cubism.editor-model.rotation-source.class",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.parameter-controllable-source.local-name",
            "cubism.editor-model.id.value");

    /** Required selector aliases for morph target add history decoding. */
    public static final Set<String> MORPH_TARGET_ADD_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.morph-target-add.class",
            "cubism.editor-history.semantic.morph-target-add.obj",
            "cubism.editor-history.semantic.morph-target-add.is-add");

    /** Required selector aliases for morph target param history decoding. */
    public static final Set<String> MORPH_TARGET_PARAM_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.morph-target-param.class",
            "cubism.editor-history.semantic.morph-target-param.old-value",
            "cubism.editor-history.semantic.morph-target-param.new-value");

    /** Required selector aliases for morph target base param history decoding. */
    public static final Set<String> MORPH_TARGET_BASE_PARAM_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.morph-target-base-param.class",
            "cubism.editor-history.semantic.morph-target-base-param.old-entries",
            "cubism.editor-history.semantic.morph-target-base-param.new-entries");

    /** Required selector aliases for form animation history decoding. */
    public static final Set<String> FORM_ANIMATION_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.form-animation.class",
            "cubism.editor-history.semantic.form-animation.frame-pos",
            "cubism.editor-history.semantic.form-animation.is-local",
            "cubism.editor-history.semantic.form-animation.prev-frames",
            "cubism.editor-history.semantic.form-animation.post-frames");

    /** Required selector aliases for form animation all history decoding. */
    public static final Set<String> FORM_ANIMATION_ALL_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.form-animation-all.class",
            "cubism.editor-history.semantic.form-animation-all.prev-frames",
            "cubism.editor-history.semantic.form-animation-all.post-frames",
            "cubism.editor-history.semantic.form-animation-all.prev-local-frames",
            "cubism.editor-history.semantic.form-animation-all.post-local-frames");

    /** Read-only selectors for live FormAnimationSet post-state reconstruction and lazy-capture detection. */
    public static final Set<String> FORM_ANIMATION_LIVE_POST_STATE_ALIASES = Set.of(
            "cubism.editor-history.semantic.form-animation.form-animation-set",
            "cubism.editor-history.semantic.form-animation-all.form-animation-set",
            "cubism.editor-history.semantic.undoable.can-redo",
            "cubism.editor-model.form-animation-set.form-map",
            "cubism.editor-model.form-key-forms.keyframes",
            "cubism.editor-model.form-frame.pos");

    /** Required selector aliases for atlas update history decoding. */
    public static final Set<String> ATLAS_UPDATE_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.atlas-update.class",
            "cubism.editor-history.semantic.atlas-update.before",
            "cubism.editor-history.semantic.atlas-update.after");

    /** Required selector aliases for param ctrl marker history decoding. */
    public static final Set<String> PARAM_CTRL_MARKER_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.param-ctrl-marker.class",
            "cubism.editor-history.semantic.param-ctrl-element.is-add");

    /** Required selector aliases for param ctrl point history decoding. */
    public static final Set<String> PARAM_CTRL_POINT_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.param-ctrl-point.class",
            "cubism.editor-history.semantic.param-ctrl-element.is-add");

    /** Optional selector aliases for extracting element GUIDs in param ctrl element history decoding. */
    public static final Set<String> PARAM_CTRL_ELEMENT_IDENTITY_ALIASES = Set.of(
            "cubism.editor-history.semantic.param-ctrl-element.element",
            "cubism.editor-history.semantic.param-ctrl-element.get-guid",
            "cubism.editor-model.guid.value");

    /** Required selector aliases for auto face slider history decoding. */
    public static final Set<String> AUTO_FACE_SLIDER_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.auto-face-slider.class",
            "cubism.editor-history.semantic.auto-face-slider.before",
            "cubism.editor-history.semantic.auto-face-slider.after");

    /** Required selector aliases for auto yure manager history decoding. */
    public static final Set<String> AUTO_YURE_MANAGER_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.auto-yure-manager.class",
            "cubism.editor-history.semantic.auto-yure-manager.deformer",
            "cubism.editor-history.semantic.auto-yure-manager.undo-status",
            "cubism.editor-history.semantic.auto-yure-manager.redo-status",
            "cubism.editor-history.semantic.warp-deformer.source");

    /** Required selector aliases for auto yure status history decoding. */
    public static final Set<String> AUTO_YURE_STATUS_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.auto-yure-status.class",
            "cubism.editor-history.semantic.auto-yure-status.parameter",
            "cubism.editor-history.semantic.auto-yure-status.undo-config",
            "cubism.editor-history.semantic.auto-yure-status.redo-config",
            "cubism.editor-model.guid.value");

    /** Required selector aliases for deformer original shape history decoding. */
    public static final Set<String> DEFORMER_ORIGINAL_SHAPE_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.deformer-original-shape.class",
            "cubism.editor-history.semantic.deformer-original-shape.deformer",
            "cubism.editor-history.semantic.deformer-original-shape.undo-backup",
            "cubism.editor-history.semantic.deformer-original-shape.redo-backup");

    /** Required selector aliases for art path brush add remove history decoding. */
    public static final Set<String> ART_PATH_BRUSH_ADD_REMOVE_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.art-path-brush-add-remove.class",
            "cubism.editor-history.semantic.art-path-brush-add-remove.brush",
            "cubism.editor-history.semantic.art-path-brush-add-remove.is-add",
            "cubism.editor-model.art-path-brush.guid",
            "cubism.editor-model.art-path-brush.name",
            "cubism.editor-model.guid.value");

    /** Required selector aliases for editor extension add remove history decoding. */
    public static final Set<String> EDITOR_EXTENSION_ADD_REMOVE_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.editor-extension-add-remove.class",
            "cubism.editor-history.semantic.editor-extension-add-remove.extension",
            "cubism.editor-history.semantic.editor-extension-add-remove.is-add",
            "cubism.editor-history.semantic.extension.guid",
            "cubism.editor-model.guid.value");

    /** Required selector aliases for lambda undo history decoding. */
    public static final Set<String> LAMBDA_UNDO_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.lambda-undo.class",
            "cubism.editor-history.semantic.lambda-undo.target-data");

    /** Optional read-only closure metadata aliases for {@code LambdaUndo} passive classification. */
    public static final Set<String> LAMBDA_UNDO_CLOSURE_ALIASES = Set.of(
            "cubism.editor-history.semantic.lambda-undo.undo-func",
            "cubism.editor-history.semantic.lambda-undo.redo-func");

    /** Required selector aliases for local simple undo history decoding. */
    public static final Set<String> LOCAL_SIMPLE_UNDO_REQUIRED_ALIASES =
            Set.of("cubism.editor-history.semantic.local-simple-undo.class");

    /** Optional read-only closure metadata aliases for {@code UUUndo$LocalSimpleUndoImpl} passive classification. */
    public static final Set<String> LOCAL_SIMPLE_UNDO_CLOSURE_ALIASES = Set.of(
            "cubism.editor-history.semantic.local-simple-undo.on-undo",
            "cubism.editor-history.semantic.local-simple-undo.on-redo");

    /** Required selector aliases for custom empty undo history decoding. */
    public static final Set<String> CUSTOM_EMPTY_UNDO_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.custom-empty-undo.class",
            "cubism.editor-history.semantic.custom-empty-undo.custom-id");

    /** Required selector aliases for generic undoable history decoding. */
    public static final Set<String> GENERIC_UNDOABLE_REQUIRED_ALIASES =
            Set.of("cubism.editor-history.semantic.undoable.class");

    /** Required selector aliases for decoding Physics domain history targets. */
    public static final Set<String> PHYSICS_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.physics-settings-source-set.class",
            "cubism.editor-model.physics-settings-source.class",
            "cubism.editor-model.physics-settings-source.id",
            "cubism.editor-model.physics-settings-source.name",
            "cubism.editor-model.id.value");

    /** Required selector aliases for decoding Motion Sync domain history targets. */
    public static final Set<String> MOTION_SYNC_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.motion-sync-set.class",
            "cubism.editor-model.motion-sync-source.class",
            "cubism.editor-model.motion-sync-source.id",
            "cubism.editor-model.motion-sync-source.name",
            "cubism.editor-model.id.value");

    /** Required selector aliases for decoding EffectParameterGroups domain history targets. */
    public static final Set<String> EFFECT_PARAMETER_GROUPS_DOMAIN_REQUIRED_ALIASES =
            Set.of("cubism.editor-model.effect-parameter-groups.class");

    /** Required selector aliases for decoding Deform Path controller extension history targets. */
    public static final Set<String> DEFORM_PATH_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.controller-extension.class",
            "cubism.editor-model.editable-mesh-extension.owner",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.id.value");

    /** Required selector aliases for decoding BlendShape domain history targets. */
    public static final Set<String> BLEND_SHAPE_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.morph-target-set.class",
            "cubism.editor-model.morph-target-set.owner",
            "cubism.editor-model.morph-target.class",
            "cubism.editor-model.morph-target.owner",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.id.value");

    /** Required selector aliases for decoding AutoYure extension history targets. */
    public static final Set<String> AUTO_YURE_EXTENSION_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.auto-yure-config-extension.class",
            "cubism.editor-model.editable-mesh-extension.owner",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.id.value");

    /** Required selector aliases for decoding Rotate3D extension history targets. */
    public static final Set<String> ROTATE_3D_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.rotate-3d-extension.class",
            "cubism.editor-model.editable-mesh-extension.owner",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.id.value");

    /** Required selector aliases for decoding Animation document, scene, track, and attribute targets. */
    public static final Set<String> ANIMATION_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.animation.class",
            "cubism.editor-model.animation.name",
            "cubism.editor-model.scene-source.class",
            "cubism.editor-model.scene-source.guid",
            "cubism.editor-model.scene-source.scene-name",
            "cubism.editor-model.track-source.class",
            "cubism.editor-model.track-source.guid",
            "cubism.editor-model.track-source.name",
            "cubism.editor-model.attr.class",
            "cubism.editor-model.attr.guid",
            "cubism.editor-model.attr.id",
            "cubism.editor-model.attr.name",
            "cubism.editor-model.id.value",
            "cubism.editor-model.guid.value");

    /** Required selector aliases for decoding Animation basic-data {@code SimpleUndo} targets. */
    public static final Set<String> ANIMATION_UNDO_REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.semantic.scene-basic-data.class",
            "cubism.editor-history.semantic.scene-basic-data.original",
            "cubism.editor-history.semantic.track-basic-data.class",
            "cubism.editor-history.semantic.track-basic-data.original");

    /** Required selector aliases for decoding Mesh Editor ({@code GEditableMesh2}, {@code EditMeshMemory}, {@code StrokeData}) domain history targets. */
    public static final Set<String> MESH_EDITOR_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.editable-mesh.class",
            "cubism.editor-model.editable-mesh.mesh-guid",
            "cubism.editor-model.editable-mesh.point-count",
            "cubism.editor-model.editable-mesh.points",
            "cubism.editor-model.editable-mesh.edges",
            "cubism.editor-model.editable-mesh.use-delaunay",
            "cubism.editor-model.stroke-mesh-memory.class",
            "cubism.editor-model.stroke-mesh-memory.target-meshes",
            "cubism.editor-model.stroke-data.class",
            "cubism.editor-model.stroke-data.stroked-paths",
            "cubism.editor-model.stroke-data.merged-path",
            "cubism.editor-model.stroke-data.weight-info",
            "cubism.editor-model.guid.value");

    /** Required selector aliases for decoding Modeling Guides ({@code CGuidesSetting}, {@code CGuide_Modeling}) domain history targets. */
    public static final Set<String> MODELING_GUIDES_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.guides-setting.class",
            "cubism.editor-model.guides-setting.guides-modeling",
            "cubism.editor-model.guide-modeling.class",
            "cubism.editor-model.guide-modeling.guid",
            "cubism.editor-model.guide-modeling.position",
            "cubism.editor-model.guide-modeling.memo",
            "cubism.editor-model.guid.value");

    /**
     * Independently authorized Cubism 5.2.00+ Parameter Controller domain history selectors.
     * Deliberately excluded from {@link #REQUIRED_ALIASES} so Cubism 5.0.00 through 5.1.03 remain
     * authorized without Parameter Controller classes.
     */
    public static final Set<String> PARAMETER_CONTROLLER_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.param-ctrl-marker.class",
            "cubism.editor-model.param-ctrl-marker.guid",
            "cubism.editor-model.param-ctrl-marker.name",
            "cubism.editor-model.param-ctrl-marker.stand-alone",
            "cubism.editor-model.param-ctrl-marker.control-param-ids",
            "cubism.editor-model.param-ctrl-marker.point-guids",
            "cubism.editor-model.param-ctrl-point.class",
            "cubism.editor-model.param-ctrl-point.guid",
            "cubism.editor-model.param-ctrl-point.name",
            "cubism.editor-model.param-ctrl-point.owner-object-id",
            "cubism.editor-model.param-ctrl-calc-order-set.class",
            "cubism.editor-model.param-ctrl-calc-order-set.list",
            "cubism.editor-model.param-ctrl-target-assessor.class",
            "cubism.editor-model.param-ctrl-target-assessor.owner-marker-guid",
            "cubism.editor-model.param-ctrl-target-assessor.target-marker-guid",
            "cubism.editor-model.param-ctrl-target-assessor.target-track-guid",
            "cubism.editor-model.id.value",
            "cubism.editor-model.guid.value");

    /** Required selector aliases for decoding Extended Interpolation extension domain history targets. */
    public static final Set<String> EXTENDED_INTERPOLATION_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.extended-interpolation.class",
            "cubism.editor-model.extended-interpolation.enabled",
            "cubism.editor-model.extended-interpolation.forms",
            "cubism.editor-model.extended-interpolation.morph-forms",
            "cubism.editor-model.editable-mesh-extension.owner",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.id.value");

    /** Required selector aliases for decoding Canvas ({@code CImageCanvas}) domain history targets. */
    public static final Set<String> CANVAS_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.image-canvas.class",
            "cubism.editor-model.image-canvas.width",
            "cubism.editor-model.image-canvas.height");

    /** Required selector aliases for decoding BlendShape constraint ({@code MorphTargetBlendWeightConstraintSet}) domain history targets. */
    public static final Set<String> BLEND_SHAPE_CONSTRAINT_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.morph-constraints.class",
            "cubism.editor-model.morph-constraints.owner",
            "cubism.editor-model.morph-constraints.entries",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.id.value");

    /** Required selector aliases for decoding ArtPath point-to-ArtMesh binding extension domain history targets. */
    public static final Set<String> ART_PATH_BINDING_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.art-path-point-to-art-mesh-extension.class",
            "cubism.editor-model.art-path-point-to-art-mesh-extension.bindings",
            "cubism.editor-model.editable-mesh-extension.owner",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.id.value");

    /** Required selector aliases for decoding Model Viewer ({@code ModelViewerSetting}) domain history targets. */
    public static final Set<String> MODEL_VIEWER_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.model-viewer-setting.class",
            "cubism.editor-model.official-export.track-cursor-settings");

    /** Required selector aliases for decoding extended MotionSync (presets, post-processing, bake, temporary bindings, UI selectors) domain history targets. */
    public static final Set<String> MOTION_SYNC_EXTENDED_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.motion-sync-preset-manager.class",
            "cubism.editor-model.motion-sync-preset-manager.existed-preset-names",
            "cubism.editor-model.motion-sync-preset-manager.has-customized-presets",
            "cubism.editor-model.motion-sync-post-proc.class",
            "cubism.editor-model.motion-sync-post-proc.blend-percentage",
            "cubism.editor-model.motion-sync-post-proc.smooth-amount",
            "cubism.editor-model.motion-sync-post-proc.sample-rate",
            "cubism.editor-model.motion-sync-bake-setting.class",
            "cubism.editor-model.motion-sync-bake-setting.making-curve",
            "cubism.editor-model.motion-sync-bake-setting.adjust-tracks-len",
            "cubism.editor-model.motion-sync-bake-setting.audio-level-limit",
            "cubism.editor-model.motion-sync-bake-setting.mic-input",
            "cubism.editor-model.motion-sync-bake-setting.audio-level-effect-ratio",
            "cubism.editor-model.motion-sync-temp-setting-info.class",
            "cubism.editor-model.motion-sync-temp-setting-info.track-id",
            "cubism.editor-model.motion-sync-temp-setting-info.setting-id",
            "cubism.editor-model.motion-sync-temp-setting-info.temporary",
            "cubism.editor-model.motion-sync-selected-ids.class",
            "cubism.editor-model.motion-sync-selected-ids.source-id",
            "cubism.editor-model.motion-sync-selected-ids.type-id",
            "cubism.editor-model.motion-sync-selected-ids.preset-id",
            "cubism.editor-model.motion-sync-selected-ids.audio-id",
            "cubism.editor-model.motion-sync-track-ids.class",
            "cubism.editor-model.motion-sync-track-ids.model-track-id",
            "cubism.editor-model.motion-sync-track-ids.sound-track-id",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.id.value");

    /** Required selector aliases for decoding direct {@code ACParameterControllableSource} SimpleUndo snapshots. */
    public static final Set<String> DIRECT_CONTROLLABLE_SOURCE_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.art-mesh-source.class",
            "cubism.editor-model.warp-source.class",
            "cubism.editor-model.rotation-source.class",
            "cubism.editor-model.part-source.class",
            "cubism.editor-model.part-source.id",
            "cubism.editor-model.part-id.value",
            "cubism.editor-model.glue-source.class",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.parameter-controllable-source.local-name",
            "cubism.editor-model.parameter-controllable-source.visible",
            "cubism.editor-model.parameter-controllable-source.locked",
            "cubism.editor-model.id.value");

    /** Required selector aliases for decoding {@code CParameterSet} domain history targets. */
    public static final Set<String> PARAMETER_SET_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.parameter-set.class",
            "cubism.editor-model.parameter-set.parameters",
            "cubism.editor-model.parameter-set.update-version");

    /** Required selector aliases for decoding temporary transform handle ({@code ABinder}) domain history targets. */
    public static final Set<String> TEMPORARY_HANDLER_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.temporary-handler-binder.class",
            "cubism.editor-model.temporary-handler-binder.ref-points");

    /** Required selector aliases for decoding warp deformer Bezier extension ({@code CWarpDeformerBezierExtension}) domain history targets. */
    public static final Set<String> WARP_BEZIER_EXTENSION_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.warp-bezier-extension.class",
            "cubism.editor-model.warp-bezier-extension.edit-level",
            "cubism.editor-model.warp-bezier-extension.bezier-col",
            "cubism.editor-model.warp-bezier-extension.bezier-row",
            "cubism.editor-model.editable-mesh-extension.owner",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.id.value");

    /** Required selector aliases for decoding auto mesh generation settings ({@code MeshGenerateSetting}) domain history targets. */
    public static final Set<String> MESH_GENERATE_SETTING_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.mesh-generate-setting.class",
            "cubism.editor-model.mesh-generate-setting.outer-density",
            "cubism.editor-model.mesh-generate-setting.inner-density",
            "cubism.editor-model.mesh-generate-setting.margin",
            "cubism.editor-model.mesh-generate-setting.inner-margin",
            "cubism.editor-model.mesh-generate-setting.min-margin",
            "cubism.editor-model.mesh-generate-setting.density-scale",
            "cubism.editor-model.mesh-generate-setting.min-bounds-pt",
            "cubism.editor-model.mesh-generate-setting.threshold-alpha");

    /** Required selector aliases for decoding texture atlas, model image, and PSD wrapper domain targets. */
    public static final Set<String> TEXTURE_RESOURCES_DOMAIN_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.texture-atlas.class",
            "cubism.editor-model.texture-atlas.guid",
            "cubism.editor-model.texture-atlas.name",
            "cubism.editor-model.layered-image-wrapper.class",
            "cubism.editor-model.layered-image-wrapper.image",
            "cubism.editor-model.layered-image.guid",
            "cubism.editor-model.layered-image.name",
            "cubism.editor-model.layer-selector-map.class",
            "cubism.editor-model.texture-input-model-image.class",
            "cubism.editor-model.texture-input-model-image.model-image-guid",
            "cubism.editor-model.model-image-filter-env.class",
            "cubism.editor-model.model-image-filter-env.current-image-guid",
            "cubism.editor-model.model-image.class",
            "cubism.editor-model.model-image.guid",
            "cubism.editor-model.model-image.name",
            "cubism.editor-model.project-tree-model-image-wrapper.class",
            "cubism.editor-model.project-tree-model-image-wrapper.guid",
            "cubism.editor-model.project-tree-model-image-wrapper.name",
            "cubism.editor-model.project-tree-model-image-group-wrapper.class",
            "cubism.editor-model.project-tree-model-image-group-wrapper.name",
            "cubism.editor-model.guid.value");
    /** Required all-version selectors for animation parameter bookmark SimpleUndo snapshot decoding. */
    public static final Set<String> ANIMATION_PARAMETER_BOOKMARK_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.parameter-bookmark-label-set.class",
            "cubism.editor-model.parameter-bookmark-label-set.owner",
            "cubism.editor-model.parameter-bookmark-label-set.labels",
            "cubism.editor-model.parameter-bookmark-carrier-track-set.class",
            "cubism.editor-model.parameter-bookmark-carrier-track-set.sorted-track",
            "cubism.editor-model.parameter-bookmark-carrier-track-set.all-key-objects",
            "cubism.editor-model.parameter-bookmark-label.class",
            "cubism.editor-model.parameter-bookmark-label.title",
            "cubism.editor-model.parameter-bookmark-label.param-ids",
            "cubism.editor-model.parameter-bookmark-label.owner-track-guid",
            "cubism.editor-model.parameter-bookmark-label.track-position",
            "cubism.editor-model.parameter-bookmark-label.canvas-position",
            "cubism.editor-model.parameter-bookmark-label.view-position",
            "cubism.editor-model.parameter-bookmark-label.window-position",
            "cubism.editor-model.track-source.guid",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.id.value",
            "cubism.editor-model.vector.x",
            "cubism.editor-model.vector.y",
            "cubism.editor-model.point.x",
            "cubism.editor-model.point.y");

    /** Admission union: every decoder subset this capability can project. */
    public static final Set<String> REQUIRED_ALIASES = unionAll(
            GROUP_REQUIRED_ALIASES,
            PROPERTY_REQUIRED_ALIASES,
            SIMPLE_REQUIRED_ALIASES,
            LIST_REQUIRED_ALIASES,
            ART_MESH_FORM_REQUIRED_ALIASES,
            ART_PATH_FORM_REQUIRED_ALIASES,
            WARP_FORM_REQUIRED_ALIASES,
            ROTATION_FORM_REQUIRED_ALIASES,
            GLUE_FORM_REQUIRED_ALIASES,
            PART_FORM_REQUIRED_ALIASES,
            PARAMETER_SNAPSHOT_REQUIRED_ALIASES,
            PARAMETER_GROUP_SNAPSHOT_REQUIRED_ALIASES,
            ANIMATION_PARAMETER_BOOKMARK_REQUIRED_ALIASES,
            ADD_REMOVE_REQUIRED_ALIASES,
            ADD_REMOVE_PARAMETER_REQUIRED_ALIASES,
            ADD_REMOVE_PART_REQUIRED_ALIASES,
            ADD_REMOVE_DRAWABLE_REQUIRED_ALIASES,
            ADD_REMOVE_DEFORMER_REQUIRED_ALIASES,
            ADD_REMOVE_PARAMETER_GROUP_REQUIRED_ALIASES,
            ADD_REMOVE_AFFECTER_REQUIRED_ALIASES,
            ADD_REMOVE_TEXTURE_ATLAS_REQUIRED_ALIASES,
            ADD_REMOVE_MODEL_IMAGE_REQUIRED_ALIASES,
            ADD_REMOVE_MODEL_IMAGE_GROUP_REQUIRED_ALIASES,
            ADD_REMOVE_RAW_IMAGE_REQUIRED_ALIASES,
            ADD_REMOVE_RAW_IMAGE_WRAPPER_REQUIRED_ALIASES,
            ADD_REMOVE_MODEL_IMAGE_INPUT_REQUIRED_ALIASES,
            ADD_REMOVE_LAYER_INPUT_REQUIRED_ALIASES,
            ADD_REMOVE_CHILD_LAYER_REQUIRED_ALIASES,
            ADD_REMOVE_MODEL_EXTENSION_REQUIRED_ALIASES,
            ADD_REMOVE_TRACK_REQUIRED_ALIASES,
            ADD_REMOVE_STEP_FRAME_REQUIRED_ALIASES,
            ADD_REMOVE_PARAM_CTRL_GROUP_REQUIRED_ALIASES,
            ADD_REMOVE_MARKER_ATTR_REQUIRED_ALIASES,
            ADD_REMOVE_AUTO_DEFORMER_IGNORE_REQUIRED_ALIASES,
            ADD_REMOVE_AUTO_DEFORMER_NODE_REQUIRED_ALIASES,
            PART_MEMBERSHIP_REQUIRED_ALIASES,
            PART_MEMBERSHIP_HANDLER_REQUIRED_ALIASES,
            SELECTION_REQUIRED_ALIASES,
            BASIC_DATA_REQUIRED_ALIASES,
            ART_PATH_BRUSH_UNDO_REQUIRED_ALIASES,
            SCENE_BASIC_DATA_REQUIRED_ALIASES,
            SCENE_SELECTION_INFO_REQUIRED_ALIASES,
            TRACK_BASIC_DATA_REQUIRED_ALIASES,
            TRACK_FORM_ANIMATION_REQUIRED_ALIASES,
            BASIC_DATA_ART_PATH_REQUIRED_ALIASES,
            ART_MESH_TOPOLOGY_REQUIRED_ALIASES,
            KEYFORM_GRID_REQUIRED_ALIASES,
            SELECTION_PROJECTION_REQUIRED_ALIASES,
            GESTURE_BASE_REQUIRED_ALIASES,
            GESTURE_ACTIONS_REQUIRED_ALIASES,
            MORPH_KEYFORM_CONTEXT_ALIASES,
            MORPH_TARGET_ADD_REQUIRED_ALIASES,
            MORPH_TARGET_PARAM_REQUIRED_ALIASES,
            MORPH_TARGET_BASE_PARAM_REQUIRED_ALIASES,
            FORM_ANIMATION_REQUIRED_ALIASES,
            FORM_ANIMATION_ALL_REQUIRED_ALIASES,
            FORM_ANIMATION_LIVE_POST_STATE_ALIASES,
            ATLAS_UPDATE_REQUIRED_ALIASES,
            PARAM_CTRL_MARKER_REQUIRED_ALIASES,
            PARAM_CTRL_POINT_REQUIRED_ALIASES,
            AUTO_FACE_SLIDER_REQUIRED_ALIASES,
            AUTO_YURE_MANAGER_REQUIRED_ALIASES,
            AUTO_YURE_STATUS_REQUIRED_ALIASES,
            DEFORMER_ORIGINAL_SHAPE_REQUIRED_ALIASES,
            ART_PATH_BRUSH_ADD_REMOVE_REQUIRED_ALIASES,
            EDITOR_EXTENSION_ADD_REMOVE_REQUIRED_ALIASES,
            LAMBDA_UNDO_REQUIRED_ALIASES,
            LAMBDA_UNDO_CLOSURE_ALIASES,
            LOCAL_SIMPLE_UNDO_REQUIRED_ALIASES,
            LOCAL_SIMPLE_UNDO_CLOSURE_ALIASES,
            CUSTOM_EMPTY_UNDO_REQUIRED_ALIASES,
            GENERIC_UNDOABLE_REQUIRED_ALIASES);

    @SafeVarargs
    private static Set<String> unionAll(final Set<String> first, final Set<String>... rest) {
        final java.util.LinkedHashSet<String> combined = new java.util.LinkedHashSet<>(first);
        for (final Set<String> next : rest) {
            combined.addAll(next);
        }
        return Set.copyOf(combined);
    }

    private static Set<String> union(final Set<String> first, final Set<String> second, final Set<String> third) {
        final java.util.LinkedHashSet<String> combined = new java.util.LinkedHashSet<>(first);
        combined.addAll(second);
        combined.addAll(third);
        return Set.copyOf(combined);
    }

    private EditorHistorySemanticSelectorContract() {}
}
