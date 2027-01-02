package dev.turboism.adapter.cubism.editor.bridge;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.util.Objects;

/**
 * Explicit state and prebound host call-site carrier for {@link NativeParameterControllerBridge}
 * and its unidirectional collaborators.
 */
final class ParameterControllerContext implements AutoCloseable {

    private final VerifiedMemberResolver resolver;
    private volatile GeneratedParameterControllerCallSites callSites;
    private volatile boolean closed;

    ParameterControllerContext(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    VerifiedMemberResolver resolver() {
        return resolver;
    }

    boolean isClosed() {
        return closed;
    }

    GeneratedParameterControllerCallSites handles() {
        if (closed) {
            throw new IllegalStateException("NativeParameterControllerBridge is closed.");
        }
        GeneratedParameterControllerCallSites current = callSites;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (closed) {
                throw new IllegalStateException("NativeParameterControllerBridge is closed.");
            }
            current = callSites;
            if (current == null) {
                current = GeneratedParameterControllerCallSites.bind(resolver);
                callSites = current;
            }
            return current;
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        final GeneratedParameterControllerCallSites current = callSites;
        callSites = null;
        if (current != null) {
            current.close();
        }
    }
}
