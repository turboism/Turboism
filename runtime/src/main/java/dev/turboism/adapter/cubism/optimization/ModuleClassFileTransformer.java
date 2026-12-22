package dev.turboism.adapter.cubism.optimization;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;

/**
 * {@link ClassFileTransformer} specialization whose legacy 5-argument {@code transform} overload
 * forwards directly to the Java 9+ 6-argument {@link Module} overload.
 */
public interface ModuleClassFileTransformer extends ClassFileTransformer {

    @Override
    default byte[] transform(
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        return transform(null, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
    }

    @Override
    byte[] transform(
            Module module,
            ClassLoader loader,
            String className,
            Class<?> classBeingRedefined,
            ProtectionDomain protectionDomain,
            byte[] classfileBuffer);
}
