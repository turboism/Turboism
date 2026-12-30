package dev.turboism.plugin.pasteinplace.model;

import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Pure per-row directional matching and native-default naming engine for Paste to Targets.
 *
 * <p>Matches each row independently across Left/Right, Up/Down, and Front/Back tokens in English,
 * Chinese, Japanese, and Korean. When no directional counterpart exists, derives Cubism-style
 * next-available copy names and IDs so dialog fields are never left blank.
 */
public final class TargetMatcher {

    /**
     * Addressable target Part or Deformer option shown in the dialog dropdown.
     *
     * @param targetId target object identifier
     * @param kind target object kind
     * @param name target display name
     * @param displayPath hierarchical display path
     */
    public record TargetOption(String targetId, EditObjectKind kind, String name, String displayPath) {
        /**
         * Validates target option fields.
         *
         * @param targetId target object identifier
         * @param kind target object kind
         * @param name target display name
         * @param displayPath hierarchical display path
         */
        public TargetOption {
            Objects.requireNonNull(targetId, "targetId");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(displayPath, "displayPath");
        }

        /**
         * Convenience constructor for a Part target option.
         *
         * @param partId target Part identifier
         * @param name target Part display name
         * @param displayPath hierarchical display path
         */
        public TargetOption(final String partId, final String name, final String displayPath) {
            this(partId, EditObjectKind.PART, name, displayPath);
        }

        /**
         * Returns the target identifier.
         *
         * @return target identifier
         */
        public String partId() {
            return targetId;
        }

        /**
         * Returns whether this target option represents a warp or rotation deformer.
         *
         * @return {@code true} if this option is a deformer
         */
        public boolean isDeformer() {
            return kind == EditObjectKind.WARP_DEFORMER || kind == EditObjectKind.ROTATION_DEFORMER;
        }

        @Override
        public String toString() {
            return displayPath;
        }
    }

    /**
     * Minimal prefix/suffix diff inferred between two strings.
     *
     * @param from differing substring in the source string
     * @param to replacement substring in the target string
     */
    public record StringDiff(String from, String to) {
        /**
         * Validates diff fields.
         *
         * @param from differing substring in the source string
         * @param to replacement substring in the target string
         */
        public StringDiff {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
        }

        /**
         * Infers the minimal differing middle slice between {@code source} and {@code target}.
         *
         * @param source original string
         * @param target edited string
         * @return inferred diff, or {@code null} when strings are equal or no non-empty source slice exists
         */
        public static StringDiff infer(final String source, final String target) {
            if (source == null || target == null || source.equals(target)) {
                return null;
            }
            final int minLength = Math.min(source.length(), target.length());
            int prefix = 0;
            while (prefix < minLength && source.charAt(prefix) == target.charAt(prefix)) {
                prefix++;
            }
            int suffix = 0;
            while (suffix < minLength - prefix
                    && source.charAt(source.length() - 1 - suffix) == target.charAt(target.length() - 1 - suffix)) {
                suffix++;
            }
            final String from = source.substring(prefix, source.length() - suffix);
            final String to = target.substring(prefix, target.length() - suffix);
            if (from.isEmpty()) {
                return null;
            }
            return new StringDiff(from, to);
        }

        /** Replaces occurrences of {@code from} with {@code to}, or returns {@code null}. */
        String apply(final String value) {
            if (value == null || from.isEmpty() || !value.contains(from)) {
                return null;
            }
            return value.replace(from, to);
        }
    }

    private static final int INITIAL_COPY_NUMBER = 2;
    private static final String COPY_NUMBER_SEPARATOR = "-";

    /** Bidirectional directional token pairs in priority order: Left/Right, Up/Down, Front/Back. */
    private static final List<String[]> DIRECTIONAL_PAIRS = List.of(
            // Left <-> Right (zh / ja / ko / en)
            new String[] {"左", "右"},
            new String[] {"ひだり", "みぎ"},
            new String[] {"ヒダリ", "ミギ"},
            new String[] {"왼쪽", "오른쪽"},
            new String[] {"왼", "오른"},
            new String[] {"좌", "우"},
            new String[] {"Left", "Right"},
            new String[] {"left", "right"},
            new String[] {"LEFT", "RIGHT"},
            new String[] {"_L", "_R"},
            new String[] {"L_", "R_"},
            new String[] {".L", ".R"},
            new String[] {"-L", "-R"},
            new String[] {" L", " R"},
            new String[] {"_l", "_r"},
            new String[] {".l", ".r"},
            new String[] {"-l", "-r"},
            // Up <-> Down / Top <-> Bottom (zh / ja / ko / en)
            new String[] {"上", "下"},
            new String[] {"うえ", "した"},
            new String[] {"ウエ", "シタ"},
            new String[] {"위", "아래"},
            new String[] {"상", "하"},
            new String[] {"Top", "Bottom"},
            new String[] {"top", "bottom"},
            new String[] {"TOP", "BOTTOM"},
            new String[] {"Upper", "Lower"},
            new String[] {"upper", "lower"},
            new String[] {"UPPER", "LOWER"},
            new String[] {"Up", "Down"},
            new String[] {"up", "down"},
            new String[] {"UP", "DOWN"},
            new String[] {"_U", "_D"},
            new String[] {"_T", "_B"},
            // Front <-> Back (zh / ja / ko / en)
            new String[] {"前", "后"},
            new String[] {"前", "後"},
            new String[] {"まえ", "うしろ"},
            new String[] {"マエ", "ウシロ"},
            new String[] {"앞", "뒤"},
            new String[] {"전", "후"},
            new String[] {"Front", "Back"},
            new String[] {"front", "back"},
            new String[] {"FRONT", "BACK"});

    private TargetMatcher() {}

    /**
     * Flips the highest-priority directional token in {@code text} to its opposite counterpart.
     *
     * <p>Checks Left/Right before Up/Down and Front/Back so compound labels such as "外套前 右"
     * flip to "外套前 左" rather than "外套后 右". Returns {@code text} unchanged when no token matches.
     *
     * @param text input label or identifier
     * @return counterpart label, or {@code text} unchanged if no directional token matched
     */
    public static String autoMatchCounterpart(final String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        for (final String[] pair : DIRECTIONAL_PAIRS) {
            final String first = pair[0];
            final String second = pair[1];
            final boolean hasFirst = text.contains(first);
            final boolean hasSecond = text.contains(second);
            if (hasFirst && !hasSecond) {
                return text.replace(first, second);
            }
            if (hasSecond && !hasFirst) {
                return text.replace(second, first);
            }
        }
        return text;
    }

    /**
     * Finds the counterpart target Part for {@code sourceParent} by per-row directional matching.
     *
     * <p>Falls back to {@code sourceParent} when no counterpart Part exists in {@code candidates}.
     *
     * @param sourceParent source parent option
     * @param candidates available candidate target options
     * @return matched counterpart option, or {@code sourceParent} if none matched
     */
    public static TargetOption matchParentAutomatically(
            final TargetOption sourceParent, final List<TargetOption> candidates) {
        Objects.requireNonNull(sourceParent, "sourceParent");
        Objects.requireNonNull(candidates, "candidates");
        final String expectedPath = autoMatchCounterpart(sourceParent.displayPath());
        if (!expectedPath.equals(sourceParent.displayPath())) {
            for (final TargetOption candidate : candidates) {
                if (expectedPath.equals(candidate.displayPath())) {
                    return candidate;
                }
            }
        }
        final String expectedName = autoMatchCounterpart(sourceParent.name());
        if (!expectedName.equals(sourceParent.name())) {
            for (final TargetOption candidate : candidates) {
                if (expectedName.equals(candidate.name())) {
                    return candidate;
                }
            }
        }
        return sourceParent;
    }

    /**
     * Computes the initial copy name for one row: directional counterpart if matched, otherwise a
     * Cubism-style numbered name (e.g. {@code sourceName2}). Reserves the returned name in
     * {@code reservedNames}.
     *
     * @param sourceName source object display name
     * @param reservedNames mutable set of already-reserved names
     * @return resolved initial copy name
     */
    public static String resolveInitialCopyName(final String sourceName, final Set<String> reservedNames) {
        Objects.requireNonNull(sourceName, "sourceName");
        Objects.requireNonNull(reservedNames, "reservedNames");
        final String matched = autoMatchCounterpart(sourceName);
        if (!matched.equals(sourceName)) {
            reservedNames.add(matched);
            return matched;
        }
        final String fallback = nextNumberedName(sourceName, reservedNames);
        reservedNames.add(fallback);
        return fallback;
    }

    /**
     * Computes the initial unique copy ID for one row: directional counterpart if matched and
     * unused, otherwise a Cubism-style next-available ID (e.g. {@code ArtMesh197} for
     * {@code ArtMesh196}). Reserves the returned ID in {@code reservedIds}.
     *
     * @param sourceId source object identifier
     * @param reservedIds mutable set of already-reserved identifiers
     * @return resolved initial unique copy identifier
     */
    public static String resolveInitialCopyId(final String sourceId, final Set<String> reservedIds) {
        Objects.requireNonNull(sourceId, "sourceId");
        Objects.requireNonNull(reservedIds, "reservedIds");
        final String matched = autoMatchCounterpart(sourceId);
        if (!matched.equals(sourceId) && !reservedIds.contains(matched)) {
            reservedIds.add(matched);
            return matched;
        }
        final String fallback = nextAvailableId(sourceId, reservedIds);
        reservedIds.add(fallback);
        return fallback;
    }

    /**
     * Infers a target Part for an untouched row from one user-edited parent change.
     *
     * <p>Returns empty when no clear string diff exists or no candidate matches.
     *
     * @param editedSourceParent original parent of the edited row
     * @param editedTargetParent user-selected target parent of the edited row
     * @param candidateSourceParent original parent of the untouched row
     * @param allCandidates available candidate target options
     * @return inferred target parent option, or empty if none matched
     */
    public static Optional<TargetOption> inferSimilarParent(
            final TargetOption editedSourceParent,
            final TargetOption editedTargetParent,
            final TargetOption candidateSourceParent,
            final List<TargetOption> allCandidates) {
        final StringDiff pathDiff =
                StringDiff.infer(editedSourceParent.displayPath(), editedTargetParent.displayPath());
        final StringDiff nameDiff = StringDiff.infer(editedSourceParent.name(), editedTargetParent.name());
        if (pathDiff == null && nameDiff == null) {
            return Optional.empty();
        }
        if (pathDiff != null) {
            final String expectedPath = pathDiff.apply(candidateSourceParent.displayPath());
            if (expectedPath != null) {
                for (final TargetOption option : allCandidates) {
                    if (expectedPath.equals(option.displayPath())) {
                        return Optional.of(option);
                    }
                }
            }
        }
        if (nameDiff != null) {
            final String expectedName = nameDiff.apply(candidateSourceParent.name());
            if (expectedName != null) {
                for (final TargetOption option : allCandidates) {
                    if (expectedName.equals(option.name())) {
                        return Optional.of(option);
                    }
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Builds ordered Part target options with readable hierarchy paths from {@code tree}.
     *
     * @param tree palette tree snapshot
     * @return ordered list of Part target options
     */
    public static List<TargetOption> buildTargetOptions(final PaletteTree tree) {
        final List<TargetOption> options = new ArrayList<>();
        for (final String id : tree.preorder()) {
            if (id.equals(tree.root().id())) {
                continue;
            }
            final Optional<PaletteTree.Node> node = tree.node(id);
            if (node.isEmpty() || node.get().kind() != EditObjectKind.PART) {
                continue;
            }
            options.add(new TargetOption(id, EditObjectKind.PART, node.get().name(), displayPath(tree, id)));
        }
        return List.copyOf(options);
    }

    /**
     * Builds ordered Warp and Rotation Deformer target options with deformer-tree paths.
     *
     * @param model active Cubism model
     * @return ordered list of deformer target options
     */
    public static List<TargetOption> buildDeformerOptions(final CubismModel model) {
        final Map<String, Deformer> byId = new LinkedHashMap<>();
        final Map<String, EditObjectKind> kindById = new LinkedHashMap<>();
        for (final Deformer deformer : model.warpDeformers().all()) {
            final String id = deformer.id().value();
            byId.put(id, deformer);
            kindById.put(id, EditObjectKind.WARP_DEFORMER);
        }
        for (final Deformer deformer : model.rotationDeformers().all()) {
            final String id = deformer.id().value();
            byId.put(id, deformer);
            kindById.put(id, EditObjectKind.ROTATION_DEFORMER);
        }
        final List<TargetOption> options = new ArrayList<>(byId.size());
        for (final Map.Entry<String, Deformer> entry : byId.entrySet()) {
            final String id = entry.getKey();
            final Deformer deformer = entry.getValue();
            options.add(new TargetOption(id, kindById.get(id), deformer.name(), deformerPath(byId, id)));
        }
        return List.copyOf(options);
    }

    private static String deformerPath(final Map<String, Deformer> byId, final String id) {
        final List<String> segments = new ArrayList<>();
        String current = id;
        int guard = 0;
        while (current != null && !current.isEmpty() && guard++ < 64) {
            final Deformer deformer = byId.get(current);
            if (deformer == null) {
                break;
            }
            segments.add(0, deformer.name());
            current = deformer.parentDeformerId().map(DeformerId::value).orElse(null);
        }
        return String.join(" / ", segments);
    }

    private static String nextNumberedName(final String baseName, final Set<String> reserved) {
        int suffix = INITIAL_COPY_NUMBER;
        while (reserved.contains(baseName + COPY_NUMBER_SEPARATOR + suffix)) {
            suffix++;
        }
        return baseName + COPY_NUMBER_SEPARATOR + suffix;
    }

    private static String nextAvailableId(final String sourceId, final Set<String> reserved) {
        int digitStart = sourceId.length();
        while (digitStart > 0 && Character.isDigit(sourceId.charAt(digitStart - 1))) {
            digitStart--;
        }
        if (digitStart < sourceId.length()) {
            final String prefix = sourceId.substring(0, digitStart);
            final String digits = sourceId.substring(digitStart);
            long value = parseTrailingNumber(digits);
            while (true) {
                value++;
                final String candidate = prefix + value;
                if (!reserved.contains(candidate)) {
                    return candidate;
                }
            }
        }
        int suffix = INITIAL_COPY_NUMBER;
        while (reserved.contains(sourceId + "_" + suffix)) {
            suffix++;
        }
        return sourceId + "_" + suffix;
    }

    private static long parseTrailingNumber(final String digits) {
        try {
            return Long.parseLong(digits);
        } catch (final NumberFormatException overflow) {
            return 0L;
        }
    }

    private static String displayPath(final PaletteTree tree, final String id) {
        final List<String> segments = new ArrayList<>();
        String current = id;
        while (current != null
                && !current.isEmpty()
                && !current.equals(tree.root().id())) {
            final Optional<PaletteTree.Node> node = tree.node(current);
            if (node.isEmpty()) {
                break;
            }
            segments.add(0, node.get().name());
            current = node.get().parentId();
        }
        return String.join(" / ", segments);
    }
}
