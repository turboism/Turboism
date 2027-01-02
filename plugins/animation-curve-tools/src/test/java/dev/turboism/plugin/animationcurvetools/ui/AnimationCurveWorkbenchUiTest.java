package dev.turboism.plugin.animationcurvetools.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.plugin.animationcurvetools.domain.FavoriteEasingPresetStore;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkConflictPolicy;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCopyRequest;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCopyResult;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCopyTarget;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCreateRequest;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkPosition;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkSceneSnapshot;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkSnapshot;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkTrackSnapshot;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPastePlan;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteRequest;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteResult;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationEasingPreset;
import dev.turboism.sdk.cubism.model.AnimationEyeBlinkEffect;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchOperation;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchResult;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import dev.turboism.sdk.cubism.model.AnimationPasteMissingParameterPolicy;
import dev.turboism.sdk.cubism.model.AnimationRetimeAnchor;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimePlan;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeRequest;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeResult;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.ListCellRenderer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Verifies in-place state preservation, unavailable-scene locking, localized enum rendering,
 * empty-state guidance, full card hit targets, and zero-rebuild preset selection.
 */
final class AnimationCurveWorkbenchUiTest {

    @Test
    void selectionRetimePreservesSubsetOnSameSceneRefreshAndResetsOnSceneSwitch() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires Xvfb display");

        final Properties bundle = loadBundle("en");
        final AnimationScene scene1 =
                multiItemScene("scene-1", "SceneOne", new AtomicInteger(), new AtomicInteger(), new AtomicInteger());
        final AnimationScene scene2 =
                multiItemScene("scene-2", "SceneTwo", new AtomicInteger(), new AtomicInteger(), new AtomicInteger());
        final AtomicReference<Optional<AnimationScene>> active = new AtomicReference<>(Optional.of(scene1));

        SwingUtilities.invokeAndWait(() -> {
            final AnimationCurveWorkbenchDialog dialog = new AnimationCurveWorkbenchDialog(
                    null,
                    scene1,
                    key -> bundle.getProperty(key, key),
                    new FavoriteEasingPresetStore(null, null),
                    active::get,
                    () -> {});
            try {
                final SelectionRetimePanel retime = dialog.retimePanel();
                final JList<?> attrList = retime.attributeListForTest();
                final JList<?> markerList = retime.markerListForTest();
                final JList<?> userDataList = retime.userDataListForTest();

                // Initial bind selects all items
                assertEquals(2, attrList.getSelectedIndices().length);
                assertEquals(3, markerList.getSelectedIndices().length);
                assertEquals(2, userDataList.getSelectedIndices().length);

                // Narrow down to non-full subset
                attrList.setSelectedIndices(new int[] {1});
                markerList.setSelectedIndices(new int[] {1});
                userDataList.setSelectedIndices(new int[] {1});

                // Same-scene refresh preserves exact subset
                dialog.refreshFromActiveScene();
                assertEquals(List.of(1), toList(attrList.getSelectedIndices()));
                assertEquals(List.of(1), toList(markerList.getSelectedIndices()));
                assertEquals(List.of(1), toList(userDataList.getSelectedIndices()));

                // Commit triggers same-scene refresh and must still preserve subset
                retime.setParameters(0, 60, AnimationRetimeAnchor.EARLIEST, 1.25, AnimationEasingPreset.QUAD_OUT);
                assertNotNull(retime.previewNow());
                assertNotNull(retime.applyNow());
                assertEquals(List.of(1), toList(attrList.getSelectedIndices()));
                assertEquals(List.of(1), toList(markerList.getSelectedIndices()));
                assertEquals(List.of(1), toList(userDataList.getSelectedIndices()));

                // Cross-scene rebind resets to select all
                active.set(Optional.of(scene2));
                dialog.refreshFromActiveScene();
                assertEquals(2, attrList.getSelectedIndices().length);
                assertEquals(3, markerList.getSelectedIndices().length);
                assertEquals(2, userDataList.getSelectedIndices().length);
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void curvePastePreservesDropdownSelectionsOnSameSceneRefreshAndResetsOnSceneSwitch() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires Xvfb display");

        final Properties bundle = loadBundle("en");
        final AnimationScene scene1 =
                multiItemScene("scene-1", "SceneOne", new AtomicInteger(), new AtomicInteger(), new AtomicInteger());
        final AnimationScene scene2 =
                multiItemScene("scene-2", "SceneTwo", new AtomicInteger(), new AtomicInteger(), new AtomicInteger());
        final AtomicReference<Optional<AnimationScene>> active = new AtomicReference<>(Optional.of(scene1));

        SwingUtilities.invokeAndWait(() -> {
            final AnimationCurveWorkbenchDialog dialog = new AnimationCurveWorkbenchDialog(
                    null,
                    scene1,
                    key -> bundle.getProperty(key, key),
                    new FavoriteEasingPresetStore(null, null),
                    active::get,
                    () -> {});
            try {
                final CurvePastePanel paste = dialog.pastePanel();
                final JComboBox<?> sourceCombo = paste.sourceAttributeComboForTest();
                final JComboBox<?> targetAttrCombo = paste.targetAttributeComboForTest();
                final JComboBox<?> targetTrackCombo = paste.targetTrackComboForTest();

                assertEquals(2, sourceCombo.getItemCount());
                assertEquals(2, targetAttrCombo.getItemCount());
                assertEquals(2, targetTrackCombo.getItemCount());

                sourceCombo.setSelectedIndex(1);
                targetAttrCombo.setSelectedIndex(1);
                targetTrackCombo.setSelectedIndex(1);

                // Same-scene refresh keeps all three combo boxes on index 1
                dialog.refreshFromActiveScene();
                assertEquals(1, sourceCombo.getSelectedIndex());
                assertEquals(1, targetAttrCombo.getSelectedIndex());
                assertEquals(1, targetTrackCombo.getSelectedIndex());

                // Capture, preview, and apply triggers same-scene refresh; selections remain intact
                assertNotNull(paste.captureClipNow());
                paste.setPasteOptions(5, false, AnimationPasteMissingParameterPolicy.AUTO_CREATE_OR_ACTIVATE);
                assertNotNull(paste.previewNow());
                assertNotNull(paste.applyNow());
                assertEquals(1, sourceCombo.getSelectedIndex());
                assertEquals(1, targetAttrCombo.getSelectedIndex());
                assertEquals(1, targetTrackCombo.getSelectedIndex());

                // Cross-scene switch resets selections to index 0
                active.set(Optional.of(scene2));
                dialog.refreshFromActiveScene();
                assertEquals(0, sourceCombo.getSelectedIndex());
                assertEquals(0, targetAttrCombo.getSelectedIndex());
                assertEquals(0, targetTrackCombo.getSelectedIndex());
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void refreshFromActiveSceneEntersUnavailableStateWhenResolverEmptyAndRecoversOnRebind() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires Xvfb display");

        final Properties bundle = loadBundle("en");
        final AtomicInteger batchCalls = new AtomicInteger();
        final AtomicInteger pasteCalls = new AtomicInteger();
        final AtomicInteger retimeCalls = new AtomicInteger();
        final AnimationScene scene1 = multiItemScene("scene-1", "SceneOne", batchCalls, pasteCalls, retimeCalls);
        final AtomicReference<Optional<AnimationScene>> active = new AtomicReference<>(Optional.of(scene1));

        SwingUtilities.invokeAndWait(() -> {
            final AnimationCurveWorkbenchDialog dialog = new AnimationCurveWorkbenchDialog(
                    null,
                    scene1,
                    key -> bundle.getProperty(key, key),
                    new FavoriteEasingPresetStore(null, null),
                    active::get,
                    () -> {});
            try {
                // Enable Apply on all 3 tabs first
                assertNotNull(dialog.easingPanel().previewNow());
                assertTrue(dialog.easingPanel().isApplyEnabled());

                assertNotNull(dialog.pastePanel().captureClipNow());
                assertNotNull(dialog.pastePanel().previewNow());
                assertTrue(dialog.pastePanel().isApplyEnabled());

                assertNotNull(dialog.retimePanel().previewNow());
                assertTrue(dialog.retimePanel().isApplyEnabled());

                // Simulate active .can3 scene closed -> resolver returns empty
                active.set(Optional.empty());
                dialog.refreshFromActiveScene();

                assertTrue(dialog.isSceneStale());
                assertTrue(dialog.isSceneUnavailable());
                assertTrue(dialog.staleBadgeLabelForTest().isVisible());
                assertEquals(
                        bundle.getProperty("workbench.badge.noActiveScene"),
                        dialog.staleBadgeLabelForTest().getText());

                assertFalse(dialog.easingPanel().isPreviewEnabled());
                assertFalse(dialog.easingPanel().isApplyEnabled());
                assertFalse(dialog.pastePanel().isPreviewEnabled());
                assertFalse(dialog.pastePanel().isApplyEnabled());
                assertFalse(dialog.retimePanel().isPreviewEnabled());
                assertFalse(dialog.retimePanel().isApplyEnabled());
                assertFalse(dialog.effectBakePanel().isBakeLipSyncEnabled());
                assertFalse(dialog.effectBakePanel().isBakeEyeBlinkEnabled());
                assertFalse(dialog.parameterBookmarkPanel().isWriteEnabled());

                // Writes are strictly blocked while unavailable
                assertNull(dialog.easingPanel().applyNow());
                assertNull(dialog.pastePanel().applyNow());
                assertNull(dialog.retimePanel().applyNow());
                assertNull(dialog.effectBakePanel().bakeLipSyncNow());
                assertNull(dialog.parameterBookmarkPanel().createBookmarkNow());
                assertEquals(0, batchCalls.get());
                assertEquals(0, pasteCalls.get());
                assertEquals(0, retimeCalls.get());

                // Active scene becomes available again -> refresh recovers
                active.set(Optional.of(scene1));
                dialog.refreshFromActiveScene();

                assertFalse(dialog.isSceneStale());
                assertFalse(dialog.isSceneUnavailable());
                assertFalse(dialog.staleBadgeLabelForTest().isVisible());
                assertTrue(dialog.easingPanel().isPreviewEnabled());
                assertTrue(dialog.pastePanel().isPreviewEnabled());
                assertTrue(dialog.retimePanel().isPreviewEnabled());
                assertTrue(dialog.effectBakePanel().isBakeLipSyncEnabled());
                assertTrue(dialog.effectBakePanel().isBakeEyeBlinkEnabled());
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void allThreePanelsRenderLocalizedNamesWithoutRawEnumConstants() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires Xvfb display");

        final Properties zhBundle = loadBundle("zh_Hans");
        final AnimationScene scene =
                multiItemScene("scene-zh", "SceneZh", new AtomicInteger(), new AtomicInteger(), new AtomicInteger());

        SwingUtilities.invokeAndWait(() -> {
            final AnimationCurveWorkbenchDialog dialog = new AnimationCurveWorkbenchDialog(
                    null,
                    scene,
                    key -> zhBundle.getProperty(key, key),
                    new FavoriteEasingPresetStore(null, null),
                    () -> Optional.of(scene),
                    () -> {});
            try {
                // 1. EasingRefinementPanel card title, family label, and preview summary
                final EasingRefinementPanel easing = dialog.easingPanel();
                final JPanel cubicCard = easing.presetCardsForTest().get(AnimationEasingPreset.CUBIC_IN_OUT);
                assertNotNull(cubicCard);
                final String cardText = collectLabelTexts(cubicCard);
                assertTrue(cardText.contains(zhBundle.getProperty("easing.preset.cubic_in_out")));
                assertTrue(cardText.contains(zhBundle.getProperty("easing.family.cubic")));
                assertFalse(cardText.contains("CUBIC_IN_OUT"));

                easing.selectPreset(AnimationEasingPreset.CUBIC_IN_OUT);
                easing.previewNow();
                assertTrue(easing.previewText().contains(zhBundle.getProperty("easing.preset.cubic_in_out")));
                assertFalse(easing.previewText().contains("CUBIC_IN_OUT"));

                // Search supports both localized Chinese and original English enum name
                easing.presetSearchFieldForTest().setText("三次方缓入缓出");
                assertTrue(easing.presetCardsForTest().containsKey(AnimationEasingPreset.CUBIC_IN_OUT));
                easing.presetSearchFieldForTest().setText("QUAD_OUT");
                assertTrue(easing.presetCardsForTest().containsKey(AnimationEasingPreset.QUAD_OUT));
                easing.presetSearchFieldForTest().setText("");

                // 2. SelectionRetimePanel PresetRenderer
                final JComboBox<Object> presetCombo = dialog.retimePanel().intervalPresetComboForTest();
                @SuppressWarnings("unchecked")
                final ListCellRenderer<Object> renderer = (ListCellRenderer<Object>) presetCombo.getRenderer();
                final Component rendered = renderer.getListCellRendererComponent(
                        new JList<>(), AnimationEasingPreset.QUAD_OUT, 1, false, false);
                final String retimePresetText = ((JLabel) rendered).getText();
                assertTrue(retimePresetText.contains(zhBundle.getProperty("easing.family.quad")));
                assertTrue(retimePresetText.contains(zhBundle.getProperty("easing.preset.quad_out")));
                assertFalse(retimePresetText.contains("QUAD_OUT"));

                // 3. CurvePastePanel TrackChoice
                final JComboBox<?> trackCombo = dialog.pastePanel().targetTrackComboForTest();
                final String trackDisplay = trackCombo.getItemAt(0).toString();
                assertTrue(trackDisplay.contains(zhBundle.getProperty("track.kind.live2d_model")));
                assertFalse(trackDisplay.contains("LIVE2D_MODEL"));

                // 4. EffectBakePanel TrackItem
                final JComboBox<?> bakeTrackCombo = dialog.effectBakePanel().trackComboForTest();
                final String bakeTrackDisplay = bakeTrackCombo.getItemAt(0).toString();
                assertTrue(bakeTrackDisplay.contains(zhBundle.getProperty("track.kind.live2d_model")));
                assertFalse(bakeTrackDisplay.contains("LIVE2D_MODEL"));

                // 5. ParameterBookmarkPanel ConflictPolicyRenderer
                final JComboBox<ParameterBookmarkConflictPolicy> policyCombo =
                        dialog.parameterBookmarkPanel().conflictPolicyComboForTest();
                @SuppressWarnings("unchecked")
                final ListCellRenderer<ParameterBookmarkConflictPolicy> policyRenderer =
                        (ListCellRenderer<ParameterBookmarkConflictPolicy>) policyCombo.getRenderer();
                final Component renderedPolicy = policyRenderer.getListCellRendererComponent(
                        new JList<>(), ParameterBookmarkConflictPolicy.OVERWRITE_SAME_TITLE, 1, false, false);
                final String policyText = ((JLabel) renderedPolicy).getText();
                assertEquals(zhBundle.getProperty("tab.bookmarks.policy.overwrite_same_title"), policyText);
                assertFalse(policyText.contains("OVERWRITE_SAME_TITLE"));
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void effectBakePanelHandlesSuccessEmptyTargetsMissingEffectAndUnsupportedHost() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires Xvfb display");

        final Properties bundle = loadBundle("en");
        final AtomicReference<Boolean> lastClearArg = new AtomicReference<>();
        final AtomicReference<String> lipSyncBehavior = new AtomicReference<>("success");
        final AtomicInteger mutatedCount = new AtomicInteger();

        final AnimationTrack modelTrack = (AnimationTrack) Proxy.newProxyInstance(
                AnimationTrack.class.getClassLoader(),
                new Class<?>[] {AnimationTrack.class},
                (p, m, a) -> switch (m.getName()) {
                    case "guid" -> "model-1";
                    case "name" -> "HeroModel";
                    case "kind" -> AnimationTrackKind.LIVE2D_MODEL;
                    case "children" -> List.of();
                    case "attributes" -> List.of();
                    case "lipSyncEffect" ->
                        Optional.of(new AnimationLipSyncEffect(
                                true,
                                "AudioLipSync",
                                List.of(new ParameterId("ParamMouthOpenY")),
                                Optional.empty(),
                                false,
                                false));
                    case "eyeBlinkEffect" ->
                        Optional.of(new AnimationEyeBlinkEffect(
                                false, "AutoBlink", List.of(new ParameterId("ParamEyeLOpen")), false, false));
                    case "bakeLipSyncToParameters" -> {
                        lastClearArg.set((Boolean) a[0]);
                        yield switch (lipSyncBehavior.get()) {
                            case "empty" ->
                                new AnimationTrack.EffectParameterBakeResult(List.of(), Map.of(), (Boolean) a[0]);
                            case "missing" -> throw new IllegalStateException("LipSync effect not present");
                            case "sceneClosed" -> throw new IllegalStateException("Active scene has been closed");
                            case "unsupported" -> throw new UnsupportedOperationException("Host bake unsupported");
                            default ->
                                new AnimationTrack.EffectParameterBakeResult(
                                        List.of(new ParameterId("ParamMouthOpenY")),
                                        Map.of(new ParameterId("ParamMouthOpenY"), 15),
                                        (Boolean) a[0]);
                        };
                    }
                    case "bakeEyeBlinkToParameters" -> {
                        lastClearArg.set((Boolean) a[0]);
                        yield new AnimationTrack.EffectParameterBakeResult(
                                List.of(new ParameterId("ParamEyeLOpen")),
                                Map.of(new ParameterId("ParamEyeLOpen"), 6),
                                (Boolean) a[0]);
                    }
                    default -> null;
                });

        final AnimationScene scene = (AnimationScene) Proxy.newProxyInstance(
                AnimationScene.class.getClassLoader(),
                new Class<?>[] {AnimationScene.class},
                (p, m, a) -> switch (m.getName()) {
                    case "guid" -> "scene-bake";
                    case "name" -> "BakeScene";
                    case "tracks" -> List.of(modelTrack);
                    default -> null;
                });

        SwingUtilities.invokeAndWait(() -> {
            final EffectBakePanel panel =
                    new EffectBakePanel(scene, key -> bundle.getProperty(key, key), mutatedCount::incrementAndGet);
            assertTrue(panel.isClearSourceEffectSelected());
            assertTrue(panel.isBakeLipSyncEnabled());
            assertTrue(panel.isBakeEyeBlinkEnabled());

            // 1. Successful LipSync bake with clearSourceEffect = true
            final AnimationTrack.EffectParameterBakeResult lipRes = panel.bakeLipSyncNow();
            assertNotNull(lipRes);
            assertEquals(Boolean.TRUE, lastClearArg.get());
            assertEquals(1, mutatedCount.get());
            assertTrue(panel.resultText().contains("ParamMouthOpenY"));
            assertTrue(panel.resultText().contains("15"));
            assertTrue(panel.resultText().contains(bundle.getProperty("tab.effectBake.result.sourceCleared")));

            // 2. Successful EyeBlink bake with clearSourceEffect = false
            panel.setClearSourceEffect(false);
            final AnimationTrack.EffectParameterBakeResult eyeRes = panel.bakeEyeBlinkNow();
            assertNotNull(eyeRes);
            assertEquals(Boolean.FALSE, lastClearArg.get());
            assertEquals(2, mutatedCount.get());
            assertTrue(panel.resultText().contains("ParamEyeLOpen"));
            assertTrue(panel.resultText().contains(bundle.getProperty("tab.effectBake.result.sourcePreserved")));

            // 3. Empty target parameters -> document not modified, no mutation callback
            lipSyncBehavior.set("empty");
            final AnimationTrack.EffectParameterBakeResult emptyRes = panel.bakeLipSyncNow();
            assertNotNull(emptyRes);
            assertTrue(emptyRes.bakedParameterIds().isEmpty());
            assertEquals(2, mutatedCount.get());
            assertTrue(panel.resultText().contains("not modified"));

            // 4. Missing effect -> IllegalStateException routed to effectMissing warning
            lipSyncBehavior.set("missing");
            assertNull(panel.bakeLipSyncNow());
            assertTrue(panel.statusText().contains("not configured"));
            assertTrue(panel.resultText().contains("LipSync effect not present"));

            // 5. Non-effect-missing IllegalStateException (e.g. closed scene) -> shows real message, not effectMissing
            lipSyncBehavior.set("sceneClosed");
            assertNull(panel.bakeLipSyncNow());
            assertFalse(panel.statusText().contains("not configured"));
            assertTrue(panel.statusText().contains("Active scene has been closed"));
            assertTrue(panel.resultText().contains("Active scene has been closed"));

            // 6. Unsupported host -> disables bake buttons
            lipSyncBehavior.set("unsupported");
            assertNull(panel.bakeLipSyncNow());
            assertFalse(panel.isBakeLipSyncEnabled());
            assertFalse(panel.isBakeEyeBlinkEnabled());
        });
    }

    @Test
    void parameterBookmarkPanelSupportsCrudReorderFilterCopyAndFailClosedDegradation() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires Xvfb display");

        final Properties bundle = loadBundle("en");
        final AtomicInteger mutatedCount = new AtomicInteger();
        final List<String> ops = new ArrayList<>();
        final AtomicReference<ParameterBookmarkCopyRequest> lastCopyRequest = new AtomicReference<>();

        final ParameterBookmarkSnapshot b0 = new ParameterBookmarkSnapshot(
                0,
                "Head Pose",
                List.of(new ParameterId("ParamAngleX")),
                new ParameterBookmarkPosition(null, null, null, 0, 0));
        final ParameterBookmarkSnapshot b1 = new ParameterBookmarkSnapshot(
                1,
                "Mouth Rig",
                List.of(new ParameterId("ParamAngleY")),
                new ParameterBookmarkPosition(null, null, null, 0, 0));
        final ParameterBookmarkTrackSnapshot t0 =
                new ParameterBookmarkTrackSnapshot("scene-bm-track-1", "HeroModel", List.of(b0, b1));
        final ParameterBookmarkTrackSnapshot t1 =
                new ParameterBookmarkTrackSnapshot("scene-bm-track-2", "AltOutfit", List.of());
        final ParameterBookmarkSceneSnapshot snapshot = new ParameterBookmarkSceneSnapshot(
                "BookmarkScene", "scene-bm", List.of("scene-bm-track-1", "scene-bm-track-2"), List.of(t0, t1));

        final AnimationParameterBookmarkService service = new AnimationParameterBookmarkService() {
            @Override
            public ParameterBookmarkSceneSnapshot scene() {
                return snapshot;
            }

            @Override
            public ParameterBookmarkSceneSnapshot scene(final String sceneName) {
                return snapshot;
            }

            @Override
            public List<ParameterBookmarkSceneSnapshot> scenes() {
                return List.of(snapshot);
            }

            @Override
            public ParameterBookmarkSnapshot createLabel(final ParameterBookmarkCreateRequest request) {
                ops.add("create:" + request.title() + ":" + request.paramIds().size());
                return new ParameterBookmarkSnapshot(2, request.title(), request.paramIds(), request.position());
            }

            @Override
            public ParameterBookmarkSceneSnapshot renameLabel(
                    final String sceneName, final String trackGuid, final int labelIndex, final String title) {
                ops.add("rename:" + labelIndex + ":" + title);
                return snapshot;
            }

            @Override
            public ParameterBookmarkSceneSnapshot updateLabelParameters(
                    final String sceneName,
                    final String trackGuid,
                    final int labelIndex,
                    final List<ParameterId> paramIds) {
                ops.add("updateParams:" + labelIndex + ":" + paramIds.size());
                return snapshot;
            }

            @Override
            public ParameterBookmarkSceneSnapshot updateLabelPosition(
                    final String sceneName,
                    final String trackGuid,
                    final int labelIndex,
                    final ParameterBookmarkPosition position) {
                return snapshot;
            }

            @Override
            public ParameterBookmarkSceneSnapshot deleteLabel(
                    final String sceneName, final String trackGuid, final int labelIndex) {
                ops.add("delete:" + labelIndex);
                return snapshot;
            }

            @Override
            public ParameterBookmarkSceneSnapshot moveLabel(
                    final String sceneName, final String trackGuid, final int fromIndex, final int toIndex) {
                ops.add("moveLabel:" + fromIndex + "->" + toIndex);
                return snapshot;
            }

            @Override
            public ParameterBookmarkSceneSnapshot moveCarrierTrack(
                    final String sceneName, final String trackGuid, final int toIndex) {
                ops.add("moveTrack:" + trackGuid + "->" + toIndex);
                return snapshot;
            }

            @Override
            public ParameterBookmarkCopyResult copyLabels(final ParameterBookmarkCopyRequest request) {
                lastCopyRequest.set(request);
                ops.add("copy:" + request.conflictPolicy().name());
                return new ParameterBookmarkCopyResult(
                        1,
                        1,
                        List.of(new ParameterBookmarkCopyTarget(
                                "scene-bm-track-2",
                                List.of("Head Pose"),
                                List.of("Mouth Rig: duplicate parameters"),
                                List.of(new ParameterId("ParamAngleY")))));
            }
        };

        final AnimationScene scene = multiItemScene(
                "scene-bm", "BookmarkScene", new AtomicInteger(), new AtomicInteger(), new AtomicInteger());

        SwingUtilities.invokeAndWait(() -> {
            final ParameterBookmarkPanel panel = new ParameterBookmarkPanel(
                    scene,
                    key -> bundle.getProperty(key, key),
                    () -> Optional.of(service),
                    mutatedCount::incrementAndGet);
            assertTrue(panel.isWriteEnabled());
            assertFalse(panel.isServiceUnavailable());
            assertEquals(2, panel.carrierTrackListForTest().getModel().getSize());
            assertEquals(2, panel.bookmarkListForTest().getModel().getSize());

            // Target carrier tracks must NOT be preselected by default (prevents accidental bulk copy)
            assertEquals(0, panel.targetTrackListForTest().getSelectedIndices().length);
            assertFalse(panel.copyLabelsButtonForTest().isEnabled());
            assertNull(panel.copyBookmarksNow());
            assertEquals(bundle.getProperty("tab.bookmarks.error.noTargetTracks"), panel.statusText());

            // Selecting a saved bookmark syncs titleField when clean, but preserves unsaved user edits
            assertEquals("Head Pose", panel.titleFieldForTest().getText());
            panel.bookmarkListForTest().setSelectedIndex(1);
            assertEquals("Mouth Rig", panel.titleFieldForTest().getText());
            panel.titleFieldForTest().setText("Unsaved Draft Title");
            panel.bookmarkListForTest().setSelectedIndex(0);
            assertEquals("Unsaved Draft Title", panel.titleFieldForTest().getText());
            panel.rebindScene(scene, false);
            assertEquals("Unsaved Draft Title", panel.titleFieldForTest().getText());

            // Keyword filter by parameter ID
            panel.searchFieldForTest().setText("ParamAngleY");
            assertEquals(1, panel.bookmarkListForTest().getModel().getSize());
            assertTrue(panel.bookmarkListForTest()
                    .getModel()
                    .getElementAt(0)
                    .toString()
                    .contains("Mouth Rig"));
            assertEquals("Unsaved Draft Title", panel.titleFieldForTest().getText());
            panel.searchFieldForTest().setText("");
            assertEquals(2, panel.bookmarkListForTest().getModel().getSize());

            // Create, Rename, Update Parameters, Move Label, Move Carrier Track, Delete
            panel.bookmarkListForTest().setSelectedIndex(0);
            panel.titleFieldForTest().setText("New Group");
            panel.parameterListForTest().setSelectedIndices(new int[] {0, 1});
            assertNotNull(panel.createBookmarkNow());
            // Saving clears dirty state so subsequent bookmark selection syncs titleField again
            panel.bookmarkListForTest().setSelectedIndex(1);
            assertEquals("Mouth Rig", panel.titleFieldForTest().getText());
            panel.bookmarkListForTest().setSelectedIndex(0);
            assertEquals("Head Pose", panel.titleFieldForTest().getText());
            panel.titleFieldForTest().setText("New Group");
            panel.parameterListForTest().setSelectedIndices(new int[] {0, 1});
            assertNotNull(panel.renameSelectedBookmarkNow());
            assertNotNull(panel.updateSelectedParametersNow());
            assertNotNull(panel.moveSelectedBookmarkNow(1));
            assertNotNull(panel.moveSelectedCarrierTrackNow(1));
            assertNotNull(panel.deleteSelectedBookmarkNow());

            // Cross-track copy requires explicit target track selection
            panel.targetTrackListForTest().setSelectedIndices(new int[] {0});
            assertTrue(panel.copyLabelsButtonForTest().isEnabled());
            panel.copySelectedOnlyCheckboxForTest().setSelected(true);
            panel.bookmarkListForTest().setSelectedIndices(new int[] {0});
            panel.conflictPolicyComboForTest().setSelectedItem(ParameterBookmarkConflictPolicy.OVERWRITE_SAME_TITLE);
            final ParameterBookmarkCopyResult copyRes = panel.copyBookmarksNow();
            assertNotNull(copyRes);
            assertEquals(1, copyRes.copiedCount());
            assertEquals(1, copyRes.skippedCount());
            assertEquals(List.of(0), lastCopyRequest.get().labelIndices());
            assertEquals(
                    ParameterBookmarkConflictPolicy.OVERWRITE_SAME_TITLE,
                    lastCopyRequest.get().conflictPolicy());
            assertTrue(panel.resultText().contains("Head Pose"));
            assertTrue(panel.resultText().contains("duplicate parameters"));
            assertTrue(panel.resultText().contains("ParamAngleY"));
            assertEquals(7, mutatedCount.get());
            assertTrue(ops.contains("create:New Group:2"));
            assertTrue(ops.contains("rename:0:New Group"));
            assertTrue(ops.contains("updateParams:0:2"));
            assertTrue(ops.contains("moveLabel:0->1"));
            assertTrue(ops.contains("moveTrack:scene-bm-track-1->1"));
            assertTrue(ops.contains("delete:0"));
            assertTrue(ops.contains("copy:OVERWRITE_SAME_TITLE"));

            // Fail-closed degradation when service is unavailable
            final ParameterBookmarkPanel unavailablePanel = new ParameterBookmarkPanel(
                    scene,
                    key -> bundle.getProperty(key, key),
                    () -> Optional.of(AnimationParameterBookmarkService.unavailable()),
                    () -> {});
            assertTrue(unavailablePanel.isServiceUnavailable());
            assertFalse(unavailablePanel.isWriteEnabled());
            assertNull(unavailablePanel.createBookmarkNow());
        });
    }

    @Test
    void easingPanelShowsEmptyStatesAndSelectsCardInPlaceViaFamilyLabelMousePressed() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires Xvfb display");

        final Properties bundle = loadBundle("en");
        final AnimationScene scene =
                multiItemScene("scene-ui", "SceneUi", new AtomicInteger(), new AtomicInteger(), new AtomicInteger());

        SwingUtilities.invokeAndWait(() -> {
            final AnimationCurveWorkbenchDialog dialog = new AnimationCurveWorkbenchDialog(
                    null,
                    scene,
                    key -> bundle.getProperty(key, key),
                    new FavoriteEasingPresetStore(null, null),
                    () -> Optional.of(scene),
                    () -> {});
            try {
                final EasingRefinementPanel easing = dialog.easingPanel();
                assertEquals(25, easing.presetCardsForTest().size());

                // 1. Empty Favorites state
                easing.familyFilterComboForTest().setSelectedIndex(1); // Favorites
                assertTrue(easing.presetCardsForTest().isEmpty());
                assertEquals(
                        bundle.getProperty("tab.easing.empty.favorites"),
                        easing.emptyStateLabelForTest().getText());

                // Show All button restores all 25 presets
                easing.showAllPresetsButtonForTest().doClick();
                assertEquals(25, easing.presetCardsForTest().size());

                // 2. Empty Search state
                easing.presetSearchFieldForTest().setText("nonexistent-easing-query");
                assertTrue(easing.presetCardsForTest().isEmpty());
                assertEquals(
                        bundle.getProperty("tab.easing.empty.search"),
                        easing.emptyStateLabelForTest().getText());

                // Show All button clears search and restores all 25 presets
                easing.showAllPresetsButtonForTest().doClick();
                assertEquals("", easing.presetSearchFieldForTest().getText());
                assertEquals(25, easing.presetCardsForTest().size());

                // 3. Clicking familyLabel via mousePressed selects preset in-place without rebuilding cards
                final JPanel cubicCardBefore = easing.presetCardsForTest().get(AnimationEasingPreset.CUBIC_IN_OUT);
                final JPanel quadCardBefore = easing.presetCardsForTest().get(AnimationEasingPreset.QUAD_OUT);
                assertNotNull(cubicCardBefore);
                assertNotNull(quadCardBefore);

                final Component familyLabel =
                        ((BorderLayout) quadCardBefore.getLayout()).getLayoutComponent(BorderLayout.SOUTH);
                assertNotNull(familyLabel, "Preset card must have familyLabel at BorderLayout.SOUTH");

                familyLabel.dispatchEvent(new MouseEvent(
                        familyLabel,
                        MouseEvent.MOUSE_PRESSED,
                        System.currentTimeMillis(),
                        0,
                        4,
                        4,
                        1,
                        false,
                        MouseEvent.BUTTON1));

                assertEquals(AnimationEasingPreset.QUAD_OUT, easing.selectedPreset());
                assertSame(cubicCardBefore, easing.presetCardsForTest().get(AnimationEasingPreset.CUBIC_IN_OUT));
                assertSame(quadCardBefore, easing.presetCardsForTest().get(AnimationEasingPreset.QUAD_OUT));
            } finally {
                dialog.dispose();
            }
        });
    }

    private static List<Integer> toList(final int[] arr) {
        return java.util.Arrays.stream(arr).boxed().toList();
    }

    private static String collectLabelTexts(final Component component) {
        final StringBuilder sb = new StringBuilder();
        if (component instanceof JLabel label && label.getText() != null) {
            sb.append(label.getText()).append(' ');
        }
        if (component instanceof java.awt.Container container) {
            for (final Component child : container.getComponents()) {
                sb.append(collectLabelTexts(child));
            }
        }
        return sb.toString();
    }

    private static Properties loadBundle(final String locale) throws IOException {
        final String path = "META-INF/turboism/i18n/messages_" + locale + ".properties";
        final Properties props = new Properties();
        try (InputStream in =
                AnimationCurveWorkbenchUiTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "Missing bundle: " + path);
            props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return props;
    }

    private static AnimationScene multiItemScene(
            final String guid,
            final String name,
            final AtomicInteger batchCalls,
            final AtomicInteger pasteCalls,
            final AtomicInteger retimeCalls) {
        final AnimationKeyframe k0 = AnimationKeyframe.scalar(
                0,
                0.0,
                AnimationCurveType.BEZIER,
                Optional.empty(),
                Optional.of(new AnimationBezierHandle(10.0f, 0.2, false)));
        final AnimationKeyframe k1 = AnimationKeyframe.scalar(
                30,
                1.0,
                AnimationCurveType.BEZIER,
                Optional.of(new AnimationBezierHandle(20.0f, 0.8, false)),
                Optional.of(new AnimationBezierHandle(40.0f, 0.9, false)));
        final AnimationKeyframe k2 = AnimationKeyframe.scalar(
                60,
                0.0,
                AnimationCurveType.LINEAR,
                Optional.of(new AnimationBezierHandle(52.0f, 0.1, false)),
                Optional.empty());

        final AnimationAttribute attr1 = (AnimationAttribute) Proxy.newProxyInstance(
                AnimationAttribute.class.getClassLoader(),
                new Class<?>[] {AnimationAttribute.class},
                (p, m, a) -> switch (m.getName()) {
                    case "id", "guid" -> guid + "-attr-1";
                    case "name" -> "ParamAngleX";
                    case "effectId" -> "live2dParam";
                    case "parameterId" -> Optional.of(new ParameterId("ParamAngleX"));
                    case "kind" -> AnimationAttributeKind.FLOAT;
                    case "active", "editable" -> true;
                    case "keyframes" -> List.of(k0, k1, k2);
                    case "equals" -> p == a[0];
                    case "hashCode" -> System.identityHashCode(p);
                    case "toString" -> guid + "-attr-1";
                    default -> null;
                });

        final AnimationAttribute attr2 = (AnimationAttribute) Proxy.newProxyInstance(
                AnimationAttribute.class.getClassLoader(),
                new Class<?>[] {AnimationAttribute.class},
                (p, m, a) -> switch (m.getName()) {
                    case "id", "guid" -> guid + "-attr-2";
                    case "name" -> "ParamAngleY";
                    case "effectId" -> "live2dParam";
                    case "parameterId" -> Optional.of(new ParameterId("ParamAngleY"));
                    case "kind" -> AnimationAttributeKind.FLOAT;
                    case "active", "editable" -> true;
                    case "keyframes" -> List.of(k0, k1, k2);
                    case "equals" -> p == a[0];
                    case "hashCode" -> System.identityHashCode(p);
                    case "toString" -> guid + "-attr-2";
                    default -> null;
                });

        final AnimationTrack track1 = (AnimationTrack) Proxy.newProxyInstance(
                AnimationTrack.class.getClassLoader(),
                new Class<?>[] {AnimationTrack.class},
                (p, m, a) -> switch (m.getName()) {
                    case "guid" -> guid + "-track-1";
                    case "name" -> "HeroModel";
                    case "kind" -> AnimationTrackKind.LIVE2D_MODEL;
                    case "startFrame" -> 0;
                    case "durationFrames" -> 120;
                    case "keyframeFrames" -> List.of(0, 30, 60);
                    case "visible", "editable" -> true;
                    case "muted", "repeat" -> false;
                    case "children" -> List.of();
                    case "attributes" -> List.of(attr1, attr2);
                    case "linkedModelGuid", "linkedSceneGuid" -> Optional.empty();
                    case "userDataEvents" -> Map.of(15, "footstep_left", 45, "footstep_right");
                    case "equals" -> p == a[0];
                    case "hashCode" -> System.identityHashCode(p);
                    case "toString" -> guid + "-track-1";
                    default -> null;
                });

        final AnimationTrack track2 = (AnimationTrack) Proxy.newProxyInstance(
                AnimationTrack.class.getClassLoader(),
                new Class<?>[] {AnimationTrack.class},
                (p, m, a) -> switch (m.getName()) {
                    case "guid" -> guid + "-track-2";
                    case "name" -> "BackgroundImg";
                    case "kind" -> AnimationTrackKind.IMAGE;
                    case "startFrame" -> 0;
                    case "durationFrames" -> 120;
                    case "keyframeFrames" -> List.of();
                    case "visible", "editable" -> true;
                    case "muted", "repeat" -> false;
                    case "children" -> List.of();
                    case "attributes" -> List.of();
                    case "linkedModelGuid", "linkedSceneGuid" -> Optional.empty();
                    case "userDataEvents" -> Map.of();
                    case "equals" -> p == a[0];
                    case "hashCode" -> System.identityHashCode(p);
                    case "toString" -> guid + "-track-2";
                    default -> null;
                });

        return (AnimationScene) Proxy.newProxyInstance(
                AnimationScene.class.getClassLoader(),
                new Class<?>[] {AnimationScene.class},
                (p, m, a) -> switch (m.getName()) {
                    case "guid" -> guid;
                    case "name" -> name;
                    case "tag" -> Optional.empty();
                    case "markers" -> Map.of(0, "LoopStart", 30, "Apex", 60, "LoopEnd");
                    case "startFrame", "workspaceStartFrame" -> 0;
                    case "durationFrames", "workspaceEndFrame" -> 60;
                    case "framesPerSecond" -> 30.0;
                    case "width" -> 1920;
                    case "height" -> 1080;
                    case "loopMotion" -> true;
                    case "tracks" -> List.of(track1, track2);
                    case "applyKeyframeBatch" -> {
                        batchCalls.incrementAndGet();
                        @SuppressWarnings("unchecked")
                        final List<AnimationKeyframeBatchOperation> ops = (List<AnimationKeyframeBatchOperation>) a[0];
                        yield new AnimationKeyframeBatchResult(ops.size(), 1, ops.size() * 2);
                    }
                    case "planBezierKeyPaste" -> {
                        final AnimationBezierKeyPasteRequest req = (AnimationBezierKeyPasteRequest) a[0];
                        yield new AnimationBezierKeyPastePlan(
                                req.offsetFrame(),
                                List.of(new AnimationBezierKeyPastePlan.AttributePastePlan(
                                        track1.guid(),
                                        Optional.of(attr2.guid()),
                                        attr2.parameterId(),
                                        AnimationAttributeKind.FLOAT,
                                        false,
                                        false,
                                        List.of(),
                                        List.of(k0, k1, k2),
                                        List.of())),
                                List.of(),
                                List.of());
                    }
                    case "pasteKeysWithCurves" -> {
                        pasteCalls.incrementAndGet();
                        final AnimationBezierKeyPasteRequest req = (AnimationBezierKeyPasteRequest) a[0];
                        yield new AnimationBezierKeyPasteResult(
                                req.offsetFrame(), 1, req.entries().size(), 0, 0, List.of());
                    }
                    case "planSelectionRetime" -> {
                        final AnimationSelectionRetimeRequest req = (AnimationSelectionRetimeRequest) a[0];
                        yield new AnimationSelectionRetimePlan(
                                0,
                                req.scaleFactor(),
                                req.fixedEnd(),
                                List.of(new AnimationSelectionRetimePlan.AttributePlan(
                                        track1.guid(),
                                        attr2.guid(),
                                        AnimationAttributeKind.FLOAT,
                                        List.of(0, 30, 60),
                                        List.of(k0, k1, k2),
                                        3)),
                                List.of(new AnimationSelectionRetimePlan.EventMove(30, 38, "Apex")),
                                List.of(new AnimationSelectionRetimePlan.TrackEventMove(
                                        track1.guid(), 45, 56, "footstep_right")),
                                List.of());
                    }
                    case "retimeSelection" -> {
                        retimeCalls.incrementAndGet();
                        final AnimationSelectionRetimeRequest req = (AnimationSelectionRetimeRequest) a[0];
                        yield new AnimationSelectionRetimeResult(0, req.scaleFactor(), req.fixedEnd(), 1, 3, 1, 1);
                    }
                    default -> throw new UnsupportedOperationException(m.getName());
                });
    }
}
