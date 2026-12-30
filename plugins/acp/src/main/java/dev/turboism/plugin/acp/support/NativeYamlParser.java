package dev.turboism.plugin.acp.support;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Lightweight indentation-based YAML subset parser for local agent configuration files. */
final class NativeYamlParser {

    private static final String YAML_NULL = "null";
    private static final String YAML_NULL_TILDE = "~";
    private static final String YAML_TRUE = "true";
    private static final String YAML_FALSE = "false";
    private static final String YAML_TAG_PREFIX = "!!";
    private static final String YAML_DOCUMENT_START = "---";
    private static final String YAML_DOCUMENT_END = "...";

    private NativeYamlParser() {}

    static Object parse(final byte[] bytes) {
        if (bytes == null || bytes.length == 0) return null;
        try {
            final List<YamlLine> lines = parseYamlLines(bytes);
            if (lines.isEmpty()) return null;
            if (lines.size() == 1) {
                final String single = lines.get(0).content();
                if (single.startsWith("[") || single.startsWith("{")) return parseYamlScalar(single);
            }
            return new YamlParser(lines).parseDocument();
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    private static List<YamlLine> parseYamlLines(final byte[] bytes) {
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') text = text.substring(1);
        final ArrayList<YamlLine> lines = new ArrayList<>();
        for (String raw : text.split("\\R")) {
            if (raw.isBlank()) continue;
            int indent = 0;
            while (indent < raw.length() && raw.charAt(indent) == ' ') indent++;
            if (indent < raw.length() && raw.charAt(indent) == '\t') continue;
            final String content = stripYamlComment(raw.substring(indent)).stripTrailing();
            if (content.isBlank() || YAML_DOCUMENT_START.equals(content) || YAML_DOCUMENT_END.equals(content)) {
                continue;
            }
            lines.add(new YamlLine(indent, content));
        }
        return List.copyOf(lines);
    }

    private static String stripYamlComment(final String text) {
        char quote = 0;
        boolean escaped = false;
        for (int index = 0; index < text.length(); index++) {
            final char value = text.charAt(index);
            if (escaped) {
                escaped = false;
                continue;
            }
            if (quote != 0) {
                if (quote == '"' && value == '\\') {
                    escaped = true;
                } else if (quote == '\''
                        && value == '\''
                        && index + 1 < text.length()
                        && text.charAt(index + 1) == '\'') {
                    index++;
                } else if (value == quote) {
                    quote = 0;
                }
                continue;
            }
            if (value == '"' || value == '\'') {
                quote = value;
                continue;
            }
            if (value == '#' && (index == 0 || Character.isWhitespace(text.charAt(index - 1)))) {
                return text.substring(0, index);
            }
        }
        return text;
    }

    private static Object parseYamlScalar(final String raw) {
        final String value = raw.strip();
        if (value.isEmpty()) return "";
        if (value.startsWith("[") && value.endsWith("]")) {
            final ArrayList<Object> list = new ArrayList<>();
            for (String part : splitFlowItems(value.substring(1, value.length() - 1))) {
                final String item = part.strip();
                if (!item.isEmpty()) list.add(parseYamlScalar(item));
            }
            return list;
        }
        if (value.startsWith("{") && value.endsWith("}")) {
            final LinkedHashMap<String, Object> map = new LinkedHashMap<>();
            for (String part : splitFlowItems(value.substring(1, value.length() - 1))) {
                final int colon = findYamlColon(part);
                if (colon <= 0) continue;
                final String key = unquoteYamlKey(part.substring(0, colon).strip());
                if (key == null || key.isBlank() || isCredentialKey(key)) continue;
                map.put(key, parseYamlScalar(part.substring(colon + 1).strip()));
            }
            return map;
        }
        if (value.length() >= 2) {
            final char first = value.charAt(0);
            if (first == '\'' && value.charAt(value.length() - 1) == '\'') {
                return value.substring(1, value.length() - 1).replace("''", "'");
            }
            if (first == '"' && value.charAt(value.length() - 1) == '"') {
                return unescapeDoubleQuoted(value.substring(1, value.length() - 1));
            }
        }
        if (value.startsWith(YAML_TAG_PREFIX)) return null;
        if (YAML_NULL.equals(value) || YAML_NULL_TILDE.equals(value)) return null;
        if (YAML_TRUE.equals(value)) return Boolean.TRUE;
        if (YAML_FALSE.equals(value)) return Boolean.FALSE;
        return value;
    }

    private static List<String> splitFlowItems(final String text) {
        final ArrayList<String> items = new ArrayList<>();
        char quote = 0;
        boolean escaped = false;
        int depth = 0;
        int start = 0;
        for (int index = 0; index < text.length(); index++) {
            final char value = text.charAt(index);
            if (escaped) {
                escaped = false;
                continue;
            }
            if (quote != 0) {
                if (quote == '"' && value == '\\') escaped = true;
                else if (value == quote) quote = 0;
                continue;
            }
            if (value == '"' || value == '\'') {
                quote = value;
            } else if (value == '[' || value == '{') {
                depth++;
            } else if (value == ']' || value == '}') {
                if (depth > 0) depth--;
            } else if (value == ',' && depth == 0) {
                items.add(text.substring(start, index));
                start = index + 1;
            }
        }
        items.add(text.substring(start));
        return items;
    }

    private static String unquoteYamlKey(final String raw) {
        final String key = raw.strip();
        if (key.length() >= 2) {
            final char quote = key.charAt(0);
            if ((quote == '"' || quote == '\'') && key.charAt(key.length() - 1) == quote) {
                return key.substring(1, key.length() - 1);
            }
        }
        return key;
    }

    private static String unescapeDoubleQuoted(final String text) {
        final StringBuilder result = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            final char value = text.charAt(index);
            if (value != '\\' || index + 1 >= text.length()) {
                result.append(value);
                continue;
            }
            final char next = text.charAt(++index);
            switch (next) {
                case 'n' -> result.append('\n');
                case 'r' -> result.append('\r');
                case 't' -> result.append('\t');
                case '"' -> result.append('"');
                case '\\' -> result.append('\\');
                default -> result.append('\\').append(next);
            }
        }
        return result.toString();
    }

    private static int findYamlColon(final String text) {
        char quote = 0;
        boolean escaped = false;
        int depth = 0;
        for (int index = 0; index < text.length(); index++) {
            final char value = text.charAt(index);
            if (escaped) {
                escaped = false;
                continue;
            }
            if (quote != 0) {
                if (quote == '"' && value == '\\') escaped = true;
                else if (value == quote) quote = 0;
                continue;
            }
            if (value == '"' || value == '\'') {
                quote = value;
            } else if (value == '[' || value == '{') {
                depth++;
            } else if (value == ']' || value == '}') {
                if (depth > 0) depth--;
            } else if (depth == 0
                    && value == ':'
                    && (index + 1 == text.length() || Character.isWhitespace(text.charAt(index + 1)))) {
                return index;
            }
        }
        return -1;
    }

    private static boolean isCredentialKey(final String key) {
        final String lower = key.toLowerCase(Locale.ROOT);
        return lower.contains("apikey")
                || lower.contains("api_key")
                || lower.contains("token")
                || lower.contains("secret")
                || lower.contains("password")
                || lower.contains("credential")
                || lower.equals("headers")
                || lower.equals("authorization");
    }

    private static boolean isYamlListItem(final String content) {
        return content.equals("-") || content.startsWith("- ");
    }

    private record YamlLine(int indent, String content) {}

    private static final class YamlParser {
        private final List<YamlLine> lines;
        private int index;

        YamlParser(final List<YamlLine> lines) {
            this.lines = lines;
        }

        Object parseDocument() {
            if (lines.isEmpty()) return Map.of();
            return parseNode(lines.get(0).indent());
        }

        private Object parseNode(final int indent) {
            if (index >= lines.size()) return null;
            final YamlLine line = lines.get(index);
            if (line.indent() < indent) return null;
            return isYamlListItem(line.content()) ? parseList(indent) : parseMap(indent);
        }

        private Map<String, Object> parseMap(final int indent) {
            final LinkedHashMap<String, Object> map = new LinkedHashMap<>();
            while (index < lines.size()) {
                final YamlLine line = lines.get(index);
                if (line.indent() < indent) break;
                if (line.indent() > indent) {
                    index++;
                    continue;
                }
                if (isYamlListItem(line.content())) break;
                parseMapEntry(map, line.content(), indent);
            }
            return map;
        }

        private void parseMapEntry(final Map<String, Object> map, final String content, final int indent) {
            final int colon = findYamlColon(content);
            if (colon <= 0) {
                index++;
                return;
            }
            final String key = unquoteYamlKey(content.substring(0, colon).strip());
            final String rest = content.substring(colon + 1).strip();
            index++;
            if (key.isEmpty()) return;
            if (isCredentialKey(key)) {
                consumeIgnoredValue(rest, indent);
                return;
            }
            final Object value;
            if (rest.startsWith("|") || rest.startsWith(">")) {
                value = consumeBlockScalar(indent);
            } else if (rest.isEmpty()) {
                value = parseNestedValue(indent, Map.of());
            } else {
                value = parseYamlScalar(rest);
            }
            map.put(key, value);
        }

        private void parseListItemMapEntry(final Map<String, Object> map, final String content, final int indent) {
            final int colon = findYamlColon(content);
            if (colon <= 0) return;
            final String key = unquoteYamlKey(content.substring(0, colon).strip());
            final String rest = content.substring(colon + 1).strip();
            if (key.isEmpty()) return;
            if (isCredentialKey(key)) {
                consumeIgnoredValue(rest, indent);
                return;
            }
            final Object value;
            if (rest.startsWith("|") || rest.startsWith(">")) {
                value = consumeBlockScalar(indent);
            } else if (rest.isEmpty()) {
                value = parseNestedValue(indent, Map.of());
            } else {
                value = parseYamlScalar(rest);
            }
            map.put(key, value);
        }

        private Object parseNestedValue(final int indent, final Object emptyValue) {
            if (index >= lines.size()) return emptyValue;
            final YamlLine next = lines.get(index);
            if (next.indent() <= indent) return emptyValue;
            return parseNode(next.indent());
        }

        private void consumeIgnoredValue(final String rest, final int indent) {
            if (rest.startsWith("|") || rest.startsWith(">")) {
                consumeBlockScalar(indent);
                return;
            }
            if (!rest.isEmpty() || index >= lines.size() || lines.get(index).indent() <= indent) return;
            index++;
            while (index < lines.size() && lines.get(index).indent() > indent) index++;
        }

        private String consumeBlockScalar(final int indent) {
            final StringBuilder body = new StringBuilder();
            while (index < lines.size() && lines.get(index).indent() > indent) {
                if (body.length() > 0) body.append('\n');
                body.append(lines.get(index).content());
                index++;
            }
            return body.toString();
        }

        private List<Object> parseList(final int indent) {
            final ArrayList<Object> items = new ArrayList<>();
            while (index < lines.size()) {
                final YamlLine line = lines.get(index);
                if (line.indent() != indent || !isYamlListItem(line.content())) break;
                final String content = line.content();
                int offset = 1;
                while (offset < content.length() && content.charAt(offset) == ' ') offset++;
                final String itemText = content.substring(offset).strip();
                final int itemIndent = indent + offset;
                index++;
                if (itemText.isEmpty()) {
                    if (index < lines.size() && lines.get(index).indent() > indent) {
                        items.add(parseNode(lines.get(index).indent()));
                    } else {
                        items.add(null);
                    }
                    continue;
                }
                if (!itemText.startsWith("{") && !itemText.startsWith("[") && findYamlColon(itemText) > 0) {
                    final LinkedHashMap<String, Object> itemMap = new LinkedHashMap<>();
                    parseListItemMapEntry(itemMap, itemText, itemIndent);
                    if (index < lines.size()
                            && lines.get(index).indent() == itemIndent
                            && !isYamlListItem(lines.get(index).content())) {
                        itemMap.putAll(parseMap(itemIndent));
                    }
                    items.add(itemMap);
                } else {
                    items.add(parseYamlScalar(itemText));
                }
            }
            return items;
        }
    }
}
