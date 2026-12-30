package dev.turboism.plugin.deformerbatchrename.domain;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.deformerbatchrename.ui.RenameDialog;
import dev.turboism.sdk.cubism.id.*;
import dev.turboism.sdk.cubism.model.ModelNamingIndex;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.lang.reflect.Proxy;
import java.util.*;
import org.junit.jupiter.api.Test;

class RenamePlannerTest {
    @Test
    void commonPrefixAndShortestFallback() {
        assertEquals("头发1", RenamePlanner.baseName(List.of("头发1", "头发1 阴影")));
        assertEquals("头发", RenamePlanner.baseName(List.of("头发1", "头发2")));
        assertEquals("左眼", RenamePlanner.baseName(List.of("左眼", "右眼")));
        assertEquals("眼", RenamePlanner.baseName(List.of("头发", "眼")));
        assertEquals("", RenamePlanner.baseName(List.of("  ", "")));
        assertEquals("😀", RenamePlanner.baseName(List.of("😀", "😁x")));
    }

    @Test
    void combinesOnlyMatchingAxisGroups() {
        assertEquals("头部XY", RenamePlanner.parameterSuffix(List.of("头部X", "头部Y", "头部X")));
        assertEquals("头部XY 呼吸 身体Z", RenamePlanner.parameterSuffix(List.of("头部X", "呼吸", "头部Y", "身体Z")));
        assertEquals("ParamAngleXY", RenamePlanner.parameterSuffix(List.of("ParamAngleX", "ParamAngleY")));
        assertEquals("", RenamePlanner.parameterSuffix(List.of()));
    }

    @Test
    void recursivelyUsesLeafNamesAndOwnBindings() {
        var index = index(
                List.of(parameter("px", "头部X"), parameter("py", "头部Y")),
                List.of(),
                List.of(
                        deformer("parent", "头 变形", false, null, List.of("px", "py")),
                        deformer("child", "旧旋转", true, "parent", List.of()),
                        deformer("empty", "空变形", false, null, List.of("px"))),
                List.of(mesh("头发1", "child", null), mesh("头发1 阴影", "child", null)));
        var rows = RenamePlanner.rows(index, RenamePlanner.BaseNameMode.MINIMAL_COMMON);
        assertEquals(3, rows.size());
        assertEquals("头发1 头部XY", rows.get(0).target());
        assertEquals("头发1", rows.get(1).target());
        assertTrue(rows.get(1).rotation());
        assertEquals("空变形", rows.get(2).target());
        assertFalse(rows.get(2).changed());
        assertEquals(rows, RenamePlanner.rows(index, RenamePlanner.BaseNameMode.MINIMAL_COMMON));
    }

    @Test
    void partModeUsesThePartThatOwnsMostLeafMeshes() {
        var index = index(
                List.of(),
                List.of(part("p-face", "脸"), part("p-hair", "头发")),
                List.of(deformer("d1", "旧", false, null, List.of())),
                List.of(mesh("a", "d1", "p-face"), mesh("b", "d1", "p-face"), mesh("c", "d1", "p-hair")));
        var rows = RenamePlanner.rows(index, RenamePlanner.BaseNameMode.PART_NAME);
        assertEquals("脸", rows.get(0).target());
    }

    @Test
    void partModeFallsBackToLeafNamesWhenNoLeafCarriesAPart() {
        var index = index(
                List.of(),
                List.of(part("p-face", "脸")),
                List.of(deformer("d1", "旧", false, null, List.of())),
                List.of(mesh("头发1", "d1", null), mesh("头发2", "d1", null)));
        assertEquals(
                "头发",
                RenamePlanner.rows(index, RenamePlanner.BaseNameMode.PART_NAME)
                        .get(0)
                        .target());
    }

    @Test
    void previewDerivesBothModesFromOneIndex() {
        var index = index(
                List.of(),
                List.of(part("p-face", "脸")),
                List.of(deformer("d1", "旧", false, null, List.of())),
                List.of(mesh("头发1", "d1", "p-face")));
        var preview = RenamePlanner.preview(index);
        assertSame(index, preview.index());
        assertEquals(
                "脸", preview.rows(RenamePlanner.BaseNameMode.PART_NAME).get(0).target());
        assertEquals(
                "头发1",
                preview.rows(RenamePlanner.BaseNameMode.MINIMAL_COMMON).get(0).target());
    }

    @Test
    void fallsBackToParameterIdWhenBoundParameterIsMissingFromCatalog() {
        var index = index(
                List.of(),
                List.of(),
                List.of(deformer("d1", "旧变形", false, null, List.of("ParamAngleX", "ParamAngleY"))),
                List.of(mesh("头发", "d1", null)));
        var rows = RenamePlanner.rows(index, RenamePlanner.BaseNameMode.MINIMAL_COMMON);
        assertEquals(1, rows.size());
        assertEquals("头发 ParamAngleXY", rows.get(0).target());
    }

    @Test
    void detectsHierarchyCycles() {
        var index = index(
                List.of(),
                List.of(),
                List.of(deformer("a", "a", false, "b", List.of()), deformer("b", "b", false, "a", List.of())),
                List.of());
        assertThrows(
                IllegalStateException.class,
                () -> RenamePlanner.rows(index, RenamePlanner.BaseNameMode.MINIMAL_COMMON));
    }

    @Test
    void previewUsesTypedNativeIconsAndDisablesUnchangedRows() {
        var changed = new RenamePlanner.Row(new DeformerId("a"), false, "old", "new");
        var unchanged = new RenamePlanner.Row(new DeformerId("b"), true, "same", "same");
        PluginLocalization text =
                stub(PluginLocalization.class, (method, args) -> method.equals("text") ? args[0] : null);
        var request = RenameDialog.request(text, List.of(changed, unchanged));
        assertEquals(
                dev.turboism.sdk.ui.resource.CubismIcon.WARP_DEFORMER,
                request.rows().get(0).icon().icon());
        assertEquals(
                dev.turboism.sdk.ui.resource.CubismIcon.ROTATION_DEFORMER,
                request.rows().get(1).icon().icon());
        assertTrue(request.rows().get(0).selected());
        assertFalse(request.rows().get(1).selectable());
        assertFalse(request.rows().get(1).selected());
    }

    @Test
    void ruleModeReplacesAcrossAllFourObjectTypesWithRegexAndCaseControl() {
        var index = index(
                List.of(parameter("ParamEyeL", "Eye_L_Open"), parameter("ParamMouth", "Mouth")),
                List.of(part("PartEyeL", "Part_Eye_L")),
                List.of(deformer("DefEyeL", "Warp_Eye_L", false, null, List.of())),
                List.of(mesh("Mesh_Eye_L", "DefEyeL", "PartEyeL")));
        var rule = new RenamePlanner.RuleConfig(
                "_L", "_R", false, true, "", "", "", "", 0, 0, RenamePlanner.CaseMode.NONE);
        var request = new RenamePlanner.PlanRequest(
                RenamePlanner.Mode.RULE,
                RenamePlanner.BaseNameMode.MINIMAL_COMMON,
                EnumSet.allOf(RenamePlanner.TargetKind.class),
                RenamePlanner.Scope.ALL,
                rule,
                true);
        var result = RenamePlanner.plan(index, RenamePlanner.SelectionFilter.empty(), request);
        assertFalse(result.hasError());
        assertEquals(5, result.matchedCount());
        assertEquals(4, result.changedCount());
        assertEquals(4, result.rows().size());
        assertEquals("Part_Eye_R", result.rows().get(0).target());
        assertEquals("Warp_Eye_R", result.rows().get(1).target());
        assertEquals("Mesh_Eye_R", result.rows().get(2).target());
        assertEquals("Eye_R_Open", result.rows().get(3).target());

        // Regex capture group replacement
        var regexRule = new RenamePlanner.RuleConfig(
                "^(Part|Warp|Mesh)_(.+)_L$",
                "$1_Right_$2",
                true,
                true,
                "",
                "",
                "",
                "",
                0,
                0,
                RenamePlanner.CaseMode.NONE);
        var regexResult = RenamePlanner.plan(
                index,
                RenamePlanner.SelectionFilter.empty(),
                new RenamePlanner.PlanRequest(
                        RenamePlanner.Mode.RULE,
                        RenamePlanner.BaseNameMode.MINIMAL_COMMON,
                        EnumSet.of(RenamePlanner.TargetKind.PART, RenamePlanner.TargetKind.DEFORMER),
                        RenamePlanner.Scope.ALL,
                        regexRule,
                        false));
        assertFalse(regexResult.hasError());
        assertEquals("Part_Right_Eye", regexResult.rows().get(0).target());
        assertEquals("Warp_Right_Eye", regexResult.rows().get(1).target());
    }

    @Test
    void ruleModeHandlesPrefixSuffixTrimCodePointsAndCaseTransforms() {
        var index = index(List.of(), List.of(part("p1", "old_😀_hair_bak")), List.of(), List.of());
        var rule = new RenamePlanner.RuleConfig(
                "", "", false, true, "new_", "_v2", "old_", "_bak", 2, 0, RenamePlanner.CaseMode.TITLE);
        var result = RenamePlanner.plan(
                index,
                RenamePlanner.SelectionFilter.empty(),
                new RenamePlanner.PlanRequest(
                        RenamePlanner.Mode.RULE,
                        RenamePlanner.BaseNameMode.MINIMAL_COMMON,
                        EnumSet.of(RenamePlanner.TargetKind.PART),
                        RenamePlanner.Scope.ALL,
                        rule,
                        false));
        assertFalse(result.hasError());
        // "old_😀_hair_bak" -> removePrefix("old_") = "😀_hair_bak" -> removeSuffix("_bak") = "😀_hair"
        // -> trimStart(2 code points: '😀' and '_') = "hair" -> addPrefix("new_") + addSuffix("_v2") = "new_hair_v2"
        // -> TITLE = "New_Hair_V2"
        assertEquals("New_Hair_V2", result.rows().get(0).target());
    }

    @Test
    void ruleModeReportsInvalidRegexAndEmptyOrOverlongTargets() {
        var index = index(List.of(), List.of(part("p1", "Hair")), List.of(), List.of());

        // Invalid regex syntax
        var badRegex = new RenamePlanner.RuleConfig(
                "[unclosed", "x", true, true, "", "", "", "", 0, 0, RenamePlanner.CaseMode.NONE);
        var badRegexResult = RenamePlanner.plan(
                index,
                RenamePlanner.SelectionFilter.empty(),
                new RenamePlanner.PlanRequest(
                        RenamePlanner.Mode.RULE,
                        RenamePlanner.BaseNameMode.MINIMAL_COMMON,
                        EnumSet.of(RenamePlanner.TargetKind.PART),
                        RenamePlanner.Scope.ALL,
                        badRegex,
                        false));
        assertTrue(badRegexResult.hasError());
        assertTrue(badRegexResult.regexError().isPresent());

        // Invalid regex replacement group reference
        var badGroup = new RenamePlanner.RuleConfig(
                "Hair", "$9", true, true, "", "", "", "", 0, 0, RenamePlanner.CaseMode.NONE);
        var badGroupResult = RenamePlanner.plan(
                index,
                RenamePlanner.SelectionFilter.empty(),
                new RenamePlanner.PlanRequest(
                        RenamePlanner.Mode.RULE,
                        RenamePlanner.BaseNameMode.MINIMAL_COMMON,
                        EnumSet.of(RenamePlanner.TargetKind.PART),
                        RenamePlanner.Scope.ALL,
                        badGroup,
                        false));
        assertTrue(badGroupResult.hasError());
        assertTrue(badGroupResult.regexError().isPresent());

        // Empty target name after trimming
        var emptyRule =
                new RenamePlanner.RuleConfig("", "", false, true, "", "", "", "", 10, 0, RenamePlanner.CaseMode.NONE);
        var emptyResult = RenamePlanner.plan(
                index,
                RenamePlanner.SelectionFilter.empty(),
                new RenamePlanner.PlanRequest(
                        RenamePlanner.Mode.RULE,
                        RenamePlanner.BaseNameMode.MINIMAL_COMMON,
                        EnumSet.of(RenamePlanner.TargetKind.PART),
                        RenamePlanner.Scope.ALL,
                        emptyRule,
                        true));
        assertTrue(emptyResult.hasError());
        assertEquals(1, emptyResult.invalidCount());
        assertEquals(
                RenamePlanner.ValidationError.EMPTY_NAME,
                emptyResult.rows().get(0).error());

        // Overlong target name (>256 chars)
        var longSuffix = "x".repeat(260);
        var longRule = new RenamePlanner.RuleConfig(
                "", "", false, true, "", longSuffix, "", "", 0, 0, RenamePlanner.CaseMode.NONE);
        var longResult = RenamePlanner.plan(
                index,
                RenamePlanner.SelectionFilter.empty(),
                new RenamePlanner.PlanRequest(
                        RenamePlanner.Mode.RULE,
                        RenamePlanner.BaseNameMode.MINIMAL_COMMON,
                        EnumSet.of(RenamePlanner.TargetKind.PART),
                        RenamePlanner.Scope.ALL,
                        longRule,
                        false));
        assertTrue(longResult.hasError());
        assertEquals(
                RenamePlanner.ValidationError.TOO_LONG, longResult.rows().get(0).error());
    }

    @Test
    void selectedScopeFiltersCandidatesBySelectionSummary() {
        var index = index(
                List.of(parameter("p1", "ParamA"), parameter("p2", "ParamB")),
                List.of(part("part1", "PartA"), part("part2", "PartB")),
                List.of(deformer("d1", "DefA", false, null, List.of()), deformer("d2", "DefB", false, null, List.of())),
                List.of(mesh("m1", "d1", "part1"), mesh("m2", "d2", "part2")));
        var summary = new dev.turboism.sdk.cubism.service.query.SelectionSummary(
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of(new ParameterId("p1")),
                List.of(new ArtMeshId("m2")),
                List.of(new DeformerId("d1")),
                List.of(new ModelObjectId("part2")));
        var filter = RenamePlanner.SelectionFilter.fromSummary(summary, index);
        var rule =
                new RenamePlanner.RuleConfig("", "", false, true, "X_", "", "", "", 0, 0, RenamePlanner.CaseMode.NONE);
        var result = RenamePlanner.plan(
                index,
                filter,
                new RenamePlanner.PlanRequest(
                        RenamePlanner.Mode.RULE,
                        RenamePlanner.BaseNameMode.MINIMAL_COMMON,
                        EnumSet.allOf(RenamePlanner.TargetKind.class),
                        RenamePlanner.Scope.SELECTED,
                        rule,
                        false));
        assertEquals(4, result.matchedCount());
        assertEquals(
                List.of("X_PartB", "X_DefA", "X_m2", "X_ParamA"),
                result.rows().stream().map(RenamePlanner.UnifiedRow::target).toList());
    }

    private static ModelNamingIndex index(
            List<ModelNamingIndex.ParameterEntry> parameters,
            List<ModelNamingIndex.PartEntry> parts,
            List<ModelNamingIndex.DeformerEntry> deformers,
            List<ModelNamingIndex.ArtMeshEntry> meshes) {
        return new ModelNamingIndex(parameters, parts, deformers, meshes);
    }

    private static ModelNamingIndex.ParameterEntry parameter(String id, String name) {
        return new ModelNamingIndex.ParameterEntry(new ParameterId(id), name);
    }

    private static ModelNamingIndex.PartEntry part(String id, String name) {
        return new ModelNamingIndex.PartEntry(new PartId(id), name);
    }

    private static ModelNamingIndex.DeformerEntry deformer(
            String id, String name, boolean rotation, String parent, List<String> parameters) {
        return new ModelNamingIndex.DeformerEntry(
                new DeformerId(id),
                name,
                rotation,
                Optional.ofNullable(parent).map(DeformerId::new),
                parameters.stream().map(ParameterId::new).toList());
    }

    private static ModelNamingIndex.ArtMeshEntry mesh(String name, String parentDeformer, String parentPart) {
        return new ModelNamingIndex.ArtMeshEntry(
                new ArtMeshId(name),
                name,
                Optional.ofNullable(parentDeformer).map(DeformerId::new),
                Optional.ofNullable(parentPart).map(PartId::new));
    }

    private interface Call {
        Object invoke(String method, Object[] args);
    }

    private static <T> T stub(Class<T> type, Call call) {
        return type.cast(Proxy.newProxyInstance(
                type.getClassLoader(),
                new Class<?>[] {type},
                (p, method, args) -> call.invoke(method.getName(), args)));
    }
}
