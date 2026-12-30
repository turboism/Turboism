package dev.turboism.plugin.acp.support;

import dev.turboism.sdk.json.Json;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Reads bounded local agent configuration so custom provider models remain selectable. */
public final class NativeCustomModelDiscovery {

    /** Maximum accepted custom model identifier length. */
    public static final int MAX_MODEL_ID_LENGTH = 256;
    /** Maximum bytes read from one local agent configuration file. */
    public static final int MAX_CONFIG_FILE_BYTES = 1024 * 1024;

    private static final String CLAUDE_ENV_MODEL = "ANTHROPIC_MODEL";
    private static final String CLAUDE_ENV_SONNET = "ANTHROPIC_DEFAULT_SONNET_MODEL";
    private static final String CLAUDE_ENV_OPUS = "ANTHROPIC_DEFAULT_OPUS_MODEL";
    private static final String CLAUDE_ENV_HAIKU = "ANTHROPIC_DEFAULT_HAIKU_MODEL";
    private static final String CLAUDE_ENV_SMALL_FAST = "ANTHROPIC_SMALL_FAST_MODEL";
    private static final List<String> CLAUDE_ENV_KEYS =
            List.of(CLAUDE_ENV_MODEL, CLAUDE_ENV_SONNET, CLAUDE_ENV_OPUS, CLAUDE_ENV_HAIKU, CLAUDE_ENV_SMALL_FAST);
    private static final String CLAUDE_CONFIG_DIR = "CLAUDE_CONFIG_DIR";
    private static final String CLAUDE_DIRECTORY = ".claude";
    private static final String CLAUDE_SETTINGS_FILE = "settings.json";
    private static final String CODEX_HOME = "CODEX_HOME";
    private static final String CODEX_DIRECTORY = ".codex";
    private static final String CODEX_CONFIG_FILE = "config.toml";
    private static final String PI_CODING_AGENT_DIR = "PI_CODING_AGENT_DIR";
    private static final String PI_DIRECTORY = ".pi";
    private static final String PI_AGENT_DIRECTORY = "agent";
    private static final String PI_MODELS_FILE = "models.json";
    private static final String ENV_FIELD = "env";
    private static final String MODEL_FIELD = "model";
    private static final String MODEL_PROVIDER_FIELD = "model_provider";
    private static final String PROVIDERS_FIELD = "providers";
    private static final String MODELS_FIELD = "models";
    private static final String ID_FIELD = "id";
    private static final String NAME_FIELD = "name";
    private static final String PROFILES_SECTION = "profiles";
    private static final String MODEL_PROVIDERS_SECTION = "model_providers";
    private static final String SECTION_SEPARATOR = ".";
    private static final String CHANNEL_SEPARATOR = "/";
    private static final String EMPTY_SECTION = "";
    private static final String DSH_HOME_ENV = "DSH_HOME";
    private static final String DSH_DIRECTORY = ".dsh";
    private static final String DSH_SETTINGS_FILE = "settings.yaml";
    private static final String DSH_PROFILES_DIRECTORY = "profiles";
    private static final String DSH_ACP_PROFILE = "acp";
    private static final String DSH_DESKTOP_PROFILE = "desktop";
    private static final String DSH_CORDIS_PATCH_FILE = "cordis.patch.yml";
    private static final String DSH_MODEL_ENV = "DSH_MODEL";
    private static final String DEEPSEEK_MODEL_ENV = "DEEPSEEK_MODEL";
    private static final String LLM_PI_AI_FIELD = "llm-pi-ai";
    private static final String AGENT_DEFAULT_MODEL_FIELD = "agent-default-model";
    private static final String DEFAULT_MODEL_FIELD = "defaultModel";
    private static final String PROVIDER_FIELD = "provider";
    private static final String DISPLAY_NAME_FIELD = "displayName";
    private static final String CONFIG_FIELD = "config";
    private static final String INSERT_FIELD = "insert";
    private static final String DSH_LLM_PI_AI_NAME = "dsh-llm-pi-ai";
    private static final String DSH_AGENT_DEFAULT_MODEL_NAME = "dsh-agent-default-model";
    private static final String DSH_LLM_PI_AI_ID = "llm-pi-ai";
    private static final String DSH_AGENT_DEFAULT_MODEL_ID = "agent-default-model";

    private NativeCustomModelDiscovery() {}

    /**
     * Validates a user-supplied model ID against the bounded protocol contract.
     *
     * @param value candidate model ID
     * @return {@code true} when the value has no whitespace or control characters and fits the limit
     */
    public static boolean isValidModelId(final String value) {
        if (value == null || value.isBlank() || value.length() > MAX_MODEL_ID_LENGTH) return false;
        for (int index = 0; index < value.length(); ) {
            final int codePoint = value.codePointAt(index);
            if (Character.isISOControl(codePoint) || Character.isWhitespace(codePoint)) return false;
            index += Character.charCount(codePoint);
        }
        return true;
    }

    /**
     * Discovers Claude Code model IDs from the effective environment and local settings file.
     *
     * @param environment effective process environment including launch overrides
     * @param homeDirectory user home directory used when no config directory override exists
     * @return discovered models and the explicitly active model, when configured
     */
    public static ClaudeModels discoverClaudeModels(final Map<String, String> environment, final Path homeDirectory) {
        final Map<String, String> env = environment == null ? Map.of() : environment;
        final Map<String, ?> settings = parseJsonObject(readConfigFile(claudeSettingsPath(env, homeDirectory)));
        final Map<String, String> settingsEnv = new LinkedHashMap<>();
        if (settings != null && settings.get(ENV_FIELD) instanceof Map<?, ?> rawEnv) {
            rawEnv.forEach((key, value) -> {
                if (key instanceof String name && value instanceof String text) settingsEnv.put(name, text);
            });
        }
        final String settingsModel =
                settings == null ? null : validModelIdString(stringValue(settings.get(MODEL_FIELD)));
        String active = validModelIdString(env.get(CLAUDE_ENV_MODEL));
        if (active == null) active = validModelIdString(settingsEnv.get(CLAUDE_ENV_MODEL));
        if (active == null) active = settingsModel;
        final LinkedHashMap<String, DiscoveredModel> models = new LinkedHashMap<>();
        addModel(models, active);
        for (String key : CLAUDE_ENV_KEYS) {
            addModel(models, validModelIdString(env.get(key)));
            addModel(models, validModelIdString(settingsEnv.get(key)));
        }
        addModel(models, settingsModel);
        return new ClaudeModels(List.copyOf(models.values()), active);
    }

    /**
     * Discovers Codex model IDs from the local {@code config.toml} file.
     *
     * @param environment effective process environment including launch overrides
     * @param homeDirectory user home directory used when no config directory override exists
     * @return discovered models with provider channel descriptions and the active top-level model
     */
    public static CodexModels discoverCodexModels(final Map<String, String> environment, final Path homeDirectory) {
        final Map<String, String> env = environment == null ? Map.of() : environment;
        final String configured = nonBlank(env.get(CODEX_HOME));
        final Path directory =
                configured != null ? safePath(configured) : resolveDirectory(homeDirectory, CODEX_DIRECTORY);
        final Path file = directory == null ? null : directory.resolve(CODEX_CONFIG_FILE);
        final Map<String, Map<String, String>> sections = parseToml(readConfigFile(file));
        final Map<String, String> top = sections.getOrDefault(EMPTY_SECTION, Map.of());
        final Map<String, String> providerNames = new LinkedHashMap<>();
        sections.forEach((section, values) -> {
            final String prefix = MODEL_PROVIDERS_SECTION + SECTION_SEPARATOR;
            if (!section.startsWith(prefix)) return;
            final String provider = section.substring(prefix.length());
            if (provider.isBlank()) return;
            final String name = nonBlank(values.get(NAME_FIELD));
            providerNames.put(provider, name == null ? provider : name);
        });
        final String defaultProvider = nonBlank(top.get(MODEL_PROVIDER_FIELD));
        final LinkedHashMap<String, DiscoveredModel> models = new LinkedHashMap<>();
        final String topModel = validModelIdString(top.get(MODEL_FIELD));
        addCodexModel(models, topModel, defaultProvider, providerNames);
        sections.forEach((section, values) -> {
            final String prefix = PROFILES_SECTION + SECTION_SEPARATOR;
            if (!section.startsWith(prefix)) return;
            final String profileModel = validModelIdString(values.get(MODEL_FIELD));
            final String provider = nonBlank(values.get(MODEL_PROVIDER_FIELD));
            addCodexModel(models, profileModel, provider == null ? defaultProvider : provider, providerNames);
        });
        return new CodexModels(List.copyOf(models.values()), topModel);
    }

    /**
     * Discovers Pi custom models from the default local models file.
     *
     * @param homeDirectory user home directory
     * @return configured provider models in file order
     */
    public static List<PiModel> discoverPiModels(final Path homeDirectory) {
        return discoverPiModels(Map.of(), homeDirectory);
    }

    /**
     * Discovers Pi custom models from the local models file.
     *
     * @param environment effective process environment including launch overrides
     * @param homeDirectory user home directory used when no config directory override exists
     * @return configured provider models in file order
     */
    public static List<PiModel> discoverPiModels(final Map<String, String> environment, final Path homeDirectory) {
        final Map<String, String> env = environment == null ? Map.of() : environment;
        final String configured = nonBlank(env.get(PI_CODING_AGENT_DIR));
        final Path directory = configured != null
                ? safePath(configured)
                : resolveDirectory(homeDirectory, PI_DIRECTORY, PI_AGENT_DIRECTORY);
        final Path file = directory == null ? null : directory.resolve(PI_MODELS_FILE);
        final Map<String, ?> root = parseJsonObject(readConfigFile(file));
        if (root == null || !(root.get(PROVIDERS_FIELD) instanceof Map<?, ?> providers)) return List.of();
        final LinkedHashMap<String, PiModel> models = new LinkedHashMap<>();
        providers.forEach((providerKey, providerValue) -> {
            if (!(providerKey instanceof String rawProvider) || !(providerValue instanceof Map<?, ?> provider)) {
                return;
            }
            final String providerName = validModelIdString(rawProvider);
            if (providerName == null || providerName.contains(CHANNEL_SEPARATOR)) return;
            if (!(provider.get(MODELS_FIELD) instanceof List<?> entries)) return;
            for (Object rawEntry : entries) {
                if (!(rawEntry instanceof Map<?, ?> entry)) continue;
                final String modelId = validModelIdString(stringValue(entry.get(ID_FIELD)));
                if (modelId == null) continue;
                final String key = providerName + CHANNEL_SEPARATOR + modelId;
                if (!isValidModelId(key)) continue;
                final String rawName = nonBlank(stringValue(entry.get(NAME_FIELD)));
                models.putIfAbsent(key, new PiModel(providerName, modelId, rawName == null ? modelId : rawName));
            }
        });
        return List.copyOf(models.values());
    }

    /**
     * Discovers DeepSeek Harness custom models from local settings, profile patches, and environment.
     *
     * @param homeDirectory user home directory used when {@code DSH_HOME} is unset
     * @return discovered models and the configured active model, when present
     */
    public static DeepSeekModels discoverDeepSeekModels(final Path homeDirectory) {
        return discoverDeepSeekModels(Map.of(), homeDirectory);
    }

    /**
     * Discovers DeepSeek Harness custom models from local settings, profile patches, and environment.
     *
     * @param environment effective process environment including launch overrides
     * @param homeDirectory user home directory used when {@code DSH_HOME} is unset
     * @return discovered models and the configured active model, when present
     */
    public static DeepSeekModels discoverDeepSeekModels(
            final Map<String, String> environment, final Path homeDirectory) {
        final Map<String, String> env = environment == null ? Map.of() : environment;
        final LinkedHashMap<String, DiscoveredModel> models = new LinkedHashMap<>();
        final String configuredHome = nonBlank(env.get(DSH_HOME_ENV));
        final Path dshHome =
                configuredHome != null ? safePath(configuredHome) : resolveDirectory(homeDirectory, DSH_DIRECTORY);
        String settingsActive = null;
        String patchActive = null;
        if (dshHome != null) {
            final Object settings = NativeYamlParser.parse(readConfigFile(dshHome.resolve(DSH_SETTINGS_FILE)));
            if (settings instanceof Map<?, ?> root) {
                collectDshSettings(root, models);
                settingsActive = collectDshDefaults(root, models);
            }
            for (String profile : List.of(DSH_ACP_PROFILE, DSH_DESKTOP_PROFILE)) {
                final Path patchPath =
                        dshHome.resolve(DSH_PROFILES_DIRECTORY).resolve(profile).resolve(DSH_CORDIS_PATCH_FILE);
                final String active = collectDshPatch(NativeYamlParser.parse(readConfigFile(patchPath)), models);
                if (patchActive == null && active != null) patchActive = active;
            }
        }
        addDshModel(models, null, env.get(DSH_MODEL_ENV), null, null);
        addDshModel(models, null, env.get(DEEPSEEK_MODEL_ENV), null, null);
        final String envActive = firstValidModelId(env.get(DSH_MODEL_ENV), env.get(DEEPSEEK_MODEL_ENV));
        final String active = envActive != null ? envActive : settingsActive != null ? settingsActive : patchActive;
        if (active != null) addDshModel(models, null, active, null, null);
        return new DeepSeekModels(List.copyOf(models.values()), active);
    }

    private static void collectDshSettings(final Map<?, ?> root, final Map<String, DiscoveredModel> models) {
        collectDshPiAiBlock(root.get(LLM_PI_AI_FIELD), models);
        if (root.get(PROVIDERS_FIELD) != null) collectDshProviders(root.get(PROVIDERS_FIELD), models);
    }

    private static String collectDshDefaults(final Map<?, ?> root, final Map<String, DiscoveredModel> models) {
        final String primary = extractDshDefaultModel(root.get(AGENT_DEFAULT_MODEL_FIELD), models);
        if (primary != null) return primary;
        return extractDshDefaultModel(root.get(DEFAULT_MODEL_FIELD), models);
    }

    private static String collectDshPatch(final Object parsed, final Map<String, DiscoveredModel> models) {
        if (parsed instanceof List<?> rows) {
            String active = null;
            for (Object row : rows) {
                final String found = collectDshPatchRow(asMap(row), models);
                if (active == null && found != null) active = found;
            }
            return active;
        }
        final Map<?, ?> map = asMap(parsed);
        if (map == null) return null;
        if (map.get(LLM_PI_AI_FIELD) != null
                || map.get(AGENT_DEFAULT_MODEL_FIELD) != null
                || map.get(DEFAULT_MODEL_FIELD) != null) {
            collectDshPiAiBlock(map.get(LLM_PI_AI_FIELD), models);
            return collectDshDefaults(map, models);
        }
        return collectDshPatchRow(map, models);
    }

    private static String collectDshPatchRow(final Map<?, ?> row, final Map<String, DiscoveredModel> models) {
        if (row == null) return null;
        String active = null;
        if (row.get(INSERT_FIELD) != null) active = collectDshPatch(row.get(INSERT_FIELD), models);
        final String rowId = stringValue(row.get(ID_FIELD));
        final String rowName = stringValue(row.get(NAME_FIELD));
        final Map<?, ?> config = asMap(row.get(CONFIG_FIELD));
        final boolean piAiRow =
                DSH_LLM_PI_AI_ID.equals(rowId) || (rowName != null && rowName.contains(DSH_LLM_PI_AI_NAME));
        if (piAiRow) collectDshPiAiBlock(config != null ? config : row, models);
        final boolean defaultRow = DSH_AGENT_DEFAULT_MODEL_ID.equals(rowId)
                || DEFAULT_MODEL_FIELD.equals(rowId)
                || (rowName != null && rowName.contains(DSH_AGENT_DEFAULT_MODEL_NAME));
        if (defaultRow && config != null) {
            final String found = extractDshDefaultModel(config, models);
            if (active == null) active = found;
        }
        return active;
    }

    private static void collectDshPiAiBlock(final Object value, final Map<String, DiscoveredModel> models) {
        final Map<?, ?> block = asMap(value);
        if (block == null) return;
        collectDshProviders(block.get(PROVIDERS_FIELD), models);
        final String provider = stringValue(block.get(PROVIDER_FIELD));
        if (provider != null && block.get(MODELS_FIELD) != null) {
            collectDshProvider(provider, block, models);
        }
    }

    private static void collectDshProviders(final Object value, final Map<String, DiscoveredModel> models) {
        final Map<?, ?> providers = asMap(value);
        if (providers == null) return;
        for (Map.Entry<?, ?> entry : providers.entrySet()) {
            if (!(entry.getKey() instanceof String providerId)) continue;
            final Map<?, ?> profile = asMap(entry.getValue());
            if (profile != null) collectDshProvider(providerId, profile, models);
        }
    }

    private static void collectDshProvider(
            final String providerId, final Map<?, ?> profile, final Map<String, DiscoveredModel> models) {
        final String provider = validModelIdString(providerId);
        if (provider == null) return;
        final String displayName = stringValue(profile.get(DISPLAY_NAME_FIELD));
        final Object rawModels = profile.get(MODELS_FIELD);
        if (!(rawModels instanceof List<?> entries)) return;
        for (Object rawEntry : entries) {
            final Map<?, ?> entry = asMap(rawEntry);
            if (entry == null) continue;
            addDshModel(
                    models,
                    provider,
                    stringValue(entry.get(ID_FIELD)),
                    displayName,
                    stringValue(entry.get(NAME_FIELD)));
        }
    }

    private static String extractDshDefaultModel(final Object value, final Map<String, DiscoveredModel> models) {
        final Map<?, ?> map = asMap(value);
        if (map == null) {
            final String raw = validModelIdString(stringValue(value));
            if (raw == null) return null;
            addDshModel(models, null, raw, null, null);
            return raw;
        }
        final String provider = validModelIdString(stringValue(map.get(PROVIDER_FIELD)));
        final String model = validModelIdString(stringValue(map.get(MODEL_FIELD)));
        if (model == null) return null;
        addDshModel(models, provider, model, null, null);
        return provider == null ? model : provider + CHANNEL_SEPARATOR + model;
    }

    private static void addDshModel(
            final Map<String, DiscoveredModel> models,
            final String providerId,
            final String rawModelId,
            final String displayName,
            final String rawName) {
        final String modelId = validModelIdString(rawModelId);
        if (modelId == null) return;
        final String provider = providerId == null ? null : validModelIdString(providerId);
        if (providerId != null && provider == null) return;
        final String value = provider == null ? modelId : provider + CHANNEL_SEPARATOR + modelId;
        if (!isValidModelId(value)) return;
        final String providerLabel = nonBlank(displayName);
        final String channel = provider == null
                ? modelId
                : (providerLabel == null ? provider : providerLabel) + CHANNEL_SEPARATOR + modelId;
        final String name = nonBlank(rawName);
        models.putIfAbsent(value, new DiscoveredModel(value, name == null ? modelId : name, channel));
    }

    private static String firstValidModelId(final String... values) {
        for (String value : values) {
            final String candidate = validModelIdString(value);
            if (candidate != null) return candidate;
        }
        return null;
    }

    private static Map<?, ?> asMap(final Object value) {
        return value instanceof Map<?, ?> map ? map : null;
    }

    private static void addCodexModel(
            final Map<String, DiscoveredModel> models,
            final String modelId,
            final String providerId,
            final Map<String, String> providerNames) {
        if (modelId == null) return;
        final String provider = providerId == null ? "" : providerId.strip();
        final String label = provider.isEmpty() ? "" : providerNames.getOrDefault(provider, provider);
        final String description =
                label.isEmpty() || modelId.contains(CHANNEL_SEPARATOR) ? modelId : label + CHANNEL_SEPARATOR + modelId;
        models.putIfAbsent(modelId, new DiscoveredModel(modelId, modelId, description));
    }

    private static void addModel(final Map<String, DiscoveredModel> models, final String candidate) {
        if (candidate == null || !isValidModelId(candidate)) return;
        final String id = candidate.strip();
        models.putIfAbsent(id, new DiscoveredModel(id, id, id));
    }

    private static String validModelIdString(final String value) {
        if (value == null) return null;
        final String stripped = value.strip();
        return isValidModelId(stripped) ? stripped : null;
    }

    private static String stringValue(final Object value) {
        return value instanceof String text ? text : null;
    }

    private static String nonBlank(final String value) {
        if (value == null) return null;
        final String stripped = value.strip();
        return stripped.isEmpty() ? null : stripped;
    }

    private static Path claudeSettingsPath(final Map<String, String> env, final Path homeDirectory) {
        final String configured = nonBlank(env.get(CLAUDE_CONFIG_DIR));
        final Path directory =
                configured != null ? safePath(configured) : resolveDirectory(homeDirectory, CLAUDE_DIRECTORY);
        return directory == null ? null : directory.resolve(CLAUDE_SETTINGS_FILE);
    }

    private static Path resolveDirectory(final Path homeDirectory, final String... segments) {
        if (homeDirectory == null) return null;
        try {
            Path path = homeDirectory;
            for (String segment : segments) path = path.resolve(segment);
            return path;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static Path safePath(final String raw) {
        try {
            return Path.of(raw);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static byte[] readConfigFile(final Path file) {
        if (file == null) return null;
        try {
            if (!Files.isRegularFile(file)) return null;
            try (InputStream input = Files.newInputStream(file)) {
                final byte[] bytes = input.readNBytes(MAX_CONFIG_FILE_BYTES + 1);
                return bytes.length > MAX_CONFIG_FILE_BYTES ? null : bytes;
            }
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private static Map<String, ?> parseJsonObject(final byte[] bytes) {
        if (bytes == null || bytes.length == 0) return null;
        try {
            return Json.parseObject(bytes);
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    private static Map<String, Map<String, String>> parseToml(final byte[] bytes) {
        final LinkedHashMap<String, Map<String, String>> sections = new LinkedHashMap<>();
        sections.put(EMPTY_SECTION, new LinkedHashMap<>());
        if (bytes == null || bytes.length == 0) return sections;
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') text = text.substring(1);
        String section = EMPTY_SECTION;
        for (String rawLine : text.split("\\R")) {
            final String line = rawLine.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.startsWith("[")) {
                final int end = line.indexOf(']');
                if (end <= 1) continue;
                final String rawSection = line.substring(1, end).strip();
                if (rawSection.startsWith("[")) continue;
                final String parsed = parseDottedKey(rawSection);
                if (parsed.isBlank()) continue;
                section = parsed;
                sections.computeIfAbsent(section, ignored -> new LinkedHashMap<>());
                continue;
            }
            final int equals = findOutsideQuotes(line, '=');
            if (equals <= 0) continue;
            final String key = parseKeySegment(line.substring(0, equals));
            final String value =
                    parseTomlValue(stripTomlComment(line.substring(equals + 1)).strip());
            if (key == null || value == null) continue;
            sections.get(section).put(key, value);
        }
        return sections;
    }

    private static String parseDottedKey(final String raw) {
        final ArrayList<String> parts = new ArrayList<>();
        char quote = 0;
        boolean escaped = false;
        int start = 0;
        for (int index = 0; index <= raw.length(); index++) {
            final char value = index < raw.length() ? raw.charAt(index) : SECTION_SEPARATOR.charAt(0);
            if (escaped) {
                escaped = false;
                continue;
            }
            if (quote != 0) {
                if (value == '\\' && quote == '"') escaped = true;
                else if (value == quote) quote = 0;
                continue;
            }
            if (value == '"' || value == '\'') {
                quote = value;
                continue;
            }
            if (value == SECTION_SEPARATOR.charAt(0)) {
                final String part = parseKeySegment(raw.substring(start, index));
                if (part == null) return "";
                parts.add(part);
                start = index + 1;
            }
        }
        return String.join(SECTION_SEPARATOR, parts);
    }

    private static String parseKeySegment(final String raw) {
        final String key = raw.strip();
        if (key.isEmpty()) return null;
        if (key.length() >= 2) {
            final char quote = key.charAt(0);
            if ((quote == '"' || quote == '\'') && key.charAt(key.length() - 1) == quote) {
                return key.substring(1, key.length() - 1);
            }
        }
        return key;
    }

    private static int findOutsideQuotes(final String text, final char target) {
        char quote = 0;
        boolean escaped = false;
        for (int index = 0; index < text.length(); index++) {
            final char value = text.charAt(index);
            if (escaped) {
                escaped = false;
                continue;
            }
            if (quote != 0) {
                if (value == '\\' && quote == '"') escaped = true;
                else if (value == quote) quote = 0;
                continue;
            }
            if (value == '"' || value == '\'') {
                quote = value;
                continue;
            }
            if (value == target) return index;
        }
        return -1;
    }

    private static String stripTomlComment(final String raw) {
        final int comment = findOutsideQuotes(raw, '#');
        return comment < 0 ? raw : raw.substring(0, comment);
    }

    private static String parseTomlValue(final String raw) {
        if (raw.length() >= 2) {
            final char quote = raw.charAt(0);
            if ((quote == '"' || quote == '\'') && raw.charAt(raw.length() - 1) == quote) {
                final String inner = raw.substring(1, raw.length() - 1);
                if (quote == '\'') return inner;
                final StringBuilder builder = new StringBuilder(inner.length());
                for (int index = 0; index < inner.length(); index++) {
                    final char value = inner.charAt(index);
                    if (value != '\\' || index + 1 >= inner.length()) {
                        builder.append(value);
                        continue;
                    }
                    final char next = inner.charAt(++index);
                    switch (next) {
                        case 'n' -> builder.append('\n');
                        case 'r' -> builder.append('\r');
                        case 't' -> builder.append('\t');
                        case '"' -> builder.append('"');
                        case '\\' -> builder.append('\\');
                        default -> builder.append('\\').append(next);
                    }
                }
                return builder.toString();
            }
        }
        return raw.strip();
    }

    /** One discovered model entry with display metadata for a native model selector. */
    public record DiscoveredModel(String id, String name, String description) {
        /**
         * Creates a new {@code DiscoveredModel} instance.
         *
         * @param id model identifier
         * @param name display name
         * @param description secondary channel description
         */
        public DiscoveredModel {
            id = Objects.requireNonNull(id, "id");
            name = Objects.requireNonNullElse(name, id);
            description = Objects.requireNonNullElse(description, "");
        }
    }

    /** Claude Code models found in environment variables and local settings. */
    public record ClaudeModels(List<DiscoveredModel> models, String activeModel) {
        /**
         * Creates a new {@code ClaudeModels} instance.
         *
         * @param models discovered models
         * @param activeModel explicitly configured active model, or {@code null}
         */
        public ClaudeModels {
            models = List.copyOf(Objects.requireNonNullElse(models, List.of()));
            activeModel = activeModel == null || activeModel.isBlank() ? null : activeModel;
        }
    }

    /** Codex models found in the local TOML configuration. */
    public record CodexModels(List<DiscoveredModel> models, String activeModel) {
        /**
         * Creates a new {@code CodexModels} instance.
         *
         * @param models discovered models
         * @param activeModel top-level configured model, or {@code null}
         */
        public CodexModels {
            models = List.copyOf(Objects.requireNonNullElse(models, List.of()));
            activeModel = activeModel == null || activeModel.isBlank() ? null : activeModel;
        }
    }

    /** DeepSeek Harness models discovered from local YAML configuration and environment overrides. */
    public record DeepSeekModels(List<DiscoveredModel> models, String activeModel) {
        /**
         * Creates a new {@code DeepSeekModels} instance.
         *
         * @param models discovered models
         * @param activeModel configured active model, or {@code null}
         */
        public DeepSeekModels {
            models = List.copyOf(Objects.requireNonNullElse(models, List.of()));
            activeModel = activeModel == null || activeModel.isBlank() ? null : activeModel;
        }
    }

    /** Pi provider model entry addressed as {@code provider/modelId}. */
    public record PiModel(String provider, String id, String name) {
        /**
         * Creates a new {@code PiModel} instance.
         *
         * @param provider provider key
         * @param id provider model identifier
         * @param name display name
         */
        public PiModel {
            provider = Objects.requireNonNull(provider, "provider");
            id = Objects.requireNonNull(id, "id");
            name = Objects.requireNonNullElse(name, id);
        }

        /**
         * Returns the selector value in {@code provider/modelId} form.
         *
         * @return combined selector value
         */
        public String value() {
            return provider + CHANNEL_SEPARATOR + id;
        }
    }
}
