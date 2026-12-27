package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.EditorKeyformSelectionSupport.AxisView;
import dev.turboism.adapter.cubism.editor.EditorKeyformSelectionSupport.CellView;
import dev.turboism.adapter.cubism.editor.EditorKeyformSelectionSupport.CoordinateView;
import dev.turboism.adapter.cubism.editor.EditorKeyformSelectionSupport.Selection;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAliasSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot.Axis;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot.Cell;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot.Form;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot.MorphKey;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.AliasKeyform;
import dev.turboism.sdk.cubism.model.AliasKeyformValues;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import javax.swing.SwingUtilities;

/**
 * Exact, generation-bound Cubism 5.3+ Model Alias ({@code CAliasSource}/{@code CAliasForm}/
 * {@code CAlias}/{@code CAliasSourceSet}/{@code CAliasHandler}) read/write adapter.
 */
final class EditorAliasAccess {

    private static final String OPERATION_ID = "cubism.alias.write";
    private static final String ALIAS_KEYFORMS_ALIAS = "cubism.editor-model.alias-source.keyforms";
    private static final String ALIAS_NULL_COLOR_MESSAGE = "Alias form color object is unavailable.";
    private static final String ALIAS_DEFAULT_EDIT_DENIED =
            "default ordinary Alias keyform cannot be modified directly";
    private static final int MAX_BATCH_TARGETS = 4096;

    private final VerifiedMemberResolver resolver;
    private final EditorModelGuard modelGuard;
    private final EditorObjectBindingReadAccess bindingReads;
    private final EditorAuthoringWriter authoringWriter;
    private volatile ModelObjectLifecycleEvents modelObjectLifecycleEvents;

    void bindModelObjectLifecycleEvents(final ModelObjectLifecycleEvents events) {
        this.modelObjectLifecycleEvents = events;
    }

    private EditorAliasAccess(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.modelGuard = null;
        this.bindingReads = null;
        this.authoringWriter = null;
    }

    static AliasAuthoringSnapshot readSnapshot(
            final VerifiedMemberResolver resolver, final AliasId id, final Object aliasSource) {
        return new EditorAliasAccess(resolver).readSnapshot(id, aliasSource);
    }

    EditorAliasAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorObjectBindingReadAccess bindingReads,
            final EditorAuthoringWriter authoringWriter) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.bindingReads = Objects.requireNonNull(bindingReads, "bindingReads");
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
    }

    Aliases aliases(final String identity, final Object source, final Object model) {
        requireReadAuthorized();
        modelGuard.requireCurrent(identity, model);
        return new EditorAliases(identity, source, model);
    }

    boolean readAuthorized() {
        return EditorReviewedGeneration.admits(resolver)
                && resolver.authorizesFeature(
                        EditorAliasSelectorContract.ADAPTER_SLICE_ID,
                        EditorAliasSelectorContract.CAPABILITY_ID,
                        EditorAliasSelectorContract.READ_ALIASES);
    }

    boolean writeAuthorized() {
        return EditorReviewedGeneration.admits(resolver)
                && resolver.authorizesFeature(
                        EditorAliasSelectorContract.ADAPTER_SLICE_ID,
                        EditorAliasSelectorContract.CAPABILITY_ID,
                        EditorAliasSelectorContract.REQUIRED_ALIASES);
    }

    private void requireReadAuthorized() {
        if (!readAuthorized()) {
            throw new UnsupportedOperationException(
                    "Cubism Model Alias access requires Cubism 5.3.00 or later with verified host evidence.");
        }
    }

    private void requireWriteAuthorized() {
        EditorKeyformSelectionSupport.requireWriteAuthorized(
                resolver,
                EditorAliasSelectorContract.ADAPTER_SLICE_ID,
                EditorAliasSelectorContract.CAPABILITY_ID,
                EditorAliasSelectorContract.REQUIRED_ALIASES,
                "Cubism Model Alias writing requires Cubism 5.3.00 or later with verified host evidence.");
    }

    private EditorObjectReadCore.ReadSnapshotState activeReadSnapshot(
            final String identity, final Object source, final Object model) {
        return bindingReads == null ? null : bindingReads.activeReadSnapshot(identity, source, model);
    }

    private List<AliasBinding> bindings(final String identity, final Object source, final Object model) {
        final EditorObjectReadCore.ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null) {
            return scope.aliasBindings(() -> bindings(source, model));
        }
        return bindings(source, model);
    }

    private AliasBinding bindingById(final String identity, final Object source, final Object model, final AliasId id) {
        final EditorObjectReadCore.ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null) {
            final AliasBinding found =
                    scope.aliasBindingById(() -> bindings(source, model)).get(id);
            if (found == null) {
                throw new NoSuchElementException("Cubism Alias is absent: " + id.value());
            }
            return found;
        }
        return bindings(source, model).stream()
                .filter(b -> b.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Cubism Alias is absent: " + id.value()));
    }

    List<AliasBinding> bindings(final Object source, final Object model) {
        final List<?> rawSources =
                list(resolver.invoke("cubism.editor-model.model-source.all-aliases", source), "Alias sources");
        final ArrayList<AliasBinding> result = new ArrayList<>(rawSources.size());
        for (int index = 0; index < rawSources.size(); index++) {
            final Object aliasSource = rawSources.get(index);
            if (!resolver.isInstance("cubism.editor-model.alias-source.class", aliasSource)) {
                throw new IllegalStateException("Editor Alias source collection contains an invalid value.");
            }
            final Object hostId = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", aliasSource);
            final AliasId id = new AliasId(text(resolver.invoke("cubism.editor-model.id.value", hostId), "Alias ID"));
            final Object instance = resolver.invoke("cubism.editor-model.model.get-object", model, hostId);
            result.add(new AliasBinding(id, index, aliasSource, instance));
        }
        return List.copyOf(result);
    }

    AliasAuthoringSnapshot readSnapshot(final AliasId id, final Object aliasSource) {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("stored authoring reads require the Editor thread");
        }
        requireReadAuthorized();
        final String sourceGuid = guid(invoke("cubism.editor-model.art-mesh-source.guid", aliasSource));
        final Optional<String> refGuid =
                optionalGuid(resolver.invoke("cubism.editor-model.alias-source.reference-object-guid", aliasSource));
        final boolean useOffscreen =
                Boolean.TRUE.equals(resolver.invoke("cubism.editor-model.alias-source.use-offscreen", aliasSource));

        final Object grid = invoke("cubism.editor-model.parameter-controllable.keyform-grid", aliasSource);
        final var axes = new ArrayList<Axis>();
        final var axisByBinding = new IdentityHashMap<Object, Axis>();
        for (final Object binding : list(invoke("cubism.editor-model.keyform-grid.bindings", grid), "bindings")) {
            final Object parameter = invoke("cubism.editor-history.semantic.keyform-binding.parameter", binding);
            final var keys = new ArrayList<Float>();
            for (final Object key : list(invoke("cubism.editor-model.keyform-binding.keys", binding), "keys")) {
                keys.add(number(key));
            }
            final Axis axis = new Axis(
                    guid(invoke("cubism.editor-model.keyform-binding.parameter-guid", binding)),
                    new ParameterId(text(
                            invoke(
                                    "cubism.editor-model.id.value",
                                    invoke("cubism.editor-model.keyform-binding.parameter-id", binding)),
                            "parameter ID")),
                    number(invoke("cubism.editor-model.parameter-source.minimum", parameter)),
                    number(invoke("cubism.editor-model.parameter-source.default", parameter)),
                    number(invoke("cubism.editor-model.parameter-source.maximum", parameter)),
                    keys);
            axes.add(axis);
            if (axisByBinding.put(binding, axis) != null) {
                throw new IllegalStateException("duplicate native grid binding");
            }
        }

        final var forms = new ArrayList<Form>();
        final var cells = new ArrayList<Cell>();
        for (final Object form : list(invoke("cubism.editor-model.alias-source.keyforms", aliasSource), "keyforms")) {
            final Object nativeGuid = invoke("cubism.editor-history.semantic.form.guid", form);
            final String formGuid = formGuid(nativeGuid);
            final float opacity = number(invoke("cubism.editor-model.alias-form.opacity", form));
            final Object orderObj = resolver.invoke("cubism.editor-model.alias-form.draw-order", form);
            final Optional<Integer> drawOrder =
                    orderObj instanceof Integer value ? Optional.of(value) : Optional.empty();
            final Optional<Color> multiplyColor =
                    optionalColor(resolver.invoke("cubism.editor-model.alias-form.multiply-color", form));
            final Optional<Color> screenColor =
                    optionalColor(resolver.invoke("cubism.editor-model.alias-form.screen-color", form));
            forms.add(new Form(formGuid, opacity, drawOrder, multiplyColor, screenColor));

            for (final Object row : list(
                    invoke("cubism.editor-history.semantic.keyform-grid.forms-for-guid", grid, nativeGuid),
                    "grid rows")) {
                final Object accessKey = invoke("cubism.editor-history.semantic.keyform-on-grid.access-key", row);
                final var coordinates = new ArrayList<Coordinate>();
                for (final Object coordinate : list(
                        invoke("cubism.editor-history.semantic.keyform-access-key.coordinates", accessKey),
                        "coordinates")) {
                    final Object binding =
                            invoke("cubism.editor-history.semantic.key-on-parameter.binding", coordinate);
                    final Axis axis = axisByBinding.get(binding);
                    if (axis == null) {
                        throw new IllegalStateException("cell refers to a foreign grid binding");
                    }
                    coordinates.add(new Coordinate(
                            axis.parameterGuid(),
                            number(invoke("cubism.editor-history.semantic.key-on-parameter.value", coordinate))));
                }
                cells.add(new Cell(formGuid, coordinates));
            }
        }

        final var morphKeys = new ArrayList<MorphKey>();
        final Object set = invoke("cubism.editor-model.parameter-controllable.morph-target-set", aliasSource);
        for (final Object target :
                list(invoke("cubism.editor-model.morph-target-set.morph-targets", set), "morph targets")) {
            final Object key = resolver.invoke("cubism.editor-model.morph-target.key-value", target);
            morphKeys.add(new MorphKey(
                    guid(invoke("cubism.editor-model.morph-target.parameter-guid", target)),
                    formGuid(invoke("cubism.editor-model.morph-target.keyform-guid", target)),
                    key == null ? Optional.empty() : Optional.of(number(key))));
        }

        return new AliasAuthoringSnapshot(id, sourceGuid, refGuid, useOffscreen, axes, cells, forms, morphKeys);
    }

    private final class EditorAliases implements Aliases {
        private final String identity;
        private final Object source;
        private final Object model;

        private EditorAliases(final String identity, final Object source, final Object model) {
            this.identity = identity;
            this.source = source;
            this.model = model;
        }

        @Override
        public List<Alias> all() {
            requireReadAuthorized();
            modelGuard.requireCurrent(identity, model);
            return bindings(identity, source, model).stream()
                    .map(b -> (Alias) new EditorAlias(identity, source, model, b.id(), b.source()))
                    .toList();
        }

        @Override
        public Alias find(final AliasId id) {
            Objects.requireNonNull(id, "id");
            requireReadAuthorized();
            modelGuard.requireCurrent(identity, model);
            final AliasBinding found = bindingById(identity, source, model, id);
            return new EditorAlias(identity, source, model, found.id(), found.source());
        }

        @Override
        public Alias create(
                final String name, final Optional<PartId> parentPartId, final ModelObjectReference referenceObject) {
            final String checkedName = Objects.requireNonNull(name, "name");
            if (checkedName.isBlank()) {
                throw new IllegalArgumentException("Alias name must not be blank");
            }
            final Optional<PartId> checkedParent = Objects.requireNonNull(parentPartId, "parentPartId");
            final ModelObjectReference checkedRef = Objects.requireNonNull(referenceObject, "referenceObject");
            final Optional<ModelObjectReference> parentRef =
                    checkedParent.map(partId -> new ModelObjectReference(ModelObjectKind.PART, partId.value()));
            return EditorModelObjectLifecycleSupport.runCreate(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ALIAS,
                    parentRef,
                    EditorModelObjectLifecycleSupport.nonBlankName(checkedName),
                    () -> EditorHostThread.dispatch("Cubism Alias create", () -> {
                        requireWriteAuthorized();
                        modelGuard.requireCurrent(identity, model);
                        final Object targetGuid = resolveReferenceTargetGuid(source, checkedRef);
                        final Object parentPartSource = resolveParentPartSource(source, checkedParent);
                        final String newIdText = nextAliasId(source);
                        final Object[] createdHolder = new Object[1];
                        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
                        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, "Turboism: Create Alias")
                                .subject(identity + ":alias:create:" + newIdText)
                                .refusalLabel("Aliases.create")
                                .admit((edit, label) -> {
                                    final Object aliasSet =
                                            invoke("cubism.editor-model.model-source.alias-source-set", source);
                                    final Object created =
                                            resolver.construct("cubism.editor-model.alias-source.create");
                                    createdHolder[0] = created;
                                    final Object handler = invoke("cubism.editor-model.alias-source.handler", created);
                                    final Object aliasUndo = resolver.invoke(
                                            "cubism.editor-model.alias-handler.create-undo-for-all-edit",
                                            handler,
                                            label);
                                    EditorAuthoringWrite.requireUndoAccepted(
                                            resolver.invoke(
                                                    "cubism.editor-model.undo.add", edit, aliasUndo, Boolean.TRUE),
                                            "Alias create");
                                    final Object listener = resolver.createFunctionalProxy(
                                            "cubism.editor-model.undo-listener.class", ignored -> {
                                                resolver.invoke(
                                                        "cubism.editor-model.model-source.update-instances", source);
                                                refreshPaletteAndCanvas(app);
                                                return null;
                                            });
                                    resolver.invoke("cubism.editor-model.undo.add-listener", aliasUndo, listener);
                                })
                                .mutate(() -> {
                                    final Object created = createdHolder[0];
                                    final Object hostId =
                                            resolver.construct("cubism.editor-model.alias-id.create", newIdText);
                                    resolver.invoke("cubism.editor-model.alias-source.set-id", created, hostId);
                                    resolver.invoke(
                                            "cubism.editor-model.parameter-controllable-source.set-local-name",
                                            created,
                                            checkedName);
                                    resolver.invoke(
                                            "cubism.editor-model.alias-source.set-reference-object-guid",
                                            created,
                                            targetGuid);
                                    final Object aliasSet =
                                            invoke("cubism.editor-model.model-source.alias-source-set", source);
                                    resolver.invoke("cubism.editor-model.alias-source-set.add", aliasSet, created);
                                    resolver.invoke("cubism.editor-model.alias-source-set.update-map", aliasSet);
                                    if (parentPartSource != null) {
                                        resolver.invoke(
                                                "cubism.editor-model.part-source.add-child",
                                                parentPartSource,
                                                created,
                                                Integer.valueOf(-1));
                                    }
                                    if (Boolean.TRUE.equals(
                                            resolver.invoke("cubism.editor-model.alias-source.circulated", created))) {
                                        throw new IllegalArgumentException(
                                                "Alias reference creates a circular dependency: " + checkedRef);
                                    }
                                    verifyModel(source);
                                })
                                .verifyApplied(() ->
                                        bindings(source, model).stream().anyMatch(b -> b.source() == createdHolder[0]))
                                .compensate(() -> {
                                    final Object created = createdHolder[0];
                                    if (created == null) {
                                        return;
                                    }
                                    if (parentPartSource != null) {
                                        resolver.invoke(
                                                "cubism.editor-model.part-source.remove-child",
                                                parentPartSource,
                                                created);
                                    }
                                    final Object aliasSet =
                                            invoke("cubism.editor-model.model-source.alias-source-set", source);
                                    resolver.invoke("cubism.editor-model.alias-source-set.remove", aliasSet, created);
                                    resolver.invoke("cubism.editor-model.alias-source-set.update-map", aliasSet);
                                    resolver.invoke("cubism.editor-model.model-source.update-instances", source);
                                })
                                .restored(() ->
                                        bindings(source, model).stream().noneMatch(b -> b.source() == createdHolder[0]))
                                .refresh(EnumSet.of(
                                        EditorRefreshRequirement.MODEL_INSTANCES,
                                        EditorRefreshRequirement.PART_PALETTE,
                                        EditorRefreshRequirement.CANVAS,
                                        EditorRefreshRequirement.MARK_DIRTY))
                                .build());
                        return new EditorAlias(identity, source, model, new AliasId(newIdText), createdHolder[0]);
                    }),
                    created -> new ModelObjectReference(
                            ModelObjectKind.ALIAS, created.id().value()),
                    ignored -> checkedName);
        }

        @Override
        public void remove(final Alias alias) {
            Objects.requireNonNull(alias, "alias");
            remove(alias.id());
        }

        @Override
        public void remove(final AliasId id) {
            Objects.requireNonNull(id, "id");
            EditorModelObjectLifecycleSupport.runDelete(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ALIAS,
                    new ModelObjectReference(ModelObjectKind.ALIAS, id.value()),
                    () -> EditorHostThread.dispatch("Cubism Alias remove", () -> {
                        requireWriteAuthorized();
                        modelGuard.requireCurrent(identity, model);
                        final AliasBinding target = bindings(source, model).stream()
                                .filter(b -> b.id().equals(id))
                                .findFirst()
                                .orElseThrow(() -> new NoSuchElementException("Cubism Alias is absent: " + id.value()));
                        final Object parentPart = findParentPartSource(source, target.source());
                        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
                        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, "Turboism: Delete Alias")
                                .subject(identity + ":alias:remove:" + id.value())
                                .refusalLabel("Aliases.remove")
                                .admit((edit, label) -> {
                                    final Object handler =
                                            invoke("cubism.editor-model.alias-source.handler", target.source());
                                    final Object aliasUndo = resolver.invoke(
                                            "cubism.editor-model.alias-handler.create-undo-for-all-edit",
                                            handler,
                                            label);
                                    EditorAuthoringWrite.requireUndoAccepted(
                                            resolver.invoke(
                                                    "cubism.editor-model.undo.add", edit, aliasUndo, Boolean.TRUE),
                                            "Alias remove");
                                    final Object listener = resolver.createFunctionalProxy(
                                            "cubism.editor-model.undo-listener.class", ignored -> {
                                                resolver.invoke(
                                                        "cubism.editor-model.model-source.update-instances", source);
                                                refreshPaletteAndCanvas(app);
                                                return null;
                                            });
                                    resolver.invoke("cubism.editor-model.undo.add-listener", aliasUndo, listener);
                                })
                                .mutate(() -> {
                                    if (parentPart != null) {
                                        resolver.invoke(
                                                "cubism.editor-model.part-source.remove-child",
                                                parentPart,
                                                target.source());
                                    }
                                    final Object aliasSet =
                                            invoke("cubism.editor-model.model-source.alias-source-set", source);
                                    resolver.invoke(
                                            "cubism.editor-model.alias-source-set.remove", aliasSet, target.source());
                                    resolver.invoke("cubism.editor-model.alias-source-set.update-map", aliasSet);
                                    verifyModel(source);
                                })
                                .verifyApplied(() ->
                                        bindings(source, model).stream().noneMatch(b -> b.source() == target.source()))
                                .compensate(() -> {
                                    final Object aliasSet =
                                            invoke("cubism.editor-model.model-source.alias-source-set", source);
                                    resolver.invoke(
                                            "cubism.editor-model.alias-source-set.add", aliasSet, target.source());
                                    resolver.invoke("cubism.editor-model.alias-source-set.update-map", aliasSet);
                                    if (parentPart != null) {
                                        resolver.invoke(
                                                "cubism.editor-model.part-source.add-child",
                                                parentPart,
                                                target.source(),
                                                Integer.valueOf(-1));
                                    }
                                    resolver.invoke("cubism.editor-model.model-source.update-instances", source);
                                })
                                .restored(() ->
                                        bindings(source, model).stream().anyMatch(b -> b.source() == target.source()))
                                .refresh(EnumSet.of(
                                        EditorRefreshRequirement.MODEL_INSTANCES,
                                        EditorRefreshRequirement.PART_PALETTE,
                                        EditorRefreshRequirement.CANVAS,
                                        EditorRefreshRequirement.MARK_DIRTY))
                                .build());
                        return null;
                    }));
        }

        @Override
        public Optional<String> providerVersion() {
            requireReadAuthorized();
            modelGuard.requireCurrent(identity, model);
            return Optional.ofNullable(resolver.cubismVersion());
        }
    }

    private final class EditorAlias
            implements Alias, EditorNativeObjectRef, EditorModelObjectLifecycleSupport.EditorLifecycleHandle {
        private final String identity;
        private final Object source;
        private final Object model;
        private final AliasId id;
        private final Object expectedSource;

        @Override
        public ModelObjectReference rawLifecycleReference() {
            return new ModelObjectReference(ModelObjectKind.ALIAS, id.value());
        }

        private EditorAlias(
                final String identity,
                final Object source,
                final Object model,
                final AliasId id,
                final Object expectedSource) {
            this.identity = identity;
            this.source = source;
            this.model = model;
            this.id = id;
            this.expectedSource = expectedSource;
        }

        @Override
        public Object nativeSource() {
            return current().source();
        }

        private AliasBinding current() {
            requireReadAuthorized();
            modelGuard.requireCurrent(identity, model);
            final EditorObjectReadCore.ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
            if (scope != null) {
                final AliasBinding found = scope.aliasBindingBySource(() -> bindings(source, model))
                        .get(expectedSource);
                if (found == null) {
                    throw new IllegalStateException("Cubism Alias handle is stale: " + id.value());
                }
                return found;
            }
            return bindings(source, model).stream()
                    .filter(b -> b.source() == expectedSource)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("Cubism Alias handle is stale: " + id.value()));
        }

        private Object currentForm(final AliasBinding binding) {
            if (binding.instance() != null
                    && resolver.isInstance("cubism.editor-model.alias.class", binding.instance())) {
                final Object form = resolver.invoke("cubism.editor-model.alias.current-keyform", binding.instance());
                if (form != null && resolver.isInstance("cubism.editor-model.alias-form.class", form)) {
                    return form;
                }
            }
            final Object fallback =
                    resolver.invoke("cubism.editor-model.alias-source.default-key-form", binding.source());
            if (fallback != null && resolver.isInstance("cubism.editor-model.alias-form.class", fallback)) {
                return fallback;
            }
            throw new IllegalStateException("Editor Alias has no active or default keyform.");
        }

        @Override
        public AliasId id() {
            return current().id();
        }

        @Override
        public int index() {
            return current().index();
        }

        @Override
        public String name() {
            final AliasBinding cur = current();
            final Object raw =
                    resolver.invoke("cubism.editor-model.parameter-controllable-source.local-name", cur.source());
            return raw instanceof String s && !s.isBlank() ? s : cur.id().value();
        }

        @Override
        public void setName(final String name) {
            final String checked = Objects.requireNonNull(name, "name");
            if (checked.isBlank()) {
                throw new IllegalArgumentException("Alias name must not be blank");
            }
            EditorModelObjectLifecycleSupport.runRename(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ALIAS,
                    new ModelObjectReference(ModelObjectKind.ALIAS, id.value()),
                    checked,
                    () -> EditorHostThread.dispatch("Cubism Alias name write", () -> {
                        requireWriteAuthorized();
                        final AliasBinding cur = current();
                        if (checked.equals(name())) {
                            return null;
                        }
                        final String prev = name();
                        writeAlias(
                                source,
                                cur,
                                "Turboism: Set Alias Name",
                                () -> resolver.invoke(
                                        "cubism.editor-model.parameter-controllable-source.set-local-name",
                                        cur.source(),
                                        checked),
                                () -> checked.equals(name()),
                                () -> resolver.invoke(
                                        "cubism.editor-model.parameter-controllable-source.set-local-name",
                                        cur.source(),
                                        prev),
                                () -> prev.equals(name()));
                        return null;
                    }));
        }

        @Override
        public void setId(final AliasId newId) {
            final AliasId checked = Objects.requireNonNull(newId, "id");
            EditorHostThread.dispatch("Cubism Alias ID write", () -> {
                requireWriteAuthorized();
                final AliasBinding cur = current();
                if (cur.id().equals(checked)) {
                    return null;
                }
                if (bindings(source, model).stream().anyMatch(b -> b.id().equals(checked))) {
                    throw new IllegalArgumentException("Alias ID is already present: " + checked.value());
                }
                final String prevIdText = cur.id().value();
                writeAlias(
                        source,
                        cur,
                        "Turboism: Set Alias ID",
                        () -> {
                            final Object hostId =
                                    resolver.construct("cubism.editor-model.alias-id.create", checked.value());
                            resolver.invoke("cubism.editor-model.alias-source.set-id", cur.source(), hostId);
                            verifyModel(source);
                        },
                        () -> current().id().equals(checked),
                        () -> {
                            final Object hostId = resolver.construct("cubism.editor-model.alias-id.create", prevIdText);
                            resolver.invoke("cubism.editor-model.alias-source.set-id", cur.source(), hostId);
                            verifyModel(source);
                        },
                        () -> current().id().value().equals(prevIdText));
                return null;
            });
        }

        @Override
        public Optional<PartId> parentPartId() {
            final AliasBinding cur = current();
            final Object parent = findParentPartSource(source, cur.source());
            if (parent == null) {
                return Optional.empty();
            }
            final Object hostId = resolver.invoke("cubism.editor-model.part-source.id", parent);
            return Optional.of(
                    new PartId(text(resolver.invoke("cubism.editor-model.part-id.value", hostId), "Part ID")));
        }

        @Override
        public void setParent(final Part parent, final int index) {
            EditorModelObjectLifecycleSupport.runReparent(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ALIAS,
                    new ModelObjectReference(ModelObjectKind.ALIAS, id.value()),
                    EditorModelObjectLifecycleSupport.parentRef(parent),
                    () -> EditorHostThread.dispatch("Cubism Alias reparent", () -> {
                        requireWriteAuthorized();
                        final AliasBinding cur = current();
                        final Object newParent =
                                parent == null ? null : EditorNativeSources.nativeSourceOf(parent, "Part parent");
                        final Object oldParent = findParentPartSource(source, cur.source());
                        if (oldParent == newParent) {
                            return null;
                        }
                        writeAlias(
                                source,
                                cur,
                                "Turboism: Reparent Alias",
                                () -> {
                                    if (oldParent != null) {
                                        resolver.invoke(
                                                "cubism.editor-model.part-source.remove-child",
                                                oldParent,
                                                cur.source());
                                    }
                                    if (newParent != null) {
                                        resolver.invoke(
                                                "cubism.editor-model.part-source.add-child",
                                                newParent,
                                                cur.source(),
                                                Integer.valueOf(index));
                                    }
                                },
                                () -> findParentPartSource(source, cur.source()) == newParent,
                                () -> {
                                    if (newParent != null) {
                                        resolver.invoke(
                                                "cubism.editor-model.part-source.remove-child",
                                                newParent,
                                                cur.source());
                                    }
                                    if (oldParent != null) {
                                        resolver.invoke(
                                                "cubism.editor-model.part-source.add-child",
                                                oldParent,
                                                cur.source(),
                                                Integer.valueOf(-1));
                                    }
                                },
                                () -> findParentPartSource(source, cur.source()) == oldParent);
                        return null;
                    }));
        }

        @Override
        public Optional<String> referenceObjectGuid() {
            return optionalGuid(resolver.invoke(
                    "cubism.editor-model.alias-source.reference-object-guid",
                    current().source()));
        }

        @Override
        public Optional<ModelObjectReference> referenceObject() {
            final Optional<String> refGuid = referenceObjectGuid();
            if (refGuid.isEmpty()) {
                return Optional.empty();
            }
            return resolveModelObjectByGuid(source, refGuid.orElseThrow());
        }

        @Override
        public void setReferenceObject(final ModelObjectReference target) {
            final ModelObjectReference checked = Objects.requireNonNull(target, "target");
            EditorHostThread.dispatch("Cubism Alias setReferenceObject", () -> {
                requireWriteAuthorized();
                final AliasBinding cur = current();
                if (checked.kind() == ModelObjectKind.ALIAS
                        && checked.id().equals(cur.id().value())) {
                    throw new IllegalArgumentException(
                            "Alias cannot reference itself: " + cur.id().value());
                }
                final Object nextGuidObj = resolveReferenceTargetGuid(source, checked);
                final String nextGuidText = guid(nextGuidObj);
                final String selfGuidText = guid(invoke("cubism.editor-model.art-mesh-source.guid", cur.source()));
                if (wouldFormCycle(source, selfGuidText, nextGuidText)) {
                    throw new IllegalArgumentException("Alias reference creates a circular dependency: " + checked);
                }
                final Object prevGuidObj =
                        resolver.invoke("cubism.editor-model.alias-source.reference-object-guid", cur.source());
                writeAlias(
                        source,
                        cur,
                        "Turboism: Set Alias Reference",
                        () -> {
                            resolver.invoke(
                                    "cubism.editor-model.alias-source.set-reference-object-guid",
                                    cur.source(),
                                    nextGuidObj);
                            if (Boolean.TRUE.equals(
                                    resolver.invoke("cubism.editor-model.alias-source.circulated", cur.source()))) {
                                resolver.invoke(
                                        "cubism.editor-model.alias-source.set-reference-object-guid",
                                        cur.source(),
                                        prevGuidObj);
                                throw new IllegalArgumentException(
                                        "Alias reference creates a circular dependency: " + checked);
                            }
                            verifyModel(source);
                        },
                        () -> Optional.of(nextGuidText).equals(referenceObjectGuid()),
                        () -> resolver.invoke(
                                "cubism.editor-model.alias-source.set-reference-object-guid",
                                cur.source(),
                                prevGuidObj),
                        () -> Objects.equals(optionalGuid(prevGuidObj), referenceObjectGuid()));
                return null;
            });
        }

        @Override
        public boolean circulated() {
            return Boolean.TRUE.equals(resolver.invoke(
                    "cubism.editor-model.alias-source.circulated", current().source()));
        }

        @Override
        public boolean visible() {
            return Boolean.TRUE.equals(resolver.invoke(
                    "cubism.editor-model.parameter-controllable-source.visible",
                    current().source()));
        }

        @Override
        public void setVisible(final boolean visible) {
            setBooleanProperty(
                    "cubism.editor-model.parameter-controllable-source.visible",
                    "cubism.editor-model.parameter-controllable-source.set-visible",
                    "Turboism: Set Alias Visibility",
                    visible);
        }

        @Override
        public boolean locked() {
            return Boolean.TRUE.equals(resolver.invoke(
                    "cubism.editor-model.parameter-controllable-source.locked",
                    current().source()));
        }

        @Override
        public void setLocked(final boolean locked) {
            setBooleanProperty(
                    "cubism.editor-model.parameter-controllable-source.locked",
                    "cubism.editor-model.parameter-controllable-source.set-locked",
                    "Turboism: Set Alias Lock",
                    locked);
        }

        @Override
        public boolean visibleInHierarchy() {
            return Boolean.TRUE.equals(resolver.invoke(
                    "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy",
                    current().source()));
        }

        @Override
        public boolean lockedInHierarchy() {
            return Boolean.TRUE.equals(resolver.invoke(
                    "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
                    current().source()));
        }

        @Override
        public float getOpacity() {
            return number(invoke("cubism.editor-model.alias-form.opacity", currentForm(current())));
        }

        @Override
        public void setOpacity(final float opacity) {
            if (!Float.isFinite(opacity) || opacity < 0.0f || opacity > 1.0f) {
                throw new IllegalArgumentException("opacity must be finite and between 0 and 1");
            }
            EditorHostThread.dispatch("Cubism Alias opacity write", () -> {
                requireWriteAuthorized();
                final AliasBinding cur = current();
                final Object form = currentForm(cur);
                final float before = number(invoke("cubism.editor-model.alias-form.opacity", form));
                if (Float.compare(before, opacity) == 0) {
                    return null;
                }
                writeAlias(
                        source,
                        cur,
                        "Turboism: Set Alias Opacity",
                        () -> resolver.invoke(
                                "cubism.editor-model.alias-form.set-opacity", form, Float.valueOf(opacity)),
                        () -> Float.compare(number(invoke("cubism.editor-model.alias-form.opacity", form)), opacity)
                                == 0,
                        () -> resolver.invoke(
                                "cubism.editor-model.alias-form.set-opacity", form, Float.valueOf(before)),
                        () -> Float.compare(number(invoke("cubism.editor-model.alias-form.opacity", form)), before)
                                == 0);
                return null;
            });
        }

        @Override
        public int drawOrder() {
            final Object value = invoke("cubism.editor-model.alias-form.draw-order", currentForm(current()));
            if (!(value instanceof Integer order)) {
                throw new IllegalStateException("Editor Alias draw order is not an integer.");
            }
            return order;
        }

        @Override
        public void setDrawOrder(final int drawOrder) {
            if (drawOrder < 0 || drawOrder > 1000) {
                throw new IllegalArgumentException("drawOrder must be between 0 and 1000");
            }
            EditorHostThread.dispatch("Cubism Alias drawOrder write", () -> {
                requireWriteAuthorized();
                final AliasBinding cur = current();
                final Object form = currentForm(cur);
                final int before = drawOrder();
                if (before == drawOrder) {
                    return null;
                }
                writeAlias(
                        source,
                        cur,
                        "Turboism: Set Alias Draw Order",
                        () -> resolver.invoke(
                                "cubism.editor-model.alias-form.set-draw-order", form, Integer.valueOf(drawOrder)),
                        () -> Objects.equals(
                                resolver.invoke("cubism.editor-model.alias-form.draw-order", form),
                                Integer.valueOf(drawOrder)),
                        () -> resolver.invoke(
                                "cubism.editor-model.alias-form.set-draw-order", form, Integer.valueOf(before)),
                        () -> Objects.equals(
                                resolver.invoke("cubism.editor-model.alias-form.draw-order", form),
                                Integer.valueOf(before)));
                return null;
            });
        }

        @Override
        public boolean useOffscreen() {
            return Boolean.TRUE.equals(resolver.invoke(
                    "cubism.editor-model.alias-source.use-offscreen", current().source()));
        }

        @Override
        public void setUseOffscreen(final boolean value) {
            setBooleanProperty(
                    "cubism.editor-model.alias-source.use-offscreen",
                    "cubism.editor-model.alias-source.set-use-offscreen",
                    "Turboism: Set Alias Use Offscreen",
                    value);
        }

        @Override
        public boolean invertClippingMask() {
            return Boolean.TRUE.equals(resolver.invoke(
                    "cubism.editor-model.alias-source.invert-clipping-mask",
                    current().source()));
        }

        @Override
        public void setInvertClippingMask(final boolean value) {
            setBooleanProperty(
                    "cubism.editor-model.alias-source.invert-clipping-mask",
                    "cubism.editor-model.alias-source.set-invert-clipping-mask",
                    "Turboism: Set Alias Invert Clipping Mask",
                    value);
        }

        @Override
        public List<ArtMeshId> maskIds() {
            final AliasBinding cur = current();
            final List<?> raw = list(
                    resolver.invoke("cubism.editor-model.alias-source.clip-guid-list", cur.source()),
                    "Alias clip-guid list");
            if (raw.isEmpty()) {
                return List.of();
            }
            final Map<Object, ArtMeshId> idsByGuid = artMeshIdsByGuid(identity, source, model);
            final ArrayList<ArtMeshId> result = new ArrayList<>(raw.size());
            for (final Object g : raw) {
                final ArtMeshId found = idsByGuid.get(g);
                result.add(found == null ? new ArtMeshId(String.valueOf(g)) : found);
            }
            return List.copyOf(result);
        }

        @Override
        public void setMaskIds(final List<ArtMeshId> ids) {
            final List<ArtMeshId> requested = List.copyOf(Objects.requireNonNull(ids, "ids"));
            EditorHostThread.dispatch("Cubism Alias maskIds write", () -> {
                requireWriteAuthorized();
                final AliasBinding cur = current();
                final List<Object> targetGuids = resolveArtMeshGuids(source, requested);
                final Object clipListObj =
                        resolver.invoke("cubism.editor-model.alias-source.clip-guid-list", cur.source());
                if (!(clipListObj instanceof List<?> currentList)) {
                    throw new IllegalStateException("Alias clip-guid list is unavailable.");
                }
                final List<Object> before = List.copyOf(currentList);
                writeAlias(
                        source,
                        cur,
                        "Turboism: Set Alias Clipping Masks",
                        () -> {
                            resolver.invoke("cubism.editor-model.id-list.clear", clipListObj);
                            if (!targetGuids.isEmpty()) {
                                resolver.invoke("cubism.editor-model.id-list.add-all", clipListObj, targetGuids);
                            }
                        },
                        () -> clipListObj instanceof List<?> actual && actual.equals(targetGuids),
                        () -> {
                            resolver.invoke("cubism.editor-model.id-list.clear", clipListObj);
                            if (!before.isEmpty()) {
                                resolver.invoke("cubism.editor-model.id-list.add-all", clipListObj, before);
                            }
                        },
                        () -> clipListObj instanceof List<?> actual && actual.equals(before));
                return null;
            });
        }

        @Override
        public BlendMode blendMode() {
            final Object host = resolver.invoke(
                    "cubism.editor-model.alias-source.color-composition",
                    current().source());
            return blendModeOf(host);
        }

        @Override
        public void setColorComposition(final ColorComposition composition) {
            final ColorComposition checked = Objects.requireNonNull(composition, "composition");
            EditorHostThread.dispatch("Cubism Alias colorComposition write", () -> {
                requireWriteAuthorized();
                final AliasBinding cur = current();
                final Object targetHost = resolveHostEnum(
                        "cubism.editor-model.color-composition.values", checked.name(), "ColorComposition");
                final Object prevHost =
                        resolver.invoke("cubism.editor-model.alias-source.color-composition", cur.source());
                if (prevHost == targetHost) {
                    return null;
                }
                writeAlias(
                        source,
                        cur,
                        "Turboism: Set Alias Color Composition",
                        () -> resolver.invoke(
                                "cubism.editor-model.alias-source.set-color-composition", cur.source(), targetHost),
                        () -> resolver.invoke("cubism.editor-model.alias-source.color-composition", cur.source())
                                == targetHost,
                        () -> resolver.invoke(
                                "cubism.editor-model.alias-source.set-color-composition", cur.source(), prevHost),
                        () -> resolver.invoke("cubism.editor-model.alias-source.color-composition", cur.source())
                                == prevHost);
                return null;
            });
        }

        @Override
        public AlphaComposition alphaComposition() {
            final Object host = resolver.invoke(
                    "cubism.editor-model.alias-source.alpha-composition",
                    current().source());
            return alphaCompositionOf(host);
        }

        @Override
        public void setAlphaComposition(final AlphaComposition composition) {
            final AlphaComposition checked = Objects.requireNonNull(composition, "composition");
            if (checked == AlphaComposition.UNKNOWN) {
                throw new IllegalArgumentException("alpha composition must be a concrete mode");
            }
            EditorHostThread.dispatch("Cubism Alias alphaComposition write", () -> {
                requireWriteAuthorized();
                final AliasBinding cur = current();
                final Object targetHost = resolveHostEnum(
                        "cubism.editor-model.alpha-composition.values", checked.name(), "AlphaComposition");
                final Object prevHost =
                        resolver.invoke("cubism.editor-model.alias-source.alpha-composition", cur.source());
                if (prevHost == targetHost) {
                    return null;
                }
                writeAlias(
                        source,
                        cur,
                        "Turboism: Set Alias Alpha Composition",
                        () -> resolver.invoke(
                                "cubism.editor-model.alias-source.set-alpha-composition", cur.source(), targetHost),
                        () -> resolver.invoke("cubism.editor-model.alias-source.alpha-composition", cur.source())
                                == targetHost,
                        () -> resolver.invoke(
                                "cubism.editor-model.alias-source.set-alpha-composition", cur.source(), prevHost),
                        () -> resolver.invoke("cubism.editor-model.alias-source.alpha-composition", cur.source())
                                == prevHost);
                return null;
            });
        }

        @Override
        public Color multiplyColor() {
            return readFormColor(currentForm(current()), "cubism.editor-model.alias-form.multiply-color");
        }

        @Override
        public void setMultiplyColor(final Color color) {
            writeFormColor(
                    "cubism.editor-model.alias-form.multiply-color", "Turboism: Set Alias Multiply Color", color);
        }

        @Override
        public Color screenColor() {
            return readFormColor(currentForm(current()), "cubism.editor-model.alias-form.screen-color");
        }

        @Override
        public void setScreenColor(final Color color) {
            writeFormColor("cubism.editor-model.alias-form.screen-color", "Turboism: Set Alias Screen Color", color);
        }

        @Override
        public List<ParameterBinding> getParameterBindings() {
            final AliasBinding cur = current();
            return bindingReads.parameterBindings(
                    identity, source, model, cur.source(), ParameterBindingTarget.alias(cur.id()));
        }

        @Override
        public OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
            return EditorHostThread.dispatch("Alias ordinary keyform write support", () -> {
                current();
                final boolean reviewed = EditorReviewedGeneration.admits(resolver);
                final boolean writerReady = writeAuthorized();
                return new OrdinaryKeyformWriteSupport(
                        resolver.cubismVersion(),
                        reviewed ? OrdinaryKeyformWriteSupport.Check.PRESENT : OrdinaryKeyformWriteSupport.Check.ABSENT,
                        writerReady
                                ? OrdinaryKeyformWriteSupport.Check.PRESENT
                                : OrdinaryKeyformWriteSupport.Check.ABSENT,
                        OrdinaryKeyformWriteSupport.Check.UNKNOWN,
                        authoringWriter != null
                                ? OrdinaryKeyformWriteSupport.Check.PRESENT
                                : OrdinaryKeyformWriteSupport.Check.ABSENT,
                        OrdinaryKeyformWriteSupport.Check.UNKNOWN);
            });
        }

        @Override
        public AliasAuthoringSnapshot authoringSnapshot() {
            return EditorHostThread.dispatch("Alias stored authoring snapshot", () -> {
                final AliasBinding cur = current();
                return readSnapshot(cur.id(), cur.source());
            });
        }

        @Override
        public AliasKeyform ordinaryKeyform(final List<Coordinate> coordinates) {
            final List<Coordinate> input = List.copyOf(coordinates);
            return EditorHostThread.dispatch("Alias ordinary keyform lookup", () -> {
                final AliasBinding cur = current();
                final AliasAuthoringSnapshot snap = readSnapshot(cur.id(), cur.source());
                final Selection sel = EditorKeyformSelectionSupport.select(
                        toAxisViews(snap.axes()),
                        toCellViews(snap.cells()),
                        snap.morphKeys().stream().map(MorphKey::formGuid).collect(Collectors.toSet()),
                        toCoordinateViews(input),
                        "Alias",
                        true);
                final Object nativeForm = formByGuid(cur.source(), sel.formGuid());
                return new EditorAliasKeyform(this, cur.source(), nativeForm, snap, sel);
            });
        }

        @Override
        public void setOrdinaryKeyformValues(
                final AliasAuthoringSnapshot expected, final List<AliasKeyformValues> edits) {
            Objects.requireNonNull(expected, "expected");
            final var input = List.copyOf(edits);
            if (input.size() > MAX_BATCH_TARGETS) {
                throw new IllegalArgumentException("keyform batch exceeds target budget");
            }
            EditorHostThread.dispatch("Alias ordinary stored values batch", () -> {
                requireWriteAuthorized();
                final AliasBinding cur = current();
                final AliasAuthoringSnapshot before = readSnapshot(cur.id(), cur.source());
                if (!before.equals(expected)) {
                    throw new IllegalStateException("Alias ordinary keyform expected snapshot is stale.");
                }
                if (input.isEmpty()) {
                    return null;
                }
                final var defaultGuid = EditorKeyformSelectionSupport.optionalDefaultFormGuid(
                        toAxisViews(before.axes()), toCellViews(before.cells()), true);
                final Set<String> morphFormGuids =
                        before.morphKeys().stream().map(MorphKey::formGuid).collect(Collectors.toSet());
                final List<AxisView> axisViews = toAxisViews(before.axes());
                final List<CellView> cellViews = toCellViews(before.cells());
                final var seen = new HashSet<String>();
                final var planned = new ArrayList<PlannedAliasEdit>(input.size());
                final var nextByGuid = new HashMap<String, Form>();
                for (final AliasKeyformValues edit : input) {
                    final Selection sel = EditorKeyformSelectionSupport.select(
                            axisViews, cellViews, morphFormGuids, toCoordinateViews(edit.coordinates()), "Alias", true);
                    if (!sel.formGuid().equals(edit.formGuid())) {
                        throw new IllegalArgumentException("edit formGuid does not match grid cell form");
                    }
                    if (!seen.add(sel.formGuid())) {
                        throw new IllegalArgumentException("duplicate keyform target in batch: " + sel.formGuid());
                    }
                    EditorKeyformSelectionSupport.requireNotDefaultForm(
                            defaultGuid, sel.formGuid(), ALIAS_DEFAULT_EDIT_DENIED);
                    final Object nativeForm = formByGuid(cur.source(), sel.formGuid());
                    final Form oldForm = findForm(before, sel.formGuid());
                    final Form nextForm = new Form(
                            sel.formGuid(),
                            edit.opacity().orElse(oldForm.opacity()),
                            edit.drawOrder().isPresent() ? edit.drawOrder() : oldForm.drawOrder(),
                            edit.multiplyColor().isPresent() ? edit.multiplyColor() : oldForm.multiplyColor(),
                            edit.screenColor().isPresent() ? edit.screenColor() : oldForm.screenColor());
                    if (!nextForm.equals(oldForm)) {
                        planned.add(new PlannedAliasEdit(nativeForm, oldForm, edit));
                        nextByGuid.put(sel.formGuid(), nextForm);
                    }
                }
                if (planned.isEmpty()) {
                    return null;
                }
                final AliasAuthoringSnapshot nextSnap = new AliasAuthoringSnapshot(
                        before.aliasId(),
                        before.sourceGuid(),
                        before.referenceObjectGuid(),
                        before.useOffscreen(),
                        before.axes(),
                        before.cells(),
                        before.forms().stream()
                                .map(f -> nextByGuid.getOrDefault(f.formGuid(), f))
                                .toList(),
                        before.morphKeys());
                writeAlias(
                        source,
                        cur,
                        "Turboism: Set Alias Keyform Values Batch",
                        () -> {
                            for (final PlannedAliasEdit item : planned) {
                                item.edit()
                                        .opacity()
                                        .ifPresent(v -> resolver.invoke(
                                                "cubism.editor-model.alias-form.set-opacity",
                                                item.nativeForm(),
                                                Float.valueOf(v)));
                                item.edit()
                                        .drawOrder()
                                        .ifPresent(v -> resolver.invoke(
                                                "cubism.editor-model.alias-form.set-draw-order",
                                                item.nativeForm(),
                                                Integer.valueOf(v)));
                                item.edit()
                                        .multiplyColor()
                                        .ifPresent(c -> applyColor(
                                                "cubism.editor-model.alias-form.multiply-color", item.nativeForm(), c));
                                item.edit()
                                        .screenColor()
                                        .ifPresent(c -> applyColor(
                                                "cubism.editor-model.alias-form.screen-color", item.nativeForm(), c));
                            }
                        },
                        () -> readSnapshot(cur.id(), cur.source()).equals(nextSnap),
                        () -> {
                            for (final PlannedAliasEdit item : planned) {
                                resolver.invoke(
                                        "cubism.editor-model.alias-form.set-opacity",
                                        item.nativeForm(),
                                        Float.valueOf(item.before().opacity()));
                                item.before()
                                        .drawOrder()
                                        .ifPresent(v -> resolver.invoke(
                                                "cubism.editor-model.alias-form.set-draw-order",
                                                item.nativeForm(),
                                                Integer.valueOf(v)));
                                item.before()
                                        .multiplyColor()
                                        .ifPresent(c -> applyColor(
                                                "cubism.editor-model.alias-form.multiply-color", item.nativeForm(), c));
                                item.before()
                                        .screenColor()
                                        .ifPresent(c -> applyColor(
                                                "cubism.editor-model.alias-form.screen-color", item.nativeForm(), c));
                            }
                        },
                        () -> readSnapshot(cur.id(), cur.source()).equals(before));
                return null;
            });
        }

        private void setBooleanProperty(
                final String readAlias, final String writeAlias, final String actionName, final boolean value) {
            EditorHostThread.dispatch(actionName, () -> {
                requireWriteAuthorized();
                final AliasBinding cur = current();
                final boolean before = Boolean.TRUE.equals(resolver.invoke(readAlias, cur.source()));
                if (before == value) {
                    return null;
                }
                writeAlias(
                        source,
                        cur,
                        actionName,
                        () -> resolver.invoke(writeAlias, cur.source(), Boolean.valueOf(value)),
                        () -> Boolean.TRUE.equals(resolver.invoke(readAlias, cur.source())) == value,
                        () -> resolver.invoke(writeAlias, cur.source(), Boolean.valueOf(before)),
                        () -> Boolean.TRUE.equals(resolver.invoke(readAlias, cur.source())) == before);
                return null;
            });
        }

        private void writeFormColor(final String getterAlias, final String actionName, final Color color) {
            final Color checked = Objects.requireNonNull(color, "color");
            EditorHostThread.dispatch(actionName, () -> {
                requireWriteAuthorized();
                final AliasBinding cur = current();
                final Object form = currentForm(cur);
                final Color before = readFormColor(form, getterAlias);
                if (before.equals(checked)) {
                    return null;
                }
                writeAlias(
                        source,
                        cur,
                        actionName,
                        () -> applyColor(getterAlias, form, checked),
                        () -> readFormColor(form, getterAlias).equals(checked),
                        () -> applyColor(getterAlias, form, before),
                        () -> readFormColor(form, getterAlias).equals(before));
                return null;
            });
        }
    }

    private final class EditorAliasKeyform implements AliasKeyform {
        private final EditorAlias owner;
        private final Object aliasSource;
        private final Object form;
        private final AliasAuthoringSnapshot layout;
        private final Selection selection;

        private EditorAliasKeyform(
                final EditorAlias owner,
                final Object aliasSource,
                final Object form,
                final AliasAuthoringSnapshot layout,
                final Selection selection) {
            this.owner = owner;
            this.aliasSource = aliasSource;
            this.form = form;
            this.layout = layout;
            this.selection = selection;
        }

        private AliasAuthoringSnapshot checked() {
            final AliasBinding cur = owner.current();
            if (cur.source() != aliasSource) {
                throw new IllegalStateException("Alias keyform handle is stale.");
            }
            final AliasAuthoringSnapshot current = readSnapshot(cur.id(), cur.source());
            if (!current.sourceGuid().equals(layout.sourceGuid())
                    || !current.axes().equals(layout.axes())
                    || !current.cells().equals(layout.cells())
                    || formByGuid(aliasSource, selection.formGuid()) != form) {
                throw new IllegalStateException("Alias keyform handle is stale.");
            }
            return current;
        }

        @Override
        public List<Coordinate> coordinates() {
            return EditorHostThread.dispatch("Alias keyform coordinates", () -> {
                checked();
                return toCoordinates(selection.coordinates());
            });
        }

        @Override
        public Form snapshot() {
            return EditorHostThread.dispatch("Alias keyform snapshot", () -> findForm(checked(), selection.formGuid()));
        }

        @Override
        public boolean defaultKeyform() {
            return EditorHostThread.dispatch("Alias keyform default check", () -> {
                checked();
                return EditorKeyformSelectionSupport.isDefaultForm(selection.defaultFormGuid(), selection.formGuid());
            });
        }

        @Override
        public void setOpacity(final float opacity) {
            if (!Float.isFinite(opacity) || opacity < 0.0f || opacity > 1.0f) {
                throw new IllegalArgumentException("keyform opacity must be finite and between 0 and 1");
            }
            owner.setOrdinaryKeyformValues(
                    owner.authoringSnapshot(),
                    List.of(new AliasKeyformValues(
                            toCoordinates(selection.coordinates()),
                            selection.formGuid(),
                            Optional.of(opacity),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty())));
        }

        @Override
        public void setDrawOrder(final int drawOrder) {
            if (drawOrder < 0 || drawOrder > 1000) {
                throw new IllegalArgumentException("keyform draw order must be between 0 and 1000");
            }
            owner.setOrdinaryKeyformValues(
                    owner.authoringSnapshot(),
                    List.of(new AliasKeyformValues(
                            toCoordinates(selection.coordinates()),
                            selection.formGuid(),
                            Optional.empty(),
                            Optional.of(drawOrder),
                            Optional.empty(),
                            Optional.empty())));
        }

        @Override
        public void setMultiplyColor(final Color color) {
            owner.setOrdinaryKeyformValues(
                    owner.authoringSnapshot(),
                    List.of(new AliasKeyformValues(
                            toCoordinates(selection.coordinates()),
                            selection.formGuid(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.of(Objects.requireNonNull(color, "color")),
                            Optional.empty())));
        }

        @Override
        public void setScreenColor(final Color color) {
            owner.setOrdinaryKeyformValues(
                    owner.authoringSnapshot(),
                    List.of(new AliasKeyformValues(
                            toCoordinates(selection.coordinates()),
                            selection.formGuid(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.of(Objects.requireNonNull(color, "color")))));
        }
    }

    private void writeAlias(
            final Object modelSource,
            final AliasBinding current,
            final String actionName,
            final Runnable mutation,
            final BooleanSupplier verifyApplied,
            final Runnable compensate,
            final BooleanSupplier restored) {
        EditorHostThread.requireHostThread(actionName);
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, actionName)
                .subject("alias:" + current.id().value() + ":" + actionName)
                .refusalLabel(actionName)
                .admit((edit, label) -> {
                    final Object handler = invoke("cubism.editor-model.alias-source.handler", current.source());
                    final Object aliasUndo = resolver.invoke(
                            "cubism.editor-model.alias-handler.create-undo-for-all-edit", handler, actionName);
                    EditorAuthoringWrite.requireUndoAccepted(
                            resolver.invoke("cubism.editor-model.undo.add", edit, aliasUndo, Boolean.TRUE), actionName);
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                                refreshPaletteAndCanvas(app);
                                return null;
                            });
                    resolver.invoke("cubism.editor-model.undo.add-listener", aliasUndo, listener);
                })
                .mutate(mutation)
                .verifyApplied(verifyApplied)
                .compensate(compensate)
                .restored(restored)
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.PART_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
    }

    private void refreshPaletteAndCanvas(final Object app) {
        final Object completePack = resolver.invoke("cubism.editor-model.app-controller.complete-pack", app);
        resolver.invoke("cubism.editor-model.complete-pack.update-part-palette", completePack, Boolean.TRUE);
        resolver.invoke("cubism.editor-model.complete-pack.repaint-canvas", completePack, Boolean.TRUE);
    }

    private void verifyModel(final Object modelSource) {
        resolver.invokeStatic(
                "cubism.editor-model.model-source.verify", modelSource, Boolean.TRUE, null, Integer.valueOf(2), null);
    }

    private Object resolveParentPartSource(final Object modelSource, final Optional<PartId> parentPartId) {
        if (parentPartId.isEmpty()) {
            return null;
        }
        final String targetId = parentPartId.orElseThrow().value();
        for (final Object partSource :
                list(resolver.invoke("cubism.editor-model.model-source.parts", modelSource), "parts")) {
            final Object idObj = resolver.invoke("cubism.editor-model.part-source.id", partSource);
            if (targetId.equals(resolver.invoke("cubism.editor-model.part-id.value", idObj))) {
                return partSource;
            }
        }
        throw new NoSuchElementException("Parent Part is absent: " + targetId);
    }

    private Object findParentPartSource(final Object modelSource, final Object aliasSource) {
        for (final Object partSource :
                list(resolver.invoke("cubism.editor-model.model-source.parts", modelSource), "parts")) {
            final Object aliasList = resolver.invoke("cubism.editor-model.part-source.alias-list", partSource);
            if (aliasList instanceof List<?> aliases) {
                for (final Object candidate : aliases) {
                    if (candidate == aliasSource) {
                        return partSource;
                    }
                }
            }
        }
        return null;
    }

    private Object resolveReferenceTargetGuid(final Object modelSource, final ModelObjectReference ref) {
        final String collectionAlias =
                switch (ref.kind()) {
                    case PART -> "cubism.editor-model.model-source.parts";
                    case ART_MESH -> "cubism.editor-model.model-source.all-art-meshes";
                    case WARP_DEFORMER, ROTATION_DEFORMER -> "cubism.editor-model.model-source.all-deformers";
                    case ALIAS -> "cubism.editor-model.model-source.all-aliases";
                    case GLUE, ART_PATH ->
                        throw new IllegalArgumentException("Unsupported Alias reference target kind: " + ref.kind());
                };
        for (final Object candidate : list(resolver.invoke(collectionAlias, modelSource), "reference candidates")) {
            final Object idObj = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", candidate);
            final String idText = text(resolver.invoke("cubism.editor-model.id.value", idObj), "object ID");
            if (idText.equals(ref.id())) {
                return invoke("cubism.editor-model.art-mesh-source.guid", candidate);
            }
        }
        throw new IllegalArgumentException("Alias reference target is absent from the active model: " + ref);
    }

    private Optional<ModelObjectReference> resolveModelObjectByGuid(final Object modelSource, final String targetGuid) {
        for (final var entry : List.of(
                Map.entry("cubism.editor-model.model-source.parts", ModelObjectKind.PART),
                Map.entry("cubism.editor-model.model-source.all-art-meshes", ModelObjectKind.ART_MESH),
                Map.entry("cubism.editor-model.model-source.all-aliases", ModelObjectKind.ALIAS))) {
            for (final Object candidate : list(resolver.invoke(entry.getKey(), modelSource), "objects")) {
                final String g = guid(invoke("cubism.editor-model.art-mesh-source.guid", candidate));
                if (targetGuid.equals(g)) {
                    final Object idObj =
                            resolver.invoke("cubism.editor-model.parameter-controllable-source.id", candidate);
                    return Optional.of(new ModelObjectReference(
                            entry.getValue(),
                            text(resolver.invoke("cubism.editor-model.id.value", idObj), "object ID")));
                }
            }
        }
        for (final Object deformer :
                list(resolver.invoke("cubism.editor-model.model-source.all-deformers", modelSource), "deformers")) {
            final String g = guid(invoke("cubism.editor-model.art-mesh-source.guid", deformer));
            if (targetGuid.equals(g)) {
                final Object idObj = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", deformer);
                final ModelObjectKind kind = resolver.isInstance("cubism.editor-model.warp-source.class", deformer)
                        ? ModelObjectKind.WARP_DEFORMER
                        : ModelObjectKind.ROTATION_DEFORMER;
                return Optional.of(new ModelObjectReference(
                        kind, text(resolver.invoke("cubism.editor-model.id.value", idObj), "deformer ID")));
            }
        }
        return Optional.empty();
    }

    private boolean wouldFormCycle(final Object modelSource, final String selfGuid, final String candidateTargetGuid) {
        if (selfGuid.equals(candidateTargetGuid)) {
            return true;
        }
        final Map<String, String> aliasTargets = new HashMap<>();
        for (final Object aliasSource :
                list(resolver.invoke("cubism.editor-model.model-source.all-aliases", modelSource), "aliases")) {
            final String g = guid(invoke("cubism.editor-model.art-mesh-source.guid", aliasSource));
            optionalGuid(resolver.invoke("cubism.editor-model.alias-source.reference-object-guid", aliasSource))
                    .ifPresent(target -> aliasTargets.put(g, target));
        }
        final Set<String> visited = new HashSet<>();
        visited.add(selfGuid);
        String cursor = candidateTargetGuid;
        while (cursor != null) {
            if (!visited.add(cursor)) {
                return true;
            }
            cursor = aliasTargets.get(cursor);
        }
        return false;
    }

    private String nextAliasId(final Object modelSource) {
        final Set<String> existing = new HashSet<>();
        for (final Object aliasSource :
                list(resolver.invoke("cubism.editor-model.model-source.all-aliases", modelSource), "aliases")) {
            final Object hostId = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", aliasSource);
            existing.add(text(resolver.invoke("cubism.editor-model.id.value", hostId), "Alias ID"));
        }
        int index = 1;
        while (existing.contains("Alias" + index)) {
            index++;
        }
        return "Alias" + index;
    }

    private IdentityHashMap<Object, ArtMeshId> artMeshIdsByGuid(
            final String identity, final Object modelSource, final Object model) {
        if (bindingReads != null) {
            return bindingReads.artMeshIdsByGuidObject(
                    identity, modelSource, model, () -> buildArtMeshIdsByGuid(modelSource));
        }
        return buildArtMeshIdsByGuid(modelSource);
    }

    private IdentityHashMap<Object, ArtMeshId> buildArtMeshIdsByGuid(final Object modelSource) {
        final List<?> artMeshSources =
                list(resolver.invoke("cubism.editor-model.model-source.all-art-meshes", modelSource), "ArtMeshes");
        final IdentityHashMap<Object, ArtMeshId> idsByGuid = new IdentityHashMap<>(Math.max(16, artMeshSources.size()));
        for (final Object artMeshSource : artMeshSources) {
            final Object g = resolver.invoke("cubism.editor-model.art-mesh-source.guid", artMeshSource);
            final Object idObj = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", artMeshSource);
            idsByGuid.put(g, new ArtMeshId(text(resolver.invoke("cubism.editor-model.id.value", idObj), "ArtMesh ID")));
        }
        return idsByGuid;
    }

    private List<Object> resolveArtMeshGuids(final Object modelSource, final List<ArtMeshId> requested) {
        final List<?> artMeshes =
                list(resolver.invoke("cubism.editor-model.model-source.all-art-meshes", modelSource), "ArtMeshes");
        final ArrayList<Object> guids = new ArrayList<>(requested.size());
        for (final ArtMeshId maskId : requested) {
            Object found = null;
            for (final Object artMesh : artMeshes) {
                final Object idObj = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", artMesh);
                if (maskId.value().equals(text(resolver.invoke("cubism.editor-model.id.value", idObj), "ArtMesh ID"))) {
                    found = resolver.invoke("cubism.editor-model.art-mesh-source.guid", artMesh);
                    break;
                }
            }
            if (found == null) {
                throw new IllegalArgumentException("ArtMesh is absent from the active model: " + maskId.value());
            }
            guids.add(found);
        }
        return List.copyOf(guids);
    }

    private Object resolveHostEnum(final String valuesAlias, final String enumName, final String label) {
        final Object raw = resolver.invokeStatic(valuesAlias);
        if (raw instanceof Object[] constants) {
            for (final Object constant : constants) {
                if (constant instanceof Enum<?> e && e.name().equals(enumName)) {
                    return constant;
                }
            }
        }
        throw new IllegalArgumentException("Unsupported " + label + " on this Cubism host: " + enumName);
    }

    static BlendMode blendModeOf(final Object hostColorComposition) {
        if (hostColorComposition == null) {
            return BlendMode.UNKNOWN;
        }
        final String name = hostColorComposition instanceof Enum<?> e ? e.name() : String.valueOf(hostColorComposition);
        return switch (name) {
            case "NORMAL" -> BlendMode.NORMAL;
            case "ADD" -> BlendMode.ADDITIVE;
            case "MULTIPLY" -> BlendMode.MULTIPLICATIVE;
            default -> BlendMode.ADVANCED;
        };
    }

    private static AlphaComposition alphaCompositionOf(final Object hostAlpha) {
        if (hostAlpha == null) {
            return AlphaComposition.UNKNOWN;
        }
        final String name = hostAlpha instanceof Enum<?> e ? e.name() : String.valueOf(hostAlpha);
        return switch (name) {
            case "OVER" -> AlphaComposition.OVER;
            case "ATOP" -> AlphaComposition.ATOP;
            case "OUT" -> AlphaComposition.OUT;
            case "CONJOINT" -> AlphaComposition.CONJOINT;
            case "DISJOINT" -> AlphaComposition.DISJOINT;
            default -> AlphaComposition.UNKNOWN;
        };
    }

    private Color readFormColor(final Object form, final String getterAlias) {
        final Object floatColor = invoke(getterAlias, form);
        return new Color(
                number(invoke("cubism.editor-model.float-color.red", floatColor)),
                number(invoke("cubism.editor-model.float-color.green", floatColor)),
                number(invoke("cubism.editor-model.float-color.blue", floatColor)),
                number(invoke("cubism.editor-model.float-color.alpha", floatColor)));
    }

    private Optional<Color> optionalColor(final Object floatColor) {
        if (floatColor == null) {
            return Optional.empty();
        }
        return Optional.of(new Color(
                number(invoke("cubism.editor-model.float-color.red", floatColor)),
                number(invoke("cubism.editor-model.float-color.green", floatColor)),
                number(invoke("cubism.editor-model.float-color.blue", floatColor)),
                number(invoke("cubism.editor-model.float-color.alpha", floatColor))));
    }

    private void applyColor(final String colorAlias, final Object form, final Color color) {
        EditorKeyformSelectionSupport.setNativeColor(resolver, colorAlias, form, color, ALIAS_NULL_COLOR_MESSAGE);
    }

    private Object formByGuid(final Object aliasSource, final String formGuid) {
        return EditorKeyformSelectionSupport.nativeForm(
                resolver,
                aliasSource,
                ALIAS_KEYFORMS_ALIAS,
                formGuid,
                () -> new IllegalStateException("Alias keyform is stale: " + formGuid));
    }

    private static Form findForm(final AliasAuthoringSnapshot snapshot, final String formGuid) {
        return snapshot.forms().stream()
                .filter(f -> f.formGuid().equals(formGuid))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Alias keyform is stale: " + formGuid));
    }

    private static List<AxisView> toAxisViews(final List<Axis> axes) {
        return axes.stream()
                .map(a -> new AxisView(a.parameterGuid(), a.defaultValue(), a.keys()))
                .toList();
    }

    private static List<CellView> toCellViews(final List<Cell> cells) {
        return cells.stream()
                .map(c -> new CellView(c.formGuid(), toCoordinateViews(c.coordinates())))
                .toList();
    }

    private static List<CoordinateView> toCoordinateViews(final List<Coordinate> coordinates) {
        return coordinates.stream()
                .map(c -> new CoordinateView(c.parameterGuid(), c.value()))
                .toList();
    }

    private static List<Coordinate> toCoordinates(final List<CoordinateView> coordinates) {
        return coordinates.stream()
                .map(c -> new Coordinate(c.parameterGuid(), c.value()))
                .toList();
    }

    private Object invoke(final String alias, final Object target, final Object... arguments) {
        return resolver.invoke(alias, Objects.requireNonNull(target, alias), arguments);
    }

    private String guid(final Object value) {
        return text(invoke("cubism.editor-model.guid.value", value), "GUID");
    }

    private Optional<String> optionalGuid(final Object value) {
        if (value == null) {
            return Optional.empty();
        }
        final Object raw = resolver.invoke("cubism.editor-model.guid.value", value);
        return raw instanceof String s && !s.isBlank() ? Optional.of(s) : Optional.empty();
    }

    private String formGuid(final Object value) {
        return text(invoke("cubism.editor-model.form-guid.value", value), "form GUID");
    }

    private static String text(final Object value, final String label) {
        return EditorAuthoringCoercions.requireText(value, () -> new IllegalStateException("missing " + label));
    }

    private static List<?> list(final Object value, final String label) {
        return EditorAuthoringCoercions.copyList(value, () -> new IllegalStateException(label + " is not a list"));
    }

    private static float number(final Object value) {
        return EditorAuthoringCoercions.requireFiniteFloat(
                value, () -> new IllegalStateException("stored value is not a finite float"));
    }

    record AliasBinding(AliasId id, int index, Object source, Object instance) {}

    private record PlannedAliasEdit(Object nativeForm, Form before, AliasKeyformValues edit) {}
}
