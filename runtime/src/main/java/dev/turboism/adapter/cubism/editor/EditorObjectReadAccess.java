package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;

import dev.turboism.adapter.cubism.editor.artpath.EditorArtPathPointBindingAccess;
import dev.turboism.adapter.cubism.editor.artpath.EditorArtPathReadViews;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;
import dev.turboism.adapter.cubism.editor.object.rename.EditorObjectBatchRenameAccess;
import dev.turboism.adapter.cubism.editor.parameter.EditorMorphTargetAccess;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.warp.EditorDeformerAndGlueReadViews;
import dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorParameterStructureSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartNameSelectorContract;
import dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.ModelNamingIndex;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.RotationDeformers;
import dev.turboism.sdk.cubism.model.WarpDeformers;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Exact-version Editor projection for ArtMesh, Deformer, and Glue authoring reads.
 *
 * <p>This class owns the ArtMesh projections and composes the write families; the Deformer and
 * Glue read views live in {@link EditorDeformerAndGlueReadViews} and are reached through
 * {@link #deformers}, {@link #warpDeformers}, {@link #rotationDeformers}, and {@link #glues}.</p>
 */
final class EditorObjectReadAccess extends EditorObjectReadAccessSupport
        implements EditorNativeObjectLookup, AutoCloseable {

    @Override
    public void close() {
        RuntimeException first = null;
        for (final AutoCloseable resource : new AutoCloseable[] {
            writes,
            core,
            clipMasks,
            bindingReads,
            batchRenames,
            ownsObjectCallSites ? objectCallSites : null,
            ownsCoreCallSites ? coreCallSites : null
        }) {
            if (resource == null) {
                continue;
            }
            try {
                resource.close();
            } catch (RuntimeException failure) {
                if (first == null) {
                    first = failure;
                } else {
                    first.addSuppressed(failure);
                }
            } catch (Exception failure) {
                final RuntimeException wrapped =
                        new IllegalStateException("Editor object read access close failed", failure);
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

    void bindModelObjectLifecycleEvents(final ModelObjectLifecycleEvents events) {
        final ModelObjectLifecycleEvents checked = Objects.requireNonNull(events, "events");
        this.modelObjectLifecycleEvents = checked;
        this.views.bindModelObjectLifecycleEvents(checked);
        this.artPathViews.bindModelObjectLifecycleEvents(checked);
    }

    void bindMeshEditLifecycleEvents(final MeshEditLifecycleEvents events) {
        this.meshEditLifecycleEvents = Objects.requireNonNull(events, "events");
    }

    void bindParameterStructureLifecycleEvents(
            final dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents events) {
        this.parameterStructureLifecycleEvents = Objects.requireNonNull(events, "events");
    }

    void bindEventBrokerSupplier(final Supplier<dev.turboism.core.event.RuntimeEventBroker> supplier) {
        this.eventBrokerSupplier = supplier == null ? () -> null : supplier;
    }

    EditorObjectReadAccess(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final EditorMorphTargetAccess morphTargetAccess,
            final dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin) {
        this(resolver, currentGuard, morphTargetAccess, evaluatedJoin, null, null, null, null, null, null);
    }

    public EditorObjectReadAccess(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final EditorMorphTargetAccess morphTargetAccess,
            final dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin,
            final java.util.function.Function<String, Boolean> lazyPublish) {
        this(resolver, currentGuard, morphTargetAccess, evaluatedJoin, lazyPublish, null, null, null, null, null);
    }

    public EditorObjectReadAccess(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final EditorMorphTargetAccess morphTargetAccess,
            final dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin,
            final EditorObjectHierarchyEditAccess hierarchyEditAccess,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding) {
        this(
                resolver,
                currentGuard,
                morphTargetAccess,
                evaluatedJoin,
                null,
                hierarchyEditAccess,
                authoringCoordinator,
                authoringBinding,
                null,
                null);
    }

    public EditorObjectReadAccess(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final EditorMorphTargetAccess morphTargetAccess,
            final dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin,
            final EditorObjectHierarchyEditAccess hierarchyEditAccess,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding,
            final GeneratedEditorObjectCallSites sharedObjectCallSites) {
        this(
                resolver,
                currentGuard,
                morphTargetAccess,
                evaluatedJoin,
                null,
                hierarchyEditAccess,
                authoringCoordinator,
                authoringBinding,
                sharedObjectCallSites,
                null);
    }

    public EditorObjectReadAccess(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final EditorMorphTargetAccess morphTargetAccess,
            final dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin,
            final EditorObjectHierarchyEditAccess hierarchyEditAccess,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding,
            final GeneratedEditorObjectCallSites sharedObjectCallSites,
            final GeneratedEditorCoreCallSites sharedCoreCallSites) {
        this(
                resolver,
                currentGuard,
                morphTargetAccess,
                evaluatedJoin,
                null,
                hierarchyEditAccess,
                authoringCoordinator,
                authoringBinding,
                sharedObjectCallSites,
                sharedCoreCallSites);
    }

    public EditorObjectReadAccess(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final EditorMorphTargetAccess morphTargetAccess,
            final dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin,
            final java.util.function.Function<String, Boolean> lazyPublish,
            final EditorObjectHierarchyEditAccess hierarchyEditAccess,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding) {
        this(
                resolver,
                currentGuard,
                morphTargetAccess,
                evaluatedJoin,
                lazyPublish,
                hierarchyEditAccess,
                authoringCoordinator,
                authoringBinding,
                null,
                null);
    }

    public EditorObjectReadAccess(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final EditorMorphTargetAccess morphTargetAccess,
            final dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin,
            final java.util.function.Function<String, Boolean> lazyPublish,
            final EditorObjectHierarchyEditAccess hierarchyEditAccess,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding,
            final GeneratedEditorObjectCallSites sharedObjectCallSites) {
        this(
                resolver,
                currentGuard,
                morphTargetAccess,
                evaluatedJoin,
                lazyPublish,
                hierarchyEditAccess,
                authoringCoordinator,
                authoringBinding,
                sharedObjectCallSites,
                null);
    }

    public EditorObjectReadAccess(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final EditorMorphTargetAccess morphTargetAccess,
            final dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin,
            final java.util.function.Function<String, Boolean> lazyPublish,
            final EditorObjectHierarchyEditAccess hierarchyEditAccess,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding,
            final GeneratedEditorObjectCallSites sharedObjectCallSites,
            final GeneratedEditorCoreCallSites sharedCoreCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsObjectCallSites = sharedObjectCallSites == null;
        this.objectCallSites = sharedObjectCallSites != null
                ? sharedObjectCallSites
                : GeneratedEditorObjectCallSites.bind(this.resolver);
        this.ownsCoreCallSites = sharedCoreCallSites == null;
        this.coreCallSites =
                sharedCoreCallSites != null ? sharedCoreCallSites : GeneratedEditorCoreCallSites.bind(this.resolver);
        this.currentGuard = Objects.requireNonNull(currentGuard, "currentGuard");
        this.morphTargetAccess = Objects.requireNonNull(morphTargetAccess, "morphTargetAccess");
        this.core = new EditorObjectReadCore(
                resolver, currentGuard, evaluatedJoin, lazyPublish, authoringCoordinator, this.objectCallSites);
        // The read access is the composition point for the object write families: one writer over
        // the model access's coordinator is enough, and a read-only composition (no coordinator)
        // simply never writes.
        final EditorAuthoringWriter authoringWriter = authoringCoordinator == null
                ? null
                : new CoordinatorAuthoringWriter(authoringCoordinator, resolver, authoringBinding);
        this.writes = new EditorObjectWriteAccess(
                resolver,
                core,
                hierarchyEditAccess,
                authoringCoordinator,
                authoringBinding,
                authoringWriter,
                this.objectCallSites);
        final EditorObjectInspectorAccess inspector = new EditorObjectInspectorAccess(
                resolver,
                currentGuard,
                core,
                hierarchyEditAccess,
                authoringCoordinator,
                authoringBinding,
                authoringWriter,
                this.objectCallSites);
        this.clipMasks = new EditorObjectClipMaskAccess(resolver, currentGuard, core, writes, this.objectCallSites);
        this.bindingReads = new EditorObjectBindingReadAccess(resolver, morphTargetAccess, core, this.objectCallSites);
        this.batchRenames = new EditorObjectBatchRenameAccess(resolver, currentGuard, authoringWriter);
        this.hierarchyEditAccess = hierarchyEditAccess;
        this.authoringCoordinator = authoringCoordinator;
        this.authoringBinding = authoringBinding;
        if ((authoringCoordinator == null) != (authoringBinding == null)) {
            throw new IllegalArgumentException("authoringCoordinator and authoringBinding must be supplied together");
        }
        this.views = new EditorDeformerAndGlueReadViews(
                resolver,
                currentGuard,
                core,
                writes,
                bindingReads,
                inspector,
                hierarchyEditAccess,
                authoringCoordinator,
                authoringBinding);
        final EditorArtPathPointBindingAccess artPathPointBindings =
                new EditorArtPathPointBindingAccess(resolver, currentGuard, core, authoringWriter);
        this.artPathViews = new EditorArtPathReadViews(
                resolver,
                currentGuard,
                core,
                writes,
                bindingReads,
                inspector,
                hierarchyEditAccess,
                artPathPointBindings,
                authoringCoordinator,
                authoringBinding);
    }

    EditorObjectReadCore.ReadSnapshotScope openReadSnapshotScope() {
        return core.openReadSnapshotScope();
    }

    EditorObjectBindingReadAccess bindingReads() {
        return bindingReads;
    }

    public Drawables drawables(final String identity, final Object source, final Object model) {
        core.requireAuthorized();
        return new EditorDrawables(identity, source, model);
    }

    /**
     * Reads every name and parent link a naming batch needs in one validated traversal.
     *
     * <p>Reading the same facts through live handles re-validates the whole collection per
     * property, so a caller that visits N objects pays N full scans. This projection validates
     * each collection once and then reads only the members it reports. Parameter names and Part
     * names come from capabilities the object-read contract does not require, so a host without
     * them reports the identifier text instead of failing the batch.</p>
     *
     * @param identity the current model binding identity
     * @param source the model source the collections are read from
     * @param model the model instance the collections are read from
     * @return the detached naming index
     */
    dev.turboism.sdk.cubism.model.ModelNamingIndex namingIndex(
            final String identity, final Object source, final Object model) {
        core.requireAuthorized();
        currentGuard.requireCurrent(identity, model);
        final List<ModelNamingIndex.ParameterEntry> parameters = parameterNamingEntries(model);
        final List<ModelNamingIndex.PartEntry> parts = partNamingEntries(source, model);
        final List<EditorObjectReadCore.DeformerRef> deformerRefs = core.deformerRefs(identity, source, model);
        final List<ModelNamingIndex.DeformerEntry> deformers = deformerNamingEntries(deformerRefs, parameters);
        final List<ModelNamingIndex.ArtMeshEntry> artMeshes =
                artMeshNamingEntries(core.artMeshes(identity, source, model), deformerRefs);
        currentGuard.requireCurrent(identity, model);
        return new ModelNamingIndex(parameters, parts, deformers, artMeshes);
    }

    List<ModelNamingIndex.ParameterEntry> parameterNamingEntries(final Object model) {
        final Object parameterSet = coreHandles().modelParameterSet().invoke(model);
        final List<?> parameters = EditorObjectReadCore.list(
                coreHandles().parameterSetParameters().invoke(parameterSet), "Editor parameter collection");
        final boolean namesAuthorized = resolver.authorizesFeature(
                EditorParameterStructureSelectorContract.ADAPTER_SLICE_ID,
                EditorParameterStructureSelectorContract.CAPABILITY_ID,
                EditorParameterStructureSelectorContract.REQUIRED_ALIASES);
        final ArrayList<ModelNamingIndex.ParameterEntry> entries = new ArrayList<>(parameters.size());
        for (Object parameter : parameters) {
            if (!coreHandles().parameterClass().isInstance(parameter)) {
                throw unavailable("Editor parameter collection contains an invalid value.");
            }
            final String id = EditorObjectReadCore.text(
                    coreHandles().idValue().invoke(coreHandles().parameterId().invoke(parameter)),
                    "Editor parameter ID");
            entries.add(new ModelNamingIndex.ParameterEntry(
                    new ParameterId(id), namesAuthorized ? parameterName(parameter, id) : id));
        }
        return List.copyOf(entries);
    }

    String parameterName(final Object parameter, final String id) {
        final Object parameterSource = coreHandles().parameterSource().invoke(parameter);
        if (parameterSource == null) return id;
        final Object value = coreHandles().parameterSourceName().invoke(parameterSource);
        if (value == null) return id;
        if (!(value instanceof String name)) throw unavailable("Editor parameter name is invalid.");
        return name.isBlank() ? id : name;
    }

    List<ModelNamingIndex.PartEntry> partNamingEntries(final Object source, final Object model) {
        final List<?> partSources = EditorObjectReadCore.list(
                coreHandles().modelSourceParts().invoke(source), "Editor Part source collection");
        final boolean namesAuthorized = resolver.authorizesFeature(
                EditorPartNameSelectorContract.ADAPTER_SLICE_ID,
                EditorPartNameSelectorContract.CAPABILITY_ID,
                EditorPartNameSelectorContract.REQUIRED_ALIASES);
        final ArrayList<ModelNamingIndex.PartEntry> entries = new ArrayList<>(partSources.size());
        for (Object partSource : partSources) {
            if (!coreHandles().partSourceClass().isInstance(partSource)) {
                throw unavailable("Editor Part source type is invalid.");
            }
            final PartId id = new PartId(EditorObjectReadCore.text(
                    coreHandles()
                            .partIdValue()
                            .invoke(coreHandles().partSourceId().invoke(partSource)),
                    "Editor Part ID"));
            entries.add(new ModelNamingIndex.PartEntry(id, namesAuthorized ? partName(partSource, id) : id.value()));
        }
        return List.copyOf(entries);
    }

    String partName(final Object partSource, final PartId id) {
        final Object value = coreHandles().partSourceLocalName().invoke(partSource);
        if (value == null) return id.value();
        if (!(value instanceof String name)) throw unavailable("Editor Part display name is invalid.");
        return name.isBlank() ? id.value() : name;
    }

    List<ModelNamingIndex.DeformerEntry> deformerNamingEntries(
            final List<EditorObjectReadCore.DeformerRef> refs, final List<ModelNamingIndex.ParameterEntry> parameters) {
        final java.util.HashMap<String, ParameterId> known = new java.util.HashMap<>();
        for (ModelNamingIndex.ParameterEntry entry : parameters)
            known.put(entry.id().value(), entry.id());
        final java.util.IdentityHashMap<Object, EditorObjectReadCore.DeformerRef> refsBySource =
                new java.util.IdentityHashMap<>();
        for (EditorObjectReadCore.DeformerRef ref : refs) refsBySource.put(ref.source(), ref);
        final ArrayList<ModelNamingIndex.DeformerEntry> entries = new ArrayList<>(refs.size());
        for (EditorObjectReadCore.DeformerRef ref : refs) {
            final Object target = core.targetDeformerSource(ref.source());
            final EditorObjectReadCore.DeformerRef parent = target == null ? null : refsBySource.get(target);
            if (target != null && parent == null) {
                throw unavailable("Editor Deformer target Deformer is outside the active model.");
            }
            final ArrayList<ParameterId> bound = new ArrayList<>();
            for (ParameterId id : bindingReads.parameterIds(ref.source())) {
                bound.add(known.getOrDefault(id.value(), id));
            }
            entries.add(new ModelNamingIndex.DeformerEntry(
                    new DeformerId(ref.id()),
                    core.objectName(ref.source(), ref.id()),
                    ref.kind() == EditorObjectReadCore.Kind.ROTATION,
                    parent == null ? Optional.empty() : Optional.of(new DeformerId(parent.id())),
                    bound));
        }
        return List.copyOf(entries);
    }

    List<ModelNamingIndex.ArtMeshEntry> artMeshNamingEntries(
            final List<EditorObjectReadCore.ObjectRef> refs,
            final List<EditorObjectReadCore.DeformerRef> deformerRefs) {
        final java.util.IdentityHashMap<Object, EditorObjectReadCore.DeformerRef> refsBySource =
                new java.util.IdentityHashMap<>();
        for (EditorObjectReadCore.DeformerRef ref : deformerRefs) refsBySource.put(ref.source(), ref);
        final ArrayList<ModelNamingIndex.ArtMeshEntry> entries = new ArrayList<>(refs.size());
        for (EditorObjectReadCore.ObjectRef ref : refs) {
            final Object target = core.targetDeformerSource(ref.source());
            final EditorObjectReadCore.DeformerRef parent = target == null ? null : refsBySource.get(target);
            if (target != null && parent == null) {
                throw unavailable("Editor ArtMesh target Deformer is outside the active model.");
            }
            entries.add(new ModelNamingIndex.ArtMeshEntry(
                    new ArtMeshId(ref.id()),
                    core.objectName(ref.source(), ref.id()),
                    parent == null ? Optional.empty() : Optional.of(new DeformerId(parent.id())),
                    core.parentPartId(ref.source())));
        }
        return List.copyOf(entries);
    }

    /**
     * Applies one conditional deformer rename batch as one Editor edit.
     *
     * <p>Renaming one deformer at a time pays a full native edit envelope and a palette refresh per
     * deformer, so a batch of hundreds is dominated by refresh work. This path resolves every
     * target from one deformer projection, refuses the batch when any expected name moved, and
     * admits the whole batch inside one edit session.</p>
     *
     * @param identity the current model binding identity
     * @param modelSource the model source the deformers belong to
     * @param model the model instance the deformers belong to
     * @param renames the conditional renames to apply
     * @throws IllegalArgumentException when a deformer appears more than once
     * @throws IllegalStateException when a deformer's expected name no longer matches
     */
    void renameDeformers(
            final String identity,
            final Object modelSource,
            final Object model,
            final List<dev.turboism.sdk.cubism.model.DeformerRename> renames) {
        final List<dev.turboism.sdk.cubism.model.DeformerRename> batch =
                dev.turboism.sdk.cubism.model.DeformerRename.requireUnique(renames);
        if (batch.isEmpty()) return;
        core.requireAuthorized();
        currentGuard.requireCurrent(identity, model);
        final java.util.HashMap<String, EditorObjectReadCore.DeformerRef> refsById = new java.util.HashMap<>();
        for (EditorObjectReadCore.DeformerRef ref : core.deformerRefs(identity, modelSource, model)) {
            refsById.put(ref.id(), ref);
        }
        final ArrayList<EditorObjectHierarchyEditAccess.RenameTarget> targets = new ArrayList<>(batch.size());
        final ArrayList<EditorModelObjectLifecycleSupport.BatchTargetRequest> requests = new ArrayList<>(batch.size());
        for (dev.turboism.sdk.cubism.model.DeformerRename rename : batch) {
            final EditorObjectReadCore.DeformerRef ref =
                    refsById.get(rename.deformerId().value());
            if (ref == null) {
                throw unavailable("Rename target Deformer is outside the active model.");
            }
            final ModelObjectKind kind =
                    ref.kind() == Kind.ROTATION ? ModelObjectKind.ROTATION_DEFORMER : ModelObjectKind.WARP_DEFORMER;
            targets.add(new EditorObjectHierarchyEditAccess.RenameTarget(
                    ref.id(), ref.source(), rename.expectedName(), rename.replacementName()));
            requests.add(new EditorModelObjectLifecycleSupport.BatchTargetRequest(
                    kind,
                    new ModelObjectReference(kind, ref.id()),
                    EditorModelObjectLifecycleSupport.nonBlankName(rename.replacementName())));
        }
        EditorModelObjectLifecycleSupport.runRenameBatch(
                modelObjectLifecycleEvents,
                requests,
                () -> hierarchyEditAccess.renameAll(identity, modelSource, model, targets, "Deformer"));
    }

    /**
     * Applies one conditional multi-object rename batch across Parts, Deformers, ArtMeshes, and
     * Parameters as one Editor edit.
     *
     * @param identity the current model binding identity
     * @param modelSource the model source the objects belong to
     * @param model the model instance the objects belong to
     * @param renames the conditional renames to apply
     * @throws IllegalArgumentException when an object appears more than once
     * @throws IllegalStateException when any target's expected name no longer matches
     */
    void renameObjects(
            final String identity,
            final Object modelSource,
            final Object model,
            final List<dev.turboism.sdk.cubism.model.rename.ObjectRename> renames) {
        final List<dev.turboism.sdk.cubism.model.rename.ObjectRename> batch =
                dev.turboism.sdk.cubism.model.rename.ObjectRename.requireUnique(renames);
        if (batch.isEmpty()) return;
        core.requireAuthorized();
        currentGuard.requireCurrent(identity, model);

        boolean needsParts = false;
        boolean needsDeformers = false;
        boolean needsArtMeshes = false;
        boolean needsParameters = false;
        for (dev.turboism.sdk.cubism.model.rename.ObjectRename rename : batch) {
            switch (rename.kind()) {
                case PART -> needsParts = true;
                case DEFORMER -> needsDeformers = true;
                case ART_MESH -> needsArtMeshes = true;
                case PARAMETER -> needsParameters = true;
            }
        }

        final java.util.HashMap<String, Object> partsById = new java.util.HashMap<>();
        if (needsParts) {
            final List<?> partSources = EditorObjectReadCore.list(
                    coreHandles().modelSourceParts().invoke(modelSource), "Editor Part source collection");
            for (Object partSource : partSources) {
                if (!coreHandles().partSourceClass().isInstance(partSource)) {
                    throw unavailable("Editor Part source type is invalid.");
                }
                final String id = EditorObjectReadCore.text(
                        coreHandles()
                                .partIdValue()
                                .invoke(coreHandles().partSourceId().invoke(partSource)),
                        "Editor Part ID");
                partsById.put(id, partSource);
            }
        }

        final java.util.HashMap<String, EditorObjectReadCore.DeformerRef> deformersById = new java.util.HashMap<>();
        if (needsDeformers) {
            for (EditorObjectReadCore.DeformerRef ref : core.deformerRefs(identity, modelSource, model)) {
                deformersById.put(ref.id(), ref);
            }
        }

        final java.util.HashMap<String, EditorObjectReadCore.ObjectRef> artMeshesById = new java.util.HashMap<>();
        if (needsArtMeshes) {
            for (EditorObjectReadCore.ObjectRef ref : core.artMeshes(identity, modelSource, model)) {
                artMeshesById.put(ref.id(), ref);
            }
        }

        final java.util.HashMap<String, Object> parameterSourcesById = new java.util.HashMap<>();
        if (needsParameters) {
            final Object parameterSet = coreHandles().modelParameterSet().invoke(model);
            final List<?> parameters = EditorObjectReadCore.list(
                    coreHandles().parameterSetParameters().invoke(parameterSet), "Editor parameter collection");
            for (Object parameter : parameters) {
                if (!coreHandles().parameterClass().isInstance(parameter)) {
                    throw unavailable("Editor parameter collection contains an invalid value.");
                }
                final String id = EditorObjectReadCore.text(
                        coreHandles()
                                .idValue()
                                .invoke(coreHandles().parameterId().invoke(parameter)),
                        "Editor parameter ID");
                final Object parameterSource = coreHandles().parameterSource().invoke(parameter);
                if (parameterSource == null) {
                    throw unavailable("Editor parameter source is unavailable: " + id);
                }
                parameterSourcesById.put(id, parameterSource);
            }
        }

        final ArrayList<EditorModelObjectBatchRenameLifecycleSupport.BatchRenameItem> items =
                new ArrayList<>(batch.size());
        for (dev.turboism.sdk.cubism.model.rename.ObjectRename rename : batch) {
            final Object targetSource;
            final ModelObjectKind modelObjectKind;
            switch (rename.kind()) {
                case PART -> {
                    final Object partSource = partsById.get(rename.objectId());
                    if (partSource == null) {
                        throw unavailable("Rename target Part is outside the active model.");
                    }
                    targetSource = partSource;
                    modelObjectKind = ModelObjectKind.PART;
                }
                case DEFORMER -> {
                    final EditorObjectReadCore.DeformerRef ref = deformersById.get(rename.objectId());
                    if (ref == null) {
                        throw unavailable("Rename target Deformer is outside the active model.");
                    }
                    targetSource = ref.source();
                    modelObjectKind = ref.kind() == Kind.ROTATION
                            ? ModelObjectKind.ROTATION_DEFORMER
                            : ModelObjectKind.WARP_DEFORMER;
                }
                case ART_MESH -> {
                    final EditorObjectReadCore.ObjectRef ref = artMeshesById.get(rename.objectId());
                    if (ref == null) {
                        throw unavailable("Rename target ArtMesh is outside the active model.");
                    }
                    targetSource = ref.source();
                    modelObjectKind = ModelObjectKind.ART_MESH;
                }
                case PARAMETER -> {
                    final Object paramSource = parameterSourcesById.get(rename.objectId());
                    if (paramSource == null) {
                        throw unavailable("Rename target Parameter is outside the active model.");
                    }
                    targetSource = paramSource;
                    modelObjectKind = null;
                }
                default -> throw unavailable("Unsupported rename target kind: " + rename.kind());
            }
            final EditorObjectBatchRenameAccess.ObjectRenameTarget target =
                    new EditorObjectBatchRenameAccess.ObjectRenameTarget(
                            rename.kind(),
                            rename.objectId(),
                            targetSource,
                            rename.expectedName(),
                            rename.replacementName());
            items.add(new EditorModelObjectBatchRenameLifecycleSupport.BatchRenameItem(target, modelObjectKind));
        }
        EditorModelObjectBatchRenameLifecycleSupport.runHeterogeneousRenameBatch(
                modelObjectLifecycleEvents,
                parameterStructureLifecycleEvents,
                eventBrokerSupplier.get(),
                identity,
                items,
                effectiveTargets -> batchRenames.renameObjects(identity, modelSource, model, effectiveTargets));
    }

    public Deformers deformers(final String identity, final Object source, final Object model) {
        return views.deformers(identity, source, model);
    }

    public WarpDeformers warpDeformers(final String identity, final Object source, final Object model) {
        return views.warpDeformers(identity, source, model);
    }

    public RotationDeformers rotationDeformers(final String identity, final Object source, final Object model) {
        return views.rotationDeformers(identity, source, model);
    }

    public Glues glues(final String identity, final Object source, final Object model) {
        return views.glues(identity, source, model);
    }

    public ArtPaths artPaths(final String identity, final Object source, final Object model) {
        return artPathViews.artPaths(identity, source, model);
    }

    void replaceArtMeshClipMasks(
            final String identity,
            final Object modelSource,
            final Object model,
            final List<ClipMaskReplacement> replacements) {
        final List<ClipMaskReplacement> batch = List.copyOf(Objects.requireNonNull(replacements, "replacements"));
        if (batch.isEmpty()) {
            throw new IllegalArgumentException("replacements must not be empty");
        }
        final List<EditorModelObjectLifecycleSupport.BatchTargetRequest> requests = batch.stream()
                .map(replacement -> new EditorModelObjectLifecycleSupport.BatchTargetRequest(
                        ModelObjectKind.ART_MESH,
                        new ModelObjectReference(
                                ModelObjectKind.ART_MESH,
                                replacement.targetArtMeshId().value()),
                        Optional.empty()))
                .toList();
        EditorModelObjectLifecycleSupport.runReplaceClipMasks(
                modelObjectLifecycleEvents,
                requests,
                () -> clipMasks.replaceArtMeshClipMasks(identity, modelSource, model, batch));
    }

    void shiftDrawOrders(
            final String identity,
            final Object modelSource,
            final Object model,
            final List<dev.turboism.sdk.cubism.model.DrawOrderShift> shifts) {
        final List<dev.turboism.sdk.cubism.model.DrawOrderShift> batch =
                dev.turboism.sdk.cubism.model.DrawOrderShift.requireUnique(shifts);
        if (batch.isEmpty()) {
            return;
        }
        core.requireAuthorized();
        currentGuard.requireCurrent(identity, model);
        final java.util.HashMap<String, ObjectRef> refsById = new java.util.HashMap<>();
        for (final ObjectRef ref : core.artMeshes(identity, modelSource, model)) {
            refsById.put(ref.id(), ref);
        }
        final ArrayList<EditorObjectWriteAccess.DrawOrderShiftTarget> targets = new ArrayList<>(batch.size());
        for (final dev.turboism.sdk.cubism.model.DrawOrderShift shift : batch) {
            final ObjectRef ref = refsById.get(shift.artMeshId().value());
            if (ref == null) {
                throw new IllegalArgumentException("Draw-order shift target ArtMesh is outside the active model: "
                        + shift.artMeshId().value());
            }
            final Object form = core.artMeshForm(ref.instance());
            final int original = integer(coreHandles().drawableFormDrawOrder().invoke(form), "ArtMesh draw order");
            final int resolved = shift.resolve(original);
            targets.add(new EditorObjectWriteAccess.DrawOrderShiftTarget(ref.source(), form, original, resolved));
        }
        final List<EditorModelObjectLifecycleSupport.BatchTargetRequest> requests = batch.stream()
                .map(shift -> new EditorModelObjectLifecycleSupport.BatchTargetRequest(
                        ModelObjectKind.ART_MESH,
                        new ModelObjectReference(
                                ModelObjectKind.ART_MESH, shift.artMeshId().value()),
                        Optional.empty()))
                .toList();
        EditorModelObjectLifecycleSupport.runShiftDrawOrders(
                modelObjectLifecycleEvents, requests, () -> writes.shiftDrawOrders(modelSource, targets));
    }

    List<ParameterBinding> parameterBindings(
            final String identity, final Object source, final Object model, final ParameterId parameterId) {
        return bindingReads.parameterBindings(identity, source, model, parameterId);
    }

    List<ParameterBinding> parameterBindings(
            String identity, Object source, Object model, ParameterId parameterId, ParameterBindingTarget target) {
        if (authoringCoordinator == null || !authoringCoordinator.sourceBatchActive()) {
            return parameterBindings(identity, source, model, parameterId);
        }
        return bindingReads.targetBindings(identity, source, model, parameterId, target);
    }

    Object bindingTargetSource(
            final String identity, final Object source, final Object model, final ParameterBindingTarget target) {
        return bindingReads.bindingTargetSource(identity, source, model, target);
    }

    final class EditorDrawables implements Drawables {
        final String identity;
        final Object source;
        final Object model;

        EditorDrawables(final String identity, final Object source, final Object model) {
            this.identity = identity;
            this.source = source;
            this.model = model;
        }

        @Override
        public List<Drawable> all() {
            return core.artMeshes(identity, source, model).stream()
                    .map(ref -> (Drawable) new EditorDrawable(identity, source, model, ref))
                    .toList();
        }

        @Override
        public Drawable find(final ArtMeshId id) {
            Objects.requireNonNull(id, "id");
            return core.findArtMeshRefById(identity, source, model, id.value())
                    .map(ref -> (Drawable) new EditorDrawable(identity, source, model, ref))
                    .orElseThrow(() -> new NoSuchElementException("Cubism ArtMesh is absent: " + id.value()));
        }

        @Override
        public dev.turboism.sdk.cubism.model.ArtMeshSourceTriangulation previewSourceTriangulation(
                final ArtMeshGeometry geometry) {
            return EditorHostThread.dispatch("Source triangulation preview", () -> {
                currentGuard.requireCurrent(identity, model);
                return new EditorSourceTriangulationAccess(resolver).preview(geometry);
            });
        }

        @Override
        public void select(final List<ArtMeshId> ids) {
            final List<ArtMeshId> checked = List.copyOf(Objects.requireNonNull(ids, "ids"));
            if (new java.util.HashSet<>(checked).size() != checked.size()) {
                throw new IllegalArgumentException("Duplicate ArtMesh selection ID.");
            }
            final List<Object> sources;
            if (checked.isEmpty()) {
                core.artMeshes(identity, source, model);
                sources = List.of();
            } else if ((core.activeReadSnapshot(identity, source, model) != null && !core.sourceBatchActive())
                    || checked.size() == 1) {
                final java.util.ArrayList<Object> resolved = new java.util.ArrayList<>(checked.size());
                for (ArtMeshId id : checked) {
                    final ObjectRef ref = core.findArtMeshRefById(identity, source, model, id.value())
                            .orElseThrow(() -> new NoSuchElementException("Cubism ArtMesh is absent: " + id.value()));
                    resolved.add(ref.source());
                }
                sources = List.copyOf(resolved);
            } else {
                final var meshes = core.artMeshes(identity, source, model);
                final java.util.HashMap<String, ObjectRef> byId =
                        new java.util.HashMap<>(Math.max(16, (int) (meshes.size() / 0.75F) + 1));
                for (ObjectRef mesh : meshes) {
                    byId.putIfAbsent(mesh.id(), mesh);
                }
                final java.util.ArrayList<Object> resolved = new java.util.ArrayList<>(checked.size());
                for (ArtMeshId id : checked) {
                    final ObjectRef ref = byId.get(id.value());
                    if (ref == null) {
                        throw new NoSuchElementException("Cubism ArtMesh is absent: " + id.value());
                    }
                    resolved.add(ref.source());
                }
                sources = List.copyOf(resolved);
            }
            hierarchyEditAccess.selectArtMeshSources(identity, model, sources);
        }

        @Override
        public Drawable create(final String name, final Part parent, final int index, final ArtMeshGeometry geometry) {
            return createWithSourceGeometry(
                    name,
                    parent,
                    index,
                    geometry,
                    Objects.requireNonNull(geometry, "geometry").positions());
        }

        @Override
        public Drawable createWithSourceGeometry(
                final String name,
                final Part parent,
                final int index,
                final ArtMeshGeometry geometry,
                final List<dev.turboism.sdk.cubism.model.Point2> defaultPositions) {
            final Object parentSource = EditorNativeSources.nativeSourceOf(parent, "Part parent");
            core.requireCurrentPartSource(identity, source, model, parentSource);
            return EditorModelObjectLifecycleSupport.runCreate(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ART_MESH,
                    EditorModelObjectLifecycleSupport.parentRef(parent),
                    EditorModelObjectLifecycleSupport.nonBlankName(name),
                    () -> {
                        final EditorObjectHierarchyEditAccess.CreatedSource created =
                                hierarchyEditAccess.createArtMeshSource(
                                        identity,
                                        source,
                                        model,
                                        name,
                                        parentSource,
                                        false,
                                        index,
                                        geometry,
                                        defaultPositions);
                        return core.artMeshes(identity, source, model).stream()
                                .filter(ref -> ref.source() == created.source())
                                .findFirst()
                                .map(ref -> (Drawable) new EditorDrawable(identity, source, model, ref))
                                .orElseThrow(() ->
                                        unavailable("Created ArtMesh is absent after the Editor instance update."));
                    },
                    created -> new ModelObjectReference(
                            ModelObjectKind.ART_MESH, created.id().value()),
                    Drawable::name);
        }

        @Override
        public List<Drawable> createManyWithSourceGeometry(final List<Drawables.SourceGeometryRequest> requests) {
            final var checked = List.copyOf(requests);
            final List<Optional<ModelObjectReference>> parents = checked.stream()
                    .map(req -> req.parentPartId()
                            .map(partId -> new ModelObjectReference(ModelObjectKind.PART, partId.value())))
                    .toList();
            final List<Optional<String>> names = checked.stream()
                    .map(req -> EditorModelObjectLifecycleSupport.nonBlankName(req.name()))
                    .toList();
            return EditorModelObjectLifecycleSupport.runCreateMany(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ART_MESH,
                    parents,
                    names,
                    () -> EditorHostThread.dispatch("Create ArtMesh batch", () -> {
                        final var created = hierarchyEditAccess.createArtMeshSources(identity, source, model, checked);
                        final var current = new java.util.IdentityHashMap<Object, ObjectRef>();
                        for (var ref : core.artMeshes(identity, source, model)) current.put(ref.source(), ref);
                        return created.stream()
                                .map(item -> {
                                    final var ref = current.get(item.source());
                                    if (ref == null)
                                        throw unavailable("Created ArtMesh is absent after the batch instance update.");
                                    return (Drawable) new EditorDrawable(identity, source, model, ref);
                                })
                                .toList();
                    }),
                    created -> new ModelObjectReference(
                            ModelObjectKind.ART_MESH, created.id().value()),
                    Drawable::name);
        }

        @Override
        public Drawable createHitTest(final Drawables.HitTestArtMeshRequest request) {
            final Drawables.HitTestArtMeshRequest checked = Objects.requireNonNull(request, "request");
            requireHierarchyEditAccess();
            final Optional<ModelObjectReference> parentRef = checked.parentPartId()
                    .map(partId -> new ModelObjectReference(ModelObjectKind.PART, partId.value()));
            return EditorModelObjectLifecycleSupport.runCreate(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ART_MESH,
                    parentRef,
                    EditorModelObjectLifecycleSupport.nonBlankName(checked.name()),
                    () -> EditorHostThread.dispatch("Create Hit-Test ArtMesh", () -> {
                        final EditorObjectHierarchyEditAccess.CreatedSource created =
                                hierarchyEditAccess.createHitTestArtMeshSource(identity, source, model, checked);
                        return core.artMeshes(identity, source, model).stream()
                                .filter(ref -> ref.source() == created.source())
                                .findFirst()
                                .map(ref -> (Drawable) new EditorDrawable(identity, source, model, ref))
                                .orElseThrow(() -> unavailable(
                                        "Created Hit-Test ArtMesh is absent after the Editor instance update."));
                    }),
                    created -> new ModelObjectReference(
                            ModelObjectKind.ART_MESH, created.id().value()),
                    Drawable::name);
        }

        @Override
        public void remove(final Drawable drawable) {
            Objects.requireNonNull(drawable, "drawable");
            final Object nodeSource = EditorNativeSources.nativeSourceOf(drawable, "Drawable");
            core.requireCurrentArtMeshSource(identity, source, model, nodeSource);
            EditorModelObjectLifecycleSupport.runDelete(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ART_MESH,
                    EditorModelObjectLifecycleSupport.objectRef(
                            drawable,
                            ModelObjectKind.ART_MESH,
                            () -> drawable.id().value()),
                    () -> hierarchyEditAccess.remove(identity, source, model, nodeSource, "Drawable"));
        }
    }

    @Override
    void requireHierarchyEditAccess() {
        if (hierarchyEditAccess == null) {
            throw new UnsupportedOperationException(
                    "Object-hierarchy editing is unavailable without the verified Editor hierarchy access.");
        }
    }
    /**
     * Enumerates every drawable ArtMesh and deformer of the bound model generation as
     * native source/instance pairs with hierarchy links, for cross-object authoring
     * operations such as the Warp mirror compensation.
     */
    @Override
    public List<EditorNativeObjectSummary> nativeObjects(
            final String identity, final Object modelSource, final Object model) {
        final List<DeformerRef> deformers = core.deformerRefs(identity, modelSource, model);
        final java.util.IdentityHashMap<Object, String> deformerIds = new java.util.IdentityHashMap<>();
        for (DeformerRef deformer : deformers) deformerIds.put(deformer.source(), deformer.id());
        final ArrayList<EditorNativeObjectSummary> values = new ArrayList<>();
        for (DeformerRef deformer : deformers) {
            values.add(
                    nativeObject(deformer.id(), deformer.source(), deformer.instance(), deformer.kind(), deformerIds));
        }
        for (ObjectRef mesh : core.artMeshes(identity, modelSource, model)) {
            values.add(nativeObject(mesh.id(), mesh.source(), mesh.instance(), Kind.ART_MESH, deformerIds));
        }
        return List.copyOf(values);
    }

    EditorNativeObjectSummary nativeObject(
            final String id,
            final Object source,
            final Object instance,
            final Kind kind,
            final java.util.IdentityHashMap<Object, String> deformerIds) {
        final Object target = core.targetDeformerSource(source);
        final String targetId = target == null ? null : deformerIds.get(target);
        final Object locked = coreHandles().parameterControllableSourceLocked().invoke(source);
        return new EditorNativeObjectSummary(id, source, instance, kind.name(), targetId, Boolean.TRUE.equals(locked));
    }

    /**
     * Native handle for one Editor object: identity, live source and instance, object kind
     * ({@code ART_MESH}/{@code WARP}/{@code ROTATION}), parent-deformer id, and the object's
     * own lock flag. Cross-object authoring must not read the hierarchy-derived lock: the
     * Editor also sets that state for Solo display and for locked ancestors, which are not
     * an explicit lock of this object.
     */
}
