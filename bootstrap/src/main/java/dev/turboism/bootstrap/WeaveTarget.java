package dev.turboism.bootstrap;

import java.lang.instrument.ClassFileTransformer;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * One transformer and the class it is registered against, i.e. everything
 * {@link VerifiedInstall} needs to register, verify and un-weave a target without knowing which hook
 * declared it.
 *
 * <p>A hook whose one transformer rewrites several classes declares one target per class with the
 * same transformer instance: the routine registers that transformer once and retransforms every
 * declared class in one call, so the transformer sees the whole rewrite set.</p>
 *
 * @param type the attested host class, or {@code null} for a transformer the routine registers without
 *     retransforming a class of its own — a guard that only observes the classes it is asked about
 * @param transformer the transformer, registered with {@code canRetransform = true}
 * @param expectedMatches the exact matched-site count this hook expects, {@code -1} to assert none
 * @param matches the transformer's matched-site count accessor
 * @param failure the transformer's own refusal detail, {@code null} when it recorded none
 * @param observedInternalNames exact JVM internal class names observed by a registration-only guard
 *     without joining the retransformation set; empty when none are declared
 */
public record WeaveTarget(
        Class<?> type,
        ClassFileTransformer transformer,
        int expectedMatches,
        IntSupplier matches,
        Supplier<String> failure,
        Set<String> observedInternalNames) {

    /**
     * Creates a weave target with a defensively copied set of observed internal class names.
     *
     * @param type the attested host class, or {@code null} for a registration-only guard
     * @param transformer the transformer, registered with {@code canRetransform = true}
     * @param expectedMatches the exact matched-site count this hook expects, or {@code -1} to assert none
     * @param matches the transformer's matched-site count accessor
     * @param failure the transformer's own refusal detail accessor, or {@code null} when none
     * @param observedInternalNames exact JVM internal class names observed by a registration-only guard
     */
    public WeaveTarget {
        if (observedInternalNames == null || observedInternalNames.isEmpty()) {
            observedInternalNames = Set.of();
        } else {
            final Set<String> normalized = new LinkedHashSet<>(observedInternalNames.size());
            for (final String name : observedInternalNames) {
                Objects.requireNonNull(name, "observedInternalName");
                if (name.isEmpty()) {
                    throw new IllegalArgumentException("observedInternalNames must not contain empty names");
                }
                normalized.add(name);
            }
            observedInternalNames = Set.copyOf(normalized);
        }
    }

    /**
     * Creates a weave target without explicit registration-only observed internal class names.
     *
     * @param type the attested host class, or {@code null} for a registration-only guard
     * @param transformer the transformer, registered with {@code canRetransform = true}
     * @param expectedMatches the exact matched-site count this hook expects, or {@code -1} to assert none
     * @param matches the transformer's matched-site count accessor
     * @param failure the transformer's own refusal detail accessor, or {@code null} when none
     */
    public WeaveTarget(
            final Class<?> type,
            final ClassFileTransformer transformer,
            final int expectedMatches,
            final IntSupplier matches,
            final Supplier<String> failure) {
        this(type, transformer, expectedMatches, matches, failure, Set.of());
    }

    /**
     * The common single-owner shape: the only class this transformer rewrites is {@code type} itself.
     *
     * @param type the attested host class
     * @param transformer the transformer
     * @param expectedMatches the exact matched-site count
     * @param matches the transformer's matched-site count accessor
     * @param failure the transformer's own refusal detail accessor
     * @return a target scoped to {@code type}
     */
    public static WeaveTarget single(
            final Class<?> type,
            final ClassFileTransformer transformer,
            final int expectedMatches,
            final IntSupplier matches,
            final Supplier<String> failure) {
        return new WeaveTarget(type, transformer, expectedMatches, matches, failure, Set.of());
    }

    /**
     * A transformer the routine only registers: no class of its own is retransformed and no match
     * count is asserted. This is the shape of a dependency guard that inspects the classes a hook's
     * weave reads instead of rewriting one.
     *
     * <p>Callers that know the exact set of classes their guard observes should prefer
     * {@link #registeredOnly(ClassFileTransformer, Collection)} so {@link HookInstrumentation} keeps
     * its O(1) exact dispatch fast path.</p>
     *
     * @param transformer the guard transformer
     * @return a target that joins the registration but not the retransformation
     */
    public static WeaveTarget registeredOnly(final ClassFileTransformer transformer) {
        return new WeaveTarget(null, transformer, -1, () -> 0, () -> null, Set.of());
    }

    /**
     * A registration-only guard transformer scoped to an explicit set of observed classes: none of
     * {@code observedTypes} are added to {@code retransformClasses}, while {@link HookInstrumentation}
     * routes only those exact internal class names to {@code transformer}.
     *
     * @param transformer the guard transformer
     * @param observedTypes non-empty collection of exact classes observed by {@code transformer}
     * @return a target that joins exact-routed registration without joining retransformation
     */
    public static WeaveTarget registeredOnly(
            final ClassFileTransformer transformer, final Collection<Class<?>> observedTypes) {
        Objects.requireNonNull(transformer, "transformer");
        Objects.requireNonNull(observedTypes, "observedTypes");
        final Set<String> internalNames = new LinkedHashSet<>(observedTypes.size());
        for (final Class<?> observedType : observedTypes) {
            internalNames.add(internalName(Objects.requireNonNull(observedType, "observedType")));
        }
        if (internalNames.isEmpty()) {
            throw new IllegalArgumentException("observedTypes must not be empty");
        }
        return new WeaveTarget(null, transformer, -1, () -> 0, () -> null, Set.copyOf(internalNames));
    }

    /**
     * @param type a loaded class
     * @return its internal name
     */
    public static String internalName(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    /**
     * @param expected the transformer type the hook owns
     * @param <S> the transformer type
     * @return the registered transformer as {@code expected}, for the hook's own post-check and report
     *     line
     */
    public <S extends ClassFileTransformer> S transformer(final Class<S> expected) {
        return expected.cast(transformer);
    }
}
