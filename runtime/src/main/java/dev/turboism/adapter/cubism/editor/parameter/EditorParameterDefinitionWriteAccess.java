package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorParameterDefinitionWriteSelectorContract;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterDefinition;
import dev.turboism.sdk.cubism.model.ParameterMetadata;
import dev.turboism.sdk.cubism.model.ParameterType;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Verified Editor-native parameter definition, decimal precision, and description write collaborator. */
public final class EditorParameterDefinitionWriteAccess implements AutoCloseable {

    private static final Set<String> REQUIRED_WITH_METADATA_ALIASES = Stream.concat(
                    EditorParameterDefinitionWriteSelectorContract.REQUIRED_ALIASES.stream(),
                    EditorParameterDefinitionWriteSelectorContract.METADATA_ALIASES.stream())
            .collect(Collectors.toUnmodifiableSet());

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

    private final VerifiedMemberResolver resolver;
    private final GeneratedEditorParameterCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorModelGuard modelGuard;
    private final ParameterSourceLookup sourceLookup;
    private final EditorAuthoringTransactionCoordinator authoringCoordinator;
    private final EditorAuthoringWriter authoringWriter;
    private volatile ParameterStructureLifecycleEvents lifecycleEvents = new ParameterStructureLifecycleEvents();

    /**
     * Creates a new verified parameter definition and metadata write collaborator.
     *
     * @param resolver verified host member resolver
     * @param modelGuard active model generation guard
     * @param sourceLookup parameter source lookup
     * @param authoringCoordinator authoring transaction coordinator
     * @param authoringWriter transactional authoring writer
     */
    public EditorParameterDefinitionWriteAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final ParameterSourceLookup sourceLookup,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final EditorAuthoringWriter authoringWriter) {
        this(resolver, modelGuard, sourceLookup, authoringCoordinator, authoringWriter, null);
    }

    /**
     * Creates a new verified parameter definition and metadata write collaborator sharing a
     * session call-site table.
     *
     * @param resolver verified host member resolver
     * @param modelGuard active model generation guard
     * @param sourceLookup parameter source lookup
     * @param authoringCoordinator authoring transaction coordinator
     * @param authoringWriter transactional authoring writer
     * @param sharedCallSites optional shared call-site table owned by the caller
     */
    public EditorParameterDefinitionWriteAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final ParameterSourceLookup sourceLookup,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final EditorAuthoringWriter authoringWriter,
            final GeneratedEditorParameterCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.callSites = sharedCallSites != null ? sharedCallSites : GeneratedEditorParameterCallSites.bind(resolver);
        this.ownsCallSites = sharedCallSites == null;
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.sourceLookup = Objects.requireNonNull(sourceLookup, "sourceLookup");
        this.authoringCoordinator = Objects.requireNonNull(authoringCoordinator, "authoringCoordinator");
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
    }

    @Override
    public void close() {
        if (ownsCallSites) {
            callSites.close();
        }
    }

    /**
     * Binds the session lifecycle event publisher for parameter definition and metadata edits.
     *
     * @param events the lifecycle event publisher owned by the host session
     */
    public void bindLifecycleEvents(final ParameterStructureLifecycleEvents events) {
        this.lifecycleEvents = Objects.requireNonNull(events, "events");
    }

    /**
     * Sets the decimal precision of one parameter inside a native Undo transaction.
     *
     * @param expectedIdentity expected session identity
     * @param expectedModel expected active model instance
     * @param id parameter identifier
     * @param decimalPlaces decimal precision in {@code [0, 6]}
     */
    public void setDecimalPlaces(
            final String expectedIdentity, final Object expectedModel, final ParameterId id, final int decimalPlaces) {
        ParameterMetadata.validateDecimalPlaces(decimalPlaces);
        if (!resolver.authorizesFeature(
                EditorParameterDefinitionWriteSelectorContract.ADAPTER_SLICE_ID,
                "cubism.editor-model.write",
                PARAMETER_DECIMAL_PLACES_WRITE_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Parameter decimal-places editing is unavailable without exact verified host evidence.");
        }
        modelGuard.requireCurrent(expectedIdentity, expectedModel);
        final Object source = sourceLookup.source(expectedModel, id);
        final float minValue = number(callSites.parameterSourceMinimum().invoke(source));
        final float maxValue = number(callSites.parameterSourceMaximum().invoke(source));
        ParameterMetadata.validateDecimalPlacesForRange(decimalPlaces, minValue, maxValue);
        final int currentDecimalPlaces = integerValue(
                callSites.parameterSourceDecimalPlaces().invoke(source),
                "Editor parameter decimal places are invalid.");
        if (currentDecimalPlaces == decimalPlaces) {
            return;
        }
        final float expectedSnapEpsilon = (float) Math.pow(0.1, decimalPlaces);
        lifecycleEvents.runVetoedVoidLifecycle(
                ParameterStructureLifecycleEvent.Operation.SET_PARAMETER_DECIMAL_PLACES,
                expectedIdentity,
                List.of(id),
                Optional.empty(),
                Optional.empty(),
                "Turboism: Set Parameter Decimal Places",
                () -> {
                    authoringWriter.apply(EditorAuthoringWrite.of(
                                    "turboism.cubism.parameter.set-decimal-places",
                                    "Turboism: Set Parameter Decimal Places")
                            .subject(expectedIdentity + ":parameter:" + id.value())
                            .refusalLabel("Parameter.setDecimalPlaces")
                            .admit((edit, transactionLabel) -> {
                                final Object undo =
                                        callSites.newSimpleUndoCreate().construct(transactionLabel, source, null);
                                EditorAuthoringWrite.requireUndoAccepted(
                                        callSites.undoAdd().invoke(edit, undo, Boolean.TRUE),
                                        "Editor Parameter Decimal Places");
                            })
                            .mutate(() -> callSites
                                    .parameterSourceSetDecimalPlaces()
                                    .invoke(source, Integer.valueOf(decimalPlaces)))
                            .verifyApplied(() -> integerValue(
                                                    callSites
                                                            .parameterSourceDecimalPlaces()
                                                            .invoke(source),
                                                    "Editor parameter decimal places are invalid.")
                                            == decimalPlaces
                                    && Float.compare(
                                                    number(callSites
                                                            .parameterSourceSnapEpsilon()
                                                            .invoke(source)),
                                                    expectedSnapEpsilon)
                                            == 0)
                            .compensate(() -> callSites
                                    .parameterSourceSetDecimalPlaces()
                                    .invoke(source, Integer.valueOf(currentDecimalPlaces)))
                            .restored(() -> integerValue(
                                            callSites
                                                    .parameterSourceDecimalPlaces()
                                                    .invoke(source),
                                            "Editor parameter decimal places are invalid.")
                                    == currentDecimalPlaces)
                            .refresh(EnumSet.of(
                                    EditorRefreshRequirement.PARAMETER_STRUCTURE,
                                    EditorRefreshRequirement.CANVAS,
                                    EditorRefreshRequirement.MARK_DIRTY))
                            .build());
                    modelGuard.requireCurrent(expectedIdentity, expectedModel);
                });
    }

    /**
     * Sets the description of one parameter inside a native Undo transaction.
     *
     * @param expectedIdentity expected session identity
     * @param expectedModel expected active model instance
     * @param id parameter identifier
     * @param description non-null parameter description
     */
    public void setDescription(
            final String expectedIdentity, final Object expectedModel, final ParameterId id, final String description) {
        Objects.requireNonNull(description, "description");
        if (!resolver.authorizesFeature(
                EditorParameterDefinitionWriteSelectorContract.ADAPTER_SLICE_ID,
                "cubism.editor-model.write",
                PARAMETER_DESCRIPTION_WRITE_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Parameter description editing is unavailable without exact verified host evidence.");
        }
        modelGuard.requireCurrent(expectedIdentity, expectedModel);
        final Object source = sourceLookup.source(expectedModel, id);
        final Object rawCurrent = callSites.parameterSourceDescription().invoke(source);
        if (rawCurrent != null && !(rawCurrent instanceof String)) {
            throw unavailable("Editor parameter description is invalid.");
        }
        final String currentDescription = rawCurrent == null ? "" : (String) rawCurrent;
        if (description.equals(currentDescription) && rawCurrent != null) {
            return;
        }
        lifecycleEvents.runVetoedVoidLifecycle(
                ParameterStructureLifecycleEvent.Operation.SET_PARAMETER_DESCRIPTION,
                expectedIdentity,
                List.of(id),
                Optional.empty(),
                Optional.empty(),
                "Turboism: Set Parameter Description",
                () -> {
                    authoringWriter.apply(EditorAuthoringWrite.of(
                                    "turboism.cubism.parameter.set-description", "Turboism: Set Parameter Description")
                            .subject(expectedIdentity + ":parameter:" + id.value())
                            .refusalLabel("Parameter.setDescription")
                            .admit((edit, transactionLabel) -> {
                                final Object undo =
                                        callSites.newSimpleUndoCreate().construct(transactionLabel, source, null);
                                EditorAuthoringWrite.requireUndoAccepted(
                                        callSites.undoAdd().invoke(edit, undo, Boolean.TRUE),
                                        "Editor Parameter Description");
                            })
                            .mutate(() ->
                                    callSites.parameterSourceSetDescription().invoke(source, description))
                            .verifyApplied(() -> description.equals(
                                    callSites.parameterSourceDescription().invoke(source)))
                            .compensate(() ->
                                    callSites.parameterSourceSetDescription().invoke(source, currentDescription))
                            .restored(() -> currentDescription.equals(
                                    callSites.parameterSourceDescription().invoke(source)))
                            .refresh(EnumSet.of(
                                    EditorRefreshRequirement.PARAMETER_STRUCTURE,
                                    EditorRefreshRequirement.CANVAS,
                                    EditorRefreshRequirement.MARK_DIRTY))
                            .build());
                    modelGuard.requireCurrent(expectedIdentity, expectedModel);
                });
    }

    /**
     * Updates a parameter definition and optional metadata atomically.
     *
     * @param expectedIdentity expected session identity
     * @param expectedModel expected active model instance
     * @param currentId current parameter identifier
     * @param definition target parameter definition
     * @param metadata optional metadata overrides
     */
    public void updateDefinition(
            final String expectedIdentity,
            final Object expectedModel,
            final ParameterId currentId,
            final ParameterDefinition definition,
            final ParameterMetadata metadata) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(metadata, "metadata");
        final Set<String> requiredAliases = metadata.isEmpty()
                ? EditorParameterDefinitionWriteSelectorContract.REQUIRED_ALIASES
                : REQUIRED_WITH_METADATA_ALIASES;
        if (!resolver.authorizesFeature(
                EditorParameterDefinitionWriteSelectorContract.ADAPTER_SLICE_ID,
                EditorParameterDefinitionWriteSelectorContract.CAPABILITY_ID,
                requiredAliases)) {
            throw new UnsupportedOperationException(
                    "Parameter definition editing is unavailable without exact verified host evidence.");
        }
        modelGuard.requireCurrent(expectedIdentity, expectedModel);
        final Object source = sourceLookup.source(expectedModel, currentId);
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
                        callSites.parameterSourceDecimalPlaces().invoke(source),
                        "Editor parameter decimal places are invalid.")
                : 0;
        final boolean decimalChanged =
                metadata.decimalPlaces().isPresent() && metadata.decimalPlaces().getAsInt() != currentDecimalPlaces;
        final String currentDescription;
        final boolean descriptionChanged;
        if (metadata.description().isPresent()) {
            final Object rawDesc = callSites.parameterSourceDescription().invoke(source);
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
            lifecycleEvents.runVetoedVoidLifecycle(
                    ParameterStructureLifecycleEvent.Operation.UPDATE_PARAMETER_DEFINITION,
                    expectedIdentity,
                    List.of(currentId),
                    Optional.empty(),
                    Optional.empty(),
                    "Turboism: Update Parameter Definition",
                    () -> {
                        applyParameterMetadataWrite(
                                expectedIdentity,
                                currentId,
                                source,
                                metadata,
                                decimalChanged,
                                currentDecimalPlaces,
                                descriptionChanged,
                                currentDescription);
                        modelGuard.requireCurrent(expectedIdentity, expectedModel);
                    });
            return;
        }

        final Object app = callSites.appControllerInstanceStatic().invokeStatic();
        final Object mainFrame = callSites.appControllerMainFrame().invoke(app);
        final Object palette = callSites.mainFrameParameterPalette().invoke(mainFrame);
        final Object paletteView = callSites.parameterPaletteView().invoke(palette);
        final Object operation = callSites.parameterPaletteViewOperation().invoke(paletteView);
        final Object propertyEditor =
                callSites.parameterOperationPropertyEditorStatic().invokeStatic(operation);
        final Object validator = callSites.parameterOperationValidatorStatic().invokeStatic(operation);
        final Object helper = callSites.parameterHelperInstance().readStatic();

        if (!current.id().equals(definition.id())
                && !booleanValue(
                        callSites
                                .parameterValidatorValidId()
                                .invoke(validator, definition.id().value()),
                        "Editor parameter ID validation is unavailable.")) {
            throw new IllegalArgumentException(
                    "Editor rejected the parameter ID: " + definition.id().value());
        }
        final Object parameterGuid = callSites.parameterSourceGuid().invoke(source);
        if (booleanValue(
                callSites
                        .parameterValidatorKeysOutsideRange()
                        .invoke(
                                validator,
                                parameterGuid,
                                Float.valueOf(definition.minimumValue()),
                                Float.valueOf(definition.maximumValue())),
                "Editor parameter range validation is unavailable.")) {
            throw new ValidationRejectedException("The requested range would exclude existing parameter keys.");
        }

        final boolean desiredMorphTarget = definition.type() == ParameterType.BLEND_SHAPE;
        final boolean typeChanged = current.type() != definition.type();
        if (typeChanged) {
            if (!booleanValue(
                    callSites.parameterValidatorSupportsType().invoke(validator, Boolean.valueOf(desiredMorphTarget)),
                    "Editor parameter type capability is unavailable.")) {
                throw new ValidationRejectedException(
                        "The active Editor target does not support the requested parameter type.");
            }
            if (hasParameterBindings(source)) {
                throw new ValidationRejectedException(
                        "Cannot change Blend Shape because the parameter is bound to one or more model objects.");
            }
            if (desiredMorphTarget
                    && !booleanValue(
                            callSites.parameterHelperMorphTargetEligible().invoke(helper, source),
                            "Editor morph-target eligibility is unavailable.")) {
                throw new ValidationRejectedException(
                        "The parameter's effect-group role blocks Blend Shape conversion.");
            }
            if (booleanValue(
                    callSites
                            .parameterValidatorRejectTypeChange()
                            .invoke(validator, source, Boolean.valueOf(desiredMorphTarget), Boolean.FALSE),
                    "Editor parameter type validation is unavailable.")) {
                throw new ValidationRejectedException("The Editor rejected the requested parameter type change.");
            }
        }
        if (current.repeat() != definition.repeat()) {
            if (!booleanValue(
                    callSites
                            .parameterValidatorAllowRepeat()
                            .invoke(validator, source, Boolean.valueOf(definition.repeat())),
                    "Editor parameter repeat validation is unavailable.")) {
                throw new ValidationRejectedException("The Editor rejected the requested repeat setting.");
            }
        }

        if (booleanValue(
                callSites
                        .parameterValidatorDefaultChangeAffectsMorphTarget()
                        .invoke(validator, source, Float.valueOf(definition.defaultValue())),
                "Editor morph-target default validation is unavailable.")) {
            throw new ValidationRejectedException("Changing this default would affect existing morph-target keyforms.");
        }

        final boolean currentMorphTarget = current.type() == ParameterType.BLEND_SHAPE;
        final List<ParameterId> affectedParameterIds =
                currentId.equals(definition.id()) ? List.of(currentId) : List.of(currentId, definition.id());
        lifecycleEvents.runVetoedVoidLifecycle(
                ParameterStructureLifecycleEvent.Operation.UPDATE_PARAMETER_DEFINITION,
                expectedIdentity,
                affectedParameterIds,
                Optional.empty(),
                Optional.empty(),
                "Turboism: Update Parameter Definition",
                () -> {
                    if (authoringCoordinator.ambientScopeActive()) {
                        final Object parameterSet =
                                callSites.modelParameterSet().invoke(expectedModel);
                        authoringWriter.apply(EditorAuthoringWrite.of(
                                        "turboism.cubism.parameter.update-definition",
                                        "Turboism: Update Parameter Definition")
                                .subject(expectedIdentity + ":parameter:" + currentId.value())
                                .refusalLabel("Parameter.updateDefinition")
                                .admit((edit, transactionLabel) -> {
                                    final Object parameterUndo = callSites
                                            .newSimpleUndoCreate()
                                            .construct(transactionLabel, parameterSet, null);
                                    EditorAuthoringWrite.requireUndoAccepted(
                                            callSites.undoAdd().invoke(edit, parameterUndo, Boolean.TRUE),
                                            "Editor Parameter Definition");
                                })
                                .mutate(() -> {
                                    applyParameterDefinition(
                                            operation,
                                            propertyEditor,
                                            source,
                                            definition,
                                            typeChanged,
                                            desiredMorphTarget);
                                    if (decimalChanged) {
                                        callSites
                                                .parameterSourceSetDecimalPlaces()
                                                .invoke(
                                                        source,
                                                        Integer.valueOf(metadata.decimalPlaces()
                                                                .getAsInt()));
                                    }
                                    if (descriptionChanged) {
                                        callSites
                                                .parameterSourceSetDescription()
                                                .invoke(
                                                        source,
                                                        metadata.description().get());
                                    }
                                })
                                .verifyApplied(() -> matchesApplied(
                                        source, definition, metadata, decimalChanged, descriptionChanged))
                                .compensate(() -> {
                                    applyParameterDefinition(
                                            operation,
                                            propertyEditor,
                                            source,
                                            current,
                                            typeChanged,
                                            currentMorphTarget);
                                    if (decimalChanged) {
                                        callSites
                                                .parameterSourceSetDecimalPlaces()
                                                .invoke(source, Integer.valueOf(currentDecimalPlaces));
                                    }
                                    if (descriptionChanged) {
                                        callSites
                                                .parameterSourceSetDescription()
                                                .invoke(source, currentDescription);
                                    }
                                })
                                .restored(() -> matchesRestored(
                                        source,
                                        current,
                                        decimalChanged,
                                        currentDecimalPlaces,
                                        descriptionChanged,
                                        currentDescription))
                                .refresh(EnumSet.of(
                                        EditorRefreshRequirement.PARAMETER_STRUCTURE,
                                        EditorRefreshRequirement.CANVAS,
                                        EditorRefreshRequirement.MARK_DIRTY))
                                .afterCommit(() -> refreshDefinitionUi(operation))
                                .build());
                    } else {
                        boolean definitionApplied = false;
                        try {
                            // Native PropertyEditor.updateDefinition opens one GroupUndo, snapshots the entire
                            // CParameterSource (including decimalPlaces and description) via SimpleUndo before
                            // mutating, attaches the GroupUndo UndoRedoListener rebuild callback, and commits
                            // that single GroupUndo. Applying decimalPlaces/description immediately afterwards
                            // keeps everything inside that single native Undo entry: SimpleUndo lazily captures
                            // redoData on the first undo() and restores both definition and metadata atomically.
                            applyParameterDefinition(
                                    operation, propertyEditor, source, definition, typeChanged, desiredMorphTarget);
                            definitionApplied = true;
                            if (decimalChanged) {
                                callSites
                                        .parameterSourceSetDecimalPlaces()
                                        .invoke(
                                                source,
                                                Integer.valueOf(
                                                        metadata.decimalPlaces().getAsInt()));
                            }
                            if (descriptionChanged) {
                                callSites
                                        .parameterSourceSetDescription()
                                        .invoke(source, metadata.description().get());
                            }
                            if (!matchesApplied(source, definition, metadata, decimalChanged, descriptionChanged)) {
                                throw new IllegalStateException("Editor parameter definition postcondition failed.");
                            }
                            refreshDefinitionUi(operation);
                        } catch (ValidationRejectedException rejected) {
                            throw rejected;
                        } catch (RuntimeException | Error failure) {
                            // @containment-exempt: restore previous parameter definition and metadata on failure
                            try {
                                if (decimalChanged) {
                                    callSites
                                            .parameterSourceSetDecimalPlaces()
                                            .invoke(source, Integer.valueOf(currentDecimalPlaces));
                                }
                                if (descriptionChanged) {
                                    callSites.parameterSourceSetDescription().invoke(source, currentDescription);
                                }
                                if (definitionApplied) {
                                    applyParameterDefinition(
                                            operation,
                                            propertyEditor,
                                            source,
                                            current,
                                            typeChanged,
                                            currentMorphTarget);
                                    refreshDefinitionUi(operation);
                                }
                                if (!matchesRestored(
                                        source,
                                        current,
                                        decimalChanged,
                                        currentDecimalPlaces,
                                        descriptionChanged,
                                        currentDescription)) {
                                    throw new IllegalStateException(
                                            "Editor parameter definition rollback verification failed for "
                                                    + currentId.value());
                                }
                            } catch (RuntimeException | Error rollbackFailure) {
                                // @containment-exempt: fatal prioritized before rethrow
                                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
                            }
                            throw failure;
                        }
                    }
                    modelGuard.requireCurrent(expectedIdentity, expectedModel);
                });
    }

    private void applyParameterMetadataWrite(
            final String expectedIdentity,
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
                    final Object undo = callSites.newSimpleUndoCreate().construct(transactionLabel, source, null);
                    EditorAuthoringWrite.requireUndoAccepted(
                            callSites.undoAdd().invoke(edit, undo, Boolean.TRUE), "Editor Parameter Metadata");
                })
                .mutate(() -> {
                    if (decimalChanged) {
                        callSites
                                .parameterSourceSetDecimalPlaces()
                                .invoke(
                                        source,
                                        Integer.valueOf(metadata.decimalPlaces().getAsInt()));
                    }
                    if (descriptionChanged) {
                        callSites
                                .parameterSourceSetDescription()
                                .invoke(source, metadata.description().get());
                    }
                })
                .verifyApplied(() -> matchesMetadata(
                        source,
                        decimalChanged,
                        decimalChanged ? metadata.decimalPlaces().getAsInt() : 0,
                        descriptionChanged,
                        descriptionChanged ? metadata.description().get() : null))
                .compensate(() -> {
                    if (decimalChanged) {
                        callSites
                                .parameterSourceSetDecimalPlaces()
                                .invoke(source, Integer.valueOf(currentDecimalPlaces));
                    }
                    if (descriptionChanged) {
                        callSites.parameterSourceSetDescription().invoke(source, currentDescription);
                    }
                })
                .restored(() -> matchesMetadata(
                        source, decimalChanged, currentDecimalPlaces, descriptionChanged, currentDescription))
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.PARAMETER_STRUCTURE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
    }

    private void applyParameterDefinition(
            final Object operation,
            final Object propertyEditor,
            final Object source,
            final ParameterDefinition targetDefinition,
            final boolean typeChanged,
            final boolean desiredMorphTarget) {
        final Object refreshCallback =
                callSites.newParameterRefreshCallbackCreate().construct(operation);
        final Object updated = callSites
                .parameterPropertyEditorUpdateDefinition()
                .invoke(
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
            throw new ValidationRejectedException("The Editor rejected the parameter definition update.");
        }
        callSites.parameterPropertyEditorRebuildKeepValue().invoke(propertyEditor);
    }

    private boolean matchesApplied(
            final Object source,
            final ParameterDefinition expectedDefinition,
            final ParameterMetadata metadata,
            final boolean decimalChanged,
            final boolean descriptionChanged) {
        return definition(source, expectedDefinition.id()).equals(expectedDefinition)
                && matchesMetadata(
                        source,
                        decimalChanged,
                        decimalChanged ? metadata.decimalPlaces().getAsInt() : 0,
                        descriptionChanged,
                        descriptionChanged ? metadata.description().get() : null);
    }

    private boolean matchesRestored(
            final Object source,
            final ParameterDefinition expectedDefinition,
            final boolean decimalChanged,
            final int expectedDecimalPlaces,
            final boolean descriptionChanged,
            final String expectedDescription) {
        return definition(source, expectedDefinition.id()).equals(expectedDefinition)
                && matchesMetadata(
                        source, decimalChanged, expectedDecimalPlaces, descriptionChanged, expectedDescription);
    }

    private boolean matchesMetadata(
            final Object source,
            final boolean checkDecimal,
            final int expectedDecimalPlaces,
            final boolean checkDescription,
            final String expectedDescription) {
        if (checkDecimal) {
            final int actualDecimalPlaces = integerValue(
                    callSites.parameterSourceDecimalPlaces().invoke(source),
                    "Editor parameter decimal places are invalid.");
            final float expectedSnapEpsilon = (float) Math.pow(0.1, expectedDecimalPlaces);
            final float actualSnapEpsilon =
                    number(callSites.parameterSourceSnapEpsilon().invoke(source));
            if (actualDecimalPlaces != expectedDecimalPlaces
                    || Float.compare(actualSnapEpsilon, expectedSnapEpsilon) != 0) {
                return false;
            }
        }
        if (checkDescription) {
            final Object actualDescription =
                    callSites.parameterSourceDescription().invoke(source);
            if (!Objects.equals(expectedDescription, actualDescription)) {
                return false;
            }
        }
        return true;
    }

    private ParameterDefinition definition(final Object source, final ParameterId id) {
        final Object rawName = callSites.parameterSourceName().invoke(source);
        if (!(rawName instanceof String name) || name.isBlank()) {
            throw unavailable("Editor parameter name is invalid.");
        }
        final boolean morphTarget = booleanValue(
                callSites.parameterSourceMorphTarget().invoke(source), "Editor parameter type is invalid.");
        return new ParameterDefinition(
                id,
                name,
                number(callSites.parameterSourceMinimum().invoke(source)),
                number(callSites.parameterSourceDefault().invoke(source)),
                number(callSites.parameterSourceMaximum().invoke(source)),
                morphTarget ? ParameterType.BLEND_SHAPE : ParameterType.NORMAL,
                booleanValue(
                        callSites.parameterSourceRepeat().invoke(source), "Editor parameter repeat flag is invalid."));
    }

    private boolean hasParameterBindings(final Object source) {
        final Object modelSource = callSites.parameterSourceModelSource().invoke(source);
        final Object parameterGuid = callSites.parameterSourceGuid().invoke(source);
        final Object rawObjects = callSites.modelSourceAllObjects().invoke(modelSource);
        if (!(rawObjects instanceof Iterable<?> objects)) {
            throw unavailable("Editor parameter binding collection is unavailable.");
        }
        for (Object object : objects) {
            if (!callSites.parameterControllableClass().isInstance(object)) {
                throw unavailable("Editor parameter binding object is invalid.");
            }
            final Object keyformGrid =
                    callSites.parameterControllableKeyformGrid().invoke(object);
            if (booleanValue(
                    callSites.keyformGridContainsParameter().invoke(keyformGrid, parameterGuid),
                    "Editor keyform binding state is unavailable.")) {
                return true;
            }
            final Object morphTargetSet =
                    callSites.parameterControllableMorphTargetSet().invoke(object);
            if (booleanValue(
                    callSites.morphTargetSetContainsParameter().invoke(morphTargetSet, parameterGuid),
                    "Editor morph-target binding state is unavailable.")) {
                return true;
            }
        }
        return false;
    }

    private void refreshDefinitionUi(final Object operation) {
        callSites.parameterOperationRefresh().invoke(operation, Boolean.TRUE);
    }

    private static float number(final Object value) {
        if (value instanceof Number number) {
            return number.floatValue();
        }
        throw unavailable("Editor parameter numeric value is unavailable.");
    }

    private static int integerValue(final Object value, final String message) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw unavailable(message);
    }

    private static boolean booleanValue(final Object value, final String message) {
        if (value instanceof Boolean flag) {
            return flag;
        }
        throw unavailable(message);
    }

    private static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    /**
     * Signals that a native Cubism parameter-definition validator rejected the requested edit
     * before mutating model state.
     */
    public static final class ValidationRejectedException extends IllegalStateException {

        /**
         * Creates a validation rejection exception.
         *
         * @param message human-readable rejection reason
         */
        public ValidationRejectedException(final String message) {
            super(message);
        }
    }

    /** Looks up the native parameter source object for a model and parameter id. */
    @FunctionalInterface
    public interface ParameterSourceLookup {
        /**
         * Resolves the native parameter source for {@code id} within {@code model}.
         *
         * @param model active model instance
         * @param id parameter identifier
         * @return native parameter source object
         */
        Object source(Object model, ParameterId id);
    }
}
