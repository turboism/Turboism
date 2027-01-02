package dev.turboism.bootstrap.weave;

import java.lang.instrument.ClassDefinition;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarFile;

/** Direct delegating {@link Instrumentation} wrapper avoiding reflective proxy dispatch. */
final class ReportingInstrumentation
        implements Instrumentation, dev.turboism.adapter.cubism.optimization.LoadedClassIndex.SnapshotAware {
    final Instrumentation delegate;
    final HookInstrumentation.Multiplexer multiplexer;
    private final String hookId;
    private final Set<String> reported;
    private final LoadedClassSnapshot loadedClasses;
    final LoadedBytesCache captureCache;

    ReportingInstrumentation(
            final Instrumentation delegate,
            final HookInstrumentation.Multiplexer multiplexer,
            final String hookId,
            final Set<String> reported,
            final LoadedClassSnapshot loadedClasses,
            final LoadedBytesCache captureCache) {
        this.delegate = delegate;
        this.multiplexer = multiplexer;
        this.hookId = hookId;
        this.reported = reported;
        this.loadedClasses = loadedClasses;
        this.captureCache = captureCache;
    }

    @Override
    public dev.turboism.adapter.cubism.optimization.LoadedClassIndex sharedLoadedClassIndex() {
        return loadedClasses == null ? null : loadedClasses.sharedIfActive();
    }

    void addTargetedTransformer(
            final ClassFileTransformer transformer,
            final boolean canRetransform,
            final Set<String> targetInternalNames) {
        final TransformerLane.Entry entry =
                multiplexer.add(transformer, canRetransform, hookId, reported, targetInternalNames);
        markPendingOrInvalidateCache(entry);
    }

    void captureLoadedBytesRaw(
            final ClassFileTransformer observer, final Class<?>[] classes, final String removalFailureMessage)
            throws UnmodifiableClassException {
        multiplexer.add(observer, true, hookId, reported, null);
        try {
            delegate.retransformClasses(classes);
        } finally {
            if (multiplexer.remove(observer, true) == null && removalFailureMessage != null) {
                throw new IllegalStateException(removalFailureMessage);
            }
        }
    }

    private void markPendingOrInvalidateCache(final TransformerLane.Entry entry) {
        if (entry != null && entry.canRetransform) {
            final List<TransformerLane.Entry> pending = HookInstrumentation.currentBatchPrepareEntries();
            if (pending != null) {
                entry.pendingBatch = true;
                pending.add(entry);
                return;
            }
        }
        invalidateCacheForRetransformEntry(entry);
    }

    private void invalidateCacheForRetransformEntry(final TransformerLane.Entry entry) {
        if (captureCache == null || entry == null || !entry.canRetransform) {
            return;
        }
        if (entry.targets != null && entry.prefixes == null) {
            captureCache.invalidateInternalNames(entry.targets);
        } else {
            captureCache.invalidateAll();
        }
    }

    @Override
    public void addTransformer(final ClassFileTransformer transformer, final boolean canRetransform) {
        final TransformerLane.Entry entry = multiplexer.add(transformer, canRetransform, hookId, reported, null);
        markPendingOrInvalidateCache(entry);
    }

    @Override
    public void addTransformer(final ClassFileTransformer transformer) {
        addTransformer(transformer, false);
    }

    @Override
    public boolean removeTransformer(final ClassFileTransformer transformer) {
        final TransformerLane.Entry removed = multiplexer.remove(transformer, true);
        if (removed != null) {
            invalidateCacheForRetransformEntry(removed);
            return true;
        }
        return delegate.removeTransformer(transformer);
    }

    @Override
    public boolean isRetransformClassesSupported() {
        return delegate.isRetransformClassesSupported();
    }

    @Override
    public void retransformClasses(final Class<?>... classes) throws UnmodifiableClassException {
        if (WeaveDeferral.isDirectRetransformForbidden()) {
            throw new IllegalStateException(
                    "Direct retransformClasses is forbidden during deferred binding; register a DeferredWeave instead: "
                            + hookId);
        }
        if (captureCache != null) {
            captureCache.invalidate(classes);
        }
        delegate.retransformClasses(classes);
    }

    @Override
    public boolean isRedefineClassesSupported() {
        return delegate.isRedefineClassesSupported();
    }

    @Override
    public void redefineClasses(final ClassDefinition... definitions)
            throws ClassNotFoundException, UnmodifiableClassException {
        if (captureCache != null && definitions != null) {
            for (final ClassDefinition definition : definitions) {
                if (definition != null) {
                    captureCache.invalidate(definition.getDefinitionClass());
                }
            }
        }
        delegate.redefineClasses(definitions);
    }

    @Override
    public boolean isModifiableClass(final Class<?> theClass) {
        return delegate.isModifiableClass(theClass);
    }

    @Override
    public Class<?>[] getAllLoadedClasses() {
        return delegate.getAllLoadedClasses();
    }

    @Override
    public Class<?>[] getInitiatedClasses(final ClassLoader loader) {
        return delegate.getInitiatedClasses(loader);
    }

    @Override
    public long getObjectSize(final Object objectToSize) {
        return delegate.getObjectSize(objectToSize);
    }

    @Override
    public void appendToBootstrapClassLoaderSearch(final JarFile jarfile) {
        delegate.appendToBootstrapClassLoaderSearch(jarfile);
    }

    @Override
    public void appendToSystemClassLoaderSearch(final JarFile jarfile) {
        delegate.appendToSystemClassLoaderSearch(jarfile);
    }

    @Override
    public boolean isNativeMethodPrefixSupported() {
        return delegate.isNativeMethodPrefixSupported();
    }

    @Override
    public void setNativeMethodPrefix(final ClassFileTransformer transformer, final String prefix) {
        multiplexer.setNativeMethodPrefix(transformer, prefix);
    }

    @Override
    public void redefineModule(
            final Module module,
            final Set<Module> extraReads,
            final Map<String, Set<Module>> extraExports,
            final Map<String, Set<Module>> extraOpens,
            final Set<Class<?>> extraUses,
            final Map<Class<?>, List<Class<?>>> extraProvides) {
        delegate.redefineModule(module, extraReads, extraExports, extraOpens, extraUses, extraProvides);
    }

    @Override
    public boolean isModifiableModule(final Module module) {
        return delegate.isModifiableModule(module);
    }
}
