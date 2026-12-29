package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorParameterStructureSelectorContract;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterDefinition;
import dev.turboism.sdk.cubism.model.ParameterMetadata;
import dev.turboism.sdk.cubism.model.ParameterType;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Exact, generation-bound Editor projection for Parameter collection structure writes. */
public final class EditorParameterStructureAccess implements AutoCloseable {

    private static final String STRUCTURE_OPERATION_ID = "cubism.parameter.structure-edit";
    private static final String STRUCTURE_BATCH_OPERATION_ID = "cubism.parameter.structure-edit-batch";

    private final VerifiedMemberResolver resolver;
    private final EditorParameterCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorModelGuard modelGuard;
    private final EditorAuthoringTransactionCoordinator authoringCoordinator;
    private final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding;
    private final EditorAuthoringWriter authoringWriter;
    private volatile ParameterStructureLifecycleEvents lifecycleEvents;

    /**
     * Creates a new editor parameter structure access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringBinding authoring binding
     * @param authoringWriter authoring writer
     */
    public EditorParameterStructureAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding,
            final EditorAuthoringWriter authoringWriter) {
        this(resolver, modelGuard, authoringCoordinator, authoringBinding, authoringWriter, null);
    }

    /**
     * Creates a new editor parameter structure access instance sharing a session call-site table.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringBinding authoring binding
     * @param authoringWriter authoring writer
     * @param sharedCallSites optional shared call-site table owned by the caller
     */
    public EditorParameterStructureAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding,
            final EditorAuthoringWriter authoringWriter,
            final EditorParameterCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.callSites = sharedCallSites != null ? sharedCallSites : EditorParameterCallSites.open(this.resolver);
        this.ownsCallSites = sharedCallSites == null;
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        if ((authoringCoordinator == null) != (authoringBinding == null)) {
            throw new IllegalArgumentException("authoringCoordinator and authoringBinding must be supplied together");
        }
        this.authoringCoordinator = authoringCoordinator;
        this.authoringBinding = authoringBinding;
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
    }

    @Override
    public void close() {
        if (ownsCallSites) {
            callSites.close();
        }
    }

    /**
     * Performs bind lifecycle events on the active editor adapter.
     *
     * @param events events
     */
    public void bindLifecycleEvents(final ParameterStructureLifecycleEvents events) {
        this.lifecycleEvents = events;
    }

    /**
     * Performs create on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param definition definition
     * @param folderId folder id
     * @return create result
     */
    public ParameterId create(
            final String identity,
            final Object source,
            final Object model,
            final ParameterDefinition definition,
            final Optional<ParameterGroupId> folderId) {
        return create(identity, source, model, definition, folderId, ParameterMetadata.empty());
    }

    /**
     * Performs create with optional precision and description metadata on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param definition definition
     * @param folderId folder id
     * @param metadata metadata
     * @return create result
     */
    public ParameterId create(
            final String identity,
            final Object source,
            final Object model,
            final ParameterDefinition definition,
            final Optional<ParameterGroupId> folderId,
            final ParameterMetadata metadata) {
        return EditorHostThread.dispatch(
                "Cubism parameter structure",
                () -> createOnHostThread(identity, source, model, definition, folderId, metadata));
    }

    private ParameterId createOnHostThread(
            final String identity,
            final Object source,
            final Object model,
            final ParameterDefinition definition,
            final Optional<ParameterGroupId> folderId,
            final ParameterMetadata metadata) {
        requireParameterCreateAuthorization();
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(folderId, "folderId");
        Objects.requireNonNull(metadata, "metadata");
        if (metadata.decimalPlaces().isPresent()) {
            requireAuthorization(
                    EditorParameterStructureSelectorContract.PARAMETER_DECIMAL_PLACES_CREATE_ALIASES,
                    "Parameter decimal places editing is unavailable without exact verified host evidence.");
            ParameterMetadata.validateDecimalPlacesForRange(
                    metadata.decimalPlaces().getAsInt(), definition.minimumValue(), definition.maximumValue());
        }
        modelGuard.requireCurrent(identity, model);
        if (findSource(source, model, definition.id()) != null) {
            throw new IllegalArgumentException(
                    "Cubism parameter ID is already present: " + definition.id().value());
        }
        final Object parentGroup =
                folderId.map(id -> requireGroup(source, model, id)).orElseGet(() -> rootGroup(source));
        final ParameterStructureLifecycleEvent.Operation operation =
                ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER;
        final List<ParameterId> affectedIds = List.of(definition.id());
        vetoOrThrow(operation, identity, affectedIds, folderId, Optional.empty(), "Turboism: Create Parameter");
        return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    final ParameterStructureLifecycleEvents events = lifecycleEvents;
                    if (events != null) {
                        events.before(operation, identity, affectedIds, folderId, Optional.empty());
                    }
                    boolean succeeded = false;
                    try {
                        final Object hostId = callSites.construct(
                                "cubism.editor-model.parameter-id.create",
                                definition.id().value());
                        final Object type = definition.type() == ParameterType.BLEND_SHAPE
                                ? callSites.readStaticField("cubism.editor-model.parameter-source.type-morph-target")
                                : callSites.readStaticField("cubism.editor-model.parameter-source.type-normal");
                        final String description = metadata.description().orElse("");
                        final Object hostSource = callSites.construct(
                                "cubism.editor-model.parameter-source.create",
                                hostId,
                                definition.name(),
                                Float.valueOf(definition.minimumValue()),
                                Float.valueOf(definition.maximumValue()),
                                Float.valueOf(definition.defaultValue()),
                                description,
                                null,
                                type);
                        callSites.invoke(
                                "cubism.editor-model.parameter-source.set-repeat",
                                hostSource,
                                Boolean.valueOf(definition.repeat()));
                        if (metadata.decimalPlaces().isPresent()) {
                            resolver.invoke(
                                    "cubism.editor-model.parameter-source.set-decimal-places",
                                    hostSource,
                                    Integer.valueOf(metadata.decimalPlaces().getAsInt()));
                        }
                        final int index = groupChildCount(parentGroup);
                        final java.util.function.Supplier<Object> add = () -> callSites.invoke(
                                "cubism.editor-model.parameter-group-handler.add-parameter-child",
                                groupHandler(parentGroup),
                                hostSource,
                                Integer.valueOf(index));
                        if (authoringCoordinator.ambientScopeActive()) {
                            // On/After(true) below reflect this individual contribution joining the ambient
                            // transaction; if the outer transaction later rolls back, subscribers observe that
                            // via AuthoringTransactionLifecycleEvent.After.
                            writeCreatedParameter(
                                    identity, source, model, parentGroup, hostSource, definition.id(), add);
                        } else {
                            write(
                                    identity,
                                    source,
                                    model,
                                    "Turboism: Create Parameter",
                                    add,
                                    () -> groupChildren(parentGroup).contains(hostSource));
                        }
                        modelGuard.requireCurrent(identity, model);
                        if (events != null) {
                            events.on(operation, identity, affectedIds, folderId, Optional.empty());
                        }
                        succeeded = true;
                        return definition.id();
                    } finally {
                        if (events != null) {
                            events.after(operation, identity, affectedIds, folderId, Optional.empty(), succeeded);
                        }
                    }
                },
                ignored -> true);
    }

    /**
     * Performs create many on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param definitions definitions
     * @param folderId folder id
     * @return create many result
     */
    public List<ParameterId> createMany(
            final String identity,
            final Object source,
            final Object model,
            final List<ParameterDefinition> definitions,
            final Optional<ParameterGroupId> folderId) {
        return EditorHostThread.dispatch(
                "Cubism parameter structure",
                () -> createManyOnHostThread(identity, source, model, definitions, folderId));
    }

    private List<ParameterId> createManyOnHostThread(
            final String identity,
            final Object source,
            final Object model,
            final List<ParameterDefinition> definitions,
            final Optional<ParameterGroupId> folderId) {
        requireAuthorization();
        Objects.requireNonNull(definitions, "definitions");
        Objects.requireNonNull(folderId, "folderId");
        if (definitions.isEmpty()) {
            throw new IllegalArgumentException("definitions must not be empty");
        }
        modelGuard.requireCurrent(identity, model);
        final HashSet<ParameterId> batchIds = new HashSet<>();
        for (ParameterDefinition definition : definitions) {
            Objects.requireNonNull(definition, "definition");
            if (!batchIds.add(definition.id())) {
                throw new IllegalArgumentException("Cubism parameter ID is duplicated within the batch: "
                        + definition.id().value());
            }
        }
        final Set<ParameterId> existingIds = existingSourceIds(model);
        for (ParameterDefinition definition : definitions) {
            if (existingIds.contains(definition.id())) {
                throw new IllegalArgumentException("Cubism parameter ID is already present: "
                        + definition.id().value());
            }
        }
        final List<ParameterId> created = new ArrayList<>(definitions.size());
        for (ParameterDefinition definition : definitions) {
            created.add(definition.id());
        }
        final List<ParameterId> affectedIds = List.copyOf(created);
        final Object parentGroup =
                folderId.map(id -> requireGroup(source, model, id)).orElseGet(() -> rootGroup(source));
        final ParameterStructureLifecycleEvent.Operation operation =
                ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETERS_BATCH;
        vetoOrThrow(operation, identity, affectedIds, folderId, Optional.empty(), "Turboism: Create Parameters");
        return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    final ParameterStructureLifecycleEvents events = lifecycleEvents;
                    if (events != null) {
                        events.before(operation, identity, affectedIds, folderId, Optional.empty());
                    }
                    boolean succeeded = false;
                    try {
                        final List<Object> hostSources = new ArrayList<>(definitions.size());
                        final List<Supplier<Object>> undoSuppliers = new ArrayList<>(definitions.size());
                        final int firstIndex = groupChildCount(parentGroup);
                        for (ParameterDefinition definition : definitions) {
                            final Object hostId = callSites.construct(
                                    "cubism.editor-model.parameter-id.create",
                                    definition.id().value());
                            final Object type = definition.type() == ParameterType.BLEND_SHAPE
                                    ? callSites.readStaticField(
                                            "cubism.editor-model.parameter-source.type-morph-target")
                                    : callSites.readStaticField("cubism.editor-model.parameter-source.type-normal");
                            final Object hostSource = callSites.construct(
                                    "cubism.editor-model.parameter-source.create",
                                    hostId,
                                    definition.name(),
                                    Float.valueOf(definition.minimumValue()),
                                    Float.valueOf(definition.maximumValue()),
                                    Float.valueOf(definition.defaultValue()),
                                    "",
                                    null,
                                    type);
                            callSites.invoke(
                                    "cubism.editor-model.parameter-source.set-repeat",
                                    hostSource,
                                    Boolean.valueOf(definition.repeat()));
                            final int index = firstIndex + hostSources.size();
                            hostSources.add(hostSource);
                            undoSuppliers.add(() -> callSites.invoke(
                                    "cubism.editor-model.parameter-group-handler.add-parameter-child",
                                    groupHandler(parentGroup),
                                    hostSource,
                                    Integer.valueOf(index)));
                        }
                        if (authoringCoordinator.ambientScopeActive()) {
                            for (int i = 0; i < hostSources.size(); i++) {
                                writeCreatedParameter(
                                        identity,
                                        source,
                                        model,
                                        parentGroup,
                                        hostSources.get(i),
                                        definitions.get(i).id(),
                                        undoSuppliers.get(i));
                            }
                        } else {
                            writeBatch(identity, source, model, "Turboism: Create Parameters", undoSuppliers, () -> {
                                final List<?> children = groupChildren(parentGroup);
                                return hostSources.stream().allMatch(children::contains);
                            });
                        }
                        modelGuard.requireCurrent(identity, model);
                        if (events != null) {
                            events.on(operation, identity, affectedIds, folderId, Optional.empty());
                        }
                        succeeded = true;
                        return affectedIds;
                    } finally {
                        if (events != null) {
                            events.after(operation, identity, affectedIds, folderId, Optional.empty(), succeeded);
                        }
                    }
                },
                ignored -> true);
    }

    /**
     * Performs remove many on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param ids ids
     */
    public void removeMany(
            final String identity, final Object source, final Object model, final List<ParameterId> ids) {
        EditorHostThread.dispatch("Cubism parameter structure", () -> {
            removeManyOnHostThread(identity, source, model, ids);
            return null;
        });
    }

    private void removeManyOnHostThread(
            final String identity, final Object source, final Object model, final List<ParameterId> ids) {
        requireAuthorization();
        Objects.requireNonNull(ids, "ids");
        if (ids.isEmpty()) {
            throw new IllegalArgumentException("ids must not be empty");
        }
        modelGuard.requireCurrent(identity, model);
        final HashSet<ParameterId> batchIds = new HashSet<>();
        final List<Supplier<Object>> undoSuppliers = new ArrayList<>(ids.size());
        for (ParameterId id : ids) {
            Objects.requireNonNull(id, "id");
            if (!batchIds.add(id)) {
                throw new IllegalArgumentException("Cubism parameter ID is duplicated within the batch: " + id.value());
            }
            final Object current = requireSource(source, model, id);
            final Object guid = callSites.invoke("cubism.editor-model.parameter-source.guid", current);
            final Object parameterSet = requireParameterSet(model);
            undoSuppliers.add(() -> callSites.invoke(
                    "cubism.editor-model.model-handler.remove-parameter",
                    modelHandler(source),
                    guid,
                    parameterSet,
                    Boolean.TRUE));
        }
        final List<ParameterId> affectedIds = List.copyOf(ids);
        final ParameterStructureLifecycleEvent.Operation operation =
                ParameterStructureLifecycleEvent.Operation.REMOVE_PARAMETERS_BATCH;
        vetoOrThrow(
                operation, identity, affectedIds, Optional.empty(), Optional.empty(), "Turboism: Delete Parameters");
        dev.turboism.core.event.DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
            final ParameterStructureLifecycleEvents events = lifecycleEvents;
            if (events != null) {
                events.before(operation, identity, affectedIds, Optional.empty(), Optional.empty());
            }
            boolean succeeded = false;
            try {
                writeBatch(identity, source, model, "Turboism: Delete Parameters", undoSuppliers, () -> {
                    final Set<ParameterId> remaining = existingSourceIds(model);
                    return ids.stream().noneMatch(remaining::contains);
                });
                modelGuard.requireCurrent(identity, model);
                if (events != null) {
                    events.on(operation, identity, affectedIds, Optional.empty(), Optional.empty());
                }
                succeeded = true;
            } finally {
                if (events != null) {
                    events.after(operation, identity, affectedIds, Optional.empty(), Optional.empty(), succeeded);
                }
            }
        });
    }

    /**
     * Performs copy on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param id id
     * @return copy result
     */
    public ParameterId copy(final String identity, final Object source, final Object model, final ParameterId id) {
        return EditorHostThread.dispatch(
                "Cubism parameter structure", () -> copyOnHostThread(identity, source, model, id));
    }

    private ParameterId copyOnHostThread(
            final String identity, final Object source, final Object model, final ParameterId id) {
        requireAuthorization();
        Objects.requireNonNull(id, "id");
        modelGuard.requireCurrent(identity, model);
        final Object current = requireSource(source, model, id);
        final Object parentGroup = callSites.invoke("cubism.editor-model.parameter-source.parent-group", current);
        if (parentGroup == null) {
            throw new IllegalStateException("Editor parameter source has no parent group.");
        }
        final ParameterStructureLifecycleEvent.Operation operation =
                ParameterStructureLifecycleEvent.Operation.COPY_PARAMETER;
        final List<ParameterId> sourceIds = List.of(id);
        vetoOrThrow(
                operation, identity, sourceIds, Optional.empty(), Optional.empty(), "Turboism: Duplicate Parameter");
        return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    final ParameterStructureLifecycleEvents events = lifecycleEvents;
                    if (events != null) {
                        events.before(operation, identity, sourceIds, Optional.empty(), Optional.empty());
                    }
                    boolean succeeded = false;
                    List<ParameterId> settledIds = sourceIds;
                    try {
                        final Object hostId = callSites.invokeStatic(
                                "cubism.editor-model.model-handler.create-free-id-default",
                                modelHandler(source),
                                callSites.invoke("cubism.editor-model.parameter-source.id", current),
                                null,
                                Integer.valueOf(2),
                                null);
                        final Object type = hostType(current);
                        final Object hostSource = callSites.construct(
                                "cubism.editor-model.parameter-source.create",
                                hostId,
                                text(callSites.invoke("cubism.editor-model.parameter-source.name", current)),
                                number(callSites.invoke("cubism.editor-model.parameter-source.minimum", current)),
                                number(callSites.invoke("cubism.editor-model.parameter-source.maximum", current)),
                                number(callSites.invoke("cubism.editor-model.parameter-source.default", current)),
                                "",
                                null,
                                type);
                        final Object repeat = callSites.invoke("cubism.editor-model.parameter-source.repeat", current);
                        if (!(repeat instanceof Boolean value)) {
                            throw new IllegalStateException("Editor parameter repeat state is unavailable.");
                        }
                        callSites.invoke("cubism.editor-model.parameter-source.set-repeat", hostSource, value);
                        final int index = childIndex(parentGroup, current) + 1;
                        write(
                                identity,
                                source,
                                model,
                                "Turboism: Duplicate Parameter",
                                () -> callSites.invoke(
                                        "cubism.editor-model.parameter-group-handler.add-parameter-child",
                                        groupHandler(parentGroup),
                                        hostSource,
                                        Integer.valueOf(index)),
                                () -> groupChildren(parentGroup).contains(hostSource));
                        modelGuard.requireCurrent(identity, model);
                        final ParameterId copiedId =
                                new ParameterId(text(callSites.invoke("cubism.editor-model.id.value", hostId)));
                        settledIds = List.of(id, copiedId);
                        if (events != null) {
                            events.on(operation, identity, settledIds, Optional.empty(), Optional.empty());
                        }
                        succeeded = true;
                        return copiedId;
                    } finally {
                        if (events != null) {
                            events.after(
                                    operation, identity, settledIds, Optional.empty(), Optional.empty(), succeeded);
                        }
                    }
                },
                ignored -> true);
    }

    /**
     * Performs remove on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param id id
     */
    public void remove(final String identity, final Object source, final Object model, final ParameterId id) {
        EditorHostThread.dispatch("Cubism parameter structure", () -> {
            removeOnHostThread(identity, source, model, id);
            return null;
        });
    }

    private void removeOnHostThread(
            final String identity, final Object source, final Object model, final ParameterId id) {
        requireAuthorization();
        Objects.requireNonNull(id, "id");
        modelGuard.requireCurrent(identity, model);
        final Object current = requireSource(source, model, id);
        final Object guid = callSites.invoke("cubism.editor-model.parameter-source.guid", current);
        final Object parameterSet = requireParameterSet(model);
        final ParameterStructureLifecycleEvent.Operation operation =
                ParameterStructureLifecycleEvent.Operation.REMOVE_PARAMETER;
        final List<ParameterId> affectedIds = List.of(id);
        vetoOrThrow(operation, identity, affectedIds, Optional.empty(), Optional.empty(), "Turboism: Delete Parameter");
        dev.turboism.core.event.DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
            final ParameterStructureLifecycleEvents events = lifecycleEvents;
            if (events != null) {
                events.before(operation, identity, affectedIds, Optional.empty(), Optional.empty());
            }
            boolean succeeded = false;
            try {
                write(
                        identity,
                        source,
                        model,
                        "Turboism: Delete Parameter",
                        () -> callSites.invoke(
                                "cubism.editor-model.model-handler.remove-parameter",
                                modelHandler(source),
                                guid,
                                parameterSet,
                                Boolean.TRUE),
                        () -> !existingSourceIds(model).contains(id));
                modelGuard.requireCurrent(identity, model);
                if (events != null) {
                    events.on(operation, identity, affectedIds, Optional.empty(), Optional.empty());
                }
                succeeded = true;
            } finally {
                if (events != null) {
                    events.after(operation, identity, affectedIds, Optional.empty(), Optional.empty(), succeeded);
                }
            }
        });
    }

    /**
     * Performs add group on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param name name
     * @return add group result
     */
    public ParameterGroupId addGroup(
            final String identity, final Object source, final Object model, final String name) {
        return EditorHostThread.dispatch(
                "Cubism parameter structure", () -> addGroupOnHostThread(identity, source, model, name));
    }

    private ParameterGroupId addGroupOnHostThread(
            final String identity, final Object source, final Object model, final String name) {
        requireFolderCreateAuthorization();
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) throw new IllegalArgumentException("name must not be blank");
        modelGuard.requireCurrent(identity, model);
        final Object root = rootGroup(source);
        final ParameterStructureLifecycleEvent.Operation operation =
                ParameterStructureLifecycleEvent.Operation.CREATE_GROUP;
        final Optional<String> groupNameOpt = Optional.of(name);
        vetoOrThrow(
                operation, identity, List.of(), Optional.empty(), groupNameOpt, "Turboism: Create Parameter Folder");
        return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    final ParameterStructureLifecycleEvents events = lifecycleEvents;
                    if (events != null) {
                        events.before(operation, identity, List.of(), Optional.empty(), groupNameOpt);
                    }
                    boolean succeeded = false;
                    Optional<ParameterGroupId> createdGroupIdOpt = Optional.empty();
                    try {
                        final Object hostGroupId = callSites.invokeStatic(
                                "cubism.editor-model.model-handler.create-free-id-default",
                                modelHandler(source),
                                callSites.construct("cubism.editor-model.parameter-group-id.create", name),
                                null,
                                Integer.valueOf(2),
                                null);
                        // CParameterGroup's constructor Intrinsics.checkNotNullParameter rejects a null guid
                        // (verified host evidence: CParameterGroup(String, CParameterGroupGuid, CParameterGroupId)
                        // with CParameterGroupGuid.<init>()V no-arg constructor).
                        final Object guid = callSites.construct("cubism.editor-model.parameter-group-guid.create");
                        final Object hostGroup = callSites.construct(
                                "cubism.editor-model.parameter-group.create", name, guid, hostGroupId);
                        callSites.invoke(
                                "cubism.editor-model.parameter-group.set-folder-opened", hostGroup, Boolean.FALSE);
                        final int index = groupChildCount(root);
                        write(
                                identity,
                                source,
                                model,
                                "Turboism: Create Parameter Folder",
                                () -> callSites.invoke(
                                        "cubism.editor-model.parameter-group-handler.add-group-child",
                                        groupHandler(root),
                                        hostGroup,
                                        Integer.valueOf(index)),
                                () -> groupChildren(root).contains(hostGroup));
                        modelGuard.requireCurrent(identity, model);
                        final ParameterGroupId createdGroupId = new ParameterGroupId(
                                text(callSites.invoke("cubism.editor-model.id.value", hostGroupId)));
                        createdGroupIdOpt = Optional.of(createdGroupId);
                        if (events != null) {
                            events.on(operation, identity, List.of(), createdGroupIdOpt, groupNameOpt);
                        }
                        succeeded = true;
                        return createdGroupId;
                    } finally {
                        if (events != null) {
                            events.after(operation, identity, List.of(), createdGroupIdOpt, groupNameOpt, succeeded);
                        }
                    }
                },
                ignored -> true);
    }

    /**
     * Performs remove group on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param id id
     */
    public void removeGroup(final String identity, final Object source, final Object model, final ParameterGroupId id) {
        EditorHostThread.dispatch("Cubism parameter structure", () -> {
            removeGroupOnHostThread(identity, source, model, id);
            return null;
        });
    }

    private void removeGroupOnHostThread(
            final String identity, final Object source, final Object model, final ParameterGroupId id) {
        requireAuthorization();
        Objects.requireNonNull(id, "id");
        modelGuard.requireCurrent(identity, model);
        final Object group = requireGroup(source, model, id);
        final Object parent = callSites.invoke("cubism.editor-model.parameter-group.parent", group);
        if (parent == null) {
            throw new IllegalArgumentException("The root parameter folder cannot be deleted.");
        }
        final Object parameterSet = requireParameterSet(model);
        final ParameterStructureLifecycleEvent.Operation operation =
                ParameterStructureLifecycleEvent.Operation.REMOVE_GROUP;
        final Optional<ParameterGroupId> groupIdOpt = Optional.of(id);
        vetoOrThrow(operation, identity, List.of(), groupIdOpt, Optional.empty(), "Turboism: Delete Parameter Folder");
        dev.turboism.core.event.DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
            final ParameterStructureLifecycleEvents events = lifecycleEvents;
            if (events != null) {
                events.before(operation, identity, List.of(), groupIdOpt, Optional.empty());
            }
            boolean succeeded = false;
            try {
                write(
                        identity,
                        source,
                        model,
                        "Turboism: Delete Parameter Folder",
                        () -> callSites.invoke(
                                "cubism.editor-model.parameter-group-handler.remove-descendant",
                                groupHandler(parent),
                                group,
                                parameterSet,
                                Boolean.TRUE,
                                Boolean.TRUE),
                        () -> !groupChildren(parent).contains(group));
                modelGuard.requireCurrent(identity, model);
                if (events != null) {
                    events.on(operation, identity, List.of(), groupIdOpt, Optional.empty());
                }
                succeeded = true;
            } finally {
                if (events != null) {
                    events.after(operation, identity, List.of(), groupIdOpt, Optional.empty(), succeeded);
                }
            }
        });
    }

    /**
     * Performs rename group on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param id id
     * @param name name
     */
    public void renameGroup(
            final String identity,
            final Object source,
            final Object model,
            final ParameterGroupId id,
            final String name) {
        EditorHostThread.dispatch("Cubism parameter structure", () -> {
            renameGroupOnHostThread(identity, source, model, id, name);
            return null;
        });
    }

    private void renameGroupOnHostThread(
            final String identity,
            final Object source,
            final Object model,
            final ParameterGroupId id,
            final String name) {
        requireAuthorization();
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) throw new IllegalArgumentException("name must not be blank");
        modelGuard.requireCurrent(identity, model);
        final Object group = requireGroup(source, model, id);
        final Object current = callSites.invoke("cubism.editor-model.parameter-group.name", group);
        if (current instanceof String existing && existing.equals(name)) return;
        final ParameterStructureLifecycleEvent.Operation operation =
                ParameterStructureLifecycleEvent.Operation.RENAME_GROUP;
        final Optional<ParameterGroupId> groupIdOpt = Optional.of(id);
        final Optional<String> groupNameOpt = Optional.of(name);
        vetoOrThrow(operation, identity, List.of(), groupIdOpt, groupNameOpt, "Turboism: Rename Parameter Folder");
        dev.turboism.core.event.DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
            final ParameterStructureLifecycleEvents events = lifecycleEvents;
            if (events != null) {
                events.before(operation, identity, List.of(), groupIdOpt, groupNameOpt);
            }
            boolean succeeded = false;
            try {
                write(
                        identity,
                        source,
                        model,
                        "Turboism: Rename Parameter Folder",
                        () -> {
                            final Object undo = callSites.construct(
                                    "cubism.editor-model.simple-undo.create",
                                    "Turboism: Rename Parameter Folder",
                                    group,
                                    null);
                            callSites.invoke("cubism.editor-model.parameter-group.set-name", group, name);
                            return undo;
                        },
                        () -> name.equals(callSites.invoke("cubism.editor-model.parameter-group.name", group)));
                modelGuard.requireCurrent(identity, model);
                if (events != null) {
                    events.on(operation, identity, List.of(), groupIdOpt, groupNameOpt);
                }
                succeeded = true;
            } finally {
                if (events != null) {
                    events.after(operation, identity, List.of(), groupIdOpt, groupNameOpt, succeeded);
                }
            }
        });
    }

    /**
     * Updates the description of a parameter group on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param id group id
     * @param description new description (non-null, may be empty)
     */
    public void setGroupDescription(
            final String identity,
            final Object source,
            final Object model,
            final ParameterGroupId id,
            final String description) {
        EditorHostThread.dispatch("Cubism parameter structure", () -> {
            setGroupDescriptionOnHostThread(identity, source, model, id, description);
            return null;
        });
    }

    private void setGroupDescriptionOnHostThread(
            final String identity,
            final Object source,
            final Object model,
            final ParameterGroupId id,
            final String description) {
        requireAuthorization();
        requireAuthorization(
                EditorParameterStructureSelectorContract.GROUP_DESCRIPTION_WRITE_ALIASES,
                "Parameter group description editing is unavailable without exact verified host evidence.");
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(description, "description");
        modelGuard.requireCurrent(identity, model);
        final Object group = requireGroup(source, model, id);
        final Object current = resolver.invoke("cubism.editor-model.parameter-group.description", group);
        if (current instanceof String existing && existing.equals(description)) {
            return;
        }
        write(
                identity,
                source,
                model,
                "Turboism: Set Parameter Folder Description",
                () -> {
                    final Object undo = resolver.construct(
                            "cubism.editor-model.simple-undo.create",
                            "Turboism: Set Parameter Folder Description",
                            group,
                            null);
                    resolver.invoke("cubism.editor-model.parameter-group.set-description", group, description);
                    return undo;
                },
                () -> description.equals(resolver.invoke("cubism.editor-model.parameter-group.description", group)));
        modelGuard.requireCurrent(identity, model);
    }

    /**
     * Performs move parameter on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param parameterId parameter id
     * @param targetGroupId target group id
     */
    public void moveParameter(
            final String identity,
            final Object source,
            final Object model,
            final ParameterId parameterId,
            final ParameterGroupId targetGroupId) {
        EditorHostThread.dispatch("Cubism parameter structure", () -> {
            moveParameterOnHostThread(identity, source, model, parameterId, targetGroupId, null);
            return null;
        });
    }

    /**
     * Performs move parameter on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param parameterId parameter id
     * @param targetGroupId target group id
     * @param insertIndex insert index
     */
    public void moveParameter(
            final String identity,
            final Object source,
            final Object model,
            final ParameterId parameterId,
            final ParameterGroupId targetGroupId,
            final int insertIndex) {
        EditorHostThread.dispatch("Cubism parameter structure", () -> {
            moveParameterOnHostThread(identity, source, model, parameterId, targetGroupId, insertIndex);
            return null;
        });
    }

    private void moveParameterOnHostThread(
            final String identity,
            final Object source,
            final Object model,
            final ParameterId parameterId,
            final ParameterGroupId targetGroupId,
            final Integer insertIndex) {
        requireAuthorization();
        Objects.requireNonNull(parameterId, "parameterId");
        Objects.requireNonNull(targetGroupId, "targetGroupId");
        modelGuard.requireCurrent(identity, model);
        final Object current = requireSource(source, model, parameterId);
        final Object targetGroup = requireGroup(source, model, targetGroupId);
        final List<?> children = groupChildren(targetGroup);
        final int oldIndex = children.indexOf(current);
        final int remaining = children.size() - (oldIndex >= 0 ? 1 : 0);
        final int index = insertIndex == null ? remaining : insertIndex;
        if (index < 0 || index > remaining) {
            throw new IllegalArgumentException("insertIndex is outside the target folder's mixed children.");
        }
        if (oldIndex == index) return;
        final ParameterStructureLifecycleEvent.Operation operation =
                ParameterStructureLifecycleEvent.Operation.MOVE_PARAMETER;
        final List<ParameterId> affectedIds = List.of(parameterId);
        final Optional<ParameterGroupId> groupIdOpt = Optional.of(targetGroupId);
        vetoOrThrow(operation, identity, affectedIds, groupIdOpt, Optional.empty(), "Turboism: Move Parameter");
        dev.turboism.core.event.DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
            final ParameterStructureLifecycleEvents events = lifecycleEvents;
            if (events != null) {
                events.before(operation, identity, affectedIds, groupIdOpt, Optional.empty());
            }
            boolean succeeded = false;
            try {
                write(
                        identity,
                        source,
                        model,
                        "Turboism: Move Parameter",
                        () -> callSites.invoke(
                                "cubism.editor-model.model-handler.move-parameter",
                                modelHandler(source),
                                targetGroup,
                                current,
                                Integer.valueOf(index)),
                        () -> groupChildren(targetGroup).indexOf(current) == index);
                modelGuard.requireCurrent(identity, model);
                if (events != null) {
                    events.on(operation, identity, affectedIds, groupIdOpt, Optional.empty());
                }
                succeeded = true;
            } finally {
                if (events != null) {
                    events.after(operation, identity, affectedIds, groupIdOpt, Optional.empty(), succeeded);
                }
            }
        });
    }

    private void vetoOrThrow(
            final ParameterStructureLifecycleEvent.Operation operation,
            final String modelIdentity,
            final List<ParameterId> parameterIds,
            final Optional<ParameterGroupId> groupId,
            final Optional<String> groupName,
            final String label) {
        final ParameterStructureLifecycleEvents events = lifecycleEvents;
        if (events == null) {
            return;
        }
        final Optional<String> vetoReason = events.veto(operation, modelIdentity, parameterIds, groupId, groupName);
        if (vetoReason.isPresent()) {
            throw new IllegalStateException(label + " vetoed by plugin: " + vetoReason.get());
        }
    }

    private void requireAuthorization() {
        requireAuthorization(
                EditorParameterStructureSelectorContract.REQUIRED_ALIASES,
                "Parameter structure editing is unavailable without exact verified host evidence.");
    }

    private void requireParameterCreateAuthorization() {
        requireAuthorization(
                EditorParameterStructureSelectorContract.PARAMETER_CREATE_REQUIRED_ALIASES,
                "Parameter creation is unavailable without exact verified host evidence.");
    }

    private void requireFolderCreateAuthorization() {
        requireAuthorization(
                EditorParameterStructureSelectorContract.FOLDER_CREATE_REQUIRED_ALIASES,
                "Parameter folder creation is unavailable without exact verified host evidence.");
    }

    private void requireAuthorization(final java.util.Set<String> aliases, final String message) {
        if (!resolver.authorizesFeature(
                EditorParameterStructureSelectorContract.ADAPTER_SLICE_ID,
                EditorParameterStructureSelectorContract.CAPABILITY_ID,
                aliases)) {
            throw new UnsupportedOperationException(message);
        }
    }

    private Object modelHandler(final Object source) {
        final Object handler = callSites.invoke("cubism.editor-model.model-source.handler", source);
        if (!callSites.isInstance("cubism.editor-model.model-handler.class", handler)) {
            throw new IllegalStateException("Editor model handler is unavailable.");
        }
        return handler;
    }

    private Object rootGroup(final Object source) {
        final Object root = callSites.invoke("cubism.editor-model.model-source.root-parameter-group", source);
        if (!callSites.isInstance("cubism.editor-model.parameter-group.class", root)) {
            throw new IllegalStateException("Editor root parameter folder is unavailable.");
        }
        return root;
    }

    private Object groupHandler(final Object group) {
        final Object handler = callSites.invoke("cubism.editor-model.parameter-group.handler", group);
        if (!callSites.isInstance("cubism.editor-model.parameter-group-handler.class", handler)) {
            throw new IllegalStateException("Editor parameter folder handler is unavailable.");
        }
        return handler;
    }

    private int groupChildCount(final Object group) {
        return groupChildren(group).size();
    }

    private int childIndex(final Object group, final Object child) {
        final int index = groupChildren(group).indexOf(child);
        if (index < 0) {
            throw new IllegalStateException("Editor parameter is absent from its declared parent folder.");
        }
        return index;
    }

    private List<?> groupChildren(final Object group) {
        final Object raw = callSites.invoke("cubism.editor-model.parameter-group.children", group);
        if (!(raw instanceof List<?> children)) {
            throw new IllegalStateException("Editor parameter folder children are unavailable.");
        }
        return children;
    }

    private ParameterGroupId groupId(final Object group) {
        final Object hostId = callSites.invoke("cubism.editor-model.parameter-group.id", group);
        return new ParameterGroupId(text(callSites.invoke("cubism.editor-model.id.value", hostId)));
    }

    private Object requireGroup(final Object source, final Object model, final ParameterGroupId id) {
        final Object group = findGroup(rootGroup(source), id);
        if (group == null) {
            throw new NoSuchElementException("Cubism parameter group is absent: " + id.value());
        }
        return group;
    }

    private Object findGroup(final Object group, final ParameterGroupId id) {
        if (groupId(group).equals(id)) return group;
        final Object raw = callSites.invoke("cubism.editor-model.parameter-group.children", group);
        if (!(raw instanceof List<?> children)) {
            throw new IllegalStateException("Editor parameter folder children are unavailable.");
        }
        for (Object child : children) {
            if (!callSites.isInstance("cubism.editor-model.parameter-group.class", child)) {
                continue;
            }
            final Object found = findGroup(child, id);
            if (found != null) return found;
        }
        return null;
    }

    private Object requireParameterSet(final Object model) {
        final Object parameterSet = callSites.invoke("cubism.editor-model.model.parameter-set", model);
        if (!callSites.isInstance("cubism.editor-model.parameter-set.class", parameterSet)) {
            throw new IllegalStateException("Editor parameter set is unavailable.");
        }
        return parameterSet;
    }

    private Object findSource(final Object source, final Object model, final ParameterId id) {
        for (Object parameter : parameters(model)) {
            final Object parameterSource = callSites.invoke("cubism.editor-model.parameter.source", parameter);
            if (parameterSource != null && sourceId(parameterSource).equals(id)) {
                return parameterSource;
            }
        }
        return null;
    }

    private Set<ParameterId> existingSourceIds(final Object model) {
        final Set<ParameterId> ids = new HashSet<>();
        for (Object parameter : parameters(model)) {
            final Object parameterSource = callSites.invoke("cubism.editor-model.parameter.source", parameter);
            if (parameterSource != null) {
                ids.add(sourceId(parameterSource));
            }
        }
        return ids;
    }

    private List<?> parameters(final Object model) {
        final Object raw = callSites.invoke("cubism.editor-model.parameter-set.parameters", requireParameterSet(model));
        if (!(raw instanceof List<?> parameters)) {
            throw new IllegalStateException("Editor parameter collection is unavailable.");
        }
        for (Object parameter : parameters) {
            if (!callSites.isInstance("cubism.editor-model.parameter.class", parameter)) {
                throw new IllegalStateException("Editor parameter collection contains an invalid value.");
            }
        }
        return parameters;
    }

    private Object requireSource(final Object source, final Object model, final ParameterId id) {
        final Object parameterSource = findSource(source, model, id);
        if (parameterSource == null) {
            throw new NoSuchElementException("Cubism parameter is absent: " + id.value());
        }
        return parameterSource;
    }

    private ParameterId sourceId(final Object parameterSource) {
        final Object hostId = callSites.invoke("cubism.editor-model.parameter-source.id", parameterSource);
        return new ParameterId(text(callSites.invoke("cubism.editor-model.id.value", hostId)));
    }

    private Object hostType(final Object parameterSource) {
        final Object type = callSites.invoke("cubism.editor-model.parameter-source.param-type", parameterSource);
        final Object normal = callSites.readStaticField("cubism.editor-model.parameter-source.type-normal");
        return type != null && type.equals(normal)
                ? normal
                : callSites.readStaticField("cubism.editor-model.parameter-source.type-morph-target");
    }

    /** Owns the eager native add before admission can fail; never opens a nested edit. */
    private void writeCreatedParameter(
            final String identity,
            final Object source,
            final Object model,
            final Object parentGroup,
            final Object hostSource,
            final ParameterId parameterId,
            final Supplier<Object> add) {
        requireHostThread("Cubism parameter structure write");
        modelGuard.requireCurrent(identity, model);
        requireAuthorization(
                EditorParameterStructureSelectorContract.TRANSACTION_CREATE_REQUIRED_ALIASES,
                "Transactional parameter creation requires verified recovery and source readback.");
        final Object app = callSites.invokeStatic("cubism.editor-model.app-controller.instance");
        activeDocumentFor(source, app);
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final Object[] undo = new Object[1];
        final Object hostId = callSites.construct("cubism.editor-model.parameter-id.create", parameterId.value());
        final Object sourceSet = callSites.invoke("cubism.editor-model.model-source.parameter-source-set", source);
        final Supplier<Object> registered =
                () -> callSites.invoke("cubism.editor-model.parameter-source-set.get-by-id", sourceSet, hostId);
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                        "cubism.parameter.create",
                        binding.modelIdentity() + ":parameter:" + parameterId.value(),
                        "Turboism: Create Parameter",
                        (edit, label) -> {
                            modelGuard.requireCurrent(identity, model);
                            activeDocumentFor(source, app);
                            undo[0] = add.get();
                            if (!Boolean.TRUE.equals(
                                    callSites.invoke("cubism.editor-model.undo.add", edit, undo[0], Boolean.TRUE))) {
                                throw new IllegalStateException("Cubism rejected parameter creation Undo entry.");
                            }
                            final Object listener = resolver.createFunctionalProxy(
                                    "cubism.editor-model.undo-listener.class", ignored -> {
                                        callSites.invoke("cubism.editor-model.model-source.update-instances", source);
                                        refresh(app);
                                        return null;
                                    });
                            requireListenerAccepted(
                                    callSites.invoke("cubism.editor-model.undo.add-listener", undo[0], listener),
                                    "Create Parameter");
                        },
                        () -> {
                            modelGuard.requireCurrent(identity, model);
                            activeDocumentFor(source, app);
                            // Later binding writers in this same root must see the new parameter now.
                            callSites.invoke("cubism.editor-model.model-source.update-instances", source);
                        },
                        () -> registered.get() == hostSource
                                && hasChild(parentGroup, hostSource)
                                && findSource(source, model, parameterId) == hostSource,
                        () -> {
                            if (undo[0] != null) callSites.invoke("cubism.editor-model.undo.execute-undo", undo[0]);
                            callSites.invoke("cubism.editor-model.model-source.update-instances", source);
                        },
                        () -> registered.get() == null && !hasChild(parentGroup, hostSource),
                        Set.of(
                                EditorRefreshRequirement.MODEL_INSTANCES,
                                EditorRefreshRequirement.PARAMETER_STRUCTURE,
                                EditorRefreshRequirement.CANVAS,
                                EditorRefreshRequirement.MARK_DIRTY),
                        new HistoryEntryDetail(
                                "Create Parameter " + parameterId.value(),
                                HistoryAction.DetailLevel.PARTIAL,
                                HistoryOrigin.turboism(binding.pluginId(), "cubism.parameter.create"),
                                List.of(new HistoryTarget(
                                        "PARAMETER", Optional.of(parameterId.value()), Optional.empty())),
                                List.of(new HistoryChange(
                                        HistoryChange.Operation.ADD,
                                        Optional.of(0),
                                        Optional.of("parameter"),
                                        Optional.empty(),
                                        Optional.of(parameterId.value()))),
                                Optional.empty(),
                                Optional.of("history.detail.parameter-definition-unrecorded"))));
    }

    private boolean hasChild(final Object parentGroup, final Object hostSource) {
        final Object raw = callSites.invoke("cubism.editor-model.parameter-group.children", parentGroup);
        if (!(raw instanceof List<?> children)) {
            throw new IllegalStateException("Editor parameter folder children are unavailable.");
        }
        return children.stream().anyMatch(child -> child == hostSource);
    }

    private void write(
            final String identity,
            final Object source,
            final Object model,
            final String actionName,
            final Supplier<Object> undoSupplier,
            final BooleanSupplier verifyApplied) {
        requireHostThread(actionName);
        modelGuard.requireCurrent(identity, model);
        final Object app = callSites.invokeStatic("cubism.editor-model.app-controller.instance");
        activeDocumentFor(source, app);
        authoringWriter.apply(EditorAuthoringWrite.of(STRUCTURE_OPERATION_ID, actionName)
                .subject(identity + ":parameter-structure:" + actionName)
                .refusalLabel(actionName)
                // The native add/remove/copy returns the Undo object that already performed the
                // write, so the mutation only re-checks the binding it was admitted against.
                .admit((edit, transactionLabel) -> {
                    final Object undo = undoSupplier.get();
                    EditorAuthoringWrite.requireUndoAccepted(
                            callSites.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE), actionName);
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                callSites.invoke("cubism.editor-model.model-source.update-instances", source);
                                refresh(app);
                                return null;
                            });
                    requireListenerAccepted(
                            callSites.invoke("cubism.editor-model.undo.add-listener", undo, listener), actionName);
                })
                .mutate(() -> {
                    modelGuard.requireCurrent(identity, model);
                    activeDocumentFor(source, app);
                })
                .verifyApplied(verifyApplied)
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.PARAMETER_STRUCTURE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
    }

    private void writeBatch(
            final String identity,
            final Object source,
            final Object model,
            final String actionName,
            final List<Supplier<Object>> undoSuppliers,
            final BooleanSupplier verifyApplied) {
        requireHostThread(actionName);
        modelGuard.requireCurrent(identity, model);
        final Object app = callSites.invokeStatic("cubism.editor-model.app-controller.instance");
        activeDocumentFor(source, app);
        authoringWriter.apply(EditorAuthoringWrite.of(STRUCTURE_BATCH_OPERATION_ID, actionName)
                .subject(identity + ":parameter-structure-batch:" + actionName)
                .refusalLabel(actionName)
                // One root edit around the whole batch: every child operation lands in a single
                // Undo entry, never one entry per parameter.
                .admit((edit, transactionLabel) -> {
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                callSites.invoke("cubism.editor-model.model-source.update-instances", source);
                                refresh(app);
                                return null;
                            });
                    requireListenerAccepted(
                            callSites.invoke("cubism.editor-model.undo.add-listener", edit, listener), actionName);
                    for (Supplier<Object> undoSupplier : undoSuppliers) {
                        modelGuard.requireCurrent(identity, model);
                        activeDocumentFor(source, app);
                        final Object undo = undoSupplier.get();
                        EditorAuthoringWrite.requireUndoAccepted(
                                callSites.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE), actionName);
                    }
                })
                .mutate(() -> {
                    modelGuard.requireCurrent(identity, model);
                    activeDocumentFor(source, app);
                })
                .verifyApplied(verifyApplied)
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.PARAMETER_STRUCTURE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
    }

    private Object activeDocumentFor(final Object source, final Object app) {
        final Object document = callSites.invoke("cubism.editor-model.app-controller.current-document", app);
        final Object activeSource = callSites.invoke("cubism.editor-model.modeling-document.model-source", document);
        if (activeSource != source) {
            throw new IllegalStateException(
                    "Cubism document reference is stale for the active Editor model generation.");
        }
        return document;
    }

    private static void requireListenerAccepted(final Object accepted, final String actionName) {
        if (!(accepted instanceof Boolean value) || !value) {
            throw new IllegalStateException("Cubism rejected the " + actionName + " Undo listener.");
        }
    }

    private static void requireHostThread(final String actionName) {
        EditorHostThread.requireHostThread("Cubism parameter structure write: " + actionName);
    }

    private void refresh(final Object app) {
        final Object completePack = callSites.invoke("cubism.editor-model.app-controller.complete-pack", app);
        callSites.invoke("cubism.editor-model.complete-pack.update-parameter", completePack, Boolean.TRUE);
        callSites.invoke("cubism.editor-model.complete-pack.repaint-canvas", completePack, Boolean.TRUE);
    }

    private static String text(final Object value) {
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalStateException("Editor parameter structure text is unavailable.");
        }
        return text;
    }

    private static Float number(final Object value) {
        if (!(value instanceof Number number) || !Float.isFinite(number.floatValue())) {
            throw new IllegalStateException("Editor parameter structure number is unavailable.");
        }
        return number.floatValue();
    }
}
