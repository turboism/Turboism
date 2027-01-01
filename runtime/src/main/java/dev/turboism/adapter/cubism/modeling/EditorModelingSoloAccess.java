package dev.turboism.adapter.cubism.modeling;

import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.mapping.verification.ModelingSoloVerificationManifest;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingSoloService;
import dev.turboism.sdk.cubism.modeling.ModelingSoloState;
import dev.turboism.sdk.cubism.modeling.ModelingSoloStateChangedEvent;
import dev.turboism.sdk.cubism.modeling.ModelingSoloUpdateRequest;
import dev.turboism.ui.host.EdtDispatch;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Verified runtime accessor for Cubism's native modeling-view solo mode.
 *
 * <p>All host invocations bind through the declarative {@link GeneratedModelingSoloCallSites}
 * call-site bundle (zero hardcoded obfuscated symbols) and execute on the Swing EDT. Cubism 5.3.00+ solo
 * display controls ({@code enableApplyOpacityForSolo} / {@code enableApplyColorForSolo}) are
 * strictly fail-closed on {@code 5.0.00} through {@code 5.2.03}. State changes triggered either
 * through this service or via native Cubism menus/shortcuts are deduplicated against the last
 * observed lightweight snapshot per view and dispatched asynchronously as
 * {@link ModelingSoloStateChangedEvent} without timers or polling.</p>
 */
public final class EditorModelingSoloAccess
        implements ModelingSoloService,
                NativeModelingSoloBridge.Handler,
                AutoCloseable,
                DeferredSemanticLifecycleScope.ConditionalVetoGuarded {

    private static final String TABLE_NAME = "modeling-solo";
    private static final String SUPPORTS_DISPLAY_CONTROLS_KEY = "supportsDisplayControls";

    private static final ThreadLocal<Boolean> IN_HOOK = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private final VerifiedMemberResolver resolver;
    private final String cubismVersion;
    private final boolean supportsDisplayControls;
    private final Consumer<ModelingSoloStateChangedEvent> eventPublisher;
    private final ModelingSoloLifecycleEvents lifecycleEvents;
    private final Map<Object, ModelingSoloState> lastStates = Collections.synchronizedMap(new WeakHashMap<>());

    private volatile GeneratedModelingSoloCallSites callSites;
    private volatile boolean closed;

    /**
     * Creates a new {@code EditorModelingSoloAccess}.
     *
     * @param resolver verified resolver for the {@code modeling-solo} slice
     * @param eventPublisher asynchronous event publisher invoked only when solo state changes
     */
    public EditorModelingSoloAccess(
            final VerifiedMemberResolver resolver, final Consumer<ModelingSoloStateChangedEvent> eventPublisher) {
        this(resolver, eventPublisher, ModelingSoloLifecycleEvents.disabled());
    }

    /**
     * Creates a new {@code EditorModelingSoloAccess} with a session-scoped lifecycle event
     * publisher.
     *
     * @param resolver verified resolver for the {@code modeling-solo} slice
     * @param eventPublisher asynchronous event publisher invoked only when solo state changes
     * @param lifecycleEvents session-scoped lifecycle event publisher
     */
    public EditorModelingSoloAccess(
            final VerifiedMemberResolver resolver,
            final Consumer<ModelingSoloStateChangedEvent> eventPublisher,
            final ModelingSoloLifecycleEvents lifecycleEvents) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher");
        this.lifecycleEvents = Objects.requireNonNull(lifecycleEvents, "lifecycleEvents");
        this.cubismVersion = resolver.admittedCubismVersion();
        this.supportsDisplayControls = resolveDisplayControlsSupport(resolver, cubismVersion);
    }

    private static boolean resolveDisplayControlsSupport(final VerifiedMemberResolver resolver, final String version) {
        if (!Boolean.parseBoolean(TargetClassTable.value(TABLE_NAME, version, SUPPORTS_DISPLAY_CONTROLS_KEY))) {
            return false;
        }
        return resolver.authorizesFeature(
                ModelingSoloVerificationManifest.ADAPTER_SLICE_ID,
                ModelingSoloVerificationManifest.DISPLAY_CONTROLS_CAPABILITY_ID,
                ModelingSoloVerificationManifest.DISPLAY_CONTROL_ALIASES);
    }

    /**
     * Returns whether the bound host version supports Cubism 5.3.00+ solo display controls.
     *
     * @return {@code true} on Cubism 5.3.00+ when display-control selectors are verified
     */
    public boolean supportsDisplayControls() {
        return supportsDisplayControls;
    }

    @Override
    public boolean isAvailable() {
        if (closed) {
            return false;
        }
        return dispatchOnEdt("modeling-solo.isAvailable", () -> activeModelingViewOrNull() != null);
    }

    @Override
    public boolean isVetoGuarded() {
        return !closed;
    }

    @Override
    public ModelingSoloState state() {
        requireOpen();
        return dispatchOnEdt("modeling-solo.read", () -> {
            final Object view = requireActiveModelingView();
            final ModelingSoloState current = readStateOnEdt(view);
            lastStates.put(view, current);
            return current;
        });
    }

    @Override
    public ModelingSoloState update(final ModelingSoloUpdateRequest request) {
        Objects.requireNonNull(request, "request");
        requireOpen();
        if (request.modifiesDisplayControls() && !supportsDisplayControls) {
            throw new UnsupportedOperationException(
                    "Solo display controls (applyOpacity / applyColor) require Cubism Editor 5.3.00 or later"
                            + " (current host: "
                            + cubismVersion
                            + ").");
        }
        final ModelingSoloLifecycleEvent.Operation operation = classifyOperation(request);
        final Optional<String> detail = describeUpdate(request);
        return executeVetoGuardedWrite(operation, detail, () -> applyUpdate(request));
    }

    private ModelingSoloState executeVetoGuardedWrite(
            final ModelingSoloLifecycleEvent.Operation operation,
            final Optional<String> detail,
            final Supplier<ModelingSoloState> hostWrite) {
        if (lifecycleEvents.isActiveOnCurrentThread()) {
            return hostWrite.get();
        }
        final Optional<String> vetoReason = lifecycleEvents.veto(operation, detail);
        if (vetoReason.isPresent()) {
            throw new LifecycleOperationVetoedException("modelingSolo." + operation.name(), vetoReason.get());
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> lifecycleEvents.runWithinActiveScope(() -> {
                    lifecycleEvents.before(operation, detail);
                    boolean succeeded = false;
                    try {
                        final ModelingSoloState result = hostWrite.get();
                        succeeded = result != null;
                        if (succeeded) {
                            lifecycleEvents.on(operation, detail);
                        }
                        return result;
                    } finally {
                        lifecycleEvents.after(operation, detail, succeeded);
                    }
                }),
                Objects::nonNull);
    }

    private ModelingSoloState applyUpdate(final ModelingSoloUpdateRequest request) {
        return dispatchOnEdt("modeling-solo.write", () -> {
            final Object view = requireActiveModelingView();
            final ModelingSoloState previous = lastStates.computeIfAbsent(view, this::readStateOnEdt);
            if (!request.hasChanges()) {
                return previous;
            }
            final GeneratedModelingSoloCallSites sites = callSites();
            final List<Object> resolvedTargets = request.targetObjectIds().isPresent()
                    ? resolveTargetObjectsOnEdt(
                            sites, view, request.targetObjectIds().get())
                    : null;

            final Boolean previousInHook = IN_HOOK.get();
            IN_HOOK.set(Boolean.TRUE);
            boolean completedNormally = false;
            try {
                boolean needsSoloStateSync = false;
                if (request.active().isPresent()) {
                    sites.setSolo().invoke(view, request.active().get());
                    needsSoloStateSync = true;
                }
                if (resolvedTargets != null) {
                    final Collection<Object> targetSet = HostHandles.asMutableCollection(
                            sites.getSoloTargetObjects().invoke(view),
                            "Host CEViewContext_ModelingView.getSoloTargetObjects() returned null.");
                    targetSet.clear();
                    targetSet.addAll(resolvedTargets);
                    needsSoloStateSync = true;
                }
                if (request.maskColorRgba().isPresent()) {
                    final Color color = request.maskColorRgba().get();
                    final Object hostColor =
                            sites.colorCtorRgba().construct(color.red(), color.green(), color.blue(), color.alpha());
                    sites.setSoloMaskColor().invoke(view, hostColor);
                }
                if (request.applyOpacity().isPresent()) {
                    sites.setEnableApplyOpacityForSolo()
                            .invoke(view, request.applyOpacity().get());
                }
                if (request.applyColor().isPresent()) {
                    sites.setEnableApplyColorForSolo()
                            .invoke(view, request.applyColor().get());
                }
                if (needsSoloStateSync) {
                    sites.updateSoloState().invoke(view);
                }
                completedNormally = true;
            } finally {
                if (!completedNormally) {
                    lastStates.remove(view);
                }
                IN_HOOK.set(Boolean.TRUE.equals(previousInHook));
            }

            final ModelingSoloState current = readStateOnEdt(view);
            publishIfChanged(view, previous, current);
            return current;
        });
    }

    private static ModelingSoloLifecycleEvent.Operation classifyOperation(final ModelingSoloUpdateRequest request) {
        int count = 0;
        ModelingSoloLifecycleEvent.Operation single = ModelingSoloLifecycleEvent.Operation.UPDATE;
        if (request.active().isPresent()) {
            count++;
            single = ModelingSoloLifecycleEvent.Operation.SET_ACTIVE;
        }
        if (request.targetObjectIds().isPresent()) {
            count++;
            single = ModelingSoloLifecycleEvent.Operation.SET_TARGET_OBJECTS;
        }
        if (request.maskColorRgba().isPresent()) {
            count++;
            single = ModelingSoloLifecycleEvent.Operation.SET_MASK_COLOR;
        }
        if (request.applyOpacity().isPresent()) {
            count++;
            single = ModelingSoloLifecycleEvent.Operation.SET_APPLY_OPACITY;
        }
        if (request.applyColor().isPresent()) {
            count++;
            single = ModelingSoloLifecycleEvent.Operation.SET_APPLY_COLOR;
        }
        return count == 1 ? single : ModelingSoloLifecycleEvent.Operation.UPDATE;
    }

    private static Optional<String> describeUpdate(final ModelingSoloUpdateRequest request) {
        final StringBuilder sb = new StringBuilder();
        request.active().ifPresent(v -> appendField(sb, "active", v));
        request.targetObjectIds().ifPresent(v -> appendField(sb, "targetObjectIds", v.size()));
        request.maskColorRgba()
                .ifPresent(c -> appendField(
                        sb, "maskColorRgba", "(" + c.red() + "," + c.green() + "," + c.blue() + "," + c.alpha() + ")"));
        request.applyOpacity().ifPresent(v -> appendField(sb, "applyOpacity", v));
        request.applyColor().ifPresent(v -> appendField(sb, "applyColor", v));
        return sb.isEmpty() ? Optional.empty() : Optional.of(sb.toString());
    }

    private static void appendField(final StringBuilder sb, final String key, final Object value) {
        if (!sb.isEmpty()) {
            sb.append(',');
        }
        sb.append(key).append('=').append(value);
    }

    /**
     * Hook callback invoked on entry of a hooked solo mutator before host fields are modified.
     *
     * <p>Performs an O(1) lookup against {@code lastStates}; only captures a read-only baseline
     * snapshot when the modeling view has not been observed yet.</p>
     *
     * @param modelingView host {@code CEViewContext_ModelingView} instance
     */
    @Override
    public void onBeforeSoloStateUpdate(final Object modelingView) {
        if (closed || modelingView == null || Boolean.TRUE.equals(IN_HOOK.get())) {
            return;
        }
        if (lastStates.containsKey(modelingView)) {
            return;
        }
        final Boolean previousInHook = IN_HOOK.get();
        IN_HOOK.set(Boolean.TRUE);
        try {
            final GeneratedModelingSoloCallSites sites = callSites();
            if (!sites.modelingViewClass().isInstance(modelingView)) {
                return;
            }
            lastStates.putIfAbsent(modelingView, readStateOnEdt(modelingView));
        } finally {
            IN_HOOK.set(Boolean.TRUE.equals(previousInHook));
        }
    }

    /**
     * Hook callback invoked on normal exit of {@code CEViewContext_ModelingView#updateSoloState()},
     * {@code setSoloMaskColor(CColor)}, or a Cubism 5.3.00+ solo display-control setter.
     *
     * <p>Strictly read-only and re-entrancy guarded: never invokes host setters or traverses the
     * full model object graph.</p>
     *
     * @param modelingView host {@code CEViewContext_ModelingView} instance
     */
    @Override
    public void onSoloStateUpdated(final Object modelingView) {
        if (closed || modelingView == null || Boolean.TRUE.equals(IN_HOOK.get())) {
            return;
        }
        final Boolean previousInHook = IN_HOOK.get();
        IN_HOOK.set(Boolean.TRUE);
        try {
            final GeneratedModelingSoloCallSites sites = callSites();
            if (!sites.modelingViewClass().isInstance(modelingView)) {
                return;
            }
            final ModelingSoloState current = readStateOnEdt(modelingView);
            final ModelingSoloState previous = lastStates.put(modelingView, current);
            if (previous != null && !previous.equals(current)) {
                eventPublisher.accept(new ModelingSoloStateChangedEvent(previous, current));
            }
        } finally {
            IN_HOOK.set(Boolean.TRUE.equals(previousInHook));
        }
    }

    /**
     * Records an initial baseline snapshot for a modeling view if none is tracked yet, enabling
     * subsequent native exit hooks to emit transitions against a known prior state.
     *
     * @param modelingView host {@code CEViewContext_ModelingView} instance
     * @return observed solo state snapshot
     */
    public ModelingSoloState observeBaseline(final Object modelingView) {
        Objects.requireNonNull(modelingView, "modelingView");
        requireOpen();
        return dispatchOnEdt("modeling-solo.observeBaseline", () -> {
            final ModelingSoloState current = readStateOnEdt(modelingView);
            lastStates.putIfAbsent(modelingView, current);
            return current;
        });
    }

    /**
     * Records an initial baseline snapshot for the currently active modeling view on the EDT if
     * one is active and not yet tracked.
     */
    void observeActiveBaselineOnEdt() {
        if (closed || Boolean.TRUE.equals(IN_HOOK.get())) {
            return;
        }
        final Object view = activeModelingViewOrNull();
        if (view == null || lastStates.containsKey(view)) {
            return;
        }
        final Boolean previousInHook = IN_HOOK.get();
        IN_HOOK.set(Boolean.TRUE);
        try {
            lastStates.putIfAbsent(view, readStateOnEdt(view));
        } finally {
            IN_HOOK.set(Boolean.TRUE.equals(previousInHook));
        }
    }

    /**
     * Records an initial baseline snapshot for {@code candidateView} when it is an untracked
     * {@code CEViewContext_ModelingView} instance; safely ignores null or non-modeling views.
     *
     * @param candidateView newly activated host view context
     */
    void observeBaselineIfModelingView(final Object candidateView) {
        if (closed || candidateView == null || Boolean.TRUE.equals(IN_HOOK.get())) {
            return;
        }
        if (lastStates.containsKey(candidateView)) {
            return;
        }
        dispatchOnEdt("modeling-solo.observeBaseline", () -> {
            if (closed || Boolean.TRUE.equals(IN_HOOK.get()) || lastStates.containsKey(candidateView)) {
                return null;
            }
            final Boolean previousInHook = IN_HOOK.get();
            IN_HOOK.set(Boolean.TRUE);
            try {
                final GeneratedModelingSoloCallSites sites = callSites();
                if (!sites.modelingViewClass().isInstance(candidateView)) {
                    return null;
                }
                lastStates.putIfAbsent(candidateView, readStateOnEdt(candidateView));
            } finally {
                IN_HOOK.set(Boolean.TRUE.equals(previousInHook));
            }
            return null;
        });
    }

    private static <T> T dispatchOnEdt(final String label, final Supplier<T> task) {
        return EdtDispatch.call(label, task::get);
    }

    private void publishIfChanged(
            final Object view, final ModelingSoloState previous, final ModelingSoloState current) {
        lastStates.put(view, current);
        if (previous != null && !previous.equals(current)) {
            eventPublisher.accept(new ModelingSoloStateChangedEvent(previous, current));
        }
    }

    private Object activeModelingViewOrNull() {
        final GeneratedModelingSoloCallSites sites = callSites();
        final Object appCtrl = sites.appControllerInstance().invokeStatic();
        if (appCtrl == null) {
            return null;
        }
        final Object currentView = sites.appControllerCurrentView().invoke(appCtrl);
        if (currentView == null || !sites.modelingViewClass().isInstance(currentView)) {
            return null;
        }
        return currentView;
    }

    private Object requireActiveModelingView() {
        final Object view = activeModelingViewOrNull();
        if (view == null) {
            throw new UnsupportedOperationException(
                    "Modeling solo mode is only available when a modeling view is active.");
        }
        return view;
    }

    private ModelingSoloState readStateOnEdt(final Object view) {
        final GeneratedModelingSoloCallSites sites = callSites();
        final boolean active = Boolean.TRUE.equals(sites.isSolo().invoke(view));
        final List<String> targetIds = readTargetObjectIdsOnEdt(sites, view);
        final Color maskColor = readMaskColorOnEdt(sites, view);
        final Optional<Boolean> applyOpacity;
        final Optional<Boolean> applyColor;
        if (supportsDisplayControls) {
            applyOpacity = Optional.of(
                    Boolean.TRUE.equals(sites.getEnableApplyOpacityForSolo().invoke(view)));
            applyColor = Optional.of(
                    Boolean.TRUE.equals(sites.getEnableApplyColorForSolo().invoke(view)));
        } else {
            applyOpacity = Optional.empty();
            applyColor = Optional.empty();
        }
        return new ModelingSoloState(active, targetIds, maskColor, supportsDisplayControls, applyOpacity, applyColor);
    }

    private List<String> readTargetObjectIdsOnEdt(final GeneratedModelingSoloCallSites sites, final Object view) {
        final Object rawSet = sites.getSoloTargetObjects().invoke(view);
        if (!(rawSet instanceof Collection<?> targets) || targets.isEmpty()) {
            return List.of();
        }
        final List<String> ids = new ArrayList<>(targets.size());
        for (Object target : targets) {
            if (target == null) {
                continue;
            }
            final String id = extractObjectIdOnEdt(sites, target);
            if (id != null && !id.isBlank()) {
                ids.add(id);
            }
        }
        Collections.sort(ids);
        return List.copyOf(new LinkedHashSet<>(ids));
    }

    private Color readMaskColorOnEdt(final GeneratedModelingSoloCallSites sites, final Object view) {
        final Object hostColor = sites.getSoloMaskColor().invoke(view);
        if (hostColor == null) {
            return new Color(0.0f, 0.0f, 0.0f, 0.0f);
        }
        final float r = ((Number) sites.colorGetRed().invoke(hostColor)).floatValue();
        final float g = ((Number) sites.colorGetGreen().invoke(hostColor)).floatValue();
        final float b = ((Number) sites.colorGetBlue().invoke(hostColor)).floatValue();
        final float a = ((Number) sites.colorGetAlpha().invoke(hostColor)).floatValue();
        return new Color(r, g, b, a);
    }

    private List<Object> resolveTargetObjectsOnEdt(
            final GeneratedModelingSoloCallSites sites, final Object view, final List<String> requestedIds) {
        if (requestedIds.isEmpty()) {
            return List.of();
        }
        final Object model = sites.modelingViewGetModel().invoke(view);
        if (model == null) {
            throw new IllegalStateException("Active modeling view has no loaded model.");
        }
        final Object rawAll = sites.modelGetAllObjects().invoke(model);
        if (!(rawAll instanceof Collection<?> allObjects)) {
            throw new IllegalStateException("Host CModel.getAllObjects() did not return a Collection.");
        }
        final Map<String, Object> byId = new LinkedHashMap<>();
        for (Object obj : allObjects) {
            if (obj == null) {
                continue;
            }
            final String id = extractObjectIdOnEdt(sites, obj);
            if (id != null && !id.isBlank()) {
                byId.putIfAbsent(id, obj);
            }
        }
        final List<Object> resolved = new ArrayList<>(requestedIds.size());
        final List<String> missing = new ArrayList<>();
        for (String requestedId : requestedIds) {
            final Object found = byId.get(requestedId);
            if (found == null) {
                missing.add(requestedId);
            } else {
                resolved.add(found);
            }
        }
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("Unknown solo target object ID(s): " + String.join(", ", missing));
        }
        return resolved;
    }

    private String extractObjectIdOnEdt(final GeneratedModelingSoloCallSites sites, final Object controllable) {
        final Object idObj = sites.controllableGetId().invoke(controllable);
        if (idObj == null) {
            return null;
        }
        final Object idString = sites.idGetIdString().invoke(idObj);
        return idString != null ? idString.toString() : null;
    }

    private GeneratedModelingSoloCallSites callSites() {
        GeneratedModelingSoloCallSites bound = callSites;
        if (bound == null) {
            synchronized (this) {
                bound = callSites;
                if (bound == null) {
                    requireOpen();
                    bound = GeneratedModelingSoloCallSites.bind(resolver);
                    callSites = bound;
                }
            }
        }
        return bound;
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("EditorModelingSoloAccess is closed.");
        }
    }

    @Override
    public void close() {
        closed = true;
        lastStates.clear();
        final GeneratedModelingSoloCallSites bound = callSites;
        callSites = null;
        if (bound != null) {
            bound.close();
        }
    }
}
