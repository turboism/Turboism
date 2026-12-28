package dev.turboism.gradle.internal.boundary;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.gradle.api.GradleException;

/**
 * Zero-dependency, fail-closed RFC 8259 JSON parser for declarative boundary configuration files.
 *
 * <p>Unlike lenient parsers, this implementation enforces strict UTF-8 decoding, rejects duplicate
 * object keys, rejects trailing commas or comments, validates Unicode escape sequences, and rejects
 * trailing tokens after the root value. Object key order is preserved via {@link LinkedHashMap}.
 */
public final class StrictJsonParser {

    private final String text;
    private final String source;
    private int position;

    private StrictJsonParser(String text, String source) {
        this.text = text;
        this.source = source;
        this.position = 0;
    }

    /**
     * Parses raw UTF-8 JSON bytes and requires the root value to be a JSON object.
     *
     * @param bytes raw file bytes, decoded strictly as UTF-8
     * @param source human-readable file path or fixture label for error messages
     * @return immutable-ordered map representing the root JSON object
     * @throws GradleException if the bytes are invalid UTF-8, malformed JSON, contain duplicate keys,
     *     or do not represent a JSON object
     */
    public static Map<String, Object> parseObject(byte[] bytes, String source) {
        String decoded = decodeStrictUtf8(bytes, source);
        return parseObject(decoded, source);
    }

    /**
     * Parses a JSON string and requires the root value to be a JSON object.
     *
     * @param json JSON text to parse
     * @param source human-readable file path or fixture label for error messages
     * @return map representing the root JSON object in key declaration order
     * @throws GradleException if the text is malformed JSON, contains duplicate keys, or does not
     *     represent a JSON object
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObject(String json, String source) {
        Object value = parse(json, source);
        if (!(value instanceof Map<?, ?>)) {
            throw new GradleException(source + ": expected top-level JSON object");
        }
        return (Map<String, Object>) value;
    }

    /**
     * Parses any valid RFC 8259 JSON value and rejects any trailing content.
     *
     * @param json JSON text to parse
     * @param source human-readable file path or fixture label for error messages
     * @return parsed Java value ({@link Map}, {@link List}, {@link String}, {@link Long},
     *     {@link Double}, {@link Boolean}, or {@code null})
     * @throws GradleException if the text is malformed JSON or contains duplicate object keys
     */
    public static Object parse(String json, String source) {
        StrictJsonParser parser = new StrictJsonParser(json, source);
        parser.skipWhitespace();
        Object value = parser.readValue();
        parser.skipWhitespace();
        if (parser.position != parser.text.length()) {
            throw parser.error("unexpected trailing content");
        }
        return value;
    }

    private static String decodeStrictUtf8(byte[] bytes, String source) {
        try {
            return StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException failure) {
            throw new GradleException(source + ": file is not valid UTF-8", failure);
        }
    }

    private Object readValue() {
        skipWhitespace();
        if (position >= text.length()) {
            throw error("unexpected end of JSON input");
        }
        char ch = text.charAt(position);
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
                throw error("unexpected character '" + ch + "'");
            }
        };
    }

    private Map<String, Object> readObject() {
        expect('{');
        skipWhitespace();
        Map<String, Object> result = new LinkedHashMap<>();
        if (peek('}')) {
            position++;
            return Collections.unmodifiableMap(result);
        }
        while (true) {
            skipWhitespace();
            if (!peek('"')) {
                throw error("expected string object key");
            }
            String key = readString();
            if (result.containsKey(key)) {
                throw error("duplicate JSON object key '" + key + "'");
            }
            skipWhitespace();
            expect(':');
            Object value = readValue();
            result.put(key, value);
            skipWhitespace();
            if (peek(',')) {
                position++;
                continue;
            }
            if (peek('}')) {
                position++;
                return Collections.unmodifiableMap(result);
            }
            throw error("expected ',' or '}' in JSON object");
        }
    }

    private List<Object> readArray() {
        expect('[');
        skipWhitespace();
        List<Object> result = new ArrayList<>();
        if (peek(']')) {
            position++;
            return Collections.unmodifiableList(result);
        }
        while (true) {
            result.add(readValue());
            skipWhitespace();
            if (peek(',')) {
                position++;
                continue;
            }
            if (peek(']')) {
                position++;
                return Collections.unmodifiableList(result);
            }
            throw error("expected ',' or ']' in JSON array");
        }
    }

    private String readString() {
        expect('"');
        StringBuilder builder = new StringBuilder();
        while (position < text.length()) {
            char ch = text.charAt(position++);
            if (ch == '"') {
                return builder.toString();
            }
            if (ch < 0x20) {
                throw error("unescaped control character in JSON string");
            }
            if (ch == '\\') {
                if (position >= text.length()) {
                    throw error("unterminated escape sequence in JSON string");
                }
                char escaped = text.charAt(position++);
                switch (escaped) {
                    case '"' -> builder.append('"');
                    case '\\' -> builder.append('\\');
                    case '/' -> builder.append('/');
                    case 'b' -> builder.append('\b');
                    case 'f' -> builder.append('\f');
                    case 'n' -> builder.append('\n');
                    case 'r' -> builder.append('\r');
                    case 't' -> builder.append('\t');
                    case 'u' -> builder.append(readUnicodeEscape());
                    default -> throw error("invalid escape sequence '\\" + escaped + "'");
                }
            } else {
                builder.append(ch);
            }
        }
        throw error("unterminated JSON string");
    }

    private char readUnicodeEscape() {
        if (position + 4 > text.length()) {
            throw error("truncated Unicode escape in JSON string");
        }
        int codePoint = 0;
        for (int i = 0; i < 4; i++) {
            char hex = text.charAt(position++);
            int digit = hexDigit(hex);
            if (digit < 0) {
                throw error("non-ASCII hex digit '" + hex + "' in Unicode escape");
            }
            codePoint = (codePoint << 4) | digit;
        }
        return (char) codePoint;
    }

    private static int hexDigit(char ch) {
        if (ch >= '0' && ch <= '9') {
            return ch - '0';
        }
        if (ch >= 'a' && ch <= 'f') {
            return 10 + (ch - 'a');
        }
        if (ch >= 'A' && ch <= 'F') {
            return 10 + (ch - 'A');
        }
        return -1;
    }

    private Object readLiteral(String literal, Object value) {
        if (!text.startsWith(literal, position)) {
            throw error("expected '" + literal + "'");
        }
        position += literal.length();
        return value;
    }

    private Number readNumber() {
        int start = position;
        if (peek('-')) {
            position++;
        }
        if (position >= text.length()) {
            throw error("incomplete JSON number");
        }
        char firstDigit = text.charAt(position);
        if (firstDigit == '0') {
            position++;
        } else if (firstDigit >= '1' && firstDigit <= '9') {
            position++;
            while (position < text.length() && isDigit(text.charAt(position))) {
                position++;
            }
        } else {
            throw error("invalid JSON number");
        }
        boolean isFloat = false;
        if (peek('.')) {
            isFloat = true;
            position++;
            if (position >= text.length() || !isDigit(text.charAt(position))) {
                throw error("expected digit after decimal point");
            }
            while (position < text.length() && isDigit(text.charAt(position))) {
                position++;
            }
        }
        if (peek('e') || peek('E')) {
            isFloat = true;
            position++;
            if (peek('+') || peek('-')) {
                position++;
            }
            if (position >= text.length() || !isDigit(text.charAt(position))) {
                throw error("expected digit in exponent");
            }
            while (position < text.length() && isDigit(text.charAt(position))) {
                position++;
            }
        }
        String token = text.substring(start, position);
        try {
            if (isFloat) {
                return Double.parseDouble(token);
            }
            return Long.parseLong(token);
        } catch (NumberFormatException failure) {
            throw new GradleException(source + ": invalid JSON number '" + token + "'", failure);
        }
    }

    private static boolean isDigit(char ch) {
        return ch >= '0' && ch <= '9';
    }

    private void skipWhitespace() {
        while (position < text.length()) {
            char ch = text.charAt(position);
            if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') {
                position++;
            } else {
                break;
            }
        }
    }

    private boolean peek(char expected) {
        return position < text.length() && text.charAt(position) == expected;
    }

    private void expect(char expected) {
        if (!peek(expected)) {
            throw error("expected '" + expected + "'");
        }
        position++;
    }

    private GradleException error(String detail) {
        return new GradleException(source + " (offset " + position + "): " + detail);
    }
}
