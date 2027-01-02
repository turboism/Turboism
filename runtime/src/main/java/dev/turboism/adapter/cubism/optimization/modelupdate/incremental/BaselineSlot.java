package dev.turboism.adapter.cubism.optimization.modelupdate.incremental;

/**
 * Reusable mutable baseline slot for {@link IncrementalUpdateBridge} so steady-state frames avoid
 * per-frame heap allocation while tracking model, view-context, document, and external mutation
 * identity.
 */
final class BaselineSlot {
    boolean valid;
    Object model;
    Object context;
    Object source;
    Object parameters;
    Object document;
    long modified = Long.MIN_VALUE;
    long externalMutationVersion = Long.MIN_VALUE;
    boolean editing;
    boolean enabled;

    void set(
            final Object model,
            final Object context,
            final Object source,
            final Object parameters,
            final Object document,
            final long modified,
            final long externalMutationVersion,
            final boolean editing,
            final boolean enabled) {
        this.model = model;
        this.context = context;
        this.source = source;
        this.parameters = parameters;
        this.document = document;
        this.modified = modified;
        this.externalMutationVersion = externalMutationVersion;
        this.editing = editing;
        this.enabled = enabled;
        this.valid = true;
    }

    void copyFrom(final BaselineSlot other) {
        this.model = other.model;
        this.context = other.context;
        this.source = other.source;
        this.parameters = other.parameters;
        this.document = other.document;
        this.modified = other.modified;
        this.externalMutationVersion = other.externalMutationVersion;
        this.editing = other.editing;
        this.enabled = other.enabled;
        this.valid = other.valid;
    }

    boolean matches(
            final Object model,
            final Object context,
            final Object source,
            final Object parameters,
            final Object document,
            final long modified,
            final long externalMutationVersion) {
        return valid
                && enabled
                && !editing
                && this.model == model
                && this.context == context
                && this.source == source
                && this.parameters == parameters
                && this.document == document
                && this.modified == modified
                && this.externalMutationVersion == externalMutationVersion;
    }

    void clear() {
        valid = false;
        model = null;
        context = null;
        source = null;
        parameters = null;
        document = null;
        modified = Long.MIN_VALUE;
        externalMutationVersion = Long.MIN_VALUE;
        editing = false;
        enabled = false;
    }
}
