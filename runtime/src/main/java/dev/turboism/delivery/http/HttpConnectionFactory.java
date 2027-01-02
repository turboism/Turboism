package dev.turboism.delivery.http;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLConnection;
import java.util.Objects;

/** Pluggable HTTP connection factory shared across framework update and plugin directory clients. */
@FunctionalInterface
public interface HttpConnectionFactory {

    /**
     * Opens an unconnected {@link HttpURLConnection} for {@code uri}.
     *
     * @param uri absolute endpoint URI
     * @return an HTTP connection that the caller configures and executes
     * @throws IOException if the connection cannot be opened or is not an {@link HttpURLConnection}
     */
    HttpURLConnection open(URI uri) throws IOException;

    /**
     * Returns the default production {@link HttpConnectionFactory} backed by {@link URI#toURL()}.
     *
     * @return default HTTP connection factory
     */
    static HttpConnectionFactory defaultFactory() {
        return DefaultFactory.INSTANCE;
    }

    /** Holder for the singleton default {@link HttpConnectionFactory}. */
    final class DefaultFactory {
        static final HttpConnectionFactory INSTANCE = uri -> {
            Objects.requireNonNull(uri, "uri");
            final URLConnection opened = uri.toURL().openConnection();
            if (!(opened instanceof HttpURLConnection http)) {
                throw new IOException("URI did not open an HttpURLConnection: " + uri);
            }
            return http;
        };

        private DefaultFactory() {}
    }
}
