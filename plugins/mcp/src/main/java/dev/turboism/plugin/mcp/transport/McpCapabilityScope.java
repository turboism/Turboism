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

    private static final Set<String> MODELING_DOMAINS = Set.of(
            "art_paths",
            "assets",
            "atlas",
            "authoring",
            "auto_face",
            "auto_yure",
            "capabilities",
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
            "parameter_bindings",
            "parameter_controller",
            "parameters",
            "physics",
            "reference",
            "render",
            "rig",
            "rotate_3d",
            "shape",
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
            "deformer",
            "documents",
            "draft",
            "drawables",
            "files",
            "glues",
            "history",
            "mcp",
            "model_objects",
            "parameter_bindings",
            "parameters",
            "rig",
            "shape",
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
