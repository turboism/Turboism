package dev.turboism.bootstrap;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.instrument.ClassDefinition;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.security.ProtectionDomain;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarFile;

/** Keeps transformer failures visible at the shared hook installation boundary. */
final class HookInstrumentation {
    private static final Map<String, Set<String>> REPORTED = new ConcurrentHashMap<>();

    private HookInstrumentation() {}

    static Instrumentation wrap(final Instrumentation instrumentation, final String hookId) {
        final Set<String> reported = REPORTED.computeIfAbsent(hookId, ignored -> ConcurrentHashMap.newKeySet());
        return new ReportingInstrumentation(instrumentation, hookId, reported);
    }

    /** Direct delegating {@link Instrumentation} wrapper avoiding reflective proxy dispatch. */
    private static final class ReportingInstrumentation implements Instrumentation {
        private final Instrumentation delegate;
        private final String hookId;
        private final Set<String> reported;
        private final Map<ClassFileTransformer, ClassFileTransformer> transformers =
                Collections.synchronizedMap(new IdentityHashMap<>());

        private ReportingInstrumentation(
                final Instrumentation delegate, final String hookId, final Set<String> reported) {
            this.delegate = delegate;
            this.hookId = hookId;
            this.reported = reported;
        }

        private ClassFileTransformer wrapTransformer(final ClassFileTransformer transformer) {
            return transformers.computeIfAbsent(transformer, target -> new ClassFileTransformer() {
                @Override
                public byte[] transform(
                        final ClassLoader loader,
                        final String className,
                        final Class<?> redefining,
                        final ProtectionDomain domain,
                        final byte[] bytes) {
                    return transform(null, loader, className, redefining, domain, bytes);
                }

                @Override
                public byte[] transform(
                        final Module module,
                        final ClassLoader loader,
                        final String className,
                        final Class<?> redefining,
                        final ProtectionDomain domain,
                        final byte[] bytes) {
                    try {
                        return target.transform(module, loader, className, redefining, domain, bytes);
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        if (reported.add(String.valueOf(className))) {
                            RuntimeDiagnostics.error(
                                    "bootstrap",
                                    "Turboism transformer failed: " + hookId + " class=" + className,
                                    failure);
                        }
                        return null;
                    }
                }
            });
        }

        @Override
        public void addTransformer(final ClassFileTransformer transformer, final boolean canRetransform) {
            delegate.addTransformer(wrapTransformer(transformer), canRetransform);
        }

        @Override
        public void addTransformer(final ClassFileTransformer transformer) {
            delegate.addTransformer(wrapTransformer(transformer));
        }

        @Override
        public boolean removeTransformer(final ClassFileTransformer transformer) {
            return delegate.removeTransformer(transformers.getOrDefault(transformer, transformer));
        }

        @Override
        public boolean isRetransformClassesSupported() {
            return delegate.isRetransformClassesSupported();
        }

        @Override
        public void retransformClasses(final Class<?>... classes) throws UnmodifiableClassException {
            delegate.retransformClasses(classes);
        }

        @Override
        public boolean isRedefineClassesSupported() {
            return delegate.isRedefineClassesSupported();
        }

        @Override
        public void redefineClasses(final ClassDefinition... definitions)
                throws ClassNotFoundException, UnmodifiableClassException {
            delegate.redefineClasses(definitions);
        }

        @Override
        public boolean isModifiableClass(final Class<?> theClass) {
            return delegate.isModifiableClass(theClass);
        }

        @Override
        public Class[] getAllLoadedClasses() {
            return delegate.getAllLoadedClasses();
        }

        @Override
        public Class[] getInitiatedClasses(final ClassLoader loader) {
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
            delegate.setNativeMethodPrefix(transformers.getOrDefault(transformer, transformer), prefix);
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
}
