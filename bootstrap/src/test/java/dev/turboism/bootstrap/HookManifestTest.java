package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.bootstrap.contributor.archive.DocumentArchiveHookContributor;
import dev.turboism.bootstrap.contributor.archive.ModelOpenAccelerationHookContributor;
import dev.turboism.bootstrap.contributor.atlas.AtlasCacheReuseHookContributor;
import dev.turboism.bootstrap.contributor.atlas.AtlasTileBboxHookContributor;
import dev.turboism.bootstrap.contributor.atlas.TextureAtlasAutoLayoutHookContributor;
import dev.turboism.bootstrap.contributor.atlas.TextureAtlasDataModelHookContributor;
import dev.turboism.bootstrap.contributor.atlas.TextureAtlasLoadingHookContributor;
import dev.turboism.bootstrap.contributor.export.ExportSettingsHookContributor;
import dev.turboism.bootstrap.contributor.export.RuntimeExportAccelerationHookContributor;
import dev.turboism.bootstrap.contributor.lifecycle.EditApiDispatchHookContributor;
import dev.turboism.bootstrap.contributor.lifecycle.ExternalAppCallbackHookContributor;
import dev.turboism.bootstrap.contributor.lifecycle.NativeEditBeginHookContributor;
import dev.turboism.bootstrap.contributor.lifecycle.NativeUndoManagerHookContributor;
import dev.turboism.bootstrap.contributor.lifecycle.OwPreviewCallbackHookContributor;
import dev.turboism.bootstrap.contributor.lifecycle.ParameterHookContributor;
import dev.turboism.bootstrap.contributor.lifecycle.ProjectLifecycleHookContributor;
import dev.turboism.bootstrap.contributor.lifecycle.SwingUndoHookContributor;
import dev.turboism.bootstrap.contributor.mesh.AutoMeshGuardHookContributor;
import dev.turboism.bootstrap.contributor.mesh.MeshEditAccelerationHookContributor;
import dev.turboism.bootstrap.contributor.mesh.MeshInterpolationHookContributor;
import dev.turboism.bootstrap.contributor.mesh.MeshMirrorHookContributor;
import dev.turboism.bootstrap.contributor.mesh.MeshToolSessionHookContributor;
import dev.turboism.bootstrap.contributor.mesh.MeshTriangulationHashHookContributor;
import dev.turboism.bootstrap.contributor.mesh.TriangulationEdgeIndexHookContributor;
import dev.turboism.bootstrap.contributor.mesh.TriangulationSpatialIndexHookContributor;
import dev.turboism.bootstrap.contributor.modeling.DeformerColorHookContributor;
import dev.turboism.bootstrap.contributor.modeling.DeformerTreeCustomObjectHookContributor;
import dev.turboism.bootstrap.contributor.modeling.MirrorSyncHookContributor;
import dev.turboism.bootstrap.contributor.modeling.ModelingGuideHookContributor;
import dev.turboism.bootstrap.contributor.modeling.ModelingSoloHookContributor;
import dev.turboism.bootstrap.contributor.modeling.ModelingToolHookContributor;
import dev.turboism.bootstrap.contributor.modeling.PartsTreeCustomObjectHookContributor;
import dev.turboism.bootstrap.contributor.modeling.TemporaryDeformHookContributor;
import dev.turboism.bootstrap.contributor.physics.PhysicsEditorHookContributor;
import dev.turboism.bootstrap.contributor.physics.PhysicsOpenHookContributor;
import dev.turboism.bootstrap.contributor.probe.FpsHookContributor;
import dev.turboism.bootstrap.contributor.probe.PerformanceProbeHookContributor;
import dev.turboism.bootstrap.contributor.render.ShaderUniformHookContributor;
import dev.turboism.bootstrap.contributor.ui.BoundingBoxOverlayHookContributor;
import dev.turboism.bootstrap.contributor.ui.CanvasOverlayHookContributor;
import dev.turboism.bootstrap.contributor.ui.ControlAppearanceHookContributor;
import dev.turboism.bootstrap.contributor.ui.DockTabPopupHookContributor;
import dev.turboism.bootstrap.contributor.ui.FileChooserHistoryHookContributor;
import dev.turboism.bootstrap.contributor.ui.FloatingFrameDisposeHookContributor;
import dev.turboism.bootstrap.contributor.ui.FloatingTabCloseHookContributor;
import dev.turboism.bootstrap.contributor.ui.HostDefaultsReadyHookContributor;
import dev.turboism.bootstrap.contributor.ui.ObjectContextMenuHookContributor;
import dev.turboism.bootstrap.contributor.ui.SlidableIntDragHookContributor;
import dev.turboism.bootstrap.contributor.warp.WarpAltMirrorHookContributor;
import dev.turboism.bootstrap.installer.modelupdate.VerifiedModelUpdateSkipInstaller;
import dev.turboism.bootstrap.pipeline.HookManifest;
import dev.turboism.bootstrap.policy.DeclarativeHookContributor;
import dev.turboism.bootstrap.policy.DeclarativeHooks;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.ReportedHookContributor;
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
                        // [PREMAIN] (13 contributors)
                        MeshMirrorHookContributor.class,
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
                        ShaderUniformHookContributor.class,
                        // [HOST_RESOLVED] (19 class contributors + 43 declarative contributors)
                        // Declarative: opt-in pipelined canvas readback.
                        DeclarativeHookContributor.class,
                        FpsHookContributor.class,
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
                        HostDefaultsReadyHookContributor.class,
                        ExternalAppCallbackHookContributor.class,
                        OwPreviewCallbackHookContributor.class,
                        DocumentArchiveHookContributor.class,
                        ProjectLifecycleHookContributor.class,
                        FileChooserHistoryHookContributor.class,
                        ExportSettingsHookContributor.class,
                        AutoMeshGuardHookContributor.class,
                        DockTabPopupHookContributor.class,
                        FloatingFrameDisposeHookContributor.class,
                        FloatingTabCloseHookContributor.class,
                        ObjectContextMenuHookContributor.class,
                        PhysicsEditorHookContributor.class,
                        PhysicsOpenHookContributor.class,
                        ControlAppearanceHookContributor.class,
                        DeformerColorHookContributor.class,
                        SlidableIntDragHookContributor.class,
                        ModelingGuideHookContributor.class,
                        // [RUNTIME_STARTED] (17 contributors)
                        MeshToolSessionHookContributor.class,
                        ModelingToolHookContributor.class,
                        TemporaryDeformHookContributor.class,
                        ParameterHookContributor.class,
                        NativeEditBeginHookContributor.class,
                        NativeUndoManagerHookContributor.class,
                        SwingUndoHookContributor.class,
                        EditApiDispatchHookContributor.class,
                        TextureAtlasDataModelHookContributor.class,
                        TextureAtlasAutoLayoutHookContributor.class,
                        PerformanceProbeHookContributor.class,
                        BoundingBoxOverlayHookContributor.class,
                        CanvasOverlayHookContributor.class,
                        PartsTreeCustomObjectHookContributor.class,
                        DeformerTreeCustomObjectHookContributor.class,
                        MirrorSyncHookContributor.class,
                        ModelingSoloHookContributor.class),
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
        final String entry = "dev.turboism.bootstrap.contributor.probe.FpsHookContributor";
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

    @Test
    void loadPremainInstantiatesOnlyPremainContributorsWithoutLoadingLaterPhaseClasses() throws Exception {
        final java.util.Set<String> requestedClasses = java.util.concurrent.ConcurrentHashMap.newKeySet();
        final ClassLoader parent = HookManifestTest.class.getClassLoader();
        final ClassLoader tracking = new ClassLoader(parent) {
            @Override
            public Class<?> loadClass(final String name) throws ClassNotFoundException {
                requestedClasses.add(name);
                return super.loadClass(name);
            }
        };

        final HookManifest.Parsed parsed = HookManifest.parse(tracking);
        final List<HookContributor> premain = parsed.loadPremain(tracking);
        assertEquals(13, premain.size(), "packaged manifest must load exactly 13 PREMAIN contributors");
        for (final HookContributor contributor : premain) {
            assertEquals(HookContributor.Phase.PREMAIN, contributor.phase(), contributor.id());
        }
        assertFalse(
                requestedClasses.contains(ParameterHookContributor.class.getName()),
                "loadPremain must not load RUNTIME_STARTED contributor classes");
        assertFalse(
                requestedClasses.contains(FpsHookContributor.class.getName()),
                "loadPremain must not load HOST_RESOLVED contributor classes");

        final List<HookContributor> all = parsed.loadAll(tracking, premain);
        assertEquals(92, all.size(), "loadAll must load all 92 contributors");
        for (int i = 0; i < premain.size(); i++) {
            assertSame(
                    premain.get(i),
                    all.get(i),
                    "loadAll must reuse the exact PREMAIN contributor instances already instantiated");
        }
    }

    @Test
    void loadPremainDefersDeclarativeValidationUntilLoadAll() throws Exception {
        final ClassLoader parent = HookManifestTest.class.getClassLoader();
        final String body = "[PREMAIN]\n"
                + MeshMirrorHookContributor.class.getName() + "\n"
                + "[HOST_RESOLVED]\n"
                + HookManifest.DECLARATIVE_PREFIX + "verified-not-a-hook\n";
        final ClassLoader loader = new ClassLoader(parent) {
            @Override
            public InputStream getResourceAsStream(final String name) {
                if (HookManifest.RESOURCE.equals(name)) {
                    return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
                }
                return super.getResourceAsStream(name);
            }
        };
        final HookManifest.Parsed parsed = HookManifest.parse(loader);
        final List<HookContributor> premain = parsed.loadPremain(loader);
        assertEquals(1, premain.size());
        assertInstanceOf(MeshMirrorHookContributor.class, premain.get(0));
        final HookManifest.HookManifestException failure =
                assertThrows(HookManifest.HookManifestException.class, () -> parsed.loadAll(loader, premain));
        assertTrue(failure.getMessage().contains("unknown declarative hook"), failure.getMessage());
    }

    @Test
    void invalidPhaseSectionOrPhaseMismatchFailsClosed() {
        final ClassLoader parent = HookManifestTest.class.getClassLoader();
        final HookManifest.HookManifestException unknownSection = assertThrows(
                HookManifest.HookManifestException.class, () -> HookManifest.parse(manifest("[UNKNOWN]\n")));
        assertTrue(unknownSection.getMessage().contains("unknown phase header"), unknownSection.getMessage());

        final HookManifest.HookManifestException declarativeInPremain = assertThrows(
                HookManifest.HookManifestException.class,
                () -> HookManifest.parse(manifest("[PREMAIN]\n@verified-fps\n")));
        assertTrue(declarativeInPremain.getMessage().contains("HOST_RESOLVED"), declarativeInPremain.getMessage());

        final String wrongPhaseBody = "[PREMAIN]\n" + FpsHookContributor.class.getName() + "\n";
        final ClassLoader wrongPhaseLoader = new ClassLoader(parent) {
            @Override
            public InputStream getResourceAsStream(final String name) {
                if (HookManifest.RESOURCE.equals(name)) {
                    return new ByteArrayInputStream(wrongPhaseBody.getBytes(StandardCharsets.UTF_8));
                }
                return super.getResourceAsStream(name);
            }
        };
        final HookManifest.HookManifestException wrongPhase = assertThrows(
                HookManifest.HookManifestException.class,
                () -> HookManifest.parse(wrongPhaseLoader).loadPremain(wrongPhaseLoader));
        assertTrue(wrongPhase.getMessage().contains("under [PREMAIN]"), wrongPhase.getMessage());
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
