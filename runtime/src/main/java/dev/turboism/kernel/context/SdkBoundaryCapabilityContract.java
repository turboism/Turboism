package dev.turboism.kernel.context;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable SDK boundary capability contract loaded from the shared JSON resource
 * {@value #RESOURCE_PATH}.
 *
 * <p>Both {@link SdkBoundaryProxy} / {@link BoundaryPolicy} at runtime and the compatibility matrix
 * generator consume the same resource so interface capabilities, method overrides, and texture
 * write rules remain a single source of truth. Any missing resource, malformed JSON, unknown class,
 * or missing method signature fails fast during initialization.</p>
 */
final class SdkBoundaryCapabilityContract {

    static final String RESOURCE_PATH = "/dev/turboism/kernel/context/sdk-boundary-capabilities.json";
    static final String EXPECTED_FORMAT = "turboism.sdk-boundary-capabilities/v1";
    static final int EXPECTED_SCHEMA_VERSION = 1;

    private final Map<Class<?>, Set<String>> requiredCapabilities;
    private final Map<Method, Set<String>> methodCapabilities;
    private final Class<?> textureWriteOwner;
    private final String textureWriteCapability;
    private final Set<String> textureWriteMethods;

    private SdkBoundaryCapabilityContract(
            final Map<Class<?>, Set<String>> requiredCapabilities,
            final Map<Method, Set<String>> methodCapabilities,
            final Class<?> textureWriteOwner,
            final String textureWriteCapability,
            final Set<String> textureWriteMethods) {
        this.requiredCapabilities = Map.copyOf(requiredCapabilities);
        this.methodCapabilities = Map.copyOf(methodCapabilities);
        this.textureWriteOwner = Objects.requireNonNull(textureWriteOwner, "textureWriteOwner");
        this.textureWriteCapability = Objects.requireNonNull(textureWriteCapability, "textureWriteCapability");
        this.textureWriteMethods = Set.copyOf(textureWriteMethods);
    }

    static SdkBoundaryCapabilityContract loadDefault() {
        try (InputStream stream = SdkBoundaryCapabilityContract.class.getResourceAsStream(RESOURCE_PATH)) {
            if (stream == null) {
                throw new IllegalStateException(
                        "SDK boundary capability contract resource is missing: " + RESOURCE_PATH);
            }
            return parse(stream, SdkBoundaryCapabilityContract.class.getClassLoader());
        } catch (IOException failure) {
            throw new IllegalStateException(
                    "Failed to read SDK boundary capability contract resource: " + RESOURCE_PATH, failure);
        }
    }

    /**
     * Parses a capability contract JSON stream using the supplied class loader.
     *
     * <p>Accepts a {@code null} loader so classes loaded on {@code Boot-Class-Path} resolve via
     * the bootstrap class loader.</p>
     */
    static SdkBoundaryCapabilityContract parse(final InputStream stream, final ClassLoader classLoader) {
        if (stream == null) {
            throw new IllegalStateException("SDK boundary capability contract stream must not be null");
        }
        final JsonNode root;
        try {
            root = RuntimeJson.strict().readTree(stream);
        } catch (IOException failure) {
            throw new IllegalStateException("Failed to parse SDK boundary capability contract JSON", failure);
        }
        if (root == null || !root.isObject()) {
            throw new IllegalStateException("SDK boundary capability contract root must be a JSON object");
        }
        final String format = requireNonBlankText(root, "format", "root");
        if (!EXPECTED_FORMAT.equals(format)) {
            throw new IllegalStateException("Unsupported SDK boundary capability contract format: " + format
                    + " (expected " + EXPECTED_FORMAT + ")");
        }
        final JsonNode schemaVersionNode = root.get("schemaVersion");
        if (schemaVersionNode == null
                || !schemaVersionNode.isInt()
                || schemaVersionNode.intValue() != EXPECTED_SCHEMA_VERSION) {
            throw new IllegalStateException(
                    "Unsupported SDK boundary capability contract schemaVersion: " + schemaVersionNode);
        }

        final Map<Class<?>, Set<String>> required =
                parseRequiredCapabilities(root.get("requiredCapabilities"), classLoader);
        final Map<Method, Set<String>> methods = parseMethodCapabilities(root.get("methodCapabilities"), classLoader);
        final TextureWriteSpec textureWrite = parseTextureWrite(root.get("textureWrite"), classLoader);
        return new SdkBoundaryCapabilityContract(
                required, methods, textureWrite.owner, textureWrite.capability, textureWrite.methods);
    }

    Map<Class<?>, Set<String>> requiredCapabilities() {
        return requiredCapabilities;
    }

    Map<Method, Set<String>> methodCapabilities() {
        return methodCapabilities;
    }

    Class<?> textureWriteOwner() {
        return textureWriteOwner;
    }

    String textureWriteCapability() {
        return textureWriteCapability;
    }

    Set<String> textureWriteMethods() {
        return textureWriteMethods;
    }

    private static Map<Class<?>, Set<String>> parseRequiredCapabilities(
            final JsonNode node, final ClassLoader classLoader) {
        if (node == null || !node.isObject() || node.isEmpty()) {
            throw new IllegalStateException(
                    "SDK boundary capability contract 'requiredCapabilities' must be a non-empty JSON object");
        }
        final Map<Class<?>, Set<String>> required = new LinkedHashMap<>();
        final Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            final Map.Entry<String, JsonNode> entry = fields.next();
            final Class<?> sdkInterface = resolveClass(entry.getKey(), classLoader);
            final Set<String> capabilities =
                    parseStringSet(entry.getValue(), "requiredCapabilities." + entry.getKey(), false);
            if (required.put(sdkInterface, capabilities) != null) {
                throw new IllegalStateException("Duplicate requiredCapabilities entry for " + sdkInterface.getName());
            }
        }
        return required;
    }

    private static Map<Method, Set<String>> parseMethodCapabilities(
            final JsonNode node, final ClassLoader classLoader) {
        if (node == null || !node.isArray() || node.isEmpty()) {
            throw new IllegalStateException(
                    "SDK boundary capability contract 'methodCapabilities' must be a non-empty JSON array");
        }
        final Map<Method, Set<String>> overrides = new LinkedHashMap<>();
        int index = 0;
        for (final JsonNode item : node) {
            final String context = "methodCapabilities[" + index + "]";
            if (item == null || !item.isObject()) {
                throw new IllegalStateException(context + " must be a JSON object");
            }
            final String ownerName = requireNonBlankText(item, "owner", context);
            final String methodName = requireNonBlankText(item, "method", context);
            final Class<?> owner = resolveClass(ownerName, classLoader);
            final Class<?>[] parameterTypes = parseParameterTypes(item.get("parameterTypes"), context, classLoader);
            final Method resolved = resolveMethod(owner, methodName, parameterTypes);
            final Set<String> capabilities = parseStringSet(item.get("capabilities"), context + ".capabilities", true);
            if (overrides.put(resolved, capabilities) != null) {
                throw new IllegalStateException("Duplicate methodCapabilities entry for " + resolved);
            }
            index++;
        }
        return overrides;
    }

    private static TextureWriteSpec parseTextureWrite(final JsonNode node, final ClassLoader classLoader) {
        if (node == null || !node.isObject()) {
            throw new IllegalStateException("SDK boundary capability contract 'textureWrite' must be a JSON object");
        }
        final String ownerName = requireNonBlankText(node, "owner", "textureWrite");
        final Class<?> owner = resolveClass(ownerName, classLoader);
        final String capability = requireNonBlankText(node, "capability", "textureWrite");
        final Set<String> methods = parseStringSet(node.get("methods"), "textureWrite.methods", false);
        final Set<String> declaredNames = new LinkedHashSet<>();
        for (final Method method : owner.getMethods()) {
            if (method.getDeclaringClass() == owner) {
                declaredNames.add(method.getName());
            }
        }
        for (final String methodName : methods) {
            if (!declaredNames.contains(methodName)) {
                throw new IllegalStateException(
                        "textureWrite method is missing on " + owner.getName() + ": " + methodName);
            }
        }
        return new TextureWriteSpec(owner, capability, methods);
    }

    private static Class<?>[] parseParameterTypes(
            final JsonNode node, final String context, final ClassLoader classLoader) {
        if (node == null || !node.isArray()) {
            throw new IllegalStateException(context + ".parameterTypes must be a JSON array");
        }
        final Class<?>[] types = new Class<?>[node.size()];
        for (int i = 0; i < node.size(); i++) {
            final JsonNode element = node.get(i);
            if (element == null || !element.isTextual() || element.asText().isBlank()) {
                throw new IllegalStateException(context + ".parameterTypes[" + i + "] must be a non-blank string");
            }
            types[i] = resolveClass(element.asText(), classLoader);
        }
        return types;
    }

    private static Set<String> parseStringSet(final JsonNode node, final String context, final boolean allowEmpty) {
        if (node == null || !node.isArray()) {
            throw new IllegalStateException(context + " must be a JSON array");
        }
        if (!allowEmpty && node.isEmpty()) {
            throw new IllegalStateException(context + " must not be empty");
        }
        final Set<String> values = new LinkedHashSet<>();
        for (int i = 0; i < node.size(); i++) {
            final JsonNode element = node.get(i);
            if (element == null || !element.isTextual() || element.asText().isBlank()) {
                throw new IllegalStateException(context + "[" + i + "] must be a non-blank string");
            }
            values.add(element.asText());
        }
        return Set.copyOf(values);
    }

    private static String requireNonBlankText(final JsonNode object, final String field, final String context) {
        final JsonNode value = object.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            throw new IllegalStateException(context + "." + field + " must be a non-blank string");
        }
        return value.asText();
    }

    private static Class<?> resolveClass(final String name, final ClassLoader classLoader) {
        return switch (name) {
            case "boolean" -> boolean.class;
            case "byte" -> byte.class;
            case "short" -> short.class;
            case "int" -> int.class;
            case "long" -> long.class;
            case "float" -> float.class;
            case "double" -> double.class;
            case "char" -> char.class;
            default -> {
                try {
                    yield HostClassCache.load(classLoader, name, false);
                } catch (ClassNotFoundException missing) {
                    throw new IllegalStateException(
                            "SDK boundary capability contract references missing class: " + name, missing);
                }
            }
        };
    }

    private static Method resolveMethod(final Class<?> owner, final String name, final Class<?>[] parameters) {
        try {
            return HostHandleBinder.publicMethod(owner, name, parameters);
        } catch (NoSuchMethodException missing) {
            throw new IllegalStateException(
                    "intercepted SDK method is missing: " + owner.getName() + '.' + name, missing);
        }
    }

    private record TextureWriteSpec(Class<?> owner, String capability, Set<String> methods) {}
}
