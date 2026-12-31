package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;

/**
 * Typed catalog of Cubism model and Editor operations that may emit a
 * {@code before -> invoke -> on -> after} lifecycle.
 *
 * <p>The identifiers are Turboism semantics. They never expose host class or
 * method names.</p>
 *
 * <p>A catalog entry does not enable a host hook or claim host-version support;
 * only a verified runtime producer may emit it.</p>
 */
@CubismEditor
public enum CubismOperation {

    /** Changes the Editor default-keyform lock. */
    SET_MODEL_DEFAULT_KEYFORM_LOCKED("cubism.model.default-keyform.set-locked"),
    /** Updates model evaluation. */
    UPDATE_MODEL("cubism.model.update"),
    /** Changes a parameter-group label color. */
    SET_PARAMETER_GROUP_LABEL_COLOR("cubism.model.parameter-group.set-label-color"),
    /** Combines two parameters. */
    COMBINE_PARAMETER("cubism.model.parameter.combine"),
    /** Removes a parameter combination. */
    UNCOMBINE_PARAMETER("cubism.model.parameter.uncombine"),
    /** Restores a parameter's default value. */
    RESET_PARAMETER_TO_DEFAULT("cubism.model.parameter.reset-to-default"),
    /** Changes a parameter value. */
    SET_PARAMETER_VALUE("cubism.model.parameter.set-value"),
    /** Replaces a parameter definition. */
    UPDATE_PARAMETER_DEFINITION("cubism.model.parameter.update-definition"),
    /** Replaces one target's parameter binding. */
    BIND_PARAMETER("cubism.model.parameter-binding.bind"),
    /** Creates a parameter-binding point. */
    CREATE_PARAMETER_BINDING_POINT("cubism.model.parameter-binding.create-point"),
    /** Moves a parameter-binding point. */
    MOVE_PARAMETER_BINDING_POINT("cubism.model.parameter-binding.move-point"),
    /** Deletes a parameter-binding point. */
    DELETE_PARAMETER_BINDING_POINT("cubism.model.parameter-binding.delete-point"),
    /** Removes one target's parameter binding. */
    UNBIND_PARAMETER("cubism.model.parameter-binding.unbind"),
    /** Inverts parameter bindings for selected targets. */
    INVERT_PARAMETER_BINDINGS("cubism.model.parameter-binding.invert"),
    /** Transfers parameter bindings between parameter identities. */
    TRANSFER_PARAMETER_BINDINGS("cubism.model.parameter-binding.transfer"),
    /** Changes a Part display name. */
    SET_PART_NAME("cubism.model.part.set-name"),
    /** Changes Part opacity. */
    SET_PART_OPACITY("cubism.model.part.set-opacity"),
    /** Changes ArtMesh opacity. */
    SET_DRAWABLE_OPACITY("cubism.model.art-mesh.set-opacity"),
    /** Changes ArtMesh visibility. */
    SET_DRAWABLE_VISIBLE("cubism.model.art-mesh.set-visible"),
    /** Changes the ArtMesh lock state. */
    SET_DRAWABLE_LOCKED("cubism.model.art-mesh.set-locked"),
    /** Replaces ArtMesh authoring geometry. */
    REPLACE_DRAWABLE_GEOMETRY("cubism.model.art-mesh.replace-geometry"),
    /** Changes only an explicitly selected stored ArtMesh keyform's positions. */
    SET_DRAWABLE_KEYFORM_POSITIONS("cubism.model.art-mesh.keyform.set-positions"),
    /** Replaces multiple ordinary keyform positions in one protected authoring contribution. */
    SET_DRAWABLE_KEYFORM_POSITIONS_BATCH("cubism.model.art-mesh.keyforms.set-positions"),
    /** Changes only an explicitly selected stored ArtMesh keyform's draw order. */
    SET_DRAWABLE_KEYFORM_DRAW_ORDER("cubism.model.art-mesh.keyform.set-draw-order"),
    /** Set drawable keyform draw orders batch option. */
    SET_DRAWABLE_KEYFORM_DRAW_ORDERS_BATCH("cubism.model.art-mesh.keyform.set-draw-orders-batch"),
    /** Writes ordinary ArtMesh positions and draw orders together. */
    SET_DRAWABLE_KEYFORMS_BATCH("cubism.model.art-mesh.keyforms.set-values"),
    /** Creates an absolute control-point blend key on a neutral Warp parent. */
    CREATE_WARP_MORPH_KEYFORM("cubism.model.warp-deformer.morph-keyform.create"),
    /** Creates an absolute opacity blend key on a neutral Warp parent. */
    CREATE_WARP_OPACITY_MORPH_KEYFORM("cubism.model.warp-deformer.opacity-morph-keyform.create"),
    /** Creates one non-basic ArtMesh morph member with an absolute stored form. */
    CREATE_DRAWABLE_MORPH_KEYFORM("cubism.model.art-mesh.morph-keyform.create"),
    /** Changes only the absolute positions of an existing ArtMesh morph member. */
    SET_DRAWABLE_MORPH_KEYFORM_POSITIONS("cubism.model.art-mesh.morph-keyform.set-positions"),
    /** Changes only the absolute stored draw order of an existing ArtMesh morph member. */
    SET_DRAWABLE_MORPH_KEYFORM_DRAW_ORDER("cubism.model.art-mesh.morph-keyform.set-draw-order"),
    /** Changes Deformer opacity. */
    SET_DEFORMER_OPACITY("cubism.model.deformer.set-opacity"),
    /** Changes Deformer visibility. */
    SET_DEFORMER_VISIBLE("cubism.model.deformer.set-visible"),
    /** Changes the Deformer lock state. */
    SET_DEFORMER_LOCKED("cubism.model.deformer.set-locked"),
    /** Replaces a Warp Deformer grid. */
    REPLACE_WARP_DEFORMER_GRID("cubism.model.warp-deformer.replace-grid"),
    /** Replaces independently stored Rotation forms in one compare-and-set batch. */
    SET_ROTATION_KEYFORM_FORMS_BATCH("cubism.model.rotation-deformer.keyforms.set-forms"),
    /** Writes absolute controls in existing non-default ordinary Warp forms. */
    SET_WARP_KEYFORM_POSITIONS_BATCH("cubism.model.warp-deformer.keyforms.set-positions"),
    /** Changes a Rotation Deformer base angle. */
    SET_ROTATION_DEFORMER_BASE_ANGLE("cubism.model.rotation-deformer.set-base-angle"),
    /** Replaces a Rotation Deformer form. */
    REPLACE_ROTATION_DEFORMER_FORM("cubism.model.rotation-deformer.replace-form"),

    /** Opens a project. */
    OPEN_PROJECT("cubism.editor.project.open"),
    /** Closes a project. */
    CLOSE_PROJECT("cubism.editor.project.close"),
    /** Imports project content. */
    IMPORT_PROJECT("cubism.editor.project.import"),
    /** Exports project content. */
    EXPORT_PROJECT("cubism.editor.project.export"),
    /** Opens a document. */
    OPEN_DOCUMENT("cubism.editor.document.open"),
    /** Saves the active document. */
    SAVE_DOCUMENT("cubism.editor.document.save"),
    /** Saves the active document under another user-approved destination. */
    SAVE_DOCUMENT_AS("cubism.editor.document.save-as"),
    /** Closes a document. */
    CLOSE_DOCUMENT("cubism.editor.document.close"),
    /** Activates another open document. */
    SWITCH_DOCUMENT("cubism.editor.document.switch"),
    /** Reloads a document. */
    RELOAD_DOCUMENT("cubism.editor.document.reload"),
    /** Changes the Editor selection. */
    CHANGE_SELECTION("cubism.editor.selection.change"),
    /** Performs one native Undo operation. */
    UNDO("cubism.editor.history.undo"),
    /** Performs one native Redo operation. */
    REDO("cubism.editor.history.redo"),
    /** Imports parameter values. */
    IMPORT_PARAMETER_VALUES("cubism.editor.parameter-values.import"),
    /** Exports parameter values. */
    EXPORT_PARAMETER_VALUES("cubism.editor.parameter-values.export"),
    /** Reinitializes the active model. */
    REINITIALIZE_MODEL("cubism.editor.model.reinitialize"),
    /** Reinitializes a texture atlas. */
    REINITIALIZE_TEXTURE_ATLAS("cubism.editor.texture-atlas.reinitialize"),
    /** Registers one authorized image as a raw layered image and model image. */
    REGISTER_MODEL_IMAGE("cubism.editor.texture.register-model-image"),
    /** Binds a registered model image to an ArtMesh through the texture-input extension. */
    BIND_MODEL_IMAGE("cubism.editor.texture.bind-model-image"),
    /** Executes a typed semantic Editor command identified by the event subject. */
    EXECUTE_EDITOR_COMMAND("cubism.editor.command.execute"),
    /** Opens a semantic object context menu. */
    OPEN_CONTEXT_MENU("cubism.editor.context-menu.open"),

    /** Changes an object's part membership or deformer parent. */
    SET_HIERARCHY_PARENT("cubism.model.hierarchy.set-parent"),
    /** Removes an object's part membership or deformer parent. */
    DETACH_HIERARCHY_PARENT("cubism.model.hierarchy.detach"),
    /** Moves an ArtMesh in the canvas. */
    MOVE_DRAWABLE("cubism.model.art-mesh.move"),

    /** Moves a deformer's whole form to a new position. */
    MOVE_DEFORMER("cubism.model.deformer.move"),
    /** Changes an ArtMesh color. */
    SET_DRAWABLE_COLOR("cubism.model.art-mesh.set-color"),
    /** Creates an absolute transform blend key on a Rotation Deformer. */
    CREATE_ROTATION_MORPH_KEYFORM("cubism.model.rotation-deformer.morph-keyform.create"),
    /** Creates an absolute opacity blend key on a Rotation Deformer. */
    CREATE_ROTATION_OPACITY_MORPH_KEYFORM("cubism.model.rotation-deformer.opacity-morph-keyform.create"),
    /** Updates model physics settings or simulator physics configuration. */
    UPDATE_PHYSICS_SETTINGS("cubism.model.physics.update"),
    /** Creates an ArtPath drawable object. */
    CREATE_ART_PATH("cubism.model.art-path.create"),
    /** Deletes an ArtPath drawable object. */
    DELETE_ART_PATH("cubism.model.art-path.delete"),
    /** Changes an ArtPath display name. */
    SET_ART_PATH_NAME("cubism.model.art-path.set-name"),
    /** Changes an ArtPath identifier. */
    SET_ART_PATH_ID("cubism.model.art-path.set-id"),
    /** Changes ArtPath local visibility. */
    SET_ART_PATH_VISIBLE("cubism.model.art-path.set-visible"),
    /** Changes ArtPath local lock state. */
    SET_ART_PATH_LOCKED("cubism.model.art-path.set-locked"),
    /** Changes ArtPath opacity. */
    SET_ART_PATH_OPACITY("cubism.model.art-path.set-opacity"),
    /** Changes ArtPath draw order. */
    SET_ART_PATH_DRAW_ORDER("cubism.model.art-path.set-draw-order"),
    /** Changes ArtPath brush GUID. */
    SET_ART_PATH_BRUSH_GUID("cubism.model.art-path.set-brush-guid"),
    /** Changes ArtPath curve algorithm/type. */
    SET_ART_PATH_CURVE_TYPE("cubism.model.art-path.set-curve-type"),
    /** Changes whether an ArtPath curve is closed. */
    SET_ART_PATH_CLOSED("cubism.model.art-path.set-closed"),
    /** Replaces an ArtPath clipping-mask list. */
    SET_ART_PATH_CLIPPING_MASKS("cubism.model.art-path.set-clipping-masks"),
    /** Changes whether an ArtPath clipping mask is inverted. */
    SET_ART_PATH_INVERT_CLIPPING_MASK("cubism.model.art-path.set-invert-clipping-mask"),
    /** Replaces ArtPath control points on the active or default form. */
    SET_ART_PATH_CONTROL_POINTS("cubism.model.art-path.set-control-points"),

    /** Updates model-level settings such as name, edit level, or target version. */
    UPDATE_MODEL_SETTINGS("cubism.model.settings.update"),
    /** Replaces ArtMesh clipping mask bindings in batch. */
    REPLACE_CLIP_MASKS("cubism.model.clip-mask.replace"),
    /** Updates model texture resources, image groups, or texture atlases. */
    UPDATE_MODEL_TEXTURES("cubism.model.texture.update"),
    /** Creates, copies, or removes model parameters. */
    MANAGE_PARAMETERS("cubism.model.parameter.manage"),
    /** Creates, removes, or reorganizes parameter groups. */
    MANAGE_PARAMETER_GROUPS("cubism.model.parameter-group.manage"),
    /** Renames a parameter group. */
    RENAME_PARAMETER_GROUP("cubism.model.parameter-group.rename"),
    /** Changes parameter binding interpolation settings. */
    SET_PARAMETER_INTERPOLATION("cubism.model.parameter-binding.set-interpolation"),
    /** Creates, adds, copies, or removes model Parts. */
    MANAGE_PARTS("cubism.model.part.manage"),
    /** Updates general Part properties such as visibility, lock, ID, or display metadata. */
    UPDATE_PART_PROPERTIES("cubism.model.part.update-properties"),
    /** Updates Part compositing, masking, offscreen, draw-order group, or color settings. */
    UPDATE_PART_COMPOSITING("cubism.model.part.update-compositing"),
    /** Creates or removes ArtMeshes. */
    MANAGE_DRAWABLES("cubism.model.art-mesh.manage"),
    /** Updates general ArtMesh properties such as name, ID, draw order, masks, composition, or user data. */
    UPDATE_DRAWABLE_PROPERTIES("cubism.model.art-mesh.update-properties"),
    /** Auto-generates ArtMesh geometry from a preset. */
    AUTO_GENERATE_DRAWABLE_MESH("cubism.model.art-mesh.auto-generate-mesh"),
    /** Creates, removes, renames, or applies Deformers. */
    MANAGE_DEFORMERS("cubism.model.deformer.manage"),
    /** Updates general Deformer properties such as name, ID, colors, or bezier edit type. */
    UPDATE_DEFORMER_PROPERTIES("cubism.model.deformer.update-properties"),
    /** Creates or removes Glues. */
    MANAGE_GLUES("cubism.model.glue.manage"),
    /** Updates Glue properties, target ArtMeshes, or vertex bindings. */
    UPDATE_GLUE_PROPERTIES("cubism.model.glue.update-properties"),
    /** Updates BlendShape parameter bindings, keys, or weight limits. */
    UPDATE_BLEND_SHAPE_BINDING("cubism.model.blend-shape.update-binding"),
    /** Updates BlendShape keyform geometry, opacity, draw order, or colors. */
    UPDATE_BLEND_SHAPE_KEYFORM("cubism.model.blend-shape.update-keyform"),
    /** Replaces model EffectParameterGroups settings. */
    REPLACE_EFFECT_PARAMETER_GROUPS("cubism.model.effect-parameter-groups.replace"),
    /** Replaces model MotionSync settings. */
    REPLACE_MOTION_SYNC_SETTINGS("cubism.model.motion-sync.replace-settings"),
    /** Bakes MotionSync animation output. */
    BAKE_MOTION_SYNC("cubism.model.motion-sync.bake"),
    /** Applies or removes an AutoYure binding. */
    UPDATE_AUTO_YURE_BINDING("cubism.model.auto-yure.update-binding"),
    /** Creates, duplicates, reorders, or deletes scenes in an animation document. */
    MANAGE_ANIMATION_SCENES("cubism.animation.document.manage-scenes"),
    /** Updates animation scene properties, playhead, markers, or tracks. */
    UPDATE_ANIMATION_SCENE("cubism.animation.scene.update"),
    /** Updates animation track properties, user data events, or child tracks. */
    UPDATE_ANIMATION_TRACK("cubism.animation.track.update"),
    /** Updates animation attribute state, keyframes, curves, or bezier handles. */
    UPDATE_ANIMATION_ATTRIBUTE("cubism.animation.attribute.update"),
    /** Bakes physics simulation output to animation curves. */
    BAKE_PHYSICS("cubism.model.physics.bake"),
    /** Creates, updates, removes, imports, converts, splits, reverses, or reorders Parameter Controllers. */
    MANAGE_PARAMETER_CONTROLLERS("cubism.model.parameter-controller.manage"),
    /** Runs a Parameter Controller preview bake onto animation curves. */
    BAKE_PARAMETER_CONTROLLERS("cubism.model.parameter-controller.bake"),
    /** Applies or adjusts a Template Editor transform or layout edit. */
    APPLY_TEMPLATE_TRANSFORM("cubism.editor.template.apply-transform"),
    /** Updates Scene Blending settings or blend-target configuration. */
    UPDATE_SCENE_BLENDING_SETTINGS("cubism.editor.scene-blending.update-settings"),
    /** Updates Morph Editor, multi-model, or texture-relocator state. */
    UPDATE_MORPH_EDITOR("cubism.editor.morph.update"),
    /** Updates Design Layer entries, ordering, or properties. */
    UPDATE_DESIGN_LAYER("cubism.editor.design-layer.update"),
    /** Updates Swing or legacy sub-editor UI state. */
    UPDATE_EDITOR_UI_STATE("cubism.editor.ui-state.update"),
    /** Creates or removes Cubism 5.3+ Model Aliases. */
    MANAGE_ALIASES("cubism.model.alias.manage"),
    /** Updates Cubism 5.3+ Model Alias properties, compositing, or keyforms. */
    UPDATE_ALIAS_PROPERTIES("cubism.model.alias.update-properties"),
    /** Changes ArtPath color composition / blend mode. */
    SET_ART_PATH_COLOR_COMPOSITION("cubism.model.art-path.set-color-composition"),
    /** Changes ArtPath multiply (base) color. */
    SET_ART_PATH_MULTIPLY_COLOR("cubism.model.art-path.set-multiply-color"),
    /** Changes ArtPath screen (effect) color. */
    SET_ART_PATH_SCREEN_COLOR("cubism.model.art-path.set-screen-color"),
    /** Changes ArtPath user data text. */
    SET_ART_PATH_USER_DATA("cubism.model.art-path.set-user-data"),
    /** Creates a custom ArtPath brush preset in the model brush catalog. */
    CREATE_ART_PATH_BRUSH("cubism.model.art-path.brush.create"),
    /** Updates a custom ArtPath brush preset in the model brush catalog. */
    UPDATE_ART_PATH_BRUSH("cubism.model.art-path.brush.update"),
    /** Deletes an unused custom ArtPath brush preset from the model brush catalog. */
    DELETE_ART_PATH_BRUSH("cubism.model.art-path.brush.delete"),
    /** Rebinds an ArtMesh's texture-input extension to a model image or texture atlas region. */
    REBIND_ARTMESH_TEXTURE_INPUT("cubism.editor.texture.rebind-art-mesh-input"),
    /** Changes ArtPath stroke alignment relative to the spline curve. */
    SET_ART_PATH_LINE_ALIGNMENT("cubism.model.art-path.set-line-alignment"),
    /** Updates the Editor's ArtPath default brush setting. */
    SET_ART_PATH_DEFAULT_BRUSH_SETTING("cubism.model.art-path.set-default-brush-setting"),
    /** Renames, relinks, or reorganizes resource entries and groups in an animation document. */
    MANAGE_ANIMATION_RESOURCES("cubism.animation.document.manage-resources"),
    /** Changes a parameter's decimal precision. */
    SET_PARAMETER_DECIMAL_PLACES("cubism.model.parameter.set-decimal-places"),
    /** Changes a parameter's description text. */
    SET_PARAMETER_DESCRIPTION("cubism.model.parameter.set-description"),
    /** Changes a parameter group's description text. */
    SET_PARAMETER_GROUP_DESCRIPTION("cubism.model.parameter-group.set-description"),
    /** Applies a blended shape paste onto the selected modeling objects. */
    BLEND_PASTE_SHAPE("cubism.model.shape-copy-paste.blend-paste"),
    /** Applies a parameter-mapped shape paste onto the selected modeling objects. */
    MAPPED_PASTE_SHAPE("cubism.model.shape-copy-paste.mapped-paste"),
    /** Applies a constraint-filtered shape paste onto the selected modeling objects. */
    CONSTRAINT_PASTE_SHAPE("cubism.model.shape-copy-paste.constraint-paste"),
    /** Updates the Editor's shape paste blend settings. */
    UPDATE_SHAPE_PASTE_BLEND_SETTINGS("cubism.model.shape-copy-paste.update-blend-settings"),
    /** Creates an animation parameter bookmark label in the active animation timeline. */
    CREATE_ANIMATION_PARAMETER_BOOKMARK("cubism.animation.parameter-bookmark.create"),
    /** Renames an animation parameter bookmark label in the active animation timeline. */
    RENAME_ANIMATION_PARAMETER_BOOKMARK("cubism.animation.parameter-bookmark.rename"),
    /** Updates the parameter list bound to an animation parameter bookmark label. */
    UPDATE_ANIMATION_PARAMETER_BOOKMARK_PARAMETERS("cubism.animation.parameter-bookmark.update-parameters"),
    /** Updates the timeline position of an animation parameter bookmark label. */
    UPDATE_ANIMATION_PARAMETER_BOOKMARK_POSITION("cubism.animation.parameter-bookmark.update-position"),
    /** Deletes an animation parameter bookmark label from the active animation timeline. */
    DELETE_ANIMATION_PARAMETER_BOOKMARK("cubism.animation.parameter-bookmark.delete"),
    /** Moves an animation parameter bookmark label across tracks or positions. */
    MOVE_ANIMATION_PARAMETER_BOOKMARK("cubism.animation.parameter-bookmark.move"),
    /** Reorders an animation parameter bookmark carrier track in the timeline. */
    MOVE_ANIMATION_PARAMETER_BOOKMARK_TRACK("cubism.animation.parameter-bookmark.move-track"),
    /** Copies animation parameter bookmark labels to another track or position. */
    COPY_ANIMATION_PARAMETER_BOOKMARKS("cubism.animation.parameter-bookmark.copy"),
    /** Generates a skinning chain of rotation deformers and optional glue from ArtMeshes. */
    CREATE_SKINNING("cubism.model.skinning.create"),
    /** Creates a Deform Path extension on a target modeling object. */
    CREATE_DEFORM_PATH("cubism.model.deform-path.create"),
    /** Updates control points or settings of an existing Deform Path extension. */
    UPDATE_DEFORM_PATH("cubism.model.deform-path.update"),
    /** Removes a Deform Path extension from a target modeling object. */
    DELETE_DEFORM_PATH("cubism.model.deform-path.delete"),
    /** Mirrors a Warp Deformer's grid control points across its axis. */
    MIRROR_WARP_DEFORMER("cubism.model.warp-deformer.mirror"),
    /** Duplicates one native object into its mirrored counterpart across a mirror axis. */
    DUPLICATE_MIRRORED_OBJECT("cubism.model.mirror-relation.duplicate-mirrored"),
    /** Executes a one-shot full synchronization across a mirror relation. */
    SYNC_MIRROR_RELATION("cubism.model.mirror-relation.sync-now"),
    /** Activates live bidirectional synchronization for a mirror relation. */
    ACTIVATE_MIRROR_RELATION("cubism.model.mirror-relation.activate"),
    /** Updates configuration of an active mirror relation. */
    UPDATE_MIRROR_RELATION("cubism.model.mirror-relation.update"),
    /** Changes ArtPath curve subdivision density (divNum). */
    SET_ART_PATH_DIV_NUM("cubism.model.art-path.set-div-num"),
    /** Opens, closes, saves, imports, creates, updates, deletes, or previews Cubism Viewer (OW) expressions or poses. */
    MANAGE_OW_EXPRESSION_POSE("cubism.ow.expression-pose.manage"),
    /** Creates, renames, deletes, saves, resets, or imports MotionSync presets or OW audio playback state. */
    MANAGE_MOTION_SYNC_PRESETS("cubism.ow.motion-sync.manage-presets"),
    /** Creates, renames, binds, or deletes Cubism Viewer (OW) hit areas. */
    MANAGE_OW_HIT_AREAS("cubism.ow.hit-area.manage"),
    /** Imports, assigns, updates, binds audio, deletes, or previews Cubism Viewer (OW) motions. */
    MANAGE_OW_MOTIONS("cubism.ow.motion.manage"),
    /** Imports or unloads Cubism Viewer (OW) user data. */
    MANAGE_OW_USER_DATA("cubism.ow.user-data.manage"),
    /** Saves or updates dirty state for a Cubism Viewer (OW) project. */
    UPDATE_OW_PROJECT("cubism.ow.project.update"),
    /** Applies physics or updates model, part, or texture settings in Cubism Viewer (OW). */
    UPDATE_OW_MODEL_SETTINGS("cubism.ow.model-settings.update"),
    /** Imports model object IDs and names from CSV. */
    IMPORT_MODEL_IDS("cubism.editor.model-ids.import"),
    /** Updates ArtPath control-point surface bindings to ArtMeshes. */
    UPDATE_ART_PATH_POINT_BINDINGS("cubism.model.art-path.update-point-bindings"),
    /** Updates Deform Brush settings, shape, or rotation. */
    UPDATE_DEFORM_BRUSH_SETTINGS("cubism.editor.deform-brush.update-settings"),
    /** Updates modeling guide angles or direction-constraint state. */
    UPDATE_MODELING_GUIDE("cubism.editor.modeling-guide.update"),
    /** Enables, disables, or resets the axis for ArtMesh symmetry mirroring. */
    UPDATE_ART_MESH_MIRROR("cubism.editor.art-mesh-mirror.update"),
    /** Saves, shows, toggles, or hides modeling-view temporary snapshots. */
    MANAGE_MODELING_TEMP_SNAPSHOT("cubism.editor.temp-snapshot.manage"),
    /** Updates modeling-view solo mode state, target objects, mask color, or display controls. */
    UPDATE_MODELING_SOLO("cubism.editor.modeling-solo.update");

    private final String id;

    CubismOperation(final String id) {
        this.id = id;
    }

    /**
     * Returns the stable Turboism diagnostic identity for this operation.
     *
     * @return the ID
     */
    public String id() {
        return id;
    }
}
