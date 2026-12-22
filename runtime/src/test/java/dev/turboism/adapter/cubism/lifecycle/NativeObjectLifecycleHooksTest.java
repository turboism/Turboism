package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.hook.DeformerHooks;
import dev.turboism.sdk.cubism.hook.DrawableHooks;
import dev.turboism.sdk.cubism.hook.PartHooks;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.test.Stubs;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * End-to-end bytecode transformation and lifecycle tests for verified native drawable, deformer,
 * and part mutation hooks, including synchronous Before transforms, intercept permission gating,
 * exception cleanup, and zero double-firing on SDK-initiated writes.
 */
class NativeObjectLifecycleHooksTest {

    @Test
    void drawableNativeHooksTransformAndPublishAndDeduplicateSdkWrites() throws Exception {
        final DrawableLifecycleCoordinator coordinator = new DrawableLifecycleCoordinator();
        final List<String> events = Collections.synchronizedList(new ArrayList<>());
        final AtomicReference<Float> opacityState = new AtomicReference<>(1.0f);
        final AtomicBoolean visibleState = new AtomicBoolean(true);
        final AtomicBoolean lockedState = new AtomicBoolean(false);
        final ArtMeshId meshId = new ArtMeshId("ArtMeshBody");
        final Drawable drawable = fakeDrawable(meshId, opacityState, visibleState, lockedState);
        final CubismModelAccess access = modelAccess(Map.of(meshId, drawable), Map.of(), Map.of());

        coordinator.register(new DrawableLifecycleCoordinator.PluginHooks(
                Stubs.pluginDescriptor("drawable.interceptor"),
                List.of(new DrawableHooks() {
                    @Override
                    public float beforeSetDrawableOpacity(final Drawable d, final float requested) {
                        events.add("before-opacity:" + requested);
                        return Math.min(requested, 0.5f);
                    }

                    @Override
                    public void onDrawableOpacityChanged(final Drawable d, final float oldValue, final float newValue) {
                        events.add("on-opacity:" + oldValue + "->" + newValue);
                    }

                    @Override
                    public void afterSetDrawableOpacity(final Drawable d, final float finalValue) {
                        events.add("after-opacity:" + finalValue);
                    }

                    @Override
                    public boolean beforeSetDrawableVisible(final Drawable d, final boolean requested) {
                        events.add("before-visible:" + requested);
                        return requested;
                    }

                    @Override
                    public void onDrawableVisibilityChanged(
                            final Drawable d, final boolean oldValue, final boolean newValue) {
                        events.add("on-visible:" + oldValue + "->" + newValue);
                    }

                    @Override
                    public void afterSetDrawableVisible(final Drawable d, final boolean finalValue) {
                        events.add("after-visible:" + finalValue);
                    }

                    @Override
                    public boolean beforeSetDrawableLocked(final Drawable d, final boolean requested) {
                        events.add("before-locked:" + requested);
                        return true;
                    }

                    @Override
                    public void onDrawableLockChanged(
                            final Drawable d, final boolean oldValue, final boolean newValue) {
                        events.add("on-locked:" + oldValue + "->" + newValue);
                    }

                    @Override
                    public void afterSetDrawableLocked(final Drawable d, final boolean finalValue) {
                        events.add("after-locked:" + finalValue);
                    }
                }),
                noopLogger(),
                true,
                true));
        // Observer-only plugin must not rewrite values.
        coordinator.register(new DrawableLifecycleCoordinator.PluginHooks(
                Stubs.pluginDescriptor("drawable.observer"),
                List.of(new DrawableHooks() {
                    @Override
                    public float beforeSetDrawableOpacity(final Drawable d, final float requested) {
                        events.add("forbidden-intercept");
                        return 0.0f;
                    }
                }),
                noopLogger(),
                false,
                true));

        final DrawableNativeMethodTransformer transformer = new DrawableNativeMethodTransformer(
                internal(NativeDrawableForm.class),
                "setOpacity",
                "(F)V",
                internal(NativeControllableSource.class),
                "setVisible",
                "(Z)V",
                "setLocked",
                "(Z)V",
                null);
        final InstrumentedLoader loader = new InstrumentedLoader(transformer);
        final Class<?> formClass = loader.loadTransformed(NativeDrawableForm.class);
        final Class<?> sourceClass = loader.loadTransformed(NativeControllableSource.class);
        final Object form =
                formClass.getDeclaredConstructor(AtomicReference.class).newInstance(opacityState);
        final Object source = sourceClass
                .getDeclaredConstructor(AtomicBoolean.class, AtomicBoolean.class)
                .newInstance(visibleState, lockedState);

        final NativeDrawableLifecycleBridge bridge =
                new NativeDrawableLifecycleBridge(coordinator, access, ignored -> meshId, ignored -> meshId);
        NativeDrawableLifecycleBridge.install(bridge);
        try {
            formClass.getMethod("setOpacity", float.class).invoke(form, 0.9f);
            sourceClass.getMethod("setVisible", boolean.class).invoke(source, false);
            sourceClass.getMethod("setLocked", boolean.class).invoke(source, false);
            coordinator.awaitIdle();

            assertEquals(0.5f, opacityState.get());
            assertEquals(false, visibleState.get());
            assertEquals(true, lockedState.get());
            assertTrue(events.contains("before-opacity:0.9"));
            assertTrue(events.contains("on-opacity:1.0->0.5"));
            assertTrue(events.contains("after-opacity:0.5"));
            assertTrue(events.contains("on-visible:true->false"));
            assertTrue(events.contains("on-locked:false->true"));
            assertEquals(
                    0, events.stream().filter("forbidden-intercept"::equals).count());

            // SDK-initiated write calling through the instrumented native method must NOT double-fire.
            events.clear();
            coordinator.setOpacity(drawable, 0.25f, value -> {
                try {
                    formClass.getMethod("setOpacity", float.class).invoke(form, value);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            coordinator.awaitIdle();
            assertEquals(
                    1,
                    events.stream().filter(e -> e.startsWith("before-opacity:")).count());
            assertEquals(
                    1, events.stream().filter(e -> e.startsWith("on-opacity:")).count());
            assertEquals(
                    1,
                    events.stream().filter(e -> e.startsWith("after-opacity:")).count());

            // Exceptional native return cleans up without publishing On/After.
            events.clear();
            assertThrows(
                    InvocationTargetException.class,
                    () -> formClass.getMethod("setOpacity", float.class).invoke(form, -1.0f));
            coordinator.awaitIdle();
            assertEquals(
                    1,
                    events.stream().filter(e -> e.startsWith("before-opacity:")).count());
            assertEquals(
                    0, events.stream().filter(e -> e.startsWith("on-opacity:")).count());
            assertEquals(
                    0,
                    events.stream().filter(e -> e.startsWith("after-opacity:")).count());
        } finally {
            NativeDrawableLifecycleBridge.uninstall(bridge);
            coordinator.close();
        }
    }

    @Test
    void deformerNativeHooksTransformAndPublishAndDeduplicateSdkWrites() throws Exception {
        final DeformerLifecycleCoordinator coordinator = new DeformerLifecycleCoordinator();
        final List<String> events = Collections.synchronizedList(new ArrayList<>());
        final AtomicReference<Float> opacityState = new AtomicReference<>(1.0f);
        final AtomicBoolean visibleState = new AtomicBoolean(true);
        final AtomicBoolean lockedState = new AtomicBoolean(false);
        final AtomicReference<Float> baseAngleState = new AtomicReference<>(0.0f);
        final DeformerId deformerId = new DeformerId("RotDeformerHead");
        final RotationDeformer rotation =
                fakeRotationDeformer(deformerId, opacityState, visibleState, lockedState, baseAngleState);
        final CubismModelAccess access = modelAccess(Map.of(), Map.of(deformerId, rotation), Map.of());

        coordinator.register(new DeformerLifecycleCoordinator.PluginHooks(
                Stubs.pluginDescriptor("deformer.interceptor"),
                List.of(new DeformerHooks() {
                    @Override
                    public float beforeSetDeformerOpacity(final Deformer d, final float requested) {
                        events.add("before-opacity:" + requested);
                        return requested * 0.5f;
                    }

                    @Override
                    public void onDeformerOpacityChanged(final Deformer d, final float oldValue, final float newValue) {
                        events.add("on-opacity:" + oldValue + "->" + newValue);
                    }

                    @Override
                    public void afterSetDeformerOpacity(final Deformer d, final float finalValue) {
                        events.add("after-opacity:" + finalValue);
                    }

                    @Override
                    public float beforeSetRotationDeformerBaseAngle(final RotationDeformer d, final float requested) {
                        events.add("before-angle:" + requested);
                        return requested + 15.0f;
                    }

                    @Override
                    public void onRotationDeformerBaseAngleChanged(
                            final RotationDeformer d, final float oldValue, final float newValue) {
                        events.add("on-angle:" + oldValue + "->" + newValue);
                    }

                    @Override
                    public void afterSetRotationDeformerBaseAngle(final RotationDeformer d, final float finalValue) {
                        events.add("after-angle:" + finalValue);
                    }
                }),
                noopLogger(),
                true,
                true));

        final DeformerNativeMethodTransformer transformer = new DeformerNativeMethodTransformer(
                internal(NativeDeformerForm.class),
                "setOpacity",
                "(F)V",
                internal(NativeControllableSource.class),
                "setVisible",
                "(Z)V",
                "setLocked",
                "(Z)V",
                internal(NativeRotationSource.class),
                "setBaseAngle",
                "(F)V",
                null);
        final InstrumentedLoader loader = new InstrumentedLoader(transformer);
        final Class<?> formClass = loader.loadTransformed(NativeDeformerForm.class);
        final Class<?> rotationClass = loader.loadTransformed(NativeRotationSource.class);
        final Object form =
                formClass.getDeclaredConstructor(AtomicReference.class).newInstance(opacityState);
        final Object rotSource =
                rotationClass.getDeclaredConstructor(AtomicReference.class).newInstance(baseAngleState);

        final NativeDeformerLifecycleBridge bridge = new NativeDeformerLifecycleBridge(
                coordinator, access, ignored -> deformerId, ignored -> deformerId, ignored -> deformerId);
        NativeDeformerLifecycleBridge.install(bridge);
        try {
            formClass.getMethod("setOpacity", float.class).invoke(form, 0.8f);
            rotationClass.getMethod("setBaseAngle", float.class).invoke(rotSource, 30.0f);
            coordinator.awaitIdle();

            assertEquals(0.4f, opacityState.get());
            assertEquals(45.0f, baseAngleState.get());
            assertTrue(events.contains("on-opacity:1.0->0.4"));
            assertTrue(events.contains("on-angle:0.0->45.0"));

            // SDK-initiated write must not double-fire.
            events.clear();
            coordinator.setBaseAngle(rotation, 10.0f, value -> {
                try {
                    rotationClass.getMethod("setBaseAngle", float.class).invoke(rotSource, value);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            coordinator.awaitIdle();
            assertEquals(
                    1,
                    events.stream().filter(e -> e.startsWith("before-angle:")).count());
            assertEquals(
                    1, events.stream().filter(e -> e.startsWith("on-angle:")).count());
            assertEquals(
                    1, events.stream().filter(e -> e.startsWith("after-angle:")).count());
        } finally {
            NativeDeformerLifecycleBridge.uninstall(bridge);
            coordinator.close();
        }
    }

    @Test
    void partNativeHooksTransformAndPublishAndDeduplicateSdkWrites() throws Exception {
        final PartLifecycleCoordinator coordinator = new PartLifecycleCoordinator();
        final List<String> events = Collections.synchronizedList(new ArrayList<>());
        final AtomicReference<String> nameState = new AtomicReference<>("Head");
        final AtomicReference<Float> opacityState = new AtomicReference<>(1.0f);
        final PartId partId = new PartId("PartHead");
        final Part part = fakePart(partId, nameState, opacityState);
        final CubismModelAccess access = modelAccess(Map.of(), Map.of(), Map.of(partId, part));

        coordinator.register(new PartLifecycleCoordinator.PluginHooks(
                Stubs.pluginDescriptor("part.interceptor"),
                List.of(new PartHooks() {
                    @Override
                    public String beforeSetPartName(final Part p, final String requestedName) {
                        events.add("before-name:" + requestedName);
                        return requestedName + "_Renamed";
                    }

                    @Override
                    public void onPartNameChanged(final Part p, final String oldName, final String newName) {
                        events.add("on-name:" + oldName + "->" + newName);
                    }

                    @Override
                    public void afterSetPartName(final Part p, final String finalName) {
                        events.add("after-name:" + finalName);
                    }

                    @Override
                    public float beforeSetPartOpacity(final Part p, final float requestedOpacity) {
                        events.add("before-opacity:" + requestedOpacity);
                        return 0.6f;
                    }

                    @Override
                    public void onPartOpacityChanged(final Part p, final float oldOpacity, final float newOpacity) {
                        events.add("on-opacity:" + oldOpacity + "->" + newOpacity);
                    }

                    @Override
                    public void afterSetPartOpacity(final Part p, final float finalOpacity) {
                        events.add("after-opacity:" + finalOpacity);
                    }
                }),
                noopLogger(),
                true,
                true));

        final PartNativeMethodTransformer transformer = new PartNativeMethodTransformer(
                internal(NativePartSource.class),
                "setLocalName",
                "(Ljava/lang/String;)V",
                internal(NativePartForm.class),
                "setOpacity",
                "(F)V",
                null);
        final InstrumentedLoader loader = new InstrumentedLoader(transformer);
        final Class<?> sourceClass = loader.loadTransformed(NativePartSource.class);
        final Class<?> formClass = loader.loadTransformed(NativePartForm.class);
        final Object source =
                sourceClass.getDeclaredConstructor(AtomicReference.class).newInstance(nameState);
        final Object form =
                formClass.getDeclaredConstructor(AtomicReference.class).newInstance(opacityState);

        final NativePartLifecycleBridge bridge =
                new NativePartLifecycleBridge(coordinator, access, ignored -> partId, ignored -> partId);
        NativePartLifecycleBridge.install(bridge);
        try {
            sourceClass.getMethod("setLocalName", String.class).invoke(source, "Hair");
            formClass.getMethod("setOpacity", float.class).invoke(form, 0.2f);
            coordinator.awaitIdle();

            assertEquals("Hair_Renamed", nameState.get());
            assertEquals(0.6f, opacityState.get());
            assertTrue(events.contains("on-name:Head->Hair_Renamed"));
            assertTrue(events.contains("on-opacity:1.0->0.6"));

            // SDK-initiated write must not double-fire.
            events.clear();
            coordinator.setName(part, "Face", value -> {
                try {
                    sourceClass.getMethod("setLocalName", String.class).invoke(source, value);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            coordinator.awaitIdle();
            assertEquals(
                    1, events.stream().filter(e -> e.startsWith("before-name:")).count());
            assertEquals(
                    1, events.stream().filter(e -> e.startsWith("on-name:")).count());
            assertEquals(
                    1, events.stream().filter(e -> e.startsWith("after-name:")).count());
        } finally {
            NativePartLifecycleBridge.uninstall(bridge);
            coordinator.close();
        }
    }

    private static String internal(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static Drawable fakeDrawable(
            final ArtMeshId id,
            final AtomicReference<Float> opacity,
            final AtomicBoolean visible,
            final AtomicBoolean locked) {
        return (Drawable) Proxy.newProxyInstance(
                Drawable.class.getClassLoader(), new Class<?>[] {Drawable.class}, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "id" -> id;
                        case "name" -> id.value();
                        case "getOpacity" -> opacity.get();
                        case "visible" -> visible.get();
                        case "locked" -> locked.get();
                        default -> Stubs.defaultValue(method.getReturnType());
                    };
                });
    }

    private static RotationDeformer fakeRotationDeformer(
            final DeformerId id,
            final AtomicReference<Float> opacity,
            final AtomicBoolean visible,
            final AtomicBoolean locked,
            final AtomicReference<Float> baseAngle) {
        return (RotationDeformer) Proxy.newProxyInstance(
                RotationDeformer.class.getClassLoader(),
                new Class<?>[] {RotationDeformer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> id;
                    case "name" -> id.value();
                    case "getOpacity" -> opacity.get();
                    case "visible" -> visible.get();
                    case "locked" -> locked.get();
                    case "baseAngle" -> baseAngle.get();
                    default -> Stubs.defaultValue(method.getReturnType());
                });
    }

    private static Part fakePart(
            final PartId id, final AtomicReference<String> name, final AtomicReference<Float> opacity) {
        return (Part) Proxy.newProxyInstance(
                Part.class.getClassLoader(),
                new Class<?>[] {Part.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> id;
                    case "name" -> name.get();
                    case "getOpacity" -> opacity.get();
                    default -> Stubs.defaultValue(method.getReturnType());
                });
    }

    private static CubismModelAccess modelAccess(
            final Map<ArtMeshId, Drawable> drawablesMap,
            final Map<DeformerId, Deformer> deformersMap,
            final Map<PartId, Part> partsMap) {
        final Drawables drawables = (Drawables) Proxy.newProxyInstance(
                Drawables.class.getClassLoader(), new Class<?>[] {Drawables.class}, (proxy, method, args) -> {
                    if ("find".equals(method.getName())) {
                        final Drawable found = drawablesMap.get(args[0]);
                        if (found == null) throw new NoSuchElementException();
                        return found;
                    }
                    return Stubs.defaultValue(method.getReturnType());
                });
        final Deformers deformers = (Deformers) Proxy.newProxyInstance(
                Deformers.class.getClassLoader(), new Class<?>[] {Deformers.class}, (proxy, method, args) -> {
                    if ("find".equals(method.getName())) {
                        final Deformer found = deformersMap.get(args[0]);
                        if (found == null) throw new NoSuchElementException();
                        return found;
                    }
                    return Stubs.defaultValue(method.getReturnType());
                });
        final Parts parts = (Parts) Proxy.newProxyInstance(
                Parts.class.getClassLoader(), new Class<?>[] {Parts.class}, (proxy, method, args) -> {
                    if ("find".equals(method.getName())) {
                        final Part found = partsMap.get(args[0]);
                        if (found == null) throw new NoSuchElementException();
                        return found;
                    }
                    return Stubs.defaultValue(method.getReturnType());
                });
        final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "drawables" -> drawables;
                        case "deformers" -> deformers;
                        case "parts" -> parts;
                        default -> Stubs.defaultValue(method.getReturnType());
                    };
                });
        return () -> model;
    }

    private static PluginLogger noopLogger() {
        return (PluginLogger) Proxy.newProxyInstance(
                PluginLogger.class.getClassLoader(),
                new Class<?>[] {PluginLogger.class},
                (proxy, method, args) -> Stubs.defaultValue(method.getReturnType()));
    }

    private static final class InstrumentedLoader extends ClassLoader {
        private final ClassFileTransformer transformer;

        InstrumentedLoader(final ClassFileTransformer transformer) {
            super(NativeObjectLifecycleHooksTest.class.getClassLoader());
            this.transformer = transformer;
        }

        Class<?> loadTransformed(final Class<?> original) throws Exception {
            final String internalName = original.getName().replace('.', '/');
            final byte[] raw;
            try (InputStream stream = getParent().getResourceAsStream(internalName + ".class")) {
                raw = stream.readAllBytes();
            }
            final byte[] transformed = transformer.transform(null, this, internalName, null, null, raw);
            final byte[] bytes = transformed != null ? transformed : raw;
            return defineClass(original.getName(), bytes, 0, bytes.length);
        }
    }

    public static final class NativeDrawableForm {
        private final AtomicReference<Float> state;

        public NativeDrawableForm(final AtomicReference<Float> state) {
            this.state = state;
        }

        public void setOpacity(final float value) {
            if (value < 0f) {
                throw new IllegalArgumentException("negative");
            }
            state.set(value);
        }
    }

    public static final class NativeDeformerForm {
        private final AtomicReference<Float> state;

        public NativeDeformerForm(final AtomicReference<Float> state) {
            this.state = state;
        }

        public void setOpacity(final float value) {
            state.set(value);
        }
    }

    public static final class NativeControllableSource {
        private final AtomicBoolean visible;
        private final AtomicBoolean locked;

        public NativeControllableSource(final AtomicBoolean visible, final AtomicBoolean locked) {
            this.visible = visible;
            this.locked = locked;
        }

        public void setVisible(final boolean value) {
            visible.set(value);
        }

        public void setLocked(final boolean value) {
            locked.set(value);
        }
    }

    public static final class NativeRotationSource {
        private final AtomicReference<Float> baseAngle;

        public NativeRotationSource(final AtomicReference<Float> baseAngle) {
            this.baseAngle = baseAngle;
        }

        public void setBaseAngle(final float value) {
            baseAngle.set(value);
        }
    }

    public static final class NativePartSource {
        private final AtomicReference<String> name;

        public NativePartSource(final AtomicReference<String> name) {
            this.name = name;
        }

        public void setLocalName(final String value) {
            name.set(value);
        }
    }

    public static final class NativePartForm {
        private final AtomicReference<Float> opacity;

        public NativePartForm(final AtomicReference<Float> opacity) {
            this.opacity = opacity;
        }

        public void setOpacity(final float value) {
            opacity.set(value);
        }
    }
}
