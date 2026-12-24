package dev.turboism.sdk.appearance;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Theme archives use #RRGGBBAA. The runtime uses packed ARGB. Missing entries retain native colors. */
public enum DeformerPart {
    /** Edge option. */
    EDGE,
    /** Detail option. */
    DETAIL,
    /** Corner option. */
    CORNER,
    /** Point option. */
    POINT,
    /** Selected option. */
    SELECTED,
    /** Anchor option. */
    ANCHOR,
    /** Arm option. */
    ARM,
    /** Tip option. */
    TIP,
    /** Ring option. */
    RING,
    /** Axis option. */
    AXIS,
    /** Bone option. */
    BONE,
    /** Handle option. */
    HANDLE;

    private static final String PREFIX = "theme.deformer.";
    private static final Pattern RGBA = Pattern.compile("#[a-fA-F0-9]{8}");
    private static final String HEX = "#%08X";
    private static final int FIRST_DIGIT = 1;
    private static final int HEX_RADIX = 16;

    /**
     * Returns the stable theme key for this deformer part.
     *
     * @return the key
     */
    public String key() {
        return PREFIX + name().toLowerCase(Locale.ROOT);
    }

    /**
     * Encodes a packed ARGB color as an RGBA theme value.
     *
     * @param argb the argb
     * @return the format
     */
    public String format(int argb) {
        return HEX.formatted(Integer.rotateLeft(argb, Byte.SIZE));
    }

    /**
     * Returns valid overrides and leaves missing or invalid colors to Cubism.
     *
     * @param values the values
     * @return the read
     */
    public static Map<DeformerPart, Integer> read(Map<String, String> values) {
        final var result = new EnumMap<DeformerPart, Integer>(DeformerPart.class);
        for (final var part : values()) {
            final String value = values.get(part.key());
            if (value != null && RGBA.matcher(value).matches()) {
                final int packed = Integer.parseUnsignedInt(value.substring(FIRST_DIGIT), HEX_RADIX);
                result.put(part, Integer.rotateRight(packed, Byte.SIZE));
            }
        }
        return Map.copyOf(result);
    }
}
