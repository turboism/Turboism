package dev.turboism.test.config;

import dev.turboism.sdk.config.PluginConfigException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory key-value config store backed by a sandboxed relative path.
 */
public final class FakeConfigStore {

    private final Path baseDataDir;
    private final Map<String, Map<String, String>> data = new ConcurrentHashMap<>();

    /**
     * Creates an in-memory config store anchored at the supplied data directory.
     *
     * @param baseDataDir base data directory associated with this store
     */
    public FakeConfigStore(Path baseDataDir) {
        this.baseDataDir = Objects.requireNonNull(baseDataDir, "baseDataDir");
    }

    /**
     * Reads a string value from the given relative config path.
     *
     * @param relativePath sandboxed relative configuration path
     * @param key configuration key to look up
     * @return stored value, or {@code null} if absent
     * @throws PluginConfigException if {@code relativePath} is invalid
     */
    public String readString(String relativePath, String key) throws PluginConfigException {
        validateRelativePath(relativePath);
        Objects.requireNonNull(key, "key");
        Map<String, String> section = data.get(normalizePath(relativePath));
        return section == null ? null : section.get(key);
    }

    /**
     * Writes a string value under the given relative config path.
     *
     * @param relativePath sandboxed relative configuration path
     * @param key configuration key to store
     * @param value string value to associate with {@code key}
     * @throws PluginConfigException if {@code relativePath} is invalid
     */
    public void writeString(String relativePath, String key, String value) throws PluginConfigException {
        validateRelativePath(relativePath);
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        data.computeIfAbsent(normalizePath(relativePath), k -> new ConcurrentHashMap<>())
                .put(key, value);
    }

    private void validateRelativePath(String relativePath) throws PluginConfigException {
        Objects.requireNonNull(relativePath, "relativePath");
        if (relativePath.isBlank()) {
            throw new PluginConfigException("relativePath must not be blank");
        }
        if (relativePath.contains("..")) {
            throw new PluginConfigException("relativePath must not contain '..': " + relativePath);
        }
        if (relativePath.startsWith("/") || relativePath.startsWith("\\")) {
            throw new PluginConfigException("relativePath must be relative: " + relativePath);
        }
    }

    private String normalizePath(String relativePath) {
        return relativePath.replace('\\', '/');
    }
}
