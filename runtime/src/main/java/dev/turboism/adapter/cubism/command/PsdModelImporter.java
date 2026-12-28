package dev.turboism.adapter.cubism.command;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;
import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbolValues;
import static dev.turboism.mapping.verification.ReviewedResourceTable.optionalHostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.sdk.cubism.command.EditorPsdImportOptions;
import dev.turboism.sdk.cubism.command.PsdBlendModePolicy;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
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
        if (previewReductionRatio.isPresent()
                && !EditorPsdImportOptions.isValidPreviewReductionRatio(previewReductionRatio.getAsInt())) {
            throw new IllegalArgumentException("Invalid previewReductionRatio: " + previewReductionRatio.getAsInt());
        }
        final ClassLoader loader = appCtrl.getClass().getClassLoader();
        if (loader == null) {
            return false;
        }
        final Class<?> psdDocClass = loadOrNull(loader, PSD_DOCUMENT_CLASS);
        final Class<?> layeredImageClass = loadOrNull(loader, LAYERED_IMAGE_CLASS);
        final Class<?> modelSourceClass = loadOrNull(loader, MODEL_SOURCE_CLASS);
        final Class<?> psdImportClass = loadOrNull(loader, PSD_IMPORT_CLASS);
        final Class<?> groupUndoClass = loadOrNull(loader, GROUP_UNDO_CLASS);
        final Class<?> progressClass = loadOrNull(loader, PROGRESS_CLASS);
        if (psdDocClass == null
                || layeredImageClass == null
                || modelSourceClass == null
                || psdImportClass == null
                || groupUndoClass == null
                || progressClass == null) {
            return false;
        }

        final Object psdDoc = loadPsdDocument(psdDocClass, psdFile);
        final Constructor<?> layeredCtor =
                HostHandleBinder.publicConstructor(layeredImageClass, psdDocClass, File.class, String.class);
        final Object layeredImage = HostHandleBinder.newInstance(layeredCtor, psdDoc, psdFile, psdFile.getName());

        final String modelName = stripExtension(psdFile.getName());
        final Object modelSource = newModelSource(modelSourceClass, modelName);

        final int ratio = previewReductionRatio.isPresent()
                ? previewReductionRatio.getAsInt()
                : recommendedPreviewRatio(layeredImage);
        final Object textureManager = HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(modelSourceClass, GET_TEXTURE_MANAGER_METHOD), modelSource);
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(textureManager.getClass(), SET_PREVIEW_REDUCTION_RATIO_METHOD, int.class),
                textureManager,
                ratio);

        final Object importer = HostHandleBinder.publicField(
                        psdImportClass, resolvePsdImportSingletonFieldName(cubismVersion))
                .get(null);
        final Object groupUndo =
                HostHandleBinder.newInstance(HostHandleBinder.declaredConstructorMember(groupUndoClass));
        invokePsdImport(
                psdImportClass,
                importer,
                modelSourceClass,
                modelSource,
                psdFile,
                layeredImageClass,
                layeredImage,
                groupUndoClass,
                groupUndo,
                loader,
                cubismVersion,
                blendModePolicy);

        final Method openModelDocument = HostHandleBinder.publicMethod(
                appCtrl.getClass(),
                OPEN_MODEL_DOCUMENT_METHOD,
                String.class,
                modelSourceClass,
                File.class,
                boolean.class,
                progressClass);
        HostHandleBinder.invokeMethod(openModelDocument, appCtrl, psdFile.getName(), modelSource, null, true, null);

        refreshEditorPalettes(appCtrl);
        return true;
    }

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
}
