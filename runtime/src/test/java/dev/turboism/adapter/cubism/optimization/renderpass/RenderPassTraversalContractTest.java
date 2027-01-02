package dev.turboism.adapter.cubism.optimization.renderpass;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.config.optimization.Optimization;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BiFunction;
import kotlin.Pair;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Offline contract tests for {@link RenderPassTraversalTarget} and {@link RenderPassTraversalBridge}.
 */
final class RenderPassTraversalContractTest {

    private static final int EXPECTED_TOTAL_TARGETS = 21;
    private static final int EXPECTED_RECURSIVE_TARGETS = 6;
    private static final String TABLE = RenderPassTraversalTarget.TARGET_TABLE;
    private static final String RENDER_SYSTEM_OWNER_VALUE = "renderSystemOwner";
    private static final String RENDER_IMPL_DESCRIPTOR_VALUE = "renderImplDescriptor";
    private static final String SHADER_HELPER_OWNER_VALUE = "shaderHelperOwner";
    private static final String HAS_RECURSIVE_TRAVERSE_METHOD_FLAG = "hasRecursiveTraverseMethod";
    private static final String EXPECTED_SITES_VALUE = "expectedSites";
    private static final HostArtifactDigest UNREVIEWED_DIGEST = new HostArtifactDigest(1024, "0".repeat(64));

    @Test
    void targetsCoverAllReviewedReleasesWithTableRoutedContracts() {
        final List<RenderPassTraversalTarget> targets = RenderPassTraversalTarget.all();
        assertEquals(EXPECTED_TOTAL_TARGETS, targets.size());
        assertTrue(RenderPassTraversalTarget.of(UNREVIEWED_DIGEST).isEmpty());

        final long recursive = targets.stream()
                .filter(RenderPassTraversalTarget::hasRecursiveTraverseMethod)
                .count();
        assertEquals(EXPECTED_RECURSIVE_TARGETS, recursive);

        for (final RenderPassTraversalTarget target : targets) {
            final String version = target.version();
            assertEquals(TargetClassTable.value(TABLE, version, RENDER_SYSTEM_OWNER_VALUE), target.renderSystemOwner());
            assertEquals(
                    TargetClassTable.value(TABLE, version, RENDER_IMPL_DESCRIPTOR_VALUE),
                    target.renderImplDescriptor());
            assertEquals(TargetClassTable.value(TABLE, version, SHADER_HELPER_OWNER_VALUE), target.shaderHelperOwner());
            assertEquals(
                    TargetClassTable.flag(TABLE, version, HAS_RECURSIVE_TRAVERSE_METHOD_FLAG),
                    target.hasRecursiveTraverseMethod());
            assertEquals(
                    Integer.parseInt(TargetClassTable.value(TABLE, version, EXPECTED_SITES_VALUE)),
                    target.expectedSites());
            assertTrue(TargetClassTable.classes(TABLE, version).contains(target.renderSystemOwner()));
            assertTrue(
                    target.shaderDefaultDescriptor().startsWith("(L" + target.shaderHelperOwner() + ";"),
                    target.shaderDefaultDescriptor());
            assertFalse(target.dependencies().isEmpty());
        }
    }

    @Test
    void bridgePublishesAndRestoresPreCachedLabelsAcrossBounds() {
        final String preKey = RenderPassTraversalBridge.PRE_DRAW_LABELS_PROPERTY;
        final String postKey = RenderPassTraversalBridge.POST_DRAW_LABELS_PROPERTY;
        final Object prevPre = System.getProperties().get(preKey);
        final Object prevPost = System.getProperties().get(postKey);
        try (RenderPassTraversalBridge bridge = new RenderPassTraversalBridge()) {
            assertFalse(bridge.active());
            bridge.install();
            bridge.install();
            assertTrue(bridge.active());

            final String[] preTable = (String[]) System.getProperties().get(preKey);
            final String[] postTable = (String[]) System.getProperties().get(postKey);
            assertEquals(RenderPassTraversalBridge.LABEL_CACHE_SIZE, preTable.length);
            assertEquals(RenderPassTraversalBridge.LABEL_CACHE_SIZE, postTable.length);
            assertEquals("pre draw[0]", preTable[0]);
            assertEquals("post draw[4095]", postTable[RenderPassTraversalBridge.LABEL_CACHE_SIZE - 1]);
            assertEquals("pre draw[-1]", RenderPassTraversalBridge.preDrawLabel(-1));
            assertEquals("post draw[4096]", RenderPassTraversalBridge.postDrawLabel(4096));

            bridge.close();
            assertFalse(bridge.active());
            assertEquals(prevPre, System.getProperties().get(preKey));
            assertEquals(prevPost, System.getProperties().get(postKey));
        } finally {
            if (prevPre == null) System.getProperties().remove(preKey);
            else System.getProperties().put(preKey, prevPre);
            if (prevPost == null) System.getProperties().remove(postKey);
            else System.getProperties().put(postKey, prevPost);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void bridgeCompilesCanonicalUniformPairResolverAndRestoresPropertyOnClose(@TempDir final Path tempDir)
            throws Exception {
        final String pairKey = RenderPassTraversalBridge.UNIFORM_PAIR_PROPERTY;
        final Object prevPair = System.getProperties().get(pairKey);
        final URL kotlinJar = Pair.class.getProtectionDomain().getCodeSource().getLocation();
        assertNotNull(kotlinJar);
        try (URLClassLoader hostLoader = new URLClassLoader(
                        new URL[] {tempDir.toUri().toURL(), kotlinJar}, ClassLoader.getPlatformClassLoader());
                RenderPassTraversalBridge bridge = new RenderPassTraversalBridge(hostLoader)) {
            assertTrue(bridge.hasUniformPairResolver());
            bridge.install();

            final Object published = System.getProperties().get(pairKey);
            assertTrue(published instanceof BiFunction<?, ?, ?>);
            final BiFunction<Object, Object, Object> resolver = (BiFunction<Object, Object, Object>) published;

            final Object base1 = resolver.apply("baseColor", null);
            final Object base2 = resolver.apply(new String("baseColor"), null);
            final Object mult1 = resolver.apply("multiplyColor", null);
            final Object screen1 = resolver.apply("screenColor", null);
            final Object custom1 = resolver.apply("pointSteps", 7);
            final Object custom2 = resolver.apply("pointSteps", 7);
            assertTrue(base1.getClass().getClassLoader() == hostLoader || base1 instanceof Pair);
            assertSame(base1, base2);
            assertSame(mult1, resolver.apply(new String("multiplyColor"), null));
            assertSame(screen1, resolver.apply(new String("screenColor"), null));
            assertSame(custom1, custom2);

            bridge.close();
            if (prevPair == null) {
                assertNull(System.getProperties().get(pairKey));
            } else {
                assertSame(prevPair, System.getProperties().get(pairKey));
            }
        } finally {
            if (prevPair == null) System.getProperties().remove(pairKey);
            else System.getProperties().put(pairKey, prevPair);
        }
    }

    @Test
    void catalogEntryPersistsAsHotpathLauncherOptimization() {
        final Optimization entry = OptimizationCatalog.RENDER_PASS_TRAVERSAL;
        assertTrue(entry.persisted());
        assertEquals(Optimization.Access.PERSISTED_LAUNCHER, entry.access());
        assertEquals("renderPassTraversal", entry.key());
        assertEquals("render-pass-traversal", entry.contributionId());
        assertEquals("turboism.optimization.renderPassTraversal", entry.property());
        assertEquals(List.of("TURBOISM_RENDER_PASS_TRAVERSAL"), entry.protocols());
        assertTrue(entry.relations().isEmpty());
    }
}
