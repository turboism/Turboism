package dev.turboism.plugin.acp.support;
/** Wire protocol spoken by the installed executable; independent from its display identity. */
public enum AgentProtocol {
    /** Enum constant representing acp. */
    ACP,
    /** Enum constant representing codex. */
    CODEX,
    /** Enum constant representing claude. */
    CLAUDE,
    /** Enum constant representing pi. */
    PI;

    /**
     * Handles for executable.
     *
     * @param profile the profile
     * @param executable the executable
     * @return the result
     */
    public static AgentProtocol forExecutable(final AgentProfile profile, final java.nio.file.Path executable) {
        final String name = normalizedExecutableName(executable);
        return switch (profile.id()) {
            case "codex" -> name.equals("codex") ? CODEX : ACP;
            case "claude" -> name.equals("claude") ? CLAUDE : ACP;
            case "pi" -> name.equals("pi") ? PI : ACP;
            default -> ACP;
        };
    }

    static String normalizedExecutableName(final java.nio.file.Path executable) {
        final java.nio.file.Path fileName = executable.getFileName();
        return fileName == null
                ? ""
                : fileName.toString().toLowerCase(java.util.Locale.ROOT).replaceFirst("\\.(exe|cmd|bat|com)$", "");
    }
}
