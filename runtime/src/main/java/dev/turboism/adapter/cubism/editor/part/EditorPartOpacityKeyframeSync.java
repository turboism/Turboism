package dev.turboism.adapter.cubism.editor.part;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorPartKeyformSelectorContract;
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
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/** Part keyform, binding lookup, and opacity keyframe sync helpers for {@link EditorPartOpacityAccess}. */
abstract class EditorPartOpacityKeyframeSync {

    static final String ACTION_NAME = "Turboism: Set Part Opacity";

    static final String NAME_ACTION_NAME = "Turboism: Set Part Name";

    static final String SHORT_NAME_ACTION_NAME = "Turboism: Set Part Short Name";

    static final String VISIBILITY_ACTION_NAME = "Turboism: Set Part Visibility";

    static final String LOCK_ACTION_NAME = "Turboism: Set Part Lock";

    static final String COLOR_ACTION_NAME = "Turboism: Set Part Edit Color";

    static final String SKETCH_ACTION_NAME = "Turboism: Set Part Sketch";

    static final String ORDER_ACTION_NAME = "Turboism: Set Part Default Order";

    static final String ID_ACTION_NAME = "Turboism: Set Part ID";

    static final String MASK_ACTION_NAME = "Turboism: Set Part Clipping Masks";

    static final String ALPHA_ACTION_NAME = "Turboism: Set Part Alpha Composition";

    static final String COLOR_COMPOSITION_ACTION_NAME = "Turboism: Set Part Color Composition";

    static final String MULTIPLY_COLOR_ACTION_NAME = "Turboism: Set Part Multiply Color";

    static final String SCREEN_COLOR_ACTION_NAME = "Turboism: Set Part Screen Color";

    static final String USE_OFFSCREEN_ACTION_NAME = "Turboism: Set Part Use Offscreen";

    static final String INVERT_CLIPPING_MASK_ACTION_NAME = "Turboism: Set Part Invert Clipping Mask";

    static final String ENABLE_DRAW_ORDER_GROUP_ACTION_NAME = "Turboism: Set Part Enable Draw Order Group";

    VerifiedMemberResolver resolver;

    EditorModelGuard modelGuard;

    EditorPartStructureAccess structureAccess;

    MorphTargetOwnerLookup morphTargetAccess;

    EditorObjectHierarchyEditAccess hierarchyEditAccess;

    EditorAuthoringWriter authoringWriter;

    EditorObjectBindingReadAccess bindingReads;

    volatile ModelObjectLifecycleEvents modelObjectLifecycleEvents;

    final class EditorParts implements Parts {
        private final String identity;
        private final Object source;
        private final Object model;

        EditorParts(final String identity, final Object source, final Object model) {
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
                                    EditorPartOpacityKeyframeSync.this.name(target));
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
                                        throw EditorPartOpacityReadSupport.unavailable(
                                                "Created Part is absent after the batch instance update.");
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
                    .orElseThrow(() -> EditorPartOpacityReadSupport.unavailable(
                            "Created Part is absent after the Editor instance update."));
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

    final class EditorPart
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
            return EditorPartOpacityReadSupport.partIndex(bindings(identity, source, model), value.source());
        }

        @Override
        public Optional<PartId> parentId() {
            final PartBinding value = current();
            requireTreeAuthorization();
            final List<PartBinding> parts = bindings(identity, source, model);
            final int parent = EditorPartOpacityKeyframeSync.this.parentIndex(parts, value.source());
            return parent < 0 ? Optional.empty() : Optional.of(parts.get(parent).id());
        }

        @Override
        public List<PartId> childIds() {
            final PartBinding value = current();
            requireTreeAuthorization();
            final List<PartBinding> parts = bindings(identity, source, model);
            final int index = EditorPartOpacityReadSupport.partIndex(parts, value.source());
            return parts.stream()
                    .filter(candidate ->
                            EditorPartOpacityKeyframeSync.this.parentIndex(parts, candidate.source()) == index)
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
            return EditorPartOpacityKeyframeSync.this.name(current());
        }

        @Override
        public MorphTargets morphTargets() {
            current();
            return morphTargetAccess.morphTargets(identity, source, model, expectedSource);
        }

        @Override
        public Optional<String> shortName() {
            return EditorPartOpacityKeyframeSync.this.shortName(current());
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
            if (EditorPartOpacityKeyframeSync.this.shortName(current).equals(requested)) return;
            writePartSource(
                    source,
                    current,
                    SHORT_NAME_ACTION_NAME,
                    () -> resolver.invoke(
                            "cubism.editor-model.part-source.set-local-name", current.source(), requested.orElse(null)),
                    () -> EditorPartOpacityKeyframeSync.this.shortName(current).equals(requested));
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
            return EditorPartOpacityKeyframeSync.this.editColor(current());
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
            if (EditorPartOpacityKeyframeSync.this.editColor(current).equals(requested)) return;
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
                    () -> EditorPartOpacityKeyframeSync.this.editColor(current).equals(requested));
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
            return EditorPartOpacityKeyframeSync.this.defaultOrder(current());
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
            if (EditorPartOpacityKeyframeSync.this.defaultOrder(current) == value) return;
            writePartSource(
                    source,
                    current,
                    ORDER_ACTION_NAME,
                    () -> resolver.invoke(
                            "cubism.editor-model.part-source.set-default-order",
                            current.source(),
                            Integer.valueOf(value)),
                    () -> EditorPartOpacityKeyframeSync.this.defaultOrder(current) == value);
            current();
        }

        @Override
        public void setName(final String name) {
            EditorModelObjectLifecycleSupport.runRename(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.PART,
                    new ModelObjectReference(ModelObjectKind.PART, id.value()),
                    name,
                    () -> EditorPartOpacityKeyframeSync.this.setName(
                            identity, source, model, id, expectedSource, expectedPart, name));
        }

        @Override
        public List<ArtMeshId> maskIds() {
            return EditorPartOpacityKeyframeSync.this.maskIds(identity, source, model, current());
        }

        @Override
        public void setId(final PartId newId) {
            EditorPartOpacityKeyframeSync.this.setPartId(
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
            EditorPartOpacityKeyframeSync.this.setPartMaskIds(
                    identity, source, model, id, expectedSource, expectedPart, masks);
        }

        @Override
        public AlphaComposition alphaComposition() {
            return EditorPartOpacityKeyframeSync.this.alphaComposition(current());
        }

        @Override
        public void setAlphaComposition(final AlphaComposition composition) {
            EditorPartOpacityKeyframeSync.this.setPartAlphaComposition(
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
            return EditorPartOpacityKeyframeSync.this.parentIndex(source, model, value.source());
        }

        @Override
        public void setOpacity(final float opacity) {
            EditorPartOpacityKeyframeSync.this.setOpacity(
                    identity, source, model, id, expectedSource, expectedPart, opacity);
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
        public ColorComposition colorComposition() {
            return partColorComposition(current());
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

    public record PartBinding(PartId id, Object source, Object part) {}

    void requireProjectionAuthorization() {
        if (!opacityAuthorized() && !nameAuthorized() && !treeAuthorized() && !basicSettingsReadAuthorized()) {
            throw new UnsupportedOperationException("Part access is unavailable without exact verified host evidence.");
        }
    }

    boolean partKeyformReadAuthorized() {
        return EditorReviewedGeneration.admits(resolver)
                && resolver.authorizesFeature(
                        EditorPartKeyformSelectorContract.ADAPTER_SLICE_ID,
                        EditorPartKeyformSelectorContract.CAPABILITY_ID,
                        EditorPartKeyformSelectorContract.READ_ALIASES);
    }

    boolean partKeyformWriteAuthorized() {
        return EditorReviewedGeneration.admits(resolver)
                && resolver.authorizesFeature(
                        EditorPartKeyformSelectorContract.ADAPTER_SLICE_ID,
                        EditorPartKeyformSelectorContract.CAPABILITY_ID,
                        EditorPartKeyformSelectorContract.REQUIRED_ALIASES);
    }

    abstract BlendMode partBlendMode(final PartBinding binding);

    abstract ColorComposition partColorComposition(final PartBinding binding);

    abstract void setPartColorComposition(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final ColorComposition composition);

    abstract boolean nameAuthorized();

    abstract boolean treeAuthorized();

    abstract boolean basicSettingsReadAuthorized();

    abstract List<PartBinding> bindings(final String identity, final Object source, final Object model);

    abstract PartBinding binding(final String identity, final Object source, final Object model, final PartId id);

    abstract List<PartBinding> bindings(final Object source, final Object model);

    abstract PartBinding binding(final Object source, final Object model, final PartId id);

    abstract PartId partId(final Object partSource);

    abstract float opacity(final Object part);

    abstract String name(final PartBinding binding);

    abstract Optional<String> shortName(final PartBinding binding);

    abstract boolean booleanSetting(final PartBinding binding, final String alias, final String message);

    abstract int defaultOrder(final PartBinding binding);

    abstract Optional<Color> editColor(final PartBinding binding);

    abstract void setName(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final String requestedName);

    abstract void setOpacity(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final float opacity);

    /**
     * Set part id.
     *
     * @param model the model
     * @param expectedPart the expected part
     * @param expectedSource the expected source
     * @param identity the identity
     * @param requestedId the requested id
     * @param source the source
     * @param id the id
     */
    public abstract void setPartId(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final String requestedId);

    /**
     * Set part mask ids.
     *
     * @param source the source
     * @param id the id
     * @param model the model
     * @param masks the masks
     * @param expectedPart the expected part
     * @param expectedSource the expected source
     * @param identity the identity
     */
    public abstract void setPartMaskIds(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final List<ArtMeshId> masks);

    /**
     * Set part alpha composition.
     *
     * @param expectedPart the expected part
     * @param expectedSource the expected source
     * @param identity the identity
     * @param source the source
     * @param id the id
     * @param model the model
     * @param composition the composition
     */
    public abstract void setPartAlphaComposition(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final AlphaComposition composition);

    /**
     * Mask ids.
     *
     * @param model the model
     * @param binding the binding
     * @param identity the identity
     * @param source the source
     * @return the mask ids
     */
    public abstract List<ArtMeshId> maskIds(
            final String identity, final Object source, final Object model, final PartBinding binding);

    /**
     * Binding.
     *
     * @param binding the binding
     * @return the alpha composition
     */
    public abstract AlphaComposition alphaComposition(final PartBinding binding);

    abstract boolean extendedPartBoolean(final PartBinding binding, final String alias, final String featureLabel);

    abstract void setExtendedPartBoolean(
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
            final boolean value);

    abstract Color partFormColor(final PartBinding binding, final String formColorAlias, final String featureLabel);

    abstract void setPartFormColor(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final Color color,
            final boolean multiply);

    abstract void requirePartInspector5302Authorization();

    abstract PartBinding requireCurrentPart(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart);

    abstract int parentIndex(final Object source, final Object model, final Object partSource);

    abstract int parentIndex(final List<PartBinding> parts, final Object partSource);

    abstract void requirePartSourceCurrent(final Object source, final Object model, final Object partSource);

    abstract void requireTreeAuthorization();

    abstract void requireBasicSettingsWriteAuthorization();

    abstract boolean opacityAuthorized();

    abstract EditorPartKeyformAccess.Writer partKeyformWriter(
            final Object modelSource, final java.util.function.Supplier<PartBinding> currentSupplier);

    abstract void writePartSource(
            final Object source,
            final PartBinding current,
            final String actionName,
            final Runnable mutation,
            final BooleanSupplier verifyApplied);

    abstract void writePartInspector(
            final Object source,
            final PartBinding current,
            final String actionName,
            final Runnable mutation,
            final BooleanSupplier verifyApplied);
}
