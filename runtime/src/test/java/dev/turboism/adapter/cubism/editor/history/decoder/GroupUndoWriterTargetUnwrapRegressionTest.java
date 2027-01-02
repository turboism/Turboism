package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.type;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.decoder.basicdata.SimpleUndoWriterTargetResolver;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import kotlin.reflect.KMutableProperty1;
import org.junit.jupiter.api.Test;

/**
 * Regression tests proving {@link GroupUndoDecoder} unwraps {@code *_forUndo} / {@code *_forundo}
 * {@code SimpleUndo} wrapper targets through {@link SimpleUndoWriterTargetResolver} so:
 * <ul>
 *   <li>repeated wrapper writes to the same underlying host object inside one {@code GroupUndo}
 *       withhold live post-state on earlier writers across all 7 wrapper families;</li>
 *   <li>mixed cross-decoder writes ({@code PropertyUndo}, {@code KeyFormGridUndo}, direct
 *       {@code SimpleUndo}, {@code FormAnimationUndo}, and secondary live-read hosts) detect
 *       conflicts accurately;</li>
 *   <li>multi-object batch {@code GroupUndo} edits with distinct underlying objects stay
 *       {@link HistoryAction.DetailLevel#FULL}; and</li>
 *   <li>unauthorized, throwing, or null unwrap/secondary selectors fail closed.</li>
 * </ul>
 */
class GroupUndoWriterTargetUnwrapRegressionTest {

    private static final String POST_UNAVAILABLE = "history.detail.post-state-unavailable";

    @Test
    void repeatedBasicDataArtMeshWritesWithDistinctWrappersWithholdEarlierWriter() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(true, true, true));
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ArtMeshSourceDouble mesh = new ArtMeshSourceDouble(new HostId("Mesh1"), "FinalName", false, true);
        final ArtMeshBasicDataDouble firstWrapper = new ArtMeshBasicDataDouble(mesh, "InitialName", false, true);
        final ArtMeshBasicDataDouble secondWrapper = new ArtMeshBasicDataDouble(mesh, "MiddleName", false, true);

        final GroupEntry group = new GroupEntry("Rename mesh twice");
        group.children.add(new SimpleEntry(firstWrapper, firstWrapper, null));
        group.children.add(new SimpleEntry(secondWrapper, secondWrapper, null));

        final HistoryGroup decoded = decodeGroup(registry, resolver, group);
        assertEquals(2, decoded.children().size());

        final HistoryEntryDetail first = decoded.children().get(0);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, first.detailLevel());
        assertEquals(Optional.of(POST_UNAVAILABLE), first.degradationCode());
        assertTrue(first.changes().isEmpty());

        final HistoryEntryDetail second = decoded.children().get(1);
        assertEquals(HistoryAction.DetailLevel.FULL, second.detailLevel());
        assertTrue(second.degradationCode().isEmpty());
        assertSingleChange(second, "name", "MiddleName", "FinalName");
    }

    @Test
    void repeatedAliasBasicDataWritesWithDistinctWrappersWithholdEarlierWriter() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(true, true, true));
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final AliasSourceDouble alias = new AliasSourceDouble(new HostId("Alias1"), "AliasFinal", false, true);
        final AliasBasicDataDouble firstWrapper = new AliasBasicDataDouble(alias, "AliasInit", false, true);
        final AliasBasicDataDouble secondWrapper = new AliasBasicDataDouble(alias, "AliasMid", false, true);

        final GroupEntry group = new GroupEntry("Rename alias twice");
        group.children.add(new SimpleEntry(firstWrapper, firstWrapper, null));
        group.children.add(new SimpleEntry(secondWrapper, secondWrapper, null));

        final HistoryGroup decoded = decodeGroup(registry, resolver, group);
        assertEquals(2, decoded.children().size());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, decoded.children().get(0).detailLevel());
        assertEquals(Optional.of(POST_UNAVAILABLE), decoded.children().get(0).degradationCode());
        assertEquals(HistoryAction.DetailLevel.FULL, decoded.children().get(1).detailLevel());
        assertSingleChange(decoded.children().get(1), "name", "AliasMid", "AliasFinal");
    }

    @Test
    void repeatedArtMeshTopologyWritesWithDistinctWrappersWithholdEarlierWriter() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(true, true, true));
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ArtMeshSourceDouble mesh = new ArtMeshSourceDouble(
                new HostId("MeshTopo1"), "Face", false, true, new float[] {0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f}, new int[] {
                    0, 1, 2, 0, 2, 3
                });
        final TopologyUndoDouble firstWrapper =
                new TopologyUndoDouble(mesh, new float[] {0f, 0f, 1f, 0f, 0f, 1f}, new int[] {0, 1, 2});
        final TopologyUndoDouble secondWrapper =
                new TopologyUndoDouble(mesh, new float[] {0f, 0f, 2f, 0f, 0f, 2f}, new int[] {0, 1, 2});

        final GroupEntry group = new GroupEntry("Edit mesh topology twice");
        group.children.add(new SimpleEntry(firstWrapper, firstWrapper, null));
        group.children.add(new SimpleEntry(secondWrapper, secondWrapper, null));

        final HistoryGroup decoded = decodeGroup(registry, resolver, group);
        assertEquals(2, decoded.children().size());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, decoded.children().get(0).detailLevel());
        assertEquals(Optional.of(POST_UNAVAILABLE), decoded.children().get(0).degradationCode());
        assertEquals(HistoryAction.DetailLevel.FULL, decoded.children().get(1).detailLevel());
        assertEquals(
                Optional.of("meshTopology"),
                decoded.children().get(1).changes().get(0).property());
    }

    @Test
    void repeatedArtPathBrushWritesWithDistinctWrappersWithholdEarlierWriter() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(true, true, true));
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ArtPathBrushDouble brush = new ArtPathBrushDouble(new HostGuid("brush-1"), "FinalBrush");
        final BrushUndoDouble firstWrapper = new BrushUndoDouble(brush, "InitialBrush");
        final BrushUndoDouble secondWrapper = new BrushUndoDouble(brush, "MidBrush");

        final GroupEntry group = new GroupEntry("Rename brush twice");
        group.children.add(new SimpleEntry(firstWrapper, firstWrapper, null));
        group.children.add(new SimpleEntry(secondWrapper, secondWrapper, null));

        final HistoryGroup decoded = decodeGroup(registry, resolver, group);
        assertEquals(2, decoded.children().size());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, decoded.children().get(0).detailLevel());
        assertEquals(Optional.of(POST_UNAVAILABLE), decoded.children().get(0).degradationCode());
        assertEquals(HistoryAction.DetailLevel.FULL, decoded.children().get(1).detailLevel());
        assertSingleChange(decoded.children().get(1), "name", "MidBrush", "FinalBrush");
    }

    @Test
    void repeatedSceneBasicDataWritesWithDistinctWrappersWithholdEarlierWriter() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(true, true, true));
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final SceneTimelineInfoDouble timeline = new SceneTimelineInfoDouble(10, 20);
        final SceneSourceDouble scene = new SceneSourceDouble(new HostGuid("scene-1"), "SceneFinal", timeline);
        final SceneBasicUndoDouble firstWrapper = new SceneBasicUndoDouble(scene, "SceneInit");
        final SceneBasicUndoDouble secondWrapper = new SceneBasicUndoDouble(scene, "SceneMid");

        final GroupEntry group = new GroupEntry("Rename scene twice");
        group.children.add(new SimpleEntry(firstWrapper, firstWrapper, null));
        group.children.add(new SimpleEntry(secondWrapper, secondWrapper, null));

        final HistoryGroup decoded = decodeGroup(registry, resolver, group);
        assertEquals(2, decoded.children().size());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, decoded.children().get(0).detailLevel());
        assertEquals(Optional.of(POST_UNAVAILABLE), decoded.children().get(0).degradationCode());
        assertEquals(HistoryAction.DetailLevel.FULL, decoded.children().get(1).detailLevel());
        assertSingleChange(decoded.children().get(1), "name", "SceneMid", "SceneFinal");
    }

    @Test
    void repeatedSceneSelectionInfoWritesWithDistinctWrappersWithholdEarlierWriter() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(true, true, true));
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final SceneTimelineInfoDouble timeline = new SceneTimelineInfoDouble(15, 30);
        final SceneSourceDouble scene = new SceneSourceDouble(new HostGuid("scene-sel-1"), "Scene1", timeline);
        final SceneSelectionUndoDouble firstWrapper = new SceneSelectionUndoDouble(scene, 0, 10);
        final SceneSelectionUndoDouble secondWrapper = new SceneSelectionUndoDouble(scene, 5, 20);

        final GroupEntry group = new GroupEntry("Change timeline selection twice");
        group.children.add(new SimpleEntry(firstWrapper, firstWrapper, null));
        group.children.add(new SimpleEntry(secondWrapper, secondWrapper, null));

        final HistoryGroup decoded = decodeGroup(registry, resolver, group);
        assertEquals(2, decoded.children().size());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, decoded.children().get(0).detailLevel());
        assertEquals(Optional.of(POST_UNAVAILABLE), decoded.children().get(0).degradationCode());
        assertEquals(HistoryAction.DetailLevel.FULL, decoded.children().get(1).detailLevel());
    }

    @Test
    void repeatedTrackBasicDataWritesWithDistinctWrappersWithholdEarlierWriter() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(true, true, true));
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final FormAnimationSetDouble animSet = new FormAnimationSetDouble(Map.of(), Map.of());
        final TrackSourceDouble track = new TrackSourceDouble(new HostGuid("track-1"), "TrackFinal", animSet);
        final TrackBasicUndoDouble firstWrapper = new TrackBasicUndoDouble(track, "TrackInit");
        final TrackBasicUndoDouble secondWrapper = new TrackBasicUndoDouble(track, "TrackMid");

        final GroupEntry group = new GroupEntry("Rename track twice");
        group.children.add(new SimpleEntry(firstWrapper, firstWrapper, null));
        group.children.add(new SimpleEntry(secondWrapper, secondWrapper, null));

        final HistoryGroup decoded = decodeGroup(registry, resolver, group);
        assertEquals(2, decoded.children().size());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, decoded.children().get(0).detailLevel());
        assertEquals(Optional.of(POST_UNAVAILABLE), decoded.children().get(0).degradationCode());
        assertEquals(HistoryAction.DetailLevel.FULL, decoded.children().get(1).detailLevel());
        assertSingleChange(decoded.children().get(1), "name", "TrackMid", "TrackFinal");
    }

    @Test
    void repeatedTrackFormAnimationWritesWithDistinctWrappersWithholdEarlierWriter() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(true, true, true));
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final FormAnimationSetDouble liveSet =
                new FormAnimationSetDouble(Map.of("g1", List.of("kf1", "kf2")), Map.of());
        final TrackSourceDouble track = new TrackSourceDouble(new HostGuid("track-fa-1"), "ModelTrack", liveSet);
        final TrackFormAnimUndoDouble firstWrapper =
                new TrackFormAnimUndoDouble(track, new FormAnimationSetDouble(Map.of(), Map.of()));
        final TrackFormAnimUndoDouble secondWrapper =
                new TrackFormAnimUndoDouble(track, new FormAnimationSetDouble(Map.of("g1", List.of("kf1")), Map.of()));

        final GroupEntry group = new GroupEntry("Edit track form animation twice");
        group.children.add(new SimpleEntry(firstWrapper, firstWrapper, null));
        group.children.add(new SimpleEntry(secondWrapper, secondWrapper, null));

        final HistoryGroup decoded = decodeGroup(registry, resolver, group);
        assertEquals(2, decoded.children().size());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, decoded.children().get(0).detailLevel());
        assertEquals(Optional.of(POST_UNAVAILABLE), decoded.children().get(0).degradationCode());
        assertEquals(HistoryAction.DetailLevel.FULL, decoded.children().get(1).detailLevel());
    }

    @Test
    void crossDecoderSimpleWrapperFollowedByPropertyUndoWithholdsEarlierWrapper() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(true, true, true));
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ArtMeshSourceDouble mesh = new ArtMeshSourceDouble(new HostId("MeshCross1"), "PropFinal", false, true);
        final ArtMeshBasicDataDouble wrapper = new ArtMeshBasicDataDouble(mesh, "WrapperBefore", false, true);
        final KMutableProperty1<ArtMeshSourceDouble, String> nameProp =
                new TestKotlinMutableProperty<>("name", ArtMeshSourceDouble::getLocalName);

        final GroupEntry group = new GroupEntry("Wrapper then PropertyUndo");
        group.children.add(new SimpleEntry(wrapper, wrapper, null));
        group.children.add(new PropertyEntry("Set name", mesh, nameProp, "PropBefore"));

        final HistoryGroup decoded = decodeGroup(registry, resolver, group);
        assertEquals(2, decoded.children().size());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, decoded.children().get(0).detailLevel());
        assertEquals(Optional.of(POST_UNAVAILABLE), decoded.children().get(0).degradationCode());
        assertEquals(HistoryAction.DetailLevel.FULL, decoded.children().get(1).detailLevel());
    }

    @Test
    void crossDecoderSimpleWrapperFollowedByKeyFormGridUndoWithholdsEarlierWrapper() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(true, true, true));
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ArtMeshSourceDouble mesh = new ArtMeshSourceDouble(new HostId("MeshGrid1"), "After", false, true);
        final ArtMeshBasicDataDouble wrapper = new ArtMeshBasicDataDouble(mesh, "Before", false, true);

        final GroupEntry group = new GroupEntry("Wrapper then KeyFormGridUndo");
        group.children.add(new SimpleEntry(wrapper, wrapper, null));
        group.children.add(new KeyFormGridEntry(mesh, List.of("kf1"), new KeyformGridDouble(List.of("b1"))));

        final HistoryGroup decoded = decodeGroup(registry, resolver, group);
        assertEquals(2, decoded.children().size());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, decoded.children().get(0).detailLevel());
        assertEquals(Optional.of(POST_UNAVAILABLE), decoded.children().get(0).degradationCode());
        assertEquals(HistoryAction.DetailLevel.FULL, decoded.children().get(1).detailLevel());
    }

    @Test
    void crossDecoderSimpleWrapperFollowedByDirectControllableSimpleUndoWithholdsEarlierWrapper() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(true, true, true));
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ArtMeshSourceDouble mesh = new ArtMeshSourceDouble(new HostId("MeshDirect1"), "After", true, false);
        final ArtMeshBasicDataDouble wrapper = new ArtMeshBasicDataDouble(mesh, "Before", false, true);
        final ArtMeshSourceDouble directSnapshot =
                new ArtMeshSourceDouble(new HostId("MeshDirect1"), "After", false, true);

        final GroupEntry group = new GroupEntry("Wrapper then direct SimpleUndo");
        group.children.add(new SimpleEntry(wrapper, wrapper, null));
        group.children.add(new SimpleEntry(mesh, directSnapshot, null));

        final HistoryGroup decoded = decodeGroup(registry, resolver, group);
        assertEquals(2, decoded.children().size());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, decoded.children().get(0).detailLevel());
        assertEquals(Optional.of(POST_UNAVAILABLE), decoded.children().get(0).degradationCode());
        assertEquals(HistoryAction.DetailLevel.FULL, decoded.children().get(1).detailLevel());
    }

    @Test
    void crossDecoderTrackFormAnimationWrapperFollowedByFormAnimationUndoWithholdsEarlierWrapper() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(true, true, true));
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final FormAnimationSetDouble liveSet =
                new FormAnimationSetDouble(Map.of("g1", List.of("kf1", "kf2")), Map.of());
        final TrackSourceDouble track = new TrackSourceDouble(new HostGuid("track-cross-1"), "ModelTrack", liveSet);
        final TrackFormAnimUndoDouble wrapper =
                new TrackFormAnimUndoDouble(track, new FormAnimationSetDouble(Map.of(), Map.of()));
        final FormAnimationEntry formAnimUndo = new FormAnimationEntry(
                liveSet, List.of(), List.of(new HostGuid("g1")), Map.of("g1", "oldFrame"), Map.of(), 10, false, false);

        final GroupEntry group = new GroupEntry("TrackFormAnim wrapper then FormAnimationUndo");
        group.children.add(new SimpleEntry(wrapper, wrapper, null));
        group.children.add(formAnimUndo);

        final HistoryGroup decoded = decodeGroup(registry, resolver, group);
        assertEquals(2, decoded.children().size());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, decoded.children().get(0).detailLevel());
        assertEquals(Optional.of(POST_UNAVAILABLE), decoded.children().get(0).degradationCode());
    }

    @Test
    void crossDecoderTrackFormAnimationWrapperFollowedByFormEditEffectPropertyUndoWithholdsEarlierWrapper() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(true, true, true));
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final FormAnimationSetDouble liveSet = new FormAnimationSetDouble(Map.of("g1", List.of("kf1")), Map.of());
        final FormEditEffectDouble liveEffect = new FormEditEffectDouble(true, true, false);
        final TrackSourceDouble track =
                new TrackSourceDouble(new HostGuid("track-form-edit-1"), "ModelTrack", liveSet, liveEffect);
        final TrackFormAnimUndoDouble wrapper =
                new TrackFormAnimUndoDouble(track, liveSet, new FormEditEffectDouble(false, false, false));
        final KMutableProperty1<FormEditEffectDouble, Boolean> applyEditProp =
                new TestKotlinMutableProperty<>("applyEditResult", FormEditEffectDouble::isApplyEditResult);

        final GroupEntry group = new GroupEntry("TrackFormAnim wrapper then FormEditEffect PropertyUndo");
        group.children.add(new SimpleEntry(wrapper, wrapper, null));
        group.children.add(new PropertyEntry("Toggle applyEditResult", liveEffect, applyEditProp, false));

        final HistoryGroup decoded = decodeGroup(registry, resolver, group);
        assertEquals(2, decoded.children().size());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, decoded.children().get(0).detailLevel());
        assertEquals(Optional.of(POST_UNAVAILABLE), decoded.children().get(0).degradationCode());
        assertTrue(decoded.children().get(0).changes().isEmpty());
    }

    @Test
    void nonModelTrackSkipsTrackModelGuardWithoutFalseConflictOrFailure() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(true, true, true));
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final BaseTrackSourceDouble nonModelTrack =
                new BaseTrackSourceDouble(new HostGuid("track-sound-1"), "SoundTrack");
        final TrackFormAnimUndoDouble trackWrapper = new TrackFormAnimUndoDouble(
                nonModelTrack, new FormAnimationSetDouble(Map.of("g1", List.of("kf1")), Map.of()), null);

        try (HistoryDecoderRuntime runtime = HistoryDecoderRuntime.open(resolver)) {
            final SimpleUndoWriterTargetResolver.TargetResolution resolution =
                    SimpleUndoWriterTargetResolver.resolveWriterTargets(
                            resolver, NativeHistoryDecodeContext.writerTargetLookup(resolver, runtime), trackWrapper);
            assertTrue(resolution.resolved());
            assertTrue(resolution.unwrapped());
            assertEquals(1, resolution.targets().size());
            assertTrue(resolution.targets().get(0) == nonModelTrack);
        }

        final ArtMeshSourceDouble unrelatedMesh =
                new ArtMeshSourceDouble(new HostId("MeshUnrelated"), "After", false, true);
        final ArtMeshBasicDataDouble meshWrapper = new ArtMeshBasicDataDouble(unrelatedMesh, "Before", false, true);

        final GroupEntry group = new GroupEntry("Non-model track wrapper with unrelated mesh edit");
        group.children.add(new SimpleEntry(trackWrapper, trackWrapper, null));
        group.children.add(new SimpleEntry(meshWrapper, meshWrapper, null));

        final HistoryGroup decoded = decodeGroup(registry, resolver, group);
        assertEquals(2, decoded.children().size());
        assertEquals(HistoryAction.DetailLevel.FULL, decoded.children().get(0).detailLevel());
        assertTrue(decoded.children().get(0).degradationCode().isEmpty());
        assertEquals(HistoryAction.DetailLevel.FULL, decoded.children().get(1).detailLevel());
        assertTrue(decoded.children().get(1).degradationCode().isEmpty());
        assertSingleChange(decoded.children().get(1), "name", "Before", "After");
    }

    @Test
    void failClosedWhenTrackFormEditAliasIsMissing() {
        final VerifiedMemberResolver noTrackFormEditAlias = resolver(fullSelectors(true, true, true, false));
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final TrackSourceDouble track = new TrackSourceDouble(
                new HostGuid("track-missing-form-edit"), "Track", new FormAnimationSetDouble(Map.of(), Map.of()));
        final TrackFormAnimUndoDouble trackFormWrapper =
                new TrackFormAnimUndoDouble(track, new FormAnimationSetDouble(Map.of(), Map.of()));

        try (HistoryDecoderRuntime runtime = HistoryDecoderRuntime.open(noTrackFormEditAlias)) {
            final SimpleUndoWriterTargetResolver.TargetResolution resolution =
                    SimpleUndoWriterTargetResolver.resolveWriterTargets(
                            noTrackFormEditAlias,
                            NativeHistoryDecodeContext.writerTargetLookup(noTrackFormEditAlias, runtime),
                            trackFormWrapper);
            assertFalse(resolution.resolved());
            assertTrue(resolution.targets().isEmpty());
        }

        final ArtMeshSourceDouble mesh = new ArtMeshSourceDouble(new HostId("MeshSafeFormEdit"), "After", false, true);
        final ArtMeshBasicDataDouble validFirst = new ArtMeshBasicDataDouble(mesh, "Before", false, true);
        final GroupEntry group = new GroupEntry("Missing form-edit alias fail-closed");
        group.children.add(new SimpleEntry(validFirst, validFirst, null));
        group.children.add(new SimpleEntry(trackFormWrapper, trackFormWrapper, null));

        final HistoryGroup decoded = decodeGroup(registry, noTrackFormEditAlias, group);
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, decoded.children().get(0).detailLevel());
        assertEquals(Optional.of(POST_UNAVAILABLE), decoded.children().get(0).degradationCode());
    }

    @Test
    void crossDecoderSceneSelectionWrapperFollowedByTimelinePropertyUndoWithholdsEarlierWrapper() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(true, true, true));
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final SceneTimelineInfoDouble timeline = new SceneTimelineInfoDouble(20, 40);
        final SceneSourceDouble scene = new SceneSourceDouble(new HostGuid("scene-cross-1"), "Scene1", timeline);
        final SceneSelectionUndoDouble wrapper = new SceneSelectionUndoDouble(scene, 0, 10);
        final KMutableProperty1<SceneTimelineInfoDouble, Integer> startFrameProp =
                new TestKotlinMutableProperty<>("selectStartFrame", SceneTimelineInfoDouble::getSelectStartFrame);

        final GroupEntry group = new GroupEntry("SceneSelection wrapper then timeline PropertyUndo");
        group.children.add(new SimpleEntry(wrapper, wrapper, null));
        group.children.add(new PropertyEntry("Set start frame", timeline, startFrameProp, 10));

        final HistoryGroup decoded = decodeGroup(registry, resolver, group);
        assertEquals(2, decoded.children().size());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, decoded.children().get(0).detailLevel());
        assertEquals(Optional.of(POST_UNAVAILABLE), decoded.children().get(0).degradationCode());
    }

    @Test
    void batchGroupUndoAcrossDistinctUnderlyingObjectsPreservesFullDetailForEveryChild() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(true, true, true));
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final GroupEntry group = new GroupEntry("Batch toggle visibility");
        for (int i = 0; i < 5; i++) {
            final ArtMeshSourceDouble mesh = new ArtMeshSourceDouble(new HostId("Mesh" + i), "Mesh" + i, false, false);
            final ArtMeshBasicDataDouble wrapper = new ArtMeshBasicDataDouble(mesh, "Mesh" + i, false, true);
            group.children.add(new SimpleEntry(wrapper, wrapper, null));
        }

        final HistoryGroup decoded = decodeGroup(registry, resolver, group);
        assertEquals(5, decoded.children().size());
        for (int i = 0; i < 5; i++) {
            final HistoryEntryDetail child = decoded.children().get(i);
            assertEquals(HistoryAction.DetailLevel.FULL, child.detailLevel(), "Child " + i + " must remain FULL");
            assertTrue(child.degradationCode().isEmpty());
            assertSingleChange(
                    child, "visible", HistoryVocabulary.encodeBoolean(true), HistoryVocabulary.encodeBoolean(false));
        }
    }

    @Test
    void failClosedWhenWrapperOriginalReturnsNullOrThrowsOrIsUnauthorized() {
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        // 1. Null originalData on second wrapper -> fails closed and withholds earlier writer on distinct mesh
        final VerifiedMemberResolver full = resolver(fullSelectors(true, true, true));
        final ArtMeshSourceDouble mesh = new ArtMeshSourceDouble(new HostId("MeshSafe"), "After", false, true);
        final ArtMeshBasicDataDouble validFirst = new ArtMeshBasicDataDouble(mesh, "Before", false, true);
        final ArtMeshBasicDataDouble nullOriginalSecond = new ArtMeshBasicDataDouble(null, "Broken", false, true);

        final GroupEntry nullGroup = new GroupEntry("Null original fail-closed");
        nullGroup.children.add(new SimpleEntry(validFirst, validFirst, null));
        nullGroup.children.add(new SimpleEntry(nullOriginalSecond, nullOriginalSecond, null));
        final HistoryGroup nullDecoded = decodeGroup(registry, full, nullGroup);
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, nullDecoded.children().get(0).detailLevel());
        assertEquals(
                Optional.of(POST_UNAVAILABLE), nullDecoded.children().get(0).degradationCode());

        // 2. Throwing originalData on second wrapper -> fails closed
        final ThrowingArtMeshBasicDataDouble throwingSecond = new ThrowingArtMeshBasicDataDouble();
        final List<StaticSelector> throwingSelectors = new ArrayList<>(fullSelectors(true, true, true));
        throwingSelectors.removeIf(s -> s.alias().equals("cubism.editor-history.semantic.basic-data.part.class"));
        throwingSelectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.part.class",
                internal(ThrowingArtMeshBasicDataDouble.class)));
        final VerifiedMemberResolver throwingResolver = resolver(throwingSelectors);

        final GroupEntry throwGroup = new GroupEntry("Throwing original fail-closed");
        throwGroup.children.add(new SimpleEntry(validFirst, validFirst, null));
        throwGroup.children.add(new SimpleEntry(throwingSecond, throwingSecond, null));
        final HistoryGroup throwDecoded = decodeGroup(registry, throwingResolver, throwGroup);
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                throwDecoded.children().get(0).detailLevel());
        assertEquals(
                Optional.of(POST_UNAVAILABLE), throwDecoded.children().get(0).degradationCode());

        // 3. Unauthorized originalData alias for brush wrapper -> fails closed
        final VerifiedMemberResolver noBrushOriginal = resolver(fullSelectors(false, true, true));
        final ArtPathBrushDouble brush = new ArtPathBrushDouble(new HostGuid("brush-unauth"), "AfterBrush");
        final BrushUndoDouble brushWrapper = new BrushUndoDouble(brush, "BeforeBrush");

        final GroupEntry unauthOriginalGroup = new GroupEntry("Unauthorized original fail-closed");
        unauthOriginalGroup.children.add(new SimpleEntry(validFirst, validFirst, null));
        unauthOriginalGroup.children.add(new SimpleEntry(brushWrapper, brushWrapper, null));
        final HistoryGroup unauthOriginalDecoded = decodeGroup(registry, noBrushOriginal, unauthOriginalGroup);
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                unauthOriginalDecoded.children().get(0).detailLevel());
        assertEquals(
                Optional.of(POST_UNAVAILABLE),
                unauthOriginalDecoded.children().get(0).degradationCode());

        // 4. Unauthorized secondary live-read alias (LIVE_SCENE_TIMELINE_INFO) -> fails closed
        final VerifiedMemberResolver noTimelineAlias = resolver(fullSelectors(true, false, true));
        final SceneSourceDouble scene =
                new SceneSourceDouble(new HostGuid("scene-unauth"), "Scene", new SceneTimelineInfoDouble(1, 2));
        final SceneSelectionUndoDouble sceneSelWrapper = new SceneSelectionUndoDouble(scene, 0, 1);

        final GroupEntry unauthSecondaryGroup = new GroupEntry("Unauthorized secondary fail-closed");
        unauthSecondaryGroup.children.add(new SimpleEntry(validFirst, validFirst, null));
        unauthSecondaryGroup.children.add(new SimpleEntry(sceneSelWrapper, sceneSelWrapper, null));
        final HistoryGroup unauthSecondaryDecoded = decodeGroup(registry, noTimelineAlias, unauthSecondaryGroup);
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                unauthSecondaryDecoded.children().get(0).detailLevel());
        assertEquals(
                Optional.of(POST_UNAVAILABLE),
                unauthSecondaryDecoded.children().get(0).degradationCode());

        // 5. Unauthorized secondary live-read alias (LIVE_TRACK_FORM_ANIM_SET) -> fails closed
        final VerifiedMemberResolver noTrackAnimSetAlias = resolver(fullSelectors(true, true, false));
        final TrackSourceDouble track = new TrackSourceDouble(
                new HostGuid("track-unauth"), "Track", new FormAnimationSetDouble(Map.of(), Map.of()));
        final TrackFormAnimUndoDouble trackFormWrapper =
                new TrackFormAnimUndoDouble(track, new FormAnimationSetDouble(Map.of(), Map.of()));

        final GroupEntry unauthTrackSecondaryGroup = new GroupEntry("Unauthorized track secondary fail-closed");
        unauthTrackSecondaryGroup.children.add(new SimpleEntry(validFirst, validFirst, null));
        unauthTrackSecondaryGroup.children.add(new SimpleEntry(trackFormWrapper, trackFormWrapper, null));
        final HistoryGroup unauthTrackSecondaryDecoded =
                decodeGroup(registry, noTrackAnimSetAlias, unauthTrackSecondaryGroup);
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                unauthTrackSecondaryDecoded.children().get(0).detailLevel());
        assertEquals(
                Optional.of(POST_UNAVAILABLE),
                unauthTrackSecondaryDecoded.children().get(0).degradationCode());
    }

    private static HistoryGroup decodeGroup(
            final NativeHistoryDecoderRegistry registry,
            final VerifiedMemberResolver resolver,
            final GroupEntry group) {
        final NativeHistoryDecodeResult result = registry.decode(resolver, group, group.presentationName(), true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome(), result.diagnosticId());
        return result.detail().orElseThrow().group().orElseThrow();
    }

    private static void assertSingleChange(
            final HistoryEntryDetail detail, final String property, final String before, final String after) {
        assertEquals(1, detail.changes().size(), "Expected single change on " + detail);
        final HistoryChange change = detail.changes().get(0);
        assertEquals(Optional.of(property), change.property());
        assertEquals(Optional.of(before), change.before());
        assertEquals(Optional.of(after), change.after());
    }

    private static VerifiedMemberResolver resolver(final List<StaticSelector> selectors) {
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                selectors,
                GroupUndoWriterTargetUnwrapRegressionTest.class.getClassLoader());
    }

    private static List<StaticSelector> fullSelectors(
            final boolean includeBrushOriginal,
            final boolean includeSceneTimelineInfo,
            final boolean includeTrackFormAnimSet) {
        return fullSelectors(includeBrushOriginal, includeSceneTimelineInfo, includeTrackFormAnimSet, true);
    }

    private static List<StaticSelector> fullSelectors(
            final boolean includeBrushOriginal,
            final boolean includeSceneTimelineInfo,
            final boolean includeTrackFormAnimSet,
            final boolean includeTrackFormEdit) {
        final List<StaticSelector> s = new ArrayList<>();
        // Group + Simple + entry presentation name
        s.add(StaticSelector.classSelector("cubism.editor-history.semantic.group.class", internal(GroupEntry.class)));
        s.add(method("cubism.editor-history.semantic.group.edits", GroupEntry.class, "children", "()Ljava/util/List;"));
        s.add(method("cubism.editor-history.semantic.group.count", GroupEntry.class, "count", "()I"));
        s.add(method(
                "cubism.editor-history.entry.presentation-name",
                BaseEntry.class,
                "presentationName",
                "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector("cubism.editor-history.semantic.simple.class", internal(SimpleEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.simple.target", SimpleEntry.class, "target", "()Ljava/lang/Object;"));
        s.add(method("cubism.editor-history.semantic.simple.undo", SimpleEntry.class, "undo", "()Ljava/lang/Object;"));
        s.add(method("cubism.editor-history.semantic.simple.redo", SimpleEntry.class, "redo", "()Ljava/lang/Object;"));

        // PropertyUndo
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.property.class", internal(PropertyEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.property.name",
                PropertyEntry.class,
                "presentationName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-history.semantic.property.object",
                PropertyEntry.class,
                "getObject",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.property.property",
                PropertyEntry.class,
                "getProperty",
                desc(KMutableProperty1.class)));
        s.add(method(
                "cubism.editor-history.semantic.property.previous",
                PropertyEntry.class,
                "getPrevValue",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.property.post",
                PropertyEntry.class,
                "getPostValue",
                "()Ljava/lang/Object;"));
        s.add(method("cubism.editor-history.semantic.property.can-redo", PropertyEntry.class, "canRedo", "()Z"));

        // KeyFormGridUndo
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.keyform-grid-undo.class", internal(KeyFormGridEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.keyform-grid-undo.target",
                KeyFormGridEntry.class,
                "getTarget",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.keyform-grid-undo.before",
                KeyFormGridEntry.class,
                "getBeforeKeyforms",
                "()Ljava/util/List;"));
        s.add(method(
                "cubism.editor-history.semantic.keyform-grid-undo.after",
                KeyFormGridEntry.class,
                "getAfterKeyforms",
                "()Ljava/util/List;"));
        s.add(method(
                "cubism.editor-history.semantic.keyform-grid-undo.before-grid",
                KeyFormGridEntry.class,
                "getBeforeGrid",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.keyform-grid-undo.after-grid",
                KeyFormGridEntry.class,
                "getAfterGrid",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-model.parameter-controllable.keyforms",
                ControllableSourceDouble.class,
                "getKeyforms",
                "()Ljava/util/List;"));
        s.add(method(
                "cubism.editor-model.parameter-controllable.keyform-grid",
                ControllableSourceDouble.class,
                "getKeyformGrid",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-model.keyform-grid.bindings",
                KeyformGridDouble.class,
                "getBindings",
                "()Ljava/util/List;"));

        // FormAnimationUndo
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.form-animation.class", internal(FormAnimationEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.form-animation.form-animation-set",
                FormAnimationEntry.class,
                "getFormAnimationSet",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.form-animation.frame-pos",
                FormAnimationEntry.class,
                "getFramePos",
                "()I"));
        s.add(method(
                "cubism.editor-history.semantic.form-animation.is-local", FormAnimationEntry.class, "isLocal", "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.form-animation.selected-objects",
                FormAnimationEntry.class,
                "getSelectedObjects",
                "()Ljava/util/Collection;"));
        s.add(method(
                "cubism.editor-history.semantic.form-animation.selected-guids",
                FormAnimationEntry.class,
                "getSelectedGuids",
                "()Ljava/util/Collection;"));
        s.add(method(
                "cubism.editor-history.semantic.form-animation.prev-frames",
                FormAnimationEntry.class,
                "getPrevFrames",
                "()Ljava/util/Map;"));
        s.add(method(
                "cubism.editor-history.semantic.form-animation.post-frames",
                FormAnimationEntry.class,
                "getPostFrames",
                "()Ljava/util/Map;"));

        // Controllable sources & BasicData_forUndo + Alias + Topology
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.art-mesh-source.class", internal(ArtMeshSourceDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.art-path-source.class", internal(UnusedArtPathSourceDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.warp-source.class", internal(UnusedWarpSourceDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.rotation-source.class", internal(UnusedRotationSourceDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.part-source.class", internal(UnusedPartSourceDouble.class)));
        s.add(method("cubism.editor-model.part-source.id", UnusedPartSourceDouble.class, "getId", desc(HostId.class)));
        s.add(method("cubism.editor-model.part-id.value", HostId.class, "value", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.glue-source.class", internal(UnusedGlueSourceDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.alias-source.class", internal(AliasSourceDouble.class)));
        s.add(method("cubism.editor-model.id.value", HostId.class, "value", "()Ljava/lang/String;"));
        s.add(method("cubism.editor-model.guid.value", HostGuid.class, "value", "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.id",
                ControllableSourceDouble.class,
                "getId",
                desc(HostId.class)));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.local-name",
                ControllableSourceDouble.class,
                "getLocalName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.locked",
                ControllableSourceDouble.class,
                "isLocked",
                "()Z"));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.visible",
                ControllableSourceDouble.class,
                "isVisible",
                "()Z"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.class", internal(BaseBasicDataDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.art-mesh.class", internal(ArtMeshBasicDataDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.alias.class", internal(AliasBasicDataDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.original",
                BaseBasicDataDouble.class,
                "getOriginalData",
                desc(ControllableSourceDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.local-name",
                BaseBasicDataDouble.class,
                "getLocalName",
                "()Ljava/lang/String;"));
        s.add(method("cubism.editor-history.semantic.basic-data.locked", BaseBasicDataDouble.class, "isLocked", "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.visible", BaseBasicDataDouble.class, "isVisible", "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.art-mesh.culling",
                ArtMeshBasicDataDouble.class,
                "isCulling",
                "()Z"));
        s.add(method("cubism.editor-model.art-mesh-source.culling", ArtMeshSourceDouble.class, "isCulling", "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.alias.reference-object-guid",
                AliasBasicDataDouble.class,
                "getReferenceObjectGuid",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.alias.use-offscreen",
                AliasBasicDataDouble.class,
                "isUseOffscreen",
                "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.alias.invert-clipping-mask",
                AliasBasicDataDouble.class,
                "isInvertClippingMask",
                "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.alias.color-composition",
                AliasBasicDataDouble.class,
                "getColorComposition",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.alias.alpha-composition",
                AliasBasicDataDouble.class,
                "getAlphaComposition",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-model.alias-source.reference-object-guid",
                AliasSourceDouble.class,
                "getReferenceObjectGuid",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-model.alias-source.use-offscreen", AliasSourceDouble.class, "isUseOffscreen", "()Z"));
        s.add(method(
                "cubism.editor-model.alias-source.invert-clipping-mask",
                AliasSourceDouble.class,
                "isInvertClippingMask",
                "()Z"));
        s.add(method(
                "cubism.editor-model.alias-source.color-composition",
                AliasSourceDouble.class,
                "getColorComposition",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-model.alias-source.alpha-composition",
                AliasSourceDouble.class,
                "getAlphaComposition",
                "()Ljava/lang/Object;"));

        // ArtMeshTopology_forUndo
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.art-mesh-topology.class", internal(TopologyUndoDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.art-mesh-topology.original",
                TopologyUndoDouble.class,
                "getOriginalData",
                desc(ArtMeshSourceDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.art-mesh-topology.positions",
                TopologyUndoDouble.class,
                "getPositions",
                "()[F"));
        s.add(method(
                "cubism.editor-history.semantic.art-mesh-topology.indices",
                TopologyUndoDouble.class,
                "getIndices",
                "()[I"));
        s.add(method(
                "cubism.editor-history.semantic.art-mesh-topology.uvs", TopologyUndoDouble.class, "getUvs", "()[F"));
        s.add(method(
                "cubism.editor-history.semantic.art-mesh-topology.culling",
                TopologyUndoDouble.class,
                "isCulling",
                "()Z"));
        s.add(method(
                "cubism.editor-model.art-mesh-source.positions", ArtMeshSourceDouble.class, "getPositions", "()[F"));
        s.add(method("cubism.editor-model.art-mesh-source.indices", ArtMeshSourceDouble.class, "getIndices", "()[I"));
        s.add(method("cubism.editor-model.art-mesh-source.uvs", ArtMeshSourceDouble.class, "getUvs", "()[F"));

        // ArtPathBrush_forUndo
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.art-path-brush-undo.class", internal(BrushUndoDouble.class)));
        if (includeBrushOriginal) {
            s.add(method(
                    "cubism.editor-history.semantic.art-path-brush-undo.original",
                    BrushUndoDouble.class,
                    "getOriginalData",
                    desc(ArtPathBrushDouble.class)));
        }
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-undo.name",
                BrushUndoDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-undo.drawing-curve-type",
                BrushUndoDouble.class,
                "getDrawingCurveType",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-undo.width-coefficient",
                BrushUndoDouble.class,
                "getWidthCoefficient",
                "()F"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.art-path-brush.class", internal(ArtPathBrushDouble.class)));
        s.add(method("cubism.editor-model.art-path-brush.id", ArtPathBrushDouble.class, "getId", desc(HostId.class)));
        s.add(method(
                "cubism.editor-model.art-path-brush.guid", ArtPathBrushDouble.class, "getGuid", desc(HostGuid.class)));
        s.add(method(
                "cubism.editor-model.art-path-brush.name",
                ArtPathBrushDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.art-path-brush.drawing-curve-type",
                ArtPathBrushDouble.class,
                "getDrawingCurveType",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-model.art-path-brush.width-coefficient",
                ArtPathBrushDouble.class,
                "getWidthCoefficient",
                "()F"));

        // SceneSourceBasicData_forUndo & SceneSourceSelectionInfo_forUndo
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.scene-source.class", internal(SceneSourceDouble.class)));
        s.add(method(
                "cubism.editor-model.scene-source.guid", SceneSourceDouble.class, "getGuid", desc(HostGuid.class)));
        s.add(method(
                "cubism.editor-model.scene-source.scene-name",
                SceneSourceDouble.class,
                "getSceneName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.scene-source.tag", SceneSourceDouble.class, "getTag", "()Ljava/lang/String;"));
        s.add(method("cubism.editor-model.scene-source.lock-marker", SceneSourceDouble.class, "isLockMarker", "()Z"));
        s.add(method(
                "cubism.editor-model.scene-source.lock-onion-skin-marker",
                SceneSourceDouble.class,
                "isLockOnion",
                "()Z"));
        s.add(method(
                "cubism.editor-model.scene-source.default-curve-type",
                SceneSourceDouble.class,
                "getCurveType",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-model.scene-source.default-part-curve-type",
                SceneSourceDouble.class,
                "getPartCurveType",
                "()Ljava/lang/Object;"));
        s.add(method("cubism.editor-model.scene-source.fix-aspect", SceneSourceDouble.class, "isFixAspect", "()Z"));
        s.add(method(
                "cubism.editor-model.scene-source.target-version",
                SceneSourceDouble.class,
                "getTargetVersion",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-model.scene-source.export-motion-file",
                SceneSourceDouble.class,
                "isExportMotion",
                "()Z"));
        if (includeSceneTimelineInfo) {
            s.add(method(
                    "cubism.editor-model.scene-source.timeline-info",
                    SceneSourceDouble.class,
                    "getTimelineInfo",
                    desc(SceneTimelineInfoDouble.class)));
        }
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.scene-basic-data.class", internal(SceneBasicUndoDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.original",
                SceneBasicUndoDouble.class,
                "getOriginalData",
                desc(SceneSourceDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.scene-name",
                SceneBasicUndoDouble.class,
                "getSceneName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.tag",
                SceneBasicUndoDouble.class,
                "getTag",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.lock-marker",
                SceneBasicUndoDouble.class,
                "isLockMarker",
                "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.lock-onion-skin-marker",
                SceneBasicUndoDouble.class,
                "isLockOnion",
                "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.default-parameter-curve-type",
                SceneBasicUndoDouble.class,
                "getCurveType",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.default-part-curve-type",
                SceneBasicUndoDouble.class,
                "getPartCurveType",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.fix-aspect",
                SceneBasicUndoDouble.class,
                "isFixAspect",
                "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.target-version",
                SceneBasicUndoDouble.class,
                "getTargetVersion",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.export-motion-file",
                SceneBasicUndoDouble.class,
                "isExportMotion",
                "()Z"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.scene-selection-info.class", internal(SceneSelectionUndoDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-selection-info.original",
                SceneSelectionUndoDouble.class,
                "getOriginalData",
                desc(SceneSourceDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-selection-info.select-start-frame",
                SceneSelectionUndoDouble.class,
                "getSelectStartFrame",
                "()Ljava/lang/Integer;"));
        s.add(method(
                "cubism.editor-history.semantic.scene-selection-info.select-end-frame",
                SceneSelectionUndoDouble.class,
                "getSelectEndFrame",
                "()Ljava/lang/Integer;"));
        s.add(method(
                "cubism.editor-history.semantic.scene-selection-info.select-start-row",
                SceneSelectionUndoDouble.class,
                "getSelectStartRow",
                "()Ljava/lang/Integer;"));
        s.add(method(
                "cubism.editor-history.semantic.scene-selection-info.select-end-row",
                SceneSelectionUndoDouble.class,
                "getSelectEndRow",
                "()Ljava/lang/Integer;"));
        s.add(method(
                "cubism.editor-history.semantic.scene-selection-info.absolute-range-start",
                SceneSelectionUndoDouble.class,
                "getAbsStart",
                "()Ljava/lang/Integer;"));
        s.add(method(
                "cubism.editor-history.semantic.scene-selection-info.absolute-range-end",
                SceneSelectionUndoDouble.class,
                "getAbsEnd",
                "()Ljava/lang/Integer;"));
        s.add(method(
                "cubism.editor-history.semantic.scene-selection-info.selected-track",
                SceneSelectionUndoDouble.class,
                "getSelectedTrack",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.scene-selection-info.drag-on",
                SceneSelectionUndoDouble.class,
                "isDragOn",
                "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.scene-selection-info.current-frame-pos",
                SceneSelectionUndoDouble.class,
                "getCurrentFramePos",
                "()I"));
        s.add(method(
                "cubism.editor-history.semantic.scene-selection-info.previous-frame-pos",
                SceneSelectionUndoDouble.class,
                "getPreviousFramePos",
                "()I"));
        s.add(method(
                "cubism.editor-model.scene-timeline-info.select-start-frame",
                SceneTimelineInfoDouble.class,
                "getSelectStartFrame",
                "()Ljava/lang/Integer;"));
        s.add(method(
                "cubism.editor-model.scene-timeline-info.select-end-frame",
                SceneTimelineInfoDouble.class,
                "getSelectEndFrame",
                "()Ljava/lang/Integer;"));
        s.add(method(
                "cubism.editor-model.scene-timeline-info.select-start-row",
                SceneTimelineInfoDouble.class,
                "getSelectStartRow",
                "()Ljava/lang/Integer;"));
        s.add(method(
                "cubism.editor-model.scene-timeline-info.select-end-row",
                SceneTimelineInfoDouble.class,
                "getSelectEndRow",
                "()Ljava/lang/Integer;"));
        s.add(method(
                "cubism.editor-model.scene-timeline-info.absolute-range-start",
                SceneTimelineInfoDouble.class,
                "getAbsStart",
                "()Ljava/lang/Integer;"));
        s.add(method(
                "cubism.editor-model.scene-timeline-info.absolute-range-end",
                SceneTimelineInfoDouble.class,
                "getAbsEnd",
                "()Ljava/lang/Integer;"));
        s.add(method(
                "cubism.editor-model.scene-timeline-info.selected-track",
                SceneTimelineInfoDouble.class,
                "getSelectedTrack",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-model.scene-timeline-info.drag-on", SceneTimelineInfoDouble.class, "isDragOn", "()Z"));
        s.add(method(
                "cubism.editor-model.scene-timeline-info.current-frame-pos",
                SceneTimelineInfoDouble.class,
                "getCurrentFramePos",
                "()I"));
        s.add(method(
                "cubism.editor-model.scene-timeline-info.previous-frame-pos",
                SceneTimelineInfoDouble.class,
                "getPreviousFramePos",
                "()I"));

        // TrackBasicData_forundo & TrackFormAnimationData_forundo
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.track-source.class", internal(BaseTrackSourceDouble.class)));
        s.add(method(
                "cubism.editor-model.track-source.guid", BaseTrackSourceDouble.class, "getGuid", desc(HostGuid.class)));
        s.add(method(
                "cubism.editor-model.track-source.name",
                BaseTrackSourceDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(method("cubism.editor-model.track-source.start", BaseTrackSourceDouble.class, "getStart", "()I"));
        s.add(method(
                "cubism.editor-model.track-source.internal-offset",
                BaseTrackSourceDouble.class,
                "getInternalOffset",
                "()I"));
        s.add(method("cubism.editor-model.track-source.duration", BaseTrackSourceDouble.class, "getDuration", "()I"));
        s.add(method("cubism.editor-model.track-source.editable", BaseTrackSourceDouble.class, "isEditable", "()Z"));
        s.add(method("cubism.editor-model.track-source.visible", BaseTrackSourceDouble.class, "isVisible", "()Z"));
        s.add(method("cubism.editor-model.track-source.mute", BaseTrackSourceDouble.class, "isMute", "()Z"));
        s.add(method("cubism.editor-model.track-source.guide", BaseTrackSourceDouble.class, "isGuide", "()Z"));
        s.add(StaticSelector.classSelector("cubism.editor-model.track-model.class", internal(TrackSourceDouble.class)));
        if (includeTrackFormAnimSet) {
            s.add(method(
                    "cubism.editor-model.track-model.form-animation-set",
                    TrackSourceDouble.class,
                    "getFormAnimationSet",
                    "()Ljava/lang/Object;"));
        }
        if (includeTrackFormEdit) {
            s.add(method(
                    "cubism.editor-model.track-model.form-edit",
                    TrackSourceDouble.class,
                    "getFormEditEffect",
                    desc(FormEditEffectDouble.class)));
        }
        s.add(method(
                "cubism.editor-model.effect-form-edit.apply-edit-result",
                FormEditEffectDouble.class,
                "isApplyEditResult",
                "()Z"));
        s.add(method(
                "cubism.editor-model.effect-form-edit.local-form-animation",
                FormEditEffectDouble.class,
                "isLocalFormAnimation",
                "()Z"));
        s.add(method(
                "cubism.editor-model.effect-form-edit.flatten-view",
                FormEditEffectDouble.class,
                "isFlattenView",
                "()Z"));
        s.add(method(
                "cubism.editor-model.form-animation-set.form-map",
                FormAnimationSetDouble.class,
                "getFormMap",
                "(Z)Ljava/util/HashMap;"));
        s.add(method(
                "cubism.editor-model.form-key-forms.keyframes",
                KeyFormsListDouble.class,
                "getKeyframes",
                "()Ljava/util/List;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.track-basic-data.class", internal(TrackBasicUndoDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.original",
                TrackBasicUndoDouble.class,
                "getOriginalData",
                desc(TrackSourceDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.name",
                TrackBasicUndoDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.start",
                TrackBasicUndoDouble.class,
                "getStart",
                "()I"));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.internal-offset",
                TrackBasicUndoDouble.class,
                "getInternalOffset",
                "()I"));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.duration",
                TrackBasicUndoDouble.class,
                "getDuration",
                "()I"));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.editable",
                TrackBasicUndoDouble.class,
                "isEditable",
                "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.visible",
                TrackBasicUndoDouble.class,
                "isVisible",
                "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.mute", TrackBasicUndoDouble.class, "isMute", "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.guide", TrackBasicUndoDouble.class, "isGuide", "()Z"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.track-form-animation.class", internal(TrackFormAnimUndoDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.track-form-animation.original",
                TrackFormAnimUndoDouble.class,
                "getOriginalData",
                desc(BaseTrackSourceDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.track-form-animation.form-animation-set",
                TrackFormAnimUndoDouble.class,
                "getFormAnimationSet",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.track-form-animation.form-edit-effect",
                TrackFormAnimUndoDouble.class,
                "getFormEditEffect",
                desc(FormEditEffectDouble.class)));

        // Suppress unused import warning on type() if needed
        assertTrue(type(Object.class).startsWith("L"));
        return s;
    }

    public record HostId(String value) {}

    public record HostGuid(String value) {}

    public abstract static class BaseEntry {
        private final String name;
        private final boolean canRedo;

        BaseEntry(final String name, final boolean canRedo) {
            this.name = name;
            this.canRedo = canRedo;
        }

        public String presentationName() {
            return name;
        }

        public boolean canRedo() {
            return canRedo;
        }
    }

    public static final class GroupEntry extends BaseEntry {
        final List<Object> children = new ArrayList<>();

        GroupEntry(final String name) {
            super(name, false);
        }

        public List<Object> children() {
            return children;
        }

        public int count() {
            return children.size();
        }
    }

    public static final class SimpleEntry extends BaseEntry {
        private final Object target;
        private final Object undo;
        private final Object redo;

        SimpleEntry(final Object target, final Object undo, final Object redo) {
            super("Simple", redo != null);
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

    public static final class PropertyEntry extends BaseEntry {
        private final Object object;
        private final KMutableProperty1<?, ?> property;
        private final Object prevValue;

        PropertyEntry(
                final String name,
                final Object object,
                final KMutableProperty1<?, ?> property,
                final Object prevValue) {
            super(name, false);
            this.object = object;
            this.property = property;
            this.prevValue = prevValue;
        }

        public Object getObject() {
            return object;
        }

        public KMutableProperty1<?, ?> getProperty() {
            return property;
        }

        public Object getPrevValue() {
            return prevValue;
        }

        public Object getPostValue() {
            return prevValue;
        }

        @Override
        public String presentationName() {
            return super.presentationName();
        }

        @Override
        public boolean canRedo() {
            return super.canRedo();
        }
    }

    public static final class KeyformGridDouble {
        private final List<Object> bindings;

        KeyformGridDouble(final List<Object> bindings) {
            this.bindings = bindings;
        }

        public List<Object> getBindings() {
            return bindings;
        }
    }

    public static final class KeyFormGridEntry extends BaseEntry {
        private final Object target;
        private final List<Object> beforeKeyforms;
        private final Object beforeGrid;

        KeyFormGridEntry(final Object target, final List<Object> beforeKeyforms, final Object beforeGrid) {
            super("KeyformGrid", false);
            this.target = target;
            this.beforeKeyforms = beforeKeyforms;
            this.beforeGrid = beforeGrid;
        }

        public Object getTarget() {
            return target;
        }

        public List<Object> getBeforeKeyforms() {
            return beforeKeyforms;
        }

        public List<Object> getAfterKeyforms() {
            return List.of();
        }

        public Object getBeforeGrid() {
            return beforeGrid;
        }

        public Object getAfterGrid() {
            return null;
        }
    }

    public static final class FormAnimationEntry extends BaseEntry {
        private final Object formAnimationSet;
        private final Collection<Object> selectedObjects;
        private final Collection<Object> selectedGuids;
        private final Map<Object, Object> prevFrames;
        private final Map<Object, Object> postFrames;
        private final int framePos;
        private final boolean local;

        FormAnimationEntry(
                final Object formAnimationSet,
                final Collection<Object> selectedObjects,
                final Collection<Object> selectedGuids,
                final Map<Object, Object> prevFrames,
                final Map<Object, Object> postFrames,
                final int framePos,
                final boolean local,
                final boolean canRedo) {
            super("FormAnimation", canRedo);
            this.formAnimationSet = formAnimationSet;
            this.selectedObjects = selectedObjects;
            this.selectedGuids = selectedGuids;
            this.prevFrames = prevFrames;
            this.postFrames = postFrames;
            this.framePos = framePos;
            this.local = local;
        }

        public Object getFormAnimationSet() {
            return formAnimationSet;
        }

        public Collection<Object> getSelectedObjects() {
            return selectedObjects;
        }

        public Collection<Object> getSelectedGuids() {
            return selectedGuids;
        }

        public Map<Object, Object> getPrevFrames() {
            return prevFrames;
        }

        public Map<Object, Object> getPostFrames() {
            return postFrames;
        }

        public int getFramePos() {
            return framePos;
        }

        public boolean isLocal() {
            return local;
        }
    }

    public static class ControllableSourceDouble {
        private final HostId id;
        private final String localName;
        private final boolean locked;
        private final boolean visible;
        private final List<Object> keyforms = List.of("kf1", "kf2");
        private final KeyformGridDouble keyformGrid = new KeyformGridDouble(List.of("b1", "b2"));

        ControllableSourceDouble(final HostId id, final String localName, final boolean locked, final boolean visible) {
            this.id = id;
            this.localName = localName;
            this.locked = locked;
            this.visible = visible;
        }

        public HostId getId() {
            return id;
        }

        public String getLocalName() {
            return localName;
        }

        public boolean isLocked() {
            return locked;
        }

        public boolean isVisible() {
            return visible;
        }

        public List<Object> getKeyforms() {
            return keyforms;
        }

        public Object getKeyformGrid() {
            return keyformGrid;
        }
    }

    public static final class ArtMeshSourceDouble extends ControllableSourceDouble {
        private final float[] positions;
        private final int[] indices;

        ArtMeshSourceDouble(final HostId id, final String localName, final boolean locked, final boolean visible) {
            this(id, localName, locked, visible, new float[0], new int[0]);
        }

        ArtMeshSourceDouble(
                final HostId id,
                final String localName,
                final boolean locked,
                final boolean visible,
                final float[] positions,
                final int[] indices) {
            super(id, localName, locked, visible);
            this.positions = positions;
            this.indices = indices;
        }

        public float[] getPositions() {
            return positions;
        }

        public int[] getIndices() {
            return indices;
        }

        public float[] getUvs() {
            return new float[0];
        }

        public boolean isCulling() {
            return false;
        }
    }

    public static final class AliasSourceDouble extends ControllableSourceDouble {
        AliasSourceDouble(final HostId id, final String localName, final boolean locked, final boolean visible) {
            super(id, localName, locked, visible);
        }

        public Object getReferenceObjectGuid() {
            return null;
        }

        public boolean isUseOffscreen() {
            return false;
        }

        public boolean isInvertClippingMask() {
            return false;
        }

        public Object getColorComposition() {
            return null;
        }

        public Object getAlphaComposition() {
            return null;
        }
    }

    public static class BaseBasicDataDouble {
        private final ControllableSourceDouble originalData;
        private final String localName;
        private final boolean locked;
        private final boolean visible;

        BaseBasicDataDouble(
                final ControllableSourceDouble originalData,
                final String localName,
                final boolean locked,
                final boolean visible) {
            this.originalData = originalData;
            this.localName = localName;
            this.locked = locked;
            this.visible = visible;
        }

        public ControllableSourceDouble getOriginalData() {
            return originalData;
        }

        public String getLocalName() {
            return localName;
        }

        public boolean isLocked() {
            return locked;
        }

        public boolean isVisible() {
            return visible;
        }
    }

    public static final class ArtMeshBasicDataDouble extends BaseBasicDataDouble {
        ArtMeshBasicDataDouble(
                final ControllableSourceDouble originalData,
                final String localName,
                final boolean locked,
                final boolean visible) {
            super(originalData, localName, locked, visible);
        }

        public boolean isCulling() {
            return false;
        }
    }

    public static final class AliasBasicDataDouble extends BaseBasicDataDouble {
        AliasBasicDataDouble(
                final ControllableSourceDouble originalData,
                final String localName,
                final boolean locked,
                final boolean visible) {
            super(originalData, localName, locked, visible);
        }

        public Object getReferenceObjectGuid() {
            return null;
        }

        public boolean isUseOffscreen() {
            return false;
        }

        public boolean isInvertClippingMask() {
            return false;
        }

        public Object getColorComposition() {
            return null;
        }

        public Object getAlphaComposition() {
            return null;
        }
    }

    public static final class ThrowingArtMeshBasicDataDouble extends BaseBasicDataDouble {
        ThrowingArtMeshBasicDataDouble() {
            super(null, "Broken", false, true);
        }

        @Override
        public ControllableSourceDouble getOriginalData() {
            throw new IllegalStateException("Simulated host failure");
        }
    }

    public static final class TopologyUndoDouble {
        private final ArtMeshSourceDouble originalData;
        private final float[] positions;
        private final int[] indices;

        TopologyUndoDouble(final ArtMeshSourceDouble originalData, final float[] positions, final int[] indices) {
            this.originalData = originalData;
            this.positions = positions;
            this.indices = indices;
        }

        public ArtMeshSourceDouble getOriginalData() {
            return originalData;
        }

        public float[] getPositions() {
            return positions;
        }

        public int[] getIndices() {
            return indices;
        }

        public float[] getUvs() {
            return new float[0];
        }

        public boolean isCulling() {
            return false;
        }
    }

    public static final class ArtPathBrushDouble {
        private final HostGuid guid;
        private final String name;

        ArtPathBrushDouble(final HostGuid guid, final String name) {
            this.guid = guid;
            this.name = name;
        }

        public HostId getId() {
            return new HostId(guid.value());
        }

        public HostGuid getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public Object getDrawingCurveType() {
            return null;
        }

        public float getWidthCoefficient() {
            return 1.0f;
        }
    }

    public static final class BrushUndoDouble {
        private final ArtPathBrushDouble originalData;
        private final String name;

        BrushUndoDouble(final ArtPathBrushDouble originalData, final String name) {
            this.originalData = originalData;
            this.name = name;
        }

        public ArtPathBrushDouble getOriginalData() {
            return originalData;
        }

        public String getName() {
            return name;
        }

        public Object getDrawingCurveType() {
            return null;
        }

        public float getWidthCoefficient() {
            return 1.0f;
        }
    }

    public static final class SceneTimelineInfoDouble {
        private final int selectStartFrame;
        private final int selectEndFrame;

        SceneTimelineInfoDouble(final int selectStartFrame, final int selectEndFrame) {
            this.selectStartFrame = selectStartFrame;
            this.selectEndFrame = selectEndFrame;
        }

        public Integer getSelectStartFrame() {
            return selectStartFrame;
        }

        public Integer getSelectEndFrame() {
            return selectEndFrame;
        }

        public Integer getSelectStartRow() {
            return 0;
        }

        public Integer getSelectEndRow() {
            return 1;
        }

        public Integer getAbsStart() {
            return 0;
        }

        public Integer getAbsEnd() {
            return 100;
        }

        public Object getSelectedTrack() {
            return null;
        }

        public boolean isDragOn() {
            return false;
        }

        public int getCurrentFramePos() {
            return selectStartFrame;
        }

        public int getPreviousFramePos() {
            return 0;
        }
    }

    public static final class SceneSourceDouble {
        private final HostGuid guid;
        private final String sceneName;
        private final SceneTimelineInfoDouble timelineInfo;

        SceneSourceDouble(final HostGuid guid, final String sceneName, final SceneTimelineInfoDouble timelineInfo) {
            this.guid = guid;
            this.sceneName = sceneName;
            this.timelineInfo = timelineInfo;
        }

        public HostGuid getGuid() {
            return guid;
        }

        public String getSceneName() {
            return sceneName;
        }

        public SceneTimelineInfoDouble getTimelineInfo() {
            return timelineInfo;
        }

        public String getTag() {
            return "";
        }

        public boolean isLockMarker() {
            return false;
        }

        public boolean isLockOnion() {
            return false;
        }

        public Object getCurveType() {
            return null;
        }

        public Object getPartCurveType() {
            return null;
        }

        public boolean isFixAspect() {
            return false;
        }

        public Object getTargetVersion() {
            return null;
        }

        public boolean isExportMotion() {
            return false;
        }
    }

    public static final class SceneBasicUndoDouble {
        private final SceneSourceDouble originalData;
        private final String sceneName;

        SceneBasicUndoDouble(final SceneSourceDouble originalData, final String sceneName) {
            this.originalData = originalData;
            this.sceneName = sceneName;
        }

        public SceneSourceDouble getOriginalData() {
            return originalData;
        }

        public String getSceneName() {
            return sceneName;
        }

        public String getTag() {
            return "";
        }

        public boolean isLockMarker() {
            return false;
        }

        public boolean isLockOnion() {
            return false;
        }

        public Object getCurveType() {
            return null;
        }

        public Object getPartCurveType() {
            return null;
        }

        public boolean isFixAspect() {
            return false;
        }

        public Object getTargetVersion() {
            return null;
        }

        public boolean isExportMotion() {
            return false;
        }
    }

    public static final class SceneSelectionUndoDouble {
        private final SceneSourceDouble originalData;
        private final int selectStartFrame;
        private final int selectEndFrame;

        SceneSelectionUndoDouble(
                final SceneSourceDouble originalData, final int selectStartFrame, final int selectEndFrame) {
            this.originalData = originalData;
            this.selectStartFrame = selectStartFrame;
            this.selectEndFrame = selectEndFrame;
        }

        public SceneSourceDouble getOriginalData() {
            return originalData;
        }

        public Integer getSelectStartFrame() {
            return selectStartFrame;
        }

        public Integer getSelectEndFrame() {
            return selectEndFrame;
        }

        public Integer getSelectStartRow() {
            return 0;
        }

        public Integer getSelectEndRow() {
            return 1;
        }

        public Integer getAbsStart() {
            return 0;
        }

        public Integer getAbsEnd() {
            return 100;
        }

        public Object getSelectedTrack() {
            return null;
        }

        public boolean isDragOn() {
            return false;
        }

        public int getCurrentFramePos() {
            return selectStartFrame;
        }

        public int getPreviousFramePos() {
            return 0;
        }
    }

    public static final class FormEditEffectDouble {
        private final boolean applyEditResult;
        private final boolean localFormAnimation;
        private final boolean flattenView;

        FormEditEffectDouble() {
            this(false, false, false);
        }

        FormEditEffectDouble(
                final boolean applyEditResult, final boolean localFormAnimation, final boolean flattenView) {
            this.applyEditResult = applyEditResult;
            this.localFormAnimation = localFormAnimation;
            this.flattenView = flattenView;
        }

        public boolean isApplyEditResult() {
            return applyEditResult;
        }

        public boolean isLocalFormAnimation() {
            return localFormAnimation;
        }

        public boolean isFlattenView() {
            return flattenView;
        }
    }

    public static final class KeyFormsListDouble {
        private final List<Object> keyframes;

        KeyFormsListDouble(final List<Object> keyframes) {
            this.keyframes = keyframes;
        }

        public List<Object> getKeyframes() {
            return keyframes;
        }
    }

    public static final class FormAnimationSetDouble {
        private final HashMap<Object, Object> globalMap;
        private final HashMap<Object, Object> localMap;

        FormAnimationSetDouble(final Map<Object, Object> globalMap, final Map<Object, Object> localMap) {
            this.globalMap = new HashMap<>(globalMap);
            this.localMap = new HashMap<>(localMap);
        }

        public HashMap<Object, Object> getFormMap(final boolean isLocal) {
            return isLocal ? localMap : globalMap;
        }
    }

    public static class BaseTrackSourceDouble {
        private final HostGuid guid;
        private final String name;

        BaseTrackSourceDouble(final HostGuid guid, final String name) {
            this.guid = guid;
            this.name = name;
        }

        public HostGuid getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public int getStart() {
            return 0;
        }

        public int getInternalOffset() {
            return 0;
        }

        public int getDuration() {
            return 60;
        }

        public boolean isEditable() {
            return true;
        }

        public boolean isVisible() {
            return true;
        }

        public boolean isMute() {
            return false;
        }

        public boolean isGuide() {
            return false;
        }
    }

    public static final class TrackSourceDouble extends BaseTrackSourceDouble {
        private final Object formAnimationSet;
        private final FormEditEffectDouble formEditEffect;

        TrackSourceDouble(final HostGuid guid, final String name, final Object formAnimationSet) {
            this(guid, name, formAnimationSet, new FormEditEffectDouble());
        }

        TrackSourceDouble(
                final HostGuid guid,
                final String name,
                final Object formAnimationSet,
                final FormEditEffectDouble formEditEffect) {
            super(guid, name);
            this.formAnimationSet = formAnimationSet;
            this.formEditEffect = formEditEffect;
        }

        public Object getFormAnimationSet() {
            return formAnimationSet;
        }

        public FormEditEffectDouble getFormEditEffect() {
            return formEditEffect;
        }
    }

    public static final class TrackBasicUndoDouble {
        private final TrackSourceDouble originalData;
        private final String name;

        TrackBasicUndoDouble(final TrackSourceDouble originalData, final String name) {
            this.originalData = originalData;
            this.name = name;
        }

        public TrackSourceDouble getOriginalData() {
            return originalData;
        }

        public String getName() {
            return name;
        }

        public int getStart() {
            return 0;
        }

        public int getInternalOffset() {
            return 0;
        }

        public int getDuration() {
            return 60;
        }

        public boolean isEditable() {
            return true;
        }

        public boolean isVisible() {
            return true;
        }

        public boolean isMute() {
            return false;
        }

        public boolean isGuide() {
            return false;
        }
    }

    public static final class TrackFormAnimUndoDouble {
        private final BaseTrackSourceDouble originalData;
        private final Object formAnimationSet;
        private final FormEditEffectDouble formEditEffect;

        TrackFormAnimUndoDouble(final BaseTrackSourceDouble originalData, final Object formAnimationSet) {
            this(originalData, formAnimationSet, new FormEditEffectDouble());
        }

        TrackFormAnimUndoDouble(
                final BaseTrackSourceDouble originalData,
                final Object formAnimationSet,
                final FormEditEffectDouble formEditEffect) {
            this.originalData = originalData;
            this.formAnimationSet = formAnimationSet;
            this.formEditEffect = formEditEffect;
        }

        public BaseTrackSourceDouble getOriginalData() {
            return originalData;
        }

        public Object getFormAnimationSet() {
            return formAnimationSet;
        }

        public FormEditEffectDouble getFormEditEffect() {
            return formEditEffect;
        }
    }

    public static final class UnusedArtPathSourceDouble {}

    public static final class UnusedWarpSourceDouble {}

    public static final class UnusedRotationSourceDouble {}

    public static final class UnusedPartSourceDouble {
        public HostId getId() {
            return new HostId("UnusedPart");
        }
    }

    public static final class UnusedGlueSourceDouble {}
}
