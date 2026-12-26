package dev.turboism.config;

import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigSchema;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;

/**
 * Registry of explicitly declared portable plugin configuration contracts.
 *
 * <p>Portability is fail-closed by default: plugin config/data files and keys are excluded from
 * portable profile export and import unless a contract explicitly marks them portable. Typed
 * plugin schemas registered via {@link RuntimeTypedPluginConfigRegistry} automatically publish
 * their {@link ConfigKey#portable()} keys here; built-in plugin contracts are also pre-registered
 * so offline profile operations enforce identical boundaries.</p>
 */
public final class PortablePluginConfigRegistry {

    private static final BiPredicate<String, String> ALLOW_ALL_VALUES = (key, value) -> true;
    private static final PortablePluginConfigRegistry SHARED = new PortablePluginConfigRegistry(true);

    private final Map<String, Contract> builtInContracts;
    private final ConcurrentHashMap<String, Contract> dynamicContracts = new ConcurrentHashMap<>();

    /**
     * Explicit portability contract for one confined plugin config/data file.
     *
     * @param relativePath confined relative path ({@code config/<pluginId>/...} or {@code data/<pluginId>/...})
     * @param portableKeys explicitly portable key names (empty means no keys are portable)
     * @param valueFilter optional value predicate for portable keys (defaults to allowing any value)
     */
    public record Contract(String relativePath, Set<String> portableKeys, BiPredicate<String, String> valueFilter) {

        /**
         * Validates and normalizes contract fields.
         *
         * @param relativePath confined relative path ({@code config/<pluginId>/...} or {@code data/<pluginId>/...})
         * @param portableKeys explicitly portable key names (empty means no keys are portable)
         * @param valueFilter optional value predicate for portable keys (defaults to allowing any value)
         */
        public Contract {
            relativePath = normalizePath(Objects.requireNonNull(relativePath, "relativePath"));
            portableKeys = portableKeys == null ? Set.of() : Set.copyOf(portableKeys);
            valueFilter = valueFilter == null ? ALLOW_ALL_VALUES : valueFilter;
        }

        /**
         * Creates a contract allowing any value for the declared portable keys.
         *
         * @param relativePath confined relative path ({@code config/<pluginId>/...} or {@code data/<pluginId>/...})
         * @param portableKeys explicitly portable key names (empty means no keys are portable)
         */
        public Contract(final String relativePath, final Set<String> portableKeys) {
            this(relativePath, portableKeys, ALLOW_ALL_VALUES);
        }

        /**
         * Returns whether {@code key} with {@code value} is explicitly allowed to be ported.
         *
         * @param key configuration key name
         * @param value configuration value
         * @return {@code true} when the key/value entry is explicitly portable
         */
        public boolean isPortableEntry(final String key, final String value) {
            if (key == null || !portableKeys.contains(key)) {
                return false;
            }
            return valueFilter.test(key, value == null ? "" : value);
        }

        /**
         * Returns whether this contract allows at least one portable key.
         *
         * @return {@code true} when at least one key is declared portable
         */
        public boolean hasPortableKeys() {
            return !portableKeys.isEmpty();
        }
    }

    private PortablePluginConfigRegistry(final boolean includeBuiltIns) {
        if (!includeBuiltIns) {
            this.builtInContracts = Map.of();
            return;
        }
        final Map<String, Contract> defaults = new ConcurrentHashMap<>();
        putContract(
                defaults,
                new Contract(
                        "config/dev.turboism.plugin.acp/settings.properties",
                        Set.of("agentId", "initialPrompt", "targetSdk", "guideShown", "quickCommands"),
                        (key, value) -> !"agentId".equals(key) || !"custom".equalsIgnoreCase(value.strip())));
        putContract(
                defaults,
                new Contract(
                        "config/dev.turboism.plugin.webdav/backup/webdav.cfg",
                        Set.of("retry.max", "retry.base-delay-ms", "timeout.seconds", "remote.trigger")));
        putContract(
                defaults,
                new Contract("config/dev.turboism.plugin.external-psd-edit/external-editor.properties", Set.of()));
        putContract(
                defaults,
                new Contract(
                        "config/dev.turboism.plugin.uitheme/ui-theme/selection.cfg",
                        Set.of("selected-theme", "native-deformers")));
        putContract(
                defaults,
                new Contract(
                        "config/dev.turboism.plugin.atlas-maxrects-bssf/texture-atlas/layout.cfg",
                        Set.of("layout-mode")));
        this.builtInContracts = Map.copyOf(defaults);
    }

    /**
     * Returns the process-wide registry combining built-in contracts and live registered plugin schemas.
     *
     * @return process-wide portable config registry
     */
    public static PortablePluginConfigRegistry shared() {
        return SHARED;
    }

    /**
     * Creates an isolated registry pre-populated with built-in plugin contracts (for tests).
     *
     * @return isolated registry containing built-in plugin contracts
     */
    public static PortablePluginConfigRegistry withBuiltInDefaults() {
        return new PortablePluginConfigRegistry(true);
    }

    /**
     * Creates an empty isolated registry with no contracts registered (for tests).
     *
     * @return empty isolated registry
     */
    public static PortablePluginConfigRegistry empty() {
        return new PortablePluginConfigRegistry(false);
    }

    /**
     * Registers or replaces a portable contract for {@code contract.relativePath()}.
     *
     * @param contract portable file contract to register
     */
    public void register(final Contract contract) {
        Objects.requireNonNull(contract, "contract");
        dynamicContracts.put(contract.relativePath(), contract);
    }

    /**
     * Registers a portable contract for {@code relativePath} with the given portable key names.
     *
     * @param relativePath confined relative path ({@code config/<pluginId>/...} or {@code data/<pluginId>/...})
     * @param portableKeys explicitly portable key names
     */
    public void register(final String relativePath, final Set<String> portableKeys) {
        register(new Contract(relativePath, portableKeys));
    }

    /**
     * Registers the portable keys declared by a typed {@link ConfigSchema} for {@code pluginId}.
     *
     * @param pluginId owning plugin identifier
     * @param schema typed configuration schema
     */
    public void registerSchema(final String pluginId, final ConfigSchema schema) {
        if (pluginId == null || pluginId.isBlank() || schema == null || schema.relativePath() == null) {
            return;
        }
        final String path = schemaConfigPath(pluginId, schema.relativePath());
        final Set<String> portableKeys = new LinkedHashSet<>();
        if (schema.keys() != null) {
            for (ConfigKey<?> key : schema.keys()) {
                if (key != null
                        && key.portable()
                        && key.name() != null
                        && !key.name().isBlank()) {
                    portableKeys.add(key.name());
                }
            }
        }
        dynamicContracts.put(path, new Contract(path, portableKeys));
    }

    /**
     * Unregisters a previously registered dynamic schema contract.
     *
     * @param pluginId owning plugin identifier
     * @param schemaRelativePath schema relative path under the plugin config root
     */
    public void unregisterSchema(final String pluginId, final String schemaRelativePath) {
        if (pluginId == null || pluginId.isBlank() || schemaRelativePath == null || schemaRelativePath.isBlank()) {
            return;
        }
        dynamicContracts.remove(schemaConfigPath(pluginId, schemaRelativePath));
    }

    /**
     * Looks up the portable contract for {@code relativePath}, or empty when undeclared (fail-closed).
     *
     * @param relativePath confined relative path ({@code config/<pluginId>/...} or {@code data/<pluginId>/...})
     * @return registered contract, or empty if none is declared
     */
    public Optional<Contract> find(final String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            return Optional.empty();
        }
        final String normalized = normalizePath(relativePath);
        final Contract dynamic = dynamicContracts.get(normalized);
        if (dynamic != null) {
            return Optional.of(dynamic);
        }
        return Optional.ofNullable(builtInContracts.get(normalized));
    }

    private static void putContract(final Map<String, Contract> target, final Contract contract) {
        target.put(contract.relativePath(), contract);
    }

    private static String schemaConfigPath(final String pluginId, final String schemaRelativePath) {
        final String cleanSubPath = normalizePath(schemaRelativePath);
        final String trimmed = cleanSubPath.startsWith("/") ? cleanSubPath.substring(1) : cleanSubPath;
        return "config/" + pluginId + "/" + trimmed;
    }

    private static String normalizePath(final String path) {
        return path.replace('\\', '/');
    }
}
