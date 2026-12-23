package dev.turboism.script.host;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parser and evaluator for PEP 440 version specifier sets used by {@code python.requiresPython}.
 *
 * <p>Supports comma-separated specifier clauses with standard PEP 440 operators ({@code ~=},
 * {@code ==}, {@code !=}, {@code <=}, {@code >=}, {@code <}, {@code >}, {@code ===}), wildcard
 * prefix matching ({@code ==3.11.*}, {@code !=3.10.*}), and pre-release/post-release/dev
 * interpreter version strings such as {@code 3.13.0a4} or {@code 3.14.0rc1}.</p>
 */
public final class PythonVersionSpec {

    private static final Pattern CLAUSE_PATTERN = Pattern.compile("^\\s*(===|~=|==|!=|<=|>=|<|>)\\s*([^\\s,;]+)\\s*$");

    private static final Pattern PEP440_VERSION_PATTERN = Pattern.compile(
            "^v?"
                    + "(?:(?<epoch>[0-9]+)!)?"
                    + "(?<release>[0-9]+(?:\\.[0-9]+)*)"
                    + "(?:[._-]?(?<preL>alpha|beta|preview|pre|rc|a|b|c)[._-]?(?<preN>[0-9]+)?)?"
                    + "(?:(?:-(?<postN1>[0-9]+))|(?:[._-]?(?<postL>post|rev|r)[._-]?(?<postN2>[0-9]+)?))?"
                    + "(?:[._-]?(?<devL>dev)[._-]?(?<devN>[0-9]+)?)?"
                    + "(?:\\+(?<local>[a-z0-9]+(?:[._-][a-z0-9]+)*))?"
                    + "$",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern WILDCARD_VERSION_PATTERN = Pattern.compile(
            "^v?(?:(?<epoch>[0-9]+)!)?" + "(?<release>[0-9]+(?:\\.[0-9]+)*)\\.\\*$", Pattern.CASE_INSENSITIVE);

    private final String rawSpec;
    private final List<Clause> clauses;

    private PythonVersionSpec(final String rawSpec, final List<Clause> clauses) {
        this.rawSpec = rawSpec;
        this.clauses = List.copyOf(clauses);
    }

    /**
     * Parses and validates a PEP 440 specifier set string such as {@code ">=3.10,<3.14"} or
     * {@code "~=3.11"}.
     *
     * @param specifier non-blank PEP 440 version specifier set
     * @return parsed specifier set
     * @throws IllegalArgumentException if {@code specifier} is null, blank, or malformed
     */
    public static PythonVersionSpec parse(final String specifier) {
        if (specifier == null || specifier.isBlank()) {
            throw new IllegalArgumentException("python.requiresPython must not be empty");
        }
        final String trimmed = specifier.trim();
        final String[] parts = trimmed.split(",", -1);
        final List<Clause> parsedClauses = new ArrayList<>(parts.length);
        for (String part : parts) {
            final String clauseText = part.trim();
            if (clauseText.isEmpty()) {
                throw new IllegalArgumentException("Invalid PEP 440 requiresPython specifier: " + specifier);
            }
            parsedClauses.add(parseClause(clauseText, specifier));
        }
        return new PythonVersionSpec(trimmed, parsedClauses);
    }

    /**
     * Parses a Python interpreter version string (such as {@code "3.12.7"}, {@code "3.13.0a4"},
     * or {@code "3.14.0a1+"}) into a comparable PEP 440 version.
     *
     * @param rawVersion interpreter version string reported by CPython
     * @return parsed PEP 440 version
     * @throws IllegalArgumentException if {@code rawVersion} cannot be parsed
     */
    public static Pep440Version parseInterpreterVersion(final String rawVersion) {
        if (rawVersion == null || rawVersion.isBlank()) {
            throw new IllegalArgumentException("Python interpreter version must not be empty");
        }
        String candidate = rawVersion.trim();
        // CPython built from a source checkout may report a trailing '+' (e.g. "3.14.0a1+").
        if (candidate.endsWith("+")) {
            candidate = candidate.substring(0, candidate.length() - 1);
        }
        return parseVersion(candidate);
    }

    /**
     * Returns {@code true} if the given CPython version string satisfies every clause in this
     * specifier set.
     *
     * @param rawVersion interpreter version string (e.g. from {@code sys.version.split()[0]})
     * @return {@code true} when all clauses match
     * @throws IllegalArgumentException if {@code rawVersion} is not a valid PEP 440 version
     */
    public boolean matches(final String rawVersion) {
        final Pep440Version candidate = parseInterpreterVersion(rawVersion);
        return matches(candidate, rawVersion.trim());
    }

    /**
     * Returns {@code true} if the parsed version satisfies every clause in this specifier set.
     *
     * @param candidate parsed PEP 440 interpreter version
     * @return {@code true} when all clauses match
     */
    public boolean matches(final Pep440Version candidate) {
        Objects.requireNonNull(candidate, "candidate");
        return matches(candidate, candidate.raw());
    }

    private boolean matches(final Pep440Version candidate, final String rawCandidate) {
        for (Clause clause : clauses) {
            if (!clause.matches(candidate, rawCandidate)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public String toString() {
        return rawSpec;
    }

    private static Clause parseClause(final String clauseText, final String fullSpec) {
        final Matcher matcher = CLAUSE_PATTERN.matcher(clauseText);
        if (!matcher.matches()) {
            throw new IllegalArgumentException(
                    "Invalid PEP 440 requiresPython clause '" + clauseText + "' in '" + fullSpec + "'");
        }
        final String opToken = matcher.group(1);
        final String versionToken = matcher.group(2);
        final Operator operator = Operator.fromToken(opToken);

        if (operator == Operator.ARBITRARY_EQ) {
            return new Clause(operator, null, null, versionToken);
        }

        if (versionToken.endsWith(".*")) {
            if (operator != Operator.EQ && operator != Operator.NEQ) {
                throw new IllegalArgumentException(
                        "Wildcard '.*' is only allowed with '==' or '!=' in requiresPython: " + fullSpec);
            }
            final Matcher wc = WILDCARD_VERSION_PATTERN.matcher(versionToken);
            if (!wc.matches()) {
                throw new IllegalArgumentException(
                        "Invalid wildcard version '" + versionToken + "' in requiresPython: " + fullSpec);
            }
            final int epoch = wc.group("epoch") != null ? parseNonNegativeInt(wc.group("epoch"), fullSpec) : 0;
            final int[] release = parseReleaseSegments(wc.group("release"), fullSpec);
            return new Clause(operator, null, new WildcardPrefix(epoch, release), versionToken);
        }

        final Pep440Version version = parseVersion(versionToken);
        if (operator == Operator.COMPATIBLE) {
            if (version.release().length < 2) {
                throw new IllegalArgumentException(
                        "Compatible release operator '~=' requires at least two release segments in requiresPython: "
                                + fullSpec);
            }
            if (version.local() != null) {
                throw new IllegalArgumentException(
                        "Local version label is not allowed with '~=' in requiresPython: " + fullSpec);
            }
        } else if ((operator == Operator.LT
                        || operator == Operator.LTE
                        || operator == Operator.GT
                        || operator == Operator.GTE)
                && version.local() != null) {
            throw new IllegalArgumentException("Local version label is not allowed with ordered comparison '"
                    + opToken
                    + "' in requiresPython: "
                    + fullSpec);
        }
        return new Clause(operator, version, null, versionToken);
    }

    static Pep440Version parseVersion(final String token) {
        final Matcher m = PEP440_VERSION_PATTERN.matcher(token);
        if (!m.matches()) {
            throw new IllegalArgumentException("Invalid PEP 440 version: " + token);
        }
        final int epoch = m.group("epoch") != null ? parseNonNegativeInt(m.group("epoch"), token) : 0;
        final int[] release = parseReleaseSegments(m.group("release"), token);

        final String preLabel = m.group("preL");
        final int preRank;
        final int preNumber;
        if (preLabel != null) {
            preRank = normalizePreRank(preLabel);
            preNumber = m.group("preN") != null ? parseNonNegativeInt(m.group("preN"), token) : 0;
        } else {
            preRank = -1;
            preNumber = 0;
        }

        final boolean hasPost;
        final int postNumber;
        if (m.group("postN1") != null) {
            hasPost = true;
            postNumber = parseNonNegativeInt(m.group("postN1"), token);
        } else if (m.group("postL") != null) {
            hasPost = true;
            postNumber = m.group("postN2") != null ? parseNonNegativeInt(m.group("postN2"), token) : 0;
        } else {
            hasPost = false;
            postNumber = 0;
        }

        final boolean hasDev = m.group("devL") != null;
        final int devNumber = hasDev && m.group("devN") != null ? parseNonNegativeInt(m.group("devN"), token) : 0;

        final String local = m.group("local") != null ? m.group("local").toLowerCase(Locale.ROOT) : null;
        return new Pep440Version(
                token, epoch, release, preRank, preNumber, hasPost, postNumber, hasDev, devNumber, local);
    }

    private static int normalizePreRank(final String label) {
        return switch (label.toLowerCase(Locale.ROOT)) {
            case "a", "alpha" -> 0;
            case "b", "beta" -> 1;
            case "c", "rc", "pre", "preview" -> 2;
            default -> throw new IllegalArgumentException("Unknown pre-release label: " + label);
        };
    }

    private static int[] parseReleaseSegments(final String raw, final String context) {
        final String[] parts = raw.split("\\.");
        final int[] segments = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            segments[i] = parseNonNegativeInt(parts[i], context);
        }
        return segments;
    }

    private static int parseNonNegativeInt(final String digits, final String context) {
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException overflow) {
            throw new IllegalArgumentException("Numeric version segment out of range in: " + context, overflow);
        }
    }

    private enum Operator {
        COMPATIBLE,
        EQ,
        NEQ,
        LTE,
        GTE,
        LT,
        GT,
        ARBITRARY_EQ;

        static Operator fromToken(final String token) {
            return switch (token) {
                case "~=" -> COMPATIBLE;
                case "==" -> EQ;
                case "!=" -> NEQ;
                case "<=" -> LTE;
                case ">=" -> GTE;
                case "<" -> LT;
                case ">" -> GT;
                case "===" -> ARBITRARY_EQ;
                default -> throw new IllegalArgumentException("Unknown PEP 440 operator: " + token);
            };
        }
    }

    private record WildcardPrefix(int epoch, int[] releasePrefix) {
        boolean matches(final Pep440Version candidate) {
            if (candidate.epoch() != epoch) {
                return false;
            }
            final int[] candRelease = candidate.release();
            for (int i = 0; i < releasePrefix.length; i++) {
                final int candSegment = i < candRelease.length ? candRelease[i] : 0;
                if (candSegment != releasePrefix[i]) {
                    return false;
                }
            }
            return true;
        }
    }

    private record Clause(Operator operator, Pep440Version version, WildcardPrefix wildcard, String rawTarget) {
        boolean matches(final Pep440Version candidate, final String rawCandidate) {
            return switch (operator) {
                case ARBITRARY_EQ -> rawCandidate.equals(rawTarget);
                case EQ -> wildcard != null ? wildcard.matches(candidate) : equalsVersion(candidate, version);
                case NEQ -> wildcard != null ? !wildcard.matches(candidate) : !equalsVersion(candidate, version);
                case LT -> candidate.comparePublicTo(version) < 0;
                case LTE -> candidate.comparePublicTo(version) <= 0;
                case GT -> candidate.comparePublicTo(version) > 0;
                case GTE -> candidate.comparePublicTo(version) >= 0;
                case COMPATIBLE -> matchesCompatible(candidate, version);
            };
        }

        private static boolean equalsVersion(final Pep440Version candidate, final Pep440Version target) {
            if (candidate.comparePublicTo(target) != 0) {
                return false;
            }
            if (target.local() != null) {
                return target.local().equals(candidate.local());
            }
            return true;
        }

        private static boolean matchesCompatible(final Pep440Version candidate, final Pep440Version target) {
            if (candidate.comparePublicTo(target) < 0) {
                return false;
            }
            final int[] targetRelease = target.release();
            final int[] prefix = Arrays.copyOf(targetRelease, targetRelease.length - 1);
            return new WildcardPrefix(target.epoch(), prefix).matches(candidate);
        }
    }

    /** Parsed PEP 440 version supporting canonical public-version ordering. */
    public static final class Pep440Version implements Comparable<Pep440Version> {

        private final String raw;
        private final int epoch;
        private final int[] release;
        private final int[] normalizedRelease;
        private final int preRank;
        private final int preNumber;
        private final boolean hasPost;
        private final int postNumber;
        private final boolean hasDev;
        private final int devNumber;
        private final String local;

        Pep440Version(
                final String raw,
                final int epoch,
                final int[] release,
                final int preRank,
                final int preNumber,
                final boolean hasPost,
                final int postNumber,
                final boolean hasDev,
                final int devNumber,
                final String local) {
            this.raw = raw;
            this.epoch = epoch;
            this.release = release.clone();
            this.normalizedRelease = stripTrailingZeros(release);
            this.preRank = preRank;
            this.preNumber = preNumber;
            this.hasPost = hasPost;
            this.postNumber = postNumber;
            this.hasDev = hasDev;
            this.devNumber = devNumber;
            this.local = local;
        }

        /**
         * Returns the raw version string as parsed.
         *
         * @return raw version token
         */
        public String raw() {
            return raw;
        }

        /**
         * Returns the PEP 440 version epoch (defaults to {@code 0}).
         *
         * @return non-negative epoch number
         */
        public int epoch() {
            return epoch;
        }

        /**
         * Returns a defensive copy of the numeric release segments.
         *
         * @return release segment array (for example, {@code [3, 12, 7]})
         */
        public int[] release() {
            return release.clone();
        }

        /**
         * Returns the normalized local version label, or {@code null} if absent.
         *
         * @return lowercase local version label, or {@code null}
         */
        public String local() {
            return local;
        }

        /**
         * Compares the public version components according to PEP 440 ordering (ignoring local
         * version labels).
         *
         * @param other version to compare against
         * @return negative, zero, or positive integer per {@link Comparable#compareTo}
         */
        public int comparePublicTo(final Pep440Version other) {
            int cmp = Integer.compare(this.epoch, other.epoch);
            if (cmp != 0) {
                return cmp;
            }
            cmp = Arrays.compare(this.normalizedRelease, other.normalizedRelease);
            if (cmp != 0) {
                return cmp;
            }
            // PEP 440 pre-release key:
            // Pure dev release (.devN without pre or post) sorts before all pre-releases (-1).
            // Pre-releases sort as a=0, b=1, rc=2.
            // Final and post releases sort after all pre-releases (3).
            cmp = Integer.compare(this.effectivePreRank(), other.effectivePreRank());
            if (cmp != 0) {
                return cmp;
            }
            cmp = Integer.compare(this.effectivePreNumber(), other.effectivePreNumber());
            if (cmp != 0) {
                return cmp;
            }
            cmp = Boolean.compare(this.hasPost, other.hasPost);
            if (cmp != 0) {
                return cmp;
            }
            if (this.hasPost) {
                cmp = Integer.compare(this.postNumber, other.postNumber);
                if (cmp != 0) {
                    return cmp;
                }
            }
            // Within the same release/pre/post phase, dev releases sort before non-dev releases.
            cmp = Boolean.compare(!this.hasDev, !other.hasDev);
            if (cmp != 0) {
                return cmp;
            }
            if (this.hasDev) {
                return Integer.compare(this.devNumber, other.devNumber);
            }
            return 0;
        }

        @Override
        public int compareTo(final Pep440Version other) {
            return comparePublicTo(other);
        }

        private int effectivePreRank() {
            if (hasDev && preRank < 0 && !hasPost) {
                return -1;
            }
            return preRank >= 0 ? preRank : 3;
        }

        private int effectivePreNumber() {
            return preRank >= 0 ? preNumber : 0;
        }

        private static int[] stripTrailingZeros(final int[] segments) {
            int len = segments.length;
            while (len > 1 && segments[len - 1] == 0) {
                len--;
            }
            return Arrays.copyOf(segments, len);
        }
    }
}
