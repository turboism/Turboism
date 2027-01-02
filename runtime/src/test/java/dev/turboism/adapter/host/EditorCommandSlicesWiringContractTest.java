package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.adapter.HostVerificationEvidence;
import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.cubism.command.EditorCommandAdapter;
import dev.turboism.mapping.verification.SliceDescriptor;
import dev.turboism.mapping.verification.SliceRegistry;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.SliceContract;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.CubismSliceCatalog;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.cubism.command.EditorAddParameterForRotationDeformerRequest;
import dev.turboism.sdk.cubism.command.EditorAutoBlend4CornerRequest;
import dev.turboism.sdk.cubism.command.EditorAutoCreateDeformersRequest;
import dev.turboism.sdk.cubism.command.EditorBlendShapeRequest;
import dev.turboism.sdk.cubism.command.EditorCanvasSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorChangeAllMeshDrawOrderRequest;
import dev.turboism.sdk.cubism.command.EditorChangeMeshDrawOrderRequest;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorConvertIdModelRequest;
import dev.turboism.sdk.cubism.command.EditorCreateYureRequest;
import dev.turboism.sdk.cubism.command.EditorDisplayMultiPasteShapeDialogRequest;
import dev.turboism.sdk.cubism.command.EditorEditExtensionInterpolationRequest;
import dev.turboism.sdk.cubism.command.EditorEditMultiKeyForArtPathRequest;
import dev.turboism.sdk.cubism.command.EditorEditMultiKeyRequest;
import dev.turboism.sdk.cubism.command.EditorEditReverseAllKeysRequest;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPngRequest;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPsdRequest;
import dev.turboism.sdk.cubism.command.EditorExternalAppSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorFadeSettingRequest;
import dev.turboism.sdk.cubism.command.EditorGenerateMeshInMeshEditorModeRequest;
import dev.turboism.sdk.cubism.command.EditorGenerateMeshInModelingModeRequest;
import dev.turboism.sdk.cubism.command.EditorGridSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorInversionOfMovementRequest;
import dev.turboism.sdk.cubism.command.EditorLipSyncRequest;
import dev.turboism.sdk.cubism.command.EditorModelingReflectionRequest;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsRequest;
import dev.turboism.sdk.cubism.command.EditorMorphTargetConstraintEditRequest;
import dev.turboism.sdk.cubism.command.EditorNewAnimationRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.command.EditorParamControllerDisplaySettingsRequest;
import dev.turboism.sdk.cubism.command.EditorParameterBookmarkSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterGroupSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorPasteBlendSettingRequest;
import dev.turboism.sdk.cubism.command.EditorReflectFadeRequest;
import dev.turboism.sdk.cubism.command.EditorResizeArtMeshWithScaleRequest;
import dev.turboism.sdk.cubism.command.EditorResizeModelRequest;
import dev.turboism.sdk.cubism.command.EditorShowViewerRequest;
import dev.turboism.sdk.cubism.command.EditorTextureAtlasRequest;
import dev.turboism.sdk.cubism.command.EditorValidateDeformerDialogRequest;
import dev.turboism.sdk.cubism.command.EditorValidateParameterMappingDialogRequest;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.ui.action.RuntimeEditorUiActionRouter;
import dev.turboism.ui.appearance.UnavailableAppearanceHostProvider;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Production wiring contract gate and independent per-slice degradation tests for the four
 * domain-scoped parameterized editor-command verification slices.
 */
final class EditorCommandSlicesWiringContractTest {

    private static final String TEST_VERSION = "5.3.05";
    private static final Path VERIFICATION_DIR = projectRoot().resolve("build/generated/verification");
    private static final String APP_INSTANCE_ALIAS = "cubism.ui-top-menu.app-controller.instance";
    private static final int PUB_STATIC = StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC;
    private static final Color GRAY = new Color(0.5f, 0.5f, 0.5f, 1.0f);
    private static final String SLICE_MODELING = "editor-command-modeling";
    private static final String SLICE_ANIMATION = "editor-command-animation";
    private static final String SLICE_EXPORT = "editor-command-export";
    private static final String SLICE_EXTENDED = "editor-command-extended";
    private static final String SLICE_TOP_MENU = "ui-top-menu";
    private static final String SLICE_FILE_COMMANDS = "editor-file-commands";
    private static final String SLICE_EXTERNAL_APP = "integration-external-app";
    private static final String FILE_APP_INSTANCE_ALIAS = "cubism.editor-file-commands.app-controller.instance";

    @TempDir
    Path tempDir;

    /** Stub host whose static {@code appInstance()} returns {@code null} to trigger INVALID_STATE after wiring checks. */
    public static final class NullAppHost {
        public static Object appInstance() {
            return null;
        }
    }

    @Test
    void catalogRegistersAllFourEditorCommandSlicesForAllTwentyOneReviewedVersions() {
        final List<SliceDescriptor> editorCommandDescriptors = SliceRegistry.all().stream()
                .filter(descriptor -> descriptor.sliceId().startsWith("adapter.editor-command."))
                .toList();
        assertEquals(4, editorCommandDescriptors.size(), "Expected exactly 4 domain-scoped editor command slices");

        final Set<String> expectedVersions = ReviewedHostArtifacts.reviewedCubismVersions();
        assertFalse(expectedVersions.isEmpty(), "Expected reviewed Cubism Editor versions");

        final List<String> catalogSlices = CubismSliceCatalog.slices();
        final Set<String> registeredAdapterSliceIds = new LinkedHashSet<>();

        for (final String catalogSliceId : List.of(SLICE_MODELING, SLICE_ANIMATION, SLICE_EXPORT, SLICE_EXTENDED)) {
            assertTrue(
                    catalogSlices.contains(catalogSliceId), "CubismSliceCatalog must register slice " + catalogSliceId);
            assertEquals(
                    "chrome",
                    CubismSliceCatalog.groupOf(catalogSliceId),
                    "Slice " + catalogSliceId + " must belong to the chrome group so version matches ui-top-menu");
            final List<CubismSliceCatalog.Candidate> candidates = CubismSliceCatalog.candidates(catalogSliceId);
            final Set<String> candidateVersions = candidates.stream()
                    .map(CubismSliceCatalog.Candidate::cubismVersion)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            assertEquals(
                    expectedVersions,
                    candidateVersions,
                    "Slice " + catalogSliceId + " must cover all 21 reviewed versions in CubismSliceCatalog");
            for (final CubismSliceCatalog.Candidate candidate : candidates) {
                registeredAdapterSliceIds.add(candidate.adapterSliceId());
                final Path recordPath = VERIFICATION_DIR.resolve(candidate.recordFileName());
                assertTrue(Files.isRegularFile(recordPath), "Missing materialized verification record " + recordPath);
                if (SLICE_MODELING.equals(catalogSliceId)) {
                    final String recordText;
                    try {
                        recordText = Files.readString(recordPath);
                    } catch (IOException ex) {
                        throw new AssertionError("Failed to read " + recordPath, ex);
                    }
                    for (final String alias : List.of(
                            "cubism.editor-command.modeling.mesh-generator.set-outer-density",
                            "cubism.editor-command.modeling.mesh-generator.set-inner-density",
                            "cubism.editor-command.modeling.mesh-generator.set-margin",
                            "cubism.editor-command.modeling.mesh-generator.set-inner-margin",
                            "cubism.editor-command.modeling.mesh-generator.set-min-margin",
                            "cubism.editor-command.modeling.mesh-generator.set-density-scale",
                            "cubism.editor-command.modeling.mesh-generator.set-min-bounds-pt",
                            "cubism.editor-command.modeling.mesh-generator.set-threshold-alpha",
                            "cubism.editor-command.modeling.extended-interp.extension.class",
                            "cubism.editor-command.modeling.controllable-handler.undo-add-remove-extension.ctor",
                            "cubism.editor-command.modeling.undoable.add-listener",
                            "cubism.editor-command.modeling.undo-listener.class",
                            "cubism.editor-command.modeling.model-source.setup",
                            "cubism.editor-command.modeling.parameter-source-set.get-by-id",
                            "cubism.editor-command.modeling.parameter-id.ctor",
                            "cubism.editor-command.modeling.parameter-source.ctor",
                            "cubism.editor-command.modeling.parameter-source.type-normal",
                            "cubism.editor-command.modeling.parameter-group.children",
                            "cubism.editor-command.modeling.model-handler.add-parameter",
                            "cubism.editor-command.modeling.keyform-grid.find-keyform",
                            "cubism.editor-command.modeling.parameter-set.deep-copy",
                            "cubism.editor-command.modeling.parameter-set.set-default-values",
                            "cubism.editor-command.modeling.parameter-set.set-value",
                            "cubism.editor-command.modeling.rotation-deformer-form.get-angle",
                            "cubism.editor-command.modeling.rotation-deformer-form.set-angle")) {
                        assertTrue(
                                recordText.contains("\"" + alias + "\""),
                                "Materialized " + candidate.recordFileName() + " must contain alias " + alias);
                    }
                    assertFalse(
                            recordText.contains("\"cubism.editor-command.modeling.param-utils."),
                            "Materialized " + candidate.recordFileName()
                                    + " must not retain obsolete ParameterUtils2.a aliases");
                }
            }
        }

        final Set<String> expectedAdapterSliceIds = editorCommandDescriptors.stream()
                .map(SliceDescriptor::sliceId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        assertEquals(
                expectedAdapterSliceIds,
                registeredAdapterSliceIds,
                "Every EDITOR_COMMAND_* slice in SliceRegistry must be registered in CubismSliceCatalog");
    }

    @Test
    void hostVerificationEvidenceAndAdmittedCapabilitiesCoverAllFourEditorCommandSlices() throws Exception {
        final ClassLoader hostClassLoader = new ClassLoader() {};
        final Path modelingRecord = materializeRecord(SLICE_MODELING);
        final Path animationRecord = materializeRecord(SLICE_ANIMATION);
        final Path exportRecord = materializeRecord(SLICE_EXPORT);
        final Path extendedRecord = materializeRecord(SLICE_EXTENDED);

        final HostVerificationEvidence base =
                HostVerificationEvidence.projectOnly(slice("project", "host/Live2D_Cubism.jar", hostClassLoader));

        // Same-host identity enforcement (artifact path and classloader).
        assertThrows(
                IllegalArgumentException.class,
                () -> base.addingEditorCommandModeling(new HostVerificationEvidence.Slice(
                        modelingRecord, Path.of("host/other.jar"), hostClassLoader)));
        assertThrows(
                IllegalArgumentException.class,
                () -> base.addingEditorCommandModeling(new HostVerificationEvidence.Slice(
                        modelingRecord, Path.of("host/Live2D_Cubism.jar"), new ClassLoader() {})));
        assertThrows(
                IllegalArgumentException.class,
                () -> base.addingEditorCommandAnimation(new HostVerificationEvidence.Slice(
                        animationRecord, Path.of("host/other.jar"), hostClassLoader)));
        assertThrows(
                IllegalArgumentException.class,
                () -> base.addingEditorCommandExport(
                        new HostVerificationEvidence.Slice(exportRecord, Path.of("host/other.jar"), hostClassLoader)));
        assertThrows(
                IllegalArgumentException.class,
                () -> base.addingEditorCommandExtended(new HostVerificationEvidence.Slice(
                        extendedRecord, Path.of("host/other.jar"), hostClassLoader)));

        final HostVerificationEvidence withAllFour = base.addingEditorCommandModeling(
                        new HostVerificationEvidence.Slice(
                                modelingRecord, Path.of("host/Live2D_Cubism.jar"), hostClassLoader))
                .addingEditorCommandAnimation(new HostVerificationEvidence.Slice(
                        animationRecord, Path.of("host/Live2D_Cubism.jar"), hostClassLoader))
                .addingEditorCommandExport(new HostVerificationEvidence.Slice(
                        exportRecord, Path.of("host/Live2D_Cubism.jar"), hostClassLoader))
                .addingEditorCommandExtended(new HostVerificationEvidence.Slice(
                        extendedRecord, Path.of("host/Live2D_Cubism.jar"), hostClassLoader));

        assertTrue(withAllFour.editorCommandModeling().isPresent());
        assertTrue(withAllFour.editorCommandAnimation().isPresent());
        assertTrue(withAllFour.editorCommandExport().isPresent());
        assertTrue(withAllFour.editorCommandExtended().isPresent());

        final Set<String> allCapabilities = HostConnectionBinding.admittedCapabilities(withAllFour);
        final Set<String> modelingCaps = readCapabilityIds(modelingRecord);
        final Set<String> animationCaps = readCapabilityIds(animationRecord);
        final Set<String> exportCaps = readCapabilityIds(exportRecord);
        final Set<String> extendedCaps = readCapabilityIds(extendedRecord);

        assertFalse(modelingCaps.isEmpty());
        assertFalse(animationCaps.isEmpty());
        assertFalse(exportCaps.isEmpty());
        assertFalse(extendedCaps.isEmpty());

        assertTrue(allCapabilities.containsAll(modelingCaps));
        assertTrue(allCapabilities.containsAll(animationCaps));
        assertTrue(allCapabilities.containsAll(exportCaps));
        assertTrue(allCapabilities.containsAll(extendedCaps));

        // Omitting one slice omits its capabilities from admittedCapabilities.
        final HostVerificationEvidence withoutExport = base.addingEditorCommandModeling(
                        new HostVerificationEvidence.Slice(
                                modelingRecord, Path.of("host/Live2D_Cubism.jar"), hostClassLoader))
                .addingEditorCommandAnimation(new HostVerificationEvidence.Slice(
                        animationRecord, Path.of("host/Live2D_Cubism.jar"), hostClassLoader))
                .addingEditorCommandExtended(new HostVerificationEvidence.Slice(
                        extendedRecord, Path.of("host/Live2D_Cubism.jar"), hostClassLoader));
        final Set<String> withoutExportCaps = HostConnectionBinding.admittedCapabilities(withoutExport);
        for (final String exportCap : exportCaps) {
            assertFalse(
                    withoutExportCaps.contains(exportCap),
                    "Absent export slice must not advertise capability " + exportCap);
        }
    }

    @Test
    void allFortyTypedContractVerifiedCommandsAreWiredThroughProductionConnectorAndEvidenceRequiredGatesStayClosed()
            throws Exception {
        final List<EditorParameterizedCommand> verifiedCommands = java.util.Arrays.stream(
                        EditorParameterizedCommand.values())
                .filter(cmd -> cmd.availability() == EditorParameterizedCommand.Availability.TYPED_CONTRACT_VERIFIED)
                .toList();
        assertFalse(verifiedCommands.isEmpty(), "Expected at least one TYPED_CONTRACT_VERIFIED command");
        assertEquals(
                EditorParameterizedCommand.Availability.EVIDENCE_REQUIRED,
                EditorParameterizedCommand.SHOW_LABEL_COPY_DIALOG.availability());
        assertEquals(
                EditorParameterizedCommand.Availability.EVIDENCE_REQUIRED,
                EditorParameterizedCommand.SHOW_SHOW_LABEL_COPY_DIALOG.availability());

        final Map<EditorParameterizedCommand, EditorParameterizedRequest> requests = allFortyRequests();
        assertEquals(
                Set.copyOf(verifiedCommands),
                requests.keySet(),
                "Test fixture must cover every TYPED_CONTRACT_VERIFIED command");

        final ClassLoader hostClassLoader = EditorCommandSlicesWiringContractTest.class.getClassLoader();
        final HostVerificationEvidence evidence = fullEvidence(hostClassLoader);
        final VerifiedHostAdapterConnector connector =
                connectorBuilder(hostClassLoader).build();

        try (HostAdapterConnection connection =
                connector.connect(new HostInstanceDescriptor("session-all-40", evidence))) {
            final EditorCommandAdapter commands = connection.editorCommands();
            final Path pngTarget = tempDir.resolve("out.png");
            final Path psdTarget = tempDir.resolve("out.psd");

            for (final EditorParameterizedCommand command : verifiedCommands) {
                final EditorCommandResult result;
                if (command == EditorParameterizedCommand.CREATE_SCENE_FROM_SOUNDS) {
                    result = commands.executeCreateSceneFromSounds(
                            List.of(new File(tempDir.toFile(), "voice.wav")), Optional.empty());
                } else if (command == EditorParameterizedCommand.EXPORT_MODEL_AS_PNG) {
                    result = commands.execute(requests.get(command), pngTarget);
                } else if (command == EditorParameterizedCommand.EXPORT_MODEL_AS_PSD) {
                    result = commands.execute(requests.get(command), psdTarget);
                } else {
                    result = commands.execute(requests.get(command));
                }
                assertNotEquals(
                        EditorCommandResult.Status.UNAVAILABLE,
                        result.status(),
                        "TYPED_CONTRACT_VERIFIED command " + command
                                + " returned UNAVAILABLE through production wiring");
            }
        }
    }

    @Test
    void singleSliceFaultOrAbsenceDegradesOnlyThatSliceIndependently() throws Exception {
        final ClassLoader hostClassLoader = EditorCommandSlicesWiringContractTest.class.getClassLoader();
        final Path pngTarget = tempDir.resolve("degrade.png");

        final EditorParameterizedRequest modelingReq =
                new EditorModelingReflectionRequest(EditorModelingReflectionRequest.Axis.HORIZONTAL);
        final EditorParameterizedRequest animationReq = new EditorNewAnimationRequest("Scene1");
        final EditorParameterizedRequest exportReq =
                new EditorExportModelAsPngRequest(writeHandle(), EditorOverwritePolicy.REJECT_EXISTING, 512, 512);
        final EditorParameterizedRequest extendedReq = new EditorConvertIdModelRequest();
        final EditorParameterizedRequest topMenuReq = new EditorGridSettingsRequest(32, GRAY);
        final EditorParameterizedRequest externalAppReq = new EditorExternalAppSettingsRequest(22033, false);

        for (final String sliceUnderTest : List.of("modeling", "animation", "export", "extended")) {
            for (final boolean throwFailure : List.of(true, false)) {
                final HostVerificationEvidence evidence =
                        throwFailure ? fullEvidence(hostClassLoader) : evidenceWithout(hostClassLoader, sliceUnderTest);
                final VerifiedHostAdapterConnector.Builder builder = connectorBuilder(hostClassLoader);
                if (throwFailure) {
                    final VerifiedHostAdapterConnector.EditorCommandResolverFactory failing = ignored -> {
                        throw new IOException("simulated failure for " + sliceUnderTest);
                    };
                    switch (sliceUnderTest) {
                        case "modeling" -> builder.editorCommandModelingResolverFactory(failing);
                        case "animation" -> builder.editorCommandAnimationResolverFactory(failing);
                        case "export" -> builder.editorCommandExportResolverFactory(failing);
                        case "extended" -> builder.editorCommandExtendedResolverFactory(failing);
                        default -> throw new AssertionError(sliceUnderTest);
                    }
                }

                try (HostAdapterConnection connection = builder.build()
                        .connect(new HostInstanceDescriptor(
                                "session-" + sliceUnderTest + "-" + throwFailure, evidence))) {
                    final EditorCommandAdapter commands = connection.editorCommands();
                    final String context = sliceUnderTest + " (throwFailure=" + throwFailure + ")";

                    // Unrelated TOP_MENU and EXTERNAL_APP_INTEGRATION commands remain wired.
                    assertNotEquals(
                            EditorCommandResult.Status.UNAVAILABLE,
                            commands.execute(topMenuReq).status(),
                            "TOP_MENU degraded unexpectedly when " + context);
                    assertNotEquals(
                            EditorCommandResult.Status.UNAVAILABLE,
                            commands.execute(externalAppReq).status(),
                            "EXTERNAL_APP_INTEGRATION degraded unexpectedly when " + context);

                    assertSliceStatus(
                            "modeling", sliceUnderTest.equals("modeling"), commands.execute(modelingReq), context);
                    assertSliceStatus(
                            "animation", sliceUnderTest.equals("animation"), commands.execute(animationReq), context);
                    assertSliceStatus(
                            "export", sliceUnderTest.equals("export"), commands.execute(exportReq, pngTarget), context);
                    assertSliceStatus(
                            "extended", sliceUnderTest.equals("extended"), commands.execute(extendedReq), context);
                }
            }
        }
    }

    @Test
    void editorCommandSlicesAloneDoNotCrashConnectWhenTopMenuAndFileCommandsAreAbsent() throws Exception {
        final ClassLoader hostClassLoader = EditorCommandSlicesWiringContractTest.class.getClassLoader();
        final HostVerificationEvidence evidence = HostVerificationEvidence.projectOnly(
                        slice("project", "host/Live2D_Cubism.jar", hostClassLoader))
                .addingEditorModel(slice("editor", "host/Live2D_Cubism.jar", hostClassLoader))
                .addingEditorCommandModeling(slice("modeling", "host/Live2D_Cubism.jar", hostClassLoader));

        final VerifiedMemberResolver editorResolver = TestVerifiedResolvers.create(
                TEST_VERSION,
                "editor.model",
                Set.of("editor.model"),
                List.of(StaticSelector.classSelector("dummy", "java/lang/Object")),
                hostClassLoader);
        final VerifiedMemberResolver modelingResolver = resolverWithRecordAliases(SLICE_MODELING, hostClassLoader);

        final VerifiedHostAdapterConnector connector = VerifiedHostAdapterConnector.builder()
                .factory(ignored -> RuntimeHostAdapters.safeMode())
                .editorResolverFactory(ignored -> editorResolver)
                .editorAccessFactory((resolver, sessionId, core) -> UnavailableCubismModelAccess.INSTANCE)
                .mainToolbarResolverFactory(null)
                .embeddedPanelResolverFactory(null)
                .boundingBoxOverlayResolverFactory(null)
                .topMenuResolverFactory(null)
                .externalAppIntegrationResolverFactory(null)
                .editorCommandModelingResolverFactory(ignored -> modelingResolver)
                .appearanceProviderFactory(ignored -> new UnavailableAppearanceHostProvider())
                .coreBackendFactory(ignored -> null)
                .build();

        try (HostAdapterConnection connection =
                connector.connect(new HostInstanceDescriptor("session-only-modeling", evidence))) {
            assertNotNull(connection.editorCommands());
            // Without TOP_MENU, parameterized commands still fail closed cleanly with UNAVAILABLE.
            assertEquals(
                    EditorCommandResult.Status.UNAVAILABLE,
                    connection
                            .editorCommands()
                            .execute(new EditorModelingReflectionRequest(
                                    EditorModelingReflectionRequest.Axis.HORIZONTAL))
                            .status());
        }
    }

    private static void assertSliceStatus(
            final String sliceName,
            final boolean expectUnavailable,
            final EditorCommandResult result,
            final String context) {
        if (expectUnavailable) {
            assertEquals(
                    EditorCommandResult.Status.UNAVAILABLE,
                    result.status(),
                    "Expected " + sliceName + " to fail closed with UNAVAILABLE for " + context);
        } else {
            assertNotEquals(
                    EditorCommandResult.Status.UNAVAILABLE,
                    result.status(),
                    "Expected healthy " + sliceName + " to remain wired for " + context);
        }
    }

    private VerifiedHostAdapterConnector.Builder connectorBuilder(final ClassLoader hostClassLoader) throws Exception {
        final VerifiedMemberResolver editorResolver = resolverWithRecordAliases("editor-model", hostClassLoader);
        final VerifiedMemberResolver topMenuResolver =
                resolverWithNullApp(SLICE_TOP_MENU, APP_INSTANCE_ALIAS, hostClassLoader);
        final VerifiedMemberResolver fileCommandsResolver =
                resolverWithNullApp(SLICE_FILE_COMMANDS, FILE_APP_INSTANCE_ALIAS, hostClassLoader);
        final VerifiedMemberResolver externalAppResolver =
                resolverWithRecordAliases(SLICE_EXTERNAL_APP, hostClassLoader);
        final VerifiedMemberResolver modelingResolver = resolverWithRecordAliases(SLICE_MODELING, hostClassLoader);
        final VerifiedMemberResolver animationResolver = resolverWithRecordAliases(SLICE_ANIMATION, hostClassLoader);
        final VerifiedMemberResolver exportResolver = resolverWithRecordAliases(SLICE_EXPORT, hostClassLoader);
        final VerifiedMemberResolver extendedResolver = resolverWithRecordAliases(SLICE_EXTENDED, hostClassLoader);

        return VerifiedHostAdapterConnector.builder()
                .factory(ignored -> RuntimeHostAdapters.safeMode())
                .editorResolverFactory(ignored -> editorResolver)
                .editorAccessFactory((resolver, sessionId, core) -> UnavailableCubismModelAccess.INSTANCE)
                .mainToolbarResolverFactory(null)
                .embeddedPanelResolverFactory(null)
                .boundingBoxOverlayResolverFactory(null)
                .editorUiActionRouter(new RuntimeEditorUiActionRouter())
                .topMenuResolverFactory(ignored -> topMenuResolver)
                .editorFileCommandsResolverFactory(ignored -> fileCommandsResolver)
                .externalAppIntegrationResolverFactory(ignored -> externalAppResolver)
                .editorCommandModelingResolverFactory(ignored -> modelingResolver)
                .editorCommandAnimationResolverFactory(ignored -> animationResolver)
                .editorCommandExportResolverFactory(ignored -> exportResolver)
                .editorCommandExtendedResolverFactory(ignored -> extendedResolver)
                .appearanceProviderFactory(ignored -> new UnavailableAppearanceHostProvider())
                .coreBackendFactory(ignored -> null);
    }

    private HostVerificationEvidence fullEvidence(final ClassLoader hostClassLoader) throws IOException {
        final Path fakeJar = fakeHostJar();
        return HostVerificationEvidence.projectOnly(slice("project", fakeJar, hostClassLoader))
                .addingEditorModel(compatibleSlice("editor-model", fakeJar, hostClassLoader))
                .addingTopMenu(compatibleSlice(SLICE_TOP_MENU, fakeJar, hostClassLoader))
                .addingEditorFileCommands(slice("file-commands", fakeJar, hostClassLoader))
                .addingExternalAppIntegration(slice("external-app", fakeJar, hostClassLoader))
                .addingEditorCommandModeling(slice("modeling", fakeJar, hostClassLoader))
                .addingEditorCommandAnimation(slice("animation", fakeJar, hostClassLoader))
                .addingEditorCommandExport(slice("export", fakeJar, hostClassLoader))
                .addingEditorCommandExtended(slice("extended", fakeJar, hostClassLoader));
    }

    private HostVerificationEvidence evidenceWithout(final ClassLoader hostClassLoader, final String omittedSlice)
            throws IOException {
        final Path fakeJar = fakeHostJar();
        HostVerificationEvidence evidence = HostVerificationEvidence.projectOnly(
                        slice("project", fakeJar, hostClassLoader))
                .addingEditorModel(compatibleSlice("editor-model", fakeJar, hostClassLoader))
                .addingTopMenu(compatibleSlice(SLICE_TOP_MENU, fakeJar, hostClassLoader))
                .addingEditorFileCommands(slice("file-commands", fakeJar, hostClassLoader))
                .addingExternalAppIntegration(slice("external-app", fakeJar, hostClassLoader));
        if (!"modeling".equals(omittedSlice)) {
            evidence = evidence.addingEditorCommandModeling(slice("modeling", fakeJar, hostClassLoader));
        }
        if (!"animation".equals(omittedSlice)) {
            evidence = evidence.addingEditorCommandAnimation(slice("animation", fakeJar, hostClassLoader));
        }
        if (!"export".equals(omittedSlice)) {
            evidence = evidence.addingEditorCommandExport(slice("export", fakeJar, hostClassLoader));
        }
        if (!"extended".equals(omittedSlice)) {
            evidence = evidence.addingEditorCommandExtended(slice("extended", fakeJar, hostClassLoader));
        }
        return evidence;
    }

    private Path fakeHostJar() throws IOException {
        final Path jar = tempDir.resolve("Live2D_Cubism.jar");
        if (!Files.exists(jar)) {
            Files.write(jar, new byte[] {0x50, 0x4B, 0x05, 0x06});
        }
        return jar;
    }

    private HostVerificationEvidence.Slice compatibleSlice(
            final String catalogSliceId, final Path fakeJar, final ClassLoader hostClassLoader) throws IOException {
        final CubismSliceCatalog.Candidate candidate = CubismSliceCatalog.candidates(catalogSliceId).stream()
                .filter(c -> TEST_VERSION.equals(c.cubismVersion()))
                .findFirst()
                .orElseThrow();
        final SliceContract contract = new SliceContract(
                candidate.sliceId(),
                candidate.cubismVersion(),
                candidate.recordFileName(),
                candidate.verificationId(),
                candidate.adapterSliceId(),
                TEST_VERSION,
                1,
                HostArtifactDigestCache.cached(fakeJar),
                true,
                Set.of(candidate.sliceId()),
                Map.of());
        return new HostVerificationEvidence.Slice(
                VERIFICATION_DIR.resolve(candidate.recordFileName()), fakeJar, hostClassLoader, Optional.of(contract));
    }

    private static HostVerificationEvidence.Slice slice(
            final String name, final Path artifact, final ClassLoader classLoader) {
        return new HostVerificationEvidence.Slice(Path.of("records/" + name + ".json"), artifact, classLoader);
    }

    private VerifiedMemberResolver resolverWithNullApp(
            final String catalogSliceId, final String appInstanceAlias, final ClassLoader hostClassLoader)
            throws Exception {
        final JsonNode root = RuntimeJson.standard()
                .readTree(materializeRecord(catalogSliceId).toFile());
        final String hostInternalName = NullAppHost.class.getName().replace('.', '/');
        final List<StaticSelector> selectors = new ArrayList<>();
        selectors.add(StaticSelector.staticMethod(
                appInstanceAlias, hostInternalName, "appInstance", "()Ljava/lang/Object;", PUB_STATIC));
        for (final JsonNode selectorNode : root.path("selectors")) {
            final String alias = selectorNode.path("alias").asText();
            if (!appInstanceAlias.equals(alias)) {
                selectors.add(StaticSelector.classSelector(alias, "java/lang/Object"));
            }
        }
        return TestVerifiedResolvers.create(
                TEST_VERSION,
                root.path("adapterSliceId").asText(),
                readCapabilityIds(root),
                selectors,
                hostClassLoader);
    }

    private VerifiedMemberResolver resolverWithRecordAliases(
            final String catalogSliceId, final ClassLoader hostClassLoader) throws Exception {
        final JsonNode root = RuntimeJson.standard()
                .readTree(materializeRecord(catalogSliceId).toFile());
        final List<StaticSelector> selectors = new ArrayList<>();
        for (final JsonNode selectorNode : root.path("selectors")) {
            selectors.add(
                    StaticSelector.classSelector(selectorNode.path("alias").asText(), "java/lang/Object"));
        }
        return TestVerifiedResolvers.create(
                TEST_VERSION,
                root.path("adapterSliceId").asText(),
                readCapabilityIds(root),
                selectors,
                hostClassLoader);
    }

    private static Set<String> readCapabilityIds(final Path recordPath) throws IOException {
        return readCapabilityIds(RuntimeJson.standard().readTree(recordPath.toFile()));
    }

    private static Set<String> readCapabilityIds(final JsonNode root) {
        final Set<String> ids = new LinkedHashSet<>();
        for (final JsonNode cap : root.path("capabilityIds")) {
            ids.add(cap.asText());
        }
        return Set.copyOf(ids);
    }

    private Path materializeRecord(final String catalogSliceId) {
        final CubismSliceCatalog.Candidate candidate = CubismSliceCatalog.candidates(catalogSliceId).stream()
                .filter(c -> TEST_VERSION.equals(c.cubismVersion()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No " + TEST_VERSION + " candidate for " + catalogSliceId));
        final Path recordPath = VERIFICATION_DIR.resolve(candidate.recordFileName());
        assertTrue(Files.isRegularFile(recordPath), "Missing materialized verification record " + recordPath);
        return recordPath;
    }

    private static Path projectRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null && !Files.isRegularFile(current.resolve("settings.gradle.kts"))) {
            current = current.getParent();
        }
        return current == null ? Path.of("").toAbsolutePath().normalize() : current;
    }

    private static HostVerificationEvidence.Slice slice(
            final String name, final String artifact, final ClassLoader classLoader) {
        return new HostVerificationEvidence.Slice(Path.of("records/" + name + ".json"), Path.of(artifact), classLoader);
    }

    private static Map<EditorParameterizedCommand, EditorParameterizedRequest> allFortyRequests() {
        final EnumMap<EditorParameterizedCommand, EditorParameterizedRequest> map =
                new EnumMap<>(EditorParameterizedCommand.class);
        // TOP_MENU (4)
        map.put(EditorParameterizedCommand.GRID_SETTING, new EditorGridSettingsRequest(32, GRAY));
        map.put(EditorParameterizedCommand.MODEL_SETTING, new EditorCanvasSettingsRequest(1024, 1024));
        map.put(
                EditorParameterizedCommand.PARAM_CONTROLLER_DISPLAY_SETTING_DIALOG,
                new EditorParamControllerDisplaySettingsRequest(true, true, true, true, false));
        map.put(EditorParameterizedCommand.RESIZE_MODEL_DOCUMENT, new EditorResizeModelRequest(110));
        // EXTERNAL_APP_INTEGRATION (1)
        map.put(EditorParameterizedCommand.EXTERNAL_APP_SETTING, new EditorExternalAppSettingsRequest(22033, false));
        // EDITOR_COMMAND_MODELING (14)
        map.put(
                EditorParameterizedCommand.ADD_PARAMETER_FOR_ROTATION_DEFORMER,
                new EditorAddParameterForRotationDeformerRequest("Angle", "ParamAngle", 30.0f, 0));
        map.put(
                EditorParameterizedCommand.AUTO_BLEND_4_CORNER,
                new EditorAutoBlend4CornerRequest(true, true, true, true));
        map.put(
                EditorParameterizedCommand.AUTO_CREATE_DEFORMERS,
                new EditorAutoCreateDeformersRequest("RootDeformer", false));
        map.put(EditorParameterizedCommand.CHANGE_ALL_MESH_DRAW_ORDER, EditorChangeAllMeshDrawOrderRequest.autoStep());
        map.put(EditorParameterizedCommand.CHANGE_MESH_DRAW_ORDER, EditorChangeMeshDrawOrderRequest.of(500, 10));
        map.put(
                EditorParameterizedCommand.EDIT_EXTENSION_INTERPOLATION,
                new EditorEditExtensionInterpolationRequest(
                        "ParamAngleX", EditorEditExtensionInterpolationRequest.InterpolationType.ELLIPTICAL, 8, 1.0f));
        map.put(
                EditorParameterizedCommand.EDIT_MULTIKEY,
                new EditorEditMultiKeyRequest(Optional.of(0.5f), Optional.empty()));
        map.put(
                EditorParameterizedCommand.EDIT_MULTIKEY_FOR_ARTPATH,
                new EditorEditMultiKeyForArtPathRequest(
                        List.of(new EditorEditMultiKeyRequest.ParameterKeySelection("ParamAngleX", List.of(0.0f))),
                        List.of()));
        map.put(EditorParameterizedCommand.EDIT_REVERSE_ALL_KEYS, new EditorEditReverseAllKeysRequest("ParamAngleX"));
        map.put(
                EditorParameterizedCommand.GENERATE_MESH_IN_MESH_EDITOR_MODE,
                new EditorGenerateMeshInMeshEditorModeRequest(20, 15, 5));
        map.put(
                EditorParameterizedCommand.GENERATE_MESH_IN_MODELING_MODE,
                new EditorGenerateMeshInModelingModeRequest(20, 15, 5));
        map.put(
                EditorParameterizedCommand.INVERSION_OF_MOVEMENT,
                new EditorInversionOfMovementRequest("ParamAngleX", true, false));
        map.put(
                EditorParameterizedCommand.MODELING_REFLECTION,
                new EditorModelingReflectionRequest(EditorModelingReflectionRequest.Axis.HORIZONTAL));
        map.put(
                EditorParameterizedCommand.RESIZE_ARTMESH_WITH_SCALE,
                new EditorResizeArtMeshWithScaleRequest(1.25, 1.25));
        // EDITOR_COMMAND_ANIMATION (5)
        map.put(EditorParameterizedCommand.CREATE_SCENE_FROM_SOUNDS, null);
        map.put(EditorParameterizedCommand.FADE_SETTING, new EditorFadeSettingRequest(250, 250));
        map.put(EditorParameterizedCommand.LIPSYNC, new EditorLipSyncRequest("Track1", false, false, List.of()));
        map.put(EditorParameterizedCommand.NEW_ANIMATION, new EditorNewAnimationRequest("Scene1"));
        map.put(EditorParameterizedCommand.REFLECT_FADE, new EditorReflectFadeRequest(true, true));
        // EDITOR_COMMAND_EXPORT (2)
        map.put(
                EditorParameterizedCommand.EXPORT_MODEL_AS_PNG,
                new EditorExportModelAsPngRequest(writeHandle(), EditorOverwritePolicy.REJECT_EXISTING, 512, 512));
        map.put(
                EditorParameterizedCommand.EXPORT_MODEL_AS_PSD,
                new EditorExportModelAsPsdRequest(writeHandle(), EditorOverwritePolicy.REJECT_EXISTING, 512, 512));
        // EDITOR_COMMAND_EXTENDED (14)
        map.put(EditorParameterizedCommand.BLEND_SHAPE, new EditorBlendShapeRequest());
        map.put(EditorParameterizedCommand.CONVERT_ID_MODEL, new EditorConvertIdModelRequest());
        map.put(EditorParameterizedCommand.CREATE_YURE, new EditorCreateYureRequest(true, "TOP", false));
        map.put(
                EditorParameterizedCommand.DISPLAY_MULTI_PASTE_SHAPE_DIALOG,
                new EditorDisplayMultiPasteShapeDialogRequest(true));
        map.put(EditorParameterizedCommand.MODELING_STATISTICS, new EditorModelingStatisticsRequest(true));
        map.put(
                EditorParameterizedCommand.OPEN_PARAMETER_BOOKMARK_SETTING,
                new EditorParameterBookmarkSettingRequest(true, false, true, 80, 90, 100, false));
        map.put(
                EditorParameterizedCommand.OPEN_PARAMETER_GROUP_SETTING,
                new EditorParameterGroupSettingRequest("ParamGroup1", "Eyes", "Eye parameters"));
        map.put(
                EditorParameterizedCommand.OPEN_PARAMETER_SETTING,
                new EditorParameterSettingRequest("ParamAngleX", "Angle X", -30.0f, 0.0f, 30.0f, false));
        map.put(
                EditorParameterizedCommand.OPEN_PASTE_BLEND_SETTING_DIALOG,
                new EditorPasteBlendSettingRequest(true, 0.5f));
        map.put(
                EditorParameterizedCommand.SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG,
                new EditorMorphTargetConstraintEditRequest(
                        EditorMorphTargetConstraintEditRequest.Action.CLEAR, null, null, 0.0f, 0.5f));
        map.put(EditorParameterizedCommand.SHOW_VIEWER, new EditorShowViewerRequest(true));
        map.put(EditorParameterizedCommand.TEXTURE_ATLAS, new EditorTextureAtlasRequest(2048, 2048, "Atlas0"));
        map.put(EditorParameterizedCommand.VALIDATE_DEFORMER_DIALOG, new EditorValidateDeformerDialogRequest());
        map.put(
                EditorParameterizedCommand.VALIDATE_PARAMETER_MAPPING_DIALOG,
                new EditorValidateParameterMappingDialogRequest());
        return map;
    }

    private static UserFileHandle writeHandle() {
        return new UserFileHandle() {
            @Override
            public String id() {
                return "write-grant";
            }

            @Override
            public String displayName() {
                return "export";
            }

            @Override
            public UserFileMode mode() {
                return UserFileMode.WRITE;
            }

            @Override
            public UserFileLifetime lifetime() {
                return UserFileLifetime.UNTIL_DISABLE;
            }

            @Override
            public UserFileHandleState state() {
                return UserFileHandleState.ACTIVE;
            }

            @Override
            public void revoke() {}

            @Override
            public void close() {}
        };
    }
}
