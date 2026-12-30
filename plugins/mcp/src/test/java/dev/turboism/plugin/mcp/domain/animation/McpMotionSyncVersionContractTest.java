package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.APPLY;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.OP_BAKE;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.OP_OW_ANALYZED_RESULT;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.OP_REPLACE;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.OW_PREVIEW;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.READ;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Pins the MotionSync MCP tools to the reviewed-version contract they advertise.
 *
 * <p>A tool version gate is only trustworthy when every surface behind it agrees: the tool
 * advertisement, the {@code mcp-sdk-coverage.json} ledger rows, the {@code @CubismEditor}
 * declarations of the SDK methods those rows name, and the static selector verification recorded in
 * {@code compatibility/cubism/verification-src/editor-model.json}. Narrowing or widening one
 * surface alone now fails here instead of drifting silently.</p>
 */
final class McpMotionSyncVersionContractTest {

    private static final McpExecutionBridge DIRECT =
            new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
    private static final UserFileAccessService NOOP_FILES = UserFileAccessService.unavailable();
    private static final String COVERAGE_LEDGER = "META-INF/turboism/mcp-sdk-coverage.json";
    private static final String EDITOR_MODEL_SOURCE = "compatibility/cubism/verification-src/editor-model.json";
    private static final String MOTION_SYNC_CAPABILITY = "cubism.editor-model.motion-sync";
    private static final String VERIFIED_STATIC = "VERIFIED_STATIC";
    private static final List<String> REVIEWED =
            ReviewedVersions.since("5.0.00").stream().sorted().toList();

    @Test
    void toolsAdvertiseEveryReviewedReleaseAndKeepTheirUndoBoundary() {
        final McpToolCatalog catalog = catalog();
        final McpRegisteredTool readTool = catalog.registration(READ);
        final McpRegisteredTool applyTool = catalog.registration(APPLY);

        assertFalse(REVIEWED.isEmpty(), "reviewed release roster must not be empty");
        assertEquals(MOTION_SYNC_CAPABILITY + ".read", readTool.versionSupport().providerCapabilityId());
        assertEquals(REVIEWED, readTool.versionSupport().supportedVersions());
        assertEquals(1, readTool.versionSupport().operations().size());
        final McpVersionSupport.OperationSupport readOperation =
                readTool.versionSupport().operations().get(0);
        assertEquals("read", readOperation.operation());
        assertEquals(REVIEWED, readOperation.supportedVersions());

        assertEquals(
                MOTION_SYNC_CAPABILITY + ".write", applyTool.versionSupport().providerCapabilityId());
        assertEquals(REVIEWED, applyTool.versionSupport().supportedVersions());
        final Map<String, McpVersionSupport.OperationSupport> applyOperations = operations(applyTool);
        assertEquals(Set.of(OP_REPLACE, OP_BAKE), applyOperations.keySet());
        for (final McpVersionSupport.OperationSupport operation : applyOperations.values()) {
            assertEquals(McpVersionSupport.Availability.AVAILABLE, operation.availability());
            assertEquals(McpOperationEffect.UNDOABLE_WRITE, operation.effect());
            assertEquals(McpVersionSupport.UndoVerification.RUNTIME_VERIFIED, operation.undoVerification());
            assertEquals(REVIEWED, operation.supportedVersions());
        }
        assertTrue(
                applyOperations.get(OP_REPLACE).transactionEligible(),
                "motion_sync.apply replace must stay transaction eligible");
        assertFalse(
                applyOperations.get(OP_BAKE).transactionEligible(),
                "motion_sync.apply bake must stay a standalone animation-timeline Undo write");

        // The one real MotionSync boundary stays where the official matrix puts it.
        assertEquals(
                ReviewedVersions.since("5.2.00").stream().sorted().toList(),
                operations(catalog.registration(OW_PREVIEW))
                        .get(OP_OW_ANALYZED_RESULT)
                        .supportedVersions());
    }

    @Test
    void coverageLedgerAndSdkAnnotationsAgreeWithToolAdvertisements() throws Exception {
        final McpToolCatalog catalog = catalog();
        final Map<String, McpVersionSupport> advertised = Map.of(
                READ, catalog.registration(READ).versionSupport(),
                APPLY, catalog.registration(APPLY).versionSupport());

        final List<Map<String, Object>> rows = objects(ledger().get("entries")).stream()
                .filter(row -> advertised.containsKey(row.get("endpoint")))
                .toList();
        assertFalse(rows.isEmpty(), "no MotionSync rows in the MCP SDK coverage ledger");
        final Set<List<String>> scopes = new HashSet<>();
        for (final Map<String, Object> row : rows) {
            final String endpoint = text(row.get("endpoint"));
            scopes.add(List.of(endpoint, text(row.get("operation"))));
            assertEquals(
                    advertised.get(endpoint).supportedVersions(),
                    strings(row.get("supportedVersions")),
                    "ledger row " + row.get("sdkMethod") + " disagrees with " + endpoint);
        }
        assertEquals(Set.of(List.of(READ, "read"), List.of(APPLY, OP_REPLACE), List.of(APPLY, OP_BAKE)), scopes);

        for (final SdkContract contract : sdkContracts()) {
            final Map<String, Object> row = rows.stream()
                    .filter(candidate -> contract.descriptor().equals(candidate.get("sdkMethod")))
                    .findFirst()
                    .orElseThrow(() ->
                            new AssertionError("coverage ledger lost the MotionSync row for " + contract.descriptor()));
            assertEquals(contract.endpoint(), row.get("endpoint"));
            assertEquals(contract.operation(), row.get("operation"));

            final CubismEditor declaration = contract.method().getAnnotation(CubismEditor.class);
            assertNotNull(declaration, "@CubismEditor missing on " + contract.descriptor());
            assertEquals("", declaration.to(), "MotionSync SDK declarations stay open-ended");
            assertEquals(0, declaration.value().length, "MotionSync SDK declarations use from, not value");
            assertEquals(0, declaration.exclude().length, "MotionSync SDK declarations exclude nothing");
            assertEquals(REVIEWED.get(0), declaration.from(), "MotionSync SDK floor drifted");
            assertEquals(
                    advertised.get(contract.endpoint()).supportedVersions(),
                    ReviewedVersions.since(declaration.from()).stream().sorted().toList(),
                    "MCP " + contract.endpoint() + " must advertise exactly @CubismEditor(from) releases");
        }
    }

    @Test
    void staticVerificationProvesMotionSyncOnEveryReviewedRelease() throws Exception {
        final Map<String, Object> source = verificationSource();
        final Map<String, Object> base = object(source.get("base"));
        assertEquals(VERIFIED_STATIC, text(base.get("status")));

        final List<String> capabilities = strings(base.get("capabilityIds"));
        final Map<String, Object> conditions = object(base.get("capabilityConditions"));
        final McpToolCatalog catalog = catalog();
        final List<String> motionSyncCapabilities = List.of(
                catalog.registration(READ).versionSupport().providerCapabilityId(),
                catalog.registration(APPLY).versionSupport().providerCapabilityId(),
                MOTION_SYNC_CAPABILITY + ".bake");
        for (final String capability : motionSyncCapabilities) {
            assertTrue(capabilities.contains(capability), "verification source lost " + capability);
            assertNotNull(conditions.get(capability), "verification source lost conditions for " + capability);
        }

        final Map<String, Object> releases = object(source.get("releases"));
        assertEquals(
                REVIEWED,
                List.copyOf(new TreeSet<>(releases.keySet())),
                "static verification must cover exactly the reviewed releases");

        final Set<String> covered = new TreeSet<>();
        int selectors = 0;
        for (final Map<String, Object> selector : objects(source.get("selectors"))) {
            final Map<String, Object> selectorBase = object(selector.get("base"));
            final String alias = text(selectorBase.get("alias"));
            if (!alias.contains(".motion-sync")) continue;
            selectors++;
            assertEquals(VERIFIED_STATIC, text(selectorBase.get("status")), alias);
            covered.addAll(expandRanges(text(selector.get("versions"))));
        }
        assertTrue(selectors > 0, "editor-model verification source has no MotionSync selectors");
        assertEquals(REVIEWED, List.copyOf(covered), "MotionSync selectors must be active on every reviewed release");
    }

    private static McpToolCatalog catalog() {
        final McpFileGrantDomain grants = new McpFileGrantDomain(NOOP_FILES, DIRECT);
        final McpMotionSyncDomain domain = new McpMotionSyncDomain(NOOP_FILES, grants, DIRECT, () -> {
            throw new AssertionError("not invoked");
        });
        return domain.tools();
    }

    private static Map<String, McpVersionSupport.OperationSupport> operations(final McpRegisteredTool tool) {
        final Map<String, McpVersionSupport.OperationSupport> result = new LinkedHashMap<>();
        for (final McpVersionSupport.OperationSupport operation :
                tool.versionSupport().operations()) {
            assertNull(result.put(operation.operation(), operation), "duplicate operation " + operation.operation());
        }
        return result;
    }

    private static List<SdkContract> sdkContracts() throws NoSuchMethodException {
        return List.of(
                new SdkContract(
                        READ,
                        "read",
                        "dev.turboism.sdk.cubism.model.CubismModel#motionSyncSettings()"
                                + "Ldev/turboism/sdk/cubism/model/MotionSyncSettings;",
                        CubismModel.class.getMethod("motionSyncSettings")),
                new SdkContract(
                        APPLY,
                        OP_REPLACE,
                        "dev.turboism.sdk.cubism.model.CubismModel#replaceMotionSyncSettings("
                                + "Ldev/turboism/sdk/cubism/model/MotionSyncSettings$DocumentSpec;)"
                                + "Ldev/turboism/sdk/cubism/model/MotionSyncSettings;",
                        CubismModel.class.getMethod(
                                "replaceMotionSyncSettings", MotionSyncSettings.DocumentSpec.class)),
                new SdkContract(
                        APPLY,
                        OP_BAKE,
                        "dev.turboism.sdk.cubism.model.CubismModel#bakeMotionSync("
                                + "Ldev/turboism/sdk/cubism/model/MotionSyncSettings$BakeRequest;)"
                                + "Ldev/turboism/sdk/cubism/model/MotionSyncSettings$BakeResult;",
                        CubismModel.class.getMethod("bakeMotionSync", MotionSyncSettings.BakeRequest.class)));
    }

    /**
     * Expands one verification-source range specification, whose open trailing span stays bound to
     * the newest reviewed release.
     */
    private static List<String> expandRanges(final String spec) {
        final List<String> versions = new ArrayList<>();
        for (final String span : spec.split(",")) {
            final int separator = span.indexOf('-');
            if (separator < 0) {
                versions.add(span);
                continue;
            }
            final int first = REVIEWED.indexOf(span.substring(0, separator));
            final String last = span.substring(separator + 1);
            final int stop = last.isEmpty() ? REVIEWED.size() - 1 : REVIEWED.indexOf(last);
            if (first < 0 || stop < first) {
                throw new AssertionError("unresolved verification range " + span + " in " + spec);
            }
            versions.addAll(REVIEWED.subList(first, stop + 1));
        }
        return versions;
    }

    private static Map<String, ?> ledger() throws IOException {
        try (InputStream input =
                McpMotionSyncVersionContractTest.class.getClassLoader().getResourceAsStream(COVERAGE_LEDGER)) {
            assertNotNull(input, "missing MCP SDK coverage ledger");
            return Json.parseObject(input.readAllBytes());
        }
    }

    private static Map<String, Object> verificationSource() throws IOException {
        final Path path = repositoryRoot().resolve(EDITOR_MODEL_SOURCE);
        assertTrue(Files.isRegularFile(path), "missing static verification source at " + path);
        return object(Json.parseObject(Files.readAllBytes(path)));
    }

    private static Path repositoryRoot() {
        Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize();
        while (current != null && !Files.isRegularFile(current.resolve("settings.gradle.kts"))) {
            current = current.getParent();
        }
        if (current == null) {
            throw new IllegalStateException("Cannot locate repository root from user.dir");
        }
        return current;
    }

    private static Map<String, Object> object(final Object value) {
        if (!(value instanceof Map<?, ?> map)) throw new AssertionError("expected object: " + value);
        final Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, member) -> result.put((String) key, member));
        return result;
    }

    private static List<Map<String, Object>> objects(final Object value) {
        if (!(value instanceof List<?> values)) throw new AssertionError("expected array: " + value);
        final List<Map<String, Object>> result = new ArrayList<>();
        for (final Object item : values) {
            result.add(object(item));
        }
        return List.copyOf(result);
    }

    private static String text(final Object value) {
        if (!(value instanceof String result)) throw new AssertionError("expected string: " + value);
        return result;
    }

    private static List<String> strings(final Object value) {
        if (!(value instanceof List<?> values)) throw new AssertionError("expected array: " + value);
        return values.stream().map(McpMotionSyncVersionContractTest::text).toList();
    }

    private record SdkContract(String endpoint, String operation, String descriptor, Method method) {}
}
