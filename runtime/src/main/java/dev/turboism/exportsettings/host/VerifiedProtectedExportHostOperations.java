package dev.turboism.exportsettings.host;

import static dev.turboism.exportsettings.host.ProtectedExportHostVersionGates.*;
import static dev.turboism.exportsettings.host.ProtectedExportHostVocabulary.*;

import dev.turboism.adapter.cubism.editor.EditorMocExportAccess;
import dev.turboism.exportsettings.orchestration.ProtectedExportSurfacePort;
import dev.turboism.mapping.verification.ProtectedExportVerificationManifest;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * {@link ProtectedExportHostOperations} backed solely by the pinned record slice of the
 * admitted exact Cubism build (5.2.03, 5.3.02 or 5.3.03).
 *
 * <p>Every call resolves through {@link VerifiedMemberResolver}, which re-attests the host
 * classloader and member shape on each access — a stale or tampered host fails closed
 * rather than invoking a mismatched member.</p>
 *
 * <p>This facade owns the session/document/selector surface, the operation aliases and the
 * version-capability gates. The three cooperating package-private halves carry the rest:
 * {@link ProtectedExportHostModelReadWriteOps} for the model-object graph,
 * {@link ProtectedExportHostSettingsOps} for physics and motion-sync settings, and
 * {@link ProtectedExportHostExportSurfaceOps} for native export and file-cache release. The
 * alias literals themselves live in {@link ProtectedExportHostVocabulary}.</p>
 */
public final class VerifiedProtectedExportHostOperations implements ProtectedExportHostOperations, AutoCloseable {

    /** Unmodifiable set of required host mapping aliases across supported Cubism versions. */
    public static final Set<String> REQUIRED_ALIASES = ProtectedExportHostVersionGates.REQUIRED_ALIASES;

    /**
     * Returns all method aliases used across supported Cubism versions.
     *
     * @return unmodifiable set of method aliases
     */
    public static Set<String> methodAliasesUsed() {
        return ProtectedExportHostVersionGates.methodAliasesUsed();
    }

    /**
     * Returns all class aliases used across supported Cubism versions.
     *
     * @return unmodifiable set of class aliases
     */
    public static Set<String> classAliasesUsed() {
        return ProtectedExportHostVersionGates.classAliasesUsed();
    }

    /**
     * Returns the required aliases for the given Cubism version.
     *
     * @param cubismVersion Cubism Editor version string
     * @return unmodifiable set of required aliases
     */
    public static Set<String> requiredAliasesFor(final String cubismVersion) {
        return ProtectedExportHostVersionGates.requiredAliasesFor(cubismVersion);
    }

    /**
     * Returns the method aliases used for the given Cubism version.
     *
     * @param cubismVersion Cubism Editor version string
     * @return unmodifiable set of method aliases
     */
    public static Set<String> methodAliasesUsedFor(final String cubismVersion) {
        return ProtectedExportHostVersionGates.methodAliasesUsedFor(cubismVersion);
    }

    /**
     * Returns the class aliases used for the given Cubism version.
     *
     * @param cubismVersion Cubism Editor version string
     * @return unmodifiable set of class aliases
     */
    public static Set<String> classAliasesUsedFor(final String cubismVersion) {
        return ProtectedExportHostVersionGates.classAliasesUsedFor(cubismVersion);
    }

    /**
     * Returns the feature gates applicable to the given Cubism version.
     *
     * @param cubismVersion Cubism Editor version string
     * @return unmodifiable map of feature gate names to reasons
     */
    public static Map<String, String> featureGatesFor(final String cubismVersion) {
        return ProtectedExportHostVersionGates.featureGatesFor(cubismVersion);
    }

    private final GeneratedProtectedExportCallSites handles;
    private final ProtectedExportHostModelReadWriteOps modelOps;
    private final ProtectedExportHostSettingsOps settingsOps;
    private final ProtectedExportHostExportSurfaceOps exportSurfaceOps;
    private final ProtectedExportChooserPrompt chooserPrompt;

    /**
     * Creates a new {@code VerifiedProtectedExportHostOperations} instance.
     *
     * @param resolver the resolver
     */
    public VerifiedProtectedExportHostOperations(final VerifiedMemberResolver resolver) {
        this(resolver, null);
    }

    /**
     * Creates a new {@code VerifiedProtectedExportHostOperations} instance.
     *
     * @param resolver the resolver
     * @param mocExportAccess the moc export access
     */
    public VerifiedProtectedExportHostOperations(
            final VerifiedMemberResolver resolver, final EditorMocExportAccess mocExportAccess) {
        this(resolver, mocExportAccess, null);
    }

    /**
     * Creates a new {@code VerifiedProtectedExportHostOperations} instance with an optional
     * interactive export destination chooser callback.
     *
     * @param resolver verified host member resolver
     * @param mocExportAccess optional programmatic MOC export access
     * @param chooserPrompt optional chooser callback supplied by the dialog layer
     */
    public VerifiedProtectedExportHostOperations(
            final VerifiedMemberResolver resolver,
            final EditorMocExportAccess mocExportAccess,
            final ProtectedExportChooserPrompt chooserPrompt) {
        Objects.requireNonNull(resolver, "resolver");
        // Only an exact binding admits a narrowed version roster: a compatibility-bound plan keeps
        // the full alias family even when its contract generation is flagged.
        final boolean compatibilityBinding = resolver.isCompatibilityBinding();
        final Set<String> requiredAliases =
                compatibilityBinding ? REQUIRED_ALIASES : requiredAliasesFor(resolver.cubismVersion());
        final Map<String, String> admittedFeatureGates = featureGatesForAliases(requiredAliases);
        final boolean legacySurface = !compatibilityBinding && legacySurface(resolver.cubismVersion());
        final boolean hasMotionSyncCorrection = compatibilityBinding || motionSyncCorrection(resolver.cubismVersion());
        if (!resolver.authorizes(
                ProtectedExportVerificationManifest.ADAPTER_SLICE_ID,
                ProtectedExportVerificationManifest.CAPABILITY_IDS,
                requiredAliases)) {
            throw new IllegalArgumentException("verified access plan does not authorize the protected-export slice");
        }
        // The halves are built only after the plan is authorized, so a rejected plan can never
        // expose a partially wired host surface.
        this.handles = GeneratedProtectedExportCallSites.bind(resolver);
        this.modelOps = new ProtectedExportHostModelReadWriteOps(handles, legacySurface, admittedFeatureGates);
        this.settingsOps = new ProtectedExportHostSettingsOps(handles, modelOps, hasMotionSyncCorrection);
        this.exportSurfaceOps = new ProtectedExportHostExportSurfaceOps(resolver, handles, mocExportAccess);
        this.chooserPrompt = chooserPrompt;
    }

    @Override
    public void close() {
        handles.close();
    }

    // ------------------------------------------------------------------
    // Session / application
    // ------------------------------------------------------------------

    @Override
    public Object appController() {
        return handles.appInstance().invokeStatic();
    }

    @Override
    public Object currentDocument() {
        final Object controller = appController();
        return controller == null ? null : handles.currentDocument().invoke(controller);
    }

    @Override
    public Object currentProject() {
        final Object controller = appController();
        return controller == null ? null : handles.currentProject().invoke(controller);
    }

    @Override
    public boolean projectContains(final Object document) {
        final Object project = currentProject();
        if (project == null || document == null || !handles.projectClass().isInstance(project)) {
            return false;
        }
        final Object children = handles.projectChildren().invoke(project);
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
        if (project == null || !handles.projectClass().isInstance(project)) {
            return List.of();
        }
        final Object children = handles.projectChildren().invoke(project);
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
        final Object frameCtrl = handles.mainFrameCtrl().invoke(controller);
        if (frameCtrl == null || !handles.mainFrameCtrlClass().isInstance(frameCtrl)) {
            return null;
        }
        return handles.mainFrame().invoke(frameCtrl);
    }

    @Override
    public void openFile(final File file) {
        handles.commandOpen()
                .invoke(
                        Objects.requireNonNull(appController(), "appController"),
                        Objects.requireNonNull(file, "file"),
                        Boolean.FALSE);
    }

    @Override
    public void closeFileContent(final Object fileContent) {
        handles.commandClose()
                .invoke(
                        Objects.requireNonNull(appController(), "appController"),
                        Objects.requireNonNull(fileContent, "fileContent"));
    }

    // ------------------------------------------------------------------
    // Document
    // ------------------------------------------------------------------

    @Override
    public boolean isModelingDocument(final Object document) {
        return handles.documentClass().isInstance(document);
    }

    @Override
    public Object documentModelSource(final Object document) {
        return document == null ? null : handles.docModelSource().invoke(document);
    }

    @Override
    public Object documentFileContent(final Object document) {
        return document == null ? null : handles.docFileContent().invoke(document);
    }

    @Override
    public Object documentSelector(final Object document) {
        return document == null ? null : handles.docSelector().invoke(document);
    }

    @Override
    public Object documentCurrentEditMode(final Object document) {
        return document == null ? null : handles.docEditModeCurrent().invoke(document);
    }

    @Override
    public Object documentMainEditMode(final Object document) {
        return document == null ? null : handles.docEditModeMain().invoke(document);
    }

    @Override
    public File documentFile(final Object document) {
        final Object file = document == null ? null : handles.docFile().invoke(document);
        return file instanceof File path ? path : null;
    }

    @Override
    public Object documentUndoManager(final Object document) {
        return document == null ? null : handles.docUndo().invoke(document);
    }

    @Override
    public void markDocumentSaved(final Object document) {
        handles.docMarkSaved().invoke(Objects.requireNonNull(document, "document"), Long.MAX_VALUE);
    }

    // ------------------------------------------------------------------
    // File content / undo signatures
    // ------------------------------------------------------------------

    @Override
    public File fileContentFile(final Object fileContent) {
        if (fileContent == null || !handles.fileContentClass().isInstance(fileContent)) {
            return null;
        }
        final Object file = handles.fileContentFile().invoke(fileContent);
        return file instanceof File path ? path : null;
    }

    @Override
    public boolean fileContentModified(final Object fileContent) {
        if (fileContent == null || !handles.fileContentClass().isInstance(fileContent)) {
            return false;
        }
        return Boolean.TRUE.equals(handles.fileContentModified().invoke(fileContent));
    }

    @Override
    public int undoPosition(final Object undoManager) {
        return intMember(handles.undoPosition(), undoManager);
    }

    @Override
    public int undoEditCount(final Object undoManager) {
        return intMember(handles.undoEditCount(), undoManager);
    }

    @Override
    public boolean undoCanUndo(final Object undoManager) {
        return undoManager != null
                && handles.undoClass().isInstance(undoManager)
                && Boolean.TRUE.equals(handles.undoCanUndo().invoke(undoManager));
    }

    // ------------------------------------------------------------------
    // Selector / edit mode
    // ------------------------------------------------------------------

    @Override
    public boolean isMainSelector(final Object selector) {
        return handles.selectorClass().isInstance(selector);
    }

    @Override
    public boolean isMainEditMode(final Object editMode) {
        return handles.editModeClass().isInstance(editMode);
    }

    @Override
    public void clearSelection(final Object selector) {
        handles.selectorClear().invoke(requireSelector(selector));
    }

    @Override
    public int selectedCount(final Object selector) {
        final Object count = handles.selectorSelectedCount().invoke(requireSelector(selector));
        return count instanceof Number n ? n.intValue() : -1;
    }

    @Override
    public void selectSource(final Object selector, final Object source) {
        handles.selectorAddSource().invoke(requireSelector(selector), Objects.requireNonNull(source, "source"), -1);
    }

    @Override
    public List<?> selectedDeformers(final Object selector) {
        final Object selected = handles.selectorSelectedDeformers().invoke(requireSelector(selector));
        return selected instanceof List<?> list ? List.copyOf(list) : List.of();
    }

    @Override
    public void applyDeformerToParameters(final Object mainEditMode) {
        if (!isMainEditMode(mainEditMode)) {
            throw new IllegalStateException("edit mode is not the modeling main edit mode");
        }
        handles.editModeApply().invoke(mainEditMode);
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

    @Override
    public File resolveExportDestination(final File sourceFile) {
        Objects.requireNonNull(sourceFile, "sourceFile");
        if (chooserPrompt == null) {
            return null;
        }
        return chooserPrompt.chooseExportDestination(mainFrame(), sourceFile);
    }

    @Override
    public String modelStemFromMocFile(final File stagedMocFile) {
        return ProtectedExportHostExportSurfaceOps.modelStemFromMocFile(stagedMocFile);
    }

    @Override
    public ProtectedExportSurfacePort.StagedMocBundle stageInMemoryExport(
            final CubismMocExport export, final File stagedMocFile) throws IOException {
        return ProtectedExportHostExportSurfaceOps.stageInMemoryExport(export, stagedMocFile);
    }

    @Override
    public CubismMocExport exportMocInMemoryProgrammatically(
            final Object modelSource, final Object modelInstance, final String modelStem) throws IOException {
        final boolean includePhysics = !modelOps.allPhysicsSettings(modelSource).isEmpty();
        return exportSurfaceOps.exportMocInMemoryProgrammatically(
                modelSource, modelInstance, modelStem, includePhysics);
    }

    @Override
    public CubismMocExport exportMocInMemoryProgrammatically(
            final Object modelSource, final Object modelInstance, final String modelStem, final String mocFileName)
            throws IOException {
        final boolean includePhysics = !modelOps.allPhysicsSettings(modelSource).isEmpty();
        return exportSurfaceOps.exportMocInMemoryProgrammatically(
                modelSource, modelInstance, modelStem, mocFileName, includePhysics);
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

    private int intMember(final VerifiedMethodCallSite callSite, final Object target) {
        if (target == null) {
            return -1;
        }
        final Object value = callSite.invoke(target);
        return value instanceof Number n ? n.intValue() : -1;
    }
}
