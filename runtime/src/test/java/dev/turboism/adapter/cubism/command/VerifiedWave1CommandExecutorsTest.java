package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.mapping.verification.EditorCommandAnimationVerificationManifest;
import dev.turboism.mapping.verification.EditorCommandExportVerificationManifest;
import dev.turboism.mapping.verification.EditorCommandModelingVerificationManifest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCanvasSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPngRequest;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPsdRequest;
import dev.turboism.sdk.cubism.command.EditorModelingReflectionRequest;
import dev.turboism.sdk.cubism.command.EditorNewAnimationRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VerifiedWave1CommandExecutorsTest {

    @TempDir
    Path temporary;

    @Test
    void sliceIsolationFailsClosedOnlyForMissingSliceWhileOtherDomainsExecute() throws Exception {
        Wave1FakeHost host = new Wave1FakeHost();
        VerifiedTypedEditorCommandAdapterTest.FakeHost base = host.base;
        VerifiedMemberResolver topMenu = base.resolver("5.3.05");

        // Missing modeling slice -> MODELING_REFLECTION is UNAVAILABLE, but canvas & new animation still work.
        VerifiedEditorCommandAdapter noModeling = new VerifiedEditorCommandAdapter(
                topMenu,
                topMenu,
                topMenu,
                null,
                null,
                host.animationResolver("5.3.05"),
                host.exportResolver("5.3.05"),
                null,
                null);
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                noModeling
                        .execute(new EditorModelingReflectionRequest(EditorModelingReflectionRequest.Axis.HORIZONTAL))
                        .status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                noModeling.execute(new EditorCanvasSettingsRequest(1200, 1000)).status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                noModeling.execute(new EditorNewAnimationRequest("Scene A")).status());

        // Missing animation slice -> NEW_ANIMATION is UNAVAILABLE, but modeling reflection works.
        VerifiedEditorCommandAdapter noAnimation = new VerifiedEditorCommandAdapter(
                topMenu,
                topMenu,
                topMenu,
                null,
                host.modelingResolver("5.3.05"),
                null,
                host.exportResolver("5.3.05"),
                null,
                null);
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                noAnimation.execute(new EditorNewAnimationRequest("Scene B")).status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                noAnimation
                        .execute(new EditorModelingReflectionRequest(EditorModelingReflectionRequest.Axis.VERTICAL))
                        .status());

        // Missing export slice -> PNG & PSD export are UNAVAILABLE, but reflection & animation work.
        VerifiedEditorCommandAdapter noExport = new VerifiedEditorCommandAdapter(
                topMenu,
                topMenu,
                topMenu,
                null,
                host.modelingResolver("5.3.05"),
                host.animationResolver("5.3.05"),
                null,
                null,
                null);
        Path png = temporary.resolve("isolated.png");
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                noExport.execute(
                                new EditorExportModelAsPngRequest(
                                        writeHandle(), EditorOverwritePolicy.REJECT_EXISTING, 512, 512),
                                png)
                        .status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                noExport.execute(new EditorNewAnimationRequest("Scene C")).status());
    }

    @Test
    void modelingReflectionValidatesSelectionExecutesAndRollsBackOnMidExecutionFailure() {
        Wave1FakeHost host = new Wave1FakeHost();
        VerifiedEditorCommandAdapter adapter = host.adapter("5.3.05");

        // Empty selection -> INVALID_STATE without dirtying document.
        host.selectedObjects.clear();
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter.execute(new EditorModelingReflectionRequest(EditorModelingReflectionRequest.Axis.BOTH))
                        .status());
        assertFalse(host.base.document.dirty);

        // Non-empty selection -> EXECUTED with axis passed and inspector updated.
        host.selectedObjects.add("ArtMesh1");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(new EditorModelingReflectionRequest(EditorModelingReflectionRequest.Axis.HORIZONTAL))
                        .status());
        assertEquals("HORIZONTAL", host.lastAxis);
        assertEquals(1, host.inspectorUpdates);
        assertTrue(host.base.document.dirty);

        // Mid-execution failure -> rolls back via Undo path and returns FAILED.
        host.base.document.dirty = false;
        host.failOnReflect = true;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                adapter.execute(new EditorModelingReflectionRequest(EditorModelingReflectionRequest.Axis.VERTICAL))
                        .status());
        assertTrue(host.base.editMode.endEditCalled, "end-edit cleanup must close the transaction");
        assertEquals(1, host.base.undoManager.undoCount, "partial reflection edit must be undone");
        assertFalse(host.base.document.dirty, "document must not be marked dirty after rolled-back failure");
    }

    @Test
    void newAnimationCreatesSetsUpVerifiesAndOpensAnimationDocument() {
        Wave1FakeHost host = new Wave1FakeHost();
        VerifiedEditorCommandAdapter adapter = host.adapter("5.3.05");

        EditorCommandResult result = adapter.execute(new EditorNewAnimationRequest("Intro Cut"));

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertEquals("Intro Cut", host.lastAnimationTitle);
        assertTrue(host.animationSetupCalled);
        assertTrue(host.animationVerifyCalled);
        assertTrue(host.animationOpened);
    }

    @Test
    void exportModelAsPngAndPsdEnforceOverwritePolicyAndWriteTargets() throws Exception {
        Wave1FakeHost host = new Wave1FakeHost();
        VerifiedEditorCommandAdapter adapter = host.adapter("5.3.05");

        Path png = temporary.resolve("model.png");
        EditorExportModelAsPngRequest pngReject =
                new EditorExportModelAsPngRequest(writeHandle(), EditorOverwritePolicy.REJECT_EXISTING, 1024, 768);
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                adapter.execute(pngReject, null).status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(pngReject, png).status());
        assertEquals(png.toFile(), host.lastPngWritten);
        assertEquals(1024, host.lastRenderWidth);
        assertEquals(768, host.lastRenderHeight);

        Files.writeString(png, "existing");
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                adapter.execute(pngReject, png).status());
        EditorExportModelAsPngRequest pngReplace =
                new EditorExportModelAsPngRequest(writeHandle(), EditorOverwritePolicy.REPLACE_EXISTING, 512, 512);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(pngReplace, png).status());

        Path psd = temporary.resolve("model.psd");
        EditorExportModelAsPsdRequest psdReject =
                new EditorExportModelAsPsdRequest(writeHandle(), EditorOverwritePolicy.REJECT_EXISTING, 2048, 2048);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(psdReject, psd).status());
        assertEquals(psd.toFile(), host.lastPsdWritten);

        Files.writeString(psd, "existing");
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                adapter.execute(psdReject, psd).status());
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

    static final class Wave1FakeHost {
        final VerifiedTypedEditorCommandAdapterTest.FakeHost base =
                new VerifiedTypedEditorCommandAdapterTest.FakeHost();
        final List<Object> selectedObjects = new ArrayList<>(List.of("ArtMesh1"));
        boolean failOnReflect;
        String lastAxis;
        int inspectorUpdates;
        String lastAnimationTitle;
        boolean animationSetupCalled;
        boolean animationVerifyCalled;
        boolean animationOpened;
        int lastRenderWidth;
        int lastRenderHeight;
        File lastPngWritten;
        File lastPsdWritten;

        static Wave1FakeHost activeHost;
        public static final Object HORIZONTAL = "HORIZONTAL";
        public static final Object VERTICAL = "VERTICAL";
        public static final Object BOTH = "BOTH";
        public static final FakeAnimationCompanion ANIMATION_COMPANION = new FakeAnimationCompanion();
        public static final FakeAnimationOpener ANIMATION_OPENER = new FakeAnimationOpener();

        Wave1FakeHost() {
            activeHost = this;
            base.editMode.selectorHook = FakeModelingBridge::new;
            base.editMode.reflectHook = axis -> {
                lastAxis = String.valueOf(axis);
                base.undoManager.entries.add(new Object());
                if (failOnReflect) {
                    failOnReflect = false;
                    throw new IllegalStateException("injected reflection failure");
                }
            };
            base.modelSource.psdHook = (w, h) -> {
                lastRenderWidth = w;
                lastRenderHeight = h;
                return new FakeExportBridge();
            };
        }

        VerifiedEditorCommandAdapter adapter(final String version) {
            VerifiedMemberResolver topMenu = base.resolver(version);
            return new VerifiedEditorCommandAdapter(
                    topMenu,
                    topMenu,
                    topMenu,
                    null,
                    modelingResolver(version),
                    animationResolver(version),
                    exportResolver(version),
                    null,
                    null);
        }

        VerifiedMemberResolver modelingResolver(final String version) {
            String hostOwner = Wave1FakeHost.class.getName().replace('.', '/');
            String docOwner = VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeModelingDocument.class
                    .getName()
                    .replace('.', '/');
            String editBase = VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeEditModeBase.class
                    .getName()
                    .replace('.', '/');
            String editOwner = VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeEditModeMain.class
                    .getName()
                    .replace('.', '/');
            String appOwner = VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeApp.class
                    .getName()
                    .replace('.', '/');
            String updateMgr = VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeUpdateManager.class
                    .getName()
                    .replace('.', '/');
            String self = FakeModelingBridge.class.getName().replace('.', '/');
            List<StaticSelector> selectors = List.of(
                    StaticSelector.method(
                            Aliases.MODELING_EDIT_MODE,
                            docOwner,
                            "getCurrentEditMode",
                            "()L" + editBase + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.MODELING_SELECTOR,
                            editOwner,
                            "getSelector",
                            "()Ljava/lang/Object;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.MODELING_SELECTED_OBJECTS,
                            self,
                            "selectedObjects",
                            "()Ljava/util/List;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.MODELING_REFLECT,
                            editOwner,
                            "reflect",
                            "(Ljava/lang/Object;)V",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.field(
                            Aliases.MODELING_REFLECT_AXIS_HORIZONTAL,
                            hostOwner,
                            "HORIZONTAL",
                            "Ljava/lang/Object;",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    StaticSelector.field(
                            Aliases.MODELING_REFLECT_AXIS_VERTICAL,
                            hostOwner,
                            "VERTICAL",
                            "Ljava/lang/Object;",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    StaticSelector.field(
                            Aliases.MODELING_REFLECT_AXIS_BOTH,
                            hostOwner,
                            "BOTH",
                            "Ljava/lang/Object;",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    StaticSelector.method(
                            Aliases.MODELING_UPDATE_MANAGER,
                            appOwner,
                            "getUpdateManager",
                            "()L" + updateMgr + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.staticMethod(
                            Aliases.MODELING_UPDATE_INSPECTOR,
                            self,
                            "updateInspector",
                            "(Ljava/lang/Object;IILjava/lang/Object;)V",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
            return TestVerifiedResolvers.create(
                    version,
                    EditorCommandModelingVerificationManifest.ADAPTER_SLICE_ID,
                    Set.of(EditorCommandModelingVerificationManifest.CAPABILITY_ID),
                    selectors,
                    Wave1FakeHost.class.getClassLoader());
        }

        VerifiedMemberResolver animationResolver(final String version) {
            String hostOwner = Wave1FakeHost.class.getName().replace('.', '/');
            String compOwner = FakeAnimationCompanion.class.getName().replace('.', '/');
            String docOwner = FakeAnimationDoc.class.getName().replace('.', '/');
            String openerOwner = FakeAnimationOpener.class.getName().replace('.', '/');
            List<StaticSelector> selectors = List.of(
                    StaticSelector.field(
                            Aliases.ANIMATION_COMPANION,
                            hostOwner,
                            "ANIMATION_COMPANION",
                            "L" + compOwner + ";",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    StaticSelector.method(
                            Aliases.ANIMATION_CREATE,
                            compOwner,
                            "create",
                            "(Ljava/lang/String;)Ljava/lang/Object;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.ANIMATION_SETUP, docOwner, "setup", "()V", StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.staticMethod(
                            Aliases.ANIMATION_VERIFY,
                            docOwner,
                            "verify",
                            "(L" + docOwner + ";ZLjava/lang/Object;ILjava/lang/Object;)V",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    StaticSelector.field(
                            Aliases.ANIMATION_OPENER_INSTANCE,
                            hostOwner,
                            "ANIMATION_OPENER",
                            "L" + openerOwner + ";",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    StaticSelector.method(
                            Aliases.ANIMATION_OPEN_CONTENT,
                            openerOwner,
                            "open",
                            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;ZLjava/lang/Object;)Ljava/lang/Object;",
                            StaticSelector.ACCESS_PUBLIC));
            return TestVerifiedResolvers.create(
                    version,
                    EditorCommandAnimationVerificationManifest.ADAPTER_SLICE_ID,
                    Set.of(EditorCommandAnimationVerificationManifest.CAPABILITY_ID),
                    selectors,
                    Wave1FakeHost.class.getClassLoader());
        }

        VerifiedMemberResolver exportResolver(final String version) {
            String viewOwner = VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeModelingView.class
                    .getName()
                    .replace('.', '/');
            String modelOwner = VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeModel.class
                    .getName()
                    .replace('.', '/');
            String bridgeOwner = FakeExportBridge.class.getName().replace('.', '/');
            String colorOwner = FakeColor.class.getName().replace('.', '/');
            String modelSourceOwner = VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeModelSource.class
                    .getName()
                    .replace('.', '/');
            List<StaticSelector> selectors = List.of(
                    StaticSelector.method(
                            Aliases.EXPORT_VIEW_MODEL,
                            viewOwner,
                            "getModel",
                            "()L" + modelOwner + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.EXPORT_PARAMETER_SET,
                            modelOwner,
                            "getParameterSet",
                            "()Ljava/lang/Object;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.constructor(
                            Aliases.EXPORT_COLOR_CTOR, colorOwner, "(FFFF)V", StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.staticMethod(
                            Aliases.EXPORT_RENDER_IMAGE,
                            bridgeOwner,
                            "renderImage",
                            "(Ljava/lang/Object;Ljava/lang/Object;IILjava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;ILjava/lang/Object;)Ljava/lang/Object;",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    StaticSelector.method(
                            Aliases.EXPORT_WRITE_IMAGE,
                            bridgeOwner,
                            "writeImage",
                            "(Ljava/io/File;)V",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.EXPORT_RENDER_PSD,
                            modelSourceOwner,
                            "renderPsd",
                            "(IILjava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.EXPORT_WRITE_PSD,
                            bridgeOwner,
                            "writePsd",
                            "(Ljava/io/File;)V",
                            StaticSelector.ACCESS_PUBLIC));
            return TestVerifiedResolvers.create(
                    version,
                    EditorCommandExportVerificationManifest.ADAPTER_SLICE_ID,
                    Set.of(EditorCommandExportVerificationManifest.CAPABILITY_ID),
                    selectors,
                    Wave1FakeHost.class.getClassLoader());
        }

        public static final class FakeModelingBridge {
            public List<Object> selectedObjects() {
                return activeHost.selectedObjects;
            }

            public static void updateInspector(
                    final Object manager, final int flags, final int mask, final Object marker) {
                activeHost.inspectorUpdates++;
            }
        }

        public static final class FakeAnimationCompanion {
            public Object create(final String title) {
                activeHost.lastAnimationTitle = title;
                return new FakeAnimationDoc();
            }
        }

        public static final class FakeAnimationDoc {
            public void setup() {
                activeHost.animationSetupCalled = true;
            }

            public static void verify(
                    final FakeAnimationDoc doc,
                    final boolean flag,
                    final Object arg,
                    final int mask,
                    final Object marker) {
                activeHost.animationVerifyCalled = true;
            }
        }

        public static final class FakeAnimationOpener {
            public Object open(
                    final Object app, final Object doc, final Object arg, final boolean flag, final Object arg2) {
                activeHost.animationOpened = true;
                return doc;
            }
        }

        public static final class FakeColor {
            public FakeColor(final float r, final float g, final float b, final float a) {}
        }

        public static final class FakeExportBridge {
            public static Object renderImage(
                    final Object source,
                    final Object view,
                    final int width,
                    final int height,
                    final Object params,
                    final Object bg,
                    final Object opt,
                    final int mask,
                    final Object marker) {
                activeHost.lastRenderWidth = width;
                activeHost.lastRenderHeight = height;
                return new FakeExportBridge();
            }

            public void writeImage(final File file) {
                activeHost.lastPngWritten = Objects.requireNonNull(file, "file");
            }

            public void writePsd(final File file) {
                activeHost.lastPsdWritten = file;
            }
        }
    }
}
