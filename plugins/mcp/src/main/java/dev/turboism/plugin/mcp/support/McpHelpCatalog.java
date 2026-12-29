package dev.turboism.plugin.mcp.support;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Immutable help catalog unifying MCP operations, capability scopes, bundled Markdown guide
 * sections, and bidirectional operation-to-guide cross-references.
 */
public final class McpHelpCatalog {

    /** Current schema version for serialized {@code help-catalog.json} snapshots. */
    public static final int SCHEMA_VERSION = 1;

    private static final int MAX_FIELD_DESCRIPTION_LENGTH = 200;
    private static final int MAX_SCHEMA_DEPTH = 3;
    private static final Pattern TOOL_REFERENCE_PATTERN =
            Pattern.compile("\\b(turboism\\.[a-z0-9_]+(?:\\.[a-z0-9_]+)+)\\b");
    private static final Pattern HEADING_PATTERN = Pattern.compile("^(#{2,3})\\s+(.+?)\\s*$");

    private final List<DomainEntry> domains;
    private final List<OperationEntry> operations;
    private final List<GuideEntry> guides;
    private final Map<String, OperationEntry> operationsByName;
    private final Map<String, OperationEntry> operationsByPortableName;
    private final Map<String, List<OperationEntry>> operationsByDomain;
    private final Map<String, GuideEntry> guidesById;
    private final Map<String, GuideEntry> guidesByUri;

    /**
     * Constructs an immutable {@code McpHelpCatalog} from pre-indexed entries.
     *
     * @param domains ordered domain summaries
     * @param operations ordered operation entries
     * @param guides ordered guide entries with section trees
     */
    public McpHelpCatalog(
            final List<DomainEntry> domains, final List<OperationEntry> operations, final List<GuideEntry> guides) {
        this.domains = List.copyOf(Objects.requireNonNull(domains, "domains"));
        this.operations = List.copyOf(Objects.requireNonNull(operations, "operations"));
        this.guides = List.copyOf(Objects.requireNonNull(guides, "guides"));

        final LinkedHashMap<String, OperationEntry> byName = new LinkedHashMap<>();
        final LinkedHashMap<String, OperationEntry> byPortable = new LinkedHashMap<>();
        final LinkedHashMap<String, ArrayList<OperationEntry>> byDomain = new LinkedHashMap<>();
        for (final OperationEntry op : this.operations) {
            byName.put(op.name(), op);
            byPortable.put(op.portableName(), op);
            byDomain.computeIfAbsent(op.domain(), ignored -> new ArrayList<>()).add(op);
        }
        this.operationsByName = Collections.unmodifiableMap(byName);
        this.operationsByPortableName = Collections.unmodifiableMap(byPortable);
        final LinkedHashMap<String, List<OperationEntry>> frozenByDomain = new LinkedHashMap<>();
        for (final Map.Entry<String, ArrayList<OperationEntry>> entry : byDomain.entrySet()) {
            frozenByDomain.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        this.operationsByDomain = Collections.unmodifiableMap(frozenByDomain);

        final LinkedHashMap<String, GuideEntry> byId = new LinkedHashMap<>();
        final LinkedHashMap<String, GuideEntry> byUri = new LinkedHashMap<>();
        for (final GuideEntry guide : this.guides) {
            byId.put(guide.id(), guide);
            byUri.put(guide.uri(), guide);
        }
        this.guidesById = Collections.unmodifiableMap(byId);
        this.guidesByUri = Collections.unmodifiableMap(byUri);
    }

    /**
     * Builds a complete help catalog with parsed guide section trees and bidirectional
     * cross-references from raw operation specs and bundled guide sources.
     *
     * @param rawOperations raw operation descriptors in canonical registration order
     * @param guideSources bundled Markdown guide sources in canonical order
     * @return the constructed help catalog
     */
    public static McpHelpCatalog build(
            final List<OperationSpec> rawOperations, final List<McpBundledGuides.GuideSource> guideSources) {
        Objects.requireNonNull(rawOperations, "rawOperations");
        Objects.requireNonNull(guideSources, "guideSources");

        final Set<String> knownTools = new LinkedHashSet<>();
        for (final OperationSpec spec : rawOperations) {
            knownTools.add(spec.name());
        }

        final LinkedHashMap<String, List<GuideRef>> guidesByOperation = new LinkedHashMap<>();
        final ArrayList<GuideEntry> builtGuides = new ArrayList<>(guideSources.size());
        for (final McpBundledGuides.GuideSource source : guideSources) {
            final String content = source.content() == null ? "" : source.content();
            final List<GuideSection> sections = parseSections(source.id(), source.title(), content, knownTools);
            final TreeSet<String> guideRelatedOps = new TreeSet<>();
            for (final GuideSection section : sections) {
                for (final String opName : section.relatedOperations()) {
                    guideRelatedOps.add(opName);
                    guidesByOperation
                            .computeIfAbsent(opName, ignored -> new ArrayList<>())
                            .add(new GuideRef(source.id(), source.title(), section.id(), section.heading()));
                }
            }
            final int lineCount = countLines(content);
            builtGuides.add(new GuideEntry(
                    source.id(),
                    source.uri(),
                    source.title(),
                    source.description(),
                    lineCount,
                    sections,
                    List.copyOf(guideRelatedOps)));
        }

        final ArrayList<OperationEntry> builtOps = new ArrayList<>(rawOperations.size());
        final LinkedHashMap<String, DomainAccumulator> domainAccumulators = new LinkedHashMap<>();
        for (final OperationSpec spec : rawOperations) {
            final List<GuideRef> refs = List.copyOf(guidesByOperation.getOrDefault(spec.name(), List.of()));
            final List<FieldSummary> inputFields = extractFieldSummaries(spec.inputSchema());
            final List<FieldSummary> outputFields = extractFieldSummaries(spec.outputSchema());
            final OperationEntry entry = new OperationEntry(
                    spec.name(),
                    spec.portableName(),
                    spec.domain(),
                    spec.op(),
                    spec.familyTool(),
                    spec.title(),
                    spec.description(),
                    spec.effect(),
                    spec.readOnly(),
                    List.copyOf(spec.scopes()),
                    inputFields,
                    outputFields,
                    spec.inputSchema() == null ? Map.of() : spec.inputSchema(),
                    spec.outputSchema(),
                    refs);
            builtOps.add(entry);
            domainAccumulators
                    .computeIfAbsent(spec.domain(), DomainAccumulator::new)
                    .record(entry);
        }

        final ArrayList<DomainEntry> builtDomains = new ArrayList<>(domainAccumulators.size());
        for (final DomainAccumulator acc : domainAccumulators.values()) {
            builtDomains.add(acc.finish());
        }
        return new McpHelpCatalog(builtDomains, builtOps, builtGuides);
    }

    /**
     * Returns all indexed domains in canonical order.
     *
     * @return immutable list of domain summaries
     */
    public List<DomainEntry> domains() {
        return domains;
    }

    /**
     * Returns all indexed operations in canonical order.
     *
     * @return immutable list of operations
     */
    public List<OperationEntry> operations() {
        return operations;
    }

    /**
     * Returns all indexed bundled guides in canonical order.
     *
     * @return immutable list of guides
     */
    public List<GuideEntry> guides() {
        return guides;
    }

    /**
     * Finds an operation by canonical or portable name.
     *
     * @param name canonical or portable operation name
     * @return matching operation entry, or {@code null} when unknown
     */
    public OperationEntry findOperation(final String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        final String trimmed = name.strip();
        final OperationEntry direct = operationsByName.get(trimmed);
        if (direct != null) {
            return direct;
        }
        return operationsByPortableName.get(trimmed);
    }

    /**
     * Returns all operations belonging to {@code domain}, or an empty list when absent.
     *
     * @param domain domain name
     * @return immutable list of operations in that domain
     */
    public List<OperationEntry> operationsInDomain(final String domain) {
        if (domain == null || domain.isBlank()) {
            return List.of();
        }
        final List<OperationEntry> exact = operationsByDomain.get(domain.strip());
        if (exact != null) {
            return exact;
        }
        final String lower = domain.strip().toLowerCase(Locale.ROOT);
        for (final Map.Entry<String, List<OperationEntry>> entry : operationsByDomain.entrySet()) {
            if (entry.getKey().toLowerCase(Locale.ROOT).equals(lower)) {
                return entry.getValue();
            }
        }
        return List.of();
    }

    /**
     * Finds a guide by ID, canonical URI, or case-insensitive title.
     *
     * @param idOrUri guide ID, URI, or title
     * @return matching guide entry, or {@code null} when unknown
     */
    public GuideEntry findGuide(final String idOrUri) {
        if (idOrUri == null || idOrUri.isBlank()) {
            return null;
        }
        final String trimmed = idOrUri.strip();
        final GuideEntry byId = guidesById.get(trimmed);
        if (byId != null) {
            return byId;
        }
        final GuideEntry byUri = guidesByUri.get(trimmed);
        if (byUri != null) {
            return byUri;
        }
        final String lower = trimmed.toLowerCase(Locale.ROOT);
        for (final GuideEntry guide : guides) {
            if (guide.id().toLowerCase(Locale.ROOT).equals(lower)
                    || guide.title().toLowerCase(Locale.ROOT).equals(lower)) {
                return guide;
            }
        }
        return null;
    }

    /**
     * Returns related guide references for a canonical operation name.
     *
     * @param canonicalName canonical operation name
     * @return immutable list of related guide section references
     */
    public List<GuideRef> relatedGuidesFor(final String canonicalName) {
        final OperationEntry entry = operationsByName.get(canonicalName);
        return entry == null ? List.of() : entry.relatedGuides();
    }

    /**
     * Extracts bounded key field summaries from a JSON schema map.
     *
     * @param schema JSON schema map (may be {@code null})
     * @return immutable list of field summaries
     */
    public static List<FieldSummary> extractFieldSummaries(final Map<String, Object> schema) {
        if (schema == null || schema.isEmpty()) {
            return List.of();
        }
        final ArrayList<FieldSummary> out = new ArrayList<>();
        collectFields(schema, "", 0, out);
        return List.copyOf(out);
    }

    private static void collectFields(
            final Map<?, ?> schema, final String prefix, final int depth, final List<FieldSummary> out) {
        if (depth >= MAX_SCHEMA_DEPTH) {
            return;
        }
        final Set<String> required = new LinkedHashSet<>();
        if (schema.get("required") instanceof List<?> reqList) {
            for (final Object item : reqList) {
                if (item instanceof String name) {
                    required.add(name);
                }
            }
        }
        if (!(schema.get("properties") instanceof Map<?, ?> properties)) {
            return;
        }
        final ArrayList<String> sortedKeys = new ArrayList<>(properties.size());
        for (final Object key : properties.keySet()) {
            if (key instanceof String propName) {
                sortedKeys.add(propName);
            }
        }
        java.util.Collections.sort(sortedKeys);
        for (final String propName : sortedKeys) {
            final Object propValue = properties.get(propName);
            final String fullName = prefix.isEmpty() ? propName : prefix + "." + propName;
            String type = "any";
            String description = "";
            Map<?, ?> nestedObject = null;
            if (propValue instanceof Map<?, ?> propSchema) {
                type = formatSchemaType(propSchema.get("type"));
                if (propSchema.get("description") instanceof String desc && !desc.isBlank()) {
                    final String clean = desc.strip();
                    description = clean.length() > MAX_FIELD_DESCRIPTION_LENGTH
                            ? clean.substring(0, MAX_FIELD_DESCRIPTION_LENGTH) + "..."
                            : clean;
                }
                if (propSchema.get("properties") instanceof Map<?, ?>) {
                    nestedObject = propSchema;
                } else if (propSchema.get("items") instanceof Map<?, ?> itemSchema
                        && itemSchema.get("properties") instanceof Map<?, ?>) {
                    nestedObject = itemSchema;
                }
            }
            out.add(new FieldSummary(fullName, type, required.contains(propName), description));
            if (nestedObject != null && depth + 1 < MAX_SCHEMA_DEPTH) {
                collectFields(nestedObject, fullName, depth + 1, out);
            }
        }
    }

    private static String formatSchemaType(final Object typeValue) {
        if (typeValue instanceof String text && !text.isBlank()) {
            return text;
        }
        if (typeValue instanceof List<?> types && !types.isEmpty()) {
            final ArrayList<String> parts = new ArrayList<>(types.size());
            for (final Object item : types) {
                if (item != null) {
                    parts.add(String.valueOf(item));
                }
            }
            return String.join("|", parts);
        }
        return "any";
    }

    private static List<GuideSection> parseSections(
            final String guideId, final String guideTitle, final String content, final Set<String> knownTools) {
        if (content.isEmpty()) {
            return List.of();
        }
        final String normalized = content.replace("\r\n", "\n").replace('\r', '\n');
        final String[] lines = normalized.split("\n", -1);
        final ArrayList<RawSection> rawSections = new ArrayList<>();
        boolean inCodeBlock = false;
        String currentParentH2 = "";
        int sectionStart = 0;
        String currentHeading = guideTitle;
        int currentLevel = 1;
        String currentParent = "";

        for (int i = 0; i < lines.length; i++) {
            final String line = lines[i];
            if (line.stripLeading().startsWith("```")) {
                inCodeBlock = !inCodeBlock;
                continue;
            }
            if (inCodeBlock) {
                continue;
            }
            final Matcher matcher = HEADING_PATTERN.matcher(line);
            if (!matcher.matches()) {
                continue;
            }
            if (i > sectionStart) {
                final String body = joinLines(lines, sectionStart, i - 1);
                if (!body.isBlank() || currentLevel > 1) {
                    rawSections.add(
                            new RawSection(currentHeading, currentLevel, currentParent, sectionStart + 1, i, body));
                }
            }
            final int level = matcher.group(1).length();
            final String heading = matcher.group(2).strip();
            if (level == 2) {
                currentParentH2 = heading;
                currentParent = "";
            } else {
                currentParent = currentParentH2;
            }
            currentHeading = heading;
            currentLevel = level;
            sectionStart = i;
        }
        if (sectionStart < lines.length) {
            final String body = joinLines(lines, sectionStart, lines.length - 1);
            if (!body.isBlank() || currentLevel > 1) {
                rawSections.add(new RawSection(
                        currentHeading, currentLevel, currentParent, sectionStart + 1, lines.length, body));
            }
        }

        final LinkedHashMap<String, Integer> slugCounts = new LinkedHashMap<>();
        final ArrayList<GuideSection> sections = new ArrayList<>(rawSections.size());
        for (final RawSection raw : rawSections) {
            final String baseSlug = raw.level() == 1 ? "overview" : slugify(raw.heading());
            final int seen = slugCounts.getOrDefault(baseSlug, 0);
            slugCounts.put(baseSlug, seen + 1);
            final String sectionId = seen == 0 ? baseSlug : baseSlug + "-" + (seen + 1);
            final List<String> relatedOps = extractRelatedOperations(raw.content(), knownTools);
            sections.add(new GuideSection(
                    sectionId,
                    raw.heading(),
                    raw.level(),
                    raw.parentHeading(),
                    raw.startLine(),
                    raw.endLine(),
                    raw.content(),
                    relatedOps));
        }
        return List.copyOf(sections);
    }

    private static List<String> extractRelatedOperations(final String text, final Set<String> knownTools) {
        if (text.isEmpty() || knownTools.isEmpty()) {
            return List.of();
        }
        final TreeSet<String> matched = new TreeSet<>();
        final Matcher matcher = TOOL_REFERENCE_PATTERN.matcher(text);
        while (matcher.find()) {
            final String candidate = matcher.group(1);
            if (knownTools.contains(candidate)) {
                matched.add(candidate);
            }
        }
        return List.copyOf(matched);
    }

    private static String joinLines(final String[] lines, final int fromInclusive, final int toInclusive) {
        final StringBuilder out = new StringBuilder();
        for (int i = fromInclusive; i <= toInclusive; i++) {
            if (i > fromInclusive) {
                out.append('\n');
            }
            out.append(lines[i]);
        }
        return out.toString();
    }

    private static int countLines(final String content) {
        if (content.isEmpty()) {
            return 0;
        }
        final String normalized = content.replace("\r\n", "\n").replace('\r', '\n');
        int count = 1;
        for (int i = 0; i < normalized.length(); i++) {
            if (normalized.charAt(i) == '\n') {
                count++;
            }
        }
        return count;
    }

    /**
     * Converts a heading string into a deterministic ASCII slug identifier.
     *
     * @param heading raw Markdown heading text
     * @return lowercase hyphenated slug
     */
    public static String slugify(final String heading) {
        final StringBuilder out = new StringBuilder(heading.length());
        boolean lastDash = false;
        for (int i = 0; i < heading.length(); i++) {
            final char c = Character.toLowerCase(heading.charAt(i));
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                out.append(c);
                lastDash = false;
            } else if (!lastDash && out.length() > 0) {
                out.append('-');
                lastDash = true;
            }
        }
        int end = out.length();
        while (end > 0 && out.charAt(end - 1) == '-') {
            end--;
        }
        return end == 0 ? "section" : out.substring(0, end);
    }

    private record RawSection(
            String heading, int level, String parentHeading, int startLine, int endLine, String content) {}

    private static final class DomainAccumulator {
        private final String domain;
        private int toolCount;
        private int readCount;
        private int writeCount;
        private final LinkedHashSet<String> scopes = new LinkedHashSet<>();

        private DomainAccumulator(final String domain) {
            this.domain = domain;
        }

        private void record(final OperationEntry op) {
            toolCount++;
            if (op.readOnly()) {
                readCount++;
            } else {
                writeCount++;
            }
            scopes.addAll(op.scopes());
        }

        private DomainEntry finish() {
            return new DomainEntry(domain, toolCount, readCount, writeCount, List.copyOf(scopes));
        }
    }

    /**
     * Raw input descriptor for an MCP operation used when building a catalog.
     *
     * @param name canonical tool name
     * @param portableName portable underscore alias
     * @param domain normalized domain prefix
     * @param op short operation name inside the domain family tool
     * @param familyTool canonical family tool name ({@code turboism.family.<domain>})
     * @param title human-readable operation title
     * @param description human-readable operation description
     * @param effect {@code McpOperationEffect} enum name
     * @param readOnly whether the operation is strictly read-only
     * @param scopes wire names of matching {@code McpCapabilityScope} presets
     * @param inputSchema JSON Schema map for tool input
     * @param outputSchema optional JSON Schema map for tool output
     */
    public record OperationSpec(
            String name,
            String portableName,
            String domain,
            String op,
            String familyTool,
            String title,
            String description,
            String effect,
            boolean readOnly,
            List<String> scopes,
            Map<String, Object> inputSchema,
            Map<String, Object> outputSchema) {}

    /**
     * Summary of a single tool domain in the catalog.
     *
     * @param domain normalized domain name
     * @param toolCount total operations in this domain
     * @param readCount read-only operations in this domain
     * @param writeCount mutating operations in this domain
     * @param scopes union of capability scopes covering operations in this domain
     */
    public record DomainEntry(String domain, int toolCount, int readCount, int writeCount, List<String> scopes) {}

    /**
     * Compact summary of a single input or output JSON Schema field.
     *
     * @param name dot-separated field path
     * @param type JSON Schema type string
     * @param required whether the field is required by its parent object
     * @param description bounded field description
     */
    public record FieldSummary(String name, String type, boolean required, String description) {}

    /**
     * Cross-reference from an operation to a specific bundled guide section.
     *
     * @param guideId short guide identifier
     * @param guideTitle guide display title
     * @param sectionId unique section slug within the guide
     * @param sectionHeading raw section heading text
     */
    public record GuideRef(String guideId, String guideTitle, String sectionId, String sectionHeading) {}

    /**
     * Full indexed metadata for a public MCP operation.
     *
     * @param name canonical tool name
     * @param portableName portable underscore alias
     * @param domain normalized domain prefix
     * @param op short operation name within domain family
     * @param familyTool family tool name ({@code turboism.family.<domain>})
     * @param title operation title
     * @param description operation description
     * @param effect {@code McpOperationEffect} enum name
     * @param readOnly whether the operation is strictly read-only
     * @param scopes capability scope wire names that include this operation
     * @param inputFields key input schema field summaries
     * @param outputFields key output schema field summaries
     * @param inputSchema full input JSON Schema
     * @param outputSchema optional full output JSON Schema
     * @param relatedGuides guide sections referencing this operation
     */
    public record OperationEntry(
            String name,
            String portableName,
            String domain,
            String op,
            String familyTool,
            String title,
            String description,
            String effect,
            boolean readOnly,
            List<String> scopes,
            List<FieldSummary> inputFields,
            List<FieldSummary> outputFields,
            Map<String, Object> inputSchema,
            Map<String, Object> outputSchema,
            List<GuideRef> relatedGuides) {}

    /**
     * Single section inside a bundled Markdown guide.
     *
     * @param id unique slug identifier within the guide
     * @param heading heading text (without leading {@code #} markers)
     * @param level Markdown heading level (1 for intro, 2 for {@code ##}, 3 for {@code ###})
     * @param parentHeading enclosing {@code ##} heading for level-3 sections, or empty string
     * @param startLine 1-based inclusive start line in the full guide Markdown
     * @param endLine 1-based inclusive end line of this section's own content
     * @param content Markdown content for this section
     * @param relatedOperations sorted canonical {@code turboism.*} operations mentioned in this section
     */
    public record GuideSection(
            String id,
            String heading,
            int level,
            String parentHeading,
            int startLine,
            int endLine,
            String content,
            List<String> relatedOperations) {}

    /**
     * Full indexed metadata and section tree for a bundled Markdown guide.
     *
     * @param id short guide identifier
     * @param uri canonical {@code turboism://guides/...} URI
     * @param title guide display title
     * @param description concise guide summary
     * @param lineCount total line count of the guide Markdown
     * @param sections ordered list of parsed sections
     * @param relatedOperations sorted canonical {@code turboism.*} operations referenced in this guide
     */
    public record GuideEntry(
            String id,
            String uri,
            String title,
            String description,
            int lineCount,
            List<GuideSection> sections,
            List<String> relatedOperations) {}
}
