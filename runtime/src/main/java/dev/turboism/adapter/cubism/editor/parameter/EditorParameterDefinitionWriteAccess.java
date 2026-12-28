package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorParameterDefinitionWriteSelectorContract;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterDefinition;
import dev.turboism.sdk.cubism.model.ParameterMetadata;
import dev.turboism.sdk.cubism.model.ParameterType;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Verified Editor-native parameter definition, decimal precision, and description write collaborator. */
public final class EditorParameterDefinitionWriteAccess {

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
    private final EditorModelGuard modelGuard;
    private final ParameterSourceLookup sourceLookup;
    private final EditorAuthoringTransactionCoordinator authoringCoordinator;
    private final EditorAuthoringWriter authoringWriter;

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
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.sourceLookup = Objects.requireNonNull(sourceLookup, "sourceLookup");
        this.authoringCoordinator = Objects.requireNonNull(authoringCoordinator, "authoringCoordinator");
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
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
        modelGuard.requireCurrent(expectedIdentity, expectedModel);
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
        modelGuard.requireCurrent(expectedIdentity, expectedModel);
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
                    currentId,
                    source,
                    metadata,
                    decimalChanged,
                    currentDecimalPlaces,
                    descriptionChanged,
                    currentDescription);
            modelGuard.requireCurrent(expectedIdentity, expectedModel);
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
                        "Cannot change Blend Shape because the parameter is bound to one or more model objects.");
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
        modelGuard.requireCurrent(expectedIdentity, expectedModel);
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
