package dev.turboism.sdk.config;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.plugin.DisposableScope;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Caches a small set of plugin options. Keep enum names stable across releases.
 * Use one instance per document and serialize access on the owning thread.
 * Use a separate disposal scope for each project.
 *
 * @param <K> option identifiers
 */
public final class PluginConfigStore<K extends Enum<K>> {
    /** Controls whether each edit reaches storage immediately or waits for an explicit flush. */
    public enum WritePolicy {
        /** Immediate option. */
        IMMEDIATE,
        /** Deferred option. */
        DEFERRED
    }

    private static final String PROJECT_PATH = "projects/%s.properties";
    private static final String PROJECT_KEY = "projectKey";
    private static final String READ_FAILURE = "Cannot load preferences from ";
    private static final String WRITE_FAILURE = "Cannot save preference ";
    private static final String DETAIL = ": ";
    private final EnumMap<K, String> values;
    private final EnumSet<K> pending;
    private final WritePolicy policy;
    private final String path;
    private final Consumer<String> warning;
    private PluginConfigRegistry registry = PluginConfigRegistry.unavailable();

    /**
     * Loads options once. Missing permissions leave the in-memory cache available.
     *
     * @param keys the keys
     * @param config the config
     * @param scope the scope
     * @param path the path
     * @param policy the policy
     * @param warning the warning
     */
    public PluginConfigStore(
            Class<K> keys,
            PluginConfigRegistry config,
            DisposableScope scope,
            String path,
            WritePolicy policy,
            Consumer<String> warning) {
        this.values = new EnumMap<>(keys);
        this.pending = EnumSet.noneOf(keys);
        this.path = Objects.requireNonNull(path);
        this.policy = Objects.requireNonNull(policy);
        this.warning = Objects.requireNonNull(warning);
        if (!config.isAvailable()) return;
        try {
            scope.register(config.readScope(path));
            for (K key : keys.getEnumConstants()) {
                config.readString(path, key.name()).ifPresent(value -> values.put(key, value));
            }
            scope.register(config.writeScope(path));
            scope.register(() -> registry = PluginConfigRegistry.unavailable());
            registry = config;
        } catch (RuntimeException failure) {
            warning.accept(READ_FAILURE + path + DETAIL + failure.getMessage());
        }
    }

    /**
     * Supply a stable plugin-specific project key. Host session IDs expire when the project closes.
     *
     * @param projectKey the project key
     * @return the project path
     */
    public static String projectPath(String projectKey) {
        final String key = ConfigContracts.requireText(projectKey, PROJECT_KEY);
        return PROJECT_PATH.formatted(UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * Returns the latest value, including pending edits.
     *
     * @param key the key
     * @return an optional get
     */
    public Optional<String> get(K key) {
        return Optional.ofNullable(values.get(key));
    }

    /**
     * Updates a preference. Immediate writes wait for the registry to confirm the change.
     *
     * @param key the key
     * @param value the value
     */
    public void put(K key, String value) {
        if (!Objects.requireNonNull(value).equals(values.put(key, value))) pending.add(key);
        if (policy == WritePolicy.IMMEDIATE) flush();
    }

    /**
     * Call this from afterSaveModel. Failed saves and saves of other documents must preserve pending edits.
     *
     * @param contentId the content ID
     * @param result the result
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    @CubismEditor
    public boolean flushAfterModelSave(String contentId, ProjectFileOperationResult result) {
        return result.succeeded()
                && result.request().kind() == ProjectContentKind.MODEL
                && result.request().operation() == ProjectFileOperationType.SAVE
                && result.content()
                        .filter(model -> model.kind() == ProjectContentKind.MODEL
                                && model.contentId().equals(contentId))
                        .isPresent()
                && flush();
    }

    /**
     * Persists pending changes and retains failures for retry.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    public boolean flush() {
        if (!registry.isAvailable()) return pending.isEmpty();
        for (K key : pending.clone()) {
            try {
                registry.writeString(path, key.name(), values.get(key));
                pending.remove(key);
            } catch (PluginConfigException | RuntimeException failure) {
                warning.accept(WRITE_FAILURE + key.name() + DETAIL + failure.getMessage());
            }
        }
        return pending.isEmpty();
    }
}
