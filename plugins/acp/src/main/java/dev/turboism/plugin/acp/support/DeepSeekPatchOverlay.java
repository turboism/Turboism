package dev.turboism.plugin.acp.support;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Extracts non-UI LLM provider patches from user-configured DeepSeek Harness profiles so
 * {@code dsh --profile acp --patch <overlay>} mounts third-party models natively without altering
 * the user's {@code ~/.dsh} files.
 */
public final class DeepSeekPatchOverlay {

    private static final String DSH_HOME_ENV = "DSH_HOME";
    private static final String DSH_DIRECTORY = ".dsh";
    private static final String PROFILES_DIRECTORY = "profiles";
    private static final String ACP_PROFILE = "acp";
    private static final String PATCH_FILE = "cordis.patch.yml";
    private static final String OVERLAY_FILE = "dsh-llm-overlay.yml";
    private static final List<String> SOURCE_PROFILES = List.of("desktop", "web", "tui");
    private static final String USER_HOME_PROPERTY = "user.home";
    private static final long MAX_PATCH_BYTES = 512L * 1024L;
    private static final String LLM_ID_PREFIX = "llm-";
    private static final String AGENT_DEFAULT_MODEL_ID = "agent-default-model";
    private static final String LLM_PACKAGE_MARKER = "dsh-llm-";

    private DeepSeekPatchOverlay() {}

    /**
     * Prepares an ephemeral {@code --patch} overlay file inside {@code stateDir} containing LLM
     * provider entries from desktop/web/tui profiles not already overridden in the {@code acp}
     * profile.
     *
     * @param stateDir plugin state directory where the overlay file may be written
     * @return path to the overlay file when third-party LLM patches exist
     */
    public static Optional<Path> prepareOverlay(final Path stateDir) {
        return prepareOverlay(System.getenv(), defaultHomeDirectory(), stateDir);
    }

    /**
     * Prepares an ephemeral {@code --patch} overlay file using explicit environment and home
     * directories.
     *
     * @param environment process environment variables
     * @param homeDirectory user home directory
     * @param stateDir plugin state directory where the overlay file may be written
     * @return path to the overlay file when third-party LLM patches exist
     */
    public static Optional<Path> prepareOverlay(
            final Map<String, String> environment, final Path homeDirectory, final Path stateDir) {
        if (stateDir == null) return Optional.empty();
        final Path dshHome = resolveDshHome(environment, homeDirectory);
        if (dshHome == null) return Optional.empty();
        final Path profilesDir = dshHome.resolve(PROFILES_DIRECTORY);
        final Set<String> acpOverriddenIds =
                entryIds(readBoundedText(profilesDir.resolve(ACP_PROFILE).resolve(PATCH_FILE)));
        final List<String> collectedBlocks = new ArrayList<>();
        final Set<String> seenIds = new LinkedHashSet<>(acpOverriddenIds);
        for (String profile : SOURCE_PROFILES) {
            final String content = readBoundedText(profilesDir.resolve(profile).resolve(PATCH_FILE));
            if (content.isBlank()) continue;
            for (PatchEntry entry : splitTopLevelEntries(content)) {
                if (!isLlmPatchEntry(entry)) continue;
                if (!entry.id().isEmpty() && !seenIds.add(entry.id())) continue;
                collectedBlocks.add(entry.rawBlock());
            }
        }
        final Path overlayPath = stateDir.resolve(OVERLAY_FILE);
        if (collectedBlocks.isEmpty()) {
            deleteQuietly(overlayPath);
            return Optional.empty();
        }
        try {
            Files.createDirectories(stateDir);
            final String payload = String.join("\n", collectedBlocks) + "\n";
            Files.writeString(overlayPath, payload, StandardCharsets.UTF_8);
            return Optional.of(overlayPath);
        } catch (IOException failure) {
            return Optional.empty();
        }
    }

    private record PatchEntry(String id, String name, String rawBlock) {}

    private static List<PatchEntry> splitTopLevelEntries(final String yaml) {
        final List<PatchEntry> entries = new ArrayList<>();
        final String[] lines = yaml.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        final StringBuilder current = new StringBuilder();
        String currentId = "";
        String currentName = "";
        boolean inEntry = false;
        for (String line : lines) {
            if (line.startsWith("- ")) {
                if (inEntry) {
                    entries.add(new PatchEntry(
                            currentId, currentName, current.toString().stripTrailing()));
                }
                current.setLength(0);
                current.append(line).append('\n');
                currentId = extractField(line.substring(2), "id");
                currentName = extractField(line.substring(2), "name");
                inEntry = true;
                continue;
            }
            if (!inEntry) continue;
            if (!line.isBlank() && !Character.isWhitespace(line.charAt(0)) && !line.startsWith("#")) {
                entries.add(new PatchEntry(
                        currentId, currentName, current.toString().stripTrailing()));
                inEntry = false;
                current.setLength(0);
                currentId = "";
                currentName = "";
                continue;
            }
            current.append(line).append('\n');
            if (line.startsWith("  ") && !line.startsWith("   ")) {
                final String trimmed = line.strip();
                if (currentId.isEmpty()) currentId = extractField(trimmed, "id");
                if (currentName.isEmpty()) currentName = extractField(trimmed, "name");
            }
        }
        if (inEntry) {
            entries.add(
                    new PatchEntry(currentId, currentName, current.toString().stripTrailing()));
        }
        return entries;
    }

    private static boolean isLlmPatchEntry(final PatchEntry entry) {
        final String lowerId = entry.id().toLowerCase(Locale.ROOT);
        final String lowerName = entry.name().toLowerCase(Locale.ROOT);
        return lowerId.startsWith(LLM_ID_PREFIX)
                || AGENT_DEFAULT_MODEL_ID.equals(lowerId)
                || lowerName.contains(LLM_PACKAGE_MARKER);
    }

    private static Set<String> entryIds(final String yaml) {
        if (yaml.isBlank()) return Set.of();
        final Set<String> ids = new LinkedHashSet<>();
        for (PatchEntry entry : splitTopLevelEntries(yaml)) {
            if (!entry.id().isEmpty()) ids.add(entry.id());
        }
        return ids;
    }

    private static String extractField(final String text, final String key) {
        final String prefix = key + ":";
        if (!text.startsWith(prefix)) return "";
        String value = text.substring(prefix.length()).strip();
        if (value.length() >= 2
                && ((value.startsWith("\"") && value.endsWith("\""))
                        || (value.startsWith("'") && value.endsWith("'")))) {
            value = value.substring(1, value.length() - 1).strip();
        }
        return value;
    }

    private static Path resolveDshHome(final Map<String, String> environment, final Path homeDirectory) {
        if (environment != null) {
            final String configured = environment.get(DSH_HOME_ENV);
            if (configured != null && !configured.isBlank()) {
                try {
                    return Path.of(configured.strip());
                } catch (RuntimeException invalid) {
                    return null;
                }
            }
        }
        return homeDirectory == null ? null : homeDirectory.resolve(DSH_DIRECTORY);
    }

    private static Path defaultHomeDirectory() {
        final String home = System.getProperty(USER_HOME_PROPERTY, "");
        if (home.isBlank()) return null;
        try {
            return Path.of(home);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static String readBoundedText(final Path file) {
        if (file == null || !Files.isRegularFile(file)) return "";
        try {
            if (Files.size(file) > MAX_PATCH_BYTES) return "";
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException failure) {
            return "";
        }
    }

    private static void deleteQuietly(final Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // Best-effort cleanup of stale overlay file.
        }
    }
}
