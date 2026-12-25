package dev.turboism.exportsettings;

import static dev.turboism.exportsettings.ProtectedExportHostVocabulary.*;

import dev.turboism.adapter.cubism.editor.EditorMocExportAccess;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.mapping.verification.ProtectedExportCapabilities;
import dev.turboism.mapping.verification.ProtectedExportVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.host.EdtDispatchException;
import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * {@link ProtectedExportHostOperations} backed solely by the pinned record slice of the
 * admitted reviewed Cubism build.
 *
 * <p>Every call resolves through {@link VerifiedMemberResolver}, which re-attests the host
 * classloader and member shape on each access — a stale or tampered host fails closed
 * rather than invoking a mismatched member.</p>
 *
 * <p>This facade owns the session/document/selector surface and delegates capability sets and
 * feature gates to the generated {@link ProtectedExportCapabilities} manifest. The three
 * cooperating package-private halves carry the rest:
 * {@link ProtectedExportHostModelReadWriteOps} for the model-object graph,
 * {@link ProtectedExportHostSettingsOps} for physics and motion-sync settings, and
 * {@link ProtectedExportHostExportSurfaceOps} for native export and file-cache release. The
 * alias literals themselves live in {@link ProtectedExportHostVocabulary}.</p>
 */
public final class VerifiedProtectedExportHostOperations implements ProtectedExportHostOperations {

    /** Full alias roster across all reviewed protected-export records. */
    public static final Set<String> REQUIRED_ALIASES = ProtectedExportCapabilities.allRequiredAliases();

    /** Exact non-class aliases across all reviewed protected-export records. */
    public static Set<String> methodAliasesUsed() {
        return ProtectedExportCapabilities.allMethodAliases();
    }

    /** Exact class aliases used for runtime type validation across all reviewed protected-export records. */
    public static Set<String> classAliasesUsed() {
        return ProtectedExportCapabilities.allClassAliases();
    }

    /**
     * Exact required aliases admitted for {@code cubismVersion}.
     *
     * @param cubismVersion reviewed Cubism Editor version string
     * @return immutable set of required aliases, or empty if unreviewed
     */
    public static Set<String> requiredAliasesFor(final String cubismVersion) {
        return ProtectedExportCapabilities.requiredAliases(cubismVersion);
    }

    /**
     * Exact non-class aliases admitted for {@code cubismVersion}.
     *
     * @param cubismVersion reviewed Cubism Editor version string
     * @return immutable set of non-class aliases, or empty if unreviewed
     */
    public static Set<String> methodAliasesUsedFor(final String cubismVersion) {
        return ProtectedExportCapabilities.methodAliases(cubismVersion);
    }

    /**
     * Exact class aliases admitted for {@code cubismVersion}.
     *
     * @param cubismVersion reviewed Cubism Editor version string
     * @return immutable set of class aliases, or empty if unreviewed
     */
    public static Set<String> classAliasesUsedFor(final String cubismVersion) {
        return ProtectedExportCapabilities.classAliases(cubismVersion);
    }

    /**
     * Ordered feature-gate map admitted for {@code cubismVersion}.
     *
     * @param cubismVersion reviewed Cubism Editor version string
     * @return immutable ordered map from alias to feature gate token, or empty if unreviewed
     */
    public static Map<String, String> featureGatesFor(final String cubismVersion) {
        return ProtectedExportCapabilities.featureGates(cubismVersion);
    }

    /**
     * Table flag stating the reviewed record carries the legacy protected-export surface
     * (without the alias family and part detail members).
     *
     * <p>The {@code protected-export} table states the admission per version, so a newly reviewed
     * release declares its own row instead of inheriting an inlined range.</p>
     */
    private static final String LEGACY_SURFACE_FLAG = "legacySurface";

    /**
     * Table flag stating the reviewed record carries the MotionSync correction selectors
     * ({@code containMotionSyncSettingNeedCorrection} and {@code getMotionSyncVersion}).
     */
    private static final String MOTION_SYNC_CORRECTION_FLAG = "motionSyncCorrection";

    /** Reviewed table that states the legacy protected-export surface per version. */
    private static final String TABLE = "protected-export";

    /** Reviewed versions the table declares, used to refuse an unreviewed version. */
    private static final Set<String> REVIEWED_VERSIONS =
            TargetClassTable.load(TABLE).keySet();

    /**
     * @param cubismVersion the exact host version the resolver bound to
     * @return whether the reviewed table states the legacy surface on that version
     */
    private static boolean legacySurface(final String cubismVersion) {
        return REVIEWED_VERSIONS.contains(cubismVersion)
                && TargetClassTable.flag(TABLE, cubismVersion, LEGACY_SURFACE_FLAG);
    }

    /**
     * @param cubismVersion the exact host version the resolver bound to
     * @return whether the reviewed table states the MotionSync correction selectors on that version
     */
    private static boolean motionSyncCorrection(final String cubismVersion) {
        return !REVIEWED_VERSIONS.contains(cubismVersion)
                || TargetClassTable.flag(TABLE, cubismVersion, MOTION_SYNC_CORRECTION_FLAG);
    }

    private final VerifiedMemberResolver resolver;
    private final ProtectedExportHostModelReadWriteOps modelOps;
    private final ProtectedExportHostSettingsOps settingsOps;
    private final ProtectedExportHostExportSurfaceOps exportSurfaceOps;

    public VerifiedProtectedExportHostOperations(final VerifiedMemberResolver resolver) {
        this(resolver, null);
    }

    public VerifiedProtectedExportHostOperations(
            final VerifiedMemberResolver resolver, final EditorMocExportAccess mocExportAccess) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        final boolean compatibilityBinding = resolver.isCompatibilityBinding();
        final String cubismVersion = resolver.cubismVersion();
        // Only an exact binding admits a narrowed reviewed roster: a compatibility-bound plan
        // keeps the full alias family and feature gates.
        final boolean legacySurface = !compatibilityBinding && legacySurface(cubismVersion);
        final boolean hasMotionSyncCorrection = compatibilityBinding || motionSyncCorrection(cubismVersion);
        final Set<String> requiredAliases = compatibilityBinding
                ? ProtectedExportCapabilities.allRequiredAliases()
                : ProtectedExportCapabilities.requiredAliases(cubismVersion);
        final Map<String, String> admittedFeatureGates = compatibilityBinding
                ? ProtectedExportCapabilities.allFeatureGates()
                : ProtectedExportCapabilities.featureGates(cubismVersion);
        if (requiredAliases.isEmpty()
                || !resolver.authorizes(
                        ProtectedExportVerificationManifest.ADAPTER_SLICE_ID,
                        ProtectedExportVerificationManifest.CAPABILITY_IDS,
                        requiredAliases)) {
            throw new IllegalArgumentException("verified access plan does not authorize the protected-export slice");
        }
        // The halves are built only after the plan is authorized, so a rejected plan can never
        // expose a partially wired host surface.
        this.modelOps = new ProtectedExportHostModelReadWriteOps(resolver, legacySurface, admittedFeatureGates);
        this.settingsOps = new ProtectedExportHostSettingsOps(resolver, modelOps, hasMotionSyncCorrection);
        this.exportSurfaceOps = new ProtectedExportHostExportSurfaceOps(resolver, mocExportAccess);
    }

    // ------------------------------------------------------------------
    // Session / application
    // ------------------------------------------------------------------

    @Override
    public Object appController() {
        return resolver.invokeStatic(APP_INSTANCE);
    }

    @Override
    public Object currentDocument() {
        final Object controller = appController();
        return controller == null ? null : resolver.invoke(CURRENT_DOCUMENT, controller);
    }

    @Override
    public Object currentProject() {
        final Object controller = appController();
        return controller == null ? null : resolver.invoke(CURRENT_PROJECT, controller);
    }

    @Override
    public boolean projectContains(final Object document) {
        final Object project = currentProject();
        if (project == null || document == null || !resolver.isInstance(PROJECT_CLASS, project)) {
            return false;
        }
        final Object children = resolver.invoke(PROJECT_CHILDREN, project);
        if (!(children instanceof List<?> list)) {
            return false;
        }
        for (Object child : list) {
            if (child == document) {
                return true;
            }
        }
        return false;
    }

    @Override
    public List<?> projectDocuments() {
        final Object project = currentProject();
        if (project == null || !resolver.isInstance(PROJECT_CLASS, project)) {
            return List.of();
        }
        final Object children = resolver.invoke(PROJECT_CHILDREN, project);
        if (!(children instanceof List<?> list)) {
            return List.of();
        }
        final List<Object> documents = new ArrayList<>();
        for (Object child : list) {
            if (isModelingDocument(child)) {
                documents.add(child);
            }
        }
        return List.copyOf(documents);
    }

    @Override
    public Object mainFrame() {
        final Object controller = appController();
        if (controller == null) {
            return null;
        }
        final Object frameCtrl = resolver.invoke(MAIN_FRAME_CTRL, controller);
        if (frameCtrl == null || !resolver.isInstance(MAIN_FRAME_CTRL_CLASS, frameCtrl)) {
            return null;
        }
        return resolver.invoke(MAIN_FRAME, frameCtrl);
    }

    @Override
    public void openFile(final File file) {
        resolver.invoke(
                COMMAND_OPEN,
                Objects.requireNonNull(appController(), "appController"),
                Objects.requireNonNull(file, "file"),
                Boolean.FALSE);
    }

    @Override
    public void closeFileContent(final Object fileContent) {
        resolver.invoke(
                COMMAND_CLOSE,
                Objects.requireNonNull(appController(), "appController"),
                Objects.requireNonNull(fileContent, "fileContent"));
    }

    // ------------------------------------------------------------------
    // Document
    // ------------------------------------------------------------------

    @Override
    public boolean isModelingDocument(final Object document) {
        return resolver.isInstance(DOCUMENT_CLASS, document);
    }

    @Override
    public Object documentModelSource(final Object document) {
        return document == null ? null : resolver.invoke(DOC_MODEL_SOURCE, document);
    }

    @Override
    public Object documentFileContent(final Object document) {
        return document == null ? null : resolver.invoke(DOC_FILE_CONTENT, document);
    }

    @Override
    public Object documentSelector(final Object document) {
        return document == null ? null : resolver.invoke(DOC_SELECTOR, document);
    }

    @Override
    public Object documentCurrentEditMode(final Object document) {
        return document == null ? null : resolver.invoke(DOC_EDIT_MODE_CURRENT, document);
    }

    @Override
    public Object documentMainEditMode(final Object document) {
        return document == null ? null : resolver.invoke(DOC_EDIT_MODE_MAIN, document);
    }

    @Override
    public File documentFile(final Object document) {
        final Object file = document == null ? null : resolver.invoke(DOC_FILE, document);
        return file instanceof File path ? path : null;
    }

    @Override
    public Object documentUndoManager(final Object document) {
        return document == null ? null : resolver.invoke(DOC_UNDO, document);
    }

    @Override
    public void markDocumentSaved(final Object document) {
        resolver.invoke(DOC_MARK_SAVED, Objects.requireNonNull(document, "document"), Long.MAX_VALUE);
    }

    // ------------------------------------------------------------------
    // File content / undo signatures
    // ------------------------------------------------------------------

    @Override
    public File fileContentFile(final Object fileContent) {
        if (fileContent == null || !resolver.isInstance(FILE_CONTENT_CLASS, fileContent)) {
            return null;
        }
        final Object file = resolver.invoke(FILE_CONTENT_FILE, fileContent);
        return file instanceof File path ? path : null;
    }

    @Override
    public boolean fileContentModified(final Object fileContent) {
        if (fileContent == null || !resolver.isInstance(FILE_CONTENT_CLASS, fileContent)) {
            return false;
        }
        return Boolean.TRUE.equals(resolver.invoke(FILE_CONTENT_MODIFIED, fileContent));
    }

    @Override
    public int undoPosition(final Object undoManager) {
        return intMember(UNDO_POSITION, undoManager);
    }

    @Override
    public int undoEditCount(final Object undoManager) {
        return intMember(UNDO_EDIT_COUNT, undoManager);
    }

    @Override
    public boolean undoCanUndo(final Object undoManager) {
        return undoManager != null
                && resolver.isInstance(UNDO_CLASS, undoManager)
                && Boolean.TRUE.equals(resolver.invoke(UNDO_CAN_UNDO, undoManager));
    }

    // ------------------------------------------------------------------
    // Selector / edit mode
    // ------------------------------------------------------------------

    @Override
    public boolean isMainSelector(final Object selector) {
        return resolver.isInstance(SELECTOR_CLASS, selector);
    }

    @Override
    public boolean isMainEditMode(final Object editMode) {
        return resolver.isInstance(EDIT_MODE_CLASS, editMode);
    }

    @Override
    public void clearSelection(final Object selector) {
        resolver.invoke(SELECTOR_CLEAR, requireSelector(selector));
    }

    @Override
    public int selectedCount(final Object selector) {
        final Object count = resolver.invoke(SELECTOR_SELECTED_COUNT, requireSelector(selector));
        return count instanceof Number n ? n.intValue() : -1;
    }

    @Override
    public void selectSource(final Object selector, final Object source) {
        resolver.invoke(SELECTOR_ADD_SOURCE, requireSelector(selector), Objects.requireNonNull(source, "source"), -1);
    }

    @Override
    public List<?> selectedDeformers(final Object selector) {
        final Object selected = resolver.invoke(SELECTOR_SELECTED_DEFORMERS, requireSelector(selector));
        return selected instanceof List<?> list ? List.copyOf(list) : List.of();
    }

    @Override
    public void applyDeformerToParameters(final Object mainEditMode) {
        if (!isMainEditMode(mainEditMode)) {
            throw new IllegalStateException("edit mode is not the modeling main edit mode");
        }
        resolver.invoke(EDIT_MODE_APPLY, mainEditMode);
    }

    // ------------------------------------------------------------------
    // Model source census
    // ------------------------------------------------------------------

    @Override
    public Object modelSourceDocument(final Object modelSource) {
        return modelOps.modelSourceDocument(modelSource);
    }

    @Override
    public Object modelSourceCurrentInstance(final Object modelSource) {
        return modelOps.modelSourceCurrentInstance(modelSource);
    }

    @Override
    public List<?> allDeformers(final Object modelSource) {
        return modelOps.allDeformers(modelSource);
    }

    @Override
    public List<?> allObjects(final Object modelSource) {
        return modelOps.allObjects(modelSource);
    }

    @Override
    public List<?> allArtMeshes(final Object modelSource) {
        return modelOps.allArtMeshes(modelSource);
    }

    @Override
    public List<?> allParts(final Object modelSource) {
        return modelOps.allParts(modelSource);
    }

    @Override
    public Object rootPart(final Object modelSource) {
        return modelOps.rootPart(modelSource);
    }

    @Override
    public List<?> allParameters(final Object modelSource) {
        return modelOps.allParameters(modelSource);
    }

    @Override
    public List<?> allPhysicsSettings(final Object modelSource) {
        return modelOps.allPhysicsSettings(modelSource);
    }

    @Override
    public List<?> allMotionSyncSettings(final Object modelSource) {
        return modelOps.allMotionSyncSettings(modelSource);
    }

    @Override
    public String modelSourceGuid(final Object modelSource) {
        return modelOps.modelSourceGuid(modelSource);
    }

    @Override
    public boolean serializeModelSource(final Object modelSource, final File target) {
        return modelOps.serializeModelSource(modelSource, target);
    }

    @Override
    public List<?> liveParameters(final Object modelSource) {
        return modelOps.liveParameters(modelSource);
    }

    @Override
    public String parameterInstanceId(final Object parameter) {
        return modelOps.parameterInstanceId(parameter);
    }

    @Override
    public float parameterInstanceValue(final Object parameter) {
        return modelOps.parameterInstanceValue(parameter);
    }

    @Override
    public void setParameterInstanceValue(final Object parameterInstance, final float value) {
        modelOps.setParameterInstanceValue(parameterInstance, value);
    }

    @Override
    public void evaluateModelInstance(final Object modelInstance) {
        modelOps.evaluateModelInstance(modelInstance);
    }

    @Override
    public List<?> modelInstanceArtMeshes(final Object modelInstance) {
        return modelOps.modelInstanceArtMeshes(modelInstance);
    }

    @Override
    public Object artMeshInstanceSource(final Object artMeshInstance) {
        return modelOps.artMeshInstanceSource(artMeshInstance);
    }

    @Override
    public float[] evaluatedArtMeshPositions(final Object artMeshInstance) {
        return modelOps.evaluatedArtMeshPositions(artMeshInstance);
    }

    // ------------------------------------------------------------------
    // Controllable / drawable / parameter reflections — ProtectedExportHostModelReadWriteOps
    // ------------------------------------------------------------------

    @Override
    public List<?> deformerChildren(final Object deformerSource) {
        return modelOps.deformerChildren(deformerSource);
    }

    @Override
    public void setObjectLocalName(final Object source, final String name) {
        modelOps.setObjectLocalName(source, name);
    }

    @Override
    public void setDrawableId(final Object drawableSource, final String idString) {
        modelOps.setDrawableId(drawableSource, idString);
    }

    @Override
    public String drawableIdString(final Object drawableSource) {
        return modelOps.drawableIdString(drawableSource);
    }

    @Override
    public String parameterSourceIdString(final Object parameterSource) {
        return modelOps.parameterSourceIdString(parameterSource);
    }

    @Override
    public String parameterSourceName(final Object parameterSource) {
        return modelOps.parameterSourceName(parameterSource);
    }

    @Override
    public Float parameterSourceMinValue(final Object parameterSource) {
        return modelOps.parameterSourceMinValue(parameterSource);
    }

    @Override
    public Float parameterSourceMaxValue(final Object parameterSource) {
        return modelOps.parameterSourceMaxValue(parameterSource);
    }

    @Override
    public Float parameterSourceDefaultValue(final Object parameterSource) {
        return modelOps.parameterSourceDefaultValue(parameterSource);
    }

    @Override
    public Boolean parameterSourceRepeat(final Object parameterSource) {
        return modelOps.parameterSourceRepeat(parameterSource);
    }

    @Override
    public List<?> keyformBindings(final Object controllableSource) {
        return modelOps.keyformBindings(controllableSource);
    }

    @Override
    public String keyformBindingParameterId(final Object binding) {
        return modelOps.keyformBindingParameterId(binding);
    }

    @Override
    public List<Float> keyformBindingKeys(final Object binding) {
        return modelOps.keyformBindingKeys(binding);
    }

    @Override
    public boolean isPartSource(final Object object) {
        return modelOps.isPartSource(object);
    }

    @Override
    public boolean isGlueSource(final Object object) {
        return modelOps.isGlueSource(object);
    }

    @Override
    public List<String> glueTargetGuids(final Object glueSource) {
        return modelOps.glueTargetGuids(glueSource);
    }

    @Override
    public List<String> partChildGuids(final Object partSource) {
        return modelOps.partChildGuids(partSource);
    }

    @Override
    public boolean isControllableSource(final Object object) {
        return modelOps.isControllableSource(object);
    }

    @Override
    public String sourceTargetDeformerGuid(final Object source) {
        return modelOps.sourceTargetDeformerGuid(source);
    }

    @Override
    public List<String> passThroughReferenceGuids(final Object source) {
        return modelOps.passThroughReferenceGuids(source);
    }

    @Override
    public List<String> passThroughFlagSignature(final Object source) {
        return modelOps.passThroughFlagSignature(source);
    }

    // ------------------------------------------------------------------
    // Physics / motion-sync settings — ProtectedExportHostSettingsOps
    // ------------------------------------------------------------------

    @Override
    public boolean isPhysicsSettingsSource(final Object object) {
        return settingsOps.isPhysicsSettingsSource(object);
    }

    @Override
    public boolean isMotionSyncSettingSource(final Object object) {
        return settingsOps.isMotionSyncSettingSource(object);
    }

    @Override
    public String settingsGuid(final Object settingsSource) {
        return settingsOps.settingsGuid(settingsSource);
    }

    @Override
    public String settingsIdString(final Object settingsSource) {
        return settingsOps.settingsIdString(settingsSource);
    }

    @Override
    public String settingsName(final Object settingsSource) {
        return settingsOps.settingsName(settingsSource);
    }

    @Override
    public List<String> settingsSignature(final Object modelSource, final Object settingsSource) {
        return settingsOps.settingsSignature(modelSource, settingsSource);
    }

    @Override
    public List<String> physicsSettingsSetSignature(final Object modelSource) {
        return settingsOps.physicsSettingsSetSignature(modelSource);
    }

    @Override
    public String parameterSourceGuid(final Object parameterSource) {
        return settingsOps.parameterSourceGuid(parameterSource);
    }

    @Override
    public void setSettingsName(final Object settingsSource, final String name) {
        settingsOps.setSettingsName(settingsSource, name);
    }

    @Override
    public void setSettingsId(final Object settingsSource, final String idString) {
        settingsOps.setSettingsId(settingsSource, idString);
    }

    // ------------------------------------------------------------------
    // Object identity
    // ------------------------------------------------------------------

    @Override
    public String objectGuid(final Object source) {
        return modelOps.objectGuid(source);
    }

    @Override
    public String objectIdString(final Object source) {
        return modelOps.objectIdString(source);
    }

    @Override
    public String objectLocalName(final Object source) {
        return modelOps.objectLocalName(source);
    }

    @Override
    public boolean isDeformerSource(final Object object) {
        return modelOps.isDeformerSource(object);
    }

    @Override
    public boolean isWarpDeformer(final Object object) {
        return modelOps.isWarpDeformer(object);
    }

    @Override
    public boolean isRotationDeformer(final Object object) {
        return modelOps.isRotationDeformer(object);
    }

    @Override
    public boolean isArtMeshSource(final Object object) {
        return modelOps.isArtMeshSource(object);
    }

    @Override
    public String deformerGuid(final Object deformerSource) {
        return modelOps.deformerGuid(deformerSource);
    }

    @Override
    public String deformerTargetGuid(final Object deformerSource) {
        return modelOps.deformerTargetGuid(deformerSource);
    }

    // ------------------------------------------------------------------
    // Extended-interpolation eligibility gate
    // ------------------------------------------------------------------

    @Override
    public boolean usesExtendedInterpolation(final Object modelSource) {
        return modelOps.usesExtendedInterpolation(modelSource);
    }

    @Override
    public boolean usesExtendedInterpolationForSource(final Object controllableSource) {
        return modelOps.usesExtendedInterpolationForSource(controllableSource);
    }

    @Override
    public void bakeDeformer(final Object modelSource, final Object modelInstance, final Object deformer) {
        modelOps.bakeDeformer(modelSource, modelInstance, deformer);
    }

    @Override
    public List<String> modelFeatureFlags(final Object modelSource) {
        return modelOps.modelFeatureFlags(modelSource);
    }

    @Override
    public List<String> embeddedContentFamilies(final Object controllableSource) {
        return modelOps.embeddedContentFamilies(controllableSource);
    }

    @Override
    public String censusFamily(final Object object) {
        return modelOps.censusFamily(object);
    }

    // ------------------------------------------------------------------
    // Export dialog identity + native re-drive
    // ------------------------------------------------------------------

    @Override
    public boolean isExportDialog(final Object owner) {
        return exportSurfaceOps.isExportDialog(owner);
    }

    @Override
    public Object dialogModelSource(final Object dialogOwner) {
        return exportSurfaceOps.dialogModelSource(dialogOwner);
    }

    @Override
    public Object exportDriver() {
        return exportSurfaceOps.exportDriver();
    }

    @Override
    public void invokeNativeExport(
            final Object driver, final Object modelSource, final Object frame, final Object completionCallback) {
        exportSurfaceOps.invokeNativeExport(driver, modelSource, frame, completionCallback);
    }

    @Override
    public Object newExportCompletionProxy(final BiConsumer<File, List<String>> callback) {
        return exportSurfaceOps.newExportCompletionProxy(callback);
    }

    private static final String MOC3_EXTENSION = ".moc3";
    private static final String CMO3_EXTENSION = ".cmo3";
    private static final String EXPORT_DIALOG_TITLE = "Export Protected MOC3";
    private static final String MOC3_FILTER_DESCRIPTION = "Cubism Model (*.moc3)";
    private static final String MOC3_FILTER_EXTENSION = "moc3";
    private static final String OVERWRITE_DIALOG_TITLE = "Confirm Overwrite";

    @Override
    public File resolveExportDestination(final File sourceFile) {
        Objects.requireNonNull(sourceFile, "sourceFile");
        if (GraphicsEnvironment.isHeadless()) {
            return null;
        }
        try {
            return EdtDispatch.call(
                    "protected export destination chooser", () -> promptForExportDestination(sourceFile));
        } catch (EdtDispatchException failure) {
            return null;
        }
    }

    private File promptForExportDestination(final File sourceFile) {
        final Object rawParent = mainFrame();
        final Component parent = rawParent instanceof Component component ? component : null;
        final String name = sourceFile.getName();
        final String stem =
                name.endsWith(CMO3_EXTENSION) ? name.substring(0, name.length() - CMO3_EXTENSION.length()) : name;
        final JFileChooser chooser = new JFileChooser(sourceFile.getParentFile());
        chooser.setDialogTitle(EXPORT_DIALOG_TITLE);
        chooser.setFileFilter(new FileNameExtensionFilter(MOC3_FILTER_DESCRIPTION, MOC3_FILTER_EXTENSION));
        chooser.setSelectedFile(new File(sourceFile.getParentFile(), stem + MOC3_EXTENSION));
        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) {
            return null;
        }
        final File picked = chooser.getSelectedFile();
        if (picked == null) {
            return null;
        }
        final File target = picked.getName().toLowerCase(Locale.ROOT).endsWith(MOC3_EXTENSION)
                ? picked
                : new File(picked.getParentFile(), picked.getName() + MOC3_EXTENSION);
        if (target.exists()) {
            final int confirm = JOptionPane.showConfirmDialog(
                    parent,
                    "Overwrite existing file \"" + target.getName() + "\"?",
                    OVERWRITE_DIALOG_TITLE,
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE);
            if (confirm != JOptionPane.YES_OPTION) {
                return null;
            }
        }
        return target;
    }

    @Override
    public List<String> exportMocBundleProgrammatically(
            final Object modelSource, final Object modelInstance, final File stagedMocFile) throws IOException {
        final boolean includePhysics = !modelOps.allPhysicsSettings(modelSource).isEmpty();
        return exportSurfaceOps.exportMocBundleProgrammatically(
                modelSource, modelInstance, stagedMocFile, includePhysics);
    }

    // ------------------------------------------------------------------
    // Native file-cache force release
    // ------------------------------------------------------------------

    @Override
    public boolean releaseFileHandleFor(final File file) {
        return exportSurfaceOps.releaseFileHandleFor(file);
    }

    @Override
    public List<String> fileHandleDiagnostics(final File file) {
        return exportSurfaceOps.fileHandleDiagnostics(file);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private Object requireSelector(final Object selector) {
        if (!isMainSelector(selector)) {
            throw new IllegalStateException("selector is not the modeling main selector");
        }
        return selector;
    }

    private int intMember(final String alias, final Object target) {
        if (target == null) {
            return -1;
        }
        final Object value = resolver.invoke(alias, target);
        return value instanceof Number n ? n.intValue() : -1;
    }
}
