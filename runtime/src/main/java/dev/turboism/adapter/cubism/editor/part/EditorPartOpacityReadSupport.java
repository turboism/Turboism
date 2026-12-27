package dev.turboism.adapter.cubism.editor.part;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.mapping.verification.selector.EditorEditPartObjectSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartBasicSettingsSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartInspectorIdWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartInspectorSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartNameSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartTreeSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/** Part opacity and basic settings read projections for {@link EditorPartOpacityAccess}. */
abstract class EditorPartOpacityReadSupport extends EditorPartOpacityKeyframeSync {

    boolean partFloatColorReadAuthorized() {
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

    boolean partFloatColorWriteAuthorized() {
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

    @Override
    boolean nameAuthorized() {
        return resolver.authorizesFeature(
                EditorPartNameSelectorContract.ADAPTER_SLICE_ID,
                EditorPartNameSelectorContract.CAPABILITY_ID,
                EditorPartNameSelectorContract.REQUIRED_ALIASES);
    }

    boolean nameWriteAuthorized() {
        return resolver.authorizesFeature(
                EditorPartNameSelectorContract.ADAPTER_SLICE_ID,
                EditorPartNameSelectorContract.WRITE_CAPABILITY_ID,
                EditorPartNameSelectorContract.WRITE_REQUIRED_ALIASES);
    }

    @Override
    boolean treeAuthorized() {
        return resolver.authorizesFeature(
                EditorPartTreeSelectorContract.ADAPTER_SLICE_ID,
                EditorPartTreeSelectorContract.CAPABILITY_ID,
                EditorPartTreeSelectorContract.REQUIRED_ALIASES);
    }

    @Override
    boolean basicSettingsReadAuthorized() {
        return resolver.authorizesFeature(
                EditorPartBasicSettingsSelectorContract.ADAPTER_SLICE_ID,
                EditorPartBasicSettingsSelectorContract.READ_CAPABILITY_ID,
                EditorPartBasicSettingsSelectorContract.READ_REQUIRED_ALIASES);
    }

    boolean basicSettingsWriteAuthorized() {
        return resolver.authorizesFeature(
                EditorPartBasicSettingsSelectorContract.ADAPTER_SLICE_ID,
                EditorPartBasicSettingsSelectorContract.WRITE_CAPABILITY_ID,
                EditorPartBasicSettingsSelectorContract.WRITE_REQUIRED_ALIASES);
    }

    EditorObjectReadCore.ReadSnapshotState activeReadSnapshot(
            final String identity, final Object source, final Object model) {
        return bindingReads == null ? null : bindingReads.activeReadSnapshot(identity, source, model);
    }

    @Override
    List<PartBinding> bindings(final String identity, final Object source, final Object model) {
        final EditorObjectReadCore.ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null) {
            return scope.cached(EditorPartOpacityAccess.class, () -> bindings(source, model));
        }
        return bindings(source, model);
    }

    @Override
    PartBinding binding(final String identity, final Object source, final Object model, final PartId id) {
        final EditorObjectReadCore.ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null) {
            final java.util.Map<PartId, PartBinding> byId = scope.cached(PartBinding.class, () -> {
                final List<PartBinding> list =
                        scope.cached(EditorPartOpacityAccess.class, () -> bindings(source, model));
                final java.util.HashMap<PartId, PartBinding> map =
                        new java.util.HashMap<>(Math.max(16, list.size() * 2));
                for (final PartBinding b : list) {
                    map.putIfAbsent(b.id(), b);
                }
                return map;
            });
            final PartBinding found = byId.get(id);
            if (found == null) {
                throw new NoSuchElementException("Cubism Part is absent: " + id.value());
            }
            return found;
        }
        return binding(source, model, id);
    }

    @Override
    List<PartBinding> bindings(final Object source, final Object model) {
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

    @Override
    PartBinding binding(final Object source, final Object model, final PartId id) {
        return bindings(source, model).stream()
                .filter(value -> value.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Cubism Part is absent: " + id.value()));
    }

    @Override
    PartId partId(final Object partSource) {
        final Object hostId = resolver.invoke("cubism.editor-model.part-source.id", partSource);
        final Object value = resolver.invoke("cubism.editor-model.part-id.value", hostId);
        if (!(value instanceof String id) || id.isBlank()) {
            throw unavailable("Editor Part identity is unavailable.");
        }
        return new PartId(id);
    }

    @Override
    float opacity(final Object part) {
        requireOpacityAuthorization();
        final Object value = authoringOpacityGeneration()
                ? resolver.invoke("cubism.editor-model.part-form.opacity", currentForm(part))
                : resolver.invoke("cubism.editor-model.part.parts-opacity", part);
        if (!(value instanceof Float opacity) || !Float.isFinite(opacity)) {
            throw unavailable("Editor Part authoring opacity is unavailable.");
        }
        return opacity;
    }

    @Override
    String name(final PartBinding binding) {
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

    @Override
    Optional<String> shortName(final PartBinding binding) {
        requireBasicSettingsReadAuthorization();
        final Object value = resolver.invoke("cubism.editor-model.part-source.local-name", binding.source());
        if (value == null) return Optional.empty();
        if (!(value instanceof String name)) {
            throw unavailable("Editor Part short name is invalid.");
        }
        return name.isBlank() ? Optional.empty() : Optional.of(name);
    }

    @Override
    boolean booleanSetting(final PartBinding binding, final String alias, final String message) {
        requireBasicSettingsReadAuthorization();
        final Object value = resolver.invoke(alias, binding.source());
        if (!(value instanceof Boolean flag)) throw unavailable(message);
        return flag;
    }

    @Override
    int defaultOrder(final PartBinding binding) {
        requireBasicSettingsReadAuthorization();
        final Object value = resolver.invoke("cubism.editor-model.part-source.default-order", binding.source());
        if (!(value instanceof Integer order)) {
            throw unavailable("Editor Part default order is invalid.");
        }
        return order;
    }

    @Override
    Optional<Color> editColor(final PartBinding binding) {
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

    float colorComponent(final String alias, final Object color) {
        final Object value = resolver.invoke(alias, color);
        if (!(value instanceof Number number) || !Float.isFinite(number.floatValue())) {
            throw unavailable("Editor Part edit color component is invalid.");
        }
        return number.floatValue();
    }

    @Override
    void setName(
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

    void setNameOnEdt(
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

    Object currentForm(final Object part) {
        final Object form = resolver.invoke("cubism.editor-model.part.current-keyform", part);
        if (!resolver.isInstance("cubism.editor-model.part-form.class", form)) {
            throw unavailable("Editor Part has no current authoring keyform.");
        }
        return form;
    }

    @Override
    void setOpacity(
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

    @Override
    public void setPartId(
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

    void setPartIdOnEdt(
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

    @Override
    public void setPartMaskIds(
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

    void setPartMaskIdsOnEdt(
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

    @Override
    public void setPartAlphaComposition(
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

    void setPartAlphaCompositionOnEdt(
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

    void verifyModel(final Object modelSource) {
        resolver.invokeStatic(
                "cubism.editor-model.model-source.verify", modelSource, Boolean.TRUE, null, Integer.valueOf(2), null);
    }

    void refreshBoth(final Object app) {
        final Object completePack = resolver.invoke("cubism.editor-model.app-controller.complete-pack", app);
        resolver.invoke("cubism.editor-model.complete-pack.update-part-palette", completePack, Boolean.TRUE);
        resolver.invoke("cubism.editor-model.complete-pack.update-deformer-palette", completePack, Boolean.TRUE);
        resolver.invoke("cubism.editor-model.complete-pack.repaint-canvas", completePack, Boolean.TRUE);
    }

    List<Object> resolveArtMeshGuids(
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

    boolean duplicateObjectId(final String identity, final Object source, final Object model, final String candidate) {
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

    @Override
    public List<ArtMeshId> maskIds(
            final String identity, final Object source, final Object model, final PartBinding binding) {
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

    IdentityHashMap<Object, ArtMeshId> artMeshIdsByGuid(
            final String identity, final Object source, final Object model) {
        if (bindingReads != null) {
            return bindingReads.artMeshIdsByGuidObject(identity, source, model, () -> buildArtMeshIdsByGuid(source));
        }
        return buildArtMeshIdsByGuid(source);
    }

    IdentityHashMap<Object, ArtMeshId> buildArtMeshIdsByGuid(final Object source) {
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

    @Override
    public AlphaComposition alphaComposition(final PartBinding binding) {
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

    @Override
    boolean extendedPartBoolean(final PartBinding binding, final String alias, final String featureLabel) {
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

    @Override
    void setExtendedPartBoolean(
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

    void setExtendedPartBooleanOnEdt(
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

    @Override
    Color partFormColor(final PartBinding binding, final String formColorAlias, final String featureLabel) {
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

    @Override
    void setPartFormColor(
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

    void setPartFormColorOnEdt(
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

    Color readFloatColor(final Object hostColor) {
        return new Color(
                colorComponent("cubism.editor-model.float-color.red", hostColor),
                colorComponent("cubism.editor-model.float-color.green", hostColor),
                colorComponent("cubism.editor-model.float-color.blue", hostColor),
                colorComponent("cubism.editor-model.float-color.alpha", hostColor));
    }

    boolean sameFloatColor(final Object hostColor, final Color expected) {
        final Color current = readFloatColor(hostColor);
        return Float.compare(current.red(), expected.red()) == 0
                && Float.compare(current.green(), expected.green()) == 0
                && Float.compare(current.blue(), expected.blue()) == 0
                && Float.compare(current.alpha(), expected.alpha()) == 0;
    }

    static void requireColorChannels(final Color color) {
        if (!Float.isFinite(color.red())
                || !Float.isFinite(color.green())
                || !Float.isFinite(color.blue())
                || !Float.isFinite(color.alpha())) {
            throw new IllegalArgumentException("color channels must be finite");
        }
    }

    @Override
    void requirePartInspector5302Authorization() {
        if (!resolver.authorizesFeature(
                EditorPartInspectorSelectorContract.ADAPTER_SLICE_ID,
                EditorPartInspectorSelectorContract.CAPABILITY_ID,
                EditorPartInspectorSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor Part Inspector writes require exact verified host evidence.");
        }
    }

    void requirePartInspectorAuthorization() {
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

    static boolean isValidCubismId(final String id) {
        return InspectorIdRules.isValidCubismId(id);
    }

    static String alphaCompositionAlias(final AlphaComposition composition) {
        return switch (composition) {
            case OVER -> "cubism.editor-model.alpha-composition.over";
            case ATOP -> "cubism.editor-model.alpha-composition.atop";
            case OUT -> "cubism.editor-model.alpha-composition.out";
            case CONJOINT -> "cubism.editor-model.alpha-composition.conjoint";
            case DISJOINT -> "cubism.editor-model.alpha-composition.disjoint";
            case UNKNOWN -> throw new IllegalArgumentException("alpha composition must be a concrete mode");
        };
    }

    static List<?> list(final Object value, final String label) {
        if (!(value instanceof List<?> values)) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return List.copyOf(values);
    }

    static String text(final Object value, final String label) {
        if (!(value instanceof String text)) {
            throw new IllegalStateException(label + " is invalid.");
        }
        return text;
    }

    static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    void refresh(final Object app) {
        final Object completePack = resolver.invoke("cubism.editor-model.app-controller.complete-pack", app);
        resolver.invoke("cubism.editor-model.complete-pack.update-part-palette", completePack, Boolean.TRUE);
        resolver.invoke("cubism.editor-model.complete-pack.repaint-canvas", completePack, Boolean.TRUE);
    }

    @Override
    PartBinding requireCurrentPart(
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

    @Override
    int parentIndex(final Object source, final Object model, final Object partSource) {
        return parentIndex(bindings(source, model), partSource);
    }

    @Override
    int parentIndex(final List<PartBinding> parts, final Object partSource) {
        final Object parent = resolver.invoke("cubism.editor-model.part-source.parent", partSource);
        return parent == null ? -1 : partIndex(parts, parent);
    }

    static int partIndex(final List<PartBinding> parts, final Object partSource) {
        for (int index = 0; index < parts.size(); index++) {
            if (parts.get(index).source() == partSource) return index;
        }
        throw unavailable("Editor Part is outside the active Part collection.");
    }

    @Override
    void requirePartSourceCurrent(final Object source, final Object model, final Object partSource) {
        if (partSource == null) return;
        if (bindings(source, model).stream().noneMatch(value -> value.source() == partSource)) {
            throw new IllegalStateException("Cubism Part reference is stale for the active Editor model generation.");
        }
    }

    @Override
    void requireTreeAuthorization() {
        if (!treeAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part index and tree reading are unavailable without exact verified host evidence.");
        }
    }

    void requireOpacityAuthorization() {
        if (!opacityAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part opacity reading is unavailable without exact verified host evidence.");
        }
    }

    void requireOpacityWriteAuthorization() {
        if (!opacityWriteAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part opacity writing is unavailable on this exact Cubism version.");
        }
    }

    void requireNameWriteAuthorization() {
        if (!nameWriteAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part display-name writing is unavailable without exact verified host evidence.");
        }
    }

    void requireBasicSettingsReadAuthorization() {
        if (!basicSettingsReadAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part basic-setting reading is unavailable without exact verified host evidence.");
        }
    }

    @Override
    void requireBasicSettingsWriteAuthorization() {
        if (!basicSettingsWriteAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part basic-setting writing is unavailable without exact verified host evidence.");
        }
    }

    @Override
    abstract boolean opacityAuthorized();

    abstract boolean opacityWriteAuthorized();

    abstract boolean recordDeclaresCapability(final String adapterSliceId, final String capabilityId);

    abstract boolean authoringOpacityGeneration();

    abstract boolean partInspectorCarries(final String alias);

    abstract boolean partExtendedReadCarries(final String alias);

    abstract boolean partExtendedWriteAuthorized();

    @Override
    abstract void writePartSource(
            final Object source,
            final PartBinding current,
            final String actionName,
            final Runnable mutation,
            final BooleanSupplier verifyApplied);

    @Override
    abstract void writePartInspector(
            final Object source,
            final PartBinding current,
            final String actionName,
            final Runnable mutation,
            final BooleanSupplier verifyApplied);

    abstract void setOpacityOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final float opacity);
}
