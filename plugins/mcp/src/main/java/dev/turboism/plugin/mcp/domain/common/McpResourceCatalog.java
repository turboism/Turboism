package dev.turboism.plugin.mcp.domain.common;

import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpResourceProvider;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Discoverable MCP resources and resource templates. */
public final class McpResourceCatalog implements McpResourceProvider {

    /** Reader definition for reader. */
    @FunctionalInterface
    public interface Reader {
        /**
         * Handles read.
         *
         * @param uri uri
         * @return result of read
         */
        public List<Map<String, Object>> read(String uri);
    }

    private final List<Map<String, Object>> resources;
    private final List<Map<String, Object>> templates;
    private final Reader reader;

    /**
     * Creates a new {@link McpResourceCatalog} instance.
     *
     * @param resources resources
     * @param templates templates
     * @param reader reader
     */
    public McpResourceCatalog(
            final List<Map<String, Object>> resources, final List<Map<String, Object>> templates, final Reader reader) {
        this.resources = List.copyOf(Objects.requireNonNull(resources, "resources"));
        this.templates = List.copyOf(Objects.requireNonNull(templates, "templates"));
        this.reader = Objects.requireNonNull(reader, "reader");
    }

    /**
     * Handles empty.
     *
     * @return the result
     */
    public static McpResourceCatalog empty() {
        return new McpResourceCatalog(List.of(), List.of(), uri -> {
            throw new ResourceNotFound(uri);
        });
    }

    @Override
    public List<Map<String, Object>> resources() {
        return resources;
    }

    @Override
    public List<Map<String, Object>> templates() {
        return templates;
    }

    /**
     * Reports whether {@code uri} matches a registered static resource, supported query variant,
     * or resource template in this catalog.
     * @param uri the uri
     * @return the result
     */
    @Override
    public boolean supportsUri(final String uri) {
        if (uri == null || uri.isBlank()) return false;
        final String base = McpListQuery.base(uri);
        for (Map<String, Object> resource : resources) {
            final Object registered = resource.get("uri");
            if (!(registered instanceof String resourceUri)) continue;
            if (uri.equals(resourceUri)) return true;
            if (uri.equals(McpDomainConstants.ACTIVE_DOCUMENT_URI + "?view=full")
                    && McpDomainConstants.ACTIVE_DOCUMENT_URI.equals(resourceUri)) {
                return true;
            }
            if (base.equals(resourceUri)
                    && (McpDomainConstants.MODEL_OVERVIEW_URI.equals(resourceUri)
                            || McpDomainConstants.CLIP_MASKS_URI.equals(resourceUri)
                            || McpDomainConstants.PARAMETERS_URI.equals(resourceUri))) {
                return true;
            }
        }
        for (Map<String, Object> template : templates) {
            final Object rawTemplate = template.get("uriTemplate");
            if (rawTemplate instanceof String uriTemplate && matchesTemplate(uriTemplate, uri)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesTemplate(final String template, final String uri) {
        if (uri.indexOf('?') >= 0 || uri.indexOf('#') >= 0) return false;
        final int open = template.indexOf('{');
        final int close = template.indexOf('}', open + 1);
        if (open < 0 || close < 0) return template.equals(uri);
        final String prefix = template.substring(0, open);
        final String suffix = template.substring(close + 1);
        if (!uri.startsWith(prefix) || !uri.endsWith(suffix)) return false;
        if (uri.length() <= prefix.length() + suffix.length()) return false;
        final String segment = uri.substring(prefix.length(), uri.length() - suffix.length());
        return !segment.isEmpty() && segment.indexOf('/') < 0;
    }

    /**
     * Handles combine.
     *
     * @param catalogs the catalogs
     * @return the result
     */
    public static McpResourceCatalog combine(final McpResourceCatalog... catalogs) {
        Objects.requireNonNull(catalogs, "catalogs");
        final java.util.ArrayList<Map<String, Object>> resources = new java.util.ArrayList<>();
        final java.util.ArrayList<Map<String, Object>> templates = new java.util.ArrayList<>();
        final java.util.ArrayList<McpResourceCatalog> readers = new java.util.ArrayList<>();
        for (McpResourceCatalog catalog : catalogs) {
            final McpResourceCatalog checked = Objects.requireNonNull(catalog, "catalog");
            resources.addAll(checked.resources());
            templates.addAll(checked.templates());
            readers.add(checked);
        }
        return new McpResourceCatalog(resources, templates, uri -> {
            for (McpResourceCatalog reader : readers) {
                try {
                    return reader.read(uri);
                } catch (ResourceNotFound ignored) {
                    // Try the next resource domain.
                }
            }
            throw new ResourceNotFound(uri);
        });
    }

    @Override
    public List<Map<String, Object>> read(final String uri) {
        final List<Map<String, Object>> contents;
        try {
            contents = reader.read(uri);
        } catch (RuntimeException failure) {
            throw classify(failure);
        }
        classifyStructuredFailure(contents);
        return contents;
    }

    private static void classifyStructuredFailure(final List<Map<String, Object>> contents) {
        if (contents.size() != 1) return;
        final Object textValue = contents.get(0).get("text");
        if (!(textValue instanceof String text)) return;
        final Map<String, ?> output;
        try {
            output = Json.parseObject(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (RuntimeException ignored) {
            return;
        }
        if (!Boolean.FALSE.equals(output.get("ok"))) return;
        if (!(output.get("error") instanceof Map<?, ?> error)) return;
        final Object codeValue = error.get("code");
        final Object messageValue = error.get("message");
        final String message =
                messageValue instanceof String value && !value.isBlank() ? value : "resource read failed";
        if ("PERMISSION_DENIED".equals(codeValue)) {
            throw new ResourceFailure(ResourceFailure.Kind.PERMISSION_DENIED, message, null);
        }
        if ("STALE_STATE".equals(codeValue)) {
            throw new ResourceFailure(ResourceFailure.Kind.STALE_STATE, message, null);
        }
        if ("UNAVAILABLE".equals(codeValue)
                || "UNSUPPORTED".equals(codeValue)
                || "HISTORY_UNAVAILABLE".equals(codeValue)) {
            throw new ResourceFailure(ResourceFailure.Kind.UNAVAILABLE, message, null);
        }
        throw new ResourceFailure(ResourceFailure.Kind.FAILED, "resource read failed", null);
    }

    /**
     * Handles classify.
     *
     * @param failure failure
     * @return result of classify
     */
    public static RuntimeException classify(final RuntimeException failure) {
        Objects.requireNonNull(failure, "failure");
        if (failure instanceof ResourceFailure
                || failure instanceof ResourceNotFound
                || failure instanceof java.util.concurrent.CancellationException) {
            return failure;
        }
        if (failure instanceof McpExpectedState.ValidationException validation) {
            return switch (validation.code()) {
                case "STALE_STATE" ->
                    new ResourceFailure(ResourceFailure.Kind.STALE_STATE, safeMessage(validation), validation);
                case "INVALID_ARGUMENT" ->
                    new ResourceFailure(ResourceFailure.Kind.INVALID_QUERY, safeMessage(validation), validation);
                case "HISTORY_UNAVAILABLE", "NO_ACTIVE_DOCUMENT", "NO_ACTIVE_MODEL" ->
                    new ResourceFailure(
                            ResourceFailure.Kind.UNAVAILABLE,
                            validation.code() + ": " + safeMessage(validation),
                            validation);
                default -> new ResourceFailure(ResourceFailure.Kind.FAILED, "resource read failed", validation);
            };
        }
        if (failure instanceof McpDomainSupport.Stale) {
            return new ResourceFailure(ResourceFailure.Kind.STALE_STATE, safeMessage(failure), failure);
        }
        if (failure instanceof CubismPermissionException || failure instanceof SecurityException) {
            return new ResourceFailure(ResourceFailure.Kind.PERMISSION_DENIED, safeMessage(failure), failure);
        }
        if (failure instanceof UnsupportedOperationException) {
            return new ResourceFailure(ResourceFailure.Kind.UNAVAILABLE, safeMessage(failure), failure);
        }
        if (failure instanceof McpExecutionBridge.ExecutionFailure) {
            final String message = safeMessage(failure);
            if (message.toLowerCase(java.util.Locale.ROOT).contains("timed out")) {
                return new ResourceFailure(ResourceFailure.Kind.TIMEOUT, message, failure);
            }
        }
        return new ResourceFailure(ResourceFailure.Kind.FAILED, "resource read failed", failure);
    }

    /** Cross-package type {@code ResourceNotFound}. */
    public static final class ResourceNotFound extends McpResourceProvider.ResourceNotFoundException {
        /**
         * Creates a new {@code ResourceNotFound} instance.
         *
         * @param uri the uri
         */
        public ResourceNotFound(final String uri) {
            super(uri);
        }
    }

    /** Cross-package type {@code ResourceFailure}. */
    public static final class ResourceFailure extends McpResourceProvider.ResourceFailureException {
        /** Cross-package type {@code Kind}. */
        public enum Kind {
            /** Enum constant representing invalid query. */
            INVALID_QUERY(McpResourceProvider.FailureKind.INVALID_QUERY),
            /** Enum constant representing permission denied. */
            PERMISSION_DENIED(McpResourceProvider.FailureKind.PERMISSION_DENIED),
            /** Enum constant representing unavailable. */
            UNAVAILABLE(McpResourceProvider.FailureKind.UNAVAILABLE),
            /** Enum constant representing timeout. */
            TIMEOUT(McpResourceProvider.FailureKind.TIMEOUT),
            /** Enum constant representing stale state. */
            STALE_STATE(McpResourceProvider.FailureKind.STALE_STATE),
            /** Enum constant representing failed. */
            FAILED(McpResourceProvider.FailureKind.FAILED);

            private final McpResourceProvider.FailureKind transportKind;

            Kind(final McpResourceProvider.FailureKind transportKind) {
                this.transportKind = transportKind;
            }
        }

        /** Failure classification for this resource read. */
        private final Kind kind;

        /**
         * Creates a new {@code ResourceFailure} instance.
         *
         * @param kind the kind
         * @param message the message
         * @param cause the cause
         */
        public ResourceFailure(final Kind kind, final String message, final Throwable cause) {
            super(Objects.requireNonNull(kind, "kind").transportKind, message, cause);
            this.kind = kind;
        }

        /**
         * Handles kind.
         *
         * @return the result
         */
        public Kind kind() {
            return kind;
        }
    }
}
