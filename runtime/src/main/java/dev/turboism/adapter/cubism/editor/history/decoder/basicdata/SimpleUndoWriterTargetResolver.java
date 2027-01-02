package dev.turboism.adapter.cubism.editor.history.decoder.basicdata;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Stateless, JSON-driven resolver that normalizes {@code SimpleUndo} wrapper targets
 * ({@code *_forUndo} / {@code *_forundo}) to the underlying host object identity and any declared
 * secondary live-read host objects.
 *
 * <p>Shared by {@code GroupUndoDecoder} (for writer conflict detection) and
 * {@code BasicDataUndoDecoder} (for unwrapping the primary target and reading secondary live-read
 * hosts), ensuring conflict keys strictly match the host objects read for live post-state.</p>
 */
public final class SimpleUndoWriterTargetResolver {

    /** Classpath resource path for the declarative wrapper target catalog. */
    public static final String RESOURCE_PATH = "/dev/turboism/adapter/cubism/editor-history-writer-targets.json";

    private static final String EXPECTED_FORMAT = "turboism.editor-history-writer-targets/v1";
    private static final int EXPECTED_SCHEMA_VERSION = 1;

    private static final Catalog CATALOG = loadCatalog(RESOURCE_PATH);

    private SimpleUndoWriterTargetResolver() {}

    /**
     * Returns whether the bundled wrapper target catalog loaded successfully.
     *
     * @return {@code true} if the catalog parsed and validated cleanly
     */
    public static boolean isLoaded() {
        return CATALOG.loaded();
    }

    /**
     * Returns the ordered list of declared wrapper target rules.
     *
     * @return immutable list of wrapper target rules
     */
    public static List<WrapperTargetRule> rules() {
        return CATALOG.rules();
    }

    /**
     * Parses and validates a writer target catalog JSON stream.
     *
     * @param stream JSON input stream
     * @return parsed catalog
     * @throws IOException if reading the stream fails
     */
    public static Catalog parseCatalog(final InputStream stream) throws IOException {
        final JsonNode root = RuntimeJson.strict().readTree(stream);
        final String format = requiredText(root, "format");
        if (!EXPECTED_FORMAT.equals(format)) {
            throw new IllegalArgumentException("Unexpected writer target catalog format: " + format);
        }
        final int schemaVersion = root.path("schemaVersion").asInt(-1);
        if (schemaVersion != EXPECTED_SCHEMA_VERSION) {
            throw new IllegalArgumentException("Unexpected writer target catalog schemaVersion: " + schemaVersion);
        }
        final JsonNode wrappersNode = root.path("wrappers");
        if (!wrappersNode.isArray() || wrappersNode.isEmpty()) {
            throw new IllegalArgumentException("Writer target catalog must declare a non-empty wrappers array");
        }
        final List<WrapperTargetRule> rules = new ArrayList<>();
        final Map<String, WrapperTargetRule> byClassAlias = new LinkedHashMap<>();
        for (final JsonNode node : wrappersNode) {
            final String classAlias = requiredText(node, "classAlias");
            final String originalAlias = requiredText(node, "originalAlias");
            final List<SecondaryLiveHost> secondaryLiveHosts = new ArrayList<>();
            final JsonNode secondaryNode = node.path("secondaryLiveHosts");
            if (!secondaryNode.isMissingNode() && !secondaryNode.isNull()) {
                if (!secondaryNode.isArray()) {
                    throw new IllegalArgumentException(
                            "secondaryLiveHosts must be an array for wrapper: " + classAlias);
                }
                for (final JsonNode hostNode : secondaryNode) {
                    final String methodAlias = requiredText(hostNode, "methodAlias");
                    final String guardClassAlias = optionalText(hostNode, "guardClassAlias");
                    secondaryLiveHosts.add(new SecondaryLiveHost(guardClassAlias, methodAlias));
                }
            }
            final WrapperTargetRule rule =
                    new WrapperTargetRule(classAlias, originalAlias, List.copyOf(secondaryLiveHosts));
            if (byClassAlias.put(classAlias, rule) != null) {
                throw new IllegalArgumentException("Duplicate wrapper classAlias in catalog: " + classAlias);
            }
            rules.add(rule);
        }
        return new Catalog(true, List.copyOf(rules), Map.copyOf(byClassAlias));
    }

    /**
     * Resolves all canonical writer conflict target references for a non-null {@code SimpleUndo}
     * target object.
     *
     * <p>When {@code target} matches a declared wrapper family, unwraps the underlying host object
     * and any declared secondary live-read host objects. Fails closed
     * ({@link TargetResolution#unresolved()}) if the catalog is unavailable, an alias is
     * unauthorized, or an unwrap invocation throws or returns {@code null}.</p>
     *
     * @param resolver verified member resolver for alias authorization checks
     * @param lookup verified call-site lookup adapter
     * @param target raw {@code SimpleUndo} target object
     * @return target resolution containing canonical host identity references or unresolved status
     */
    public static TargetResolution resolveWriterTargets(
            final VerifiedMemberResolver resolver, final CallSiteLookup lookup, final Object target) {
        if (target == null || resolver == null || lookup == null || !CATALOG.loaded()) {
            return TargetResolution.unresolved();
        }
        for (final WrapperTargetRule rule : CATALOG.rules()) {
            if (!resolver.hasAlias(rule.classAlias())) {
                continue;
            }
            final boolean matches;
            try {
                matches = lookup.isExactClass(rule.classAlias(), target);
            } catch (final RuntimeException unavailable) {
                return TargetResolution.unresolved();
            }
            if (!matches) {
                continue;
            }
            if (!resolver.hasAlias(rule.originalAlias())) {
                return TargetResolution.unresolved();
            }
            final Object primaryTarget;
            try {
                primaryTarget = lookup.readMember(rule.originalAlias(), target);
            } catch (final RuntimeException unavailable) {
                return TargetResolution.unresolved();
            }
            if (primaryTarget == null) {
                return TargetResolution.unresolved();
            }
            if (rule.secondaryLiveHosts().isEmpty()) {
                return TargetResolution.unwrapped(List.of(primaryTarget));
            }
            final List<Object> targets =
                    new ArrayList<>(1 + rule.secondaryLiveHosts().size());
            targets.add(primaryTarget);
            for (final SecondaryLiveHost secondary : rule.secondaryLiveHosts()) {
                if (secondary.guardClassAlias() != null && !resolver.hasAlias(secondary.guardClassAlias())) {
                    return TargetResolution.unresolved();
                }
                if (!resolver.hasAlias(secondary.methodAlias())) {
                    return TargetResolution.unresolved();
                }
                final Object secondaryTarget;
                try {
                    if (secondary.guardClassAlias() != null
                            && !lookup.isInstance(secondary.guardClassAlias(), primaryTarget)) {
                        continue;
                    }
                    secondaryTarget = lookup.readMember(secondary.methodAlias(), primaryTarget);
                } catch (final RuntimeException unavailable) {
                    return TargetResolution.unresolved();
                }
                if (secondaryTarget != null && !containsByIdentity(targets, secondaryTarget)) {
                    targets.add(secondaryTarget);
                }
            }
            return TargetResolution.unwrapped(List.copyOf(targets));
        }
        return TargetResolution.direct(target);
    }

    /**
     * Unwraps the primary underlying host target for a matched wrapper {@code classAlias}.
     *
     * @param resolver verified member resolver for alias authorization checks
     * @param lookup verified call-site lookup adapter
     * @param classAlias matched wrapper class alias
     * @param target wrapper instance
     * @return the unwrapped host object, or {@code null} if the rule or alias is unavailable or the
     *     wrapper holds no target reference
     */
    public static Object unwrapPrimary(
            final VerifiedMemberResolver resolver,
            final CallSiteLookup lookup,
            final String classAlias,
            final Object target) {
        if (target == null || !CATALOG.loaded()) {
            return null;
        }
        final WrapperTargetRule rule = CATALOG.byClassAlias().get(classAlias);
        if (rule == null || !resolver.hasAlias(rule.originalAlias())) {
            return null;
        }
        return lookup.readMember(rule.originalAlias(), target);
    }

    /**
     * Reads a declared secondary live-read host object from {@code primaryTarget} for a matched
     * wrapper {@code classAlias}.
     *
     * @param lookup verified call-site lookup adapter
     * @param classAlias matched wrapper class alias
     * @param methodAlias secondary live-read host accessor alias
     * @param primaryTarget unwrapped primary host object
     * @return the secondary live-read host object, or {@code null} when guarded out or absent
     */
    public static Object resolveSecondaryLiveHost(
            final CallSiteLookup lookup,
            final String classAlias,
            final String methodAlias,
            final Object primaryTarget) {
        if (primaryTarget == null || !CATALOG.loaded()) {
            return null;
        }
        final WrapperTargetRule rule = CATALOG.byClassAlias().get(classAlias);
        if (rule == null) {
            return null;
        }
        for (final SecondaryLiveHost secondary : rule.secondaryLiveHosts()) {
            if (!secondary.methodAlias().equals(methodAlias)) {
                continue;
            }
            if (secondary.guardClassAlias() != null && !lookup.isInstance(secondary.guardClassAlias(), primaryTarget)) {
                return null;
            }
            return lookup.readMember(secondary.methodAlias(), primaryTarget);
        }
        return null;
    }

    private static boolean containsByIdentity(final List<Object> items, final Object candidate) {
        for (final Object item : items) {
            if (item == candidate) {
                return true;
            }
        }
        return false;
    }

    private static Catalog loadCatalog(final String resourcePath) {
        try (InputStream stream = SimpleUndoWriterTargetResolver.class.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                return new Catalog(false, List.of(), Map.of());
            }
            return parseCatalog(stream);
        } catch (final IOException | RuntimeException failure) {
            return new Catalog(false, List.of(), Map.of());
        }
    }

    private static String requiredText(final JsonNode node, final String field) {
        final JsonNode value = node.path(field);
        if (!value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing or blank required string field: " + field);
        }
        return value.asText();
    }

    private static String optionalText(final JsonNode node, final String field) {
        final JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        if (!value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException("Optional string field must be non-blank text: " + field);
        }
        return value.asText();
    }

    /** Adapter over verified history decoder call sites for exact class checks and member reads. */
    public interface CallSiteLookup {

        /**
         * Tests whether {@code candidate} has the exact runtime class of {@code classAlias}.
         *
         * @param classAlias verified class selector alias
         * @param candidate object to test
         * @return {@code true} if {@code candidate} matches the exact class
         */
        boolean isExactClass(String classAlias, Object candidate);

        /**
         * Tests whether {@code candidate} is an instance of {@code classAlias}.
         *
         * @param classAlias verified class selector alias
         * @param candidate object to test
         * @return {@code true} if {@code candidate} is an instance of the class
         */
        boolean isInstance(String classAlias, Object candidate);

        /**
         * Reads a verified field or zero-argument method selector from {@code instance}.
         *
         * @param alias verified field or method selector alias
         * @param instance host object instance
         * @return member value
         */
        Object readMember(String alias, Object instance);
    }

    /**
     * Declarative specification of a secondary live-read host reachable from an unwrapped primary
     * host object.
     *
     * @param guardClassAlias optional class alias that {@code primaryTarget} must implement before
     *     invoking {@code methodAlias}
     * @param methodAlias verified method or field alias that returns the secondary live-read host
     */
    public record SecondaryLiveHost(String guardClassAlias, String methodAlias) {
        /**
         * Creates a validated secondary live-read host specification.
         *
         * @param guardClassAlias optional class alias guarding invocation
         * @param methodAlias verified method or field alias returning the secondary host
         */
        public SecondaryLiveHost {
            Objects.requireNonNull(methodAlias, "methodAlias");
        }
    }

    /**
     * Declarative unwrap rule for one {@code *_forUndo} / {@code *_forundo} wrapper class family.
     *
     * @param classAlias verified wrapper class alias
     * @param originalAlias verified field or getter alias returning the underlying host object
     * @param secondaryLiveHosts optional secondary live-read host specifications
     */
    public record WrapperTargetRule(
            String classAlias, String originalAlias, List<SecondaryLiveHost> secondaryLiveHosts) {
        /**
         * Creates a validated wrapper target rule.
         *
         * @param classAlias verified wrapper class alias
         * @param originalAlias verified field or getter alias returning the underlying host object
         * @param secondaryLiveHosts optional secondary live-read host specifications
         */
        public WrapperTargetRule {
            Objects.requireNonNull(classAlias, "classAlias");
            Objects.requireNonNull(originalAlias, "originalAlias");
            secondaryLiveHosts = List.copyOf(Objects.requireNonNull(secondaryLiveHosts, "secondaryLiveHosts"));
        }
    }

    /**
     * Loaded wrapper target catalog snapshot.
     *
     * @param loaded whether the catalog loaded without error
     * @param rules ordered wrapper rules
     * @param byClassAlias rules indexed by {@code classAlias}
     */
    public record Catalog(boolean loaded, List<WrapperTargetRule> rules, Map<String, WrapperTargetRule> byClassAlias) {}

    /**
     * Resolution outcome for a {@code SimpleUndo} target object.
     *
     * @param resolved {@code true} if the target was resolved cleanly, {@code false} to fail closed
     * @param unwrapped {@code true} if the target matched a wrapper rule and was unwrapped
     * @param targets canonical host target identity references
     */
    public record TargetResolution(boolean resolved, boolean unwrapped, List<Object> targets) {

        /**
         * Creates a direct (non-wrapper) target resolution.
         *
         * @param target direct target object
         * @return direct resolution
         */
        public static TargetResolution direct(final Object target) {
            return new TargetResolution(true, false, List.of(target));
        }

        /**
         * Creates an unwrapped wrapper target resolution.
         *
         * @param targets unwrapped primary and secondary host target objects
         * @return unwrapped resolution
         */
        public static TargetResolution unwrapped(final List<Object> targets) {
            return new TargetResolution(true, true, targets);
        }

        /**
         * Creates a fail-closed unresolved outcome.
         *
         * @return unresolved outcome
         */
        public static TargetResolution unresolved() {
            return new TargetResolution(false, false, List.of());
        }
    }
}
