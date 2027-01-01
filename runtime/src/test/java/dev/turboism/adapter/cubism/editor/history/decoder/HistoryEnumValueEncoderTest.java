package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.LinearGradientPaint;
import java.awt.Paint;
import java.awt.PaintContext;
import java.awt.RadialGradientPaint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.TexturePaint;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies declarative {@link HistoryEnumValueEncoder} encoding across all 11 host enum domains,
 * {@link SwingUndoDecoderSupport} enum/paint formatting, and nullable {@code MovieInfo} handling in
 * {@link BasicDataUndoDecoder}.
 */
final class HistoryEnumValueEncoderTest {

    enum HostToStringOverrideEnum {
        NORMAL {
            @Override
            public String toString() {
                return "LocalizedHostLabel";
            }
        },
        UNKNOWN_FUTURE_CONSTANT
    }

    enum AllLineAlignmentDouble {
        CENTER,
        LEFT_CCW,
        RIGHT_CCW
    }

    enum AllLineAlgorithmDouble {
        LCNS,
        SNS
    }

    enum AllDrawingCurveTypeDouble {
        SIMPLE,
        UV_MANAGED,
        TIP_USE,
        SPRITE
    }

    enum AllCurveTypeDouble {
        LINEAR,
        BEZIER,
        SMOOTH,
        STEP,
        INVERSE_STEP
    }

    enum AllAnimTargetVersionDouble {
        UNSELECTED,
        FOR_MOVIE,
        FOR_UNITY_SDK,
        FOR_SDK,
        FOR_AE_PLUGIN
    }

    enum AllLabelColorDouble {
        CUSTOM,
        UNDEFINED,
        RED,
        ORANGE,
        YELLOW,
        GREEN,
        BLUE,
        PURPLE,
        GRAY
    }

    enum AllTextureStateDouble {
        MODEL_IMAGE,
        TEXTURE_ATLAS,
        NO_TEXTURE_ATLAS,
        NO_TEXTURE_INPUT_EXTENSION_ERROR,
        NO_MODEL_IMAGE_ERROR,
        UNKNOWN
    }

    enum AllOriginalShapeMethodDouble {
        NOT_INITIALIZED,
        DEFORMER_CREATED,
        AFTER_KEY_ADDED,
        MANUAL
    }

    enum AllYureRootDirectionDouble {
        TOP,
        RIGHT,
        BOTTOM,
        LEFT
    }

    enum AllAlphaCompositionDouble {
        OVER,
        ATOP,
        OUT,
        CONJOINT,
        DISJOINT
    }

    enum AllColorCompositionDouble {
        NORMAL,
        ADD,
        MULTIPLY,
        ADD_R2_TSL,
        ADD_R2,
        DARKEN,
        MULTIPLY_R2,
        COLORBURN_TSL,
        LINEARBURN_TSL,
        LIGHTEN,
        SCREEN,
        COLORDODGE_TSL,
        OVERLAY,
        SOFTLIGHT,
        HARDLIGHT,
        LINEARLIGHT_TSL,
        HSL_HUE,
        HSL_COLOR
    }

    enum AllParameterTypeDouble {
        NORMAL,
        MORPH_TARGET
    }

    @Test
    void encodesAllTwelveHostEnumDomainsAndDegradesUnknownValuesToUnknownToken() {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
        assertEquals(
                HistoryEnumValueEncoder.Domain.values().length,
                HistoryEnumValueEncoder.instance().specs().size(),
                "Every Domain enum value must have a matching spec in editor-history-enums.json");

        final Map<HistoryEnumValueEncoder.Domain, Enum<?>[]> domainDoubles = Map.ofEntries(
                Map.entry(HistoryEnumValueEncoder.Domain.COLOR_COMPOSITION, AllColorCompositionDouble.values()),
                Map.entry(HistoryEnumValueEncoder.Domain.ALPHA_COMPOSITION, AllAlphaCompositionDouble.values()),
                Map.entry(HistoryEnumValueEncoder.Domain.LINE_ALGORITHM, AllLineAlgorithmDouble.values()),
                Map.entry(HistoryEnumValueEncoder.Domain.LINE_ALIGNMENT, AllLineAlignmentDouble.values()),
                Map.entry(HistoryEnumValueEncoder.Domain.DRAWING_CURVE_TYPE, AllDrawingCurveTypeDouble.values()),
                Map.entry(HistoryEnumValueEncoder.Domain.CURVE_TYPE, AllCurveTypeDouble.values()),
                Map.entry(HistoryEnumValueEncoder.Domain.ANIM_TARGET_VERSION, AllAnimTargetVersionDouble.values()),
                Map.entry(HistoryEnumValueEncoder.Domain.LABEL_COLOR_TYPE, AllLabelColorDouble.values()),
                Map.entry(HistoryEnumValueEncoder.Domain.TEXTURE_STATE, AllTextureStateDouble.values()),
                Map.entry(HistoryEnumValueEncoder.Domain.ORIGINAL_SHAPE_METHOD, AllOriginalShapeMethodDouble.values()),
                Map.entry(HistoryEnumValueEncoder.Domain.YURE_ROOT_DIRECTION, AllYureRootDirectionDouble.values()),
                Map.entry(HistoryEnumValueEncoder.Domain.PARAMETER_TYPE, AllParameterTypeDouble.values()));

        int totalConstants = 0;
        for (final HistoryEnumValueEncoder.EnumSpec spec :
                HistoryEnumValueEncoder.instance().specs()) {
            final Enum<?>[] constants = domainDoubles.get(spec.domain());
            assertEquals(
                    spec.constantToToken().size(),
                    constants.length,
                    "Constant count mismatch for domain " + spec.domain());
            for (final Enum<?> constant : constants) {
                totalConstants++;
                final String encoded = HistoryEnumValueEncoder.encode(spec.domain(), constant);
                final var parsed = vocabulary.parseValueToken(encoded).orElseThrow();
                assertEquals(0, parsed.entry().arity(), "Enum token must have arity 0: " + encoded);
                assertEquals(
                        spec.constantToToken().get(constant.name()),
                        parsed.entry().name(),
                        "Unexpected token name for " + spec.domain() + "." + constant.name());
                assertEquals(encoded, HistoryEnumValueEncoder.encodeOrUnknown(spec.domain(), constant));
            }
        }
        assertEquals(67, totalConstants, "Expected 67 audited host enum constants across all 12 domains");

        // Unknown constant, null, and non-enum values must degrade deterministically to @hv:UNKNOWN
        final String unknown = HistoryVocabulary.encodeValueToken("UNKNOWN");
        assertEquals(
                unknown,
                HistoryEnumValueEncoder.encode(
                        HistoryEnumValueEncoder.Domain.COLOR_COMPOSITION,
                        HostToStringOverrideEnum.UNKNOWN_FUTURE_CONSTANT));
        assertEquals(unknown, HistoryEnumValueEncoder.encode(HistoryEnumValueEncoder.Domain.COLOR_COMPOSITION, null));
        assertEquals(
                unknown,
                HistoryEnumValueEncoder.encodeOrUnknown(
                        HistoryEnumValueEncoder.Domain.COLOR_COMPOSITION, "not-an-enum"));
        assertEquals(
                unknown,
                HistoryEnumValueEncoder.encodeOrUnknown(HistoryEnumValueEncoder.Domain.COLOR_COMPOSITION, null));
        assertEquals(unknown, HistoryEnumValueEncoder.encodeByHostClassOrUnknown(null));
        assertEquals(unknown, HistoryEnumValueEncoder.encodeByHostClassOrUnknown(HostToStringOverrideEnum.NORMAL));
    }

    @Test
    void swingFormatScalarNeverLeaksOverriddenEnumToStringText() {
        final String formatted = SwingUndoDecoderSupport.formatScalar(HostToStringOverrideEnum.NORMAL)
                .orElseThrow();
        assertEquals(HistoryVocabulary.encodeValueToken("UNKNOWN"), formatted);
        assertFalse(formatted.contains("LocalizedHostLabel"));
    }

    @Test
    void swingFormatPaintXsEmitsStandardizedPaintTokensWithoutClassNames() {
        final VerifiedMemberResolver resolver = paintXsResolver();

        final Color solid = new Color(255, 0, 0, 255);
        assertEquals(
                "rgba(1.0,0.0,0.0,1.0)",
                SwingUndoDecoderSupport.formatValue(resolver, new PaintXsDouble(solid))
                        .orElseThrow());

        final GradientPaint gradient = new GradientPaint(0f, 0f, Color.RED, 10f, 10f, Color.BLUE);
        assertEquals(
                HistoryVocabulary.encodeValueToken("PAINT_GRADIENT", "rgba(1.0,0.0,0.0,1.0)", "rgba(0.0,0.0,1.0,1.0)"),
                SwingUndoDecoderSupport.formatValue(resolver, new PaintXsDouble(gradient))
                        .orElseThrow());

        final LinearGradientPaint linear =
                new LinearGradientPaint(0f, 0f, 10f, 0f, new float[] {0f, 1f}, new Color[] {Color.BLACK, Color.WHITE});
        assertEquals(
                HistoryVocabulary.encodeValueToken("PAINT_LINEAR_GRADIENT"),
                SwingUndoDecoderSupport.formatValue(resolver, new PaintXsDouble(linear))
                        .orElseThrow());

        final RadialGradientPaint radial =
                new RadialGradientPaint(5f, 5f, 10f, new float[] {0f, 1f}, new Color[] {Color.BLACK, Color.WHITE});
        assertEquals(
                HistoryVocabulary.encodeValueToken("PAINT_RADIAL_GRADIENT"),
                SwingUndoDecoderSupport.formatValue(resolver, new PaintXsDouble(radial))
                        .orElseThrow());

        final BufferedImage img = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        final TexturePaint texture = new TexturePaint(img, new Rectangle2D.Double(0, 0, 2, 2));
        assertEquals(
                HistoryVocabulary.encodeValueToken("PAINT_TEXTURE"),
                SwingUndoDecoderSupport.formatValue(resolver, new PaintXsDouble(texture))
                        .orElseThrow());

        final Paint customPaint = new CustomSyntheticPaint();
        final String customFormatted = SwingUndoDecoderSupport.formatValue(resolver, new PaintXsDouble(customPaint))
                .orElseThrow();
        assertEquals(HistoryVocabulary.encodeValueToken("PAINT_GENERIC"), customFormatted);
        assertFalse(customFormatted.contains("CustomSyntheticPaint"));
        assertFalse(customFormatted.contains("PAINT_NAMED"));
    }

    private static VerifiedMemberResolver paintXsResolver() {
        return TestVerifiedResolvers.create(
                "5.3.05",
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                Set.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ),
                List.of(
                        StaticSelector.classSelector(
                                "cubism.editor-swing-history.summary.paint-xs.class", internal(PaintXsDouble.class)),
                        method(
                                "cubism.editor-swing-history.summary.paint-xs.get-paint",
                                PaintXsDouble.class,
                                "getPaint",
                                "(Ljava/lang/Object;)Ljava/awt/Paint;")),
                HistoryEnumValueEncoderTest.class.getClassLoader());
    }

    public static final class PaintXsDouble {
        private final Paint paint;

        PaintXsDouble(final Paint paint) {
            this.paint = paint;
        }

        public Paint getPaint(final Object ignoredBounds) {
            return paint;
        }
    }

    @Test
    void formatMovieInfoHandlesNullFieldsWithoutEmittingNullLiterals() {
        final NullableMovieInfo beforeInfo =
                new NullableMovieInfo(1280, 720, 30.0, 150, null, Boolean.TRUE, null, null);
        final NullableMovieInfo afterInfo = new NullableMovieInfo(1920, 1080, 60.0, null, 0, null, null, 300);

        final VerifiedMemberResolver resolver = nullableMovieResolver();
        final List<HistoryChange> changes = new ArrayList<>();
        BasicDataUndoDecoder.BasicDataValueCodec.MOVIE_INFO.compare(
                resolver, changes, "movieInfo", beforeInfo, afterInfo);
        assertEquals(1, changes.size(), "Expected one movieInfo change");

        final String before = changes.get(0).before().orElseThrow();
        final String after = changes.get(0).after().orElseThrow();
        assertFalse(before.contains("null"), "movieInfo.before must not contain 'null': " + before);
        assertFalse(after.contains("null"), "movieInfo.after must not contain 'null': " + after);

        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
        final var beforeParsed = vocabulary.parseValueToken(before).orElseThrow();
        assertEquals("SUMMARY_LIST", beforeParsed.entry().name());
        assertTrue(beforeParsed.arguments().contains(HistoryVocabulary.encodeValueToken("DOMAIN_DURATION", "150")));
        assertTrue(beforeParsed
                .arguments()
                .contains(HistoryVocabulary.encodeValueToken(
                        "DOMAIN_START", HistoryVocabulary.encodeValueToken("UNKNOWN"))));
        assertTrue(beforeParsed
                .arguments()
                .contains(HistoryVocabulary.encodeValueToken("MOVIE_LOOP", HistoryVocabulary.encodeBoolean(true))));
        assertTrue(
                beforeParsed.arguments().stream().noneMatch(a -> a.startsWith("@hv:MOVIE_WORK_SPACE(")),
                "MOVIE_WORK_SPACE must be omitted when both wsStart and wsEnd are null: " + before);

        final var afterParsed = vocabulary.parseValueToken(after).orElseThrow();
        assertEquals("SUMMARY_LIST", afterParsed.entry().name());
        assertTrue(afterParsed
                .arguments()
                .contains(HistoryVocabulary.encodeValueToken(
                        "DOMAIN_DURATION", HistoryVocabulary.encodeValueToken("UNKNOWN"))));
        assertTrue(afterParsed.arguments().contains(HistoryVocabulary.encodeValueToken("DOMAIN_START", "0")));
        assertTrue(afterParsed
                .arguments()
                .contains(HistoryVocabulary.encodeValueToken(
                        "MOVIE_LOOP", HistoryVocabulary.encodeValueToken("UNKNOWN"))));
        assertTrue(afterParsed
                .arguments()
                .contains(HistoryVocabulary.encodeValueToken(
                        "MOVIE_WORK_SPACE", HistoryVocabulary.encodeValueToken("UNKNOWN"), "300")));
    }

    private static VerifiedMemberResolver nullableMovieResolver() {
        final List<StaticSelector> s = new ArrayList<>();
        s.add(method("cubism.editor-model.guid.value", HostGuid.class, "getString", desc(String.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.scene-basic-data.class", internal(NullableSceneUndo.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.scene-source.class", internal(NullableSceneSource.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.original",
                NullableSceneUndo.class,
                "getOriginalData",
                desc(NullableSceneSource.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.scene-name",
                NullableSceneUndo.class,
                "getSceneName",
                desc(String.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.movie-info",
                NullableSceneUndo.class,
                "getMovieInfo",
                desc(NullableMovieInfo.class)));
        s.add(method(
                "cubism.editor-model.scene-source.guid", NullableSceneSource.class, "getGuid", desc(HostGuid.class)));
        s.add(method(
                "cubism.editor-model.scene-source.scene-name",
                NullableSceneSource.class,
                "getSceneName",
                desc(String.class)));
        s.add(method(
                "cubism.editor-model.scene-source.movie-info",
                NullableSceneSource.class,
                "getMovieInfo",
                desc(NullableMovieInfo.class)));
        s.add(method("cubism.editor-model.movie-info.width", NullableMovieInfo.class, "getWidth", desc(Integer.class)));
        s.add(method(
                "cubism.editor-model.movie-info.height", NullableMovieInfo.class, "getHeight", desc(Integer.class)));
        s.add(method("cubism.editor-model.movie-info.fps", NullableMovieInfo.class, "getFps", desc(Double.class)));
        s.add(method(
                "cubism.editor-model.movie-info.duration",
                NullableMovieInfo.class,
                "getDuration",
                desc(Integer.class)));
        s.add(method(
                "cubism.editor-model.movie-info.start-frame",
                NullableMovieInfo.class,
                "getStartFrame",
                desc(Integer.class)));
        s.add(method(
                "cubism.editor-model.movie-info.loop-motion",
                NullableMovieInfo.class,
                "isLoopMotion",
                desc(Boolean.class)));
        s.add(method(
                "cubism.editor-model.movie-info.workspace-start",
                NullableMovieInfo.class,
                "getWorkspaceStart",
                desc(Integer.class)));
        s.add(method(
                "cubism.editor-model.movie-info.workspace-end",
                NullableMovieInfo.class,
                "getWorkspaceEnd",
                desc(Integer.class)));
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                s,
                HistoryEnumValueEncoderTest.class.getClassLoader());
    }

    @Test
    void parseRejectsDuplicateTokenWithinDomain() {
        final String duplicateTokenJson = """
                {
                  "format": "turboism.editor-history-enums/v1",
                  "schemaVersion": 1,
                  "enums": [
                    {
                      "domain": "LINE_ALGORITHM",
                      "hostClass": "com.example.LineAlgorithm",
                      "minCubismVersion": "5.0.00",
                      "values": {
                        "LCNS": "ENUM_LINE_ALGO_LCNS",
                        "SNS": "ENUM_LINE_ALGO_LCNS"
                      }
                    }
                  ]
                }
                """;
        final IllegalStateException error =
                assertThrows(IllegalStateException.class, () -> HistoryEnumValueEncoder.parse(duplicateTokenJson));
        assertTrue(
                error.getMessage().contains("Duplicate history enum token"),
                "Expected duplicate token message, got: " + error.getMessage());
    }

    private static final class CustomSyntheticPaint implements Paint {
        @Override
        public PaintContext createContext(
                final ColorModel cm,
                final Rectangle deviceBounds,
                final Rectangle2D userBounds,
                final AffineTransform xform,
                final RenderingHints hints) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int getTransparency() {
            return OPAQUE;
        }
    }

    public static final class HostGuid {
        private final String s;

        HostGuid(final String s) {
            this.s = s;
        }

        public String getString() {
            return s;
        }
    }

    public static final class NullableMovieInfo {
        private final Integer width;
        private final Integer height;
        private final Double fps;
        private final Integer duration;
        private final Integer startFrame;
        private final Boolean loopMotion;
        private final Integer workspaceStart;
        private final Integer workspaceEnd;

        NullableMovieInfo(
                final Integer width,
                final Integer height,
                final Double fps,
                final Integer duration,
                final Integer startFrame,
                final Boolean loopMotion,
                final Integer workspaceStart,
                final Integer workspaceEnd) {
            this.width = width;
            this.height = height;
            this.fps = fps;
            this.duration = duration;
            this.startFrame = startFrame;
            this.loopMotion = loopMotion;
            this.workspaceStart = workspaceStart;
            this.workspaceEnd = workspaceEnd;
        }

        public Integer getWidth() {
            return width;
        }

        public Integer getHeight() {
            return height;
        }

        public Double getFps() {
            return fps;
        }

        public Integer getDuration() {
            return duration;
        }

        public Integer getStartFrame() {
            return startFrame;
        }

        public Boolean isLoopMotion() {
            return loopMotion;
        }

        public Integer getWorkspaceStart() {
            return workspaceStart;
        }

        public Integer getWorkspaceEnd() {
            return workspaceEnd;
        }
    }

    public static final class NullableSceneSource {
        final HostGuid guid;
        final String sceneName;
        NullableMovieInfo movieInfo;

        NullableSceneSource(final HostGuid guid, final String sceneName) {
            this.guid = guid;
            this.sceneName = sceneName;
        }

        public HostGuid getGuid() {
            return guid;
        }

        public String getSceneName() {
            return sceneName;
        }

        public NullableMovieInfo getMovieInfo() {
            return movieInfo;
        }
    }

    public static final class NullableSceneUndo {
        final NullableSceneSource original;
        final String sceneName;
        NullableMovieInfo movieInfo;

        NullableSceneUndo(final NullableSceneSource original) {
            this.original = original;
            this.sceneName = original.sceneName;
            this.movieInfo = original.movieInfo;
        }

        public NullableSceneSource getOriginalData() {
            return original;
        }

        public String getSceneName() {
            return sceneName;
        }

        public NullableMovieInfo getMovieInfo() {
            return movieInfo;
        }
    }
}
