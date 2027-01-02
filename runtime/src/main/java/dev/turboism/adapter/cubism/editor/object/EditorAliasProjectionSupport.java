package dev.turboism.adapter.cubism.editor.object;

import static dev.turboism.sdk.cubism.modeling.AliasLifecycleEvent.Operation.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.AxisView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.CellView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.Selection;
import dev.turboism.adapter.cubism.editor.object.composition.EditorCompositionCodec;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.model.AliasLifecycleEvents;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot.Form;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot.MorphKey;
import dev.turboism.sdk.cubism.modeling.AliasLifecycleEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** Alias read snapshot and projection helpers for {@link EditorAliasAccess}. */
abstract class EditorAliasProjectionSupport {

    static final String ALIAS_KEYFORMS_ALIAS = "cubism.editor-model.alias-source.keyforms";
    static final String ALIAS_NULL_COLOR_MESSAGE = "Alias form color object is unavailable.";
    static final String ALIAS_DEFAULT_EDIT_DENIED = "default ordinary Alias keyform cannot be modified directly";
    static final int MAX_BATCH_TARGETS = 4096;

    VerifiedMemberResolver resolver;
    volatile GeneratedEditorObjectCallSites callSites;
    boolean ownsCallSites = true;

    GeneratedEditorObjectCallSites handles() {
        GeneratedEditorObjectCallSites current = callSites;
        if (current != null && !current.isClosed()) {
            return current;
        }
        synchronized (this) {
            current = callSites;
            if (current == null || current.isClosed()) {
                current = GeneratedEditorObjectCallSites.bind(resolver);
                callSites = current;
                ownsCallSites = true;
            }
            return current;
        }
    }

    void closeCallSites() {
        final GeneratedEditorObjectCallSites current = callSites;
        callSites = null;
        if (ownsCallSites && current != null) {
            current.close();
        }
    }

    EditorModelGuard modelGuard;
    EditorObjectBindingReadAccess bindingReads;
    EditorAuthoringWriter authoringWriter;
    volatile ModelObjectLifecycleEvents modelObjectLifecycleEvents;
    volatile AliasLifecycleEvents aliasLifecycleEvents = new AliasLifecycleEvents();

    final class EditorAlias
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

        EditorAlias(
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

        AliasBinding current() {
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
            if (binding.instance() != null && handles().aliasClass().isInstance(binding.instance())) {
                final Object form = handles().aliasCurrentKeyform().invoke(binding.instance());
                if (form != null && handles().aliasFormClass().isInstance(form)) {
                    return form;
                }
            }
            final Object fallback = handles().aliasSourceDefaultKeyForm().invoke(binding.source());
            if (fallback != null && handles().aliasFormClass().isInstance(fallback)) {
                return fallback;
            }
            throw new IllegalStateException("Editor Alias has no active or default keyform.");
        }

        @Override
        public AliasId id() {
            return current().id();
        }

        @Override
        public String guid() {
            final AliasBinding cur = current();
            return EditorAliasProjectionSupport.this.guid(
                    invoke("cubism.editor-model.art-mesh-source.guid", cur.source()));
        }

        @Override
        public int index() {
            return current().index();
        }

        @Override
        public String name() {
            final AliasBinding cur = current();
            final Object raw = handles().parameterControllableSourceLocalName().invoke(cur.source());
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
                                () -> handles()
                                        .parameterControllableSourceSetLocalName()
                                        .invoke(cur.source(), checked),
                                () -> checked.equals(name()),
                                () -> handles()
                                        .parameterControllableSourceSetLocalName()
                                        .invoke(cur.source(), prev),
                                () -> prev.equals(name()));
                        return null;
                    }));
        }

        @Override
        public void setId(final AliasId newId) {
            final AliasId checked = Objects.requireNonNull(newId, "id");
            EditorModelObjectLifecycleSupport.runSetId(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ALIAS,
                    new ModelObjectReference(ModelObjectKind.ALIAS, id.value()),
                    checked.value(),
                    () -> EditorHostThread.dispatch("Cubism Alias ID write", () -> {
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
                                () -> applyHostId(cur, checked.value()),
                                () -> current().id().equals(checked),
                                () -> applyHostId(cur, prevIdText),
                                () -> current().id().value().equals(prevIdText));
                        return null;
                    }));
        }

        private void applyHostId(final AliasBinding cur, final String idText) {
            final Object hostId = handles().newAliasIdCreate().construct(idText);
            handles().aliasSourceSetId().invoke(cur.source(), hostId);
            verifyModel(source);
        }

        @Override
        public Optional<PartId> parentPartId() {
            final AliasBinding cur = current();
            final Object parent = findParentPartSource(source, cur.source());
            if (parent == null) {
                return Optional.empty();
            }
            final Object hostId = handles().partSourceId().invoke(parent);
            return Optional.of(new PartId(text(handles().partIdValue().invoke(hostId), "Part ID")));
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
                                        handles().partSourceRemoveChild().invoke(oldParent, cur.source());
                                    }
                                    if (newParent != null) {
                                        handles()
                                                .partSourceAddChild()
                                                .invoke(newParent, cur.source(), Integer.valueOf(index));
                                    }
                                },
                                () -> findParentPartSource(source, cur.source()) == newParent,
                                () -> {
                                    if (newParent != null) {
                                        handles().partSourceRemoveChild().invoke(newParent, cur.source());
                                    }
                                    if (oldParent != null) {
                                        handles()
                                                .partSourceAddChild()
                                                .invoke(oldParent, cur.source(), Integer.valueOf(-1));
                                    }
                                },
                                () -> findParentPartSource(source, cur.source()) == oldParent);
                        return null;
                    }));
        }

        @Override
        public Optional<String> referenceObjectGuid() {
            return optionalGuid(
                    handles().aliasSourceReferenceObjectGuid().invoke(current().source()));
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
            guarded(
                    AliasLifecycleEvent.Operation.SET_REFERENCE_OBJECT,
                    () -> EditorHostThread.dispatch("Cubism Alias setReferenceObject", () -> {
                        requireWriteAuthorized();
                        final AliasBinding cur = current();
                        if (checked.kind() == ModelObjectKind.ALIAS
                                && checked.id().equals(cur.id().value())) {
                            throw new IllegalArgumentException(
                                    "Alias cannot reference itself: " + cur.id().value());
                        }
                        final Object nextGuidObj = resolveReferenceTargetGuid(source, checked);
                        final String nextGuidText = EditorAliasProjectionSupport.this.guid(nextGuidObj);
                        final String selfGuidText = EditorAliasProjectionSupport.this.guid(
                                invoke("cubism.editor-model.art-mesh-source.guid", cur.source()));
                        if (wouldFormCycle(source, selfGuidText, nextGuidText)) {
                            throw new IllegalArgumentException(
                                    "Alias reference creates a circular dependency: " + checked);
                        }
                        final Object prevGuidObj =
                                handles().aliasSourceReferenceObjectGuid().invoke(cur.source());
                        writeAlias(
                                source,
                                cur,
                                "Turboism: Set Alias Reference",
                                () -> {
                                    handles()
                                            .aliasSourceSetReferenceObjectGuid()
                                            .invoke(cur.source(), nextGuidObj);
                                    if (Boolean.TRUE.equals(
                                            handles().aliasSourceCirculated().invoke(cur.source()))) {
                                        handles()
                                                .aliasSourceSetReferenceObjectGuid()
                                                .invoke(cur.source(), prevGuidObj);
                                        throw new IllegalArgumentException(
                                                "Alias reference creates a circular dependency: " + checked);
                                    }
                                    verifyModel(source);
                                },
                                () -> Optional.of(nextGuidText).equals(referenceObjectGuid()),
                                () -> handles()
                                        .aliasSourceSetReferenceObjectGuid()
                                        .invoke(cur.source(), prevGuidObj),
                                () -> Objects.equals(optionalGuid(prevGuidObj), referenceObjectGuid()));
                        return null;
                    }));
        }

        @Override
        public boolean circulated() {
            return Boolean.TRUE.equals(
                    handles().aliasSourceCirculated().invoke(current().source()));
        }

        @Override
        public boolean visible() {
            return Boolean.TRUE.equals(handles()
                    .parameterControllableSourceVisible()
                    .invoke(current().source()));
        }

        @Override
        public void setVisible(final boolean visible) {
            setBooleanProperty(
                    SET_VISIBLE,
                    handles().parameterControllableSourceVisible(),
                    handles().parameterControllableSourceSetVisible(),
                    "Turboism: Set Alias Visibility",
                    visible);
        }

        @Override
        public boolean locked() {
            return Boolean.TRUE.equals(handles()
                    .parameterControllableSourceLocked()
                    .invoke(current().source()));
        }

        @Override
        public void setLocked(final boolean locked) {
            setBooleanProperty(
                    SET_LOCKED,
                    handles().parameterControllableSourceLocked(),
                    handles().parameterControllableSourceSetLocked(),
                    "Turboism: Set Alias Lock",
                    locked);
        }

        @Override
        public boolean visibleInHierarchy() {
            return Boolean.TRUE.equals(handles()
                    .parameterControllableSourceVisibleInHierarchy()
                    .invoke(current().source()));
        }

        @Override
        public boolean lockedInHierarchy() {
            return Boolean.TRUE.equals(handles()
                    .parameterControllableSourceLockedInHierarchy()
                    .invoke(current().source()));
        }

        @Override
        public float getOpacity() {
            return formOpacity(currentForm(current()));
        }

        private float formOpacity(final Object form) {
            return number(invoke("cubism.editor-model.alias-form.opacity", form));
        }

        @Override
        public void setOpacity(final float opacity) {
            if (!Float.isFinite(opacity) || opacity < 0.0f || opacity > 1.0f) {
                throw new IllegalArgumentException("opacity must be finite and between 0 and 1");
            }
            guarded(
                    SET_OPACITY,
                    () -> EditorHostThread.dispatch("Cubism Alias opacity write", () -> {
                        requireWriteAuthorized();
                        final AliasBinding cur = current();
                        final Object form = currentForm(cur);
                        final float before = formOpacity(form);
                        if (Float.compare(before, opacity) == 0) {
                            return null;
                        }
                        writeAlias(
                                source,
                                cur,
                                "Turboism: Set Alias Opacity",
                                () -> handles().aliasFormSetOpacity().invoke(form, Float.valueOf(opacity)),
                                () -> Float.compare(formOpacity(form), opacity) == 0,
                                () -> handles().aliasFormSetOpacity().invoke(form, Float.valueOf(before)),
                                () -> Float.compare(formOpacity(form), before) == 0);
                        return null;
                    }));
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
            guarded(
                    SET_DRAW_ORDER,
                    () -> EditorHostThread.dispatch("Cubism Alias drawOrder write", () -> {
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
                                () -> handles().aliasFormSetDrawOrder().invoke(form, Integer.valueOf(drawOrder)),
                                () -> Objects.equals(
                                        handles().aliasFormDrawOrder().invoke(form), Integer.valueOf(drawOrder)),
                                () -> handles().aliasFormSetDrawOrder().invoke(form, Integer.valueOf(before)),
                                () -> Objects.equals(
                                        handles().aliasFormDrawOrder().invoke(form), Integer.valueOf(before)));
                        return null;
                    }));
        }

        @Override
        public boolean useOffscreen() {
            return Boolean.TRUE.equals(
                    handles().aliasSourceUseOffscreen().invoke(current().source()));
        }

        @Override
        public void setUseOffscreen(final boolean value) {
            setBooleanProperty(
                    SET_USE_OFFSCREEN,
                    handles().aliasSourceUseOffscreen(),
                    handles().aliasSourceSetUseOffscreen(),
                    "Turboism: Set Alias Use Offscreen",
                    value);
        }

        @Override
        public boolean invertClippingMask() {
            return Boolean.TRUE.equals(
                    handles().aliasSourceInvertClippingMask().invoke(current().source()));
        }

        @Override
        public void setInvertClippingMask(final boolean value) {
            setBooleanProperty(
                    SET_INVERT_CLIPPING_MASK,
                    handles().aliasSourceInvertClippingMask(),
                    handles().aliasSourceSetInvertClippingMask(),
                    "Turboism: Set Alias Invert Clipping Mask",
                    value);
        }

        @Override
        public List<ArtMeshId> maskIds() {
            final AliasBinding cur = current();
            final List<?> raw = list(handles().aliasSourceClipGuidList().invoke(cur.source()), "Alias clip-guid list");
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
            guarded(
                    AliasLifecycleEvent.Operation.SET_MASK_IDS,
                    () -> EditorHostThread.dispatch("Cubism Alias maskIds write", () -> {
                        requireWriteAuthorized();
                        final AliasBinding cur = current();
                        final List<Object> targetGuids = resolveArtMeshGuids(source, requested);
                        final Object clipListObj =
                                handles().aliasSourceClipGuidList().invoke(cur.source());
                        if (!(clipListObj instanceof List<?> currentList)) {
                            throw new IllegalStateException("Alias clip-guid list is unavailable.");
                        }
                        final List<Object> before = List.copyOf(currentList);
                        writeAlias(
                                source,
                                cur,
                                "Turboism: Set Alias Clipping Masks",
                                () -> replaceClipList(clipListObj, targetGuids),
                                () -> clipListObj instanceof List<?> actual && actual.equals(targetGuids),
                                () -> replaceClipList(clipListObj, before),
                                () -> clipListObj instanceof List<?> actual && actual.equals(before));
                        return null;
                    }));
        }

        private void replaceClipList(final Object clipListObj, final List<Object> guids) {
            handles().idListClear().invoke(clipListObj);
            if (!guids.isEmpty()) {
                handles().idListAddAll().invoke(clipListObj, guids);
            }
        }

        @Override
        public BlendMode blendMode() {
            return EditorCompositionCodec.toBlendMode(colorComposition());
        }

        @Override
        public ColorComposition colorComposition() {
            final Object host =
                    handles().aliasSourceColorComposition().invoke(current().source());
            return EditorAliasAccess.colorCompositionOf(host);
        }

        @Override
        public void setColorComposition(final ColorComposition composition) {
            final ColorComposition checked = EditorCompositionCodec.requireWritableColorComposition(composition);
            setEnumProperty(
                    SET_COLOR_COMPOSITION,
                    "Cubism Alias colorComposition write",
                    "cubism.editor-model.color-composition.values",
                    checked.name(),
                    "ColorComposition",
                    () -> handles().aliasSourceColorComposition(),
                    () -> handles().aliasSourceSetColorComposition(),
                    "Turboism: Set Alias Color Composition");
        }

        @Override
        public AlphaComposition alphaComposition() {
            final Object host =
                    handles().aliasSourceAlphaComposition().invoke(current().source());
            return EditorAliasAccess.alphaCompositionOf(host);
        }

        @Override
        public void setAlphaComposition(final AlphaComposition composition) {
            final AlphaComposition checked = EditorCompositionCodec.requireWritableAlphaComposition(composition);
            setEnumProperty(
                    SET_ALPHA_COMPOSITION,
                    "Cubism Alias alphaComposition write",
                    "cubism.editor-model.alpha-composition.values",
                    checked.name(),
                    "AlphaComposition",
                    () -> handles().aliasSourceAlphaComposition(),
                    () -> handles().aliasSourceSetAlphaComposition(),
                    "Turboism: Set Alias Alpha Composition");
        }

        private void setEnumProperty(
                final AliasLifecycleEvent.Operation op,
                final String dispatchName,
                final String valuesAlias,
                final String enumName,
                final String label,
                final Supplier<VerifiedMethodCallSite> readSite,
                final Supplier<VerifiedMethodCallSite> writeSite,
                final String actionName) {
            guarded(
                    op,
                    () -> EditorHostThread.dispatch(dispatchName, () -> {
                        requireWriteAuthorized();
                        final AliasBinding cur = current();
                        final Object targetHost = resolveHostEnum(valuesAlias, enumName, label);
                        final VerifiedMethodCallSite getter = readSite.get();
                        final VerifiedMethodCallSite setter = writeSite.get();
                        final Object prevHost = getter.invoke(cur.source());
                        if (prevHost == targetHost) {
                            return null;
                        }
                        writeAlias(
                                source,
                                cur,
                                actionName,
                                () -> setter.invoke(cur.source(), targetHost),
                                () -> getter.invoke(cur.source()) == targetHost,
                                () -> setter.invoke(cur.source(), prevHost),
                                () -> getter.invoke(cur.source()) == prevHost);
                        return null;
                    }));
        }

        @Override
        public Color multiplyColor() {
            return readFormColor(currentForm(current()), "cubism.editor-model.alias-form.multiply-color");
        }

        @Override
        public void setMultiplyColor(final Color color) {
            writeFormColor(
                    SET_MULTIPLY_COLOR,
                    "cubism.editor-model.alias-form.multiply-color",
                    "Turboism: Set Alias Multiply Color",
                    color);
        }

        @Override
        public Color screenColor() {
            return readFormColor(currentForm(current()), "cubism.editor-model.alias-form.screen-color");
        }

        @Override
        public void setScreenColor(final Color color) {
            writeFormColor(
                    SET_SCREEN_COLOR,
                    "cubism.editor-model.alias-form.screen-color",
                    "Turboism: Set Alias Screen Color",
                    color);
        }

        private void guarded(final AliasLifecycleEvent.Operation op, final Runnable action) {
            AliasLifecycleEvents.runGuarded(aliasLifecycleEvents, op, Optional.of(id), action);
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
                return new OrdinaryKeyformWriteSupport(
                        resolver.cubismVersion(),
                        check(EditorReviewedGeneration.admits(resolver)),
                        check(writeAuthorized()),
                        OrdinaryKeyformWriteSupport.Check.UNKNOWN,
                        check(authoringWriter != null),
                        OrdinaryKeyformWriteSupport.Check.UNKNOWN);
            });
        }

        private static OrdinaryKeyformWriteSupport.Check check(final boolean ok) {
            return ok ? OrdinaryKeyformWriteSupport.Check.PRESENT : OrdinaryKeyformWriteSupport.Check.ABSENT;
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
                        EditorAliasAccess.toAxisViews(snap.axes()),
                        EditorAliasAccess.toCellViews(snap.cells()),
                        snap.morphKeys().stream().map(MorphKey::formGuid).collect(Collectors.toSet()),
                        EditorAliasAccess.toCoordinateViews(input),
                        "Alias",
                        true);
                final Object nativeForm = formByGuid(cur.source(), sel.formGuid());
                return newAliasKeyform(this, cur.source(), nativeForm, snap, sel);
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
            AliasLifecycleEvents.runGuardedKeyform(
                    aliasLifecycleEvents,
                    SET_ORDINARY_KEYFORM_VALUES,
                    () -> Optional.of(id),
                    () -> setOrdinaryKeyformValuesUnchecked(expected, input));
        }

        private void setOrdinaryKeyformValuesUnchecked(
                final AliasAuthoringSnapshot expected, final List<AliasKeyformValues> input) {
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
                        EditorAliasAccess.toAxisViews(before.axes()),
                        EditorAliasAccess.toCellViews(before.cells()),
                        true);
                final Set<String> morphFormGuids =
                        before.morphKeys().stream().map(MorphKey::formGuid).collect(Collectors.toSet());
                final List<AxisView> axisViews = EditorAliasAccess.toAxisViews(before.axes());
                final List<CellView> cellViews = EditorAliasAccess.toCellViews(before.cells());
                final var seen = new HashSet<String>();
                final var planned = new ArrayList<PlannedAliasEdit>(input.size());
                final var nextByGuid = new HashMap<String, Form>();
                for (final AliasKeyformValues edit : input) {
                    final Selection sel = EditorKeyformSelectionSupport.select(
                            axisViews,
                            cellViews,
                            morphFormGuids,
                            EditorAliasAccess.toCoordinateViews(edit.coordinates()),
                            "Alias",
                            true);
                    if (!sel.formGuid().equals(edit.formGuid())) {
                        throw new IllegalArgumentException("edit formGuid does not match grid cell form");
                    }
                    if (!seen.add(sel.formGuid())) {
                        throw new IllegalArgumentException("duplicate keyform target in batch: " + sel.formGuid());
                    }
                    EditorKeyformSelectionSupport.requireNotDefaultForm(
                            defaultGuid, sel.formGuid(), ALIAS_DEFAULT_EDIT_DENIED);
                    final Object nativeForm = formByGuid(cur.source(), sel.formGuid());
                    final Form oldForm = EditorAliasAccess.findForm(before, sel.formGuid());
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
                        () -> planned.forEach(item -> applyFormValues(
                                item.nativeForm(),
                                item.edit().opacity(),
                                item.edit().drawOrder(),
                                item.edit().multiplyColor(),
                                item.edit().screenColor())),
                        () -> readSnapshot(cur.id(), cur.source()).equals(nextSnap),
                        () -> planned.forEach(item -> applyFormValues(
                                item.nativeForm(),
                                Optional.of(item.before().opacity()),
                                item.before().drawOrder(),
                                item.before().multiplyColor(),
                                item.before().screenColor())),
                        () -> readSnapshot(cur.id(), cur.source()).equals(before));
                return null;
            });
        }

        private void applyFormValues(
                final Object nativeForm,
                final Optional<Float> opacity,
                final Optional<Integer> drawOrder,
                final Optional<Color> multiplyColor,
                final Optional<Color> screenColor) {
            opacity.ifPresent(v -> handles().aliasFormSetOpacity().invoke(nativeForm, v));
            drawOrder.ifPresent(v -> handles().aliasFormSetDrawOrder().invoke(nativeForm, v));
            multiplyColor.ifPresent(c -> applyColor("cubism.editor-model.alias-form.multiply-color", nativeForm, c));
            screenColor.ifPresent(c -> applyColor("cubism.editor-model.alias-form.screen-color", nativeForm, c));
        }

        private void setBooleanProperty(
                final AliasLifecycleEvent.Operation op,
                final VerifiedMethodCallSite readHandle,
                final VerifiedMethodCallSite writeHandle,
                final String actionName,
                final boolean value) {
            guarded(
                    op,
                    () -> EditorHostThread.dispatch(actionName, () -> {
                        requireWriteAuthorized();
                        final AliasBinding cur = current();
                        final boolean before = Boolean.TRUE.equals(readHandle.invoke(cur.source()));
                        if (before == value) {
                            return null;
                        }
                        writeAlias(
                                source,
                                cur,
                                actionName,
                                () -> writeHandle.invoke(cur.source(), Boolean.valueOf(value)),
                                () -> Boolean.TRUE.equals(readHandle.invoke(cur.source())) == value,
                                () -> writeHandle.invoke(cur.source(), Boolean.valueOf(before)),
                                () -> Boolean.TRUE.equals(readHandle.invoke(cur.source())) == before);
                        return null;
                    }));
        }

        private void writeFormColor(
                final AliasLifecycleEvent.Operation op,
                final String getterAlias,
                final String actionName,
                final Color color) {
            final Color checked = Objects.requireNonNull(color, "color");
            guarded(
                    op,
                    () -> EditorHostThread.dispatch(actionName, () -> {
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
                    }));
        }
    }

    public record AliasBinding(AliasId id, int index, Object source, Object instance) {}

    record PlannedAliasEdit(Object nativeForm, Form before, AliasKeyformValues edit) {}

    String guid(final Object value) {
        return text(invoke("cubism.editor-model.guid.value", value), "GUID");
    }

    Optional<String> optionalGuid(final Object value) {
        final Object raw = value == null ? null : handles().guidValue().invoke(value);
        return raw instanceof String s && !s.isBlank() ? Optional.of(s) : Optional.empty();
    }

    String formGuid(final Object value) {
        return text(invoke("cubism.editor-model.form-guid.value", value), "form GUID");
    }

    static String text(final Object value, final String label) {
        return EditorAuthoringCoercions.requireText(value, () -> new IllegalStateException("missing " + label));
    }

    static List<?> list(final Object value, final String label) {
        return EditorAuthoringCoercions.copyList(value, () -> new IllegalStateException(label + " is not a list"));
    }

    static float number(final Object value) {
        return EditorAuthoringCoercions.requireFiniteFloat(
                value, () -> new IllegalStateException("stored value is not a finite float"));
    }

    /** @return whether write access is authorized */
    public abstract boolean writeAuthorized();

    abstract void requireReadAuthorized();

    abstract void requireWriteAuthorized();

    abstract EditorObjectReadCore.ReadSnapshotState activeReadSnapshot(
            final String identity, final Object source, final Object model);

    abstract List<AliasBinding> bindings(final String identity, final Object source, final Object model);

    /**
     * @param source model source
     * @param model model instance
     * @return alias bindings
     */
    public abstract List<AliasBinding> bindings(final Object source, final Object model);

    /**
     * @param id alias id
     * @param aliasSource alias source
     * @return authoring snapshot
     */
    public abstract AliasAuthoringSnapshot readSnapshot(final AliasId id, final Object aliasSource);

    abstract void verifyModel(final Object modelSource);

    abstract Object findParentPartSource(final Object modelSource, final Object aliasSource);

    abstract Object resolveReferenceTargetGuid(final Object modelSource, final ModelObjectReference ref);

    abstract Optional<ModelObjectReference> resolveModelObjectByGuid(final Object modelSource, final String targetGuid);

    abstract boolean wouldFormCycle(final Object modelSource, final String selfGuid, final String candidateTargetGuid);

    abstract IdentityHashMap<Object, ArtMeshId> artMeshIdsByGuid(
            final String identity, final Object modelSource, final Object model);

    abstract List<Object> resolveArtMeshGuids(final Object modelSource, final List<ArtMeshId> requested);

    abstract Object resolveHostEnum(final String valuesAlias, final String enumName, final String label);

    abstract Color readFormColor(final Object form, final String getterAlias);

    abstract void applyColor(final String colorAlias, final Object form, final Color color);

    abstract Object formByGuid(final Object aliasSource, final String formGuid);

    abstract Object invoke(final String alias, final Object target, final Object... arguments);

    abstract void writeAlias(
            final Object modelSource,
            final AliasBinding current,
            final String actionName,
            final Runnable mutation,
            final BooleanSupplier verifyApplied,
            final Runnable compensate,
            final BooleanSupplier restored);

    abstract AliasKeyform newAliasKeyform(
            EditorAlias alias,
            Object aliasSource,
            Object nativeForm,
            AliasAuthoringSnapshot snapshot,
            Selection selection);
}
