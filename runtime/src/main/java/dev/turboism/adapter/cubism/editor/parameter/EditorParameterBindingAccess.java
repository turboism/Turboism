package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAliasSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterBindingWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartKeyformSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingPoint;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTargetType;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/** Serial exact-version Editor authoring path for one parameter's object bindings. */
public final class EditorParameterBindingAccess implements ParameterBindingOperations {
    private static final String BLEND_AUTHORING_LABEL = "Open blend authoring";
    private static final String STALE_BLEND_SOURCE = "Blend source identity changed.";

    /**
     * Performs current guard on the active editor adapter.
     *
     * @return current guard result
     */
    @FunctionalInterface
    public interface CurrentGuard {
        /**
         * Performs require current on the active editor adapter.
         *
         * @param identity identity
         * @param model model
         */
        void requireCurrent(String identity, Object model);
    }

    /**
     * Performs binding reader on the active editor adapter.
     *
     * @return binding reader result
     */
    @FunctionalInterface
    public interface BindingReader {
        /**
         * Performs read on the active editor adapter.
         *
         * @param identity identity
         * @param source source
         * @param model model
         * @param parameterId parameter id
         * @param target target
         * @return read result
         */
        List<ParameterBinding> read(
                String identity, Object source, Object model, ParameterId parameterId, ParameterBindingTarget target);
    }

    /**
     * Performs target lookup on the active editor adapter.
     *
     * @return target lookup result
     */
    @FunctionalInterface
    public interface TargetLookup {
        /**
         * Performs find on the active editor adapter.
         *
         * @param identity identity
         * @param source source
         * @param model model
         * @param target target
         * @return find result
         */
        Object find(String identity, Object source, Object model, ParameterBindingTarget target);
    }

    /**
     * Performs parameter source lookup on the active editor adapter.
     *
     * @return parameter source lookup result
     */
    @FunctionalInterface
    public interface ParameterSourceLookup {
        /**
         * Performs find on the active editor adapter.
         *
         * @param model model
         * @param parameterId parameter id
         * @return find result
         */
        Object find(Object model, ParameterId parameterId);
    }

    private static final float EPSILON = 0.000001F;

    private final VerifiedMemberResolver resolver;
    private final String identity;
    private final Object modelSource;
    private final Object model;
    private final ParameterId parameterId;
    private final CurrentGuard currentGuard;
    private final BindingReader bindingReader;
    private final TargetLookup targetLookup;
    private final ParameterSourceLookup parameterSourceLookup;
    private final EditorAuthoringTransactionCoordinator coordinator;
    private final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding;
    private final EditorAuthoringWriter writer;

    /**
     * Creates a new editor parameter binding access instance.
     *
     * @param resolver resolver
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param parameterId parameter id
     * @param currentGuard current guard
     * @param bindingReader binding reader
     * @param targetLookup target lookup
     * @param parameterSourceLookup parameter source lookup
     * @param coordinator coordinator
     * @param authoringBinding authoring binding
     * @param writer writer
     */
    public EditorParameterBindingAccess(
            final VerifiedMemberResolver resolver,
            final String identity,
            final Object modelSource,
            final Object model,
            final ParameterId parameterId,
            final CurrentGuard currentGuard,
            final BindingReader bindingReader,
            final TargetLookup targetLookup,
            final ParameterSourceLookup parameterSourceLookup,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding,
            final EditorAuthoringWriter writer) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.identity = Objects.requireNonNull(identity, "identity");
        this.modelSource = Objects.requireNonNull(modelSource, "modelSource");
        this.model = Objects.requireNonNull(model, "model");
        this.parameterId = Objects.requireNonNull(parameterId, "parameterId");
        this.currentGuard = Objects.requireNonNull(currentGuard, "currentGuard");
        this.bindingReader = Objects.requireNonNull(bindingReader, "bindingReader");
        this.targetLookup = Objects.requireNonNull(targetLookup, "targetLookup");
        this.parameterSourceLookup = Objects.requireNonNull(parameterSourceLookup, "parameterSourceLookup");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.authoringBinding = Objects.requireNonNull(authoringBinding, "authoringBinding");
        this.writer = Objects.requireNonNull(writer, "writer");
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterInterpolation interpolation(final ParameterBindingTarget target) {
        Objects.requireNonNull(target, "target");
        return EditorHostThread.dispatch("Cubism parameter interpolation read", () -> {
            currentGuard.requireCurrent(identity, model);
            final Object source = targetLookup.find(identity, modelSource, model, target);
            return new EditorParameterInterpolationAccess(resolver, writer).read(target, source, parameterGuid());
        });
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterInterpolationDiagnostics interpolationDiagnostics(
            final ParameterBindingTarget target) {
        Objects.requireNonNull(target, "target");
        return EditorHostThread.dispatch("Cubism parameter interpolation diagnostics read", () -> {
            currentGuard.requireCurrent(identity, model);
            final Object source = targetLookup.find(identity, modelSource, model, target);
            return new EditorParameterInterpolationAccess(resolver, writer)
                    .readDiagnostics(target, source, parameterGuid());
        });
    }

    @Override
    public void setInterpolation(
            final ParameterBindingTarget target, final dev.turboism.sdk.cubism.model.ParameterInterpolation settings) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(settings, "settings");
        EditorHostThread.dispatch("Cubism parameter interpolation write", () -> {
            currentGuard.requireCurrent(identity, model);
            requireAuthorized(target.type());
            final Object source = targetLookup.find(identity, modelSource, model, target);
            new EditorParameterInterpolationAccess(resolver, writer)
                    .write(
                            source,
                            modelSource,
                            target,
                            parameterGuid(),
                            settings,
                            () -> {
                                currentGuard.requireCurrent(identity, model);
                                if (targetLookup.find(identity, modelSource, model, target) != source) {
                                    throw new IllegalStateException("Interpolation source identity changed.");
                                }
                            },
                            coordinator,
                            Objects.requireNonNull(authoringBinding.get(), "authoring binding"));
            return null;
        });
    }

    @Override
    public dev.turboism.sdk.cubism.model.BlendShapeOperations blendShapes(ParameterBindingTarget target) {
        Objects.requireNonNull(target);
        return EditorHostThread.dispatch(BLEND_AUTHORING_LABEL, () -> {
            currentGuard.requireCurrent(identity, model);
            Object source = targetLookup.find(identity, modelSource, model, target);
            Object parameter = parameterSourceLookup.find(model, parameterId);
            Runnable current = () -> {
                currentGuard.requireCurrent(identity, model);
                if (targetLookup.find(identity, modelSource, model, target) != source
                        || parameterSourceLookup.find(model, parameterId) != parameter)
                    throw new IllegalStateException(STALE_BLEND_SOURCE);
            };
            return new NativeBlendShapeBridge(
                    resolver,
                    target,
                    parameterId,
                    source,
                    parameter,
                    modelSource,
                    model,
                    current,
                    writer,
                    coordinator,
                    authoringBinding);
        });
    }

    @Override
    public void bind(final ParameterBindingTarget target, final List<ParameterBindingPoint> points) {
        bindValues(target, values(points, true));
    }

    @Override
    public void bindValues(final ParameterBindingTarget target, final List<Float> values) {
        Objects.requireNonNull(target, "target");
        final List<Float> copy = List.copyOf(Objects.requireNonNull(values, "values"));
        if (copy.isEmpty()) throw new IllegalArgumentException("values must not be empty");
        final ArrayList<Float> desired = new ArrayList<>(copy.size());
        for (float value : copy) requireAbsent(desired, value);
        desired.sort(Comparator.naturalOrder());
        if (binding(target) != null) {
            throw new IllegalStateException("The target is already bound to this parameter.");
        }
        mutate(target, "Bind Parameter", desired, grid -> {
            final Object guid = parameterGuid();
            for (float value : desired) {
                resolver.invoke("cubism.editor-model.keyform-grid.add-key", grid, Float.valueOf(value), guid);
            }
        });
    }

    @Override
    public void createPoint(final ParameterBindingTarget target, final ParameterBindingPoint point) {
        Objects.requireNonNull(point, "point");
        final ParameterBinding current = requireBinding(target);
        final ArrayList<Float> desired = new ArrayList<>(
                current.points().stream().map(ParameterBindingPoint::value).toList());
        requireAbsent(desired, point.value());
        desired.sort(Float::compare);
        mutate(
                target,
                "Create Parameter Binding Point",
                desired,
                grid -> resolver.invoke(
                        "cubism.editor-model.keyform-grid.add-key",
                        grid,
                        Float.valueOf(point.value()),
                        parameterGuid()));
    }

    @Override
    public void movePoint(
            final ParameterBindingTarget target, final ParameterBindingPointId pointId, final float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("value must be finite");
        final ParameterBinding current = requireBinding(target);
        final int index = pointIndex(current, Objects.requireNonNull(pointId, "pointId"));
        final ArrayList<Float> before = values(current.points(), false);
        if (near(before.get(index), value)) return;
        for (int other = 0; other < before.size(); other++) {
            if (other != index && near(before.get(other), value)) {
                throw new IllegalStateException("A binding point already exists at the requested value.");
            }
        }
        final ArrayList<Float> after = new ArrayList<>(before);
        after.set(index, value);
        after.sort(Float::compare);
        mutate(
                target,
                "Move Parameter Binding Point",
                after,
                grid -> resolver.invoke(
                        "cubism.editor-model.keyform-grid.rearrange-keys",
                        grid,
                        parameterGuid(),
                        List.copyOf(before),
                        List.copyOf(after)));
    }

    @Override
    public void deletePoint(final ParameterBindingTarget target, final ParameterBindingPointId pointId) {
        final ParameterBinding current = requireBinding(target);
        if (current.points().size() == 1) {
            throw new IllegalStateException("Deleting the last binding point is not allowed; use unbind.");
        }
        final int index = pointIndex(current, Objects.requireNonNull(pointId, "pointId"));
        final float value = current.points().get(index).value();
        final var desired = values(current.points(), false);
        desired.remove(index);
        mutate(
                target,
                "Delete Parameter Binding Point",
                desired,
                grid -> resolver.invoke(
                        "cubism.editor-model.keyform-grid.remove-key", grid, Float.valueOf(value), parameterGuid()));
    }

    @Override
    public void unbind(final ParameterBindingTarget target) {
        if (binding(target) == null) return;
        mutate(
                target,
                "Unbind Parameter",
                List.of(),
                grid -> resolver.invoke(
                        "cubism.editor-model.keyform-grid.remove-all-key",
                        grid,
                        resolver.invoke("cubism.editor-model.model.parameter-set", model),
                        parameterGuid()));
    }

    private void mutate(
            final ParameterBindingTarget target,
            final String action,
            final List<Float> desired,
            final java.util.function.Consumer<Object> mutation) {
        EditorHostThread.dispatch("Cubism parameter binding write", () -> {
            mutateOnEdt(target, action, desired, mutation);
            return null;
        });
    }

    private void mutateOnEdt(
            final ParameterBindingTarget target,
            final String action,
            final List<Float> desired,
            final java.util.function.Consumer<Object> mutation) {
        EditorHostThread.requireHostThread("Cubism parameter binding write");
        requireAuthorized(target.type());
        currentGuard.requireCurrent(identity, model);
        final Object objectSource = targetLookup.find(identity, modelSource, model, target);
        final Object grid = resolver.invoke("cubism.editor-model.parameter-controllable.keyform-grid", objectSource);
        final String family, capability;
        switch (target.type()) {
            case ART_MESH -> {
                family = "art-mesh";
                capability = EditorParameterBindingWriteSelectorContract.ART_MESH_CAPABILITY_ID;
            }
            case WARP_DEFORMER -> {
                family = "warp-deformer";
                capability = EditorParameterBindingWriteSelectorContract.WARP_CAPABILITY_ID;
            }
            case ROTATION_DEFORMER -> {
                family = "rotation-deformer";
                capability = EditorParameterBindingWriteSelectorContract.ROTATION_CAPABILITY_ID;
            }
            case GLUE -> {
                family = "glue";
                capability = EditorParameterBindingWriteSelectorContract.GLUE_CAPABILITY_ID;
            }
            case PART -> {
                family = "part";
                capability = EditorPartKeyformSelectorContract.CAPABILITY_ID;
            }
            case ALIAS -> {
                family = "alias";
                capability = EditorAliasSelectorContract.CAPABILITY_ID;
            }
            default ->
                throw new UnsupportedOperationException(
                        "Transactional binding requires a verified stored authoring snapshot.");
        }
        // Ambient-only stricter gate: a standalone root keeps the base capability gate, so a
        // plugin without the transaction capability can still write outside an ambient root.
        if (coordinator.ambientScopeActive()
                && !resolver.authorizesFeature(
                        EditorParameterBindingWriteSelectorContract.ADAPTER_SLICE_ID,
                        capability,
                        EditorParameterBindingWriteSelectorContract.TRANSACTION_REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException("Transactional binding requires verified native recovery.");
        }
        final Supplier<BindingSnapshot> reader = () -> {
            currentGuard.requireCurrent(identity, model);
            if (targetLookup.find(identity, modelSource, model, target) != objectSource)
                throw new IllegalStateException("Binding source identity changed.");
            return bindingSnapshot(target, objectSource);
        };
        final var before = reader.get();
        final String operationId = "cubism." + family + ".parameter-binding";
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object[] undo = new Object[1];
        writer.apply(EditorAuthoringWrite.of(operationId, "Turboism: " + action)
                .subject(binding.modelIdentity() + ":" + family + ":" + target.id())
                .admit((edit, label) -> {
                    final Object handler =
                            resolver.invoke("cubism.editor-model.parameter-controllable-source.handler", objectSource);
                    undo[0] = resolver.invoke(
                            "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit",
                            handler,
                            label);
                    if (!Boolean.TRUE.equals(
                            resolver.invoke("cubism.editor-model.undo.add", edit, undo[0], Boolean.TRUE))) {
                        throw new IllegalStateException("Cubism rejected the parameter-binding Undo entry.");
                    }
                    // Native GroupUndo fires its root event after every child has restored
                    // the source bank. Refreshing here once avoids evaluating intermediate
                    // banks and repeatedly rebuilding all unrelated mesh instances.
                    if (coordinator.claimRootUndoListener(
                            binding, edit, "parameter-binding.refresh:" + target.type())) {
                        final Object listener =
                                resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                    refresh(app, target.type());
                                    return null;
                                });
                        final Object accepted =
                                resolver.invoke("cubism.editor-model.undo.add-listener", edit, listener);
                        if (Boolean.FALSE.equals(accepted)) {
                            throw new IllegalStateException(
                                    "Cubism rejected the parameter-binding root Undo listener.");
                        }
                    }
                })
                .mutate(() -> {
                    currentGuard.requireCurrent(identity, model);
                    if (targetLookup.find(identity, modelSource, model, target) != objectSource
                            || !reader.get().equals(before)) {
                        throw new IllegalStateException("Binding source changed before mutation.");
                    }
                    mutation.accept(grid);
                    coordinator.evaluateStoredSource(
                            binding,
                            modelSource,
                            () -> resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource));
                })
                .verifyApplied(() -> {
                    final var after = reader.get();
                    final var axes = after.axes().stream()
                            .filter(axis -> axis.parameterId().equals(parameterId))
                            .toList();
                    return (desired.isEmpty()
                                    ? axes.isEmpty()
                                    : axes.size() == 1 && axes.get(0).keys().equals(desired))
                            && after.protectedState().equals(before.protectedState())
                            && after.axes().stream()
                                    .filter(axis -> !axis.parameterId().equals(parameterId))
                                    .toList()
                                    .equals(before.axes().stream()
                                            .filter(axis -> !axis.parameterId().equals(parameterId))
                                            .toList());
                })
                .compensate(() -> {
                    currentGuard.requireCurrent(identity, model);
                    if (targetLookup.find(identity, modelSource, model, target) != objectSource)
                        throw new IllegalStateException("Binding recovery source identity changed.");
                    if (undo[0] != null) resolver.invoke("cubism.editor-model.undo.execute-undo", undo[0]);
                    resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                })
                .restored(() -> coordinator.isCreatedTargetRestored(binding, objectSource)
                        || bindingSnapshotRestored(target, objectSource, before))
                // MODEL_INSTANCES is intentionally absent: the stored-source evaluation above
                // already refreshed the native instances once for this write, and the commit
                // refresh must not repeat it.
                .refresh(Set.of(
                        EditorRefreshRequirement.PARAMETER_PALETTE,
                        target.type() == ParameterBindingTargetType.ART_MESH
                                        || target.type() == ParameterBindingTargetType.GLUE
                                        || target.type() == ParameterBindingTargetType.PART
                                        || target.type() == ParameterBindingTargetType.ALIAS
                                ? EditorRefreshRequirement.PART_PALETTE
                                : EditorRefreshRequirement.DEFORMER_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .detail(new HistoryEntryDetail(
                        action,
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.turboism(binding.pluginId(), operationId),
                        List.of(new HistoryTarget(target.type().name(), Optional.of(target.id()), Optional.empty())),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("parameterBinding:" + parameterId.value()),
                                Optional.of(historyKeys(before.axes().stream()
                                        .filter(axis -> axis.parameterId().equals(parameterId))
                                        .flatMap(axis -> axis.keys().stream())
                                        .toList())),
                                Optional.of(historyKeys(desired)))),
                        Optional.empty(),
                        Optional.of("history.detail.binding-forms-unrecorded")))
                .build());
    }

    private boolean bindingSnapshotRestored(
            final ParameterBindingTarget target, final Object source, final BindingSnapshot before) {
        currentGuard.requireCurrent(identity, model);
        if (targetLookup.find(identity, modelSource, model, target) != source)
            throw new IllegalStateException("Binding recovery source identity changed.");
        try {
            return bindingSnapshot(target, source).equals(before);
        } catch (RuntimeException unreadable) {
            // Partial native mutations can make a grid temporarily undecodable. For the
            // same current native source the admitted ALL_EDIT Undo remains the recovery
            // authority. A second complete snapshot check must still prove restoration.
            return false;
        }
    }

    private record BindingAxis(ParameterId parameterId, List<Float> keys, Object exactAxis) {}

    private record BindingSnapshot(Object exact, List<?> protectedState, List<BindingAxis> axes) {}

    private BindingSnapshot bindingSnapshot(final ParameterBindingTarget target, final Object source) {
        if (target.type() == ParameterBindingTargetType.ART_MESH) {
            final var value = new EditorArtMeshAuthoringReadAccess(resolver).read(new ArtMeshId(target.id()), source);
            return new BindingSnapshot(
                    value,
                    List.of(value.sourceGuid(), value.sourceGeometry(), value.morphKeys()),
                    value.axes().stream()
                            .map(a -> new BindingAxis(a.parameterId(), a.keys(), a))
                            .toList());
        }
        if (target.type() == ParameterBindingTargetType.ART_PATH) {
            return artPathBindingSnapshot(source);
        }
        if (target.type() == ParameterBindingTargetType.ROTATION_DEFORMER) {
            final var value = new EditorRotationAuthoringReadAccess(resolver).read(new DeformerId(target.id()), source);
            return new BindingSnapshot(
                    value,
                    List.of(value.sourceGuid(), value.baseAngle()),
                    value.axes().stream()
                            .map(a -> new BindingAxis(a.parameterId(), a.keys(), a))
                            .toList());
        }
        if (target.type() == ParameterBindingTargetType.GLUE) {
            final var value = new EditorGlueAuthoringReadAccess(resolver).read(new GlueId(target.id()), source);
            return new BindingSnapshot(
                    value,
                    List.of(
                            value.sourceGuid(),
                            value.drawableAGuid(),
                            value.drawableBGuid(),
                            value.bindVertexUids(),
                            value.weights()),
                    value.axes().stream()
                            .map(a -> new BindingAxis(a.parameterId(), a.keys(), a))
                            .toList());
        }
        if (target.type() == ParameterBindingTargetType.PART) {
            final var value = new EditorPartAuthoringReadAccess(resolver).read(new PartId(target.id()), source);
            return new BindingSnapshot(
                    value,
                    List.of(value.sourceGuid(), value.useOffscreen(), value.morphKeys()),
                    value.axes().stream()
                            .map(a -> new BindingAxis(a.parameterId(), a.keys(), a))
                            .toList());
        }
        if (target.type() == ParameterBindingTargetType.ALIAS) {
            final var value = EditorAliasAccess.readSnapshot(resolver, new AliasId(target.id()), source);
            return new BindingSnapshot(
                    value,
                    List.of(value.sourceGuid(), value.referenceObjectGuid(), value.useOffscreen(), value.morphKeys()),
                    value.axes().stream()
                            .map(a -> new BindingAxis(a.parameterId(), a.keys(), a))
                            .toList());
        }
        final var value = new EditorWarpAuthoringReadAccess(resolver).read(new DeformerId(target.id()), source);
        return new BindingSnapshot(
                value,
                List.of(value.sourceGuid(), value.rows(), value.columns(), value.quadTransform()),
                value.axes().stream()
                        .map(a -> new BindingAxis(a.parameterId(), a.keys(), a))
                        .toList());
    }

    /** History is a bounded partial description; native Undo retains every key and form. */
    private static String historyKeys(final List<Float> keys) {
        final String values = keys.toString();
        if (values.length() <= 256) return values;
        return keys.size() + " keys; first=" + keys.get(0) + "; last=" + keys.get(keys.size() - 1);
    }

    private void refresh(final Object app, final ParameterBindingTargetType type) {
        resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
        final Object pack = resolver.invoke("cubism.editor-model.app-controller.complete-pack", app);
        resolver.invoke("cubism.editor-model.complete-pack.update-parameter", pack, Boolean.TRUE);
        if (type == ParameterBindingTargetType.ART_MESH
                || type == ParameterBindingTargetType.ART_PATH
                || type == ParameterBindingTargetType.GLUE
                || type == ParameterBindingTargetType.PART
                || type == ParameterBindingTargetType.ALIAS) {
            resolver.invoke("cubism.editor-model.complete-pack.update-part-palette", pack, Boolean.TRUE);
        } else {
            resolver.invoke("cubism.editor-model.complete-pack.update-deformer-palette", pack, Boolean.TRUE);
        }
        resolver.invoke("cubism.editor-model.complete-pack.repaint-canvas", pack, Boolean.TRUE);
    }

    private BindingSnapshot artPathBindingSnapshot(final Object source) {
        final String sourceGuid = String.valueOf(resolver.invoke(
                "cubism.editor-model.guid.value", resolver.invoke("cubism.editor-model.art-mesh-source.guid", source)));
        final Object grid = resolver.invoke("cubism.editor-model.parameter-controllable.keyform-grid", source);
        final List<?> rawBindings = (List<?>) resolver.invoke("cubism.editor-model.keyform-grid.bindings", grid);
        final java.util.ArrayList<BindingAxis> axes = new java.util.ArrayList<>();
        if (rawBindings != null) {
            for (Object binding : rawBindings) {
                final Object paramIdObj = resolver.invoke("cubism.editor-model.keyform-binding.parameter-id", binding);
                final String paramId = String.valueOf(resolver.invoke("cubism.editor-model.id.value", paramIdObj));
                final List<?> rawKeys = (List<?>) resolver.invoke("cubism.editor-model.keyform-binding.keys", binding);
                final List<Float> keys = rawKeys == null
                        ? List.of()
                        : rawKeys.stream().map(v -> ((Number) v).floatValue()).toList();
                axes.add(new BindingAxis(new ParameterId(paramId), keys, List.of(paramId, keys)));
            }
        }
        final List<?> forms = (List<?>) resolver.invoke("cubism.editor-model.art-path-source.keyforms", source);
        final List<List<Object>> formSummary = forms == null
                ? List.of()
                : forms.stream()
                        .map(form -> List.<Object>of(
                                String.valueOf(resolver.invoke(
                                        "cubism.editor-model.guid.value",
                                        resolver.invoke("cubism.editor-history.semantic.form.guid", form))),
                                resolver.invoke("cubism.editor-model.drawable-form.draw-order", form),
                                resolver.invoke("cubism.editor-model.drawable-form.opacity", form)))
                        .toList();
        return new BindingSnapshot(
                List.of(sourceGuid, List.copyOf(axes), formSummary), List.of(sourceGuid), List.copyOf(axes));
    }

    private void requireAuthorized(final ParameterBindingTargetType type) {
        final String capability =
                switch (type) {
                    case ART_MESH -> EditorParameterBindingWriteSelectorContract.ART_MESH_CAPABILITY_ID;
                    case ART_PATH -> EditorParameterBindingWriteSelectorContract.ART_PATH_CAPABILITY_ID;
                    case WARP_DEFORMER -> EditorParameterBindingWriteSelectorContract.WARP_CAPABILITY_ID;
                    case ROTATION_DEFORMER -> EditorParameterBindingWriteSelectorContract.ROTATION_CAPABILITY_ID;
                    case GLUE -> EditorParameterBindingWriteSelectorContract.GLUE_CAPABILITY_ID;
                    case PART -> EditorPartKeyformSelectorContract.CAPABILITY_ID;
                    case ALIAS -> EditorAliasSelectorContract.CAPABILITY_ID;
                };
        if (!resolver.authorizesFeature(
                EditorParameterBindingWriteSelectorContract.ADAPTER_SLICE_ID,
                capability,
                EditorParameterBindingWriteSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor parameter-binding writes require exact verified host evidence for " + type + ".");
        }
    }

    private ParameterBinding requireBinding(final ParameterBindingTarget target) {
        final ParameterBinding binding = binding(target);
        if (binding == null) throw new IllegalStateException("The target is not bound to this parameter.");
        return binding;
    }

    private ParameterBinding binding(final ParameterBindingTarget target) {
        Objects.requireNonNull(target, "target");
        currentGuard.requireCurrent(identity, model);
        return bindingReader.read(identity, modelSource, model, parameterId, target).stream()
                .filter(value -> value.target().equals(target))
                .findFirst()
                .orElse(null);
    }

    private Object parameterGuid() {
        return resolver.invoke(
                "cubism.editor-model.parameter-source.guid", parameterSourceLookup.find(model, parameterId));
    }

    private static ArrayList<Float> values(final List<ParameterBindingPoint> points, final boolean requireNonEmpty) {
        final List<ParameterBindingPoint> copy = List.copyOf(Objects.requireNonNull(points, "points"));
        if (requireNonEmpty && copy.isEmpty()) throw new IllegalArgumentException("points must not be empty");
        final ArrayList<Float> values = new ArrayList<>(copy.size());
        for (ParameterBindingPoint point : copy)
            requireAbsent(values, Objects.requireNonNull(point, "point").value());
        values.sort(Comparator.naturalOrder());
        return values;
    }

    private static int pointIndex(final ParameterBinding binding, final ParameterBindingPointId pointId) {
        for (int index = 0; index < binding.points().size(); index++) {
            if (binding.points().get(index).id().equals(pointId)) return index;
        }
        throw new IllegalStateException("The binding point is stale or absent.");
    }

    private static void requireAbsent(final List<Float> values, final float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("value must be finite");
        if (values.stream().anyMatch(existing -> near(existing, value))) {
            throw new IllegalStateException("A binding point already exists at the requested value.");
        }
        values.add(value);
    }

    private static boolean near(final float left, final float right) {
        return Math.abs(left - right) <= EPSILON;
    }
}
