package dev.turboism.validation.pasteinplace;

import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.edit.EditObjectNode;
import dev.turboism.sdk.cubism.edit.EditSession;
import dev.turboism.sdk.cubism.edit.EditSessionOptions;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DocumentId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ContextMenuContribution;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.Location;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ObjectKind;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Task-local exact-host exerciser for the three steps Paste in Place depends on: the ordered
 * {@code GetPartStructure} palette read through an edit session, the native Copy/Paste commands,
 * and one model-object reparent back under the source parent.
 *
 * <p>It writes one marker line to the Turboism log and leaves the fixture mutated; the runner
 * discards its CoW prefix copy. It never imports or reflects {@code com.live2d.*} types.
 */
public final class PasteInPlaceHostValidationPlugin implements TurboismPlugin {

    private static final String RESULT_TAG = "PASTE_IN_PLACE_PROBE";
    private static final long READY_TIMEOUT_MILLIS = 180_000L;
    private static final Set<ObjectKind> MENU_KINDS =
            EnumSet.of(ObjectKind.PART, ObjectKind.WARP_DEFORMER, ObjectKind.ROTATION_DEFORMER, ObjectKind.ART_MESH);

    private PluginContext context;
    private PluginLogger logger;

    @Override
    public void init(final PluginContext context) {
        this.context = context;
        this.logger = context.logger();
        final Thread exerciser = new Thread(this::runWhenHostReady, "paste-in-place-host-exerciser");
        exerciser.setDaemon(true);
        exerciser.start();
    }

    @Override
    public void enable() {
        for (final Location location : List.of(Location.PART_TAB, Location.DEFORMER_TAB, Location.WORKSPACE_OBJECT)) {
            final EnumSet<ObjectKind> supported = EnumSet.copyOf(MENU_KINDS);
            supported.retainAll(location.supportedKinds());
            new ContextMenuContribution(
                    "paste-in-place-probe." + location.name().toLowerCase(Locale.ROOT),
                    "paste-in-place-probe.action",
                    "Paste in Place Probe",
                    null,
                    location,
                    Set.copyOf(supported),
                    60,
                    selection -> !selection.items().isEmpty());
        }
        logger.info("PASTE_IN_PLACE_PROBE_ENABLED");
    }

    private void runWhenHostReady() {
        final long deadline = System.currentTimeMillis() + READY_TIMEOUT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            try {
                if (context.cubism().activeModel().isPresent()
                        && context.cubism().activeDocument().isPresent()) {
                    break;
                }
            } catch (RuntimeException ignored) {
                // Host not ready yet.
            }
            sleep(1000L);
        }
        if (context.cubism().activeModel().isEmpty()) {
            fail("no-active-model");
            return;
        }
        logger.info(RESULT_TAG + "_READY modelId="
                + context.cubism().activeModel().orElseThrow().modelId());
        try {
            exercise();
        } catch (final Throwable failure) {
            fail(failure.getClass().getSimpleName() + ":" + String.valueOf(failure.getMessage()));
        }
    }

    private void exercise() throws Exception {
        final String documentId = context.cubism().activeDocument().orElseThrow().documentId();
        final Palette before = readPalette(documentId);
        final List<Palette.Node> meshes = before.nodes.values().stream()
                .filter(node -> node.kind == EditObjectKind.ART_MESH)
                .toList();
        if (meshes.size() < 2) {
            fail("fixture-has-fewer-than-two-artmeshes");
            return;
        }
        final Palette.Node first = meshes.get(0);
        final Palette.Node second = meshes.get(1);
        final ArtMeshId firstId = new ArtMeshId(first.id);
        final ArtMeshId secondId = new ArtMeshId(second.id);
        context.cubism().model().active().drawables().select(List.of(firstId, secondId));

        final EditorCommandService commands = context.services().require(EditorCommandService.class);
        if (!commands.execute(EditorCommand.COPY).executed()) {
            fail("copy-not-executed");
            return;
        }
        if (!commands.execute(EditorCommand.PASTE).executed()) {
            fail("paste-not-executed");
            return;
        }

        final Palette after = readPalette(documentId);
        final Set<String> newIds = new LinkedHashSet<>(after.nodes.keySet());
        newIds.removeAll(before.nodes.keySet());
        if (newIds.size() < 2) {
            fail("paste-created-fewer-than-two-objects:" + newIds.size());
            return;
        }
        final List<String> copyIds = new ArrayList<>(newIds);
        final List<Palette.Node> sources = List.of(first, second);
        for (int index = 0; index < sources.size(); index++) {
            final Palette.Node sourceNode = sources.get(index);
            final String copyId = copyIds.get(index);
            final Palette.Node copy = after.nodes.get(copyId);
            if (copy == null || copy.kind != sourceNode.kind) {
                fail("pasted-object-kind-mismatch:" + index);
                return;
            }
            final Palette current = readPalette(documentId);
            final Palette.Node liveSource = current.nodes.get(sourceNode.id);
            final String parentId = liveSource.parent;
            final List<String> siblings = current.children.get(parentId);
            final int sourceIndex = siblings.indexOf(liveSource.id);
            if (sourceIndex < 0) {
                fail("source-parent-missing:" + index);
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
            final String copyId = copyIds.get(index);
            final Palette.Node movedCopy = moved.nodes.get(copyId);
            final Palette.Node movedSource = moved.nodes.get(sourceNode.id);
            final String parentId = movedSource.parent;
            final List<String> movedSiblings = moved.children.get(parentId);
            if (movedCopy == null || !movedCopy.parent.equals(parentId)) {
                fail("copy-did-not-return-to-source-parent:" + index);
                return;
            }
            final int copyIndex = movedSiblings.indexOf(copyId);
            final int movedSourceIndex = movedSiblings.indexOf(sourceNode.id);
            if (copyIndex != movedSourceIndex - 1) {
                fail("copy-index=" + copyIndex + " source-index=" + movedSourceIndex + " item=" + index);
                return;
            }
        }
        logger.info(RESULT_TAG + " status=PASS newObjects=" + newIds.size() + " verifiedCopies=" + sources.size());
    }

    private Palette readPalette(final String documentId) throws Exception {
        final EditSession session = context.cubism()
                .edit()
                .open(context, new DocumentId(documentId), EditSessionOptions.silentDialog());
        try {
            return Palette.of(session.partObjects().partStructure());
        } finally {
            session.cancel();
        }
    }

    private static ModelObjectKind toModelKind(final EditObjectKind kind) {
        return switch (kind) {
            case PART -> ModelObjectKind.PART;
            case ART_MESH -> ModelObjectKind.ART_MESH;
            case WARP_DEFORMER -> ModelObjectKind.WARP_DEFORMER;
            case ROTATION_DEFORMER -> ModelObjectKind.ROTATION_DEFORMER;
            case ART_PATH, GLUE -> throw new IllegalArgumentException("unsupported kind: " + kind);
        };
    }

    private void fail(final String reason) {
        logger.warn(RESULT_TAG + " status=FAIL reason=" + reason);
    }

    private static void sleep(final long millis) {
        try {
            Thread.sleep(millis);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Minimal palette snapshot: ids, kinds, parents and ordered child lists. */
    private static final class Palette {
        private final Map<String, Node> nodes = new LinkedHashMap<>();
        private final Map<String, List<String>> children = new LinkedHashMap<>();

        private static Palette of(final EditObjectNode root) {
            final Palette palette = new Palette();
            palette.visit(root, "", 0);
            return palette;
        }

        private void visit(final EditObjectNode node, final String parent, final int index) {
            final String id = node.id().value();
            nodes.put(id, new Node(id, node.kind(), parent, index));
            final List<String> ids = new ArrayList<>(node.children().size());
            children.put(id, ids);
            for (int childIndex = 0; childIndex < node.children().size(); childIndex++) {
                final EditObjectNode child = node.children().get(childIndex);
                ids.add(child.id().value());
                visit(child, id, childIndex);
            }
        }

        private record Node(String id, EditObjectKind kind, String parent, int index) {}
    }
}
