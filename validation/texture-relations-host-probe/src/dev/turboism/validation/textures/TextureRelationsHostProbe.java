package dev.turboism.validation.textures;

import dev.turboism.sdk.cubism.model.TextureInputBinding;
import dev.turboism.sdk.cubism.model.TextureRelationsSnapshot;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.TurboismPlugin;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;

/** Test-only relation smoke with opt-in native-export observation; never full 025 acceptance. */
public final class TextureRelationsHostProbe implements TurboismPlugin {
    private PluginContext context;
    private volatile boolean stopped;
    private Thread worker;
    private Thread startupHelper;

    @Override
    public void init(final PluginContext context) {
        this.context = context;
    }

    @Override
    public void enable() {
        final String runId = System.getProperty("turboism.validation.textures.runId", "");
        if (runId.isBlank()) throw new IllegalStateException("Task-scoped runId is required");
        if (!dev.turboism.validation.SessionGate.enabled()
                && Boolean.getBoolean("turboism.validation.textures.startFree")) {
            startupHelper = new Thread(
                    () -> {
                        while (!stopped) {
                            try {
                                SwingUtilities.invokeAndWait(() -> {
                                    if (stopped) return;
                                    final String action = dev.turboism.validation.NativeFreeStartup.select();
                                    if (action != null) context.logger().info("TEXTURE_RELATIONS_" + action);
                                });
                                Thread.sleep(500L);
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                                return;
                            } catch (java.lang.reflect.InvocationTargetException error) {
                                context.logger().warn("Texture relation startup helper failed: " + error.getCause());
                                return;
                            }
                        }
                    },
                    "texture-relations-task-startup");
            startupHelper.setDaemon(true);
            startupHelper.start();
        }
        worker = new Thread(() -> run(runId), "texture-relations-host-smoke");
        worker.setDaemon(true);
        worker.start();
    }

    @Override
    public void disable() {
        stopped = true;
        if (worker != null) worker.interrupt();
        if (startupHelper != null) startupHelper.interrupt();
    }

    @Override
    public void shutdown() {
        disable();
    }

    private void run(final String runId) {
        if (dev.turboism.validation.SessionGate.enabled()
                && dev.turboism.validation.SessionGate.awaitTurn(
                                context.paths().stateDir(),
                                message -> context.logger().info(message))
                        == null) {
            return;
        }
        final Properties result = new Properties();
        final boolean exportObservation = Boolean.getBoolean("turboism.validation.textures.exportObservation");
        result.setProperty("schemaVersion", "1");
        result.setProperty("runId", runId);
        result.setProperty(
                "profile",
                exportObservation
                        ? (Boolean.getBoolean("turboism.validation.textures.exportSaveOnly")
                                ? "025-native-export-save-only-v1"
                                : "025-native-export-readable-v2")
                        : "025-relations-read-only-smoke");
        result.setProperty(
                "expectedHostVersion",
                expectedVersion(System.getProperty("turboism.validation.textures.expectedVersion", "5302")));
        result.setProperty("hostIdentityEvidence", "runner exact JAR/BAT identity and lifecycle evidence");
        result.setProperty("writeUndoPersistence", "NOT_TESTED: no model replacement or save");
        result.setProperty("full025Acceptance", "NOT_TESTED");
        result.setProperty("sharedAndMultipleInputsMatrix", "NOT_TESTED: requires dedicated fixture expectations");
        try {
            final long deadline =
                    System.nanoTime() + java.time.Duration.ofSeconds(180).toNanos();
            boolean ready = false;
            while (!stopped && System.nanoTime() < deadline) {
                final AtomicReference<Boolean> active = new AtomicReference<>(false);
                SwingUtilities.invokeAndWait(() -> {
                    if (stopped) return;
                    try {
                        active.set(context.cubism().isHostPresent()
                                && context.cubism().activeDocument().isPresent()
                                && context.cubism().activeModel().isPresent());
                    } catch (IllegalStateException unavailable) {
                        // Startup is bounded; projection errors after readiness are not retried.
                    }
                });
                if (active.get()) {
                    ready = true;
                    break;
                }
                Thread.sleep(1000);
            }
            if (stopped) return;
            if (!ready) throw new IllegalStateException("Active fixture/model readiness timed out");
            final AtomicReference<TextureRelationsSnapshot> observed = new AtomicReference<>();
            final AtomicReference<Throwable> failure = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                if (stopped) return;
                try {
                    final var document = context.cubism().activeDocument().orElseThrow();
                    final String expectedFixture = System.getProperty("turboism.validation.fixtureName", "");
                    // The SDK intentionally omits filePath. Its verified relativePath ends in
                    // the sanitized source basename; runner-generated fixture names are ASCII-safe.
                    final String relativePath = document.relativePath();
                    final String actualFixture = relativePath.substring(relativePath.lastIndexOf('/') + 1);
                    result.setProperty("fixture.expected", expectedFixture);
                    result.setProperty("fixture.actual", actualFixture);
                    if (expectedFixture.isBlank() || !expectedFixture.equals(actualFixture))
                        throw new IllegalStateException("Active document is not the task fixture copy");
                    final var model = context.cubism().model().active();
                    result.setProperty("documentId", document.documentId());
                    result.setProperty("modelId", model.id().value());
                    observed.set(model.textures().relations());
                } catch (Throwable error) {
                    failure.set(error);
                }
            });
            if (stopped) return;
            if (failure.get() != null) throw new IllegalStateException("Relation projection failed", failure.get());
            final var snapshot = observed.get();
            validate(snapshot);
            result.setProperty("binding", snapshot.binding());
            result.setProperty("generation", Long.toString(snapshot.generation()));
            result.setProperty("observationRevision", Long.toString(snapshot.revision()));
            result.setProperty("rawCount", Integer.toString(snapshot.rawImages().size()));
            result.setProperty(
                    "modelImageCount", Integer.toString(snapshot.modelImages().size()));
            result.setProperty(
                    "artMeshCount", Integer.toString(snapshot.artMeshInputs().size()));
            result.setProperty("assertion", "available nonempty relation graph with resolved mesh links");
            if (exportObservation) observeExport(result);
            result.setProperty("expected", "true");
            result.setProperty("actual", "true");
            result.setProperty("status", "PASS");
        } catch (Throwable error) {
            if (stopped) return;
            result.setProperty("status", "FAIL");
            result.setProperty(
                    "expected",
                    exportObservation
                            ? "coherent relation graph and export observation for the explicitly selected profile"
                            : "available nonempty coherent relation graph");
            result.setProperty("actual", error.toString());
            if (error.getCause() != null)
                result.setProperty("cause", error.getCause().toString());
            final StringWriter trace = new StringWriter();
            error.printStackTrace(new java.io.PrintWriter(trace));
            result.setProperty("failureTrace", trace.toString());
        }
        if (stopped) return;
        try {
            final var dir = context.paths().stateDir();
            Files.createDirectories(dir);
            final var output = new StringWriter();
            result.store(output, "025 bounded host probe; not full feature acceptance");
            Files.writeString(dir.resolve("relations-result.pending"), output.toString());
            Files.move(
                    dir.resolve("relations-result.pending"),
                    dir.resolve("relations-result.properties"),
                    StandardCopyOption.REPLACE_EXISTING);
            context.logger().info("TEXTURE_RELATIONS_SMOKE_RESULT status=" + result.getProperty("status"));
            if (dev.turboism.validation.SessionGate.enabled()) {
                dev.turboism.validation.SessionGate.complete(context.paths().stateDir(), result.getProperty("status"));
                return;
            }
            // Only this explicitly enabled test process is exited; no model was changed or saved.
            Runtime.getRuntime().exit("PASS".equals(result.getProperty("status")) ? 0 : 2);
        } catch (Exception error) {
            context.logger().warn("TEXTURE_RELATIONS_SMOKE_RESULT_WRITE_FAILED " + error);
        }
    }

    private void observeExport(final Properties result) throws Exception {
        final AtomicReference<java.util.concurrent.CompletionStage<dev.turboism.sdk.cubism.psd.PsdExportResult>> stage =
                new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                if (stopped) throw new IllegalStateException("Probe stopped");
                final var document = context.cubism().activeDocument().orElseThrow();
                final var model = context.cubism().model().active();
                final String relativePath = document.relativePath();
                final String basename = relativePath.substring(relativePath.lastIndexOf('/') + 1);
                if (!document.documentId().equals(result.getProperty("documentId"))
                        || !model.id().value().equals(result.getProperty("modelId"))
                        || !basename.equals(result.getProperty("fixture.expected"))) {
                    throw new IllegalStateException("Task fixture changed before export observation");
                }
                final var textures = model.textures();
                final var raw = textures.relations().rawImages();
                if (raw.size() != 1)
                    throw new IllegalStateException("Export observation requires exactly one raw image");
                result.setProperty("export.source", raw.get(0).id().value());
                stage.set(textures.exportRawImagePsd(raw.get(0).id()));
            } catch (Throwable error) {
                failure.set(error);
            }
        });
        if (failure.get() != null) throw new IllegalStateException("Export invocation failed", failure.get());
        // Never await a native dispatch on the EDT.
        final var exported = stage.get().toCompletableFuture().get(120, java.util.concurrent.TimeUnit.SECONDS);
        result.setProperty("export.status", exported.status().name());
        result.setProperty("export.diagnostic", exported.diagnostic());
        result.setProperty("export.fileIssued", Boolean.toString(exported.file().isPresent()));
        result.setProperty("export.fullFidelity", "NOT_VERIFIED");
        finishExportObservation(exported, result, Boolean.getBoolean("turboism.validation.textures.exportSaveOnly"));
    }

    /** Revokes every issued handle even if assertion or cleanup fails; preserves the primary failure. */
    static void finishExportObservation(
            final dev.turboism.sdk.cubism.psd.PsdExportResult exported, final Properties result, final boolean saveOnly)
            throws Exception {
        Throwable primary = null;
        try {
            if (saveOnly) validateSavedExportObservation(exported);
            else validateExportObservation(exported);
            result.setProperty("export.contentReadability", "NOT_INDEPENDENTLY_TESTED");
            result.setProperty("export.structure", "NOT_VERIFIED");
        } catch (Exception | Error error) {
            primary = error;
            throw error;
        } finally {
            if (exported.file().isPresent()) {
                try {
                    final var stopped = exported.file()
                            .orElseThrow()
                            .stop()
                            .toCompletableFuture()
                            .get(60, java.util.concurrent.TimeUnit.SECONDS);
                    result.setProperty("export.stopStatus", stopped.status().name());
                    if (stopped.status() != dev.turboism.sdk.cubism.psd.PsdFileOperationResult.Status.STOPPED)
                        throw new IllegalStateException("Issued PSD edit handle did not stop cleanly");
                } catch (Exception | Error cleanup) {
                    if (primary == null) throw cleanup;
                    primary.addSuppressed(cleanup);
                }
            }
        }
        result.setProperty(
                "assertion",
                saveOnly
                        ? "native save returned with runtime-issued edit handle and baseline; handle stopped; PSD contents not independently read or parsed"
                        : "runtime readable-export observation and issued edit handle stopped; no independent content, pixel or structural admission");
    }

    static void validateSavedExportObservation(final dev.turboism.sdk.cubism.psd.PsdExportResult exported) {
        if (exported.status() != dev.turboism.sdk.cubism.psd.PsdExportResult.Status.EXPORTED
                || exported.file().isEmpty()
                || exported.initialRevision().isEmpty()
                || !"PSD_NATIVE_EXPORT;status=SAVED_UNVERIFIED;integrity=UNAVAILABLE;readable=true;structure=false"
                        .equals(exported.diagnostic())) {
            throw new IllegalStateException(
                    "Native save-only observation with issued handle and baseline was not obtained");
        }
    }

    static String expectedVersion(final String code) {
        if (!java.util.Set.of(
                        "5000", "5001", "5002", "5003", "5004", "5005", "5006", "5100", "5101", "5102", "5103", "5200",
                        "5201", "5202", "5203", "5300", "5301", "5302", "5303", "5304")
                .contains(code)) {
            throw new IllegalArgumentException("Unreviewed exact texture-relation host version");
        }
        return code.substring(0, 1) + "." + code.substring(1, 2) + "." + code.substring(2);
    }

    static void validateExportObservation(final dev.turboism.sdk.cubism.psd.PsdExportResult exported) {
        if (exported.status() != dev.turboism.sdk.cubism.psd.PsdExportResult.Status.EXPORTED
                || exported.file().isEmpty()
                || exported.initialRevision().isEmpty()
                || !exported.diagnostic()
                        .matches(
                                "PSD_NATIVE_EXPORT;status=READABLE_UNVERIFIED;integrity=(MATCHED_UNVERIFIED|MISMATCH|UNAVAILABLE);readable=true;structure=(true|false)")) {
            throw new IllegalStateException(
                    "Native readable export without a runtime-issued edit handle was not obtained");
        }
    }

    static void validate(final TextureRelationsSnapshot snapshot) {
        if (snapshot == null
                || !snapshot.isAvailable()
                || snapshot.binding().isBlank()
                || snapshot.rawImages().isEmpty()
                || snapshot.modelImages().isEmpty()
                || snapshot.artMeshInputs().isEmpty()) {
            throw new IllegalStateException("Relation projection unavailable or empty");
        }
        final var rawIds = new HashSet<>();
        snapshot.rawImages().forEach(raw -> {
            if (!rawIds.add(raw.id())) throw new IllegalStateException("Duplicate raw identity");
        });
        final var modelIds = new HashSet<>();
        snapshot.modelImages().forEach(image -> {
            if (!modelIds.add(image.id())) throw new IllegalStateException("Duplicate model-image identity");
            if (image.currentRawImageId().isPresent()
                    && !rawIds.contains(image.currentRawImageId().get()))
                throw new IllegalStateException("Current raw identity missing from raw graph");
        });
        int resolvedModelInputs = 0;
        final var meshIds = new HashSet<>();
        for (final var mesh : snapshot.artMeshInputs()) {
            if (!meshIds.add(mesh.id())) throw new IllegalStateException("Duplicate ArtMesh identity");
            for (final var input : mesh.inputs()) {
                if (input.kind() == TextureInputBinding.Kind.MODEL_IMAGE && input.isResolved()) {
                    if (!modelIds.contains(input.modelImageId().orElseThrow()))
                        throw new IllegalStateException("Resolved input missing from model-image graph");
                    resolvedModelInputs++;
                }
            }
        }
        if (resolvedModelInputs == 0) throw new IllegalStateException("No resolved model-image inputs");
    }
}
