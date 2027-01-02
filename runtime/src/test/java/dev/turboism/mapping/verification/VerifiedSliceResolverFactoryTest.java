package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.contract.StaticVerificationRecord;
import dev.turboism.mapping.verification.contract.StaticVerificationRecordLoader;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class VerifiedSliceResolverFactoryTest {
    @TempDir
    Path temporary;

    private static final Map<SliceDescriptor, String> RECORDS = Map.ofEntries(
            Map.entry(SliceRegistry.AUTO_BACKUP, "autobackup"),
            Map.entry(SliceRegistry.BOUNDING_BOX_OVERLAY_BUTTON, "ui-bounding-box-overlay"),
            Map.entry(SliceRegistry.CANVAS_OVERLAY, "ui-canvas-overlay"),
            Map.entry(SliceRegistry.CLIP_MASK, "clipmask"),
            Map.entry(SliceRegistry.CONTROL_APPEARANCE, "ui-control-appearance"),
            Map.entry(SliceRegistry.CORE_PUBLIC_API, "core-model-read"),
            Map.entry(SliceRegistry.DEFORM_BRUSH, "deform-brush"),
            Map.entry(SliceRegistry.DEFORMER_LIFECYCLE, "deformer-lifecycle"),
            Map.entry(SliceRegistry.EDITOR_COMMAND_ANIMATION, "editor-command-animation"),
            Map.entry(SliceRegistry.EDITOR_COMMAND_EXPORT, "editor-command-export"),
            Map.entry(SliceRegistry.EDITOR_COMMAND_EXTENDED, "editor-command-extended"),
            Map.entry(SliceRegistry.EDITOR_COMMAND_MODELING, "editor-command-modeling"),
            Map.entry(SliceRegistry.EDITOR_FILE_COMMANDS, "editor-file-commands"),
            Map.entry(SliceRegistry.EDITOR_MODEL, "editor-model"),
            Map.entry(SliceRegistry.EDITOR_MODEL_TEMPLATE, "editor-model-template"),
            Map.entry(SliceRegistry.EMBEDDED_PANEL, "ui-embedded-panel"),
            Map.entry(SliceRegistry.EXTERNAL_APP_INTEGRATION, "integration-external-app"),
            Map.entry(SliceRegistry.HOST_CONFLICT_POLYGONS, "host-conflict-polygons"),
            Map.entry(SliceRegistry.MAIN_TOOLBAR, "ui-main-toolbar"),
            Map.entry(SliceRegistry.MODELING_SOLO, "modeling-solo"),
            Map.entry(SliceRegistry.PROJECT_WORKSPACE, "project-workspace"),
            Map.entry(SliceRegistry.PROTECTED_EXPORT, "protected-export"),
            Map.entry(SliceRegistry.SHAPE_COPY_PASTE, "shape-copy-paste"),
            Map.entry(SliceRegistry.STATUS_BAR, "ui-status-bar"),
            Map.entry(SliceRegistry.TEMP_SNAPSHOT, "temp-snapshot"),
            Map.entry(SliceRegistry.TOP_MENU, "ui-top-menu"),
            Map.entry(SliceRegistry.WORKSPACE_CONTROL, "workspace-control"));

    static Stream<SliceDescriptor> allDescriptors() {
        return SliceRegistry.all().stream();
    }

    @ParameterizedTest(name = "{index}: reviewed manifest, structural record and fail-closed factory")
    @MethodSource("allDescriptors")
    void preservesReviewedSliceContract(final SliceDescriptor descriptor) throws Exception {
        final Path root = EditorSelectorContractTestPaths.projectRoot();
        final String recordVersion =
                descriptor == SliceRegistry.HOST_CONFLICT_POLYGONS || descriptor == SliceRegistry.DEFORM_BRUSH
                        ? "5.3.05"
                        : "5.2.03";
        final Path record = root.resolve(
                "build/generated/verification/cubism-" + recordVersion + "-" + RECORDS.get(descriptor) + ".json");
        final var loaded = new StaticVerificationRecordLoader().load(record);
        final var expected = loaded.record().artifact();
        final var manifest = descriptor.manifestFor(new HostArtifactDigest(expected.size(), expected.sha256()));
        final var workflow = new PinnedVerifiedResolverWorkflow();
        assertEquals(loaded.record().adapterSliceId(), manifest.adapterSliceId());
        assertEquals(loaded.record(), workflow.requireReviewedRecord(record, manifest));
        assertEquals(descriptor, SliceRegistry.find(descriptor.sliceId()).orElseThrow());

        // Exercise record rejection with the correct reviewed manifest, not a foreign JAR
        // that would short-circuit before inspecting the record.
        final Path tampered = temporary.resolve("tampered.json");
        final var mapper = new ObjectMapper();
        final var tree = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(record.toFile());
        tree.put("verifiedBy", "self-issued-test");
        mapper.writeValue(tampered.toFile(), tree);
        assertEquals(
                "self-issued-test",
                workflow.requireReviewedRecord(tampered, manifest).verifiedBy());
        final Path otherRecord = root.resolve("build/generated/verification/cubism-5.2.03-"
                + (descriptor == SliceRegistry.CLIP_MASK ? "project-workspace" : "clipmask") + ".json");
        assertThrows(IllegalArgumentException.class, () -> workflow.requireReviewedRecord(otherRecord, manifest));

        final var factory = descriptor.resolverFactory();
        assertThrows(
                NoSuchFileException.class,
                () -> factory.create(
                        record, temporary.resolve("missing.jar"), getClass().getClassLoader()));
        final Path foreign = temporary.resolve("foreign.jar");
        Files.writeString(foreign, "not-a-reviewed-host-artifact");
        assertThrows(
                IllegalArgumentException.class,
                () -> factory.create(record, foreign, getClass().getClassLoader()));
    }

    @Test
    void topMenuCoversEveryReleaseWithoutTheExternalApplicationSelectors() throws Exception {
        final java.util.List<String> versions =
                ReviewedHostArtifacts.reviewedCubismVersions().stream().sorted().toList();
        assertTrue(!versions.isEmpty());
        for (final String version : versions) {
            final StaticVerificationRecord record = new StaticVerificationRecordLoader()
                    .load(recordPath(version, "ui-top-menu"))
                    .record();
            assertEquals("adapter.editor-ui.top-menu", record.adapterSliceId(), version);
            assertFalse(
                    record.selectors().stream()
                            .anyMatch(selector -> selector.ownerInternalName().startsWith(EXTERNAL_APP_OWNER)),
                    version + ": the external-application selectors belong to integration-external-app");
            final String holder = version.startsWith("5.0.") ? "J" : "K";
            assertEquals(
                    "com/live2d/cubism/view/context/" + holder,
                    selector(version, "ui-top-menu", "cubism.editor-command.grid.entity-from-draw")
                            .ownerInternalName(),
                    version + ": the draw-impl holder changed between 5.0.x and 5.1.00");
            assertEquals(
                    "()Lcom/live2d/cubism/view/context/" + holder + ";",
                    selector(version, "ui-top-menu", "cubism.editor-command.grid.modeling-draw")
                            .descriptor(),
                    version + ": the draw-impl holder changed between 5.0.x and 5.1.00");
        }
    }

    @Test
    void externalApplicationSlicePinsTheWebSocketSelectorsOnTheirOwnReleases() throws Exception {
        final java.util.Set<String> recorded = ReviewedHostArtifacts.reviewedCubismVersions().stream()
                .filter(version -> Files.exists(recordPath(version, "integration-external-app")))
                .collect(java.util.stream.Collectors.toCollection(java.util.TreeSet::new));
        assertEquals(
                Set.of(
                        "5.1.00", "5.1.01", "5.1.02", "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00",
                        "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"),
                recorded);
        for (final String version : recorded) {
            final StaticVerificationRecord record = new StaticVerificationRecordLoader()
                    .load(recordPath(version, "integration-external-app"))
                    .record();
            assertEquals("adapter.integration.external-app", record.adapterSliceId(), version);
            assertEquals(List.of("cubism.integration.external-app.command"), record.capabilityIds(), version);
            assertTrue(
                    record.selectors().stream()
                            .allMatch(selector -> selector.ownerInternalName().startsWith(EXTERNAL_APP_OWNER)),
                    version + ": the slice carries only WebSocket selectors");
            assertEquals(
                    ExternalAppIntegrationVerificationManifest.requiredAliasesForVersion(version),
                    record.selectors().stream().map(StaticSelector::alias).collect(java.util.stream.Collectors.toSet()),
                    version);
        }
    }

    private static final String EXTERNAL_APP_OWNER = "com/live2d/cubism/doc/webSocket/";

    private static Path recordPath(final String version, final String family) {
        return EditorSelectorContractTestPaths.projectRoot()
                .resolve("build/generated/verification/cubism-" + version + "-" + family + ".json");
    }

    private static StaticSelector selector(final String version, final String family, final String alias)
            throws Exception {
        return TestVerificationRecords.selector(version, family, alias);
    }
}
