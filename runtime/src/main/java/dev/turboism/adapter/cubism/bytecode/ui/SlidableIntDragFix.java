package dev.turboism.adapter.cubism.bytecode.ui;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.adapter.cubism.optimization.RuntimeTransformerLifecycle;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import java.awt.event.MouseMotionListener;
import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Objects;

/**
 * Installs and restores {@link SlidableIntDragTransformer} against the host Cubism class loader.
 */
public final class SlidableIntDragFix implements AutoCloseable {

    private static final String SLIDABLE_INT_INNER_CLASS = hostSymbol("slidableIntInnerClass");

    private static final List<String> LISTENER_CANDIDATES =
            List.of(hostSymbol("listenerCandidates"), hostSymbol("listenerCandidates2"));
    private static final String BASE_FIELD_BINARY_NAME = SlidableIntDragTransformer.BASE_FIELD_OWNER.replace('/', '.');
    private static final int EXPECTED_SITE_COUNT = 1;

    private final Instrumentation instrumentation;
    private final SlidableIntDragTransformer transformer;
    private final Class<?> listenerClass;
    private volatile boolean closed;

    private SlidableIntDragFix(
            final Instrumentation instrumentation,
            final SlidableIntDragTransformer transformer,
            final Class<?> listenerClass) {
        this.instrumentation = instrumentation;
        this.transformer = transformer;
        this.listenerClass = listenerClass;
    }

    /**
     * Resolves the host slidable drag listener and integer field superclass, installs the
     * transformer, and retransforms the listener when already loaded.
     *
     * @param instrumentation active JVM instrumentation instance
     * @param loader admitted host class loader
     * @return closeable handle that restores the original listener bytecode on close
     * @throws ReflectiveOperationException when reviewed host classes or fields are absent
     * @throws UnmodifiableClassException when the listener class cannot be retransformed
     */
    public static SlidableIntDragFix install(final Instrumentation instrumentation, final ClassLoader loader)
            throws ReflectiveOperationException, UnmodifiableClassException {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(loader, "loader");
        final Class<?> slidableIntInner = HostClassCache.load(loader, SLIDABLE_INT_INNER_CLASS, false);
        final Class<?> intFieldBase = slidableIntInner.getSuperclass();
        if (intFieldBase == null || Object.class.equals(intFieldBase)) {
            throw new NoSuchFieldException("CSlidableInt$b has no slidable integer base class");
        }
        final Class<?> baseFieldClass = HostClassCache.load(loader, BASE_FIELD_BINARY_NAME, false);
        if (!baseFieldClass.isAssignableFrom(intFieldBase)) {
            throw new IllegalStateException("Unexpected CSlidableInt$b hierarchy: " + intFieldBase.getName());
        }
        final String intFieldOwner = intFieldBase.getName().replace('.', '/');
        final Class<?> listenerClass = resolveListenerClass(loader, baseFieldClass);
        final String listenerOwner = listenerClass.getName().replace('.', '/');
        final SlidableIntDragTransformer transformer =
                new SlidableIntDragTransformer(listenerOwner, intFieldOwner, loader);
        final SlidableIntDragFix fix = new SlidableIntDragFix(instrumentation, transformer, listenerClass);
        if (BatchRetransform.isWeaveBatchActive()) {
            try {
                BatchRetransform.deferOrWeave(new BatchRetransform.Participant() {
                    @Override
                    public Instrumentation instrumentation() {
                        return instrumentation;
                    }

                    @Override
                    public List<Class<?>> prepareAndRegister() {
                        RuntimeTransformerLifecycle.register(instrumentation, transformer, true);
                        return List.of(listenerClass);
                    }

                    @Override
                    public void finishAfterRetransform() {
                        if (transformer.guardSites() != EXPECTED_SITE_COUNT
                                || transformer.repaintSites() != EXPECTED_SITE_COUNT) {
                            throw new IllegalStateException(
                                    "SlidableInt drag fix did not match expected sites: " + transformer.failure());
                        }
                    }

                    @Override
                    public void weave() throws Exception {
                        RuntimeTransformerLifecycle.register(instrumentation, transformer, true);
                        try {
                            instrumentation.retransformClasses(listenerClass);
                            finishAfterRetransform();
                        } catch (final RuntimeException | Error | UnmodifiableClassException failure) {
                            instrumentation.removeTransformer(transformer);
                            throw failure;
                        }
                    }

                    @Override
                    public void resetAfterBatchRollback() {
                        instrumentation.removeTransformer(transformer);
                    }
                });
            } catch (final RuntimeException | Error | UnmodifiableClassException failure) {
                throw failure;
            } catch (final Exception failure) {
                throw new IllegalStateException("SlidableInt drag fix deferral failed", failure);
            }
            return fix;
        }
        RuntimeTransformerLifecycle.register(instrumentation, transformer, true);
        try {
            instrumentation.retransformClasses(listenerClass);
            if (transformer.guardSites() != EXPECTED_SITE_COUNT || transformer.repaintSites() != EXPECTED_SITE_COUNT) {
                throw new IllegalStateException(
                        "SlidableInt drag fix did not match expected sites: " + transformer.failure());
            }
            return fix;
        } catch (final RuntimeException | Error | UnmodifiableClassException failure) {
            instrumentation.removeTransformer(transformer);
            throw failure;
        }
    }

    private static Class<?> resolveListenerClass(final ClassLoader loader, final Class<?> baseFieldClass)
            throws ClassNotFoundException {
        for (final String candidateName : LISTENER_CANDIDATES) {
            final Class<?> candidate;
            try {
                candidate = HostClassCache.load(loader, candidateName, false);
            } catch (final ClassNotFoundException ignored) {
                continue;
            }
            if (!MouseMotionListener.class.isAssignableFrom(candidate)) {
                continue;
            }
            try {
                final Field ownerField =
                        HostHandleBinder.declaredField(candidate, SlidableIntDragTransformer.LISTENER_FIELD_NAME);
                if (ownerField.getType().equals(baseFieldClass)) {
                    return candidate;
                }
            } catch (final NoSuchFieldException ignored) {
                continue;
            }
        }
        throw new ClassNotFoundException("Unable to locate CSlidable MouseMotionListener in host loader");
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        instrumentation.removeTransformer(transformer);
        BatchRetransform.restoreBestEffortOrDefer(instrumentation, List.of(listenerClass));
    }
}
