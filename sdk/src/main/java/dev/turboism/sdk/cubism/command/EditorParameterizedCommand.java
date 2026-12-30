package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Set;

/** Closed inventory of typed operations awaiting or using command-specific request records. */
@CubismEditor
public enum EditorParameterizedCommand {
    /** Add parameter for rotation deformer option. */
    ADD_PARAMETER_FOR_ROTATION_DEFORMER(ReviewedVersions.since("5.0.00")),
    /** Add timeline marker option. */
    ADD_TIMELINE_MARKER(ReviewedVersions.since("5.0.00")),
    /** Art path brush dialog option. */
    ART_PATH_BRUSH_DIALOG(ReviewedVersions.since("5.0.00")),
    /** Auto blend 4 corner option. */
    AUTO_BLEND_4_CORNER(ReviewedVersions.since("5.0.00")),
    /** Auto create deformers option. */
    AUTO_CREATE_DEFORMERS(ReviewedVersions.since("5.1.00")),
    /** Auto create face deformer option. */
    AUTO_CREATE_FACE_DEFORMER(ReviewedVersions.since("5.0.00")),
    /** Auto move face deformer option. */
    AUTO_MOVE_FACE_DEFORMER(ReviewedVersions.since("5.0.00")),
    /** Bake motion sync option. */
    BAKE_MOTION_SYNC(ReviewedVersions.since("5.0.00")),
    /** Bake physics option. */
    BAKE_PHYSICS(ReviewedVersions.since("5.0.00")),
    /** Blend shape option. */
    BLEND_SHAPE(ReviewedVersions.since("5.0.00")),
    /** Change all mesh draw order option. */
    CHANGE_ALL_MESH_DRAW_ORDER(ReviewedVersions.since("5.2.03")),
    /** Change mesh draw order option. */
    CHANGE_MESH_DRAW_ORDER(ReviewedVersions.since("5.2.03")),
    /** Collection option. */
    COLLECTION(ReviewedVersions.since("5.0.00")),
    /** Convert ID model option. */
    CONVERT_ID_MODEL(ReviewedVersions.since("5.0.00")),
    /** Create rotation deformer option. */
    CREATE_ROTATION_DEFORMER(ReviewedVersions.since("5.0.00")),
    /** Create scene from sounds option. */
    CREATE_SCENE_FROM_SOUNDS(ReviewedVersions.since("5.0.00")),
    /** Create warp deformer option. */
    CREATE_WARP_DEFORMER(ReviewedVersions.since("5.0.00")),
    /** Create yure option. */
    CREATE_YURE(ReviewedVersions.since("5.1.00")),
    /** Display multi paste shape dialog option. */
    DISPLAY_MULTI_PASTE_SHAPE_DIALOG(ReviewedVersions.since("5.2.00")),
    /** Edit extension interpolation option. */
    EDIT_EXTENSION_INTERPOLATION(ReviewedVersions.since("5.0.00")),
    /** Edit multikey option. */
    EDIT_MULTIKEY(ReviewedVersions.since("5.0.00")),
    /** Edit multikey for artpath option. */
    EDIT_MULTIKEY_FOR_ARTPATH(ReviewedVersions.since("5.0.00")),
    /** Edit reverse all keys option. */
    EDIT_REVERSE_ALL_KEYS(ReviewedVersions.since("5.0.00")),
    /** Export model as PNG option. */
    EXPORT_MODEL_AS_PNG(ReviewedVersions.since("5.0.00")),
    /** Export model as PSD option. */
    EXPORT_MODEL_AS_PSD(ReviewedVersions.since("5.0.00")),
    /** Export scene as animated gif option. */
    EXPORT_SCENE_AS_ANIMATED_GIF(ReviewedVersions.since("5.0.00")),
    /** Export scene as PNG option. */
    EXPORT_SCENE_AS_PNG(ReviewedVersions.since("5.0.00")),
    /** Export scene as video option. */
    EXPORT_SCENE_AS_VIDEO(ReviewedVersions.since("5.0.00")),
    /** External app setting option. */
    EXTERNAL_APP_SETTING(ReviewedVersions.since("5.1.00")),
    /** Fade setting option. */
    FADE_SETTING(ReviewedVersions.since("5.0.00")),
    /** Find object dialog option. */
    FIND_OBJECT_DIALOG(ReviewedVersions.since("5.0.00")),
    /** Generate mesh in mesh editor mode option. */
    GENERATE_MESH_IN_MESH_EDITOR_MODE(ReviewedVersions.since("5.0.00")),
    /** Generate mesh in modeling mode option. */
    GENERATE_MESH_IN_MODELING_MODE(ReviewedVersions.since("5.0.00")),
    /** Grid setting option. */
    GRID_SETTING(ReviewedVersions.since("5.0.00")),
    /** Inversion of movement option. */
    INVERSION_OF_MOVEMENT(ReviewedVersions.since("5.0.00")),
    /** Keyboard shortcut setting option. */
    KEYBOARD_SHORTCUT_SETTING(ReviewedVersions.since("5.0.00")),
    /** Lipsync option. */
    LIPSYNC(ReviewedVersions.since("5.0.00")),
    /** Modeling reflection option. */
    MODELING_REFLECTION(ReviewedVersions.since("5.0.00")),
    /** Modeling statistics option. */
    MODELING_STATISTICS(ReviewedVersions.since("5.0.00")),
    /** Model setting option. */
    MODEL_SETTING(ReviewedVersions.since("5.0.00")),
    /** New animation option. */
    NEW_ANIMATION(ReviewedVersions.since("5.0.00")),
    /** Open line info pick dialog option. */
    OPEN_LINE_INFO_PICK_DIALOG(ReviewedVersions.since("5.0.00")),
    /** Open motionpath setting option. */
    OPEN_MOTIONPATH_SETTING(ReviewedVersions.since("5.0.00")),
    /** Open onionskin setting option. */
    OPEN_ONIONSKIN_SETTING(ReviewedVersions.since("5.0.00")),
    /** Open parameter bookmark setting option. */
    OPEN_PARAMETER_BOOKMARK_SETTING(ReviewedVersions.since("5.0.00")),
    /** Open parameter group setting option. */
    OPEN_PARAMETER_GROUP_SETTING(ReviewedVersions.since("5.1.02")),
    /** Open parameter setting option. */
    OPEN_PARAMETER_SETTING(ReviewedVersions.since("5.0.00")),
    /** Open paste blend setting dialog option. */
    OPEN_PASTE_BLEND_SETTING_DIALOG(ReviewedVersions.since("5.0.00")),
    /** Param controller display setting dialog option. */
    PARAM_CONTROLLER_DISPLAY_SETTING_DIALOG(ReviewedVersions.since("5.2.00")),
    /** Param ctrl calc order setting dialog option. */
    PARAM_CTRL_CALC_ORDER_SETTING_DIALOG(ReviewedVersions.since("5.2.00")),
    /** Reflect fade option. */
    REFLECT_FADE(ReviewedVersions.since("5.0.00")),
    /** Resize artmesh with scale option. */
    RESIZE_ARTMESH_WITH_SCALE(ReviewedVersions.since("5.0.00")),
    /** Resize model document option. */
    RESIZE_MODEL_DOCUMENT(ReviewedVersions.since("5.0.00")),
    /** Setting guides modeling setting option. */
    SETTING_GUIDES_MODELING_SETTING(ReviewedVersions.since("5.0.00")),
    /** Show animation preview setting dialog option. */
    SHOW_ANIMATION_PREVIEW_SETTING_DIALOG(ReviewedVersions.since("5.0.00")),
    /** Show config dialog option. */
    SHOW_CONFIG_DIALOG(ReviewedVersions.since("5.0.00")),
    /** Show effect setting dialog option. */
    SHOW_EFFECT_SETTING_DIALOG(ReviewedVersions.since("5.0.00")),
    // The 5.3 rename of SHOW_SHOW_LABEL_COPY_DIALOG: same label-copy dialog command, new id.
    /** Show label copy dialog option. */
    SHOW_LABEL_COPY_DIALOG(ReviewedVersions.line("5.3")),
    /** Show morph target constraint edit dialog option. */
    SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG(ReviewedVersions.since("5.0.00")),
    /** Show motion sync setting dailog option. */
    SHOW_MOTION_SYNC_SETTING_DAILOG(ReviewedVersions.since("5.0.00")),
    /** Show rotate3d setting dialog option. */
    SHOW_ROTATE3D_SETTING_DIALOG(ReviewedVersions.since("5.1.00")),
    // The 5.0/5.1/5.2 id of the label-copy dialog command; renamed to SHOW_LABEL_COPY_DIALOG in 5.3.
    /** Show show label copy dialog option. */
    SHOW_SHOW_LABEL_COPY_DIALOG(ReviewedVersions.between("5.0.00", "5.2.03")),
    /** Show viewer option. */
    SHOW_VIEWER(ReviewedVersions.since("5.0.00")),
    /** Texture atlas option. */
    TEXTURE_ATLAS(ReviewedVersions.since("5.0.00")),
    /** Validate deformer dialog option. */
    VALIDATE_DEFORMER_DIALOG(ReviewedVersions.since("5.0.00")),
    /** Validate parameter mapping dialog option. */
    VALIDATE_PARAMETER_MAPPING_DIALOG(ReviewedVersions.since("5.0.00")),
    /** Workspace setting option. */
    WORKSPACE_SETTING(ReviewedVersions.since("5.0.00")),
    /** Open random pose setting option. */
    OPEN_RANDOM_POSE_SETTING(ReviewedVersions.since("5.3.03"));

    private final Set<String> supportedVersions;

    /** Whether a command constant already has a verified typed request contract behind it. */
    @CubismEditor
    public enum Availability {
        /** Evidence required option. */
        EVIDENCE_REQUIRED,
        /** Typed contract verified option. */
        TYPED_CONTRACT_VERIFIED
    }

    EditorParameterizedCommand(final Set<String> supportedVersions) {
        this.supportedVersions = Set.copyOf(supportedVersions);
    }

    /**
     * @return the host command identifier: the constant name lowercased and dot-separated,
     *     computed with {@code Locale.ROOT} so it does not shift with the default locale
     */
    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT).replace('_', '.');
    }

    /**
     * @return {@link Availability#TYPED_CONTRACT_VERIFIED} for the handful of commands that already
     *     have a verified request record behind them, and {@link Availability#EVIDENCE_REQUIRED}
     *     for every other constant — those are inventoried but not yet callable with a typed
     *     request
     */
    public Availability availability() {
        return switch (this) {
            case ADD_PARAMETER_FOR_ROTATION_DEFORMER,
                    AUTO_BLEND_4_CORNER,
                    AUTO_CREATE_DEFORMERS,
                    BLEND_SHAPE,
                    CHANGE_ALL_MESH_DRAW_ORDER,
                    CHANGE_MESH_DRAW_ORDER,
                    CONVERT_ID_MODEL,
                    CREATE_SCENE_FROM_SOUNDS,
                    CREATE_YURE,
                    DISPLAY_MULTI_PASTE_SHAPE_DIALOG,
                    EDIT_EXTENSION_INTERPOLATION,
                    EDIT_MULTIKEY,
                    EDIT_MULTIKEY_FOR_ARTPATH,
                    EDIT_REVERSE_ALL_KEYS,
                    EXPORT_MODEL_AS_PNG,
                    EXPORT_MODEL_AS_PSD,
                    EXTERNAL_APP_SETTING,
                    FADE_SETTING,
                    GENERATE_MESH_IN_MESH_EDITOR_MODE,
                    GENERATE_MESH_IN_MODELING_MODE,
                    GRID_SETTING,
                    INVERSION_OF_MOVEMENT,
                    LIPSYNC,
                    MODEL_SETTING,
                    MODELING_REFLECTION,
                    MODELING_STATISTICS,
                    NEW_ANIMATION,
                    OPEN_PARAMETER_BOOKMARK_SETTING,
                    OPEN_PARAMETER_GROUP_SETTING,
                    OPEN_PARAMETER_SETTING,
                    OPEN_PASTE_BLEND_SETTING_DIALOG,
                    PARAM_CONTROLLER_DISPLAY_SETTING_DIALOG,
                    REFLECT_FADE,
                    RESIZE_ARTMESH_WITH_SCALE,
                    RESIZE_MODEL_DOCUMENT,
                    SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG,
                    SHOW_VIEWER,
                    TEXTURE_ATLAS,
                    VALIDATE_DEFORMER_DIALOG,
                    VALIDATE_PARAMETER_MAPPING_DIALOG -> Availability.TYPED_CONTRACT_VERIFIED;
            default -> Availability.EVIDENCE_REQUIRED;
        };
    }

    /**
     * @param cubismVersion an exact Editor version string such as {@code "5.2.03"}; compared for
     *     equality, never parsed as a range
     * @return whether this command was observed on that version; a few constants are
     *     version-exclusive — for example {@code SHOW_LABEL_COPY_DIALOG} exists only on the
     *     5.3 line, where it renamed the 5.2-and-below {@code SHOW_SHOW_LABEL_COPY_DIALOG}
     */
    public boolean supports(final String cubismVersion) {
        return supportedVersions.contains(cubismVersion);
    }
}
