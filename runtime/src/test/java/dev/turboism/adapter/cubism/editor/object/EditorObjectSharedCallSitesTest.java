package dev.turboism.adapter.cubism.editor.object;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class EditorObjectSharedCallSitesTest {

    private static final String OWNER = SampleHost.class.getName().replace('.', '/');

    @Test
    void objectSubCallSitesCloseIndependentlyWithoutClosingSharedObjectCallSites() {
        final VerifiedMemberResolver resolver = createResolver();
        try (GeneratedEditorObjectCallSites shared = GeneratedEditorObjectCallSites.bind(resolver)) {
            assertFalse(shared.isClosed());

            final GeneratedEditorObjectReadCallSites readSites = GeneratedEditorObjectReadCallSites.bind(resolver);
            readSites.close();
            assertTrue(readSites.isClosed());
            assertFalse(
                    shared.isClosed(),
                    "Closing GeneratedEditorObjectReadCallSites must not close shared GeneratedEditorObjectCallSites");

            final GeneratedEditorObjectWriteCallSites writeSites = GeneratedEditorObjectWriteCallSites.bind(resolver);
            writeSites.close();
            assertTrue(writeSites.isClosed());
            assertFalse(
                    shared.isClosed(),
                    "Closing GeneratedEditorObjectWriteCallSites must not close shared GeneratedEditorObjectCallSites");

            final GeneratedEditorObjectHierarchyEditCallSites hierarchySites =
                    GeneratedEditorObjectHierarchyEditCallSites.bind(resolver);
            hierarchySites.close();
            assertTrue(hierarchySites.isClosed());
            assertFalse(
                    shared.isClosed(),
                    "Closing GeneratedEditorObjectHierarchyEditCallSites must not close shared GeneratedEditorObjectCallSites");

            assertEquals("app", shared.appControllerInstanceStatic().invokeStatic());
        }
    }

    @Test
    void standaloneObjectSubCallSitesCloseTheirOwnedConstructors() {
        final VerifiedMemberResolver resolver = createResolver();

        final GeneratedEditorObjectReadCallSites readSites = GeneratedEditorObjectReadCallSites.bind(resolver);
        final var ownedRead = readSites.constructors().appControllerInstanceStatic();
        readSites.close();
        assertTrue(readSites.isClosed());
        assertThrows(VerifiedAccessException.class, ownedRead::invokeStatic);

        final GeneratedEditorObjectWriteCallSites writeSites = GeneratedEditorObjectWriteCallSites.bind(resolver);
        final var ownedWrite = writeSites.constructors().appControllerInstanceStatic();
        writeSites.close();
        assertTrue(writeSites.isClosed());
        assertThrows(VerifiedAccessException.class, ownedWrite::invokeStatic);

        final GeneratedEditorObjectHierarchyEditCallSites hierarchySites =
                GeneratedEditorObjectHierarchyEditCallSites.bind(resolver);
        final var ownedHierarchy = hierarchySites.constructors().appControllerInstanceStatic();
        hierarchySites.close();
        assertTrue(hierarchySites.isClosed());
        assertThrows(VerifiedAccessException.class, ownedHierarchy::invokeStatic);
    }

    @Test
    void objectSubmodulesLeaveSharedObjectCallSitesOpenWhenClosed() {
        final VerifiedMemberResolver resolver = createResolver();
        try (GeneratedEditorObjectCallSites shared = GeneratedEditorObjectCallSites.bind(resolver)) {
            final EditorObjectReadCore core =
                    new EditorObjectReadCore(resolver, (id, model) -> {}, null, null, null, shared);
            core.handles();
            core.close();
            assertFalse(shared.isClosed());

            final EditorObjectWriteAccess writeAccess =
                    new EditorObjectWriteAccess(resolver, null, null, null, null, null, shared);
            writeAccess.handles();
            writeAccess.close();
            assertFalse(shared.isClosed());

            final EditorObjectHierarchyEditAccess hierarchyAccess =
                    new EditorObjectHierarchyEditAccess(resolver, (id, model) -> {}, null, null, shared);
            hierarchyAccess.handles();
            hierarchyAccess.close();
            assertFalse(shared.isClosed());
        }
    }

    @Test
    void readCallSitesPrebindsSharedSelectorsAndRejectsAfterClose() {
        final VerifiedMemberResolver resolver = createResolver();
        final GeneratedEditorObjectReadCallSites readSites = GeneratedEditorObjectReadCallSites.bind(resolver);
        final var appInstance = readSites.appControllerInstance();
        assertEquals("app", appInstance.invokeStatic());
        assertSame(appInstance, readSites.appControllerInstance());
        assertThrows(VerifiedAccessException.class, readSites::floatColorAlpha);
        assertThrows(
                VerifiedAccessException.class,
                () -> EditorObjectCallSiteRouting.sourceFlagSite(readSites, "cubism.editor-model.unknown"));
        assertThrows(
                VerifiedAccessException.class,
                () -> EditorObjectCallSiteRouting.glueTargetSite(readSites, "cubism.editor-model.unknown"));

        readSites.close();
        assertTrue(readSites.isClosed());
        assertThrows(VerifiedAccessException.class, appInstance::invokeStatic);
    }

    @Test
    void writeCallSitesPrebindsSharedAndConstructorsAndRejectsAfterClose() {
        final VerifiedMemberResolver resolver = createResolver();
        try (GeneratedEditorObjectCallSites shared = GeneratedEditorObjectCallSites.bind(resolver)) {
            final GeneratedEditorObjectWriteCallSites writeSites = GeneratedEditorObjectWriteCallSites.bind(resolver);
            final var appInstance = writeSites.appControllerInstance();
            final var positions = writeSites.artMeshSourcePositions();
            assertEquals("app", appInstance.invokeStatic());
            assertSame(appInstance, writeSites.appControllerInstance());
            assertEquals("positions", positions.invoke(new SampleHost()));
            assertThrows(VerifiedAccessException.class, writeSites::artMeshSourceSetPositions);
            assertThrows(
                    VerifiedAccessException.class,
                    () -> EditorObjectCallSiteRouting.sourceFlagWriteSite(writeSites, "cubism.editor-model.unknown"));
            assertThrows(
                    VerifiedAccessException.class,
                    () -> EditorObjectCallSiteRouting.opacitySite(writeSites, "cubism.editor-model.unknown"));
            assertThrows(
                    VerifiedAccessException.class,
                    () -> EditorObjectCallSiteRouting.colorSite(writeSites, "cubism.editor-model.unknown"));

            writeSites.close();
            assertFalse(shared.isClosed());
            assertTrue(writeSites.isClosed());
            assertThrows(VerifiedAccessException.class, appInstance::invokeStatic);
            assertThrows(VerifiedAccessException.class, () -> positions.invoke(new SampleHost()));
        }
    }

    @Test
    void hierarchyEditCallSitesPrebindsSharedAndConstructorsAndRejectsAfterClose() {
        final VerifiedMemberResolver resolver = createResolver();
        try (GeneratedEditorObjectCallSites shared = GeneratedEditorObjectCallSites.bind(resolver)) {
            final GeneratedEditorObjectHierarchyEditCallSites hierarchySites =
                    GeneratedEditorObjectHierarchyEditCallSites.bind(resolver);
            final var appInstance = hierarchySites.appControllerInstance();
            final var coordCanvas = hierarchySites.coordTypeCanvas();
            assertEquals("app", appInstance.invokeStatic());
            assertSame(appInstance, hierarchySites.appControllerInstance());
            assertEquals("canvas", coordCanvas.invokeStatic());
            assertThrows(VerifiedAccessException.class, hierarchySites::modelSourceRootPart);
            assertThrows(
                    VerifiedAccessException.class,
                    () -> EditorObjectCallSiteRouting.keyformsSite(hierarchySites, "cubism.editor-model.unknown"));
            assertThrows(
                    VerifiedAccessException.class,
                    () -> EditorObjectCallSiteRouting.registeredSite(hierarchySites, "cubism.editor-model.unknown"));
            assertThrows(
                    VerifiedAccessException.class,
                    () -> EditorObjectCallSiteRouting.paletteSite(hierarchySites, "cubism.editor-model.unknown"));
            assertThrows(
                    VerifiedAccessException.class,
                    () -> EditorObjectCallSiteRouting.idSetterSite(hierarchySites, "cubism.editor-model.unknown"));

            hierarchySites.close();
            assertFalse(shared.isClosed());
            assertTrue(hierarchySites.isClosed());
            assertThrows(VerifiedAccessException.class, appInstance::invokeStatic);
            assertThrows(VerifiedAccessException.class, coordCanvas::invokeStatic);
        }
    }

    private static VerifiedMemberResolver createResolver() {
        final List<StaticSelector> selectors = List.of(
                new StaticSelector(
                        "cubism.editor-model.app-controller.instance",
                        "cubism.editor-model.app-controller.instance",
                        StaticSelector.Kind.METHOD,
                        OWNER,
                        "appInstance",
                        "()Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC,
                        0),
                new StaticSelector(
                        "cubism.editor-model.art-mesh-source.positions",
                        "cubism.editor-model.art-mesh-source.positions",
                        StaticSelector.Kind.METHOD,
                        OWNER,
                        "meshPositions",
                        "()Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC,
                        StaticSelector.ACCESS_STATIC),
                new StaticSelector(
                        "cubism.editor-model.coord-type.canvas",
                        "cubism.editor-model.coord-type.canvas",
                        StaticSelector.Kind.METHOD,
                        OWNER,
                        "canvasCoordType",
                        "()Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC,
                        0));
        return TestVerifiedResolvers.create(
                "editor-model",
                Set.of("editor.object.shared"),
                selectors,
                EditorObjectSharedCallSitesTest.class.getClassLoader());
    }

    public static final class SampleHost {
        public static String appInstance() {
            return "app";
        }

        public String meshPositions() {
            return "positions";
        }

        public static String canvasCoordType() {
            return "canvas";
        }
    }
}
