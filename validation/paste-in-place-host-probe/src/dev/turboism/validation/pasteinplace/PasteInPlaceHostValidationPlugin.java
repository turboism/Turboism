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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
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
        if (newIds.isEmpty()) {
            fail("paste-created-no-objects");
            return;
        }
        final String firstCopy = newIds.iterator().next();
        final Palette.Node copy = after.nodes.get(firstCopy);
        if (copy == null || copy.kind != first.kind) {
            fail("pasted-object-kind-mismatch");
            return;
        }
        final Palette.Node source = after.nodes.get(first.id);
        final String parentId = source.parent;
        final List<String> siblings = after.children.get(parentId);
        final int sourceIndex = siblings.indexOf(source.id);
        if (sourceIndex < 0) {
            fail("source-parent-missing");
            return;
        }
        context.modelObjects()
                .reparent(
                        new ModelObjectReference(toModelKind(copy.kind), copy.id),
                        new ModelObjectReference(toModelKind(after.nodes.get(parentId).kind), parentId),
                        sourceIndex);

        final Palette moved = readPalette(documentId);
        final Palette.Node movedCopy = moved.nodes.get(firstCopy);
        final List<String> movedSiblings = moved.children.get(parentId);
        if (movedCopy == null || !movedCopy.parent.equals(parentId)) {
            fail("copy-did-not-return-to-source-parent");
            return;
        }
        final int copyIndex = movedSiblings.indexOf(firstCopy);
        final int movedSourceIndex = movedSiblings.indexOf(first.id);
        if (copyIndex != movedSourceIndex - 1) {
            fail("copy-index=" + copyIndex + " source-index=" + movedSourceIndex);
            return;
        }
        logger.info(RESULT_TAG + " status=PASS newObjects=" + newIds.size() + " parent=" + parentId
                + " copyIndex=" + copyIndex + " sourceIndex=" + movedSourceIndex);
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
