package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAliasSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterBindingWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartKeyformSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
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
import dev.turboism.sdk.cubism.modeling.ParameterBindingLifecycleEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/** Serial exact-version Editor authoring path for one parameter's object bindings. */
public final class EditorParameterBindingAccess
        implements ParameterBindingOperations, AutoCloseable, DeferredSemanticLifecycleScope.VetoGuarded {
    private static final String BLEND_AUTHORING_LABEL = "Open blend authoring";
    private static final String STALE_BLEND_SOURCE = "Blend source identity changed.";

    /** Verifies that the target editor document is still current. */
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

    /** Reads parameter bindings for a target on the active editor adapter. */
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

    /** Looks up a parameter-binding target on the active editor adapter. */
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

    /** Looks up a native parameter source on the active editor adapter. */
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
    private final GeneratedEditorParameterCallSites callSites;
    private final boolean ownsCallSites;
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
    private final ParameterBindingLifecycleEvents lifecycleEvents;
    private final Supplier<EditorObjectReadCore.ReadSnapshotState> readSnapshot;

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
        this(
                resolver,
                identity,
                modelSource,
                model,
                parameterId,
                currentGuard,
                bindingReader,
                targetLookup,
                parameterSourceLookup,
                coordinator,
                authoringBinding,
                writer,
                null);
    }

    /**
     * Creates a new editor parameter binding access instance sharing a session call-site table.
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
     * @param sharedCallSites optional shared call-site table owned by the caller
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
            final EditorAuthoringWriter writer,
            final GeneratedEditorParameterCallSites sharedCallSites) {
        this(
                resolver,
                identity,
                modelSource,
                model,
                parameterId,
                currentGuard,
                bindingReader,
                targetLookup,
                parameterSourceLookup,
                coordinator,
                authoringBinding,
                writer,
                sharedCallSites,
                null,
                null);
    }

    /**
     * Creates a new editor parameter binding access instance sharing a session call-site table and
     * lifecycle event publisher.
     *
     * @param resolver verified host member resolver
     * @param identity logical model identity
     * @param modelSource host model authoring source
     * @param model host model instance
     * @param parameterId bound parameter identifier
     * @param currentGuard guard verifying the model is still current
     * @param bindingReader reader for current parameter bindings
     * @param targetLookup lookup for target authoring sources
     * @param parameterSourceLookup lookup for parameter authoring sources
     * @param coordinator authoring transaction coordinator
     * @param authoringBinding supplier of the active authoring binding
     * @param writer authoring write helper
     * @param sharedCallSites optional shared generated call-site table
     * @param lifecycleEvents optional parameter-binding lifecycle event publisher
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
            final EditorAuthoringWriter writer,
            final GeneratedEditorParameterCallSites sharedCallSites,
            final ParameterBindingLifecycleEvents lifecycleEvents) {
        this(
                resolver,
                identity,
                modelSource,
                model,
                parameterId,
                currentGuard,
                bindingReader,
                targetLookup,
                parameterSourceLookup,
                coordinator,
                authoringBinding,
                writer,
                sharedCallSites,
                lifecycleEvents,
                null);
    }

    /**
     * Creates a new editor parameter binding access instance sharing a session call-site table,
     * lifecycle event publisher, and read snapshot scope.
     *
     * @param resolver verified host member resolver
     * @param identity logical model identity
     * @param modelSource host model authoring source
     * @param model host model instance
     * @param parameterId bound parameter identifier
     * @param currentGuard guard verifying the model is still current
     * @param bindingReader reader for current parameter bindings
     * @param targetLookup lookup for target authoring sources
     * @param parameterSourceLookup lookup for parameter authoring sources
     * @param coordinator authoring transaction coordinator
     * @param authoringBinding supplier of the active authoring binding
     * @param writer authoring write helper
     * @param sharedCallSites optional shared generated call-site table
     * @param lifecycleEvents optional parameter-binding lifecycle event publisher
     * @param readSnapshot optional supplier for the active ReadSnapshotState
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
            final EditorAuthoringWriter writer,
            final GeneratedEditorParameterCallSites sharedCallSites,
            final ParameterBindingLifecycleEvents lifecycleEvents,
            final Supplier<EditorObjectReadCore.ReadSnapshotState> readSnapshot) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.callSites =
                sharedCallSites != null ? sharedCallSites : GeneratedEditorParameterCallSites.bind(this.resolver);
        this.ownsCallSites = sharedCallSites == null;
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
        this.lifecycleEvents = lifecycleEvents != null ? lifecycleEvents : new ParameterBindingLifecycleEvents();
        this.readSnapshot = readSnapshot;
    }

    @Override
    public void close() {
        if (ownsCallSites) {
            callSites.close();
        }
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterInterpolation interpolation(final ParameterBindingTarget target) {
        Objects.requireNonNull(target, "target");
        return EditorHostThread.dispatch("Cubism parameter interpolation read", () -> {
            currentGuard.requireCurrent(identity, model);
            final Object source = targetLookup.find(identity, modelSource, model, target);
            return new EditorParameterInterpolationAccess(resolver, writer, callSites)
                    .read(target, source, parameterGuid());
        });
    }

    @Override
    public dev.turboism.sdk.cubism.model.ParameterInterpolationDiagnostics interpolationDiagnostics(
            final ParameterBindingTarget target) {
        Objects.requireNonNull(target, "target");
        return EditorHostThread.dispatch("Cubism parameter interpolation diagnostics read", () -> {
            currentGuard.requireCurrent(identity, model);
            final Object source = targetLookup.find(identity, modelSource, model, target);
            return new EditorParameterInterpolationAccess(resolver, writer, callSites)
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
            final Object guid = parameterGuid();
            final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
            lifecycleEvents.runVetoedVoidLifecycle(
                    ParameterBindingLifecycleEvent.Operation.SET_INTERPOLATION,
                    identity,
                    List.of(parameterId),
                    List.of(target),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    "Turboism: Set Parameter Interpolation",
                    () -> new EditorParameterInterpolationAccess(resolver, writer, callSites)
                            .write(
                                    source,
                                    modelSource,
                                    target,
                                    guid,
                                    settings,
                                    () -> {
                                        currentGuard.requireCurrent(identity, model);
                                        if (targetLookup.find(identity, modelSource, model, target) != source) {
                                            throw new IllegalStateException("Interpolation source identity changed.");
                                        }
                                    },
                                    coordinator,
                                    binding));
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
                    authoringBinding,
                    callSites,
                    readSnapshot);
        });
    }

    @Override
    public void bind(final ParameterBindingTarget target, final List<ParameterBindingPoint> points) {
        bindValuesInternal(ParameterBindingLifecycleEvent.Operation.BIND, target, values(points, true));
    }

    @Override
    public void bindValues(final ParameterBindingTarget target, final List<Float> values) {
        bindValuesInternal(ParameterBindingLifecycleEvent.Operation.BIND_VALUES, target, values);
    }

    private void bindValuesInternal(
            final ParameterBindingLifecycleEvent.Operation operation,
            final ParameterBindingTarget target,
            final List<Float> values) {
        Objects.requireNonNull(target, "target");
        final List<Float> copy = List.copyOf(Objects.requireNonNull(values, "values"));
        if (copy.isEmpty()) throw new IllegalArgumentException("values must not be empty");
        final ArrayList<Float> desired = new ArrayList<>(copy.size());
        for (float value : copy) requireAbsent(desired, value);
        desired.sort(Comparator.naturalOrder());
        if (binding(target) != null) {
            throw new IllegalStateException("The target is already bound to this parameter.");
        }
        mutate(
                operation,
                target,
                "Bind Parameter",
                desired,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                grid -> {
                    final Object guid = parameterGuid();
                    for (float value : desired) {
                        callSites.keyformGridAddKey().invoke(grid, Float.valueOf(value), guid);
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
                ParameterBindingLifecycleEvent.Operation.CREATE_POINT,
                target,
                "Create Parameter Binding Point",
                desired,
                Optional.of(point.id()),
                Optional.of(point.value()),
                Optional.empty(),
                grid -> callSites.keyformGridAddKey().invoke(grid, Float.valueOf(point.value()), parameterGuid()));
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
        final ArrayList<Float> desired = new ArrayList<>(after);
        desired.sort(Float::compare);
        mutate(
                ParameterBindingLifecycleEvent.Operation.MOVE_POINT,
                target,
                "Move Parameter Binding Point",
                desired,
                Optional.of(pointId),
                Optional.of(before.get(index)),
                Optional.of(value),
                grid -> callSites
                        .keyformGridRearrangeKeys()
                        .invoke(grid, parameterGuid(), List.copyOf(before), List.copyOf(after)));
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
                ParameterBindingLifecycleEvent.Operation.DELETE_POINT,
                target,
                "Delete Parameter Binding Point",
                desired,
                Optional.of(pointId),
                Optional.of(value),
                Optional.empty(),
                grid -> callSites.keyformGridRemoveKey().invoke(grid, Float.valueOf(value), parameterGuid()));
    }

    @Override
    public void unbind(final ParameterBindingTarget target) {
        if (binding(target) == null) return;
        mutate(
                ParameterBindingLifecycleEvent.Operation.UNBIND,
                target,
                "Unbind Parameter",
                List.of(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                grid -> callSites
                        .keyformGridRemoveAllKey()
                        .invoke(grid, callSites.modelParameterSet().invoke(model), parameterGuid()));
    }

    private void mutate(
            final ParameterBindingLifecycleEvent.Operation operation,
            final ParameterBindingTarget target,
            final String action,
            final List<Float> desired,
            final Optional<ParameterBindingPointId> pointId,
            final Optional<Float> pointValue,
            final Optional<Float> targetValue,
            final java.util.function.Consumer<Object> mutation) {
        EditorHostThread.dispatch("Cubism parameter binding write", () -> {
            mutateOnEdt(operation, target, action, desired, pointId, pointValue, targetValue, mutation);
            return null;
        });
    }

    private void mutateOnEdt(
            final ParameterBindingLifecycleEvent.Operation operation,
            final ParameterBindingTarget target,
            final String action,
            final List<Float> desired,
            final Optional<ParameterBindingPointId> pointId,
            final Optional<Float> pointValue,
            final Optional<Float> targetValue,
            final java.util.function.Consumer<Object> mutation) {
        EditorHostThread.requireHostThread("Cubism parameter binding write");
        requireAuthorized(target.type());
        currentGuard.requireCurrent(identity, model);
        final Object objectSource = targetLookup.find(identity, modelSource, model, target);
        final Object grid = callSites.parameterControllableKeyformGrid().invoke(objectSource);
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
        final Object app = callSites.appControllerInstanceStatic().invokeStatic();
        final Object[] undo = new Object[1];
        lifecycleEvents.runVetoedVoidLifecycle(
                operation,
                identity,
                List.of(parameterId),
                List.of(target),
                Optional.empty(),
                pointId,
                Optional.empty(),
                "Turboism: " + action,
                () -> writer.apply(EditorAuthoringWrite.of(operationId, "Turboism: " + action)
                        .subject(binding.modelIdentity() + ":" + family + ":" + target.id())
                        .admit((edit, label) -> {
                            final Object handler = callSites
                                    .parameterControllableSourceHandler()
                                    .invoke(objectSource);
                            undo[0] = callSites
                                    .parameterControllableHandlerCreateUndoForAllEdit()
                                    .invoke(handler, label);
                            if (!Boolean.TRUE.equals(callSites.undoAdd().invoke(edit, undo[0], Boolean.TRUE))) {
                                throw new IllegalStateException("Cubism rejected the parameter-binding Undo entry.");
                            }
                            ExtendedInterpolationSync.recordUndo(resolver, objectSource, edit, label);
                            if (ExtendedInterpolationSync.isSupported(resolver, objectSource)
                                    && coordinator.claimRootUndoListener(
                                            binding,
                                            edit,
                                            "parameter-binding.ext-interp:" + family + ":" + target.id())) {
                                final Object extListener = resolver.createFunctionalProxy(
                                        "cubism.editor-model.undo-listener.class", ignored -> {
                                            ExtendedInterpolationSync.rebuild(resolver, objectSource);
                                            return null;
                                        });
                                final Object extAccepted =
                                        callSites.undoAddListener().invoke(edit, extListener);
                                if (Boolean.FALSE.equals(extAccepted)) {
                                    throw new IllegalStateException(
                                            "Cubism rejected the parameter-binding extended-interpolation Undo listener.");
                                }
                            }
                            // Native GroupUndo fires its root event after every child has restored
                            // the source bank. Refreshing here once avoids evaluating intermediate
                            // banks and repeatedly rebuilding all unrelated mesh instances.
                            if (coordinator.claimRootUndoListener(
                                    binding, edit, "parameter-binding.refresh:" + target.type())) {
                                final Object listener = resolver.createFunctionalProxy(
                                        "cubism.editor-model.undo-listener.class", ignored -> {
                                            refresh(app, target.type());
                                            return null;
                                        });
                                final Object accepted =
                                        callSites.undoAddListener().invoke(edit, listener);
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
                            ExtendedInterpolationSync.rebuild(resolver, objectSource);
                            coordinator.evaluateStoredSource(
                                    binding,
                                    modelSource,
                                    () -> callSites.modelSourceUpdateInstances().invoke(modelSource));
                        })
                        .verifyApplied(() -> {
                            final var after = reader.get();
                            final var axes = after.axes().stream()
                                    .filter(axis -> axis.parameterId().equals(parameterId))
                                    .toList();
                            return (desired.isEmpty()
                                            ? axes.isEmpty()
                                            : axes.size() == 1
                                                    && axes.get(0).keys().equals(desired))
                                    && after.protectedState().equals(before.protectedState())
                                    && after.axes().stream()
                                            .filter(axis -> !axis.parameterId().equals(parameterId))
                                            .toList()
                                            .equals(before.axes().stream()
                                                    .filter(axis ->
                                                            !axis.parameterId().equals(parameterId))
                                                    .toList());
                        })
                        .compensate(() -> {
                            currentGuard.requireCurrent(identity, model);
                            if (targetLookup.find(identity, modelSource, model, target) != objectSource)
                                throw new IllegalStateException("Binding recovery source identity changed.");
                            if (undo[0] != null) callSites.undoExecuteUndo().invoke(undo[0]);
                            ExtendedInterpolationSync.rebuild(resolver, objectSource);
                            callSites.modelSourceUpdateInstances().invoke(modelSource);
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
                                List.of(new HistoryTarget(
                                        target.type().name(), Optional.of(target.id()), Optional.empty())),
                                List.of(new HistoryChange(
                                        HistoryChange.Operation.SET,
                                        Optional.of(0),
                                        Optional.of("parameterBinding"),
                                        Optional.of(historyBindingKeys(
                                                parameterId,
                                                before.axes().stream()
                                                        .filter(axis -> axis.parameterId()
                                                                .equals(parameterId))
                                                        .flatMap(axis -> axis.keys().stream())
                                                        .toList())),
                                        Optional.of(historyBindingKeys(parameterId, desired)),
                                        new HistoryEditContext(
                                                HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                                Optional.empty(),
                                Optional.of("history.detail.binding-forms-unrecorded")))
                        .build()));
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
    static String historyBindingKeys(final ParameterId parameterId, final List<Float> keys) {
        final String paramId = parameterId.value();
        final String values = keys.toString();
        final String full = HistoryVocabulary.encodeValueToken("PARAMETER_BINDING_KEYS", paramId, values);
        if (full.length() <= 256 || keys.isEmpty()) {
            return full;
        }
        final String summary = HistoryVocabulary.encodeValueToken(
                "PARAMETER_KEYS_SUMMARY",
                Integer.toString(keys.size()),
                Float.toString(keys.get(0)),
                Float.toString(keys.get(keys.size() - 1)));
        return HistoryVocabulary.encodeValueToken("PARAMETER_BINDING_KEYS", paramId, summary);
    }

    private void refresh(final Object app, final ParameterBindingTargetType type) {
        callSites.modelSourceUpdateInstances().invoke(modelSource);
        final Object pack = callSites.appControllerCompletePack().invoke(app);
        callSites.completePackUpdateParameter().invoke(pack, Boolean.TRUE);
        if (type == ParameterBindingTargetType.ART_MESH
                || type == ParameterBindingTargetType.ART_PATH
                || type == ParameterBindingTargetType.GLUE
                || type == ParameterBindingTargetType.PART
                || type == ParameterBindingTargetType.ALIAS) {
            callSites.completePackUpdatePartPalette().invoke(pack, Boolean.TRUE);
        } else {
            callSites.completePackUpdateDeformerPalette().invoke(pack, Boolean.TRUE);
        }
        callSites.completePackRepaintCanvas().invoke(pack, Boolean.TRUE);
    }

    private BindingSnapshot artPathBindingSnapshot(final Object source) {
        final String sourceGuid = String.valueOf(
                callSites.guidValue().invoke(callSites.artMeshSourceGuid().invoke(source)));
        final Object grid = callSites.parameterControllableKeyformGrid().invoke(source);
        final List<?> rawBindings = (List<?>) callSites.keyformGridBindings().invoke(grid);
        final java.util.ArrayList<BindingAxis> axes = new java.util.ArrayList<>();
        if (rawBindings != null) {
            for (Object binding : rawBindings) {
                final Object paramIdObj = callSites.keyformBindingParameterId().invoke(binding);
                final String paramId = String.valueOf(callSites.idValue().invoke(paramIdObj));
                final List<?> rawKeys = (List<?>) callSites.keyformBindingKeys().invoke(binding);
                final List<Float> keys = rawKeys == null
                        ? List.of()
                        : rawKeys.stream().map(v -> ((Number) v).floatValue()).toList();
                axes.add(new BindingAxis(new ParameterId(paramId), keys, List.of(paramId, keys)));
            }
        }
        final List<?> forms = (List<?>) callSites.artPathSourceKeyforms().invoke(source);
        final List<List<Object>> formSummary = forms == null
                ? List.of()
                : forms.stream()
                        .map(form -> List.<Object>of(
                                String.valueOf(callSites
                                        .guidValue()
                                        .invoke(callSites.formGuid().invoke(form))),
                                callSites.drawableFormDrawOrder().invoke(form),
                                callSites.drawableFormOpacity().invoke(form)))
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
        return callSites.parameterSourceGuid().invoke(parameterSourceLookup.find(model, parameterId));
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
