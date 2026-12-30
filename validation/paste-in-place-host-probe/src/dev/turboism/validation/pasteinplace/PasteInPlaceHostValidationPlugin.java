package dev.turboism.validation.pasteinplace;

import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.event.EditorClipboardLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.validation.SessionGate;
import dev.turboism.validation.shared.verdict.ProbeAssertions;
import dev.turboism.validation.shared.verdict.ProbeTerminal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Exact-host validation probe for {@code paste-in-place}.
 *
 * <p>Exercises the SDK contracts used by {@code paste-in-place}: typed
 * {@link EditorClipboardLifecycleEvent} observation ({@code Before}/{@code On}/{@code After}),
 * ordered {@code GetPartStructure} palette reads through {@link EditSession}, native {@code COPY}
 * and {@code PASTE} commands, and {@code ModelObjectService.reparent}. Publishes a shared verdict
 * report via {@link ProbeAssertions#appendPublication}.</p>
 */
public final class PasteInPlaceHostValidationPlugin implements TurboismPlugin {

    private static final String FLAG_TIMEOUT_MARKER = "PASTE_IN_PLACE_PROBE_FLAG_TIMEOUT";
    private static final String SESSION_ENDED_MARKER = "PASTE_IN_PLACE_PROBE_SESSION_ENDED_WITHOUT_TURN";
    private static final long READY_TIMEOUT_MILLIS = 180_000L;

    private PluginContext context;
    private PluginLogger logger;
    private Path stateDir;
    private final ProbeAssertions assertions = new ProbeAssertions();

    @Override
    public void init(final PluginContext context) {
        this.context = context;
        this.logger = context.logger();
        this.stateDir = context.paths().stateDir();
        final Thread exerciser = new Thread(this::awaitTrigger, "paste-in-place-host-exerciser");
        exerciser.setDaemon(true);
        exerciser.start();
        logger.info("PASTE_IN_PLACE_PROBE_READY stateDir=" + stateDir);
    }

    @Override
    public void enable() {
        logger.info("PASTE_IN_PLACE_PROBE_ENABLED");
    }

    private void awaitTrigger() {
        SessionGate.trigger(stateDir)
                .timeoutMarker(FLAG_TIMEOUT_MARKER)
                .sessionEndedMarker(SESSION_ENDED_MARKER)
                .sessionAware()
                .log(logger::info)
                .warn(logger::warn)
                .onTrigger(this::runMatrix)
                .await();
    }

    private void runMatrix() {
        final StringBuilder report = new StringBuilder();
        report.append("probe=paste-in-place-host-probe\n");
        try {
            if (!awaitActiveDocument()) {
                assertions.record("host.activeDocument", "present", "missing", ProbeTerminal.BLOCKED);
            } else {
                exercise(report);
            }
        } catch (final Throwable failure) {
            assertions.record(
                    "matrix.unexpectedFailure",
                    "no exception",
                    failure.getClass().getSimpleName() + ": " + failure.getMessage(),
                    ProbeTerminal.FAIL);
        } finally {
            publish(report);
        }
    }

    private boolean awaitActiveDocument() {
        final long deadline = System.currentTimeMillis() + READY_TIMEOUT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            try {
                if (context.cubism().activeModel().isPresent()
                        && context.cubism().activeDocument().isPresent()) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                // Host not ready yet.
            }
            sleep(1000L);
        }
        return false;
    }

    private void exercise(final StringBuilder report) throws Exception {
        final String documentId =
                context.cubism().activeDocument().orElseThrow().documentId();
        report.append("documentId=").append(documentId).append('\n');

        final List<EditorClipboardLifecycleEvent> clipboardEvents = new CopyOnWriteArrayList<>();
        try (Registration clipboardSub =
                context.eventBus().subscribe(EditorClipboardLifecycleEvent.class, clipboardEvents::add)) {
            final Palette before = readPalette(documentId);
            final List<Palette.Node> meshes = before.nodes.values().stream()
                    .filter(node -> node.kind == EditObjectKind.ART_MESH)
                    .toList();
            if (meshes.size() < 2) {
                assertions.record("fixture.artMeshes", ">=2", meshes.size(), ProbeTerminal.BLOCKED);
                return;
            }
            assertions.record("fixture.artMeshes", ">=2", meshes.size(), ProbeTerminal.PASS);

            final Palette.Node first = meshes.get(0);
            final Palette.Node second = meshes.get(1);
            context.cubism()
                    .model()
                    .active()
                    .drawables()
                    .select(List.of(new ArtMeshId(first.id), new ArtMeshId(second.id)));

            final EditorCommandService commands = context.services().require(EditorCommandService.class);
            final boolean copied = commands.execute(EditorCommand.COPY).executed();
            assertions.record("command.copy", true, copied, copied ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
            final boolean pasted = commands.execute(EditorCommand.PASTE).executed();
            assertions.record("command.paste", true, pasted, pasted ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

            final boolean sawCopyAfter = clipboardEvents.stream()
                    .anyMatch(e -> e instanceof EditorClipboardLifecycleEvent.After after
                            && after.operation() == EditorClipboardLifecycleEvent.Operation.COPY
                            && after.succeeded());
            final boolean sawPasteAfter = clipboardEvents.stream()
                    .anyMatch(e -> e instanceof EditorClipboardLifecycleEvent.After after
                            && after.operation() == EditorClipboardLifecycleEvent.Operation.PASTE
                            && after.succeeded());
            assertions.record(
                    "clipboard.lifecycle.copy",
                    true,
                    sawCopyAfter,
                    sawCopyAfter ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
            assertions.record(
                    "clipboard.lifecycle.paste",
                    true,
                    sawPasteAfter,
                    sawPasteAfter ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

            if (!copied || !pasted) {
                return;
            }

            final Palette after = readPalette(documentId);
            final Set<String> newIds = new LinkedHashSet<>(after.nodes.keySet());
            newIds.removeAll(before.nodes.keySet());
            assertions.record(
                    "paste.createdCount",
                    ">=2",
                    newIds.size(),
                    newIds.size() >= 2 ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
            if (newIds.size() < 2) {
                return;
            }

            final List<String> copyIds = new ArrayList<>(newIds);
            final List<Palette.Node> sources = List.of(first, second);
            for (int index = 0; index < sources.size(); index++) {
                final Palette.Node sourceNode = sources.get(index);
                final String copyId = copyIds.get(index);
                final Palette.Node copy = after.nodes.get(copyId);
                if (copy == null || copy.kind != sourceNode.kind) {
                    assertions.record(
                            "reparent.kind." + index,
                            sourceNode.kind,
                            copy == null ? "null" : copy.kind,
                            ProbeTerminal.FAIL);
                    return;
                }
                final Palette current = readPalette(documentId);
                final Palette.Node liveSource = current.nodes.get(sourceNode.id);
                final String parentId = liveSource.parent;
                final List<String> siblings = current.children.get(parentId);
                final int sourceIndex = siblings.indexOf(liveSource.id);
                if (sourceIndex < 0) {
                    assertions.record("reparent.sourceIndex." + index, ">=0", sourceIndex, ProbeTerminal.FAIL);
                    return;
                }
                context.modelObjects()
                        .reparent(
                                new ModelObjectReference(toModelKind(copy.kind), copy.id),
                                new ModelObjectReference(toModelKind(current.nodes.get(parentId).kind), parentId),
                                sourceIndex);
            }

            final Palette moved = readPalette(documentId);
            for (int index = 0; index < sources.size(); index++) {
                final Palette.Node sourceNode = sources.get(index);
                final Palette.Node movedCopy = moved.nodes.get(copyIds.get(index));
                final boolean matched = movedCopy != null && sourceNode.parent.equals(movedCopy.parent);
                assertions.record(
                        "reparent.parent." + index,
                        sourceNode.parent,
                        movedCopy == null ? "null" : movedCopy.parent,
                        matched ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
            }
        }
    }

    private void publish(final StringBuilder report) {
        assertions.appendPublication(report, ProbeAssertions.Records.NAMED, "status");
        final ProbeTerminal terminal = assertions.terminal();
        try {
            Files.createDirectories(stateDir);
            Files.writeString(stateDir.resolve("result.properties"), report.toString(), StandardCharsets.UTF_8);
        } catch (final Exception failure) {
            logger.warn("PASTE_IN_PLACE_PROBE_WRITE_FAILED " + failure.getMessage());
        }
        logger.info("PASTE_IN_PLACE_PROBE_TERMINAL status=" + terminal.name() + " " + assertions.counts());
        if (SessionGate.enabled()) {
            SessionGate.complete(stateDir, terminal.name());
        }
    }

    private Palette readPalette(final String documentId) {
        final CubismModel model = context.cubism().model().active();
        final Map<String, Palette.Node> nodes = new LinkedHashMap<>();
        final Map<String, List<String>> children = new LinkedHashMap<>();
        final String rootId = "__root__";
        nodes.put(rootId, new Palette.Node(rootId, EditObjectKind.PART, ""));
        children.put(rootId, new ArrayList<>());
        for (final Part part : model.parts().all()) {
            final String id = part.id().value();
            final String parent = part.parentId().map(PartId::value).orElse(rootId);
            nodes.put(id, new Palette.Node(id, EditObjectKind.PART, parent));
            children.computeIfAbsent(id, k -> new ArrayList<>());
            children.computeIfAbsent(parent, k -> new ArrayList<>()).add(id);
        }
        for (final Deformer deformer : model.warpDeformers().all()) {
            final String id = deformer.id().value();
            final String parent = deformer.parentPartId().map(PartId::value).orElse(rootId);
            nodes.put(id, new Palette.Node(id, EditObjectKind.WARP_DEFORMER, parent));
            children.computeIfAbsent(id, k -> new ArrayList<>());
            children.computeIfAbsent(parent, k -> new ArrayList<>()).add(id);
        }
        for (final Deformer deformer : model.rotationDeformers().all()) {
            final String id = deformer.id().value();
            final String parent = deformer.parentPartId().map(PartId::value).orElse(rootId);
            nodes.put(id, new Palette.Node(id, EditObjectKind.ROTATION_DEFORMER, parent));
            children.computeIfAbsent(id, k -> new ArrayList<>());
            children.computeIfAbsent(parent, k -> new ArrayList<>()).add(id);
        }
        for (final Drawable drawable : model.drawables().all()) {
            final String id = drawable.id().value();
            final String parent = drawable.parentPartId().map(PartId::value).orElse(rootId);
            nodes.put(id, new Palette.Node(id, EditObjectKind.ART_MESH, parent));
            children.computeIfAbsent(id, k -> new ArrayList<>());
            children.computeIfAbsent(parent, k -> new ArrayList<>()).add(id);
        }
        return new Palette(nodes, children);
    }

    private static ModelObjectKind toModelKind(final EditObjectKind kind) {
        return switch (kind) {
            case PART -> ModelObjectKind.PART;
            case WARP_DEFORMER -> ModelObjectKind.WARP_DEFORMER;
            case ROTATION_DEFORMER -> ModelObjectKind.ROTATION_DEFORMER;
            case ART_MESH -> ModelObjectKind.ART_MESH;
            default -> throw new IllegalArgumentException("Unsupported edit object kind: " + kind);
        };
    }

    private static void sleep(final long millis) {
        try {
            Thread.sleep(millis);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private record Palette(Map<String, Node> nodes, Map<String, List<String>> children) {
        private record Node(String id, EditObjectKind kind, String parent) {}
    }
}
