package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.deformer.DeformerColor21JarTestBridge;
import dev.turboism.adapter.cubism.deformertree.DeformerTreeCustomObjectHostProfile;
import dev.turboism.adapter.cubism.deformertree.DeformerTreeCustomObjectTransformer;
import dev.turboism.adapter.cubism.editor.history.VerifiedNativeEditBeginHookInstaller;
import dev.turboism.adapter.cubism.editor.ow.OwPreviewCameraScaleHookTarget;
import dev.turboism.adapter.cubism.filechooser.FileChooserHistoryHostProfile;
import dev.turboism.adapter.cubism.guide.ModelingGuideHostProfile;
import dev.turboism.adapter.cubism.integration.VerifiedEditApiDispatchInstaller;
import dev.turboism.adapter.cubism.integration.VerifiedEditToggleHookInstaller;
import dev.turboism.adapter.cubism.mesh.MeshMirrorHostProfile;
import dev.turboism.adapter.cubism.mesh.MeshToolSessionHostProfile;
import dev.turboism.adapter.cubism.mirror.MirrorSync21JarTestBridge;
import dev.turboism.adapter.cubism.modeling.ModelingToolHostProfile;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.shader.ShaderUniformTransformer;
import dev.turboism.adapter.cubism.optimization.shader.VerifiedShaderUniformInstaller;
import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller.AttachmentMode;
import dev.turboism.adapter.cubism.partstree.PartsTreeCustomObjectHostProfile;
import dev.turboism.adapter.cubism.partstree.PartsTreeCustomObjectTransformer;
import dev.turboism.adapter.cubism.physics.PhysicsEditorConstructorTransformer;
import dev.turboism.adapter.cubism.physics.PhysicsEditorCoordinator;
import dev.turboism.adapter.cubism.physics.PhysicsEditorHostProfile;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasDataModelCapture;
import dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasAutoLayoutHookInstaller;
import dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasDataModelHookInstaller;
import dev.turboism.bootstrap.ReviewedHookContributor21JarHarness.RecordingInstrumentation;
import dev.turboism.bootstrap.ReviewedHookContributor21JarHarness.ReviewedRelease;
import dev.turboism.bootstrap.contributor.BoundingBoxOverlayHookContributor;
import dev.turboism.bootstrap.contributor.DeformerColorHookContributor;
import dev.turboism.bootstrap.contributor.DeformerTreeCustomObjectHookContributor;
import dev.turboism.bootstrap.contributor.DockTabPopupHookContributor;
import dev.turboism.bootstrap.contributor.EditApiDispatchHookContributor;
import dev.turboism.bootstrap.contributor.FileChooserHistoryHookContributor;
import dev.turboism.bootstrap.contributor.FloatingFrameDisposeHookContributor;
import dev.turboism.bootstrap.contributor.FloatingTabCloseHookContributor;
import dev.turboism.bootstrap.contributor.MeshMirrorHookContributor;
import dev.turboism.bootstrap.contributor.MeshToolSessionHookContributor;
import dev.turboism.bootstrap.contributor.MirrorSyncHookContributor;
import dev.turboism.bootstrap.contributor.ModelingGuideHookContributor;
import dev.turboism.bootstrap.contributor.ModelingToolHookContributor;
import dev.turboism.bootstrap.contributor.NativeEditBeginHookContributor;
import dev.turboism.bootstrap.contributor.OwPreviewCallbackHookContributor;
import dev.turboism.bootstrap.contributor.PartsTreeCustomObjectHookContributor;
import dev.turboism.bootstrap.contributor.PhysicsEditorHookContributor;
import dev.turboism.bootstrap.contributor.ShaderUniformHookContributor;
import dev.turboism.bootstrap.contributor.TextureAtlasAutoLayoutHookContributor;
import dev.turboism.bootstrap.contributor.TextureAtlasDataModelHookContributor;
import dev.turboism.bootstrap.installer.BoundingBoxOverlayButtonHookInstaller;
import dev.turboism.bootstrap.installer.VerifiedDockTabPopupHookInstaller;
import dev.turboism.bootstrap.installer.VerifiedFileChooserHistoryHookInstaller;
import dev.turboism.bootstrap.installer.VerifiedFloatingFrameDisposeHookInstaller;
import dev.turboism.bootstrap.installer.VerifiedFloatingTabCloseHookInstaller;
import dev.turboism.bootstrap.installer.VerifiedMeshMirrorHookInstaller;
import dev.turboism.bootstrap.installer.VerifiedMeshToolSessionHookInstaller;
import dev.turboism.bootstrap.installer.VerifiedModelingGuideHookInstaller;
import dev.turboism.bootstrap.installer.VerifiedModelingToolHookInstaller;
import dev.turboism.bootstrap.installer.VerifiedOwPreviewCallbackHookInstaller;
import dev.turboism.bootstrap.installer.VerifiedPhysicsEditorHookInstaller;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.SliceRegistry;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistoryIngressSelectorContract;
import dev.turboism.mapping.verification.selector.EditorIntegrationSettingsDialogSelectorContract;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.plugin.Registration;
import java.lang.instrument.ClassFileTransformer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Unified 21-JAR static bytecode verification suite covering all 20 previously baseline-exempted
 * {@link HookContributor}s across every reviewed Cubism Editor release (5.0.00 through 5.3.05).
 *
 * <p>Organized into the three weaving archetypes:
 * <ol>
 *   <li>{@link ReviewedHostContract}, JSON profile, {@link VerifiedMemberResolver}, and target-table
 *       contributors (13 contributors).</li>
 *   <li>{@link SliceRegistry#EMBEDDED_PANEL} deferred UI contributors (3 contributors).</li>
 *   <li>Multi-installer and special deferred contributors (4 contributors).</li>
 * </ol>
 */
@ReviewedCubismArtifactTest
final class HookContributor21JarVerificationTest {

    @Test
    void profileAndContractContributorsWeaveAcrossAllTwentyOneReleases() throws Exception {
        // Verify contributor descriptors are concrete and registered with expected IDs.
        assertNotNull(new MeshMirrorHookContributor().id());
        assertNotNull(new ModelingToolHookContributor().id());
        assertNotNull(new MeshToolSessionHookContributor().id());
        assertNotNull(new ModelingGuideHookContributor().id());
        assertNotNull(new FileChooserHistoryHookContributor().id());
        assertNotNull(new PhysicsEditorHookContributor().id());
        assertNotNull(new DeformerTreeCustomObjectHookContributor().id());
        assertNotNull(new PartsTreeCustomObjectHookContributor().id());
        assertNotNull(new TextureAtlasAutoLayoutHookContributor().id());
        assertNotNull(new TextureAtlasDataModelHookContributor().id());
        assertNotNull(new NativeEditBeginHookContributor().id());
        assertNotNull(new MirrorSyncHookContributor().id());
        assertNotNull(new BoundingBoxOverlayHookContributor().id());

        final int[] boundingBoxWovenReleases = {0};
        final int[] meshMirrorBoundReleases = {0};
        ReviewedHookContributor21JarHarness.forEachReviewedRelease(release -> {
            final VerifiedMemberResolver editorModelResolver =
                    release.sliceResolver(SliceRegistry.EDITOR_MODEL, "editor-model");

            if (verifyMeshMirror(release)) {
                meshMirrorBoundReleases[0]++;
            }
            verifyModelingTool(release, editorModelResolver);
            verifyMeshToolSession(release, editorModelResolver);
            verifyModelingGuide(release);
            verifyFileChooserHistory(release);
            verifyPhysicsEditor(release);
            verifyDeformerTreeCustomObject(release);
            verifyPartsTreeCustomObject(release);
            verifyTextureAtlasAutoLayout(release, editorModelResolver);
            verifyTextureAtlasDataModel(release, editorModelResolver);
            verifyNativeEditBegin(release, editorModelResolver);
            verifyMirrorSync(release);
            if (verifyBoundingBoxOverlay(release)) {
                boundingBoxWovenReleases[0]++;
            }
        });
        assertTrue(
                meshMirrorBoundReleases[0] >= 17,
                "MeshMirrorHookContributor expected >= 17 bound releases (5.0.00-5.2.03, 5.3.04-5.3.05) but got "
                        + meshMirrorBoundReleases[0]);
        assertTrue(
                boundingBoxWovenReleases[0] >= 7,
                "BoundingBoxOverlayHookContributor expected >= 7 woven releases (5.2.03-5.3.05) but got "
                        + boundingBoxWovenReleases[0]);
    }

    @Test
    void embeddedPanelSliceContributorsWeaveAcrossAllTwentyOneReleases() throws Exception {
        assertNotNull(new FloatingTabCloseHookContributor().id());
        assertNotNull(new FloatingFrameDisposeHookContributor().id());
        assertNotNull(new DockTabPopupHookContributor().id());

        ReviewedHookContributor21JarHarness.forEachReviewedRelease(release -> {
            final VerifiedMemberResolver embeddedPanelResolver =
                    release.sliceResolver(SliceRegistry.EMBEDDED_PANEL, "ui-embedded-panel");

            verifyFloatingTabClose(release, embeddedPanelResolver);
            verifyFloatingFrameDispose(release, embeddedPanelResolver);
            verifyDockTabPopup(release, embeddedPanelResolver);
        });
    }

    @Test
    void multiInstallerAndSpecialDeferredContributorsWeaveAcrossAllTwentyOneReleases() throws Exception {
        assertNotNull(new EditApiDispatchHookContributor().id());
        assertNotNull(new ShaderUniformHookContributor().id());
        assertNotNull(new OwPreviewCallbackHookContributor().id());
        assertNotNull(new DeformerColorHookContributor().id());

        final AtomicInteger editApiSupportedCount = new AtomicInteger();
        final AtomicInteger editToggleSupportedCount = new AtomicInteger();
        final AtomicInteger owPreviewAdmittedCount = new AtomicInteger();
        final AtomicInteger owPreviewDeclinedCount = new AtomicInteger();

        ReviewedHookContributor21JarHarness.forEachReviewedRelease(release -> {
            final VerifiedMemberResolver editorModelResolver =
                    release.sliceResolver(SliceRegistry.EDITOR_MODEL, "editor-model");

            verifyEditApiDispatchAndToggle(
                    release, editorModelResolver, editApiSupportedCount, editToggleSupportedCount);
            verifyShaderUniform(release);
            verifyOwPreviewCallback(release, owPreviewAdmittedCount, owPreviewDeclinedCount);
            verifyDeformerColor(release);
        });

        assertTrue(
                editApiSupportedCount.get() > 0,
                "EditApiDispatchHookContributor must weave on supported reviewed Cubism releases");
        assertTrue(
                editToggleSupportedCount.get() > 0,
                "EditApiDispatchHookContributor toggle hook must weave on supported reviewed Cubism releases");
        assertTrue(
                owPreviewAdmittedCount.get() > 0,
                "OwPreviewCallbackHookContributor must admit and weave Cubism 5.2.03+ releases");
        assertTrue(
                owPreviewDeclinedCount.get() > 0,
                "OwPreviewCallbackHookContributor must fail closed on Cubism 5.0.00-5.2.02 releases");
    }

    // -------------------------------------------------------------------------
    // Archetype 1: Profile, ReviewedHostContract, VerifiedMemberResolver, TargetClassTable
    // -------------------------------------------------------------------------

    private static boolean verifyMeshMirror(final ReviewedRelease release) throws Exception {
        final ReviewedHostContract.Resolution<MeshMirrorHostProfile> resolution =
                MeshMirrorHookContributor.resolveProfile(release.jarPath());
        final boolean bound = resolution instanceof ReviewedHostContract.Bound<MeshMirrorHostProfile>;
        final MeshMirrorHostProfile profile = resolution instanceof ReviewedHostContract.Bound<MeshMirrorHostProfile> b
                ? b.contract()
                : MeshMirrorHostProfile.forReviewedVersion(release.version()).orElseThrow();
        final RecordingInstrumentation inst = new RecordingInstrumentation();
        try (VerifiedMeshMirrorHookInstaller installer =
                new VerifiedMeshMirrorHookInstaller(inst, release.loader(), release.jarPath(), profile)) {
            installer.install();
            final ClassFileTransformer transformer = inst.singleTransformer("MeshMirrorHookContributor");
            final Set<String> owners = new LinkedHashSet<>();
            for (final ReviewedHostContract.MethodSignatureSpec spec : profile.requiredMethods()) {
                owners.add(spec.owner());
            }
            assertFalse(owners.isEmpty(), "MeshMirrorHostProfile requiredMethods must not be empty");
            for (final String owner : owners) {
                ReviewedHookContributor21JarHarness.verifyTransform(
                        release, "MeshMirrorHookContributor", owner, transformer);
            }
            assertTrue(
                    installer.targetTransformed(),
                    "MeshMirrorHookContributor must record transformed target on " + release.version());
        }
        return bound;
    }

    private static void verifyModelingTool(
            final ReviewedRelease release, final VerifiedMemberResolver editorModelResolver) throws Exception {
        final ModelingToolHostProfile profile = ModelingToolHostProfile.from(editorModelResolver);
        final RecordingInstrumentation inst = new RecordingInstrumentation();
        try (VerifiedModelingToolHookInstaller installer = new VerifiedModelingToolHookInstaller(
                inst, AttachmentMode.PREMAIN, release.loader(), profile, release.jarPath(), () -> {}, () -> {})) {
            installer.install();
            final ClassFileTransformer transformer = inst.singleTransformer("ModelingToolHookContributor");
            ReviewedHookContributor21JarHarness.verifyTransform(
                    release, "ModelingToolHookContributor", profile.ownerInternalName(), transformer);
        }
    }

    private static void verifyMeshToolSession(
            final ReviewedRelease release, final VerifiedMemberResolver editorModelResolver) throws Exception {
        final MeshToolSessionHostProfile profile = MeshToolSessionHostProfile.from(editorModelResolver);
        final RecordingInstrumentation inst = new RecordingInstrumentation();
        try (VerifiedMeshToolSessionHookInstaller installer = new VerifiedMeshToolSessionHookInstaller(
                inst, AttachmentMode.PREMAIN, release.loader(), profile, release.jarPath(), () -> {}, () -> {})) {
            installer.install();
            final ClassFileTransformer transformer = inst.singleTransformer("MeshToolSessionHookContributor");
            ReviewedHookContributor21JarHarness.verifyTransform(
                    release, "MeshToolSessionHookContributor", profile.meshEditorOwnerInternalName(), transformer);
            ReviewedHookContributor21JarHarness.verifyTransform(
                    release,
                    "MeshToolSessionHookContributor",
                    profile.modelingDocumentOwnerInternalName(),
                    transformer);
        }
    }

    private static void verifyModelingGuide(final ReviewedRelease release) throws Exception {
        final ReviewedHostContract.Resolution<ModelingGuideHostProfile> resolution =
                ModelingGuideHookContributor.resolveProfile(release.jarPath());
        final ModelingGuideHostProfile profile = ReviewedHostContract.requireBound(
                        resolution, "ModelingGuideHookContributor " + release.version())
                .contract();
        final RecordingInstrumentation inst = new RecordingInstrumentation();
        try (VerifiedModelingGuideHookInstaller installer = new VerifiedModelingGuideHookInstaller(
                inst, release.loader(), release.jarPath(), profile, LoadedClassIndex.snapshot(inst))) {
            installer.install();
            final ClassFileTransformer transformer = inst.singleTransformer("ModelingGuideHookContributor");
            final Set<String> owners = new LinkedHashSet<>();
            owners.add(profile.guideOwner());
            owners.add(profile.snapOwner());
            owners.add(profile.dragDeltaOwner());
            owners.add(ModelingGuideHostProfile.settingsPanelClass());
            for (final String owner : owners) {
                ReviewedHookContributor21JarHarness.verifyTransform(
                        release, "ModelingGuideHookContributor", owner, transformer);
            }
        }
    }

    private static void verifyFileChooserHistory(final ReviewedRelease release) throws Exception {
        final FileChooserHistoryHostProfile profile = FileChooserHistoryHostProfile.forReviewedVersion(
                        release.version())
                .orElseThrow();
        final RecordingInstrumentation inst = new RecordingInstrumentation();
        try (VerifiedFileChooserHistoryHookInstaller installer = new VerifiedFileChooserHistoryHookInstaller(
                inst,
                release.loader(),
                profile,
                FileChooserHistoryService.unavailable(),
                LoadedClassIndex.snapshot(inst))) {
            installer.install();
            final ClassFileTransformer transformer = inst.singleTransformer("FileChooserHistoryHookContributor");
            ReviewedHookContributor21JarHarness.verifyTransform(
                    release, "FileChooserHistoryHookContributor", profile.fileChooserClassInternalName(), transformer);
        }
    }

    private static void verifyPhysicsEditor(final ReviewedRelease release) throws Exception {
        final PhysicsEditorHostProfile profile =
                PhysicsEditorHostProfile.forReviewedVersion(release.version()).orElseThrow();
        final RecordingInstrumentation inst = new RecordingInstrumentation();
        try (VerifiedPhysicsEditorHookInstaller installer = new VerifiedPhysicsEditorHookInstaller(
                inst, release.loader(), new PhysicsEditorCoordinator(), profile, LoadedClassIndex.snapshot(inst))) {
            installer.install();
            final ClassFileTransformer transformer = inst.singleTransformer("PhysicsEditorHookContributor");
            final Set<String> owners = new LinkedHashSet<>();
            owners.add(profile.panelOwnerInternalName());
            owners.add(PhysicsEditorConstructorTransformer.PREVIEW_OWNER);
            owners.add(PhysicsEditorConstructorTransformer.PARAMETER_PANEL_OWNER);
            for (final String owner : owners) {
                ReviewedHookContributor21JarHarness.verifyTransform(
                        release, "PhysicsEditorHookContributor", owner, transformer);
            }
        }
    }

    private static void verifyDeformerTreeCustomObject(final ReviewedRelease release) throws Exception {
        final DeformerTreeCustomObjectHostProfile profile = DeformerTreeCustomObjectHostProfile.forArtifact(
                        release.digest())
                .orElseGet(DeformerTreeCustomObjectHostProfile::defaultProfile);
        final DeformerTreeCustomObjectTransformer transformer =
                new DeformerTreeCustomObjectTransformer(release.loader(), profile);
        final Set<String> targets = transformer.targetInternalNames();
        assertFalse(targets.isEmpty(), "DeformerTreeCustomObjectTransformer targets must not be empty");
        for (final String owner : targets) {
            ReviewedHookContributor21JarHarness.verifyTransform(
                    release, "DeformerTreeCustomObjectHookContributor", owner, transformer);
        }
        assertTrue(
                transformer.panelSites() > 0,
                "DeformerTreeCustomObjectTransformer must weave panel sites on " + release.version());
    }

    private static void verifyPartsTreeCustomObject(final ReviewedRelease release) throws Exception {
        final PartsTreeCustomObjectHostProfile profile = PartsTreeCustomObjectHostProfile.forArtifact(release.digest())
                .orElseGet(PartsTreeCustomObjectHostProfile::defaultProfile);
        final PartsTreeCustomObjectTransformer transformer =
                new PartsTreeCustomObjectTransformer(release.loader(), profile);
        final Set<String> targets = transformer.targetInternalNames();
        assertFalse(targets.isEmpty(), "PartsTreeCustomObjectTransformer targets must not be empty");
        for (final String owner : targets) {
            if (!release.hasClassEntry(owner)) {
                continue;
            }
            ReviewedHookContributor21JarHarness.verifyTransform(
                    release, "PartsTreeCustomObjectHookContributor", owner, transformer);
        }
        assertTrue(
                transformer.panelSites() > 0,
                "PartsTreeCustomObjectTransformer must weave panel sites on " + release.version());
    }

    private static void verifyTextureAtlasAutoLayout(
            final ReviewedRelease release, final VerifiedMemberResolver editorModelResolver) throws Exception {
        final RecordingInstrumentation inst = new RecordingInstrumentation();
        try (VerifiedTextureAtlasAutoLayoutHookInstaller installer =
                VerifiedTextureAtlasAutoLayoutHookInstaller.fromVerifiedResolver(
                        inst, editorModelResolver, release.loader())) {
            installer.install();
            final List<ClassFileTransformer> transformers = inst.activeTransformers();
            assertFalse(
                    transformers.isEmpty(),
                    "TextureAtlasAutoLayoutHookContributor must register at least one transformer on "
                            + release.version());
            final Set<String> owners = new LinkedHashSet<>();
            owners.add(editorModelResolver
                    .verifiedSelector("cubism.texture-atlas.auto-layout.invoke")
                    .ownerInternalName());
            owners.add(editorModelResolver
                    .verifiedSelector("cubism.texture-atlas.dialog.init")
                    .ownerInternalName());
            findSelector(editorModelResolver, "cubism.texture-atlas.statistics.view-init")
                    .ifPresent(selector -> owners.add(selector.ownerInternalName()));
            for (final String owner : owners) {
                verifyTransformByAny(release, "TextureAtlasAutoLayoutHookContributor", owner, transformers);
            }
        }
    }

    private static void verifyTextureAtlasDataModel(
            final ReviewedRelease release, final VerifiedMemberResolver editorModelResolver) throws Exception {
        final RecordingInstrumentation inst = new RecordingInstrumentation();
        try (TextureAtlasDataModelCapture capture = new TextureAtlasDataModelCapture();
                VerifiedTextureAtlasDataModelHookInstaller installer =
                        VerifiedTextureAtlasDataModelHookInstaller.fromVerifiedResolver(
                                inst, editorModelResolver, release.loader(), capture)) {
            installer.install();
            final ClassFileTransformer transformer = inst.singleTransformer("TextureAtlasDataModelHookContributor");
            final String owner = editorModelResolver
                    .verifiedSelector("cubism.texture-atlas.model-image-list.init")
                    .ownerInternalName();
            ReviewedHookContributor21JarHarness.verifyTransform(
                    release, "TextureAtlasDataModelHookContributor", owner, transformer);
        }
    }

    private static void verifyNativeEditBegin(
            final ReviewedRelease release, final VerifiedMemberResolver editorModelResolver) throws Exception {
        final RecordingInstrumentation inst = new RecordingInstrumentation(release);
        try (VerifiedNativeEditBeginHookInstaller installer = VerifiedNativeEditBeginHookInstaller.fromVerifiedResolver(
                inst, editorModelResolver, release.loader())) {
            installer.install(ignored -> {});
            final List<ClassFileTransformer> transformers = inst.activeTransformers();
            assertFalse(
                    transformers.isEmpty(),
                    "NativeEditBeginHookContributor must register at least one transformer on " + release.version());
            final Set<String> owners = new LinkedHashSet<>();
            owners.add(editorModelResolver
                    .verifiedSelector(EditorHistoryIngressSelectorContract.MODELING_EDIT_ENTRY_ALIAS)
                    .ownerInternalName());
            owners.add(editorModelResolver
                    .verifiedSelector(EditorHistoryIngressSelectorContract.BASE_EDIT_ENTRY_ALIAS)
                    .ownerInternalName());
            for (final String owner : owners) {
                verifyTransformByAny(release, "NativeEditBeginHookContributor", owner, transformers);
            }
        }
    }

    private static void verifyMirrorSync(final ReviewedRelease release) throws Exception {
        final MirrorSync21JarTestBridge bridge = new MirrorSync21JarTestBridge(release.loader());
        final Set<String> targets = bridge.targetInternalNames();
        assertFalse(targets.isEmpty(), "MirrorSyncTransformer targets must not be empty");
        for (final String owner : targets) {
            ReviewedHookContributor21JarHarness.verifyTransform(
                    release, "MirrorSyncHookContributor", owner, bridge.transformer());
        }
        assertTrue(
                bridge.wovenSites() >= 5,
                "MirrorSyncHookContributor expected >= 5 woven sites on " + release.version() + " but got "
                        + bridge.wovenSites());
    }

    private static boolean verifyBoundingBoxOverlay(final ReviewedRelease release) throws Exception {
        final VerifiedMemberResolver resolver =
                release.sliceResolver(SliceRegistry.BOUNDING_BOX_OVERLAY_BUTTON, "ui-bounding-box-overlay");
        final StaticSelector updateSelector =
                resolver.verifiedSelector(BoundingBoxOverlayButtonHookInstaller.UPDATE_ALIAS);
        final StaticSelector setupButtonSelector =
                resolver.verifiedSelector(BoundingBoxOverlayButtonHookInstaller.SETUP_BUTTON_ALIAS);
        final StaticSelector vectorTimesSelector =
                resolver.verifiedSelector(BoundingBoxOverlayButtonHookInstaller.VECTOR_TIMES_ALIAS);
        final StaticSelector vectorPlusSelector =
                resolver.verifiedSelector(BoundingBoxOverlayButtonHookInstaller.VECTOR_PLUS_ALIAS);
        final int nativeSetupCalls = countStaticHelperCalls(
                release.readClassBytes(updateSelector.ownerInternalName()), updateSelector, setupButtonSelector);
        assertTrue(
                nativeSetupCalls == 2 || nativeSetupCalls == 3,
                "Unexpected native bounding-box setup call count " + nativeSetupCalls + " on " + release.version());
        final RecordingInstrumentation inst = new RecordingInstrumentation(release);
        final Registration registration = new BoundingBoxOverlayButtonHookInstaller(inst)
                .install(
                        release.loader(), updateSelector, setupButtonSelector, vectorTimesSelector, vectorPlusSelector);
        try {
            if (nativeSetupCalls == 3) {
                if (!inst.retransformedOwners().contains(updateSelector.ownerInternalName())) {
                    final ClassFileTransformer transformer =
                            inst.singleTransformer("BoundingBoxOverlayHookContributor");
                    ReviewedHookContributor21JarHarness.verifyTransform(
                            release,
                            "BoundingBoxOverlayHookContributor",
                            updateSelector.ownerInternalName(),
                            transformer);
                }
                return true;
            }
            // Releases 5.0.00-5.2.02 have 2 native setup calls; BoundingBoxOverlayButtonUpdateTransformer
            // intentionally fails closed (returns null) unless the exact 3-call host shape is present.
            final ClassFileTransformer transformer = inst.singleTransformer("BoundingBoxOverlayHookContributor");
            final byte[] raw = release.readClassBytes(updateSelector.ownerInternalName());
            assertNull(
                    transformer.transform(
                            null, release.loader(), updateSelector.ownerInternalName(), null, release.domain(), raw),
                    "BoundingBoxOverlayHookContributor must fail closed on 2-button release " + release.version());
            return false;
        } finally {
            registration.close();
        }
    }

    private static int countStaticHelperCalls(
            final byte[] classBytes, final StaticSelector methodSelector, final StaticSelector helperSelector) {
        final int[] count = {0};
        new ClassReader(classBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!methodSelector.memberName().equals(name)
                                        || !methodSelector.descriptor().equals(descriptor)) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean isInterface) {
                                        if (opcode == Opcodes.INVOKESTATIC
                                                && helperSelector
                                                        .ownerInternalName()
                                                        .equals(owner)
                                                && helperSelector.memberName().equals(mName)
                                                && helperSelector.descriptor().equals(mDesc)) {
                                            count[0]++;
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return count[0];
    }

    // -------------------------------------------------------------------------
    // Archetype 2: SliceRegistry.EMBEDDED_PANEL (-ui-embedded-panel.json)
    // -------------------------------------------------------------------------

    private static void verifyFloatingTabClose(
            final ReviewedRelease release, final VerifiedMemberResolver embeddedPanelResolver) throws Exception {
        final StaticSelector operation =
                embeddedPanelResolver.verifiedSelector("cubism.ui-panel.floating-tab-close.operation");
        final StaticSelector paletteField =
                embeddedPanelResolver.verifiedSelector("cubism.ui-panel.floating-tab-close.palette-field");
        final RecordingInstrumentation inst = new RecordingInstrumentation();
        try (VerifiedFloatingTabCloseHookInstaller installer = new VerifiedFloatingTabCloseHookInstaller(
                inst, operation, paletteField, release.loader(), LoadedClassIndex.snapshot(inst))) {
            installer.install();
            final ClassFileTransformer transformer = inst.singleTransformer("FloatingTabCloseHookContributor");
            ReviewedHookContributor21JarHarness.verifyTransform(
                    release, "FloatingTabCloseHookContributor", operation.ownerInternalName(), transformer);
        }
    }

    private static void verifyFloatingFrameDispose(
            final ReviewedRelease release, final VerifiedMemberResolver embeddedPanelResolver) throws Exception {
        final StaticSelector dispose =
                embeddedPanelResolver.verifiedSelector("cubism.ui-panel.palette-frame.raw-disposed");
        final RecordingInstrumentation inst = new RecordingInstrumentation();
        try (VerifiedFloatingFrameDisposeHookInstaller installer = new VerifiedFloatingFrameDisposeHookInstaller(
                inst, dispose, release.loader(), LoadedClassIndex.snapshot(inst))) {
            installer.install();
            final ClassFileTransformer transformer = inst.singleTransformer("FloatingFrameDisposeHookContributor");
            ReviewedHookContributor21JarHarness.verifyTransform(
                    release, "FloatingFrameDisposeHookContributor", dispose.ownerInternalName(), transformer);
        }
    }

    private static void verifyDockTabPopup(
            final ReviewedRelease release, final VerifiedMemberResolver embeddedPanelResolver) throws Exception {
        final StaticSelector operation =
                embeddedPanelResolver.verifiedSelector("cubism.ui-panel.dock-tab-popup.operation");
        final StaticSelector paletteField =
                embeddedPanelResolver.verifiedSelector("cubism.ui-panel.dock-tab-popup.palette-field");
        final StaticSelector menuAppend =
                embeddedPanelResolver.verifiedSelector("cubism.ui-panel.dock-tab-popup.menu-append");
        final RecordingInstrumentation inst = new RecordingInstrumentation();
        try (VerifiedDockTabPopupHookInstaller installer = new VerifiedDockTabPopupHookInstaller(
                inst, operation, paletteField, menuAppend, release.loader(), LoadedClassIndex.snapshot(inst))) {
            installer.install();
            final ClassFileTransformer transformer = inst.singleTransformer("DockTabPopupHookContributor");
            ReviewedHookContributor21JarHarness.verifyTransform(
                    release, "DockTabPopupHookContributor", operation.ownerInternalName(), transformer);
        }
    }

    // -------------------------------------------------------------------------
    // Archetype 3: Multi-installer & special deferred contributors
    // -------------------------------------------------------------------------

    private static void verifyEditApiDispatchAndToggle(
            final ReviewedRelease release,
            final VerifiedMemberResolver editorModelResolver,
            final AtomicInteger editApiSupportedCount,
            final AtomicInteger editToggleSupportedCount)
            throws Exception {
        final Optional<StaticSelector> dispatchSelector =
                findSelector(editorModelResolver, "cubism.integration.websocket.dispatch.on-message");
        if (dispatchSelector.isPresent()) {
            final RecordingInstrumentation inst = new RecordingInstrumentation(release);
            try (VerifiedEditApiDispatchInstaller installer = VerifiedEditApiDispatchInstaller.fromVerifiedResolver(
                    inst, editorModelResolver, release.loader())) {
                assertTrue(
                        installer.install((left, right) -> null),
                        "VerifiedEditApiDispatchInstaller must install and patch on " + release.version());
                assertTrue(
                        inst.retransformedOwners()
                                .contains(dispatchSelector.orElseThrow().ownerInternalName()),
                        "VerifiedEditApiDispatchInstaller must retransform dispatch owner on " + release.version());
                editApiSupportedCount.incrementAndGet();
            }
        }

        final Optional<StaticSelector> toggleSelector =
                findSelector(editorModelResolver, EditorIntegrationSettingsDialogSelectorContract.BUILD_HOOK_ALIAS);
        if (toggleSelector.isPresent()) {
            final RecordingInstrumentation inst = new RecordingInstrumentation(release);
            try (VerifiedEditToggleHookInstaller installer =
                    VerifiedEditToggleHookInstaller.fromVerifiedResolver(inst, editorModelResolver, release.loader())) {
                assertTrue(
                        installer.install(() -> {}),
                        "VerifiedEditToggleHookInstaller must install on " + release.version());
                final String toggleOwner = toggleSelector.orElseThrow().ownerInternalName();
                if (!inst.retransformedOwners().contains(toggleOwner)) {
                    final ClassFileTransformer transformer = inst.singleTransformer("VerifiedEditToggleHookInstaller");
                    ReviewedHookContributor21JarHarness.verifyTransform(
                            release, "EditApiDispatchHookContributor(toggle)", toggleOwner, transformer);
                }
                editToggleSupportedCount.incrementAndGet();
            }
        }
    }

    private static void verifyShaderUniform(final ReviewedRelease release) throws Exception {
        final RecordingInstrumentation inst = new RecordingInstrumentation();
        final List<String> diagnostics = new ArrayList<>();
        try (VerifiedShaderUniformInstaller.Installation installation =
                VerifiedShaderUniformInstaller.install(inst, diagnostics::add)) {
            assertNotNull(installation, "VerifiedShaderUniformInstaller must install on " + release.version());
            final ClassFileTransformer transformer = inst.singleTransformer("ShaderUniformHookContributor");
            ReviewedHookContributor21JarHarness.verifyTransform(
                    release, "ShaderUniformHookContributor", ShaderUniformTransformer.OWNER, transformer);
            assertTrue(
                    installation.patched(),
                    "ShaderUniformHookContributor must patch " + ShaderUniformTransformer.OWNER + " on "
                            + release.version() + " (diagnostics=" + diagnostics + ")");
        }
    }

    private static void verifyOwPreviewCallback(
            final ReviewedRelease release, final AtomicInteger admittedCount, final AtomicInteger declinedCount)
            throws Exception {
        final Optional<OwPreviewCameraScaleHookTarget> target = OwPreviewCameraScaleHookTarget.of(release.digest());
        if (target.isEmpty()) {
            declinedCount.incrementAndGet();
            return;
        }
        final RecordingInstrumentation inst = new RecordingInstrumentation();
        try (VerifiedOwPreviewCallbackHookInstaller installer = new VerifiedOwPreviewCallbackHookInstaller(
                inst, release.jarPath(), release.loader(), target.orElseThrow(), LoadedClassIndex.snapshot(inst))) {
            installer.install();
            final ClassFileTransformer transformer = inst.singleTransformer("OwPreviewCallbackHookContributor");
            ReviewedHookContributor21JarHarness.verifyTransform(
                    release,
                    "OwPreviewCallbackHookContributor",
                    target.orElseThrow().previewWidgetOwner(),
                    transformer);
            assertEquals(
                    1,
                    installer.matches(),
                    "OwPreviewCallbackHookContributor must match 1 site on " + release.version());
            admittedCount.incrementAndGet();
        }
    }

    private static void verifyDeformerColor(final ReviewedRelease release) throws Exception {
        try (DeformerColor21JarTestBridge bridge = new DeformerColor21JarTestBridge(release.loader())) {
            final Set<String> targets = bridge.targetInternalNames();
            assertFalse(targets.isEmpty(), "DeformerColorTransformer targets must not be empty");
            for (final String owner : targets) {
                ReviewedHookContributor21JarHarness.verifyTransform(
                        release, "DeformerColorHookContributor", owner, bridge.transformer());
            }
            assertFalse(
                    bridge.matchedParts().isEmpty(),
                    "DeformerColorHookContributor must match deformer parts on " + release.version());
        }
    }

    private static void verifyTransformByAny(
            final ReviewedRelease release,
            final String label,
            final String owner,
            final List<ClassFileTransformer> transformers)
            throws Exception {
        final byte[] raw = release.readClassBytes(owner);
        int matched = 0;
        for (final ClassFileTransformer transformer : transformers) {
            final byte[] woven = transformer.transform(null, release.loader(), owner, null, release.domain(), raw);
            if (woven != null) {
                assertFalse(
                        java.util.Arrays.equals(raw, woven),
                        label + " returned unmodified bytecode for " + owner + " on Cubism " + release.version());
                ReviewedHookContributor21JarHarness.assertValidAsmBytecode(
                        woven, owner, label + " (" + release.version() + ")");
                matched++;
            }
        }
        assertTrue(
                matched > 0,
                label + " did not rewrite " + owner + " for Cubism " + release.version() + " across "
                        + transformers.size() + " registered transformer(s)");
    }

    private static Optional<StaticSelector> findSelector(final VerifiedMemberResolver resolver, final String alias) {
        for (final StaticSelector selector : resolver.verifiedSelectors()) {
            if (alias.equals(selector.alias())) {
                return Optional.of(selector);
            }
        }
        return Optional.empty();
    }
}
