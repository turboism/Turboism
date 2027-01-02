package dev.turboism.plugin.modeltemplateworkbench.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.modeltemplateworkbench.domain.ArtMeshMappingState.MappingFilter;
import dev.turboism.plugin.modeltemplateworkbench.domain.ArtMeshMappingState.MappingRow;
import dev.turboism.plugin.modeltemplateworkbench.domain.ArtMeshMappingState.MatchOrigin;
import dev.turboism.plugin.modeltemplateworkbench.domain.TemplateCatalogFilter.ScopeFilter;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.template.ModelTemplateService.ApplyRequest;
import dev.turboism.sdk.cubism.template.ModelTemplateService.ArtMeshMapping;
import dev.turboism.sdk.cubism.template.ModelTemplateService.IdMergeMode;
import dev.turboism.sdk.cubism.template.ModelTemplateService.LabelColorMergeMode;
import dev.turboism.sdk.cubism.template.ModelTemplateService.LabelColorMergeSetting;
import dev.turboism.sdk.cubism.template.ModelTemplateService.MergeOptions;
import dev.turboism.sdk.cubism.template.ModelTemplateService.NameMergeMode;
import dev.turboism.sdk.cubism.template.ModelTemplateService.Scope;
import dev.turboism.sdk.cubism.template.ModelTemplateService.TemplateEntry;
import dev.turboism.sdk.cubism.template.ModelTemplateService.TemplatePreview;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.ui.UserFileError;
import dev.turboism.sdk.ui.UserFileErrorCode;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.PresetColor;
import java.util.List;
import org.junit.jupiter.api.Test;

final class TemplateWorkbenchDomainTest {

    @Test
    void catalogFilterSupportsScopeAndKeywordAcrossMetadataFields() {
        final TemplateEntry localHero =
                new TemplateEntry("local-hero", "Hero Rig", Scope.LOCAL, "Alice", "Anime face rig", true, 2);
        final TemplateEntry officialStd = new TemplateEntry(
                "official-std", "Standard Humanoid", Scope.OFFICIAL, "Live2D", "Official body template", true, 0);
        final TemplateEntry localChibi =
                new TemplateEntry("local-chibi", "Chibi Pet", Scope.LOCAL, "Bob", "Compact rig", false, 1);
        final List<TemplateEntry> all = List.of(localHero, officialStd, localChibi);

        assertEquals(3, TemplateCatalogFilter.filter(all, ScopeFilter.ALL, "").size());
        assertEquals(List.of(localHero, localChibi), TemplateCatalogFilter.filter(all, ScopeFilter.LOCAL, null));
        assertEquals(List.of(officialStd), TemplateCatalogFilter.filter(all, ScopeFilter.OFFICIAL, "  "));
        assertEquals(List.of(localHero), TemplateCatalogFilter.filter(all, ScopeFilter.ALL, "ALICE"));
        assertEquals(List.of(localChibi), TemplateCatalogFilter.filter(all, ScopeFilter.LOCAL, "compact"));
        assertEquals(List.of(officialStd), TemplateCatalogFilter.filter(all, ScopeFilter.ALL, "official-std"));
    }

    @Test
    void mappingStateSupportsFilteringInlineEditingClearingAndReset() {
        final TemplatePreview preview = new TemplatePreview(
                true,
                "tpl-1",
                List.of("TplEyeL", "TplEyeR", "TplMouth"),
                List.of("TargetEyeL", "TargetEyeR", "TargetMouth", "TargetBrow"),
                List.of(new ArtMeshMapping("TplEyeL", "TargetEyeL"), new ArtMeshMapping("TplEyeR", "TargetEyeR")),
                List.of("DeformerHead", "DeformerBody"),
                List.of("ParamAngleX", "ParamAngleY"));

        final ArtMeshMappingState state = new ArtMeshMappingState(preview);
        assertEquals(3, state.totalCount());
        assertEquals(2, state.matchedCount());
        assertEquals(1, state.unmatchedCount());

        final List<MappingRow> unmatchedOnly = state.filteredRows(MappingFilter.UNMATCHED);
        assertEquals(1, unmatchedOnly.size());
        assertEquals("TplMouth", unmatchedOnly.get(0).templateArtMeshId());
        assertNull(unmatchedOnly.get(0).targetArtMeshId());
        assertEquals(MatchOrigin.UNMATCHED, unmatchedOnly.get(0).origin());

        // Assign unmatched row manually.
        state.setMapping("TplMouth", "TargetMouth");
        assertEquals(3, state.matchedCount());
        assertEquals(0, state.unmatchedCount());
        assertEquals(
                MatchOrigin.MANUAL, state.filteredRows(MappingFilter.ALL).get(2).origin());

        // Clear an auto-matched row.
        state.clearMapping("TplEyeR");
        assertEquals(2, state.matchedCount());
        assertEquals(1, state.unmatchedCount());
        assertEquals(
                List.of(new ArtMeshMapping("TplEyeL", "TargetEyeL"), new ArtMeshMapping("TplMouth", "TargetMouth")),
                state.buildExplicitMappings());

        // Build ApplyRequest.
        final ApplyRequest req = state.buildApplyRequest(true, IdMergeMode.ADD, MergeOptions.defaults());
        assertEquals("tpl-1", req.templateId());
        assertTrue(req.replaceAutoMappings());
        assertEquals(IdMergeMode.ADD, req.idMergeMode());
        assertEquals(2, req.artMeshMappings().size());

        // Reset restores native auto-matches.
        state.resetToAutoMappings();
        assertEquals(2, state.matchedCount());
        assertEquals(1, state.unmatchedCount());
        assertEquals(
                MatchOrigin.AUTO,
                state.filteredRows(MappingFilter.MATCHED).get(1).origin());

        assertThrows(IllegalArgumentException.class, () -> state.setMapping("NonExistent", "TargetEyeL"));
    }

    @Test
    void mappingStateTracksManualEditsAndForcesReplaceAutoOnClearOrRebind() {
        final TemplatePreview preview = new TemplatePreview(
                true,
                "tpl-2",
                List.of("TplEyeL", "TplEyeR", "TplMouth"),
                List.of("TargetEyeL", "TargetEyeR", "TargetMouth", "TargetBrow"),
                List.of(new ArtMeshMapping("TplEyeL", "TargetEyeL"), new ArtMeshMapping("TplEyeR", "TargetEyeR")),
                List.of("DeformerHead"),
                List.of("ParamAngleX"));

        final ArtMeshMappingState state = new ArtMeshMappingState(preview);
        assertFalse(state.hasManualEdits());
        assertFalse(state.hasClearedOrReboundAutoMappings());
        assertFalse(state.hasUnappliedManualEdits());

        // Default table-as-truth ApplyRequest sets replaceAutoMappings = true.
        final ApplyRequest defaultReq = state.buildApplyRequest(IdMergeMode.OVERWRITE, MergeOptions.defaults());
        assertTrue(defaultReq.replaceAutoMappings());

        // Additive edit on an unmatched row marks manual/unapplied edits without forcing replaceAuto.
        state.setMapping("TplMouth", "TargetMouth");
        assertTrue(state.hasManualEdits());
        assertTrue(state.hasUnappliedManualEdits());
        assertFalse(state.hasClearedOrReboundAutoMappings());
        assertFalse(state.buildApplyRequest(false, IdMergeMode.OVERWRITE, MergeOptions.defaults())
                .replaceAutoMappings());

        // Clearing an auto-mapping forces replaceAutoMappings = true even if false is requested.
        state.clearMapping("TplEyeR");
        assertTrue(state.hasManualEdits());
        assertTrue(state.hasClearedOrReboundAutoMappings());
        assertTrue(state.hasUnappliedManualEdits());
        final ApplyRequest clearedReq = state.buildApplyRequest(false, IdMergeMode.OVERWRITE, MergeOptions.defaults());
        assertTrue(clearedReq.replaceAutoMappings());
        assertEquals(
                List.of(new ArtMeshMapping("TplEyeL", "TargetEyeL"), new ArtMeshMapping("TplMouth", "TargetMouth")),
                clearedReq.artMeshMappings());

        // Rebinding an auto-mapping also forces replaceAutoMappings = true with no stale pairing.
        state.setMapping("TplEyeR", "TargetBrow");
        assertTrue(state.hasClearedOrReboundAutoMappings());
        final ApplyRequest reboundReq = state.buildApplyRequest(false, IdMergeMode.OVERWRITE, MergeOptions.defaults());
        assertTrue(reboundReq.replaceAutoMappings());
        assertEquals(
                List.of(
                        new ArtMeshMapping("TplEyeL", "TargetEyeL"),
                        new ArtMeshMapping("TplEyeR", "TargetBrow"),
                        new ArtMeshMapping("TplMouth", "TargetMouth")),
                reboundReq.artMeshMappings());

        // Marking applied clears unapplied flag while keeping divergence facts intact.
        state.markApplied();
        assertFalse(state.hasUnappliedManualEdits());
        assertTrue(state.hasManualEdits());
        assertTrue(state.hasClearedOrReboundAutoMappings());

        // Resetting restores clean auto state.
        state.resetToAutoMappings();
        assertFalse(state.hasManualEdits());
        assertFalse(state.hasClearedOrReboundAutoMappings());
        assertFalse(state.hasUnappliedManualEdits());
    }

    @Test
    void mergeOptionsConfigDefaultsAndCustomConversion() {
        final MergeOptionsConfig defaults = MergeOptionsConfig.defaults();
        assertEquals(IdMergeMode.OVERWRITE, defaults.idMergeMode());
        assertEquals(MergeOptions.defaults(), defaults.toMergeOptions());
        assertTrue(defaults.isHostDefaultMergeOptions());

        final LabelColorMergeSetting redSetting = new LabelColorMergeSetting(
                LabelColorMergeMode.USE_SPECIFIED, new NativeLabelColor.Preset(PresetColor.RED));
        final LabelColorMergeSetting templateSetting =
                new LabelColorMergeSetting(LabelColorMergeMode.USE_TEMPLATE, null);
        final MergeOptionsConfig custom = new MergeOptionsConfig(
                IdMergeMode.ADD, NameMergeMode.RENAME, NameMergeMode.SKIP, redSetting, templateSetting, null, null);
        assertFalse(custom.isHostDefaultMergeOptions());
        final MergeOptions opts = custom.toMergeOptions();
        assertEquals(NameMergeMode.RENAME, opts.physicsNameMergeMode());
        assertEquals(NameMergeMode.SKIP, opts.motionSyncNameMergeMode());
        assertEquals(redSetting, opts.parameterGroupLabelColor());
        assertEquals(templateSetting, opts.partLabelColor());
        assertNull(opts.deformerLabelColor());
        assertNull(opts.artMeshLabelColor());
    }

    @Test
    void errorFormatterTranslatesExceptionsAndLegacyCommandStatuses() {
        assertEquals(
                "error.serviceUnavailable",
                TemplateWorkbenchErrorFormatter.formatThrowable(new UnsupportedOperationException("5.0"), k -> k));
        assertTrue(TemplateWorkbenchErrorFormatter.formatThrowable(
                        new CubismPermissionException("denied"), k -> k + ":{0}")
                .contains("error.permissionDenied"));
        assertTrue(TemplateWorkbenchErrorFormatter.formatUserFileError(
                        new UserFileError(UserFileErrorCode.PERMISSION_DENIED, "no grant"), k -> k + ":{0}")
                .contains("no grant"));

        for (final EditorCommandResult.Status status : EditorCommandResult.Status.values()) {
            final String msg = TemplateWorkbenchErrorFormatter.formatLegacyCommandResult(
                    new EditorCommandResult(status, EditorFileCommand.MODELING_TEMPLATE.id()), k -> k);
            assertFalse(msg.isBlank());
        }
    }
}
