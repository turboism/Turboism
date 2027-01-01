package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.editor.history.NativeUndoManagerBridge;
import dev.turboism.adapter.cubism.lifecycle.EditorLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge;
import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.test.Stubs;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiPredicate;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies staged deferred semantic activation and veto propagation for menu-driven commands
 * ({@code UNDO}, {@code REDO}, {@code SAVE}, {@code NEW_MODEL}) and {@code EditorFileCommand.SAVE_AS}.
 */
final class DeferredSemanticStagedVetoTest {

    @TempDir
    Path tempDir;

    @AfterEach
    void cleanup() {
        MenuHost.frame = null;
        NativeUndoManagerBridge.clearVeto();
    }

    @Test
    void undoAndRedoMenuCommandsPropagateVetoAndEmitStagedSemanticLifecycle() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final SemanticOperationLifecycleCoordinator semanticCoordinator = new SemanticOperationLifecycleCoordinator();
        semanticCoordinator.attachEventBroker(broker);

        final List<String> trace = new CopyOnWriteArrayList<>();
        final List<CubismOperationLifecycleEvent> semanticEvents = new CopyOnWriteArrayList<>();
        final AtomicBoolean shouldVeto = new AtomicBoolean(true);

        final RuntimeEventBroker.Owner observer = broker.admit("test.history.observe");
        broker.subscribe(observer.key(), CubismOperationLifecycleEvent.Before.class, e -> {
            semanticEvents.add(e);
            trace.add("SEM_BEFORE:" + e.operation().operation());
        });
        broker.subscribe(observer.key(), CubismOperationLifecycleEvent.On.class, e -> {
            semanticEvents.add(e);
            trace.add("SEM_ON:" + e.operation().operation());
        });
        broker.subscribe(observer.key(), CubismOperationLifecycleEvent.After.class, e -> {
            semanticEvents.add(e);
            trace.add("SEM_AFTER:" + e.operation().operation() + ":" + e.confirmed());
        });
        observer.activate();

        NativeUndoManagerBridge.bindVeto((kind, targetPosition) -> {
            trace.add("HISTORY_BEFORE_VETO:" + kind);
            return shouldVeto.get();
        });

        final Object fakeManager = new Object();
        final AtomicInteger hostExecutions = new AtomicInteger();
        final JMenuItem undoItem = menuItem("CMD_UNDO", () -> {
            final BiPredicate<Object, Object> ingress = NativeUndoManagerBridge.vetoIngress();
            if (ingress.test(fakeManager, "undo")) {
                return;
            }
            hostExecutions.incrementAndGet();
            trace.add("HOST_UNDO");
        });
        final JMenuItem redoItem = menuItem("CMD_REDO", () -> {
            final BiPredicate<Object, Object> ingress = NativeUndoManagerBridge.vetoIngress();
            if (ingress.test(fakeManager, "redo")) {
                return;
            }
            hostExecutions.incrementAndGet();
            trace.add("HOST_REDO");
        });
        MenuHost.install(menuBar(undoItem, redoItem));

        final VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(menuResolver("5.3.02"));
        final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                adapter, fullGate(), EditorFileCommandResolver.unavailable(), () -> true, semanticCoordinator);

        for (final EditorCommand command : List.of(EditorCommand.UNDO, EditorCommand.REDO)) {
            final CubismOperation expectedOp =
                    command == EditorCommand.UNDO ? CubismOperation.UNDO : CubismOperation.REDO;
            final HistoryLifecycleEvent.Kind expectedKind =
                    command == EditorCommand.UNDO ? HistoryLifecycleEvent.Kind.UNDO : HistoryLifecycleEvent.Kind.REDO;
            final String expectedHost = command == EditorCommand.UNDO ? "HOST_UNDO" : "HOST_REDO";

            // 1. Vetoed path
            trace.clear();
            semanticEvents.clear();
            hostExecutions.set(0);
            shouldVeto.set(true);

            final EditorCommandResult vetoed = service.execute(command);
            assertEquals(EditorCommandResult.Status.REJECTED, vetoed.status(), command.id());
            assertEquals(command.id(), vetoed.commandId());
            assertEquals(0, hostExecutions.get());
            assertTrue(semanticEvents.isEmpty(), "Vetoed " + command + " must emit zero semantic events");
            assertEquals(List.of("HISTORY_BEFORE_VETO:" + expectedKind), List.copyOf(trace));

            // 2. Admitted path
            trace.clear();
            semanticEvents.clear();
            shouldVeto.set(false);

            final EditorCommandResult admitted = service.execute(command);
            assertEquals(EditorCommandResult.Status.EXECUTED, admitted.status(), command.id());
            assertEquals(command.id(), admitted.commandId());
            assertEquals(1, hostExecutions.get());
            assertEquals(
                    List.of(
                            "HISTORY_BEFORE_VETO:" + expectedKind,
                            "SEM_BEFORE:" + expectedOp,
                            expectedHost,
                            "SEM_ON:" + expectedOp,
                            "SEM_AFTER:" + expectedOp + ":true"),
                    List.copyOf(trace));
        }
    }

    @Test
    void saveAndNewModelMenuCommandsPropagateVetoAndDeduplicateProjectDocumentSemanticEvents() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final SemanticOperationLifecycleCoordinator semanticCoordinator = new SemanticOperationLifecycleCoordinator();
        semanticCoordinator.attachEventBroker(broker);
        final ProjectFileLifecycleCoordinator projectFiles = new ProjectFileLifecycleCoordinator();
        projectFiles.attachEventBroker(broker);
        final EditorLifecycleCoordinator editorLifecycle = new EditorLifecycleCoordinator();
        editorLifecycle.attachEventBroker(broker);
        final NativeProjectLifecycleBridge bridge =
                new NativeProjectLifecycleBridge(projectFiles, editorLifecycle, "5.3.02");
        NativeProjectLifecycleBridge.install(bridge);

        try {
            final List<String> trace = new CopyOnWriteArrayList<>();
            final List<CubismOperationLifecycleEvent> semanticEvents = new CopyOnWriteArrayList<>();
            final AtomicBoolean shouldVeto = new AtomicBoolean(true);

            final RuntimeEventBroker.Owner vetoOwner = broker.admit("test.project.veto");
            broker.subscribe(vetoOwner.key(), ProjectFileLifecycleEvent.BeforeVeto.class, event -> {
                trace.add("PROJECT_BEFORE_VETO:" + event.operation().operation());
                if (shouldVeto.get()) {
                    event.cancel("project-locked");
                }
            });
            vetoOwner.activate();

            final RuntimeEventBroker.Owner observer = broker.admit("test.project.observe");
            broker.subscribe(
                    observer.key(),
                    ProjectDocumentLifecycleEvent.Before.class,
                    e -> trace.add("DOC_BEFORE:" + e.operation()));
            broker.subscribe(
                    observer.key(),
                    ProjectFileLifecycleEvent.Before.class,
                    e -> trace.add("FILE_BEFORE:" + e.operation().operation()));
            broker.subscribe(observer.key(), CubismOperationLifecycleEvent.Before.class, e -> {
                semanticEvents.add(e);
                trace.add("SEM_BEFORE:" + e.operation().operation());
            });
            broker.subscribe(observer.key(), CubismOperationLifecycleEvent.On.class, e -> {
                semanticEvents.add(e);
                trace.add("SEM_ON:" + e.operation().operation());
            });
            broker.subscribe(observer.key(), CubismOperationLifecycleEvent.After.class, e -> {
                semanticEvents.add(e);
                trace.add("SEM_AFTER:" + e.operation().operation() + ":" + e.confirmed());
            });
            observer.activate();

            final FakeProjectContent content = new FakeProjectContent(
                    "model-1", tempDir.resolve("model.cmo3").toFile());
            final AtomicInteger hostExecutions = new AtomicInteger();

            final JMenuItem saveItem = menuItem("CMD_SAVE", () -> {
                if (!NativeProjectLifecycleBridge.beginContent(
                        content, ProjectContentKind.MODEL.ordinal(), ProjectFileOperationType.SAVE.ordinal())) {
                    return;
                }
                hostExecutions.incrementAndGet();
                trace.add("HOST_SAVE");
                NativeProjectLifecycleBridge.completeBoolean(true);
            });
            final JMenuItem newModelItem = menuItem("CMD_NEW_MODEL", () -> {
                if (!NativeProjectLifecycleBridge.beginModelOpen("untitled.cmo3", null)) {
                    return;
                }
                hostExecutions.incrementAndGet();
                trace.add("HOST_NEW_MODEL");
                NativeProjectLifecycleBridge.completeObject(content);
            });
            MenuHost.install(menuBar(saveItem, newModelItem));

            final VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(menuResolver("5.3.02"));
            final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                    adapter, fullGate(), EditorFileCommandResolver.unavailable(), () -> true, semanticCoordinator);

            // SAVE: vetoed -> REJECTED + 0 semantic events
            shouldVeto.set(true);
            final EditorCommandResult saveVetoed = service.execute(EditorCommand.SAVE);
            assertEquals(EditorCommandResult.Status.REJECTED, saveVetoed.status());
            assertEquals(EditorCommand.SAVE.id(), saveVetoed.commandId());
            assertEquals(0, hostExecutions.get());
            assertTrue(semanticEvents.isEmpty(), "Vetoed SAVE must emit zero semantic events");
            assertEquals(List.of("PROJECT_BEFORE_VETO:SAVE"), List.copyOf(trace));

            // SAVE: admitted -> single Before -> On -> After(true), no duplicate from ProjectDocumentLifecycleEvents
            trace.clear();
            semanticEvents.clear();
            shouldVeto.set(false);
            final EditorCommandResult saveAdmitted = service.execute(EditorCommand.SAVE);
            assertEquals(EditorCommandResult.Status.EXECUTED, saveAdmitted.status());
            assertEquals(1, hostExecutions.get());
            assertEquals(3, semanticEvents.size(), "Must emit exactly one semantic Before/On/After triple");
            assertEquals(
                    List.of(
                            "PROJECT_BEFORE_VETO:SAVE",
                            "SEM_BEFORE:SAVE_DOCUMENT",
                            "DOC_BEFORE:SAVE",
                            "FILE_BEFORE:SAVE",
                            "HOST_SAVE",
                            "SEM_ON:SAVE_DOCUMENT",
                            "SEM_AFTER:SAVE_DOCUMENT:true"),
                    List.copyOf(trace));

            // NEW_MODEL: vetoed -> REJECTED + 0 semantic events
            trace.clear();
            semanticEvents.clear();
            hostExecutions.set(0);
            shouldVeto.set(true);
            final EditorCommandResult newVetoed = service.execute(EditorCommand.NEW_MODEL);
            assertEquals(EditorCommandResult.Status.REJECTED, newVetoed.status());
            assertEquals(EditorCommand.NEW_MODEL.id(), newVetoed.commandId());
            assertEquals(0, hostExecutions.get());
            assertTrue(semanticEvents.isEmpty(), "Vetoed NEW_MODEL must emit zero semantic events");
            assertEquals(List.of("PROJECT_BEFORE_VETO:CREATE"), List.copyOf(trace));

            // NEW_MODEL: admitted -> single Before -> On -> After(true), no duplicate from
            // ProjectDocumentLifecycleEvents
            trace.clear();
            semanticEvents.clear();
            shouldVeto.set(false);
            final EditorCommandResult newAdmitted = service.execute(EditorCommand.NEW_MODEL);
            assertEquals(EditorCommandResult.Status.EXECUTED, newAdmitted.status());
            assertEquals(1, hostExecutions.get());
            assertEquals(3, semanticEvents.size(), "Must emit exactly one semantic Before/On/After triple");
            assertEquals(
                    List.of(
                            "PROJECT_BEFORE_VETO:CREATE",
                            "SEM_BEFORE:OPEN_DOCUMENT",
                            "DOC_BEFORE:CREATE",
                            "FILE_BEFORE:CREATE",
                            "HOST_NEW_MODEL",
                            "SEM_ON:OPEN_DOCUMENT",
                            "SEM_AFTER:OPEN_DOCUMENT:true"),
                    List.copyOf(trace));
        } finally {
            NativeProjectLifecycleBridge.uninstall(bridge);
            projectFiles.close();
            editorLifecycle.close();
        }
    }

    @Test
    void saveAsHandlesUsePointGuardRejectionHostBeforeVetoAndAdmittedHostFailure() throws Exception {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final SemanticOperationLifecycleCoordinator semanticCoordinator = new SemanticOperationLifecycleCoordinator();
        semanticCoordinator.attachEventBroker(broker);
        final ProjectFileLifecycleCoordinator projectFiles = new ProjectFileLifecycleCoordinator();
        projectFiles.attachEventBroker(broker);
        final EditorLifecycleCoordinator editorLifecycle = new EditorLifecycleCoordinator();
        editorLifecycle.attachEventBroker(broker);
        final NativeProjectLifecycleBridge bridge =
                new NativeProjectLifecycleBridge(projectFiles, editorLifecycle, "5.3.02");
        NativeProjectLifecycleBridge.install(bridge);

        try {
            final List<String> trace = new CopyOnWriteArrayList<>();
            final List<CubismOperationLifecycleEvent> semanticEvents = new CopyOnWriteArrayList<>();
            final AtomicBoolean shouldVeto = new AtomicBoolean(false);

            final RuntimeEventBroker.Owner vetoOwner = broker.admit("test.saveas.veto");
            broker.subscribe(vetoOwner.key(), ProjectFileLifecycleEvent.BeforeVeto.class, event -> {
                trace.add("PROJECT_BEFORE_VETO:" + event.operation().operation());
                if (shouldVeto.get()) {
                    event.cancel("save-as-locked");
                }
            });
            vetoOwner.activate();

            final RuntimeEventBroker.Owner observer = broker.admit("test.saveas.observe");
            broker.subscribe(observer.key(), CubismOperationLifecycleEvent.Before.class, e -> {
                semanticEvents.add(e);
                trace.add("SEM_BEFORE:" + e.operation().operation());
            });
            broker.subscribe(observer.key(), CubismOperationLifecycleEvent.On.class, e -> {
                semanticEvents.add(e);
                trace.add("SEM_ON:" + e.operation().operation());
            });
            broker.subscribe(observer.key(), CubismOperationLifecycleEvent.After.class, e -> {
                semanticEvents.add(e);
                trace.add("SEM_AFTER:" + e.operation().operation() + ":" + e.confirmed());
            });
            observer.activate();

            final AtomicBoolean hostSaveOutcome = new AtomicBoolean(true);
            final SaveAsHost host = new SaveAsHost(hostSaveOutcome);
            final VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(host.resolver("5.3.02"));

            final Path existingTarget = tempDir.resolve("existing.cmo3");
            Files.writeString(existingTarget, "already-here");
            final Path freshTarget = tempDir.resolve("fresh.cmo3");

            final EditorFileCommandResolver fileResolver = req -> new ResolvedEditorFileCommand(
                    req.command(),
                    req.file().displayName().equals("existing.cmo3") ? existingTarget : freshTarget,
                    req.overwritePolicy());
            final RuntimeEditorCommandService service =
                    new RuntimeEditorCommandService(adapter, fullGate(), fileResolver, () -> true, semanticCoordinator);

            // Branch 1: EditorFileUsePointGuard rejects pre-existing file under REJECT_EXISTING -> REJECTED + 0 events
            final EditorCommandResult guardRejected = service.execute(new EditorFileCommandRequest(
                    EditorFileCommand.SAVE_AS, writeHandle("existing.cmo3"), EditorOverwritePolicy.REJECT_EXISTING));
            assertEquals(EditorCommandResult.Status.REJECTED, guardRejected.status());
            assertEquals(EditorFileCommand.SAVE_AS.id(), guardRejected.commandId());
            assertTrue(semanticEvents.isEmpty(), "Use-point guard rejection must emit zero semantic events");
            assertTrue(trace.isEmpty());

            // Branch 2: Host ProjectFileLifecycleEvent.BeforeVeto cancels -> REJECTED + 0 semantic events
            shouldVeto.set(true);
            final EditorCommandResult hostVetoed = service.execute(new EditorFileCommandRequest(
                    EditorFileCommand.SAVE_AS, writeHandle("fresh.cmo3"), EditorOverwritePolicy.REJECT_EXISTING));
            assertEquals(EditorCommandResult.Status.REJECTED, hostVetoed.status());
            assertEquals(EditorFileCommand.SAVE_AS.id(), hostVetoed.commandId());
            assertTrue(semanticEvents.isEmpty(), "Host BeforeVeto on SAVE_AS must emit zero semantic events");
            assertEquals(List.of("PROJECT_BEFORE_VETO:SAVE"), List.copyOf(trace));

            // Branch 3: Admitted past BeforeVeto, then host fileSaveModel returns false -> FAILED + Before &
            // After(false)
            trace.clear();
            semanticEvents.clear();
            shouldVeto.set(false);
            hostSaveOutcome.set(false);
            final EditorCommandResult hostFailed = service.execute(new EditorFileCommandRequest(
                    EditorFileCommand.SAVE_AS, writeHandle("fresh.cmo3"), EditorOverwritePolicy.REJECT_EXISTING));
            assertEquals(EditorCommandResult.Status.FAILED, hostFailed.status());
            assertEquals(EditorFileCommand.SAVE_AS.id(), hostFailed.commandId());
            assertEquals(2, semanticEvents.size(), "Admitted failed SAVE_AS must emit paired Before and After(false)");
            assertEquals(
                    List.of(
                            "PROJECT_BEFORE_VETO:SAVE",
                            "SEM_BEFORE:SAVE_DOCUMENT_AS",
                            "SEM_AFTER:SAVE_DOCUMENT_AS:false"),
                    List.copyOf(trace));
        } finally {
            NativeProjectLifecycleBridge.uninstall(bridge);
            projectFiles.close();
            editorLifecycle.close();
        }
    }

    private static CubismPermissionGate fullGate() {
        return new CubismPermissionGate(
                "test.plugin",
                List.of(
                        Stubs.permission(CubismFacadeImpl.MODEL_READ_PERMISSION, "plugin", "test"),
                        Stubs.permission(CubismFacadeImpl.MODEL_WRITE_PERMISSION, "plugin", "test"),
                        Stubs.permission(PermissionIds.TURBOISM_FILE_READ, "plugin", "test"),
                        Stubs.permission(PermissionIds.TURBOISM_FILE_WRITE, "plugin", "test")),
                ignored -> {},
                Clock.systemUTC());
    }

    private static UserFileHandle writeHandle(final String displayName) {
        return new UserFileHandle() {
            @Override
            public String id() {
                return "grant-" + displayName;
            }

            @Override
            public String displayName() {
                return displayName;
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
            public boolean isBundleGrant() {
                return false;
            }

            @Override
            public void revoke() {}

            @Override
            public void close() {}
        };
    }

    private static JMenuItem menuItem(final String actionCommand, final Runnable action) {
        final JMenuItem item = new JMenuItem(actionCommand);
        item.setActionCommand(actionCommand);
        item.addActionListener(ignored -> action.run());
        return item;
    }

    private static JMenuBar menuBar(final JMenuItem... items) {
        final JMenuBar bar = new JMenuBar();
        final JMenu menu = new JMenu("Edit");
        for (JMenuItem item : items) {
            menu.add(item);
        }
        bar.add(menu);
        return bar;
    }

    private static String internal(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static VerifiedMemberResolver menuResolver(final String version) {
        final String host = internal(MenuHost.class);
        final String frame = internal(MenuFrame.class);
        final String window = internal(MenuWindow.class);
        final String wrapper = internal(MenuBarWrapper.class);
        return TestVerifiedResolvers.create(
                version,
                "adapter.ui.top-menu",
                Set.of("cubism.ui.top-menu"),
                List.of(
                        StaticSelector.staticMethod(
                                "cubism.ui-top-menu.app-controller.instance",
                                host,
                                "instance",
                                "()L" + host + ";",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.ui-top-menu.app-controller.main-frame",
                                host,
                                "mainFrame",
                                "()L" + frame + ";",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.ui-top-menu.main-frame.window",
                                frame,
                                "window",
                                "()L" + window + ";",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.ui-top-menu.window.menu-bar",
                                window,
                                "menuBar",
                                "()L" + wrapper + ";",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.ui-top-menu.menu-bar.swing",
                                wrapper,
                                "swing",
                                "()Ljavax/swing/JMenuBar;",
                                StaticSelector.ACCESS_PUBLIC)),
                MenuHost.class.getClassLoader());
    }

    public static final class MenuHost {
        private static final MenuHost INSTANCE = new MenuHost();
        private static volatile MenuFrame frame;

        static void install(final JMenuBar bar) {
            frame = new MenuFrame(new MenuWindow(new MenuBarWrapper(bar)));
        }

        public static MenuHost instance() {
            return INSTANCE;
        }

        public MenuFrame mainFrame() {
            return frame;
        }
    }

    public static final class MenuFrame {
        private final MenuWindow window;

        MenuFrame(final MenuWindow window) {
            this.window = window;
        }

        public MenuWindow window() {
            return window;
        }
    }

    public static final class MenuWindow {
        private final MenuBarWrapper menuBar;

        MenuWindow(final MenuBarWrapper menuBar) {
            this.menuBar = menuBar;
        }

        public MenuBarWrapper menuBar() {
            return menuBar;
        }
    }

    public static final class MenuBarWrapper {
        private final JMenuBar bar;

        MenuBarWrapper(final JMenuBar bar) {
            this.bar = bar;
        }

        public JMenuBar swing() {
            return bar;
        }
    }

    public static final class FakeProjectContent {
        private final String name;
        private final File file;

        FakeProjectContent(final String name, final File file) {
            this.name = name;
            this.file = file;
        }

        public String getName() {
            return name;
        }

        public File getFile() {
            return file;
        }
    }

    private static final class SaveAsHost {
        private final SaveAsApp app;

        SaveAsHost(final AtomicBoolean saveOutcome) {
            this.app = new SaveAsApp(new SaveAsViewContext(new SaveAsDocument(saveOutcome)));
        }

        VerifiedMemberResolver resolver(final String version) {
            final String appInternal = internal(SaveAsApp.class);
            final String viewInternal = internal(SaveAsViewContext.class);
            final String docInternal = internal(SaveAsDocument.class);
            final String sceneViewInternal = internal(SaveAsSceneView.class);
            final String sceneDocInternal = internal(SaveAsSceneDoc.class);
            final String sceneContentInternal = internal(SaveAsSceneContent.class);
            SaveAsApp.current = app;
            return TestVerifiedResolvers.create(
                    version,
                    "adapter.ui.top-menu",
                    Set.of("cubism.ui.top-menu"),
                    List.of(
                            StaticSelector.staticMethod(
                                    "cubism.ui-top-menu.app-controller.instance",
                                    appInternal,
                                    "instance",
                                    "()L" + appInternal + ";",
                                    StaticSelector.ACCESS_PUBLIC),
                            StaticSelector.staticMethod(
                                    VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE,
                                    appInternal,
                                    "instance",
                                    "()L" + appInternal + ";",
                                    StaticSelector.ACCESS_PUBLIC),
                            StaticSelector.method(
                                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                                    appInternal,
                                    "currentViewContext",
                                    "()Ljava/lang/Object;",
                                    StaticSelector.ACCESS_PUBLIC),
                            StaticSelector.classSelector(
                                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW, viewInternal),
                            StaticSelector.method(
                                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                                    viewInternal,
                                    "document",
                                    "()L" + docInternal + ";",
                                    StaticSelector.ACCESS_PUBLIC),
                            StaticSelector.classSelector(
                                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_SCENE_VIEW, sceneViewInternal),
                            StaticSelector.method(
                                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_SCENE_DOC,
                                    sceneViewInternal,
                                    "sceneDoc",
                                    "()L" + sceneDocInternal + ";",
                                    StaticSelector.ACCESS_PUBLIC),
                            StaticSelector.classSelector(
                                    VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_DOCUMENT, sceneDocInternal),
                            StaticSelector.method(
                                    VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_CONTENT,
                                    sceneDocInternal,
                                    "animationContent",
                                    "()L" + sceneContentInternal + ";",
                                    StaticSelector.ACCESS_PUBLIC),
                            StaticSelector.method(
                                    VerifiedTypedEditorCommandOperations.Aliases.FILE_SAVE_SCENE,
                                    sceneContentInternal,
                                    "save",
                                    "(Ljava/io/File;Z)Z",
                                    StaticSelector.ACCESS_PUBLIC),
                            StaticSelector.method(
                                    VerifiedTypedEditorCommandOperations.Aliases.FILE_SAVE_MODEL,
                                    docInternal,
                                    "save",
                                    "(Ljava/io/File;Z)Z",
                                    StaticSelector.ACCESS_PUBLIC)),
                    SaveAsHost.class.getClassLoader());
        }
    }

    public static final class SaveAsApp {
        static volatile SaveAsApp current;
        private final SaveAsViewContext viewContext;

        SaveAsApp(final SaveAsViewContext viewContext) {
            this.viewContext = viewContext;
        }

        public static SaveAsApp instance() {
            return current;
        }

        public Object currentViewContext() {
            return viewContext;
        }
    }

    public static final class SaveAsViewContext {
        private final SaveAsDocument document;

        SaveAsViewContext(final SaveAsDocument document) {
            this.document = document;
        }

        public SaveAsDocument document() {
            return document;
        }
    }

    public static final class SaveAsDocument {
        private final AtomicBoolean saveOutcome;

        SaveAsDocument(final AtomicBoolean saveOutcome) {
            this.saveOutcome = saveOutcome;
        }

        public String getName() {
            return "save-as-model";
        }

        public boolean save(final File target, final boolean reveal) {
            if (!NativeProjectLifecycleBridge.beginContent(
                    this, ProjectContentKind.MODEL.ordinal(), ProjectFileOperationType.SAVE.ordinal())) {
                return false;
            }
            final boolean ok = saveOutcome.get();
            NativeProjectLifecycleBridge.completeBoolean(ok);
            return ok;
        }
    }

    public static final class SaveAsSceneView {
        public SaveAsSceneDoc sceneDoc() {
            return null;
        }
    }

    public static final class SaveAsSceneDoc {
        public SaveAsSceneContent animationContent() {
            return null;
        }
    }

    public static final class SaveAsSceneContent {
        public boolean save(final File target, final boolean reveal) {
            return false;
        }
    }
}
