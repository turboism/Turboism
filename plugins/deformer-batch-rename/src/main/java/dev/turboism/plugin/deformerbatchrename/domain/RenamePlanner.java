package dev.turboism.plugin.deformerbatchrename.domain;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelNamingIndex;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.rename.ObjectRename;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.ui.resource.CubismIcon;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Builds detached rename previews from one naming index.
 *
 * <p>Every proposed name depends on the same index, so both base-name modes and composable rule
 * pipelines are derived from one read. Switching modes or editing rules re-derives names from
 * memory instead of asking the host again, and a large model pays one traversal rather than one
 * per object and property.</p>
 */
public final class RenamePlanner {

    /** Target object families supported by the unified batch rename workbench. */
    public enum TargetKind {
        /** Model part. */
        PART,
        /** Warp or rotation deformer. */
        DEFORMER,
        /** ArtMesh object. */
        ART_MESH,
        /** Model parameter. */
        PARAMETER
    }

    /** Workbench operating mode. */
    public enum Mode {
        /** Existing deformer auto-derivation from descendant mesh names or containing Part names. */
        AUTO_DERIVE,
        /** Composable rule pipeline across Parts, Deformers, ArtMeshes, and Parameters. */
        RULE
    }

    /** Candidate scope filter. */
    public enum Scope {
        /** Include all objects in the model. */
        ALL,
        /** Include only currently selected objects. */
        SELECTED
    }

    /** Case conversion mode for rule-based renaming. */
    public enum CaseMode {
        /** Leave letter casing unchanged. */
        NONE,
        /** Convert to uppercase. */
        UPPER,
        /** Convert to lowercase. */
        LOWER,
        /** Convert to title case. */
        TITLE
    }

    /** Per-row validation state. */
    public enum ValidationError {
        /** Target name is valid. */
        NONE,
        /** Target name is empty or blank. */
        EMPTY_NAME,
        /** Target name exceeds maximum length. */
        TOO_LONG
    }

    /**
     * Snapshot of selected object IDs grouped by target kind.
     *
     * @param partIds selected part IDs
     * @param deformerIds selected deformer IDs
     * @param artMeshIds selected ArtMesh IDs
     * @param parameterIds selected parameter IDs
     */
    public record SelectionFilter(
            Set<String> partIds, Set<String> deformerIds, Set<String> artMeshIds, Set<String> parameterIds) {
        /**
         * Defensively copies all selected ID sets.
         *
         * @param partIds selected part IDs
         * @param deformerIds selected deformer IDs
         * @param artMeshIds selected ArtMesh IDs
         * @param parameterIds selected parameter IDs
         */
        public SelectionFilter {
            partIds = Set.copyOf(Objects.requireNonNull(partIds, "partIds"));
            deformerIds = Set.copyOf(Objects.requireNonNull(deformerIds, "deformerIds"));
            artMeshIds = Set.copyOf(Objects.requireNonNull(artMeshIds, "artMeshIds"));
            parameterIds = Set.copyOf(Objects.requireNonNull(parameterIds, "parameterIds"));
        }

        /**
         * Returns an empty selection filter.
         *
         * @return empty filter
         */
        public static SelectionFilter empty() {
            return new SelectionFilter(Set.of(), Set.of(), Set.of(), Set.of());
        }

        /**
         * Builds a selection filter from a host selection summary and naming index.
         *
         * @param summary host selection summary
         * @param index model naming index
         * @return resolved selection filter
         */
        public static SelectionFilter fromSummary(final SelectionSummary summary, final ModelNamingIndex index) {
            if (summary == null || index == null) return empty();
            final Set<String> allPartIds = new HashSet<>();
            for (ModelNamingIndex.PartEntry p : index.parts()) allPartIds.add(p.id().value());
            final Set<String> allDeformerIds = new HashSet<>();
            for (ModelNamingIndex.DeformerEntry d : index.deformers()) allDeformerIds.add(d.id().value());
            final Set<String> allArtMeshIds = new HashSet<>();
            for (ModelNamingIndex.ArtMeshEntry m : index.artMeshes()) allArtMeshIds.add(m.id().value());

            final Set<String> parts = new LinkedHashSet<>();
            final Set<String> deformers = new LinkedHashSet<>();
            final Set<String> artMeshes = new LinkedHashSet<>();
            final Set<String> parameters = new LinkedHashSet<>();

            for (DeformerId id : summary.selectedDeformerIds()) deformers.add(id.value());
            for (ArtMeshId id : summary.selectedArtMeshIds()) artMeshes.add(id.value());
            for (ParameterId id : summary.selectedParameterIds()) parameters.add(id.value());
            for (ModelObjectId id : summary.selectedModelObjectIds()) {
                final String raw = id.value();
                if (allPartIds.contains(raw)) parts.add(raw);
                else if (allDeformerIds.contains(raw)) deformers.add(raw);
                else if (allArtMeshIds.contains(raw)) artMeshes.add(raw);
            }
            return new SelectionFilter(parts, deformers, artMeshes, parameters);
        }

        /**
         * Returns whether no objects are selected.
         *
         * @return {@code true} when all sets are empty
         */
        public boolean isEmpty() {
            return partIds.isEmpty() && deformerIds.isEmpty() && artMeshIds.isEmpty() && parameterIds.isEmpty();
        }

        /**
         * Returns whether the given object is selected.
         *
         * @param kind object family
         * @param id object identifier
         * @return {@code true} if selected
         */
        public boolean contains(final TargetKind kind, final String id) {
            return switch (kind) {
                case PART -> partIds.contains(id);
                case DEFORMER -> deformerIds.contains(id);
                case ART_MESH -> artMeshIds.contains(id);
                case PARAMETER -> parameterIds.contains(id);
            };
        }
    }

    /**
     * Composable rule-based rename configuration.
     *
     * @param find search text or regex
     * @param replace replacement text
     * @param regex whether {@code find} is a regular expression
     * @param caseSensitive whether matching is case-sensitive
     * @param addPrefix prefix to prepend
     * @param addSuffix suffix to append
     * @param removePrefix prefix to strip if present
     * @param removeSuffix suffix to strip if present
     * @param trimStart code points to trim from the start
     * @param trimEnd code points to trim from the end
     * @param caseMode case conversion mode
     */
    public record RuleConfig(
            String find,
            String replace,
            boolean regex,
            boolean caseSensitive,
            String addPrefix,
            String addSuffix,
            String removePrefix,
            String removeSuffix,
            int trimStart,
            int trimEnd,
            CaseMode caseMode) {
        /**
         * Normalizes null fields and negative trim counts.
         *
         * @param find search text or regex
         * @param replace replacement text
         * @param regex whether {@code find} is a regular expression
         * @param caseSensitive whether matching is case-sensitive
         * @param addPrefix prefix to prepend
         * @param addSuffix suffix to append
         * @param removePrefix prefix to strip if present
         * @param removeSuffix suffix to strip if present
         * @param trimStart code points to trim from the start
         * @param trimEnd code points to trim from the end
         * @param caseMode case conversion mode
         */
        public RuleConfig {
            find = find == null ? "" : find;
            replace = replace == null ? "" : replace;
            addPrefix = addPrefix == null ? "" : addPrefix;
            addSuffix = addSuffix == null ? "" : addSuffix;
            removePrefix = removePrefix == null ? "" : removePrefix;
            removeSuffix = removeSuffix == null ? "" : removeSuffix;
            trimStart = Math.max(0, trimStart);
            trimEnd = Math.max(0, trimEnd);
            caseMode = caseMode == null ? CaseMode.NONE : caseMode;
        }

        /**
         * Returns a default no-op rule configuration.
         *
         * @return default rule configuration
         */
        public static RuleConfig defaults() {
            return new RuleConfig("", "", false, true, "", "", "", "", 0, 0, CaseMode.NONE);
        }
    }

    /**
     * One unified preview row across any supported object kind.
     *
     * @param kind object family
     * @param id object identifier
     * @param rotationDeformer whether a deformer is a rotation deformer
     * @param original current object name
     * @param target proposed object name
     * @param error validation error state
     */
    public record UnifiedRow(
            TargetKind kind,
            String id,
            boolean rotationDeformer,
            String original,
            String target,
            ValidationError error) {
        /**
         * Validates required fields and defaults null validation errors.
         *
         * @param kind object family
         * @param id object identifier
         * @param rotationDeformer whether a deformer is a rotation deformer
         * @param original current object name
         * @param target proposed object name
         * @param error validation error state
         */
        public UnifiedRow {
            kind = Objects.requireNonNull(kind, "kind");
            id = Objects.requireNonNull(id, "id");
            original = Objects.requireNonNull(original, "original");
            target = Objects.requireNonNull(target, "target");
            error = error == null ? ValidationError.NONE : error;
        }

        /** @return {@code true} when target differs from original */
        public boolean changed() {
            return !original.equals(target);
        }

        /** @return {@code true} when the proposed name has no validation error */
        public boolean valid() {
            return error == ValidationError.NONE;
        }

        /** @return composite key uniquely identifying this row */
        public String uniqueKey() {
            return kind.name() + ":" + id;
        }

        /** @return Cubism icon representing this row's object kind */
        public CubismIcon icon() {
            return switch (kind) {
                case PART -> CubismIcon.PART;
                case DEFORMER -> rotationDeformer ? CubismIcon.ROTATION_DEFORMER : CubismIcon.WARP_DEFORMER;
                case ART_MESH -> CubismIcon.ART_MESH;
                case PARAMETER -> CubismIcon.PARAMETER;
            };
        }

        /** @return localization key for this row's object type label */
        public String typeKey() {
            return switch (kind) {
                case PART -> "type.part";
                case DEFORMER -> rotationDeformer ? "type.rotation" : "type.warp";
                case ART_MESH -> "type.artMesh";
                case PARAMETER -> "type.parameter";
            };
        }

        /** @return SDK {@link ObjectRename} descriptor for this row */
        public ObjectRename toObjectRename() {
            return switch (kind) {
                case PART -> ObjectRename.part(id, original, target);
                case DEFORMER -> ObjectRename.deformer(new DeformerId(id), original, target);
                case ART_MESH -> ObjectRename.artMesh(new ArtMeshId(id), original, target);
                case PARAMETER -> ObjectRename.parameter(new ParameterId(id), original, target);
            };
        }
    }

    /**
     * Complete planner input for one preview computation.
     *
     * @param mode workbench operating mode
     * @param baseNameMode auto-derive base-name mode
     * @param kinds target object kinds
     * @param scope candidate scope filter
     * @param rule rule pipeline configuration
     * @param onlyChanged whether to show only changed or invalid rows
     */
    public record PlanRequest(
            Mode mode,
            BaseNameMode baseNameMode,
            Set<TargetKind> kinds,
            Scope scope,
            RuleConfig rule,
            boolean onlyChanged) {
        /**
         * Normalizes null fields to their defaults.
         *
         * @param mode workbench operating mode
         * @param baseNameMode auto-derive base-name mode
         * @param kinds target object kinds
         * @param scope candidate scope filter
         * @param rule rule pipeline configuration
         * @param onlyChanged whether to show only changed or invalid rows
         */
        public PlanRequest {
            mode = mode == null ? Mode.AUTO_DERIVE : mode;
            baseNameMode = baseNameMode == null ? BaseNameMode.MINIMAL_COMMON : baseNameMode;
            kinds = kinds == null || kinds.isEmpty() ? Set.of() : Set.copyOf(kinds);
            scope = scope == null ? Scope.ALL : scope;
            rule = rule == null ? RuleConfig.defaults() : rule;
        }

        /** @return default plan request */
        public static PlanRequest defaultRequest() {
            return new PlanRequest(
                    Mode.AUTO_DERIVE,
                    BaseNameMode.MINIMAL_COMMON,
                    EnumSet.allOf(TargetKind.class),
                    Scope.ALL,
                    RuleConfig.defaults(),
                    false);
        }
    }

    /**
     * Output of one unified preview computation.
     *
     * @param rows visible preview rows
     * @param matchedCount total matched objects
     * @param changedCount total objects with changed names
     * @param invalidCount total objects with invalid target names
     * @param regexError regex syntax or replacement error, if any
     */
    public record PlanResult(
            List<UnifiedRow> rows, int matchedCount, int changedCount, int invalidCount, Optional<String> regexError) {
        /**
         * Defensively copies rows and normalizes null regex errors.
         *
         * @param rows visible preview rows
         * @param matchedCount total matched objects
         * @param changedCount total objects with changed names
         * @param invalidCount total objects with invalid target names
         * @param regexError regex syntax or replacement error, if any
         */
        public PlanResult {
            rows = List.copyOf(Objects.requireNonNull(rows, "rows"));
            regexError = regexError == null ? Optional.empty() : regexError;
        }

        /** @return {@code true} if a regex error or invalid target name exists */
        public boolean hasError() {
            return regexError.isPresent() || invalidCount > 0;
        }
    }

    /**
     * One preview row: the deformer, its kind, its current name and the proposed name.
     *
     * @param id deformer identifier
     * @param rotation whether this is a rotation deformer
     * @param original current deformer name
     * @param target proposed deformer name
     */
    public record Row(DeformerId id, boolean rotation, String original, String target) {
        /** @return {@code true} when target differs from original */
        public boolean changed() {
            return !original.equals(target);
        }
    }

    /**
     * Both previews a dialog can show, derived from the same index.
     *
     * @param index source naming index
     * @param rowsByMode precomputed rows keyed by base-name mode
     */
    public record Preview(ModelNamingIndex index, Map<BaseNameMode, List<Row>> rowsByMode) {
        /**
         * Defensively copies the rows-by-mode map.
         *
         * @param index source naming index
         * @param rowsByMode precomputed rows keyed by base-name mode
         */
        public Preview {
            rowsByMode = Map.copyOf(rowsByMode);
        }

        /**
         * Returns the precomputed rows for the given base-name mode.
         *
         * @param mode base-name derivation mode
         * @return the rows for {@code mode}; never null
         */
        public List<Row> rows(final BaseNameMode mode) {
            return rowsByMode.getOrDefault(mode, List.of());
        }
    }

    private static final Pattern AXIS = Pattern.compile("^(.*?)[\\s_]*([XYZxyz])$");

    /** Which name the batch derives the new deformer name from. */
    public enum BaseNameMode {
        /** The minimal common prefix of the deformer's leaf meshes. */
        MINIMAL_COMMON,
        /** The name of the part that owns most of the deformer's leaf meshes. */
        PART_NAME
    }

    private RenamePlanner() {}

    /**
     * Derives both previews from one index.
     *
     * @param index the model naming index
     * @return the index and the rows of every mode
     */
    public static Preview preview(final ModelNamingIndex index) {
        final Map<BaseNameMode, List<Row>> rowsByMode = new LinkedHashMap<>();
        for (BaseNameMode mode : BaseNameMode.values()) rowsByMode.put(mode, rows(index, mode));
        return new Preview(index, rowsByMode);
    }

    /**
     * Derives one preview from an index the caller already holds.
     *
     * @param index the model naming index
     * @param mode the base-name mode
     * @return the preview rows, in index order
     */
    public static List<Row> rows(final ModelNamingIndex index, final BaseNameMode mode) {
        final Tree tree = new Tree(index);
        final List<Row> rows = new ArrayList<>(index.deformers().size());
        for (ModelNamingIndex.DeformerEntry deformer : index.deformers()) {
            final String base = mode == BaseNameMode.PART_NAME ? tree.partBaseName(deformer.id()) : "";
            final String resolved = base.isEmpty() ? tree.commonBaseName(deformer.id()) : base;
            final String suffix = parameterSuffix(deformer.parameterIds().stream()
                    .distinct()
                    .map(tree::parameterName)
                    .toList());
            final String target =
                    resolved.isEmpty() ? deformer.name() : resolved + (suffix.isEmpty() ? "" : " " + suffix);
            rows.add(new Row(deformer.id(), deformer.rotation(), deformer.name(), target));
        }
        return List.copyOf(rows);
    }

    /** Parent and child links over one index, resolved once per preview. */
    private static final class Tree {
        private final Map<DeformerId, List<DeformerId>> children = new HashMap<>();
        private final Map<DeformerId, List<ModelNamingIndex.ArtMeshEntry>> meshes = new HashMap<>();
        private final Map<PartId, String> partNames = new HashMap<>();
        private final Map<ParameterId, String> parameterNames = new HashMap<>();

        Tree(final ModelNamingIndex index) {
            for (ModelNamingIndex.PartEntry part : index.parts()) partNames.put(part.id(), part.name());
            for (ModelNamingIndex.ParameterEntry parameter : index.parameters()) {
                parameterNames.put(parameter.id(), parameter.name());
            }
            for (ModelNamingIndex.DeformerEntry deformer : index.deformers()) {
                deformer.parentDeformerId()
                        .ifPresent(parent -> children.computeIfAbsent(parent, ignored -> new ArrayList<>())
                                .add(deformer.id()));
            }
            for (ModelNamingIndex.ArtMeshEntry mesh : index.artMeshes()) {
                mesh.parentDeformerId()
                        .ifPresent(parent -> meshes.computeIfAbsent(parent, ignored -> new ArrayList<>())
                                .add(mesh));
            }
        }

        /**
         * Collects the mesh names below one deformer.
         *
         * <p>A childless deformer contributes its own meshes; a nested one contributes the leaves
         * of every child, so a deformer that spans several parts keeps a stable name.</p>
         */
        List<String> leafNames(final DeformerId id) {
            final List<String> names = new ArrayList<>();
            collectMeshes(id, new HashSet<>(), names);
            return names;
        }

        private void collectMeshes(final DeformerId id, final Set<DeformerId> visiting, final List<String> names) {
            if (!visiting.add(id)) throw new IllegalStateException("Cyclic deformer hierarchy");
            for (ModelNamingIndex.ArtMeshEntry mesh : meshes.getOrDefault(id, List.of())) names.add(mesh.name());
            for (DeformerId nested : children.getOrDefault(id, List.of())) collectMeshes(nested, visiting, names);
            visiting.remove(id);
        }

        /**
         * Collects the Parts that own the meshes below one deformer.
         *
         * <p>A childless deformer contributes its own mesh parts; a nested one contributes the
         * parts of every leaf below it.</p>
         */
        List<PartId> leafParts(final DeformerId id) {
            final List<PartId> parts = new ArrayList<>();
            collectParts(id, new HashSet<>(), parts);
            return parts;
        }

        private void collectParts(final DeformerId id, final Set<DeformerId> visiting, final List<PartId> parts) {
            if (!visiting.add(id)) throw new IllegalStateException("Cyclic deformer hierarchy");
            for (ModelNamingIndex.ArtMeshEntry mesh : meshes.getOrDefault(id, List.of())) {
                mesh.parentPartId().ifPresent(parts::add);
            }
            for (DeformerId nested : children.getOrDefault(id, List.of())) collectParts(nested, visiting, parts);
            visiting.remove(id);
        }

        String commonBaseName(final DeformerId id) {
            return baseName(leafNames(id));
        }

        /** @return the parameter name, or the identifier text when the index does not contain it */
        String parameterName(final ParameterId id) {
            return parameterNames.getOrDefault(id, id.value());
        }

        /**
         * Picks the part name that owns most of the leaf meshes.
         *
         * <p>Ties keep the first part seen, so one deformer always produces the same name for the
         * same model instead of depending on map ordering.</p>
         *
         * @return the chosen part name, or an empty string when no leaf carries a named part
         */
        String partBaseName(final DeformerId id) {
            final Map<PartId, Integer> counts = new LinkedHashMap<>();
            for (PartId part : leafParts(id)) {
                if (partNames.containsKey(part)) counts.merge(part, 1, Integer::sum);
            }
            PartId best = null;
            int bestCount = 0;
            for (Map.Entry<PartId, Integer> entry : counts.entrySet()) {
                if (entry.getValue() > bestCount) {
                    best = entry.getKey();
                    bestCount = entry.getValue();
                }
            }
            return best == null ? "" : partNames.getOrDefault(best, "").strip();
        }
    }

    /**
     * Derives the minimal common prefix across non-blank names, falling back to the shortest name.
     *
     * @param names candidate names
     * @return derived base name
     */
    public static String baseName(final List<String> names) {
        final List<String> clean = names.stream()
                .map(String::strip)
                .filter(name -> !name.isEmpty())
                .toList();
        if (clean.isEmpty()) return "";
        String prefix = clean.get(0);
        String shortest = prefix;
        for (String name : clean) {
            if (name.codePointCount(0, name.length()) < shortest.codePointCount(0, shortest.length())) shortest = name;
            int end = 0;
            while (end < prefix.length() && end < name.length() && prefix.charAt(end) == name.charAt(end)) end++;
            if (end > 0 && Character.isHighSurrogate(prefix.charAt(end - 1))) end--;
            prefix = prefix.substring(0, end);
        }
        return prefix.isBlank() ? shortest : prefix.strip();
    }

    /**
     * Compacts axis-suffixed parameter names into a combined suffix string.
     *
     * @param names parameter display names
     * @return compacted suffix string
     */
    public static String parameterSuffix(final List<String> names) {
        // Only names ending in a single axis are compacted; unrelated names remain intact.
        final Map<String, LinkedHashSet<String>> axes = new LinkedHashMap<>();
        final List<String> order = new ArrayList<>();
        for (String raw : new LinkedHashSet<>(names)) {
            final String name = raw.strip();
            final var matcher = AXIS.matcher(name);
            if (matcher.matches() && !matcher.group(1).isBlank()) {
                final String stem = matcher.group(1).strip();
                if (!axes.containsKey(stem)) {
                    axes.put(stem, new LinkedHashSet<>());
                    order.add("\u0000" + stem);
                }
                axes.get(stem).add(matcher.group(2).toUpperCase(Locale.ROOT));
            } else if (!name.isEmpty()) {
                order.add(name);
            }
        }
        return String.join(
                " ",
                order.stream()
                        .map(token -> {
                            if (!token.startsWith("\u0000")) return token;
                            final String stem = token.substring(1);
                            return stem + String.join("", axes.get(stem));
                        })
                        .toList());
    }

    /**
     * Checks whether the model naming index contains zero renameable objects.
     *
     * @param index model naming index
     * @return {@code true} when the model naming index contains zero renameable objects
     */
    public static boolean isEmptyIndex(final ModelNamingIndex index) {
        return index.parts().isEmpty()
                && index.deformers().isEmpty()
                && index.artMeshes().isEmpty()
                && index.parameters().isEmpty();
    }

    /**
     * Derives one unified multi-object preview from the given naming index and request.
     *
     * <p>In {@link Mode#AUTO_DERIVE}, deformer names are derived with the exact same algorithm as
     * {@link #rows(ModelNamingIndex, BaseNameMode)} and filtered by scope. In {@link Mode#RULE},
     * all selected object kinds are transformed through the composable rule pipeline.</p>
     *
     * @param index the model naming index snapshot
     * @param selection the captured selection filter (never null)
     * @param request the workbench plan request
     * @return the computed preview rows, counts, and any regex error
     */
    public static PlanResult plan(
            final ModelNamingIndex index, final SelectionFilter selection, final PlanRequest request) {
        Objects.requireNonNull(index, "index");
        final SelectionFilter filter = selection == null ? SelectionFilter.empty() : selection;
        final PlanRequest req = request == null ? PlanRequest.defaultRequest() : request;

        if (req.mode() == Mode.AUTO_DERIVE) {
            return planAutoDerive(index, filter, req);
        }
        return planRules(index, filter, req);
    }

    private static PlanResult planAutoDerive(
            final ModelNamingIndex index, final SelectionFilter filter, final PlanRequest req) {
        final List<Row> derived = rows(index, req.baseNameMode());
        final List<UnifiedRow> visible = new ArrayList<>(derived.size());
        int matched = 0;
        int changed = 0;
        int invalid = 0;
        for (Row row : derived) {
            if (req.scope() == Scope.SELECTED
                    && !filter.contains(TargetKind.DEFORMER, row.id().value())) {
                continue;
            }
            matched++;
            final ValidationError error = validateName(row.target());
            final UnifiedRow unified = new UnifiedRow(
                    TargetKind.DEFORMER, row.id().value(), row.rotation(), row.original(), row.target(), error);
            if (unified.changed()) changed++;
            if (!unified.valid()) invalid++;
            if (!req.onlyChanged() || unified.changed() || !unified.valid()) {
                visible.add(unified);
            }
        }
        return new PlanResult(visible, matched, changed, invalid, Optional.empty());
    }

    private static PlanResult planRules(
            final ModelNamingIndex index, final SelectionFilter filter, final PlanRequest req) {
        final RuleConfig rule = req.rule();
        final Pattern pattern;
        if (!rule.find().isEmpty()) {
            final int flags = (rule.caseSensitive() ? 0 : (Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE))
                    | (rule.regex() ? 0 : Pattern.LITERAL);
            try {
                pattern = Pattern.compile(rule.find(), flags);
            } catch (PatternSyntaxException syntax) {
                return new PlanResult(List.of(), 0, 0, 0, Optional.of(syntax.getDescription()));
            }
        } else {
            pattern = null;
        }

        final List<UnifiedRow> visible = new ArrayList<>();
        int matched = 0;
        int changed = 0;
        int invalid = 0;

        try {
            if (req.kinds().contains(TargetKind.PART)) {
                for (ModelNamingIndex.PartEntry part : index.parts()) {
                    if (req.scope() == Scope.SELECTED
                            && !filter.contains(TargetKind.PART, part.id().value())) {
                        continue;
                    }
                    matched++;
                    final String target = applyRule(part.name(), pattern, rule);
                    final ValidationError error = validateName(target);
                    final UnifiedRow row =
                            new UnifiedRow(TargetKind.PART, part.id().value(), false, part.name(), target, error);
                    if (row.changed()) changed++;
                    if (!row.valid()) invalid++;
                    if (!req.onlyChanged() || row.changed() || !row.valid()) visible.add(row);
                }
            }
            if (req.kinds().contains(TargetKind.DEFORMER)) {
                for (ModelNamingIndex.DeformerEntry deformer : index.deformers()) {
                    if (req.scope() == Scope.SELECTED
                            && !filter.contains(
                                    TargetKind.DEFORMER, deformer.id().value())) {
                        continue;
                    }
                    matched++;
                    final String target = applyRule(deformer.name(), pattern, rule);
                    final ValidationError error = validateName(target);
                    final UnifiedRow row = new UnifiedRow(
                            TargetKind.DEFORMER,
                            deformer.id().value(),
                            deformer.rotation(),
                            deformer.name(),
                            target,
                            error);
                    if (row.changed()) changed++;
                    if (!row.valid()) invalid++;
                    if (!req.onlyChanged() || row.changed() || !row.valid()) visible.add(row);
                }
            }
            if (req.kinds().contains(TargetKind.ART_MESH)) {
                for (ModelNamingIndex.ArtMeshEntry mesh : index.artMeshes()) {
                    if (req.scope() == Scope.SELECTED
                            && !filter.contains(TargetKind.ART_MESH, mesh.id().value())) {
                        continue;
                    }
                    matched++;
                    final String target = applyRule(mesh.name(), pattern, rule);
                    final ValidationError error = validateName(target);
                    final UnifiedRow row =
                            new UnifiedRow(TargetKind.ART_MESH, mesh.id().value(), false, mesh.name(), target, error);
                    if (row.changed()) changed++;
                    if (!row.valid()) invalid++;
                    if (!req.onlyChanged() || row.changed() || !row.valid()) visible.add(row);
                }
            }
            if (req.kinds().contains(TargetKind.PARAMETER)) {
                for (ModelNamingIndex.ParameterEntry param : index.parameters()) {
                    if (req.scope() == Scope.SELECTED
                            && !filter.contains(TargetKind.PARAMETER, param.id().value())) {
                        continue;
                    }
                    matched++;
                    final String target = applyRule(param.name(), pattern, rule);
                    final ValidationError error = validateName(target);
                    final UnifiedRow row = new UnifiedRow(
                            TargetKind.PARAMETER, param.id().value(), false, param.name(), target, error);
                    if (row.changed()) changed++;
                    if (!row.valid()) invalid++;
                    if (!req.onlyChanged() || row.changed() || !row.valid()) visible.add(row);
                }
            }
        } catch (IllegalArgumentException | IndexOutOfBoundsException invalidReplacement) {
            final String detail = invalidReplacement.getMessage();
            return new PlanResult(
                    List.of(),
                    0,
                    0,
                    0,
                    Optional.of(detail != null && !detail.isBlank() ? detail : "Invalid replacement"));
        }

        return new PlanResult(visible, matched, changed, invalid, Optional.empty());
    }

    /**
     * Applies the configured rename rule pipeline to {@code original}.
     *
     * @param original original object name
     * @param compiledFind compiled find pattern, or {@code null}
     * @param rule rule pipeline configuration
     * @return transformed name
     */
    public static String applyRule(final String original, final Pattern compiledFind, final RuleConfig rule) {
        String current = original;
        // 1. Find & replace
        if (compiledFind != null) {
            final String replacement = rule.regex() ? rule.replace() : Matcher.quoteReplacement(rule.replace());
            current = compiledFind.matcher(current).replaceAll(replacement);
        }
        // 2. Remove prefix
        if (!rule.removePrefix().isEmpty() && current.startsWith(rule.removePrefix())) {
            current = current.substring(rule.removePrefix().length());
        }
        // 3. Remove suffix
        if (!rule.removeSuffix().isEmpty() && current.endsWith(rule.removeSuffix())) {
            current =
                    current.substring(0, current.length() - rule.removeSuffix().length());
        }
        // 4. Trim start / end code points
        if (rule.trimStart() > 0 || rule.trimEnd() > 0) {
            current = trimCodePoints(current, rule.trimStart(), rule.trimEnd());
        }
        // 5. Add prefix / suffix
        if (!rule.addPrefix().isEmpty()) {
            current = rule.addPrefix() + current;
        }
        if (!rule.addSuffix().isEmpty()) {
            current = current + rule.addSuffix();
        }
        // 6. Case transform
        current = applyCase(current, rule.caseMode());
        return current;
    }

    /**
     * Trims the specified number of Unicode code points from the start and end of {@code value}.
     *
     * @param value input string
     * @param trimStart code points to remove from the start
     * @param trimEnd code points to remove from the end
     * @return trimmed string
     */
    public static String trimCodePoints(final String value, final int trimStart, final int trimEnd) {
        final int total = value.codePointCount(0, value.length());
        final int startCp = Math.min(Math.max(0, trimStart), total);
        final int endCp = Math.max(startCp, total - Math.max(0, trimEnd));
        if (startCp == 0 && endCp == total) return value;
        if (startCp >= endCp) return "";
        final int startIdx = value.offsetByCodePoints(0, startCp);
        final int endIdx = value.offsetByCodePoints(0, endCp);
        return value.substring(startIdx, endIdx);
    }

    /**
     * Applies the requested case conversion to {@code value}.
     *
     * @param value input string
     * @param mode case conversion mode
     * @return converted string
     */
    public static String applyCase(final String value, final CaseMode mode) {
        return switch (mode) {
            case NONE -> value;
            case UPPER -> value.toUpperCase(Locale.ROOT);
            case LOWER -> value.toLowerCase(Locale.ROOT);
            case TITLE -> toTitleCase(value);
        };
    }

    private static String toTitleCase(final String value) {
        if (value.isEmpty()) return value;
        final StringBuilder out = new StringBuilder(value.length());
        boolean nextUpper = true;
        for (int i = 0; i < value.length(); ) {
            final int cp = value.codePointAt(i);
            final int charCount = Character.charCount(cp);
            if (Character.isLetterOrDigit(cp)) {
                if (nextUpper) {
                    out.appendCodePoint(Character.toTitleCase(cp));
                    nextUpper = false;
                } else {
                    out.appendCodePoint(Character.toLowerCase(cp));
                }
            } else {
                out.appendCodePoint(cp);
                nextUpper = true;
            }
            i += charCount;
        }
        return out.toString();
    }

    private static ValidationError validateName(final String name) {
        if (name == null || name.isBlank()) {
            return ValidationError.EMPTY_NAME;
        }
        if (name.length() > ObjectRename.MAX_NAME_LENGTH) {
            return ValidationError.TOO_LONG;
        }
        return ValidationError.NONE;
    }
}
