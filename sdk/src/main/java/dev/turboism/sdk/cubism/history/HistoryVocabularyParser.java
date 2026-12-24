package dev.turboism.sdk.cubism.history;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal, strict, dependency-free JSON parser for {@link HistoryVocabulary}.
 *
 * <p>The {@code sdk} module intentionally declares zero runtime dependencies, so the bundled
 * vocabulary resource is parsed with a small recursive-descent RFC 8259 parser.</p>
 */
final class HistoryVocabularyParser {

    private final String input;
    private int pos;

    private HistoryVocabularyParser(final String input) {
        this.input = input;
    }

    static Map<String, Object> parseObject(final String json) {
        final HistoryVocabularyParser parser = new HistoryVocabularyParser(json);
        parser.skipWhitespace();
        final Map<String, Object> root = parser.readObject();
        parser.skipWhitespace();
        if (parser.pos != parser.input.length()) {
            throw new IllegalArgumentException("Unexpected trailing JSON content at index " + parser.pos);
        }
        return root;
    }

    private Object readValue() {
        skipWhitespace();
        if (pos >= input.length()) {
            throw new IllegalArgumentException("Unexpected end of JSON input");
        }
        final char ch = input.charAt(pos);
        return switch (ch) {
            case '{' -> readObject();
            case '[' -> readArray();
            case '"' -> readString();
            case 't' -> readLiteral("true", Boolean.TRUE);
            case 'f' -> readLiteral("false", Boolean.FALSE);
            case 'n' -> readLiteral("null", null);
            default -> {
                if (ch == '-' || (ch >= '0' && ch <= '9')) {
                    yield readNumber();
                }
                throw new IllegalArgumentException("Unexpected JSON token '" + ch + "' at index " + pos);
            }
        };
    }

    private Map<String, Object> readObject() {
        expect('{');
        skipWhitespace();
        final Map<String, Object> map = new LinkedHashMap<>();
        if (peek('}')) {
            pos++;
            return Collections.unmodifiableMap(map);
        }
        while (true) {
            skipWhitespace();
            final String key = readString();
            skipWhitespace();
            expect(':');
            final Object value = readValue();
            if (map.put(key, value) != null) {
                throw new IllegalArgumentException("Duplicate JSON key: " + key);
            }
            skipWhitespace();
            if (peek(',')) {
                pos++;
                continue;
            }
            if (peek('}')) {
                pos++;
                return Collections.unmodifiableMap(map);
            }
            throw new IllegalArgumentException("Expected ',' or '}' in JSON object at index " + pos);
        }
    }

    private List<Object> readArray() {
        expect('[');
        skipWhitespace();
        final List<Object> list = new ArrayList<>();
        if (peek(']')) {
            pos++;
            return Collections.unmodifiableList(list);
        }
        while (true) {
            list.add(readValue());
            skipWhitespace();
            if (peek(',')) {
                pos++;
                continue;
            }
            if (peek(']')) {
                pos++;
                return Collections.unmodifiableList(list);
            }
            throw new IllegalArgumentException("Expected ',' or ']' in JSON array at index " + pos);
        }
    }

    private String readString() {
        expect('"');
        final StringBuilder sb = new StringBuilder();
        while (pos < input.length()) {
            final char ch = input.charAt(pos++);
            if (ch == '"') {
                return sb.toString();
            }
            if (ch == '\\') {
                if (pos >= input.length()) {
                    throw new IllegalArgumentException("Unterminated escape sequence in JSON string");
                }
                final char escaped = input.charAt(pos++);
                switch (escaped) {
                    case '"', '\\', '/' -> sb.append(escaped);
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'u' -> {
                        if (pos + 4 > input.length()) {
                            throw new IllegalArgumentException("Incomplete unicode escape at index " + pos);
                        }
                        final String hex = input.substring(pos, pos + 4);
                        pos += 4;
                        sb.append((char) Integer.parseInt(hex, 16));
                    }
                    default -> throw new IllegalArgumentException("Invalid JSON escape '\\" + escaped + "'");
                }
            } else if (ch < 0x20) {
                throw new IllegalArgumentException("Unescaped control character in JSON string at index " + (pos - 1));
            } else {
                sb.append(ch);
            }
        }
        throw new IllegalArgumentException("Unterminated JSON string");
    }

    private Object readLiteral(final String literal, final Object value) {
        if (!input.startsWith(literal, pos)) {
            throw new IllegalArgumentException("Expected JSON literal '" + literal + "' at index " + pos);
        }
        pos += literal.length();
        return value;
    }

    private Number readNumber() {
        final int start = pos;
        if (peek('-')) {
            pos++;
        }
        while (pos < input.length() && input.charAt(pos) >= '0' && input.charAt(pos) <= '9') {
            pos++;
        }
        boolean decimal = false;
        if (peek('.')) {
            decimal = true;
            pos++;
            while (pos < input.length() && input.charAt(pos) >= '0' && input.charAt(pos) <= '9') {
                pos++;
            }
        }
        if (peek('e') || peek('E')) {
            decimal = true;
            pos++;
            if (peek('+') || peek('-')) {
                pos++;
            }
            while (pos < input.length() && input.charAt(pos) >= '0' && input.charAt(pos) <= '9') {
                pos++;
            }
        }
        final String token = input.substring(start, pos);
        if (decimal) {
            return Double.valueOf(token);
        }
        return Long.valueOf(token);
    }

    private void skipWhitespace() {
        while (pos < input.length()) {
            final char ch = input.charAt(pos);
            if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') {
                pos++;
            } else {
                break;
            }
        }
    }

    private boolean peek(final char expected) {
        return pos < input.length() && input.charAt(pos) == expected;
    }

    private void expect(final char expected) {
        if (!peek(expected)) {
            throw new IllegalArgumentException("Expected '" + expected + "' at index " + pos);
        }
        pos++;
    }
}
