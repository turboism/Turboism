package dev.turboism.adapter.cubism.deformer;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.adapter.cubism.optimization.RuntimeTransformerLifecycle;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.sdk.appearance.DeformerPart;
import dev.turboism.ui.appearance.DeformerPalette;
import dev.turboism.ui.host.EdtDispatch;
import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** The theme can load before the runtime installs the Cubism drawing hooks. */
public final class DeformerColors implements AutoCloseable {
    private static final String UNSUPPORTED = "Cubism does not support these deformer colors.";
    private final Consumer<Map<DeformerPart, Integer>> sink = this::apply;
    private final Instrumentation instrumentation;
    private final ClassLoader loader;
    private final DeformerColorTransformer transformer;
    private final Runnable repaint;
    private Class<?>[] targets;

    private DeformerColors(Instrumentation instrumentation, ClassLoader loader) {
        this.instrumentation = instrumentation;
        this.loader = loader;
        transformer = new DeformerColorTransformer(loader);
        repaint = CanvasRefresh.bind(loader);
    }

    /**
     * Binds the active palette to Cubism for the lifetime of this session.
     *
     * @param instrumentation the instrumentation
     * @param loader the loader
     * @return the install
     */
    public static synchronized DeformerColors install(Instrumentation instrumentation, ClassLoader loader) {
        final var session = new DeformerColors(instrumentation, loader);
        RuntimeTransformerLifecycle.register(instrumentation, session.transformer, true);
        try {
            DeformerPalette.bind(session.sink);
            return session;
        } catch (RuntimeException | Error failure) {
            session.close();
            throw failure;
        }
    }

    private void apply(Map<DeformerPart, Integer> palette) {
        final var previous = transformer.colors;
        if (previous.equals(palette)) return;
        try {
            if (targets == null) {
                final var classes = new Class<?>[DeformerColorTransformer.OWNERS.size()];
                int index = 0;
                for (final String owner : DeformerColorTransformer.OWNERS) {
                    classes[index++] = HostClassCache.load(loader, owner.replace('/', '.'), false);
                }
                targets = classes;
            }
            transformer.publish(palette);
            if (!previous.keySet().equals(palette.keySet())) {
                if (BatchRetransform.isWeaveBatchActive()) {
                    try {
                        BatchRetransform.deferOrWeave(new BatchRetransform.Participant() {
                            @Override
                            public Instrumentation instrumentation() {
                                return instrumentation;
                            }

                            @Override
                            public List<Class<?>> prepareAndRegister() {
                                transformer.publish(palette);
                                transformer.matched.clear();
                                return List.of(targets);
                            }

                            @Override
                            public void finishAfterRetransform() throws Exception {
                                if (!transformer.matched.containsAll(palette.keySet())) {
                                    transformer.publish(previous);
                                    instrumentation.retransformClasses(targets);
                                    throw new IllegalStateException(UNSUPPORTED);
                                }
                                EdtDispatch.postDeferred("deformer-colors", repaint);
                            }

                            @Override
                            public void weave() throws Exception {
                                prepareAndRegister();
                                instrumentation.retransformClasses(targets);
                                finishAfterRetransform();
                            }

                            @Override
                            public void resetAfterBatchRollback() {
                                transformer.publish(previous);
                                transformer.matched.clear();
                            }
                        });
                        return;
                    } catch (RuntimeException | Error failure) {
                        transformer.publish(previous);
                        throw failure;
                    } catch (Exception failure) {
                        transformer.publish(previous);
                        throw new IllegalStateException(UNSUPPORTED, failure);
                    }
                }
                transformer.matched.clear();
                instrumentation.retransformClasses(targets);
                if (!transformer.matched.containsAll(palette.keySet())) {
                    transformer.publish(previous);
                    instrumentation.retransformClasses(targets);
                    throw new IllegalStateException(UNSUPPORTED);
                }
            }
            EdtDispatch.postDeferred("deformer-colors", repaint);
        } catch (ClassNotFoundException | UnmodifiableClassException failure) {
            transformer.publish(previous);
            throw new IllegalStateException(UNSUPPORTED, failure);
        }
    }

    @Override
    public void close() {
        synchronized (DeformerColors.class) {
            DeformerPalette.unbind(sink);
            instrumentation.removeTransformer(transformer);
            if (BatchRetransform.isRestoreBatchActive()) {
                if (targets != null && !transformer.colors.isEmpty()) {
                    transformer.publish(Map.of());
                    BatchRetransform.restoreOrDefer(
                            instrumentation,
                            List.of(targets),
                            () -> {
                                transformer.release();
                                EdtDispatch.postDeferred("deformer-colors", repaint);
                            },
                            failure -> new IllegalStateException(UNSUPPORTED, failure));
                    BatchRetransform.afterRestore(transformer::release);
                } else {
                    transformer.release();
                }
                return;
            }
            try {
                apply(Map.of());
            } finally {
                transformer.release();
            }
        }
    }
}
