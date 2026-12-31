package dev.turboism.adapter.cubism.editor.history.decoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry.WriterFootprint;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Contract test keeping {@link NativeHistoryDecoderRegistry} exact routes aligned with
 * {@link GroupUndoDecoder}'s declarative {@link WriterFootprint} scan.
 */
class WriterFootprintContractTest {

    private static final Set<String> EXPECTED_GROUP_CLASS_ALIASES =
            Set.of("cubism.editor-history.semantic.group.class");

    private static final Set<String> EXPECTED_WRITER_CLASS_ALIASES = Set.of(
            // Core live-reading writers
            "cubism.editor-history.semantic.property.class",
            "cubism.editor-history.semantic.simple.class",
            "cubism.editor-history.semantic.list.class",
            "cubism.editor-history.semantic.keyform-grid-undo.class",
            "cubism.editor-history.semantic.form-animation.class",
            "cubism.editor-history.semantic.form-animation-all.class",
            "cubism.editor-history.semantic.auto-face-slider.class",
            "cubism.editor-history.semantic.deformer-original-shape.class",
            // AddOrRemoveDecoder container+item routes (19)
            "cubism.editor-history.semantic.add-remove.parameter.class",
            "cubism.editor-history.semantic.add-remove.part.class",
            "cubism.editor-history.semantic.add-remove.drawable.class",
            "cubism.editor-history.semantic.add-remove.deformer.class",
            "cubism.editor-history.semantic.add-remove.parameter-group.class",
            "cubism.editor-history.semantic.add-remove.affecter.class",
            "cubism.editor-history.semantic.add-remove.texture-atlas.class",
            "cubism.editor-history.semantic.add-remove.model-image.class",
            "cubism.editor-history.semantic.add-remove.model-image-group.class",
            "cubism.editor-history.semantic.add-remove.raw-image.class",
            "cubism.editor-history.semantic.add-remove.raw-image-wrapper.class",
            "cubism.editor-history.semantic.add-remove.model-image-input.class",
            "cubism.editor-history.semantic.add-remove.layer-input.class",
            "cubism.editor-history.semantic.add-remove.child-layer.class",
            "cubism.editor-history.semantic.add-remove.extension.class",
            "cubism.editor-history.semantic.add-remove.track.class",
            "cubism.editor-history.semantic.add-remove.step-frame.class",
            "cubism.editor-history.semantic.add-remove.param-ctrl-group.class",
            "cubism.editor-history.semantic.add-remove.marker-attr.class",
            // PartMembershipDecoder routes (2)
            "cubism.editor-history.semantic.part-membership.class",
            "cubism.editor-history.semantic.part-membership.handler.class",
            // MorphTargetUndoDecoder routes (3)
            "cubism.editor-history.semantic.morph-target-add.class",
            "cubism.editor-history.semantic.morph-target-param.class",
            "cubism.editor-history.semantic.morph-target-base-param.class",
            // ParamCtrlElementUndoDecoder routes (2)
            "cubism.editor-history.semantic.param-ctrl-marker.class",
            "cubism.editor-history.semantic.param-ctrl-point.class",
            // BrushAndExtensionUndoDecoder routes (2)
            "cubism.editor-history.semantic.art-path-brush-add-remove.class",
            "cubism.editor-history.semantic.editor-extension-add-remove.class",
            // TextureAtlasUpdateUndoDecoder route (1)
            "cubism.editor-history.semantic.atlas-update.class");

    private static final Set<String> EXPECTED_KNOWN_LEAF_CLASS_ALIASES = Set.of(
            "cubism.editor-history.semantic.selection.class",
            "cubism.editor-history.semantic.auto-yure-manager.class",
            "cubism.editor-history.semantic.auto-yure-status.class",
            "cubism.editor-history.semantic.add-remove.auto-deformer-ignore.class",
            "cubism.editor-history.semantic.add-remove.auto-deformer-node.class");

    /**
     * Helper decoders invoked exclusively from {@link SimpleUndoDecoder} (which registers the
     * single {@code cubism.editor-history.semantic.simple.class} exact route with a WRITER footprint).
     */
    private static final Set<String> SIMPLE_UNDO_DELEGATES = Set.of(
            "BasicDataUndoDecoder",
            "DomainUndoDecoder",
            "DirectControllableSourceUndoDecoder",
            "MeshEditorUndoDecoder",
            "ParameterBookmarkUndoDecoder",
            "ParameterSnapshotUndoDecoder");

    @Test
    void allRegisteredExactRoutesHaveExplicitNonUnknownWriterFootprints() {
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final Map<String, WriterFootprint> footprintsByAlias = new LinkedHashMap<>();

        registry.registerAllExactRoutes((classAlias, requiredAliases, handler, footprint) -> {
            assertNotNull(classAlias, "classAlias must not be null");
            assertNotNull(requiredAliases, "requiredAliases must not be null for " + classAlias);
            assertNotNull(handler, "handler must not be null for " + classAlias);
            assertNotNull(footprint, "writerFootprint must not be null for " + classAlias);
            assertFalse(
                    footprint.kind() == WriterFootprint.Kind.UNKNOWN,
                    "Exact route must declare an explicit non-UNKNOWN WriterFootprint: " + classAlias);
            if (footprint.kind() == WriterFootprint.Kind.WRITER) {
                assertNotNull(footprint.extractor(), "WRITER footprint must provide an extractor for " + classAlias);
            }
            final WriterFootprint previous = footprintsByAlias.putIfAbsent(classAlias, footprint);
            assertTrue(previous == null, "Duplicate exact route registration for " + classAlias);
        });

        final Set<String> expectedAll = new LinkedHashSet<>();
        expectedAll.addAll(EXPECTED_GROUP_CLASS_ALIASES);
        expectedAll.addAll(EXPECTED_WRITER_CLASS_ALIASES);
        expectedAll.addAll(EXPECTED_KNOWN_LEAF_CLASS_ALIASES);
        assertEquals(
                expectedAll,
                footprintsByAlias.keySet(),
                "Registered exact route set must match the audited GROUP / WRITER / KNOWN_LEAF partition");

        for (final String groupAlias : EXPECTED_GROUP_CLASS_ALIASES) {
            assertEquals(
                    WriterFootprint.Kind.GROUP,
                    footprintsByAlias.get(groupAlias).kind(),
                    "Group route must declare WriterFootprint.Kind.GROUP: " + groupAlias);
        }
        for (final String writerAlias : EXPECTED_WRITER_CLASS_ALIASES) {
            final WriterFootprint footprint = footprintsByAlias.get(writerAlias);
            assertNotNull(footprint, "Expected exact route missing: " + writerAlias);
            assertEquals(
                    WriterFootprint.Kind.WRITER,
                    footprint.kind(),
                    "Mutating exact route must declare WriterFootprint.Kind.WRITER: " + writerAlias);
            assertNotNull(footprint.extractor(), "WRITER footprint must provide an extractor for " + writerAlias);
        }
        for (final String leafAlias : EXPECTED_KNOWN_LEAF_CLASS_ALIASES) {
            final WriterFootprint footprint = footprintsByAlias.get(leafAlias);
            assertNotNull(footprint, "Expected known-leaf route missing: " + leafAlias);
            assertEquals(
                    WriterFootprint.Kind.KNOWN_LEAF,
                    footprint.kind(),
                    "Non-interfering leaf route must declare WriterFootprint.Kind.KNOWN_LEAF: " + leafAlias);
        }
    }

    @Test
    void everyDecoderCallingMayReadLiveTargetIsCoveredByWriterFootprintRegistration() throws IOException {
        final Path decoderDir = resolveDecoderSourceDir();
        final Set<String> decodersUsingLiveTarget = new LinkedHashSet<>();
        try (Stream<Path> files = Files.list(decoderDir)) {
            for (final Path file :
                    files.filter(p -> p.toString().endsWith(".java")).toList()) {
                final String name = file.getFileName().toString().replace(".java", "");
                if ("NativeHistoryDecodeContext".equals(name)) {
                    continue;
                }
                final String source = Files.readString(file, StandardCharsets.UTF_8);
                if (source.contains("mayReadLiveTarget(")) {
                    decodersUsingLiveTarget.add(name);
                }
            }
        }

        assertFalse(decodersUsingLiveTarget.isEmpty(), "Expected live-reading decoders in " + decoderDir);

        final Set<String> coveredExactRouteDecoders = Set.of(
                "PropertyUndoDecoder",
                "SimpleUndoDecoder",
                "ListUndoDecoder",
                "KeyFormGridUndoDecoder",
                "FormAnimationUndoDecoder",
                "DeformerToolUndoDecoder");

        for (final String decoderClass : decodersUsingLiveTarget) {
            assertTrue(
                    coveredExactRouteDecoders.contains(decoderClass) || SIMPLE_UNDO_DELEGATES.contains(decoderClass),
                    "Decoder "
                            + decoderClass
                            + " calls context.mayReadLiveTarget(...) but is not covered by a declared "
                            + "WriterFootprint.Kind.WRITER route in NativeHistoryDecoderRegistry");
        }
    }

    private static Path resolveDecoderSourceDir() {
        final Path relative = Path.of("src/main/java/dev/turboism/adapter/cubism/editor/history/decoder");
        if (Files.isDirectory(relative)) {
            return relative;
        }
        final Path fromRoot = Path.of("runtime").resolve(relative);
        assertTrue(Files.isDirectory(fromRoot), "Decoder source directory not found: " + fromRoot.toAbsolutePath());
        return fromRoot;
    }
}
