package dev.turboism.compatibility.policy;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

/**
 * One exact {@code major.minor.patch} Cubism Editor version.
 *
 * <p>The host declares versions as three digit groups and writes leading zeros freely, such as
 * {@code 5.0.00}. This value keeps the declared text for diagnostics and labels, and compares
 * the three groups numerically, so {@code 5.0.00} and {@code 5.00.0} order as equal. The parser
 * accepts only three non-empty digit groups and rejects every other shape.</p>
 *
 * <p>Version decisions therefore share one parser and one ordering rule across the admission
 * policy and the host adapter.</p>
 */
public final class CubismVersion implements Comparable<CubismVersion> {

    /** Text that separates the three version groups. */
    private static final String GROUP_SEPARATOR = ".";

    /** Character that separates the three version groups. */
    private static final char GROUP_SEPARATOR_CHAR = '.';

    /** Lowest ASCII decimal digit character. */
    private static final char ASCII_DIGIT_MIN = '0';

    /** Highest ASCII decimal digit character. */
    private static final char ASCII_DIGIT_MAX = '9';

    /** Number of digit groups an exact release declares. */
    private static final int GROUP_COUNT = 3;

    /** Index of the minor group inside the group list. */
    private static final int MINOR_GROUP_INDEX = 1;

    /** Numeric value reported when the major group does not fit an {@code int}. */
    private static final int UNREPRESENTABLE_MAJOR = -1;

    private final String raw;

    private final List<BigInteger> groups;

    private final String majorMinor;

    private CubismVersion(final String raw, final List<BigInteger> groups, final String majorMinor) {
        this.raw = raw;
        this.groups = groups;
        this.majorMinor = majorMinor;
    }

    /**
     * Parses an exact version.
     *
     * @param raw the declared version text
     * @return the parsed version
     * @throws IllegalArgumentException when the text is not three non-empty digit groups
     */
    public static CubismVersion parse(final String raw) {
        return tryParse(raw).orElseThrow(() -> new IllegalArgumentException("not an exact Cubism version: " + raw));
    }

    /**
     * Parses an exact version without throwing.
     *
     * @param raw the declared version text, possibly {@code null} or malformed
     * @return the parsed version, or empty when the text is not three digit groups
     */
    public static Optional<CubismVersion> tryParse(final String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        final String[] components = new String[GROUP_COUNT];
        int start = 0;
        for (int index = 0; index < GROUP_COUNT; index++) {
            final int dot = raw.indexOf(GROUP_SEPARATOR, start);
            if ((index == GROUP_COUNT - 1) != (dot < 0)) {
                return Optional.empty();
            }
            components[index] = dot < 0 ? raw.substring(start) : raw.substring(start, dot);
            start = dot + 1;
        }
        final BigInteger[] numbers = new BigInteger[GROUP_COUNT];
        for (int index = 0; index < GROUP_COUNT; index++) {
            if (!isDigitGroup(components[index])) {
                return Optional.empty();
            }
            try {
                numbers[index] = new BigInteger(components[index]);
            } catch (NumberFormatException notDecimalDigits) {
                return Optional.empty();
            }
        }
        return Optional.of(new CubismVersion(
                raw, List.of(numbers), components[0] + GROUP_SEPARATOR + components[MINOR_GROUP_INDEX]));
    }

    /**
     * Tests the exact version shape without allocating objects on the heap.
     *
     * @param raw the declared version text
     * @return {@code true} only for three non-empty ASCII digit groups
     */
    public static boolean isWellFormed(final String raw) {
        if (raw == null || raw.isEmpty()) {
            return false;
        }
        int groupCount = 1;
        int digitsInGroup = 0;
        for (int index = 0; index < raw.length(); index++) {
            final char ch = raw.charAt(index);
            if (ch == GROUP_SEPARATOR_CHAR) {
                if (digitsInGroup == 0 || groupCount == GROUP_COUNT) {
                    return false;
                }
                groupCount++;
                digitsInGroup = 0;
            } else if (ch >= ASCII_DIGIT_MIN && ch <= ASCII_DIGIT_MAX) {
                digitsInGroup++;
            } else {
                return false;
            }
        }
        return groupCount == GROUP_COUNT && digitsInGroup > 0;
    }

    private static boolean isDigitGroup(final String component) {
        if (component.isEmpty()) {
            return false;
        }
        for (int index = 0; index < component.length(); index++) {
            if (!Character.isDigit(component.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the version text exactly as declared.
     *
     * @return the declared text, such as {@code "5.0.00"}
     */
    public String raw() {
        return raw;
    }

    /**
     * Returns the major group as a number.
     *
     * @return the major group, or {@code -1} when it does not fit an {@code int}
     */
    public int major() {
        try {
            return groups.get(0).intValueExact();
        } catch (ArithmeticException overflow) {
            return UNREPRESENTABLE_MAJOR;
        }
    }

    /**
     * Returns the declared {@code major.minor} prefix.
     *
     * <p>The prefix keeps the declared digits, so a build that writes {@code 5.03.00} reports
     * {@code "5.03"} and never invents a label.</p>
     *
     * @return the {@code major.minor} text, such as {@code "5.3"}
     */
    public String majorMinor() {
        return majorMinor;
    }

    @Override
    public int compareTo(final CubismVersion other) {
        for (int index = 0; index < GROUP_COUNT; index++) {
            final int compared = groups.get(index).compareTo(other.groups.get(index));
            if (compared != 0) {
                return compared;
            }
        }
        return 0;
    }

    @Override
    public boolean equals(final Object other) {
        return other instanceof CubismVersion version && groups.equals(version.groups);
    }

    @Override
    public int hashCode() {
        return groups.hashCode();
    }

    @Override
    public String toString() {
        return raw;
    }
}
