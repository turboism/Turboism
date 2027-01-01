package dev.turboism.adapter.cubism.editor.physics.simulator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure XML parser for Cubism built-in physics factory preset alias metadata. */
public final class PhysicsPresetAliasParser {

    private static final Pattern ATTRIBUTE_PATTERN = Pattern.compile("([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*\"([^\"]*)\"");

    private PhysicsPresetAliasParser() {}

    /**
     * Factory metadata connecting a Cubism message key, localized title, and Japanese alias.
     *
     * @param rawKey raw preset key from the factory XML
     * @param plainKey key with built-in prefix stripped
     * @param localizedName localized display title
     * @param aliasName alias label from XML
     */
    public record FactoryMeta(String rawKey, String plainKey, String localizedName, String aliasName) {}

    /**
     * Reads factory preset alias metadata from a classpath XML resource.
     *
     * @param loader host class loader providing the factory XML resource
     * @param resourcePath classpath path to the factory preset XML
     * @param presetElement XML element name for preset entries
     * @param nameAttribute XML attribute name holding the raw preset key
     * @param aliasAttribute XML attribute name holding the alias label
     * @param builtInPrefix built-in key prefix to strip for plain keys
     * @param localizer function resolving a plain key to a localized display name
     * @return map of raw key, plain key, and localized name to {@link FactoryMeta}
     */
    public static Map<String, FactoryMeta> readFactoryAliases(
            final ClassLoader loader,
            final String resourcePath,
            final String presetElement,
            final String nameAttribute,
            final String aliasAttribute,
            final String builtInPrefix,
            final UnaryOperator<String> localizer) {
        final Map<String, FactoryMeta> aliases = new LinkedHashMap<>();
        try (var stream = loader.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                return aliases;
            }
            final String text = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            for (final String element : presetElements(text, presetElement)) {
                final String rawName = attribute(element, nameAttribute);
                final String alias = attribute(element, aliasAttribute);
                if (rawName.isEmpty()) {
                    continue;
                }
                final String plainKey =
                        rawName.startsWith(builtInPrefix) ? rawName.substring(builtInPrefix.length()) : rawName;
                final String localizedName = localizer.apply(plainKey);
                final FactoryMeta meta = new FactoryMeta(rawName, plainKey, localizedName, alias);
                aliases.putIfAbsent(rawName, meta);
                aliases.putIfAbsent(plainKey, meta);
                if (!localizedName.isBlank()) {
                    aliases.putIfAbsent(localizedName, meta);
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // An unreadable factory resource degrades to key-only preset labels.
        }
        return aliases;
    }

    private static List<String> presetElements(final String text, final String presetElement) {
        final List<String> elements = new ArrayList<>();
        int cursor = 0;
        while (true) {
            final int start = text.indexOf("<" + presetElement, cursor);
            if (start < 0) {
                return elements;
            }
            final int end = text.indexOf('>', start);
            if (end < 0) {
                return elements;
            }
            elements.add(text.substring(start, end));
            cursor = end + 1;
        }
    }

    private static String attribute(final String element, final String name) {
        final Matcher matcher = ATTRIBUTE_PATTERN.matcher(element);
        while (matcher.find()) {
            if (name.equals(matcher.group(1))) {
                return matcher.group(2);
            }
        }
        return "";
    }
}
