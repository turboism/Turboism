package dev.turboism.plugin.acp.support;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Pure built-in catalog of native CLI providers and compatible ACP agents. */
public final class AgentProfileCatalog {

    /** Reserved agent profile id for user-configured custom commands. */
    public static final String CUSTOM_AGENT_ID = "custom";

    private static final List<AgentProfile> PROFILES = List.of(
            new AgentProfile(
                    "claude",
                    "Claude Code",
                    List.of("claude", "claude-agent-acp"),
                    List.of(),
                    List.of(),
                    "https://code.claude.com/docs/en/setup",
                    "https://code.claude.com"),
            new AgentProfile(
                    "codex",
                    "Codex",
                    List.of("codex", "codex-acp"),
                    List.of(),
                    List.of("login"),
                    "npm install -g @openai/codex",
                    "https://developers.openai.com/codex/cli"),
            new AgentProfile(
                    "gemini",
                    "Gemini CLI",
                    List.of("gemini"),
                    List.of("--experimental-acp"),
                    List.of(),
                    "npm install -g @google/gemini-cli",
                    "https://geminicli.com"),
            new AgentProfile(
                    "opencode",
                    "OpenCode",
                    List.of("opencode"),
                    List.of("acp"),
                    List.of("auth", "login"),
                    "npm install -g opencode-ai",
                    "https://opencode.ai"),
            new AgentProfile(
                    "pi", "Pi", List.of("pi", "pi-acp"), List.of(), List.of(), "https://pi.dev", "https://pi.dev"),
            new AgentProfile(
                    "devin",
                    "Devin CLI",
                    List.of("devin"),
                    List.of("acp"),
                    List.of("auth", "login"),
                    "https://devin.ai",
                    "https://devin.ai"),
            new AgentProfile(
                    "antigravity",
                    "Google Antigravity",
                    List.of("agy", "agy-acp"),
                    List.of("acp"),
                    List.of("acp", "--login"),
                    Map.of("agy-acp", List.of()),
                    Map.of("agy-acp", List.of()),
                    "https://antigravity.google",
                    "https://antigravity.google"),
            new AgentProfile(
                    "deepseek",
                    "DeepSeek Harness",
                    List.of("dsh"),
                    List.of("--profile", "acp"),
                    List.of(),
                    "npm install -g @deepseek-ai/dsh",
                    "https://www.deepseek.com/harness/"),
            new AgentProfile(
                    "vibe",
                    "Mistral Vibe",
                    List.of("vibe-acp"),
                    List.of(),
                    List.of("--setup"),
                    "uv tool install --python 3.14 mistral-vibe",
                    "https://github.com/mistralai/mistral-vibe"));

    private AgentProfileCatalog() {}

    /**
     * Returns all built-in agent profiles in display priority order.
     *
     * @return immutable list of built-in agent profiles
     */
    public static List<AgentProfile> profiles() {
        return PROFILES;
    }

    /**
     * Looks up a built-in agent profile by id.
     *
     * @param id profile identifier
     * @return matching profile, if present
     */
    public static Optional<AgentProfile> profile(final String id) {
        return PROFILES.stream().filter(profile -> profile.id().equals(id)).findFirst();
    }

    /**
     * Returns the catalog default fallback agent id without performing background probes.
     *
     * @return default agent profile id
     */
    public static String defaultAgentId() {
        return PROFILES.get(0).id();
    }
}
