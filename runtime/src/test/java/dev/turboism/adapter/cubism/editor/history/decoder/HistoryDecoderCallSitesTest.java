package dev.turboism.adapter.cubism.editor.history.decoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

        final HistoryDecoderRuntime handles = HistoryDecoderRuntime.open(resolver);
        assertFalse(handles.isClosed());
        assertNotNull(handles.core().listUndo());
        assertNotNull(handles.core().listRedo());
        assertNotNull(handles.core().listTarget());
        assertNotNull(handles.core().formGuid());
        assertNotNull(handles.core().formGuidValue());
        assertNotNull(handles.core().partSourceId());
        assertNotNull(handles.core().partIdValue());
        assertNotNull(handles.core().controllableSourceId());
        assertNotNull(handles.core().idValue());
        assertNotNull(handles.core().controllableSourceLocalName());
        assertNotNull(handles.core().keyformGrid());
        assertNotNull(handles.core().keyformGridBindings());
        assertNotNull(handles.core().keyformGridFormsForGuid());
        assertNotNull(handles.core().keyformOnGridClass());
        assertNotNull(handles.core().keyformOnGridAccessKey());
        assertNotNull(handles.core().keyformAccessKeyClass());
        assertNotNull(handles.core().keyformAccessKeyCoordinates());
        assertNotNull(handles.core().keyOnParameterClass());
        assertNotNull(handles.core().keyOnParameterBinding());
        assertNotNull(handles.core().keyformBindingClass());
        assertNotNull(handles.core().keyformBindingParameter());
        assertNotNull(handles.core().parameterSourceId());
        assertNotNull(handles.core().parameterSourceName());
        assertNotNull(handles.core().keyOnParameterValue());
        assertNotNull(handles.core().floatColorRed());
        assertNotNull(handles.core().floatColorGreen());
        assertNotNull(handles.core().floatColorBlue());
        assertNotNull(handles.core().floatColorAlpha());
        assertNotNull(handles.core().liveTrackModelClass());
        assertNotNull(handles.core().liveTrackFormEdit());
        assertNotNull(handles.core().formEditApply());
        assertNotNull(handles.core().formEditLocal());
        assertNotNull(handles.core().formEditFlatten());
        assertNotNull(handles.core().parameterSourceParamType());
        assertNotNull(handles.core().parameterBookmarkLabelSetClass());
        assertNotNull(handles.core().parameterBookmarkCarrierTrackSetClass());
        assertNotNull(handles.core().parameterBookmarkLabelClass());
        assertNotNull(handles.core().parameterBookmarkLabelSetOwner());
        assertNotNull(handles.core().parameterBookmarkLabelSetLabels());
        assertNotNull(handles.core().parameterBookmarkCarrierTrackSetSortedTrack());
        assertNotNull(handles.core().parameterBookmarkCarrierTrackSetAllKeyObjects());
        assertNotNull(handles.core().parameterBookmarkLabelTitle());
        assertNotNull(handles.core().parameterBookmarkLabelOwnerTrackGuid());
        assertNotNull(handles.core().parameterBookmarkLabelParamIds());
        assertNotNull(handles.core().parameterBookmarkLabelTrackPosition());
        assertNotNull(handles.core().parameterBookmarkLabelCanvasPosition());
        assertNotNull(handles.core().parameterBookmarkLabelViewPosition());
        assertNotNull(handles.core().parameterBookmarkLabelWindowPosition());
        assertNotNull(handles.core().trackSourceGuid());
        assertNotNull(handles.core().guidValue());
        assertNotNull(handles.core().vectorX());
        assertNotNull(handles.core().vectorY());
        assertNotNull(handles.core().pointX());
        assertNotNull(handles.core().pointY());

        handles.close();
        assertTrue(handles.isClosed());
        assertTrue(handles.core().listUndo().isClosed());
        assertTrue(handles.core().keyformOnGridClass().isClosed());
        assertTrue(handles.core().floatColorAlpha().isClosed());
        assertTrue(handles.core().liveTrackModelClass().isClosed());
        assertTrue(handles.core().liveTrackFormEdit().isClosed());
        assertTrue(handles.core().formEditApply().isClosed());
        assertTrue(handles.core().formEditLocal().isClosed());
        assertTrue(handles.core().formEditFlatten().isClosed());
        assertTrue(handles.core().parameterSourceParamType().isClosed());
        assertTrue(handles.core().parameterBookmarkLabelSetClass().isClosed());
        assertTrue(handles.core().parameterBookmarkCarrierTrackSetClass().isClosed());
        assertTrue(handles.core().parameterBookmarkLabelClass().isClosed());
        assertTrue(handles.core().parameterBookmarkLabelSetLabels().isClosed());
        assertTrue(
                handles.core().parameterBookmarkCarrierTrackSetAllKeyObjects().isClosed());
        assertTrue(handles.core().pointY().isClosed());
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

        try (HistoryDecoderRuntime scoped = HistoryDecoderRuntime.open(resolver)) {
            HistoryDecoderRuntime.runWithScope(resolver, scoped, active -> {
                final HistoryDecoderRuntime reused = HistoryDecoderRuntime.withHandles(resolver, h -> h);
                assertTrue(reused == scoped);
                try (NativeHistoryDecodeContext context = new NativeHistoryDecodeContext(resolver)) {
                    assertTrue(context.handles() == scoped);
                }
                assertFalse(scoped.isClosed());
                return null;
            });
            assertFalse(scoped.isClosed());
        }

        final HistoryDecoderRuntime selfOpened;
        try (NativeHistoryDecodeContext context = new NativeHistoryDecodeContext(resolver)) {
            selfOpened = context.handles();
            assertFalse(selfOpened.isClosed());
        }
        assertTrue(selfOpened.isClosed());
    }

    @Test
    void safeInvokeAndSafeReadFieldReturnNullOnNullReceiverMissingAliasOrRuntimeException() {
        final String owner = HostFixture.class.getName().replace('.', '/');
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "adapter.history.decoder.safe-helpers",
                Set.of("history.decoder"),
                List.of(
                        method("test.ok", owner, "value", "()Ljava/lang/Object;"),
                        method("test.boom", owner, "boom", "()Ljava/lang/Object;"),
                        field("test.field", owner, "fieldValue", "Ljava/lang/Object;")),
                HistoryDecoderCallSitesTest.class.getClassLoader());
        final HostFixture fixture = new HostFixture();

        assertEquals("ok", HistoryDecoderRuntime.safeInvoke(resolver, "test.ok", fixture));
        assertNull(HistoryDecoderRuntime.safeInvoke(resolver, "test.ok", null));
        assertNull(HistoryDecoderRuntime.safeInvoke(resolver, "test.missing", fixture));
        assertNull(HistoryDecoderRuntime.safeInvoke(resolver, "test.boom", fixture));

        assertEquals("field-ok", HistoryDecoderRuntime.safeReadField(resolver, "test.field", fixture));
        assertNull(HistoryDecoderRuntime.safeReadField(resolver, "test.field", null));
        assertNull(HistoryDecoderRuntime.safeReadField(resolver, "test.missing", fixture));
        assertNull(HistoryDecoderRuntime.safeReadField(resolver, "test.field", "wrong-receiver"));

        try (HistoryDecoderRuntime handles = HistoryDecoderRuntime.open(resolver)) {
            assertEquals("ok", HistoryDecoderRuntime.safeInvoke(handles, "test.ok", fixture));
            assertNull(HistoryDecoderRuntime.safeInvoke(handles, "test.ok", null));
            assertNull(HistoryDecoderRuntime.safeInvoke(handles, "test.missing", fixture));
            assertNull(HistoryDecoderRuntime.safeInvoke(handles, "test.boom", fixture));
        }
    }

    @Test
    void summarizeFormScopeReturnsNullWhenMapMissingAndSummarizesValidScopes() {
        final String owner = HostFixture.class.getName().replace('.', '/');
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "adapter.history.decoder.form-scope",
                Set.of("history.decoder"),
                List.of(
                        method(
                                "cubism.editor-model.form-animation-set.form-map",
                                owner,
                                "formMap",
                                "(Ljava/lang/Boolean;)Ljava/lang/Object;"),
                        method(
                                "cubism.editor-model.form-key-forms.keyframes",
                                owner,
                                "keyframes",
                                "()Ljava/util/List;")),
                HistoryDecoderCallSitesTest.class.getClassLoader());

        final HostFixture emptyFixture = new HostFixture();
        try (HistoryDecoderRuntime handles = HistoryDecoderRuntime.open(resolver)) {
            assertNull(HistoryDecoderRuntime.summarizeFormScope(resolver, handles, emptyFixture, Boolean.FALSE));

            final Map<String, Object> globalMap = new LinkedHashMap<>();
            globalMap.put("a", List.of("k1", "k2"));
            globalMap.put("b", Map.of("k3", "v3"));
            globalMap.put("c", emptyFixture);
            emptyFixture.globalMap = globalMap;

            final HistoryDecoderRuntime.FormScopeSummary summary =
                    HistoryDecoderRuntime.summarizeFormScope(resolver, handles, emptyFixture, Boolean.FALSE);
            assertNotNull(summary);
            assertEquals(3, summary.targets());
            assertEquals(5, summary.keyframes());
            assertFalse(summary.truncated());
        }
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

    private static StaticSelector field(
            final String alias, final String owner, final String name, final String descriptor) {
        return new StaticSelector(
                alias,
                alias,
                StaticSelector.Kind.FIELD,
                owner,
                name,
                descriptor,
                StaticSelector.ACCESS_PUBLIC,
                StaticSelector.ACCESS_STATIC);
    }

    public static final class HostFixture {
        public Object fieldValue = "field-ok";
        public Object globalMap;

        public Object obj() {
            return null;
        }

        public Object obj1(final Object arg) {
            return arg;
        }

        public float num() {
            return 0.0F;
        }

        public Object value() {
            return "ok";
        }

        public Object boom() {
            throw new IllegalStateException("boom");
        }

        public Object formMap(final Boolean isLocal) {
            return Boolean.TRUE.equals(isLocal) ? "not-a-map" : globalMap;
        }

        public List<String> keyframes() {
            return List.of("f1", "f2");
        }
    }
}
