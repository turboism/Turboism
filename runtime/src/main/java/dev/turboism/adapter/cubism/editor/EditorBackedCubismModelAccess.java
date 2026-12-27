package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.NativeLabelColorAuthoring;
import dev.turboism.adapter.cubism.NativeLabelColorTarget;
import dev.turboism.adapter.cubism.edit.RuntimeEditSessionManager;
import dev.turboism.adapter.cubism.edit.RuntimeEditSessionProvider;
import dev.turboism.adapter.cubism.edit.RuntimeEditSessionService;
import dev.turboism.adapter.cubism.edit.VerifiedEditorEditSessionHost;
import dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge;
import dev.turboism.adapter.cubism.editor.deformer.NativeSkinningBridge;
import dev.turboism.adapter.cubism.editor.deformer.RuntimeDeformPathProvider;
import dev.turboism.adapter.cubism.editor.deformer.RuntimeSkinningProvider;
import dev.turboism.adapter.cubism.editor.history.EditorHistoryPort;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge;
import dev.turboism.adapter.cubism.editor.model.RuntimeModelTemplateProvider;
import dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncBridge;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsBakeBridge;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.adapter.cubism.editor.transaction.RuntimeAuthoringTransactionProvider;
import dev.turboism.adapter.cubism.editor.transaction.RuntimeAuthoringTransactionService;
import dev.turboism.adapter.cubism.editor.transaction.VerifiedEditorAuthoringTransactionHost;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.model.RuntimeModelObjectCreateProvider;
import dev.turboism.adapter.cubism.warp.RuntimeWarpMirrorProvider;
import dev.turboism.adapter.cubism.warp.WarpMirrorRuntimeService;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorEditSelectionSelectorContract;
import dev.turboism.mapping.verification.selector.EditorEffectParameterGroupsReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorEffectParameterGroupsWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncBakeSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterDefinitionWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterValueWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorWarpMirrorSelectorContract;
import dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.mirror.WarpMirrorService;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.Canvas;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.ModelObjectCreateRequest;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBindingBatchOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingOperations;
import dev.turboism.sdk.cubism.model.ParameterDefinition;
import dev.turboism.sdk.cubism.model.ParameterDefinitions;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.RotationDeformers;
import dev.turboism.sdk.cubism.model.WarpDeformers;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.NativeLabelColorState;
import dev.turboism.ui.host.HostReadEpoch;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/** Generation-bound natural model view over one verified Editor modeling document. */
public final class EditorBackedCubismModelAccess
        implements CubismModelAccess,
                NativeLabelColorAuthoring,
                RuntimeModelObjectCreateProvider,
                RuntimeAuthoringTransactionProvider,
                RuntimeEditSessionProvider,
                RuntimeWarpMirrorProvider,
                RuntimeSkinningProvider,
                RuntimeModelTemplateProvider,
                RuntimeDeformPathProvider,
                dev.turboism.adapter.cubism.BorrowedModelRelease,
                AutoCloseable {

    private final VerifiedMemberResolver resolver;
    private final EditorModelGeneration modelGeneration;
    private final EditorParameterCombinedAccess combinedAccess;
    private final EditorParameterGroupsAccess parameterGroupsAccess;
    private final EditorDefaultKeyformLockAccess defaultKeyformLockAccess;
    private final EditorModelEditLevelAccess editLevelAccess;
    private final EditorModelTargetVersionAccess targetVersionAccess;
    private final EditorPartOpacityAccess partOpacityAccess;
    private final EditorAliasAccess aliasAccess;
    private final EditorPartStructureAccess partStructureAccess;
    private final EditorParameterStructureAccess parameterStructureAccess;
    private final EditorMorphTargetAccess morphTargetAccess;
    private final EditorModelProfileAccess modelProfileAccess;
    private final EditorObjectReadAccess objectReadAccess;
    private final EditorSelectionReadAccess selectionReadAccess;
    private final EditorObjectHierarchyEditAccess hierarchyEditAccess;
    private final EditorModelStatisticsAccess statisticsAccess;
    private final EditorHostConflictPolygonAccess conflictPolygonAccess;
    private final EditorPsdSnapshotAccess psdSnapshotAccess;
    private final VerifiedEditorAuthoringTransactionHost authoringHost;
    private final EditorAuthoringTransactionCoordinator authoringCoordinator;
    private final EditorAuthoringWriter authoringWriter;
    private final VerifiedEditorEditSessionHost editSessionHost;
    private final RuntimeEditSessionManager editSessionManager;
    /** Upper bound on retained parameter-position hints; an oversized table simply rescans. */
    private static final int PARAMETER_INDEX_HINTS = 512;
    /**
     * Position hints for the parameter table, so a repeated {@code find} (a parameter-palette drag
     * resolves the same id on every slider event) does not rescan every entry with two verified
     * invokes each. A hint is only a hint: it is used for the bound model and generation only and
     * its live id is re-checked before use, so a rebuilt, reordered or renamed table falls back to
     * the scan and rewrites the entry.
     */
    private final java.util.concurrent.ConcurrentMap<String, ParameterIndexHint> parameterIndexHints =
            new java.util.concurrent.ConcurrentHashMap<>();

    private final EditorNativeControlAppearanceAccess nativeControlAppearanceAccess;
    private final PhysicsAuthoringRuntime physicsAuthoringRuntime;
    private final NativeSkinningBridge skinningBridge;
    private final NativeModelTemplateBridge modelTemplateBridge;
    private final NativeDeformPathBridge deformPathBridge;
    private volatile java.util.function.BiConsumer<String, String> physicsCommitPublisher = (subject, label) -> {};
    private volatile dev.turboism.adapter.cubism.editor.physics.PhysicsBakeLifecycleEvents physicsBakeLifecycleEvents =
            new dev.turboism.adapter.cubism.editor.physics.PhysicsBakeLifecycleEvents();
    private volatile AnimationResourceLifecycleEvents animationResourceLifecycleEvents =
            new AnimationResourceLifecycleEvents();

    private final EditorDocumentReadAccess documentReadAccess;
    private final EditorModelInstanceAccess modelInstanceAccess;
    private final EditorRenderPixelsAccess renderPixelsAccess;
    private final EditorMocExportAccess mocExportAccess;
    private final EditorTextureAccess textureAccess;
    private final dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin;

    public EditorBackedCubismModelAccess(final VerifiedMemberResolver resolver, final String sessionIdentity) {
        this(resolver, sessionIdentity, null);
    }

    @Override
    public void close() {
        RuntimeException first = null;
        for (final AutoCloseable resource :
                new AutoCloseable[] {objectReadAccess, hierarchyEditAccess, documentReadAccess}) {
            try {
                resource.close();
            } catch (RuntimeException failure) {
                if (first == null) {
                    first = failure;
                } else {
                    first.addSuppressed(failure);
                }
            } catch (Exception failure) {
                final RuntimeException wrapped = new IllegalStateException("Editor model access close failed", failure);
                if (first == null) {
                    first = wrapped;
                } else {
                    first.addSuppressed(wrapped);
                }
            }
        }
        if (first != null) {
            throw first;
        }
    }

    public EditorBackedCubismModelAccess(
            final VerifiedMemberResolver resolver,
            final String sessionIdentity,
            final dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.modelGeneration = new EditorModelGeneration(
                resolver, Requirements.text(sessionIdentity, "sessionIdentity"), this::releaseUnboundBorrowedModel);
        this.authoringHost = new VerifiedEditorAuthoringTransactionHost(
                resolver,
                this::authoringNativeBinding,
                modelGeneration::generation,
                new EditorHistoryPort(() -> Optional.of(resolver), modelGeneration::generation));
        final java.util.concurrent.atomic.AtomicBoolean editScopeGate = new java.util.concurrent.atomic.AtomicBoolean();
        this.authoringCoordinator = new EditorAuthoringTransactionCoordinator(authoringHost, editScopeGate);
        this.authoringWriter =
                new CoordinatorAuthoringWriter(authoringCoordinator, resolver, this::authoringParticipationBinding);
        this.editSessionHost =
                new VerifiedEditorEditSessionHost(resolver, this::authoringNativeBinding, modelGeneration::generation);
        this.editSessionManager = new RuntimeEditSessionManager(editSessionHost, editScopeGate);
        this.combinedAccess =
                new EditorParameterCombinedAccess(resolver, this::requireCurrent, this::source, this.authoringWriter);
        this.parameterStructureAccess = new EditorParameterStructureAccess(
                resolver,
                this::requireCurrent,
                this.authoringCoordinator,
                this::authoringParticipationBinding,
                this.authoringWriter);
        this.parameterGroupsAccess =
                new EditorParameterGroupsAccess(resolver, this::requireCurrent, this.parameterStructureAccess);
        this.defaultKeyformLockAccess =
                new EditorDefaultKeyformLockAccess(resolver, this::requireCurrent, this.authoringWriter);
        this.editLevelAccess = new EditorModelEditLevelAccess(resolver, this::requireCurrent);
        this.targetVersionAccess = new EditorModelTargetVersionAccess(resolver, this::requireCurrent);
        this.partStructureAccess = new EditorPartStructureAccess(resolver, this::requireCurrent, this.authoringWriter);
        this.morphTargetAccess = new EditorMorphTargetAccess(resolver, this::requireCurrent, this.authoringWriter);
        this.hierarchyEditAccess = new EditorObjectHierarchyEditAccess(
                resolver, this::requireCurrent, this.authoringCoordinator, this::authoringParticipationBinding);

        this.physicsAuthoringRuntime =
                new PhysicsAuthoringRuntime(this.authoringWriter, resolver, this::publishPhysicsCommitted);
        this.documentReadAccess = new EditorDocumentReadAccess(
                resolver, this::requireCurrent, this.authoringCoordinator, this.physicsAuthoringRuntime);
        this.modelInstanceAccess = new EditorModelInstanceAccess(resolver, this::requireCurrent);
        this.mocExportAccess = new EditorMocExportAccess(resolver, this::requireCurrent);
        this.renderPixelsAccess = new EditorRenderPixelsAccess(resolver, this::requireCurrent);
        this.textureAccess = new EditorTextureAccess(
                resolver,
                this::requireCurrent,
                modelGeneration::generation,
                this.authoringCoordinator,
                this::authoringParticipationBinding);
        this.modelProfileAccess = new EditorModelProfileAccess(resolver, this::requireCurrent, this.authoringWriter);
        this.evaluatedJoin = evaluatedJoin;
        this.objectReadAccess = new EditorObjectReadAccess(
                resolver,
                this::requireCurrent,
                this.morphTargetAccess,
                this.evaluatedJoin,
                this.hierarchyEditAccess,
                this.authoringCoordinator,
                this::authoringParticipationBinding);
        this.partOpacityAccess = new EditorPartOpacityAccess(
                resolver,
                this::requireCurrent,
                this.partStructureAccess,
                this.morphTargetAccess,
                this.hierarchyEditAccess,
                this.authoringWriter,
                this.objectReadAccess.bindingReads());
        this.aliasAccess = new EditorAliasAccess(
                resolver, this::requireCurrent, this.objectReadAccess.bindingReads(), this.authoringWriter);
        this.statisticsAccess = new EditorModelStatisticsAccess(resolver, this::requireCurrent);
        this.conflictPolygonAccess = new EditorHostConflictPolygonAccess(resolver, this::requireCurrent);
        this.psdSnapshotAccess = new EditorPsdSnapshotAccess(resolver, this::requireCurrent);
        this.nativeControlAppearanceAccess =
                new EditorNativeControlAppearanceAccess(resolver, modelGeneration::mint, this.authoringWriter);
        this.selectionReadAccess = new EditorSelectionReadAccess(resolver);
        this.skinningBridge =
                new NativeSkinningBridge(resolver.hostClassLoader(), this.authoringWriter, this.authoringCoordinator);
        this.modelTemplateBridge = new NativeModelTemplateBridge(
                resolver.hostClassLoader(),
                resolver.admittedCubismVersion(),
                this.authoringWriter,
                this.authoringCoordinator);
        this.deformPathBridge =
                new NativeDeformPathBridge(resolver.hostClassLoader(), this.authoringWriter, this.authoringCoordinator);
    }

    @Override
    public AuthoringTransactionService authoringTransactions(final String pluginId) {
        final AuthoringTransactionService delegate =
                new RuntimeAuthoringTransactionService(authoringCoordinator, () -> authoringHost.binding(pluginId));
        return new AuthoringTransactionService() {
            @Override
            public void batchStoredSourceWrites(final Runnable work) {
                delegate.batchStoredSourceWrites(work);
            }

            @Override
            public <T> AuthoringTransactionResult<T> execute(
                    final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                Objects.requireNonNull(work, "work");
                // Suppress asynchronous parameter completion observers during grouped transactions
                // so batch sweeps do not trigger post-transaction partner drift or extra Undo entries.
                return delegate.execute(
                        options, () -> ParameterLifecycleCoordinator.runWithSuppressedCompletionObservers(work::run));
            }
        };
    }

    /**
     * Binds the session semantic event publisher for committed physics mutations.
     *
     * @param publisher callback receiving {@code (subjectId, label)} after a physics transaction commits
     */
    public void bindPhysicsCommitPublisher(final java.util.function.BiConsumer<String, String> publisher) {
        this.physicsCommitPublisher = publisher == null ? (subject, label) -> {} : publisher;
    }

    /**
     * Binds the semantic event publisher for committed edit-session mutations.
     *
     * @param publisher callback receiving each buffered operation after the session commits
     */
    public void bindEditSessionCommitPublisher(
            final dev.turboism.adapter.cubism.edit.EditSessionCommitPublisher publisher) {
        this.editSessionManager.bindCommitPublisher(publisher);
    }

    /**
     * Binds the session lifecycle event publisher for external edit-session transitions.
     *
     * @param events the lifecycle event publisher owned by the host session
     */
    public void bindEditSessionLifecycleEvents(
            final dev.turboism.adapter.cubism.edit.EditSessionLifecycleEvents events) {
        this.editSessionManager.bindLifecycleEvents(events);
    }

    /**
     * Binds the session lifecycle event publisher for authoring transactions.
     *
     * @param events the lifecycle event publisher owned by the host session
     */
    public void bindAuthoringTransactionLifecycleEvents(
            final dev.turboism.adapter.cubism.editor.transaction.AuthoringTransactionLifecycleEvents events) {
        this.authoringCoordinator.bindLifecycleEvents(events);
    }

    /**
     * Binds the session lifecycle event publisher for physics settings replacement.
     *
     * @param events the lifecycle event publisher owned by the host session
     */
    public void bindPhysicsSettingsLifecycleEvents(
            final dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents events) {
        this.documentReadAccess.bindPhysicsSettingsLifecycleEvents(events);
    }

    /**
     * Binds the session lifecycle event publisher for physics bake operations.
     *
     * @param events the lifecycle event publisher owned by the host session
     */
    public void bindPhysicsBakeLifecycleEvents(
            final dev.turboism.adapter.cubism.editor.physics.PhysicsBakeLifecycleEvents events) {
        this.physicsBakeLifecycleEvents = Objects.requireNonNull(events, "events");
    }

    /**
     * Binds the session lifecycle event publisher for model template operations.
     *
     * @param events the lifecycle event publisher owned by the host session
     */
    public void bindModelTemplateLifecycleEvents(
            final dev.turboism.adapter.cubism.editor.model.ModelTemplateLifecycleEvents events) {
        this.modelTemplateBridge.bindLifecycleEvents(events);
    }

    /**
     * Returns the canonical active model identity minted by {@link EditorModelGeneration},
     * matching {@code ModelTextures#sessionIdentity()} for cross-operation subscriber correlation.
     *
     * @return the canonical active model identity
     */
    public String currentModelIdentity() {
        return modelGeneration.mint().identity();
    }

    /**
     * Binds the session lifecycle event publisher for PSD texture replacement operations.
     *
     * @param events the lifecycle event publisher owned by the host session
     */
    public void bindPsdTextureReplaceLifecycleEvents(final PsdTextureReplaceLifecycleEvents events) {
        this.textureAccess.bindPsdTextureReplaceLifecycleEvents(events);
    }

    /**
     * Binds the session lifecycle event publisher for direct model-object structural writes.
     *
     * @param events the lifecycle event publisher owned by the host session
     */
    public void bindModelObjectLifecycleEvents(
            final dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents events) {
        final dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents checked =
                Objects.requireNonNull(events, "events");
        this.objectReadAccess.bindModelObjectLifecycleEvents(checked);
        this.partOpacityAccess.bindModelObjectLifecycleEvents(checked);
        this.aliasAccess.bindModelObjectLifecycleEvents(checked);
    }

    /**
     * Binds the session lifecycle event publisher for direct drawable mesh-edit operations.
     *
     * @param events the lifecycle event publisher owned by the host session
     */
    public void bindMeshEditLifecycleEvents(final dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents events) {
        this.objectReadAccess.bindMeshEditLifecycleEvents(Objects.requireNonNull(events, "events"));
    }

    /**
     * Binds the session lifecycle event publisher for texture-atlas mode and restoration writes.
     *
     * @param events the lifecycle event publisher owned by the host session
     */
    public void bindTextureAtlasLifecycleEvents(
            final dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents events) {
        this.textureAccess.bindTextureAtlasLifecycleEvents(events);
    }

    /**
     * Binds the session lifecycle event publisher for animation model replacement and resource-tree
     * operations.
     *
     * @param events the lifecycle event publisher owned by the host session
     */
    public void bindAnimationResourceLifecycleEvents(final AnimationResourceLifecycleEvents events) {
        final AnimationResourceLifecycleEvents nonNull = Objects.requireNonNull(events, "events");
        this.animationResourceLifecycleEvents = nonNull;
        this.documentReadAccess.bindAnimationResourceLifecycleEvents(nonNull);
    }

    /**
     * Returns the session lifecycle event publisher for animation model replacement and
     * resource-tree operations.
     *
     * @return the lifecycle publisher (defaults to a no-op instance until bound to a session broker)
     */
    public AnimationResourceLifecycleEvents animationResourceLifecycleEvents() {
        return animationResourceLifecycleEvents;
    }

    /**
     * Binds the session lifecycle event publisher for parameter and parameter-group structure
     * operations.
     *
     * @param events the lifecycle event publisher owned by the host session
     */
    public void bindParameterStructureLifecycleEvents(final ParameterStructureLifecycleEvents events) {
        this.parameterStructureAccess.bindLifecycleEvents(events);
    }

    /** Returns the authoring runtime shared with host-scoped physics simulator mutations. */
    public PhysicsAuthoringRuntime physicsAuthoringRuntime() {
        return physicsAuthoringRuntime;
    }

    private void publishPhysicsCommitted(final String subjectId, final String label) {
        physicsCommitPublisher.accept(subjectId, label);
    }

    /**
     * Whether an authoring transaction ambient scope is open on the calling thread. Writes that
     * cannot join the ambient scope consult this to refuse instead of creating a detached Undo
     * group the root transaction cannot roll back.
     */
    public boolean ambientAuthoringScopeActive() {
        return authoringCoordinator.ambientScopeActive();
    }

    /**
     * Returns the connection's authoring write envelope so verified adapters outside this package
     * (such as the texture-atlas layout provider) can join an active ambient authoring transaction.
     */
    public EditorAuthoringWriter authoringWriter() {
        return authoringWriter;
    }

    /**
     * Whether this connection's verified evidence admits the live selection read.
     * When false the snapshot seam reports an honest empty selection instead of
     * reflecting into the Editor.
     */
    public boolean selectionReadAuthorized() {
        return selectionReadAccess.authorized();
    }

    /**
     * Reads the live Editor object selection for the session snapshot seam. Runs on the
     * Editor host thread; failures propagate rather than masquerading as an empty
     * selection.
     */
    public dev.turboism.adapter.cubism.HostSnapshotSource.HostSelection readHostSelection() {
        if (!selectionReadAuthorized()) {
            throw new UnsupportedOperationException("Editor selection reads require exact verified host evidence.");
        }
        return EditorHostThread.dispatch("Cubism Selection", selectionReadAccess::currentSelection);
    }

    @Override
    public dev.turboism.sdk.cubism.skinning.SkinningService skinningService() {
        return skinningBridge;
    }

    @Override
    public dev.turboism.sdk.cubism.template.ModelTemplateService modelTemplateService() {
        return modelTemplateBridge;
    }

    @Override
    public dev.turboism.sdk.cubism.deformpath.DeformPathService deformPathService() {
        return deformPathBridge;
    }

    /**
     * Returns the session-bound Model Template bridge so verified file commands can apply a
     * user-chosen {@code .cmo3} template file through the connection's authoring writer.
     *
     * @return the session-bound {@link NativeModelTemplateBridge}
     */
    public NativeModelTemplateBridge modelTemplateBridge() {
        return modelTemplateBridge;
    }

    @Override
    public WarpMirrorService warpMirrorService(final String pluginId) {
        final String owner = Objects.requireNonNull(pluginId, "pluginId").strip();
        if (owner.isEmpty()) {
            throw new IllegalArgumentException("pluginId must not be blank");
        }
        if (!resolver.authorizesFeature(
                EditorWarpMirrorSelectorContract.ADAPTER_SLICE_ID,
                EditorWarpMirrorSelectorContract.CAPABILITY_ID,
                EditorWarpMirrorSelectorContract.REQUIRED_ALIASES)) {
            return WarpMirrorService.unavailable();
        }
        return new WarpMirrorRuntimeService(new EditorWarpMirrorAccess(
                resolver,
                objectReadAccess,
                () -> {
                    final BoundModel value = modelGeneration.mint();
                    return new EditorWarpMirrorAccess.NativeBinding(
                            value.identity(), value.generation(), value.source(), value.model());
                },
                authoringCoordinator,
                () -> authoringHost
                        .binding(owner)
                        .orElseThrow(
                                () -> new IllegalStateException("Warp mirror authoring binding is unavailable."))));
    }

    @Override
    public dev.turboism.sdk.cubism.edit.EditSessionService editSessions(
            final String pluginId,
            final java.util.function.Supplier<Optional<dev.turboism.sdk.cubism.id.DocumentId>> activeDocumentId) {
        return new RuntimeEditSessionService(editSessionManager, editSessionHost, pluginId, activeDocumentId);
    }

    @Override
    public CubismModel active() {
        final BoundModel binding = modelGeneration.mint();
        return new EditorModel(binding.identity(), binding.modelId(), binding.source(), binding.model());
    }

    /**
     * The identity of the currently bound verified modeling document and model, for trusted
     * runtime consumers that must correlate a captured selection with the executing live
     * binding. Fails when no verified modeling document and model are active; not a
     * plugin-facing API.
     */
    public String currentBindingIdentity() {
        return modelGeneration.mint().identity();
    }

    @Override
    public void requireCreateSupported(final ModelObjectCreateRequest request) {
        hierarchyEditAccess.requireCreateSupported(request);
    }

    @Override
    public ModelObjectReference createModelObject(
            final CubismModel activeModel, final ModelObjectCreateRequest request) {
        hierarchyEditAccess.requireCreateSupported(request);
        if (!(activeModel instanceof EditorModel editorModel)) {
            throw new IllegalStateException("Cubism model reference is stale for the active Editor model generation.");
        }
        editorModel.current();
        final CreateParent parent = createParent(editorModel, request.parent());
        final EditorObjectHierarchyEditAccess.CreatedSource created;
        if (request instanceof ModelObjectCreateRequest.Part part) {
            created = hierarchyEditAccess.createPartSource(
                    editorModel.identity, editorModel.source, editorModel.model, part.name(), parent.source(), -1);
        } else if (request instanceof ModelObjectCreateRequest.ArtMesh artMesh) {
            created = hierarchyEditAccess.createArtMeshSource(
                    editorModel.identity,
                    editorModel.source,
                    editorModel.model,
                    artMesh.name(),
                    parent.source(),
                    parent.deformer(),
                    -1,
                    artMesh.geometry());
        } else if (request instanceof ModelObjectCreateRequest.ArtPath artPath) {
            created = hierarchyEditAccess.createArtPathSource(
                    editorModel.identity,
                    editorModel.source,
                    editorModel.model,
                    artPath.name(),
                    parent.source(),
                    parent.deformer(),
                    -1,
                    artPath.geometry());
        } else if (request instanceof ModelObjectCreateRequest.WarpDeformer warp) {
            created = hierarchyEditAccess.createWarpSource(
                    editorModel.identity,
                    editorModel.source,
                    editorModel.model,
                    warp.name(),
                    parent.source(),
                    parent.deformer(),
                    -1,
                    warp.grid());
        } else if (request instanceof ModelObjectCreateRequest.RotationDeformer rotation) {
            created = hierarchyEditAccess.createRotationSource(
                    editorModel.identity,
                    editorModel.source,
                    editorModel.model,
                    rotation.name(),
                    parent.source(),
                    parent.deformer(),
                    -1,
                    rotation.form());
        } else if (request instanceof ModelObjectCreateRequest.Glue glue) {
            if (glue.drawableA().equals(glue.drawableB())) {
                throw new IllegalArgumentException("Glue targets drawableA and drawableB must be distinct ArtMeshes.");
            }
            final Object drawableASource = EditorNativeSources.nativeSourceOf(
                    editorModel.drawables().find(glue.drawableA()), "Glue drawableA");
            final Object drawableBSource = EditorNativeSources.nativeSourceOf(
                    editorModel.drawables().find(glue.drawableB()), "Glue drawableB");
            created = hierarchyEditAccess.createGlueSource(
                    editorModel.identity,
                    editorModel.source,
                    editorModel.model,
                    glue.name(),
                    drawableASource,
                    drawableBSource);
        } else {
            throw new IllegalArgumentException("Unsupported model-object create request: "
                    + request.getClass().getName());
        }
        editorModel.current();
        return new ModelObjectReference(request.kind(), created.id());
    }

    private CreateParent createParent(final EditorModel model, final Optional<ModelObjectReference> requestedParent) {
        if (requestedParent.isEmpty()) return new CreateParent(null, false);
        final ModelObjectReference parent = requestedParent.orElseThrow();
        final Object view =
                switch (parent.kind()) {
                    case PART -> model.parts().find(new PartId(parent.id()));
                    case ART_MESH -> throw new IllegalArgumentException("an ArtMesh cannot be used as a parent");
                    case ART_PATH -> throw new IllegalArgumentException("an ArtPath cannot be used as a parent");
                    case GLUE -> throw new IllegalArgumentException("a Glue cannot be used as a parent");
                    case ALIAS -> throw new IllegalArgumentException("an Alias cannot be used as a parent");
                    case WARP_DEFORMER -> model.warpDeformers().find(new DeformerId(parent.id()));
                    case ROTATION_DEFORMER -> model.rotationDeformers().find(new DeformerId(parent.id()));
                };
        if (!(view instanceof EditorNativeObjectRef nativeRef)) {
            throw new IllegalStateException("The create parent is not bound to the active Editor model generation.");
        }
        return new CreateParent(nativeRef.nativeSource(), parent.kind() != ModelObjectKind.PART);
    }

    private EditorAuthoringTransactionCoordinator.Binding authoringParticipationBinding() {
        return authoringHost
                .binding("runtime.editor-model")
                .orElseThrow(() -> new IllegalStateException("Editor authoring binding is unavailable"));
    }

    private VerifiedEditorAuthoringTransactionHost.NativeBinding authoringNativeBinding() {
        final BoundModel binding = modelGeneration.mint();
        return new VerifiedEditorAuthoringTransactionHost.NativeBinding(
                binding.identity(), binding.generation(), binding.document(), binding.source(), binding.model());
    }

    /**
     * Drops borrowed Core state and cached Editor selection mappings after a project close or
     * model rebind. Editor CModel identity cannot prove ownership of a Core CubismModel; a future
     * verified acquisition path must rebind it.
     */
    @Override
    public void releaseUnboundBorrowedModel() {
        if (selectionReadAccess != null) {
            selectionReadAccess.clearCache();
        }
        try {
            if (evaluatedJoin != null) {
                evaluatedJoin.releaseBorrowedModelWhenIdle();
            }
        } catch (RuntimeException releaseFailure) {
            // A best-effort release must not break the project-file lifecycle listener.
        }
    }

    private dev.turboism.sdk.cubism.core.MocInfo mocInfo() {
        if (evaluatedJoin == null) {
            throw new IllegalStateException("Cubism MOC metadata is unavailable: no Core evaluated join is installed.");
        }
        return evaluatedJoin.mocInfo(modelGeneration.mint().identity());
    }

    private void setParameterValue(
            final String expectedIdentity, final Object expectedModel, final ParameterId id, final float value) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("value must be finite");
        }
        if (!resolver.authorizesFeature(
                EditorParameterValueWriteSelectorContract.ADAPTER_SLICE_ID,
                EditorParameterValueWriteSelectorContract.CAPABILITY_ID,
                EditorParameterValueWriteSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Parameter value editing is unavailable without exact verified host evidence.");
        }
        final BoundModel currentBinding = modelGeneration.requireCurrent(expectedIdentity, expectedModel);

        final ParameterBinding parameterBinding = parameter(expectedModel, id);
        final float oldValue =
                number(resolver.invoke("cubism.editor-model.parameter.value", parameterBinding.parameter()));
        final Object source = resolver.invoke("cubism.editor-model.parameter.source", parameterBinding.parameter());
        final float minimum = number(resolver.invoke("cubism.editor-model.parameter-source.minimum", source));
        final float maximum = number(resolver.invoke("cubism.editor-model.parameter-source.maximum", source));
        final float expectedValue = Math.max(minimum, Math.min(value, maximum));
        if (Float.compare(oldValue, expectedValue) == 0) {
            return;
        }

        if (!resolver.authorizesFeature(
                "adapter.editor-model.readwrite",
                "cubism.editor-history.read",
                EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
            setParameterValueWithoutHistory(expectedIdentity, expectedModel, id, source, expectedValue);
            return;
        }

        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object mainFrame = resolver.invoke("cubism.editor-model.app-controller.main-frame", app);
        final Object palette = resolver.invoke("cubism.editor-model.main-frame.parameter-palette", mainFrame);
        final Object paletteView = resolver.invoke("cubism.editor-model.parameter-palette.view", palette);
        final Object operation = resolver.invoke("cubism.editor-model.parameter-palette-view.operation", paletteView);
        final Object parameterSet = resolver.invoke("cubism.editor-model.model.parameter-set", expectedModel);
        final EditorAuthoringTransactionCoordinator.Binding participation = authoringParticipationBinding();
        final String operationId = "cubism.parameter.set-value";
        final String label = "Turboism: Set Parameter Value";
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Set parameter " + id.value(),
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.turboism(participation.pluginId(), operationId),
                List.of(new HistoryTarget("PARAMETER", Optional.of(id.value()), Optional.empty())),
                List.of(HistoryChange.set(0, "value", Float.toString(oldValue), Float.toString(expectedValue))),
                Optional.empty(),
                Optional.empty());

        authoringCoordinator.mutate(
                participation,
                new EditorUndoContribution(
                                operationId,
                                currentBinding.identity() + ":parameter:" + id.value(),
                                label,
                                (edit, transactionLabel) -> {
                                    final Object parameterUndo = resolver.construct(
                                            "cubism.editor-model.simple-undo.create",
                                            transactionLabel,
                                            parameterSet,
                                            null);
                                    final Object accepted = resolver.invoke(
                                            "cubism.editor-model.undo.add", edit, parameterUndo, Boolean.TRUE);
                                    if (!(accepted instanceof Boolean admitted) || !admitted) {
                                        throw new IllegalStateException(
                                                "Cubism rejected the Editor Parameter Undo entry.");
                                    }
                                },
                                () -> resolver.invoke(
                                        "cubism.editor-model.parameter-operation.set-value",
                                        operation,
                                        source,
                                        Float.valueOf(expectedValue)),
                                () -> Float.compare(
                                                number(resolver.invoke(
                                                        "cubism.editor-model.parameter.value",
                                                        parameter(expectedModel, id)
                                                                .parameter())),
                                                expectedValue)
                                        == 0,
                                () -> resolver.invoke(
                                        "cubism.editor-model.parameter-operation.set-value",
                                        operation,
                                        source,
                                        Float.valueOf(oldValue)),
                                () -> Float.compare(
                                                number(resolver.invoke(
                                                        "cubism.editor-model.parameter.value",
                                                        parameter(expectedModel, id)
                                                                .parameter())),
                                                oldValue)
                                        == 0,
                                EnumSet.of(
                                        EditorRefreshRequirement.PARAMETER_PALETTE,
                                        EditorRefreshRequirement.CANVAS,
                                        EditorRefreshRequirement.MARK_DIRTY),
                                detail)
                        .withCaptureAfter(() -> {
                            requireCurrent(expectedIdentity, expectedModel);
                            final float actual = number(resolver.invoke(
                                    "cubism.editor-model.parameter.value",
                                    parameter(expectedModel, id).parameter()));
                            return new HistoryEntryDetail(
                                    detail.summary(),
                                    HistoryAction.DetailLevel.FULL,
                                    detail.origin(),
                                    detail.targets(),
                                    List.of(HistoryChange.set(
                                            0, "value", Float.toString(oldValue), Float.toString(actual))),
                                    Optional.empty(),
                                    Optional.empty());
                        }));

        requireCurrent(expectedIdentity, expectedModel);
        final float finalValue = number(resolver.invoke(
                "cubism.editor-model.parameter.value",
                parameter(expectedModel, id).parameter()));
        if (Float.compare(finalValue, expectedValue) != 0) {
            throw new IllegalStateException("Editor parameter value postcondition failed.");
        }
    }

    private void setParameterValueWithoutHistory(
            final String expectedIdentity,
            final Object expectedModel,
            final ParameterId id,
            final Object source,
            final float expectedValue) {
        EditorHostThread.requireHostThread("Parameter.setValue");
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object parameterSet = resolver.invoke("cubism.editor-model.model.parameter-set", expectedModel);
        final Object mainFrame = resolver.invoke("cubism.editor-model.app-controller.main-frame", app);
        final Object palette = resolver.invoke("cubism.editor-model.main-frame.parameter-palette", mainFrame);
        final Object paletteView = resolver.invoke("cubism.editor-model.parameter-palette.view", palette);
        final Object operation = resolver.invoke("cubism.editor-model.parameter-palette-view.operation", paletteView);
        if (authoringCoordinator.ambientScopeActive()) {
            final float oldValue = number(resolver.invoke(
                    "cubism.editor-model.parameter.value",
                    parameter(expectedModel, id).parameter()));
            authoringWriter.apply(EditorAuthoringWrite.of(
                            "turboism.cubism.parameter.set-value", "Turboism: Set Parameter Value")
                    .subject(expectedIdentity + ":parameter:" + id.value())
                    .refusalLabel("Parameter.setValue")
                    .admit((edit, transactionLabel) -> {
                        final Object parameterUndo = resolver.construct(
                                "cubism.editor-model.simple-undo.create", transactionLabel, parameterSet, null);
                        EditorAuthoringWrite.requireUndoAccepted(
                                resolver.invoke("cubism.editor-model.undo.add", edit, parameterUndo, Boolean.TRUE),
                                "Editor Parameter");
                    })
                    .mutate(() -> resolver.invoke(
                            "cubism.editor-model.parameter-operation.set-value",
                            operation,
                            source,
                            Float.valueOf(expectedValue)))
                    .verifyApplied(() -> Float.compare(
                                    number(resolver.invoke(
                                            "cubism.editor-model.parameter.value",
                                            parameter(expectedModel, id).parameter())),
                                    expectedValue)
                            == 0)
                    .compensate(() -> resolver.invoke(
                            "cubism.editor-model.parameter-operation.set-value",
                            operation,
                            source,
                            Float.valueOf(oldValue)))
                    .restored(() -> Float.compare(
                                    number(resolver.invoke(
                                            "cubism.editor-model.parameter.value",
                                            parameter(expectedModel, id).parameter())),
                                    oldValue)
                            == 0)
                    .refresh(EnumSet.of(
                            EditorRefreshRequirement.PARAMETER_PALETTE,
                            EditorRefreshRequirement.CANVAS,
                            EditorRefreshRequirement.MARK_DIRTY))
                    .build());
        } else {
            final Object document = resolver.invoke("cubism.editor-model.app-controller.current-document", app);
            final Object editMode = resolver.invoke("cubism.editor-model.modeling-document.edit-mode", document);
            final Object undo =
                    resolver.invoke("cubism.editor-model.edit-mode.begin", editMode, "Turboism: Set Parameter Value");
            boolean completed = false;
            try {
                final Object parameterUndo = resolver.construct(
                        "cubism.editor-model.simple-undo.create", "Turboism: Set Parameter Value", parameterSet, null);
                resolver.invoke("cubism.editor-model.undo.add", undo, parameterUndo, Boolean.TRUE);
                final Object completePack = resolver.invoke("cubism.editor-model.app-controller.complete-pack", app);
                resolver.invoke(
                        "cubism.editor-model.parameter-operation.set-value",
                        operation,
                        source,
                        Float.valueOf(expectedValue));
                resolver.invoke("cubism.editor-model.complete-pack.update-parameter", completePack, Boolean.FALSE);
                resolver.invoke("cubism.editor-model.complete-pack.repaint-canvas", completePack, Boolean.TRUE);
                resolver.invoke("cubism.editor-model.modeling-document.mark-dirty", document);
                completed = true;
            } finally {
                resolver.invoke("cubism.editor-model.edit-mode.end", editMode, Boolean.valueOf(!completed), null);
            }
        }
        requireCurrent(expectedIdentity, expectedModel);
        final float finalValue = number(resolver.invoke(
                "cubism.editor-model.parameter.value",
                parameter(expectedModel, id).parameter()));
        if (Float.compare(finalValue, expectedValue) != 0) {
            throw new IllegalStateException("Editor parameter value postcondition failed.");
        }
    }

    private void updateParameterDefinition(
            final String expectedIdentity,
            final Object expectedModel,
            final ParameterId currentId,
            final ParameterDefinition definition) {
        Objects.requireNonNull(definition, "definition");
        if (!resolver.authorizesFeature(
                EditorParameterDefinitionWriteSelectorContract.ADAPTER_SLICE_ID,
                EditorParameterDefinitionWriteSelectorContract.CAPABILITY_ID,
                EditorParameterDefinitionWriteSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Parameter definition editing is unavailable without exact verified host evidence.");
        }
        requireCurrent(expectedIdentity, expectedModel);
        final ParameterBinding parameterBinding = parameter(expectedModel, currentId);
        final Object source = resolver.invoke("cubism.editor-model.parameter.source", parameterBinding.parameter());
        final ParameterDefinition current = definition(source, currentId);
        if (current.equals(definition)) {
            return;
        }
        if (!(definition.minimumValue() < definition.maximumValue())) {
            throw new IllegalArgumentException("Editor parameter definition requires minimum < maximum.");
        }

        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object mainFrame = resolver.invoke("cubism.editor-model.app-controller.main-frame", app);
        final Object palette = resolver.invoke("cubism.editor-model.main-frame.parameter-palette", mainFrame);
        final Object paletteView = resolver.invoke("cubism.editor-model.parameter-palette.view", palette);
        final Object operation = resolver.invoke("cubism.editor-model.parameter-palette-view.operation", paletteView);
        final Object propertyEditor =
                resolver.invokeStatic("cubism.editor-model.parameter-operation.property-editor", operation);
        final Object validator = resolver.invokeStatic("cubism.editor-model.parameter-operation.validator", operation);
        final Object helper = resolver.readStaticField("cubism.editor-model.parameter-helper.instance");

        if (!current.id().equals(definition.id())
                && !booleanValue(
                        resolver.invoke(
                                "cubism.editor-model.parameter-validator.valid-id",
                                validator,
                                definition.id().value()),
                        "Editor parameter ID validation is unavailable.")) {
            throw new IllegalArgumentException(
                    "Editor rejected the parameter ID: " + definition.id().value());
        }
        final Object parameterGuid = resolver.invoke("cubism.editor-model.parameter-source.guid", source);
        if (booleanValue(
                resolver.invoke(
                        "cubism.editor-model.parameter-validator.keys-outside-range",
                        validator,
                        parameterGuid,
                        Float.valueOf(definition.minimumValue()),
                        Float.valueOf(definition.maximumValue())),
                "Editor parameter range validation is unavailable.")) {
            throw new IllegalStateException("The requested range would exclude existing parameter keys.");
        }

        final boolean desiredMorphTarget = definition.type() == ParameterType.BLEND_SHAPE;
        final boolean typeChanged = current.type() != definition.type();
        if (typeChanged) {
            if (!booleanValue(
                    resolver.invoke(
                            "cubism.editor-model.parameter-validator.supports-type",
                            validator,
                            Boolean.valueOf(desiredMorphTarget)),
                    "Editor parameter type capability is unavailable.")) {
                throw new IllegalStateException(
                        "The active Editor target does not support the requested parameter type.");
            }
            if (hasParameterBindings(source)) {
                throw new IllegalStateException(
                        "Cannot change Blend Shape because the parameter is bound to one or more model" + " objects.");
            }
            if (desiredMorphTarget
                    && !booleanValue(
                            resolver.invoke(
                                    "cubism.editor-model.parameter-helper.morph-target-eligible", helper, source),
                            "Editor morph-target eligibility is unavailable.")) {
                throw new IllegalStateException("The parameter's effect-group role blocks Blend Shape conversion.");
            }
            if (booleanValue(
                    resolver.invoke(
                            "cubism.editor-model.parameter-validator.reject-type-change",
                            validator,
                            source,
                            Boolean.valueOf(desiredMorphTarget),
                            Boolean.FALSE),
                    "Editor parameter type validation is unavailable.")) {
                throw new IllegalStateException("The Editor rejected the requested parameter type change.");
            }
        }
        if (current.repeat() != definition.repeat()) {
            if (!booleanValue(
                    resolver.invoke(
                            "cubism.editor-model.parameter-validator.allow-repeat",
                            validator,
                            source,
                            Boolean.valueOf(definition.repeat())),
                    "Editor parameter repeat validation is unavailable.")) {
                throw new IllegalStateException("The Editor rejected the requested repeat setting.");
            }
        }

        if (booleanValue(
                resolver.invoke(
                        "cubism.editor-model.parameter-validator.default-change-affects-morph-target",
                        validator,
                        source,
                        Float.valueOf(definition.defaultValue())),
                "Editor morph-target default validation is unavailable.")) {
            throw new IllegalStateException("Changing this default would affect existing morph-target keyforms.");
        }

        if (authoringCoordinator.ambientScopeActive()) {
            final Object parameterSet = resolver.invoke("cubism.editor-model.model.parameter-set", expectedModel);
            final boolean currentMorphTarget = current.type() == ParameterType.BLEND_SHAPE;
            authoringWriter.apply(EditorAuthoringWrite.of(
                            "turboism.cubism.parameter.update-definition", "Turboism: Update Parameter Definition")
                    .subject(expectedIdentity + ":parameter:" + currentId.value())
                    .refusalLabel("Parameter.updateDefinition")
                    .admit((edit, transactionLabel) -> {
                        final Object parameterUndo = resolver.construct(
                                "cubism.editor-model.simple-undo.create", transactionLabel, parameterSet, null);
                        EditorAuthoringWrite.requireUndoAccepted(
                                resolver.invoke("cubism.editor-model.undo.add", edit, parameterUndo, Boolean.TRUE),
                                "Editor Parameter Definition");
                    })
                    .mutate(() -> applyParameterDefinition(
                            operation, propertyEditor, source, definition, typeChanged, desiredMorphTarget))
                    .verifyApplied(() -> definition(source, definition.id()).equals(definition))
                    .compensate(() -> applyParameterDefinition(
                            operation, propertyEditor, source, current, typeChanged, currentMorphTarget))
                    .restored(() -> definition(source, current.id()).equals(current))
                    .refresh(EnumSet.of(
                            EditorRefreshRequirement.PARAMETER_STRUCTURE,
                            EditorRefreshRequirement.CANVAS,
                            EditorRefreshRequirement.MARK_DIRTY))
                    .afterCommit(() -> refreshDefinitionUi(operation))
                    .build());
        } else {
            applyParameterDefinition(operation, propertyEditor, source, definition, typeChanged, desiredMorphTarget);
            refreshDefinitionUi(operation);
        }
        requireCurrent(expectedIdentity, expectedModel);
    }

    private void applyParameterDefinition(
            final Object operation,
            final Object propertyEditor,
            final Object source,
            final ParameterDefinition targetDefinition,
            final boolean typeChanged,
            final boolean desiredMorphTarget) {
        final Object refreshCallback =
                resolver.construct("cubism.editor-model.parameter-refresh-callback.create", operation);
        final Object updated = resolver.invoke(
                "cubism.editor-model.parameter-property-editor.update-definition",
                propertyEditor,
                source,
                targetDefinition.name(),
                Float.valueOf(targetDefinition.minimumValue()),
                Float.valueOf(targetDefinition.maximumValue()),
                Float.valueOf(targetDefinition.defaultValue()),
                targetDefinition.id().value(),
                Boolean.valueOf(targetDefinition.repeat()),
                Boolean.valueOf(typeChanged),
                Boolean.valueOf(desiredMorphTarget),
                refreshCallback);
        if (!booleanValue(updated, "Editor parameter definition update is unavailable.")) {
            throw new IllegalStateException("The Editor rejected the parameter definition update.");
        }
        resolver.invoke("cubism.editor-model.parameter-property-editor.rebuild-keep-value", propertyEditor);
    }

    private Object source(final Object model, final ParameterId id) {
        return resolver.invoke(
                "cubism.editor-model.parameter.source", parameter(model, id).parameter());
    }

    private ParameterDefinition definition(final Object source, final ParameterId id) {
        final Object rawName = resolver.invoke("cubism.editor-model.parameter-source.name", source);
        if (!(rawName instanceof String name) || name.isBlank()) {
            throw unavailable("Editor parameter name is invalid.");
        }
        final boolean morphTarget = booleanValue(
                resolver.invoke("cubism.editor-model.parameter-source.morph-target", source),
                "Editor parameter type is invalid.");
        return new ParameterDefinition(
                id,
                name,
                number(resolver.invoke("cubism.editor-model.parameter-source.minimum", source)),
                number(resolver.invoke("cubism.editor-model.parameter-source.default", source)),
                number(resolver.invoke("cubism.editor-model.parameter-source.maximum", source)),
                morphTarget ? ParameterType.BLEND_SHAPE : ParameterType.NORMAL,
                booleanValue(
                        resolver.invoke("cubism.editor-model.parameter-source.repeat", source),
                        "Editor parameter repeat flag is invalid."));
    }

    private boolean hasParameterBindings(final Object source) {
        final Object modelSource = resolver.invoke("cubism.editor-model.parameter-source.model-source", source);
        final Object parameterGuid = resolver.invoke("cubism.editor-model.parameter-source.guid", source);
        final Object rawObjects = resolver.invoke("cubism.editor-model.model-source.all-objects", modelSource);
        if (!(rawObjects instanceof Iterable<?> objects)) {
            throw unavailable("Editor parameter binding collection is unavailable.");
        }
        for (Object object : objects) {
            if (!resolver.isInstance("cubism.editor-model.parameter-controllable.class", object)) {
                throw unavailable("Editor parameter binding object is invalid.");
            }
            final Object keyformGrid =
                    resolver.invoke("cubism.editor-model.parameter-controllable.keyform-grid", object);
            if (booleanValue(
                    resolver.invoke("cubism.editor-model.keyform-grid.contains-parameter", keyformGrid, parameterGuid),
                    "Editor keyform binding state is unavailable.")) {
                return true;
            }
            final Object morphTargetSet =
                    resolver.invoke("cubism.editor-model.parameter-controllable.morph-target-set", object);
            if (booleanValue(
                    resolver.invoke(
                            "cubism.editor-model.morph-target-set.contains-parameter", morphTargetSet, parameterGuid),
                    "Editor morph-target binding state is unavailable.")) {
                return true;
            }
        }
        return false;
    }

    private void refreshDefinitionUi(final Object operation) {
        resolver.invoke("cubism.editor-model.parameter-operation.refresh", operation, Boolean.TRUE);
    }

    private void requireCurrent(final String expectedIdentity, final Object expectedModel) {
        modelGeneration.requireCurrent(expectedIdentity, expectedModel);
    }

    private Iterable<?> nativeParameters(final Object model) {
        final Object set = resolver.invoke("cubism.editor-model.model.parameter-set", model);
        final Object raw = resolver.invoke("cubism.editor-model.parameter-set.parameters", set);
        if (!(raw instanceof Iterable<?> iterable)) {
            throw unavailable("Editor parameter collection is unavailable.");
        }
        return iterable;
    }

    private List<ParameterBinding> parameters(final Object model) {
        final Iterable<?> iterable = nativeParameters(model);
        final List<ParameterBinding> values = new ArrayList<>();
        // No uniqueness hard-check: verified host evidence shows CParameterSet stores CParameter
        // entries in a plain CArrayList without any id-uniqueness constraint, and real Editor
        // models can contain duplicate parameter ids. Duplicates are preserved in stable order;
        // find/findById semantics return the first match and all() returns every entry.
        for (Object parameter : iterable) {
            final Object rawId = resolver.invoke("cubism.editor-model.parameter.id", parameter);
            final String id = text(resolver.invoke("cubism.editor-model.id.value", rawId));
            values.add(new ParameterBinding(id, parameter, values.size()));
        }
        return List.copyOf(values);
    }

    private ParameterDefinitions parameterDefinitions(final String identity, final Object model) {
        requireCurrent(identity, model);
        return new ParameterDefinitions() {
            @Override
            public List<ParameterDefinition> all() {
                requireCurrent(identity, model);
                return parameters(model).stream()
                        .map(value -> definition(
                                resolver.invoke("cubism.editor-model.parameter.source", value.parameter()),
                                new ParameterId(value.id())))
                        .toList();
            }

            @Override
            public ParameterDefinition find(final ParameterId id) {
                Objects.requireNonNull(id, "id");
                requireCurrent(identity, model);
                final ParameterBinding value = parameter(model, id);
                return definition(resolver.invoke("cubism.editor-model.parameter.source", value.parameter()), id);
            }
        };
    }

    private ParameterBinding parameter(final Object model, final ParameterId id) {
        final Iterable<?> iterable = nativeParameters(model);
        final int hinted = hintedIndex(model, id.value());
        if (hinted >= 0 && iterable instanceof List<?> list && hinted < list.size()) {
            final Object candidate = list.get(hinted);
            if (hasId(candidate, id.value())) return new ParameterBinding(id.value(), candidate, hinted);
        }
        int index = 0;
        for (Object parameter : iterable) {
            if (hasId(parameter, id.value())) {
                rememberIndex(model, id.value(), index);
                return new ParameterBinding(id.value(), parameter, index);
            }
            index++;
        }
        throw new NoSuchElementException("Cubism parameter is absent: " + id.value());
    }

    private boolean hasId(final Object parameter, final String id) {
        final Object rawId = resolver.invoke("cubism.editor-model.parameter.id", parameter);
        return id.equals(text(resolver.invoke("cubism.editor-model.id.value", rawId)));
    }

    /** @return a hinted position for {@code id} in {@code model}, or {@code -1} when there is none. */
    private int hintedIndex(final Object model, final String id) {
        final ParameterIndexHint hint = parameterIndexHints.get(id);
        if (hint == null) return -1;
        return hint.matches(model, modelGeneration.generation()) ? hint.index() : -1;
    }

    private void rememberIndex(final Object model, final String id, final int index) {
        if (parameterIndexHints.size() >= PARAMETER_INDEX_HINTS) parameterIndexHints.clear();
        parameterIndexHints.put(
                id, new ParameterIndexHint(new WeakReference<>(model), modelGeneration.generation(), index));
    }

    private static String text(final Object value) {
        if (!(value instanceof String text) || text.isBlank()) {
            throw unavailable("Verified Editor identity is unavailable.");
        }
        return text;
    }

    private static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    @Override
    public NativeLabelColorState readNativeLabelColor(final NativeLabelColorTarget target) {
        return nativeControlAppearanceAccess.readNativeLabelColor(target);
    }

    @Override
    public void setNativeLabelColor(final NativeLabelColorTarget target, final NativeLabelColor color) {
        nativeControlAppearanceAccess.setNativeLabelColor(target, color);
    }

    private final class EditorModel implements CubismModel {
        private final String identity;
        private final String modelId;
        private final Object source;
        private final Object model;

        private EditorModel(final String identity, final String modelId, final Object source, final Object model) {
            this.identity = identity;
            this.modelId = modelId;
            this.source = source;
            this.model = model;
        }

        private void current() {
            requireCurrent(identity, model);
        }

        @Override
        public ModelId id() {
            current();
            return new ModelId(modelId);
        }

        @Override
        public String name() {
            current();
            final Object value = resolver.invoke("cubism.editor-model.model-source.name", source);
            if (value == null) return modelId;
            if (!(value instanceof String text)) {
                throw unavailable("Editor model name is invalid.");
            }
            return text.isBlank() ? modelId : text;
        }

        @Override
        public void setName(final String name) {
            modelProfileAccess.setName(identity, source, model, name);
        }

        @Override
        public dev.turboism.sdk.cubism.model.ModelProfile profile() {
            return modelProfileAccess.profile(identity, source, model);
        }

        @Override
        public ParameterDefinitions parameterDefinitions() {
            return EditorBackedCubismModelAccess.this.parameterDefinitions(identity, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.ModelStatistics statistics() {
            current();
            return statisticsAccess.statistics(identity, source, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.HostConflictPolygonReport hostConflictPolygons() {
            current();
            return conflictPolygonAccess.report(identity, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.HostConflictPolygonDiagnosticReport hostConflictPolygons(
                final dev.turboism.sdk.cubism.model.HostConflictPolygonQuery query) {
            current();
            return conflictPolygonAccess.diagnose(identity, model, query);
        }

        @Override
        public dev.turboism.sdk.cubism.model.HostConflictPolygonHighlightState hostConflictPolygonHighlight() {
            current();
            return conflictPolygonAccess.readHighlight();
        }

        @Override
        public int updateHostConflictPolygons(final java.util.List<dev.turboism.sdk.cubism.id.ArtMeshId> drawableIds) {
            current();
            return conflictPolygonAccess.update(identity, model, drawableIds);
        }

        @Override
        public int clearHostConflictPolygons(final java.util.List<dev.turboism.sdk.cubism.id.ArtMeshId> drawableIds) {
            current();
            return conflictPolygonAccess.clear(identity, model, drawableIds);
        }

        @Override
        public dev.turboism.sdk.cubism.model.HostConflictPolygonHighlightState setHostConflictPolygonHighlight(
                final boolean enabled, final dev.turboism.sdk.cubism.model.Color color) {
            current();
            return conflictPolygonAccess.setHighlight(enabled, color);
        }

        @Override
        public java.util.List<dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot> psdDocuments() {
            current();
            return psdSnapshotAccess.snapshots(identity, source, model);
        }

        @Override
        public boolean defaultKeyformLocked() {
            return defaultKeyformLockAccess.locked(identity, source, model);
        }

        @Override
        public void setDefaultKeyformLocked(final boolean locked) {
            defaultKeyformLockAccess.setLocked(identity, source, model, locked);
        }

        @Override
        public dev.turboism.sdk.cubism.model.ModelEditLevel editLevel() {
            return editLevelAccess.level(identity, model);
        }

        @Override
        public void setEditLevel(final dev.turboism.sdk.cubism.model.ModelEditLevel level) {
            editLevelAccess.setLevel(identity, model, level);
        }

        @Override
        public Optional<dev.turboism.sdk.cubism.model.ModelTargetVersion> targetVersion() {
            return targetVersionAccess.targetVersion(identity, source, model);
        }

        @Override
        public List<dev.turboism.sdk.cubism.model.ModelTargetVersion> supportedTargetVersions() {
            return targetVersionAccess.supportedTargetVersions(identity, model);
        }

        @Override
        public void setTargetVersion(final dev.turboism.sdk.cubism.model.ModelTargetVersion version) {
            targetVersionAccess.setTargetVersion(identity, source, model, version);
        }

        @Override
        public dev.turboism.sdk.cubism.core.MocInfo mocInfo() {
            current();
            return EditorBackedCubismModelAccess.this.mocInfo();
        }

        @Override
        public dev.turboism.sdk.cubism.model.PhysicsSettings physicsSettings() {
            return documentReadAccess.physicsSettings(identity, source, model);
        }

        @Override
        public void replacePhysicsSettings(final dev.turboism.sdk.cubism.model.PhysicsSettings.DocumentSpec document) {
            documentReadAccess.replacePhysicsSettings(identity, source, model, document);
        }

        @Override
        public dev.turboism.sdk.cubism.model.EffectParameterGroups effectParameterGroups() {
            if (!resolver.authorizesFeature(
                    EditorEffectParameterGroupsReadSelectorContract.ADAPTER_SLICE_ID,
                    EditorEffectParameterGroupsReadSelectorContract.CAPABILITY_ID,
                    EditorEffectParameterGroupsReadSelectorContract.REQUIRED_ALIASES)) {
                throw new UnsupportedOperationException(
                        "Eye Blink and Lip Sync parameter group reading is unavailable on Cubism "
                                + resolver.cubismVersion() + ".");
            }
            return NativeEffectParameterGroupsBridge.read(
                    resolver, EditorBackedCubismModelAccess.this::requireCurrent, identity, source, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.EffectParameterGroups replaceEffectParameterGroups(
                final dev.turboism.sdk.cubism.model.EffectParameterGroups.DocumentSpec spec) {
            if (!resolver.authorizesFeature(
                    EditorEffectParameterGroupsWriteSelectorContract.ADAPTER_SLICE_ID,
                    EditorEffectParameterGroupsWriteSelectorContract.CAPABILITY_ID,
                    EditorEffectParameterGroupsWriteSelectorContract.REQUIRED_ALIASES)) {
                throw new UnsupportedOperationException(
                        "Eye Blink and Lip Sync parameter group writing is unavailable on Cubism "
                                + resolver.cubismVersion() + ".");
            }
            return NativeEffectParameterGroupsBridge.replace(
                    resolver,
                    EditorBackedCubismModelAccess.this::requireCurrent,
                    physicsAuthoringRuntime,
                    identity,
                    source,
                    model,
                    spec);
        }

        @Override
        public dev.turboism.sdk.cubism.model.MotionSyncSettings motionSyncSettings() {
            if (!resolver.authorizesFeature(
                    EditorMotionSyncReadSelectorContract.ADAPTER_SLICE_ID,
                    EditorMotionSyncReadSelectorContract.CAPABILITY_ID,
                    EditorMotionSyncReadSelectorContract.REQUIRED_ALIASES)) {
                throw new UnsupportedOperationException(
                        "MotionSync settings reading is unavailable on Cubism " + resolver.cubismVersion() + ".");
            }
            return NativeMotionSyncBridge.read(
                    resolver, EditorBackedCubismModelAccess.this::requireCurrent, identity, source, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.MotionSyncSettings replaceMotionSyncSettings(
                final dev.turboism.sdk.cubism.model.MotionSyncSettings.DocumentSpec spec) {
            if (!resolver.authorizesFeature(
                    EditorMotionSyncWriteSelectorContract.ADAPTER_SLICE_ID,
                    EditorMotionSyncWriteSelectorContract.CAPABILITY_ID,
                    EditorMotionSyncWriteSelectorContract.REQUIRED_ALIASES)) {
                throw new UnsupportedOperationException(
                        "MotionSync settings writing is unavailable on Cubism " + resolver.cubismVersion() + ".");
            }
            return NativeMotionSyncBridge.replace(
                    resolver,
                    EditorBackedCubismModelAccess.this::requireCurrent,
                    physicsAuthoringRuntime,
                    identity,
                    source,
                    model,
                    spec);
        }

        @Override
        public dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeResult bakeMotionSync(
                final dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeRequest request) {
            if (!resolver.authorizesFeature(
                    EditorMotionSyncBakeSelectorContract.ADAPTER_SLICE_ID,
                    EditorMotionSyncBakeSelectorContract.CAPABILITY_ID,
                    EditorMotionSyncBakeSelectorContract.REQUIRED_ALIASES)) {
                throw new UnsupportedOperationException(
                        "MotionSync baking is unavailable on Cubism " + resolver.cubismVersion() + ".");
            }
            return NativeMotionSyncBridge.bake(
                    resolver,
                    EditorBackedCubismModelAccess.this::requireCurrent,
                    identity,
                    source,
                    model,
                    this,
                    request);
        }

        @Override
        public java.util.concurrent.CompletionStage<dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeResult>
                bakeMotionSyncAsync(final dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeRequest request) {
            if (!resolver.authorizesFeature(
                    EditorMotionSyncBakeSelectorContract.ADAPTER_SLICE_ID,
                    EditorMotionSyncBakeSelectorContract.CAPABILITY_ID,
                    EditorMotionSyncBakeSelectorContract.REQUIRED_ALIASES)) {
                throw new UnsupportedOperationException(
                        "MotionSync baking is unavailable on Cubism " + resolver.cubismVersion() + ".");
            }
            return NativeMotionSyncBridge.bakeAsync(
                    resolver,
                    EditorBackedCubismModelAccess.this::requireCurrent,
                    identity,
                    source,
                    model,
                    this,
                    request);
        }

        @Override
        public dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeResult bakePhysics(
                final dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeRequest request) {
            return NativePhysicsBakeBridge.bake(
                    resolver,
                    EditorBackedCubismModelAccess.this::requireCurrent,
                    authoringCoordinator,
                    identity,
                    source,
                    model,
                    request,
                    physicsBakeLifecycleEvents);
        }

        @Override
        public java.util.concurrent.CompletionStage<dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeResult>
                bakePhysicsAsync(final dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeRequest request) {
            return NativePhysicsBakeBridge.bakeAsync(
                    resolver,
                    EditorBackedCubismModelAccess.this::requireCurrent,
                    authoringCoordinator,
                    identity,
                    source,
                    model,
                    request,
                    physicsBakeLifecycleEvents);
        }

        @Override
        public dev.turboism.sdk.cubism.model.AutoYure autoYure() {
            return documentReadAccess.autoYure(identity, source, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.Rotate3D rotate3d() {
            return documentReadAccess.rotate3d(identity, source, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.ParameterControllers parameterControllers() {
            return documentReadAccess.parameterControllers(identity, source, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.AutoFace autoFace() {
            return documentReadAccess.autoFace(identity, source, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.AutoMeshPresetCatalog autoMeshPresets() {
            return new dev.turboism.sdk.cubism.model.AutoMeshPresetCatalog() {
                @Override
                public List<dev.turboism.sdk.cubism.model.AutoMeshPreset> presets() {
                    final List<dev.turboism.sdk.cubism.model.AutoMeshPreset> defaults = defaultPresets();
                    final List<dev.turboism.sdk.cubism.model.AutoMeshPreset> users = userPresets();
                    final java.util.ArrayList<dev.turboism.sdk.cubism.model.AutoMeshPreset> all =
                            new java.util.ArrayList<>(defaults.size() + users.size());
                    all.addAll(defaults);
                    all.addAll(users);
                    return List.copyOf(all);
                }

                @Override
                public List<dev.turboism.sdk.cubism.model.AutoMeshPreset> defaultPresets() {
                    if (!EditorHostThread.isCurrent()) {
                        return EditorHostThread.dispatch("Cubism read default auto-mesh presets", this::defaultPresets);
                    }
                    return dev.turboism.adapter.cubism.mesh.NativeArtMeshExtensionOps.readDefaultPresets(resolver);
                }

                @Override
                public List<dev.turboism.sdk.cubism.model.AutoMeshPreset> userPresets() {
                    if (!EditorHostThread.isCurrent()) {
                        return EditorHostThread.dispatch("Cubism read user auto-mesh presets", this::userPresets);
                    }
                    return dev.turboism.adapter.cubism.mesh.NativeArtMeshExtensionOps.readUserPresets(resolver);
                }
            };
        }

        @Override
        public List<dev.turboism.sdk.cubism.model.AnimationDocument> animationDocuments() {
            return documentReadAccess.animationDocuments(identity, source, model);
        }

        @Override
        public List<dev.turboism.sdk.cubism.model.ModelInstance> modelInstances() {
            return modelInstanceAccess.modelInstances(identity, source, model);
        }

        @Override
        public java.util.Optional<dev.turboism.sdk.cubism.model.ModelInstance> currentModelInstance() {
            return modelInstanceAccess.currentModelInstance(identity, source, model);
        }

        @Override
        public boolean modelEditing() {
            return modelInstanceAccess.modelEditing(identity, source, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.CubismMocExport exportMoc(
                final dev.turboism.sdk.cubism.model.CubismMocExportSettings settings) {
            return mocExportAccess.exportMoc(identity, source, model, settings);
        }

        @Override
        public dev.turboism.sdk.cubism.model.CubismRenderedPixels renderPixels(final int width, final int height) {
            return renderPixelsAccess.renderPixels(identity, source, model, width, height);
        }

        @Override
        public dev.turboism.sdk.cubism.model.ModelTextures textures() {
            return textureAccess.textures(identity, source, model);
        }

        @Override
        public Parameters parameters() {
            current();
            return new EditorParameters(identity, source, model);
        }

        @Override
        public ParameterGroups parameterGroups() {
            current();
            return parameterGroupsAccess.groups(identity, source, model);
        }

        @Override
        public ParameterBindingOperations parameterBindings(final ParameterId parameterId) {
            current();
            parameter(model, Objects.requireNonNull(parameterId, "parameterId"));
            return new EditorParameterBindingAccess(
                    resolver,
                    identity,
                    source,
                    model,
                    parameterId,
                    EditorBackedCubismModelAccess.this::requireCurrent,
                    objectReadAccess::parameterBindings,
                    objectReadAccess::bindingTargetSource,
                    EditorBackedCubismModelAccess.this::source,
                    authoringCoordinator,
                    EditorBackedCubismModelAccess.this::authoringParticipationBinding,
                    authoringWriter);
        }

        @Override
        public ParameterBindingBatchOperations parameterBindingBatch() {
            current();
            return new EditorParameterBindingBatchAccess(
                    resolver,
                    identity,
                    source,
                    model,
                    EditorBackedCubismModelAccess.this::requireCurrent,
                    objectReadAccess::bindingTargetSource,
                    EditorBackedCubismModelAccess.this::source,
                    authoringWriter,
                    authoringCoordinator,
                    EditorBackedCubismModelAccess.this::authoringParticipationBinding);
        }

        @Override
        public Canvas canvas() {
            return modelProfileAccess.canvas(identity, source, model);
        }

        @Override
        public void renameDeformers(final List<dev.turboism.sdk.cubism.model.DeformerRename> renames) {
            current();
            objectReadAccess.renameDeformers(identity, source, model, renames);
        }

        @Override
        public dev.turboism.sdk.cubism.model.ModelNamingIndex namingIndex() {
            current();
            return objectReadAccess.namingIndex(identity, source, model);
        }

        @Override
        public Parts parts() {
            current();
            return partOpacityAccess.parts(identity, source, model);
        }

        @Override
        public Drawables drawables() {
            current();
            return objectReadAccess.drawables(identity, source, model);
        }

        @Override
        public Deformers deformers() {
            current();
            return objectReadAccess.deformers(identity, source, model);
        }

        @Override
        public WarpDeformers warpDeformers() {
            current();
            return objectReadAccess.warpDeformers(identity, source, model);
        }

        @Override
        public RotationDeformers rotationDeformers() {
            current();
            return objectReadAccess.rotationDeformers(identity, source, model);
        }

        @Override
        public Glues glues() {
            current();
            return objectReadAccess.glues(identity, source, model);
        }

        @Override
        public ArtPaths artPaths() {
            current();
            return objectReadAccess.artPaths(identity, source, model);
        }

        @Override
        public Aliases aliases() {
            current();
            return aliasAccess.aliases(identity, source, model);
        }

        @Override
        public void replaceArtMeshClipMasks(final List<ClipMaskReplacement> replacements) {
            current();
            objectReadAccess.replaceArtMeshClipMasks(identity, source, model, replacements);
        }

        @Override
        public void shiftDrawOrders(final List<dev.turboism.sdk.cubism.model.DrawOrderShift> shifts) {
            current();
            objectReadAccess.shiftDrawOrders(identity, source, model, shifts);
        }

        @Override
        public ReadScope openReadScope() {
            current();
            return objectReadAccess.openReadSnapshotScope();
        }

        @Override
        public void update() {
            current();
            HostReadEpoch.noteHostWrite();
            resolver.invoke("cubism.editor-model.model-source.update-instances", source);
            HostReadEpoch.noteHostWrite();
            current();
        }
    }

    private final class EditorParameters implements Parameters {
        private final String identity;
        private final Object source;
        private final Object model;

        private EditorParameters(final String identity, final Object source, final Object model) {
            this.identity = identity;
            this.source = source;
            this.model = model;
        }

        private void current() {
            requireCurrent(identity, model);
        }

        @Override
        public List<Parameter> all() {
            current();
            final java.util.Map<String, ParameterBinding> firstById = new java.util.HashMap<>();
            return parameters(model).stream()
                    .map(value -> (Parameter) new EditorParameter(
                            identity, model, firstById.computeIfAbsent(value.id(), ignored -> value)))
                    .toList();
        }

        @Override
        public Parameter find(final ParameterId id) {
            current();
            return new EditorParameter(identity, model, parameter(model, Objects.requireNonNull(id, "id")));
        }

        @Override
        public Parameter create(final ParameterDefinition definition) {
            current();
            return create(definition, java.util.Optional.empty());
        }

        @Override
        public Parameter create(
                final ParameterDefinition definition,
                final java.util.Optional<dev.turboism.sdk.cubism.id.ParameterGroupId> folderId) {
            return EditorHostThread.dispatch("Cubism Parameters", () -> {
                current();
                final ParameterId created =
                        parameterStructureAccess.create(identity, source, model, definition, folderId);
                return new EditorParameter(identity, model, created);
            });
        }

        @Override
        public Parameter copy(final ParameterId id) {
            return EditorHostThread.dispatch("Cubism Parameters", () -> {
                current();
                final ParameterId copied = parameterStructureAccess.copy(identity, source, model, id);
                return new EditorParameter(identity, model, copied);
            });
        }

        @Override
        public void remove(final ParameterId id) {
            EditorHostThread.dispatch("Cubism Parameters", () -> {
                current();
                parameterStructureAccess.remove(identity, source, model, id);
                return null;
            });
        }

        @Override
        public List<Parameter> createMany(final List<ParameterDefinition> definitions) {
            current();
            return createMany(definitions, java.util.Optional.empty());
        }

        @Override
        public List<Parameter> createMany(
                final List<ParameterDefinition> definitions,
                final java.util.Optional<dev.turboism.sdk.cubism.id.ParameterGroupId> folderId) {
            return EditorHostThread.dispatch("Cubism Parameters", () -> {
                current();
                final List<ParameterId> created =
                        parameterStructureAccess.createMany(identity, source, model, definitions, folderId);
                return created.stream()
                        .map(id -> (Parameter) new EditorParameter(identity, model, id))
                        .toList();
            });
        }

        @Override
        public void removeMany(final List<ParameterId> ids) {
            EditorHostThread.dispatch("Cubism Parameters", () -> {
                current();
                parameterStructureAccess.removeMany(identity, source, model, ids);
                return null;
            });
        }
    }

    private final class EditorParameter implements Parameter {
        private final String identity;
        private final Object model;
        private final ParameterId id;
        private ParameterBinding binding;
        private Object authoringSource;

        private EditorParameter(final String identity, final Object model, final ParameterId id) {
            // Creation returns a stable identity without rescanning the collection for every
            // item in a native batch. Bind its source on the first live-state read.
            this.identity = identity;
            this.model = model;
            this.id = id;
        }

        private EditorParameter(final String identity, final Object model, final ParameterBinding binding) {
            this(identity, model, new ParameterId(binding.id()));
            this.binding = binding;
            this.authoringSource = resolver.invoke("cubism.editor-model.parameter.source", binding.parameter());
        }

        private synchronized ParameterBinding current() {
            requireCurrent(identity, model);
            if (binding == null) {
                binding = parameter(model, id);
                authoringSource = resolver.invoke("cubism.editor-model.parameter.source", binding.parameter());
            }
            final ParameterBinding expected = binding;
            final Iterable<?> live = nativeParameters(model);
            Object actual = null;
            int index = expected.index();
            if (live instanceof List<?> list && index < list.size()) {
                final Object candidate = list.get(index);
                if (sameAuthoringSource(candidate)) actual = candidate;
            }
            if (actual == null) {
                // Position is a hint. Evaluation objects can be rebuilt after combine/Undo;
                // only the same authoring source may be rebound, never a same-ID replacement.
                index = 0;
                for (Object candidate : live) {
                    if (sameAuthoringSource(candidate)) {
                        actual = candidate;
                        break;
                    }
                    index++;
                }
                if (actual == null) throw new IllegalStateException("Cubism parameter reference is stale.");
            }
            final Object rawId = resolver.invoke("cubism.editor-model.parameter.id", actual);
            if (!id.value().equals(text(resolver.invoke("cubism.editor-model.id.value", rawId)))) {
                throw new IllegalStateException("Cubism parameter identity is stale.");
            }
            if (actual != expected.parameter() || index != expected.index()) {
                binding = new ParameterBinding(id.value(), actual, index);
            }
            return binding;
        }

        private boolean sameAuthoringSource(final Object candidate) {
            return authoringSource != null
                    && candidate != null
                    && resolver.invoke("cubism.editor-model.parameter.source", candidate) == authoringSource;
        }

        private Object source() {
            current();
            return authoringSource;
        }

        @Override
        public ParameterId id() {
            requireCurrent(identity, model);
            return id;
        }

        @Override
        public String guid() {
            final Object guid = resolver.invoke("cubism.editor-model.parameter-source.guid", source());
            return text(resolver.invoke("cubism.editor-model.guid.value", guid));
        }

        @Override
        public int index() {
            return current().index();
        }

        @Override
        public FloatSequence keyValues() {
            current();
            return Parameter.super.keyValues();
        }

        @Override
        public Optional<String> name() {
            final Object value = resolver.invoke("cubism.editor-model.parameter-source.name", source());
            if (value == null) {
                return Optional.empty();
            }
            if (!(value instanceof String text)) {
                throw unavailable("Editor parameter name is invalid.");
            }
            return text.isBlank() ? Optional.empty() : Optional.of(text);
        }

        @Override
        public ParameterType type() {
            return booleanValue(
                            resolver.invoke("cubism.editor-model.parameter-source.morph-target", source()),
                            "Editor parameter type is invalid.")
                    ? ParameterType.BLEND_SHAPE
                    : ParameterType.NORMAL;
        }

        @Override
        public Optional<Boolean> repeat() {
            return Optional.of(booleanValue(
                    resolver.invoke("cubism.editor-model.parameter-source.repeat", source()),
                    "Editor parameter repeat flag is invalid."));
        }

        @Override
        public Optional<Boolean> combined() {
            return Optional.of(booleanValue(
                    resolver.invoke("cubism.editor-model.parameter-source.combined", source()),
                    "Editor parameter combined flag is invalid."));
        }

        @Override
        public Optional<ParameterId> combinedWith() {
            return combinedAccess.partner(identity, model, id);
        }

        @Override
        public List<dev.turboism.sdk.cubism.model.ParameterBinding> getParameterBindings() {
            current();
            return objectReadAccess.parameterBindings(
                    identity, modelGeneration.mint().source(), model, id);
        }

        @Override
        public void combineWith(final ParameterId partnerId) {
            combinedAccess.combine(identity, model, id, partnerId);
        }

        @Override
        public void uncombine() {
            combinedAccess.uncombine(identity, model, id);
        }

        @Override
        public float getValue() {
            return number(resolver.invoke(
                    "cubism.editor-model.parameter.value", current().parameter()));
        }

        @Override
        public float getMinimumValue() {
            return number(resolver.invoke("cubism.editor-model.parameter-source.minimum", source()));
        }

        @Override
        public float getMaximumValue() {
            return number(resolver.invoke("cubism.editor-model.parameter-source.maximum", source()));
        }

        @Override
        public float getDefaultValue() {
            return number(resolver.invoke("cubism.editor-model.parameter-source.default", source()));
        }

        @Override
        public void setValue(final float value) {
            EditorHostThread.dispatch("Cubism Parameter", () -> {
                current();
                setParameterValue(identity, model, id, value);
                return null;
            });
        }

        @Override
        public void updateDefinition(final ParameterDefinition definition) {
            EditorHostThread.dispatch("Cubism Parameter", () -> {
                current();
                updateParameterDefinition(identity, model, id, definition);
                return null;
            });
        }
    }

    private static float number(final Object value) {
        if (!(value instanceof Float number) || !Float.isFinite(number)) {
            throw unavailable("Editor parameter value is invalid.");
        }
        return number;
    }

    private static boolean booleanValue(final Object value, final String message) {
        if (!(value instanceof Boolean flag)) {
            throw unavailable(message);
        }
        return flag;
    }

    /**
     * Facade selection read: the host selection guid list translated to model
     * object ids on the bound document. The read is gated by the
     * {@code cubism.editor-model.edit.selection.get-selected-objects} capability row and every
     * member it needs; when the row or any member is unverified — or no modeling document is
     * bound — the snapshot reports an empty selection rather than failing.
     *
     * @return the selected object ids in host order; empty when unavailable or nothing selected
     */
    public List<String> selectedObjectIds() {
        if (!resolver.authorizesFeature(
                EditorEditSelectionSelectorContract.ADAPTER_SLICE_ID,
                EditorEditSelectionSelectorContract.GET_SELECTED_OBJECTS_CAPABILITY_ID,
                EditorEditSelectionSelectorContract.GET_SELECTED_OBJECTS_REQUIRED_ALIASES)) {
            return List.of();
        }
        try {
            final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
            final Object document =
                    app == null ? null : resolver.invoke("cubism.editor-model.app-controller.current-document", app);
            if (!resolver.isInstance("cubism.editor-model.modeling-document.class", document)) {
                return List.of();
            }
            final Object source = resolver.invoke("cubism.editor-model.modeling-document.model-source", document);
            final Object updateManager = resolver.invoke("cubism.editor-model.app-controller.update-manager", app);
            if (source == null || updateManager == null) {
                return List.of();
            }
            final Object raw = resolver.invoke("cubism.editor-model.update-manager.selection-guid-list", updateManager);
            final java.util.Map<String, String> idByGuid = new java.util.HashMap<>();
            for (final Object object :
                    iterable(resolver.invoke("cubism.editor-model.model-source.all-objects", source))) {
                final String guid = nullableText(resolver.invoke(
                        "cubism.editor-model.guid.value",
                        resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", object)));
                final String id = nullableText(resolver.invoke(
                        "cubism.editor-model.id.value",
                        resolver.invoke("cubism.editor-model.parameter-controllable-source.id", object)));
                if (guid != null && id != null) {
                    idByGuid.put(guid, id);
                }
            }
            final ArrayList<String> ids = new ArrayList<>();
            for (final Object guid : iterable(raw)) {
                final String id = idByGuid.get(nullableText(resolver.invoke("cubism.editor-model.guid.value", guid)));
                if (id != null) {
                    ids.add(id);
                }
            }
            return List.copyOf(ids);
        } catch (RuntimeException failure) {
            return List.of();
        }
    }

    private static Iterable<?> iterable(final Object value) {
        return value instanceof Iterable<?> iterable ? iterable : List.of();
    }

    private static String nullableText(final Object value) {
        return value instanceof String text && !text.isBlank() ? text : null;
    }

    private record ParameterBinding(String id, Object parameter, int index) {}

    /** One bound parameter-table position; the model is held weakly so hints never pin a document. */
    private record ParameterIndexHint(WeakReference<Object> model, long generation, int index) {
        private boolean matches(final Object candidate, final long candidateGeneration) {
            return generation == candidateGeneration && model.get() == candidate;
        }
    }

    private record CreateParent(Object source, boolean deformer) {}
}
