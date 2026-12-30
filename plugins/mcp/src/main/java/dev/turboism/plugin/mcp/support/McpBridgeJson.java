package dev.turboism.plugin.mcp.support;

/**
 * Pure {@code java.base} JSON micro-parser and JSON-RPC error builder shared by
 * {@code TurboismMcpBridge} and its standalone single-file assembly.
 *
 * <p>This file must stay pure US-ASCII.</p>
 */
public final class McpBridgeJson {

    private McpBridgeJson() {}

    /**
     * Returns the verbatim source token of the top-level member {@code name} in a
     * JSON object document, or {@code null} when the document is not an object or
     * the member is absent. The scan walks the document structurally - strings
     * honour backslash escapes and nested containers are skipped by depth - so a
     * same-named key inside a nested value cannot shadow the top-level member.
     *
     * @param json raw JSON object text
     * @param name top-level member name to locate
     * @return verbatim JSON token for the member, or {@code null} when absent
     */
    public static String jsonMember(final String json, final String name) {
        int index = skipWhitespace(json, 0);
        if (index >= json.length() || json.charAt(index) != '{') {
            return null;
        }
        index = skipWhitespace(json, index + 1);
        if (index < json.length() && json.charAt(index) == '}') {
            return null;
        }
        while (index < json.length()) {
            if (json.charAt(index) != '"') {
                return null;
            }
            final int keyStart = index;
            index = skipString(json, index);
            if (index < 0) {
                return null;
            }
            final String key = decodeString(json, keyStart, index);
            if (key == null) {
                return null;
            }
            index = skipWhitespace(json, index);
            if (index >= json.length() || json.charAt(index) != ':') {
                return null;
            }
            index = skipWhitespace(json, index + 1);
            final int valueStart = index;
            index = skipValue(json, index);
            if (index < 0) {
                return null;
            }
            if (key.equals(name)) {
                return json.substring(valueStart, index);
            }
            index = skipWhitespace(json, index);
            if (index >= json.length()) {
                return null;
            }
            final char separator = json.charAt(index++);
            if (separator == '}') {
                return null;
            }
            if (separator != ',') {
                return null;
            }
            index = skipWhitespace(json, index);
        }
        return null;
    }

    /**
     * Returns the decoded string of the top-level member {@code name}, or {@code null}.
     *
     * @param json raw JSON object text
     * @param name top-level member name to read
     * @return decoded string value, or {@code null} when absent or not a string
     */
    public static String jsonString(final String json, final String name) {
        final String token = jsonMember(json, name);
        if (token == null || !token.startsWith("\"") || token.length() < 2) {
            return null;
        }
        return decodeString(token, 0, token.length());
    }

    /**
     * Parses a top-level integer JSON member as a {@code long}, returning {@code defaultValue} if missing or invalid.
     *
     * @param json raw JSON object text
     * @param name top-level member name to read
     * @param defaultValue fallback value when absent or unparseable
     * @return parsed long value or {@code defaultValue}
     */
    public static long jsonLong(final String json, final String name, final long defaultValue) {
        final String token = jsonMember(json, name);
        if (token == null) return defaultValue;
        try {
            return Long.parseLong(token.strip());
        } catch (NumberFormatException invalid) {
            return defaultValue;
        }
    }

    /**
     * Appends a JSON object field with a pre-encoded raw JSON value to {@code out}.
     *
     * @param out destination buffer
     * @param first {@code true} when this is the first field in the object (omits leading comma)
     * @param name JSON field name
     * @param rawJsonValue pre-encoded JSON value token
     */
    public static void appendJsonField(
            final StringBuilder out, final boolean first, final String name, final String rawJsonValue) {
        if (!first) out.append(',');
        out.append('"').append(name).append("\":").append(rawJsonValue);
    }

    /**
     * Formats a JSON-RPC 2.0 error response without extra data.
     *
     * @param id pre-encoded JSON-RPC request id token
     * @param code JSON-RPC error code
     * @param message human-readable error message
     * @return serialized JSON-RPC 2.0 error payload
     */
    public static String error(final String id, final int code, final String message) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id
                + ",\"error\":{\"code\":" + code + ",\"message\":\""
                + escape(message) + "\"}}";
    }

    /**
     * Formats a JSON-RPC 2.0 error response with a pre-encoded {@code data} member.
     *
     * @param id pre-encoded JSON-RPC request id token
     * @param code JSON-RPC error code
     * @param message human-readable error message
     * @param rawJsonData pre-encoded JSON value for the error {@code data} field
     * @return serialized JSON-RPC 2.0 error payload
     */
    public static String errorWithData(
            final String id, final int code, final String message, final String rawJsonData) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id
                + ",\"error\":{\"code\":" + code + ",\"message\":\""
                + escape(message) + "\",\"data\":" + rawJsonData + "}}";
    }

    /**
     * Escapes a Java string for inclusion inside JSON double quotes.
     *
     * @param value raw string to escape
     * @return JSON-escaped string content without surrounding quotes
     */
    public static String escape(final String value) {
        final StringBuilder out = new StringBuilder(value.length() + 8);
        for (int index = 0; index < value.length(); index++) {
            final char c = value.charAt(index);
            switch (c) {
                case '"':
                    out.append("\\\"");
                    break;
                case '\\':
                    out.append("\\\\");
                    break;
                case '\b':
                    out.append("\\b");
                    break;
                case '\f':
                    out.append("\\f");
                    break;
                case '\n':
                    out.append("\\n");
                    break;
                case '\r':
                    out.append("\\r");
                    break;
                case '\t':
                    out.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
            }
        }
        return out.toString();
    }

    private static int skipWhitespace(final String json, final int start) {
        int index = start;
        while (index < json.length()) {
            final char c = json.charAt(index);
            if (c != ' ' && c != '\t' && c != '\n' && c != '\r') {
                break;
            }
            index++;
        }
        return index;
    }

    /** Returns the index after a complete string token, or -1 when unterminated. */
    private static int skipString(final String json, final int start) {
        for (int index = start + 1; index < json.length(); index++) {
            final char c = json.charAt(index);
            if (c == '\\') {
                index++;
            } else if (c == '"') {
                return index + 1;
            }
        }
        return -1;
    }

    /** Returns the index after a complete JSON value, or -1 when malformed. */
    private static int skipValue(final String json, final int start) {
        if (start >= json.length()) {
            return -1;
        }
        final char first = json.charAt(start);
        switch (first) {
            case '"':
                return skipString(json, start);
            case '{':
            case '[': {
                int depth = 0;
                for (int index = start; index < json.length(); index++) {
                    final char c = json.charAt(index);
                    if (c == '"') {
                        index = skipString(json, index) - 1;
                        if (index < -1) {
                            return -1;
                        }
                    } else if (c == '{' || c == '[') {
                        depth++;
                    } else if (c == '}' || c == ']') {
                        depth--;
                        if (depth == 0) {
                            return index + 1;
                        }
                    }
                }
                return -1;
            }
            default: {
                if (json.startsWith("true", start)) return start + 4;
                if (json.startsWith("false", start)) return start + 5;
                if (json.startsWith("null", start)) return start + 4;
                return skipNumber(json, start);
            }
        }
    }

    private static int skipNumber(final String json, final int start) {
        int index = start;
        if (index < json.length() && json.charAt(index) == '-') {
            index++;
        }
        index = skipDigits(json, index);
        if (index < 0) {
            return -1;
        }
        if (index < json.length() && json.charAt(index) == '.') {
            index = skipDigits(json, index + 1);
            if (index < 0) {
                return -1;
            }
        }
        if (index < json.length() && (json.charAt(index) == 'e' || json.charAt(index) == 'E')) {
            index++;
            if (index < json.length() && (json.charAt(index) == '+' || json.charAt(index) == '-')) {
                index++;
            }
            index = skipDigits(json, index);
            if (index < 0) {
                return -1;
            }
        }
        return index;
    }

    private static int skipDigits(final String json, final int start) {
        int index = start;
        while (index < json.length() && Character.isDigit(json.charAt(index))) {
            index++;
        }
        return index > start ? index : -1;
    }

    /**
     * Decodes the quoted JSON string token spanning {@code [start, end)}, honouring
     * every escape including surrogate pairs, or returns {@code null} when the
     * token is malformed.
     */
    private static String decodeString(final String json, final int start, final int end) {
        final StringBuilder out = new StringBuilder(end - start);
        int index = start + 1;
        final int last = end - 1;
        while (index < last) {
            final char c = json.charAt(index++);
            if (c != '\\') {
                out.append(c);
                continue;
            }
            if (index >= last) {
                return null;
            }
            final char escape = json.charAt(index++);
            switch (escape) {
                case '"' -> out.append('"');
                case '\\' -> out.append('\\');
                case '/' -> out.append('/');
                case 'b' -> out.append('\b');
                case 'f' -> out.append('\f');
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                case 't' -> out.append('\t');
                case 'u' -> {
                    try {
                        final int code = Integer.parseInt(json.substring(index, index + 4), 16);
                        index += 4;
                        if (Character.isHighSurrogate((char) code)) {
                            if (index + 6 > last || json.charAt(index) != '\\' || json.charAt(index + 1) != 'u') {
                                return null;
                            }
                            final int low = Integer.parseInt(json.substring(index + 2, index + 6), 16);
                            index += 6;
                            if (!Character.isLowSurrogate((char) low)) {
                                return null;
                            }
                            out.append((char) code).append((char) low);
                        } else {
                            out.append((char) code);
                        }
                    } catch (NumberFormatException | IndexOutOfBoundsException malformed) {
                        return null;
                    }
                }
                default -> {
                    return null;
                }
            }
        }
        return out.toString();
    }
}
