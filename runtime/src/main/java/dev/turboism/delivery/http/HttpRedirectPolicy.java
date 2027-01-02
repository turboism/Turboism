package dev.turboism.delivery.http;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Objects;
import java.util.Set;

/** Explicit, bounded HTTP redirect resolution with caller-supplied URI and protocol validation. */
public final class HttpRedirectPolicy {

    /** HTTP status codes treated as redirects when explicit redirect handling is enabled. */
    public static final Set<Integer> REDIRECT_STATUSES = Set.of(301, 302, 303, 307, 308);

    private HttpRedirectPolicy() {}

    /** Validator invoked for each resolved redirect hop before following it. */
    @FunctionalInterface
    public interface RedirectValidator {
        /**
         * Validates a resolved redirect target URI.
         *
         * @param hopIndex zero-based redirect hop index
         * @param status HTTP redirect status code
         * @param nextUri resolved target URI
         * @throws IOException if the redirect target is not approved
         */
        void validate(int hopIndex, int status, URI nextUri) throws IOException;
    }

    /**
     * Returns whether {@code status} is a standard HTTP redirect status code.
     *
     * @param status HTTP response status code
     * @return {@code true} if {@code status} is in {@link #REDIRECT_STATUSES}
     */
    public static boolean isRedirect(final int status) {
        return REDIRECT_STATUSES.contains(status);
    }

    /**
     * Resolves and validates the next redirect target URI while enforcing {@code maxRedirects}.
     *
     * @param connection HTTP connection that returned {@code status}
     * @param currentUri URI of the current hop
     * @param status HTTP redirect status code
     * @param redirectsSoFar zero-based number of redirects already followed
     * @param maxRedirects maximum allowed redirect hops
     * @param validator protocol/host allowlist validator
     * @return validated target URI for the next hop
     * @throws IOException if the hop limit is exceeded, {@code Location} is missing/invalid, or validation fails
     */
    public static URI resolveNextHop(
            final HttpURLConnection connection,
            final URI currentUri,
            final int status,
            final int redirectsSoFar,
            final int maxRedirects,
            final RedirectValidator validator)
            throws IOException {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(currentUri, "currentUri");
        Objects.requireNonNull(validator, "validator");
        if (redirectsSoFar >= maxRedirects) {
            throw new IOException("artifact download exceeded max redirects (" + maxRedirects + ")");
        }
        final String location = connection.getHeaderField("Location");
        if (location == null || location.isBlank()) {
            throw new IOException("redirect response missing Location header");
        }
        final URI nextUri;
        try {
            nextUri = currentUri.resolve(location.trim());
        } catch (IllegalArgumentException badRedirect) {
            throw new IOException("invalid redirect Location URI", badRedirect);
        }
        validator.validate(redirectsSoFar, status, nextUri);
        return nextUri;
    }
}
