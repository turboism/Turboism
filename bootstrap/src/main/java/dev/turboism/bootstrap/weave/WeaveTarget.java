package dev.turboism.bootstrap.weave;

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
 * already-loaded declared class in one call, while unloaded targets declared via
 * {@link #onLoad(String, ClassFileTransformer, int, IntSupplier, Supplier)} are routed through
 * {@link HookInstrumentation}'s exact-target channel and woven on first class load.</p>
 *
 * @param type the attested already-loaded host class, or {@code null} for a load-time lazy target
 *     or a registration-only guard
 * @param targetInternalName exact JVM internal class name for an eager or load-time weave target,
 *     or {@code null} for a registration-only guard
 * @param transformer the transformer, registered with {@code canRetransform = true}
 * @param expectedMatches the exact matched-site count this hook expects, {@code -1} to assert none
 * @param matches the transformer's matched-site count accessor
 * @param failure the transformer's own refusal detail, {@code null} when it recorded none
 * @param observedInternalNames exact JVM internal class names observed by a registration-only guard
 *     without joining the retransformation set; empty when none are declared
 */
public record WeaveTarget(
        Class<?> type,
        String targetInternalName,
        ClassFileTransformer transformer,
        int expectedMatches,
        IntSupplier matches,
        Supplier<String> failure,
        Set<String> observedInternalNames) {

    /**
     * Creates a weave target with validated target identity and a defensively copied set of
     * observed internal class names.
     *
     * @param type the attested host class, or {@code null} for a load-time target or guard
     * @param targetInternalName exact JVM internal class name for an eager or load-time target, or
     *     {@code null} for a registration-only guard
     * @param transformer the transformer, registered with {@code canRetransform = true}
     * @param expectedMatches the exact matched-site count this hook expects, or {@code -1} to assert none
     * @param matches the transformer's matched-site count accessor
     * @param failure the transformer's own refusal detail accessor, or {@code null} when none
     * @param observedInternalNames exact JVM internal class names observed by a registration-only guard
     */
    public WeaveTarget {
        if (type != null) {
            final String derived = internalName(type);
            if (targetInternalName == null) {
                targetInternalName = derived;
            } else if (!derived.equals(targetInternalName)) {
                throw new IllegalArgumentException(
                        "targetInternalName " + targetInternalName + " does not match type " + derived);
            }
        } else if (targetInternalName != null && targetInternalName.isEmpty()) {
            throw new IllegalArgumentException("targetInternalName must not be empty");
        }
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
     * Creates a weave target with explicit observed internal class names and derived target internal name.
     *
     * @param type the attested host class, or {@code null} for a registration-only guard
     * @param transformer the transformer, registered with {@code canRetransform = true}
     * @param expectedMatches the exact matched-site count this hook expects, or {@code -1} to assert none
     * @param matches the transformer's matched-site count accessor
     * @param failure the transformer's own refusal detail accessor, or {@code null} when none
     * @param observedInternalNames exact JVM internal class names observed by a registration-only guard
     */
    public WeaveTarget(
            final Class<?> type,
            final ClassFileTransformer transformer,
            final int expectedMatches,
            final IntSupplier matches,
            final Supplier<String> failure,
            final Set<String> observedInternalNames) {
        this(
                type,
                type == null ? null : internalName(type),
                transformer,
                expectedMatches,
                matches,
                failure,
                observedInternalNames);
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
        this(type, type == null ? null : internalName(type), transformer, expectedMatches, matches, failure, Set.of());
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
        return new WeaveTarget(type, internalName(type), transformer, expectedMatches, matches, failure, Set.of());
    }

    /**
     * A load-time weave target declared solely by exact JVM internal class name: the class is not
     * loaded at startup and does not join {@code retransformClasses}, while {@link HookInstrumentation}
     * routes its first load to {@code transformer} in global registration order.
     *
     * @param internalName exact JVM internal class name, e.g. {@code com/live2d/cubism/...}
     * @param transformer the transformer
     * @param expectedMatches the exact matched-site count expected once woven, or {@code -1}
     * @param matches the transformer's matched-site count accessor
     * @param failure the transformer's own refusal detail accessor
     * @return a load-time weave target scoped to {@code internalName}
     */
    public static WeaveTarget onLoad(
            final String internalName,
            final ClassFileTransformer transformer,
            final int expectedMatches,
            final IntSupplier matches,
            final Supplier<String> failure) {
        Objects.requireNonNull(internalName, "internalName");
        if (internalName.isEmpty()) {
            throw new IllegalArgumentException("internalName must not be empty");
        }
        return new WeaveTarget(null, internalName, transformer, expectedMatches, matches, failure, Set.of());
    }

    /**
     * @return {@code true} when this target represents an unloaded host class woven lazily on first load
     */
    public boolean isLazyLoadTarget() {
        return type == null && targetInternalName != null;
    }

    /**
     * @return human-readable binary class name for diagnostics and failure messages
     */
    public String displayName() {
        if (type != null) {
            return type.getName();
        }
        return targetInternalName != null ? targetInternalName.replace('/', '.') : "<guard>";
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
        return new WeaveTarget(null, null, transformer, -1, () -> 0, () -> null, Set.of());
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
        return new WeaveTarget(null, null, transformer, -1, () -> 0, () -> null, Set.copyOf(internalNames));
    }

    /**
     * A registration-only guard transformer scoped to an explicit set of observed JVM internal class
     * names without loading those classes: none are added to {@code retransformClasses}, while
     * {@link HookInstrumentation} routes only those exact internal class names to {@code transformer}.
     *
     * @param transformer the guard transformer
     * @param observedInternalNames non-empty collection of exact JVM internal class names
     * @return a target that joins exact-routed registration without joining retransformation
     */
    public static WeaveTarget registeredOnlyInternalNames(
            final ClassFileTransformer transformer, final Collection<String> observedInternalNames) {
        Objects.requireNonNull(transformer, "transformer");
        Objects.requireNonNull(observedInternalNames, "observedInternalNames");
        if (observedInternalNames.isEmpty()) {
            throw new IllegalArgumentException("observedInternalNames must not be empty");
        }
        return new WeaveTarget(null, null, transformer, -1, () -> 0, () -> null, Set.copyOf(observedInternalNames));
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
