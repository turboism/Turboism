package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorParameterBindingBatchWriteSelectorContract;
import dev.turboism.sdk.cubism.event.ParameterBindingLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterBindingBatchOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTargetType;
import dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/** Serial Editor transaction for atomic multi-target binding inversion and GUID transfer. */
public final class EditorParameterBindingBatchAccess
        implements ParameterBindingBatchOperations, AutoCloseable, DeferredSemanticLifecycleScope.VetoGuarded {

    private static final float EPSILON = 0.000001F;

    private static final String MORPH_OPERATION_ID = "cubism.parameter-binding.mutate-morph";
    private static final String BATCH_OPERATION_ID = "cubism.parameter-binding.mutate-batch";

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

    private final VerifiedMemberResolver resolver;
    private final GeneratedEditorParameterCallSites callSites;
    private final boolean ownsCallSites;
    private final String identity;
    private final Object modelSource;
    private final Object model;
    private final CurrentGuard currentGuard;
    private final TargetLookup targetLookup;
    private final ParameterSourceLookup parameterSourceLookup;
    private final EditorAuthoringWriter authoringWriter;
    private final EditorAuthoringTransactionCoordinator authoringCoordinator;
    private final ParameterBindingLifecycleEvents lifecycleEvents;

    /**
     * Creates a new editor parameter binding batch access instance.
     *
     * @param resolver resolver
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param currentGuard current guard
     * @param targetLookup target lookup
     * @param parameterSourceLookup parameter source lookup
     * @param authoringWriter authoring writer
     */
    public EditorParameterBindingBatchAccess(
            final VerifiedMemberResolver resolver,
            final String identity,
            final Object modelSource,
            final Object model,
            final CurrentGuard currentGuard,
            final TargetLookup targetLookup,
            final ParameterSourceLookup parameterSourceLookup,
            final EditorAuthoringWriter authoringWriter) {
        this(
                resolver,
                identity,
                modelSource,
                model,
                currentGuard,
                targetLookup,
                parameterSourceLookup,
                authoringWriter,
                null,
                null);
    }

    /**
     * Creates a new editor parameter binding batch access instance.
     *
     * @param resolver resolver
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param currentGuard current guard
     * @param targetLookup target lookup
     * @param parameterSourceLookup parameter source lookup
     * @param authoringWriter authoring writer
     * @param authoringCoordinator authoring coordinator
     * @param interpolationBinding interpolation binding
     */
    public EditorParameterBindingBatchAccess(
            final VerifiedMemberResolver resolver,
            final String identity,
            final Object modelSource,
            final Object model,
            final CurrentGuard currentGuard,
            final TargetLookup targetLookup,
            final ParameterSourceLookup parameterSourceLookup,
            final EditorAuthoringWriter authoringWriter,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final java.util.function.Supplier<EditorAuthoringTransactionCoordinator.Binding> interpolationBinding) {
        this(
                resolver,
                identity,
                modelSource,
                model,
                currentGuard,
                targetLookup,
                parameterSourceLookup,
                authoringWriter,
                authoringCoordinator,
                interpolationBinding,
                null);
    }

    /**
     * Creates a new editor parameter binding batch access instance sharing a session call-site table.
     *
     * @param resolver resolver
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param currentGuard current guard
     * @param targetLookup target lookup
     * @param parameterSourceLookup parameter source lookup
     * @param authoringWriter authoring writer
     * @param authoringCoordinator authoring coordinator
     * @param interpolationBinding interpolation binding
     * @param sharedCallSites optional shared call-site table owned by the caller
     */
    public EditorParameterBindingBatchAccess(
            final VerifiedMemberResolver resolver,
            final String identity,
            final Object modelSource,
            final Object model,
            final CurrentGuard currentGuard,
            final TargetLookup targetLookup,
            final ParameterSourceLookup parameterSourceLookup,
            final EditorAuthoringWriter authoringWriter,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final java.util.function.Supplier<EditorAuthoringTransactionCoordinator.Binding> interpolationBinding,
            final GeneratedEditorParameterCallSites sharedCallSites) {
        this(
                resolver,
                identity,
                modelSource,
                model,
                currentGuard,
                targetLookup,
                parameterSourceLookup,
                authoringWriter,
                authoringCoordinator,
                interpolationBinding,
                sharedCallSites,
                null);
    }

    /**
     * Creates a new editor parameter binding batch access instance sharing a session call-site
     * table and lifecycle event publisher.
     *
     * @param resolver verified host member resolver
     * @param identity logical model identity
     * @param modelSource host model authoring source
     * @param model host model instance
     * @param currentGuard guard verifying the model is still current
     * @param targetLookup lookup for target authoring sources
     * @param parameterSourceLookup lookup for parameter authoring sources
     * @param authoringWriter authoring write helper
     * @param authoringCoordinator authoring transaction coordinator
     * @param interpolationBinding supplier of the active authoring binding for interpolation writes
     * @param sharedCallSites optional shared generated call-site table
     * @param lifecycleEvents optional parameter-binding lifecycle event publisher
     */
    public EditorParameterBindingBatchAccess(
            final VerifiedMemberResolver resolver,
            final String identity,
            final Object modelSource,
            final Object model,
            final CurrentGuard currentGuard,
            final TargetLookup targetLookup,
            final ParameterSourceLookup parameterSourceLookup,
            final EditorAuthoringWriter authoringWriter,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final java.util.function.Supplier<EditorAuthoringTransactionCoordinator.Binding> interpolationBinding,
            final GeneratedEditorParameterCallSites sharedCallSites,
            final ParameterBindingLifecycleEvents lifecycleEvents) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.callSites =
                sharedCallSites != null ? sharedCallSites : GeneratedEditorParameterCallSites.bind(this.resolver);
        this.ownsCallSites = sharedCallSites == null;
        this.identity = Objects.requireNonNull(identity, "identity");
        this.modelSource = Objects.requireNonNull(modelSource, "modelSource");
        this.model = Objects.requireNonNull(model, "model");
        this.currentGuard = Objects.requireNonNull(currentGuard, "currentGuard");
        this.targetLookup = Objects.requireNonNull(targetLookup, "targetLookup");
        this.parameterSourceLookup = Objects.requireNonNull(parameterSourceLookup, "parameterSourceLookup");
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
        this.authoringCoordinator = authoringCoordinator;
        this.interpolationBinding = interpolationBinding;
        this.lifecycleEvents = lifecycleEvents != null ? lifecycleEvents : new ParameterBindingLifecycleEvents();
    }

    @Override
    public void close() {
        if (ownsCallSites) {
            callSites.close();
        }
    }

    private final java.util.function.Supplier<EditorAuthoringTransactionCoordinator.Binding> interpolationBinding;

    @Override
    public void setInterpolations(
            ParameterBindingTarget target,
            Map<ParameterId, dev.turboism.sdk.cubism.model.ParameterInterpolation> settings) {
        final List<ParameterId> parameterIds =
                List.copyOf(Objects.requireNonNull(settings, "settings").keySet());
        var requested = Map.copyOf(settings);
        Objects.requireNonNull(target, "target");
        EditorHostThread.dispatch("Cubism combined interpolation", () -> {
            currentGuard.requireCurrent(identity, model);
            if (authoringCoordinator == null || interpolationBinding == null)
                throw new UnsupportedOperationException("Combined interpolation requires authoring participation.");
            Object source = targetLookup.find(identity, modelSource, model, target);
            Map<Object, dev.turboism.sdk.cubism.model.ParameterInterpolation> axes = new LinkedHashMap<>();
            for (var entry : requested.entrySet()) {
                Object guid = callSites.parameterSourceGuid().invoke(parameterSourceLookup.find(model, entry.getKey()));
                axes.put(guid, entry.getValue());
            }
            final var binding = Objects.requireNonNull(interpolationBinding.get());
            lifecycleEvents.runVetoedVoidLifecycle(
                    ParameterBindingLifecycleEvent.Operation.SET_INTERPOLATIONS_BATCH,
                    identity,
                    parameterIds,
                    List.of(target),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    "Turboism: Set Parameter Interpolations",
                    () -> new EditorParameterInterpolationAccess(resolver, authoringWriter, callSites)
                            .writeMany(
                                    source,
                                    modelSource,
                                    target,
                                    axes,
                                    () -> {
                                        currentGuard.requireCurrent(identity, model);
                                        if (targetLookup.find(identity, modelSource, model, target) != source)
                                            throw new IllegalStateException("Interpolation source identity changed.");
                                    },
                                    authoringCoordinator,
                                    binding));
            return null;
        });
    }

    @Override
    public void invert(final List<ParameterBindingTarget> targets) {
        EditorHostThread.dispatch("Cubism parameter binding batch write", () -> {
            invertOnEdt(targets);
            return null;
        });
    }

    private void invertOnEdt(final List<ParameterBindingTarget> targets) {
        final List<ParameterBindingTarget> selected = targets(targets);
        requireAuthorized(
                EditorParameterBindingBatchWriteSelectorContract.INVERT_CAPABILITY_ID,
                EditorParameterBindingBatchWriteSelectorContract.INVERT_MUTATION_REQUIRED_ALIASES);
        final Map<ParameterBindingTarget, List<Object>> guids = new LinkedHashMap<>();
        for (ParameterBindingTarget target : selected) {
            final Object source = targetLookup.find(identity, modelSource, model, target);
            final Object grid = callSites.parameterControllableKeyformGrid().invoke(source);
            guids.put(target, boundParameterGuids(grid));
        }
        if (guids.values().stream().allMatch(List::isEmpty)) return;
        final Map<ParameterBindingTarget, List<String>> beforeKeyformOrders = tracedInvertKeyformOrders(selected);
        lifecycleEvents.runVetoedVoidLifecycle(
                ParameterBindingLifecycleEvent.Operation.INVERT_BINDINGS,
                identity,
                List.of(),
                selected,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                "Turboism: Invert Parameter Bindings",
                () -> mutate(
                        "Invert Parameter Bindings",
                        selected,
                        (grid, target) -> {
                            for (Object guid : guids.get(target)) {
                                callSites.keyformGridReverseParameter().invoke(grid, guid);
                            }
                        },
                        (grid, target) -> boundParameterGuids(grid).equals(guids.get(target))));
        final Map<ParameterBindingTarget, List<String>> afterKeyformOrders = tracedInvertKeyformOrders(selected);
        traceInvertOrders(beforeKeyformOrders, afterKeyformOrders);
    }

    /**
     * Performs keyform orders on the active editor adapter.
     *
     * @param targets targets
     * @return keyform orders result
     */
    public Map<ParameterBindingTarget, List<String>> keyformOrders(final List<ParameterBindingTarget> targets) {
        requireAuthorized(
                EditorParameterBindingBatchWriteSelectorContract.INVERT_CAPABILITY_ID,
                EditorParameterBindingBatchWriteSelectorContract.INVERT_VALIDATION_OBSERVATION_ALIASES);
        return keyformOrdersUnchecked(targets(targets));
    }

    @Override
    public void transfer(final ParameterBindingTransferPlan plan) {
        EditorHostThread.dispatch("Cubism parameter binding batch write", () -> {
            transferOnEdt(plan);
            return null;
        });
    }

    private void transferOnEdt(final ParameterBindingTransferPlan plan) {
        Objects.requireNonNull(plan, "plan");
        final List<ParameterBindingTarget> selected = targets(plan.targets());
        requireAuthorized(EditorParameterBindingBatchWriteSelectorContract.TRANSFER_CAPABILITY_ID);
        final Object sourceGuid = parameterGuid(plan.sourceParameterId());
        final Object targetGuid = parameterGuid(plan.targetParameterId());
        for (ParameterBindingTarget target : selected) {
            final Object source = targetLookup.find(identity, modelSource, model, target);
            final Object grid = callSites.parameterControllableKeyformGrid().invoke(source);
            requireTransferAllowed(grid, sourceGuid, targetGuid);
        }
        final Map<ParameterBindingTarget, List<String>> beforeBindings = tracedTransferBindings(selected);
        lifecycleEvents.runVetoedVoidLifecycle(
                ParameterBindingLifecycleEvent.Operation.TRANSFER_BINDINGS,
                identity,
                List.of(plan.sourceParameterId()),
                selected,
                Optional.of(plan.targetParameterId()),
                Optional.empty(),
                Optional.of(plan.invertAfterTransfer()),
                "Turboism: Transfer Parameter Bindings",
                () -> mutate(
                        "Transfer Parameter Bindings",
                        selected,
                        (grid, ignored) -> {
                            if (!plan.sourceParameterId().equals(plan.targetParameterId())) {
                                callSites.keyformGridChangeParameter().invoke(grid, sourceGuid, targetGuid);
                            }
                            if (plan.invertAfterTransfer()) {
                                callSites.keyformGridReverseParameter().invoke(grid, targetGuid);
                            }
                        },
                        (grid, ignored) -> {
                            final boolean hasTarget =
                                    callSites.keyformGridFindBinding().invoke(grid, targetGuid) != null;
                            if (plan.sourceParameterId().equals(plan.targetParameterId())) {
                                return hasTarget;
                            }
                            return hasTarget
                                    && callSites.keyformGridFindBinding().invoke(grid, sourceGuid) == null;
                        }));
        traceTransferBindings(beforeBindings, tracedTransferBindings(selected));
    }

    /**
     * Performs binding parameter ids on the active editor adapter.
     *
     * @param targets targets
     * @return binding parameter ids result
     */
    public Map<ParameterBindingTarget, List<String>> bindingParameterIds(final List<ParameterBindingTarget> targets) {
        requireAuthorized(EditorParameterBindingBatchWriteSelectorContract.TRANSFER_CAPABILITY_ID);
        return bindingParameterIdsUnchecked(targets(targets));
    }

    /**
     * Performs keyform orders for transfer on the active editor adapter.
     *
     * @param targets targets
     * @return keyform orders for transfer result
     */
    public Map<ParameterBindingTarget, List<String>> keyformOrdersForTransfer(
            final List<ParameterBindingTarget> targets) {
        requireAuthorized(
                EditorParameterBindingBatchWriteSelectorContract.TRANSFER_CAPABILITY_ID,
                EditorParameterBindingBatchWriteSelectorContract.CLAMPED_TRANSFER_VALIDATION_OBSERVATION_ALIASES);
        return keyformOrdersUnchecked(targets(targets));
    }

    /**
     * Performs morph orders for transfer on the active editor adapter.
     *
     * @param targets targets
     * @return morph orders for transfer result
     */
    public Map<ParameterBindingTarget, List<String>> morphOrdersForTransfer(
            final List<ParameterBindingTarget> targets) {
        requireAuthorized(
                EditorParameterBindingBatchWriteSelectorContract.TRANSFER_CAPABILITY_ID,
                EditorParameterBindingBatchWriteSelectorContract.MORPH_TRANSFER_VALIDATION_OBSERVATION_ALIASES);
        return morphOrdersUnchecked(targets(targets));
    }

    @Override
    public void transferClamped(final ParameterBindingTransferPlan plan) {
        EditorHostThread.dispatch("Cubism parameter binding batch write", () -> {
            transferClampedOnEdt(plan);
            return null;
        });
    }

    private void transferClampedOnEdt(final ParameterBindingTransferPlan plan) {
        Objects.requireNonNull(plan, "plan");
        final List<ParameterBindingTarget> selected = targets(plan.targets());
        requireAuthorized(
                EditorParameterBindingBatchWriteSelectorContract.TRANSFER_CAPABILITY_ID,
                EditorParameterBindingBatchWriteSelectorContract.REQUIRED_ALIASES);
        currentGuard.requireCurrent(identity, model);
        final Object sourceGuid = parameterGuid(plan.sourceParameterId());
        final Object targetGuid = parameterGuid(plan.targetParameterId());
        requireOrdinaryParameter(plan.targetParameterId());
        final ParameterRange range = parameterRange(plan.targetParameterId());
        final ParameterRange sourceRange = parameterRange(plan.sourceParameterId());
        final float sourceSpan = sourceRange.maximum() - sourceRange.minimum();
        // Native reference semantics: a degenerate source range (|max-min| < 1e-9) skips remapping.
        final boolean remaps = Math.abs(sourceSpan) >= 0.000000001F;
        final Map<ParameterBindingTarget, ClampedTransfer> transfers = new LinkedHashMap<>();

        // Everything above this point is preflight. No edit is opened until every target passes.
        for (ParameterBindingTarget target : selected) {
            final Object source = targetLookup.find(identity, modelSource, model, target);
            final Object grid = callSites.parameterControllableKeyformGrid().invoke(source);
            final Object sourceBinding = callSites.keyformGridFindBinding().invoke(grid, sourceGuid);
            if (sourceBinding == null) {
                throw new IllegalStateException("The target is not bound to the source parameter.");
            }
            final Object targetBinding = callSites.keyformGridFindBinding().invoke(grid, targetGuid);
            if (targetBinding != null && !plan.sourceParameterId().equals(plan.targetParameterId())) {
                throw new IllegalStateException("The target is already bound to the destination parameter.");
            }
            final List<Float> before = keyValues(callSites.keyformBindingKeys().invoke(sourceBinding));
            if (before.isEmpty()) {
                throw new IllegalStateException("The source binding has no keyform values.");
            }
            requireDistinct(before);
            final ArrayList<Float> mapped = new ArrayList<>(before.size());
            for (float value : before) {
                final float requested = plan.invertAfterTransfer()
                        ? sourceRange.minimum() + sourceRange.maximum() - value + 0.0F
                        : value;
                final float mappedValue;
                if (plan.sourceParameterId().equals(plan.targetParameterId())) {
                    mappedValue = requested;
                } else if (remaps) {
                    // Linear remap from the source range into the destination range, then clamp.
                    final float ratio = (requested - sourceRange.minimum()) / sourceSpan;
                    final float targetSpan = range.maximum() - range.minimum();
                    mappedValue = clamp(range.minimum() + ratio * targetSpan, range.minimum(), range.maximum());
                } else {
                    mappedValue = requested;
                }
                if (!Float.isFinite(mappedValue)) {
                    throw new IllegalStateException("Mapped binding values must be finite.");
                }
                mapped.add(mappedValue);
            }
            requireDistinct(mapped);
            // Cubism expects `before` and `mapped` in source order. It pairs each current
            // key with `mapped[before.indexOf(currentValue)]`, then sorts coordinates and
            // reorders keyform data by the original index.
            transfers.put(target, new ClampedTransfer(before, List.copyOf(mapped)));
        }

        final Map<ParameterBindingTarget, List<String>> beforeBindings = tracedTransferBindings(selected);
        final Map<ParameterBindingTarget, List<String>> beforeKeyformOrders =
                tracedClampedTransferKeyformOrders(selected);
        lifecycleEvents.runVetoedVoidLifecycle(
                ParameterBindingLifecycleEvent.Operation.TRANSFER_BINDINGS_CLAMPED,
                identity,
                List.of(plan.sourceParameterId()),
                selected,
                Optional.of(plan.targetParameterId()),
                Optional.empty(),
                Optional.of(plan.invertAfterTransfer()),
                "Turboism: Transfer Parameter Bindings",
                () -> mutate(
                        "Transfer Parameter Bindings",
                        selected,
                        (grid, target) -> {
                            final ClampedTransfer transfer = Objects.requireNonNull(transfers.get(target), "transfer");
                            if (!plan.sourceParameterId().equals(plan.targetParameterId())) {
                                callSites.keyformGridChangeParameter().invoke(grid, sourceGuid, targetGuid);
                            }
                            callSites
                                    .keyformGridRearrangeKeys()
                                    .invoke(grid, targetGuid, transfer.before(), transfer.mapped());
                        },
                        (grid, target) -> {
                            final ClampedTransfer transfer = Objects.requireNonNull(transfers.get(target), "transfer");
                            final Object targetBinding =
                                    callSites.keyformGridFindBinding().invoke(grid, targetGuid);
                            if (targetBinding == null) {
                                return false;
                            }
                            if (!plan.sourceParameterId().equals(plan.targetParameterId())
                                    && callSites.keyformGridFindBinding().invoke(grid, sourceGuid) != null) {
                                return false;
                            }
                            final List<Float> actual =
                                    keyValues(callSites.keyformBindingKeys().invoke(targetBinding));
                            return sameSortedKeys(actual, transfer.mapped());
                        }));
        traceTransferBindings(beforeBindings, tracedTransferBindings(selected));
        traceClampedTransferOrders(beforeKeyformOrders, tracedClampedTransferKeyformOrders(selected));
    }

    @Override
    public void transferMorphClamped(final ParameterBindingTransferPlan plan) {
        EditorHostThread.dispatch("Cubism parameter binding batch write", () -> {
            transferMorphClampedOnEdt(plan);
            return null;
        });
    }

    private void transferMorphClampedOnEdt(final ParameterBindingTransferPlan plan) {
        Objects.requireNonNull(plan, "plan");
        final List<ParameterBindingTarget> selected = targets(plan.targets());
        requireAuthorized(
                EditorParameterBindingBatchWriteSelectorContract.TRANSFER_CAPABILITY_ID,
                EditorParameterBindingBatchWriteSelectorContract.MORPH_TRANSFER_REQUIRED_ALIASES);
        currentGuard.requireCurrent(identity, model);
        requireMorphParameter(plan.sourceParameterId(), "source");
        requireMorphParameter(plan.targetParameterId(), "destination");
        final Object sourceGuid = parameterGuid(plan.sourceParameterId());
        final Object targetGuid = parameterGuid(plan.targetParameterId());
        if (targetGuid == null) {
            throw new IllegalStateException("The destination parameter GUID is unavailable.");
        }
        final Object parameterSources = parameterSourceSet();
        final Map<ParameterBindingTarget, List<MorphTransfer>> transfers = new LinkedHashMap<>();

        // Read and validate every Morph Target before opening the single Editor edit.
        for (ParameterBindingTarget target : selected) {
            final Object objectSource = targetLookup.find(identity, modelSource, model, target);
            final Object keyformGrid =
                    callSites.parameterControllableKeyformGrid().invoke(objectSource);
            if (callSites.keyformGridFindBinding().invoke(keyformGrid, targetGuid) != null) {
                throw new IllegalStateException("The target is already bound to the destination parameter.");
            }
            final Object morphSet =
                    callSites.parameterControllableMorphTargetSet().invoke(objectSource);
            if (!callSites.morphTargetSetClass().isInstance(morphSet)) {
                throw new IllegalStateException("Editor Morph Target set is unavailable.");
            }
            final Object rawTargets = callSites.morphTargetSetMorphTargets().invoke(morphSet);
            if (!(rawTargets instanceof List<?> morphTargets)) {
                throw new IllegalStateException("Editor Morph Target collection is unavailable.");
            }
            final ArrayList<MorphTransfer> mapped = new ArrayList<>();
            boolean targetBound = false;
            for (Object morphTarget : morphTargets) {
                if (!callSites.morphTargetClass().isInstance(morphTarget)) {
                    throw new IllegalStateException("Editor Morph Target collection contains an invalid value.");
                }
                final ParameterId boundParameter = morphParameterId(parameterSources, morphTarget);
                if (plan.targetParameterId().equals(boundParameter)
                        && !plan.sourceParameterId().equals(plan.targetParameterId())) {
                    targetBound = true;
                }
                if (!plan.sourceParameterId().equals(boundParameter)) {
                    continue;
                }
                final float value = morphKeyValue(morphTarget);
                // Native reference semantics: the whole Morph Target setting moves unchanged
                // (no remap, no clamp); inversion only negates each key value.
                final float mappedValue = plan.invertAfterTransfer() ? -value + 0.0F : value;
                if (!Float.isFinite(mappedValue)) {
                    throw new IllegalStateException("Mapped Morph Target values must be finite.");
                }
                mapped.add(new MorphTransfer(morphTarget, targetGuid, mappedValue));
            }
            if (targetBound) {
                throw new IllegalStateException("The target is already bound to the destination parameter.");
            }
            if (mapped.isEmpty()) {
                throw new IllegalStateException("The target is not bound to the source parameter.");
            }
            requireDistinct(mapped.stream().map(MorphTransfer::mapped).toList());
            transfers.put(target, List.copyOf(mapped));
        }

        final Map<ParameterBindingTarget, List<String>> beforeMorphOrders = tracedMorphTransferOrders(selected);
        final int admittedUndoCount = lifecycleEvents.runVetoedLifecycle(
                ParameterBindingLifecycleEvent.Operation.TRANSFER_MORPH_BINDINGS_CLAMPED,
                identity,
                List.of(plan.sourceParameterId()),
                selected,
                Optional.of(plan.targetParameterId()),
                Optional.empty(),
                Optional.of(plan.invertAfterTransfer()),
                "Turboism: Transfer Morph Target Bindings",
                () -> mutateMorph("Transfer Morph Target Bindings", selected, transfers, sourceGuid, targetGuid));
        traceMorphTransferOrders(beforeMorphOrders, tracedMorphTransferOrders(selected), admittedUndoCount);
    }

    private int mutateMorph(
            final String action,
            final List<ParameterBindingTarget> targets,
            final Map<ParameterBindingTarget, List<MorphTransfer>> transfers,
            final Object sourceGuid,
            final Object targetGuid) {
        EditorHostThread.requireHostThread("Cubism parameter binding batch write");
        currentGuard.requireCurrent(identity, model);
        final Object app = callSites.appControllerInstanceStatic().invokeStatic();
        final boolean traceMorphTransfer = "Transfer Morph Target Bindings".equals(action)
                && Boolean.getBoolean("turboism.validation.editorParameterBindingMorphTrace");
        final int[] admitted = {0};
        authoringWriter.apply(EditorAuthoringWrite.of(MORPH_OPERATION_ID, "Turboism: " + action)
                .subject("binding-batch:morph:" + action)
                .refusalLabel("Parameter binding batch " + action)
                .admit((edit, transactionLabel) -> {
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                refresh(app, targets);
                                if (traceMorphTransfer) {
                                    traceMorphTransferSnapshot(morphOrdersUnchecked(targets));
                                }
                                return null;
                            });
                    final Object listenerAccepted = callSites.undoAddListener().invoke(edit, listener);
                    if (!(listenerAccepted instanceof Boolean listenerValue) || !listenerValue) {
                        throw new IllegalStateException("Cubism rejected the Morph Target group Undo listener.");
                    }
                    final Object utils = callSites.morphTargetUtilsInstance().readStatic();
                    for (ParameterBindingTarget target : targets) {
                        for (MorphTransfer transfer : Objects.requireNonNull(transfers.get(target), "transfer")) {
                            // Construct-and-redo: applies the binding change and returns the Undo.
                            final Object undo = callSites
                                    .morphTargetChangeParameter()
                                    .invoke(
                                            utils,
                                            transfer.morphTarget(),
                                            transfer.targetGuid(),
                                            Float.valueOf(transfer.mapped()));
                            EditorAuthoringWrite.requireUndoAccepted(
                                    callSites.undoAdd().invoke(edit, undo, Boolean.TRUE), "Morph Target");
                            admitted[0]++;
                        }
                        final Object objectSource = targetLookup.find(identity, modelSource, model, target);
                        ExtendedInterpolationSync.transferMorphSetting(
                                objectSource, sourceGuid, targetGuid, edit, "Turboism: " + action);
                    }
                })
                .mutate(() -> {})
                .verifyApplied(() -> verifyMorphTransfersApplied(targets, transfers))
                .refresh(batchRequirements(targets))
                .build());
        currentGuard.requireCurrent(identity, model);
        return admitted[0];
    }

    private Object parameterSourceSet() {
        final Object set = callSites.modelSourceParameterSourceSet().invoke(modelSource);
        if (!callSites.parameterSourceSetClass().isInstance(set)) {
            throw new IllegalStateException("Editor parameter source collection is unavailable.");
        }
        return set;
    }

    private ParameterId morphParameterId(final Object parameterSources, final Object morphTarget) {
        final Object parameterGuid = callSites.morphTargetParameterGuid().invoke(morphTarget);
        if (parameterGuid == null) {
            throw new IllegalStateException("Editor Morph Target parameter is unavailable.");
        }
        final Object parameterSource = callSites.parameterSourceSetGet().invoke(parameterSources, parameterGuid);
        if (parameterSource == null) {
            throw new IllegalStateException("Editor Morph Target parameter is outside the active model.");
        }
        final Object hostId = callSites.parameterSourceId().invoke(parameterSource);
        final Object value = callSites.idValue().invoke(hostId);
        if (!(value instanceof String id) || id.isBlank()) {
            throw new IllegalStateException("Editor Morph Target parameter identity is unavailable.");
        }
        return new ParameterId(id);
    }

    private float morphKeyValue(final Object morphTarget) {
        final Object value = callSites.morphTargetKeyValue().invoke(morphTarget);
        if (!(value instanceof Number number)) {
            throw new IllegalStateException("Editor Morph Target key value is not numeric.");
        }
        final float keyValue = number.floatValue();
        if (!Float.isFinite(keyValue)) {
            throw new IllegalStateException("Editor Morph Target key value must be finite.");
        }
        return keyValue;
    }

    private void requireTransferAllowed(final Object grid, final Object sourceGuid, final Object targetGuid) {
        final Object sourceBinding = callSites.keyformGridFindBinding().invoke(grid, sourceGuid);
        if (sourceBinding == null) {
            throw new IllegalStateException("The target is not bound to the source parameter.");
        }
        final Object targetBinding = callSites.keyformGridFindBinding().invoke(grid, targetGuid);
        if (targetBinding != null && !Objects.equals(sourceGuid, targetGuid)) {
            throw new IllegalStateException("The target is already bound to the destination parameter.");
        }
    }

    private void mutate(
            final String action,
            final List<ParameterBindingTarget> targets,
            final Mutation mutation,
            final TargetPostcondition postcondition) {
        EditorHostThread.requireHostThread("Cubism parameter binding batch write");
        currentGuard.requireCurrent(identity, model);
        final Object app = callSites.appControllerInstanceStatic().invokeStatic();
        final boolean traceInvert = "Invert Parameter Bindings".equals(action)
                && Boolean.getBoolean("turboism.editorObjectValidation.trace");
        final boolean traceTransfer = "Transfer Parameter Bindings".equals(action)
                && Boolean.getBoolean("turboism.editorObjectValidation.trace");
        final boolean traceClampedTransfer =
                traceTransfer && Boolean.getBoolean("turboism.validation.editorParameterBindingClampedTrace");
        final Map<ParameterBindingTarget, Object> sources = new LinkedHashMap<>();
        final Map<ParameterBindingTarget, Object> grids = new LinkedHashMap<>();
        authoringWriter.apply(EditorAuthoringWrite.of(BATCH_OPERATION_ID, "Turboism: " + action)
                .subject("binding-batch:" + action)
                .refusalLabel("Parameter binding batch " + action)
                // Every target admits its own all-edit Undo and refresh listener into the one root
                // edit; the mutation then walks the same targets in admission order.
                .admit((edit, transactionLabel) -> {
                    for (ParameterBindingTarget target : targets) {
                        final Object source = targetLookup.find(identity, modelSource, model, target);
                        sources.put(target, source);
                        grids.put(
                                target,
                                callSites.parameterControllableKeyformGrid().invoke(source));
                        final Object handler =
                                callSites.parameterControllableSourceHandler().invoke(source);
                        final Object undo = callSites
                                .parameterControllableHandlerCreateUndoForAllEdit()
                                .invoke(handler, "Turboism: " + action);
                        EditorAuthoringWrite.requireUndoAccepted(
                                callSites.undoAdd().invoke(edit, undo, Boolean.TRUE), "parameter-binding");
                        final Object listener =
                                resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                    refresh(app, targets);
                                    if (traceInvert) {
                                        traceInvertSnapshot(keyformOrdersUnchecked(targets));
                                    }
                                    if (traceTransfer) {
                                        traceTransferSnapshot(bindingParameterIdsUnchecked(targets));
                                    }
                                    if (traceClampedTransfer) {
                                        traceClampedTransferSnapshot(keyformOrdersUnchecked(targets));
                                    }
                                    return null;
                                });
                        callSites.undoAddListener().invoke(undo, listener);
                    }
                })
                .mutate(() -> targets.forEach(target -> {
                    mutation.apply(grids.get(target), target);
                    ExtendedInterpolationSync.rebuild(sources.get(target));
                }))
                .verifyApplied(
                        () -> targets.stream().allMatch(target -> postcondition.verify(grids.get(target), target)))
                .refresh(batchRequirements(targets))
                .build());
        currentGuard.requireCurrent(identity, model);
    }

    private boolean verifyMorphTransfersApplied(
            final List<ParameterBindingTarget> targets,
            final Map<ParameterBindingTarget, List<MorphTransfer>> transfers) {
        for (ParameterBindingTarget target : targets) {
            for (MorphTransfer transfer : Objects.requireNonNull(transfers.get(target), "transfer")) {
                final Object currentGuid = callSites.morphTargetParameterGuid().invoke(transfer.morphTarget());
                if (!Objects.equals(currentGuid, transfer.targetGuid())) {
                    return false;
                }
                if (Math.abs(morphKeyValue(transfer.morphTarget()) - transfer.mapped()) > 0.0001F) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean sameSortedKeys(final List<Float> actual, final List<Float> expected) {
        if (actual.size() != expected.size()) {
            return false;
        }
        final List<Float> sortedActual = new ArrayList<>(actual);
        final List<Float> sortedExpected = new ArrayList<>(expected);
        sortedActual.sort(Float::compare);
        sortedExpected.sort(Float::compare);
        for (int index = 0; index < sortedActual.size(); index++) {
            if (Math.abs(sortedActual.get(index) - sortedExpected.get(index)) > 0.0001F) {
                return false;
            }
        }
        return true;
    }

    @FunctionalInterface
    private interface TargetPostcondition {
        boolean verify(Object grid, ParameterBindingTarget target);
    }

    private List<Object> boundParameterGuids(final Object grid) {
        final Object value = callSites.keyformGridBindings().invoke(grid);
        if (!(value instanceof List<?> bindings)) {
            throw new IllegalStateException("Editor parameter bindings are not a list.");
        }
        return bindings.stream()
                .map(binding -> callSites.keyformBindingParameterGuid().invoke(binding))
                .toList();
    }

    private Map<ParameterBindingTarget, List<String>> tracedInvertKeyformOrders(
            final List<ParameterBindingTarget> targets) {
        if (!Boolean.getBoolean("turboism.editorObjectValidation.trace")) {
            return Map.of();
        }
        requireAuthorized(
                EditorParameterBindingBatchWriteSelectorContract.INVERT_CAPABILITY_ID,
                EditorParameterBindingBatchWriteSelectorContract.INVERT_VALIDATION_OBSERVATION_ALIASES);
        return keyformOrdersUnchecked(targets);
    }

    private Map<ParameterBindingTarget, List<String>> tracedTransferBindings(
            final List<ParameterBindingTarget> targets) {
        if (!Boolean.getBoolean("turboism.editorObjectValidation.trace")) {
            return Map.of();
        }
        return bindingParameterIdsUnchecked(targets);
    }

    private Map<ParameterBindingTarget, List<String>> tracedClampedTransferKeyformOrders(
            final List<ParameterBindingTarget> targets) {
        if (!Boolean.getBoolean("turboism.validation.editorParameterBindingClampedTrace")) {
            return Map.of();
        }
        return keyformOrdersUnchecked(targets);
    }

    private Map<ParameterBindingTarget, List<String>> tracedMorphTransferOrders(
            final List<ParameterBindingTarget> targets) {
        if (!Boolean.getBoolean("turboism.validation.editorParameterBindingMorphTrace")) {
            return Map.of();
        }
        return morphOrdersUnchecked(targets);
    }

    private Map<ParameterBindingTarget, List<String>> morphOrdersUnchecked(final List<ParameterBindingTarget> targets) {
        final Object parameterSources = parameterSourceSet();
        final LinkedHashMap<ParameterBindingTarget, List<String>> orders = new LinkedHashMap<>();
        for (ParameterBindingTarget target : targets) {
            final Object objectSource = targetLookup.find(identity, modelSource, model, target);
            final Object morphSet =
                    callSites.parameterControllableMorphTargetSet().invoke(objectSource);
            if (!callSites.morphTargetSetClass().isInstance(morphSet)) {
                throw new IllegalStateException("Editor Morph Target set is unavailable.");
            }
            final Object rawTargets = callSites.morphTargetSetMorphTargets().invoke(morphSet);
            if (!(rawTargets instanceof List<?> morphTargets)) {
                throw new IllegalStateException("Editor Morph Target collection is unavailable.");
            }
            final ArrayList<String> order = new ArrayList<>(morphTargets.size());
            for (Object morphTarget : morphTargets) {
                if (!callSites.morphTargetClass().isInstance(morphTarget)) {
                    throw new IllegalStateException("Editor Morph Target collection contains an invalid value.");
                }
                final Object keyformGuid = callSites.morphTargetKeyformGuid().invoke(morphTarget);
                final Object keyformText = callSites.formGuidValue().invoke(keyformGuid);
                if (!(keyformText instanceof String keyform) || keyform.isBlank()) {
                    throw new IllegalStateException("Editor Morph Target keyform GUID is unavailable.");
                }
                final ParameterId parameterId = morphParameterId(parameterSources, morphTarget);
                order.add(keyform + "|" + parameterId.value() + "|"
                        + Integer.toUnsignedString(Float.floatToRawIntBits(morphKeyValue(morphTarget))));
            }
            orders.put(target, List.copyOf(order));
        }
        return Map.copyOf(orders);
    }

    private Map<ParameterBindingTarget, List<String>> bindingParameterIdsUnchecked(
            final List<ParameterBindingTarget> targets) {
        final LinkedHashMap<ParameterBindingTarget, List<String>> bindings = new LinkedHashMap<>();
        for (ParameterBindingTarget target : targets) {
            final Object source = targetLookup.find(identity, modelSource, model, target);
            final Object grid = callSites.parameterControllableKeyformGrid().invoke(source);
            final List<String> parameterIds =
                    boundParameterGuids(grid).stream().map(this::guidValue).toList();
            bindings.put(target, parameterIds);
        }
        return Map.copyOf(bindings);
    }

    private String guidValue(final Object guid) {
        final Object text = callSites.guidValue().invoke(guid);
        if (!(text instanceof String value) || value.isBlank()) {
            throw new IllegalStateException("Editor parameter GUID is unavailable.");
        }
        return value;
    }

    private Map<ParameterBindingTarget, List<String>> keyformOrdersUnchecked(
            final List<ParameterBindingTarget> targets) {
        final LinkedHashMap<ParameterBindingTarget, List<String>> orders = new LinkedHashMap<>();
        for (ParameterBindingTarget target : targets) {
            final Object source = targetLookup.find(identity, modelSource, model, target);
            final Object grid = callSites.parameterControllableKeyformGrid().invoke(source);
            orders.put(target, keyformOrder(grid));
        }
        return Map.copyOf(orders);
    }

    private List<String> keyformOrder(final Object grid) {
        final Object value = callSites.keyformGridKeyformsOnGrid().invoke(grid);
        if (!(value instanceof List<?> keyforms)) {
            throw new IllegalStateException("Editor native keyform order is not a list.");
        }
        final ArrayList<String> order = new ArrayList<>(keyforms.size());
        for (Object keyform : keyforms) {
            final Object guid = callSites.keyformOnGridFormGuid().invoke(keyform);
            final Object text = callSites.formGuidValue().invoke(guid);
            if (!(text instanceof String valueAsString) || valueAsString.isBlank()) {
                throw new IllegalStateException("Editor native keyform GUID is unavailable.");
            }
            order.add(valueAsString);
        }
        return List.copyOf(order);
    }

    private static void traceInvertOrders(
            final Map<ParameterBindingTarget, List<String>> before,
            final Map<ParameterBindingTarget, List<String>> after) {
        writeInvertTrace(
                "before=" + before + System.lineSeparator() + "after=" + after + System.lineSeparator(), false);
    }

    private static void traceInvertSnapshot(final Map<ParameterBindingTarget, List<String>> snapshot) {
        writeInvertTrace("snapshot=" + snapshot + System.lineSeparator(), true);
    }

    private static void writeInvertTrace(final String evidence, final boolean append) {
        writeValidationTrace("parameter-binding-invert-native-order.txt", evidence, append);
    }

    private static void traceTransferBindings(
            final Map<ParameterBindingTarget, List<String>> before,
            final Map<ParameterBindingTarget, List<String>> after) {
        if (before.isEmpty() && after.isEmpty()) return;
        writeTransferTrace(
                "before=" + before + System.lineSeparator() + "after=" + after + System.lineSeparator(), false);
    }

    private static void traceTransferSnapshot(final Map<ParameterBindingTarget, List<String>> snapshot) {
        writeTransferTrace("snapshot=" + snapshot + System.lineSeparator(), true);
    }

    private static void writeTransferTrace(final String evidence, final boolean append) {
        writeValidationTrace("parameter-binding-transfer-native-bindings.txt", evidence, append);
    }

    private static void traceClampedTransferOrders(
            final Map<ParameterBindingTarget, List<String>> before,
            final Map<ParameterBindingTarget, List<String>> after) {
        if (before.isEmpty() && after.isEmpty()) return;
        writeClampedTransferTrace(
                "before=" + before + System.lineSeparator() + "after=" + after + System.lineSeparator(), false);
    }

    private static void traceClampedTransferSnapshot(final Map<ParameterBindingTarget, List<String>> snapshot) {
        writeClampedTransferTrace("snapshot=" + snapshot + System.lineSeparator(), true);
    }

    private static void writeClampedTransferTrace(final String evidence, final boolean append) {
        writeValidationTrace("parameter-binding-clamped-transfer-native-order.txt", evidence, append);
    }

    private static void traceMorphTransferOrders(
            final Map<ParameterBindingTarget, List<String>> before,
            final Map<ParameterBindingTarget, List<String>> after,
            final int admittedUndoCount) {
        if (before.isEmpty() && after.isEmpty()) return;
        writeMorphTransferTrace(
                "before=" + before + System.lineSeparator()
                        + "after=" + after + System.lineSeparator()
                        + "admittedUndoCount=" + admittedUndoCount + System.lineSeparator(),
                false);
    }

    private static void traceMorphTransferSnapshot(final Map<ParameterBindingTarget, List<String>> snapshot) {
        writeMorphTransferTrace("snapshot=" + snapshot + System.lineSeparator(), true);
    }

    private static void writeMorphTransferTrace(final String evidence, final boolean append) {
        writeValidationTrace("parameter-binding-morph-transfer-native-order.txt", evidence, append);
    }

    private static void writeValidationTrace(final String fileName, final String evidence, final boolean append) {
        EditorObjectValidationTrace.writeArtifact(fileName, evidence, append);
    }

    private Object parameterGuid(final ParameterId parameterId) {
        return callSites.parameterSourceGuid().invoke(parameterSourceLookup.find(model, parameterId));
    }

    private void requireOrdinaryParameter(final ParameterId parameterId) {
        final Object source = parameterSourceLookup.find(model, parameterId);
        if (source == null) throw new IllegalStateException("The parameter source is unavailable.");
        final Object morph = callSites.parameterSourceMorphTarget().invoke(source);
        if (!(morph instanceof Boolean isMorphTarget)) {
            throw new IllegalStateException("The parameter type is unavailable.");
        }
        if (isMorphTarget) {
            throw new IllegalStateException(
                    "Clamped ordinary binding transfer cannot target a Morph Target parameter.");
        }
    }

    private void requireMorphParameter(final ParameterId parameterId, final String role) {
        final Object source = parameterSourceLookup.find(model, parameterId);
        if (source == null) {
            throw new IllegalStateException("The Morph Target " + role + " parameter is unavailable.");
        }
        final Object morph = callSites.parameterSourceMorphTarget().invoke(source);
        if (!(morph instanceof Boolean isMorphTarget)) {
            throw new IllegalStateException("The Morph Target " + role + " type is unavailable.");
        }
        if (!isMorphTarget) {
            throw new IllegalStateException(
                    "Morph Target binding transfer requires a Morph Target " + role + " parameter.");
        }
    }

    private ParameterRange parameterRange(final ParameterId parameterId) {
        final Object source = parameterSourceLookup.find(model, parameterId);
        if (source == null) throw new IllegalStateException("The parameter source is unavailable.");
        final float minimum = number(callSites.parameterSourceMinimum().invoke(source));
        final float maximum = number(callSites.parameterSourceMaximum().invoke(source));
        if (!Float.isFinite(minimum) || !Float.isFinite(maximum) || minimum > maximum) {
            throw new IllegalStateException("The parameter range is invalid.");
        }
        return new ParameterRange(minimum, maximum);
    }

    private static List<Float> keyValues(final Object value) {
        if (!(value instanceof List<?> keys)) {
            throw new IllegalStateException("Editor keyform values are not a list.");
        }
        final ArrayList<Float> result = new ArrayList<>(keys.size());
        for (Object key : keys) {
            if (!(key instanceof Number number)) {
                throw new IllegalStateException("Editor keyform values are not numeric.");
            }
            final float valueAsFloat = number.floatValue();
            if (!Float.isFinite(valueAsFloat)) {
                throw new IllegalStateException("Editor keyform values must be finite.");
            }
            result.add(valueAsFloat == 0.0F ? 0.0F : valueAsFloat);
        }
        return List.copyOf(result);
    }

    private static void requireDistinct(final List<Float> values) {
        for (int index = 0; index < values.size(); index++) {
            for (int other = 0; other < index; other++) {
                if (near(values.get(index), values.get(other))) {
                    throw new IllegalStateException("Mapped binding points would collide.");
                }
            }
        }
    }

    private static float clamp(final float value, final float minimum, final float maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static float number(final Object value) {
        if (!(value instanceof Number number)) {
            throw new IllegalStateException("Editor parameter range is not numeric.");
        }
        return number.floatValue();
    }

    private static boolean near(final float left, final float right) {
        return Math.abs(left - right) <= EPSILON;
    }

    private static List<ParameterBindingTarget> targets(final List<ParameterBindingTarget> targets) {
        final List<ParameterBindingTarget> copy = List.copyOf(Objects.requireNonNull(targets, "targets"));
        if (copy.isEmpty()) throw new IllegalArgumentException("targets must not be empty");
        if (copy.stream().distinct().count() != copy.size()) {
            throw new IllegalArgumentException("targets must not contain duplicates");
        }
        return copy;
    }

    private static java.util.Set<EditorRefreshRequirement> batchRequirements(
            final List<ParameterBindingTarget> targets) {
        final EnumSet<EditorRefreshRequirement> requirements = EnumSet.of(
                EditorRefreshRequirement.MODEL_INSTANCES,
                EditorRefreshRequirement.PARAMETER_PALETTE,
                EditorRefreshRequirement.CANVAS,
                EditorRefreshRequirement.MARK_DIRTY);
        for (ParameterBindingTarget target : targets) {
            requirements.add(
                    target.type() == ParameterBindingTargetType.ART_MESH
                                    || target.type() == ParameterBindingTargetType.ART_PATH
                                    || target.type() == ParameterBindingTargetType.GLUE
                                    || target.type() == ParameterBindingTargetType.PART
                                    || target.type() == ParameterBindingTargetType.ALIAS
                            ? EditorRefreshRequirement.PART_PALETTE
                            : EditorRefreshRequirement.DEFORMER_PALETTE);
        }
        return requirements;
    }

    private void refresh(final Object app, final List<ParameterBindingTarget> targets) {
        for (final ParameterBindingTarget target : targets) {
            ExtendedInterpolationSync.rebuild(targetLookup.find(identity, modelSource, model, target));
        }
        callSites.modelSourceUpdateInstances().invoke(modelSource);
        final Object pack = callSites.appControllerCompletePack().invoke(app);
        callSites.completePackUpdateParameter().invoke(pack, Boolean.TRUE);
        final Predicate<ParameterBindingTarget> isPartPalette =
                target -> target.type() == ParameterBindingTargetType.ART_MESH
                        || target.type() == ParameterBindingTargetType.ART_PATH
                        || target.type() == ParameterBindingTargetType.GLUE
                        || target.type() == ParameterBindingTargetType.PART
                        || target.type() == ParameterBindingTargetType.ALIAS;
        if (targets.stream().anyMatch(isPartPalette)) {
            callSites.completePackUpdatePartPalette().invoke(pack, Boolean.TRUE);
        }
        if (targets.stream().anyMatch(isPartPalette.negate())) {
            callSites.completePackUpdateDeformerPalette().invoke(pack, Boolean.TRUE);
        }
        callSites.completePackRepaintCanvas().invoke(pack, Boolean.TRUE);
    }

    private void requireAuthorized(final String capabilityId) {
        requireAuthorized(capabilityId, EditorParameterBindingBatchWriteSelectorContract.TRANSFER_REQUIRED_ALIASES);
    }

    private void requireAuthorized(final String capabilityId, final Set<String> aliases) {
        if (!resolver.authorizesFeature(
                EditorParameterBindingBatchWriteSelectorContract.ADAPTER_SLICE_ID, capabilityId, aliases)) {
            throw new UnsupportedOperationException(
                    "Editor parameter-binding batch writes require exact verified host evidence.");
        }
    }

    private record ParameterRange(float minimum, float maximum) {}

    private record ClampedTransfer(List<Float> before, List<Float> mapped) {}

    private record MorphTransfer(Object morphTarget, Object targetGuid, float mapped) {}

    @FunctionalInterface
    private interface Mutation {
        void apply(Object grid, ParameterBindingTarget target);
    }
}
