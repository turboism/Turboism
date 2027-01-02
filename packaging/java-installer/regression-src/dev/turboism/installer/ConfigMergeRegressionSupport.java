package dev.turboism.installer;

import com.izforge.izpack.api.data.InstallData;
import com.izforge.izpack.api.resource.Messages;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Shared fixture builders, proxies, and assertions for {@link ConfigMergeRegression}. */
final class ConfigMergeRegressionSupport {

    static final String HEX64 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    static final long CURRENT_OPTIMIZATION_DEFAULTS_VERSION = 3L;

    private ConfigMergeRegressionSupport() {}

    static void check(String name, boolean cond) {
        if (!cond) {
            System.err.println("FAIL: " + name);
            System.exit(1);
        }
        System.out.println("  ok: " + name);
    }

    static Map<String, Object> seedConfig() {
        Map<String, Object> seed = new LinkedHashMap<>();
        seed.put("format", "turboism.runtime.config");
        seed.put("schemaVersion", 1L);
        seed.put("worktreeId", "installer-seed");
        seed.put("pluginDirs", List.of("plugins"));
        seed.put("logLevel", "DEBUG");
        return seed;
    }

    static Map<String, Object> validRuntimeConfig() {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("format", "turboism.runtime.config");
        config.put("schemaVersion", 1L);
        config.put("worktreeId", "installer-test");
        config.put("pluginDirs", List.of("plugins"));
        config.put("logLevel", "INFO");
        config.put("maxLogStorageMiB", 100L);
        config.put("safeMode", Boolean.FALSE);
        config.put("useTextIcon", Boolean.TRUE);
        config.put(
                "hooks",
                Map.of(
                        "disabledIds", List.of(),
                        "denylistedClasses", List.of(),
                        "startup", Map.of("skipSplash", Boolean.FALSE)));
        config.put("launcher", Map.of("cubismJvm", "graalvm"));
        return config;
    }

    static TurboismInstallerListener listener(Path home, String mode) {
        final Map<String, String> variables = new LinkedHashMap<>();
        variables.put(TurboismInstallerListener.INSTALL_PATH_VAR, home.toString());
        variables.put(TurboismInstallerListener.INSTALL_GROUP_VAR, mode);
        variables.put(TurboismInstallerListener.BUNDLED_PLUGINS_VAR, "dev.turboism.plugin.fixture");
        final Messages messages = (Messages) Proxy.newProxyInstance(
                ConfigMergeRegression.class.getClassLoader(),
                new Class<?>[] {Messages.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "get" -> String.valueOf(arguments[0]);
                    case "getMessages" -> Map.of();
                    case "newMessages" -> proxy;
                    case "add" -> null;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final InstallData data = (InstallData) Proxy.newProxyInstance(
                ConfigMergeRegression.class.getClassLoader(),
                new Class<?>[] {InstallData.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getVariable" -> variables.get(arguments[0]);
                    case "setVariable" -> {
                        variables.put((String) arguments[0], (String) arguments[1]);
                        yield null;
                    }
                    case "getSelectedPacks" -> List.of();
                    case "getMessages" -> messages;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        return new TurboismInstallerListener(data);
    }

    static InstallData installData(Map<String, String> variables) {
        return (InstallData) Proxy.newProxyInstance(
                ConfigMergeRegression.class.getClassLoader(),
                new Class<?>[] {InstallData.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getVariable" -> variables.get(arguments[0]);
                    case "setVariable" -> {
                        variables.put((String) arguments[0], (String) arguments[1]);
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    static String validConfig(String marker) {
        return "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1,"
                + "\"worktreeId\":\"policy-" + marker + "\","
                + "\"pluginDirs\":[\"plugins\"],"
                + "\"disabledPlugins\":[\"dev.turboism.plugin.fixture\"]}";
    }

    static void restoreSystemProperty(String name, String value) {
        if (value == null) {
            System.clearProperty(name);
        } else {
            System.setProperty(name, value);
        }
    }

    static String sha256(Path path) throws Exception {
        return sha256Bytes(Files.readAllBytes(path));
    }

    /**
     * Renders a path as a JSON string body.
     *
     * <p>A Windows path contains backslashes, and embedding one raw turns every
     * {@code C:\Users} into an invalid {@code \U} escape: the strict decoder then rejects the
     * fixture and the cleanup assertions fail for a reason unrelated to the behaviour under test.
     * Escaping here keeps the fixtures valid on every host platform.</p>
     */
    static String jsonPath(Path path) {
        return path.toString().replace("\\", "\\\\").replace("\"", "\\\"");
    }

    static String sha256Bytes(byte[] bytes) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        byte[] value = digest.digest(bytes);
        StringBuilder hex = new StringBuilder(64);
        for (byte b : value) hex.append(String.format(java.util.Locale.ROOT, "%02X", b));
        return hex.toString();
    }

    static void writePluginJar(Path jar, String id) throws Exception {
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new java.util.zip.ZipEntry(ConfigMerge.PLUGIN_JSON_ENTRY));
            String meta = "{\"format\":\"turboism.plugin.meta\",\"schemaVersion\":3," + "\"id\":\"" + id
                    + "\",\"name\":\"Fixture " + id + "\"}";
            zip.write(meta.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }

    static void deleteTree(Path dir) {
        try (java.util.stream.Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }
}
