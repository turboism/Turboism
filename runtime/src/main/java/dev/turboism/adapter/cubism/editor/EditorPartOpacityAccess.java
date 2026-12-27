package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorEditPartObjectSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartBasicSettingsSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartInspectorIdWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartInspectorSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartKeyformSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartNameSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartOpacityReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartOpacitySelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartTreeSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.MorphTargets;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.PartKeyform;
import dev.turboism.sdk.cubism.model.PartKeyformValues;
import dev.turboism.sdk.cubism.model.Parts;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/** Exact, generation-bound Editor authoring projection for Part opacity. */
final class EditorPartOpacityAccess {

    private static final String OPACITY_OPERATION_ID = "cubism.part.set-opacity";
    private static final String INSPECTOR_OPERATION_ID = "cubism.part.inspector-write";
    private static final String BASIC_SETTING_OPERATION_ID = "cubism.part.basic-setting-write";
    private static final String ACTION_NAME = "Turboism: Set Part Opacity";
    private static final String NAME_ACTION_NAME = "Turboism: Set Part Name";
    private static final String SHORT_NAME_ACTION_NAME = "Turboism: Set Part Short Name";
    private static final String VISIBILITY_ACTION_NAME = "Turboism: Set Part Visibility";
    private static final String LOCK_ACTION_NAME = "Turboism: Set Part Lock";
    private static final String COLOR_ACTION_NAME = "Turboism: Set Part Edit Color";
    private static final String SKETCH_ACTION_NAME = "Turboism: Set Part Sketch";
    private static final String ORDER_ACTION_NAME = "Turboism: Set Part Default Order";
    private static final String ID_ACTION_NAME = "Turboism: Set Part ID";
    private static final String MASK_ACTION_NAME = "Turboism: Set Part Clipping Masks";
    private static final String ALPHA_ACTION_NAME = "Turboism: Set Part Alpha Composition";
    private static final String COLOR_COMPOSITION_ACTION_NAME = "Turboism: Set Part Color Composition";
    private static final String MULTIPLY_COLOR_ACTION_NAME = "Turboism: Set Part Multiply Color";
    private static final String SCREEN_COLOR_ACTION_NAME = "Turboism: Set Part Screen Color";
    private static final String USE_OFFSCREEN_ACTION_NAME = "Turboism: Set Part Use Offscreen";
    private static final String INVERT_CLIPPING_MASK_ACTION_NAME = "Turboism: Set Part Invert Clipping Mask";
    private static final String ENABLE_DRAW_ORDER_GROUP_ACTION_NAME = "Turboism: Set Part Enable Draw Order Group";

    private final VerifiedMemberResolver resolver;
    private final EditorModelGuard modelGuard;
    private final EditorPartStructureAccess structureAccess;
    private final EditorMorphTargetAccess morphTargetAccess;
    private final EditorObjectHierarchyEditAccess hierarchyEditAccess;
    private final EditorAuthoringWriter authoringWriter;
    private final EditorObjectBindingReadAccess bindingReads;
    private volatile ModelObjectLifecycleEvents modelObjectLifecycleEvents;

    void bindModelObjectLifecycleEvents(final ModelObjectLifecycleEvents events) {
        this.modelObjectLifecycleEvents = events;
    }

    EditorPartOpacityAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorPartStructureAccess structureAccess,
            final EditorMorphTargetAccess morphTargetAccess,
            final EditorObjectHierarchyEditAccess hierarchyEditAccess,
            final EditorAuthoringWriter authoringWriter) {
        this(resolver, modelGuard, structureAccess, morphTargetAccess, hierarchyEditAccess, authoringWriter, null);
    }

    EditorPartOpacityAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorPartStructureAccess structureAccess,
            final EditorMorphTargetAccess morphTargetAccess,
            final EditorObjectHierarchyEditAccess hierarchyEditAccess,
            final EditorAuthoringWriter authoringWriter,
            final EditorObjectBindingReadAccess bindingReads) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.structureAccess = Objects.requireNonNull(structureAccess, "structureAccess");
        this.morphTargetAccess = Objects.requireNonNull(morphTargetAccess, "morphTargetAccess");
        this.hierarchyEditAccess = Objects.requireNonNull(hierarchyEditAccess, "hierarchyEditAccess");
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
        this.bindingReads = bindingReads;
    }

    Parts parts(final String identity, final Object source, final Object model) {
        requireProjectionAuthorization();
        modelGuard.requireCurrent(identity, model);
        return new EditorParts(identity, source, model);
    }

    private boolean opacityAuthorized() {
        if (authoringOpacityGeneration()) {
            return opacityWriteAuthorized();
        }
        return resolver.authorizesFeature(
                EditorPartOpacityReadSelectorContract.ADAPTER_SLICE_ID,
                EditorPartOpacityReadSelectorContract.CAPABILITY_ID,
                EditorPartOpacityReadSelectorContract.REQUIRED_ALIASES);
    }

    private boolean opacityWriteAuthorized() {
        return resolver.authorizesFeature(
                EditorPartOpacitySelectorContract.ADAPTER_SLICE_ID,
                EditorPartOpacitySelectorContract.CAPABILITY_ID,
                EditorPartOpacitySelectorContract.REQUIRED_ALIASES);
    }

    /**
     * Returns whether this host's verified record declares a capability at all.
     *
     * <p>Generation-keyed contract selection reads the record instead of the admitted version
     * string, so a successor reviewed generation keeps its own contract rather than falling back
     * to the reduced one an earlier generation needed.</p>
     *
     * @param adapterSliceId the adapter slice that owns the capability
     * @param capabilityId the capability whose presence decides the generation
     * @return {@code true} when the verified record lists the capability
     */
    private boolean recordDeclaresCapability(final String adapterSliceId, final String capabilityId) {
        return resolver.authorizesFeature(adapterSliceId, capabilityId, java.util.Set.of());
    }

    /**
     * Returns whether this host's verified record carries the authoring-opacity generation.
     *
     * <p>The authoring generation adds {@code cubism.editor-model.part-opacity.write} and reads
     * the value from the current keyform; the earlier generation exposes only the evaluation
     * {@code parts-opacity} member. The generation is read from the record so a successor
     * reviewed generation is not mistaken for the earlier one.</p>
     *
     * @return {@code true} when the verified record declares the authoring-opacity capability
     */
    private boolean authoringOpacityGeneration() {
        return recordDeclaresCapability(
                EditorPartOpacitySelectorContract.ADAPTER_SLICE_ID, EditorPartOpacitySelectorContract.CAPABILITY_ID);
    }

    /**
     * Returns whether this host's verified record carries a Part Inspector member.
     *
     * <p>Part alpha composition and clipping-mask ids arrived with the newer Inspector family;
     * earlier records carry only the id entry. Member presence is read from the record instead
     * of the admitted version string.</p>
     *
     * @param alias the Part Inspector selector alias whose presence decides the generation
     * @return {@code true} when the verified record carries the alias under the Inspector family
     */
    private boolean partInspectorCarries(final String alias) {
        return resolver.authorizesFeature(
                EditorPartInspectorSelectorContract.ADAPTER_SLICE_ID,
                EditorPartInspectorSelectorContract.CAPABILITY_ID,
                java.util.Set.of(alias));
    }

    private boolean partExtendedReadCarries(final String alias) {
        return resolver.authorizesFeature(
                EditorEditPartObjectSelectorContract.ADAPTER_SLICE_ID,
                EditorEditPartObjectSelectorContract.GET_OBJECT_CAPABILITY_ID,
                java.util.Set.of(alias));
    }

    private boolean partExtendedWriteAuthorized() {
        return resolver.authorizesFeature(
                EditorEditPartObjectSelectorContract.ADAPTER_SLICE_ID,
                EditorEditPartObjectSelectorContract.EDIT_PART_CAPABILITY_ID,
                EditorEditPartObjectSelectorContract.EDIT_PART_EXTENDED_ALIASES);
    }

    private boolean partFloatColorReadAuthorized() {
        final java.util.Set<String> readAliases = java.util.Set.of(
                "cubism.editor-model.float-color.red",
                "cubism.editor-model.float-color.green",
                "cubism.editor-model.float-color.blue",
                "cubism.editor-model.float-color.alpha");
        return resolver.authorizesFeature(
                        EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorObjectReadSelectorContract.CAPABILITY_ID,
                        readAliases)
                || resolver.authorizesFeature(
                        EditorEditPartObjectSelectorContract.ADAPTER_SLICE_ID,
                        EditorEditPartObjectSelectorContract.EDIT_PART_CAPABILITY_ID,
                        readAliases);
    }

    private boolean partFloatColorWriteAuthorized() {
        return resolver.authorizesFeature(
                EditorEditPartObjectSelectorContract.ADAPTER_SLICE_ID,
                EditorEditPartObjectSelectorContract.EDIT_PART_CAPABILITY_ID,
                java.util.Set.of(
                        "cubism.editor-model.float-color.red",
                        "cubism.editor-model.float-color.green",
                        "cubism.editor-model.float-color.blue",
                        "cubism.editor-model.float-color.alpha",
                        "cubism.editor-model.float-color.set-red",
                        "cubism.editor-model.float-color.set-green",
                        "cubism.editor-model.float-color.set-blue",
                        "cubism.editor-model.float-color.set-alpha"));
    }

    private boolean nameAuthorized() {
        return resolver.authorizesFeature(
                EditorPartNameSelectorContract.ADAPTER_SLICE_ID,
                EditorPartNameSelectorContract.CAPABILITY_ID,
                EditorPartNameSelectorContract.REQUIRED_ALIASES);
    }

    private boolean nameWriteAuthorized() {
        return resolver.authorizesFeature(
                EditorPartNameSelectorContract.ADAPTER_SLICE_ID,
                EditorPartNameSelectorContract.WRITE_CAPABILITY_ID,
                EditorPartNameSelectorContract.WRITE_REQUIRED_ALIASES);
    }

    private boolean treeAuthorized() {
        return resolver.authorizesFeature(
                EditorPartTreeSelectorContract.ADAPTER_SLICE_ID,
                EditorPartTreeSelectorContract.CAPABILITY_ID,
                EditorPartTreeSelectorContract.REQUIRED_ALIASES);
    }

    private boolean basicSettingsReadAuthorized() {
        return resolver.authorizesFeature(
                EditorPartBasicSettingsSelectorContract.ADAPTER_SLICE_ID,
                EditorPartBasicSettingsSelectorContract.READ_CAPABILITY_ID,
                EditorPartBasicSettingsSelectorContract.READ_REQUIRED_ALIASES);
    }

    private boolean basicSettingsWriteAuthorized() {
        return resolver.authorizesFeature(
                EditorPartBasicSettingsSelectorContract.ADAPTER_SLICE_ID,
                EditorPartBasicSettingsSelectorContract.WRITE_CAPABILITY_ID,
                EditorPartBasicSettingsSelectorContract.WRITE_REQUIRED_ALIASES);
    }

    private EditorObjectReadCore.ReadSnapshotState activeReadSnapshot(
            final String identity, final Object source, final Object model) {
        return bindingReads == null ? null : bindingReads.activeReadSnapshot(identity, source, model);
    }

    private List<PartBinding> bindings(final String identity, final Object source, final Object model) {
        final EditorObjectReadCore.ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null) {
            return scope.partBindings(() -> bindings(source, model));
        }
        return bindings(source, model);
    }

    private PartBinding binding(final String identity, final Object source, final Object model, final PartId id) {
        final EditorObjectReadCore.ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null) {
            final PartBinding found =
                    scope.partBindingById(() -> bindings(source, model)).get(id);
            if (found == null) {
                throw new NoSuchElementException("Cubism Part is absent: " + id.value());
            }
            return found;
        }
        return binding(source, model, id);
    }

    private List<PartBinding> bindings(final Object source, final Object model) {
        final Object rawSources = resolver.invoke("cubism.editor-model.model-source.parts", source);
        final Object rawParts = resolver.invoke("cubism.editor-model.model.parts", model);
        if (!(rawSources instanceof List<?> sources) || !(rawParts instanceof List<?> parts)) {
            throw unavailable("Editor Part collections are unavailable.");
        }
        final IdentityHashMap<Object, Object> instancesBySource = new IdentityHashMap<>();
        for (Object part : parts) {
            if (!resolver.isInstance("cubism.editor-model.part.class", part)) {
                throw unavailable("Editor Part collection contains an invalid value.");
            }
            final Object partSource = resolver.invoke("cubism.editor-model.part.source", part);
            if (instancesBySource.put(partSource, part) != null) {
                throw unavailable("Editor Part source is bound to multiple active instances.");
            }
        }
        return sources.stream()
                .map(partSource -> {
                    if (!resolver.isInstance("cubism.editor-model.part-source.class", partSource)) {
                        throw unavailable("Editor Part source collection contains an invalid value.");
                    }
                    final Object part = instancesBySource.get(partSource);
                    if (part == null) {
                        throw unavailable("Editor Part source has no active model instance.");
                    }
                    return new PartBinding(partId(partSource), partSource, part);
                })
                .toList();
    }

    private PartBinding binding(final Object source, final Object model, final PartId id) {
        return bindings(source, model).stream()
                .filter(value -> value.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Cubism Part is absent: " + id.value()));
    }

    private PartId partId(final Object partSource) {
        final Object hostId = resolver.invoke("cubism.editor-model.part-source.id", partSource);
        final Object value = resolver.invoke("cubism.editor-model.part-id.value", hostId);
        if (!(value instanceof String id) || id.isBlank()) {
            throw unavailable("Editor Part identity is unavailable.");
        }
        return new PartId(id);
    }

    private float opacity(final Object part) {
        requireOpacityAuthorization();
        final Object value = authoringOpacityGeneration()
                ? resolver.invoke("cubism.editor-model.part-form.opacity", currentForm(part))
                : resolver.invoke("cubism.editor-model.part.parts-opacity", part);
        if (!(value instanceof Float opacity) || !Float.isFinite(opacity)) {
            throw unavailable("Editor Part authoring opacity is unavailable.");
        }
        return opacity;
    }

    private String name(final PartBinding binding) {
        if (!nameAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part display-name reading is unavailable without exact verified host evidence.");
        }
        final Object value = resolver.invoke("cubism.editor-model.part-source.local-name", binding.source());
        if (value == null) return binding.id().value();
        if (!(value instanceof String name)) {
            throw unavailable("Editor Part display name is invalid.");
        }
        return name.isBlank() ? binding.id().value() : name;
    }

    private Optional<String> shortName(final PartBinding binding) {
        requireBasicSettingsReadAuthorization();
        final Object value = resolver.invoke("cubism.editor-model.part-source.local-name", binding.source());
        if (value == null) return Optional.empty();
        if (!(value instanceof String name)) {
            throw unavailable("Editor Part short name is invalid.");
        }
        return name.isBlank() ? Optional.empty() : Optional.of(name);
    }

    private boolean booleanSetting(final PartBinding binding, final String alias, final String message) {
        requireBasicSettingsReadAuthorization();
        final Object value = resolver.invoke(alias, binding.source());
        if (!(value instanceof Boolean flag)) throw unavailable(message);
        return flag;
    }

    private int defaultOrder(final PartBinding binding) {
        requireBasicSettingsReadAuthorization();
        final Object value = resolver.invoke("cubism.editor-model.part-source.default-order", binding.source());
        if (!(value instanceof Integer order)) {
            throw unavailable("Editor Part default order is invalid.");
        }
        return order;
    }

    private Optional<Color> editColor(final PartBinding binding) {
        requireBasicSettingsReadAuthorization();
        final Object value = resolver.invoke("cubism.editor-model.part-source.edit-color", binding.source());
        if (value == null) return Optional.empty();
        if (!resolver.isInstance("cubism.editor-model.color.class", value)) {
            throw unavailable("Editor Part edit color is invalid.");
        }
        return Optional.of(new Color(
                colorComponent("cubism.editor-model.color.red", value),
                colorComponent("cubism.editor-model.color.green", value),
                colorComponent("cubism.editor-model.color.blue", value),
                colorComponent("cubism.editor-model.color.alpha", value)));
    }

    private float colorComponent(final String alias, final Object color) {
        final Object value = resolver.invoke(alias, color);
        if (!(value instanceof Number number) || !Float.isFinite(number.floatValue())) {
            throw unavailable("Editor Part edit color component is invalid.");
        }
        return number.floatValue();
    }

    private void setName(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final String requestedName) {
        EditorHostThread.dispatch("Cubism Part name write", () -> {
            setNameOnEdt(identity, source, model, id, expectedSource, expectedPart, requestedName);
            return null;
        });
    }

    private void setNameOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final String requestedName) {
        final String name = Objects.requireNonNull(requestedName, "name");
        if (name.isBlank()) throw new IllegalArgumentException("name must not be blank");
        requireNameWriteAuthorization();
        final PartBinding current = requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        if (name.equals(name(current))) return;
        writePartSource(
                source,
                current,
                NAME_ACTION_NAME,
                () -> resolver.invoke("cubism.editor-model.part-source.set-local-name", current.source(), name),
                () -> name.equals(name(current)));
        requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }

    private Object currentForm(final Object part) {
        final Object form = resolver.invoke("cubism.editor-model.part.current-keyform", part);
        if (!resolver.isInstance("cubism.editor-model.part-form.class", form)) {
            throw unavailable("Editor Part has no current authoring keyform.");
        }
        return form;
    }

    private void setOpacity(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final float opacity) {
        EditorHostThread.dispatch("Cubism Part opacity write", () -> {
            setOpacityOnEdt(identity, source, model, id, expectedSource, expectedPart, opacity);
            return null;
        });
    }

    private void setOpacityOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final float opacity) {
        EditorHostThread.requireHostThread("Cubism Part opacity write");
        if (!Float.isFinite(opacity)) {
            throw new IllegalArgumentException("opacity must be finite");
        }
        requireOpacityWriteAuthorization();
        final PartBinding current = requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        if (Float.compare(opacity(current.part()), opacity) == 0) {
            return;
        }
        final float beforeOpacity = opacity(current.part());
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        authoringWriter.apply(EditorAuthoringWrite.of(OPACITY_OPERATION_ID, ACTION_NAME)
                .subject(identity + ":part:" + id.value() + ":opacity")
                .refusalLabel("Part.setOpacity")
                .admit((edit, transactionLabel) -> {
                    final Object handler = resolver.invoke("cubism.editor-model.part-source.handler", current.source());
                    if (!resolver.isInstance("cubism.editor-model.part-handler.class", handler)) {
                        throw unavailable("Editor Part Undo handler is unavailable.");
                    }
                    final Object partUndo = resolver.invoke(
                            "cubism.editor-model.part-handler.create-undo-for-all-edit", handler, ACTION_NAME);
                    EditorAuthoringWrite.requireUndoAccepted(
                            resolver.invoke("cubism.editor-model.undo.add", edit, partUndo, Boolean.TRUE),
                            "Part opacity");
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                resolver.invoke("cubism.editor-model.model-source.update-instances", source);
                                refresh(app);
                                return null;
                            });
                    resolver.invoke("cubism.editor-model.undo.add-listener", partUndo, listener);
                })
                .mutate(() -> resolver.invoke(
                        "cubism.editor-model.part-form.set-opacity",
                        currentForm(current.part()),
                        Float.valueOf(opacity)))
                .verifyApplied(() -> Float.compare(opacity(current.part()), opacity) == 0)
                .compensate(() -> resolver.invoke(
                        "cubism.editor-model.part-form.set-opacity",
                        currentForm(current.part()),
                        Float.valueOf(beforeOpacity)))
                .restored(() -> Float.compare(opacity(current.part()), beforeOpacity) == 0)
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.PART_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
        requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }

    void setPartId(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final String requestedId) {
        EditorHostThread.dispatch("Cubism Part ID write", () -> {
            setPartIdOnEdt(identity, source, model, id, expectedSource, expectedPart, requestedId);
            return null;
        });
    }

    private void setPartIdOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final String requestedId) {
        final String newId = Objects.requireNonNull(requestedId, "id");
        requirePartInspectorAuthorization();
        final PartBinding current = requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        if (newId.equals(id.value())) return;
        if (newId.isEmpty()) throw new IllegalArgumentException("id must not be blank");
        if (!isValidCubismId(newId)) {
            throw new IllegalArgumentException("id violates Cubism ID rules: " + newId);
        }
        if (duplicateObjectId(identity, source, model, newId)) {
            throw new IllegalArgumentException("Cubism object ID is already present: " + newId);
        }
        writePartInspector(
                source,
                current,
                ID_ACTION_NAME,
                () -> {
                    final Object hostId = resolver.construct("cubism.editor-model.part-id.create", newId);
                    resolver.invoke("cubism.editor-model.part-source.set-id", current.source(), hostId);
                    verifyModel(source);
                },
                () -> {
                    final Object actualId = resolver.invoke("cubism.editor-model.part-source.id", current.source());
                    return actualId != null && newId.equals(resolver.invoke("cubism.editor-model.id.value", actualId));
                });
    }

    void setPartMaskIds(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final List<ArtMeshId> masks) {
        EditorHostThread.dispatch("Cubism Part clipping-mask write", () -> {
            setPartMaskIdsOnEdt(identity, source, model, id, expectedSource, expectedPart, masks);
            return null;
        });
    }

    private void setPartMaskIdsOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final List<ArtMeshId> masks) {
        final List<ArtMeshId> requested = List.copyOf(Objects.requireNonNull(masks, "masks"));
        requirePartInspector5302Authorization();
        final PartBinding current = requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        final List<Object> hostGuids = resolveArtMeshGuids(identity, source, model, requested);
        writePartInspector(
                source,
                current,
                MASK_ACTION_NAME,
                () -> {
                    final Object clipList =
                            resolver.invoke("cubism.editor-model.part-source.clip-guid-list", current.source());
                    if (!(clipList instanceof List<?>)) {
                        throw unavailable("Editor Part clip-guid list is unavailable.");
                    }
                    // Verified host clipping GUID list is mutated as List<Object>.
                    @SuppressWarnings("unchecked")
                    final List<Object> list = (List<Object>) clipList;
                    list.clear();
                    list.addAll(hostGuids);
                },
                () -> {
                    final Object clipList =
                            resolver.invoke("cubism.editor-model.part-source.clip-guid-list", current.source());
                    return clipList instanceof List<?> actual && actual.equals(hostGuids);
                });
        requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }

    void setPartAlphaComposition(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final AlphaComposition composition) {
        EditorHostThread.dispatch("Cubism Part alpha-composition write", () -> {
            setPartAlphaCompositionOnEdt(identity, source, model, id, expectedSource, expectedPart, composition);
            return null;
        });
    }

    private void setPartAlphaCompositionOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final AlphaComposition composition) {
        Objects.requireNonNull(composition, "composition");
        if (composition == AlphaComposition.UNKNOWN) {
            throw new IllegalArgumentException("alpha composition must be a concrete mode");
        }
        if (!partInspectorCarries("cubism.editor-model.part-source.alpha-composition")) {
            throw new UnsupportedOperationException(
                    "Part alpha composition is unavailable on this Cubism host (its verified record carries no"
                            + " Part alpha-composition member).");
        }
        requirePartInspector5302Authorization();
        final PartBinding current = requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        final Object host = resolver.readStaticField(alphaCompositionAlias(composition));
        final Object currentHost =
                resolver.invoke("cubism.editor-model.part-source.alpha-composition", current.source());
        if (currentHost == host) return;
        writePartInspector(
                source,
                current,
                ALPHA_ACTION_NAME,
                () -> resolver.invoke("cubism.editor-model.part-source.set-alpha-composition", current.source(), host),
                () -> resolver.invoke("cubism.editor-model.part-source.alpha-composition", current.source()) == host);
        requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }

    private void writePartInspector(
            final Object source,
            final PartBinding current,
            final String actionName,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        EditorHostThread.requireHostThread("Cubism Part inspector write");
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        authoringWriter.apply(EditorAuthoringWrite.of(INSPECTOR_OPERATION_ID, actionName)
                .subject("part:" + Integer.toHexString(System.identityHashCode(current.source())) + ":" + actionName)
                .refusalLabel(actionName)
                .admit((edit, transactionLabel) -> {
                    final Object handler = resolver.invoke("cubism.editor-model.part-source.handler", current.source());
                    if (!resolver.isInstance("cubism.editor-model.part-handler.class", handler)) {
                        throw unavailable("Editor Part Undo handler is unavailable.");
                    }
                    final Object partUndo = resolver.invoke(
                            "cubism.editor-model.part-handler.create-undo-for-all-edit", handler, actionName);
                    EditorAuthoringWrite.requireUndoAccepted(
                            resolver.invoke("cubism.editor-model.undo.add", edit, partUndo, Boolean.TRUE),
                            "Part Inspector");
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                resolver.invoke("cubism.editor-model.model-source.update-instances", source);
                                refreshBoth(app);
                                return null;
                            });
                    resolver.invoke("cubism.editor-model.undo.add-listener", partUndo, listener);
                })
                .mutate(mutation)
                .verifyApplied(verifyApplied)
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.PART_PALETTE,
                        EditorRefreshRequirement.DEFORMER_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
    }

    private void verifyModel(final Object modelSource) {
        resolver.invokeStatic(
                "cubism.editor-model.model-source.verify", modelSource, Boolean.TRUE, null, Integer.valueOf(2), null);
    }

    private void refreshBoth(final Object app) {
        final Object completePack = resolver.invoke("cubism.editor-model.app-controller.complete-pack", app);
        resolver.invoke("cubism.editor-model.complete-pack.update-part-palette", completePack, Boolean.TRUE);
        resolver.invoke("cubism.editor-model.complete-pack.update-deformer-palette", completePack, Boolean.TRUE);
        resolver.invoke("cubism.editor-model.complete-pack.repaint-canvas", completePack, Boolean.TRUE);
    }

    private List<Object> resolveArtMeshGuids(
            final String identity, final Object source, final Object model, final List<ArtMeshId> requested) {
        modelGuard.requireCurrent(identity, model);
        final List<?> artMeshSources = list(
                resolver.invoke("cubism.editor-model.model-source.all-art-meshes", source),
                "Editor ArtMesh source collection");
        final ArrayList<Object> guids = new ArrayList<>(requested.size());
        for (ArtMeshId maskId : requested) {
            Object found = null;
            for (Object artMeshSource : artMeshSources) {
                if (!resolver.isInstance("cubism.editor-model.art-mesh-source.class", artMeshSource)) {
                    throw unavailable("Editor ArtMesh source type is invalid.");
                }
                final Object idObject =
                        resolver.invoke("cubism.editor-model.parameter-controllable-source.id", artMeshSource);
                final String artMeshId =
                        text(resolver.invoke("cubism.editor-model.id.value", idObject), "Editor ArtMesh ID");
                if (artMeshId.equals(maskId.value())) {
                    found = resolver.invoke("cubism.editor-model.art-mesh-source.guid", artMeshSource);
                    break;
                }
            }
            if (found == null) {
                throw new IllegalArgumentException("Cubism ArtMesh is absent from the active model: " + maskId.value());
            }
            guids.add(found);
        }
        return List.copyOf(guids);
    }

    private boolean duplicateObjectId(
            final String identity, final Object source, final Object model, final String candidate) {
        modelGuard.requireCurrent(identity, model);
        for (String collectionAlias : new String[] {
            "cubism.editor-model.model-source.parts",
            "cubism.editor-model.model-source.all-deformers",
            "cubism.editor-model.model-source.all-glues",
            "cubism.editor-model.model-source.all-art-meshes"
        }) {
            final List<?> values = list(resolver.invoke(collectionAlias, source), "Editor object source collection");
            for (Object value : values) {
                final Object idObject = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", value);
                final String idText =
                        text(resolver.invoke("cubism.editor-model.id.value", idObject), "Editor object ID");
                if (idText.equals(candidate)) return true;
            }
        }
        return false;
    }

    List<ArtMeshId> maskIds(final String identity, final Object source, final Object model, final PartBinding binding) {
        modelGuard.requireCurrent(identity, model);
        if (!partInspectorCarries("cubism.editor-model.part-source.clip-guid-list")) {
            throw new UnsupportedOperationException(
                    "Part clipping masks are unavailable on this Cubism host (its verified record carries no Part"
                            + " clip-guid list member).");
        }
        final Object clipList = resolver.invoke("cubism.editor-model.part-source.clip-guid-list", binding.source());
        if (!(clipList instanceof List<?> list)) {
            throw unavailable("Editor Part clip-guid list is unavailable.");
        }
        if (list.isEmpty()) {
            return List.of();
        }
        final java.util.Map<Object, ArtMeshId> idsByGuid = artMeshIdsByGuid(identity, source, model);
        final ArrayList<ArtMeshId> ids = new ArrayList<>(list.size());
        for (Object guid : list) {
            final ArtMeshId id = idsByGuid.get(guid);
            ids.add(id == null ? new ArtMeshId(String.valueOf(guid)) : id);
        }
        return List.copyOf(ids);
    }

    private IdentityHashMap<Object, ArtMeshId> artMeshIdsByGuid(
            final String identity, final Object source, final Object model) {
        if (bindingReads != null) {
            return bindingReads.artMeshIdsByGuidObject(identity, source, model, () -> buildArtMeshIdsByGuid(source));
        }
        return buildArtMeshIdsByGuid(source);
    }

    private IdentityHashMap<Object, ArtMeshId> buildArtMeshIdsByGuid(final Object source) {
        final List<?> artMeshSources = list(
                resolver.invoke("cubism.editor-model.model-source.all-art-meshes", source),
                "Editor ArtMesh source collection");
        final IdentityHashMap<Object, ArtMeshId> idsByGuid = new IdentityHashMap<>(Math.max(16, artMeshSources.size()));
        for (Object artMeshSource : artMeshSources) {
            if (!resolver.isInstance("cubism.editor-model.art-mesh-source.class", artMeshSource)) {
                throw unavailable("Editor ArtMesh source type is invalid.");
            }
            final Object guid = resolver.invoke("cubism.editor-model.art-mesh-source.guid", artMeshSource);
            final Object idObject =
                    resolver.invoke("cubism.editor-model.parameter-controllable-source.id", artMeshSource);
            idsByGuid.put(
                    guid,
                    new ArtMeshId(
                            text(resolver.invoke("cubism.editor-model.id.value", idObject), "Editor ArtMesh ID")));
        }
        return idsByGuid;
    }

    AlphaComposition alphaComposition(final PartBinding binding) {
        if (!partInspectorCarries("cubism.editor-model.part-source.alpha-composition")) {
            throw new UnsupportedOperationException(
                    "Part alpha composition is unavailable on this Cubism host (its verified record carries no Part"
                            + " alpha-composition member).");
        }
        final Object host = resolver.invoke("cubism.editor-model.part-source.alpha-composition", binding.source());
        if (host == resolver.readStaticField("cubism.editor-model.alpha-composition.over")) {
            return AlphaComposition.OVER;
        }
        if (host == resolver.readStaticField("cubism.editor-model.alpha-composition.atop")) {
            return AlphaComposition.ATOP;
        }
        if (host == resolver.readStaticField("cubism.editor-model.alpha-composition.out")) {
            return AlphaComposition.OUT;
        }
        if (host == resolver.readStaticField("cubism.editor-model.alpha-composition.conjoint")) {
            return AlphaComposition.CONJOINT;
        }
        if (host == resolver.readStaticField("cubism.editor-model.alpha-composition.disjoint")) {
            return AlphaComposition.DISJOINT;
        }
        return AlphaComposition.UNKNOWN;
    }

    private boolean extendedPartBoolean(final PartBinding binding, final String alias, final String featureLabel) {
        if (!partExtendedReadCarries(alias)) {
            throw new UnsupportedOperationException(featureLabel
                    + " is unavailable on this Cubism host (its verified record carries no " + alias + " member).");
        }
        final Object value = resolver.invoke(alias, binding.source());
        if (!(value instanceof Boolean flag)) {
            throw unavailable("Editor " + featureLabel + " is invalid.");
        }
        return flag;
    }

    private void setExtendedPartBoolean(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final String readAlias,
            final String writeAlias,
            final String actionName,
            final String featureLabel,
            final boolean value) {
        EditorHostThread.dispatch("Cubism " + featureLabel + " write", () -> {
            setExtendedPartBooleanOnEdt(
                    identity,
                    source,
                    model,
                    id,
                    expectedSource,
                    expectedPart,
                    readAlias,
                    writeAlias,
                    actionName,
                    featureLabel,
                    value);
            return null;
        });
    }

    private void setExtendedPartBooleanOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final String readAlias,
            final String writeAlias,
            final String actionName,
            final String featureLabel,
            final boolean value) {
        if (!partExtendedWriteAuthorized() || !partExtendedReadCarries(readAlias)) {
            throw new UnsupportedOperationException(featureLabel
                    + " editing is unavailable on this Cubism host without verified Cubism 5.3+ Part compositing"
                    + " selectors.");
        }
        requirePartInspector5302Authorization();
        final PartBinding current = requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        if (extendedPartBoolean(current, readAlias, featureLabel) == value) {
            return;
        }
        writePartInspector(
                source,
                current,
                actionName,
                () -> resolver.invoke(writeAlias, current.source(), Boolean.valueOf(value)),
                () -> extendedPartBoolean(current, readAlias, featureLabel) == value);
        requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }

    private Color partFormColor(final PartBinding binding, final String formColorAlias, final String featureLabel) {
        if (!partExtendedReadCarries(formColorAlias)
                || !partExtendedReadCarries("cubism.editor-model.part-form.class")
                || !partFloatColorReadAuthorized()) {
            throw new UnsupportedOperationException(
                    featureLabel + " is unavailable on this Cubism host without verified Part form color selectors.");
        }
        final Object hostColor = resolver.invoke(formColorAlias, currentForm(binding.part()));
        if (hostColor == null) {
            throw unavailable("Editor " + featureLabel + " is unavailable.");
        }
        return readFloatColor(hostColor);
    }

    private void setPartFormColor(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final Color color,
            final boolean multiply) {
        EditorHostThread.dispatch(
                multiply ? "Cubism Part multiply-color write" : "Cubism Part screen-color write", () -> {
                    setPartFormColorOnEdt(identity, source, model, id, expectedSource, expectedPart, color, multiply);
                    return null;
                });
    }

    private void setPartFormColorOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final Color color,
            final boolean multiply) {
        final Color requested = Objects.requireNonNull(color, "color");
        requireColorChannels(requested);
        final String formColorAlias = multiply
                ? "cubism.editor-model.part-form.multiply-color"
                : "cubism.editor-model.part-form.screen-color";
        final String featureLabel = multiply ? "Part multiply color" : "Part screen color";
        if (!partExtendedReadCarries(formColorAlias)
                || !partExtendedReadCarries("cubism.editor-model.part-form.class")
                || !partFloatColorWriteAuthorized()) {
            throw new UnsupportedOperationException(
                    featureLabel + " editing is unavailable on this Cubism host without verified selectors.");
        }
        requirePartInspector5302Authorization();
        final PartBinding current = requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        final Object hostColor = resolver.invoke(formColorAlias, currentForm(current.part()));
        if (hostColor == null) {
            throw unavailable("Editor " + featureLabel + " is unavailable.");
        }
        if (sameFloatColor(hostColor, requested)) {
            return;
        }
        writePartInspector(
                source,
                current,
                multiply ? MULTIPLY_COLOR_ACTION_NAME : SCREEN_COLOR_ACTION_NAME,
                () -> {
                    resolver.invoke(
                            "cubism.editor-model.float-color.set-red", hostColor, Float.valueOf(requested.red()));
                    resolver.invoke(
                            "cubism.editor-model.float-color.set-green", hostColor, Float.valueOf(requested.green()));
                    resolver.invoke(
                            "cubism.editor-model.float-color.set-blue", hostColor, Float.valueOf(requested.blue()));
                    resolver.invoke(
                            "cubism.editor-model.float-color.set-alpha", hostColor, Float.valueOf(requested.alpha()));
                },
                () -> sameFloatColor(hostColor, requested));
        requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }

    private Color readFloatColor(final Object hostColor) {
        return new Color(
                colorComponent("cubism.editor-model.float-color.red", hostColor),
                colorComponent("cubism.editor-model.float-color.green", hostColor),
                colorComponent("cubism.editor-model.float-color.blue", hostColor),
                colorComponent("cubism.editor-model.float-color.alpha", hostColor));
    }

    private boolean sameFloatColor(final Object hostColor, final Color expected) {
        final Color current = readFloatColor(hostColor);
        return Float.compare(current.red(), expected.red()) == 0
                && Float.compare(current.green(), expected.green()) == 0
                && Float.compare(current.blue(), expected.blue()) == 0
                && Float.compare(current.alpha(), expected.alpha()) == 0;
    }

    private static void requireColorChannels(final Color color) {
        if (!Float.isFinite(color.red())
                || !Float.isFinite(color.green())
                || !Float.isFinite(color.blue())
                || !Float.isFinite(color.alpha())) {
            throw new IllegalArgumentException("color channels must be finite");
        }
    }

    private void requirePartInspector5302Authorization() {
        if (!resolver.authorizesFeature(
                EditorPartInspectorSelectorContract.ADAPTER_SLICE_ID,
                EditorPartInspectorSelectorContract.CAPABILITY_ID,
                EditorPartInspectorSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor Part Inspector writes require exact verified host evidence.");
        }
    }

    private void requirePartInspectorAuthorization() {
        final boolean authorized = recordDeclaresCapability(
                        EditorPartInspectorSelectorContract.ADAPTER_SLICE_ID,
                        EditorPartInspectorSelectorContract.CAPABILITY_ID)
                ? resolver.authorizesFeature(
                        EditorPartInspectorSelectorContract.ADAPTER_SLICE_ID,
                        EditorPartInspectorSelectorContract.CAPABILITY_ID,
                        EditorPartInspectorSelectorContract.REQUIRED_ALIASES)
                : resolver.authorizesFeature(
                        EditorPartInspectorIdWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorPartInspectorIdWriteSelectorContract.CAPABILITY_ID,
                        EditorPartInspectorIdWriteSelectorContract.REQUIRED_ALIASES);
        if (!authorized) {
            throw new UnsupportedOperationException(
                    "Editor Part Inspector writes require exact verified host evidence.");
        }
    }

    private static boolean isValidCubismId(final String id) {
        return InspectorIdRules.isValidCubismId(id);
    }

    private static String alphaCompositionAlias(final AlphaComposition composition) {
        return switch (composition) {
            case OVER -> "cubism.editor-model.alpha-composition.over";
            case ATOP -> "cubism.editor-model.alpha-composition.atop";
            case OUT -> "cubism.editor-model.alpha-composition.out";
            case CONJOINT -> "cubism.editor-model.alpha-composition.conjoint";
            case DISJOINT -> "cubism.editor-model.alpha-composition.disjoint";
            case UNKNOWN -> throw new IllegalArgumentException("alpha composition must be a concrete mode");
        };
    }

    private static List<?> list(final Object value, final String label) {
        if (!(value instanceof List<?> values)) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return List.copyOf(values);
    }

    private static String text(final Object value, final String label) {
        if (!(value instanceof String text)) {
            throw new IllegalStateException(label + " is invalid.");
        }
        return text;
    }

    private static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    private void refresh(final Object app) {
        final Object completePack = resolver.invoke("cubism.editor-model.app-controller.complete-pack", app);
        resolver.invoke("cubism.editor-model.complete-pack.update-part-palette", completePack, Boolean.TRUE);
        resolver.invoke("cubism.editor-model.complete-pack.repaint-canvas", completePack, Boolean.TRUE);
    }

    private void writePartSource(
            final Object source,
            final PartBinding current,
            final String actionName,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        EditorHostThread.requireHostThread("Cubism Part basic-setting write");
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        authoringWriter.apply(EditorAuthoringWrite.of(BASIC_SETTING_OPERATION_ID, actionName)
                .subject("part:" + Integer.toHexString(System.identityHashCode(current.source())) + ":" + actionName)
                .refusalLabel(actionName)
                .admit((edit, transactionLabel) -> {
                    final Object partUndo = resolver.invoke(
                            "cubism.editor-model.part-source.create-undo-for-basic-settings",
                            current.source(),
                            actionName);
                    EditorAuthoringWrite.requireUndoAccepted(
                            resolver.invoke("cubism.editor-model.undo.add", edit, partUndo, Boolean.TRUE),
                            "Part authoring");
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                resolver.invoke(
                                        "cubism.editor-model.model-source.update-visible-lock-hierarchy", source);
                                resolver.invoke("cubism.editor-model.model-source.update-instances", source);
                                refresh(app);
                                return null;
                            });
                    resolver.invoke("cubism.editor-model.undo.add-listener", partUndo, listener);
                })
                .mutate(() -> {
                    mutation.run();
                    resolver.invoke("cubism.editor-model.model-source.update-visible-lock-hierarchy", source);
                })
                .verifyApplied(verifyApplied)
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.PART_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
    }

    private PartBinding requireCurrentPart(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart) {
        modelGuard.requireCurrent(identity, model);
        final PartBinding current = binding(identity, source, model, id);
        if (current.source() != expectedSource || current.part() != expectedPart) {
            throw unavailable("Cubism Part reference is stale for the active Editor model generation.");
        }
        return current;
    }

    private int parentIndex(final Object source, final Object model, final Object partSource) {
        return parentIndex(bindings(source, model), partSource);
    }

    private int parentIndex(final List<PartBinding> parts, final Object partSource) {
        final Object parent = resolver.invoke("cubism.editor-model.part-source.parent", partSource);
        return parent == null ? -1 : partIndex(parts, parent);
    }

    private static int partIndex(final List<PartBinding> parts, final Object partSource) {
        for (int index = 0; index < parts.size(); index++) {
            if (parts.get(index).source() == partSource) return index;
        }
        throw unavailable("Editor Part is outside the active Part collection.");
    }

    private void requirePartSourceCurrent(final Object source, final Object model, final Object partSource) {
        if (partSource == null) return;
        if (bindings(source, model).stream().noneMatch(value -> value.source() == partSource)) {
            throw new IllegalStateException("Cubism Part reference is stale for the active Editor model generation.");
        }
    }

    private void requireProjectionAuthorization() {
        if (!opacityAuthorized() && !nameAuthorized() && !treeAuthorized() && !basicSettingsReadAuthorized()) {
            throw new UnsupportedOperationException("Part access is unavailable without exact verified host evidence.");
        }
    }

    private void requireTreeAuthorization() {
        if (!treeAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part index and tree reading are unavailable without exact verified host evidence.");
        }
    }

    private void requireOpacityAuthorization() {
        if (!opacityAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part opacity reading is unavailable without exact verified host evidence.");
        }
    }

    private void requireOpacityWriteAuthorization() {
        if (!opacityWriteAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part opacity writing is unavailable on this exact Cubism version.");
        }
    }

    private void requireNameWriteAuthorization() {
        if (!nameWriteAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part display-name writing is unavailable without exact verified host evidence.");
        }
    }

    private void requireBasicSettingsReadAuthorization() {
        if (!basicSettingsReadAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part basic-setting reading is unavailable without exact verified host evidence.");
        }
    }

    private void requireBasicSettingsWriteAuthorization() {
        if (!basicSettingsWriteAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part basic-setting writing is unavailable without exact verified host evidence.");
        }
    }

    private final class EditorParts implements Parts {
        private final String identity;
        private final Object source;
        private final Object model;

        private EditorParts(final String identity, final Object source, final Object model) {
            this.identity = identity;
            this.source = source;
            this.model = model;
        }

        @Override
        public List<Part> all() {
            modelGuard.requireCurrent(identity, model);
            return bindings(identity, source, model).stream()
                    .map(value ->
                            (Part) new EditorPart(identity, source, model, value.id(), value.source(), value.part()))
                    .toList();
        }

        @Override
        public Part find(final PartId id) {
            modelGuard.requireCurrent(identity, model);
            final PartBinding value = binding(identity, source, model, Objects.requireNonNull(id, "id"));
            return new EditorPart(identity, source, model, value.id(), value.source(), value.part());
        }

        @Override
        public Part add(final PartId id, final PartId parentId) {
            final Optional<ModelObjectReference> parentRef = parentId == null
                    ? Optional.empty()
                    : Optional.of(new ModelObjectReference(ModelObjectKind.PART, parentId.value()));
            final Optional<String> requestedName =
                    id == null ? Optional.empty() : EditorModelObjectLifecycleSupport.nonBlankName(id.value());
            return EditorModelObjectLifecycleSupport.runCreate(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.PART,
                    parentRef,
                    requestedName,
                    () -> EditorHostThread.dispatch("Cubism Parts", () -> {
                        modelGuard.requireCurrent(identity, model);
                        final PartId created = structureAccess.add(identity, source, model, id, parentId);
                        final PartBinding value = binding(source, model, created);
                        return new EditorPart(identity, source, model, value.id(), value.source(), value.part());
                    }),
                    created -> new ModelObjectReference(
                            ModelObjectKind.PART, created.id().value()),
                    Part::name);
        }

        @Override
        public Part add(final PartId id) {
            return add(id, null);
        }

        @Override
        public Part copy(final PartId id) {
            Objects.requireNonNull(id, "id");
            Optional<ModelObjectReference> parentRef = Optional.empty();
            Optional<String> requestedName = Optional.empty();
            if (modelObjectLifecycleEvents != null && !modelObjectLifecycleEvents.isActiveOnCurrentThread()) {
                final CopySourceMetadata metadata = resolveCopySourceMetadata(id);
                parentRef = metadata.parent();
                requestedName = metadata.requestedName();
            }
            return EditorModelObjectLifecycleSupport.runCreate(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.PART,
                    parentRef,
                    requestedName,
                    () -> EditorHostThread.dispatch("Cubism Parts", () -> {
                        modelGuard.requireCurrent(identity, model);
                        final PartId copied = structureAccess.copy(identity, source, model, id);
                        final PartBinding value = binding(source, model, copied);
                        return new EditorPart(identity, source, model, value.id(), value.source(), value.part());
                    }),
                    created -> new ModelObjectReference(
                            ModelObjectKind.PART, created.id().value()),
                    Part::name);
        }

        private CopySourceMetadata resolveCopySourceMetadata(final PartId id) {
            try {
                return EditorHostThread.dispatch("Cubism Parts", () -> {
                    final List<PartBinding> parts = bindings(identity, source, model);
                    PartBinding target = null;
                    for (final PartBinding candidate : parts) {
                        if (candidate.id().equals(id)) {
                            target = candidate;
                            break;
                        }
                    }
                    if (target == null) {
                        return new CopySourceMetadata(Optional.empty(), Optional.empty());
                    }
                    Optional<String> resolvedName = Optional.empty();
                    if (nameAuthorized()) {
                        try {
                            resolvedName = EditorModelObjectLifecycleSupport.nonBlankName(
                                    EditorPartOpacityAccess.this.name(target));
                        } catch (final RuntimeException ignored) {
                            resolvedName = Optional.empty();
                        }
                    }
                    Optional<ModelObjectReference> resolvedParent = Optional.empty();
                    if (treeAuthorized()) {
                        try {
                            final Object parentObj =
                                    resolver.invoke("cubism.editor-model.part-source.parent", target.source());
                            if (parentObj != null) {
                                for (final PartBinding candidate : parts) {
                                    if (candidate.source() == parentObj) {
                                        resolvedParent = Optional.of(new ModelObjectReference(
                                                ModelObjectKind.PART,
                                                candidate.id().value()));
                                        break;
                                    }
                                }
                            }
                        } catch (final RuntimeException ignored) {
                            resolvedParent = Optional.empty();
                        }
                    }
                    return new CopySourceMetadata(resolvedParent, resolvedName);
                });
            } catch (final RuntimeException ignored) {
                return new CopySourceMetadata(Optional.empty(), Optional.empty());
            }
        }

        private record CopySourceMetadata(Optional<ModelObjectReference> parent, Optional<String> requestedName) {}

        @Override
        public void remove(final PartId id) {
            Objects.requireNonNull(id, "id");
            EditorModelObjectLifecycleSupport.runDelete(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.PART,
                    new ModelObjectReference(ModelObjectKind.PART, id.value()),
                    () -> EditorHostThread.dispatch("Cubism Parts", () -> {
                        modelGuard.requireCurrent(identity, model);
                        structureAccess.remove(identity, source, model, id);
                        return null;
                    }));
        }

        @Override
        public Part create(final String name, final Part parent, final int index) {
            return EditorModelObjectLifecycleSupport.runCreate(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.PART,
                    EditorModelObjectLifecycleSupport.parentRef(parent),
                    EditorModelObjectLifecycleSupport.nonBlankName(name),
                    () -> EditorHostThread.dispatch("Cubism Parts", () -> createOnEdt(name, parent, index)),
                    created -> new ModelObjectReference(
                            ModelObjectKind.PART, created.id().value()),
                    Part::name);
        }

        @Override
        public List<Part> createMany(final List<String> names, final Part parent) {
            final List<String> checked = List.copyOf(names);
            final Optional<ModelObjectReference> parentRef = EditorModelObjectLifecycleSupport.parentRef(parent);
            final List<Optional<ModelObjectReference>> parents =
                    checked.stream().map(ignored -> parentRef).toList();
            final List<Optional<String>> requestedNames = checked.stream()
                    .map(EditorModelObjectLifecycleSupport::nonBlankName)
                    .toList();
            return EditorModelObjectLifecycleSupport.runCreateMany(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.PART,
                    parents,
                    requestedNames,
                    () -> EditorHostThread.dispatch("Create sibling Parts", () -> {
                        modelGuard.requireCurrent(identity, model);
                        final Object parentSource = EditorNativeSources.nativeSourceOf(parent, "Part parent");
                        requirePartSourceCurrent(source, model, parentSource);
                        final var created =
                                hierarchyEditAccess.createPartSources(identity, source, model, checked, parentSource);
                        final var current = new IdentityHashMap<Object, PartBinding>();
                        for (var value : bindings(source, model)) current.put(value.source(), value);
                        return created.stream()
                                .map(item -> {
                                    final PartBinding value = current.get(item.source());
                                    if (value == null)
                                        throw unavailable("Created Part is absent after the batch instance update.");
                                    return (Part) new EditorPart(
                                            identity, source, model, value.id(), value.source(), value.part());
                                })
                                .toList();
                    }),
                    created -> new ModelObjectReference(
                            ModelObjectKind.PART, created.id().value()),
                    Part::name);
        }

        private Part createOnEdt(final String name, final Part parent, final int index) {
            modelGuard.requireCurrent(identity, model);
            final Object parentSource = EditorNativeSources.nativeSourceOf(parent, "Part parent");
            requirePartSourceCurrent(source, model, parentSource);
            final EditorObjectHierarchyEditAccess.CreatedSource created =
                    hierarchyEditAccess.createPartSource(identity, source, model, name, parentSource, index);
            return bindings(source, model).stream()
                    .filter(value -> value.source() == created.source())
                    .findFirst()
                    .map(value ->
                            (Part) new EditorPart(identity, source, model, value.id(), value.source(), value.part()))
                    .orElseThrow(() -> unavailable("Created Part is absent after the Editor instance update."));
        }

        @Override
        public void remove(final Part part) {
            Objects.requireNonNull(part, "part");
            EditorModelObjectLifecycleSupport.runDelete(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.PART,
                    EditorModelObjectLifecycleSupport.objectRef(
                            part, ModelObjectKind.PART, () -> part.id().value()),
                    () -> EditorHostThread.dispatch("Cubism Parts", () -> {
                        removeOnEdt(part);
                        return null;
                    }));
        }

        private void removeOnEdt(final Part part) {
            Objects.requireNonNull(part, "part");
            modelGuard.requireCurrent(identity, model);
            final Object nodeSource = EditorNativeSources.nativeSourceOf(part, "Part");
            requirePartSourceCurrent(source, model, nodeSource);
            hierarchyEditAccess.remove(identity, source, model, nodeSource, "Part");
        }
    }

    private final class EditorPart
            implements Part, EditorNativeObjectRef, EditorModelObjectLifecycleSupport.EditorLifecycleHandle {
        private final String identity;
        private final Object source;
        private final Object model;
        private final PartId id;

        @Override
        public ModelObjectReference rawLifecycleReference() {
            return new ModelObjectReference(ModelObjectKind.PART, id.value());
        }

        @Override
        public Object nativeSource() {
            return expectedSource;
        }

        private final Object expectedSource;
        private final Object expectedPart;

        private EditorPart(
                final String identity,
                final Object source,
                final Object model,
                final PartId id,
                final Object expectedSource,
                final Object expectedPart) {
            this.identity = identity;
            this.source = source;
            this.model = model;
            this.id = id;
            this.expectedSource = expectedSource;
            this.expectedPart = expectedPart;
        }

        private PartBinding current() {
            return requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        }

        @Override
        public PartId id() {
            current();
            return id;
        }

        @Override
        public int index() {
            final PartBinding value = current();
            requireTreeAuthorization();
            return partIndex(bindings(identity, source, model), value.source());
        }

        @Override
        public Optional<PartId> parentId() {
            final PartBinding value = current();
            requireTreeAuthorization();
            final List<PartBinding> parts = bindings(identity, source, model);
            final int parent = EditorPartOpacityAccess.this.parentIndex(parts, value.source());
            return parent < 0 ? Optional.empty() : Optional.of(parts.get(parent).id());
        }

        @Override
        public List<PartId> childIds() {
            final PartBinding value = current();
            requireTreeAuthorization();
            final List<PartBinding> parts = bindings(identity, source, model);
            final int index = partIndex(parts, value.source());
            return parts.stream()
                    .filter(candidate -> EditorPartOpacityAccess.this.parentIndex(parts, candidate.source()) == index)
                    .map(PartBinding::id)
                    .toList();
        }

        @Override
        public List<String> paletteChildIds() {
            final PartBinding value = current();
            requireTreeAuthorization();
            try {
                final Object raw = resolver.invoke("cubism.editor-model.part-source.children", value.source());
                if (!(raw instanceof List<?> rawChildren) || rawChildren.isEmpty()) {
                    return List.of();
                }
                final List<String> ids = new ArrayList<>(rawChildren.size());
                for (final Object child : rawChildren) {
                    if (child == null) {
                        continue;
                    }
                    final String childId = resolveMixedChildId(child);
                    if (childId != null && !childId.isEmpty()) {
                        ids.add(childId);
                    }
                }
                return List.copyOf(ids);
            } catch (final RuntimeException ignored) {
                return List.of();
            }
        }

        private String resolveMixedChildId(final Object child) {
            if (resolver.isInstance("cubism.editor-model.part-source.class", child)) {
                return partId(child).value();
            }
            try {
                final Object idObject = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", child);
                if (idObject == null) {
                    return null;
                }
                final Object value = resolver.invoke("cubism.editor-model.id.value", idObject);
                return value instanceof String id && !id.isBlank() ? id : null;
            } catch (final RuntimeException ignored) {
                return null;
            }
        }

        @Override
        public String name() {
            return EditorPartOpacityAccess.this.name(current());
        }

        @Override
        public MorphTargets morphTargets() {
            current();
            return morphTargetAccess.morphTargets(identity, source, model, expectedSource);
        }

        @Override
        public Optional<String> shortName() {
            return EditorPartOpacityAccess.this.shortName(current());
        }

        @Override
        public void setShortName(final Optional<String> value) {
            EditorHostThread.dispatch("Cubism Part write", () -> {
                setShortNameOnEdt(value);
                return null;
            });
        }

        private void setShortNameOnEdt(final Optional<String> value) {
            requireBasicSettingsWriteAuthorization();
            final Optional<String> requested = Objects.requireNonNull(value, "value");
            if (requested.filter(String::isBlank).isPresent()) {
                throw new IllegalArgumentException("short name must not be blank");
            }
            final PartBinding current = current();
            if (EditorPartOpacityAccess.this.shortName(current).equals(requested)) return;
            writePartSource(
                    source,
                    current,
                    SHORT_NAME_ACTION_NAME,
                    () -> resolver.invoke(
                            "cubism.editor-model.part-source.set-local-name", current.source(), requested.orElse(null)),
                    () -> EditorPartOpacityAccess.this.shortName(current).equals(requested));
            current();
        }

        @Override
        public boolean visible() {
            return booleanSetting(
                    current(),
                    "cubism.editor-model.parameter-controllable-source.visible",
                    "Editor Part visibility is invalid.");
        }

        @Override
        public void setVisible(final boolean value) {
            EditorHostThread.dispatch("Cubism Part write", () -> {
                setVisibleOnEdt(value);
                return null;
            });
        }

        private void setVisibleOnEdt(final boolean value) {
            requireBasicSettingsWriteAuthorization();
            final PartBinding current = current();
            if (visible() == value) return;
            writePartSource(
                    source,
                    current,
                    VISIBILITY_ACTION_NAME,
                    () -> resolver.invoke(
                            "cubism.editor-model.parameter-controllable-source.set-visible",
                            current.source(),
                            Boolean.valueOf(value)),
                    () -> booleanSetting(
                                    current,
                                    "cubism.editor-model.parameter-controllable-source.visible",
                                    "Editor Part visibility is invalid.")
                            == value);
            current();
        }

        @Override
        public boolean visibleInHierarchy() {
            return booleanSetting(
                    current(),
                    "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy",
                    "Editor Part effective visibility is invalid.");
        }

        @Override
        public boolean locked() {
            return booleanSetting(
                    current(),
                    "cubism.editor-model.parameter-controllable-source.locked",
                    "Editor Part lock state is invalid.");
        }

        @Override
        public void setLocked(final boolean value) {
            EditorHostThread.dispatch("Cubism Part write", () -> {
                setLockedOnEdt(value);
                return null;
            });
        }

        private void setLockedOnEdt(final boolean value) {
            requireBasicSettingsWriteAuthorization();
            final PartBinding current = current();
            if (locked() == value) return;
            writePartSource(
                    source,
                    current,
                    LOCK_ACTION_NAME,
                    () -> resolver.invoke(
                            "cubism.editor-model.parameter-controllable-source.set-locked",
                            current.source(),
                            Boolean.valueOf(value)),
                    () -> booleanSetting(
                                    current,
                                    "cubism.editor-model.parameter-controllable-source.locked",
                                    "Editor Part lock state is invalid.")
                            == value);
            current();
        }

        @Override
        public boolean lockedInHierarchy() {
            return booleanSetting(
                    current(),
                    "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
                    "Editor Part effective lock state is invalid.");
        }

        @Override
        public Optional<Color> editColor() {
            return EditorPartOpacityAccess.this.editColor(current());
        }

        @Override
        public void setEditColor(final Optional<Color> value) {
            EditorHostThread.dispatch("Cubism Part write", () -> {
                setEditColorOnEdt(value);
                return null;
            });
        }

        private void setEditColorOnEdt(final Optional<Color> value) {
            requireBasicSettingsWriteAuthorization();
            final Optional<Color> requested = Objects.requireNonNull(value, "value");
            final PartBinding current = current();
            if (EditorPartOpacityAccess.this.editColor(current).equals(requested)) return;
            final Object hostColor = requested
                    .map(color -> resolver.construct(
                            "cubism.editor-model.color.create",
                            Float.valueOf(color.red()),
                            Float.valueOf(color.green()),
                            Float.valueOf(color.blue()),
                            Float.valueOf(color.alpha())))
                    .orElse(null);
            writePartSource(
                    source,
                    current,
                    COLOR_ACTION_NAME,
                    () -> resolver.invoke(
                            "cubism.editor-model.part-source.set-edit-color", current.source(), hostColor),
                    () -> EditorPartOpacityAccess.this.editColor(current).equals(requested));
            current();
        }

        @Override
        public boolean sketch() {
            return booleanSetting(
                    current(), "cubism.editor-model.part-source.sketch", "Editor Part sketch state is invalid.");
        }

        @Override
        public void setSketch(final boolean value) {
            EditorHostThread.dispatch("Cubism Part write", () -> {
                setSketchOnEdt(value);
                return null;
            });
        }

        private void setSketchOnEdt(final boolean value) {
            requireBasicSettingsWriteAuthorization();
            final PartBinding current = current();
            if (sketch() == value) return;
            writePartSource(
                    source,
                    current,
                    SKETCH_ACTION_NAME,
                    () -> resolver.invoke(
                            "cubism.editor-model.part-source.set-sketch", current.source(), Boolean.valueOf(value)),
                    () -> booleanSetting(
                                    current,
                                    "cubism.editor-model.part-source.sketch",
                                    "Editor Part sketch state is invalid.")
                            == value);
            current();
        }

        @Override
        public int defaultOrder() {
            return EditorPartOpacityAccess.this.defaultOrder(current());
        }

        @Override
        public void setDefaultOrder(final int value) {
            EditorHostThread.dispatch("Cubism Part write", () -> {
                setDefaultOrderOnEdt(value);
                return null;
            });
        }

        private void setDefaultOrderOnEdt(final int value) {
            requireBasicSettingsWriteAuthorization();
            final PartBinding current = current();
            if (EditorPartOpacityAccess.this.defaultOrder(current) == value) return;
            writePartSource(
                    source,
                    current,
                    ORDER_ACTION_NAME,
                    () -> resolver.invoke(
                            "cubism.editor-model.part-source.set-default-order",
                            current.source(),
                            Integer.valueOf(value)),
                    () -> EditorPartOpacityAccess.this.defaultOrder(current) == value);
            current();
        }

        @Override
        public void setName(final String name) {
            EditorModelObjectLifecycleSupport.runRename(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.PART,
                    new ModelObjectReference(ModelObjectKind.PART, id.value()),
                    name,
                    () -> EditorPartOpacityAccess.this.setName(
                            identity, source, model, id, expectedSource, expectedPart, name));
        }

        @Override
        public List<ArtMeshId> maskIds() {
            return EditorPartOpacityAccess.this.maskIds(identity, source, model, current());
        }

        @Override
        public void setId(final PartId newId) {
            EditorPartOpacityAccess.this.setPartId(
                    identity,
                    source,
                    model,
                    id,
                    expectedSource,
                    expectedPart,
                    Objects.requireNonNull(newId, "id").value());
        }

        @Override
        public void setMaskIds(final List<ArtMeshId> masks) {
            EditorPartOpacityAccess.this.setPartMaskIds(
                    identity, source, model, id, expectedSource, expectedPart, masks);
        }

        @Override
        public AlphaComposition alphaComposition() {
            return EditorPartOpacityAccess.this.alphaComposition(current());
        }

        @Override
        public void setAlphaComposition(final AlphaComposition composition) {
            EditorPartOpacityAccess.this.setPartAlphaComposition(
                    identity, source, model, id, expectedSource, expectedPart, composition);
        }

        @Override
        public void setParent(final Part parent, final int index) {
            EditorModelObjectLifecycleSupport.runReparent(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.PART,
                    new ModelObjectReference(ModelObjectKind.PART, id.value()),
                    EditorModelObjectLifecycleSupport.parentRef(parent),
                    () -> EditorHostThread.dispatch("Cubism Part write", () -> {
                        setParentOnEdt(parent, index);
                        return null;
                    }));
        }

        private void setParentOnEdt(final Part parent, final int index) {
            current();
            final Object parentSource = EditorNativeSources.nativeSourceOf(parent, "Part parent");
            requirePartSourceCurrent(source, model, parentSource);
            hierarchyEditAccess.setParent(identity, source, model, expectedSource, parentSource, false, index, "Part");
            current();
        }

        @Override
        public float getOpacity() {
            return opacity(current().part());
        }

        @Override
        public int parentIndex() {
            final PartBinding value = current();
            requireTreeAuthorization();
            return EditorPartOpacityAccess.this.parentIndex(source, model, value.source());
        }

        @Override
        public void setOpacity(final float opacity) {
            EditorPartOpacityAccess.this.setOpacity(identity, source, model, id, expectedSource, expectedPart, opacity);
        }

        @Override
        public boolean useOffscreen() {
            return extendedPartBoolean(
                    current(), "cubism.editor-model.part-source.use-offscreen", "Part offscreen drawing");
        }

        @Override
        public void setUseOffscreen(final boolean value) {
            setExtendedPartBoolean(
                    identity,
                    source,
                    model,
                    id,
                    expectedSource,
                    expectedPart,
                    "cubism.editor-model.part-source.use-offscreen",
                    "cubism.editor-model.part-source.set-use-offscreen",
                    USE_OFFSCREEN_ACTION_NAME,
                    "Part offscreen drawing",
                    value);
        }

        @Override
        public boolean invertClippingMask() {
            return extendedPartBoolean(
                    current(), "cubism.editor-model.part-source.invert-clipping-mask", "Part invert clipping mask");
        }

        @Override
        public void setInvertClippingMask(final boolean value) {
            setExtendedPartBoolean(
                    identity,
                    source,
                    model,
                    id,
                    expectedSource,
                    expectedPart,
                    "cubism.editor-model.part-source.invert-clipping-mask",
                    "cubism.editor-model.part-source.set-invert-clipping-mask",
                    INVERT_CLIPPING_MASK_ACTION_NAME,
                    "Part invert clipping mask",
                    value);
        }

        @Override
        public boolean enableDrawOrderGroup() {
            return booleanSetting(
                    current(),
                    "cubism.editor-model.part-source.enable-draw-order-group",
                    "Editor Part draw-order group state is invalid.");
        }

        @Override
        public void setEnableDrawOrderGroup(final boolean value) {
            EditorHostThread.dispatch("Cubism Part write", () -> {
                setEnableDrawOrderGroupOnEdt(value);
                return null;
            });
        }

        private void setEnableDrawOrderGroupOnEdt(final boolean value) {
            requireBasicSettingsWriteAuthorization();
            final PartBinding current = current();
            if (enableDrawOrderGroup() == value) return;
            writePartSource(
                    source,
                    current,
                    ENABLE_DRAW_ORDER_GROUP_ACTION_NAME,
                    () -> resolver.invoke(
                            "cubism.editor-model.part-source.set-enable-draw-order-group",
                            current.source(),
                            Boolean.valueOf(value)),
                    () -> booleanSetting(
                                    current,
                                    "cubism.editor-model.part-source.enable-draw-order-group",
                                    "Editor Part draw-order group state is invalid.")
                            == value);
            current();
        }

        @Override
        public Color multiplyColor() {
            return partFormColor(current(), "cubism.editor-model.part-form.multiply-color", "Part multiply color");
        }

        @Override
        public void setMultiplyColor(final Color color) {
            setPartFormColor(identity, source, model, id, expectedSource, expectedPart, color, true);
        }

        @Override
        public Color screenColor() {
            return partFormColor(current(), "cubism.editor-model.part-form.screen-color", "Part screen color");
        }

        @Override
        public void setScreenColor(final Color color) {
            setPartFormColor(identity, source, model, id, expectedSource, expectedPart, color, false);
        }

        @Override
        public BlendMode blendMode() {
            return partBlendMode(current());
        }

        @Override
        public void setColorComposition(final ColorComposition composition) {
            setPartColorComposition(identity, source, model, id, expectedSource, expectedPart, composition);
        }

        @Override
        public List<ParameterBinding> getParameterBindings() {
            final PartBinding current = current();
            if (!partKeyformReadAuthorized()) {
                throw new UnsupportedOperationException(
                        "Part parameter bindings require Cubism 5.3+ verified host evidence.");
            }
            if (bindingReads == null) {
                throw new UnsupportedOperationException("Part parameter binding read access is unavailable.");
            }
            return bindingReads.parameterBindings(
                    identity, source, model, current.source(), ParameterBindingTarget.part(current.id()));
        }

        @Override
        public OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
            current();
            final boolean reviewed = EditorReviewedGeneration.admits(resolver);
            final boolean writerReady = partKeyformWriteAuthorized();
            return new OrdinaryKeyformWriteSupport(
                    resolver.cubismVersion(),
                    reviewed ? OrdinaryKeyformWriteSupport.Check.PRESENT : OrdinaryKeyformWriteSupport.Check.ABSENT,
                    writerReady ? OrdinaryKeyformWriteSupport.Check.PRESENT : OrdinaryKeyformWriteSupport.Check.ABSENT,
                    OrdinaryKeyformWriteSupport.Check.UNKNOWN,
                    authoringWriter != null
                            ? OrdinaryKeyformWriteSupport.Check.PRESENT
                            : OrdinaryKeyformWriteSupport.Check.ABSENT,
                    OrdinaryKeyformWriteSupport.Check.UNKNOWN);
        }

        @Override
        public PartAuthoringSnapshot authoringSnapshot() {
            return EditorHostThread.dispatch("Part authoring snapshot read", () -> {
                final PartBinding current = current();
                if (!partKeyformReadAuthorized()) {
                    throw new UnsupportedOperationException(
                            "Part authoring snapshots require Cubism 5.3+ verified host evidence.");
                }
                return new EditorPartAuthoringReadAccess(resolver).read(current.id(), current.source());
            });
        }

        @Override
        public PartKeyform ordinaryKeyform(final List<PartAuthoringSnapshot.Coordinate> coordinates) {
            return EditorPartKeyformAccess.open(
                    resolver, id, () -> current().source(), coordinates, partKeyformWriter(source, () -> current()));
        }

        @Override
        public void setOrdinaryKeyformValues(
                final PartAuthoringSnapshot expected, final List<PartKeyformValues> edits) {
            EditorPartKeyformAccess.writeValues(
                    resolver,
                    id,
                    () -> current().source(),
                    expected,
                    edits,
                    partKeyformWriter(source, () -> current()));
        }
    }

    private boolean partKeyformReadAuthorized() {
        return EditorReviewedGeneration.admits(resolver)
                && resolver.authorizesFeature(
                        EditorPartKeyformSelectorContract.ADAPTER_SLICE_ID,
                        EditorPartKeyformSelectorContract.CAPABILITY_ID,
                        EditorPartKeyformSelectorContract.READ_ALIASES);
    }

    private boolean partKeyformWriteAuthorized() {
        return EditorReviewedGeneration.admits(resolver)
                && resolver.authorizesFeature(
                        EditorPartKeyformSelectorContract.ADAPTER_SLICE_ID,
                        EditorPartKeyformSelectorContract.CAPABILITY_ID,
                        EditorPartKeyformSelectorContract.REQUIRED_ALIASES);
    }

    private BlendMode partBlendMode(final PartBinding binding) {
        if (!resolver.hasAlias("cubism.editor-model.part-source.color-composition")) {
            throw new UnsupportedOperationException("Part blend mode requires Cubism 5.3+ verified host evidence.");
        }
        final Object raw = resolver.invoke("cubism.editor-model.part-source.color-composition", binding.source());
        if (!(raw instanceof Enum<?> mode)) {
            throw unavailable("Editor Part color composition is invalid.");
        }
        return switch (mode.name()) {
            case "NORMAL" -> BlendMode.NORMAL;
            case "ADD" -> BlendMode.ADDITIVE;
            case "MULTIPLY" -> BlendMode.MULTIPLICATIVE;
            default -> BlendMode.ADVANCED;
        };
    }

    private void setPartColorComposition(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final ColorComposition composition) {
        EditorHostThread.dispatch("Cubism Part color-composition write", () -> {
            setPartColorCompositionOnEdt(identity, source, model, id, expectedSource, expectedPart, composition);
            return null;
        });
    }

    private void setPartColorCompositionOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final ColorComposition composition) {
        final ColorComposition requested = Objects.requireNonNull(composition, "composition");
        if (!resolver.hasAlias("cubism.editor-model.part-source.color-composition")
                || !resolver.hasAlias("cubism.editor-model.part-source.set-color-composition")
                || !resolver.hasAlias("cubism.editor-model.color-composition.values")) {
            throw new UnsupportedOperationException(
                    "Part color composition editing requires Cubism 5.3+ verified host evidence.");
        }
        requirePartInspector5302Authorization();
        final PartBinding current = requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        final Object hostMode = resolveHostColorComposition(requested);
        if (hostMode.equals(resolver.invoke("cubism.editor-model.part-source.color-composition", current.source()))) {
            return;
        }
        writePartInspector(
                source,
                current,
                COLOR_COMPOSITION_ACTION_NAME,
                () -> resolver.invoke(
                        "cubism.editor-model.part-source.set-color-composition", current.source(), hostMode),
                () -> hostMode.equals(
                        resolver.invoke("cubism.editor-model.part-source.color-composition", current.source())));
        requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }

    private Object resolveHostColorComposition(final ColorComposition composition) {
        final Object rawValues = resolver.invokeStatic("cubism.editor-model.color-composition.values");
        if (!(rawValues instanceof Object[] values)) {
            throw unavailable("Editor color composition enum values are unavailable.");
        }
        final String targetName = composition.name();
        for (Object value : values) {
            if (value instanceof Enum<?> constant && targetName.equals(constant.name())) {
                return value;
            }
        }
        throw unavailable("Editor color composition enum value is absent: " + targetName);
    }

    private EditorPartKeyformAccess.Writer partKeyformWriter(
            final Object modelSource, final java.util.function.Supplier<PartBinding> currentSupplier) {
        return (label, mutation, applied, compensation, restored) -> {
            final PartBinding current = currentSupplier.get();
            final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
            authoringWriter.apply(EditorAuthoringWrite.of("cubism.part.keyform-write", label)
                    .subject("part:" + current.id().value() + ":keyform")
                    .refusalLabel(label)
                    .admit((edit, transactionLabel) -> {
                        final Object handler = resolver.invoke(
                                "cubism.editor-model.parameter-controllable-source.handler", current.source());
                        final Object undo = resolver.invoke(
                                "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit",
                                handler,
                                transactionLabel);
                        EditorAuthoringWrite.requireUndoAccepted(
                                resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE),
                                "Part keyform authoring");
                        final Object listener =
                                resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                    resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                                    refresh(app);
                                    return null;
                                });
                        resolver.invoke("cubism.editor-model.undo.add-listener", undo, listener);
                    })
                    .mutate(() -> {
                        mutation.run();
                        resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                    })
                    .verifyApplied(applied)
                    .compensate(() -> {
                        compensation.run();
                        resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                    })
                    .restored(restored)
                    .refresh(EnumSet.of(
                            EditorRefreshRequirement.MODEL_INSTANCES,
                            EditorRefreshRequirement.PART_PALETTE,
                            EditorRefreshRequirement.CANVAS,
                            EditorRefreshRequirement.MARK_DIRTY))
                    .build());
        };
    }

    record PartBinding(PartId id, Object source, Object part) {}
}
