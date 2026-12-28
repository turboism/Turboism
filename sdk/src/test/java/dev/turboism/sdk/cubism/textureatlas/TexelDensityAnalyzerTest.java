package dev.turboism.sdk.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInputs;
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.ModelImageEntry;
import dev.turboism.sdk.cubism.model.ModelImageGroup;
import dev.turboism.sdk.cubism.model.ModelImageRelation;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.RawTexture;
import dev.turboism.sdk.cubism.model.TextureInputBinding;
import dev.turboism.sdk.cubism.model.TextureRelationsSnapshot;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class TexelDensityAnalyzerTest {

    private static final double EPS = 1.0e-6;

    @Test
    void heatMappingMatchesLog2ScaleAndColors() {
        assertEquals(-1.0, TexelDensityAnalyzer.computeHeat(0.25, 1.0), EPS);
        assertEquals(0.0, TexelDensityAnalyzer.computeHeat(1.0, 1.0), EPS);
        assertEquals(1.0, TexelDensityAnalyzer.computeHeat(4.0, 1.0), EPS);
        assertEquals(-0.5, TexelDensityAnalyzer.computeHeat(0.5, 1.0), EPS);
        assertEquals(0.5, TexelDensityAnalyzer.computeHeat(2.0, 1.0), EPS);

        // Clamping beyond [0.25x, 4.0x]
        assertEquals(-1.0, TexelDensityAnalyzer.computeHeat(0.05, 1.0), EPS);
        assertEquals(1.0, TexelDensityAnalyzer.computeHeat(16.0, 1.0), EPS);

        // Custom reference density
        assertEquals(-1.0, TexelDensityAnalyzer.computeHeat(2.5, 10.0), EPS);
        assertEquals(0.0, TexelDensityAnalyzer.computeHeat(10.0, 10.0), EPS);
        assertEquals(1.0, TexelDensityAnalyzer.computeHeat(40.0, 10.0), EPS);

        // Exact palette endpoints
        assertEquals(0x3D7BE0, TexelDensityAnalyzer.heatToRgb(-1.0));
        assertEquals(0x4CB86A, TexelDensityAnalyzer.heatToRgb(0.0));
        assertEquals(0xE5683B, TexelDensityAnalyzer.heatToRgb(1.0));

        // Status classification boundaries
        assertEquals(TexelDensityStatus.UNDER_SAMPLED, TexelDensityAnalyzer.classify(0.49, 1.0));
        assertEquals(TexelDensityStatus.BALANCED, TexelDensityAnalyzer.classify(0.5, 1.0));
        assertEquals(TexelDensityStatus.BALANCED, TexelDensityAnalyzer.classify(1.0, 1.0));
        assertEquals(TexelDensityStatus.BALANCED, TexelDensityAnalyzer.classify(2.0, 1.0));
        assertEquals(TexelDensityStatus.OVER_SAMPLED, TexelDensityAnalyzer.classify(2.01, 1.0));

        assertThrows(IllegalArgumentException.class, () -> TexelDensityAnalyzer.computeHeat(0.0, 1.0));
        assertThrows(IllegalArgumentException.class, () -> TexelDensityAnalyzer.computeHeat(1.0, -1.0));
    }

    @Test
    void measureMeshHandlesKnownQuadNonUniformScaleRotationAndDegenerates() {
        // 100x100 quad in canvas space mapped to [0,1]x[0,1] of a 100x100 texture -> 1.0 texel/canvas unit
        final float[] quadPos = {0f, 0f, 100f, 0f, 100f, 100f, 0f, 100f};
        final float[] quadUv = {0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f};
        final int[] quadIdx = {0, 1, 2, 0, 2, 3};

        final TexelDensityAnalyzer.MeshMeasurement unit =
                TexelDensityAnalyzer.measureMesh(quadPos, quadUv, quadIdx, 100, 100);
        assertTrue(unit.isValid());
        assertEquals(2, unit.evaluatedTriangleCount());
        assertEquals(10_000.0, unit.canvasArea(), EPS);
        assertEquals(10_000.0, unit.uvPixelArea(), EPS);
        assertEquals(1.0, unit.nativeTexelsPerCanvasUnit(), EPS);

        // Non-uniform scaling: 4x wider, 1x taller -> canvas area = 40_000 -> density = sqrt(10_000 / 40_000) = 0.5
        final float[] stretchedPos = {0f, 0f, 400f, 0f, 400f, 100f, 0f, 100f};
        final TexelDensityAnalyzer.MeshMeasurement stretched =
                TexelDensityAnalyzer.measureMesh(stretchedPos, quadUv, quadIdx, 100, 100);
        assertEquals(0.5, stretched.nativeTexelsPerCanvasUnit(), EPS);

        // Rotation invariance (37 degrees)
        final double angle = Math.toRadians(37.0);
        final double cos = Math.cos(angle);
        final double sin = Math.sin(angle);
        final float[] rotatedPos = new float[quadPos.length];
        for (int i = 0; i < quadPos.length; i += 2) {
            rotatedPos[i] = (float) (quadPos[i] * cos - quadPos[i + 1] * sin);
            rotatedPos[i + 1] = (float) (quadPos[i] * sin + quadPos[i + 1] * cos);
        }
        final TexelDensityAnalyzer.MeshMeasurement rotated =
                TexelDensityAnalyzer.measureMesh(rotatedPos, quadUv, quadIdx, 100, 100);
        assertEquals(1.0, rotated.nativeTexelsPerCanvasUnit(), 1.0e-4);

        // Degenerate triangles (collinear + out-of-bounds + NaN) are skipped while valid triangle is measured
        final float[] mixedPos = {
            0f, 0f, 100f, 0f, 100f, 100f, // valid triangle (area 5000)
            0f, 0f, 50f, 0f, 100f, 0f, // collinear (area 0)
            Float.NaN, 0f, 1f, 0f, 0f, 1f // NaN
        };
        final float[] mixedUv = {
            0f, 0f, 1f, 0f, 1f, 1f,
            0f, 0f, 0.5f, 0f, 1f, 0f,
            0f, 0f, 1f, 0f, 0f, 1f
        };
        final int[] mixedIdx = {0, 1, 2, 3, 4, 5, 6, 7, 8, -1, 0, 1, 0, 99, 2};
        final TexelDensityAnalyzer.MeshMeasurement mixed =
                TexelDensityAnalyzer.measureMesh(mixedPos, mixedUv, mixedIdx, 200, 200);
        assertTrue(mixed.isValid());
        assertEquals(1, mixed.evaluatedTriangleCount());
        assertEquals(2.0, mixed.nativeTexelsPerCanvasUnit(), EPS);

        // Pure degenerate mesh is invalid
        final TexelDensityAnalyzer.MeshMeasurement degenerate = TexelDensityAnalyzer.measureMesh(
                new float[] {0f, 0f, 1f, 0f, 2f, 0f},
                new float[] {0f, 0f, 0.5f, 0f, 1f, 0f},
                new int[] {0, 1, 2},
                128,
                128);
        assertFalse(degenerate.isValid());
    }

    @Test
    void analyzeModelSkipsHitTestAppliesAtlasScaleAndSupportsMedianAndCustomReference() {
        final float[] quadPos = {0f, 0f, 100f, 0f, 100f, 100f, 0f, 100f};
        final float[] quadUv = {0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f};
        final int[] quadIdx = {0, 1, 2, 0, 2, 3};

        final Drawable eye = stubDrawable("mesh_eye", "Eye", false, quadPos, quadUv, quadIdx);
        final Drawable hair = stubDrawable("mesh_hair", "Hair", false, quadPos, quadUv, quadIdx);
        final Drawable body = stubDrawable("mesh_body", "Body", false, quadPos, quadUv, quadIdx);
        final Drawable hitArea = stubDrawable("mesh_hit", "HitArea", true, quadPos, quadUv, quadIdx);

        // Native densities: eye=4.0 (400px), hair=1.0 (100px), body=0.5 (50px)
        // Atlas scales: eye=1.0 -> 4.0, hair=1.0 -> 1.0, body=0.5 -> 0.25 (severely under-sampled!)
        final ModelImageEntry imgEye = stubImage("img_eye", "EyeImg", 400, 400);
        final ModelImageEntry imgHair = stubImage("img_hair", "HairImg", 100, 100);
        final ModelImageEntry imgBody = stubImage("img_body", "BodyImg", 50, 50);

        final TextureRelationsSnapshot relations = new TextureRelationsSnapshot(
                TextureRelationsSnapshot.Availability.AVAILABLE,
                "binding-1",
                1L,
                1L,
                List.of(),
                List.of(
                        new ModelImageRelation(
                                imgEye.id(), imgEye, List.of(), Optional.empty(), Map.of(), List.of(eye.id())),
                        new ModelImageRelation(
                                imgHair.id(), imgHair, List.of(), Optional.empty(), Map.of(), List.of(hair.id())),
                        new ModelImageRelation(
                                imgBody.id(), imgBody, List.of(), Optional.empty(), Map.of(), List.of(body.id()))),
                List.of(),
                List.of(
                        new ArtMeshTextureInputs(
                                eye.id(), List.of(TextureInputBinding.modelImage(imgEye.id())), OptionalInt.of(0)),
                        new ArtMeshTextureInputs(
                                hair.id(), List.of(TextureInputBinding.modelImage(imgHair.id())), OptionalInt.of(0)),
                        new ArtMeshTextureInputs(
                                body.id(), List.of(TextureInputBinding.modelImage(imgBody.id())), OptionalInt.of(0))));

        final CubismModel model = stubModel(List.of(eye, hair, body, hitArea), relations);
        final TextureAtlasEditorPage page = new TextureAtlasEditorPage(
                0,
                "texture_00",
                2048,
                2048,
                true,
                List.of(
                        new TextureAtlasEditorItem("img_eye", "EyeImg", 0, 400, 400, 0, 0, 0, 1.0, 0, 0, 400, 400),
                        new TextureAtlasEditorItem(
                                "img_hair", "HairImg", 0, 100, 100, 410, 0, 0, 1.0, 410, 0, 100, 100),
                        new TextureAtlasEditorItem("img_body", "BodyImg", 0, 50, 50, 520, 0, 0, 0.5, 520, 0, 25, 25)));

        // Default reference = 1.0
        final TexelDensitySummary summary = TexelDensityAnalyzer.analyze(model, List.of(page));
        assertEquals(1.0, summary.referenceDensity(), EPS);
        assertEquals(3, summary.evaluatedCount(), "hit-test mesh must be skipped");
        assertEquals(0.25, summary.min(), EPS);
        assertEquals(1.0, summary.median(), EPS);
        assertEquals(4.0, summary.max(), EPS);
        assertEquals(1, summary.underSampledCount());
        assertEquals(1, summary.balancedCount());
        assertEquals(1, summary.overSampledCount());
        assertEquals(2, summary.outliers().size());
        // Both body (0.25x, |log2|=2) and eye (4.0x, |log2|=2) tie on deviation, ordered by artMeshId
        assertEquals("mesh_body", summary.outliers().get(0).artMeshId());
        assertEquals(-1.0, summary.outliers().get(0).heat(), EPS);
        assertEquals(TexelDensityStatus.UNDER_SAMPLED, summary.outliers().get(0).status());
        assertEquals("mesh_eye", summary.outliers().get(1).artMeshId());
        assertEquals(1.0, summary.outliers().get(1).heat(), EPS);
        assertEquals(TexelDensityStatus.OVER_SAMPLED, summary.outliers().get(1).status());

        // Custom reference = 4.0 -> eye is balanced (1.0x), hair is under (0.25x), body is severely under (0.0625x)
        final TexelDensitySummary customSummary = TexelDensityAnalyzer.analyze(model, List.of(page), 4.0, false, 1);
        assertEquals(4.0, customSummary.referenceDensity(), EPS);
        assertEquals(2, customSummary.underSampledCount());
        assertEquals(1, customSummary.balancedCount());
        assertEquals(0, customSummary.overSampledCount());
        assertEquals(1, customSummary.outliers().size(), "maxOutliers cap must be respected");
        assertEquals("mesh_body", customSummary.outliers().get(0).artMeshId(), "most extreme outlier comes first");

        // Median reference mode -> median is 1.0
        final TexelDensitySummary medianSummary = TexelDensityAnalyzer.analyze(model, List.of(page), null, true, 20);
        assertEquals(1.0, medianSummary.referenceDensity(), EPS);
    }

    private static ModelImageEntry stubImage(final String id, final String name, final int w, final int h) {
        return new ModelImageEntry() {
            @Override
            public ModelImageId id() {
                return new ModelImageId(id);
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public int width() {
                return w;
            }

            @Override
            public int height() {
                return h;
            }
        };
    }

    private static Drawable stubDrawable(
            final String id,
            final String name,
            final boolean hitTest,
            final float[] pos,
            final float[] uv,
            final int[] idx) {
        return new Drawable() {
            @Override
            public ArtMeshId id() {
                return new ArtMeshId(id);
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public boolean isHitTest() {
                return hitTest;
            }

            @Override
            public FloatSequence vertexPositions() {
                return new FloatSequence() {
                    @Override
                    public int size() {
                        return pos.length;
                    }

                    @Override
                    public float get(final int index) {
                        return pos[index];
                    }
                };
            }

            @Override
            public FloatSequence vertexUvs() {
                return new FloatSequence() {
                    @Override
                    public int size() {
                        return uv.length;
                    }

                    @Override
                    public float get(final int index) {
                        return uv[index];
                    }
                };
            }

            @Override
            public IntSequence indices() {
                return new IntSequence() {
                    @Override
                    public int size() {
                        return idx.length;
                    }

                    @Override
                    public int get(final int index) {
                        return idx[index];
                    }
                };
            }

            @Override
            public Color multiplyColor() {
                return new Color(1f, 1f, 1f, 1f);
            }

            @Override
            public Color screenColor() {
                return new Color(0f, 0f, 0f, 0f);
            }

            @Override
            public int parentPartIndex() {
                return -1;
            }

            @Override
            public int parentDeformerIndex() {
                return -1;
            }

            @Override
            public IntSequence parameters() {
                return new IntSequence() {
                    @Override
                    public int size() {
                        return 0;
                    }

                    @Override
                    public int get(final int index) {
                        throw new IndexOutOfBoundsException(index);
                    }
                };
            }

            @Override
            public IntSequence masks() {
                return parameters();
            }

            @Override
            public float getOpacity() {
                return 1f;
            }

            @Override
            public int drawOrder() {
                return 0;
            }

            @Override
            public int renderOrder() {
                return 0;
            }

            @Override
            public int textureIndex() {
                return 0;
            }

            @Override
            public dev.turboism.sdk.cubism.model.BlendMode blendMode() {
                return dev.turboism.sdk.cubism.model.BlendMode.NORMAL;
            }

            @Override
            public boolean invertedMask() {
                return false;
            }

            @Override
            public byte constantFlag() {
                return 0;
            }

            @Override
            public byte dynamicFlag() {
                return 0;
            }
        };
    }

    private static CubismModel stubModel(final List<Drawable> drawables, final TextureRelationsSnapshot relations) {
        final ModelTextures textures = new ModelTextures() {
            @Override
            public List<RawTexture> rawImages() {
                return List.of();
            }

            @Override
            public List<ModelImageGroup> modelImageGroups() {
                return List.of();
            }

            @Override
            public List<AtlasTexture> textureAtlases() {
                return List.of();
            }

            @Override
            public TextureRelationsSnapshot relations() {
                return relations;
            }

            @Override
            public void addModelImageGroup(final String name) {}

            @Override
            public void removeModelImage(final dev.turboism.sdk.cubism.id.ModelImageId id) {}

            @Override
            public dev.turboism.sdk.cubism.id.TextureAtlasId addTextureAtlas(
                    final String name, final int widthPixels, final int heightPixels) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void removeTextureAtlas(final dev.turboism.sdk.cubism.id.TextureAtlasId id) {}

            @Override
            public void removeRawImage(final dev.turboism.sdk.cubism.id.RawImageId id) {}
        };
        return new CubismModel() {
            @Override
            public ModelId id() {
                return new ModelId("model-1");
            }

            @Override
            public ModelTextures textures() {
                return textures;
            }

            @Override
            public Drawables drawables() {
                return new Drawables() {
                    @Override
                    public List<Drawable> all() {
                        return drawables;
                    }

                    @Override
                    public Drawable find(final ArtMeshId id) {
                        return drawables.stream()
                                .filter(d -> d.id().equals(id))
                                .findFirst()
                                .orElseThrow(NoSuchElementException::new);
                    }
                };
            }

            @Override
            public Parameters parameters() {
                throw new UnsupportedOperationException();
            }

            @Override
            public Parts parts() {
                throw new UnsupportedOperationException();
            }

            @Override
            public Deformers deformers() {
                throw new UnsupportedOperationException();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Glues glues() {
                throw new UnsupportedOperationException();
            }

            @Override
            public void update() {}
        };
    }
}
