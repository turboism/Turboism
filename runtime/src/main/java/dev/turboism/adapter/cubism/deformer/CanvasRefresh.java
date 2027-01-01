package dev.turboism.adapter.cubism.deformer;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.awt.Window;
import java.lang.invoke.MethodType;

final class CanvasRefresh {
    private static final String TABLE = "canvas-refresh";

    private CanvasRefresh() {}

    static Runnable bind(ClassLoader loader) {
        try {
            final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, loader);
            final var instance = binder.staticCall("instance", MethodType.methodType(Object.class));
            final var pack = binder.virtual("getCompletePack", MethodType.methodType(Object.class, Object.class));
            final var repaint =
                    binder.virtual("repaintCanvas", MethodType.methodType(void.class, Object.class, boolean.class));
            return () -> {
                try {
                    final Object app = instance.invokeExact();
                    if (app == null) return;
                    final Object active = pack.invokeExact(app);
                    if (active != null) repaint.invokeExact(active, true);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    repaintWindows();
                }
            };
        } catch (ReflectiveOperationException unavailable) {
            return CanvasRefresh::repaintWindows;
        }
    }

    private static void repaintWindows() {
        for (Window window : Window.getWindows()) {
            if (window.isShowing()) window.repaint();
        }
    }
}
