package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class NativeHistoryDecoderRegistryTest {

    @Test
    void exactGroupRoutingBoundsRepeatedReferencesAndKeepsUnknownChildrenLabelOnly() {
        final GroupEntry group = new GroupEntry("Group");
        group.children.add(new BaseEntry("Unknown child"));
        group.children.add(group);

        final NativeHistoryDecodeResult result =
                new NativeHistoryDecoderRegistry().decode(resolver(groupSelectors()), group, group.presentationName());

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, result.detail().orElseThrow().detailLevel());
        assertEquals(
                2,
                result.detail().orElseThrow().group().orElseThrow().children().size());
        assertTrue(result.detail().orElseThrow().group().orElseThrow().truncated());
        assertEquals(
                HistoryAction.DetailLevel.LABEL_ONLY,
                result.detail()
                        .orElseThrow()
                        .group()
                        .orElseThrow()
                        .children()
                        .get(0)
                        .detailLevel());
    }

    @Test
    void propertyDecoderNeverCallsUnknownValueToStringAndReportsMissingPostState() {
        final PropertyEntry property = new PropertyEntry("opacity", new Object(), new ExplosiveValue(), null);

        final NativeHistoryDecodeResult result =
                new NativeHistoryDecoderRegistry().decode(resolver(propertySelectors()), property, "Set opacity");

        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, result.outcome());
        assertEquals("history.semantic-operation-unmapped", result.diagnosticId());
        assertTrue(result.detail().isEmpty());
    }

    @Test
    void propertyDecoderProjectsExactArtMeshBooleanAndOpacityChanges() {
        final ArrayList<StaticSelector> selectors = new ArrayList<>(propertySelectors());
        selectors.addAll(keyFormGridSelectors());
        final ArtMeshSourceDouble mesh = new ArtMeshSourceDouble(new HostId("ArtMesh1"), "Face");

        final PropertyEntry visibleEntry = new PropertyEntry("visible", mesh, true, false);
        final NativeHistoryDecodeResult visibleResult =
                new NativeHistoryDecoderRegistry().decode(resolver(selectors), visibleEntry, "Toggle visible");

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, visibleResult.outcome());
        final var visibleDetail = visibleResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, visibleDetail.detailLevel());
        assertEquals("ART_MESH", visibleDetail.targets().get(0).type());
        assertEquals(Optional.of("ArtMesh1"), visibleDetail.targets().get(0).id());
        assertEquals(Optional.of("visible"), visibleDetail.changes().get(0).property());
        assertEquals(Optional.of("true"), visibleDetail.changes().get(0).before());
        assertEquals(Optional.of("false"), visibleDetail.changes().get(0).after());

        final PropertyEntry missingPost = new PropertyEntry("opacity", mesh, 1.0f, null);
        final NativeHistoryDecodeResult missingPostResult =
                new NativeHistoryDecoderRegistry().decode(resolver(selectors), missingPost, "Set opacity");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, missingPostResult.outcome());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                missingPostResult.detail().orElseThrow().detailLevel());
        assertEquals(
                Optional.of("history.after-value-unavailable"),
                missingPostResult.detail().orElseThrow().degradationCode());
    }

    @Test
    void propertyDecoderProjectsParameterGroupLabelColor() {
        final ArrayList<StaticSelector> selectors = new ArrayList<>(propertySelectors());
        selectors.add(StaticSelector.classSelector(
                "object-context-menu.parameter-group.class", internal(ParameterGroupDouble.class)));
        selectors.add(method(
                "object-context-menu.parameter-group-id", ParameterGroupDouble.class, "id", "()Ljava/lang/String;"));

        final PropertyEntry entry = new PropertyEntry(
                "labelColor",
                new ParameterGroupDouble("ParamGroup1"),
                new java.awt.Color(0x11, 0x22, 0x33),
                new java.awt.Color(0xAA, 0xBB, 0xCC));
        final NativeHistoryDecodeResult result =
                new NativeHistoryDecoderRegistry().decode(resolver(selectors), entry, "Label color");

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final var detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("PARAMETER_GROUP", detail.targets().get(0).type());
        assertEquals(Optional.of("ParamGroup1"), detail.targets().get(0).id());
        assertEquals(Optional.of("labelColor"), detail.changes().get(0).property());
        assertEquals(Optional.of("#112233"), detail.changes().get(0).before());
        assertEquals(Optional.of("#aabbcc"), detail.changes().get(0).after());
    }

    @Test
    void approvedAddRemoveSubtypeProjectsVerifiedDirectionAndStableTargetId() {
        final AddParameterEntry entry =
                new AddParameterEntry(new Object(), 3, true, new Parameter(new HostId("ParamAngleX")));

        final NativeHistoryDecodeResult result =
                new NativeHistoryDecoderRegistry().decode(resolver(addRemoveSelectors()), entry, "Add parameter");

        assertEquals(
                HistoryAction.DetailLevel.FULL, result.detail().orElseThrow().detailLevel());
        assertEquals(
                "ParamAngleX",
                result.detail().orElseThrow().targets().get(0).id().orElseThrow());
        assertEquals(
                HistoryChange.Operation.ADD,
                result.detail().orElseThrow().changes().get(0).operation());
        assertTrue(result.detail().orElseThrow().changes().get(0).property().isEmpty());
        assertTrue(result.detail().orElseThrow().changes().get(0).after().isEmpty());
        assertEquals(
                HistoryEditContext.Kind.OBJECT,
                result.detail().orElseThrow().changes().get(0).context().kind());
    }

    @Test
    void unsupportedExactClassDoesNotReceiveAHeuristicDecoder() {
        final NativeHistoryDecodeResult result = new NativeHistoryDecoderRegistry()
                .decode(
                        resolver(List.of(StaticSelector.classSelector("test.unknown", internal(BaseEntry.class)))),
                        new BaseEntry("Unknown"),
                        "Unknown");

        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, result.outcome());
        assertEquals("history.detail.class-unsupported", result.diagnosticId());
        assertTrue(result.detail().isEmpty());
    }

    @Test
    void selectionOnlyGroupDecodesAsStructuredDocumentSelection() {
        final GroupEntry group = new GroupEntry("Drag select", List.of("a"), List.of("a", "b"));
        group.children.add(new SelectionEntry());
        final ArrayList<StaticSelector> selectors = new ArrayList<>(groupSelectors());
        selectors.addAll(selectionSelectors());

        final NativeHistoryDecodeResult result =
                new NativeHistoryDecoderRegistry().decode(resolver(selectors), group, group.presentationName());

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final var detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("DOCUMENT", detail.targets().get(0).type());
        assertEquals("selection", detail.changes().get(0).property().orElseThrow());
        assertEquals("1", detail.changes().get(0).before().orElseThrow());
        assertEquals("2", detail.changes().get(0).after().orElseThrow());
    }

    @Test
    void keyformGridUndoDecodesStructuredTargetAndKeyformCount() {
        final ArtMeshSourceDouble mesh = new ArtMeshSourceDouble(new HostId("ArtMesh1"), "Face");
        final KeyFormGridEntry entry = new KeyFormGridEntry(mesh, List.of("k1"), List.of("k1", "k2", "k3"));

        final NativeHistoryDecodeResult result =
                new NativeHistoryDecoderRegistry().decode(resolver(keyFormGridSelectors()), entry, "Edit keyforms");

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final var detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("ART_MESH", detail.targets().get(0).type());
        assertEquals("Face", detail.targets().get(0).displayName().orElseThrow());
        assertEquals("keyforms", detail.changes().get(0).property().orElseThrow());
        assertEquals("1", detail.changes().get(0).before().orElseThrow());
        assertEquals("3", detail.changes().get(0).after().orElseThrow());
    }

    private static VerifiedMemberResolver resolver(final List<StaticSelector> selectors) {
        final ArrayList<StaticSelector> all = new ArrayList<>(selectors);
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                all,
                NativeHistoryDecoderRegistryTest.class.getClassLoader());
    }

    private static List<StaticSelector> groupSelectors() {
        return List.of(
                StaticSelector.classSelector("cubism.editor-history.semantic.group.class", internal(GroupEntry.class)),
                method("cubism.editor-history.semantic.group.edits", GroupEntry.class, "edits", "()Ljava/util/List;"),
                method("cubism.editor-history.semantic.group.count", GroupEntry.class, "count", "()I"),
                method(
                        "cubism.editor-history.entry.presentation-name",
                        BaseEntry.class,
                        "presentationName",
                        "()Ljava/lang/String;"));
    }

    private static List<StaticSelector> selectionSelectors() {
        return List.of(
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.selection.class", internal(SelectionEntry.class)),
                method(
                        "cubism.editor-history.semantic.entry.pre-selection",
                        BaseEntry.class,
                        "preSelection",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-history.semantic.entry.post-selection",
                        BaseEntry.class,
                        "postSelection",
                        "()Ljava/util/List;"));
    }

    private static List<StaticSelector> keyFormGridSelectors() {
        return List.of(
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.keyform-grid-undo.class", internal(KeyFormGridEntry.class)),
                method(
                        "cubism.editor-history.semantic.keyform-grid-undo.target",
                        KeyFormGridEntry.class,
                        "target",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.keyform-grid-undo.before",
                        KeyFormGridEntry.class,
                        "before",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-history.semantic.keyform-grid-undo.after",
                        KeyFormGridEntry.class,
                        "after",
                        "()Ljava/util/List;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.art-mesh-source.class", internal(ArtMeshSourceDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.art-path-source.class", internal(ArtPathSourceDouble.class)),
                StaticSelector.classSelector("cubism.editor-model.warp-source.class", internal(HostId.class)),
                StaticSelector.classSelector("cubism.editor-model.rotation-source.class", internal(HostId.class)),
                StaticSelector.classSelector("cubism.editor-model.part-source.class", internal(HostId.class)),
                StaticSelector.classSelector("cubism.editor-model.glue-source.class", internal(HostId.class)),
                method("cubism.editor-model.part-source.id", HostId.class, "value", "()Ljava/lang/String;"),
                method("cubism.editor-model.part-id.value", HostId.class, "value", "()Ljava/lang/String;"),
                method(
                        "cubism.editor-model.parameter-controllable-source.id",
                        ArtMeshSourceDouble.class,
                        "id",
                        desc(HostId.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.local-name",
                        ArtMeshSourceDouble.class,
                        "localName",
                        "()Ljava/lang/String;"),
                method("cubism.editor-model.id.value", HostId.class, "value", "()Ljava/lang/String;"));
    }

    private static List<StaticSelector> propertySelectors() {
        return List.of(
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.property.class", internal(PropertyEntry.class)),
                method(
                        "cubism.editor-history.semantic.property.name",
                        PropertyEntry.class,
                        "name",
                        "()Ljava/lang/String;"),
                method(
                        "cubism.editor-history.semantic.property.object",
                        PropertyEntry.class,
                        "object",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.property.previous",
                        PropertyEntry.class,
                        "previous",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.property.post",
                        PropertyEntry.class,
                        "post",
                        "()Ljava/lang/Object;"));
    }

    private static List<StaticSelector> addRemoveSelectors() {
        return List.of(
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.add-remove.class", internal(AddParameterEntry.class)),
                method(
                        "cubism.editor-history.semantic.add-remove.owner",
                        AddParameterEntry.class,
                        "owner",
                        "()Ljava/lang/Object;"),
                method("cubism.editor-history.semantic.add-remove.index", AddParameterEntry.class, "index", "()I"),
                method("cubism.editor-history.semantic.add-remove.is-add", AddParameterEntry.class, "isAdd", "()Z"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.add-remove.parameter.class", internal(AddParameterEntry.class)),
                method(
                        "cubism.editor-history.semantic.add-remove.parameter.item",
                        AddParameterEntry.class,
                        "item",
                        desc(Parameter.class)),
                method("cubism.editor-model.parameter-source.id", Parameter.class, "id", desc(HostId.class)),
                method("cubism.editor-model.id.value", HostId.class, "value", "()Ljava/lang/String;"));
    }

    public static class ParameterGroupDouble {
        private final String id;

        ParameterGroupDouble(final String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }
    }

    public static class BaseEntry {
        private final String label;
        private final List<String> preSelection;
        private final List<String> postSelection;

        BaseEntry(final String label) {
            this(label, List.of(), List.of());
        }

        BaseEntry(final String label, final List<String> preSelection, final List<String> postSelection) {
            this.label = label;
            this.preSelection = preSelection;
            this.postSelection = postSelection;
        }

        public String presentationName() {
            return label;
        }

        public List<String> preSelection() {
            return preSelection;
        }

        public List<String> postSelection() {
            return postSelection;
        }
    }

    public static final class SelectionEntry extends BaseEntry {
        SelectionEntry() {
            super("EmptyUndo");
        }
    }

    public static final class GroupEntry extends BaseEntry {
        private final List<BaseEntry> children = new ArrayList<>();

        GroupEntry(final String label) {
            super(label);
        }

        GroupEntry(final String label, final List<String> preSelection, final List<String> postSelection) {
            super(label, preSelection, postSelection);
        }

        public List<BaseEntry> edits() {
            return children;
        }

        public int count() {
            return children.size();
        }
    }

    public static final class ArtMeshSourceDouble {
        private final HostId id;
        private final String localName;

        ArtMeshSourceDouble(final HostId id, final String localName) {
            this.id = id;
            this.localName = localName;
        }

        public HostId id() {
            return id;
        }

        public String localName() {
            return localName;
        }
    }

    public static final class ArtPathSourceDouble {
        private final HostId id;
        private final String localName;

        ArtPathSourceDouble(final HostId id, final String localName) {
            this.id = id;
            this.localName = localName;
        }

        public HostId id() {
            return id;
        }

        public String localName() {
            return localName;
        }
    }

    public static final class KeyFormGridEntry {
        private final Object target;
        private final List<String> before;
        private final List<String> after;

        KeyFormGridEntry(final Object target, final List<String> before, final List<String> after) {
            this.target = target;
            this.before = before;
            this.after = after;
        }

        public Object target() {
            return target;
        }

        public List<String> before() {
            return before;
        }

        public List<String> after() {
            return after;
        }
    }

    public static final class PropertyEntry {
        private final String name;
        private final Object object;
        private final Object previous;
        private final Object post;

        PropertyEntry(final String name, final Object object, final Object previous, final Object post) {
            this.name = name;
            this.object = object;
            this.previous = previous;
            this.post = post;
        }

        public String name() {
            return name;
        }

        public Object object() {
            return object;
        }

        public Object previous() {
            return previous;
        }

        public Object post() {
            return post;
        }
    }

    public static final class AddParameterEntry {
        private final Object owner;
        private final int index;
        private final boolean add;
        private final Parameter item;

        AddParameterEntry(final Object owner, final int index, final boolean add, final Parameter item) {
            this.owner = owner;
            this.index = index;
            this.add = add;
            this.item = item;
        }

        public Object owner() {
            return owner;
        }

        public int index() {
            return index;
        }

        public boolean isAdd() {
            return add;
        }

        public Parameter item() {
            return item;
        }
    }

    public record Parameter(HostId id) {}

    public record HostId(String value) {}

    private static final class ExplosiveValue {
        @Override
        public String toString() {
            throw new AssertionError("unknown native value toString must not be called");
        }
    }
}
