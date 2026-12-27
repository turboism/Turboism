package dev.turboism.plugin.mcp.support;

import dev.turboism.sdk.json.Json;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** Computes deterministic canonical JSON representations and lowercase SHA-256 hex digests for MCP. */
public final class McpDigests {

    private static final String ALGORITHM = "SHA-256";

    private McpDigests() {}

    /**
     * Handles sha256 hex.
     *
     * @param bytes the bytes
     * @return the result
     */
    public static String sha256Hex(final byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance(ALGORITHM).digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    static Object canonical(final Object value) {
        if (value instanceof Map<?, ?> map) {
            final var sorted = new TreeMap<String, Object>();
            map.forEach((k, v) -> sorted.put((String) k, canonical(v)));
            return sorted;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(McpDigests::canonical).toList();
        }
        if (value instanceof Number number) {
            return canonicalNumber(number);
        }
        return value;
    }

    private static Object canonicalNumber(final Number number) {
        if (number instanceof Byte || number instanceof Short || number instanceof Integer || number instanceof Long) {
            return number.longValue();
        }
        final BigDecimal decimal;
        if (number instanceof BigDecimal bd) {
            decimal = bd;
        } else if (number instanceof Double d) {
            if (!Double.isFinite(d)) return number;
            decimal = BigDecimal.valueOf(d);
        } else if (number instanceof Float f) {
            if (!Float.isFinite(f)) return number;
            decimal = BigDecimal.valueOf(f.doubleValue());
        } else {
            try {
                decimal = new BigDecimal(number.toString());
            } catch (NumberFormatException ignored) {
                return number;
            }
        }
        if (decimal.compareTo(BigDecimal.ZERO) == 0) {
            return 0L;
        }
        final BigDecimal stripped = decimal.stripTrailingZeros();
        if (stripped.scale() <= 0) {
            try {
                return stripped.longValueExact();
            } catch (ArithmeticException ignored) {
                return stripped.setScale(0);
            }
        }
        return stripped;
    }

    /**
     * Handles canonical json sha256 hex.
     *
     * @param value the value
     * @return the result
     */
    public static String canonicalJsonSha256Hex(final Object value) {
        final String encoded = Json.stringify(Map.of("value", canonical(value)));
        return sha256Hex(encoded.getBytes(StandardCharsets.UTF_8));
    }
}
