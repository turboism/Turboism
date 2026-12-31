package dev.turboism.validation.modelupdate;

import dev.turboism.validation.shared.reflect.ProbeReflect;
import java.awt.Component;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Opt-in, validation-only experiment: memoize confirmed uniform locations within
 * one display, never across frames. The separate opt-in value experiment may also
 * omit confirmed exact scalar/single-matrix duplicates. Draws, buffer writes and
 * error queries are never omitted. No per-call timers are added. This is not a
 * production GL decorator: shared-context writers require separate admission.
 */
final class UniformLocationTrial implements InvocationHandler, AutoCloseable {
    private final Object downstream, pipeline;
    private final Class<?> api;
    private final Method contextGetter;
    private final UniformLocationCache cache = new UniformLocationCache(4096);
    private final UniformValueCache values = new UniformValueCache(4096);
    private final boolean shadow;
    private volatile boolean enabled, valuesEnabled;
    private long uniformWrites, nativeUniformWrites, skippedUniformWrites;
    private Component drawable;
    private Method getGl, setGl, removeListener;
    private Object beforeListener, afterListener;
    private volatile boolean capturePending;
    private FrameReadback captured;
    private Throwable captureFailure;
    private long queries,
            nativeQueries,
            skippedQueries,
            shadowQueries,
            shadowMismatches,
            glErrors,
            failures,
            draws,
            frames,
            completedFrames;
    private boolean inDisplay;

    UniformLocationTrial(Class<?> api, Object downstream, boolean shadow) throws Exception {
        if (!api.isInterface() || !api.isInstance(downstream))
            throw new IllegalArgumentException("invalid GL interface");
        this.downstream = downstream;
        this.api = api;
        this.shadow = shadow;
        contextGetter = ProbeReflect.publicMethod(api, "getContext");
        pipeline = Proxy.newProxyInstance(api.getClassLoader(), new Class<?>[] {api}, this);
    }

    static UniformLocationTrial attach(Component drawable, boolean shadow) throws Exception {
        ClassLoader loader = drawable.getClass().getClassLoader();
        Class<?> auto = ProbeReflect.loadClass("com.jogamp.opengl.GLAutoDrawable", false, loader);
        Class<?> gl = ProbeReflect.loadClass("com.jogamp.opengl.GL", false, loader);
        Class<?> api = ProbeReflect.loadClass("com.jogamp.opengl.GL3", false, loader);
        Class<?> listener = ProbeReflect.loadClass("com.jogamp.opengl.GLEventListener", false, loader);
        Method get = ProbeReflect.publicMethod(auto, "getGL"), set = ProbeReflect.publicMethod(auto, "setGL", gl);
        UniformLocationTrial trial = new UniformLocationTrial(api, ProbeReflect.invoke(get, drawable), shadow);
        trial.drawable = drawable;
        trial.getGl = get;
        trial.setGl = set;
        trial.removeListener = ProbeReflect.publicMethod(auto, "removeGLEventListener", listener);
        trial.beforeListener = trial.listener(loader, listener, true);
        trial.afterListener = trial.listener(loader, listener, false);
        try {
            set.invoke(drawable, trial.pipeline);
            if (ProbeReflect.invoke(get, drawable) != trial.pipeline)
                throw new IllegalStateException("GL trial not installed");
            ProbeReflect.publicMethod(auto, "addGLEventListener", int.class, listener)
                    .invoke(drawable, 0, trial.beforeListener);
            ProbeReflect.publicMethod(auto, "addGLEventListener", listener).invoke(drawable, trial.afterListener);
            return trial;
        } catch (Throwable failure) {
            trial.close();
            throw failure;
        }
    }

    private Object listener(ClassLoader loader, Class<?> api, boolean before) {
        return Proxy.newProxyInstance(loader, new Class<?>[] {api}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) return objectMethod(proxy, method, args);
            if (method.getName().equals("display")) {
                if (args == null || args[0] != drawable) {
                    cache.fault();
                    failures++;
                    return null;
                }
                if (before) beginFrame();
                else endFrame();
            } else if (method.getName().equals("dispose")) endFrame();
            return null;
        });
    }

    void setEnabled(boolean value) {
        cache.end();
        values.end();
        enabled = value;
    }

    void setValuesEnabled(boolean value) {
        values.end();
        valuesEnabled = value;
    }

    void beginFrame() throws Exception {
        if (inDisplay) {
            cache.fault();
            values.fault();
            failures++;
        }
        inDisplay = true;
        frames++;
        if (enabled) {
            Object context = ProbeReflect.invoke(contextGetter, downstream);
            cache.begin(context);
            if (valuesEnabled) values.begin(context);
            else values.end();
        } else {
            cache.end();
            values.end();
        }
    }

    void endFrame() {
        if (inDisplay) {
            completedFrames++;
            inDisplay = false;
        }
        cache.end();
        values.end();
    }

    Object wrapped() {
        return pipeline;
    }

    void requestReadback() {
        captured = null;
        captureFailure = null;
        capturePending = true;
    }

    FrameReadback takeReadback() {
        if (captureFailure != null || captured == null) {
            throw new IllegalStateException("native GL frame readback unavailable", captureFailure);
        }
        FrameReadback result = captured;
        captured = null;
        if (result.distinctPixels() < 2)
            throw new IllegalStateException("uniform/blank framebuffer is not valid parity evidence");
        return result;
    }

    private int packInteger(int key) throws Exception {
        int[] value = new int[1];
        ProbeReflect.publicMethod(api, "glGetIntegerv", int.class, int[].class, int.class)
                .invoke(downstream, key, value, 0);
        return value[0];
    }

    private void capture(Object[] args) {
        capturePending = false;
        try {
            if (args == null || args.length != 7 || !(args[6] instanceof java.nio.Buffer buffer)) {
                throw new IllegalStateException("readback uses unsupported overload");
            }
            captured = FrameReadback.capture(
                    buffer,
                    (Integer) args[2],
                    (Integer) args[3],
                    (Integer) args[4],
                    (Integer) args[5],
                    packInteger(3330),
                    packInteger(3333),
                    packInteger(3332),
                    packInteger(3331));
        } catch (Throwable failure) {
            captureFailure = failure;
        }
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if (method.getDeclaringClass() == Object.class) return objectMethod(proxy, method, args);
        String name = method.getName();
        boolean query = name.equals("glGetUniformLocation")
                && args != null
                && args.length == 2
                && args[0] instanceof Integer
                && (args[1] == null || args[1] instanceof String);
        Object context = null;
        Integer cached = null;
        if (query) {
            queries++;
            if (enabled) {
                context = ProbeReflect.invoke(contextGetter, downstream);
                cached = cache.lookup(context, (Integer) args[0], (String) args[1]);
                if (cached != null && !shadow) {
                    skippedQueries++;
                    return cached;
                }
            }
            nativeQueries++;
        }
        if (name.equals("glLinkProgram") || name.equals("glProgramBinary") || name.equals("glDeleteProgram")) {
            if (args != null && args.length > 0 && args[0] instanceof Integer id) cache.invalidate(id);
            else cache.fault();
        }
        boolean uniformWrite = name.startsWith("glUniform");
        if (uniformWrite) uniformWrites++;
        if (enabled && valuesEnabled && observesUniformState(name)) {
            try {
                if (values.before(ProbeReflect.invoke(contextGetter, downstream), name, args) && uniformWrite) {
                    skippedUniformWrites++;
                    return null;
                }
            } catch (Throwable observationFailure) {
                values.fault();
                failures++; // Native invocation still executes.
            }
        }
        if (uniformWrite) nativeUniformWrites++;
        try {
            Object result = ProbeReflect.invoke(method, downstream, args);
            if (capturePending && name.equals("glReadPixels")) capture(args);
            if (query && enabled && result instanceof Integer location) {
                if (cached != null) {
                    shadowQueries++;
                    if (!cached.equals(location)) {
                        shadowMismatches++;
                        cache.fault();
                    }
                } else cache.queried(context, (Integer) args[0], (String) args[1], location);
            } else if (name.equals("glGetError") && result instanceof Integer error) {
                if (error != 0) glErrors++;
                cache.checkedError(error);
                values.checkedError(error);
            }
            if (name.equals("glDrawElements") || name.equals("glDrawArrays")) draws++;
            if (result == downstream
                    && name.startsWith("getGL")
                    && method.getReturnType().isInstance(proxy)) return proxy;
            return result;
        } catch (InvocationTargetException failure) {
            cache.fault();
            values.fault();
            failures++;
            throw failure.getCause();
        }
    }

    private static boolean observesUniformState(String name) {
        return name.startsWith("glUniform")
                || name.startsWith("glProgramUniform")
                || name.equals("glUseProgram")
                || name.equals("glLinkProgram")
                || name.equals("glProgramBinary")
                || name.equals("glDeleteProgram")
                || name.equals("glBindProgramPipeline")
                || name.equals("glActiveShaderProgram")
                || name.equals("glUseProgramStages");
    }

    private static Object objectMethod(Object proxy, Method method, Object[] args) {
        return switch (method.getName()) {
            case "equals" -> proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            case "toString" -> "TurboismValidationUniformLocationTrial";
            default -> throw new UnsupportedOperationException(method.getName());
        };
    }

    Map<String, Long> snapshot() {
        Map<String, Long> result = new LinkedHashMap<>(cache.snapshot());
        result.put("queries", queries);
        result.put("nativeQueries", nativeQueries);
        result.put("skippedQueries", skippedQueries);
        result.put("shadowQueries", shadowQueries);
        result.put("shadowMismatches", shadowMismatches);
        result.put("glErrors", glErrors);
        result.put("failures", failures);
        result.put("draws", draws);
        result.put("displayFrames", frames);
        result.put("completedDisplayFrames", completedFrames);
        result.put("uniformWrites", uniformWrites);
        result.put("nativeUniformWrites", nativeUniformWrites);
        result.put("skippedUniformWrites", skippedUniformWrites);
        values.snapshot().forEach((key, value) -> result.put("valueCache." + key, value));
        return result;
    }

    void requireValid() {
        if (queries == 0
                || draws == 0
                || failures != 0
                || glErrors != 0
                || shadowMismatches != 0
                || (shadow ? shadowQueries == 0 : skippedQueries == 0)) {
            throw new IllegalStateException("uniform trial invalid: " + snapshot());
        }
    }

    @Override
    public void close() throws Exception {
        enabled = false;
        valuesEnabled = false;
        cache.end();
        values.end();
        if (drawable == null) return;
        removeListener.invoke(drawable, beforeListener);
        removeListener.invoke(drawable, afterListener);
        if (ProbeReflect.invoke(getGl, drawable) != pipeline)
            throw new IllegalStateException("GL owner changed; not overwriting");
        setGl.invoke(drawable, downstream);
        if (ProbeReflect.invoke(getGl, drawable) != downstream) throw new IllegalStateException("GL restore failed");
        drawable = null;
    }
}
