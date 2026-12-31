package dev.turboism.ui.overlay;

import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.core.reflect.HostKotlinInterop;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.selector.ModelingSelectionSelectorContract;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import dev.turboism.mapping.verification.UiBoundingBoxOverlayAliases;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorSelectionReadSelectorContract;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.BoundingBoxOverlayButton;
import dev.turboism.ui.toolbar.EditorUiPluginResourceRegistry;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.net.URL;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import javax.imageio.ImageIO;

/**
 * Exact-host operations for red-box overlay buttons; invoked only through the verified
 * call-site augmentation's JDK callback.
 *
 * <p>The native {@code buttons} list is never mutated, replaced or wrapped. Custom buttons
 * are created once through the verified native {@code createButton} selector, cached in
 * stable contribution order, reused across contribution snapshots by button identity, and
 * set up by the host's own {@code update$setupButton} helper invoked from transformed
 * bytecode at the third native call site.</p>
 */
public final class VerifiedBoundingBoxOverlayButtonHostOperations implements BoundingBoxOverlayButtonHostOperations {
    private static final EditorCallSiteScope<GeneratedBoundingBoxOverlayCallSites> CALL_SITE_SCOPE =
            new EditorCallSiteScope<>(
                    GeneratedBoundingBoxOverlayCallSites::bind,
                    GeneratedBoundingBoxOverlayCallSites::isClosed,
                    GeneratedBoundingBoxOverlayCallSites::close);

    private static final int MAX_CUSTOM_BUTTONS = 8;
    /**
     * Bound on cached per-overlay entries: overlays are per-view host objects (expected count
     * ~1); this cap keeps the table bounded under pathological overlay churn. The eldest
     * inserted key is evicted first and its buttons are detached through its last observed
     * scene; a live evicted overlay simply rebuilds its buttons on its next update.
     */
    private static final int MAX_CACHED_OVERLAYS = 16;

    private static final Object[] EMPTY_BUTTONS = new Object[0];

    private static final System.Logger POSITION_LOG =
            System.getLogger(VerifiedBoundingBoxOverlayButtonHostOperations.class.getName());
    private static final String POSITION_LOG_PROPERTY = "turboism.validation.boundingBoxOverlay.buttonPositions";
    private static final long POSITION_LOG_INTERVAL_NANOS = 2_000_000_000L;

    private static final String WARP_SOURCE_CLASS = "cubism.editor-model.warp-source.class";
    private static final String ART_MESH_SOURCE_CLASS = "cubism.editor-model.art-mesh-source.class";
    private static final String ROTATION_SOURCE_CLASS = "cubism.editor-model.rotation-source.class";
    private static final Set<String> SELECTION_KIND_ALIASES = Set.of(
            ModelingSelectionSelectorContract.APP,
            ModelingSelectionSelectorContract.DOCUMENT,
            ModelingSelectionSelectorContract.DOCUMENT_CLASS,
            ModelingSelectionSelectorContract.CURRENT_MODE,
            ModelingSelectionSelectorContract.MAIN_MODE_CLASS,
            ModelingSelectionSelectorContract.MAIN_SELECTOR,
            ModelingSelectionSelectorContract.SELECTED_OBJECTS,
            WARP_SOURCE_CLASS,
            ART_MESH_SOURCE_CLASS,
            ROTATION_SOURCE_CLASS);

    private final VerifiedMemberResolver resolver;
    private final EditorUiPluginResourceRegistry resources;
    private final Supplier<Optional<Set<BoundingBoxOverlayButton.TargetKind>>> selectionKindsReader;
    private final Map<Object, CachedButtons> buttonsByOverlay = new IdentityHashMap<>();
    /** FIFO of live {@link #buttonsByOverlay} keys; guarded by the same monitor. */
    private final Deque<Object> overlayOrder = new ArrayDeque<>();

    private volatile List<BoundingBoxOverlayButtonDescriptor> descriptors = List.of();
    private volatile long lastPositionLogNanos;

    /**
     * Creates a new {@code VerifiedBoundingBoxOverlayButtonHostOperations} instance.
     *
     * @param resolver the resolver
     * @param resources the resources
     */
    public VerifiedBoundingBoxOverlayButtonHostOperations(
            final VerifiedMemberResolver resolver, final EditorUiPluginResourceRegistry resources) {
        this(resolver, resources, (VerifiedMemberResolver) null);
    }

    /**
     * Creates a new {@code VerifiedBoundingBoxOverlayButtonHostOperations} instance.
     *
     * @param resolver the resolver
     * @param resources the resources
     * @param editorModelResolver the editor model resolver
     */
    public VerifiedBoundingBoxOverlayButtonHostOperations(
            final VerifiedMemberResolver resolver,
            final EditorUiPluginResourceRegistry resources,
            final VerifiedMemberResolver editorModelResolver) {
        this(resolver, resources, () -> readSelectionKinds(editorModelResolver));
    }

    VerifiedBoundingBoxOverlayButtonHostOperations(
            final VerifiedMemberResolver resolver,
            final EditorUiPluginResourceRegistry resources,
            final Supplier<Optional<Set<BoundingBoxOverlayButton.TargetKind>>> selectionKindsReader) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.resources = Objects.requireNonNull(resources, "resources");
        this.selectionKindsReader = Objects.requireNonNull(selectionKindsReader, "selectionKindsReader");
    }

    @Override
    public Registration install(final List<BoundingBoxOverlayButtonDescriptor> descriptors) {
        final List<BoundingBoxOverlayButtonDescriptor> requested = List.copyOf(descriptors);
        if (requested.size() > MAX_CUSTOM_BUTTONS) {
            throw new IllegalArgumentException(
                    "bounding-box overlay button contributions exceed the hard limit of " + MAX_CUSTOM_BUTTONS);
        }
        final Registration bridge = NativeBoundingBoxOverlayButtonBridge.install(this::customButtonEntities);
        this.descriptors = requested;
        return () -> {
            // 1. Mark callbacks inert first: the augmentation then receives no buttons and
            //    stale listeners stop invoking removed plugin callbacks.
            this.descriptors = List.of();
            // 2. Disable and detach every custom entity, clearing side-table references even
            //    when individual operations fail; every failure is aggregated.
            final Throwable cleanupFailure = cleanupCustomEntities();
            // 3. Identity-remove the callback properties and clear the bridge handler.
            //    (The transformer removal and original-byte restoration are owned by the
            //    bootstrap hook registration, which closes before runtime/contribution
            //    close during full shutdown.)
            Throwable failure = cleanupFailure;
            try {
                bridge.close();
            } catch (RuntimeException | Error bridgeFailure) {
                // @containment-exempt: bridge close failure merged with fatal prioritized before rethrow
                failure = append(failure, bridgeFailure);
            }
            if (failure != null) {
                throw FatalErrors.propagate(failure);
            }
        };
    }

    @Override
    public Registration reconcile(
            final List<BoundingBoxOverlayButtonDescriptor> descriptors, final Registration existing) {
        final List<BoundingBoxOverlayButtonDescriptor> requested = List.copyOf(descriptors);
        if (requested.size() > MAX_CUSTOM_BUTTONS) {
            throw new IllegalArgumentException(
                    "bounding-box overlay button contributions exceed the hard limit of " + MAX_CUSTOM_BUTTONS);
        }
        Objects.requireNonNull(existing, "existing");
        // Retain the live native registration and bridge; the next update callback rebuilds
        // the per-overlay cache and reuses unchanged button identities. Removed
        // contributions become click-inert immediately: their existing listener checks the
        // current snapshot by identity and no longer invokes the plugin callback. Scene
        // entities are never mutated from this arbitrary plugin/reconcile thread; physical
        // disable/detach remains on the next native callback/host-thread path.
        this.descriptors = requested;
        return existing;
    }

    /**
     * JDK-callback entry point called from transformed host bytecode on the visible update
     * path. Returns the cached {@code Object[]} of current native custom button entities in
     * stable contribution order; never allocates a new array per update.
     *
     * @param overlay the overlay
     * @param sceneGraph the scene graph
     * @return the custom button entities
     */
    public Object[] customButtonEntities(final Object overlay, final Object sceneGraph) {
        final List<BoundingBoxOverlayButtonDescriptor> current = descriptors;
        if (current.isEmpty()) {
            // Cleanup of every cached entity with the side table cleared; an aggregated
            // failure is observable once through the augmentation's fail-open diagnostic
            // channel instead of being silently swallowed.
            final Throwable cleanupFailure = cleanupCustomEntities();
            if (cleanupFailure != null) {
                throw FatalErrors.propagate(cleanupFailure);
            }
            return EMPTY_BUTTONS;
        }
        final List<BoundingBoxOverlayButtonDescriptor> visible = visibleDescriptors(current);
        final CachedButtons cached;
        final List<CachedButtons> evicted = new ArrayList<>();
        synchronized (buttonsByOverlay) {
            final CachedButtons existing = buttonsByOverlay.get(overlay);
            if (existing != null && existing.snapshot == current && sameDescriptors(existing.visible, visible)) {
                cached = existing;
            } else {
                cached = rebuild(existing, overlay, current, visible, sceneGraph);
                if (existing == null) {
                    overlayOrder.addLast(overlay);
                }
                buttonsByOverlay.put(overlay, cached);
            }
            cached.scene = sceneGraph;
            while (overlayOrder.size() > MAX_CACHED_OVERLAYS) {
                final CachedButtons eldest = buttonsByOverlay.remove(overlayOrder.pollFirst());
                if (eldest != null) {
                    evicted.add(eldest);
                }
            }
        }
        // Evicted overlays lose their side-table entry; their buttons are detached through the
        // last scene each entry observed so nothing lingers in a live host scene.
        Throwable evictFailure = null;
        for (final CachedButtons entry : evicted) {
            for (final Object button : entry.buttons) {
                evictFailure = append(evictFailure, detachButton(button, entry.scene));
            }
        }
        if (evictFailure != null) {
            throw FatalErrors.propagate(evictFailure);
        }
        // The native update$setupButton helper is the sole enabler/setup/positioning path;
        // no proactive setEnabled(true) is emitted here. setEnabled(false) is reserved for
        // detach/cleanup below.
        logButtonPositionsThrottled(cached);
        return cached.array;
    }

    /**
     * Best-effort diagnostic marker: publishes each contributed button's live bounds so
     * host validation can aim a real {@code Robot} click at the GL-rendered button.
     * Enabled only with {@code -Dturboism.validation.boundingBoxOverlay.buttonPositions=true};
     * normal host updates must not publish validation markers to the native log.
     * Deliberately uses plain reflection instead of verified selectors: the path is
     * observation-only, runs on the host update thread, throttles itself, and any
     * reflective failure degrades to an {@code unavailable} marker, never to a write or
     * a functional change.
     */
    private void logButtonPositionsThrottled(final CachedButtons cached) {
        try {
            if (!Boolean.getBoolean(POSITION_LOG_PROPERTY)) {
                return;
            }
            final long now = System.nanoTime();
            if (now - lastPositionLogNanos < POSITION_LOG_INTERVAL_NANOS) {
                return;
            }
            lastPositionLogNanos = now;
            for (int i = 0; i < cached.buttons.size(); i++) {
                final String pluginId =
                        i < cached.visible.size() ? cached.visible.get(i).pluginId() : "unknown";
                POSITION_LOG.log(
                        System.Logger.Level.INFO,
                        "BBOX_OVERLAY_BUTTON_RECT plugin=" + pluginId + " index=" + i + " "
                                + buttonBounds(cached.buttons.get(i)));
            }
        } catch (RuntimeException | LinkageError ignored) {
            // Observation-only diagnostic: never let a marker failure reach the
            // host update path that mounts the real buttons.
        }
    }

    private static final String BOUNDS_TABLE = "bounding-box-overlay-button-bounds";
    private static final MethodType OBJECT_GETTER = MethodType.methodType(Object.class, Object.class);
    private static final MethodType FLOAT_GETTER = MethodType.methodType(float.class, Object.class);
    private static final ReflectCaches.PerClassCache<BoundsHandles> BOUNDS_HANDLES =
            ReflectCaches.perClass(BoundsHandles::bind);

    private static String buttonBounds(final Object entity) {
        final String rect = rectOnComponent(entity);
        final String world = worldTranslation(entity);
        return "rect=" + rect + " world=" + world;
    }

    private static String rectOnComponent(final Object entity) {
        if (entity == null) {
            return "unavailable";
        }
        try {
            final MethodHandle getRect = BOUNDS_HANDLES.get(entity.getClass()).rectOnComponent;
            final Object rect = getRect == null ? null : getRect.invokeExact(entity);
            if (rect != null) {
                final BoundsHandles rectHandles = BOUNDS_HANDLES.get(rect.getClass());
                return invokeFloat(rectHandles.rectX, rect) + "," + invokeFloat(rectHandles.rectY, rect)
                        + "," + invokeFloat(rectHandles.rectWidth, rect) + ","
                        + invokeFloat(rectHandles.rectHeight, rect);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
        return "unavailable";
    }

    private static String worldTranslation(final Object entity) {
        if (entity == null) {
            return "unavailable";
        }
        try {
            final MethodHandle getTransform = BOUNDS_HANDLES.get(entity.getClass()).transform;
            final Object transform = getTransform == null ? null : getTransform.invokeExact(entity);
            if (transform != null) {
                final MethodHandle getAffine = BOUNDS_HANDLES.get(transform.getClass()).localToWorldAffine;
                final Object affine = getAffine == null ? null : getAffine.invokeExact(transform);
                if (affine instanceof AffineTransform at) {
                    return at.getTranslateX() + "," + at.getTranslateY();
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
        return "unavailable";
    }

    private static float invokeFloat(final MethodHandle handle, final Object target) {
        if (handle == null) {
            return Float.NaN;
        }
        try {
            return (float) handle.invokeExact(target);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Float.NaN;
        }
    }

    private static final class BoundsHandles {
        private static final BoundsHandles EMPTY = new BoundsHandles(null, null, null, null, null, null, null);

        private final MethodHandle rectOnComponent;
        private final MethodHandle transform;
        private final MethodHandle localToWorldAffine;
        private final MethodHandle rectX;
        private final MethodHandle rectY;
        private final MethodHandle rectWidth;
        private final MethodHandle rectHeight;

        private BoundsHandles(
                final MethodHandle rectOnComponent,
                final MethodHandle transform,
                final MethodHandle localToWorldAffine,
                final MethodHandle rectX,
                final MethodHandle rectY,
                final MethodHandle rectWidth,
                final MethodHandle rectHeight) {
            this.rectOnComponent = rectOnComponent;
            this.transform = transform;
            this.localToWorldAffine = localToWorldAffine;
            this.rectX = rectX;
            this.rectY = rectY;
            this.rectWidth = rectWidth;
            this.rectHeight = rectHeight;
        }

        private static BoundsHandles bind(final Class<?> type) {
            try {
                final HostTableHandleBinder binder =
                        HostTableHandleBinder.forLoader(BOUNDS_TABLE, type.getClassLoader());
                return new BoundsHandles(
                        optionalVirtual(binder, type, "buttonGetRectOnComponent", OBJECT_GETTER),
                        optionalVirtual(binder, type, "entityGetTransform", OBJECT_GETTER),
                        optionalVirtual(binder, type, "transformGetLocalToWorldAffine", OBJECT_GETTER),
                        optionalVirtual(binder, type, "rectGetX", FLOAT_GETTER),
                        optionalVirtual(binder, type, "rectGetY", FLOAT_GETTER),
                        optionalVirtual(binder, type, "rectGetWidth", FLOAT_GETTER),
                        optionalVirtual(binder, type, "rectGetHeight", FLOAT_GETTER));
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return EMPTY;
            }
        }

        private static MethodHandle optionalVirtual(
                final HostTableHandleBinder binder,
                final Class<?> owner,
                final String bindingId,
                final MethodType shape) {
            try {
                return binder.optionalVirtual(owner, bindingId, shape);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return null;
            }
        }
    }

    /**
     * Rebuilds one overlay's cached buttons, reusing unchanged button identities and
     * detaching buttons of removed or currently hidden contributions.
     */
    private CachedButtons rebuild(
            final CachedButtons previous,
            final Object overlay,
            final List<BoundingBoxOverlayButtonDescriptor> snapshot,
            final List<BoundingBoxOverlayButtonDescriptor> visible,
            final Object sceneGraph) {
        final Map<BoundingBoxOverlayButton, Object> reused = previous == null ? Map.of() : previous.byIdentity;
        final Map<BoundingBoxOverlayButton, Object> byIdentity = new IdentityHashMap<>();
        final List<Object> buttons = new ArrayList<>(visible.size());
        final List<Object> created = new ArrayList<>();
        try {
            for (BoundingBoxOverlayButtonDescriptor descriptor : visible) {
                final Object button = reused.get(descriptor.button());
                if (button != null) {
                    byIdentity.put(descriptor.button(), button);
                } else {
                    final Object createdButton = createButton(overlay, descriptor);
                    created.add(createdButton);
                    byIdentity.put(descriptor.button(), createdButton);
                }
                buttons.add(byIdentity.get(descriptor.button()));
            }
            if (previous != null) {
                Throwable first = null;
                final Object detachScene = previous.scene != null ? previous.scene : sceneGraph;
                for (Map.Entry<BoundingBoxOverlayButton, Object> removed : previous.byIdentity.entrySet()) {
                    if (!byIdentity.containsKey(removed.getKey())) {
                        first = append(first, detachButton(removed.getValue(), detachScene));
                    }
                }
                if (first != null) {
                    // Every removed entity was attempted; the aggregated detach failure is
                    // surfaced through the fail-open native failure channel instead of
                    // silently returning success. Newly created entities of this rebuild
                    // are cleaned below and the prior cached state stays retryable.
                    throw FatalErrors.propagate(first);
                }
            }
            final Object[] array = buttons.isEmpty() ? EMPTY_BUTTONS : buttons.toArray();
            return new CachedButtons(snapshot, visible, List.copyOf(buttons), array, byIdentity);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: button detachment failure merged with fatal prioritized before rethrow
            Throwable toThrow = failure;
            for (Object button : created) {
                final Throwable cleanupFailure = detachButton(button, sceneGraph);
                if (cleanupFailure != null) {
                    toThrow = FatalErrors.mergeForCleanup(toThrow, cleanupFailure);
                }
            }
            throw FatalErrors.propagate(toThrow);
        }
    }

    private List<BoundingBoxOverlayButtonDescriptor> visibleDescriptors(
            final List<BoundingBoxOverlayButtonDescriptor> current) {
        boolean hasTargeted = false;
        for (BoundingBoxOverlayButtonDescriptor descriptor : current) {
            if (!descriptor.button().targetKinds().isEmpty()) {
                hasTargeted = true;
                break;
            }
        }
        if (!hasTargeted) {
            return current;
        }
        final Optional<Set<BoundingBoxOverlayButton.TargetKind>> activeKinds = selectionKindsReader.get();
        final List<BoundingBoxOverlayButtonDescriptor> visible = new ArrayList<>(current.size());
        for (BoundingBoxOverlayButtonDescriptor descriptor : current) {
            final Set<BoundingBoxOverlayButton.TargetKind> required =
                    descriptor.button().targetKinds();
            if (required.isEmpty() || (activeKinds.isPresent() && !Collections.disjoint(required, activeKinds.get()))) {
                visible.add(descriptor);
            }
        }
        if (visible.size() == current.size()) {
            return current;
        }
        return visible.isEmpty() ? List.of() : List.copyOf(visible);
    }

    // Preserves descriptor-list identity without invoking Runnable.equals on button records.
    @SuppressWarnings("ReferenceEquality")
    private static boolean sameDescriptors(
            final List<BoundingBoxOverlayButtonDescriptor> left, final List<BoundingBoxOverlayButtonDescriptor> right) {
        if (left == right) {
            return true;
        }
        if (left.size() != right.size()) {
            return false;
        }
        for (int index = 0; index < left.size(); index++) {
            if (left.get(index) != right.get(index)) {
                return false;
            }
        }
        return true;
    }

    private static Optional<Set<BoundingBoxOverlayButton.TargetKind>> readSelectionKinds(
            final VerifiedMemberResolver editorModelResolver) {
        if (editorModelResolver == null
                || !editorModelResolver.authorizesFeature(
                        EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorSelectionReadSelectorContract.CAPABILITY_ID,
                        SELECTION_KIND_ALIASES)) {
            return Optional.empty();
        }
        try {
            final Object app = CALL_SITE_SCOPE.callStatic(
                    editorModelResolver, GeneratedBoundingBoxOverlayCallSites::appControllerInstance);
            final Object document = app == null
                    ? null
                    : CALL_SITE_SCOPE.call(
                            editorModelResolver,
                            GeneratedBoundingBoxOverlayCallSites::appControllerCurrentDocument,
                            app);
            if (!CALL_SITE_SCOPE.matchesType(
                    editorModelResolver, GeneratedBoundingBoxOverlayCallSites::modelingDocumentClass, document)) {
                return Optional.of(Set.of());
            }
            final Object mode = CALL_SITE_SCOPE.call(
                    editorModelResolver,
                    GeneratedBoundingBoxOverlayCallSites::modelingDocumentCurrentEditMode,
                    document);
            if (!CALL_SITE_SCOPE.matchesType(
                    editorModelResolver, GeneratedBoundingBoxOverlayCallSites::modelingModeClass, mode)) {
                return Optional.of(Set.of());
            }
            final Object selector = CALL_SITE_SCOPE.call(
                    editorModelResolver, GeneratedBoundingBoxOverlayCallSites::modelingModeSelector, mode);
            final Object rawSelected = selector == null
                    ? null
                    : CALL_SITE_SCOPE.call(
                            editorModelResolver,
                            GeneratedBoundingBoxOverlayCallSites::modelingSelectorSelectedObjects,
                            selector);
            if (!(rawSelected instanceof List<?> selected) || selected.isEmpty()) {
                return Optional.of(Set.of());
            }
            final EnumSet<BoundingBoxOverlayButton.TargetKind> kinds =
                    EnumSet.noneOf(BoundingBoxOverlayButton.TargetKind.class);
            for (Object item : selected) {
                if (CALL_SITE_SCOPE.matchesType(
                        editorModelResolver, GeneratedBoundingBoxOverlayCallSites::warpSourceClass, item)) {
                    kinds.add(BoundingBoxOverlayButton.TargetKind.WARP_DEFORMER);
                } else if (CALL_SITE_SCOPE.matchesType(
                        editorModelResolver, GeneratedBoundingBoxOverlayCallSites::artMeshSourceClass, item)) {
                    kinds.add(BoundingBoxOverlayButton.TargetKind.ART_MESH);
                } else if (CALL_SITE_SCOPE.matchesType(
                        editorModelResolver, GeneratedBoundingBoxOverlayCallSites::rotationSourceClass, item)) {
                    kinds.add(BoundingBoxOverlayButton.TargetKind.ROTATION_DEFORMER);
                } else {
                    kinds.add(BoundingBoxOverlayButton.TargetKind.OTHER);
                }
            }
            return Optional.of(Set.copyOf(kinds));
        } catch (RuntimeException failure) {
            return Optional.empty();
        }
    }

    /**
     * Best-effort disable/volatile/component-child removal: one failed operation never
     * prevents the remaining operations; the first failure is returned for aggregation.
     */
    private Throwable detachButton(final Object button, final Object sceneGraph) {
        Throwable first = null;
        try {
            CALL_SITE_SCOPE.call(
                    resolver, GeneratedBoundingBoxOverlayCallSites::buttonSetEnabled, button, Boolean.FALSE);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: detach step failure merged with fatal prioritized
            first = append(first, failure);
        }
        if (sceneGraph != null) {
            try {
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedBoundingBoxOverlayCallSites::sceneRemoveVolatile, sceneGraph, button);
            } catch (RuntimeException | Error failure) {
                // @containment-exempt: detach step failure merged with fatal prioritized
                first = append(first, failure);
            }
            try {
                final Object objects = CALL_SITE_SCOPE.call(
                        resolver, GeneratedBoundingBoxOverlayCallSites::sceneComponentObjects, sceneGraph);
                final Object children =
                        CALL_SITE_SCOPE.call(resolver, GeneratedBoundingBoxOverlayCallSites::entityChildren, objects);
                CALL_SITE_SCOPE.call(resolver, GeneratedBoundingBoxOverlayCallSites::entitiesRemove, children, button);
            } catch (RuntimeException | Error failure) {
                // @containment-exempt: detach step failure merged with fatal prioritized
                first = append(first, failure);
            }
        }
        return first;
    }

    private Object createButton(final Object overlay, final BoundingBoxOverlayButtonDescriptor descriptor) {
        final long generation = NativeBoundingBoxOverlayButtonBridge.activeGeneration();
        final Object callback =
                resolver.createFunctionalArgumentProxy(UiBoundingBoxOverlayAliases.BUTTON_CREATE, 1, ignored -> {
                    // Click-inert by generation and identity: hook close invalidates every proxy
                    // from that installation, while reconcile immediately invalidates removed items.
                    if (NativeBoundingBoxOverlayButtonBridge.isGenerationActive(generation)
                            && isCurrent(descriptor.button())) {
                        descriptor.button().onClick().run();
                    }
                    return kotlinUnit();
                });
        return CALL_SITE_SCOPE.call(
                resolver, GeneratedBoundingBoxOverlayCallSites::buttonCreate, overlay, iconSet(descriptor), callback);
    }

    // Button currency is identity: descriptors bind the exact native widget instance.
    @SuppressWarnings("ReferenceEquality")
    private boolean isCurrent(final BoundingBoxOverlayButton button) {
        for (BoundingBoxOverlayButtonDescriptor descriptor : descriptors) {
            if (descriptor.button() == button) {
                return true;
            }
        }
        return false;
    }

    private Object iconSet(final BoundingBoxOverlayButtonDescriptor descriptor) {
        final BoundingBoxOverlayButton.IconVariants icons = descriptor.button().icons();
        final Object normal = writableImage(descriptor.pluginId(), icons.normal());
        final Object hover = writableImage(descriptor.pluginId(), icons.hover().orElse(icons.normal()));
        final Object pressed =
                writableImage(descriptor.pluginId(), icons.pressed().orElse(icons.normal()));
        final Object disabled =
                writableImage(descriptor.pluginId(), icons.disabled().orElse(icons.normal()));
        // Native slot order observed from the legacy icon-set expansion of a
        // (normal, hover) pair into [n, n, h, h, n, h, h]: slots are
        // (normal, disabled, hover, pressed) then (normal, hover, pressed) for
        // the toggled set. Feeding our semantic order (normal, hover, pressed,
        // disabled) put the hover image on the disabled slot and pressed on the
        // hover slot — hover never visibly changed.
        return CALL_SITE_SCOPE.instantiate(
                resolver,
                GeneratedBoundingBoxOverlayCallSites::iconSetCreate,
                normal,
                disabled,
                hover,
                pressed,
                normal,
                hover,
                pressed);
    }

    private Object writableImage(final String pluginId, final String path) {
        final URL resource = resources
                .resource(pluginId, path)
                .orElseThrow(() -> new IllegalStateException("overlay icon resource is unavailable"));
        try {
            final BufferedImage image = ImageIO.read(resource);
            if (image == null) {
                throw new IllegalStateException("overlay icon resource is not a supported image");
            }
            return CALL_SITE_SCOPE.instantiate(
                    resolver, GeneratedBoundingBoxOverlayCallSites::writableImageCreate, normalizeArgb(image));
        } catch (IOException exception) {
            throw new IllegalStateException("overlay icon resource could not be read", exception);
        }
    }

    /**
     * The host's {@code WritableImage} constructor accepts only {@code TYPE_INT_ARGB}
     * images; ImageIO decodes common 8-bit RGBA PNGs as {@code TYPE_4BYTE_ABGR}, which
     * the host constructor rejects. The original image is returned unchanged when it is
     * already {@code TYPE_INT_ARGB}.
     */
    private static BufferedImage normalizeArgb(final BufferedImage image) {
        if (image.getType() == BufferedImage.TYPE_INT_ARGB) {
            return image;
        }
        final BufferedImage normalized =
                new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        final Graphics2D graphics = normalized.createGraphics();
        try {
            graphics.drawImage(image, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        return normalized;
    }

    /**
     * Disables every custom entity and removes it from the scene's volatile set and
     * component children through exact verified selectors, using the last scene graph
     * observed by the update augmentation, then clears the side table.
     */
    /**
     * Disables every custom entity and removes it from the scene's volatile set and
     * component children through exact verified selectors, using the last scene graph
     * observed by the update augmentation. Every cached overlay/button is attempted; the
     * side table is always cleared and the first failure is returned for aggregation.
     */
    private Throwable cleanupCustomEntities() {
        synchronized (buttonsByOverlay) {
            Throwable first = null;
            try {
                for (CachedButtons cached : buttonsByOverlay.values()) {
                    final Object scene = cached.scene;
                    for (Object button : cached.buttons) {
                        first = append(first, detachButton(button, scene));
                    }
                }
            } finally {
                buttonsByOverlay.clear();
                overlayOrder.clear();
            }
            return first;
        }
    }

    private Object kotlinUnit() {
        return HostKotlinInterop.kotlinUnit(resolver.hostClassLoader(), "overlay callback");
    }

    private static Throwable append(final Throwable first, final Throwable next) {
        if (next == null) {
            return first;
        }
        if (FatalErrors.isFatal(next) || FatalErrors.isFatal(first)) {
            return FatalErrors.mergeForCleanup(first, next);
        }
        final Throwable failure = first == null
                ? new IllegalStateException("bounding-box overlay cleanup failed safely: "
                        + next.getClass().getName())
                : first;
        if (failure != next) {
            failure.addSuppressed(next);
        }
        return failure;
    }

    /** One overlay's cached buttons: snapshot reference, visible filter, identity map, and array. */
    private static final class CachedButtons {
        private final List<BoundingBoxOverlayButtonDescriptor> snapshot;
        private final List<BoundingBoxOverlayButtonDescriptor> visible;
        private final Map<BoundingBoxOverlayButton, Object> byIdentity;
        private final List<Object> buttons;
        private final Object[] array;
        private Object scene;

        private CachedButtons(
                final List<BoundingBoxOverlayButtonDescriptor> snapshot,
                final List<BoundingBoxOverlayButtonDescriptor> visible,
                final List<Object> buttons,
                final Object[] array,
                final Map<BoundingBoxOverlayButton, Object> byIdentity) {
            this.snapshot = snapshot;
            this.visible = visible;
            this.buttons = buttons;
            this.array = array;
            this.byIdentity = byIdentity;
        }
    }
}
