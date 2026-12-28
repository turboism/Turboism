package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.edit.EditArtPathData;
import dev.turboism.sdk.cubism.edit.EditLabelColor;
import dev.turboism.sdk.cubism.edit.EditLabelColorType;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class ArtPathNativeCapabilitiesTest {

    @Test
    void lineAlignmentEnumContainsAllThreeNativeConstants() {
        assertEquals(
                List.of(ArtPathLineAlignment.CENTER, ArtPathLineAlignment.LEFT_CCW, ArtPathLineAlignment.RIGHT_CCW),
                List.of(ArtPathLineAlignment.values()));
    }

    @Test
    void artPathGeometryPreservesFourArgCompatConstructorAndStoresLineAlignment() {
        final List<ArtPathPoint> pts = List.of(
                new ArtPathPoint(
                        Optional.empty(), new Point2(0.0f, 0.0f), 1.0f, 1.0f, ArtPathPoint.DEFAULT_COLOR, false),
                new ArtPathPoint(
                        Optional.empty(), new Point2(10.0f, 0.0f), 1.0f, 1.0f, ArtPathPoint.DEFAULT_COLOR, false));
        final ArtPathGeometry legacy = new ArtPathGeometry(pts, false, Optional.of("brush-1"), Optional.of("CUBIC"));
        assertEquals(Optional.empty(), legacy.lineAlignment());

        final ArtPathGeometry aligned = new ArtPathGeometry(
                pts, true, Optional.of("brush-1"), Optional.of("CUBIC"), Optional.of(ArtPathLineAlignment.LEFT_CCW));
        assertEquals(Optional.of(ArtPathLineAlignment.LEFT_CCW), aligned.lineAlignment());
        assertEquals(Optional.empty(), aligned.divNum());

        final ArtPathGeometry withDivNum = new ArtPathGeometry(
                pts,
                true,
                Optional.of("brush-1"),
                Optional.of("CUBIC"),
                Optional.of(ArtPathLineAlignment.LEFT_CCW),
                Optional.of(48));
        assertEquals(Optional.of(48), withDivNum.divNum());
        assertEquals(
                Optional.of(1),
                new ArtPathGeometry(pts, false, Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(1))
                        .divNum());
        assertEquals(
                Optional.of(200),
                new ArtPathGeometry(pts, false, Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(200))
                        .divNum());
        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtPathGeometry(
                        pts, false, Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(0)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtPathGeometry(
                        pts, false, Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(-1)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtPathGeometry(
                        pts, false, Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(201)));
    }

    @Test
    void editArtPathDataPreservesThirteenArgCompatConstructorAndStoresLineAlignment() {
        final EditLabelColor undefinedColor = new EditLabelColor(EditLabelColorType.UNDEFINED, Optional.empty());
        final EditArtPathData legacy = new EditArtPathData(
                "Hair",
                Optional.empty(),
                Optional.empty(),
                500,
                1.0,
                Optional.of("brush-1"),
                Optional.of("CUBIC"),
                2,
                undefinedColor,
                Optional.of(BlendMode.NORMAL),
                Optional.empty(),
                Optional.empty(),
                Optional.of(""));
        assertEquals(Optional.empty(), legacy.lineAlignment());
        assertEquals(Optional.empty(), legacy.divNum());

        final EditArtPathData withAlignment = new EditArtPathData(
                "Hair",
                Optional.empty(),
                Optional.empty(),
                500,
                1.0,
                Optional.of("brush-1"),
                Optional.of("CUBIC"),
                2,
                undefinedColor,
                Optional.of(BlendMode.NORMAL),
                Optional.empty(),
                Optional.empty(),
                Optional.of(""),
                Optional.of(ArtPathLineAlignment.RIGHT_CCW));
        assertEquals(Optional.of(ArtPathLineAlignment.RIGHT_CCW), withAlignment.lineAlignment());
        assertEquals(Optional.empty(), withAlignment.divNum());

        final EditArtPathData withDivNum = new EditArtPathData(
                "Hair",
                Optional.empty(),
                Optional.empty(),
                500,
                1.0,
                Optional.of("brush-1"),
                Optional.of("CUBIC"),
                2,
                undefinedColor,
                Optional.of(BlendMode.NORMAL),
                Optional.empty(),
                Optional.empty(),
                Optional.of(""),
                Optional.of(ArtPathLineAlignment.RIGHT_CCW),
                Optional.of(32));
        assertEquals(Optional.of(32), withDivNum.divNum());
        assertEquals(
                Optional.of(1),
                new EditArtPathData(
                                "Hair",
                                Optional.empty(),
                                Optional.empty(),
                                500,
                                1.0,
                                Optional.of("brush-1"),
                                Optional.of("CUBIC"),
                                2,
                                undefinedColor,
                                Optional.of(BlendMode.NORMAL),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.of(""),
                                Optional.of(ArtPathLineAlignment.RIGHT_CCW),
                                Optional.of(1))
                        .divNum());
        assertEquals(
                Optional.of(200),
                new EditArtPathData(
                                "Hair",
                                Optional.empty(),
                                Optional.empty(),
                                500,
                                1.0,
                                Optional.of("brush-1"),
                                Optional.of("CUBIC"),
                                2,
                                undefinedColor,
                                Optional.of(BlendMode.NORMAL),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.of(""),
                                Optional.of(ArtPathLineAlignment.RIGHT_CCW),
                                Optional.of(200))
                        .divNum());
        for (final int invalid : new int[] {0, -1, 201}) {
            final IllegalArgumentException error = assertThrows(
                    IllegalArgumentException.class,
                    () -> new EditArtPathData(
                            "Hair",
                            Optional.empty(),
                            Optional.empty(),
                            500,
                            1.0,
                            Optional.of("brush-1"),
                            Optional.of("CUBIC"),
                            2,
                            undefinedColor,
                            Optional.of(BlendMode.NORMAL),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.of(""),
                            Optional.of(ArtPathLineAlignment.RIGHT_CCW),
                            Optional.of(invalid)));
            assertEquals("divNum must be in [1, 200], got: " + invalid, error.getMessage());
        }
    }

    @Test
    void spriteDataValidatesBoundsMakesDefensiveCopiesAndPreservesCompatConstructors() {
        final List<Integer> sizes = new ArrayList<>(List.of(2, 2));
        final List<Float> uvs = new ArrayList<>(List.of(0.0f, 0.5f, 0.5f, 1.0f));
        final ArtPathBrushPreset.SpriteData sprite = new ArtPathBrushPreset.SpriteData(1.25f, sizes, uvs, 2.0f);
        sizes.add(4);
        uvs.add(0.25f);
        assertEquals(List.of(2, 2), sprite.atlasSizeInfo());
        assertEquals(List.of(0.0f, 0.5f, 0.5f, 1.0f), sprite.atlasUvInfo());
        assertEquals(1.25f, sprite.density());
        assertEquals(2.0f, sprite.useTextureMagnification());

        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtPathBrushPreset.SpriteData(-0.1f, List.of(), List.of(), 1.0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtPathBrushPreset.SpriteData(Float.NaN, List.of(), List.of(), 1.0f));

        final ArtPathBrushPreset legacyPreset = new ArtPathBrushPreset(
                "guid-1",
                "Pen",
                Optional.of("BrushPen"),
                Optional.of("CUBIC"),
                1.0f,
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
        assertEquals(Optional.empty(), legacyPreset.spriteData());

        final ArtPathBrushSpec legacySpec = new ArtPathBrushSpec(
                Optional.of("Pen"),
                Optional.empty(),
                Optional.empty(),
                Optional.of(1.0f),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                false);
        assertEquals(Optional.empty(), legacySpec.spriteData());

        final ArtPathBrushSpec spriteSpec = new ArtPathBrushSpec(
                Optional.of("Pen"),
                Optional.empty(),
                Optional.empty(),
                Optional.of(1.0f),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                false,
                Optional.of(sprite));
        assertEquals(Optional.of(sprite), spriteSpec.spriteData());
    }

    @Test
    void defaultBrushSettingValidatesWidthOpacityColorAndBrushGuid() {
        final ArtPathDefaultBrushSetting setting =
                new ArtPathDefaultBrushSetting(12.5f, 0.8f, new Color(0.1f, 0.2f, 0.3f, 1.0f), Optional.of("brush-1"));
        assertEquals(12.5f, setting.width());
        assertEquals(0.8f, setting.opacity());
        assertEquals(Optional.of("brush-1"), setting.brushGuid());

        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtPathDefaultBrushSetting(-0.1f, 1.0f, new Color(1, 1, 1, 1), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtPathDefaultBrushSetting(5.0f, 1.5f, new Color(1, 1, 1, 1), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtPathDefaultBrushSetting(5.0f, -0.1f, new Color(1, 1, 1, 1), Optional.empty()));
    }

    @Test
    void lineInfoPickParamDefaultsAndValidationAndResultImmutability() {
        final ArtPathLineInfoPickParam defaults = ArtPathLineInfoPickParam.defaults();
        assertEquals(0.5f, defaults.colorDiffThreshold());
        assertEquals(50.0f, defaults.maxLineWidth());
        assertEquals(0.1f, defaults.lineStep());
        assertEquals(0.05f, defaults.alphaThreshold());
        assertEquals(100.0f, defaults.searchRange());
        assertTrue(defaults.ignoreInvisiblePoint());

        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtPathLineInfoPickParam(-0.1f, 50.0f, 0.1f, 0.05f, 100.0f, true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtPathLineInfoPickParam(0.5f, 0.0f, 0.1f, 0.05f, 100.0f, true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtPathLineInfoPickParam(0.5f, 50.0f, 0.0f, 0.05f, 100.0f, true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtPathLineInfoPickParam(0.5f, 50.0f, 0.1f, 1.2f, 100.0f, true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtPathLineInfoPickParam(0.5f, 50.0f, 0.1f, 0.05f, -1.0f, true));

        final ArtPathLineInfoPickResult result =
                new ArtPathLineInfoPickResult(Optional.of(3.5f), Optional.of(new Point2(1.0f, 2.0f)));
        assertEquals(Optional.of(3.5f), result.lineWidth());
        assertEquals(Optional.of(new Point2(1.0f, 2.0f)), result.lineCenter());

        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtPathLineInfoPickResult(Optional.of(-1.0f), Optional.empty()));
        assertFalse(result.lineWidth().isEmpty());
    }
}
