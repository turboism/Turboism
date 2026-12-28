package dev.turboism.automesh;

import dev.turboism.core.io.DurableFile;
import dev.turboism.core.io.WriteOptions;
import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmPreset;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Native-style XML persistence for the Auto Mesh preset list and the last-used selection.
 *
 * <p>A user who renames, saves or deletes a preset expects that decision to survive an Editor
 * restart, so the customized list lives next to the runtime state directory instead of the
 * session. The file follows the Editor's serialized preset format: XML 1.0 with typed scalar
 * elements ({@code <i>}, {@code <d>}, {@code <b>}, {@code <s>}) and {@code xs.n} member names.
 * Every write is atomic, because a half-written preset file would lose the whole list.</p>
 *
 * <p>The store is advisory state and therefore fails open: a missing file means "no customization
 * yet", and a symlinked, oversized or corrupt file yields an empty snapshot plus one diagnostic
 * line. No persistence problem may stop the Editor from opening its Auto Mesh dialog.</p>
 */
public final class AutoMeshPresetStore {

    /** Largest store the runtime reads; a bigger file counts as corrupt. */
    public static final long MAX_BYTES = 1024L * 1024L;

    private static final String STORE_LABEL = "auto mesh preset store";
    private static final String LEGACY_STORE_LABEL = "legacy auto mesh preset store";
    private static final String VERSION_KEY = "version";
    private static final String ALGORITHM_PREFIX = "algorithm.";
    private static final String CUSTOMIZED_SUFFIX = ".customized";
    private static final String SELECTED_PRESET_SUFFIX = ".selectedPreset";
    private static final String PRESET_SEGMENT = ".preset.";
    private static final String PRESET_NAME_SUFFIX = ".name";
    private static final String VALUE_SEGMENT = ".value.";
    private static final String INTEGER_TAG = "i";
    private static final String DECIMAL_TAG = "d";
    private static final String BOOLEAN_TAG = "b";
    private static final String TEXT_TAG = "s";
    private static final String TRUE_TEXT = "true";
    private static final String FALSE_TEXT = "false";

    /** {@code null} for the in-memory store, which never touches a file. */
    private final Path file;

    /** Optional previous properties file migrated on the first read when {@link #file} is absent. */
    private final Path legacyFile;

    private final Consumer<String> diagnostics;

    /** Typed metadata remembered from the last read or write for ids without live schema hints. */
    private final Map<String, Map<String, ValueSchema>> knownValueSchemas = new HashMap<>();

    /** True after a legacy properties file was read and a schema-typed rewrite is still due. */
    private boolean legacyMigrationPending;

    /**
     * Native-style scalar types stored in the XML document.
     *
     * <p>Each type owns one element tag and validates its text before a value enters the store,
     * so a malformed typed entry is refused instead of silently becoming text.</p>
     */
    public enum ValueType {
        /** Integer. */
        INTEGER(INTEGER_TAG) {
            @Override
            String decode(final String text) {
                final String trimmed = text.trim();
                Long.parseLong(trimmed);
                return trimmed;
            }
        },
        /** Decimal. */
        DECIMAL(DECIMAL_TAG) {
            @Override
            String decode(final String text) {
                final String trimmed = text.trim();
                new BigDecimal(trimmed);
                return trimmed;
            }
        },
        /** Boolean. */
        BOOLEAN(BOOLEAN_TAG) {
            @Override
            String decode(final String text) {
                final String trimmed = text.trim();
                if (!TRUE_TEXT.equals(trimmed) && !FALSE_TEXT.equals(trimmed)) {
                    throw new IllegalArgumentException("boolean value must be true or false");
                }
                return trimmed;
            }
        },
        /** Text. */
        TEXT(TEXT_TAG) {
            @Override
            String decode(final String text) {
                return text;
            }
        };

        private final String tag;

        ValueType(final String tag) {
            this.tag = tag;
        }

        /** @return the XML element tag that names this scalar type */
        public String tag() {
            return tag;
        }

        /**
         * Validates one stored text against this type.
         *
         * @param value the text to validate
         * @throws IllegalArgumentException when the text does not match this type
         */
        public void validate(final String value) {
            decode(Objects.requireNonNull(value, "value"));
        }

        abstract String decode(String text);

        /**
         * Resolves a scalar type from its XML element tag.
         *
         * @param tag the element tag to resolve
         * @return the matching scalar type
         * @throws IllegalArgumentException when the tag is not a native scalar type
         */
        public static ValueType fromTag(final String tag) {
            for (final ValueType type : values()) {
                if (type.tag.equals(tag)) {
                    return type;
                }
            }
            throw new IllegalArgumentException("unsupported typed value element: " + tag);
        }

        /**
         * Infers a scalar type from canonical text when no schema hint is available.
         *
         * <p>This fallback applies to legacy migration and direct store callers. Runtime selection
         * persists with descriptor-derived types instead, so a decimal parameter whose canonical
         * text is an integer still writes as {@code <d>}.</p>
         *
         * @param value the text to classify
         * @return the most specific scalar type matching the text
         */
        public static ValueType infer(final String value) {
            final String trimmed = value.trim();
            if (TRUE_TEXT.equals(trimmed) || FALSE_TEXT.equals(trimmed)) {
                return BOOLEAN;
            }
            if (!trimmed.isEmpty()) {
                try {
                    Long.parseLong(trimmed);
                    return INTEGER;
                } catch (NumberFormatException ignored) {
                    // Continue with decimal classification.
                }
                try {
                    new BigDecimal(trimmed);
                    return DECIMAL;
                } catch (NumberFormatException ignored) {
                    // Fall through to text.
                }
            }
            return TEXT;
        }
    }

    /**
     * Recursive schema of one persisted parameter value.
     *
     * <p>Scalar schemas select the native scalar tag. Object, array and map schemas drive nested
     * {@code linked_map} and {@code array_list} XML and keep integral-valued decimals and boolean
     * strings typed according to their descriptors.</p>
     */
    public sealed interface ValueSchema
            permits ValueSchema.ScalarValue,
                    ValueSchema.ObjectValue,
                    ValueSchema.ArrayValue,
                    ValueSchema.MapValue,
                    ValueSchema.InferredValue {

        /**
         * Scalar schema backed by one native scalar tag.
         *
         * @param type the type
         */
        record ScalarValue(ValueType type) implements ValueSchema {
            /**
             * Creates a new {@code ScalarValue} instance.
             *
             * @param type the type
             */
            public ScalarValue {
                Objects.requireNonNull(type, "type");
            }
        }

        /**
         * Object schema keyed by field id in declaration order.
         *
         * @param fields the fields
         */
        record ObjectValue(Map<String, ValueSchema> fields) implements ValueSchema {
            /**
             * Creates a new {@code ObjectValue} instance.
             *
             * @param fields the fields
             */
            public ObjectValue {
                Objects.requireNonNull(fields, "fields");
                fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
            }
        }

        /**
         * Homogeneous array schema with one element schema.
         *
         * @param element the element
         */
        record ArrayValue(ValueSchema element) implements ValueSchema {
            /**
             * Creates a new {@code ArrayValue} instance.
             *
             * @param element the element
             */
            public ArrayValue {
                Objects.requireNonNull(element, "element");
            }
        }

        /**
         * Homogeneous string-keyed map schema with one value schema.
         *
         * @param value the value
         */
        record MapValue(ValueSchema value) implements ValueSchema {
            /**
             * Creates a new {@code MapValue} instance.
             *
             * @param value the value
             */
            public MapValue {
                Objects.requireNonNull(value, "value");
            }
        }

        /** Fallback schema used when no descriptor hint is available. */
        enum InferredValue implements ValueSchema {
            /** Instance. */
            INSTANCE
        }
    }

    /**
     * Creates the store backed by one XML file.
     *
     * @param file the XML file that carries the preset list; {@code null} keeps everything in memory
     * @param diagnostics sink for every refused read or write; it must not throw
     */
    public AutoMeshPresetStore(final Path file, final Consumer<String> diagnostics) {
        this(file, null, diagnostics);
    }

    /**
     * Creates the store backed by one XML file with an optional legacy properties migration path.
     *
     * @param file the XML file that carries the preset list; {@code null} keeps everything in memory
     * @param legacyFile the old properties file to migrate when {@code file} does not exist yet;
     *     {@code null} disables migration
     * @param diagnostics sink for every refused read or write; it must not throw
     */
    public AutoMeshPresetStore(final Path file, final Path legacyFile, final Consumer<String> diagnostics) {
        this.file = file == null ? null : file.toAbsolutePath().normalize();
        this.legacyFile =
                legacyFile == null ? null : legacyFile.toAbsolutePath().normalize();
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
    }

    /**
     * Returns a store that keeps nothing on disk.
     *
     * <p>Headless tests and a runtime without a state directory still construct the selection
     * state, so the no-op store keeps that path free of filesystem side effects.</p>
     *
     * @return a store whose {@link #save} writes nothing and whose {@link #load} is empty
     */
    public static AutoMeshPresetStore inMemory() {
        return new AutoMeshPresetStore(null, null, message -> {});
    }

    /**
     * Returns the file that backs this store.
     *
     * @return the absolute XML file, or empty for the in-memory store
     */
    public Optional<Path> file() {
        return Optional.ofNullable(file);
    }

    /**
     * Reads every persisted algorithm state.
     *
     * <p>When the XML file is absent and a legacy properties file exists, the legacy state is read,
     * migrated to XML, and the old file is removed only after the XML write succeeds.</p>
     *
     * @return the readable snapshot, empty when the file is absent or rejected
     */
    public synchronized Snapshot load() {
        if (file == null) {
            return Snapshot.empty();
        }
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            return loadLegacyIfPresent();
        }
        if (refuseInvalidFile(file, STORE_LABEL)) {
            return Snapshot.empty();
        }
        try (InputStream input = Files.newInputStream(file)) {
            final AutoMeshPresetXmlCodec.Decoded decoded = AutoMeshPresetXmlCodec.read(input);
            decoded.diagnostics().forEach(this::report);
            rememberSchemas(decoded.valueSchemas());
            return decoded.snapshot();
        } catch (IOException | RuntimeException unreadable) {
            report(describe(unreadable));
            return Snapshot.empty();
        }
    }

    /**
     * Persists every algorithm state with schema-independent type inference.
     *
     * @param snapshot the state to persist; the in-memory store ignores it
     */
    public synchronized void save(final Snapshot snapshot) {
        save(snapshot, Map.of());
    }

    /**
     * Persists every algorithm state, using descriptor-derived value types when supplied.
     *
     * <p>The write reports a failure instead of throwing, because a preset file that cannot be
     * replaced must not abort the dialog session that triggered the save.</p>
     *
     * @param snapshot the state to persist; the in-memory store ignores it
     * @param preferredSchemas recursive value schemas keyed by algorithm id and parameter id
     */
    public synchronized void save(
            final Snapshot snapshot, final Map<String, Map<String, ValueSchema>> preferredSchemas) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(preferredSchemas, "preferredSchemas");
        if (file == null) {
            return;
        }
        if (writeXml(snapshot, preferredSchemas)) {
            deleteLegacyAfterSuccessfulSave();
        }
    }

    /**
     * Reports and clears the pending legacy migration rewrite marker.
     *
     * @return {@code true} when a legacy file was read and the caller should persist typed state
     */
    synchronized boolean consumeLegacyMigration() {
        final boolean pending = legacyMigrationPending;
        legacyMigrationPending = false;
        return pending;
    }

    private void deleteLegacyAfterSuccessfulSave() {
        if (legacyFile == null || !Files.exists(legacyFile, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try {
            Files.deleteIfExists(legacyFile);
        } catch (IOException failure) {
            report("could not remove legacy auto mesh preset store: " + describe(failure));
        }
    }

    private boolean writeXml(final Snapshot snapshot, final Map<String, Map<String, ValueSchema>> preferredSchemas) {
        try {
            final AutoMeshPresetXmlCodec.Encoded encoded =
                    AutoMeshPresetXmlCodec.write(snapshot, preferredSchemas, knownValueSchemas);
            final Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            final byte[] bytes = encoded.xml().getBytes(StandardCharsets.UTF_8);
            // A preferred atomic replace keeps a crash from truncating the list, while a file
            // system that refuses ATOMIC_MOVE still receives the new state.
            DurableFile.at(file)
                    .withOptions(WriteOptions.DEFAULT.withAtomicity(WriteOptions.Atomicity.PREFERRED))
                    .replaceStreaming(out -> out.write(bytes));
            rememberSchemas(encoded.valueSchemas());
            return true;
        } catch (IOException | RuntimeException failure) {
            report("could not persist auto mesh presets: " + describe(failure));
            return false;
        }
    }

    private void rememberSchemas(final Map<String, Map<String, ValueSchema>> schemas) {
        knownValueSchemas.clear();
        schemas.forEach((algorithmId, parameters) -> knownValueSchemas.put(algorithmId, Map.copyOf(parameters)));
    }

    private Snapshot loadLegacyIfPresent() {
        if (legacyFile == null || !Files.exists(legacyFile, LinkOption.NOFOLLOW_LINKS)) {
            return Snapshot.empty();
        }
        if (refuseInvalidFile(legacyFile, LEGACY_STORE_LABEL)) {
            return Snapshot.empty();
        }
        final List<String> problems = new ArrayList<>();
        final Snapshot snapshot = readLegacyProperties(legacyFile, problems);
        problems.forEach(this::report);
        if (!problems.isEmpty()) {
            return snapshot;
        }
        legacyMigrationPending = true;
        if (writeXml(snapshot, Map.of())) {
            deleteLegacyAfterSuccessfulSave();
        }
        return snapshot;
    }

    private boolean refuseInvalidFile(final Path path, final String label) {
        try {
            if (Files.isSymbolicLink(path)) {
                report(label + " is a symlink: " + path);
                return true;
            }
            if (Files.size(path) > MAX_BYTES) {
                report(label + " exceeds " + MAX_BYTES + " bytes: " + path);
                return true;
            }
        } catch (IOException unreadable) {
            report(describe(unreadable));
            return true;
        }
        return false;
    }

    /**
     * Everything readable from disk.
     *
     * @param algorithms one state per algorithm id; empty when nothing was customized
     */
    public record Snapshot(Map<String, AlgorithmState> algorithms) {

        /**
         * Creates a new {@code Snapshot} instance.
         *
         * @param algorithms the algorithms
         */
        public Snapshot {
            algorithms = Map.copyOf(Objects.requireNonNull(algorithms, "algorithms"));
        }

        /**
         * Returns the snapshot a missing file answers.
         *
         * @return a snapshot that carries no algorithm state
         */
        public static Snapshot empty() {
            return new Snapshot(Map.of());
        }
    }

    /**
     * The persisted state of one algorithm.
     *
     * @param customized whether the user owns the preset list of this algorithm
     * @param presets the customized preset list, in display order; ignored when not customized
     * @param selectedPreset the applied preset name, or empty when the values were hand-edited
     * @param values the current canonical parameter values, or empty when never edited
     */
    public record AlgorithmState(
            boolean customized,
            List<AlgorithmPreset> presets,
            Optional<String> selectedPreset,
            Map<String, String> values) {

        /**
         * Creates a new {@code AlgorithmState} instance.
         *
         * @param customized whether customized is enabled
         * @param presets the presets
         * @param selectedPreset the selected preset
         * @param values the values
         */
        public AlgorithmState {
            presets = List.copyOf(Objects.requireNonNull(presets, "presets"));
            selectedPreset = Objects.requireNonNull(selectedPreset, "selectedPreset");
            values = Map.copyOf(Objects.requireNonNull(values, "values"));
        }
    }

    private Snapshot readLegacyProperties(final Path source, final List<String> problems) {
        final Properties raw = new Properties();
        try (InputStream input = Files.newInputStream(source)) {
            raw.load(input);
        } catch (IOException | IllegalArgumentException unreadable) {
            problems.add(describe(unreadable));
            return Snapshot.empty();
        }
        final Map<String, Draft> drafts = new TreeMap<>();
        for (final String name : raw.stringPropertyNames()) {
            if (VERSION_KEY.equals(name)) {
                continue;
            }
            try {
                decodeLegacyEntry(name, raw.getProperty(name, ""), drafts);
            } catch (RuntimeException invalid) {
                problems.add(name + ": " + invalid.getMessage());
            }
        }
        final Map<String, AlgorithmState> algorithms = new TreeMap<>();
        drafts.forEach((algorithmId, draft) -> algorithms.put(algorithmId, draft.toState(problems)));
        return new Snapshot(algorithms);
    }

    private static void decodeLegacyEntry(final String key, final String value, final Map<String, Draft> drafts) {
        if (!key.startsWith(ALGORITHM_PREFIX)) {
            throw new IllegalArgumentException("unrecognized auto mesh preset entry");
        }
        final String body = key.substring(ALGORITHM_PREFIX.length());
        final int separator = body.indexOf('.');
        if (separator < 0) {
            throw new IllegalArgumentException("malformed auto mesh preset key");
        }
        final String algorithmId = decodeSegment(body.substring(0, separator));
        final String field = body.substring(separator);
        final Draft draft = drafts.computeIfAbsent(algorithmId, Draft::new);
        if (CUSTOMIZED_SUFFIX.equals(field)) {
            draft.customized = Boolean.parseBoolean(value.trim());
        } else if (SELECTED_PRESET_SUFFIX.equals(field)) {
            draft.selectedPreset = Optional.of(requireText(value));
        } else if (field.startsWith(PRESET_SEGMENT)) {
            decodeLegacyPresetEntry(field.substring(PRESET_SEGMENT.length()), value, draft);
        } else if (field.startsWith(VALUE_SEGMENT)) {
            draft.values.put(decodeSegment(field.substring(VALUE_SEGMENT.length())), value);
        } else {
            throw new IllegalArgumentException("unrecognized auto mesh preset field");
        }
    }

    private static void decodeLegacyPresetEntry(final String body, final String value, final Draft draft) {
        final int separator = body.indexOf('.');
        if (separator < 0) {
            throw new IllegalArgumentException("malformed auto mesh preset entry");
        }
        final int index = Integer.parseInt(body.substring(0, separator));
        final String field = body.substring(separator);
        if (PRESET_NAME_SUFFIX.equals(field)) {
            draft.presetNames.put(index, requireText(value));
        } else if (field.startsWith(VALUE_SEGMENT)) {
            draft.presetValues
                    .computeIfAbsent(index, position -> new TreeMap<>())
                    .put(decodeSegment(field.substring(VALUE_SEGMENT.length())), value);
        } else {
            throw new IllegalArgumentException("unrecognized auto mesh preset field");
        }
    }

    /** One legacy algorithm as the properties file describes it, before the preset list is assembled. */
    private static final class Draft {

        private final String algorithmId;
        private final Map<Integer, String> presetNames = new TreeMap<>();
        private final Map<Integer, Map<String, String>> presetValues = new TreeMap<>();
        private final Map<String, String> values = new TreeMap<>();
        private boolean customized;
        private Optional<String> selectedPreset = Optional.empty();

        private Draft(final String algorithmId) {
            this.algorithmId = algorithmId;
        }

        private AlgorithmState toState(final List<String> problems) {
            final List<AlgorithmPreset> presets = new ArrayList<>(presetNames.size());
            presetNames.forEach((index, presetName) -> {
                try {
                    presets.add(new AlgorithmPreset(presetName, presetValues.getOrDefault(index, Map.of())));
                } catch (RuntimeException invalid) {
                    // A preset the SDK rejects was never usable, so dropping it keeps the rest.
                    problems.add("auto mesh preset " + presetName + " of " + algorithmId + ": " + invalid.getMessage());
                }
            });
            return new AlgorithmState(customized, presets, selectedPreset, values);
        }
    }

    private static String requireText(final String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("empty text");
        }
        return value.trim();
    }

    private static String decodeSegment(final String encoded) {
        return URLDecoder.decode(encoded, StandardCharsets.UTF_8);
    }

    private void report(final String message) {
        try {
            diagnostics.accept(message);
        } catch (RuntimeException ignored) {
            // A diagnostic sink must never break the state it reports on.
        }
    }

    private static String describe(final Exception failure) {
        return failure.getClass().getSimpleName() + ": " + failure.getMessage();
    }
}
