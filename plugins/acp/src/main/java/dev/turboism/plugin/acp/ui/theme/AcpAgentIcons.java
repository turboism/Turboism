package dev.turboism.plugin.acp.ui.theme;

import dev.turboism.plugin.acp.protocol.AgentCatalog;
import dev.turboism.plugin.acp.support.AgentProfile;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.Icon;

/** Bundled provider marks, tinted by the current theme. See META-INF/licenses/agent-icons.md. */
public final class AcpAgentIcons {
    private static final Map<String, Icon> ICONS = loadIcons();
    private static final Icon FALLBACK = AcpIcons.icon(AcpIcons.Kind.AGENT);

    private AcpAgentIcons() {}

    /**
     * Returns the themed icon for an agent profile identifier.
     *
     * @param agentId agent profile identifier
     * @return provider icon or fallback agent icon
     */
    public static Icon icon(final String agentId) {
        return ICONS.getOrDefault(agentId, FALLBACK);
    }

    private static Map<String, Icon> loadIcons() {
        final Map<String, Icon> icons = new LinkedHashMap<>();
        for (AgentProfile profile : AgentCatalog.profiles()) {
            final String path = "/icons/agents/" + profile.id() + ".png";
            icons.put(profile.id(), AcpThemedIcon.load(path, 14));
        }
        return Map.copyOf(icons);
    }
}
