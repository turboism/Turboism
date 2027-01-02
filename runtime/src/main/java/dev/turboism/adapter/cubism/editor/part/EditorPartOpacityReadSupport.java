package dev.turboism.adapter.cubism.editor.part;

import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore;
import dev.turboism.adapter.cubism.editor.object.composition.EditorCompositionCodec;
import dev.turboism.adapter.cubism.editor.part.EditorPartOpacityAccess.PartBinding;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/** Part opacity and basic settings read projections for {@link EditorPartOpacityAccess}. */
final class EditorPartOpacityReadSupport {

    private final EditorPartOpacityContext context;

    EditorPartOpacityReadSupport(final EditorPartOpacityContext context) {
        this.context = Objects.requireNonNull(context, "context");
    }

    List<PartBinding> bindings(final String identity, final Object source, final Object model) {
        final EditorObjectReadCore.ReadSnapshotState scope = context.activeReadSnapshot(identity, source, model);
        if (scope != null) {
            return scope.cached(EditorPartOpacityAccess.class, () -> bindings(source, model));
        }
        return bindings(source, model);
    }

    PartBinding binding(final String identity, final Object source, final Object model, final PartId id) {
        final EditorObjectReadCore.ReadSnapshotState scope = context.activeReadSnapshot(identity, source, model);
        if (scope != null) {
            final Map<PartId, PartBinding> byId = scope.cached(PartBinding.class, () -> {
                final List<PartBinding> list =
                        scope.cached(EditorPartOpacityAccess.class, () -> bindings(source, model));
                final HashMap<PartId, PartBinding> map = new HashMap<>(Math.max(16, list.size() * 2));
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

    List<PartBinding> bindings(final Object source, final Object model) {
        final Object rawSources = context.part(sites -> sites.modelSourceParts().invoke(source));
        final Object rawParts = context.part(sites -> sites.modelParts().invoke(model));
        if (!(rawSources instanceof List<?> sources) || !(rawParts instanceof List<?> parts)) {
            throw EditorPartOpacityContext.unavailable("Editor Part collections are unavailable.");
        }
        final IdentityHashMap<Object, Object> instancesBySource = new IdentityHashMap<>();
        for (Object part : parts) {
            if (!context.part(sites -> sites.partClass().isInstance(part))) {
                throw EditorPartOpacityContext.unavailable("Editor Part collection contains an invalid value.");
            }
            final Object partSource = context.part(sites -> sites.partSource().invoke(part));
            if (instancesBySource.put(partSource, part) != null) {
                throw EditorPartOpacityContext.unavailable("Editor Part source is bound to multiple active instances.");
            }
        }
        return sources.stream()
                .map(partSource -> {
                    if (!context.part(sites -> sites.partSourceClass().isInstance(partSource))) {
                        throw EditorPartOpacityContext.unavailable(
                                "Editor Part source collection contains an invalid value.");
                    }
                    final Object part = instancesBySource.get(partSource);
                    if (part == null) {
                        throw EditorPartOpacityContext.unavailable("Editor Part source has no active model instance.");
                    }
                    return new PartBinding(partId(partSource), partSource, part);
                })
                .toList();
    }

    PartBinding binding(final Object source, final Object model, final PartId id) {
        return bindings(source, model).stream()
                .filter(value -> value.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Cubism Part is absent: " + id.value()));
    }

    PartId partId(final Object partSource) {
        final Object hostId = context.part(sites -> sites.partSourceId().invoke(partSource));
        final Object value = context.part(sites -> sites.partIdValue().invoke(hostId));
        if (!(value instanceof String id) || id.isBlank()) {
            throw EditorPartOpacityContext.unavailable("Editor Part identity is unavailable.");
        }
        return new PartId(id);
    }

    float opacity(final Object part) {
        context.requireOpacityAuthorization();
        final Object value = context.authoringOpacityGeneration()
                ? context.part(sites -> sites.partFormOpacity().invoke(currentForm(part)))
                : context.part(sites -> sites.partPartsOpacity().invoke(part));
        if (!(value instanceof Float opacity) || !Float.isFinite(opacity)) {
            throw EditorPartOpacityContext.unavailable("Editor Part authoring opacity is unavailable.");
        }
        return opacity;
    }

    Object currentForm(final Object part) {
        final Object form = context.part(sites -> sites.partCurrentKeyform().invoke(part));
        if (!context.part(sites -> sites.partFormClass().isInstance(form))) {
            throw EditorPartOpacityContext.unavailable("Editor Part has no current authoring keyform.");
        }
        return form;
    }

    String name(final PartBinding binding) {
        if (!context.nameAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part display-name reading is unavailable without exact verified host evidence.");
        }
        final Object value = context.part(sites -> sites.partSourceLocalName().invoke(binding.source()));
        if (value == null) {
            return binding.id().value();
        }
        if (!(value instanceof String name)) {
            throw EditorPartOpacityContext.unavailable("Editor Part display name is invalid.");
        }
        return name.isBlank() ? binding.id().value() : name;
    }

    Optional<String> shortName(final PartBinding binding) {
        context.requireBasicSettingsReadAuthorization();
        final Object value = context.part(sites -> sites.partSourceLocalName().invoke(binding.source()));
        if (value == null) {
            return Optional.empty();
        }
        if (!(value instanceof String name)) {
            throw EditorPartOpacityContext.unavailable("Editor Part short name is invalid.");
        }
        return name.isBlank() ? Optional.empty() : Optional.of(name);
    }

    boolean booleanSetting(final PartBinding binding, final String alias, final String message) {
        context.requireBasicSettingsReadAuthorization();
        final Object value = context.part(sites ->
                EditorPartCallSiteRouting.booleanSettingCallSite(sites, alias).invoke(binding.source()));
        if (!(value instanceof Boolean flag)) {
            throw EditorPartOpacityContext.unavailable(message);
        }
        return flag;
    }

    int defaultOrder(final PartBinding binding) {
        context.requireBasicSettingsReadAuthorization();
        final Object value =
                context.part(sites -> sites.partSourceDefaultOrder().invoke(binding.source()));
        if (!(value instanceof Integer order)) {
            throw EditorPartOpacityContext.unavailable("Editor Part default order is invalid.");
        }
        return order;
    }

    Optional<Color> editColor(final PartBinding binding) {
        context.requireBasicSettingsReadAuthorization();
        final Object value = context.part(sites -> sites.partSourceEditColor().invoke(binding.source()));
        if (value == null) {
            return Optional.empty();
        }
        if (!context.part(sites -> sites.colorClass().isInstance(value))) {
            throw EditorPartOpacityContext.unavailable("Editor Part edit color is invalid.");
        }
        return Optional.of(new Color(
                colorComponent(GeneratedEditorPartCallSites::colorRed, value),
                colorComponent(GeneratedEditorPartCallSites::colorGreen, value),
                colorComponent(GeneratedEditorPartCallSites::colorBlue, value),
                colorComponent(GeneratedEditorPartCallSites::colorAlpha, value)));
    }

    float colorComponent(
            final Function<GeneratedEditorPartCallSites, VerifiedMethodCallSite> accessor, final Object color) {
        final Object value = context.part(sites -> accessor.apply(sites).invoke(color));
        if (!(value instanceof Number number) || !Float.isFinite(number.floatValue())) {
            throw EditorPartOpacityContext.unavailable("Editor Part edit color component is invalid.");
        }
        return number.floatValue();
    }

    List<Object> resolveArtMeshGuids(
            final String identity, final Object source, final Object model, final List<ArtMeshId> requested) {
        context.modelGuard().requireCurrent(identity, model);
        final List<?> artMeshSources = EditorPartOpacityContext.list(
                context.part(sites -> sites.modelSourceAllArtMeshes().invoke(source)),
                "Editor ArtMesh source collection");
        final ArrayList<Object> guids = new ArrayList<>(requested.size());
        for (ArtMeshId maskId : requested) {
            Object found = null;
            for (Object artMeshSource : artMeshSources) {
                if (!context.part(sites -> sites.artMeshSourceClass().isInstance(artMeshSource))) {
                    throw EditorPartOpacityContext.unavailable("Editor ArtMesh source type is invalid.");
                }
                final Object idObject = context.part(
                        sites -> sites.parameterControllableSourceId().invoke(artMeshSource));
                final String artMeshId = EditorPartOpacityContext.text(
                        context.part(sites -> sites.idValue().invoke(idObject)), "Editor ArtMesh ID");
                if (artMeshId.equals(maskId.value())) {
                    found = context.part(sites -> sites.artMeshSourceGuid().invoke(artMeshSource));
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
        context.modelGuard().requireCurrent(identity, model);
        for (Function<GeneratedEditorPartCallSites, VerifiedMethodCallSite> accessor :
                EditorPartCallSiteRouting.MODEL_SOURCE_COLLECTION_ACCESSORS) {
            final List<?> values = EditorPartOpacityContext.list(
                    context.part(sites -> accessor.apply(sites).invoke(source)), "Editor object source collection");
            for (Object value : values) {
                final Object idObject = context.part(
                        sites -> sites.parameterControllableSourceId().invoke(value));
                final String idText = EditorPartOpacityContext.text(
                        context.part(sites -> sites.idValue().invoke(idObject)), "Editor object ID");
                if (idText.equals(candidate)) {
                    return true;
                }
            }
        }
        return false;
    }

    List<ArtMeshId> maskIds(final String identity, final Object source, final Object model, final PartBinding binding) {
        context.modelGuard().requireCurrent(identity, model);
        if (!context.partInspectorCarries("cubism.editor-model.part-source.clip-guid-list")) {
            throw new UnsupportedOperationException(
                    "Part clipping masks are unavailable on this Cubism host (its verified record carries no Part"
                            + " clip-guid list member).");
        }
        final Object clipList =
                context.part(sites -> sites.partSourceClipGuidList().invoke(binding.source()));
        if (!(clipList instanceof List<?> list)) {
            throw EditorPartOpacityContext.unavailable("Editor Part clip-guid list is unavailable.");
        }
        if (list.isEmpty()) {
            return List.of();
        }
        final Map<Object, ArtMeshId> idsByGuid = artMeshIdsByGuid(identity, source, model);
        final ArrayList<ArtMeshId> ids = new ArrayList<>(list.size());
        for (Object guid : list) {
            final ArtMeshId id = idsByGuid.get(guid);
            ids.add(id == null ? new ArtMeshId(String.valueOf(guid)) : id);
        }
        return List.copyOf(ids);
    }

    IdentityHashMap<Object, ArtMeshId> artMeshIdsByGuid(
            final String identity, final Object source, final Object model) {
        if (context.bindingReads() != null) {
            return context.bindingReads()
                    .artMeshIdsByGuidObject(identity, source, model, () -> buildArtMeshIdsByGuid(source));
        }
        return buildArtMeshIdsByGuid(source);
    }

    IdentityHashMap<Object, ArtMeshId> buildArtMeshIdsByGuid(final Object source) {
        final List<?> artMeshSources = EditorPartOpacityContext.list(
                context.part(sites -> sites.modelSourceAllArtMeshes().invoke(source)),
                "Editor ArtMesh source collection");
        final IdentityHashMap<Object, ArtMeshId> idsByGuid = new IdentityHashMap<>(Math.max(16, artMeshSources.size()));
        for (Object artMeshSource : artMeshSources) {
            if (!context.part(sites -> sites.artMeshSourceClass().isInstance(artMeshSource))) {
                throw EditorPartOpacityContext.unavailable("Editor ArtMesh source type is invalid.");
            }
            final Object guid = context.part(sites -> sites.artMeshSourceGuid().invoke(artMeshSource));
            final Object idObject =
                    context.part(sites -> sites.parameterControllableSourceId().invoke(artMeshSource));
            idsByGuid.put(
                    guid,
                    new ArtMeshId(EditorPartOpacityContext.text(
                            context.part(sites -> sites.idValue().invoke(idObject)), "Editor ArtMesh ID")));
        }
        return idsByGuid;
    }

    AlphaComposition alphaComposition(final PartBinding binding) {
        if (!context.partInspectorCarries("cubism.editor-model.part-source.alpha-composition")) {
            throw new UnsupportedOperationException(
                    "Part alpha composition is unavailable on this Cubism host (its verified record carries no Part"
                            + " alpha-composition member).");
        }
        final Object host =
                context.part(sites -> sites.partSourceAlphaComposition().invoke(binding.source()));
        return EditorCompositionCodec.decodeAlphaComposition(host);
    }

    BlendMode partBlendMode(final PartBinding binding) {
        return EditorCompositionCodec.toBlendMode(partColorComposition(binding));
    }

    ColorComposition partColorComposition(final PartBinding binding) {
        if (!context.resolver().hasAlias("cubism.editor-model.part-source.color-composition")) {
            throw new UnsupportedOperationException(
                    "Part color composition requires Cubism 5.3+ verified host evidence.");
        }
        final Object raw =
                context.part(sites -> sites.partSourceColorComposition().invoke(binding.source()));
        if (!(raw instanceof Enum<?>)) {
            throw EditorPartOpacityContext.unavailable("Editor Part color composition is invalid.");
        }
        return EditorCompositionCodec.decodeColorComposition(raw);
    }

    boolean extendedPartBoolean(final PartBinding binding, final String alias, final String featureLabel) {
        if (!context.partExtendedReadCarries(alias)) {
            throw new UnsupportedOperationException(featureLabel
                    + " is unavailable on this Cubism host (its verified record carries no " + alias + " member).");
        }
        final Object value = context.part(sites ->
                EditorPartCallSiteRouting.extendedPartReadCallSite(sites, alias).invoke(binding.source()));
        if (!(value instanceof Boolean flag)) {
            throw EditorPartOpacityContext.unavailable("Editor " + featureLabel + " is invalid.");
        }
        return flag;
    }

    Color partFormColor(final PartBinding binding, final String formColorAlias, final String featureLabel) {
        if (!context.partExtendedReadCarries(formColorAlias)
                || !context.partExtendedReadCarries("cubism.editor-model.part-form.class")
                || !context.partFloatColorReadAuthorized()) {
            throw new UnsupportedOperationException(
                    featureLabel + " is unavailable on this Cubism host without verified Part form color selectors.");
        }
        final Object hostColor =
                context.part(sites -> EditorPartCallSiteRouting.partFormColorCallSite(sites, formColorAlias)
                        .invoke(currentForm(binding.part())));
        if (hostColor == null) {
            throw EditorPartOpacityContext.unavailable("Editor " + featureLabel + " is unavailable.");
        }
        return readFloatColor(hostColor);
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

    PartBinding requireCurrentPart(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart) {
        context.modelGuard().requireCurrent(identity, model);
        final PartBinding current = binding(identity, source, model, id);
        if (current.source() != expectedSource || current.part() != expectedPart) {
            throw EditorPartOpacityContext.unavailable(
                    "Cubism Part reference is stale for the active Editor model generation.");
        }
        return current;
    }

    int parentIndex(final Object source, final Object model, final Object partSource) {
        return parentIndex(bindings(source, model), partSource);
    }

    int parentIndex(final List<PartBinding> parts, final Object partSource) {
        final Object parent = context.part(sites -> sites.partSourceParent().invoke(partSource));
        return parent == null ? -1 : partIndex(parts, parent);
    }

    static int partIndex(final List<PartBinding> parts, final Object partSource) {
        for (int index = 0; index < parts.size(); index++) {
            if (parts.get(index).source() == partSource) {
                return index;
            }
        }
        throw EditorPartOpacityContext.unavailable("Editor Part is outside the active Part collection.");
    }

    void requirePartSourceCurrent(final Object source, final Object model, final Object partSource) {
        if (partSource == null) {
            return;
        }
        if (bindings(source, model).stream().noneMatch(value -> value.source() == partSource)) {
            throw new IllegalStateException("Cubism Part reference is stale for the active Editor model generation.");
        }
    }
}
