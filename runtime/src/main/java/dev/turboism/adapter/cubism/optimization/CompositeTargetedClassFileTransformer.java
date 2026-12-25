package dev.turboism.adapter.cubism.optimization;

import java.security.ProtectionDomain;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Chains an ordered list of {@link TargetedClassFileTransformer} delegates so composition layers
 * can assemble multi-subpackage JVMTI transformers without introducing cross-sibling imports.
 */
public final class CompositeTargetedClassFileTransformer
        implements ModuleClassFileTransformer, TargetedClassFileTransformer {

    private final List<TargetedClassFileTransformer> delegates;
    private final Set<String> targetInternalNames;
    private final Set<String> targetPackagePrefixes;

    private CompositeTargetedClassFileTransformer(final List<TargetedClassFileTransformer> delegates) {
        this.delegates = List.copyOf(delegates);
        final Set<String> names = new LinkedHashSet<>();
        final Set<String> prefixes = new LinkedHashSet<>();
        for (final TargetedClassFileTransformer delegate : this.delegates) {
            names.addAll(delegate.targetInternalNames());
            prefixes.addAll(delegate.targetPackagePrefixes());
        }
        this.targetInternalNames = Set.copyOf(names);
        this.targetPackagePrefixes = Set.copyOf(prefixes);
    }

    /**
     * Creates a composite transformer chaining {@code delegates} in declaration order.
     *
     * @param delegates ordered delegate transformers to compose
     * @return composite transformer delegating to {@code delegates} in order
     */
    public static CompositeTargetedClassFileTransformer of(final TargetedClassFileTransformer... delegates) {
        Objects.requireNonNull(delegates, "delegates");
        return new CompositeTargetedClassFileTransformer(List.of(delegates));
    }

    @Override
    public Set<String> targetInternalNames() {
        return targetInternalNames;
    }

    @Override
    public Set<String> targetPackagePrefixes() {
        return targetPackagePrefixes;
    }

    @Override
    public boolean isPrefixWorkComplete(final ClassLoader loader) {
        for (final TargetedClassFileTransformer delegate : delegates) {
            if (!delegate.isPrefixWorkComplete(loader)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (className == null || classfileBuffer == null) {
            return null;
        }
        byte[] current = classfileBuffer;
        boolean modified = false;
        for (final TargetedClassFileTransformer delegate : delegates) {
            final byte[] updated;
            try {
                updated = delegate.transform(module, loader, className, classBeingRedefined, protectionDomain, current);
            } catch (final java.lang.instrument.IllegalClassFormatException ignored) {
                continue;
            }
            if (updated != null) {
                current = updated;
                modified = true;
            }
        }
        return modified ? current : null;
    }
}
