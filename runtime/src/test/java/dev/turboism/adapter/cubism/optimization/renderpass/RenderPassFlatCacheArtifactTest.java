package dev.turboism.adapter.cubism.optimization.renderpass;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link RenderPassSceneInvalidationTransformer} across all 21 reviewed Cubism Editor
 * JARs (strict ASM verification + composition with {@link RenderEntityMaterialTransformer}) and
 * validates live end-to-end invalidation, no-op setter guards, sort-prep reuse, and pooled
 * traversal stack reuse on both Cubism 5.0.00 and Cubism 5.3.05.
 */
@ReviewedCubismArtifactTest
final class RenderPassFlatCacheArtifactTest {

    private static final String REF_DIR_PROPERTY = "turboism.test.cubismRefDir";
    private static final String REF_DIR_ENV = "TURBOISM_CUBISM_REF";
    private static final String CUBISM_JAR = "Live2D_Cubism.jar";
    private static final String LIVE2D_PREFIX = "com.live2d.";
    private static final int EXPECTED_REVIEWED_VERSIONS =
            ReviewedHostArtifacts.reviewedCubismVersions().size();

    @Test
    void sceneInvalidationTransformerRewritesAll21VersionsComposesWithEntityMaterialAndVerifiesStrict()
            throws Exception {
        final Path root = referenceRoot();
        final List<RenderPassTraversalTarget> targets = RenderPassTraversalTarget.all();
        assertEquals(EXPECTED_REVIEWED_VERSIONS, targets.size());

        int checked = 0;
        for (final RenderPassTraversalTarget target : targets) {
            final Path jarPath = root.resolve(target.version()).resolve(CUBISM_JAR);
            if (!Files.isRegularFile(jarPath)) {
                continue;
            }
            checked++;
            assertEquals(target.digest(), HostArtifactDigest.from(jarPath), "digest mismatch for " + target.version());

            final List<URL> jarUrls = collectCompanionJars(jarPath.getParent());
            try (URLClassLoader loader = new URLClassLoader(
                            jarUrls.toArray(URL[]::new), getClass().getClassLoader());
                    JarFile jar = new JarFile(jarPath.toFile())) {
                final ProtectionDomain domain = protectionDomainFor(jarPath);
                final Map<String, byte[]> refs = new LinkedHashMap<>();
                for (final String owner : RenderPassSceneInvalidationTransformer.targetOwners(target)) {
                    refs.put(owner, readClassBytes(jar, owner));
                }

                final RenderPassSceneInvalidationTransformer invalidationTransformer =
                        new RenderPassSceneInvalidationTransformer(loader, jarPath, target, refs);
                final int expectedMatches = target.hasPartRelativeDrawOrder() ? 9 : 7;
                final int expectedSites = target.hasPartRelativeDrawOrder() ? 18 : 15;
                assertEquals(expectedMatches, invalidationTransformer.expectedMatches(), target.version());
                assertEquals(expectedSites, invalidationTransformer.expectedSites(), target.version());

                // Verify composition on GEntity: RenderEntityMaterialTransformer followed by
                // RenderPassSceneInvalidationTransformer.
                final byte[] entityRef = refs.get(RenderPassTraversalTarget.ENTITY_OWNER);
                final RenderEntityMaterialTransformer entityMaterialTransformer =
                        new RenderEntityMaterialTransformer(loader, jarPath, entityRef, null);
                final byte[] entityAfterMaterial = entityMaterialTransformer.transform(
                        null, loader, RenderPassTraversalTarget.ENTITY_OWNER, null, domain, entityRef);
                assertNotNull(
                        entityAfterMaterial,
                        target.version() + ": entityMaterial failed: " + entityMaterialTransformer.failure());
                assertNull(entityMaterialTransformer.failure(), target.version());

                final Map<String, byte[]> rewrittenByDot = new LinkedHashMap<>();
                for (final Map.Entry<String, byte[]> entry : refs.entrySet()) {
                    final String owner = entry.getKey();
                    final byte[] input = RenderPassTraversalTarget.ENTITY_OWNER.equals(owner)
                            ? entityAfterMaterial
                            : entry.getValue();
                    final byte[] rewritten =
                            invalidationTransformer.transform(null, loader, owner, null, domain, input);
                    assertNotNull(
                            rewritten,
                            target.version() + " " + owner + " failed: " + invalidationTransformer.failure());
                    rewrittenByDot.put(owner.replace('/', '.'), rewritten);
                }

                assertNull(invalidationTransformer.failure(), target.version());
                assertEquals(expectedMatches, invalidationTransformer.matches(), target.version());
                assertEquals(expectedSites, invalidationTransformer.sites(), target.version());

                // Real JVM strict bytecode verification via full class linking/initialization and
                // live guard execution on every reviewed version.
                try (OverridingHostClassLoader verifyLoader = new OverridingHostClassLoader(
                                jarUrls.toArray(URL[]::new), getClass().getClassLoader(), rewrittenByDot);
                        RenderPassTraversalBridge bridge =
                                new RenderPassTraversalBridge(verifyLoader, target.matrixValuesMethod(), true)) {
                    bridge.install();
                    for (final String className : rewrittenByDot.keySet()) {
                        final Class<?> verified = Class.forName(className, true, verifyLoader);
                        assertTrue(verified.getDeclaredMethods().length > 0, target.version() + ":" + className);
                        assertTrue(
                                verified.getDeclaredConstructors().length > 0,
                                target.version() + ":ctors:" + className);
                    }
                    final Class<?> entityClass =
                            Class.forName("com.live2d.graphics3d.entity.GEntity", true, verifyLoader);
                    final Object entity = newGEntity(entityClass);
                    final Method setEnabled = entityClass.getMethod("setEnabled", boolean.class);
                    bridge.runtimeCache().tryFillFromCache(entity, 0, new ArrayList<>());
                    final long globalBefore =
                            bridge.runtimeCache().topologyEpoch().get();
                    final long beforeNoOp = bridge.runtimeCache().rootTopologyEpoch(entity);
                    assertTrue(beforeNoOp > 0L, target.version() + ": root entry must be tracked");
                    setEnabled.invoke(entity, true);
                    assertEquals(
                            beforeNoOp,
                            bridge.runtimeCache().rootTopologyEpoch(entity),
                            target.version() + ": no-op setEnabled(true)");
                    setEnabled.invoke(entity, false);
                    assertTrue(
                            bridge.runtimeCache().rootTopologyEpoch(entity) > beforeNoOp,
                            target.version() + ": setEnabled(false) must bump rootTopologyEpoch");
                    assertEquals(
                            globalBefore,
                            bridge.runtimeCache().topologyEpoch().get(),
                            target.version() + ": attached entity mutation must not bump global topologyEpoch");
                }
            }
        }
        assumeTrue(checked > 0, "No Cubism reference JARs available under " + root);
        assertEquals(EXPECTED_REVIEWED_VERSIONS, checked, "expected all 21 reviewed Cubism JARs");
    }

    @Test
    void liveInvalidationHooksAndSortPrepReuseOnCubism50And53() throws Exception {
        final Path root = referenceRoot();
        for (final String version : List.of("5.0.00", "5.3.05")) {
            final Path jarPath = root.resolve(version).resolve(CUBISM_JAR);
            assumeTrue(Files.isRegularFile(jarPath), "Missing Cubism JAR for " + version);
            verifyLiveInvalidationAndSortPrep(jarPath, version);
        }
    }

    private void verifyLiveInvalidationAndSortPrep(final Path jarPath, final String version) throws Exception {
        final RenderPassTraversalTarget target =
                RenderPassTraversalTarget.forReviewedVersion(version).orElseThrow();
        final ProtectionDomain domain = protectionDomainFor(jarPath);
        final Map<String, byte[]> overriddenBytes = new LinkedHashMap<>();

        try (URLClassLoader inspectLoader = new URLClassLoader(
                        new URL[] {jarPath.toUri().toURL()}, getClass().getClassLoader());
                JarFile jar = new JarFile(jarPath.toFile())) {
            final Map<String, byte[]> refs = new LinkedHashMap<>();
            for (final String owner : RenderPassSceneInvalidationTransformer.targetOwners(target)) {
                refs.put(owner, readClassBytes(jar, owner));
            }
            final RenderPassSceneInvalidationTransformer invalidationTransformer =
                    new RenderPassSceneInvalidationTransformer(inspectLoader, jarPath, target, refs);
            for (final Map.Entry<String, byte[]> entry : refs.entrySet()) {
                final byte[] rewritten = invalidationTransformer.transform(
                        null, inspectLoader, entry.getKey(), null, domain, entry.getValue());
                assertNotNull(rewritten, version + ":" + entry.getKey() + " -> " + invalidationTransformer.failure());
                overriddenBytes.put(entry.getKey().replace('/', '.'), rewritten);
            }
        }

        final List<URL> jarUrls = collectCompanionJars(jarPath.getParent());
        try (OverridingHostClassLoader hostLoader = new OverridingHostClassLoader(
                        jarUrls.toArray(URL[]::new), getClass().getClassLoader(), overriddenBytes);
                RenderPassTraversalBridge bridge =
                        new RenderPassTraversalBridge(hostLoader, target.matrixValuesMethod(), true)) {
            bridge.install();
            final RenderPassRuntimeCache cache = bridge.runtimeCache();

            final Class<?> entityClass = Class.forName("com.live2d.graphics3d.entity.GEntity", true, hostLoader);
            final Class<?> meshRendererClass =
                    Class.forName("com.live2d.graphics3d.component.GMeshRenderer", true, hostLoader);
            final Class<?> cameraClass = Class.forName("com.live2d.graphics3d.GCamera", true, hostLoader);

            final Object root = newGEntity(entityClass);
            final Object overlayRoot = newGEntity(entityClass);
            final Object rootB = newGEntity(entityClass);
            final Object childA = newGEntity(entityClass);
            final Object childB = newGEntity(entityClass);
            final Object absentChild = newGEntity(entityClass);

            final Object rendererA = meshRendererClass.getDeclaredConstructor().newInstance();
            final Object rendererB = meshRendererClass.getDeclaredConstructor().newInstance();
            final Object overlayRenderer =
                    meshRendererClass.getDeclaredConstructor().newInstance();

            final Method setEnabled = entityClass.getMethod("setEnabled", boolean.class);
            final Method getChildren = entityClass.getMethod("getChildren");
            final Method setRenderer = entityClass.getMethod(
                    "setRenderer", Class.forName("com.live2d.graphics3d.component.AGRenderer", true, hostLoader));
            final Method internalSetRendererChanged = entityClass.getMethod("internal_setRendererChanged");
            final Object rootChildren = getChildren.invoke(root);
            final Object rootBChildren = getChildren.invoke(rootB);
            final Object childAChildren = getChildren.invoke(childA);
            final Method entitiesAdd = rootChildren.getClass().getMethod("add", entityClass, int.class);
            final Method entitiesRemove = rootChildren.getClass().getMethod("remove", entityClass);
            final Method entitiesRemoveAll = rootChildren.getClass().getMethod("removeAll");
            final Method entitiesRemoveAt = rootChildren.getClass().getMethod("removeAt", int.class);
            final Method entitiesSetParent = rootChildren.getClass().getMethod("internal_setParent$core", entityClass);

            // Prime flatCache entries for root, overlayRoot, and rootB so per-root epochs are tracked.
            final ArrayList<Object> overlayOut = new ArrayList<>();
            final long overlayMiss = cache.tryFillFromCache(overlayRoot, 0, overlayOut);
            assertTrue(overlayMiss < 0L);
            overlayOut.add(overlayRenderer);
            final long overlaySnapVersion = cache.storeSnapshot(overlayRoot, 0, -overlayMiss, overlayOut);
            assertTrue(overlaySnapVersion > 0L);

            assertTrue(cache.tryFillFromCache(root, 0, new ArrayList<>()) < 0L);
            assertTrue(cache.tryFillFromCache(rootB, 0, new ArrayList<>()) < 0L);

            final long globalBeforeAll = cache.topologyEpoch().get();
            final long overlayEpochInitial = cache.rootTopologyEpoch(overlayRoot);

            // No-op Entities.removeAll() on empty list must NOT bump rootTopologyEpoch.
            final long e0 = cache.rootTopologyEpoch(root);
            entitiesRemoveAll.invoke(rootChildren);
            assertEquals(e0, cache.rootTopologyEpoch(root), version + ": empty Entities.removeAll() must be a no-op");

            // No-op Entities.remove(absentChild) must NOT bump rootTopologyEpoch.
            entitiesRemove.invoke(rootChildren, absentChild);
            assertEquals(e0, cache.rootTopologyEpoch(root), version + ": absent Entities.remove() must be a no-op");

            entitiesAdd.invoke(rootChildren, childA, -1);
            final long e1 = cache.rootTopologyEpoch(root);
            assertTrue(e1 > e0, version + ": Entities.add must bump rootTopologyEpoch");

            // Re-adding childA at the same end position must be a no-op.
            entitiesAdd.invoke(rootChildren, childA, -1);
            assertEquals(e1, cache.rootTopologyEpoch(root), version + ": same-position Entities.add must be a no-op");

            // No-op internal_setParent$core(sameParent) must NOT bump rootTopologyEpoch.
            entitiesSetParent.invoke(childAChildren, root);
            assertEquals(
                    e1,
                    cache.rootTopologyEpoch(root),
                    version + ": no-op internal_setParent$core(sameParent) must not bump rootTopologyEpoch");

            entitiesAdd.invoke(rootChildren, childB, -1);
            final long e2 = cache.rootTopologyEpoch(root);
            assertTrue(e2 > e1, version + ": second Entities.add must bump rootTopologyEpoch");

            // No-op setEnabled(true) when already enabled must NOT bump rootTopologyEpoch.
            setEnabled.invoke(childA, true);
            assertEquals(
                    e2,
                    cache.rootTopologyEpoch(root),
                    version + ": no-op setEnabled(true) must not bump rootTopologyEpoch");

            // Actual visibility change MUST bump rootTopologyEpoch.
            setEnabled.invoke(childA, false);
            final long e3 = cache.rootTopologyEpoch(root);
            assertTrue(e3 > e2, version + ": GEntity.setEnabled(false) must bump rootTopologyEpoch");

            setEnabled.invoke(childA, true);
            final long e4 = cache.rootTopologyEpoch(root);
            assertTrue(e4 > e3, version + ": GEntity.setEnabled(true) must bump rootTopologyEpoch");

            // No-op setRenderer(null) when already null must NOT bump rootTopologyEpoch.
            setRenderer.invoke(childA, new Object[] {null});
            assertEquals(
                    e4,
                    cache.rootTopologyEpoch(root),
                    version + ": no-op setRenderer(null) must not bump rootTopologyEpoch");

            // Real setRenderer change MUST bump rootTopologyEpoch.
            setRenderer.invoke(childA, rendererA);
            final long e5 = cache.rootTopologyEpoch(root);
            assertTrue(e5 > e4, version + ": GEntity.setRenderer must bump rootTopologyEpoch");

            // No-op setRenderer(sameRenderer) must NOT bump rootTopologyEpoch (including nested
            // internal_setRendererChanged).
            setRenderer.invoke(childA, rendererA);
            assertEquals(
                    e5,
                    cache.rootTopologyEpoch(root),
                    version + ": no-op GEntity.setRenderer(sameRenderer) must not bump rootTopologyEpoch");

            // Explicit internal_setRendererChanged outside no-op setRenderer MUST bump rootTopologyEpoch.
            internalSetRendererChanged.invoke(childA);
            final long e6 = cache.rootTopologyEpoch(root);
            assertTrue(e6 > e5, version + ": GEntity.internal_setRendererChanged must bump rootTopologyEpoch");

            // GComponent.setEnabled no-op vs real change.
            final Method compSetEnabled = rendererA.getClass().getMethod("setEnabled", boolean.class);
            compSetEnabled.invoke(rendererA, true);
            assertEquals(
                    e6, cache.rootTopologyEpoch(root), version + ": no-op GComponent.setEnabled(true) must not bump");
            compSetEnabled.invoke(rendererA, false);
            final long e7 = cache.rootTopologyEpoch(root);
            assertTrue(e7 > e6, version + ": GComponent.setEnabled(false) must bump rootTopologyEpoch");
            compSetEnabled.invoke(rendererA, true);

            // Cubism 5.3.x: setIgnoreGroupRenderer no-op vs real change.
            if (target.hasIgnoreGroupRenderer()) {
                final Method setIgnoreGroup = entityClass.getMethod("setIgnoreGroupRenderer", boolean.class);
                final long beforeIgnore = cache.rootTopologyEpoch(root);
                setIgnoreGroup.invoke(childA, false);
                assertEquals(
                        beforeIgnore, cache.rootTopologyEpoch(root), version + ": no-op setIgnoreGroupRenderer(false)");
                setIgnoreGroup.invoke(childA, true);
                assertTrue(
                        cache.rootTopologyEpoch(root) > beforeIgnore,
                        version + ": setIgnoreGroupRenderer(true) must bump");
                setIgnoreGroup.invoke(childA, false);
            }

            // Cross-parent reparenting: moving childB from root -> rootB MUST invalidate BOTH root and rootB
            // while leaving overlayRoot completely untouched!
            final long rootEpochBeforeMove = cache.rootTopologyEpoch(root);
            final long rootBEpochBeforeMove = cache.rootTopologyEpoch(rootB);
            entitiesAdd.invoke(rootBChildren, childB, -1);
            assertTrue(
                    cache.rootTopologyEpoch(root) > rootEpochBeforeMove,
                    version + ": cross-parent move must invalidate old root");
            assertTrue(
                    cache.rootTopologyEpoch(rootB) > rootBEpochBeforeMove,
                    version + ": cross-parent move must invalidate new root");

            // Entities.remove and Entities.removeAt on rootB MUST bump rootB's epoch.
            final long beforeRemoveB = cache.rootTopologyEpoch(rootB);
            entitiesRemove.invoke(rootBChildren, childB);
            assertTrue(
                    cache.rootTopologyEpoch(rootB) > beforeRemoveB,
                    version + ": Entities.remove must bump rootTopologyEpoch");
            entitiesAdd.invoke(rootBChildren, childB, -1);
            final long beforeRemoveAt = cache.rootTopologyEpoch(rootB);
            entitiesRemoveAt.invoke(rootBChildren, 0);
            assertTrue(
                    cache.rootTopologyEpoch(rootB) > beforeRemoveAt,
                    version + ": Entities.removeAt must bump rootTopologyEpoch");

            // Independent overlayRoot MUST STILL HIT flatCache and have unchanged epoch & global epoch!
            assertEquals(
                    globalBeforeAll,
                    cache.topologyEpoch().get(),
                    version + ": targeted root mutations must not bump global topologyEpoch");
            assertEquals(
                    overlayEpochInitial,
                    cache.rootTopologyEpoch(overlayRoot),
                    version + ": unrelated root mutations must not bump overlayRoot epoch");
            final ArrayList<Object> overlayHit = new ArrayList<>();
            assertEquals(
                    overlaySnapVersion,
                    cache.tryFillFromCache(overlayRoot, 0, overlayHit),
                    version + ": unrelated root mutations must keep overlayRoot flatCache hitting");
            assertEquals(List.of(overlayRenderer), overlayHit);

            // Draw-order mutations bump drawOrderEpoch WITHOUT bumping rootTopologyEpoch or topologyEpoch.
            final long topoBeforeOrder = cache.rootTopologyEpoch(root);
            final long globalBeforeOrder = cache.topologyEpoch().get();
            final long drawBeforeOrder = cache.drawOrderEpoch().get();
            final Method setOrderInLayer = rendererA.getClass().getMethod("setOrderInLayer", int.class);
            setOrderInLayer.invoke(rendererA, 0); // default is 0 -> no-op
            assertEquals(drawBeforeOrder, cache.drawOrderEpoch().get(), version + ": no-op setOrderInLayer(0)");
            setOrderInLayer.invoke(rendererA, 42);
            final long drawAfterOrder = cache.drawOrderEpoch().get();
            assertTrue(drawAfterOrder > drawBeforeOrder, version + ": setOrderInLayer(42) must bump drawOrderEpoch");
            assertEquals(
                    topoBeforeOrder,
                    cache.rootTopologyEpoch(root),
                    version + ": setOrderInLayer must not bump rootTopologyEpoch");
            assertEquals(
                    globalBeforeOrder,
                    cache.topologyEpoch().get(),
                    version + ": setOrderInLayer must not bump global topologyEpoch");

            // Verify sort-prep is fail-closed by default (never skips when entity transforms move!).
            final Object camera = cameraClass.getDeclaredConstructor().newInstance();
            final ArrayList<Object> renderers = new ArrayList<>();
            final long miss = cache.tryFillFromCache(root, 0, renderers);
            assertTrue(miss < 0L);
            renderers.add(rendererA);
            renderers.add(rendererB);
            final long snapVersion = cache.storeSnapshot(root, 0, -miss, renderers);
            assertTrue(snapVersion > 0L);

            // Default behavior: sort-prep MUST NOT skip even when topology/drawOrder/camera are unchanged,
            // because entity GTransform positions can change per frame during animation/editing.
            assertFalse(
                    cache.beginSortPrepCheck(snapVersion, camera, renderers),
                    version + ": sort-prep must run on first pass");
            cache.finishSortPrep();

            // Move childA's transform between passes without touching topology or drawOrderEpoch.
            final Object transformA = entityClass.getMethod("getTransform").invoke(childA);
            final Object posA = transformA.getClass().getMethod("getPosition").invoke(transformA);
            final Method setVec3 = posA.getClass().getMethod("set", float.class, float.class, float.class);
            setVec3.invoke(posA, 10.0f, 20.0f, 5.0f);

            assertFalse(
                    cache.beginSortPrepCheck(snapVersion, camera, renderers),
                    version + ": moving entity transform must NOT skip sort-prep");
            cache.finishSortPrep();
            assertEquals(0L, cache.statsSnapshot().get("sortPrepSkips"), version + ": default sortPrepSkips must be 0");

            // Opt-in sort-prep reuse (explicitly enabled via property) still honors draw-order & camera invalidation.
            final String prevSortProp = System.getProperty(RenderPassRuntimeCache.SORT_KEY_REUSE_ENABLE_PROPERTY);
            try {
                System.setProperty(RenderPassRuntimeCache.SORT_KEY_REUSE_ENABLE_PROPERTY, "true");
                cache.refreshConfig();
                assertFalse(cache.beginSortPrepCheck(snapVersion, camera, renderers));
                cache.finishSortPrep();
                assertTrue(
                        cache.beginSortPrepCheck(snapVersion, camera, renderers),
                        version + ": opt-in steady-state sort-prep should skip");

                // Mutating draw order invalidates sort-prep while flat cache still hits!
                setOrderInLayer.invoke(rendererA, 99);
                assertFalse(
                        cache.beginSortPrepCheck(snapVersion, camera, renderers),
                        version + ": drawOrder change must invalidate sort-prep");
                cache.finishSortPrep();
                assertTrue(cache.beginSortPrepCheck(snapVersion, camera, renderers));

                // Mutating camera projection matrix invalidates sort-prep!
                final Object projMatrix =
                        cameraClass.getMethod("getProjectionMatrix").invoke(camera);
                final float[] projValues = (float[]) projMatrix
                        .getClass()
                        .getMethod(target.matrixValuesMethod())
                        .invoke(projMatrix);
                projValues[0] += 1.5f;
                assertFalse(
                        cache.beginSortPrepCheck(snapVersion, camera, renderers),
                        version + ": camera matrix change must invalidate sort-prep");
                cache.finishSortPrep();
                assertTrue(cache.beginSortPrepCheck(snapVersion, camera, renderers));
            } finally {
                if (prevSortProp == null) {
                    System.clearProperty(RenderPassRuntimeCache.SORT_KEY_REUSE_ENABLE_PROPERTY);
                } else {
                    System.setProperty(RenderPassRuntimeCache.SORT_KEY_REUSE_ENABLE_PROPERTY, prevSortProp);
                }
                cache.refreshConfig();
            }

            // Flat cache STILL hits because topology didn't change!
            final ArrayList<Object> hitOut = new ArrayList<>();
            assertEquals(snapVersion, cache.tryFillFromCache(root, 0, hitOut));
            assertEquals(List.of(rendererA, rendererB), hitOut);
            assertEquals(3, cache.flatCacheSize(), version + ": root, overlayRoot, and rootB should be cached");

            // Ensure overlayRoot snapshot is present right before disposing root (in case a minor GC
            // cleared its WeakReference<Object[]> during GCamera/sort-prep above), while asserting
            // its per-root epoch has never changed.
            assertEquals(
                    overlayEpochInitial,
                    cache.rootTopologyEpoch(overlayRoot),
                    version + ": overlayRoot epoch must remain unchanged before root dispose");
            final ArrayList<Object> overlayPreDispose = new ArrayList<>();
            long overlayVersionBeforeDispose = cache.tryFillFromCache(overlayRoot, 0, overlayPreDispose);
            if (overlayVersionBeforeDispose < 0L) {
                overlayPreDispose.add(overlayRenderer);
                overlayVersionBeforeDispose =
                        cache.storeSnapshot(overlayRoot, 0, -overlayVersionBeforeDispose, overlayPreDispose);
                assertTrue(overlayVersionBeforeDispose > 0L);
            }

            // Calling GEntity.dispose() on root MUST immediately evict its flatCache entry
            // without invalidating overlayRoot or bumping global topologyEpoch.
            final Method disposeMethod = entityClass.getMethod("dispose");
            final long globalBeforeDispose = cache.topologyEpoch().get();
            disposeMethod.invoke(root);
            assertEquals(2, cache.flatCacheSize(), version + ": GEntity.dispose() must evict root from flatCache");
            assertEquals(0L, cache.rootTopologyEpoch(root), version + ": evicted root must no longer be tracked");
            assertEquals(
                    globalBeforeDispose,
                    cache.topologyEpoch().get(),
                    version + ": GEntity.dispose() on root must not bump global topologyEpoch");

            // Repeat dispose() on already-disposed root must be a no-op.
            disposeMethod.invoke(root);
            assertEquals(
                    globalBeforeDispose,
                    cache.topologyEpoch().get(),
                    version + ": repeat GEntity.dispose() must be a no-op");

            // overlayRoot STILL hits flatCache after root disposal!
            assertEquals(
                    overlayEpochInitial,
                    cache.rootTopologyEpoch(overlayRoot),
                    version + ": disposing root must not bump overlayRoot epoch");
            final ArrayList<Object> overlayAfterDispose = new ArrayList<>();
            assertEquals(
                    overlayVersionBeforeDispose,
                    cache.tryFillFromCache(overlayRoot, 0, overlayAfterDispose),
                    version + ": disposing root must not invalidate overlayRoot");
            assertEquals(List.of(overlayRenderer), overlayAfterDispose);
        }
    }

    private static Object newGEntity(final Class<?> entityClass) throws Exception {
        for (final Constructor<?> ctor : entityClass.getDeclaredConstructors()) {
            if (ctor.getParameterCount() == 0) {
                ctor.setAccessible(true);
                return ctor.newInstance();
            }
        }
        final Constructor<?> stringCtor = entityClass.getDeclaredConstructor(String.class);
        stringCtor.setAccessible(true);
        return stringCtor.newInstance("test-entity");
    }

    private static List<URL> collectCompanionJars(final Path versionDir) throws IOException {
        final List<URL> urls = new ArrayList<>();
        try (var stream = Files.list(versionDir)) {
            for (final Path path : stream.toList()) {
                if (path.getFileName().toString().endsWith(".jar")) {
                    urls.add(path.toUri().toURL());
                }
            }
        }
        return urls;
    }

    private static byte[] readClassBytes(final JarFile jar, final String owner) throws IOException {
        final JarEntry entry = jar.getJarEntry(owner + ".class");
        assertNotNull(entry, "missing class entry " + owner);
        try (var in = jar.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    private static ProtectionDomain protectionDomainFor(final Path jarPath) throws Exception {
        final CodeSource cs = new CodeSource(jarPath.toUri().toURL(), (Certificate[]) null);
        return new ProtectionDomain(cs, null);
    }

    private static Path referenceRoot() {
        final String prop = System.getProperty(REF_DIR_PROPERTY);
        if (prop != null && !prop.isBlank()) {
            return Path.of(prop);
        }
        final String env = System.getenv(REF_DIR_ENV);
        if (env != null && !env.isBlank()) {
            return Path.of(env);
        }
        return Path.of(System.getProperty("user.home"), ".local/share/cubism-reference");
    }

    private static final class OverridingHostClassLoader extends URLClassLoader {

        private final Map<String, byte[]> overrides;

        OverridingHostClassLoader(final URL[] urls, final ClassLoader parent, final Map<String, byte[]> overrides) {
            super(urls, parent);
            this.overrides = overrides;
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) {
                    final byte[] custom = overrides.get(name);
                    if (custom != null) {
                        loaded = defineClass(name, custom, 0, custom.length);
                    } else if (name.startsWith(LIVE2D_PREFIX) || name.startsWith("jp.noids.")) {
                        final URL resource = findResource(name.replace('.', '/') + ".class");
                        if (resource == null) {
                            throw new ClassNotFoundException(name);
                        }
                        try (var in = resource.openStream()) {
                            final byte[] raw = in.readAllBytes();
                            loaded = defineClass(name, raw, 0, raw.length);
                        } catch (final IOException ioe) {
                            throw new ClassNotFoundException(name, ioe);
                        }
                    } else {
                        return super.loadClass(name, resolve);
                    }
                }
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
        }
    }
}
