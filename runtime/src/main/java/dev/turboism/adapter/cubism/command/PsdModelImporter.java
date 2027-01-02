package dev.turboism.adapter.cubism.command;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;
import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbolValues;
import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.optionalHostSymbol;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.RollbackFailed;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorPsdImportOptions;
import dev.turboism.sdk.cubism.command.EditorPsdReimportOptions;
import dev.turboism.sdk.cubism.command.PsdBlendModePolicy;
import dev.turboism.ui.host.EdtDispatch;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Imports a PSD file directly into a new Cubism modeling document without triggering interactive
 * Swing modal dialogs (target-model picker or preview-resolution prompt).
 */
final class PsdModelImporter {

    private static final String PSD_DOCUMENT_CLASS = "com.live2d.graphics.psd.CPsdDocument";

    private static final String LAYERED_IMAGE_CLASS = "com.live2d.cubism.doc.resources.CLayeredImage";
    private static final String MODEL_SOURCE_CLASS = "com.live2d.cubism.doc.model.CModelSource";
    private static final String PSD_IMPORT_CLASS = "com.live2d.cubism.process.psd.CEPsdImport_Import";
    private static final String GROUP_UNDO_CLASS = "com.live2d.undo.GroupUndo";
    private static final String PROGRESS_CLASS = hostSymbol("progressClass");
    private static final String GET_TEXTURE_MANAGER_METHOD = hostSymbol("modelSource.getTextureManager");
    private static final String SET_PREVIEW_REDUCTION_RATIO_METHOD =
            hostSymbol("cTextureManager.setPreviewReductionRatio");
    private static final String OPEN_MODEL_DOCUMENT_METHOD = hostSymbol("cEAppCtrl.openModelDocument");
    private static final String GET_UPDATE_MANAGER_METHOD = hostSymbol("cEAppCtrl.getUpdateManager");
    private static final String UPDATE_PROJECT_METHOD = "updateProject";
    private static final String UPDATE_PART_METHOD = "updatePart";
    private static final String UPDATE_DEFORMER_METHOD = "updateDeformer";
    private static final String GET_WIDTH_METHOD = "getWidth";
    private static final String GET_HEIGHT_METHOD = "getHeight";
    private static final String OBFUSCATED_STATIC_INSTANCE_FIELD = hostSymbol("obfuscatedStaticInstanceField");
    private static final String OBFUSCATED_INVOKE_METHOD = hostSymbol("obfuscatedInvokeMethod");
    private static final String PSD_IMPORT_SINGLETON_FIELD_KEY = "psdImportSingletonField";
    private static final String PSD_IMPORT_FOUR_ARG_METHOD_KEY = "psdImportFourArgMethod";
    private static final String PSD_IMPORT_FIVE_ARG_METHOD_KEY = "psdImportFiveArgMethod";
    private static final String PSD_IMPORT_MODE_CLASS_KEY = "psdImportModeClass";
    private static final String PSD_IMPORT_MODE_FOLLOW_TARGET_FIELD_KEY = "psdImportModeFollowTargetField";
    private static final String PSD_IMPORT_MODE_FORCE_52_EARLIER_FIELD_KEY = "psdImportModeForce52EarlierField";
    private static final char EXTENSION_SEPARATOR = '.';

    private static final int FULL_RESOLUTION_MAX_EDGE = 2048;
    private static final int HALF_RESOLUTION_MAX_EDGE = 4096;
    private static final int QUARTER_RESOLUTION_MAX_EDGE = 8192;
    private static final int RATIO_FULL = 1;
    private static final int RATIO_HALF = 2;
    private static final int RATIO_QUARTER = 4;
    private static final int RATIO_EIGHTH = 8;

    private static final String MODEL_DOC_EDIT_MODE = "cubism.editor-model.modeling-document.edit-mode";
    private static final String MODEL_EDIT_MODE_BEGIN = "cubism.editor-model.edit-mode.begin";
    private static final String MODEL_EDIT_MODE_END = "cubism.editor-model.edit-mode.end";
    private static final String MODEL_EDIT_MODE_CURRENT_UNDO = "cubism.editor-model.edit-mode.current-undo";
    private static final String MODEL_UNDO_GROUP_UNDO = "cubism.editor-model.undo.group-undo";
    private static final String MODEL_DOC_MARK_DIRTY = "cubism.editor-model.modeling-document.mark-dirty";
    private static final String MODEL_SOURCE_UPDATE_INSTANCES = "cubism.editor-model.model-source.update-instances";
    private static final String MODEL_APP_COMPLETE_PACK = "cubism.editor-model.app-controller.complete-pack";
    private static final String MODEL_COMPLETE_PACK_UPDATE_PARAMETER =
            "cubism.editor-model.complete-pack.update-parameter";
    private static final String MODEL_COMPLETE_PACK_UPDATE_PART_PALETTE =
            "cubism.editor-model.complete-pack.update-part-palette";
    private static final String MODEL_COMPLETE_PACK_UPDATE_DEFORMER_PALETTE =
            "cubism.editor-model.complete-pack.update-deformer-palette";
    private static final String MODEL_COMPLETE_PACK_REPAINT_CANVAS = "cubism.editor-model.complete-pack.repaint-canvas";
    private static final String HISTORY_DOC_UNDO_MANAGER = "cubism.editor-history.document.undo-manager";
    private static final String HISTORY_MANAGER_POSITION = "cubism.editor-history.manager.position";

    /**
     * Kotlin {@code $default} bitmask for {@code IEditMode$b.a(IEditMode, boolean isCancel,
     * Function1 callback, int mask, Object marker)}: bit 0 ({@code 1}) defaults {@code isCancel} to
     * {@code false}, while bit 1 ({@code 2}) omits only the trailing {@code callback} parameter so
     * the caller's {@code isCancel} value is preserved.
     */
    private static final int CANVAS_END_EDIT_DEFAULT_OMIT_CALLBACK_MASK = 2;

    private static final String PSD_REIMPORT_UNDO_LABEL = "Import PSD";

    private PsdModelImporter() {}

    /**
     * Imports {@code psdFile} into a fresh Cubism modeling document using the host classloader of
     * {@code appCtrl}. Returns {@code false} when the host does not expose the non-interactive
     * PSD import types (for example synthetic unit-test hosts).
     */
    static boolean importIntoNewModel(final Object appCtrl, final File psdFile) throws Exception {
        return importIntoNewModel(appCtrl, psdFile, null);
    }

    /**
     * Reports whether the admitted Cubism Editor version supports {@code blendModePolicy} for
     * non-interactive PSD import.
     *
     * @param cubismVersion admitted Cubism version, or {@code null} when unspecified
     * @param blendModePolicy requested blend-mode compatibility policy
     * @return {@code true} if the policy is supported by the host version
     */
    static boolean supportsBlendModePolicy(final String cubismVersion, final PsdBlendModePolicy blendModePolicy) {
        Objects.requireNonNull(blendModePolicy, "blendModePolicy");
        if (blendModePolicy == PsdBlendModePolicy.FOLLOW_TARGET_VERSION) {
            return true;
        }
        return resolvePsdImportModeClassName(cubismVersion) != null
                && resolveOptionalHostSymbol(cubismVersion, PSD_IMPORT_FIVE_ARG_METHOD_KEY) != null
                && resolveOptionalHostSymbol(cubismVersion, PSD_IMPORT_MODE_FORCE_52_EARLIER_FIELD_KEY) != null;
    }

    /**
     * Imports {@code psdFile} into a fresh Cubism modeling document using the host classloader of
     * {@code appCtrl} and the admitted Cubism version. Returns {@code false} when the host does
     * not expose the non-interactive PSD import types.
     */
    static boolean importIntoNewModel(final Object appCtrl, final File psdFile, final String cubismVersion)
            throws Exception {
        return importIntoNewModel(
                appCtrl, psdFile, cubismVersion, PsdBlendModePolicy.FOLLOW_TARGET_VERSION, OptionalInt.empty());
    }

    /**
     * Imports {@code psdFile} into a fresh Cubism modeling document using the host classloader of
     * {@code appCtrl}, the admitted Cubism version, an explicit blend-mode policy, and an optional
     * preview reduction ratio override. Returns {@code false} when the host does not expose the
     * non-interactive PSD import types.
     *
     * @param appCtrl Cubism application controller instance
     * @param psdFile source PSD file
     * @param cubismVersion admitted Cubism version, or {@code null} when unspecified
     * @param blendModePolicy blend-mode compatibility policy
     * @param previewReductionRatio optional explicit preview reduction ratio ({@code 1}, {@code 2},
     *     {@code 4}, or {@code 8})
     * @return {@code true} if non-interactive PSD import completed, {@code false} if the host does
     *     not expose the required PSD import types
     */
    static boolean importIntoNewModel(
            final Object appCtrl,
            final File psdFile,
            final String cubismVersion,
            final PsdBlendModePolicy blendModePolicy,
            final OptionalInt previewReductionRatio)
            throws Exception {
        Objects.requireNonNull(appCtrl, "appCtrl");
        Objects.requireNonNull(psdFile, "psdFile");
        Objects.requireNonNull(blendModePolicy, "blendModePolicy");
        Objects.requireNonNull(previewReductionRatio, "previewReductionRatio");
        final PreparedNewModelPsd prepared = prepareNewModelImport(appCtrl, psdFile, previewReductionRatio);
        if (prepared == null) {
            return false;
        }
        commitNewModelImport(appCtrl, prepared, cubismVersion, blendModePolicy);
        return true;
    }

    /** Parses {@code psdFile} and computes its preview ratio off the Swing EDT, or returns {@code null}. */
    static PreparedNewModelPsd prepareNewModelImport(
            final Object appCtrl, final File psdFile, final OptionalInt previewReductionRatio) throws Exception {
        Objects.requireNonNull(appCtrl, "appCtrl");
        Objects.requireNonNull(psdFile, "psdFile");
        Objects.requireNonNull(previewReductionRatio, "previewReductionRatio");
        if (previewReductionRatio.isPresent()
                && !EditorPsdImportOptions.isValidPreviewReductionRatio(previewReductionRatio.getAsInt())) {
            throw new IllegalArgumentException("Invalid previewReductionRatio: " + previewReductionRatio.getAsInt());
        }
        final ClassLoader loader = appCtrl.getClass().getClassLoader();
        final Class<?> progressClass = loader == null ? null : loadOrNull(loader, PROGRESS_CLASS);
        final ParsedPsd parsed = progressClass == null ? null : parseLayeredImage(appCtrl, psdFile);
        if (parsed == null) {
            return null;
        }
        final int ratio = previewReductionRatio.isPresent()
                ? previewReductionRatio.getAsInt()
                : recommendedPreviewRatio(parsed.layeredImage());
        return new PreparedNewModelPsd(parsed, progressClass, ratio);
    }

    /** Commits a pre-parsed {@link PreparedNewModelPsd} into a new modeling document on the Swing EDT. */
    static void commitNewModelImport(
            final Object appCtrl,
            final PreparedNewModelPsd prepared,
            final String cubismVersion,
            final PsdBlendModePolicy blendModePolicy)
            throws Exception {
        Objects.requireNonNull(appCtrl, "appCtrl");
        Objects.requireNonNull(prepared, "prepared");
        Objects.requireNonNull(blendModePolicy, "blendModePolicy");
        final ParsedPsd parsed = prepared.parsed();
        final File psdFile = parsed.psdFile();
        final Object modelSource = newModelSource(parsed.modelSourceClass(), stripExtension(psdFile.getName()));
        final Object textureManager = HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(parsed.modelSourceClass(), GET_TEXTURE_MANAGER_METHOD), modelSource);
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(textureManager.getClass(), SET_PREVIEW_REDUCTION_RATIO_METHOD, int.class),
                textureManager,
                prepared.previewReductionRatio());
        final Object importer = HostHandleBinder.publicField(
                        parsed.psdImportClass(), resolvePsdImportSingletonFieldName(cubismVersion))
                .get(null);
        final Object groupUndo =
                HostHandleBinder.newInstance(HostHandleBinder.declaredConstructorMember(parsed.groupUndoClass()));
        invokePsdImport(
                parsed.psdImportClass(),
                importer,
                parsed.modelSourceClass(),
                modelSource,
                psdFile,
                parsed.layeredImageClass(),
                parsed.layeredImage(),
                parsed.groupUndoClass(),
                groupUndo,
                parsed.loader(),
                cubismVersion,
                blendModePolicy);
        final Method openModelDocument = HostHandleBinder.publicMethod(
                appCtrl.getClass(),
                OPEN_MODEL_DOCUMENT_METHOD,
                String.class,
                parsed.modelSourceClass(),
                File.class,
                boolean.class,
                prepared.progressClass());
        HostHandleBinder.invokeMethod(openModelDocument, appCtrl, psdFile.getName(), modelSource, null, true, null);
        refreshEditorPalettes(appCtrl);
    }

    record PreparedNewModelPsd(ParsedPsd parsed, Class<?> progressClass, int previewReductionRatio) {}

    /**
     * Imports {@code psdFile} as a new layered image into an existing active {@code modelSource}
     * inside the caller's undoable {@code groupUndo} boundary without opening a second modeling
     * document, then refreshes editor palettes. Returns {@code false} when the host does not
     * expose the non-interactive PSD import types.
     */
    static boolean importIntoExistingModel(
            final Object appCtrl, final Object modelSource, final Object groupUndo, final File psdFile)
            throws Exception {
        return importIntoExistingModel(appCtrl, modelSource, groupUndo, psdFile, null);
    }

    static boolean importIntoExistingModel(
            final Object appCtrl,
            final Object modelSource,
            final Object groupUndo,
            final File psdFile,
            final String cubismVersion)
            throws Exception {
        Objects.requireNonNull(appCtrl, "appCtrl");
        Objects.requireNonNull(modelSource, "modelSource");
        Objects.requireNonNull(groupUndo, "groupUndo");
        Objects.requireNonNull(psdFile, "psdFile");
        final ParsedPsd parsed = parseLayeredImage(appCtrl, psdFile);
        if (parsed == null) {
            return false;
        }
        applyParsedLayeredImage(appCtrl, modelSource, groupUndo, parsed, cubismVersion);
        return true;
    }

    /**
     * Parses {@code psdFile} into a native {@code CPsdDocument} and constructs its
     * {@code CLayeredImage} on the calling worker thread (off the Swing EDT). Returns {@code null}
     * when the host does not expose the non-interactive PSD import types.
     */
    static ParsedPsd parseLayeredImage(final Object appCtrl, final File psdFile) throws Exception {
        Objects.requireNonNull(appCtrl, "appCtrl");
        Objects.requireNonNull(psdFile, "psdFile");
        final ClassLoader loader = appCtrl.getClass().getClassLoader();
        if (loader == null) {
            return null;
        }
        final Class<?> psdDocClass = loadOrNull(loader, PSD_DOCUMENT_CLASS);
        final Class<?> layeredImageClass = loadOrNull(loader, LAYERED_IMAGE_CLASS);
        final Class<?> modelSourceClass = loadOrNull(loader, MODEL_SOURCE_CLASS);
        final Class<?> psdImportClass = loadOrNull(loader, PSD_IMPORT_CLASS);
        final Class<?> groupUndoClass = loadOrNull(loader, GROUP_UNDO_CLASS);
        if (psdDocClass == null
                || layeredImageClass == null
                || modelSourceClass == null
                || psdImportClass == null
                || groupUndoClass == null) {
            return null;
        }

        final Object psdDoc = loadPsdDocument(psdDocClass, psdFile);
        final Constructor<?> layeredCtor =
                HostHandleBinder.publicConstructor(layeredImageClass, psdDocClass, File.class, String.class);
        final Object layeredImage = HostHandleBinder.newInstance(layeredCtor, psdDoc, psdFile, psdFile.getName());
        return new ParsedPsd(
                loader, modelSourceClass, layeredImageClass, psdImportClass, groupUndoClass, psdFile, layeredImage);
    }

    /**
     * Applies a pre-parsed {@link ParsedPsd} into an existing active {@code modelSource} inside the
     * caller's undoable {@code groupUndo} boundary on the Swing EDT, then refreshes editor palettes.
     */
    static void applyParsedLayeredImage(
            final Object appCtrl, final Object modelSource, final Object groupUndo, final ParsedPsd parsed)
            throws Exception {
        applyParsedLayeredImage(appCtrl, modelSource, groupUndo, parsed, null);
    }

    static void applyParsedLayeredImage(
            final Object appCtrl,
            final Object modelSource,
            final Object groupUndo,
            final ParsedPsd parsed,
            final String cubismVersion)
            throws Exception {
        applyParsedLayeredImage(
                appCtrl, modelSource, groupUndo, parsed, cubismVersion, PsdBlendModePolicy.FOLLOW_TARGET_VERSION);
    }

    static void applyParsedLayeredImage(
            final Object appCtrl,
            final Object modelSource,
            final Object groupUndo,
            final ParsedPsd parsed,
            final String cubismVersion,
            final PsdBlendModePolicy blendModePolicy)
            throws Exception {
        Objects.requireNonNull(appCtrl, "appCtrl");
        Objects.requireNonNull(modelSource, "modelSource");
        Objects.requireNonNull(groupUndo, "groupUndo");
        Objects.requireNonNull(parsed, "parsed");
        Objects.requireNonNull(blendModePolicy, "blendModePolicy");
        final Object importer = HostHandleBinder.publicField(
                        parsed.psdImportClass(), resolvePsdImportSingletonFieldName(cubismVersion))
                .get(null);
        invokePsdImport(
                parsed.psdImportClass(),
                importer,
                parsed.modelSourceClass(),
                modelSource,
                parsed.psdFile(),
                parsed.layeredImageClass(),
                parsed.layeredImage(),
                parsed.groupUndoClass(),
                groupUndo,
                parsed.loader(),
                cubismVersion,
                blendModePolicy);
        refreshEditorPalettes(appCtrl);
    }

    record ParsedPsd(
            ClassLoader loader,
            Class<?> modelSourceClass,
            Class<?> layeredImageClass,
            Class<?> psdImportClass,
            Class<?> groupUndoClass,
            File psdFile,
            Object layeredImage) {}

    private static Object loadPsdDocument(final Class<?> psdDocClass, final File psdFile) throws Exception {
        final Field companionField = HostHandleBinder.publicField(psdDocClass, OBFUSCATED_STATIC_INSTANCE_FIELD);
        final Object companion = companionField.get(null);
        final Method loader = HostHandleBinder.publicMethod(
                companion.getClass(), OBFUSCATED_INVOKE_METHOD, File.class, boolean.class, boolean.class);
        return HostHandleBinder.invokeMethod(loader, companion, psdFile, false, false);
    }

    private static Object newModelSource(final Class<?> modelSourceClass, final String name) throws Exception {
        for (Constructor<?> ctor : modelSourceClass.getConstructors()) {
            final Class<?>[] params = ctor.getParameterTypes();
            if (params.length == 2 && params[0] == String.class && params[1] == boolean.class) {
                return HostHandleBinder.newInstance(ctor, name, false);
            }
        }
        return HostHandleBinder.newInstance(HostHandleBinder.publicConstructor(modelSourceClass, String.class), name);
    }

    private static void invokePsdImport(
            final Class<?> psdImportClass,
            final Object importer,
            final Class<?> modelSourceClass,
            final Object modelSource,
            final File psdFile,
            final Class<?> layeredImageClass,
            final Object layeredImage,
            final Class<?> groupUndoClass,
            final Object groupUndo,
            final ClassLoader loader,
            final String cubismVersion,
            final PsdBlendModePolicy blendModePolicy)
            throws Exception {
        final String modeClassName = resolvePsdImportModeClassName(cubismVersion);
        final Class<?> modeClass = modeClassName == null ? null : loadOrNull(loader, modeClassName);
        final String fiveArgMethodName = resolveOptionalHostSymbol(cubismVersion, PSD_IMPORT_FIVE_ARG_METHOD_KEY);
        final String modeFieldKey = blendModePolicy == PsdBlendModePolicy.FORCE_5_2_EARLIER
                ? PSD_IMPORT_MODE_FORCE_52_EARLIER_FIELD_KEY
                : PSD_IMPORT_MODE_FOLLOW_TARGET_FIELD_KEY;
        final String modeFieldName = resolveOptionalHostSymbol(cubismVersion, modeFieldKey);
        if (modeClass != null && fiveArgMethodName != null && modeFieldName != null) {
            try {
                final Method fiveArg = HostHandleBinder.publicMethod(
                        psdImportClass,
                        fiveArgMethodName,
                        modelSourceClass,
                        File.class,
                        layeredImageClass,
                        modeClass,
                        groupUndoClass);
                final Object modeValue =
                        HostHandleBinder.publicField(modeClass, modeFieldName).get(null);
                HostHandleBinder.invokeMethod(
                        fiveArg, importer, modelSource, psdFile, layeredImage, modeValue, groupUndo);
                return;
            } catch (NoSuchMethodException ignored) {
                if (blendModePolicy == PsdBlendModePolicy.FORCE_5_2_EARLIER) {
                    throw new IllegalStateException(
                            "Host does not expose 5-argument PSD import required for " + blendModePolicy, ignored);
                }
                // Fall back to the 4-argument 5.0..5.3.00 signature for default policy.
            }
        } else if (blendModePolicy == PsdBlendModePolicy.FORCE_5_2_EARLIER) {
            throw new IllegalStateException(
                    "Host version " + cubismVersion + " does not support PSD blend-mode policy " + blendModePolicy);
        }
        final String fourArgMethodName = resolvePsdImportFourArgMethodName(cubismVersion);
        final Method fourArg = HostHandleBinder.publicMethod(
                psdImportClass, fourArgMethodName, modelSourceClass, File.class, layeredImageClass, groupUndoClass);
        HostHandleBinder.invokeMethod(fourArg, importer, modelSource, psdFile, layeredImage, groupUndo);
    }

    static String resolvePsdImportModeClassName(final String cubismVersion) {
        return resolveOptionalHostSymbol(cubismVersion, PSD_IMPORT_MODE_CLASS_KEY);
    }

    private static String resolvePsdImportSingletonFieldName(final String cubismVersion) {
        if (cubismVersion != null && !cubismVersion.isBlank()) {
            return hostSymbol(cubismVersion, PSD_IMPORT_SINGLETON_FIELD_KEY);
        }
        return hostSymbol(PSD_IMPORT_SINGLETON_FIELD_KEY);
    }

    private static String resolvePsdImportFourArgMethodName(final String cubismVersion) {
        final String exact = resolveOptionalHostSymbol(cubismVersion, PSD_IMPORT_FOUR_ARG_METHOD_KEY);
        if (exact != null) {
            return exact;
        }
        final Set<String> candidates = hostSymbolValues(PSD_IMPORT_FOUR_ARG_METHOD_KEY);
        if (candidates.isEmpty()) {
            throw new IllegalStateException("Missing host symbol " + PSD_IMPORT_FOUR_ARG_METHOD_KEY);
        }
        return candidates.iterator().next();
    }

    private static String resolveOptionalHostSymbol(final String cubismVersion, final String key) {
        if (cubismVersion != null && !cubismVersion.isBlank()) {
            return optionalHostSymbol(cubismVersion, key).orElse(null);
        }
        final Set<String> candidates = hostSymbolValues(key);
        return candidates.isEmpty() ? null : candidates.iterator().next();
    }

    static void refreshEditorPalettes(final Object appCtrl) {
        try {
            final Object updateManager = HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(appCtrl.getClass(), GET_UPDATE_MANAGER_METHOD), appCtrl);
            if (updateManager == null) return;
            invokeIfPresent(updateManager, UPDATE_PROJECT_METHOD);
            invokeBooleanIfPresent(updateManager, UPDATE_PART_METHOD, false);
            invokeBooleanIfPresent(updateManager, UPDATE_DEFORMER_METHOD, false);
        } catch (Exception ignored) {
            // Best-effort UI refresh after the document is already open.
        }
    }

    private static void invokeIfPresent(final Object target, final String methodName) {
        try {
            HostHandleBinder.invokeMethod(HostHandleBinder.publicMethod(target.getClass(), methodName), target);
        } catch (Exception ignored) {
            // Optional palette refresh method may be absent on older Cubism builds.
        }
    }

    private static void invokeBooleanIfPresent(final Object target, final String methodName, final boolean arg) {
        try {
            HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(target.getClass(), methodName, boolean.class), target, arg);
        } catch (Exception ignored) {
            // Optional palette refresh method may be absent on older Cubism builds.
        }
    }

    private static int recommendedPreviewRatio(final Object layeredImage) {
        int maxEdge = 0;
        try {
            final Object width = HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(layeredImage.getClass(), GET_WIDTH_METHOD), layeredImage);
            final Object height = HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(layeredImage.getClass(), GET_HEIGHT_METHOD), layeredImage);
            if (width instanceof Number w && height instanceof Number h) {
                maxEdge = Math.max(w.intValue(), h.intValue());
            }
        } catch (Exception ignored) {
            return RATIO_QUARTER;
        }
        if (maxEdge <= FULL_RESOLUTION_MAX_EDGE) return RATIO_FULL;
        if (maxEdge <= HALF_RESOLUTION_MAX_EDGE) return RATIO_HALF;
        if (maxEdge <= QUARTER_RESOLUTION_MAX_EDGE) return RATIO_QUARTER;
        return RATIO_EIGHTH;
    }

    private static String stripExtension(final String fileName) {
        final int dot = fileName.lastIndexOf(EXTENSION_SEPARATOR);
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    private static Class<?> loadOrNull(final ClassLoader loader, final String name) {
        try {
            return HostClassCache.load(loader, name, false);
        } catch (ClassNotFoundException ignored) {
            return null;
        }
    }

    static EditorCommandResult reimportPsd(
            final VerifiedTypedEditorCommandOperations ops, final ResolvedEditorFileCommand command) {
        if (!(command.options().orElse(null) instanceof EditorPsdReimportOptions options)) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, command.commandId());
        }
        final Path fileName = command.file().getFileName();
        final String lowerFileName = fileName == null ? "" : fileName.toString().toLowerCase(Locale.ROOT);
        if (!lowerFileName.endsWith(".psd")
                || !EditorFileUsePointGuard.admit(command).allowed()) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, command.commandId());
        }
        if (!ops.resolver.hasAlias(ops.appInstanceAlias)
                || !ops.resolver.hasAlias(Aliases.CANVAS_CURRENT_VIEW_CONTEXT)
                || !ops.resolver.hasAlias(Aliases.CANVAS_MODELING_VIEW)
                || !ops.resolver.hasAlias(Aliases.CANVAS_MODELING_DOC)
                || !ops.resolver.hasAlias(Aliases.CANVAS_MODEL_SOURCE)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
        }

        // Short EDT pre-check to resolve the active modeling document and model source.
        final ReimportContext context = EdtDispatch.call("Cubism PSD re-import context pre-check", () -> {
            final VerifiedCommandSupport currentSupport = ops.requireSupport();
            currentSupport.requireResolvable(
                    ops.appInstanceAlias,
                    Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                    Aliases.CANVAS_MODELING_VIEW,
                    Aliases.CANVAS_MODELING_DOC,
                    Aliases.CANVAS_MODEL_SOURCE);
            final Object app = currentSupport.appInstance();
            if (app == null) {
                return ReimportContext.failed(
                        new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, command.commandId()));
            }
            final Object viewContext =
                    ops.callSites(ops.resolver).canvasCurrentViewContext().invoke(app);
            final Object document = currentSupport.modelingDocument(viewContext);
            if (document == null) {
                return ReimportContext.failed(
                        new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, command.commandId()));
            }
            final Object modelSource =
                    ops.callSites(ops.resolver).canvasModelSource().invoke(document);
            if (modelSource == null) {
                return ReimportContext.failed(
                        new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, command.commandId()));
            }
            return ReimportContext.ready(app, document, modelSource, ops.resolveCanonicalPsdModelIdentity());
        });
        if (context.failure() != null) {
            return context.failure();
        }
        return switch (options.mode()) {
            case REPLACE_RAW_IMAGES ->
                ops.reimportPsdReplace(
                        command,
                        options,
                        context.app(),
                        context.document(),
                        context.modelSource(),
                        context.modelIdentity());
            case ADD_AS_NEW_LAYERED_IMAGE ->
                reimportPsdAddLayeredImage(
                        ops,
                        command,
                        options.blendModePolicy(),
                        context.app(),
                        context.document(),
                        context.modelSource());
        };
    }

    private static EditorCommandResult reimportPsdAddLayeredImage(
            final VerifiedTypedEditorCommandOperations ops,
            final ResolvedEditorFileCommand command,
            final PsdBlendModePolicy blendModePolicy,
            final Object app,
            final Object document,
            final Object modelSource) {
        final VerifiedMemberResolver editorModelResolver = ops.editorModelResolver;
        final VerifiedMemberResolver resolver = ops.resolver;
        final boolean useEditorModelTx = editorModelResolver != null
                && (editorModelResolver.hasAlias(MODEL_DOC_EDIT_MODE)
                        || editorModelResolver.hasAlias(Aliases.CANVAS_EDIT_MODE))
                && editorModelResolver.hasAlias(Aliases.CANVAS_IS_EDITING)
                && editorModelResolver.hasAlias(MODEL_EDIT_MODE_BEGIN)
                && editorModelResolver.hasAlias(MODEL_EDIT_MODE_END)
                && editorModelResolver.hasAlias(MODEL_EDIT_MODE_CURRENT_UNDO)
                && editorModelResolver.hasAlias(MODEL_UNDO_GROUP_UNDO)
                && editorModelResolver.hasAlias(MODEL_DOC_MARK_DIRTY);
        final boolean useCanvasTx = resolver.hasAlias(Aliases.CANVAS_EDIT_MODE)
                && resolver.hasAlias(Aliases.CANVAS_IS_EDITING)
                && resolver.hasAlias(Aliases.CANVAS_BEGIN_EDIT)
                && resolver.hasAlias(Aliases.CANVAS_END_EDIT_DEFAULT)
                && resolver.hasAlias(Aliases.CANVAS_GROUP_UNDO)
                && resolver.hasAlias(Aliases.CANVAS_MARK_DIRTY);
        if (!useEditorModelTx && !useCanvasTx) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
        }
        final VerifiedMemberResolver txResolver = useEditorModelTx ? editorModelResolver : resolver;
        if (!supportsBlendModePolicy(txResolver.admittedCubismVersion(), blendModePolicy)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
        }
        final String editModeAlias = useEditorModelTx
                ? (editorModelResolver.hasAlias(MODEL_DOC_EDIT_MODE) ? MODEL_DOC_EDIT_MODE : Aliases.CANVAS_EDIT_MODE)
                : Aliases.CANVAS_EDIT_MODE;

        // Phase 1: short EDT pre-check verifying the document is still active and idle before parsing.
        final EditorCommandResult preCheckFailure = EdtDispatch.call(
                "Cubism PSD re-import edit-state pre-check",
                () -> verifyAddLayeredImageStateOnEdt(
                        ops, txResolver, editModeAlias, app, document, modelSource, command.commandId()));
        if (preCheckFailure != null) {
            return preCheckFailure;
        }

        // Phase 2: off-EDT CPsdDocument parsing and CLayeredImage construction on the worker thread.
        final ParsedPsd parsed;
        try {
            parsed = parseLayeredImage(app, command.file().toFile());
        } catch (Exception failure) {
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, command.commandId());
        }
        if (parsed == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
        }

        // Phase 3: short EDT re-verification, GroupUndo transaction, native import, dirty mark, and palette refresh.
        return EdtDispatch.call("Cubism PSD re-import add layered image", () -> {
            final EditorCommandResult postParseFailure = verifyAddLayeredImageStateOnEdt(
                    ops, txResolver, editModeAlias, app, document, modelSource, command.commandId());
            if (postParseFailure != null) {
                return postParseFailure;
            }
            final Object editMode = (MODEL_DOC_EDIT_MODE.equals(editModeAlias)
                            ? ops.callSites(txResolver).modelingDocumentEditMode()
                            : ops.callSites(txResolver).canvasEditMode())
                    .invoke(document);
            final UndoPositionReader undoPosReader = resolveUndoPositionReader(ops, useEditorModelTx);
            final Integer undoPosBefore = undoPosReader == null ? null : undoPosReader.read(document, editMode);
            final Object groupUndo = useEditorModelTx
                    ? ops.callSites(editorModelResolver).editModeBegin().invoke(editMode, PSD_REIMPORT_UNDO_LABEL)
                    : ops.callSites(resolver).canvasBeginEdit().invoke(editMode, PSD_REIMPORT_UNDO_LABEL);
            if (groupUndo == null) {
                return new EditorCommandResult(EditorCommandResult.Status.FAILED, command.commandId());
            }
            boolean completed = false;
            Throwable operationFailure = null;
            try {
                applyParsedLayeredImage(
                        app, modelSource, groupUndo, parsed, txResolver.admittedCubismVersion(), blendModePolicy);
                completed = true;
            } catch (Exception | Error failure) {
                // @containment-exempt: fatal Error prioritized and rethrown after rollback via
                // FatalErrors.mergeForCleanup
                operationFailure = failure;
            }
            if (!completed) {
                rollbackAddLayeredImageEdit(
                        ops,
                        useEditorModelTx,
                        txResolver,
                        undoPosReader,
                        app,
                        document,
                        modelSource,
                        editMode,
                        groupUndo,
                        undoPosBefore,
                        operationFailure);
                return new EditorCommandResult(EditorCommandResult.Status.FAILED, command.commandId());
            }
            try {
                closeAddLayeredImageEdit(ops, useEditorModelTx, editMode, false);
            } catch (RuntimeException | Error endFailure) {
                // @containment-exempt: fatal Error prioritized and rethrown after rollback via
                // FatalErrors.mergeForCleanup
                rollbackAddLayeredImageEdit(
                        ops,
                        useEditorModelTx,
                        txResolver,
                        undoPosReader,
                        app,
                        document,
                        modelSource,
                        editMode,
                        groupUndo,
                        undoPosBefore,
                        endFailure);
                return new EditorCommandResult(EditorCommandResult.Status.FAILED, command.commandId());
            }
            if (useEditorModelTx) {
                ops.callSites(editorModelResolver).modelingDocumentMarkDirty().invoke(document);
            } else {
                ops.callSites(resolver).canvasMarkDirty().invoke(document);
            }
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId());
        });
    }

    private static UndoPositionReader resolveUndoPositionReader(
            final VerifiedTypedEditorCommandOperations ops, final boolean useEditorModelTx) {
        if (ops.editorModelResolver != null
                && ops.editorModelResolver.hasAlias(HISTORY_DOC_UNDO_MANAGER)
                && ops.editorModelResolver.hasAlias(HISTORY_MANAGER_POSITION)) {
            return (document, editMode) -> {
                final Object undoManager = ops.callSites(ops.editorModelResolver)
                        .editorHistoryDocumentUndoManager()
                        .invoke(document);
                return (Integer) ops.callSites(ops.editorModelResolver)
                        .editorHistoryManagerPosition()
                        .invoke(undoManager);
            };
        }
        if (ops.resolver.hasAlias(Aliases.CANVAS_UNDO_MANAGER) && ops.resolver.hasAlias(Aliases.CANVAS_UNDO_POS)) {
            return (document, editMode) -> {
                final Object undoManager =
                        ops.callSites(ops.resolver).canvasUndoManager().invoke(editMode);
                return (Integer) ops.callSites(ops.resolver).canvasUndoPos().invoke(undoManager);
            };
        }
        if (useEditorModelTx
                && ops.editorModelResolver != null
                && ops.editorModelResolver.hasAlias(Aliases.CANVAS_UNDO_MANAGER)
                && ops.editorModelResolver.hasAlias(Aliases.CANVAS_UNDO_POS)) {
            return (document, editMode) -> {
                final Object undoManager = ops.callSites(ops.editorModelResolver)
                        .canvasUndoManager()
                        .invoke(editMode);
                return (Integer)
                        ops.callSites(ops.editorModelResolver).canvasUndoPos().invoke(undoManager);
            };
        }
        return null;
    }

    @FunctionalInterface
    private interface UndoPositionReader {
        int read(Object document, Object editMode);
    }

    private static void closeAddLayeredImageEdit(
            final VerifiedTypedEditorCommandOperations ops,
            final boolean useEditorModelTx,
            final Object editMode,
            final boolean cancel) {
        if (useEditorModelTx) {
            ops.callSites(ops.editorModelResolver).editModeEnd().invoke(editMode, Boolean.valueOf(cancel), null);
        } else {
            ops.callSites(ops.resolver)
                    .canvasEndEditDefaultStatic()
                    .invokeStatic(
                            editMode, Boolean.valueOf(cancel), null, CANVAS_END_EDIT_DEFAULT_OMIT_CALLBACK_MASK, null);
        }
    }

    private static boolean confirmAddLayeredImageBracketOwnership(
            final VerifiedTypedEditorCommandOperations ops,
            final boolean useEditorModelTx,
            final VerifiedMemberResolver txResolver,
            final Object editMode,
            final Object expectedGroupUndo) {
        final Object editing = ops.callSites(txResolver).canvasIsEditing().invoke(editMode);
        if (!Boolean.TRUE.equals(editing)) {
            return false;
        }
        if (useEditorModelTx) {
            final Object currentUndo =
                    ops.callSites(ops.editorModelResolver).editModeCurrentUndo().invoke(editMode);
            return currentUndo == expectedGroupUndo;
        }
        if (ops.resolver.hasAlias(MODEL_EDIT_MODE_CURRENT_UNDO)) {
            final Object currentUndo =
                    ops.callSites(ops.resolver).editModeCurrentUndo().invoke(editMode);
            return currentUndo == expectedGroupUndo;
        }
        return true;
    }

    private static void resyncAndRefreshAfterRollback(
            final VerifiedTypedEditorCommandOperations ops, final Object app, final Object modelSource) {
        final VerifiedMemberResolver editorModelResolver = ops.editorModelResolver;
        if (editorModelResolver != null) {
            if (editorModelResolver.hasAlias(MODEL_SOURCE_UPDATE_INSTANCES)) {
                ops.callSites(editorModelResolver).modelSourceUpdateInstances().invoke(modelSource);
            }
            if (editorModelResolver.hasAlias(MODEL_APP_COMPLETE_PACK)) {
                final Object completePack = ops.callSites(editorModelResolver)
                        .appControllerCompletePack()
                        .invoke(app);
                if (completePack != null) {
                    if (editorModelResolver.hasAlias(MODEL_COMPLETE_PACK_UPDATE_PARAMETER)) {
                        ops.callSites(editorModelResolver)
                                .completePackUpdateParameter()
                                .invoke(completePack, Boolean.TRUE);
                    }
                    if (editorModelResolver.hasAlias(MODEL_COMPLETE_PACK_UPDATE_PART_PALETTE)) {
                        ops.callSites(editorModelResolver)
                                .completePackUpdatePartPalette()
                                .invoke(completePack, Boolean.TRUE);
                    }
                    if (editorModelResolver.hasAlias(MODEL_COMPLETE_PACK_UPDATE_DEFORMER_PALETTE)) {
                        ops.callSites(editorModelResolver)
                                .completePackUpdateDeformerPalette()
                                .invoke(completePack, Boolean.TRUE);
                    }
                    if (editorModelResolver.hasAlias(MODEL_COMPLETE_PACK_REPAINT_CANVAS)) {
                        ops.callSites(editorModelResolver)
                                .completePackRepaintCanvas()
                                .invoke(completePack, Boolean.TRUE);
                    }
                }
            }
        } else if (ops.resolver.hasAlias(Aliases.GRID_UPDATE_MANAGER)
                && ops.resolver.hasAlias(Aliases.GRID_REPAINT_DEFAULT)) {
            final Object updateManager =
                    ops.callSites(ops.resolver).gridUpdateManager().invoke(app);
            if (updateManager != null) {
                ops.callSites(ops.resolver).gridRepaintDefaultStatic().invokeStatic(updateManager, null, 1, null);
            }
        }
        refreshEditorPalettes(app);
    }

    private static void rollbackAddLayeredImageEdit(
            final VerifiedTypedEditorCommandOperations ops,
            final boolean useEditorModelTx,
            final VerifiedMemberResolver txResolver,
            final UndoPositionReader undoPosReader,
            final Object app,
            final Object document,
            final Object modelSource,
            final Object editMode,
            final Object groupUndo,
            final Integer undoPosBefore,
            final Throwable operationFailure) {
        Throwable cleanupFailure = null;
        boolean bracketOwned = false;
        try {
            bracketOwned =
                    confirmAddLayeredImageBracketOwnership(ops, useEditorModelTx, txResolver, editMode, groupUndo);
        } catch (RuntimeException | Error ownershipFailure) {
            // @containment-exempt: ownership check failure merged with fatal prioritized via
            // FatalErrors.mergeForCleanup
            cleanupFailure = FatalErrors.mergeForCleanup(cleanupFailure, ownershipFailure);
        }

        boolean editingClosed = false;
        boolean undoPosRestored = true;
        if (bracketOwned) {
            try {
                if (useEditorModelTx) {
                    ops.callSites(ops.editorModelResolver).undoGroupUndo().invoke(groupUndo);
                } else {
                    ops.callSites(ops.resolver).canvasGroupUndo().invoke(groupUndo);
                }
            } catch (RuntimeException | Error undoFailure) {
                // @containment-exempt: best-effort undo failure merged with fatal prioritized via
                // FatalErrors.mergeForCleanup
                cleanupFailure = FatalErrors.mergeForCleanup(cleanupFailure, undoFailure);
            }
            try {
                closeAddLayeredImageEdit(ops, useEditorModelTx, editMode, true);
            } catch (RuntimeException | Error endFailure) {
                // @containment-exempt: best-effort endEdit failure merged with fatal prioritized via
                // FatalErrors.mergeForCleanup
                cleanupFailure = FatalErrors.mergeForCleanup(cleanupFailure, endFailure);
            }
            try {
                final Object editingAfter =
                        ops.callSites(txResolver).canvasIsEditing().invoke(editMode);
                editingClosed = Boolean.FALSE.equals(editingAfter);
                if (undoPosReader != null && undoPosBefore != null) {
                    undoPosRestored = undoPosReader.read(document, editMode) == undoPosBefore;
                }
            } catch (RuntimeException | Error readbackFailure) {
                // @containment-exempt: readback failure merged with fatal prioritized via FatalErrors.mergeForCleanup
                cleanupFailure = FatalErrors.mergeForCleanup(cleanupFailure, readbackFailure);
            }
            if (editingClosed) {
                try {
                    resyncAndRefreshAfterRollback(ops, app, modelSource);
                } catch (RuntimeException | Error refreshFailure) {
                    // @containment-exempt: post-rollback resync/refresh failure merged with fatal prioritized via
                    // FatalErrors.mergeForCleanup
                    cleanupFailure = FatalErrors.mergeForCleanup(cleanupFailure, refreshFailure);
                }
            }
        }
        final Throwable prioritized = FatalErrors.mergeForCleanup(cleanupFailure, operationFailure);
        if (FatalErrors.isFatal(prioritized) || prioritized instanceof Error) {
            throw FatalErrors.propagate(prioritized);
        }
        if (!bracketOwned || cleanupFailure != null || !editingClosed || !undoPosRestored) {
            throw new RollbackFailed(
                    "PSD re-import rollback unverified: bracketOwned=" + bracketOwned
                            + " cleanupFailure=" + cleanupFailure
                            + " editingClosed=" + editingClosed
                            + " undoPosRestored=" + undoPosRestored,
                    prioritized);
        }
    }

    private static EditorCommandResult verifyAddLayeredImageStateOnEdt(
            final VerifiedTypedEditorCommandOperations ops,
            final VerifiedMemberResolver txResolver,
            final String editModeAlias,
            final Object expectedApp,
            final Object expectedDocument,
            final Object expectedModelSource,
            final String commandId) {
        final VerifiedCommandSupport currentSupport = ops.requireSupport();
        final Object currentApp = currentSupport.appInstance();
        if (currentApp != expectedApp) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object currentViewContext =
                ops.callSites(ops.resolver).canvasCurrentViewContext().invoke(currentApp);
        final Object currentDocument = currentSupport.modelingDocument(currentViewContext);
        if (currentDocument != expectedDocument) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object currentModelSource =
                ops.callSites(ops.resolver).canvasModelSource().invoke(currentDocument);
        if (currentModelSource != expectedModelSource) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object editMode = (MODEL_DOC_EDIT_MODE.equals(editModeAlias)
                        ? ops.callSites(txResolver).modelingDocumentEditMode()
                        : ops.callSites(txResolver).canvasEditMode())
                .invoke(expectedDocument);
        if (editMode == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        if (ops.resolver.hasAlias(Aliases.CANVAS_EDIT_MODE_MAIN)
                && !ops.callSites(ops.resolver).canvasEditModeMainClass().isInstance(editMode)) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object editingValue = ops.callSites(txResolver).canvasIsEditing().invoke(editMode);
        if (!(editingValue instanceof Boolean editing)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
        }
        if (editing) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        return null;
    }

    private record ReimportContext(
            EditorCommandResult failure, Object app, Object document, Object modelSource, String modelIdentity) {
        private static ReimportContext failed(final EditorCommandResult failure) {
            return new ReimportContext(failure, null, null, null, null);
        }

        private static ReimportContext ready(
                final Object app, final Object document, final Object modelSource, final String modelIdentity) {
            return new ReimportContext(null, app, document, modelSource, modelIdentity);
        }
    }
}
