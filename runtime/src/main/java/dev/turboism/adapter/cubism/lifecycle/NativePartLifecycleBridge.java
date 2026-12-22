package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/** Static bridge called by the verified native part method instrumentation. */
public final class NativePartLifecycleBridge {

    static final String PART_SOURCE_CLASS_ALIAS = "cubism.editor-model.part-source.class";
    static final String PART_SOURCE_ID_ALIAS = "cubism.editor-model.part-source.id";
    static final String PART_ID_VALUE_ALIAS = "cubism.editor-model.part-id.value";
    static final String PART_FORM_CLASS_ALIAS = "cubism.editor-model.part-form.class";
    static final String PART_CURRENT_KEYFORM_ALIAS = "cubism.editor-model.part.current-keyform";
    static final String PART_SOURCE_ALIAS = "cubism.editor-model.part.source";
    static final String MODEL_PARTS_ALIAS = "cubism.editor-model.model.parts";
    static final String APP_INSTANCE_ALIAS = "cubism.editor-model.app-controller.instance";
    static final String APP_CURRENT_DOCUMENT_ALIAS = "cubism.editor-model.app-controller.current-document";
    static final String MODELING_DOCUMENT_CLASS_ALIAS = "cubism.editor-model.modeling-document.class";
    static final String DOCUMENT_MODEL_SOURCE_ALIAS = "cubism.editor-model.modeling-document.model-source";
    static final String MODEL_SOURCE_CURRENT_INSTANCE_ALIAS = "cubism.editor-model.model-source.current-instance";

    private static final AtomicReference<NativePartLifecycleBridge> INSTALLED = new AtomicReference<>();
    private static final ThreadLocal<ArrayDeque<NativeFrame>> NATIVE_FRAMES = ThreadLocal.withInitial(ArrayDeque::new);

    private final PartLifecycleCoordinator coordinator;
    private final CubismModelAccess modelAccess;
    private final Function<Object, PartId> sourceIdResolver;
    private final Function<Object, PartId> formIdResolver;

    public NativePartLifecycleBridge(
            final PartLifecycleCoordinator coordinator,
            final CubismModelAccess modelAccess,
            final VerifiedMemberResolver resolver) {
        this(
                coordinator,
                modelAccess,
                source -> resolveSourceId(Objects.requireNonNull(resolver, "resolver"), source),
                form -> resolveFormId(Objects.requireNonNull(resolver, "resolver"), form));
    }

    public NativePartLifecycleBridge(
            final PartLifecycleCoordinator coordinator,
            final CubismModelAccess modelAccess,
            final Function<Object, PartId> sourceIdResolver,
            final Function<Object, PartId> formIdResolver) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.modelAccess = Objects.requireNonNull(modelAccess, "modelAccess");
        this.sourceIdResolver = Objects.requireNonNull(sourceIdResolver, "sourceIdResolver");
        this.formIdResolver = Objects.requireNonNull(formIdResolver, "formIdResolver");
    }

    /** Publishes the bridge instance the injected native part instrumentation calls into. */
    public static void install(final NativePartLifecycleBridge bridge) {
        INSTALLED.set(Objects.requireNonNull(bridge, "bridge"));
    }

    /** Clears the installed bridge only if {@code bridge} is still the current one. */
    public static void uninstall(final NativePartLifecycleBridge bridge) {
        INSTALLED.compareAndSet(bridge, null);
    }

    /** Entry injected into {@code ACParameterControllableSource#setLocalName(String)}. */
    public static String beforeNativeName(final Object source, final String requestedName) {
        final NativePartLifecycleBridge bridge = INSTALLED.get();
        PartLifecycleCoordinator.NativeInvocation invocation = null;
        String effectiveName = requestedName;
        if (bridge != null && source != null && bridge.coordinator.nativeWriteObservable()) {
            try {
                final PartId id = bridge.sourceIdResolver.apply(source);
                if (id != null) {
                    final Part part = bridge.modelAccess.active().parts().find(id);
                    invocation = bridge.coordinator.beginNativeName(part, requestedName);
                    effectiveName = invocation.effectiveName();
                }
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
            }
        }
        NATIVE_FRAMES.get().push(new NativeFrame(bridge, invocation));
        return effectiveName;
    }

    /** Entry injected into {@code CPartForm#setOpacity(float)} (Cubism 5.3+). */
    public static float beforeNativeOpacity(final Object form, final float requestedOpacity) {
        final NativePartLifecycleBridge bridge = INSTALLED.get();
        PartLifecycleCoordinator.NativeInvocation invocation = null;
        float effectiveOpacity = requestedOpacity;
        if (bridge != null && form != null && bridge.coordinator.nativeWriteObservable()) {
            try {
                final PartId id = bridge.formIdResolver.apply(form);
                if (id != null) {
                    final Part part = bridge.modelAccess.active().parts().find(id);
                    invocation = bridge.coordinator.beginNativeOpacity(part, requestedOpacity);
                    effectiveOpacity = invocation.effectiveOpacity();
                }
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
            }
        }
        NATIVE_FRAMES.get().push(new NativeFrame(bridge, invocation));
        return effectiveOpacity;
    }

    /** Normal return injected into verified native part mutation methods. */
    public static void afterNative() {
        completeNativeFrame(true);
    }

    /** Exceptional return injected into verified native part mutation methods. */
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

    private static PartId resolveSourceId(final VerifiedMemberResolver resolver, final Object source) {
        if (!resolver.isInstance(PART_SOURCE_CLASS_ALIAS, source)) {
            return null;
        }
        final Object id = resolver.invoke(PART_SOURCE_ID_ALIAS, source);
        if (id == null) {
            return null;
        }
        final Object raw = resolver.invoke(PART_ID_VALUE_ALIAS, id);
        return raw instanceof String value && !value.isBlank() ? new PartId(value) : null;
    }

    @SuppressWarnings("ReferenceEquality")
    private static PartId resolveFormId(final VerifiedMemberResolver resolver, final Object form) {
        if (!resolver.hasAlias(PART_FORM_CLASS_ALIAS)
                || !resolver.hasAlias(PART_CURRENT_KEYFORM_ALIAS)
                || !resolver.isInstance(PART_FORM_CLASS_ALIAS, form)) {
            return null;
        }
        final Object app = resolver.invokeStatic(APP_INSTANCE_ALIAS);
        final Object document = app == null ? null : resolver.invoke(APP_CURRENT_DOCUMENT_ALIAS, app);
        if (document == null || !resolver.isInstance(MODELING_DOCUMENT_CLASS_ALIAS, document)) {
            return null;
        }
        final Object modelSource = resolver.invoke(DOCUMENT_MODEL_SOURCE_ALIAS, document);
        final Object model =
                modelSource == null ? null : resolver.invoke(MODEL_SOURCE_CURRENT_INSTANCE_ALIAS, modelSource);
        if (model == null) {
            return null;
        }
        final Object rawParts = resolver.invoke(MODEL_PARTS_ALIAS, model);
        if (!(rawParts instanceof List<?> parts)) {
            return null;
        }
        for (Object part : parts) {
            if (part == null) {
                continue;
            }
            if (resolver.invoke(PART_CURRENT_KEYFORM_ALIAS, part) == form) {
                final Object partSource = resolver.invoke(PART_SOURCE_ALIAS, part);
                return resolveSourceId(resolver, partSource);
            }
        }
        return null;
    }

    private record NativeFrame(
            NativePartLifecycleBridge bridge, PartLifecycleCoordinator.NativeInvocation invocation) {}
}
