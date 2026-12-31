package dev.turboism.ui.appearance.control;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.internal.Requirements;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.appearance.PaletteEntryState;
import dev.turboism.sdk.ui.appearance.UiColor;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.Component;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Runtime owner of generation-bound, transient model-palette overrides. */
public final class PaletteAppearanceCoordinator implements AutoCloseable {

    /** Identifies the Cubism palette surface targeted by an appearance override. */
    public enum Palette {
        /** Part. */
        PART,
        /** Deformer part. */
        DEFORMER_PART,
        /** Deformer. */
        DEFORMER,
        /** Parameter. */
        PARAMETER,
        /** Parameter group. */
        PARAMETER_GROUP
    }

    /** Identifies the visual attribute modified by a palette override entry. */
    public enum Property {
        /** Font size. */
        FONT_SIZE,
        /** Bold. */
        BOLD,
        /** Italic. */
        ITALIC,
        /** Text color. */
        TEXT_COLOR,
        /** Background color. */
        BACKGROUND_COLOR,
        /** Leading action. */
        LEADING_ACTION
    }

    /**
     * The full generation-bound identity an override is registered against: which content, which
     * model, and which host and provider incarnations were live at the time.
     *
     * <p>Every generation is compared exactly, so an override never survives into a later incarnation
     * of the host, model, provider or content — that is what makes the overrides transient by
     * construction rather than by cleanup.
     *
     * @param contentId the content object owning the registration; must not be {@code null} or blank
     * @param contentGeneration that content's incarnation counter; must be positive
     * @param modelId the model the override applies to; must not be {@code null} or blank
     * @param modelGeneration that model's incarnation counter; must be positive
     * @param hostGeneration the host UI incarnation counter; must be positive
     * @param providerGeneration the appearance provider incarnation counter; must be positive
     */
    public record Scope(
            String contentId,
            long contentGeneration,
            String modelId,
            long modelGeneration,
            long hostGeneration,
            long providerGeneration) {
        /**
         * Creates a new {@code Scope} instance.
         *
         * @param contentId the content id
         * @param contentGeneration the content generation
         * @param modelId the model id
         * @param modelGeneration the model generation
         * @param hostGeneration the host generation
         * @param providerGeneration the provider generation
         */
        public Scope {
            contentId = Requirements.text(contentId, "contentId");
            modelId = Requirements.text(modelId, "modelId");
            requireGeneration(contentGeneration, "contentGeneration");
            requireGeneration(modelGeneration, "modelGeneration");
            requireGeneration(hostGeneration, "hostGeneration");
            requireGeneration(providerGeneration, "providerGeneration");
        }
    }

    /** Sentinel generation no scope can carry, so the empty snapshot never matches a live scope. */
    private static final long NO_ACTIVE_GENERATION = Long.MIN_VALUE;

    private final Object monitor = new Object();
    private final Map<Key, Stored> overrides = new HashMap<>();
    private final Map<ObjectKey, Map<Key, Stored>> overridesByObject = new HashMap<>();
    private final ReferenceQueue<Component> staleParameterLabels = new ReferenceQueue<>();
    private final Map<WeakComponentKey, StoredParameterControlBinding> parameterControls = new LinkedHashMap<>();
    private Scope currentScope;
    private long hostGeneration;
    private final List<ChangeListenerBinding> changeListeners = new ArrayList<>();
    private final AtomicInteger changeListenerCount = new AtomicInteger();
    private volatile RuntimeEventBroker eventBroker = RuntimeEventBroker.synchronousOnly();
    private volatile java.util.function.BiFunction<
                    dev.turboism.sdk.ui.resource.UiIconRef, Boolean, Optional<javax.swing.Icon>>
            nativeIcons = (ref, disabled) -> Optional.empty();
    private volatile java.util.function.Supplier<Iterable<?>> parameterRowSource = java.util.List::of;
    private final AtomicBoolean changeNotificationPending = new AtomicBoolean();
    private long sequence;
    private Registration projectFileSubscription;
    private volatile boolean closed;

    /**
     * Event-maintained snapshot of which palettes the current scope can still resolve, published under
     * {@link #monitor} by every state change and read without the lock by renderers.
     */
    private volatile ActivePalettes activePalettes = ActivePalettes.NONE;

    private volatile java.util.function.BiFunction<Object, Boolean, ParameterEditorControls> parameterEditors =
            (row, secondary) -> null;

    /**
     * Attaches to the session event broker so closed documents release their palette appearance
     * overrides synchronously.
     *
     * @param broker session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        Objects.requireNonNull(broker, "broker");
        final PluginEventOwnerKey owner = broker.pluginOwner("turboism.runtime.palette-appearance");
        final Registration previous;
        synchronized (monitor) {
            if (closed) return;
            eventBroker = broker;
            for (final ChangeListenerBinding binding : changeListeners) {
                binding.rebindLocked(broker);
            }
            previous = projectFileSubscription;
            projectFileSubscription = broker.subscribeInternal(
                    owner, ProjectFileLifecycleEvent.After.class, EventPriority.HIGHEST, this::onProjectFileAfter);
        }
        if (previous != null) {
            previous.close();
        }
    }

    private void onProjectFileAfter(final ProjectFileLifecycleEvent.After event) {
        final ProjectFileOperationResult result = event.result();
        if (!result.succeeded() || result.request().operation() != ProjectFileOperationType.CLOSE) {
            return;
        }
        result.content().ifPresent(content -> removeContent(content.contentId()));
    }

    /**
     * Installs the exact verified editor source for the current host session.
     *
     * @param source the source
     */
    public void bindParameterEditorSource(
            final java.util.function.BiFunction<Object, Boolean, ParameterEditorControls> source) {
        parameterEditors = java.util.Objects.requireNonNull(source, "source");
    }

    /** Revokes native editor access on disconnect. */
    public void clearParameterEditorSource() {
        parameterEditors = (row, secondary) -> null;
    }

    ParameterEditorControls parameterEditors(final Object row, final boolean secondary) {
        return parameterEditors.apply(row, secondary);
    }

    /**
     * Supplies rows created before the appearance hook was installed, using the verified host plan.
     *
     * @param source the source
     */
    public void bindParameterRowSource(final java.util.function.Supplier<Iterable<?>> source) {
        parameterRowSource = Objects.requireNonNull(source, "source");
    }

    /** Revokes the native row source before its host connection is released. */
    public void clearParameterRowSource() {
        parameterRowSource = java.util.List::of;
        clearParameterEditorSource();
    }

    void replayParameterRows() {
        NativeParameterAppearanceBridge.replayExistingRows(parameterRowSource.get());
    }

    /**
     * Binds native icon resolution to the current verified host connection.
     *
     * @param resolver the resolver
     */
    public void bindNativeIconResolver(
            final java.util.function.BiFunction<
                            dev.turboism.sdk.ui.resource.UiIconRef, Boolean, Optional<javax.swing.Icon>>
                    resolver) {
        nativeIcons = Objects.requireNonNull(resolver, "resolver");
    }

    /** Clears any native handles when the host disconnects. */
    public void clearNativeIconResolver() {
        nativeIcons = (ref, disabled) -> Optional.empty();
    }

    Optional<javax.swing.Icon> resolveIcon(final dev.turboism.sdk.ui.resource.UiIconRef ref, final boolean disabled) {
        return nativeIcons.apply(ref, disabled);
    }

    /**
     * Returns the active leading row action for the supplied host generation and palette item.
     *
     * @param generation the generation
     * @param palette the palette
     * @param objectId the object id
     * @return the resolved leading action
     */
    public Optional<dev.turboism.sdk.ui.appearance.PaletteRowAction> resolveLeadingAction(
            final long generation, final Palette palette, final String objectId) {
        if (!activePalettes.contains(generation, palette)) return Optional.empty();
        synchronized (monitor) {
            if (closed || currentScope == null || currentScope.hostGeneration() != generation) return Optional.empty();
            final Object action = latest(currentScope, palette, objectId, Property.LEADING_ACTION);
            return action instanceof dev.turboism.sdk.ui.appearance.PaletteRowAction rowAction
                    ? Optional.of(rowAction)
                    : Optional.empty();
        }
    }

    private void scheduleChangeNotification() {
        if (changeListenerCount.get() == 0) return;
        if (!changeNotificationPending.compareAndSet(false, true)) return;
        EdtDispatch.postDeferred("palette-appearance-coordinator", () -> {
            changeNotificationPending.set(false);
            if (!closed) notifyChange();
        });
    }

    /**
     * Reconciles the active scope. Scope switches only change which scope is readable;
     * registrations remain owned by their original content until their registration, plugin,
     * or explicit invalidation closes them.
     *
     * @param scope the scope
     */
    public void reconcile(final Scope scope) {
        Objects.requireNonNull(scope, "scope");
        boolean changed = false;
        synchronized (monitor) {
            requireOpen();
            if (!scope.equals(currentScope)) {
                currentScope = scope;
                changed = true;
            }
            refreshActivePalettesLocked();
        }
        if (changed) notifyChange();
    }

    Registration onChange(final Runnable listener) {
        final Runnable value = Objects.requireNonNull(listener, "listener");
        final ChangeListenerBinding binding = new ChangeListenerBinding(this, value);
        synchronized (monitor) {
            requireOpen();
            binding.rebindLocked(eventBroker);
            changeListeners.add(binding);
            changeListenerCount.incrementAndGet();
        }
        // Registration, not AutoCloseable: listener removal cannot fail, so owners can close the
        // subscription during teardown without a checked-exception wrapper.
        return () -> {
            synchronized (monitor) {
                if (changeListeners.remove(binding)) {
                    binding.closeLocked();
                    changeListenerCount.decrementAndGet();
                }
            }
        };
    }

    /**
     * Adopts a new host UI generation, discarding the parameter-control bindings that belonged to the
     * previous one.
     *
     * <p>Stored overrides are not cleared — they simply stop resolving, because resolution compares
     * the host generation exactly. Listeners are notified only when the generation actually changes,
     * and notification happens outside the lock.
     *
     * @param generation the new host generation; must be positive
     * @throws IllegalArgumentException if {@code generation} is not positive
     * @throws IllegalStateException if this coordinator has been closed
     */
    public void replaceHostGeneration(final long generation) {
        requireGeneration(generation, "generation");
        boolean changed;
        synchronized (monitor) {
            requireOpen();
            changed = hostGeneration != generation;
            if (changed) clearParameterControlsLocked();
            hostGeneration = generation;
            refreshActivePalettesLocked();
        }
        if (changed) notifyChange();
    }

    /**
     * @return the host UI generation overrides currently resolve against; {@code 0} before any
     *     generation was adopted and after {@link #invalidate()}, a value no override can match
     */
    public long hostGeneration() {
        synchronized (monitor) {
            return hostGeneration;
        }
    }

    void bindParameterControl(final boolean folder, final String id, final Component label) {
        final String value = Objects.requireNonNull(id, "id");
        final Component component = Objects.requireNonNull(label, "label");
        synchronized (monitor) {
            if (closed) return;
            expungeStaleParameterControlsLocked();
            final WeakComponentKey key = new WeakComponentKey(component, staleParameterLabels);
            parameterControls.remove(key);
            parameterControls.put(key, new StoredParameterControlBinding(folder, value, key));
        }
    }

    void unbindParameterControl(final Component label) {
        synchronized (monitor) {
            if (closed) return;
            expungeStaleParameterControlsLocked();
            if (label != null) {
                parameterControls.remove(new WeakComponentKey(label, null));
            }
        }
    }

    /**
     * Exact native parameter/folder IDs paired with their live Swing labels.
     *
     * @return the parameter control bindings
     */
    public List<ParameterControlBinding> parameterControlBindings() {
        synchronized (monitor) {
            if (closed) return List.of();
            expungeStaleParameterControlsLocked();
            final List<ParameterControlBinding> live = new ArrayList<>(parameterControls.size());
            final java.util.Iterator<StoredParameterControlBinding> iterator =
                    parameterControls.values().iterator();
            while (iterator.hasNext()) {
                final StoredParameterControlBinding binding = iterator.next();
                final Component label = binding.label().get();
                if (label == null) {
                    iterator.remove();
                } else {
                    live.add(new ParameterControlBinding(binding.folder(), binding.id(), label));
                }
            }
            return List.copyOf(live);
        }
    }

    private void expungeStaleParameterControlsLocked() {
        WeakComponentKey stale;
        while ((stale = (WeakComponentKey) staleParameterLabels.poll()) != null) {
            parameterControls.remove(stale);
        }
    }

    private void clearParameterControlsLocked() {
        parameterControls.clear();
        while (staleParameterLabels.poll() != null) {
            // Drain queued references after clearing the map.
        }
    }

    /**
     * Drops everything transient — the host generation, every stored override, every parameter-control
     * binding, and the active scope — and notifies listeners so styled components are restored.
     *
     * <p>Used when the host UI can no longer be trusted to correspond to what was registered. Unlike
     * {@code close()}, the coordinator stays usable afterwards. Silently does nothing once closed, and
     * notifies only if something was actually discarded.
     */
    public void invalidate() {
        boolean changed;
        synchronized (monitor) {
            if (closed) return;
            changed =
                    hostGeneration != 0 || currentScope != null || !overrides.isEmpty() || !parameterControls.isEmpty();
            hostGeneration = 0;
            clearParameterRowSource();
            overrides.clear();
            overridesByObject.clear();
            clearParameterControlsLocked();
            currentScope = null;
            refreshActivePalettesLocked();
        }
        if (changed) notifyChange();
    }

    /** Hides the current scope without discarding content-owned registrations. */
    public void deactivate() {
        boolean changed;
        synchronized (monitor) {
            if (closed) return;
            changed = currentScope != null;
            currentScope = null;
            refreshActivePalettesLocked();
        }
        if (changed) notifyChange();
    }

    /**
     * Removes every transient override owned by one successfully closed content object.
     *
     * @param contentId the content id
     */
    public void removeContent(final String contentId) {
        final String id = Requirements.text(contentId, "contentId");
        boolean changed;
        synchronized (monitor) {
            if (closed) return;
            changed = removeOverridesMatchingLocked(key -> key.contentId().equals(id));
            refreshActivePalettesLocked();
        }
        if (changed) notifyChange();
    }

    /**
     * Registers one scoped appearance override and returns its revocation handle.
     *
     * @param pluginId the plugin id
     * @param pluginGeneration the plugin generation
     * @param scope the scope
     * @param palette the palette
     * @param objectId the object id
     * @param property the property
     * @param value the value
     * @return the register
     */
    public Registration register(
            final String pluginId,
            final long pluginGeneration,
            final Scope scope,
            final Palette palette,
            final String objectId,
            final Property property,
            final Object value) {
        final String owner = Requirements.text(pluginId, "pluginId");
        requireGeneration(pluginGeneration, "pluginGeneration");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(palette, "palette");
        final String id = Requirements.text(objectId, "objectId");
        Objects.requireNonNull(property, "property");
        final Object checkedValue = checkValue(property, value);
        final Key key = new Key(owner, pluginGeneration, scope.contentId(), scope.modelId(), palette, id, property);
        final Object token = new Object();
        synchronized (monitor) {
            requireOpen();
            requireCurrent(scope);
            final Stored stored = new Stored(token, checkedValue, ++sequence);
            overrides.put(key, stored);
            overridesByObject
                    .computeIfAbsent(key.objectKey(), ignored -> new HashMap<>())
                    .put(key, stored);
            refreshActivePalettesLocked();
        }
        scheduleChangeNotification();
        final AtomicBoolean closedRegistration = new AtomicBoolean();
        return () -> {
            if (closedRegistration.compareAndSet(false, true)) {
                remove(key, token);
            }
        };
    }

    /**
     * Computes the merged appearance state for one object within the current scope.
     *
     * @param scope the scope
     * @param palette the palette
     * @param objectId the object id
     * @return the resolve
     */
    public PaletteEntryState resolve(final Scope scope, final Palette palette, final String objectId) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(palette, "palette");
        final String id = Requirements.text(objectId, "objectId");
        synchronized (monitor) {
            requireOpen();
            requireCurrent(scope);
            return resolveObjectStateLocked(scope, palette, id);
        }
    }
    /** Resolves the current host scope without exposing a stale-scope exception to renderers. */
    Optional<PaletteEntryState> resolveCurrent(
            final long hostGeneration, final Palette palette, final String objectId) {
        Objects.requireNonNull(palette, "palette");
        final String id = Requirements.text(objectId, "objectId");
        if (!activePalettes.contains(hostGeneration, palette)) {
            return Optional.empty();
        }
        synchronized (monitor) {
            if (closed || currentScope == null || currentScope.hostGeneration() != hostGeneration) {
                return Optional.empty();
            }
            final PaletteEntryState state = resolveObjectStateLocked(currentScope, palette, id);
            return state.equals(PaletteEntryState.empty()) ? Optional.empty() : Optional.of(state);
        }
    }

    /**
     * Reports whether {@code hostGeneration} and {@code palette} currently carry at least one
     * registered override, without taking the coordinator lock or allocating a lookup key.
     *
     * <p>Event-maintained rather than recomputed: the answer is republished inside {@link #monitor} by
     * every registration, removal, scope change, invalidation and close, so a renderer can skip
     * resolution — and its bridge can skip the host reflection that produces an object id — whenever
     * nothing is registered for its palette. A {@code false} answer can only lag a concurrent
     * registration that has not yet scheduled its own change notification and repaint.</p>
     *
     * @param hostGeneration the host generation the caller is rendering for
     * @param palette the palette surface the caller would resolve against
     * @return {@code true} when a resolution for that generation and palette can be non-empty
     */
    boolean hasActiveOverrides(final long hostGeneration, final Palette palette) {
        return activePalettes.contains(hostGeneration, palette);
    }

    /**
     * Removes all appearance overrides registered by one plugin generation.
     *
     * @param pluginId the plugin id
     * @param pluginGeneration the plugin generation
     */
    public void removePlugin(final String pluginId, final long pluginGeneration) {
        final String owner = Requirements.text(pluginId, "pluginId");
        requireGeneration(pluginGeneration, "pluginGeneration");
        boolean changed;
        synchronized (monitor) {
            if (closed) return;
            changed = removeOverridesMatchingLocked(
                    key -> key.pluginId().equals(owner) && key.pluginGeneration() == pluginGeneration);
            refreshActivePalettesLocked();
        }
        if (changed) notifyChange();
    }

    Scope currentScope() {
        synchronized (monitor) {
            return currentScope;
        }
    }

    /**
     * Returns the number of active appearance override entries held by this coordinator.
     *
     * @return the size
     */
    public int size() {
        synchronized (monitor) {
            return overrides.size();
        }
    }

    @Override
    public void close() {
        boolean changed;
        final Registration subscription;
        synchronized (monitor) {
            if (closed) return;
            changed =
                    hostGeneration != 0 || currentScope != null || !overrides.isEmpty() || !parameterControls.isEmpty();
            closed = true;
            subscription = projectFileSubscription;
            projectFileSubscription = null;
            hostGeneration = 0;
            clearParameterRowSource();
            overrides.clear();
            overridesByObject.clear();
            clearParameterControlsLocked();
            currentScope = null;
            refreshActivePalettesLocked();
        }
        if (subscription != null) {
            subscription.close();
        }
        changeNotificationPending.set(false);
        if (changed) notifyChange();
        synchronized (monitor) {
            for (final ChangeListenerBinding binding : changeListeners) {
                binding.closeLocked();
            }
            changeListeners.clear();
            changeListenerCount.set(0);
        }
    }

    private void remove(final Key key, final Object token) {
        boolean changed = false;
        synchronized (monitor) {
            final Stored stored = overrides.get(key);
            if (stored != null && stored.token() == token) {
                overrides.remove(key);
                removeFromObjectIndexLocked(key);
                refreshActivePalettesLocked();
                changed = true;
            }
        }
        if (changed) scheduleChangeNotification();
    }

    private void notifyChange() {
        eventBroker.publishRuntimeSync(new AppearanceChangedEvent(this));
    }

    private record AppearanceChangedEvent(PaletteAppearanceCoordinator source)
            implements dev.turboism.sdk.event.EventBus.TurboismEvent {}

    private static final class ChangeListenerBinding {
        private static final String OWNER_ID = "turboism.runtime.palette-appearance-coordinator";
        private final PaletteAppearanceCoordinator source;
        private final Runnable listener;
        private Registration registration;

        private ChangeListenerBinding(final PaletteAppearanceCoordinator source, final Runnable listener) {
            this.source = source;
            this.listener = listener;
        }

        void rebindLocked(final RuntimeEventBroker broker) {
            closeLocked();
            registration = broker.subscribeInternal(
                    broker.pluginOwner(OWNER_ID),
                    AppearanceChangedEvent.class,
                    dev.turboism.sdk.event.EventPriority.NORMAL,
                    event -> {
                        if (event.source() == source) {
                            listener.run();
                        }
                    });
        }

        void closeLocked() {
            final Registration current = registration;
            registration = null;
            if (current != null) {
                current.close();
            }
        }
    }

    /**
     * Republishes {@link #activePalettes} from inside {@link #monitor}.
     *
     * <p>Called on every registration, removal, scope change, invalidation and close so renderers never
     * recompute it. Empty buckets are dropped from {@link #overridesByObject}, so iterating its keys is
     * exactly "which objects still carry overrides"; the zero-override short-circuit keeps the common
     * idle case from walking anything at all.
     */
    private void refreshActivePalettesLocked() {
        if (closed || currentScope == null || overridesByObject.isEmpty()) {
            activePalettes = ActivePalettes.NONE;
            return;
        }
        int palettes = 0;
        for (final ObjectKey object : overridesByObject.keySet()) {
            if (object.contentId().equals(currentScope.contentId())
                    && object.modelId().equals(currentScope.modelId())) {
                palettes |= ActivePalettes.bit(object.palette());
            }
        }
        activePalettes = new ActivePalettes(currentScope.hostGeneration(), palettes);
    }

    private PaletteEntryState resolveObjectStateLocked(
            final Scope scope, final Palette palette, final String objectId) {
        final Map<Key, Stored> entries =
                overridesByObject.get(new ObjectKey(scope.contentId(), scope.modelId(), palette, objectId));
        if (entries == null || entries.isEmpty()) {
            return PaletteEntryState.empty();
        }
        Stored fontSize = null;
        Stored bold = null;
        Stored italic = null;
        Stored textColor = null;
        Stored backgroundColor = null;
        for (Map.Entry<Key, Stored> entry : entries.entrySet()) {
            final Stored candidate = entry.getValue();
            switch (entry.getKey().property()) {
                case FONT_SIZE -> {
                    if (fontSize == null || candidate.sequence() > fontSize.sequence()) fontSize = candidate;
                }
                case BOLD -> {
                    if (bold == null || candidate.sequence() > bold.sequence()) bold = candidate;
                }
                case ITALIC -> {
                    if (italic == null || candidate.sequence() > italic.sequence()) italic = candidate;
                }
                case TEXT_COLOR -> {
                    if (textColor == null || candidate.sequence() > textColor.sequence()) textColor = candidate;
                }
                case BACKGROUND_COLOR -> {
                    if (backgroundColor == null || candidate.sequence() > backgroundColor.sequence()) {
                        backgroundColor = candidate;
                    }
                }
                case LEADING_ACTION -> {}
            }
        }
        return new PaletteEntryState(
                fontSize != null && fontSize.value() instanceof Float v ? Optional.of(v) : Optional.empty(),
                bold != null && bold.value() instanceof Boolean v ? Optional.of(v) : Optional.empty(),
                italic != null && italic.value() instanceof Boolean v ? Optional.of(v) : Optional.empty(),
                textColor != null && textColor.value() instanceof UiColor v ? Optional.of(v) : Optional.empty(),
                backgroundColor != null && backgroundColor.value() instanceof UiColor v
                        ? Optional.of(v)
                        : Optional.empty());
    }

    private Object latest(final Scope scope, final Palette palette, final String objectId, final Property property) {
        final Map<Key, Stored> entries =
                overridesByObject.get(new ObjectKey(scope.contentId(), scope.modelId(), palette, objectId));
        if (entries == null || entries.isEmpty()) {
            return null;
        }
        Stored latest = null;
        for (Map.Entry<Key, Stored> entry : entries.entrySet()) {
            if (entry.getKey().property() == property
                    && (latest == null || entry.getValue().sequence() > latest.sequence())) {
                latest = entry.getValue();
            }
        }
        return latest == null ? null : latest.value();
    }

    private boolean removeOverridesMatchingLocked(final java.util.function.Predicate<Key> predicate) {
        boolean changed = false;
        final java.util.Iterator<Key> iterator = overrides.keySet().iterator();
        while (iterator.hasNext()) {
            final Key key = iterator.next();
            if (predicate.test(key)) {
                iterator.remove();
                removeFromObjectIndexLocked(key);
                changed = true;
            }
        }
        return changed;
    }

    private void removeFromObjectIndexLocked(final Key key) {
        final ObjectKey objectKey = key.objectKey();
        final Map<Key, Stored> bucket = overridesByObject.get(objectKey);
        if (bucket != null) {
            bucket.remove(key);
            if (bucket.isEmpty()) {
                overridesByObject.remove(objectKey);
            }
        }
    }

    private void requireCurrent(final Scope scope) {
        if (!scope.equals(currentScope)) {
            throw new IllegalStateException("Model appearance scope is stale.");
        }
    }

    private void requireOpen() {
        if (closed) throw new IllegalStateException("Model appearance coordinator is closed.");
    }

    private static Object checkValue(final Property property, final Object value) {
        Objects.requireNonNull(value, "value");
        return switch (property) {
            case FONT_SIZE -> {
                if (!(value instanceof Float size) || !Float.isFinite(size) || size < 6.0F || size > 96.0F) {
                    throw new IllegalArgumentException("font size must be between 6 and 96 points");
                }
                yield size;
            }
            case BOLD, ITALIC -> {
                if (!(value instanceof Boolean)) throw new IllegalArgumentException("style flag must be Boolean");
                yield value;
            }
            case LEADING_ACTION -> {
                if (!(value instanceof dev.turboism.sdk.ui.appearance.PaletteRowAction)) {
                    throw new IllegalArgumentException("leading action must be PaletteRowAction");
                }
                yield value;
            }
            case TEXT_COLOR, BACKGROUND_COLOR -> {
                if (!(value instanceof UiColor)) throw new IllegalArgumentException("color must be UiColor");
                yield value;
            }
        };
    }

    private static void requireGeneration(final long value, final String name) {
        if (value < 0) throw new IllegalArgumentException(name + " must not be negative");
    }

    private record ObjectKey(String contentId, String modelId, Palette palette, String objectId) {}

    /**
     * The palettes the current scope can still resolve, and the host generation they resolve under.
     *
     * <p>One immutable value behind one {@code volatile} field, so a lock-free reader never observes a
     * generation from one scope with a palette mask from another.</p>
     */
    private record ActivePalettes(long hostGeneration, int palettes) {

        /** No scope, no overrides, or a closed coordinator: nothing can resolve. */
        static final ActivePalettes NONE = new ActivePalettes(NO_ACTIVE_GENERATION, 0);

        static int bit(final Palette palette) {
            return 1 << palette.ordinal();
        }

        boolean contains(final long generation, final Palette palette) {
            return palette != null && generation == hostGeneration && (palettes & bit(palette)) != 0;
        }
    }

    private record Key(
            String pluginId,
            long pluginGeneration,
            String contentId,
            String modelId,
            Palette palette,
            String objectId,
            Property property) {
        ObjectKey objectKey() {
            return new ObjectKey(contentId, modelId, palette, objectId);
        }
    }

    private static final class WeakComponentKey extends WeakReference<Component> {
        private final int identityHash;

        WeakComponentKey(final Component referent, final ReferenceQueue<Component> queue) {
            super(referent, queue);
            this.identityHash = System.identityHashCode(referent);
        }

        @Override
        public int hashCode() {
            return identityHash;
        }

        @Override
        public boolean equals(final Object obj) {
            if (this == obj) return true;
            if (!(obj instanceof WeakComponentKey other)) return false;
            final Component self = get();
            return self != null && self == other.get();
        }
    }

    private record Stored(Object token, Object value, long sequence) {}

    /**
     * One live pairing of a host parameter or folder id with the Swing label currently displaying it.
     *
     * <p>Handed out as a strong reference by {@code parameterControlBindings()}, which only reports
     * bindings whose label is still reachable — internally the coordinator holds labels weakly, so a
     * binding never keeps a discarded host widget alive.
     *
     * @param folder {@code true} when the id names a parameter folder rather than a single parameter
     * @param id the host parameter or folder id; must not be {@code null}
     * @param label the live Swing label rendering that id; must not be {@code null}
     */
    public record ParameterControlBinding(boolean folder, String id, Component label) {
        /**
         * Creates a new {@code ParameterControlBinding} instance.
         *
         * @param folder whether folder is enabled
         * @param id the id
         * @param label the label
         */
        public ParameterControlBinding {
            id = Objects.requireNonNull(id, "id");
            label = Objects.requireNonNull(label, "label");
        }
    }

    private record StoredParameterControlBinding(boolean folder, String id, WeakReference<Component> label) {}
}
