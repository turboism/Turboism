package dev.turboism.plugin.parameter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.parameter.service.ParameterCsvService;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBindingBatchOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileReadResult;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.sdk.ui.UserFileRequestResult;
import dev.turboism.sdk.ui.UserFileRequestStatus;
import dev.turboism.sdk.ui.UserFileWriteResult;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import dev.turboism.test.action.RecordingActionRegistry;
import dev.turboism.test.menu.RecordingMenuRegistry;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.ui.RecordingContextMenuRegistry;
import dev.turboism.test.ui.RecordingUiHost;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class ParameterPluginTest {

    @Test
    void enableRegistersExportAndImportActions() {
        TestPluginLogger logger = new TestPluginLogger();
        RecordingPluginContext context = new RecordingPluginContext(logger);
        ParameterPlugin plugin = new ParameterPlugin();

        plugin.init(context);
        plugin.enable();

        assertEquals(
                List.of(
                        "parameter.csv.export",
                        "parameter.csv.import",
                        "parameter.bindings.invert",
                        "parameter.bindings.transfer"),
                context.actions().actions().stream()
                        .map(ActionRegistry.Action::id)
                        .toList());
        assertEquals(
                List.of(
                        "Parameter Tools/Invert Bindings",
                        "Parameter Tools/Transfer Bindings",
                        "Parameter Tools/Export Parameters CSV",
                        "Parameter Tools/Import Parameters CSV"),
                context.menus().contributions().stream()
                        .map(MenuRegistry.MenuContribution::menuPath)
                        .toList());
        context.actions().execute("parameter.csv.export");
        assertNotNull(context.uiHost().lastFormRequest(), "native export must open options form dialog");
        context.uiHost()
                .lastFormListener()
                .onResult(true, "accept", Map.of("encoding", "UTF-8", "exportMode", "Standard (keep GUIDs)"));
        assertEquals(1, context.editorCommands().requests().size());
        assertEquals(
                EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER,
                context.editorCommands().requests().get(0).command());
        assertTrue(context.userFiles().lastHandleClosed(), "export handle must be closed after execution");
        assertEquals(
                List.of(new StatusNotification(
                        "parameter.csv.export.completed", "INFO", "Exported 2 parameter(s) and 0 group(s) to CSV.")),
                context.uiHost().notifications());
        assertEquals(
                List.of(
                        "INFO: ParameterPlugin initialized",
                        "INFO: ParameterPlugin enabled: parameter CSV export/import actions enrolled in disposable scope"),
                logger.messages());
    }

    @Test
    void enableRegistersContextMenuContributionsForSupportedBatchWorkflows() {
        RecordingPluginContext context = new RecordingPluginContext(new TestPluginLogger());
        ParameterPlugin plugin = new ParameterPlugin();

        plugin.init(context);
        plugin.enable();

        assertEquals(
                Set.of(
                        "parameter.bindings.transfer.parameter",
                        "parameter.bindings.transfer.deformer",
                        "parameter.bindings.transfer.part"),
                Set.copyOf(context.contextMenu().contributions().stream()
                        .map(ContextMenuRegistry.ContextMenuContribution::id)
                        .toList()));
        assertEquals(
                Set.of(ContextMenuRegistry.Location.PARAMETER_TAB),
                Set.copyOf(context.contextMenu().contributions().stream()
                        .filter(value -> value.id().equals("parameter.bindings.transfer.parameter"))
                        .map(ContextMenuRegistry.ContextMenuContribution::location)
                        .toList()));
        assertEquals(
                Set.of(
                        ContextMenuRegistry.ObjectKind.ART_MESH,
                        ContextMenuRegistry.ObjectKind.WARP_DEFORMER,
                        ContextMenuRegistry.ObjectKind.ROTATION_DEFORMER),
                context.contextMenu().contributions().stream()
                        .filter(value ->
                                value.id().contains("transfer") && !value.id().endsWith(".parameter"))
                        .findFirst()
                        .orElseThrow()
                        .objectKinds());
    }

    @Test
    void parameterContextTransferUsesCapturedParameterIds() {
        RecordingPluginContext context = new RecordingPluginContext(new TestPluginLogger());
        ParameterPlugin plugin = new ParameterPlugin();

        plugin.init(context);
        plugin.enable();
        context.actions()
                .execute(
                        ParameterPlugin.TRANSFER_BINDINGS_ACTION_ID,
                        new ContextMenuSelection(
                                1L,
                                "document-1",
                                ContextMenuRegistry.Location.PARAMETER_TAB,
                                List.of(
                                        new ContextMenuSelection.Item(ContextMenuRegistry.ObjectKind.PARAMETER, "p1"),
                                        new ContextMenuSelection.Item(
                                                ContextMenuRegistry.ObjectKind.PARAMETER, "p2"))));

        assertEquals(
                List.of("transfer:p1->p2:ArtMeshFace:true"), context.cubism().batchWrites());
    }

    @Test
    void fallbackTransferIgnoresObjectIdBeforeRealParameter() {
        RecordingPluginContext context = new RecordingPluginContext(new TestPluginLogger());
        context.cubism().selectedObjectIds(List.of("object:ArtMeshFace", "parameter:p2"));
        ParameterPlugin plugin = new ParameterPlugin();

        plugin.init(context);
        plugin.enable();
        context.actions().execute(ParameterPlugin.TRANSFER_BINDINGS_ACTION_ID);

        assertEquals(
                List.of("transfer:p1->p2:ArtMeshFace:true"), context.cubism().batchWrites());
    }

    @Test
    void objectOnlyFallbackTransferFailsWithoutBatchWrite() {
        RecordingPluginContext context = new RecordingPluginContext(new TestPluginLogger());
        context.cubism().selectedObjectIds(List.of("object:ArtMeshFace"));
        ParameterPlugin plugin = new ParameterPlugin();

        plugin.init(context);
        plugin.enable();
        final IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> context.actions().execute(ParameterPlugin.TRANSFER_BINDINGS_ACTION_ID));

        assertEquals("A destination parameter must be selected.", failure.getMessage());
        assertTrue(context.cubism().batchWrites().isEmpty());
    }

    @Test
    void contextMenuTransferUsesCapturedObjectSelectionAndTypedPlan() {
        RecordingPluginContext context = new RecordingPluginContext(new TestPluginLogger());
        ParameterPlugin plugin = new ParameterPlugin();

        plugin.init(context);
        plugin.enable();
        context.actions()
                .execute(
                        ParameterPlugin.TRANSFER_BINDINGS_ACTION_ID,
                        new ContextMenuSelection(
                                1L,
                                "document-1",
                                ContextMenuRegistry.Location.PART_TAB,
                                List.of(new ContextMenuSelection.Item(
                                        ContextMenuRegistry.ObjectKind.ART_MESH, "ArtMeshFace"))));

        assertEquals(
                List.of("transfer:p1->p2:ArtMeshFace:true"), context.cubism().batchWrites());
    }

    @Test
    void canceledContextMenuTransferDoesNotWrite() {
        RecordingPluginContext context = new RecordingPluginContext(new TestPluginLogger());
        context.uiHost().confirmResult = false;
        ParameterPlugin plugin = new ParameterPlugin();

        plugin.init(context);
        plugin.enable();
        context.actions()
                .execute(
                        ParameterPlugin.TRANSFER_BINDINGS_ACTION_ID,
                        new ContextMenuSelection(
                                1L,
                                "document-1",
                                ContextMenuRegistry.Location.PART_TAB,
                                List.of(new ContextMenuSelection.Item(
                                        ContextMenuRegistry.ObjectKind.ART_MESH, "ArtMeshFace"))));

        assertTrue(context.cubism().batchWrites().isEmpty());
    }

    @Test
    void transferConfirmationHasExactlyOneLocaleOwnedTerminalQuestionMark() {
        RecordingPluginContext context = new RecordingPluginContext(new TestPluginLogger());
        context.uiHost().confirmResult = false;
        ParameterPlugin plugin = new ParameterPlugin();

        plugin.init(context);
        plugin.enable();
        context.actions()
                .execute(
                        ParameterPlugin.TRANSFER_BINDINGS_ACTION_ID,
                        new ContextMenuSelection(
                                1L,
                                "document-1",
                                ContextMenuRegistry.Location.PART_TAB,
                                List.of(new ContextMenuSelection.Item(
                                        ContextMenuRegistry.ObjectKind.ART_MESH, "ArtMeshFace"))));

        DialogRequest confirm = context.uiHost().lastConfirmRequest();
        assertNotNull(confirm, "the transfer confirmation must be shown before the write");
        String message = confirm.body();
        assertFalse(message.contains("??"), "the code must not append a second question mark: " + message);
        int terminal = 0;
        for (int index = message.length() - 1; index >= 0; index--) {
            char c = message.charAt(index);
            if (c == '?' || c == '\uFF1F') terminal++;
            else break;
        }
        assertEquals(1, terminal, "exactly one locale-owned terminal question mark: " + message);
        assertTrue(context.cubism().batchWrites().isEmpty());
    }

    @Test
    void batchActionsUseTypedModelBindingOperations() {
        RecordingPluginContext context = new RecordingPluginContext(new TestPluginLogger());
        ParameterPlugin plugin = new ParameterPlugin();
        plugin.init(context);
        plugin.enable();

        assertEquals(
                List.of(
                        "parameter.csv.export",
                        "parameter.csv.import",
                        "parameter.bindings.invert",
                        "parameter.bindings.transfer"),
                context.actions().actions().stream()
                        .map(ActionRegistry.Action::id)
                        .toList());

        context.actions().execute("parameter.bindings.invert");
        context.actions().execute("parameter.bindings.transfer");

        assertEquals(
                List.of("invert:ArtMeshFace", "transfer:p1->p2:ArtMeshFace:true"),
                context.cubism().batchWrites());
    }

    @Test
    void importActionWritesThroughUnifiedParameterSetter() {
        RecordingPluginContext context = new RecordingPluginContext(new TestPluginLogger());
        context.uiHost().chosenFile = Optional.of("imports/params.csv");
        ParameterPlugin plugin = new ParameterPlugin(ignored -> Optional.of("id,value\np1,0.75\n"));

        plugin.init(context);
        plugin.enable();
        context.actions().execute(ParameterCsvService.IMPORT_ACTION_ID);

        assertEquals(0.75f, context.cubism().parameterValue());
        assertEquals(List.of("p1=0.75"), context.cubism().writes());
        assertEquals(
                ParameterCsvService.IMPORT_COMPLETED,
                context.uiHost().notifications().get(0).id());
    }

    @Test
    void disposableScopeClosesActions() throws Exception {
        RecordingPluginContext context = new RecordingPluginContext(new TestPluginLogger());
        ParameterPlugin plugin = new ParameterPlugin();
        plugin.init(context);
        plugin.enable();
        context.disposableScope().close();
        assertTrue(context.actions().actions().isEmpty());
    }

    private static final class RecordingPluginContext extends FakePluginContext {
        private final DisposableScope disposableScope = new DisposableScope();
        private final RecordingActionRegistry actions = new RecordingActionRegistry();
        private final RecordingMenuRegistry menus = new RecordingMenuRegistry();
        private final RecordingUiHost uiHost = new RecordingUiHost();
        private final RecordingContextMenuRegistry contextMenu = new RecordingContextMenuRegistry();
        private final FakeUserFileAccessService userFiles = new FakeUserFileAccessService();
        private final FakeEditorCommandService editorCommands = new FakeEditorCommandService();
        private final PluginLogger logger;
        private final FixedCubismFacade cubism = new FixedCubismFacade();

        RecordingPluginContext(PluginLogger logger) {
            super(FakePluginContext.builder());
            this.logger = logger;
        }

        @Override
        public PluginLogger logger() {
            return logger;
        }

        @Override
        public FixedCubismFacade cubism() {
            return cubism;
        }

        @Override
        public RecordingActionRegistry actions() {
            return actions;
        }

        @Override
        public RecordingMenuRegistry menus() {
            return menus;
        }

        public RecordingContextMenuRegistry contextMenu() {
            return contextMenu;
        }

        @Override
        public DisposableScope disposableScope() {
            return disposableScope;
        }

        @Override
        public RecordingUiHost uiHost() {
            return uiHost;
        }

        @Override
        public FakeUserFileAccessService userFiles() {
            return userFiles;
        }

        FakeEditorCommandService editorCommands() {
            return editorCommands;
        }

        @Override
        public dev.turboism.sdk.plugin.PluginServiceDirectory services() {
            return dev.turboism.sdk.plugin.PluginServices.builder()
                    .supply(dev.turboism.sdk.ui.context.ContextMenuRegistry.class, () -> this.contextMenu())
                    .supply(dev.turboism.sdk.ui.UiHostCapabilityService.class, () -> this.uiHost())
                    .supply(UserFileAccessService.class, () -> this.userFiles)
                    .supply(EditorCommandService.class, () -> this.editorCommands)
                    .fallback(dev.turboism.sdk.plugin.PluginServices.of(this))
                    .build();
        }
    }

    private static final class FakeUserFileAccessService implements UserFileAccessService {
        private final AtomicBoolean lastHandleClosed = new AtomicBoolean();

        boolean lastHandleClosed() {
            return lastHandleClosed.get();
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public CompletionStage<UserFileRequestResult> request(final UserFileRequest request) {
            lastHandleClosed.set(false);
            final UserFileHandle handle = new UserFileHandle() {
                @Override
                public String id() {
                    return "handle-1";
                }

                @Override
                public String displayName() {
                    return "parameters.csv";
                }

                @Override
                public UserFileMode mode() {
                    return request.mode();
                }

                @Override
                public UserFileLifetime lifetime() {
                    return request.lifetime();
                }

                @Override
                public UserFileHandleState state() {
                    return lastHandleClosed.get() ? UserFileHandleState.CLOSED : UserFileHandleState.ACTIVE;
                }

                @Override
                public void revoke() {
                    lastHandleClosed.set(true);
                }

                @Override
                public void close() {
                    lastHandleClosed.set(true);
                }
            };
            return CompletableFuture.completedFuture(
                    new UserFileRequestResult(UserFileRequestStatus.GRANTED, Optional.of(handle), Optional.empty()));
        }

        @Override
        public CompletionStage<UserFileReadResult<String>> readUtf8(final UserFileHandle handle, final int maxBytes) {
            return CompletableFuture.completedFuture(
                    new UserFileReadResult<>(Optional.of(""), Optional.empty(), false));
        }

        @Override
        public CompletionStage<UserFileReadResult<byte[]>> readBytes(final UserFileHandle handle, final int maxBytes) {
            return CompletableFuture.completedFuture(
                    new UserFileReadResult<>(Optional.of(new byte[0]), Optional.empty(), false));
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeUtf8Atomic(final UserFileHandle handle, final String content) {
            return CompletableFuture.completedFuture(new UserFileWriteResult(true, Optional.empty()));
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeBytesAtomic(final UserFileHandle handle, final byte[] bytes) {
            return CompletableFuture.completedFuture(new UserFileWriteResult(true, Optional.empty()));
        }
    }

    private static final class FakeEditorCommandService implements EditorCommandService {
        private final List<EditorFileCommandRequest> requests = new ArrayList<>();

        List<EditorFileCommandRequest> requests() {
            return List.copyOf(requests);
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public Set<EditorCommand> available() {
            return Set.of();
        }

        @Override
        public EditorCommandResult execute(final EditorCommand command) {
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.id());
        }

        @Override
        public EditorCommandResult execute(final EditorFileCommandRequest request) {
            requests.add(request);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }

        @Override
        public EditorCommandResult execute(final EditorParameterizedRequest request) {
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }
    }

    private static final class FixedCubismFacade implements CubismFacade {
        private final List<String> writes = new ArrayList<>();
        private final List<String> batchWrites = new ArrayList<>();
        private float parameterValue = 0.5f;
        private List<String> selectedObjectIds = List.of("parameter:p2");

        float parameterValue() {
            return parameterValue;
        }

        List<String> writes() {
            return List.copyOf(writes);
        }

        List<String> batchWrites() {
            return List.copyOf(batchWrites);
        }

        void selectedObjectIds(final List<String> ids) {
            selectedObjectIds = List.copyOf(ids);
        }

        @Override
        public CubismRuntimeSnapshot runtime() {
            return new CubismRuntimeSnapshot(
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    new dev.turboism.sdk.cubism.SelectionSnapshot(
                            selectedObjectIds, Optional.of("p1"), Optional.of("ArtMeshFace"), Optional.empty()),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of());
        }

        @Override
        public Optional<ProjectSnapshot> activeProject() {
            return Optional.empty();
        }

        @Override
        public Optional<DocumentSnapshot> activeDocument() {
            return Optional.empty();
        }

        @Override
        public Optional<ModelSnapshot> activeModel() {
            return Optional.empty();
        }

        @Override
        public boolean isHostPresent() {
            return false;
        }

        @Override
        public dev.turboism.sdk.cubism.model.CubismModelAccess model() {
            return () -> new CubismModel() {
                private final Parameter parameter = new Parameter() {
                    @Override
                    public ParameterId id() {
                        return new ParameterId("p1");
                    }

                    @Override
                    public float getValue() {
                        return parameterValue;
                    }

                    @Override
                    public float getMinimumValue() {
                        return -1.0f;
                    }

                    @Override
                    public float getMaximumValue() {
                        return 1.0f;
                    }

                    @Override
                    public float getDefaultValue() {
                        return 0.0f;
                    }

                    @Override
                    public void setValue(float value) {
                        parameterValue = value;
                        writes.add("p1=" + value);
                    }
                };
                private final Parameter destinationParameter = new Parameter() {
                    @Override
                    public ParameterId id() {
                        return new ParameterId("p2");
                    }

                    @Override
                    public float getValue() {
                        return 0.0f;
                    }

                    @Override
                    public float getMinimumValue() {
                        return -1.0f;
                    }

                    @Override
                    public float getMaximumValue() {
                        return 1.0f;
                    }

                    @Override
                    public float getDefaultValue() {
                        return 0.0f;
                    }

                    @Override
                    public void setValue(float value) {}
                };

                @Override
                public ModelId id() {
                    return new ModelId("model-1");
                }

                @Override
                public ParameterBindingBatchOperations parameterBindingBatch() {
                    return new ParameterBindingBatchOperations() {
                        @Override
                        public void invert(List<ParameterBindingTarget> targets) {
                            batchWrites.add("invert:" + targets.get(0).id());
                        }

                        @Override
                        public void transfer(ParameterBindingTransferPlan plan) {
                            batchWrites.add(
                                    "transfer:" + plan.sourceParameterId().value() + "->"
                                            + plan.targetParameterId().value() + ":"
                                            + plan.targets().get(0).id()
                                            + ":" + plan.invertAfterTransfer());
                        }
                    };
                }

                @Override
                public dev.turboism.sdk.cubism.model.Parameters parameters() {
                    return new dev.turboism.sdk.cubism.model.Parameters() {
                        @Override
                        public List<Parameter> all() {
                            return List.of(parameter, destinationParameter);
                        }

                        @Override
                        public Parameter find(ParameterId id) {
                            if (parameter.id().equals(id)) return parameter;
                            if (destinationParameter.id().equals(id)) return destinationParameter;
                            throw new java.util.NoSuchElementException(id.value());
                        }
                    };
                }

                @Override
                public dev.turboism.sdk.cubism.model.Parts parts() {
                    throw unsupported();
                }

                @Override
                public dev.turboism.sdk.cubism.model.Drawables drawables() {
                    throw unsupported();
                }

                @Override
                public dev.turboism.sdk.cubism.model.Deformers deformers() {
                    throw unsupported();
                }

                @Override
                public dev.turboism.sdk.cubism.model.Glues glues() {
                    throw unsupported();
                }

                @Override
                public void update() {
                    throw unsupported();
                }
            };
        }

        private static UnsupportedOperationException unsupported() {
            return new UnsupportedOperationException("not used");
        }
    }

    private static final class TestPluginLogger implements PluginLogger {
        private final List<String> messages = new ArrayList<>();

        @Override
        public void debug(String message) {
            messages.add("DEBUG: " + message);
        }

        @Override
        public void info(String message) {
            messages.add("INFO: " + message);
        }

        @Override
        public void warn(String message) {
            messages.add("WARN: " + message);
        }

        @Override
        public void error(String message) {
            messages.add("ERROR: " + message);
        }

        @Override
        public void error(String message, Throwable throwable) {
            messages.add("ERROR: " + message + ": " + throwable.getMessage());
        }

        List<String> messages() {
            return List.copyOf(messages);
        }
    }
}
