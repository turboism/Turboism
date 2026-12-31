package dev.turboism.plugin.mcp.transport;

import dev.turboism.plugin.mcp.support.McpOperationEffect;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Orthogonal session-level capability scope preset used to filter visible MCP tools and,
 * when strict scope is enabled, enforce execution boundaries.
 */
public enum McpCapabilityScope {
    /** All registered tools across every domain and effect. */
    ALL("all"),
    /** Strictly read-only tools ({@link McpOperationEffect#READ}) across all domains. */
    READ_ONLY("read_only"),
    /** Modeling, rigging, deformer, mesh, texture, physics, and validation workflows. */
    MODELING("modeling"),
    /** Animation timeline, keyframe, expression/pose, motion sync, physics, and export workflows. */
    ANIMATION("animation"),
    /** Direct model authoring, geometry, parameters, deformers, history, and transactions. */
    AUTHORING("authoring");

    private static final Set<String> FOUNDATION_DOMAINS =
            Set.of("capabilities", "documents", "history", "mcp", "transaction", "validation");

    /**
     * Domains intentionally restricted to {@link #ALL} (plus {@link #READ_ONLY} for their
     * {@link McpOperationEffect#READ} operations) rather than widened into narrower workflow scopes.
     */
    private static final Set<String> ALL_ONLY_EXEMPT_DOMAINS = Set.of("editor_commands", "external_app", "plugins");

    private static final Set<String> MODELING_DOMAINS = Set.of(
            "art_paths",
            "assets",
            "atlas",
            "authoring",
            "auto_face",
            "auto_yure",
            "capabilities",
            "deform_brush",
            "deformer",
            "documents",
            "draft",
            "drawables",
            "effect_parameter_groups",
            "export",
            "files",
            "glues",
            "history",
            "mcp",
            "model_objects",
            "modeling",
            "parameter_bindings",
            "parameter_controller",
            "parameters",
            "physics",
            "reference",
            "render",
            "rig",
            "rotate_3d",
            "shape",
            "temp_snapshot",
            "templates",
            "textures",
            "transaction",
            "validation");

    private static final Set<String> ANIMATION_DOMAINS = Set.of(
            "animation",
            "capabilities",
            "documents",
            "export",
            "expression_pose",
            "files",
            "history",
            "mcp",
            "motion_sync",
            "ow",
            "parameters",
            "physics",
            "reference",
            "render",
            "transaction",
            "validation");

    private static final Set<String> AUTHORING_DOMAINS = Set.of(
            "art_paths",
            "assets",
            "atlas",
            "authoring",
            "capabilities",
            "deform_brush",
            "deformer",
            "documents",
            "draft",
            "drawables",
            "files",
            "glues",
            "history",
            "mcp",
            "model_objects",
            "modeling",
            "parameter_bindings",
            "parameters",
            "rig",
            "shape",
            "temp_snapshot",
            "textures",
            "transaction",
            "validation");

    private final String wireName;

    McpCapabilityScope(final String wireName) {
        this.wireName = wireName;
    }

    /**
     * Returns the canonical wire value for this capability scope.
     *
     * @return the lowercase wire name
     */
    public String wireName() {
        return wireName;
    }

    /**
     * Reports whether a tool with the given {@code domain} and {@code effect} belongs to this scope.
     *
     * @param domain normalized tool domain prefix
     * @param effect tool operation side-effect class
     * @return {@code true} if the tool falls within this capability scope
     */
    public boolean matches(final String domain, final McpOperationEffect effect) {
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(effect, "effect");
        return switch (this) {
            case ALL -> true;
            case READ_ONLY -> effect == McpOperationEffect.READ;
            case MODELING -> MODELING_DOMAINS.contains(domain) || FOUNDATION_DOMAINS.contains(domain);
            case ANIMATION -> ANIMATION_DOMAINS.contains(domain) || FOUNDATION_DOMAINS.contains(domain);
            case AUTHORING -> AUTHORING_DOMAINS.contains(domain) || FOUNDATION_DOMAINS.contains(domain);
        };
    }

    /**
     * Reports whether the supplied registered tool belongs to this capability scope.
     *
     * @param tool the registered tool
     * @return {@code true} if the tool falls within this capability scope
     */
    public boolean matches(final McpRegisteredTool tool) {
        Objects.requireNonNull(tool, "tool");
        return matches(tool.domain(), tool.effect());
    }

    /**
     * Computes the immutable set of capability scopes that include a tool with the given
     * {@code domain} and {@code effect}.
     *
     * @param domain normalized tool domain prefix
     * @param effect tool operation side-effect class
     * @return immutable set of matching capability scopes
     */
    public static Set<McpCapabilityScope> scopesFor(final String domain, final McpOperationEffect effect) {
        final EnumSet<McpCapabilityScope> matched = EnumSet.noneOf(McpCapabilityScope.class);
        for (final McpCapabilityScope scope : values()) {
            if (scope.matches(domain, effect)) {
                matched.add(scope);
            }
        }
        return Collections.unmodifiableSet(matched);
    }

    /**
     * Reports whether the supplied normalized tool domain is explicitly classified by at least one
     * named capability scope ({@link #MODELING}, {@link #ANIMATION}, or {@link #AUTHORING}) or
     * explicitly exempted as {@link #ALL}-only.
     *
     * @param domain normalized tool domain prefix
     * @return {@code true} if the domain is classified or explicitly exempted
     */
    public static boolean isClassifiedDomain(final String domain) {
        Objects.requireNonNull(domain, "domain");
        return FOUNDATION_DOMAINS.contains(domain)
                || MODELING_DOMAINS.contains(domain)
                || ANIMATION_DOMAINS.contains(domain)
                || AUTHORING_DOMAINS.contains(domain)
                || ALL_ONLY_EXEMPT_DOMAINS.contains(domain);
    }

    /**
     * Parses a wire header or CLI value into an {@link McpCapabilityScope}.
     *
     * <p>A {@code null} or blank value defaults to {@link #ALL} for backward compatibility.</p>
     *
     * @param raw the raw header or CLI value
     * @return the parsed capability scope
     * @throws IllegalArgumentException if the value is not a recognized capability scope
     */
    public static McpCapabilityScope parse(final String raw) {
        if (raw == null || raw.isBlank()) {
            return ALL;
        }
        final String normalized = raw.strip().toLowerCase(Locale.ROOT);
        for (final McpCapabilityScope scope : values()) {
            if (scope.wireName.equals(normalized)) {
                return scope;
            }
        }
        throw new IllegalArgumentException("Unsupported tool scope: '"
                + raw.strip()
                + "' (expected one of: read_only, modeling, animation, authoring, all)");
    }
}
