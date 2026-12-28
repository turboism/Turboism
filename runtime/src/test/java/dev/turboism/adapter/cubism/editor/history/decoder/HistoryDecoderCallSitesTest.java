package dev.turboism.adapter.cubism.editor.history.decoder;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class HistoryDecoderCallSitesTest {

    @Test
    void bindsAllPreboundListUndoFastPathFieldsWhenAuthorizedAndClosesThem() {
        final String owner = HostFixture.class.getName().replace('.', '/');
        final List<StaticSelector> selectors = List.of(
                method("cubism.editor-history.semantic.list.undo", owner, "obj", "()Ljava/lang/Object;"),
                method("cubism.editor-history.semantic.list.redo", owner, "obj", "()Ljava/lang/Object;"),
                method("cubism.editor-history.semantic.list.target", owner, "obj", "()Ljava/lang/Object;"),
                method("cubism.editor-history.semantic.form.guid", owner, "obj", "()Ljava/lang/Object;"),
                method("cubism.editor-model.form-guid.value", owner, "obj", "()Ljava/lang/Object;"),
                method("cubism.editor-model.part-source.id", owner, "obj", "()Ljava/lang/Object;"),
                method("cubism.editor-model.part-id.value", owner, "obj", "()Ljava/lang/Object;"),
                method("cubism.editor-model.parameter-controllable-source.id", owner, "obj", "()Ljava/lang/Object;"),
                method("cubism.editor-model.id.value", owner, "obj", "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-model.parameter-controllable-source.local-name",
                        owner,
                        "obj",
                        "()Ljava/lang/Object;"),
                method("cubism.editor-model.parameter-controllable.keyform-grid", owner, "obj", "()Ljava/lang/Object;"),
                method("cubism.editor-model.keyform-grid.bindings", owner, "obj", "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.keyform-grid.forms-for-guid",
                        owner,
                        "obj1",
                        "(Ljava/lang/Object;)Ljava/lang/Object;"),
                StaticSelector.classSelector("cubism.editor-history.semantic.keyform-on-grid.class", owner),
                method(
                        "cubism.editor-history.semantic.keyform-on-grid.access-key",
                        owner,
                        "obj",
                        "()Ljava/lang/Object;"),
                StaticSelector.classSelector("cubism.editor-history.semantic.keyform-access-key.class", owner),
                method(
                        "cubism.editor-history.semantic.keyform-access-key.coordinates",
                        owner,
                        "obj",
                        "()Ljava/lang/Object;"),
                StaticSelector.classSelector("cubism.editor-history.semantic.key-on-parameter.class", owner),
                method("cubism.editor-history.semantic.key-on-parameter.binding", owner, "obj", "()Ljava/lang/Object;"),
                StaticSelector.classSelector("cubism.editor-model.keyform-binding.class", owner),
                method(
                        "cubism.editor-history.semantic.keyform-binding.parameter",
                        owner,
                        "obj",
                        "()Ljava/lang/Object;"),
                method("cubism.editor-model.parameter-source.id", owner, "obj", "()Ljava/lang/Object;"),
                method("cubism.editor-model.parameter-source.name", owner, "obj", "()Ljava/lang/Object;"),
                method("cubism.editor-history.semantic.key-on-parameter.value", owner, "obj", "()Ljava/lang/Object;"),
                method("cubism.editor-model.float-color.red", owner, "num", "()F"),
                method("cubism.editor-model.float-color.green", owner, "num", "()F"),
                method("cubism.editor-model.float-color.blue", owner, "num", "()F"),
                method("cubism.editor-model.float-color.alpha", owner, "num", "()F"),
                StaticSelector.classSelector("cubism.editor-model.track-model.class", owner),
                method("cubism.editor-model.track-model.form-edit", owner, "obj", "()Ljava/lang/Object;"),
                method("cubism.editor-model.effect-form-edit.apply-edit-result", owner, "obj", "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-model.effect-form-edit.local-form-animation",
                        owner,
                        "obj",
                        "()Ljava/lang/Object;"),
                method("cubism.editor-model.effect-form-edit.flatten-view", owner, "obj", "()Ljava/lang/Object;"),
                method("cubism.editor-model.parameter-source.param-type", owner, "obj", "()Ljava/lang/Object;"),
                StaticSelector.classSelector("cubism.editor-model.parameter-bookmark-label-set.class", owner),
                StaticSelector.classSelector("cubism.editor-model.parameter-bookmark-carrier-track-set.class", owner),
                StaticSelector.classSelector("cubism.editor-model.parameter-bookmark-label.class", owner),
                method("cubism.editor-model.parameter-bookmark-label-set.owner", owner, "obj", "()Ljava/lang/Object;"),
                method("cubism.editor-model.parameter-bookmark-label-set.labels", owner, "obj", "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-model.parameter-bookmark-carrier-track-set.sorted-track",
                        owner,
                        "obj",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-model.parameter-bookmark-carrier-track-set.all-key-objects",
                        owner,
                        "obj",
                        "()Ljava/lang/Object;"),
                method("cubism.editor-model.parameter-bookmark-label.title", owner, "obj", "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-model.parameter-bookmark-label.owner-track-guid",
                        owner,
                        "obj",
                        "()Ljava/lang/Object;"),
                method("cubism.editor-model.parameter-bookmark-label.param-ids", owner, "obj", "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-model.parameter-bookmark-label.track-position",
                        owner,
                        "obj",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-model.parameter-bookmark-label.canvas-position",
                        owner,
                        "obj",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-model.parameter-bookmark-label.view-position",
                        owner,
                        "obj",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-model.parameter-bookmark-label.window-position",
                        owner,
                        "obj",
                        "()Ljava/lang/Object;"),
                method("cubism.editor-model.track-source.guid", owner, "obj", "()Ljava/lang/Object;"),
                method("cubism.editor-model.guid.value", owner, "obj", "()Ljava/lang/Object;"),
                method("cubism.editor-model.vector.x", owner, "num", "()F"),
                method("cubism.editor-model.vector.y", owner, "num", "()F"),
                method("cubism.editor-model.point.x", owner, "num", "()F"),
                method("cubism.editor-model.point.y", owner, "num", "()F"));
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "adapter.history.decoder.test",
                Set.of("history.decoder"),
                selectors,
                HistoryDecoderCallSitesTest.class.getClassLoader());

        final HistoryDecoderCallSites handles = HistoryDecoderCallSites.open(resolver);
        assertFalse(handles.isClosed());
        assertNotNull(handles.listUndo);
        assertNotNull(handles.listRedo);
        assertNotNull(handles.listTarget);
        assertNotNull(handles.formGuid);
        assertNotNull(handles.formGuidValue);
        assertNotNull(handles.partSourceId);
        assertNotNull(handles.partIdValue);
        assertNotNull(handles.controllableSourceId);
        assertNotNull(handles.idValue);
        assertNotNull(handles.controllableSourceLocalName);
        assertNotNull(handles.keyformGrid);
        assertNotNull(handles.keyformGridBindings);
        assertNotNull(handles.keyformGridFormsForGuid);
        assertNotNull(handles.keyformOnGridClass);
        assertNotNull(handles.keyformOnGridAccessKey);
        assertNotNull(handles.keyformAccessKeyClass);
        assertNotNull(handles.keyformAccessKeyCoordinates);
        assertNotNull(handles.keyOnParameterClass);
        assertNotNull(handles.keyOnParameterBinding);
        assertNotNull(handles.keyformBindingClass);
        assertNotNull(handles.keyformBindingParameter);
        assertNotNull(handles.parameterSourceId);
        assertNotNull(handles.parameterSourceName);
        assertNotNull(handles.keyOnParameterValue);
        assertNotNull(handles.floatColorRed);
        assertNotNull(handles.floatColorGreen);
        assertNotNull(handles.floatColorBlue);
        assertNotNull(handles.floatColorAlpha);
        assertNotNull(handles.liveTrackModelClass);
        assertNotNull(handles.liveTrackFormEdit);
        assertNotNull(handles.formEditApply);
        assertNotNull(handles.formEditLocal);
        assertNotNull(handles.formEditFlatten);
        assertNotNull(handles.parameterSourceParamType);
        assertNotNull(handles.parameterBookmarkLabelSetClass);
        assertNotNull(handles.parameterBookmarkCarrierTrackSetClass);
        assertNotNull(handles.parameterBookmarkLabelClass);
        assertNotNull(handles.parameterBookmarkLabelSetOwner);
        assertNotNull(handles.parameterBookmarkLabelSetLabels);
        assertNotNull(handles.parameterBookmarkCarrierTrackSetSortedTrack);
        assertNotNull(handles.parameterBookmarkCarrierTrackSetAllKeyObjects);
        assertNotNull(handles.parameterBookmarkLabelTitle);
        assertNotNull(handles.parameterBookmarkLabelOwnerTrackGuid);
        assertNotNull(handles.parameterBookmarkLabelParamIds);
        assertNotNull(handles.parameterBookmarkLabelTrackPosition);
        assertNotNull(handles.parameterBookmarkLabelCanvasPosition);
        assertNotNull(handles.parameterBookmarkLabelViewPosition);
        assertNotNull(handles.parameterBookmarkLabelWindowPosition);
        assertNotNull(handles.trackSourceGuid);
        assertNotNull(handles.guidValue);
        assertNotNull(handles.vectorX);
        assertNotNull(handles.vectorY);
        assertNotNull(handles.pointX);
        assertNotNull(handles.pointY);

        handles.close();
        assertTrue(handles.isClosed());
        assertTrue(handles.listUndo.isClosed());
        assertTrue(handles.keyformOnGridClass.isClosed());
        assertTrue(handles.floatColorAlpha.isClosed());
        assertTrue(handles.liveTrackModelClass.isClosed());
        assertTrue(handles.liveTrackFormEdit.isClosed());
        assertTrue(handles.formEditApply.isClosed());
        assertTrue(handles.formEditLocal.isClosed());
        assertTrue(handles.formEditFlatten.isClosed());
        assertTrue(handles.parameterSourceParamType.isClosed());
        assertTrue(handles.parameterBookmarkLabelSetClass.isClosed());
        assertTrue(handles.parameterBookmarkCarrierTrackSetClass.isClosed());
        assertTrue(handles.parameterBookmarkLabelClass.isClosed());
        assertTrue(handles.parameterBookmarkLabelSetLabels.isClosed());
        assertTrue(handles.parameterBookmarkCarrierTrackSetAllKeyObjects.isClosed());
        assertTrue(handles.pointY.isClosed());
    }

    @Test
    void withHandlesReusesActiveScopeAndDecodeContextClosesSelfOpenedHandles() {
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "adapter.history.decoder.scope",
                Set.of("history.decoder"),
                List.of(method(
                        "cubism.editor-model.list-undo.list",
                        HostFixture.class.getName().replace('.', '/'),
                        "obj",
                        "()Ljava/lang/Object;")),
                HistoryDecoderCallSitesTest.class.getClassLoader());

        try (HistoryDecoderCallSites scoped = HistoryDecoderCallSites.open(resolver)) {
            HistoryDecoderCallSites.runWithScope(resolver, scoped, active -> {
                final HistoryDecoderCallSites reused = HistoryDecoderCallSites.withHandles(resolver, h -> h);
                assertTrue(reused == scoped);
                try (NativeHistoryDecodeContext context = new NativeHistoryDecodeContext(resolver)) {
                    assertTrue(context.handles() == scoped);
                }
                assertFalse(scoped.isClosed());
                return null;
            });
            assertFalse(scoped.isClosed());
        }

        final HistoryDecoderCallSites selfOpened;
        try (NativeHistoryDecodeContext context = new NativeHistoryDecodeContext(resolver)) {
            selfOpened = context.handles();
            assertFalse(selfOpened.isClosed());
        }
        assertTrue(selfOpened.isClosed());
    }

    private static StaticSelector method(
            final String alias, final String owner, final String name, final String descriptor) {
        return new StaticSelector(
                alias,
                alias,
                StaticSelector.Kind.METHOD,
                owner,
                name,
                descriptor,
                StaticSelector.ACCESS_PUBLIC,
                StaticSelector.ACCESS_STATIC);
    }

    public static final class HostFixture {
        public Object obj() {
            return null;
        }

        public Object obj1(final Object arg) {
            return arg;
        }

        public float num() {
            return 0.0F;
        }
    }
}
