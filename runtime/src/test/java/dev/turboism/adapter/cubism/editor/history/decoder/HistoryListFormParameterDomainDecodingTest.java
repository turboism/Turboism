package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@code ListUndo} live-target fallback, {@code GroupUndo} list-writer protection,
 * {@code CPartForm} / {@code CAliasForm} decoding, {@code CParameterSource} / {@code CParameterGroup}
 * snapshot decoding, and before/after snapshot summaries across all 12 domain families.
 */
class HistoryListFormParameterDomainDecodingTest {

    // ---- Requirement 1: ListUndo live target fallback & GroupUndo list-writer protection ----

    @Test
    void listUndoUsesLiveTargetWhenRedoIsNullAndLivePostStateAllowed() {
        final PartSource source = new PartSource("PartBody", "Body", new Grid(List.of()));
        final PartForm before = new PartForm(source, "f1", 10, 1.0F, new FloatColor(1, 1, 1), new FloatColor(0, 0, 0));
        final PartForm live = new PartForm(source, "f1", 25, 0.5F, new FloatColor(1, 1, 1), new FloatColor(0, 0, 0));
        final ListEntry entry = new ListEntry("Edit part", List.of(live), List.of(before), null);

        final NativeHistoryDecodeResult result =
                new NativeHistoryDecoderRegistry().decode(partAndAliasResolver(true, false), entry, "Edit part", true);

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals(Optional.empty(), detail.degradationCode());
        assertEquals("PART", detail.targets().get(0).type());
        assertEquals(Optional.of("PartBody"), detail.targets().get(0).id());
        assertEquals(2, detail.changes().size());
        assertEquals("drawOrder", detail.changes().get(0).property().orElseThrow());
        assertEquals("10", detail.changes().get(0).before().orElseThrow());
        assertEquals("25", detail.changes().get(0).after().orElseThrow());
        assertEquals("opacity", detail.changes().get(1).property().orElseThrow());
    }

    @Test
    void inPlaceGluePartAndAliasListUndoDecodeAcrossTopOfStackUndoAndRedo() {
        final VerifiedMemberResolver deepCopyResolver = inPlaceGluePartAliasResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        // 1. CPartForm in-place edit (drawOrder + opacity)
        final PartSource partSource = new PartSource("PartBody", "Body", new Grid(List.of()));
        final PartForm livePart =
                new PartForm(partSource, "f-part", 10, 1.0F, new FloatColor(1, 1, 1), new FloatColor(0, 0, 0));
        final InPlaceFormListEntry<PartForm> partEntry = new InPlaceFormListEntry<>(
                "Edit part", new ArrayList<>(List.of(livePart)), PartForm::deepCopy, PartForm::reinitFrom);
        livePart.reinitFrom(
                new PartForm(partSource, "f-part", 25, 0.5F, new FloatColor(1, 1, 1), new FloatColor(0, 0, 0)));

        assertPartInPlaceDiff(registry.decode(deepCopyResolver, partEntry, "Edit part", true));
        partEntry.undo();
        assertEquals(10, livePart.drawOrder());
        assertPartInPlaceDiff(registry.decode(deepCopyResolver, partEntry, "Edit part", false));
        partEntry.redo();
        assertEquals(25, livePart.drawOrder());
        assertPartInPlaceDiff(registry.decode(deepCopyResolver, partEntry, "Edit part", true));

        // 2. CAliasForm in-place edit (drawOrder + opacity)
        final AliasSource aliasSource = new AliasSource("Alias1", "Body alias", new Grid(List.of()));
        final AliasForm liveAlias =
                new AliasForm(aliasSource, "f-alias", 100, 1.0F, new FloatColor(1, 1, 1), new FloatColor(0, 0, 0));
        final InPlaceFormListEntry<AliasForm> aliasEntry = new InPlaceFormListEntry<>(
                "Edit alias", new ArrayList<>(List.of(liveAlias)), AliasForm::deepCopy, AliasForm::reinitFrom);
        liveAlias.reinitFrom(
                new AliasForm(aliasSource, "f-alias", 120, 0.75F, new FloatColor(1, 1, 1), new FloatColor(0, 0, 0)));

        assertAliasInPlaceDiff(registry.decode(deepCopyResolver, aliasEntry, "Edit alias", true));
        aliasEntry.undo();
        assertEquals(100, liveAlias.drawOrder());
        assertAliasInPlaceDiff(registry.decode(deepCopyResolver, aliasEntry, "Edit alias", false));
        aliasEntry.redo();
        assertEquals(120, liveAlias.drawOrder());
        assertAliasInPlaceDiff(registry.decode(deepCopyResolver, aliasEntry, "Edit alias", true));

        // 3. CGlueForm in-place edit (intensity)
        final GlueSource glueSource = new GlueSource("Glue1", "Arm glue", new Grid(List.of()));
        final GlueForm liveGlue = new GlueForm(glueSource, "f-glue", 0.25F);
        final InPlaceFormListEntry<GlueForm> glueEntry = new InPlaceFormListEntry<>(
                "Edit glue", new ArrayList<>(List.of(liveGlue)), GlueForm::deepCopy, GlueForm::reinitFrom);
        liveGlue.reinitFrom(new GlueForm(glueSource, "f-glue", 0.85F));

        assertGlueInPlaceDiff(registry.decode(deepCopyResolver, glueEntry, "Edit glue", true));
        glueEntry.undo();
        assertEquals(0.25F, liveGlue.intensity());
        assertGlueInPlaceDiff(registry.decode(deepCopyResolver, glueEntry, "Edit glue", false));
        glueEntry.redo();
        assertEquals(0.85F, liveGlue.intensity());
        assertGlueInPlaceDiff(registry.decode(deepCopyResolver, glueEntry, "Edit glue", true));
    }

    private static void assertPartInPlaceDiff(final NativeHistoryDecodeResult result) {
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("PART", detail.targets().get(0).type());
        assertEquals(Optional.of("PartBody"), detail.targets().get(0).id());
        assertEquals("drawOrder", detail.changes().get(0).property().orElseThrow());
        assertEquals("10", detail.changes().get(0).before().orElseThrow());
        assertEquals("25", detail.changes().get(0).after().orElseThrow());
        assertEquals("opacity", detail.changes().get(1).property().orElseThrow());
        assertEquals("1.0", detail.changes().get(1).before().orElseThrow());
        assertEquals("0.5", detail.changes().get(1).after().orElseThrow());
    }

    private static void assertAliasInPlaceDiff(final NativeHistoryDecodeResult result) {
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("ALIAS", detail.targets().get(0).type());
        assertEquals(Optional.of("Alias1"), detail.targets().get(0).id());
        assertEquals("drawOrder", detail.changes().get(0).property().orElseThrow());
        assertEquals("100", detail.changes().get(0).before().orElseThrow());
        assertEquals("120", detail.changes().get(0).after().orElseThrow());
        assertEquals("opacity", detail.changes().get(1).property().orElseThrow());
        assertEquals("1.0", detail.changes().get(1).before().orElseThrow());
        assertEquals("0.75", detail.changes().get(1).after().orElseThrow());
    }

    private static void assertGlueInPlaceDiff(final NativeHistoryDecodeResult result) {
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("GLUE", detail.targets().get(0).type());
        assertEquals(Optional.of("Glue1"), detail.targets().get(0).id());
        assertEquals(1, detail.changes().size());
        assertEquals("intensity", detail.changes().get(0).property().orElseThrow());
        assertEquals("0.25", detail.changes().get(0).before().orElseThrow());
        assertEquals("0.85", detail.changes().get(0).after().orElseThrow());
    }

    private static VerifiedMemberResolver inPlaceGluePartAliasResolver() {
        final List<StaticSelector> selectors = new ArrayList<>();
        selectors.add(cls("cubism.editor-history.semantic.list.class", InPlaceFormListEntry.class));
        selectors.add(method(
                "cubism.editor-history.semantic.list.target",
                InPlaceFormListEntry.class,
                "getTargetList",
                desc(ArrayList.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.list.undo",
                InPlaceFormListEntry.class,
                "getDeepCopiedEntriesForUndo",
                desc(List.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.list.redo",
                InPlaceFormListEntry.class,
                "getDeepCopiedEntriesForRedo",
                desc(List.class)));
        selectors.add(
                method("cubism.editor-history.semantic.form.guid", BaseForm.class, "guid", desc(GuidValue.class)));
        selectors.add(method("cubism.editor-model.form-guid.value", GuidValue.class, "value", desc(String.class)));
        selectors.add(method("cubism.editor-model.float-color.red", FloatColor.class, "r", "()F"));
        selectors.add(method("cubism.editor-model.float-color.green", FloatColor.class, "g", "()F"));
        selectors.add(method("cubism.editor-model.float-color.blue", FloatColor.class, "b", "()F"));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable-source.id", BaseSource.class, "id", desc(IdValue.class)));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable-source.local-name",
                BaseSource.class,
                "name",
                desc(String.class)));
        selectors.add(method("cubism.editor-model.id.value", IdValue.class, "value", desc(String.class)));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable.keyform-grid", BaseSource.class, "grid", desc(Grid.class)));
        selectors.add(method("cubism.editor-model.keyform-grid.bindings", Grid.class, "bindings", desc(List.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-grid.forms-for-guid",
                Grid.class,
                "formsFor",
                "(" + internal(GuidValue.class) + ")" + internal(List.class)));
        selectors.add(cls("cubism.editor-history.semantic.keyform-on-grid.class", Object.class));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-on-grid.access-key",
                Object.class,
                "toString",
                desc(String.class)));
        selectors.add(cls("cubism.editor-history.semantic.keyform-access-key.class", Object.class));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-access-key.coordinates",
                Object.class,
                "toString",
                desc(String.class)));
        selectors.add(cls("cubism.editor-history.semantic.key-on-parameter.class", Object.class));
        selectors.add(method(
                "cubism.editor-history.semantic.key-on-parameter.binding",
                Object.class,
                "toString",
                desc(String.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.key-on-parameter.value", Object.class, "toString", desc(String.class)));
        selectors.add(cls("cubism.editor-model.keyform-binding.class", Object.class));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-binding.parameter",
                Object.class,
                "toString",
                desc(String.class)));
        selectors.add(method("cubism.editor-model.parameter-source.id", ParamSource.class, "id", desc(IdValue.class)));
        selectors.add(
                method("cubism.editor-model.parameter-source.name", ParamSource.class, "name", desc(String.class)));
        // PART
        selectors.add(cls("cubism.editor-model.part-form.class", PartForm.class));
        selectors.add(method(
                "cubism.editor-history.semantic.part-form.source", PartForm.class, "source", desc(PartSource.class)));
        selectors.add(method("cubism.editor-model.part-form.draw-order", PartForm.class, "drawOrder", "()I"));
        selectors.add(cls("cubism.editor-model.part-source.class", PartSource.class));
        selectors.add(
                method("cubism.editor-model.part-source.id", PartSource.class, "partId", desc(PartIdValue.class)));
        selectors.add(method("cubism.editor-model.part-id.value", PartIdValue.class, "value", desc(String.class)));
        selectors.add(method("cubism.editor-model.part-form.opacity", PartForm.class, "opacity", "()F"));
        selectors.add(method(
                "cubism.editor-model.part-form.multiply-color",
                PartForm.class,
                "multiplyColor",
                desc(FloatColor.class)));
        selectors.add(method(
                "cubism.editor-model.part-form.screen-color", PartForm.class, "screenColor", desc(FloatColor.class)));
        // ALIAS
        selectors.add(cls("cubism.editor-model.alias-form.class", AliasForm.class));
        selectors.add(method(
                "cubism.editor-history.semantic.alias-form.source",
                AliasForm.class,
                "source",
                desc(AliasSource.class)));
        selectors.add(method("cubism.editor-model.alias-form.draw-order", AliasForm.class, "drawOrder", "()I"));
        selectors.add(method("cubism.editor-model.alias-form.opacity", AliasForm.class, "opacity", "()F"));
        selectors.add(method(
                "cubism.editor-model.alias-form.multiply-color",
                AliasForm.class,
                "multiplyColor",
                desc(FloatColor.class)));
        selectors.add(method(
                "cubism.editor-model.alias-form.screen-color", AliasForm.class, "screenColor", desc(FloatColor.class)));
        selectors.add(cls("cubism.editor-model.alias-source.class", AliasSource.class));
        // GLUE
        selectors.add(cls("cubism.editor-model.glue-form.class", GlueForm.class));
        selectors.add(method(
                "cubism.editor-history.semantic.glue-form.source", GlueForm.class, "source", desc(GlueSource.class)));
        selectors.add(method("cubism.editor-model.glue-form.intensity", GlueForm.class, "intensity", "()F"));

        return TestVerifiedResolvers.create(
                "5.3.03",
                "adapter.editor-model.readwrite",
                Set.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                selectors,
                HistoryListFormParameterDomainDecodingTest.class.getClassLoader());
    }

    @Test
    void listUndoRetainsTargetAndReturnsPartialWhenLivePostStateWithheld() {
        final PartSource source = new PartSource("PartHead", "Head", new Grid(List.of()));
        final PartForm before = new PartForm(source, "f1", 10, 1.0F, new FloatColor(1, 1, 1), new FloatColor(0, 0, 0));
        final PartForm live = new PartForm(source, "f1", 20, 1.0F, new FloatColor(1, 1, 1), new FloatColor(0, 0, 0));
        final ListEntry entry = new ListEntry("Edit part", List.of(live), List.of(before), null);

        final NativeHistoryDecodeResult result = new NativeHistoryDecoderRegistry()
                .decode(partAndAliasResolver(false, false), entry, "Edit part", false);

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals(Optional.of("history.detail.post-state-unavailable"), detail.degradationCode());
        assertEquals(1, detail.targets().size());
        assertEquals("PART", detail.targets().get(0).type());
        assertEquals(Optional.of("PartHead"), detail.targets().get(0).id());
        assertTrue(detail.changes().isEmpty());
    }

    @Test
    void groupUndoWithholdsEarlierListUndoWhenLaterListOrSimpleWritesSameTarget() {
        final PartSource source = new PartSource("PartArm", "Arm", new Grid(List.of()));
        final PartForm live = new PartForm(source, "f1", 30, 1.0F, new FloatColor(1, 1, 1), new FloatColor(0, 0, 0));
        final PartForm undo1 = new PartForm(source, "f1", 10, 1.0F, new FloatColor(1, 1, 1), new FloatColor(0, 0, 0));
        final PartForm undo2 = new PartForm(source, "f1", 20, 1.0F, new FloatColor(1, 1, 1), new FloatColor(0, 0, 0));
        final List<PartForm> sharedList = List.of(live);

        // Earlier ListUndo + later ListUndo touching the same target list
        final GroupEntry listThenList = new GroupEntry(
                "Edit twice",
                List.of(
                        new ListEntry("First", sharedList, List.of(undo1), null),
                        new ListEntry("Second", sharedList, List.of(undo2), null)));
        final HistoryEntryDetail detail1 = new NativeHistoryDecoderRegistry()
                .decode(partAndAliasResolver(false, false), listThenList, "Edit twice", true)
                .detail()
                .orElseThrow();
        final List<HistoryEntryDetail> children1 = detail1.group().orElseThrow().children();
        assertEquals(2, children1.size());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, children1.get(0).detailLevel());
        assertEquals(
                Optional.of("history.detail.post-state-unavailable"),
                children1.get(0).degradationCode());
        assertEquals(Optional.of("PartArm"), children1.get(0).targets().get(0).id());
        assertEquals(HistoryAction.DetailLevel.FULL, children1.get(1).detailLevel());
        assertEquals("20", children1.get(1).changes().get(0).before().orElseThrow());
        assertEquals("30", children1.get(1).changes().get(0).after().orElseThrow());

        // Earlier ListUndo + later SimpleUndo touching an element inside targetList
        final GroupEntry listThenSimple = new GroupEntry(
                "List then simple",
                List.of(
                        new ListEntry("First", List.of(live), List.of(undo1), null),
                        new SimpleEntry("Second", live, undo2, null)));
        final HistoryEntryDetail detail2 = new NativeHistoryDecoderRegistry()
                .decode(partAndAliasResolver(false, false), listThenSimple, "List then simple", true)
                .detail()
                .orElseThrow();
        final List<HistoryEntryDetail> children2 = detail2.group().orElseThrow().children();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, children2.get(0).detailLevel());
        assertEquals(
                Optional.of("history.detail.post-state-unavailable"),
                children2.get(0).degradationCode());
        assertEquals(HistoryAction.DetailLevel.FULL, children2.get(1).detailLevel());

        // Earlier SimpleUndo + later ListUndo touching the same element
        final GroupEntry simpleThenList = new GroupEntry(
                "Simple then list",
                List.of(
                        new SimpleEntry("First", live, undo1, null),
                        new ListEntry("Second", List.of(live), List.of(undo2), null)));
        final HistoryEntryDetail detail3 = new NativeHistoryDecoderRegistry()
                .decode(partAndAliasResolver(false, false), simpleThenList, "Simple then list", true)
                .detail()
                .orElseThrow();
        final List<HistoryEntryDetail> children3 = detail3.group().orElseThrow().children();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, children3.get(0).detailLevel());
        assertEquals(
                Optional.of("history.detail.post-state-unavailable"),
                children3.get(0).degradationCode());
        assertEquals(HistoryAction.DetailLevel.FULL, children3.get(1).detailLevel());
    }

    // ---- Requirement 2: CPartForm (5.0-5.2 vs 5.3+) and CAliasForm (5.3+ vs 5.0-5.2 fail-closed) ----

    @Test
    void decodesPartFormOn50SubsetAnd53FullAndAliasFormOnlyOn53() {
        final PartSource partSource = new PartSource("PartHair", "Hair", new Grid(List.of()));
        final PartForm partBefore =
                new PartForm(partSource, "f1", 100, 1.0F, new FloatColor(1, 1, 1), new FloatColor(0, 0, 0));
        final PartForm partAfter =
                new PartForm(partSource, "f1", 200, 0.5F, new FloatColor(1, 0, 0), new FloatColor(0, 1, 0));

        // 5.0-5.2.03 subset: drawOrder only
        final HistoryEntryDetail part50 = new NativeHistoryDecoderRegistry()
                .decode(
                        partAndAliasResolver(false, false),
                        new ListEntry("Part 5.0", List.of(partAfter), List.of(partBefore), List.of(partAfter)),
                        "Part 5.0")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, part50.detailLevel());
        assertEquals(1, part50.changes().size());
        assertEquals("drawOrder", part50.changes().get(0).property().orElseThrow());
        assertEquals(
                CubismOperation.UPDATE_PART_PROPERTIES,
                NativeHistoryOperations.resolve(part50).operation());

        // 5.3.00+ full: drawOrder, opacity, multiplyColor, screenColor
        final HistoryEntryDetail part53 = new NativeHistoryDecoderRegistry()
                .decode(
                        partAndAliasResolver(true, true),
                        new ListEntry("Part 5.3", List.of(partAfter), List.of(partBefore), List.of(partAfter)),
                        "Part 5.3")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, part53.detailLevel());
        assertEquals(
                List.of("drawOrder", "opacity", "multiplyColor", "screenColor"),
                part53.changes().stream().map(c -> c.property().orElseThrow()).toList());

        // CAliasForm on 5.3.00+: decodes all 4 properties
        final AliasSource aliasSource = new AliasSource("Alias1", "Hair Alias", new Grid(List.of()));
        final AliasForm aliasBefore =
                new AliasForm(aliasSource, "a1", 50, 1.0F, new FloatColor(1, 1, 1), new FloatColor(0, 0, 0));
        final AliasForm aliasAfter =
                new AliasForm(aliasSource, "a1", 80, 0.25F, new FloatColor(0, 0, 1), new FloatColor(1, 1, 0));
        final HistoryEntryDetail alias53 = new NativeHistoryDecoderRegistry()
                .decode(
                        partAndAliasResolver(true, true),
                        new ListEntry("Alias 5.3", List.of(aliasAfter), List.of(aliasBefore), List.of(aliasAfter)),
                        "Alias 5.3")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, alias53.detailLevel());
        assertEquals("ALIAS", alias53.targets().get(0).type());
        assertEquals(Optional.of("Alias1"), alias53.targets().get(0).id());
        assertEquals(
                List.of("drawOrder", "opacity", "multiplyColor", "screenColor"),
                alias53.changes().stream().map(c -> c.property().orElseThrow()).toList());
        assertEquals(
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                NativeHistoryOperations.resolve(alias53).operation());

        // CAliasForm on 5.0-5.2.03 (alias selectors absent): fails closed without blocking PART
        final NativeHistoryDecodeResult alias50 = new NativeHistoryDecoderRegistry()
                .decode(
                        partAndAliasResolver(false, false),
                        new ListEntry("Alias 5.0", List.of(aliasAfter), List.of(aliasBefore), List.of(aliasAfter)),
                        "Alias 5.0");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, alias50.outcome());
    }

    // ---- Requirement 3: CParameterSource and CParameterGroup SimpleUndo snapshots ----

    @Test
    void decodesParameterSourceAndParameterGroupSnapshotsWithLiveFallbackAndWithholding() {
        final VerifiedMemberResolver resolver = parameterResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ParamSource beforeParam = new ParamSource("ParamAngleX", "Angle X", 0.0F, -30.0F, 30.0F, false);
        final ParamSource afterParam = new ParamSource("ParamAngleX", "Head Angle X", 5.0F, -45.0F, 45.0F, true);

        // With live target fallback (redo == null, livePostStateAllowed == true)
        final HistoryEntryDetail paramFull = registry.decode(
                        resolver, new SimpleEntry("Edit param", afterParam, beforeParam, null), "Edit param", true)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, paramFull.detailLevel());
        assertEquals("PARAMETER", paramFull.targets().get(0).type());
        assertEquals(Optional.of("ParamAngleX"), paramFull.targets().get(0).id());
        assertEquals(
                List.of("name", "defaultValue", "minValue", "maxValue", "repeat"),
                paramFull.changes().stream()
                        .map(c -> c.property().orElseThrow())
                        .toList());
        assertEquals(
                CubismOperation.UPDATE_PARAMETER_DEFINITION,
                NativeHistoryOperations.resolve(paramFull).operation());

        // With live target withheld (redo == null, livePostStateAllowed == false)
        final HistoryEntryDetail paramPartial = registry.decode(
                        resolver, new SimpleEntry("Edit param", afterParam, beforeParam, null), "Edit param", false)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, paramPartial.detailLevel());
        assertEquals(Optional.of("history.detail.post-state-unavailable"), paramPartial.degradationCode());
        assertEquals(Optional.of("ParamAngleX"), paramPartial.targets().get(0).id());

        // CParameterGroup name + labelColor
        final ParamGroup beforeGroup = new ParamGroup("ParamGroupHead", "Head", new LabelColor(new HostColor(1, 0, 0)));
        final ParamGroup afterGroup =
                new ParamGroup("ParamGroupHead", "Face Group", new LabelColor(new HostColor(0, 1, 0)));
        final HistoryEntryDetail groupDetail = registry.decode(
                        resolver, new SimpleEntry("Edit group", afterGroup, beforeGroup, null), "Edit group", true)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, groupDetail.detailLevel());
        assertEquals("PARAMETER_GROUP", groupDetail.targets().get(0).type());
        assertEquals(Optional.of("ParamGroupHead"), groupDetail.targets().get(0).id());
        assertEquals(
                List.of("name", "labelColor"),
                groupDetail.changes().stream()
                        .map(c -> c.property().orElseThrow())
                        .toList());
        assertEquals("#ff0000", groupDetail.changes().get(1).before().orElseThrow());
        assertEquals("#00ff00", groupDetail.changes().get(1).after().orElseThrow());
    }

    @Test
    void decodesAllExtendedParameterSourceFieldsIndividuallyAndTogether() {
        final VerifiedMemberResolver resolver = parameterResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ParamSource base = new ParamSource(
                "ParamAngleX",
                "Angle X",
                "Initial note",
                0.0F,
                -30.0F,
                30.0F,
                false,
                false,
                new GuidValue("group-guid-1"),
                2,
                0.01F);

        // Single-field: id
        final HistoryEntryDetail idEdit = decodeSimple(
                registry,
                resolver,
                base,
                new ParamSource(
                        "ParamAngleX2",
                        "Angle X",
                        "Initial note",
                        0.0F,
                        -30.0F,
                        30.0F,
                        false,
                        false,
                        new GuidValue("group-guid-1"),
                        2,
                        0.01F));
        assertSingleChange(idEdit, "PARAMETER", "id", "ParamAngleX", "ParamAngleX2");
        assertEquals(
                CubismOperation.UPDATE_PARAMETER_DEFINITION,
                NativeHistoryOperations.resolve(idEdit).operation());

        // Single-field: description (including null -> non-null and non-null -> empty)
        final HistoryEntryDetail descEdit = decodeSimple(
                registry,
                resolver,
                base,
                new ParamSource(
                        "ParamAngleX",
                        "Angle X",
                        "Updated note",
                        0.0F,
                        -30.0F,
                        30.0F,
                        false,
                        false,
                        new GuidValue("group-guid-1"),
                        2,
                        0.01F));
        assertSingleChange(descEdit, "PARAMETER", "description", "Initial note", "Updated note");
        assertEquals(
                CubismOperation.SET_PARAMETER_DESCRIPTION,
                NativeHistoryOperations.resolve(descEdit).operation());

        final ParamSource nullDesc =
                new ParamSource("ParamAngleX", "Angle X", null, 0.0F, -30.0F, 30.0F, false, false, null, 2, 0.01F);
        final ParamSource emptyDesc =
                new ParamSource("ParamAngleX", "Angle X", "", 0.0F, -30.0F, 30.0F, false, false, null, 2, 0.01F);
        final NativeHistoryDecodeResult nullVsEmptyDesc =
                registry.decode(resolver, new SimpleEntry("No-op", emptyDesc, nullDesc, emptyDesc), "No-op", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, nullVsEmptyDesc.outcome());

        // Single-field: combined (false -> true => COMBINE_PARAMETER, true -> false => UNCOMBINE_PARAMETER)
        final ParamSource combinedTrue = new ParamSource(
                "ParamAngleX",
                "Angle X",
                "Initial note",
                0.0F,
                -30.0F,
                30.0F,
                false,
                true,
                new GuidValue("group-guid-1"),
                2,
                0.01F);
        final HistoryEntryDetail combineEdit = decodeSimple(registry, resolver, base, combinedTrue);
        assertSingleChange(
                combineEdit,
                "PARAMETER",
                "combined",
                HistoryVocabulary.encodeBoolean(false),
                HistoryVocabulary.encodeBoolean(true));
        assertEquals(
                CubismOperation.COMBINE_PARAMETER,
                NativeHistoryOperations.resolve(combineEdit).operation());

        final HistoryEntryDetail uncombineEdit = decodeSimple(registry, resolver, combinedTrue, base);
        assertSingleChange(
                uncombineEdit,
                "PARAMETER",
                "combined",
                HistoryVocabulary.encodeBoolean(true),
                HistoryVocabulary.encodeBoolean(false));
        assertEquals(
                CubismOperation.UNCOMBINE_PARAMETER,
                NativeHistoryOperations.resolve(uncombineEdit).operation());

        // Single-field: parentGroupGuid (guid -> null and null -> guid)
        final ParamSource ungrouped = new ParamSource(
                "ParamAngleX", "Angle X", "Initial note", 0.0F, -30.0F, 30.0F, false, false, null, 2, 0.01F);
        final HistoryEntryDetail detachGroupEdit = decodeSimple(registry, resolver, base, ungrouped);
        assertSingleChange(detachGroupEdit, "PARAMETER", "parentGroupGuid", "group-guid-1", "");
        assertEquals(
                CubismOperation.MANAGE_PARAMETER_GROUPS,
                NativeHistoryOperations.resolve(detachGroupEdit).operation());

        // Single-field: decimalPlaces
        final HistoryEntryDetail decimalEdit = decodeSimple(
                registry,
                resolver,
                base,
                new ParamSource(
                        "ParamAngleX",
                        "Angle X",
                        "Initial note",
                        0.0F,
                        -30.0F,
                        30.0F,
                        false,
                        false,
                        new GuidValue("group-guid-1"),
                        3,
                        0.01F));
        assertSingleChange(decimalEdit, "PARAMETER", "decimalPlaces", "2", "3");
        assertEquals(
                CubismOperation.SET_PARAMETER_DECIMAL_PLACES,
                NativeHistoryOperations.resolve(decimalEdit).operation());

        // Single-field: snapEpsilon
        final HistoryEntryDetail snapEdit = decodeSimple(
                registry,
                resolver,
                base,
                new ParamSource(
                        "ParamAngleX",
                        "Angle X",
                        "Initial note",
                        0.0F,
                        -30.0F,
                        30.0F,
                        false,
                        false,
                        new GuidValue("group-guid-1"),
                        2,
                        0.25F));
        assertSingleChange(snapEdit, "PARAMETER", "snapEpsilon", "0.01", "0.25");
        assertEquals(
                CubismOperation.UPDATE_PARAMETER_DEFINITION,
                NativeHistoryOperations.resolve(snapEdit).operation());

        // Multi-field: all 11 fields changed simultaneously
        final ParamSource allChanged = new ParamSource(
                "ParamAngleY",
                "Angle Y",
                "Vertical angle",
                1.0F,
                -45.0F,
                45.0F,
                true,
                true,
                new GuidValue("group-guid-2"),
                4,
                0.5F);
        final HistoryEntryDetail allEdit = decodeSimple(registry, resolver, base, allChanged);
        assertEquals(HistoryAction.DetailLevel.FULL, allEdit.detailLevel());
        assertEquals(
                List.of(
                        "name",
                        "defaultValue",
                        "minValue",
                        "maxValue",
                        "repeat",
                        "id",
                        "description",
                        "combined",
                        "parentGroupGuid",
                        "decimalPlaces",
                        "snapEpsilon"),
                allEdit.changes().stream().map(c -> c.property().orElseThrow()).toList());
    }

    @Test
    void decodesAllExtendedParameterGroupFieldsAndDegradesWhenChildGuidsExceedsNodeLimit() {
        final VerifiedMemberResolver resolver = parameterResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ParamGroup base = new ParamGroup(
                "ParamGroupHead",
                "Head",
                "Head parameters",
                new LabelColor(new HostColor(1, 0, 0)),
                new GuidValue("parent-1"),
                List.of(new GuidValue("child-a"), new GuidValue("child-b")),
                true);

        // Single-field: id
        final HistoryEntryDetail idEdit = decodeSimple(
                registry,
                resolver,
                base,
                new ParamGroup(
                        "ParamGroupFace",
                        "Head",
                        "Head parameters",
                        new LabelColor(new HostColor(1, 0, 0)),
                        new GuidValue("parent-1"),
                        List.of(new GuidValue("child-a"), new GuidValue("child-b")),
                        true));
        assertSingleChange(idEdit, "PARAMETER_GROUP", "id", "ParamGroupHead", "ParamGroupFace");
        assertEquals(
                CubismOperation.MANAGE_PARAMETER_GROUPS,
                NativeHistoryOperations.resolve(idEdit).operation());

        // Single-field: description
        final HistoryEntryDetail descEdit = decodeSimple(
                registry,
                resolver,
                base,
                new ParamGroup(
                        "ParamGroupHead",
                        "Head",
                        "Updated head description",
                        new LabelColor(new HostColor(1, 0, 0)),
                        new GuidValue("parent-1"),
                        List.of(new GuidValue("child-a"), new GuidValue("child-b")),
                        true));
        assertSingleChange(descEdit, "PARAMETER_GROUP", "description", "Head parameters", "Updated head description");
        assertEquals(
                CubismOperation.SET_PARAMETER_GROUP_DESCRIPTION,
                NativeHistoryOperations.resolve(descEdit).operation());

        // Single-field: parentGroupGuid (guid -> null)
        final HistoryEntryDetail parentEdit = decodeSimple(
                registry,
                resolver,
                base,
                new ParamGroup(
                        "ParamGroupHead",
                        "Head",
                        "Head parameters",
                        new LabelColor(new HostColor(1, 0, 0)),
                        null,
                        List.of(new GuidValue("child-a"), new GuidValue("child-b")),
                        true));
        assertSingleChange(parentEdit, "PARAMETER_GROUP", "parentGroupGuid", "parent-1", "");
        assertEquals(
                CubismOperation.MANAGE_PARAMETER_GROUPS,
                NativeHistoryOperations.resolve(parentEdit).operation());

        // Single-field: childGuids reordering
        final HistoryEntryDetail reorderEdit = decodeSimple(
                registry,
                resolver,
                base,
                new ParamGroup(
                        "ParamGroupHead",
                        "Head",
                        "Head parameters",
                        new LabelColor(new HostColor(1, 0, 0)),
                        new GuidValue("parent-1"),
                        List.of(new GuidValue("child-b"), new GuidValue("child-a")),
                        true));
        assertSingleChange(reorderEdit, "PARAMETER_GROUP", "childGuids", "child-a,child-b", "child-b,child-a");
        assertEquals(
                CubismOperation.MANAGE_PARAMETER_GROUPS,
                NativeHistoryOperations.resolve(reorderEdit).operation());

        // Single-field: folderIsOpened
        final HistoryEntryDetail folderEdit = decodeSimple(
                registry,
                resolver,
                base,
                new ParamGroup(
                        "ParamGroupHead",
                        "Head",
                        "Head parameters",
                        new LabelColor(new HostColor(1, 0, 0)),
                        new GuidValue("parent-1"),
                        List.of(new GuidValue("child-a"), new GuidValue("child-b")),
                        false));
        assertSingleChange(
                folderEdit,
                "PARAMETER_GROUP",
                "folderIsOpened",
                HistoryVocabulary.encodeBoolean(true),
                HistoryVocabulary.encodeBoolean(false));
        assertEquals(
                CubismOperation.MANAGE_PARAMETER_GROUPS,
                NativeHistoryOperations.resolve(folderEdit).operation());

        // Multi-field: all 7 fields changed simultaneously
        final ParamGroup allChanged = new ParamGroup(
                "ParamGroupBody",
                "Body",
                "Body parameters",
                new LabelColor(new HostColor(0, 0, 1)),
                new GuidValue("parent-2"),
                List.of(new GuidValue("child-c")),
                false);
        final HistoryEntryDetail allEdit = decodeSimple(registry, resolver, base, allChanged);
        assertEquals(HistoryAction.DetailLevel.FULL, allEdit.detailLevel());
        assertEquals(
                List.of("name", "labelColor", "id", "description", "parentGroupGuid", "childGuids", "folderIsOpened"),
                allEdit.changes().stream().map(c -> c.property().orElseThrow()).toList());

        // Node-limit degradation when childGuids exceeds NativeHistoryDecodeContext.MAX_NODES (64)
        final List<GuidValue> oversized = new ArrayList<>();
        for (int i = 0; i < 65; i++) {
            oversized.add(new GuidValue("child-" + i));
        }
        final ParamGroup largeGroup = new ParamGroup(
                "ParamGroupHead",
                "Head",
                "Head parameters",
                new LabelColor(new HostColor(1, 0, 0)),
                new GuidValue("parent-1"),
                oversized,
                true);
        final HistoryEntryDetail truncated = decodeSimple(registry, resolver, base, largeGroup);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, truncated.detailLevel());
        assertEquals(Optional.of("history.detail.node-or-depth-limit"), truncated.degradationCode());
        assertEquals(1, truncated.changes().size());
        assertEquals(Optional.of("childGuids"), truncated.changes().get(0).property());

        // Regression: ~10 long UUIDs (< MAX_NODES=64, > MAX_STRING_LENGTH=256) where only the tail changes
        final List<GuidValue> tenLongBefore = new ArrayList<>();
        final List<GuidValue> tenLongTailChanged = new ArrayList<>();
        final List<GuidValue> tenLongHeadChanged = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            final String uuid = String.format("12345678-1234-1234-1234-1234567890%02d", i);
            tenLongBefore.add(new GuidValue(uuid));
            tenLongTailChanged.add(new GuidValue(i == 9 ? "ffffffff-ffff-ffff-ffff-ffffffffffff" : uuid));
            tenLongHeadChanged.add(new GuidValue(i == 0 ? "00000000-0000-0000-0000-000000000000" : uuid));
        }
        final ParamGroup longListBefore = new ParamGroup(
                "ParamGroupHead",
                "Head",
                "Head parameters",
                new LabelColor(new HostColor(1, 0, 0)),
                new GuidValue("parent-1"),
                tenLongBefore,
                true);
        final ParamGroup longListTailAfter = new ParamGroup(
                "ParamGroupHead",
                "Head",
                "Head parameters",
                new LabelColor(new HostColor(1, 0, 0)),
                new GuidValue("parent-1"),
                tenLongTailChanged,
                true);
        final HistoryEntryDetail tailEdit = decodeSimple(registry, resolver, longListBefore, longListTailAfter);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, tailEdit.detailLevel());
        assertEquals(Optional.of("history.detail.node-or-depth-limit"), tailEdit.degradationCode());

        // Prefix edit on >256-char childGuids must degrade to PARTIAL (never FULL with clipped tail)
        final ParamGroup longListHeadAfter = new ParamGroup(
                "ParamGroupHead",
                "Head",
                "Head parameters",
                new LabelColor(new HostColor(1, 0, 0)),
                new GuidValue("parent-1"),
                tenLongHeadChanged,
                true);
        final HistoryEntryDetail headEdit = decodeSimple(registry, resolver, longListBefore, longListHeadAfter);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, headEdit.detailLevel());
        assertEquals(Optional.of("history.detail.node-or-depth-limit"), headEdit.degradationCode());
        assertEquals(1, headEdit.changes().size());
        assertEquals(Optional.of("childGuids"), headEdit.changes().get(0).property());
        assertEquals(
                NativeHistoryDecodeContext.MAX_STRING_LENGTH,
                headEdit.changes().get(0).after().orElseThrow().length());

        // Null/empty entries within MAX_NODES and MAX_STRING_LENGTH must not emit bogus +N or degrade
        final List<GuidValue> withNullAndEmpty = new ArrayList<>();
        withNullAndEmpty.add(null);
        withNullAndEmpty.add(new GuidValue("  "));
        withNullAndEmpty.add(new GuidValue("child-a"));
        withNullAndEmpty.add(new GuidValue("child-z"));
        final ParamGroup sparseGroup = new ParamGroup(
                "ParamGroupHead",
                "Head",
                "Head parameters",
                new LabelColor(new HostColor(1, 0, 0)),
                new GuidValue("parent-1"),
                withNullAndEmpty,
                true);
        final HistoryEntryDetail sparseEdit = decodeSimple(registry, resolver, base, sparseGroup);
        assertSingleChange(sparseEdit, "PARAMETER_GROUP", "childGuids", "child-a,child-b", "child-a,child-z");
    }

    @Test
    void degradesWhenOverlongDescriptionIsTruncatedBeyondMaxStringLength() {
        final VerifiedMemberResolver resolver = parameterResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final String sharedPrefix = "a".repeat(NativeHistoryDecodeContext.MAX_STRING_LENGTH);

        // Parameter description: edit only past char 256 must NOT become NO_CHANGE
        final ParamSource paramBefore = new ParamSource(
                "ParamAngleX", "Angle X", sharedPrefix + "-before", 0.0F, -30.0F, 30.0F, false, false, null, 2, 0.01F);
        final ParamSource paramTailAfter = new ParamSource(
                "ParamAngleX", "Angle X", sharedPrefix + "-after", 0.0F, -30.0F, 30.0F, false, false, null, 2, 0.01F);
        final HistoryEntryDetail paramTail = decodeSimple(registry, resolver, paramBefore, paramTailAfter);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, paramTail.detailLevel());
        assertEquals(Optional.of("history.detail.node-or-depth-limit"), paramTail.degradationCode());

        // Parameter description: edit before char 256 with >256-char text must report PARTIAL, not FULL
        final ParamSource paramHeadAfter = new ParamSource(
                "ParamAngleX",
                "Angle X",
                "b" + sharedPrefix.substring(1) + "-after",
                0.0F,
                -30.0F,
                30.0F,
                false,
                false,
                null,
                2,
                0.01F);
        final HistoryEntryDetail paramHead = decodeSimple(registry, resolver, paramBefore, paramHeadAfter);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, paramHead.detailLevel());
        assertEquals(Optional.of("history.detail.node-or-depth-limit"), paramHead.degradationCode());
        assertEquals(1, paramHead.changes().size());
        assertEquals(Optional.of("description"), paramHead.changes().get(0).property());
        assertEquals(
                NativeHistoryDecodeContext.MAX_STRING_LENGTH,
                paramHead.changes().get(0).before().orElseThrow().length());
        assertEquals(
                NativeHistoryDecodeContext.MAX_STRING_LENGTH,
                paramHead.changes().get(0).after().orElseThrow().length());

        // ParameterGroup description: edit only past char 256 must degrade to PARTIAL
        final ParamGroup groupBefore = new ParamGroup(
                "ParamGroupHead",
                "Head",
                sharedPrefix + "-v1",
                new LabelColor(new HostColor(1, 0, 0)),
                null,
                List.of(),
                true);
        final ParamGroup groupAfter = new ParamGroup(
                "ParamGroupHead",
                "Head",
                sharedPrefix + "-v2",
                new LabelColor(new HostColor(1, 0, 0)),
                null,
                List.of(),
                true);
        final HistoryEntryDetail groupTail = decodeSimple(registry, resolver, groupBefore, groupAfter);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, groupTail.detailLevel());
        assertEquals(Optional.of("history.detail.node-or-depth-limit"), groupTail.degradationCode());
    }

    @Test
    void failsClosedOnInvalidDecimalPlacesAndNonStringIdOrGuidValues() {
        final VerifiedMemberResolver resolver = rawParameterResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final RawParamSource valid = new RawParamSource(
                new RawValue("ParamAngleX"), "Angle X", "", 0.0F, -30.0F, 30.0F, false, false, null, 2, 0.01F);

        // Non-finite, fractional, and out-of-range Long values for compareInt
        for (final Object badInt : List.of(
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Float.NEGATIVE_INFINITY,
                2.5D,
                1.25F,
                (long) Integer.MAX_VALUE + 1L,
                (long) Integer.MIN_VALUE - 1L)) {
            final RawParamSource invalidDecimal = new RawParamSource(
                    new RawValue("ParamAngleX"), "Angle X", "", 0.0F, -30.0F, 30.0F, false, false, null, badInt, 0.01F);
            final HistoryEntryDetail detail = decodeSimple(registry, resolver, valid, invalidDecimal);
            assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel(), "badInt=" + badInt);
            assertEquals(Optional.of("history.value-codec-unavailable"), detail.degradationCode(), "badInt=" + badInt);
            assertTrue(detail.changes().isEmpty(), "badInt=" + badInt);
        }

        // Non-String id.value on before snapshot fails closed with value-codec-unavailable
        final RawParamSource nonStringId = new RawParamSource(
                new RawValue(12345), "Angle X", "", 0.0F, -30.0F, 30.0F, false, false, null, 2, 0.01F);
        final HistoryEntryDetail idDetail = decodeSimple(registry, resolver, nonStringId, valid);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, idDetail.detailLevel());
        assertEquals(Optional.of("history.value-codec-unavailable"), idDetail.degradationCode());

        // Non-String guid.value on parentGroupGuid fails closed with value-codec-unavailable
        final RawParamSource nonStringGuid = new RawParamSource(
                new RawValue("ParamAngleX"),
                "Angle X",
                "",
                0.0F,
                -30.0F,
                30.0F,
                false,
                false,
                new RawValue(999),
                2,
                0.01F);
        final HistoryEntryDetail guidDetail = decodeSimple(registry, resolver, valid, nonStringGuid);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, guidDetail.detailLevel());
        assertEquals(Optional.of("history.value-codec-unavailable"), guidDetail.degradationCode());

        // Non-enum or null paramType fails closed with value-codec-unavailable
        final RawParamSource invalidParamType = new RawParamSource(
                new RawValue("ParamAngleX"),
                "Angle X",
                "",
                0.0F,
                -30.0F,
                30.0F,
                false,
                false,
                null,
                2,
                0.01F,
                "NOT_AN_ENUM");
        final HistoryEntryDetail paramTypeDetail = decodeSimple(registry, resolver, valid, invalidParamType);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, paramTypeDetail.detailLevel());
        assertEquals(Optional.of("history.value-codec-unavailable"), paramTypeDetail.degradationCode());

        // Single-field paramType change (NORMAL -> MORPH_TARGET) and unchanged NO_CHANGE
        final VerifiedMemberResolver paramResolver = parameterResolver();
        final ParamSource normalParam = new ParamSource(
                "ParamAngleX",
                "Angle X",
                "",
                0.0F,
                -30.0F,
                30.0F,
                false,
                false,
                null,
                2,
                0.01F,
                ParamTypeDouble.NORMAL);
        final ParamSource morphParam = new ParamSource(
                "ParamAngleX",
                "Angle X",
                "",
                0.0F,
                -30.0F,
                30.0F,
                false,
                false,
                null,
                2,
                0.01F,
                ParamTypeDouble.MORPH_TARGET);
        final HistoryEntryDetail paramTypeChanged = decodeSimple(registry, paramResolver, normalParam, morphParam);
        assertEquals(HistoryAction.DetailLevel.FULL, paramTypeChanged.detailLevel());
        assertEquals(1, paramTypeChanged.changes().size());
        assertEquals(Optional.of("paramType"), paramTypeChanged.changes().get(0).property());
        assertEquals(
                Optional.of("@hv:ENUM_PARAM_TYPE_NORMAL"),
                paramTypeChanged.changes().get(0).before());
        assertEquals(
                Optional.of("@hv:ENUM_PARAM_TYPE_MORPH_TARGET"),
                paramTypeChanged.changes().get(0).after());
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_PARAMETER_DEFINITION, Optional.of("ParamAngleX")),
                NativeHistoryOperations.resolve(paramTypeChanged));

        // Same-leaf compound mutation: paramType + name + defaultValue -> UPDATE_PARAMETER_DEFINITION
        final ParamSource compoundParam = new ParamSource(
                "ParamAngleX",
                "Angle X Blend",
                "",
                0.5F,
                -30.0F,
                30.0F,
                false,
                false,
                null,
                2,
                0.01F,
                ParamTypeDouble.MORPH_TARGET);
        final HistoryEntryDetail compoundParamDetail =
                decodeSimple(registry, paramResolver, normalParam, compoundParam);
        assertEquals(HistoryAction.DetailLevel.FULL, compoundParamDetail.detailLevel());
        assertEquals(
                Set.of("name", "defaultValue", "paramType"),
                compoundParamDetail.changes().stream()
                        .map(c -> c.property().orElseThrow())
                        .collect(java.util.stream.Collectors.toSet()));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_PARAMETER_DEFINITION, Optional.of("ParamAngleX")),
                NativeHistoryOperations.resolve(compoundParamDetail));

        final SimpleEntry noChangeEntry = new SimpleEntry("NoOp Param", normalParam, normalParam, normalParam);
        final NativeHistoryDecodeResult noChangeRes = registry.decode(paramResolver, noChangeEntry, "NoOp Param", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, noChangeRes.outcome());

        // Non-String guid.value inside childGuids fails closed with value-codec-unavailable
        final RawParamGroup validGroup = new RawParamGroup(
                new RawValue("Group1"),
                "Group 1",
                "",
                new LabelColor(new HostColor(1, 0, 0)),
                null,
                List.of(new RawValue("child-a")),
                true);
        final RawParamGroup badChildGroup = new RawParamGroup(
                new RawValue("Group1"),
                "Group 1",
                "",
                new LabelColor(new HostColor(1, 0, 0)),
                null,
                List.of(new RawValue(42)),
                true);
        final HistoryEntryDetail childGuidDetail = decodeSimple(registry, resolver, validGroup, badChildGroup);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, childGuidDetail.detailLevel());
        assertEquals(Optional.of("history.value-codec-unavailable"), childGuidDetail.degradationCode());
    }

    private static HistoryEntryDetail decodeSimple(
            final NativeHistoryDecoderRegistry registry,
            final VerifiedMemberResolver resolver,
            final Object before,
            final Object after) {
        final NativeHistoryDecodeResult result =
                registry.decode(resolver, new SimpleEntry("Edit", after, before, after), "Edit", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        return result.detail().orElseThrow();
    }

    private static void assertSingleChange(
            final HistoryEntryDetail detail,
            final String targetType,
            final String property,
            final String before,
            final String after) {
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals(Optional.empty(), detail.degradationCode());
        assertEquals(targetType, detail.targets().get(0).type());
        assertEquals(1, detail.changes().size());
        final HistoryChange change = detail.changes().get(0);
        assertEquals(Optional.of(property), change.property());
        assertEquals(Optional.of(before), change.before());
        assertEquals(Optional.of(after), change.after());
    }

    // ---- Requirement 4: All 12 domain families (14 target rules) produce FULL before/after summaries ----

    @Test
    void decodesAllTwelveDomainFamiliesWithBeforeAndAfterSnapshotsAsFull() {
        final VerifiedMemberResolver resolver = allDomainResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final ControllableOwner owner = new ControllableOwner("ArtMesh1", "Face");

        final List<DomainCase> cases = List.of(
                new DomainCase(
                        "PHYSICS_SETTINGS", new PhysicsSet(30, List.of("a")), new PhysicsSet(60, List.of("a", "b"))),
                new DomainCase(
                        "PHYSICS_SETTINGS",
                        new PhysicsSource("Phys1", "Hair", true, 10.0F, List.of("i1"), List.of("o1"), List.of("v1")),
                        new PhysicsSource(
                                "Phys1", "Hair2", false, 20.0F, List.of("i1", "i2"), List.of("o1"), List.of("v1"))),
                new DomainCase("MOTION_SYNC", new MotionSyncSet(List.of("s1")), new MotionSyncSet(List.of("s1", "s2"))),
                new DomainCase(
                        "MOTION_SYNC",
                        new MotionSyncSource("Ms1", "LipSync", false),
                        new MotionSyncSource("Ms1", "LipSync2", true)),
                new DomainCase(
                        "EFFECT_PARAMETER_GROUPS",
                        new EffectGroups(Map.of("eye", List.of("p1"))),
                        new EffectGroups(Map.of("eye", List.of("p1"), "mouth", List.of("p2")))),
                new DomainCase(
                        "DEFORM_PATH",
                        new ControllerExt(owner, List.of("p1"), List.of("c1"), 1, false),
                        new ControllerExt(owner, List.of("p1", "p2"), List.of("c1"), 2, true)),
                new DomainCase(
                        "BLEND_SHAPE_BINDING",
                        new MorphTargetSet(owner, List.of("m1")),
                        new MorphTargetSet(owner, List.of("m1", "m2"))),
                new DomainCase("BLEND_SHAPE_KEYFORM", new MorphTarget(owner, 0.25F), new MorphTarget(owner, 0.75F)),
                new DomainCase(
                        "AUTO_YURE",
                        new AutoYureExt(owner, Map.of("p1", "cfg1")),
                        new AutoYureExt(owner, Map.of("p1", "cfg1", "p2", "cfg2"))),
                new DomainCase(
                        "ROTATE_3D",
                        new Rotate3DExt(owner, 1.0F, 2.0F, 0.0F, 0.0F, 0.5F, 30.0F, 30.0F, 0.0F, false, false, false),
                        new Rotate3DExt(owner, 5.0F, 6.0F, 1.0F, 1.0F, 0.8F, 45.0F, 45.0F, 2.0F, true, true, false)),
                new DomainCase(
                        "ANIMATION_DOCUMENT",
                        new AnimDoc("AnimA", List.of("sc1")),
                        new AnimDoc("AnimB", List.of("sc1", "sc2"))),
                new DomainCase(
                        "ANIMATION_SCENE",
                        new AnimScene("sc-1", "Scene1", "idle", false, 0, true, false),
                        new AnimScene("sc-1", "Scene2", "walk", true, 12, true, true)),
                new DomainCase(
                        "ANIMATION_TRACK",
                        new ModelAnimTrack("trk-1", "Track1", 0, 120, true, false, true, false, new int[] {0, 30}),
                        new ModelAnimTrack("trk-1", "Track1", 10, 240, true, true, true, true, new int[] {0, 30, 60})),
                new DomainCase(
                        "ANIMATION_ATTRIBUTE",
                        new FloatAnimAttr("attr-1", "Opacity", true, true, new int[] {0}),
                        new FloatAnimAttr("attr-1", "Opacity", false, true, new int[] {0, 15})));

        for (final DomainCase testCase : cases) {
            final SimpleEntry entry =
                    new SimpleEntry("Edit " + testCase.expectedType(), testCase.after(), testCase.before(), null);
            final HistoryEntryDetail detail = registry.decode(resolver, entry, "Edit " + testCase.expectedType(), true)
                    .detail()
                    .orElseThrow(() -> new AssertionError("Expected decoded detail for " + testCase.expectedType()));
            assertEquals(
                    HistoryAction.DetailLevel.FULL,
                    detail.detailLevel(),
                    "Expected FULL for " + testCase.expectedType() + ", degradation=" + detail.degradationCode());
            assertEquals(
                    Optional.empty(),
                    detail.degradationCode(),
                    "Unexpected degradation for " + testCase.expectedType());
            assertEquals(testCase.expectedType(), detail.targets().get(0).type());
            final HistoryChange change = detail.changes().get(0);
            assertTrue(change.before().isPresent(), "Expected before summary for " + testCase.expectedType());
            assertTrue(change.after().isPresent(), "Expected after summary for " + testCase.expectedType());
            final String beforeSummary = change.before().orElseThrow();
            final String afterSummary = change.after().orElseThrow();
            assertNotEquals(
                    beforeSummary,
                    afterSummary,
                    "Expected distinct before/after summaries for " + testCase.expectedType());
            assertTrue(
                    beforeSummary.length() <= NativeHistoryDecodeContext.MAX_STRING_LENGTH,
                    "Before summary exceeded MAX_STRING_LENGTH for " + testCase.expectedType());
            assertTrue(
                    afterSummary.length() <= NativeHistoryDecodeContext.MAX_STRING_LENGTH,
                    "After summary exceeded MAX_STRING_LENGTH for " + testCase.expectedType());
            assertTrue(
                    HistoryVocabulary.standard().parseValueToken(beforeSummary).isPresent(),
                    "Before summary is not a valid @hv: value token for "
                            + testCase.expectedType()
                            + ": "
                            + beforeSummary);
            assertTrue(
                    HistoryVocabulary.standard().parseValueToken(afterSummary).isPresent(),
                    "After summary is not a valid @hv: value token for "
                            + testCase.expectedType()
                            + ": "
                            + afterSummary);
        }
    }

    private static StaticSelector cls(final String alias, final Class<?> target) {
        return StaticSelector.classSelector(alias, internal(target));
    }

    private record DomainCase(String expectedType, Object before, Object after) {}

    // ---- Test doubles & resolvers ----

    private static VerifiedMemberResolver partAndAliasResolver(
            final boolean includePart53, final boolean includeAlias) {
        final List<StaticSelector> selectors = new ArrayList<>();
        selectors.add(cls("cubism.editor-history.semantic.group.class", GroupEntry.class));
        selectors.add(
                method("cubism.editor-history.semantic.group.edits", GroupEntry.class, "edits", desc(List.class)));
        selectors.add(method("cubism.editor-history.semantic.group.count", GroupEntry.class, "count", "()I"));
        selectors.add(method(
                "cubism.editor-history.entry.presentation-name",
                UndoEntry.class,
                "presentationName",
                desc(String.class)));
        selectors.add(cls("cubism.editor-history.semantic.simple.class", SimpleEntry.class));
        selectors.add(method(
                "cubism.editor-history.semantic.simple.target", SimpleEntry.class, "target", desc(Object.class)));
        selectors.add(
                method("cubism.editor-history.semantic.simple.undo", SimpleEntry.class, "undo", desc(Object.class)));
        selectors.add(
                method("cubism.editor-history.semantic.simple.redo", SimpleEntry.class, "redo", desc(Object.class)));
        selectors.add(cls("cubism.editor-history.semantic.list.class", ListEntry.class));
        selectors.add(
                method("cubism.editor-history.semantic.list.target", ListEntry.class, "target", desc(List.class)));
        selectors.add(method("cubism.editor-history.semantic.list.undo", ListEntry.class, "undo", desc(List.class)));
        selectors.add(method("cubism.editor-history.semantic.list.redo", ListEntry.class, "redo", desc(List.class)));

        // Shared form context
        selectors.add(
                method("cubism.editor-history.semantic.form.guid", BaseForm.class, "guid", desc(GuidValue.class)));
        selectors.add(method("cubism.editor-model.form-guid.value", GuidValue.class, "value", desc(String.class)));
        selectors.add(method("cubism.editor-model.float-color.red", FloatColor.class, "r", "()F"));
        selectors.add(method("cubism.editor-model.float-color.green", FloatColor.class, "g", "()F"));
        selectors.add(method("cubism.editor-model.float-color.blue", FloatColor.class, "b", "()F"));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable-source.id", BaseSource.class, "id", desc(IdValue.class)));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable-source.local-name",
                BaseSource.class,
                "name",
                desc(String.class)));
        selectors.add(method("cubism.editor-model.id.value", IdValue.class, "value", desc(String.class)));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable.keyform-grid", BaseSource.class, "grid", desc(Grid.class)));
        selectors.add(method("cubism.editor-model.keyform-grid.bindings", Grid.class, "bindings", desc(List.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-grid.forms-for-guid",
                Grid.class,
                "formsFor",
                "(" + internal(GuidValue.class) + ")" + internal(List.class)));
        selectors.add(cls("cubism.editor-history.semantic.keyform-on-grid.class", Object.class));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-on-grid.access-key",
                Object.class,
                "toString",
                desc(String.class)));
        selectors.add(cls("cubism.editor-history.semantic.keyform-access-key.class", Object.class));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-access-key.coordinates",
                Object.class,
                "toString",
                desc(String.class)));
        selectors.add(cls("cubism.editor-history.semantic.key-on-parameter.class", Object.class));
        selectors.add(method(
                "cubism.editor-history.semantic.key-on-parameter.binding",
                Object.class,
                "toString",
                desc(String.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.key-on-parameter.value", Object.class, "toString", desc(String.class)));
        selectors.add(cls("cubism.editor-model.keyform-binding.class", Object.class));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-binding.parameter",
                Object.class,
                "toString",
                desc(String.class)));
        selectors.add(method("cubism.editor-model.parameter-source.id", ParamSource.class, "id", desc(IdValue.class)));
        selectors.add(
                method("cubism.editor-model.parameter-source.name", ParamSource.class, "name", desc(String.class)));

        // PART form (all versions)
        selectors.add(cls("cubism.editor-model.part-form.class", PartForm.class));
        selectors.add(method(
                "cubism.editor-history.semantic.part-form.source", PartForm.class, "source", desc(PartSource.class)));
        selectors.add(method("cubism.editor-model.part-form.draw-order", PartForm.class, "drawOrder", "()I"));
        selectors.add(cls("cubism.editor-model.part-source.class", PartSource.class));
        selectors.add(
                method("cubism.editor-model.part-source.id", PartSource.class, "partId", desc(PartIdValue.class)));
        selectors.add(method("cubism.editor-model.part-id.value", PartIdValue.class, "value", desc(String.class)));

        if (includePart53) {
            selectors.add(method("cubism.editor-model.part-form.opacity", PartForm.class, "opacity", "()F"));
            selectors.add(method(
                    "cubism.editor-model.part-form.multiply-color",
                    PartForm.class,
                    "multiplyColor",
                    desc(FloatColor.class)));
            selectors.add(method(
                    "cubism.editor-model.part-form.screen-color",
                    PartForm.class,
                    "screenColor",
                    desc(FloatColor.class)));
        }
        if (includeAlias) {
            selectors.add(cls("cubism.editor-model.alias-form.class", AliasForm.class));
            selectors.add(method(
                    "cubism.editor-history.semantic.alias-form.source",
                    AliasForm.class,
                    "source",
                    desc(AliasSource.class)));
            selectors.add(method("cubism.editor-model.alias-form.draw-order", AliasForm.class, "drawOrder", "()I"));
            selectors.add(method("cubism.editor-model.alias-form.opacity", AliasForm.class, "opacity", "()F"));
            selectors.add(method(
                    "cubism.editor-model.alias-form.multiply-color",
                    AliasForm.class,
                    "multiplyColor",
                    desc(FloatColor.class)));
            selectors.add(method(
                    "cubism.editor-model.alias-form.screen-color",
                    AliasForm.class,
                    "screenColor",
                    desc(FloatColor.class)));
            selectors.add(cls("cubism.editor-model.alias-source.class", AliasSource.class));
        }

        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                selectors,
                HistoryListFormParameterDomainDecodingTest.class.getClassLoader());
    }

    private static VerifiedMemberResolver parameterResolver() {
        final List<StaticSelector> selectors = List.of(
                cls("cubism.editor-history.semantic.simple.class", SimpleEntry.class),
                method("cubism.editor-history.semantic.simple.target", SimpleEntry.class, "target", desc(Object.class)),
                method("cubism.editor-history.semantic.simple.undo", SimpleEntry.class, "undo", desc(Object.class)),
                method("cubism.editor-history.semantic.simple.redo", SimpleEntry.class, "redo", desc(Object.class)),
                method("cubism.editor-model.id.value", IdValue.class, "value", desc(String.class)),
                method("cubism.editor-model.guid.value", GuidValue.class, "value", desc(String.class)),
                cls("cubism.editor-model.parameter-source.class", ParamSource.class),
                method("cubism.editor-model.parameter-source.id", ParamSource.class, "id", desc(IdValue.class)),
                method("cubism.editor-model.parameter-source.name", ParamSource.class, "name", desc(String.class)),
                method(
                        "cubism.editor-model.parameter-source.description",
                        ParamSource.class,
                        "description",
                        desc(String.class)),
                method("cubism.editor-model.parameter-source.default", ParamSource.class, "defaultValue", "()F"),
                method("cubism.editor-model.parameter-source.minimum", ParamSource.class, "minValue", "()F"),
                method("cubism.editor-model.parameter-source.maximum", ParamSource.class, "maxValue", "()F"),
                method("cubism.editor-model.parameter-source.repeat", ParamSource.class, "repeat", "()Z"),
                method("cubism.editor-model.parameter-source.combined", ParamSource.class, "combined", "()Z"),
                method(
                        "cubism.editor-model.parameter-source.parent-group-guid",
                        ParamSource.class,
                        "parentGroupGuid",
                        desc(GuidValue.class)),
                method(
                        "cubism.editor-model.parameter-source.decimal-places",
                        ParamSource.class,
                        "decimalPlaces",
                        "()I"),
                method("cubism.editor-model.parameter-source.snap-epsilon", ParamSource.class, "snapEpsilon", "()F"),
                method(
                        "cubism.editor-model.parameter-source.param-type",
                        ParamSource.class,
                        "paramType",
                        desc(ParamTypeDouble.class)),
                cls("cubism.editor-model.parameter-group.class", ParamGroup.class),
                method("cubism.editor-model.parameter-group.id", ParamGroup.class, "id", desc(IdValue.class)),
                method("cubism.editor-model.parameter-group.name", ParamGroup.class, "name", desc(String.class)),
                method(
                        "cubism.editor-model.parameter-group.description",
                        ParamGroup.class,
                        "description",
                        desc(String.class)),
                method(
                        "cubism.editor-model.parameter-group.label-color",
                        ParamGroup.class,
                        "labelColor",
                        desc(LabelColor.class)),
                method(
                        "cubism.editor-model.parameter-group.parent-group-guid",
                        ParamGroup.class,
                        "parentGroupGuid",
                        desc(GuidValue.class)),
                method(
                        "cubism.editor-model.parameter-group.child-guids",
                        ParamGroup.class,
                        "childGuids",
                        desc(List.class)),
                method(
                        "cubism.editor-model.parameter-group.folder-is-opened",
                        ParamGroup.class,
                        "folderIsOpened",
                        "()Z"),
                method("cubism.editor-model.label-color.color", LabelColor.class, "color", desc(HostColor.class)),
                method("cubism.editor-model.color.red", HostColor.class, "r", "()F"),
                method("cubism.editor-model.color.green", HostColor.class, "g", "()F"),
                method("cubism.editor-model.color.blue", HostColor.class, "b", "()F"));
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                selectors,
                HistoryListFormParameterDomainDecodingTest.class.getClassLoader());
    }

    private static VerifiedMemberResolver rawParameterResolver() {
        final List<StaticSelector> selectors = List.of(
                cls("cubism.editor-history.semantic.simple.class", SimpleEntry.class),
                method("cubism.editor-history.semantic.simple.target", SimpleEntry.class, "target", desc(Object.class)),
                method("cubism.editor-history.semantic.simple.undo", SimpleEntry.class, "undo", desc(Object.class)),
                method("cubism.editor-history.semantic.simple.redo", SimpleEntry.class, "redo", desc(Object.class)),
                method("cubism.editor-model.id.value", RawValue.class, "value", desc(Object.class)),
                method("cubism.editor-model.guid.value", RawValue.class, "value", desc(Object.class)),
                cls("cubism.editor-model.parameter-source.class", RawParamSource.class),
                method("cubism.editor-model.parameter-source.id", RawParamSource.class, "id", desc(RawValue.class)),
                method("cubism.editor-model.parameter-source.name", RawParamSource.class, "name", desc(String.class)),
                method(
                        "cubism.editor-model.parameter-source.description",
                        RawParamSource.class,
                        "description",
                        desc(String.class)),
                method("cubism.editor-model.parameter-source.default", RawParamSource.class, "defaultValue", "()F"),
                method("cubism.editor-model.parameter-source.minimum", RawParamSource.class, "minValue", "()F"),
                method("cubism.editor-model.parameter-source.maximum", RawParamSource.class, "maxValue", "()F"),
                method("cubism.editor-model.parameter-source.repeat", RawParamSource.class, "repeat", "()Z"),
                method("cubism.editor-model.parameter-source.combined", RawParamSource.class, "combined", "()Z"),
                method(
                        "cubism.editor-model.parameter-source.parent-group-guid",
                        RawParamSource.class,
                        "parentGroupGuid",
                        desc(RawValue.class)),
                method(
                        "cubism.editor-model.parameter-source.decimal-places",
                        RawParamSource.class,
                        "decimalPlaces",
                        desc(Object.class)),
                method("cubism.editor-model.parameter-source.snap-epsilon", RawParamSource.class, "snapEpsilon", "()F"),
                method(
                        "cubism.editor-model.parameter-source.param-type",
                        RawParamSource.class,
                        "paramType",
                        desc(Object.class)),
                cls("cubism.editor-model.parameter-group.class", RawParamGroup.class),
                method("cubism.editor-model.parameter-group.id", RawParamGroup.class, "id", desc(RawValue.class)),
                method("cubism.editor-model.parameter-group.name", RawParamGroup.class, "name", desc(String.class)),
                method(
                        "cubism.editor-model.parameter-group.description",
                        RawParamGroup.class,
                        "description",
                        desc(String.class)),
                method(
                        "cubism.editor-model.parameter-group.label-color",
                        RawParamGroup.class,
                        "labelColor",
                        desc(LabelColor.class)),
                method(
                        "cubism.editor-model.parameter-group.parent-group-guid",
                        RawParamGroup.class,
                        "parentGroupGuid",
                        desc(RawValue.class)),
                method(
                        "cubism.editor-model.parameter-group.child-guids",
                        RawParamGroup.class,
                        "childGuids",
                        desc(List.class)),
                method(
                        "cubism.editor-model.parameter-group.folder-is-opened",
                        RawParamGroup.class,
                        "folderIsOpened",
                        "()Z"),
                method("cubism.editor-model.label-color.color", LabelColor.class, "color", desc(HostColor.class)),
                method("cubism.editor-model.color.red", HostColor.class, "r", "()F"),
                method("cubism.editor-model.color.green", HostColor.class, "g", "()F"),
                method("cubism.editor-model.color.blue", HostColor.class, "b", "()F"));
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                selectors,
                HistoryListFormParameterDomainDecodingTest.class.getClassLoader());
    }

    private static VerifiedMemberResolver allDomainResolver() {
        final List<StaticSelector> selectors = List.of(
                cls("cubism.editor-history.semantic.simple.class", SimpleEntry.class),
                method("cubism.editor-history.semantic.simple.target", SimpleEntry.class, "target", desc(Object.class)),
                method("cubism.editor-history.semantic.simple.undo", SimpleEntry.class, "undo", desc(Object.class)),
                method("cubism.editor-history.semantic.simple.redo", SimpleEntry.class, "redo", desc(Object.class)),
                method("cubism.editor-model.id.value", IdValue.class, "value", desc(String.class)),
                method("cubism.editor-model.guid.value", GuidValue.class, "value", desc(String.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.id",
                        ControllableOwner.class,
                        "id",
                        desc(IdValue.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.local-name",
                        ControllableOwner.class,
                        "name",
                        desc(String.class)),
                method(
                        "cubism.editor-model.editable-mesh-extension.owner",
                        OwnedExt.class,
                        "owner",
                        desc(ControllableOwner.class)),
                // Physics
                cls("cubism.editor-model.physics-settings-source-set.class", PhysicsSet.class),
                method(
                        "cubism.editor-model.physics-settings-source-set.setting-fps",
                        PhysicsSet.class,
                        "fps",
                        desc(Integer.class)),
                method(
                        "cubism.editor-model.physics-settings-source-set.sources",
                        PhysicsSet.class,
                        "sources",
                        desc(List.class)),
                cls("cubism.editor-model.physics-settings-source.class", PhysicsSource.class),
                method(
                        "cubism.editor-model.physics-settings-source.id",
                        PhysicsSource.class,
                        "id",
                        desc(IdValue.class)),
                method(
                        "cubism.editor-model.physics-settings-source.name",
                        PhysicsSource.class,
                        "name",
                        desc(String.class)),
                method("cubism.editor-model.physics-settings-source.enable", PhysicsSource.class, "enable", "()Z"),
                method(
                        "cubism.editor-model.physics-settings-source.total-angle",
                        PhysicsSource.class,
                        "totalAngle",
                        "()F"),
                method(
                        "cubism.editor-model.physics-settings-source.inputs",
                        PhysicsSource.class,
                        "inputs",
                        desc(List.class)),
                method(
                        "cubism.editor-model.physics-settings-source.outputs",
                        PhysicsSource.class,
                        "outputs",
                        desc(List.class)),
                method(
                        "cubism.editor-model.physics-settings-source.vertices",
                        PhysicsSource.class,
                        "vertices",
                        desc(List.class)),
                // MotionSync
                cls("cubism.editor-model.motion-sync-set.class", MotionSyncSet.class),
                method("cubism.editor-model.motion-sync-set.sources", MotionSyncSet.class, "sources", desc(List.class)),
                cls("cubism.editor-model.motion-sync-source.class", MotionSyncSource.class),
                method("cubism.editor-model.motion-sync-source.id", MotionSyncSource.class, "id", desc(IdValue.class)),
                method(
                        "cubism.editor-model.motion-sync-source.name",
                        MotionSyncSource.class,
                        "name",
                        desc(String.class)),
                method(
                        "cubism.editor-model.motion-sync-source.check-ready-for-analyze",
                        MotionSyncSource.class,
                        "ready",
                        "()Z"),
                // EffectParameterGroups
                cls("cubism.editor-model.effect-parameter-groups.class", EffectGroups.class),
                method(
                        "cubism.editor-model.effect-parameter-groups.groups",
                        EffectGroups.class,
                        "groups",
                        desc(Map.class)),
                // DeformPath
                cls("cubism.editor-model.controller-extension.class", ControllerExt.class),
                method(
                        "cubism.editor-model.controller-extension.control-points",
                        ControllerExt.class,
                        "points",
                        desc(List.class)),
                method(
                        "cubism.editor-model.controller-extension.control-curves",
                        ControllerExt.class,
                        "curves",
                        desc(List.class)),
                method("cubism.editor-model.controller-extension.edit-level", ControllerExt.class, "editLevel", "()I"),
                method("cubism.editor-model.controller-extension.locking", ControllerExt.class, "locking", "()Z"),
                // BlendShape
                cls("cubism.editor-model.morph-target-set.class", MorphTargetSet.class),
                method(
                        "cubism.editor-model.morph-target-set.owner",
                        MorphTargetSet.class,
                        "owner",
                        desc(ControllableOwner.class)),
                method(
                        "cubism.editor-model.morph-target-set.morph-targets",
                        MorphTargetSet.class,
                        "morphTargets",
                        desc(List.class)),
                cls("cubism.editor-model.morph-target.class", MorphTarget.class),
                method(
                        "cubism.editor-model.morph-target.owner",
                        MorphTarget.class,
                        "owner",
                        desc(ControllableOwner.class)),
                method("cubism.editor-model.morph-target.key-value", MorphTarget.class, "keyValue", desc(Float.class)),
                // AutoYure
                cls("cubism.editor-model.auto-yure-config-extension.class", AutoYureExt.class),
                method(
                        "cubism.editor-model.auto-yure-config-extension.param-to-config-map",
                        AutoYureExt.class,
                        "configs",
                        desc(Map.class)),
                // Rotate3D
                cls("cubism.editor-model.rotate-3d-extension.class", Rotate3DExt.class),
                method("cubism.editor-model.rotate-3d-extension.camera-x", Rotate3DExt.class, "cameraX", "()F"),
                method("cubism.editor-model.rotate-3d-extension.camera-y", Rotate3DExt.class, "cameraY", "()F"),
                method("cubism.editor-model.rotate-3d-extension.center-x", Rotate3DExt.class, "centerX", "()F"),
                method("cubism.editor-model.rotate-3d-extension.center-y", Rotate3DExt.class, "centerY", "()F"),
                method("cubism.editor-model.rotate-3d-extension.perspective", Rotate3DExt.class, "perspective", "()F"),
                method("cubism.editor-model.rotate-3d-extension.rotation-range-x", Rotate3DExt.class, "rangeX", "()F"),
                method("cubism.editor-model.rotate-3d-extension.rotation-range-y", Rotate3DExt.class, "rangeY", "()F"),
                method("cubism.editor-model.rotate-3d-extension.z-offset", Rotate3DExt.class, "zOffset", "()F"),
                method(
                        "cubism.editor-model.rotate-3d-extension.depth-estimation-enabled",
                        Rotate3DExt.class,
                        "depthEstimation",
                        "()Z"),
                method("cubism.editor-model.rotate-3d-extension.symmetry-x", Rotate3DExt.class, "symmetryX", "()Z"),
                method("cubism.editor-model.rotate-3d-extension.symmetry-y", Rotate3DExt.class, "symmetryY", "()Z"),
                // Animation
                cls("cubism.editor-model.animation.class", AnimDoc.class),
                method("cubism.editor-model.animation.name", AnimDoc.class, "name", desc(String.class)),
                method("cubism.editor-model.animation.scenes", AnimDoc.class, "scenes", desc(List.class)),
                cls("cubism.editor-model.scene-source.class", AnimScene.class),
                method("cubism.editor-model.scene-source.guid", AnimScene.class, "guid", desc(GuidValue.class)),
                method("cubism.editor-model.scene-source.scene-name", AnimScene.class, "name", desc(String.class)),
                method("cubism.editor-model.scene-source.tag", AnimScene.class, "tag", desc(String.class)),
                method("cubism.editor-model.scene-source.freeze-mode", AnimScene.class, "freezeMode", "()Z"),
                method("cubism.editor-model.scene-source.freeze-pos", AnimScene.class, "freezePos", "()I"),
                method("cubism.editor-model.scene-source.export-motion-file", AnimScene.class, "exportMotion", "()Z"),
                method("cubism.editor-model.scene-source.fix-aspect", AnimScene.class, "fixAspect", "()Z"),
                cls("cubism.editor-model.track-source.class", AnimTrack.class),
                method("cubism.editor-model.track-source.guid", AnimTrack.class, "guid", desc(GuidValue.class)),
                method("cubism.editor-model.track-source.name", AnimTrack.class, "name", desc(String.class)),
                method("cubism.editor-model.track-source.start", AnimTrack.class, "start", "()I"),
                method("cubism.editor-model.track-source.duration", AnimTrack.class, "duration", "()I"),
                method("cubism.editor-model.track-source.visible", AnimTrack.class, "visible", "()Z"),
                method("cubism.editor-model.track-source.mute", AnimTrack.class, "mute", "()Z"),
                method("cubism.editor-model.track-source.editable", AnimTrack.class, "editable", "()Z"),
                method("cubism.editor-model.track-source.repeat", AnimTrack.class, "repeat", "()Z"),
                method("cubism.editor-model.track-source.key-frames", AnimTrack.class, "keyFrames", "()[I"),
                cls("cubism.editor-model.attr.class", AnimAttr.class),
                method("cubism.editor-model.attr.guid", AnimAttr.class, "guid", desc(GuidValue.class)),
                method("cubism.editor-model.attr.id", AnimAttr.class, "id", desc(IdValue.class)),
                method("cubism.editor-model.attr.name", AnimAttr.class, "name", desc(String.class)),
                method("cubism.editor-model.attr.active", AnimAttr.class, "active", "()Z"),
                method("cubism.editor-model.attr.editable", AnimAttr.class, "editable", "()Z"),
                method("cubism.editor-model.attr.key-frames", AnimAttr.class, "keyFrames", "()[I"));
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                selectors,
                HistoryListFormParameterDomainDecodingTest.class.getClassLoader());
    }

    public abstract static class UndoEntry {
        private final String name;

        protected UndoEntry(final String name) {
            this.name = name;
        }

        public String presentationName() {
            return name;
        }
    }

    public static final class GroupEntry extends UndoEntry {
        private final List<Object> edits;

        public GroupEntry(final String name, final List<Object> edits) {
            super(name);
            this.edits = edits;
        }

        public List<Object> edits() {
            return edits;
        }

        public int count() {
            return edits.size();
        }
    }

    public static final class SimpleEntry extends UndoEntry {
        private final Object target;
        private final Object undo;
        private final Object redo;

        public SimpleEntry(final String name, final Object target, final Object undo, final Object redo) {
            super(name);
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

    public static final class ListEntry extends UndoEntry {
        private final List<?> target;
        private final List<?> undo;
        private final List<?> redo;

        public ListEntry(final String name, final List<?> target, final List<?> undo, final List<?> redo) {
            super(name);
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

    public record IdValue(String value) {}

    public record PartIdValue(String value) {}

    public record GuidValue(String value) {}

    public record FloatColor(float r, float g, float b) {}

    public record HostColor(float r, float g, float b) {}

    public record LabelColor(HostColor color) {}

    public static final class Grid {
        private final List<?> bindings;

        public Grid(final List<?> bindings) {
            this.bindings = bindings;
        }

        public List<?> bindings() {
            return bindings;
        }

        public List<?> formsFor(final GuidValue guid) {
            return List.of();
        }
    }

    public abstract static class BaseSource {
        private final String idText;
        private final String name;
        private final Grid grid;

        protected BaseSource(final String idText, final String name, final Grid grid) {
            this.idText = idText;
            this.name = name;
            this.grid = grid;
        }

        public IdValue id() {
            return new IdValue(idText);
        }

        public String name() {
            return name;
        }

        public Grid grid() {
            return grid;
        }
    }

    public static final class PartSource extends BaseSource {
        private final PartIdValue partId;

        public PartSource(final String idText, final String name, final Grid grid) {
            super(idText, name, grid);
            this.partId = new PartIdValue(idText);
        }

        public PartIdValue partId() {
            return partId;
        }

        @Override
        public IdValue id() {
            throw new UnsupportedOperationException("PartSource uses part-source.id");
        }

        public PartIdValue id(final Void unused) {
            return partId;
        }
    }

    public static final class AliasSource extends BaseSource {
        public AliasSource(final String idText, final String name, final Grid grid) {
            super(idText, name, grid);
        }
    }

    public static final class GlueSource extends BaseSource {
        public GlueSource(final String idText, final String name, final Grid grid) {
            super(idText, name, grid);
        }
    }

    public abstract static class BaseForm {
        private final GuidValue guid;

        protected BaseForm(final String guid) {
            this.guid = new GuidValue(guid);
        }

        public GuidValue guid() {
            return guid;
        }
    }

    public static final class GlueForm extends BaseForm {
        private final GlueSource source;
        private float intensity;

        public GlueForm(final GlueSource source, final String guid, final float intensity) {
            super(guid);
            this.source = source;
            this.intensity = intensity;
        }

        GlueForm deepCopy() {
            return new GlueForm(source, guid().value(), intensity);
        }

        void reinitFrom(final GlueForm other) {
            this.intensity = other.intensity;
        }

        public GlueSource source() {
            return source;
        }

        public float intensity() {
            return intensity;
        }
    }

    public static final class PartForm extends BaseForm {
        private final PartSource source;
        private int drawOrder;
        private float opacity;
        private FloatColor multiplyColor;
        private FloatColor screenColor;

        public PartForm(
                final PartSource source,
                final String guid,
                final int drawOrder,
                final float opacity,
                final FloatColor multiplyColor,
                final FloatColor screenColor) {
            super(guid);
            this.source = source;
            this.drawOrder = drawOrder;
            this.opacity = opacity;
            this.multiplyColor = multiplyColor;
            this.screenColor = screenColor;
        }

        PartForm deepCopy() {
            return new PartForm(source, guid().value(), drawOrder, opacity, multiplyColor, screenColor);
        }

        void reinitFrom(final PartForm other) {
            this.drawOrder = other.drawOrder;
            this.opacity = other.opacity;
            this.multiplyColor = other.multiplyColor;
            this.screenColor = other.screenColor;
        }

        public PartSource source() {
            return source;
        }

        public int drawOrder() {
            return drawOrder;
        }

        public float opacity() {
            return opacity;
        }

        public FloatColor multiplyColor() {
            return multiplyColor;
        }

        public FloatColor screenColor() {
            return screenColor;
        }
    }

    public static final class AliasForm extends BaseForm {
        private final AliasSource source;
        private int drawOrder;
        private float opacity;
        private FloatColor multiplyColor;
        private FloatColor screenColor;

        public AliasForm(
                final AliasSource source,
                final String guid,
                final int drawOrder,
                final float opacity,
                final FloatColor multiplyColor,
                final FloatColor screenColor) {
            super(guid);
            this.source = source;
            this.drawOrder = drawOrder;
            this.opacity = opacity;
            this.multiplyColor = multiplyColor;
            this.screenColor = screenColor;
        }

        AliasForm deepCopy() {
            return new AliasForm(source, guid().value(), drawOrder, opacity, multiplyColor, screenColor);
        }

        void reinitFrom(final AliasForm other) {
            this.drawOrder = other.drawOrder;
            this.opacity = other.opacity;
            this.multiplyColor = other.multiplyColor;
            this.screenColor = other.screenColor;
        }

        public AliasSource source() {
            return source;
        }

        public int drawOrder() {
            return drawOrder;
        }

        public float opacity() {
            return opacity;
        }

        public FloatColor multiplyColor() {
            return multiplyColor;
        }

        public FloatColor screenColor() {
            return screenColor;
        }
    }

    public static final class InPlaceFormListEntry<T> extends UndoEntry {
        private final ArrayList<T> targetList;
        private final List<T> shallowUndo;
        private final List<T> deepUndo;
        private final java.util.function.UnaryOperator<T> copier;
        private final java.util.function.BiConsumer<T, T> reiniter;
        private List<T> shallowRedo;
        private List<T> deepRedo;

        public InPlaceFormListEntry(
                final String name,
                final ArrayList<T> targetList,
                final java.util.function.UnaryOperator<T> copier,
                final java.util.function.BiConsumer<T, T> reiniter) {
            super(name);
            this.targetList = targetList;
            this.copier = copier;
            this.reiniter = reiniter;
            this.shallowUndo = new ArrayList<>(targetList);
            this.deepUndo = targetList.stream().map(copier).toList();
        }

        void undo() {
            this.shallowRedo = new ArrayList<>(targetList);
            this.deepRedo = targetList.stream().map(copier).toList();
            for (int i = 0; i < targetList.size(); i++) {
                reiniter.accept(targetList.get(i), deepUndo.get(i));
            }
        }

        void redo() {
            for (int i = 0; i < targetList.size(); i++) {
                reiniter.accept(targetList.get(i), deepRedo.get(i));
            }
        }

        public ArrayList<T> getTargetList() {
            return targetList;
        }

        public List<T> getTargetListEntriesForUndo() {
            return shallowUndo;
        }

        public List<T> getTargetListEntriesForRedo() {
            return shallowRedo;
        }

        public List<T> getDeepCopiedEntriesForUndo() {
            return deepUndo;
        }

        public List<T> getDeepCopiedEntriesForRedo() {
            return deepRedo;
        }
    }

    public enum ParamTypeDouble {
        NORMAL,
        MORPH_TARGET
    }

    public static final class ParamSource {
        private final IdValue id;
        private final String name;
        private final String description;
        private final float defaultValue;
        private final float minValue;
        private final float maxValue;
        private final boolean repeat;
        private final boolean combined;
        private final GuidValue parentGroupGuid;
        private final int decimalPlaces;
        private final float snapEpsilon;
        private final ParamTypeDouble paramType;

        public ParamSource(
                final String id,
                final String name,
                final float defaultValue,
                final float minValue,
                final float maxValue,
                final boolean repeat) {
            this(id, name, "", defaultValue, minValue, maxValue, repeat, false, null, 2, 0.01F, ParamTypeDouble.NORMAL);
        }

        public ParamSource(
                final String id,
                final String name,
                final String description,
                final float defaultValue,
                final float minValue,
                final float maxValue,
                final boolean repeat,
                final boolean combined,
                final GuidValue parentGroupGuid,
                final int decimalPlaces,
                final float snapEpsilon) {
            this(
                    id,
                    name,
                    description,
                    defaultValue,
                    minValue,
                    maxValue,
                    repeat,
                    combined,
                    parentGroupGuid,
                    decimalPlaces,
                    snapEpsilon,
                    ParamTypeDouble.NORMAL);
        }

        public ParamSource(
                final String id,
                final String name,
                final String description,
                final float defaultValue,
                final float minValue,
                final float maxValue,
                final boolean repeat,
                final boolean combined,
                final GuidValue parentGroupGuid,
                final int decimalPlaces,
                final float snapEpsilon,
                final ParamTypeDouble paramType) {
            this.id = new IdValue(id);
            this.name = name;
            this.description = description;
            this.defaultValue = defaultValue;
            this.minValue = minValue;
            this.maxValue = maxValue;
            this.repeat = repeat;
            this.combined = combined;
            this.parentGroupGuid = parentGroupGuid;
            this.decimalPlaces = decimalPlaces;
            this.snapEpsilon = snapEpsilon;
            this.paramType = paramType;
        }

        public IdValue id() {
            return id;
        }

        public String name() {
            return name;
        }

        public String description() {
            return description;
        }

        public float defaultValue() {
            return defaultValue;
        }

        public float minValue() {
            return minValue;
        }

        public float maxValue() {
            return maxValue;
        }

        public boolean repeat() {
            return repeat;
        }

        public boolean combined() {
            return combined;
        }

        public GuidValue parentGroupGuid() {
            return parentGroupGuid;
        }

        public int decimalPlaces() {
            return decimalPlaces;
        }

        public float snapEpsilon() {
            return snapEpsilon;
        }

        public ParamTypeDouble paramType() {
            return paramType;
        }
    }

    public static final class ParamGroup {
        private final IdValue id;
        private final String name;
        private final String description;
        private final LabelColor labelColor;
        private final GuidValue parentGroupGuid;
        private final List<GuidValue> childGuids;
        private final boolean folderIsOpened;

        public ParamGroup(final String id, final String name, final LabelColor labelColor) {
            this(id, name, "", labelColor, null, List.of(), true);
        }

        public ParamGroup(
                final String id,
                final String name,
                final String description,
                final LabelColor labelColor,
                final GuidValue parentGroupGuid,
                final List<GuidValue> childGuids,
                final boolean folderIsOpened) {
            this.id = new IdValue(id);
            this.name = name;
            this.description = description;
            this.labelColor = labelColor;
            this.parentGroupGuid = parentGroupGuid;
            this.childGuids = childGuids;
            this.folderIsOpened = folderIsOpened;
        }

        public IdValue id() {
            return id;
        }

        public String name() {
            return name;
        }

        public String description() {
            return description;
        }

        public LabelColor labelColor() {
            return labelColor;
        }

        public GuidValue parentGroupGuid() {
            return parentGroupGuid;
        }

        public List<GuidValue> childGuids() {
            return childGuids;
        }

        public boolean folderIsOpened() {
            return folderIsOpened;
        }
    }

    public record RawValue(Object value) {}

    public record RawParamSource(
            RawValue id,
            String name,
            String description,
            float defaultValue,
            float minValue,
            float maxValue,
            boolean repeat,
            boolean combined,
            RawValue parentGroupGuid,
            Object decimalPlaces,
            float snapEpsilon,
            Object paramType) {
        public RawParamSource(
                final RawValue id,
                final String name,
                final String description,
                final float defaultValue,
                final float minValue,
                final float maxValue,
                final boolean repeat,
                final boolean combined,
                final RawValue parentGroupGuid,
                final Object decimalPlaces,
                final float snapEpsilon) {
            this(
                    id,
                    name,
                    description,
                    defaultValue,
                    minValue,
                    maxValue,
                    repeat,
                    combined,
                    parentGroupGuid,
                    decimalPlaces,
                    snapEpsilon,
                    ParamTypeDouble.NORMAL);
        }
    }

    public record RawParamGroup(
            RawValue id,
            String name,
            String description,
            LabelColor labelColor,
            RawValue parentGroupGuid,
            List<RawValue> childGuids,
            boolean folderIsOpened) {}

    public static final class ControllableOwner {
        private final IdValue id;
        private final String name;

        public ControllableOwner(final String id, final String name) {
            this.id = new IdValue(id);
            this.name = name;
        }

        public IdValue id() {
            return id;
        }

        public String name() {
            return name;
        }
    }

    public abstract static class OwnedExt {
        private final ControllableOwner owner;

        protected OwnedExt(final ControllableOwner owner) {
            this.owner = owner;
        }

        public ControllableOwner owner() {
            return owner;
        }
    }

    public record PhysicsSet(Integer fps, List<String> sources) {}

    public static final class PhysicsSource {
        private final IdValue id;
        private final String name;
        private final boolean enable;
        private final float totalAngle;
        private final List<String> inputs;
        private final List<String> outputs;
        private final List<String> vertices;

        public PhysicsSource(
                final String id,
                final String name,
                final boolean enable,
                final float totalAngle,
                final List<String> inputs,
                final List<String> outputs,
                final List<String> vertices) {
            this.id = new IdValue(id);
            this.name = name;
            this.enable = enable;
            this.totalAngle = totalAngle;
            this.inputs = inputs;
            this.outputs = outputs;
            this.vertices = vertices;
        }

        public IdValue id() {
            return id;
        }

        public String name() {
            return name;
        }

        public boolean enable() {
            return enable;
        }

        public float totalAngle() {
            return totalAngle;
        }

        public List<String> inputs() {
            return inputs;
        }

        public List<String> outputs() {
            return outputs;
        }

        public List<String> vertices() {
            return vertices;
        }
    }

    public record MotionSyncSet(List<String> sources) {}

    public static final class MotionSyncSource {
        private final IdValue id;
        private final String name;
        private final boolean ready;

        public MotionSyncSource(final String id, final String name, final boolean ready) {
            this.id = new IdValue(id);
            this.name = name;
            this.ready = ready;
        }

        public IdValue id() {
            return id;
        }

        public String name() {
            return name;
        }

        public boolean ready() {
            return ready;
        }
    }

    public record EffectGroups(Map<String, List<String>> groups) {}

    public static final class ControllerExt extends OwnedExt {
        private final List<String> points;
        private final List<String> curves;
        private final int editLevel;
        private final boolean locking;

        public ControllerExt(
                final ControllableOwner owner,
                final List<String> points,
                final List<String> curves,
                final int editLevel,
                final boolean locking) {
            super(owner);
            this.points = points;
            this.curves = curves;
            this.editLevel = editLevel;
            this.locking = locking;
        }

        public List<String> points() {
            return points;
        }

        public List<String> curves() {
            return curves;
        }

        public int editLevel() {
            return editLevel;
        }

        public boolean locking() {
            return locking;
        }
    }

    public record MorphTargetSet(ControllableOwner owner, List<String> morphTargets) {}

    public record MorphTarget(ControllableOwner owner, Float keyValue) {}

    public static final class AutoYureExt extends OwnedExt {
        private final Map<String, String> configs;

        public AutoYureExt(final ControllableOwner owner, final Map<String, String> configs) {
            super(owner);
            this.configs = configs;
        }

        public Map<String, String> configs() {
            return configs;
        }
    }

    public static final class Rotate3DExt extends OwnedExt {
        private final float cameraX;
        private final float cameraY;
        private final float centerX;
        private final float centerY;
        private final float perspective;
        private final float rangeX;
        private final float rangeY;
        private final float zOffset;
        private final boolean depthEstimation;
        private final boolean symmetryX;
        private final boolean symmetryY;

        public Rotate3DExt(
                final ControllableOwner owner,
                final float cameraX,
                final float cameraY,
                final float centerX,
                final float centerY,
                final float perspective,
                final float rangeX,
                final float rangeY,
                final float zOffset,
                final boolean depthEstimation,
                final boolean symmetryX,
                final boolean symmetryY) {
            super(owner);
            this.cameraX = cameraX;
            this.cameraY = cameraY;
            this.centerX = centerX;
            this.centerY = centerY;
            this.perspective = perspective;
            this.rangeX = rangeX;
            this.rangeY = rangeY;
            this.zOffset = zOffset;
            this.depthEstimation = depthEstimation;
            this.symmetryX = symmetryX;
            this.symmetryY = symmetryY;
        }

        public float cameraX() {
            return cameraX;
        }

        public float cameraY() {
            return cameraY;
        }

        public float centerX() {
            return centerX;
        }

        public float centerY() {
            return centerY;
        }

        public float perspective() {
            return perspective;
        }

        public float rangeX() {
            return rangeX;
        }

        public float rangeY() {
            return rangeY;
        }

        public float zOffset() {
            return zOffset;
        }

        public boolean depthEstimation() {
            return depthEstimation;
        }

        public boolean symmetryX() {
            return symmetryX;
        }

        public boolean symmetryY() {
            return symmetryY;
        }
    }

    public record AnimDoc(String name, List<String> scenes) {}

    public static final class AnimScene {
        private final GuidValue guid;
        private final String name;
        private final String tag;
        private final boolean freezeMode;
        private final int freezePos;
        private final boolean exportMotion;
        private final boolean fixAspect;

        public AnimScene(
                final String guid,
                final String name,
                final String tag,
                final boolean freezeMode,
                final int freezePos,
                final boolean exportMotion,
                final boolean fixAspect) {
            this.guid = new GuidValue(guid);
            this.name = name;
            this.tag = tag;
            this.freezeMode = freezeMode;
            this.freezePos = freezePos;
            this.exportMotion = exportMotion;
            this.fixAspect = fixAspect;
        }

        public GuidValue guid() {
            return guid;
        }

        public String name() {
            return name;
        }

        public String tag() {
            return tag;
        }

        public boolean freezeMode() {
            return freezeMode;
        }

        public int freezePos() {
            return freezePos;
        }

        public boolean exportMotion() {
            return exportMotion;
        }

        public boolean fixAspect() {
            return fixAspect;
        }
    }

    public abstract static class AnimTrack {
        private final GuidValue guid;
        private final String name;
        private final int start;
        private final int duration;
        private final boolean visible;
        private final boolean mute;
        private final boolean editable;
        private final boolean repeat;
        private final int[] keyFrames;

        protected AnimTrack(
                final String guid,
                final String name,
                final int start,
                final int duration,
                final boolean visible,
                final boolean mute,
                final boolean editable,
                final boolean repeat,
                final int[] keyFrames) {
            this.guid = new GuidValue(guid);
            this.name = name;
            this.start = start;
            this.duration = duration;
            this.visible = visible;
            this.mute = mute;
            this.editable = editable;
            this.repeat = repeat;
            this.keyFrames = keyFrames;
        }

        public GuidValue guid() {
            return guid;
        }

        public String name() {
            return name;
        }

        public int start() {
            return start;
        }

        public int duration() {
            return duration;
        }

        public boolean visible() {
            return visible;
        }

        public boolean mute() {
            return mute;
        }

        public boolean editable() {
            return editable;
        }

        public boolean repeat() {
            return repeat;
        }

        public int[] keyFrames() {
            return keyFrames;
        }
    }

    public static final class ModelAnimTrack extends AnimTrack {
        public ModelAnimTrack(
                final String guid,
                final String name,
                final int start,
                final int duration,
                final boolean visible,
                final boolean mute,
                final boolean editable,
                final boolean repeat,
                final int[] keyFrames) {
            super(guid, name, start, duration, visible, mute, editable, repeat, keyFrames);
        }
    }

    public abstract static class AnimAttr {
        private final GuidValue guid;
        private final IdValue id;
        private final String name;
        private final boolean active;
        private final boolean editable;
        private final int[] keyFrames;

        protected AnimAttr(
                final String id,
                final String name,
                final boolean active,
                final boolean editable,
                final int[] keyFrames) {
            this.guid = new GuidValue(id);
            this.id = new IdValue(id);
            this.name = name;
            this.active = active;
            this.editable = editable;
            this.keyFrames = keyFrames;
        }

        public GuidValue guid() {
            return guid;
        }

        public IdValue id() {
            return id;
        }

        public String name() {
            return name;
        }

        public boolean active() {
            return active;
        }

        public boolean editable() {
            return editable;
        }

        public int[] keyFrames() {
            return keyFrames;
        }
    }

    public static final class FloatAnimAttr extends AnimAttr {
        public FloatAnimAttr(
                final String id,
                final String name,
                final boolean active,
                final boolean editable,
                final int[] keyFrames) {
            super(id, name, active, editable, keyFrames);
        }
    }
}
