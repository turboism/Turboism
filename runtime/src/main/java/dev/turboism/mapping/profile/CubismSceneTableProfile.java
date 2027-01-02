package dev.turboism.mapping.profile;

import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import dev.turboism.mapping.verification.contract.StaticSelector;
import java.lang.reflect.Modifier;
import java.util.List;

/**
 * Preserves existing host contracts without expanding selector admission.
 *
 * <p>The obfuscated Scene palette owners and their single-letter members come from the
 * {@code scene-table} table, because those names are host facts. The table declares no
 * per-version override for them, so a newly reviewed release inherits the same names.</p>
 */
public final class CubismSceneTableProfile {
    private CubismSceneTableProfile() {}

    /** Controller class. */
    public static final String CONTROLLER_CLASS = "cubism.scene-palette.controller.class";
    /** Listener class. */
    public static final String LISTENER_CLASS = "cubism.scene-palette.listener.class";
    /** Modeling document class. */
    public static final String MODELING_DOCUMENT_CLASS = "cubism.scene-palette.modeling-document.class";
    /** Scene document class. */
    public static final String SCENE_DOCUMENT_CLASS = "cubism.scene-palette.document.class";
    /** Controller table data. */
    public static final String CONTROLLER_TABLE_DATA = "cubism.scene-palette.controller.table-data";
    /** Listener palette. */
    public static final String LISTENER_PALETTE = "cubism.scene-palette.listener.palette";
    /** Controller complete pack. */
    public static final String CONTROLLER_COMPLETE_PACK = "cubism.scene-palette.controller.complete-pack";
    /** Controller table. */
    public static final String CONTROLLER_TABLE = "cubism.scene-palette.controller.table";
    /** Controller selected row. */
    public static final String CONTROLLER_SELECTED_ROW = "cubism.scene-palette.controller.selected-row";
    /** Controller select row. */
    public static final String CONTROLLER_SELECT_ROW = "cubism.scene-palette.controller.select-row";
    /** Controller select row fallback. */
    public static final String CONTROLLER_SELECT_ROW_FALLBACK = "cubism.scene-palette.controller.select-row-fallback";
    /** Controller content. */
    public static final String CONTROLLER_CONTENT = "cubism.scene-palette.controller.content";
    /** Table swing. */
    public static final String TABLE_SWING = "cubism.scene-palette.table.swing";
    /** Content scene docs. */
    public static final String CONTENT_SCENE_DOCS = "cubism.scene-palette.content.scene-docs";
    /** Content file. */
    public static final String CONTENT_FILE = "cubism.scene-palette.content.file";
    /** Document scene source. */
    public static final String DOCUMENT_SCENE_SOURCE = "cubism.scene-palette.document.scene-source";
    /** Document open scene. */
    public static final String DOCUMENT_OPEN_SCENE = "cubism.scene-palette.document.open-scene";
    /** Document switch scene default. */
    public static final String DOCUMENT_SWITCH_SCENE_DEFAULT = "cubism.scene-palette.document.switch-scene-default";
    /** Source scene name. */
    public static final String SOURCE_SCENE_NAME = "cubism.scene-palette.source.scene-name";
    /** Source guid. */
    public static final String SOURCE_GUID = "cubism.scene-palette.source.guid";
    /** Source tag. */
    public static final String SOURCE_TAG = "cubism.scene-palette.source.tag";
    /** Source movie info. */
    public static final String SOURCE_MOVIE_INFO = "cubism.scene-palette.source.movie-info";
    /** Movie info display duration. */
    public static final String MOVIE_INFO_DISPLAY_DURATION = "cubism.scene-palette.movie-info.display-duration";
    /** Complete pack view context. */
    public static final String COMPLETE_PACK_VIEW_CONTEXT = "cubism.scene-palette.complete-pack.view-context";
    /** View context doc. */
    public static final String VIEW_CONTEXT_DOC = "cubism.scene-palette.view-context.doc";

    /** Optional host undo types used when attaching native Undo entries to authoritative scene reorders. */
    public static final String UNDOABLE_CLASS = "com.live2d.undo.ACUndoable";

    /** List undo class. */
    public static final String LIST_UNDO_CLASS = "com.live2d.undo.ListUndo";
    /** Simple undo class. */
    public static final String SIMPLE_UNDO_CLASS = "com.live2d.undo.SimpleUndo";
    /** Copyable class. */
    public static final String COPYABLE_CLASS = "com.live2d.core.ICopyable";
    /** C array list class. */
    public static final String C_ARRAY_LIST_CLASS = "com.live2d.type.CArrayList";

    private static final int PRIVATE_FINAL = Modifier.PRIVATE | Modifier.FINAL;
    private static final int PUBLIC_FINAL = Modifier.PUBLIC | Modifier.FINAL;
    private static final int PUBLIC_STATIC = Modifier.PUBLIC | Modifier.STATIC;
    private static final int STATIC = Modifier.STATIC;

    /** Reviewed table that states the obfuscated owners and members of the Scene palette. */
    private static final String TABLE = "scene-table";

    /** Opening token of a JVM method descriptor. */
    private static final String PARAMETERS_OPEN = "(";

    /** Closing token of a JVM method descriptor returning void. */
    private static final String RETURNS_VOID = ")V";

    /** Prefix of a JVM object type descriptor. */
    private static final String OBJECT_TYPE_PREFIX = "L";

    /** Suffix of a JVM object type descriptor. */
    private static final String OBJECT_TYPE_SUFFIX = ";";

    /** Trailing parameters of the Kotlin {@code switchScene$default} bridge: mask then marker. */
    private static final String SWITCH_SCENE_DEFAULT_TRAILER = "ILjava/lang/Object;";

    /** Non-obfuscated Scene document owner the palette opens scenes through. */
    private static final String SCENE_DOCUMENT_OWNER = "com/live2d/cubism/doc/animation/CSceneDocument";

    private static final String CONTROLLER_OWNER = shared("controllerOwner");
    private static final String LISTENER_OWNER = shared("listenerOwner");
    private static final String SWING_TABLE_OWNER = shared("swingTableOwner");
    private static final String SWITCH_CONTEXT_OWNER = shared("switchContextOwner");

    private static final String CONTROLLER_TABLE_DATA_MEMBER = shared("controllerTableDataField");
    private static final String CONTROLLER_COMPLETE_PACK_MEMBER = shared("controllerCompletePackMethod");
    private static final String CONTROLLER_SELECT_ROW_FALLBACK_MEMBER = shared("controllerSelectRowFallbackMethod");
    private static final String CONTROLLER_SELECT_ROW_MEMBER = shared("controllerSelectRowMethod");
    private static final String CONTROLLER_TABLE_MEMBER = shared("controllerTableMethod");
    private static final String CONTROLLER_SELECTED_ROW_MEMBER = shared("controllerSelectedRowMethod");
    private static final String CONTROLLER_CONTENT_MEMBER = shared("controllerContentMethod");
    private static final String LISTENER_PALETTE_MEMBER = shared("listenerPaletteField");

    /** Reviewed selectors. */
    public static final List<StaticSelector> REVIEWED_SELECTORS = List.of(
            StaticSelector.classSelector(CONTROLLER_CLASS, CONTROLLER_OWNER),
            StaticSelector.classSelector(LISTENER_CLASS, LISTENER_OWNER),
            StaticSelector.classSelector(MODELING_DOCUMENT_CLASS, "com/live2d/cubism/doc/modeling/CModelingDocument"),
            StaticSelector.classSelector(SCENE_DOCUMENT_CLASS, "com/live2d/cubism/doc/animation/CSceneDocument"),
            selector(
                    CONTROLLER_TABLE_DATA,
                    StaticSelector.Kind.FIELD,
                    CONTROLLER_OWNER,
                    CONTROLLER_TABLE_DATA_MEMBER,
                    "Ljava/util/ArrayList;",
                    PRIVATE_FINAL,
                    STATIC),
            selector(
                    LISTENER_PALETTE,
                    StaticSelector.Kind.FIELD,
                    LISTENER_OWNER,
                    LISTENER_PALETTE_MEMBER,
                    typeDescriptor(CONTROLLER_OWNER),
                    Modifier.FINAL,
                    STATIC),
            method(
                    CONTROLLER_COMPLETE_PACK,
                    CONTROLLER_OWNER,
                    CONTROLLER_COMPLETE_PACK_MEMBER,
                    "()Lcom/live2d/cubism/pack/CECompletePack;",
                    PUBLIC_FINAL),
            method(
                    CONTROLLER_TABLE,
                    CONTROLLER_OWNER,
                    CONTROLLER_TABLE_MEMBER,
                    "()Lcom/live2d/ui/control/CTable;",
                    PUBLIC_FINAL),
            method(CONTROLLER_SELECTED_ROW, CONTROLLER_OWNER, CONTROLLER_SELECTED_ROW_MEMBER, "()I", PUBLIC_FINAL),
            method(CONTROLLER_SELECT_ROW, CONTROLLER_OWNER, CONTROLLER_SELECT_ROW_MEMBER, "(I)V", PUBLIC_FINAL),
            method(
                    CONTROLLER_SELECT_ROW_FALLBACK,
                    CONTROLLER_OWNER,
                    CONTROLLER_SELECT_ROW_FALLBACK_MEMBER,
                    "(I)V",
                    PUBLIC_FINAL),
            method(
                    CONTROLLER_CONTENT,
                    CONTROLLER_OWNER,
                    CONTROLLER_CONTENT_MEMBER,
                    "()Lcom/live2d/cubism/doc/animation/CAnimationFileContent;",
                    PUBLIC_FINAL),
            method(
                    TABLE_SWING,
                    "com/live2d/ui/control/CTable",
                    "getJTable",
                    "()" + typeDescriptor(SWING_TABLE_OWNER),
                    PUBLIC_FINAL),
            method(
                    CONTENT_SCENE_DOCS,
                    "com/live2d/cubism/doc/animation/CAnimationFileContent",
                    "getSceneDocs",
                    "()Lcom/live2d/type/CArrayList;",
                    PUBLIC_FINAL),
            method(
                    CONTENT_FILE,
                    "com/live2d/cubism/doc/animation/CAnimationFileContent",
                    "getFile",
                    "()Ljava/io/File;",
                    Modifier.PUBLIC),
            method(
                    DOCUMENT_SCENE_SOURCE,
                    "com/live2d/cubism/doc/animation/CSceneDocument",
                    "getSceneSource",
                    "()Lcom/live2d/cubism/doc/animation/CSceneSource;",
                    PUBLIC_FINAL),
            method(
                    DOCUMENT_OPEN_SCENE,
                    "com/live2d/cubism/doc/animation/CSceneDocument",
                    "openScene",
                    "()V",
                    PUBLIC_FINAL),
            selector(
                    DOCUMENT_SWITCH_SCENE_DEFAULT,
                    StaticSelector.Kind.METHOD,
                    SCENE_DOCUMENT_OWNER,
                    "switchScene$default",
                    PARAMETERS_OPEN
                            + typeDescriptor(SCENE_DOCUMENT_OWNER)
                            + typeDescriptor(SWITCH_CONTEXT_OWNER)
                            + SWITCH_SCENE_DEFAULT_TRAILER
                            + RETURNS_VOID,
                    PUBLIC_STATIC,
                    0),
            method(
                    SOURCE_SCENE_NAME,
                    "com/live2d/cubism/doc/animation/CSceneSource",
                    "getSceneName",
                    "()Ljava/lang/String;",
                    PUBLIC_FINAL),
            method(
                    SOURCE_GUID,
                    "com/live2d/cubism/doc/animation/CSceneSource",
                    "getGuid",
                    "()Lcom/live2d/type/CSceneGuid;",
                    PUBLIC_FINAL),
            method(
                    SOURCE_TAG,
                    "com/live2d/cubism/doc/animation/CSceneSource",
                    "getTag",
                    "()Ljava/lang/String;",
                    PUBLIC_FINAL),
            method(
                    SOURCE_MOVIE_INFO,
                    "com/live2d/cubism/doc/animation/CSceneSource",
                    "getMovieInfo",
                    "()Lcom/live2d/cubism/doc/animation/movie/core/CMvMovieInfo;",
                    PUBLIC_FINAL),
            method(
                    MOVIE_INFO_DISPLAY_DURATION,
                    "com/live2d/cubism/doc/animation/movie/core/CMvMovieInfo",
                    "getDisplayDuration",
                    "()I",
                    PUBLIC_FINAL),
            method(
                    COMPLETE_PACK_VIEW_CONTEXT,
                    "com/live2d/cubism/pack/CECompletePack",
                    "getCurrentViewContext",
                    "()Lcom/live2d/cubism/view/context/CEViewContext;",
                    PUBLIC_FINAL),
            method(
                    VIEW_CONTEXT_DOC,
                    "com/live2d/cubism/view/context/CEViewContext",
                    "getDoc",
                    "()Lcom/live2d/cubism/doc/IDocument;",
                    Modifier.PUBLIC));

    /**
     * @param id the value id the table declares
     * @return the value the baseline reviewed row declares
     */
    private static String shared(final String id) {
        return ReviewedResourceTable.baselineValue(TABLE, id);
    }

    private static String typeDescriptor(final String internalName) {
        return OBJECT_TYPE_PREFIX + internalName + OBJECT_TYPE_SUFFIX;
    }

    private static StaticSelector method(
            final String alias,
            final String owner,
            final String name,
            final String descriptor,
            final int requiredAccess) {
        return selector(alias, StaticSelector.Kind.METHOD, owner, name, descriptor, requiredAccess, STATIC);
    }

    private static StaticSelector selector(
            final String alias,
            final StaticSelector.Kind kind,
            final String owner,
            final String name,
            final String descriptor,
            final int requiredAccess,
            final int forbiddenAccess) {
        return new StaticSelector(alias, alias, kind, owner, name, descriptor, requiredAccess, forbiddenAccess);
    }
}
