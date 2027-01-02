package dev.turboism.adapter.cubism.editor.part;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorModelObjectLifecycleSupport;
import dev.turboism.adapter.cubism.editor.object.EditorNativeObjectRef;
import dev.turboism.adapter.cubism.editor.object.EditorNativeSources;
import dev.turboism.adapter.cubism.editor.object.EditorObjectHierarchyEditAccess;
import dev.turboism.adapter.cubism.editor.object.EditorPartAuthoringReadAccess;
import dev.turboism.adapter.cubism.editor.object.EditorReviewedGeneration;
import dev.turboism.adapter.cubism.editor.part.EditorPartOpacityAccess.PartBinding;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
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

/** Part view and keyform projection collaborator for {@link EditorPartOpacityAccess}. */
final class EditorPartOpacityKeyframeSync {

    private final EditorPartOpacityContext context;
    private final EditorPartOpacityReadSupport readSupport;
    private final EditorPartOpacityWriteOps writeOps;

    EditorPartOpacityKeyframeSync(
            final EditorPartOpacityContext context,
            final EditorPartOpacityReadSupport readSupport,
            final EditorPartOpacityWriteOps writeOps) {
        this.context = Objects.requireNonNull(context, "context");
        this.readSupport = Objects.requireNonNull(readSupport, "readSupport");
        this.writeOps = Objects.requireNonNull(writeOps, "writeOps");
    }

    Parts createParts(final String identity, final Object source, final Object model) {
        return new EditorParts(identity, source, model);
    }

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
            context.modelGuard().requireCurrent(identity, model);
            return readSupport.bindings(identity, source, model).stream()
                    .map(value ->
                            (Part) new EditorPart(identity, source, model, value.id(), value.source(), value.part()))
                    .toList();
        }

        @Override
        public Part find(final PartId id) {
            context.modelGuard().requireCurrent(identity, model);
            final PartBinding value = readSupport.binding(identity, source, model, Objects.requireNonNull(id, "id"));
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
                    context.modelObjectLifecycleEvents(),
                    ModelObjectKind.PART,
                    parentRef,
                    requestedName,
                    () -> EditorHostThread.dispatch("Cubism Parts", () -> {
                        context.modelGuard().requireCurrent(identity, model);
                        final PartId created = context.structureAccess().add(identity, source, model, id, parentId);
                        final PartBinding value = readSupport.binding(source, model, created);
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
            final ModelObjectLifecycleEvents events = context.modelObjectLifecycleEvents();
            if (events != null && !events.isActiveOnCurrentThread()) {
                final EditorPartCopyMetadataResolver.CopySourceMetadata metadata =
                        EditorPartCopyMetadataResolver.resolve(
                                context.resolver(),
                                id,
                                () -> readSupport.bindings(identity, source, model),
                                context.nameAuthorized(),
                                readSupport::name,
                                context.treeAuthorized());
                parentRef = metadata.parent();
                requestedName = metadata.requestedName();
            }
            return EditorModelObjectLifecycleSupport.runCreate(
                    events,
                    ModelObjectKind.PART,
                    parentRef,
                    requestedName,
                    () -> EditorHostThread.dispatch("Cubism Parts", () -> {
                        context.modelGuard().requireCurrent(identity, model);
                        final PartId copied = context.structureAccess().copy(identity, source, model, id);
                        final PartBinding value = readSupport.binding(source, model, copied);
                        return new EditorPart(identity, source, model, value.id(), value.source(), value.part());
                    }),
                    created -> new ModelObjectReference(
                            ModelObjectKind.PART, created.id().value()),
                    Part::name);
        }

        @Override
        public void remove(final PartId id) {
            Objects.requireNonNull(id, "id");
            EditorModelObjectLifecycleSupport.runDelete(
                    context.modelObjectLifecycleEvents(),
                    ModelObjectKind.PART,
                    new ModelObjectReference(ModelObjectKind.PART, id.value()),
                    () -> EditorHostThread.dispatch("Cubism Parts", () -> {
                        context.modelGuard().requireCurrent(identity, model);
                        context.structureAccess().remove(identity, source, model, id);
                        return null;
                    }));
        }

        @Override
        public Part create(final String name, final Part parent, final int index) {
            return EditorModelObjectLifecycleSupport.runCreate(
                    context.modelObjectLifecycleEvents(),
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
                    context.modelObjectLifecycleEvents(),
                    ModelObjectKind.PART,
                    parents,
                    requestedNames,
                    () -> EditorHostThread.dispatch("Create sibling Parts", () -> {
                        context.modelGuard().requireCurrent(identity, model);
                        final Object parentSource = EditorNativeSources.nativeSourceOf(parent, "Part parent");
                        readSupport.requirePartSourceCurrent(source, model, parentSource);
                        final var created = context.hierarchyEditAccess()
                                .createPartSources(identity, source, model, checked, parentSource);
                        final var current = new IdentityHashMap<Object, PartBinding>();
                        for (var value : readSupport.bindings(source, model)) {
                            current.put(value.source(), value);
                        }
                        return created.stream()
                                .map(item -> {
                                    final PartBinding value = current.get(item.source());
                                    if (value == null) {
                                        throw EditorPartOpacityContext.unavailable(
                                                "Created Part is absent after the batch instance update.");
                                    }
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
            context.modelGuard().requireCurrent(identity, model);
            final Object parentSource = EditorNativeSources.nativeSourceOf(parent, "Part parent");
            readSupport.requirePartSourceCurrent(source, model, parentSource);
            final EditorObjectHierarchyEditAccess.CreatedSource created =
                    context.hierarchyEditAccess().createPartSource(identity, source, model, name, parentSource, index);
            return readSupport.bindings(source, model).stream()
                    .filter(value -> value.source() == created.source())
                    .findFirst()
                    .map(value ->
                            (Part) new EditorPart(identity, source, model, value.id(), value.source(), value.part()))
                    .orElseThrow(() -> EditorPartOpacityContext.unavailable(
                            "Created Part is absent after the Editor instance update."));
        }

        @Override
        public void remove(final Part part) {
            Objects.requireNonNull(part, "part");
            EditorModelObjectLifecycleSupport.runDelete(
                    context.modelObjectLifecycleEvents(),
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
            context.modelGuard().requireCurrent(identity, model);
            final Object nodeSource = EditorNativeSources.nativeSourceOf(part, "Part");
            readSupport.requirePartSourceCurrent(source, model, nodeSource);
            context.hierarchyEditAccess().remove(identity, source, model, nodeSource, "Part");
        }
    }

    final class EditorPart
            implements Part, EditorNativeObjectRef, EditorModelObjectLifecycleSupport.EditorLifecycleHandle {
        private final String identity;
        private final Object source;
        private final Object model;
        private final PartId id;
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

        @Override
        public ModelObjectReference rawLifecycleReference() {
            return new ModelObjectReference(ModelObjectKind.PART, id.value());
        }

        @Override
        public Object nativeSource() {
            return expectedSource;
        }

        private PartBinding current() {
            return readSupport.requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        }

        @Override
        public PartId id() {
            current();
            return id;
        }

        @Override
        public String guid() {
            return EditorPartReadHelpers.readPartGuid(
                    context.resolver(), current().source());
        }

        @Override
        public int index() {
            final PartBinding value = current();
            context.requireTreeAuthorization();
            return EditorPartOpacityReadSupport.partIndex(
                    readSupport.bindings(identity, source, model), value.source());
        }

        @Override
        public Optional<PartId> parentId() {
            final PartBinding value = current();
            context.requireTreeAuthorization();
            final List<PartBinding> parts = readSupport.bindings(identity, source, model);
            final int parent = readSupport.parentIndex(parts, value.source());
            return parent < 0 ? Optional.empty() : Optional.of(parts.get(parent).id());
        }

        @Override
        public List<PartId> childIds() {
            final PartBinding value = current();
            context.requireTreeAuthorization();
            final List<PartBinding> parts = readSupport.bindings(identity, source, model);
            final int index = EditorPartOpacityReadSupport.partIndex(parts, value.source());
            return parts.stream()
                    .filter(candidate -> readSupport.parentIndex(parts, candidate.source()) == index)
                    .map(PartBinding::id)
                    .toList();
        }

        @Override
        public List<String> paletteChildIds() {
            final PartBinding value = current();
            context.requireTreeAuthorization();
            try {
                final Object raw =
                        context.part(sites -> sites.partSourceChildren().invoke(value.source()));
                if (!(raw instanceof List<?> rawChildren) || rawChildren.isEmpty()) {
                    return List.of();
                }
                final List<String> ids = new ArrayList<>(rawChildren.size());
                for (final Object child : rawChildren) {
                    if (child == null) {
                        continue;
                    }
                    final String childId =
                            EditorPartReadHelpers.resolveMixedChildId(context.resolver(), child, readSupport::partId);
                    if (childId != null && !childId.isEmpty()) {
                        ids.add(childId);
                    }
                }
                return List.copyOf(ids);
            } catch (final RuntimeException ignored) {
                return List.of();
            }
        }

        @Override
        public String name() {
            return readSupport.name(current());
        }

        @Override
        public MorphTargets morphTargets() {
            current();
            return context.morphTargetAccess().morphTargets(identity, source, model, expectedSource);
        }

        @Override
        public Optional<String> shortName() {
            return readSupport.shortName(current());
        }

        @Override
        public void setShortName(final Optional<String> value) {
            EditorHostThread.dispatch("Cubism Part write", () -> {
                setShortNameOnEdt(value);
                return null;
            });
        }

        private void setShortNameOnEdt(final Optional<String> value) {
            context.requireBasicSettingsWriteAuthorization();
            final Optional<String> requested = Objects.requireNonNull(value, "value");
            if (requested.filter(String::isBlank).isPresent()) {
                throw new IllegalArgumentException("short name must not be blank");
            }
            final PartBinding current = current();
            if (readSupport.shortName(current).equals(requested)) {
                return;
            }
            writeOps.writePartSource(
                    source,
                    current,
                    EditorPartOpacityContext.SHORT_NAME_ACTION_NAME,
                    () -> context.part(
                            sites -> sites.partSourceSetLocalName().invoke(current.source(), requested.orElse(null))),
                    () -> readSupport.shortName(current).equals(requested));
            current();
        }

        @Override
        public boolean visible() {
            return readSupport.booleanSetting(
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
            context.requireBasicSettingsWriteAuthorization();
            final PartBinding current = current();
            if (visible() == value) {
                return;
            }
            writeOps.writePartSource(
                    source,
                    current,
                    EditorPartOpacityContext.VISIBILITY_ACTION_NAME,
                    () -> context.part(sites -> sites.parameterControllableSourceSetVisible()
                            .invoke(current.source(), Boolean.valueOf(value))),
                    () -> readSupport.booleanSetting(
                                    current,
                                    "cubism.editor-model.parameter-controllable-source.visible",
                                    "Editor Part visibility is invalid.")
                            == value);
            current();
        }

        @Override
        public boolean visibleInHierarchy() {
            return readSupport.booleanSetting(
                    current(),
                    "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy",
                    "Editor Part effective visibility is invalid.");
        }

        @Override
        public boolean locked() {
            return readSupport.booleanSetting(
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
            context.requireBasicSettingsWriteAuthorization();
            final PartBinding current = current();
            if (locked() == value) {
                return;
            }
            writeOps.writePartSource(
                    source,
                    current,
                    EditorPartOpacityContext.LOCK_ACTION_NAME,
                    () -> context.part(sites -> sites.parameterControllableSourceSetLocked()
                            .invoke(current.source(), Boolean.valueOf(value))),
                    () -> readSupport.booleanSetting(
                                    current,
                                    "cubism.editor-model.parameter-controllable-source.locked",
                                    "Editor Part lock state is invalid.")
                            == value);
            current();
        }

        @Override
        public boolean lockedInHierarchy() {
            return readSupport.booleanSetting(
                    current(),
                    "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
                    "Editor Part effective lock state is invalid.");
        }

        @Override
        public Optional<Color> editColor() {
            return readSupport.editColor(current());
        }

        @Override
        public void setEditColor(final Optional<Color> value) {
            EditorHostThread.dispatch("Cubism Part write", () -> {
                setEditColorOnEdt(value);
                return null;
            });
        }

        private void setEditColorOnEdt(final Optional<Color> value) {
            context.requireBasicSettingsWriteAuthorization();
            final Optional<Color> requested = Objects.requireNonNull(value, "value");
            final PartBinding current = current();
            if (readSupport.editColor(current).equals(requested)) {
                return;
            }
            final Object hostColor = requested
                    .map(color -> context.part(sites -> sites.colorCreate()
                            .construct(
                                    Float.valueOf(color.red()),
                                    Float.valueOf(color.green()),
                                    Float.valueOf(color.blue()),
                                    Float.valueOf(color.alpha()))))
                    .orElse(null);
            writeOps.writePartSource(
                    source,
                    current,
                    EditorPartOpacityContext.COLOR_ACTION_NAME,
                    () -> context.part(sites -> sites.partSourceSetEditColor().invoke(current.source(), hostColor)),
                    () -> readSupport.editColor(current).equals(requested));
            current();
        }

        @Override
        public boolean sketch() {
            return readSupport.booleanSetting(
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
            context.requireBasicSettingsWriteAuthorization();
            final PartBinding current = current();
            if (sketch() == value) {
                return;
            }
            writeOps.writePartSource(
                    source,
                    current,
                    EditorPartOpacityContext.SKETCH_ACTION_NAME,
                    () -> context.part(
                            sites -> sites.partSourceSetSketch().invoke(current.source(), Boolean.valueOf(value))),
                    () -> readSupport.booleanSetting(
                                    current,
                                    "cubism.editor-model.part-source.sketch",
                                    "Editor Part sketch state is invalid.")
                            == value);
            current();
        }

        @Override
        public int defaultOrder() {
            return readSupport.defaultOrder(current());
        }

        @Override
        public void setDefaultOrder(final int value) {
            EditorHostThread.dispatch("Cubism Part write", () -> {
                setDefaultOrderOnEdt(value);
                return null;
            });
        }

        private void setDefaultOrderOnEdt(final int value) {
            context.requireBasicSettingsWriteAuthorization();
            final PartBinding current = current();
            if (readSupport.defaultOrder(current) == value) {
                return;
            }
            writeOps.writePartSource(
                    source,
                    current,
                    EditorPartOpacityContext.ORDER_ACTION_NAME,
                    () -> context.part(sites ->
                            sites.partSourceSetDefaultOrder().invoke(current.source(), Integer.valueOf(value))),
                    () -> readSupport.defaultOrder(current) == value);
            current();
        }

        @Override
        public void setName(final String name) {
            EditorModelObjectLifecycleSupport.runRename(
                    context.modelObjectLifecycleEvents(),
                    ModelObjectKind.PART,
                    new ModelObjectReference(ModelObjectKind.PART, id.value()),
                    name,
                    () -> writeOps.setName(identity, source, model, id, expectedSource, expectedPart, name));
        }

        @Override
        public List<ArtMeshId> maskIds() {
            return readSupport.maskIds(identity, source, model, current());
        }

        @Override
        public void setId(final PartId newId) {
            final PartId checked = Objects.requireNonNull(newId, "id");
            EditorModelObjectLifecycleSupport.runSetId(
                    context.modelObjectLifecycleEvents(),
                    ModelObjectKind.PART,
                    new ModelObjectReference(ModelObjectKind.PART, id.value()),
                    checked.value(),
                    () -> writeOps.setPartId(
                            identity, source, model, id, expectedSource, expectedPart, checked.value()));
        }

        @Override
        public void setMaskIds(final List<ArtMeshId> masks) {
            writeOps.setPartMaskIds(identity, source, model, id, expectedSource, expectedPart, masks);
        }

        @Override
        public AlphaComposition alphaComposition() {
            return readSupport.alphaComposition(current());
        }

        @Override
        public void setAlphaComposition(final AlphaComposition composition) {
            writeOps.setPartAlphaComposition(identity, source, model, id, expectedSource, expectedPart, composition);
        }

        @Override
        public void setParent(final Part parent, final int index) {
            EditorModelObjectLifecycleSupport.runReparent(
                    context.modelObjectLifecycleEvents(),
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
            readSupport.requirePartSourceCurrent(source, model, parentSource);
            context.hierarchyEditAccess()
                    .setParent(identity, source, model, expectedSource, parentSource, false, index, "Part");
            current();
        }

        @Override
        public float getOpacity() {
            return readSupport.opacity(current().part());
        }

        @Override
        public int parentIndex() {
            final PartBinding value = current();
            context.requireTreeAuthorization();
            return readSupport.parentIndex(source, model, value.source());
        }

        @Override
        public void setOpacity(final float opacity) {
            writeOps.setOpacity(identity, source, model, id, expectedSource, expectedPart, opacity);
        }

        @Override
        public boolean useOffscreen() {
            return readSupport.extendedPartBoolean(
                    current(), "cubism.editor-model.part-source.use-offscreen", "Part offscreen drawing");
        }

        @Override
        public void setUseOffscreen(final boolean value) {
            writeOps.setExtendedPartBoolean(
                    identity,
                    source,
                    model,
                    id,
                    expectedSource,
                    expectedPart,
                    "cubism.editor-model.part-source.use-offscreen",
                    "cubism.editor-model.part-source.set-use-offscreen",
                    EditorPartOpacityContext.USE_OFFSCREEN_ACTION_NAME,
                    "Part offscreen drawing",
                    value);
        }

        @Override
        public boolean invertClippingMask() {
            return readSupport.extendedPartBoolean(
                    current(), "cubism.editor-model.part-source.invert-clipping-mask", "Part invert clipping mask");
        }

        @Override
        public void setInvertClippingMask(final boolean value) {
            writeOps.setExtendedPartBoolean(
                    identity,
                    source,
                    model,
                    id,
                    expectedSource,
                    expectedPart,
                    "cubism.editor-model.part-source.invert-clipping-mask",
                    "cubism.editor-model.part-source.set-invert-clipping-mask",
                    EditorPartOpacityContext.INVERT_CLIPPING_MASK_ACTION_NAME,
                    "Part invert clipping mask",
                    value);
        }

        @Override
        public boolean enableDrawOrderGroup() {
            return readSupport.booleanSetting(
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
            context.requireBasicSettingsWriteAuthorization();
            final PartBinding current = current();
            if (enableDrawOrderGroup() == value) {
                return;
            }
            writeOps.writePartSource(
                    source,
                    current,
                    EditorPartOpacityContext.ENABLE_DRAW_ORDER_GROUP_ACTION_NAME,
                    () -> context.part(sites ->
                            sites.partSourceSetEnableDrawOrderGroup().invoke(current.source(), Boolean.valueOf(value))),
                    () -> readSupport.booleanSetting(
                                    current,
                                    "cubism.editor-model.part-source.enable-draw-order-group",
                                    "Editor Part draw-order group state is invalid.")
                            == value);
            current();
        }

        @Override
        public Color multiplyColor() {
            return readSupport.partFormColor(
                    current(), "cubism.editor-model.part-form.multiply-color", "Part multiply color");
        }

        @Override
        public void setMultiplyColor(final Color color) {
            writeOps.setPartFormColor(identity, source, model, id, expectedSource, expectedPart, color, true);
        }

        @Override
        public Color screenColor() {
            return readSupport.partFormColor(
                    current(), "cubism.editor-model.part-form.screen-color", "Part screen color");
        }

        @Override
        public void setScreenColor(final Color color) {
            writeOps.setPartFormColor(identity, source, model, id, expectedSource, expectedPart, color, false);
        }

        @Override
        public BlendMode blendMode() {
            return readSupport.partBlendMode(current());
        }

        @Override
        public ColorComposition colorComposition() {
            return readSupport.partColorComposition(current());
        }

        @Override
        public void setColorComposition(final ColorComposition composition) {
            writeOps.setPartColorComposition(identity, source, model, id, expectedSource, expectedPart, composition);
        }

        @Override
        public List<ParameterBinding> getParameterBindings() {
            final PartBinding current = current();
            if (!context.partKeyformReadAuthorized()) {
                throw new UnsupportedOperationException(
                        "Part parameter bindings require Cubism 5.3+ verified host evidence.");
            }
            if (context.bindingReads() == null) {
                throw new UnsupportedOperationException("Part parameter binding read access is unavailable.");
            }
            return context.bindingReads()
                    .parameterBindings(
                            identity, source, model, current.source(), ParameterBindingTarget.part(current.id()));
        }

        @Override
        public OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
            current();
            final boolean reviewed = EditorReviewedGeneration.admits(context.resolver());
            final boolean writerReady = context.partKeyformWriteAuthorized();
            return new OrdinaryKeyformWriteSupport(
                    context.resolver().cubismVersion(),
                    reviewed ? OrdinaryKeyformWriteSupport.Check.PRESENT : OrdinaryKeyformWriteSupport.Check.ABSENT,
                    writerReady ? OrdinaryKeyformWriteSupport.Check.PRESENT : OrdinaryKeyformWriteSupport.Check.ABSENT,
                    OrdinaryKeyformWriteSupport.Check.UNKNOWN,
                    context.authoringWriter() != null
                            ? OrdinaryKeyformWriteSupport.Check.PRESENT
                            : OrdinaryKeyformWriteSupport.Check.ABSENT,
                    OrdinaryKeyformWriteSupport.Check.UNKNOWN);
        }

        @Override
        public PartAuthoringSnapshot authoringSnapshot() {
            return EditorHostThread.dispatch("Part authoring snapshot read", () -> {
                final PartBinding current = current();
                if (!context.partKeyformReadAuthorized()) {
                    throw new UnsupportedOperationException(
                            "Part authoring snapshots require Cubism 5.3+ verified host evidence.");
                }
                return new EditorPartAuthoringReadAccess(context.resolver()).read(current.id(), current.source());
            });
        }

        @Override
        public PartKeyform ordinaryKeyform(final List<PartAuthoringSnapshot.Coordinate> coordinates) {
            return EditorPartKeyformAccess.open(
                    context.resolver(),
                    id,
                    () -> current().source(),
                    coordinates,
                    writeOps.partKeyformWriter(source, () -> current()));
        }

        @Override
        public void setOrdinaryKeyformValues(
                final PartAuthoringSnapshot expected, final List<PartKeyformValues> edits) {
            EditorPartKeyformAccess.writeValues(
                    context.resolver(),
                    id,
                    () -> current().source(),
                    expected,
                    edits,
                    writeOps.partKeyformWriter(source, () -> current()));
        }
    }
}
