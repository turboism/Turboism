package dev.turboism.tests.plugins;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.sdk.cubism.CubismPlugin;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Architecture anti-regression test ensuring no first-party plugin entrypoint under {@code plugins/}
 * overrides any {@code @Deprecated} {@code *Hooks} method inherited from {@link CubismPlugin}.
 *
 * <p>First-party plugins must subscribe to typed {@code EventBus} events instead of overriding
 * deprecated {@code *Hooks} callbacks.</p>
 */
class FirstPartyPluginDeprecatedHooksArchitectureTest {

    private static final Path PROJECT_ROOT =
            Paths.get(System.getProperty("projectRoot", System.getProperty("user.dir")));
    private static final ObjectMapper MAPPER = new ObjectMapper();

    // Matches public method declarations: public [modifiers] <returnType> <name>(<params>)
    private static final Pattern PUBLIC_METHOD_PATTERN = Pattern.compile(
            "\\bpublic\\s+(?:(?:final|synchronized|default)\\s+)*(?:<[^>]+>\\s+)?[\\w.$<>\\[\\],\\s?]+?\\s+([a-zA-Z_$][\\w$]*)\\s*\\(([^)]*)\\)");

    private record HookSignature(String hookInterface, String methodName, int paramCount) {}

    @Test
    void noFirstPartyPluginEntrypointOverridesDeprecatedHooks() throws IOException {
        final Map<String, List<HookSignature>> deprecatedHooks = discoverDeprecatedHookMethods();
        assertFalse(deprecatedHooks.isEmpty(), "Expected deprecated *Hooks methods on CubismPlugin");
        assertTrue(deprecatedHooks.containsKey("onModelOpened"), "ModelFileHooks.onModelOpened must be tracked");
        assertTrue(
                deprecatedHooks.containsKey("beforeEditorExit"),
                "EditorLifecycleHooks.beforeEditorExit must be tracked");
        assertTrue(
                deprecatedHooks.containsKey("beforeSetParameterValue"),
                "ParameterHooks.beforeSetParameterValue must be tracked");

        final Path pluginsDir = PROJECT_ROOT.resolve("plugins");
        assertTrue(Files.isDirectory(pluginsDir), "plugins directory must exist: " + pluginsDir);

        final List<Path> descriptors = new ArrayList<>();
        try (Stream<Path> children = Files.list(pluginsDir)) {
            children.filter(Files::isDirectory).sorted().forEach(moduleDir -> {
                final Path descriptor = moduleDir.resolve("src/main/resources/META-INF/turboism/plugin.json");
                if (Files.isRegularFile(descriptor)) {
                    descriptors.add(descriptor);
                }
            });
        }
        assertTrue(descriptors.size() >= 6, "Expected at least 6 first-party plugin descriptors");

        final List<String> violations = new ArrayList<>();
        int inspectedEntrypoints = 0;

        for (final Path descriptor : descriptors) {
            final Path moduleDir = descriptor
                    .getParent()
                    .getParent()
                    .getParent()
                    .getParent()
                    .getParent()
                    .getParent();
            final JsonNode root = MAPPER.readTree(Files.readString(descriptor));
            final String pluginId =
                    root.path("id").asText(moduleDir.getFileName().toString());
            final JsonNode entrypoints = root.path("entrypoints");
            if (!entrypoints.isArray()) {
                continue;
            }
            for (final JsonNode ep : entrypoints) {
                final String fqcn = ep.asText("");
                if (fqcn.isBlank()) {
                    continue;
                }
                final Path sourceFile = moduleDir.resolve("src/main/java").resolve(fqcn.replace('.', '/') + ".java");
                if (!Files.isRegularFile(sourceFile)) {
                    continue;
                }
                inspectedEntrypoints++;
                final String source = Files.readString(sourceFile);
                for (final String violation : findViolations(pluginId, fqcn, source, deprecatedHooks)) {
                    violations.add(violation);
                }
            }
        }

        assertTrue(inspectedEntrypoints >= 6, "Expected to inspect at least 6 Java plugin entrypoints");
        assertTrue(
                violations.isEmpty(),
                "First-party plugins must not override deprecated *Hooks methods (use EventBus instead):\n  - "
                        + String.join("\n  - ", violations));
    }

    @Test
    void scannerDetectsDeprecatedHookOverridesWithOrWithoutOverrideAnnotation() {
        final Map<String, List<HookSignature>> deprecatedHooks = discoverDeprecatedHookMethods();
        final String syntheticSource = """
                package dev.turboism.plugin.example;
                import dev.turboism.sdk.cubism.CubismPlugin;
                import dev.turboism.sdk.cubism.ProjectContentSnapshot;
                import dev.turboism.sdk.cubism.model.Parameter;
                public final class SyntheticPlugin implements CubismPlugin {
                    @Override
                    public void onModelOpened(final ProjectContentSnapshot model) {}
                    public float beforeSetParameterValue(final Parameter parameter, final float value) {
                        return value;
                    }
                    // public void onModelClosed(final ProjectContentSnapshot model) {}
                }
                """;

        final List<String> violations =
                findViolations("dev.turboism.plugin.synthetic", "SyntheticPlugin", syntheticSource, deprecatedHooks);
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("ModelFileHooks.onModelOpened")),
                "Expected violation for onModelOpened, got: " + violations);
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("ParameterHooks.beforeSetParameterValue")),
                "Expected violation for beforeSetParameterValue, got: " + violations);
        assertFalse(
                violations.stream().anyMatch(v -> v.contains("onModelClosed")),
                "Commented-out hook must not trigger a violation: " + violations);
    }

    private static Map<String, List<HookSignature>> discoverDeprecatedHookMethods() {
        final Map<String, List<HookSignature>> byMethodName = new LinkedHashMap<>();
        final Set<Class<?>> visited = new LinkedHashSet<>();
        collectDeprecatedInterfaces(CubismPlugin.class, visited);
        for (final Class<?> iface : visited) {
            for (final Method method : iface.getDeclaredMethods()) {
                if (method.isSynthetic() || method.isBridge()) {
                    continue;
                }
                if (iface.isAnnotationPresent(Deprecated.class) || method.isAnnotationPresent(Deprecated.class)) {
                    byMethodName
                            .computeIfAbsent(method.getName(), ignored -> new ArrayList<>())
                            .add(new HookSignature(
                                    iface.getSimpleName(), method.getName(), method.getParameterCount()));
                }
            }
        }
        return byMethodName;
    }

    private static void collectDeprecatedInterfaces(final Class<?> type, final Set<Class<?>> visited) {
        for (final Class<?> iface : type.getInterfaces()) {
            if (iface.getSimpleName().endsWith("Hooks") && visited.add(iface)) {
                collectDeprecatedInterfaces(iface, visited);
            }
        }
    }

    private static List<String> findViolations(
            final String pluginId,
            final String entrypointClass,
            final String source,
            final Map<String, List<HookSignature>> deprecatedHooks) {
        final String stripped = stripCommentsAndStrings(source);
        final List<String> violations = new ArrayList<>();
        final Matcher matcher = PUBLIC_METHOD_PATTERN.matcher(stripped);
        while (matcher.find()) {
            final String methodName = matcher.group(1);
            final List<HookSignature> candidates = deprecatedHooks.get(methodName);
            if (candidates == null) {
                continue;
            }
            final int paramCount = countParameters(matcher.group(2));
            for (final HookSignature sig : candidates) {
                if (sig.paramCount() == paramCount) {
                    violations.add(pluginId + " (" + entrypointClass + ") overrides deprecated " + sig.hookInterface()
                            + "." + sig.methodName() + " (arity=" + paramCount + ")");
                }
            }
        }
        return violations;
    }

    private static int countParameters(final String rawParams) {
        final String trimmed = rawParams.trim();
        if (trimmed.isEmpty()) {
            return 0;
        }
        int depth = 0;
        int commas = 0;
        for (int i = 0; i < trimmed.length(); i++) {
            final char c = trimmed.charAt(i);
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                depth = Math.max(0, depth - 1);
            } else if (c == ',' && depth == 0) {
                commas++;
            }
        }
        return commas + 1;
    }

    private static String stripCommentsAndStrings(final String source) {
        final StringBuilder out = new StringBuilder(source.length());
        final int n = source.length();
        int i = 0;
        while (i < n) {
            final char c = source.charAt(i);
            final char next = (i + 1 < n) ? source.charAt(i + 1) : '\0';
            if (c == '/' && next == '/') {
                i += 2;
                while (i < n && source.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && next == '*') {
                i += 2;
                while (i + 1 < n && !(source.charAt(i) == '*' && source.charAt(i + 1) == '/')) {
                    if (source.charAt(i) == '\n') {
                        out.append('\n');
                    }
                    i++;
                }
                i += 2;
            } else if (c == '"') {
                out.append(' ');
                i++;
                while (i < n && source.charAt(i) != '"') {
                    if (source.charAt(i) == '\\' && i + 1 < n) {
                        i += 2;
                    } else {
                        i++;
                    }
                }
                i++;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }
}
