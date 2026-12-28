package dev.turboism.mapping.draft;

/** Invocation shape allowed by a review recipe. */
public enum InvocationConstraint {
    /** Matches only virtual/interface/special instance invocations. */
    INSTANCE,
    /** Matches only {@code invokestatic} invocations. */
    STATIC,
    /** Matches both instance and static invocations. */
    ANY
}
