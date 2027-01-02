package dev.turboism.bootstrap.weave;

import java.lang.instrument.Instrumentation;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * The two JVM retransformation operations a hook phase needs.
 *
 * <p>A phase combines the deferred weaves of one install step into a single {@code retransformClasses}
 * call only when every weave shares one retransform-capable gateway. This seam isolates that decision
 * and that call from the scheduling rules, so a test supplies a fake gateway instead of a live JVM.</p>
 */
public interface WeaveRetransform {

    /**
     * @return the production seam, which retransforms through the JVM {@link Instrumentation}
     */
    static WeaveRetransform instrumentation() {
        return InstrumentationGateway.INSTANCE;
    }

    /**
     * Resolves the gateway that can retransform every deferred weave of one phase in a single call.
     *
     * @param weaves the deferred weaves of the phase, in declaration order
     * @return the shared gateway, or empty when the phase must weave hook by hook
     */
    Optional<Gateway> gatewayFor(List<DeferredWeave> weaves);

    /** One gateway a phase retransforms its prepared targets through. */
    @FunctionalInterface
    interface Gateway {

        /**
         * @param targets the classes the phase prepared for retransformation
         * @throws Exception when the JVM rejects the retransformation
         */
        void retransform(Collection<Class<?>> targets) throws Exception;
    }

    /** Production seam: the shared, retransform-capable {@link Instrumentation} of one phase. */
    final class InstrumentationGateway implements WeaveRetransform {

        private static final InstrumentationGateway INSTANCE = new InstrumentationGateway();

        private InstrumentationGateway() {}

        @Override
        public Optional<Gateway> gatewayFor(final List<DeferredWeave> weaves) {
            Instrumentation sharedBase = null;
            Instrumentation gateway = null;
            for (final DeferredWeave weave : weaves) {
                final Instrumentation candidate = weave.instrumentation();
                if (candidate == null) {
                    return Optional.empty();
                }
                final Instrumentation candidateBase = HookInstrumentation.unwrapBase(candidate);
                if (sharedBase == null) {
                    sharedBase = candidateBase;
                    gateway = candidate;
                } else if (sharedBase != candidateBase) {
                    return Optional.empty();
                }
            }
            if (sharedBase == null || !sharedBase.isRetransformClassesSupported()) {
                return Optional.empty();
            }
            final Instrumentation invokeGateway = gateway;
            return Optional.of(targets -> invokeGateway.retransformClasses(targets.toArray(Class<?>[]::new)));
        }
    }
}
