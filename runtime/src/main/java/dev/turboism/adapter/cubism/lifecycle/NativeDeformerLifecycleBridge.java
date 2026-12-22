package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import java.util.ArrayDeque;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/** Static bridge called by the verified native deformer method instrumentation. */
public final class NativeDeformerLifecycleBridge {

    static final String DEFORMER_FORM_SOURCE_ALIAS = "cubism.editor-history.semantic.deformer-form.source";
    static final String WARP_SOURCE_CLASS_ALIAS = "cubism.editor-model.warp-source.class";
    static final String ROTATION_SOURCE_CLASS_ALIAS = "cubism.editor-model.rotation-source.class";
    static final String SOURCE_ID_ALIAS = "cubism.editor-model.parameter-controllable-source.id";
    static final String ID_VALUE_ALIAS = "cubism.editor-model.id.value";

    private static final AtomicReference<NativeDeformerLifecycleBridge> INSTALLED = new AtomicReference<>();
    private static final ThreadLocal<ArrayDeque<NativeFrame>> NATIVE_FRAMES = ThreadLocal.withInitial(ArrayDeque::new);

    private final DeformerLifecycleCoordinator coordinator;
    private final CubismModelAccess modelAccess;
    private final Function<Object, DeformerId> formIdResolver;
    private final Function<Object, DeformerId> sourceIdResolver;
    private final Function<Object, DeformerId> rotationSourceIdResolver;

    public NativeDeformerLifecycleBridge(
            final DeformerLifecycleCoordinator coordinator,
            final CubismModelAccess modelAccess,
            final VerifiedMemberResolver resolver) {
        this(
                coordinator,
                modelAccess,
                form -> resolveFormId(Objects.requireNonNull(resolver, "resolver"), form),
                source -> resolveSourceId(Objects.requireNonNull(resolver, "resolver"), source),
                source -> resolveRotationSourceId(Objects.requireNonNull(resolver, "resolver"), source));
    }

    public NativeDeformerLifecycleBridge(
            final DeformerLifecycleCoordinator coordinator,
            final CubismModelAccess modelAccess,
            final Function<Object, DeformerId> formIdResolver,
            final Function<Object, DeformerId> sourceIdResolver,
            final Function<Object, DeformerId> rotationSourceIdResolver) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.modelAccess = Objects.requireNonNull(modelAccess, "modelAccess");
        this.formIdResolver = Objects.requireNonNull(formIdResolver, "formIdResolver");
        this.sourceIdResolver = Objects.requireNonNull(sourceIdResolver, "sourceIdResolver");
        this.rotationSourceIdResolver = Objects.requireNonNull(rotationSourceIdResolver, "rotationSourceIdResolver");
    }

    /** Publishes the bridge instance the injected native deformer instrumentation calls into. */
    public static void install(final NativeDeformerLifecycleBridge bridge) {
        INSTALLED.set(Objects.requireNonNull(bridge, "bridge"));
    }

    /** Clears the installed bridge only if {@code bridge} is still the current one. */
    public static void uninstall(final NativeDeformerLifecycleBridge bridge) {
        INSTALLED.compareAndSet(bridge, null);
    }

    /** Entry injected into {@code ACDeformerForm#setOpacity(float)}. */
    public static float beforeNativeOpacity(final Object form, final float requestedValue) {
        final NativeDeformerLifecycleBridge bridge = INSTALLED.get();
        DeformerLifecycleCoordinator.NativeInvocation invocation = null;
        float effectiveValue = requestedValue;
        if (bridge != null && form != null && bridge.coordinator.nativeWriteObservable()) {
            try {
                final DeformerId id = bridge.formIdResolver.apply(form);
                if (id != null) {
                    final Deformer deformer =
                            bridge.modelAccess.active().deformers().find(id);
                    invocation = bridge.coordinator.beginNativeOpacity(deformer, requestedValue);
                    effectiveValue = invocation.effectiveFloat();
                }
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
            }
        }
        NATIVE_FRAMES.get().push(new NativeFrame(bridge, invocation));
        return effectiveValue;
    }

    /** Entry injected into {@code ACParameterControllableSource#setVisible(boolean)}. */
    public static boolean beforeNativeVisible(final Object source, final boolean requestedValue) {
        final NativeDeformerLifecycleBridge bridge = INSTALLED.get();
        DeformerLifecycleCoordinator.NativeInvocation invocation = null;
        boolean effectiveValue = requestedValue;
        if (bridge != null && source != null && bridge.coordinator.nativeWriteObservable()) {
            try {
                final DeformerId id = bridge.sourceIdResolver.apply(source);
                if (id != null) {
                    final Deformer deformer =
                            bridge.modelAccess.active().deformers().find(id);
                    invocation = bridge.coordinator.beginNativeVisible(deformer, requestedValue);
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
        final NativeDeformerLifecycleBridge bridge = INSTALLED.get();
        DeformerLifecycleCoordinator.NativeInvocation invocation = null;
        boolean effectiveValue = requestedValue;
        if (bridge != null && source != null && bridge.coordinator.nativeWriteObservable()) {
            try {
                final DeformerId id = bridge.sourceIdResolver.apply(source);
                if (id != null) {
                    final Deformer deformer =
                            bridge.modelAccess.active().deformers().find(id);
                    invocation = bridge.coordinator.beginNativeLocked(deformer, requestedValue);
                    effectiveValue = invocation.effectiveFlag();
                }
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
            }
        }
        NATIVE_FRAMES.get().push(new NativeFrame(bridge, invocation));
        return effectiveValue;
    }

    /** Entry injected into {@code CRotationDeformerSource#setBaseAngle(float)}. */
    public static float beforeNativeBaseAngle(final Object source, final float requestedValue) {
        final NativeDeformerLifecycleBridge bridge = INSTALLED.get();
        DeformerLifecycleCoordinator.NativeInvocation invocation = null;
        float effectiveValue = requestedValue;
        if (bridge != null && source != null && bridge.coordinator.nativeWriteObservable()) {
            try {
                final DeformerId id = bridge.rotationSourceIdResolver.apply(source);
                if (id != null) {
                    final Deformer deformer =
                            bridge.modelAccess.active().deformers().find(id);
                    if (deformer instanceof RotationDeformer rotation) {
                        invocation = bridge.coordinator.beginNativeBaseAngle(rotation, requestedValue);
                        effectiveValue = invocation.effectiveFloat();
                    }
                }
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
            }
        }
        NATIVE_FRAMES.get().push(new NativeFrame(bridge, invocation));
        return effectiveValue;
    }

    /** Normal return injected into verified native deformer mutation methods. */
    public static void afterNative() {
        completeNativeFrame(true);
    }

    /** Exceptional return injected into verified native deformer mutation methods. */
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

    private static DeformerId resolveFormId(final VerifiedMemberResolver resolver, final Object form) {
        if (!resolver.hasAlias(DEFORMER_FORM_SOURCE_ALIAS)) {
            return null;
        }
        final Object source = resolver.invoke(DEFORMER_FORM_SOURCE_ALIAS, form);
        return resolveSourceId(resolver, source);
    }

    private static DeformerId resolveSourceId(final VerifiedMemberResolver resolver, final Object source) {
        if (!resolver.isInstance(WARP_SOURCE_CLASS_ALIAS, source)
                && !resolver.isInstance(ROTATION_SOURCE_CLASS_ALIAS, source)) {
            return null;
        }
        return readId(resolver, source);
    }

    private static DeformerId resolveRotationSourceId(final VerifiedMemberResolver resolver, final Object source) {
        if (!resolver.isInstance(ROTATION_SOURCE_CLASS_ALIAS, source)) {
            return null;
        }
        return readId(resolver, source);
    }

    private static DeformerId readId(final VerifiedMemberResolver resolver, final Object source) {
        final Object id = resolver.invoke(SOURCE_ID_ALIAS, source);
        if (id == null) {
            return null;
        }
        final Object raw = resolver.invoke(ID_VALUE_ALIAS, id);
        return raw instanceof String value && !value.isBlank() ? new DeformerId(value) : null;
    }

    private record NativeFrame(
            NativeDeformerLifecycleBridge bridge, DeformerLifecycleCoordinator.NativeInvocation invocation) {}
}
