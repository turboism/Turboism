package dev.turboism.adapter.cubism.editor.object;

import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;

import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtPathSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterBindingReadSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingPoint;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Exact-version parameter-binding reads behind {@code EditorObjectReadAccess}. */
public final class EditorObjectBindingReadAccess implements AutoCloseable {

    private final VerifiedMemberResolver resolver;
    private final GeneratedEditorObjectCallSites callSites;
    private final boolean ownsCallSites;
    private final MorphTargetOwnerLookup morphTargetAccess;
    private final EditorObjectReadCore core;

    /**
     * Creates a new editor object binding read access instance.
     *
     * @param resolver resolver
     * @param morphTargetAccess morph target access
     * @param core core
     */
    public EditorObjectBindingReadAccess(
            final VerifiedMemberResolver resolver,
            final MorphTargetOwnerLookup morphTargetAccess,
            final EditorObjectReadCore core) {
        this(resolver, morphTargetAccess, core, null);
    }

    /**
     * Creates a new editor object binding read access instance sharing an existing call-site bundle.
     *
     * @param resolver resolver
     * @param morphTargetAccess morph target access
     * @param core core
     * @param sharedCallSites optional shared call-site bundle owned by the caller
     */
    public EditorObjectBindingReadAccess(
            final VerifiedMemberResolver resolver,
            final MorphTargetOwnerLookup morphTargetAccess,
            final EditorObjectReadCore core,
            final GeneratedEditorObjectCallSites sharedCallSites) {
        this.resolver = resolver;
        this.ownsCallSites = sharedCallSites == null;
        this.callSites = sharedCallSites != null ? sharedCallSites : GeneratedEditorObjectCallSites.bind(this.resolver);
        this.morphTargetAccess = morphTargetAccess;
        this.core = core;
    }

    @Override
    public void close() {
        if (ownsCallSites) {
            callSites.close();
        }
    }

    /**
     * Performs active read snapshot on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @return active read snapshot result
     */
    public ReadSnapshotState activeReadSnapshot(final String identity, final Object source, final Object model) {
        return core.sourceBatchActive() ? null : core.activeReadSnapshot(identity, source, model);
    }

    /**
     * Performs art mesh ids by guid object on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param supplier supplier
     * @return art mesh ids by guid object result
     */
    public java.util.IdentityHashMap<Object, ArtMeshId> artMeshIdsByGuidObject(
            final String identity,
            final Object source,
            final Object model,
            final java.util.function.Supplier<java.util.IdentityHashMap<Object, ArtMeshId>> supplier) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null) {
            return scope.artMeshIdsByGuidObject(supplier);
        }
        return supplier.get();
    }

    /**
     * Performs parameter bindings on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param parameterId parameter id
     * @return parameter bindings result
     */
    public List<ParameterBinding> parameterBindings(
            final String identity, final Object source, final Object model, final ParameterId parameterId) {
        Objects.requireNonNull(parameterId, "parameterId");
        requireBindingReadAuthorized();
        final ReadSnapshotState scope =
                core.sourceBatchActive() ? null : core.activeReadSnapshot(identity, source, model);
        if (scope != null) {
            Map<ParameterId, List<ParameterBinding>> index = scope.parameterBindingsByParameterId();
            if (index == null) {
                index = buildParameterBindingIndex(identity, source, model, scope);
                scope.setParameterBindingsByParameterId(index);
            } else {
                core.requireCurrent(identity, model);
            }
            return index.getOrDefault(parameterId, List.of());
        }
        return scanParameterBindingsUnscoped(identity, source, model, parameterId);
    }

    private Map<ParameterId, List<ParameterBinding>> buildParameterBindingIndex(
            final String identity, final Object source, final Object model, final ReadSnapshotState scope) {
        final HashMap<ParameterId, ArrayList<ParameterBinding>> mutable = new HashMap<>();
        for (ObjectRef value : core.artMeshes(identity, source, model)) {
            indexObjectBindings(
                    mutable,
                    identity,
                    source,
                    model,
                    value.source(),
                    ParameterBindingTarget.artMesh(new ArtMeshId(value.id())));
        }
        if (resolver.authorizesFeature(
                EditorArtPathSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathSelectorContract.CAPABILITY_ID,
                EditorArtPathSelectorContract.READ_ALIASES)) {
            for (ArtPathRef value : core.artPathRefs(identity, source, model)) {
                indexObjectBindings(
                        mutable,
                        identity,
                        source,
                        model,
                        value.source(),
                        ParameterBindingTarget.artPath(new ArtPathId(value.id())));
            }
        }
        for (DeformerRef value : core.deformerRefs(identity, source, model)) {
            final ParameterBindingTarget target = value.kind() == Kind.WARP
                    ? ParameterBindingTarget.warpDeformer(new DeformerId(value.id()))
                    : ParameterBindingTarget.rotationDeformer(new DeformerId(value.id()));
            indexObjectBindings(mutable, identity, source, model, value.source(), target);
        }
        if (resolver.hasAlias("cubism.editor-model.model-source.all-glues")
                && resolver.hasAlias("cubism.editor-model.glue-source.class")) {
            for (GlueRef value : core.glueRefs(identity, source, model)) {
                indexObjectBindings(
                        mutable,
                        identity,
                        source,
                        model,
                        value.source(),
                        ParameterBindingTarget.glue(new GlueId(value.id())));
            }
        }
        if (hasPartBindingAliases()) {
            for (NamedSource part : scope.partSources(() -> enumeratePartSources(source))) {
                indexObjectBindings(
                        mutable,
                        identity,
                        source,
                        model,
                        part.source(),
                        ParameterBindingTarget.part(new PartId(part.id())));
            }
        }
        if (hasAliasBindingAliases()) {
            for (NamedSource alias : scope.aliasSources(() -> enumerateAliasSources(source))) {
                indexObjectBindings(
                        mutable,
                        identity,
                        source,
                        model,
                        alias.source(),
                        ParameterBindingTarget.alias(new AliasId(alias.id())));
            }
        }
        if (mutable.isEmpty()) {
            return Map.of();
        }
        final HashMap<ParameterId, List<ParameterBinding>> frozen =
                new HashMap<>(Math.max(16, (int) (mutable.size() / 0.75F) + 1));
        for (Map.Entry<ParameterId, ArrayList<ParameterBinding>> entry : mutable.entrySet()) {
            frozen.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return Collections.unmodifiableMap(frozen);
    }

    private void indexObjectBindings(
            final Map<ParameterId, ArrayList<ParameterBinding>> mutable,
            final String identity,
            final Object source,
            final Object model,
            final Object objectSource,
            final ParameterBindingTarget target) {
        for (ParameterBinding binding : parameterBindings(identity, source, model, objectSource, target)) {
            mutable.computeIfAbsent(binding.parameterId(), ignored -> new ArrayList<>())
                    .add(binding);
        }
    }

    private List<ParameterBinding> scanParameterBindingsUnscoped(
            final String identity, final Object source, final Object model, final ParameterId parameterId) {
        final ArrayList<ParameterBinding> result = new ArrayList<>();
        for (ObjectRef value : core.artMeshes(identity, source, model)) {
            parameterBindings(
                            identity,
                            source,
                            model,
                            value.source(),
                            ParameterBindingTarget.artMesh(new ArtMeshId(value.id())))
                    .stream()
                    .filter(binding -> binding.parameterId().equals(parameterId))
                    .forEach(result::add);
        }
        if (resolver.authorizesFeature(
                EditorArtPathSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathSelectorContract.CAPABILITY_ID,
                EditorArtPathSelectorContract.READ_ALIASES)) {
            for (ArtPathRef value : core.artPathRefs(identity, source, model)) {
                parameterBindings(
                                identity,
                                source,
                                model,
                                value.source(),
                                ParameterBindingTarget.artPath(new ArtPathId(value.id())))
                        .stream()
                        .filter(binding -> binding.parameterId().equals(parameterId))
                        .forEach(result::add);
            }
        }
        for (DeformerRef value : core.deformerRefs(identity, source, model)) {
            final ParameterBindingTarget target = value.kind() == Kind.WARP
                    ? ParameterBindingTarget.warpDeformer(new DeformerId(value.id()))
                    : ParameterBindingTarget.rotationDeformer(new DeformerId(value.id()));
            parameterBindings(identity, source, model, value.source(), target).stream()
                    .filter(binding -> binding.parameterId().equals(parameterId))
                    .forEach(result::add);
        }
        if (resolver.hasAlias("cubism.editor-model.model-source.all-glues")
                && resolver.hasAlias("cubism.editor-model.glue-source.class")) {
            for (GlueRef value : core.glueRefs(identity, source, model)) {
                parameterBindings(
                                identity,
                                source,
                                model,
                                value.source(),
                                ParameterBindingTarget.glue(new GlueId(value.id())))
                        .stream()
                        .filter(binding -> binding.parameterId().equals(parameterId))
                        .forEach(result::add);
            }
        }
        if (hasPartBindingAliases()) {
            for (NamedSource part : enumeratePartSources(source)) {
                parameterBindings(
                                identity,
                                source,
                                model,
                                part.source(),
                                ParameterBindingTarget.part(new PartId(part.id())))
                        .stream()
                        .filter(binding -> binding.parameterId().equals(parameterId))
                        .forEach(result::add);
            }
        }
        if (hasAliasBindingAliases()) {
            for (NamedSource alias : enumerateAliasSources(source)) {
                parameterBindings(
                                identity,
                                source,
                                model,
                                alias.source(),
                                ParameterBindingTarget.alias(new AliasId(alias.id())))
                        .stream()
                        .filter(binding -> binding.parameterId().equals(parameterId))
                        .forEach(result::add);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Performs target bindings on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param parameterId parameter id
     * @param target target
     * @return target bindings result
     */
    public List<ParameterBinding> targetBindings(
            String identity, Object source, Object model, ParameterId parameterId, ParameterBindingTarget target) {
        requireBindingReadAuthorized();
        final Object owner = bindingTargetSource(identity, source, model, target);
        return parameterBindings(identity, source, model, owner, target).stream()
                .filter(binding -> binding.parameterId().equals(parameterId))
                .toList();
    }

    /**
     * Performs binding target source on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param target target
     * @return binding target source result
     */
    public Object bindingTargetSource(
            final String identity, final Object source, final Object model, final ParameterBindingTarget target) {
        Objects.requireNonNull(target, "target");
        final ReadSnapshotState scope = core.activeReadSnapshot(identity, source, model);
        return switch (target.type()) {
            case ART_MESH -> {
                if (scope != null && !core.sourceBatchActive()) {
                    core.requireCurrent(identity, model);
                    final Object found = scope.artMeshSourceById(() -> core.artMeshes(identity, source, model))
                            .get(target.id());
                    if (found != null) {
                        yield found;
                    }
                    throw stale("ArtMesh", target.id());
                }
                yield core.artMeshes(identity, source, model).stream()
                        .filter(value -> value.id().equals(target.id()))
                        .map(ObjectRef::source)
                        .findFirst()
                        .orElseThrow(() -> stale("ArtMesh", target.id()));
            }
            case ART_PATH -> {
                if (scope != null) {
                    core.requireCurrent(identity, model);
                    final Object found = scope.artPathSourceById(() -> core.artPathRefs(identity, source, model))
                            .get(target.id());
                    if (found != null) {
                        yield found;
                    }
                    throw stale("ArtPath", target.id());
                }
                yield core.artPathRefs(identity, source, model).stream()
                        .filter(value -> value.id().equals(target.id()))
                        .map(ArtPathRef::source)
                        .findFirst()
                        .orElseThrow(() -> stale("ArtPath", target.id()));
            }
            case WARP_DEFORMER, ROTATION_DEFORMER -> {
                final Kind expectedKind =
                        target.type() == dev.turboism.sdk.cubism.model.ParameterBindingTargetType.WARP_DEFORMER
                                ? Kind.WARP
                                : Kind.ROTATION;
                if (scope != null) {
                    core.requireCurrent(identity, model);
                    final Object found = scope.deformerSourceById(
                                    expectedKind, () -> core.deformerRefs(identity, source, model))
                            .get(target.id());
                    if (found != null) {
                        yield found;
                    }
                    throw stale("Deformer", target.id());
                }
                yield core.deformerRefs(identity, source, model).stream()
                        .filter(value -> value.id().equals(target.id()))
                        .filter(value -> value.kind() == expectedKind)
                        .map(DeformerRef::source)
                        .findFirst()
                        .orElseThrow(() -> stale("Deformer", target.id()));
            }
            case GLUE -> {
                if (scope != null) {
                    core.requireCurrent(identity, model);
                    final Object found = scope.glueSourceById(() -> core.glueRefs(identity, source, model))
                            .get(target.id());
                    if (found != null) {
                        yield found;
                    }
                    throw stale("Glue", target.id());
                }
                yield core.glueRefs(identity, source, model).stream()
                        .filter(value -> value.id().equals(target.id()))
                        .map(GlueRef::source)
                        .findFirst()
                        .orElseThrow(() -> stale("Glue", target.id()));
            }
            case PART -> {
                if (!hasPartBindingAliases()) {
                    throw new UnsupportedOperationException("Part parameter bindings require verified host evidence.");
                }
                if (scope != null) {
                    core.requireCurrent(identity, model);
                    final Object found = scope.partSourceById(() -> enumeratePartSources(source))
                            .get(target.id());
                    if (found != null) {
                        yield found;
                    }
                    throw stale("Part", target.id());
                }
                for (NamedSource part : enumeratePartSources(source)) {
                    if (part.id().equals(target.id())) {
                        yield part.source();
                    }
                }
                throw stale("Part", target.id());
            }
            case ALIAS -> {
                if (!hasAliasBindingAliases()) {
                    throw new UnsupportedOperationException(
                            "Alias parameter bindings require Cubism 5.3+ verified host evidence.");
                }
                if (scope != null) {
                    core.requireCurrent(identity, model);
                    final Object found = scope.aliasSourceById(() -> enumerateAliasSources(source))
                            .get(target.id());
                    if (found != null) {
                        yield found;
                    }
                    throw stale("Alias", target.id());
                }
                for (NamedSource alias : enumerateAliasSources(source)) {
                    if (alias.id().equals(target.id())) {
                        yield alias.source();
                    }
                }
                throw stale("Alias", target.id());
            }
        };
    }

    private boolean hasPartBindingAliases() {
        return resolver.hasAlias("cubism.editor-model.part-source.keyforms")
                && resolver.hasAlias("cubism.editor-model.model-source.parts")
                && resolver.hasAlias("cubism.editor-model.part-source.class");
    }

    private boolean hasAliasBindingAliases() {
        return resolver.hasAlias("cubism.editor-model.model-source.all-aliases")
                && resolver.hasAlias("cubism.editor-model.alias-source.class");
    }

    private List<NamedSource> enumeratePartSources(final Object source) {
        final List<?> raw = list(callSites.modelSourceParts().invoke(source), "Editor Part sources");
        final ArrayList<NamedSource> parts = new ArrayList<>(raw.size());
        for (Object partSource : raw) {
            if (!callSites.partSourceClass().isInstance(partSource)) continue;
            final String partId =
                    text(callSites.idValue().invoke(callSites.partSourceId().invoke(partSource)), "Editor Part ID");
            parts.add(new NamedSource(partId, partSource));
        }
        return List.copyOf(parts);
    }

    private List<NamedSource> enumerateAliasSources(final Object source) {
        final List<?> raw = list(callSites.modelSourceAllAliases().invoke(source), "Editor Alias sources");
        final ArrayList<NamedSource> aliases = new ArrayList<>(raw.size());
        for (Object aliasSource : raw) {
            if (!callSites.aliasSourceClass().isInstance(aliasSource)) continue;
            final String aliasId = text(
                    callSites
                            .idValue()
                            .invoke(callSites.parameterControllableSourceId().invoke(aliasSource)),
                    "Editor Alias ID");
            aliases.add(new NamedSource(aliasId, aliasSource));
        }
        return List.copyOf(aliases);
    }

    private void requireBindingReadAuthorized() {
        if (!resolver.authorizesFeature(
                EditorParameterBindingReadSelectorContract.ADAPTER_SLICE_ID,
                EditorParameterBindingReadSelectorContract.CAPABILITY_ID,
                EditorParameterBindingReadSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor parameter-binding reads require exact verified host evidence.");
        }
    }

    /**
     * Performs parameter bindings on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param objectSource object source
     * @param target target
     * @return parameter bindings result
     */
    public List<ParameterBinding> parameterBindings(
            final String identity,
            final Object source,
            final Object model,
            final Object objectSource,
            final ParameterBindingTarget target) {
        // One row per parameter, whatever container it appears in: the Editor can
        // hold the same parameter in the keyform grid (even several entries) and
        // in the morph-target-set. Keyform rows are inserted first (putIfAbsent
        // keeps the first keyform entry); morph rows are then put, replacing the
        // value for an existing key without moving it (the row keeps its keyform
        // position but becomes the BLEND_SHAPE binding) and appending new
        // parameters after. Morph (BLEND_SHAPE) always wins.
        final java.util.LinkedHashMap<ParameterId, ParameterBinding> byParameter = new java.util.LinkedHashMap<>();
        for (Object hostBinding : hostBindings(objectSource)) {
            final ParameterId parameterId = bindingParameterId(hostBinding);
            final List<?> hostKeys = list(callSites.keyformBindingKeys().invoke(hostBinding), "Editor binding keys");
            final ArrayList<ParameterBindingPoint> points = new ArrayList<>(hostKeys.size());
            for (int index = 0; index < hostKeys.size(); index++) {
                final float value = number(hostKeys.get(index), "Editor binding key");
                points.add(new ParameterBindingPoint(
                        new ParameterBindingPointId(parameterId.value() + ":" + index), value));
            }
            byParameter.putIfAbsent(
                    parameterId,
                    new ParameterBinding(target, parameterId, ParameterBindingFamily.KEYFORM_GRID, points));
        }
        for (ParameterBinding morph : morphParameterBindings(identity, source, model, objectSource, target)) {
            byParameter.put(morph.parameterId(), morph);
        }
        return List.copyOf(byParameter.values());
    }

    /**
     * Morph-target bindings of one object source, keyform grid first, morph after.
     *
     * <p>Morph containers are an Editor concept the Core backend does not expose:
     * when the verified plan lacks the morph-target capability the morph portion
     * is dropped (fail soft) while the keyform portion keeps its fail behavior.</p>
     */
    private List<ParameterBinding> morphParameterBindings(
            final String identity,
            final Object source,
            final Object model,
            final Object objectSource,
            final ParameterBindingTarget target) {
        final java.util.LinkedHashMap<ParameterId, List<ParameterBindingPoint>> pointsByParameter =
                new java.util.LinkedHashMap<>();
        try {
            final List<dev.turboism.sdk.cubism.model.MorphTarget> morphTargets = morphTargetAccess
                    .morphTargets(identity, source, model, objectSource)
                    .all();
            for (int index = 0; index < morphTargets.size(); index++) {
                final dev.turboism.sdk.cubism.model.MorphTarget morphTarget = morphTargets.get(index);
                final ParameterId parameterId = morphTarget.parameterId();
                pointsByParameter
                        .computeIfAbsent(parameterId, ignored -> new ArrayList<>())
                        .add(new ParameterBindingPoint(
                                new ParameterBindingPointId(parameterId.value() + ":morph:" + index),
                                morphTarget.keyValue()));
            }
        } catch (UnsupportedOperationException unsupported) {
            return List.of();
        }
        return pointsByParameter.entrySet().stream()
                .map(entry -> new ParameterBinding(
                        target, entry.getKey(), ParameterBindingFamily.BLEND_SHAPE, List.copyOf(entry.getValue())))
                .toList();
    }

    /**
     * Whether the parameter is marked Combined in the Editor. Resolution failures
     * (absent mapping, invalid host value) fail soft and report non-combined.
     * @param model model
     * @param parameterId parameter id
     * @return parameter combined result
     */
    public boolean parameterCombined(final Object model, final ParameterId parameterId) {
        try {
            final Object parameterSet = callSites.modelParameterSet().invoke(model);
            final List<?> parameters =
                    list(callSites.parameterSetParameters().invoke(parameterSet), "Editor parameter collection");
            for (Object parameter : parameters) {
                if (!callSites.parameterClass().isInstance(parameter)) {
                    continue;
                }
                final String id = text(
                        callSites.idValue().invoke(callSites.parameterId().invoke(parameter)), "Editor parameter ID");
                if (!parameterId.value().equals(id)) {
                    continue;
                }
                final Object source = callSites.parameterSource().invoke(parameter);
                final Object raw = callSites.parameterSourceCombined().invoke(source);
                return raw instanceof Boolean combined && combined;
            }
        } catch (RuntimeException unavailable) {
            return false;
        }
        return false;
    }

    /**
     * Performs parameter ids on the active editor adapter.
     *
     * @param objectSource object source
     * @return parameter ids result
     */
    public List<ParameterId> parameterIds(final Object objectSource) {
        final java.util.HashSet<ParameterId> unique = new java.util.HashSet<>();
        final ArrayList<ParameterId> result = new ArrayList<>();
        for (Object hostBinding : hostBindings(objectSource)) {
            final ParameterId id = bindingParameterId(hostBinding);
            if (!unique.add(id)) throw unavailable("Editor keyform binding parameters are not unique.");
            result.add(id);
        }
        return List.copyOf(result);
    }

    private List<?> hostBindings(final Object objectSource) {
        requireBindingReadAuthorized();
        final Object grid = callSites.parameterControllableKeyformGrid().invoke(objectSource);
        if (!callSites.keyformGridClass().isInstance(grid)) {
            throw unavailable("Editor keyform grid is unavailable.");
        }
        final List<?> bindings = list(callSites.keyformGridBindings().invoke(grid), "Editor keyform bindings");
        for (Object binding : bindings) {
            if (!callSites.keyformBindingClass().isInstance(binding)) {
                throw unavailable("Editor keyform binding is invalid.");
            }
        }
        return bindings;
    }

    private ParameterId bindingParameterId(final Object hostBinding) {
        final Object hostId = callSites.keyformBindingParameterId().invoke(hostBinding);
        return new ParameterId(text(callSites.idValue().invoke(hostId), "Editor binding parameter ID"));
    }
}
