package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Drawable;
import java.util.ArrayDeque;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/** Static bridge called by the verified native drawable method instrumentation. */
public final class NativeDrawableLifecycleBridge {

    static final String ART_MESH_FORM_CLASS_ALIAS = "cubism.editor-history.semantic.art-mesh-form.class";
    static final String ART_MESH_FORM_SOURCE_ALIAS = "cubism.editor-history.semantic.art-mesh-form.source";
    static final String ART_MESH_SOURCE_CLASS_ALIAS = "cubism.editor-model.art-mesh-source.class";
    static final String SOURCE_ID_ALIAS = "cubism.editor-model.parameter-controllable-source.id";
    static final String ID_VALUE_ALIAS = "cubism.editor-model.id.value";

    private static final AtomicReference<NativeDrawableLifecycleBridge> INSTALLED = new AtomicReference<>();
    private static final ThreadLocal<ArrayDeque<NativeFrame>> NATIVE_FRAMES = ThreadLocal.withInitial(ArrayDeque::new);

    private final DrawableLifecycleCoordinator coordinator;
    private final CubismModelAccess modelAccess;
    private final Function<Object, ArtMeshId> formIdResolver;
    private final Function<Object, ArtMeshId> sourceIdResolver;

    public NativeDrawableLifecycleBridge(
            final DrawableLifecycleCoordinator coordinator,
            final CubismModelAccess modelAccess,
            final VerifiedMemberResolver resolver) {
        this(
                coordinator,
                modelAccess,
                form -> resolveFormId(Objects.requireNonNull(resolver, "resolver"), form),
                source -> resolveSourceId(Objects.requireNonNull(resolver, "resolver"), source));
    }

    public NativeDrawableLifecycleBridge(
            final DrawableLifecycleCoordinator coordinator,
            final CubismModelAccess modelAccess,
            final Function<Object, ArtMeshId> formIdResolver,
            final Function<Object, ArtMeshId> sourceIdResolver) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.modelAccess = Objects.requireNonNull(modelAccess, "modelAccess");
        this.formIdResolver = Objects.requireNonNull(formIdResolver, "formIdResolver");
        this.sourceIdResolver = Objects.requireNonNull(sourceIdResolver, "sourceIdResolver");
    }

    /** Publishes the bridge instance the injected native drawable instrumentation calls into. */
    public static void install(final NativeDrawableLifecycleBridge bridge) {
        INSTALLED.set(Objects.requireNonNull(bridge, "bridge"));
    }

    /** Clears the installed bridge only if {@code bridge} is still the current one. */
    public static void uninstall(final NativeDrawableLifecycleBridge bridge) {
        INSTALLED.compareAndSet(bridge, null);
    }

    /** Entry injected into {@code ACDrawableForm#setOpacity(float)}. */
    public static float beforeNativeOpacity(final Object form, final float requestedValue) {
        final NativeDrawableLifecycleBridge bridge = INSTALLED.get();
        DrawableLifecycleCoordinator.NativeInvocation invocation = null;
        float effectiveValue = requestedValue;
        if (bridge != null && form != null && bridge.coordinator.nativeWriteObservable()) {
            try {
                final ArtMeshId id = bridge.formIdResolver.apply(form);
                if (id != null) {
                    final Drawable drawable =
                            bridge.modelAccess.active().drawables().find(id);
                    invocation = bridge.coordinator.beginNativeOpacity(drawable, requestedValue);
                    effectiveValue = invocation.effectiveFloat();
                }
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Native ingress must fail open when model identity or lifecycle state is unavailable.
            }
        }
        NATIVE_FRAMES.get().push(new NativeFrame(bridge, invocation));
        return effectiveValue;
    }

    /** Entry injected into {@code ACParameterControllableSource#setVisible(boolean)}. */
    public static boolean beforeNativeVisible(final Object source, final boolean requestedValue) {
        final NativeDrawableLifecycleBridge bridge = INSTALLED.get();
        DrawableLifecycleCoordinator.NativeInvocation invocation = null;
        boolean effectiveValue = requestedValue;
        if (bridge != null && source != null && bridge.coordinator.nativeWriteObservable()) {
            try {
                final ArtMeshId id = bridge.sourceIdResolver.apply(source);
                if (id != null) {
                    final Drawable drawable =
                            bridge.modelAccess.active().drawables().find(id);
                    invocation = bridge.coordinator.beginNativeVisible(drawable, requestedValue);
                    effectiveValue = invocation.effectiveFlag();
                }
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
            }
        }
        NATIVE_FRAMES.get().push(new NativeFrame(bridge, invocation));
        return effectiveValue;
    }

    /** Entry injected into {@code ACParameterControllableSource#setLocked(boolean)}. */
    public static boolean beforeNativeLocked(final Object source, final boolean requestedValue) {
        final NativeDrawableLifecycleBridge bridge = INSTALLED.get();
        DrawableLifecycleCoordinator.NativeInvocation invocation = null;
        boolean effectiveValue = requestedValue;
        if (bridge != null && source != null && bridge.coordinator.nativeWriteObservable()) {
            try {
                final ArtMeshId id = bridge.sourceIdResolver.apply(source);
                if (id != null) {
                    final Drawable drawable =
                            bridge.modelAccess.active().drawables().find(id);
                    invocation = bridge.coordinator.beginNativeLocked(drawable, requestedValue);
                    effectiveValue = invocation.effectiveFlag();
                }
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
            }
        }
        NATIVE_FRAMES.get().push(new NativeFrame(bridge, invocation));
        return effectiveValue;
    }

    /** Normal return injected into verified native drawable mutation methods. */
    public static void afterNative() {
        completeNativeFrame(true);
    }

    /** Exceptional return injected into verified native drawable mutation methods. */
    public static void failedNative() {
        completeNativeFrame(false);
    }

    private static void completeNativeFrame(final boolean succeeded) {
        final ArrayDeque<NativeFrame> frames = NATIVE_FRAMES.get();
        final NativeFrame frame = frames.poll();
        if (frame == null || frame.bridge() == null || frame.invocation() == null) {
            return;
        }
        try {
            frame.bridge().coordinator.completeNative(frame.invocation(), succeeded);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
        }
    }

    private static ArtMeshId resolveFormId(final VerifiedMemberResolver resolver, final Object form) {
        if (!resolver.isInstance(ART_MESH_FORM_CLASS_ALIAS, form)) {
            return null;
        }
        final Object source = resolver.invoke(ART_MESH_FORM_SOURCE_ALIAS, form);
        return resolveSourceId(resolver, source);
    }

    private static ArtMeshId resolveSourceId(final VerifiedMemberResolver resolver, final Object source) {
        if (!resolver.isInstance(ART_MESH_SOURCE_CLASS_ALIAS, source)) {
            return null;
        }
        final Object id = resolver.invoke(SOURCE_ID_ALIAS, source);
        if (id == null) {
            return null;
        }
        final Object raw = resolver.invoke(ID_VALUE_ALIAS, id);
        return raw instanceof String value && !value.isBlank() ? new ArtMeshId(value) : null;
    }

    private record NativeFrame(
            NativeDrawableLifecycleBridge bridge, DrawableLifecycleCoordinator.NativeInvocation invocation) {}
}
