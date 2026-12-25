package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_ID_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.OBJECT_CONTEXT;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.authorized;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.isExactInstance;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.optionalText;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readField;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.summary;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Read-only Tier-2 decoder for Morph Editor and Texture Relocator Swing undo edits.
 */
final class SwingMorphEditorUndoDecoder {

    private static final String TEX_MEMBER_CLASS =
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.class";
    private static final String TEX_MEMBER_TEXTURE =
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.texture";
    private static final String TEX_MEMBER_INDEX =
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.index";

    private static final String TEX_CREATE_CLASS =
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-b.class";
    private static final String TEX_CREATE_TEXTURE =
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-b.texture";
    private static final String TEX_CREATE_NAME =
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-b.name";
    private static final String TEX_CREATE_INDEX =
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-b.index";

    private static final String TEX_REORDER_CLASS =
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-c.class";
    private static final String TEX_REORDER_TEXTURE =
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-c.texture";
    private static final String TEX_REORDER_BEFORE =
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-c.before-index";
    private static final String TEX_REORDER_AFTER =
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-c.after-index";

    private static final String RELOCATOR_CLASS =
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.class";
    private static final String RELOCATOR_DRAW =
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.draw-layer";
    private static final String RELOCATOR_SOURCE =
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.source-layer";
    private static final String RELOCATOR_INDEX =
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.index";

    private static final String TAB_CLASS =
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-b.class";
    private static final String TAB_BEFORE =
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-b.before-index";
    private static final String TAB_AFTER =
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-b.after-index";

    private static final Set<String> TEX_MEMBER_ALIASES =
            Set.of(TEX_MEMBER_CLASS, TEX_MEMBER_TEXTURE, TEX_MEMBER_INDEX);
    private static final Set<String> TEX_CREATE_ALIASES =
            Set.of(TEX_CREATE_CLASS, TEX_CREATE_TEXTURE, TEX_CREATE_NAME, TEX_CREATE_INDEX);
    private static final Set<String> TEX_REORDER_ALIASES =
            Set.of(TEX_REORDER_CLASS, TEX_REORDER_TEXTURE, TEX_REORDER_BEFORE, TEX_REORDER_AFTER);
    private static final Set<String> RELOCATOR_ALIASES =
            Set.of(RELOCATOR_CLASS, RELOCATOR_DRAW, RELOCATOR_SOURCE, RELOCATOR_INDEX);
    private static final Set<String> TAB_ALIASES = Set.of(TAB_CLASS, TAB_BEFORE, TAB_AFTER);

    static Set<String> declaredTargetTypes() {
        return Set.of("MORPH_TEXTURE", "MORPH_RELOCATOR", "MORPH_TAB");
    }

    static Set<String> declaredProperties() {
        return Set.of("textureIndex", "textureOrder", "relocatorIndex", "tabIndex", "morphEditorState");
    }

    static Set<String> declaredDiagnosticCodes() {
        return Set.of(
                "history.swing.morph-editor.texture-partial",
                "history.swing.morph-editor.create-partial",
                "history.swing.morph-editor.reorder-partial",
                "history.swing.morph-editor.relocator-partial",
                "history.swing.morph-editor.tab-partial");
    }

    void registerExactRoutes(final SwingUndoDecoderRegistry.Tier2RouteRegistrar registrar) {
        registrar.register(TEX_MEMBER_CLASS, TEX_MEMBER_ALIASES, this::decodeTextureMembership);
        registrar.register(TEX_CREATE_CLASS, TEX_CREATE_ALIASES, this::decodeTextureCreate);
        registrar.register(TEX_REORDER_CLASS, TEX_REORDER_ALIASES, this::decodeTextureReorder);
        registrar.register(RELOCATOR_CLASS, RELOCATOR_ALIASES, this::decodeRelocator);
        registrar.register(TAB_CLASS, TAB_ALIASES, this::decodeTabSwitch);
    }

    Optional<HistoryEntryDetail> decode(final VerifiedMemberResolver resolver, final Object edit, final String label) {
        if (isExactInstance(resolver, TEX_MEMBER_CLASS, edit)) {
            return decodeTextureMembership(resolver, edit, label);
        }
        if (isExactInstance(resolver, TEX_CREATE_CLASS, edit)) {
            return decodeTextureCreate(resolver, edit, label);
        }
        if (isExactInstance(resolver, TEX_REORDER_CLASS, edit)) {
            return decodeTextureReorder(resolver, edit, label);
        }
        if (isExactInstance(resolver, RELOCATOR_CLASS, edit)) {
            return decodeRelocator(resolver, edit, label);
        }
        if (isExactInstance(resolver, TAB_CLASS, edit)) {
            return decodeTabSwitch(resolver, edit, label);
        }
        return Optional.empty();
    }

    private Optional<HistoryEntryDetail> decodeTextureMembership(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        if (!authorized(resolver, TEX_MEMBER_ALIASES)) {
            return Optional.empty();
        }
        final Optional<String> texId =
                readField(resolver, TEX_MEMBER_TEXTURE, edit).flatMap(v -> optionalText(v, MAX_ID_LENGTH));
        final HistoryTarget target = new HistoryTarget("MORPH_TEXTURE", texId, Optional.empty());
        final Optional<Object> index = readField(resolver, TEX_MEMBER_INDEX, edit);
        if (index.isPresent()) {
            return Optional.of(fullDetail(
                    label,
                    target,
                    List.of(new HistoryChange(
                            HistoryChange.Operation.ADD,
                            Optional.of(0),
                            Optional.of("textureIndex"),
                            Optional.empty(),
                            Optional.of(String.valueOf(index.orElseThrow())),
                            OBJECT_CONTEXT))));
        }
        return Optional.of(partialDetail(label, target, "history.swing.morph-editor.texture-partial"));
    }

    private Optional<HistoryEntryDetail> decodeTextureCreate(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        if (!authorized(resolver, TEX_CREATE_ALIASES)) {
            return Optional.empty();
        }
        final Optional<String> texId =
                readField(resolver, TEX_CREATE_TEXTURE, edit).flatMap(v -> optionalText(v, MAX_ID_LENGTH));
        final Optional<String> texName =
                readField(resolver, TEX_CREATE_NAME, edit).flatMap(v -> optionalText(v, MAX_ID_LENGTH));
        final HistoryTarget target = new HistoryTarget("MORPH_TEXTURE", texId, texName);
        final Optional<Object> index = readField(resolver, TEX_CREATE_INDEX, edit);
        if (index.isPresent()) {
            return Optional.of(fullDetail(
                    label,
                    target,
                    List.of(new HistoryChange(
                            HistoryChange.Operation.ADD,
                            Optional.of(0),
                            Optional.of("textureIndex"),
                            Optional.empty(),
                            Optional.of(String.valueOf(index.orElseThrow())),
                            OBJECT_CONTEXT))));
        }
        return Optional.of(partialDetail(label, target, "history.swing.morph-editor.create-partial"));
    }

    private Optional<HistoryEntryDetail> decodeTextureReorder(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        if (!authorized(resolver, TEX_REORDER_ALIASES)) {
            return Optional.empty();
        }
        final Optional<String> texId =
                readField(resolver, TEX_REORDER_TEXTURE, edit).flatMap(v -> optionalText(v, MAX_ID_LENGTH));
        final HistoryTarget target = new HistoryTarget("MORPH_TEXTURE", texId, Optional.empty());
        final Optional<Object> before = readField(resolver, TEX_REORDER_BEFORE, edit);
        final Optional<Object> after = readField(resolver, TEX_REORDER_AFTER, edit);
        if (before.isPresent() && after.isPresent()) {
            return Optional.of(fullDetail(
                    label,
                    target,
                    List.of(HistoryChange.set(
                            0,
                            "textureOrder",
                            String.valueOf(before.orElseThrow()),
                            String.valueOf(after.orElseThrow())))));
        }
        return Optional.of(partialDetail(label, target, "history.swing.morph-editor.reorder-partial"));
    }

    private Optional<HistoryEntryDetail> decodeRelocator(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        if (!authorized(resolver, RELOCATOR_ALIASES)) {
            return Optional.empty();
        }
        final Optional<String> draw =
                readField(resolver, RELOCATOR_DRAW, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        final Optional<String> source =
                readField(resolver, RELOCATOR_SOURCE, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        final Optional<Object> index = readField(resolver, RELOCATOR_INDEX, edit);
        final HistoryTarget target = new HistoryTarget("MORPH_RELOCATOR", draw.or(() -> source), Optional.empty());
        if (index.isPresent()) {
            return Optional.of(fullDetail(
                    label,
                    target,
                    List.of(new HistoryChange(
                            HistoryChange.Operation.ADD,
                            Optional.of(0),
                            Optional.of("relocatorIndex"),
                            Optional.empty(),
                            Optional.of(String.valueOf(index.orElseThrow())),
                            OBJECT_CONTEXT))));
        }
        return Optional.of(partialDetail(label, target, "history.swing.morph-editor.relocator-partial"));
    }

    private Optional<HistoryEntryDetail> decodeTabSwitch(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        if (!authorized(resolver, TAB_ALIASES)) {
            return Optional.empty();
        }
        final HistoryTarget target = new HistoryTarget("MORPH_TAB", Optional.empty(), Optional.empty());
        final Optional<Object> before = readField(resolver, TAB_BEFORE, edit);
        final Optional<Object> after = readField(resolver, TAB_AFTER, edit);
        if (before.isPresent() && after.isPresent()) {
            return Optional.of(fullDetail(
                    label,
                    target,
                    List.of(HistoryChange.set(
                            0,
                            "tabIndex",
                            String.valueOf(before.orElseThrow()),
                            String.valueOf(after.orElseThrow())))));
        }
        return Optional.of(partialDetail(label, target, "history.swing.morph-editor.tab-partial"));
    }

    private static HistoryEntryDetail fullDetail(
            final String label, final HistoryTarget target, final List<HistoryChange> changes) {
        return new HistoryEntryDetail(
                summary(label),
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                changes,
                Optional.empty(),
                Optional.empty());
    }

    private static HistoryEntryDetail partialDetail(
            final String label, final HistoryTarget target, final String degradationCode) {
        return new HistoryEntryDetail(
                summary(label),
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("morphEditorState"),
                        Optional.empty(),
                        Optional.empty(),
                        OBJECT_CONTEXT)),
                Optional.empty(),
                Optional.of(degradationCode));
    }
}
