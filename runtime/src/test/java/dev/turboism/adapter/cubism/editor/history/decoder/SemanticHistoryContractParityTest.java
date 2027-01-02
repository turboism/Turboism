package dev.turboism.adapter.cubism.editor.history.decoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.adapter.cubism.editor.history.decoder.basicdata.BasicDataFieldCatalog;
import dev.turboism.adapter.cubism.editor.history.decoder.basicdata.BasicDataFieldSpec;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Automated contract parity tests ensuring {@link SemanticHistoryOperationCatalog},
 * {@link EditorHistorySemanticSelectorContract}, runtime decoders, and
 * {@link NativeHistoryOperations} stay aligned as new targets or properties are added.
 */
class SemanticHistoryContractParityTest {

    private static final Set<String> BOUNDED_COLLECTION_PROPERTIES = Set.of(
            "vertexPositions",
            "controlPointPositions",
            "controlPointWidths",
            "controlPointOpacities",
            "controlPointColors",
            "controlPointCorners",
            "meshTopology",
            "uvs",
            "formAnimation");

    private static final Set<String> EXPECTED_UNMAPPED_OPERATION_PAIRS = Set.of();

    private static final Set<String> EXPLICIT_GENERIC_FALLBACK_PAIRS =
            Set.of("DOCUMENT.genericUndo", "EDITOR_OBJECT.labelColor");

    private static final Set<String> NON_DEGRADATION_HISTORY_STRINGS =
            Set.of("history.provider.unavailable", "history.detail.native-decoded", "history.relation.set-parent");

    private static final Pattern STRING_CONSTANT_PATTERN =
            Pattern.compile("static\\s+final\\s+String\\s+([A-Z][A-Z0-9_]*)\\s*=\\s*\"([^\"]+)\"\\s*;");

    private static final Pattern HISTORY_TARGET_LITERAL_PATTERN =
            Pattern.compile("new\\s+(?:[a-zA-Z0-9_.]+\\.)?HistoryTarget\\s*\\(\\s*\"([A-Z][A-Z0-9_.]*)\"");

    private static final Pattern HISTORY_TARGET_CONST_PATTERN =
            Pattern.compile("new\\s+(?:[a-zA-Z0-9_.]+\\.)?HistoryTarget\\s*\\(\\s*([A-Z][A-Z0-9_]*)\\s*,");

    private static final Pattern HISTORY_CHANGE_SET_LITERAL_PATTERN = Pattern.compile(
            "(?:[a-zA-Z0-9_.]+\\.)?HistoryChange\\.set\\s*\\(\\s*[^,]+,\\s*\"([a-zA-Z][a-zA-Z0-9_]*)\"");

    private static final Pattern HISTORY_CHANGE_SET_CONST_PATTERN =
            Pattern.compile("(?:[a-zA-Z0-9_.]+\\.)?HistoryChange\\.set\\s*\\(\\s*[^,]+,\\s*([A-Z][A-Z0-9_]*)\\s*,");

    private static final Pattern HISTORY_CHANGE_CTOR_LITERAL_PATTERN = Pattern.compile(
            "new\\s+(?:[a-zA-Z0-9_.]+\\.)?HistoryChange\\s*\\(\\s*[^,]+,\\s*[^,]+,\\s*Optional\\.of\\s*\\(\\s*\"([a-zA-Z][a-zA-Z0-9_]*)\"\\s*\\)");

    private static final Pattern HISTORY_CHANGE_CTOR_CONST_PATTERN = Pattern.compile(
            "new\\s+(?:[a-zA-Z0-9_.]+\\.)?HistoryChange\\s*\\(\\s*[^,]+,\\s*[^,]+,\\s*Optional\\.of\\s*\\(\\s*([A-Z][A-Z0-9_]*)\\s*\\)");

    private static final Pattern HISTORY_CODE_LITERAL_PATTERN = Pattern.compile("\"(history\\.[a-z0-9._-]+)\"");

    private static final Pattern ENCODE_VALUE_TOKEN_LITERAL_PATTERN = Pattern.compile(
            "(?:[a-zA-Z0-9_.]+\\.)?HistoryVocabulary\\.encodeValueToken\\s*\\(\\s*\"([A-Z][A-Z0-9_]*)\"");

    private static final Pattern ENCODE_VALUE_TOKEN_CONST_PATTERN = Pattern.compile(
            "(?:[a-zA-Z0-9_.]+\\.)?HistoryVocabulary\\.encodeValueToken\\s*\\(\\s*([A-Z][A-Z0-9_]*)\\s*[,)]");

    private static final Pattern UNLOCALIZED_SUMMARY_LITERAL_PATTERN = Pattern.compile(
            "\"((?:[^\"\\n]*[,;(\\s])?[a-zA-Z][a-zA-Z0-9_]*=[^\"\\n]*|[^\"\\n]*(?:\\bparams\\[|\\bpaint\\[|\\bgradient\\(|\\bpoint\\(w=)[^\"\\n]*)\"");

    private static final Pattern RAW_ENUM_NAME_PATTERN =
            Pattern.compile("\\.name\\s*\\(\\s*\\)|\\bEnum\\s*::\\s*name\\b");

    private static final Pattern RAW_ENUM_CAST_OR_REF_TO_STRING_PATTERN =
            Pattern.compile("\\(\\s*\\(\\s*Enum(?:\\s*<[^>]*>)?\\s*\\)[^)]+\\)\\s*\\.toString\\s*\\(\\s*\\)"
                    + "|\\bString\\.valueOf\\s*\\(\\s*\\(\\s*Enum(?:\\s*<[^>]*>)?\\s*\\)[^)]+\\)"
                    + "|\\bEnum\\s*::\\s*toString\\b");

    private static final Pattern INSTANCEOF_ENUM_PATTERN = Pattern.compile(
            "\\b([a-zA-Z_][a-zA-Z0-9_]*)\\s+instanceof\\s+Enum(?:\\s*<[^>]*>)?(?:\\s+([a-zA-Z_][a-zA-Z0-9_]*))?");

    private static final Pattern ENUM_DECL_PATTERN =
            Pattern.compile("(?<!instanceof\\s)\\bEnum(?:\\s*<[^>]*>)?\\s+([a-zA-Z_][a-zA-Z0-9_]*)\\b");

    private static final Pattern GET_SIMPLE_NAME_PATTERN =
            Pattern.compile("\\.getSimpleName\\s*\\(\\s*\\)|\\bClass\\s*::\\s*getSimpleName\\b");

    private static final Pattern ENCODE_VALUE_TOKEN_CALL_PATTERN =
            Pattern.compile("(?:[a-zA-Z0-9_.]+\\.)?HistoryVocabulary\\.encodeValueToken\\s*\\(");

    private static final Pattern STRING_VALUE_OF_IDENT_PATTERN =
            Pattern.compile("\\bString\\.valueOf\\s*\\(\\s*([a-zA-Z_][a-zA-Z0-9_]*)\\s*\\)");

    private static final Pattern LOCAL_STRING_VALUE_OF_ASSIGN_PATTERN = Pattern.compile(
            "\\bString\\s+([a-zA-Z_][a-zA-Z0-9_]*)\\s*=\\s*String\\.valueOf\\s*\\(\\s*([a-zA-Z_][a-zA-Z0-9_]*)\\s*\\)");

    private static final Pattern PRIMITIVE_NUMERIC_DECL_PATTERN =
            Pattern.compile("\\b(?:byte|short|int|long|float|double)\\s+([a-zA-Z_][a-zA-Z0-9_]*)\\b");

    private static final Pattern FORBIDDEN_TO_STRING_SELECTOR_PATTERN =
            Pattern.compile("\"((?:[^\"\\n]*\\.)?to-string)\"");

    private static final Pattern HARDCODED_HISTORY_TARGET_ID_LITERAL_PATTERN =
            Pattern.compile("new\\s+(?:[a-zA-Z0-9_.]+\\.)?HistoryTarget\\s*\\(\\s*[^,]+,\\s*"
                    + "(?:Optional\\.of(?:Nullable)?\\s*\\(\\s*\"([^\"]+)\"|[^,;]*\\?\\s*\"([^\"]+)\")");

    private static final Pattern MEMBER_READ_TO_OPTIONAL_TEXT_PATTERN = Pattern.compile(
            "\\b(readField|invoke)\\s*\\(\\s*[^,]+,\\s*(?:[a-zA-Z_][a-zA-Z0-9_]*\\.)*([A-Z][A-Z0-9_]*)\\s*,[^)]*\\)\\s*"
                    + "(?:\\)\\s*)?\\.flatMap\\s*\\(\\s*[a-zA-Z_][a-zA-Z0-9_]*\\s*->\\s*optionalText\\s*\\(");

    private static final Set<String> LEGACY_COMPAT_PAINT_TOKENS = Set.of("PAINT_NAMED");

    @Test
    void everyCatalogedScalarPropertyIsAllowlistedInPropertyUndoDecoderAndBoundedCollectionsStayExcluded() {
        final Set<String> allowlisted = PropertyUndoDecoder.allowlistedProperties();

        for (final SemanticHistoryOperationCatalog.Descriptor descriptor :
                SemanticHistoryOperationCatalog.coreDescriptors()) {
            final String property = descriptor.property();
            if (descriptor.valueKind() == SemanticHistoryOperationCatalog.ValueKind.BOUNDED_COLLECTION) {
                assertFalse(
                        allowlisted.contains(property),
                        "BOUNDED_COLLECTION property must stay excluded from PropertyUndoDecoder: " + property);
                assertTrue(
                        BOUNDED_COLLECTION_PROPERTIES.contains(property),
                        "Unexpected BOUNDED_COLLECTION property without explicit decoder ownership: " + property);
            } else {
                assertTrue(
                        allowlisted.contains(property),
                        "Cataloged scalar/target-id property missing from PropertyUndoDecoder allowlist: "
                                + descriptor.targetType()
                                + "."
                                + property);
            }
        }
    }

    @Test
    void semanticCatalogAggregatesCoreAndDomainJsonAndMatchesSharedHistoryVocabulary() {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();

        final Set<String> catalogTargets = SemanticHistoryOperationCatalog.targetTypes();
        final Set<String> catalogProperties = SemanticHistoryOperationCatalog.properties();
        assertTrue(
                catalogTargets.contains("PHYSICS_SETTINGS"),
                "SemanticHistoryOperationCatalog.targetTypes() must aggregate editor-history-domains.json");
        assertTrue(
                catalogProperties.contains("rotate3d"),
                "SemanticHistoryOperationCatalog.properties() must aggregate editor-history-domains.json");

        for (final String targetType : catalogTargets) {
            assertTrue(
                    vocabulary.target(targetType).isPresent(),
                    "Catalog target type missing from HistoryVocabulary: " + targetType);
        }
        for (final String property : catalogProperties) {
            assertTrue(
                    vocabulary.property(property).isPresent(),
                    "Catalog property missing from HistoryVocabulary: " + property);
        }
        for (final NativeHistoryDomainCatalog.TargetRule rule :
                NativeHistoryDomainCatalog.instance().targets()) {
            assertTrue(
                    vocabulary.target(rule.targetType()).isPresent(),
                    "editor-history-domains.json target missing from HistoryVocabulary: " + rule.targetType());
            assertTrue(
                    vocabulary.property(rule.defaultProperty()).isPresent(),
                    "editor-history-domains.json defaultProperty missing from HistoryVocabulary: "
                            + rule.defaultProperty());
            for (final NativeHistoryDomainCatalog.SummaryField field : rule.summaryFields()) {
                final Optional<HistoryVocabulary.ValueTokenEntry> token = vocabulary.valueToken(field.valueToken());
                assertTrue(
                        token.isPresent(),
                        "editor-history-domains.json summaryField valueToken missing from HistoryVocabulary: "
                                + field.valueToken());
                assertEquals(
                        1,
                        token.orElseThrow().arity(),
                        "editor-history-domains.json summaryField valueToken must have arity 1: " + field.valueToken());
            }
        }
        for (final NativeHistoryDomainCatalog.PropertyRule rule :
                NativeHistoryDomainCatalog.instance().properties()) {
            assertTrue(
                    vocabulary.target(rule.targetType()).isPresent(),
                    "editor-history-domains.json property target missing from HistoryVocabulary: " + rule.targetType());
            assertTrue(
                    vocabulary.property(rule.property()).isPresent(),
                    "editor-history-domains.json property missing from HistoryVocabulary: " + rule.property());
        }
    }

    @Test
    void addRemoveAndGenericDecodersMatchSharedHistoryVocabulary() {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();

        final Set<String> addRemoveTargets = new LinkedHashSet<>();
        addRemoveTargets.addAll(AddOrRemoveDecoder.declaredTargetTypes());
        addRemoveTargets.addAll(BrushAndExtensionUndoDecoder.declaredTargetTypes());
        addRemoveTargets.addAll(ParamCtrlElementUndoDecoder.declaredTargetTypes());
        for (final String targetType : addRemoveTargets) {
            assertTrue(
                    vocabulary.target(targetType).isPresent(),
                    "Add/Remove decoder target missing from HistoryVocabulary: " + targetType);
        }

        final String extensionOwnerAlias = "cubism.editor-model.editable-mesh-extension.owner";
        final Set<String> extensionDomainTargets = new LinkedHashSet<>();
        for (final NativeHistoryDomainCatalog.TargetRule rule :
                NativeHistoryDomainCatalog.instance().targets()) {
            if (rule.ownerAlias().filter(extensionOwnerAlias::equals).isPresent()) {
                extensionDomainTargets.add(rule.targetType());
            }
        }
        assertFalse(
                extensionDomainTargets.isEmpty(),
                "Expected ACExtension domain targets in NativeHistoryDomainCatalog with ownerAlias "
                        + extensionOwnerAlias);
        final Set<String> brushAndExtensionTargets = BrushAndExtensionUndoDecoder.declaredTargetTypes();
        final NativeHistoryOperationCatalog operationCatalog = NativeHistoryOperationCatalog.instance();
        for (final String targetType : extensionDomainTargets) {
            assertTrue(
                    brushAndExtensionTargets.contains(targetType),
                    "ACExtension domain target missing from BrushAndExtensionUndoDecoder.declaredTargetTypes(): "
                            + targetType);
            final Optional<HistoryVocabulary.TargetEntry> vocabEntry = vocabulary.target(targetType);
            assertTrue(
                    vocabEntry.isPresent(), "ACExtension domain target missing from HistoryVocabulary: " + targetType);
            final Set<HistoryChange.Operation> vocabOps =
                    vocabEntry.orElseThrow().operations();
            for (final HistoryChange.Operation changeOp :
                    List.of(HistoryChange.Operation.ADD, HistoryChange.Operation.REMOVE)) {
                final Optional<CubismOperation> mappedOp = operationCatalog.operationForTarget(targetType, changeOp);
                assertTrue(
                        mappedOp.isPresent(),
                        "ACExtension domain target missing "
                                + changeOp
                                + " mapping in editor-history-operations.json: "
                                + targetType);
                assertNotEquals(
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        mappedOp.orElseThrow(),
                        "ACExtension domain target "
                                + targetType
                                + " "
                                + changeOp
                                + " must not map to EXECUTE_EDITOR_COMMAND");
                assertTrue(
                        vocabOps.contains(changeOp),
                        "HistoryVocabulary target " + targetType + " missing operation " + changeOp);
            }
        }

        final Set<String> diagnosticCodes = new LinkedHashSet<>();
        diagnosticCodes.addAll(AddOrRemoveDecoder.declaredDiagnosticCodes());
        diagnosticCodes.addAll(BrushAndExtensionUndoDecoder.declaredDiagnosticCodes());
        diagnosticCodes.addAll(ParamCtrlElementUndoDecoder.declaredDiagnosticCodes());
        diagnosticCodes.addAll(GenericUndoableDecoder.declaredDiagnosticCodes());
        diagnosticCodes.add("history.detail.morph-target-shape-invalid");
        for (final String code : diagnosticCodes) {
            assertTrue(
                    vocabulary.degradation(code).isPresent(),
                    "Decoder diagnostic code missing from HistoryVocabulary: " + code);
        }
    }

    @Test
    void allSdkAndRuntimeHistorySourcesOnlyEmitDeclaredVocabularyIdentifiers() throws IOException {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
        final List<Path> sourceRoots = List.of(
                Path.of("../sdk/src/main/java/dev/turboism/sdk/cubism/history"),
                Path.of("src/main/java/dev/turboism/adapter/cubism/editor"));
        for (final Path root : sourceRoots) {
            assertTrue(Files.isDirectory(root), "Missing history source root: " + root.toAbsolutePath());
        }

        final List<String> violations = new ArrayList<>();
        int scannedFiles = 0;
        for (final Path root : sourceRoots) {
            try (Stream<Path> stream = Files.walk(root)) {
                final List<Path> javaFiles = stream.filter(
                                path -> path.toString().endsWith(".java"))
                        .sorted()
                        .toList();
                for (final Path file : javaFiles) {
                    scannedFiles++;
                    final String stripped =
                            stripJavaCommentsPreservingLines(Files.readString(file, StandardCharsets.UTF_8));
                    final Map<String, String> constants = extractStringConstants(stripped);
                    final String displayPath = file.normalize().toString();

                    checkTargetMatches(
                            HISTORY_TARGET_LITERAL_PATTERN.matcher(stripped),
                            false,
                            constants,
                            stripped,
                            displayPath,
                            vocabulary,
                            violations);
                    checkTargetMatches(
                            HISTORY_TARGET_CONST_PATTERN.matcher(stripped),
                            true,
                            constants,
                            stripped,
                            displayPath,
                            vocabulary,
                            violations);
                    checkPropertyMatches(
                            HISTORY_CHANGE_SET_LITERAL_PATTERN.matcher(stripped),
                            false,
                            constants,
                            stripped,
                            displayPath,
                            vocabulary,
                            violations);
                    checkPropertyMatches(
                            HISTORY_CHANGE_SET_CONST_PATTERN.matcher(stripped),
                            true,
                            constants,
                            stripped,
                            displayPath,
                            vocabulary,
                            violations);
                    checkPropertyMatches(
                            HISTORY_CHANGE_CTOR_LITERAL_PATTERN.matcher(stripped),
                            false,
                            constants,
                            stripped,
                            displayPath,
                            vocabulary,
                            violations);
                    checkPropertyMatches(
                            HISTORY_CHANGE_CTOR_CONST_PATTERN.matcher(stripped),
                            true,
                            constants,
                            stripped,
                            displayPath,
                            vocabulary,
                            violations);

                    checkValueTokenMatches(
                            ENCODE_VALUE_TOKEN_LITERAL_PATTERN.matcher(stripped),
                            false,
                            constants,
                            stripped,
                            displayPath,
                            vocabulary,
                            violations);
                    checkValueTokenMatches(
                            ENCODE_VALUE_TOKEN_CONST_PATTERN.matcher(stripped),
                            true,
                            constants,
                            stripped,
                            displayPath,
                            vocabulary,
                            violations);

                    final Matcher codeMatcher = HISTORY_CODE_LITERAL_PATTERN.matcher(stripped);
                    while (codeMatcher.find()) {
                        final String code = codeMatcher.group(1);
                        if (isExcludedHistoryString(code)) {
                            continue;
                        }
                        if (vocabulary.degradation(code).isEmpty()) {
                            violations.add("Undeclared degradationCode '"
                                    + code
                                    + "' at "
                                    + displayPath
                                    + ":"
                                    + lineNumber(stripped, codeMatcher.start()));
                        }
                    }
                }
            }
        }
        assertTrue(scannedFiles > 0, "Expected to scan SDK and runtime history Java source files");
        assertTrue(
                violations.isEmpty(),
                "Found undeclared history vocabulary identifiers in SDK/runtime sources:\n  - "
                        + String.join("\n  - ", violations));
    }

    @Test
    void historyDecodersDoNotEmitUnlocalizedEnglishKeyValueSummariesOrUndeclaredValueTokens() throws IOException {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
        final Path decoderRoot = Path.of("src/main/java/dev/turboism/adapter/cubism/editor/history/decoder");
        assertTrue(Files.isDirectory(decoderRoot), "Missing decoder source root: " + decoderRoot.toAbsolutePath());

        final List<String> violations = new ArrayList<>();
        int scannedFiles = 0;
        try (Stream<Path> stream = Files.walk(decoderRoot)) {
            final List<Path> javaFiles = stream.filter(path -> path.toString().endsWith(".java"))
                    .sorted()
                    .toList();
            for (final Path file : javaFiles) {
                scannedFiles++;
                final String rawSource = Files.readString(file, StandardCharsets.UTF_8);
                final String displayPath = file.normalize().toString();
                scanDecoderSummaryViolations(rawSource, displayPath, vocabulary, violations);
            }
        }
        assertTrue(scannedFiles > 0, "Expected to scan history decoder Java source files");
        assertTrue(
                violations.isEmpty(),
                "Found unlocalized summary literals or undeclared value tokens in history decoders:\n  - "
                        + String.join("\n  - ", violations));
    }

    @Test
    void editorHistoryEnumsCatalogMatchesSharedHistoryVocabulary() throws IOException {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
        final List<HistoryEnumValueEncoder.EnumSpec> specs =
                HistoryEnumValueEncoder.instance().specs();
        assertEquals(
                HistoryEnumValueEncoder.Domain.values().length,
                specs.size(),
                "editor-history-enums.json must cover every HistoryEnumValueEncoder.Domain");
        final Set<String> allMappedEnumTokens = new LinkedHashSet<>();
        for (final HistoryEnumValueEncoder.EnumSpec spec : specs) {
            assertFalse(spec.constantToToken().isEmpty(), "Empty enum mapping for " + spec.domain());
            final Set<String> domainTokens = new LinkedHashSet<>();
            for (final Map.Entry<String, String> entry : spec.constantToToken().entrySet()) {
                final String tokenName = entry.getValue();
                assertTrue(
                        domainTokens.add(tokenName),
                        "Duplicate token '" + tokenName + "' within enum domain " + spec.domain());
                assertTrue(
                        allMappedEnumTokens.add(tokenName),
                        "Duplicate token '" + tokenName + "' across enum domains (domain " + spec.domain() + ")");
                final Optional<HistoryVocabulary.ValueTokenEntry> token = vocabulary.valueToken(tokenName);
                assertTrue(
                        token.isPresent(),
                        "editor-history-enums.json token missing from HistoryVocabulary: " + tokenName);
                assertEquals(
                        0,
                        token.orElseThrow().arity(),
                        "editor-history-enums.json token must have arity 0: " + tokenName);
            }
        }
        for (final String vocabToken : vocabulary.valueTokens().keySet()) {
            if (vocabToken.startsWith("ENUM_")) {
                assertTrue(
                        allMappedEnumTokens.contains(vocabToken),
                        "HistoryVocabulary ENUM_* token is not mapped in editor-history-enums.json: " + vocabToken);
            }
        }

        final Path swingSupportPath = Path.of(
                "src/main/java/dev/turboism/adapter/cubism/editor/history/decoder/SwingUndoDecoderSupport.java");
        assertTrue(Files.isRegularFile(swingSupportPath), "Missing SwingUndoDecoderSupport.java: " + swingSupportPath);
        final String strippedSwingSupport =
                stripJavaCommentsPreservingLines(Files.readString(swingSupportPath, StandardCharsets.UTF_8));
        final Set<String> emittedPaintTokens = new LinkedHashSet<>();
        final Matcher paintTokenMatcher = ENCODE_VALUE_TOKEN_LITERAL_PATTERN.matcher(strippedSwingSupport);
        while (paintTokenMatcher.find()) {
            final String tokenName = paintTokenMatcher.group(1);
            if (tokenName.startsWith("PAINT_")) {
                emittedPaintTokens.add(tokenName);
            }
        }
        for (final String vocabToken : vocabulary.valueTokens().keySet()) {
            if (vocabToken.startsWith("PAINT_") && !LEGACY_COMPAT_PAINT_TOKENS.contains(vocabToken)) {
                assertTrue(
                        emittedPaintTokens.contains(vocabToken),
                        "HistoryVocabulary PAINT_* token is not emitted by SwingUndoDecoderSupport: " + vocabToken);
            }
        }
    }

    @Test
    void summaryValueGuardReportsRawEnglishLiteralsAndUndeclaredValueTokensWithLineNumbers() {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
        final String syntheticSource = """
                class SyntheticDecoder {
                    static String badKeyValue(int n) {
                        return "foo=" + n;
                    }
                    static String badParams(int n) {
                        return "params[" + n + "]";
                    }
                    static String badPaint(String name) {
                        return "paint[" + name + "]";
                    }
                    static String badGradient(String a, String b) {
                        return "gradient(" + a + "->" + b + ")";
                    }
                    static String badPointWeight(String w) {
                        return "point(w=" + w + ")";
                    }
                    static String badToken(int n) {
                        return HistoryVocabulary.encodeValueToken("UNDECLARED_TOKEN_XYZ", Integer.toString(n));
                    }
                    static String badEnumName(Enum<?> e) {
                        return e.name();
                    }
                    static String badEnumToString(Object v) {
                        return v instanceof Enum<?> e ? e.toString() : "";
                    }
                    static String badSimpleName(Object p) {
                        return p.getClass().getSimpleName();
                    }
                    static String badStringValueOf(Object duration) {
                        return HistoryVocabulary.encodeValueToken("MOVIE_DURATION", String.valueOf(duration));
                    }
                    static Optional<String> badMultilineInstanceofNoBinding(Object value) {
                        if (value instanceof Enum<?>) {
                            return Optional.of(value.toString());
                        }
                        return Optional.empty();
                    }
                    static Optional<String> badMultilineInstanceofWithBinding(Object value) {
                        if (value instanceof Enum<?> e) {
                            return Optional.of(e.toString());
                        }
                        return Optional.empty();
                    }
                    static java.util.function.Function<Enum<?>, String> badEnumNameRef() {
                        return Enum::name;
                    }
                    static java.util.function.Function<Class<?>, String> badClassSimpleNameRef() {
                        return Class::getSimpleName;
                    }
                    static String badPreAssignedEnumStringValueOf(Enum<?> enumVal) {
                        final String raw = String.valueOf(enumVal);
                        return HistoryVocabulary.encodeValueToken("MOVIE_DURATION", raw);
                    }
                    static String badPreAssignedObjectStringValueOf(Object rawObj) {
                        final String raw = String.valueOf(rawObj);
                        return HistoryVocabulary.encodeValueToken("MOVIE_DURATION", raw);
                    }
                    static Optional<String> badToStringSummarySelector() {
                        return readSummaryText("to-string");
                    }
                    static Optional<String> badQualifiedToStringSelector() {
                        return invoke("cubism.editor-swing-history.summary.point-shape-fill.to-string");
                    }
                    static HistoryTarget badHardcodedTargetId() {
                        return new HistoryTarget("EDITABLE_MESH", Optional.of("stroke-data"), Optional.empty());
                    }
                    static HistoryTarget badTernaryHardcodedTargetId(String id) {
                        return new HistoryTarget(
                                "EDITABLE_MESH", Optional.of(id.isEmpty() ? "editable-mesh" : id), Optional.empty());
                    }
                }
                """;
        final List<String> violations = new ArrayList<>();
        scanDecoderSummaryViolations(syntheticSource, "SyntheticDecoder.java", vocabulary, violations);

        assertTrue(
                violations.stream().anyMatch(v -> v.contains("foo=") && v.contains("SyntheticDecoder.java:3")),
                "Expected violation for raw foo= literal at line 3: " + violations);
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("params[") && v.contains("SyntheticDecoder.java:6")),
                "Expected violation for raw params[ literal at line 6: " + violations);
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("paint[") && v.contains("SyntheticDecoder.java:9")),
                "Expected violation for raw paint[ literal at line 9: " + violations);
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("gradient(") && v.contains("SyntheticDecoder.java:12")),
                "Expected violation for raw gradient( literal at line 12: " + violations);
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("point(w=") && v.contains("SyntheticDecoder.java:15")),
                "Expected violation for raw point(w= literal at line 15: " + violations);
        assertTrue(
                violations.stream()
                        .anyMatch(v -> v.contains("UNDECLARED_TOKEN_XYZ") && v.contains("SyntheticDecoder.java:18")),
                "Expected violation for undeclared value token at line 18: " + violations);
        assertTrue(
                violations.stream().anyMatch(v -> v.contains(".name()") && v.contains("SyntheticDecoder.java:21")),
                "Expected violation for raw Enum.name() at line 21: " + violations);
        assertTrue(
                violations.stream()
                        .anyMatch(v -> v.contains("Enum.toString()") && v.contains("SyntheticDecoder.java:24")),
                "Expected violation for raw Enum.toString() at line 24: " + violations);
        assertTrue(
                violations.stream()
                        .anyMatch(v -> v.contains(".getSimpleName()") && v.contains("SyntheticDecoder.java:27")),
                "Expected violation for .getSimpleName() at line 27: " + violations);
        assertTrue(
                violations.stream()
                        .anyMatch(
                                v -> v.contains("String.valueOf(duration)") && v.contains("SyntheticDecoder.java:30")),
                "Expected violation for unguarded String.valueOf(duration) at line 30: " + violations);
        assertTrue(
                violations.stream()
                        .anyMatch(v -> v.contains("Enum.toString()") && v.contains("SyntheticDecoder.java:34")),
                "Expected violation for multiline instanceof Enum<?> without binding at line 34: " + violations);
        assertTrue(
                violations.stream()
                        .anyMatch(v -> v.contains("Enum.toString()") && v.contains("SyntheticDecoder.java:40")),
                "Expected violation for multiline instanceof Enum<?> with binding at line 40: " + violations);
        assertTrue(
                violations.stream().anyMatch(v -> v.contains(".name()") && v.contains("SyntheticDecoder.java:45")),
                "Expected violation for Enum::name method reference at line 45: " + violations);
        assertTrue(
                violations.stream()
                        .anyMatch(v -> v.contains(".getSimpleName()") && v.contains("SyntheticDecoder.java:48")),
                "Expected violation for Class::getSimpleName method reference at line 48: " + violations);
        assertTrue(
                violations.stream()
                        .anyMatch(v -> v.contains("Enum.toString()") && v.contains("SyntheticDecoder.java:51")),
                "Expected violation for pre-assigned String.valueOf(enumVal) at line 51: " + violations);
        assertTrue(
                violations.stream()
                        .anyMatch(v -> v.contains("String.valueOf(rawObj)") && v.contains("SyntheticDecoder.java:56")),
                "Expected violation for pre-assigned String.valueOf(rawObj) passed to encodeValueToken at line 56: "
                        + violations);
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("to-string") && v.contains("SyntheticDecoder.java:59")),
                "Expected violation for to-string summary selector at line 59: " + violations);
        assertTrue(
                violations.stream()
                        .anyMatch(v ->
                                v.contains("point-shape-fill.to-string") && v.contains("SyntheticDecoder.java:62")),
                "Expected violation for qualified .to-string selector at line 62: " + violations);
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("stroke-data") && v.contains("SyntheticDecoder.java:65")),
                "Expected violation for hardcoded HistoryTarget id 'stroke-data' at line 65: " + violations);
        assertTrue(
                violations.stream()
                        .anyMatch(v -> v.contains("editable-mesh") && v.contains("SyntheticDecoder.java:69")),
                "Expected violation for hardcoded ternary HistoryTarget id 'editable-mesh' at line 69: " + violations);
    }

    @Test
    void swingOptionalTextBoundaryRejectsNonCharSequenceAndDecodersOnlyPassStringFieldsToOptionalText()
            throws IOException {
        final Path swingSupportPath = Path.of(
                "src/main/java/dev/turboism/adapter/cubism/editor/history/decoder/SwingUndoDecoderSupport.java");
        final String strippedSupport =
                stripJavaCommentsPreservingLines(Files.readString(swingSupportPath, StandardCharsets.UTF_8));
        final int methodIdx = strippedSupport.indexOf("static Optional<String> optionalText(");
        assertTrue(methodIdx >= 0, "Expected SwingUndoDecoderSupport.optionalText declaration");
        final int openBrace = strippedSupport.indexOf('{', methodIdx);
        final int closeBrace = findMatchingDelimiter(strippedSupport, openBrace, '{', '}');
        assertTrue(closeBrace > openBrace, "Expected well-formed optionalText method body");
        final String optionalTextBody = strippedSupport.substring(openBrace, closeBrace + 1);
        assertTrue(
                optionalTextBody.contains("instanceof CharSequence"),
                "SwingUndoDecoderSupport.optionalText must guard with instanceof CharSequence");
        assertFalse(
                optionalTextBody.contains("String.valueOf("),
                "SwingUndoDecoderSupport.optionalText must not invoke String.valueOf(Object)");

        final Path swingJson = Path.of("../compatibility/cubism/verification-src/editor-swing-history.json");
        final JsonNode root = RuntimeJson.strict().readTree(Files.readString(swingJson, StandardCharsets.UTF_8));
        final Map<String, String> aliasDescriptors = new LinkedHashMap<>();
        for (final JsonNode selector : root.path("selectors")) {
            final JsonNode base = selector.path("base");
            final String alias = base.path("alias").asText("");
            final String descriptor = base.path("descriptor").asText("");
            if (!alias.isEmpty() && !descriptor.isEmpty()) {
                aliasDescriptors.put(alias, descriptor);
            }
        }

        final Path sliceLoaderPath =
                Path.of("src/main/java/dev/turboism/mapping/verification/EditorSwingHistorySliceLoader.java");
        final Map<String, String> loaderConstants = extractStringConstants(
                stripJavaCommentsPreservingLines(Files.readString(sliceLoaderPath, StandardCharsets.UTF_8)));

        final Path decoderRoot = Path.of("src/main/java/dev/turboism/adapter/cubism/editor/history/decoder");
        final List<String> violations = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(decoderRoot)) {
            final List<Path> javaFiles = stream.filter(path -> path.toString().endsWith(".java"))
                    .sorted()
                    .toList();
            for (final Path file : javaFiles) {
                final String stripped =
                        stripJavaCommentsPreservingLines(Files.readString(file, StandardCharsets.UTF_8));
                scanOptionalTextMemberReadViolations(
                        stripped, file.normalize().toString(), loaderConstants, aliasDescriptors, violations);
            }
        }
        assertTrue(
                violations.isEmpty(),
                "Found non-text host fields or method results passed directly to optionalText:\n  - "
                        + String.join("\n  - ", violations));
    }

    @Test
    void optionalTextMemberReadGuardFlagsDirectAndNestedInvokeNonTextReturnDescriptors() {
        final Map<String, String> loaderConstants = Map.of(
                "SCENE_BLENDING_SOURCE_GUID_ALIAS", "cubism.editor-swing-history.scene-blending.source.guid",
                "MOVIE_TRACK_ID_ALIAS", "cubism.editor-swing-history.movie-track.track.id",
                "MOVIE_ATTR_ID_ALIAS", "cubism.editor-swing-history.movie-track.attr.id",
                "MOVIE_TRACK_NAME_ALIAS", "cubism.editor-swing-history.movie-track.track.name",
                "SUMMARY_ID_VALUE_ALIAS", "cubism.editor-swing-history.summary.id.value");
        final Map<String, String> aliasDescriptors = Map.of(
                "cubism.editor-swing-history.scene-blending.source.guid",
                "()Lcom/live2d/cubism/doc/model/sceneBlending/CSceneBlendingSettingsGuid;",
                "cubism.editor-swing-history.movie-track.track.id",
                "()Ljp/noids/movie/track/TrackID;",
                "cubism.editor-swing-history.movie-track.attr.id",
                "()Ljp/noids/movie/effect/AttrID;",
                "cubism.editor-swing-history.movie-track.track.name",
                "()Ljava/lang/String;",
                "cubism.editor-swing-history.summary.id.value",
                "Ljava/lang/String;");
        final String syntheticSource = """
                class SyntheticOptionalTextDecoder {
                    static Optional<String> badNestedGuid(VerifiedMemberResolver resolver, Optional<Object> obj) {
                        return obj.flatMap(s -> invoke(resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_GUID_ALIAS, s))
                                .flatMap(v -> optionalText(v, 256));
                    }
                    static Optional<String> badDirectAttrId(VerifiedMemberResolver resolver, Object attr) {
                        return invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_ATTR_ID_ALIAS, attr)
                                .flatMap(v -> optionalText(v, 256));
                    }
                    static Optional<String> goodStringMethod(VerifiedMemberResolver resolver, Optional<Object> track) {
                        return track.flatMap(t -> invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_TRACK_NAME_ALIAS, t))
                                .flatMap(v -> optionalText(v, 256));
                    }
                    static Optional<String> goodStringField(VerifiedMemberResolver resolver, Object idObj) {
                        return readField(resolver, EditorSwingHistorySliceLoader.SUMMARY_ID_VALUE_ALIAS, idObj)
                                .flatMap(v -> optionalText(v, 256));
                    }
                }
                """;
        final List<String> violations = new ArrayList<>();
        scanOptionalTextMemberReadViolations(
                syntheticSource, "SyntheticOptionalTextDecoder.java", loaderConstants, aliasDescriptors, violations);
        assertEquals(2, violations.size(), "Expected exactly 2 non-text invoke violations, got: " + violations);
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("scene-blending.source.guid")),
                "Expected violation for nested invoke of scene-blending.source.guid: " + violations);
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("movie-track.attr.id")),
                "Expected violation for direct invoke of movie-track.attr.id: " + violations);
    }

    private static void scanOptionalTextMemberReadViolations(
            final String stripped,
            final String displayPath,
            final Map<String, String> loaderConstants,
            final Map<String, String> aliasDescriptors,
            final List<String> violations) {
        final Map<String, String> localConstants = extractStringConstants(stripped);
        final Matcher m = MEMBER_READ_TO_OPTIONAL_TEXT_PATTERN.matcher(stripped);
        while (m.find()) {
            final String callKind = m.group(1);
            final String token = m.group(2);
            final String constName = token.contains(".") ? token.substring(token.lastIndexOf('.') + 1) : token;
            final String alias = localConstants.getOrDefault(constName, loaderConstants.get(constName));
            if (alias == null) {
                continue;
            }
            final String descriptor = aliasDescriptors.get(alias);
            if (descriptor == null) {
                continue;
            }
            final String effectiveDescriptor =
                    descriptor.contains(")") ? descriptor.substring(descriptor.lastIndexOf(')') + 1) : descriptor;
            if (!"Ljava/lang/String;".equals(effectiveDescriptor)
                    && !"Ljava/lang/CharSequence;".equals(effectiveDescriptor)) {
                violations.add("Non-text "
                        + ("invoke".equals(callKind) ? "method result" : "field")
                        + " '"
                        + alias
                        + "' ("
                        + descriptor
                        + ") passed directly to optionalText at "
                        + displayPath
                        + ":"
                        + lineNumber(stripped, m.start()));
            }
        }
    }

    @Test
    void summaryValueGuardAllowsStringLiteralsMentioningForbiddenMethodsAndPrimitiveNumericStringValueOf() {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
        final String cleanSource = """
                class CleanSyntheticDecoder {
                    static final String DOC_HINT = "Never call .name(), .getSimpleName(), Enum::name, or Class::getSimpleName";
                    static String formatErrorMessage() {
                        return "Failed to resolve value without .name() or .getSimpleName()";
                    }
                    static String encodePrimitiveNumeric(final int count, final double fps) {
                        final long frame = 12L;
                        final String a = HistoryVocabulary.encodeValueToken("ITEM_COUNT", String.valueOf(count));
                        final String b = HistoryVocabulary.encodeValueToken("DOMAIN_FPS", String.valueOf(fps));
                        final String frameStr = String.valueOf(frame);
                        return HistoryVocabulary.encodeValueToken("DOMAIN_START", frameStr) + a + b;
                    }
                    static Optional<String> safeEnumEncoding(final Object value) {
                        if (value instanceof Enum<?> enumValue) {
                            return Optional.of(HistoryEnumValueEncoder.encodeByHostClassOrUnknown(enumValue));
                        }
                        return Optional.empty();
                    }
                }
                """;
        final List<String> violations = new ArrayList<>();
        scanDecoderSummaryViolations(cleanSource, "CleanSyntheticDecoder.java", vocabulary, violations);
        assertTrue(
                violations.isEmpty(),
                "Expected zero violations for clean decoder code with string literals and primitive numerics, got:\n  - "
                        + String.join("\n  - ", violations));
    }

    private static void scanDecoderSummaryViolations(
            final String rawSource,
            final String displayPath,
            final HistoryVocabulary vocabulary,
            final List<String> violations) {
        final String stripped = stripJavaCommentsPreservingLines(rawSource);
        final String codeOnly = stripJavaCommentsAndLiteralsPreservingLines(rawSource);
        final Map<String, String> constants = extractStringConstants(stripped);

        checkValueTokenMatches(
                ENCODE_VALUE_TOKEN_LITERAL_PATTERN.matcher(stripped),
                false,
                constants,
                stripped,
                displayPath,
                vocabulary,
                violations);
        checkValueTokenMatches(
                ENCODE_VALUE_TOKEN_CONST_PATTERN.matcher(stripped),
                true,
                constants,
                stripped,
                displayPath,
                vocabulary,
                violations);
        final Matcher rawLiteralMatcher = UNLOCALIZED_SUMMARY_LITERAL_PATTERN.matcher(stripped);
        while (rawLiteralMatcher.find()) {
            final String literal = rawLiteralMatcher.group(1);
            violations.add("Unlocalized summary literal '"
                    + literal
                    + "' at "
                    + displayPath
                    + ":"
                    + lineNumber(stripped, rawLiteralMatcher.start()));
        }
        final boolean isEnumEncoder = displayPath.endsWith("HistoryEnumValueEncoder.java");
        if (!isEnumEncoder) {
            final Matcher rawEnumNameMatcher = RAW_ENUM_NAME_PATTERN.matcher(codeOnly);
            while (rawEnumNameMatcher.find()) {
                violations.add("Raw .name() / Enum::name call in decoder (use HistoryEnumValueEncoder) at "
                        + displayPath
                        + ":"
                        + lineNumber(codeOnly, rawEnumNameMatcher.start()));
            }
        }
        scanRawEnumToStringViolations(codeOnly, displayPath, violations);
        final Matcher simpleNameMatcher = GET_SIMPLE_NAME_PATTERN.matcher(codeOnly);
        while (simpleNameMatcher.find()) {
            violations.add("Forbidden .getSimpleName() / Class::getSimpleName call in decoder at "
                    + displayPath
                    + ":"
                    + lineNumber(codeOnly, simpleNameMatcher.start()));
        }
        scanUnguardedStringValueOfInEncodeValueToken(codeOnly, displayPath, violations);
        final Matcher toStringSelectorMatcher = FORBIDDEN_TO_STRING_SELECTOR_PATTERN.matcher(stripped);
        while (toStringSelectorMatcher.find()) {
            violations.add("Forbidden .to-string selector reference '"
                    + toStringSelectorMatcher.group(1)
                    + "' in decoder at "
                    + displayPath
                    + ":"
                    + lineNumber(stripped, toStringSelectorMatcher.start()));
        }
        final Matcher hardcodedTargetIdMatcher = HARDCODED_HISTORY_TARGET_ID_LITERAL_PATTERN.matcher(stripped);
        while (hardcodedTargetIdMatcher.find()) {
            final int groupIdx = hardcodedTargetIdMatcher.group(1) != null ? 1 : 2;
            final String literal = hardcodedTargetIdMatcher.group(groupIdx);
            violations.add("Hardcoded HistoryTarget id literal '"
                    + literal
                    + "' in decoder at "
                    + displayPath
                    + ":"
                    + lineNumber(stripped, hardcodedTargetIdMatcher.start(groupIdx)));
        }
    }

    private static void scanRawEnumToStringViolations(
            final String codeOnly, final String displayPath, final List<String> violations) {
        final Set<Integer> reportedLines = new LinkedHashSet<>();
        final Matcher castOrRefMatcher = RAW_ENUM_CAST_OR_REF_TO_STRING_PATTERN.matcher(codeOnly);
        while (castOrRefMatcher.find()) {
            final int line = lineNumber(codeOnly, castOrRefMatcher.start());
            if (reportedLines.add(line)) {
                violations.add(
                        "Raw Enum.toString() / String.valueOf(enum) call in decoder (use HistoryEnumValueEncoder) at "
                                + displayPath
                                + ":"
                                + line);
            }
        }

        final Matcher instanceofMatcher = INSTANCEOF_ENUM_PATTERN.matcher(codeOnly);
        while (instanceofMatcher.find()) {
            final String testedVar = instanceofMatcher.group(1);
            final String boundVar = instanceofMatcher.group(2);
            final int[] scope = findInstanceofGuardedScope(codeOnly, instanceofMatcher.end());
            if (scope != null) {
                scanEnumVarToStringInRange(
                        codeOnly, scope[0], scope[1], testedVar, boundVar, displayPath, reportedLines, violations);
            }
        }

        final Matcher enumDeclMatcher = ENUM_DECL_PATTERN.matcher(codeOnly);
        while (enumDeclMatcher.find()) {
            final String enumVar = enumDeclMatcher.group(1);
            final int[] scope = findEnclosingBlockOrMethodBody(codeOnly, enumDeclMatcher.end());
            if (scope != null) {
                scanEnumVarToStringInRange(
                        codeOnly, scope[0], scope[1], enumVar, null, displayPath, reportedLines, violations);
            }
        }
    }

    private static void scanEnumVarToStringInRange(
            final String codeOnly,
            final int start,
            final int end,
            final String var1,
            final String var2,
            final String displayPath,
            final Set<Integer> reportedLines,
            final List<String> violations) {
        final String identPattern =
                var2 != null ? "(?:" + Pattern.quote(var1) + "|" + Pattern.quote(var2) + ")" : Pattern.quote(var1);
        final Pattern usage = Pattern.compile("\\b" + identPattern + "\\s*\\.\\s*toString\\s*\\(\\s*\\)"
                + "|\\bString\\s*\\.\\s*valueOf\\s*\\(\\s*" + identPattern + "\\s*\\)");
        final Matcher m = usage.matcher(codeOnly);
        m.region(start, end);
        while (m.find()) {
            final int line = lineNumber(codeOnly, m.start());
            if (reportedLines.add(line)) {
                violations.add(
                        "Raw Enum.toString() / String.valueOf(enum) call in decoder (use HistoryEnumValueEncoder) at "
                                + displayPath
                                + ":"
                                + line);
            }
        }
    }

    private static int[] findInstanceofGuardedScope(final String codeOnly, final int fromIndex) {
        int i = fromIndex;
        final int len = codeOnly.length();
        while (i < len && Character.isWhitespace(codeOnly.charAt(i))) {
            i++;
        }
        if (i >= len) {
            return null;
        }
        if (codeOnly.charAt(i) == '?') {
            final int start = i + 1;
            int parenDepth = 0;
            int braceDepth = 0;
            for (int j = start; j < len; j++) {
                final char c = codeOnly.charAt(j);
                if (c == '(') {
                    parenDepth++;
                } else if (c == ')') {
                    if (parenDepth == 0) {
                        return new int[] {start, j};
                    }
                    parenDepth--;
                } else if (c == '{') {
                    braceDepth++;
                } else if (c == '}') {
                    if (braceDepth == 0) {
                        return new int[] {start, j};
                    }
                    braceDepth--;
                } else if ((c == ':' || c == ';') && parenDepth == 0 && braceDepth == 0) {
                    return new int[] {start, j};
                }
            }
            return new int[] {start, len};
        }

        // Advance past the enclosing `if (...)` condition closing parenthesis if present.
        int parenDepth = 0;
        while (i < len) {
            final char c = codeOnly.charAt(i);
            if (c == '(') {
                parenDepth++;
            } else if (c == ')') {
                if (parenDepth == 0) {
                    i++;
                    break;
                }
                parenDepth--;
            } else if (c == ';' || c == '{' || c == '}') {
                break;
            }
            i++;
        }
        while (i < len && Character.isWhitespace(codeOnly.charAt(i))) {
            i++;
        }
        if (i >= len) {
            return null;
        }
        if (codeOnly.charAt(i) == '{') {
            final int end = findMatchingDelimiter(codeOnly, i, '{', '}');
            return end > i ? new int[] {i + 1, end} : null;
        }
        final int semi = codeOnly.indexOf(';', i);
        return semi > i ? new int[] {i, semi} : null;
    }

    private static int[] findEnclosingBlockOrMethodBody(final String codeOnly, final int fromIndex) {
        final int len = codeOnly.length();
        // Check if we're inside a parameter list `(...)` followed by `{ ... }`.
        int parenDepth = 0;
        for (int i = fromIndex; i < len; i++) {
            final char c = codeOnly.charAt(i);
            if (c == '(') {
                parenDepth++;
            } else if (c == ')') {
                if (parenDepth == 0) {
                    int j = i + 1;
                    while (j < len && codeOnly.charAt(j) != '{' && codeOnly.charAt(j) != ';') {
                        j++;
                    }
                    if (j < len && codeOnly.charAt(j) == '{') {
                        final int end = findMatchingDelimiter(codeOnly, j, '{', '}');
                        if (end > j) {
                            return new int[] {j + 1, end};
                        }
                    }
                    break;
                }
                parenDepth--;
            } else if (c == '{' || c == '}' || c == ';') {
                break;
            }
        }
        // Otherwise find the enclosing `{ ... }` block containing `fromIndex`.
        int depth = 0;
        int openBrace = -1;
        for (int i = fromIndex - 1; i >= 0; i--) {
            final char c = codeOnly.charAt(i);
            if (c == '}') {
                depth++;
            } else if (c == '{') {
                if (depth == 0) {
                    openBrace = i;
                    break;
                }
                depth--;
            }
        }
        if (openBrace < 0) {
            return null;
        }
        final int closeBrace = findMatchingDelimiter(codeOnly, openBrace, '{', '}');
        return closeBrace > openBrace ? new int[] {openBrace + 1, closeBrace} : null;
    }

    private static int findMatchingDelimiter(
            final String text, final int openIndex, final char openChar, final char closeChar) {
        int depth = 0;
        for (int i = openIndex; i < text.length(); i++) {
            final char c = text.charAt(i);
            if (c == openChar) {
                depth++;
            } else if (c == closeChar) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static void scanUnguardedStringValueOfInEncodeValueToken(
            final String codeOnly, final String displayPath, final List<String> violations) {
        final Matcher callMatcher = ENCODE_VALUE_TOKEN_CALL_PATTERN.matcher(codeOnly);
        while (callMatcher.find()) {
            final int openParen = callMatcher.end() - 1;
            final int closeParen = findMatchingDelimiter(codeOnly, openParen, '(', ')');
            if (closeParen <= openParen) {
                continue;
            }
            final int[] enclosingBlock = findEnclosingBlockOrMethodBody(codeOnly, callMatcher.start());
            final int scopeStart = enclosingBlock != null ? Math.max(0, enclosingBlock[0] - 200) : 0;
            final int scopeEnd = enclosingBlock != null ? enclosingBlock[1] : codeOnly.length();
            final Set<String> primitiveNumericVars =
                    collectPrimitiveNumericVars(codeOnly, scopeStart, callMatcher.start());

            final Matcher directMatcher = STRING_VALUE_OF_IDENT_PATTERN.matcher(codeOnly);
            directMatcher.region(openParen + 1, closeParen);
            while (directMatcher.find()) {
                final String arg = directMatcher.group(1);
                if (!primitiveNumericVars.contains(arg)) {
                    violations.add("Unguarded String.valueOf("
                            + arg
                            + ") in HistoryVocabulary.encodeValueToken(...) at "
                            + displayPath
                            + ":"
                            + lineNumber(codeOnly, directMatcher.start()));
                }
            }

            final Map<String, String> preAssignedNonNumeric = collectPreAssignedNonNumericStringValueOfVars(
                    codeOnly, scopeStart, callMatcher.start(), primitiveNumericVars);
            if (!preAssignedNonNumeric.isEmpty()) {
                final String argsSlice = codeOnly.substring(openParen + 1, closeParen);
                for (final Map.Entry<String, String> entry : preAssignedNonNumeric.entrySet()) {
                    if (Pattern.compile("\\b" + Pattern.quote(entry.getKey()) + "\\b")
                            .matcher(argsSlice)
                            .find()) {
                        violations.add("Unguarded String.valueOf("
                                + entry.getValue()
                                + ") passed via '"
                                + entry.getKey()
                                + "' to HistoryVocabulary.encodeValueToken(...) at "
                                + displayPath
                                + ":"
                                + lineNumber(codeOnly, callMatcher.start()));
                    }
                }
            }
        }
    }

    private static Set<String> collectPrimitiveNumericVars(final String codeOnly, final int start, final int end) {
        final Set<String> vars = new LinkedHashSet<>();
        final Matcher m = PRIMITIVE_NUMERIC_DECL_PATTERN.matcher(codeOnly);
        m.region(Math.max(0, start), Math.min(codeOnly.length(), end));
        while (m.find()) {
            vars.add(m.group(1));
        }
        return vars;
    }

    private static Map<String, String> collectPreAssignedNonNumericStringValueOfVars(
            final String codeOnly, final int start, final int end, final Set<String> primitiveNumericVars) {
        final Map<String, String> assigned = new LinkedHashMap<>();
        final Matcher m = LOCAL_STRING_VALUE_OF_ASSIGN_PATTERN.matcher(codeOnly);
        m.region(Math.max(0, start), Math.min(codeOnly.length(), end));
        while (m.find()) {
            final String localVar = m.group(1);
            final String argVar = m.group(2);
            if (!primitiveNumericVars.contains(argVar)) {
                assigned.put(localVar, argVar);
            }
        }
        return assigned;
    }

    private static void checkValueTokenMatches(
            final Matcher matcher,
            final boolean constantRef,
            final Map<String, String> constants,
            final String source,
            final String displayPath,
            final HistoryVocabulary vocabulary,
            final List<String> violations) {
        while (matcher.find()) {
            final String token = matcher.group(1);
            final String value = constantRef ? constants.get(token) : token;
            if (value == null || value.isBlank()) {
                continue;
            }
            if (vocabulary.valueToken(value).isEmpty()) {
                violations.add("Undeclared HistoryVocabulary value token '"
                        + value
                        + "' at "
                        + displayPath
                        + ":"
                        + lineNumber(source, matcher.start()));
            }
        }
    }

    private static boolean isExcludedHistoryString(final String code) {
        return code.startsWith("history.move.") || NON_DEGRADATION_HISTORY_STRINGS.contains(code);
    }

    private static void checkTargetMatches(
            final Matcher matcher,
            final boolean constantRef,
            final Map<String, String> constants,
            final String source,
            final String displayPath,
            final HistoryVocabulary vocabulary,
            final List<String> violations) {
        while (matcher.find()) {
            final String token = matcher.group(1);
            final String value = constantRef ? constants.get(token) : token;
            if (value == null || value.isBlank()) {
                continue;
            }
            if (vocabulary.target(value).isEmpty()) {
                violations.add("Undeclared HistoryTarget type '"
                        + value
                        + "' at "
                        + displayPath
                        + ":"
                        + lineNumber(source, matcher.start()));
            }
        }
    }

    private static void checkPropertyMatches(
            final Matcher matcher,
            final boolean constantRef,
            final Map<String, String> constants,
            final String source,
            final String displayPath,
            final HistoryVocabulary vocabulary,
            final List<String> violations) {
        while (matcher.find()) {
            final String token = matcher.group(1);
            final String value = constantRef ? constants.get(token) : token;
            if (value == null || value.isBlank()) {
                continue;
            }
            if (vocabulary.property(value).isEmpty()) {
                violations.add("Undeclared HistoryChange property '"
                        + value
                        + "' at "
                        + displayPath
                        + ":"
                        + lineNumber(source, matcher.start()));
            }
        }
    }

    private static Map<String, String> extractStringConstants(final String source) {
        final Map<String, String> constants = new LinkedHashMap<>();
        final Matcher matcher = STRING_CONSTANT_PATTERN.matcher(source);
        while (matcher.find()) {
            constants.put(matcher.group(1), matcher.group(2));
        }
        return constants;
    }

    private static int lineNumber(final String text, final int offset) {
        int line = 1;
        for (int i = 0; i < offset && i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }

    private static String stripJavaCommentsPreservingLines(final String source) {
        return stripJavaCommentsPreservingLines(source, false);
    }

    private static String stripJavaCommentsAndLiteralsPreservingLines(final String source) {
        return stripJavaCommentsPreservingLines(source, true);
    }

    private static String stripJavaCommentsPreservingLines(final String source, final boolean stripLiterals) {
        final StringBuilder out = new StringBuilder(source.length());
        boolean inTextBlock = false;
        boolean inString = false;
        boolean inChar = false;
        boolean inLineComment = false;
        boolean inBlockComment = false;
        final int len = source.length();
        for (int i = 0; i < len; i++) {
            final char c = source.charAt(i);
            final char next = i + 1 < len ? source.charAt(i + 1) : '\0';
            final char next2 = i + 2 < len ? source.charAt(i + 2) : '\0';
            if (inLineComment) {
                if (c == '\n') {
                    inLineComment = false;
                    out.append('\n');
                } else {
                    out.append(' ');
                }
            } else if (inBlockComment) {
                if (c == '*' && next == '/') {
                    inBlockComment = false;
                    out.append("  ");
                    i++;
                } else {
                    out.append(c == '\n' ? '\n' : ' ');
                }
            } else if (inTextBlock) {
                if (c == '\\' && i + 1 < len) {
                    out.append(stripLiterals ? (c == '\n' ? '\n' : ' ') : c);
                    out.append(stripLiterals ? (next == '\n' ? '\n' : ' ') : next);
                    i++;
                } else if (c == '"' && next == '"' && next2 == '"') {
                    inTextBlock = false;
                    out.append(stripLiterals ? "   " : "\"\"\"");
                    i += 2;
                } else {
                    out.append(stripLiterals ? (c == '\n' ? '\n' : ' ') : c);
                }
            } else if (inString) {
                if (c == '\\' && i + 1 < len) {
                    out.append(stripLiterals ? ' ' : c);
                    out.append(stripLiterals ? (next == '\n' ? '\n' : ' ') : next);
                    i++;
                } else if (c == '"') {
                    inString = false;
                    out.append(stripLiterals ? ' ' : c);
                } else {
                    out.append(stripLiterals ? (c == '\n' ? '\n' : ' ') : c);
                }
            } else if (inChar) {
                if (c == '\\' && i + 1 < len) {
                    out.append(stripLiterals ? ' ' : c);
                    out.append(stripLiterals ? (next == '\n' ? '\n' : ' ') : next);
                    i++;
                } else if (c == '\'') {
                    inChar = false;
                    out.append(stripLiterals ? ' ' : c);
                } else {
                    out.append(stripLiterals ? (c == '\n' ? '\n' : ' ') : c);
                }
            } else if (c == '/' && next == '/') {
                inLineComment = true;
                out.append("  ");
                i++;
            } else if (c == '/' && next == '*') {
                inBlockComment = true;
                out.append("  ");
                i++;
            } else if (c == '"' && next == '"' && next2 == '"') {
                inTextBlock = true;
                out.append(stripLiterals ? "   " : "\"\"\"");
                i += 2;
            } else if (c == '"') {
                inString = true;
                out.append(stripLiterals ? ' ' : c);
            } else if (c == '\'') {
                inChar = true;
                out.append(stripLiterals ? ' ' : c);
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    @Test
    void swingDecodersAndEditorSwingHistoryDomainsMatchSharedHistoryVocabulary() throws IOException {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();

        for (final String targetType : SwingUndoDecoderRegistry.declaredTier2TargetTypes()) {
            assertTrue(
                    vocabulary.target(targetType).isPresent(),
                    "Swing Tier-2 target missing from HistoryVocabulary: " + targetType);
        }
        for (final String property : SwingUndoDecoderRegistry.declaredTier2Properties()) {
            assertTrue(
                    vocabulary.property(property).isPresent(),
                    "Swing Tier-2 property missing from HistoryVocabulary: " + property);
        }
        for (final String code : SwingUndoDecoderRegistry.declaredDiagnosticCodes()) {
            assertTrue(
                    vocabulary.degradation(code).isPresent(),
                    "Swing diagnostic code missing from HistoryVocabulary: " + code);
        }

        final Set<String> swingDomains = new LinkedHashSet<>();
        swingDomains.add(SwingUndoDomainClassifier.UNKNOWN_DOMAIN);
        swingDomains.add(SwingUndoDomainClassifier.COMPOUND_DOMAIN);
        swingDomains.add(SwingUndoDomainClassifier.BRIDGE_DOMAIN);
        swingDomains.add(SwingUndoDomainClassifier.MANAGER_DOMAIN);

        final Path swingJson = Path.of("../compatibility/cubism/verification-src/editor-swing-history.json");
        assertTrue(
                Files.isRegularFile(swingJson), "Missing editor-swing-history.json at " + swingJson.toAbsolutePath());
        final JsonNode root = RuntimeJson.strict().readTree(Files.readString(swingJson));
        for (final JsonNode selector : root.path("selectors")) {
            final String alias = selector.path("base").path("alias").asText("");
            if (!alias.isEmpty()) {
                final String domain = SwingUndoDomainClassifier.domainForAlias(alias);
                if (domain != null) {
                    swingDomains.add(domain);
                }
            }
        }
        assertEquals(16, swingDomains.size(), "Expected all 16 SWING.* domains from editor-swing-history.json");
        for (final String domain : swingDomains) {
            assertTrue(
                    vocabulary.target(domain).isPresent(),
                    "SWING Tier-1 domain target missing from HistoryVocabulary: " + domain);
        }
    }

    @Test
    void everyAllowlistedPropertyInPropertyUndoDecoderExistsInCatalog() {
        final Set<String> catalogProperties = SemanticHistoryOperationCatalog.properties();
        for (final String allowlisted : PropertyUndoDecoder.allowlistedProperties()) {
            assertTrue(
                    catalogProperties.contains(allowlisted),
                    "PropertyUndoDecoder allowlist entry is not declared in SemanticHistoryOperationCatalog: "
                            + allowlisted);
        }
    }

    @Test
    void everyCatalogedPairHasExplicitNativeHistoryOperationDisposition() {
        assertTrue(
                EXPECTED_UNMAPPED_OPERATION_PAIRS.isEmpty(), "Implicit unmapped operation allowlist must remain empty");
        assertTrue(
                NativeHistoryOperationCatalog.instance().isLoaded(),
                "Declarative editor-history-operations.json catalog must load cleanly");
        for (final SemanticHistoryOperationCatalog.Descriptor descriptor :
                SemanticHistoryOperationCatalog.descriptors()) {
            final String key = descriptor.targetType() + "." + descriptor.property();
            final HistoryChange.Operation changeOp = "translation".equals(descriptor.property())
                    ? HistoryChange.Operation.MOVE
                    : HistoryChange.Operation.SET;
            final Optional<CubismOperation> declared = NativeHistoryOperationCatalog.instance()
                    .operationForProperty(descriptor.targetType(), changeOp, descriptor.property());
            assertTrue(
                    declared.isPresent(),
                    "Cataloged pair is missing an explicit entry in editor-history-operations.json: " + key);
            final HistoryEditContext.Kind scope;
            if (descriptor.supports(HistoryEditContext.Kind.OBJECT)) {
                scope = HistoryEditContext.Kind.OBJECT;
            } else if (descriptor.supports(HistoryEditContext.Kind.DEFAULT_FORM)) {
                scope = HistoryEditContext.Kind.DEFAULT_FORM;
            } else {
                scope = descriptor.supportedScopes().iterator().next();
            }
            final HistoryTarget target = "DOCUMENT".equals(descriptor.targetType())
                    ? new HistoryTarget("DOCUMENT", Optional.empty(), Optional.empty())
                    : new HistoryTarget(descriptor.targetType(), Optional.of("obj-1"), Optional.of("Obj 1"));
            final Optional<String> before =
                    changeOp == HistoryChange.Operation.MOVE ? Optional.empty() : Optional.of("before");
            final Optional<String> after = Optional.of("after");
            final HistoryEntryDetail detail = new HistoryEntryDetail(
                    "Edit",
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(new HistoryChange(
                            changeOp,
                            Optional.of(0),
                            Optional.of(descriptor.property()),
                            before,
                            after,
                            new HistoryEditContext(scope, Optional.empty(), List.of()))),
                    Optional.empty(),
                    Optional.empty());

            final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(detail);
            if (EXPLICIT_GENERIC_FALLBACK_PAIRS.contains(key)) {
                assertEquals(
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        declared.orElseThrow(),
                        "Explicit fallback pair must declare EXECUTE_EDITOR_COMMAND: " + key);
                assertEquals(
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        resolution.operation(),
                        "Expected explicit conservative generic fallback for " + key);
            } else {
                assertNotEquals(
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        resolution.operation(),
                        "Cataloged pair lacks a typed CubismOperation mapping in NativeHistoryOperations: " + key);
            }
        }
    }

    @Test
    void artPathSelectorsAreIncludedInRequiredHistoryContractSets() {
        assertTrue(EditorHistorySemanticSelectorContract.PART_MEMBERSHIP_REQUIRED_ALIASES.contains(
                "cubism.editor-model.art-path-source.class"));
        assertTrue(EditorHistorySemanticSelectorContract.BASIC_DATA_REQUIRED_ALIASES.contains(
                "cubism.editor-model.art-path-source.class"));
        assertTrue(EditorHistorySemanticSelectorContract.KEYFORM_GRID_REQUIRED_ALIASES.contains(
                "cubism.editor-model.art-path-source.class"));
        assertTrue(EditorHistorySemanticSelectorContract.ART_PATH_FORM_REQUIRED_ALIASES.contains(
                "cubism.editor-history.semantic.art-path-form.source"));
        assertTrue(EditorHistorySemanticSelectorContract.ART_PATH_FORM_REQUIRED_ALIASES.containsAll(Set.of(
                "cubism.editor-model.drawable-form.multiply-color",
                "cubism.editor-model.drawable-form.screen-color",
                "cubism.editor-model.art-path-point.width",
                "cubism.editor-model.art-path-point.opacity",
                "cubism.editor-model.art-path-point.color",
                "cubism.editor-model.art-path-point.corner",
                "cubism.editor-model.float-color.alpha")));
        assertTrue(EditorHistorySemanticSelectorContract.BASIC_DATA_ART_PATH_REQUIRED_ALIASES.contains(
                "cubism.editor-history.semantic.basic-data.art-path.class"));
        assertTrue(EditorHistorySemanticSelectorContract.REQUIRED_ALIASES.containsAll(
                EditorHistorySemanticSelectorContract.ART_PATH_FORM_REQUIRED_ALIASES));
        assertTrue(EditorHistorySemanticSelectorContract.REQUIRED_ALIASES.containsAll(
                EditorHistorySemanticSelectorContract.BASIC_DATA_ART_PATH_REQUIRED_ALIASES));
    }

    @Test
    void newlyMappedSemanticOperationsResolveAsExpected() {
        assertMapped("ART_MESH", "culling", HistoryChange.Operation.SET, CubismOperation.UPDATE_DRAWABLE_PROPERTIES);
        assertMapped("GLUE", "intensity", HistoryChange.Operation.SET, CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertMapped("GLUE", "drawableA", HistoryChange.Operation.SET, CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertMapped("GLUE", "drawableB", HistoryChange.Operation.SET, CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertMapped("ART_PATH", "translation", HistoryChange.Operation.MOVE, CubismOperation.MOVE_DRAWABLE);
        assertMapped("ART_PATH", "opacity", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_OPACITY);
        assertMapped("ART_PATH", "drawOrder", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_DRAW_ORDER);
        assertMapped(
                "ART_PATH",
                "controlPointPositions",
                HistoryChange.Operation.SET,
                CubismOperation.SET_ART_PATH_CONTROL_POINTS);
        assertMapped(
                "ART_PATH",
                "controlPointWidths",
                HistoryChange.Operation.SET,
                CubismOperation.SET_ART_PATH_CONTROL_POINTS);
        assertMapped(
                "ART_PATH",
                "controlPointOpacities",
                HistoryChange.Operation.SET,
                CubismOperation.SET_ART_PATH_CONTROL_POINTS);
        assertMapped(
                "ART_PATH",
                "controlPointColors",
                HistoryChange.Operation.SET,
                CubismOperation.SET_ART_PATH_CONTROL_POINTS);
        assertMapped(
                "ART_PATH",
                "controlPointCorners",
                HistoryChange.Operation.SET,
                CubismOperation.SET_ART_PATH_CONTROL_POINTS);
        assertMapped("ART_PATH", "visible", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_VISIBLE);
        assertMapped("ART_PATH", "locked", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_LOCKED);
        assertMapped("ART_PATH", "name", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_NAME);
        assertMapped("ART_PATH", "id", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_ID);
        assertMapped("ART_PATH", "brushGuid", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_BRUSH_GUID);
        assertMapped("ART_PATH", "curveType", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_CURVE_TYPE);
        assertMapped(
                "ART_PATH", "lineAlignment", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_LINE_ALIGNMENT);
        assertMapped("ART_PATH", "divNum", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_DIV_NUM);
        assertMapped(
                "ART_PATH", "multiplyColor", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_MULTIPLY_COLOR);
        assertMapped("ART_PATH", "screenColor", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_SCREEN_COLOR);
        assertMapped(
                "ART_PATH",
                "colorComposition",
                HistoryChange.Operation.SET,
                CubismOperation.SET_ART_PATH_COLOR_COMPOSITION);
        assertMapped("ART_PATH", "userData", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_USER_DATA);
        assertMapped(
                "ART_PATH", "clippingMasks", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_CLIPPING_MASKS);

        assertMapped("ART_PATH_BRUSH", "name", HistoryChange.Operation.SET, CubismOperation.UPDATE_ART_PATH_BRUSH);
        assertMapped(
                "ART_PATH_BRUSH",
                "drawingCurveType",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_ART_PATH_BRUSH);
        assertMapped(
                "ART_PATH_BRUSH",
                "widthCoefficient",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_ART_PATH_BRUSH);

        for (final String aliasProp : List.of(
                "name",
                "visible",
                "locked",
                "referenceObjectGuid",
                "useOffscreen",
                "invertClippingMask",
                "colorComposition",
                "alphaComposition")) {
            assertMapped("ALIAS", aliasProp, HistoryChange.Operation.SET, CubismOperation.UPDATE_ALIAS_PROPERTIES);
        }

        for (final String targetType :
                List.of("ART_MESH", "ART_PATH", "WARP_DEFORMER", "ROTATION_DEFORMER", "PART", "GLUE")) {
            assertMapped(targetType, "keyforms", HistoryChange.Operation.SET, CubismOperation.BIND_PARAMETER);
            assertMappedWithValues(
                    targetType,
                    "keyforms",
                    HistoryChange.Operation.SET,
                    Optional.of("0"),
                    Optional.of("2"),
                    CubismOperation.BIND_PARAMETER);
            assertMappedWithValues(
                    targetType,
                    "keyforms",
                    HistoryChange.Operation.SET,
                    Optional.of("2"),
                    Optional.of("0"),
                    CubismOperation.UNBIND_PARAMETER);
            assertMappedWithValues(
                    targetType,
                    "keyforms",
                    HistoryChange.Operation.SET,
                    Optional.of("2"),
                    Optional.of("3"),
                    CubismOperation.CREATE_PARAMETER_BINDING_POINT);
            assertMappedWithValues(
                    targetType,
                    "keyforms",
                    HistoryChange.Operation.SET,
                    Optional.of("3"),
                    Optional.of("1"),
                    CubismOperation.DELETE_PARAMETER_BINDING_POINT);
            assertMappedWithValues(
                    targetType,
                    "keyforms",
                    HistoryChange.Operation.SET,
                    Optional.of("3"),
                    Optional.of("3"),
                    CubismOperation.MOVE_PARAMETER_BINDING_POINT);
        }

        assertMapped("MODEL_IMAGE", "item", HistoryChange.Operation.ADD, CubismOperation.REGISTER_MODEL_IMAGE);
        assertMapped("MODEL_IMAGE", "item", HistoryChange.Operation.REMOVE, CubismOperation.UPDATE_MODEL_TEXTURES);
        assertMapped("MODEL_IMAGE_INPUT", "item", HistoryChange.Operation.ADD, CubismOperation.BIND_MODEL_IMAGE);
        assertMapped(
                "MODEL_IMAGE_INPUT", "item", HistoryChange.Operation.REMOVE, CubismOperation.UPDATE_MODEL_TEXTURES);
        assertMapped("DEFORM_PATH", "controller", HistoryChange.Operation.ADD, CubismOperation.CREATE_DEFORM_PATH);
        assertMapped("DEFORM_PATH", "controller", HistoryChange.Operation.REMOVE, CubismOperation.DELETE_DEFORM_PATH);
        assertMapped("DEFORM_PATH", "controller", HistoryChange.Operation.SET, CubismOperation.UPDATE_DEFORM_PATH);
        assertMapped(
                "ANIMATION_SCENE",
                "parameterBookmark",
                HistoryChange.Operation.SET,
                CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS);
        assertMapped(
                "ANIMATION_PARAMETER_BOOKMARK",
                "bookmarkTitle",
                HistoryChange.Operation.SET,
                CubismOperation.RENAME_ANIMATION_PARAMETER_BOOKMARK);
        assertMapped(
                "ANIMATION_PARAMETER_BOOKMARK",
                "bookmarkParameters",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_ANIMATION_PARAMETER_BOOKMARK_PARAMETERS);
        assertMapped(
                "ANIMATION_PARAMETER_BOOKMARK",
                "bookmarkPosition",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_ANIMATION_PARAMETER_BOOKMARK_POSITION);
        assertMapped(
                "ANIMATION_PARAMETER_BOOKMARK",
                "bookmarkOrder",
                HistoryChange.Operation.SET,
                CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK);
        assertMapped(
                "ANIMATION_PARAMETER_BOOKMARK",
                "bookmarkCopy",
                HistoryChange.Operation.SET,
                CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS);
        assertMapped(
                "ANIMATION_PARAMETER_BOOKMARK",
                "item",
                HistoryChange.Operation.ADD,
                CubismOperation.CREATE_ANIMATION_PARAMETER_BOOKMARK);
        assertMapped(
                "ANIMATION_PARAMETER_BOOKMARK",
                "item",
                HistoryChange.Operation.REMOVE,
                CubismOperation.DELETE_ANIMATION_PARAMETER_BOOKMARK);
        assertMapped(
                "ANIMATION_PARAMETER_BOOKMARK_TRACK",
                "bookmarkTrackOrder",
                HistoryChange.Operation.SET,
                CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK_TRACK);
        assertMapped("ANIMATION_SCENE", "scene", HistoryChange.Operation.SET, CubismOperation.UPDATE_ANIMATION_SCENE);
        assertMapped(
                "DRAWABLE_MORPH_TARGET",
                "item",
                HistoryChange.Operation.ADD,
                CubismOperation.CREATE_DRAWABLE_MORPH_KEYFORM);
        assertMapped(
                "DRAWABLE_MORPH_TARGET",
                "item",
                HistoryChange.Operation.REMOVE,
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING);
        assertMapped(
                "WARP_MORPH_TARGET", "item", HistoryChange.Operation.ADD, CubismOperation.CREATE_WARP_MORPH_KEYFORM);
        assertMapped(
                "WARP_MORPH_TARGET",
                "item",
                HistoryChange.Operation.REMOVE,
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING);
        assertMapped(
                "ROTATION_MORPH_TARGET",
                "item",
                HistoryChange.Operation.ADD,
                CubismOperation.CREATE_ROTATION_MORPH_KEYFORM);
        assertMapped(
                "ROTATION_MORPH_TARGET",
                "item",
                HistoryChange.Operation.REMOVE,
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING);

        // Previously omitted 15 core properties
        assertMapped("ART_MESH", "name", HistoryChange.Operation.SET, CubismOperation.UPDATE_DRAWABLE_PROPERTIES);
        assertMapped("ART_MESH", "id", HistoryChange.Operation.SET, CubismOperation.UPDATE_DRAWABLE_PROPERTIES);
        assertMapped("ART_MESH", "labelColor", HistoryChange.Operation.SET, CubismOperation.UPDATE_DRAWABLE_PROPERTIES);
        assertMapped("PART", "visible", HistoryChange.Operation.SET, CubismOperation.UPDATE_PART_PROPERTIES);
        assertMapped("PART", "locked", HistoryChange.Operation.SET, CubismOperation.UPDATE_PART_PROPERTIES);
        assertMapped("GLUE", "name", HistoryChange.Operation.SET, CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertMapped("GLUE", "id", HistoryChange.Operation.SET, CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertMapped("GLUE", "visible", HistoryChange.Operation.SET, CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertMapped("GLUE", "locked", HistoryChange.Operation.SET, CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertMapped("WARP_DEFORMER", "name", HistoryChange.Operation.SET, CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "WARP_DEFORMER",
                "multiplyColor",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "WARP_DEFORMER",
                "screenColor",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "ROTATION_DEFORMER", "name", HistoryChange.Operation.SET, CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "ROTATION_DEFORMER",
                "multiplyColor",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "ROTATION_DEFORMER",
                "screenColor",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);

        // PR #1046 properties
        assertMapped(
                "WARP_DEFORMER",
                "autoYureConfig",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_AUTO_YURE_BINDING);
        assertMapped("AUTO_YURE", "config", HistoryChange.Operation.SET, CubismOperation.UPDATE_AUTO_YURE_BINDING);
        assertMapped(
                "WARP_DEFORMER",
                "originalShape",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "WARP_DEFORMER",
                "originalShape",
                HistoryChange.Operation.ADD,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "WARP_DEFORMER",
                "originalShape",
                HistoryChange.Operation.REMOVE,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "ROTATION_DEFORMER",
                "originalShape",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "ROTATION_DEFORMER",
                "originalShape",
                HistoryChange.Operation.ADD,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "ROTATION_DEFORMER",
                "originalShape",
                HistoryChange.Operation.REMOVE,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "DEFORMER", "originalShape", HistoryChange.Operation.SET, CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "DEFORMER", "originalShape", HistoryChange.Operation.ADD, CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "DEFORMER",
                "originalShape",
                HistoryChange.Operation.REMOVE,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "AUTO_FACE_DEFORMER",
                "sliderValue",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "MORPH_TARGET", "keyValue", HistoryChange.Operation.SET, CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM);
        assertMapped(
                "MORPH_TARGET",
                "baseParameterMap",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING);
        assertMapped(
                "FORM_ANIMATION", "frame", HistoryChange.Operation.SET, CubismOperation.UPDATE_ANIMATION_ATTRIBUTE);
        assertMapped(
                "FORM_ANIMATION", "frames", HistoryChange.Operation.SET, CubismOperation.UPDATE_ANIMATION_ATTRIBUTE);
        assertMapped(
                "TEXTURE_ATLAS", "atlasLayout", HistoryChange.Operation.SET, CubismOperation.UPDATE_MODEL_TEXTURES);
        assertMapped(
                "BLEND_SHAPE_BINDING",
                "weight",
                HistoryChange.Operation.ADD,
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING);
        assertMapped(
                "BLEND_SHAPE_BINDING",
                "weight",
                HistoryChange.Operation.REMOVE,
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING);

        // Declarative BasicDataUndoDecoder activated operations
        assertMapped("ART_MESH", "clippingMasks", HistoryChange.Operation.SET, CubismOperation.REPLACE_CLIP_MASKS);
        assertMapped("ALIAS", "clippingMasks", HistoryChange.Operation.SET, CubismOperation.REPLACE_CLIP_MASKS);
        assertMapped("PART", "useOffscreen", HistoryChange.Operation.SET, CubismOperation.UPDATE_PART_COMPOSITING);
        assertMapped("PART", "clippingMasks", HistoryChange.Operation.SET, CubismOperation.UPDATE_PART_COMPOSITING);
        assertMapped(
                "PART", "enableDrawOrderGroup", HistoryChange.Operation.SET, CubismOperation.UPDATE_PART_COMPOSITING);

        // Native decoder channels registered to prevent EXECUTE_EDITOR_COMMAND fallback
        assertMapped("ART_MESH", "selection", HistoryChange.Operation.SET, CubismOperation.CHANGE_SELECTION);
        assertMapped("ART_MESH", "vertexSelection", HistoryChange.Operation.SET, CubismOperation.CHANGE_SELECTION);
        assertMapped("ART_MESH", "uvs", HistoryChange.Operation.SET, CubismOperation.REPLACE_DRAWABLE_GEOMETRY);
        assertMapped(
                "TRACK", "formEditEffect", HistoryChange.Operation.SET, CubismOperation.UPDATE_ANIMATION_ATTRIBUTE);
        assertMapped(
                "PARAMETER", "paramType", HistoryChange.Operation.SET, CubismOperation.UPDATE_PARAMETER_DEFINITION);

        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
        final Set<HistoryChange.Operation> expectedSetAddRemove =
                Set.of(HistoryChange.Operation.SET, HistoryChange.Operation.ADD, HistoryChange.Operation.REMOVE);
        assertEquals(
                expectedSetAddRemove,
                Set.copyOf(vocabulary.target("LEGACY_UI_EDIT").orElseThrow().operations()),
                "LEGACY_UI_EDIT operations must match SwingLegacyUiUndoDecoder output");
        assertEquals(
                expectedSetAddRemove,
                Set.copyOf(vocabulary.property("legacyUiState").orElseThrow().operations()),
                "legacyUiState operations must match SwingLegacyUiUndoDecoder output");
        assertEquals(
                expectedSetAddRemove,
                Set.copyOf(
                        vocabulary.target("BLEND_SHAPE_BINDING").orElseThrow().operations()),
                "BLEND_SHAPE_BINDING operations must match editor-history-operations.json");
        assertEquals(
                expectedSetAddRemove,
                Set.copyOf(vocabulary.target("DEFORM_PATH").orElseThrow().operations()),
                "DEFORM_PATH operations must match editor-history-operations.json");
        assertEquals(
                expectedSetAddRemove,
                Set.copyOf(vocabulary.target("MORPH_TEXTURE").orElseThrow().operations()),
                "MORPH_TEXTURE operations must match SwingMorphEditorUndoDecoder output");
        assertEquals(
                expectedSetAddRemove,
                Set.copyOf(vocabulary.property("originalShape").orElseThrow().operations()),
                "originalShape operations must match DeformerToolUndoDecoder output");
        assertEquals(
                Set.of(HistoryChange.Operation.ADD, HistoryChange.Operation.REMOVE),
                Set.copyOf(vocabulary.property("textureIndex").orElseThrow().operations()),
                "textureIndex operations must match SwingMorphEditorUndoDecoder output");
    }

    @Test
    void closureRuleCatalogMatchesSharedHistoryVocabularyAndOperations() {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
        final NativeHistoryClosureRuleCatalog catalog = NativeHistoryClosureRuleCatalog.instance();
        assertTrue(catalog.isLoaded(), "Declarative editor-history-closure-rules.json catalog must load cleanly");
        assertFalse(catalog.rules().isEmpty(), "Closure rule catalog must declare rules");
        for (final NativeHistoryClosureRuleCatalog.ClosureRule rule : catalog.rules()) {
            assertTrue(
                    vocabulary.target(rule.targetType()).isPresent(),
                    "Closure rule target missing from HistoryVocabulary: " + rule.id() + " -> " + rule.targetType());
            assertTrue(
                    vocabulary.property(rule.property()).isPresent(),
                    "Closure rule property missing from HistoryVocabulary: " + rule.id() + " -> " + rule.property());
            assertMapped(rule.targetType(), rule.property(), HistoryChange.Operation.SET, rule.operation());
            for (final String allowedType : rule.allowedTargetTypes()) {
                assertTrue(
                        vocabulary.target(allowedType).isPresent(),
                        "Closure rule allowedTargetType missing from HistoryVocabulary: "
                                + rule.id()
                                + " -> "
                                + allowedType);
                final HistoryEntryDetail allowedDetail = new HistoryEntryDetail(
                        "Edit",
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(new HistoryTarget(allowedType, Optional.of("id-1"), Optional.of("Name"))),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of(rule.property()),
                                Optional.empty(),
                                Optional.empty(),
                                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                        Optional.empty(),
                        Optional.of(GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO_CLASSIFIED));
                final NativeHistoryOperations.Resolution resolved = NativeHistoryOperations.resolve(allowedDetail);
                assertNotEquals(
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        resolved.operation(),
                        "Allowed closure target "
                                + allowedType
                                + "."
                                + rule.property()
                                + " must map to a concrete semantic operation");
                assertEquals(
                        Optional.of("id-1"),
                        resolved.subjectId(),
                        "Allowed closure target " + allowedType + "." + rule.property() + " must preserve subjectId");
            }
        }
    }

    @Test
    void allSevenControllableLabelColorTargetsResolveToConcreteUpdatePropertiesOperations() {
        assertMapped("ART_MESH", "labelColor", HistoryChange.Operation.SET, CubismOperation.UPDATE_DRAWABLE_PROPERTIES);
        assertMapped("ART_PATH", "labelColor", HistoryChange.Operation.SET, CubismOperation.UPDATE_DRAWABLE_PROPERTIES);
        assertMapped("ALIAS", "labelColor", HistoryChange.Operation.SET, CubismOperation.UPDATE_ALIAS_PROPERTIES);
        assertMapped("PART", "labelColor", HistoryChange.Operation.SET, CubismOperation.UPDATE_PART_PROPERTIES);
        assertMapped("GLUE", "labelColor", HistoryChange.Operation.SET, CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertMapped(
                "WARP_DEFORMER", "labelColor", HistoryChange.Operation.SET, CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "ROTATION_DEFORMER",
                "labelColor",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);
    }

    @Test
    void everyNativeDecoderEmittedPropertyChannelIsRegisteredInSemanticAndOperationCatalogs() throws IOException {
        final NativeHistoryOperationCatalog operationCatalog = NativeHistoryOperationCatalog.instance();
        assertTrue(operationCatalog.isLoaded(), "Declarative editor-history-operations.json catalog must load cleanly");

        final List<String> violations = new ArrayList<>();

        // 1. Audit all declarative BasicDataFieldCatalog field lists against their target types.
        final Map<String, List<BasicDataFieldSpec>> basicDataTargetFields = new LinkedHashMap<>();
        basicDataTargetFields.put("ART_MESH", BasicDataFieldCatalog.ART_MESH_FIELDS);
        basicDataTargetFields.put("ART_PATH", BasicDataFieldCatalog.ART_PATH_FIELDS);
        basicDataTargetFields.put("WARP_DEFORMER", BasicDataFieldCatalog.WARP_FIELDS);
        basicDataTargetFields.put("ROTATION_DEFORMER", BasicDataFieldCatalog.ROTATION_FIELDS);
        basicDataTargetFields.put("PART", BasicDataFieldCatalog.PART_FIELDS);
        basicDataTargetFields.put("GLUE", BasicDataFieldCatalog.GLUE_FIELDS);
        basicDataTargetFields.put("ALIAS", BasicDataFieldCatalog.ALIAS_FIELDS);
        basicDataTargetFields.put("ART_PATH_BRUSH", BasicDataFieldCatalog.ART_PATH_BRUSH_FIELDS);
        basicDataTargetFields.put("SCENE", BasicDataFieldCatalog.SCENE_BASIC_FIELDS);
        basicDataTargetFields.put("TRACK", BasicDataFieldCatalog.TRACK_BASIC_FIELDS);
        for (final Map.Entry<String, List<BasicDataFieldSpec>> entry : basicDataTargetFields.entrySet()) {
            for (final BasicDataFieldSpec spec : entry.getValue()) {
                verifyRegisteredChannel(
                        "basicdata/BasicDataFieldCatalog.java",
                        entry.getKey(),
                        HistoryChange.Operation.SET,
                        spec.property(),
                        operationCatalog,
                        violations);
            }
        }
        for (final BasicDataFieldSpec spec : BasicDataFieldCatalog.SCENE_SELECTION_FIELDS) {
            verifyRegisteredChannel(
                    "basicdata/BasicDataFieldCatalog.java",
                    "SCENE",
                    HistoryChange.Operation.SET,
                    spec.property(),
                    operationCatalog,
                    violations);
        }

        // 2. Audit explicit (file, targetType, operation, property) channels emitted by non-Swing decoders.
        final Map<String, List<DecodedPropertyChannel>> auditedDecoderChannels = auditedNativeDecoderChannels();
        for (final Map.Entry<String, List<DecodedPropertyChannel>> entry : auditedDecoderChannels.entrySet()) {
            for (final DecodedPropertyChannel channel : entry.getValue()) {
                verifyRegisteredChannel(
                        entry.getKey(),
                        channel.targetType(),
                        channel.operation(),
                        channel.property(),
                        operationCatalog,
                        violations);
            }
        }

        // 3. Statically scan all non-Swing decoder sources to ensure no emitted property bypasses audit or catalog.
        final Path decoderRoot = Path.of("src/main/java/dev/turboism/adapter/cubism/editor/history/decoder");
        assertTrue(Files.isDirectory(decoderRoot), "Missing decoder source root: " + decoderRoot.toAbsolutePath());
        final Set<String> catalogProperties = SemanticHistoryOperationCatalog.properties();
        final Set<String> basicDataCatalogProperties = new LinkedHashSet<>();
        for (final List<BasicDataFieldSpec> specs : basicDataTargetFields.values()) {
            for (final BasicDataFieldSpec spec : specs) {
                basicDataCatalogProperties.add(spec.property());
            }
        }
        for (final BasicDataFieldSpec spec : BasicDataFieldCatalog.SCENE_SELECTION_FIELDS) {
            basicDataCatalogProperties.add(spec.property());
        }

        int scannedFiles = 0;
        try (Stream<Path> stream = Files.walk(decoderRoot)) {
            final List<Path> javaFiles = stream.filter(path -> path.toString().endsWith(".java"))
                    .sorted()
                    .toList();
            for (final Path file : javaFiles) {
                final String fileName = file.getFileName().toString();
                if (fileName.startsWith("Swing")
                        || fileName.equals("SemanticHistoryOperationCatalog.java")
                        || fileName.equals("PropertyUndoDecoder.java")
                        || fileName.equals("SemanticHistoryDetailFactory.java")
                        || fileName.equals("NativeHistoryDomainCatalog.java")) {
                    continue;
                }
                scannedFiles++;
                final String relativePath =
                        decoderRoot.relativize(file).toString().replace('\\', '/');
                final String stripped =
                        stripJavaCommentsPreservingLines(Files.readString(file, StandardCharsets.UTF_8));
                final Set<String> emittedProperties = extractDecoderEmittedProperties(stripped);
                final Set<String> auditedPropsForFile = new LinkedHashSet<>();
                if ("basicdata/BasicDataFieldCatalog.java".equals(relativePath)) {
                    auditedPropsForFile.addAll(basicDataCatalogProperties);
                } else {
                    for (final DecodedPropertyChannel channel :
                            auditedDecoderChannels.getOrDefault(relativePath, List.of())) {
                        auditedPropsForFile.add(channel.property());
                    }
                }
                for (final String prop : emittedProperties) {
                    if (!catalogProperties.contains(prop)) {
                        violations.add("Decoder "
                                + relativePath
                                + " emits property '"
                                + prop
                                + "' which is missing from SemanticHistoryOperationCatalog");
                    }
                    if (!auditedPropsForFile.contains(prop)) {
                        violations.add(
                                "Decoder "
                                        + relativePath
                                        + " emits unaudited property '"
                                        + prop
                                        + "'; register its (targetType, property) channel in auditedNativeDecoderChannels()"
                                        + " and ensure SemanticHistoryOperationCatalog + editor-history-operations.json cover it");
                    }
                }
            }
        }
        assertTrue(scannedFiles > 0, "Expected to scan non-Swing history decoder source files");
        assertTrue(
                violations.isEmpty(),
                "Found native decoder property channels missing from SemanticHistoryOperationCatalog"
                        + " or editor-history-operations.json:\n  - "
                        + String.join("\n  - ", violations));
    }

    private record DecodedPropertyChannel(String targetType, HistoryChange.Operation operation, String property) {}

    private static Map<String, List<DecodedPropertyChannel>> auditedNativeDecoderChannels() {
        final Map<String, List<DecodedPropertyChannel>> channels = new LinkedHashMap<>();
        channels.put(
                "BasicDataUndoDecoder.java",
                List.of(
                        new DecodedPropertyChannel("TRACK", HistoryChange.Operation.SET, "formAnimation"),
                        new DecodedPropertyChannel("TRACK", HistoryChange.Operation.SET, "formEditEffect"),
                        new DecodedPropertyChannel("ART_MESH", HistoryChange.Operation.SET, "meshTopology"),
                        new DecodedPropertyChannel("ART_MESH", HistoryChange.Operation.SET, "uvs"),
                        new DecodedPropertyChannel("ART_MESH", HistoryChange.Operation.SET, "culling")));
        channels.put(
                "DeformerToolUndoDecoder.java",
                List.of(
                        new DecodedPropertyChannel("AUTO_FACE_DEFORMER", HistoryChange.Operation.SET, "sliderValue"),
                        new DecodedPropertyChannel("AUTO_YURE", HistoryChange.Operation.SET, "config"),
                        new DecodedPropertyChannel("WARP_DEFORMER", HistoryChange.Operation.SET, "autoYureConfig"),
                        new DecodedPropertyChannel("WARP_DEFORMER", HistoryChange.Operation.SET, "originalShape"),
                        new DecodedPropertyChannel("ROTATION_DEFORMER", HistoryChange.Operation.SET, "originalShape"),
                        new DecodedPropertyChannel("DEFORMER", HistoryChange.Operation.SET, "originalShape")));
        channels.put(
                "DirectControllableSourceUndoDecoder.java",
                List.of(
                        new DecodedPropertyChannel("ART_MESH", HistoryChange.Operation.SET, "visible"),
                        new DecodedPropertyChannel("ART_MESH", HistoryChange.Operation.SET, "locked"),
                        new DecodedPropertyChannel("ART_PATH", HistoryChange.Operation.SET, "visible"),
                        new DecodedPropertyChannel("ART_PATH", HistoryChange.Operation.SET, "locked"),
                        new DecodedPropertyChannel("WARP_DEFORMER", HistoryChange.Operation.SET, "visible"),
                        new DecodedPropertyChannel("WARP_DEFORMER", HistoryChange.Operation.SET, "locked"),
                        new DecodedPropertyChannel("ROTATION_DEFORMER", HistoryChange.Operation.SET, "visible"),
                        new DecodedPropertyChannel("ROTATION_DEFORMER", HistoryChange.Operation.SET, "locked"),
                        new DecodedPropertyChannel("PART", HistoryChange.Operation.SET, "visible"),
                        new DecodedPropertyChannel("PART", HistoryChange.Operation.SET, "locked"),
                        new DecodedPropertyChannel("GLUE", HistoryChange.Operation.SET, "visible"),
                        new DecodedPropertyChannel("GLUE", HistoryChange.Operation.SET, "locked"),
                        new DecodedPropertyChannel("ALIAS", HistoryChange.Operation.SET, "visible"),
                        new DecodedPropertyChannel("ALIAS", HistoryChange.Operation.SET, "locked")));
        channels.put(
                "FormAnimationUndoDecoder.java",
                List.of(
                        new DecodedPropertyChannel("FORM_ANIMATION", HistoryChange.Operation.SET, "frame"),
                        new DecodedPropertyChannel("FORM_ANIMATION", HistoryChange.Operation.SET, "frames")));
        channels.put(
                "GenericUndoableDecoder.java",
                List.of(
                        new DecodedPropertyChannel("DOCUMENT", HistoryChange.Operation.SET, "selection"),
                        new DecodedPropertyChannel("DOCUMENT", HistoryChange.Operation.SET, "genericUndo")));
        channels.put(
                "KeyFormGridUndoDecoder.java",
                List.of(
                        new DecodedPropertyChannel("ART_MESH", HistoryChange.Operation.SET, "keyforms"),
                        new DecodedPropertyChannel("ART_MESH", HistoryChange.Operation.SET, "keyformBindings"),
                        new DecodedPropertyChannel("ART_PATH", HistoryChange.Operation.SET, "keyforms"),
                        new DecodedPropertyChannel("ART_PATH", HistoryChange.Operation.SET, "keyformBindings"),
                        new DecodedPropertyChannel("WARP_DEFORMER", HistoryChange.Operation.SET, "keyforms"),
                        new DecodedPropertyChannel("WARP_DEFORMER", HistoryChange.Operation.SET, "keyformBindings"),
                        new DecodedPropertyChannel("ROTATION_DEFORMER", HistoryChange.Operation.SET, "keyforms"),
                        new DecodedPropertyChannel("ROTATION_DEFORMER", HistoryChange.Operation.SET, "keyformBindings"),
                        new DecodedPropertyChannel("PART", HistoryChange.Operation.SET, "keyforms"),
                        new DecodedPropertyChannel("PART", HistoryChange.Operation.SET, "keyformBindings"),
                        new DecodedPropertyChannel("GLUE", HistoryChange.Operation.SET, "keyforms"),
                        new DecodedPropertyChannel("GLUE", HistoryChange.Operation.SET, "keyformBindings")));
        channels.put(
                "ListUndoDecoder.java",
                List.of(
                        new DecodedPropertyChannel("ART_MESH", HistoryChange.Operation.MOVE, "translation"),
                        new DecodedPropertyChannel("ART_PATH", HistoryChange.Operation.MOVE, "translation"),
                        new DecodedPropertyChannel("WARP_DEFORMER", HistoryChange.Operation.MOVE, "translation"),
                        new DecodedPropertyChannel("ROTATION_DEFORMER", HistoryChange.Operation.MOVE, "translation")));
        channels.put(
                "MeshEditorUndoDecoder.java",
                List.of(new DecodedPropertyChannel("EDITABLE_MESH", HistoryChange.Operation.SET, "meshGeometry")));
        channels.put(
                "MorphTargetUndoDecoder.java",
                List.of(
                        new DecodedPropertyChannel("MORPH_TARGET", HistoryChange.Operation.SET, "parameterGuid"),
                        new DecodedPropertyChannel("MORPH_TARGET", HistoryChange.Operation.SET, "keyValue"),
                        new DecodedPropertyChannel("MORPH_TARGET", HistoryChange.Operation.SET, "baseParameterMap")));
        channels.put(
                "NativeSelectionProjection.java",
                List.of(
                        new DecodedPropertyChannel("ART_MESH", HistoryChange.Operation.SET, "selection"),
                        new DecodedPropertyChannel("ART_MESH", HistoryChange.Operation.SET, "vertexSelection")));
        channels.put(
                "ParameterBookmarkUndoDecoder.java",
                List.of(
                        new DecodedPropertyChannel(
                                "ANIMATION_PARAMETER_BOOKMARK_TRACK",
                                HistoryChange.Operation.SET,
                                "bookmarkTrackOrder"),
                        new DecodedPropertyChannel(
                                "ANIMATION_PARAMETER_BOOKMARK", HistoryChange.Operation.SET, "bookmarkCopy"),
                        new DecodedPropertyChannel(
                                "ANIMATION_PARAMETER_BOOKMARK", HistoryChange.Operation.SET, "bookmarkOrder"),
                        new DecodedPropertyChannel(
                                "ANIMATION_PARAMETER_BOOKMARK", HistoryChange.Operation.SET, "bookmarkTitle"),
                        new DecodedPropertyChannel(
                                "ANIMATION_PARAMETER_BOOKMARK", HistoryChange.Operation.SET, "bookmarkParameters"),
                        new DecodedPropertyChannel(
                                "ANIMATION_PARAMETER_BOOKMARK", HistoryChange.Operation.SET, "bookmarkPosition")));
        channels.put(
                "ParameterSnapshotUndoDecoder.java",
                List.of(
                        new DecodedPropertyChannel("PARAMETER", HistoryChange.Operation.SET, "id"),
                        new DecodedPropertyChannel("PARAMETER", HistoryChange.Operation.SET, "name"),
                        new DecodedPropertyChannel("PARAMETER", HistoryChange.Operation.SET, "description"),
                        new DecodedPropertyChannel("PARAMETER", HistoryChange.Operation.SET, "defaultValue"),
                        new DecodedPropertyChannel("PARAMETER", HistoryChange.Operation.SET, "minValue"),
                        new DecodedPropertyChannel("PARAMETER", HistoryChange.Operation.SET, "maxValue"),
                        new DecodedPropertyChannel("PARAMETER", HistoryChange.Operation.SET, "repeat"),
                        new DecodedPropertyChannel("PARAMETER", HistoryChange.Operation.SET, "combined"),
                        new DecodedPropertyChannel("PARAMETER", HistoryChange.Operation.SET, "parentGroupGuid"),
                        new DecodedPropertyChannel("PARAMETER", HistoryChange.Operation.SET, "decimalPlaces"),
                        new DecodedPropertyChannel("PARAMETER", HistoryChange.Operation.SET, "snapEpsilon"),
                        new DecodedPropertyChannel("PARAMETER", HistoryChange.Operation.SET, "paramType"),
                        new DecodedPropertyChannel("PARAMETER_GROUP", HistoryChange.Operation.SET, "id"),
                        new DecodedPropertyChannel("PARAMETER_GROUP", HistoryChange.Operation.SET, "name"),
                        new DecodedPropertyChannel("PARAMETER_GROUP", HistoryChange.Operation.SET, "description"),
                        new DecodedPropertyChannel("PARAMETER_GROUP", HistoryChange.Operation.SET, "parentGroupGuid"),
                        new DecodedPropertyChannel("PARAMETER_GROUP", HistoryChange.Operation.SET, "childGuids"),
                        new DecodedPropertyChannel("PARAMETER_GROUP", HistoryChange.Operation.SET, "folderIsOpened"),
                        new DecodedPropertyChannel("PARAMETER_GROUP", HistoryChange.Operation.SET, "labelColor")));
        channels.put(
                "SelectionUndoDecoder.java",
                List.of(new DecodedPropertyChannel("DOCUMENT", HistoryChange.Operation.SET, "selection")));
        channels.put(
                "TextureAtlasUpdateUndoDecoder.java",
                List.of(new DecodedPropertyChannel("TEXTURE_ATLAS", HistoryChange.Operation.SET, "atlasLayout")));
        return channels;
    }

    private static void verifyRegisteredChannel(
            final String sourceFile,
            final String targetType,
            final HistoryChange.Operation operation,
            final String property,
            final NativeHistoryOperationCatalog operationCatalog,
            final List<String> violations) {
        final String channelId = "(" + targetType + ", " + operation + ", " + property + ")";
        if (SemanticHistoryOperationCatalog.descriptor(targetType, property).isEmpty()) {
            violations.add(sourceFile + " emits " + channelId + " missing from SemanticHistoryOperationCatalog");
        }
        final Optional<CubismOperation> mapped = operationCatalog.operationForProperty(targetType, operation, property);
        if (mapped.isEmpty()) {
            violations.add(sourceFile + " emits " + channelId + " missing from editor-history-operations.json");
        } else if (!EXPLICIT_GENERIC_FALLBACK_PAIRS.contains(targetType + "." + property)
                && mapped.orElseThrow() == CubismOperation.EXECUTE_EDITOR_COMMAND) {
            violations.add(sourceFile
                    + " emits "
                    + channelId
                    + " mapped to EXECUTE_EDITOR_COMMAND without explicit fallback waiver");
        }
    }

    private static final Pattern DECODER_HISTORY_CHANGE_SET_MOVE_LITERAL = Pattern.compile(
            "new\\s+(?:[a-zA-Z0-9_.]+\\.)?HistoryChange\\s*\\(\\s*(?:HistoryChange\\.Operation\\.)?(?:SET|MOVE)\\s*,"
                    + "\\s*[^,]+,\\s*Optional\\.of\\s*\\(\\s*\"([a-zA-Z][a-zA-Z0-9_]*)\"\\s*\\)");

    private static final Pattern DECODER_HISTORY_CHANGE_SET_MOVE_CONST = Pattern.compile(
            "new\\s+(?:[a-zA-Z0-9_.]+\\.)?HistoryChange\\s*\\(\\s*(?:HistoryChange\\.Operation\\.)?(?:SET|MOVE)\\s*,"
                    + "\\s*[^,]+,\\s*Optional\\.of\\s*\\(\\s*([A-Z][A-Z0-9_]*)\\s*\\)");

    private static final Pattern DECODER_HISTORY_CHANGE_TERNARY_CONST = Pattern.compile(
            "new\\s+(?:[a-zA-Z0-9_.]+\\.)?HistoryChange\\s*\\(\\s*(?:HistoryChange\\.Operation\\.)?(?:SET|MOVE)\\s*,"
                    + "\\s*[^,]+,\\s*Optional\\.of\\s*\\([^?]+\\?\\s*([A-Z][A-Z0-9_]*)\\s*:\\s*([A-Z][A-Z0-9_]*)\\s*\\)");

    private static final Pattern DECODER_DETAIL_FACTORY_SET_LITERAL = Pattern.compile(
            "SemanticHistoryDetailFactory\\.set\\s*\\(\\s*[^,]+,\\s*[^,]+,\\s*[^,]+,\\s*\"([a-zA-Z][a-zA-Z0-9_]*)\"");

    private static final Pattern DECODER_DETAIL_FACTORY_SET_CONST = Pattern.compile(
            "SemanticHistoryDetailFactory\\.set\\s*\\(\\s*[^,]+,\\s*[^,]+,\\s*[^,]+,\\s*([A-Z][A-Z0-9_]*)\\s*,");

    private static final Pattern DECODER_ADD_CHANGE_IF_DIFFERENT_LITERAL =
            Pattern.compile("addChangeIfDifferent\\s*\\(\\s*[^,]+,\\s*\"([a-zA-Z][a-zA-Z0-9_]*)\"");

    private static final Pattern DECODER_COMPARE_BOOLEAN_LITERAL =
            Pattern.compile("compareBoolean\\s*\\((?:[^,]+,){1,3}\\s*\"([a-zA-Z][a-zA-Z0-9_]*)\"");

    private static final Pattern DECODER_COMPARE_TYPED_LITERAL = Pattern.compile(
            "compare(?:String|Float|Int|NullableGuid|GuidList)\\s*\\(\\s*[^,]+,\\s*[^,]+,\\s*[^,]+,\\s*\"([a-zA-Z][a-zA-Z0-9_]*)\"");

    private static final Pattern DECODER_SET_CHANGE_LITERAL =
            Pattern.compile("\\bsetChange\\s*\\(\\s*\"([a-zA-Z][a-zA-Z0-9_]*)\"");

    private static final Pattern DECODER_SET_CHANGE_CONST =
            Pattern.compile("\\bsetChange\\s*\\(\\s*([A-Z][A-Z0-9_]*)\\s*,");

    private static final Pattern DECODER_BASIC_DATA_FIELD_LITERAL =
            Pattern.compile("(?:\\bfield|new\\s+BasicDataFieldSpec)\\s*\\(\\s*\"([a-zA-Z][a-zA-Z0-9_]*)\"\\s*,");

    private static Set<String> extractDecoderEmittedProperties(final String strippedSource) {
        final Map<String, String> constants = extractStringConstants(strippedSource);
        final Set<String> emitted = new LinkedHashSet<>();
        collectLiteralGroup(HISTORY_CHANGE_SET_LITERAL_PATTERN, strippedSource, emitted);
        collectConstantGroup(HISTORY_CHANGE_SET_CONST_PATTERN, strippedSource, constants, emitted);
        collectLiteralGroup(DECODER_HISTORY_CHANGE_SET_MOVE_LITERAL, strippedSource, emitted);
        collectConstantGroup(DECODER_HISTORY_CHANGE_SET_MOVE_CONST, strippedSource, constants, emitted);
        final Matcher ternaryMatcher = DECODER_HISTORY_CHANGE_TERNARY_CONST.matcher(strippedSource);
        while (ternaryMatcher.find()) {
            final String left = constants.get(ternaryMatcher.group(1));
            final String right = constants.get(ternaryMatcher.group(2));
            if (left != null) {
                emitted.add(left);
            }
            if (right != null) {
                emitted.add(right);
            }
        }
        collectLiteralGroup(DECODER_DETAIL_FACTORY_SET_LITERAL, strippedSource, emitted);
        collectConstantGroup(DECODER_DETAIL_FACTORY_SET_CONST, strippedSource, constants, emitted);
        collectLiteralGroup(DECODER_ADD_CHANGE_IF_DIFFERENT_LITERAL, strippedSource, emitted);
        collectLiteralGroup(DECODER_COMPARE_BOOLEAN_LITERAL, strippedSource, emitted);
        collectLiteralGroup(DECODER_COMPARE_TYPED_LITERAL, strippedSource, emitted);
        collectLiteralGroup(DECODER_SET_CHANGE_LITERAL, strippedSource, emitted);
        collectConstantGroup(DECODER_SET_CHANGE_CONST, strippedSource, constants, emitted);
        collectLiteralGroup(DECODER_BASIC_DATA_FIELD_LITERAL, strippedSource, emitted);
        return emitted;
    }

    private static void collectLiteralGroup(final Pattern pattern, final String source, final Set<String> out) {
        final Matcher matcher = pattern.matcher(source);
        while (matcher.find()) {
            out.add(matcher.group(1));
        }
    }

    private static void collectConstantGroup(
            final Pattern pattern, final String source, final Map<String, String> constants, final Set<String> out) {
        final Matcher matcher = pattern.matcher(source);
        while (matcher.find()) {
            final String value = constants.get(matcher.group(1));
            if (value != null) {
                out.add(value);
            }
        }
    }

    private static void assertMapped(
            final String targetType,
            final String property,
            final HistoryChange.Operation op,
            final CubismOperation expected) {
        final Optional<String> before = op == HistoryChange.Operation.MOVE ? Optional.empty() : Optional.of("before");
        assertMappedWithValues(targetType, property, op, before, Optional.of("after"), expected);
    }

    private static void assertMappedWithValues(
            final String targetType,
            final String property,
            final HistoryChange.Operation op,
            final Optional<String> before,
            final Optional<String> after,
            final CubismOperation expected) {
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of("id-1"), Optional.of("Name"))),
                List.of(new HistoryChange(
                        op,
                        Optional.of(0),
                        Optional.of(property),
                        before,
                        after,
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.empty());
        final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(detail);
        assertEquals(expected, resolution.operation(), targetType + "." + property);
        assertEquals(
                expected == CubismOperation.EXECUTE_EDITOR_COMMAND ? Optional.empty() : Optional.of("id-1"),
                resolution.subjectId(),
                targetType + "." + property);
    }

    @Test
    void editorHistoryOperationsCombinationRulesAreValidCommutativeAndCoverFineGrainedPropertyFamilies()
            throws IOException {
        final NativeHistoryOperationCatalog catalog = NativeHistoryOperationCatalog.instance();
        assertTrue(catalog.isLoaded(), "editor-history-operations.json must load cleanly");

        final Path jsonPath = Path.of("src/main/resources/dev/turboism/adapter/cubism/editor-history-operations.json");
        final JsonNode root = RuntimeJson.strict().readTree(Files.readString(jsonPath, StandardCharsets.UTF_8));

        // 1. Every declared operation family, combination rule, and single-target property mapping references valid
        // enums
        final JsonNode familiesNode = root.path("operationFamilies");
        assertTrue(familiesNode.isArray() && !familiesNode.isEmpty(), "operationFamilies must be non-empty");
        final Set<String> declaredFamilies = new LinkedHashSet<>();
        for (final JsonNode familyNode : familiesNode) {
            final String name = familyNode.path("name").asText("");
            assertFalse(name.isBlank(), "Operation family name must be non-blank");
            assertTrue(declaredFamilies.add(name), "Duplicate operation family: " + name);
            if (!familyNode.path("collapseTo").isMissingNode()
                    && !familyNode.path("collapseTo").isNull()) {
                CubismOperation.valueOf(familyNode.path("collapseTo").asText());
            }
            final JsonNode membersNode = familyNode.path("members");
            assertTrue(membersNode.isArray() && !membersNode.isEmpty(), "Empty members in family " + name);
            for (final JsonNode memberNode : membersNode) {
                CubismOperation.valueOf(memberNode.asText());
            }
        }
        assertEquals(declaredFamilies, catalog.operationFamilies().keySet());

        final JsonNode rulesNode = root.path("combinationRules");
        assertTrue(rulesNode.isArray() && !rulesNode.isEmpty(), "combinationRules must be non-empty");
        for (final JsonNode ruleNode : rulesNode) {
            final String kind = ruleNode.path("kind").asText("");
            if ("PAIR".equals(kind)) {
                final CubismOperation first =
                        CubismOperation.valueOf(ruleNode.path("first").asText());
                final CubismOperation second =
                        CubismOperation.valueOf(ruleNode.path("second").asText());
                assertNotEquals(first, second, "PAIR rule must reference two distinct operations");
                CubismOperation.valueOf(ruleNode.path("result").asText());
            } else if ("FAMILY_WITH_OPERATION".equals(kind)) {
                final String family = ruleNode.path("family").asText("");
                assertTrue(declaredFamilies.contains(family), "Unknown family in combination rule: " + family);
                CubismOperation.valueOf(ruleNode.path("operation").asText());
                if (!ruleNode.path("preserveFamilyMember").asBoolean(false)) {
                    CubismOperation.valueOf(ruleNode.path("result").asText());
                }
            } else {
                throw new AssertionError("Unknown combination rule kind: " + kind);
            }
        }

        final Map<String, CubismOperation> singleTargetProps = catalog.singleTargetPropertyOperations();
        assertFalse(singleTargetProps.isEmpty(), "singleTargetPropertyOperations must be non-empty");

        // 2. Commutativity across all CubismOperation pairs (context-agnostic and per target type)
        final List<String> targetTypeContexts = new ArrayList<>();
        targetTypeContexts.add(null);
        targetTypeContexts.addAll(singleTargetProps.keySet());
        final CubismOperation[] allOps = CubismOperation.values();
        for (final String targetType : targetTypeContexts) {
            for (final CubismOperation left : allOps) {
                for (final CubismOperation right : allOps) {
                    assertEquals(
                            catalog.combineOperations(left, right, targetType),
                            catalog.combineOperations(right, left, targetType),
                            "Native combineOperations must be commutative for (" + left + ", " + right + ", "
                                    + targetType + ")");
                    assertEquals(
                            catalog.combineCompoundOperations(left, right, targetType),
                            catalog.combineCompoundOperations(right, left, targetType),
                            "Compound combineCompoundOperations must be commutative for (" + left + ", " + right + ", "
                                    + targetType + ")");
                }
            }
        }

        // 3. Completeness: all fine-grained ART_PATH, PART, ART_MESH, DEFORMER, and PARAMETER_GROUP property
        // operations in JSON are covered
        final Set<CubismOperation> artPathOps = new LinkedHashSet<>();
        final Set<CubismOperation> partPropertyOps = new LinkedHashSet<>();
        final Set<CubismOperation> artMeshPropertyOps = new LinkedHashSet<>();
        final Set<CubismOperation> deformerPropertyOps = new LinkedHashSet<>();
        final Set<CubismOperation> parameterGroupPropertyOps = new LinkedHashSet<>();
        for (final JsonNode propNode : root.path("propertyOperations")) {
            final String targetType = propNode.path("targetType").asText("");
            final String changeOp = propNode.path("changeOperation").asText("");
            if (!"SET".equals(changeOp)) {
                continue;
            }
            final CubismOperation op =
                    CubismOperation.valueOf(propNode.path("operation").asText());
            if ("ART_PATH".equals(targetType) && op.name().startsWith("SET_ART_PATH_")) {
                artPathOps.add(op);
            } else if ("PART".equals(targetType)
                    && (op == CubismOperation.SET_PART_NAME
                            || op == CubismOperation.SET_PART_OPACITY
                            || op == CubismOperation.UPDATE_PART_COMPOSITING
                            || op == CubismOperation.UPDATE_PART_PROPERTIES)) {
                partPropertyOps.add(op);
            } else if ("ART_MESH".equals(targetType)
                    && (op == CubismOperation.SET_DRAWABLE_VISIBLE
                            || op == CubismOperation.SET_DRAWABLE_LOCKED
                            || op == CubismOperation.SET_DRAWABLE_OPACITY
                            || op == CubismOperation.SET_DRAWABLE_COLOR
                            || op == CubismOperation.REPLACE_CLIP_MASKS
                            || op == CubismOperation.UPDATE_DRAWABLE_PROPERTIES)) {
                artMeshPropertyOps.add(op);
            } else if (("WARP_DEFORMER".equals(targetType) || "ROTATION_DEFORMER".equals(targetType))
                    && (op == CubismOperation.SET_DEFORMER_VISIBLE
                            || op == CubismOperation.SET_DEFORMER_LOCKED
                            || op == CubismOperation.SET_DEFORMER_OPACITY
                            || op == CubismOperation.UPDATE_DEFORMER_PROPERTIES)) {
                deformerPropertyOps.add(op);
            } else if ("PARAMETER_GROUP".equals(targetType)
                    && (op == CubismOperation.MANAGE_PARAMETER_GROUPS
                            || op == CubismOperation.SET_PARAMETER_GROUP_DESCRIPTION
                            || op == CubismOperation.RENAME_PARAMETER_GROUP
                            || op == CubismOperation.SET_PARAMETER_GROUP_LABEL_COLOR)) {
                parameterGroupPropertyOps.add(op);
            }
        }
        assertEquals(
                18, artPathOps.size(), "Expected all 18 SET_ART_PATH_* operations in editor-history-operations.json");
        assertEquals(
                partPropertyOps,
                catalog.operationFamilies().get("PART_PROPERTIES").members(),
                "PART_PROPERTIES family must match propertyOperations");
        assertEquals(
                artMeshPropertyOps,
                catalog.operationFamilies().get("DRAWABLE_PROPERTIES").members(),
                "DRAWABLE_PROPERTIES family must match propertyOperations");
        assertEquals(
                deformerPropertyOps,
                catalog.operationFamilies().get("DEFORMER_PROPERTIES").members(),
                "DEFORMER_PROPERTIES family must match propertyOperations");
        assertEquals(
                parameterGroupPropertyOps,
                catalog.operationFamilies().get("PARAMETER_GROUP").members(),
                "PARAMETER_GROUP family must match propertyOperations");
        assertEquals(
                singleTargetProps.keySet(),
                catalog.singleTargetPropertyFamilyMembers().keySet(),
                "singleTargetPropertyFamilyMembers keys must match singleTargetPropertyOperations");
        for (final Map.Entry<String, CubismOperation> entry : singleTargetProps.entrySet()) {
            final Set<CubismOperation> expectedMembers = new LinkedHashSet<>();
            expectedMembers.add(entry.getValue());
            for (final NativeHistoryOperationCatalog.OperationFamily family :
                    catalog.operationFamilies().values()) {
                if (family.collapseTo().filter(entry.getValue()::equals).isPresent()) {
                    expectedMembers.addAll(family.members());
                }
            }
            assertEquals(
                    expectedMembers,
                    catalog.singleTargetPropertyFamilyMembers().get(entry.getKey()),
                    "Precompiled singleTargetPropertyFamilyMembers mismatch for " + entry.getKey());
        }
        for (final CubismOperation op : artPathOps) {
            assertEquals(
                    CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                    catalog.combineOperations(op, CubismOperation.UPDATE_DRAWABLE_PROPERTIES, "ART_PATH"),
                    "Native ART_PATH combination missing for " + op);
            assertEquals(
                    CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                    catalog.combineCompoundOperations(op, CubismOperation.UPDATE_DRAWABLE_PROPERTIES, "ART_PATH"),
                    "Compound ART_PATH combination missing for " + op);
        }
        for (final CubismOperation op : partPropertyOps) {
            assertEquals(
                    CubismOperation.UPDATE_PART_PROPERTIES,
                    catalog.combineOperations(op, CubismOperation.UPDATE_PART_PROPERTIES, "PART"),
                    "Native PART combination missing for " + op);
            assertEquals(
                    CubismOperation.UPDATE_PART_PROPERTIES,
                    catalog.combineCompoundOperations(op, CubismOperation.UPDATE_PART_PROPERTIES, "PART"),
                    "Compound PART combination missing for " + op);
        }
        for (final CubismOperation op : artMeshPropertyOps) {
            assertEquals(
                    CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                    catalog.combineOperations(op, CubismOperation.UPDATE_DRAWABLE_PROPERTIES, "ART_MESH"),
                    "Native ART_MESH combination missing for " + op);
            assertEquals(
                    CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                    catalog.combineCompoundOperations(op, CubismOperation.UPDATE_DRAWABLE_PROPERTIES, "ART_MESH"),
                    "Compound ART_MESH combination missing for " + op);
        }
        for (final CubismOperation op : deformerPropertyOps) {
            assertEquals(
                    CubismOperation.UPDATE_DEFORMER_PROPERTIES,
                    catalog.combineOperations(op, CubismOperation.UPDATE_DEFORMER_PROPERTIES, "WARP_DEFORMER"),
                    "Native WARP_DEFORMER combination missing for " + op);
            assertEquals(
                    CubismOperation.UPDATE_DEFORMER_PROPERTIES,
                    catalog.combineCompoundOperations(op, CubismOperation.UPDATE_DEFORMER_PROPERTIES, "WARP_DEFORMER"),
                    "Compound WARP_DEFORMER combination missing for " + op);
        }
        for (final CubismOperation op : parameterGroupPropertyOps) {
            assertEquals(
                    CubismOperation.MANAGE_PARAMETER_GROUPS,
                    catalog.combineOperations(op, CubismOperation.MANAGE_PARAMETER_GROUPS, "PARAMETER_GROUP"),
                    "Native PARAMETER_GROUP combination missing for " + op);
            assertEquals(
                    CubismOperation.MANAGE_PARAMETER_GROUPS,
                    catalog.combineCompoundOperations(op, CubismOperation.MANAGE_PARAMETER_GROUPS, "PARAMETER_GROUP"),
                    "Compound PARAMETER_GROUP combination missing for " + op);
        }
    }

    @Test
    void propertyFamiliesFoldAllSubPropertyPairsAndSingleTargetParentMergesWhileGuardingCrossTargetEdits() {
        final NativeHistoryOperationCatalog catalog = NativeHistoryOperationCatalog.instance();
        assertTrue(catalog.isLoaded(), "editor-history-operations.json must load cleanly");

        // 1. All distinct pairwise sub-property combinations fold to their family's collapseTo operation
        final Map<String, CubismOperation> familyTargets = Map.of(
                "DEFORMER_PROPERTIES", CubismOperation.UPDATE_DEFORMER_PROPERTIES,
                "DRAWABLE_PROPERTIES", CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                "PART_PROPERTIES", CubismOperation.UPDATE_PART_PROPERTIES,
                "PARAMETER_GROUP", CubismOperation.MANAGE_PARAMETER_GROUPS);
        for (final Map.Entry<String, CubismOperation> entry : familyTargets.entrySet()) {
            final NativeHistoryOperationCatalog.OperationFamily family =
                    catalog.operationFamilies().get(entry.getKey());
            assertEquals(
                    Optional.of(entry.getValue()),
                    family.collapseTo(),
                    "Unexpected collapseTo for family " + entry.getKey());
            for (final CubismOperation first : family.members()) {
                for (final CubismOperation second : family.members()) {
                    if (first == second) {
                        continue;
                    }
                    assertEquals(
                            entry.getValue(),
                            catalog.combineOperations(first, second, null),
                            "Native pairwise fold failed for " + entry.getKey() + ": " + first + " + " + second);
                    assertEquals(
                            entry.getValue(),
                            catalog.combineCompoundOperations(first, second, null),
                            "Compound pairwise fold failed for " + entry.getKey() + ": " + first + " + " + second);
                }
            }
        }

        // 2. Single-target property family members merge with SET_HIERARCHY_PARENT and DETACH_HIERARCHY_PARENT
        final Map<String, String> targetToFamily = Map.of(
                "WARP_DEFORMER", "DEFORMER_PROPERTIES",
                "ROTATION_DEFORMER", "DEFORMER_PROPERTIES",
                "ART_MESH", "DRAWABLE_PROPERTIES",
                "PART", "PART_PROPERTIES");
        for (final Map.Entry<String, String> entry : targetToFamily.entrySet()) {
            final String targetType = entry.getKey();
            final NativeHistoryOperationCatalog.OperationFamily family =
                    catalog.operationFamilies().get(entry.getValue());
            final CubismOperation expectedTopLevel = family.collapseTo().orElseThrow();
            for (final CubismOperation member : family.members()) {
                for (final CubismOperation parentOp :
                        List.of(CubismOperation.SET_HIERARCHY_PARENT, CubismOperation.DETACH_HIERARCHY_PARENT)) {
                    assertEquals(
                            expectedTopLevel,
                            catalog.combineOperations(member, parentOp, targetType),
                            "Native parent merge failed for " + targetType + ": " + member + " + " + parentOp);
                    assertEquals(
                            expectedTopLevel,
                            catalog.combineOperations(parentOp, member, targetType),
                            "Native parent merge failed for " + targetType + ": " + parentOp + " + " + member);
                    assertEquals(
                            expectedTopLevel,
                            catalog.combineCompoundOperations(member, parentOp, targetType),
                            "Compound parent merge failed for " + targetType + ": " + member + " + " + parentOp);
                    assertEquals(
                            expectedTopLevel,
                            catalog.combineCompoundOperations(parentOp, member, targetType),
                            "Compound parent merge failed for " + targetType + ": " + parentOp + " + " + member);
                    assertNull(
                            catalog.combineOperations(member, parentOp, null),
                            "Parent merge must require confirmedSingleTargetType for " + member + " + " + parentOp);
                }
            }
        }

        // Mismatched targetType must not merge property family member with parent operation
        assertNull(catalog.combineOperations(
                CubismOperation.SET_DEFORMER_OPACITY, CubismOperation.SET_HIERARCHY_PARENT, "ART_MESH"));
        assertNull(catalog.combineOperations(
                CubismOperation.SET_DRAWABLE_OPACITY, CubismOperation.SET_HIERARCHY_PARENT, "WARP_DEFORMER"));
        assertNull(catalog.combineOperations(
                CubismOperation.SET_PART_OPACITY, CubismOperation.DETACH_HIERARCHY_PARENT, "ROTATION_DEFORMER"));

        // 3. End-to-end NativeHistoryOperations.resolve parity with SDK write paths
        // Matches SessionDeformerOps.editWarpDeformer: name + opacity + multiplyColor + screenColor + labelColor +
        // parent
        final HistoryEntryDetail warpMultiEdit = parityGroup(
                parityPropertyLeaf("WARP_DEFORMER", "warp-1", "name"),
                parityPropertyLeaf("WARP_DEFORMER", "warp-1", "opacity"),
                parityPropertyLeaf("WARP_DEFORMER", "warp-1", "multiplyColor"),
                parityPropertyLeaf("WARP_DEFORMER", "warp-1", "screenColor"),
                parityPropertyLeaf("WARP_DEFORMER", "warp-1", "labelColor"),
                parityPropertyLeaf("WARP_DEFORMER", "warp-1", "targetDeformer"));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DEFORMER_PROPERTIES, Optional.of("warp-1")),
                NativeHistoryOperations.resolve(warpMultiEdit));

        // Rotation deformer sub-property + detach parent
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DEFORMER_PROPERTIES, Optional.of("rot-1")),
                NativeHistoryOperations.resolve(parityGroup(
                        parityPropertyLeaf("ROTATION_DEFORMER", "rot-1", "opacity"),
                        parityDetachParentLeaf("ROTATION_DEFORMER", "rot-1"))));

        // ArtMesh multi-property + parent change
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(parityGroup(
                        parityPropertyLeaf("ART_MESH", "mesh-1", "opacity"),
                        parityPropertyLeaf("ART_MESH", "mesh-1", "multiplyColor"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(parityGroup(
                        parityPropertyLeaf("ART_MESH", "mesh-1", "opacity"),
                        parityPropertyLeaf("ART_MESH", "mesh-1", "targetDeformer"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(parityGroup(
                        parityPropertyLeaf("ART_MESH", "mesh-1", "screenColor"),
                        parityDetachParentLeaf("ART_MESH", "mesh-1"))));

        // Part multi-property + parent change
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_PART_PROPERTIES, Optional.of("part-1")),
                NativeHistoryOperations.resolve(parityGroup(
                        parityPropertyLeaf("PART", "part-1", "opacity"),
                        parityPropertyLeaf("PART", "part-1", "name"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_PART_PROPERTIES, Optional.of("part-1")),
                NativeHistoryOperations.resolve(parityGroup(
                        parityPropertyLeaf("PART", "part-1", "opacity"),
                        parityPropertyLeaf("PART", "part-1", "targetDeformer"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_PART_PROPERTIES, Optional.of("part-1")),
                NativeHistoryOperations.resolve(parityGroup(
                        parityPropertyLeaf("PART", "part-1", "opacity"), parityDetachParentLeaf("PART", "part-1"))));

        // Matches SessionParameterStructureOps.editParameterGroup: name + labelColor -> MANAGE_PARAMETER_GROUPS
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.MANAGE_PARAMETER_GROUPS, Optional.of("ParamGroup1")),
                NativeHistoryOperations.resolve(parityGroup(
                        parityPropertyLeaf("PARAMETER_GROUP", "ParamGroup1", "name"),
                        parityPropertyLeaf("PARAMETER_GROUP", "ParamGroup1", "labelColor"))));

        // 4. Cross-subject and cross-target negative cases remain conservative EXECUTE_EDITOR_COMMAND
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(parityGroup(
                                parityPropertyLeaf("WARP_DEFORMER", "warp-1", "opacity"),
                                parityPropertyLeaf("WARP_DEFORMER", "warp-2", "targetDeformer")))
                        .operation());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(parityGroup(
                                parityPropertyLeaf("WARP_DEFORMER", "warp-1", "opacity"),
                                parityPropertyLeaf("WARP_DEFORMER", "warp-1", "targetDeformer"),
                                parityPropertyLeaf("WARP_DEFORMER", "warp-2", "visible")))
                        .operation());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(parityGroup(
                                parityPropertyLeaf("ART_MESH", "mesh-1", "opacity"),
                                parityDetachParentLeaf("ART_MESH", "mesh-2")))
                        .operation());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(parityGroup(
                                parityPropertyLeaf("PART", "part-1", "opacity"),
                                parityPropertyLeaf("PART", "part-2", "targetDeformer")))
                        .operation());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(parityGroup(
                                parityPropertyLeaf("WARP_DEFORMER", "shared-id", "opacity"),
                                parityPropertyLeaf("ART_MESH", "shared-id", "targetDeformer")))
                        .operation());

        // 5. Explicit PAIR rule precedence is unaffected by DEFORMER_PROPERTIES
        assertEquals(
                CubismOperation.CREATE_WARP_OPACITY_MORPH_KEYFORM,
                catalog.combineOperations(
                        CubismOperation.CREATE_WARP_MORPH_KEYFORM,
                        CubismOperation.SET_DEFORMER_OPACITY,
                        "WARP_DEFORMER"));
        assertEquals(
                CubismOperation.CREATE_WARP_OPACITY_MORPH_KEYFORM,
                catalog.combineOperations(
                        CubismOperation.SET_DEFORMER_OPACITY,
                        CubismOperation.CREATE_WARP_MORPH_KEYFORM,
                        "WARP_DEFORMER"));
        assertEquals(
                CubismOperation.CREATE_ROTATION_OPACITY_MORPH_KEYFORM,
                catalog.combineOperations(
                        CubismOperation.CREATE_ROTATION_MORPH_KEYFORM,
                        CubismOperation.SET_DEFORMER_OPACITY,
                        "ROTATION_DEFORMER"));
        assertEquals(
                CubismOperation.CREATE_ROTATION_OPACITY_MORPH_KEYFORM,
                catalog.combineOperations(
                        CubismOperation.SET_DEFORMER_OPACITY,
                        CubismOperation.CREATE_ROTATION_MORPH_KEYFORM,
                        "ROTATION_DEFORMER"));
    }

    private static HistoryEntryDetail parityPropertyLeaf(
            final String targetType, final String targetId, final String property) {
        return new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of(targetId), Optional.of(targetId))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(property),
                        Optional.of("before"),
                        Optional.of("after"),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.empty());
    }

    private static HistoryEntryDetail parityDetachParentLeaf(final String targetType, final String targetId) {
        return new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of(targetId), Optional.of(targetId))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("targetDeformer"),
                        Optional.of("parent-1"),
                        Optional.of(""),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.empty());
    }

    private static HistoryEntryDetail parityGroup(final HistoryEntryDetail... children) {
        return new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), children.length, List.of(children), false)),
                Optional.empty());
    }

    @Test
    void parameterBindingPointAndWarpResampleCompositeGroupsFoldAcrossAllPermutationsAndDirections() {
        final NativeHistoryOperationCatalog catalog = NativeHistoryOperationCatalog.instance();
        assertTrue(catalog.isLoaded(), "editor-history-operations.json must load cleanly");

        final NativeHistoryOperationCatalog.OperationFamily bindingPointFamily =
                catalog.operationFamilies().get("PARAMETER_BINDING_POINT");
        assertTrue(bindingPointFamily != null, "Expected PARAMETER_BINDING_POINT operation family");
        assertTrue(
                bindingPointFamily.collapseTo().isEmpty(),
                "PARAMETER_BINDING_POINT must not set collapseTo so create/delete/move stay distinct");
        assertEquals(
                Set.of(
                        CubismOperation.CREATE_PARAMETER_BINDING_POINT,
                        CubismOperation.DELETE_PARAMETER_BINDING_POINT,
                        CubismOperation.MOVE_PARAMETER_BINDING_POINT),
                bindingPointFamily.members());

        // Distinct PARAMETER_BINDING_POINT members must remain conservative (not collapse into each other)
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(groupOf(
                                keyformGridLeaf("ART_MESH", "mesh-1", "2", "3", "1", "1"),
                                keyformGridLeaf("ART_MESH", "mesh-1", "3", "2", "1", "1")))
                        .operation());

        // Path 1: Standard extended-interpolation parameter binding point (CREATE, DELETE, MOVE)
        // Cover commit/redo and undo directions across all 2! = 2 leaf permutations.
        final List<BindingPointCase> bindingPointCases = List.of(
                new BindingPointCase("commit/redo create", "2", "3", CubismOperation.CREATE_PARAMETER_BINDING_POINT),
                new BindingPointCase(
                        "undo create / commit delete", "3", "2", CubismOperation.DELETE_PARAMETER_BINDING_POINT),
                new BindingPointCase("commit/undo/redo move", "3", "3", CubismOperation.MOVE_PARAMETER_BINDING_POINT));
        final HistoryEntryDetail extInterpForward =
                propertyLeaf("EXTENDED_INTERPOLATION", "mesh-1", "extendedInterpolation", "off", "on");
        final HistoryEntryDetail extInterpUndo =
                propertyLeaf("EXTENDED_INTERPOLATION", "mesh-1", "extendedInterpolation", "on", "off");
        final HistoryEntryDetail blendShapeForward =
                propertyLeaf("MORPH_TARGET", "mesh-1", "baseParameterMap", "before", "after");
        final HistoryEntryDetail blendShapeUndo =
                propertyLeaf("MORPH_TARGET", "mesh-1", "baseParameterMap", "after", "before");

        for (final BindingPointCase testCase : bindingPointCases) {
            final HistoryEntryDetail gridLeaf = keyformGridLeaf(
                    "ART_MESH", "mesh-1", testCase.beforeKeyforms(), testCase.afterKeyforms(), "1", "1");

            // Path 1 (2 leaves -> 2 permutations for forward and undo)
            for (final List<HistoryEntryDetail> perm : permutations(List.of(gridLeaf, extInterpForward))) {
                final NativeHistoryOperations.Resolution res = NativeHistoryOperations.resolve(groupOf(perm));
                assertEquals(
                        testCase.expected(),
                        res.operation(),
                        "Path 1 forward failed for " + testCase.label() + " permutation");
                assertNotEquals(CubismOperation.EXECUTE_EDITOR_COMMAND, res.operation());
                assertEquals(Optional.of("mesh-1"), res.subjectId());
            }
            for (final List<HistoryEntryDetail> perm : permutations(List.of(gridLeaf, extInterpUndo))) {
                final NativeHistoryOperations.Resolution res = NativeHistoryOperations.resolve(groupOf(perm));
                assertEquals(
                        testCase.expected(),
                        res.operation(),
                        "Path 1 undo failed for " + testCase.label() + " permutation");
                assertEquals(Optional.of("mesh-1"), res.subjectId());
            }

            // Path 2: BlendShape extended-interpolation parameter binding point (3 leaves -> 6 permutations)
            for (final List<HistoryEntryDetail> perm :
                    permutations(List.of(gridLeaf, extInterpForward, blendShapeForward))) {
                final NativeHistoryOperations.Resolution res = NativeHistoryOperations.resolve(groupOf(perm));
                assertEquals(
                        testCase.expected(),
                        res.operation(),
                        "Path 2 forward failed for " + testCase.label() + " permutation");
                assertNotEquals(CubismOperation.EXECUTE_EDITOR_COMMAND, res.operation());
                assertEquals(Optional.of("mesh-1"), res.subjectId());
            }
            for (final List<HistoryEntryDetail> perm : permutations(List.of(gridLeaf, extInterpUndo, blendShapeUndo))) {
                final NativeHistoryOperations.Resolution res = NativeHistoryOperations.resolve(groupOf(perm));
                assertEquals(
                        testCase.expected(),
                        res.operation(),
                        "Path 2 undo failed for " + testCase.label() + " permutation");
                assertEquals(Optional.of("mesh-1"), res.subjectId());
            }

            // Compound fold parity across all 6 operation permutations
            for (final List<CubismOperation> opPerm : permutations(List.of(
                    testCase.expected(),
                    CubismOperation.SET_PARAMETER_INTERPOLATION,
                    CubismOperation.UPDATE_BLEND_SHAPE_BINDING))) {
                assertEquals(testCase.expected(), foldCompound(catalog, opPerm), "Compound fold failed for " + opPerm);
            }
        }

        // Path 3: Warp deformer division resample + deformer properties + extended interpolation (3! = 6 permutations)
        final HistoryEntryDetail warpGridForward = propertyLeaf("WARP_DEFORMER", "warp-1", "row", "2", "4");
        final HistoryEntryDetail warpGridUndo = propertyLeaf("WARP_DEFORMER", "warp-1", "row", "4", "2");
        final HistoryEntryDetail warpPropsForward =
                propertyLeaf("WARP_DEFORMER", "warp-1", "quadTransform", "false", "true");
        final HistoryEntryDetail warpPropsUndo =
                propertyLeaf("WARP_DEFORMER", "warp-1", "quadTransform", "true", "false");
        final HistoryEntryDetail warpExtForward =
                propertyLeaf("EXTENDED_INTERPOLATION", "warp-1", "extendedInterpolation", "off", "on");
        final HistoryEntryDetail warpExtUndo =
                propertyLeaf("EXTENDED_INTERPOLATION", "warp-1", "extendedInterpolation", "on", "off");

        for (final List<HistoryEntryDetail> perm :
                permutations(List.of(warpGridForward, warpPropsForward, warpExtForward))) {
            final NativeHistoryOperations.Resolution res = NativeHistoryOperations.resolve(groupOf(perm));
            assertEquals(CubismOperation.REPLACE_WARP_DEFORMER_GRID, res.operation());
            assertEquals(Optional.of("warp-1"), res.subjectId());
        }
        for (final List<HistoryEntryDetail> perm : permutations(List.of(warpGridUndo, warpPropsUndo, warpExtUndo))) {
            final NativeHistoryOperations.Resolution res = NativeHistoryOperations.resolve(groupOf(perm));
            assertEquals(CubismOperation.REPLACE_WARP_DEFORMER_GRID, res.operation());
            assertEquals(Optional.of("warp-1"), res.subjectId());
        }
        for (final List<CubismOperation> opPerm : permutations(List.of(
                CubismOperation.REPLACE_WARP_DEFORMER_GRID,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES,
                CubismOperation.SET_PARAMETER_INTERPOLATION))) {
            assertEquals(
                    CubismOperation.REPLACE_WARP_DEFORMER_GRID,
                    foldCompound(catalog, opPerm),
                    "Warp resample compound fold failed for " + opPerm);
        }

        // Standalone extended interpolation edits remain SET_PARAMETER_INTERPOLATION (never swallowed)
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.SET_PARAMETER_INTERPOLATION, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(extInterpForward));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.SET_PARAMETER_INTERPOLATION, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(groupOf(extInterpForward, extInterpUndo)));

        // Guardrail: SET_PARAMETER_INTERPOLATION must not fold with unrelated domain operations
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(groupOf(
                                extInterpForward, propertyLeaf("TEXTURE_ATLAS", "atlas-1", "atlasLayout", "a", "b")))
                        .operation());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(
                                groupOf(extInterpForward, propertyLeaf("TRACK", "track-1", "formEditEffect", "a", "b")))
                        .operation());
    }

    private record BindingPointCase(
            String label, String beforeKeyforms, String afterKeyforms, CubismOperation expected) {}

    private static HistoryEntryDetail propertyLeaf(
            final String targetType,
            final String targetId,
            final String property,
            final String before,
            final String after) {
        return new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of(targetId), Optional.of(targetId))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(property),
                        Optional.of(before),
                        Optional.of(after),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.empty());
    }

    private static HistoryEntryDetail keyformGridLeaf(
            final String targetType,
            final String targetId,
            final String beforeKeyforms,
            final String afterKeyforms,
            final String beforeBindings,
            final String afterBindings) {
        final HistoryEditContext ctx =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        return new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of(targetId), Optional.of(targetId))),
                List.of(
                        new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("keyforms"),
                                Optional.of(beforeKeyforms),
                                Optional.of(afterKeyforms),
                                ctx),
                        new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("keyformBindings"),
                                Optional.of(beforeBindings),
                                Optional.of(afterBindings),
                                ctx)),
                Optional.empty(),
                Optional.empty());
    }

    private static HistoryEntryDetail groupOf(final HistoryEntryDetail... leaves) {
        return groupOf(List.of(leaves));
    }

    private static HistoryEntryDetail groupOf(final List<HistoryEntryDetail> leaves) {
        return new HistoryEntryDetail(
                "Group",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), leaves.size(), leaves, false)),
                Optional.empty());
    }

    private static CubismOperation foldCompound(
            final NativeHistoryOperationCatalog catalog, final List<CubismOperation> operations) {
        CubismOperation combined = null;
        for (final CubismOperation op : operations) {
            combined = catalog.combineCompoundOperations(combined, op, null);
            if (combined == null) {
                return null;
            }
        }
        return combined;
    }

    private static <T> List<List<T>> permutations(final List<T> items) {
        final List<List<T>> result = new ArrayList<>();
        permute(new ArrayList<>(items), 0, result);
        return result;
    }

    private static <T> void permute(final List<T> current, final int start, final List<List<T>> out) {
        if (start == current.size() - 1) {
            out.add(List.copyOf(current));
            return;
        }
        for (int i = start; i < current.size(); i++) {
            final T tmp = current.get(start);
            current.set(start, current.get(i));
            current.set(i, tmp);
            permute(current, start + 1, out);
            current.set(i, current.get(start));
            current.set(start, tmp);
        }
    }
}
