package dev.turboism.adapter.cubism.editor.object;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class EditorObjectSharedCallSitesTest {

    private static final String OWNER = SampleHost.class.getName().replace('.', '/');

    @Test
    void objectSubCallSitesReuseSharedObjectCallSitesWithoutClosingIt() {
        final VerifiedMemberResolver resolver = createResolver();
        try (EditorObjectCallSites shared = EditorObjectCallSites.open(resolver)) {
            assertEquals(0, shared.boundHandleCount());

            final EditorObjectReadCallSites readSites = EditorObjectReadCallSites.bind(resolver, shared);
            assertSame(shared, readSites.constructors());
            readSites.close();
            assertFalse(
                    shared.isClosed(), "Closing EditorObjectReadCallSites must not close shared EditorObjectCallSites");

            final EditorObjectWriteCallSites writeSites = EditorObjectWriteCallSites.bind(resolver, shared);
            assertSame(shared, writeSites.constructors());
            writeSites.close();
            assertFalse(
                    shared.isClosed(),
                    "Closing EditorObjectWriteCallSites must not close shared EditorObjectCallSites");

            final EditorObjectHierarchyEditCallSites hierarchySites =
                    EditorObjectHierarchyEditCallSites.bind(resolver, shared);
            assertSame(shared, hierarchySites.constructors());
            hierarchySites.close();
            assertFalse(
                    shared.isClosed(),
                    "Closing EditorObjectHierarchyEditCallSites must not close shared EditorObjectCallSites");

            assertEquals("app", shared.appControllerInstanceStatic().invokeStatic());
            assertEquals(1, shared.boundHandleCount());
        }
    }

    @Test
    void standaloneObjectSubCallSitesCloseTheirOwnedObjectCallSites() {
        final VerifiedMemberResolver resolver = createResolver();

        final EditorObjectReadCallSites readSites = EditorObjectReadCallSites.bind(resolver);
        final EditorObjectCallSites ownedRead = readSites.constructors();
        readSites.close();
        assertTrue(ownedRead.isClosed());

        final EditorObjectWriteCallSites writeSites = EditorObjectWriteCallSites.bind(resolver);
        final EditorObjectCallSites ownedWrite = writeSites.constructors();
        writeSites.close();
        assertTrue(ownedWrite.isClosed());

        final EditorObjectHierarchyEditCallSites hierarchySites = EditorObjectHierarchyEditCallSites.bind(resolver);
        final EditorObjectCallSites ownedHierarchy = hierarchySites.constructors();
        hierarchySites.close();
        assertTrue(ownedHierarchy.isClosed());
    }

    @Test
    void objectSubmodulesLeaveSharedObjectCallSitesOpenWhenClosed() {
        final VerifiedMemberResolver resolver = createResolver();
        try (EditorObjectCallSites shared = EditorObjectCallSites.open(resolver)) {
            final EditorObjectReadCore core =
                    new EditorObjectReadCore(resolver, (id, model) -> {}, null, null, null, shared);
            assertSame(shared, core.handles().constructors());
            core.close();
            assertFalse(shared.isClosed());

            final EditorObjectWriteAccess writeAccess =
                    new EditorObjectWriteAccess(resolver, null, null, null, null, null, shared);
            assertSame(shared, writeAccess.handles().constructors());
            writeAccess.close();
            assertFalse(shared.isClosed());

            final EditorObjectHierarchyEditAccess hierarchyAccess =
                    new EditorObjectHierarchyEditAccess(resolver, (id, model) -> {}, null, null, shared);
            assertSame(shared, hierarchyAccess.handles().constructors());
            hierarchyAccess.close();
            assertFalse(shared.isClosed());
        }
    }

    @Test
    void readCallSitesDelegatesSharedSelectorsLazilyAndRejectsAfterClose() {
        final VerifiedMemberResolver resolver = createResolver();
        final EditorObjectReadCallSites readSites = EditorObjectReadCallSites.bind(resolver);
        assertEquals("app", readSites.appControllerInstance().invokeStatic());
        assertSame(readSites.appControllerInstance(), readSites.appControllerInstance());
        assertThrows(VerifiedAccessException.class, readSites::floatColorAlpha);
        assertThrows(VerifiedAccessException.class, () -> readSites.sourceFlagSite("cubism.editor-model.unknown"));
        assertThrows(VerifiedAccessException.class, () -> readSites.glueTargetSite("cubism.editor-model.unknown"));

        readSites.close();
        assertThrows(VerifiedAccessException.class, readSites::appControllerInstance);
    }

    @Test
    void writeCallSitesDelegatesSharedAndConstructorsLazilyAndRejectsAfterClose() {
        final VerifiedMemberResolver resolver = createResolver();
        try (EditorObjectCallSites shared = EditorObjectCallSites.open(resolver)) {
            final EditorObjectWriteCallSites writeSites = EditorObjectWriteCallSites.bind(resolver, shared);
            assertEquals("app", writeSites.appControllerInstance().invokeStatic());
            assertSame(writeSites.appControllerInstance(), writeSites.appControllerInstance());
            assertEquals("positions", writeSites.artMeshSourcePositions().invoke(new SampleHost()));
            assertSame(writeSites.artMeshSourcePositions(), shared.artMeshSourcePositions());
            assertThrows(VerifiedAccessException.class, writeSites::artMeshSourceSetPositions);
            assertThrows(
                    VerifiedAccessException.class, () -> writeSites.sourceFlagWriteSite("cubism.editor-model.unknown"));
            assertThrows(VerifiedAccessException.class, () -> writeSites.opacitySite("cubism.editor-model.unknown"));
            assertThrows(VerifiedAccessException.class, () -> writeSites.colorSite("cubism.editor-model.unknown"));

            writeSites.close();
            assertFalse(shared.isClosed());
            assertThrows(VerifiedAccessException.class, writeSites::appControllerInstance);
            assertThrows(VerifiedAccessException.class, writeSites::artMeshSourcePositions);
        }
    }

    @Test
    void hierarchyEditCallSitesDelegatesSharedAndConstructorsLazilyAndRejectsAfterClose() {
        final VerifiedMemberResolver resolver = createResolver();
        try (EditorObjectCallSites shared = EditorObjectCallSites.open(resolver)) {
            final EditorObjectHierarchyEditCallSites hierarchySites =
                    EditorObjectHierarchyEditCallSites.bind(resolver, shared);
            assertEquals("app", hierarchySites.appControllerInstance().invokeStatic());
            assertSame(hierarchySites.appControllerInstance(), hierarchySites.appControllerInstance());
            assertEquals("canvas", hierarchySites.coordTypeCanvas().invokeStatic());
            assertSame(hierarchySites.coordTypeCanvas(), shared.coordTypeCanvasStatic());
            assertThrows(VerifiedAccessException.class, hierarchySites::modelSourceRootPart);
            assertThrows(
                    VerifiedAccessException.class, () -> hierarchySites.keyformsSite("cubism.editor-model.unknown"));
            assertThrows(
                    VerifiedAccessException.class, () -> hierarchySites.registeredSite("cubism.editor-model.unknown"));
            assertThrows(
                    VerifiedAccessException.class, () -> hierarchySites.paletteSite("cubism.editor-model.unknown"));
            assertThrows(
                    VerifiedAccessException.class, () -> hierarchySites.idSetterSite("cubism.editor-model.unknown"));

            hierarchySites.close();
            assertFalse(shared.isClosed());
            assertThrows(VerifiedAccessException.class, hierarchySites::appControllerInstance);
            assertThrows(VerifiedAccessException.class, hierarchySites::coordTypeCanvas);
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
