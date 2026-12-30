package dev.turboism.plugin.parameterbatchtransfer.service;

import dev.turboism.plugin.parameterbatchtransfer.domain.BoundParameterSnapshot;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Matches left/right symmetrical Live2D parameter names and IDs across prefix, suffix,
 * delimiter, CJK-adjacent, and CamelCase boundaries.
 */
public final class ParameterSymmetryMatcher {

    /** Direction of a left/right symmetry swap. */
    public enum Direction {
        /** Transforms left-side markers to right-side markers. */
        LEFT_TO_RIGHT,
        /** Transforms right-side markers to left-side markers. */
        RIGHT_TO_LEFT
    }

    private record TokenPair(String left, String right, boolean singleLetter) {}

    private static final List<TokenPair> WORD_PAIRS = List.of(
            new TokenPair("Left", "Right", false),
            new TokenPair("LEFT", "RIGHT", false),
            new TokenPair("left", "right", false),
            new TokenPair("\u5DE6", "\u53F3", false));

    private static final List<TokenPair> LETTER_PAIRS =
            List.of(new TokenPair("L", "R", true), new TokenPair("l", "r", true));

    private ParameterSymmetryMatcher() {}

    static List<ParameterBatchTransferService.SimilarChange> findMirrorChanges(
            final ParameterBatchTransferService.Session session,
            final List<dev.turboism.sdk.cubism.id.ParameterId> currentTargets,
            final java.util.function.BiFunction<
                            BoundParameterSnapshot,
                            Set<dev.turboism.sdk.cubism.id.ParameterId>,
                            List<BoundParameterSnapshot>>
                    candidatesProvider) {
        final int rowCount = session.bound().size();
        if (currentTargets.size() != rowCount) {
            throw new IllegalArgumentException("currentTargets size must match bound rows");
        }
        final Set<dev.turboism.sdk.cubism.id.ParameterId> reserved = new java.util.HashSet<>();
        for (int index = 0; index < rowCount; index++) {
            final dev.turboism.sdk.cubism.id.ParameterId targetId = currentTargets.get(index);
            if (targetId != null && !targetId.equals(session.bound().get(index).parameterId())) {
                reserved.add(targetId);
            }
        }
        final List<ParameterBatchTransferService.SimilarChange> suggestions = new ArrayList<>();
        for (int index = 0; index < rowCount; index++) {
            final BoundParameterSnapshot source = session.bound().get(index);
            final dev.turboism.sdk.cubism.id.ParameterId current = currentTargets.get(index);
            if (current != null && !current.equals(source.parameterId())) {
                continue;
            }
            final List<BoundParameterSnapshot> available = candidatesProvider.apply(source, reserved);
            final BoundParameterSnapshot matched =
                    findUniqueMirrorCandidate(source, available, null).orElse(null);
            if (matched != null) {
                suggestions.add(new ParameterBatchTransferService.SimilarChange(index, source, matched));
                reserved.add(matched.parameterId());
            }
        }
        return List.copyOf(suggestions);
    }

    /**
     * Infers whether changing {@code source} to {@code target} represents a left/right symmetry swap.
     *
     * @param source the original bound parameter
     * @param target the chosen replacement parameter
     * @return the inferred direction, or empty when no symmetrical correspondence holds
     */
    public static Optional<Direction> inferDirection(
            final BoundParameterSnapshot source, final BoundParameterSnapshot target) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(target, "target");
        for (final Direction direction : Direction.values()) {
            if (matchesDirection(source, target, direction)) {
                return Optional.of(direction);
            }
        }
        return Optional.empty();
    }

    /**
     * Finds a unique compatible candidate matching {@code source} under the requested symmetry direction.
     * When {@code direction} is {@code null}, both directions are checked and a match is returned only
     * when exactly one candidate matches.
     *
     * @param source the source parameter
     * @param available the compatible unreserved candidate parameters
     * @param direction optional fixed symmetry direction
     * @return the unique symmetrical candidate, or empty when none or ambiguous
     */
    public static Optional<BoundParameterSnapshot> findUniqueMirrorCandidate(
            final BoundParameterSnapshot source,
            final List<BoundParameterSnapshot> available,
            final Direction direction) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(available, "available");
        if (available.isEmpty()) {
            return Optional.empty();
        }
        final List<Direction> directions =
                direction == null ? List.of(Direction.LEFT_TO_RIGHT, Direction.RIGHT_TO_LEFT) : List.of(direction);
        final Set<String> expectedNames = new LinkedHashSet<>();
        final Set<String> expectedIds = new LinkedHashSet<>();
        for (final Direction candidateDirection : directions) {
            flip(source.name(), candidateDirection).ifPresent(expectedNames::add);
            flip(source.parameterId().value(), candidateDirection).ifPresent(expectedIds::add);
        }
        if (expectedNames.isEmpty() && expectedIds.isEmpty()) {
            return Optional.empty();
        }

        final List<BoundParameterSnapshot> bothMatches = new ArrayList<>();
        final List<BoundParameterSnapshot> idMatches = new ArrayList<>();
        final List<BoundParameterSnapshot> nameMatches = new ArrayList<>();
        for (final BoundParameterSnapshot candidate : available) {
            final boolean nameMatch = expectedNames.contains(candidate.name());
            final boolean idMatch = expectedIds.contains(candidate.parameterId().value());
            if (nameMatch && idMatch) {
                bothMatches.add(candidate);
            } else if (idMatch) {
                idMatches.add(candidate);
            } else if (nameMatch) {
                nameMatches.add(candidate);
            }
        }
        if (bothMatches.size() == 1) {
            return Optional.of(bothMatches.get(0));
        }
        if (bothMatches.isEmpty() && idMatches.size() == 1) {
            return Optional.of(idMatches.get(0));
        }
        if (bothMatches.isEmpty() && idMatches.isEmpty() && nameMatches.size() == 1) {
            return Optional.of(nameMatches.get(0));
        }
        return Optional.empty();
    }

    /**
     * Flips boundary-valid symmetry tokens in {@code text} along {@code direction}.
     *
     * @param text the input parameter name or ID
     * @param direction the swap direction
     * @return the flipped string when at least one token changed, otherwise empty
     */
    public static Optional<String> flip(final String text, final Direction direction) {
        Objects.requireNonNull(direction, "direction");
        if (text == null || text.isEmpty()) {
            return Optional.empty();
        }
        final StringBuilder result = new StringBuilder(text.length());
        boolean changed = false;
        int index = 0;
        while (index < text.length()) {
            final Match wordMatch = matchAt(text, index, WORD_PAIRS, direction);
            if (wordMatch != null) {
                result.append(wordMatch.replacement());
                index += wordMatch.length();
                changed = true;
                continue;
            }
            final Match letterMatch = matchAt(text, index, LETTER_PAIRS, direction);
            if (letterMatch != null) {
                result.append(letterMatch.replacement());
                index += letterMatch.length();
                changed = true;
                continue;
            }
            result.append(text.charAt(index));
            index++;
        }
        if (!changed) {
            return Optional.empty();
        }
        final String output = result.toString();
        return output.equals(text) ? Optional.empty() : Optional.of(output);
    }

    private static boolean matchesDirection(
            final BoundParameterSnapshot source, final BoundParameterSnapshot target, final Direction direction) {
        final Optional<String> flippedName = flip(source.name(), direction);
        if (flippedName.isPresent() && flippedName.get().equals(target.name())) {
            return true;
        }
        final Optional<String> flippedId = flip(source.parameterId().value(), direction);
        return flippedId.isPresent()
                && flippedId.get().equals(target.parameterId().value());
    }

    private record Match(int length, String replacement) {}

    private static Match matchAt(
            final String text, final int index, final List<TokenPair> pairs, final Direction direction) {
        for (final TokenPair pair : pairs) {
            final String from = direction == Direction.LEFT_TO_RIGHT ? pair.left() : pair.right();
            final String to = direction == Direction.LEFT_TO_RIGHT ? pair.right() : pair.left();
            if (!text.regionMatches(index, from, 0, from.length())) {
                continue;
            }
            if (hasValidBoundaries(
                    text, index, from.length(), pair.singleLetter(), Character.isUpperCase(from.charAt(0)))) {
                return new Match(from.length(), to);
            }
        }
        return null;
    }

    private static boolean hasValidBoundaries(
            final String text, final int start, final int length, final boolean singleLetter, final boolean uppercase) {
        final int end = start + length;
        final boolean hasPrev = start > 0;
        final boolean hasNext = end < text.length();
        final char prev = hasPrev ? text.charAt(start - 1) : 0;
        final char next = hasNext ? text.charAt(end) : 0;

        if (!singleLetter) {
            if (!isAsciiLetter(text.charAt(start))) {
                return true;
            }
            if (hasPrev && isAsciiLetter(prev) && !(uppercase && isAsciiLower(prev))) {
                return false;
            }
            if (hasNext && isAsciiLower(next)) {
                return false;
            }
            if (hasNext && isAsciiUpper(next) && uppercase && !hasLowerAfter(text, end)) {
                return false;
            }
            return true;
        }

        if (!uppercase) {
            return (!hasPrev || isDelimiterOrNonAscii(prev)) && (!hasNext || isDelimiterOrNonAscii(next));
        }

        if (hasPrev && isAsciiUpper(prev)) {
            return false;
        }
        if (!hasNext) {
            return true;
        }
        if (isAsciiLower(next)) {
            return false;
        }
        if (isAsciiUpper(next)) {
            return (hasPrev && isAsciiLower(prev)) || hasLowerAfter(text, end);
        }
        return true;
    }

    private static boolean hasLowerAfter(final String text, final int index) {
        return index + 1 < text.length() && isAsciiLower(text.charAt(index + 1));
    }

    private static boolean isDelimiterOrNonAscii(final char value) {
        return !isAsciiLetter(value);
    }

    private static boolean isAsciiLetter(final char value) {
        return isAsciiUpper(value) || isAsciiLower(value);
    }

    private static boolean isAsciiUpper(final char value) {
        return value >= 'A' && value <= 'Z';
    }

    private static boolean isAsciiLower(final char value) {
        return value >= 'a' && value <= 'z';
    }
}
