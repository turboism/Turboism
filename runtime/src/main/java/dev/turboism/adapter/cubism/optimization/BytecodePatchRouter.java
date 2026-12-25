package dev.turboism.adapter.cubism.optimization;

import dev.turboism.core.runtime.work.FatalErrors;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Declarative bytecode patch dispatcher for one {@link java.lang.instrument.ClassFileTransformer}.
 *
 * <p>A transformer that grows one {@code if} branch per patcher becomes a maintenance hazard: the
 * dispatch order, the chaining rule, and the fall-through rule hide inside a long method body. This
 * router states those three facts as data, so adding a patcher adds one declaration instead of one
 * nested branch.</p>
 *
 * <p>Three route kinds exist. An {@code exact} route claims one class name and resolves in constant
 * time. A {@code prefix} route claims every class under one package. A {@code candidate} route
 * claims a class only when its patch actually applies, so a later route still sees the class. The
 * optional {@code otherwise} route is the tail that accepts every remaining class.</p>
 *
 * <p>Exact routes are evaluated before predicate routes, therefore no exact class name may fall
 * under a registered prefix; {@link Builder#build()} refuses that shadowing instead of silently
 * changing dispatch order. Steps registered on one route run in declaration order and each step
 * receives the bytes the previous step produced.</p>
 *
 * <p>One route isolates failures: a {@link Throwable} that is not fatal yields {@code null}, the
 * same "class untouched" signal the transformer returns.</p>
 */
public final class BytecodePatchRouter {

    /** One patch attempt that returns {@code null} when it does not apply. */
    @FunctionalInterface
    public interface PatchStep {

        /**
         * Applies one patch to the class under transformation.
         *
         * @param internalName JVM internal name of the class being defined or redefined
         * @param loader loader that defines the class, or {@code null} for the bootstrap loader
         * @param classfileBuffer bytes to patch
         * @return the patched bytes, or {@code null} when this step does not apply
         */
        byte[] patch(String internalName, ClassLoader loader, byte[] classfileBuffer);

        /**
         * Wraps a patch so it runs only for an admitted class, and reports a decline otherwise.
         *
         * <p>A route whose steps each carry their own admission rule applies every matching patch to
         * the class in declaration order, which is how a transformer hands one host class to
         * several independent patchers.</p>
         *
         * @param admitted predicate naming the classes the patch may rewrite
         * @param step patch to run for an admitted class
         * @return a step that returns {@code null} for a class the predicate rejects
         */
        static PatchStep whenAdmitted(final Predicate<String> admitted, final PatchStep step) {
            Objects.requireNonNull(admitted, "admitted");
            Objects.requireNonNull(step, "step");
            return (internalName, loader, classfileBuffer) -> {
                if (!admitted.test(internalName)) {
                    return null;
                }
                return step.patch(internalName, loader, classfileBuffer);
            };
        }
    }

    private final Map<String, PatchStep[]> exactRoutes;
    private final Route[] predicateRoutes;
    private final Set<String> prefixes;

    private BytecodePatchRouter(
            final Map<String, PatchStep[]> exactRoutes, final Route[] predicateRoutes, final Set<String> prefixes) {
        this.exactRoutes = exactRoutes;
        this.predicateRoutes = predicateRoutes;
        this.prefixes = prefixes;
    }

    /**
     * Returns all JVM internal class names declared via {@link Builder#exact(String, PatchStep...)}.
     *
     * @return immutable set of exact route internal names
     */
    public Set<String> exactInternalNames() {
        return exactRoutes.keySet();
    }

    /**
     * Returns all JVM internal name prefixes declared via {@link Builder#prefix(String, PatchStep...)}.
     *
     * @return immutable set of prefix route prefixes
     */
    public Set<String> prefixInternalNames() {
        return prefixes;
    }

    /**
     * Starts a router declaration.
     *
     * @return a builder whose routes are evaluated in declaration order
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Resolves the patch for one class.
     *
     * @param internalName JVM internal name of the class being defined or redefined
     * @param loader loader that defines the class, or {@code null} for the bootstrap loader
     * @param classfileBuffer original class bytes
     * @return the patched bytes, or {@code null} when no route applies or a patch fails safely
     */
    public byte[] route(final String internalName, final ClassLoader loader, final byte[] classfileBuffer) {
        if (internalName == null || classfileBuffer == null) {
            return null;
        }
        try {
            final PatchStep[] exact = exactRoutes.get(internalName);
            if (exact != null) {
                return applyChain(exact, internalName, loader, classfileBuffer);
            }
            for (int i = 0; i < predicateRoutes.length; i++) {
                final Route route = predicateRoutes[i];
                if (!route.admitted().test(internalName)) {
                    continue;
                }
                final byte[] patched = applyChain(route.steps(), internalName, loader, classfileBuffer);
                if (patched != null || route.claimsClass()) {
                    return patched;
                }
            }
            return null;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /**
     * Runs one route's steps in order and reports whether any step applied.
     *
     * @param steps the route's steps in declaration order
     * @param internalName JVM internal name of the class being transformed
     * @param loader loader that defines the class
     * @param classfileBuffer original class bytes the first step receives
     * @return the bytes the last applying step produced, or {@code null} when every step declined
     */
    private static byte[] applyChain(
            final PatchStep[] steps,
            final String internalName,
            final ClassLoader loader,
            final byte[] classfileBuffer) {
        byte[] current = classfileBuffer;
        boolean applied = false;
        for (int i = 0; i < steps.length; i++) {
            final byte[] patched = steps[i].patch(internalName, loader, current);
            if (patched != null) {
                current = patched;
                applied = true;
            }
        }
        return applied ? current : null;
    }

    /**
     * Collects route declarations and refuses an ambiguous declaration.
     */
    public static final class Builder {

        /** Prefixes that must not hold a route the router resolves ahead of them. */
        private static final Predicate<String> EVERY_CLASS = internalName -> true;

        private final Map<String, PatchStep[]> exactRoutes = new LinkedHashMap<>();
        private final List<Route> predicateRoutes = new ArrayList<>();
        private final List<String> prefixes = new ArrayList<>();
        private boolean closed;

        private Builder() {}

        /**
         * Claims one exact class name.
         *
         * @param internalName JVM internal name the route owns
         * @param steps patches to chain for that class, in order
         * @return this builder
         */
        public Builder exact(final String internalName, final PatchStep... steps) {
            requireOpen();
            Objects.requireNonNull(internalName, "internalName");
            final PatchStep[] chain = chainOf(steps);
            if (exactRoutes.putIfAbsent(internalName, chain) != null) {
                throw new IllegalStateException("duplicate exact route for " + internalName);
            }
            return this;
        }

        /**
         * Appends patch steps to an existing exact route, or creates one if absent.
         *
         * @param internalName JVM internal name the route owns
         * @param steps patches to append for that class, in order
         * @return this builder
         */
        public Builder appendExact(final String internalName, final PatchStep... steps) {
            requireOpen();
            Objects.requireNonNull(internalName, "internalName");
            final PatchStep[] appended = chainOf(steps);
            final PatchStep[] existing = exactRoutes.get(internalName);
            if (existing == null) {
                exactRoutes.put(internalName, appended);
            } else {
                final PatchStep[] combined = new PatchStep[existing.length + appended.length];
                System.arraycopy(existing, 0, combined, 0, existing.length);
                System.arraycopy(appended, 0, combined, existing.length, appended.length);
                exactRoutes.put(internalName, combined);
            }
            return this;
        }

        /**
         * Claims every class under one package prefix.
         *
         * @param internalNamePrefix JVM internal name prefix the route owns
         * @param steps patches to chain for a matching class, in order
         * @return this builder
         */
        public Builder prefix(final String internalNamePrefix, final PatchStep... steps) {
            requireOpen();
            Objects.requireNonNull(internalNamePrefix, "internalNamePrefix");
            if (prefixes.contains(internalNamePrefix)) {
                throw new IllegalStateException("duplicate prefix route for " + internalNamePrefix);
            }
            prefixes.add(internalNamePrefix);
            predicateRoutes.add(
                    new Route(internalName -> internalName.startsWith(internalNamePrefix), chainOf(steps), true));
            return this;
        }

        /**
         * Adds a route that releases the class when its patch declines.
         *
         * @param admitted predicate naming the classes this route may patch
         * @param steps patches to chain for a matching class, in order
         * @return this builder
         */
        public Builder candidate(final Predicate<String> admitted, final PatchStep... steps) {
            requireOpen();
            predicateRoutes.add(new Route(Objects.requireNonNull(admitted, "admitted"), chainOf(steps), false));
            return this;
        }

        /**
         * Adds a route that owns the class whenever its admission predicate matches.
         *
         * @param admitted predicate naming the classes this route owns
         * @param steps patches to chain for a matching class, in order
         * @return this builder
         */
        public Builder claim(final Predicate<String> admitted, final PatchStep... steps) {
            requireOpen();
            predicateRoutes.add(new Route(Objects.requireNonNull(admitted, "admitted"), chainOf(steps), true));
            return this;
        }

        /**
         * Adds the tail route that accepts every remaining class.
         *
         * @param steps patches to chain for a remaining class, in order
         * @return this builder
         * @throws IllegalStateException when a route was declared after this tail
         */
        public Builder otherwise(final PatchStep... steps) {
            requireOpen();
            closed = true;
            predicateRoutes.add(new Route(EVERY_CLASS, chainOf(steps), true));
            return this;
        }

        /**
         * Builds the immutable router.
         *
         * @return the router with resolved route order
         * @throws IllegalStateException when an exact route shadows a registered prefix
         */
        public BytecodePatchRouter build() {
            for (final String internalName : exactRoutes.keySet()) {
                for (final String prefix : prefixes) {
                    if (internalName.startsWith(prefix)) {
                        throw new IllegalStateException("exact route " + internalName + " shadows prefix route "
                                + prefix + ", which would change dispatch order");
                    }
                }
            }
            return new BytecodePatchRouter(
                    Collections.unmodifiableMap(new LinkedHashMap<>(exactRoutes)),
                    predicateRoutes.toArray(Route[]::new),
                    Set.copyOf(prefixes));
        }

        private static PatchStep[] chainOf(final PatchStep... steps) {
            Objects.requireNonNull(steps, "steps");
            if (steps.length == 0) {
                throw new IllegalArgumentException("a route needs at least one patch step");
            }
            final PatchStep[] chain = new PatchStep[steps.length];
            for (int i = 0; i < steps.length; i++) {
                chain[i] = Objects.requireNonNull(steps[i], "step");
            }
            return chain;
        }

        private void requireOpen() {
            if (closed) {
                throw new IllegalStateException("the otherwise route must be declared last");
            }
        }
    }

    /**
     * One predicate route: its admission predicate, its steps, and its release rule.
     *
     * @param admitted predicate naming the classes this route may patch
     * @param steps patches to chain for a matching class, in declaration order
     * @param claimsClass whether a declining patch still ends dispatch
     */
    private record Route(Predicate<String> admitted, PatchStep[] steps, boolean claimsClass) {}
}
