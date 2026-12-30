package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.bridge.NativeDeformerReparentBridge;
import dev.turboism.adapter.cubism.editor.history.HierarchyRelationCapture;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.object.EditorObjectHierarchyEditAccess.CreatedSource;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtPathAuthoringSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathSelectorContract;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectHierarchyEditSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.model.ModelObjectCreateRequest;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpGrid;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Low-level host hierarchy, undo, and node lookup helpers for {@link EditorObjectHierarchyEditAccess}. */
abstract class EditorObjectHierarchyLowLevelSupport {

    static final int MAX_OBJECT_ID_LENGTH = 128;

    static final String CREATE_PART_ACTION = "Turboism: Create Part";

    static final String CREATE_ART_MESH_ACTION = "Turboism: Create ArtMesh";

    static final String CREATE_HIT_TEST_ART_MESH_ACTION = "Turboism: Create Hit-Test ArtMesh";

    static final String CREATE_WARP_ACTION = "Turboism: Create Warp Deformer";

    static final String CREATE_ROTATION_ACTION = "Turboism: Create Rotation Deformer";

    static final String CREATE_GLUE_ACTION = "Turboism: Create Glue";

    static final String SET_NAME_ACTION = "Turboism: Rename ";

    static final String SET_PARENT_ACTION = "Turboism: Set Parent ";

    static final String EXPAND_PARTS_PALETTE_METHOD = "expandByObjectGuidPartsPalette";

    static final String HIT_TEST_SYSTEM_GROUP_NAME = "System";

    static final String HIT_TEST_EMPTY_IMAGE_NAME = "EmptyImage";

    static final float HIT_TEST_DEFAULT_ORIGIN_RATIO = 0.25f;

    static final float HIT_TEST_DEFAULT_SIZE_RATIO = 0.5f;

    static final float HIT_TEST_UV_MIN = 0.49f;

    static final float HIT_TEST_UV_MAX = 0.51f;

    static final int APPEND_EXTENSION_INDEX = -1;

    static final String FILTER_VALUE_IMAGE_NAME = "Image";

    static final String FILTER_VALUE_TRANSFORM_NAME = "Transform";

    VerifiedMemberResolver resolver;

    EditorModelGuard currentGuard;

    EditorAuthoringTransactionCoordinator authoringCoordinator;

    Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding;

    EditorAuthoringWriter authoringWriter;

    EditorObjectCallSites sharedObjectCallSites;

    volatile EditorObjectHierarchyEditCallSites callSites;

    volatile GeneratedEditorObjectRenameCallSites renameCallSites;

    volatile boolean closed;

    EditorObjectHierarchyEditCallSites handles() {
        if (closed) {
            throw new IllegalStateException("EditorObjectHierarchyEditAccess is closed.");
        }
        EditorObjectHierarchyEditCallSites current = callSites;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (closed) {
                throw new IllegalStateException("EditorObjectHierarchyEditAccess is closed.");
            }
            current = callSites;
            if (current == null) {
                current = EditorObjectHierarchyEditCallSites.bind(resolver, sharedObjectCallSites);
                callSites = current;
            }
            return current;
        }
    }

    GeneratedEditorObjectRenameCallSites renameHandles() {
        if (closed) {
            throw new IllegalStateException("EditorObjectHierarchyEditAccess is closed.");
        }
        GeneratedEditorObjectRenameCallSites current = renameCallSites;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (closed) {
                throw new IllegalStateException("EditorObjectHierarchyEditAccess is closed.");
            }
            current = renameCallSites;
            if (current == null) {
                current = GeneratedEditorObjectRenameCallSites.bind(resolver);
                renameCallSites = current;
            }
            return current;
        }
    }

    /** Releases any prebound native call-site handles held by this hierarchy edit adapter. */
    public synchronized void close() {
        closed = true;
        final EditorObjectHierarchyEditCallSites current = callSites;
        callSites = null;
        if (current != null) {
            current.close();
        }
        final GeneratedEditorObjectRenameCallSites currentRename = renameCallSites;
        renameCallSites = null;
        if (currentRename != null) {
            currentRename.close();
        }
    }

    void initializeGlue(final Object source, final Object modelSource) {
        final Object form = handles().constructors().newGlueFormCreate().construct(source, null);
        initializeKeyformSource(source, form, modelSource, "cubism.editor-model.glue-source.keyforms");
    }

    String localName(final Object nodeSource, final String kindLabel) {
        final Object value = handles().parameterControllableSourceLocalName().invoke(nodeSource);
        if (value == null) return "";
        if (!(value instanceof String name)) {
            throw unavailable("Editor " + kindLabel + " display name is invalid.");
        }
        return name;
    }

    void writeLegacyParent(
            final Object model,
            final Object modelSource,
            final Object nodeSource,
            final Object parentSource,
            final boolean parentIsDeformer,
            final int index,
            final String kindLabel) {
        write(
                "cubism.editor-model.complete-pack.update-deformer-palette",
                kindLabel,
                modelSource,
                nodeSource,
                SET_PARENT_ACTION + kindLabel,
                () -> {
                    if (parentIsDeformer) {
                        final Object parentGuid =
                                handles().parameterControllableSourceGuid().invoke(parentSource);
                        if (NativeDeformerReparentBridge.isAvailable(model, nodeSource, parentGuid)) {
                            handles().modelSourceUpdateInstances().invoke(modelSource);
                            NativeDeformerReparentBridge.reparentPreservingWorldSpace(
                                    model, nodeSource, parentGuid, null);
                        } else {
                            handles()
                                    .parameterControllableSourceSetTargetDeformerGuid()
                                    .invoke(nodeSource, parentGuid);
                        }
                    } else {
                        handles().partSourceAddChild().invoke(parentSource, nodeSource, Integer.valueOf(index));
                    }
                },
                () -> parentIsDeformer
                        ? handles()
                                        .parameterControllableSourceTargetDeformerSource()
                                        .invoke(nodeSource)
                                == parentSource
                        : handles().partSourceParent().invoke(nodeSource) == parentSource);
    }

    /**
     * Read-only native ancestor walk. A cycle is rejected by us with a clear exception because
     * the native {@code addChild}/{@code setTargetDeformerGuid} members do not guard against
     * ancestor cycles themselves (javap evidence, 2026-08-05).
     */
    void rejectCycle(final Object nodeSource, final Object parentSource, final boolean parentIsDeformer) {
        if (parentIsDeformer) {
            final Iterable<?> deformerAncestors = iterable(
                    handles().parameterControllableSourceAllParentDeformers().invoke(parentSource),
                    "Editor Deformer ancestor chain");
            for (Object ancestor : deformerAncestors) {
                if (ancestor == nodeSource) throw cycle(parentSource);
            }
            rejectPartChainCycle(nodeSource, parentSource);
            return;
        }
        rejectPartChainCycle(nodeSource, parentSource);
    }

    void rejectPartChainCycle(final Object nodeSource, final Object parentSource) {
        Object current = parentSource;
        final java.util.IdentityHashMap<Object, Boolean> visited = new java.util.IdentityHashMap<>();
        while (current != null && !visited.containsKey(current)) {
            visited.put(current, Boolean.TRUE);
            if (current == nodeSource) throw cycle(parentSource);
            final Object targetDeformer =
                    handles().parameterControllableSourceTargetDeformerSource().invoke(current);
            if (targetDeformer != null) {
                if (targetDeformer == nodeSource) throw cycle(parentSource);
                for (Object ancestor : iterable(
                        handles()
                                .parameterControllableSourceAllParentDeformers()
                                .invoke(targetDeformer),
                        "Editor Deformer ancestor chain")) {
                    if (ancestor == nodeSource) throw cycle(parentSource);
                }
            }
            current = handles().partSourceParent().invoke(current);
        }
    }

    // ------------------------------------------------------------------
    // native Undo skeleton
    // ------------------------------------------------------------------

    void write(
            final String paletteAlias,
            final String kindLabel,
            final Object modelSource,
            final Object objectSource,
            final String action,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        writeBatch(paletteAlias, kindLabel, modelSource, List.of(objectSource), action, mutation, verifyApplied);
    }

    /**
     * Admits the native Undo entry for a captured relation.
     *
     * <p>Part membership attaches through the host Part handler, whose
     * {@code addChild}/{@code addPartChild} pair performs the detach/attach and hands back the Undo
     * entry that restores it. A plain {@code CPartSource.addChild} changes both parents without
     * recording restorable state, and a parent-owned all-edit entry does not restore the relation
     * either (verified on exact 5.3.02 hosts). Deformer membership stays on the child, whose
     * target-deformer state Undo does restore.</p>
     */
    void admitRelationUndo(
            final Object edit,
            final Object modelSource,
            final Object childSource,
            final HierarchyRelationCapture.Plan plan,
            final String transactionLabel,
            final String kindLabel) {
        final String palette = "cubism.editor-model.complete-pack.update-deformer-palette";
        if (!plan.attachesThroughPartHandler()) {
            admitObjectUndo(edit, modelSource, childSource, transactionLabel, palette, kindLabel + " hierarchy");
            return;
        }
        final Object parentSource = plan.requestedMembershipParent().orElseThrow();
        final Object parentHandler = handles().partSourceHandler().invoke(parentSource);
        if (!handles().partHandlerClass().isInstance(parentHandler)) {
            throw unavailable("Editor Part Undo handler is unavailable.");
        }
        final Object attachUndo = handles()
                .partHandlerAddPartChild()
                .invoke(parentHandler, childSource, Integer.valueOf(plan.requestedIndex()));
        requireUndoAccepted(edit, attachUndo, kindLabel + " hierarchy");
        registerUndoListener(attachUndo, modelSource, palette);
    }

    void admitObjectUndo(
            final Object edit,
            final Object modelSource,
            final Object objectSource,
            final String transactionLabel,
            final String paletteAlias,
            final String operation) {
        final Object objectUndo =
                admitObjectUndoSnapshot(edit, modelSource, objectSource, transactionLabel, paletteAlias, operation);
        registerUndoListener(objectUndo, modelSource, paletteAlias);
    }

    /**
     * Admits one object's Undo snapshot without registering its refresh listener.
     *
     * @return the admitted native Undo object
     */
    Object admitObjectUndoSnapshot(
            final Object edit,
            final Object modelSource,
            final Object objectSource,
            final String transactionLabel,
            final String paletteAlias,
            final String operation) {
        final Object handler = handles().parameterControllableSourceHandler().invoke(objectSource);
        if (!handles().parameterControllableHandlerClass().isInstance(handler)) {
            throw unavailable("Editor object Undo handler is unavailable.");
        }
        final Object objectUndo =
                handles().parameterControllableHandlerCreateUndoForAllEdit().invoke(handler, transactionLabel);
        requireUndoAccepted(edit, objectUndo, operation);
        return objectUndo;
    }

    /** Registers the instance refresh a native Undo/Redo of one relation or object entry triggers. */
    void registerUndoListener(final Object undo, final Object modelSource, final String paletteAlias) {
        final Object app = handles().appControllerInstance().invokeStatic();
        final Object listener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
            handles().modelSourceUpdateInstances().invoke(modelSource);
            refresh(app, paletteAlias);
            return null;
        });
        handles().undoAddListener().invoke(undo, listener);
    }

    /**
     * ArtMesh creation contributes to the ambient authoring root (or opens a standalone
     * transaction when no root is active). The admitted Undo object performs the actual
     * attachment/registration — exactly as the raw skeleton did — while the contribution
     * surface makes the scope record the change so a root transaction commits it once.
     */
    void writeCreatedArtMeshSource(
            final Object modelSource,
            final Object objectSource,
            final String objectId,
            final String objectName,
            final Object parentSource,
            final int index,
            final String action,
            final String paletteAlias,
            final String operation,
            final boolean parentIsDeformer) {
        writeCreatedSourceThroughCoordinator(
                modelSource,
                objectSource,
                objectId,
                objectName,
                parentSource,
                index,
                action,
                paletteAlias,
                operation,
                parentIsDeformer,
                "cubism.art-mesh.create",
                "art-mesh",
                "cubism.editor-model.model-source.all-art-meshes",
                "Create ArtMesh " + objectName,
                "ART_MESH",
                "artMesh");
    }

    void writeCreatedSourceThroughCoordinator(
            final Object modelSource,
            final Object objectSource,
            final String objectId,
            final String objectName,
            final Object parentSource,
            final int index,
            final String action,
            final String paletteAlias,
            final String operation,
            final boolean parentIsDeformer,
            final String contributionOperationId,
            final String contributionIdentitySegment,
            final String registeredAlias,
            final String historyLabel,
            final String targetKind,
            final String changeField) {
        writeCreatedSourceThroughCoordinator(
                null,
                modelSource,
                objectSource,
                objectId,
                objectName,
                parentSource,
                index,
                action,
                paletteAlias,
                operation,
                parentIsDeformer,
                null,
                contributionOperationId,
                contributionIdentitySegment,
                registeredAlias,
                historyLabel,
                targetKind,
                changeField);
    }

    void writeCreatedSourceThroughCoordinator(
            final Object model,
            final Object modelSource,
            final Object objectSource,
            final String objectId,
            final String objectName,
            final Object parentSource,
            final int index,
            final String action,
            final String paletteAlias,
            final String operation,
            final boolean parentIsDeformer,
            final Object nativeReparentTargetGuid,
            final String contributionOperationId,
            final String contributionIdentitySegment,
            final String registeredAlias,
            final String historyLabel,
            final String targetKind,
            final String changeField) {
        final boolean nativePartAttachment = EditorReviewedGeneration.admits(resolver)
                && (CREATE_PART_ACTION.equals(action)
                        || CREATE_ART_MESH_ACTION.equals(action)
                        || CREATE_WARP_ACTION.equals(action)
                        || CREATE_ROTATION_ACTION.equals(action))
                && !parentIsDeformer;
        final Object app = handles().appControllerInstance().invokeStatic();
        final Object modelHandler = handles().modelSourceHandler().invoke(modelSource);
        if (modelHandler == null) {
            throw unavailable("Editor model Undo handler is unavailable.");
        }
        final Object parentHandler;
        if (parentSource == null || parentIsDeformer) {
            parentHandler = null;
        } else {
            parentHandler = handles().parameterControllableSourceHandler().invoke(parentSource);
            if (!handles().parameterControllableHandlerClass().isInstance(parentHandler)) {
                throw unavailable("Editor parent Undo handler is unavailable.");
            }
        }
        if (nativePartAttachment && !handles().partHandlerClass().isInstance(parentHandler)) {
            throw unavailable("Editor Part attachment Undo handler is unavailable.");
        }
        final Object listener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
            handles().modelSourceUpdateInstances().invoke(modelSource);
            refresh(app, paletteAlias);
            return null;
        });
        final EditorAuthoringTransactionCoordinator.Binding binding =
                Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final Object[] admittedUndo = new Object[2];
        authoringCoordinator.mutateCreated(
                binding,
                objectSource,
                new EditorUndoContribution(
                        contributionOperationId,
                        binding.modelIdentity() + ":" + contributionIdentitySegment + ":" + objectId,
                        action,
                        (edit, transactionLabel) -> {
                            final Object addUndo = nativePartAttachment
                                    ? handles()
                                            .partHandlerAddPartChild()
                                            .invoke(parentHandler, objectSource, Integer.valueOf(index))
                                    : handles()
                                            .modelHandlerAddSourceUndo()
                                            .invoke(modelHandler, objectSource, Integer.valueOf(index));
                            admittedUndo[0] = addUndo;
                            // The scope already owns this contribution: a rejected
                            // admission is reverted by recovery (compensation below),
                            // not here.
                            requireUndoAccepted(edit, addUndo, operation);
                            if (nativeReparentTargetGuid != null && model != null) {
                                handles().modelSourceUpdateInstances().invoke(modelSource);
                                NativeDeformerReparentBridge.reparentPreservingWorldSpace(
                                        model, objectSource, nativeReparentTargetGuid, edit);
                            }
                            if (!nativePartAttachment && parentHandler != null) {
                                final Object parentUndo = handles()
                                        .parameterControllableHandlerCreateUndoForAllEdit()
                                        .invoke(parentHandler, action);
                                admittedUndo[1] = parentUndo;
                                requireUndoAccepted(edit, parentUndo, operation + " parent attachment");
                            }
                            handles().undoAddListener().invoke(addUndo, listener);
                        },
                        () -> {
                            if (!nativePartAttachment && parentSource != null) {
                                attachToParent(objectSource, parentSource, parentIsDeformer, index);
                            }
                            handles().modelSourceUpdateInstances().invoke(modelSource);
                        },
                        () -> registered(registeredAlias, modelSource, objectSource),
                        () -> {
                            // undo.execute-undo is verified only on 5.3.02 (mapped in the
                            // Part-create alias set, which authorizes every 5.3.02
                            // ArtMesh create). On 5.2.03 there is no verified revert
                            // primitive, so a residue left by a broken native abort is
                            // reported as RECOVERY_FAILED instead of a false ROLLED_BACK.
                            if (admittedUndo[0] != null && EditorReviewedGeneration.admits(resolver)) {
                                if (admittedUndo[1] != null) {
                                    handles().undoExecuteUndo().invoke(admittedUndo[1]);
                                }
                                handles().undoExecuteUndo().invoke(admittedUndo[0]);
                            }
                        },
                        () -> !registered(registeredAlias, modelSource, objectSource)
                                && (parentSource == null
                                        || parentIsDeformer
                                        || !registered(
                                                "cubism.editor-model.part-source.children",
                                                parentSource,
                                                objectSource)),
                        EnumSet.of(
                                EditorRefreshRequirement.PART_PALETTE,
                                EditorRefreshRequirement.CANVAS,
                                EditorRefreshRequirement.MARK_DIRTY),
                        new HistoryEntryDetail(
                                historyLabel,
                                HistoryAction.DetailLevel.FULL,
                                HistoryOrigin.turboism(binding.pluginId(), contributionOperationId),
                                List.of(new HistoryTarget(targetKind, Optional.of(objectId), Optional.of(objectName))),
                                List.of(new HistoryChange(
                                        HistoryChange.Operation.ADD,
                                        Optional.of(0),
                                        Optional.of(changeField),
                                        Optional.empty(),
                                        Optional.of(objectId),
                                        new HistoryEditContext(
                                                HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                                Optional.empty(),
                                Optional.empty())));
    }

    void publishCreatedBatch(
            final Object modelSource,
            final List<CreatedSource> created,
            final List<String> names,
            final List<Object> parents,
            final String family,
            final String targetKind,
            final String registeredAlias) {
        final String operationId = "cubism." + (family.equals("Part") ? "part" : "art-mesh") + ".create-many";
        final var handlers = new java.util.IdentityHashMap<Object, Object>();
        for (Object parent : parents) {
            if (handlers.containsKey(parent)) continue;
            Object handler = handles().parameterControllableSourceHandler().invoke(parent);
            if (!handles().partHandlerClass().isInstance(handler))
                throw unavailable("Editor Part attachment Undo handler is unavailable.");
            handlers.put(parent, handler);
        }
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final var admitted = new ArrayList<Object>();
        final Object app = handles().appControllerInstance().invokeStatic();
        final var targets = new ArrayList<HistoryTarget>();
        final var changes = new ArrayList<HistoryChange>();
        for (int index = 0; index < Math.min(created.size(), 64); index++) {
            targets.add(
                    new HistoryTarget(targetKind, Optional.of(created.get(index).id()), Optional.of(names.get(index))));
            changes.add(new HistoryChange(
                    HistoryChange.Operation.ADD,
                    Optional.of(index),
                    Optional.of(family.equals("Part") ? "part" : "artMesh"),
                    Optional.empty(),
                    Optional.of(created.get(index).id()),
                    new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of())));
        }
        authoringCoordinator.mutateCreatedMany(
                binding,
                created.stream().map(CreatedSource::source).toList(),
                new EditorUndoContribution(
                        operationId,
                        binding.modelIdentity() + ":batch:" + created.get(0).id(),
                        "Turboism: Create " + family + " batch",
                        (edit, label) -> {
                            for (int index = 0; index < created.size(); index++) {
                                var item = created.get(index);
                                final Object undo = handles()
                                        .partHandlerAddPartChild()
                                        .invoke(handlers.get(parents.get(index)), item.source(), Integer.valueOf(-1));
                                // Own eager insertion even if Undo admission rejects this item.
                                admitted.add(undo);
                                requireUndoAccepted(edit, undo, "Batch " + family + " creation");
                            }
                            if (authoringCoordinator.claimRootUndoListener(
                                    binding, edit, "hierarchy.create-many.refresh")) {
                                final Object listener = resolver.createFunctionalProxy(
                                        "cubism.editor-model.undo-listener.class", ignored -> {
                                            handles()
                                                    .modelSourceUpdateInstances()
                                                    .invoke(modelSource);
                                            refresh(app, "cubism.editor-model.complete-pack.update-part-palette");
                                            return null;
                                        });
                                if (Boolean.FALSE.equals(
                                        handles().undoAddListener().invoke(edit, listener)))
                                    throw unavailable("Editor rejected batch insertion Undo listener.");
                            }
                        },
                        () -> handles().modelSourceUpdateInstances().invoke(modelSource),
                        () -> createdBatchMembership(modelSource, parents, created, registeredAlias, true),
                        () -> {
                            for (int index = admitted.size() - 1; index >= 0; index--)
                                if (admitted.get(index) != null)
                                    handles().undoExecuteUndo().invoke(admitted.get(index));
                        },
                        () -> createdBatchMembership(modelSource, parents, created, registeredAlias, false),
                        EnumSet.of(
                                EditorRefreshRequirement.PART_PALETTE,
                                EditorRefreshRequirement.CANVAS,
                                EditorRefreshRequirement.MARK_DIRTY),
                        new HistoryEntryDetail(
                                "Create " + created.size() + " " + family + " objects",
                                created.size() <= 64
                                        ? HistoryAction.DetailLevel.FULL
                                        : HistoryAction.DetailLevel.PARTIAL,
                                HistoryOrigin.turboism(binding.pluginId(), operationId),
                                targets,
                                changes,
                                Optional.empty(),
                                created.size() <= 64
                                        ? Optional.empty()
                                        : Optional.of("history.detail.transaction-limit"))));
    }

    boolean createdBatchMembership(
            final Object modelSource,
            final List<Object> parents,
            final List<CreatedSource> created,
            final String registeredAlias,
            final boolean present) {
        final Set<Object> sources = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (Object item :
                iterable(handles().registeredSite(registeredAlias).invoke(modelSource), "Created source set"))
            sources.add(item);
        final var children = new java.util.IdentityHashMap<Object, Set<Object>>();
        for (Object parent : parents) {
            if (children.containsKey(parent)) continue;
            final Set<Object> items = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            for (Object item : iterable(handles().partSourceChildren().invoke(parent), "Part children"))
                items.add(item);
            children.put(parent, items);
        }
        for (int index = 0; index < created.size(); index++) {
            Object item = created.get(index).source();
            if (sources.contains(item) != present
                    || children.get(parents.get(index)).contains(item) != present) return false;
        }
        return true;
    }

    boolean registered(final String alias, final Object modelSource, final Object objectSource) {
        for (Object existing :
                iterable(handles().registeredSite(alias).invoke(modelSource), "Editor source collection")) {
            if (existing == objectSource) return true;
        }
        return false;
    }

    static EditorRefreshRequirement paletteRequirement(final String paletteAlias) {
        return "cubism.editor-model.complete-pack.update-part-palette".equals(paletteAlias)
                ? EditorRefreshRequirement.PART_PALETTE
                : EditorRefreshRequirement.DEFORMER_PALETTE;
    }

    void requireUndoAccepted(final Object edit, final Object undo, final String operation) {
        final Object accepted = handles().undoAdd().invoke(edit, undo, Boolean.TRUE);
        if (!(accepted instanceof Boolean value) || !value) {
            throw new IllegalStateException("Cubism rejected the " + operation + " Undo entry.");
        }
    }

    void refresh(final Object app, final String paletteAlias) {
        final Object completePack = handles().appControllerCompletePack().invoke(app);
        handles().paletteSite(paletteAlias).invoke(completePack, Boolean.TRUE);
        handles().completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
    }

    // ------------------------------------------------------------------
    // gates and helpers
    // ------------------------------------------------------------------

    boolean editAuthorized() {
        return resolver.authorizesFeature(
                EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectHierarchyEditSelectorContract.CAPABILITY_ID,
                EditorObjectHierarchyEditSelectorContract.REQUIRED_ALIASES);
    }

    boolean applyToChildrenAuthorized() {
        if (resolver.isCompatibilityBinding()) {
            return false;
        }
        return resolver.authorizesFeature(
                EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectHierarchyEditSelectorContract.APPLY_TO_CHILDREN_CAPABILITY_ID,
                EditorObjectHierarchyEditSelectorContract.APPLY_TO_CHILDREN_REQUIRED_ALIASES);
    }

    void requireApplyToChildrenAuthorized() {
        if (!applyToChildrenAuthorized()) {
            throw new UnsupportedOperationException(
                    "Apply deformer to child elements is unavailable without exact verified host evidence.");
        }
    }

    /**
     * Relation capture available.
     *
     * @return the relation capture available
     */
    public boolean relationCaptureAvailable() {
        return authoringCoordinator != null
                && authoringBinding != null
                && editAuthorized()
                && resolver.authorizesFeature(
                        EditorHistoryReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorHistoryReadSelectorContract.CAPABILITY_ID,
                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES);
    }

    boolean renameAuthorized() {
        return resolver.authorizesFeature(
                EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectHierarchyEditSelectorContract.RENAME_CAPABILITY_ID,
                EditorObjectHierarchyEditSelectorContract.RENAME_REQUIRED_ALIASES);
    }

    boolean artMeshCreateAuthorized() {
        return resolver.authorizesFeature(
                EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectHierarchyEditSelectorContract.ART_MESH_CREATE_CAPABILITY_ID,
                EditorReviewedGeneration.admits(resolver)
                        ? EditorObjectHierarchyEditSelectorContract.ART_MESH_PART_CREATE_5302_REQUIRED_ALIASES
                        : EditorObjectHierarchyEditSelectorContract.ART_MESH_CREATE_REQUIRED_ALIASES);
    }

    boolean hitTestArtMeshCreateAuthorized() {
        return authoringCoordinator != null
                && authoringBinding != null
                && EditorReviewedGeneration.admits(resolver)
                && resolver.authorizesFeature(
                        EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                        EditorObjectHierarchyEditSelectorContract.ART_MESH_CREATE_CAPABILITY_ID,
                        EditorObjectHierarchyEditSelectorContract.HIT_TEST_ART_MESH_CREATE_REQUIRED_ALIASES);
    }

    void requireHitTestArtMeshCreateAuthorized() {
        if (!hitTestArtMeshCreateAuthorized()) {
            throw unavailable("Hit-Test ArtMesh creation is unavailable without exact verified host evidence.");
        }
    }

    boolean glueCreateAuthorized() {
        return resolver.authorizesFeature(
                EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectHierarchyEditSelectorContract.CAPABILITY_ID,
                EditorObjectHierarchyEditSelectorContract.GLUE_CREATE_REQUIRED_ALIASES);
    }

    /**
     * Request.
     *
     * @param request the request
     */
    public void requireCreateSupported(final ModelObjectCreateRequest request) {
        final ModelObjectCreateRequest checked = Objects.requireNonNull(request, "request");
        if (checked instanceof ModelObjectCreateRequest.ArtMesh artMesh) {
            Objects.requireNonNull(artMesh.geometry(), "geometry");
            flatten(artMesh.geometry().positions());
            flatten(artMesh.geometry().uvs());
            requireArtMeshCreateAuthorized();
            return;
        }
        if (checked instanceof ModelObjectCreateRequest.ArtPath artPath) {
            Objects.requireNonNull(artPath.geometry(), "geometry");
            requireArtPathCreateAuthorized();
            return;
        }
        if (checked instanceof ModelObjectCreateRequest.Glue glue) {
            Objects.requireNonNull(glue.drawableA(), "drawableA");
            Objects.requireNonNull(glue.drawableB(), "drawableB");
            if (glue.drawableA().equals(glue.drawableB())) {
                throw new IllegalArgumentException("Glue targets drawableA and drawableB must be distinct ArtMeshes.");
            }
            requireGlueCreateAuthorized();
            return;
        }
        if (checked instanceof ModelObjectCreateRequest.WarpDeformer warp) {
            requireGrid(warp.grid());
        } else if (checked instanceof ModelObjectCreateRequest.RotationDeformer rotation) {
            Objects.requireNonNull(rotation.form(), "form");
        }
        requireEditAuthorized();
    }

    void requireEditAuthorized() {
        if (!editAuthorized()) {
            throw new UnsupportedOperationException(
                    "Editor object-hierarchy editing is unavailable without exact verified host evidence.");
        }
    }

    void requireRenameAuthorized() {
        if (!renameAuthorized()) {
            throw new UnsupportedOperationException(
                    "Editor object renaming is unavailable without exact verified host evidence.");
        }
    }

    void requireArtMeshCreateAuthorized() {
        if (!artMeshCreateAuthorized()) {
            throw new UnsupportedOperationException(
                    "Editor ArtMesh creation is unavailable without exact verified host evidence.");
        }
    }

    void requireArtPathCreateAuthorized() {
        if (!editAuthorized()
                || !resolver.authorizesFeature(
                        EditorArtPathSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathSelectorContract.CAPABILITY_ID,
                        EditorArtPathSelectorContract.REQUIRED_ALIASES)
                || !resolver.authorizesFeature(
                        EditorArtPathAuthoringSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathAuthoringSelectorContract.CAPABILITY_ID,
                        EditorArtPathAuthoringSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath creation requires exact verified Cubism 5.0+ host evidence.");
        }
    }

    void requireGlueCreateAuthorized() {
        if (!glueCreateAuthorized()) {
            throw new UnsupportedOperationException(
                    "Editor Glue creation is unavailable without exact verified host evidence.");
        }
    }

    String nextObjectId(final Object modelSource, final String prefix, final String name) {
        final Set<String> existing = new HashSet<>();
        for (Object source :
                iterable(handles().modelSourceAllObjects().invoke(modelSource), "Editor object collection")) {
            existing.add(objectId(source));
        }
        return nextObjectId(existing, prefix, name);
    }

    String nextObjectId(final Set<String> existing, final String prefix, final String name) {
        final String base = truncate(prefix + slug(name), MAX_OBJECT_ID_LENGTH - 8);
        if (!existing.contains(base)) return base;
        for (int suffix = 2; suffix < 1_000_000; suffix++) {
            final String candidate = truncate(base, MAX_OBJECT_ID_LENGTH - 8) + "_" + suffix;
            if (!existing.contains(candidate)) return candidate;
        }
        throw new IllegalStateException("Could not allocate a unique Cubism ArtMesh ID.");
    }

    void setObjectId(final Object source, final String family, final String id) {
        final dev.turboism.mapping.verification.VerifiedConstructorCallSite idConstructor;
        final String setterAlias;
        switch (family) {
            case "Part" -> {
                idConstructor = handles().constructors().newPartIdCreate();
                setterAlias = "cubism.editor-model.part-source.set-id";
            }
            case "ArtMesh", "ArtPath" -> {
                idConstructor = handles().constructors().newDrawableIdCreate();
                setterAlias = "cubism.editor-model.drawable-source.set-id";
            }
            case "Deformer" -> {
                idConstructor = handles().constructors().newDeformerIdCreate();
                setterAlias = "cubism.editor-model.deformer-source.set-id";
            }
            case "Glue" -> {
                idConstructor = handles().constructors().newGlueIdCreate();
                setterAlias = "cubism.editor-model.glue-source.set-id";
            }
            default -> throw new IllegalArgumentException("Unsupported Editor object ID family: " + family);
        }
        handles().idSetterSite(setterAlias).invoke(source, idConstructor.construct(id));
    }

    String objectId(final Object source) {
        final Object id = handles().parameterControllableSourceId().invoke(source);
        final Object value = handles().idValue().invoke(id);
        if (!(value instanceof String text) || text.isBlank()) {
            throw unavailable("Editor object ID is invalid.");
        }
        return text;
    }

    /**
     * Columns.
     *
     * @param rows the rows
     * @param columns the columns
     * @return the default warp grid
     */
    public static WarpGrid defaultWarpGrid(final int rows, final int columns) {
        if (rows <= 0 || columns <= 0) {
            throw new IllegalArgumentException("rows and columns must be positive");
        }
        final int pointCount = Math.multiplyExact(Math.addExact(rows, 1), Math.addExact(columns, 1));
        final ArrayList<Point2> points = new ArrayList<>(pointCount);
        for (int row = 0; row <= rows; row++) {
            for (int column = 0; column <= columns; column++) {
                points.add(new Point2(column / (float) columns - 0.5F, row / (float) rows - 0.5F));
            }
        }
        return new WarpGrid(rows, columns, false, points);
    }

    static float[] flatten(final List<Point2> points) {
        final List<Point2> checked = Objects.requireNonNull(points, "points");
        final float[] values = new float[Math.multiplyExact(checked.size(), 2)];
        for (int index = 0; index < points.size(); index++) {
            values[index * 2] = points.get(index).x();
            values[index * 2 + 1] = points.get(index).y();
        }
        return values;
    }

    static String slug(final String name) {
        final StringBuilder result = new StringBuilder();
        boolean upper = true;
        for (int offset = 0; offset < name.length(); ) {
            final int codePoint = name.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (codePoint < 128 && Character.isLetterOrDigit(codePoint)) {
                final char value = (char) codePoint;
                result.append(upper ? Character.toUpperCase(value) : value);
                upper = false;
            } else {
                upper = true;
            }
        }
        return result.isEmpty() ? "Object" : result.toString();
    }

    static String truncate(final String value, final int maximum) {
        return value.length() <= maximum ? value : value.substring(0, maximum);
    }

    static String requireName(final String name) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) throw new IllegalArgumentException("name must not be blank");
        return name;
    }

    static WarpGrid requireGrid(final WarpGrid value) {
        final WarpGrid grid = Objects.requireNonNull(value, "grid");
        final long rows = Math.addExact((long) grid.rows(), 1L);
        final long columns = Math.addExact((long) grid.columns(), 1L);
        final long expected = Math.multiplyExact(rows, columns);
        if (expected != grid.controlPoints().size()) {
            throw new IllegalArgumentException("controlPoints size must equal (rows + 1) * (columns + 1)");
        }
        flatten(grid.controlPoints());
        return grid;
    }

    static String requireValidGuidValue(final Object rawValue, final String subject) {
        if (!(rawValue instanceof String value) || value.isBlank()) {
            throw new IllegalStateException(subject + " GUID value is invalid; the Apply deformer to child elements "
                    + "operation must not proceed or report success.");
        }
        return value;
    }

    static Iterable<?> iterable(final Object value, final String label) {
        if (!(value instanceof Iterable<?> iterable)) {
            throw unavailable(label + " is unavailable.");
        }
        final ArrayList<Object> copy = new ArrayList<>();
        iterable.forEach(copy::add);
        return List.copyOf(copy);
    }

    static IllegalArgumentException cycle(final Object parentSource) {
        return new IllegalArgumentException(
                "Cycle rejected: the requested parent is inside the node's own subtree (native source "
                        + parentSource.getClass().getName() + ").");
    }

    static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    abstract void initializeKeyformSource(
            final Object source, final Object form, final Object modelSource, final String keyformsAlias);

    abstract void attachToParent(
            final Object nodeSource, final Object parentSource, final boolean parentIsDeformer, final int index);

    abstract void writeBatch(
            final String paletteAlias,
            final String kindLabel,
            final Object modelSource,
            final List<Object> objectSources,
            final String action,
            final Runnable mutation,
            final BooleanSupplier verifyApplied);
}
