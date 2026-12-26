package dev.turboism.adapter.cubism.deformer;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.Window;
import java.lang.invoke.MethodType;

final class CanvasRefresh {
    private static final String CONTROLLER = "com/live2d/cubism/CEAppCtrl";
    private static final String INSTANCE = "access$get_instance$cp";
    private static final String PACK = "getCompletePack";
    private static final String REPAINT = "repaintCanvas";

    private CanvasRefresh() {}

    static Runnable bind(ClassLoader loader) {
        try {
            final var controller = HostHandles.load(loader, CONTROLLER);
            final var instance = HostHandles.unreflect(ReflectAccess.publicMethod(controller, INSTANCE))
                    .asType(MethodType.methodType(Object.class));
            final var getter = ReflectAccess.publicMethod(controller, PACK);
            final var pack = HostHandles.virtual(getter, MethodType.methodType(Object.class, Object.class));
            final var repaint = HostHandles.virtual(
                    ReflectAccess.publicMethod(getter.getReturnType(), REPAINT, boolean.class),
                    MethodType.methodType(void.class, Object.class, boolean.class));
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
