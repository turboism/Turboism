package dev.turboism.plugin.modeltemplateworkbench;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.plugin.modeltemplateworkbench.domain.ArtMeshMappingState.MappingFilter;
import dev.turboism.plugin.modeltemplateworkbench.domain.TemplateCatalogFilter.ScopeFilter;
import dev.turboism.plugin.modeltemplateworkbench.ui.ModelTemplateWorkbenchDialog;
import dev.turboism.plugin.modeltemplateworkbench.ui.TemplateFormDialogs.TemplateMetadataInput;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import dev.turboism.sdk.cubism.template.ModelTemplateService.ApplyRequest;
import dev.turboism.sdk.cubism.template.ModelTemplateService.ApplyResult;
import dev.turboism.sdk.cubism.template.ModelTemplateService.ArtMeshMapping;
import dev.turboism.sdk.cubism.template.ModelTemplateService.CreateRequest;
import dev.turboism.sdk.cubism.template.ModelTemplateService.IdMergeMode;
import dev.turboism.sdk.cubism.template.ModelTemplateService.ImportRequest;
import dev.turboism.sdk.cubism.template.ModelTemplateService.PreviewRequest;
import dev.turboism.sdk.cubism.template.ModelTemplateService.Scope;
import dev.turboism.sdk.cubism.template.ModelTemplateService.TemplateCatalog;
import dev.turboism.sdk.cubism.template.ModelTemplateService.TemplateEntry;
import dev.turboism.sdk.cubism.template.ModelTemplateService.TemplatePreview;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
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
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link ModelTemplateWorkbenchPlugin} static zero-polling guarantees, 5-locale i18n
 * completeness, lifecycle/generation fencing, {@link UiScheduler#runUiTeardown} disposal,
 * event-driven catalog refresh and stale invalidation, 5.1+ template workflows, and 5.0 fallback.
 */
final class ModelTemplateWorkbenchPluginLifecycleTest {

    private static final List<String> ALL_LOCALES = List.of("en", "zh_Hans", "zh_Hant", "ja", "ko");

    @Test
    void allProductionSourcesContainZeroTimersPollingOrBlockingJoins() throws IOException {
        final Path srcRoot = Path.of("src/main/java");
        assertTrue(Files.isDirectory(srcRoot), "src/main/java must exist");
        final List<String> forbidden =
                List.of("javax.swing.Timer", "java.util.Timer", "ScheduledExecutorService", "Thread.sleep", ".join()");
        try (Stream<Path> walk = Files.walk(srcRoot)) {
            final List<Path> javaFiles =
                    walk.filter(p -> p.toString().endsWith(".java")).toList();
            assertFalse(javaFiles.isEmpty());
            for (final Path file : javaFiles) {
                final String content = Files.readString(file, StandardCharsets.UTF_8);
                for (final String token : forbidden) {
                    assertFalse(
                            content.contains(token),
                            "Forbidden polling/timer/blocking token '" + token + "' found in " + file);
                }
            }
        }
    }

    @Test
    void localizationCoversAllFiveLocalesAndBaselineKeys() throws IOException {
        final List<String> baselineKeys;
        try (InputStream in =
                getClass().getClassLoader().getResourceAsStream("META-INF/turboism/i18n/baseline-keys.txt")) {
            assertNotNull(in, "baseline-keys.txt must be present");
            baselineKeys = new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .lines()
                    .filter(line -> !line.isBlank())
                    .toList();
        }
        assertFalse(baselineKeys.isEmpty());

        for (final String locale : ALL_LOCALES) {
            final Properties props = loadBundle(locale);
            for (final String key : baselineKeys) {
                final String value = props.getProperty(key);
                assertNotNull(value, "Missing key '" + key + "' in locale " + locale);
                assertFalse(value.isBlank(), "Blank key '" + key + "' in locale " + locale);
            }
        }
    }

    @Test
    void staleQueuedOpenIsRejectedAcrossDisableAndReEnableAndTeardownRunsViaCachedScheduler() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires Xvfb or desktop display");

        final FakeTemplateService templateService = new FakeTemplateService(true);
        final RecordingActionRegistry actions = new RecordingActionRegistry();
        final RecordingMenuRegistry menus = new RecordingMenuRegistry();
        final DeferredUiScheduler scheduler = new DeferredUiScheduler();

        final PluginContext context = FakePluginContext.builder()
                .actions(actions)
                .menus(menus)
                .uiScheduler(scheduler)
                .cubism(new StubCubismFacade(templateService))
                .build();

        final ModelTemplateWorkbenchPlugin plugin = new ModelTemplateWorkbenchPlugin();
        plugin.init(context);
        plugin.enable();

        assertTrue(actions.hasAction(ModelTemplateWorkbenchPlugin.OPEN_WORKBENCH_ACTION_ID));
        assertEquals(1, menus.contributions.size());

        // Trigger action while UI queue is paused, then disable before the queued open runs.
        actions.invoke(ModelTemplateWorkbenchPlugin.OPEN_WORKBENCH_ACTION_ID);
        assertEquals(1, scheduler.queuedTasks.size());

        plugin.disable();
        scheduler.drainAllOnEdt();
        assertNull(plugin.activeDialogForTest(), "Stale queued open must not create a dialog after disable");

        // Re-enable, open workbench, then disable and verify runUiTeardown disposes the window.
        plugin.enable();
        actions.invoke(ModelTemplateWorkbenchPlugin.OPEN_WORKBENCH_ACTION_ID);
        scheduler.drainAllOnEdt();

        final ModelTemplateWorkbenchDialog opened = plugin.activeDialogForTest();
        assertNotNull(opened, "Workbench dialog should be created when enabled");
        assertTrue(opened.isDisplayable());
        assertFalse(opened.isLegacyFallbackActive());

        plugin.disable();
        assertEquals(1, scheduler.teardownCalls.get(), "disable() must dispose captured dialog via runUiTeardown");
        assertNull(plugin.activeDialogForTest());
        assertFalse(opened.isDisplayable());

        plugin.shutdown();
    }

    @Test
    void fullWorkbenchSupportsCatalogManagementMappingEditApplyAndEventSynchronization() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires Xvfb or desktop display");

        final FakeTemplateService templateService = new FakeTemplateService(true);
        final FakeUserFileService userFiles = new FakeUserFileService(new byte[] {1, 2, 3, 4});
        final RecordingActionRegistry actions = new RecordingActionRegistry();
        final FakeDirectUiScheduler scheduler = new FakeDirectUiScheduler();

        final PluginContext context = FakePluginContext.builder()
                .actions(actions)
                .menus(new RecordingMenuRegistry())
                .uiScheduler(scheduler)
                .userFiles(userFiles)
                .cubism(new StubCubismFacade(templateService))
                .build();

        final ModelTemplateWorkbenchPlugin plugin = new ModelTemplateWorkbenchPlugin();
        plugin.init(context);
        plugin.enable();

        SwingUtilities.invokeAndWait(() -> actions.invoke(ModelTemplateWorkbenchPlugin.OPEN_WORKBENCH_ACTION_ID));
        final ModelTemplateWorkbenchDialog dialog = plugin.activeDialogForTest();
        assertNotNull(dialog);

        try {
            awaitWorkbenchIdle(dialog);
            SwingUtilities.invokeAndWait(() -> {
                assertFalse(dialog.isLegacyFallbackActive());
                assertEquals(2, dialog.catalogPanel().visibleCount());

                // Selecting OFFICIAL disables Delete with read-only tooltip.
                dialog.catalogPanel().selectTemplateById("official-1");
                assertFalse(dialog.isDeleteButtonEnabled());
                assertNotNull(dialog.deleteButtonTooltip());

                // Filtering by LOCAL shows only local template and enables Delete.
                dialog.catalogPanel().setScopeFilter(ScopeFilter.LOCAL);
                assertEquals(1, dialog.catalogPanel().visibleCount());
                assertTrue(dialog.isDeleteButtonEnabled());
            });
            awaitWorkbenchIdle(dialog);

            SwingUtilities.invokeAndWait(() -> {
                // Preview table shows auto-mappings and supports unmatched filter + inline edit.
                dialog.mappingPreviewPanel().setMappingFilter(MappingFilter.UNMATCHED);
                assertEquals(1, dialog.mappingPreviewPanel().displayedRowCount());
                dialog.mappingPreviewPanel().reassignMapping("TplMouth", "TargetMouth");
                assertEquals(0, dialog.mappingPreviewPanel().displayedRowCount());
                dialog.mappingPreviewPanel().setMappingFilter(MappingFilter.ALL);
                assertEquals(2, dialog.mappingPreviewPanel().displayedRowCount());

                // Configure ADD merge mode and apply.
                dialog.mergeStrategyPanel().setIdMergeMode(IdMergeMode.ADD);
                dialog.mappingPreviewPanel().setReplaceAutoMappings(true);
                final Optional<ApplyResult> applyResult = dialog.triggerApply();
                assertTrue(applyResult.isPresent());
                assertNotNull(templateService.lastApplyRequest);
                assertEquals(IdMergeMode.ADD, templateService.lastApplyRequest.idMergeMode());
                assertTrue(templateService.lastApplyRequest.replaceAutoMappings());
                assertEquals(
                        2, templateService.lastApplyRequest.artMeshMappings().size());

                // Create local template asynchronously.
                dialog.catalogPanel().setScopeFilter(ScopeFilter.ALL);
                dialog.triggerCreate(new TemplateMetadataInput("My Custom Rig", "Artist", "Custom rig", false));
            });
            awaitWorkbenchIdle(dialog);

            SwingUtilities.invokeAndWait(() -> {
                assertEquals(3, dialog.catalogPanel().visibleCount());
                dialog.triggerImport(new TemplateMetadataInput("Imported Rig", "Team", "Shared cmo3", false));
            });
            awaitWorkbenchIdle(dialog);

            SwingUtilities.invokeAndWait(() -> {
                assertEquals(4, dialog.catalogPanel().visibleCount());
                assertEquals(1, userFiles.requestCount.get());

                // Delete newly imported local template.
                assertTrue(dialog.triggerDeleteSelected());
            });
            awaitWorkbenchIdle(dialog);

            SwingUtilities.invokeAndWait(
                    () -> assertEquals(3, dialog.catalogPanel().visibleCount()));

            // Lifecycle events: History / ModelObject / ProjectDocument mark preview stale; CREATE refreshes catalog.
            plugin.onHistoryAfter(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.UNDO, true, 5, 4));
            SwingUtilities.invokeAndWait(
                    () -> assertTrue(dialog.mappingPreviewPanel().isStale()));

            // Template CREATE event refreshes catalog and clears stale indicator.
            templateService.entries.add(
                    new TemplateEntry("local-ext", "External Local", Scope.LOCAL, "Ext", "Added externally", false, 0));
            plugin.onModelTemplateAfter(new ModelTemplateLifecycleEvent.After(
                    ModelTemplateLifecycleEvent.Operation.CREATE, "local-ext", true));
            awaitWorkbenchIdle(dialog);
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(4, dialog.catalogPanel().visibleCount());
                assertFalse(dialog.mappingPreviewPanel().isStale());
            });

            plugin.onModelObjectAfter(new ModelObjectLifecycleEvent.After(
                    ModelObjectLifecycleEvent.Operation.RENAME,
                    ModelObjectKind.ART_MESH,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    true,
                    Optional.empty()));
            SwingUtilities.invokeAndWait(
                    () -> assertTrue(dialog.mappingPreviewPanel().isStale()));

            plugin.onProjectDocumentAfter(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                    true,
                    Optional.of("doc-2"),
                    Optional.of(DocumentKind.MODEL)));
            SwingUtilities.invokeAndWait(
                    () -> assertTrue(dialog.mappingPreviewPanel().isStale()));
        } finally {
            plugin.shutdown();
        }
    }

    @Test
    void onModelTemplateAfterPreservesUnappliedManualEditsAndMarksPreviewStale() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires Xvfb or desktop display");

        final FakeTemplateService templateService = new FakeTemplateService(true);
        final RecordingActionRegistry actions = new RecordingActionRegistry();
        final FakeDirectUiScheduler scheduler = new FakeDirectUiScheduler();

        final PluginContext context = FakePluginContext.builder()
                .actions(actions)
                .menus(new RecordingMenuRegistry())
                .uiScheduler(scheduler)
                .cubism(new StubCubismFacade(templateService))
                .build();

        final ModelTemplateWorkbenchPlugin plugin = new ModelTemplateWorkbenchPlugin();
        plugin.init(context);
        plugin.enable();

        SwingUtilities.invokeAndWait(() -> actions.invoke(ModelTemplateWorkbenchPlugin.OPEN_WORKBENCH_ACTION_ID));
        final ModelTemplateWorkbenchDialog dialog = plugin.activeDialogForTest();
        assertNotNull(dialog);

        try {
            awaitWorkbenchIdle(dialog);
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(dialog.mappingPreviewPanel().isReplaceAutoMappings());
                dialog.mappingPreviewPanel().reassignMapping("TplEyeL", null);
                dialog.mappingPreviewPanel().reassignMapping("TplMouth", "TargetHair");
                assertTrue(dialog.mappingPreviewPanel().hasUnappliedManualEdits());
                assertFalse(dialog.mappingPreviewPanel().isStale());
            });

            // External template CREATE triggers refreshCatalog() while the same template remains selected.
            templateService.entries.add(
                    new TemplateEntry("local-ext", "External Local", Scope.LOCAL, "Ext", "External", false, 0));
            plugin.onModelTemplateAfter(new ModelTemplateLifecycleEvent.After(
                    ModelTemplateLifecycleEvent.Operation.CREATE, "local-ext", true));

            awaitWorkbenchIdle(dialog);
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(3, dialog.catalogPanel().visibleCount());
                assertTrue(
                        dialog.mappingPreviewPanel().isStale(),
                        "Same-template catalog refresh with unapplied edits must mark preview stale");
                assertEquals(
                        List.of(new ArtMeshMapping("TplMouth", "TargetHair")),
                        dialog.mappingPreviewPanel()
                                .mappingState()
                                .orElseThrow()
                                .buildExplicitMappings(),
                        "Unapplied manual edits must not be wiped by same-template catalog refresh");
            });
        } finally {
            plugin.shutdown();
        }
    }

    @Test
    void cubism50UnavailableServiceActivatesLegacyFallbackAndExecutesModelingTemplateCommand() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires Xvfb or desktop display");

        final FakeUserFileService userFiles = new FakeUserFileService(new byte[] {9, 8, 7});
        final RecordingEditorCommandService editorCommands = new RecordingEditorCommandService();
        final RecordingActionRegistry actions = new RecordingActionRegistry();
        final FakeDirectUiScheduler scheduler = new FakeDirectUiScheduler();

        final PluginContext context = FakePluginContext.builder()
                .actions(actions)
                .menus(new RecordingMenuRegistry())
                .uiScheduler(scheduler)
                .userFiles(userFiles)
                .service(EditorCommandService.class, editorCommands)
                .cubism(new StubCubismFacade(ModelTemplateService.unavailable()))
                .build();

        final ModelTemplateWorkbenchPlugin plugin = new ModelTemplateWorkbenchPlugin();
        plugin.init(context);
        plugin.enable();

        SwingUtilities.invokeAndWait(() -> actions.invoke(ModelTemplateWorkbenchPlugin.OPEN_WORKBENCH_ACTION_ID));
        final ModelTemplateWorkbenchDialog dialog = plugin.activeDialogForTest();
        assertNotNull(dialog);

        try {
            awaitWorkbenchIdle(dialog);
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(dialog.isLegacyFallbackActive(), "5.0 environment must activate legacy fallback card");
                dialog.triggerLegacyFileApply();
                assertEquals(1, userFiles.requestCount.get());
                assertEquals(1, editorCommands.executedFileCommands.size());
                assertEquals(
                        EditorFileCommand.MODELING_TEMPLATE,
                        editorCommands.executedFileCommands.get(0).command());
            });
        } finally {
            plugin.shutdown();
        }
    }

    @Test
    void asyncPipelineRunsOffEdtCancelsStalePreviewAndCoalescesSelfMutationRefreshes() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires Xvfb or desktop display");

        final AtomicBoolean anyCallOnEdt = new AtomicBoolean(false);
        final AtomicInteger listCalls = new AtomicInteger(0);
        final CountDownLatch officialPreviewEntered = new CountDownLatch(1);
        final CountDownLatch releaseOfficialPreview = new CountDownLatch(1);
        final AtomicReference<ModelTemplateWorkbenchPlugin> pluginRef = new AtomicReference<>();

        final FakeTemplateService templateService = new FakeTemplateService(true) {
            @Override
            public TemplateCatalog list() {
                if (SwingUtilities.isEventDispatchThread()) {
                    anyCallOnEdt.set(true);
                }
                listCalls.incrementAndGet();
                return super.list();
            }

            @Override
            public TemplatePreview preview(final PreviewRequest request) {
                if (SwingUtilities.isEventDispatchThread()) {
                    anyCallOnEdt.set(true);
                }
                if ("official-1".equals(request.templateId())) {
                    officialPreviewEntered.countDown();
                    try {
                        releaseOfficialPreview.await(5, TimeUnit.SECONDS);
                    } catch (final InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                }
                return super.preview(request);
            }

            @Override
            public TemplateEntry create(final CreateRequest request) {
                if (SwingUtilities.isEventDispatchThread()) {
                    anyCallOnEdt.set(true);
                }
                final TemplateEntry created = super.create(request);
                final ModelTemplateWorkbenchPlugin activePlugin = pluginRef.get();
                if (activePlugin != null) {
                    activePlugin.onModelTemplateAfter(new ModelTemplateLifecycleEvent.After(
                            ModelTemplateLifecycleEvent.Operation.CREATE, created.id(), true));
                }
                return created;
            }

            @Override
            public TemplateEntry importTemplate(final ImportRequest request) {
                if (SwingUtilities.isEventDispatchThread()) {
                    anyCallOnEdt.set(true);
                }
                final TemplateEntry imported = super.importTemplate(request);
                final ModelTemplateWorkbenchPlugin activePlugin = pluginRef.get();
                if (activePlugin != null) {
                    activePlugin.onModelTemplateAfter(new ModelTemplateLifecycleEvent.After(
                            ModelTemplateLifecycleEvent.Operation.IMPORT, imported.id(), true));
                }
                return imported;
            }

            @Override
            public boolean delete(final String templateId) {
                final boolean deleted = super.delete(templateId);
                final ModelTemplateWorkbenchPlugin activePlugin = pluginRef.get();
                if (deleted && activePlugin != null) {
                    activePlugin.onModelTemplateAfter(new ModelTemplateLifecycleEvent.After(
                            ModelTemplateLifecycleEvent.Operation.DELETE, templateId, true));
                }
                return deleted;
            }
        };

        final FakeUserFileService userFiles = new FakeUserFileService(new byte[] {1, 2, 3, 4});
        final RecordingActionRegistry actions = new RecordingActionRegistry();
        final SwingEdtUiScheduler scheduler = new SwingEdtUiScheduler();

        final PluginContext context = FakePluginContext.builder()
                .actions(actions)
                .menus(new RecordingMenuRegistry())
                .uiScheduler(scheduler)
                .userFiles(userFiles)
                .cubism(new StubCubismFacade(templateService))
                .build();

        final ModelTemplateWorkbenchPlugin plugin = new ModelTemplateWorkbenchPlugin();
        pluginRef.set(plugin);
        plugin.init(context);
        plugin.enable();

        SwingUtilities.invokeAndWait(() -> actions.invoke(ModelTemplateWorkbenchPlugin.OPEN_WORKBENCH_ACTION_ID));
        SwingUtilities.invokeAndWait(() -> {});
        final ModelTemplateWorkbenchDialog dialog = plugin.activeDialogForTest();
        assertNotNull(dialog);

        try {
            awaitWorkbenchIdle(dialog);
            assertEquals(1, listCalls.get(), "Initial dialog open must scan catalog exactly once");
            assertFalse(anyCallOnEdt.get(), "list/preview/create/import must run off-EDT");

            // 1. Rapidly select official-1 (blocked in preview), then switch back to local-1.
            //    When official-1 finishes later, its stale preview must be discarded by generation token.
            SwingUtilities.invokeAndWait(() -> dialog.catalogPanel().selectTemplateById("official-1"));
            assertTrue(officialPreviewEntered.await(5, TimeUnit.SECONDS), "official-1 preview must start on worker");
            SwingUtilities.invokeAndWait(() -> dialog.catalogPanel().selectTemplateById("local-1"));
            releaseOfficialPreview.countDown();
            awaitWorkbenchIdle(dialog);
            SwingUtilities.invokeAndWait(() -> assertEquals(
                    "local-1",
                    dialog.mappingPreviewPanel()
                            .mappingState()
                            .orElseThrow()
                            .buildApplyRequest(
                                    false, IdMergeMode.OVERWRITE, ModelTemplateService.MergeOptions.defaults())
                            .templateId(),
                    "Stale preview from earlier selection must not overwrite latest selection"));

            // 2. Self-initiated create/import/delete must trigger only ONE catalog refresh each
            //    even when ModelTemplateLifecycleEvent.After fires concurrently.
            final int beforeCreate = listCalls.get();
            SwingUtilities.invokeAndWait(
                    () -> dialog.triggerCreate(new TemplateMetadataInput("Coalesced Create", "Author", "Desc", false)));
            awaitWorkbenchIdle(dialog);
            assertEquals(
                    beforeCreate + 1,
                    listCalls.get(),
                    "Self-initiated create + lifecycle After must coalesce to a single catalog refresh");

            final int beforeImport = listCalls.get();
            SwingUtilities.invokeAndWait(
                    () -> dialog.triggerImport(new TemplateMetadataInput("Coalesced Import", "Author", "Desc", false)));
            awaitWorkbenchIdle(dialog);
            assertEquals(
                    beforeImport + 1,
                    listCalls.get(),
                    "Self-initiated import + lifecycle After must coalesce to a single catalog refresh");

            final int beforeDelete = listCalls.get();
            SwingUtilities.invokeAndWait(() -> assertTrue(dialog.triggerDeleteSelected()));
            awaitWorkbenchIdle(dialog);
            assertEquals(
                    beforeDelete + 1,
                    listCalls.get(),
                    "Self-initiated delete + lifecycle After must coalesce to a single catalog refresh");

            // 3. External CREATE event still triggers a catalog refresh.
            final int beforeExternal = listCalls.get();
            templateService.entries.add(
                    new TemplateEntry("local-ext-2", "External Two", Scope.LOCAL, "Ext", "External", false, 0));
            plugin.onModelTemplateAfter(new ModelTemplateLifecycleEvent.After(
                    ModelTemplateLifecycleEvent.Operation.CREATE, "local-ext-2", true));
            awaitWorkbenchIdle(dialog);
            assertEquals(beforeExternal + 1, listCalls.get(), "External CREATE event must trigger a catalog refresh");

            assertFalse(anyCallOnEdt.get(), "list/preview/create/import must never execute on EDT");
        } finally {
            releaseOfficialPreview.countDown();
            plugin.shutdown();
        }
    }

    @Test
    void closingDialogCancelsInFlightPreviewSafely() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires Xvfb or desktop display");

        final CountDownLatch previewEntered = new CountDownLatch(1);
        final CountDownLatch releasePreview = new CountDownLatch(1);
        final FakeTemplateService templateService = new FakeTemplateService(true) {
            @Override
            public TemplatePreview preview(final PreviewRequest request) {
                previewEntered.countDown();
                try {
                    releasePreview.await(5, TimeUnit.SECONDS);
                } catch (final InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                return super.preview(request);
            }
        };

        final RecordingActionRegistry actions = new RecordingActionRegistry();
        final SwingEdtUiScheduler scheduler = new SwingEdtUiScheduler();
        final PluginContext context = FakePluginContext.builder()
                .actions(actions)
                .menus(new RecordingMenuRegistry())
                .uiScheduler(scheduler)
                .cubism(new StubCubismFacade(templateService))
                .build();

        final ModelTemplateWorkbenchPlugin plugin = new ModelTemplateWorkbenchPlugin();
        plugin.init(context);
        plugin.enable();

        SwingUtilities.invokeAndWait(() -> actions.invoke(ModelTemplateWorkbenchPlugin.OPEN_WORKBENCH_ACTION_ID));
        SwingUtilities.invokeAndWait(() -> {});
        final ModelTemplateWorkbenchDialog dialog = plugin.activeDialogForTest();
        assertNotNull(dialog);

        try {
            assertTrue(previewEntered.await(5, TimeUnit.SECONDS), "Background preview must begin");
            plugin.disable();
            releasePreview.countDown();
            SwingUtilities.invokeAndWait(() -> {});
            assertNull(plugin.activeDialogForTest());
            assertFalse(dialog.isDisplayable());
        } finally {
            releasePreview.countDown();
            plugin.shutdown();
        }
    }

    private static void awaitWorkbenchIdle(final ModelTemplateWorkbenchDialog dialog) throws Exception {
        for (int pass = 0; pass < 12; pass++) {
            dialog.drainWorkerForTest().get(5, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {});
            if (!dialog.hasPendingAsyncWorkForTest()) {
                dialog.drainWorkerForTest().get(5, TimeUnit.SECONDS);
                SwingUtilities.invokeAndWait(() -> {});
                if (!dialog.hasPendingAsyncWorkForTest()) {
                    return;
                }
            }
        }
        assertFalse(dialog.hasPendingAsyncWorkForTest(), "Workbench async tasks did not settle");
    }

    private static final class SwingEdtUiScheduler implements UiScheduler {
        @Override
        public Registration runOnUiThread(final Runnable task) {
            final AtomicBoolean canceled = new AtomicBoolean(false);
            SwingUtilities.invokeLater(() -> {
                if (!canceled.get()) {
                    task.run();
                }
            });
            return () -> canceled.set(true);
        }

        @Override
        public Registration runOnUiThreadLater(final Runnable task, final Duration delay) {
            return runOnUiThread(task);
        }

        @Override
        public boolean runUiTeardown(final Runnable task, final Duration timeout) {
            try {
                if (SwingUtilities.isEventDispatchThread()) {
                    task.run();
                } else {
                    SwingUtilities.invokeAndWait(task);
                }
                return true;
            } catch (final Exception ex) {
                throw new RuntimeException(ex);
            }
        }
    }

    private static Properties loadBundle(final String locale) throws IOException {
        final String path = "META-INF/turboism/i18n/messages_" + locale + ".properties";
        try (InputStream in =
                ModelTemplateWorkbenchPluginLifecycleTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "Missing i18n bundle: " + path);
            final Properties props = new Properties();
            props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return props;
        }
    }

    private static class FakeTemplateService implements ModelTemplateService {
        private final boolean available;
        final List<TemplateEntry> entries = new ArrayList<>();
        private ApplyRequest lastApplyRequest;

        private FakeTemplateService(final boolean available) {
            this.available = available;
            entries.add(new TemplateEntry(
                    "local-1", "Local Base Rig", Scope.LOCAL, "Artist", "Base body template", true, 1));
            entries.add(new TemplateEntry(
                    "official-1", "Official Head Template", Scope.OFFICIAL, "Live2D", "Official rig", true, 0));
        }

        @Override
        public TemplateCatalog list() {
            return new TemplateCatalog(available, List.copyOf(entries));
        }

        @Override
        public TemplateEntry create(final CreateRequest request) {
            final TemplateEntry created = new TemplateEntry(
                    "local-" + (entries.size() + 1),
                    request.name(),
                    Scope.LOCAL,
                    request.author(),
                    request.description(),
                    false,
                    0);
            entries.add(created);
            return created;
        }

        @Override
        public TemplateEntry importTemplate(final ImportRequest request) {
            final TemplateEntry imported = new TemplateEntry(
                    "local-imp-" + (entries.size() + 1),
                    request.name(),
                    Scope.LOCAL,
                    request.author(),
                    request.description(),
                    false,
                    0);
            entries.add(imported);
            return imported;
        }

        @Override
        public boolean delete(final String templateId) {
            return entries.removeIf(e -> e.scope() == Scope.LOCAL && e.id().equals(templateId));
        }

        @Override
        public TemplatePreview preview(final PreviewRequest request) {
            return new TemplatePreview(
                    available,
                    request.templateId(),
                    List.of("TplEyeL", "TplMouth"),
                    List.of("TargetEyeL", "TargetMouth", "TargetHair"),
                    List.of(new ArtMeshMapping("TplEyeL", "TargetEyeL")),
                    List.of("DeformerHead", "DeformerEyeL"),
                    List.of("ParamAngleX", "ParamEyeLOpen"));
        }

        @Override
        public ApplyResult apply(final ApplyRequest request) {
            this.lastApplyRequest = request;
            return new ApplyResult(
                    request.templateId(),
                    request.idMergeMode(),
                    request.artMeshMappings(),
                    List.of("DeformerHead"),
                    List.of("ParamAngleX"),
                    12,
                    24);
        }
    }

    private static final class FakeUserFileService implements UserFileAccessService {
        private final byte[] payload;
        private final AtomicInteger requestCount = new AtomicInteger();

        private FakeUserFileService(final byte[] payload) {
            this.payload = payload;
        }

        @Override
        public CompletionStage<UserFileRequestResult> request(final UserFileRequest request) {
            requestCount.incrementAndGet();
            final UserFileHandle handle = new UserFileHandle() {
                @Override
                public String id() {
                    return "grant-1";
                }

                @Override
                public String displayName() {
                    return "sample.cmo3";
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
                    return UserFileHandleState.ACTIVE;
                }

                @Override
                public void revoke() {}

                @Override
                public void close() {}
            };
            return CompletableFuture.completedFuture(
                    new UserFileRequestResult(UserFileRequestStatus.GRANTED, Optional.of(handle), Optional.empty()));
        }

        @Override
        public CompletionStage<UserFileReadResult<String>> readUtf8(final UserFileHandle handle, final int maxBytes) {
            return CompletableFuture.completedFuture(
                    new UserFileReadResult<>(Optional.empty(), Optional.empty(), false));
        }

        @Override
        public CompletionStage<UserFileReadResult<byte[]>> readBytes(final UserFileHandle handle, final int maxBytes) {
            return CompletableFuture.completedFuture(
                    new UserFileReadResult<>(Optional.of(payload.clone()), Optional.empty(), false));
        }

        @Override
        public CompletionStage<UserFileReadResult<byte[]>> readBytesBounded(
                final UserFileHandle handle, final int maxBytes) {
            return CompletableFuture.completedFuture(
                    new UserFileReadResult<>(Optional.of(payload.clone()), Optional.empty(), false));
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeUtf8Atomic(final UserFileHandle handle, final String content) {
            return CompletableFuture.completedFuture(new UserFileWriteResult(false, Optional.empty()));
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeBytesAtomic(
                final UserFileHandle handle, final byte[] content) {
            return CompletableFuture.completedFuture(new UserFileWriteResult(false, Optional.empty()));
        }
    }

    private static final class RecordingEditorCommandService implements EditorCommandService {
        private final List<EditorFileCommandRequest> executedFileCommands = new ArrayList<>();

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
            executedFileCommands.add(request);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }

        @Override
        public EditorCommandResult execute(final EditorParameterizedRequest request) {
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }
    }

    private static final class StubCubismFacade implements CubismFacade {
        private final ModelTemplateService templateService;

        private StubCubismFacade(final ModelTemplateService templateService) {
            this.templateService = templateService;
        }

        @Override
        public ModelTemplateService templates() {
            return templateService;
        }

        @Override
        public CubismRuntimeSnapshot runtime() {
            throw new UnsupportedOperationException();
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
        public Optional<dev.turboism.sdk.cubism.ModelSnapshot> activeModel() {
            return Optional.empty();
        }

        @Override
        public boolean isHostPresent() {
            return true;
        }
    }

    private static final class DeferredUiScheduler implements UiScheduler {
        private final List<Runnable> queuedTasks = new ArrayList<>();
        private final AtomicInteger teardownCalls = new AtomicInteger();

        @Override
        public dev.turboism.sdk.plugin.Registration runOnUiThread(final Runnable task) {
            queuedTasks.add(task);
            return () -> queuedTasks.remove(task);
        }

        @Override
        public dev.turboism.sdk.plugin.Registration runOnUiThreadLater(final Runnable task, final Duration delay) {
            queuedTasks.add(task);
            return () -> queuedTasks.remove(task);
        }

        @Override
        public boolean runUiTeardown(final Runnable task, final Duration timeout) {
            teardownCalls.incrementAndGet();
            try {
                if (SwingUtilities.isEventDispatchThread()) {
                    task.run();
                } else {
                    SwingUtilities.invokeAndWait(task);
                }
                return true;
            } catch (final Exception ex) {
                throw new RuntimeException(ex);
            }
        }

        private void drainAllOnEdt() throws Exception {
            final List<Runnable> copy = List.copyOf(queuedTasks);
            queuedTasks.clear();
            final AtomicReference<Throwable> failure = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                for (final Runnable task : copy) {
                    try {
                        task.run();
                    } catch (final Throwable t) {
                        failure.set(t);
                    }
                }
            });
            if (failure.get() != null) {
                throw new AssertionError(failure.get());
            }
        }
    }

    private static final class RecordingActionRegistry implements ActionRegistry {
        private final Map<String, Action> actions = new LinkedHashMap<>();

        @Override
        public Registration register(final String id, final Action action) {
            actions.put(id, action);
            return () -> actions.remove(id);
        }

        private boolean hasAction(final String id) {
            return actions.containsKey(id);
        }

        private void invoke(final String id) {
            final Action action = actions.get(id);
            assertNotNull(action, "Missing registered action: " + id);
            action.handler().accept(null);
        }
    }

    private static final class RecordingMenuRegistry implements MenuRegistry {
        private final List<MenuContribution> contributions = new ArrayList<>();

        @Override
        public Registration contribute(final MenuContribution contribution) {
            contributions.add(contribution);
            return () -> contributions.remove(contribution);
        }
    }
}
