package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.adapter.cubism.temporarydeform.GeneratedTemporaryDeformCallSites;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.resolver.VerifiedClassCheck;
import dev.turboism.mapping.verification.resolver.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.resolver.VerifiedFieldHandle;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Offline verification of build-time generated {@link VerifiedCallSiteBundle} handle tables and
 * {@link GeneratedCallSiteBundleRegistry}.
 */
final class GeneratedCallSiteBundleTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int ACC_STATIC = 0x0008;

    @Test
    void registryExposesLoadableAutoCloseableBundlesWithTypedGetters() throws Exception {
        final List<GeneratedCallSiteBundleRegistry.BundleDescriptor> bundles = GeneratedCallSiteBundleRegistry.all();
        assertFalse(bundles.isEmpty(), "at least one declarative call-site bundle must be generated");

        final Set<String> fqcns = new HashSet<>();
        for (final GeneratedCallSiteBundleRegistry.BundleDescriptor bundle : bundles) {
            assertTrue(fqcns.add(bundle.qualifiedClassName()), "duplicate bundle: " + bundle.qualifiedClassName());
            final Class<?> bundleClass = Class.forName(bundle.qualifiedClassName());
            assertTrue(
                    AutoCloseable.class.isAssignableFrom(bundleClass),
                    bundle.qualifiedClassName() + " must implement AutoCloseable");
            assertTrue(Modifier.isFinal(bundleClass.getModifiers()), bundle.qualifiedClassName() + " must be final");

            final Method bindMethod = bundleClass.getMethod("bind", VerifiedMemberResolver.class);
            assertTrue(Modifier.isStatic(bindMethod.getModifiers()), "bind() must be static");
            assertEquals(bundleClass, bindMethod.getReturnType(), "bind() must return the bundle class");

            assertFalse(
                    bundle.entries().isEmpty() && bundle.subTables().isEmpty(),
                    bundle.resourceName() + " must declare at least one entry or sub-table");
            for (final GeneratedCallSiteBundleRegistry.EntryDescriptor entry : bundle.entries()) {
                final Method getter = bundleClass.getMethod(entry.name());
                assertEquals(
                        expectedJavaType(entry.kind()),
                        getter.getReturnType(),
                        bundle.className() + "." + entry.name() + "() return type mismatch");
            }
            for (final GeneratedCallSiteBundleRegistry.SubTableDescriptor subTable : bundle.subTables()) {
                final Method getter = bundleClass.getMethod(subTable.name());
                assertEquals(
                        Class.forName(subTable.qualifiedClassName()),
                        getter.getReturnType(),
                        bundle.className() + "." + subTable.name() + "() sub-table return type mismatch");
            }
        }
    }

    @Test
    void generatedBundleBindsOnceDispatchesAndClosesFailClosed() {
        final SyntheticPack pack = new SyntheticPack();
        final SyntheticView view = new SyntheticView(pack);
        final SyntheticApp app = new SyntheticApp(view);
        SyntheticApp.INSTANCE = app;

        final List<StaticSelector> selectors = List.of(
                new StaticSelector(
                        "cubism.editor-model.app-controller.instance",
                        "cubism.editor-model.app-controller.instance",
                        StaticSelector.Kind.METHOD,
                        SyntheticApp.class.getName().replace('.', '/'),
                        "instance",
                        "()" + SyntheticApp.class.descriptorString(),
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC,
                        0),
                StaticSelector.method(
                        "cubism.editor-model.app-controller.current-view",
                        SyntheticApp.class.getName().replace('.', '/'),
                        "currentView",
                        "()" + Object.class.descriptorString(),
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.classSelector(
                        "cubism.editor-model.modeling-view.class",
                        SyntheticView.class.getName().replace('.', '/')),
                StaticSelector.method(
                        "cubism.editor-model.view.complete-pack",
                        SyntheticView.class.getName().replace('.', '/'),
                        "completePack",
                        "()" + SyntheticPack.class.descriptorString(),
                        StaticSelector.ACCESS_PUBLIC));

        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.05", Set.of("test.bundle"), selectors, GeneratedCallSiteBundleTest.class.getClassLoader());

        final GeneratedTemporaryDeformCallSites sites = GeneratedTemporaryDeformCallSites.bind(resolver);
        try {
            assertSame(app, sites.appControllerInstance().invokeStatic());
            assertSame(view, sites.appControllerCurrentView().invoke(app));
            assertTrue(sites.modelingViewClass().isInstance(view));
            assertFalse(sites.modelingViewClass().isInstance(pack));
            assertSame(pack, sites.viewCompletePack().invoke(view));
        } finally {
            sites.close();
        }

        assertTrue(sites.modelingViewClass().isClosed());
        assertThrows(
                VerifiedAccessException.class,
                () -> sites.appControllerInstance().invokeStatic());
        assertThrows(
                VerifiedAccessException.class,
                () -> sites.appControllerCurrentView().invoke(app));
        assertThrows(
                VerifiedAccessException.class, () -> sites.modelingViewClass().isInstance(view));
        assertThrows(
                VerifiedAccessException.class, () -> sites.viewCompletePack().invoke(view));
    }

    @Test
    void everyRegistryEntryMatchesMaterializedVerificationRecordsAcrossReviewedVersions() throws IOException {
        final Path verificationDir = projectRoot().resolve("build/generated/verification");
        assertTrue(Files.isDirectory(verificationDir), "missing verification records directory: " + verificationDir);

        final Set<String> reviewedVersions = ReviewedHostArtifacts.reviewedCubismVersions();
        final Map<String, Map<String, JsonNode>> recordsByVersion = new HashMap<>();
        try (Stream<Path> files = Files.list(verificationDir)) {
            for (final Path file : files.filter(p -> p.getFileName().toString().endsWith(".json"))
                    .toList()) {
                final JsonNode doc = JSON.readTree(Files.readString(file));
                final String version = doc.path("cubismVersion").asText();
                if (!reviewedVersions.contains(version)) {
                    continue;
                }
                final Map<String, JsonNode> selectors =
                        recordsByVersion.computeIfAbsent(version, ignored -> new HashMap<>());
                for (final JsonNode selector : doc.path("selectors")) {
                    final String alias = selector.path("alias").asText();
                    if (!alias.isEmpty()) {
                        selectors.put(alias, selector);
                    }
                }
            }
        }
        assertEquals(reviewedVersions, recordsByVersion.keySet(), "all reviewed Cubism versions must have records");

        for (final GeneratedCallSiteBundleRegistry.BundleDescriptor bundle : GeneratedCallSiteBundleRegistry.all()) {
            for (final GeneratedCallSiteBundleRegistry.EntryDescriptor entry : bundle.entries()) {
                int matchedVersions = 0;
                for (final String version : reviewedVersions) {
                    final JsonNode selector = recordsByVersion.get(version).get(entry.alias());
                    if (selector == null) {
                        assertTrue(
                                entry.optional(),
                                bundle.resourceName()
                                        + ": non-optional entry "
                                        + entry.name()
                                        + " ("
                                        + entry.alias()
                                        + ") missing in "
                                        + version);
                        continue;
                    }
                    matchedVersions++;
                    final String rawKind = selector.path("kind").asText();
                    final String actualKind = ("method".equals(rawKind)
                                    && "<init>"
                                            .equals(selector.path("memberName").asText()))
                            ? "constructor"
                            : rawKind;
                    assertEquals(
                            expectedSelectorKind(entry.kind()),
                            actualKind,
                            bundle.resourceName() + " " + entry.alias() + " kind in " + version);
                    final Boolean expectedStatic = expectedStaticFlag(entry.kind());
                    if (expectedStatic != null) {
                        final boolean actualStatic =
                                (selector.path("requiredAccessFlags").asInt() & ACC_STATIC) != 0;
                        assertEquals(
                                expectedStatic,
                                actualStatic,
                                bundle.resourceName() + " " + entry.alias() + " static flag in " + version);
                    }
                }
                assertTrue(
                        matchedVersions > 0,
                        bundle.resourceName() + ": entry " + entry.alias() + " never matched any reviewed version");
            }
        }
    }

    private static Class<?> expectedJavaType(final GeneratedCallSiteBundleRegistry.HandleKind kind) {
        return switch (kind) {
            case METHOD, STATIC_METHOD -> VerifiedMethodCallSite.class;
            case CONSTRUCTOR -> VerifiedConstructorCallSite.class;
            case FIELD, WRITABLE_FIELD, STATIC_FIELD -> VerifiedFieldHandle.class;
            case CLASS -> VerifiedClassCheck.class;
        };
    }

    private static String expectedSelectorKind(final GeneratedCallSiteBundleRegistry.HandleKind kind) {
        return switch (kind) {
            case METHOD, STATIC_METHOD -> "method";
            case CONSTRUCTOR -> "constructor";
            case FIELD, WRITABLE_FIELD, STATIC_FIELD -> "field";
            case CLASS -> "class";
        };
    }

    private static Boolean expectedStaticFlag(final GeneratedCallSiteBundleRegistry.HandleKind kind) {
        return switch (kind) {
            case METHOD, FIELD, WRITABLE_FIELD -> Boolean.FALSE;
            case STATIC_METHOD, STATIC_FIELD -> Boolean.TRUE;
            case CONSTRUCTOR, CLASS -> null;
        };
    }

    private static Path projectRoot() {
        Path cursor = Path.of("").toAbsolutePath();
        while (cursor != null && !Files.exists(cursor.resolve("settings.gradle.kts"))) {
            cursor = cursor.getParent();
        }
        assertNotNull(cursor, "project root not found");
        return cursor;
    }

    public static final class SyntheticApp {
        static SyntheticApp INSTANCE;
        private final Object view;

        SyntheticApp(final Object view) {
            this.view = view;
        }

        public static SyntheticApp instance() {
            return INSTANCE;
        }

        public Object currentView() {
            return view;
        }
    }

    public static final class SyntheticView {
        private final SyntheticPack pack;

        SyntheticView(final SyntheticPack pack) {
            this.pack = pack;
        }

        public SyntheticPack completePack() {
            return pack;
        }
    }

    public static final class SyntheticPack {}
}
