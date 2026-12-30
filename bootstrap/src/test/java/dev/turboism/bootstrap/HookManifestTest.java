package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.bootstrap.contributor.AtlasCacheReuseHookContributor;
import dev.turboism.bootstrap.contributor.AtlasTileBboxHookContributor;
import dev.turboism.bootstrap.contributor.AutoMeshGuardHookContributor;
import dev.turboism.bootstrap.contributor.BoundingBoxOverlayHookContributor;
import dev.turboism.bootstrap.contributor.ControlAppearanceHookContributor;
import dev.turboism.bootstrap.contributor.DeformerColorHookContributor;
import dev.turboism.bootstrap.contributor.DeformerTreeCustomObjectHookContributor;
import dev.turboism.bootstrap.contributor.DockTabPopupHookContributor;
import dev.turboism.bootstrap.contributor.EditApiDispatchHookContributor;
import dev.turboism.bootstrap.contributor.ExportSettingsHookContributor;
import dev.turboism.bootstrap.contributor.ExternalAppCallbackHookContributor;
import dev.turboism.bootstrap.contributor.FileChooserHistoryHookContributor;
import dev.turboism.bootstrap.contributor.FloatingFrameDisposeHookContributor;
import dev.turboism.bootstrap.contributor.FloatingTabCloseHookContributor;
import dev.turboism.bootstrap.contributor.FpsHookContributor;
import dev.turboism.bootstrap.contributor.HostDefaultsReadyHookContributor;
import dev.turboism.bootstrap.contributor.MeshEditAccelerationHookContributor;
import dev.turboism.bootstrap.contributor.MeshInterpolationHookContributor;
import dev.turboism.bootstrap.contributor.MeshMirrorHookContributor;
import dev.turboism.bootstrap.contributor.MeshToolSessionHookContributor;
import dev.turboism.bootstrap.contributor.MeshTriangulationHashHookContributor;
import dev.turboism.bootstrap.contributor.MirrorSyncHookContributor;
import dev.turboism.bootstrap.contributor.ModelOpenAccelerationHookContributor;
import dev.turboism.bootstrap.contributor.ModelingGuideHookContributor;
import dev.turboism.bootstrap.contributor.ModelingToolHookContributor;
import dev.turboism.bootstrap.contributor.NativeEditBeginHookContributor;
import dev.turboism.bootstrap.contributor.NativeUndoManagerHookContributor;
import dev.turboism.bootstrap.contributor.ObjectContextMenuHookContributor;
import dev.turboism.bootstrap.contributor.OwPreviewCallbackHookContributor;
import dev.turboism.bootstrap.contributor.ParameterHookContributor;
import dev.turboism.bootstrap.contributor.PartsTreeCustomObjectHookContributor;
import dev.turboism.bootstrap.contributor.PerformanceProbeHookContributor;
import dev.turboism.bootstrap.contributor.PhysicsEditorHookContributor;
import dev.turboism.bootstrap.contributor.PhysicsOpenHookContributor;
import dev.turboism.bootstrap.contributor.ProjectLifecycleHookContributor;
import dev.turboism.bootstrap.contributor.RuntimeExportAccelerationHookContributor;
import dev.turboism.bootstrap.contributor.ShaderUniformHookContributor;
import dev.turboism.bootstrap.contributor.SlidableIntDragHookContributor;
import dev.turboism.bootstrap.contributor.SwingUndoHookContributor;
import dev.turboism.bootstrap.contributor.TemporaryDeformHookContributor;
import dev.turboism.bootstrap.contributor.TextureAtlasAutoLayoutHookContributor;
import dev.turboism.bootstrap.contributor.TextureAtlasDataModelHookContributor;
import dev.turboism.bootstrap.contributor.TextureAtlasLoadingHookContributor;
import dev.turboism.bootstrap.contributor.TriangulationEdgeIndexHookContributor;
import dev.turboism.bootstrap.contributor.TriangulationSpatialIndexHookContributor;
import dev.turboism.bootstrap.contributor.WarpAltMirrorHookContributor;
import dev.turboism.bootstrap.contributor.archive.DocumentArchiveHookContributor;
import dev.turboism.bootstrap.contributor.modeling.ModelingSoloHookContributor;
import dev.turboism.bootstrap.contributor.ui.CanvasOverlayHookContributor;
import dev.turboism.bootstrap.installer.VerifiedModelUpdateSkipInstaller;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Pins the packaged hook manifest and the fail-closed rules of its reader.
 *
 * <p>The manifest mixes two entry forms: a fully-qualified {@link HookContributor} class name, and a
 * {@code @} token that names a {@link DeclarativeHooks} entry. Both must load in manifest order, and
 * every malformed, unknown, duplicated or identity-colliding entry must reject the whole manifest so
 * no hook installs on a manifest the reviewer did not approve.</p>
 */
final class HookManifestTest {

    @Test
    void packagedManifestLoadsEveryDeclaredContributor() throws Exception {
        final List<HookContributor> contributors = HookManifest.load(HookManifestTest.class.getClassLoader());
        assertFalse(contributors.isEmpty());
        assertEquals(
                List.of(
                        MeshMirrorHookContributor.class,
                        MeshToolSessionHookContributor.class,
                        ModelingToolHookContributor.class,
                        TemporaryDeformHookContributor.class,
                        WarpAltMirrorHookContributor.class,
                        MeshTriangulationHashHookContributor.class,
                        TextureAtlasLoadingHookContributor.class,
                        TriangulationEdgeIndexHookContributor.class,
                        TriangulationSpatialIndexHookContributor.class,
                        MeshEditAccelerationHookContributor.class,
                        AtlasTileBboxHookContributor.class,
                        AtlasCacheReuseHookContributor.class,
                        ModelOpenAccelerationHookContributor.class,
                        RuntimeExportAccelerationHookContributor.class,
                        MeshInterpolationHookContributor.class,
                        // Declarative: opt-in pipelined canvas readback.
                        DeclarativeHookContributor.class,
                        ShaderUniformHookContributor.class,
                        FpsHookContributor.class,
                        ParameterHookContributor.class,
                        ProjectLifecycleHookContributor.class,
                        FileChooserHistoryHookContributor.class,
                        ExportSettingsHookContributor.class,
                        // Entry guard of the two native Auto Mesh Generate funnels.
                        AutoMeshGuardHookContributor.class,
                        // Declarative native-optimization family: one token per install.
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        // Declarative: duplicate model-instance update coalescing.
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        // Declarative: test-only glGetError elision.
                        DeclarativeHookContributor.class,
                        // Declarative: skipped-frame upload elision, in two modes.
                        DeclarativeHookContributor.class,
                        // Declarative: line-renderer dirty-buffer split.
                        DeclarativeHookContributor.class,
                        // Declarative: skipped-frame GMesh2.setup elision.
                        DeclarativeHookContributor.class,
                        // Declarative: input-path elision, in two modes.
                        DeclarativeHookContributor.class,
                        // Declarative: test-only canvas-composite elision.
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        // Order-sensitive: must follow the uniform lifecycle transform
                        // (see META-INF/turboism/hooks).
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        NativeEditBeginHookContributor.class,
                        NativeUndoManagerHookContributor.class,
                        SwingUndoHookContributor.class,
                        EditApiDispatchHookContributor.class,
                        TextureAtlasDataModelHookContributor.class,
                        TextureAtlasAutoLayoutHookContributor.class,
                        PerformanceProbeHookContributor.class,
                        DockTabPopupHookContributor.class,
                        FloatingFrameDisposeHookContributor.class,
                        FloatingTabCloseHookContributor.class,
                        ObjectContextMenuHookContributor.class,
                        PhysicsEditorHookContributor.class,
                        // Rewrites the preview model holder class on load, which happens after install.
                        PhysicsOpenHookContributor.class,
                        BoundingBoxOverlayHookContributor.class,
                        CanvasOverlayHookContributor.class,
                        ControlAppearanceHookContributor.class,
                        // Measurement-only: no behaviour, no ordering constraints.
                        DeclarativeHookContributor.class,
                        // Declarative: zero-quality-loss clipping-mask deduplication.
                        DeclarativeHookContributor.class,
                        // Hierarchy-only incremental CModelSource.setup() form rebuilds.
                        DeclarativeHookContributor.class,
                        // Inspector shader-only property changes skip the full rebuild.
                        DeclarativeHookContributor.class,
                        // Skipped-frame sorting-info reuse and indexed GMeshContainer lookup.
                        DeclarativeHookContributor.class,
                        // Declarative hot-path family: one token per install.
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        // Declarative: warp-deform edit acceleration, one token per weave.
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        // Order-sensitive: animation baking must follow edit-drag and animation-acceleration.
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        // Declarative hot-path family continued: atlas, leak, PSD and picker weaves.
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        DeclarativeHookContributor.class,
                        PartsTreeCustomObjectHookContributor.class,
                        DeformerTreeCustomObjectHookContributor.class,
                        MirrorSyncHookContributor.class,
                        DeformerColorHookContributor.class,
                        SlidableIntDragHookContributor.class,
                        ModelingGuideHookContributor.class,
                        ModelingSoloHookContributor.class,
                        HostDefaultsReadyHookContributor.class,
                        ExternalAppCallbackHookContributor.class,
                        OwPreviewCallbackHookContributor.class,
                        DocumentArchiveHookContributor.class),
                contributors.stream().map(HookContributor::getClass).toList());
    }

    @Test
    void declarativeEntriesKeepTheirDeclaredOrderAndIdentity() throws Exception {
        final List<DeclarativeHookContributor> declarative =
                HookManifest.load(HookManifestTest.class.getClassLoader()).stream()
                        .filter(DeclarativeHookContributor.class::isInstance)
                        .map(DeclarativeHookContributor.class::cast)
                        .toList();
        assertEquals(
                DeclarativeHooks.all().stream()
                        .map(DeclarativeHooks.DeclarativeHook::reportId)
                        .toList(),
                declarative.stream().map(DeclarativeHookContributor::id).toList());
        assertEquals(
                DeclarativeHooks.all().stream()
                        .map(DeclarativeHooks.DeclarativeHook::hookId)
                        .toList(),
                declarative.stream().map(DeclarativeHookContributor::policyId).toList());
        for (final DeclarativeHookContributor contributor : declarative) {
            assertEquals(HookContributor.Phase.HOST_RESOLVED, contributor.phase(), contributor.id());
            assertInstanceOf(ReportedHookContributor.class, contributor);
        }
    }

    @Test
    void animationBakingFollowsEditDragAndAnimationAccelerationInManifestOrder() throws Exception {
        final List<HookContributor> contributors = HookManifest.load(HookManifestTest.class.getClassLoader());
        final List<String> ids = contributors.stream().map(HookContributor::id).toList();
        final int dragIndex = ids.indexOf("TURBOISM_EDIT_DRAG_RESPONSIVENESS");
        final int animIndex = ids.indexOf("TURBOISM_ANIMATION_ACCELERATION");
        final int bakingIndex = ids.indexOf("TURBOISM_ANIMATION_BAKING");
        assertTrue(dragIndex >= 0, "manifest must declare TURBOISM_EDIT_DRAG_RESPONSIVENESS");
        assertTrue(animIndex >= 0, "manifest must declare TURBOISM_ANIMATION_ACCELERATION");
        assertTrue(bakingIndex >= 0, "manifest must declare TURBOISM_ANIMATION_BAKING");
        assertTrue(bakingIndex > dragIndex, "animation baking must install after edit drag responsiveness");
        assertTrue(bakingIndex > animIndex, "animation baking must install after animation acceleration");
        assertEquals(
                HookContributor.Phase.HOST_RESOLVED,
                contributors.get(bakingIndex).phase(),
                "animation baking must install in HOST_RESOLVED phase");
    }

    @Test
    void everyDeclaredEntryReportsUnderADistinctHookIdentity() throws Exception {
        final List<HookContributor> contributors = HookManifest.load(HookManifestTest.class.getClassLoader());
        final Set<String> identities =
                contributors.stream().map(HookContributor::id).collect(Collectors.toSet());
        assertEquals(contributors.size(), identities.size(), "two entries would overwrite one installation outcome");
    }

    /**
     * A registry entry the manifest never names would be dead code, and a manifest token the registry
     * does not declare already fails to load. This pins the other direction.
     */
    @Test
    void everyDeclaredEntryIsNamedByThePackagedManifest() throws Exception {
        final Set<String> manifestIdentities = HookManifest.load(HookManifestTest.class.getClassLoader()).stream()
                .filter(DeclarativeHookContributor.class::isInstance)
                .map(HookContributor::id)
                .collect(Collectors.toSet());
        assertEquals(
                DeclarativeHooks.all().stream()
                        .map(DeclarativeHooks.DeclarativeHook::reportId)
                        .collect(Collectors.toSet()),
                manifestIdentities,
                "the registry and the packaged manifest must declare the same entries");
    }

    /**
     * Every declarative entry must serve a declared optimization, because the kill switch, the
     * diagnostics protocol and the settings row all read that catalogue row.
     */
    @Test
    void everyDeclaredEntryServesADeclaredOptimization() {
        for (final DeclarativeHooks.DeclarativeHook entry : DeclarativeHooks.all()) {
            assertTrue(
                    dev.turboism.config.optimization.OptimizationCatalog.byProtocol(entry.reportId())
                            .isPresent(),
                    entry.key() + " reports under a protocol no catalogue row claims");
        }
    }

    /**
     * The kill switch addresses {@link HookContributor#policyId()}, so the catalogue row that owns an
     * entry's protocol must also declare the id the entry exposes, or an operator cannot disable it.
     */
    @Test
    void everyDeclaredEntryExposesAHookIdItsCatalogueRowDeclares() {
        for (final DeclarativeHooks.DeclarativeHook entry : DeclarativeHooks.all()) {
            final var row = dev.turboism.config.optimization.OptimizationCatalog.byProtocol(entry.reportId())
                    .orElseThrow();
            assertTrue(
                    row.hookIds().contains(entry.hookId()),
                    entry.key() + " exposes " + entry.hookId() + " that its catalogue row does not declare");
        }
    }

    /**
     * A derived hook id is only unambiguous when the row declares exactly one. A row that declares
     * several describes several weaves, so deriving from it would pick by unordered set iteration;
     * {@link DeclarativeHooks.DeclarativeHook#of} must refuse instead.
     */
    @Test
    void aMultiIdRowCannotDeriveItsHookId() {
        final var multiIdRow = dev.turboism.config.optimization.OptimizationCatalog.UPLOAD_ELISION;
        assertTrue(multiIdRow.hookIds().size() > 1, "this guard needs a row that declares several hook ids");

        final IllegalArgumentException refused = assertThrows(
                IllegalArgumentException.class,
                () -> DeclarativeHooks.DeclarativeHook.verified(multiIdRow, VerifiedModelUpdateSkipInstaller::new));
        assertTrue(refused.getMessage().contains("must declare exactly one hook id"), refused.getMessage());
    }

    @Test
    void packagedManifestCoversEveryHookPhase() throws Exception {
        final List<HookContributor> contributors = HookManifest.load(HookManifestTest.class.getClassLoader());
        for (HookContributor.Phase phase : HookContributor.Phase.values()) {
            assertTrue(
                    contributors.stream().anyMatch(contributor -> contributor.phase() == phase),
                    "manifest declares no " + phase + " contributor");
        }
    }

    @Test
    void missingManifestFailsClosed() {
        assertThrows(HookManifest.HookManifestException.class, () -> HookManifest.load(loaderReturning(null)));
    }

    @Test
    void manifestEntriesMustImplementHookContributor() {
        final HookManifest.HookManifestException failure = assertThrows(
                HookManifest.HookManifestException.class, () -> HookManifest.load(manifest("java.lang.String")));
        assertTrue(failure.getMessage().contains("HookContributor"));
    }

    @Test
    void malformedLineFailsClosed() {
        final HookManifest.HookManifestException failure = assertThrows(
                HookManifest.HookManifestException.class, () -> HookManifest.load(manifest("not a class name")));
        assertTrue(failure.getMessage().contains("is not a class name"), failure.getMessage());
    }

    @Test
    void unknownDeclarativeTokenFailsClosed() {
        final String entry = HookManifest.DECLARATIVE_PREFIX + "verified-not-a-hook";
        final HookManifest.HookManifestException failure =
                assertThrows(HookManifest.HookManifestException.class, () -> HookManifest.load(manifest(entry)));
        assertTrue(failure.getMessage().contains("unknown declarative hook"), failure.getMessage());
    }

    @Test
    void malformedDeclarativeTokenFailsClosed() {
        final String entry = HookManifest.DECLARATIVE_PREFIX + "Verified_Not_A_Token";
        final HookManifest.HookManifestException failure =
                assertThrows(HookManifest.HookManifestException.class, () -> HookManifest.load(manifest(entry)));
        assertTrue(failure.getMessage().contains("is not a declarative hook token"), failure.getMessage());
    }

    @Test
    void duplicateEntryFailsClosed() {
        final String entry = "dev.turboism.bootstrap.contributor.FpsHookContributor";
        final HookManifest.HookManifestException failure = assertThrows(
                HookManifest.HookManifestException.class, () -> HookManifest.load(manifest(entry + "\n" + entry)));
        assertTrue(failure.getMessage().contains("duplicate entry"), failure.getMessage());
    }

    /**
     * A class entry and a declarative entry that report under one hook identity would overwrite each
     * other's installation outcome, so the reader refuses the pair instead of installing both.
     */
    @Test
    void twoContributorsWithOneHookIdentityAreRefused() {
        final DeclarativeHooks.DeclarativeHook declared = DeclarativeHooks.all().get(0);
        final HookManifest.HookManifestException failure = assertThrows(
                HookManifest.HookManifestException.class,
                () -> HookManifest.requireDistinctIdentities(List.of(
                        DeclarativeHookContributor.of(declared), new SameIdentityContributor(declared.reportId()))));
        assertTrue(failure.getMessage().contains("duplicate hook identity"), failure.getMessage());
    }

    /** Stands in for a class entry that reports under an identity a declarative entry already claims. */
    private record SameIdentityContributor(String id) implements HookContributor {

        @Override
        public Phase phase() {
            return Phase.HOST_RESOLVED;
        }

        @Override
        public boolean admitted(final HookEnvironment environment) {
            return false;
        }

        @Override
        public AutoCloseable install(final HookEnvironment environment) {
            return () -> {};
        }
    }

    private static ClassLoader loaderReturning(final InputStream stream) {
        return new ClassLoader(null) {
            @Override
            public InputStream getResourceAsStream(final String name) {
                return stream;
            }
        };
    }

    private static ClassLoader manifest(final String body) {
        return loaderReturning(new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
    }
}
