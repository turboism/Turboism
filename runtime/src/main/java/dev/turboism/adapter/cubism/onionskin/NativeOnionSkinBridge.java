package dev.turboism.adapter.cubism.onionskin;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.onionskin.OnionSkinColor;
import dev.turboism.sdk.cubism.onionskin.OnionSkinDisplayTarget;
import dev.turboism.sdk.cubism.onionskin.OnionSkinFrameSideSettings;
import dev.turboism.sdk.cubism.onionskin.OnionSkinMarkerDirection;
import dev.turboism.sdk.cubism.onionskin.OnionSkinMarkerState;
import dev.turboism.sdk.cubism.onionskin.OnionSkinSettingsPatch;
import dev.turboism.sdk.cubism.onionskin.OnionSkinSnapshot;
import dev.turboism.sdk.cubism.onionskin.OnionSkinView;
import dev.turboism.sdk.cubism.onionskin.OnionSkinViewSettings;
import java.awt.Color;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Verified Cubism host bridge for Onion Skin settings and timeline markers across Cubism 5.0.00–5.3.05.
 *
 * <p>All methods must be invoked on the Swing EDT. Host change observation attaches directly to
 * Cubism's native preview-enabled listener lists and {@code afterUpdateFunc} hooks without timers
 * or polling loops.</p>
 */
public final class NativeOnionSkinBridge {

    /** Adapter slice identifier for Onion Skin verification and diagnostics. */
    public static final String ADAPTER_SLICE_ID = "adapter.cubism.onionskin";
    /** Capability identifier for Onion Skin settings access. */
    public static final String SETTINGS_CAPABILITY_ID = "cubism.onionskin.settings";
    /** Capability identifier for Onion Skin timeline marker access. */
    public static final String MARKERS_CAPABILITY_ID = "cubism.onionskin.markers";

    private static final Set<String> SETTINGS_ALIASES = Set.of(
            "cubism.onionskin.app-setting.instance",
            "cubism.onionskin.app-setting.tool",
            "cubism.onionskin.tool-setting.onionskin",
            "cubism.onionskin.setting.preview-modeler",
            "cubism.onionskin.setting.preview-animator",
            "cubism.onionskin.setting.preview-form-animation",
            "cubism.onionskin.setting.modeling",
            "cubism.onionskin.setting.animation",
            "cubism.onionskin.setting.form-animation",
            "cubism.onionskin.preview-modeler.get",
            "cubism.onionskin.preview-modeler.set",
            "cubism.onionskin.preview-modeler.listeners",
            "cubism.onionskin.preview-animator.get",
            "cubism.onionskin.preview-animator.set",
            "cubism.onionskin.preview-animator.listeners",
            "cubism.onionskin.preview-form-animation.get",
            "cubism.onionskin.preview-form-animation.set",
            "cubism.onionskin.preview-form-animation.listeners",
            "cubism.onionskin.animation.show-while-playing.get",
            "cubism.onionskin.animation.show-while-playing.set",
            "cubism.onionskin.animation.show-in-front.get",
            "cubism.onionskin.animation.show-in-front.set",
            "cubism.onionskin.animation.target.get",
            "cubism.onionskin.animation.target.set",
            "cubism.onionskin.animation.frame-interval.get",
            "cubism.onionskin.animation.frame-interval.set",
            "cubism.onionskin.animation.before-frame",
            "cubism.onionskin.animation.after-frame",
            "cubism.onionskin.animation.offset-x.get",
            "cubism.onionskin.animation.offset-x.set",
            "cubism.onionskin.animation.offset-y.get",
            "cubism.onionskin.animation.offset-y.set",
            "cubism.onionskin.animation.after-update.set",
            "cubism.onionskin.animation.after-update.field",
            "cubism.onionskin.animation.target-enum.values",
            "cubism.onionskin.frame-side.count.get",
            "cubism.onionskin.frame-side.count.set",
            "cubism.onionskin.frame-side.color.get",
            "cubism.onionskin.frame-side.color.set",
            "cubism.onionskin.frame-side.alpha-level.get",
            "cubism.onionskin.frame-side.alpha-level.set",
            "cubism.onionskin.frame-side.after-update.set",
            "cubism.onionskin.frame-side.after-update.field",
            "cubism.onionskin.form-animation.show-while-playing.get",
            "cubism.onionskin.form-animation.show-while-playing.set",
            "cubism.onionskin.form-animation.show-in-front.get",
            "cubism.onionskin.form-animation.show-in-front.set",
            "cubism.onionskin.form-animation.before-frame",
            "cubism.onionskin.form-animation.after-frame",
            "cubism.onionskin.form-animation.offset-x.get",
            "cubism.onionskin.form-animation.offset-x.set",
            "cubism.onionskin.form-animation.offset-y.get",
            "cubism.onionskin.form-animation.offset-y.set",
            "cubism.onionskin.form-animation.after-update.set",
            "cubism.onionskin.form-animation.after-update.field",
            "cubism.onionskin.modeling.model-image-enabled.get",
            "cubism.onionskin.modeling.model-image-enabled.set",
            "cubism.onionskin.modeling.show-in-front.get",
            "cubism.onionskin.modeling.show-in-front.set",
            "cubism.onionskin.modeling.keyform-size.get",
            "cubism.onionskin.modeling.keyform-size.set",
            "cubism.onionskin.modeling.line-enabled.get",
            "cubism.onionskin.modeling.line-enabled.set",
            "cubism.onionskin.modeling.color.get",
            "cubism.onionskin.modeling.color.set",
            "cubism.onionskin.modeling.after-update.set",
            "cubism.onionskin.modeling.after-update.field");

    private static final Set<String> MARKERS_ALIASES = Set.of(
            "cubism.onionskin.app-ctrl.instance",
            "cubism.onionskin.app-ctrl.current-document",
            "cubism.onionskin.scene-document.class",
            "cubism.onionskin.scene-document.scene-source",
            "cubism.onionskin.scene-source.scene-instances",
            "cubism.onionskin.scene-instance.class",
            "cubism.onionskin.scene-instance.current-time",
            "cubism.onionskin.scene-time.frame",
            "cubism.onionskin.scene-source.markers.get",
            "cubism.onionskin.scene-source.markers.set",
            "cubism.onionskin.scene-source.markers-locked.get",
            "cubism.onionskin.scene-source.markers-locked.set",
            "cubism.onionskin.scene-source.front-back-marker",
            "cubism.onionskin.app-ctrl.next-marker",
            "cubism.onionskin.app-ctrl.prev-marker");

    /** Host backend seam enabling both verified Cubism reflection and deterministic unit tests. */
    interface HostBackend {
        boolean isAvailable();

        OnionSkinSnapshot readSnapshot();

        OnionSkinViewSettings updateSettings(OnionSkinView view, OnionSkinSettingsPatch patch);

        boolean setEnabled(OnionSkinView view, boolean enabled);

        OnionSkinMarkerState readMarkers();

        OnionSkinMarkerState addMarker(int frame);

        OnionSkinMarkerState removeMarker(int frame);

        OnionSkinMarkerState setMarkersLocked(boolean locked);

        Optional<Integer> navigateMarker(OnionSkinMarkerDirection direction);

        void attachChangeCallback(Runnable onHostChange);

        default void detachCallbacks() {}
    }

    private final HostBackend backend;
    private final RuntimeOnionSkinState state;
    private final AtomicBoolean callbacksAttached = new AtomicBoolean(false);

    /**
     * Creates a bridge backed by a verified Cubism host resolver and classloader.
     *
     * @param hostLoader Cubism host classloader
     * @param resolver verified Cubism member resolver
     * @param state event-driven state holder
     */
    public NativeOnionSkinBridge(
            final ClassLoader hostLoader, final VerifiedMemberResolver resolver, final RuntimeOnionSkinState state) {
        this(new VerifiedReflectiveBackend(hostLoader, resolver), state);
    }

    /**
     * Creates a bridge backed by an explicit host backend (for testing or custom wiring).
     *
     * @param backend host backend implementation
     * @param state event-driven state holder
     */
    NativeOnionSkinBridge(final HostBackend backend, final RuntimeOnionSkinState state) {
        this.backend = Objects.requireNonNull(backend, "backend");
        this.state = Objects.requireNonNull(state, "state");
    }

    boolean isAvailable() {
        return backend.isAvailable();
    }

    void ensureCallbacksAttached() {
        if (!isAvailable()) {
            return;
        }
        if (callbacksAttached.compareAndSet(false, true)) {
            try {
                backend.attachChangeCallback(this::refreshSnapshot);
            } catch (RuntimeException failure) {
                backend.detachCallbacks();
                callbacksAttached.set(false);
            }
        }
    }

    /** Detaches any injected host proxies and resets cached session state. */
    public void resetSession() {
        if (callbacksAttached.compareAndSet(true, false)) {
            try {
                backend.detachCallbacks();
            } catch (RuntimeException ignored) {
                // Best-effort cleanup during session teardown.
            }
        }
        state.resetSession();
    }

    OnionSkinSnapshot readSnapshot() {
        if (!isAvailable()) {
            return OnionSkinSnapshot.defaults();
        }
        ensureCallbacksAttached();
        final OnionSkinSnapshot current = backend.readSnapshot();
        state.updateSnapshot(current);
        return current;
    }

    OnionSkinViewSettings updateSettings(final OnionSkinView view, final OnionSkinSettingsPatch patch) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(patch, "patch");
        requireAvailable();
        ensureCallbacksAttached();
        final OnionSkinViewSettings updated = backend.updateSettings(view, patch);
        refreshSnapshot();
        return updated;
    }

    boolean setEnabled(final OnionSkinView view, final boolean enabled) {
        Objects.requireNonNull(view, "view");
        requireAvailable();
        ensureCallbacksAttached();
        final boolean result = backend.setEnabled(view, enabled);
        refreshSnapshot();
        return result;
    }

    OnionSkinMarkerState readMarkers() {
        if (!isAvailable()) {
            return OnionSkinMarkerState.unavailable();
        }
        ensureCallbacksAttached();
        final OnionSkinMarkerState markers = backend.readMarkers();
        refreshSnapshot();
        return markers;
    }

    OnionSkinMarkerState addMarker(final int frame) {
        if (frame < 0) {
            throw new IllegalArgumentException("frame must be >= 0: " + frame);
        }
        requireAvailable();
        ensureCallbacksAttached();
        final OnionSkinMarkerState updated = backend.addMarker(frame);
        refreshSnapshot();
        return updated;
    }

    OnionSkinMarkerState removeMarker(final int frame) {
        if (frame < 0) {
            throw new IllegalArgumentException("frame must be >= 0: " + frame);
        }
        requireAvailable();
        ensureCallbacksAttached();
        final OnionSkinMarkerState updated = backend.removeMarker(frame);
        refreshSnapshot();
        return updated;
    }

    OnionSkinMarkerState setMarkersLocked(final boolean locked) {
        requireAvailable();
        ensureCallbacksAttached();
        final OnionSkinMarkerState updated = backend.setMarkersLocked(locked);
        refreshSnapshot();
        return updated;
    }

    Optional<Integer> navigateMarker(final OnionSkinMarkerDirection direction) {
        Objects.requireNonNull(direction, "direction");
        requireAvailable();
        ensureCallbacksAttached();
        final Optional<Integer> target = backend.navigateMarker(direction);
        refreshSnapshot();
        return target;
    }

    private void refreshSnapshot() {
        if (!isAvailable()) {
            return;
        }
        try {
            state.updateSnapshot(backend.readSnapshot());
        } catch (RuntimeException ignored) {
            // Host refresh failures must not disrupt event callbacks.
        }
    }

    private void requireAvailable() {
        if (!isAvailable()) {
            throw new UnsupportedOperationException("onionSkin service is not available");
        }
    }

    /** Verified reflective backend over Cubism's {@code OnionskinSetting} and {@code CSceneSource}. */
    private static final class VerifiedReflectiveBackend implements HostBackend {

        private static final String FUNCTION0 = "kotlin.jvm.functions.Function0";
        private static final String FUNCTION1 = "kotlin.jvm.functions.Function1";
        private static final String KOTLIN_UNIT = "kotlin.Unit";

        private record AttachedPreviewListener(List<?> list, Object proxy) {}

        private record AttachedAfterUpdateHook(
                Object target, String fieldAlias, String setterAlias, Object previous, Object proxy) {}

        private final ClassLoader hostLoader;
        private final VerifiedMemberResolver resolver;
        private final List<AttachedPreviewListener> previewListeners = new CopyOnWriteArrayList<>();
        private final List<AttachedAfterUpdateHook> afterUpdateHooks = new CopyOnWriteArrayList<>();

        VerifiedReflectiveBackend(final ClassLoader hostLoader, final VerifiedMemberResolver resolver) {
            this.hostLoader = Objects.requireNonNull(hostLoader, "hostLoader");
            this.resolver = Objects.requireNonNull(resolver, "resolver");
        }

        @Override
        public boolean isAvailable() {
            return resolver.authorizesFeature(ADAPTER_SLICE_ID, SETTINGS_CAPABILITY_ID, SETTINGS_ALIASES);
        }

        private boolean markersAuthorized() {
            return resolver.authorizesFeature(ADAPTER_SLICE_ID, MARKERS_CAPABILITY_ID, MARKERS_ALIASES);
        }

        @Override
        public OnionSkinSnapshot readSnapshot() {
            final Object setting = onionskinSetting();
            return new OnionSkinSnapshot(
                    readModeling(setting), readAnimation(setting), readFormAnimation(setting), readMarkers());
        }

        @Override
        public OnionSkinViewSettings updateSettings(final OnionSkinView view, final OnionSkinSettingsPatch patch) {
            final Object setting = onionskinSetting();
            if (patch.enabled().isPresent()) {
                setEnabledOnSetting(setting, view, patch.enabled().get());
            }
            switch (view) {
                case MODELING -> applyModelingPatch(setting, patch);
                case ANIMATION -> applyAnimationPatch(setting, patch);
                case FORM_ANIMATION -> applyFormAnimationPatch(setting, patch);
            }
            return readSnapshot().settingsFor(view);
        }

        @Override
        public boolean setEnabled(final OnionSkinView view, final boolean enabled) {
            final Object setting = onionskinSetting();
            setEnabledOnSetting(setting, view, enabled);
            return readEnabled(setting, view);
        }

        @Override
        public OnionSkinMarkerState readMarkers() {
            if (!markersAuthorized()) {
                return OnionSkinMarkerState.unavailable();
            }
            final Object sceneSource = activeSceneSource();
            if (sceneSource == null) {
                return OnionSkinMarkerState.unavailable();
            }
            final List<Integer> frames = readMarkerFrames(sceneSource);
            final boolean locked = invokeBool(sceneSource, "cubism.onionskin.scene-source.markers-locked.get");
            return new OnionSkinMarkerState(frames, locked, true);
        }

        @Override
        public OnionSkinMarkerState addMarker(final int frame) {
            final Object sceneSource = requireActiveSceneSource();
            final ArrayList<Integer> next = new ArrayList<>(readMarkerFrames(sceneSource));
            if (!next.contains(frame)) {
                next.add(frame);
                next.sort(Integer::compareTo);
                invoke(sceneSource, "cubism.onionskin.scene-source.markers.set", next);
            }
            return readMarkers();
        }

        @Override
        public OnionSkinMarkerState removeMarker(final int frame) {
            final Object sceneSource = requireActiveSceneSource();
            final ArrayList<Integer> next = new ArrayList<>(readMarkerFrames(sceneSource));
            if (next.remove(Integer.valueOf(frame))) {
                invoke(sceneSource, "cubism.onionskin.scene-source.markers.set", next);
            }
            return readMarkers();
        }

        @Override
        public OnionSkinMarkerState setMarkersLocked(final boolean locked) {
            final Object sceneSource = requireActiveSceneSource();
            invoke(sceneSource, "cubism.onionskin.scene-source.markers-locked.set", locked);
            return readMarkers();
        }

        @Override
        public Optional<Integer> navigateMarker(final OnionSkinMarkerDirection direction) {
            final Object sceneSource = requireActiveSceneSource();
            final List<Integer> frames = readMarkerFrames(sceneSource);
            if (frames.isEmpty()) {
                return Optional.empty();
            }
            final Object appCtrl = appControllerInstance();
            if (appCtrl == null) {
                return Optional.empty();
            }
            final String alias = direction == OnionSkinMarkerDirection.NEXT
                    ? "cubism.onionskin.app-ctrl.next-marker"
                    : "cubism.onionskin.app-ctrl.prev-marker";
            invoke(appCtrl, alias);
            final Integer currentFrame = activeSceneCurrentFrame(sceneSource);
            if (currentFrame != null && frames.contains(currentFrame)) {
                return Optional.of(currentFrame);
            }
            return Optional.of(
                    direction == OnionSkinMarkerDirection.NEXT ? frames.get(0) : frames.get(frames.size() - 1));
        }

        @Override
        public void attachChangeCallback(final Runnable onHostChange) {
            final Object setting = onionskinSetting();
            final Object unit = kotlinUnit();
            final Class<?> fn1Class = loadHostClass(FUNCTION1);
            final Class<?> fn0Class = loadHostClass(FUNCTION0);
            final Method fn0Invoke = function0InvokeMethod(fn0Class);
            final Object fn1Proxy = Proxy.newProxyInstance(hostLoader, new Class<?>[] {fn1Class}, (p, m, args) -> {
                if ("invoke".equals(m.getName())) {
                    onHostChange.run();
                    return unit;
                }
                return null;
            });
            addPreviewListener(
                    invoke(setting, "cubism.onionskin.setting.preview-modeler"),
                    "cubism.onionskin.preview-modeler.listeners",
                    fn1Proxy);
            addPreviewListener(
                    invoke(setting, "cubism.onionskin.setting.preview-animator"),
                    "cubism.onionskin.preview-animator.listeners",
                    fn1Proxy);
            addPreviewListener(
                    invoke(setting, "cubism.onionskin.setting.preview-form-animation"),
                    "cubism.onionskin.preview-form-animation.listeners",
                    fn1Proxy);

            final Object modeling = invoke(setting, "cubism.onionskin.setting.modeling");
            chainAfterUpdate(
                    modeling,
                    "cubism.onionskin.modeling.after-update.field",
                    "cubism.onionskin.modeling.after-update.set",
                    fn0Class,
                    fn0Invoke,
                    unit,
                    onHostChange);

            final Object animation = invoke(setting, "cubism.onionskin.setting.animation");
            chainAfterUpdate(
                    animation,
                    "cubism.onionskin.animation.after-update.field",
                    "cubism.onionskin.animation.after-update.set",
                    fn0Class,
                    fn0Invoke,
                    unit,
                    onHostChange);
            chainAfterUpdate(
                    invoke(animation, "cubism.onionskin.animation.before-frame"),
                    "cubism.onionskin.frame-side.after-update.field",
                    "cubism.onionskin.frame-side.after-update.set",
                    fn0Class,
                    fn0Invoke,
                    unit,
                    onHostChange);
            chainAfterUpdate(
                    invoke(animation, "cubism.onionskin.animation.after-frame"),
                    "cubism.onionskin.frame-side.after-update.field",
                    "cubism.onionskin.frame-side.after-update.set",
                    fn0Class,
                    fn0Invoke,
                    unit,
                    onHostChange);

            final Object formAnimation = invoke(setting, "cubism.onionskin.setting.form-animation");
            chainAfterUpdate(
                    formAnimation,
                    "cubism.onionskin.form-animation.after-update.field",
                    "cubism.onionskin.form-animation.after-update.set",
                    fn0Class,
                    fn0Invoke,
                    unit,
                    onHostChange);
            chainAfterUpdate(
                    invoke(formAnimation, "cubism.onionskin.form-animation.before-frame"),
                    "cubism.onionskin.frame-side.after-update.field",
                    "cubism.onionskin.frame-side.after-update.set",
                    fn0Class,
                    fn0Invoke,
                    unit,
                    onHostChange);
            chainAfterUpdate(
                    invoke(formAnimation, "cubism.onionskin.form-animation.after-frame"),
                    "cubism.onionskin.frame-side.after-update.field",
                    "cubism.onionskin.frame-side.after-update.set",
                    fn0Class,
                    fn0Invoke,
                    unit,
                    onHostChange);
        }

        @Override
        public void detachCallbacks() {
            for (final AttachedPreviewListener entry : previewListeners) {
                try {
                    entry.list().remove(entry.proxy());
                } catch (RuntimeException ignored) {
                    // Best-effort listener removal during session reset.
                }
            }
            previewListeners.clear();
            for (final AttachedAfterUpdateHook hook : afterUpdateHooks) {
                try {
                    final Object current = readField(hook.target(), hook.fieldAlias());
                    if (current == hook.proxy()) {
                        invoke(hook.target(), hook.setterAlias(), hook.previous());
                    }
                } catch (RuntimeException ignored) {
                    // Best-effort callback restoration during session reset.
                }
            }
            afterUpdateHooks.clear();
        }

        @SuppressWarnings("unchecked")
        private void addPreviewListener(final Object holder, final String listAlias, final Object fn1Proxy) {
            final Object list = invoke(holder, listAlias);
            if (list instanceof ArrayList arrayList) {
                arrayList.add(fn1Proxy);
                previewListeners.add(new AttachedPreviewListener(arrayList, fn1Proxy));
            }
        }

        private void chainAfterUpdate(
                final Object target,
                final String fieldAlias,
                final String setterAlias,
                final Class<?> fn0Class,
                final Method fn0Invoke,
                final Object unit,
                final Runnable onHostChange) {
            final Object existing;
            try {
                existing = readField(target, fieldAlias);
            } catch (RuntimeException failure) {
                // Never overwrite Cubism's native afterUpdate callback if the verified field cannot be read.
                return;
            }
            final Object chained = Proxy.newProxyInstance(hostLoader, new Class<?>[] {fn0Class}, (p, m, args) -> {
                if ("invoke".equals(m.getName())) {
                    if (existing != null) {
                        try {
                            fn0Invoke.invoke(existing);
                        } catch (ReflectiveOperationException ignored) {
                            // Keep our notification alive even if chained callback fails.
                        }
                    }
                    onHostChange.run();
                    return unit;
                }
                return null;
            });
            invoke(target, setterAlias, chained);
            afterUpdateHooks.add(new AttachedAfterUpdateHook(target, fieldAlias, setterAlias, existing, chained));
        }

        private static Method function0InvokeMethod(final Class<?> fn0Class) {
            try {
                return fn0Class.getMethod("invoke");
            } catch (NoSuchMethodException failure) {
                throw new IllegalStateException("kotlin.jvm.functions.Function0.invoke() not found", failure);
            }
        }

        private Object onionskinSetting() {
            final Object appSetting = readField(null, "cubism.onionskin.app-setting.instance");
            final Object tool = invoke(appSetting, "cubism.onionskin.app-setting.tool");
            return invoke(tool, "cubism.onionskin.tool-setting.onionskin");
        }

        private boolean readEnabled(final Object setting, final OnionSkinView view) {
            return switch (view) {
                case MODELING ->
                    invokeBool(
                            invoke(setting, "cubism.onionskin.setting.preview-modeler"),
                            "cubism.onionskin.preview-modeler.get");
                case ANIMATION ->
                    invokeBool(
                            invoke(setting, "cubism.onionskin.setting.preview-animator"),
                            "cubism.onionskin.preview-animator.get");
                case FORM_ANIMATION ->
                    invokeBool(
                            invoke(setting, "cubism.onionskin.setting.preview-form-animation"),
                            "cubism.onionskin.preview-form-animation.get");
            };
        }

        private void setEnabledOnSetting(final Object setting, final OnionSkinView view, final boolean enabled) {
            switch (view) {
                case MODELING ->
                    invoke(
                            invoke(setting, "cubism.onionskin.setting.preview-modeler"),
                            "cubism.onionskin.preview-modeler.set",
                            enabled);
                case ANIMATION ->
                    invoke(
                            invoke(setting, "cubism.onionskin.setting.preview-animator"),
                            "cubism.onionskin.preview-animator.set",
                            enabled);
                case FORM_ANIMATION ->
                    invoke(
                            invoke(setting, "cubism.onionskin.setting.preview-form-animation"),
                            "cubism.onionskin.preview-form-animation.set",
                            enabled);
            }
        }

        private OnionSkinViewSettings readModeling(final Object setting) {
            final Object mod = invoke(setting, "cubism.onionskin.setting.modeling");
            final OnionSkinViewSettings defaults = OnionSkinViewSettings.defaults(OnionSkinView.MODELING);
            final boolean enabled = readEnabled(setting, OnionSkinView.MODELING);
            final boolean modelImageEnabled = invokeBool(mod, "cubism.onionskin.modeling.model-image-enabled.get");
            final boolean showInFront = invokeBool(mod, "cubism.onionskin.modeling.show-in-front.get");
            final float keyformSize = Math.max(0.0f, invokeFloat(mod, "cubism.onionskin.modeling.keyform-size.get"));
            final boolean lineEnabled = invokeBool(mod, "cubism.onionskin.modeling.line-enabled.get");
            final OnionSkinColor color = toSdkColor((Color) invoke(mod, "cubism.onionskin.modeling.color.get"));
            return new OnionSkinViewSettings(
                    OnionSkinView.MODELING,
                    enabled,
                    OnionSkinDisplayTarget.ALL_FRAMES,
                    1,
                    defaults.past(),
                    defaults.future(),
                    0.0f,
                    0.0f,
                    showInFront,
                    true,
                    modelImageEnabled,
                    lineEnabled,
                    keyformSize,
                    color);
        }

        private OnionSkinViewSettings readAnimation(final Object setting) {
            final Object anim = invoke(setting, "cubism.onionskin.setting.animation");
            final OnionSkinViewSettings defaults = OnionSkinViewSettings.defaults(OnionSkinView.ANIMATION);
            final boolean enabled = readEnabled(setting, OnionSkinView.ANIMATION);
            final boolean showWhilePlaying = invokeBool(anim, "cubism.onionskin.animation.show-while-playing.get");
            final boolean showInFront = invokeBool(anim, "cubism.onionskin.animation.show-in-front.get");
            final OnionSkinDisplayTarget target = fromHostTarget(invoke(anim, "cubism.onionskin.animation.target.get"));
            final int interval = Math.max(1, invokeInt(anim, "cubism.onionskin.animation.frame-interval.get"));
            final OnionSkinFrameSideSettings past =
                    readFrameSide(invoke(anim, "cubism.onionskin.animation.before-frame"));
            final OnionSkinFrameSideSettings future =
                    readFrameSide(invoke(anim, "cubism.onionskin.animation.after-frame"));
            final float offsetX = invokeFloat(anim, "cubism.onionskin.animation.offset-x.get");
            final float offsetY = invokeFloat(anim, "cubism.onionskin.animation.offset-y.get");
            return new OnionSkinViewSettings(
                    OnionSkinView.ANIMATION,
                    enabled,
                    target,
                    interval,
                    past,
                    future,
                    offsetX,
                    offsetY,
                    showInFront,
                    showWhilePlaying,
                    defaults.modelImageEnabled(),
                    defaults.lineEnabled(),
                    defaults.keyformSize(),
                    defaults.modelingColor());
        }

        private OnionSkinViewSettings readFormAnimation(final Object setting) {
            final Object form = invoke(setting, "cubism.onionskin.setting.form-animation");
            final OnionSkinViewSettings defaults = OnionSkinViewSettings.defaults(OnionSkinView.FORM_ANIMATION);
            final boolean enabled = readEnabled(setting, OnionSkinView.FORM_ANIMATION);
            final boolean showWhilePlaying = invokeBool(form, "cubism.onionskin.form-animation.show-while-playing.get");
            final boolean showInFront = invokeBool(form, "cubism.onionskin.form-animation.show-in-front.get");
            final OnionSkinFrameSideSettings past =
                    readFrameSide(invoke(form, "cubism.onionskin.form-animation.before-frame"));
            final OnionSkinFrameSideSettings future =
                    readFrameSide(invoke(form, "cubism.onionskin.form-animation.after-frame"));
            final float offsetX = invokeFloat(form, "cubism.onionskin.form-animation.offset-x.get");
            final float offsetY = invokeFloat(form, "cubism.onionskin.form-animation.offset-y.get");
            return new OnionSkinViewSettings(
                    OnionSkinView.FORM_ANIMATION,
                    enabled,
                    OnionSkinDisplayTarget.ALL_FRAMES,
                    1,
                    past,
                    future,
                    offsetX,
                    offsetY,
                    showInFront,
                    showWhilePlaying,
                    defaults.modelImageEnabled(),
                    defaults.lineEnabled(),
                    defaults.keyformSize(),
                    defaults.modelingColor());
        }

        private OnionSkinFrameSideSettings readFrameSide(final Object side) {
            final float count = Math.max(0.0f, invokeFloat(side, "cubism.onionskin.frame-side.count.get"));
            final int alphaLevel = Math.max(
                    OnionSkinFrameSideSettings.MIN_OPACITY_DROP_OFF,
                    Math.min(
                            OnionSkinFrameSideSettings.MAX_OPACITY_DROP_OFF,
                            invokeInt(side, "cubism.onionskin.frame-side.alpha-level.get")));
            final OnionSkinColor color = toSdkColor((Color) invoke(side, "cubism.onionskin.frame-side.color.get"));
            return new OnionSkinFrameSideSettings(count, alphaLevel, color);
        }

        private void applyModelingPatch(final Object setting, final OnionSkinSettingsPatch patch) {
            final Object mod = invoke(setting, "cubism.onionskin.setting.modeling");
            patch.modelImageEnabled()
                    .ifPresent(v -> invoke(mod, "cubism.onionskin.modeling.model-image-enabled.set", v));
            patch.displayInFront().ifPresent(v -> invoke(mod, "cubism.onionskin.modeling.show-in-front.set", v));
            patch.keyformSize().ifPresent(v -> invoke(mod, "cubism.onionskin.modeling.keyform-size.set", v));
            patch.lineEnabled().ifPresent(v -> invoke(mod, "cubism.onionskin.modeling.line-enabled.set", v));
            patch.modelingColor().ifPresent(v -> invoke(mod, "cubism.onionskin.modeling.color.set", toAwtColor(v)));
        }

        private void applyAnimationPatch(final Object setting, final OnionSkinSettingsPatch patch) {
            final Object anim = invoke(setting, "cubism.onionskin.setting.animation");
            patch.showWhilePlaying()
                    .ifPresent(v -> invoke(anim, "cubism.onionskin.animation.show-while-playing.set", v));
            patch.displayInFront().ifPresent(v -> invoke(anim, "cubism.onionskin.animation.show-in-front.set", v));
            patch.displayTarget()
                    .ifPresent(v -> invoke(anim, "cubism.onionskin.animation.target.set", toHostTarget(v)));
            patch.frameInterval().ifPresent(v -> invoke(anim, "cubism.onionskin.animation.frame-interval.set", v));
            patch.offsetX().ifPresent(v -> invoke(anim, "cubism.onionskin.animation.offset-x.set", v));
            patch.offsetY().ifPresent(v -> invoke(anim, "cubism.onionskin.animation.offset-y.set", v));
            applyFrameSidePatch(
                    invoke(anim, "cubism.onionskin.animation.before-frame"),
                    patch.pastFrameCount(),
                    patch.pastOpacityDropOff(),
                    patch.pastTintColor());
            applyFrameSidePatch(
                    invoke(anim, "cubism.onionskin.animation.after-frame"),
                    patch.futureFrameCount(),
                    patch.futureOpacityDropOff(),
                    patch.futureTintColor());
        }

        private void applyFormAnimationPatch(final Object setting, final OnionSkinSettingsPatch patch) {
            final Object form = invoke(setting, "cubism.onionskin.setting.form-animation");
            patch.showWhilePlaying()
                    .ifPresent(v -> invoke(form, "cubism.onionskin.form-animation.show-while-playing.set", v));
            patch.displayInFront().ifPresent(v -> invoke(form, "cubism.onionskin.form-animation.show-in-front.set", v));
            patch.offsetX().ifPresent(v -> invoke(form, "cubism.onionskin.form-animation.offset-x.set", v));
            patch.offsetY().ifPresent(v -> invoke(form, "cubism.onionskin.form-animation.offset-y.set", v));
            applyFrameSidePatch(
                    invoke(form, "cubism.onionskin.form-animation.before-frame"),
                    patch.pastFrameCount(),
                    patch.pastOpacityDropOff(),
                    patch.pastTintColor());
            applyFrameSidePatch(
                    invoke(form, "cubism.onionskin.form-animation.after-frame"),
                    patch.futureFrameCount(),
                    patch.futureOpacityDropOff(),
                    patch.futureTintColor());
        }

        private void applyFrameSidePatch(
                final Object side,
                final Optional<Float> count,
                final Optional<Integer> dropOff,
                final Optional<OnionSkinColor> color) {
            count.ifPresent(v -> invoke(side, "cubism.onionskin.frame-side.count.set", v));
            dropOff.ifPresent(v -> invoke(side, "cubism.onionskin.frame-side.alpha-level.set", v));
            color.ifPresent(v -> invoke(side, "cubism.onionskin.frame-side.color.set", toAwtColor(v)));
        }

        private Object toHostTarget(final OnionSkinDisplayTarget target) {
            final Object[] values = (Object[]) invoke(null, "cubism.onionskin.animation.target-enum.values");
            return switch (target) {
                case ALL_FRAMES -> values[0];
                case KEYFRAMES_ONLY -> values[1];
                case ONION_SKIN_MARKERS -> values[2];
            };
        }

        private static OnionSkinDisplayTarget fromHostTarget(final Object hostEnum) {
            if (hostEnum instanceof Enum<?> e) {
                return switch (e.ordinal()) {
                    case 1 -> OnionSkinDisplayTarget.KEYFRAMES_ONLY;
                    case 2 -> OnionSkinDisplayTarget.ONION_SKIN_MARKERS;
                    default -> OnionSkinDisplayTarget.ALL_FRAMES;
                };
            }
            return OnionSkinDisplayTarget.ALL_FRAMES;
        }

        private static OnionSkinColor toSdkColor(final Color color) {
            if (color == null) {
                return OnionSkinColor.rgb(255, 255, 255);
            }
            return new OnionSkinColor(color.getRed(), color.getGreen(), color.getBlue(), color.getAlpha());
        }

        private static Color toAwtColor(final OnionSkinColor color) {
            return new Color(color.red(), color.green(), color.blue(), color.alpha());
        }

        private List<Integer> readMarkerFrames(final Object sceneSource) {
            final Object raw = invoke(sceneSource, "cubism.onionskin.scene-source.markers.get");
            if (!(raw instanceof List<?> list)) {
                return List.of();
            }
            final List<Integer> frames = new ArrayList<>(list.size());
            for (final Object item : list) {
                if (item instanceof Integer value) {
                    frames.add(value);
                }
            }
            return frames.stream().distinct().sorted().toList();
        }

        private Object requireActiveSceneSource() {
            if (!markersAuthorized()) {
                throw new UnsupportedOperationException("Onion Skin marker operations are unavailable");
            }
            final Object sceneSource = activeSceneSource();
            if (sceneSource == null) {
                throw new IllegalStateException("No active animation scene document");
            }
            return sceneSource;
        }

        private Object activeSceneSource() {
            final Object appCtrl = appControllerInstance();
            if (appCtrl == null) {
                return null;
            }
            final Object doc = invoke(appCtrl, "cubism.onionskin.app-ctrl.current-document");
            if (doc == null || !resolver.isInstance("cubism.onionskin.scene-document.class", doc)) {
                return null;
            }
            return invoke(doc, "cubism.onionskin.scene-document.scene-source");
        }

        private Integer activeSceneCurrentFrame(final Object sceneSource) {
            final Object instancesObj = invoke(sceneSource, "cubism.onionskin.scene-source.scene-instances");
            if (!(instancesObj instanceof List<?> instances) || instances.isEmpty()) {
                return null;
            }
            for (final Object instance : instances) {
                if (instance != null && resolver.isInstance("cubism.onionskin.scene-instance.class", instance)) {
                    final Object time = invoke(instance, "cubism.onionskin.scene-instance.current-time");
                    if (time != null) {
                        final Object frame = invoke(time, "cubism.onionskin.scene-time.frame");
                        if (frame instanceof Number n) {
                            return n.intValue();
                        }
                    }
                }
            }
            return null;
        }

        private Object appControllerInstance() {
            return invoke(null, "cubism.onionskin.app-ctrl.instance");
        }

        private Object kotlinUnit() {
            try {
                final Class<?> unitClass = loadHostClass(KOTLIN_UNIT);
                return unitClass.getField("INSTANCE").get(null);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Unable to load kotlin.Unit.INSTANCE", failure);
            }
        }

        private Class<?> loadHostClass(final String name) {
            try {
                return Class.forName(name, false, hostLoader);
            } catch (ClassNotFoundException failure) {
                throw new IllegalStateException("Missing host class: " + name, failure);
            }
        }

        private Object readField(final Object target, final String alias) {
            return target == null ? resolver.readStaticField(alias) : resolver.readField(alias, target);
        }

        private Object invoke(final Object target, final String alias, final Object... args) {
            return target == null ? resolver.invokeStatic(alias, args) : resolver.invoke(alias, target, args);
        }

        private boolean invokeBool(final Object target, final String alias) {
            return Boolean.TRUE.equals(invoke(target, alias));
        }

        private int invokeInt(final Object target, final String alias) {
            return ((Number) invoke(target, alias)).intValue();
        }

        private float invokeFloat(final Object target, final String alias) {
            return ((Number) invoke(target, alias)).floatValue();
        }
    }
}
