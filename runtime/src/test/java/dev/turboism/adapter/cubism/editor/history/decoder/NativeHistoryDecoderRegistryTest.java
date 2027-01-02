package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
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
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(true)),
                visibleDetail.changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(false)),
                visibleDetail.changes().get(0).after());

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
        final ArrayList<StaticSelector> minimalSelectors = new ArrayList<>(propertySelectors());
        minimalSelectors.add(StaticSelector.classSelector(
                "object-context-menu.parameter-group.class", internal(ParameterGroupDouble.class)));
        minimalSelectors.add(method(
                "object-context-menu.parameter-group-id", ParameterGroupDouble.class, "id", "()Ljava/lang/String;"));

        final PropertyEntry entry = new PropertyEntry(
                "labelColor",
                new ParameterGroupDouble("ParamGroup1", "Face"),
                new java.awt.Color(0x11, 0x22, 0x33),
                new java.awt.Color(0xAA, 0xBB, 0xCC));
        final NativeHistoryDecodeResult minimalResult =
                new NativeHistoryDecoderRegistry().decode(resolver(minimalSelectors), entry, "Label color");

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, minimalResult.outcome());
        final var minimalDetail = minimalResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, minimalDetail.detailLevel());
        assertEquals("PARAMETER_GROUP", minimalDetail.targets().get(0).type());
        assertEquals(Optional.of("ParamGroup1"), minimalDetail.targets().get(0).id());
        assertEquals(Optional.empty(), minimalDetail.targets().get(0).displayName());
        assertEquals(Optional.of("labelColor"), minimalDetail.changes().get(0).property());
        assertEquals(Optional.of("#112233"), minimalDetail.changes().get(0).before());
        assertEquals(Optional.of("#aabbcc"), minimalDetail.changes().get(0).after());

        final ArrayList<StaticSelector> namedSelectors = new ArrayList<>(minimalSelectors);
        namedSelectors.add(method(
                "cubism.editor-model.parameter-group.name",
                ParameterGroupDouble.class,
                "name",
                "()Ljava/lang/String;"));
        final NativeHistoryDecodeResult namedResult =
                new NativeHistoryDecoderRegistry().decode(resolver(namedSelectors), entry, "Label color");

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, namedResult.outcome());
        final var namedDetail = namedResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, namedDetail.detailLevel());
        assertEquals("PARAMETER_GROUP", namedDetail.targets().get(0).type());
        assertEquals(Optional.of("ParamGroup1"), namedDetail.targets().get(0).id());
        assertEquals(Optional.of("Face"), namedDetail.targets().get(0).displayName());

        final PropertyEntry blankNameEntry = new PropertyEntry(
                "labelColor",
                new ParameterGroupDouble("ParamGroup1", "   "),
                new java.awt.Color(0x11, 0x22, 0x33),
                new java.awt.Color(0xAA, 0xBB, 0xCC));
        final NativeHistoryDecodeResult blankNameResult =
                new NativeHistoryDecoderRegistry().decode(resolver(namedSelectors), blankNameEntry, "Label color");

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, blankNameResult.outcome());
        final var blankNameDetail = blankNameResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, blankNameDetail.detailLevel());
        assertEquals("PARAMETER_GROUP", blankNameDetail.targets().get(0).type());
        assertEquals(
                Optional.of("ParamGroup1"), blankNameDetail.targets().get(0).id());
        assertEquals(Optional.empty(), blankNameDetail.targets().get(0).displayName());
    }

    @Test
    void addOrRemoveParameterGroupResolvesDisplayNameAndHandlesFallbacks() {
        final AddParameterGroupEntry namedEntry = new AddParameterGroupEntry(
                new Object(), 0, true, new ParameterGroupItem(new HostId("ParamGroup1"), "Face"));

        final NativeHistoryDecodeResult namedResult = new NativeHistoryDecoderRegistry()
                .decode(resolver(addRemoveParameterGroupSelectors(true)), namedEntry, "Add parameter group");

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, namedResult.outcome());
        final var namedDetail = namedResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, namedDetail.detailLevel());
        assertEquals("PARAMETER_GROUP", namedDetail.targets().get(0).type());
        assertEquals(Optional.of("ParamGroup1"), namedDetail.targets().get(0).id());
        assertEquals(Optional.of("Face"), namedDetail.targets().get(0).displayName());
        assertEquals(HistoryChange.Operation.ADD, namedDetail.changes().get(0).operation());

        final AddParameterGroupEntry blankNameEntry = new AddParameterGroupEntry(
                new Object(), 0, false, new ParameterGroupItem(new HostId("ParamGroup2"), "   "));
        final NativeHistoryDecodeResult blankNameResult = new NativeHistoryDecoderRegistry()
                .decode(resolver(addRemoveParameterGroupSelectors(true)), blankNameEntry, "Delete parameter group");

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, blankNameResult.outcome());
        final var blankNameDetail = blankNameResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, blankNameDetail.detailLevel());
        assertEquals("PARAMETER_GROUP", blankNameDetail.targets().get(0).type());
        assertEquals(
                Optional.of("ParamGroup2"), blankNameDetail.targets().get(0).id());
        assertEquals(Optional.empty(), blankNameDetail.targets().get(0).displayName());
        assertEquals(
                HistoryChange.Operation.REMOVE, blankNameDetail.changes().get(0).operation());

        final NativeHistoryDecodeResult missingAliasResult = new NativeHistoryDecoderRegistry()
                .decode(resolver(addRemoveParameterGroupSelectors(false)), namedEntry, "Add parameter group");

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, missingAliasResult.outcome());
        final var missingAliasDetail = missingAliasResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, missingAliasDetail.detailLevel());
        assertTrue(missingAliasDetail.targets().isEmpty());
        assertEquals(
                Optional.of(AddOrRemoveDecoder.POLYMORPHIC_FALLBACK_DIAGNOSTIC), missingAliasDetail.degradationCode());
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
        final KeyFormGridEntry entry = new KeyFormGridEntry(
                mesh,
                List.of("k1"),
                List.of("k1", "k2", "k3"),
                new GridDouble(List.of()),
                new GridDouble(List.of("b1")));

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
        assertEquals("keyformBindings", detail.changes().get(1).property().orElseThrow());
        assertEquals("0", detail.changes().get(1).before().orElseThrow());
        assertEquals("1", detail.changes().get(1).after().orElseThrow());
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
                method(
                        "cubism.editor-history.semantic.keyform-grid-undo.before-grid",
                        KeyFormGridEntry.class,
                        "beforeGrid",
                        desc(GridDouble.class)),
                method(
                        "cubism.editor-history.semantic.keyform-grid-undo.after-grid",
                        KeyFormGridEntry.class,
                        "afterGrid",
                        desc(GridDouble.class)),
                method(
                        "cubism.editor-model.parameter-controllable.keyforms",
                        ArtMeshSourceDouble.class,
                        "keyforms",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-model.parameter-controllable.keyform-grid",
                        ArtMeshSourceDouble.class,
                        "keyformGrid",
                        desc(GridDouble.class)),
                method("cubism.editor-model.keyform-grid.bindings", GridDouble.class, "bindings", "()Ljava/util/List;"),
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
                        "cubism.editor-history.semantic.property.property",
                        PropertyEntry.class,
                        "property",
                        "()Lkotlin/reflect/KMutableProperty1;"),
                method("cubism.editor-history.semantic.property.can-redo", PropertyEntry.class, "canRedo", "()Z"),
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

    private static List<StaticSelector> addRemoveParameterGroupSelectors(final boolean includeNameAlias) {
        final ArrayList<StaticSelector> selectors = new ArrayList<>(List.of(
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.add-remove.class", internal(AddParameterGroupEntry.class)),
                method(
                        "cubism.editor-history.semantic.add-remove.owner",
                        AddParameterGroupEntry.class,
                        "owner",
                        "()Ljava/lang/Object;"),
                method("cubism.editor-history.semantic.add-remove.index", AddParameterGroupEntry.class, "index", "()I"),
                method(
                        "cubism.editor-history.semantic.add-remove.is-add",
                        AddParameterGroupEntry.class,
                        "isAdd",
                        "()Z"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.add-remove.parameter-group.class",
                        internal(AddParameterGroupEntry.class)),
                method(
                        "cubism.editor-history.semantic.add-remove.parameter-group.item",
                        AddParameterGroupEntry.class,
                        "item",
                        desc(ParameterGroupItem.class)),
                method("cubism.editor-model.parameter-group.id", ParameterGroupItem.class, "id", desc(HostId.class)),
                method("cubism.editor-model.id.value", HostId.class, "value", "()Ljava/lang/String;")));
        if (includeNameAlias) {
            selectors.add(method(
                    "cubism.editor-model.parameter-group.name",
                    ParameterGroupItem.class,
                    "name",
                    "()Ljava/lang/String;"));
        }
        return selectors;
    }

    public static class ParameterGroupDouble {
        private final String id;
        private final String name;

        ParameterGroupDouble(final String id) {
            this(id, null);
        }

        ParameterGroupDouble(final String id, final String name) {
            this.id = id;
            this.name = name;
        }

        public String id() {
            return id;
        }

        public String name() {
            return name;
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
        private final List<Object> keyforms;
        private final GridDouble keyformGrid;

        ArtMeshSourceDouble(final HostId id, final String localName) {
            this(id, localName, List.of(), new GridDouble(List.of()));
        }

        ArtMeshSourceDouble(
                final HostId id, final String localName, final List<Object> keyforms, final GridDouble keyformGrid) {
            this.id = id;
            this.localName = localName;
            this.keyforms = keyforms;
            this.keyformGrid = keyformGrid;
        }

        public HostId id() {
            return id;
        }

        public String localName() {
            return localName;
        }

        public List<Object> keyforms() {
            return keyforms;
        }

        public GridDouble keyformGrid() {
            return keyformGrid;
        }
    }

    public record GridDouble(List<Object> bindings) {}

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
        private final GridDouble beforeGrid;
        private final GridDouble afterGrid;

        KeyFormGridEntry(
                final Object target,
                final List<String> before,
                final List<String> after,
                final GridDouble beforeGrid,
                final GridDouble afterGrid) {
            this.target = target;
            this.before = before;
            this.after = after;
            this.beforeGrid = beforeGrid;
            this.afterGrid = afterGrid;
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

        public GridDouble beforeGrid() {
            return beforeGrid;
        }

        public GridDouble afterGrid() {
            return afterGrid;
        }
    }

    public static final class PropertyEntry {
        private final String name;
        private final Object object;
        private final kotlin.reflect.KMutableProperty1<?, ?> property;
        private final Object previous;
        private final Object post;
        private final boolean canRedo;

        PropertyEntry(final String propertyName, final Object object, final Object previous, final Object post) {
            this("Setting", object, TestKotlinMutableProperty.nameOnly(propertyName), previous, post, true);
        }

        PropertyEntry(
                final String name,
                final Object object,
                final kotlin.reflect.KMutableProperty1<?, ?> property,
                final Object previous,
                final Object post,
                final boolean canRedo) {
            this.name = name;
            this.object = object;
            this.property = property;
            this.previous = previous;
            this.post = post;
            this.canRedo = canRedo;
        }

        public String name() {
            return name;
        }

        public Object object() {
            return object;
        }

        public kotlin.reflect.KMutableProperty1<?, ?> property() {
            return property;
        }

        public boolean canRedo() {
            return canRedo;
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

    public static final class AddParameterGroupEntry {
        private final Object owner;
        private final int index;
        private final boolean add;
        private final ParameterGroupItem item;

        AddParameterGroupEntry(final Object owner, final int index, final boolean add, final ParameterGroupItem item) {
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

        public ParameterGroupItem item() {
            return item;
        }
    }

    public record ParameterGroupItem(HostId id, String name) {}

    public record HostId(String value) {}

    private static final class ExplosiveValue {
        @Override
        public String toString() {
            throw new AssertionError("unknown native value toString must not be called");
        }
    }

    public static final class IsolatedSelectionEntry {
        public List<String> preSelection() {
            return List.of("a");
        }

        public List<String> postSelection() {
            return List.of("a", "b");
        }
    }

    @Test
    void indexedExactDispatchAvoidsLoadingUnmatchedDecodersAndRespectsClassLoaderAndCapabilityToggles()
            throws Exception {
        final String selectionName = IsolatedSelectionEntry.class.getName();
        final byte[] selectionBytes;
        try (var stream = IsolatedSelectionEntry.class
                .getClassLoader()
                .getResourceAsStream(selectionName.replace('.', '/') + ".class")) {
            assertTrue(stream != null, "Expected class bytes for " + selectionName);
            selectionBytes = stream.readAllBytes();
        }

        final Set<String> requestedLoads = java.util.concurrent.ConcurrentHashMap.newKeySet();
        final ClassLoader trackingLoader = new ClassLoader(NativeHistoryDecoderRegistryTest.class.getClassLoader()) {
            private Class<?> defined;

            @Override
            protected synchronized Class<?> loadClass(final String name, final boolean resolve)
                    throws ClassNotFoundException {
                requestedLoads.add(name);
                if (selectionName.equals(name)) {
                    if (defined == null) {
                        defined = defineClass(name, selectionBytes, 0, selectionBytes.length);
                    }
                    if (resolve) {
                        resolveClass(defined);
                    }
                    return defined;
                }
                return super.loadClass(name, resolve);
            }
        };

        final String unloadedProperty = "dev/turboism/synthetic/NeverLoadedPropertyEdit";
        final String unloadedGroup = "dev/turboism/synthetic/NeverLoadedGroupEdit";
        final String unloadedDomain = "dev/turboism/synthetic/NeverLoadedDomainEdit";
        final String unloadedBlendShape = "dev/turboism/synthetic/NeverLoadedBlendShapeEdit";

        final List<StaticSelector> selectors = List.of(
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.selection.class", selectionName.replace('.', '/')),
                StaticSelector.method(
                        "cubism.editor-history.semantic.entry.pre-selection",
                        selectionName.replace('.', '/'),
                        "preSelection",
                        "()Ljava/util/List;",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        "cubism.editor-history.semantic.entry.post-selection",
                        selectionName.replace('.', '/'),
                        "postSelection",
                        "()Ljava/util/List;",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.classSelector("cubism.editor-history.semantic.property.class", unloadedProperty),
                StaticSelector.method(
                        "cubism.editor-history.semantic.property.name",
                        unloadedProperty,
                        "name",
                        "()Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        "cubism.editor-history.semantic.property.object",
                        unloadedProperty,
                        "object",
                        "()Ljava/lang/Object;",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        "cubism.editor-history.semantic.property.property",
                        unloadedProperty,
                        "property",
                        "()Lkotlin/reflect/KMutableProperty1;",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        "cubism.editor-history.semantic.property.can-redo",
                        unloadedProperty,
                        "canRedo",
                        "()Z",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        "cubism.editor-history.semantic.property.previous",
                        unloadedProperty,
                        "previous",
                        "()Ljava/lang/Object;",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        "cubism.editor-history.semantic.property.post",
                        unloadedProperty,
                        "post",
                        "()Ljava/lang/Object;",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.classSelector("cubism.editor-history.semantic.group.class", unloadedGroup),
                StaticSelector.method(
                        "cubism.editor-history.semantic.group.edits",
                        unloadedGroup,
                        "edits",
                        "()Ljava/util/List;",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        "cubism.editor-history.semantic.group.count",
                        unloadedGroup,
                        "count",
                        "()I",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.classSelector("cubism.editor-history.semantic.artmesh-undo.class", unloadedDomain),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.blendshape-undo.class", unloadedBlendShape));

        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                java.util.Map.of("cubism.editor-history.semantic-read", List.of("hook:history-hook")),
                selectors,
                trackingLoader);

        final Object hostEntry =
                trackingLoader.loadClass(selectionName).getDeclaredConstructor().newInstance();
        requestedLoads.clear();

        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final NativeHistoryDecodeResult decoded = registry.decode(resolver, hostEntry, "Select");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, decoded.outcome());
        for (final String unloaded : List.of(
                unloadedProperty.replace('/', '.'),
                unloadedGroup.replace('/', '.'),
                unloadedDomain.replace('/', '.'),
                unloadedBlendShape.replace('/', '.'))) {
            assertTrue(
                    !requestedLoads.contains(unloaded),
                    "Unmatched candidate decoder class must not be loaded: " + unloaded);
        }

        // Same-named class loaded by a non-host ClassLoader must be rejected.
        final NativeHistoryDecodeResult foreignResult =
                registry.decode(resolver, new IsolatedSelectionEntry(), "Select");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, foreignResult.outcome());

        // Live dynamic capability toggles must take effect immediately against the cached dispatch table.
        resolver.deferCapabilitiesRequiringHook("history-hook");
        assertEquals(
                NativeHistoryDecodeResult.Outcome.UNSUPPORTED,
                registry.decode(resolver, hostEntry, "Select").outcome());

        resolver.completeHookBinding("history-hook");
        assertEquals(
                NativeHistoryDecodeResult.Outcome.DECODED,
                registry.decode(resolver, hostEntry, "Select").outcome());

        resolver.disableCapabilitiesRequiringHook("history-hook");
        assertEquals(
                NativeHistoryDecodeResult.Outcome.UNSUPPORTED,
                registry.decode(resolver, hostEntry, "Select").outcome());
    }

    @Test
    void exactDispatchRejectsDuplicateOwnerRegistrationAcrossDecoders() {
        final ArrayList<StaticSelector> conflicting = new ArrayList<>();
        conflicting.addAll(groupSelectors());
        // Bind form-animation-all to the exact same owner class as group.
        conflicting.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.form-animation-all.class", internal(GroupEntry.class)));
        conflicting.add(StaticSelector.field(
                "cubism.editor-history.semantic.form-animation-all.prev-frames",
                internal(GroupEntry.class),
                "prevFrames",
                "Ljava/util/Map;",
                2));
        conflicting.add(StaticSelector.field(
                "cubism.editor-history.semantic.form-animation-all.post-frames",
                internal(GroupEntry.class),
                "postFrames",
                "Ljava/util/Map;",
                2));
        conflicting.add(StaticSelector.field(
                "cubism.editor-history.semantic.form-animation-all.prev-local-frames",
                internal(GroupEntry.class),
                "prevLocalFrames",
                "Ljava/util/Map;",
                2));
        conflicting.add(StaticSelector.field(
                "cubism.editor-history.semantic.form-animation-all.post-local-frames",
                internal(GroupEntry.class),
                "postLocalFrames",
                "Ljava/util/Map;",
                2));

        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final IllegalStateException error =
                assertThrows(IllegalStateException.class, () -> registry.exactDispatchTable(resolver(conflicting)));
        assertTrue(
                error.getMessage().contains("Duplicate exact native history decoder route"),
                "Expected duplicate route message, got: " + error.getMessage());
    }

    @Test
    void unifiedAliasResolverRoutesAllSevenFormerlyShadowedEntriesToSpecializedDecoders() {
        final String hostIdDesc = desc(HostId.class);
        final String hostGuidDesc = desc(UnifiedHostGuid.class);
        final List<StaticSelector> selectors = List.of(
                // Base model & domain aliases
                StaticSelector.classSelector("cubism.editor-model.id.class", internal(HostId.class)),
                method("cubism.editor-model.id.value", HostId.class, "value", "()Ljava/lang/String;"),
                StaticSelector.classSelector("cubism.editor-model.guid.class", internal(UnifiedHostGuid.class)),
                method("cubism.editor-model.guid.value", UnifiedHostGuid.class, "value", "()Ljava/lang/String;"),
                method(
                        "cubism.editor-model.parameter-controllable-source.id",
                        ArtMeshSourceDouble.class,
                        "id",
                        hostIdDesc),
                method(
                        "cubism.editor-model.parameter-controllable-source.local-name",
                        ArtMeshSourceDouble.class,
                        "localName",
                        "()Ljava/lang/String;"),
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
                        "cubism.editor-model.editable-mesh-extension.owner",
                        UnifiedDomainExtension.class,
                        "owner",
                        "()Ljava/lang/Object;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.controller-extension.class", internal(UnifiedControllerExtension.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.auto-yure-config-extension.class",
                        internal(UnifiedAutoYureExtension.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.rotate-3d-extension.class", internal(UnifiedRotate3DExtension.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.morph-target.class", internal(UnifiedMorphTarget.class)),
                method(
                        "cubism.editor-model.morph-target.owner",
                        UnifiedMorphTarget.class,
                        "owner",
                        "()Ljava/lang/Object;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.track-source.class", internal(UnifiedTrackSource.class)),
                method("cubism.editor-model.track-source.guid", UnifiedTrackSource.class, "guid", hostGuidDesc),
                method(
                        "cubism.editor-model.track-source.name",
                        UnifiedTrackSource.class,
                        "name",
                        "()Ljava/lang/String;"),
                // AddOrRemove base + extension + track
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.add-remove.class", internal(UnifiedAddOrRemoveBase.class)),
                method(
                        "cubism.editor-history.semantic.add-remove.owner",
                        UnifiedAddOrRemoveBase.class,
                        "owner",
                        "()Ljava/lang/Object;"),
                method("cubism.editor-history.semantic.add-remove.index", UnifiedAddOrRemoveBase.class, "index", "()I"),
                method(
                        "cubism.editor-history.semantic.add-remove.is-add",
                        UnifiedAddOrRemoveBase.class,
                        "isAdd",
                        "()Z"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.add-remove.extension.class",
                        internal(UnifiedAddRemoveExtension.class)),
                method(
                        "cubism.editor-history.semantic.add-remove.extension.item",
                        UnifiedAddRemoveExtension.class,
                        "item",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.extension.guid",
                        UnifiedOtherExtension.class,
                        "guid",
                        hostGuidDesc),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.add-remove.track.class", internal(UnifiedAddRemoveTrack.class)),
                method(
                        "cubism.editor-history.semantic.add-remove.track.item",
                        UnifiedAddRemoveTrack.class,
                        "item",
                        "()Ljava/lang/Object;"),
                // MorphTarget add + param
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.morph-target-add.class", internal(UnifiedAddMorphTarget.class)),
                method(
                        "cubism.editor-history.semantic.morph-target-add.obj",
                        UnifiedAddMorphTarget.class,
                        "obj",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.morph-target-add.is-add",
                        UnifiedAddMorphTarget.class,
                        "isAdd",
                        "()Z"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.morph-target-param.class",
                        internal(UnifiedChangeMorphTargetParam.class)),
                method(
                        "cubism.editor-history.semantic.morph-target-param.old-value",
                        UnifiedChangeMorphTargetParam.class,
                        "oldKeyValue",
                        "()Ljava/lang/Float;"),
                method(
                        "cubism.editor-history.semantic.morph-target-param.new-value",
                        UnifiedChangeMorphTargetParam.class,
                        "newKeyValue",
                        "()Ljava/lang/Float;"),
                method(
                        "cubism.editor-history.semantic.morph-target-param.old-parameter-guid",
                        UnifiedChangeMorphTargetParam.class,
                        "oldParameterGuid",
                        "()L" + internal(UnifiedHostGuid.class) + ";"),
                method(
                        "cubism.editor-history.semantic.morph-target-param.new-parameter-guid",
                        UnifiedChangeMorphTargetParam.class,
                        "newParameterGuid",
                        "()L" + internal(UnifiedHostGuid.class) + ";"),
                method(
                        "cubism.editor-history.semantic.morph-target-param.morph-target",
                        UnifiedChangeMorphTargetParam.class,
                        "morphTarget",
                        "()Ljava/lang/Object;"),
                // FormAnimation single + all
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.form-animation.class", internal(UnifiedFormAnimation.class)),
                method(
                        "cubism.editor-history.semantic.form-animation.frame-pos",
                        UnifiedFormAnimation.class,
                        "framePos",
                        "()I"),
                method(
                        "cubism.editor-history.semantic.form-animation.is-local",
                        UnifiedFormAnimation.class,
                        "isLocal",
                        "()Z"),
                method(
                        "cubism.editor-history.semantic.form-animation.selected-objects",
                        UnifiedFormAnimation.class,
                        "selectedObjects",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-history.semantic.form-animation.prev-frames",
                        UnifiedFormAnimation.class,
                        "prevFrames",
                        "()Ljava/util/Map;"),
                method(
                        "cubism.editor-history.semantic.form-animation.post-frames",
                        UnifiedFormAnimation.class,
                        "postFrames",
                        "()Ljava/util/Map;"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.form-animation-all.class",
                        internal(UnifiedFormAnimationAll.class)),
                StaticSelector.field(
                        "cubism.editor-history.semantic.form-animation-all.prev-frames",
                        internal(UnifiedFormAnimationAll.class),
                        "prevFrames",
                        "Ljava/util/Map;",
                        2),
                StaticSelector.field(
                        "cubism.editor-history.semantic.form-animation-all.post-frames",
                        internal(UnifiedFormAnimationAll.class),
                        "postFrames",
                        "Ljava/util/Map;",
                        2),
                StaticSelector.field(
                        "cubism.editor-history.semantic.form-animation-all.prev-local-frames",
                        internal(UnifiedFormAnimationAll.class),
                        "prevLocalFrames",
                        "Ljava/util/Map;",
                        2),
                StaticSelector.field(
                        "cubism.editor-history.semantic.form-animation-all.post-local-frames",
                        internal(UnifiedFormAnimationAll.class),
                        "postLocalFrames",
                        "Ljava/util/Map;",
                        2),
                // AutoYureStatus (5.1.01+)
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.auto-yure-status.class", internal(UnifiedAutoYureStatus.class)),
                method(
                        "cubism.editor-history.semantic.auto-yure-status.parameter",
                        UnifiedAutoYureStatus.class,
                        "targetParameter",
                        hostGuidDesc),
                method(
                        "cubism.editor-history.semantic.auto-yure-status.undo-config",
                        UnifiedAutoYureStatus.class,
                        "undoConfig",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.auto-yure-status.redo-config",
                        UnifiedAutoYureStatus.class,
                        "redoConfig",
                        "()Ljava/lang/Object;"));

        final VerifiedMemberResolver unified = resolver(selectors);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final ArtMeshSourceDouble mesh = new ArtMeshSourceDouble(new HostId("ArtMesh1"), "Face");

        // 1. UndoAddOrRemove_Track -> AddOrRemoveDecoder (ADD/REMOVE, ANIMATION_TRACK, FULL, UPDATE_ANIMATION_TRACK)
        final var trackDetail = registry.decode(
                        unified,
                        new UnifiedAddRemoveTrack(false, new UnifiedTrackSource(new UnifiedHostGuid("trk-1"), "Main")),
                        "Remove track")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, trackDetail.detailLevel());
        assertEquals(
                HistoryChange.Operation.REMOVE, trackDetail.changes().get(0).operation());
        assertEquals("ANIMATION_TRACK", trackDetail.targets().get(0).type());
        assertEquals(Optional.of("trk-1"), trackDetail.targets().get(0).id());
        assertEquals(
                CubismOperation.UPDATE_ANIMATION_TRACK,
                NativeHistoryOperations.resolve(trackDetail).operation());

        // 2. Undo_AddOrRemove_Extension -> AddOrRemoveDecoder (3 domain extensions + arbitrary ACExtension, all FULL)
        final var deformPathDetail = registry.decode(
                        unified, new UnifiedAddRemoveExtension(true, new UnifiedControllerExtension(mesh)), "Add DP")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, deformPathDetail.detailLevel());
        assertEquals(
                HistoryChange.Operation.ADD, deformPathDetail.changes().get(0).operation());
        assertEquals("DEFORM_PATH", deformPathDetail.targets().get(0).type());
        assertEquals(Optional.of("ArtMesh1"), deformPathDetail.targets().get(0).id());
        assertEquals(
                CubismOperation.CREATE_DEFORM_PATH,
                NativeHistoryOperations.resolve(deformPathDetail).operation());

        final var autoYureExtDetail = registry.decode(
                        unified, new UnifiedAddRemoveExtension(false, new UnifiedAutoYureExtension(mesh)), "Del Yure")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, autoYureExtDetail.detailLevel());
        assertEquals(
                HistoryChange.Operation.REMOVE,
                autoYureExtDetail.changes().get(0).operation());
        assertEquals("AUTO_YURE", autoYureExtDetail.targets().get(0).type());
        assertEquals(
                CubismOperation.UPDATE_AUTO_YURE_BINDING,
                NativeHistoryOperations.resolve(autoYureExtDetail).operation());

        final var rotate3dDetail = registry.decode(
                        unified, new UnifiedAddRemoveExtension(true, new UnifiedRotate3DExtension(mesh)), "Add R3D")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, rotate3dDetail.detailLevel());
        assertEquals("ROTATE_3D", rotate3dDetail.targets().get(0).type());
        assertEquals(
                CubismOperation.UPDATE_DEFORMER_PROPERTIES,
                NativeHistoryOperations.resolve(rotate3dDetail).operation());

        final var otherExtDetail = registry.decode(
                        unified,
                        new UnifiedAddRemoveExtension(true, new UnifiedOtherExtension(new UnifiedHostGuid("ext-7"))),
                        "Add ext")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, otherExtDetail.detailLevel());
        assertEquals(
                HistoryChange.Operation.ADD, otherExtDetail.changes().get(0).operation());
        assertEquals("EXTENSION", otherExtDetail.targets().get(0).type());
        assertEquals(Optional.of("ext-7"), otherExtDetail.targets().get(0).id());
        assertEquals(
                CubismOperation.UPDATE_MODEL_SETTINGS,
                NativeHistoryOperations.resolve(otherExtDetail).operation());

        // 3. AddMorphTargetUndoRedo -> MorphTargetUndoDecoder (ADD/REMOVE, DRAWABLE_MORPH_TARGET, FULL,
        // UPDATE_BLEND_SHAPE_BINDING on REMOVE)
        final var morphAddDetail = registry.decode(unified, new UnifiedAddMorphTarget(mesh, false), "Remove morph")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, morphAddDetail.detailLevel());
        assertEquals(
                HistoryChange.Operation.REMOVE, morphAddDetail.changes().get(0).operation());
        assertEquals("DRAWABLE_MORPH_TARGET", morphAddDetail.targets().get(0).type());
        assertEquals(Optional.of("ArtMesh1"), morphAddDetail.targets().get(0).id());
        assertEquals(
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING,
                NativeHistoryOperations.resolve(morphAddDetail).operation());

        // 4. ChangeMorphTargetParameterUndoRedo -> MorphTargetUndoDecoder (old/new floats, FULL, target ID preserved)
        final var morphParamDetail = registry.decode(
                        unified,
                        new UnifiedChangeMorphTargetParam(new UnifiedMorphTarget(mesh), null, null, 0.1f, 0.9f),
                        "Morph param")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, morphParamDetail.detailLevel());
        assertEquals("MORPH_TARGET", morphParamDetail.targets().get(0).type());
        assertEquals(Optional.of("ArtMesh1"), morphParamDetail.targets().get(0).id());
        assertEquals(Optional.of("0.1"), morphParamDetail.changes().get(0).before());
        assertEquals(Optional.of("0.9"), morphParamDetail.changes().get(0).after());
        assertEquals(
                CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM,
                NativeHistoryOperations.resolve(morphParamDetail).operation());

        final var morphParamRebindDetail = registry.decode(
                        unified,
                        new UnifiedChangeMorphTargetParam(
                                new UnifiedMorphTarget(mesh),
                                new UnifiedHostGuid("param-a"),
                                new UnifiedHostGuid("param-b"),
                                1.0f,
                                1.0f),
                        "Morph param rebind")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, morphParamRebindDetail.detailLevel());
        assertEquals(1, morphParamRebindDetail.changes().size());
        assertEquals(
                Optional.of("parameterGuid"),
                morphParamRebindDetail.changes().get(0).property());
        assertEquals(
                Optional.of("param-a"), morphParamRebindDetail.changes().get(0).before());
        assertEquals(
                Optional.of("param-b"), morphParamRebindDetail.changes().get(0).after());
        assertEquals(
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING,
                NativeHistoryOperations.resolve(morphParamRebindDetail).operation());

        // 5 & 6. FormAnimationUndo & FormAnimationUndoAllFrames -> FormAnimationUndoDecoder
        final var formDetail = registry.decode(
                        unified,
                        new UnifiedFormAnimation(
                                36,
                                false,
                                List.of(mesh),
                                java.util.Map.of(new UnifiedHostGuid("fa-1"), new Object()),
                                java.util.Map.of(new UnifiedHostGuid("fa-1"), new Object())),
                        "FA")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, formDetail.detailLevel());
        assertEquals("FORM_ANIMATION", formDetail.targets().get(0).type());
        assertEquals(Optional.of("ArtMesh1"), formDetail.targets().get(0).id());
        assertEquals(Optional.empty(), formDetail.targets().get(0).displayName());
        assertEquals(
                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "FORM_ANIMATION_SINGLE_FRAME_WITH_KEYS",
                        "36",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "FORM_ANIMATION_SCOPE_GLOBAL"),
                        "1",
                        "fa-1")),
                formDetail.changes().get(0).after());
        assertEquals(
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                NativeHistoryOperations.resolve(formDetail).operation());

        final var formAllDetail = registry.decode(
                        unified,
                        new UnifiedFormAnimationAll(
                                java.util.Map.of("g1", List.of("f0")),
                                java.util.Map.of("g1", List.of("f0", "f1")),
                                java.util.Map.of(),
                                java.util.Map.of()),
                        "FA All")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, formAllDetail.detailLevel());
        assertEquals("FORM_ANIMATION", formAllDetail.targets().get(0).type());
        assertEquals(Optional.empty(), formAllDetail.targets().get(0).displayName());
        assertEquals(
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                NativeHistoryOperations.resolve(formAllDetail).operation());

        // 7. AutoYureEditStatus$YureUndoable -> DeformerToolUndoDecoder.decodeAutoYureStatus
        final var yureDetail = registry.decode(
                        unified,
                        new UnifiedAutoYureStatus(new UnifiedHostGuid("ParamAutoYure"), new Object(), new Object()),
                        "AutoYure")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, yureDetail.detailLevel());
        assertEquals("AUTO_YURE", yureDetail.targets().get(0).type());
        assertEquals(Optional.of("ParamAutoYure"), yureDetail.targets().get(0).id());
        assertEquals(Optional.of("config"), yureDetail.changes().get(0).property());
        assertEquals(
                CubismOperation.UPDATE_AUTO_YURE_BINDING,
                NativeHistoryOperations.resolve(yureDetail).operation());
    }

    @Test
    void groupWriterScanWithholdsWritersBeforeLastUnknownNodeAndAllowsLaterWritersIncludingListUndo() {
        final ArrayList<StaticSelector> selectors = new ArrayList<>(groupSelectors());
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.simple.class", internal(GroupSimpleEntry.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.simple.target",
                GroupSimpleEntry.class,
                "target",
                "()Ljava/lang/Object;"));
        selectors.add(method(
                "cubism.editor-history.semantic.simple.undo", GroupSimpleEntry.class, "undo", "()Ljava/lang/Object;"));
        selectors.add(method(
                "cubism.editor-history.semantic.simple.redo", GroupSimpleEntry.class, "redo", "()Ljava/lang/Object;"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.list.class", internal(GroupListEntry.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.list.target", GroupListEntry.class, "target", "()Ljava/util/List;"));
        selectors.add(
                method("cubism.editor-history.semantic.list.undo", GroupListEntry.class, "undo", "()Ljava/util/List;"));
        selectors.add(
                method("cubism.editor-history.semantic.list.redo", GroupListEntry.class, "redo", "()Ljava/util/List;"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.image-canvas.class", internal(GroupCanvasDouble.class)));
        selectors.add(method("cubism.editor-model.image-canvas.width", GroupCanvasDouble.class, "width", "()I"));
        selectors.add(method("cubism.editor-model.image-canvas.height", GroupCanvasDouble.class, "height", "()I"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.guides-setting.class", internal(GroupGuidesSettingDouble.class)));
        selectors.add(method(
                "cubism.editor-model.guides-setting.guides-modeling",
                GroupGuidesSettingDouble.class,
                "guidesModeling",
                "()Ljava/util/List;"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.guide-modeling.class", internal(GroupGuideDouble.class)));
        selectors.add(method(
                "cubism.editor-model.guide-modeling.guid",
                GroupGuideDouble.class,
                "guid",
                desc(UnifiedHostGuid.class)));
        selectors.add(method("cubism.editor-model.guide-modeling.position", GroupGuideDouble.class, "position", "()F"));
        selectors.add(method(
                "cubism.editor-model.guide-modeling.memo", GroupGuideDouble.class, "memo", "()Ljava/lang/String;"));
        selectors.add(method("cubism.editor-model.guid.value", UnifiedHostGuid.class, "value", "()Ljava/lang/String;"));

        final VerifiedMemberResolver unified = resolver(selectors);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final GroupCanvasDouble canvasBeforeUnknown = new GroupCanvasDouble(1024, 1024);
        final GroupCanvasDouble canvasAfterUnknown = new GroupCanvasDouble(2048, 2048);
        final GroupGuideDouble guideBetweenUnknowns = new GroupGuideDouble(new UnifiedHostGuid("g-mid"), 10.0F, "Mid");
        final GroupGuideDouble guideAfterUnknown = new GroupGuideDouble(new UnifiedHostGuid("g-end"), 20.0F, "End");

        // Layout: [Simple0, Unknown1, List1, Unknown2, Simple2, List3]
        // Expected: Simple0 and List1 are withheld (before Unknown2); Simple2 and List3 read live post-state.
        final GroupEntry group = new GroupEntry("Mixed group");
        group.children.add(
                new GroupSimpleEntry("Canvas 0", canvasBeforeUnknown, new GroupCanvasDouble(512, 512), null));
        group.children.add(new BaseEntry("Unknown 1"));
        group.children.add(new GroupListEntry(
                "Guide mid",
                List.of(guideBetweenUnknowns),
                List.of(new GroupGuideDouble(new UnifiedHostGuid("g-mid"), 5.0F, "Mid")),
                null));
        group.children.add(new BaseEntry("Unknown 2"));
        group.children.add(
                new GroupSimpleEntry("Canvas 2", canvasAfterUnknown, new GroupCanvasDouble(1024, 1024), null));
        group.children.add(new GroupListEntry(
                "Guide end",
                List.of(guideAfterUnknown),
                List.of(new GroupGuideDouble(new UnifiedHostGuid("g-end"), 15.0F, "End")),
                null));

        final var detail =
                registry.decode(unified, group, "Mixed group", true).detail().orElseThrow();
        final var children = detail.group().orElseThrow().children();
        assertEquals(6, children.size());
        // Simple0 (index 0): before Unknown2 -> live post-state withheld -> PARTIAL + post-state-unavailable
        assertEquals(HistoryAction.DetailLevel.PARTIAL, children.get(0).detailLevel());
        assertEquals(
                Optional.of("history.detail.post-state-unavailable"),
                children.get(0).degradationCode());
        assertTrue(children.get(0).changes().isEmpty());
        // List1 (index 2): before Unknown2 -> live post-state withheld -> PARTIAL + post-state-unavailable
        assertEquals(HistoryAction.DetailLevel.PARTIAL, children.get(2).detailLevel());
        assertEquals(
                Optional.of("history.detail.post-state-unavailable"),
                children.get(2).degradationCode());
        // Simple2 (index 4): after Unknown2 -> live post-state allowed
        assertTrue(children.get(4).changes().get(0).after().isPresent());
        // List3 (index 5): after Unknown2 -> live post-state allowed -> FULL
        assertEquals(HistoryAction.DetailLevel.FULL, children.get(5).detailLevel());
        assertTrue(children.get(5).degradationCode().isEmpty());

        // 63-child group (+ 1 root = MAX_NODES = 64) with no unknown nodes: earlier writer of same target withheld,
        // last writer allowed.
        final GroupEntry noUnknownGroup = new GroupEntry("No unknown 63");
        final GroupCanvasDouble sharedCanvas = new GroupCanvasDouble(4096, 4096);
        for (int i = 0; i < 63; i++) {
            final GroupCanvasDouble target = (i == 0 || i == 62) ? sharedCanvas : new GroupCanvasDouble(100 + i, 100);
            noUnknownGroup.children.add(new GroupSimpleEntry("Step " + i, target, new GroupCanvasDouble(50, 50), null));
        }
        final var noUnknownDetail = registry.decode(unified, noUnknownGroup, "No unknown 63", true)
                .detail()
                .orElseThrow();
        final var noUnknownChildren = noUnknownDetail.group().orElseThrow().children();
        assertEquals(63, noUnknownChildren.size());
        // Index 0 shares target with index 62 -> withheld -> PARTIAL + post-state-unavailable; index 1 and 62 ->
        // allowed.
        assertEquals(HistoryAction.DetailLevel.PARTIAL, noUnknownChildren.get(0).detailLevel());
        assertEquals(
                Optional.of("history.detail.post-state-unavailable"),
                noUnknownChildren.get(0).degradationCode());
        assertTrue(noUnknownChildren.get(0).changes().isEmpty());
        assertTrue(noUnknownChildren.get(1).changes().get(0).after().isPresent());
        assertTrue(noUnknownChildren.get(62).changes().get(0).after().isPresent());
    }

    public static final class GroupSimpleEntry extends BaseEntry {
        private final Object target;
        private final Object undo;
        private final Object redo;

        GroupSimpleEntry(final String label, final Object target, final Object undo, final Object redo) {
            super(label);
            this.target = target;
            this.undo = undo;
            this.redo = redo;
        }

        public Object target() {
            return target;
        }

        public Object undo() {
            return undo;
        }

        public Object redo() {
            return redo;
        }
    }

    public static final class GroupListEntry extends BaseEntry {
        private final List<?> target;
        private final List<?> undo;
        private final List<?> redo;

        GroupListEntry(final String label, final List<?> target, final List<?> undo, final List<?> redo) {
            super(label);
            this.target = target;
            this.undo = undo;
            this.redo = redo;
        }

        public List<?> target() {
            return target;
        }

        public List<?> undo() {
            return undo;
        }

        public List<?> redo() {
            return redo;
        }
    }

    public record GroupCanvasDouble(int width, int height) {}

    public record GroupGuidesSettingDouble(List<?> guidesModeling) {}

    public record GroupGuideDouble(UnifiedHostGuid guid, float position, String memo) {}

    public record UnifiedHostGuid(String value) {}

    public abstract static class UnifiedAddOrRemoveBase {
        private final boolean add;

        UnifiedAddOrRemoveBase(final boolean add) {
            this.add = add;
        }

        public Object owner() {
            return this;
        }

        public int index() {
            return 0;
        }

        public boolean isAdd() {
            return add;
        }
    }

    public static final class UnifiedAddRemoveExtension extends UnifiedAddOrRemoveBase {
        private final Object item;

        UnifiedAddRemoveExtension(final boolean add, final Object item) {
            super(add);
            this.item = item;
        }

        public Object item() {
            return item;
        }
    }

    public static final class UnifiedAddRemoveTrack extends UnifiedAddOrRemoveBase {
        private final Object item;

        UnifiedAddRemoveTrack(final boolean add, final Object item) {
            super(add);
            this.item = item;
        }

        public Object item() {
            return item;
        }
    }

    public abstract static class UnifiedDomainExtension {
        private final Object owner;

        UnifiedDomainExtension(final Object owner) {
            this.owner = owner;
        }

        public Object owner() {
            return owner;
        }
    }

    public static final class UnifiedControllerExtension extends UnifiedDomainExtension {
        UnifiedControllerExtension(final Object owner) {
            super(owner);
        }
    }

    public static final class UnifiedAutoYureExtension extends UnifiedDomainExtension {
        UnifiedAutoYureExtension(final Object owner) {
            super(owner);
        }
    }

    public static final class UnifiedRotate3DExtension extends UnifiedDomainExtension {
        UnifiedRotate3DExtension(final Object owner) {
            super(owner);
        }
    }

    public record UnifiedOtherExtension(UnifiedHostGuid guid) {}

    public record UnifiedTrackSource(UnifiedHostGuid guid, String name) {}

    public record UnifiedMorphTarget(Object owner) {}

    public record UnifiedAddMorphTarget(Object obj, boolean isAdd) {}

    public record UnifiedChangeMorphTargetParam(
            Object morphTarget,
            UnifiedHostGuid oldParameterGuid,
            UnifiedHostGuid newParameterGuid,
            Float oldKeyValue,
            Float newKeyValue) {}

    public record UnifiedFormAnimation(
            int framePos,
            boolean isLocal,
            List<?> selectedObjects,
            java.util.Map<?, ?> prevFrames,
            java.util.Map<?, ?> postFrames) {}

    public static final class UnifiedFormAnimationAll {
        @SuppressWarnings("unused")
        private final java.util.Map<?, ?> prevFrames;

        @SuppressWarnings("unused")
        private final java.util.Map<?, ?> postFrames;

        @SuppressWarnings("unused")
        private final java.util.Map<?, ?> prevLocalFrames;

        @SuppressWarnings("unused")
        private final java.util.Map<?, ?> postLocalFrames;

        UnifiedFormAnimationAll(
                final java.util.Map<?, ?> prevFrames,
                final java.util.Map<?, ?> postFrames,
                final java.util.Map<?, ?> prevLocalFrames,
                final java.util.Map<?, ?> postLocalFrames) {
            this.prevFrames = prevFrames;
            this.postFrames = postFrames;
            this.prevLocalFrames = prevLocalFrames;
            this.postLocalFrames = postLocalFrames;
        }
    }

    public record UnifiedAutoYureStatus(UnifiedHostGuid targetParameter, Object undoConfig, Object redoConfig) {}
}
