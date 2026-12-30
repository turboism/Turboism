package dev.turboism.adapter.cubism.editor.part;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.object.composition.EditorCompositionCodec;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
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
import java.util.function.Function;

/** Part opacity and basic settings read projections for {@link EditorPartOpacityAccess}. */
abstract class EditorPartOpacityReadSupport extends EditorPartOpacityKeyframeSync {

    private <T> T part(final java.util.function.Function<GeneratedEditorPartCallSites, T> fn) {
        return withPartCallSites(resolver, fn);
    }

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
        final Object rawSources = part(sites -> sites.modelSourceParts().invoke(source));
        final Object rawParts = part(sites -> sites.modelParts().invoke(model));
        if (!(rawSources instanceof List<?> sources) || !(rawParts instanceof List<?> parts)) {
            throw unavailable("Editor Part collections are unavailable.");
        }
        final IdentityHashMap<Object, Object> instancesBySource = new IdentityHashMap<>();
        for (Object part : parts) {
            if (!part(sites -> sites.partClass().isInstance(part))) {
                throw unavailable("Editor Part collection contains an invalid value.");
            }
            final Object partSource = part(sites -> sites.partSource().invoke(part));
            if (instancesBySource.put(partSource, part) != null) {
                throw unavailable("Editor Part source is bound to multiple active instances.");
            }
        }
        return sources.stream()
                .map(partSource -> {
                    if (!part(sites -> sites.partSourceClass().isInstance(partSource))) {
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
        final Object hostId = part(sites -> sites.partSourceId().invoke(partSource));
        final Object value = part(sites -> sites.partIdValue().invoke(hostId));
        if (!(value instanceof String id) || id.isBlank()) {
            throw unavailable("Editor Part identity is unavailable.");
        }
        return new PartId(id);
    }

    @Override
    float opacity(final Object part) {
        requireOpacityAuthorization();
        final Object value = authoringOpacityGeneration()
                ? part(sites -> sites.partFormOpacity().invoke(currentForm(part)))
                : part(sites -> sites.partPartsOpacity().invoke(part));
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
        final Object value = part(sites -> sites.partSourceLocalName().invoke(binding.source()));
        if (value == null) return binding.id().value();
        if (!(value instanceof String name)) {
            throw unavailable("Editor Part display name is invalid.");
        }
        return name.isBlank() ? binding.id().value() : name;
    }

    @Override
    Optional<String> shortName(final PartBinding binding) {
        requireBasicSettingsReadAuthorization();
        final Object value = part(sites -> sites.partSourceLocalName().invoke(binding.source()));
        if (value == null) return Optional.empty();
        if (!(value instanceof String name)) {
            throw unavailable("Editor Part short name is invalid.");
        }
        return name.isBlank() ? Optional.empty() : Optional.of(name);
    }

    @Override
    boolean booleanSetting(final PartBinding binding, final String alias, final String message) {
        requireBasicSettingsReadAuthorization();
        final Object value = part(sites -> booleanSettingCallSite(sites, alias).invoke(binding.source()));
        if (!(value instanceof Boolean flag)) throw unavailable(message);
        return flag;
    }

    private static VerifiedMethodCallSite booleanSettingCallSite(
            final GeneratedEditorPartCallSites sites, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.parameter-controllable-source.visible" ->
                sites.parameterControllableSourceVisible();
            case "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy" ->
                sites.parameterControllableSourceVisibleInHierarchy();
            case "cubism.editor-model.parameter-controllable-source.locked" ->
                sites.parameterControllableSourceLocked();
            case "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy" ->
                sites.parameterControllableSourceLockedInHierarchy();
            case "cubism.editor-model.part-source.sketch" -> sites.partSourceSketch();
            case "cubism.editor-model.part-source.enable-draw-order-group" -> sites.partSourceEnableDrawOrderGroup();
            default -> throw new IllegalArgumentException("Unknown Part boolean setting alias: " + alias);
        };
    }

    @Override
    int defaultOrder(final PartBinding binding) {
        requireBasicSettingsReadAuthorization();
        final Object value = part(sites -> sites.partSourceDefaultOrder().invoke(binding.source()));
        if (!(value instanceof Integer order)) {
            throw unavailable("Editor Part default order is invalid.");
        }
        return order;
    }

    @Override
    Optional<Color> editColor(final PartBinding binding) {
        requireBasicSettingsReadAuthorization();
        final Object value = part(sites -> sites.partSourceEditColor().invoke(binding.source()));
        if (value == null) return Optional.empty();
        if (!part(sites -> sites.colorClass().isInstance(value))) {
            throw unavailable("Editor Part edit color is invalid.");
        }
        return Optional.of(new Color(
                colorComponent(GeneratedEditorPartCallSites::colorRed, value),
                colorComponent(GeneratedEditorPartCallSites::colorGreen, value),
                colorComponent(GeneratedEditorPartCallSites::colorBlue, value),
                colorComponent(GeneratedEditorPartCallSites::colorAlpha, value)));
    }

    float colorComponent(
            final Function<GeneratedEditorPartCallSites, VerifiedMethodCallSite> accessor, final Object color) {
        final Object value = part(sites -> accessor.apply(sites).invoke(color));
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
                () -> part(sites -> sites.partSourceSetLocalName().invoke(current.source(), name)),
                () -> name.equals(name(current)));
        requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }

    Object currentForm(final Object part) {
        final Object form = part(sites -> sites.partCurrentKeyform().invoke(part));
        if (!part(sites -> sites.partFormClass().isInstance(form))) {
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
                    final Object hostId = part(sites -> sites.partIdCreate().construct(newId));
                    part(sites -> sites.partSourceSetId().invoke(current.source(), hostId));
                    verifyModel(source);
                },
                () -> {
                    final Object actualId = part(sites -> sites.partSourceId().invoke(current.source()));
                    return actualId != null
                            && newId.equals(part(sites -> sites.idValue().invoke(actualId)));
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
                            part(sites -> sites.partSourceClipGuidList().invoke(current.source()));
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
                            part(sites -> sites.partSourceClipGuidList().invoke(current.source()));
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
        final Object host =
                part(sites -> alphaCompositionField(sites, composition).readStatic());
        final Object currentHost =
                part(sites -> sites.partSourceAlphaComposition().invoke(current.source()));
        if (currentHost == host) return;
        writePartInspector(
                source,
                current,
                ALPHA_ACTION_NAME,
                () -> part(sites -> sites.partSourceSetAlphaComposition().invoke(current.source(), host)),
                () -> part(sites -> sites.partSourceAlphaComposition().invoke(current.source())) == host);
        requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }

    void verifyModel(final Object modelSource) {
        part(sites ->
                sites.modelSourceVerify().invokeStatic(modelSource, Boolean.TRUE, null, Integer.valueOf(2), null));
    }

    void refreshBoth(final Object app) {
        final Object completePack =
                part(sites -> sites.appControllerCompletePack().invoke(app));
        part(sites -> sites.completePackUpdatePartPalette().invoke(completePack, Boolean.TRUE));
        part(sites -> sites.completePackUpdateDeformerPalette().invoke(completePack, Boolean.TRUE));
        part(sites -> sites.completePackRepaintCanvas().invoke(completePack, Boolean.TRUE));
    }

    List<Object> resolveArtMeshGuids(
            final String identity, final Object source, final Object model, final List<ArtMeshId> requested) {
        modelGuard.requireCurrent(identity, model);
        final List<?> artMeshSources =
                list(part(sites -> sites.modelSourceAllArtMeshes().invoke(source)), "Editor ArtMesh source collection");
        final ArrayList<Object> guids = new ArrayList<>(requested.size());
        for (ArtMeshId maskId : requested) {
            Object found = null;
            for (Object artMeshSource : artMeshSources) {
                if (!part(sites -> sites.artMeshSourceClass().isInstance(artMeshSource))) {
                    throw unavailable("Editor ArtMesh source type is invalid.");
                }
                final Object idObject =
                        part(sites -> sites.parameterControllableSourceId().invoke(artMeshSource));
                final String artMeshId = text(part(sites -> sites.idValue().invoke(idObject)), "Editor ArtMesh ID");
                if (artMeshId.equals(maskId.value())) {
                    found = part(sites -> sites.artMeshSourceGuid().invoke(artMeshSource));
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

    private static final List<Function<GeneratedEditorPartCallSites, VerifiedMethodCallSite>>
            MODEL_SOURCE_COLLECTION_ACCESSORS = List.of(
                    GeneratedEditorPartCallSites::modelSourceParts,
                    GeneratedEditorPartCallSites::modelSourceAllDeformers,
                    GeneratedEditorPartCallSites::modelSourceAllGlues,
                    GeneratedEditorPartCallSites::modelSourceAllArtMeshes);

    boolean duplicateObjectId(final String identity, final Object source, final Object model, final String candidate) {
        modelGuard.requireCurrent(identity, model);
        for (Function<GeneratedEditorPartCallSites, VerifiedMethodCallSite> accessor :
                MODEL_SOURCE_COLLECTION_ACCESSORS) {
            final List<?> values =
                    list(part(sites -> accessor.apply(sites).invoke(source)), "Editor object source collection");
            for (Object value : values) {
                final Object idObject =
                        part(sites -> sites.parameterControllableSourceId().invoke(value));
                final String idText = text(part(sites -> sites.idValue().invoke(idObject)), "Editor object ID");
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
        final Object clipList = part(sites -> sites.partSourceClipGuidList().invoke(binding.source()));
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
        final List<?> artMeshSources =
                list(part(sites -> sites.modelSourceAllArtMeshes().invoke(source)), "Editor ArtMesh source collection");
        final IdentityHashMap<Object, ArtMeshId> idsByGuid = new IdentityHashMap<>(Math.max(16, artMeshSources.size()));
        for (Object artMeshSource : artMeshSources) {
            if (!part(sites -> sites.artMeshSourceClass().isInstance(artMeshSource))) {
                throw unavailable("Editor ArtMesh source type is invalid.");
            }
            final Object guid = part(sites -> sites.artMeshSourceGuid().invoke(artMeshSource));
            final Object idObject =
                    part(sites -> sites.parameterControllableSourceId().invoke(artMeshSource));
            idsByGuid.put(
                    guid, new ArtMeshId(text(part(sites -> sites.idValue().invoke(idObject)), "Editor ArtMesh ID")));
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
        final Object host = part(sites -> sites.partSourceAlphaComposition().invoke(binding.source()));
        return EditorCompositionCodec.decodeAlphaComposition(host);
    }

    @Override
    boolean extendedPartBoolean(final PartBinding binding, final String alias, final String featureLabel) {
        if (!partExtendedReadCarries(alias)) {
            throw new UnsupportedOperationException(featureLabel
                    + " is unavailable on this Cubism host (its verified record carries no " + alias + " member).");
        }
        final Object value =
                part(sites -> extendedPartReadCallSite(sites, alias).invoke(binding.source()));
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
                () -> part(sites ->
                        extendedPartWriteCallSite(sites, writeAlias).invoke(current.source(), Boolean.valueOf(value))),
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
        final Object hostColor =
                part(sites -> partFormColorCallSite(sites, formColorAlias).invoke(currentForm(binding.part())));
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
        final Object hostColor = part(sites -> (multiply ? sites.partFormMultiplyColor() : sites.partFormScreenColor())
                .invoke(currentForm(current.part())));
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
                    part(sites -> sites.floatColorSetRed().invoke(hostColor, Float.valueOf(requested.red())));
                    part(sites -> sites.floatColorSetGreen().invoke(hostColor, Float.valueOf(requested.green())));
                    part(sites -> sites.floatColorSetBlue().invoke(hostColor, Float.valueOf(requested.blue())));
                    part(sites -> sites.floatColorSetAlpha().invoke(hostColor, Float.valueOf(requested.alpha())));
                },
                () -> sameFloatColor(hostColor, requested));
        requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }

    Color readFloatColor(final Object hostColor) {
        return new Color(
                colorComponent(GeneratedEditorPartCallSites::floatColorRed, hostColor),
                colorComponent(GeneratedEditorPartCallSites::floatColorGreen, hostColor),
                colorComponent(GeneratedEditorPartCallSites::floatColorBlue, hostColor),
                colorComponent(GeneratedEditorPartCallSites::floatColorAlpha, hostColor));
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

    static VerifiedFieldHandle alphaCompositionField(
            final GeneratedEditorPartCallSites sites, final AlphaComposition composition) {
        return switch (composition) {
            case OVER -> sites.alphaCompositionOver();
            case ATOP -> sites.alphaCompositionAtop();
            case OUT -> sites.alphaCompositionOut();
            case CONJOINT -> sites.alphaCompositionConjoint();
            case DISJOINT -> sites.alphaCompositionDisjoint();
            case UNKNOWN -> throw new IllegalArgumentException("alpha composition must be a concrete mode");
        };
    }

    private static VerifiedMethodCallSite extendedPartReadCallSite(
            final GeneratedEditorPartCallSites sites, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.part-source.use-offscreen" -> sites.partSourceUseOffscreen();
            case "cubism.editor-model.part-source.invert-clipping-mask" -> sites.partSourceInvertClippingMask();
            default -> throw new IllegalArgumentException("Unknown extended Part read alias: " + alias);
        };
    }

    private static VerifiedMethodCallSite extendedPartWriteCallSite(
            final GeneratedEditorPartCallSites sites, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.part-source.set-use-offscreen" -> sites.partSourceSetUseOffscreen();
            case "cubism.editor-model.part-source.set-invert-clipping-mask" -> sites.partSourceSetInvertClippingMask();
            default -> throw new IllegalArgumentException("Unknown extended Part write alias: " + alias);
        };
    }

    private static VerifiedMethodCallSite partFormColorCallSite(
            final GeneratedEditorPartCallSites sites, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.part-form.multiply-color" -> sites.partFormMultiplyColor();
            case "cubism.editor-model.part-form.screen-color" -> sites.partFormScreenColor();
            default -> throw new IllegalArgumentException("Unknown Part form color alias: " + alias);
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
        final Object completePack =
                part(sites -> sites.appControllerCompletePack().invoke(app));
        part(sites -> sites.completePackUpdatePartPalette().invoke(completePack, Boolean.TRUE));
        part(sites -> sites.completePackRepaintCanvas().invoke(completePack, Boolean.TRUE));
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
        final Object parent = part(sites -> sites.partSourceParent().invoke(partSource));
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
