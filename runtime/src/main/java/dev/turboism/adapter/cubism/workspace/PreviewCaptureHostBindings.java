package dev.turboism.adapter.cubism.workspace;

import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.nio.Buffer;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Per-class prebound declarative host handles for {@link PreviewCaptureHostOperations}, loaded
 * once per concrete host/JOGL class from {@code host-bindings/preview-capture.json}.
 */
final class PreviewCaptureHostBindings {
    /** Declarative host-binding table backing workspace chain and JOGL readback handles. */
    private static final String PREVIEW_CAPTURE_TABLE = "preview-capture";

    private static final AtomicLong DRAWABLE_BINDING_INITS = new AtomicLong();
    private static final AtomicLong GL_BINDING_INITS = new AtomicLong();

    private static final ReflectCaches.PerClassCache<DrawableBindings> DRAWABLE_BINDINGS =
            ReflectCaches.perClass(type -> {
                DRAWABLE_BINDING_INITS.incrementAndGet();
                return DrawableBindings.bind(type);
            });

    private static final ReflectCaches.PerClassCache<GlReadbackBindings> GL_READBACK_BINDINGS =
            ReflectCaches.perClass(type -> {
                GL_BINDING_INITS.incrementAndGet();
                return GlReadbackBindings.bind(type);
            });

    private static final ReflectCaches.PerClassCache<HostTypeBindings> HOST_TYPE_BINDINGS =
            ReflectCaches.perClass(HostTypeBindings::bind);

    private PreviewCaptureHostBindings() {}

    static DrawableBindings drawable(final Class<?> drawableClass) {
        return DRAWABLE_BINDINGS.get(drawableClass);
    }

    static GlReadbackBindings glReadback(final Class<?> glClass) {
        return GL_READBACK_BINDINGS.get(glClass);
    }

    static HostTypeBindings hostType(final Class<?> type) {
        return HOST_TYPE_BINDINGS.get(type);
    }

    /** Cold-init count of per-class GL readback bindings (for unit tests). */
    static long glBindingInitCount() {
        return GL_BINDING_INITS.get();
    }

    /** Cold-init count of per-class JOGL drawable bindings (for unit tests). */
    static long drawableBindingInitCount() {
        return DRAWABLE_BINDING_INITS.get();
    }

    private static MethodHandle safeOptionalVirtual(
            final HostTableHandleBinder binder, final Class<?> owner, final String bindingId, final MethodType shape) {
        try {
            return owner == null
                    ? binder.optionalVirtual(bindingId, shape)
                    : binder.optionalVirtual(owner, bindingId, shape);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static MethodHandle safeOptionalGetter(
            final HostTableHandleBinder binder, final Class<?> owner, final String bindingId, final MethodType shape) {
        try {
            return owner == null
                    ? binder.optionalGetter(bindingId, shape)
                    : binder.optionalGetter(owner, bindingId, shape);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    static final class DrawableBindings {
        private static final DrawableBindings EMPTY =
                new DrawableBindings(null, null, null, null, null, null, null, null, null, null);
        private static final MethodType VOID_OBJECT_OBJECT =
                MethodType.methodType(void.class, Object.class, Object.class);
        private static final MethodType OBJECT_OBJECT_OBJECT =
                MethodType.methodType(Object.class, Object.class, Object.class);
        private static final MethodType VOID_OBJECT = MethodType.methodType(void.class, Object.class);
        private static final MethodType BOOL_OBJECT_BOOL_OBJECT =
                MethodType.methodType(boolean.class, Object.class, boolean.class, Object.class);
        private static final MethodType OBJECT_OBJECT = MethodType.methodType(Object.class, Object.class);
        private static final MethodType INT_OBJECT = MethodType.methodType(int.class, Object.class);

        final Class<?> drawableType;
        final Class<?> runnableType;
        final Class<?> listenerType;
        final MethodHandle addGLEventListener;
        final MethodHandle removeGLEventListener;
        final MethodHandle display;
        final MethodHandle invoke;
        final MethodHandle getGL;
        final MethodHandle getSurfaceWidth;
        final MethodHandle getSurfaceHeight;

        private DrawableBindings(
                final Class<?> drawableType,
                final Class<?> runnableType,
                final Class<?> listenerType,
                final MethodHandle addGLEventListener,
                final MethodHandle removeGLEventListener,
                final MethodHandle display,
                final MethodHandle invoke,
                final MethodHandle getGL,
                final MethodHandle getSurfaceWidth,
                final MethodHandle getSurfaceHeight) {
            this.drawableType = drawableType;
            this.runnableType = runnableType;
            this.listenerType = listenerType;
            this.addGLEventListener = addGLEventListener;
            this.removeGLEventListener = removeGLEventListener;
            this.display = display;
            this.invoke = invoke;
            this.getGL = getGL;
            this.getSurfaceWidth = getSurfaceWidth;
            this.getSurfaceHeight = getSurfaceHeight;
        }

        boolean isAutoDrawable(final Object drawable) {
            return drawableType != null
                    && runnableType != null
                    && listenerType != null
                    && addGLEventListener != null
                    && removeGLEventListener != null
                    && display != null
                    && invoke != null
                    && drawableType.isInstance(drawable);
        }

        private static DrawableBindings bind(final Class<?> drawableClass) {
            try {
                final HostTableHandleBinder binder =
                        HostTableHandleBinder.forLoader(PREVIEW_CAPTURE_TABLE, drawableClass.getClassLoader());
                final Class<?> drawableType = binder.optionalClass("glAutoDrawable");
                final Class<?> runnableType = binder.optionalClass("glRunnable");
                final Class<?> listenerType = binder.optionalClass("glEventListener");
                return new DrawableBindings(
                        drawableType,
                        runnableType,
                        listenerType,
                        drawableType == null
                                ? null
                                : safeOptionalVirtual(
                                        binder, drawableType, "drawableAddGLEventListener", VOID_OBJECT_OBJECT),
                        drawableType == null
                                ? null
                                : safeOptionalVirtual(
                                        binder, drawableType, "drawableRemoveGLEventListener", OBJECT_OBJECT_OBJECT),
                        drawableType == null
                                ? null
                                : safeOptionalVirtual(binder, drawableType, "drawableDisplay", VOID_OBJECT),
                        drawableType == null
                                ? null
                                : safeOptionalVirtual(binder, drawableType, "drawableInvoke", BOOL_OBJECT_BOOL_OBJECT),
                        safeOptionalVirtual(binder, drawableClass, "drawableGetGl", OBJECT_OBJECT),
                        safeOptionalVirtual(binder, drawableClass, "drawableGetSurfaceWidth", INT_OBJECT),
                        safeOptionalVirtual(binder, drawableClass, "drawableGetSurfaceHeight", INT_OBJECT));
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return EMPTY;
            }
        }
    }

    static final class GlReadbackBindings {
        private static final MethodType INT_NOARG = MethodType.methodType(int.class);
        private static final MethodType INT_OBJECT = MethodType.methodType(int.class, Object.class);
        private static final MethodType VOID_OBJECT_INT = MethodType.methodType(void.class, Object.class, int.class);
        private static final MethodType INT_OBJECT_INT = MethodType.methodType(int.class, Object.class, int.class);
        private static final MethodType VOID_OBJECT_INT_INT =
                MethodType.methodType(void.class, Object.class, int.class, int.class);
        private static final MethodType VOID_OBJECT_INT_INTARRAY_INT =
                MethodType.methodType(void.class, Object.class, int.class, int[].class, int.class);
        private static final MethodType VOID_OBJECT_6INT_BUFFER = MethodType.methodType(
                void.class,
                Object.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                Buffer.class);
        private static final MethodType VOID_OBJECT_8INT_BUFFER = MethodType.methodType(
                void.class,
                Object.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                Buffer.class);
        private static final MethodType VOID_OBJECT_5INT =
                MethodType.methodType(void.class, Object.class, int.class, int.class, int.class, int.class, int.class);
        private static final MethodType VOID_OBJECT_10INT = MethodType.methodType(
                void.class,
                Object.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class);

        final MethodHandle glGetError;
        final MethodHandle glGetIntegerv;
        final MethodHandle glReadPixels;
        final MethodHandle glReadBuffer;
        final MethodHandle glGenFramebuffers;
        final MethodHandle glBindFramebuffer;
        final MethodHandle glGenTextures;
        final MethodHandle glBindTexture;
        final MethodHandle glTexImage2D;
        final MethodHandle glFramebufferTexture2D;
        final MethodHandle glBlitFramebuffer;
        final MethodHandle glCheckFramebufferStatus;
        final MethodHandle glDeleteFramebuffers;
        final MethodHandle glDeleteTextures;

        final int glFramebufferBinding;
        final int glColorAttachment0;
        final int glBack;
        final int glRgba;
        final int glUnsignedByte;
        final int glReadBufferConst;
        final int glFramebuffer;
        final int glReadFramebuffer;
        final int glDrawFramebuffer;
        final int glTexture2d;
        final int glRgba8;
        final int glColorBufferBit;
        final int glNearest;
        final int glFramebufferComplete;
        final int glReadFramebufferBinding;
        final int glTextureBinding2d;

        private GlReadbackBindings(
                final MethodHandle glGetError,
                final MethodHandle glGetIntegerv,
                final MethodHandle glReadPixels,
                final MethodHandle glReadBuffer,
                final MethodHandle glGenFramebuffers,
                final MethodHandle glBindFramebuffer,
                final MethodHandle glGenTextures,
                final MethodHandle glBindTexture,
                final MethodHandle glTexImage2D,
                final MethodHandle glFramebufferTexture2D,
                final MethodHandle glBlitFramebuffer,
                final MethodHandle glCheckFramebufferStatus,
                final MethodHandle glDeleteFramebuffers,
                final MethodHandle glDeleteTextures,
                final int glFramebufferBinding,
                final int glColorAttachment0,
                final int glBack,
                final int glRgba,
                final int glUnsignedByte,
                final int glReadBufferConst,
                final int glFramebuffer,
                final int glReadFramebuffer,
                final int glDrawFramebuffer,
                final int glTexture2d,
                final int glRgba8,
                final int glColorBufferBit,
                final int glNearest,
                final int glFramebufferComplete,
                final int glReadFramebufferBinding,
                final int glTextureBinding2d) {
            this.glGetError = glGetError;
            this.glGetIntegerv = glGetIntegerv;
            this.glReadPixels = glReadPixels;
            this.glReadBuffer = glReadBuffer;
            this.glGenFramebuffers = glGenFramebuffers;
            this.glBindFramebuffer = glBindFramebuffer;
            this.glGenTextures = glGenTextures;
            this.glBindTexture = glBindTexture;
            this.glTexImage2D = glTexImage2D;
            this.glFramebufferTexture2D = glFramebufferTexture2D;
            this.glBlitFramebuffer = glBlitFramebuffer;
            this.glCheckFramebufferStatus = glCheckFramebufferStatus;
            this.glDeleteFramebuffers = glDeleteFramebuffers;
            this.glDeleteTextures = glDeleteTextures;
            this.glFramebufferBinding = glFramebufferBinding;
            this.glColorAttachment0 = glColorAttachment0;
            this.glBack = glBack;
            this.glRgba = glRgba;
            this.glUnsignedByte = glUnsignedByte;
            this.glReadBufferConst = glReadBufferConst;
            this.glFramebuffer = glFramebuffer;
            this.glReadFramebuffer = glReadFramebuffer;
            this.glDrawFramebuffer = glDrawFramebuffer;
            this.glTexture2d = glTexture2d;
            this.glRgba8 = glRgba8;
            this.glColorBufferBit = glColorBufferBit;
            this.glNearest = glNearest;
            this.glFramebufferComplete = glFramebufferComplete;
            this.glReadFramebufferBinding = glReadFramebufferBinding;
            this.glTextureBinding2d = glTextureBinding2d;
        }

        boolean supportsDefaultReadback() {
            return glGetIntegerv != null && glReadPixels != null && glReadBuffer != null;
        }

        boolean supportsFboResolve() {
            return glGenFramebuffers != null
                    && glBindFramebuffer != null
                    && glGenTextures != null
                    && glBindTexture != null
                    && glTexImage2D != null
                    && glFramebufferTexture2D != null
                    && glBlitFramebuffer != null
                    && glCheckFramebufferStatus != null
                    && glDeleteFramebuffers != null
                    && glDeleteTextures != null;
        }

        private static GlReadbackBindings bind(final Class<?> glClass) {
            final HostTableHandleBinder binder =
                    HostTableHandleBinder.forLoader(PREVIEW_CAPTURE_TABLE, glClass.getClassLoader());
            final MethodHandle readBuffer = firstNonNullHandle(
                    safeOptionalVirtual(binder, null, "gl2es3ReadBuffer", VOID_OBJECT_INT),
                    safeOptionalVirtual(binder, null, "gl2ReadBuffer", VOID_OBJECT_INT),
                    safeOptionalVirtual(binder, null, "glReadBuffer", VOID_OBJECT_INT));
            return new GlReadbackBindings(
                    safeOptionalVirtual(binder, null, "glGetError", INT_OBJECT),
                    safeOptionalVirtual(binder, null, "glGetIntegerv", VOID_OBJECT_INT_INTARRAY_INT),
                    safeOptionalVirtual(binder, null, "glReadPixels", VOID_OBJECT_6INT_BUFFER),
                    readBuffer,
                    safeOptionalVirtual(binder, null, "glGenFramebuffers", VOID_OBJECT_INT_INTARRAY_INT),
                    safeOptionalVirtual(binder, null, "glBindFramebuffer", VOID_OBJECT_INT_INT),
                    safeOptionalVirtual(binder, null, "glGenTextures", VOID_OBJECT_INT_INTARRAY_INT),
                    safeOptionalVirtual(binder, null, "glBindTexture", VOID_OBJECT_INT_INT),
                    safeOptionalVirtual(binder, null, "glTexImage2D", VOID_OBJECT_8INT_BUFFER),
                    safeOptionalVirtual(binder, null, "glFramebufferTexture2D", VOID_OBJECT_5INT),
                    safeOptionalVirtual(binder, null, "glBlitFramebuffer", VOID_OBJECT_10INT),
                    safeOptionalVirtual(binder, null, "glCheckFramebufferStatus", INT_OBJECT_INT),
                    safeOptionalVirtual(binder, null, "glDeleteFramebuffers", VOID_OBJECT_INT_INTARRAY_INT),
                    safeOptionalVirtual(binder, null, "glDeleteTextures", VOID_OBJECT_INT_INTARRAY_INT),
                    resolveConstant(binder, "constFramebufferBinding", 0x8CA6),
                    resolveConstant(binder, "constColorAttachment0", 0x8CE0),
                    resolveConstant(binder, "constBack", 0x0405),
                    resolveConstant(binder, "constRgba", 0x1908),
                    resolveConstant(binder, "constUnsignedByte", 0x1401),
                    resolveConstant(binder, "constReadBuffer", 0x0C02),
                    resolveConstant(binder, "constFramebuffer", 0x8D40),
                    resolveConstant(binder, "constReadFramebuffer", 0x8CA8),
                    resolveConstant(binder, "constDrawFramebuffer", 0x8CA9),
                    resolveConstant(binder, "constTexture2d", 0x0DE1),
                    resolveConstant(binder, "constRgba8", 0x8058),
                    resolveConstant(binder, "constColorBufferBit", 0x4000),
                    resolveConstant(binder, "constNearest", 0x2600),
                    resolveConstant(binder, "constFramebufferComplete", 0x8CD5),
                    resolveConstant(binder, "constReadFramebufferBinding", 0x8CAA),
                    resolveConstant(binder, "constTextureBinding2d", 0x8069));
        }

        private static MethodHandle firstNonNullHandle(
                final MethodHandle first, final MethodHandle second, final MethodHandle third) {
            if (first != null) return first;
            if (second != null) return second;
            return third;
        }

        private static int resolveConstant(
                final HostTableHandleBinder binder, final String bindingId, final int fallback) {
            final MethodHandle getter = safeOptionalGetter(binder, null, bindingId, INT_NOARG);
            if (getter == null) {
                return fallback;
            }
            try {
                return (int) getter.invokeExact();
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                return fallback;
            }
        }
    }

    static final class HostTypeBindings {
        private static final HostTypeBindings EMPTY =
                new HostTypeBindings(null, null, null, null, null, null, null, null, null);
        private static final MethodType OBJECT_OBJECT = MethodType.methodType(Object.class, Object.class);
        private static final MethodType VOID_OBJECT_BOOL =
                MethodType.methodType(void.class, Object.class, boolean.class);

        final MethodHandle appGetCompletePack;
        final MethodHandle completePackGetMainViewPanel;
        final MethodHandle sharedDrawableWrapperField;
        final MethodHandle wrapperGetSharedDrawable;
        final MethodHandle entitySetEnabled;
        final MethodHandle entitySetSkipDrawing;
        final MethodHandle entityGetChildren;
        final MethodHandle widgetGetJComponent;
        final MethodHandle menuItemGetJMenuItem;

        private HostTypeBindings(
                final MethodHandle appGetCompletePack,
                final MethodHandle completePackGetMainViewPanel,
                final MethodHandle sharedDrawableWrapperField,
                final MethodHandle wrapperGetSharedDrawable,
                final MethodHandle entitySetEnabled,
                final MethodHandle entitySetSkipDrawing,
                final MethodHandle entityGetChildren,
                final MethodHandle widgetGetJComponent,
                final MethodHandle menuItemGetJMenuItem) {
            this.appGetCompletePack = appGetCompletePack;
            this.completePackGetMainViewPanel = completePackGetMainViewPanel;
            this.sharedDrawableWrapperField = sharedDrawableWrapperField;
            this.wrapperGetSharedDrawable = wrapperGetSharedDrawable;
            this.entitySetEnabled = entitySetEnabled;
            this.entitySetSkipDrawing = entitySetSkipDrawing;
            this.entityGetChildren = entityGetChildren;
            this.widgetGetJComponent = widgetGetJComponent;
            this.menuItemGetJMenuItem = menuItemGetJMenuItem;
        }

        private static HostTypeBindings bind(final Class<?> type) {
            try {
                final HostTableHandleBinder binder =
                        HostTableHandleBinder.forLoader(PREVIEW_CAPTURE_TABLE, type.getClassLoader());
                final Class<?> sharedPanelClass = binder.optionalClass("sharedDrawablePanel");
                final MethodHandle sharedWrapperField = sharedPanelClass != null && sharedPanelClass == type
                        ? safeOptionalGetter(binder, type, "sharedDrawableWrapperField", OBJECT_OBJECT)
                        : null;
                return new HostTypeBindings(
                        safeOptionalVirtual(binder, type, "appGetCompletePack", OBJECT_OBJECT),
                        safeOptionalVirtual(binder, type, "completePackGetMainViewPanel", OBJECT_OBJECT),
                        sharedWrapperField,
                        safeOptionalVirtual(binder, type, "wrapperGetSharedDrawable", OBJECT_OBJECT),
                        safeOptionalVirtual(binder, type, "entitySetEnabled", VOID_OBJECT_BOOL),
                        safeOptionalVirtual(binder, type, "entitySetSkipDrawing", VOID_OBJECT_BOOL),
                        safeOptionalVirtual(binder, type, "entityGetChildren", OBJECT_OBJECT),
                        safeOptionalVirtual(binder, type, "widgetGetJComponent", OBJECT_OBJECT),
                        safeOptionalVirtual(binder, type, "menuItemGetJMenuItem", OBJECT_OBJECT));
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return EMPTY;
            }
        }
    }
}
