package dev.turboism.mapping.verification.contract;

import dev.turboism.core.io.Sha256;
import dev.turboism.mapping.verification.contract.BytecodeContractTable.MethodContract;
import dev.turboism.mapping.verification.contract.BytecodeContractTable.MethodOverride;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Shared model predicates, access-flag bit mappings, and shape-digest helpers for
 * {@link BytecodeContractTable}.
 */
final class BytecodeContractModel {

    /** Prefix marking a host catalog alias or target-table reference. */
    private static final char REFERENCE_PREFIX = '@';

    /** JVMS §4.6 method access flag bits keyed by lowercase contract modifier name. */
    private static final Map<String, Integer> ACCESS_FLAG_BITS = Map.of(
            "public", 0x0001,
            "private", 0x0002,
            "protected", 0x0004,
            "static", 0x0008,
            "final", 0x0010,
            "synchronized", 0x0020,
            "bridge", 0x0040,
            "native", 0x0100,
            "abstract", 0x0400,
            "synthetic", 0x1000);

    private BytecodeContractModel() {}

    static boolean isSupportedAccessFlag(final String flagName) {
        return ACCESS_FLAG_BITS.containsKey(flagName);
    }

    static int accessFlagBit(final String flagName) {
        Objects.requireNonNull(flagName, "flagName");
        final Integer bit = ACCESS_FLAG_BITS.get(flagName);
        if (bit == null) {
            throw new IllegalArgumentException("unsupported JVM access flag: " + flagName);
        }
        return bit;
    }

    static int accessMask(final Set<String> flagNames) {
        Objects.requireNonNull(flagNames, "flagNames");
        int mask = 0;
        for (final String flag : flagNames) {
            mask |= accessFlagBit(flag);
        }
        return mask;
    }

    static boolean isValidShapeSha256(final String value) {
        return Sha256.isHex(value);
    }

    static String digestShape(final List<String> tokens) {
        Objects.requireNonNull(tokens, "tokens");
        final MessageDigest digest = Sha256.digest();
        final byte[] intBuf = new byte[4];
        updateIntBigEndian(digest, intBuf, tokens.size());
        for (final String token : tokens) {
            Objects.requireNonNull(token, "token");
            final byte[] utf8 = token.getBytes(StandardCharsets.UTF_8);
            updateIntBigEndian(digest, intBuf, utf8.length);
            digest.update(utf8);
        }
        return Sha256.hex(digest);
    }

    private static void updateIntBigEndian(final MessageDigest digest, final byte[] buf, final int value) {
        buf[0] = (byte) (value >>> 24);
        buf[1] = (byte) (value >>> 16);
        buf[2] = (byte) (value >>> 8);
        buf[3] = (byte) value;
        digest.update(buf, 0, 4);
    }

    static boolean isVacuous(final MethodContract method) {
        if (!isWildcardOrNull(method.owner())
                || !isWildcardOrNull(method.method())
                || !isWildcardOrNull(method.descriptor())
                || !method.hostSlots().isEmpty()
                || method.scratchSlots().budget() > 0
                || !method.scratchSlots().slotGroups().isEmpty()
                || method.hasExpectedShape()) {
            return false;
        }
        for (final MethodOverride override : method.overrides().values()) {
            if (!isWildcardOrNull(override.owner())
                    || !isWildcardOrNull(override.method())
                    || !isWildcardOrNull(override.descriptor())
                    || (override.hostSlots() != null && !override.hostSlots().isEmpty())
                    || (override.scratchSlots() != null
                            && (override.scratchSlots().budget() > 0
                                    || !override.scratchSlots().slotGroups().isEmpty()))
                    || (override.expectedShape() != null
                            && !override.expectedShape().isEmpty())
                    || override.expectedShapeSha256() != null) {
                return false;
            }
        }
        return true;
    }

    static boolean hasNoConcreteTargetSignature(final MethodContract method) {
        if (!isWildcardOrNull(method.owner())
                || !isWildcardOrNull(method.method())
                || !isWildcardOrNull(method.descriptor())) {
            return false;
        }
        for (final MethodOverride override : method.overrides().values()) {
            if (!isWildcardOrNull(override.owner())
                    || !isWildcardOrNull(override.method())
                    || !isWildcardOrNull(override.descriptor())) {
                return false;
            }
        }
        return true;
    }

    static boolean isReference(final String value) {
        return value != null && !value.isEmpty() && value.charAt(0) == REFERENCE_PREFIX;
    }

    static boolean isWildcardOrNull(final String value) {
        return value == null || BytecodeContractTable.WILDCARD.equals(value);
    }
}
