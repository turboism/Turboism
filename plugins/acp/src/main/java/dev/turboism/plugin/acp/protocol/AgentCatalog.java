package dev.turboism.plugin.acp.protocol;

import dev.turboism.plugin.acp.support.AgentProfile;
import dev.turboism.plugin.acp.support.AgentProfileCatalog;
import java.util.List;
import java.util.Optional;

/** Built-in native CLI providers and compatible ACP agents. */
public final class AgentCatalog {

    /** Cross-package constant or field for custom agent id. */
    public static final String CUSTOM_AGENT_ID = AgentProfileCatalog.CUSTOM_AGENT_ID;

    private AgentCatalog() {}

    /**
     * Handles profiles.
     *
     * @return the result
     */
    public static List<AgentProfile> profiles() {
        return AgentProfileCatalog.profiles();
    }

    /**
     * Handles profile.
     *
     * @param id the id
     * @return the result
     */
    public static Optional<AgentProfile> profile(final String id) {
        return AgentProfileCatalog.profile(id);
    }

    /** Fallback agent ID when no catalog agent executable is found on the system. */
    static String fallbackAgentId() {
        return AgentProfileCatalog.defaultAgentId();
    }

    /** Finds the first catalog profile whose executable candidate is discovered. */
    static Optional<AgentProfile> findFirstAvailable() {
        for (AgentProfile profile : AgentProfileCatalog.profiles()) {
            final Optional<java.nio.file.Path> located = AgentAvailability.locate(profile);
            if (located.isPresent()) {
                return Optional.of(profile);
            }
        }
        return Optional.empty();
    }

    /** Returns all catalog profiles currently discovered on this system. */
    static List<AgentProfile> availableProfiles() {
        final java.util.ArrayList<AgentProfile> available = new java.util.ArrayList<>();
        for (AgentProfile profile : AgentProfileCatalog.profiles()) {
            final Optional<java.nio.file.Path> located = AgentAvailability.locate(profile);
            if (located.isPresent()) {
                available.add(profile);
            }
        }
        return List.copyOf(available);
    }

    /**
     * Returns the catalog default fallback agent ID without performing background probes.
     * @return the result
     */
    public static String defaultAgentId() {
        return fallbackAgentId();
    }
}
