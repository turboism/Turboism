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
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.parameter.EditorMorphTargetAccess;
import dev.turboism.adapter.cubism.editor.parameter.EditorParameterCombinedAccess;
import dev.turboism.adapter.cubism.editor.parameter.EditorParameterGroupsAccess;
import dev.turboism.adapter.cubism.editor.parameter.EditorParameterStructureAccess;
import dev.turboism.adapter.cubism.editor.part.EditorPartOpacityAccess;
import dev.turboism.adapter.cubism.editor.part.EditorPartStructureAccess;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.texture.EditorPsdSnapshotAccess;
import dev.turboism.adapter.cubism.editor.texture.EditorTextureAccess;
import dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.adapter.cubism.editor.transaction.RuntimeAuthoringTransactionProvider;
import dev.turboism.adapter.cubism.editor.transaction.RuntimeAuthoringTransactionService;
import dev.turboism.adapter.cubism.editor.transaction.VerifiedEditorAuthoringTransactionHost;
import dev.turboism.adapter.cubism.editor.warp.EditorWarpMirrorAccess;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.model.RuntimeModelObjectCreateProvider;
import dev.turboism.adapter.cubism.warp.RuntimeWarpMirrorProvider;
import dev.turboism.adapter.cubism.warp.WarpMirrorRuntimeService;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterDefinitionWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterValueWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorWarpMirrorSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.mirror.WarpMirrorService;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.ModelObjectCreateRequest;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ParameterDefinition;
import dev.turboism.sdk.cubism.model.ParameterMetadata;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.NativeLabelColorState;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Generation-bound natural model view over one verified Editor modeling document. */
public final class EditorBackedCubismModelAccess extends EditorModelParameterSupport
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
    /** Returns the authoring runtime shared with host-scoped physics simulator mutations. */
    public PhysicsAuthoringRuntime physicsAuthoringRuntime() {
        return physicsAuthoringRuntime;
    }

    @Override
    void publishPhysicsCommitted(final String subjectId, final String label) {
        physicsCommitPublisher.accept(subjectId, label);
    }

    /**
     * Whether an authoring transaction ambient scope is open on the calling thread. Writes that
     * cannot join the ambient scope consult this to refuse instead of creating a detached Undo
     * group the root transaction cannot roll back.
     */
    @Override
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

    CreateParent createParent(final EditorModel model, final Optional<ModelObjectReference> requestedParent) {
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

    @Override
    EditorAuthoringTransactionCoordinator.Binding authoringParticipationBinding() {
        return authoringHost
                .binding("runtime.editor-model")
                .orElseThrow(() -> new IllegalStateException("Editor authoring binding is unavailable"));
    }

    @Override
    VerifiedEditorAuthoringTransactionHost.NativeBinding authoringNativeBinding() {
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

    @Override
    dev.turboism.sdk.cubism.core.MocInfo mocInfo() {
        if (evaluatedJoin == null) {
            throw new IllegalStateException("Cubism MOC metadata is unavailable: no Core evaluated join is installed.");
        }
        return evaluatedJoin.mocInfo(modelGeneration.mint().identity());
    }

    @Override
    void setParameterValue(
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

    @Override
    void setParameterValueWithoutHistory(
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

    private static final Set<String> PARAMETER_DECIMAL_PLACES_WRITE_ALIASES = Set.of(
            "cubism.editor-model.parameter-source.decimal-places",
            "cubism.editor-model.parameter-source.snap-epsilon",
            "cubism.editor-model.parameter-source.set-decimal-places",
            "cubism.editor-model.parameter-source.minimum",
            "cubism.editor-model.parameter-source.maximum",
            "cubism.editor-model.simple-undo.create",
            "cubism.editor-model.undo.add");

    private static final Set<String> PARAMETER_DESCRIPTION_WRITE_ALIASES = Set.of(
            "cubism.editor-model.parameter-source.description",
            "cubism.editor-model.parameter-source.set-description",
            "cubism.editor-model.simple-undo.create",
            "cubism.editor-model.undo.add");

    @Override
    void setParameterDecimalPlaces(
            final String expectedIdentity, final Object expectedModel, final ParameterId id, final int decimalPlaces) {
        ParameterMetadata.validateDecimalPlaces(decimalPlaces);
        if (!resolver.authorizesFeature(
                EditorParameterDefinitionWriteSelectorContract.ADAPTER_SLICE_ID,
                "cubism.editor-model.write",
                PARAMETER_DECIMAL_PLACES_WRITE_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Parameter decimal-places editing is unavailable without exact verified host evidence.");
        }
        requireCurrent(expectedIdentity, expectedModel);
        final Object source = source(expectedModel, id);
        final float minValue = number(resolver.invoke("cubism.editor-model.parameter-source.minimum", source));
        final float maxValue = number(resolver.invoke("cubism.editor-model.parameter-source.maximum", source));
        ParameterMetadata.validateDecimalPlacesForRange(decimalPlaces, minValue, maxValue);
        final int currentDecimalPlaces = integerValue(
                resolver.invoke("cubism.editor-model.parameter-source.decimal-places", source),
                "Editor parameter decimal places are invalid.");
        if (currentDecimalPlaces == decimalPlaces) {
            return;
        }
        final float expectedSnapEpsilon = (float) Math.pow(0.1, decimalPlaces);
        authoringWriter.apply(EditorAuthoringWrite.of(
                        "turboism.cubism.parameter.set-decimal-places", "Turboism: Set Parameter Decimal Places")
                .subject(expectedIdentity + ":parameter:" + id.value())
                .refusalLabel("Parameter.setDecimalPlaces")
                .admit((edit, transactionLabel) -> {
                    final Object undo = resolver.construct(
                            "cubism.editor-model.simple-undo.create", transactionLabel, source, null);
                    EditorAuthoringWrite.requireUndoAccepted(
                            resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE),
                            "Editor Parameter Decimal Places");
                })
                .mutate(() -> resolver.invoke(
                        "cubism.editor-model.parameter-source.set-decimal-places",
                        source,
                        Integer.valueOf(decimalPlaces)))
                .verifyApplied(() -> integerValue(
                                        resolver.invoke("cubism.editor-model.parameter-source.decimal-places", source),
                                        "Editor parameter decimal places are invalid.")
                                == decimalPlaces
                        && Float.compare(
                                        number(resolver.invoke(
                                                "cubism.editor-model.parameter-source.snap-epsilon", source)),
                                        expectedSnapEpsilon)
                                == 0)
                .compensate(() -> resolver.invoke(
                        "cubism.editor-model.parameter-source.set-decimal-places",
                        source,
                        Integer.valueOf(currentDecimalPlaces)))
                .restored(() -> integerValue(
                                resolver.invoke("cubism.editor-model.parameter-source.decimal-places", source),
                                "Editor parameter decimal places are invalid.")
                        == currentDecimalPlaces)
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.PARAMETER_STRUCTURE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
        requireCurrent(expectedIdentity, expectedModel);
    }

    @Override
    void setParameterDescription(
            final String expectedIdentity, final Object expectedModel, final ParameterId id, final String description) {
        Objects.requireNonNull(description, "description");
        if (!resolver.authorizesFeature(
                EditorParameterDefinitionWriteSelectorContract.ADAPTER_SLICE_ID,
                "cubism.editor-model.write",
                PARAMETER_DESCRIPTION_WRITE_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Parameter description editing is unavailable without exact verified host evidence.");
        }
        requireCurrent(expectedIdentity, expectedModel);
        final Object source = source(expectedModel, id);
        final Object rawCurrent = resolver.invoke("cubism.editor-model.parameter-source.description", source);
        if (rawCurrent != null && !(rawCurrent instanceof String)) {
            throw unavailable("Editor parameter description is invalid.");
        }
        final String currentDescription = rawCurrent == null ? "" : (String) rawCurrent;
        if (description.equals(currentDescription) && rawCurrent != null) {
            return;
        }
        authoringWriter.apply(EditorAuthoringWrite.of(
                        "turboism.cubism.parameter.set-description", "Turboism: Set Parameter Description")
                .subject(expectedIdentity + ":parameter:" + id.value())
                .refusalLabel("Parameter.setDescription")
                .admit((edit, transactionLabel) -> {
                    final Object undo = resolver.construct(
                            "cubism.editor-model.simple-undo.create", transactionLabel, source, null);
                    EditorAuthoringWrite.requireUndoAccepted(
                            resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE),
                            "Editor Parameter Description");
                })
                .mutate(() ->
                        resolver.invoke("cubism.editor-model.parameter-source.set-description", source, description))
                .verifyApplied(() ->
                        description.equals(resolver.invoke("cubism.editor-model.parameter-source.description", source)))
                .compensate(() -> resolver.invoke(
                        "cubism.editor-model.parameter-source.set-description", source, currentDescription))
                .restored(() -> currentDescription.equals(
                        resolver.invoke("cubism.editor-model.parameter-source.description", source)))
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.PARAMETER_STRUCTURE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
        requireCurrent(expectedIdentity, expectedModel);
    }

    @Override
    void updateParameterDefinition(
            final String expectedIdentity,
            final Object expectedModel,
            final ParameterId currentId,
            final ParameterDefinition definition) {
        updateParameterDefinition(expectedIdentity, expectedModel, currentId, definition, ParameterMetadata.empty());
    }

    @Override
    void updateParameterDefinition(
            final String expectedIdentity,
            final Object expectedModel,
            final ParameterId currentId,
            final ParameterDefinition definition,
            final ParameterMetadata metadata) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(metadata, "metadata");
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
        if (!(definition.minimumValue() < definition.maximumValue())) {
            throw new IllegalArgumentException("Editor parameter definition requires minimum < maximum.");
        }
        if (metadata.decimalPlaces().isPresent()) {
            ParameterMetadata.validateDecimalPlacesForRange(
                    metadata.decimalPlaces().getAsInt(), definition.minimumValue(), definition.maximumValue());
        }
        final boolean definitionChanged = !current.equals(definition);
        final int currentDecimalPlaces = metadata.decimalPlaces().isPresent()
                ? integerValue(
                        resolver.invoke("cubism.editor-model.parameter-source.decimal-places", source),
                        "Editor parameter decimal places are invalid.")
                : 0;
        final boolean decimalChanged =
                metadata.decimalPlaces().isPresent() && metadata.decimalPlaces().getAsInt() != currentDecimalPlaces;
        final String currentDescription;
        final boolean descriptionChanged;
        if (metadata.description().isPresent()) {
            final Object rawDesc = resolver.invoke("cubism.editor-model.parameter-source.description", source);
            if (rawDesc != null && !(rawDesc instanceof String)) {
                throw unavailable("Editor parameter description is invalid.");
            }
            currentDescription = rawDesc == null ? "" : (String) rawDesc;
            descriptionChanged =
                    rawDesc == null || !metadata.description().get().equals(currentDescription);
        } else {
            currentDescription = null;
            descriptionChanged = false;
        }
        if (!definitionChanged && !decimalChanged && !descriptionChanged) {
            return;
        }
        if (!definitionChanged) {
            applyParameterMetadataWrite(
                    expectedIdentity,
                    expectedModel,
                    currentId,
                    source,
                    metadata,
                    decimalChanged,
                    currentDecimalPlaces,
                    descriptionChanged,
                    currentDescription);
            requireCurrent(expectedIdentity, expectedModel);
            return;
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
                    .mutate(() -> {
                        applyParameterDefinition(
                                operation, propertyEditor, source, definition, typeChanged, desiredMorphTarget);
                        if (decimalChanged) {
                            resolver.invoke(
                                    "cubism.editor-model.parameter-source.set-decimal-places",
                                    source,
                                    Integer.valueOf(metadata.decimalPlaces().getAsInt()));
                        }
                        if (descriptionChanged) {
                            resolver.invoke(
                                    "cubism.editor-model.parameter-source.set-description",
                                    source,
                                    metadata.description().get());
                        }
                    })
                    .verifyApplied(() -> definition(source, definition.id()).equals(definition)
                            && (!decimalChanged
                                    || integerValue(
                                                    resolver.invoke(
                                                            "cubism.editor-model.parameter-source.decimal-places",
                                                            source),
                                                    "Editor parameter decimal places are invalid.")
                                            == metadata.decimalPlaces().getAsInt())
                            && (!descriptionChanged
                                    || metadata.description()
                                            .get()
                                            .equals(resolver.invoke(
                                                    "cubism.editor-model.parameter-source.description", source))))
                    .compensate(() -> {
                        applyParameterDefinition(
                                operation, propertyEditor, source, current, typeChanged, currentMorphTarget);
                        if (decimalChanged) {
                            resolver.invoke(
                                    "cubism.editor-model.parameter-source.set-decimal-places",
                                    source,
                                    Integer.valueOf(currentDecimalPlaces));
                        }
                        if (descriptionChanged) {
                            resolver.invoke(
                                    "cubism.editor-model.parameter-source.set-description", source, currentDescription);
                        }
                    })
                    .restored(() -> definition(source, current.id()).equals(current)
                            && (!decimalChanged
                                    || integerValue(
                                                    resolver.invoke(
                                                            "cubism.editor-model.parameter-source.decimal-places",
                                                            source),
                                                    "Editor parameter decimal places are invalid.")
                                            == currentDecimalPlaces)
                            && (!descriptionChanged
                                    || currentDescription.equals(resolver.invoke(
                                            "cubism.editor-model.parameter-source.description", source))))
                    .refresh(EnumSet.of(
                            EditorRefreshRequirement.PARAMETER_STRUCTURE,
                            EditorRefreshRequirement.CANVAS,
                            EditorRefreshRequirement.MARK_DIRTY))
                    .afterCommit(() -> refreshDefinitionUi(operation))
                    .build());
        } else {
            applyParameterDefinition(operation, propertyEditor, source, definition, typeChanged, desiredMorphTarget);
            if (decimalChanged || descriptionChanged) {
                applyParameterMetadataWrite(
                        expectedIdentity,
                        expectedModel,
                        definition.id(),
                        source,
                        metadata,
                        decimalChanged,
                        currentDecimalPlaces,
                        descriptionChanged,
                        currentDescription);
            }
            refreshDefinitionUi(operation);
        }
        requireCurrent(expectedIdentity, expectedModel);
    }

    private void applyParameterMetadataWrite(
            final String expectedIdentity,
            final Object expectedModel,
            final ParameterId id,
            final Object source,
            final ParameterMetadata metadata,
            final boolean decimalChanged,
            final int currentDecimalPlaces,
            final boolean descriptionChanged,
            final String currentDescription) {
        authoringWriter.apply(EditorAuthoringWrite.of(
                        "turboism.cubism.parameter.update-definition", "Turboism: Update Parameter Definition")
                .subject(expectedIdentity + ":parameter:" + id.value())
                .refusalLabel("Parameter.updateDefinition")
                .admit((edit, transactionLabel) -> {
                    final Object undo = resolver.construct(
                            "cubism.editor-model.simple-undo.create", transactionLabel, source, null);
                    EditorAuthoringWrite.requireUndoAccepted(
                            resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE),
                            "Editor Parameter Metadata");
                })
                .mutate(() -> {
                    if (decimalChanged) {
                        resolver.invoke(
                                "cubism.editor-model.parameter-source.set-decimal-places",
                                source,
                                Integer.valueOf(metadata.decimalPlaces().getAsInt()));
                    }
                    if (descriptionChanged) {
                        resolver.invoke(
                                "cubism.editor-model.parameter-source.set-description",
                                source,
                                metadata.description().get());
                    }
                })
                .verifyApplied(() -> (!decimalChanged
                                || integerValue(
                                                resolver.invoke(
                                                        "cubism.editor-model.parameter-source.decimal-places", source),
                                                "Editor parameter decimal places are invalid.")
                                        == metadata.decimalPlaces().getAsInt())
                        && (!descriptionChanged
                                || metadata.description()
                                        .get()
                                        .equals(resolver.invoke(
                                                "cubism.editor-model.parameter-source.description", source))))
                .compensate(() -> {
                    if (decimalChanged) {
                        resolver.invoke(
                                "cubism.editor-model.parameter-source.set-decimal-places",
                                source,
                                Integer.valueOf(currentDecimalPlaces));
                    }
                    if (descriptionChanged) {
                        resolver.invoke(
                                "cubism.editor-model.parameter-source.set-description", source, currentDescription);
                    }
                })
                .restored(() -> (!decimalChanged
                                || integerValue(
                                                resolver.invoke(
                                                        "cubism.editor-model.parameter-source.decimal-places", source),
                                                "Editor parameter decimal places are invalid.")
                                        == currentDecimalPlaces)
                        && (!descriptionChanged
                                || currentDescription.equals(
                                        resolver.invoke("cubism.editor-model.parameter-source.description", source))))
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.PARAMETER_STRUCTURE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
    }

    @Override
    public NativeLabelColorState readNativeLabelColor(final NativeLabelColorTarget target) {
        return nativeControlAppearanceAccess.readNativeLabelColor(target);
    }

    @Override
    public void setNativeLabelColor(final NativeLabelColorTarget target, final NativeLabelColor color) {
        nativeControlAppearanceAccess.setNativeLabelColor(target, color);
    }
}
