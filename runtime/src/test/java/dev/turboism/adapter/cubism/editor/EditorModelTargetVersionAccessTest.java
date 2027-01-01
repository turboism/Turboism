package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.*;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorModelTargetVersionReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorModelTargetVersionWriteSelectorContract;
import dev.turboism.sdk.cubism.model.ModelTargetVersion;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

final class EditorModelTargetVersionAccessTest {

    @Test
    void readsSupportedVersionsAndSwitchesTargetVersionWithEditorRefresh() {
        final TargetHost host = TargetHost.install(TargetVersionEnum.CUBISM_4_2, TargetVersionEnum.values());
        final var model = new EditorBackedCubismModelAccess(resolver(true), "session-a").active();

        assertEquals(Optional.of(ModelTargetVersion.CUBISM_4_2), model.targetVersion());
        assertEquals(
                List.of(
                        ModelTargetVersion.CUBISM_3_0,
                        ModelTargetVersion.CUBISM_3_3,
                        ModelTargetVersion.CUBISM_4_0,
                        ModelTargetVersion.CUBISM_4_2,
                        ModelTargetVersion.CUBISM_5_0,
                        ModelTargetVersion.CUBISM_5_3,
                        ModelTargetVersion.LATEST_NO_SDK),
                model.supportedTargetVersions());

        model.setTargetVersion(ModelTargetVersion.CUBISM_5_0);

        assertEquals(Optional.of(ModelTargetVersion.CUBISM_5_0), model.targetVersion());
        assertEquals(1, host.source.setTargetVersionCalls);
        assertEquals(1, host.source.updateInstancesCalls);
        assertEquals(1, host.document.markDirtyCalls);
        assertEquals(1, host.artPathChecks);
        assertEquals(1, host.completePack.updateInspectorCalls);
        assertEquals(0, host.completePack.lastInspectorDelay);
        assertEquals(1, host.mainFrame.viewContextChangedCalls);
        assertEquals(host.currentView, host.mainFrame.lastViewContext);

        model.setTargetVersion(ModelTargetVersion.CUBISM_5_0);
        assertEquals(1, host.source.setTargetVersionCalls, "unchanged target version must not re-invoke host write");
    }

    @Test
    void offEdtReadsAndWritesDispatchOntoEdt() throws Exception {
        final TargetHost host = TargetHost.install(TargetVersionEnum.CUBISM_4_2, TargetVersionEnum.values());
        final var model = new EditorBackedCubismModelAccess(resolver(true), "session-a").active();
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            assertEquals(
                    Optional.of(ModelTargetVersion.CUBISM_4_2),
                    worker.submit(() -> {
                                assertFalse(SwingUtilities.isEventDispatchThread());
                                return model.targetVersion();
                            })
                            .get());
            worker.submit(() -> {
                        assertFalse(SwingUtilities.isEventDispatchThread());
                        model.setTargetVersion(ModelTargetVersion.CUBISM_5_3);
                        return null;
                    })
                    .get();
        } finally {
            worker.shutdownNow();
        }
        assertTrue(host.source.readOnEdt);
        assertTrue(host.source.writeOnEdt);
        assertEquals(Optional.of(ModelTargetVersion.CUBISM_5_3), model.targetVersion());
    }

    @Test
    void rejectsTargetVersionsUnsupportedByRunningHost() {
        final TargetVersionEnum[] cubism52Catalog = new TargetVersionEnum[] {
            TargetVersionEnum.UNSELECTED,
            TargetVersionEnum.CUBISM_3_0,
            TargetVersionEnum.CUBISM_3_3,
            TargetVersionEnum.CUBISM_4_0,
            TargetVersionEnum.CUBISM_4_2,
            TargetVersionEnum.CUBISM_5_0,
            TargetVersionEnum.CUBISM_LATEST_NO_SDK
        };
        final TargetHost host = TargetHost.install(TargetVersionEnum.CUBISM_5_0, cubism52Catalog);
        final var model = new EditorBackedCubismModelAccess(resolver(true), "session-a").active();

        assertFalse(model.supportedTargetVersions().contains(ModelTargetVersion.CUBISM_5_3));
        assertThrows(IllegalArgumentException.class, () -> model.setTargetVersion(ModelTargetVersion.CUBISM_5_3));
        assertEquals(0, host.source.setTargetVersionCalls);
    }

    @Test
    void returnsEmptyWhenModelTargetVersionIsUnselectedAndFailsClosedWithoutWriteEvidence() {
        final TargetHost host = TargetHost.install(TargetVersionEnum.UNSELECTED, TargetVersionEnum.values());
        final var model = new EditorBackedCubismModelAccess(resolver(false), "session-a").active();

        assertEquals(Optional.empty(), model.targetVersion());
        assertThrows(UnsupportedOperationException.class, () -> model.setTargetVersion(ModelTargetVersion.CUBISM_5_0));
        assertEquals(0, host.source.setTargetVersionCalls);
    }

    @Test
    void silentlyIgnoredTargetVersionWriteFailsReadbackVerification() {
        final TargetHost host = TargetHost.install(TargetVersionEnum.CUBISM_4_2, TargetVersionEnum.values());
        host.source.ignoreSetTargetVersion = true;
        final var model = new EditorBackedCubismModelAccess(resolver(true), "session-a").active();

        final IllegalStateException error =
                assertThrows(IllegalStateException.class, () -> model.setTargetVersion(ModelTargetVersion.CUBISM_5_0));
        assertEquals(1, host.source.setTargetVersionCalls);
        assertTrue(error.getMessage().contains(ModelTargetVersion.CUBISM_5_0.name()));
        assertTrue(error.getMessage().contains(ModelTargetVersion.CUBISM_4_2.name()));
    }

    @Test
    void targetVersionWriteClearedToUnselectedFailsReadbackVerification() {
        final TargetHost host = TargetHost.install(TargetVersionEnum.CUBISM_4_2, TargetVersionEnum.values());
        host.source.clearOnSetTargetVersion = true;
        final var model = new EditorBackedCubismModelAccess(resolver(true), "session-a").active();

        final IllegalStateException error =
                assertThrows(IllegalStateException.class, () -> model.setTargetVersion(ModelTargetVersion.CUBISM_5_3));
        assertEquals(1, host.source.setTargetVersionCalls);
        assertTrue(error.getMessage().contains(ModelTargetVersion.CUBISM_5_3.name()));
        assertTrue(error.getMessage().contains("UNSELECTED"));
    }

    private static VerifiedMemberResolver resolver(final boolean writeAuthorized) {
        final Set<String> capabilities = writeAuthorized
                ? Set.of(
                        "cubism.editor-model.read",
                        EditorModelTargetVersionReadSelectorContract.CAPABILITY_ID,
                        EditorModelTargetVersionWriteSelectorContract.CAPABILITY_ID)
                : Set.of("cubism.editor-model.read", EditorModelTargetVersionReadSelectorContract.CAPABILITY_ID);
        final List<StaticSelector> selectors = new ArrayList<>();
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.app-controller.class", internal(TargetHost.class)));
        selectors.add(StaticSelector.staticMethod(
                "cubism.editor-model.app-controller.instance",
                internal(TargetHost.class),
                "instance",
                desc(TargetHost.class),
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.add(method(
                "cubism.editor-model.app-controller.current-document",
                TargetHost.class,
                "currentDocument",
                desc(TargetDocument.class)));
        selectors.add(method(
                "cubism.editor-model.app-controller.current-view",
                TargetHost.class,
                "currentViewContext",
                desc(TargetViewContext.class)));
        selectors.add(method(
                "cubism.editor-model.app-controller.complete-pack",
                TargetHost.class,
                "completePack",
                desc(TargetCompletePack.class)));
        selectors.add(method(
                "cubism.editor-model.app-controller.main-frame",
                TargetHost.class,
                "mainFrame",
                desc(TargetMainFrame.class)));
        selectors.add(method(
                "cubism.editor-model.app-controller.art-path-enable-check",
                TargetHost.class,
                "artPathEnableCheck",
                "()V"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.modeling-document.class", internal(TargetDocument.class)));
        selectors.add(method(
                "cubism.editor-model.modeling-document.model-source",
                TargetDocument.class,
                "modelSource",
                desc(TargetModelSource.class)));
        selectors.add(
                method("cubism.editor-model.modeling-document.mark-dirty", TargetDocument.class, "markDirty", "()V"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.model-source.class", internal(TargetModelSource.class)));
        selectors.add(method(
                "cubism.editor-model.model-source.current-instance",
                TargetModelSource.class,
                "currentInstance",
                desc(TargetModel.class)));
        selectors.add(method("cubism.editor-model.model-source.guid", TargetModelSource.class, "guid", desc(Id.class)));
        selectors.add(method(
                "cubism.editor-model.model-source.target-version",
                TargetModelSource.class,
                "targetVersion",
                desc(TargetVersionEnum.class)));
        selectors.add(method(
                "cubism.editor-model.model-source.set-target-version",
                TargetModelSource.class,
                "setTargetVersion",
                "(" + type(TargetVersionEnum.class) + ")V"));
        selectors.add(method(
                "cubism.editor-model.model-source.update-instances",
                TargetModelSource.class,
                "updateInstances",
                "()V"));
        selectors.add(StaticSelector.classSelector("cubism.editor-model.model.class", internal(TargetModel.class)));
        selectors.add(StaticSelector.classSelector("cubism.editor-model.guid.class", internal(Id.class)));
        selectors.add(method("cubism.editor-model.guid.value", Id.class, "value", "()Ljava/lang/String;"));
        selectors.add(method("cubism.editor-model.target-version.number", TargetVersionEnum.class, "number", "()I"));
        selectors.add(StaticSelector.staticMethod(
                "cubism.editor-model.target-version.values",
                internal(TargetVersionEnum.class),
                "catalogValues",
                "()[" + type(TargetVersionEnum.class),
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.add(method(
                "cubism.editor-model.complete-pack.update-inspector",
                TargetCompletePack.class,
                "updateInspector",
                "(I)V"));
        selectors.add(method(
                "cubism.editor-model.main-frame.view-context-changed",
                TargetMainFrame.class,
                "viewContextChanged",
                "(" + type(TargetViewContext.class) + ")V"));
        return TestVerifiedResolvers.create(
                "5.3.04", "adapter.editor-model.readwrite", capabilities, selectors, TargetHost.class.getClassLoader());
    }

    public enum TargetVersionEnum {
        UNSELECTED(0),
        CUBISM_3_0(3_000),
        CUBISM_3_3(3_030),
        CUBISM_4_0(400_000),
        CUBISM_4_2(4_020_000),
        CUBISM_5_0(5_000_000),
        CUBISM_5_3(5_030_000),
        CUBISM_LATEST_NO_SDK(9_000_000);

        private static TargetVersionEnum[] activeCatalog = values();
        private final int versionNumber;

        TargetVersionEnum(final int versionNumber) {
            this.versionNumber = versionNumber;
        }

        public int number() {
            return versionNumber;
        }

        public static TargetVersionEnum[] catalogValues() {
            return activeCatalog;
        }
    }

    public static final class TargetViewContext {}

    public static final class TargetModel {}

    public static final class TargetModelSource {
        final Id guid = new Id("model-target-a");
        final TargetModel instance = new TargetModel();
        TargetVersionEnum targetVersion;
        boolean ignoreSetTargetVersion;
        boolean clearOnSetTargetVersion;
        int setTargetVersionCalls;
        int updateInstancesCalls;
        volatile boolean readOnEdt;
        volatile boolean writeOnEdt;

        TargetModelSource(final TargetVersionEnum initial) {
            this.targetVersion = initial;
        }

        public Id guid() {
            return guid;
        }

        public TargetModel currentInstance() {
            return instance;
        }

        public TargetVersionEnum targetVersion() {
            readOnEdt = SwingUtilities.isEventDispatchThread();
            return targetVersion;
        }

        public void setTargetVersion(final TargetVersionEnum next) {
            writeOnEdt = SwingUtilities.isEventDispatchThread();
            if (clearOnSetTargetVersion) {
                targetVersion = TargetVersionEnum.UNSELECTED;
            } else if (!ignoreSetTargetVersion) {
                targetVersion = next;
            }
            setTargetVersionCalls++;
        }

        public void updateInstances() {
            updateInstancesCalls++;
        }
    }

    public static final class TargetDocument {
        final TargetModelSource source;
        int markDirtyCalls;

        TargetDocument(final TargetModelSource source) {
            this.source = source;
        }

        public TargetModelSource modelSource() {
            return source;
        }

        public void markDirty() {
            markDirtyCalls++;
        }
    }

    public static final class TargetCompletePack {
        int updateInspectorCalls;
        int lastInspectorDelay = -1;

        public void updateInspector(final int delay) {
            updateInspectorCalls++;
            lastInspectorDelay = delay;
        }
    }

    public static final class TargetMainFrame {
        int viewContextChangedCalls;
        TargetViewContext lastViewContext;

        public void viewContextChanged(final TargetViewContext context) {
            viewContextChangedCalls++;
            lastViewContext = context;
        }
    }

    public static final class TargetHost {
        private static TargetHost installed;
        final TargetModelSource source;
        final TargetDocument document;
        final TargetViewContext currentView = new TargetViewContext();
        final TargetCompletePack completePack = new TargetCompletePack();
        final TargetMainFrame mainFrame = new TargetMainFrame();
        int artPathChecks;

        private TargetHost(final TargetVersionEnum initial) {
            this.source = new TargetModelSource(initial);
            this.document = new TargetDocument(source);
        }

        static TargetHost install(final TargetVersionEnum initial, final TargetVersionEnum[] catalog) {
            TargetVersionEnum.activeCatalog = catalog;
            installed = new TargetHost(initial);
            return installed;
        }

        public static TargetHost instance() {
            return installed;
        }

        public TargetDocument currentDocument() {
            return document;
        }

        public TargetViewContext currentViewContext() {
            return currentView;
        }

        public TargetCompletePack completePack() {
            return completePack;
        }

        public TargetMainFrame mainFrame() {
            return mainFrame;
        }

        public void artPathEnableCheck() {
            artPathChecks++;
        }
    }
}
