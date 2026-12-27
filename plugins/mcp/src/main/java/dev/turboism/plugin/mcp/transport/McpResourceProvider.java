package dev.turboism.plugin.mcp.transport;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Transport-layer port for MCP resource discovery, subscription validation, and reading.
 */
public interface McpResourceProvider {

    /**
     * Returns static resource descriptors.
     *
     * @return list of resource maps
     */
    List<Map<String, Object>> resources();

    /**
     * Returns resource template descriptors.
     *
     * @return list of template maps
     */
    List<Map<String, Object>> templates();

    /**
     * Reports whether {@code uri} is supported by this provider.
     *
     * @param uri resource URI
     * @return true if supported
     */
    boolean supportsUri(String uri);

    /**
     * Reads resource contents for {@code uri}.
     *
     * @param uri resource URI
     * @return list of content entries
     */
    List<Map<String, Object>> read(String uri);

    /** Failure classification for a resource read. */
    enum FailureKind {
        /** Invalid query parameter. */
        INVALID_QUERY,
        /** Missing permission. */
        PERMISSION_DENIED,
        /** Target host or capability unavailable. */
        UNAVAILABLE,
        /** Read timed out. */
        TIMEOUT,
        /** Snapshot state is stale. */
        STALE_STATE,
        /** Generic read failure. */
        FAILED
    }

    /** Exception thrown when a requested resource URI is unknown. */
    class ResourceNotFoundException extends RuntimeException {
        /**
         * Creates a new {@code ResourceNotFoundException}.
         *
         * @param uri the unknown URI
         */
        public ResourceNotFoundException(final String uri) {
            super("Resource not found: " + uri);
        }
    }

    /** Exception thrown when reading a known resource fails with a classified error. */
    class ResourceFailureException extends RuntimeException {
        /** Failure classification for this resource read error. */
        private final FailureKind failureKind;

        /**
         * Creates a new {@code ResourceFailureException}.
         *
         * @param failureKind failure classification
         * @param message error message
         * @param cause optional underlying cause
         */
        public ResourceFailureException(final FailureKind failureKind, final String message, final Throwable cause) {
            super(message, cause);
            this.failureKind = Objects.requireNonNull(failureKind, "failureKind");
        }

        /**
         * Returns the transport-level failure classification.
         *
         * @return the failure kind
         */
        public FailureKind failureKind() {
            return failureKind;
        }
    }
}
